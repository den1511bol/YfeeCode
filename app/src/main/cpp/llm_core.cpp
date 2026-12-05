// YfeeCode: llama.cpp core without JNI. Developer: @yfeeeee
#include "llm_core.h"

#include "ggml-backend.h"
#include "llama.h"

#include <dlfcn.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <memory>
#include <mutex>
#include <thread>

namespace yfeellm {

namespace {

// ------------------------------------------------------------------------------------------------ state

std::mutex g_run;                       // one request / load / unload at a time
std::atomic<bool> g_cancel{false};
std::atomic<bool> g_loaded{false};

std::mutex g_msg_mtx;                   // guards the strings below
std::string g_error;
std::string g_log_error;                // last ERROR line from llama/ggml (helps to explain a failed load)
std::string g_backend_dir;
LogFn g_log_fn = nullptr;

llama_model *   g_model = nullptr;
llama_context * g_ctx   = nullptr;
int             g_n_ctx = 0;
std::vector<llama_token> g_cached;      // tokens that are in the KV cache (prefix reuse between requests)

std::once_flag g_backend_once;

// Set while this thread runs a request/load/unload (so also inside a TokenCb). g_run is not recursive:
// a re-entrant call from the callback would deadlock, so it is refused with an error instead.
thread_local bool t_in_request = false;
struct InRequest {
    InRequest() { t_in_request = true; }
    ~InRequest() { t_in_request = false; }
};
const char kReentrantMsg[] = "Нельзя вызывать из колбэка токенов";

constexpr int kBatch = 512;

// ------------------------------------------------------------------------------------------------ helpers

std::string trim(std::string s) {
    while (!s.empty() && (s.back() == '\n' || s.back() == '\r' || s.back() == ' ')) s.pop_back();
    size_t i = 0;
    while (i < s.size() && (s[i] == '\n' || s[i] == ' ')) ++i;
    return s.substr(i);
}

void log_cb(enum ggml_log_level level, const char * text, void * /*user*/) {
    if (!text) return;
    if (level != GGML_LOG_LEVEL_ERROR && level != GGML_LOG_LEVEL_WARN) return;
    if (g_cancel.load()) return;   // an aborted decode logs scary but expected errors
    LogFn fn;
    {
        std::lock_guard<std::mutex> lk(g_msg_mtx);
        if (level == GGML_LOG_LEVEL_ERROR) {
            std::string t = trim(text);
            if (!t.empty()) g_log_error = t;
        }
        fn = g_log_fn;
    }
    if (fn) fn(level == GGML_LOG_LEVEL_ERROR ? 3 : 2, text);
}

std::string this_library_dir() {
    Dl_info info;
    if (dladdr(reinterpret_cast<void *>(&this_library_dir), &info) && info.dli_fname) {
        std::string p = info.dli_fname;
        size_t slash = p.find_last_of('/');
        if (slash != std::string::npos) return p.substr(0, slash);
    }
    return ".";
}

void ensure_backend() {
    std::call_once(g_backend_once, [] {
        llama_log_set(log_cb, nullptr);
#ifdef YFEE_LLM_BACKEND_DL
        std::string dir;
        {
            std::lock_guard<std::mutex> lk(g_msg_mtx);
            dir = g_backend_dir;
        }
        if (dir.empty()) dir = this_library_dir();
        // must come before llama_backend_init(), which would otherwise search the executable folder
        ggml_backend_load_all_from_path(dir.c_str());
#endif
        llama_backend_init();
    });
}

bool has_cpu_backend() {
    return ggml_backend_dev_by_type(GGML_BACKEND_DEVICE_TYPE_CPU) != nullptr;
}

void unload_locked() {
    g_loaded = false;
    g_cached.clear();
    if (g_ctx) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    g_n_ctx = 0;
}

// ------------------------------------------------------------------------------------------------ UTF-8

// Length of a valid UTF-8 sequence starting at s[i], 0 if the bytes there are invalid,
// -1 if the sequence is valid so far but cut off by the end of the buffer.
int utf8_seq(const std::string & s, size_t i) {
    const unsigned char c = static_cast<unsigned char>(s[i]);
    if (c < 0x80) return 1;
    int need;
    unsigned char lo = 0x80, hi = 0xBF;
    if (c >= 0xC2 && c <= 0xDF) {
        need = 2;
    } else if (c >= 0xE0 && c <= 0xEF) {
        need = 3;
        if (c == 0xE0) lo = 0xA0;       // no overlong forms
        if (c == 0xED) hi = 0x9F;       // no surrogates
    } else if (c >= 0xF0 && c <= 0xF4) {
        need = 4;
        if (c == 0xF0) lo = 0x90;
        if (c == 0xF4) hi = 0x8F;       // up to U+10FFFF
    } else {
        return 0;
    }
    for (int k = 1; k < need; ++k) {
        if (i + k >= s.size()) return -1;
        const unsigned char d = static_cast<unsigned char>(s[i + k]);
        const unsigned char l = (k == 1) ? lo : 0x80;
        const unsigned char h = (k == 1) ? hi : 0xBF;
        if (d < l || d > h) return 0;
    }
    return need;
}

const char kReplacement[] = "\xEF\xBF\xBD";

// ------------------------------------------------------------------------------------------------ llama helpers

struct BatchDel { void operator()(llama_batch_ext * b) const { if (b) llama_batch_ext_free(b); } };
struct SamplerDel { void operator()(llama_sampler * s) const { if (s) llama_sampler_free(s); } };
using BatchPtr   = std::unique_ptr<llama_batch_ext, BatchDel>;
using SamplerPtr = std::unique_ptr<llama_sampler, SamplerDel>;

bool tokenize(const llama_vocab * vocab, const std::string & text, bool add_special, std::vector<llama_token> & out) {
    out.clear();
    if (text.empty()) return true;
    int32_t n = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()), nullptr, 0, add_special, true);
    if (n == INT32_MIN) return false;
    if (n < 0) n = -n;
    out.resize(static_cast<size_t>(n));
    int32_t r = llama_tokenize(vocab, text.c_str(), static_cast<int32_t>(text.size()), out.data(), n, add_special, true);
    if (r < 0) {
        out.clear();
        return false;
    }
    out.resize(static_cast<size_t>(r));
    return true;
}

