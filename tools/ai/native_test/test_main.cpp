// YfeeCode: local test of the llama.cpp core on a real model. Developer: @yfeeeee
// Usage: native_test <model.gguf> [suite ...]   suites: utf8 basic emoji cancel fim stops overflow twice cycles speed (default: all)
#include <atomic>
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <functional>
#include <sstream>
#include <string>
#include <thread>
#include <vector>

#include "llm_core.h"

using namespace yfeellm;
using Clock = std::chrono::steady_clock;

static int g_fail = 0, g_ok = 0;
#define CHECK(cond, msg) do { if (cond) { ++g_ok; std::printf("  ok   %s\n", msg); } else { ++g_fail; std::printf("  FAIL %s  (%s:%d)\n", msg, __FILE__, __LINE__); } } while (0)

static double secs(Clock::time_point a, Clock::time_point b) { return std::chrono::duration<double>(b - a).count(); }

static bool valid_utf8(const std::string & s) {
    std::string t = s;
    std::string r = takeCompleteUtf8(t, false);
    return t.empty() && r == s;   // nothing replaced, nothing left over
}

static bool has_4byte(const std::string & s) {
    for (unsigned char c : s) if (c >= 0xF0) return true;
    return false;
}

static long rss_kb() {
    std::ifstream f("/proc/self/statm");
    long size = 0, res = 0;
    f >> size >> res;
    return res * 4;
}

static std::string head(const std::string & s, size_t n = 300) {
    std::string h = s.substr(0, n);
    for (auto & c : h) if (c == '\n') c = ' ';
    return h + (s.size() > n ? "..." : "");
}

static std::string g_model;
static int g_ctx = 4096;

struct Run {
    std::string out;
    std::vector<std::string> pieces;
    bool ok = false;
    double total = 0, first = 0, gen = 0;  // seconds: whole, to first piece, first piece to last
    bool all_valid = true;
    std::string joined;
};

static Run run_chat(const std::vector<std::string> & roles, const std::vector<std::string> & contents, int maxTokens,
                    float temp = 0.2f, std::function<bool(const std::string &)> extra = nullptr) {
    Run r;
    GenParams p;
    p.maxTokens = maxTokens;
    p.temperature = temp;
    auto t0 = Clock::now();
    Clock::time_point tf{}, tl{};
    resetCancel();
    r.ok = chat(roles, contents, p, [&](const std::string & piece) {
        auto now = Clock::now();
        if (r.pieces.empty()) tf = now;
        tl = now;
        r.pieces.push_back(piece);
        r.joined += piece;
        if (!valid_utf8(piece)) r.all_valid = false;
        return extra ? extra(piece) : true;
    }, r.out);
    auto t1 = Clock::now();
    r.total = secs(t0, t1);
    if (!r.pieces.empty()) { r.first = secs(t0, tf); r.gen = secs(tf, tl); }
    return r;
}

static bool load_model(int nCtx = 0, int thr = 4) {
    bool ok = load(g_model, nCtx ? nCtx : g_ctx, thr);
    if (!ok) std::printf("  load error: %s\n", lastError().c_str());
    return ok;
}

// ------------------------------------------------------------------------------------------------ suites

static void t_utf8() {
    std::printf("[utf8]\n");
    // 4-byte emoji split byte by byte
    std::string emoji = "a\xF0\x9F\x98\x80z\xD0\x9F\xD1\x80\xD0\xB8";   // a😀zПри
    std::string buf, got;
    bool mid_ok = true;
    for (char c : emoji) {
        buf += c;
        std::string part = takeCompleteUtf8(buf, false);
        if (!valid_utf8(part)) mid_ok = false;
        got += part;
    }
    got += takeCompleteUtf8(buf, true);
    CHECK(got == emoji && buf.empty() && mid_ok, "bytes arriving one by one are delivered only as whole characters");
    std::string bad = "ok\xFF" "x\xC0\xAF" "y\xED\xA0\x80" "z";           // invalid byte, overlong, surrogate
    std::string t = bad;
    std::string fixed = takeCompleteUtf8(t, true);
    CHECK(valid_utf8(fixed) && fixed.find("ok") == 0 && fixed.find('z') != std::string::npos, "broken bytes become U+FFFD");
    std::string cut = "ab\xE2\x82";
    std::string c1 = takeCompleteUtf8(cut, false);
    CHECK(c1 == "ab" && cut == "\xE2\x82", "an incomplete tail is held back");
    std::string c2 = takeCompleteUtf8(cut, true);
    CHECK(c2 == "\xEF\xBF\xBD" && cut.empty(), "an incomplete tail at the end becomes U+FFFD");
}

