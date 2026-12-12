package com.magicsurvival.core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 主城藍圖（純計算、不依賴 Bukkit，方便離線預覽）。
 * 空中浮島：直徑約 90 格，中央噴泉、四座神殿（北＝星象、東＝寶石商、西＝提煉所，南是入口）、外圍列柱與矮牆。
 * 地面表層方塊 Y=64，玩家站在 Y=65。
 */
public final class CityPlan {
    public static final int VERSION = 6;
    /** 世界之樹傳送台中心（東南角，見 WorldTreeService）。 */
    public static final int TREE_PAD_X = 20, TREE_PAD_Z = 20;
    /** 主城傳送祭壇（青金石磁石方塊）的位置。 */
    public static final int ALTAR_X = 0, ALTAR_Y = 65, ALTAR_Z = 26;
    public static final int FLOOR = 64;
    public static final double ISLAND_R = 44.5;
    public static final double SPAWN_X = 0.5, SPAWN_Y = 65, SPAWN_Z = 33.5;
    public static final float SPAWN_YAW = 180f;

    public record B(String mat, String data) {}
    public record Npc(String id, String name, String profession, double x, double y, double z, float yaw) {}

    public interface Sink { void set(int x, int y, int z, String mat, String data); }

    private final Map<Long, B> blocks = new LinkedHashMap<>();
    private final List<Npc> npcs = new ArrayList<>();

    public static CityPlan build() {
        CityPlan p = new CityPlan();
        p.island();
        p.surface();
        p.fountain();
        p.colonnade();
        p.wall();
        p.beds();
        p.lampPosts();
        p.arrival();
        p.cityAltar();
        p.storyPortal();
        p.treePad();
        p.pavilion(0, 1, "star");
        p.pavilion(-1, 0, "gems");
        p.pavilion(1, 0, "refine");
        // 廣場上的兩位閒聊 NPC（原任務 NPC，任務已拿掉）：老獵人在西南角，城門斥候在南門內
        p.npcs.add(new Npc("hunter", "老獵人", "FLETCHER", -16.5, FLOOR + 1, 18.5, -138f));
        p.npcs.add(new Npc("scout", "城門斥候", "WEAPONSMITH", 5.5, FLOOR + 1, 29.5, 51f));
        return p;
    }

    public List<Npc> npcs() { return npcs; }

    public void emit(Sink s) {
        for (Map.Entry<Long, B> e : blocks.entrySet()) {
            long k = e.getKey();
            int x = (int) (k >> 40) - 4096, y = (int) ((k >> 20) & 0xFFFFF) - 1024, z = (int) (k & 0xFFFFF) - 4096;
            s.set(x, y, z, e.getValue().mat(), e.getValue().data());
        }
    }

    public int size() { return blocks.size(); }

    public B at(int x, int y, int z) { return blocks.get(key(x, y, z)); }

    private static long key(int x, int y, int z) {
        return ((long) (x + 4096) << 40) | ((long) (y + 1024) << 20) | (z + 4096);
    }

    private void put(int x, int y, int z, String mat) { put(x, y, z, mat, ""); }

    private void put(int x, int y, int z, String mat, String data) {
        blocks.put(key(x, y, z), new B(mat, data));
    }

    private static double r(int x, int z) { return Math.hypot(x, z); }

    private static int hash(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return h & 0x7fffffff;
    }

    // ------------------------------------------------------------------ 島

