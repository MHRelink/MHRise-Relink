#include "power_hud/power_hud.h"

#include <atomic>
#include <jni.h>

namespace {
std::atomic<int> g_milliwatts{power_hud::kUnavailable};
}

int power_hud::milliwatts() {
    return g_milliwatts.load(std::memory_order_relaxed);
}

extern "C" JNIEXPORT void JNICALL
Java_io_github_iamwilmar_mhriseport_RisePowerHudModule_nativeSample(JNIEnv*, jclass, jint milliwatts) {
    g_milliwatts.store(milliwatts, std::memory_order_relaxed);
}