// BOS is added by tokenizer unless the text already starts with it (some templates include it themselves)
bool want_add_special(const llama_vocab * vocab, const std::string & text) {
    if (!llama_vocab_get_add_bos(vocab)) return false;
    const llama_token bos = llama_vocab_bos(vocab);
    if (bos == LLAMA_TOKEN_NULL) return true;
    const char * t = llama_vocab_get_text(vocab, bos);
    if (t && *t && text.compare(0, std::strlen(t), t) == 0) return false;
    return true;
}

std::string token_piece(const llama_vocab * vocab, llama_token tok) {
    char buf[256];
    int32_t n = llama_token_to_piece(vocab, tok, buf, sizeof(buf), 0, false);
    if (n < 0) {
        std::string big(static_cast<size_t>(-n), '\0');
        n = llama_token_to_piece(vocab, tok, &big[0], static_cast<int32_t>(big.size()), 0, false);
        if (n < 0) return std::string();
        big.resize(static_cast<size_t>(n));
        return big;
    }
    return std::string(buf, static_cast<size_t>(n));
}

SamplerPtr make_sampler(const llama_vocab * vocab, const GenParams & p) {
    llama_sampler_chain_params cp = llama_sampler_chain_default_params();
    cp.no_perf = true;
    SamplerPtr chain(llama_sampler_chain_init(cp));
    // top_k goes first: the penalty sampler walks every candidate, and the vocabulary has ~150k of them
    const bool greedy = p.temperature <= 0.0f;
    const int topK = (p.topK > 0) ? p.topK : (greedy ? 40 : 0);
    if (topK > 0 && (!greedy || p.repeatPenalty > 1.0f)) {
        llama_sampler_chain_add(chain.get(), llama_sampler_init_top_k(topK));
    }
    if (p.repeatPenalty > 1.0f) {
        llama_sampler_chain_add(chain.get(), llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, p.repeatPenalty, 0.0f, 0.0f));
    }
    if (greedy) {
        llama_sampler_chain_add(chain.get(), llama_sampler_init_greedy());
    } else {
        if (p.topP > 0.0f && p.topP < 1.0f) llama_sampler_chain_add(chain.get(), llama_sampler_init_top_p(p.topP, 1));
        llama_sampler_chain_add(chain.get(), llama_sampler_init_temp(p.temperature));
        const uint32_t seed = static_cast<uint32_t>(std::chrono::steady_clock::now().time_since_epoch().count());
        llama_sampler_chain_add(chain.get(), llama_sampler_init_dist(seed));
    }
    return chain;
}

