package dev.lowcore.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.InitialDirContext;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Hashtable;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Curated categorized multiplayer server directory with non-blocking async
 * Minecraft Server List Ping (SLP) status, player count, latency, and MOTD probing.
 */
public final class ServerDirectory {
    public static final String[] CATEGORIES = {
            "All", "PvP", "Minigames", "SMP", "SkyBlock", "Anarchy", "Parkour", "Creative"
    };

    public record Entry(
            String name,
            String address,
            String category,
            String tags,
            String description,
            String versions,
            int badgeColor
    ) {
    }

    public enum PingStatus {
        PENDING, ONLINE, OFFLINE
    }

    public record PingInfo(
            PingStatus status,
            int online,
            int max,
            int latencyMs,
            String motd,
            long checkedAtMs
    ) {
        public static final PingInfo PENDING_INFO = new PingInfo(PingStatus.PENDING, -1, -1, -1, "", 0L);
    }

    private static final List<Entry> CATALOG = List.of(
            new Entry("Minemen Club", "minemen.club", "PvP", "Practice · Duels · Boxing · Ranked",
                    "Competitive 1.7/1.8 & Modern Practice duels, BedFight, Boxing and Tournaments.",
                    "1.8 - 1.21+", 0xFF38BDF8),
            new Entry("Hypixel Network", "mc.hypixel.net", "Minigames", "BedWars · SkyWars · Duels · Arcade",
                    "Flagship minigames network featuring BedWars, SkyWars, Duels and Murder Mystery.",
                    "1.8 - 1.21+", 0xFFF59E0B),
            new Entry("PvP Legacy", "play.pvplegacy.net", "PvP", "Crystal · Sword · Axe · Mace",
                    "1.9+ combat duel hub with custom kits, Shieldless, Sword, Mace and Crystal queues.",
                    "1.20 - 1.21+", 0xFFEF4444),
            new Entry("MCPvP Club", "mcpvp.club", "PvP", "Crystal PvP · Netherite Pot · SMP",
                    "Modern Crystal PvP & Tier practice with low-latency arenas and ranked kits.",
                    "1.20 - 1.21+", 0xFFEC4899),
            new Entry("Hoplite", "hoplite.gg", "PvP", "Battle Royale · Speed UHC · Custom",
                    "Fast-paced Minecraft Battle Royale with custom mythic craftables and UHC events.",
                    "1.20 - 1.21+", 0xFFF97316),
            new Entry("MCC Island", "play.mccisland.net", "Minigames", "Sky Battle · Battle Box · TGTTOS",
                    "Official Noxcrew server featuring Sky Battle, Hole in the Wall and Parkour Warrior.",
                    "1.20 - 1.21+", 0xFF22C55E),
            new Entry("DonutSMP", "donutsmp.net", "SMP", "Hardcore · Economy · Lifesteal",
                    "High-stakes anarchy-lite Survival SMP with auction economy, teams and raiding.",
                    "1.20 - 1.21+", 0xFFA855F7),
            new Entry("Hypixel SkyBlock", "mc.hypixel.net", "SkyBlock", "RPG · Dungeons · Slayers",
                    "Massive progression RPG inside Hypixel with custom bosses, islands and economy.",
                    "1.8 - 1.21+", 0xFFEAB308),
            new Entry("CubeCraft Games", "play.cubecraft.net", "Minigames", "EggWars · SkyWars · Lucky Islands",
                    "Classic fast-queue minigames including EggWars, Tower Defence and MinerWare.",
                    "1.19 - 1.21+", 0xFF06B6D4),
            new Entry("2b2t", "2b2t.org", "Anarchy", "No Rules · Vanilla · Historic",
                    "The oldest Minecraft anarchy server with an infinite, persistent survival world.",
                    "1.20 - 1.21+", 0xFF94A3B8),
            new Entry("Stray.gg", "stray.gg", "PvP", "FFA · Crystal · Clan Wars",
                    "Competitive Crystal PvP, SMP kits, fast-queue FFA and clan skirmishes.",
                    "1.20 - 1.21+", 0xFF14B8A6),
            new Entry("Complex Gaming", "hub.mc-complex.com", "SkyBlock", "SkyBlock · Pixelmon · Prisons",
                    "Custom islands, minions, dungeons and community events across multiple realms.",
                    "1.20 - 1.21+", 0xFF6366F1),
            new Entry("ManaCube", "play.manacube.com", "Parkour", "Parkour · Earth SMP · SkyBlock",
                    "Hundreds of community parkour maps, Earth Survival and seasonal competitions.",
                    "1.20 - 1.21+", 0xFF34D399),
            new Entry("PikaNetwork", "play.pika-network.net", "Minigames", "BedWars · Practice · KitPvP",
                    "Cracked-friendly BedWars, SkyWars, OP Skyblock and Practice duels.",
                    "1.8 - 1.21+", 0xFFFB923C),
            new Entry("JartexNetwork", "play.jartexnetwork.com", "Minigames", "BedWars · SkyWars · Prison",
                    "Popular minigames network with cracked account support and ranked seasons.",
                    "1.8 - 1.21+", 0xFFF43F5E),
            new Entry("MineSuperior", "play.minesuperior.com", "SMP", "Towny · Custom Enchants · SMP",
                    "Friendly Survival SMP featuring custom bosses, towns and player-driven shops.",
                    "1.20 - 1.21+", 0xFF10B981),
            new Entry("WildPrison", "wildprison.net", "SkyBlock", "SkyBlock · Prisons · Economy",
                    "Progression-heavy SkyBlock and OP Prison realms with custom enchants and crates.",
                    "1.20 - 1.21+", 0xFF8B5CF6),
            new Entry("Builders Refuge", "mc.buildersrefuge.com", "Creative", "Creative · WorldEdit · Plots",
                    "Dedicated creative building network with WorldEdit, VoxelSniper and armor-stand tools.",
                    "1.20 - 1.21+", 0xFF60A5FA)
    );

