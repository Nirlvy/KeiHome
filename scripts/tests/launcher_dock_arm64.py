# SPDX-License-Identifier: Apache-2.0
"""Home 1029 theme signals, Dock image lifetime, and nine-patch geometry."""
from itertools import permutations

from launcher_lifecycle_arm64 import END, NULL, POOL, STACK, STATE, TABLE

YES, NO = NULL + 32, NULL + 48


def check_signals(run, entry, roles, cases):
    # ThemeChangeSignals takes a nullable boxed uiMode at startup and an unboxed
    # uiMode only when the corresponding configuration flag is set thereafter.
    _, calls = roles["ThemeChangeSignals.readInitialNightMode"]
    read, = calls["ThemeChangeSignals._readCurrentUiMode"]
    _, calls = roles["ThemeResourcesSystem._seedInitialNightMode"]
    seed, = calls["ThemeChangeSignals.readInitialNightMode"]
    _, calls = roles["ThemeChangeSignals.handleConfigEvent"]
    poke, = calls["ThemeResourcesSystem.poke"]
    night, = calls["ThemeResourcesSystem.applyNightMode"]
    for mode in (None, 0, 0x11, 0x21, 0x23, 0x31):
        expected = NULL if mode is None else YES if mode & 0x30 == 0x20 else NO
        for value in ([NULL] if mode is None else [mode * 2, STATE]):
            _, flag = run(read + 4, {END}, {STACK + 8: END, STATE + 7: mode or 0}, {0: value})
            assert flag == expected
            run(seed + 4, {END}, {STACK + 8: END, TABLE + 0x61c8: YES}, {0: flag},
                {TABLE + 0x61c8: YES if flag == NULL else flag})
        fields = {STACK - 8: STATE, STACK - 16: STATE + 128, STACK + 8: END, STATE + 7: NO,
                  STATE + 11: NO, STATE + 19: NO, STATE + 23: mode or 0}
        pc, _ = run(poke + 4, {night, END}, fields, {})
        assert pc == END
        if mode is not None:
            run(poke + 4, {night}, {**fields, STATE + 7: YES}, {}, expected_x={1: STATE + 128, 2: expected})
        cases.append(f"dock uiMode={mode} initial and event")

    apply, calls = roles["ThemeResourcesSystem.applyNightMode"]
    setter, = calls["ThemeResourcesSystem.setNightModeEnable"]
    set_mode, calls = roles["ThemeResourcesSystem.setNightModeEnable"]
    propagate, = calls["ThemeResources.setNightModeEnable"]
    clear, = calls["_LinkedHashMapMixin.clear"]
    for old in (NO, YES):
        for new in (NO, YES):
            pc, _ = run(apply, {setter, END}, {TABLE + 0x61c8: old}, {2: new})
            assert pc == (END if old == new else setter)
            for resource in (NULL, STATE):
                fields = {TABLE + 0x61c8: old, TABLE + 0x6198: resource, TABLE + 0x61a0: STATE + 256}
                pc, _ = run(set_mode, {END, propagate, clear}, fields, {2: new}, {TABLE + 0x61c8: new})
                assert pc == (END if old == new else clear if resource == NULL else propagate)
            cases.append(f"dock mode old={old == YES} new={new == YES}")

    lookup, calls = roles["ThemeResourcesSystem.getResBitmap"]
    enabled, = calls["ThemeResourcesSystem.isThemeEnabled"]
    init, = calls["ThemeResourcesSystem._ensureIconInited"]
    home, = calls["ThemeResources.isHomePackage"]
    local, other = calls["ThemeResources.getIconBitmap"]
    for flag in (NO, YES):
        pc, _ = run(enabled + 4, {init, lookup + 0xa0}, {STACK - 0xa8: NULL}, {0: flag})
        assert pc == (init if flag == YES else lookup + 0xa0)
        cases.append(f"dock theme enabled={flag == YES}")
    for is_home in (NO, YES):
        selected, slot, other_slot = ((local, 0x6198, 0x6188) if is_home == YES else (other, 0x6188, 0x6198))
        # The missing-resource path joins just after the call's result is moved into x2.
        # Populate the opposite slot to ensure Home never picks the wrong theme package.
        for resource in (NULL, STATE):
            pc, _ = run(home + 4, {local, other, local + 8, other + 8},
                        {TABLE + slot: resource, TABLE + other_slot: STATE + 128}, {0: is_home},
                        expected_x={1: STATE} if resource == STATE else {2: NULL})
            assert pc == (selected if resource == STATE else selected + 8)
            cases.append(f"dock home={is_home == YES} resource={resource != NULL}")

    _, calls = roles["ThemeResources._getIconBitmapLocal"]
    density, = calls["DensityUtils.getDensityFallbackOrder"]
    smallest, = calls["DensityUtils.getSmallestScreenWidthDp"]
    for mode in (NO, YES):
        # Set the mode on both the resource and its fallback, then check the prefix
        # chosen before lookup. Pool values are distinct sentinels, not Dart strings.
        fallback = STATE + 256
        fields = {STATE + 11: fallback, fallback - 1: 0x611 << 12, fallback + 11: NULL}
        run(entry("ThemeResources.setNightModeEnable"), {END}, fields, {1: STATE, 2: mode},
            {STATE + 19: mode, fallback + 19: mode})
        run(density + 4, {smallest}, {STACK - 16: STATE, STATE + 19: mode, POOL + 0x10c78: YES,
                                      POOL + 0xf8: NO}, {}, {STACK - 32: mode})
        cases.append(f"dock lookup night={mode == YES}")
    for width in (360, 719, 720, 1024):
        pc, _ = run(smallest + 4, {smallest + 12, smallest + 0x114}, {}, {0: width})
        assert pc == smallest + (12 if width >= 720 else 0x114)
        cases.append(f"dock resource smallestWidth={width}")


