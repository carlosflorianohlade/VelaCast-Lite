#include <jni.h>
#include <pthread.h>
#include <stdatomic.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include "local.h"
#include "raop.h"

#define JNI(name) Java_dev_lumacast_tv_Engine_##name
// Lifecycle and record calls are serialized on the control executor.
// All UxPlay workers are stopped before dropping the JNI global reference.
typedef struct {
    jobject target;
    jmethodID deliver;
    raop_t *server;
    dnssd_t *dns;
    atomic_bool paired;
    atomic_bool closing;
    atomic_bool requested;
} Receiver;

static JavaVM *vm;
static pthread_key_t attached;
static Receiver *active;
static void detach(void *value) { (void)value; (*vm)->DetachCurrentThread(vm); }

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *java, void *reserved) {
    (void)reserved;
    vm = java;
    return pthread_key_create(&attached, detach) ? JNI_ERR : JNI_VERSION_1_6;
}

static JNIEnv *environment(void) {
    JNIEnv *env = NULL;
    if ((*vm)->GetEnv(vm, (void **)&env, JNI_VERSION_1_6) == JNI_OK) return env;
    if ((*vm)->AttachCurrentThread(vm, (void *)&env, NULL) != JNI_OK) return NULL;
    if (pthread_setspecific(attached, vm)) {
        detach(vm);
        return NULL;
    }
    return env;
}

static jbyteArray bytes(JNIEnv *env, const void *buf, int n) {
    jbyteArray a = (*env)->NewByteArray(env, n);
    if (a) (*env)->SetByteArrayRegion(env, a, 0, n, (const jbyte *)buf);
    return a;
}

static void emit(Receiver *r, int kind, jlong arg, const void *data, int size) {
    if (atomic_load(&r->closing)) return;
    JNIEnv *env = environment();
    if (!env) return;
    jbyteArray a = data ? bytes(env, data, size) : NULL;
    if (!(*env)->ExceptionCheck(env))
        (*env)->CallVoidMethod(env, r->target, r->deliver, (jint)kind, arg, a);
    if ((*env)->ExceptionCheck(env)) (*env)->ExceptionClear(env);
    if (a) (*env)->DeleteLocalRef(env, a);
}

static void audio(void *p, raop_ntp_t *clock, audio_decode_struct *a) {
    (void)clock;
    Receiver *r = p;
    if (!atomic_load(&r->paired) || !a->data || a->data_len <= 0 || a->data_len > 65536) return;
    if (a->ct == 1 || a->ct == 2 || a->ct == 4 || a->ct == 8)
        emit(p, a->ct, a->ntp_time_local / 1000, a->data, a->data_len);
}
static void video(void *p, raop_ntp_t *clock, video_decode_struct *v) {
    (void)clock;
    Receiver *r = p;
    if (!atomic_load(&r->paired) || !v->data || v->data_len <= 0 || v->data_len > 2097152) return;
    emit(p, v->is_h265 ? 265 : 264, v->ntp_time_local / 1000, v->data, v->data_len);
}
static void size_changed(void *p, float *sw, float *sh, float *w, float *h) {
    (void)sw; (void)sh;
    if (*w >= 16 && *h >= 16 && *w <= 1920 && *h <= 1920 && *w * *h <= 2073600)
        emit(p, -1, ((jlong)*w << 16) | (int)*h, NULL, 0);
    else emit(p, -6, 0, NULL, 0);
}
static void display(void *p, char *digits) {
    Receiver *r = p;
    if (!atomic_load(&r->paired) && !atomic_exchange(&r->requested, true))
        emit(p, -2, atoi(digits), NULL, 0);
}
// Called only by the upstream PIN success branch. Keep no client keys.
bool luma_paired(void *p) {
    Receiver *r = p;
    if (!atomic_load(&r->requested) || atomic_exchange(&r->paired, true)) return false;
    emit(p, -3, 0, NULL, 0);
    return true;
}
// Registered clients are disabled: pair-verify must match the PIN-paired key.
static bool reject_registered(void *p, const char *pk) { (void)p; (void)pk; return false; }
static void running(void *p, bool on) {
    Receiver *r = p;
    if (!on && atomic_exchange(&r->paired, false)) emit(p, -4, 0, NULL, 0);
}
static void volume(void *p, float db) {
    if (db >= -144 && db <= 0) emit(p, -5, (int)(db * 100), NULL, 0);
}
static double initial(void *p) { (void)p; return 0.0; }
static void flush_audio(void *p) { emit(p, -7, 0, NULL, 0); }
static void idle(void *p) { (void)p; }
static void reset(void *p, reset_type_t why) { (void)p; (void)why; }
static void lost(void *p, int why) { (void)why; running(p, false); }
static int codec(void *p, video_codec_t c) { (void)p; return c == VIDEO_CODEC_UNKNOWN ? -1 : 0; }
static void silent(void *p, int level, const char *msg) { (void)p; (void)level; (void)msg; }

