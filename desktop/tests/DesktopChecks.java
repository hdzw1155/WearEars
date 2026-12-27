package com.hdz.wearcontrol.desktop;

import com.hdz.wearcontrol.Controls;
import com.hdz.wearcontrol.DesktopCoreBridge;
import com.hdz.wearcontrol.DriverProfile;
import com.hdz.wearcontrol.DesktopCoreBridge.StateSnapshotView;
import com.hdz.wearcontrol.FeatureDescriptor;
import com.hdz.wearcontrol.FeatureId;
import com.hdz.wearcontrol.FindBudsGuard;
import com.hdz.wearcontrol.VerifiedFindFixture;
import com.hdz.wearcontrol.LocalMeshFirewall;
import com.hdz.wearcontrol.LocalMeshProtocol;
import com.hdz.wearcontrol.WireDriver;
import com.hdz.wearcontrol.desktop.DesktopSession.ConnectionPhase;
import com.hdz.wearcontrol.desktop.WindowsBluetoothBridge.BtDevice;
import com.hdz.wearcontrol.desktop.WindowsHotkeyManager.Action;
import com.hdz.wearcontrol.desktop.WindowsHotkeyManager.Event;
import com.hdz.wearcontrol.desktop.WindowsHotkeyManager.Kind;

import javax.swing.JPanel;
import javax.swing.SwingUtilities;
import javax.swing.JTextArea;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PipedInputStream;
import java.io.PipedOutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Pure JVM verification suite for WearEars Desktop for Windows.
 * Run via: py -X utf8 desktop/build_desktop.py verify
 */
public final class DesktopChecks {
    private static int checks = 0;

    public static void main(String[] args) throws Exception {
        if (args.length == 2 && "--argv-probe".equals(args[0])) {
            System.out.println(args[1]);
            return;
        }
        if (args.length == 2 && "--wake-probe".equals(args[0])) {
            try (DesktopInstanceGuard guard = DesktopInstanceGuard.acquire(Path.of(args[1]), () -> { })) {
                if (guard != null) throw new AssertionError("Child acquired the resident lock");
            }
            System.out.println("WAKE acknowledged");
            return;
        }
        checkDriverRegistryBrands();
        checkBtBridgeDeviceListParsing();
        if (args.length == 1 && "--offline".equals(args[0])) System.out.println("OFFLINE: live Bluetooth enumeration excluded");
        else checkLiveWindowsBluetoothBridge();
        checkDesktopSessionMockRfcomm();
        checkMeshAndFirewallLoopback();
        checkAutoConnectCandidates();
        checkPreferences();
        checkInstanceGuard();
        checkStartupCommands();
        checkThemesAndTrayTelemetry();
        checkDpiPaintAndWrapping();
        checkAnimationsAndFeatureDeck();
        checkInitialRefresh();
        checkFindBudsSafety();
        checkTrayBatteryIconAndLowBatteryAlerts();
        checkHotkeyProtocolAndActions();
        checkReconnectWatchdogStateMachine();
        checkDesktopSessionConcurrencyStress();
        checkNewPrefsPersistence();
        System.out.println("PASS " + checks + " desktop checks");
    }

    private static void assertTrue(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError("FAILED: " + msg);
    }

