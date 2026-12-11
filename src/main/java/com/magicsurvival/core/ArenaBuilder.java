package com.magicsurvival.core;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.data.Orientable;
import org.bukkit.Axis;

import java.util.Random;

/**
 * 首領競技場生成器：每隻首領一份專屬場地，地形配合技能設計。
 * 座標：x、z 以競技場中心為 0，y=0 是站立的地面（地板在 y=-1）。玩家出生在南側（z+），首領在北側（z−）。
 */
public final class ArenaBuilder {
    private ArenaBuilder() {}

    /** 各首領的場地半徑與天花板高度。 */
    public static int halfOf(String boss) {
        return switch (boss) { case "minotaur", "centaur" -> 22; case "harpy", "draugr", "valkyrie" -> 18; case "sphinx", "frost_giant" -> 20; default -> 16; };
    }

    public static int heightOf(String boss) {
        return switch (boss) { case "harpy", "valkyrie" -> 13; case "minotaur", "centaur" -> 10; case "frost_giant" -> 12; default -> 9; };
    }

    private static final int CLEAR = 24;      // 一律先清掉的範圍（換不同首領時不會殘留）
    private static final int CLEAR_H = 16;

    private static final class Ctx {
        final World w; final int cx, cy, cz; final Random rnd;
        Ctx(Location c, long seed) { w = c.getWorld(); cx = c.getBlockX(); cy = c.getBlockY(); cz = c.getBlockZ(); rnd = new Random(seed); }
        void set(int x, int y, int z, Material m) { w.getBlockAt(cx + x, cy + y, cz + z).setType(m, false); }
        Material get(int x, int y, int z) { return w.getBlockAt(cx + x, cy + y, cz + z).getType(); }
        void col(int x, int z, int y0, int y1, Material m) { for (int y = y0; y <= y1; y++) set(x, y, z, m); }
        /** 2×2 的柱子，底部、柱身、頂部各用不同材質。 */
        void pillar(int x, int z, int h, Material base, Material shaft, Material cap) {
            for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++) {
                set(x + dx, 0, z + dz, base);
                for (int y = 1; y < h; y++) set(x + dx, y, z + dz, shaft);
                set(x + dx, h, z + dz, cap);
            }
        }
        void light(int x, int y, int z, Material m) { set(x, y, z, m); }
    }

    public static void build(Location c, String boss, int half, int h) {
        Ctx k = new Ctx(c, boss.hashCode());
        // 清場：地板以下一格到天花板之上
        for (int x = -CLEAR; x <= CLEAR; x++)
            for (int z = -CLEAR; z <= CLEAR; z++)
                for (int y = -2; y <= CLEAR_H; y++) k.set(x, y, z, Material.AIR);
        switch (boss) {
            case "minotaur" -> minotaur(k, half, h);
            case "harpy" -> harpy(k, half, h);
            case "satyr" -> satyr(k, half, h);
            case "draugr" -> draugr(k, half, h);
            case "centaur" -> centaur(k, half, h);
            case "sphinx" -> sphinx(k, half, h);
            case "frost_giant" -> frostGiant(k, half, h);
            case "valkyrie" -> valkyrie(k, half, h);
            default -> troll(k, half, h);
        }
    }

    // ───────────── 牛頭人：草原迷宮遺跡 ─────────────
    private static void minotaur(Ctx k, int half, int h) {
        Random r = k.rnd;
        for (int x = -half; x <= half; x++) {
            for (int z = -half; z <= half; z++) {
                boolean wall = Math.abs(x) == half || Math.abs(z) == half;
                k.set(x, -2, z, Material.DIRT);
                k.set(x, -1, z, Material.GRASS_BLOCK);
                if (wall) {
                    int top = 3 + ((x + z) % 6 == 0 ? 2 : 0);              // 矮石牆，每隔幾格有一根扶壁
                    for (int y = 0; y <= top; y++) k.set(x, y, z, y == top ? Material.STONE_BRICK_SLAB : (r.nextInt(3) == 0 ? Material.MOSSY_STONE_BRICKS : Material.STONE_BRICKS));
                    for (int y = top + 1; y < h; y++) k.set(x, y, z, Material.BARRIER);    // 牆上方是看不見的空氣牆
                }
                k.set(x, h, z, Material.BARRIER);
            }
        }
        // 迷宮紋路：三圈方形石線，各留一個缺口
        int[] rings = {6, 12, 18};
        for (int i = 0; i < rings.length; i++) {
            int rr = rings[i];
            for (int a = -rr; a <= rr; a++) {
                boolean gap = Math.abs(a) <= 1;
                if (!gap || i % 2 == 1) { k.set(a, -1, rr, Material.SMOOTH_STONE); }
                if (!gap || i % 2 == 0) { k.set(a, -1, -rr, Material.SMOOTH_STONE); }
                k.set(rr, -1, a, Material.POLISHED_ANDESITE);
                k.set(-rr, -1, a, Material.POLISHED_ANDESITE);
            }
        }
        // 中央圖騰
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) if (x * x + z * z <= 10) k.set(x, -1, z, Material.CHISELED_STONE_BRICKS);
        k.set(0, -1, 0, Material.GOLD_BLOCK);
        // 石柱：衝撞的目標，也是掩體
        int[][] pil = {{-9, -9}, {8, -9}, {-9, 8}, {8, 8}, {-17, -1}, {16, -1}, {-16, -16}, {15, -16}, {-9, -14}, {8, -14}, {-1, 13}};
        for (int[] p : pil) {
            k.pillar(p[0], p[1], 6, Material.CHISELED_STONE_BRICKS, Material.STONE_BRICKS, Material.CHISELED_STONE_BRICKS);
            k.set(p[0], 7, p[1], Material.LANTERN);
            k.set(p[0] + 1, 7, p[1] + 1, Material.LANTERN);
        }
        // 草地點綴
        Material[] flora = {Material.SHORT_GRASS, Material.SHORT_GRASS, Material.SHORT_GRASS, Material.FERN, Material.POPPY, Material.DANDELION, Material.CORNFLOWER};
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {
            if (k.get(x, -1, z) != Material.GRASS_BLOCK || k.get(x, 0, z) != Material.AIR) continue;
            if (r.nextInt(100) < 9) k.set(x, 0, z, flora[r.nextInt(flora.length)]);
        }
        // 角落塔樓
        for (int[] cn : new int[][]{{-half, -half}, {half - 2, -half}, {-half, half - 2}, {half - 2, half - 2}}) {
            for (int dx = 0; dx < 3; dx++) for (int dz = 0; dz < 3; dz++) {
                for (int y = 0; y < 7; y++) k.set(cn[0] + dx, y, cn[1] + dz, Material.STONE_BRICKS);
                k.set(cn[0] + dx, 7, cn[1] + dz, Material.STONE_BRICK_SLAB);
            }
            k.set(cn[0] + 1, 8, cn[1] + 1, Material.LANTERN);
        }
    }

    // ───────────── 巨魔：冰窟岩洞 ─────────────
    private static void troll(Ctx k, int half, int h) {
        Random r = k.rnd;
        Material[] floor = {Material.STONE, Material.STONE, Material.ANDESITE, Material.TUFF, Material.COBBLESTONE};
        for (int x = -half; x <= half; x++) {
            for (int z = -half; z <= half; z++) {
                boolean wall = Math.abs(x) == half || Math.abs(z) == half;
                k.set(x, -1, z, floor[r.nextInt(floor.length)]);
                for (int y = 0; y < h; y++) k.set(x, y, z, wall ? (r.nextInt(5) == 0 ? Material.PACKED_ICE : Material.STONE) : Material.AIR);
                k.set(x, h, z, Material.STONE);
            }
        }
        // 冰面（會滑）
        int[][] ice = {{-7, -4, 3}, {8, 3, 3}, {0, -11, 3}, {-9, 8, 2}, {10, -8, 2}};
        for (int[] ic : ice)
            for (int x = -ic[2]; x <= ic[2]; x++) for (int z = -ic[2]; z <= ic[2]; z++)
                if (x * x + z * z <= ic[2] * ic[2] + 1) k.set(ic[0] + x, -1, ic[1] + z, Material.BLUE_ICE);
        // 岩壁凸起，讓牆面不平
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {
            int edge = Math.min(half - Math.abs(x), half - Math.abs(z));
            if (edge <= 2 && r.nextInt(100) < (edge == 1 ? 38 : 14)) {
                int hh = 2 + r.nextInt(h - 3);
                for (int y = 0; y < hh; y++) k.set(x, y, z, r.nextInt(4) == 0 ? Material.PACKED_ICE : Material.STONE);
            }
        }
        // 冰柱掩體與岩塊
        int[][] pil = {{-7, -6}, {6, -6}, {-7, 6}, {6, 6}};
        for (int[] p : pil) {
            k.pillar(p[0], p[1], 6, Material.PACKED_ICE, Material.PACKED_ICE, Material.BLUE_ICE);
            k.set(p[0], 7, p[1], Material.SEA_LANTERN);
        }
        for (int[] b : new int[][]{{-1, -2, 3}, {-12, -10, 2}, {11, -10, 2}, {-12, 3, 2}}) {
            for (int dx = 0; dx < b[2]; dx++) for (int dz = 0; dz < b[2]; dz++) {
                int hh = 1 + r.nextInt(2);
                for (int y = 0; y <= hh; y++) k.set(b[0] + dx, y, b[1] + dz, Material.STONE);
            }
        }
        // 天花板的冰錐與發光水晶
        for (int i = 0; i < 70; i++) {
            int x = r.nextInt(2 * half - 3) - half + 2, z = r.nextInt(2 * half - 3) - half + 2;
            int len = 1 + r.nextInt(3);
            for (int y = 0; y < len; y++) k.set(x, h - 1 - y, z, Material.PACKED_ICE);
        }
        for (int i = 0; i < 10; i++) {
            int x = r.nextInt(2 * half - 5) - half + 3, z = r.nextInt(2 * half - 5) - half + 3;
            k.set(x, h, z, Material.SEA_LANTERN);
        }
    }

    // ───────────── 哈耳庇厄：空中神殿 ─────────────
    private static void harpy(Ctx k, int half, int h) {
        Random r = k.rnd;
        for (int x = -half; x <= half; x++) {
            for (int z = -half; z <= half; z++) {
                boolean wall = Math.abs(x) == half || Math.abs(z) == half;
                double d = Math.sqrt(x * x + z * z);
                Material m;
                if (d <= 14.5) {
                    m = d >= 13 ? Material.CHISELED_QUARTZ_BLOCK : (d >= 11 && d < 12) ? Material.QUARTZ_BRICKS : (d >= 7.5 && d < 8.5) ? Material.GOLD_BLOCK : Material.SMOOTH_QUARTZ;
                } else m = Material.WHITE_CONCRETE;                    // 平台外圍是雲
                k.set(x, -1, z, m);
                k.set(x, -2, z, Material.WHITE_CONCRETE);
                if (wall) for (int y = 0; y <= h; y++) k.set(x, y, z, Material.BARRIER);
                k.set(x, h, z, Material.BARRIER);
            }
        }
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) if (x * x + z * z <= 5) k.set(x, -1, z, Material.CHISELED_QUARTZ_BLOCK);
        k.set(0, -1, 0, Material.SEA_LANTERN);
        // 殘破的神殿圓柱：八根，高度不一，是躲羽刃的掩體
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(i * 45 + 22.5);
            int px = (int) Math.round(Math.cos(a) * 10), pz = (int) Math.round(Math.sin(a) * 10);
            int ph = (i % 3 == 0) ? 8 : 3 + r.nextInt(3);
            for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++) {
                k.set(px + dx, 0, pz + dz, Material.CHISELED_QUARTZ_BLOCK);
                for (int y = 1; y < ph; y++) {
                    k.set(px + dx, y, pz + dz, Material.QUARTZ_PILLAR);
                }
                k.set(px + dx, ph, pz + dz, ph >= 8 ? Material.CHISELED_QUARTZ_BLOCK : Material.QUARTZ_SLAB);
            }
            if (ph >= 8) k.set(px, ph + 1, pz, Material.SEA_LANTERN);
        }
        // 雲團
        for (int i = 0; i < 14; i++) {
            double a = r.nextDouble() * Math.PI * 2, rad = 15.5 + r.nextDouble() * (half - 17.5);
            int cx = (int) Math.round(Math.cos(a) * rad), cz = (int) Math.round(Math.sin(a) * rad);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                if (Math.abs(cx + dx) < half && Math.abs(cz + dz) < half) k.set(cx + dx, 0, cz + dz, Material.WHITE_WOOL);
        }
    }
    // ───────────── 共用：方形場地（地板、四面牆、天花板；牆上方一律用看不見的空氣牆封住） ─────────────
    private static void box(Ctx k, int half, int h, Material[] floor, Material wall, Material wallTop, Material ceil, boolean barrierCeil) {
        Random r = k.rnd;
        for (int x = -half; x <= half; x++) {
            for (int z = -half; z <= half; z++) {
                boolean edge = Math.abs(x) == half || Math.abs(z) == half;
                k.set(x, -2, z, floor[0]);
                k.set(x, -1, z, floor[r.nextInt(floor.length)]);
                if (edge) {
                    int top = 3 + ((x + z) % 5 == 0 ? 2 : 0);
                    for (int y = 0; y <= top; y++) k.set(x, y, z, y == top ? wallTop : wall);
                    for (int y = top + 1; y < h; y++) k.set(x, y, z, Material.BARRIER);
                }
                k.set(x, h, z, barrierCeil ? Material.BARRIER : ceil);
            }
        }
    }

    private static void lamps(Ctx k, int half, int h, Material lamp, int n) {
        for (int i = 0; i < n; i++) {
            int x = k.rnd.nextInt(2 * half - 5) - half + 3, z = k.rnd.nextInt(2 * half - 5) - half + 3;
            if (k.get(x, h, z) != Material.BARRIER) k.set(x, h, z, lamp);
        }
    }

    private static void scatter(Ctx k, int half, Material ground, Material[] flora, int pct) {
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {
            if (k.get(x, -1, z) != ground || k.get(x, 0, z) != Material.AIR) continue;
            if (k.rnd.nextInt(100) < pct) k.set(x, 0, z, flora[k.rnd.nextInt(flora.length)]);
        }
    }

    // ───────────── 薩堤：林間空地（醉酒的森林神；樹幹是掩體，酒桶堆是路障） ─────────────
    private static void satyr(Ctx k, int half, int h) {
        box(k, half, h, new Material[]{Material.GRASS_BLOCK, Material.GRASS_BLOCK, Material.MOSS_BLOCK, Material.PODZOL}, Material.MOSS_BLOCK, Material.OAK_LEAVES, Material.MOSS_BLOCK, true);
        for (int x = -half; x <= half; x++) for (int z = -half; z <= half; z++) {
            if (Math.abs(x) == half || Math.abs(z) == half) k.set(x, 0, z, Material.OAK_LOG);       // 外圈一圈樹幹
        }
        for (int[] p : new int[][]{{-8, -6}, {7, -6}, {-8, 6}, {7, 6}, {-1, -11}, {-1, 10}}) {
            k.pillar(p[0], p[1], 7, Material.OAK_LOG, Material.OAK_LOG, Material.MOSS_BLOCK);
            k.set(p[0], 8, p[1], Material.LANTERN);
        }
        for (int[] b : new int[][]{{-4, -2}, {3, 2}, {-5, 5}, {5, -5}}) {
            for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++) k.set(b[0] + dx, 0, b[1] + dz, Material.BARREL);
        }
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) if (x * x + z * z <= 5) k.set(x, -1, z, Material.MOSSY_COBBLESTONE);
        k.set(0, -1, 0, Material.GOLD_BLOCK);
        scatter(k, half, Material.GRASS_BLOCK, new Material[]{Material.SHORT_GRASS, Material.SHORT_GRASS, Material.FERN, Material.POPPY, Material.AZURE_BLUET, Material.LILY_OF_THE_VALLEY}, 12);
        lamps(k, half, h, Material.GLOWSTONE, 6);
    }

    // ───────────── 亡靈戰士：古塚墓室（深板岩、骨頭、靈魂燈籠；石棺是掩體） ─────────────
    private static void draugr(Ctx k, int half, int h) {
        box(k, half, h, new Material[]{Material.DEEPSLATE_TILES, Material.DEEPSLATE_BRICKS, Material.COBBLED_DEEPSLATE, Material.POLISHED_DEEPSLATE}, Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_BRICK_SLAB, Material.DEEPSLATE, false);
        for (int a = -half + 1; a < half; a++) {                       // 骨頭磚的長廊線
            k.set(a, -1, 0, Material.BONE_BLOCK);
            k.set(0, -1, a, Material.BONE_BLOCK);
        }
        for (int[] p : new int[][]{{-8, -8}, {7, -8}, {-8, 7}, {7, 7}}) {
            k.pillar(p[0], p[1], 6, Material.POLISHED_DEEPSLATE, Material.DEEPSLATE_BRICKS, Material.CHISELED_DEEPSLATE);
            k.set(p[0], 7, p[1], Material.SOUL_LANTERN);
        }
        for (int[] c : new int[][]{{-13, -3}, {12, -3}, {-13, 4}, {12, 4}}) {        // 石棺：兩格長、一格高
            for (int dx = 0; dx < 3; dx++) { k.set(c[0] + dx, 0, c[1], Material.STONE_BRICKS); k.set(c[0] + dx, 0, c[1] + 1, Material.STONE_BRICKS); k.set(c[0] + dx, 1, c[1], Material.STONE_BRICK_SLAB); k.set(c[0] + dx, 1, c[1] + 1, Material.STONE_BRICK_SLAB); }
        }
        for (int i = 0; i < 40; i++) {
            int x = k.rnd.nextInt(2 * half - 3) - half + 2, z = k.rnd.nextInt(2 * half - 3) - half + 2;
            if (k.get(x, 0, z) == Material.AIR && k.get(x, -1, z) != Material.BONE_BLOCK) k.set(x, 0, z, Material.POLISHED_DEEPSLATE_SLAB);
        }
        lamps(k, half, h, Material.SOUL_LANTERN, 8);
    }

    // ───────────── 半人馬：開闊草原（木柵欄、草捆；衝刺與遠程的舞台） ─────────────
    private static void centaur(Ctx k, int half, int h) {
        for (int x = -half; x <= half; x++) {
            for (int z = -half; z <= half; z++) {
                boolean edge = Math.abs(x) == half || Math.abs(z) == half;
                k.set(x, -2, z, Material.DIRT);
                k.set(x, -1, z, (Math.abs(x) <= 1 || Math.abs(z) <= 1) ? Material.DIRT_PATH : Material.GRASS_BLOCK);
                if (edge) {
                    k.set(x, 0, z, Material.SPRUCE_FENCE); k.set(x, 1, z, Material.SPRUCE_FENCE);
                    for (int y = 2; y < h; y++) k.set(x, y, z, Material.BARRIER);
                }
                k.set(x, h, z, Material.BARRIER);
            }
        }
        for (int[] b : new int[][]{{-12, -8}, {11, -8}, {-12, 8}, {11, 8}, {-4, -13}, {3, -13}, {-4, 13}, {3, 13}}) {
            for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++) { k.set(b[0] + dx, 0, b[1] + dz, Material.HAY_BLOCK); if ((dx + dz) % 2 == 0) k.set(b[0] + dx, 1, b[1] + dz, Material.HAY_BLOCK); }
        }
        for (int[] p : new int[][]{{-7, -2}, {7, -2}, {-7, 3}, {7, 3}}) {            // 訓練用的木樁與燈
            k.col(p[0], p[1], 0, 3, Material.SPRUCE_FENCE);
            k.set(p[0], 4, p[1], Material.LANTERN);
        }
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) if (x * x + z * z <= 5) k.set(x, -1, z, Material.COARSE_DIRT);
        scatter(k, half, Material.GRASS_BLOCK, new Material[]{Material.SHORT_GRASS, Material.SHORT_GRASS, Material.SHORT_GRASS, Material.DANDELION, Material.CORNFLOWER}, 10);
    }

    // ───────────── 斯芬克斯：沙漠神廟（砂岩柱、方尖碑、金色紋路） ─────────────
    private static void sphinx(Ctx k, int half, int h) {
        box(k, half, h, new Material[]{Material.SAND, Material.SANDSTONE, Material.SANDSTONE, Material.CUT_SANDSTONE}, Material.SMOOTH_SANDSTONE, Material.CUT_SANDSTONE_SLAB, Material.SANDSTONE, true);
        for (int[] rr : new int[][]{{5}, {11}}) {                       // 同心的紋路環
            for (int a = -rr[0]; a <= rr[0]; a++) {
                k.set(a, -1, rr[0], Material.CHISELED_SANDSTONE); k.set(a, -1, -rr[0], Material.CHISELED_SANDSTONE);
                k.set(rr[0], -1, a, Material.CHISELED_SANDSTONE); k.set(-rr[0], -1, a, Material.CHISELED_SANDSTONE);
            }
        }
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) k.set(x, -1, z, Material.GOLD_BLOCK);
        k.set(0, -1, 0, Material.LAPIS_BLOCK);
        for (int[] p : new int[][]{{-10, -10}, {9, -10}, {-10, 9}, {9, 9}, {-15, -1}, {14, -1}}) {
            k.pillar(p[0], p[1], 6, Material.CHISELED_SANDSTONE, Material.SANDSTONE, Material.CHISELED_SANDSTONE);
            k.set(p[0], 7, p[1], Material.LANTERN);
        }
        for (int[] o : new int[][]{{-6, -7}, {6, -7}, {-6, 7}, {6, 7}}) {            // 方尖碑：越往上越細
            for (int y = 0; y < 5; y++) k.set(o[0], y, o[1], y < 3 ? Material.SMOOTH_SANDSTONE : Material.CUT_SANDSTONE);
            k.set(o[0], 5, o[1], Material.GOLD_BLOCK);
        }
        for (int i = 0; i < 30; i++) {
            int x = k.rnd.nextInt(2 * half - 3) - half + 2, z = k.rnd.nextInt(2 * half - 3) - half + 2;
            if (k.get(x, 0, z) == Material.AIR) k.set(x, 0, z, Material.SANDSTONE_SLAB);
        }
    }

    // ───────────── 霜巨人：冰封大廳（藍冰地板、巨大冰柱；碎冰地面會滑） ─────────────
    private static void frostGiant(Ctx k, int half, int h) {
        box(k, half, h, new Material[]{Material.PACKED_ICE, Material.PACKED_ICE, Material.SNOW_BLOCK, Material.BLUE_ICE}, Material.PACKED_ICE, Material.BLUE_ICE, Material.STONE, false);
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {
            int edge = Math.min(half - Math.abs(x), half - Math.abs(z));
            if (edge <= 2 && k.rnd.nextInt(100) < (edge == 1 ? 40 : 15)) {
                int hh = 2 + k.rnd.nextInt(h - 3);
                for (int y = 0; y < hh; y++) k.set(x, y, z, k.rnd.nextInt(3) == 0 ? Material.BLUE_ICE : Material.PACKED_ICE);
            }
        }
        for (int[] p : new int[][]{{-9, -8}, {8, -8}, {-9, 7}, {8, 7}}) {            // 3×3 的粗冰柱
            for (int dx = 0; dx < 3; dx++) for (int dz = 0; dz < 3; dz++) {
                for (int y = 0; y < h - 2; y++) k.set(p[0] + dx, y, p[1] + dz, y % 4 == 3 ? Material.BLUE_ICE : Material.PACKED_ICE);
            }
            k.set(p[0] + 1, h - 2, p[1] + 1, Material.SEA_LANTERN);
        }
        for (int[] ic : new int[][]{{0, 0, 4}, {-12, -2, 3}, {12, -2, 3}}) {
            for (int x = -ic[2]; x <= ic[2]; x++) for (int z = -ic[2]; z <= ic[2]; z++)
                if (x * x + z * z <= ic[2] * ic[2]) k.set(ic[0] + x, -1, ic[1] + z, Material.BLUE_ICE);
        }
        for (int i = 0; i < 70; i++) {
            int x = k.rnd.nextInt(2 * half - 3) - half + 2, z = k.rnd.nextInt(2 * half - 3) - half + 2;
            int len = 1 + k.rnd.nextInt(4);
            for (int y = 0; y < len; y++) k.set(x, h - 1 - y, z, Material.PACKED_ICE);
        }
        lamps(k, half, h, Material.SEA_LANTERN, 12);
    }

    // ───────────── 女武神：天空神殿（金白大理石平台、雲海；與哈耳庇厄同為飛行首領場地） ─────────────
    private static void valkyrie(Ctx k, int half, int h) {
        for (int x = -half; x <= half; x++) {
            for (int z = -half; z <= half; z++) {
                boolean wall = Math.abs(x) == half || Math.abs(z) == half;
                double d = Math.sqrt(x * x + z * z);
                Material m;
                if (d <= 14.5) {
                    m = d >= 13 ? Material.GOLD_BLOCK : (d >= 11 && d < 12) ? Material.QUARTZ_BRICKS : (d >= 7 && d < 8) ? Material.CHISELED_QUARTZ_BLOCK : Material.SMOOTH_QUARTZ;
                } else m = Material.WHITE_CONCRETE;
                k.set(x, -1, z, m);
                k.set(x, -2, z, Material.WHITE_CONCRETE);
                if (wall) for (int y = 0; y <= h; y++) k.set(x, y, z, Material.BARRIER);
                k.set(x, h, z, Material.BARRIER);
            }
        }
        for (int x = -2; x <= 2; x++) for (int z = -2; z <= 2; z++) if (x * x + z * z <= 5) k.set(x, -1, z, Material.GOLD_BLOCK);
        k.set(0, -1, 0, Material.BEACON);
        for (int i = 0; i < 6; i++) {                                    // 六根金頂大理石柱：躲長槍衝刺的掩體
            double a = Math.toRadians(i * 60 + 30);
            int px = (int) Math.round(Math.cos(a) * 10), pz = (int) Math.round(Math.sin(a) * 10);
            int ph = (i % 2 == 0) ? 8 : 4;
            for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++) {
                k.set(px + dx, 0, pz + dz, Material.QUARTZ_BLOCK);
                for (int y = 1; y < ph; y++) k.set(px + dx, y, pz + dz, Material.QUARTZ_PILLAR);
                k.set(px + dx, ph, pz + dz, Material.GOLD_BLOCK);
            }
            if (ph >= 8) k.set(px, ph + 1, pz, Material.SEA_LANTERN);
        }
        for (int i = 0; i < 14; i++) {
            double a = k.rnd.nextDouble() * Math.PI * 2, rad = 15.5 + k.rnd.nextDouble() * (half - 17.5);
            int cx = (int) Math.round(Math.cos(a) * rad), cz = (int) Math.round(Math.sin(a) * rad);
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                if (Math.abs(cx + dx) < half && Math.abs(cz + dz) < half) k.set(cx + dx, 0, cz + dz, Material.WHITE_WOOL);
        }
    }
}
