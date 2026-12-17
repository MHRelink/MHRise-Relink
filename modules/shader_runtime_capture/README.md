# Runtime shader journal (RSPJ v1)

Independent optional capture module. Removing this directory removes the live
capture hook and the warm-up reader for the sidecar; imported RSPK warm-up
continues independently.

`rise_shaders.runtime.rspj` is append-only. Export merges its valid variants
into a temporary RSPK for the backup without modifying the installed pack or
its progress. A journal on its own can also be exported.

* Header: 12 bytes: ASCII `RSPJ`, little-endian `u32 version=1`,
  little-endian `u32 flags=0`.
* Frame: little-endian `u32 payload_size`, payload, little-endian `u64` FNV-1a
  checksum over the payload.
* Payload: little-endian `u64 print`, `u32 stage`, `u32 code_size`, exactly
  `0x880` control bytes, then `code_size` code bytes. Thus
  `payload_size = 16 + 0x880 + code_size`.

The reader snapshots the file length at open, validates complete frames,
control metadata, print hash, and frame checksum; it ignores a partial final
frame. Live translations copy into a bounded 32 MiB background queue so journal
I/O does not run on the translation thread. The writer takes an advisory file
lock, truncates an incomplete tail before a later append, and avoids adding a
shader variant already present. The queue and the on-disk index continue the
code's FNV-1a print over constants `[begin, end)` and the full 0x880-byte
control section, as in the RSPK builder. Old RSPJ frames need no migration.
If that bounded queue is full, the shader is
omitted rather than stalling gameplay.
Warm-up resume identity for this source is `dev:ino`; individual records use
frame offset and payload checksum, so normal append growth does not invalidate
prior progress.
