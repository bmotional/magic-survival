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
        return switch (boss) { case "minotaur" -> 34; case "centaur" -> 22; case "harpy", "draugr", "valkyrie" -> 18; case "sphinx", "frost_giant" -> 20;
            case "medusa" -> 26; case "cerberus", "ares" -> 46; case "hydra" -> 54; case "hel" -> 40; case "fenrir" -> 58;
            case "arachne" -> 24; case "skadi" -> 34; case "siren" -> 30; case "jormungandr" -> 56; case "typhon" -> 54; case "nidhogg" -> 48; default -> 16; };
    }

    public static int heightOf(String boss) {
        return switch (boss) { case "harpy", "valkyrie" -> 13; case "minotaur" -> 20; case "centaur" -> 10; case "frost_giant" -> 12;
            case "medusa" -> 16; case "cerberus" -> 30; case "hydra" -> 46; case "ares" -> 32; case "hel" -> 28; case "fenrir" -> 44;
            case "arachne" -> 14; case "skadi" -> 22; case "siren" -> 18; case "jormungandr" -> 24; case "typhon" -> 40; case "nidhogg" -> 24; default -> 9; };
    }

    private static final java.util.Map<String, int[]> LAST = new java.util.HashMap<>();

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
        void data(int x, int y, int z, org.bukkit.block.data.BlockData d) { w.getBlockAt(cx + x, cy + y, cz + z).setBlockData(d, false); }
    }

    public static void build(Location c, String boss, int half, int h) {
        Ctx k = new Ctx(c, boss.hashCode());
        // 清場：地板以下一格到天花板之上。這個位置上次蓋過多大就清多大；本次開機第一次蓋，保險起見清到最大場地。
        String slotKey = c.getWorld().getName() + ":" + c.getBlockX() + ":" + c.getBlockZ();
        int[] prev = LAST.get(slotKey);
        int cl = Math.max(half, prev == null ? 64 : prev[0]) + 3, ch = Math.max(h, prev == null ? 48 : prev[1]) + 3;
        LAST.put(slotKey, new int[]{half, h});
        for (int x = -cl; x <= cl; x++)
            for (int z = -cl; z <= cl; z++)
                for (int y = -2; y <= ch; y++) k.set(x, y, z, Material.AIR);
        switch (boss) {
            case "minotaur" -> minotaur(k, half, h);
            case "harpy" -> harpy(k, half, h);
            case "satyr" -> satyr(k, half, h);
            case "draugr" -> draugr(k, half, h);
            case "centaur" -> centaur(k, half, h);
            case "sphinx" -> sphinx(k, half, h);
            case "frost_giant" -> frostGiant(k, half, h);
            case "valkyrie" -> valkyrie(k, half, h);
            case "medusa" -> medusa(k, half, h);
            case "hydra" -> hydra(k, half, h);
            case "cerberus" -> cerberus(k, half, h);
            case "ares" -> ares(k, half, h);
            case "hel" -> hel(k, half, h);
            case "fenrir" -> fenrir(k, half, h);
            case "cacus" -> cacus(k, half, h);
            case "arachne" -> arachne(k, half, h);
            case "skadi" -> skadi(k, half, h);
            case "siren" -> siren(k, half, h);
            case "jormungandr" -> jormungandr(k, half, h);
            case "typhon" -> typhon(k, half, h);
            case "nidhogg" -> nidhogg(k, half, h);
            default -> troll(k, half, h);
        }
        baseLight(k, half, boss);
        applyBiome(c, boss, half, h);
    }

    /** 競技場的生態域（在玩家被傳送進來之前設好）：九頭蛇＝紅樹林沼澤，會有真正的雨、雨聲與沼澤色調。 */
    private static void applyBiome(Location c, String boss, int half, int h) {
        org.bukkit.block.Biome biome = boss.equals("hydra") ? org.bukkit.block.Biome.MANGROVE_SWAMP : null;
        if (biome == null) return;
        World w = c.getWorld();
        int cx = c.getBlockX(), cy = c.getBlockY(), cz = c.getBlockZ();
        for (int x = cx - half - 4; x <= cx + half + 4; x += 4)
            for (int z = cz - half - 4; z <= cz + half + 4; z += 4)
                for (int y = cy - 8; y <= cy + h + 8; y += 4) w.setBiome(x, y, z, biome);
        // 保險：叫伺服器把這些區塊重新傳給在場的玩家（各版本不一定有這個方法，沒有就略過）
        try {
            java.lang.reflect.Method m = World.class.getMethod("refreshChunk", int.class, int.class);
            for (int x = (cx - half - 4) >> 4; x <= (cx + half + 4) >> 4; x++) for (int z = (cz - half - 4) >> 4; z <= (cz + half + 4) >> 4; z++) m.invoke(w, x, z);
        } catch (Throwable ignored) {
        }
    }

    /** 基礎照明等級：地面每 6 格放一顆看不見的光源，保證整個場地至少有「最低亮度」（等級 − 6）。
     *  明亮型最低約 9，昏暗型 6～8，暗夜型約 6；氣氛靠可見的燈火、火盆和苔蘚當焦點。 */
    private static int lightLevel(String boss) {
        return switch (boss) {
            case "hydra", "arachne" -> 10;
            case "cacus", "nidhogg" -> 11;
            case "typhon" -> 13;
            case "jormungandr" -> 14;
            case "fenrir", "draugr", "troll" -> 12;
            case "hel", "cerberus" -> 13;
            case "ares", "medusa" -> 14;
            default -> 15;
        };
    }

    private static void baseLight(Ctx k, int half, String boss) {
        org.bukkit.block.data.type.Light ld = (org.bukkit.block.data.type.Light) Material.LIGHT.createBlockData();
        ld.setLevel(lightLevel(boss));
        for (int x = -half + 3; x < half; x += 6) for (int z = -half + 3; z < half; z += 6) {
            if (k.get(x, 0, z) == Material.AIR) k.data(x, 0, z, ld);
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
                    int top = 8 + ((x + z) % 6 == 0 ? 4 : 0);              // 石牆（約 2 倍人高），每隔幾格有一根扶壁
                    for (int y = 0; y <= top; y++) k.set(x, y, z, y == top ? Material.STONE_BRICK_SLAB : (r.nextInt(3) == 0 ? Material.MOSSY_STONE_BRICKS : Material.STONE_BRICKS));
                    for (int y = top + 1; y < h; y++) k.set(x, y, z, Material.BARRIER);    // 牆上方是看不見的空氣牆
                }
                k.set(x, h, z, Material.BARRIER);
            }
        }
        // 迷宮紋路：三圈方形石線，各留一個缺口
        int[] rings = {8, 16, 24};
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
        for (int x = -4; x <= 4; x++) for (int z = -4; z <= 4; z++) if (x * x + z * z <= 17) k.set(x, -1, z, Material.CHISELED_STONE_BRICKS);
        k.set(0, -1, 0, Material.GOLD_BLOCK);
        // 石柱：衝撞的目標，也是掩體
        int[][] pil = {{-12, -12}, {11, -12}, {-12, 11}, {11, 11}, {-22, -1}, {21, -1}, {-21, -21}, {20, -21}, {-12, -19}, {11, -19}, {-1, 18}};
        for (int[] p : pil) {
            k.pillar(p[0], p[1], 13, Material.CHISELED_STONE_BRICKS, Material.STONE_BRICKS, Material.CHISELED_STONE_BRICKS);
            k.set(p[0], 14, p[1], Material.LANTERN);
            k.set(p[0] + 1, 14, p[1] + 1, Material.LANTERN);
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
                for (int y = 0; y < 11; y++) k.set(cn[0] + dx, y, cn[1] + dz, Material.STONE_BRICKS);
                k.set(cn[0] + dx, 11, cn[1] + dz, Material.STONE_BRICK_SLAB);
            }
            k.set(cn[0] + 1, 12, cn[1] + 1, Material.LANTERN);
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
        for (int[] p : new int[][]{{-8, -6}, {7, -6}, {-8, 6}, {7, 6}, {-8, -11}, {7, 10}}) {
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
    // ───────────── 共用小工具（紅階以上場地） ─────────────
    private static void disc(Ctx k, int cx, int cz, int r, int y, Material m) {
        for (int x = -r; x <= r; x++) for (int z = -r; z <= r; z++) if (x * x + z * z <= r * r) k.set(cx + x, y, cz + z, m);
    }

    private static void shell(Ctx k, int half, int h, Material[] floor, Material wall, Material wallTop, int wallH) {
        Random r = k.rnd;
        for (int x = -half; x <= half; x++) for (int z = -half; z <= half; z++) {
            boolean edge = Math.abs(x) == half || Math.abs(z) == half;
            k.set(x, -2, z, floor[0]);
            k.set(x, -1, z, floor[r.nextInt(floor.length)]);
            if (edge) {
                int top = wallH + ((x * 7 + z * 3) % 5 == 0 ? 2 : 0);
                for (int y = 0; y <= top; y++) k.set(x, y, z, y == top ? wallTop : wall);
                for (int y = top + 1; y < h; y++) k.set(x, y, z, Material.BARRIER);
            }
            k.set(x, h, z, Material.BARRIER);
        }
    }

    private static void thick(Ctx k, int x, int z, int w, int y0, int y1, Material m) {
        for (int dx = 0; dx < w; dx++) for (int dz = 0; dz < w; dz++) for (int y = y0; y <= y1; y++) k.set(x + dx, y, z + dz, m);
    }

    // ───────────── 美杜莎：戈爾貢神殿（石像群、斷柱；石像與柱子是躲視線的掩體） ─────────────
    private static void medusa(Ctx k, int half, int h) {
        Random r = k.rnd;
        shell(k, half, h, new Material[]{Material.MOSSY_STONE_BRICKS, Material.STONE_BRICKS, Material.MOSSY_COBBLESTONE, Material.CRACKED_STONE_BRICKS, Material.MOSS_BLOCK},
                Material.MOSSY_STONE_BRICKS, Material.STONE_BRICK_SLAB, 8);
        disc(k, 0, 0, 7, -1, Material.POLISHED_ANDESITE); disc(k, 0, 0, 3, -1, Material.CHISELED_STONE_BRICKS); k.set(0, -1, 0, Material.EMERALD_BLOCK);
        for (int i = 0; i < 10; i++) {                       // 外圈殘破柱廊：高 10、粗 2，有的只剩半截
            double a = i * Math.PI / 5;
            int px = (int) Math.round(Math.cos(a) * 17), pz = (int) Math.round(Math.sin(a) * 17);
            int ph = i % 3 == 0 ? 5 : 10;
            k.pillar(px, pz, ph, Material.CHISELED_STONE_BRICKS, Material.STONE_BRICKS, i % 3 == 0 ? Material.CRACKED_STONE_BRICKS : Material.CHISELED_STONE_BRICKS);
            if (ph == 10) k.set(px, ph + 1, pz, Material.SOUL_LANTERN);
        }
        for (int i = 0; i < 16; i++) {                       // 石化的冒險者雕像：底座 3×3、身 1×2 高 3、手臂、頭
            int sx = r.nextInt(2 * half - 8) - half + 4, sz = r.nextInt(2 * half - 8) - half + 4;
            if (sx * sx + sz * sz < 100) continue;
            thick(k, sx - 1, sz - 1, 3, 0, 0, Material.STONE_BRICKS);
            for (int y = 1; y <= 4; y++) k.set(sx, y, sz, Material.STONE);
            k.set(sx - 1, 3, sz, Material.STONE); k.set(sx + 1, 3, sz, Material.STONE);
            k.set(sx, 5, sz, Material.CHISELED_STONE_BRICKS);
            if (i % 2 == 0) { k.set(sx + 2, 3, sz, Material.IRON_BARS); k.set(sx + 2, 4, sz, Material.IRON_BARS); }
        }
        for (int i = 0; i < 8; i++) {                        // 蛇窩：小水坑與藤蔓
            int wx = r.nextInt(2 * half - 12) - half + 6, wz = r.nextInt(2 * half - 12) - half + 6;
            if (wx * wx + wz * wz < 150) continue;
            disc(k, wx, wz, 2, -1, Material.MUD);
        }
        scatter(k, half, Material.MOSS_BLOCK, new Material[]{Material.MOSS_CARPET, Material.FERN, Material.SHORT_GRASS}, 14);
        lamps(k, half, h, Material.SOUL_LANTERN, 0);
    }

    // ───────────── 九頭蛇：腐沼巢穴（泥地、枯樹、淺水灘；頭太多，所以場地要寬） ─────────────
    private static void hydra(Ctx k, int half, int h) {
        Random r = k.rnd;
        Material[] floor = {Material.MUD, Material.MUD, Material.PACKED_MUD, Material.PODZOL, Material.PODZOL, Material.COARSE_DIRT};     // 褐黑泥地為主（不用亮綠的苔蘚，好讓毒的綠光之後能突出）
        shell(k, half, h, floor, Material.MOSSY_COBBLESTONE, Material.MOSSY_COBBLESTONE_SLAB, 12);
        for (int x = -half; x <= half; x++) for (int z = -half; z <= half; z++) k.set(x, h, z, Material.AIR);      // 頂部不放空氣牆，雨才下得進來（四周的牆仍擋住人）
        for (int i = 0; i < 14; i++) {                       // 淺水灘（只在外圍，中央留給九頭蛇的戰場）
            int wx = r.nextInt(2 * half - 10) - half + 5, wz = r.nextInt(2 * half - 10) - half + 5;
            if (wx * wx + wz * wz < 24 * 24) continue;
            int rad = 4 + r.nextInt(4);
            for (int x = -rad; x <= rad; x++) for (int z = -rad; z <= rad; z++)
                if (x * x + z * z <= rad * rad) { k.set(wx + x, -2, wz + z, Material.MUD); k.set(wx + x, -1, wz + z, Material.MUD); k.set(wx + x, 0, wz + z, Material.WATER); }      // 淺水與地面等高（一格深的水），首領和玩家都能直接走進走出
        }
        // 沼澤巨樹（紅樹林型）：三區配置。中央空地（半徑 18）不種；中環（18～30）疏樹、間距 ≥ 20，需要繞樹；外環（≥ 30）較密。
        // 每加一棵樹，都用「九頭蛇體積」做可達性檢查：首領能從出生點走遍主要通道，而且每個玩家站得到的位置都在首領攻擊範圍內，
        // 不合格的樹就不種。樹都向中央傾斜，樹冠與粗枝延伸到中央空地上方（離地 ≥ 28 格），封閉感來自頭頂而不擋路。
        java.util.List<int[]> bones = new java.util.ArrayList<>();       // 蛇骨先決定位置：骨頭的肋骨有 4 格高，也算首領的障礙，要一起放進可達性檢查
        for (int i = 0; i < 12; i++) {
            int bx = r.nextInt(2 * half - 24) - half + 6, bz = r.nextInt(2 * half - 12) - half + 6;
            if (bx * bx + bz * bz < 20 * 20 || Math.abs(bx + 5) > half - 8) continue;
            bones.add(new int[]{bx, bz, 10});
        }
        java.util.List<int[]> trees = planSwampTrees(r, half, bones);
        for (int[] t : trees) swampTree(k, r, t[0], t[1], Math.atan2(-t[1], -t[0]), t[2] == 1);
        wallClimb(k, r, half);
        for (int i = 0; i < 16; i++) {                       // 泥沼的小土丘（高 1 格，走得上去）
            int mx = r.nextInt(2 * half - 12) - half + 6, mz = r.nextInt(2 * half - 12) - half + 6;
            if (mx * mx + mz * mz < 18 * 18) continue;
            int rad = 3 + r.nextInt(4);
            for (int x = -rad; x <= rad; x++) for (int z = -rad; z <= rad; z++)
                if (x * x + z * z <= rad * rad && k.get(mx + x, 0, mz + z) == Material.AIR && k.get(mx + x, -1, mz + z) != Material.WATER)
                    k.set(mx + x, 0, mz + z, Material.MUD);
        }
        for (int i = 0; i < 9; i++) {                        // 倒下的樹幹
            int lx = r.nextInt(2 * half - 24) - half + 12, lz = r.nextInt(2 * half - 24) - half + 12;
            if (lx * lx + lz * lz < 26 * 26) continue;
            org.bukkit.block.data.Orientable lg = (org.bukkit.block.data.Orientable) Material.MANGROVE_LOG.createBlockData();
            lg.setAxis(r.nextBoolean() ? org.bukkit.Axis.X : org.bukkit.Axis.Z);
            int len = 6 + r.nextInt(5);
            for (int j = 0; j < len; j++) {
                int px = lg.getAxis() == org.bukkit.Axis.X ? lx + j : lx, pz = lg.getAxis() == org.bukkit.Axis.Z ? lz + j : lz;
                if (k.get(px, 0, pz) == Material.AIR) k.data(px, 0, pz, lg);
            }
        }
        for (int[] bn : bones) {                             // 巨大的蛇骨與骨堆（過往挑戰者）
            int bx = bn[0], bz = bn[1];
            for (int j = 0; j < 10; j++) { k.set(bx + j, 0, bz, Material.BONE_BLOCK); if (j % 2 == 0) for (int y = 1; y <= 4; y++) k.set(bx + j, y, bz, Material.BONE_BLOCK); }
        }
        scatter(k, half, Material.PODZOL, new Material[]{Material.FERN, Material.BROWN_MUSHROOM, Material.RED_MUSHROOM, Material.FERN}, 34);
        scatter(k, half, Material.MUD, new Material[]{Material.BROWN_MUSHROOM, Material.FERN}, 12);
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++)
            if (k.get(x, 0, z) == Material.WATER && k.get(x, 1, z) == Material.AIR && r.nextInt(100) < 30) k.set(x, 1, z, Material.LILY_PAD);
    }

    /** 攀著四周石牆爬上來的藤蔓、樹根與樹葉（牆內側，高度到牆頂）。 */
    private static void wallClimb(Ctx k, Random r, int half) {
        org.bukkit.block.data.type.Leaves la = (org.bukkit.block.data.type.Leaves) Material.MANGROVE_LEAVES.createBlockData();
        org.bukkit.block.data.type.Leaves lb = (org.bukkit.block.data.type.Leaves) Material.DARK_OAK_LEAVES.createBlockData();
        la.setPersistent(true); lb.setPersistent(true);
        for (int side = 0; side < 4; side++) {
            org.bukkit.block.BlockFace face = new org.bukkit.block.BlockFace[]{org.bukkit.block.BlockFace.WEST, org.bukkit.block.BlockFace.EAST, org.bukkit.block.BlockFace.NORTH, org.bukkit.block.BlockFace.SOUTH}[side];
            for (int pos = -half + 2; pos <= half - 2; pos++) {
                int ix = side == 0 ? -half + 1 : side == 1 ? half - 1 : pos, iz = side == 2 ? -half + 1 : side == 3 ? half - 1 : pos;
                int top = 0;
                while (top < 30 && k.get(side < 2 ? (side == 0 ? -half : half) : pos, top + 1, side < 2 ? pos : (side == 2 ? -half : half)) != Material.AIR
                        && k.get(side < 2 ? (side == 0 ? -half : half) : pos, top + 1, side < 2 ? pos : (side == 2 ? -half : half)) != Material.BARRIER) top++;
                if (r.nextInt(100) < 55) {                    // 垂下的藤蔓
                    int len = 3 + r.nextInt(Math.max(1, top - 2));
                    org.bukkit.block.data.MultipleFacing v = (org.bukkit.block.data.MultipleFacing) Material.VINE.createBlockData();
                    v.setFace(face, true);
                    for (int y = top; y > top - len && y > 0; y--) if (k.get(ix, y, iz) == Material.AIR) k.data(ix, y, iz, v);
                }
                if (pos % 7 == 0) {                           // 貼牆攀爬的樹根，頂端長出樹葉
                    int hh = Math.max(6, top - r.nextInt(4));
                    for (int y = 0; y <= hh; y++) if (k.get(ix, y, iz) == Material.AIR) k.set(ix, y, iz, y < 2 ? Material.MUDDY_MANGROVE_ROOTS : Material.MANGROVE_ROOTS);
                    for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 0; dy <= 2; dy++) {
                        if (dx * dx + dz * dz + dy * dy > 7 || r.nextInt(100) < 25) continue;
                        int lx = ix + dx, lz = iz + dz;
                        if (Math.abs(lx) >= half || Math.abs(lz) >= half) continue;
                        if (k.get(lx, hh + dy, lz) == Material.AIR) k.data(lx, hh + dy, lz, r.nextInt(3) == 0 ? lb : la);
                    }
                }
                if (r.nextInt(100) < 30) {                    // 牆頂鋪垂的樹葉
                    for (int dy = 1; dy <= 2; dy++) if (k.get(ix, top + dy, iz) == Material.AIR) k.data(ix, top + dy, iz, r.nextBoolean() ? la : lb);
                }
            }
        }
    }

    /** 一棵紅樹林型的沼澤巨樹。 */
    private static final int TREE_R = 6, BOSS_R = 5;      // 樹的占地半徑（含支柱根）；首領碰撞半徑 4.5 + 餘裕
    private static final double REACH = 13;               // 首領的攻擊範圍（身體中心到玩家）

    /** 規劃樹的位置，並保證可達性（見 hydra()）。 */
    static java.util.List<int[]> planSwampTrees(Random r, int half, java.util.List<int[]> bones) {
        java.util.List<int[]> out = new java.util.ArrayList<>();
        java.util.List<int[]> cand = new java.util.ArrayList<>(bones);       // 骨頭一根一根加，造成死路的就拿掉（直接修改傳入的清單）
        bones.clear();
        for (int[] b : cand) { bones.add(b); if (!reachable(out, half, bones)) bones.remove(bones.size() - 1); }
        int mid = 0;
        // 邊緣一圈：貼著四周牆壁的樹，強烈向內傾斜，枝葉越過戰場上方，形成包圍的叢林牆
        for (int side = 0; side < 4; side++) {
            for (int pos = -half + 9; pos <= half - 9; pos += 11 + r.nextInt(4)) {
                int tx = side < 2 ? (side == 0 ? -half + 5 : half - 6) : pos, tz = side < 2 ? pos : (side == 2 ? -half + 5 : half - 6);
                if (tx * tx + (tz + half - 12) * (tz + half - 12) < 18 * 18 || tx * tx + (tz - half + 3) * (tz - half + 3) < 14 * 14) continue;
                boolean far = true;
                for (int[] o : out) if (Math.hypot(o[0] - tx, o[1] - tz) < 11) far = false;
                if (!far) continue;
                out.add(new int[]{tx, tz, 1});
                if (!reachable(out, half, bones)) out.remove(out.size() - 1);
            }
        }
        for (int[] cn : new int[][]{{-half + 6, -half + 6}, {half - 7, -half + 6}, {-half + 6, half - 7}, {half - 7, half - 7}}) {     // 四個角落：補上角落的枝葉與陰影
            if (cn[0] * cn[0] + (cn[1] + half - 12) * (cn[1] + half - 12) < 18 * 18 || cn[0] * cn[0] + (cn[1] - half + 3) * (cn[1] - half + 3) < 14 * 14) continue;
            boolean far = true;
            for (int[] o : out) if (Math.hypot(o[0] - cn[0], o[1] - cn[1]) < 9) far = false;
            if (!far) continue;
            out.add(new int[]{cn[0], cn[1], 1});
            if (!reachable(out, half, bones)) out.remove(out.size() - 1);
        }
        for (int tries = 0; tries < 700 && out.size() < 28; tries++) {
            boolean midZone = mid < 8 && tries < 350;
            double d = midZone ? 19 + r.nextDouble() * 12 : 31 + r.nextDouble() * Math.max(1, half - 10 - 31);
            double ang = r.nextDouble() * Math.PI * 2;
            int tx = (int) Math.round(Math.cos(ang) * d), tz = (int) Math.round(Math.sin(ang) * d);
            if (Math.abs(tx) > half - 10 || Math.abs(tz) > half - 10) continue;
            if (tx * tx + (tz + half - 12) * (tz + half - 12) < 18 * 18 || tx * tx + (tz - half + 3) * (tz - half + 3) < 14 * 14) continue;
            boolean onBone = false;
            for (int[] b : bones) if (rectDist(b, tx, tz) < TREE_R + 2) onBone = true;
            if (onBone) continue;
            double gap = midZone ? 20 : 13;
            boolean far = true;
            for (int[] o : out) if (Math.hypot(o[0] - tx, o[1] - tz) < gap) far = false;
            if (!far) continue;
            out.add(new int[]{tx, tz, 0});
            if (!reachable(out, half, bones)) { out.remove(out.size() - 1); continue; }
            if (midZone) mid++;
        }
        return out;
    }

    private static double rectDist(int[] b, double x, double z) {
        double dx = Math.max(Math.max(b[0] - x, 0), x - (b[0] + b[2] - 1)), dz = Math.abs(z - b[1]);
        return Math.hypot(dx, dz);
    }

    private static boolean reachable(java.util.List<int[]> trees, int half, java.util.List<int[]> bones) {
        int n = 2 * half + 1;
        boolean[][] free = new boolean[n][n], walk = new boolean[n][n];
        for (int x = 0; x < n; x++) for (int z = 0; z < n; z++) {
            int wx = x - half, wz = z - half;
            free[x][z] = Math.abs(wx) <= half - 6 && Math.abs(wz) <= half - 6;
            walk[x][z] = Math.abs(wx) < half - 1 && Math.abs(wz) < half - 1;
        }
        for (int[] t : trees) {
            for (int x = Math.max(0, t[0] + half - TREE_R - BOSS_R); x <= Math.min(n - 1, t[0] + half + TREE_R + BOSS_R); x++)
                for (int z = Math.max(0, t[1] + half - TREE_R - BOSS_R); z <= Math.min(n - 1, t[1] + half + TREE_R + BOSS_R); z++) {
                    double dd = Math.hypot(x - half - t[0], z - half - t[1]);
                    if (dd <= TREE_R + BOSS_R) free[x][z] = false;
                    if (dd <= TREE_R) walk[x][z] = false;
                }
        }
        for (int[] b : bones) {
            for (int x = Math.max(0, b[0] + half - BOSS_R - 2); x <= Math.min(n - 1, b[0] + b[2] + half + BOSS_R + 1); x++)
                for (int z = Math.max(0, b[1] + half - BOSS_R - 2); z <= Math.min(n - 1, b[1] + half + BOSS_R + 2); z++) {
                    double dd = rectDist(b, x - half, z - half);
                    if (dd <= 1.5 + BOSS_R) free[x][z] = false;
                    if (dd <= 1.5) walk[x][z] = false;
                }
        }
        int sx = half, sz = -half + 12 + half;
        if (!free[sx][sz]) return false;
        boolean[][] seen = new boolean[n][n];
        java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
        q.add(new int[]{sx, sz}); seen[sx][sz] = true;
        while (!q.isEmpty()) {
            int[] c = q.poll();
            for (int[] dd : new int[][]{{1, 0}, {-1, 0}, {0, 1}, {0, -1}}) {
                int x = c[0] + dd[0], z = c[1] + dd[1];
                if (x < 0 || z < 0 || x >= n || z >= n || seen[x][z] || !free[x][z]) continue;
                seen[x][z] = true; q.add(new int[]{x, z});
            }
        }
        float[][] dist = new float[n][n];
        for (int x = 0; x < n; x++) for (int z = 0; z < n; z++) dist[x][z] = seen[x][z] ? 0f : 1e9f;
        for (int x = 0; x < n; x++) for (int z = 0; z < n; z++) {                      // 兩趟斜角距離轉換
            float v = dist[x][z];
            if (x > 0) v = Math.min(v, dist[x - 1][z] + 1f);
            if (z > 0) v = Math.min(v, dist[x][z - 1] + 1f);
            if (x > 0 && z > 0) v = Math.min(v, dist[x - 1][z - 1] + 1.414f);
            if (x < n - 1 && z > 0) v = Math.min(v, dist[x + 1][z - 1] + 1.414f);
            dist[x][z] = v;
        }
        for (int x = n - 1; x >= 0; x--) for (int z = n - 1; z >= 0; z--) {
            float v = dist[x][z];
            if (x < n - 1) v = Math.min(v, dist[x + 1][z] + 1f);
            if (z < n - 1) v = Math.min(v, dist[x][z + 1] + 1f);
            if (x < n - 1 && z < n - 1) v = Math.min(v, dist[x + 1][z + 1] + 1.414f);
            if (x > 0 && z < n - 1) v = Math.min(v, dist[x - 1][z + 1] + 1.414f);
            dist[x][z] = v;
        }
        for (int x = 0; x < n; x++) for (int z = 0; z < n; z++) if (walk[x][z] && dist[x][z] > REACH) return false;     // 有玩家站得到、卻打不到的躲藏點
        return true;
    }

    private static void swampTree(Ctx k, Random r, int tx, int tz, double inward, boolean rim) {
        org.bukkit.block.data.type.Leaves la = (org.bukkit.block.data.type.Leaves) Material.MANGROVE_LEAVES.createBlockData();
        org.bukkit.block.data.type.Leaves lb = (org.bukkit.block.data.type.Leaves) Material.DARK_OAK_LEAVES.createBlockData();
        la.setPersistent(true); lb.setPersistent(true);
        int H = 30 + r.nextInt(4);
        double lean = inward + (r.nextDouble() - 0.5) * 0.8, drift = (rim ? 9 : 5) + r.nextInt(4);
        int topx = tx, topz = tz;
        for (int y = 0; y <= H; y++) {                       // 彎曲上升的樹幹：下粗上細
            double u = Math.pow(y / (double) H, 1.5);
            int bx = tx + (int) Math.round(Math.cos(lean) * drift * u + Math.sin(y * 0.5) * 0.8), bz = tz + (int) Math.round(Math.sin(lean) * drift * u + Math.cos(y * 0.45) * 0.8);
            int w = y < 12 ? 3 : 2;
            for (int dx = 0; dx < w; dx++) for (int dz = 0; dz < w; dz++) k.set(bx + dx, y, bz + dz, y < 3 ? Material.MUDDY_MANGROVE_ROOTS : Material.MANGROVE_LOG);
            topx = bx; topz = bz;
        }
        for (int i = 0; i < 7; i++) {                        // 拱出地面的支柱根
            double a = i * Math.PI * 2 / 7 + r.nextDouble() * 0.5;
            int reach = 3 + r.nextInt(2), hgt = 7 + r.nextInt(4);
            for (double u = 0; u <= 1.001; u += 0.035) {
                int x = tx + 1 + (int) Math.round(Math.cos(a) * (1 + reach * u)), z = tz + 1 + (int) Math.round(Math.sin(a) * (1 + reach * u));
                int y = (int) Math.round(hgt * Math.pow(1 - u, 1.6));
                if (k.get(x, y, z) == Material.AIR) k.set(x, y, z, y == 0 ? Material.MUDDY_MANGROVE_ROOTS : Material.MANGROVE_ROOTS);
            }
        }
        java.util.List<int[]> clumps = new java.util.ArrayList<>();
        clumps.add(new int[]{topx, 29, topz, 11});
        for (int i = 0; i < 4; i++) {                        // 橫生的粗枝（高度 ≥ 20），末端長出樹葉團
            double a = i < 3 ? inward + (r.nextDouble() - 0.5) * 1.5 : r.nextDouble() * Math.PI * 2;      // 多數粗枝伸向場地中央
            int len = (rim ? 13 : 8) + r.nextInt(7), by = 27 + r.nextInt(2);
            for (int j = 1; j <= len; j++) {
                int x = topx + (int) Math.round(Math.cos(a) * j), z = topz + (int) Math.round(Math.sin(a) * j), y = by + j / 4;
                k.set(x, y, z, Material.MANGROVE_LOG); k.set(x + 1, y, z, Material.MANGROVE_LOG);
            }
            clumps.add(new int[]{topx + (int) Math.round(Math.cos(a) * len), by + len / 4 + 2, topz + (int) Math.round(Math.sin(a) * len), 6 + r.nextInt(3)});
        }
        for (int[] c : clumps) {                             // 不規則的寬冠，最低一層不低於 21 格
            int rad = c[3];
            java.util.List<int[]> holes = new java.util.ArrayList<>();
            for (int hn = r.nextInt(3); hn > 0; hn--) holes.add(new int[]{c[0] + r.nextInt(rad + 1) - rad / 2, c[2] + r.nextInt(rad + 1) - rad / 2, 1 + r.nextInt(2)});
            for (int dy = -1; dy <= 4; dy++) {
                int rr = dy < 0 ? rad - 3 : dy < 2 ? rad : dy == 2 ? rad - 2 : dy == 3 ? rad - 4 : Math.max(2, rad - 6);
                if (rr < 1) continue;
                for (int dx = -rr; dx <= rr; dx++) for (int dz = -rr; dz <= rr; dz++) {
                    if (dx * dx + dz * dz > rr * rr + r.nextInt(rr + 1) || r.nextInt(100) < 22) continue;
                    int ax = c[0] + dx, az = c[2] + dz;
                    if (ax * ax + az * az < 13 * 13 && r.nextInt(100) < 68) continue;       // 場地中央上方留天窗：雨與雨聲才進得來（稍微補回一些葉子）
                    boolean hole = false;
                    for (int[] ho : holes) if ((ax - ho[0]) * (ax - ho[0]) + (az - ho[1]) * (az - ho[1]) <= ho[2] * ho[2]) hole = true;
                    if (hole) continue;                                                       // 一兩個小孔：淺淺透下雨與光線
                    int y = c[1] + dy;
                    if (y < 28) continue;
                    if (k.get(c[0] + dx, y, c[2] + dz) == Material.AIR) k.data(c[0] + dx, y, c[2] + dz, r.nextInt(3) == 0 ? lb : la);
                }
            }
        }
        for (int[] c : clumps) {                             // 垂下的氣根與發光果
            for (int i = 0; i < c[3] * 2; i++) {
                int x = c[0] + r.nextInt(2 * c[3] + 1) - c[3], z = c[2] + r.nextInt(2 * c[3] + 1) - c[3], y = c[1] - 1;
                while (y > 14 && k.get(x, y, z) == Material.AIR && k.get(x, y + 1, z) != Material.AIR && y == c[1] - 1) break;
                if (k.get(x, y + 1, z) != Material.LAVA && k.get(x, y + 1, z) != Material.AIR && k.get(x, y, z) == Material.AIR) {
                    int len = 1 + r.nextInt(4);
                    for (int j = 0; j < len && k.get(x, y - j, z) == Material.AIR; j++) k.set(x, y - j, z, Material.HANGING_ROOTS);
                }
            }
            if (k.get(c[0] + 2, c[1] - 1, c[2] + 1) == Material.AIR) k.set(c[0] + 2, c[1] - 1, c[2] + 1, Material.SHROOMLIGHT);
        }
        for (int i = 0; i < 6; i++) {                        // 樹根旁的蕈菇
            int x = tx + r.nextInt(13) - 6, z = tz + r.nextInt(13) - 6;
            if (k.get(x, 0, z) == Material.AIR && k.get(x, -1, z) != Material.WATER) k.set(x, 0, z, r.nextBoolean() ? Material.RED_MUSHROOM : Material.BROWN_MUSHROOM);
        }
    }

    // ───────────── 地獄三頭犬：冥府之門（黑石地板、巨大拱門、鎖鏈柱；三顆頭需要大量空地） ─────────────
    private static void cerberus(Ctx k, int half, int h) {
        Random r = k.rnd;
        shell(k, half, h, new Material[]{Material.POLISHED_BLACKSTONE_BRICKS, Material.BLACKSTONE, Material.POLISHED_BLACKSTONE, Material.CRACKED_POLISHED_BLACKSTONE_BRICKS, Material.BASALT},
                Material.POLISHED_BLACKSTONE_BRICKS, Material.POLISHED_BLACKSTONE_BRICK_SLAB, 13);
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {      // 發光的熔岩裂紋（岩漿塊，走上去會燙，要避開）
            if (k.rnd.nextInt(100) < 3 && x * x + z * z > 80) k.set(x, -1, z, Material.OCHRE_FROGLIGHT);      // 發光的熔岩裂紋（只發光，不燙人）
        }
        disc(k, 0, 0, 13, -1, Material.GILDED_BLACKSTONE); disc(k, 0, 0, 8, -1, Material.CHISELED_POLISHED_BLACKSTONE); k.set(0, -1, 0, Material.CRYING_OBSIDIAN);
        // 北牆的巨大拱門（寬 16、高 16），門內是靈魂火
        int gz = -half + 1;
        for (int x = -13; x <= 13; x++) for (int y = 0; y <= 25; y++) {
            boolean frame = Math.abs(x) >= 11 || y >= 23;
            k.set(x, y, gz, frame ? Material.OBSIDIAN : Material.BARRIER);      // 門內是看得見、碰不到的靈魂火
            k.set(x, y, gz - 1, frame ? Material.CRYING_OBSIDIAN : (y == 0 ? Material.SOUL_SOIL : Material.SOUL_FIRE));
        }
        for (int[] p : new int[][]{{-30, -18}, {27, -18}, {-30, 16}, {27, 16}, {-16, -33}, {13, -33}, {-16, 31}, {13, 31}}) {   // 鎖鏈巨柱：高 20、粗 4
            thick(k, p[0], p[1], 4, 0, 20, Material.POLISHED_BLACKSTONE_BRICKS);
            thick(k, p[0], p[1], 4, 21, 21, Material.CHISELED_POLISHED_BLACKSTONE);
            for (int y = 3; y < 21; y++) k.set(p[0] + 1, y, p[1] - 1, Material.IRON_CHAIN);
            k.set(p[0] + 1, 22, p[1] + 1, Material.SOUL_LANTERN);
        }
        for (int i = 0; i < 20; i++) {                       // 散落的碎岩
            int rx = r.nextInt(2 * half - 6) - half + 3, rz = r.nextInt(2 * half - 6) - half + 3;
            if (rx * rx + rz * rz < 220) continue;
            thick(k, rx, rz, 3, 0, 1 + r.nextInt(4), Material.BLACKSTONE);
        }
        // 地獄感的裝飾：岩漿池（有黑石矮牆圍著，放在邊緣不擋戰鬥區）、高火盆、垂下的鎖鏈、骨堆與骷髏
        for (int[] pool : new int[][]{{-37, 4}, {36, 4}, {0, 36}}) {
            for (int x = -6; x <= 6; x++) for (int z = -6; z <= 6; z++) {
                int d2 = x * x + z * z;
                if (d2 <= 16) { k.set(pool[0] + x, -2, pool[1] + z, Material.BLACKSTONE); k.set(pool[0] + x, -1, pool[1] + z, Material.LAVA); }
                else if (d2 <= 25) { k.set(pool[0] + x, -1, pool[1] + z, Material.BLACKSTONE); k.set(pool[0] + x, 0, pool[1] + z, Material.POLISHED_BLACKSTONE_BRICK_WALL); }
            }
        }
        for (int i = 0; i < 10; i++) {
            double ang = i * Math.PI * 2 / 10 + 0.3;
            int bx = (int) Math.round(Math.cos(ang) * 22), bz = (int) Math.round(Math.sin(ang) * 22);
            if (bz < -half + 12 && Math.abs(bx) < 10) continue;
            for (int y = 0; y <= 4; y++) k.set(bx, y, bz, Material.POLISHED_BLACKSTONE_BRICKS);
            k.set(bx, 5, bz, Material.NETHERRACK); k.set(bx, 6, bz, Material.FIRE);
        }
        for (int i = 0; i < 18; i++) {
            int cx2 = r.nextInt(2 * half - 10) - half + 5, cz2 = r.nextInt(2 * half - 10) - half + 5;
            int len = 5 + r.nextInt(5);
            for (int y = h - 1; y > h - 1 - len; y--) if (k.get(cx2, y, cz2) == Material.AIR) k.set(cx2, y, cz2, Material.IRON_CHAIN);
        }
        for (int sx : new int[]{-1, 1}) {
            for (int j = 0; j < 4; j++) { for (int y = 0; y <= 2 + j % 2; y++) k.set(sx * (14 + j), y, -half + 4, Material.BONE_BLOCK); k.set(sx * (14 + j), 3 + j % 2, -half + 4, Material.WITHER_SKELETON_SKULL); }
        }
        lamps(k, half, h, Material.SHROOMLIGHT, 14);
    }

    // ───────────── 阿瑞斯：戰神營地（木柵欄、戰旗、盾牆、武器架；開闊戰場） ─────────────
    private static void ares(Ctx k, int half, int h) {
        Random r = k.rnd;
        for (int x = -half; x <= half; x++) for (int z = -half; z <= half; z++) {
            boolean edge = Math.abs(x) == half || Math.abs(z) == half;
            k.set(x, -2, z, Material.DIRT);
            Material[] fl = {Material.COARSE_DIRT, Material.COARSE_DIRT, Material.PACKED_MUD, Material.GRAVEL, Material.DIRT_PATH};
            k.set(x, -1, z, fl[r.nextInt(fl.length)]);
            if (edge) {
                int top = 13 + ((x + z) % 3 == 0 ? 3 : 0);
                for (int y = 0; y <= top; y++) k.set(x, y, z, Material.SPRUCE_LOG);           // 尖頭木柵牆
                for (int y = top + 1; y < h; y++) k.set(x, y, z, Material.BARRIER);
            }
            k.set(x, h, z, Material.BARRIER);
        }
        for (int a = -14; a <= 14; a++) for (int b = -14; b <= 14; b++) if (Math.abs(a) + Math.abs(b) <= 17) k.set(a, -1, b, Material.STONE_BRICKS);
        for (int st = 0; st < 4; st++) for (int a = -(11 - st * 3); a <= 11 - st * 3; a++) for (int b = -(11 - st * 3); b <= 11 - st * 3; b++) k.set(a, st, b, st == 3 ? Material.POLISHED_ANDESITE : Material.STONE_BRICKS);
        k.set(0, 4, 0, Material.GOLD_BLOCK);
        for (int[] p : new int[][]{{-26, -18}, {26, -18}, {-26, 18}, {26, 18}, {-37, 0}, {37, 0}, {0, -34}, {0, 34}}) {   // 戰旗：高 18
            for (int y = 0; y <= 17; y++) k.set(p[0], y, p[1], Material.SPRUCE_FENCE);
            for (int y = 11; y <= 17; y++) for (int dx = 1; dx <= 5; dx++) k.set(p[0] + dx, y, p[1], Material.RED_WOOL);
            k.set(p[0], 18, p[1], Material.LANTERN);
        }
        for (int i = 0; i < 10; i++) {                       // 盾牆：寬 5、高 3
            int sx = r.nextInt(2 * half - 14) - half + 7, sz = r.nextInt(2 * half - 14) - half + 7;
            if (sx * sx + sz * sz < 300) continue;
            for (int a = 0; a < 7; a++) for (int y = 0; y < 4; y++) k.set(sx + a, y, sz, y == 1 && a % 2 == 0 ? Material.RED_WOOL : Material.POLISHED_ANDESITE);
        }
        for (int i = 0; i < 6; i++) {                        // 武器架與營火
            int wx = r.nextInt(2 * half - 12) - half + 6, wz = r.nextInt(2 * half - 12) - half + 6;
            if (wx * wx + wz * wz < 170) continue;
            for (int a = 0; a < 4; a++) { k.set(wx + a, 0, wz, Material.SPRUCE_FENCE); k.set(wx + a, 1, wz, Material.IRON_BARS); k.set(wx + a, 2, wz, Material.SPRUCE_FENCE); }
            k.set(wx + 1, 0, wz + 2, Material.CAMPFIRE);
        }
        for (int i = 0; i < 12; i++) {                       // 彈坑
            int cx = r.nextInt(2 * half - 10) - half + 5, cz = r.nextInt(2 * half - 10) - half + 5;
            if (cx * cx + cz * cz < 150) continue;
            disc(k, cx, cz, 2, -1, Material.COARSE_DIRT); disc(k, cx, cz, 1, -1, Material.BLACKSTONE);
        }
    }

    // ───────────── 海拉：海姆冥界（深板岩、巨大肋骨拱門、靈魂火；中央是王座） ─────────────
    private static void hel(Ctx k, int half, int h) {
        Random r = k.rnd;
        shell(k, half, h, new Material[]{Material.DEEPSLATE_TILES, Material.DEEPSLATE_BRICKS, Material.COBBLED_DEEPSLATE, Material.SOUL_SOIL, Material.POLISHED_DEEPSLATE},
                Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_BRICK_SLAB, 12);
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {
            if (r.nextInt(100) < 7) k.set(x, -1, z, r.nextBoolean() ? Material.PACKED_ICE : Material.SOUL_SAND);
        }
        disc(k, 0, 0, 10, -1, Material.POLISHED_BLACKSTONE); disc(k, 0, 0, 6, -1, Material.SOUL_SOIL); k.set(0, -1, 0, Material.BEACON);
        // 北側王座：三層台階＋高背椅
        for (int st = 0; st < 3; st++) for (int x = -8 + st * 2; x <= 8 - st * 2; x++) for (int z = -half + 2; z <= -half + 5 - st; z++) k.set(x, st, z, Material.POLISHED_DEEPSLATE);
        for (int y = 3; y <= 14; y++) { k.set(-3, y, -half + 3, Material.BONE_BLOCK); k.set(3, y, -half + 3, Material.BONE_BLOCK); }
        for (int x = -3; x <= 3; x++) for (int y = 12; y <= 14; y++) k.set(x, y, -half + 3, Material.BONE_BLOCK);
        for (int x = -2; x <= 2; x++) { k.set(x, 15, -half + 3, Material.SOUL_LANTERN); k.set(x, 3, -half + 4, Material.POLISHED_DEEPSLATE_SLAB); }
        // 巨大肋骨拱門：每隔 10 格一對，高 16（拱型）
        for (int zz = -22; zz <= 22; zz += 11) for (int side : new int[]{-1, 1}) {
            for (int y = 0; y <= 16; y++) {
                double t = y / 16.0;
                int x = (int) Math.round(side * (30 - 14 * Math.sin(t * Math.PI / 2)));
                k.set(x, y, zz, Material.BONE_BLOCK); k.set(x + side, y, zz, Material.BONE_BLOCK);
            }
            for (int y = 0; y <= 3; y++) k.set(side * 31, y, zz, Material.SOUL_LANTERN);
        }
        for (int i = 0; i < 16; i++) {                       // 靈魂火盆
            int fx = r.nextInt(2 * half - 8) - half + 4, fz = r.nextInt(2 * half - 8) - half + 4;
            if (fx * fx + fz * fz < 120) continue;
            thick(k, fx, fz, 1, 0, 2, Material.DEEPSLATE_BRICK_WALL); k.set(fx, 3, fz, Material.SOUL_CAMPFIRE);
        }
        lamps(k, half, h, Material.SOUL_LANTERN, 0);
    }

    // ───────────── 芬里爾：鎖鏈冰原（巨大冰刺、斷鏈巨岩、結冰湖面；開闊但要躲衝撞） ─────────────
    private static void fenrir(Ctx k, int half, int h) {
        Random r = k.rnd;
        shell(k, half, h, new Material[]{Material.SNOW_BLOCK, Material.SNOW_BLOCK, Material.PACKED_ICE, Material.STONE, Material.BLUE_ICE},
                Material.PACKED_ICE, Material.BLUE_ICE, 18);
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {
            if (x * x + z * z <= 34 * 34 && r.nextInt(100) < 70) k.set(x, -1, z, Material.BLUE_ICE);                     // 中央結冰湖面
            if (Math.abs(x) >= half - 4 || Math.abs(z) >= half - 4) {                                                     // 外圈冰崖
                int ch = r.nextInt(100) < 35 ? 2 + r.nextInt(7) : 0;
                for (int y = 0; y < ch; y++) k.set(x, y, z, r.nextInt(3) == 0 ? Material.BLUE_ICE : Material.PACKED_ICE);
            }
        }
        // 中央：斷鏈巨岩（格萊普尼爾被掙斷的地方）
        for (int x = -9; x <= 9; x++) for (int z = -9; z <= 9; z++) {
            double d = Math.sqrt(x * x + z * z);
            if (d <= 9) { int hh = (int) Math.round(11 - d * 0.8 + r.nextInt(2)); for (int y = 0; y < hh; y++) k.set(x, y, z, y > hh - 2 ? Material.SNOW_BLOCK : Material.STONE); }
        }
        for (int i = 0; i < 8; i++) {                        // 從巨岩伸出的斷鏈
            double a = i * Math.PI / 4;
            for (int d = 10; d < 22; d++) { int cx = (int) Math.round(Math.cos(a) * d), cz = (int) Math.round(Math.sin(a) * d); k.set(cx, 0, cz, Material.IRON_CHAIN); if (d % 3 == 0) k.set(cx, 1, cz, Material.IRON_CHAIN); }
        }
        for (int i = 0; i < 14; i++) {                       // 冰刺：高 10～18，越往上越細
            int ix = r.nextInt(2 * half - 20) - half + 10, iz = r.nextInt(2 * half - 20) - half + 10;
            if (ix * ix + iz * iz < 24 * 24) continue;
            int ih = 14 + r.nextInt(13);
            for (int y = 0; y < ih; y++) {
                int w = y < ih / 3 ? 4 : y < ih * 2 / 3 ? 3 : 2;
                thick(k, ix, iz, w, y, y, y % 5 == 4 ? Material.BLUE_ICE : Material.PACKED_ICE);
            }
        }
        for (int i = 0; i < 10; i++) {                       // 刻著符文的巨石板：掩體
            int sx = r.nextInt(2 * half - 16) - half + 8, sz = r.nextInt(2 * half - 16) - half + 8;
            if (sx * sx + sz * sz < 24 * 24) continue;
            for (int a = 0; a < 8; a++) for (int y = 0; y < 7; y++) k.set(sx + a, y, sz, y == 3 && a % 2 == 1 ? Material.LAPIS_BLOCK : Material.CHISELED_STONE_BRICKS);
        }
        // 諸神黃昏的戰場：插在地上的斷劍、裂開的盾牌、斜插的長矛（可當掩體；不在中央戰區與兩側出生點附近）
        for (int i = 0, made = 0; i < 400 && made < 34; i++) {
            int wx = r.nextInt(2 * half - 20) - half + 10, wz = r.nextInt(2 * half - 20) - half + 10;
            if (wx * wx + wz * wz < 24 * 24) continue;
            if (wx * wx + (wz + half - 14) * (wz + half - 14) < 16 * 16 || wx * wx + (wz - half + 3) * (wz - half + 3) < 12 * 12) continue;
            if (k.get(wx, 0, wz) != Material.AIR) continue;
            int kind = made % 3;
            made++;
            if (kind == 0) {                                  // 斷劍：劍身、護手、劍柄、劍首
                int bl = 6 + r.nextInt(6);
                for (int y = 0; y < bl; y++) { k.set(wx, y, wz, Material.IRON_BLOCK); if (y > 1 && y < bl - 1) k.set(wx + 1, y, wz, y % 3 == 0 ? Material.IRON_BLOCK : Material.AIR); }
                k.set(wx, bl, wz, Material.IRON_BARS);
                for (int g = -2; g <= 2; g++) k.set(wx + g, bl - 3 < 2 ? 2 : bl - 3, wz, g == 0 ? Material.GOLD_BLOCK : Material.CUT_COPPER);
                k.set(wx, 0, wz + 1, Material.COBBLESTONE); k.set(wx, 0, wz - 1, Material.COBBLESTONE);
            } else if (kind == 1) {                           // 裂開的圓盾（垂直立著）
                boolean alongX = r.nextBoolean();
                for (int a = -3; a <= 3; a++) for (int b2 = 0; b2 <= 6; b2++) {
                    double d = Math.sqrt(a * a + (b2 - 3) * (b2 - 3));
                    if (d > 3.3 || (a == 1 && b2 > 3) || (a == -1 && b2 < 3 && b2 > 1 && r.nextInt(3) == 0)) continue;     // 裂縫
                    Material m = d < 1.2 ? Material.IRON_BLOCK : (d > 2.4 ? Material.DARK_OAK_PLANKS : Material.SPRUCE_PLANKS);
                    k.set(alongX ? wx + a : wx, b2, alongX ? wz : wz + a, m);
                }
            } else {                                          // 斜插的長矛
                double ang = r.nextDouble() * Math.PI * 2;
                for (int j = 0; j < 12; j++) {
                    int px = wx + (int) Math.round(Math.cos(ang) * j * 0.5), pz = wz + (int) Math.round(Math.sin(ang) * j * 0.5), py = j;
                    k.set(px, py, pz, j > 9 ? Material.IRON_BLOCK : Material.DARK_OAK_FENCE);
                }
            }
        }
        lamps(k, half, h, Material.SEA_LANTERN, 16);
    }

    // ───────────── 第三批首領（12/13）：招式會用到的位置在 boss.Layouts ─────────────

    /** 卡庫斯：煙燻洞穴（低矮的洞頂、焦黑的地面、牆邊冒煙的營火）。 */
    private static void cacus(Ctx k, int half, int h) {
        Random r = k.rnd;
        box(k, half, h, new Material[]{Material.BLACKSTONE, Material.BASALT, Material.BLACKSTONE, Material.COAL_BLOCK, Material.TUFF}, Material.DEEPSLATE, Material.POLISHED_BLACKSTONE, Material.BLACKSTONE, false);
        for (int i = 0; i < 14; i++) {                     // 洞頂垂下的石筍（高處，不擋路）
            int x = r.nextInt(2 * half - 3) - half + 2, z = r.nextInt(2 * half - 3) - half + 2;
            k.set(x, h - 1, z, Material.POINTED_DRIPSTONE);
        }
        for (int i = 0; i < 8; i++) {                      // 牆邊的營火：煙往上飄
            double a = i * Math.PI / 4;
            int x = (int) Math.round(Math.cos(a) * (half - 2)), z = (int) Math.round(Math.sin(a) * (half - 2));
            if (z > half - 6) continue;
            k.set(x, 0, z, Material.CAMPFIRE);
        }
        for (int i = 0; i < 10; i++) {                     // 散落的骨頭與牛頭（卡庫斯偷來的牛）
            int x = r.nextInt(2 * half - 7) - half + 4, z = r.nextInt(2 * half - 7) - half + 4;
            if (x * x + z * z < 16 || z > half - 6) continue;
            k.set(x, 0, z, r.nextBoolean() ? Material.BONE_BLOCK : Material.SKELETON_SKULL);
        }
        lamps(k, half, h, Material.SHROOMLIGHT, 5);
    }

    /** 阿拉克涅：織網洞（6 根撐到洞頂的石柱；高處掛滿蛛網，地面乾淨）。 */
    private static void arachne(Ctx k, int half, int h) {
        Random r = k.rnd;
        box(k, half, h, new Material[]{Material.DEEPSLATE, Material.TUFF, Material.COBBLED_DEEPSLATE, Material.DEEPSLATE, Material.MOSS_BLOCK}, Material.DEEPSLATE_BRICKS, Material.DEEPSLATE_TILES, Material.DEEPSLATE, false);
        for (int[] p : com.magicsurvival.core.boss.Layouts.ARACHNE_PILLARS) {
            thick(k, p[0], p[1], 3, 0, h - 1, Material.DEEPSLATE_TILES);
            for (int y = h - 5; y < h; y++) for (int dx = -1; dx <= 3; dx++) for (int dz = -1; dz <= 3; dz++)
                if ((dx < 0 || dx > 2 || dz < 0 || dz > 2) && r.nextInt(100) < 40) k.set(p[0] + dx, y, p[1] + dz, Material.COBWEB);
        }
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++)
            if (r.nextInt(100) < 3 && k.get(x, h - 1, z) == Material.AIR) k.set(x, h - 1, z, Material.COBWEB);
        for (int i = 0; i < 8; i++) {                      // 被裹住的獵物（牆邊）
            int x = r.nextInt(2 * half - 5) - half + 3;
            int z = r.nextBoolean() ? -half + 2 : (r.nextBoolean() ? half - 8 : 0);
            if (Math.abs(x) < 6 && z == 0) continue;
            k.set(x, 0, z, Material.COBWEB); k.set(x, 1, z, Material.WHITE_WOOL);
        }
        lamps(k, half, h, Material.SHROOMLIGHT, 6);
    }

    /** 斯卡蒂：雪山山口（北側一面高坡、場中一排石柱；雪崩來時躲柱子後面）。 */
    private static void skadi(Ctx k, int half, int h) {
        Random r = k.rnd;
        box(k, half, h, new Material[]{Material.SNOW_BLOCK, Material.SNOW_BLOCK, Material.PACKED_ICE, Material.STONE, Material.SNOW_BLOCK}, Material.STONE, Material.SNOW_BLOCK, Material.BARRIER, true);
        int sz = com.magicsurvival.core.boss.Layouts.SKADI_SLOPE_Z;
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < sz; z++) {
            int hh = (int) Math.round((sz - z) * 0.55);
            for (int y = 0; y < hh; y++) k.set(x, y, z, y == hh - 1 ? Material.SNOW_BLOCK : (r.nextInt(4) == 0 ? Material.STONE : Material.SNOW_BLOCK));
        }
        int pz = com.magicsurvival.core.boss.Layouts.SKADI_PILLAR_Z;
        for (int px : com.magicsurvival.core.boss.Layouts.SKADI_PILLAR_X) {
            thick(k, px, pz, 3, 0, 6, Material.ANDESITE);
            thick(k, px, pz, 3, 7, 7, Material.SNOW_BLOCK);
        }
        for (int i = 0; i < 12; i++) {                     // 兩側的雲杉
            int x = (i % 2 == 0 ? -1 : 1) * (half - 2 - r.nextInt(3)), z = r.nextInt(2 * half - 30) - half + 22;
            if (z > half - 6) continue;
            for (int y = 0; y < 6; y++) k.set(x, y, z, Material.SPRUCE_LOG);
            for (int y = 3; y < 8; y++) for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
                if ((dx != 0 || dz != 0) && y < 7 && Math.abs(x + dx) < half) k.set(x + dx, y, z + dz, Material.SPRUCE_LEAVES);
            k.set(x, 7, z, Material.SPRUCE_LEAVES);
        }
    }

    /** 塞壬：礁島（中央斷桅、三座礁岩棲台；外圈是淺海）。 */
    private static void siren(Ctx k, int half, int h) {
        Random r = k.rnd;
        box(k, half, h, new Material[]{Material.SAND, Material.SAND, Material.SANDSTONE, Material.GRAVEL}, Material.PRISMARINE_BRICKS, Material.DARK_PRISMARINE, Material.BARRIER, true);
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {
            double d = Math.sqrt(x * x + z * z);
            if (d > 18 + r.nextInt(2)) { k.set(x, -1, z, r.nextInt(5) == 0 ? Material.PRISMARINE : Material.SAND); k.set(x, 0, z, Material.WATER); }
        }
        k.col(-1, -1, 0, 9, Material.SPRUCE_LOG); k.col(0, -1, 0, 7, Material.SPRUCE_LOG); k.col(-1, 0, 0, 6, Material.SPRUCE_LOG); k.col(0, 0, 0, 10, Material.SPRUCE_LOG);
        for (int x = -4; x <= 2; x++) k.set(x, 7, -1, Material.STRIPPED_SPRUCE_LOG);
        k.set(3, 6, -1, Material.WHITE_WOOL); k.set(-5, 6, -1, Material.WHITE_WOOL);
        k.set(1, 0, 1, Material.LANTERN);
        for (int[] p : com.magicsurvival.core.boss.Layouts.SIREN_PERCHES) {
            thick(k, p[0], p[1], 3, 0, 3, Material.PRISMARINE);
            k.set(p[0] + 1, 3, p[1] + 1, Material.DARK_PRISMARINE);
        }
        for (int i = 0; i < 30; i++) {                     // 珊瑚與海草
            int x = r.nextInt(2 * half - 3) - half + 2, z = r.nextInt(2 * half - 3) - half + 2;
            if (k.get(x, 0, z) != Material.WATER) continue;
            if (r.nextBoolean()) { k.set(x, -1, z, Material.BRAIN_CORAL_BLOCK); }
            else { k.set(x, -1, z, Material.SEA_LANTERN); }
        }
    }

    /** 耶夢加得：海岸礁環（大片淺灘；巨蛇的身體在招式裡畫成環）。 */
    private static void jormungandr(Ctx k, int half, int h) {
        Random r = k.rnd;
        box(k, half, h, new Material[]{Material.SAND, Material.SAND, Material.GRAVEL, Material.SANDSTONE, Material.PRISMARINE}, Material.DARK_PRISMARINE, Material.PRISMARINE_BRICKS, Material.BARRIER, true);
        double R = com.magicsurvival.core.boss.Layouts.JORM_RING[0];
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {
            double d = Math.sqrt(x * x + z * z);
            if (d > R + 1) { k.set(x, -1, z, Material.PRISMARINE); k.set(x, 0, z, Material.WATER); }
            else if (d > R - 2) k.set(x, -1, z, Material.DARK_PRISMARINE);
            else if (r.nextInt(100) < 6) k.set(x, -1, z, Material.SEA_LANTERN);
        }
        disc(k, 0, 0, 5, -1, Material.CHISELED_SANDSTONE);
        k.set(0, -1, 0, Material.SEA_LANTERN);
    }

    /** 堤豐：埃特納火山口（玄武岩地面、環形矮牆、牆外岩漿溝；南側一座石橋通往出生點）。 */
    private static void typhon(Ctx k, int half, int h) {
        Random r = k.rnd;
        shell(k, half, h, new Material[]{Material.BASALT, Material.BLACKSTONE, Material.SMOOTH_BASALT, Material.COBBLED_DEEPSLATE, Material.BASALT}, Material.BLACKSTONE, Material.POLISHED_BLACKSTONE, 10);
        int wall = com.magicsurvival.core.boss.Layouts.TYPHON_WALL, tin = com.magicsurvival.core.boss.Layouts.TYPHON_TRENCH_IN, tout = com.magicsurvival.core.boss.Layouts.TYPHON_TRENCH_OUT;
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {
            double d = Math.sqrt(x * x + z * z);
            boolean bridge = z > 0 && Math.abs(x) <= 2;
            if (d >= wall && d < wall + 1.5 && !bridge) { k.set(x, 0, z, Material.POLISHED_BLACKSTONE_BRICKS); k.set(x, 1, z, Material.BLACKSTONE_WALL); }
            else if (d >= tin && d <= tout) { if (bridge) k.set(x, -1, z, Material.POLISHED_BLACKSTONE_BRICKS); else { k.set(x, -2, z, Material.BASALT); k.set(x, -1, z, Material.LAVA); } }
            else if (d > tout + 1 && z < half - 6) { int hh = 1 + r.nextInt(3) + (int) ((d - tout) * 0.6); for (int y = 0; y < hh; y++) k.set(x, y, z, r.nextInt(5) == 0 ? Material.MAGMA_BLOCK : Material.BASALT); }
            else if (d < wall - 2 && r.nextInt(100) < 2) k.set(x, -1, z, Material.GILDED_BLACKSTONE);
        }
        disc(k, 0, 0, 6, -1, Material.SMOOTH_BASALT);
    }

    /** 尼德霍格：世界樹根下的腐爛洞窟（三條巨根橫過地面，可以從缺口穿過）。 */
    private static void nidhogg(Ctx k, int half, int h) {
        Random r = k.rnd;
        box(k, half, h, new Material[]{Material.ROOTED_DIRT, Material.MUD, Material.PODZOL, Material.COARSE_DIRT, Material.MUDDY_MANGROVE_ROOTS}, Material.DEEPSLATE, Material.MUD_BRICKS, Material.DEEPSLATE, false);
        for (int[] root : com.magicsurvival.core.boss.Layouts.NIDHOGG_ROOTS)
            for (int[] c : com.magicsurvival.core.boss.Layouts.rootCells(root)) k.set(c[0], c[1], c[2], Material.MANGROVE_LOG);
        for (int x = -half + 1; x < half; x++) for (int z = -half + 1; z < half; z++) {
            if (r.nextInt(100) < 4) k.set(x, h - 1, z, Material.HANGING_ROOTS);
            if (r.nextInt(100) < 2) k.set(x, h - 1, z, Material.GLOW_LICHEN);
        }
        for (int i = 0; i < 16; i++) {                     // 腐爛的骨堆
            int x = r.nextInt(2 * half - 9) - half + 5, z = r.nextInt(2 * half - 9) - half + 5;
            if (k.get(x, 0, z) != Material.AIR || z > half - 6) continue;
            k.set(x, 0, z, Material.BONE_BLOCK);
        }
        lamps(k, half, h, Material.SHROOMLIGHT, 10);
    }
}
