// SPDX-License-Identifier: Apache-2.0
#include "launcher_label_hooks.h"
#include "launcher_label_profile.h"
#include "lsposed_hook_backend.h"
#include "monet_policy_server.h"
#include "verified_elf_image.h"
#include <android/log.h>
#include <string.h>
#include <sys/mman.h>
#include <tuple>
#include <unistd.h>

extern "C" const uint8_t kh_label_folder_color[], kh_label_app_shadow[], kh_label_folder_shadow[];
extern "C" const uint8_t kh_label_title[], kh_label_adaptive[], kh_label_big[], kh_label_template[], kh_label_pre[], kh_label_post[], kh_label_lines[],
        kh_label_config[], kh_label_end[], kh_label_refresh[], kh_label_page_post[], kh_label_page_replay[], kh_label_fade[], kh_label_cache_post[], kh_label_factory_one[], kh_label_factory_two[];
namespace {
uint32_t installed = 0;
bool Reject(const char* why) {
    __android_log_print(ANDROID_LOG_WARN, "KeiHomeLabels", "Labels inactive: %s", why);
    return false;
}
struct BranchSite {
    uintptr_t site;
    size_t bridge_offset;
};
void* AllocateNear(const BranchSite* sites, size_t count, size_t size) {
    if (!count || !sites[0].site) return nullptr;
    const uintptr_t aligned = sites[0].site & ~(uintptr_t(size) - 1);
    for (uintptr_t distance = 0x1000000; distance < 0x7000000; distance += 0x1000000) {
        for (int sign = -1; sign <= 1; sign += 2) {
            const uintptr_t hint = sign > 0 ? aligned + distance : aligned - distance;
            void* p = mmap(reinterpret_cast<void*>(hint), size, PROT_READ | PROT_WRITE,
                           MAP_PRIVATE | MAP_ANONYMOUS, -1, 0);
            if (p == MAP_FAILED) continue;
            const uintptr_t base = reinterpret_cast<uintptr_t>(p);
            bool fits = true;
            for (size_t i = 0; i < count; ++i) {
                const int64_t delta = int64_t(base + sites[i].bridge_offset) - int64_t(sites[i].site);
                if (delta < -0x8000000 || delta >= 0x8000000) {
                    fits = false;
                    break;
                }
            }
            if (fits) return p;
            munmap(p, size);
        }
    }
    return nullptr;
}
bool SameProfile(const LauncherLabelProfile& a, const LauncherLabelProfile& b) {
    return std::tie(
        a.lines_in_x1, a.folder_color_gate, a.app_shadow_gate, a.folder_shadow_gate,
        a.title_color_gate, a.adaptive_mask_gate, a.big_clip_gate,
        a.builder, a.lines, a.config, a.value, a.measure, a.marquee_constructor,
        a.marquee_wrapper_build, a.marquee_wrapper_init, a.marquee_wrapper_type,
        a.allocation_call, a.text_allocator, a.marquee_allocator, a.lines_tail, a.after_text_init,
        a.change_event, a.refresh_call, a.refresh_logger, a.font_refresh,
        a.cell_call, a.cell_visibility, a.prefix_helper, a.editing, a.editing_slot,
        a.cache_post, a.factory_root, a.cache_root, a.shortcut_cid, a.shortcut_tag, a.drag_tag,
        a.fade_call, a.fade_wrap, a.fade_start_field, a.fade_end_field,
        a.prefix_widget_slot, a.ticker_tag, a.cell_controller_field, a.cell_screen_field,
        a.cell_post_expected, a.cell_root_slot, a.text_cid, a.size_cid, a.marquee_tag,
        a.grid_slot, a.config_rx_field, a.rx_value_field, a.width_field, a.source_width_field,
        a.ltr_slot, a.source_slot, a.text_slot, a.style_slot, a.widget_slot, a.lines_slot) ==
        std::tie(
        b.lines_in_x1, b.folder_color_gate, b.app_shadow_gate, b.folder_shadow_gate,
        b.title_color_gate, b.adaptive_mask_gate, b.big_clip_gate,
        b.builder, b.lines, b.config, b.value, b.measure, b.marquee_constructor,
        b.marquee_wrapper_build, b.marquee_wrapper_init, b.marquee_wrapper_type,
        b.allocation_call, b.text_allocator, b.marquee_allocator, b.lines_tail, b.after_text_init,
        b.change_event, b.refresh_call, b.refresh_logger, b.font_refresh,
        b.cell_call, b.cell_visibility, b.prefix_helper, b.editing, b.editing_slot,
        b.cache_post, b.factory_root, b.cache_root, b.shortcut_cid, b.shortcut_tag, b.drag_tag,
        b.fade_call, b.fade_wrap, b.fade_start_field, b.fade_end_field,
        b.prefix_widget_slot, b.ticker_tag, b.cell_controller_field, b.cell_screen_field,
        b.cell_post_expected, b.cell_root_slot, b.text_cid, b.size_cid, b.marquee_tag,
        b.grid_slot, b.config_rx_field, b.rx_value_field, b.width_field, b.source_width_field,
        b.ltr_slot, b.source_slot, b.text_slot, b.style_slot, b.widget_slot, b.lines_slot) &&
        memcmp(a.factory_post, b.factory_post, sizeof(a.factory_post)) == 0 &&
        memcmp(a.factory_expected, b.factory_expected, sizeof(a.factory_expected)) == 0 &&
        memcmp(a.cache_expected, b.cache_expected, sizeof(a.cache_expected)) == 0 &&
        memcmp(a.cell_replay, b.cell_replay, sizeof(a.cell_replay)) == 0 &&
        memcmp(a.post_expected, b.post_expected, sizeof(a.post_expected)) == 0 &&
        memcmp(a.lines_expected, b.lines_expected, sizeof(a.lines_expected)) == 0;
}
void Detour(uintptr_t bridge, uint32_t words[4]) {
    words[0] = 0x58000050; words[1] = 0xd61f0200;
    words[2] = uint32_t(bridge); words[3] = uint32_t(bridge >> 32);
}
} // namespace