def check_replacements(run, roles, cases):
    """Replay asynchronous returns with an independent image handle per request."""
    update, calls = roles["HotseatThemeBackground.update"]
    load, = calls["_loadBytes"]
    release, = calls["Image.dispose"]
    publish, = calls["RxObjectMixin.value="]
    defer, = calls["HotseatThemeBackground._disposeAfterFrame"]
    brightness, calls = roles["HotseatThemeBackground.didChangePlatformBrightness"]
    refresh, = calls["HotseatThemeBackground.update"]
    owner = STATE + 128
    result = STATE + 256
    previous = STATE + 384
    for generation in (1, 2, 3):
        run(brightness, {refresh}, {}, {1: STATE}, expected_x={1: STATE})
        run(update + 0x34, {load},
            {STACK - 0x70: STATE, STACK - 0x78: result, STATE + 11: generation - 1}, {},
            {STATE + 11: generation, STACK - 0x80: generation, result + 19: generation * 2, result + 23: NULL})

    # Day -> night -> day. Identical brightness at the endpoints must not make
    # the first result current. Dispose increments the same counter once more.
    for order in permutations((1, 2, 3)):
        for disposed in (False, True):
            generation = 4 if disposed else 3
            current = NULL if disposed else previous
            for request in order:
                image = STATE + 512 + request * 128
                handle = image + 64
                fields = {STACK - 0x70: STATE, STACK - 0x78: result, STACK - 0x80: request,
                          STACK - 0x88: owner, STATE + 11: generation, result + 23: image, image + 7: handle}
                pc, _ = run(update + 0x158, {update + 0x16c, update + 0x1d4}, fields, {})
                if request != generation:
                    assert pc == update + 0x16c
                    run(update + 0x1ac, {release}, fields, {}, expected_x={1: handle})
                    continue
                assert pc == update + 0x1d4
                run(update + 0x22c, {publish}, fields, {0: current}, {STACK - 0x70: current},
                    expected_x={1: owner, 2: image})
                run(publish + 4, {defer}, {STACK - 0x70: current}, {}, expected_x={1: current})
                current = image
            assert current == (NULL if disposed else STATE + 512 + 3 * 128)
            cases.append(f"dock day/night/day completions={order} disposed={disposed}")


