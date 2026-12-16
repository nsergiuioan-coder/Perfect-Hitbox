#include <jni.h>
#include <stdbool.h>
#include <stddef.h>

extern bool supported(void);
extern bool ph_bounds(const jdouble *, size_t, jdouble *);
extern jint ph_nearest(const jdouble *, size_t, const jint *, size_t, const jdouble *, jdouble *);

// Limit work in critical regions even for caller-supplied geometry.
static bool valid(jsize n, jsize triples) {
    return n > 0 && n % 3 == 0 && n <= 3 * triples;
}

JNIEXPORT jboolean JNICALL Java_perfecthitbox_NativeGeometry_probe(JNIEnv *env, jclass cls) {
    return supported();
}

JNIEXPORT jboolean JNICALL Java_perfecthitbox_NativeGeometry_reduce(
    JNIEnv *env, jclass cls, jdoubleArray xyz, jdoubleArray result) {
    if (!xyz || !result || !supported() || (*env)->GetArrayLength(env,result) != 6) return JNI_FALSE;
    jsize n = (*env)->GetArrayLength(env,xyz);
    if (!valid(n, 65536)) return JNI_FALSE;
    jdouble out[6] = {0};
    jdouble *p = (*env)->GetPrimitiveArrayCritical(env,xyz,NULL);
    if (!p) return JNI_FALSE;
    bool ok = ph_bounds(p,n,out);
    (*env)->ReleasePrimitiveArrayCritical(env,xyz,p,JNI_ABORT);
    if (ok) (*env)->SetDoubleArrayRegion(env,result,0,6,out);
    return ok;
}

JNIEXPORT jint JNICALL Java_perfecthitbox_NativeGeometry_trace(
    JNIEnv *env, jclass cls, jdoubleArray xyz, jintArray ids, jdouble ox, jdouble oy, jdouble oz,
    jdouble dx, jdouble dy, jdouble dz, jdouble reach, jdouble limit, jdoubleArray result) {
    if (!xyz || !ids || !result || !supported() || (*env)->GetArrayLength(env,result) != 1) return -3;
    jsize n = (*env)->GetArrayLength(env,xyz);
    jsize m = (*env)->GetArrayLength(env,ids);
    if (!valid(n,65536) || !valid(m,16384)) return -3;
    jdouble ray[8] = {ox,oy,oz,dx,dy,dz,reach,limit};
    jdouble distance = 0;
    jint face = -3;
    jdouble *p = (*env)->GetPrimitiveArrayCritical(env,xyz,NULL);
    if (!p) return -3;
    jint *indices = (*env)->GetPrimitiveArrayCritical(env,ids,NULL);
    if (indices) {
        face = ph_nearest(p,n,indices,m,ray,&distance);
        (*env)->ReleasePrimitiveArrayCritical(env,ids,indices,JNI_ABORT);
    }
    (*env)->ReleasePrimitiveArrayCritical(env,xyz,p,JNI_ABORT);
    if (face >= 0) (*env)->SetDoubleArrayRegion(env,result,0,1,&distance);
    return face;
}
