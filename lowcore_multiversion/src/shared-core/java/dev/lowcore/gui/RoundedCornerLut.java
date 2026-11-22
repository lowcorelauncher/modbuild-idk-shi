package dev.lowcore.gui;

/**
 * Precomputed 2D SDF anti-aliased rounded-corner & circle lookup tables.
 * Eliminates all per-frame Math.sqrt() calls and minimizes ctx.fill() draw calls
 * while preserving smooth anti-aliased rounded corners, borders, and circles.
 */
public final class RoundedCornerLut {
    public static final int MAX_RADIUS = 24;

    // For each radius r in [1..MAX_RADIUS] and row i in [0..r-1]:
    // solidStart[r][i] = first fully-opaque pixel column from the corner edge
    // aaPx[r][i]       = single outer anti-aliased pixel column (-1 if none)
    // aaCov[r][i]      = alpha multiplier [0..255] for aaPx[r][i]
    // borderOuter[r][i]= outer border pixel column (full/strong alpha)
    // borderCov[r][i]  = alpha multiplier [0..255] for borderOuter[r][i]
    // borderInPx[r][i] = optional inner AA pixel column (-1 if none)
    // borderInCov[r][i]= alpha multiplier [0..255] for borderInPx[r][i]
    public static final int[][] SOLID_START = new int[MAX_RADIUS + 1][];
    public static final int[][] AA_PX = new int[MAX_RADIUS + 1][];
    public static final int[][] AA_COV = new int[MAX_RADIUS + 1][];

    public static final int[][] BORDER_PX = new int[MAX_RADIUS + 1][];
    public static final int[][] BORDER_COV = new int[MAX_RADIUS + 1][];
    public static final int[][] BORDER_AA_PX = new int[MAX_RADIUS + 1][];
    public static final int[][] BORDER_AA_COV = new int[MAX_RADIUS + 1][];

    // Precomputed circle half-widths & outer AA coverage for radius 1..MAX_RADIUS, row dy in [0..r]
    public static final int[][] CIRCLE_SPAN = new int[MAX_RADIUS + 1][];
    public static final int[][] CIRCLE_AA_COV = new int[MAX_RADIUS + 1][];

    static {
        for (int r = 1; r <= MAX_RADIUS; r++) {
            SOLID_START[r] = new int[r];
            AA_PX[r] = new int[r];
            AA_COV[r] = new int[r];
            BORDER_PX[r] = new int[r];
            BORDER_COV[r] = new int[r];
            BORDER_AA_PX[r] = new int[r];
            BORDER_AA_COV[r] = new int[r];

            double rIn = Math.max(0.0, r - 0.5);
            double rOut = r + 0.5;
            double rMid = r - 0.5;

            for (int i = 0; i < r; i++) {
                double dy = r - (i + 0.5);
                double dySq = dy * dy;

                int solid = (dy >= rIn) ? r
                        : Math.max(0, Math.min(r, (int) Math.ceil(r - 0.5 - Math.sqrt(rIn * rIn - dySq))));
                SOLID_START[r][i] = solid;

                // Single sharpest outer AA pixel immediately left of solidStart
                int apx = solid - 1;
                if (apx >= 0) {
                    double dx = r - (apx + 0.5);
                    double cov = rOut - Math.sqrt(dx * dx + dySq);
                    if (cov > 0.05) {
                        AA_PX[r][i] = apx;
                        AA_COV[r][i] = Math.min(255, Math.max(12, (int) Math.round(Math.min(1.0, cov) * 255.0)));
                    } else {
                        AA_PX[r][i] = -1;
                    }
                } else {
                    AA_PX[r][i] = -1;
                }

                // Rounded border: find primary stroke pixel closest to radius rMid and 1 AA neighbor
                int bestPx = -1;
                double bestCov = 0.0;
                int secPx = -1;
                double secCov = 0.0;
                for (int px = 0; px < r; px++) {
                    double dx = r - (px + 0.5);
                    double dist = Math.sqrt(dx * dx + dySq);
                    double cov = 1.0 - Math.abs(dist - rMid);
                    if (cov > 0.10) {
                        if (cov > bestCov) {
                            secPx = bestPx;
                            secCov = bestCov;
                            bestPx = px;
                            bestCov = cov;
                        } else if (cov > secCov) {
                            secPx = px;
                            secCov = cov;
                        }
                    }
                }
                BORDER_PX[r][i] = bestPx;
                BORDER_COV[r][i] = bestPx >= 0 ? Math.min(255, Math.max(16, (int) Math.round(Math.min(1.0, bestCov) * 255.0))) : 0;
                BORDER_AA_PX[r][i] = (secPx >= 0 && secCov > 0.16) ? secPx : -1;
                BORDER_AA_COV[r][i] = BORDER_AA_PX[r][i] >= 0 ? Math.min(255, Math.max(16, (int) Math.round(Math.min(1.0, secCov) * 255.0))) : 0;
            }

            // Circle LUT: for vertical offset dy in [0..r]
            CIRCLE_SPAN[r] = new int[r + 1];
            CIRCLE_AA_COV[r] = new int[r + 1];
            for (int dy = 0; dy <= r; dy++) {
                double fdy = dy;
                double maxX = (fdy >= r) ? 0.0 : Math.sqrt((double) r * r - fdy * fdy);
                int solidSpan = (int) Math.floor(maxX);
                CIRCLE_SPAN[r][dy] = solidSpan;
                double frac = maxX - solidSpan;
                CIRCLE_AA_COV[r][dy] = frac > 0.08 ? Math.min(255, Math.max(18, (int) Math.round(frac * 255.0))) : 0;
            }
        }
    }

    private RoundedCornerLut() {
    }
}
