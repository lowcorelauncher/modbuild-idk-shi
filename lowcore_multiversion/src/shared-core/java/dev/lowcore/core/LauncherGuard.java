package dev.lowcore.core;

import net.fabricmc.loader.api.FabricLoader;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/**
 * Multi-point startup & runtime guard verifying that the game process was launched by LowCore Client.
 * Protected classes check independent state gates across init, module ticking, optimization engine, and GUI.
 */
public final class LauncherGuard {
    private static final byte[] A = {
            (byte) 0xD0, (byte) 0x09, (byte) 0xC3, (byte) 0x1A, (byte) 0x81, (byte) 0x57, (byte) 0x80, (byte) 0xBF,
            (byte) 0xF5, (byte) 0xEA, (byte) 0x69, (byte) 0xC3, (byte) 0x22, (byte) 0x15, (byte) 0x5C, (byte) 0xA1,
            (byte) 0x8B, (byte) 0xC7, (byte) 0x27, (byte) 0x84, (byte) 0xFC, (byte) 0xC2, (byte) 0xD1, (byte) 0x19,
            (byte) 0x69, (byte) 0xE7, (byte) 0x0D, (byte) 0x6A, (byte) 0xC0, (byte) 0x8D, (byte) 0x05, (byte) 0x11
    };
    private static final byte[] B = {
            (byte) 0xD5, (byte) 0x2D, (byte) 0x6E, (byte) 0x71, (byte) 0x0E, (byte) 0x3E, (byte) 0x89, (byte) 0x16,
            (byte) 0x2F, (byte) 0xA8, (byte) 0x76, (byte) 0x2C, (byte) 0xFD, (byte) 0xEC, (byte) 0x5F, (byte) 0xE1,
            (byte) 0x59, (byte) 0x4B, (byte) 0x20, (byte) 0x87, (byte) 0xDD, (byte) 0xBA, (byte) 0xD5, (byte) 0xA3,
            (byte) 0x92, (byte) 0x00, (byte) 0x38, (byte) 0xBA, (byte) 0xBB, (byte) 0x86, (byte) 0x4A, (byte) 0x5A
    };

    private static final long SEAL_EXPECT = 0x5F3A9C1284E7D063L;
    private static final long SEAL_MASK = 0x19B42E71C308A54FL;
    private static final int EPOCH_EXPECT = 0x5F3A9C12 ^ 0x4A29E1C7;

    private static final long PREM_EXPECT = 0x7E4B2D91C6038A51L;
    private static final long PREM_MASK = 0x3A81E5F092476D1BL;
    private static final int PREM_EPOCH_EXPECT = 0x7E4B2D91 ^ 0x519A3C24;

    private static volatile long gateState = 0x2849103A5C7E9012L;
    private static volatile int gateEpoch = 0;
    private static volatile long premState = 0x1122334455667788L;
    private static volatile int premEpoch = 0;
    private static volatile String signedUser = "";

    private LauncherGuard() {}

    public static boolean isAuthorized() {
        return (gateState ^ SEAL_MASK) == SEAL_EXPECT && gateEpoch == EPOCH_EXPECT;
    }

    public static boolean isPremium() {
        return isAuthorized()
                && (premState ^ PREM_MASK) == PREM_EXPECT
                && premEpoch == PREM_EPOCH_EXPECT;
    }

    public static boolean checkPremiumGate(int salt) {
        if (!isAuthorized()) {
            verifyOrThrow();
        }
        if (!isPremium()) return false;
        return ((int) ((premState ^ PREM_MASK) >>> (salt & 15)) ^ salt) == ((int) (PREM_EXPECT >>> (salt & 15)) ^ salt);
    }

    public static String signedUsername() {
        return signedUser == null ? "" : signedUser;
    }

    public static boolean isPremiumForPlayer(String playerName) {
        if (!isPremium()) return false;
        String su = signedUser;
        if (su == null || su.isBlank() || playerName == null || playerName.isBlank()) {
            return true;
        }
        return su.equalsIgnoreCase(playerName.trim());
    }

    public static boolean checkGate(int salt) {
        if (!isAuthorized()) {
            verifyOrThrow();
        }
        return ((int) ((gateState ^ SEAL_MASK) >>> (salt & 15)) ^ salt) == ((int) (SEAL_EXPECT >>> (salt & 15)) ^ salt);
    }

