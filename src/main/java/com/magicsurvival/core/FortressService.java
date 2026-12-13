package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.Directional;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockFromToEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.function.Consumer;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 要塞入口（測試版）：小木屋 + 安全區 + 面板（隊伍、出發）。
 * 流程：走進木屋，右鍵講台機關 → 面板 → 邀請附近玩家 → 全員在 20 格內按出發（二次確認）→ 入口立即失效。
 * 副本結束（成功或失敗）後，木屋變成一般建築：移除安全區與機關。
 */
public class FortressService implements Listener {
    private static final int RADIUS = 8;           // 安全區半徑（方塊，水平）
    private static final int MAX_PARTY = 6;
    private static final double START_RANGE = 20;
    private static final long LOCK_IDLE_MS = 120_000;

    private static final class Fort {
        String id;
        Location base;                // 講台下方的地板中心
        String boss = "troll";
        /** 階級（白／藍／紅／金）與元素（生成時抽定，海拉算毒區）。 */
        String tier = "白";
        String element = "";
        /** false＝已消耗（變成一般建築，紀錄保留給間距判斷）。 */
        boolean active = true;
        // 面板狀態（不存檔）
        UUID leader;
        long lockUntil;
        final Set<UUID> party = new LinkedHashSet<>();
        /** 已按「準備」的隊員（隊長不用按）。 */
        final Set<UUID> ready = new LinkedHashSet<>();
        long confirmUntil;
        boolean started;
        int difficulty;
    }

    private final MagicSurvivalPlugin plugin;
    private final Map<String, Fort> forts = new LinkedHashMap<>();
    /** 已經判斷過的區域格（不論有沒有放要塞），key＝世界:格x:格z。 */
    private final Set<String> regions = new java.util.HashSet<>();
    private final File file;

