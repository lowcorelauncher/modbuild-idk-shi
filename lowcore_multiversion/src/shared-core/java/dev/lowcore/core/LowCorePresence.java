package dev.lowcore.core;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.HttpURLConnection;
import java.net.MulticastSocket;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Zero-lag multiplayer LowCore player & PRO badge discovery engine.
 * Lets all LowCore users automatically see the LowCore icon (and Golden PRO emblem)
 * next to each other's nametags and in the Tab player list without requiring a server plugin.
 *
 * Sync transports (all run asynchronously off the render thread):
 *  1. Global HTTPS Presence API (-Dlowcore.presence.url / LOWCORE_PRESENCE_URL)
 *  2. Global Firebase Firestore REST Sync (-Dlowcore.presence.firebase / LOWCORE_PRESENCE_FIREBASE)
 *  3. Zero-config LAN / VPN UDP Multicast & Broadcast Peer Discovery (224.0.2.60:4447)
 */
public final class LowCorePresence {
    public static final int STYLE_AUTO = 0;       // Gold PRO if pro, Classic White if free
    public static final int STYLE_WHITE = 1;
    public static final int STYLE_CRIMSON = 2;
    public static final int STYLE_CHROMA = 3;     // PRO only
    public static final int STYLE_TEXT_ONLY = 4;

    public static final class PeerBadge {
        public final String uuidNoDash;
        public final String username;
        public final boolean premium;
        public final int style;
        public final int colorRgb;
        public final String customTag;
        public final long expiresAtMs;

        public PeerBadge(String uuidNoDash, String username, boolean premium, int style,
                         int colorRgb, String customTag, long expiresAtMs) {
            this.uuidNoDash = uuidNoDash == null ? "" : uuidNoDash;
            this.username = username == null ? "" : username;
            this.premium = premium;
            this.style = style;
            this.colorRgb = colorRgb & 0xFFFFFF;
            this.customTag = customTag == null ? "" : customTag;
            this.expiresAtMs = expiresAtMs;
        }
    }

    private static final String DEFAULT_PRESENCE_API_URL = "https://gcdlsirgscdiawtzqvzz.supabase.co/functions/v1/presence";
    private static final String LAN_GROUP = "224.0.2.60";
    private static final int LAN_PORT = 4447;
    private static final long PEER_TTL_MS = 150_000L;
    private static final long HEARTBEAT_INTERVAL_MS = 35_000L;
    private static final long REMOTE_POLL_INTERVAL_MS = 20_000L;
    private static final long LAN_BEACON_INTERVAL_MS = 7_500L;

    private static final ConcurrentHashMap<UUID, PeerBadge> BY_RAW_UUID = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, PeerBadge> BY_UUID = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, PeerBadge> BY_NAME = new ConcurrentHashMap<>();
    private static final Set<String> REMOTE_API_UUIDS = ConcurrentHashMap.newKeySet();
    private static final Set<String> TRACKED_UUIDS = ConcurrentHashMap.newKeySet();
    private static final Set<String> TRACKED_NAMES = ConcurrentHashMap.newKeySet();

    private static final AtomicBoolean STARTED = new AtomicBoolean(false);
    private static volatile boolean stopping = false;
    private static ScheduledExecutorService scheduler;
    private static Thread lanListenerThread;

    private static volatile UUID selfRawUuid = null;
    private static volatile PeerBadge selfBadge = null;
    private static volatile boolean hasRemotePeers = false;
    private static volatile boolean hasNameOnlyRemotePeers = false;

    private static volatile String selfUuidNoDash = "";
    private static volatile String selfName = "";
    private static volatile boolean selfPremium = false;
    private static volatile int selfStyle = STYLE_AUTO;
    private static volatile int selfColor = 0xFFFF6B35;
    private static volatile String selfTag = "LOWCORE";
    private static volatile String currentServerKey = "local";
    private static volatile boolean inMultiplayer = false;

    private static volatile long lastHeartbeatMs = 0L;
    private static volatile long lastRemotePollMs = 0L;
    private static volatile long lastLanBeaconMs = 0L;
    private static volatile int lastPeerCountSnapshot = -1;
    private static volatile InetAddress cachedLanGroup;
    private static volatile InetAddress cachedBroadcast;

