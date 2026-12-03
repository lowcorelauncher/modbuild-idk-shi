package dev.lowcore.replay;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import java.io.BufferedOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.zip.GZIPOutputStream;

/**
 * Zero-Lag Binary Replay Recorder (LCR1) — 100% FREE for all LowCore users.
 * Uses pre-allocated ring buffers + single daemon GZIP writer so capture never allocates
 * or performs disk I/O on the client render/tick threads.
 */
public final class ReplayEngine {
    public static final byte KIND_SELF = 0;
    public static final byte KIND_PLAYER = 1;
    public static final byte KIND_HOSTILE = 2;
    public static final byte KIND_PASSIVE = 3;
    public static final byte KIND_CRYSTAL = 4;

    public static final byte FLAG_SNEAKING = 1;
    public static final byte FLAG_SPRINTING = 1 << 1;
    public static final byte FLAG_SWINGING = 1 << 2;
    public static final byte FLAG_HURT = 1 << 3;
    public static final byte FLAG_ELYTRA = 1 << 4;
    public static final byte FLAG_ON_FIRE = 1 << 5;

    public static final byte EV_HIT = 1;
    public static final byte EV_TOTEM_POP = 2;
    public static final byte EV_KILL = 3;
    public static final byte EV_DEATH = 4;
    public static final byte EV_BOOKMARK = 5;

    public static final int MAX_ENTITIES_PER_FRAME = 128;
    private static final int FRAME_POOL_SIZE = 16;
    private static final int EVENT_POOL_SIZE = 64;
    private static final int WRITE_QUEUE_CAP = 256;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class EntitySnap {
        public int id;
        public byte kind;
        public int qx;
        public int qy;
        public int qz;
        public byte yaw;
        public byte pitch;
        public byte flags;
        public short hpFixed;
        public String name = "";
    }

    public static final class FrameSlot {
        public int dtMs;
        public int count;
        public final EntitySnap[] entities = new EntitySnap[MAX_ENTITIES_PER_FRAME];

        public FrameSlot() {
            for (int i = 0; i < MAX_ENTITIES_PER_FRAME; i++) {
                entities[i] = new EntitySnap();
            }
        }

        public void reset(int dtMs) {
            this.dtMs = dtMs;
            this.count = 0;
        }

        public void addEntity(int id, byte kind, double x, double y, double z,
                              float yawDeg, float pitchDeg, byte flags, float health, String name) {
            if (count >= MAX_ENTITIES_PER_FRAME) return;
            EntitySnap e = entities[count++];
            e.id = id;
            e.kind = kind;
            e.qx = (int) Math.round(x * 32.0);
            e.qy = (int) Math.round(y * 32.0);
            e.qz = (int) Math.round(z * 32.0);
            float normYaw = ((yawDeg % 360.0f) + 360.0f) % 360.0f;
            e.yaw = (byte) Math.round((normYaw / 360.0f) * 255.0f);
            float clampedPitch = Math.max(-90.0f, Math.min(90.0f, pitchDeg));
            e.pitch = (byte) Math.round((clampedPitch / 90.0f) * 127.0f);
            e.flags = flags;
            e.hpFixed = (short) Math.max(0, Math.min(32767, Math.round(health * 10.0f)));
            e.name = name == null ? "" : name;
        }
    }

    private static final class EventSlot {
        int dtMs;
        byte evType;
        int entityId;
        int qx;
        int qy;
        int qz;
        String label = "";
    }

    private static final class StopSentinel {
        final String worldName;
        final String playerName;
        final int hz;
        final long startedAtMs;
        final long durationMs;
        final int overheadUs;
        final long droppedFrames;
        final boolean auto;

        StopSentinel(String worldName, String playerName, int hz, long startedAtMs,
                     long durationMs, int overheadUs, long droppedFrames, boolean auto) {
            this.worldName = worldName;
            this.playerName = playerName;
            this.hz = hz;
            this.startedAtMs = startedAtMs;
            this.durationMs = durationMs;
            this.overheadUs = overheadUs;
            this.droppedFrames = droppedFrames;
            this.auto = auto;
        }
    }

    public static final class ReplaySummary {
        public final String file;
        public final String world;
        public final String player;
        public final long startedAt;
        public final long durationMs;
        public final int frames;
        public final int kills;
        public final int pops;
        public final int bookmarks;
        public final long sizeBytes;
        public final int overheadUs;