bool InstallLauncherLabelsForVerifiedImage(const VerifiedDartImage& loaded,
        const Arm64DartEntryIndex* index) {
    uint32_t expected = 0;
    if (!__atomic_compare_exchange_n(&installed, &expected, 1u, false,
            __ATOMIC_ACQ_REL, __ATOMIC_ACQUIRE)) return expected == 2;
    if (!loaded.valid) return Reject("missing live image");
    const IconHighlightImage image = loaded.HighlightView();
    LauncherLabelProfile p{}; const char* why = nullptr;
    if (!ResolveLauncherLabels(image, &p, &why, index)) return Reject(why ? why : "incomplete image");
    const long queried = sysconf(_SC_PAGESIZE);
    const size_t bytes = size_t(kh_label_end - kh_label_template);
    const size_t config = size_t(kh_label_config - kh_label_template);
    if (queried < 4096 || queried > 65536 || (queried & (queried-1)) || bytes > size_t(queried) ||
            config + 488 != bytes) return Reject("bridge ABI");
    BranchSite branch_sites[13];
    size_t branch_count = 0;
    const auto add_site = [&](size_t site_offset, const uint8_t* entry) {
        branch_sites[branch_count++] = {loaded.base + site_offset, size_t(entry - kh_label_template)};
    };
    add_site(p.allocation_call, kh_label_template);
    add_site(p.refresh_call, kh_label_refresh);
    add_site(p.cell_call + 4, kh_label_page_post);
    if (p.fade_call) add_site(p.fade_call, kh_label_fade);
    add_site(p.cache_post, kh_label_cache_post);
    add_site(p.factory_post[0], kh_label_factory_one);
    add_site(p.factory_post[1], kh_label_factory_two);
    if (p.title_color_gate) {
        add_site(p.title_color_gate, kh_label_title);
        add_site(p.adaptive_mask_gate, kh_label_adaptive);
        add_site(p.big_clip_gate, kh_label_big);
        if (p.folder_color_gate) {
            add_site(p.folder_color_gate, kh_label_folder_color);
            add_site(p.app_shadow_gate, kh_label_app_shadow);
            add_site(p.folder_shadow_gate, kh_label_folder_shadow);
        }
    }
    auto* bridge = static_cast<uint8_t*>(AllocateNear(branch_sites, branch_count, size_t(queried)));
    if (!bridge) return Reject("near bridge unavailable");
    memcpy(bridge, kh_label_template, bytes);
    const uint64_t data[] = {
        reinterpret_cast<uintptr_t>(&kh_launcher_label_mode), loaded.base + p.text_allocator,
        loaded.base + p.measure, p.marquee_wrapper_build ? 0 : loaded.base + p.marquee_constructor,
        loaded.base + p.allocation_call + 20, loaded.base + p.after_text_init,
        p.text_cid, p.size_cid, p.marquee_tag, p.grid_slot, p.config_rx_field,
        p.rx_value_field, p.width_field, p.source_width_field, p.ltr_slot,
        uint64_t(int64_t(p.source_slot)), uint64_t(int64_t(p.text_slot)), uint64_t(int64_t(p.style_slot)),
        uint64_t(int64_t(p.widget_slot)), uint64_t(int64_t(p.lines_slot)),
        loaded.base + p.refresh_logger, loaded.base + p.font_refresh,
        reinterpret_cast<uintptr_t>(&kh_launcher_label_revision),
        reinterpret_cast<uintptr_t>(&kh_launcher_label_notified),
        p.ticker_tag, loaded.base + p.cell_visibility,
        uint64_t(int64_t(p.cell_root_slot)), uint64_t(p.lines_in_x1),
        p.cell_controller_field, p.cell_screen_field, loaded.base + p.cell_call + 48,
        uint64_t(int64_t(p.prefix_widget_slot)), loaded.base + p.prefix_helper,
        loaded.base + p.fade_wrap, p.fade_start_field, p.fade_end_field,
        loaded.base + p.editing, p.editing_slot,
        loaded.base + p.cache_post, uint64_t(int64_t(p.cache_root)), p.shortcut_cid, p.drag_tag,
        loaded.base + p.factory_post[0], loaded.base + p.factory_post[1], uint64_t(int64_t(p.factory_root)), p.shortcut_tag,
        uint64_t(p.marquee_wrapper_build != 0),
        reinterpret_cast<uintptr_t>(&kh_appearance_options),
        loaded.base+p.title_color_gate+4, loaded.base+p.title_color_gate+0x38,
        loaded.base+p.adaptive_mask_gate+4, loaded.base+p.adaptive_mask_gate+0x20,
        loaded.base+p.adaptive_mask_gate+0x4c,
        loaded.base+p.big_clip_gate+4, loaded.base+p.big_clip_gate+0x58,
        loaded.base+p.folder_color_gate+4, loaded.base+p.folder_color_gate+0x4c,
        loaded.base+p.app_shadow_gate+4, loaded.base+p.app_shadow_gate+0x118,
        loaded.base+p.folder_shadow_gate+4, loaded.base+p.folder_shadow_gate+0xb0,
    };
    static_assert(sizeof(data) == 488);
    memcpy(bridge + config, data, sizeof(data));
    memcpy(bridge + (kh_label_page_replay - kh_label_template), p.cell_replay, sizeof(p.cell_replay));
    __builtin___clear_cache(reinterpret_cast<char*>(bridge), reinterpret_cast<char*>(bridge) + bytes);
    if (mprotect(bridge, size_t(queried), PROT_READ | PROT_EXEC)) {
        munmap(bridge, size_t(queried)); return Reject("bridge RX publication");
    }
    LauncherLabelProfile again{};
    if (!ResolveLauncherLabels(image, &again, &why) || !SameProfile(p, again)) {
        munmap(bridge, size_t(queried)); return Reject("image changed before publication");
    }
    // From here all bridge memory is process-lifetime, including rollback errors.
    // Mode stays zero unless every site and the authenticated transport succeed.
    uint32_t detour[4];
    Detour(reinterpret_cast<uintptr_t>(bridge + (kh_label_post - kh_label_template)), detour);
    if (PatchArm64Label16(reinterpret_cast<void*>(loaded.base + p.allocation_call + 4),
            p.post_expected, detour, false, true) != kHookSuccess) return Reject("Text return transaction");
    Detour(reinterpret_cast<uintptr_t>(bridge + (kh_label_lines - kh_label_template)), detour);
    if (PatchArm64Label16(reinterpret_cast<void*>(loaded.base + p.lines_tail),
            p.lines_expected, detour, true, true) != kHookSuccess) return Reject("line return transaction");
    const int64_t delta = int64_t(reinterpret_cast<uintptr_t>(bridge)) - int64_t(loaded.base + p.allocation_call);
    const uint32_t call = 0x94000000u | (uint32_t(delta / 4) & 0x3ffffffu);
    uint32_t original; memcpy(&original, image.base + p.allocation_call, 4);
    if (PatchArm64Instruction(reinterpret_cast<void*>(loaded.base + p.allocation_call), original, call) != kHookSuccess)
        return Reject("allocation call transaction");
    const uintptr_t refresh_bridge = reinterpret_cast<uintptr_t>(bridge + (kh_label_refresh - kh_label_template));
    const int64_t refresh_delta = int64_t(refresh_bridge) - int64_t(loaded.base + p.refresh_call);
    if (refresh_delta < -0x8000000 || refresh_delta >= 0x8000000) return Reject("refresh branch range");
    const uint32_t refresh_call = 0x94000000u | (uint32_t(refresh_delta / 4) & 0x3ffffffu);
    memcpy(&original, image.base + p.refresh_call, 4);
    if (PatchArm64Instruction(reinterpret_cast<void*>(loaded.base + p.refresh_call), original, refresh_call) != kHookSuccess)
        return Reject("refresh call transaction");
    const uintptr_t page_bridge = reinterpret_cast<uintptr_t>(bridge + (kh_label_page_post - kh_label_template));
    const int64_t page_delta = int64_t(page_bridge) - int64_t(loaded.base + p.cell_call + 4);
    if (page_delta < -0x8000000 || page_delta >= 0x8000000) return Reject("page branch range");
    const uint32_t page_jump = 0x14000000u | (uint32_t(page_delta / 4) & 0x3ffffffu);
    if (PatchArm64Instruction(reinterpret_cast<void*>(loaded.base + p.cell_call + 4),
            p.cell_post_expected, page_jump) != kHookSuccess) return Reject("page return transaction");
    if (p.fade_call) {
        const uintptr_t fade_bridge = reinterpret_cast<uintptr_t>(bridge + (kh_label_fade - kh_label_template));
        const int64_t fade_delta = int64_t(fade_bridge) - int64_t(loaded.base + p.fade_call);
        if (fade_delta < -0x8000000 || fade_delta >= 0x8000000) return Reject("fade branch range");
        const uint32_t fade_call = 0x94000000u | (uint32_t(fade_delta / 4) & 0x3ffffffu);
        memcpy(&original, image.base + p.fade_call, 4);
        if (PatchArm64Instruction(reinterpret_cast<void*>(loaded.base + p.fade_call), original, fade_call) != kHookSuccess)
            return Reject("fade call transaction");
    }
    const uintptr_t cache_bridge = reinterpret_cast<uintptr_t>(bridge + (kh_label_cache_post - kh_label_template));
    const int64_t cache_delta = int64_t(cache_bridge) - int64_t(loaded.base + p.cache_post);
    if (cache_delta < -0x8000000 || cache_delta >= 0x8000000) return Reject("cache branch range");
    const uint32_t cache_jump = 0x14000000u | (uint32_t(cache_delta / 4) & 0x3ffffffu);
    if (PatchArm64Instruction(reinterpret_cast<void*>(loaded.base + p.cache_post),
            p.cache_expected[0], cache_jump) != kHookSuccess) return Reject("cache return transaction");
    const uintptr_t factory_bridges[] = {
        reinterpret_cast<uintptr_t>(bridge + (kh_label_factory_one - kh_label_template)),
        reinterpret_cast<uintptr_t>(bridge + (kh_label_factory_two - kh_label_template)),
    };
    for (size_t i = 0; i < 2; ++i) {
        const int64_t d = int64_t(factory_bridges[i]) - int64_t(loaded.base + p.factory_post[i]);
        if (d < -0x8000000 || d >= 0x8000000) return Reject("factory branch range");
        const uint32_t jump = 0x14000000u | (uint32_t(d/4) & 0x3ffffffu);
        if (PatchArm64Instruction(reinterpret_cast<void*>(loaded.base + p.factory_post[i]),
                p.factory_expected[i], jump) != kHookSuccess) return Reject("factory return transaction");
    }
    if (p.title_color_gate) {
        const size_t gates[] = {p.title_color_gate, p.adaptive_mask_gate, p.big_clip_gate,
                                p.folder_color_gate, p.app_shadow_gate, p.folder_shadow_gate};
        const uint8_t* targets[] = {kh_label_title, kh_label_adaptive, kh_label_big,
                                    kh_label_folder_color, kh_label_app_shadow, kh_label_folder_shadow};
        unsigned patched = 0;
        const unsigned count = p.folder_color_gate ? 6u : 3u;
        for (unsigned i=0; i<count; ++i) {
            const auto delta = int64_t(reinterpret_cast<uintptr_t>(bridge + (targets[i]-kh_label_template))) -
                               int64_t(loaded.base + gates[i]);
            if (delta < -0x8000000 || delta >= 0x8000000) break;
            memcpy(&original, image.base + gates[i], 4);
            const auto jump = 0x14000000u | (uint32_t(delta / 4) & 0x3ffffffu);
            if (PatchArm64Instruction(reinterpret_cast<void*>(loaded.base + gates[i]), original, jump) != kHookSuccess) {
                break;
            }
            ++patched;
        }
        // Partial installs continue along their original branch until all three are proven.
        if (patched >= 3) __atomic_store_n(&kh_appearance_installed, patched == 6 ? 2u : 1u, __ATOMIC_RELEASE);
    }
    __atomic_store_n(&kh_launcher_labels_installed, 1u, __ATOMIC_RELEASE);
    __atomic_store_n(&installed, 2u, __ATOMIC_RELEASE);
    __android_log_print(ANDROID_LOG_INFO, "KeiHomeLabels",
            "Dynamic labels ready: builder=0x%zx lines=0x%zx refresh=0x%zx page=0x%zx textCID=%u marqueeCID=%u; scroll=%s",
            p.builder, p.lines, p.refresh_call, p.cell_call, p.text_cid, p.marquee_tag >> 12,
            p.marquee_wrapper_build ? "resident-wrapper" : "direct-constructor");
    return true;
}

bool InstallLauncherLabelsAtLibraryLoad(void* handle) {
    VerifiedDartImage verified{};
    if (!BuildVerifiedDartImage(handle, &verified, /*compute_sha256=*/false)) {
        return Reject("missing live image");
    }
    return InstallLauncherLabelsForVerifiedImage(verified);
}