    public FortressService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "forts.yml");
        load();
    }

    // ------------------------------------------------------------ 存檔

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration c = YamlConfiguration.loadConfiguration(file);
        if (!c.isConfigurationSection("forts")) return;
        for (String id : c.getConfigurationSection("forts").getKeys(false)) {
            String k = "forts." + id + ".";
            World w = Bukkit.getWorld(c.getString(k + "world", ""));
            if (w == null) continue;
            Fort f = new Fort();
            f.id = id;
            f.base = new Location(w, c.getDouble(k + "x"), c.getDouble(k + "y"), c.getDouble(k + "z"));
            f.boss = c.getString(k + "boss", "troll");
            f.tier = c.getString(k + "tier", tierOf(f.boss));
            f.element = c.getString(k + "element", poolElement(f.boss));
            f.active = c.getBoolean(k + "active", true);
            forts.put(id, f);
        }
        regions.addAll(c.getStringList("regions"));
    }

    private void save() {
        YamlConfiguration c = new YamlConfiguration();
        for (Fort f : forts.values()) {
            String k = "forts." + f.id + ".";
            c.set(k + "world", f.base.getWorld().getName());
            c.set(k + "x", f.base.getX());
            c.set(k + "y", f.base.getY());
            c.set(k + "z", f.base.getZ());
            c.set(k + "boss", f.boss);
            c.set(k + "tier", f.tier);
            c.set(k + "element", f.element);
            c.set(k + "active", f.active);
        }
        c.set("regions", new ArrayList<>(regions));
        try {
            plugin.getDataFolder().mkdirs();
            c.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("forts.yml 存檔失敗：" + ex.getMessage());
        }
    }

    // ------------------------------------------------------------ 建造

    /** 在 at 位置（腳下）蓋一間 9×9 小木屋，門朝玩家面對方向的反側。回傳 id。 */
    public String place(Location at, String boss) {
        String b = DungeonService.SUPPORTED.contains(boss.toLowerCase()) ? boss.toLowerCase() : "troll";
        return place(at, b, tierOf(b), poolElement(b), null);
    }

    /** 蓋木屋並登記要塞。id 為 null 時自動取號。 */
    private String place(Location at, String boss, String tier, String element, String wantId) {
        World w = at.getWorld();
        int cx = at.getBlockX(), cy = at.getBlockY() - 1, cz = at.getBlockZ();
        boolean nt = nether(w);
        Material mFound = nt ? Material.BLACKSTONE : Material.COBBLESTONE;
        Material mFloor = nt ? Material.POLISHED_BLACKSTONE_BRICKS : Material.STONE_BRICKS;
        Material mWall = nt ? Material.POLISHED_BLACKSTONE_BRICKS : Material.SPRUCE_PLANKS;
        Material mCorner = nt ? Material.CHISELED_POLISHED_BLACKSTONE : Material.STRIPPED_SPRUCE_LOG;
        Material mRoof = nt ? Material.POLISHED_BLACKSTONE_BRICK_SLAB : Material.SPRUCE_SLAB;
        Material mWindow = nt ? Material.IRON_BARS : Material.GLASS_PANE;
        Material mLamp = nt ? Material.SOUL_LANTERN : Material.LANTERN;
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                // 地基：往下補到實心地面（最多 8 格），避免木屋浮在斜坡或水面上
                for (int d = 1; d <= 8; d++) {
                    Block under = w.getBlockAt(cx + x, cy - d, cz + z);
                    if (under.getType().isSolid() && !Tag.LEAVES.isTagged(under.getType())) break;
                    under.setType(mFound, false);
                }
                w.getBlockAt(cx + x, cy, cz + z).setType(mFloor, false);
                for (int h = 1; h <= 5; h++) w.getBlockAt(cx + x, cy + h, cz + z).setType(Material.AIR, false);
                boolean edge = Math.abs(x) == 4 || Math.abs(z) == 4;
                boolean corner = Math.abs(x) == 4 && Math.abs(z) == 4;
                if (edge) {
                    for (int h = 1; h <= 4; h++) {
                        w.getBlockAt(cx + x, cy + h, cz + z).setType(corner ? mCorner : mWall, false);
                    }
                }
                w.getBlockAt(cx + x, cy + 5, cz + z).setType(mRoof, false);
            }
        }
        // 門（南側，z+4）與窗
        for (int h = 1; h <= 2; h++) w.getBlockAt(cx, cy + h, cz + 4).setType(Material.AIR, false);
        w.getBlockAt(cx - 2, cy + 2, cz + 4).setType(mWindow, false);
        w.getBlockAt(cx + 2, cy + 2, cz + 4).setType(mWindow, false);
        w.getBlockAt(cx - 4, cy + 2, cz).setType(mWindow, false);
        w.getBlockAt(cx + 4, cy + 2, cz).setType(mWindow, false);
        // 燈與機關（講台）
        for (int[] l : new int[][]{{-3, -3}, {3, -3}, {-3, 3}, {3, 3}}) {
            w.getBlockAt(cx + l[0], cy + 4, cz + l[1]).setBlockData(mLamp.createBlockData("[hanging=false]"), false);
        }
        Block lectern = w.getBlockAt(cx, cy + 1, cz - 2);
        lectern.setType(Material.LECTERN, false);
        if (lectern.getBlockData() instanceof Directional d) {
            d.setFacing(BlockFace.SOUTH);
            lectern.setBlockData(d, false);
        }
        w.getBlockAt(cx - 3, cy + 1, cz - 3).setType(Material.BARREL, false);
        w.getBlockAt(cx + 3, cy + 1, cz - 3).setType(nt ? Material.SOUL_CAMPFIRE : Material.CAMPFIRE, false);
        if (nt) {      // 門內兩側的靈魂火把
            w.getBlockAt(cx - 3, cy + 1, cz + 3).setType(Material.SOUL_TORCH, false);
            w.getBlockAt(cx + 3, cy + 1, cz + 3).setType(Material.SOUL_TORCH, false);
        }
        // 門前的台階與旗幟：顏色＝階級，圖案＝元素
        for (int x = -1; x <= 1; x++) {
            Block step = w.getBlockAt(cx + x, cy, cz + 5);
            if (!step.getType().isSolid()) step.setType(mFloor, false);
            for (int h = 1; h <= 2; h++) w.getBlockAt(cx + x, cy + h, cz + 5).setType(Material.AIR, false);
        }
        banner(w.getBlockAt(cx + 2, cy + 1, cz + 5), tier, element);
        banner(w.getBlockAt(cx - 2, cy + 1, cz + 5), tier, element);
        String id = wantId;
        if (id == null || forts.containsKey(id)) {
            long n = System.currentTimeMillis() % 100000000L;
            while (forts.containsKey("f" + n)) n++;
            id = "f" + n;
        }
        Fort f = new Fort();
        f.id = id;
        f.boss = boss;
        f.tier = tier;
        f.element = element;
        f.base = new Location(w, cx + 0.5, cy + 1, cz + 0.5);
        forts.put(id, f);
        save();
        label(f);
        return id;
    }

    private static Material bannerOf(String tier) {
        return switch (tier) {
            case "藍" -> Material.LIGHT_BLUE_BANNER;
            case "紅" -> Material.RED_BANNER;
            case "金" -> Material.YELLOW_BANNER;
            default -> Material.WHITE_BANNER;
        };
    }

    private static org.bukkit.block.banner.PatternType patternOf(String el) {
        return switch (el == null ? "" : el) {
            case "fire" -> org.bukkit.block.banner.PatternType.FLOWER;      // 太陽／火焰
            case "ice" -> org.bukkit.block.banner.PatternType.CROSS;        // 雪花
            case "lightning" -> org.bukkit.block.banner.PatternType.GUSTER;  // 旋風
            case "earth" -> org.bukkit.block.banner.PatternType.BRICKS;     // 岩層
            case "poison" -> org.bukkit.block.banner.PatternType.SKULL;
            default -> org.bukkit.block.banner.PatternType.CIRCLE;
        };
    }

    private void banner(Block b, String tier, String element) {
        b.setType(bannerOf(tier), false);
        if (b.getBlockData() instanceof org.bukkit.block.data.Rotatable r) {
            r.setRotation(BlockFace.SOUTH);
            b.setBlockData(r, false);
        }
        if (b.getState() instanceof org.bukkit.block.Banner st) {
            st.addPattern(new org.bukkit.block.banner.Pattern(org.bukkit.DyeColor.BLACK, patternOf(element)));
            st.update(true, false);
        }
    }

    // ------------------------------------------------------------ 世界生成（設計書第四部分【草稿】）

    private static final int CELL = 256;
    private static final double MIN_CITY = 250, MIN_GAP = 128;
    /** 距離帶：上限、出現機率、白藍紅金權重。 */
    private static final double[][] BANDS = {
            {600, 0.60, 80, 20, 0, 0},
            {1200, 0.50, 50, 35, 15, 0},
            {2000, 0.45, 40, 30, 20, 10},
            {Double.MAX_VALUE, 0.40, 34, 28, 22, 16}};

    private static long mix(long z) {
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        return z ^ (z >>> 31);
    }

    /** 每格的亂數種子：只由世界種子與格子座標決定，不必先生成區塊就知道結果。 */
    static long cellSeed(long worldSeed, int gx, int gz, long salt) {
        return mix(worldSeed ^ salt ^ mix(gx * 0x9E3779B97F4A7C15L + gz));
    }

    /** 這一格的候選區塊（避開格子最外圈的區塊）；木屋蓋在區塊正中央，整間落在同一個區塊裡。 */
    static int[] candidateChunk(long worldSeed, int gx, int gz, int cellChunks, long salt) {
        java.util.Random r = new java.util.Random(cellSeed(worldSeed, gx, gz, salt));
        return new int[]{gx * cellChunks + 1 + r.nextInt(cellChunks - 2), gz * cellChunks + 1 + r.nextInt(cellChunks - 2)};
    }

    private static final long SALT_POS = 0x4F52545F504F53L, SALT_ROLL = 0x4F52545F524F4CL;

    private boolean genWorld(World w) {
        if (!plugin.getConfig().getBoolean("forts.generate", true)) return false;
        // 主城在獨立的空島世界，野外是伺服器的第一個世界；距離和野怪一樣從野外世界的出生點算
        if (w.getName().startsWith("ms_")) return false;
        if (w.getEnvironment() == World.Environment.NETHER) return true;     // 海拉要塞（設計書：海拉要塞移到地獄）
        return w.getEnvironment() == World.Environment.NORMAL && w.equals(Bukkit.getWorlds().get(0));
    }

    private static boolean nether(World w) { return w.getEnvironment() == World.Environment.NETHER; }

    private static int cellOf(World w) { return nether(w) ? CELL_NETHER : CELL; }

    private static String regionKey(World w, int gx, int gz) {
        return w.getName() + ":" + gx + ":" + gz;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(org.bukkit.event.world.ChunkLoadEvent e) {
        if (!e.isNewChunk()) return;      // 只在新生成的地形上蓋，不動玩家已經走過的地方
        World w = e.getWorld();
        if (!genWorld(w)) return;
        int cx = e.getChunk().getX(), cz = e.getChunk().getZ();
        int n = cellOf(w) / 16;
        int gx = Math.floorDiv(cx, n), gz = Math.floorDiv(cz, n);
        int[] c = candidateChunk(w.getSeed(), gx, gz, n, SALT_POS);
        if (c[0] != cx || c[1] != cz || regions.contains(regionKey(w, gx, gz))) return;
        Bukkit.getScheduler().runTask(plugin, () -> decide(w, gx, gz));
    }

    /** 判斷這一格要不要放要塞、放哪一隻。每格只判斷一次，結果寫進 forts.yml。回傳放下的要塞代號或 null。 */
    private String decide(World w, int gx, int gz) {
        String key = regionKey(w, gx, gz);
        if (!regions.add(key)) return null;
        if (nether(w)) {
            try { return decideNether(w, gx, gz, key); } finally { save(); }
        }
        try {
            int[] c = candidateChunk(w.getSeed(), gx, gz, CELL / 16, SALT_POS);
            if (!w.isChunkLoaded(c[0], c[1])) { regions.remove(key); return null; }
            int bx = c[0] * 16 + 8, bz = c[1] * 16 + 8;
            Location city = w.getSpawnLocation();
            double dist = Math.hypot(bx - city.getX(), bz - city.getZ());
            if (dist < MIN_CITY) return null;
            for (Fort f : forts.values()) {
                if (f.base.getWorld().equals(w) && Math.hypot(f.base.getX() - bx, f.base.getZ() - bz) < MIN_GAP) return null;
            }
            double[] band = BANDS[BANDS.length - 1];
            for (double[] b : BANDS) if (dist < b[0]) { band = b; break; }
            java.util.Random r = new java.util.Random(cellSeed(w.getSeed(), gx, gz, SALT_ROLL));
            if (r.nextDouble() >= band[1]) return null;
            int y = w.getHighestBlockYAt(bx, bz, org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES);
            Block top = w.getBlockAt(bx, y, bz);
            while (y > w.getMinHeight() + 1 && (Tag.LOGS.isTagged(top.getType()) || Tag.LEAVES.isTagged(top.getType())
                    || (!top.getType().isSolid() && !top.isLiquid()))) top = w.getBlockAt(bx, --y, bz);     // 樹幹、草不算地面
            if (top.isLiquid() || top.getType() == Material.ICE) return null;      // 海、河、湖面不蓋
            Location at = new Location(w, bx, y + 1, bz);
            String boss = drawBoss(WildService.zoneOf(at).keySet(), band, r);
            if (boss == null) return null;
            String id = place(at, boss, tierOf(boss), poolElement(boss), "f" + gx + "_" + gz);
            plugin.getLogger().info("生成要塞 " + id + "：" + tierOf(boss) + "階 " + boss + " @ " + bx + "," + (y + 1) + "," + bz);
            return id;
        } finally {
            save();
        }
    }

    // ------------------------------------------------------------ 地獄的海拉要塞（設計書：海拉要塞移到地獄【草稿】）

    private static final int CELL_NETHER = 512;
    private static final double NETHER_MIN_ORIGIN = 150, NETHER_SSV = 0.25, NETHER_OTHER = 0.10;
    private static final long SALT_NETHER = 0x48454C5F4E4554L;

    private String decideNether(World w, int gx, int gz, String key) {
        int[] c = candidateChunk(w.getSeed(), gx, gz, CELL_NETHER / 16, SALT_POS);
        if (!w.isChunkLoaded(c[0], c[1])) { regions.remove(key); return null; }
        if (!DungeonService.SUPPORTED.contains("hel")) return null;
        int bx = c[0] * 16 + 8, bz = c[1] * 16 + 8;
        if (Math.hypot(bx, bz) < NETHER_MIN_ORIGIN) return null;
        for (Fort f : forts.values()) {
            if (f.base.getWorld().equals(w) && Math.hypot(f.base.getX() - bx, f.base.getZ() - bz) < MIN_GAP) return null;
        }
        java.util.Random r = new java.util.Random(cellSeed(w.getSeed(), gx, gz, SALT_NETHER));
        double roll = r.nextDouble();
        // 在區塊裡找一塊平地：中心先試，再試周圍幾個點
        int[][] tries = {{0, 0}, {-4, -4}, {4, 4}, {-4, 4}, {4, -4}, {0, -5}, {0, 5}, {-5, 0}, {5, 0}};
        for (int[] t : tries) {
            int x = bx + t[0], z = bz + t[1];
            int y = netherFloor(w, x, z);
            if (y == Integer.MIN_VALUE) continue;
            boolean ssv = w.getBiome(x, y + 1, z) == org.bukkit.block.Biome.SOUL_SAND_VALLEY;
            if (roll >= (ssv ? NETHER_SSV : NETHER_OTHER)) return null;
            carveNether(w, x, y, z);
            String id = place(new Location(w, x, y + 1, z), "hel", tierOf("hel"), poolElement("hel"), "n" + gx + "_" + gz);
            plugin.getLogger().info("生成地獄要塞 " + id + "：海拉 @ " + x + "," + (y + 1) + "," + z + (ssv ? "（靈魂沙谷）" : ""));
            return id;
        }
        return null;
    }

    /** 由 y 32 往上找地面：實心、不是岩漿，上面 6 格是空氣，附近沒有岩漿。找不到回傳 MIN_VALUE。 */
    private static int netherFloor(World w, int x, int z) {
        for (int y = 32; y <= 100; y++) {
            Block b = w.getBlockAt(x, y, z);
            Material m = b.getType();
            if (!m.isSolid() || m == Material.BEDROCK || m == Material.MAGMA_BLOCK) continue;
            boolean clear = true;
            for (int h = 1; h <= 6 && clear; h++) clear = w.getBlockAt(x, y + h, z).getType().isAir();
            if (!clear) continue;
            if (lavaNear(w, x, y, z)) continue;
            return y;
        }
        return Integer.MIN_VALUE;
    }

    private static boolean lavaNear(World w, int x, int y, int z) {
        for (int dx = -6; dx <= 6; dx += 2) {
            for (int dz = -6; dz <= 6; dz += 2) {
                for (int dy = -2; dy <= 6; dy++) {
                    if (w.getBlockAt(x + dx, y + dy, z + dz).getType() == Material.LAVA) return true;
                }
            }
        }
        return false;
    }

    /** 挖出 11×11×6 的空間，地板補黑石，讓木屋不卡進天花板或懸空。 */
    private static void carveNether(World w, int x, int y, int z) {
        for (int dx = -5; dx <= 5; dx++) {
            for (int dz = -5; dz <= 5; dz++) {
                for (int h = 1; h <= 6; h++) w.getBlockAt(x + dx, y + h, z + dz).setType(Material.AIR, false);
                Block fl = w.getBlockAt(x + dx, y, z + dz);
                if (!fl.getType().isSolid()) fl.setType(Material.BLACKSTONE, false);
            }
        }
    }

    /** 依元素與距離帶抽首領：該元素沒有的階級不參與，照同一帶的權重重新分配（第 6 步）。 */
    static String drawBoss(java.util.Collection<String> zoneElements, double[] band, java.util.Random r) {
        java.util.Collection<String> els = zoneElements.isEmpty()
                ? List.of("fire", "ice", "lightning", "earth", "poison") : zoneElements;
        List<List<String>> pools = new ArrayList<>();
        double sum = 0;
        for (int i = 0; i < 4; i++) {
            List<String> pl = pool(els, BossRegistry.TIERS.get(i));
            pools.add(pl);
            if (!pl.isEmpty()) sum += band[2 + i];
        }
        if (sum <= 0) {      // 這一帶的權重全落在沒有首領的階級：退回到這個元素最低的有首領階級
            for (List<String> pl : pools) if (!pl.isEmpty()) return pl.get(r.nextInt(pl.size()));
            return null;
        }
        double x = r.nextDouble() * sum;
        for (int i = 0; i < 4; i++) {
            List<String> pl = pools.get(i);
            if (pl.isEmpty() || band[2 + i] <= 0) continue;
            x -= band[2 + i];
            if (x <= 0) return pl.get(r.nextInt(pl.size()));
        }
        for (int i = 3; i >= 0; i--) if (!pools.get(i).isEmpty() && band[2 + i] > 0) return pools.get(i).get(r.nextInt(pools.get(i).size()));
        return null;
    }

    /** 管理指令：檢查野外出生點 radius 格內、候選區塊已經生成但還沒判斷過的格子（例如裝外掛前就預先生成的地圖）。 */
    public int scan(double radius) {
        World w = Bukkit.getWorlds().get(0);
        if (w == null || !genWorld(w)) return -1;
        Location city = w.getSpawnLocation();
        int n = CELL / 16, queued = 0;
        int g0x = (int) Math.floor((city.getX() - radius) / CELL), g1x = (int) Math.floor((city.getX() + radius) / CELL);
        int g0z = (int) Math.floor((city.getZ() - radius) / CELL), g1z = (int) Math.floor((city.getZ() + radius) / CELL);
        for (int gx = g0x; gx <= g1x; gx++) {
            for (int gz = g0z; gz <= g1z; gz++) {
                if (regions.contains(regionKey(w, gx, gz))) continue;
                int[] c = candidateChunk(w.getSeed(), gx, gz, n, SALT_POS);
                if (Math.hypot(c[0] * 16 + 8 - city.getX(), c[1] * 16 + 8 - city.getZ()) > radius) continue;
                if (!w.isChunkGenerated(c[0], c[1])) continue;
                final int fx = gx, fz = gz;
                w.getChunkAtAsync(c[0], c[1]).thenAccept(ch -> decide(w, fx, fz));
                queued++;
            }
        }
        return queued;
    }

    /** 統計：可挑戰的要塞依階級、元素分組。 */
    public List<String> stats() {
        Map<String, Integer> byTier = new LinkedHashMap<>(), byEl = new LinkedHashMap<>();
        for (String t : BossRegistry.TIERS) byTier.put(t, 0);
        for (Fort f : forts.values()) {
            if (!f.active) continue;
            byTier.merge(f.tier, 1, Integer::sum);
            byEl.merge(Elements.name(f.element), 1, Integer::sum);
        }
        return List.of("階級：" + byTier, "元素：" + byEl, "已判斷的格子：" + regions.size());
    }

    // ------------------------------------------------------------ 首領池（設計書第四部分：生成時就抽定首領）

    /** 要塞抽選用的元素：海拉是召喚系，沒有召喚生態區，只在地獄生成（不進地表任何元素池）。 */
    public static String poolElement(String boss) {
        return Elements.ofBoss(boss);
    }

    public static String tierOf(String boss) {
        var b = BossRegistry.find(boss);
        return b == null ? "白" : b.tier();
    }

    /** 元素 × 階級 的首領池（只收做好場地的首領）。 */
    static List<String> pool(java.util.Collection<String> elements, String tier) {
        List<String> out = new ArrayList<>();
        for (var b : BossRegistry.ALL) {
            if (!DungeonService.SUPPORTED.contains(b.id()) || !b.tier().equals(tier)) continue;
            if (elements.contains(poolElement(b.id()))) out.add(b.id());
        }
        return out;
    }

    private void label(Fort f) {
        Location l = f.base.clone().add(0, 2.6, -1.5);
        TextDisplay td = f.base.getWorld().spawn(l, TextDisplay.class, e -> {
            e.text(Component.text(f.tier + "階要塞（" + Elements.name(f.element) + "）\n右鍵講台開啟面板", tierColor(f.tier)));
            e.setBillboard(Display.Billboard.CENTER);
            e.setPersistent(true);
            Labels.readable(e);
            e.addScoreboardTag("ms_fort_label_" + f.id);
        });
    }

    static NamedTextColor tierColor(String tier) {
        return switch (tier) {
            case "藍" -> NamedTextColor.AQUA;
            case "紅" -> NamedTextColor.RED;
            case "金" -> NamedTextColor.GOLD;
            default -> NamedTextColor.WHITE;
        };
    }

    private static String name(Fort f) {
        var b = BossRegistry.find(f.boss);
        return b == null ? "巨魔" : b.name();
    }

    private void removeLabel(Fort f) {
        for (var e : f.base.getWorld().getNearbyEntities(f.base, 6, 6, 6)) {
            if (e.getScoreboardTags().contains("ms_fort_label_" + f.id)) e.remove();
        }
    }

    /** 副本結束：木屋變一般建築——移除安全區、機關與標示。 */
    public void consume(String id) {
        Fort f = forts.get(id);
        if (f == null || !f.active) return;
        f.active = false;
        f.party.clear();
        f.ready.clear();
        f.leader = null;
        removeLabel(f);
        World w = f.base.getWorld();
        int x = f.base.getBlockX(), y = f.base.getBlockY(), z = f.base.getBlockZ();
        Block lec = w.getBlockAt(x, y, z - 2);
        if (lec.getType() == Material.LECTERN) lec.setType(Material.AIR);
        for (int dx : new int[]{-2, 2}) {
            Block bn = w.getBlockAt(x + dx, y, z + 4 + 1);
            if (Tag.BANNERS.isTagged(bn.getType())) bn.setType(Material.AIR);
        }
        save();
    }

    /** 所有要塞（含已消耗）的位置：一般副本建築用來保持間距。 */
    public List<Location> spots() {
        List<Location> out = new ArrayList<>();
        for (Fort f : forts.values()) out.add(f.base);
        return out;
    }

    /** 某個世界裡還能挑戰的要塞（位置與階級），已消耗的不算。原本給小地圖用，小地圖已拿掉，先留著。 */
    public record Mark(double x, double z, String tier) {}

    public List<Mark> activeMarks(World w) {
        List<Mark> out = new ArrayList<>();
        for (Fort f : forts.values()) {
            if (f.active && f.base.getWorld() != null && f.base.getWorld().equals(w)) out.add(new Mark(f.base.getX(), f.base.getZ(), f.tier));
        }
        return out;
    }

    public List<String> list() {
        List<String> out = new ArrayList<>();
        int used = 0;
        for (Fort f : forts.values()) {
            if (!f.active) { used++; continue; }
            out.add(f.id + "：" + f.tier + "階" + Elements.name(f.element) + "・" + name(f) + "（" + f.base.getBlockX() + "," + f.base.getBlockY() + "," + f.base.getBlockZ() + "）");
        }
        if (used > 0) out.add("另有 " + used + " 座已消耗");
        return out;
    }

    public boolean remove(String id) {
        Fort ff = forts.get(id);
        if (ff == null || !ff.active) return false;
        consume(id);
        return true;
    }

    // ------------------------------------------------------------ 安全區

    /** 站在還能挑戰的要塞小木屋裡面（情境提示用）。 */
    public boolean insideHut(Location l) {
        Fort f = zone(l);
        return f != null && Math.abs(l.getX() - f.base.getX()) <= 4 && Math.abs(l.getZ() - f.base.getZ()) <= 4
                && l.getY() >= f.base.getY() - 1 && l.getY() <= f.base.getY() + 4;
    }

    /** 站在還能挑戰的要塞安全區裡（地震光環在這裡暫停）。 */
    public boolean inSafeZone(Location l) { return zone(l) != null; }

    private Fort zone(Location l) {
        if (l == null || l.getWorld() == null) return null;
        for (Fort f : forts.values()) {
            if (!f.active || !f.base.getWorld().equals(l.getWorld())) continue;
            if (Math.abs(l.getX() - f.base.getX()) <= RADIUS && Math.abs(l.getZ() - f.base.getZ()) <= RADIUS
                    && l.getY() >= f.base.getY() - 4 && l.getY() <= f.base.getY() + 10) return f;
        }
        return null;
    }

    private boolean bypass(Player p) {
        return p.isOp() && p.getGameMode() == GameMode.CREATIVE;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (zone(e.getBlock().getLocation()) != null && !bypass(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (zone(e.getBlock().getLocation()) != null && !bypass(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> zone(b.getLocation()) != null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> zone(b.getLocation()) != null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onFlow(BlockFromToEvent e) {
        if (zone(e.getToBlock().getLocation()) != null) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.CUSTOM) return;
        if (zone(e.getLocation()) != null) e.setCancelled(true);
    }

    // ------------------------------------------------------------ 面板

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Block b = e.getClickedBlock();
        if (b == null || b.getType() != Material.LECTERN) return;
        Fort f = zone(b.getLocation());
        if (f == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        long now = System.currentTimeMillis();
        if (f.started) {
            p.sendMessage(Component.text("這座要塞正在被攻堅。", NamedTextColor.RED));
            return;
        }
        if (f.leader != null && !f.leader.equals(p.getUniqueId()) && now < f.lockUntil && Bukkit.getPlayer(f.leader) != null) {
            p.sendMessage(Component.text("有人正在使用這座要塞的面板。", NamedTextColor.RED));
            return;
        }
        if (plugin.dungeon().full()) {
            p.sendMessage(Component.text("所有副本競技場都在使用中，請稍後。", NamedTextColor.RED));
            return;
        }
        if (f.leader == null || !f.leader.equals(p.getUniqueId())) {
            f.leader = p.getUniqueId();
            f.party.clear();
            f.ready.clear();
            f.party.add(p.getUniqueId());
        }
        f.lockUntil = now + LOCK_IDLE_MS;
        openPanel(f, p);
    }

    private static Component t(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    // ------------------------------------------------------------ 對話框介面（不用箱子）

    private static final ClickCallback.Options OPT = ClickCallback.Options.builder()
            .uses(ClickCallback.UNLIMITED_USES).lifetime(Duration.ofMinutes(10)).build();

    private DialogAction act(Consumer<Player> run) {
        return DialogAction.customClick((view, aud) -> {
            if (!(aud instanceof Player pl)) return;
            try {
                run.accept(pl);
            } catch (Throwable ex) {
                pl.sendMessage(Component.text("介面錯誤：" + ex, NamedTextColor.RED));
                plugin.getLogger().log(java.util.logging.Level.WARNING, "要塞介面錯誤", ex);
            }
        }, OPT);
    }

    private ActionButton btn(String label, NamedTextColor c, String tip, int w, Consumer<Player> run) {
        return ActionButton.create(Component.text(label, c), tip == null ? null : Component.text(tip), w, act(run));
    }

    private void showDialog(Player p, Component title, List<Component> lines, List<ActionButton> bs, int cols,
                            ActionButton exit, List<DialogInput> inputs) {
        List<DialogBody> body = new ArrayList<>();
        for (Component c : lines) body.add(DialogBody.plainMessage(c, 380));
        var type = DialogType.multiAction(bs).columns(cols);
        if (exit != null) type.exitAction(exit);
        var base = DialogBase.builder(title.decoration(TextDecoration.BOLD, true))
                .canCloseWithEscape(true).pause(false).body(body);
        if (inputs != null && !inputs.isEmpty()) base.inputs(inputs);
        p.showDialog(Dialog.create(b -> b.empty().base(base.build()).type(type.build())));
    }

    private static String bossTier(Fort f) {
        return f.tier;
    }

    private List<Component> infoLines(Fort f) {
        String el = f.element;
        List<Component> lines = new ArrayList<>();
        lines.add(t("首領：" + name(f) + "【" + Elements.name(el) + "】　階級：" + bossTier(f), Elements.color(el)));
        lines.add(t("難度：" + DungeonService.DIFF_NAME[f.difficulty] + "　每人死亡機會：" + (6 - f.difficulty)
                + "　首領血量每多一人 +50%", NamedTextColor.GRAY));
        int sum = 0, cnt = 0;
        for (UUID u : f.party) {
            Player m = Bukkit.getPlayer(u);
            var d = m == null ? null : plugin.data().get(m);
            if (d != null) { sum += d.xpTotal; cnt++; }
        }
        if (cnt > 0) {
            int sug = suggest(sum / (double) cnt, f.tier);
            lines.add(t("建議難度：" + (sug < 0 ? "簡單（這一階對目前隊伍偏難）" : DungeonService.DIFF_NAME[sug])
                    + "　（隊伍平均修為 " + Math.round(sum / (double) cnt) + "）", NamedTextColor.AQUA));
        }
        lines.add(t("隊伍（" + f.party.size() + "／" + MAX_PARTY + "）　首殺：簡／中／困／夢（✔ 已拿過修為）", NamedTextColor.YELLOW));
        for (UUID u : f.party) {
            Player m = Bukkit.getPlayer(u);
            String nm = m == null ? "（離線）" : m.getName();
            String fk = clears(m, f.boss);
            if (u.equals(f.leader)) lines.add(t("　★ " + nm + "（隊長）　" + fk, NamedTextColor.GOLD));
            else if (f.ready.contains(u)) lines.add(t("　✔ " + nm + "　已準備　" + fk, NamedTextColor.GREEN));
            else lines.add(t("　✘ " + nm + "　尚未準備　" + fk, NamedTextColor.RED));
        }
        return lines;
    }

    /** 這位玩家在這隻首領四個難度的首殺狀態，例如「✔✔··」。 */
    private String clears(Player m, String boss) {
        var d = m == null ? null : plugin.data().get(m);
        if (d == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 4; i++) sb.append(d.bossClears.contains(boss + ":" + i) ? "✔" : "·");
        return sb.toString();
    }

    /**
     * 建議難度【暫定】：把平均修為換成「適合的首領強度點」（一般副本草案的階段表：修為 0～6 對 0～1 點、6～18 對 2～3、18～34 對 4～5、34 以上 6～7），
     * 再扣掉階級的基礎強度（白 0、藍 2、紅 4、金 6）。回傳 −1 代表連簡單都偏難。
     */
    static int suggest(double xp, String tier) {
        double sp;
        if (xp < 6) sp = xp / 6.0;
        else if (xp < 18) sp = 1 + (xp - 6) / 12.0 * 2;
        else if (xp < 34) sp = 3 + (xp - 18) / 16.0 * 2;
        else sp = Math.min(9, 5 + (xp - 34) / 13.0 * 2);
        int base = switch (tier) { case "藍" -> 2; case "紅" -> 4; case "金" -> 6; default -> 0; };
        int d = (int) Math.floor(sp + 0.5) - base;
        return d < 0 ? -1 : Math.min(3, d);
    }

    /** 隊長的面板。 */
    private void openPanel(Fort f, Player p) {
        if (!f.active || f.started || !p.getUniqueId().equals(f.leader)) return;
        f.lockUntil = System.currentTimeMillis() + LOCK_IDLE_MS;
        boolean confirming = System.currentTimeMillis() < f.confirmUntil;
        List<ActionButton> bs = new ArrayList<>();
        bs.add(btn("邀請附近玩家", NamedTextColor.AQUA, "列出 20 格內可以邀請的玩家", 170, who -> openNearby(f, who)));
        bs.add(btn("輸入 ID 邀請", NamedTextColor.AQUA, "輸入玩家名稱，邀請任何在線的人", 170, who -> openIdInvite(f, who)));
        bs.add(btn("難度：" + DungeonService.DIFF_NAME[f.difficulty], NamedTextColor.YELLOW,
                "點擊切換（簡單／中等／困難／夢魘）", 170, who -> {
                    f.difficulty = (f.difficulty + 1) % 4;
                    f.confirmUntil = 0;
                    openPanel(f, who);
                }));
        bs.add(btn("移除隊員", NamedTextColor.GOLD, "把隊員請出隊伍", 170, who -> openKick(f, who)));
        bs.add(btn("解散並關閉", NamedTextColor.RED, "解除鎖定，隊伍解散", 170, who -> {
            release(f);
            who.closeDialog();
        }));
        bs.add(confirming
                ? btn("再按一次確認出發", NamedTextColor.RED, "失敗將永久消耗這個要塞", 350, who -> {
                    start(f, who);
                    if (!f.started) openPanel(f, who);
                })
                : btn("出發", NamedTextColor.GREEN, "隊員不論在哪都會被傳送進去，結束後回到各自原本的位置；出發後入口立即失效", 350, who -> {
                    start(f, who);
                    if (!f.started) openPanel(f, who);
                }));
        showDialog(p, Component.text(name(f) + "要塞", NamedTextColor.GOLD), infoLines(f), bs, 2,
                btn("關閉（保留隊伍）", NamedTextColor.GRAY, null, 200, who -> { }), null);
    }

    /** 隊員的面板：準備、離開隊伍。 */
    private void openMember(Fort f, Player p) {
        if (!f.active || f.started || !f.party.contains(p.getUniqueId())) return;
        boolean rd = f.ready.contains(p.getUniqueId());
        List<ActionButton> bs = new ArrayList<>();
        bs.add(btn(rd ? "取消準備" : "準備", rd ? NamedTextColor.YELLOW : NamedTextColor.GREEN, null, 200, who -> {
            toggleReady(f, who);
            openMember(f, who);
        }));
        bs.add(btn("離開隊伍", NamedTextColor.RED, null, 200, who -> {
            f.party.remove(who.getUniqueId());
            f.ready.remove(who.getUniqueId());
            who.sendMessage(Component.text("你離開了隊伍。", NamedTextColor.GRAY));
            notifyLeader(f, Component.text(who.getName() + " 離開了隊伍。", NamedTextColor.YELLOW));
            who.closeDialog();
        }));
        List<Component> lines = infoLines(f);
        lines.add(0, t("隊長按出發前，所有隊員都要按「準備」。", NamedTextColor.GRAY));
        showDialog(p, Component.text("要塞隊伍", NamedTextColor.GOLD), lines, bs, 1,
                btn("關閉", NamedTextColor.GRAY, null, 200, who -> { }), null);
    }

    private void openKick(Fort f, Player leader) {
        List<ActionButton> bs = new ArrayList<>();
        for (UUID u : new ArrayList<>(f.party)) {
            if (u.equals(f.leader)) continue;
            Player m = Bukkit.getPlayer(u);
            String nm = m == null ? "（離線）" : m.getName();
            bs.add(btn(nm, NamedTextColor.RED, "點了就移出隊伍", 180, who -> {
                f.party.remove(u);
                f.ready.remove(u);
                f.confirmUntil = 0;
                if (m != null) {
                    m.sendMessage(Component.text("你被隊長請出了隊伍。", NamedTextColor.YELLOW));
                    m.closeDialog();
                }
                who.sendMessage(Component.text("已移除 " + nm + "。", NamedTextColor.YELLOW));
                openKick(f, who);
            }));
        }
        List<Component> lines = new ArrayList<>();
        lines.add(t(bs.isEmpty() ? "隊伍裡沒有其他隊員。" : "點名字把隊員移出隊伍。", NamedTextColor.GRAY));
        showDialog(leader, Component.text("移除隊員", NamedTextColor.GOLD), lines, bs, 2,
                btn("返回", NamedTextColor.GRAY, null, 200, who -> openPanel(f, who)), null);
    }

    /** 隊員或隊長下線：隊員自動退隊，隊長下線就解散這個隊伍。 */
    @EventHandler
    public void onQuit(org.bukkit.event.player.PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        for (Fort f : forts.values()) {
            if (f.started || !f.party.contains(id)) continue;
            if (id.equals(f.leader)) {
                for (UUID u : new ArrayList<>(f.party)) {
                    Player m = Bukkit.getPlayer(u);
                    if (m != null && !u.equals(id)) m.sendMessage(Component.text("隊長下線了，隊伍解散。", NamedTextColor.YELLOW));
                }
                release(f);
            } else {
                f.party.remove(id);
                f.ready.remove(id);
                notifyLeader(f, Component.text(e.getPlayer().getName() + " 下線了，已移出隊伍。", NamedTextColor.YELLOW));
            }
        }
    }

    private void openNearby(Fort f, Player leader) {
        List<ActionButton> bs = new ArrayList<>();
        for (Player q : f.base.getWorld().getPlayers()) {
            if (canInvite(f, q) != null || q.getLocation().distance(f.base) > START_RANGE) continue;
            bs.add(btn(q.getName(), NamedTextColor.WHITE, null, 180, who -> {
                String err = sendInvite(f, who, q);
                who.sendMessage(Component.text(err == null ? "已邀請 " + q.getName() + "。" : err, err == null ? NamedTextColor.GREEN : NamedTextColor.RED));
                openNearby(f, who);
            }));
        }
        List<Component> lines = new ArrayList<>();
        lines.add(t(bs.isEmpty() ? "附近沒有可以邀請的玩家。" : "點名字發出邀請（60 秒內有效）。", NamedTextColor.GRAY));
        showDialog(leader, Component.text("邀請附近玩家", NamedTextColor.AQUA), lines, bs, 2,
                btn("返回", NamedTextColor.GRAY, null, 200, who -> openPanel(f, who)), null);
    }

    private void openIdInvite(Fort f, Player leader) {
        DialogInput input = DialogInput.text("pid", Component.text("玩家名稱", NamedTextColor.WHITE)).width(260).maxLength(16).build();
        ActionButton go = ActionButton.create(Component.text("邀請", NamedTextColor.GREEN), null, 200,
                DialogAction.customClick((view, aud) -> {
                    if (!(aud instanceof Player who)) return;
                    String typed = view.getText("pid");
                    String err;
                    Player target = null;
                    if (typed == null || typed.isBlank()) {
                        err = "請輸入玩家名稱。";
                    } else {
                        for (Player q : Bukkit.getOnlinePlayers()) {
                            if (q.getName().equalsIgnoreCase(typed.trim())) {
                                target = q;
                                break;
                            }
                        }
                        err = target == null ? "找不到在線的玩家「" + typed.trim() + "」。" : sendInvite(f, who, target);
                    }
                    who.sendMessage(Component.text(err == null ? "已邀請 " + target.getName() + "。" : err,
                            err == null ? NamedTextColor.GREEN : NamedTextColor.RED));
                    openIdInvite(f, who);
                }, OPT));
        List<Component> lines = new ArrayList<>();
        lines.add(t("輸入對方的遊戲名稱（不分大小寫），對方必須在線、不在副本和其他隊伍裡。", NamedTextColor.GRAY));
        showDialog(leader, Component.text("輸入 ID 邀請", NamedTextColor.AQUA), lines, List.of(go), 1,
                btn("返回", NamedTextColor.GRAY, null, 200, who -> openPanel(f, who)), List.of(input));
    }

    /** 這個人現在能不能被邀請？可以回傳 null，不行回傳原因。 */
    private String canInvite(Fort f, Player q) {
        if (f.party.contains(q.getUniqueId())) return q.getName() + " 已經在隊伍裡。";
        if (f.party.size() >= MAX_PARTY) return "隊伍已滿。";
        if (plugin.death().blocked(q)) return q.getName() + " 現在不能加入（倒地或在靈界）。";
        if (plugin.dungeon().isInside(q) || inAnyParty(q)) return q.getName() + " 現在不能加入（在副本或其他隊伍）。";
        return null;
    }

    private String sendInvite(Fort f, Player leader, Player q) {
        String why = canInvite(f, q);
        if (why != null) return why;
        Component accept = Component.text("[接受]", NamedTextColor.GREEN, TextDecoration.BOLD)
                .clickEvent(ClickEvent.callback(aud -> {
                    if (aud instanceof Player pl) join(f, pl);
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofSeconds(60)).build()));
        q.sendMessage(Component.text(leader.getName() + " 邀請你攻堅" + name(f) + "要塞。", NamedTextColor.GOLD)
                .append(Component.text(" ")).append(accept).append(Component.text("（60 秒內有效）", NamedTextColor.GRAY)));
        return null;
    }

    /** 通知隊長，附一個開啟面板的按鈕。 */
    private void notifyLeader(Fort f, Component msg) {
        Player l = f.leader == null ? null : Bukkit.getPlayer(f.leader);
        if (l == null) return;
        l.sendMessage(msg.append(Component.text(" ")).append(Component.text("[開啟面板]", NamedTextColor.AQUA, TextDecoration.BOLD)
                .clickEvent(ClickEvent.callback(aud -> {
                    if (aud instanceof Player pl) openPanel(f, pl);
                }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(2)).build()))));
    }

    private void release(Fort f) {
        f.leader = null;
        f.party.clear();
        f.ready.clear();
        f.confirmUntil = 0;
    }

    private boolean inAnyParty(Player q) {
        for (Fort f : forts.values()) if (f.party.contains(q.getUniqueId())) return true;
        return false;
    }

    private void join(Fort f, Player p) {
        if (!f.active || f.started || f.leader == null) {
            p.sendMessage(Component.text("邀請已失效。", NamedTextColor.RED));
            return;
        }
        if (f.party.size() >= MAX_PARTY) {
            p.sendMessage(Component.text("隊伍已滿。", NamedTextColor.RED));
            return;
        }
        if (plugin.dungeon().isInside(p) || inAnyParty(p)) {
            p.sendMessage(Component.text("你現在不能加入。", NamedTextColor.RED));
            return;
        }
        f.party.add(p.getUniqueId());
        p.sendMessage(Component.text("你加入了隊伍。", NamedTextColor.GREEN));
        notifyLeader(f, Component.text(p.getName() + " 加入了隊伍。", NamedTextColor.GREEN));
        openMember(f, p);
    }

    private void toggleReady(Fort f, Player p) {
        if (!f.active || f.started || !f.party.contains(p.getUniqueId()) || p.getUniqueId().equals(f.leader)) {
            p.sendMessage(Component.text("現在不能準備。", NamedTextColor.RED));
            return;
        }
        boolean now = f.ready.add(p.getUniqueId());
        if (!now) f.ready.remove(p.getUniqueId());
        p.sendMessage(Component.text(now ? "你已準備。" : "你取消了準備。", now ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
        notifyLeader(f, Component.text(p.getName() + (now ? " 準備好了。" : " 取消了準備。"), now ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
    }

    private void start(Fort f, Player leader) {
        // 有隊員還沒按「準備」就不能出發（單人直接出發）
        f.party.removeIf(u -> !u.equals(f.leader) && Bukkit.getPlayer(u) == null);     // 離線的隊員直接移出
        f.ready.retainAll(f.party);
        List<String> waiting = new ArrayList<>();
        for (UUID u : f.party) {
            if (u.equals(f.leader) || f.ready.contains(u)) continue;
            Player m = Bukkit.getPlayer(u);
            waiting.add(m == null ? "（離線）" : m.getName());
        }
        if (!waiting.isEmpty()) {
            leader.sendMessage(Component.text("還有人沒準備：" + String.join("、", waiting), NamedTextColor.RED));
            f.confirmUntil = 0;
            return;
        }
        long now = System.currentTimeMillis();
        if (now > f.confirmUntil) {
            f.confirmUntil = now + 6000;
            return;
        }
        List<Player> party = new ArrayList<>();
        for (UUID u : f.party) {
            Player m = Bukkit.getPlayer(u);
            if (m == null || !m.isOnline()) continue;
            if (plugin.dungeon().isInside(m)) {
                leader.sendMessage(Component.text(m.getName() + " 還在別的副本裡，暫時無法出發。", NamedTextColor.RED));
                f.confirmUntil = 0;
                return;
            }
            party.add(m);
        }
        if (party.isEmpty()) return;
        String err = plugin.dungeon().enter(party, f.id, f.boss, f.difficulty);
        if (err != null) {
            leader.sendMessage(Component.text(err, NamedTextColor.RED));
            f.confirmUntil = 0;
            return;
        }
        f.started = true;      // 入口立即失效
        leader.closeDialog();
    }
}
