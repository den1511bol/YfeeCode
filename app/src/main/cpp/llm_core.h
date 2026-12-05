// YfeeCode: llama.cpp core without JNI (so it can be tested on its own). Developer: @yfeeeee
#pragma once

#include <functional>
#include <string>
#include <vector>

namespace yfeellm {

struct GenParams {
    int   maxTokens     = 512;
    float temperature   = 0.2f;   // <= 0 means greedy
    float topP          = 0.9f;   // >= 1 disables
    int   topK          = 40;     // <= 0 disables
    float repeatPenalty = 1.05f;  // <= 1 disables
};

// Receives only complete, valid UTF-8 pieces. Return false to stop the generation.
using TokenCb = std::function<bool(const std::string & piece)>;

// Log sink (level: 2 = warn, 3 = error, 1 = info/debug); optional, used by the JNI layer for logcat.
using LogFn = void (*)(int level, const char * text);
void setLogSink(LogFn fn);

// Optional: folder with libggml-cpu-*.so (only for builds with runtime-selected CPU backends).
// By default it is the folder of the library that contains this code.
void setBackendDir(const std::string & dir);

// Loads the GGUF model and creates the context. Repeated load() first unloads the previous model.
bool load(const std::string & path, int nCtx, int nThreads);
void unload();
bool isLoaded();

// Chat with the model's own template (ChatML if the model has none). On context overflow the oldest
// message pairs are dropped; the leading system message and the last message always stay.
// Returns false and sets lastError() on a real error. A cancel is not an error: it returns true.
bool chat(const std::vector<std::string> & roles, const std::vector<std::string> & contents,
          const GenParams & params, const TokenCb & cb, std::string & out);

// Raw completion (for FIM). Special tokens in the prompt are parsed. Stops at EOG, maxTokens, a stop string
// (the stop string itself is not returned) or when the callback returns false.
bool complete(const std::string & prompt, const std::vector<std::string> & stops,
              const GenParams & params, const TokenCb & cb, std::string & out);

// Message of lastError() after a load aborted by cancel()/unload() (Stop pressed while loading): not a failure.
constexpr const char * kCancelled = "cancelled";

// Cancellation: cancel() is safe from any thread and never blocks. The flag is NOT cleared by chat()/complete(),
// so a cancel that arrives between requests stops the next request right after it starts (empty answer, ok).
// The caller calls resetCancel() once before every new user request. load() clears the flag itself when it
// starts, a Stop during the load makes it return false with lastError() == kCancelled (wasCancelled()).
// Calling load/unload/chat/complete from inside a TokenCb is refused with an error (no deadlock).
void cancel();
void resetCancel();
bool wasCancelled();
std::string lastError();
void setLastError(const std::string & msg);
std::string sysInfo();

// Exposed for tests: cuts the longest valid UTF-8 prefix, replaces broken bytes with U+FFFD and leaves
// an incomplete tail (at most 3 bytes) in `buf`.
std::string takeCompleteUtf8(std::string & buf, bool flush);

}  // namespace yfeellm
