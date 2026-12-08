package dev.lowcore.replay;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/**
 * LowCore Screen Video Recorder (Motion-JPEG .avi + combat/bookmark timeline .meta.json)
 * 100% FREE for all LowCore users.
 *
 * Captures scaled GPU framebuffer pixels via async OpenGL PBO ring on the render thread and
 * encodes standard RIFF Motion-JPEG (.avi) on a low-priority background thread with near-zero FPS impact.
 */
public final class ReplayEngine {
    public static final byte EV_HIT = 1;
    public static final byte EV_TOTEM_POP = 2;
    public static final byte EV_KILL = 3;
    public static final byte EV_DEATH = 4;
    public static final byte EV_BOOKMARK = 5;

    private static final int VIDEO_POOL_SIZE = 10;
    private static final int EVENT_POOL_SIZE = 64;
    private static final int WRITE_QUEUE_CAP = 48;
    private static final long MAX_AVI_BYTES = 1_500_000_000L; // Stay safely under 2GB RIFF v1 limit
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    public static final class VideoFrameSlot {
        public int width;
        public int height;
        public int dtMs;
        public ByteBuffer rgba;

        public ByteBuffer ensureCapacity(int w, int h) {
            int needed = w * h * 4;
            if (rgba == null || rgba.capacity() < needed) {
                rgba = ByteBuffer.allocateDirect(needed).order(ByteOrder.nativeOrder());
            }
            rgba.clear();
            rgba.limit(needed);
            this.width = w;
            this.height = h;
            return rgba;
        }
    }

    private static final class EventSlot {
        int dtMs;
        byte evType;
        String label = "";
    }

    private static final class StopSentinel {
        final long durationMs;
        final int overheadUs;
        final long droppedFrames;

        StopSentinel(long durationMs, int overheadUs, long droppedFrames) {
            this.durationMs = durationMs;
            this.overheadUs = overheadUs;
            this.droppedFrames = droppedFrames;
        }
    }

    private static final class AviIndexEntry {
        final long offsetFromMovi;
        final int size;

