"""Fail packaging if shrinking loses an Android entry point or a Tiles lite schema."""
from pathlib import Path
import re
import subprocess
import sys
import tempfile
import xml.etree.ElementTree as ET
import zipfile

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(ROOT))
from build import BT, BUILD, JDK, MODULES, PACKAGE, libraries

TILES = "androidx.wear.tiles."
PROTO = TILES + "proto."


def widget_contract(manifest):
    android = "{http://schemas.android.com/apk/res/android}"
    receivers = [r for r in manifest.iter("receiver") if r.get(android + "name") == ".PhoneWidgetProvider"]
    if len(receivers) != 1 or receivers[0].get(android + "exported") != "false":
        raise ValueError("Widget actions must be private")
    receiver = receivers[0]
    actions = [a.get(android + "name") for a in receiver.iter("action")]
    meta = receiver.find("meta-data")
    if (actions != ["android.appwidget.action.APPWIDGET_UPDATE"] or meta is None
            or meta.get(android + "name") != "android.appwidget.provider"
            or meta.get(android + "resource") != "@xml/wearears_widget_2x2_info"):
        raise ValueError("Unexpected AppWidget entry points")
    res = ROOT / "app/res"
    widget = ET.parse(res / "xml/wearears_widget_2x2_info.xml").getroot()
    required = {"targetCellWidth": "2", "targetCellHeight": "2", "updatePeriodMillis": "0",
                "initialLayout": "@layout/widget_wearears_2x2", "widgetCategory": "home_screen"}
    if any(widget.get(android + key) != value for key, value in required.items()):
        raise ValueError("Wrong launcher dimensions, category, layout or polling interval")
    layout = ET.parse(res / "layout/widget_wearears_2x2.xml")
    if any(node.tag not in {"FrameLayout", "LinearLayout", "ImageView"} for node in layout.iter()):
        raise ValueError("Unexpected RemoteViews element")
    hits = [node for node in layout.iter() if node.get(android + "clickable") == "true"]
    names = {"@+id/widget_" + key for key in ("watch", "buds", "mode", "fourth")}
    if len(hits) != 4 or {v.get(android + "id") for v in hits} != names:
        raise ValueError("Expected four independent widget quadrants")
    for hit in hits:
        if (not hit.get(android + "contentDescription") or hit.get(android + "focusable") != "true"
                or any(hit.get(android + key) != "48dp" for key in ("minWidth", "minHeight"))):
            raise ValueError("Missing accessible widget target")
    print("PASS private 2x2 AppWidget, four accessible targets, no periodic update")


def entries():
    manifest = ET.parse(ROOT / "app/AndroidManifest.xml")
    widget_contract(manifest)
    components = set()
    for node in manifest.iter():
        if node.tag not in ("application", "activity", "service", "receiver", "provider"):
            continue
        name = node.get("{http://schemas.android.com/apk/res/android}name")
        if name:
            components.add(PACKAGE + name if name.startswith(".") else
                           name if "." in name else PACKAGE + "." + name)
    views = set()
    for layout in (ROOT / "app/res").glob("layout*/*.xml"):
        for node in ET.parse(layout).iter():
            name = node.get("class", "") if node.tag == "view" else node.tag
            if name.startswith(PACKAGE + "."):
                views.add(name)
    return components, views


def dex_classes(apk):
    with zipfile.ZipFile(apk) as z, apk.open("rb") as raw:
        for member in ("AndroidManifest.xml", "resources.arsc", "classes.dex"):
            if not z.getinfo(member).file_size:
                raise ValueError("Empty " + member)
        # OEM resources and older Android versions should see the original aapt2 paths.
        for kind in ("layout", "animator", "xml"):
            for source in (ROOT / "app/res" / kind).glob("*.xml"):
                z.getinfo(f"res/{kind}/{source.name}")
        table = z.getinfo("resources.arsc")
        # Read the local header: zipalign's padding need not appear in the central directory.
        raw.seek(table.header_offset + 26)
        offset = table.header_offset + 30 + int.from_bytes(raw.read(2), "little") + int.from_bytes(raw.read(2), "little")
        if table.compress_type != zipfile.ZIP_STORED or offset % 4:
            raise ValueError("resources.arsc must be STORED and aligned to four bytes")
        dex = z.getinfo("classes.dex")
        print(f"APK {apk.stat().st_size} bytes, dex {dex.compress_size}/{dex.file_size} compressed/raw, "
              f"resources.arsc {table.file_size} STORED at {offset}", flush=True)
        with tempfile.TemporaryDirectory(prefix="inspect-", dir=BUILD) as temp:
            target = Path(temp, "classes.dex")
            target.write_bytes(z.read(dex))
            dump = subprocess.check_output([BT / "dexdump", target.relative_to(ROOT)], cwd=ROOT).decode("utf-8")
    result = {}
    for block in dump.split("Class descriptor  : 'L")[1:]:
        name = block.split(";", 1)[0].replace("/", ".")
        result[name] = set(re.findall(r"name\s+: '([^']+)'\s+type\s+: '([^']+)'", block))
    return result