static void t_basic() {
    std::printf("[basic] russian chat\n");
    CHECK(load_model(), "load");
    CHECK(isLoaded(), "isLoaded");
    Run a = run_chat({"user"}, {"Напиши на Python функцию, которая возвращает факториал"}, 300);
    std::printf("  A (%zu pieces, %.1fs): %s\n", a.pieces.size(), a.total, head(a.joined).c_str());
    CHECK(a.ok, "chat 1 ok");
    CHECK(a.joined == a.out, "stream equals the returned text");
    CHECK(a.all_valid, "every streamed piece is valid UTF-8");
    CHECK(a.joined.find("def ") != std::string::npos && (a.joined.find("factorial") != std::string::npos || a.joined.find("факториал") != std::string::npos), "answer contains a factorial function");
    Run b = run_chat({"system", "user"}, {"Ты помощник для программистов. Отвечай по-русски.", "Сделай HTML-страницу с кнопкой, которая меняет цвет фона"}, 500);
    std::printf("  B (%zu pieces, %.1fs): %s\n", b.pieces.size(), b.total, head(b.joined).c_str());
    CHECK(b.ok && b.all_valid, "chat 2 ok, valid UTF-8");
    CHECK(b.joined.find("<button") != std::string::npos && b.joined.find("background") != std::string::npos, "answer has a button and background change");
    bool cyr = false;
    for (size_t i = 0; i + 1 < b.joined.size(); ++i) if ((unsigned char) b.joined[i] == 0xD0 || (unsigned char) b.joined[i] == 0xD1) cyr = true;
    CHECK(cyr, "answer contains Cyrillic (system prompt respected)");
}

static void t_emoji() {
    std::printf("[emoji]\n");
    CHECK(load_model(), "load");
    Run r = run_chat({"user"}, {"Привет! 😀🎉 Ответь коротко и обязательно добавь в ответ несколько эмодзи, например 🚀 и 🔥."}, 120);
    std::printf("  out: %s\n", head(r.joined).c_str());
    CHECK(r.ok && r.all_valid, "ok, pieces are valid UTF-8");
    CHECK(has_4byte(r.joined), "the answer contains a 4-byte emoji");
    Run e = run_chat({"user"}, {"Повтори дословно: 🙂🙂🙂"}, 30, 0.0f);
    std::printf("  echo: %s\n", head(e.joined).c_str());
    CHECK(e.ok && e.all_valid, "echo ok");
}

static void t_cancel() {
    std::printf("[cancel]\n");
    CHECK(load_model(), "load");
    // cancel from another thread after a few pieces
    std::atomic<int> n{0};
    std::thread canceller;
    auto t0 = Clock::now();
    Run r = run_chat({"user"}, {"Напиши очень длинный рассказ про дракона, не меньше 2000 слов."}, 2000, 0.7f, [&](const std::string &) {
        if (++n == 5) canceller = std::thread([] { cancel(); });
        return true;
    });
    if (canceller.joinable()) canceller.join();
    double dt = secs(t0, Clock::now());
    std::printf("  stopped after %zu pieces, %.1fs\n", r.pieces.size(), dt);
    CHECK(r.ok, "cancel is not an error");
    CHECK(r.pieces.size() >= 5 && r.pieces.size() < 40, "generation stopped right after cancel");
    Run r2 = run_chat({"user"}, {"Скажи привет одним словом."}, 20);
    std::printf("  next: %s\n", head(r2.joined).c_str());
    CHECK(r2.ok && !r2.joined.empty(), "next request works after cancel");
    // cancel while the prompt is being processed
    std::string longq;
    for (int i = 0; i < 120; ++i) longq += "Это длинная строка для обработки запроса номер " + std::to_string(i) + ". ";
    std::thread c2([] { std::this_thread::sleep_for(std::chrono::milliseconds(150)); cancel(); });
    auto t1 = Clock::now();
    Run r3 = run_chat({"user"}, {longq + "Перескажи."}, 200);
    c2.join();
    double d3 = secs(t1, Clock::now());
    std::printf("  cancel in prompt phase: %.2fs, pieces=%zu\n", d3, r3.pieces.size());
    CHECK(r3.ok && r3.pieces.empty(), "cancel during prompt processing stops without output");
    Run r4 = run_chat({"user"}, {"Скажи ура."}, 20);
    CHECK(r4.ok && !r4.joined.empty(), "works after a cancel in the prompt phase");
    // callback returning false
    int cnt = 0;
    Run r5 = run_chat({"user"}, {"Посчитай от 1 до 100 словами."}, 300, 0.2f, [&](const std::string &) { return ++cnt < 3; });
    CHECK(r5.ok && r5.pieces.size() == 3, "callback false stops after that piece");
    // cancel called when idle must not break the next request
    // a cancel that arrives between requests (no resetCancel) stops the next request right after its start
    cancel();
    {
        std::string o;
        bool ok = chat({"user"}, {"Скажи привет."}, GenParams{}, nullptr, o);
        CHECK(ok && o.empty(), "a cancel that came before the request stops it at once (ok, empty)");
    }
    Run r6 = run_chat({"user"}, {"Скажи привет."}, 20);   // run_chat calls resetCancel() first
    CHECK(r6.ok && !r6.joined.empty(), "after resetCancel() the next request works");
    // re-entrant calls from the callback are refused instead of dead-locking
    {
        std::string o, inner;
        bool inner_ok = true, inner_unload_err = false;
        resetCancel();
        GenParams gp; gp.maxTokens = 8; gp.temperature = 0.0f;
        bool ok = chat({"user"}, {"Скажи привет."}, gp, [&](const std::string &) {
            std::string x;
            inner_ok = chat({"user"}, {"x"}, GenParams{}, nullptr, x);
            bool l = load(g_model, 512, 2);
            inner_ok = inner_ok || l;
            unload();
            inner_unload_err = !lastError().empty();
            return false;
        }, o);
        CHECK(ok && !inner_ok && inner_unload_err && isLoaded(), "re-entrant load/unload/chat from the callback is refused, no deadlock");
        (void)sysInfo();
    }
    // Stop during loading: load returns false with the "cancelled" marker, not a load error
    {
        unload();
        std::atomic<bool> done{false};
        std::thread spam([&] { while (!done) { cancel(); std::this_thread::sleep_for(std::chrono::milliseconds(1)); } });
        bool ok = load(g_model, g_ctx, 4);
        bool wc = wasCancelled();
        done = true; spam.join();
        std::printf("  load under cancel: ok=%d cancelled=%d err=%s\n", ok, wc, lastError().c_str());
        CHECK(!ok && wc && !isLoaded(), "Stop during load: false + lastError == cancelled");
        resetCancel();
        CHECK(load_model(), "load works again after a cancelled load");
    }
}

