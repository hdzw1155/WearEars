"""Run against an isolated, disposable round emulator. Installs the signed app and writes test preferences."""
import argparse
import os
from pathlib import Path
import subprocess
import sys
import tempfile
import zipfile

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from build import ANDROID, BT, BUILD, JDK, MODULES, PACKAGE, ROOT, SDK, catalog, javac, libraries, run, signing_key


def probe(tmp, entry="WatchRenderChecks"):
    production, cases, dex = tmp / "classes", tmp / "cases", tmp / "dex"
    for folder in (production, cases, dex):
        folder.mkdir()
    assets, generated = tmp / "res.zip", tmp / "generated"
    run(BT / "aapt2", "compile", "--dir", ROOT / "app/res", "-o", assets)
    run(BT / "aapt2", "link", "-o", tmp / "res.apk", "-I", ANDROID, "--manifest",
        ROOT / "app/AndroidManifest.xml", "--java", generated, "--auto-add-overlay", assets)
    jars = libraries()
    # Only the probe is dexed into this test package. Android loads the actual app classes from WearEars.apk.
    javac(tmp, production, [*(ROOT / "core/src").rglob("*.java"), catalog(tmp, list(MODULES)),
                            *(path for name in MODULES for path in (ROOT / "drivers" / name / "src").rglob("*.java")),
                            *(ROOT / "app/src").rglob("*.java"), *generated.rglob("*.java")], [ANDROID, *jars])
    javac(tmp, cases, [ROOT / "tests/android" / (entry + ".java")], [production, ANDROID, *jars])
    run(JDK / "jar", "cf", tmp / "cases.jar", "-C", cases, ".")
    run(JDK / "java", "-cp", BT / "lib/d8.jar", "com.android.tools.r8.D8", "--lib", ANDROID,
        "--min-api", "30", "--classpath", production, "--output", dex, tmp / "cases.jar")
    manifest = tmp / "AndroidManifest.xml"
    manifest.write_text(f'''<manifest xmlns:android="http://schemas.android.com/apk/res/android"
        package="dev.wearears.checks"><application/>
        <instrumentation android:name="{PACKAGE}.{entry}" android:targetPackage="{PACKAGE}"/>
        </manifest>''', encoding="utf-8")
    apk = tmp / "probe.apk"
    run(BT / "aapt2", "link", "-o", apk, "-I", ANDROID, "--manifest", manifest,
        "--min-sdk-version", "30", "--target-sdk-version", "34")
    with zipfile.ZipFile(apk, "a") as archive:
        archive.write(dex / "classes.dex", "classes.dex", compress_type=zipfile.ZIP_DEFLATED)
    key, alias, password = signing_key()
    extra = ["--key-pass", "env:WEAREARS_KEY_PASS"] if os.environ.get("WEAREARS_KEY_PASS") else []
    run(JDK / "java", "-jar", BT / "lib/apksigner.jar", "sign", "--ks", key, "--ks-key-alias", alias,
        "--ks-pass", password, *extra, "--v4-signing-enabled", "false", apk)
    return apk


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("serial")
    args = parser.parse_args()
    if not args.serial.startswith("emulator-"):
        parser.error("A disposable emulator is required")
    adb = [str(SDK / "platform-tools/adb"), "-s", args.serial]

    def shell(*cmd):
        return subprocess.check_output([*adb, "shell", *cmd], encoding="utf-8", timeout=90).strip()

    if shell("getprop", "ro.kernel.qemu") != "1" or "-round-" not in shell("am", "get-config"):
        parser.error("Expected a round Android emulator")
    with tempfile.TemporaryDirectory(dir=BUILD, prefix="watch-test-") as folder:
        apk = probe(Path(folder))
        run(*adb, "install", "-r", BUILD / "WearEars.apk")
        run(*adb, "install", "-r", apk)
    for suffix in ("CONNECT", "SCAN", "ADVERTISE"):
        shell("pm", "grant", PACKAGE, "android.permission.BLUETOOTH_" + suffix)
    shell("settings", "put", "system", "font_scale", "1.3")
    shell("wm", "dismiss-keyguard")
    for scenario in ("tiles", "empty", "fresh"):
        result = shell("am", "instrument", "-w", "-r", "-e", "scenario", scenario,
                       "dev.wearears.checks/" + PACKAGE + ".WatchRenderChecks")
        print(result, flush=True)
        if "INSTRUMENTATION_CODE: -1" not in result or "PASS " + scenario not in result:
            raise SystemExit("Watch check failed: " + scenario)
        if scenario == "tiles":
            destination = BUILD / "tile-preview"
            destination.mkdir(exist_ok=True)
            for name in ("polar-dark", "wave-dark", "azure-dark", "lens-light"):
                filename = "tile-" + name + ".png"
                run(*adb, "pull", f"/sdcard/Android/data/{PACKAGE}/files/{filename}", destination / filename)


if __name__ == "__main__":
    main()
