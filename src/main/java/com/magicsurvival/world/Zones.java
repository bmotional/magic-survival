package com.magicsurvival.world;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Biome;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 元素生態域（設計書「追加：世界生成」，12/13 改溫度帶）：可在任何執行緒呼叫。
 * 世界切成 640 格的大格，多數大格有一塊域；中心在大格內抖動，半徑 200–300 格、邊緣呈波浪狀。
 * 原版生態分成熱、溫、寒三個溫度帶：每塊域依中心所在的溫度帶，從該帶的元素池抽元素，
 * 而且只蓋住同一溫度帶的原版地面（邊界跟著原版氣候線走，不會沙漠接雪原）。
 * 跨好幾帶的元素，在每一帶的權重是 1／帶數，讓各元素總量接近。出生點 300 格內不出現。
 * 結果只依世界種子決定。
 */
public final class Zones {
    public static final List<String> ELEMENTS = List.of("fire", "ice", "lightning", "earth", "poison", "summon");

    public enum Band { HOT, TEMPERATE, COLD }

    /** 原版生態取樣（傳回這一點原本的生態；不能用時為 null）。 */
    public interface Sampler { Biome biome(int x, int y, int z); }

    /** 各溫度帶能出的元素（召喚另由設定決定，開啟時三帶都能出）。 */
    static final Map<Band, List<String>> POOLS = new EnumMap<>(Map.of(
            Band.HOT, List.of("fire", "earth"),
            Band.TEMPERATE, List.of("poison", "earth", "lightning"),
            Band.COLD, List.of("ice", "lightning")));

    static final int CELL = 640;
    /** 一塊域只蓋住同溫度帶的地面，實際面積會比圓小，所以出現機率調高到 0.85，讓總量仍約三成。 */
    static final double CHANCE = 0.85;
    static final double R_MIN = 200, R_MAX = 300, SPAWN_CLEAR = 300;
    /** 邊緣漸變寬度（格）。 */
    public static final double BLEND = 15;

    /** 主世界的生態域（插件啟用時設定）。 */
    public static volatile Zones MAIN;

    /** 一塊生態域。 */
    public record Zone(String element, Band band, double cx, double cz, double r, double p1, double p2, long seed) {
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
    private final Sampler sampler;
    private final Map<Band, List<String>> pools = new EnumMap<>(Band.class);
    private final Map<Band, double[]> weights = new EnumMap<>(Band.class);
    private final ConcurrentHashMap<Long, Zone> cells = new ConcurrentHashMap<>();
    private static final Zone NONE = new Zone("", Band.TEMPERATE, 0, 0, 0, 0, 0, 0);

    /** sampler 為 null 時不分溫度帶（域隨機給一帶、整塊都塗）。 */
    public Zones(long seed, double spawnX, double spawnZ, Sampler sampler, boolean summon) {
        this.seed = seed;
        this.spawnX = spawnX;
        this.spawnZ = spawnZ;
        this.sampler = sampler;
        for (Band b : Band.values()) {
            List<String> l = new ArrayList<>(POOLS.get(b));
            if (summon) l.add("summon");
            pools.put(b, l);
        }
        // 權重＝1／這個元素出現在幾個溫度帶
        for (Band b : Band.values()) {
            List<String> l = pools.get(b);
            double[] w = new double[l.size()];
            for (int i = 0; i < l.size(); i++) {
                int n = 0;
                for (Band o : Band.values()) if (pools.get(o).contains(l.get(i))) n++;
                w[i] = 1.0 / n;
            }
            weights.put(b, w);
        }
    }

    /** 原版生態分溫度帶；海洋、河流、洞穴與非主世界生態回傳 null。 */
    public static Band band(Biome b) {
        if (b == null) return null;
        String k;
        try { k = b.getKey().getKey(); } catch (Throwable ex) { return null; }
        if (k.contains("ocean") || k.contains("river") || k.contains("dripstone") || k.contains("lush_caves") || k.contains("deep_dark")
                || k.contains("nether") || k.contains("crimson") || k.contains("warped") || k.contains("soul_sand") || k.contains("basalt")
                || k.contains("end") || k.equals("the_void")) return null;
        if (k.contains("desert") || k.contains("badlands") || k.contains("savanna") || k.contains("jungle") || k.contains("mangrove")) return Band.HOT;
        if (k.contains("snowy") || k.contains("frozen") || k.contains("ice_spikes") || k.contains("grove") || k.contains("jagged")
                || k.contains("taiga") || k.contains("windswept") || k.contains("stony_shore")) return Band.COLD;
        return Band.TEMPERATE;
    }