static void t_fim() {
    std::printf("[fim]\n");
    CHECK(load_model(), "load");
    resetCancel();
    GenParams p; p.maxTokens = 64; p.temperature = 0.0f;
    std::string out;
    std::string prompt = "<|fim_prefix|>def factorial(n):\n    if n <= 1:\n        return 1\n    return <|fim_suffix|>\n\nprint(factorial(5))\n<|fim_middle|>";
    bool ok = complete(prompt, {"<|endoftext|>", "<|fim_pad|>", "\n\n"}, p, nullptr, out);
    std::printf("  middle: [%s]\n", head(out).c_str());
    CHECK(ok, "complete ok");
    CHECK(out.find("factorial") != std::string::npos || out.find("n *") != std::string::npos, "the fill is a recursive call that fits the gap");
    CHECK(out.find("<|") == std::string::npos, "no special tokens in the output");
    // html fim
    std::string p2 = "<|fim_prefix|><button id=\"b\">Click</button>\n<script>\ndocument.getElementById('b').addEventListener('click', () => {\n    <|fim_suffix|>\n});\n</script><|fim_middle|>";
    std::string out2;
    ok = complete(p2, {"<|endoftext|>"}, p, nullptr, out2);
    std::printf("  middle2: [%s]\n", head(out2).c_str());
    CHECK(ok && !out2.empty(), "second fill is not empty");
}

static void t_stops() {
    std::printf("[stops]\n");
    CHECK(load_model(), "load");
    GenParams p; p.maxTokens = 80; p.temperature = 0.0f;
    std::string full, cutout;
    complete("<|fim_prefix|>def hello():\n    <|fim_suffix|>\n<|fim_middle|>", {}, p, nullptr, full);
    std::printf("  no stops : [%s]\n", head(full).c_str());
    // a stop string taken from the middle of the unrestricted output (so a part of it is streamed before it matches)
    std::string stop = full.size() > 30 ? full.substr(full.size() / 3, 6) : std::string("print");
    std::vector<std::string> deliver;
    complete("<|fim_prefix|>def hello():\n    <|fim_suffix|>\n<|fim_middle|>", {stop}, p, [&](const std::string & s) { deliver.push_back(s); return true; }, cutout);
    std::string joined; for (auto & d : deliver) joined += d;
    std::printf("  stop=[%s]: [%s]\n", stop.c_str(), head(cutout).c_str());
    size_t pos = full.find(stop);
    if (pos == std::string::npos) {
        CHECK(true, "(model did not print 'print', skip)");
    } else {
        CHECK(cutout == full.substr(0, pos), "output is cut exactly before the stop string");
        CHECK(joined == cutout && joined.find(stop.substr(0, 3) + stop.substr(3)) == std::string::npos, "no part of the stop string is streamed");
    }
}

