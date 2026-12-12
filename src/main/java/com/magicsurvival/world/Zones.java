package com.magicsurvival.world;

import org.bukkit.Location;
import org.bukkit.World;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 元素生態域（設計書「追加：世界生成」）：純數學、可在任何執行緒呼叫。
 * 世界切成 640 格的大格，約六成大格有一塊生態域（佔野外約三成）；中心在大格內抖動，
 * 半徑 200–300 格、邊緣呈波浪狀。出生點 300 格內不出現。結果只依世界種子決定。
 */
public final class Zones {
    public static final List<String> ELEMENTS = List.of("fire", "ice", "lightning", "earth", "poison", "summon");
    static final int CELL = 640;
    static final double CHANCE = 0.62;
    static final double R_MIN = 200, R_MAX = 300, SPAWN_CLEAR = 300;
    /** 邊緣漸變寬度（格）。 */
    public static final double BLEND = 15;

    /** 主世界的生態域（插件啟用時設定）。 */
    public static volatile Zones MAIN;

    /** 一塊生態域。 */
    public record Zone(String element, double cx, double cz, double r, double p1, double p2, long seed) {
        /** 這個角度的實際半徑（波浪邊緣）。 */
        double radiusAt(double ang) {
            return r * (1 + 0.18 * Math.sin(3 * ang + p1) + 0.10 * Math.sin(5 * ang + p2));
        }
    }

    /** 查詢結果：所屬生態域與離邊緣多深（格，正值＝在裡面）。 */
    public record Hit(Zone zone, double inset) {
        public String element() { return zone.element(); }
        /** 0（邊緣）到 1（離邊緣 BLEND 格以上）。 */
        public double blend() { return Math.max(0, Math.min(1, inset / BLEND)); }
    }

    private final long seed;
    private final double spawnX, spawnZ;
    private final ConcurrentHashMap<Long, Zone> cells = new ConcurrentHashMap<>();
    private static final Zone NONE = new Zone("", 0, 0, 0, 0, 0, 0);

    public Zones(long seed, double spawnX, double spawnZ) {
        this.seed = seed;
        this.spawnX = spawnX;
        this.spawnZ = spawnZ;
    }

    public static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    static double unit(long h) { return (h >>> 11) * 0x1.0p-53; }

    private Zone cell(int gx, int gz) {
        long key = ((long) gx << 32) ^ (gz & 0xffffffffL);
        Zone z = cells.computeIfAbsent(key, k -> {
            long h = mix(seed ^ mix(gx * 0x9E3779B97F4A7C15L + gz * 0xC2B2AE3D27D4EB4FL + 0x5A4F4E45L));
            if (unit(h) >= CHANCE) return NONE;
            long h2 = mix(h + 1), h3 = mix(h + 2), h4 = mix(h + 3), h5 = mix(h + 4), h6 = mix(h + 5), h7 = mix(h + 6);
            double cx = gx * (double) CELL + CELL / 2.0 + (unit(h2) * 2 - 1) * 120;
            double cz = gz * (double) CELL + CELL / 2.0 + (unit(h3) * 2 - 1) * 120;
            double r = R_MIN + unit(h4) * (R_MAX - R_MIN);
            String el = ELEMENTS.get((int) Math.floor(unit(h5) * ELEMENTS.size()) % ELEMENTS.size());
            return new Zone(el, cx, cz, r, unit(h6) * Math.PI * 2, unit(h7) * Math.PI * 2, h);
        });
        return z == NONE ? null : z;
    }

    /** 這一點所在的生態域；不在任何域裡回傳 null。 */
    public Hit at(double x, double z) {
        if (Math.hypot(x - spawnX, z - spawnZ) < SPAWN_CLEAR) return null;
        int gx = (int) Math.floor(x / CELL), gz = (int) Math.floor(z / CELL);
        Hit best = null;
        double bestRatio = 1;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Zone zn = cell(gx + dx, gz + dz);
                if (zn == null) continue;
                double ddx = x - zn.cx(), ddz = z - zn.cz();
                double d = Math.hypot(ddx, ddz);
                double re = zn.radiusAt(Math.atan2(ddz, ddx));
                double ratio = d / re;
                if (ratio < bestRatio) { bestRatio = ratio; best = new Hit(zn, re - d); }
            }
        }
        if (best == null) return null;
        // 出生點保護圈邊緣也漸變
        double fromSpawn = Math.hypot(x - spawnX, z - spawnZ) - SPAWN_CLEAR;
        if (fromSpawn < best.inset()) best = new Hit(best.zone(), fromSpawn);
        return best;
    }

    /** 主世界某位置的生態域元素；不在域裡回傳 null。 */
    public static String elementAt(Location at) {
        Hit h = hitAt(at);
        return h == null || h.blend() <= 0 ? null : h.element();
    }

    public static Hit hitAt(Location at) {
        Zones z = MAIN;
        if (z == null || at == null || at.getWorld() == null) return null;
        World w = at.getWorld();
        if (w.getEnvironment() != World.Environment.NORMAL || w.getName().startsWith("ms_") || w.getSeed() != z.seed) return null;
        return z.at(at.getX(), at.getZ());
    }

    public static String name(String el) {
        return switch (el) {
            case "fire" -> "熾焰荒原";
            case "ice" -> "永凍冰原";
            case "lightning" -> "雷鳴高地";
            case "earth" -> "裂岩荒地";
            case "poison" -> "瘴毒沼澤";
            case "summon" -> "亡魂墓原";
            default -> "荒野";
        };
    }
}
