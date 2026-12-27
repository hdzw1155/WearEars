"""Exercise signed secondary screens on an isolated emulator. Writes test-only device state."""
import argparse
from pathlib import Path
import subprocess
import tempfile

from watch_smoke import BUILD, PACKAGE, SDK, probe, run


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    parser.add_argument("form", choices=("phone", "round"))
    args = parser.parse_args()
    if not args.serial.startswith("emulator-"):
        parser.error("Use a disposable emulator")
    adb = [str(SDK / "platform-tools/adb"), "-s", args.serial]

    def shell(*cmd):
        return subprocess.check_output([*adb, "shell", *cmd], encoding="utf-8", errors="replace", timeout=150).strip()

    if (shell("getprop", "ro.kernel.qemu") != "1" or
            ("-round-" in shell("am", "get-config")) != (args.form == "round")):
        parser.error("Emulator form mismatch")
    with tempfile.TemporaryDirectory(dir=BUILD, prefix="secondary-test-") as folder:
        apk = probe(Path(folder), "SecondaryRenderChecks")
        run(*adb, "install", "-r", BUILD / "WearEars.apk")
        run(*adb, "install", "-r", apk)
    for suffix in ("CONNECT", "SCAN", "ADVERTISE"):
        shell("pm", "grant", PACKAGE, "android.permission.BLUETOOTH_" + suffix)
    shell("settings", "put", "system", "font_scale", "1.3")
    shell("settings", "put", "system", "screen_off_timeout", "600000")
    shell("wm", "dismiss-keyguard")
    shell("appops", "set", PACKAGE, "SYSTEM_ALERT_WINDOW", "allow")
    since = shell("date", "+%s")
    try:
        for scenario in ("day", "night", "lifecycle", "legacy"):
            result = shell("am", "instrument", "-w", "-r", "-e", "scenario", scenario,
                           "-e", "form", args.form, "dev.wearears.checks/" + PACKAGE + ".SecondaryRenderChecks")
            print(result, flush=True)
            if "INSTRUMENTATION_CODE: -1" not in result or "PASS " + scenario not in result:
                raise SystemExit("Secondary check failed: " + scenario)
            logs = shell("logcat", "-b", "system", "-b", "main", "-b", "events", "-b", "crash",
                         "-T", since + ".000", "-d")
            failures = [line for line in logs.splitlines() if PACKAGE in line and any(
                marker in line for marker in ("has leaked", "WindowLeaked", "IntentReceiverLeaked",
                                              "ServiceConnectionLeaked", "am_anr", "am_crash", "ANR in"))]
            if failures:
                raise SystemExit("\n".join(failures))
            since = shell("date", "+%s")
    finally:
        shell("appops", "set", PACKAGE, "SYSTEM_ALERT_WINDOW", "default")


if __name__ == "__main__":
    main()
