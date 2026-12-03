package dev.lowcore.core;

import dev.lowcore.client.VersionCosmeticBridge;
import dev.lowcore.replay.ReplayEngine;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.entity.Entity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.EndCrystalEntity;
import net.minecraft.entity.mob.HostileEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.text.Text;

import java.nio.file.Path;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

public final class ClientState {
    private static final Deque<Long> LEFT_CLICKS = new ArrayDeque<>();
    private static final Deque<Long> RIGHT_CLICKS = new ArrayDeque<>();
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");

    public static final int GRAPH_SAMPLES = 64;
    public static final int[] FPS_HISTORY = new int[GRAPH_SAMPLES];
    public static final float[] FRAMETIME_HISTORY = new float[GRAPH_SAMPLES];
    public static final int[] CPS_LMB_HISTORY = new int[GRAPH_SAMPLES];
    public static final int[] CPS_RMB_HISTORY = new int[GRAPH_SAMPLES];
    public static volatile int graphHead;
    public static volatile int onePercentLowFps;
    public static volatile float avgFrameMs = 8.0f;
    public static volatile float currentFrameMs = 8.0f;

    private static final float[] FRAME_WINDOW = new float[120];
    private static final float[] FRAME_SORT_BUF = new float[120];
    private static int frameWindowIdx;
    private static int frameWindowCount;
    private static long lastFrameNs;
    private static long lastGraphPushMs;
    private static long lastStatsCalcMs;
    private static volatile long lastFightMs;

    public static final long SESSION_START_MS = System.currentTimeMillis();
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

    public static volatile long combatUntilMs;
    public static volatile int sessionKills;
    public static volatile int sessionDeaths;
    public static volatile int killStreak;
    public static volatile int bestKillStreak;
    public static volatile double speedBps;
    public static volatile double speedBps3d;
    public static volatile boolean toggleSneakActive;
    private static long lastAutoGgMs;
    private static long lastKillFxMs;
    private static double prevPlayerX = Double.NaN, prevPlayerY = Double.NaN, prevPlayerZ = Double.NaN;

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

