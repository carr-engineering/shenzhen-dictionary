// The pronunciation scorer (ARCH-215): small networks that listen to a recording of a known text and say, for every
// syllable, how likely each consonant, vowel and tone is. Used by the JNI bridge (Android) and by cinterop (iOS).
#pragma once
#include <stdint.h>
#ifdef __cplusplus
extern "C" {
#endif

/// Adds one network: its weights, and the numbers of its line in model.txt. ear: how many layers of Whisper's encoder it starts with, 0 for none.
void pronunciation_add(const uint8_t *bytes, const int32_t *shapes, int32_t shape_count, int32_t ear, int32_t blocks, int32_t tones, int32_t judges, const float *prior, int32_t prior_count);
void pronunciation_clear(void);

/// Audio is 16 kHz mono in -1..1. The sounds of all syllables follow each other, counts[i] of them for syllable i.
/// Returns out_count numbers for pronunciation_free, or null if the recording is too short: T, the pitch of T steps of
/// 10 ms, and for each syllable start, end, start and end of its tone (steps of 20 ms, start -1 if it was not said) and
/// the log chances of 21 consonants, 40 vowels and 5 tones.
float *pronunciation_score(const float *audio, int32_t length, const int32_t *sounds, const int32_t *counts, int32_t syllables, int32_t wide_tone, int32_t wide_sound, int32_t *out_count);
void pronunciation_free(float *result);

#ifdef __cplusplus
}
#endif
