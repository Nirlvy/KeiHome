"""Fresh API 102 acknowledgements must survive LSPosed log rotation."""
import importlib.util
from pathlib import Path
import sys
import unittest
from unittest.mock import patch


sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
spec = importlib.util.spec_from_file_location(
    "keihome_avd_deploy", Path(__file__).resolve().parents[1] / "deploy-hyperos-avd.py"
)
deploy = importlib.util.module_from_spec(spec)
spec.loader.exec_module(deploy)

OLD = "/data/adb/lspd/log/modules_old.log"
NEW = "/data/adb/lspd/log/modules_new.log"
ACK = "(system)[os.kei.hyper.home,KeiHomeIconRefresh,x] System-server icon refresh hooks installed"


class ModuleLogDeltaTest(unittest.TestCase):
    def test_non_utf8_log_bytes_preserve_process_exit_evidence(self):
        check_output = deploy.subprocess.check_output

        def raw_log(_command, **kwargs):
            return check_output([
                sys.executable, "-c",
                "import os; os.write(1, b'bad payload: \\xff\\nam_kill: [0,24204,cache]\\n')",
            ], **kwargs)

        with patch.object(deploy.subprocess, "check_output", side_effect=raw_log):
            text = deploy.adb("logcat", "-d")
        self.assertIn(r"\xff", text)
        self.assertIn("am_kill: [0,24204,cache]", text)

    def test_native_replacement_accepts_temporary_process_gap(self):
        previous = {"pid": 17, "parent": 10, "start": 100}
        child_only = {"pid": 18, "parent": 10, "start": 110}
        replacement = {"pid": 20, "parent": 19, "start": 120}
        with patch.object(deploy, "process", side_effect=[
            deploy.ProcessUnavailable("temporarily absent"), child_only, replacement
        ]) as process, patch.object(deploy.time, "sleep"):
            self.assertEqual(replacement, deploy.wait_for_launcher_replacement(previous))
            process.assert_called_with("com.miui.home", attempts=1)

    def test_native_replacement_does_not_hide_unexpected_failures(self):
        with patch.object(deploy, "process", side_effect=ValueError("invalid identity")):
            with self.assertRaisesRegex(ValueError, "invalid identity"):
                deploy.wait_for_launcher_replacement({"pid": 17, "parent": 10})

    def test_native_replacement_expires_if_launcher_never_returns(self):
        with patch.object(deploy, "process", side_effect=deploy.ProcessUnavailable("absent")), \
                patch.object(deploy.time, "monotonic", side_effect=[0, 0, 16]), \
                patch.object(deploy.time, "sleep"):
            with self.assertRaisesRegex(RuntimeError, "No replacement launcher"):
                deploy.wait_for_launcher_replacement({"pid": 17, "parent": 10})

    def handoff(self, host, event):
        return f"({host})[os.kei.hyper.home,KeiHomeRetirement,x] {event} pending=0"

    def test_system_server_ack_cannot_hide_systemui_refusal(self):
        delta = (ACK + "\n(com.android.systemui)[os.kei.hyper.home,KeiHomeRetirement,x] "
                 "Hot reload deferred in com.android.systemui: unregister observer")
        with self.assertRaisesRegex(RuntimeError, "handoff refused"):
            deploy.java_reconciliation_complete(delta)

    def test_requires_both_retirement_and_adoption_for_each_critical_host(self):
        rows = [ACK]
        for host in ("system", "com.android.systemui"):
            for event in ("retired", "adopted"):
                self.assertFalse(deploy.java_reconciliation_complete("\n".join(rows)))
                rows.append(self.handoff(host, event))
        self.assertTrue(deploy.java_reconciliation_complete("\n".join(rows)))
        rows[0] = ACK.replace("(system)", "(com.android.systemui)")
        self.assertFalse(deploy.java_reconciliation_complete("\n".join(rows)))

    def test_other_module_acknowledgements_cannot_confirm_our_handoff(self):
        rows = [ACK] + [self.handoff(host, event).replace("os.kei.hyper.home", "another.module")
                        for host in ("system", "com.android.systemui")
                        for event in ("retired", "adopted")]
        self.assertFalse(deploy.java_reconciliation_complete("\n".join(rows)))

    def test_process_discovery_reads_full_names_only_for_matching_comm_candidates(self):
        calls = []

        def root(command, timeout=45):
            calls.append(command)
            if command.startswith("for f in /proc/"):
                return "18\n17"
            if command.endswith("/cmdline"):
                return "com.android.systemui\0"
            pid = int(command.split("/proc/")[1].split("/")[0])
            return f"{pid} (ndroid.systemui) S 1 " + "0 " * 17 + str(pid * 10)

        with patch.object(deploy, "root", side_effect=root), patch.object(deploy, "adb") as adb:
            self.assertEqual({"pid": 17, "parent": 1, "start": 170},
                             deploy.process("com.android.systemui"))
            adb.assert_not_called()
        self.assertIn("ndroid.systemui", calls[0])
        self.assertTrue(all("/17/" in call or "/18/" in call for call in calls[1:]))

    def test_truncated_comm_collision_cannot_identify_another_app_as_systemui(self):
        def root(command, timeout=45):
            if command.startswith("for f in /proc/"):
                return "19"
            if command.endswith("/cmdline"):
                return "other.ndroid.systemui\0"
            raise AssertionError("A colliding comm must not reach the identity read")

        with patch.object(deploy, "root", side_effect=root), patch.object(deploy.time, "sleep"):
            with self.assertRaisesRegex(RuntimeError, "Expected a live"):
                deploy.process("com.android.systemui")

    def delta(self, before, replies):
        def respond(command):
            self.assertIn(command, replies, command)
            return replies[command]

        with patch.object(deploy, "root", side_effect=respond):
            return deploy.module_log_delta(before)

    def test_reads_only_appended_bytes(self):
        result = self.delta({OLD: (1, 100)}, {
            "stat -c '%n %i %s' /data/adb/lspd/log/modules_*.log": f"{OLD} 1 180",
            f"tail -c +101 {OLD}": ACK,
        })
        self.assertEqual(ACK, result)

    def test_rotation_includes_new_stream(self):
        result = self.delta({OLD: (1, 100)}, {
            "stat -c '%n %i %s' /data/adb/lspd/log/modules_*.log": f"{OLD} 1 110\n{NEW} 2 80",
            f"tail -c +101 {OLD}": "old stream closed",
            f"tail -c +1 {NEW}": ACK,
        })
        self.assertIn(ACK, result)

    def test_unchanged_logs_cannot_replay_an_old_acknowledgement(self):
        self.assertEqual("", self.delta({OLD: (1, 100)}, {
            "stat -c '%n %i %s' /data/adb/lspd/log/modules_*.log": f"{OLD} 1 100",
        }))

    def test_replaced_or_truncated_stream_restarts_at_first_byte(self):
        for inode, size in ((2, 180), (1, 50)):
            with self.subTest(inode=inode, size=size):
                self.assertEqual(ACK, self.delta({OLD: (1, 100)}, {
                    "stat -c '%n %i %s' /data/adb/lspd/log/modules_*.log": f"{OLD} {inode} {size}",
                    f"tail -c +1 {OLD}": ACK,
                }))

    def test_spawner_requires_all_four_zero_uid_fields_and_exact_exe(self):
        with patch.object(deploy, "root", side_effect=[
            "Name:\thyos_spawner\nPPid:\t1\nUid:\t0\t0\t0\t0\n",
            "/system_ext/bin/hyos_spawner",
        ]):
            deploy.spawner(123)
        with patch.object(deploy, "root", side_effect=[
            "Name:\thyos_spawner\nPPid:\t1\nUid:\t0\t1000\t0\t0\n",
            "/system_ext/bin/hyos_spawner",
        ]):
            with self.assertRaisesRegex(RuntimeError, "exact owning root HYOS spawner"):
                deploy.spawner(123)

    def test_installed_base_apk_path_handles_multiline_pm_path(self):
        with patch.object(deploy, "adb", return_value="package:/data/app/~~a/base.apk\npackage:/data/app/~~a/split.apk"):
            self.assertEqual("/data/app/~~a/base.apk", deploy.installed_base_apk_path())
        with patch.object(deploy, "adb", return_value=""):
            with self.assertRaisesRegex(RuntimeError, "Cannot verify installed base APK"):
                deploy.installed_base_apk_path()

    def test_tombstone_diff_and_crash_delta_detection(self):
        before = {"/data/tombstones/tombstone_00": (100, 1024)}
        after = {
            "/data/tombstones/tombstone_00": (100, 1024),
            "/data/tombstones/tombstone_01": (200, 2048),
        }
        self.assertEqual(["/data/tombstones/tombstone_01"], deploy.diff_tombstones(before, after))
        self.assertEqual([], deploy.diff_tombstones(before, dict(before)))
        log = (
            "12-15 10:00:00.000 F DEBUG   : pid: 100 >>> com.miui.home <<<\n"
            "12-15 10:00:00.001 F DEBUG   : signal 11 (SIGSEGV) in other.app\n"
            "12-15 10:00:00.002 I/ActivityManager: com.miui.home normal info\n"
        )
        hits = deploy.crash_delta_hits(log)
        self.assertEqual(1, len(hits))
        self.assertIn("com.miui.home", hits[0])

    def test_rollback_apk_uses_whole_apk_downgrade_install(self):
        fake_apk = Path("/tmp/fake-keihome-backup.apk")
        with patch.object(deploy, "adb", return_value="Success") as adb:
            self.assertEqual("Success", deploy.rollback_apk(fake_apk))
        adb.assert_called_once_with(
            "install", "-r", "-d", "--no-streaming", str(fake_apk.resolve()), timeout=120
        )


if __name__ == "__main__":
    unittest.main()
