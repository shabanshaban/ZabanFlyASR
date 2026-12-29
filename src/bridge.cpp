// JNI adapter for TinyASR C API v10. Operations and ownership serialized by OfflineVoice.
#include <jni.h>
#include <zlib.h>
#include <memory>
#include <string>
#include <stdexcept>
#include <vector>
#include "tinyasr.h"
#include "tinylid.h"

namespace {
using Bytes = std::vector<uint8_t>;
struct Engine {
    tinyasr_models* models = nullptr;
    TinylidModel* lid = nullptr;
    std::string candidates;
    int threads;
    ~Engine() {
        if (lid) tinylid_free(lid);
        if (models) tinyasr_free(models);
    }
};
struct Decoder {
    tinyasr_file* file = nullptr;
    tinyasr_session* live = nullptr;
    ~Decoder() {
        if (file) tinyasr_file_free(file);
        if (live) tinyasr_session_free(live);
    }
};
void fail(JNIEnv* env, const char* type, const char* detail) {
    if (!env->ExceptionCheck()) {
        if (auto cls = env->FindClass(type)) env->ThrowNew(cls, detail);
    }
}
Bytes copy(JNIEnv* env, jbyteArray raw) {
    Bytes bytes(env->GetArrayLength(raw));
    env->GetByteArrayRegion(raw, 0, bytes.size(), reinterpret_cast<jbyte*>(bytes.data()));
    if (env->ExceptionCheck()) throw std::runtime_error("Cannot read model bytes");
    return bytes;
}
Bytes readModel(JNIEnv* env, jbyteArray path) {
    auto name = copy(env, path);
    name.push_back(0);
    std::unique_ptr<gzFile_s, decltype(&gzclose)> in(gzopen(reinterpret_cast<char*>(name.data()), "rb"), gzclose);
    if (!in) throw std::runtime_error("Cannot open speech model");
    Bytes bytes;
    bytes.reserve(48 * 1024 * 1024);
    uint8_t buf[32768];
    for (;;) {
        int count = gzread(in.get(), buf, sizeof(buf));
        if (count < 0 || bytes.size() + count > 64 * 1024 * 1024)
            throw std::runtime_error("Corrupt or oversized speech model");
        if (!count) break;
        bytes.insert(bytes.end(), buf, buf + count);
    }
    if (gzclose(in.release()) != Z_OK) throw std::runtime_error("Truncated model");
    return bytes;
}
std::vector<float> samples(JNIEnv* env, jshortArray input, jint offset, jint length) {
    if (offset < 0 || length <= 0 || length > 16000 * 60 || offset > env->GetArrayLength(input) - length)
        throw std::invalid_argument("Invalid PCM range");
    std::vector<jshort> pcm(length);
    env->GetShortArrayRegion(input, offset, length, pcm.data());
    if (env->ExceptionCheck()) throw std::runtime_error("Invalid audio buffer");
    std::vector<float> output(length);
    for (int i = 0; i < length; ++i) output[i] = pcm[i] / 32768.0f;
    return output;
}
jbyteArray json(JNIEnv* env, const std::string& text) {
    auto bytes = env->NewByteArray(text.size());
    if (bytes) env->SetByteArrayRegion(bytes, 0, text.size(), reinterpret_cast<const jbyte*>(text.data()));
    return bytes;
}
}
#define JNI_METHOD(ret, name) extern "C" JNIEXPORT ret JNICALL Java_ir_zabanfly_voice_OfflineVoice_##name
#define ON_ERROR(type) catch (const std::exception& ex) { fail(env, type, ex.what()); return 0; }

