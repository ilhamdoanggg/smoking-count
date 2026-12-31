/*
 * Jembatan JNI Android untuk Blood smoking_count core.
 *
 * Arsitektur:
 * 1. `sc_core_invoke` (murni C, tanpa JNI): mengurus mutex proses, registrasi thread ke runtime Blood
 *    (`blood_thread_enter`/`leave`), pola two-pass untuk fungsi baca, dan single-pass 64 KiB untuk fungsi
 *    mutasi (supaya penambahan batang tidak terpanggil dua kali). Mengembalikan `char *` dari `malloc`
 *    yang harus dibebaskan pemanggil dengan `free()`.
 * 2. Fungsi `Java_com_smokingcount_core_SmokingNative_*` (di bawah `#ifndef SC_NO_JNI`): wrapper tipis
 *    yang mengubah `jstring` <-> UTF-8 dan melempar `RuntimeException` Java bila terjadi trap/kegagalan.
 *
 * Untuk pengujian host tanpa header JNI, kompilasi dengan `-DSC_NO_JNI`.
 */

#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

#include "smoking_count.h"

#define SC_MUTATION_BUFFER_CAP 65536u

typedef enum {
    SC_OP_GET_TODAY = 1,
    SC_OP_GET_DAY = 2,
    SC_OP_ADD_STICKS = 3,
    SC_OP_SET_STICKS = 4,
    SC_OP_GET_WEEK = 5,
    SC_OP_GET_MONTH = 6,
    SC_OP_GET_HISTORY = 7,
    SC_OP_GET_SETTINGS = 8,
    SC_OP_UPDATE_SETTINGS = 9,
    SC_OP_GET_PROFILE = 10,
    SC_OP_UPDATE_PROFILE = 11
} ScOp;

static pthread_mutex_t g_sc_mutex = PTHREAD_MUTEX_INITIALIZER;

/* Dispatcher pemanggilan ke simbol @export Blood sesuai kode operasi. */
static uint64_t sc_dispatch_call(int op, const char *dir, const char *s1, const char *s2,
                                 const char *s3, int64_t n1, int64_t n2,
                                 uint8_t *out, size_t cap) {
    size_t dl = strlen(dir);
    switch (op) {
        case SC_OP_GET_TODAY:
            return smoking_get_today((const uint8_t *)dir, dl, n1, (int32_t)n2, out, cap);
        case SC_OP_GET_DAY: {
            size_t s1l = strlen(s1);
            return smoking_get_day((const uint8_t *)dir, dl, (const uint8_t *)s1, s1l, n1, (int32_t)n2, out, cap);
        }
        case SC_OP_ADD_STICKS: {
            size_t s1l = strlen(s1);
            return smoking_add_sticks((const uint8_t *)dir, dl, (const uint8_t *)s1, s1l, n1, n2, out, cap);
        }
        case SC_OP_SET_STICKS: {
            size_t s1l = strlen(s1);
            return smoking_set_sticks((const uint8_t *)dir, dl, (const uint8_t *)s1, s1l, (uint64_t)n1, n2, out, cap);
        }
        case SC_OP_GET_WEEK: {
            size_t s1l = strlen(s1), s2l = strlen(s2);
            return smoking_get_week((const uint8_t *)dir, dl, (const uint8_t *)s1, s1l,
                                    (const uint8_t *)s2, s2l, out, cap);
        }
        case SC_OP_GET_MONTH: {
            size_t s1l = strlen(s1);
            return smoking_get_month((const uint8_t *)dir, dl, (uint64_t)n1, (uint64_t)n2,
                                     (const uint8_t *)s1, s1l, out, cap);
        }
        case SC_OP_GET_HISTORY: {
            size_t s1l = strlen(s1), s2l = strlen(s2), s3l = strlen(s3);
            return smoking_get_history((const uint8_t *)dir, dl,
                                       (const uint8_t *)s1, s1l,
                                       (const uint8_t *)s2, s2l,
                                       (const uint8_t *)s3, s3l, out, cap);
        }
        case SC_OP_GET_SETTINGS:
            return smoking_get_settings((const uint8_t *)dir, dl, out, cap);
        case SC_OP_UPDATE_SETTINGS: {
            size_t s1l = strlen(s1);
            return smoking_update_settings((const uint8_t *)dir, dl, (const uint8_t *)s1, s1l, out, cap);
        }
        case SC_OP_GET_PROFILE:
            return smoking_get_profile((const uint8_t *)dir, dl, out, cap);
        case SC_OP_UPDATE_PROFILE: {
            size_t s1l = strlen(s1);
            return smoking_update_profile((const uint8_t *)dir, dl, (const uint8_t *)s1, s1l, out, cap);
        }
        default:
            return 0;
    }
}