    private static final int[] SAMPLE_Y = {100, 140, 72};

    /** 這一欄原本的溫度帶（依種子，與區塊是否生成無關）；水域、取樣失敗回傳 null。 */
    public Band bandAt(int x, int z) {
        if (sampler == null) return null;
        for (int y : SAMPLE_Y) {
            Biome b;
            try { b = sampler.biome(x, y, z); } catch (Throwable ex) { return null; }
            if (b == null) return null;
            String k;
            try { k = b.getKey().getKey(); } catch (Throwable ex) { return null; }
            if (k.contains("ocean") || k.contains("river")) return null;
            Band bd = band(b);
            if (bd != null) return bd;          // 洞穴生態就換個高度再取一次
        }
        return null;
    }

    public boolean bands() { return sampler != null; }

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
            Band band = centerBand(cx, cz, r, h);
            if (band == null) return NONE;              // 中心一帶幾乎都是水
            List<String> pool = pools.get(band);
            double[] w = weights.get(band);
            double sum = 0;
            for (double v : w) sum += v;
            double pick = unit(h5) * sum;
            String el = pool.get(pool.size() - 1);
            for (int i = 0; i < w.length; i++) { pick -= w[i]; if (pick < 0) { el = pool.get(i); break; } }
            return new Zone(el, band, cx, cz, r, unit(h6) * Math.PI * 2, unit(h7) * Math.PI * 2, h);
        });
        return z == NONE ? null : z;
    }

    /** 中心與半徑一半處四點投票決定這塊域的溫度帶；全是水回傳 null。沒有取樣器時隨機給一帶。 */
    private Band centerBand(double cx, double cz, double r, long h) {
        if (sampler == null) return Band.values()[(int) Math.floor(unit(mix(h + 7)) * 3) % 3];
        int[] votes = new int[3];
        double[][] pts = {{0, 0}, {0.5, 0}, {-0.5, 0}, {0, 0.5}, {0, -0.5}};
        Band first = null;
        for (double[] pt : pts) {
            Band b = bandAt((int) Math.floor(cx + pt[0] * r), (int) Math.floor(cz + pt[1] * r));
            if (b == null) continue;
            if (first == null) first = b;
            votes[b.ordinal()]++;
        }
        if (first == null) return null;
        Band best = first;
        for (Band b : Band.values()) if (votes[b.ordinal()] > votes[best.ordinal()]) best = b;
        return best;
    }

    /** 這一點所在的生態域（只算跟這一欄同溫度帶的域）；不在任何域裡回傳 null。 */
    public Hit at(double x, double z) {
        if (Math.hypot(x - spawnX, z - spawnZ) < SPAWN_CLEAR) return null;
        Band col = null;
        if (sampler != null) {
            if (!nearAny(x, z)) return null;          // 先用幾何排除，省得取樣
            col = bandAt((int) Math.floor(x), (int) Math.floor(z));
            if (col == null) return null;            // 水域
        }
        return geo(x, z, col);
    }

    /** 只看形狀、不看溫度帶：這一點是否落在任何域的範圍裡（生成時粗略跳過用）。 */
    public boolean nearAny(double x, double z) {
        return geo(x, z, null) != null;
    }

    private Hit geo(double x, double z, Band filter) {
        if (Math.hypot(x - spawnX, z - spawnZ) < SPAWN_CLEAR) return null;
        int gx = (int) Math.floor(x / CELL), gz = (int) Math.floor(z / CELL);
        Hit best = null;
        double bestRatio = 1;
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                Zone zn = cell(gx + dx, gz + dz);
                if (zn == null) continue;
                if (filter != null && zn.band() != filter) continue;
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

    /** 管理員統計：以出生點為中心、邊長 2×radius 的正方形，每 step 格取一點。回傳 [陸地點數, 各元素點數...]（順序同 ELEMENTS）。 */
    public int[] survey(int radius, int step) {
        int[] out = new int[1 + ELEMENTS.size()];
        for (int x = (int) spawnX - radius; x <= spawnX + radius; x += step) {
            for (int z = (int) spawnZ - radius; z <= spawnZ + radius; z += step) {
                if (Math.hypot(x - spawnX, z - spawnZ) < SPAWN_CLEAR) continue;
                if (sampler != null && bandAt(x, z) == null) continue;   // 水域不算
                out[0]++;
                Hit h = at(x, z);
                if (h != null && h.blend() > 0) out[1 + ELEMENTS.indexOf(h.element())]++;
            }
        }
        return out;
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
