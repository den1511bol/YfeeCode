/* YfeeCode pygame prototype — developer: @yfeeeee
 *
 * SDL entry point. SDLActivity (Java) starts SDLThread, which dlopen()s this library and calls SDL_main(argc, argv)
 * with argv[1] = path of the Python script. Python is NOT embedded here: the interpreter started by Chaquopy
 * (PyApplication) lives in the same process, so we call back into Java: PygameActivity.runPython(script),
 * which runs pg_runner.run() through Chaquopy. The call blocks until the script ends. */
#include <jni.h>
#include <SDL.h>
#include <android/log.h>

#define TAG "yfeepg"

int main(int argc, char *argv[])
{
    JNIEnv *env = (JNIEnv *)SDL_AndroidGetJNIEnv();
    jobject activity = (jobject)SDL_AndroidGetActivity();
    if (env == NULL || activity == NULL || argc < 2) {
        __android_log_print(ANDROID_LOG_ERROR, TAG, "no JNIEnv/activity or script argument (argc=%d)", argc);
        if (env != NULL && activity != NULL) (*env)->DeleteLocalRef(env, activity);
        return 1;
    }
    /* GetObjectClass: FindClass on a native thread would not see application classes */
    jclass cls = (*env)->GetObjectClass(env, activity);
    jmethodID run = (*env)->GetStaticMethodID(env, cls, "runPython", "(Ljava/lang/String;)V");
    if (run == NULL) {
        (*env)->ExceptionClear(env);
        __android_log_print(ANDROID_LOG_ERROR, TAG, "PygameActivity.runPython not found");
        (*env)->DeleteLocalRef(env, cls);
        (*env)->DeleteLocalRef(env, activity);
        return 2;
    }
    jstring script = (*env)->NewStringUTF(env, argv[1]);
    int rc = 0;
    if (script == NULL) {
        (*env)->ExceptionClear(env);
        __android_log_print(ANDROID_LOG_ERROR, TAG, "NewStringUTF failed");
        rc = 4;
    } else {
        (*env)->CallStaticVoidMethod(env, cls, run, script);
        if ((*env)->ExceptionCheck(env)) {
            (*env)->ExceptionDescribe(env);
            (*env)->ExceptionClear(env);
            rc = 3;
        }
        (*env)->DeleteLocalRef(env, script);
    }
    (*env)->DeleteLocalRef(env, cls);
    (*env)->DeleteLocalRef(env, activity);
    return rc;
}
