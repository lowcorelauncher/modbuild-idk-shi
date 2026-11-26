#include <jni.h>
#include <android/log.h>
#include <android/native_window_jni.h>
#include <dlfcn.h>
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <unistd.h>
#include <stdio.h>
#include <stdint.h>
#include <errno.h>

#ifndef JNI_VERSION_1_8
#define JNI_VERSION_1_8 0x00010008
#endif

#define LOG_TAG "LowCoreRuntime"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

typedef jint (*JNI_CreateJavaVM_t)(JavaVM **pvm, void **penv, void *args);

static ANativeWindow *g_native_window = NULL;
static pthread_mutex_t g_window_mutex = PTHREAD_MUTEX_INITIALIZER;
static int g_window_width = 1280;
static int g_window_height = 720;

static JavaVM *g_android_vm = NULL;
static jobject g_log_listener = NULL;
static jmethodID g_on_log_method = NULL;
static int g_pipe_fds[2] = {-1, -1};
static pthread_t g_log_thread;
static volatile int g_log_running = 0;

static void emit_log_line(const char *line) {
    if (!g_android_vm || !g_log_listener || !g_on_log_method || !line) return;
    JNIEnv *env = NULL;
    int attached = 0;
    if ((*g_android_vm)->GetEnv(g_android_vm, (void **)&env, JNI_VERSION_1_6) != JNI_OK) {
        if ((*g_android_vm)->AttachCurrentThread(g_android_vm, &env, NULL) != JNI_OK) {
            return;
        }
        attached = 1;
    }
    jstring jline = (*env)->NewStringUTF(env, line);
    if (jline) {
        (*env)->CallVoidMethod(env, g_log_listener, g_on_log_method, jline);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionClear(env);
        }
        (*env)->DeleteLocalRef(env, jline);
    }
    if (attached) {
        (*g_android_vm)->DetachCurrentThread(g_android_vm);
    }
}

static void *stdout_reader_loop(void *arg) {
    (void)arg;
    char buf[1024];
    char line[2048];
    size_t line_len = 0;

    while (g_log_running) {
        ssize_t n = read(g_pipe_fds[0], buf, sizeof(buf));
        if (n <= 0) {
            if (n < 0 && errno == EINTR) continue;
            break;
        }
        for (ssize_t i = 0; i < n; i++) {
            char c = buf[i];
            if (c == '\n' || line_len >= sizeof(line) - 2) {
                line[line_len] = '\0';
                if (line_len > 0) {
                    emit_log_line(line);
                }
                line_len = 0;
            } else if (c != '\r') {
                line[line_len++] = c;
            }
        }
    }
    return NULL;
}

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *vm, void *reserved) {
    (void)reserved;
    g_android_vm = vm;
    return JNI_VERSION_1_6;
}

JNIEXPORT void JNICALL
Java_dev_lowcore_android_core_AndroidRuntimeEngine_nativeSetEnv(
    JNIEnv *env, jclass clazz, jstring jkey, jstring jval) {
    (void)clazz;
    if (!jkey) return;
    const char *key = (*env)->GetStringUTFChars(env, jkey, NULL);
    const char *val = jval ? (*env)->GetStringUTFChars(env, jval, NULL) : "";
    if (key) {
        setenv(key, val ? val : "", 1);
        (*env)->ReleaseStringUTFChars(env, jkey, key);
    }
    if (jval && val) {
        (*env)->ReleaseStringUTFChars(env, jval, val);
    }
}

