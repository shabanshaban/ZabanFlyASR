#include "voice.h"
#include <cstdint>
#include <exception>
#include <jni.h>
#include <vector>

using zf::Engine;
static void report(JNIEnv *env, const char *cl, const char *message) {
    if (env->ExceptionCheck())
        return;
    jclass ex = env->FindClass(cl);
    if (ex)
        env->ThrowNew(ex, message);
}
extern "C" JNIEXPORT jlong JNICALL Java_ir_zabanfly_voice_OfflineVoice_openNative(JNIEnv *env,
                                                                                  jclass,
                                                                                  jstring path) {
    if (!path)
        return 0;
    const char *name = env->GetStringUTFChars(path, nullptr);
    if (!name)
        return 0;
    Engine *engine = nullptr;
    try {
        engine = new Engine(name);
    } catch (const std::exception &e) {
        report(env, "java/io/IOException", e.what());
    }
    env->ReleaseStringUTFChars(path, name);
    return static_cast<jlong>(reinterpret_cast<intptr_t>(engine));
}
extern "C" JNIEXPORT jbyteArray JNICALL Java_ir_zabanfly_voice_OfflineVoice_recognizeNative(
    JNIEnv *env, jclass, jlong ptr, jshortArray data, jint lang) {
    try {
        if (!ptr || !data || lang < 0) {
            report(env, "java/lang/IllegalArgumentException", "Invalid voice request");
            return nullptr;
        }
        jsize size = env->GetArrayLength(data);
        if (size < 3200 || size > 240000) {
            report(env, "java/lang/IllegalArgumentException", "Invalid recording length");
            return nullptr;
        }
        std::vector<jshort> samples(size);
        env->GetShortArrayRegion(data, 0, size, samples.data());
        if (env->ExceptionCheck())
            return nullptr;
        auto engine = reinterpret_cast<Engine *>(static_cast<intptr_t>(ptr));
        auto result = engine->transcribe(samples.data(), size, engine->language(lang));
        auto bytes = env->NewByteArray(jsize(result.size()));
        if (bytes && !result.empty())
            env->SetByteArrayRegion(bytes, 0, jsize(result.size()),
                                    reinterpret_cast<const jbyte *>(result.data()));
        return bytes;
    } catch (const std::exception &e) {
        report(env, "java/lang/IllegalStateException", e.what());
        return nullptr;
    }
}
extern "C" JNIEXPORT void JNICALL Java_ir_zabanfly_voice_OfflineVoice_releaseNative(JNIEnv *,
                                                                                    jclass,
                                                                                    jlong ptr) {
    delete reinterpret_cast<Engine *>(static_cast<intptr_t>(ptr));
}
