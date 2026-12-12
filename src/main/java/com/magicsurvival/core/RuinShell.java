package com.magicsurvival.core;

import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;

/** 一般副本在地圖上的外殼：古堡、孤塔、地下墓窟、聖火祭壇。只是外觀與入口，副本本體在副本世界。 */
final class RuinShell {
    private RuinShell() {}

    private static void set(World w, int x, int y, int z, Material m) {
        w.getBlockAt(x, y, z).setType(m, false);
    }

    /** 清出空間並補地基。 */
    private static void clear(World w, int cx, int cy, int cz, int r, int h) {
        for (int dx = -r; dx <= r; dx++) {
            for (int dz = -r; dz <= r; dz++) {
                for (int dy = 0; dy <= h; dy++) set(w, cx + dx, cy + dy, cz + dz, Material.AIR);
                for (int dy = 1; dy <= 4; dy++) {
                    Block b = w.getBlockAt(cx + dx, cy - dy, cz + dz);
                    if (!b.getType().isSolid()) b.setType(Material.COBBLESTONE, false);
                }
            }
        }
    }

    static Material wall(String el, Material dflt) {
        return switch (el) {
            case "fire" -> Material.POLISHED_BLACKSTONE_BRICKS;
            case "ice" -> Material.PACKED_ICE;
            case "lightning" -> Material.WAXED_CUT_COPPER;
            case "earth" -> Material.CUT_SANDSTONE;
            case "poison" -> Material.MUD_BRICKS;
            default -> dflt;
        };
    }

    static Material light(String el) {
        return switch (el) {
            case "fire" -> Material.SHROOMLIGHT;
            case "ice" -> Material.SEA_LANTERN;
            case "lightning" -> Material.PEARLESCENT_FROGLIGHT;
            case "earth" -> Material.OCHRE_FROGLIGHT;
            case "poison" -> Material.VERDANT_FROGLIGHT;
            default -> Material.GLOWSTONE;
        };
    }

    static void build(RuinService svc, RuinService.Building b) {
        World w = b.base.getWorld();
        int x = b.base.getBlockX(), y = b.base.getBlockY(), z = b.base.getBlockZ();
        Material accent = wall(b.element, Material.CHISELED_STONE_BRICKS);
        Material lt = light(b.element);
        switch (b.type) {
            case "castle" -> {
                clear(w, x, y, z, 9, 14);
                for (int dx = -7; dx <= 7; dx++) {
                    for (int dz = -7; dz <= 7; dz++) {
                        set(w, x + dx, y - 1, z + dz, Material.POLISHED_ANDESITE);
                        boolean edge = Math.abs(dx) == 7 || Math.abs(dz) == 7;
                        if (!edge) continue;
                        boolean door = dz == 7 && Math.abs(dx) <= 1;
                        for (int h = 0; h < 8; h++) {
                            if (door && h < 4) continue;
                            set(w, x + dx, y + h, z + dz, h == 7 ? accent : (h % 3 == 0 ? Material.CRACKED_STONE_BRICKS : Material.STONE_BRICKS));
                        }
                        if ((dx + dz) % 2 == 0) set(w, x + dx, y + 8, z + dz, Material.STONE_BRICKS);
                    }
                }
                for (int sx : new int[]{-7, 7}) {
                    for (int sz : new int[]{-7, 7}) {
                        for (int ax = -1; ax <= 1; ax++) for (int az = -1; az <= 1; az++) for (int h = 0; h < 12; h++)
                            set(w, x + sx + ax, y + h, z + sz + az, h == 11 ? accent : Material.STONE_BRICKS);
                        set(w, x + sx, y + 12, z + sz, lt);
                    }
                }
                set(w, x - 2, y + 3, z + 6, lt);
                set(w, x + 2, y + 3, z + 6, lt);
            }
            case "tower" -> {
                clear(w, x, y, z, 5, 22);
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        if (Math.abs(dx) == 3 && Math.abs(dz) == 3) continue;       // 切掉四角，看起來比較圓
                        set(w, x + dx, y - 1, z + dz, Material.POLISHED_DEEPSLATE);
                        boolean edge = Math.abs(dx) == 3 || Math.abs(dz) == 3 || (Math.abs(dx) == 2 && Math.abs(dz) == 2);
                        if (!edge) continue;
                        boolean door = dz == 3 && dx == 0;
                        for (int h = 0; h < 18; h++) {
                            if (door && h < 3) continue;
                            boolean window = h % 5 == 3 && (dx == 0 || dz == 0);
                            set(w, x + dx, y + h, z + dz, window ? Material.IRON_BARS : (h == 17 ? accent : Material.DEEPSLATE_BRICKS));
                        }
                    }
                }
                for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) set(w, x + dx, y + 18, z + dz, Material.DEEPSLATE_TILES);
                set(w, x, y + 19, z, lt);
                set(w, x, y + 4, z - 2, lt);
            }
            case "crypt" -> {
                clear(w, x, y, z, 5, 8);
                for (int dx = -3; dx <= 3; dx++) {
                    for (int dz = -3; dz <= 3; dz++) {
                        set(w, x + dx, y - 1, z + dz, Material.MOSSY_COBBLESTONE);
                        boolean edge = Math.abs(dx) == 3 || Math.abs(dz) == 3;
                        if (edge) {
                            boolean door = dz == 3 && Math.abs(dx) <= 1;
                            for (int h = 0; h < 4; h++) {
                                if (door && h < 3) continue;
                                set(w, x + dx, y + h, z + dz, h == 3 ? accent : Material.MOSSY_STONE_BRICKS);
                            }
                        }
                        set(w, x + dx, y + 4, z + dz, Material.STONE_BRICK_SLAB);
                    }
                }
                // 往下的樓梯口（裝飾）
                for (int dz = -2; dz <= 0; dz++) set(w, x, y - 1, z + dz, Material.AIR);
                set(w, x, y - 2, z - 2, Material.BONE_BLOCK);
                set(w, x - 2, y + 2, z - 2, Material.SOUL_LANTERN);
                set(w, x + 2, y + 2, z - 2, Material.SOUL_LANTERN);
                set(w, x - 2, y + 1, z - 2, Material.MOSSY_STONE_BRICKS);
                set(w, x + 2, y + 1, z - 2, Material.MOSSY_STONE_BRICKS);
            }
            default -> {        // altar：露天石圈
                clear(w, x, y, z, 8, 6);
                for (int dx = -7; dx <= 7; dx++) {
                    for (int dz = -7; dz <= 7; dz++) {
                        double d = Math.hypot(dx, dz);
                        if (d <= 7.2) set(w, x + dx, y - 1, z + dz, d > 6 ? Material.STONE_BRICKS : (d < 2 ? accent : Material.SMOOTH_STONE));
                    }
                }
                for (int i = 0; i < 8; i++) {
                    double a = Math.PI * 2 * i / 8;
                    int px = (int) Math.round(Math.cos(a) * 6), pz = (int) Math.round(Math.sin(a) * 6);
                    for (int h = 0; h < 3; h++) set(w, x + px, y + h, z + pz, h == 2 ? lt : Material.STONE_BRICKS);
                }
                set(w, x, y, z, Material.CAMPFIRE);
            }
        }
        RuinService.lecternBlock(RuinService.lectern(b));
        RuinService.label(b);
    }
}
