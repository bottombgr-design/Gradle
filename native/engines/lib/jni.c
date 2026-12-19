// JNI adapter for org.netplatform.engines.wireguard.JniWireGuardBridge.
#include <jni.h>
#include <pthread.h>
#include <stdint.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "np_wg.h"
#include "_cgo_export.h"

#define MAX_TUNNELS 8

typedef struct {
    int handle;       /* 0 = slot free */
    jobject callbacks; /* global reference */
} Slot;

static JavaVM *g_vm;
static jmethodID g_protect;
static jmethodID g_log;
static pthread_key_t g_detach_key;
static pthread_once_t g_key_once = PTHREAD_ONCE_INIT;
static pthread_mutex_t g_slots_mu = PTHREAD_MUTEX_INITIALIZER;
static Slot g_slots[MAX_TUNNELS];

static void detach_thread(void *unused) {
    (void)unused;
    if (g_vm) (*g_vm)->DetachCurrentThread(g_vm);
}

static void make_key(void) { pthread_key_create(&g_detach_key, detach_thread); }

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    g_vm = vm;
    return JNI_VERSION_1_6;
}

/* Attach the calling (Go) thread once; it is detached when the thread exits. */
static JNIEnv *env_for_this_thread(void) {
    JNIEnv *env = NULL;
    if ((*g_vm)->GetEnv(g_vm, (void **)&env, JNI_VERSION_1_6) == JNI_OK) return env;
    pthread_once(&g_key_once, make_key);
    if ((*g_vm)->AttachCurrentThread(g_vm, &env, NULL) != JNI_OK) return NULL;
    pthread_setspecific(g_detach_key, (void *)1);
    return env;
}

static int protect_cb(void *ctx, int fd) {
    JNIEnv *env = env_for_this_thread();
    if (!env || !ctx) return 0;
    jboolean ok = (*env)->CallBooleanMethod(env, (jobject)ctx, g_protect, (jint)fd);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return 0;
    }
    return ok ? 1 : 0;
}

static void log_cb(void *ctx, int level, const char *msg) {
    JNIEnv *env = env_for_this_thread();
    if (!env || !ctx) return;
    jstring s = (*env)->NewStringUTF(env, msg);
    if (!s) {
        (*env)->ExceptionClear(env);
        return;
    }
    (*env)->CallVoidMethod(env, (jobject)ctx, g_log, (jint)level, s);
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    (*env)->DeleteLocalRef(env, s);
}

JNIEXPORT jstring JNICALL
Java_org_netplatform_engines_wireguard_JniWireGuardBridge_nativeVersion(JNIEnv *env, jobject self) {
    (void)self;
    char *v = np_wg_version();
    jstring s = (*env)->NewStringUTF(env, v);
    np_wg_free(v);
    return s;
}

/* Returns the handle (> 0) or a negative error code from main.go. */
JNIEXPORT jint JNICALL
Java_org_netplatform_engines_wireguard_JniWireGuardBridge_nativeTurnOn(
        JNIEnv *env, jobject self, jstring uapi, jint mtu, jobject callbacks) {
    (void)self;
    if (!uapi || !callbacks) return -1;
    pthread_mutex_lock(&g_slots_mu);
    if (!g_protect) {
        /* Resolve on the interface, not on the object's class: the IDs then work for every
         * implementation. Resolving on the first object's class made a second implementing
         * class abort under CheckJNI. */
        jclass cls = (*env)->FindClass(env, "org/netplatform/engines/wireguard/NativeCallbacks");
        if (!cls) {
            pthread_mutex_unlock(&g_slots_mu);
            (*env)->ExceptionClear(env);
            return -4;
        }
        g_protect = (*env)->GetMethodID(env, cls, "protect", "(I)Z");
        g_log = (*env)->GetMethodID(env, cls, "log", "(ILjava/lang/String;)V");
        (*env)->DeleteLocalRef(env, cls);
        if (!g_protect || !g_log) {
            g_protect = NULL;
            g_log = NULL;
            pthread_mutex_unlock(&g_slots_mu);
            (*env)->ExceptionClear(env);
            return -4;
        }
    }
    int free_slot = -1;
    for (int i = 0; i < MAX_TUNNELS; i++) {
        if (g_slots[i].handle == 0 && g_slots[i].callbacks == NULL) { free_slot = i; break; }
    }
    if (free_slot < 0) {
        pthread_mutex_unlock(&g_slots_mu);
        return -4;
    }
    jobject ref = (*env)->NewGlobalRef(env, callbacks);
    g_slots[free_slot].callbacks = ref; /* reserve while starting */
    pthread_mutex_unlock(&g_slots_mu);

    const char *cfg = (*env)->GetStringUTFChars(env, uapi, NULL);
    if (!cfg) {
        pthread_mutex_lock(&g_slots_mu);
        g_slots[free_slot].callbacks = NULL;
        pthread_mutex_unlock(&g_slots_mu);
        (*env)->DeleteGlobalRef(env, ref);
        return -4;
    }
    int handle = np_wg_turn_on((char *)cfg, mtu, protect_cb, log_cb, (void *)ref);
    /* Best effort: wipe the native copy of the configuration (it contains the private key). */
    memset((void *)cfg, 0, strlen(cfg));
    (*env)->ReleaseStringUTFChars(env, uapi, cfg);

    pthread_mutex_lock(&g_slots_mu);
    if (handle > 0) {
        g_slots[free_slot].handle = handle;
    } else {
        g_slots[free_slot].callbacks = NULL;
    }
    pthread_mutex_unlock(&g_slots_mu);
    if (handle <= 0) (*env)->DeleteGlobalRef(env, ref);
    return handle;
}

