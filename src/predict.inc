// Each utterance starts with fresh context. Some models add an LSTM or a gated
// depthwise convolution to the grouped token predictor.
struct Predictor {
    Matrix state{1, 512}, mem{1, 512}, out{1, 512}, words{3, 512}, sequence{4, 512};
    const Weights &w;
    Vec coeff, offset, hhbias, language;
    bool lstm;
    explicit Predictor(const Weights &weights, int lang)
        : w(weights), coeff(w.v("decoder.conv.weight")), language(512),
          lstm(w.has("decoder.lstm.weight_ih_l0")) {
        if (lstm) {
            offset = w.v("decoder.lstm.bias_ih_l0");
            hhbias = w.v("decoder.lstm.bias_hh_l0");
        }
        if (w.has("lang_dec.weight"))
            w("lang_dec.weight").read(lang, language.data());
        for (int i = 0; i < 3; i++)
            w("decoder.embedding.weight").read(0, words[i]);
        for (int i = 0; i < (w.zap ? 4 : 1); i++)
            update(0);
    }
    Matrix recurrent(const Matrix &input, const string &key) {
        Matrix y(1, 2048);
        auto t = w("decoder.lstm.weight_" + key + "_l0");
        float row[512];
        for (int i = 0; i < 2048; i++) {
            t.read(i, row);
            y.a[i] = dot(row, input[0], 512);
        }
        return y;
    }
    void update(int token) {
        int history = w.zap ? 3 : 2;
        for (int i = 1; i < history; i++)
            copy_n(words[i], 512, words[i - 1]);
        w("decoder.embedding.weight").read(token, words[history - 1]);
        Matrix hidden(1, 512);
        for (int c = 0; c < 512; c++) {
            float a = 0;
            for (int f = 0; f < 4; f++)
                for (int k = 0; k < history; k++)
                    a += coeff[(c * 4 + f) * history + k] * words[k][c / 4 * 4 + f];
            hidden.a[c] = max(0.f, a);
        }
        if (lstm) {
            Matrix word(1, 512);
            copy_n(words[1], 512, word[0]);
            Matrix g = recurrent(word, "ih");
            g.add(recurrent(state, "hh"));
            for (int i = 0; i < 2048; i++)
                g.a[i] += offset[i] + hhbias[i];
            for (int j = 0; j < 512; j++) {
                mem.a[j] =
                    mem.a[j] * sigmoid(g.a[512 + j]) + sigmoid(g.a[j]) * tanhf(g.a[1024 + j]);
                state.a[j] = sigmoid(g.a[1536 + j]) * tanhf(mem.a[j]);
            }
            auto more = linear(w, state, "decoder.lstm_proj", false);
            float gain = w.scalar("decoder.lstm_gate_m.g");
            for (int c = 0; c < 512; c++)
                hidden.a[c] += gain * more.a[c];
        } else if (w.zap) {
            for (int i = 1; i < 4; i++)
                copy_n(sequence[i], 512, sequence[i - 1]);
            copy_n(hidden[0], 512, sequence[3]);
            auto filter = w.v("decoder.conv2_dw.weight");
            Matrix z(1, 512);
            z.a = w.v("decoder.conv2_dw.bias");
            for (int c = 0; c < 512; c++)
                for (int k = 0; k < 4; k++)
                    z.a[c] += filter[4 * c + k] * sequence[k][c];
            auto both = linear(w, z, "decoder.conv2_in");
            Matrix gate(1, 256);
            for (int c = 0; c < 256; c++)
                gate.a[c] = both.a[c] * both.a[c + 256] * sigmoid(both.a[c + 256]);
            auto extra = linear(w, gate, "decoder.conv2_out", false);
            float gain = w.scalar("decoder.conv2_gate.g");
            for (int c = 0; c < 512; c++)
                hidden.a[c] += extra.a[c] * gain;
        }
        for (int j = 0; j < 512; j++)
            hidden.a[j] += language[j];
        out = linear(w, hidden, "joiner.decoder_proj");
    }
};
