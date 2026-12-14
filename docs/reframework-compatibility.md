# REFramework compatibility reference

Checked on December 7, 2026 (Asia/Shanghai). The official latest release was
[REF Nightly 01466](https://github.com/praydog/REFramework-nightly/releases/tag/nightly-01466-898a2848404dd38e103099e07f9bd23300672d5d),
published December 3, 2026 at 01:40:47 UTC. Its source commit is
`898a2848404dd38e103099e07f9bd23300672d5d`. This is the reference used for the
changes below, rather than a version identifier for the complete Android runtime.

## Platform boundary

The APK builds this repository's Lua, managed-object, hook and ImGui bindings into
`libnier.so`. It does not compile the upstream REFramework target. The official
release installs a Windows `dinput8.dll`; its build depends on Win32, DirectX,
MinHook and the PC game layouts. Copying that DLL into an ARM64 Android APK does
not provide a working runtime. See the upstream
[build configuration](https://github.com/praydog/REFramework/blob/898a2848404dd38e103099e07f9bd23300672d5d/CMakeLists.txt)
and this project's `runtime/CMakeLists.txt` Lua targets.

Debug → **Lua / TDB** identifies the implementation as partial Android Lua
compatibility and prints the upstream reference tag and commit. It does not
report upstream's plugin API `1.16.0` as a promise of complete compatibility.
The original native Windows DLL plugin and C# interfaces are not added by this
update.

## Implemented changes

| Behavior | Android change | Upstream evidence |
| --- | --- | --- |
| `number * Vector2f/Vector3f/Vector4f` | Uses the same checked scalar multiplication as `vector * number`, preserving vector type and components. | `src/mods/ScriptRunner.cpp` vector multiplication overloads and `tests/lua/rftest_regression.lua` scalar/vector tests at the reference commit. |
| A boxed numeric argument with a different numeric type | Reads the source numeric payload and validates/reboxes it for the requested parameter type. Same-type objects and reference arguments retain their original path. Integer range, exact-integer and incompatible-object validation remain in place. | `src/mods/bindings/Sdk.cpp` primitive argument conversion; upstream fix `471726021623` on November 28, 2026. |
| `reframework:save_config()` | Queues the scripts' existing `re.on_config_save` callbacks for a game UI frame. Repeated requests coalesce; requests within a save callback wait for a later frame. Pending requests belong to their Lua state. | `src/mods/ScriptRunner.cpp` binding to `REFramework::request_save_config`, and deferred processing in `src/REFramework.cpp`. |

Integer method arguments and numeric boxes still require an exact integer in range.
The field setter has a separate rounding rule described below. Arbitrary structs,
vectors, pointers and Booleans cannot be used as numeric boxes.
The upstream December 3 D3D12 swapchain correction does not apply to the
Android GLES/Vulkan rendering path.

## Optional Android modules added December 14, 2026

See the [module list](../modules/README.md) for each feature and its fallback,
and the [third-party notices](../THIRD_PARTY_NOTICES.md) for sources and licenses.

- **Reload Lua mods** queues a reload of enabled scripts through the existing runtime. The request waits for a safe player update. The old Lua state and its sound cache are released. PAK changes require a restart.
- Integer fields round halfway values away from zero before the existing conversion checks. Boolean method arguments accept `true`, `false`, `0` and `1` (Lua integers only). `#array` uses the same length as `get_Length()` and rejects non-arrays.
- Object calls rank same-arity overloads using actual arguments. Equal scores keep declaration order. Explicit signatures bypass ranking. Overloads on the same receiver can share a hook when stack size and return layout agree. Callbacks can see other calls at that entry. Only common argument slots can be changed. A rejected edit discards that callback's edits and skip request.
- ImGui style variables accept one number for both vector components, or the first component of a two-component value for a scalar.
- `io.open`, `io.lines`, `os.rename` and `os.remove` preserve existing game paths and recognize `reframework/`. Other relative paths use `reframework/data`. Reads prefer private files, then enabled mods in priority order. Writes to mod data go to private storage. Existing absolute-path behavior is unchanged.

### Action Sound FX

The optional `action_sound_player` Lua module plays the script's own files. WAV PCM and float audio are read directly.
Compressed formats such as MP3, M4A and OGG depend on Android's installed codecs. The first play decodes synchronously.
AAudio opens on demand, mixes up to 16 voices at 48 kHz stereo, and closes on pause or after playback ends.
`play(path, -1)` uses the MOD's master volume. The decoded cache is limited to 64 MiB and 1024 clips.

`extract_zip` accepts stored or deflated packs and removes a single common wrapper folder. Limits are 4096 entries,
512 MiB of input, 64 MiB per extracted file and 256 MiB of output. Extraction and `remove_path` only write below the
private data folder. Keep the original pack in an enabled mod. Windows file dialogs and folder import return an empty
selection. `create_zip` and `convert_audio` return `false`. The APK includes no third-party voice packs.

## Verification

Host tests execute the production Lua value bindings, event dispatcher and
scalar conversion code with controlled platform/managed-memory fixtures. They
check both multiplication orders, preservation of source values, deferred and
coalesced saves, state isolation, numeric conversion and rejected inputs.
Local checks use Lua 5.4 and a synthetic TDB71 for reflection tests. They also cover
callback isolation, paths, reload controls, styles, audio mixing and voice ZIPs.
The audio host test replaces AAudio and the Android decoder with test doubles.

These checks establish the tested API behavior. They do not establish complete
nightly API compatibility, PC DLL/C# support, or in-game correctness of every
third-party MOD. The signed APK must also pass a native build, existing HUD
regressions, signature verification and packaged-payload checks. Device testing
requires an attached Android device running the supported game profile.
