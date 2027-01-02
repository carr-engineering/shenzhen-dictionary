// The Android bridge of the pronunciation scorer: com.szdict.recognition.pronunciation.NativePronunciationNet.
#include <jni.h>
#include <vector>
#include "scorer.h"

extern "C" JNIEXPORT void JNICALL Java_com_szdict_recognition_pronunciation_NativePronunciationNet_add(JNIEnv *e, jobject, jbyteArray bytes, jintArray shapes, jint ear, jint blocks, jint tones, jint judges, jfloatArray prior) {
    std::vector<jbyte> b(static_cast<size_t>(e->GetArrayLength(bytes)));
    std::vector<jint> s(static_cast<size_t>(e->GetArrayLength(shapes)));
    std::vector<jfloat> p(static_cast<size_t>(e->GetArrayLength(prior)));
    e->GetByteArrayRegion(bytes, 0, jsize(b.size()), b.data());
    e->GetIntArrayRegion(shapes, 0, jsize(s.size()), s.data());
    e->GetFloatArrayRegion(prior, 0, jsize(p.size()), p.data());
    pronunciation_add(reinterpret_cast<const uint8_t *>(b.data()), s.data(), int32_t(s.size()), ear, blocks, tones, judges, p.data(), int32_t(p.size()));
}

extern "C" JNIEXPORT void JNICALL Java_com_szdict_recognition_pronunciation_NativePronunciationNet_clear(JNIEnv *, jobject) { pronunciation_clear(); }

extern "C" JNIEXPORT jfloatArray JNICALL Java_com_szdict_recognition_pronunciation_NativePronunciationNet_score(JNIEnv *e, jobject, jfloatArray audio, jintArray sounds, jintArray counts, jint wideTone, jint wideSound) {
    std::vector<jfloat> x(static_cast<size_t>(e->GetArrayLength(audio)));
    std::vector<jint> s(static_cast<size_t>(e->GetArrayLength(sounds))), c(static_cast<size_t>(e->GetArrayLength(counts)));
    e->GetFloatArrayRegion(audio, 0, jsize(x.size()), x.data());
    e->GetIntArrayRegion(sounds, 0, jsize(s.size()), s.data());
    e->GetIntArrayRegion(counts, 0, jsize(c.size()), c.data());
    int32_t n = 0;
    float *r = pronunciation_score(x.data(), int32_t(x.size()), s.data(), c.data(), int32_t(c.size()), wideTone, wideSound, &n);
    if (!r) return nullptr;
    jfloatArray out = e->NewFloatArray(n);
    if (out) e->SetFloatArrayRegion(out, 0, n, r);
    pronunciation_free(r);
    return out;
}
