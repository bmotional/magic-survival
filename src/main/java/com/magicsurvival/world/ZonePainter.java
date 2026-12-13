package com.magicsurvival.world;

import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.block.Biome;
import org.bukkit.generator.BlockPopulator;
import org.bukkit.generator.LimitedRegion;
import org.bukkit.generator.WorldInfo;

import java.util.EnumSet;
import java.util.Random;
import java.util.Set;

/**
 * 生成新區塊時把元素生態域「塗上去」：借原版生態的天空、霧、草色，換地表方塊、植物與裝飾。
 * 不用資料包；只動中心區塊，結果只依世界種子決定。
 */
public final class ZonePainter extends BlockPopulator {
    private final Zones zones;

    public ZonePainter(Zones zones) { this.zones = zones; }

    /** 可以被換掉的地表。 */
    private static final Set<Material> GROUND = EnumSet.of(
            Material.GRASS_BLOCK, Material.DIRT, Material.COARSE_DIRT, Material.PODZOL, Material.ROOTED_DIRT, Material.MYCELIUM,
            Material.SAND, Material.RED_SAND, Material.GRAVEL, Material.CLAY, Material.MUD, Material.MOSS_BLOCK, Material.DIRT_PATH,
            Material.STONE, Material.ANDESITE, Material.DIORITE, Material.GRANITE, Material.TUFF, Material.CALCITE,
            Material.SANDSTONE, Material.RED_SANDSTONE, Material.SNOW_BLOCK, Material.POWDER_SNOW, Material.PACKED_ICE,
            Material.TERRACOTTA, Material.ORANGE_TERRACOTTA, Material.YELLOW_TERRACOTTA, Material.BROWN_TERRACOTTA,
            Material.RED_TERRACOTTA, Material.WHITE_TERRACOTTA, Material.LIGHT_GRAY_TERRACOTTA, Material.PALE_MOSS_BLOCK);

    static Biome host(String el) {
        return switch (el) {
            case "fire" -> Biome.CRIMSON_FOREST;
            case "ice" -> Biome.ICE_SPIKES;
            case "lightning" -> Biome.STONY_PEAKS;
            case "earth" -> Biome.BADLANDS;
            case "poison" -> Biome.MANGROVE_SWAMP;
            default -> Biome.SOUL_SAND_VALLEY;
        };
    }

    /** 地表方塊（權重抽）。top＝最上面一層。 */
    static Material ground(String el, boolean top, Random r) {
        double x = r.nextDouble();
        return switch (el) {
            case "fire" -> x < 0.45 ? Material.BLACKSTONE : x < 0.75 ? Material.BASALT : x < 0.88 ? Material.SMOOTH_BASALT : (top ? Material.MAGMA_BLOCK : Material.BLACKSTONE);
            case "ice" -> top ? (x < 0.6 ? Material.SNOW_BLOCK : x < 0.9 ? Material.PACKED_ICE : Material.BLUE_ICE) : (x < 0.5 ? Material.PACKED_ICE : Material.SNOW_BLOCK);
            case "lightning" -> x < 0.3 ? Material.CALCITE : x < 0.55 ? Material.STONE : x < 0.72 ? Material.TUFF : x < 0.84 ? Material.ANDESITE
                    : x < 0.92 ? (top ? Material.OXIDIZED_COPPER : Material.STONE) : (top ? Material.WEATHERED_COPPER : Material.GRAVEL);
            case "earth" -> x < 0.3 ? Material.COARSE_DIRT : x < 0.5 ? Material.PACKED_MUD : x < 0.7 ? Material.TERRACOTTA
                    : x < 0.85 ? Material.GRAVEL : Material.ROOTED_DIRT;
            case "poison" -> x < 0.35 ? Material.MUD : x < 0.6 ? Material.MOSS_BLOCK : x < 0.75 ? Material.ROOTED_DIRT
                    : x < 0.9 ? Material.PODZOL : (top ? Material.MYCELIUM : Material.MUD);
            default -> x < 0.45 ? Material.SOUL_SOIL : x < 0.75 ? Material.SOUL_SAND : x < 0.9 ? Material.GRAVEL : Material.BONE_BLOCK;
        };
    }

