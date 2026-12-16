# Busy-wait throttling

This optional AArch64 loader module detects short polling loops and sends their back edge through a gate. After a wait exceeds 2 ms, the gate sleeps briefly between later polls. Short waits remain unchanged.

The loader runs the patch after relocation and probes, before TLS makes the patch area executable. CMake reserves a separate patch-area slice for this module. Set `spin_gate = 0` in `mhr.ini` to disable it. If the module directory is removed, its source and call site are omitted.

Detection is conservative: only short load-based loops with an observed conditional exit are eligible. One slow-path call saves general registers, SIMD registers and condition flags.
