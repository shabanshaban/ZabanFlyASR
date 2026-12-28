#include "voice.h"
#include <algorithm>
#include <array>
#include <cmath>
#include <complex>
#include <cstring>
#include <fstream>
#include <map>
#include <numeric>
#include <stdexcept>
#include <vector>
#include <zlib.h>

namespace zf {
using namespace std;
using Vec = vector<float>;
constexpr float PI = 3.14159265358979323846f;

struct Matrix {
    int rows, cols;
    Vec a;
    Matrix(int r, int c) : rows(r), cols(c), a(size_t(r) * c) {}
    const float *operator[](int i) const { return a.data() + size_t(i) * cols; }
    float *operator[](int i) { return a.data() + size_t(i) * cols; }
    void add(const Matrix &other) {
        if (rows != other.rows || cols != other.cols)
            throw logic_error("bad residual shape");
        for (size_t i = 0; i < a.size(); i++)
            a[i] += other.a[i];
    }
};
static float dot(const float *p, const float *q, int n) {
    float x = 0;
    for (int i = 0; i < n; i++)
        x += p[i] * q[i];
    return x;
}
static void softmax(float *a, int count) {
    float m = *max_element(a, a + count), s = 0;
    for (int i = 0; i < count; ++i) {
        a[i] = expf(a[i] - m);
        s += a[i];
    }
    for (int i = 0; i < count; ++i)
        a[i] /= s;
}
static float sigmoid(float x) { return 1.f / (1.f + expf(clamp(-x, -70.f, 70.f))); }
static float activate(float x, bool left = false) {
    float v = x - (left ? 4.f : 1.f);
    return (v > 16.f ? v : log1pf(expf(v))) - .08f * x - (left ? .035f : .313261687f);
}
static unsigned u16(const unsigned char *p) { return p[0] + 256u * p[1]; }
static float fp32(const unsigned char *p) {
    float x;
    memcpy(&x, p, 4);
    return x;
}
static float fp16(const unsigned char *p) {
    unsigned h = u16(p), e = (h >> 10) & 31, m = h & 1023;
    float v = e ? ldexpf(float(1024 + m), int(e) - 25) : float(m) * 5.96046447754e-8f;
    return (h & 32768) ? -v : v;
}
struct Descriptor {
    int start, rows, cols, bits, block, scaleBytes;
};

// Quantized matrices stay packed. Only expand rows as needed by a projection.
struct Tensor {
    Descriptor d;
    const unsigned char *p;
    void read(int row, float *out) const {
        int n = d.cols;
        if (d.bits == 32) {
            memcpy(out, p + 4 * row * n, n * 4);
            return;
        }
        int groups = (n + d.block - 1) / d.block;
        int stride = groups * d.block * d.bits / 8;
        auto q = p + row * stride;
        auto scales = p + d.rows * stride + row * groups * d.scaleBytes;
        for (int g = 0; g < groups; ++g) {
            float f = d.scaleBytes == 2 ? fp16(scales + 2 * g) : fp32(scales + 4 * g);
            int start = g * d.block, end = min(start + d.block, n);
            if (d.bits == 8) {
                for (int i = start; i < end; i++)
                    out[i] = f * int8_t(q[i]);
            } else {
                for (int i = start; i < end; i++)
                    out[i] = f * float(int((q[i / 2] >> (4 * (i & 1))) & 15) - 8);
            }
        }
    }
    Vec values() const {
        Vec v(d.rows * d.cols);
        for (int r = 0; r < d.rows; r++)
            read(r, v.data() + r * d.cols);
        return v;
    }
};

struct Weights {
    vector<unsigned char> bytes;
    vector<string> vocab;

