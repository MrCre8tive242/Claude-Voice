// Minimal JNI bridge to whisper.cpp: init / transcribe / free.
// Strings cross the boundary as UTF-8 byte[] (Whisper can emit partial
// multi-byte sequences, which NewStringUTF would reject).
#include <jni.h>
#include <android/log.h>

#include <cstdint>
#include <string>

#include "whisper.h"

#define TAG "CVWhisper"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

static std::string bytes_to_string(JNIEnv *env, jbyteArray arr) {
    std::string out;
    if (arr == nullptr) return out;
    jsize n = env->GetArrayLength(arr);
    if (n <= 0) return out;
    out.resize((size_t) n);
    env->GetByteArrayRegion(arr, 0, n, reinterpret_cast<jbyte *>(&out[0]));
    return out;
}

extern "C" {

JNIEXPORT jlong JNICALL
Java_com_cre8tive_claudevoice_WhisperNative_nativeInit(JNIEnv *env, jclass, jstring path) {
    if (path == nullptr) return 0;
    const char *p = env->GetStringUTFChars(path, nullptr);
    if (p == nullptr) return 0;
    whisper_context_params cp = whisper_context_default_params();
    cp.use_gpu = false;
    cp.flash_attn = true;          // faster attention on CPU
    whisper_context *ctx = whisper_init_from_file_with_params(p, cp);
    if (ctx == nullptr) LOGE("could not load model %s", p);
    env->ReleaseStringUTFChars(path, p);
    return (jlong) (intptr_t) ctx;
}

JNIEXPORT jbyteArray JNICALL
Java_com_cre8tive_claudevoice_WhisperNative_nativeTranscribe(JNIEnv *env, jclass, jlong handle,
                                                              jfloatArray pcm, jint nSamples,
                                                              jbyteArray lang, jbyteArray prompt,
                                                              jint nThreads) {
    auto *ctx = reinterpret_cast<whisper_context *>((intptr_t) handle);
    if (ctx == nullptr || pcm == nullptr || nSamples <= 0) return nullptr;
    if (env->GetArrayLength(pcm) < nSamples) return nullptr;

    std::string language = bytes_to_string(env, lang);
    std::string initial = bytes_to_string(env, prompt);
    if (language.empty()) language = "auto";

    // Greedy decoding: about 2-3x faster than beam search, nearly the same accuracy for dictation.
    whisper_full_params wp = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wp.greedy.best_of = 1;
    // Whisper pads every clip to 30 s; encode only what we have plus a margin
    // (50 frames per second of audio). A 5 s clip encodes ~4x faster.
    int ctxFrames = (int) nSamples / 320 + 128;
    if (ctxFrames < 384) ctxFrames = 384;
    if (ctxFrames > 1500) ctxFrames = 1500;
    wp.audio_ctx = ctxFrames;
    wp.n_threads = nThreads < 1 ? 1 : nThreads;
    wp.translate = false;
    wp.no_context = true;          // we pass our own prompt
    wp.no_timestamps = true;
    wp.single_segment = false;
    wp.print_special = false;
    wp.print_progress = false;
    wp.print_realtime = false;
    wp.print_timestamps = false;
    wp.suppress_blank = true;
    wp.suppress_nst = true;
    wp.language = language.c_str();
    wp.detect_language = false;    // "auto" is handled by whisper_full itself
    wp.initial_prompt = initial.empty() ? nullptr : initial.c_str();

    jfloat *data = env->GetFloatArrayElements(pcm, nullptr);
    if (data == nullptr) return nullptr;
    int rc = whisper_full(ctx, wp, data, (int) nSamples);
    env->ReleaseFloatArrayElements(pcm, data, JNI_ABORT);
    if (rc != 0) {
        LOGE("whisper_full failed: %d", rc);
        return nullptr;
    }

    std::string text;
    int n = whisper_full_n_segments(ctx);
    for (int i = 0; i < n; i++) {
        const char *s = whisper_full_get_segment_text(ctx, i);
        if (s != nullptr) text += s;
    }
    jbyteArray out = env->NewByteArray((jsize) text.size());
    if (out == nullptr) return nullptr;
    if (!text.empty())
        env->SetByteArrayRegion(out, 0, (jsize) text.size(), reinterpret_cast<const jbyte *>(text.data()));
    return out;
}

JNIEXPORT void JNICALL
Java_com_cre8tive_claudevoice_WhisperNative_nativeFree(JNIEnv *, jclass, jlong handle) {
    auto *ctx = reinterpret_cast<whisper_context *>((intptr_t) handle);
    if (ctx != nullptr) whisper_free(ctx);
}

}  // extern "C"
