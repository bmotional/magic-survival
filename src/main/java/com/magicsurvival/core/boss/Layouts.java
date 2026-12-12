package com.magicsurvival.core.boss;

/** 新首領場地上會被招式用到的固定位置（ArenaBuilder 蓋場地、招式判定共用；座標相對場地中心）。 */
public final class Layouts {
    private Layouts() {}

    /** 阿拉克涅：織網洞的 6 根石柱（3×3，左上角座標）。 */
    public static final int[][] ARACHNE_PILLARS = ring(6, 13, 0);

    /** 斯卡蒂：北側高坡從 z=-half 升到 SKADI_SLOPE_Z；石柱一排在 z=SKADI_PILLAR_Z（3×3，左上角 x）。 */
    public static final int SKADI_SLOPE_Z = -20, SKADI_PILLAR_Z = -7;
    public static final int[] SKADI_PILLAR_X = {-25, -17, -9, -1, 7, 15, 23};

    /** 塞壬：中央斷桅（站在 3 格內不受歌聲影響）與 3 座礁岩棲台（3×3，左上角）。 */
    public static final double SIREN_MAST_SAFE = 3.0;
    public static final int[][] SIREN_PERCHES = ring(3, 13, -90);

    /** 耶夢加得：身體圍成的環（半徑）：開場、60% 收緊、30% 咬尾。 */
    public static final double[] JORM_RING = {54, 40, 28};

    /** 堤豐：環形矮牆內緣半徑與岩漿溝。 */
    public static final int TYPHON_WALL = 44, TYPHON_TRENCH_IN = 46, TYPHON_TRENCH_OUT = 50;

    /** 尼德霍格：3 條巨根（起點 x,z → 終點 x,z）。 */
    public static final int[][] NIDHOGG_ROOTS = {{-40, -20, 40, -20}, {-40, 16, 40, 16}, {-28, -12, 28, 8}};

    /** 一條巨根佔用的方塊（相對座標 x,y,z）：寬 3、中線高 2，每 12 格留 3 格缺口讓人走過去。 */
    public static java.util.List<int[]> rootCells(int[] r) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        java.util.Set<Long> seen = new java.util.HashSet<>();
        double dx = r[2] - r[0], dz = r[3] - r[1], len = Math.hypot(dx, dz);
        double ux = dx / len, uz = dz / len, sx = -uz, sz = ux;
        for (double t = 0; t <= len; t += 0.5) {
            if (((int) t) % 12 >= 9) continue;
            for (double s = -1; s <= 1; s += 0.5) {
                int x = (int) Math.round(r[0] + ux * t + sx * s), z = (int) Math.round(r[1] + uz * t + sz * s);
                int top = Math.abs(s) < 0.6 ? 1 : 0;
                for (int y = 0; y <= top; y++) if (seen.add(((long) x << 40) ^ ((long) y << 20) ^ (z & 0xFFFFF))) out.add(new int[]{x, y, z});
            }
        }
        return out;
    }

    private static int[][] ring(int n, int r, int startDeg) {
        int[][] out = new int[n][2];
        for (int i = 0; i < n; i++) {
            double a = Math.toRadians(startDeg + i * 360.0 / n);
            out[i][0] = (int) Math.round(Math.cos(a) * r) - 1;
            out[i][1] = (int) Math.round(Math.sin(a) * r) - 1;
        }
        return out;
    }

    /** 3×3 柱子的中心（相對座標）。 */
    public static double[] mid(int[] p) { return new double[]{p[0] + 1.5, p[1] + 1.5}; }
}
