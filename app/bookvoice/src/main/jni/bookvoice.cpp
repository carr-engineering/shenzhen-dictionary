// JNI for NeuTTS (MED-100). One model, one voice at a time; every call comes from the engine's single thread.
#include <jni.h>
#include <string>
#include "neutts.h"

namespace {
neutts_model* model = nullptr;
neutts_voice* voice = nullptr;

std::string utf8(JNIEnv* env, jbyteArray bytes) {
    std::string s(env->GetArrayLength(bytes), '\0');
    env->GetByteArrayRegion(bytes, 0, static_cast<jsize>(s.size()), reinterpret_cast<jbyte*>(s.data()));
    return s;
}

jbyteArray bytes(JNIEnv* env, const char* s) {
    const auto n = static_cast<jsize>(std::char_traits<char>::length(s));
    jbyteArray out = env->NewByteArray(n);
    env->SetByteArrayRegion(out, 0, n, reinterpret_cast<const jbyte*>(s));
    return out;
}

// Null when all is well, else what went wrong.
jbyteArray failure(JNIEnv* env, neutts_status status) {
    if (status == NEUTTS_OK) return nullptr;
    const char* message = neutts_last_error();
    return bytes(env, message && *message ? message : "unknown error");
}

void closeVoice() { if (voice) { neutts_voice_close(voice); voice = nullptr; } }

struct Call { JNIEnv* env; jobject sink; jmethodID audio; jmethodID word; };

int onAudio(const float* samples, size_t n, void* user) {
    auto* call = static_cast<Call*>(user);
    jfloatArray chunk = call->env->NewFloatArray(static_cast<jsize>(n));
    if (!chunk) return 0;
    call->env->SetFloatArrayRegion(chunk, 0, static_cast<jsize>(n), samples);
    const jboolean on = call->env->CallBooleanMethod(call->sink, call->audio, chunk);
    call->env->DeleteLocalRef(chunk);
    return on && !call->env->ExceptionCheck() ? 1 : 0;
}

void onWord(int, const char* text, double start, double end, void* user) {
    auto* call = static_cast<Call*>(user);
    if (call->env->ExceptionCheck()) return;
    jbyteArray word = bytes(call->env, text ? text : "");
    call->env->CallVoidMethod(call->sink, call->word, word, start, end);
    call->env->DeleteLocalRef(word);
}
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_com_szdict_bookvoice_NeuTts_open(JNIEnv* env, jobject, jbyteArray backbone, jbyteArray decoder, jbyteArray data) {
    closeVoice();
    if (model) { neutts_model_close(model); model = nullptr; }
    const std::string dir = utf8(env, data);
    neutts_options options = neutts_options_default();
    options.data_dir = dir.c_str();
    options.telemetry = 0;
    options.pinyin = 1;   // a text may say how characters are read: 还{huan2} (bookvoice/neutts-pinyin.patch)
    return failure(env, neutts_model_open(utf8(env, backbone).c_str(), utf8(env, decoder).c_str(), &options, &model));
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_com_szdict_bookvoice_NeuTts_voice(JNIEnv* env, jobject, jbyteArray path, jbyteArray transcript, jbyteArray language) {
    closeVoice();
    return failure(env, neutts_voice_open(model, utf8(env, path).c_str(), utf8(env, transcript).c_str(), utf8(env, language).c_str(), &voice));
}

extern "C" JNIEXPORT jbyteArray JNICALL Java_com_szdict_bookvoice_NeuTts_speak(JNIEnv* env, jobject, jbyteArray text, jbyteArray language, jobject sink) {
    if (!model || !voice) return bytes(env, "no voice is open");
    jclass type = env->GetObjectClass(sink);
    Call call{env, sink, env->GetMethodID(type, "audio", "([F)Z"), env->GetMethodID(type, "word", "([BDD)V")};
    return failure(env, neutts_synthesize_stream_words(model, voice, utf8(env, text).c_str(), utf8(env, language).c_str(), 0, onAudio, onWord, &call, nullptr));
}

extern "C" JNIEXPORT void JNICALL Java_com_szdict_bookvoice_NeuTts_close(JNIEnv*, jobject) {
    closeVoice();
    if (model) { neutts_model_close(model); model = nullptr; }
}
