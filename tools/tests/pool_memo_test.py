"""Run production pool lookup and the original baseline against real Objects."""
from pathlib import Path
import os
import re
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def function(source, signature):
    start = source.index(signature)
    brace = source.index("{", start)
    depth, end = 1, brace + 1
    while depth:
        depth += (source[end] == "{") - (source[end] == "}")
        end += 1
    return source[start:end]


def main():
    production = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    state_start = production.index("    struct PoolMemo {")
    state_end = production.index("    void reap_mirrors();", state_start)
    state = production[state_start:state_end]
    lookup = function(production, "bool Executor::pool_range(")
    # Count actual range predicates without replacing the lookup algorithm.
    lookup = lookup.replace("if (last.size &&", "if (++memo_comparisons && last.size &&")
    lookup = lookup.replace("if (m.size &&", "if (++memo_comparisons && m.size &&")
    baseline_state = state.replace("kPoolMemo = 32", "kPoolMemo = 8")
    baseline_state = baseline_state.replace(", pool_memo_last_ = 0", "")
    constants = "\n".join(re.search(pattern, production).group() for pattern in (
        r"static constexpr uint64_t kIndexWindowAlign[^;]+;",
        r"static constexpr uint64_t kMirrorMin[^;]+;"))
    harness = r'''
#include <algorithm>
#include <cassert>
#include <functional>
#include <iostream>
#include <vector>
#include "@OBJECTS_HEADER@"
struct MemoryPool { uint8_t* storage{}; size_t size{}; };
struct Registry {
    nvn::Objects<MemoryPool> objects;
    std::vector<const void*> keys;
    std::function<void()> after_scan;
    uint64_t scans{}, visits{};
    uint64_t generation() { return objects.generation(); }
    void create(uint64_t key, uint64_t start, uint64_t size) {
        const auto* id = reinterpret_cast<const void*>(key);
        if (std::find(keys.begin(), keys.end(), id) == keys.end()) keys.push_back(id);
        auto& pool = objects.create(id);
        pool.storage = reinterpret_cast<uint8_t*>(start); pool.size = size;
    }
    void take(uint64_t key) { objects.take(reinterpret_cast<const void*>(key)); }
    template<class Pred> MemoryPool* find_if(Pred pred) {
        ++scans;
        auto* result = objects.find_if([&](auto key, const MemoryPool& pool) { ++visits; return pred(key, pool); });
        if (after_scan) { auto hook = std::move(after_scan); after_scan = {}; hook(); }
        return result;
    }
    bool contains(uint64_t address, uint64_t start, uint64_t size) {
        return objects.find_if([&](auto, const MemoryPool& pool) {
            return start == reinterpret_cast<uint64_t>(pool.storage) && size == pool.size &&
                   size && address >= start && address - start < size;
        }) != nullptr;
    }
    void reset() {
        for (auto key : keys) objects.take(key);
        keys.clear(); after_scan = {}; scans = visits = 0;
    }
} g_memory_pools;
bool no_pool_memo = false;
#define NVN_FLAG(name) (no_pool_memo)
struct Counts { uint64_t pool_scans{}, pool_visits{}, pool_memo{}; };
struct Executor {
@STATE@
@CONSTANTS@
    bool prof_timing_ = true;
    Counts fine_;
    uint64_t memo_comparisons{};
    bool pool_range(uint64_t, uint64_t*, uint64_t*);
    bool index_window(uint64_t, uint64_t*, uint64_t*);
};
struct Baseline {
@BASELINE_STATE@
    bool prof_timing_ = true;
    Counts fine_;
    uint64_t memo_comparisons{};
    bool pool_range(uint64_t, uint64_t*, uint64_t*);
};
@LOOKUP@
@WINDOW@
// Original production algorithm, retained as the behavioral and work-count baseline.
bool Baseline::pool_range(uint64_t address, uint64_t* start, uint64_t* size) {
    const bool memo = !NVN_FLAG("no_pool_memo");
    const uint64_t generation = g_memory_pools.generation();
    if (memo && generation == pool_memo_generation_)
        for (const PoolMemo& m : pool_memo_)
            if (++memo_comparisons && m.size && address >= m.start && address < m.start + m.size) {
                if (prof_timing_) fine_.pool_memo++;
                *start = m.start; *size = m.size; return true;
            }
    if (prof_timing_) fine_.pool_scans++;
    bool found = false;
    g_memory_pools.find_if([&](const void*, const MemoryPool& pool) {
        if (prof_timing_) fine_.pool_visits++;
        const auto s = reinterpret_cast<uint64_t>(pool.storage);
        if (address < s || address >= s + pool.size) return false;
        *start = s; *size = pool.size; found = true; return true;
    });
    if (!found || !memo) return found;
    if (generation != pool_memo_generation_) {
        for (PoolMemo& m : pool_memo_) m = {};
        pool_memo_generation_ = generation; pool_memo_next_ = 0;
    }
    pool_memo_[pool_memo_next_] = {*start, *size};
    pool_memo_next_ = (pool_memo_next_ + 1) % kPoolMemo;
    return true;
}
template<class E> void hit(E& e, uint64_t address, uint64_t expected_start = 0, uint64_t expected_size = 0) {
    uint64_t start = ~0ull, size = ~0ull;
    assert(e.pool_range(address, &start, &size));
    assert(g_memory_pools.contains(address, start, size));
    if (expected_size) assert(start == expected_start && size == expected_size);
}
template<class E> void miss(E& e, uint64_t address) {
    uint64_t start = 13, size = 17;
    assert(!e.pool_range(address, &start, &size));
    assert(start == 13 && size == 17);
}
template<class E> void behavior() {
    g_memory_pools.reset(); no_pool_memo = false;
    g_memory_pools.create(1, 0x1000, 0x100);
    E edges;
    hit(edges, 0x1000, 0x1000, 0x100); hit(edges, 0x10ff, 0x1000, 0x100); hit(edges, 0x1080);
    assert(edges.fine_.pool_scans == 1 && edges.fine_.pool_memo == 2);
    miss(edges, 0xfff); miss(edges, 0x1100); miss(edges, 0x1100);
    assert(edges.fine_.pool_scans == 4); // Failures are never memoized.
    g_memory_pools.create(2, 0x2000, 0x100);
    hit(edges, 0x1001, 0x1000, 0x100);
    assert(edges.fine_.pool_scans == 5); // An unrelated create still invalidates.
    g_memory_pools.take(1); miss(edges, 0x1001);
    g_memory_pools.create(1, 0x1000, 0x40);
    hit(edges, 0x103f, 0x1000, 0x40); miss(edges, 0x1040);
    g_memory_pools.create(1, 0x1000, 0x80); // Replace the same key and address.
    hit(edges, 0x107f, 0x1000, 0x80);

    E during;
    g_memory_pools.after_scan = [] { g_memory_pools.create(3, 0x3000, 0x100); };
    hit(during, 0x1000); hit(during, 0x1000); hit(during, 0x1000);
    assert(during.fine_.pool_scans == 2 && during.fine_.pool_memo == 1);

    E disabled; no_pool_memo = true;
    hit(disabled, 0x1000); hit(disabled, 0x1000);
    assert(disabled.fine_.pool_scans == 2 && !disabled.fine_.pool_memo && !disabled.memo_comparisons);
    assert(disabled.pool_memo_generation_ == ~0ull);
    no_pool_memo = false; hit(disabled, 0x1000); hit(disabled, 0x1000);
    const auto generation = disabled.pool_memo_generation_; const auto next = disabled.pool_memo_next_;
    no_pool_memo = true; const auto comparisons = disabled.memo_comparisons;
    g_memory_pools.take(1); g_memory_pools.create(1, 0x1000, 0x20);
    hit(disabled, 0x101f, 0x1000, 0x20); miss(disabled, 0x1020);
    assert(disabled.pool_memo_generation_ == generation && disabled.pool_memo_next_ == next);
    assert(disabled.memo_comparisons == comparisons);
    no_pool_memo = false; hit(disabled, 0x101f, 0x1000, 0x20);

    g_memory_pools.reset();
    g_memory_pools.create(1, 0x10000, 0x1000);
    g_memory_pools.create(2, 0x10400, 0x200);
    g_memory_pools.create(3, 0x10000, 0x800);
    E overlap;
    // Existing range memo promises containment, with no registry-first priority for overlaps.
    hit(overlap, 0x10fff, 0x10000, 0x1000); hit(overlap, 0x10420); hit(overlap, 0x10000);
    g_memory_pools.take(1); hit(overlap, 0x10420); miss(overlap, 0x10fff);
    g_memory_pools.take(3); hit(overlap, 0x10420, 0x10400, 0x200); miss(overlap, 0x10600);
    overlap.prof_timing_ = false;
    const auto scans = overlap.fine_.pool_scans, memo = overlap.fine_.pool_memo;
    hit(overlap, 0x10420); miss(overlap, 0x11000);
    assert(overlap.fine_.pool_scans == scans && overlap.fine_.pool_memo == memo);

    g_memory_pools.reset();
    g_memory_pools.create(1, 0x10000, 0x1000); g_memory_pools.create(2, 0x10800, 0x1000);
    E partial;
    hit(partial, 0x10000, 0x10000, 0x1000); hit(partial, 0x117ff, 0x10800, 0x1000);
    hit(partial, 0x10800); // Both overlapping ranges are cached; either containing range is valid.
    hit(partial, 0x10000, 0x10000, 0x1000); hit(partial, 0x10800);
    assert(partial.fine_.pool_scans == 2 && partial.fine_.pool_memo == 3);
}
template<class E> Counts working_set() {
    E e;
    for (int pass = 0; pass < 3; ++pass)
        for (uint64_t pool = 0; pool < 26; ++pool)
            for (int repeat = 0; repeat < 3; ++repeat) hit(e, 0x100000 + pool * 0x2000 + repeat);
    return e.fine_;
}
int main() {
    behavior<Baseline>(); behavior<Executor>();
    g_memory_pools.reset();
    for (uint64_t pool = 0; pool < 26; ++pool) g_memory_pools.create(pool + 1, 0x100000 + pool * 0x2000, 0x1000);
    const auto before = working_set<Baseline>(), after = working_set<Executor>();
    assert(before.pool_scans == 78 && after.pool_scans == 26 && after.pool_visits < before.pool_visits);
    Executor capacity;
    for (uint64_t pool = 26; pool < 33; ++pool) g_memory_pools.create(pool + 1, 0x100000 + pool * 0x2000, 0x1000);
    for (uint64_t pool = 0; pool < 33; ++pool) hit(capacity, 0x100000 + pool * 0x2000);
    const auto scans = capacity.fine_.pool_scans;
    hit(capacity, 0x100000); // FIFO wrapped and evicted slot zero.
    assert(capacity.fine_.pool_scans == scans + 1 && capacity.pool_memo_last_ == 1);
    const auto comparisons = capacity.memo_comparisons;
    for (int repeat = 0; repeat < 1000; ++repeat) hit(capacity, 0x100000);
    assert(capacity.memo_comparisons == comparisons + 1000);
    g_memory_pools.take(1); hit(capacity, 0x102000);
    assert(capacity.pool_memo_last_ == 0 && capacity.pool_memo_next_ == 1);

    g_memory_pools.reset(); g_memory_pools.create(1, 0x2000000, 0xc00000);
    Executor window; uint64_t base = 0, size = 0;
    assert(window.index_window(0x23fffff, &base, &size));
    assert(base == 0x2000000 && size == 0xc00000);
    assert(window.index_window(0x2bfffff, &base, &size));
    assert(base == 0x2800000 && size == 0x400000);
    assert(!window.index_window(0x2c00000, &base, &size));
    std::cout << "PASS: production and original baseline lifecycle, bounds, failures, overlap containment, disabled cache and generation-during-scan; 26-pool host scans "
              << before.pool_scans << " -> " << after.pool_scans << ", registry visits " << before.pool_visits << " -> " << after.pool_visits
              << "; FIFO wrap, generation reset, one-comparison last-slot reuse and index-window bounds.\n";
}
'''
    harness = (harness.replace("@OBJECTS_HEADER@", (ROOT / "runtime/src/nnsdk/nvn/nvn.h").as_posix())
               .replace("@STATE@", state).replace("@BASELINE_STATE@", baseline_state)
               .replace("@CONSTANTS@", constants).replace("@LOOKUP@", lookup)
               .replace("@WINDOW@", function(production, "bool Executor::index_window(")))
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-pool-memo-test"
    output.mkdir(parents=True, exist_ok=True)
    run = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run / "pool_memo_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run / ("pool_memo_test.exe" if os.name == "nt" else "pool_memo_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run, check=True)
    subprocess.run([str(executable)], cwd=run, check=True)


if __name__ == "__main__":
    main()