    public static void recordFrame() {
        long nowNs = System.nanoTime();
        if (lastFrameNs != 0L) {
            float dtMs = (nowNs - lastFrameNs) / 1_000_000.0f;
            if (dtMs > 0.05f && dtMs < 500.0f) {
                currentFrameMs = dtMs;
                FRAME_WINDOW[frameWindowIdx] = dtMs;
                frameWindowIdx = (frameWindowIdx + 1) % FRAME_WINDOW.length;
                if (frameWindowCount < FRAME_WINDOW.length) frameWindowCount++;
            }
        }
        lastFrameNs = nowNs;

        long nowMs = System.currentTimeMillis();
        if (nowMs - lastStatsCalcMs >= 250L && frameWindowCount >= 8) {
            lastStatsCalcMs = nowMs;
            int n = frameWindowCount;
            float sum = 0f;
            for (int i = 0; i < n; i++) {
                float v = FRAME_WINDOW[i];
                FRAME_SORT_BUF[i] = v;
                sum += v;
            }
            Arrays.sort(FRAME_SORT_BUF, 0, n);
            avgFrameMs = sum / n;
            int idx99 = Math.max(0, Math.min(n - 1, (int) Math.floor(n * 0.99)));
            float p99Ms = Math.max(0.5f, FRAME_SORT_BUF[idx99]);
            onePercentLowFps = Math.max(1, Math.round(1000.0f / p99Ms));
        }

        if (nowMs - lastGraphPushMs >= 125L) {
            lastGraphPushMs = nowMs;
            MinecraftClient mc = MinecraftClient.getInstance();
            int fps = mc != null ? mc.getCurrentFps() : 0;
            int head = (graphHead + 1) % GRAPH_SAMPLES;
            FPS_HISTORY[head] = fps;
            FRAMETIME_HISTORY[head] = currentFrameMs;
            CPS_LMB_HISTORY[head] = cps(true);
            CPS_RMB_HISTORY[head] = cps(false);
            graphHead = head;
        }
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

    public static void triggerCombatTag() {
        Module ct = ModuleManager.get("combat_timer");
        long sec = ct != null ? Math.max(3L, Math.round(ct.number("duration"))) : 15L;
        combatUntilMs = System.currentTimeMillis() + sec * 1000L;
    }

    public static boolean isInCombat() {
        return System.currentTimeMillis() < combatUntilMs;
    }

    public static boolean isRecentlyFighting() {
        long now = System.currentTimeMillis();
        return now < combatUntilMs || (now - lastFightMs) < 6000L;
    }

    public static float combatSecondsLeft() {
        long rem = combatUntilMs - System.currentTimeMillis();
        return rem > 0L ? rem / 1000.0f : 0.0f;
    }

    public static void onAttack(Entity target, PlayerEntity player) {
        if (target == null || player == null) return;
        long now = System.currentTimeMillis();
        lastFightMs = now;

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
        if (target instanceof PlayerEntity) {
            triggerCombatTag();
        }

        combo++;
        if (combo > maxCombo) maxCombo = combo;

        Module hitMarker = ModuleManager.get("hit_marker");
        int duration = hitMarker != null ? Math.max(40, (int) Math.round(hitMarker.number("duration"))) : 180;
        hitMarkerUntil = now + duration;

        if (ReplayEngine.isRecording()) {
            String tname = target.getName() != null ? target.getName().getString() : "Target";
            ReplayEngine.recordEvent(ReplayEngine.EV_HIT, target.getId(), target.getX(), target.getY(), target.getZ(), tname);
        }
    }

    public static void onChatMessage(MinecraftClient client, String raw) {
        if (client == null || raw == null || raw.isBlank()) return;
        String lower = raw.toLowerCase(Locale.ROOT);
        long now = System.currentTimeMillis();

        Module autoGg = ModuleManager.get("auto_gg");
        if (autoGg != null && autoGg.enabled && client.player != null) {
            long cdMs = Math.max(3000L, Math.round(autoGg.number("cooldown")) * 1000L);
            if (now - lastAutoGgMs >= cdMs) {
                if (lower.contains("victory!") || lower.contains("game over")
                        || lower.contains("1st killer") || lower.contains("won the game")
                        || lower.contains("winner -") || lower.contains("match ended")
                        || lower.contains("reward summary")) {
                    String msg = autoGg.text("message");
                    if (msg == null || msg.isBlank()) msg = "gg";
                    lastAutoGgMs = now;
                    ModuleManager.sendMacro(client, msg);
                }
            }
        }

        if (client.player != null && client.player.getName() != null) {
            String myName = client.player.getName().getString().toLowerCase(Locale.ROOT);
            if (!myName.isEmpty() && lower.contains(myName)) {
                boolean isKill = lower.contains("was slain by " + myName)
                        || lower.contains("was killed by " + myName)
                        || lower.contains("killed by " + myName)
                        || lower.contains("eliminated by " + myName)
                        || lower.contains("was blown up by " + myName)
                        || lower.contains("was shot by " + myName)
                        || lower.contains(myName + " killed ");
                if (isKill) {
                    sessionKills++;
                    killStreak++;
                    if (killStreak > bestKillStreak) bestKillStreak = killStreak;
                    double fxX = lastTarget != null ? lastTarget.getX() : client.player.getX();
                    double fxY = lastTarget != null ? lastTarget.getY() : client.player.getY();
                    double fxZ = lastTarget != null ? lastTarget.getZ() : client.player.getZ();
                    String tname = (lastTarget != null && lastTarget.getName() != null)
                            ? lastTarget.getName().getString() : "Kill";
                    if (ReplayEngine.isRecording()) {
                        ReplayEngine.recordEvent(ReplayEngine.EV_KILL,
                                lastTarget != null ? lastTarget.getId() : -1, fxX, fxY, fxZ, tname);
                    }
                    if (now - lastKillFxMs > 500L) {
                        lastKillFxMs = now;
                        int fxMode = ConfigManager.proPopEffect();
                        if (fxMode > 0) {
                            VersionCosmeticBridge.spawnKillOrPopFx(client, fxX, fxY, fxZ, fxMode, false);
                        }
                    }
                }
            }
        }
    }

    public static void tick(MinecraftClient client) {
        long now = System.currentTimeMillis();
        if (now - lastResetCheck > 1000L) {
            lastResetCheck = now;
            particlesSkippedThisSec = 0;
        }

        VersionCosmeticBridge.tick(client);

        if (client.player == null || client.world == null) {
            if (ReplayEngine.isRecording()) {
                ReplayEngine.stopRecording();
            }
            lastHealth = -1f;
            deathRecorded = false;
            prevPlayerX = Double.NaN;
            speedBps = 0.0;
            speedBps3d = 0.0;
            TOTEM_POPS.clear();
            return;
        }

        tickReplay(client);

        double px = client.player.getX();
        double py = client.player.getY();
        double pz = client.player.getZ();
        if (!Double.isNaN(prevPlayerX)) {
            double ddx = px - prevPlayerX;
            double ddy = py - prevPlayerY;
            double ddz = pz - prevPlayerZ;
            double horiz = Math.sqrt(ddx * ddx + ddz * ddz) * 20.0;
            double full = Math.sqrt(ddx * ddx + ddy * ddy + ddz * ddz) * 20.0;
            if (horiz < 200.0) {
                speedBps = speedBps * 0.55 + horiz * 0.45;
                speedBps3d = speedBps3d * 0.55 + full * 0.45;
            }
        }
        prevPlayerX = px;
        prevPlayerY = py;
        prevPlayerZ = pz;

        Module totemMod = ModuleManager.get("totem_counter");
        boolean clearDead = totemMod == null || totemMod.bool("clearOnDeath");
        if (clearDead && !TOTEM_POPS.isEmpty()) {
            for (PlayerEntity p : client.world.getPlayers()) {
                if (p.getHealth() <= 0f || !p.isAlive()) {
                    TOTEM_POPS.remove(p.getUuid());
                }
            }
        }

        float hp = client.player.getHealth();
        if (lastHealth >= 0f && hp < lastHealth) {
            combo = 0;
            triggerCombatTag();
        }
        lastHealth = hp;

        if (hp <= 0f) {
            if (!deathRecorded) {
                deathRecorded = true;
                sessionDeaths++;
                killStreak = 0;
                combatUntilMs = 0L;
                String dim = client.world.getRegistryKey().getValue().toString();
                double x = client.player.getX();
                double y = client.player.getY();
                double z = client.player.getZ();
                ConfigManager.deaths.add(0, new ConfigManager.DeathRecord(x, y, z, dim, now));
                while (ConfigManager.deaths.size() > 12) {
                    ConfigManager.deaths.remove(ConfigManager.deaths.size() - 1);
                }
                ConfigManager.save();

                if (ReplayEngine.isRecording()) {
                    String pname = client.player.getName() != null ? client.player.getName().getString() : "Player";
                    ReplayEngine.recordEvent(ReplayEngine.EV_DEATH, client.player.getId(), x, y, z, pname);
                }

                if (ModuleManager.isEnabled("death_info")) {
                    String time = LocalDateTime.ofInstant(Instant.ofEpochMilli(now), ZoneId.systemDefault()).format(TIME_FMT);
                    client.inGameHud.getChatHud().addMessage(Text.literal(String.format(
                            "\u00A76LowCore Death:\u00A7r %.1f, %.1f, %.1f in %s at %s",
                            x, y, z, dim, time)));
                }
            }
        } else {
            deathRecorded = false;
        }

        if (lastTarget != null) {
            boolean targetDead = !lastTarget.isAlive()
                    || (lastTarget instanceof LivingEntity le && le.getHealth() <= 0f);
            if (targetDead && (now - lastKillFxMs > 500L)) {
                lastKillFxMs = now;
                if (ReplayEngine.isRecording()) {
                    String tname = lastTarget.getName() != null ? lastTarget.getName().getString() : "Eliminated";
                    ReplayEngine.recordEvent(ReplayEngine.EV_KILL, lastTarget.getId(),
                            lastTarget.getX(), lastTarget.getY(), lastTarget.getZ(), tname);
                }
                int fxMode = ConfigManager.proPopEffect();
                if (fxMode > 0) {
                    VersionCosmeticBridge.spawnKillOrPopFx(client,
                            lastTarget.getX(), lastTarget.getY(), lastTarget.getZ(), fxMode, false);
                }
            }
            if (now - lastTargetTime > 6500L || !lastTarget.isAlive()) {
                lastTarget = null;
                animatedTargetHp = -1f;
            }
        }
    }

    private static void tickReplay(MinecraftClient mc) {
        Module rep = ModuleManager.get("replay_recorder");
        if (rep != null && rep.enabled && rep.bool("autoRecord") && !ReplayEngine.isRecording()) {
            startReplaySession(mc, false);
        }
        if (!ReplayEngine.isRecording() || !ReplayEngine.shouldSampleNow()) return;

        long t0 = System.nanoTime();
        ReplayEngine.FrameSlot slot = ReplayEngine.beginFrameSlot();
        if (slot == null) return;

        try {
            PlayerEntity me = mc.player;
            double radius = rep != null ? Math.max(16.0, rep.number("radius")) : 64.0;
            double radSq = radius * radius;

            byte selfFlags = buildFlags(me);
            String selfName = ReplayEngine.dedupEntityName(me.getId(),
                    me.getName() != null ? me.getName().getString() : "Player");
            slot.addEntity(me.getId(), ReplayEngine.KIND_SELF,
                    me.getX(), me.getY(), me.getZ(),
                    me.getYaw(), me.getPitch(), selfFlags, me.getHealth(), selfName);

            double mx = me.getX();
            double my = me.getY();
            double mz = me.getZ();
            for (Entity e : mc.world.getEntities()) {
                if (e == null || e == me || slot.count >= ReplayEngine.MAX_ENTITIES_PER_FRAME) continue;
                byte kind;
                float hp = 20.0f;
                if (e instanceof PlayerEntity pe) {
                    kind = ReplayEngine.KIND_PLAYER;
                    hp = pe.getHealth();
                } else if (e instanceof HostileEntity he) {
                    kind = ReplayEngine.KIND_HOSTILE;
                    hp = he.getHealth();
                } else if (e instanceof LivingEntity le) {
                    kind = ReplayEngine.KIND_PASSIVE;
                    hp = le.getHealth();
                } else if (e instanceof EndCrystalEntity) {
                    kind = ReplayEngine.KIND_CRYSTAL;
                } else {
                    continue;
                }
                double dx = e.getX() - mx;
                double dy = e.getY() - my;
                double dz = e.getZ() - mz;
                if (dx * dx + dy * dy + dz * dz > radSq) continue;

                String ename = "";
                if (kind == ReplayEngine.KIND_PLAYER && e.getName() != null) {
                    ename = ReplayEngine.dedupEntityName(e.getId(), e.getName().getString());
                }
                slot.addEntity(e.getId(), kind, e.getX(), e.getY(), e.getZ(),
                        e.getYaw(), e.getPitch(), buildFlags(e), hp, ename);
            }
            ReplayEngine.submitFrameSlot(slot, t0);
        } catch (Throwable ignored) {
            slot.count = 0;
            ReplayEngine.submitFrameSlot(slot, t0);
        }
    }

    private static byte buildFlags(Entity e) {
        int f = 0;
        if (e.isSneaking()) f |= ReplayEngine.FLAG_SNEAKING;
        if (e.isSprinting()) f |= ReplayEngine.FLAG_SPRINTING;
        if (e.isOnFire()) f |= ReplayEngine.FLAG_ON_FIRE;
        if (e instanceof LivingEntity le) {
            if (le.handSwinging) f |= ReplayEngine.FLAG_SWINGING;
            if (le.hurtTime > 0) f |= ReplayEngine.FLAG_HURT;
        }
        return (byte) f;
    }

    public static boolean startReplaySession(MinecraftClient mc, boolean manual) {
        if (mc == null || mc.player == null) return false;
        Module rep = ModuleManager.get("replay_recorder");
        int hz = (rep != null && rep.setting("hz") != null && rep.setting("hz").getInt() == 0) ? 10 : 20;
        String worldName = mc.isInSingleplayer() ? "Singleplayer"
                : (mc.getCurrentServerEntry() != null && mc.getCurrentServerEntry().address != null
                ? mc.getCurrentServerEntry().address : "Multiplayer");
        String playerName = mc.player.getName() != null ? mc.player.getName().getString() : "Player";
        Path dir = ReplayEngine.replayDirectory(FabricLoader.getInstance().getGameDir());
        boolean ok = ReplayEngine.startRecording(dir, worldName, playerName, hz, manual);
        if (ok && rep != null && !rep.enabled) {
            rep.setEnabled(true);
        }
        return ok;
    }

    public static void recordTotemPop(LivingEntity entity) {
        if (!(entity instanceof PlayerEntity player)) return;
        MinecraftClient mc = MinecraftClient.getInstance();
        Module totemMod = ModuleManager.get("totem_counter");
        boolean isSelf = mc != null && mc.player != null && player.getUuid().equals(mc.player.getUuid());
        if (isSelf && totemMod != null && !totemMod.bool("countSelf")) return;

        long now = System.currentTimeMillis();
        UUID id = player.getUuid();
        String pname = player.getName() != null ? player.getName().getString() : "Player";
        TotemEntry entry = TOTEM_POPS.computeIfAbsent(id, k -> new TotemEntry(k, pname));
        if (now - entry.lastPopMs < 120L) return;
        entry.name = pname;
        entry.pops++;
        entry.lastPopMs = now;
        if (TOTEM_POPS.size() > 64) {
            TOTEM_POPS.clear();
            TOTEM_POPS.put(id, entry);
        }

        if (ReplayEngine.isRecording()) {
            ReplayEngine.recordEvent(ReplayEngine.EV_TOTEM_POP, player.getId(),
                    player.getX(), player.getY(), player.getZ(), pname + " (#" + entry.pops + ")");
        }

        int fxMode = ConfigManager.proPopEffect();
        if (fxMode > 0 && mc != null) {
            VersionCosmeticBridge.spawnKillOrPopFx(mc, player.getX(), player.getY(), player.getZ(), fxMode, true);
        }

        if (totemMod != null && totemMod.enabled && totemMod.bool("chatAlert")
                && mc != null && mc.inGameHud != null) {
            mc.inGameHud.getChatHud().addMessage(Text.literal(
                    "\u00A7bLowCore \u00A78\u00BB \u00A7f" + pname + " \u00A77popped \u00A7e"
                            + entry.pops + "\u00A77 totem" + (entry.pops == 1 ? "" : "s")));
        }
    }

    public static boolean hasTotemPops() {
        return !TOTEM_POPS.isEmpty();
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

    public static void resetCombatStats() {
        sessionKills = 0;
        sessionDeaths = 0;
        killStreak = 0;
        bestKillStreak = 0;
    }
}