static int sc_is_mutation(int op) {
    return op == SC_OP_ADD_STICKS || op == SC_OP_SET_STICKS || op == SC_OP_UPDATE_SETTINGS || op == SC_OP_UPDATE_PROFILE;
}

/*
 * Menjalankan satu operasi Blood secara thread-safe.
 * Mengembalikan buffer `malloc` berisi string JSON UTF-8 (NUL-terminated), atau NULL bila trap/gagal.
 * `trap_code_out` (opsional) diisi kode trap Blood (`blood_last_trap_code()`), 0 bila tidak ada trap.
 */
char *sc_core_invoke(int op, const char *dir, const char *s1, const char *s2, const char *s3,
                     int64_t n1, int64_t n2, int *trap_code_out) {
    if (trap_code_out != NULL) *trap_code_out = 0;
    if (dir == NULL || dir[0] == '\0') return NULL;
    if (s1 == NULL) s1 = "";
    if (s2 == NULL) s2 = "";
    if (s3 == NULL) s3 = "";

    pthread_mutex_lock(&g_sc_mutex);
    if (blood_thread_enter() != 0) {
        pthread_mutex_unlock(&g_sc_mutex);
        return NULL;
    }

    uint8_t *buf = NULL;
    int ok = 0;

    if (sc_is_mutation(op)) {
        /* MUTASI: panggil HANYA SEKALI agar tidak menambah/menyimpan dua kali. */
        const size_t cap = SC_MUTATION_BUFFER_CAP;
        buf = (uint8_t *)malloc(cap + 1);
        if (buf != NULL) {
            uint64_t wrote = sc_dispatch_call(op, dir, s1, s2, s3, n1, n2, buf, cap);
            if (blood_last_trap_code() == 0 && wrote > 0 && wrote <= cap) {
                buf[wrote] = '\0';
                ok = 1;
            }
        }
    } else {
        /* BACA (murni): aman dipanggil ulang bila ukuran berubah. */
        uint64_t need = sc_dispatch_call(op, dir, s1, s2, s3, n1, n2, NULL, 0);
        if (blood_last_trap_code() == 0 && need > 0 && need < (64u * 1024u * 1024u)) {
            for (int attempt = 0; attempt < 3; attempt++) {
                free(buf);
                buf = (uint8_t *)malloc((size_t)need + 1);
                if (buf == NULL) break;
                uint64_t wrote = sc_dispatch_call(op, dir, s1, s2, s3, n1, n2, buf, (size_t)need);
                if (blood_last_trap_code() != 0) break;
                if (wrote > 0 && wrote <= need) {
                    buf[wrote] = '\0';
                    ok = 1;
                    break;
                }
                /* File berubah oleh proses lain di antara dua pass: ukur ulang. */
                need = wrote;
            }
        }
    }

    int32_t trap = blood_last_trap_code();
    blood_thread_leave();
    pthread_mutex_unlock(&g_sc_mutex);

    if (trap_code_out != NULL) *trap_code_out = (int)trap;
    if (!ok) {
        free(buf);
        return NULL;
    }
    return (char *)buf;
}

#ifndef SC_NO_JNI

#include <jni.h>