JNIEXPORT void JNICALL
Java_org_netplatform_engines_wireguard_JniWireGuardBridge_nativeTurnOff(JNIEnv *env, jobject self, jint handle) {
    (void)self;
    np_wg_turn_off(handle); /* returns after the engine stopped; no callback can run after this */
    pthread_mutex_lock(&g_slots_mu);
    for (int i = 0; i < MAX_TUNNELS; i++) {
        if (g_slots[i].handle == handle && handle != 0) {
            jobject ref = g_slots[i].callbacks;
            g_slots[i].handle = 0;
            g_slots[i].callbacks = NULL;
            pthread_mutex_unlock(&g_slots_mu);
            if (ref) (*env)->DeleteGlobalRef(env, ref);
            return;
        }
    }
    pthread_mutex_unlock(&g_slots_mu);
}

JNIEXPORT jboolean JNICALL
Java_org_netplatform_engines_wireguard_JniWireGuardBridge_nativeWrite(
        JNIEnv *env, jobject self, jint handle, jbyteArray packet, jint length) {
    (void)self;
    if (!packet || length <= 0 || length > (*env)->GetArrayLength(env, packet)) return JNI_FALSE;
    uint8_t *tmp = (uint8_t *)malloc((size_t)length);
    if (!tmp) return JNI_FALSE;
    (*env)->GetByteArrayRegion(env, packet, 0, length, (jbyte *)tmp);
    int ok = (*env)->ExceptionCheck(env) ? 0 : np_wg_write(handle, tmp, length);
    free(tmp);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_org_netplatform_engines_wireguard_JniWireGuardBridge_nativeRead(
        JNIEnv *env, jobject self, jint handle, jbyteArray buffer, jint timeoutMs) {
    (void)self;
    if (!buffer) return -1;
    jsize cap = (*env)->GetArrayLength(env, buffer);
    if (cap <= 0) return -1;
    uint8_t *tmp = (uint8_t *)malloc((size_t)cap);
    if (!tmp) return -1;
    int n = np_wg_read(handle, tmp, cap, timeoutMs); /* blocks; no array is pinned meanwhile */
    if (n > 0) (*env)->SetByteArrayRegion(env, buffer, 0, n, (const jbyte *)tmp);
    free(tmp);
    return n;
}

JNIEXPORT jstring JNICALL
Java_org_netplatform_engines_wireguard_JniWireGuardBridge_nativeStats(JNIEnv *env, jobject self, jint handle) {
    (void)self;
    char *s = np_wg_stats(handle);
    if (!s) return NULL;
    jstring js = (*env)->NewStringUTF(env, s);
    np_wg_free(s);
    return js;
}

/* ---- Xray: org.netplatform.engines.xray.JniXrayBridge ---------------------------------------
 * One Xray engine runs per process, so there is one callbacks reference and one error buffer. */

static jmethodID g_xr_protect;
static jobject g_xr_callbacks;     /* global reference, held while an engine runs */
static char g_xr_error[320];
static pthread_mutex_t g_xr_mu = PTHREAD_MUTEX_INITIALIZER;

static int xr_protect_cb(void *ctx, int fd) {
    JNIEnv *env = env_for_this_thread();
    if (!env || !ctx) return 0;
    jboolean ok = (*env)->CallBooleanMethod(env, (jobject)ctx, g_xr_protect, (jint)fd);
    if ((*env)->ExceptionCheck(env)) {
        (*env)->ExceptionClear(env);
        return 0;
    }
    return ok ? 1 : 0;
}

JNIEXPORT jint JNICALL
Java_org_netplatform_engines_xray_JniXrayBridge_nativeStart(
        JNIEnv *env, jobject self, jstring config, jint mtu, jobject callbacks) {
    (void)self;
    if (!config || !callbacks) return -1;
    pthread_mutex_lock(&g_xr_mu);
    if (!g_xr_protect) {
        /* Resolved on the interface so any implementing class works (see nativeTurnOn). */
        jclass cls = (*env)->FindClass(env, "org/netplatform/engines/xray/XrayCallbacks");
        if (!cls) {
            pthread_mutex_unlock(&g_xr_mu);
            (*env)->ExceptionClear(env);
            return -4;
        }
        g_xr_protect = (*env)->GetMethodID(env, cls, "protect", "(I)Z");
        (*env)->DeleteLocalRef(env, cls);
        if (!g_xr_protect) {
            pthread_mutex_unlock(&g_xr_mu);
            (*env)->ExceptionClear(env);
            return -4;
        }
    }
    if (g_xr_callbacks) { /* an engine already runs; the native side would refuse too */
        pthread_mutex_unlock(&g_xr_mu);
        snprintf(g_xr_error, sizeof g_xr_error, "an Xray engine is already running");
        return -5;
    }
    jobject ref = (*env)->NewGlobalRef(env, callbacks);
    g_xr_callbacks = ref;
    pthread_mutex_unlock(&g_xr_mu);

    const char *cfg = (*env)->GetStringUTFChars(env, config, NULL);
    if (!cfg) {
        pthread_mutex_lock(&g_xr_mu);
        g_xr_callbacks = NULL;
        pthread_mutex_unlock(&g_xr_mu);
        (*env)->DeleteGlobalRef(env, ref);
        return -4;
    }
    char err[320];
    int handle = np_xr_start((char *)cfg, mtu, xr_protect_cb, (void *)ref, err, (int)sizeof err);
    /* Best effort: wipe the native copy of the configuration (it holds identities and keys). */
    memset((void *)cfg, 0, strlen(cfg));
    (*env)->ReleaseStringUTFChars(env, config, cfg);

    pthread_mutex_lock(&g_xr_mu);
    memcpy(g_xr_error, err, sizeof g_xr_error);
    if (handle <= 0) g_xr_callbacks = NULL;
    pthread_mutex_unlock(&g_xr_mu);
    if (handle <= 0) (*env)->DeleteGlobalRef(env, ref);
    return handle;
}

JNIEXPORT jstring JNICALL
Java_org_netplatform_engines_xray_JniXrayBridge_nativeLastError(JNIEnv *env, jobject self) {
    (void)self;
    char msg[320];
    pthread_mutex_lock(&g_xr_mu);
    memcpy(msg, g_xr_error, sizeof msg);
    pthread_mutex_unlock(&g_xr_mu);
    msg[sizeof msg - 1] = 0;
    return msg[0] ? (*env)->NewStringUTF(env, msg) : NULL;
}

JNIEXPORT void JNICALL
Java_org_netplatform_engines_xray_JniXrayBridge_nativeStop(JNIEnv *env, jobject self, jint handle) {
    (void)self;
    np_xr_stop(handle); /* returns after Xray stopped; no protect callback can run after this */
    pthread_mutex_lock(&g_xr_mu);
    jobject ref = g_xr_callbacks;
    g_xr_callbacks = NULL;
    pthread_mutex_unlock(&g_xr_mu);
    if (ref) (*env)->DeleteGlobalRef(env, ref);
}

JNIEXPORT jboolean JNICALL
Java_org_netplatform_engines_xray_JniXrayBridge_nativeSend(
        JNIEnv *env, jobject self, jint handle, jbyteArray packet, jint length) {
    (void)self;
    if (!packet || length <= 0 || length > (*env)->GetArrayLength(env, packet)) return JNI_FALSE;
    uint8_t *tmp = (uint8_t *)malloc((size_t)length);
    if (!tmp) return JNI_FALSE;
    (*env)->GetByteArrayRegion(env, packet, 0, length, (jbyte *)tmp);
    int ok = (*env)->ExceptionCheck(env) ? 0 : np_xr_send(handle, tmp, length);
    free(tmp);
    return ok ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jint JNICALL
Java_org_netplatform_engines_xray_JniXrayBridge_nativeReceive(
        JNIEnv *env, jobject self, jint handle, jbyteArray buffer, jint timeoutMs) {
    (void)self;
    if (!buffer) return -1;
    jsize cap = (*env)->GetArrayLength(env, buffer);
    if (cap <= 0) return -1;
    uint8_t *tmp = (uint8_t *)malloc((size_t)cap);
    if (!tmp) return -1;
    int n = np_xr_receive(handle, tmp, cap, timeoutMs); /* blocks; no array is pinned meanwhile */
    if (n > 0) (*env)->SetByteArrayRegion(env, buffer, 0, n, (const jbyte *)tmp);
    free(tmp);
    return n;
}

JNIEXPORT jstring JNICALL
Java_org_netplatform_engines_xray_JniXrayBridge_nativeStats(JNIEnv *env, jobject self, jint handle) {
    (void)self;
    char *s = np_xr_stats(handle);
    if (!s) return NULL;
    jstring js = (*env)->NewStringUTF(env, s);
    np_wg_free(s);
    return js;
}