def verify(apk, code, drivers):
    classes = dex_classes(apk)

    def require(name, member=None, signature=None):
        if name not in classes:
            raise ValueError("Missing DEX class " + name)
        if member and not any(m == member and (not signature or sig == signature) for m, sig in classes[name]):
            raise ValueError(f"Missing DEX member {name}.{member} {signature or ''}")

    # Compare against javac output, including nested classes and generated R and driver classes.
    with zipfile.ZipFile(code) as jar:
        app_classes = {p[:-6].replace("/", ".") for p in jar.namelist()
                       if p.startswith(PACKAGE.replace(".", "/") + "/") and p.endswith(".class")}
    if PACKAGE + ".MainActivity" not in app_classes:
        raise ValueError("Missing app classes in javac output")
    missing = app_classes.difference(classes)
    if missing:
        raise ValueError("App classes renamed or removed: " + ", ".join(sorted(missing)))
    print(f"PASS {len(app_classes)} original app classes retained by name")
    components, views = entries()
    if PACKAGE + ".PhoneWidgetProvider" not in components:
        raise ValueError("Missing phone widget receiver")
    require(PACKAGE + ".PhoneWidgetProvider", "onReceive", "(Landroid/content/Context;Landroid/content/Intent;)V")
    for helper in ("PhoneWidgetStore", "PhoneWidgetPainter", "PeerBatteryPacket", "PeerBatterySync", "WatchBatteryReader"):
        require(PACKAGE + "." + helper)
    print("PASS AppWidget receiver, click handler and battery helpers retained")
    for name in components:
        require(name, "<init>", "()V")
    require(PACKAGE + ".InstalledDrivers", "PROFILES")
    require(PACKAGE + ".InstalledDrivers", "ALL")
    for key in drivers:
        require(PACKAGE + "." + MODULES[key]["factory"] + "$Module", "<init>", "()V")
    for callback in ("onTileRequest", "onResourcesRequest", "onTileEnterEvent", "requestUpdate"):
        require(PACKAGE + ".TwsTileService", callback)
    for name in ("TileLayouts", "TileResources", "TileRenderSpec"):
        require(PACKAGE + "." + name)
    for name in ("TileService", "RequestBuilders$TileRequest", "RequestBuilders$ResourcesRequest",
                 "TileBuilders$Tile", "ResourceBuilders$Resources", "LayoutElementBuilders$Layout",
                 "TimelineBuilders$Timeline", "protobuf.GeneratedMessageLite", "protobuf.MessageSchema",
                 "protobuf.GeneratedMessageLite$Builder", "protobuf.Protobuf", "protobuf.UnsafeUtil"):
        require(TILES + name)

    jars = libraries()
    tiles = next(j for j in jars if j.name.startswith("tiles-1."))
    proto = next(j for j in jars if j.name.startswith("tiles-proto-"))
    with zipfile.ZipFile(tiles) as z:
        parcels = [p[:-6].replace("/", ".") for p in z.namelist() if p.endswith("Data.class")]
    for name in parcels:
        require(name, "CREATOR", "Landroid/os/Parcelable$Creator;")
    with zipfile.ZipFile(proto) as z:
        messages = sorted(p[:-len("$Builder.class")].replace("/", ".") for p in z.namelist()
                          if p.startswith(PROTO.replace(".", "/")) and p.endswith("$Builder.class"))
    if not messages or not parcels:
        raise ValueError("Missing Tiles contract metadata")

    # Derive the field names and constructor overloads from the actual pre-shrink inputs.
    def declarations(jar, names):
        output = subprocess.check_output([JDK / "javap", "-p", "-classpath", jar, *names], cwd=ROOT)
        blocks = re.split(r"(?m)^.*?\bclass ([\w.$]+)[^\n]*\{\s*$", output.decode("utf-8"))
        return dict(zip(blocks[1::2], blocks[2::2]))

    original = declarations(code, sorted(views))
    constructors = 0
    for name in views:
        args = "android.content.Context"
        signature = "(Landroid/content/Context;"
        for extra, desc in (("", ""), (", android.util.AttributeSet", "Landroid/util/AttributeSet;"), (", int", "I")):
            args += extra
            signature += desc
            if name + "(" + args + ")" in original[name]:
                require(name, "<init>", signature + ")V")
                constructors += 1
        require(name, "<init>", "(Landroid/content/Context;Landroid/util/AttributeSet;)V")
    schemas = declarations(proto, messages)
    fields = 0
    for name in messages:
        require(name, "DEFAULT_INSTANCE")
        require(name, "dynamicMethod")
        require(name, "getDefaultInstance")
        require(name, "newBuilder")
        for field in re.findall(r"(?m)^  [^\n(]+ (\w+);\s*$", schemas[name]):
            require(name, field)
            fields += 1
    print(f"PASS DEX: {len(components)} components, {len(views)} XML views ({constructors} constructors), "
          f"{len(drivers)} drivers, {len(parcels)} Tiles parcels, {len(messages)} proto messages ({fields} fields)")


if __name__ == "__main__":
    verify(Path(sys.argv[1]), Path(sys.argv[2]), sys.argv[3:])
