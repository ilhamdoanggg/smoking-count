/* Pengujian host (macOS/Linux) untuk lapisan inti jembatan Android `smoking_jni.c`
 * tanpa membutuhkan header JNI / NDK (dikompilasi dengan -DSC_NO_JNI). */

#include <assert.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

char *sc_core_invoke(int op, const char *dir, const char *s1, const char *s2, const char *s3,
                     int64_t n1, int64_t n2, int *trap_code_out);

enum {
    SC_OP_GET_TODAY = 1,
    SC_OP_GET_DAY = 2,
    SC_OP_ADD_STICKS = 3,
    SC_OP_SET_STICKS = 4,
    SC_OP_GET_WEEK = 5,
    SC_OP_GET_MONTH = 6,
    SC_OP_GET_HISTORY = 7,
    SC_OP_GET_SETTINGS = 8,
    SC_OP_UPDATE_SETTINGS = 9
};

int main(void) {
    const char *dir = "/tmp/sc_bridge_host_test_dir";
    char path[512];
    snprintf(path, sizeof(path), "%s/smoking_count.json", dir);
    remove(path);
    int trap = 0;
    char *s = NULL;

    /* 1. Pengaturan awal default */
    s = sc_core_invoke(SC_OP_GET_SETTINGS, dir, NULL, NULL, NULL, 0, 0, &trap);
    assert(s && trap == 0 && strstr(s, "\"pack_size\":20") != NULL);
    free(s);

    /* 2. Update pengaturan (mutasi single-pass) */
    s = sc_core_invoke(SC_OP_UPDATE_SETTINGS, dir,
                       "{\"pack_size\":16,\"daily_limit_sticks\":8,\"reminder_times\":[\"20:00\",\"08:00\"]}",
                       NULL, NULL, 0, 0, &trap);
    assert(s && trap == 0 && strstr(s, "\"pack_size\":16") != NULL);
    assert(strstr(s, "\"reminder_times\":[\"08:00\",\"20:00\"]") != NULL);
    free(s);

    /* 3. add_sticks +5 harus menambah tepat 5 batang (membuktikan tidak dipanggil dua kali) */
    s = sc_core_invoke(SC_OP_ADD_STICKS, dir, "2026-12-31", NULL, NULL, 5, 1767225600, &trap);
    assert(s && trap == 0 && strstr(s, "\"sticks\":5") != NULL);
    free(s);

    /* 4. Tambah lagi +3 -> 8 batang -> status exceeded pada limit 8 */
    s = sc_core_invoke(SC_OP_ADD_STICKS, dir, "2026-12-31", NULL, NULL, 3, 1767225600, &trap);
    assert(s && trap == 0 && strstr(s, "\"sticks\":8") != NULL);
    assert(strstr(s, "\"status\":\"exceeded\"") != NULL);
    free(s);

    /* 5. Set absolut 20 batang, lalu get_today dengan timestamp & offset WIB (+420) */
    s = sc_core_invoke(SC_OP_SET_STICKS, dir, "2026-12-31", NULL, NULL, 20, 1767225600, &trap);
    assert(s && strstr(s, "\"sticks\":20") != NULL);
    free(s);

    s = sc_core_invoke(SC_OP_GET_TODAY, dir, NULL, NULL, NULL, 1798704000, 420, &trap);
    assert(s && strstr(s, "\"date\":\"2026-12-31\"") != NULL && strstr(s, "\"sticks\":20") != NULL);
    free(s);

    /* 6. get_day */
    s = sc_core_invoke(SC_OP_GET_DAY, dir, "2026-12-31", NULL, NULL, 1798704000, 420, &trap);
    assert(s && strstr(s, "\"sticks\":20") != NULL);
    free(s);

    /* 7. week, month, history */
    s = sc_core_invoke(SC_OP_GET_WEEK, dir, "2026-12-31", "2026-12-31", NULL, 0, 0, &trap);
    assert(s && strstr(s, "\"kind\":\"week\"") != NULL && strstr(s, "\"start_date\":\"2026-12-28\"") != NULL);
    free(s);

    s = sc_core_invoke(SC_OP_GET_MONTH, dir, "2026-12-31", NULL, NULL, 2026, 12, &trap);
    assert(s && strstr(s, "\"kind\":\"month\"") != NULL && strstr(s, "\"days_in_period\":31") != NULL);
    free(s);

    s = sc_core_invoke(SC_OP_GET_HISTORY, dir, "2026-12-30", "2026-12-31", "2026-12-31", 0, 0, &trap);
    assert(s && s[0] == '[' && strstr(s, "\"sticks\":20") != NULL);
    free(s);

    /* 8. Input salah -> JSON {"error": ...} (bukan NULL, bukan trap) */
    s = sc_core_invoke(SC_OP_ADD_STICKS, dir, "salah-tanggal", NULL, NULL, 1, 0, &trap);
    assert(s && trap == 0 && strstr(s, "\"error\"") != NULL);
    free(s);

    /* 9. dir kosong -> NULL (akan dilempar sebagai RuntimeException oleh wrapper JNI) */
    s = sc_core_invoke(SC_OP_GET_SETTINGS, "", NULL, NULL, NULL, 0, 0, &trap);
    assert(s == NULL);

    printf("OK: Semua pengujian lapisan C bridge Android (sc_core_invoke) LULUS\n");
    return 0;
}
