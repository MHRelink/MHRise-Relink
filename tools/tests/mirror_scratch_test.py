"""Compare production mirror checking/uploads with fresh and reused scratch vectors."""
from pathlib import Path
import os
import re
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    production = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    start = production.index("    m->used_frame = frame_;", production.index("const Executor::Mirror* Executor::mirror("))
    end = production.index("\n}\n", start)
    current = production[start:end]
    declarations = (
        "static std::vector<std::pair<size_t, size_t>> byte_runs;",
        "static std::vector<std::pair<Staging::Alloc, VkBufferCopy>> copies;",
    )
    legacy = current
    for declaration, name in zip(declarations, ("byte_runs", "copies")):
        assert current.count(declaration) == 1 and current.count(f"    {name}.clear();") == 1
        legacy = legacy.replace(declaration, declaration.removeprefix("static "))
        legacy = legacy.replace(f"    {name}.clear();\n", "")
    # Observe the selected runs without changing their storage or production control flow.
    current = current.replace("    check_timer.reset();", "    check_timer.reset();\n    observe_runs(byte_runs);")
    legacy = legacy.replace("    check_timer.reset();", "    check_timer.reset();\n    observe_runs(byte_runs);")
    constants = "\n".join(re.search(pattern, production).group() for pattern in (
        r"constexpr VkDeviceSize kStagingChunk\s*=[^;]+;",
        r"static constexpr uint64_t kMirrorMin\s*=[^;]+;",
    ))
    harness = r'''
#include <algorithm>
#include <array>
#include <atomic>
#include <cassert>
#include <cstdint>
#include <cstdlib>
#include <cstring>
#include <iostream>
#include <map>
#include <new>
#include <optional>
#include <utility>
#include <vector>
bool tracking = false;
size_t allocations = 0;
void* operator new(size_t size) {
    if (tracking) ++allocations;
    if (void* p = std::malloc(size ? size : 1)) return p;
    throw std::bad_alloc();
}
void operator delete(void* p) noexcept { std::free(p); }
void operator delete(void* p, size_t) noexcept { std::free(p); }
using VkDeviceSize = uint64_t;
using VkBuffer = uint64_t;
struct VkBufferCopy { uint64_t srcOffset, dstOffset, size; };
@CONSTANTS@
constexpr size_t kWatchPage = 4096;
std::vector<uint64_t> revisions;
uint64_t range_hash(const uint8_t* p, size_t size) {
    uint64_t h = 1469598103934665603ull;
    for (size_t i = 0; i < size; ++i) h = (h ^ p[i]) * 1099511628211ull;
    return h;
}
namespace nnsdk::watch {
void collect(uint64_t, uint64_t size, std::vector<uint64_t>& keys, std::vector<std::pair<size_t, size_t>>* runs) {
    const size_t n = (size + kWatchPage - 1) / kWatchPage;
    const bool first = keys.size() != n;
    if (first) keys.assign(n, 0);
    for (size_t i = 0; i < n; ++i) {
        if (!first && keys[i] == revisions[i]) continue;
        keys[i] = revisions[i];
        const size_t at = i * kWatchPage, len = std::min<size_t>(kWatchPage, size - at);
        if (!runs->empty() && runs->back().first + runs->back().second == at) runs->back().second += len;
        else runs->push_back({at, len});
    }
}
}
bool no_direct = true;
#define NVN_FLAG(name) no_direct
struct Event {
    char kind{};
    uint64_t source{}, destination{}, src_offset{}, dst_offset{}, size{}, hash{};
    bool operator==(const Event&) const = default;
};
struct Record {
    size_t count{}, run_count{};
    std::array<Event, 64> events{};
    std::array<std::pair<size_t, size_t>, 64> runs{};
    bool operator==(const Record&) const = default;
};
struct Staging {
    struct Alloc { VkBuffer buffer{}; uint64_t offset{}; uint8_t* data{}; };
    std::vector<uint8_t> arena;
    std::array<Alloc, 64> slices{};
    std::array<uint64_t, 64> sizes{};
    size_t cursor{}, attempts{}, fail_at = ~size_t{};
    explicit Staging(size_t size) : arena(size + 4096) {}
    void reset() { cursor = attempts = 0; }
    Alloc alloc(uint64_t size, uint64_t align) {
        const size_t i = attempts++;
        assert(i < slices.size());
        if (i == fail_at) return {};
        cursor = (cursor + align - 1) / align * align;
        assert(cursor + size <= arena.size());
        const Alloc a{100 + i, (i + 1) * 32, arena.data() + cursor};
        slices[i] = a; sizes[i] = size; cursor += size;
        return a;
    }
};
struct Fixture;
Fixture* active;
void vkCmdCopyBuffer(int, VkBuffer, VkBuffer, unsigned, const VkBufferCopy*);
enum { kLdMirrorCheck, kLdMirrorCopy };
struct LoadTimer { LoadTimer(Fixture&, int, uint64_t = 0) {} };
struct Fixture {
    struct Mirror {
        static constexpr int kVersions = 3;
        VkBuffer buffer = 77;
        uint64_t size{}, checked{}, used_frame{}, used_submit{};
        std::vector<uint64_t> pages;
        bool watched{}, unread{}, direct{};
        int hot{}, cur{};
        VkBuffer versions[kVersions]{200, 201, 202};
        uint8_t* version_data[kVersions]{};
        uint64_t version_submit[kVersions]{};
    } mirror;
    Staging storage;
    Staging* staging_ = &storage;
    std::array<std::vector<uint8_t>, 3> direct_data;
    uint64_t guest_base{}, frame_ = 13, submit_index_ = 1;
    std::atomic<uint64_t> submitted_{10}, completed_{10};
    uint64_t prof_direct_bytes_{}, prof_mirror_bytes_{}, prof_mirror_preloads_{};
    std::map<uint64_t, uint64_t> prof_mirror_top_;
    bool mirror_batch_{}, mirror_batch_barrier_{}, targets_changed_{}, wait_ok = true, promote = false;
    const char* split_why_{};
    int cmd_ = 7;
    Record record;
    Fixture(uint64_t base, size_t size, bool watched) : storage(size), guest_base(base), prof_mirror_top_{{base, 0}} {
        mirror.size = size; mirror.watched = watched;
        mirror.pages.reserve((size + kWatchPage - 1) / kWatchPage);
    }
    void direct() {
        mirror.direct = true;
        for (size_t i = 0; i < 3; ++i) {
            direct_data[i].resize(mirror.size, uint8_t(40 + i));
            mirror.version_data[i] = direct_data[i].data();
        }
        mirror.buffer = mirror.versions[mirror.cur];
    }
    void event(Event e) { assert(record.count < record.events.size()); record.events[record.count++] = e; }
    void full_barrier() { event({'B'}); }
    void end_render_pass() { event({'E'}); }
    void note_gpu_work() { event({'W'}); }
    bool wait_submit_fence(uint64_t submit, uint64_t timeout) { event({'F', submit, 0, 0, 0, timeout}); return wait_ok; }
    bool promote_mirror(Mirror& m) { assert(&m == &mirror); if (promote) m.direct = true; return promote; }
    void observe_runs(const std::vector<std::pair<size_t, size_t>>& runs) {
        assert(runs.size() <= record.runs.size()); record.run_count = runs.size();
        std::copy(runs.begin(), runs.end(), record.runs.begin());
    }
    const Mirror* current(Mirror* m, uint64_t base, uint64_t address, VkDeviceSize* offset) { @CURRENT@ }
    const Mirror* legacy(Mirror* m, uint64_t base, uint64_t address, VkDeviceSize* offset) { @LEGACY@ }
};
void vkCmdCopyBuffer(int cmd, VkBuffer source, VkBuffer destination, unsigned count, const VkBufferCopy* regions) {
    assert(cmd == 7 && count == 1 && destination == active->mirror.buffer);
    const auto& r = *regions;
    const auto i = size_t(source - 100);
    assert(i < active->storage.attempts);
    const auto& a = active->storage.slices[i];
    assert(a.buffer == source && a.offset == r.srcOffset && active->storage.sizes[i] == r.size);
    assert(r.dstOffset + r.size <= active->mirror.size);
    assert(std::memcmp(a.data, reinterpret_cast<const void*>(active->guest_base + r.dstOffset), size_t(r.size)) == 0);
    active->event({'C', source, destination, r.srcOffset, r.dstOffset, r.size, range_hash(a.data, size_t(r.size))});
}
struct Result {
    bool ok{}, unread{}, targets{}, batch_barrier{}, direct{};
    uint64_t offset{}, checked{}, frame{}, submit{}, buffer{}, copied{}, direct_bytes{}, preloads{}, top{};
    int hot{}, cur{};
    std::array<uint64_t, 3> version_submit{}, direct_hash{};
    std::vector<uint64_t> pages;
    Record record;
    bool operator==(const Result&) const = default;
};
std::pair<Result, size_t> run(Fixture& f, uint64_t base, bool optimized) {
    f.record = {}; f.storage.reset(); f.targets_changed_ = false; f.split_why_ = nullptr;
    active = &f; VkDeviceSize offset = ~uint64_t{};
    allocations = 0; tracking = true;
    const auto* result = optimized ? f.current(&f.mirror, base, base + 16, &offset) : f.legacy(&f.mirror, base, base + 16, &offset);
    tracking = false; const size_t count = allocations;
    const auto& m = f.mirror; Result out;
    out.ok = result != nullptr; out.offset = offset; out.checked = m.checked; out.frame = m.used_frame;
    out.submit = m.used_submit; out.buffer = m.buffer; out.unread = m.unread; out.targets = f.targets_changed_;
    out.batch_barrier = f.mirror_batch_barrier_; out.direct = m.direct; out.hot = m.hot; out.cur = m.cur;
    out.copied = f.prof_mirror_bytes_; out.direct_bytes = f.prof_direct_bytes_; out.preloads = f.prof_mirror_preloads_;
    out.top = f.prof_mirror_top_.at(base); out.pages = m.pages; out.record = f.record;
    for (size_t i = 0; i < 3; ++i) {
        out.version_submit[i] = m.version_submit[i];
        if (!f.direct_data[i].empty()) out.direct_hash[i] = range_hash(f.direct_data[i].data(), f.direct_data[i].size());
    }
    return {out, count};
}
void change(std::vector<uint8_t>& memory, size_t at, size_t len) {
    for (size_t i = at; i < at + len; ++i) ++memory[i];
    for (size_t p = at / kWatchPage; p <= (at + len - 1) / kWatchPage; ++p) ++revisions[p];
}
struct Pair {
    std::vector<uint8_t> memory;
    uint64_t base;
    Fixture old_path, new_path;
    Pair(size_t size, bool watched) : memory(size, 7), base(reinterpret_cast<uint64_t>(memory.data())),
        old_path(base, size, watched), new_path(base, size, watched) { revisions.assign((size + kWatchPage - 1) / kWatchPage, 1); }
    std::pair<Result, std::pair<size_t, size_t>> check() {
        const auto old = run(old_path, base, false), fresh = run(new_path, base, true);
        assert(old.first == fresh.first);
        assert(fresh.first.offset == 16 && fresh.first.frame == 13 && fresh.first.submit == 11);
        return {fresh.first, {old.second, fresh.second}};
    }
    void next() { ++old_path.submit_index_; ++new_path.submit_index_; }
};
size_t events(const Record& r, char kind) {
    return size_t(std::count_if(r.events.begin(), r.events.begin() + r.count, [=](const Event& e) { return e.kind == kind; }));
}
int main() {
    for (bool watched : {false, true}) {
        Pair p(size_t(kMirrorPage * 16 + 257), watched);
        auto first = p.check().first;
        assert((first.ok && first.record.run_count == 1 && first.record.runs[0] == std::pair<size_t, size_t>(0, p.memory.size())));
        assert(events(first.record, 'E') == 1 && events(first.record, 'B') == 2 && events(first.record, 'C') == 1);
        assert(first.record.events[0].kind == 'E' && first.record.events[1].kind == 'B' && first.record.events[2].kind == 'W');
        auto same_submit = p.check().first;
        assert(!same_submit.record.count && !same_submit.record.run_count);
        p.next(); auto unchanged = p.check().first;
        assert(!unchanged.record.count && !unchanged.record.run_count);
        for (size_t page = 0; page < 16; page += 2) change(p.memory, page * size_t(kMirrorPage), 1);
        p.next(); auto fragmented = p.check().first;
        assert(fragmented.record.run_count == 8 && events(fragmented.record, 'C') == 8);
        for (size_t page = 0; page < 16; page += 2) change(p.memory, page * size_t(kMirrorPage), 1);
        p.next(); auto warm = p.check();
        assert(warm.second.first > 0 && warm.second.second == 0);
        std::cout << (watched ? "watched" : "hash fallback") << ": repeated fragmented check/upload scratch allocations "
                  << warm.second.first << " -> " << warm.second.second << '\n';
        change(p.memory, 3 * size_t(kMirrorPage), 2 * size_t(kMirrorPage));
        p.next(); auto consecutive = p.check().first;
        assert(consecutive.record.run_count == 1 && consecutive.record.runs[0].first == 3 * kMirrorPage);
        assert(consecutive.record.runs[0].second == 2 * kMirrorPage);
        p.old_path.mirror_batch_ = p.new_path.mirror_batch_ = true;
        change(p.memory, 0, 1); p.next(); auto batch1 = p.check().first;
        assert(batch1.unread && events(batch1.record, 'B') == 1 && !events(batch1.record, 'E'));
        change(p.memory, size_t(kMirrorPage), 1); p.next(); auto batch2 = p.check().first;
        assert(events(batch2.record, 'B') == 0 && events(batch2.record, 'C') == 1);
        p.old_path.mirror_batch_ = p.new_path.mirror_batch_ = false;
        change(p.memory, 0, 1); change(p.memory, 2 * size_t(kMirrorPage), 1);
        p.old_path.storage.fail_at = p.new_path.storage.fail_at = 1;
        p.next(); auto failed = p.check().first;
        assert(!failed.ok && failed.pages.empty() && failed.checked != p.new_path.submit_index_ && !failed.record.count);
        p.old_path.storage.fail_at = p.new_path.storage.fail_at = ~size_t{};
        auto retried = p.check().first;
        assert(retried.ok && retried.record.run_count == 1 && retried.record.runs[0].second == p.memory.size());
        p.next(); auto after_retry = p.check().first;
        assert(after_retry.ok && !after_retry.record.count && !after_retry.record.run_count);
        change(p.memory, 0, 1); p.old_path.storage.fail_at = p.new_path.storage.fail_at = 0;
        p.next(); auto first_failed = p.check().first;
        assert(!first_failed.ok && first_failed.pages.empty() && !first_failed.record.count);
        p.old_path.storage.fail_at = p.new_path.storage.fail_at = ~size_t{};
        assert(p.check().first.ok);
    }
    {
        Pair p(size_t(kStagingChunk + 2 * kMirrorPage + 91), false);
        const auto large = p.check().first;
        assert(large.record.run_count == 1 && events(large.record, 'C') == 2);
        const auto& first = large.record.events[3]; const auto& second = large.record.events[4];
        assert(first.kind == 'C' && first.dst_offset == 0 && first.size == kStagingChunk - 256);
        assert(second.kind == 'C' && second.dst_offset == first.size && second.size == p.memory.size() - first.size);
    }
    {
        Pair p(size_t(kMirrorPage * 3), true); p.check();
        p.old_path.direct(); p.new_path.direct();
        p.next(); auto unchanged = p.check().first;
        assert(unchanged.direct && !unchanged.record.count && unchanged.cur == 0);
        change(p.memory, 0, 1); p.next(); auto direct = p.check().first;
        assert(direct.cur == 1 && direct.direct_bytes == p.memory.size() && !direct.record.count);
        const auto guest_hash = range_hash(p.memory.data(), p.memory.size());
        assert(direct.direct_hash[1] == guest_hash);
        for (auto* f : {&p.old_path, &p.new_path}) {
            f->completed_.store(0); f->mirror.version_submit[0] = 8; f->mirror.version_submit[2] = 9; f->wait_ok = false;
        }
        change(p.memory, 0, 1); p.next(); auto no_slot = p.check().first;
        assert(no_slot.cur == 1 && events(no_slot.record, 'F') == 1 && !events(no_slot.record, 'C'));
        p.old_path.wait_ok = p.new_path.wait_ok = true;
        change(p.memory, 0, 1); p.next(); auto waited = p.check().first;
        assert(waited.cur == 0 && events(waited.record, 'F') == 1 && waited.direct_hash[0] == range_hash(p.memory.data(), p.memory.size()));
        for (auto* f : {&p.old_path, &p.new_path}) {
            f->mirror.version_submit[1] = 12; f->mirror.version_submit[2] = 13;
        }
        change(p.memory, 0, 1); p.next(); auto future = p.check().first;
        assert(future.cur == 0 && !future.record.count);
        // A later non-direct call must clear scratch left by the direct early-return paths.
        p.old_path.mirror.direct = p.new_path.mirror.direct = false;
        change(p.memory, size_t(kMirrorPage), 1); p.next(); auto ordinary = p.check().first;
        assert(ordinary.record.run_count == 1 && events(ordinary.record, 'C') == 1);
        assert(ordinary.record.runs[0].first == kMirrorPage && ordinary.record.runs[0].second == kWatchPage);
    }
    {
        Pair p(size_t(kMirrorPage * 3), false);
        for (auto* f : {&p.old_path, &p.new_path}) {
            f->direct(); f->mirror.direct = false; f->mirror.hot = 7; f->promote = true;
        }
        no_direct = false; const auto promoted = p.check().first; no_direct = true;
        assert(promoted.direct && promoted.cur == 1 && !promoted.record.count && promoted.direct_bytes == p.memory.size());
        assert(promoted.direct_hash[1] == range_hash(p.memory.data(), p.memory.size()));
    }
    std::cout << "Production mirror scratch checks passed: watched/hash runs, copy fields/data/order, batching, split copies, "
                 "same-submit/unchanged/direct returns, staging failure and retry.\n";
}
'''
    harness = harness.replace("@CONSTANTS@", constants).replace("@CURRENT@", current).replace("@LEGACY@", legacy)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-perf-mirror-20261207/tests"
    output.mkdir(parents=True, exist_ok=True)
    run_dir = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run_dir / "mirror_scratch_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing; run from a configured compiler environment")
    executable = run_dir / ("mirror_scratch_test.exe" if os.name == "nt" else "mirror_scratch_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run_dir}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run_dir, check=True)
    subprocess.run([str(executable)], cwd=run_dir, check=True)


if __name__ == "__main__":
    main()
