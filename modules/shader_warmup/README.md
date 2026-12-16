# Native shader warm-up protocol

This directory is optional. `program.cpp` includes it only while `warmup.h` is
present; CMake's existing `modules/*/*.cpp` glob compiles `warmup.cpp`. Removing
this directory selects the previous native warm-up path.

Files live under `NIER_DATA` (default `/sdcard/NieR`):

* `shader_warmup.status`: UTF-8 `key=value`, atomically replaced through a
  same-directory `.tmp` file. Fields are `version=1`, `run_id`, `state`,
  `reason`, `source_id`, `total`, `done`, `failed`, `quarantined`, `current`,
  and `elapsed_ms`. States: `starting`, `waiting`, `running`, `paused`,
  `skipped`, `complete`, `failed`.
* `shader_warmup.control`: Android writes a complete temporary file then
  renames it over the target. Fields: `version=1`, the current `run_id`, and
  `command=pause|continue|skip`. A mismatched run ID is ignored. `skip` ends
  only the current process's warm-up; confirmed completions remain resumable.
* `shader_warmup.resume`: append-only text records, one per successfully
  translated shader confirmed in the disk cache: `v1<TAB>source_id<TAB>record_id<LF>`.
  Memory-only entries stop the run (`spirv_cache_not_persisted`); a progress write
  error stops it with `resume_write_failed`. Neither is a bad shader. RSPK `source_id` is
  `pack:<dev>:<ino>:<size>:<mtime-seconds>:<mtime-nanoseconds>`. RSPJ uses its
  device/inode identity, with each frame's offset and payload hash in its
  record ID. Replacing a pack therefore never reuses its old progress.
* `shader_warmup.quarantine`: same tab-separated record shape for returned
  translation/read failures. The failed record is skipped on later runs while
  unrelated records continue.

`rise_shaders.pack` is opened once when the native cache first starts. The
installer should validate a temporary pack and atomically rename it over the
target in the same directory; the open descriptor continues reading the old
inode and the new pack starts next process. The runtime sidecar is a separate
append-only `rise_shaders.runtime.rspj`; native code never rewrites the
imported pack.

The optional Android settings surface lives in `java/io/github/iamwilmar/mhriseport/`.
It reads the bounded status sidecar and atomically writes a run-ID-bound pause,
continue, or skip command. Removing this Java class only removes the controls;
removing this module directory also selects the existing legacy native warm-up
path through `program.cpp`'s `__has_include` guard.
