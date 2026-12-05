// YfeeCode: batch runner of the on-device model for the local quality evaluation. Developer: @yfeeeee
// Reads JSONL produced by PromptDump (one request per line), runs each through llm_core (chat or complete),
// writes JSONL with the full answer, timings and token counts.
//
// Usage: llm_eval --model m.gguf --in prompts.jsonl --out answers.jsonl [--ctx 4096] [--threads 4]
//                 [--reps 1] [--greedy] [--limit N]
// Input line:  {"id":"..","mode":"chat"|"complete","messages":[{"role":"..","content":".."}],
//               "prompt":"..","stops":[".."],"gen":{"maxTokens":..,"temperature":..,"topP":..,"topK":..,"repeatPenalty":..}}
// Output line: {"id":"..","rep":0,"ok":true,"error":"","text":"..","ms":..,"first_ms":..,"tokens":..,"tok_s":..,"hit_limit":false}
// Note: llm_core seeds its sampler from the clock (no seed in GenParams), so sampled runs are not bit-exact.
// --greedy forces temperature 0 (deterministic); otherwise use --reps to average out sampling noise.
#include <chrono>
#include <cstdio>
#include <cstdlib>
#include <cstring>
#include <fstream>
#include <iostream>
#include <map>
#include <memory>
#include <string>
#include <vector>

#include "llm_core.h"

using Clock = std::chrono::steady_clock;

// ---- minimal JSON (objects, arrays, strings, numbers, bool, null) ----
struct J;
using JP = std::shared_ptr<J>;
struct J {
    enum T { Null, Bool, Num, Str, Arr, Obj } t = Null;
    bool b = false;
    double n = 0;
    std::string s;
    std::vector<JP> a;
    std::map<std::string, JP> o;
    const J * get(const std::string & k) const {
        auto it = o.find(k);
        return it == o.end() ? nullptr : it->second.get();
    }
};

struct Parser {
    const std::string & s;
    size_t i = 0;
    bool err = false;
    explicit Parser(const std::string & src) : s(src) {}
    void ws() { while (i < s.size() && (s[i] == ' ' || s[i] == '\n' || s[i] == '\t' || s[i] == '\r')) ++i; }
    static void put_utf8(std::string & out, unsigned cp) {
        if (cp < 0x80) out += (char) cp;
        else if (cp < 0x800) { out += (char) (0xC0 | (cp >> 6)); out += (char) (0x80 | (cp & 0x3F)); }
        else if (cp < 0x10000) { out += (char) (0xE0 | (cp >> 12)); out += (char) (0x80 | ((cp >> 6) & 0x3F)); out += (char) (0x80 | (cp & 0x3F)); }
        else { out += (char) (0xF0 | (cp >> 18)); out += (char) (0x80 | ((cp >> 12) & 0x3F)); out += (char) (0x80 | ((cp >> 6) & 0x3F)); out += (char) (0x80 | (cp & 0x3F)); }
    }
    unsigned hex4() {
        if (i + 4 > s.size()) { err = true; return 0; }
        unsigned v = std::strtoul(s.substr(i, 4).c_str(), nullptr, 16);
        i += 4;
        return v;
    }
    std::string str() {
        std::string out;
        ++i;  // opening quote
        while (i < s.size() && s[i] != '"') {
            char c = s[i++];
            if (c != '\\') { out += c; continue; }
            if (i >= s.size()) { err = true; break; }
            char e = s[i++];
            switch (e) {
                case 'n': out += '\n'; break;
                case 't': out += '\t'; break;
                case 'r': out += '\r'; break;
                case 'b': out += '\b'; break;
                case 'f': out += '\f'; break;
                case 'u': {
                    unsigned cp = hex4();
                    if (cp >= 0xD800 && cp < 0xDC00 && i + 1 < s.size() && s[i] == '\\' && s[i + 1] == 'u') {
                        i += 2;
                        unsigned lo = hex4();
                        cp = 0x10000 + ((cp - 0xD800) << 10) + (lo - 0xDC00);
                    }
                    put_utf8(out, cp);
                    break;
                }
                default: out += e;
            }
        }
        if (i >= s.size()) err = true; else ++i;
        return out;
    }
    JP val() {
        auto v = std::make_shared<J>();
        ws();
        if (i >= s.size()) { err = true; return v; }
        char c = s[i];
        if (c == '{') {
            v->t = J::Obj; ++i; ws();
            if (i < s.size() && s[i] == '}') { ++i; return v; }
            while (!err) {
                ws();
                if (i >= s.size() || s[i] != '"') { err = true; break; }
                std::string k = str();
                ws();
                if (i >= s.size() || s[i] != ':') { err = true; break; }
                ++i;
                v->o[k] = val();
                ws();
                if (i < s.size() && s[i] == ',') { ++i; continue; }
                if (i < s.size() && s[i] == '}') { ++i; break; }
                err = true;
            }
        } else if (c == '[') {
            v->t = J::Arr; ++i; ws();
            if (i < s.size() && s[i] == ']') { ++i; return v; }
            while (!err) {
                v->a.push_back(val());
                ws();
                if (i < s.size() && s[i] == ',') { ++i; continue; }
                if (i < s.size() && s[i] == ']') { ++i; break; }
                err = true;
            }
        } else if (c == '"') {
            v->t = J::Str; v->s = str();
        } else if (s.compare(i, 4, "true") == 0) { v->t = J::Bool; v->b = true; i += 4; }
        else if (s.compare(i, 5, "false") == 0) { v->t = J::Bool; i += 5; }
        else if (s.compare(i, 4, "null") == 0) { i += 4; }
        else {
            char * end = nullptr;
            v->n = std::strtod(s.c_str() + i, &end);
            if (end == s.c_str() + i) { err = true; return v; }
            v->t = J::Num; i = end - s.c_str();
        }
        return v;
    }
};

