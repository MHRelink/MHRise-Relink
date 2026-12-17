# Switch timer clock correction

This optional module checks `cntfrq_el0` and a 20 ms measurement of `cntvct_el0` once on first use. If either differs from the Switch's 19.2 MHz rate by more than 1%, the runtime uses `CLOCK_MONOTONIC` scaled to 19.2 MHz. Normal devices keep the hardware counter fast path. The `tick_counter` and `tick_clock` live flags force either source for diagnosis.

`os.cpp` includes this module only while `tick_clock.h` exists. Removing this directory restores the original direct-counter implementation. The source-selection helper is constexpr so the normal, out-of-tolerance, forced-source, and invalid-frequency cases remain directly checkable in a host build.

The timer is sampled at runtime because some devices report a frequency that does not match the virtual counter's actual rate. This does not claim a correction for every vendor clock issue; target-device behavior should be confirmed on affected hardware.
