# Pre-launch shader preparation

This entry point runs only when a base PAK is present and no valid rise_shaders.pack is installed. Skipping checkpoints the scan and continues to the game. A successful build activates the validated pack. SPIR-V compilation remains a separate, deferred runtime task.

Remove this directory to launch without the prompt. Removing modules/shader_pack_builder instead hides only the manual actions. Both entries use the same scanner and progress dialog in android/java. Neither requires the optional shader_warmup module.
