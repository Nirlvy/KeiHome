# SPDX-License-Identifier: Apache-2.0
import hashlib
import io
from pathlib import Path
import struct
import tempfile
import unittest
import zipfile
import zlib

if __package__:
    from .launcher_dock_fixture import parse_patch, read_theme
else:
    from launcher_dock_fixture import parse_patch, read_theme

DAY = "res/drawable-xxhdpi/hotseat_background.9.png"
NIGHT = "nightmode/" + DAY


def png(xs=(1, 4), ys=(1, 4), copies=1):
    def chunk(tag, data):
        return struct.pack(">I", len(data)) + tag + data + struct.pack(">I", zlib.crc32(tag + data))

    patch = bytes((0, len(xs), len(ys), 9)) + bytes(28)
    patch += b"".join(struct.pack(">i", i) for i in xs + ys) + bytes(36)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">II5B", 5, 5, 8, 6, 0, 0, 0))
            + copies * chunk(b"npTc", patch) + chunk(b"IDAT", zlib.compress(bytes(105))) + chunk(b"IEND", b""))


def archive(*items):
    output = io.BytesIO()
    with zipfile.ZipFile(output, "w", compression=zipfile.ZIP_DEFLATED) as z:
        for name, data in items:
            z.writestr(name, data)
    return output.getvalue()


class DockFixtureTest(unittest.TestCase):
    def read(self, data):
        with tempfile.TemporaryDirectory() as directory:
            mtz = Path(directory) / "theme.mtz"
            mtz.write_bytes(data)
            return list(read_theme(mtz))

    def test_day_and_night_remain_distinct(self):
        theme = archive(("com.miui.home", archive((DAY, png()), (NIGHT, png(xs=(2, 3))),
                                                   ("../" + DAY, b"ignored"))))
        (_, day), (_, night) = self.read(theme)
        self.assertEqual((DAY, NIGHT), (day["name"], night["name"]))
        self.assertEqual(hashlib.sha256(theme).hexdigest(), night["mtz_sha256"])
        self.assertEqual(hashlib.sha256(png()).hexdigest(), day["sha256"])
        self.assertNotEqual(day["sha256"], night["sha256"])
        self.assertEqual((2, 3), night["x"])

    def test_reject_missing_or_ambiguous_resource(self):
        inner = archive((DAY, png()))
        with self.assertWarns(UserWarning):
            duplicate = archive((DAY, png()), (DAY, png()))
        with self.assertWarns(UserWarning):
            repeated = archive(("com.miui.home", inner), ("com.miui.home", inner))
        for mtz in (repeated, archive(("com.miui.home", duplicate)), archive(("icons", inner)),
                    archive(("com.miui.home", archive(("../" + DAY, png()))))):
            with self.assertRaises(ValueError):
                self.read(mtz)

    def test_reject_excessive_resources(self):
        for entries in ([(DAY, bytes(4 * 1024 * 1024 + 1))],
                        [(DAY.replace("xxhdpi", f"{n}dpi"), png()) for n in range(33)]):
            with self.assertRaises(ValueError):
                self.read(archive(("com.miui.home", archive(*entries))))

    def test_reject_bad_chunk_or_bounds(self):
        corrupt = bytearray(png())
        corrupt[-1] ^= 1
        for data in (png()[:-2], corrupt, png() + b"extra", png(copies=0), png(copies=2),
                     png(xs=(1,)), png(xs=(3, 2)), png(ys=(-1, 2)), png(ys=(1, 6)), png(xs=(), ys=())):
            with self.assertRaises(ValueError):
                parse_patch(DAY, data)


if __name__ == "__main__":
    unittest.main()