    /** 地面上的小植物（可能回傳 AIR）。 */
    static Material plant(String el, Random r) {
        double x = r.nextDouble();
        return switch (el) {
            case "fire" -> x < 0.04 ? Material.CRIMSON_ROOTS : x < 0.06 ? Material.CRIMSON_FUNGUS : Material.AIR;
            case "ice" -> x < 0.7 ? Material.SNOW : Material.AIR;
            case "lightning" -> x < 0.03 ? Material.SHORT_GRASS : Material.AIR;
            case "earth" -> x < 0.05 ? Material.DEAD_BUSH : x < 0.07 ? Material.SHORT_DRY_GRASS : Material.AIR;
            case "poison" -> x < 0.07 ? Material.BROWN_MUSHROOM : x < 0.1 ? Material.RED_MUSHROOM : x < 0.2 ? Material.MOSS_CARPET : Material.AIR;
            default -> x < 0.05 ? Material.DEAD_BUSH : Material.AIR;
        };
    }

    @Override
    public void populate(WorldInfo info, Random random, int chunkX, int chunkZ, LimitedRegion reg) {
        int bx = chunkX << 4, bz = chunkZ << 4;
        // 先粗略判斷：四角與中心都不在任何域的形狀裡就跳過（溫度帶之後逐欄判斷）
        boolean any = false;
        int[][] probe = {{0, 0}, {15, 0}, {0, 15}, {15, 15}, {8, 8}};
        for (int[] pr : probe) if (zones.nearAny(bx + pr[0], bz + pr[1])) { any = true; break; }
        if (!any) return;
        Random r = new Random(Zones.mix(info.getSeed() ^ (chunkX * 341873128712L + chunkZ * 132897987541L)));
        int minY = info.getMinHeight(), maxY = info.getMaxHeight();
        String chunkEl = null;
        int[] groundY = new int[256];
        for (int lx = 0; lx < 16; lx++) {
            for (int lz = 0; lz < 16; lz++) {
                int x = bx + lx, z = bz + lz;
                groundY[lx * 16 + lz] = Integer.MIN_VALUE;
                Zones.Hit h = zones.at(x, z);
                if (h == null || h.inset() <= 0) continue;
                if (r.nextDouble() > h.blend()) continue;          // 邊緣漸變
                String el = h.element();
                if (chunkEl == null && h.blend() >= 1) chunkEl = el;
                int g = paintColumn(reg, r, el, x, z, minY, maxY);
                groundY[lx * 16 + lz] = g;
                if (g != Integer.MIN_VALUE && (lx & 3) == 0 && (lz & 3) == 0) {
                    Biome b = host(el);
                    for (int y = Math.max(minY, g - 16); y < maxY; y += 4) {
                        try { reg.setBiome(x, y, z, b); } catch (Throwable ignored) { }
                    }
                }
            }
        }
        if (chunkEl != null) decorate(reg, r, chunkEl, bx, bz, groundY);
    }

    private static boolean foliage(Material m) {
        return Tag.LEAVES.isTagged(m) || Tag.LOGS.isTagged(m) || m == Material.VINE || m == Material.BEE_NEST || m == Material.MANGROVE_ROOTS
                || m == Material.MUDDY_MANGROVE_ROOTS || m == Material.MOSS_CARPET || m == Material.PALE_HANGING_MOSS;
    }

