#include <jni.h>
#include <stdint.h>

extern int32_t vein_points(double *, uint32_t, int32_t, int32_t, int32_t, int32_t,
                           int32_t, int32_t, int32_t, int32_t *, uint32_t);

JNIEXPORT jint JNICALL Java_dev_kyoki_unbound_worldgen_VeinTrial_points(
        JNIEnv *env, jclass type, jdoubleArray spheres, jint n, jint x, jint y, jint z,
        jint w, jint h, jint bottom, jint top, jintArray output) {
    if (!spheres || !output || n < 0 || n > 64 || (*env)->GetArrayLength(env, spheres) < 4*n) return -1;
    jdouble input[256];
    jint positions[16384];
    (*env)->GetDoubleArrayRegion(env, spheres, 0, 4*n, input);
    if ((*env)->ExceptionCheck(env)) return -1;
    jint capacity = (*env)->GetArrayLength(env, output);
    if (capacity > 16384) capacity = 16384;
    jint size = vein_points(input, n, x,y,z,w,h,bottom,top,positions,capacity);
    if (size > 0 && size <= capacity) (*env)->SetIntArrayRegion(env, output, 0, size, positions);
    return size;
}
