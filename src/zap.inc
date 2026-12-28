// Zapformer. This path uses causal statistics even when the utterance is complete.
static Matrix positionBank(int n) {
    Matrix bank(2 * n - 1, 128);
    double f[64];
    for (int i = 0; i < 64; i++)
        f[i] = acos(-1.) * .001 * expm1(log(1001.) * i / 63);
    for (int k = 0; k < 64; k++) {
        double left = f[max(1, k)] - f[max(1, k) - 1], right = f[min(62, k) + 1] - f[min(62, k)];
        bank[n - 1][k] = 1;
        for (int t = 1; t < n; t++) {
            auto phase = [&](double v) { return polar(1., t * v); };
            auto c = phase(f[k]);
            auto z = ((c - phase(f[k] - right)) / right + (c - phase(f[k] + left)) / left) *
                     (2. / ((left + right) * t * t));
            bank[n - 1 + t][k] = bank[n - 1 - t][k] = float(z.real());
            bank[n - 1 + t][64 + k] = float(z.imag());
            bank[n - 1 - t][64 + k] = -float(z.imag());
        }
    }
    return bank;
}
static void rms(const Weights &w, Matrix &x, const string &p) {
    float eps = w.scalar(p + ".eps"), scale = w.scalar(p + ".scale");
    for (int i = 0; i < x.rows; i++) {
        float q = scale / sqrtf(dot(x[i], x[i], x.cols) / x.cols + eps * eps + 1e-20f);
        for (int j = 0; j < x.cols; j++)
            x[i][j] *= q;
    }
}
static void zapFeed(const Weights &w, Matrix &x, const string &name) {
    auto v = linear(w, x, name + ".in_proj");
    for (float &a : v.a)
        a *= sigmoid(a);
    x.add(linear(w, v, name + ".out_proj"));
}
static void zapLayer(const Weights &w, Matrix &x, const Matrix &bank, const string &name, int chunk,
                     int left) {
    string p = name + "self_attn.";
    int n = x.rows;
    Matrix original = x;
    rms(w, x, p + "in_norm");
    Matrix qkp = linear(w, x, p + "qkp_in_proj");
    x = original;
    zapFeed(w, x, name + "feed_forward1");
    auto vg = linear(w, x, p + "vg_in_proj");
    auto rel = w.v(p + "rel_pos.weight");
    auto mean = w.v(p + "weighted_mean.weights");
    Vec total(256);
    Matrix result(n, 256), pos(2 * n - 1, 16);
    for (int i = 0; i < pos.rows; i++)
        for (int j = 0; j < 16; j++)
            pos[i][j] = dot(bank[i], &rel[128 * j], 128);
    for (int i = 0; i < n; i++)
        for (int c = 0; c < 256; c++)
            vg[i][c] *= sigmoid(vg[i][c + 256]);
    Vec score(n);
    for (int i = 0; i < n; i++) {
        int start = chunk ? max(0, i / chunk * chunk - left) : 0;
        int stop = chunk ? min(n, (i / chunk + 1) * chunk) : n;
        for (int h = 0; h < 4; h++) {
            for (int j = start; j < stop; j++)
                score[j] = dot(qkp[i] + 48 * h, qkp[j] + 192 + 48 * h, 48) / sqrtf(48.f) +
                           dot(qkp[i] + 384 + 4 * h, pos[j - i + n - 1] + 4 * h, 4);
            softmax(score.data() + start, stop - start);
            for (int j = start; j < stop; j++)
                for (int c = h * 64; c < (h + 1) * 64; c++)
                    result[i][c] += score[j] * vg[j][c];
        }
        for (int c = 0; c < 256; c++) {
            total[c] += vg[i][c];
            result[i][c] = (result[i][c] + mean[c] * total[c] / (i + 1)) * sigmoid(vg[i][512 + c]);
        }
    }
    x.add(linear(w, result, p + "out_proj"));
    p = name + "conv_module.";
    if (w.has(p + "in_proj.weight")) {
        Matrix scaled = x;
        for (float &v : scaled.a)
            v *= 3;
        auto pair = linear(w, scaled, p + "in_proj");
        auto filters = w.v(p + "depthwise_conv.weight");
        auto bias = w.v(p + "weighted_mean.weights");
        int width = pair.cols / 2, kernel = int(filters.size()) / width;
        Matrix conv(n, width);
        Vec sums(width);
        for (int i = 0; i < n; i++) {
            for (int j = max(0, i - kernel + 1); j <= i; j++)
                for (int c = 0; c < width; c++)
                    conv[i][c] += pair[j][c] * filters[(c + 1) * kernel - 1 + j - i];
            for (int c = 0; c < width; c++) {
                sums[c] += pair[i][c];
                float z = (conv[i][c] + bias[c] * sums[c] / (i + 1)) * sigmoid(pair[i][width + c]);
                conv[i][c] = z * sigmoid(z);
            }
        }
        x.add(linear(w, conv, p + "out_proj"));
        zapFeed(w, x, name + "feed_forward2");
    }
    p = name + "norm.";
    float frames = fabsf(w.scalar(p + "ballast_frames")) * 100, e = w.scalar(p + "ballast_rms");
    float power = frames * e * e, scale = w.scalar(p + "scale"), offset = w.scalar(p + "offset");
    for (int i = 0; i < n; i++) {
        for (int j = 0; j < x.cols; j++)
            x[i][j] = .75f * original[i][j] + .25f * x[i][j];
        power += dot(x[i], x[i], x.cols) / x.cols;
        float g = offset + scale * sqrtf((frames + i + 1) / (power + 1e-20f));
        for (int j = 0; j < x.cols; j++)
            x[i][j] = clamp(x[i][j] * g, -5.f, 5.f);
    }
}
static Matrix zapEncode(const Weights &w, Matrix x) {
    int length = x.rows, padded = (length + 3) / 4 * 4;
    x.a.resize(padded * x.cols);
    for (int t = length; t < padded; t++)
        copy_n(x[length - 1], x.cols, x[t]);
    for (int s = 0; s < 4; s++) {
        string id = to_string(s), prefix = "encoder.encoders." + id + ".";
        int factor = w.cfg.at("downsampling_factor." + id);
        x.rows = padded / factor;
        x.cols = 256 * factor;
        auto bank = positionBank(x.rows);
        auto y = linear(w, x, prefix + "proj", false);
        auto scales = w.v(prefix + "residual_scales");
        Matrix delta = y;
        for (float &z : delta.a)
            z *= scales[0];
        float v = w.scalar(prefix + "input_scale");
        for (float &z : y.a)
            z *= v;
        for (int j = 0; j < int(scales.size()) - 1; j++) {
            zapLayer(w, y, bank, prefix + "layers." + to_string(j) + ".", 0,
                     w.cfg.at("left_context") / factor);
            for (size_t i = 0; i < delta.a.size(); i++)
                delta.a[i] += scales[j + 1] * y.a[i];
        }
        auto proj = w.v(prefix + "proj.weight");
        for (int i = 0; i < x.rows; i++)
            for (int k = 0; k < y.cols; k++) {
                float z = delta[i][k];
                for (int j = 0; j < x.cols; j++)
                    x[i][j] += z * proj[k * x.cols + j];
            }
    }
    x.rows = (length + 1) / 2;
    x.cols = 512;
    x.a.resize(x.rows * x.cols);
    rms(w, x, "encoder.out_norm");
    return linear(w, x, "joiner.encoder_proj");
}
