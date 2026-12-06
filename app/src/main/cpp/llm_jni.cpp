// YfeeCode: JNI layer for dev.yfeeeee.yfeecode.ai.LlamaBridge. Developer: @yfeeeee
//
// Strings: NewStringUTF/GetStringUTFChars use "modified UTF-8" and break 4-byte characters (emoji), so all
// text goes through UTF-16 (GetStringChars / NewString) and is converted here.
#include <jni.h>

#include <cstdint>
#include <cstdio>
#include <string>
#include <utility>
#include <vector>

#include "llm_core.h"

#ifdef __ANDROID__
#include <android/log.h>
#endif

namespace {

void log_sink(int level, const char * text) {
#ifdef __ANDROID__
    __android_log_write(level >= 3 ? ANDROID_LOG_ERROR : ANDROID_LOG_WARN, "yfeellm", text);
#else
    std::fprintf(stderr, "[yfeellm %s] %s", level >= 3 ? "E" : "W", text);
#endif
}

void append_utf8(std::string & out, uint32_t cp) {
    if (cp < 0x80) {
        out += static_cast<char>(cp);
    } else if (cp < 0x800) {
        out += static_cast<char>(0xC0 | (cp >> 6));
        out += static_cast<char>(0x80 | (cp & 0x3F));
    } else if (cp < 0x10000) {
        out += static_cast<char>(0xE0 | (cp >> 12));
        out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
        out += static_cast<char>(0x80 | (cp & 0x3F));
    } else {
        out += static_cast<char>(0xF0 | (cp >> 18));
        out += static_cast<char>(0x80 | ((cp >> 12) & 0x3F));
        out += static_cast<char>(0x80 | ((cp >> 6) & 0x3F));
        out += static_cast<char>(0x80 | (cp & 0x3F));
    }
}

// Java String -> standard UTF-8 (lone surrogates become U+FFFD). Returns false when a JNI call failed: a Java
// exception (e.g. OutOfMemoryError) is then pending and is left for the Kotlin caller; the caller must return
// right away without making more JNI calls.
bool to_utf8(JNIEnv * env, jstring s, std::string & out) {
    out.clear();
    if (!s) return true;
    const jsize n = env->GetStringLength(s);
    if (env->ExceptionCheck()) return false;
    const jchar * c = env->GetStringChars(s, nullptr);
    if (!c || env->ExceptionCheck()) return false;
    out.reserve(static_cast<size_t>(n));
    for (jsize i = 0; i < n; ++i) {
        uint32_t u = c[i];
        if (u >= 0xD800 && u <= 0xDBFF) {
            if (i + 1 < n && c[i + 1] >= 0xDC00 && c[i + 1] <= 0xDFFF) {
                u = 0x10000 + ((u - 0xD800) << 10) + (c[i + 1] - 0xDC00);
                ++i;
            } else {
                u = 0xFFFD;
            }
        } else if (u >= 0xDC00 && u <= 0xDFFF) {
            u = 0xFFFD;
        }
        append_utf8(out, u);
    }
    env->ReleaseStringChars(s, c);
    return true;
}

// UTF-8 -> Java String (input is sanitized first, so it is always valid)
jstring to_jstring(JNIEnv * env, const std::string & s) {
    std::string tmp = s;
    const std::string clean = yfeellm::takeCompleteUtf8(tmp, true);
    std::vector<jchar> u16;
    u16.reserve(clean.size());
    size_t i = 0;
    while (i < clean.size()) {
        const unsigned char c = static_cast<unsigned char>(clean[i]);
        uint32_t cp;
        size_t len;
        if (c < 0x80) { cp = c; len = 1; }
        else if (c < 0xE0) { cp = c & 0x1F; len = 2; }
        else if (c < 0xF0) { cp = c & 0x0F; len = 3; }
        else { cp = c & 0x07; len = 4; }
        for (size_t k = 1; k < len && i + k < clean.size(); ++k) cp = (cp << 6) | (static_cast<unsigned char>(clean[i + k]) & 0x3F);
        i += len;
        if (cp >= 0x10000) {
            cp -= 0x10000;
            u16.push_back(static_cast<jchar>(0xD800 + (cp >> 10)));
            u16.push_back(static_cast<jchar>(0xDC00 + (cp & 0x3FF)));
        } else {
            u16.push_back(static_cast<jchar>(cp));
        }
    }
    return env->NewString(u16.data(), static_cast<jsize>(u16.size()));
}

bool read_strings(JNIEnv * env, jobjectArray arr, std::vector<std::string> & out) {
    out.clear();
    if (!arr) return true;
    const jsize n = env->GetArrayLength(arr);
    for (jsize i = 0; i < n; ++i) {
        jstring s = static_cast<jstring>(env->GetObjectArrayElement(arr, i));
        if (env->ExceptionCheck()) return false;
        std::string t;
        const bool ok = to_utf8(env, s, t);
        if (s) env->DeleteLocalRef(s);   // local refs are released inside the loop (CheckJNI, long arrays)
        if (!ok) return false;
        out.push_back(std::move(t));
    }
    return true;
}

yfeellm::GenParams make_params(jint maxTokens, jfloat temperature, jfloat topP, jint topK, jfloat repeatPenalty) {
    yfeellm::GenParams p;
    p.maxTokens = maxTokens < 1 ? 1 : maxTokens;
    p.temperature = temperature;
    p.topP = topP;
    p.topK = topK;
    p.repeatPenalty = repeatPenalty;
    return p;
}

// Calls TokenCallback.onToken(String): Boolean on the calling thread.
struct Callback {
    JNIEnv * env;
    jobject obj;
    jmethodID mid = nullptr;

