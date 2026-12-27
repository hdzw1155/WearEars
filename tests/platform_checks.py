"""Exercise the GATT adapter, persisted consent gate and standard Bluetooth client with framework fixtures."""
import os
from pathlib import Path
import sys
import tempfile
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from build import ANDROID, BUILD, JDK, PACKAGE, catalog, javac, run


def _parse_strings_xml(path):
    if not path.is_file():
        raise AssertionError(f"Missing string resource file: {path}")
    root = ET.parse(path).getroot()
    strings = {}
    arrays = {}
    for elem in root:
        if elem.tag not in ("string", "string-array"):
            continue
        name = elem.attrib.get("name")
        if not name:
            raise AssertionError(f"Unnamed <{elem.tag}> entry in {path}")
        translatable = elem.attrib.get("translatable", "true").lower() != "false"
        if elem.tag == "string":
            if name in strings:
                raise AssertionError(f"Duplicate <string name=\"{name}\"> in {path}")
            value = "".join(elem.itertext())
            if translatable and not value.strip():
                raise AssertionError(f"Empty translatable <string name=\"{name}\"> in {path}")
            strings[name] = value
        else:
            if name in arrays:
                raise AssertionError(f"Duplicate <string-array name=\"{name}\"> in {path}")
            items = ["".join(item.itertext()) for item in elem.findall("item")]
            if translatable and (not items or any(not item.strip() for item in items)):
                raise AssertionError(f"Empty item in translatable <string-array name=\"{name}\"> in {path}")
            arrays[name] = items
    return strings, arrays


def _assert_key_parity(kind, zh_map, en_map):
    missing_in_en = sorted(set(zh_map) - set(en_map))
    extra_in_en = sorted(set(en_map) - set(zh_map))
    if missing_in_en or extra_in_en:
        parts = []
        if missing_in_en:
            parts.append("missing in values-en: " + ", ".join(missing_in_en))
        if extra_in_en:
            parts.append("extra in values-en: " + ", ".join(extra_in_en))
        raise AssertionError(f"ZH/EN <{kind}> parity mismatch ({'; '.join(parts)})")


def verify_string_parity():
    zh_path = ROOT / "app/res/values/strings.xml"
    en_path = ROOT / "app/res/values-en/strings.xml"
    zh_strings, zh_arrays = _parse_strings_xml(zh_path)
    en_strings, en_arrays = _parse_strings_xml(en_path)
    _assert_key_parity("string", zh_strings, en_strings)
    _assert_key_parity("string-array", zh_arrays, en_arrays)
    for name, zh_items in zh_arrays.items():
        if len(zh_items) != len(en_arrays[name]):
            raise AssertionError(
                f"ZH/EN <string-array name=\"{name}\"> item count mismatch: "
                f"zh={len(zh_items)} vs en={len(en_arrays[name])}"
            )
    total = len(zh_strings) + len(zh_arrays)
    if total == 0:
        raise AssertionError("No strings parsed from strings.xml")
    print(f"PASS {total} ZH/EN string parity checks", flush=True)


