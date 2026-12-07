"""Exercise production submit diagnostic sampling and its slow-log differences."""
from pathlib import Path
import os
import shutil
import subprocess
import sys
import tempfile


ROOT = Path(__file__).resolve().parents[2]


def main():
    production = (ROOT / "runtime/src/nnsdk/nvn/executor.cpp").read_text(encoding="utf-8")
    run = production[production.index("bool Executor::run("):production.index("void Executor::read_flags()")]
    start = run[run.index('    log_state_ = NVN_FLAG("verbose_log");'):run.index("    submit_index_++;")]
    end = run[run.index("    if (slow && log_state_) {"):run.index("    if (run_ns >= 40'000'000)")]
    assert run.count("log_state_ =") == 1
    harness = r'''
#include <array>
#include <cassert>
#include <cstdint>
#include <cstdio>
#include <cstring>
#include <iostream>
#include <string>
struct CpuStamp { int64_t tv_sec{}, tv_nsec{}; };
struct ThreadUsage { long ru_nvcsw{}, ru_nivcsw{}; };
bool verbose;
unsigned clock_reads, usage_reads, flag_reads, call_count;
std::array<char, 4> calls;
std::string logged;
constexpr int kThreadClock = 3, kThreadUsage = 4, kProcessPriority = 5;
int sample_clock(int clock, CpuStamp* stamp) {
    assert(clock == kThreadClock && clock_reads < 2 && call_count < calls.size());
    calls[call_count++] = 'C';
    *stamp = clock_reads++ == 0 ? CpuStamp{9, 900'000'000} : CpuStamp{10, 250'000'000};
    return 0;
}
int sample_usage(int who, ThreadUsage* usage) {
    assert(who == kThreadUsage && usage_reads < 2 && call_count < calls.size());
    calls[call_count++] = 'R';
    *usage = usage_reads++ == 0 ? ThreadUsage{111, 222} : ThreadUsage{118, 233};
    return 0;
}
bool flag(const char* name) { assert(std::strcmp(name, "verbose_log") == 0); ++flag_reads; return verbose; }
int priority(int who, int tid) { assert(who == kProcessPriority && tid == 77); return -10; }
int thread_id() { return 77; }
template<class... Args> void log_line(const char* format, Args... args) {
    assert(logged.empty());
    char buffer[1024];
    const int size = std::snprintf(buffer, sizeof buffer, format, args...);
    assert(size > 0 && size < sizeof buffer);
    logged = buffer;
}
#define timespec CpuStamp
#define rusage ThreadUsage
#define CLOCK_THREAD_CPUTIME_ID kThreadClock
#define RUSAGE_THREAD kThreadUsage
#define PRIO_PROCESS kProcessPriority
#define clock_gettime sample_clock
#define getrusage sample_usage
#define getpriority priority
#define gettid thread_id
#define id_t int
#define NVN_FLAG(name) flag(name)
#define NVN_LOG(...) log_line(__VA_ARGS__)
struct Fixture {
    bool log_state_ = false;
    uint64_t frame_ = 17, draws_ = 100, dispatches_ = 200;
    struct LoadProf {} p;
    std::string load_summary(const LoadProf&, uint64_t ns) const {
        assert(ns == 80'000'000); return "driver 20 ms; rest 60 ms";
    }
    void submit(bool slow, bool verbose_after_start) {
        const uint64_t draws0 = draws_, dispatches0 = dispatches_;
        const std::array<int, 3> lists{};
        const uint64_t run_ns = slow ? 80'000'000 : 10'000'000;
        @START@
        // A setting edit during the submit takes effect on the next submit.
        verbose = verbose_after_start;
        draws_ += 9; dispatches_ += 5;
        @END@
    }
};
int main() {
    Fixture fixture;
    auto check = [&](const char* name, bool enabled, bool slow, bool changed_to) {
        verbose = enabled;
        clock_reads = usage_reads = flag_reads = call_count = 0;
        calls = {}; logged.clear();
        fixture.submit(slow, changed_to);
        const unsigned pairs = enabled ? (slow ? 2 : 1) : 0;
        assert(clock_reads == pairs && usage_reads == pairs && call_count == pairs * 2 && flag_reads == 1);
        for (unsigned i = 0; i < call_count; ++i) assert(calls[i] == (i % 2 ? 'R' : 'C'));
        if (enabled && slow) {
            assert(logged == "envío lento: 80 ms (CPU del hilo 350 ms, 7 cambios de contexto voluntarios y 11 involuntarios, "
                             "nice -10; frame 17, 3 listas, 9 draws, 5 dispatches): driver 20 ms; rest 60 ms\n");
        } else assert(logged.empty());
        assert(fixture.log_state_ == enabled);
        std::cout << name << ": diagnostic calls " << call_count << '\n';
    };
    check("off fast", false, false, false);
    check("off slow", false, true, false);
    check("on fast", true, false, true);
    check("on slow", true, true, true);
    check("off, toggled on during slow submit", false, true, true);
    check("next submit on", verbose, true, true);
    check("on, toggled off during slow submit", true, true, false);
    check("next submit off", verbose, true, false);
    std::cout << "Production submit diagnostic checks passed: off=0 calls, on fast=2, on slow=4; CPU/context deltas and next-submit settings preserved.\n";
}
'''
    harness = harness.replace("@START@", start).replace("@END@", end)
    output = Path(sys.argv[1]) if len(sys.argv) > 1 else ROOT / "build/test-output/rise-run-diagnostic-sampling-test"
    output.mkdir(parents=True, exist_ok=True)
    run_dir = Path(tempfile.mkdtemp(prefix="run-", dir=output))
    source = run_dir / "run_diagnostic_sampling_test.cpp"
    source.write_text(harness, encoding="utf-8")
    compiler = shutil.which("cl.exe" if os.name == "nt" else "c++")
    if not compiler:
        raise SystemExit("C++ compiler is missing")
    executable = run_dir / ("run_diagnostic_sampling_test.exe" if os.name == "nt" else "run_diagnostic_sampling_test")
    command = ([compiler, "/nologo", "/std:c++20", "/EHsc", "/utf-8", str(source), f"/Fo{run_dir}/", f"/Fe{executable}"]
               if os.name == "nt" else [compiler, "-std=c++20", str(source), "-o", str(executable)])
    subprocess.run(command, cwd=run_dir, check=True)
    subprocess.run([str(executable)], cwd=run_dir, check=True)


if __name__ == "__main__":
    main()