bool abort_cb(void * /*data*/) { return g_cancel.load(std::memory_order_relaxed); }

// Decodes tokens[from..) into the KV cache, positions continue from `from`. Only the last token gets logits.
// Returns 0 ok, 1 cancelled, -1 error.
int decode_tokens(llama_batch_ext * batch, const std::vector<llama_token> & toks, size_t from) {
    size_t i = from;
    while (i < toks.size()) {
        if (g_cancel.load()) return 1;
        const size_t n = std::min<size_t>(kBatch, toks.size() - i);
        llama_batch_ext_clear(batch);
        for (size_t j = 0; j < n; ++j) {
            const int32_t idx = llama_batch_ext_add_token(batch, 0, toks[i + j]);
            if (idx < 0) return -1;
            const llama_pos pos = static_cast<llama_pos>(i + j);
            if (!llama_batch_ext_set_pos(batch, idx, &pos)) return -1;
            if (i + j + 1 == toks.size() && !llama_batch_ext_set_output_logits(batch, idx, true)) return -1;
        }
        const int32_t r = llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, batch);
        if (r == 2 || g_cancel.load()) return 1;
        if (r != 0) return -1;
        i += n;
    }
    return 0;
}

// Core generation. `prompt_toks` is the whole prompt (non-empty). Called with g_run held.
bool generate(const std::vector<llama_token> & prompt_toks, const std::vector<std::string> & stops,
              const GenParams & params, const TokenCb & cb, std::string & out) {
    const llama_vocab * vocab = llama_model_get_vocab(g_model);
    const int n_prompt = static_cast<int>(prompt_toks.size());

    // reuse the common prefix of the previous request, but always decode at least the last token
    size_t common = 0;
    const size_t lim = std::min(g_cached.size(), prompt_toks.size() - 1);
    while (common < lim && g_cached[common] == prompt_toks[common]) ++common;
    llama_memory_t mem = llama_get_memory(g_ctx);
    if (common == 0 || !llama_memory_seq_rm(mem, 0, static_cast<llama_pos>(common), -1)) {
        llama_memory_clear(mem, false);
        common = 0;
    }
    g_cached.assign(prompt_toks.begin(), prompt_toks.begin() + static_cast<long>(common));

    BatchPtr batch(llama_batch_ext_init(g_ctx));
    if (!batch) {
        setLastError("Не удалось создать batch");
        g_cached.clear();
        return false;
    }
    const int rc = decode_tokens(batch.get(), prompt_toks, common);
    if (rc != 0) {
        g_cached.clear();
        llama_memory_clear(mem, false);
        if (rc < 0) {
            setLastError("Ошибка обработки запроса моделью");
            return false;
        }
        return true;  // cancelled while the prompt was processed
    }
    g_cached = prompt_toks;

    SamplerPtr smpl = make_sampler(vocab, params);
    // let the penalty sampler see the prompt tail
    for (size_t k = prompt_toks.size() > 64 ? prompt_toks.size() - 64 : 0; k < prompt_toks.size(); ++k) {
        llama_sampler_accept(smpl.get(), prompt_toks[k]);
    }

    const int budget = std::max(0, std::min(params.maxTokens, g_n_ctx - n_prompt));
    std::string raw;       // bytes from the tokenizer, may end in the middle of a character
    std::string pending;   // valid UTF-8 not yet delivered (held back while it may start a stop string)
    bool stop = false;     // generation must end (stop string hit or callback said no)

    auto deliver = [&](const std::string & s) {
        if (s.empty()) return;
        out += s;
        if (cb && !cb(s)) stop = true;
    };
    auto flush_pending = [&](bool final_flush) {
        if (pending.empty()) return;
        size_t cut = std::string::npos;
        for (const auto & st : stops) {
            if (st.empty()) continue;
            size_t pos = pending.find(st);
            if (pos != std::string::npos && pos < cut) cut = pos;
        }
        if (cut != std::string::npos) {
            deliver(pending.substr(0, cut));
            pending.clear();
            stop = true;
            return;
        }
        size_t hold = 0;
        if (!final_flush) {
            for (const auto & st : stops) {
                if (st.empty()) continue;
                const size_t m = std::min(st.size() - 1, pending.size());
                for (size_t l = m; l > hold; --l) {
                    if (pending.compare(pending.size() - l, l, st, 0, l) == 0) { hold = l; break; }
                }
            }
        }
        // do not cut a character in half when holding back
        while (hold > 0 && hold < pending.size() && (static_cast<unsigned char>(pending[pending.size() - hold]) & 0xC0) == 0x80) ++hold;
        const size_t send = pending.size() - hold;
        deliver(pending.substr(0, send));
        pending.erase(0, send);
    };

    int produced = 0;
    int dec_rc = 0;
    while (produced < budget && !stop) {
        if (g_cancel.load()) break;
        llama_token tok = llama_sampler_sample(smpl.get(), g_ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) break;
        ++produced;
        raw += token_piece(vocab, tok);
        pending += takeCompleteUtf8(raw, false);
        flush_pending(false);
        if (stop) break;

        if (produced >= budget) break;  // the last token is not in the KV cache, so it is not in g_cached either
        // feed the token back
        llama_batch_ext_clear(batch.get());
        const int32_t idx = llama_batch_ext_add_token(batch.get(), 0, tok);
        const llama_pos pos = static_cast<llama_pos>(g_cached.size());
        if (idx < 0 || !llama_batch_ext_set_pos(batch.get(), idx, &pos) || !llama_batch_ext_set_output_logits(batch.get(), idx, true)) {
            dec_rc = -1;
            break;
        }
        const int32_t r = llama_process(g_ctx, LLAMA_PROCESS_TYPE_DECODE, batch.get());
        if (r == 2 || g_cancel.load()) { dec_rc = 1; break; }
        if (r != 0) { dec_rc = -1; break; }
        g_cached.push_back(tok);
    }

    if (dec_rc != 0) {
        // the cache may hold a partial state, forget it
        g_cached.clear();
        llama_memory_clear(mem, false);
    }
    // deliver the rest (an incomplete character at the very end becomes U+FFFD); not after a stop by the callback
    if (!stop) {
        pending += takeCompleteUtf8(raw, true);
        flush_pending(true);
    }
    if (dec_rc < 0) {
        setLastError("Ошибка генерации");
        return false;
    }
    return true;
}