static void t_overflow() {
    std::printf("[overflow] n_ctx=2048\n");
    CHECK(load_model(2048), "load with n_ctx 2048");
    std::vector<std::string> roles, contents;
    roles.push_back("system"); contents.push_back("Ты краткий помощник.");
    for (int i = 0; i < 40; ++i) {
        roles.push_back("user");
        std::string u = "Вопрос номер " + std::to_string(i) + ": ";
        for (int k = 0; k < 20; ++k) u += "расскажи что-нибудь про число " + std::to_string(i * 100 + k) + ", ";
        contents.push_back(u);
        roles.push_back("assistant");
        std::string a = "Ответ номер " + std::to_string(i) + ": ";
        for (int k = 0; k < 15; ++k) a += "это число интересно по причине " + std::to_string(k) + ". ";
        contents.push_back(a);
    }
    roles.push_back("user"); contents.push_back("Назови слово: КОНЕЦ-ИСТОРИИ. Ответь одним коротким предложением.");
    Run r = run_chat(roles, contents, 100);
    std::printf("  history of %zu messages -> %zu pieces: %s\n", roles.size(), r.pieces.size(), head(r.joined, 150).c_str());
    CHECK(r.ok && !r.joined.empty(), "long history is trimmed and answered");
    // a single message that cannot fit
    std::string huge;
    for (int i = 0; i < 3000; ++i) huge += "слово" + std::to_string(i) + " ";
    Run h = run_chat({"system", "user"}, {"sys", huge}, 100);
    std::printf("  huge message: ok=%d err=%s\n", (int) h.ok, lastError().c_str());
    CHECK(!h.ok && !lastError().empty() && h.out.empty(), "a too long message gives a clear error");
    Run h2 = run_chat({"user"}, {"Скажи привет."}, 20);
    CHECK(h2.ok && !h2.joined.empty(), "works after the overflow error");
    // complete with huge prompt
    GenParams p; p.maxTokens = 32; p.temperature = 0;
    std::string out;
    resetCancel();
    bool ok = complete("<|fim_prefix|>" + huge + "<|fim_suffix|>\n<|fim_middle|>", {}, p, nullptr, out);
    CHECK(ok, "complete with a huge prompt does not crash (prompt tail is kept)");
    // small context + long answer must stop at the window
    CHECK(load_model(512), "load with n_ctx 512");
    Run s = run_chat({"user"}, {"Перечисли числа от 1 до 1000 через запятую."}, 5000, 0.0f);
    std::printf("  n_ctx=512, answer pieces=%zu ok=%d\n", s.pieces.size(), (int) s.ok);
    CHECK(s.ok && s.pieces.size() < 512, "generation stops at the context window");
}

static void t_twice() {
    std::printf("[twice] two requests in a row, prefix reuse\n");
    CHECK(load_model(), "load");
    std::vector<std::string> roles = {"system", "user"};
    std::vector<std::string> contents = {"Ты помощник программиста.", "Что такое замыкание в JavaScript? Объясни подробно, примерно на 200 слов."};
    Run a = run_chat(roles, contents, 200, 0.0f);
    roles.push_back("assistant"); contents.push_back(a.joined);
    roles.push_back("user"); contents.push_back("А приведи короткий пример кода.");
    Run b = run_chat(roles, contents, 150, 0.0f);
    std::printf("  first : prompt+first token %.2fs\n  second: prompt+first token %.2fs (prefix cached)\n", a.first, b.first);
    CHECK(a.ok && b.ok && !a.joined.empty() && !b.joined.empty(), "both answered");
    Run c = run_chat(roles, contents, 150, 0.0f);   // identical request
    auto common_len = [](const std::string & x, const std::string & y) { size_t i = 0; while (i < x.size() && i < y.size() && x[i] == y[i]) ++i; return i; };
    size_t cb = common_len(c.joined, b.joined);
    // Different batch splits change float rounding; greedy text can diverge at a near-tie, but not at once.
    std::printf("  cached(prefix of the previous chat) vs identical repeat: same first %zu of %zu bytes\n", cb, b.joined.size());
    CHECK(c.ok && cb >= 30, "repeat after a prefix-cache hit starts the same way");
    // after a cache hit the result must equal a fresh run
    unload();
    CHECK(load_model(), "reload");
    Run d = run_chat(roles, contents, 150, 0.0f);
    unload();
    CHECK(load_model(), "reload again");
    Run e = run_chat(roles, contents, 150, 0.0f);
    CHECK(e.ok && e.joined == d.joined, "two fresh runs of the same request are identical (deterministic)");
    std::printf("  b: %s\n  c: %s\n  d: %s\n", head(b.joined, 200).c_str(), head(c.joined, 200).c_str(), head(d.joined, 200).c_str());
    size_t cl2 = common_len(d.joined, b.joined);
    std::printf("  fresh state vs cached: same first %zu of %zu bytes\n", cl2, b.joined.size());
    CHECK(d.ok && cl2 >= 30, "result with prefix cache starts like a fresh model state");
    CHECK(c.joined == d.joined, "near-full cache reuse (1 token decoded) gives exactly the fresh result");
}

