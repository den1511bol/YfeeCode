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

void cancel();                       // safe from any thread, never blocks
std::string lastError();
void setLastError(const std::string & msg);
std::string sysInfo();

// Exposed for tests: cuts the longest valid UTF-8 prefix, replaces broken bytes with U+FFFD and leaves
// an incomplete tail (at most 3 bytes) in `buf`.
std::string takeCompleteUtf8(std::string & buf, bool flush);

}  // namespace yfeellm
