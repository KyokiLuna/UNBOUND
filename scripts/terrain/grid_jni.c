#include <jni.h>
#include <stdint.h>

extern int grid_batch(void *, uint64_t, uint32_t);

JNIEXPORT jint JNICALL Java_TerrainBatch_generate(JNIEnv *env, jclass type, jobject buffer, jint count) {
    if (!buffer || count <= 0 || count > 256) return -1;
    jlong bytes = (*env)->GetDirectBufferCapacity(env, buffer);
    if (bytes <= 0) return -2;
    void *data = (*env)->GetDirectBufferAddress(env, buffer);
    if (!data || (uintptr_t)data % 8 != 0) return -3;
    return grid_batch(data, bytes, count);
}