def main():
    verify_string_parity()
    BUILD.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(prefix="platform-", dir=BUILD) as folder:
        temp = Path(folder)
        production, fixtures = temp / "production", temp / "fixtures"
        production.mkdir()
        fixtures.mkdir()
        package_path = Path(*PACKAGE.split("."))
        sources = [ROOT / module / "src" / package_path / (name + ".java")
                   for module, names in (("app", ("GattLink", "TileLedger", "AppPrefs", "StandardClient",
                                                  "TwsClient", "AudioConnections", "StandardBatteryRead",
                                                  "FastPairBatteryRead", "LocalEqualizer", "BlePeerLookup",
                                                  "WireSession", "AndroidSockets", "AuditionActivity",
                                                  "DeviceSelector", "DriverRegistry", "WatchPhoneBattery", "WidgetBroadcast")),
                                         ("core", ("GattPump", "PeerBatteryPacket", "Consent", "TileCommand", "StyleChoice", "GlassOptions", "FastPairBattery",
                                                   "Controls", "SoundPreset", "LocalEqCurve",
                                                   "FeatureId", "OptionItem", "FeatureDescriptor",
                                                   "FeatureTransactions", "FindBudsGuard", "DeviceState", "WireDriver", "DriverModule", "DriverProfile", "RfcommLink",
                                                   "ProtocolWriter", "Selection")))
                   for name in names]
        sources.extend((ROOT / "drivers/qcy/src").rglob("*.java"))
        sources.append(catalog(temp, ["qcy"]))
        # Compile real code against SDK 34 before substituting the Android callbacks at runtime.
        javac(temp, production, sources, [ANDROID])
        # Exercise the actual connection owner against controllable selection/transport callbacks.
        strings, _ = _parse_strings_xml(ROOT / "app/res/values/strings.xml")
        resources = temp / "R.java"
        resources.write_text("package " + PACKAGE + "; class R { static class string {\n" +
                             "\n".join(f"static final int {key} = {i};" for i, key in enumerate(strings, 1)) +
                             "\n}}", encoding="utf-8")
        owner = ROOT / "app/src" / package_path
        javac(temp, fixtures, [*(ROOT / "tests/platform").rglob("*.java"), resources, owner / "ConnectionOwner.java",
                               owner / "BluetoothAccess.java", ROOT / "core/src" / package_path / "Selection.java"],
              [production, ANDROID])
        cp = os.pathsep.join(map(str, (fixtures, production, ANDROID)))
        run(JDK / "java", "-ea", "-cp", cp, PACKAGE + ".PlatformChecks")
        run(JDK / "java", "-ea", "-cp", cp, PACKAGE + ".LifecycleChecks")
        run(JDK / "java", "-ea", "-cp", cp, PACKAGE + ".StandardRefreshChecks")
        run(JDK / "java", "-ea", "-cp", cp, PACKAGE + ".StandardBatteryChecks")
        run(JDK / "java", "-ea", "-cp", cp, PACKAGE + ".LocalEqualizerPlatformChecks")
        run(JDK / "java", "-ea", "-cp", cp, PACKAGE + ".AuditionActivityChecks")
        run(JDK / "java", "-ea", "-cp", cp, PACKAGE + ".ConnectionOwnerChecks")
        # Run the hub against SDK signatures, then substitute only the radio and Android services.
        wear = temp / "wear"
        wear.mkdir()
        javac(temp, wear, [owner / "ControlHub.java", owner / "SessionReports.java",
                           ROOT / "core/src" / package_path / "Transactions.java",
                           ROOT / "core/src" / package_path / "PeerBatteryPacket.java",
                           ROOT / "core/src" / package_path / "LocalMeshProtocol.java",
                           *(ROOT / "drivers/vivo/src").rglob("*.java"), ROOT / "tests/wear/HubFixtures.java"],
              [production, ANDROID, fixtures])
        javac(temp, wear, [ROOT / "tests/wear/WearStatusChecks.java", ROOT / "tests/wear/WidgetLinkChecks.java"], [fixtures, production, ANDROID])
        wear_cp = os.pathsep.join(map(str, (wear, fixtures, production, ANDROID)))
        run(JDK / "java", "-ea", "-cp", wear_cp, PACKAGE + ".WearStatusChecks")
        run(JDK / "java", "-ea", "-cp", wear_cp, PACKAGE + ".WidgetLinkChecks")
        # Owner tests simulate WireSession. This suite runs the actual session and QCY driver.
        ble_tests = temp / "ble"
        ble_tests.mkdir()
        javac(temp, ble_tests, [owner / "WatchBatteryReader.java", ROOT / "tests/ble/WatchBatteryFixtures.java",
                                ROOT / "core/src" / package_path / "PeerBatteryPacket.java"],
              [production, ANDROID, fixtures])
        ble_cases = sorted(f for f in (ROOT / "tests/ble").glob("*.java") if f.name != "WatchBatteryFixtures.java")
        javac(temp, ble_tests, ble_cases, [production, fixtures, ANDROID])
        ble_cp = os.pathsep.join(map(str, (ble_tests, production, fixtures, ANDROID)))
        run(JDK / "java", "-ea", "-cp", ble_cp, PACKAGE + ".BlePeerChecks")
        run(JDK / "java", "-ea", "-cp", ble_cp, PACKAGE + ".DeviceSelectorChecks")
        run(JDK / "java", "-ea", "-cp", ble_cp, PACKAGE + ".WatchBatteryChecks")


if __name__ == "__main__":
    main()
