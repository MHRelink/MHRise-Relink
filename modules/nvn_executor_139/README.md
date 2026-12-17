# NVN executor 1.0.139 compatibility

This optional module supplies first-use compute pipeline compilation, GPU-written buffer mirror updates and portable no-op registration for programmable sample-location NVN calls. `executor.cpp` detects `compute_async.h` and `mirror_gpu_parts.h` independently. The optional-source glob picks up `safe_sample_locations.cpp`. Removing `modules/nvn_executor_139` and regenerating the build restores synchronous first-use compute and removes this module's mirror updates and sample-location registration. `modules/nvn_cpu_work` can be enabled or removed separately.

## First-use compute pipelines

The executor checks the live pipeline cache and claims any matching warm-up job. A first miss with a shared SPIR-V identity and a valid shader cache key can use Relink's pipeline workers. Per-stage keys, stripped shader variants and serial drivers stay synchronous. Pipelines already recorded in `pipelines_estado.bin` share the graphics pipeline budget of 8 ms per frame for synchronous creation. Three recorded builds over 20 ms each disable that fast path for the session.

New compute jobs take priority over graphics jobs and background warm-up. Each new foreground job increments the shader HUD counter once and releases it when the worker finishes. Repeated requests for the same key share one future. While it is pending, the executor skips the dispatch before preparing writable overlays. An effect may be missing or frozen for a few frames. Skipped dispatches are not replayed.

Workers capture shader module and layout handles by value. Module retirement waits for queued and running jobs to finish. Live builds use Relink's `DriverPipelineCache` and record successful pipelines for future warm-up. The submitter publishes completed results on demand or at the next command-buffer start, including results for one-shot dispatches.

### Failure and fallback

A failed worker build, exceptional future or empty pipeline releases its pending key. The submitter retries synchronously on the current request or the next request for that key. If the synchronous attempt also fails, further requests in the same frame are skipped. A later frame can retry without a permanent null pipeline in the cache. Unused retry markers expire after 300 frames.

Set `no_cs_async` in the data directory to switch compute compilation to synchronous mode at runtime. A request for a pending key joins its existing job. `no_async_pipelines` disables first-use async compilation for both graphics and compute. Neither switch requires deleting the driver cache.

## Buffer mirrors

GPU-written overlay ranges are copied over CPU uploads. A later GPU write refreshes overlapping mirrors, including nested ranges within the same submission. Removing an overlay invalidates the corresponding CPU page history so stale GPU bytes cannot survive an unchanged CPU hash. `no_mirror_gpu_parts` disables these copies and is read once on first use.

With `nvn_cpu_work` installed, `no_mirror_memo` disables reuse of draw buffer bindings containing mirrors. `no_buffer_memo` disables reuse of the entire buffer prefix. Reuse checks the layout, shader generations, descriptor and copy epochs, overlay changes, bound ranges and current buffer handles and offsets. Images and dynamic descriptor binding still follow the normal draw path.

The executor fallback timestamp uses the existing C-linkage `nnosGetSystemTick()`. Frame/submit hash checks already run every frame/submit by default locally; no sampling option is added.
