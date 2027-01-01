// JNI bridge between VoiceEngine.kt and TinyASR (Apache-2.0). Built by build.sh; the app ships only the result.
#define _GNU_SOURCE
#include <jni.h>
#include <malloc.h>
#include <sched.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#include "tinyasr.h"
#include "tinylid.h"

#define NAME(f) Java_com_keyora_ime_voice_VoiceEngine_##f

static double now(void) {
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return t.tv_sec + t.tv_nsec / 1e9;
}

// Keeps this thread, and the ones it starts, on the fastest cores
static int pin_to_big_cores(void) {
    int cap[CPU_SETSIZE], n = 0, max = 0, big = 0;
    for (; n < CPU_SETSIZE; n++) {
        char path[64];
        snprintf(path, sizeof path, "/sys/devices/system/cpu/cpu%d/cpu_capacity", n);
        FILE *f = fopen(path, "r");
        if (f == NULL) break;
        if (fscanf(f, "%d", &cap[n]) != 1) cap[n] = 0;
        fclose(f);
        if (cap[n] > max) max = cap[n];
    }
    cpu_set_t set;
    CPU_ZERO(&set);
    for (int i = 0; i < n; i++)
        if (max > 0 && cap[i] * 10 >= max * 9) { CPU_SET(i, &set); big++; }
    if (big > 0) sched_setaffinity(0, sizeof set, &set);
    return big;
}

// Bytes, not a jstring: JNI strings aren't plain UTF-8
static jbyteArray bytes(JNIEnv *env, const char *s) {
    if (s == NULL) return NULL;
    jsize n = (jsize) strlen(s);
    jbyteArray a = (*env)->NewByteArray(env, n);
    if (a != NULL) (*env)->SetByteArrayRegion(env, a, 0, n, (const jbyte *) s);
    return a;
}

static void fail(JNIEnv *env, const char *err) {
    jclass c = (*env)->FindClass(env, "java/io/IOException");
    if (c != NULL) (*env)->ThrowNew(env, c, err);
}

JNIEXPORT jlong JNICALL NAME(load)(JNIEnv *env, jclass self, jstring model, jstring vad) {
    char err[256] = "";
    const char *m = (*env)->GetStringUTFChars(env, model, NULL);
    const char *v = (*env)->GetStringUTFChars(env, vad, NULL);
    tinyasr_models *models = m != NULL && v != NULL ? tinyasr_load_file(m, v, err, sizeof err) : NULL;
    if (m != NULL) (*env)->ReleaseStringUTFChars(env, model, m);
    if (v != NULL) (*env)->ReleaseStringUTFChars(env, vad, v);
    if (models == NULL) { fail(env, err); return 0; }
    int big = pin_to_big_cores();
    tinyasr_set_threads(models, big > 2 ? 2 : big > 0 ? big : 1);
    return (jlong) models;
}

JNIEXPORT void JNICALL NAME(free)(JNIEnv *env, jclass self, jlong models) {
    tinyasr_free((tinyasr_models *) models);
    // Hand the memory back to the phone now rather than keep it for later
    mallopt(M_PURGE, 0);
}

JNIEXPORT jlong JNICALL NAME(open)(JNIEnv *env, jclass self, jlong models, jstring lang, jboolean lowCpu, jstring names, jfloat strength) {
    char err[256] = "";
    const char *l = (*env)->GetStringUTFChars(env, lang, NULL);
    if (l == NULL) return 0;
    tinyasr_session *s = tinyasr_session_new((tinyasr_models *) models, l, now, 0, lowCpu, err, sizeof err);
    (*env)->ReleaseStringUTFChars(env, lang, l);
    if (s == NULL) { fail(env, err); return 0; }
    const char *w = (*env)->GetStringUTFChars(env, names, NULL);
    if (w == NULL) { tinyasr_session_free(s); return 0; }
    // As the description, the only one of the three whose words aren't also joined into pairs or weighted up
    tinyasr_session_set_context(s, NULL, w, NULL, strength);
    (*env)->ReleaseStringUTFChars(env, names, w);
    return (jlong) s;
}