    private static final long PING_TTL_MS = 45_000L;
    private static final int CONNECT_TIMEOUT_MS = 2200;
    private static final int READ_TIMEOUT_MS = 2400;

    private static final ConcurrentHashMap<String, PingInfo> PING_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger SLP_TID = new AtomicInteger(1);
    private static final ExecutorService SLP_EXEC = Executors.newFixedThreadPool(3, r -> {
        Thread t = new Thread(r, "LowCore-SLP-" + SLP_TID.getAndIncrement());
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private ServerDirectory() {
    }

    public static List<Entry> all() {
        return CATALOG;
    }

    public static List<Entry> filter(String category, String query) {
        String cat = category == null || category.isBlank() ? "All" : category.trim();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Entry> out = new ArrayList<>(CATALOG.size());
        for (Entry e : CATALOG) {
            if (!"All".equalsIgnoreCase(cat) && !e.category.equalsIgnoreCase(cat)) {
                continue;
            }
            if (!q.isEmpty()) {
                boolean hit = e.name.toLowerCase(Locale.ROOT).contains(q)
                        || e.address.toLowerCase(Locale.ROOT).contains(q)
                        || e.category.toLowerCase(Locale.ROOT).contains(q)
                        || e.tags.toLowerCase(Locale.ROOT).contains(q)
                        || e.description.toLowerCase(Locale.ROOT).contains(q);
                if (!hit) continue;
            }
            out.add(e);
        }
        return out;
    }

    public static boolean looksLikeIp(String query) {
        if (query == null) return false;
        String q = query.trim();
        if (q.length() < 3 || q.contains(" ")) return false;
        return q.contains(".") || q.contains(":");
    }

    public static PingInfo getOrQueuePing(String address) {
        if (address == null || address.isBlank()) return PingInfo.PENDING_INFO;
        String key = address.trim().toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();
        PingInfo existing = PING_CACHE.get(key);
        if (existing != null && (now - existing.checkedAtMs) < PING_TTL_MS) {
            return existing;
        }
        if (IN_FLIGHT.add(key)) {
            try {
                SLP_EXEC.execute(() -> {
                    try {
                        PingInfo info = performPing(address.trim());
                        PING_CACHE.put(key, info);
                    } finally {
                        IN_FLIGHT.remove(key);
                    }
                });
            } catch (Throwable ignored) {
                IN_FLIGHT.remove(key);
            }
        }
        return existing != null ? existing : PingInfo.PENDING_INFO;
    }

    public static void refreshAll(List<Entry> entries) {
        if (entries == null) return;
        for (Entry e : entries) {
            String key = e.address.trim().toLowerCase(Locale.ROOT);
            PING_CACHE.remove(key);
            getOrQueuePing(e.address);
        }
    }

    private static PingInfo performPing(String rawAddress) {
        long now = System.currentTimeMillis();
        try {
            HostPort hp = resolveHostPort(rawAddress);
            try (Socket sock = new Socket()) {
                sock.setSoTimeout(READ_TIMEOUT_MS);
                long t0 = System.nanoTime();
                sock.connect(new InetSocketAddress(hp.host, hp.port), CONNECT_TIMEOUT_MS);
                long connectMs = Math.max(1L, (System.nanoTime() - t0) / 1_000_000L);

                DataOutputStream out = new DataOutputStream(sock.getOutputStream());
                DataInputStream in = new DataInputStream(sock.getInputStream());

                // 1) Handshake packet (ID = 0x00, protocol = 767, next state = 1 status)
                ByteArrayOutputStream hsBody = new ByteArrayOutputStream(64);
                DataOutputStream hs = new DataOutputStream(hsBody);
                writeVarInt(hs, 0x00);
                writeVarInt(hs, 767);
                byte[] hostBytes = hp.host.getBytes(StandardCharsets.UTF_8);
                writeVarInt(hs, hostBytes.length);
                hs.write(hostBytes);
                hs.writeShort(hp.port);
                writeVarInt(hs, 1);

                byte[] hsBytes = hsBody.toByteArray();
                writeVarInt(out, hsBytes.length);
                out.write(hsBytes);

                // 2) Status Request (ID = 0x00)
                writeVarInt(out, 1);
                writeVarInt(out, 0x00);
                out.flush();

                // Read Status Response
                readVarInt(in); // packet length
                int pktId = readVarInt(in);
                if (pktId != 0x00) {
                    return new PingInfo(PingStatus.OFFLINE, -1, -1, -1, "", now);
                }
                int jsonLen = readVarInt(in);
                if (jsonLen <= 0 || jsonLen > 1_048_576) {
                    return new PingInfo(PingStatus.OFFLINE, -1, -1, -1, "", now);
                }
                byte[] jsonBytes = in.readNBytes(jsonLen);
                String json = new String(jsonBytes, StandardCharsets.UTF_8);

                // 3) Measure Ping Pong latency
                int latency = (int) Math.min(9999L, connectMs);
                try {
                    long pStart = System.nanoTime();
                    ByteArrayOutputStream pingBody = new ByteArrayOutputStream(10);
                    DataOutputStream po = new DataOutputStream(pingBody);
                    writeVarInt(po, 0x01);
                    po.writeLong(System.currentTimeMillis());
                    byte[] pb = pingBody.toByteArray();
                    writeVarInt(out, pb.length);
                    out.write(pb);
                    out.flush();

                    readVarInt(in);
                    int pongId = readVarInt(in);
                    if (pongId == 0x01) {
                        in.readLong();
                        latency = (int) Math.max(1L, Math.min(9999L, (System.nanoTime() - pStart) / 1_000_000L));
                    }
                } catch (Throwable ignored) {
                }

                int online = -1;
                int max = -1;
                String motd = "";
                try {
                    JsonObject root = JsonParser.parseString(json).getAsJsonObject();
                    if (root.has("players") && root.get("players").isJsonObject()) {
                        JsonObject pl = root.getAsJsonObject("players");
                        if (pl.has("online")) online = pl.get("online").getAsInt();
                        if (pl.has("max")) max = pl.get("max").getAsInt();
                    }
                    if (root.has("description")) {
                        motd = stripFormatting(extractText(root.get("description"))).trim();
                    }
                } catch (Throwable ignored) {
                }

                return new PingInfo(PingStatus.ONLINE, online, max, latency, motd, System.currentTimeMillis());
            }
        } catch (Throwable ignored) {
            return new PingInfo(PingStatus.OFFLINE, -1, -1, -1, "", System.currentTimeMillis());
        }
    }

    private record HostPort(String host, int port) {
    }

    private static HostPort resolveHostPort(String raw) {
        String s = raw.trim();
        int colon = s.lastIndexOf(':');
        if (colon > 0 && colon < s.length() - 1) {
            String host = s.substring(0, colon).trim();
            try {
                int port = Integer.parseInt(s.substring(colon + 1).trim());
                if (port > 0 && port <= 65535) {
                    return new HostPort(host, port);
                }
            } catch (NumberFormatException ignored) {
            }
        }
        // Check _minecraft._tcp SRV record if no explicit port given
        try {
            Hashtable<String, String> env = new Hashtable<>();
            env.put("java.naming.factory.initial", "com.sun.jndi.dns.DnsContextFactory");
            env.put("java.naming.provider.url", "dns:");
            env.put("com.sun.jndi.dns.timeout.initial", "1200");
            env.put("com.sun.jndi.dns.timeout.retries", "1");
            InitialDirContext ctx = new InitialDirContext(env);
            Attributes attrs = ctx.getAttributes("_minecraft._tcp." + s, new String[]{"SRV"});
            Attribute srv = attrs.get("SRV");
            if (srv != null && srv.size() > 0) {
                String rec = String.valueOf(srv.get(0)).trim();
                String[] parts = rec.split("\\s+");
                if (parts.length >= 4) {
                    int port = Integer.parseInt(parts[2]);
                    String target = parts[3];
                    if (target.endsWith(".")) target = target.substring(0, target.length() - 1);
                    if (!target.isEmpty() && port > 0 && port <= 65535) {
                        return new HostPort(target, port);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return new HostPort(s, 25565);
    }

    private static String extractText(JsonElement el) {
        if (el == null || el.isJsonNull()) return "";
        if (el.isJsonPrimitive()) return el.getAsString();
        StringBuilder sb = new StringBuilder();
        if (el.isJsonObject()) {
            JsonObject o = el.getAsJsonObject();
            if (o.has("text") && o.get("text").isJsonPrimitive()) {
                sb.append(o.get("text").getAsString());
            }
            if (o.has("extra") && o.get("extra").isJsonArray()) {
                for (JsonElement child : o.getAsJsonArray("extra")) {
                    sb.append(extractText(child));
                }
            }
        } else if (el.isJsonArray()) {
            for (JsonElement child : el.getAsJsonArray()) {
                sb.append(extractText(child));
            }
        }
        return sb.toString();
    }

    private static String stripFormatting(String s) {
        if (s == null || s.isEmpty()) return "";
        StringBuilder sb = new StringBuilder(s.length());
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '\u00a7' && i + 1 < s.length()) {
                i++;
                continue;
            }
            if (c == '\n' || c == '\r' || c == '\t') {
                sb.append(' ');
            } else {
                sb.append(c);
            }
        }
        return sb.toString().replaceAll("\\s{2,}", " ");
    }

    private static int readVarInt(DataInputStream in) throws IOException {
        int numRead = 0;
        int result = 0;
        byte read;
        do {
            read = in.readByte();
            int value = (read & 0x7F);
            result |= (value << (7 * numRead));
            numRead++;
            if (numRead > 5) throw new IOException("VarInt too big");
        } while ((read & 0x80) != 0);
        return result;
    }

    private static void writeVarInt(DataOutputStream out, int value) throws IOException {
        while ((value & ~0x7F) != 0) {
            out.writeByte((value & 0x7F) | 0x80);
            value >>>= 7;
        }
        out.writeByte(value);
    }
}
