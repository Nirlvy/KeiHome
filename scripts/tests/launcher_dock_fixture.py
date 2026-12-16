# SPDX-License-Identifier: Apache-2.0
"""Read compiled Dock stretch coordinates without loading third-party theme code."""
import hashlib
import io
import re
import struct
import zipfile
import zlib

MIB = 1024 * 1024
HOTSEAT = re.compile(r"(?:nightmode/)?res/drawable(?:-[a-zA-Z0-9+]+)*/hotseat_background\.9\.png")


def parse_patch(path, data, **source):
    if len(data) > 4 * MIB or not data.startswith(b"\x89PNG\r\n\x1a\n"):
        raise ValueError(f"{path}: expected a PNG up to 4 MiB")
    cursor, dimensions, patch, pixels = 8, None, None, False
    while cursor + 12 <= len(data):
        size, tag = struct.unpack_from(">I4s", data, cursor)
        end = cursor + 8 + size
        if end + 4 > len(data) or zlib.crc32(data[cursor + 4:end]) != struct.unpack_from(">I", data, end)[0]:
            raise ValueError(f"{path}: truncated chunk or CRC mismatch")
        if dimensions is None:
            if tag != b"IHDR" or size != 13:
                raise ValueError(f"{path}: missing PNG header")
            dimensions = struct.unpack_from(">II", data, cursor + 8)
        elif tag == b"IHDR":
            raise ValueError(f"{path}: duplicate PNG header")
        elif tag == b"npTc":
            if patch is not None:
                raise ValueError(f"{path}: duplicate stretch data")
            patch = data[cursor + 8:end]
        elif tag == b"IDAT" and size:
            pixels = True
        elif tag == b"IEND":
            if size or end + 4 != len(data):
                raise ValueError(f"{path}: invalid PNG end")
            break
        cursor = end + 4
    else:
        raise ValueError(f"{path}: missing PNG end")
    if not pixels or patch is None or len(patch) < 32 or min(dimensions) < 1:
        raise ValueError(f"{path}: expected compiled nine-patch data")
    nx, ny, colors = patch[1:4]
    if nx % 2 or ny % 2 or nx + ny == 0 or len(patch) != 32 + 4 * (nx + ny + colors):
        raise ValueError(f"{path}: inconsistent stretch counts")
    padding = struct.unpack_from(">4i", patch, 12)
    splits = struct.unpack_from(f">{nx + ny}i", patch, 32)
    xs, ys = splits[:nx], splits[nx:]
    for axis, limit in zip((xs, ys), dimensions):
        if axis and (axis[0] < 0 or axis[-1] > limit or any(a >= b for a, b in zip(axis, axis[1:]))):
            raise ValueError(f"{path}: invalid stretch bounds")
    return patch, dict(name=path, sha256=hashlib.sha256(data).hexdigest(), size=dimensions,
                       padding=padding, x=xs, y=ys, **source)


def members(archive):
    entries = archive.infolist()
    if len(entries) > 4096 or len({e.filename for e in entries}) != len(entries):
        raise ValueError("oversized directory or duplicate ZIP member")
    if any(e.filename != e.orig_filename for e in entries):
        raise ValueError("ambiguous ZIP path")
    return entries


def read_entry(archive, item, limit):
    if item.flag_bits & 1 or item.compress_type not in (zipfile.ZIP_STORED, zipfile.ZIP_DEFLATED):
        raise ValueError(f"{item.filename}: unsupported archive encoding")
    if not 0 < item.file_size <= limit or item.compress_size > limit:
        raise ValueError(f"{item.filename}: invalid member size")
    with archive.open(item) as stream:
        data = stream.read(limit + 1)
    if len(data) != item.file_size:
        raise ValueError(f"{item.filename}: size mismatch")
    return data


def read_theme(path):
    with path.open("rb") as stream:
        if stream.seek(0, io.SEEK_END) > 128 * MIB:
            raise ValueError(f"{path}: MTZ exceeds 128 MiB")
        stream.seek(0)
        digest = hashlib.sha256()
        for chunk in iter(lambda: stream.read(MIB), b""):
            digest.update(chunk)
        with zipfile.ZipFile(stream) as theme:
            home = next((item for item in members(theme) if item.filename == "com.miui.home"), None)
            if not home:
                raise ValueError(f"{path}: no com.miui.home")
            raw = read_entry(theme, home, 32 * MIB)
    with zipfile.ZipFile(io.BytesIO(raw)) as archive:
        matches = [e for e in members(archive) if HOTSEAT.fullmatch(e.filename)]
        if not 1 <= len(matches) <= 32 or sum(e.file_size for e in matches) > 16 * MIB:
            raise ValueError(f"{path}: missing or excessive hotseat resources")
        for item in matches:
            yield parse_patch(item.filename, read_entry(archive, item, 4 * MIB),
                              mtz=path.name, mtz_sha256=digest.hexdigest())


def read_patches(pngs, themes):
    for path in pngs:
        with path.open("rb") as stream:
            yield parse_patch(path.name, stream.read(4 * MIB + 1))
    for path in themes:
        yield from read_theme(path)
