package dev.lowcore.core;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import dev.lowcore.cosmetic.LocalTexture;

import javax.imageio.ImageIO;
import javax.naming.directory.Attribute;
import javax.naming.directory.Attributes;
import javax.naming.directory.InitialDirContext;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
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
            "All", "Favorites", "PvP", "Minigames", "SMP", "SkyBlock", "Survival",
            "Prison", "Factions", "Anarchy", "Parkour", "Creative", "RPG", "Cracked"
    };
    public static final String[] QUICK_CATEGORIES = {
            "All", "Favorites", "PvP", "Minigames", "SMP", "SkyBlock", "Survival", "Cracked"
    };

    public enum SortMode {
        FEATURED("Featured"),
        ONLINE("Most Players"),
        LOW_PING("Lowest Ping"),
        NAME("A - Z");

        private final String label;

        SortMode(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }

        public SortMode next() {
            SortMode[] vals = values();
            return vals[(ordinal() + 1) % vals.length];
        }
    }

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
            // --- Flagship & Competitive PvP ---
            new Entry("Hypixel Network", "mc.hypixel.net", "Minigames", "BedWars · SkyWars · Duels · Arcade",
                    "Flagship minigames network featuring BedWars, SkyWars, Duels and Murder Mystery.",
                    "1.8 - 1.21+", 0xFFF59E0B),
            new Entry("Minemen Club", "minemen.club", "PvP", "Practice · Duels · Boxing · Ranked",
                    "Competitive 1.7/1.8 & modern practice duels, BedFight, Boxing and tournaments.",
                    "1.8 - 1.21+", 0xFF38BDF8),
            new Entry("PvP Legacy", "play.pvplegacy.net", "PvP", "Crystal · Sword · Axe · Mace",
                    "Modern combat duel hub with custom kits, Shieldless, Sword, Mace and Crystal queues.",
                    "1.20 - 1.21+", 0xFFEF4444),
            new Entry("MCPvP Club", "mcpvp.club", "PvP", "Crystal PvP · Netherite Pot · SMP",
                    "Modern Crystal PvP & Tier practice with low-latency arenas and ranked kits.",
                    "1.20 - 1.21+", 0xFFEC4899),
            new Entry("Hoplite", "hoplite.gg", "PvP", "Battle Royale · Speed UHC · Custom",
                    "Fast-paced Minecraft Battle Royale with custom mythic craftables and UHC events.",
                    "1.20 - 1.21+", 0xFFF97316),
            new Entry("Stray.gg", "stray.gg", "PvP", "FFA · Crystal · Clan Wars",
                    "Competitive Crystal PvP, SMP kits, fast-queue FFA and clan skirmishes.",
                    "1.20 - 1.21+", 0xFF14B8A6),
            new Entry("ColdPvP", "coldpvp.com", "PvP", "Practice · Boxing · BedFight",
                    "High-refresh competitive practice server with Elo ladders and tournaments.",
                    "1.8 - 1.21+", 0xFF0EA5E9),
            new Entry("InvadedLands", "invadedlands.net", "PvP", "KitPvP · Events · Survival",
                    "Classic KitPvP arenas, sumo events, Survival and competitive seasonal leaderboards.",
                    "1.8 - 1.21+", 0xFFE11D48),
            new Entry("PvPLand", "pvp.land", "PvP", "Practice · Bot PvP · Duels",
                    "Warmup duels with smart AI practice bots, Boxing and clean knockback tuning.",
                    "1.8 - 1.21+", 0xFFFB7185),
            new Entry("MoxMC", "moxmc.net", "PvP", "Practice · Bridges · KitPvP",
                    "Active PvP community featuring Practice arenas, Bridge duels and events.",
                    "1.8 - 1.21+", 0xFFD946EF),

            // --- Minigames ---
            new Entry("MCC Island", "play.mccisland.net", "Minigames", "Sky Battle · Battle Box · TGTTOS",
                    "Official Noxcrew server featuring Sky Battle, Hole in the Wall and Parkour Warrior.",
                    "1.20 - 1.21+", 0xFF22C55E),
            new Entry("CubeCraft Games", "play.cubecraft.net", "Minigames", "EggWars · SkyWars · Lucky Islands",
                    "Classic fast-queue minigames including EggWars, Tower Defence and MinerWare.",
                    "1.19 - 1.21+", 0xFF06B6D4),
            new Entry("GommeHD", "gommehd.net", "Minigames", "BedWars · SkyWars · Cores · EU",
                    "Major European minigames hub with fast queues, BedWars, JumpLeague and Cores.",
                    "1.8 - 1.21+", 0xFFFACC15),
            new Entry("Cytooxien", "cytooxien.de", "Minigames", "Mario Party · BedWars · SkyBlock",
                    "Creative party minigames, custom Mario Party mode, SkyBlock and smooth queues.",
                    "1.20 - 1.21+", 0xFF38BDF8),
            new Entry("Rinaorc", "play.rinaorc.com", "Minigames", "BedWars · SheepWars · Practice",
                    "Popular European minigame network with BedWars, The Purge and arcade modes.",
                    "1.8 - 1.21+", 0xFFA78BFA),
            new Entry("Snapcraft", "mc.snapcraft.net", "Minigames", "Survival · Prison · SkyBlock",
                    "Long-running network featuring ZombieV, Parkour, SkyBlock and KitPvP.",
                    "1.12 - 1.21+", 0xFF2DD4BF),
            new Entry("Minehut", "minehut.com", "Minigames", "Community Hubs · Box · SMP",
                    "Massive lobby connecting thousands of player-hosted minigame and SMP servers.",
                    "1.20 - 1.21+", 0xFF60A5FA),
            new Entry("HylexMC", "play.hylexmc.net", "Minigames", "BedWars · SkyWars · Duels",
                    "Smooth BedWars, SkyWars, Capture the Flag and ranked competitive lobbies.",
                    "1.8 - 1.21+", 0xFF818CF8),

            // --- SMP & Lifesteal ---
            new Entry("DonutSMP", "donutsmp.net", "SMP", "Hardcore · Economy · Lifesteal",
                    "High-stakes anarchy-lite Survival SMP with auction economy, teams and raiding.",
                    "1.20 - 1.21+", 0xFFA855F7),
            new Entry("Origin Realms", "play.originrealms.com", "SMP", "Enhanced Vanilla · Custom Mobs",
                    "Vanilla+ SMP with custom resource pack biomes, seasons, quests and companions.",
                    "1.20 - 1.21+", 0xFF34D399),
            new Entry("MineSuperior", "play.minesuperior.com", "SMP", "Towny · Custom Enchants · SMP",
                    "Friendly Survival SMP featuring custom bosses, towns and player-driven shops.",
                    "1.20 - 1.21+", 0xFF10B981),
            new Entry("AppleMC", "play.applemc.fun", "SMP", "Lifesteal · Economy · Crossplay",
                    "Fast-paced Lifesteal SMP with teams, bounty hunts, crates and player shops.",
                    "1.19 - 1.21+", 0xFFEF4444),
            new Entry("LemonCloud", "play.lemoncloud.net", "SMP", "Survival · SkyBlock · Prisons",
                    "Polished multi-realm network with seasonal SMP, OP Prison and SkyBlock.",
                    "1.16 - 1.21+", 0xFFFDE047),
            new Entry("Minecadia", "play.minecadia.com", "SMP", "SMP · SkyBlock · Lifesteal",
                    "Community SMP featuring custom events, claims, dungeons and lively trading.",
                    "1.19 - 1.21+", 0xFF38BDF8),
            new Entry("MysticMC", "play.mysticmc.co", "SMP", "Towny · Slimefun · Community",
                    "Cozy SMP & Towny server with player warps, custom enchants and weekly events.",
                    "1.20 - 1.21+", 0xFFC084FC),

            // --- SkyBlock ---
            new Entry("Hypixel SkyBlock", "mc.hypixel.net", "SkyBlock", "RPG · Dungeons · Slayers",
                    "Massive progression RPG inside Hypixel with custom bosses, islands and economy.",
                    "1.8 - 1.21+", 0xFFEAB308),
            new Entry("Complex Gaming", "hub.mc-complex.com", "SkyBlock", "SkyBlock · Pixelmon · Prisons",
                    "Custom islands, minions, dungeons and community events across multiple realms.",
                    "1.20 - 1.21+", 0xFF6366F1),
            new Entry("Skyblock.net", "skyblock.net", "SkyBlock", "Classic · Economy · OG",
                    "The original classic Minecraft SkyBlock community running continuously since 2012.",
                    "1.19 - 1.21+", 0xFF0EA5E9),
            new Entry("BlossomCraft", "play.blossomcraft.org", "SkyBlock", "Cozy · Farming · Custom Enchants",
                    "Relaxed SkyBlock and Survival network with skills, pets and seasonal crates.",
                    "1.19 - 1.21+", 0xFFF472B6),
            new Entry("Advancius", "play.advancius.net", "SkyBlock", "OneBlock · SkyBlock · Ranks",
                    "Generous SkyBlock, OneBlock and Survival worlds with friendly active staff.",
                    "1.18 - 1.21+", 0xFF22D3EE),
            new Entry("Performium", "play.performium.net", "SkyBlock", "OneBlock · SMP · BedWars",
                    "Variety network with popular OneBlock SkyBlock, SMP realms and mini-events.",
                    "1.18 - 1.21+", 0xFFFB923C),

            // --- Survival / Earth / Vanilla+ ---
            new Entry("EarthMC", "play.earthmc.net", "Survival", "Earth Map · Nations · Geopolitics",
                    "1:500 scale real-world Earth map featuring player nations, towns and diplomacy.",
                    "1.20 - 1.21+", 0xFF22C55E),
            new Entry("CatCraft", "play.catcraft.net", "Survival", "Semi-Vanilla · Economy · Claims",
                    "Active semi-vanilla Survival SMP with player shops, land claims and events.",
                    "1.20 - 1.21+", 0xFFFBBF24),
            new Entry("TulipSurvival", "play.tulipsurvival.com", "Survival", "Cozy · PvE · No Grief",
                    "Welcoming PvE Survival community with land claiming, jobs and custom cosmetics.",
                    "1.20 - 1.21+", 0xFFFB7185),
            new Entry("SimpleSurvival", "play.simplesurvival.gg", "Survival", "Semi-Vanilla · Clans · Trading",
                    "Clean modern Survival experience with balanced economy and friendly trading.",
                    "1.20 - 1.21+", 0xFF4ADE80),
            new Entry("BSMC Survival", "play.bsmc.org", "Survival", "Towny · Jobs · Crossplay",
                    "Long-running survival community with player towns, quests and fair progression.",
                    "1.19 - 1.21+", 0xFF34D399),
            new Entry("Vanilla Europa", "play.vanillaeuropa.com", "Survival", "Vanilla · Hermitcraft-style",
                    "Low-plugin European vanilla survival server focused on builds and community shops.",
                    "1.20 - 1.21+", 0xFF60A5FA),

            // --- Prison ---
            new Entry("PurplePrison", "purpleprison.net", "Prison", "OP Prison · Gangs · Tokens",
                    "High-energy OP Prison with prestige ladders, plots, tokens and mine bombs.",
                    "1.8 - 1.21+", 0xFFA855F7),
            new Entry("OPBlocks", "hub.opblocks.com", "Prison", "OP Prison · SkyBlock · SMP",
                    "Candy-themed OP Prison with custom pickaxes, backpacks, pets and events.",
                    "1.18 - 1.21+", 0xFFF43F5E),
            new Entry("WildPrison", "wildprison.net", "Prison", "SkyBlock · Prisons · Economy",
                    "Progression-heavy OP Prison and SkyBlock realms with custom enchants and crates.",
                    "1.20 - 1.21+", 0xFF8B5CF6),
            new Entry("AkumaMC", "akumamc.net", "Prison", "OP Prison · SkyBlock · Enchants",
                    "Fast-paced OP Prison featuring robot miners, custom enchant trees and payouts.",
                    "1.12 - 1.21+", 0xFFEF4444),

            // --- Factions ---
            new Entry("CosmicPvP", "cosmicpvp.com", "Factions", "Hardcore · Custom Enchants · Raids",
                    "Competitive Factions server with custom enchants, outpost wars and planetary realms.",
                    "1.8 - 1.21+", 0xFF6366F1),
            new Entry("Archon", "pvp.thearchon.net", "Factions", "Factions · Prisons · Outlands",
                    "Classic raiding Factions network with custom bosses, TNT cannons and seasonal cups.",
                    "1.8 - 1.21+", 0xFFF97316),
            new Entry("VanityMC", "play.vanitymc.co", "Factions", "Factions · SkyBlock · Economy",
                    "Seasonal Factions with fair raiding mechanics, balanced economy and KOTH events.",
                    "1.8 - 1.21+", 0xFFEC4899),
            new Entry("OPLegends", "oplegends.com", "Factions", "Factions · Prison · Gens",
                    "Action-packed Factions, Gens and OP Prison realms with frequent giveaways.",
                    "1.16 - 1.21+", 0xFFF59E0B),

            // --- Anarchy ---
            new Entry("2b2t", "2b2t.org", "Anarchy", "No Rules · Vanilla · Historic",
                    "The oldest Minecraft anarchy server with an infinite, persistent survival world.",
                    "1.20 - 1.21+", 0xFF94A3B8),
            new Entry("Constantiam", "constantiam.net", "Anarchy", "Semi-Vanilla · No Resets · OG",
                    "Established no-reset anarchy server running a vast untouched survival map since 2016.",
                    "1.20 - 1.21+", 0xFF64748B),
            new Entry("9b9t", "9b9t.com", "Anarchy", "No Rules · Fast Queue · PvP",
                    "Popular anarchy alternative with quick login queue, history and crystal PvP.",
                    "1.12 - 1.21+", 0xFFCBD5E1),
            new Entry("Oldfag.org", "oldfag.org", "Anarchy", "Vanilla · Classic · No Rules",
                    "Vanilla-feeling anarchy server preserving classic survival raiding and building.",
                    "1.12 - 1.21+", 0xFF78716C),

            // --- Parkour ---
            new Entry("ManaCube", "play.manacube.com", "Parkour", "Parkour · Earth SMP · SkyBlock",
                    "Hundreds of community parkour maps, Earth Survival and seasonal competitions.",
                    "1.20 - 1.21+", 0xFF34D399),
            new Entry("Minr.org", "zero.minr.org", "Parkour", "Puzzle · Maze · Parkour · OG",
                    "Historic handcrafted parkour, puzzle and adventure challenge maps since 2010.",
                    "1.20 - 1.21+", 0xFF2DD4BF),
            new Entry("JumpCraft", "mc.jumpcraft.org", "Parkour", "Speedrun · Ranks · Community",
                    "Dedicated parkour courses with timed leaderboards, checkpoints and builder plots.",
                    "1.18 - 1.21+", 0xFF38BDF8),

            // --- Creative ---
            new Entry("Builders Refuge", "mc.buildersrefuge.com", "Creative", "Creative · WorldEdit · Plots",
                    "Dedicated creative building network with WorldEdit, VoxelSniper and armor-stand tools.",
                    "1.20 - 1.21+", 0xFF60A5FA),
            new Entry("CreativeFun", "play.creativefun.net", "Creative", "Plots · WorldEdit · Roleplay",
                    "Spacious free-build plots with free WorldEdit ranks, marriage and roleplay hubs.",
                    "1.16 - 1.21+", 0xFF93C5FD),
            new Entry("BlockWorks", "play.blockworks.gg", "Creative", "Showcase · Events · Building",
                    "Showcase worlds and seasonal building contests curated by talented build teams.",
                    "1.20 - 1.21+", 0xFF818CF8),

            // --- RPG ---
            new Entry("Wynncraft", "play.wynncraft.com", "RPG", "MMORPG · Quests · No Mods",
                    "The largest Minecraft MMORPG with custom classes, spells, raids and a huge hand-built world.",
                    "1.20 - 1.21+", 0xFF10B981),
            new Entry("Herobrine.org", "play.herobrine.org", "RPG", "Dungeons · Earth · Minigames",
                    "Feature-rich RPG and Survival realms with custom loot, quests and BedWars.",
                    "1.8 - 1.21+", 0xFFEF4444),

            // --- Cracked-Friendly ---
            new Entry("PikaNetwork", "play.pika-network.net", "Cracked", "BedWars · Practice · KitPvP",
                    "Cracked-friendly BedWars, SkyWars, OP Skyblock and Practice duels.",
                    "1.8 - 1.21+", 0xFFFB923C),
            new Entry("JartexNetwork", "play.jartexnetwork.com", "Cracked", "BedWars · SkyWars · Prison",
                    "Popular minigames network with cracked account support and ranked seasons.",
                    "1.8 - 1.21+", 0xFFF43F5E),
            new Entry("BlocksMC", "play.blocksmc.com", "Cracked", "BedWars · SkyWars · Murder",
                    "Massive cracked-friendly arcade and BedWars hub with instant matchmaking.",
                    "1.8 - 1.21+", 0xFF38BDF8),
            new Entry("ExtremeCraft", "play.extremecraft.net", "Cracked", "SkyWars · BedWars · SMP",
                    "Cracked-friendly multi-mode network featuring BedWars, SkyBlock and Factions.",
                    "1.8 - 1.21+", 0xFFF59E0B),
            new Entry("MineBerry", "mc.mineberry.org", "Cracked", "BedWars · Duels · Lifesteal",
                    "Smooth cracked-friendly server offering BedWars, Lifesteal SMP and BoxPvP.",
                    "1.8 - 1.21+", 0xFFEC4899),
            new Entry("Twerion", "twerion.net", "Cracked", "BedWars · KnockbackFFA · EU",
                    "Lightweight cracked-friendly European PvP network with fast games and duels.",
                    "1.8 - 1.21+", 0xFFA78BFA)
    );

    private static final long PING_TTL_MS = 45_000L;
    private static final int CONNECT_TIMEOUT_MS = 2200;
    private static final int READ_TIMEOUT_MS = 2400;

    private static final ConcurrentHashMap<String, PingInfo> PING_CACHE = new ConcurrentHashMap<>();
    private static final ConcurrentHashMap<String, BufferedImage> ICON_CACHE = new ConcurrentHashMap<>();
    private static final Set<String> IN_FLIGHT = ConcurrentHashMap.newKeySet();
    private static final AtomicInteger PING_CACHE_VERSION = new AtomicInteger(0);
    private static final AtomicInteger SLP_TID = new AtomicInteger(1);
    private static final ExecutorService SLP_EXEC = Executors.newFixedThreadPool(5, r -> {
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
        return filter(category, query, SortMode.FEATURED);
    }

    public static List<Entry> filter(String category, String query, SortMode sortMode) {
        String cat = category == null || category.isBlank() ? "All" : category.trim();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        List<Entry> out = new ArrayList<>(CATALOG.size());
        for (Entry e : CATALOG) {
            if ("Favorites".equalsIgnoreCase(cat)) {
                if (!ConfigManager.isFavoriteServer(e.address)) continue;
            } else if (!"All".equalsIgnoreCase(cat)) {
                boolean matchCat = e.category.equalsIgnoreCase(cat)
                        || ("Cracked".equalsIgnoreCase(cat) && e.description.toLowerCase(Locale.ROOT).contains("cracked"));
                if (!matchCat) continue;
            }
            if (!q.isEmpty()) {
                boolean hit = e.name.toLowerCase(Locale.ROOT).contains(q)
                        || e.address.toLowerCase(Locale.ROOT).contains(q)
                        || e.category.toLowerCase(Locale.ROOT).contains(q)
                        || e.tags.toLowerCase(Locale.ROOT).contains(q)
                        || e.description.toLowerCase(Locale.ROOT).contains(q)
                        || e.versions.toLowerCase(Locale.ROOT).contains(q);
                if (!hit) continue;
            }
            out.add(e);
        }
        SortMode mode = sortMode == null ? SortMode.FEATURED : sortMode;
        Comparator<Entry> favFirst = Comparator.comparingInt(e -> ConfigManager.isFavoriteServer(e.address) ? 0 : 1);
        if (mode == SortMode.ONLINE) {
            out.sort(favFirst.thenComparingInt(e -> {
                PingInfo p = PING_CACHE.get(cacheKey(e.address));
                return (p != null && p.status == PingStatus.ONLINE && p.online >= 0) ? -p.online : 1;
            }).thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        } else if (mode == SortMode.LOW_PING) {
            out.sort(favFirst.thenComparingInt(e -> {
                PingInfo p = PING_CACHE.get(cacheKey(e.address));
                return (p != null && p.status == PingStatus.ONLINE && p.latencyMs >= 0) ? p.latencyMs : Integer.MAX_VALUE;
            }).thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        } else if (mode == SortMode.NAME) {
            out.sort(favFirst.thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER));
        } else {
            out.sort(favFirst);
        }
        return out;
    }

    public static String initials(String name) {
        if (name == null || name.isBlank()) return "MC";
        String clean = name.trim();
        String[] parts = clean.split("[\\s.\\-_]+");
        if (parts.length >= 2 && !parts[0].isEmpty() && !parts[1].isEmpty()) {
            return ("" + Character.toUpperCase(parts[0].charAt(0)) + Character.toUpperCase(parts[1].charAt(0)));
        }
        if (clean.length() >= 2) {
            return clean.substring(0, 2).toUpperCase(Locale.ROOT);
        }
        return clean.toUpperCase(Locale.ROOT);
    }

    public static int signalBars(PingInfo ping) {
        if (ping == null || ping.status != PingStatus.ONLINE) return 0;
        int ms = ping.latencyMs;
        if (ms <= 60) return 5;
        if (ms <= 120) return 4;
        if (ms <= 180) return 3;
        if (ms <= 280) return 2;
        return 1;
    }

    public static boolean looksLikeIp(String query) {
        if (query == null) return false;
        String q = query.trim();
        if (q.length() < 3 || q.contains(" ")) return false;
        return q.contains(".") || q.contains(":");
    }

    private static String cacheKey(String address) {
        return address == null ? "" : address.trim().toLowerCase(Locale.ROOT);
    }

    public static int pingCacheVersion() {
        return PING_CACHE_VERSION.get();
    }

    /** Passive non-queueing cache read for render loops so drawing never spams network pings. */
    public static PingInfo getPingCached(String address) {
        if (address == null || address.isBlank()) return PingInfo.PENDING_INFO;
        PingInfo existing = PING_CACHE.get(cacheKey(address));
        return existing != null ? existing : PingInfo.PENDING_INFO;
    }

    public static void queueMissingPings(List<Entry> entries) {
        if (entries == null) return;
        for (Entry e : entries) {
            String key = cacheKey(e.address);
            if (!PING_CACHE.containsKey(key)) {
                getOrQueuePing(e.address);
            }
        }
    }

    public static PingInfo getOrQueuePing(String address) {
        if (address == null || address.isBlank()) return PingInfo.PENDING_INFO;
        String key = cacheKey(address);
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
                        PING_CACHE_VERSION.incrementAndGet();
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

    public static BufferedImage getIcon(String address) {
        if (address == null || address.isBlank()) return null;
        return ICON_CACHE.get(cacheKey(address));
    }

    public static void seedIconBytes(String address, byte[] png) {
        if (address == null || address.isBlank() || png == null || png.length < 16 || png.length > 131_072) return;
        String key = cacheKey(address);
        if (ICON_CACHE.containsKey(key)) return;
        try {
            BufferedImage img;
            try (ByteArrayInputStream bis = new ByteArrayInputStream(png)) {
                img = ImageIO.read(bis);
            }
            if (img == null || img.getWidth() < 8 || img.getHeight() < 8) return;
            BufferedImage normalized = (img.getWidth() > 64 || img.getHeight() > 64)
                    ? LocalTexture.resize(img, 64, 64)
                    : LocalTexture.toArgb(img);
            ICON_CACHE.putIfAbsent(key, normalized);
        } catch (Throwable ignored) {
        }
    }

    public static void refreshAll(List<Entry> entries) {
        if (entries == null) return;
        for (Entry e : entries) {
            String key = cacheKey(e.address);
            PING_CACHE.remove(key);
            getOrQueuePing(e.address);
        }
        PING_CACHE_VERSION.incrementAndGet();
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
                readVarInt(in);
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
                    if (root.has("favicon") && root.get("favicon").isJsonPrimitive()) {
                        decodeAndCacheFavicon(cacheKey(rawAddress), root.get("favicon").getAsString());
                    }
                } catch (Throwable ignored) {
                }

                return new PingInfo(PingStatus.ONLINE, online, max, latency, motd, System.currentTimeMillis());
            }
        } catch (Throwable ignored) {
            return new PingInfo(PingStatus.OFFLINE, -1, -1, -1, "", System.currentTimeMillis());
        }
    }

    private static void decodeAndCacheFavicon(String key, String dataUri) {
        if (key == null || key.isEmpty() || dataUri == null || dataUri.isEmpty()) return;
        try {
            String payload = dataUri.trim();
            int comma = payload.indexOf(',');
            if (payload.startsWith("data:") && comma >= 0) {
                String header = payload.substring(0, comma).toLowerCase(Locale.ROOT);
                if (!header.contains("image/png") || !header.contains("base64")) return;
                payload = payload.substring(comma + 1);
            }
            payload = payload.replace("\n", "").replace("\r", "").replace(" ", "");
            if (payload.isEmpty() || payload.length() > 180_000) return;
            byte[] png = Base64.getDecoder().decode(payload);
            if (png.length < 16 || png.length > 131_072) return;
            BufferedImage img;
            try (ByteArrayInputStream bis = new ByteArrayInputStream(png)) {
                img = ImageIO.read(bis);
            }
            if (img == null || img.getWidth() < 8 || img.getHeight() < 8) return;
            BufferedImage normalized = (img.getWidth() > 64 || img.getHeight() > 64)
                    ? LocalTexture.resize(img, 64, 64)
                    : LocalTexture.toArgb(img);
            ICON_CACHE.put(key, normalized);
        } catch (Throwable ignored) {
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