    vector<string> languages;
    map<string, int> cfg;
    map<string, Descriptor> indexByName;
    bool zap;
    bool has(const string &k) const { return indexByName.count(k); }
    float scalar(const string &k) const { return v(k).at(0); }
    explicit Weights(const string &path) {
        // The public Java entry point additionally checks the SHA-256 of the entire file.
        static const pair<int, unsigned> approved[] = {
#include "packs.inc"
        };
        gzFile f = gzopen(path.c_str(), "rb");
        if (!f)
            throw runtime_error("Cannot open model");
        unsigned char trailer[8]{};
        ifstream stream(path, ios::binary);
        stream.seekg(-8, ios::end);
        stream.read(reinterpret_cast<char *>(trailer), 8);
        auto u32 = [](const unsigned char *p) { return u16(p) | (u16(p + 2) << 16); };
        pair<int, unsigned> identity{int(u32(trailer + 4)), u32(trailer)};
        if (!stream || find(begin(approved), end(approved), identity) == end(approved)) {
            gzclose(f);
            throw runtime_error("Unknown or incomplete model");
        }
        try {
            bytes.resize(identity.first);
        } catch (...) {
            gzclose(f);
            throw;
        }
        int got = gzread(f, bytes.data(), unsigned(bytes.size()));
        unsigned char tail;
        int extra = gzread(f, &tail, 1);
        int status = gzclose(f);
        if (got != identity.first || extra != 0 || status != Z_OK ||
            crc32(0, bytes.data(), got) != identity.second || memcmp(bytes.data(), "TZF", 3))
            throw runtime_error("Damaged model");
        size_t cursor = 4;
        auto consume = [&](size_t n) {
            if (n > bytes.size() - cursor)
                throw runtime_error("Short model");
            size_t pos = cursor;
            cursor += n;
            return bytes.data() + pos;
        };
        auto num = [&]() {
            auto x = u32(consume(4));
            if (x > 1000000)
                throw runtime_error("Bad dimension");
            return int(x);
        };
        auto str = [&]() {
            size_t n = u16(consume(2));
            return string(reinterpret_cast<char *>(consume(n)), n);
        };
        for (int i = num(); i; i--) {
            string key = str();
            cfg[key] = num();
        }
        map<string, string> labels;
        for (int i = num(); i; i--) {
            string key = str();
            labels[key] = str();
        }
        zap = cfg["arch"] == 1;
        for (int i = 0; i < cfg.at("n_langs"); i++)
            languages.push_back(labels.at("lang." + to_string(i)));
        for (int i = num(); i; i--) {
            string name = str();
            int type = *consume(1), rank = *consume(1);
            int rows = rank ? num() : 1, cols = 1;
            for (int j = 1; j < rank; j++) {
                int k = num();
                if (!k || k > 1000000 / cols)
                    throw runtime_error("Oversized tensor");
                cols *= k;
            }
            int bits = 32, group = 0, scaleBytes = 0;
            size_t length = size_t(rows) * cols * 4;
            if (type) {
                bits = *consume(1);
                group = num();
                scaleBytes = *consume(1) ? 2 : 4;
                if ((bits != 8 && bits != 4) || !group || group * bits % 8)
                    throw runtime_error("Invalid quantization");
                length =
                    size_t(rows) * ((cols + group - 1) / group) * (group * bits / 8 + scaleBytes);
            }
            consume((4 - cursor % 4) % 4);
            indexByName[name] = {int(cursor), rows, cols, bits, group, scaleBytes};
            consume(length);
        }
        for (int i = num(); i; i--)
            vocab.push_back(str());
        if (cursor != bytes.size() ||
            int(vocab.size()) != cfg.at("shared") + cfg.at("lang_size") * cfg.at("n_langs"))
            throw runtime_error("Invalid vocabulary");
    }
    Tensor operator()(const string &key) const {
        auto d = indexByName.at(key);
        return {d, bytes.data() + d.start};
    }
    Vec v(const string &key) const { return (*this)(key).values(); }
};

// A small block of frames is evaluated together. The inner loop vectorizes on ARM.
static Matrix linear(const Weights &w, const Matrix &x, const string &key, bool useBias = true,
                     int limit = 0, int start = 0) {
    auto t = w(key + ".weight");
    const int outputs = limit ? limit : t.d.rows;
    if (t.d.cols != x.cols || outputs + start > t.d.rows)
        throw logic_error("Invalid shape " + key);
    Vec bias = useBias ? w.v(key + ".bias") : Vec(t.d.rows, 0);
    Matrix result(x.rows, outputs);
    Vec filter(x.cols);
    if (x.rows == 1) {
        for (int o = 0; o < outputs; o++) {
            t.read(o + start, filter.data());
            result[0][o] = dot(filter.data(), x[0], x.cols) + bias[o + start];
        }
        return result;
    }
    constexpr int B = 24;
    int nb = (x.rows + B - 1) / B;
    Vec packed(size_t(nb) * x.cols * B);
    for (int r = 0; r < x.rows; r++)
        for (int i = 0; i < x.cols; i++)
            packed[((r / B) * x.cols + i) * B + r % B] = x[r][i];
    for (int o = 0; o < outputs; o++) {
        t.read(o + start, filter.data());
        const float *src = packed.data();
        for (int j = 0; j < nb; j++) {
            alignas(64) float acc[B] = {};
            for (int i = 0; i < x.cols; i++, src += B) {
                float f = filter[i];
                for (int r = 0; r < B; r++)
                    acc[r] += src[r] * f;
            }
            int nr = min(B, x.rows - j * B);
            for (int r = 0; r < nr; r++)
                result[j * B + r][o] = acc[r] + bias[o + start];
        }
    }
    return result;
}

// Log Mel spectrogram, 25 ms frames, 10 ms shift. Mirror both signal boundaries.
static Matrix features(const int16_t *pcm, int n) {
    using Complex = complex<float>;
    Matrix out((n + 80) / 160, 80);
    array<float, 400> window;
    array<Complex, 256> roots;
    for (int i = 0; i < 400; i++)
        window[i] = powf(.5f - .5f * cosf(2 * PI * i / 399), .85f);
    for (int i = 0; i < 256; i++)
        roots[i] = polar(1.f, -2 * PI * i / 512);
    int bins[256];
    float fraction[256];
    auto mel = [](float f) { return log1pf(f / 700.f); };
    for (int k = 0; k < 256; k++) {
        float m = 81 * (mel(31.25f * k) - mel(20)) / (mel(7600) - mel(20)) - 1;
        bins[k] = int(floorf(m));
        fraction[k] = m - bins[k];
    }
    for (int frame = 0; frame < out.rows; frame++) {
        float buf[400], avg = 0;
        for (int j = 0; j < 400; j++) {
            int k = frame * 160 + j - 120;
            if (k < 0)
                k = -1 - k;
            if (k >= n)
                k = 2 * n - 1 - k;
            buf[j] = pcm[k] * (1.f / 32768);
            avg += buf[j];
        }
        avg /= 400;
        array<Complex, 512> fft{};
        float prev = buf[0] - avg;
        for (int j = 0; j < 400; j++) {
            float s = buf[j] - avg;
            fft[j] = (s - .97f * prev) * window[j];
            prev = s;
        }
        for (int i = 1, j = 0; i < 512; i++) {
            int k = 256;
            while (j & k) {
                j ^= k;
                k >>= 1;
            }
            j ^= k;
            if (j > i)
                swap(fft[i], fft[j]);
        }
        for (int step = 1; step < 512; step *= 2)
            for (int j = 0; j < 512; j += 2 * step)
                for (int k = 0; k < step; k++) {
                    Complex v = fft[j + step + k] * roots[256 / step * k];
                    fft[j + step + k] = fft[j + k] - v;
                    fft[j + k] += v;
                }
        for (int k = 1; k < 256; k++) {
            int b = bins[k];
            float v = norm(fft[k]);
            if (b >= 0 && b < 80)
                out[frame][b] += v * (1 - fraction[k]);
            if (b >= -1 && b < 79)
                out[frame][b + 1] += v * fraction[k];
        }
        for (int b = 0; b < 80; b++)
            out[frame][b] = logf(max(out[frame][b], 1.1920929e-7f));
    }
    return out;
}
static void normalize(const Weights &w, Matrix &x, const string &name) {
    auto bias = w.v(name + ".bias");
    float gain = expf(w.v(name + ".log_scale")[0]) * sqrtf(float(x.cols));
    for (int r = 0; r < x.rows; r++) {
        float e = 0;
        for (int j = 0; j < x.cols; j++) {
            float v = x[r][j] - bias[j];
            e += v * v;
        }
        float a = gain / sqrtf(max(e, 1.e-20f));
        for (int j = 0; j < x.cols; j++)
            x[r][j] *= a;
    }
}

static Matrix frontend(const Weights &w, Matrix x, int lang) {
    int height = x.rows, width = 80;
    x.rows *= 80;
    x.cols = 1;
    const string stem = "encoder_embed.";
    auto strideConv = [&](const string &block, int dy, int dx, int pad) {
        int h = (height - 3) / dy + 1, b = (width + 2 * pad - 3) / dx + 1;
        Matrix windows(h * b, x.cols * 9);
        for (int i = 0; i < h; i++)
            for (int j = 0; j < b; j++) {
                float *dst = windows[i * b + j];
                for (int u = 0; u < 3; u++)
                    for (int v = 0; v < 3; v++) {
                        int k = dx * j + v - pad;
                        if (k < 0 || k >= width)
                            continue;
                        auto pixels = x[(i * dy + u) * width + k];
                        for (int c = 0; c < x.cols; c++)
                            dst[9 * c + u * 3 + v] = pixels[c];
                    }
            }
        x = linear(w, windows, stem + "conv." + block);
        for (auto &v : x.a)
            v = w.zap ? activate(4 * v) * .25f : activate(v);
        height = h;
        width = b;
    };
    strideConv("0", 1, 1, 1);
    strideConv(w.zap ? "3" : "4", 2, 2, 0);
    strideConv(w.zap ? "5" : "7", 1, 2, 0);
    auto k = w.v(stem + "convnext.depthwise_conv.weight");
    auto bias = w.v(stem + "convnext.depthwise_conv.bias");
    Matrix spatial(x.rows, x.cols);
    for (int r = 0; r < height; r++)
        for (int b = 0; b < width; b++) {
            auto dst = spatial[r * width + b];
            copy(bias.begin(), bias.end(), dst);
            constexpr int shift = 3;
            for (int u = max(0, r - shift); u <= min(height - 1, r + 6 - shift); ++u)
                for (int v = max(0, b - 3); v <= min(width - 1, b + 3); v++) {
                    int idx = (u - r + shift) * 7 + v - b + 3;
                    auto src = x[u * width + v];
                    for (int c = 0; c < x.cols; c++)
                        dst[c] += k[c * 49 + idx] * src[c];
                }
        }
    Matrix mix = linear(w, spatial, stem + "convnext.pointwise_conv1");
    for (auto &v : mix.a)
        v = w.zap ? activate(4 * v) * .25f : activate(v, true);
    x.add(linear(w, mix, stem + "convnext.pointwise_conv2"));
    Matrix flat(height, width * x.cols);
    for (int r = 0; r < height; r++)
        for (int c = 0; c < x.cols; c++)
            for (int f = 0; f < width; f++)
                flat[r][c * width + f] = x[r * width + f][c];
    auto y = linear(w, flat, stem + "out");
    if (!w.zap)
        normalize(w, y, stem + "out_norm");
    else
        for (float &v : y.a)
            v *= .15f;
    Vec id(y.cols);
    w("lang_embed.weight").read(lang, id.data());
    for (int i = 0; i < height; i++)
        for (int c = 0; c < y.cols; c++)
            y[i][c] += id[c];
    return y;
}

static Matrix reduceTime(const Weights &w, const Matrix &x, const string &key) {
    auto mask = w.v(key);
    int factor = int(mask.size());
    softmax(mask.data(), factor);
    Matrix out((x.rows + factor - 1) / factor, x.cols);
    for (int t = 0; t < out.rows; t++)
        for (int i = 0; i < factor; i++) {
            auto src = x[min(t * factor + i, x.rows - 1)];
            for (int j = 0; j < x.cols; j++)
                out[t][j] += mask[i] * src[j];
        }
    return out;
}
static Matrix interpolate(const Weights &w, const Matrix &a, const Matrix &b, const string &key,
                          int repeat = 1) {
    auto r = w.v(key + ".bypass_scale");
    Matrix out(a.rows, a.cols);
    for (int i = 0; i < a.rows; i++)
        for (int j = 0; j < a.cols; j++)
            out[i][j] = a[i][j] + r[j] * (b[i / repeat][j] - a[i][j]);
    return out;
}
static Matrix relative(int n) {
    Matrix table(2 * n - 1, 48);
    float base = sqrtf(48.f);
    for (int k = 0; k < table.rows; k++) {
        float dist = float(k + 1 - n);
        float u = copysignf(base * log1pf(fabsf(dist) / base), dist);
        float a = atanf(u * PI / 24);
        for (int i = 1; i <= 24; i++) {
            table[k][2 * i - 2] = cosf(i * a);
            table[k][2 * i - 1] = sinf(i * a);
        }
        table[k][47] = 1;
    }
    return table;
}
static Matrix alignment(const Weights &w, const Matrix &x, const Matrix &table, int heads,
                        const string &key) {
    int n = x.rows;
    Matrix qkp = linear(w, x, key + ".in_proj");
    Matrix basis = linear(w, table, key + ".linear_pos", false);
    Matrix alpha(n * heads, n);
    for (int h = 0; h < heads; h++)
        for (int i = 0; i < n; i++) {
            auto dst = alpha[h * n + i];
            auto q = qkp[i] + 32 * h, p = qkp[i] + 64 * heads + 4 * h;
            for (int j = 0; j < n; j++)
                dst[j] =
                    dot(q, qkp[j] + 32 * (heads + h), 32) + dot(p, basis[n - 1 + j - i] + 4 * h, 4);
            softmax(dst, n);
        }
    return alpha;
}
static void attend(const Weights &w, Matrix &x, const Matrix &a, int heads, const string &key,
                   bool gated = false) {
    auto v = linear(w, x, key + ".in_proj");
    int n = x.rows;
    int width = gated ? v.cols / 3 : v.cols / heads;
    if (gated)
        for (int i = 0; i < n; i++)
            for (int j = 0; j < width; j++)
                v[i][j] = tanhf(v[i][j]) * v[i][width + j];
    Matrix mix(n, width * heads);
    for (int h = 0; h < heads; h++)
        for (int t = 0; t < n; t++) {
            auto dst = mix[t] + h * width;
            for (int s = 0; s < n; s++) {
                float gain = a[h * n + t][s];
                auto values = v[s] + h * width;
                for (int c = 0; c < width; c++)
                    dst[c] += values[c] * gain;
            }
            if (gated)
                for (int c = 0; c < width; c++)
                    dst[c] *= v[t][width * 2 + c];
        }
    x.add(linear(w, mix, key + ".out_proj"));
}
static void temporal(const Weights &w, Matrix &x, const string &key) {
    int n = x.rows, d = x.cols;
    string p = key + ".depthwise_conv.";
    Matrix glu = linear(w, x, key + ".in_proj");
    for (int i = 0; i < n; i++)
        for (int c = 0; c < d; c++)
            glu[i][c] *= sigmoid(glu[i][c + d]);
    auto causal = w.v(p + "causal_conv.weight"), ac = w.v(p + "causal_conv.bias");
    auto centered = w.v(p + "chunkwise_conv.weight"), bc = w.v(p + "chunkwise_conv.bias");
    auto edge = w.v(p + "chunkwise_conv_scale");
    int len = int(centered.size()) / d, half = len / 2;
    Matrix conv(n, d);
    for (int c = 0; c < d; c++) {
        auto scale = edge.data() + c * len;
        for (int t = 0; t < n; t++) {
            float left = ac[c], both = bc[c], gain = 1;
            if (t < len)
                gain += scale[t];
            if (t + len >= n)
                gain += scale[d * len + t + len - n];
            for (int s = max(0, t - half); s <= min(n - 1, t + half); s++) {
                float y = glu[s][c];
                int j = s - t + half;
                both += centered[c * len + j] * y;
                if (s <= t)
                    left += causal[c * (half + 1) + j] * y;
            }
            conv[t][c] = activate(left + both * gain);
        }
    }
    x.add(linear(w, conv, key + ".out_proj"));
}
static Matrix block(const Weights &w, const Matrix &start, const Matrix &pos, int heads,
                    const string &p) {
    auto a = alignment(w, start, pos, heads, p + "self_attn_weights");
    Matrix x = start;
    auto residual = [&](int i) {
        string name = p + "feed_forward" + to_string(i);
        Matrix hidden = linear(w, x, name + ".in_proj");
        for (float &v : hidden.a)
            v = activate(v, true);
        x.add(linear(w, hidden, name + ".out_proj"));
    };
    residual(1);
    attend(w, x, a, 1, p + "nonlin_attention", true);
    for (int i = 1; i <= 2; i++) {
        if (i == 2)
            x = interpolate(w, start, x, p + "bypass_mid");
        attend(w, x, a, heads, p + "self_attn" + to_string(i));
        temporal(w, x, p + "conv_module" + to_string(i));
        residual(i + 1);
    }
    normalize(w, x, p + "norm");
    return interpolate(w, start, x, p + "bypass");
}
static Matrix encode(const Weights &w, Matrix x) {
    constexpr int dims[] = {192, 256, 384, 512, 384, 256}, depth[] = {2, 2, 3, 3, 3, 2};
    constexpr int step[] = {1, 2, 4, 8, 4, 2};
    Matrix whole(x.rows, 512);
    for (int i = 0; i < 6; i++) {
        const string name = "encoder.encoders." + to_string(i) + ".";
        Matrix skip(x.rows, dims[i]);
        for (int k = 0; k < x.rows; k++)
            copy_n(x[k], min(x.cols, dims[i]), skip[k]);
        x = i ? reduceTime(w, skip, name + "downsample.bias") : skip;
        auto pos = relative(x.rows);
        for (int layer = 0; layer < depth[i]; layer++) {
            auto prefix = name + (i ? "encoder.layers." : "layers.") + to_string(layer) + ".";
            x = block(w, x, pos, i == 3 ? 8 : 4, prefix);
        }
        if (i)
            x = interpolate(w, skip, x, name + "out_combiner", step[i]);
        for (int k = 0; k < x.rows; k++)
            copy_n(x[k], x.cols, whole[k]);
    }
    return linear(w, reduceTime(w, whole, "encoder.downsample_output.bias"), "joiner.encoder_proj");
}

#include "predict.inc"
#include "zap.inc"

struct Candidate {
    vector<int> ids;
    int frame = 0, repeats = 0;
    double logp = 0;
    shared_ptr<Predictor> context;
    bool update = false;
};

static double logSum(const vector<float> &v) {
    auto peak = *max_element(v.begin(), v.end());
    double total = 0;
    for (float x : v)
        total += exp(double(x - peak));
    return peak + log(total);
}

// Keep time-aligned alternatives until the next earliest acoustic frame.
static string decode(const Weights &w, const Matrix &enc, int lang, int beam) {
    vector<Candidate> live(1);
    live[0].context = make_shared<Predictor>(w, lang);
    auto better = [](const Candidate &a, const Candidate &b) { return a.logp > b.logp; };
    for (;;) {
        int time = enc.rows;
        for (auto &c : live)
            time = min(time, c.frame);
        if (time >= enc.rows)
            break;
        vector<Candidate> paths;
        for (auto &hypothesis : live) {
            if (hypothesis.frame != time) {
                paths.push_back(hypothesis);
                continue;
            }
            if (hypothesis.update) {
                hypothesis.context = make_shared<Predictor>(*hypothesis.context);
                hypothesis.context->update(hypothesis.ids.back());
                hypothesis.update = false;
            }
            Matrix h(1, 512);
            for (int k = 0; k < 512; k++)
                h.a[k] = tanhf(hypothesis.context->out.a[k] + enc[time][k]);
            Vec duration = w.has("joiner.duration_linear.weight")
                               ? linear(w, h, "joiner.duration_linear").a
                               : Vec{0};
            int span = w.cfg.at("lang_size"), shared = w.cfg.at("shared");
            bool includeFirst = w.cfg.count("first_block_all") ? w.cfg.at("first_block_all") != 0
                                                               : w.languages.front() == "en";
            int first = shared + ((!lang || includeFirst) ? span : 0);
            auto tokens = linear(w, h, "joiner.output_linear", true, first).a;
            int base = shared + lang * span;
            if (lang && span) {
                auto extra = linear(w, h, "joiner.output_linear", true, span, base);
                tokens.insert(tokens.end(), extra.a.begin(), extra.a.end());
            }
            auto tokenId = [=](int j) { return j < first ? j : j + base - first; };
            vector<int> rank{0};
            for (int j = 3; j < int(tokens.size()); j++) {
                if ((j >= 23 && j < 32) || w.vocab[tokenId(j)] == "\"")
                    continue;
                rank.push_back(j);
            }
            partial_sort(rank.begin(), rank.begin() + beam, rank.end(),
                         [&](int i, int j) { return tokens[i] > tokens[j]; });
            double normalization = beam == 1 ? 0 : logSum(tokens) + logSum(duration);
            int greedyAdvance =
                int(max_element(duration.begin(), duration.end()) - duration.begin());
            for (int b = 0; b < beam; b++) {
                int id = tokenId(rank[b]);
                for (int step = 0; step < int(duration.size()); step++) {
                    if (beam == 1 && step != greedyAdvance)
                        continue;
                    Candidate c = hypothesis;
                    c.logp += tokens[rank[b]] + duration[step] - normalization;
                    if (id) {
                        c.ids.push_back(id);
                        c.update = true;
                    }
                    int distance = step;
                    if (id == 0 || ++c.repeats >= 4)
                        distance = max(1, distance);
                    c.frame += distance;
                    if (distance)
                        c.repeats = 0;
                    auto same = find_if(paths.begin(), paths.end(), [&](const Candidate &a) {
                        return a.frame == c.frame && a.ids == c.ids && a.repeats == c.repeats;
                    });
                    if (same == paths.end())
                        paths.emplace_back(std::move(c));
                    else
                        same->logp =
                            max(c.logp, same->logp) + log1p(exp(-fabs(c.logp - same->logp)));
                }
            }
        }
        if (paths.size() > size_t(beam)) {
            partial_sort(paths.begin(), paths.begin() + beam, paths.end(), better);
            paths.resize(beam);
        }
        live = std::move(paths);
    }
    auto best = min_element(live.begin(), live.end(), better);
    string text;
    for (int token : best->ids)
        text += w.vocab[token];
    const string boundary = "\xe2\x96\x81";
    for (size_t k = 0; (k = text.find(boundary, k)) != string::npos;)
        text.replace(k, boundary.size(), " ");
    size_t first = text.find_first_not_of(' ');
    if (first == string::npos)
        return {};
    string result = text.substr(first, text.find_last_not_of(' ') - first + 1);
    if (w.languages[lang] == "fa" || w.languages[lang].find("ar") == 0 ||
        w.languages[lang] == "ur") {
        // Punctuation token IDs are shared between English and Persian.
        for (const auto &piece : {pair<string, string>{"?", "؟"}, {",", "،"}, {";", "؛"}}) {
            size_t loc = 0;
            while ((loc = result.find(piece.first, loc)) != string::npos) {
                if (piece.first == "," && loc > 0 && loc + 1 < result.size() &&
                    result[loc - 1] >= '0' && result[loc - 1] <= '9' && result[loc + 1] >= '0' &&
                    result[loc + 1] <= '9') {
                    ++loc;
                    continue;
                }
                result.replace(loc, piece.first.size(), piece.second);
                loc += piece.second.size();
            }
        }
    }
    return result;
}
struct Engine::Pack : Weights {
    using Weights::Weights;
};
Engine::Engine(const string &path) : data(make_shared<Pack>(path)) {}
const string &Engine::language(int index) const { return data->languages.at(index); }
string Engine::transcribe(const int16_t *pcm, size_t n, const string &language, int beam) const {
    if (beam < 1 || beam > 4)
        throw invalid_argument("Beam width must be 1 to 4");
    int lang = int(find(data->languages.begin(), data->languages.end(), language) -
                   data->languages.begin());
    if (lang == int(data->languages.size()))
        throw invalid_argument("Language not in model");
    if (!pcm || n < 3200 || n > 16000 * 15)
        throw invalid_argument("Expected 0.2 to 15 seconds of mono PCM at 16 kHz");
    auto range = minmax_element(pcm, pcm + n);
    if (int(*range.second) - int(*range.first) < 32)
        return {};
    // Remove complete, zero-filled hops added by recorders without shifting speech.
    size_t first = 0, last = n;
    while (first < n && pcm[first] == 0)
        ++first;
    while (last > first && pcm[last - 1] == 0)
        --last;
    first -= first % 160;
    last = n - (n - last) / 160 * 160;
    if (last - first >= 3200) {
        pcm += first;
        n = last - first;
    }
    auto x = frontend(*data, features(pcm, int(n)), lang);
    if (data->zap)
        return decode(*data, zapEncode(*data, std::move(x)), lang, beam);
    return decode(*data, encode(*data, std::move(x)), lang, beam);
}
} // namespace zf