static std::string jesc(const std::string & x) {
    std::string o = "\"";
    char buf[8];
    for (unsigned char c : x) {
        switch (c) {
            case '"': o += "\\\""; break;
            case '\\': o += "\\\\"; break;
            case '\n': o += "\\n"; break;
            case '\r': o += "\\r"; break;
            case '\t': o += "\\t"; break;
            default:
                if (c < 0x20) { std::snprintf(buf, sizeof buf, "\\u%04x", c); o += buf; }
                else o += (char) c;
        }
    }
    return o + "\"";
}

static double num(const J * j, const char * k, double def) {
    const J * v = j ? j->get(k) : nullptr;
    return v && v->t == J::Num ? v->n : def;
}
static std::string sval(const J * j, const char * k) {
    const J * v = j ? j->get(k) : nullptr;
    return v && v->t == J::Str ? v->s : "";
}

int main(int argc, char ** argv) {
    std::string model, in, out;
    int ctx = 4096, threads = 4, reps = 1, limit = 0;
    bool greedy = false;
    for (int i = 1; i < argc; ++i) {
        std::string a = argv[i];
        auto next = [&]() -> std::string { return i + 1 < argc ? argv[++i] : ""; };
        if (a == "--model") model = next();
        else if (a == "--in") in = next();
        else if (a == "--out") out = next();
        else if (a == "--ctx") ctx = std::atoi(next().c_str());
        else if (a == "--threads") threads = std::atoi(next().c_str());
        else if (a == "--reps") reps = std::atoi(next().c_str());
        else if (a == "--limit") limit = std::atoi(next().c_str());
        else if (a == "--greedy") greedy = true;
        else { std::fprintf(stderr, "unknown arg %s\n", a.c_str()); return 2; }
    }
    if (model.empty() || in.empty() || out.empty()) {
        std::fprintf(stderr, "usage: llm_eval --model m.gguf --in prompts.jsonl --out answers.jsonl [--ctx N] [--threads N] [--reps N] [--greedy] [--limit N]\n");
        return 2;
    }
    std::ifstream fin(in);
    if (!fin) { std::fprintf(stderr, "cannot open %s\n", in.c_str()); return 2; }
    std::vector<JP> tasks;
    std::string line;
    while (std::getline(fin, line)) {
        if (line.find_first_not_of(" \t\r\n") == std::string::npos) continue;
        Parser p(line);
        JP v = p.val();
        if (p.err || v->t != J::Obj) { std::fprintf(stderr, "bad JSON line: %.80s\n", line.c_str()); return 2; }
        tasks.push_back(v);
        if (limit > 0 && (int) tasks.size() >= limit) break;
    }
    std::ofstream fout(out, std::ios::trunc);
    if (!fout) { std::fprintf(stderr, "cannot write %s\n", out.c_str()); return 2; }

    if (!yfeellm::load(model, ctx, threads)) {
        std::fprintf(stderr, "load failed: %s\n", yfeellm::lastError().c_str());
        return 1;
    }
    std::fprintf(stderr, "loaded; %zu tasks x %d reps\n", tasks.size(), reps);

    int done = 0, total = (int) tasks.size() * reps;
    long long tot_tokens = 0;
    double tot_gen_s = 0;
    for (int rep = 0; rep < reps; ++rep) {
        for (const JP & tj : tasks) {
            const J * t = tj.get();
            const J * g = t->get("gen");
            yfeellm::GenParams gp;
            gp.maxTokens = (int) num(g, "maxTokens", gp.maxTokens);
            gp.temperature = (float) num(g, "temperature", gp.temperature);
            gp.topP = (float) num(g, "topP", gp.topP);
            gp.topK = (int) num(g, "topK", gp.topK);
            gp.repeatPenalty = (float) num(g, "repeatPenalty", gp.repeatPenalty);
            if (greedy) gp.temperature = 0.0f;
            const std::string id = sval(t, "id");
            const std::string mode = sval(t, "mode");

            std::string text;
            int tokens = 0;
            double first_ms = -1;
            auto t0 = Clock::now();
            auto tFirst = t0;
            auto cb = [&](const std::string &) {
                if (tokens == 0) { tFirst = Clock::now(); first_ms = std::chrono::duration<double, std::milli>(tFirst - t0).count(); }
                ++tokens;
                return true;
            };
            bool ok;
            if (mode == "complete") {
                std::vector<std::string> stops;
                if (const J * s = t->get("stops")) for (auto & x : s->a) stops.push_back(x->s);
                ok = yfeellm::complete(sval(t, "prompt"), stops, gp, cb, text);
            } else {
                std::vector<std::string> roles, contents;
                if (const J * m = t->get("messages")) for (auto & x : m->a) { roles.push_back(sval(x.get(), "role")); contents.push_back(sval(x.get(), "content")); }
                ok = yfeellm::chat(roles, contents, gp, cb, text);
            }
            auto t1 = Clock::now();
            double ms = std::chrono::duration<double, std::milli>(t1 - t0).count();
            double gen_s = tokens > 1 ? std::chrono::duration<double>(t1 - tFirst).count() : 0;
            double tok_s = gen_s > 0 ? (tokens - 1) / gen_s : 0;
            tot_tokens += tokens > 1 ? tokens - 1 : 0;
            tot_gen_s += gen_s;
            char head[256];
            std::snprintf(head, sizeof head, ",\"rep\":%d,\"ok\":%s,\"ms\":%.0f,\"first_ms\":%.0f,\"tokens\":%d,\"tok_s\":%.2f,\"hit_limit\":%s",
                          rep, ok ? "true" : "false", ms, first_ms, tokens, tok_s, tokens >= gp.maxTokens - 1 ? "true" : "false");
            fout << "{\"id\":" << jesc(id) << head << ",\"error\":" << jesc(ok ? "" : yfeellm::lastError())
                 << ",\"text\":" << jesc(text) << "}\n";
            fout.flush();
            ++done;
            std::fprintf(stderr, "[%d/%d] %s rep%d %d tok %.1fs %.1f tok/s%s\n", done, total, id.c_str(), rep, tokens, ms / 1000.0, tok_s, ok ? "" : " ERROR");
        }
    }
    std::fprintf(stderr, "avg decode speed: %.2f tok/s\n", tot_gen_s > 0 ? tot_tokens / tot_gen_s : 0.0);
    yfeellm::unload();
    return 0;
}