    /** 換一個欄位的地表；回傳地面的 y（沒有可用地面回傳 MIN_VALUE）。 */
    private int paintColumn(LimitedRegion reg, Random r, String el, int x, int z, int minY, int maxY) {
        int y;
        try { y = reg.getHighestBlockYAt(x, z, HeightMap.WORLD_SURFACE); } catch (Throwable ex) { y = maxY - 1; }
        if (y >= maxY) y = maxY - 1;
        if (y < minY + 2) y = maxY - 1;
        // 往下找到地面：途中處理樹與植物
        while (y > minY + 2) {
            Material m = reg.getType(x, y, z);
            if (m.isAir()) { y--; continue; }
            if (foliage(m)) {
                if (Tag.LOGS.isTagged(m)) {
                    Material log = switch (el) {
                        case "fire" -> Material.STRIPPED_DARK_OAK_LOG;
                        case "summon" -> Material.STRIPPED_PALE_OAK_LOG;
                        case "ice" -> Material.STRIPPED_SPRUCE_LOG;
                        default -> null;
                    };
                    if (log != null) reg.setType(x, y, z, log);
                } else if (Tag.LEAVES.isTagged(m)) {
                    if (el.equals("fire") || el.equals("summon")) reg.setType(x, y, z, Material.AIR);
                    else if (el.equals("ice") && reg.getType(x, y + 1, z).isAir() && r.nextDouble() < 0.6) reg.setType(x, y + 1, z, Material.SNOW);
                }
                y--;
                continue;
            }
            if (m == Material.WATER) {
                if (el.equals("ice")) reg.setType(x, y, z, Material.ICE);
                return Integer.MIN_VALUE;
            }
            if (m == Material.LAVA) return Integer.MIN_VALUE;
            if (!m.isSolid()) {        // 草、花等
                reg.setType(x, y, z, Material.AIR);
                y--;
                continue;
            }
            break;
        }
        if (y <= minY + 2) return Integer.MIN_VALUE;
        Material top = reg.getType(x, y, z);
        if (!GROUND.contains(top)) return y;      // 不認得的方塊（建築等）不動
        boolean stone = top == Material.STONE || top == Material.ANDESITE || top == Material.DIORITE || top == Material.GRANITE || top == Material.TUFF;
        int layers = stone ? 1 : 3;
        for (int i = 0; i < layers; i++) {
            Material m = reg.getType(x, y - i, z);
            if (!GROUND.contains(m)) break;
            reg.setType(x, y - i, z, ground(el, i == 0, r));
        }
        if (reg.getType(x, y + 1, z).isAir()) {
            Material p = plant(el, r);
            if (p != Material.AIR) reg.setType(x, y + 1, z, p);
        }
        return y;
    }

    // ------------------------------------------------------------ 裝飾（只在區塊內 2–13 格，避免跨區塊）

    private void decorate(LimitedRegion reg, Random r, String el, int bx, int bz, int[] groundY) {
        int tries = switch (el) { case "earth", "summon" -> 2; default -> 1; };
        for (int t = 0; t < tries; t++) {
            if (r.nextDouble() > 0.45) continue;
            int lx = 2 + r.nextInt(12), lz = 2 + r.nextInt(12);
            int g = groundY[lx * 16 + lz];
            if (g == Integer.MIN_VALUE) continue;
            int x = bx + lx, z = bz + lz, y = g + 1;
            if (!reg.getType(x, g, z).isSolid()) continue;
            switch (el) {
                case "fire" -> { if (r.nextBoolean()) lavaPool(reg, r, x, g, z); else spire(reg, r, x, y, z, Material.BASALT, Material.BLACKSTONE, 4 + r.nextInt(5)); }
                case "ice" -> spike(reg, r, x, y, z);
                case "lightning" -> rodPillar(reg, r, x, y, z);
                case "earth" -> { if (r.nextBoolean()) boulder(reg, r, x, y, z); else spire(reg, r, x, y, z, Material.TERRACOTTA, Material.PACKED_MUD, 3 + r.nextInt(3)); }
                case "poison" -> toadstool(reg, r, x, y, z);
                default -> { if (r.nextBoolean()) bonePillar(reg, r, x, y, z); else grave(reg, r, x, y, z); }
            }
        }
    }