    Callback(JNIEnv * e, jobject o) : env(e), obj(o) {
        if (obj) {
            jclass cls = env->GetObjectClass(obj);
            if (cls) {
                mid = env->GetMethodID(cls, "onToken", "(Ljava/lang/String;)Z");
                env->DeleteLocalRef(cls);
            }
            if (env->ExceptionCheck()) { env->ExceptionClear(); mid = nullptr; }
        }
    }

    bool operator()(const std::string & piece) {
        if (!obj || !mid) return true;
        jstring js = to_jstring(env, piece);
        if (!js) {
            if (env->ExceptionCheck()) env->ExceptionClear();
            return false;
        }
        const jboolean r = env->CallBooleanMethod(obj, mid, js);
        env->DeleteLocalRef(js);
        if (env->ExceptionCheck()) {   // an exception in the callback must not reach the native code
            env->ExceptionClear();
            return false;
        }
        return r == JNI_TRUE;
    }
};

jstring empty_string(JNIEnv * env) { return env->NewString(nullptr, 0); }

}  // namespace

extern "C" {

JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM *, void *) {
    yfeellm::setLogSink(log_sink);
    return JNI_VERSION_1_6;
}

JNIEXPORT jboolean JNICALL
Java_dev_yfeeeee_yfeecode_ai_LlamaBridge_nativeLoad(JNIEnv * env, jobject, jstring path, jint nCtx, jint nThreads) {
    try {
        std::string p;
        if (!to_utf8(env, path, p)) return JNI_FALSE;   // exception stays pending for Kotlin
        return yfeellm::load(p, nCtx, nThreads) ? JNI_TRUE : JNI_FALSE;
    } catch (...) {
        yfeellm::setLastError("Внутренняя ошибка при загрузке модели");
        return JNI_FALSE;
    }
}

JNIEXPORT void JNICALL
Java_dev_yfeeeee_yfeecode_ai_LlamaBridge_nativeUnload(JNIEnv *, jobject) {
    try { yfeellm::unload(); } catch (...) {}
}

JNIEXPORT jboolean JNICALL
Java_dev_yfeeeee_yfeecode_ai_LlamaBridge_nativeIsLoaded(JNIEnv *, jobject) {
    return yfeellm::isLoaded() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_dev_yfeeeee_yfeecode_ai_LlamaBridge_nativeChat(JNIEnv * env, jobject, jobjectArray roles, jobjectArray contents,
        jint maxTokens, jfloat temperature, jfloat topP, jint topK, jfloat repeatPenalty, jobject cb) {
    try {
        std::vector<std::string> r, c;
        if (!read_strings(env, roles, r) || !read_strings(env, contents, c)) {
            yfeellm::setLastError("Не удалось прочитать сообщения");
            return env->ExceptionCheck() ? nullptr : empty_string(env);
        }
        Callback callback(env, cb);
        std::string out;
        yfeellm::chat(r, c, make_params(maxTokens, temperature, topP, topK, repeatPenalty),
                      [&callback](const std::string & piece) { return callback(piece); }, out);
        return to_jstring(env, out);
    } catch (...) {
        yfeellm::setLastError("Внутренняя ошибка");
        return empty_string(env);
    }
}

JNIEXPORT jstring JNICALL
Java_dev_yfeeeee_yfeecode_ai_LlamaBridge_nativeComplete(JNIEnv * env, jobject, jstring prompt, jint maxTokens,
        jfloat temperature, jfloat topP, jint topK, jfloat repeatPenalty, jobjectArray stops, jobject cb) {
    try {
        std::vector<std::string> st;
        std::string pr;
        if (!to_utf8(env, prompt, pr)) return nullptr;
        if (!read_strings(env, stops, st)) {
            yfeellm::setLastError("Не удалось прочитать стоп-строки");
            return env->ExceptionCheck() ? nullptr : empty_string(env);
        }
        Callback callback(env, cb);
        std::string out;
        yfeellm::complete(pr, st, make_params(maxTokens, temperature, topP, topK, repeatPenalty),
                          [&callback](const std::string & piece) { return callback(piece); }, out);
        return to_jstring(env, out);
    } catch (...) {
        yfeellm::setLastError("Внутренняя ошибка");
        return empty_string(env);
    }
}

JNIEXPORT void JNICALL
Java_dev_yfeeeee_yfeecode_ai_LlamaBridge_nativeCancel(JNIEnv *, jobject) {
    yfeellm::cancel();
}

JNIEXPORT void JNICALL
Java_dev_yfeeeee_yfeecode_ai_LlamaBridge_nativeResetCancel(JNIEnv *, jobject) {
    yfeellm::resetCancel();
}

// Folder with libggml-cpu-*.so (applicationInfo.nativeLibraryDir); must be called before the first load/sysInfo.
JNIEXPORT void JNICALL
Java_dev_yfeeeee_yfeecode_ai_LlamaBridge_nativeSetBackendDir(JNIEnv * env, jobject, jstring dir) {
    try {
        std::string d;
        if (!to_utf8(env, dir, d)) return;
        yfeellm::setBackendDir(d);
    } catch (...) {}
}

JNIEXPORT jstring JNICALL
Java_dev_yfeeeee_yfeecode_ai_LlamaBridge_nativeLastError(JNIEnv * env, jobject) {
    try { return to_jstring(env, yfeellm::lastError()); } catch (...) { return empty_string(env); }
}

JNIEXPORT jstring JNICALL
Java_dev_yfeeeee_yfeecode_ai_LlamaBridge_nativeSysInfo(JNIEnv * env, jobject) {
    try { return to_jstring(env, yfeellm::sysInfo()); } catch (...) { return empty_string(env); }
}

}  // extern "C"
