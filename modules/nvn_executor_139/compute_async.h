// SPDX-License-Identifier: GPL-3.0-or-later
#pragma once

#include <chrono>
#include <cstdint>
#include <future>
#include <unordered_map>
#include <utility>

namespace nvn::executor139 {

// Only the submitter touches these keys. Workers publish through the existing pipeline queue.
template<class Build>
struct ComputeJobs {
    struct Job {
        std::shared_future<Build> future;
        bool warm = false;
        bool ready() const { return future.wait_for(std::chrono::seconds(0)) == std::future_status::ready; }
    };
    enum class Action { Miss, Skip, Join, Retry };

    // A live switch to synchronous compilation joins the original job, even if still busy.
    Action take(uint64_t key, uint64_t frame, bool async, Job& job) {
        if (auto it = pending_.find(key); it != pending_.end()) {
            if (async && !it->second.ready()) return Action::Skip;
            job = std::move(it->second);
            pending_.erase(it);
            return Action::Join;
        }
        if (auto it = retry_at_.find(key); it != retry_at_.end()) {
            if (frame < it->second) return Action::Skip;
            retry_at_.erase(it);
            return Action::Retry;
        }
        return Action::Miss;
    }

    void track(uint64_t key, Job job) { pending_.emplace(key, std::move(job)); }

    // Don't cache a null pipeline forever, or stall every dispatch for the same bad shader.
    void failed_sync(uint64_t key, uint64_t frame) { retry_at_[key] = frame + 1; }

    // A one-shot dispatch may never request its result again. Reap it on the next submit.
    template<class Publish>
    void collect(uint64_t frame, Publish publish) {
        // Drop failure markers of one-shot jobs once the scene has moved on.
        std::erase_if(retry_at_, [frame](const auto& item) { return frame > item.second + 300; });
        for (auto it = pending_.begin(); it != pending_.end();) {
            if (!it->second.ready()) {
                ++it;
                continue;
            }
            auto job = pending_.extract(it++);
            if (!publish(job.key(), job.mapped())) retry_at_[job.key()] = frame;
        }
    }

private:
    std::unordered_map<uint64_t, Job> pending_;
    std::unordered_map<uint64_t, uint64_t> retry_at_;
};

}  // namespace nvn::executor139
