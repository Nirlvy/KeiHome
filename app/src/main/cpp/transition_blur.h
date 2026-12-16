// SPDX-License-Identifier: Apache-2.0
#pragma once
#include "arm64_dart_entry_index.h"

struct TransitionBlurSites {
    size_t folder = 0;
    size_t drawer = 0;
    size_t drawerIdle = 0;
};
TransitionBlurSites ResolveTransitionBlur(const Arm64DartEntryIndex& image);
void InstallTransitionBlur(const IconHighlightImage& image, TransitionBlurSites sites);
