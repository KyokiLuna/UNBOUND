#include <jni.h>
#include <stdint.h>
#include <stddef.h>

extern void pack_sections(uint64_t*, size_t);
extern void pack_dictionaries(uint64_t*, size_t);
JNIEXPORT jint JNICALL Java_PackBatch_packNative(JNIEnv *env, jclass type, jlongArray data, jint n, jboolean dictionary) {
    if (!data || n <= 0 || n > 256 || (*env)->GetArrayLength(env, data) < n * 257) return -1;
    jboolean copy;
    void *p = (*env)->GetPrimitiveArrayCritical(env, data, &copy);
    if (!p) return -2;
    if (dictionary) pack_dictionaries(p, n);
    else pack_sections(p, n);
    (*env)->ReleasePrimitiveArrayCritical(env, data, p, 0);
    return copy;
}
