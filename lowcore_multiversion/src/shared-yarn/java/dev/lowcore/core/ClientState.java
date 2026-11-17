package dev.lowcore.core;

import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ClientState {
    private static final Deque<Long> LEFT_CLICKS = new ArrayDeque<>();
    private static final Deque<Long> RIGHT_CLICKS = new ArrayDeque<>();
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    public static int combo;
    public static int maxCombo;
    public static double lastReach;
    public static double maxReach;
    public static Entity lastTarget;
    public static long lastTargetTime;
    public static long hitMarkerUntil;
    public static float animatedTargetHp = -1f;
    public static float currentZoomFactor = 1.0f;
    public static long entitiesCulledThisFrame;
    public static long blockEntitiesCulledThisFrame;
    public static long particlesSkippedThisSec;

    public static final class TotemEntry {
        public final UUID uuid;
        public volatile String name;
        public volatile int pops;
        public volatile long lastPopMs;

        public TotemEntry(UUID uuid, String name) {
            this.uuid = uuid;
            this.name = name;
        }
    }

    private static final ConcurrentHashMap<UUID, TotemEntry> TOTEM_POPS = new ConcurrentHashMap<>();

    private static float lastHealth = -1f;
    private static boolean deathRecorded;
    private static long lastResetCheck;

    private ClientState() {
    }

    public static void recordClick(boolean left) {
        long now = System.currentTimeMillis();
        Deque<Long> q = left ? LEFT_CLICKS : RIGHT_CLICKS;
        q.addLast(now);
        prune(q, now);
    }

    public static int cps(boolean left) {
        long now = System.currentTimeMillis();
        Deque<Long> q = left ? LEFT_CLICKS : RIGHT_CLICKS;
        prune(q, now);
        return q.size();
    }

    private static void prune(Deque<Long> q, long now) {
        while (!q.isEmpty() && now - q.peekFirst() > 1000L) {
            q.pollFirst();
        }
    }

    public static void onAttack(Entity target, net.minecraft.entity.player.PlayerEntity player) {
        if (target == null || player == null) return;
        long now = System.currentTimeMillis();

        // Accurate reach from eye position to target bounding box surface
        var box = target.getBoundingBox();
        var eye = player.getEyePos();
        double dx = Math.max(box.minX - eye.x, Math.max(0.0, eye.x - box.maxX));
        double dy = Math.max(box.minY - eye.y, Math.max(0.0, eye.y - box.maxY));
        double dz = Math.max(box.minZ - eye.z, Math.max(0.0, eye.z - box.maxZ));
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        lastReach = dist;
        if (dist > maxReach) maxReach = dist;

        if (target instanceof LivingEntity living && living.isAlive()) {
            if (lastTarget != target) {
                animatedTargetHp = living.getHealth();
            }
            lastTarget = target;
            lastTargetTime = now;
        }

        combo++;
        if (combo > maxCombo) maxCombo = combo;

        Module hitMarker = ModuleManager.get("hit_marker");
        int duration = hitMarker != null ? Math.max(40, (int) Math.round(hitMarker.number("duration"))) : 180;
        hitMarkerUntil = now + duration;
    }

    public static void tick(MinecraftClient client) {
        long now = System.currentTimeMillis();
        if (now - lastResetCheck > 1000L) {
            lastResetCheck = now;
            particlesSkippedThisSec = 0;
        }

        if (client.player == null || client.world == null) {
            lastHealth = -1f;
            deathRecorded = false;
            TOTEM_POPS.clear();
            return;
        }

        Module totemMod = ModuleManager.get("totem_counter");
        if (totemMod != null && totemMod.enabled && totemMod.bool("clearOnDeath") && !TOTEM_POPS.isEmpty()) {
            for (PlayerEntity p : client.world.getPlayers()) {
                if (p.getHealth() <= 0f || !p.isAlive()) {
                    TOTEM_POPS.remove(p.getUuid());
                }
            }
        }

        float hp = client.player.getHealth();
        if (lastHealth >= 0f && hp < lastHealth) {
            combo = 0;
        }
        lastHealth = hp;

        if (hp <= 0f) {
            if (!deathRecorded) {
                deathRecorded = true;
                String dim = client.world.getRegistryKey().getValue().toString();
                double x = client.player.getX();
                double y = client.player.getY();
                double z = client.player.getZ();
                ConfigManager.deaths.add(0, new ConfigManager.DeathRecord(x, y, z, dim, now));
                while (ConfigManager.deaths.size() > 12) {
                    ConfigManager.deaths.remove(ConfigManager.deaths.size() - 1);
                }
                ConfigManager.save();

                if (ModuleManager.isEnabled("death_info")) {
                    String time = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()).format(TIME_FMT);
                    client.inGameHud.getChatHud().addMessage(Text.literal(String.format(
                            "§6LowCore Death:§r %.1f, %.1f, %.1f in %s at %s",
                            x, y, z, dim, time)));
                }
            }
        } else {
            deathRecorded = false;
        }

        if (lastTarget != null && (now - lastTargetTime > 6500L || !lastTarget.isAlive())) {
            lastTarget = null;
            animatedTargetHp = -1f;
        }
    }

    public static void recordTotemPop(LivingEntity entity) {
        if (!(entity instanceof PlayerEntity player)) return;
        UUID id = player.getUuid();
        String pname = player.getName() != null ? player.getName().getString() : "Player";
        TotemEntry entry = TOTEM_POPS.computeIfAbsent(id, k -> new TotemEntry(k, pname));
        entry.name = pname;
        entry.pops++;
        entry.lastPopMs = System.currentTimeMillis();
    }

    public static List<TotemEntry> getTotemPops() {
        List<TotemEntry> out = new ArrayList<>(TOTEM_POPS.values());
        out.sort(Comparator.comparingLong((TotemEntry e) -> e.lastPopMs).reversed());
        return out;
    }

    public static void clearTotemPops() {
        TOTEM_POPS.clear();
    }

    public static void resetReach() {
        lastReach = 0.0;
        maxReach = 0.0;
    }

    public static void resetCombo() {
        combo = 0;
        maxCombo = 0;
    }
}