JNIEXPORT jbyteArray JNICALL NAME(push)(JNIEnv *env, jclass self, jlong session, jfloatArray pcm, jint n) {
    if (n < 0 || n > (*env)->GetArrayLength(env, pcm)) return NULL;
    jfloat *p = (*env)->GetFloatArrayElements(env, pcm, NULL);
    if (p == NULL) return NULL;
    const char *out = tinyasr_session_push((tinyasr_session *) session, p, (size_t) n);
    (*env)->ReleaseFloatArrayElements(env, pcm, p, JNI_ABORT);
    return bytes(env, out);
}

JNIEXPORT jbyteArray JNICALL NAME(finish)(JNIEnv *env, jclass self, jlong session) {
    return bytes(env, tinyasr_session_finish((tinyasr_session *) session));
}

JNIEXPORT void JNICALL NAME(close)(JNIEnv *env, jclass self, jlong session) {
    tinyasr_session_free((tinyasr_session *) session);
}

static uint8_t *read_all(JNIEnv *env, jstring path, size_t *len) {
    const char *p = (*env)->GetStringUTFChars(env, path, NULL);
    if (p == NULL) return NULL;
    FILE *f = fopen(p, "rb");
    (*env)->ReleaseStringUTFChars(env, path, p);
    if (f == NULL) return NULL;
    uint8_t *data = NULL;
    long n;
    if (fseek(f, 0, SEEK_END) == 0 && (n = ftell(f)) > 0 && (data = malloc((size_t) n)) != NULL) {
        rewind(f);
        *len = fread(data, 1, (size_t) n, f);
        if (*len != (size_t) n) { free(data); data = NULL; }
    }
    fclose(f);
    return data;
}

JNIEXPORT jlong JNICALL NAME(loadDetector)(JNIEnv *env, jclass self, jstring model, jstring vad) {
    size_t n = 0, vn = 0;
    uint8_t *m = read_all(env, model, &n), *v = read_all(env, vad, &vn);
    TinylidModel *lid = m != NULL && v != NULL ? tinylid_load(m, n) : NULL;
    if (lid != NULL && tinylid_set_vad(lid, v, vn) != 0) { tinylid_free(lid); lid = NULL; }
    free(m);
    free(v);
    if (lid == NULL) fail(env, "The language detector didn't load");
    return (jlong) lid;
}

JNIEXPORT void JNICALL NAME(freeDetector)(JNIEnv *env, jclass self, jlong detector) {
    tinylid_free((TinylidModel *) detector);
}

// "1.52 bn 0.931 hi 0.020 ...": seconds of speech, then each language that may have been spoken
JNIEXPORT jbyteArray JNICALL NAME(detect)(JNIEnv *env, jclass self, jlong detector, jfloatArray pcm, jint n) {
    const TinylidModel *lid = (const TinylidModel *) detector;
    if (lid == NULL || n <= 0 || n > (*env)->GetArrayLength(env, pcm)) return NULL;
    uint32_t count = tinylid_num_languages(lid);
    float *speech = malloc((size_t) n * sizeof *speech), *p = malloc(count * sizeof *p);
    size_t size = 32 + count * 32, at = 0;
    char *out = malloc(size);
    jfloat *x = (*env)->GetFloatArrayElements(env, pcm, NULL);
    jbyteArray result = NULL;
    if (speech != NULL && p != NULL && out != NULL && x != NULL) {
        int64_t heard = tinylid_speech(lid, x, (size_t) n, speech);
        if (heard > 0 && tinylid_predict(lid, speech, (size_t) heard, 16000, 0, p) == 0) {
            at = (size_t) snprintf(out, size, "%.2f", heard / 16000.0);
            for (uint32_t i = 0; i < count && at < size; i++)
                if (p[i] >= 0.005f) at += (size_t) snprintf(out + at, size - at, " %s %.3f", tinylid_language(lid, i), p[i]);
            if (at < size) result = bytes(env, out);
        }
    }
    if (x != NULL) (*env)->ReleaseFloatArrayElements(env, pcm, x, JNI_ABORT);
    free(speech);
    free(p);
    free(out);
    return result;
}
