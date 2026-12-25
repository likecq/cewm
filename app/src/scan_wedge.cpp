#include "scan_wedge.h"
#include "emu_runner.h"
#include "haptic.h"

#include <SDL.h>
#include <cstdio>
#include <mutex>
#include <string>
#include <vector>

namespace cewm {
namespace {

std::mutex g_mu;
std::string g_pending;
std::string g_status;
Uint32 g_status_until = 0;

struct Ev { uint8_t vk; bool up; };
std::vector<Ev> g_seq;
size_t g_at = 0;
Uint32 g_next = 0;

bool MapChar(unsigned char c, uint8_t& vk, bool& shift) {
    shift = false;
    if (c >= 'a' && c <= 'z') { vk = (uint8_t)(c - 'a' + 'A'); return true; }
    if (c >= 'A' && c <= 'Z') { vk = c; shift = true; return true; }
    if (c >= '0' && c <= '9') { vk = c; return true; }
    switch (c) {
        case ' ': vk = 0x20; return true;
        case '\t': vk = 0x09; return true;
        case '-': vk = 0xBD; return true;
        case '_': vk = 0xBD; shift = true; return true;
        case '=': vk = 0xBB; return true;
        case '+': vk = 0xBB; shift = true; return true;
        case '[': vk = 0xDB; return true;
        case '{': vk = 0xDB; shift = true; return true;
        case ']': vk = 0xDD; return true;
        case '}': vk = 0xDD; shift = true; return true;
        case '\\': vk = 0xDC; return true;
        case '|': vk = 0xDC; shift = true; return true;
        case ';': vk = 0xBA; return true;
        case ':': vk = 0xBA; shift = true; return true;
        case '\'': vk = 0xDE; return true;
        case '"': vk = 0xDE; shift = true; return true;
        case ',': vk = 0xBC; return true;
        case '<': vk = 0xBC; shift = true; return true;
        case '.': vk = 0xBE; return true;
        case '>': vk = 0xBE; shift = true; return true;
        case '/': vk = 0xBF; return true;
        case '?': vk = 0xBF; shift = true; return true;
        case '`': vk = 0xC0; return true;
        case '~': vk = 0xC0; shift = true; return true;
        case '!': vk = '1'; shift = true; return true;
        case '@': vk = '2'; shift = true; return true;
        case '#': vk = '3'; shift = true; return true;
        case '$': vk = '4'; shift = true; return true;
        case '%': vk = '5'; shift = true; return true;
        case '^': vk = '6'; shift = true; return true;
        case '&': vk = '7'; shift = true; return true;
        case '*': vk = '8'; shift = true; return true;
        case '(': vk = '9'; shift = true; return true;
        case ')': vk = '0'; shift = true; return true;
        default: return false;
    }
}

void TapVk(uint8_t vk, bool shift) {
    if (shift) g_seq.push_back({0x10, false});
    g_seq.push_back({vk, false});
    g_seq.push_back({vk, true});
    if (shift) g_seq.push_back({0x10, true});
}

void BuildSeq(const std::string& utf8, bool enter) {
    g_seq.clear();
    g_at = 0;
    for (size_t i = 0; i < utf8.size();) {
        unsigned char c = (unsigned char)utf8[i];
        if (c < 0x80) {
            if (c == '\r' || c == '\n') { i++; continue; }
            uint8_t vk = 0;
            bool shift = false;
            if (MapChar(c, vk, shift)) TapVk(vk, shift);
            i++;
            continue;
        }
        // Skip a UTF-8 sequence: the guest keyboard path is VK-only.
        if ((c & 0xE0) == 0xC0) i += 2;
        else if ((c & 0xF0) == 0xE0) i += 3;
        else if ((c & 0xF8) == 0xF0) i += 4;
        else i++;
        if (i > utf8.size()) i = utf8.size();
    }
    if (enter) TapVk(0x0D, false);  // PDA edtInput_KeyDown accepts Enter, then reads the field
}

void BuildCtrlA() {
    g_seq.clear();
    g_at = 0;
    g_seq.push_back({0x11, false});
    g_seq.push_back({0x41, false});
    g_seq.push_back({0x41, true});
    g_seq.push_back({0x11, true});
}

std::string g_share;
std::string g_ime;
std::string g_scan_enter;
Uint32 g_scan_deadline = 0;
Uint32 g_scan_enter_at = 0;
Uint32 g_scan_paste_at = 0;
bool g_scan_waiting = false;
int g_scan_phase = 0;  // 1: select the field, 2: wait for paste, 3: send Enter
Uint32 g_hold_until = 0;

bool HasWide(const std::string& utf8) {
    for (unsigned char c : utf8) if (c >= 0x80) return true;
    return false;
}

bool Utf8ToUtf16(const std::string& utf8, std::string& out) {
    out.clear();
    for (size_t i = 0; i < utf8.size();) {
        unsigned char c = (unsigned char)utf8[i];
        unsigned cp = 0;
        int n = 1;
        if (c < 0x80) { cp = c; n = 1; }
        else if ((c & 0xE0) == 0xC0 && i + 1 < utf8.size()) { cp = c & 0x1F; n = 2; }
        else if ((c & 0xF0) == 0xE0 && i + 2 < utf8.size()) { cp = c & 0x0F; n = 3; }
        else if ((c & 0xF8) == 0xF0 && i + 3 < utf8.size()) { cp = c & 0x07; n = 4; }
        else return false;
        for (int k = 1; k < n; k++) {
            unsigned char t = (unsigned char)utf8[i + k];
            if ((t & 0xC0) != 0x80) return false;
            cp = (cp << 6) | (t & 0x3F);
        }
        i += n;
        if (cp >= 0x10000) {
            cp -= 0x10000;
            unsigned hi = 0xD800 + (cp >> 10), lo = 0xDC00 + (cp & 0x3FF);
            out.push_back((char)(hi & 0xFF)); out.push_back((char)(hi >> 8));
            out.push_back((char)(lo & 0xFF)); out.push_back((char)(lo >> 8));
        } else {
            out.push_back((char)(cp & 0xFF)); out.push_back((char)(cp >> 8));
        }
    }
    return true;
}

bool WritePaste(const std::string& utf8, const char* stem) {
    if (g_share.empty()) return false;
    std::string u16;
    if (!Utf8ToUtf16(utf8, u16) || u16.empty() || u16.size() > 2000) return false;
    const std::string text = g_share + "/PDA/" + stem + ".u16";
    const std::string flag = g_share + "/PDA/" + stem + ".flag";
    FILE* f = fopen(text.c_str(), "wb");
    if (!f) return false;
    const bool ok = fwrite(u16.data(), 1, u16.size(), f) == u16.size();
    fclose(f);
    if (!ok) return false;
    f = fopen(flag.c_str(), "wb");
    if (!f) return false;
    fputc('1', f);
    fclose(f);
    return true;
}

}  // namespace

void ScanHold(unsigned ms) {
    const Uint32 until = SDL_GetTicks() + ms;
    std::lock_guard<std::mutex> lk(g_mu);
    if ((Sint32)(until - g_hold_until) > 0) g_hold_until = until;
}

bool ScanHoldSave() {
    std::lock_guard<std::mutex> lk(g_mu);
    return !g_pending.empty() || !g_ime.empty() || g_scan_waiting || g_at < g_seq.size()
        || SDL_GetTicks() < g_hold_until;
}

void ScanQueue(const std::string& utf8) {
    std::lock_guard<std::mutex> lk(g_mu);
    g_pending = utf8;
    const Uint32 until = SDL_GetTicks() + 6000;
    if ((Sint32)(until - g_hold_until) > 0) g_hold_until = until;
}

bool ScanBusy() {
    std::lock_guard<std::mutex> lk(g_mu);
    return !g_pending.empty() || !g_ime.empty() || g_scan_waiting || g_at < g_seq.size();
}

const char* ScanStatus() {
    std::lock_guard<std::mutex> lk(g_mu);
    if (g_status.empty() || SDL_GetTicks() > g_status_until) return "";
    return g_status.c_str();
}

void ScanPump() {
    if (!EmuRunning()) return;
    std::string take;
    {
        std::lock_guard<std::mutex> lk(g_mu);
        if (!g_pending.empty() && g_at >= g_seq.size()) {
            take.swap(g_pending);
        }
    }
    if (!take.empty()) {
        HapticTick();
        {
            std::lock_guard<std::mutex> lk(g_mu);
            g_status = take;
            g_status_until = SDL_GetTicks() + 2500;
        }
        // The guest helper pastes the whole barcode and presses Enter itself.
        g_scan_enter = take;
        g_scan_waiting = true;
        g_scan_phase = 2;
        g_scan_enter_at = 0;
        if (!WritePaste(take, "scan")) {
            BuildSeq(take, true);
            g_next = SDL_GetTicks();
            g_scan_waiting = false;
            g_scan_phase = 0;
            fprintf(stderr, "scan wedge: %s\n", take.c_str());
        } else {
            g_scan_deadline = SDL_GetTicks() + 4500;
            fprintf(stderr, "scan paste %u: %s\n", SDL_GetTicks(), take.c_str());
        }
    }
    if (g_scan_waiting && g_at >= g_seq.size()) {
        const Uint32 now = SDL_GetTicks();
        const char* stem = g_scan_phase == 4 ? "ime" : "scan";
        const std::string flag = g_share + "/PDA/" + stem + ".flag";
        FILE* f = fopen(flag.c_str(), "rb");
        const bool pending = f != nullptr;
        if (f) fclose(f);
        if (g_scan_phase == 2) {
            if (!pending) {
                g_scan_waiting = false;
                g_scan_phase = 0;
                ScanHold(8000);  // PDA lookup starts after Enter; do not park the guest yet
                fprintf(stderr, "scan enter after paste %u\n", now);
            } else if (now >= g_scan_deadline) {
                // Older helper still running after a resume only watches ime.flag.
                remove(flag.c_str());
                if (WritePaste(g_scan_enter, "ime")) {
                    g_scan_phase = 4;
                    g_scan_deadline = now + 2000;
                    fprintf(stderr, "scan paste fallback\n");
                } else {
                    BuildSeq(g_scan_enter, true);
                    g_next = now;
                    g_scan_waiting = false;
                    g_scan_phase = 0;
                    fprintf(stderr, "scan paste timeout, typed instead\n");
                }
            }
        } else if (g_scan_phase == 4) {
            if (pending && now >= g_scan_deadline) {
                remove(flag.c_str());
                BuildSeq(g_scan_enter, true);
                g_next = now;
                g_scan_waiting = false;
                g_scan_phase = 0;
                fprintf(stderr, "scan paste timeout, typed instead\n");
            } else if (!pending) {
                // Older helper deletes ime.flag before the paste lands.
                g_scan_phase = 3;
                g_scan_enter_at = now + 900;
            }
        } else if (g_scan_phase == 3 && now >= g_scan_enter_at) {
            BuildSeq("", true);
            g_next = now;
            g_scan_waiting = false;
            g_scan_phase = 0;
            fprintf(stderr, "scan enter after paste %u\n", now);
        }
    }
    std::string typed;
    {
        std::lock_guard<std::mutex> lk(g_mu);
        if (!g_scan_waiting && g_pending.empty() && !g_ime.empty() && g_at >= g_seq.size()) typed.swap(g_ime);
    }
    if (!typed.empty()) {
        BuildSeq(typed, false);
        g_next = SDL_GetTicks();
    }
    const Uint32 now = SDL_GetTicks();
    if (g_at >= g_seq.size() || now < g_next) return;
    const Ev e = g_seq[g_at++];
    EmuKey(e.vk, e.up);
    g_next = now + 12;
}

void ImeSetShare(const std::string& share_dir) {
    std::lock_guard<std::mutex> lk(g_mu);
    g_share = share_dir;
}

void ImeCommit(const char* utf8) {
    if (!utf8 || !utf8[0]) return;
    std::string text = utf8;
    if (HasWide(text)) {
        if (g_scan_waiting) return;
        if (!WritePaste(text, "ime")) fprintf(stderr, "ime: could not hand Chinese text to the guest\n");
        else fprintf(stderr, "ime paste: %s\n", text.c_str());
        return;
    }
    std::lock_guard<std::mutex> lk(g_mu);
    g_ime += text;
}

void ImeKey(uint8_t vk) {
    if (!EmuRunning()) return;
    EmuKey(vk, false);
    EmuKey(vk, true);
}

}  // namespace cewm