static jstring sc_jni_invoke(JNIEnv *env, int op, jstring jdir, jstring js1, jstring js2, jstring js3,
                             jlong n1, jlong n2) {
    const char *dir = NULL, *s1 = NULL, *s2 = NULL, *s3 = NULL;
    char *out = NULL;
    int trap_code = 0;
    jclass ex_cls = NULL;

    if (jdir == NULL) {
        jclass cls = (*env)->FindClass(env, "java/lang/IllegalArgumentException");
        if (cls != NULL) (*env)->ThrowNew(env, cls, "dir tidak boleh null");
        return NULL;
    }

    dir = (*env)->GetStringUTFChars(env, jdir, NULL);
    if (js1 != NULL) s1 = (*env)->GetStringUTFChars(env, js1, NULL);
    if (js2 != NULL) s2 = (*env)->GetStringUTFChars(env, js2, NULL);
    if (js3 != NULL) s3 = (*env)->GetStringUTFChars(env, js3, NULL);

    if (dir == NULL || (js1 != NULL && s1 == NULL) || (js2 != NULL && s2 == NULL) || (js3 != NULL && s3 == NULL)) {
        goto cleanup;
    }

    out = sc_core_invoke(op, dir, s1, s2, s3, (int64_t)n1, (int64_t)n2, &trap_code);

cleanup:
    if (dir != NULL) (*env)->ReleaseStringUTFChars(env, jdir, dir);
    if (js1 != NULL && s1 != NULL) (*env)->ReleaseStringUTFChars(env, js1, s1);
    if (js2 != NULL && s2 != NULL) (*env)->ReleaseStringUTFChars(env, js2, s2);
    if (js3 != NULL && s3 != NULL) (*env)->ReleaseStringUTFChars(env, js3, s3);

    if (out == NULL) {
        ex_cls = (*env)->FindClass(env, "java/lang/RuntimeException");
        if (ex_cls != NULL) {
            if (trap_code != 0) {
                char msg[128];
                snprintf(msg, sizeof(msg), "Blood core trap code %d", trap_code);
                (*env)->ThrowNew(env, ex_cls, msg);
            } else {
                (*env)->ThrowNew(env, ex_cls, "Gagal memanggil Blood core (memori atau respons tidak valid)");
            }
        }
        return NULL;
    }

    jstring result = (*env)->NewStringUTF(env, out);
    free(out);
    return result;
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeGetToday(
    JNIEnv *env, jobject self, jstring dir, jlong nowUnixSec, jint offsetMinutes) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_GET_TODAY, dir, NULL, NULL, NULL, (jlong)nowUnixSec, (jlong)offsetMinutes);
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeGetDay(
    JNIEnv *env, jobject self, jstring dir, jstring date, jlong nowUnixSec, jint offsetMinutes) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_GET_DAY, dir, date, NULL, NULL, (jlong)nowUnixSec, (jlong)offsetMinutes);
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeAddSticks(
    JNIEnv *env, jobject self, jstring dir, jstring date, jlong delta, jlong nowUnixSec) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_ADD_STICKS, dir, date, NULL, NULL, (jlong)delta, (jlong)nowUnixSec);
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeSetSticks(
    JNIEnv *env, jobject self, jstring dir, jstring date, jlong sticks, jlong nowUnixSec) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_SET_STICKS, dir, date, NULL, NULL, (jlong)sticks, (jlong)nowUnixSec);
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeGetWeek(
    JNIEnv *env, jobject self, jstring dir, jstring anchorDate, jstring today) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_GET_WEEK, dir, anchorDate, today, NULL, 0, 0);
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeGetMonth(
    JNIEnv *env, jobject self, jstring dir, jlong year, jlong month, jstring today) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_GET_MONTH, dir, today, NULL, NULL, (jlong)year, (jlong)month);
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeGetHistory(
    JNIEnv *env, jobject self, jstring dir, jstring fromDate, jstring toDate, jstring today) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_GET_HISTORY, dir, fromDate, toDate, today, 0, 0);
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeGetSettings(
    JNIEnv *env, jobject self, jstring dir) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_GET_SETTINGS, dir, NULL, NULL, NULL, 0, 0);
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeUpdateSettings(
    JNIEnv *env, jobject self, jstring dir, jstring settingsJson) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_UPDATE_SETTINGS, dir, settingsJson, NULL, NULL, 0, 0);
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeGetProfile(
    JNIEnv *env, jobject self, jstring dir) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_GET_PROFILE, dir, NULL, NULL, NULL, 0, 0);
}

JNIEXPORT jstring JNICALL Java_com_smokingcount_core_SmokingNative_nativeUpdateProfile(
    JNIEnv *env, jobject self, jstring dir, jstring profileJson) {
    (void)self;
    return sc_jni_invoke(env, SC_OP_UPDATE_PROFILE, dir, profileJson, NULL, NULL, 0, 0);
}

#endif /* !SC_NO_JNI */