JNIEXPORT jboolean JNICALL
Java_dev_lowcore_android_core_AndroidRuntimeEngine_nativeChdir(
    JNIEnv *env, jclass clazz, jstring jpath) {
    (void)clazz;
    if (!jpath) return JNI_FALSE;
    const char *path = (*env)->GetStringUTFChars(env, jpath, NULL);
    int rc = -1;
    if (path) {
        rc = chdir(path);
        (*env)->ReleaseStringUTFChars(env, jpath, path);
    }
    return rc == 0 ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_dev_lowcore_android_core_AndroidRuntimeEngine_nativeBindSurface(
    JNIEnv *env, jclass clazz, jobject surface, jint width, jint height) {
    (void)clazz;
    pthread_mutex_lock(&g_window_mutex);
    if (g_native_window) {
        ANativeWindow_release(g_native_window);
        g_native_window = NULL;
    }
    if (surface) {
        g_native_window = ANativeWindow_fromSurface(env, surface);
        g_window_width = width > 0 ? width : 1280;
        g_window_height = height > 0 ? height : 720;
        LOGI("Bound ANativeWindow %p (%dx%d)", g_native_window, g_window_width, g_window_height);
    }
    pthread_mutex_unlock(&g_window_mutex);
}

JNIEXPORT jlong JNICALL
Java_dev_lowcore_android_core_AndroidRuntimeEngine_nativeGetWindowPtr(
    JNIEnv *env, jclass clazz) {
    (void)env;
    (void)clazz;
    pthread_mutex_lock(&g_window_mutex);
    jlong ptr = (jlong)(uintptr_t)g_native_window;
    pthread_mutex_unlock(&g_window_mutex);
    return ptr;
}

JNIEXPORT void JNICALL
Java_dev_lowcore_android_core_AndroidRuntimeEngine_nativeStartLogCapture(
    JNIEnv *env, jclass clazz, jobject listener) {
    (void)clazz;
    if (g_log_running) return;
    if (g_log_listener) {
        (*env)->DeleteGlobalRef(env, g_log_listener);
        g_log_listener = NULL;
    }
    if (!listener) return;
    jclass cls = (*env)->GetObjectClass(env, listener);
    g_on_log_method = (*env)->GetMethodID(env, cls, "onLogLine", "(Ljava/lang/String;)V");
    if (!g_on_log_method) {
        (*env)->ExceptionClear(env);
        return;
    }
    g_log_listener = (*env)->NewGlobalRef(env, listener);

    if (pipe(g_pipe_fds) == 0) {
        setvbuf(stdout, NULL, _IOLBF, 0);
        setvbuf(stderr, NULL, _IONBF, 0);
        dup2(g_pipe_fds[1], STDOUT_FILENO);
        dup2(g_pipe_fds[1], STDERR_FILENO);
        g_log_running = 1;
        pthread_create(&g_log_thread, NULL, stdout_reader_loop, NULL);
    }
}

JNIEXPORT jint JNICALL
Java_dev_lowcore_android_core_AndroidRuntimeEngine_nativeLaunchJvm(
    JNIEnv *env,
    jclass clazz,
    jstring jLibJvmPath,
    jstring jMainClass,
    jobjectArray jJvmArgs,
    jobjectArray jGameArgs
) {
    (void)clazz;
    const char *libjvm_path = (*env)->GetStringUTFChars(env, jLibJvmPath, NULL);
    const char *main_class = (*env)->GetStringUTFChars(env, jMainClass, NULL);

    if (!libjvm_path || !main_class) {
        if (libjvm_path) (*env)->ReleaseStringUTFChars(env, jLibJvmPath, libjvm_path);
        if (main_class) (*env)->ReleaseStringUTFChars(env, jMainClass, main_class);
        return -1;
    }

    LOGI("Loading Android OpenJDK runtime: %s", libjvm_path);
    void *handle = dlopen(libjvm_path, RTLD_NOW | RTLD_GLOBAL);
    if (!handle) {
        const char *err = dlerror();
        LOGE("dlopen(%s) failed: %s", libjvm_path, err ? err : "unknown");
        char msg[512];
        snprintf(msg, sizeof(msg), "[RUNTIME] Failed to load libjvm.so: %s", err ? err : "unknown");
        emit_log_line(msg);
        (*env)->ReleaseStringUTFChars(env, jLibJvmPath, libjvm_path);
        (*env)->ReleaseStringUTFChars(env, jMainClass, main_class);
        return -2;
    }

    JNI_CreateJavaVM_t create_vm = (JNI_CreateJavaVM_t)dlsym(handle, "JNI_CreateJavaVM");
    if (!create_vm) {
        LOGE("dlsym(JNI_CreateJavaVM) failed");
        emit_log_line("[RUNTIME] Symbol JNI_CreateJavaVM not found in libjvm.so");
        (*env)->ReleaseStringUTFChars(env, jLibJvmPath, libjvm_path);
        (*env)->ReleaseStringUTFChars(env, jMainClass, main_class);
        return -3;
    }

    jsize jvm_argc = jJvmArgs ? (*env)->GetArrayLength(env, jJvmArgs) : 0;
    JavaVMOption *options = (JavaVMOption *)calloc((size_t)(jvm_argc > 0 ? jvm_argc : 1), sizeof(JavaVMOption));
    char **option_strings = (char **)calloc((size_t)(jvm_argc > 0 ? jvm_argc : 1), sizeof(char *));

    for (jsize i = 0; i < jvm_argc; i++) {
        jstring jarg = (jstring)(*env)->GetObjectArrayElement(env, jJvmArgs, i);
        const char *cstr = jarg ? (*env)->GetStringUTFChars(env, jarg, NULL) : "";
        option_strings[i] = strdup(cstr ? cstr : "");
        options[i].optionString = option_strings[i];
        if (jarg && cstr) (*env)->ReleaseStringUTFChars(env, jarg, cstr);
        if (jarg) (*env)->DeleteLocalRef(env, jarg);
    }

    JavaVMInitArgs vm_args;
    vm_args.version = JNI_VERSION_1_8;
    vm_args.nOptions = jvm_argc;
    vm_args.options = options;
    vm_args.ignoreUnrecognized = JNI_TRUE;

    JavaVM *hotspot_vm = NULL;
    JNIEnv *hotspot_env = NULL;
    jint create_rc = create_vm(&hotspot_vm, (void **)&hotspot_env, &vm_args);

    for (jsize i = 0; i < jvm_argc; i++) {
        free(option_strings[i]);
    }
    free(option_strings);
    free(options);

    if (create_rc != JNI_OK || !hotspot_vm || !hotspot_env) {
        char msg[256];
        snprintf(msg, sizeof(msg), "[RUNTIME] JNI_CreateJavaVM failed (rc=%d)", (int)create_rc);
        emit_log_line(msg);
        (*env)->ReleaseStringUTFChars(env, jLibJvmPath, libjvm_path);
        (*env)->ReleaseStringUTFChars(env, jMainClass, main_class);
        return -4;
    }

    char class_name_slashed[256];
    strncpy(class_name_slashed, main_class, sizeof(class_name_slashed) - 1);
    class_name_slashed[sizeof(class_name_slashed) - 1] = '\0';
    for (char *p = class_name_slashed; *p; p++) {
        if (*p == '.') *p = '/';
    }

    jclass target_cls = (*hotspot_env)->FindClass(hotspot_env, class_name_slashed);
    if (!target_cls) {
        if ((*hotspot_env)->ExceptionCheck(hotspot_env)) {
            (*hotspot_env)->ExceptionDescribe(hotspot_env);
            (*hotspot_env)->ExceptionClear(hotspot_env);
        }
        char msg[512];
        snprintf(msg, sizeof(msg), "[RUNTIME] Main class not found: %s", main_class);
        emit_log_line(msg);
        (*env)->ReleaseStringUTFChars(env, jLibJvmPath, libjvm_path);
        (*env)->ReleaseStringUTFChars(env, jMainClass, main_class);
        return -5;
    }

    jmethodID main_mid = (*hotspot_env)->GetStaticMethodID(hotspot_env, target_cls, "main", "([Ljava/lang/String;)V");
    if (!main_mid) {
        emit_log_line("[RUNTIME] Could not find static main(String[]) method.");
        (*env)->ReleaseStringUTFChars(env, jLibJvmPath, libjvm_path);
        (*env)->ReleaseStringUTFChars(env, jMainClass, main_class);
        return -6;
    }

    jclass string_cls = (*hotspot_env)->FindClass(hotspot_env, "java/lang/String");
    jsize game_argc = jGameArgs ? (*env)->GetArrayLength(env, jGameArgs) : 0;
    jobjectArray hs_args = (*hotspot_env)->NewObjectArray(hotspot_env, game_argc, string_cls, NULL);
    for (jsize i = 0; i < game_argc; i++) {
        jstring jarg = (jstring)(*env)->GetObjectArrayElement(env, jGameArgs, i);
        const char *cstr = jarg ? (*env)->GetStringUTFChars(env, jarg, NULL) : "";
        jstring hs_str = (*hotspot_env)->NewStringUTF(hotspot_env, cstr ? cstr : "");
        (*hotspot_env)->SetObjectArrayElement(hotspot_env, hs_args, i, hs_str);
        (*hotspot_env)->DeleteLocalRef(hotspot_env, hs_str);
        if (jarg && cstr) (*env)->ReleaseStringUTFChars(env, jarg, cstr);
        if (jarg) (*env)->DeleteLocalRef(env, jarg);
    }

    emit_log_line("[RUNTIME] Invoking Minecraft Java main() inside Android HotSpot JVM...");
    (*hotspot_env)->CallStaticVoidMethod(hotspot_env, target_cls, main_mid, hs_args);

    jint exit_code = 0;
    if ((*hotspot_env)->ExceptionCheck(hotspot_env)) {
        (*hotspot_env)->ExceptionDescribe(hotspot_env);
        (*hotspot_env)->ExceptionClear(hotspot_env);
        exit_code = 1;
    }

    (*hotspot_vm)->DestroyJavaVM(hotspot_vm);
    (*env)->ReleaseStringUTFChars(env, jLibJvmPath, libjvm_path);
    (*env)->ReleaseStringUTFChars(env, jMainClass, main_class);
    return exit_code;
}