template <typename F>
bool guarded(F && f) {
    try {
        return f();
    } catch (const std::exception & e) {
        setLastError(std::string("Внутренняя ошибка: ") + e.what());
    } catch (...) {
        setLastError("Внутренняя ошибка");
    }
    return false;
}

}  // namespace

// ------------------------------------------------------------------------------------------------ public

std::string takeCompleteUtf8(std::string & buf, bool flush) {
    std::string res;
    size_t i = 0;
    while (i < buf.size()) {
        const int n = utf8_seq(buf, i);
        if (n > 0) {
            res.append(buf, i, static_cast<size_t>(n));
            i += static_cast<size_t>(n);
        } else if (n == 0) {
            res += kReplacement;
            ++i;
        } else {
            if (flush) {
                res += kReplacement;
                i = buf.size();
            }
            break;
        }
    }
    buf.erase(0, i);
    return res;
}

void setLogSink(LogFn fn) {
    std::lock_guard<std::mutex> lk(g_msg_mtx);
    g_log_fn = fn;
}

void setBackendDir(const std::string & dir) {
    std::lock_guard<std::mutex> lk(g_msg_mtx);
    g_backend_dir = dir;
}

std::string lastError() {
    std::lock_guard<std::mutex> lk(g_msg_mtx);
    return g_error;
}

void setLastError(const std::string & msg) {
    std::lock_guard<std::mutex> lk(g_msg_mtx);
    g_error = msg;
}

void cancel() { g_cancel.store(true); }
void resetCancel() { g_cancel.store(false); }
bool wasCancelled() { return lastError() == kCancelled; }

bool isLoaded() { return g_loaded.load(); }

void unload() {
    if (t_in_request) { setLastError(kReentrantMsg); return; }
    g_cancel.store(true);                 // do not wait for a long generation
    std::lock_guard<std::mutex> lk(g_run);
    InRequest in;
    unload_locked();
    g_cancel.store(false);
}

