# SPDX-License-Identifier: Apache-2.0
"""Read AndroidX fixture headers and replay their clock listeners at Home 1029 AOT boundaries."""
import hashlib
import json
import struct

if __package__:
    from .launcher_lifecycle_arm64 import END, NULL, POOL, STACK, STATE, TABLE
else:
    from launcher_lifecycle_arm64 import END, NULL, POOL, STACK, STATE, TABLE

YES, NO = NULL + 32, NULL + 48
IDLE = (1 << 64) - 1
TIMES = [0, 33, 999, 59999, 60001]
# Fixed file identities also prevent a probe report from supplying arbitrary paths.
SAMPLES = {
    'clock.rc': '9bf7783fd73bd5c4d5a450f1a7286798ae131e67ccd0371ddd5bf3cef5490f3f',
    'experimental_sweep_clock1.rc': '01f8d94c507a0730a2c1640b11edacb9f3e08e994f6aa286172c075cdead9185',
    'step_progress_arc.rc': '7a1d7f7e3152703bd9c4369cf1f7d9e6d1fb2be193105ca2458125b325b681ea',
    'battery_radial_gauge.rc': 'b15fa7529fafb31cd498097c8bceabf5307cab1ca3fd784faed292601f1d0a4d',
    'impulse_demo_confetti_demo.rc': '1a8bf7953e0b3b6dd9da83138afa3f890c5ce604042c4ef6bd332db4679f2274',
}


def samples(path):
    if not path:
        return
    rows = json.loads(path.read_text(encoding='utf-8'))
    if len(rows) != len(SAMPLES) or {row['name'] for row in rows} != SAMPLES.keys():
        raise ValueError('expected one result per AndroidX demo')
    for row in rows:
        name = row['name']
        with (path.parent / name).open('rb') as stream:
            data = stream.read(65537)
        if not hashlib.sha256(data).hexdigest() == row['sha256'] == SAMPLES[name]:
            raise ValueError(f'{name}: unexpected sample digest')
        if row['times_ms'] != TIMES or len(row['deadlines_ms']) != len(TIMES):
            raise ValueError(f'{name}: incomplete clock probes')
        if not isinstance(row.get('listeners'), list) or any(type(v) is not int for v in row['listeners']):
            raise ValueError(f'{name}: invalid listeners')
        if len(row.get('reference', [])) != 4 or row['reference'][-1] != row.get('resumed'):
            raise ValueError(f'{name}: stale first frame')
        yield row, data


def check_wire(run, entry, roles, cases, fixtures):
    parse, calls = roles['RemoteComposeParser.parse']
    decompress, = calls['RemoteComposeParser._maybeDecompress']
    for size in (0, 4, 5):
        pc, result = run(parse, {END, decompress}, {STATE + 19: size * 2}, {1: STATE})
        assert (pc == END and result == NULL) if size < 5 else pc == decompress
        cases.append(f'parser size={size}')

    header, calls = roles['RemoteComposeHeader.read']
    reader, edges = roles['_Reader.parseDocument']
    byte = edges['WireReader.readByte'][0]
    read_header, = edges['RemoteComposeHeader.read']
    version = calls['WireReader.readInt'][2] + 4
    assert version == header + 0x30 and byte == reader + 0x60
    gate, edges = roles['isRemoteComposeDocRenderable']
    can_display, = edges['RemoteComposeDocument.canBeDisplayed']
    is_empty, = edges['RemoteComposeDocument.isEmpty']
    _, result = run(gate, {END}, {}, {1: NULL})
    assert result == NO
    cases.append('missing document')
    for mode, target in ((NO, is_empty), (YES, can_display)):
        pc, _ = run(gate, {is_empty, can_display}, {STATE + 0xaf: mode}, {1: STATE})
        assert pc == target
        cases.append(f'document version gate={mode == YES}')
    decision, edges = roles['resolveRemoteComposeRenderDecision']
    shift, = edges['RemoteComposeParser.isPrefixRomBlobShift']
    for accepted in (YES, NO):
        pc, result = run(decision, {END, shift}, {POOL + 0x1d3a8: STATE}, {2: accepted})
        assert (pc == END and result == STATE) if accepted == YES else pc == shift
        cases.append(f'render decision accepted={accepted == YES}')

    def version_gate(major, minor, patch):
        _, level = run(version, {header + 0x128}, {STACK - 16: major, STACK - 24: minor}, {0: patch})
        doc = STATE + 256
        fields = {STATE + 0x27: doc, doc + 0x47: major & 0xffff, doc + 0x4f: minor}
        _, valid = run(entry('RemoteComposeDocument.canBeDisplayed'), {END}, fields, {1: STATE})
        return level, valid == YES

    for major, minor, level, valid in ((1, 4, 10, True), (1, 5, IDLE, False), (2, 0, IDLE, False)):
        assert version_gate(major, minor, 0) == (level, valid)
        cases.append(f'version {major}.{minor} display={valid}')

    # Use the raw byte view for the prefix check and a ByteData slice for WireReader.
    # Stop and resume at the managed calls, preserving the byte offset explicitly.
    view, buffer, base = STATE + 128, STATE + 256, STATE + 512
    prefix, edges = roles['RemoteComposeParser.isPrefixRomBlobShift']
    first, second = edges['RemoteComposeParser._be32']

    def shifted(data):
        fields = {buffer + 19: 2 * len(data), buffer + 7: base, base: data}
        pc, result = run(prefix, {END, first}, fields, {1: buffer})
        for call, offset in ((first, 1), (second, 5)):
            if pc == END:
                break
            assert pc == call
            _, word = run(entry('RemoteComposeParser._be32'), {END}, fields, {1: buffer, 2: offset})
            assert word == int.from_bytes(data[offset:offset + 4], 'big')
            pc, result = run(call + 4, {END, second}, {**fields, STACK - 16: buffer, STACK - 8: len(data),
                                                      STACK + 8: END}, {0: word})
        assert pc == END
        return result == YES

    for raw, expected in ((bytes(8), False), (bytes(8) + b'\1', True), (bytes(9), False)):
        assert shifted(raw) == expected
        cases.append(f'prefix={raw.hex()} shifted={expected}')

    for row, data in fixtures:
        assert not shifted(data)
        fields = {STATE + 7: view, view + 19: len(data) * 2, view + 23: buffer,
                  view + 27: 0, buffer + 7: base, base: data}
        _, tag = run(entry('WireReader.readByte'), {END}, fields, {1: STATE}, {STATE + 11: 1})
        pc, _ = run(byte + 4, {read_header, reader + 0xd20}, {STACK - 32: STATE}, {0: tag})
        assert tag == 0 and pc == read_header
        values = []
        for offset in (1, 5, 9):
            _, word = run(entry('WireReader.readInt'), {END}, {**fields, STATE + 11: offset},
                          {1: STATE}, {STATE + 11: offset + 4})
            values.append(word)
        assert tuple(values) == struct.unpack_from('>III', data, 1)
        level, valid = version_gate(*values)
        assert valid and level == 6 + values[1]
        row.update(wire_version=values, header_level=level)
        cases.append(f"{row['name']} wire={values} level={level}")


