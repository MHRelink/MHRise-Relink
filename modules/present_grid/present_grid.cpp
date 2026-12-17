#include "present_grid.h"

#include <android/native_window.h>
#include <dlfcn.h>
#include <time.h>

#include <algorithm>
#include <cmath>
#include <cstdint>
#include <cstdlib>
#include <climits>

#include "grid_math.h"
#include "nnsdk/nvn/flags.h"
#include "nnsdk/nvn/objects.h"
#include "nnsdk/nvn/vk.h"

namespace nvn::present_grid {
namespace {

// Reference: mhrise-recomp runtime/src/nnsdk/nvn/window.cpp, GridPacer, commit 416d5ac.
class GridPacer {
public:
    bool next(VkContext* c, Window& w, int64_t period_ns, VkPresentTimeGOOGLE& when) {
        if (NVN_FLAG("no_present_grid")) return false;
        frame_rate(w, period_ns);
        if (!c->display_timing) return false;
        if (w.swapchain != swap_) start(c, w.swapchain);
        const int64_t now = mono_ns();
        if (now - period_at_ >= 2'000'000'000) ask_period(c, now);
        if (get_past_ && now - past_at_ >= 500'000'000) read_past(c, now);
        const uint32_t id = 0x80000001u + 2 * counter_++;  // Odd/high-bit IDs are reserved for this pacer.
        when.presentID = id;
        when.desiredPresentTime = 0;
        const int64_t period = period_;
        int n = 1;
        if (period > 0 && period_ns > 0) {
            const double holds = static_cast<double>(period_ns) / static_cast<double>(period);
            n = static_cast<int>(std::lround(holds));
            if (std::fabs(holds - n) > 0.08) n = 1;
        }
        if (period > 0 && (!margin_ || std::llabs(period - margin_period_) > period / 20)) {
            margin_ = std::clamp<int64_t>(2 * period, period / 2, 3 * period);
            margin_period_ = period;
            margin_at_ = now;
            NVN_LOG("present grid: the screen refreshes every %.3f ms (%.1f Hz), margin %.1f ms\n", period / 1e6,
                    1e9 / period, margin_ / 1e6);
        }
        if (n < 2 || vsync_ <= 0 || period <= 0) {
            last_slot_ = last_frame_slot_ = run_since_ = 0;
            anew_ = false;
            return true;
        }
        if (logged_n_ != n) {
            logged_n_ = n;
            NVN_LOG("present grid: %d refreshes a frame (%.1f fps)\n", n, 1e9 / (n * period));
        }
        const int64_t t = now + margin_;
        int64_t earliest = on_grid(t);
        if (earliest < t) earliest += period;
        if (last_slot_ && last_slot_ < now - 4 * period * n) {
            last_slot_ = last_frame_slot_ = run_since_ = moved_at_ = 0;
            anew_ = false;
        }
        if (last_slot_) last_slot_ = on_grid(last_slot_);
        if (last_frame_slot_) last_frame_slot_ = on_grid(last_frame_slot_);
        int64_t slot = std::max(earliest, last_slot_);
        const int64_t want = last_frame_slot_ + (anew_ ? period : n * period);
        const bool late = last_frame_slot_ && want < earliest;
        anew_ = late && earliest - want > period;
        if (!last_frame_slot_ || want < earliest) {
            if (moved_at_ && now - moved_at_ < 10'000'000'000)
                window_ = std::min<int64_t>(window_ * 2, 32'000'000'000);
            moved_at_ = run_since_ = 0;
        } else {
            slot = std::max(slot, want);
            if (want - earliest >= period) {
                if (!run_since_) run_since_ = now;
                if (now - run_since_ >= window_ && slot == want) {
                    slot -= period;
                    moved_at_ = now;
                    run_since_ = 0;
                }
            } else {
                run_since_ = 0;
            }
            slot = std::max(slot, last_slot_);
        }
        last_frame_slot_ = last_slot_ = slot;
        sent_[(id >> 1) % kRing] = {id, slot, period};
        when.desiredPresentTime = static_cast<uint64_t>(std::max<int64_t>(slot - period / 2, 0));
        return true;
    }

    void reset() { *this = GridPacer{}; }

private:
    static constexpr uint32_t kRing = 64;
    struct Sent {
        uint32_t id = 0;
        int64_t slot = 0, period = 0;
    };
    static int64_t mono_ns() {
        timespec ts;
        clock_gettime(CLOCK_MONOTONIC, &ts);
        return static_cast<int64_t>(ts.tv_sec) * 1'000'000'000 + ts.tv_nsec;
    }
    void start(VkContext* c, VkSwapchainKHR swap) {
        swap_ = swap;
        vsync_ = past_at_ = asked_ = ref_ = 0;
        last_slot_ = last_frame_slot_ = run_since_ = moved_at_ = 0;
        anew_ = false;
        n_after_ = 0;
        for (Sent& e : sent_) e = {};
        get_past_ = reinterpret_cast<PFN_vkGetPastPresentationTimingGOOGLE>(
            vkGetDeviceProcAddr(c->device, "vkGetPastPresentationTimingGOOGLE"));
        get_refresh_ = reinterpret_cast<PFN_vkGetRefreshCycleDurationGOOGLE>(
            vkGetDeviceProcAddr(c->device, "vkGetRefreshCycleDurationGOOGLE"));
        ask_period(c, mono_ns());
    }
    void ask_period(VkContext* c, int64_t now) {
        period_at_ = now;
        VkRefreshCycleDurationGOOGLE d{};
        if (!get_refresh_ || get_refresh_(c->device, swap_, &d) != VK_SUCCESS || d.refreshDuration < 2'000'000 ||
            d.refreshDuration > 50'000'000)
            return;
        const int64_t a = static_cast<int64_t>(d.refreshDuration);
        if (!asked_ || std::llabs(a - asked_) > asked_ / 100) {
            period_ = a;
            ref_ = 0;
        }
        asked_ = a;
    }
    int64_t on_grid(int64_t t) const { return detail::nearest_refresh(t, vsync_, period_); }
    void read_past(VkContext* c, int64_t now) {
        past_at_ = now;
        VkPastPresentationTimingGOOGLE t[64];
        uint32_t n = 64;
        const VkResult r = get_past_(c->device, swap_, &n, t);
        if (r != VK_SUCCESS && r != VK_INCOMPLETE) return;
        if (r == VK_INCOMPLETE) past_at_ = 0;  // Drain a backlog on the next frame, not half a second later.
        for (uint32_t i = 0; i < n; i++) {
            const int64_t shown = static_cast<int64_t>(t[i].actualPresentTime);
            if (shown <= 0 || shown > now || now - shown > 2'000'000'000) continue;
            vsync_ = std::max(vsync_, shown);
            if (asked_ > 0 && (!ref_ || shown < ref_)) {
                ref_ = shown;
            } else if (asked_ > 0 && shown - ref_ >= 2'000'000'000) {
                const int64_t k = (shown - ref_ + asked_ / 2) / asked_, m = k > 0 ? (shown - ref_ + k / 2) / k : 0;
                if (m && std::llabs(m - asked_) <= asked_ / 100) {
                    if (std::llabs(m - period_) > 20'000)
                        NVN_LOG("present grid: the screen's refreshes come every %.4f ms\n", m / 1e6);
                    period_ = m;
                } else {
                    ref_ = shown;
                }
            }
            const Sent& s = sent_[(t[i].presentID >> 1) % kRing];
            if (!(t[i].presentID & 0x80000000u) || !(t[i].presentID & 1u) || s.id != t[i].presentID || !s.slot) continue;
            after_[n_after_++ % 32] = shown - s.slot;
            int64_t base = INT64_MAX;
            for (int a = 0; a < std::min(n_after_, 32); a++) base = std::min(base, after_[a]);
            const bool late = n_after_ >= 8 && shown - s.slot > base + s.period / 2;
            const bool again = late && last_late_ && now - last_late_ < 30'000'000'000;
            if (late) last_late_ = now;
            if (again && now - margin_at_ > 10'000'000'000 && margin_ && margin_ < 3 * s.period) {
                last_late_ = 0;
                margin_ = std::min<int64_t>(margin_ + 2'000'000, 3 * s.period);
                NVN_LOG("present grid: a frame %.1f ms late, the margin is now %.1f ms\n",
                        (shown - s.slot - base) / 1e6, margin_ / 1e6);
            }
        }
    }
    void frame_rate(Window& w, int64_t period_ns) {
        const int fps = period_ns > 0 ? static_cast<int>(1e9 / static_cast<double>(period_ns) + 0.5) : 0;
        if (fps < 10 || fps > 240 || !w.native_window) return;
        const int64_t now = mono_ns();
        if (fps >= top_ || now - top_at_ > 5'000'000'000) {
            top_ = fps;
            top_at_ = now;
        }
        if (top_ == set_ && w.native_window == set_for_) return;
        using SetRate = int (*)(ANativeWindow*, float, int8_t);
        static SetRate set_rate = [] {
            void* h = dlopen("libnativewindow.so", RTLD_NOW);
            return h ? reinterpret_cast<SetRate>(dlsym(h, "ANativeWindow_setFrameRate")) : nullptr;
        }();
        const int r = set_rate ? set_rate(static_cast<ANativeWindow*>(w.native_window), static_cast<float>(top_), 1) : -1;
        NVN_LOG("present grid: window frame rate %d fps%s\n", top_, r ? " (not taken)" : "");
        set_ = top_;
        set_for_ = w.native_window;
        period_at_ = 0;
    }

    VkSwapchainKHR swap_ = VK_NULL_HANDLE;
    PFN_vkGetPastPresentationTimingGOOGLE get_past_ = nullptr;
    PFN_vkGetRefreshCycleDurationGOOGLE get_refresh_ = nullptr;
    int64_t asked_ = 0, period_ = 0, period_at_ = 0, ref_ = 0, vsync_ = 0, past_at_ = 0;
    int64_t margin_ = 0, margin_period_ = 0, margin_at_ = 0, last_late_ = 0;
    int64_t after_[32]{};
    int n_after_ = 0;
    int64_t last_slot_ = 0, last_frame_slot_ = 0, run_since_ = 0, moved_at_ = 0, window_ = 2'000'000'000;
    bool anew_ = false;
    int64_t top_at_ = 0;
    uint32_t counter_ = 0;
    int top_ = 0, set_ = 0, logged_n_ = 0;
    void* set_for_ = nullptr;
    Sent sent_[kRing];
};

GridPacer g_grid_pacer;

}  // namespace

bool next(VkContext* context, Window& window, int64_t frame_period_ns, VkPresentTimeGOOGLE& when) {
    return context && g_grid_pacer.next(context, window, frame_period_ns, when);
}

void reset() { g_grid_pacer.reset(); }

}  // namespace nvn::present_grid