        public ReplaySummary(String file, String world, String player, long startedAt, long durationMs,
                             int frames, int kills, int pops, int bookmarks, long sizeBytes, int overheadUs) {
            this.file = file;
            this.world = world;
            this.player = player;
            this.startedAt = startedAt;
            this.durationMs = durationMs;
            this.frames = frames;
            this.kills = kills;
            this.pops = pops;
            this.bookmarks = bookmarks;
            this.sizeBytes = sizeBytes;
            this.overheadUs = overheadUs;
        }
    }

    private static final ArrayBlockingQueue<FrameSlot> FREE_FRAMES = new ArrayBlockingQueue<>(FRAME_POOL_SIZE);
    private static final ArrayBlockingQueue<EventSlot> FREE_EVENTS = new ArrayBlockingQueue<>(EVENT_POOL_SIZE);
    private static final ArrayBlockingQueue<Object> WRITE_QUEUE = new ArrayBlockingQueue<>(WRITE_QUEUE_CAP);

    static {
        for (int i = 0; i < FRAME_POOL_SIZE; i++) {
            FREE_FRAMES.offer(new FrameSlot());
        }
        for (int i = 0; i < EVENT_POOL_SIZE; i++) {
            FREE_EVENTS.offer(new EventSlot());
        }
    }

    private static volatile boolean recording = false;
    private static volatile boolean manualRecording = false;
    private static volatile String activeFileName = "";
    private static volatile String activeWorld = "Singleplayer";
    private static volatile String activePlayer = "Player";
    private static volatile int activeHz = 20;
    private static volatile long startWallMs = 0L;
    private static volatile long startMonoNs = 0L;
    private static volatile long lastSampleMonoNs = 0L;
    private static volatile long avgCaptureNs = 0L;
    private static volatile long droppedFrames = 0L;
    private static volatile int recordedFrames = 0;
    private static volatile int recordedBookmarks = 0;
    private static volatile int recordedKills = 0;
    private static volatile int recordedPops = 0;
    private static volatile Path activeDir = null;

    private static final Map<Integer, String> CAPTURE_NAME_CACHE = new HashMap<>(64);
    private static Thread writerThread;
    private static final Object LIFECYCLE_LOCK = new Object();

    private ReplayEngine() {
    }

    public static boolean isRecording() {
        return recording;
    }

    public static boolean isManualRecording() {
        return manualRecording;
    }

    public static long elapsedMs() {
        if (!recording) return 0L;
        return Math.max(0L, (System.nanoTime() - startMonoNs) / 1_000_000L);
    }

    public static int avgOverheadUs() {
        return (int) Math.max(0L, avgCaptureNs / 1_000L);
    }

    public static int recordedFrames() {
        return recordedFrames;
    }

    public static int recordedBookmarks() {
        return recordedBookmarks;
    }

    public static int recordedKills() {
        return recordedKills;
    }

    public static int recordedPops() {
        return recordedPops;
    }

    public static long droppedFrames() {
        return droppedFrames;
    }

    public static String activeFileName() {
        return activeFileName;
    }

    public static Path replayDirectory(Path mcGameDir) {
        Path base = mcGameDir != null ? mcGameDir : Path.of(".");
        return base.resolve("lowcore_replays");
    }