bool load(const std::string & path, int nCtx, int nThreads) {
    if (t_in_request) { setLastError(kReentrantMsg); return false; }
    g_cancel.store(true);                 // interrupts a running request so the lock is released soon
    std::lock_guard<std::mutex> lk(g_run);
    InRequest in;
    g_cancel.store(false);                // a Stop pressed from now on cancels this load
    setLastError("");
    return guarded([&]() -> bool {
        unload_locked();
        {
            std::lock_guard<std::mutex> m(g_msg_mtx);
            g_log_error.clear();
        }
        ensure_backend();
        if (!has_cpu_backend()) {
            setLastError("Не найден CPU-бэкенд llama.cpp (нет libggml-cpu-*.so)");
            return false;
        }
        FILE * f = std::fopen(path.c_str(), "rb");
        if (!f) {
            setLastError("Файл модели не найден или недоступен: " + path);
            return false;
        }
        std::fclose(f);

        llama_model_params mp = llama_model_default_params();
        mp.n_gpu_layers = 0;
        mp.load_mode = LLAMA_LOAD_MODE_MMAP;   // the model file is mapped, not copied to RAM
        mp.progress_callback = [](float, void *) -> bool { return !g_cancel.load(); };  // unload() aborts a load
        mp.progress_callback_user_data = nullptr;
        g_model = llama_model_load_from_file(path.c_str(), mp);
        if (!g_model) {
            if (g_cancel.load()) {        // Stop during loading is not a load error
                setLastError(kCancelled);
                return false;
            }
            std::string why;
            {
                std::lock_guard<std::mutex> m(g_msg_mtx);
                why = g_log_error;
            }
            setLastError("Не удалось загрузить модель" + (why.empty() ? std::string() : ": " + why));
            return false;
        }
        int ctx = nCtx;
        const int train = llama_model_n_ctx_train(g_model);
        if (ctx < 256) ctx = 256;
        if (train > 0 && ctx > train) ctx = train;
        int thr = nThreads;
        if (thr <= 0) {
            const unsigned hc = std::thread::hardware_concurrency();
            thr = hc >= 8 ? 4 : (hc >= 4 ? hc - 1 : 2);
        }
        llama_context_params cp = llama_context_default_params();
        cp.n_ctx = static_cast<uint32_t>(ctx);
        cp.n_batch = kBatch;
        cp.n_ubatch = kBatch;
        cp.n_seq_max = 1;
        cp.n_threads = thr;
        cp.n_threads_batch = thr;
        cp.no_perf = true;
        cp.abort_callback = abort_cb;
        cp.abort_callback_data = nullptr;
        g_ctx = llama_init_from_model(g_model, cp);
        if (!g_ctx) {
            unload_locked();
            if (g_cancel.load()) {
                setLastError(kCancelled);
                return false;
            }
            std::string why;
            {
                std::lock_guard<std::mutex> m(g_msg_mtx);
                why = g_log_error;
            }
            setLastError("Не удалось создать контекст (мало памяти?)" + (why.empty() ? std::string() : ": " + why));
            return false;
        }
        g_n_ctx = static_cast<int>(llama_n_ctx(g_ctx));
        g_cached.clear();
        g_loaded = true;
        return true;
    });
}

bool complete(const std::string & prompt, const std::vector<std::string> & stops,
              const GenParams & params, const TokenCb & cb, std::string & out) {
    out.clear();
    if (t_in_request) { setLastError(kReentrantMsg); return false; }
    std::lock_guard<std::mutex> lk(g_run);
    InRequest in;
    setLastError("");   // g_cancel is NOT reset here: a Stop that arrived before the start must still work (resetCancel())
    return guarded([&]() -> bool {
        if (!g_loaded) {
            setLastError("Модель не загружена");
            return false;
        }
        const llama_vocab * vocab = llama_model_get_vocab(g_model);
        std::vector<llama_token> toks;
        if (!tokenize(vocab, prompt, want_add_special(vocab, prompt), toks) || toks.empty()) {
            setLastError(toks.empty() && prompt.empty() ? "Пустой запрос" : "Не удалось разобрать запрос на токены");
            return false;
        }
        const int reserve = std::max(1, std::min(params.maxTokens, 16));
        if (static_cast<int>(toks.size()) + reserve > g_n_ctx) {
            // keep the tail of the prompt (for FIM the cursor is at the end); a plain tail cut is the best we can do
            const size_t keep = static_cast<size_t>(g_n_ctx - reserve);
            toks.erase(toks.begin(), toks.end() - static_cast<long>(keep));
        }
        return generate(toks, stops, params, cb, out);
    });
}