        AviIndexEntry(long offsetFromMovi, int size) {
            this.offsetFromMovi = offsetFromMovi;
            this.size = size;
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

    private static final ArrayBlockingQueue<VideoFrameSlot> FREE_VIDEO_SLOTS = new ArrayBlockingQueue<>(VIDEO_POOL_SIZE);
    private static final ArrayBlockingQueue<EventSlot> FREE_EVENTS = new ArrayBlockingQueue<>(EVENT_POOL_SIZE);
    private static final ArrayBlockingQueue<Object> WRITE_QUEUE = new ArrayBlockingQueue<>(WRITE_QUEUE_CAP);

    static {
        for (int i = 0; i < VIDEO_POOL_SIZE; i++) {
            FREE_VIDEO_SLOTS.offer(new VideoFrameSlot());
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
    private static volatile int activeFps = 20;
    private static volatile int activeMaxHeight = 720; // 0 = Native
    private static volatile int activeQualityPct = 78;
    private static volatile int lockedWidth = 0;
    private static volatile int lockedHeight = 0;
    private static volatile long startWallMs = 0L;
    private static volatile long startMonoNs = 0L;
    private static volatile long lastCaptureMonoNs = 0L;
    private static volatile long avgCaptureNs = 0L;
    private static volatile long droppedFrames = 0L;
    private static volatile int recordedFrames = 0;
    private static volatile int recordedBookmarks = 0;
    private static volatile int recordedKills = 0;
    private static volatile int recordedPops = 0;
    private static volatile long activeBytesWritten = 0L;
    private static volatile int activeMeasuredFps = 0;
    private static volatile String activeVideoFormat = "mp4";
    private static volatile boolean activeRecordAudio = true;
    private static volatile String activeAudioSource = "mic";
    private static volatile int activeAudioBitrate = 192;
    private static volatile boolean audioCaptureActive = false;
    private static volatile int capturedAudioSampleRate = 44100;
    private static volatile int capturedAudioChannels = 2;

    // Live Unrecorded REC Indicator preferences
    private static volatile boolean prefShowIndicator = true;
    private static volatile String prefIndicatorPos = "top_right";
    private static volatile String prefIndicatorStyle = "pill";
    private static volatile boolean prefShowTimer = true;
    private static volatile boolean prefShowFps = true;
    private static volatile boolean prefShowSize = true;
    private static volatile boolean prefShowStats = false;

    private static Thread writerThread;
    private static Thread audioThread;
    private static final Object LIFECYCLE_LOCK = new Object();

    private ReplayEngine() {
    }

    public static void updateIndicatorPrefs(boolean show, String pos, String style,
                                            boolean timer, boolean fps, boolean size, boolean stats) {
        prefShowIndicator = show;
        String cleanPos = (pos == null ? "top_right" : pos.trim().toLowerCase(Locale.ROOT).replace(' ', '_'));
        if (!cleanPos.equals("top_right") && !cleanPos.equals("top_left")
                && !cleanPos.equals("bottom_right") && !cleanPos.equals("bottom_left")) {
            cleanPos = "top_right";
        }
        prefIndicatorPos = cleanPos;
        String cleanStyle = (style == null ? "pill" : style.trim().toLowerCase(Locale.ROOT));
        if (!cleanStyle.equals("pill") && !cleanStyle.equals("compact") && !cleanStyle.equals("detailed")) {
            cleanStyle = "pill";
        }
        prefIndicatorStyle = cleanStyle;
        prefShowTimer = timer;
        prefShowFps = fps;
        prefShowSize = size;
        prefShowStats = stats;
    }

    public static boolean isIndicatorVisible() {
        return prefShowIndicator;
    }

    public static String indicatorPos() {
        return prefIndicatorPos;
    }

    public static String indicatorStyle() {
        return prefIndicatorStyle;
    }

    public static boolean indicatorShowTimer() {
        return prefShowTimer;
    }

    public static boolean indicatorShowFps() {
        return prefShowFps;
    }

    public static boolean indicatorShowSize() {
        return prefShowSize;
    }

    public static boolean indicatorShowStats() {
        return prefShowStats;
    }

    public static boolean isRecording() {
        return recording;
    }

    public static boolean isManualRecording() {
        return manualRecording;
    }

    public static int targetMaxHeight() {
        return activeMaxHeight;
    }

    public static int targetFps() {
        return activeFps;
    }

    public static int targetQualityPct() {
        return activeQualityPct;
    }

    public static int lockedWidth() {
        return lockedWidth;
    }

    public static int lockedHeight() {
        return lockedHeight;
    }

    public static void lockOutputDimensions(int width, int height) {
        if (lockedWidth == 0 || lockedHeight == 0) {
            lockedWidth = Math.max(16, (width + 1) & ~1);
            lockedHeight = Math.max(16, (height + 1) & ~1);
        }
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

    public static long liveBytesWritten() {
        return activeBytesWritten;
    }

    public static int actualFps() {
        return activeMeasuredFps;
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

    public static void noteDroppedFrame() {
        droppedFrames++;
    }

    public static void recordTriggerOverheadNs(long elapsedNs) {
        long safe = Math.max(0L, elapsedNs);
        long prev = avgCaptureNs;
        avgCaptureNs = (prev == 0L) ? safe : ((prev * 7L + safe) >>> 3);
    }

    public static String activeFileName() {
        return activeFileName;
    }

    public static Path replayDirectory(Path mcGameDir) {
        Path base = mcGameDir != null ? mcGameDir : Path.of(".");
        return base.resolve("lowcore_replays");
    }

    public static boolean startRecording(Path replayDir, String worldName, String playerName, int fps, boolean manual) {
        return startRecording(replayDir, worldName, playerName, fps, 720, 78, "MP4", true, "Mic", 192, manual);
    }

    public static boolean startRecording(Path replayDir, String worldName, String playerName,
                                         int fps, int maxHeight, boolean manual) {
        return startRecording(replayDir, worldName, playerName, fps, maxHeight, 78, "MP4", true, "Mic", 192, manual);
    }

    public static boolean startRecording(Path replayDir, String worldName, String playerName,
                                         int fps, int maxHeight, int qualityPct, boolean manual) {
        return startRecording(replayDir, worldName, playerName, fps, maxHeight, qualityPct, "MP4", true, "Mic", 192, manual);
    }

    public static boolean startRecording(Path replayDir, String worldName, String playerName,
                                         int fps, int maxHeight, int qualityPct,
                                         String videoFormat, boolean recordAudio, String audioSource, int audioBitrate,
                                         boolean manual) {
        synchronized (LIFECYCLE_LOCK) {
            if (recording) return true;
            try {
                Files.createDirectories(replayDir);
            } catch (IOException ignored) {
                return false;
            }
            if (writerThread != null && writerThread.isAlive()) {
                try {
                    writerThread.join(1500L);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            if (audioThread != null && audioThread.isAlive()) {
                audioCaptureActive = false;
                try {
                    audioThread.join(1000L);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            }
            drainStaleQueueSlots();

            int clampedFps = Math.max(10, Math.min(60, fps));
            int clampedMaxH;
            if (maxHeight <= 0) {
                clampedMaxH = 0; // Native
            } else if (maxHeight <= 540) {
                clampedMaxH = 480;
            } else if (maxHeight <= 860) {
                clampedMaxH = 720;
            } else {
                clampedMaxH = 1080;
            }
            int clampedQual = Math.max(50, Math.min(96, qualityPct));
            String normFmt = (videoFormat == null ? "mp4" : videoFormat.trim().toLowerCase(Locale.ROOT));
            if (!normFmt.equals("avi") && !normFmt.equals("mkv")) normFmt = "mp4";
            String normSrc = (audioSource == null ? "mic" : audioSource.trim().toLowerCase(Locale.ROOT));
            if (normSrc.equals("none") || normSrc.equals("off")) normSrc = "muted";
            if (!normSrc.equals("system") && !normSrc.equals("both") && !normSrc.equals("muted")) normSrc = "mic";
            boolean wantAudio = recordAudio && !normSrc.equals("muted");
            int clampedBitrate = Math.max(96, Math.min(320, audioBitrate));

            String stamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.ROOT).format(new Date());
            String baseName = "replay_" + stamp;
            int suffix = 1;
            while (Files.exists(replayDir.resolve(baseName + "." + normFmt))
                    || Files.exists(replayDir.resolve(baseName + ".avi"))
                    || Files.exists(replayDir.resolve(baseName + ".mp4"))
                    || Files.exists(replayDir.resolve(baseName + ".mkv"))) {
                baseName = "replay_" + stamp + "_" + suffix++;
            }
            String fileName = baseName + "." + normFmt;
            String safeWorld = sanitizeLabel(worldName, "World", 64);
            String safePlayer = sanitizeLabel(playerName, "Player", 32);

            activeFileName = fileName;
            activeWorld = safeWorld;
            activePlayer = safePlayer;
            activeFps = clampedFps;
            activeMaxHeight = clampedMaxH;
            activeQualityPct = clampedQual;
            activeVideoFormat = normFmt;
            activeRecordAudio = wantAudio;
            activeAudioSource = normSrc;
            activeAudioBitrate = clampedBitrate;
            capturedAudioSampleRate = 44100;
            capturedAudioChannels = 2;
            lockedWidth = 0;
            lockedHeight = 0;
            startWallMs = System.currentTimeMillis();
            startMonoNs = System.nanoTime();
            lastCaptureMonoNs = 0L;
            avgCaptureNs = 0L;
            droppedFrames = 0L;
            recordedFrames = 0;
            recordedBookmarks = 0;
            recordedKills = 0;
            recordedPops = 0;
            activeBytesWritten = 0L;
            activeMeasuredFps = 0;
            manualRecording = manual;
            recording = true;

            Path tmpAviFile = replayDir.resolve(baseName + ".raw.avi.tmp");
            Path tmpWavFile = wantAudio ? replayDir.resolve(baseName + ".wav.tmp") : null;
            if (wantAudio && tmpWavFile != null) {
                audioCaptureActive = true;
                final Path wavTarget = tmpWavFile;
                final String srcFinal = normSrc;
                Thread at = new Thread(() -> runAudioCaptureLoop(wavTarget, srcFinal), "LowCore-AudioCapture");
                at.setDaemon(true);
                at.setPriority(Thread.MIN_PRIORITY + 2);
                audioThread = at;
                at.start();
            } else {
                audioCaptureActive = false;
                audioThread = null;
            }

            final String fBaseName = baseName;
            final String fFmt = normFmt;
            final String fAudioSrc = normSrc;
            final int fAudioBitrate = clampedBitrate;
            Thread t = new Thread(
                    () -> runVideoWriterLoop(replayDir, fBaseName, fFmt, tmpAviFile, tmpWavFile,
                            clampedFps, clampedQual, fAudioSrc, fAudioBitrate,
                            startWallMs, safeWorld, safePlayer),
                    "LowCore-VideoIO"
            );
            t.setDaemon(true);
            t.setPriority(Thread.MIN_PRIORITY + 2);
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
            audioCaptureActive = false;
            long durMs = Math.max(0L, (System.nanoTime() - startMonoNs) / 1_000_000L);
            StopSentinel sentinel = new StopSentinel(durMs, avgOverheadUs(), droppedFrames);
            while (!WRITE_QUEUE.offer(sentinel)) {
                Object evicted = WRITE_QUEUE.poll();
                if (evicted instanceof VideoFrameSlot vfs) FREE_VIDEO_SLOTS.offer(vfs);
                else if (evicted instanceof EventSlot es) FREE_EVENTS.offer(es);
            }
            joinTarget = writerThread;
        }
        if (joinTarget != null && Thread.currentThread() != joinTarget) {
            try {
                joinTarget.join(2500L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
        activeBytesWritten = 0L;
        activeMeasuredFps = 0;
    }

    public static boolean shouldCaptureVideoFrameNow() {
        if (!recording) return false;
        long now = System.nanoTime();
        long intervalNs = 1_000_000_000L / Math.max(10, activeFps);
        if (lastCaptureMonoNs == 0L || (now - lastCaptureMonoNs) >= intervalNs) {
            lastCaptureMonoNs = now;
            return true;
        }
        return false;
    }

    public static VideoFrameSlot borrowVideoFrameSlot(int width, int height) {
        int dt = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, (System.nanoTime() - startMonoNs) / 1_000_000L));
        return borrowVideoFrameSlot(width, height, dt);
    }

    public static VideoFrameSlot borrowVideoFrameSlot(int width, int height, int dtMs) {
        if (!recording || width <= 0 || height <= 0) return null;
        VideoFrameSlot slot = FREE_VIDEO_SLOTS.poll();
        if (slot == null) {
            droppedFrames++;
            return null;
        }
        lockOutputDimensions(width, height);
        slot.ensureCapacity(width, height);
        slot.dtMs = Math.max(0, dtMs);
        return slot;
    }

    public static void recycleVideoFrameSlot(VideoFrameSlot slot) {
        if (slot != null) {
            FREE_VIDEO_SLOTS.offer(slot);
        }
    }

    public static void submitVideoFrameSlot(VideoFrameSlot slot, long startCaptureNano) {
        if (slot == null) return;
        if (!recording || !WRITE_QUEUE.offer(slot)) {
            droppedFrames++;
            FREE_VIDEO_SLOTS.offer(slot);
            return;
        }
        recordedFrames++;
        if (startCaptureNano > 0L) {
            recordTriggerOverheadNs(System.nanoTime() - startCaptureNano);
        }
    }

    public static void recordEvent(byte evType, int entityId, double x, double y, double z, String label) {
        if (!recording) return;
        EventSlot es = FREE_EVENTS.poll();
        if (es == null) return;
        es.dtMs = (int) Math.max(0L, Math.min(Integer.MAX_VALUE, (System.nanoTime() - startMonoNs) / 1_000_000L));
        es.evType = evType;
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
        recordEvent(EV_BOOKMARK, -1, 0.0, 64.0, 0.0,
                (label == null || label.isBlank()) ? "Bookmark #" + (recordedBookmarks + 1) : label);
        return true;
    }

    private static void drainStaleQueueSlots() {
        Object item;
        while ((item = WRITE_QUEUE.poll()) != null) {
            if (item instanceof VideoFrameSlot vfs) {
                FREE_VIDEO_SLOTS.offer(vfs);
            } else if (item instanceof EventSlot es) {
                FREE_EVENTS.offer(es);
            }
        }
    }

    private static String eventKindName(byte evType) {
        return switch (evType) {
            case EV_HIT -> "HIT";
            case EV_TOTEM_POP -> "TOTEM_POP";
            case EV_KILL -> "KILL";
            case EV_DEATH -> "DEATH";
            case EV_BOOKMARK -> "BOOKMARK";
            default -> "EVENT";
        };
    }

    private static void runAudioCaptureLoop(Path wavFile, String audioSource) {
        TargetDataLine line = null;
        int sampleRate = 44100;
        int channels = 2;
        AudioFormat chosenFormat = null;
        try {
            AudioFormat stereo = new AudioFormat(44100.0f, 16, 2, true, false);
            AudioFormat mono = new AudioFormat(44100.0f, 16, 1, true, false);
            if ("system".equals(audioSource) || "both".equals(audioSource)) {
                for (Mixer.Info mi : AudioSystem.getMixerInfo()) {
                    String desc = (mi.getName() + " " + mi.getDescription()).toLowerCase(Locale.ROOT);
                    if (desc.contains("stereo mix") || desc.contains("loopback")
                            || desc.contains("what u hear") || desc.contains("monitor")
                            || desc.contains("wave out")) {
                        try {
                            Mixer m = AudioSystem.getMixer(mi);
                            DataLine.Info info2 = new DataLine.Info(TargetDataLine.class, stereo);
                            if (m.isLineSupported(info2)) {
                                line = (TargetDataLine) m.getLine(info2);
                                line.open(stereo, 8192);
                                chosenFormat = stereo;
                                channels = 2;
                                break;
                            }
                            DataLine.Info info1 = new DataLine.Info(TargetDataLine.class, mono);
                            if (m.isLineSupported(info1)) {
                                line = (TargetDataLine) m.getLine(info1);
                                line.open(mono, 4096);
                                chosenFormat = mono;
                                channels = 1;
                                break;
                            }
                        } catch (Throwable ignored) {
                            if (line != null) {
                                try { line.close(); } catch (Throwable ignored2) {}
                                line = null;
                            }
                        }
                    }
                }
            }
            if (line == null) {
                for (AudioFormat fmt : new AudioFormat[]{stereo, mono}) {
                    try {
                        DataLine.Info info = new DataLine.Info(TargetDataLine.class, fmt);
                        if (AudioSystem.isLineSupported(info)) {
                            line = (TargetDataLine) AudioSystem.getLine(info);
                            line.open(fmt, fmt.getChannels() * 4096);
                            chosenFormat = fmt;
                            channels = fmt.getChannels();
                            break;
                        }
                    } catch (Throwable ignored) {
                        if (line != null) {
                            try { line.close(); } catch (Throwable ignored2) {}
                            line = null;
                        }
                    }
                }
            }
            if (line == null || chosenFormat == null) return;
            capturedAudioSampleRate = sampleRate;
            capturedAudioChannels = channels;

            line.start();
            long dataBytes = 0L;
            long maxPcmBytes = 512L * 1024L * 1024L;
            byte[] buf = new byte[4096];
            try (OutputStream os = new BufferedOutputStream(Files.newOutputStream(wavFile), 65536)) {
                os.write(buildWavHeader(sampleRate, channels, 0));
                while (audioCaptureActive && dataBytes < maxPcmBytes) {
                    int n = line.read(buf, 0, buf.length);
                    if (n > 0) {
                        os.write(buf, 0, n);
                        dataBytes += n;
                    } else if (!audioCaptureActive) {
                        break;
                    } else {
                        try { Thread.sleep(10L); } catch (InterruptedException ignored) { break; }
                    }
                }
                os.flush();
            }
            if (dataBytes > 0L) {
                try (RandomAccessFile raf = new RandomAccessFile(wavFile.toFile(), "rw")) {
                    raf.seek(4L);
                    writeLeIntRaf(raf, (int) Math.min(Integer.MAX_VALUE, 36L + dataBytes));
                    raf.seek(40L);
                    writeLeIntRaf(raf, (int) Math.min(Integer.MAX_VALUE, dataBytes));
                }
            } else {
                Files.deleteIfExists(wavFile);
            }
        } catch (Throwable ignored) {
            try { Files.deleteIfExists(wavFile); } catch (IOException ignored2) {}
        } finally {
            if (line != null) {
                try { line.stop(); } catch (Throwable ignored) {}
                try { line.close(); } catch (Throwable ignored) {}
            }
        }
    }

    private static byte[] buildWavHeader(int sampleRate, int channels, int dataBytes) {
        int blockAlign = channels * 2;
        int byteRate = sampleRate * blockAlign;
        ByteBuffer b = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN);
        putFourCc(b, "RIFF");
        b.putInt(36 + dataBytes);
        putFourCc(b, "WAVE");
        putFourCc(b, "fmt ");
        b.putInt(16);
        b.putShort((short) 1);
        b.putShort((short) channels);
        b.putInt(sampleRate);
        b.putInt(byteRate);
        b.putShort((short) blockAlign);
        b.putShort((short) 16);
        putFourCc(b, "data");
        b.putInt(dataBytes);
        return b.array();
    }

    private static void runVideoWriterLoop(Path replayDir, String baseName, String targetFmt,
                                           Path tmpAviFile, Path tmpWavFile,
                                           int targetFps, int qualityPct, String audioSource, int audioBitrate,
                                           long startedAtMs, String worldName, String playerName) {
        int frames = 0;
        int events = 0;
        int hits = 0;
        int pops = 0;
        int kills = 0;
        int deaths = 0;
        int bookmarks = 0;
        int lastDtMs = 0;
        int outW = 0;
        int outH = 0;
        int effectiveRate = targetFps * 1000;
        StopSentinel stop = null;

        List<AviIndexEntry> index = new ArrayList<>(512);
        JsonArray eventsJson = new JsonArray();

        long avihPos = -1L;
        long strhPos = -1L;
        long moviSizePos = -1L;
        long moviTypePos = -1L;
        long bytesWritten = 0L;

        long fpsWindowStartMs = System.currentTimeMillis();
        int fpsWindowFrames = 0;

        BufferedImage bgrImg = null;
        byte[] bgrBytes = null;
        BufferedImage tmpResizeSrc = null;
        byte[] tmpResizeBytes = null;
        byte[] rgbaRowScratch = null;
        BufferedOutputStream outStream = null;
        ByteArrayOutputStream jpegBuf = new ByteArrayOutputStream(96 * 1024);

        ImageWriter jpegWriter = null;
        ImageWriteParam jpegParam = null;
        try {
            Iterator<ImageWriter> writers = ImageIO.getImageWritersByFormatName("jpeg");
            if (writers.hasNext()) {
                jpegWriter = writers.next();
                jpegParam = jpegWriter.getDefaultWriteParam();
                if (jpegParam.canWriteCompressed()) {
                    jpegParam.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
                    jpegParam.setCompressionQuality(Math.max(0.50f, Math.min(0.96f, qualityPct / 100.0f)));
                }
            }
        } catch (Throwable ignored) {
            jpegWriter = null;
        }

        try {
            outStream = new BufferedOutputStream(Files.newOutputStream(tmpAviFile), 128 * 1024);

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
                if (msg instanceof EventSlot es) {
                    try {
                        events++;
                        if (es.evType == EV_HIT) hits++;
                        else if (es.evType == EV_TOTEM_POP) pops++;
                        else if (es.evType == EV_KILL) kills++;
                        else if (es.evType == EV_DEATH) deaths++;
                        else if (es.evType == EV_BOOKMARK) bookmarks++;
                        if (es.dtMs > lastDtMs) lastDtMs = es.dtMs;
                        if (eventsJson.size() < 400) {
                            JsonObject eo = new JsonObject();
                            eo.addProperty("t", es.dtMs);
                            eo.addProperty("type", (int) es.evType);
                            eo.addProperty("kind", eventKindName(es.evType));
                            eo.addProperty("label", (es.label != null && !es.label.isEmpty()) ? es.label : eventKindName(es.evType));
                            eventsJson.add(eo);
                        }
                    } finally {
                        es.label = "";
                        FREE_EVENTS.offer(es);
                    }
                    continue;
                }
                if (msg instanceof VideoFrameSlot vfs) {
                    try {
                        if (bytesWritten >= MAX_AVI_BYTES) {
                            continue;
                        }
                        int fw = vfs.width;
                        int fh = vfs.height;
                        if (fw <= 0 || fh <= 0 || vfs.rgba == null) continue;

                        if (outW == 0 || outH == 0) {
                            outW = Math.max(16, (fw + 1) & ~1);
                            outH = Math.max(16, (fh + 1) & ~1);
                            bgrImg = new BufferedImage(outW, outH, BufferedImage.TYPE_3BYTE_BGR);
                            bgrBytes = ((DataBufferByte) bgrImg.getRaster().getDataBuffer()).getData();

                            byte[] hdr = buildAviHeader(outW, outH, targetFps);
                            avihPos = 32L;
                            strhPos = 108L;
                            moviSizePos = 216L;
                            moviTypePos = 220L;
                            outStream.write(hdr);
                            bytesWritten = hdr.length;
                            activeBytesWritten = bytesWritten;
                        }

                        ByteBuffer src = vfs.rgba;
                        src.rewind();
                        int rawLen = fw * fh * 4;
                        if (rgbaRowScratch == null || rgbaRowScratch.length < rawLen) {
                            rgbaRowScratch = new byte[rawLen];
                        }
                        src.get(rgbaRowScratch, 0, rawLen);

                        if (fw == outW && fh == outH) {
                            int srcStride = fw * 4;
                            int dstStride = outW * 3;
                            for (int y = 0; y < outH; y++) {
                                int sRow = (outH - 1 - y) * srcStride;
                                int dRow = y * dstStride;
                                int sRowEnd = sRow + srcStride;
                                int si = sRow;
                                int di = dRow;
                                while (si < sRowEnd) {
                                    bgrBytes[di] = rgbaRowScratch[si + 2];     // B
                                    bgrBytes[di + 1] = rgbaRowScratch[si + 1]; // G
                                    bgrBytes[di + 2] = rgbaRowScratch[si];     // R
                                    si += 4;
                                    di += 3;
                                }
                            }
                        } else {
                            if (tmpResizeSrc == null || tmpResizeSrc.getWidth() != fw || tmpResizeSrc.getHeight() != fh) {
                                tmpResizeSrc = new BufferedImage(fw, fh, BufferedImage.TYPE_3BYTE_BGR);
                                tmpResizeBytes = ((DataBufferByte) tmpResizeSrc.getRaster().getDataBuffer()).getData();
                            }
                            int srcStride = fw * 4;
                            int dstStride = fw * 3;
                            for (int y = 0; y < fh; y++) {
                                int sRow = (fh - 1 - y) * srcStride;
                                int dRow = y * dstStride;
                                int sRowEnd = sRow + srcStride;
                                int si = sRow;
                                int di = dRow;
                                while (si < sRowEnd) {
                                    tmpResizeBytes[di] = rgbaRowScratch[si + 2];
                                    tmpResizeBytes[di + 1] = rgbaRowScratch[si + 1];
                                    tmpResizeBytes[di + 2] = rgbaRowScratch[si];
                                    si += 4;
                                    di += 3;
                                }
                            }
                            Graphics2D g2 = bgrImg.createGraphics();
                            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                            g2.drawImage(tmpResizeSrc, 0, 0, outW, outH, null);
                            g2.dispose();
                        }

                        jpegBuf.reset();
                        if (jpegWriter != null) {
                            try (MemoryCacheImageOutputStream mcios = new MemoryCacheImageOutputStream(jpegBuf)) {
                                jpegWriter.setOutput(mcios);
                                jpegWriter.write(null, new IIOImage(bgrImg, null, null), jpegParam);
                                mcios.flush();
                            } catch (Throwable writerErr) {
                                jpegBuf.reset();
                                ImageIO.write(bgrImg, "jpg", jpegBuf);
                            } finally {
                                try {
                                    jpegWriter.setOutput(null);
                                } catch (Throwable ignored) {
                                }
                            }
                        } else {
                            ImageIO.write(bgrImg, "jpg", jpegBuf);
                        }

                        int jpgLen = jpegBuf.size();
                        if (jpgLen <= 0) continue;

                        long offsetFromMovi = bytesWritten - moviTypePos;
                        writeFourCcAndLeInt(outStream, '0', '0', 'd', 'c', jpgLen);
                        jpegBuf.writeTo(outStream);
                        bytesWritten += 8L + jpgLen;
                        if ((jpgLen & 1) != 0) {
                            outStream.write(0);
                            bytesWritten += 1L;
                        }
                        activeBytesWritten = bytesWritten;
                        index.add(new AviIndexEntry(offsetFromMovi, jpgLen));
                        frames++;
                        fpsWindowFrames++;
                        long nowWall = System.currentTimeMillis();
                        if (nowWall - fpsWindowStartMs >= 1000L) {
                            double secs = (nowWall - fpsWindowStartMs) / 1000.0;
                            activeMeasuredFps = (int) Math.round(fpsWindowFrames / Math.max(0.2, secs));
                            fpsWindowStartMs = nowWall;
                            fpsWindowFrames = 0;
                        }
                        if (vfs.dtMs > lastDtMs) lastDtMs = vfs.dtMs;
                    } finally {
                        FREE_VIDEO_SLOTS.offer(vfs);
                    }
                }
            }

            if (outStream != null && frames > 0) {
                long moviEndPos = bytesWritten;
                int idxByteLen = index.size() * 16;
                writeFourCcAndLeInt(outStream, 'i', 'd', 'x', '1', idxByteLen);
                byte[] entryBuf = new byte[16];
                ByteBuffer eb = ByteBuffer.wrap(entryBuf).order(ByteOrder.LITTLE_ENDIAN);
                for (AviIndexEntry ie : index) {
                    eb.clear();
                    eb.put((byte) '0').put((byte) '0').put((byte) 'd').put((byte) 'c');
                    eb.putInt(0x00000010); // AVIIF_KEYFRAME
                    eb.putInt((int) ie.offsetFromMovi);
                    eb.putInt(ie.size);
                    outStream.write(entryBuf);
                }
                bytesWritten += 8L + idxByteLen;
                outStream.flush();
                outStream.close();
                outStream = null;

                long durMs = stop != null ? Math.max(stop.durationMs, lastDtMs) : Math.max(1L, lastDtMs);
                int usPerFrame = (frames > 0 && durMs > 0)
                        ? (int) Math.max(16_000L, Math.min(250_000L, (durMs * 1000L) / frames))
                        : (1_000_000 / Math.max(1, targetFps));
                effectiveRate = (frames > 0 && durMs > 0)
                        ? (int) Math.max(1000L, Math.min(60000L, Math.round((frames * 1_000_000.0) / durMs)))
                        : (targetFps * 1000);

                try (RandomAccessFile raf = new RandomAccessFile(tmpAviFile.toFile(), "rw")) {
                    raf.seek(4L);
                    writeLeIntRaf(raf, (int) (bytesWritten - 8L));
                    raf.seek(avihPos);
                    writeLeIntRaf(raf, usPerFrame);
                    raf.seek(avihPos + 16L);
                    writeLeIntRaf(raf, frames);
                    raf.seek(strhPos + 24L);
                    writeLeIntRaf(raf, effectiveRate);
                    raf.seek(strhPos + 32L);
                    writeLeIntRaf(raf, frames);
                    raf.seek(moviSizePos);
                    writeLeIntRaf(raf, (int) (moviEndPos - moviTypePos));
                }
            }
        } catch (Throwable ignored) {
        } finally {
            if (jpegWriter != null) {
                try {
                    jpegWriter.dispose();
                } catch (Throwable ignored) {
                }
            }
            if (outStream != null) {
                try {
                    outStream.close();
                } catch (IOException ignored) {
                }
            }
        }

        audioCaptureActive = false;
        Thread atJoin = audioThread;
        if (atJoin != null && atJoin.isAlive()) {
            try {
                atJoin.join(2500L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }

        try {
            if (frames == 0 || !Files.exists(tmpAviFile)) {
                Files.deleteIfExists(tmpAviFile);
                if (tmpWavFile != null) Files.deleteIfExists(tmpWavFile);
                return;
            }

            boolean hasWav = tmpWavFile != null && Files.isRegularFile(tmpWavFile) && Files.size(tmpWavFile) > 44L;
            String actualExt = "avi";
            String actualFileName = baseName + ".avi";
            boolean actualHasAudio = false;
            Path finalFile = replayDir.resolve(actualFileName);

            String ffmpegExe = resolveFfmpegExecutable(replayDir);
            boolean muxedViaFfmpeg = false;
            if (ffmpegExe != null && (!"avi".equals(targetFmt) || hasWav)) {
                Path muxTmp = replayDir.resolve(baseName + ".mux." + targetFmt + ".tmp");
                try {
                    int crf = Math.max(16, Math.min(30, 32 - Math.round((qualityPct - 50) * 14.0f / 46.0f)));
                    List<String> cmd = new ArrayList<>();
                    cmd.add(ffmpegExe);
                    cmd.add("-y");
                    cmd.add("-loglevel");
                    cmd.add("error");
                    cmd.add("-i");
                    cmd.add(tmpAviFile.toString());
                    if (hasWav) {
                        cmd.add("-i");
                        cmd.add(tmpWavFile.toString());
                    }
                    if ("mp4".equals(targetFmt) || "mkv".equals(targetFmt)) {
                        cmd.add("-c:v");
                        cmd.add("libx264");
                        cmd.add("-preset");
                        cmd.add("veryfast");
                        cmd.add("-crf");
                        cmd.add(String.valueOf(crf));
                        cmd.add("-pix_fmt");
                        cmd.add("yuv420p");
                    } else {
                        cmd.add("-c:v");
                        cmd.add("copy");
                    }
                    if (hasWav) {
                        if ("avi".equals(targetFmt)) {
                            cmd.add("-c:a");
                            cmd.add("pcm_s16le");
                        } else {
                            cmd.add("-c:a");
                            cmd.add("aac");
                            cmd.add("-b:a");
                            cmd.add(audioBitrate + "k");
                        }
                        cmd.add("-shortest");
                    }
                    if ("mp4".equals(targetFmt)) {
                        cmd.add("-movflags");
                        cmd.add("+faststart");
                        cmd.add("-f");
                        cmd.add("mp4");
                    } else if ("mkv".equals(targetFmt)) {
                        cmd.add("-f");
                        cmd.add("matroska");
                    } else {
                        cmd.add("-f");
                        cmd.add("avi");
                    }
                    cmd.add(muxTmp.toString());

                    Process proc = new ProcessBuilder(cmd).redirectErrorStream(true).start();
                    boolean finished = proc.waitFor(120L, TimeUnit.SECONDS);
                    if (!finished) {
                        proc.destroyForcibly();
                    } else if (proc.exitValue() == 0 && Files.isRegularFile(muxTmp) && Files.size(muxTmp) > 0L) {
                        Path dest = replayDir.resolve(baseName + "." + targetFmt);
                        Files.move(muxTmp, dest, StandardCopyOption.REPLACE_EXISTING);
                        finalFile = dest;
                        actualExt = targetFmt;
                        actualFileName = baseName + "." + targetFmt;
                        actualHasAudio = hasWav;
                        muxedViaFfmpeg = true;
                    }
                } catch (Throwable ignored) {
                } finally {
                    try { Files.deleteIfExists(muxTmp); } catch (IOException ignored) {}
                }
            }

            if (!muxedViaFfmpeg) {
                if (hasWav) {
                    Path twoStreamTmp = replayDir.resolve(baseName + ".avi2.tmp");
                    if (muxTwoStreamAviWithWav(tmpAviFile, tmpWavFile, twoStreamTmp,
                            outW, outH, targetFps, effectiveRate, index,
                            capturedAudioSampleRate, capturedAudioChannels)) {
                        Files.move(twoStreamTmp, finalFile, StandardCopyOption.REPLACE_EXISTING);
                        actualHasAudio = true;
                    } else {
                        Files.deleteIfExists(twoStreamTmp);
                        Files.move(tmpAviFile, finalFile, StandardCopyOption.REPLACE_EXISTING);
                    }
                } else {
                    Files.move(tmpAviFile, finalFile, StandardCopyOption.REPLACE_EXISTING);
                }
            }

            Files.deleteIfExists(tmpAviFile);
            if (tmpWavFile != null) Files.deleteIfExists(tmpWavFile);

            activeFileName = actualFileName;
            long sizeBytes = Files.size(finalFile);
            long durMs = stop != null ? Math.max(stop.durationMs, lastDtMs) : lastDtMs;

            JsonObject meta = new JsonObject();
            meta.addProperty("format", actualExt);
            meta.addProperty("file", actualFileName);
            meta.addProperty("world", worldName);
            meta.addProperty("player", playerName);
            meta.addProperty("startedAt", startedAtMs);
            meta.addProperty("durationMs", durMs);
            meta.addProperty("hz", targetFps);
            meta.addProperty("fps", targetFps);
            meta.addProperty("width", outW);
            meta.addProperty("height", outH);
            meta.addProperty("frames", frames);
            meta.addProperty("hasAudio", actualHasAudio);
            meta.addProperty("audioSource", actualHasAudio ? audioSource : "muted");
            meta.addProperty("audioBitrate", audioBitrate);
            meta.addProperty("events", events);
            meta.addProperty("hits", hits);
            meta.addProperty("pops", pops);
            meta.addProperty("kills", kills);
            meta.addProperty("deaths", deaths);
            meta.addProperty("bookmarks", bookmarks);
            meta.addProperty("sizeBytes", sizeBytes);
            meta.addProperty("overheadUs", stop != null ? stop.overheadUs : avgOverheadUs());
            meta.addProperty("droppedFrames", stop != null ? stop.droppedFrames : droppedFrames);
            meta.add("eventsList", eventsJson);

            String stem = stripReplayExt(actualFileName);
            Path metaFile = replayDir.resolve(stem + ".meta.json");
            Files.writeString(metaFile, GSON.toJson(meta), StandardCharsets.UTF_8);
        } catch (Throwable ignored) {
            try { Files.deleteIfExists(tmpAviFile); } catch (IOException ignored2) {}
            if (tmpWavFile != null) {
                try { Files.deleteIfExists(tmpWavFile); } catch (IOException ignored2) {}
            }
        }
    }

    private static String resolveFfmpegExecutable(Path replayDir) {
        List<String> candidates = new ArrayList<>();
        String envFfmpeg = System.getenv("LOWCORE_FFMPEG");
        if (envFfmpeg != null && !envFfmpeg.isBlank()) candidates.add(envFfmpeg.trim());
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.isBlank()) {
            candidates.add(Path.of(localAppData, "LowCoreLauncher", "bin", "ffmpeg.exe").toString());
        }
        String userHome = System.getProperty("user.home");
        if (userHome != null && !userHome.isBlank()) {
            candidates.add(Path.of(userHome, "LowCoreLauncher", "bin", "ffmpeg.exe").toString());
            candidates.add(Path.of(userHome, ".lowcore", "bin", "ffmpeg").toString());
        }
        if (replayDir != null && replayDir.getParent() != null) {
            Path p = replayDir.getParent();
            candidates.add(p.resolve("bin/ffmpeg.exe").toString());
            candidates.add(p.resolve("bin/ffmpeg").toString());
        }
        candidates.add("ffmpeg");
        candidates.add("/usr/bin/ffmpeg");
        candidates.add("/usr/local/bin/ffmpeg");

        for (String c : candidates) {
            try {
                if (!"ffmpeg".equals(c) && !Files.isRegularFile(Path.of(c))) continue;
                Process p = new ProcessBuilder(c, "-version").redirectErrorStream(true).start();
                boolean ok = p.waitFor(3L, TimeUnit.SECONDS) && p.exitValue() == 0;
                if (ok) return c;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private static boolean muxTwoStreamAviWithWav(Path srcAvi, Path srcWav, Path outAvi,
                                                  int width, int height, int fps, int effectiveRate,
                                                  List<AviIndexEntry> videoIndex,
                                                  int sampleRate, int channels) {
        if (videoIndex == null || videoIndex.isEmpty()) return false;
        try {
            long wavSize = Files.size(srcWav);
            if (wavSize <= 44L) return false;
            long pcmTotal = wavSize - 44L;
            int blockAlign = Math.max(2, channels * 2);
            int byteRate = sampleRate * blockAlign;
            int numFrames = videoIndex.size();
            long bytesPerFrameRaw = Math.max(blockAlign, (byteRate * 1000L) / Math.max(1000, effectiveRate));
            int pcmChunkBytes = (int) ((bytesPerFrameRaw / blockAlign) * blockAlign);
            if (pcmChunkBytes < blockAlign) pcmChunkBytes = blockAlign;

            byte[] hdr = buildTwoStreamAviHeader(width, height, fps, effectiveRate, numFrames,
                    sampleRate, channels, (int) Math.min(Integer.MAX_VALUE, pcmTotal / blockAlign));

            final long avihPos = 32L;
            final long strh0Pos = 108L;
            final long strh1Pos = 232L;
            final long moviSizePos = 318L;
            final long moviTypePos = 322L;

            List<int[]> newIndex = new ArrayList<>(numFrames * 2);
            long bytesWritten = hdr.length;

            try (RandomAccessFile vidRaf = new RandomAccessFile(srcAvi.toFile(), "r");
                 InputStream wavIn = new BufferedInputStream(Files.newInputStream(srcWav), 65536);
                 OutputStream out = new BufferedOutputStream(Files.newOutputStream(outAvi), 131072)) {

                long skipped = 0L;
                while (skipped < 44L) {
                    long s = wavIn.skip(44L - skipped);
                    if (s <= 0) break;
                    skipped += s;
                }

                out.write(hdr);
                long pcmRemaining = pcmTotal;
                byte[] vBuf = new byte[65536];
                byte[] aBuf = new byte[pcmChunkBytes];

                for (AviIndexEntry ve : videoIndex) {
                    // Read frame payload from single-stream AVI (offsetFromMovi is relative to 'movi' fourCC; add 220 + 8)
                    long framePayloadPos = 220L + ve.offsetFromMovi + 8L;
                    vidRaf.seek(framePayloadPos);
                    if (vBuf.length < ve.size) vBuf = new byte[ve.size];
                    vidRaf.readFully(vBuf, 0, ve.size);

                    long vOff = bytesWritten - moviTypePos;
                    writeFourCcAndLeInt(out, '0', '0', 'd', 'c', ve.size);
                    out.write(vBuf, 0, ve.size);
                    bytesWritten += 8L + ve.size;
                    if ((ve.size & 1) != 0) {
                        out.write(0);
                        bytesWritten++;
                    }
                    newIndex.add(new int[]{0, (int) vOff, ve.size});

                    if (pcmRemaining >= blockAlign) {
                        int want = (int) Math.min(pcmRemaining, pcmChunkBytes);
                        int read = 0;
                        while (read < want) {
                            int n = wavIn.read(aBuf, read, want - read);
                            if (n <= 0) break;
                            read += n;
                        }
                        if (read > 0) {
                            long aOff = bytesWritten - moviTypePos;
                            writeFourCcAndLeInt(out, '0', '1', 'w', 'b', read);
                            out.write(aBuf, 0, read);
                            bytesWritten += 8L + read;
                            if ((read & 1) != 0) {
                                out.write(0);
                                bytesWritten++;
                            }
                            newIndex.add(new int[]{1, (int) aOff, read});
                            pcmRemaining -= read;
                        }
                    }
                }

                while (pcmRemaining >= blockAlign) {
                    int want = (int) Math.min(pcmRemaining, aBuf.length);
                    int n = wavIn.read(aBuf, 0, want);
                    if (n <= 0) break;
                    long aOff = bytesWritten - moviTypePos;
                    writeFourCcAndLeInt(out, '0', '1', 'w', 'b', n);
                    out.write(aBuf, 0, n);
                    bytesWritten += 8L + n;
                    if ((n & 1) != 0) {
                        out.write(0);
                        bytesWritten++;
                    }
                    newIndex.add(new int[]{1, (int) aOff, n});
                    pcmRemaining -= n;
                }

                long moviEndPos = bytesWritten;
                int idxByteLen = newIndex.size() * 16;
                writeFourCcAndLeInt(out, 'i', 'd', 'x', '1', idxByteLen);
                byte[] entryBuf = new byte[16];
                ByteBuffer eb = ByteBuffer.wrap(entryBuf).order(ByteOrder.LITTLE_ENDIAN);
                for (int[] ie : newIndex) {
                    eb.clear();
                    if (ie[0] == 0) {
                        eb.put((byte) '0').put((byte) '0').put((byte) 'd').put((byte) 'c');
                    } else {
                        eb.put((byte) '0').put((byte) '1').put((byte) 'w').put((byte) 'b');
                    }
                    eb.putInt(0x00000010);
                    eb.putInt(ie[1]);
                    eb.putInt(ie[2]);
                    out.write(entryBuf);
                }
                bytesWritten += 8L + idxByteLen;
                out.flush();

                try (RandomAccessFile raf = new RandomAccessFile(outAvi.toFile(), "rw")) {
                    raf.seek(4L);
                    writeLeIntRaf(raf, (int) (bytesWritten - 8L));
                    raf.seek(avihPos + 16L);
                    writeLeIntRaf(raf, numFrames);
                    raf.seek(strh0Pos + 32L);
                    writeLeIntRaf(raf, numFrames);
                    raf.seek(strh1Pos + 32L);
                    writeLeIntRaf(raf, (int) Math.min(Integer.MAX_VALUE, pcmTotal / blockAlign));
                    raf.seek(moviSizePos);
                    writeLeIntRaf(raf, (int) (moviEndPos - moviTypePos));
                }
                return true;
            }
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static byte[] buildTwoStreamAviHeader(int width, int height, int fps, int effectiveRate,
                                                  int numFrames, int sampleRate, int channels, int totalAudioSamples) {
        int blockAlign = channels * 2;
        int byteRate = sampleRate * blockAlign;
        int usPerFrame = 1_000_000_000 / Math.max(1000, effectiveRate);
        return buildTwoStreamAviHeaderExact(width, height, fps, effectiveRate, numFrames, sampleRate, channels, totalAudioSamples, usPerFrame, blockAlign, byteRate);
    }

    private static byte[] buildTwoStreamAviHeaderExact(int width, int height, int fps, int effectiveRate,
                                                       int numFrames, int sampleRate, int channels,
                                                       int totalAudioSamples, int usPerFrame,
                                                       int blockAlign, int byteRate) {
        // Total before movi data: 12(RIFF AVI ) + 8(LIST hdrl) + 294 + 12(LIST 0 movi) = 326 bytes
        ByteBuffer b = ByteBuffer.allocate(326).order(ByteOrder.LITTLE_ENDIAN);
        putFourCc(b, "RIFF");
        b.putInt(0);
        putFourCc(b, "AVI ");

        putFourCc(b, "LIST");
        b.putInt(294);
        putFourCc(b, "hdrl");

        putFourCc(b, "avih"); // at 24..31, payload at 32
        b.putInt(56);
        b.putInt(usPerFrame);
        b.putInt(fps * 120_000 + byteRate);
        b.putInt(0);
        b.putInt(0x00000110); // HASINDEX | ISINTERLEAVED
        b.putInt(numFrames);
        b.putInt(0);
        b.putInt(2); // dwStreams = 2
        b.putInt(1_048_576);
        b.putInt(width);
        b.putInt(height);
        b.putInt(0).putInt(0).putInt(0).putInt(0);

        // Video strl (size 116: 'strl'(4) + strh(64) + strf(48))
        putFourCc(b, "LIST");
        b.putInt(116);
        putFourCc(b, "strl");
        putFourCc(b, "strh"); // payload at 108
        b.putInt(56);
        putFourCc(b, "vids");
        putFourCc(b, "MJPG");
        b.putInt(0);
        b.putShort((short) 0).putShort((short) 0);
        b.putInt(0);
        b.putInt(1000);
        b.putInt(effectiveRate);
        b.putInt(0);
        b.putInt(numFrames);
        b.putInt(1_048_576);
        b.putInt(-1);
        b.putInt(0);
        b.putShort((short) 0).putShort((short) 0).putShort((short) width).putShort((short) height);

        putFourCc(b, "strf");
        b.putInt(40);
        b.putInt(40);
        b.putInt(width);
        b.putInt(height);
        b.putShort((short) 1);
        b.putShort((short) 24);
        putFourCc(b, "MJPG");
        b.putInt(width * height * 3);
        b.putInt(0).putInt(0).putInt(0).putInt(0);

        // Audio strl (size 94: 'strl'(4) + strh(64) + strf(26))
        putFourCc(b, "LIST");
        b.putInt(94);
        putFourCc(b, "strl");
        putFourCc(b, "strh"); // offset 224 + 8? Wait: 100(strh0 hdr) + 64 + 48 = 212! Let's check:
        // 0..11 RIFF, 12..23 LIST hdrl, 24..87 avih, 88..99 LIST strl0, 100..163 strh0(payload 108), 164..211 strf0,
        // 212..223 LIST strl1, 224..287 strh1(payload 232), 288..313 strf1(8+18=26), 314..325 LIST movi (size at 318, 'movi' at 322)!
        b.putInt(56);
        putFourCc(b, "auds");
        b.putInt(0);
        b.putInt(0);
        b.putShort((short) 0).putShort((short) 0);
        b.putInt(0);
        b.putInt(blockAlign);
        b.putInt(byteRate);
        b.putInt(0);
        b.putInt(totalAudioSamples);
        b.putInt(12288);
        b.putInt(-1);
        b.putInt(blockAlign);
        b.putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0);

        putFourCc(b, "strf");
        b.putInt(18);
        b.putShort((short) 1); // PCM
        b.putShort((short) channels);
        b.putInt(sampleRate);
        b.putInt(byteRate);
        b.putShort((short) blockAlign);
        b.putShort((short) 16);
        b.putShort((short) 0);

        putFourCc(b, "LIST");
        b.putInt(0);
        putFourCc(b, "movi");
        return b.array();
    }

    private static byte[] buildAviHeader(int width, int height, int fps) {
        ByteBuffer b = ByteBuffer.allocate(224).order(ByteOrder.LITTLE_ENDIAN);
        putFourCc(b, "RIFF");
        b.putInt(0);
        putFourCc(b, "AVI ");

        putFourCc(b, "LIST");
        b.putInt(192);
        putFourCc(b, "hdrl");

        putFourCc(b, "avih");
        b.putInt(56);
        b.putInt(1_000_000 / Math.max(1, fps));
        b.putInt(fps * 120_000);
        b.putInt(0);
        b.putInt(0x00000810);
        b.putInt(0);
        b.putInt(0);
        b.putInt(1);
        b.putInt(1_048_576);
        b.putInt(width);
        b.putInt(height);
        b.putInt(0).putInt(0).putInt(0).putInt(0);

        putFourCc(b, "LIST");
        b.putInt(116);
        putFourCc(b, "strl");

        putFourCc(b, "strh");
        b.putInt(56);
        putFourCc(b, "vids");
        putFourCc(b, "MJPG");
        b.putInt(0);
        b.putShort((short) 0);
        b.putShort((short) 0);
        b.putInt(0);
        b.putInt(1000);
        b.putInt(fps * 1000);
        b.putInt(0);
        b.putInt(0);
        b.putInt(1_048_576);
        b.putInt(-1);
        b.putInt(0);
        b.putShort((short) 0).putShort((short) 0).putShort((short) width).putShort((short) height);

        putFourCc(b, "strf");
        b.putInt(40);
        b.putInt(40);
        b.putInt(width);
        b.putInt(height);
        b.putShort((short) 1);
        b.putShort((short) 24);
        putFourCc(b, "MJPG");
        b.putInt(width * height * 3);
        b.putInt(0);
        b.putInt(0);
        b.putInt(0);
        b.putInt(0);

        putFourCc(b, "LIST");
        b.putInt(0);
        putFourCc(b, "movi");

        return b.array();
    }

    private static void putFourCc(ByteBuffer b, String s) {
        b.put((byte) s.charAt(0));
        b.put((byte) s.charAt(1));
        b.put((byte) s.charAt(2));
        b.put((byte) s.charAt(3));
    }

    private static void writeFourCcAndLeInt(OutputStream os, char c0, char c1, char c2, char c3, int val) throws IOException {
        os.write((byte) c0);
        os.write((byte) c1);
        os.write((byte) c2);
        os.write((byte) c3);
        os.write(val & 0xFF);
        os.write((val >>> 8) & 0xFF);
        os.write((val >>> 16) & 0xFF);
        os.write((val >>> 24) & 0xFF);
    }

    private static void writeLeIntRaf(RandomAccessFile raf, int val) throws IOException {
        raf.write(val & 0xFF);
        raf.write((val >>> 8) & 0xFF);
        raf.write((val >>> 16) & 0xFF);
        raf.write((val >>> 24) & 0xFF);
    }

    private static boolean isSupportedReplayFile(String fn) {
        String lower = fn.toLowerCase(Locale.ROOT);
        return lower.endsWith(".avi")
                || lower.endsWith(".mp4")
                || lower.endsWith(".mkv")
                || lower.endsWith(".webm")
                || lower.endsWith(".lcr");
    }

    private static String stripReplayExt(String fn) {
        int dot = fn.lastIndexOf('.');
        return dot > 0 ? fn.substring(0, dot) : fn;
    }

    public static List<ReplaySummary> listReplays(Path replayDir) {
        List<ReplaySummary> out = new ArrayList<>();
        if (replayDir == null || !Files.isDirectory(replayDir)) return out;
        try (var stream = Files.list(replayDir)) {
            List<Path> files = stream
                    .filter(p -> Files.isRegularFile(p) && isSupportedReplayFile(p.getFileName().toString()))
                    .toList();
            for (Path f : files) {
                String fname = f.getFileName().toString();
                String stem = stripReplayExt(fname);
                Path metaPath = replayDir.resolve(stem + ".meta.json");
                long size = 0L;
                long mtime = 0L;
                try {
                    size = Files.size(f);
                    mtime = Files.getLastModifiedTime(f).toMillis();
                } catch (IOException ignored) {
                }
                if (Files.isRegularFile(metaPath)) {
                    try {
                        JsonObject o = JsonParser.parseString(Files.readString(metaPath, StandardCharsets.UTF_8)).getAsJsonObject();
                        out.add(new ReplaySummary(
                                fname,
                                o.has("world") ? o.get("world").getAsString() : "Screen Capture",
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
                out.add(new ReplaySummary(fname, "Screen Capture", "Player", mtime, 0L, 0, 0, 0, 0, size, 0));
            }
        } catch (IOException ignored) {
        }
        out.sort(Comparator.comparingLong((ReplaySummary r) -> r.startedAt).reversed());
        return out;
    }

    public static boolean deleteReplay(Path replayDir, String fileName) {
        if (replayDir == null || fileName == null || fileName.isBlank()) return false;
        String safe = Path.of(fileName).getFileName().toString();
        if (!isSupportedReplayFile(safe)) return false;
        if (recording && safe.equals(activeFileName)) {
            stopRecording();
        }
        boolean removed = false;
        try {
            removed = Files.deleteIfExists(replayDir.resolve(safe));
            String stem = stripReplayExt(safe);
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