    public static boolean startRecording(Path replayDir, String worldName, String playerName, int hz, boolean manual) {
        synchronized (LIFECYCLE_LOCK) {
            if (recording) return true;
            try {
                Files.createDirectories(replayDir);
            } catch (IOException ignored) {
                return false;
            }
            // Wait briefly if previous writer is finishing flush
            if (writerThread != null && writerThread.isAlive()) {
                try {
                    writerThread.join(1200L);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            drainStaleQueueSlots();
            CAPTURE_NAME_CACHE.clear();

            int clampedHz = (hz <= 10) ? 10 : 20;
            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
            String baseName = "replay_" + stamp;
            Path outFile = replayDir.resolve(baseName + ".lcr");
            int suffix = 1;
            while (Files.exists(outFile)) {
                outFile = replayDir.resolve(baseName + "_" + suffix++ + ".lcr");
            }
            String fileName = outFile.getFileName().toString();
            String safeWorld = sanitizeLabel(worldName, "World", 64);
            String safePlayer = sanitizeLabel(playerName, "Player", 32);

            activeDir = replayDir;
            activeFileName = fileName;
            activeWorld = safeWorld;
            activePlayer = safePlayer;
            activeHz = clampedHz;
            startWallMs = System.currentTimeMillis();
            startMonoNs = System.nanoTime();
            lastSampleMonoNs = 0L;
            avgCaptureNs = 0L;
            droppedFrames = 0L;
            recordedFrames = 0;
            recordedBookmarks = 0;
            recordedKills = 0;
            recordedPops = 0;
            manualRecording = manual;
            recording = true;

            Path tmpFile = replayDir.resolve(fileName + ".tmp");
            Path finalFile = outFile;
            Thread t = new Thread(() -> runWriterLoop(replayDir, fileName, tmpFile, finalFile, clampedHz, startWallMs, safeWorld, safePlayer),
                    "LowCore-ReplayIO");
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY + 1);
            writerThread = t;
            t.start();
            return true;
        }
    }

    public static void stopRecording() {
        Thread joinTarget = null;
        synchronized (LIFECYCLE_LOCK) {
            if (!recording) return;
            recording = false;
            manualRecording = false;
            long durMs = Math.max(0L, (System.nanoTime() - startMonoNs) / 1_000_000L);
            StopSentinel sentinel = new StopSentinel(
                    activeWorld, activePlayer, activeHz, startWallMs,
                    durMs, avgOverheadUs(), droppedFrames, false
            );
            // Make room if queue is completely full so StopSentinel is always delivered
            while (!WRITE_QUEUE.offer(sentinel)) {
                Object evicted = WRITE_QUEUE.poll();
                if (evicted instanceof FrameSlot fs) FREE_FRAMES.offer(fs);
                else if (evicted instanceof EventSlot es) FREE_EVENTS.offer(es);
            }
            joinTarget = writerThread;
        }
        if (joinTarget != null && Thread.currentThread() != joinTarget) {
            try {
                joinTarget.join(1500L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    public static boolean shouldSampleNow() {
        if (!recording) return false;
        long now = System.nanoTime();
        long intervalNs = (activeHz <= 10) ? 100_000_000L : 50_000_000L;
        if (lastSampleMonoNs == 0L || (now - lastSampleMonoNs) >= intervalNs) {
            lastSampleMonoNs = now;
            return true;
        }
        return false;
    }

    /** Borrows a pre-allocated FrameSlot with zero heap allocation; returns null if IO is backpressured. */
    public static FrameSlot beginFrameSlot() {
        if (!recording) return null;
        FrameSlot slot = FREE_FRAMES.poll();
        if (slot == null) {
            droppedFrames++;
            return null;
        }
        int dt = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, (System.nanoTime() - startMonoNs) / 1_000_000L));
        slot.reset(dt);
        return slot;
    }

    /** Returns only unchanged empty string after first encounter to avoid repeating UTF strings per tick. */
    public static String dedupEntityName(int entityId, String rawName) {
        if (rawName == null || rawName.isEmpty()) return "";
        String prev = CAPTURE_NAME_CACHE.get(entityId);
        if (rawName.equals(prev)) return "";
        if (CAPTURE_NAME_CACHE.size() > 512) {
            CAPTURE_NAME_CACHE.clear();
        }
        CAPTURE_NAME_CACHE.put(entityId, rawName);
        return rawName;
    }

    public static void submitFrameSlot(FrameSlot slot, long startCaptureNano) {
        if (slot == null) return;
        if (!recording || !WRITE_QUEUE.offer(slot)) {
            droppedFrames++;
            slot.count = 0;
            FREE_FRAMES.offer(slot);
            return;
        }
        recordedFrames++;
        long elapsed = Math.max(0L, System.nanoTime() - startCaptureNano);
        long prev = avgCaptureNs;
        avgCaptureNs = (prev == 0L) ? elapsed : ((prev * 7L + elapsed) >>> 3);
    }

    public static void recordEvent(byte evType, int entityId, double x, double y, double z, String label) {
        if (!recording) return;
        EventSlot es = FREE_EVENTS.poll();
        if (es == null) return;
        es.dtMs = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, (System.nanoTime() - startMonoNs) / 1_000_000L));
        es.evType = evType;
        es.entityId = entityId;
        es.qx = (int) Math.round(x * 32.0);
        es.qy = (int) Math.round(y * 32.0);
        es.qz = (int) Math.round(z * 32.0);
        es.label = sanitizeLabel(label, "", 48);
        if (!WRITE_QUEUE.offer(es)) {
            FREE_EVENTS.offer(es);
            return;
        }
        if (evType == EV_BOOKMARK) recordedBookmarks++;
        else if (evType == EV_KILL) recordedKills++;
        else if (evType == EV_TOTEM_POP) recordedPops++;
    }

    public static boolean bookmark(String label) {
        if (!recording) return false;
        recordEvent(EV_BOOKMARK, -1, 0.0, 64.0, 0.0, (label == null || label.isBlank()) ? "Bookmark #" + (recordedBookmarks + 1) : label);
        return true;
    }

    private static void drainStaleQueueSlots() {
        Object item;
        while ((item = WRITE_QUEUE.poll()) != null) {
            if (item instanceof FrameSlot fs) {
                fs.count = 0;
                FREE_FRAMES.offer(fs);
            } else if (item instanceof EventSlot es) {
                FREE_EVENTS.offer(es);
            }
        }
    }

    private static void runWriterLoop(Path replayDir, String fileName, Path tmpFile, Path finalFile,
                                      int hz, long startedAtMs, String worldName, String playerName) {
        int frames = 0;
        int peakEntities = 0;
        int events = 0;
        int hits = 0;
        int pops = 0;
        int kills = 0;
        int deaths = 0;
        int bookmarks = 0;
        int lastDtMs = 0;
        StopSentinel stop = null;

        try (DataOutputStream out = new DataOutputStream(new BufferedOutputStream(
                new GZIPOutputStream(Files.newOutputStream(tmpFile), 16384), 16384))) {
            out.writeByte('L');
            out.writeByte('C');
            out.writeByte('R');
            out.writeByte('1');
            out.writeByte(1); // format version
            out.writeByte(hz & 0xFF);
            out.writeLong(startedAtMs);
            out.writeUTF(worldName);
            out.writeUTF(playerName);

            while (true) {
                Object msg = WRITE_QUEUE.poll(150L, TimeUnit.MILLISECONDS);
                if (msg == null) {
                    if (!recording && WRITE_QUEUE.isEmpty()) break;
                    continue;
                }
                if (msg instanceof StopSentinel s) {
                    stop = s;
                    break;
                }
                if (msg instanceof FrameSlot fs) {
                    try {
                        out.writeByte(1);
                        out.writeInt(fs.dtMs);
                        out.writeShort(fs.count);
                        for (int i = 0; i < fs.count; i++) {
                            EntitySnap e = fs.entities[i];
                            out.writeInt(e.id);
                            out.writeByte(e.kind);
                            out.writeInt(e.qx);
                            out.writeInt(e.qy);
                            out.writeInt(e.qz);
                            out.writeByte(e.yaw);
                            out.writeByte(e.pitch);
                            out.writeByte(e.flags);
                            out.writeShort(e.hpFixed);
                            out.writeUTF(e.name != null ? e.name : "");
                            e.name = "";
                        }
                        frames++;
                        if (fs.count > peakEntities) peakEntities = fs.count;
                        if (fs.dtMs > lastDtMs) lastDtMs = fs.dtMs;
                    } finally {
                        fs.count = 0;
                        FREE_FRAMES.offer(fs);
                    }
                } else if (msg instanceof EventSlot es) {
                    try {
                        out.writeByte(2);
                        out.writeInt(es.dtMs);
                        out.writeByte(es.evType);
                        out.writeInt(es.entityId);
                        out.writeInt(es.qx);
                        out.writeInt(es.qy);
                        out.writeInt(es.qz);
                        out.writeUTF(es.label != null ? es.label : "");
                        events++;
                        if (es.evType == EV_HIT) hits++;
                        else if (es.evType == EV_TOTEM_POP) pops++;
                        else if (es.evType == EV_KILL) kills++;
                        else if (es.evType == EV_DEATH) deaths++;
                        else if (es.evType == EV_BOOKMARK) bookmarks++;
                        if (es.dtMs > lastDtMs) lastDtMs = es.dtMs;
                    } finally {
                        es.label = "";
                        FREE_EVENTS.offer(es);
                    }
                }
            }
            out.flush();
        } catch (Throwable ignored) {
        }

        try {
            if (Files.exists(tmpFile)) {
                if (frames == 0 && events == 0) {
                    Files.deleteIfExists(tmpFile);
                    return;
                }
                Files.move(tmpFile, finalFile, StandardCopyOption.REPLACE_EXISTING);
                long sizeBytes = Files.size(finalFile);
                long durMs = stop != null ? Math.max(stop.durationMs, lastDtMs) : lastDtMs;

                JsonObject meta = new JsonObject();
                meta.addProperty("file", fileName);
                meta.addProperty("world", worldName);
                meta.addProperty("player", playerName);
                meta.addProperty("startedAt", startedAtMs);
                meta.addProperty("durationMs", durMs);
                meta.addProperty("hz", hz);
                meta.addProperty("frames", frames);
                meta.addProperty("peakEntities", peakEntities);
                meta.addProperty("events", events);
                meta.addProperty("hits", hits);
                meta.addProperty("pops", pops);
                meta.addProperty("kills", kills);
                meta.addProperty("deaths", deaths);
                meta.addProperty("bookmarks", bookmarks);
                meta.addProperty("sizeBytes", sizeBytes);
                meta.addProperty("overheadUs", stop != null ? stop.overheadUs : avgOverheadUs());
                meta.addProperty("droppedFrames", stop != null ? stop.droppedFrames : droppedFrames);

                String stem = fileName.endsWith(".lcr") ? fileName.substring(0, fileName.length() - 4) : fileName;
                Path metaFile = replayDir.resolve(stem + ".meta.json");
                Files.writeString(metaFile, GSON.toJson(meta), StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {
        }
    }

    public static List<ReplaySummary> listReplays(Path replayDir) {
        List<ReplaySummary> out = new ArrayList<>();
        if (replayDir == null || !Files.isDirectory(replayDir)) return out;
        try (var stream = Files.list(replayDir)) {
            List<Path> lcrFiles = stream
                    .filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".lcr"))
                    .toList();
            for (Path lcr : lcrFiles) {
                String fname = lcr.getFileName().toString();
                String stem = fname.substring(0, fname.length() - 4);
                Path metaPath = replayDir.resolve(stem + ".meta.json");
                long size = 0L;
                long mtime = 0L;
                try {
                    size = Files.size(lcr);
                    mtime = Files.getLastModifiedTime(lcr).toMillis();
                } catch (IOException ignored) {
                }
                if (Files.isRegularFile(metaPath)) {
                    try {
                        JsonObject o = JsonParser.parseString(Files.readString(metaPath, StandardCharsets.UTF_8)).getAsJsonObject();
                        out.add(new ReplaySummary(
                                fname,
                                o.has("world") ? o.get("world").getAsString() : "World",
                                o.has("player") ? o.get("player").getAsString() : "Player",
                                o.has("startedAt") ? o.get("startedAt").getAsLong() : mtime,
                                o.has("durationMs") ? o.get("durationMs").getAsLong() : 0L,
                                o.has("frames") ? o.get("frames").getAsInt() : 0,
                                o.has("kills") ? o.get("kills").getAsInt() : 0,
                                o.has("pops") ? o.get("pops").getAsInt() : 0,
                                o.has("bookmarks") ? o.get("bookmarks").getAsInt() : 0,
                                o.has("sizeBytes") ? o.get("sizeBytes").getAsLong() : size,
                                o.has("overheadUs") ? o.get("overheadUs").getAsInt() : 0
                        ));
                        continue;
                    } catch (Throwable ignored) {
                    }
                }
                out.add(new ReplaySummary(fname, "Replay", "Player", mtime, 0L, 0, 0, 0, 0, size, 0));
            }
        } catch (IOException ignored) {
        }
        out.sort(Comparator.comparingLong((ReplaySummary r) -> r.startedAt).reversed());
        return out;
    }

    public static boolean deleteReplay(Path replayDir, String fileName) {
        if (replayDir == null || fileName == null || fileName.isBlank()) return false;
        String safe = Path.of(fileName).getFileName().toString();
        if (!safe.endsWith(".lcr")) return false;
        if (recording && safe.equals(activeFileName)) {
            stopRecording();
        }
        boolean removed = false;
        try {
            removed = Files.deleteIfExists(replayDir.resolve(safe));
            String stem = safe.substring(0, safe.length() - 4);
            Files.deleteIfExists(replayDir.resolve(stem + ".meta.json"));
        } catch (IOException ignored) {
        }
        return removed;
    }

    private static String sanitizeLabel(String raw, String fallback, int maxLen) {
        if (raw == null || raw.isBlank()) return fallback;
        String cleaned = raw.replaceAll("[\\r\\n\\t]+", " ").trim();
        if (cleaned.isEmpty()) return fallback;
        return cleaned.length() > maxLen ? cleaned.substring(0, maxLen) : cleaned;
    }
}
