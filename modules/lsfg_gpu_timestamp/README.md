# Optional LSFG GPU timestamp writes

Ports the LSFG interpolation-time update from `klark231/mhrise-recomp` v1.0.139 (change `f15d15b`). LSFG records the uniform field with `vkCmdUpdateBuffer` before compute reads it, leaving the mipmap variant unchanged. This removes the CPU fence waits needed solely to edit mapped constants between adaptive pictures. The existing GPU duration queries, frame pacing and resource-lifetime fences remain in use.

Remove this directory and rebuild the native runtime to restore host-mapped writes and their original fence waits. MAKO-FG and the built-in generator still set their time with push constants.