    private void island() {
        int R = (int) Math.ceil(ISLAND_R);
        for (int x = -R; x <= R; x++) {
            for (int z = -R; z <= R; z++) {
                double r = r(x, z);
                if (r > ISLAND_R) continue;
                double t = r / ISLAND_R;
                int depth = (int) Math.round(30 * (1 - t * t));   // 下方倒圓錐
                for (int d = 0; d <= depth; d++) {
                    int y = FLOOR - 1 - d;
                    String m;
                    if (d <= 1) m = r > ISLAND_R - 2 ? "CHISELED_STONE_BRICKS" : "STONE_BRICKS";
                    else {
                        int h = hash(x, y, z) % 10;
                        if (y < FLOOR - 18) m = h < 5 ? "DEEPSLATE" : h < 8 ? "COBBLED_DEEPSLATE" : "TUFF";
                        else m = h < 4 ? "STONE" : h < 6 ? "ANDESITE" : h < 8 ? "COBBLESTONE" : "TUFF";
                    }
                    put(x, y, z, m);
                }
                // 錐尖掛一點鐘乳石
                if (depth >= 28 && hash(x, 0, z) % 3 == 0) put(x, FLOOR - 1 - depth - 1, z, "POINTED_DRIPSTONE", "[vertical_direction=down]");
            }
        }
    }

    private void surface() {
        int R = (int) Math.ceil(ISLAND_R);
        for (int x = -R; x <= R; x++) {
            for (int z = -R; z <= R; z++) {
                double r = r(x, z);
                if (r > ISLAND_R) continue;
                put(x, FLOOR, z, topMat(x, z, r));
            }
        }
    }

    private String topMat(int x, int z, double r) {
        if (r > ISLAND_R - 2) return "QUARTZ_BRICKS";
        if (r <= 7.5) return r >= 6.5 ? "CHISELED_QUARTZ_BLOCK" : "SMOOTH_QUARTZ";
        if ((r >= 7.5 && r < 8.7) || (r >= 16.5 && r < 17.6) || (r >= 35 && r < 36)) return "CUT_SANDSTONE";
        if (Math.abs(x) <= 2 || Math.abs(z) <= 2) return "SMOOTH_QUARTZ";
        if (Math.abs(x) <= 3 || Math.abs(z) <= 3) return "POLISHED_DIORITE";
        return (((x >> 1) + (z >> 1)) & 1) == 0 ? "POLISHED_ANDESITE" : "STONE_BRICKS";
    }

    // ------------------------------------------------------------------ 中央噴泉

    private void fountain() {
        for (int x = -7; x <= 7; x++) {
            for (int z = -7; z <= 7; z++) {
                double r = r(x, z);
                if (r < 4.5) {
                    put(x, FLOOR, z, "WATER");
                } else if (r <= 6.4) {
                    put(x, FLOOR, z, "QUARTZ_BLOCK");
                    // 四個方向留 3 格寬的缺口，池緣只有一格高，掉進水池的人跳一下就能爬出來
                    boolean gap = (Math.abs(x) <= 1 && Math.abs(z) >= 4) || (Math.abs(z) <= 1 && Math.abs(x) >= 4);
                    if (!gap) put(x, FLOOR + 1, z, "QUARTZ_BLOCK");
                }
            }
        }
        for (int y = FLOOR; y <= FLOOR + 4; y++) {
            for (int x = -1; x <= 0; x++) for (int z = -1; z <= 0; z++) put(x, y, z, "QUARTZ_PILLAR");
        }
        for (int x = -1; x <= 0; x++) for (int z = -1; z <= 0; z++) put(x, FLOOR + 5, z, "CHISELED_QUARTZ_BLOCK");
        put(-1, FLOOR + 6, -1, "SEA_LANTERN");
        put(0, FLOOR + 6, -1, "SEA_LANTERN");
        put(-1, FLOOR + 6, 0, "SEA_LANTERN");
        put(0, FLOOR + 6, 0, "SEA_LANTERN");
        // 水池邊緣四個方向的燈
        int[][] d = {{2, 6}, {-2, 6}, {2, -6}, {-2, -6}, {6, 2}, {6, -2}, {-6, 2}, {-6, -2}};
        for (int[] q : d) put(q[0], FLOOR + 2, q[1], "LANTERN", "[hanging=false]");
        // 噴泉外圈魔法陣標記：紫水晶環
        for (int i = 0; i < 16; i++) {
            double a = 2 * Math.PI * i / 16;
            put((int) Math.round(Math.cos(a) * 8.1), FLOOR, (int) Math.round(Math.sin(a) * 8.1), "AMETHYST_BLOCK");
        }
    }