    private static void put(LimitedRegion reg, int x, int y, int z, Material m) {
        if (reg.isInRegion(x, y, z)) reg.setType(x, y, z, m);
    }

    private void lavaPool(LimitedRegion reg, Random r, int x, int g, int z) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
            put(reg, x + dx, g, z + dz, Material.LAVA);
            put(reg, x + dx, g - 1, z + dz, Material.BLACKSTONE);
        }
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (Math.abs(dx) == 2 || Math.abs(dz) == 2) put(reg, x + dx, g, z + dz, r.nextBoolean() ? Material.MAGMA_BLOCK : Material.BLACKSTONE);
        }
    }

    private void spire(LimitedRegion reg, Random r, int x, int y, int z, Material a, Material b, int h) {
        for (int i = 0; i < h; i++) put(reg, x, y + i, z, r.nextDouble() < 0.7 ? a : b);
        for (int i = 0; i < h / 2; i++) {
            put(reg, x + 1, y + i, z, a);
            put(reg, x, y + i, z + 1, b);
        }
    }

    private void spike(LimitedRegion reg, Random r, int x, int y, int z) {
        int h = 5 + r.nextInt(7);
        for (int i = 0; i < h; i++) {
            put(reg, x, y + i, z, Material.PACKED_ICE);
            if (i < h / 2) { put(reg, x + 1, y + i, z, Material.PACKED_ICE); put(reg, x - 1, y + i, z, Material.PACKED_ICE); put(reg, x, y + i, z + 1, Material.PACKED_ICE); put(reg, x, y + i, z - 1, Material.PACKED_ICE); }
        }
        put(reg, x, y + h, z, Material.BLUE_ICE);
    }

    private void rodPillar(LimitedRegion reg, Random r, int x, int y, int z) {
        int h = 4 + r.nextInt(4);
        for (int i = 0; i < h; i++) put(reg, x, y + i, z, i == h - 1 ? Material.CHISELED_TUFF : Material.TUFF_BRICKS);
        put(reg, x, y + h, z, Material.LIGHTNING_ROD);
    }

    private void boulder(LimitedRegion reg, Random r, int x, int y, int z) {
        for (int dx = -1; dx <= 1; dx++) for (int dy = 0; dy <= 1; dy++) for (int dz = -1; dz <= 1; dz++) {
            if (dy == 1 && (Math.abs(dx) + Math.abs(dz) > 1)) continue;
            put(reg, x + dx, y + dy, z + dz, r.nextDouble() < 0.6 ? Material.COBBLESTONE : Material.MOSSY_COBBLESTONE);
        }
    }

    private void toadstool(LimitedRegion reg, Random r, int x, int y, int z) {
        int h = 4 + r.nextInt(3);
        for (int i = 0; i < h; i++) put(reg, x, y + i, z, Material.MUSHROOM_STEM);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (Math.abs(dx) == 2 && Math.abs(dz) == 2) continue;
            put(reg, x + dx, y + h, z + dz, r.nextDouble() < 0.8 ? Material.RED_MUSHROOM_BLOCK : Material.VERDANT_FROGLIGHT);
        }
    }

    private void bonePillar(LimitedRegion reg, Random r, int x, int y, int z) {
        int h = 3 + r.nextInt(3);
        for (int i = 0; i < h; i++) put(reg, x, y + i, z, Material.BONE_BLOCK);
        put(reg, x, y + h, z, Material.SOUL_LANTERN);
    }

    private void grave(LimitedRegion reg, Random r, int x, int y, int z) {
        put(reg, x, y, z, Material.COBBLESTONE_WALL);
        put(reg, x, y + 1, z, Material.STONE_BRICK_WALL);
        put(reg, x + 1, y - 1, z, Material.SOUL_SOIL);
        put(reg, x + 2, y - 1, z, Material.SOUL_SOIL);
        if (r.nextBoolean()) put(reg, x + 1, y, z, Material.SKELETON_SKULL);
    }
}