    private static final String PRESENCE_API_URL = resolvePresenceApiUrl();
    private static final String FIREBASE_PROJECT_ID = readSetting("LOWCORE_PRESENCE_FIREBASE", "lowcore.presence.firebase");
    private static final String FIREBASE_COLLECTION = "lowcore_presence";

    private static final Pattern JSON_DOC_PATTERN = Pattern.compile("\"fields\"\\s*:\\s*\\{(.*?)\\}\\s*,\\s*\"createTime\"", Pattern.DOTALL);
    private static final Pattern JSON_OBJ_PATTERN = Pattern.compile("\\{[^{}]*\"uuid\"[^{}]*\\}");
    private static final Pattern JSON_PLAYERS_ARRAY_PATTERN = Pattern.compile("\"players\"\\s*:\\s*\\[(.*?)\\]", Pattern.DOTALL);

    private LowCorePresence() {
    }

    private static String resolvePresenceApiUrl() {
        String configured = readSetting("LOWCORE_PRESENCE_URL", "lowcore.presence.url");
        if (!configured.isEmpty()) {
            return configured;
        }
        return DEFAULT_PRESENCE_API_URL;
    }

    private static String readSetting(String envKey, String propKey) {
        String v = System.getProperty(propKey);
        if (v == null || v.isBlank()) v = System.getenv(envKey);
        return v == null ? "" : v.trim();
    }

    public static String normalizeUuid(UUID uuid) {
        if (uuid == null) return "";
        return uuid.toString().replace("-", "").toLowerCase(Locale.ROOT);
    }

    public static String normalizeUuid(String raw) {
        if (raw == null) return "";
        return raw.replace("-", "").trim().toLowerCase(Locale.ROOT);
    }