    // ------------------------------------------------------------------ 外圈

    private void colonnade() {
        int n = 24;
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * (i + 0.5) / n;
            if (gateAngle(a)) continue;
            int x = (int) Math.round(Math.cos(a) * 38), z = (int) Math.round(Math.sin(a) * 38);
            put(x, FLOOR + 1, z, "QUARTZ_BLOCK");
            for (int y = FLOOR + 2; y <= FLOOR + 7; y++) put(x, y, z, "QUARTZ_PILLAR");
            put(x, FLOOR + 8, z, "CHISELED_QUARTZ_BLOCK");
        }
        // 柱頂橫樑：整圈都鋪，只有四個入口空開
        for (int x = -41; x <= 41; x++) {
            for (int z = -41; z <= 41; z++) {
                double r = r(x, z);
                if (r < 36.7 || r > 39.3) continue;
                if (gateAngle(Math.atan2(z, x))) continue;
                put(x, FLOOR + 9, z, "QUARTZ_SLAB", "[type=bottom]");
            }
        }
        // 橫樑底下的吊燈
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            if (gateAngle(a)) continue;
            put((int) Math.round(Math.cos(a) * 38), FLOOR + 8, (int) Math.round(Math.sin(a) * 38), "LANTERN", "[hanging=true]");
        }
    }

    /** 四個軸向（北東南西）留空當入口。 */
    private static boolean gateAngle(double a) {
        double deg = Math.toDegrees(a);
        deg = ((deg % 90) + 90) % 90;
        return deg < 9 || deg > 81;
    }

    private void wall() {
        int R = (int) Math.ceil(ISLAND_R);
        for (int x = -R; x <= R; x++) {
            for (int z = -R; z <= R; z++) {
                double r = r(x, z);
                if (r >= ISLAND_R - 1.6 && r <= ISLAND_R) {
                    put(x, FLOOR + 1, z, "QUARTZ_BLOCK");
                    put(x, FLOOR + 2, z, "QUARTZ_BLOCK");
                }
            }
        }
        for (int i = 0; i < 32; i++) {
            double a = 2 * Math.PI * i / 32;
            int x = (int) Math.round(Math.cos(a) * (ISLAND_R - 0.9)), z = (int) Math.round(Math.sin(a) * (ISLAND_R - 0.9));
            put(x, FLOOR + 3, z, "LANTERN", "[hanging=false]");
        }
    }

    private void beds() {
        String[] flowers = {"ALLIUM", "AZURE_BLUET", "CORNFLOWER", "LILY_OF_THE_VALLEY", "OXEYE_DAISY", "WHITE_TULIP", "PINK_TULIP", "ALLIUM"};
        int[][] c = {{11, 11}, {-11, 11}, {11, -11}, {-11, -11}};
        for (int[] q : c) {
            int k = 0;
            for (int dx = -1; dx <= 1; dx++) {
                for (int dz = -1; dz <= 1; dz++) {
                    put(q[0] + dx, FLOOR, q[1] + dz, "MOSS_BLOCK");
                    if (dx == 0 && dz == 0) put(q[0], FLOOR + 1, q[1], "FLOWERING_AZALEA");
                    else put(q[0] + dx, FLOOR + 1, q[1] + dz, flowers[k++ % flowers.length]);
                }
            }
            for (int dx = -2; dx <= 2; dx++) {
                for (int dz = -2; dz <= 2; dz++) {
                    if (Math.abs(dx) == 2 || Math.abs(dz) == 2) put(q[0] + dx, FLOOR, q[1] + dz, "QUARTZ_BLOCK");
                }
            }
        }
    }

    private void lampPosts() {
        for (int i = 0; i < 8; i++) {
            double a = Math.toRadians(22.5 + 45 * i);
            int x = (int) Math.round(Math.cos(a) * 19.5), z = (int) Math.round(Math.sin(a) * 19.5);
            for (int y = FLOOR + 1; y <= FLOOR + 4; y++) put(x, y, z, "QUARTZ_PILLAR");
            put(x, FLOOR + 5, z, "CHISELED_QUARTZ_BLOCK");
            put(x, FLOOR + 6, z, "LANTERN", "[hanging=false]");
        }
    }

    /** 南側入口：落腳的金色圓盤與拱門。 */
    private void arrival() {
        for (int x = -4; x <= 4; x++) {
            for (int z = 29; z <= 37; z++) {
                double r = Math.hypot(x, z - 33);
                if (r <= 4.2) put(x, FLOOR, z, r >= 3.0 ? "CUT_SANDSTONE" : "SMOOTH_QUARTZ");
            }
        }
        put(0, FLOOR, 33, "GOLD_BLOCK");
        for (int dx : new int[]{-4, 4}) {
            for (int y = FLOOR + 1; y <= FLOOR + 6; y++) put(dx, y, 34, "QUARTZ_PILLAR");
            put(dx, FLOOR + 7, 34, "CHISELED_QUARTZ_BLOCK");
            put(dx, FLOOR + 8, 34, "LANTERN", "[hanging=false]");
        }
        for (int x = -4; x <= 4; x++) put(x, FLOOR + 7, 34, x == -4 || x == 4 ? "CHISELED_QUARTZ_BLOCK" : "QUARTZ_SLAB", x == -4 || x == 4 ? "" : "[type=bottom]");
    }

    /** 劇情副本傳送門：南門內、柱廊與城牆之間，門面朝北（見 StoryService.PORTAL_*）。 */
    private void storyPortal() {
        int z = StoryService.PORTAL_Z;
        for (int x = -2; x <= 2; x++) {
            for (int y = FLOOR; y <= FLOOR + 4; y++) {
                boolean frame = x == -2 || x == 2 || y == FLOOR || y == FLOOR + 4;
                put(x, y, z, frame ? "OBSIDIAN" : "NETHER_PORTAL", frame ? "" : "[axis=x]");
            }
        }
        for (int x : new int[]{-3, 3}) {
            put(x, FLOOR + 1, z, "CRYING_OBSIDIAN");
            put(x, FLOOR + 2, z, "AMETHYST_CLUSTER", "[facing=up]");
        }
        for (int x = -2; x <= 2; x++) for (int dz = 1; dz <= 3; dz++) put(x, FLOOR, z - dz, dz == 1 ? "AMETHYST_BLOCK" : "SMOOTH_QUARTZ");
    }

    /** 世界之樹傳送台：5×5，四角木柱撐一片杜鵑葉頂，中間 3×3 站上去一秒就傳送。 */
    private void treePad() {
        int cx = TREE_PAD_X, cz = TREE_PAD_Z;
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean inner = Math.abs(dx) <= 1 && Math.abs(dz) <= 1;
                put(cx + dx, FLOOR, cz + dz, inner ? (dx == 0 && dz == 0 ? "MOSSY_COBBLESTONE" : "ROOTED_DIRT") : "MOSS_BLOCK");
            }
        }
        for (int dx : new int[]{-2, 2}) {
            for (int dz : new int[]{-2, 2}) {
                for (int y = FLOOR + 1; y <= FLOOR + 3; y++) put(cx + dx, y, cz + dz, "OAK_WOOD", "[axis=y]");
            }
        }
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                if (Math.abs(dx) == 3 && Math.abs(dz) == 3) continue;
                boolean bloom = ((dx * 7 + dz * 3) & 3) == 0;
                put(cx + dx, FLOOR + 4, cz + dz, bloom ? "FLOWERING_AZALEA_LEAVES" : "AZALEA_LEAVES", "[persistent=true]");
                if (Math.abs(dx) <= 1 && Math.abs(dz) <= 1) put(cx + dx, FLOOR + 5, cz + dz, "AZALEA_LEAVES", "[persistent=true]");
            }
        }
        put(cx, FLOOR + 3, cz, "SPORE_BLOSSOM");
        // 往廣場的小徑
        for (int i = 3; i <= 6; i++) put(cx - i, FLOOR, cz - i, "ROOTED_DIRT");
    }

    private void cityAltar() {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) put(ALTAR_X + dx, FLOOR, ALTAR_Z + dz, "AMETHYST_BLOCK");
        put(ALTAR_X, ALTAR_Y, ALTAR_Z, "LODESTONE");
        for (int[] c : new int[][]{{-2, -2}, {2, -2}, {-2, 2}, {2, 2}}) {
            for (int y = FLOOR + 1; y <= FLOOR + 3; y++) put(ALTAR_X + c[0], y, ALTAR_Z + c[1], "QUARTZ_PILLAR");
            put(ALTAR_X + c[0], FLOOR + 4, ALTAR_Z + c[1], "LANTERN", "[hanging=false]");
        }
    }

    // ------------------------------------------------------------------ 神殿

    private static String face(int dx, int dz) {
        if (dz < 0) return "north";
        if (dz > 0) return "south";
        return dx > 0 ? "east" : "west";
    }

    /** 以(fx,fz)＝從神殿朝向圓心的方向蓋一座開放式神殿。前緣離圓心 20 格。 */
    private void pavilion(int fx, int fz, String kind) {
        // 前緣中心點
        int Fx = -fx * 20, Fz = -fz * 20;
        int bx = -fx, bz = -fz;                 // 往內（遠離圓心）的方向
        int rx = -fz, rz = fx;                  // 左右方向
        String up = face(bx, bz);               // 往上走進神殿的方向
        int y0 = FLOOR + 1;
        // 地板與台階
        for (int u = -7; u <= 7; u++) {
            for (int v = 0; v <= 10; v++) {
                put(Fx + rx * u + bx * v, y0, Fz + rz * u + bz * v, ((u + v) & 1) == 0 ? "SMOOTH_QUARTZ" : "POLISHED_DIORITE");
            }
            put(Fx + rx * u - bx, y0, Fz + rz * u - bz, "QUARTZ_STAIRS", "[facing=" + up + "]");
        }
        // 柱子：前排 6 根（中央留 3 格入口）、兩側與後排
        int[][] cols = {{-6, 0}, {-4, 0}, {-2, 0}, {2, 0}, {4, 0}, {6, 0}, {-6, 5}, {6, 5}, {-6, 10}, {6, 10}};
        for (int[] c : cols) column(Fx + rx * c[0] + bx * c[1], Fz + rz * c[0] + bz * c[1], y0 + 1, y0 + 7);
        // 後牆
        for (int u = -6; u <= 6; u++) {
            for (int y = y0 + 1; y <= y0 + 7; y++) {
                put(Fx + rx * u + bx * 10, y, Fz + rz * u + bz * 10, (y == y0 + 4 && Math.abs(u) <= 1) ? "GOLD_BLOCK" : "QUARTZ_BRICKS");
            }
        }
        // 屋頂與簷口
        for (int u = -7; u <= 7; u++) {
            for (int v = -1; v <= 11; v++) {
                put(Fx + rx * u + bx * v, y0 + 8, Fz + rz * u + bz * v, "QUARTZ_BLOCK");
            }
        }
        for (int u = -7; u <= 7; u++) {
            put(Fx + rx * u - bx, y0 + 9, Fz + rz * u - bz, "QUARTZ_SLAB", "[type=bottom]");
            put(Fx + rx * u + bx * 11, y0 + 9, Fz + rz * u + bz * 11, "QUARTZ_SLAB", "[type=bottom]");
        }
        for (int v = -1; v <= 11; v++) {
            put(Fx + rx * 7 + bx * v, y0 + 9, Fz + rz * 7 + bz * v, "QUARTZ_SLAB", "[type=bottom]");
            put(Fx + rx * -7 + bx * v, y0 + 9, Fz + rz * -7 + bz * v, "QUARTZ_SLAB", "[type=bottom]");
        }
        // 前方三角楣
        for (int k = 0; k <= 5; k++) {
            for (int u = -(7 - k); u <= 7 - k; u++) {
                boolean gold = k <= 1 && Math.abs(u) <= 1;
                put(Fx + rx * u - bx, y0 + 9 + k, Fz + rz * u - bz, gold ? "GOLD_BLOCK" : "QUARTZ_BLOCK");
            }
        }
        // 室內燈
        for (int u : new int[]{-4, 4}) {
            for (int v : new int[]{3, 7}) put(Fx + rx * u + bx * v, y0 + 7, Fz + rz * u + bz * v, "LANTERN", "[hanging=true]");
        }
        // 室內照明：天花板嵌一整排海燈，NPC 腳邊再嵌地燈；前方兩側加路燈
        for (int u : new int[]{-4, 0, 4}) {
            for (int v : new int[]{2, 5, 8}) put(Fx + rx * u + bx * v, y0 + 8, Fz + rz * u + bz * v, "SEA_LANTERN");
        }
        for (int u : new int[]{-2, 2}) put(Fx + rx * u + bx * 5, y0, Fz + rz * u + bz * 5, "SEA_LANTERN");
        for (int u : new int[]{-8, 8}) {
            for (int k = 1; k <= 4; k++) put(Fx + rx * u - bx * 2, y0 - 1 + k, Fz + rz * u - bz * 2, "QUARTZ_PILLAR");
            put(Fx + rx * u - bx * 2, y0 + 4, Fz + rz * u - bz * 2, "SEA_LANTERN");
        }
        interior(kind, Fx, Fz, rx, rz, bx, bz, y0);
    }

    private void column(int x, int z, int y1, int y2) {
        put(x, y1, z, "QUARTZ_BLOCK");
        for (int y = y1 + 1; y < y2; y++) put(x, y, z, "QUARTZ_PILLAR");
        put(x, y2, z, "CHISELED_QUARTZ_BLOCK");
    }

    private void interior(String kind, int Fx, int Fz, int rx, int rz, int bx, int bz, int y0) {
        int y = y0 + 1;
        float yaw = (float) Math.toDegrees(Math.atan2(bx, -bz));     // 面向圓心（與往內方向相反）
        switch (kind) {
            case "gems" -> {
                for (int u = -3; u <= 3; u++) put(Fx + rx * u + bx * 3, y, Fz + rz * u + bz * 3, "QUARTZ_SLAB", "[type=bottom]");
                for (int u : new int[]{-3, 3}) put(Fx + rx * u + bx * 3, y, Fz + rz * u + bz * 3, "BARREL");
                put(Fx + rx * -1 + bx * 3, y + 1, Fz + rz * -1 + bz * 3, "AMETHYST_CLUSTER", "[facing=up]");
                put(Fx + rx * 1 + bx * 3, y + 1, Fz + rz * 1 + bz * 3, "AMETHYST_CLUSTER", "[facing=up]");
                for (int u = -5; u <= 5; u += 2) put(Fx + rx * u + bx * 9, y, Fz + rz * u + bz * 9, "AMETHYST_BLOCK");
                npcs.add(new Npc("gem_merchant", "寶石商人", "LIBRARIAN", Fx + rx * 0 + bx * 5 + 0.5, y, Fz + rz * 0 + bz * 5 + 0.5, yaw));
                // 一個商人一類（2026-12-13）：防具、工藝石在寶石商人兩側，金錠商人在後方
                npcs.add(new Npc("armor_merchant", "防具商人", "ARMORER", Fx + rx * -4 + bx * 6 + 0.5, y, Fz + rz * -4 + bz * 6 + 0.5, yaw));
                npcs.add(new Npc("stone_merchant", "工藝石商人", "CLERIC", Fx + rx * 4 + bx * 6 + 0.5, y, Fz + rz * 4 + bz * 6 + 0.5, yaw));
                npcs.add(new Npc("gold_merchant", "金錠商人", "MASON", Fx + rx * 0 + bx * 8 + 0.5, y, Fz + rz * 0 + bz * 8 + 0.5, yaw));
            }
            case "refine" -> {
                for (int u = -3; u <= 3; u++) put(Fx + rx * u + bx * 3, y, Fz + rz * u + bz * 3, "QUARTZ_SLAB", "[type=bottom]");
                put(Fx + rx * -3 + bx * 3, y, Fz + rz * -3 + bz * 3, "BLAST_FURNACE");
                put(Fx + rx * 3 + bx * 3, y, Fz + rz * 3 + bz * 3, "BLAST_FURNACE");
                put(Fx + rx * -1 + bx * 3, y + 1, Fz + rz * -1 + bz * 3, "GRINDSTONE", "[face=floor,facing=" + face(-bx, -bz) + "]");
                put(Fx + rx * 1 + bx * 3, y + 1, Fz + rz * 1 + bz * 3, "SMITHING_TABLE");
                put(Fx + rx * -5 + bx * 8, y, Fz + rz * -5 + bz * 8, "ANVIL", "[facing=" + face(rx, rz) + "]");
                put(Fx + rx * 5 + bx * 8, y, Fz + rz * 5 + bz * 8, "ANVIL", "[facing=" + face(rx, rz) + "]");
                npcs.add(new Npc("refiner", "提煉師", "TOOLSMITH", Fx + bx * 5 + 0.5, y, Fz + bz * 5 + 0.5, yaw));
            }
            default -> {
                // 星象神殿：附魔台與書架，中央一座發光的星盤
                for (int u : new int[]{-5, -4, 4, 5}) {
                    put(Fx + rx * u + bx * 9, y, Fz + rz * u + bz * 9, "BOOKSHELF");
                    put(Fx + rx * u + bx * 9, y + 1, Fz + rz * u + bz * 9, "BOOKSHELF");
                }
                put(Fx + bx * 6, y, Fz + bz * 6, "ENCHANTING_TABLE");
                put(Fx + bx * 4, y, Fz + bz * 4, "SMOOTH_QUARTZ");
                put(Fx + bx * 4, y + 1, Fz + bz * 4, "AMETHYST_CLUSTER", "[facing=up]");
                for (int dx : new int[]{-2, 2}) put(Fx + rx * dx + bx * 6, y, Fz + rz * dx + bz * 6, "CANDLE", "[candles=4,lit=true]");
                npcs.add(new Npc("traveler", "傳送使者", "CARTOGRAPHER", Fx + rx * 2 + bx * 4 + 0.5, y, Fz + rz * 2 + bz * 4 + 0.5, yaw));
            }
        }
    }

    // ------------------------------------------------------------------ 預覽（離線檢查用）

    public static void main(String[] a) throws Exception {
        CityPlan p = build();
        try (var w = new java.io.PrintWriter(a.length > 0 ? a[0] : "/tmp/ct/city.csv")) {
            Map<Long, int[]> top = new LinkedHashMap<>();
            p.emit((x, y, z, m, d) -> {
                long k = ((long) (x + 100) << 20) | (z + 100);
                int[] cur = top.get(k);
                if (cur == null || y > cur[0]) top.put(k, new int[]{y, m.hashCode()});
            });
            p.emit((x, y, z, m, d) -> {
                long k = ((long) (x + 100) << 20) | (z + 100);
                int[] cur = top.get(k);
                if (cur[0] == y) w.println(x + "," + z + "," + y + "," + m);
            });
            w.println("#npcs " + p.npcs());
        }
        System.out.println("blocks=" + p.size() + " npcs=" + p.npcs());
    }
}