    private static void assertEquals(Object expected, Object actual, String msg) {
        checks++;
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError("FAILED: " + msg + " expected=" + expected + " actual=" + actual);
        }
    }

    /** Verify all modules are assembled, match device names, and instantiate cleanly. */
    private static void checkDriverRegistryBrands() {
        DesktopDriverRegistry reg = new DesktopDriverRegistry();
        List<DriverProfile> all = reg.allBrands();

        String[][] samples = {
                {"vivo", "vivo TWS Air3 Pro"},
                {"huawei", "HUAWEI FreeBuds Pro 3"},
                {"xiaomi", "Redmi Buds 5 Pro"},
                {"oppo", "OPPO Enco X3"},
                {"edifier", "EDIFIER NeoBuds Pro 2"},
                {"rose", "Ceramics MK2"},
                {"nicehck", "OriG in"},
                {"sony", "WF-1000XM5"},
                {"technics", "EAH-AZ80"},
                {"samsung", "Galaxy Buds2 Pro (AB12)"},
                {"bose", "Bose QuietComfort 35 II"},
                {"soundcore", "Soundcore Life Q30"},
                {"soundpeats", "SOUNDPEATS H3"},
                {"qcy", "QCY MeloBuds N65"},
                {"earfun", "EarFun Air Pro 4"},
                {"jbl", "JBL Tour Pro 3"},
                {"nothing", "CMF Buds 2"},
                {"tozo", "TOZO NC9 Pro"}
        };
        assertEquals(samples.length, all.size(), "Every included driver must have a sample");
        assertTrue(reg.resolve("Galaxy Buds3", "samsung") == null, "Manual brand choice cannot cross Galaxy Buds generations");

        for (String brand : List.of("bose", "samsung", "soundcore", "soundpeats", "qcy", "earfun", "jbl", "nothing", "tozo")) {
            assertTrue(reg.resolve("Unknown headset", brand) == null, brand + " requires a known model");
        }
        for (String[] pair : samples) {
            String expectedKey = pair[0];
            String devName = pair[1];
            DriverProfile matched = reg.matchByName(devName);
            assertTrue(matched != null, "Expected brand match for " + devName);
            assertEquals(expectedKey, matched.key, "Matched brand key for " + devName);

            WireDriver driver = reg.createDriver(devName, DesktopDriverRegistry.BRAND_AUTO);
            assertTrue(driver != null, "Driver instantiation for " + devName);
            assertTrue(driver.brandName() != null && !driver.brandName().isEmpty(), "Non-empty brandName for " + expectedKey);
        }

        int qc35 = Controls.CAP_NOISE | Controls.restrictNoiseModes((1 << Controls.MODE_ANC) | (1 << Controls.MODE_OFF));
        assertEquals(Controls.MODE_OFF, Action.CYCLE_NOISE.noiseMode(Controls.MODE_ANC, qc35), "QC35 skips transparency");
        assertEquals(-1, Action.NOISE_TRANS.noiseMode(Controls.MODE_ANC, qc35), "QC35 rejects transparency hotkey");

        // Manual brand override fallback for unknown/renamed Bluetooth device
        DriverProfile manual = reg.resolve("My Custom Headphones", "sony");
        assertTrue(manual != null && "sony".equals(manual.key), "Manual brand override must work for unknown names");
        WireDriver manualDriver = reg.createDriver("My Custom Headphones", "vivo");
        assertTrue(manualDriver != null, "Manual driver creation for vivo");
        assertTrue(reg.matchByName("Unknown Generic Speaker") == null, "Unknown device must return null in auto mode");

        // Headphone ranking: compatible TWS headset must beat connected phone/mouse/PC
        WindowsBluetoothBridge.BtDevice iqooPhone = new WindowsBluetoothBridge.BtDevice("11:11:11:11:11:11", "iQOO 12", true, true);
        WindowsBluetoothBridge.BtDevice mouse = new WindowsBluetoothBridge.BtDevice("22:22:22:22:22:22", "Logitech Mouse", true, true);
        WindowsBluetoothBridge.BtDevice air3 = new WindowsBluetoothBridge.BtDevice("44:55:66:77:88:99", "vivo TWS Air3 Pro", false, true);
        List<WindowsBluetoothBridge.BtDevice> ranked = reg.rankDevices(java.util.Arrays.asList(iqooPhone, mouse, air3), "");
        assertEquals("vivo TWS Air3 Pro", ranked.get(0).name, "Matched TWS headset must auto-select ahead of phone");
        assertTrue(reg.scoreDevice(air3, "") > reg.scoreDevice(iqooPhone, ""), "Headset score must exceed phone score");
        assertTrue(reg.scoreDevice(new WindowsBluetoothBridge.BtDevice("33:33:33:33:33:33", "Generic TWS", false, true), "")
                > reg.scoreDevice(iqooPhone, ""), "Generic TWS score must exceed connected phone score");
    }

    /** 2. Verify WearEarsBtBridge list output parsing (UTF-8, flags, sorting, malformed resilience). */
    private static void checkBtBridgeDeviceListParsing() {
        String sample = ""
                + "11:22:33:44:55:66|HUAWEI FreeBuds Pro 3|0|1\n"
                + "aa:bb:cc:dd:ee:ff|vivo TWS Air3 Pro|1|1\r\n"
                + "BAD_LINE_WITHOUT_PIPES\n"
                + "ZZ:ZZ:ZZ:ZZ:ZZ:ZZ|Invalid Mac|1|1\n"
                + "00:11:22:33:44:55|原道 OriG in|1|0\n"
                + "\n";
        List<WindowsBluetoothBridge.BtDevice> devices = WindowsBluetoothBridge.parseDeviceList(sample);
        assertEquals(3, devices.size(), "Parsed valid device count");

        // Connected devices sorted first, then alphabetical
        assertEquals("AA:BB:CC:DD:EE:FF", devices.get(0).mac, "First device MAC normalized uppercase");
        assertEquals("vivo TWS Air3 Pro", devices.get(0).name, "First device name");
        assertTrue(devices.get(0).connected && devices.get(0).remembered, "First device flags");

        assertEquals("00:11:22:33:44:55", devices.get(1).mac, "Second connected device");
        assertEquals("原道 OriG in", devices.get(1).name, "UTF-8 CJK device name preserved");
        assertTrue(devices.get(1).connected && !devices.get(1).remembered, "Second device flags");

        assertEquals("11:22:33:44:55:66", devices.get(2).mac, "Disconnected device sorted after connected");
        assertTrue(!devices.get(2).connected && devices.get(2).remembered, "Third device flags");

        assertTrue(WindowsBluetoothBridge.isValidMac("AA:BB:CC:DD:EE:FF"), "Valid MAC");
        assertTrue(!WindowsBluetoothBridge.isValidMac("AA-BB-CC-DD-EE-FF"), "Dash MAC rejected");
        assertEquals(0, WindowsBluetoothBridge.parseDeviceList("").size(), "Empty list returns 0");
    }

    /** 2b. Live smoke test of Java WindowsBluetoothBridge -> WearEarsBtBridge.exe list (including CJK-path staging). */
    private static void checkLiveWindowsBluetoothBridge() throws Exception {
        WindowsBluetoothBridge bridge = new WindowsBluetoothBridge();
        assertTrue(bridge.isBridgeAvailable(), "WearEarsBtBridge.exe must be resolved and present");
        List<WindowsBluetoothBridge.BtDevice> live = bridge.listDevices();
        assertTrue(live != null, "Live listDevices() must return non-null list");
        System.out.println("Windows Bluetooth bridge list: " + live.size() + " device(s)");
        for (WindowsBluetoothBridge.BtDevice d : live) {
            assertTrue(WindowsBluetoothBridge.isValidMac(d.mac), "Live device MAC valid: " + d.mac);
            assertTrue(d.name != null && !d.name.isEmpty(), "Live device name non-empty");
        }
    }

    /** 3. Verify DesktopSession + core RfcommLink + real NiceHCK WireDriver over piped mock socket. */
    private static void checkDesktopSessionMockRfcomm() throws Exception {
        DesktopDriverRegistry reg = new DesktopDriverRegistry();
        DesktopSession session = new DesktopSession(reg, new WindowsBluetoothBridge());

        PipedOutputStream deviceTx = new PipedOutputStream();
        PipedInputStream hostRx = new PipedInputStream(deviceTx);
        PipedOutputStream hostTx = new PipedOutputStream();
        PipedInputStream deviceRx = new PipedInputStream(hostTx);

        CountDownLatch connectedLatch = new CountDownLatch(1);
        CountDownLatch battLatch = new CountDownLatch(1);
        AtomicReference<DesktopCoreBridge.StateSnapshotView> lastView = new AtomicReference<>();

        session.addListener(new DesktopSession.SessionListener() {
            @Override
            public void onPhaseChanged(DesktopSession.ConnectionPhase phase, String detail) {
                if (phase == DesktopSession.ConnectionPhase.CONNECTED) {
                    connectedLatch.countDown();
                }
            }

            @Override
            public void onStateChanged(DesktopCoreBridge.StateSnapshotView state) {
                lastView.set(state);
                if (state.left == 85 && state.right == 90 && state.box == 70) {
                    battLatch.countDown();
                }
            }
        });

        DesktopCoreBridge.Sockets mockSockets = (UUID service, boolean insecure, int channel) -> new DesktopCoreBridge.Socket() {
            @Override public void connect() { }
            @Override public InputStream input() { return hostRx; }
            @Override public OutputStream output() { return hostTx; }
            @Override public void close() throws IOException {
                try { hostRx.close(); } catch (IOException ignored) { }
                try { hostTx.close(); } catch (IOException ignored) { }
            }
        };

        // Drain host outbound commands on background thread so piped buffer never stalls
        Thread drainer = new Thread(() -> {
            byte[] buf = new byte[256];
            try {
                while (deviceRx.read(buf) >= 0) {
                    // consume
                }
            } catch (IOException ignored) {
            }
        });
        drainer.setDaemon(true);
        drainer.start();

        session.connectWithSockets("00:11:22:33:44:55", "OriG in", "nicehck", mockSockets);
        assertTrue(connectedLatch.await(3, TimeUnit.SECONDS), "NiceHCK session must reach CONNECTED via RfcommLink");

        // Feed a real NiceHCK battery frame: 4E | len_lo(6) len_hi(0) | 00 | op_lo(05) op_hi(00) | L(85) R(90) B(70)
        byte[] nicehckBattFrame = new byte[]{0x4E, 0x06, 0x00, 0x00, 0x05, 0x00, (byte) 85, (byte) 90, (byte) 70};
        deviceTx.write(nicehckBattFrame);
        deviceTx.flush();

        assertTrue(battLatch.await(3, TimeUnit.SECONDS), "DesktopSession must decode NiceHCK battery frame");
        DesktopCoreBridge.StateSnapshotView v = lastView.get();
        assertTrue(v != null && v.connected, "Session view connected");
        assertEquals(85, v.left, "Left battery decoded");
        assertEquals(90, v.right, "Right battery decoded");
        assertEquals(70, v.box, "Box battery decoded");

        session.disconnect();
        session.shutdown();
        deviceTx.close();
        deviceRx.close();
    }

    /** 4. Verify DesktopMeshNode + LocalMeshFirewall over real 127.0.0.1 TCP loopback. */
    private static void checkMeshAndFirewallLoopback() throws Exception {
        DesktopMeshNode host = new DesktopMeshNode();
        DesktopMeshNode client = new DesktopMeshNode();
        host.setPin("4829");
        host.setHostName("WinTestHost");
        client.setHostName("WinTestClient");

        CountDownLatch hostStarted = new CountDownLatch(1);
        CountDownLatch noiseReceived = new CountDownLatch(1);
        CountDownLatch refreshReceived = new CountDownLatch(1);
        CountDownLatch featureReceived = new CountDownLatch(1);
        AtomicInteger gotNoise = new AtomicInteger(-1);
        AtomicInteger gotEq = new AtomicInteger(-1);
        AtomicInteger findBudsHits = new AtomicInteger(0);
        AtomicInteger portRef = new AtomicInteger(0);

        host.pushSnapshot(new LocalMeshProtocol.StateSnapshot(
                true, false, Controls.CAP_NOISE | Controls.CAP_BATTERY,
                Controls.MODE_OFF, 88, 92, 65, 0, -1, -1, 1, -1, "vivo TWS Air3 Pro"));

        host.startHost(0, false, new DesktopMeshNode.HostCommandSink() {
            @Override
            public void onRemoteNoiseMode(int mode) {
                gotNoise.set(mode);
                noiseReceived.countDown();
            }

            @Override
            public void onRemoteRefresh() {
                refreshReceived.countDown();
            }

            @Override
            public void onRemoteFeature(FeatureId id, int value) {
                if (id == FeatureId.FIND_MY_BUDS) {
                    findBudsHits.incrementAndGet();
                } else if (id == FeatureId.EQUALIZER) {
                    gotEq.set(value);
                    featureReceived.countDown();
                }
            }
        }, new DesktopMeshNode.HostListener() {
            @Override
            public void onHostStarted(String ip, int port, String pin) {
                portRef.set(port);
                hostStarted.countDown();
            }
        });

        assertTrue(hostStarted.await(3, TimeUnit.SECONDS), "Mesh host must start on ephemeral TCP port");
        int port = portRef.get();
        assertTrue(port > 0, "Ephemeral port bound");

        // 4a. Wrong PIN x3 triggers LocalMeshFirewall lockout ban
        try (Socket raw = new Socket("127.0.0.1", port)) {
            raw.setSoTimeout(3000);
            InputStream in = raw.getInputStream();
            OutputStream out = raw.getOutputStream();
            for (int i = 0; i < LocalMeshFirewall.MAX_AUTH_FAILS; i++) {
                LocalMeshProtocol.writeFrame(out, LocalMeshProtocol.encodeHello("0000", "BruteClient"));
                String resp = LocalMeshProtocol.readLineBounded(in);
                assertEquals("AUTH_ERR", resp, "Wrong PIN must receive AUTH_ERR");
            }
        }
        assertTrue(host.firewall().isBanned("127.0.0.1"), "3 wrong PINs must trigger firewall lockout");
        assertTrue(host.firewall().bannedIpCount() >= 1, "Banned IP count >= 1");

        // Clear ban so legitimate client can connect
        host.firewall().clearBans();
        assertTrue(!host.firewall().isBanned("127.0.0.1"), "clearBans must unban 127.0.0.1");

        // 4b. Legitimate Client auth + State sync + CMD forwarding
        CountDownLatch clientAuthed = new CountDownLatch(1);
        CountDownLatch stateSynced = new CountDownLatch(1);
        AtomicReference<LocalMeshProtocol.StateSnapshot> syncedSnap = new AtomicReference<>();

        client.connectClient("127.0.0.1", port, "4829", new DesktopMeshNode.ClientListener() {
            @Override
            public void onClientConnected(String hostName) {
                if ("WinTestHost".equals(hostName)) clientAuthed.countDown();
            }

            @Override
            public void onClientState(LocalMeshProtocol.StateSnapshot state) {
                syncedSnap.set(state);
                stateSynced.countDown();
            }
        });

        assertTrue(clientAuthed.await(3, TimeUnit.SECONDS), "Client must authenticate with valid PIN");
        assertTrue(stateSynced.await(3, TimeUnit.SECONDS), "Client must receive initial STATE snapshot");
        assertEquals(88, syncedSnap.get().left, "Synced left battery");
        assertEquals(92, syncedSnap.get().right, "Synced right battery");
        assertEquals("vivo TWS Air3 Pro", syncedSnap.get().deviceName, "Synced device name");

        // Forward CMD_NOISE and CMD_FEATURE(EQUALIZER)
        assertTrue(client.sendRemoteNoiseMode(Controls.MODE_ANC), "Send remote ANC");
        assertTrue(noiseReceived.await(3, TimeUnit.SECONDS), "Host must receive remote ANC");
        assertEquals(Controls.MODE_ANC, gotNoise.get(), "Forwarded noise mode == MODE_ANC");

        assertTrue(client.sendRemoteFeature(FeatureId.EQUALIZER, 2), "Send remote EQ");
        assertTrue(featureReceived.await(3, TimeUnit.SECONDS), "Host must receive remote EQ");
        assertEquals(2, gotEq.get(), "Forwarded EQ == 2");

        // Client-side hard block on FIND_MY_BUDS
        assertTrue(!client.sendRemoteFeature(FeatureId.FIND_MY_BUDS, 3), "Client must reject FIND_MY_BUDS");

        // 4c. Read-only mode blocks writes while allowing CMD_REFRESH
        host.firewall().setReadOnlyMode(true);
        int blockedBefore = host.firewall().blockedCount();
        client.sendRemoteNoiseMode(Controls.MODE_TRANS);
        client.sendRemoteRefresh();
        assertTrue(refreshReceived.await(3, TimeUnit.SECONDS), "Read-only mode must still allow CMD_REFRESH");
        Thread.sleep(150);
        assertEquals(Controls.MODE_ANC, gotNoise.get(), "Read-only mode must block CMD_NOISE write");
        assertTrue(host.firewall().blockedCount() > blockedBefore, "Firewall blockedCount incremented for read-only write");

        // 4d. Raw wire FIND_MY_BUDS hard-blocked even if firewall is disabled
        host.firewall().setEnabled(false);
        try (Socket raw = new Socket("127.0.0.1", port)) {
            raw.setSoTimeout(3000);
            InputStream in = raw.getInputStream();
            OutputStream out = raw.getOutputStream();
            LocalMeshProtocol.writeFrame(out, LocalMeshProtocol.encodeHello("4829", "RawTester"));
            String ok = LocalMeshProtocol.readLineBounded(in);
            assertTrue(ok != null && ok.startsWith("AUTH_OK|"), "Raw tester authenticated");
            LocalMeshProtocol.readLineBounded(in); // initial STATE
            LocalMeshProtocol.writeFrame(out, "CMD|FEATURE|FIND_MY_BUDS|3");
            LocalMeshProtocol.writeFrame(out, LocalMeshProtocol.encodePing());
            String pong = LocalMeshProtocol.readLineBounded(in);
            assertEquals("PONG", pong, "Session alive after rejected raw FIND_MY_BUDS");
        }
        assertEquals(0, findBudsHits.get(), "FIND_MY_BUDS must NEVER reach HostCommandSink");

        client.stopAll();
        host.stopAll();
    }

    private static void checkAutoConnectCandidates() {
        DesktopDriverRegistry registry = new DesktopDriverRegistry();
        WindowsBluetoothBridge.BtDevice phone = new WindowsBluetoothBridge.BtDevice(
                "11:11:11:11:11:11", "iQOO 12", true, true);
        WindowsBluetoothBridge.BtDevice online = new WindowsBluetoothBridge.BtDevice(
                "22:22:22:22:22:22", "vivo TWS Air3 Pro", true, true);
        WindowsBluetoothBridge.BtDevice offline = new WindowsBluetoothBridge.BtDevice(
                "AA:AA:AA:AA:AA:AA", "WF-1000XM5", false, true);
        WindowsBluetoothBridge.BtDevice renamed = new WindowsBluetoothBridge.BtDevice(
                "BB:BB:BB:BB:BB:BB", "Studio pair", true, true);
        List<WindowsBluetoothBridge.BtDevice> ranked = registry.rankDevices(List.of(phone, offline, online), offline.mac);
        assertTrue(ranked.indexOf(online) < ranked.indexOf(phone), "Rank online vivo ahead of iQOO phone");
        assertEquals(online, registry.findAutoConnectCandidate(ranked, offline.mac), "Skip higher ranked offline earphones");
        assertEquals(null, registry.findAutoConnectCandidate(List.of(phone, offline, renamed), ""), "Skip phone and unknown devices");
        assertEquals(renamed, registry.findAutoConnectCandidate(List.of(renamed), " bb:bb:bb:bb:bb:bb "),
                "Allow an online, renamed headset with a remembered MAC");
        assertEquals(null, registry.findAutoConnectCandidate(List.of(offline), offline.mac), "Remembered headset must be online");
        assertEquals(null, registry.findAutoConnectCandidate(List.of(), ""), "No startup target on empty scan");
        for (String name : List.of("QCY MeloBuds N65", "TOZO NC9 Pro")) {
            var ble = new WindowsBluetoothBridge.BtDevice("10:01:02:03:04:05", name, true, true);
            var both = registry.rankDevices(List.of(ble, online), ble.mac);
            assertTrue(both.contains(ble) && registry.requiresRelay(name, "auto"), "Keep BLE devices visible");
            assertEquals(online, registry.findAutoConnectCandidate(both, ble.mac), "Skip remembered BLE-only device");
            assertEquals(online, registry.findReconnectCandidate(both, ble.mac, "sony"), "Stale override blocked");
            assertEquals(null, registry.findAutoConnectCandidate(List.of(ble), ""), "Never dial a BLE-only device");
        }
        assertTrue(registry.findByKey("rose").canUseClassic() && registry.findByKey("edifier").canUseClassic(),
                "Classic drivers with BLE fallback remain eligible");
        assertEquals(online, registry.findReconnectCandidate(List.of(renamed, online), renamed.mac, "qcy"),
                "Unusable remembered protocol cannot mask a working device");
    }

    private static void checkPreferences() throws IOException {
        Path dir = Files.createTempDirectory("wear-prefs-test-");
        Path file = dir.resolve("desktop.properties");
        try {
            DesktopPrefs empty = new DesktopPrefs(file);
            assertEquals("minimal", empty.uiStyle(), "Default appearance");
            assertEquals("zh", empty.language(), "Default language");
            assertTrue(empty.autoConnect(), "Auto-connect defaults on");
            assertTrue(!empty.startMinimized(), "Start minimized defaults off");
            assertTrue(empty.autoHideOnBlur(), "Blur dismissal defaults on");
            assertTrue(!empty.pinned(), "Pin defaults off");
            assertTrue(!empty.widePanel(), "Existing profiles use the compact panel");
            LocalMeshFirewall fw = new LocalMeshFirewall();
            empty.applyToFirewall(fw);
            assertTrue(fw.isEnabled() && fw.isSameSubnetOnly(), "Firewall and subnet restriction default on");
            Files.writeString(file, "disclaimer_accepted=true\nlast_brand=vivo\n", StandardCharsets.ISO_8859_1);
            DesktopPrefs legacy = new DesktopPrefs(file);
            assertTrue(legacy.disclaimerAccepted() && legacy.autoConnect(), "Existing prefs retain consent and get new defaults");
            assertEquals("vivo", legacy.lastBrand(), "Existing protocol override");
            legacy.setUiStyle("liquid");
            legacy.setLanguage("en");
            legacy.setAutoConnect(false);
            legacy.setStartMinimized(true);
            legacy.setAutoHideOnBlur(false);
            legacy.setPinned(true);
            legacy.setWidePanel(true);
            legacy.rememberConnection("aa:bb:cc:dd:ee:ff", "sony");
            DesktopPrefs saved = new DesktopPrefs(file);
            assertEquals("liquid", saved.uiStyle(), "Appearance survives reload");
            assertEquals("en", saved.language(), "Language survives reload");
            assertTrue(!saved.autoConnect() && saved.startMinimized(), "Startup switches survive reload");
            assertTrue(!saved.autoHideOnBlur() && saved.pinned(), "Tray behavior survives reload");
            assertTrue(saved.widePanel(), "Expanded panel survives reload");
            assertEquals("AA:BB:CC:DD:EE:FF", saved.lastMac(), "Remembered MAC normalized");
            assertEquals("sony", saved.lastBrand(), "Remembered brand and MAC saved together");
            for (String previous : new String[] {"minimal", "classic", "liquid", "supreme"}) {
                saved.setUiStyle(previous);
                saved.setGlass(true);
                saved.setGlass(true);
                saved.setGlassNight(true);
                saved.setGlassSolid(true);
                saved.setGlassStill(true);
                saved = new DesktopPrefs(file);
                DesktopUi glass = new DesktopUi(saved);
                assertEquals("glass", saved.uiStyle(), "One persisted Glass key");
                assertEquals(DesktopTheme.GLASS_NIGHT, glass.theme, "Glass night survives reload");
                assertTrue(glass.solid && glass.still, "Glass accessibility settings survive reload");
                saved.setGlass(false);
                assertEquals(previous, new DesktopPrefs(file).uiStyle(), "Return to former skin");
                assertTrue(!new DesktopUi(saved).still && !new DesktopUi(saved).solid, "Glass options stay local");
            }
            saved.setUiStyle("invalid");
            saved.setLanguage("invalid");
            assertEquals("minimal", new DesktopPrefs(file).uiStyle(), "Unknown skin falls back");
            assertEquals("zh", new DesktopPrefs(file).language(), "Unknown language falls back");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(dir);
        }
    }

    private static void checkInstanceGuard() throws Exception {
        assertEquals(42678, DesktopInstanceGuard.parsePort(" 42678\r\n"), "Valid wake port");
        for (String invalid : List.of("", "0", "65536", "abc", "-1", "40000\n40001")) {
            assertEquals(-1, DesktopInstanceGuard.parsePort(invalid), "Reject malformed wake port");
        }
        Path dir = Files.createTempDirectory("wear-lock-test-");
        Path file = dir.resolve("desktop.lock");
        Files.writeString(file, "broken\n");
        CountDownLatch wakes = new CountDownLatch(2);
        try {
            try (DesktopInstanceGuard guard = DesktopInstanceGuard.acquire(file, wakes::countDown)) {
                assertTrue(guard != null, "Take over stale file");
                int port = DesktopInstanceGuard.readPort(file);
                assertTrue(port > 0, "Read resident port while lock is held");
                try (Socket socket = new Socket("127.0.0.1", port)) {
                    socket.setSoTimeout(1500);
                    socket.getOutputStream().write("NOPE\n".getBytes(StandardCharsets.US_ASCII));
                    assertEquals(-1, socket.getInputStream().read(), "Malformed wake receives no acknowledgement");
                }
                assertEquals(2L, wakes.getCount(), "Invalid input never wakes the app");
                try (DesktopInstanceGuard second = DesktopInstanceGuard.acquire(file, () -> { })) {
                    assertEquals(null, second, "Second acquisition wakes resident instance");
                }
                Path java = Path.of(System.getProperty("java.home"), "bin", "java.exe");
                Process child = new ProcessBuilder(java.toString(), "-cp", System.getProperty("java.class.path"),
                        DesktopChecks.class.getName(), "--wake-probe", file.toString()).redirectErrorStream(true).start();
                try {
                    assertTrue(child.waitFor(8, TimeUnit.SECONDS), "Secondary Windows process completed");
                    String output = new String(child.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                    assertEquals(0, child.exitValue(), "Secondary Windows process exit: " + output);
                    assertEquals("WAKE acknowledged", output, "Cross-process wake protocol");
                } finally {
                    if (child.isAlive()) child.destroyForcibly();
                }
                assertTrue(wakes.await(2, TimeUnit.SECONDS), "Resident observed local and cross-process wake callbacks");
            }
            try (DesktopInstanceGuard next = DesktopInstanceGuard.acquire(file, () -> { })) {
                assertTrue(next != null, "Release lock and recover on restart");
            }
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(dir);
        }
    }

    private static void checkStartupCommands() throws Exception {
        Path dir = Files.createTempDirectory("WearEars with spaces ");
        Path exe = Files.createFile(dir.resolve("WearEars & Lab.exe"));
        Path java = Files.createFile(dir.resolve("java.exe"));
        Path javaw = Files.createFile(dir.resolve("javaw.exe"));
        Path jar = Files.createFile(dir.resolve("WearEars Desktop.jar"));
        try {
            assertEquals("\"" + exe + "\"", WindowsStartupManager.launchCommand(exe, null), "Packaged executable is fully quoted");
            String expected = "\"" + javaw + "\" -jar \"" + jar + "\"";
            assertEquals(expected, WindowsStartupManager.launchCommand(java, jar), "JAR run uses quoted javaw and JAR paths");
            assertEquals(null, WindowsStartupManager.launchCommand(java, null), "Classpath run cannot be registered");
            assertEquals(null, WindowsStartupManager.launchCommand(dir.resolve("missing.exe"), null), "Missing executable rejected");
            List<String> add = WindowsStartupManager.registryCommand(expected, true);
            assertEquals(List.of("reg.exe", "add", "HKCU\\Software\\Microsoft\\Windows\\CurrentVersion\\Run",
                    "/v", "WearEarsDesktop", "/t", "REG_SZ", "/d",
                    "\"\\\"" + javaw + "\\\" -jar \\\"" + jar + "\\\"\"", "/f"), add,
                    "Registry add command preserves literal quotes as part of one data argument");
            assertEquals(List.of("reg.exe", "delete", add.get(2), "/v", "WearEarsDesktop", "/f"),
                    WindowsStartupManager.registryCommand(expected, false), "Delete exactly the WearEars startup value");
            String launcher = Path.of(System.getProperty("java.home"), "bin", "java.exe").toString();
            Process probe = new ProcessBuilder(launcher, "-Dfile.encoding=UTF-8", "-cp",
                    System.getProperty("java.class.path"), DesktopChecks.class.getName(),
                    "--argv-probe", add.get(8)).redirectErrorStream(true).start();
            try {
                assertTrue(probe.waitFor(8, TimeUnit.SECONDS), "Startup quoting argv probe completed");
                String received = new String(probe.getInputStream().readAllBytes(), StandardCharsets.UTF_8).strip();
                assertEquals(0, probe.exitValue(), "Native argv probe exit: " + received);
                assertEquals(expected, received, "Windows command-line parser preserves startup quotes");
            } finally {
                if (probe.isAlive()) probe.destroyForcibly();
            }
        } finally {
            Files.delete(exe);
            Files.delete(java);
            Files.delete(javaw);
            Files.delete(jar);
            Files.delete(dir);
        }
    }

    private static void checkThemesAndTrayTelemetry() {
        DesktopTheme[] themes = DesktopTheme.values();
        int[][] colors = {{0xF4F3EE, 0xFFFFFF, 0x111317, 0x111317, 0x4A505C, 0x0D4FB8, 0x0D4FB8, 0xDF1B22},
                {0, 0x18150E, 0x44351D, 0xFFFFFF, 0xD8C79A, 0xF5B841, 0xF5B841, 0xF0524F},
                {0, 0x121824, 0x263652, 0xFFFFFF, 0xB8CEEE, 0x4C8DFF, 0x3A80F5, 0xFA5151},
                {0, 0x111A16, 0x254436, 0xFFFFFF, 0xB8D8CA, 0x5EDDA6, 0x22996A, 0xF0524F},
                {0xE7F1FE, 0xF5F9FF, 0xB9CDE6, 0x0D203B, 0x334A68, 0x005CCA, 0x0962D6, 0xBA2E3C},
                {0x091628, 0x152A46, 0x425E83, 0xF2F7FF, 0xC7D8F2, 0x80BFFF, 0x1263CF, 0xFFA6AC}};
        assertEquals(6, themes.length, "Four original skins and two Glass palettes");
        for (int i = 0; i < themes.length; i++) {
            DesktopTheme t = themes[i];
            assertEquals(t, DesktopTheme.forKey(t.key), "Theme key round trip");
            Color[] actual = {t.page, t.card, t.border, t.text, t.muted, t.accent, t.pill, t.danger};
            for (int j = 0; j < actual.length; j++) {
                assertEquals(colors[i][j], actual[j].getRGB() & 0xffffff, "Color " + j + " of " + t.key);
            }
        }
        assertEquals(0xF6C100, DesktopTheme.CHROME_YELLOW.getRGB() & 0xffffff, "Suprematist chrome yellow");
        DesktopStrings zh = new DesktopStrings("zh");
        DesktopStrings en = new DesktopStrings("en");
        DesktopCoreBridge.StateHolder holder = new DesktopCoreBridge.StateHolder();
        assertEquals("WearEars · 未连接（点击打开）",
                zh.tooltip(DesktopSession.ConnectionPhase.DISCONNECTED, holder.view()), "Disconnected tooltip");
        holder.begin("AA:BB:CC:DD:EE:FF", "vivo TWS Air3 Pro", "vivo", Controls.CAP_BATTERY, 0, 0);
        holder.setConnected(true, null, Controls.CAP_BATTERY, 0, null);
        holder.battery(100, 255, 50, 5, true);
        holder.mode(Controls.MODE_ANC);
        assertEquals("WearEars · vivo TWS Air3 Pro\nL 100% ⚡  R --  盒 50% ⚡ · 降噪",
                zh.tooltip(DesktopSession.ConnectionPhase.CONNECTED, holder.view()), "Tooltip with missing earbud and charge mask");
        holder.setConnected(true, "🎧".repeat(100), Controls.CAP_BATTERY_SINGLE, 0, null);
        holder.battery(0, 70, 80, 1, true);
        String tooltip = en.tooltip(DesktopSession.ConnectionPhase.CONNECTED, holder.view());
        assertTrue(tooltip.length() <= 127, "Tray length fits the Windows limit");
        assertTrue(tooltip.endsWith("\nTOTAL 0% ⚡ · ANC"), "Single battery and 0% stay visible with a long name");
        assertTrue(tooltip.matches("(?s)[^\\p{Cs}]*"), "Tooltip preserves surrogate pairs");
        assertEquals(new Rectangle(-422, 330, 410, 680),
                DesktopTrayManager.anchor(new Rectangle(-1600, 40, 1600, 982), 410, 680), "Negative-origin monitor work area");
        assertEquals(new Rectangle(12, 12, 316, 456),
                DesktopTrayManager.anchor(new Rectangle(0, 0, 340, 480), 410, 680), "Compact work area clamps card size");
        assertEquals(64, DesktopTrayManager.image(Color.GREEN).getWidth(), "64 px tray source art");
    }

    private static void checkDpiPaintAndWrapping() throws Exception {
        SwingUtilities.invokeAndWait(() -> {
            DesktopUi.Stack first = new DesktopUi.Stack(null, 8, 0), second = new DesktopUi.Stack(null, 8, 0);
            first.add(new javax.swing.JLabel("Left"));
            second.add(new javax.swing.JLabel("Right"));
            DesktopUi.CardGrid columns = new DesktopUi.CardGrid(first, second);
            for (int width : new int[]{320, 730, 380}) {
                columns.setSize(width, columns.heightFor(width));
                columns.doLayout();
                Rectangle left = first.getBounds(), right = second.getBounds();
                assertTrue(!left.intersects(right) && columns.getBounds().contains(left)
                        && columns.getBounds().contains(right), "Both pages fit at " + width);
                assertTrue(width == 730 ? left.y == right.y && right.x > left.x
                        : left.x == right.x && right.y > left.y, "Desktop reading order at " + width);
            }
            for (DesktopTheme theme : DesktopTheme.values()) {
                DesktopUi ui = new DesktopUi(theme, "zh");
                ui.applyDefaults();
                javax.swing.JComboBox<String> combo = ui.combo(new javax.swing.JComboBox<>(new String[]{"Test"}));
                combo.setSize(180, combo.getPreferredSize().height);
                combo.doLayout();
                BufferedImage field = new BufferedImage(180, combo.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D fieldGraphics = field.createGraphics();
                combo.printAll(fieldGraphics);
                fieldGraphics.dispose();
                assertEquals(theme.track.getRGB(), field.getRGB(110, field.getHeight() / 2),
                        "Closed combo uses the theme background for " + theme.key);
                DesktopBatteryPanel battery = new DesktopBatteryPanel(ui);
                int width = 254;
                battery.setState(Controls.CAP_BATTERY, 100, 255, 99, 5);
                battery.setSize(width, battery.getPreferredSize().height);
                assertTrue(battery.getToolTipText().contains("100% ⚡") && battery.getToolTipText().contains("R --"),
                        "Accessible telemetry for " + theme.key);
                for (double scale : new double[] {1, 1.25, 1.5, 1.75, 2}) {
                    BufferedImage canvas = new BufferedImage((int) Math.ceil(width * scale),
                            (int) Math.ceil(battery.getHeight() * scale), BufferedImage.TYPE_INT_ARGB);
                    Graphics2D graphics = canvas.createGraphics();
                    graphics.scale(scale, scale);
                    battery.printAll(graphics);
                    java.awt.FontMetrics fitted = DesktopUi.fit(graphics, "100%", DesktopTheme.font(Font.BOLD, 30), 42, 30);
                    assertTrue(fitted.stringWidth("100%") <= 42 && fitted.getAscent() + fitted.getDescent() <= 30,
                            "100% fits at " + scale + " DPI for " + theme.key);
                    graphics.dispose();
                    if (theme.glass()) {
                        // The background belongs to the enclosing glass card. Check the three actual arcs.
                        int charging = theme.night() ? 0x47E6B2 : 0x008064;
                        int track = theme.night() ? 0x334F70 : 0xC8D9EF;
                        for (int slot = 0; slot < 3; slot++) {
                            int cx = (int) ((slot + .5) * width * scale / 3);
                            int top = (int) (11 * scale);
                            int color = canvas.getRGB(cx, top);
                            assertEquals(slot == 1 ? track : charging, color & 0xFFFFFF,
                                    "Known charge and unknown track at " + scale + " DPI, " + theme.key);
                        }
                        assertTrue(!battery.isAnimating(), "Glass telemetry has no idle animation");
                    } else {
                        assertTrue((canvas.getRGB(canvas.getWidth() / 4, canvas.getHeight() / 2) >>> 24) != 0,
                                "Battery painted at " + scale + " DPI for " + theme.key);
                    }
                }
                AtomicInteger selection = new AtomicInteger(-1);
                DesktopNoiseSegmentedBar noise = new DesktopNoiseSegmentedBar(ui, selection::set);
                int restricted = Controls.CAP_NOISE | Controls.restrictNoiseModes((1 << Controls.MODE_ANC) | (1 << Controls.MODE_OFF));
                noise.setState(Controls.MODE_OFF, restricted);
                noise.getActionMap().get(theme == DesktopTheme.SUPREME ? "last" : "first").actionPerformed(null);
                noise.getActionMap().get(theme == DesktopTheme.SUPREME ? "left" : "right").actionPerformed(null);
                noise.getActionMap().get("enter").actionPerformed(null);
                assertEquals(Controls.MODE_ANC, selection.get(), "Keyboard skips unsupported transparency for " + theme.key);
                noise.setState(Controls.MODE_ANC, Controls.CAP_NOISE);
                noise.setState(Controls.MODE_OFF, 0);
                assertTrue(!noise.isEnabled(), "Noise disabled without support for " + theme.key);
                SwissDialPanel dial = new SwissDialPanel();
                dial.applyTheme(ui);
                assertEquals(theme.page, dial.getBackground(), "Spatial dial follows theme " + theme.key);
            }
            DesktopUi ui = new DesktopUi(DesktopTheme.MINIMAL, "en");
            DesktopUi.Note status = ui.note("");
            status.setText("Earbuds connected");
            status.setSize(180, status.heightFor(180));
            BufferedImage statusImage = new BufferedImage(180, status.getHeight(), BufferedImage.TYPE_INT_ARGB);
            Graphics2D statusGraphics = statusImage.createGraphics();
            status.printAll(statusGraphics);
            statusGraphics.dispose();
            assertTrue(status.getSelectionStart() >= 0, "Updated read-only telemetry can be painted");
            JPanel row = ui.row(ui.button("First equalizer preset", () -> { }), ui.button("Second equalizer preset", () -> { }));
            Dimension wide = row.getPreferredSize();
            row.setSize(180, 80);
            row.doLayout();
            assertTrue(row.getComponent(1).getY() > row.getComponent(0).getY(), "Preset controls wrap on compact screen");
            assertTrue(row.getComponent(1).getX() + row.getComponent(1).getWidth() <= 180, "No horizontal overflow");
            assertTrue(wide.width >= row.getWidth(), "Wide preferred size");
        });
    }

    private static void checkAnimationsAndFeatureDeck() throws Exception {
        DesktopSession session = new DesktopSession(new DesktopDriverRegistry(), new WindowsBluetoothBridge());
        try {
            SwingUtilities.invokeAndWait(() -> {
                DesktopUi ui = new DesktopUi(DesktopTheme.LIQUID, "en");
                DesktopBatteryPanel battery = new DesktopBatteryPanel(ui);
                DesktopNoiseSegmentedBar noise = new DesktopNoiseSegmentedBar(ui, mode -> { });
                JPanel container = new JPanel();
                container.add(battery);
                container.add(noise);
                battery.setState(Controls.CAP_BATTERY, 100, 50, 80, 0);
                noise.setState(Controls.MODE_OFF, Controls.CAP_NOISE);
                assertTrue(!battery.isAnimating() && !noise.isAnimating(), "Detached controls run no timers");
                container.addNotify();
                try {
                    noise.setState(Controls.MODE_ANC, Controls.CAP_NOISE);
                    assertTrue(battery.isAnimating() && noise.isAnimating(), "Visible controls animate");
                    container.setVisible(false);
                    assertTrue(!battery.isAnimating() && !noise.isAnimating(), "Hiding the panel stops both timers");
                } finally {
                    container.removeNotify();
                }
                DesktopFeatureDeck deck = new DesktopFeatureDeck(new DesktopPrefs(null), session, null);
                JPanel panel = deck.view(ui);
                DesktopCoreBridge.StateHolder backend = new DesktopCoreBridge.StateHolder();
                int caps = Controls.CAP_NOISE | Controls.CAP_SPATIAL;
                backend.begin("AA:BB:CC:DD:EE:FF", "Desktop fixture", "vivo", caps, 0, 0);
                backend.setConnected(true, null, caps, 0, null);
                backend.featureSpec(FeatureDescriptor.choice(FeatureId.ANC_LEVEL, Controls.VERIF_REAL, false,
                        new com.hdz.wearcontrol.OptionItem(1, "深度", "Deep")));
                backend.featureSpec(FeatureDescriptor.toggle(FeatureId.WIND_REDUCTION, Controls.VERIF_REAL, false));
                backend.featureSpec(FeatureDescriptor.readOnly(FeatureId.MULTIPOINT, Controls.VERIF_REAL, false));
                backend.featureText(FeatureId.MULTIPOINT, "Phone and PC");
                backend.featureValue(FeatureId.WIND_REDUCTION, 0);
                deck.update(backend.view());
                List<String> titles = java.util.Arrays.stream(panel.getComponents())
                        .map(card -> ((JTextArea) ((JPanel) card).getComponent(0)).getText())
                        .collect(java.util.stream.Collectors.toList());
                assertTrue(titles.contains("ANC level") && titles.contains("Wind reduction"), "ANC and wind use separate cards");
                assertTrue(titles.contains("Multipoint"), "Read-only multipoint card remains visible");
                assertTrue(titles.contains("Headphone spatial audio [Experimental]"), "Legacy spatial visible and marked experimental");
                assertEquals("Microsoft YaHei UI", DesktopTheme.font(Font.BOLD, 12).getName(), "Mixed-script UI font");
                deck.close();
            });
        } finally {
            session.shutdown();
            assertTrue(session.awaitShutdown(3, TimeUnit.SECONDS), "Feature fixture releases the actor");
        }
    }

    private static void checkInitialRefresh() throws Exception {
        try (MockTelemetry offline = new MockTelemetry()) {
            assertTrue(offline.queryFallback.await(4, TimeUnit.SECONDS), "Missing initial reports trigger both fallback wire queries");
            assertEquals(2, offline.batteryQueries.get(), "One initial and one fallback battery query");
            assertEquals(2, offline.noiseQueries.get(), "One initial and one fallback noise query");
            Thread.sleep(1300);
            assertEquals(2, offline.batteryQueries.get(), "Startup battery fallback never repeats");
            assertEquals(2, offline.noiseQueries.get(), "Startup noise fallback never repeats");
        }
        try (MockTelemetry partial = new MockTelemetry()) {
            partial.send(0x05, 0, 100, 255, 0);
            assertTrue(partial.batteryReceived.await(2, TimeUnit.SECONDS), "One reported earbud counts as battery telemetry");
            partial.send(0x01, 0x01, 0);
            assertTrue(partial.noiseReceived.await(2, TimeUnit.SECONDS), "Confirmed noise status suppresses fallback");
            assertTrue(!partial.queryFallback.await(1550, TimeUnit.MILLISECONDS), "No fallback on partial battery plus noise");
            assertEquals(-1, partial.session.snapshot().right, "Unknown earbud stays --");
            partial.send(0x05, 0, 255, 97, 70);
            assertTrue(partial.rightReceived.await(2, TimeUnit.SECONDS), "Second full battery report decoded");
            assertEquals(-1, partial.session.snapshot().left, "Full report clears a previously present earbud");
        }
        try (MockTelemetry cancelled = new MockTelemetry()) {
            cancelled.session.disconnect();
            assertTrue(cancelled.disconnected.await(2, TimeUnit.SECONDS), "Disconnect during startup");
            assertTrue(!cancelled.queryFallback.await(1450, TimeUnit.MILLISECONDS), "Disconnect cancels the fallback");
        }
    }

    private static final class MockTelemetry implements AutoCloseable {
        final DesktopSession session = new DesktopSession(new DesktopDriverRegistry(), new WindowsBluetoothBridge());
        final PipedOutputStream deviceTx = new PipedOutputStream();
        final PipedInputStream hostRx = new PipedInputStream(deviceTx);
        final AtomicInteger batteryQueries = new AtomicInteger();
        final AtomicInteger noiseQueries = new AtomicInteger();
        final CountDownLatch connected = new CountDownLatch(1);
        final CountDownLatch disconnected = new CountDownLatch(1);
        final CountDownLatch batteryReceived = new CountDownLatch(1);
        final CountDownLatch noiseReceived = new CountDownLatch(1);
        final CountDownLatch rightReceived = new CountDownLatch(1);
        final CountDownLatch queryFallback = new CountDownLatch(1);

        MockTelemetry() throws Exception {
            session.addListener(new DesktopSession.SessionListener() {
                @Override public void onPhaseChanged(DesktopSession.ConnectionPhase phase, String detail) {
                    if (phase == DesktopSession.ConnectionPhase.CONNECTED) connected.countDown();
                    if (phase == DesktopSession.ConnectionPhase.DISCONNECTED) disconnected.countDown();
                }
                @Override public void onStateChanged(DesktopCoreBridge.StateSnapshotView snap) {
                    if (snap.left == 100) batteryReceived.countDown();
                    if (snap.mode == Controls.MODE_OFF) noiseReceived.countDown();
                    if (snap.right == 97) rightReceived.countDown();
                }
            });
            OutputStream written = new OutputStream() {
                @Override public void write(int value) { }
                @Override public void write(byte[] data, int offset, int len) {
                    if (len < 6 || data[offset] != 0x4e) return;
                    int op = (data[offset + 4] & 0xff) | ((data[offset + 5] & 0xff) << 8);
                    if (op == 0x0005) batteryQueries.incrementAndGet();
                    if (op == 0x0101) noiseQueries.incrementAndGet();
                    if (batteryQueries.get() >= 2 && noiseQueries.get() >= 2) queryFallback.countDown();
                }
            };
            session.connectWithSockets("00:11:22:33:44:55", "OriG in", "nicehck",
                    (service, insecure, channel) -> new DesktopCoreBridge.Socket() {
                        @Override public void connect() { }
                        @Override public InputStream input() { return hostRx; }
                        @Override public OutputStream output() { return written; }
                        @Override public void close() throws IOException { hostRx.close(); }
                    });
            assertTrue(connected.await(3, TimeUnit.SECONDS), "Telemetry mock handshakes");
        }

        void send(int opLow, int opHigh, int... body) throws IOException {
            byte[] frame = new byte[6 + body.length];
            frame[0] = 0x4e;
            frame[1] = (byte) (body.length + 3);
            frame[4] = (byte) opLow;
            frame[5] = (byte) opHigh;
            for (int i = 0; i < body.length; i++) frame[6 + i] = (byte) body[i];
            deviceTx.write(frame);
            deviceTx.flush();
        }

        @Override public void close() throws Exception {
            session.shutdown();
            assertTrue(session.awaitShutdown(3, TimeUnit.SECONDS), "Session releases actor and RFCOMM on shutdown");
            deviceTx.close();
            hostRx.close();
        }
    }

    private static void checkFindBudsSafety() {
        DesktopCoreBridge.StateHolder holder = new DesktopCoreBridge.StateHolder();
        holder.begin("AA:BB:CC:DD:EE:FF", "vivo TWS Air3 Pro", "vivo", 0, 0, 0);
        holder.setConnected(true, null, 0, 0, null);
        holder.featureSpec(FeatureDescriptor.findBuds(Controls.VERIF_UNTESTED, false));
        holder.featureValue(FeatureId.WEAR_STATUS, DesktopCoreBridge.WEAR_NONE);
        assertTrue(!DesktopSession.canRingFindBuds(holder.view(), 3, 7, 7), "An untested descriptor cannot ring");
        holder.featureSpec(FeatureDescriptor.findBuds(Controls.VERIF_REAL, false));
        assertTrue(!DesktopSession.canRingFindBuds(holder.view(), 3, 7, 7), "Protocol verification alone does not verify link-loss behavior");
        holder.featureSpec(VerifiedFindFixture.descriptor());
        assertTrue(DesktopSession.canRingFindBuds(holder.view(), 3, 7, 7), "Verified fake driver can ring");
        for (int wear : new int[] {DesktopCoreBridge.WEAR_UNKNOWN, DesktopCoreBridge.WEAR_LEFT, DesktopCoreBridge.WEAR_RIGHT, DesktopCoreBridge.WEAR_BOTH}) {
            holder.featureValue(FeatureId.WEAR_STATUS, wear);
            assertTrue(!DesktopSession.canRingFindBuds(holder.view(), 3, 7, 7), "Protocol actor blocks current in-ear status " + wear);
        }
        holder.featureValue(FeatureId.WEAR_STATUS, DesktopCoreBridge.WEAR_NONE);
        assertTrue(!DesktopSession.canRingFindBuds(holder.view(), 3, 7, 8), "Dialog cannot carry over to a newer connection");
        assertTrue(!DesktopSession.canRingFindBuds(holder.view(), 4, 7, 7), "Unknown target rejected");
        holder.disconnect();
        assertTrue(!DesktopSession.canRingFindBuds(holder.view(), 3, 7, 7), "Disconnect blocks pending ring");

        class Port implements DesktopFindBuds.Port {
            long now = 1_000_400;
            long due;
            int warnings;
            Runnable timer, flushed;
            final List<Integer> writes = new ArrayList<>();
            public long nowMs() { return now; }
            public void later(Runnable work, long delay) {
                assertTrue(timer == null, "Only one desktop find timer");
                timer = work;
                due = now + delay;
            }
            public void cancel(Runnable work) { if (timer == work) timer = null; }
            public boolean write(int target, Runnable callback) {
                writes.add(target);
                flushed = callback;
                return true;
            }
            public void unconfirmed() { warnings++; }
            void fire() {
                Runnable work = timer;
                timer = null;
                work.run();
            }
        }
        Port p = new Port();
        DesktopFindBuds find = new DesktopFindBuds(p);
        FeatureDescriptor spec = VerifiedFindFixture.descriptor();
        long requested = p.now - 400;
        assertTrue(!find.start(spec, 3, 0, p.now - 30_000), "Actor lag cannot resurrect expired request");
        assertTrue(find.start(spec, 3, 0, requested), "Simulated desktop start");
        assertTrue(p.due == requested + 30_000 && !find.report(3), "Time spent in the actor queue counts");
        p.flushed.run();
        assertTrue(find.report(3), "Matched start");
        Runnable oldDeadline = p.timer;
        p.now = requested + 29_000;
        assertTrue(!find.report(3) && !find.report(0) && !find.start(spec, 2, 0, p.now), "Repeat cannot extend or cancel");
        p.fire();
        assertTrue(p.due == requested + 30_000 && p.writes.size() == 1, "Early timer reschedules for the remainder");
        p.now += 1_000;
        p.fire();
        assertTrue(p.writes.equals(Arrays.asList(3, 0)) && !find.report(0), "Stop at 30000, flush alone insufficient");
        Runnable oldStop = p.timer, oldFlush = p.flushed;
        p.flushed.run();
        assertTrue(!find.report(3) && find.status() == FindBudsGuard.Stop.REQUESTED, "Late positive ignored");
        find.endLink();
        assertTrue(p.warnings == 1 && find.status() == FindBudsGuard.Stop.UNCONFIRMED, "Disconnect is not silence");
        assertTrue(find.start(spec, 3, 0, p.now), "New session can make its own request");
        oldFlush.run();
        oldDeadline.run();
        oldStop.run();
        assertTrue(p.writes.size() == 3 && !find.report(3) && !find.report(0), "Old driver and scheduler callbacks ignored");
        find.wear(DesktopCoreBridge.WEAR_RIGHT);
        assertTrue(p.writes.equals(Arrays.asList(3, 0, 3, 0)), "Reinsertion stops before start ACK");
        oldFlush.run();
        assertTrue(!find.report(0), "Stale stop flush cannot confirm current stop");
        p.flushed.run();
        assertTrue(find.report(0) && find.status() == FindBudsGuard.Stop.REPORTED, "Stop report belongs to current write");
        find.endLink();
        assertTrue(p.warnings == 1 && p.timer == null, "Reported stop does not warn again");
        assertTrue(find.start(spec, 1, 0, p.now), "Second connection");
        find.stop();
        find.stop();
        assertTrue(p.writes.size() == 6, "Manual stop is immediate and idempotent");
        p.now = p.due;
        p.fire();
        assertTrue(p.warnings == 2 && !find.start(spec, 1, 0, p.now), "Lost stop ack blocks restart");
        find.endLink();
        assertTrue(p.warnings == 2, "Timeout and teardown do not generate duplicate warnings");
    }

    private static void checkTrayBatteryIconAndLowBatteryAlerts() {
        String firstMac = "AA:BB:CC:DD:EE:FF";
        DesktopCoreBridge.StateHolder holder = new DesktopCoreBridge.StateHolder();
        assertEquals(-1, DesktopTrayManager.displayBatteryPercent(holder.view()), "Disconnected tray has unknown battery");
        startBatteryState(holder, firstMac, Controls.CAP_BATTERY);
        assertEquals(-1, DesktopTrayManager.displayBatteryPercent(holder.view()), "All tray levels unknown");
        holder.battery(85, 93, 45, 2, true);
        assertEquals(85, DesktopTrayManager.displayBatteryPercent(holder.view()), "Tray chooses the minimum of both buds");
        assertTrue(!DesktopTrayManager.displayBatteryCharging(holder.view()), "Other bud's charge bit does not color the badge");
        holder.battery(255, 93, 45, 2, true);
        assertEquals(93, DesktopTrayManager.displayBatteryPercent(holder.view()), "Tray shows a lone right bud");
        assertTrue(DesktopTrayManager.displayBatteryCharging(holder.view()), "Lone right bud uses the right charge bit");
        holder.battery(100, 255, 36, 1, true);
        assertEquals(100, DesktopTrayManager.displayBatteryPercent(holder.view()), "Tray shows a lone left bud at 100%");
        holder.battery(255, 255, 36, 4, true);
        assertEquals(36, DesktopTrayManager.displayBatteryPercent(holder.view()), "Tray falls back to the case");
        assertTrue(DesktopTrayManager.displayBatteryCharging(holder.view()), "Case fallback uses the case charge bit");
        holder.battery(20, 20, 85, 1, true);
        assertTrue(!DesktopTrayManager.displayBatteryCharging(holder.view()), "At an equal level the discharging bud wins");
        holder.battery(20, 20, 85, 3, true);
        assertTrue(DesktopTrayManager.displayBatteryCharging(holder.view()), "Equal charging buds show the charging bar");
        startBatteryState(holder, firstMac, Controls.CAP_BATTERY_SINGLE);
        holder.battery(255, 50, 30, 0, true);
        assertEquals(-1, DesktopTrayManager.displayBatteryPercent(holder.view()), "Unknown aggregate does not use case");
        holder.battery(0, 50, 30, 1, true);
        assertEquals(0, DesktopTrayManager.displayBatteryPercent(holder.view()), "Aggregate zero is valid");
        assertTrue(DesktopTrayManager.displayBatteryCharging(holder.view()), "Aggregate charge uses bit 0");

        int[] headset = DesktopTrayManager.image(Color.GREEN).getRGB(0, 0, 64, 64, null, 0, 64);
        for (int percent : new int[] {0, 15, 20, 50, 100, -1}) {
            for (boolean charging : new boolean[] {false, true}) {
                BufferedImage badge = DesktopTrayManager.batteryImage(percent, charging, Color.GREEN);
                assertEquals(64, badge.getWidth(), "64px battery badge width at " + percent);
                assertEquals(64, badge.getHeight(), "64px battery badge height at " + percent);
                int[] pixels = badge.getRGB(0, 0, 64, 64, null, 0, 64);
                if (percent < 0) {
                    assertTrue(Arrays.equals(headset, pixels), "Unknown battery exactly preserves the headset icon");
                    continue;
                }
                int background = percent <= 20 && !charging ? 0xffdf1b22 : 0xff0d4fb8;
                assertEquals(background, badge.getRGB(4, 32), "Badge backing color at " + percent + " charging=" + charging);
                assertTrue(Arrays.stream(pixels).anyMatch(p -> p == Color.WHITE.getRGB()), "Badge contains white digits at " + percent);
                assertEquals(charging, badge.getRGB(32, 55) == 0xff8bf9a6, "Charging marker at " + percent);
                for (int y = 0; y < badge.getHeight(); y++) {
                    if (badge.getRGB(4, y) == Color.WHITE.getRGB() || badge.getRGB(59, y) == Color.WHITE.getRGB()) {
                        throw new AssertionError("Digit strokes reached the badge margin at " + percent);
                    }
                }
                assertTrue((badge.getRGB(0, 0) >>> 24) == 0, "Rounded badge retains transparent corners");
            }
        }

        LowBatteryAlertTracker tracker = new LowBatteryAlertTracker();
        assertTrue(tracker.update(holder.view(), true).isEmpty(), "Charging aggregate suppresses its alert");
        holder.battery(0, 255, 255, 0, true);
        assertEquals("总电量 0%，请及时充电。", new DesktopStrings("zh").lowBatteryBody(true, tracker.update(holder.view(), true)),
                "Aggregate alerts are expressed as a single level");
        startBatteryState(holder, "00:11:22:33:44:55", Controls.CAP_BATTERY);
        holder.battery(21, 30, 85, 0, true);
        assertTrue(tracker.update(holder.view(), true).isEmpty(), "21% remains above the warning threshold");
        holder.battery(20, 19, 85, 0, true);
        assertTrue(tracker.update(holder.view(), false).isEmpty(), "Disabled tray alert emits nothing");
        List<LowBatteryAlertTracker.Reading> alert = tracker.update(holder.view(), true);
        assertEquals(2, alert.size(), "Both earbud readings are returned in one alert");
        assertEquals("左耳 20% · 右耳 19%，请及时充电。", new DesktopStrings("zh").lowBatteryBody(false, alert),
                "Chinese tray alert combines both buds");
        assertEquals("Left 20% · Right 19%. Please charge soon.", new DesktopStrings("en").lowBatteryBody(false, alert),
                "English tray alert combines both buds");
        assertTrue(tracker.update(holder.view(), true).isEmpty(), "Unchanged low values do not repeat");
        holder.battery(3, 0, 85, 0, true);
        assertTrue(tracker.update(holder.view(), true).isEmpty(), "Further discharge does not repeat");
        holder.battery(29, 255, 85, 0, true);
        assertTrue(tracker.update(holder.view(), true).isEmpty(), "29% and unknown readings do not rearm");
        holder.battery(18, 19, 0, 4, true);
        assertTrue(tracker.update(holder.view(), true).isEmpty(), "Both buds remain warned and a charging case is quiet");
        holder.battery(30, 18, 0, 2, true);
        alert = tracker.update(holder.view(), true);
        assertEquals(1, alert.size(), "An independently discharging case triggers");
        assertEquals(2, alert.get(0).component, "Warning belongs to the case");
        assertEquals(0, alert.get(0).percent, "Empty case counts as a valid reading");
        holder.battery(18, 19, 0, 0, true);
        alert = tracker.update(holder.view(), true);
        assertEquals(2, alert.size(), "30% and a charging episode each rearm one ear");
        assertEquals(0, alert.get(0).component, "Recovered left bud first");
        assertEquals(1, alert.get(1).component, "Previously charging right bud second");
        startBatteryState(holder, firstMac, Controls.CAP_BATTERY);
        holder.battery(18, 19, 0, 0, true);
        assertEquals(3, tracker.update(holder.view(), true).size(), "Changing address resets all discharge records");
        holder.disconnect();
        assertTrue(tracker.update(holder.view(), true).isEmpty(), "Disconnect clears records without warning");
        startBatteryState(holder, firstMac, Controls.CAP_BATTERY);
        holder.battery(18, 65, 80, 0, true);
        assertEquals(1, tracker.update(holder.view(), true).size(), "Reconnecting the same address starts a new alert record");
    }

    private static void startBatteryState(DesktopCoreBridge.StateHolder holder, String address, int caps) {
        holder.begin(address, "Battery fixture", "Test", caps, 0, Controls.VERIF_REAL);
        holder.setConnected(true, null, caps, 0, null);
    }

    private static void checkHotkeyProtocolAndActions() throws Exception {
        String[] expectedKeys = {"Ctrl+Alt+W", "Ctrl+Alt+N", "Ctrl+Alt+A", "Ctrl+Alt+T", "Ctrl+Alt+O"};
        Action[] actions = Action.values();
        assertEquals(expectedKeys.length, actions.length, "Exactly five native actions");
        for (int i = 0; i < actions.length; i++) {
            Action action = actions[i];
            assertEquals(expectedKeys[i], action.shortcut, "Displayed binding for " + action);
            Event ok = WindowsHotkeyManager.parseLine("REG|" + action + "|OK");
            assertTrue(ok.kind == Kind.REG && ok.action == action && ok.registered, "Registration OK for " + action);
            Event busy = WindowsHotkeyManager.parseLine("REG|" + action + "|BUSY");
            assertTrue(busy.kind == Kind.REG && busy.action == action && !busy.registered, "Registration conflict for " + action);
            Event key = WindowsHotkeyManager.parseLine("HOTKEY|" + action);
            assertTrue(key.kind == Kind.HOTKEY && key.action == action, "Native hotkey action " + action);
        }
        for (int available : new int[] {0, 4, 5}) {
            Event ready = WindowsHotkeyManager.parseLine(" READY|" + available + "|5\r\n");
            assertTrue(ready.kind == Kind.READY && ready.available == available && ready.total == 5,
                    "READY with " + available + " usable keys");
        }
        for (String invalid : new String[] {null, "", " ", "UNRECOGNIZED", "REG|TOGGLE_PANEL",
                "REG|TOGGLE_PANEL|NO", "REG|FIND_MY_BUDS|OK", "READY|-1|5", "READY|6|5", "READY|0|0",
                "READY|+4|5", "READY||5", "READY|4|5|", "READY|2147483648|5", "HOTKEY",
                "HOTKEY|", "HOTKEY|FIND_MY_BUDS", "HOTKEY|NOISE_ANC|EXTRA"}) {
            assertEquals(null, WindowsHotkeyManager.parseLine(invalid), "Reject malformed hotkey protocol: " + invalid);
        }
        assertEquals(Controls.MODE_ANC, WindowsHotkeyManager.nextNoiseMode(Controls.MODE_OFF), "Cycle off to ANC");
        assertEquals(Controls.MODE_TRANS, WindowsHotkeyManager.nextNoiseMode(Controls.MODE_ANC), "Cycle ANC to transparency");
        assertEquals(Controls.MODE_OFF, WindowsHotkeyManager.nextNoiseMode(Controls.MODE_TRANS), "Cycle transparency to off");
        assertEquals(Controls.MODE_ANC, WindowsHotkeyManager.nextNoiseMode(-1), "Cycle unknown to ANC");
        assertEquals(Controls.MODE_TRANS, Action.CYCLE_NOISE.noiseMode(Controls.MODE_ANC, Controls.CAP_NOISE), "Cycle action uses reported mode");
        assertEquals(Controls.MODE_ANC, Action.NOISE_ANC.noiseMode(-1, Controls.CAP_NOISE), "Direct ANC action");
        assertEquals(Controls.MODE_TRANS, Action.NOISE_TRANS.noiseMode(-1, Controls.CAP_NOISE), "Direct transparency action");
        assertEquals(Controls.MODE_OFF, Action.NOISE_OFF.noiseMode(-1, Controls.CAP_NOISE), "Direct off action");
        assertEquals(-1, Action.TOGGLE_PANEL.noiseMode(-1, Controls.CAP_NOISE), "Panel action cannot send a noise command");
        checkHotkeyProcessLifecycle();
    }

    private static void checkHotkeyProcessLifecycle() throws Exception {
        MockHotkeyProcess first = new MockHotkeyProcess(true);
        MockHotkeyProcess second = new MockHotkeyProcess(false);
        AtomicInteger starts = new AtomicInteger();
        AtomicInteger overlap = new AtomicInteger();
        BlockingQueue<Runnable> dispatched = new LinkedBlockingQueue<>();
        List<Action> actions = new ArrayList<>();
        WindowsHotkeyManager manager = new WindowsHotkeyManager(() -> {
            if (starts.getAndIncrement() == 0) return first;
            if (first.isAlive()) overlap.incrementAndGet();
            return second;
        }, dispatched::add, actions::add, () -> { });
        try {
            manager.start();
            manager.start();
            first.send("HOTKEY|TOGGLE_PANEL\nREG|TOGGLE_PANEL|OK\nREG|CYCLE_NOISE|BUSY\n"
                    + "REG|NOISE_ANC|OK\nREG|NOISE_TRANS|OK\nREG|NOISE_OFF|OK\nREADY|4|5\n"
                    + "HOTKEY|CYCLE_NOISE\nHOTKEY|TOGGLE_PANEL\n");
            takeCallback(dispatched).run(); // Starting notification
            takeCallback(dispatched).run(); // Ready notification
            takeCallback(dispatched).run(); // First usable hotkey
            assertEquals(List.of(Action.TOGGLE_PANEL), actions, "Only registered keys dispatch after READY");
            assertEquals(1, starts.get(), "Repeated start uses one native process");
            WindowsHotkeyManager.Status status = manager.status();
            assertEquals(WindowsHotkeyManager.Phase.READY, status.phase, "Partial registration remains enabled");
            assertEquals(Set.of(Action.CYCLE_NOISE), status.busy, "Busy key reaches the settings status");
            assertEquals("部分热键被占用（4/5 可用）", new DesktopStrings("zh").hotkeyStatus(status), "Chinese conflict summary");
            assertTrue(new DesktopStrings("en").hotkeyList(status).contains("Ctrl+Alt+N  Cycle noise modes (in use)"),
                    "Settings identify the occupied key");

            first.send("HOTKEY|NOISE_ANC\n");
            Runnable stale = takeCallback(dispatched);
            manager.stop();
            manager.stop();
            stale.run();
            assertEquals(List.of(Action.TOGGLE_PANEL), actions, "An event queued before stop cannot run after stop");
            assertEquals(WindowsHotkeyManager.Phase.DISABLED, manager.status().phase, "Stop updates registration state");
            manager.start();
            StringBuilder busy = new StringBuilder();
            for (Action action : Action.values()) busy.append("REG|").append(action).append("|BUSY\n");
            second.send(busy.append("READY|0|5\nHOTKEY|TOGGLE_PANEL\n").toString());
            takeCallback(dispatched).run(); // Disabled notification
            takeCallback(dispatched).run(); // Starting notification
            takeCallback(dispatched).run(); // Ready notification
            assertEquals(0, overlap.get(), "Rapid restart first releases previous registrations");
            assertEquals(0, manager.status().available, "All-busy helper reports zero active shortcuts");
            assertTrue(new DesktopStrings("en").hotkeyStatus(manager.status()).contains("0/5 available"),
                    "All conflicts are visible to the user");

            manager.shutdown();
            manager.shutdown();
            manager.start();
            assertTrue(manager.awaitShutdown(3, TimeUnit.SECONDS), "Hotkey lifecycle and reader terminate on shutdown");
            assertEquals(2, starts.get(), "A closed manager cannot restart");
            assertEquals("QUIT\n", first.stdin.toString(StandardCharsets.US_ASCII), "Graceful stop writes QUIT");
            assertTrue(first.stdinClosed && !first.forced && !first.isAlive(), "Graceful stop closes stdin and helper exits");
            assertEquals("QUIT\n", second.stdin.toString(StandardCharsets.US_ASCII), "Shutdown requests graceful exit first");
            assertTrue(second.stdinClosed && second.forced && !second.isAlive(), "A stuck helper is forcibly terminated");
        } finally {
            manager.shutdown();
            first.destroy();
            second.destroy();
            manager.awaitShutdown(3, TimeUnit.SECONDS);
        }
    }

    private static Runnable takeCallback(BlockingQueue<Runnable> dispatched) throws InterruptedException {
        Runnable callback = dispatched.poll(3, TimeUnit.SECONDS);
        assertTrue(callback != null, "Hotkey callback dispatched within deadline");
        return callback;
    }

    private static final class MockHotkeyProcess extends Process {
        private final boolean honorsQuit;
        private final CountDownLatch exited = new CountDownLatch(1);
        private final PipedOutputStream events = new PipedOutputStream();
        private final PipedInputStream stdout = new PipedInputStream(events);
        volatile boolean forced;
        volatile boolean stdinClosed;
        final ByteArrayOutputStream stdin = new ByteArrayOutputStream() {
            @Override public void close() {
                stdinClosed = true;
                if (honorsQuit) destroy();
            }
        };

        MockHotkeyProcess(boolean honorsQuit) throws IOException { this.honorsQuit = honorsQuit; }

        void send(String lines) throws IOException {
            events.write(lines.getBytes(StandardCharsets.UTF_8));
            events.flush();
        }

        @Override public OutputStream getOutputStream() { return stdin; }
        @Override public InputStream getInputStream() { return stdout; }
        @Override public InputStream getErrorStream() { return InputStream.nullInputStream(); }
        @Override public int waitFor() throws InterruptedException { exited.await(); return 0; }
        @Override public boolean waitFor(long timeout, TimeUnit unit) { return !isAlive(); }
        @Override public boolean isAlive() { return exited.getCount() != 0; }
        @Override public int exitValue() {
            if (isAlive()) throw new IllegalThreadStateException();
            return 0;
        }
        @Override public void destroy() {
            try { events.close(); } catch (IOException ignored) { }
            exited.countDown();
        }
        @Override public Process destroyForcibly() {
            forced = true;
            destroy();
            return this;
        }
    }

    private static void checkReconnectWatchdogStateMachine() {
        ReconnectWatchdog watchdog = new ReconnectWatchdog(true);
        assertEquals(-1, watchdog.delayMillis(false, ConnectionPhase.DISCONNECTED), "Watchdog requires a known target");
        assertEquals(-1, watchdog.delayMillis(true, ConnectionPhase.CONNECTING), "No overlapping dial while connecting");
        assertEquals(-1, watchdog.delayMillis(true, ConnectionPhase.CONNECTED), "Live session needs no watchdog");
        for (int delay : new int[] {5_000, 10_000, 15_000, 30_000, 30_000, 30_000}) {
            assertEquals(delay, watchdog.delayMillis(true, ConnectionPhase.DISCONNECTED), "Reconnect step " + delay);
            watchdog.probeFailed();
        }
        long revision = watchdog.revision();
        watchdog.connected();
        assertTrue(watchdog.revision() != revision, "Success invalidates a previous in-flight probe");
        assertEquals(5_000, watchdog.delayMillis(true, ConnectionPhase.DISCONNECTED), "Success resets pressure");
        revision = watchdog.revision();
        watchdog.suppressUntilManualConnect();
        assertTrue(watchdog.userDisconnectedManually() && watchdog.revision() != revision, "Manual intent invalidates scan");
        assertEquals(-1, watchdog.delayMillis(true, ConnectionPhase.DISCONNECTED), "Manual disconnect suppresses watch");
        watchdog.connected();
        assertEquals(-1, watchdog.delayMillis(true, ConnectionPhase.DISCONNECTED), "Late success cannot rearm manual suppression");
        watchdog.manualConnect();
        assertTrue(!watchdog.userDisconnectedManually(), "Explicit connect lifts manual suppression");
        assertEquals(5_000, watchdog.delayMillis(true, ConnectionPhase.DISCONNECTED), "Explicit connect resumes at base delay");
        watchdog.probeFailed();
        revision = watchdog.revision();
        watchdog.setEnabled(false);
        assertEquals(-1, watchdog.delayMillis(true, ConnectionPhase.DISCONNECTED), "Disabling cancels the watch immediately");
        assertTrue(watchdog.revision() != revision, "Disabling invalidates a previous in-flight probe");
        watchdog.probeFailed();
        watchdog.manualConnect();
        assertEquals(-1, watchdog.delayMillis(true, ConnectionPhase.DISCONNECTED), "Manual connect respects disabled watch");
        watchdog.setEnabled(true);
        assertEquals(5_000, watchdog.delayMillis(true, ConnectionPhase.DISCONNECTED), "Re-enable starts at the base delay");
        watchdog.suppressUntilManualConnect();
        watchdog.setEnabled(false);
        watchdog.setEnabled(true);
        assertEquals(-1, watchdog.delayMillis(true, ConnectionPhase.DISCONNECTED), "Toggle cannot undo manual disconnect");

        DesktopDriverRegistry registry = new DesktopDriverRegistry();
        BtDevice known = new BtDevice("AA:BB:CC:DD:EE:FF", "Renamed headset", true, true);
        BtDevice offline = new BtDevice(known.mac, known.name, false, true);
        BtDevice onlineHeadset = new BtDevice("AA:BB:CC:DD:EE:10", "vivo TWS Air3 Pro", true, true);
        BtDevice onlinePhone = new BtDevice("AA:BB:CC:DD:EE:11", "iQOO 12", true, true);
        assertEquals(known, registry.findReconnectCandidate(List.of(onlineHeadset, known), known.mac, "sony"),
                "Reconnect prioritizes the remembered live MAC and protocol override");
        assertEquals(onlineHeadset, registry.findReconnectCandidate(List.of(offline, onlinePhone, onlineHeadset), known.mac, "sony"),
                "Reconnect falls back to a strongly matched online headset");
        assertEquals(null, registry.findReconnectCandidate(List.of(offline, onlinePhone), known.mac, "sony"),
                "Never dial the offline target or phone from the watchdog");
        assertEquals(onlineHeadset, registry.findReconnectCandidate(List.of(known, onlineHeadset), known.mac, "auto"),
                "An unidentifiable remembered device does not prevent a compatible fallback");
    }

    private static void checkNewPrefsPersistence() throws IOException {
        Path dir = Files.createTempDirectory("wear-tray-prefs-test-");
        Path file = dir.resolve("desktop.properties");
        try {
            Files.writeString(file, "disclaimer_accepted=true\nlast_mac=AA:BB:CC:DD:EE:FF\n");
            DesktopPrefs prefs = new DesktopPrefs(file);
            assertEquals("headset", prefs.trayIconStyle(), "Existing preferences default to headset icon");
            assertTrue(prefs.lowBatteryAlert(), "Battery warnings default enabled");
            assertTrue(!prefs.globalHotkeys(), "First run does not reserve system hotkeys");
            assertTrue(prefs.autoReconnect(), "Watchdog defaults enabled");
            prefs.setTrayIconStyle("battery");
            prefs.setLowBatteryAlert(false);
            prefs.setGlobalHotkeys(true);
            prefs.setAutoReconnect(false);
            DesktopPrefs loaded = new DesktopPrefs(file);
            assertEquals("battery", loaded.trayIconStyle(), "Battery badge persists");
            assertTrue(!loaded.lowBatteryAlert(), "Disabled warning persists");
            assertTrue(loaded.globalHotkeys(), "Explicit hotkey opt-in persists");
            assertTrue(!loaded.autoReconnect(), "Disabled watchdog persists");
            assertTrue(loaded.disclaimerAccepted(), "Atomic replacements retain older fields");
            assertEquals("AA:BB:CC:DD:EE:FF", loaded.lastMac(), "Remembered target survives settings saves");
            try (Stream<Path> entries = Files.list(dir)) {
                assertEquals(1L, entries.count(), "Atomic preference save leaves no staging files");
            }
            loaded.setTrayIconStyle("unknown");
            loaded.setLowBatteryAlert(true);
            loaded.setGlobalHotkeys(false);
            loaded.setAutoReconnect(true);
            DesktopPrefs restored = new DesktopPrefs(file);
            assertEquals("headset", restored.trayIconStyle(), "Unknown style safely restores headset");
            assertTrue(restored.lowBatteryAlert(), "Re-enabled warning persists");
            assertTrue(!restored.globalHotkeys(), "Disabling hotkeys persists");
            assertTrue(restored.autoReconnect(), "Re-enabled watchdog persists");
            Files.writeString(file, "tray_icon_style=invalid\nlow_battery_alert=invalid\nglobal_hotkeys=invalid\nauto_reconnect=invalid\n");
            DesktopPrefs malformed = new DesktopPrefs(file);
            assertEquals("headset", malformed.trayIconStyle(), "Malformed style uses default");
            assertTrue(malformed.lowBatteryAlert() && !malformed.globalHotkeys() && malformed.autoReconnect(),
                    "Malformed booleans use safe defaults");
        } finally {
            Files.deleteIfExists(file);
            Files.deleteIfExists(dir);
        }
    }

    private static void checkDesktopSessionConcurrencyStress() throws Exception {
        String priorMac = "00:11:22:33:44:55";
        String nextMac = "00:11:22:33:44:66";
        DesktopSession session = new DesktopSession(new DesktopDriverRegistry(), new WindowsBluetoothBridge());
        ExecutorService callers = Executors.newFixedThreadPool(3);
        BlockingQueue<StateSnapshotView> published = new LinkedBlockingQueue<>();
        AtomicInteger staleTelemetry = new AtomicInteger();
        AtomicReference<Throwable> uncaught = new AtomicReference<>();
        Thread.UncaughtExceptionHandler previousHandler = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((thread, failure) -> {
            uncaught.compareAndSet(null, failure);
            if (previousHandler != null) previousHandler.uncaughtException(thread, failure);
        });
        session.addListener(new DesktopSession.SessionListener() {
            @Override public void onStateChanged(StateSnapshotView snapshot) {
                if (snapshot.left == 1) staleTelemetry.incrementAndGet();
                published.add(snapshot);
            }
        });
        try {
            for (int round = 0; round < 25; round++) {
                published.clear();
                GatedRead lateRead = new GatedRead();
                try (StressSocket prior = new StressSocket(); StressSocket next = new StressSocket()) {
                    session.connectWithSockets(priorMac, "OriG in", "nicehck", (service, insecure, channel) -> prior);
                    waitForSnapshot(published, snap -> snap.connected && priorMac.equals(snap.address), round);
                    int priorConnection = session.connectionId();
                    prior.telemetry(42, 77, 61, 0, null);
                    waitForSnapshot(published, snap -> priorMac.equals(snap.address) && snap.left == 42
                            && snap.mode == Controls.MODE_OFF, round);

                    // The old reader is inside read() before cancellation and returns only after the replacement is live.
                    prior.telemetry(1, 2, 3, 1, lateRead);
                    assertTrue(lateRead.reading.await(3, TimeUnit.SECONDS), "Old RFCOMM read is in flight, round " + round);

                    CountDownLatch go = new CountDownLatch(1);
                    Future<?> telemetry = callers.submit(() -> {
                        awaitStorm(go);
                        for (int i = 0; i < 12; i++) {
                            session.refresh();
                            session.setNoiseMode(i % 3);
                            session.snapshot();
                        }
                    });
                    Future<?> disconnects = callers.submit(() -> {
                        awaitStorm(go);
                        for (int i = 0; i < 6; i++) session.disconnect();
                    });
                    Future<?> contenders = callers.submit(() -> {
                        awaitStorm(go);
                        for (int i = 0; i < 6; i++) {
                            session.connectWithSockets(priorMac, "OriG in", "nicehck",
                                    (service, insecure, channel) -> new StressSocket());
                        }
                    });
                    go.countDown();
                    telemetry.get(3, TimeUnit.SECONDS);
                    disconnects.get(3, TimeUnit.SECONDS);
                    contenders.get(3, TimeUnit.SECONDS);

                    session.connectWithSockets(nextMac, "OriG in", "nicehck", (service, insecure, channel) -> next);
                    StateSnapshotView replacement = waitForSnapshot(published,
                            snap -> snap.connected && nextMac.equals(snap.address), round);
                    assertEquals(-1, replacement.left, "Replacement starts with unknown battery, round " + round);
                    assertEquals(-1, replacement.mode, "Replacement starts with unknown noise, round " + round);
                    int connectedGeneration = session.connectionId();
                    session.applyNoiseHotkey(Action.NOISE_TRANS, connectedGeneration);
                    int nextLevel = 80 + round % 10;
                    next.telemetry(nextLevel, 90, 50, 0, null);
                    waitForSnapshot(published, snap -> nextMac.equals(snap.address) && snap.left == nextLevel
                            && snap.mode == Controls.MODE_OFF, round);

                    lateRead.release.countDown();
                    lateRead.reader.join(3_000);
                    assertTrue(!lateRead.reader.isAlive(), "Superseded RFCOMM reader terminates, round " + round);
                    assertEquals(1, lateRead.delivered.get(), "Late old bytes were returned by the fake socket, round " + round);
                    assertEquals(0, staleTelemetry.get(), "The late old battery never reaches a session snapshot, round " + round);
                    assertEquals(nextMac, session.snapshot().address, "Winning address retained, round " + round);
                    assertEquals(nextLevel, session.snapshot().left, "Winning battery retained, round " + round);
                    assertEquals(Controls.MODE_OFF, session.snapshot().mode, "Winning noise retained, round " + round);

                    session.applyNoiseHotkey(Action.NOISE_OFF, priorConnection);
                    session.applyNoiseHotkey(Action.CYCLE_NOISE, connectedGeneration);
                    assertEquals(2, next.noiseWrites.poll(3, TimeUnit.SECONDS), "Live hotkey cycles from confirmed OFF to ANC");
                    assertEquals(null, next.noiseWrites.poll(), "Stale and unsupported hotkeys write no commands");

                    session.disconnect();
                    waitForSnapshot(published, snap -> !snap.connected && nextMac.equals(snap.address), round);
                    assertEquals(ConnectionPhase.DISCONNECTED, session.phase(), "Storm converges to disconnected, round " + round);
                } finally {
                    lateRead.release.countDown();
                }
            }
        } finally {
            callers.shutdownNow();
            session.shutdown();
            try {
                assertTrue(callers.awaitTermination(3, TimeUnit.SECONDS), "Storm caller threads terminate");
                assertTrue(session.awaitShutdown(3, TimeUnit.SECONDS), "Storm protocol actor terminates");
            } finally {
                Thread.setDefaultUncaughtExceptionHandler(previousHandler);
            }
        }
        assertEquals(null, uncaught.get(), "No uncaught exceptions during 25 concurrent reconnect rounds");
    }

    private static void awaitStorm(CountDownLatch go) {
        try {
            if (!go.await(3, TimeUnit.SECONDS)) throw new AssertionError("Concurrent callers did not reach the barrier");
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError(interrupted);
        }
    }

    private static StateSnapshotView waitForSnapshot(BlockingQueue<StateSnapshotView> published,
                                                      Predicate<StateSnapshotView> matches, int round) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        StateSnapshotView next;
        while ((next = published.poll(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) != null) {
            if (matches.test(next)) return next;
        }
        throw new AssertionError("Desktop session missed a state transition, round " + round);
    }

    private static final class GatedRead {
        final CountDownLatch reading = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicInteger delivered = new AtomicInteger();
        volatile Thread reader;
    }

    private static final class StressSocket implements DesktopCoreBridge.Socket {
        private static final Frame EOF = new Frame(new byte[0], null);
        private final BlockingQueue<Frame> frames = new LinkedBlockingQueue<>();
        final BlockingQueue<Integer> noiseWrites = new LinkedBlockingQueue<>();
        private final InputStream in = new InputStream() {
            @Override public int read() throws IOException {
                byte[] single = new byte[1];
                return read(single, 0, 1) < 0 ? -1 : single[0] & 0xff;
            }

            @Override public int read(byte[] data, int offset, int length) throws IOException {
                Frame frame;
                try {
                    frame = frames.take();
                } catch (InterruptedException closed) {
                    Thread.currentThread().interrupt();
                    return -1;
                }
                if (frame == EOF) return -1;
                if (frame.gate != null) waitForRelease(frame.gate);
                if (length < frame.bytes.length) throw new IOException("Stress frame exceeds reader buffer");
                System.arraycopy(frame.bytes, 0, data, offset, frame.bytes.length);
                if (frame.gate != null) frame.gate.delivered.incrementAndGet();
                return frame.bytes.length;
            }
        };
        private final OutputStream out = new OutputStream() {
            @Override public void write(int value) { }
            @Override public void write(byte[] data, int offset, int length) {
                if (length == 8 && data[offset] == 0x4e && data[offset + 4] == 0x01 && data[offset + 5] == 0x02) {
                    noiseWrites.add(data[offset + 6] & 0xff);
                }
            }
        };

        void telemetry(int left, int right, int box, int noise, GatedRead gate) {
            frames.add(new Frame(new byte[] {0x4e, 6, 0, 0, 5, 0, (byte) left, (byte) right, (byte) box,
                    0x4e, 4, 0, 0, 1, 1, (byte) noise}, gate));
        }

        private static void waitForRelease(GatedRead gate) throws IOException {
            gate.reader = Thread.currentThread();
            gate.reading.countDown();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (true) {
                try {
                    if (!gate.release.await(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS)) {
                        throw new IOException("Test did not release the late RFCOMM frame");
                    }
                    return;
                } catch (InterruptedException closed) {
                    // Simulate bytes already in a native read when the old socket is closed.
                }
            }
        }

        @Override public void connect() { }
        @Override public InputStream input() { return in; }
        @Override public OutputStream output() { return out; }
        @Override public void close() { frames.offer(EOF); }

        private static final class Frame {
            final byte[] bytes;
            final GatedRead gate;
            Frame(byte[] bytes, GatedRead gate) { this.bytes = bytes; this.gate = gate; }
        }
    }
}
