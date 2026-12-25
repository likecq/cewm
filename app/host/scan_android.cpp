#include "scan_host.h"
#include "../src/scan_wedge.h"

#ifdef __ANDROID__
#include <SDL.h>
#include <jni.h>
#include "../android/app_class.h"

namespace cewm {
namespace {
jclass g_cls = nullptr;
jmethodID g_open = nullptr;
jmethodID g_take = nullptr;

bool Ensure(JNIEnv* env) {
    if (g_cls) return true;
    jclass c = AppClass(env, "ru.erhoof.cewm.ScanBridge");
    if (!c) return false;
    g_cls = (jclass)env->NewGlobalRef(c);
    g_open = env->GetStaticMethodID(g_cls, "open", "()V");
    g_take = env->GetStaticMethodID(g_cls, "take", "()Ljava/lang/String;");
    return g_open && g_take;
}
}  // namespace

void ScanOpen() {
    // Camera covers the SDL window. A snapshot started then parks the guest
    // through paste, Enter and the PDA lookup.
    ScanHold(15000);
    JNIEnv* env = (JNIEnv*)SDL_AndroidGetJNIEnv();
    if (!env || !Ensure(env)) return;
    env->CallStaticVoidMethod(g_cls, g_open);
    if (env->ExceptionCheck()) env->ExceptionClear();
}

void ScanPollHost() {
    JNIEnv* env = (JNIEnv*)SDL_AndroidGetJNIEnv();
    if (!env || !Ensure(env)) return;
    jstring s = (jstring)env->CallStaticObjectMethod(g_cls, g_take);
    if (env->ExceptionCheck()) { env->ExceptionClear(); return; }
    if (!s) return;
    const char* utf = env->GetStringUTFChars(s, nullptr);
    if (utf && utf[0]) ScanQueue(utf);
    if (utf) env->ReleaseStringUTFChars(s, utf);
    env->DeleteLocalRef(s);
}
}  // namespace cewm
#else
namespace cewm {
void ScanOpen() {}
void ScanPollHost() {}
}
#endif