def check_remote(run, entry, report, cases, remote_samples):
    fixtures = list(samples(remote_samples))
    check_wire(run, entry, report['roles'], cases, fixtures)
    if fixtures:
        report['remote_fixtures'] = [row for row, _ in fixtures]
    _, edges = report['roles']['RemoteComposeState.getOpsToUpdate']
    continuous, second, minute = edges['RemoteComposeState.hasListener']

    def deadline(ids, now, earlier=0x7fffffff):
        # No pending operation in the AndroidX probe. Replay each hasListener result
        # and let the AOT code decide whether the next predicate is reached.
        fields = {STACK + 8: END, STACK - 8: STATE, STACK - 16: now, STACK - 24: earlier,
                  STATE + 0x12b: STATE + 256, STATE + 263: struct.pack('<d', float('nan'))}
        for key, call, stop in ((1, continuous, second), (2, second, minute), (3, minute, END)):
            pc, result = run(call + 4, {END, stop}, fields, {0: YES if key in ids else NO})
            if pc == END:
                return -1 if result == IDLE else result
        raise AssertionError('missing deadline')

    for ids, expected in (([], -1), ([1, 2], 1)):
        assert deadline(ids, 0) == expected
        cases.append(f'clock listeners={ids} interval={expected}')
    for key, period in ((2, 1000), (3, 60000)):
        for now in (0, period - 1, period, period + 25, 1_733_012_345_678):
            for earlier in (7, 0x7fffffff):
                interval = deadline([key], now, earlier)
                assert interval == min(earlier, period + 2 - now % period)
                cases.append(f'clock period={period} now={now} pending={earlier} interval={interval}')
    for row, _ in fixtures:
        observed = [deadline(row['listeners'], now) for now in TIMES]
        assert observed == row['deadlines_ms'], row['name']
        row['home_deadlines_ms'] = observed
        cases.append(f"{row['name']} deadlines={observed}")
    check_timers(run, report['roles'], cases)
    check_ticker_mode(run, entry, report['roles'], cases)


