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
        return switch (boss) { case "minotaur" -> 22; case "harpy" -> 18; default -> 16; };
    }

    public static int heightOf(String boss) {
        return switch (boss) { case "harpy" -> 13; case "minotaur" -> 10; default -> 9; };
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
        int[][] pil = {{-9, -9}, {8, -9}, {-9, 8}, {8, 8}, {-17, -1}, {16, -1}, {-16, -16}, {15, -16}, {-1, -14}, {-1, 13}};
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
            for (int y = 0; y < len; y++) k.set(x, h - 1 - y, z, y == len - 1 ? Material.ICE : Material.PACKED_ICE);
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
}
