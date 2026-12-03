#pragma once

#include <atomic>
#include <chrono>
#include <condition_variable>
#include <mutex>

namespace nnsdk {

// Only guest entry points park. The Android looper, Vulkan submission worker and
// driver's threads must remain available to finish work and return the surface.
// During local play the game keeps running in the background so it can answer peers.
class ActivityState {
public:
    using Clock = std::chrono::steady_clock;

    bool update(bool resumed, bool releasing_surface) {
        std::lock_guard lock(mutex_);
        const bool changed = resumed != foreground_;
        foreground_ = resumed;
        releasing_ = releasing_surface;
        settle();
        return changed;
    }

    void keep_running(bool online) {
        std::lock_guard lock(mutex_);
        online_ = online;
        settle();
    }

    void checkpoint() {
        if (!parked_.load(std::memory_order_acquire)) return;
        std::unique_lock lock(mutex_);
        wake_.wait(lock, [this] { return !parked_.load(); });
    }

    Clock::duration active_time() {
        std::lock_guard lock(mutex_);
        return (running_ ? Clock::now() : paused_at_) - start_ - suspended_;
    }

    bool foreground() const { return foreground_.load(); }
    bool running() const { return running_.load(); }

private:
    void settle() {
        const bool running = foreground_ || online_;
        if (running != running_) {
            const auto now = Clock::now();
            if (running) suspended_ += now - paused_at_;
            else paused_at_ = now;
            running_ = running;
        }
        const bool park = !running && !releasing_;
        if (parked_.exchange(park) && !park) wake_.notify_all();
    }

    std::mutex mutex_;
    std::condition_variable wake_;
    std::atomic<bool> parked_{false}, foreground_{true}, running_{true};
    bool releasing_ = false, online_ = false;
    const Clock::time_point start_ = Clock::now();
    Clock::time_point paused_at_{};
    Clock::duration suspended_{};
};

ActivityState& activity_state();
void update_audio_activity(bool resumed);

}  // namespace nnsdk