def check_dock(run, entry, report, cases, dock_patches, double_bits):
    check_signals(run, entry, report["roles"], cases)
    check_replacements(run, report["roles"], cases)
    _, calls = report["roles"]["HotseatThemeBackground.dispose"]
    remove, = calls["WidgetsBinding.removeObserver"]
    read, = calls["RxObjectMixin.value"]
    clear, = calls["RxObjectMixin.value="]
    release, = calls["Image.dispose"]
    for previous in (NULL, STATE + 256):
        fields = {STACK - 8: STATE, STACK + 8: END, STATE + 11: 7, STACK - 16: STATE + 512}
        run(remove + 4, {read}, fields, {}, {STATE + 11: 8})
        run(read + 4, {clear}, fields, {0: previous}, expected_x={1: STATE + 512, 2: NULL})
        pc, _ = run(clear + 4, {END, release}, {**fields, STACK - 8: previous}, {})
        assert pc == (END if previous == NULL else release)
        cases.append(f"dock dispose image={previous != NULL} invalidates generation")

    # Stale decodes dispose their own image. They must not replace the current
    # value or schedule disposal of an image already in use by a newer request.
    update, edges = report["roles"]["HotseatThemeBackground.update"]
    dispose, = edges["Image.dispose"]
    publish, = edges["RxObjectMixin.value="]
    defer, = edges["HotseatThemeBackground._disposeAfterFrame"]
    assert publish + 8 == defer
    for generation in (6, 7):
        pc, _ = run(update + 0x158, {update + 0x16c, update + 0x1d4},
                    {STACK - 0x70: STATE, STACK - 0x80: generation, STATE + 0xb: 7}, {})
        assert pc == update + (0x1d4 if generation == 7 else 0x16c)
        cases.append(f"dock decode current={generation == 7}")
    for has_image in (False, True):
        value = STATE + 256 if has_image else NULL
        pc, _ = run(update + 0x1ac, {dispose, update + 0x1cc},
                    {STACK - 0x78: STATE, STATE + 0x17: value}, {})
        assert pc == (dispose if has_image else update + 0x1cc)
        cases.append(f"superseded dock image disposable={has_image}")
        for old in (NULL, STATE + 512):
            pc, _ = run(update + 0x22c, {publish, update + 0x24c},
                        {STACK - 0x78: STATE, STATE + 0x17: value}, {0: old})
            assert pc == (publish if has_image or old != NULL else update + 0x24c)
            cases.append(f"dock replace old={old != NULL} new={has_image}")
    after, edges = report["roles"]["HotseatThemeBackground._disposeAfterFrame"]
    end_frame, = edges["SchedulerBinding.endOfFrame"]
    for previous in (NULL, STATE):
        pc, _ = run(after + 0x28, {END, end_frame}, {STACK + 8: END, TABLE + 0x11d0: STATE},
                    {0: previous})
        assert pc == (END if previous == NULL else end_frame)
        cases.append(f"defer previous dock image={previous != NULL}")

    loader, edges = report["roles"]["_loadBytes"]
    lookup, = edges["ThemeResourcesSystem.getResBitmap"]
    assert lookup == loader + 0x164
    for value, length in ((NULL, 0), (STATE, 0), (STATE, 171)):
        pc, _ = run(lookup + 16, {loader + 0x184, loader + 0x188}, {STATE + 0x13: length * 2}, {0: value})
        assert pc == loader + (0x184 if length else 0x188)
        cases.append(f"dock bitmap present={value != NULL} bytes={length}")
    parse, edges = report["roles"]["HotseatThemeBackgroundData.parse"]
    chunk, = edges["decodeNinePatchChunk"]
    slice_image, = edges["HotseatThemeBackgroundData._sliceFromChunk"]
    for data in (NULL, STATE):
        pc, _ = run(chunk + 4, {slice_image, parse + 0x98}, {STACK - 0xa8: STATE}, {0: data})
        assert pc == (parse + 0x98 if data == NULL else slice_image)
        cases.append(f"dock nine-patch present={data != NULL}")
    for width, height in ((1, 8), (8, 1), (2, 2), (200, 48)):
        pc, _ = run(parse + 0xa0, {parse + 0xb8, parse + 0x148},
                    {STATE + 0xf: width, STATE + 0x17: height}, {1: STATE})
        assert pc == parse + (0x148 if min(width, height) > 1 else 0xb8)
        cases.append(f"dock source dimensions={width}x{height}")
    # Real 1029 treats a chunk as degenerate only when both split lists and all
    # four padding fields are empty. Padding alone does not supply stretch marks.
    degenerate = entry("NinePatchChunk.isDegenerate")
    x_list, y_list = STATE + 256, STATE + 512
    splits = {STATE + 7: x_list, STATE + 11: y_list}
    for nonzero in (None, x_list + 11, y_list + 11, *(STATE + d for d in (15, 23, 31, 39))):
        fields = dict(splits)
        if nonzero is not None:
            fields[nonzero] = 4
        _, flag = run(degenerate, {END}, fields, {1: STATE})
        assert flag == NULL + (32 if nonzero is None else 48)
        cases.append(f"dock degenerate chunk nonzero={nonzero}")
    slicing, edges = report["roles"]["HotseatThemeBackgroundData._sliceFromChunk"]
    pred, = edges["NinePatchChunk.isDegenerate"]
    assert pred == slicing + 0x2c and len(edges["List.last"]) == 2
    for x, y in ((0, 0), (0, 2), (2, 0), (2, 2)):
        fields = {**splits, x_list + 11: x * 2, y_list + 11: y * 2,
                  STACK - 32: STATE + 768, STATE + 768 + 15: STATE}
        pc, _ = run(pred + 4, {slicing + 0x6c, slicing + 0xc0, slicing + 0xc8}, fields, {0: NULL + 48})
        assert pc == slicing + (0xc8 if x else 0xc0 if y else 0x6c)
        cases.append(f"dock stretch marks x={x} y={y}")
    # Resume at the Rect allocation return. Equal or reversed edges yield no centerSlice.
    for left, top, right, bottom in ((7, 9, 160, 36), (0, 0, 200, 48), (5, 2, 5, 29),
                                    (3, 3, 27, 3), (20, 8, 5, 11), (5, 5, 10, 0)):
        fields = {STACK + 8: END, STACK - 40: double_bits(left), STACK - 48: double_bits(right),
                  STACK - 56: double_bits(top), STACK - 64: double_bits(bottom)}
        _, rect = run(slicing + 0x230, {END}, fields, {0: STATE})
        assert rect == (STATE if left < right and top < bottom else NULL)
        cases.append(f"dock centerSlice edges={left},{top},{right},{bottom}")
    aligned, edges = report["roles"]["HotseatThemeBackgroundWidget._buildAligned"]
    finite, = edges["OffsetBase.isFinite"]
    direct, small, adjusted = edges["HotseatThemeBackgroundWidget._buildImage"]
    allocate_size = aligned + 0xa8
    assert finite == aligned + 0x28 and adjusted == aligned + 0xf4
    for valid, width, height, expected in ((False, 128, 60, direct), (True, 0, 65, direct),
                                           (True, 32, 0, direct), (True, 120, 1, small),
                                           (True, 120, 65, allocate_size)):
        fields = {STACK - 16: STATE, STATE + 7: double_bits(width), STATE + 15: double_bits(height)}
        pc, _ = run(finite + 4, {direct, small, allocate_size}, fields, {0: NULL + (32 if valid else 48)},
                    expected_fp={2: height - 1} if expected == allocate_size else None)
        assert pc == expected
        cases.append(f"dock alignment finite={valid} size={width}x{height}")
    # _buildImage clamps its scale so each non-stretch margin plus a single
    # stretch pixel fits. Exercise horizontal and vertical constraints separately.
    build, edges = report["roles"]["HotseatThemeBackgroundWidget._buildImage"]
    density_call, = edges["DeviceConfig.systemDensity"]
    assert density_call == build + 0x13c

    def verify_scale(dims, rect, density, width, height):
        source = STATE + 256
        fields = {STACK - 8: STATE if rect else NULL, STACK - 16: source,
                  STACK - 40: double_bits(1), STACK - 48: double_bits(height), STACK - 56: double_bits(width),
                  source + 15: dims[0], source + 23: dims[1]}
        scale = 3 / density if density > 0 else 1
        if rect:
            fields.update({STATE + 7 + 8 * i: double_bits(edge) for i, edge in enumerate(rect)})
            scale = max(scale, (dims[0] - (rect[2] - rect[0]) + 1) / width,
                        (dims[1] - (rect[3] - rect[1]) + 1) / height)
        run(density_call + 4, {build + 0x1e0}, fields, {}, fp={0: density}, expected_fp={0: scale})
        cases.append(f"dock {dims} density={density} target={width}x{height} slice={rect} scale={scale}")
        return scale

    for density, width, height, slice_present in ((3, 400, 100, True), (4, 400, 100, True),
                                                  (3, 30, 100, True), (3, 400, 8, True),
                                                  (0, 400, 100, True), (4, 30, 8, False)):
        verify_scale((200, 48), (7, 9, 160, 36) if slice_present else None, density, width, height)

    decoder = entry("decodeNinePatchChunk")
    for raw, metadata in dock_patches:
        dimensions, padding, xs, ys = (metadata[key] for key in ("size", "padding", "x", "y"))
        # Enter after Dart supplies its ByteData view. Stop before the
        # growable-list allocations, then execute each actual split read.
        view, backing, data = STATE + 256, STATE + 512, STATE + 768
        memory = {view + 0x13: len(raw) * 2, view + 0x17: backing, view + 0x1b: 0,
                  backing + 7: data, data: raw}
        fields = {STACK - 0xa8: len(xs), STACK - 0xa0: len(ys)}
        fields.update({STACK - offset: val & 0xffffffff
                       for offset, val in zip((0x98, 0x90, 0x80, 0x78), padding)})
        run(decoder + 0x438, {decoder + 0x624}, memory, {0: view}, fields)
        pos = 32
        for start, end, axis in ((0x66c, 0x6d8, xs), (0x7e4, 0x850, ys)):
            for expected in axis:
                _, coord = run(decoder + start, {decoder + end}, {**memory, STACK - 0xb8: len(raw)},
                               {4: backing, 5: 0, 10: pos})
                assert coord == expected
                pos += 4
        width, height = dimensions
        rect = [xs[0] if xs else 0, ys[0] if ys else 0, xs[-1] if xs else width, ys[-1] if ys else height]
        fields = {STACK + 8: END}
        fields.update({STACK - off: double_bits(v) for off, v in zip((40, 56, 48, 64), rect)})
        _, result = run(slicing + 0x230, {END}, fields, {0: STATE})
        assert result == STATE
        scales = [dict(target=[w, h], density=d, scale=verify_scale(dimensions, rect, d, w, h))
                  for w, h, d in ((360, 96, 3), (320, 128, 3), (720, 76, 2))]
        report.setdefault("dock_fixtures", []).append(dict(metadata, center_slice=rect, scales=scales))
        cases.append(f"dock npTc {metadata['name']} centerSlice={rect}")