    private static UUID parseUuidNoDash(String noDash) {
        if (noDash == null || noDash.length() != 32) return null;
        try {
            long msb = Long.parseUnsignedLong(noDash.substring(0, 16), 16);
            long lsb = Long.parseUnsignedLong(noDash.substring(16, 32), 16);
            return new UUID(msb, lsb);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static volatile java.lang.reflect.Method cachedProfileIdMethod;
    private static volatile java.lang.reflect.Method cachedProfileNameMethod;
    private static volatile Class<?> cachedProfileClass;

    public static UUID profileUuid(Object profile) {
        if (profile == null) return null;
        try {
            Class<?> cls = profile.getClass();
            if (cls != cachedProfileClass) {
                resolveProfileMethods(cls);
            }
            java.lang.reflect.Method m = cachedProfileIdMethod;
            if (m != null) {
                Object res = m.invoke(profile);
                if (res instanceof UUID u) return u;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    public static String profileName(Object profile) {
        if (profile == null) return "";
        try {
            Class<?> cls = profile.getClass();
            if (cls != cachedProfileClass) {
                resolveProfileMethods(cls);
            }
            java.lang.reflect.Method m = cachedProfileNameMethod;
            if (m != null) {
                Object res = m.invoke(profile);
                if (res instanceof String s) return s;
            }
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static synchronized void resolveProfileMethods(Class<?> cls) {
        if (cls == cachedProfileClass) return;
        java.lang.reflect.Method idM = null;
        java.lang.reflect.Method nameM = null;
        try { idM = cls.getMethod("id"); } catch (Throwable ignored) {}
        if (idM == null) {
            try { idM = cls.getMethod("getId"); } catch (Throwable ignored) {}
        }
        try { nameM = cls.getMethod("name"); } catch (Throwable ignored) {}
        if (nameM == null) {
            try { nameM = cls.getMethod("getName"); } catch (Throwable ignored) {}
        }
        cachedProfileIdMethod = idM;
        cachedProfileNameMethod = nameM;
        cachedProfileClass = cls;
    }

    public static int styleFromLabel(String mode) {
        if (mode == null) return STYLE_AUTO;
        String m = mode.toLowerCase(Locale.ROOT);
        if (m.contains("chroma")) return STYLE_CHROMA;
        if (m.contains("crimson") || m.contains("red")) return STYLE_CRIMSON;
        if (m.contains("white") || m.contains("classic")) return STYLE_WHITE;
        if (m.contains("text")) return STYLE_TEXT_ONLY;
        return STYLE_AUTO;
    }

    private static String normalizeName(String name) {
        if (name == null) return "";
        return name.trim().toLowerCase(Locale.ROOT);
    }

    public static void start() {
        if (!STARTED.compareAndSet(false, true)) return;
        stopping = false;
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "LowCore-Presence");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY + 1);
            return t;
        });
        scheduler.scheduleWithFixedDelay(LowCorePresence::backgroundTick, 2L, 4L, TimeUnit.SECONDS);

        lanListenerThread = new Thread(LowCorePresence::runLanListener, "LowCore-Presence-LAN");
        lanListenerThread.setDaemon(true);
        lanListenerThread.setPriority(Thread.MIN_PRIORITY + 1);
        lanListenerThread.start();
    }

    public static void onDisconnect() {
        boolean wasMp = inMultiplayer;
        inMultiplayer = false;
        currentServerKey = "local";
        lastHeartbeatMs = 0L;
        lastRemotePollMs = 0L;
        lastPeerCountSnapshot = -1;
        clearRemoteApiPeers();

        String wireUuid = formatWireUuid(selfRawUuid, selfUuidNoDash);
        if (wasMp && !PRESENCE_API_URL.isEmpty() && !wireUuid.isEmpty()) {
            final String payload = "{\"uuid\":\"" + escapeJson(wireUuid) + "\",\"online\":false}";
            ScheduledExecutorService exec = scheduler;
            if (exec != null && !exec.isShutdown() && !stopping) {
                try {
                    exec.execute(() -> httpRequest(PRESENCE_API_URL, "POST", payload));
                    return;
                } catch (Throwable ignored) {
                }
            }
            sendOfflineBestEffort(payload);
        }
    }

    public static void shutdown() {
        boolean wasMp = inMultiplayer;
        inMultiplayer = false;
        stopping = true;
        String wireUuid = formatWireUuid(selfRawUuid, selfUuidNoDash);
        if (wasMp && !PRESENCE_API_URL.isEmpty() && !wireUuid.isEmpty()) {
            sendOfflineBestEffort("{\"uuid\":\"" + escapeJson(wireUuid) + "\",\"online\":false}");
        }
        try {
            if (scheduler != null) {
                scheduler.shutdownNow();
            }
        } catch (Throwable ignored) {
        }
    }

    private static void sendOfflineBestEffort(String payload) {
        try {
            Thread t = new Thread(() -> httpRequest(PRESENCE_API_URL, "POST", payload, 1500, 1500), "LowCore-Presence-Off");
            t.setDaemon(true);
            t.start();
        } catch (Throwable ignored) {
        }
    }

    private static void clearRemoteApiPeers() {
        if (REMOTE_API_UUIDS.isEmpty()) return;
        String su = selfUuidNoDash;
        for (String u : REMOTE_API_UUIDS) {
            if (u != null && !u.equals(su)) {
                PeerBadge removed = BY_UUID.remove(u);
                if (removed != null && !removed.username.isEmpty()) {
                    BY_NAME.remove(normalizeName(removed.username));
                }
                UUID parsed = parseUuidNoDash(u);
                if (parsed != null) {
                    BY_RAW_UUID.remove(parsed);
                }
            }
        }
        REMOTE_API_UUIDS.clear();
        pruneExpired();
    }

    /**
     * Lightweight O(1) main-thread state sync with zero reflection or Tab-list iteration.
     */
    public static void updateClientStateFast(
            UUID playerUuid,
            String playerName,
            String serverKey,
            int styleMode,
            int customColor,
            String customTag,
            int onlinePlayerCount
    ) {
        if (!STARTED.get()) start();

        String normUuid = (playerUuid != null && playerUuid.equals(selfRawUuid))
                ? selfUuidNoDash
                : normalizeUuid(playerUuid);
        String cleanName = playerName == null ? "" : playerName.trim();
        boolean pro = LauncherGuard.isPremiumForPlayer(cleanName);
        int effectiveStyle = (!pro && styleMode == STYLE_CHROMA) ? STYLE_AUTO : styleMode;
        String cleanTag = safeTag(customTag);
        int rgb = customColor & 0xFFFFFF;

        boolean changed = !normUuid.equals(selfUuidNoDash)
                || !cleanName.equals(selfName)
                || pro != selfPremium
                || effectiveStyle != selfStyle
                || rgb != selfColor
                || !cleanTag.equals(selfTag);

        String nextServerKey = (serverKey != null && !serverKey.isBlank()) ? sanitizeServerKey(serverKey) : "local";
        boolean nextMp = !"singleplayer".equalsIgnoreCase(nextServerKey) && !"local".equalsIgnoreCase(nextServerKey);
        boolean enteredMp = nextMp && !inMultiplayer;

        selfRawUuid = playerUuid;
        selfUuidNoDash = normUuid;
        selfName = cleanName;
        selfPremium = pro;
        selfStyle = effectiveStyle;
        selfColor = rgb;
        selfTag = cleanTag;
        currentServerKey = nextServerKey;
        inMultiplayer = nextMp;

        if (!normUuid.isEmpty() || !cleanName.isEmpty()) {
            PeerBadge sb = new PeerBadge(
                    normUuid,
                    cleanName,
                    pro,
                    effectiveStyle,
                    rgb,
                    cleanTag,
                    System.currentTimeMillis() + PEER_TTL_MS
            );
            selfBadge = sb;
            registerPeer(sb, playerUuid, true);
        }

        if (changed || enteredMp) {
            lastHeartbeatMs = 0L;
            lastLanBeaconMs = 0L;
            if (enteredMp) {
                lastRemotePollMs = 0L;
            }
        }
        if (hasGlobalSyncConfigured() && onlinePlayerCount != lastPeerCountSnapshot) {
            lastPeerCountSnapshot = onlinePlayerCount;
            long now = System.currentTimeMillis();
            if (now - lastRemotePollMs > 4_000L) {
                lastRemotePollMs = now - REMOTE_POLL_INTERVAL_MS + 1_500L;
            }
        }
    }

    /**
     * Compatibility overload delegating to the zero-allocation fast path.
     */
    public static void updateClientState(
            UUID playerUuid,
            String playerName,
            String serverKey,
            int styleMode,
            int customColor,
            String customTag,
            Collection<UUID> onlineUuids,
            Collection<String> onlineNames
    ) {
        int count = onlineNames != null ? onlineNames.size() : (onlineUuids != null ? onlineUuids.size() : 0);
        updateClientStateFast(playerUuid, playerName, serverKey, styleMode, customColor, customTag, count);
    }

    /**
     * Zero-allocation O(1) hot-path lookup used every frame by NameTagMixin & TabListMixin.
     * Avoids uuid.toString()/replace()/toLowerCase() entirely during combat rendering.
     */
    public static PeerBadge getPeer(UUID uuid, String name) {
        if (!hasRemotePeers) {
            UUID selfU = selfRawUuid;
            PeerBadge sb = selfBadge;
            if (sb != null && uuid != null && uuid.equals(selfU)) {
                return sb;
            }
            if (sb != null && name != null && !name.isEmpty() && name.equalsIgnoreCase(selfName)) {
                return sb;
            }
            return null;
        }

        long now = System.currentTimeMillis();
        if (uuid != null) {
            PeerBadge b = BY_RAW_UUID.get(uuid);
            if (b != null) {
                if (b.expiresAtMs >= now) return b;
                BY_RAW_UUID.remove(uuid);
                BY_UUID.remove(b.uuidNoDash);
            }
            if (!hasNameOnlyRemotePeers) {
                return null;
            }
        }
        if (name != null && !name.isEmpty()) {
            String key = normalizeName(name);
            PeerBadge b = BY_NAME.get(key);
            if (b != null) {
                if (b.expiresAtMs >= now) return b;
                BY_NAME.remove(key);
            }
        }
        return null;
    }

    public static boolean isLowCorePlayer(UUID uuid, String name) {
        return getPeer(uuid, name) != null;
    }

    public static int knownPeerCount() {
        return Math.max(BY_UUID.size(), BY_NAME.size());
    }

    public static boolean hasGlobalSyncConfigured() {
        return !PRESENCE_API_URL.isEmpty() || !FIREBASE_PROJECT_ID.isEmpty();
    }

    private static void registerPeer(PeerBadge badge) {
        registerPeer(badge, null, false);
    }

    private static void registerPeer(PeerBadge badge, UUID knownUuid, boolean isSelfEntry) {
        if (badge == null) return;
        UUID parsedUuid = knownUuid != null ? knownUuid : parseUuidNoDash(badge.uuidNoDash);
        if (parsedUuid != null) {
            BY_RAW_UUID.put(parsedUuid, badge);
        }
        if (!badge.uuidNoDash.isEmpty()) {
            BY_UUID.put(badge.uuidNoDash, badge);
        }
        String normName = normalizeName(badge.username);
        if (!normName.isEmpty()) {
            BY_NAME.put(normName, badge);
        }
        if (!isSelfEntry) {
            boolean matchesSelf = (!badge.uuidNoDash.isEmpty() && badge.uuidNoDash.equals(selfUuidNoDash))
                    || (!normName.isEmpty() && normName.equalsIgnoreCase(selfName));
            if (!matchesSelf) {
                hasRemotePeers = true;
                if (parsedUuid == null) {
                    hasNameOnlyRemotePeers = true;
                }
            }
        }
    }

    private static void pruneExpired() {
        long now = System.currentTimeMillis();
        BY_RAW_UUID.entrySet().removeIf(e -> e.getValue().expiresAtMs < now);
        BY_UUID.entrySet().removeIf(e -> e.getValue().expiresAtMs < now);
        BY_NAME.entrySet().removeIf(e -> e.getValue().expiresAtMs < now);

        boolean anyRemote = false;
        boolean anyNameOnly = false;
        String su = selfUuidNoDash;
        String sn = normalizeName(selfName);
        for (PeerBadge b : BY_UUID.values()) {
            if (!b.uuidNoDash.equals(su)) {
                anyRemote = true;
                if (parseUuidNoDash(b.uuidNoDash) == null) anyNameOnly = true;
            }
        }
        if (!anyRemote || !anyNameOnly) {
            for (PeerBadge b : BY_NAME.values()) {
                String bn = normalizeName(b.username);
                if (!bn.equals(sn) && (b.uuidNoDash.isEmpty() || !b.uuidNoDash.equals(su))) {
                    anyRemote = true;
                    if (b.uuidNoDash.isEmpty() || parseUuidNoDash(b.uuidNoDash) == null) {
                        anyNameOnly = true;
                    }
                }
            }
        }
        hasRemotePeers = anyRemote;
        hasNameOnlyRemotePeers = anyNameOnly;
    }

    private static void backgroundTick() {
        if (stopping) return;
        try {
            pruneExpired();
            String su = selfUuidNoDash;
            String sn = selfName;
            if (su.isEmpty() && sn.isEmpty()) return;

            long now = System.currentTimeMillis();

            // Keep self fresh in local cache
            PeerBadge sb = new PeerBadge(su, sn, selfPremium, selfStyle, selfColor, selfTag, now + PEER_TTL_MS);
            selfBadge = sb;
            registerPeer(sb, selfRawUuid, true);

            // 1. LAN / VPN UDP multicast + broadcast beacon
            if (now - lastLanBeaconMs >= LAN_BEACON_INTERVAL_MS) {
                lastLanBeaconMs = now;
                sendLanBeacon();
            }

            // 2. Global HTTPS / Firebase Presence sync (multiplayer only)
            if (inMultiplayer && hasGlobalSyncConfigured()) {
                if (now - lastHeartbeatMs >= HEARTBEAT_INTERVAL_MS) {
                    lastHeartbeatMs = now;
                    pushRemoteHeartbeat();
                }
                if (now - lastRemotePollMs >= REMOTE_POLL_INTERVAL_MS) {
                    lastRemotePollMs = now;
                    pollRemotePeers();
                }
            }
        } catch (Throwable ignored) {
        }
    }

    // -------------------------------------------------------------------------
    // TRANSPORT 1: LAN / VPN Zero-Config UDP Discovery
    // -------------------------------------------------------------------------
    private static void sendLanBeacon() {
        String payload = "LC2|" + selfUuidNoDash + "|" + sanitizeField(selfName) + "|"
                + (selfPremium ? "1" : "0") + "|" + selfStyle + "|"
                + Integer.toHexString(selfColor & 0xFFFFFF) + "|" + sanitizeField(selfTag);
        byte[] data = payload.getBytes(StandardCharsets.UTF_8);
        try (DatagramSocket sock = new DatagramSocket()) {
            sock.setBroadcast(true);
            try {
                InetAddress group = cachedLanGroup;
                if (group == null) {
                    group = InetAddress.getByName(LAN_GROUP);
                    cachedLanGroup = group;
                }
                sock.send(new DatagramPacket(data, data.length, group, LAN_PORT));
            } catch (Throwable ignored) {
            }
            try {
                InetAddress bcast = cachedBroadcast;
                if (bcast == null) {
                    bcast = InetAddress.getByName("255.255.255.255");
                    cachedBroadcast = bcast;
                }
                sock.send(new DatagramPacket(data, data.length, bcast, LAN_PORT));
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
    }

    private static void runLanListener() {
        MulticastSocket sock = null;
        try {
            sock = new MulticastSocket(null);
            sock.setReuseAddress(true);
            sock.bind(new InetSocketAddress(LAN_PORT));
            sock.setSoTimeout(3000);
            try {
                InetAddress group = InetAddress.getByName(LAN_GROUP);
                sock.joinGroup(group);
            } catch (Throwable ignored) {
            }

            byte[] buf = new byte[512];
            while (!stopping) {
                try {
                    DatagramPacket pkt = new DatagramPacket(buf, buf.length);
                    sock.receive(pkt);
                    String msg = new String(pkt.getData(), pkt.getOffset(), pkt.getLength(), StandardCharsets.UTF_8).trim();
                    parseLanPacket(msg);
                } catch (java.net.SocketTimeoutException ignored) {
                } catch (Throwable ignored) {
                    if (stopping) break;
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (sock != null) {
                try {
                    sock.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private static void parseLanPacket(String msg) {
        if (msg == null || !msg.startsWith("LC2|")) return;
        String[] parts = msg.split("\\|", -1);
        if (parts.length < 7) return;
        String uuid = normalizeUuid(parts[1]);
        String name = parts[2].trim();
        if (uuid.isEmpty() && name.isEmpty()) return;
        boolean pro = "1".equals(parts[3]);
        int style = parseIntSafe(parts[4], STYLE_AUTO);
        int color = parseHexSafe(parts[5], 0xFFFF6B35);
        String tag = safeTag(parts[6]);
        registerPeer(new PeerBadge(uuid, name, pro, style, color, tag, System.currentTimeMillis() + PEER_TTL_MS));
    }

    // -------------------------------------------------------------------------
    // TRANSPORT 2: Global HTTPS / Firebase Firestore REST Presence Sync
    // -------------------------------------------------------------------------
    private static String formatWireUuid(UUID raw, String noDash) {
        if (raw != null) {
            return raw.toString().toLowerCase(Locale.ROOT);
        }
        String clean = normalizeUuid(noDash);
        if (clean.length() == 32) {
            return clean.substring(0, 8) + "-" + clean.substring(8, 12) + "-"
                    + clean.substring(12, 16) + "-" + clean.substring(16, 20) + "-"
                    + clean.substring(20, 32);
        }
        return clean;
    }

    private static void pushRemoteHeartbeat() {
        long nowSec = System.currentTimeMillis() / 1000L;
        String docKey = !selfUuidNoDash.isEmpty() ? selfUuidNoDash : ("n_" + normalizeName(selfName));
        if (docKey.isEmpty()) return;

        if (!PRESENCE_API_URL.isEmpty()) {
            String wireUuid = formatWireUuid(selfRawUuid, selfUuidNoDash);
            if (wireUuid.isEmpty()) return;
            String json = "{\"uuid\":\"" + escapeJson(wireUuid)
                    + "\",\"is_pro\":" + selfPremium
                    + ",\"online\":true}";
            httpRequest(PRESENCE_API_URL, "POST", json);
            return;
        }

        if (!FIREBASE_PROJECT_ID.isEmpty()) {
            String url = "https://firestore.googleapis.com/v1/projects/" + FIREBASE_PROJECT_ID
                    + "/databases/(default)/documents/" + FIREBASE_COLLECTION + "/" + docKey;
            String json = "{\"fields\":{"
                    + "\"uuid\":{\"stringValue\":\"" + escapeJson(selfUuidNoDash) + "\"},"
                    + "\"name\":{\"stringValue\":\"" + escapeJson(selfName) + "\"},"
                    + "\"pro\":{\"booleanValue\":" + selfPremium + "},"
                    + "\"style\":{\"integerValue\":\"" + selfStyle + "\"},"
                    + "\"color\":{\"integerValue\":\"" + (selfColor & 0xFFFFFF) + "\"},"
                    + "\"tag\":{\"stringValue\":\"" + escapeJson(selfTag) + "\"},"
                    + "\"server\":{\"stringValue\":\"" + escapeJson(currentServerKey) + "\"},"
                    + "\"ts\":{\"integerValue\":\"" + nowSec + "\"}"
                    + "}}";
            httpRequest(url, "PATCH", json);
        }
    }

    private static void pollRemotePeers() {
        long nowMs = System.currentTimeMillis();
        long cutoffSec = (nowMs / 1000L) - 160L;

        if (!PRESENCE_API_URL.isEmpty()) {
            String body = httpRequest(PRESENCE_API_URL, "GET", null);
            if (body != null && !body.isEmpty()) {
                Matcher playersMatcher = JSON_PLAYERS_ARRAY_PATTERN.matcher(body);
                boolean hasPlayersArray = playersMatcher.find();
                String scanTarget = hasPlayersArray ? playersMatcher.group(1) : body;

                Set<String> seenRemoteUuids = new HashSet<>();
                Matcher m = JSON_OBJ_PATTERN.matcher(scanTarget);
                while (m.find()) {
                    String obj = m.group();
                    if (obj.contains("\"online\"") && !extractJsonBool(obj, "online")) {
                        continue;
                    }
                    String uuid = normalizeUuid(extractJsonString(obj, "uuid"));
                    String name = extractJsonString(obj, "name");
                    if (uuid.isEmpty() && name.isEmpty()) continue;
                    if (obj.contains("\"ts\"")) {
                        long ts = extractJsonLong(obj, "ts", nowMs / 1000L);
                        if (ts > 0L && ts < cutoffSec) continue;
                    }
                    boolean pro = obj.contains("\"is_pro\"")
                            ? extractJsonBool(obj, "is_pro")
                            : extractJsonBool(obj, "pro");
                    int style = (int) extractJsonLong(obj, "style", STYLE_AUTO);
                    int color = (int) extractJsonLong(obj, "color", 0xFFFF6B35);
                    String tag = safeTag(extractJsonString(obj, "tag"));
                    boolean isSelf = !uuid.isEmpty() && uuid.equals(selfUuidNoDash);
                    if (isSelf) continue;
                    registerPeer(new PeerBadge(uuid, name, pro, style, color, tag, nowMs + PEER_TTL_MS), null, false);
                    if (!uuid.isEmpty()) {
                        seenRemoteUuids.add(uuid);
                    }
                }

                if (hasPlayersArray) {
                    for (String prev : REMOTE_API_UUIDS) {
                        if (!seenRemoteUuids.contains(prev) && !prev.equals(selfUuidNoDash)) {
                            PeerBadge removed = BY_UUID.remove(prev);
                            if (removed != null && !removed.username.isEmpty()) {
                                BY_NAME.remove(normalizeName(removed.username));
                            }
                            UUID parsed = parseUuidNoDash(prev);
                            if (parsed != null) {
                                BY_RAW_UUID.remove(parsed);
                            }
                        }
                    }
                    REMOTE_API_UUIDS.clear();
                    REMOTE_API_UUIDS.addAll(seenRemoteUuids);
                    pruneExpired();
                }
            }
            return;
        }

        if (!FIREBASE_PROJECT_ID.isEmpty()) {
            String url = "https://firestore.googleapis.com/v1/projects/" + FIREBASE_PROJECT_ID
                    + "/databases/(default)/documents/" + FIREBASE_COLLECTION + "?pageSize=200";
            String body = httpRequest(url, "GET", null);
            if (body != null && !body.isEmpty()) {
                Matcher m = JSON_DOC_PATTERN.matcher(body);
                while (m.find()) {
                    String fields = m.group(1);
                    String uuid = normalizeUuid(extractFirestoreString(fields, "uuid"));
                    String name = extractFirestoreString(fields, "name");
                    long ts = extractFirestoreLong(fields, "ts", 0L);
                    if ((uuid.isEmpty() && name.isEmpty()) || ts < cutoffSec) continue;
                    boolean pro = extractFirestoreBool(fields, "pro");
                    int style = (int) extractFirestoreLong(fields, "style", STYLE_AUTO);
                    int color = (int) extractFirestoreLong(fields, "color", 0xFFFF6B35);
                    String tag = safeTag(extractFirestoreString(fields, "tag"));
                    registerPeer(new PeerBadge(uuid, name, pro, style, color, tag, nowMs + PEER_TTL_MS));
                }
            }
        }
    }

    private static String httpRequest(String rawUrl, String method, String jsonBody) {
        return httpRequest(rawUrl, method, jsonBody, 3000, 4000);
    }

    private static String httpRequest(String rawUrl, String method, String jsonBody, int connectTimeoutMs, int readTimeoutMs) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) URI.create(rawUrl).toURL().openConnection();
            conn.setConnectTimeout(connectTimeoutMs);
            conn.setReadTimeout(readTimeoutMs);
            conn.setRequestProperty("User-Agent", "LowCoreClient/2.0");
            if ("PATCH".equals(method)) {
                conn.setRequestProperty("X-HTTP-Method-Override", "PATCH");
                conn.setRequestMethod("POST");
            } else {
                conn.setRequestMethod(method);
            }
            if (jsonBody != null) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] out = jsonBody.getBytes(StandardCharsets.UTF_8);
                try (OutputStream os = conn.getOutputStream()) {
                    os.write(out);
                }
            }
            int code = conn.getResponseCode();
            if (code >= 200 && code < 300) {
                try (InputStream in = conn.getInputStream()) {
                    return new String(in.readAllBytes(), StandardCharsets.UTF_8);
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (conn != null) conn.disconnect();
        }
        return null;
    }

    // -------------------------------------------------------------------------
    // Lightweight Zero-Dependency Parsing Helpers
    // -------------------------------------------------------------------------
    private static String safeTag(String raw) {
        if (raw == null) return "LOWCORE";
        String clean = raw.replaceAll("[\\r\\n|\"\\\\]", "").trim();
        if (clean.isEmpty()) return "LOWCORE";
        return clean.length() > 14 ? clean.substring(0, 14) : clean;
    }

    private static String sanitizeField(String s) {
        return s == null ? "" : s.replace("|", "").replace("\n", "").replace("\r", "").trim();
    }

    private static String sanitizeServerKey(String raw) {
        String s = raw.trim().toLowerCase(Locale.ROOT);
        s = s.replaceAll("[^a-z0-9._:-]", "");
        return s.isEmpty() ? "local" : (s.length() > 64 ? s.substring(0, 64) : s);
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String escapeUrl(String s) {
        return s == null ? "" : s.replace(":", "%3A").replace(" ", "%20");
    }

    private static int parseIntSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim());
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static int parseHexSafe(String s, int fallback) {
        try {
            return Integer.parseInt(s.trim(), 16);
        } catch (Throwable t) {
            return fallback;
        }
    }

    private static String extractJsonString(String obj, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]*)\"").matcher(obj);
        return m.find() ? m.group(1) : "";
    }

    private static long extractJsonLong(String obj, String key, long def) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*(-?\\d+)").matcher(obj);
        return m.find() ? Long.parseLong(m.group(1)) : def;
    }

    private static boolean extractJsonBool(String obj, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*(true|false)").matcher(obj);
        return m.find() && "true".equals(m.group(1));
    }

    private static String extractFirestoreString(String fields, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\\{\\s*\"stringValue\"\\s*:\\s*\"([^\"]*)\"").matcher(fields);
        return m.find() ? m.group(1) : "";
    }

    private static long extractFirestoreLong(String fields, String key, long def) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\\{\\s*\"integerValue\"\\s*:\\s*\"?(-?\\d+)\"?").matcher(fields);
        return m.find() ? Long.parseLong(m.group(1)) : def;
    }

    private static boolean extractFirestoreBool(String fields, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\\{\\s*\"booleanValue\"\\s*:\\s*(true|false)").matcher(fields);
        return m.find() && "true".equals(m.group(1));
    }
}
