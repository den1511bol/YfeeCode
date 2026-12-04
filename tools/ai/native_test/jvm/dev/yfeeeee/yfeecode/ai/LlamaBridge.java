// Java mirror of LlamaBridge.kt natives (same names and signatures), for the local JNI test only. Developer: @yfeeeee
package dev.yfeeeee.yfeecode.ai;

public final class LlamaBridge {
    public static final LlamaBridge INSTANCE = new LlamaBridge();

    public native boolean nativeLoad(String path, int nCtx, int nThreads);
    public native void nativeUnload();
    public native boolean nativeIsLoaded();
    public native String nativeChat(String[] roles, String[] contents, int maxTokens, float temperature, float topP,
                                    int topK, float repeatPenalty, TokenCallback cb);
    public native String nativeComplete(String prompt, int maxTokens, float temperature, float topP, int topK,
                                        float repeatPenalty, String[] stops, TokenCallback cb);
    public native void nativeCancel();
    public native void nativeResetCancel();
    public native void nativeSetBackendDir(String dir);
    public native String nativeLastError();
    public native String nativeSysInfo();
}