JNI_METHOD(jlong, openNative)(JNIEnv* env, jclass, jbyteArray path, jbyteArray vad, jbyteArray para, jint threads) try {
    auto engine = std::make_unique<Engine>();
    char err[512] = {};
    {
        auto data = readModel(env, path);
        auto v = copy(env, vad);
        engine->models = tinyasr_load(data.data(), data.size(), v.data(), v.size(), err, sizeof(err));
        if (!engine->models) throw std::runtime_error(err);
    }
    auto p = copy(env, para);
    if (!tinyasr_set_para(engine->models, p.data(), p.size(), err, sizeof(err))) throw std::runtime_error(err);
    engine->threads = threads;
    tinyasr_set_threads(engine->models, threads);
    for (uint32_t i = 0; i < tinyasr_lang_count(engine->models); ++i) {
        if (i) engine->candidates += ',';
        engine->candidates += tinyasr_lang(engine->models, i);
    }
    return reinterpret_cast<jlong>(engine.release());
} ON_ERROR("java/io/IOException")

JNI_METHOD(void, releaseNative)(JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<Engine*>(handle);
}
JNI_METHOD(jboolean, loadLidNative)(JNIEnv* env, jclass, jlong handle, jbyteArray model, jbyteArray vad) try {
    auto engine = reinterpret_cast<Engine*>(handle);
    if (!engine->lid) {
        auto v = copy(env, vad);
        auto m = copy(env, model);
        std::unique_ptr<TinylidModel, decltype(&tinylid_free)> lid(tinylid_load(m.data(), m.size()), tinylid_free);
        if (!lid || tinylid_set_vad(lid.get(), v.data(), v.size()) != 0)
            throw std::runtime_error("Cannot initialize TinyLID");
        tinylid_set_threads(lid.get(), engine->threads);
        engine->lid = lid.release();
    }
    return JNI_TRUE;
} ON_ERROR("java/lang/IllegalStateException")

JNI_METHOD(jstring, detectNative)(JNIEnv* env, jclass, jlong handle, jshortArray input, jint count) try {
    auto engine = reinterpret_cast<Engine*>(handle);
    auto pcm = samples(env, input, 0, count);
    char code[32] = {};
    if (tinylid_detect(engine->lid, pcm.data(), pcm.size(), engine->candidates.c_str(), code, sizeof(code), nullptr) < 0)
        throw std::runtime_error("Language detection failed");
    return env->NewStringUTF(code);
} ON_ERROR("java/lang/IllegalStateException")

JNI_METHOD(jlong, beginNative)(JNIEnv* env, jclass, jlong handle, jstring language, jint beam, jboolean live) try {
    auto engine = reinterpret_cast<Engine*>(handle);
    auto decoder = std::make_unique<Decoder>();
    char err[512] = {};
    auto code = env->GetStringUTFChars(language, nullptr);
    if (!code) return 0;
    if (live) decoder->live = tinyasr_session_new(engine->models, code, nullptr, beam, 0, err, sizeof(err));
    else decoder->file = tinyasr_file_new(engine->models, code, beam, err, sizeof(err));
    env->ReleaseStringUTFChars(language, code);
    if (!decoder->live && !decoder->file) throw std::runtime_error(err);
    return reinterpret_cast<jlong>(decoder.release());
} ON_ERROR("java/lang/IllegalStateException")

JNI_METHOD(jbyteArray, feedNative)(JNIEnv* env, jclass, jlong handle, jshortArray input, jint offset, jint count) try {
    auto decoder = reinterpret_cast<Decoder*>(handle);
    auto pcm = input ? samples(env, input, offset, count) : std::vector<float>();
    if (decoder->live) {
        const char* events = input ? tinyasr_session_push(decoder->live, pcm.data(), pcm.size())
                                   : tinyasr_session_finish(decoder->live);
        if (!events) throw std::runtime_error("No response from live decoder");
        return json(env, events);
    }
    if (input) tinyasr_file_push(decoder->file, pcm.data(), pcm.size());
    else tinyasr_file_finish(decoder->file);
    std::string result = "[";
    while (const char* words = tinyasr_file_next(decoder->file)) {
        if (result.size() > 1) result += ',';
        result += "{\"type\":\"commit\",\"words\":";
        result += words;
        result += '}';
    }
    return json(env, result + ']');
} ON_ERROR("java/lang/IllegalStateException")

JNI_METHOD(void, endNative)(JNIEnv*, jclass, jlong handle) {
    delete reinterpret_cast<Decoder*>(handle);
}
