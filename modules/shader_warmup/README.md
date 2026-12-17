# Native shader warm-up protocol

This directory is optional. `program.cpp` includes it only while `warmup.h` is
present; CMake's existing `modules/*/*.cpp` glob compiles `warmup.cpp`. Removing
this directory selects the previous native warm-up path.

The status and control sidecars live under `NIER_DATA` (default `/sdcard/NieR`).
Resume progress is written under `NIER_INTERNO` when that app-private directory
is writable, with a game-data-directory fallback. Existing `NIER_DATA` resume
records are read once when no private checkpoint exists; subsequent progress
stays private and the legacy file is left untouched.

Full prepares all shader stages. Fast keeps large compute shaders and graphics
shaders seen at runtime. Background releases startup immediately and runs one
low-priority worker. Off skips preparation. A foreground run also releases
startup after 180 seconds without progress.

Foreground concurrency scales with available memory, up to six workers. New
work and retries wait below 1024 MB. Buffer allocation gets five attempts
with 2, 4, 6 and 8 second delays. Translation gets three attempts with 3 and
6 second delays. These waits remain interruptible and are excluded from the
translation timeout. An exhausted entry counts toward `failed` for this run
and leaves the run `partial` with `reason=low_memory`. It gets no resume or
quarantine entry, so the next start can try it again.

* `shader_warmup.status`: UTF-8 `key=value`, atomically replaced through a
  same-directory `.tmp` file. Fields are `version=1`, `run_id`, `translator`, `holding`, `state`,
  `reason`, `source_id`, `total`, `done`, `failed`, `quarantined`, `current`,
  and `elapsed_ms`. States: `starting`, `waiting`, `running`, `paused`,
  `skipped`, `complete`, `partial`, `failed`.
* `shader_warmup.control`: Android writes a complete temporary file then
  renames it over the target. Fields: `version=1`, the current `run_id`, and
  `command=pause|continue|background|skip`. A mismatched run ID is ignored. `background`
  releases startup wait but continues at reduced priority; `skip` stops only this run.
* `shader_warmup.resume`: append-only text records, one per successfully
  translated shader confirmed in the disk cache: `v1<TAB>source_id<TAB>record_id<LF>`.
  Memory-only entries stop the run (`spirv_cache_not_persisted`); a progress write
  error stops it with `resume_write_failed`. Neither is a bad shader. RSPK `source_id` is
  `pack:<dev>:<ino>:<size>:<mtime-seconds>:<mtime-nanoseconds>`. RSPJ uses its
  device/inode identity, with each frame's offset and payload hash in its
  record ID. Replacing a pack therefore never reuses its old progress.
* `shader_warmup.suspect` tracks interrupted compiler passes from `current`.
  Each suspect is retried alone. A different pass starts a new observation.
* `shader_warmup.quarantine` stores tab-separated verdicts scoped by translator
  fingerprint and cache key version. Read errors and ordinary translation
  failures only skip the corresponding warm-up record. A 90-second compiler
  timeout or a second interruption of the same pass during a solo retry also
  blocks that exact variant on runtime cache misses. The variant includes
  code, constants, the full control block and the translation key. Cache hits
  remain usable. Stalled workers can finish independently after timeout or skip.

`rise_shaders.pack` is opened once when the native cache first starts. The
installer should validate a temporary pack and atomically rename it over the
target in the same directory; the open descriptor continues reading the old
inode and the new pack starts next process. The runtime sidecar is a separate
append-only `rise_shaders.runtime.rspj`. Only builds with `shader_runtime_capture`
can start preparation from that sidecar alone. Native code never rewrites the imported pack.

The optional Android settings surface lives in `java/io/github/iamwilmar/mhriseport/`.
It reads the bounded status sidecar and atomically writes a run-ID-bound pause,
continue, or skip command. Removing this Java class only removes the controls;
removing this module directory also selects the existing legacy native warm-up
path through `program.cpp`'s `__has_include` guard.