def check_timers(run, roles, cases):
    # _onTick may promote an idle/slow data source when a visible effect is active.
    tick, edges = roles["_RemoteComposeViewState._onTick"]
    ripple, = edges["_RemoteComposeViewState._anyRippleActive"]
    marquee, = edges["_RemoteComposeViewState._anyMarqueeActive"]
    clamping, = edges["RemoteComposeFrameDriver.clampNextFrame"]
    stop_idle, stop_delayed = edges["Ticker.stop"]
    cancel_idle, cancel_delayed = edges["_Timer.cancel"]
    assert clamping == tick + 0xe40 and ripple < marquee < clamping < stop_idle < cancel_idle < stop_delayed < cancel_delayed
    for active in ("none", "ripple", "marquee", "edge", "particles"):
        for request in (IDLE, 17, 1000):
            fields = {STACK - 0xd8: STATE, STATE + 0x43: STATE + 256, STACK - 0xf8: request,
                      STACK - 0xe8: YES if active == "edge" else NO, STACK - 0x128: YES if active == "particles" else NO}
            start = ripple if active == "ripple" else marquee
            run(start + 4, {clamping}, fields, {0: YES if active in ("ripple", "marquee") else NO},
                expected_x={2: request if active == "none" else 1})
            cases.append(f"effect={active} source interval={request}")
    # On an idle sentinel stop and release the timer. For a delayed update,
    # replace any pending timer and convert milliseconds to Duration microseconds.
    duration_alloc = tick + 0xef4
    for delay in (IDLE, 1, 17, 1000, 60002):
        for ticking in (False, True):
            for waiting in (False, True):
                fields = {STACK + 8: END, STACK - 0xd8: STATE, STATE + 0x1f: STATE + 256 if ticking else NULL,
                          STATE + 0x27: STATE + 512 if waiting else NULL}
                stops = {stop_idle, stop_delayed, cancel_idle, cancel_delayed, duration_alloc, END}
                pc, _ = run(clamping + 4, stops, fields, {0: delay})
                if delay != 1 and ticking:
                    assert pc == (stop_idle if delay == IDLE else stop_delayed)
                    fields[STACK - 0xf8] = delay
                    pc, _ = run(pc + 4, stops, fields, {})
                if delay != 1 and waiting:
                    assert pc == (cancel_idle if delay == IDLE else cancel_delayed)
                    fields[STACK - 0xf8] = delay
                    pc, _ = run(pc + 4, stops, fields, {}, {STATE + 0x27: NULL} if delay == IDLE else None)
                if delay in (IDLE, 1):
                    assert pc == END
                else:
                    assert pc == duration_alloc
                    run(cancel_delayed + 4, {duration_alloc}, {**fields, STACK - 0xf8: delay}, {},
                        expected_x={2: delay * 1000})
                cases.append(f"onTick interval={delay} ticker={ticking} pending={waiting}")


def check_ticker_mode(run, entry, roles, cases):
    # Enter after the inherited notifier's value getter in the exact mixin
    # specialization reached from _RemoteComposeViewState._ensureTicking.
    create, sites = roles['TickerProviderStateMixin.createTicker']
    mute, = sites['Ticker.muted=']
    assert mute == create + 0xf4
    for enabled in (NO, YES):
        run(mute - 8, {mute}, {STACK - 24: STATE}, {0: enabled},
            expected_x={1: STATE, 2: NO if enabled == YES else YES})
        cases.append(f'notifier enabled={enabled == YES}')

    setter, sites = roles['Ticker.muted=']
    cancel, = sites['Ticker.unscheduleTick']
    decide, = sites['Ticker.shouldScheduleTick']
    schedule, = sites['Ticker.scheduleTick']
    for old in (NO, YES):
        for new in (NO, YES):
            pc, _ = run(setter, {END, cancel, decide}, {STATE + 11: old}, {1: STATE, 2: new}, {STATE + 11: new})
            assert pc == (END if old == new else cancel if new == YES else decide)
            cases.append(f'mute {old == YES} -> {new == YES}')
    for muted in (NO, YES):
        for active in (NULL, STATE):
            for pending in (NULL, 42):
                fields = {STATE + 7: active, STATE + 11: muted, STATE + 23: pending}
                _, result = run(entry('Ticker.shouldScheduleTick'), {END}, fields, {1: STATE})
                expected = muted == NO and active != NULL and pending == NULL
                assert result == (YES if expected else NO)
                pc, _ = run(decide + 4, {END, schedule}, {STACK + 8: END, STACK - 8: STATE}, {0: result})
                assert pc == (schedule if expected else END)
                cases.append(f'muted={muted == YES} active={active != NULL} pending={pending != NULL}')
    unschedule, sites = roles['Ticker.unscheduleTick']
    remove, = sites['SchedulerBinding.cancelFrameCallbackWithId']
    for pending in (NULL, 42, STATE + 256):
        fields = {TABLE + 0x11d0: STATE, STATE + 23: pending, STATE + 263: 21}
        pc, _ = run(unschedule, {END, remove}, fields, {1: STATE}, expected_x={2: 21} if pending != NULL else {})
        assert pc == (END if pending == NULL else remove)
        if pc == remove:
            run(remove + 4, {END}, {**fields, STACK + 8: END, STACK - 8: STATE}, {}, {STATE + 23: NULL})
        cases.append(f'unschedule callback mode={pending}')