bool chat(const std::vector<std::string> & roles, const std::vector<std::string> & contents,
          const GenParams & params, const TokenCb & cb, std::string & out) {
    out.clear();
    if (t_in_request) { setLastError(kReentrantMsg); return false; }
    std::lock_guard<std::mutex> lk(g_run);
    InRequest in;
    setLastError("");   // g_cancel is NOT reset here: a Stop that arrived before the start must still work (resetCancel())
    return guarded([&]() -> bool {
        if (!g_loaded) {
            setLastError("Модель не загружена");
            return false;
        }
        if (roles.size() != contents.size() || roles.empty()) {
            setLastError("Пустой список сообщений");
            return false;
        }
        const llama_vocab * vocab = llama_model_get_vocab(g_model);
        const char * tmpl = llama_model_chat_template(g_model, nullptr);
        const std::string tmpl_str = tmpl ? tmpl : "chatml";

        // messages that stay: leading system message and the last one; the rest may be dropped from the oldest side
        std::vector<size_t> idx(roles.size());
        for (size_t i = 0; i < idx.size(); ++i) idx[i] = i;
        const size_t first_dropable = (roles[0] == "system") ? 1 : 0;
        const int reserve = std::max(1, std::min(params.maxTokens, std::max(64, g_n_ctx / 4)));
        const int limit = g_n_ctx - reserve;

        auto render = [&](const std::vector<size_t> & ids, std::string & text) -> bool {
            std::vector<llama_chat_message> msgs;
            msgs.reserve(ids.size());
            for (size_t id : ids) msgs.push_back({roles[id].c_str(), contents[id].c_str()});
            size_t total = 0;
            for (size_t id : ids) total += roles[id].size() + contents[id].size() + 32;
            std::vector<char> buf(total * 2 + 256);
            const std::string * t = &tmpl_str;
            const std::string chatml = "chatml";
            int32_t r = llama_chat_apply_template(t->c_str(), msgs.data(), msgs.size(), true, buf.data(), static_cast<int32_t>(buf.size()));
            if (r < 0) {  // template not supported by the built-in engine: ChatML
                t = &chatml;
                r = llama_chat_apply_template(t->c_str(), msgs.data(), msgs.size(), true, buf.data(), static_cast<int32_t>(buf.size()));
                if (r < 0) return false;
            }
            if (static_cast<size_t>(r) > buf.size()) {
                buf.resize(static_cast<size_t>(r));
                r = llama_chat_apply_template(t->c_str(), msgs.data(), msgs.size(), true, buf.data(), static_cast<int32_t>(buf.size()));
                if (r < 0) return false;
            }
            text.assign(buf.data(), static_cast<size_t>(r));
            return true;
        };

        std::vector<llama_token> toks;
        std::string text;
        for (;;) {
            if (!render(idx, text)) {
                setLastError("Не удалось применить шаблон чата");
                return false;
            }
            if (!tokenize(vocab, text, want_add_special(vocab, text), toks)) {
                setLastError("Не удалось разобрать запрос на токены");
                return false;
            }
            if (static_cast<int>(toks.size()) <= limit) break;
            // drop the oldest pair: [first_dropable] and, if it is a user message followed by assistant, that reply too
            if (idx.size() <= first_dropable + 1) {
                setLastError("Запрос слишком длинный для контекста модели (" + std::to_string(toks.size()) +
                             " токенов при окне " + std::to_string(g_n_ctx) + "). Сократите запрос или увеличьте окно контекста.");
                return false;
            }
            idx.erase(idx.begin() + static_cast<long>(first_dropable));
            if (idx.size() > first_dropable + 1 && roles[idx[first_dropable]] == "assistant") {
                idx.erase(idx.begin() + static_cast<long>(first_dropable));
            }
        }
        return generate(toks, {}, params, cb, out);
    });
}

std::string sysInfo() {
    std::string s;
    try {
        ensure_backend();
        // a running request must not delay this call; inside a callback this thread already owns g_run
        std::unique_lock<std::mutex> lk(g_run, std::defer_lock);
        if (!t_in_request) lk.try_lock();
        const bool own = lk.owns_lock() || t_in_request;
        const char * si = llama_print_system_info();
        s = si ? si : "";
        s += "\nbackend variant: ";
#ifdef YFEE_LLM_BACKEND_DL
        s += "runtime-selected";
#else
        s += "static";
#endif
        if (own && g_loaded) {
            char desc[256] = {0};
            llama_model_desc(g_model, desc, sizeof(desc));
            s += "\nmodel: ";
            s += desc;
            s += ", n_ctx=" + std::to_string(g_n_ctx) + ", threads=" + std::to_string(llama_n_threads(g_ctx));
        } else {
            s += own ? "\nmodel: not loaded" : "\nmodel: busy";
        }
    } catch (...) {
    }
    return s;
}

}  // namespace yfeellm
