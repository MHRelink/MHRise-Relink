// Vulkan has no portable programmable-sample-location support on the Android targets.
#include "nnsdk/nvn/nvn.h"
#include "nnsdk/nvn/state.h"

namespace nvn {

void nvnMultisampleStateSetSampleLocationsEnable(MultisampleState*, bool) {}
void nvnMultisampleStateSetSampleLocations(MultisampleState*, int, int, const float*) {}

NVN_PROC(nvnMultisampleStateSetSampleLocationsEnable);
NVN_PROC(nvnMultisampleStateSetSampleLocations);

}  // namespace nvn
