# Game shader-pack builder

`GameShaderPackBuilder.buildResumable(folders, stage, cancel, progress)` builds a compute-shader pack from the current game's KPKA v4 files. The manual entry point lives in `modules/shader_pack_builder`; the startup prompt lives in `modules/shader_preparation`. Either directory may be removed on its own. `GameShaderPackBuilder` and `ShaderPackBuildDialog` live beside `ShaderPack` in `android/java` and share the same single-worker guard and checkpoint. Both entry points pass the same inputs from `rutas.txt`:

- The first folder must contain a readable, nonempty `re_chunk_000.pak` index. A missing or malformed base index or patch aborts the scan.
- Each later folder is optional. An empty path, missing directory, missing or empty `re_dlc_000.pak` index, or unreadable DLC index skips that entire folder, including any earlier overrides from it. The log identifies the skipped folder by its position after RomFS.
- Numbered patches override earlier rows. The scan deduplicates eligible SDF compute shaders by instruction print. The return value counts skipped DLC folders plus unreadable PAK entries. Folder skips are recounted on each run, so resuming does not count them twice.

The limits are 600,000 distinct indexed entries, 64 MiB per SDF and 1 GiB per pack. A scan with no eligible shaders fails. Game files are read-only.

## Recovery and activation

Use `rise_shaders.pack.building` beside the installed pack. The builder advances its `.state` checkpoint after 1,024 entries or about two seconds, whichever comes first at a row boundary, and on cancellation or completion. It syncs new shader data and the count together before publishing the checkpoint. Rows that add no shaders need only a state update. Cancelling mid-SDF discards just that incomplete row.

Resume validates the saved prefix and drops any uncommitted tail. Changes to the ordered paths, sizes or modification times of accepted PAKs restart the scan. These metadata checks do not detect content changes that preserve all three values.

Only the UI calls `ShaderPack.activate(stage, data)` after a successful, uncancelled build. Activation validates the pack and replaces the installed file, then resets `spirv_warm.done`. Cancellation and build failures leave both files unchanged. The compiled SPIR-V cache is retained.

## Host regression coverage

Local checks compile the UI caller and exercise the production builder on synthetic stored and deflated PAKs. They cover cancellation, checkpoint recovery, failure handling and activation without requiring game files.
