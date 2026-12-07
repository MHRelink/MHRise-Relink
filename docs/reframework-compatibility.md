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

Numeric conversion intentionally retains this port's strict validation: a
fractional or out-of-range float is not silently truncated into an integer, and
an arbitrary struct, vector, pointer or Boolean is not treated as a numeric box.
The upstream December 3 D3D12 swapchain correction does not apply to the
Android GLES/Vulkan rendering path.

## Verification

Host tests execute the production Lua value bindings, event dispatcher and
scalar conversion code with controlled platform/managed-memory fixtures. They
check both multiplication orders, preservation of source values, deferred and
coalesced saves, state isolation, numeric conversion and rejected inputs.
The new regressions are also checked against the previous implementation to
confirm they detect the missing behavior.

These checks establish the tested API behavior. They do not establish complete
nightly API compatibility, PC DLL/C# support, or in-game correctness of every
third-party MOD. The signed APK must also pass a native build, existing HUD
regressions, signature verification and packaged-payload checks. Device testing
requires an attached Android device running the supported game profile.