    public static void verifyOrThrow() {
        if (isAuthorized()) return;

        if (FabricLoader.getInstance().isDevelopmentEnvironment()) {
            gateState = SEAL_EXPECT ^ SEAL_MASK;
            gateEpoch = EPOCH_EXPECT;
            String devTier = readParam("LOWCORE_LAUNCH_TIER", "lowcore.launch.tier");
            String devUser = readParam("LOWCORE_LAUNCH_USER", "lowcore.launch.user");
            if ("1".equals(devTier)) {
                premState = PREM_EXPECT ^ PREM_MASK;
                premEpoch = PREM_EPOCH_EXPECT;
                signedUser = devUser != null ? devUser : "";
            } else {
                premState = 0L;
                premEpoch = 0;
                signedUser = "";
            }
            return;
        }

        String failure = verifyLaunchHandshake();
        if (failure == null) {
            gateState = SEAL_EXPECT ^ SEAL_MASK;
            gateEpoch = EPOCH_EXPECT;
            return;
        }

        gateState = 0L;
        gateEpoch = -1;
        premState = 0L;
        premEpoch = 0;
        signedUser = "";
        System.err.println("[LowCore/LauncherGuard] Launch verification failed (" + failure
                + "). Make sure you launch with the latest LowCore Client (updated core/game_launcher.py).");
        throw new IllegalStateException(
                "LowCore Mod can only run when launched through LowCore Client (" + failure + ")."
        );
    }

    private static String readParam(String envKey, String propKey) {
        String val = System.getenv(envKey);
        if (val == null || val.isBlank()) {
            val = System.getProperty(propKey);
        }
        return (val == null || val.isBlank()) ? null : val.trim();
    }

    private static String verifyLaunchHandshake() {
        try {
            String tsStr = readParam("LOWCORE_LAUNCH_TS", "lowcore.launch.ts");
            String nonce = readParam("LOWCORE_LAUNCH_NONCE", "lowcore.launch.nonce");
            String sigHex = readParam("LOWCORE_LAUNCH_SIG", "lowcore.launch.sig");
            String tierStr = readParam("LOWCORE_LAUNCH_TIER", "lowcore.launch.tier");
            String userStr = readParam("LOWCORE_LAUNCH_USER", "lowcore.launch.user");

            if (tsStr == null || nonce == null || sigHex == null) {
                return "missing launch token";
            }
            if (nonce.length() < 16 || nonce.length() > 64 || sigHex.length() != 64) {
                return "malformed launch token";
            }

            long ts = Long.parseLong(tsStr);
            long now = System.currentTimeMillis() / 1000L;
            if (now - ts > 600L || ts - now > 300L) {
                return "expired launch token";
            }

            byte[] key = new byte[A.length];
            for (int i = 0; i < A.length; i++) {
                key[i] = (byte) (A[i] ^ B[i]);
            }

            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key, "HmacSHA256"));
            byte[] provided = hexToBytes(sigHex);
            if (provided == null) {
                return "malformed launch signature";
            }

            if (tierStr != null && userStr != null) {
                if ((!"0".equals(tierStr) && !"1".equals(tierStr)) || userStr.length() > 64) {
                    return "malformed tier claim";
                }
                String payload = tsStr + ":" + nonce + ":" + tierStr + ":" + userStr;
                byte[] expected = mac.doFinal(payload.getBytes(StandardCharsets.UTF_8));
                if (MessageDigest.isEqual(expected, provided)) {
                    boolean wantPrem = "1".equals(tierStr);
                    premState = wantPrem ? (PREM_EXPECT ^ PREM_MASK) : 0L;
                    premEpoch = wantPrem ? PREM_EPOCH_EXPECT : 0;
                    signedUser = userStr;
                    return null;
                }
                return "signature mismatch";
            }

            // Legacy 2-part launch token fallback (Free tier only)
            byte[] expected = mac.doFinal((tsStr + ":" + nonce).getBytes(StandardCharsets.UTF_8));
            if (MessageDigest.isEqual(expected, provided)) {
                premState = 0L;
                premEpoch = 0;
                signedUser = "";
                return null;
            }
            return "signature mismatch";
        } catch (Throwable t) {
            return "verification error: " + t.getClass().getSimpleName();
        }
    }

    private static byte[] hexToBytes(String hex) {
        int len = hex.length();
        if ((len & 1) != 0) return null;
        byte[] out = new byte[len / 2];
        for (int i = 0; i < len; i += 2) {
            int hi = Character.digit(hex.charAt(i), 16);
            int lo = Character.digit(hex.charAt(i + 1), 16);
            if (hi < 0 || lo < 0) return null;
            out[i / 2] = (byte) ((hi << 4) + lo);
        }
        return out;
    }
}
