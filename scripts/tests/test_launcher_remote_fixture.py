# SPDX-License-Identifier: Apache-2.0
import hashlib
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

if __package__:
    from . import launcher_remote_fixture as remote
else:
    import launcher_remote_fixture as remote


class RemoteFixtureTest(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        self.report = Path(folder.name) / 'results.json'
        self.document = self.report.with_name('sample.rc')
        self.document.write_bytes(b'test document')
        digest = hashlib.sha256(self.document.read_bytes()).hexdigest()
        self.row = dict(name=self.document.name, sha256=digest, times_ms=[0, 33, 999, 59999, 60001],
                        listeners=[2, 3, 4], deadlines_ms=[1002, 969, 3, 3, 1001],
                        reference=[330, 354, 360, 378], resumed=378)
        expected = patch.dict(remote.SAMPLES, {self.document.name: digest}, clear=True)
        expected.start()
        self.addCleanup(expected.stop)

    def read(self, *rows):
        self.report.write_text(json.dumps(rows), encoding='utf-8')
        return list(remote.samples(self.report))

    def test_result_matches_document(self):
        self.assertEqual(self.read(self.row), [(self.row, self.document.read_bytes())])

    def test_reject_missing_duplicate_or_unexpected_document(self):
        for rows in ([], [self.row, self.row], [dict(self.row, name='../sample.rc')]):
            with self.assertRaises(ValueError):
                self.read(*rows)

    def test_reject_changed_file_even_with_new_report_digest(self):
        self.document.write_bytes(b'other document')
        with self.assertRaises(ValueError):
            self.read(self.row)
        with self.assertRaises(ValueError):
            self.read(dict(self.row, sha256=hashlib.sha256(self.document.read_bytes()).hexdigest()))

    def test_reject_wrong_units_missing_observations_or_stale_frame(self):
        for change in (dict(times_ms=[t * 1000000 for t in remote.TIMES]), dict(deadlines_ms=[1002]),
                       dict(listeners=['2']), dict(reference=[]), dict(resumed=360)):
            with self.subTest(change=change), self.assertRaises(ValueError):
                self.read({**self.row, **change})


if __name__ == '__main__':
    unittest.main()