static void t_cycles() {
    std::printf("[cycles] 20 x load/unload (+ one short request)\n");
    long base = 0, last = 0;
    bool all = true;
    for (int i = 0; i < 20; ++i) {
        bool ok = load(g_model, 2048, 4);
        if (!ok) { all = false; std::printf("  load %d failed: %s\n", i, lastError().c_str()); break; }
        Run r = run_chat({"user"}, {"Скажи: привет"}, 8, 0.0f);
        if (!r.ok) all = false;
        unload();
        if (isLoaded()) all = false;
        long rss = rss_kb();
        if (i == 4) base = rss;
        last = rss;
        if (i % 4 == 0 || i == 19) std::printf("  cycle %2d rss=%ld MB\n", i + 1, rss / 1024);
    }
    CHECK(all, "20 cycles without errors");
    std::printf("  rss after cycle 5: %ld MB, after 20: %ld MB\n", base / 1024, last / 1024);
    CHECK(last - base < 60 * 1024, "memory does not grow (< 60 MB drift over 15 cycles)");
    // repeated load without unload
    CHECK(load(g_model, 2048, 4) && load(g_model, 2048, 4), "load twice in a row (implicit unload)");
    CHECK(!load("/nonexistent/model.gguf", 2048, 4) && !lastError().empty() && !isLoaded(), "a missing file gives an error and leaves nothing loaded");
    unload(); unload();
    Run r = run_chat({"user"}, {"привет"}, 5);
    CHECK(!r.ok && !lastError().empty(), "chat without a model gives an error");
}

static void t_speed() {
    std::printf("[speed] threads=4, n_ctx=4096, greedy\n");
    CHECK(load_model(), "load");
    std::string prompt;
    for (int i = 0; i < 25; ++i) prompt += "Строка " + std::to_string(i) + ": функция обрабатывает входные данные и возвращает результат. ";
    Run r = run_chat({"user"}, {prompt + "Перескажи одним предложением, потом напиши пример кода на Python."}, 160, 0.0f);
    // pieces ~ tokens
    double gen_tps = r.pieces.size() > 1 ? (r.pieces.size() - 1) / r.gen : 0;
    std::printf("  prompt phase until first token: %.2fs; generated %zu pieces, %.1f tok/s\n", r.first, r.pieces.size(), gen_tps);
    CHECK(r.ok && gen_tps > 0, "speed measured");
}

int main(int argc, char ** argv) {
    if (argc < 2) { std::fprintf(stderr, "usage: %s model.gguf [suite...]\n", argv[0]); return 2; }
    g_model = argv[1];
    if (const char * d = std::getenv("YFEE_BACKEND_DIR")) setBackendDir(d);
    if (const char * c = std::getenv("YFEE_CTX")) g_ctx = std::atoi(c);
    std::vector<std::string> suites;
    for (int i = 2; i < argc; ++i) suites.push_back(argv[i]);
    if (suites.empty()) suites = {"utf8", "basic", "emoji", "cancel", "fim", "stops", "overflow", "twice", "cycles", "speed"};
    std::printf("sysinfo: %s\n", head(sysInfo(), 400).c_str());
    for (auto & s : suites) {
        if (s == "utf8") t_utf8();
        else if (s == "basic") t_basic();
        else if (s == "emoji") t_emoji();
        else if (s == "cancel") t_cancel();
        else if (s == "fim") t_fim();
        else if (s == "stops") t_stops();
        else if (s == "overflow") t_overflow();
        else if (s == "twice") t_twice();
        else if (s == "cycles") t_cycles();
        else if (s == "speed") t_speed();
        else std::printf("unknown suite %s\n", s.c_str());
    }
    unload();
    std::printf("\nRESULT: %d ok, %d failed\n", g_ok, g_fail);
    return g_fail ? 1 : 0;
}
