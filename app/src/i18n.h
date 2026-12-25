#pragma once
#include <atomic>
#include <cstring>
#include <string>

namespace cewm {
// 0 follows the system, 1 English, 2 Russian, 3 Chinese. Workers also translate download errors.
inline std::atomic<int> language{0};
inline bool system_russian = false;
inline bool system_chinese = false;
inline bool RussianLocale(const char* locale) {
    return locale && locale[0] == 'r' && locale[1] == 'u' &&
        (!locale[2] || locale[2] == '-' || locale[2] == '_');
}
inline bool ChineseLocale(const char* locale) {
    return locale && locale[0] == 'z' && locale[1] == 'h' &&
        (!locale[2] || locale[2] == '-' || locale[2] == '_');
}
inline bool Russian() {
    const int choice = language.load();
    return choice == 2 || (choice == 0 && system_russian);
}
inline bool Chinese() {
    const int choice = language.load();
    return choice == 3 || (choice == 0 && system_chinese);
}
inline const char* ZhOf(const char* en);
inline const char* L(const char* ru, const char* en, const char* zh = nullptr) {
    if (Chinese()) return zh ? zh : ZhOf(en);
    return Russian() ? ru : en;
}
inline const char* Ui(const char* en) {
    if (Chinese()) return ZhOf(en);
    return en;
}
// Generated ROM catalogs keep their original Russian descriptions.
inline std::string RomLabel(const char* label) {
    if (Russian()) return label;
    std::string text = label;
    const char* words[][2] = {
        {"демо", "demo"}, {"альт. управление", "alternative controls"}, {"стиль XP", "XP theme"},
        {"сборка", "build"}, {"испанский", "Spanish"}, {"итальянский", "Italian"},
        {"немецкий", "German"}, {"французский", "French"}, {"японский", "Japanese"},
        {"китайский (трад.)", "Traditional Chinese"}, {"китайский (упр.)", "Simplified Chinese"},
        {"русский", "Russian"}
    };
    if (Chinese()) {
        const char* zh[][2] = {
            {"демо", "演示"}, {"альт. управление", "备用操作"}, {"стиль XP", "XP 主题"},
            {"сборка", "版本"}, {"испанский", "西班牙语"}, {"итальянский", "意大利语"},
            {"немецкий", "德语"}, {"французский", "法语"}, {"японский", "日语"},
            {"китайский (трад.)", "繁体中文"}, {"китайский (упр.)", "简体中文"},
            {"русский", "俄语"}
        };
        for (const auto& word : zh) {
            size_t at = 0;
            while ((at = text.find(word[0], at)) != std::string::npos) {
                text.replace(at, strlen(word[0]), word[1]);
                at += strlen(word[1]);
            }
        }
        return text;
    }
    for (const auto& word : words) {
        size_t at = 0;
        while ((at = text.find(word[0], at)) != std::string::npos) {
            text.replace(at, strlen(word[0]), word[1]);
            at += strlen(word[1]);
        }
    }
    return text;
}
inline bool DeviceEmulator(const char* board) { return !strncmp(board, "devemu", 6); }
}

#include "i18n_zh.h"
