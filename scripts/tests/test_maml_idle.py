# SPDX-License-Identifier: Apache-2.0
import runpy
import unittest
from pathlib import Path

module = runpy.run_path(str(Path(__file__).parents[1] / "perfetto/maml-idle.py"))
summarize = module["summarize"]
folder_states = module["folder_states"]


def line(text, tag="flutter", pid=42):
    return f"12-13 15:14:20.557 {pid} 5104 I {tag} : {text}"


class MamlIdleTest(unittest.TestCase):
    def test_folder_pairs_use_package_key_and_latest_state(self):
        lines = [line(f"MamlIconWidget _refreshMamlState: {event}") for event in (
            "a folder_icon_mamlIcon_7 isResume=true",
            "b mamlIcon_7 isResume=true",
            "a drawer_1_mamlIcon_7 isResume=true",
            "a mamlIcon_9 isResume=true",
        )]
        self.assertFalse(folder_states(lines))
        for key, value, state in (
            ("", "true", "both"), ("folder_icon_", "false", "expanded"),
            ("", "false", "paused"), ("folder_icon_", "true", "preview"),
        ):
            lines.append(line(f"MamlIconWidget _refreshMamlState: a {key}mamlIcon_7 isResume={value}"))
            self.assertEqual(folder_states(lines), {state: 1})
        lines.append(line("MamlIconWidget _refreshMamlState: a mamlIcon_7 isResume=true"))
        lines.append(line("MamlIconWidget dispose: a mamlIcon_7 isFolderIcon=false"))
        self.assertEqual(folder_states(lines), {"preview": 1})
        lines.append(line("MamlIconWidget dispose: a folder_icon_mamlIcon_7 isFolderIcon=true"))
        self.assertEqual(folder_states(lines), {"paused": 1})
        with self.assertRaises(ValueError):
            folder_states(lines + [line("other", pid=84)])

    def test_uses_latest_interval_and_drawer_state(self):
        rates, resumed, seen, reasons = summarize(
            [
                line(
                    "init_maml with info : MamlInfo { id: 5, path: private, inner_path: Some(x)",
                    "rust_maml_sdk",
                ),
                line("Maml:5 updateRefreshInterval:1000ms"),
                line("Maml:5 updateRefreshInterval:0ms"),
                line("Maml:9 updateRefreshInterval:33ms"),
                line(
                    "MamlIconWidget _refreshMamlState: app drawer_0_mamlIcon_key isResume=true reason=initialResume"
                ),
                line(
                    "MamlIconWidget _refreshMamlState: app drawer_0_mamlIcon_key isResume=false reason=visibilityDetector"
                ),
                line(
                    "MamlVisibility | resume | tag=sd_maml_cell_1 reason=executeResume withAction=true"
                ),
            ]
        )
        self.assertEqual(rates, {("archive", 0): 1, ("unknown", 33): 1})
        self.assertEqual((resumed, seen), (0, 1))
        self.assertEqual(reasons, {"executeResume": 1})

    def test_counts_recommendations_separately_and_excludes_unrelated_tags(self):
        lines = [line("Maml:1 updateRefreshInterval:0ms")]
        for key in (
            "drawer_12_mamlIcon_a", "recommend_mamlIcon_a", "drawer_other",
            "recommend_mamlIcon_", "folder_icon_mamlIcon_a", "mamlIcon_a",
        ):
            lines.append(line(f"MamlIconWidget _refreshMamlState: app {key} isResume=true"))
        self.assertEqual(summarize(lines)[1:3], (2, 2))
        lines.append(line("MamlIconWidget _refreshMamlState: app recommend_mamlIcon_a isResume=false"))
        self.assertEqual(summarize(lines)[1:3], (1, 2))

    def test_refuses_ambiguous_captures(self):
        with self.assertRaises(ValueError):
            summarize([line("unrelated")])
        with self.assertRaises(ValueError):
            summarize(
                [
                    line("Maml:3 updateRefreshInterval:33ms"),
                    line("another process", pid=43),
                ]
            )


if __name__ == "__main__":
    unittest.main()
