// SPDX-License-Identifier: Apache-2.0
#include "transition_blur.h"
#include "arm64_aot_analyzer.h"
#include "launcher_glass_patch.h"
#include "monet_policy_server.h"
#include "lsposed_hook_backend.h"
#include <unistd.h>
#include <sys/mman.h>

extern "C" {
extern const uint8_t kh_idle_start[], kh_idle_back[], kh_idle_flag[], kh_idle_end[];
extern const uint8_t kh_folder_start[], kh_folder_back[], kh_folder_skip[], kh_folder_flag[], kh_folder_state[];
extern const uint8_t kh_blur_start[], kh_blur_back[], kh_blur_flag[], kh_blur_end[];
}

namespace {
// Written only by the launcher UI isolate. No managed references.
alignas(16) uint64_t folderState[5]{};
void install(const IconHighlightImage& image, size_t at, uint32_t load,
             uint32_t* enabled, uint32_t* installed) {
    const bool folder = enabled == &kh_folder_blur_enabled;
    const bool idle = enabled == &kh_drawer_idle_enabled;
    const auto* start = idle ? kh_idle_start : folder ? kh_folder_start : kh_blur_start;
    const auto offset = [start](const uint8_t* p) {
        return reinterpret_cast<uintptr_t>(p) - reinterpret_cast<uintptr_t>(start);
    };
    const auto size = offset(idle ? kh_idle_end : folder ? kh_blur_end : kh_folder_start);
    const auto resume = offset(idle ? kh_idle_back : folder ? kh_folder_back : kh_blur_back);
    const long page = sysconf(_SC_PAGESIZE);
    if (!at || page <= 0 || size > size_t(page) ||
        kh::arm64::ReadWord(image, at) != load) return;
    const uintptr_t site = reinterpret_cast<uintptr_t>(image.base) + at;
    auto* code = static_cast<uint8_t*>(AllocateLauncherGlassCode(&site, 1, size_t(page)));
    if (!code) return;
    const auto pc = reinterpret_cast<uintptr_t>(code);
    uint32_t branch = 0, back = 0, skip = 0;
    if (!LauncherGlassBranch(site, pc, &branch) ||
        !LauncherGlassBranch(pc + resume, site + 4, &back) ||
        (folder && !LauncherGlassBranch(pc + offset(kh_folder_skip), site + 8, &skip))) {
        munmap(code, size_t(page));
        return;
    }
    memcpy(code, start, size);
    memcpy(code, &load, 4);
    memcpy(code + resume, &back, 4);
    memcpy(code + offset(idle ? kh_idle_flag : folder ? kh_folder_flag : kh_blur_flag), &enabled, sizeof(enabled));
    if (folder) {
        auto* state = folderState;
        memcpy(code + offset(kh_folder_skip), &skip, 4);
        memcpy(code + offset(kh_folder_state), &state, sizeof(state));
    }
    if (!SealLauncherGlassCode(code, size_t(page))) {
        munmap(code, size_t(page));
        return;
    }
    if (PatchArm64Instruction(reinterpret_cast<void*>(site), load, branch) == kHookSuccess)
        __atomic_store_n(installed, 1u, __ATOMIC_RELEASE);
    else munmap(code, size_t(page));
}
}
void InstallTransitionBlur(const IconHighlightImage& image, TransitionBlurSites sites) {
    install(image, sites.folder, 0xfc5e83a0, &kh_folder_blur_enabled, &kh_folder_blur_installed);
    install(image, sites.drawerIdle, 0x910082c2, &kh_drawer_idle_enabled, &kh_drawer_idle_installed);
    install(image, sites.drawer, 0xfc5f03a0, &kh_drawer_blur_enabled, &kh_drawer_blur_installed);
}