JNIEXPORT void JNICALL JNI(stop)(JNIEnv *env, jobject self) {
    Receiver *r = active;
    if (!r || !(*env)->IsSameObject(env, self, r->target)) return;
    atomic_store(&r->closing, true);
    network_close();
    if (r->server) raop_destroy(r->server);
    if (r->dns) {
        dnssd_unregister_raop(r->dns);
        dnssd_unregister_airplay(r->dns);
        dnssd_destroy(r->dns);
    }
    (*env)->DeleteGlobalRef(env, r->target);
    free(r);
    active = NULL;
}

JNIEXPORT jint JNICALL JNI(start)(JNIEnv *env, jobject self, jint ip, jint prefix,
        jint gateway, jbyteArray id, jint code, jboolean hevc, jint fps) {
    if (active || !id || (*env)->GetArrayLength(env,id) != 6 || code < 0 || code > 9999) return 0;
    jmethodID method = (*env)->GetMethodID(env, (*env)->GetObjectClass(env, self), "deliver", "(IJ[B)V");
    if (!method || !network_open(ip, prefix, gateway)) return 0;
    Receiver *r = calloc(1,sizeof(*r));
    if (!r || !(r->target = (*env)->NewGlobalRef(env, self))) {
        free(r);
        network_close();
        return 0;
    }
    active = r;
    r->deliver = method;
    unsigned char hw[6];
    (*env)->GetByteArrayRegion(env, id, 0, 6, (jbyte *)hw);
    char addr[18];
    snprintf(addr, sizeof(addr), "%02X:%02X:%02X:%02X:%02X:%02X", hw[0],hw[1],hw[2],hw[3],hw[4],hw[5]);
    int error = 0;
    static const char name[] = "VelaCast Lite";
    r->dns = dnssd_init(name, sizeof(name) - 1, (char *)hw, 6, &error, 1);
    if (!r->dns || error) goto fail;
    const int off[] = {0,1,4,5,13,15,16,17};
    for (size_t i=0; i<sizeof(off)/sizeof(*off); ++i) dnssd_set_airplay_features(r->dns,off[i],0);
    dnssd_set_airplay_features(r->dns,27,1);
    dnssd_set_airplay_features(r->dns,42,hevc ? 1 : 0);
    raop_callbacks_t cb = {
        .cls=r, .audio_process=audio, .video_process=video, .video_report_size=size_changed,
        .video_set_codec=codec, .audio_set_client_volume=initial, .audio_set_volume=volume,
        .conn_feedback=idle, .conn_reset=lost, .video_reset=reset, .video_pause=idle,
        .video_resume=idle, .mirror_video_running=running, .audio_flush=flush_audio,
        .display_pin=display, .check_register=reject_registered
    };
    r->server = raop_init(&cb);
    if (!r->server) goto fail;
    raop_set_log_callback(r->server, silent, NULL);
    raop_set_log_level(r->server, 0);
    if (raop_init2(r->server, 0, addr, "")) goto fail;
    raop_set_plist(r->server, "pin", 10000 + code);
    raop_set_plist(r->server, "hls", 0);
    raop_set_plist(r->server, "width", 1920);
    raop_set_plist(r->server, "height", 1080);
    raop_set_plist(r->server, "refreshRate", 60);
    raop_set_plist(r->server, "maxFPS", fps == 60 ? 60 : 30);
    raop_set_dnssd(r->server, r->dns);
    unsigned short port = 0;
    if (raop_start_httpd(r->server, &port) != 1 || !port) goto fail;
    raop_set_port(r->server, port);
    if (dnssd_register_raop(r->dns,port) || dnssd_register_airplay(r->dns,port)) goto fail;
    return port;
fail:
    JNI(stop)(env,self);
    return 0;
}

JNIEXPORT jbyteArray JNICALL JNI(record)(JNIEnv *env, jobject self, jboolean airplay) {
    if (!active || !(*env)->IsSameObject(env,self,active->target)) return NULL;
    int n = 0;
    const char *buf = airplay ? dnssd_get_airplay_txt(active->dns,&n) : dnssd_get_raop_txt(active->dns,&n);
    return buf && n > 0 && n <= 1024 ? bytes(env,buf,n) : NULL;
}
