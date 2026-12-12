package com.magicsurvival.world;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.ArmorService;
import com.magicsurvival.core.Elements;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * 地標建築（不開副本）與地形奇觀（設計書「追加：世界生成」）。
 * 地標：元素神殿、前哨站、法師實驗室、營地；寶箱每人各開一次，前哨法師給小任務。
 * 奇觀：浮空岩島（頂端寶箱）、水晶洞窟（挖晶石得精華）、隕石坑（挖隕鐵得工藝石）。
 */
public final class LandmarkService implements Listener {
    // ---- 數值（設計書【草稿】） ----
    static final int L_CELL = 384, W_CELL = 1024;
    static final double L_CHANCE = 0.38, W_CHANCE = 0.40;
    static final double L_MIN_SPAWN = 200, W_MIN_SPAWN = 400, MIN_GAP = 96;
    static final long COOLDOWN_MS = 3_600_000L;
    static final int KILL_NEED = 8;
    static final double SAFE_RADIUS = 24, QUEST_RANGE = 120;
    static final List<String> CHEAP = List.of("reforge", "transmute", "augment", "alter", "regal", "alchemy");

    static final class Mark {
        String id, kind, type, element = "";
        Location base;
    }

    static final class Quest {
        String mark;
        boolean kill;
        int have, need;
        Location barrel;
        boolean done() { return have >= need; }
    }

    private final MagicSurvivalPlugin plugin;
    private final File file;
    private final Random rng = new Random();
    private final NamespacedKey mageKey;
    final Map<String, Mark> marks = new LinkedHashMap<>();
    private final Set<String> regions = new HashSet<>();
    /** 方塊位置 → 地標代號。 */
    private final Map<String, String> chests = new HashMap<>(), altars = new HashMap<>();
    /** 方塊位置 → 奇觀礦（"crystal:元素" 或 "iron"）。 */
    private final Map<String, String> ores = new HashMap<>();
    private final Map<String, Set<UUID>> opened = new HashMap<>();
    private final Map<String, Long> cooldown = new HashMap<>();
    private final Map<UUID, Quest> quests = new HashMap<>();
    private final Map<String, UUID> barrels = new HashMap<>();
    private boolean dirty;

    public LandmarkService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "landmarks.yml");
        this.mageKey = new NamespacedKey(plugin, "landmark_mage");
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, 10L);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> { if (dirty) save(); }, 600L, 600L);
    }

    // ------------------------------------------------------------ 名稱

    public static String typeName(String t) {
        return switch (t) {
            case "temple" -> "元素神殿";
            case "outpost" -> "前哨站";
            case "lab" -> "法師實驗室";
            case "camp" -> "營地";
            case "island" -> "浮空岩島";
            case "cave" -> "水晶洞窟";
            case "crater" -> "隕石坑";
            default -> "地標";
        };
    }

    static String key(Block b) { return key(b.getWorld(), b.getX(), b.getY(), b.getZ()); }
    static String key(World w, int x, int y, int z) { return w.getName() + ":" + x + ":" + y + ":" + z; }
    static String key(Location l) { return key(l.getWorld(), l.getBlockX(), l.getBlockY(), l.getBlockZ()); }

    // ------------------------------------------------------------ 存檔

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration c = YamlConfiguration.loadConfiguration(file);
        if (c.isConfigurationSection("marks")) {
            for (String id : c.getConfigurationSection("marks").getKeys(false)) {
                String k = "marks." + id + ".";
                World w = Bukkit.getWorld(c.getString(k + "world", ""));
                if (w == null) continue;
                Mark m = new Mark();
                m.id = id;
                m.kind = c.getString(k + "kind", "landmark");
                m.type = c.getString(k + "type", "camp");
                m.element = c.getString(k + "element", "");
                m.base = new Location(w, c.getInt(k + "x"), c.getInt(k + "y"), c.getInt(k + "z"));
                marks.put(id, m);
            }
        }
        regions.addAll(c.getStringList("regions"));
        loadMap(c, "chests", chests);
        loadMap(c, "altars", altars);
        loadMap(c, "ores", ores);
        if (c.isConfigurationSection("opened")) {
            for (String k : c.getConfigurationSection("opened").getKeys(false)) {
                Set<UUID> s = new HashSet<>();
                for (String u : c.getStringList("opened." + k)) try { s.add(UUID.fromString(u)); } catch (IllegalArgumentException ignored) { }
                opened.put(unesc(k), s);
            }
        }
        if (c.isConfigurationSection("cooldown")) {
            for (String k : c.getConfigurationSection("cooldown").getKeys(false)) cooldown.put(unesc(k), c.getLong("cooldown." + k));
        }
    }

    private static String esc(String k) { return k.replace(".", "_d_").replace(":", "_c_"); }
    private static String unesc(String k) { return k.replace("_c_", ":").replace("_d_", "."); }

    private static void loadMap(YamlConfiguration c, String path, Map<String, String> into) {
        if (!c.isConfigurationSection(path)) return;
        for (String k : c.getConfigurationSection(path).getKeys(false)) into.put(unesc(k), c.getString(path + "." + k));
    }

    public void save() {
        dirty = false;
        YamlConfiguration c = new YamlConfiguration();
        for (Mark m : marks.values()) {
            String k = "marks." + m.id + ".";
            c.set(k + "world", m.base.getWorld().getName());
            c.set(k + "x", m.base.getBlockX());
            c.set(k + "y", m.base.getBlockY());
            c.set(k + "z", m.base.getBlockZ());
            c.set(k + "kind", m.kind);
            c.set(k + "type", m.type);
            c.set(k + "element", m.element);
        }
        c.set("regions", new ArrayList<>(regions));
        chests.forEach((k, v) -> c.set("chests." + esc(k), v));
        altars.forEach((k, v) -> c.set("altars." + esc(k), v));
        ores.forEach((k, v) -> c.set("ores." + esc(k), v));
        opened.forEach((k, v) -> { List<String> l = new ArrayList<>(); for (UUID u : v) l.add(u.toString()); c.set("opened." + esc(k), l); });
        long now = System.currentTimeMillis();
        cooldown.forEach((k, v) -> { if (v > now) c.set("cooldown." + esc(k), v); });
        try { c.save(file); } catch (IOException ex) { plugin.getLogger().warning("landmarks.yml 存檔失敗：" + ex.getMessage()); }
    }

    public void shutdown() {
        for (Quest q : quests.values()) removeBarrel(q);
        quests.clear();
        save();
    }

    // ------------------------------------------------------------ 生成

    private static boolean genWorld(World w) {
        if (w.getName().startsWith("ms_")) return false;
        return w.getEnvironment() == World.Environment.NORMAL && w.equals(Bukkit.getWorlds().get(0));
    }

    private static int[] candidate(long seed, int gx, int gz, int cellChunks, long salt) {
        long h = Zones.mix(seed ^ Zones.mix(gx * 0x632BE59BD9B4E019L + gz * 0x85157AF5L + salt));
        int ox = (int) Math.floorMod(h, (long) Math.max(1, cellChunks - 2)) + 1;
        int oz = (int) Math.floorMod(h >>> 20, (long) Math.max(1, cellChunks - 2)) + 1;
        return new int[]{gx * cellChunks + ox, gz * cellChunks + oz};
    }

    private static final long SALT_L = 0x4C414E444DL, SALT_W = 0x574F4E444552L;

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent e) {
        if (!e.isNewChunk()) return;
        World w = e.getWorld();
        if (!genWorld(w) || !plugin.getConfig().getBoolean("worldgen.landmarks", true)) return;
        int cx = e.getChunk().getX(), cz = e.getChunk().getZ();
        check(w, cx, cz, L_CELL / 16, SALT_L, false);
        check(w, cx, cz, W_CELL / 16, SALT_W, true);
    }

    private void check(World w, int cx, int cz, int n, long salt, boolean wonder) {
        int gx = Math.floorDiv(cx, n), gz = Math.floorDiv(cz, n);
        int[] c = candidate(w.getSeed(), gx, gz, n, salt);
        String rk = (wonder ? "w:" : "l:") + w.getName() + ":" + gx + ":" + gz;
        if (c[0] != cx || c[1] != cz || regions.contains(rk)) return;
        Bukkit.getScheduler().runTask(plugin, () -> decide(w, gx, gz, c, rk, wonder, salt));
    }

    private void decide(World w, int gx, int gz, int[] c, String rk, boolean wonder, long salt) {
        if (!regions.add(rk)) return;
        dirty = true;
        if (!w.isChunkLoaded(c[0], c[1])) { regions.remove(rk); return; }
        Random r = new Random(Zones.mix(w.getSeed() ^ salt ^ (gx * 31L + gz * 1_000_003L)));
        if (r.nextDouble() >= (wonder ? W_CHANCE : L_CHANCE)) return;
        int bx = c[0] * 16 + 8, bz = c[1] * 16 + 8;
        Location spawn = w.getSpawnLocation();
        double dist = Math.hypot(bx - spawn.getX(), bz - spawn.getZ());
        if (dist < (wonder ? W_MIN_SPAWN : L_MIN_SPAWN)) return;
        if (tooClose(w, bx, bz)) return;
        Location at = ground(w, bx, bz);
        if (at == null) return;
        String el = Zones.elementAt(at);
        String type;
        double x = r.nextDouble() * 100;
        if (wonder) type = x < 34 ? "island" : x < 67 ? "cave" : "crater";
        else if (el != null) type = x < 45 ? "temple" : x < 70 ? "outpost" : x < 85 ? "lab" : "camp";
        else type = x < 35 ? "outpost" : x < 65 ? "lab" : "camp";
        String element = el != null ? el : type.equals("cave") ? Elements.ALL.get(r.nextInt(Elements.ALL.size())) : "";
        Mark m = create(at, wonder ? "wonder" : "landmark", type, element, (wonder ? "w" : "l") + gx + "_" + gz, r);
        if (m != null) plugin.getLogger().info("生成" + typeName(type) + " " + m.id + " @ " + bx + "," + at.getBlockY() + "," + bz);
    }

    private boolean tooClose(World w, int bx, int bz) {
        List<Location> others = new ArrayList<>();
        if (plugin.fort() != null) others.addAll(plugin.fort().spots());
        if (plugin.ruins() != null) others.addAll(plugin.ruins().bases());
        for (Mark m : marks.values()) others.add(m.base);
        for (Location l : others) {
            if (l.getWorld() != null && l.getWorld().equals(w) && Math.hypot(l.getX() - bx, l.getZ() - bz) < MIN_GAP) return true;
        }
        return false;
    }

    /** 地面上方一格；水面回傳 null。 */
    static Location ground(World w, int x, int z) {
        int y = w.getHighestBlockYAt(x, z, org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block top = w.getBlockAt(x, y, z);
        while (y > w.getMinHeight() + 1 && (Tag.LOGS.isTagged(top.getType()) || Tag.LEAVES.isTagged(top.getType())
                || (!top.getType().isSolid() && !top.isLiquid()))) top = w.getBlockAt(x, --y, z);
        if (top.isLiquid() || top.getType() == Material.ICE) return null;
        return new Location(w, x, y + 1, z);
    }

    /** 管理員用：在這裡生成（type 決定是地標還是奇觀）。 */
    public String createHere(Location at, String type, String element) {
        List<String> lt = List.of("temple", "outpost", "lab", "camp"), wt = List.of("island", "cave", "crater");
        if (!lt.contains(type) && !wt.contains(type)) return "種類請填 temple、outpost、lab、camp、island、cave 或 crater。";
        String el = element != null ? element : Zones.elementAt(at);
        if (el == null) el = type.equals("cave") || type.equals("temple") ? Elements.ALL.get(rng.nextInt(Elements.ALL.size())) : "";
        if (!el.isEmpty() && !Elements.ALL.contains(el)) return "元素請填 fire、ice、lightning、earth、poison、summon。";
        Location g = at.getBlock().getLocation();
        Mark m = create(g, wt.contains(type) ? "wonder" : "landmark", type, el, "a" + System.currentTimeMillis(), new Random());
        return m == null ? "生成失敗。" : "已生成" + typeName(type) + (el.isEmpty() ? "" : "【" + Elements.name(el) + "】") + "（" + m.id + "）。";
    }

    /** 管理員用：清掉自己開過的寶箱與冷卻，方便重測。 */
    public String resetPlayer(Player p) {
        for (Set<UUID> s : opened.values()) s.remove(p.getUniqueId());
        cooldown.keySet().removeIf(k -> k.endsWith(":" + p.getUniqueId()));
        Quest q = quests.remove(p.getUniqueId());
        if (q != null) removeBarrel(q);
        dirty = true;
        return "已清掉你的地標寶箱紀錄、冷卻與委託。";
    }

    public List<String> list() {
        List<String> out = new ArrayList<>();
        for (Mark m : marks.values()) {
            out.add(m.id + "　" + typeName(m.type) + (m.element.isEmpty() ? "" : "【" + Elements.name(m.element) + "】")
                    + "　" + m.base.getBlockX() + ", " + m.base.getBlockY() + ", " + m.base.getBlockZ());
        }
        return out;
    }

    private Mark create(Location at, String kind, String type, String element, String id, Random r) {
        Mark m = new Mark();
        m.id = id;
        m.kind = kind;
        m.type = type;
        m.element = element == null ? "" : element;
        m.base = at.getBlock().getLocation();
        marks.put(id, m);
        try {
            switch (type) {
                case "temple" -> buildTemple(m, r);
                case "outpost" -> buildOutpost(m, r);
                case "lab" -> buildLab(m, r);
                case "camp" -> buildCamp(m, r);
                case "island" -> buildIsland(m, r);
                case "cave" -> buildCave(m, r);
                default -> buildCrater(m, r);
            }
        } catch (Throwable ex) {
            plugin.getLogger().warning("生成" + typeName(type) + "失敗：" + ex);
        }
        dirty = true;
        save();
        return m;
    }

    // ------------------------------------------------------------ 蓋房子

    private static void set(World w, int x, int y, int z, Material m) {
        if (y <= w.getMinHeight() || y >= w.getMaxHeight()) return;
        w.getBlockAt(x, y, z).setType(m, false);
    }

    /** 清出空間（上方 h 格清空）並補地基。 */
    private static void clear(World w, int cx, int cy, int cz, int r, int h, Material floor) {
        for (int dx = -r; dx <= r; dx++) for (int dz = -r; dz <= r; dz++) {
            for (int dy = 0; dy <= h; dy++) set(w, cx + dx, cy + dy, cz + dz, Material.AIR);
            set(w, cx + dx, cy - 1, cz + dz, floor);
            for (int dy = 2; dy <= 5; dy++) {
                Block b = w.getBlockAt(cx + dx, cy - dy, cz + dz);
                if (!b.getType().isSolid()) b.setType(Material.COBBLESTONE, false);
            }
        }
    }

    static Material brick(String el) {
        return switch (el) {
            case "fire" -> Material.POLISHED_BLACKSTONE_BRICKS;
            case "ice" -> Material.PACKED_ICE;
            case "lightning" -> Material.WAXED_CUT_COPPER;
            case "earth" -> Material.CUT_SANDSTONE;
            case "poison" -> Material.MUD_BRICKS;
            case "summon" -> Material.DEEPSLATE_TILES;
            default -> Material.STONE_BRICKS;
        };
    }

    static Material light(String el) {
        return switch (el) {
            case "fire" -> Material.SHROOMLIGHT;
            case "ice" -> Material.SEA_LANTERN;
            case "lightning" -> Material.PEARLESCENT_FROGLIGHT;
            case "earth" -> Material.OCHRE_FROGLIGHT;
            case "poison" -> Material.VERDANT_FROGLIGHT;
            case "summon" -> Material.CRYING_OBSIDIAN;
            default -> Material.GLOWSTONE;
        };
    }

    static Material glass(String el) {
        return switch (el) {
            case "fire" -> Material.RED_STAINED_GLASS;
            case "ice" -> Material.LIGHT_BLUE_STAINED_GLASS;
            case "lightning" -> Material.YELLOW_STAINED_GLASS;
            case "earth" -> Material.ORANGE_STAINED_GLASS;
            case "poison" -> Material.LIME_STAINED_GLASS;
            default -> Material.PURPLE_STAINED_GLASS;
        };
    }

    private void chest(World w, int x, int y, int z, Mark m) {
        set(w, x, y, z, Material.CHEST);
        chests.put(key(w, x, y, z), m.id);
    }

    private void buildTemple(Mark m, Random r) {
        World w = m.base.getWorld();
        int x = m.base.getBlockX(), y = m.base.getBlockY(), z = m.base.getBlockZ();
        Material b = brick(m.element), lt = light(m.element);
        clear(w, x, y, z, 5, 8, b);
        for (int dx = -4; dx <= 4; dx++) for (int dz = -4; dz <= 4; dz++) set(w, x + dx, y - 1, z + dz, (Math.abs(dx) + Math.abs(dz)) % 3 == 0 ? lt : b);
        for (int[] c : new int[][]{{-4, -4}, {4, -4}, {-4, 4}, {4, 4}}) {
            for (int dy = 0; dy < 5; dy++) set(w, x + c[0], y + dy, z + c[1], b);
            set(w, x + c[0], y + 5, z + c[1], lt);
        }
        for (int dx = -4; dx <= 4; dx++) { set(w, x + dx, y + 5, z - 4, b); set(w, x + dx, y + 5, z + 4, b); }
        for (int dz = -4; dz <= 4; dz++) { set(w, x - 4, y + 5, z + dz, b); set(w, x + 4, y + 5, z + dz, b); }
        set(w, x, y, z, b);
        set(w, x, y + 1, z, lt);
        set(w, x, y + 2, z, glass(m.element));
        altars.put(key(w, x, y + 1, z), m.id);
        altars.put(key(w, x, y + 2, z), m.id);
        chest(w, x, y, z + 3, m);
    }

    private void buildOutpost(Mark m, Random r) {
        World w = m.base.getWorld();
        int x = m.base.getBlockX(), y = m.base.getBlockY(), z = m.base.getBlockZ();
        Material wall = m.element.isEmpty() ? Material.COBBLESTONE : brick(m.element);
        clear(w, x, y, z, 4, 7, Material.SPRUCE_PLANKS);
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            boolean edge = Math.abs(dx) == 3 || Math.abs(dz) == 3;
            if (!edge) continue;
            for (int dy = 0; dy < 3; dy++) {
                boolean door = dz == 3 && dx == 0 && dy < 2;
                boolean window = dy == 1 && (dx == 0 || dz == 0) && !(dz == 3);
                set(w, x + dx, y + dy, z + dz, door ? Material.AIR : window ? Material.GLASS_PANE
                        : (Math.abs(dx) == 3 && Math.abs(dz) == 3) ? Material.SPRUCE_LOG : wall);
            }
        }
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) set(w, x + dx, y + 3, z + dz, Material.SPRUCE_SLAB);
        set(w, x, y + 2, z, Material.LANTERN);
        // 瞭望柱
        for (int dy = 0; dy < 7; dy++) set(w, x + 4, y + dy, z - 4, Material.SPRUCE_LOG);
        set(w, x + 4, y + 7, z - 4, light(m.element));
        chest(w, x - 2, y, z - 2, m);
        set(w, x + 2, y, z - 2, Material.CARTOGRAPHY_TABLE);
        Location at = new Location(w, x + 0.5, y, z + 0.5);
        w.spawn(at, Villager.class, v -> {
            v.setProfession(Villager.Profession.CLERIC);
            v.setAI(false);
            v.setInvulnerable(true);
            v.setSilent(true);
            v.setPersistent(true);
            v.setRemoveWhenFarAway(false);
            v.customName(Component.text("前哨法師", NamedTextColor.AQUA));
            v.setCustomNameVisible(true);
            v.getPersistentDataContainer().set(mageKey, PersistentDataType.STRING, m.id);
        });
    }

    private void buildLab(Mark m, Random r) {
        World w = m.base.getWorld();
        int x = m.base.getBlockX(), y = m.base.getBlockY(), z = m.base.getBlockZ();
        clear(w, x, y, z, 4, 6, Material.POLISHED_DEEPSLATE);
        for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) {
            boolean edge = Math.abs(dx) == 3 || Math.abs(dz) == 3;
            if (edge) for (int dy = 0; dy < 4; dy++) {
                boolean door = dz == 3 && dx == 0 && dy < 2;
                set(w, x + dx, y + dy, z + dz, door ? Material.AIR : dy == 1 && !door && (dx == 0 || dz == 0) ? Material.TINTED_GLASS
                        : (dy == 3 ? Material.DEEPSLATE_TILES : Material.DEEPSLATE_BRICKS));
            }
            set(w, x + dx, y + 4, z + dz, Material.DEEPSLATE_TILE_SLAB);
        }
        for (int dx = -2; dx <= 2; dx++) set(w, x + dx, y, z - 2, Material.BOOKSHELF);
        set(w, x - 2, y, z, Material.BREWING_STAND);
        set(w, x - 2, y, z + 1, Material.CAULDRON);
        set(w, x + 2, y, z, Material.AMETHYST_CLUSTER);
        set(w, x, y + 3, z, light(m.element));
        chest(w, x + 2, y, z + 1, m);
    }

    private void buildCamp(Mark m, Random r) {
        World w = m.base.getWorld();
        int x = m.base.getBlockX(), y = m.base.getBlockY(), z = m.base.getBlockZ();
        clear(w, x, y, z, 4, 4, Material.COARSE_DIRT);
        set(w, x, y, z, Material.CAMPFIRE);
        set(w, x + 2, y, z, Material.STRIPPED_OAK_LOG);
        set(w, x - 2, y, z, Material.STRIPPED_OAK_LOG);
        set(w, x, y, z - 2, Material.STRIPPED_OAK_LOG);
        // 帳篷
        for (int dz = 2; dz <= 4; dz++) {
            set(w, x - 1, y, z + dz, Material.WHITE_WOOL);
            set(w, x + 1, y, z + dz, Material.WHITE_WOOL);
            set(w, x, y + 1, z + dz, Material.WHITE_WOOL);
        }
        set(w, x, y, z + 4, Material.WHITE_WOOL);
        chest(w, x, y, z + 3, m);
        set(w, x + 3, y, z - 3, Material.OAK_FENCE);
        set(w, x + 3, y + 1, z - 3, Material.LANTERN);
    }

    private void buildIsland(Mark m, Random r) {
        World w = m.base.getWorld();
        int cx = m.base.getBlockX(), gy = m.base.getBlockY(), cz = m.base.getBlockZ();
        int top = Math.min(gy + 35, w.getMaxHeight() - 12);
        int rad = 9;
        for (int dx = -rad; dx <= rad; dx++) for (int dz = -rad; dz <= rad; dz++) {
            double d = Math.hypot(dx, dz);
            if (d > rad + 0.3) continue;
            int depth = (int) Math.round((rad - d) * 1.3) + 1 + (r.nextDouble() < 0.3 ? 1 : 0);
            for (int i = 0; i < depth; i++) {
                Material mt = i == 0 ? Material.GRASS_BLOCK : i < 3 ? Material.DIRT : (r.nextDouble() < 0.15 ? Material.MOSSY_COBBLESTONE : Material.STONE);
                set(w, cx + dx, top - i, cz + dz, mt);
            }
            if (d > rad - 1.5 && r.nextDouble() < 0.2) set(w, cx + dx, top + 1, cz + dz, Material.SHORT_GRASS);
        }
        // 樹
        for (int dy = 1; dy <= 5; dy++) set(w, cx - 3, top + dy, cz - 2, Material.OAK_LOG);
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) for (int dy = 4; dy <= 6; dy++) {
            if (Math.abs(dx) + Math.abs(dz) + (dy - 4) > 3) continue;
            if (dx == 0 && dz == 0 && dy <= 5) continue;
            set(w, cx - 3 + dx, top + dy, cz - 2 + dz, Material.OAK_LEAVES);
        }
        chest(w, cx, top + 1, cz, m);
        set(w, cx + 1, top + 1, cz, Material.LANTERN);
        // 螺旋踏石：最上面一階接到岩島東側，往下繞
        double scx = cx + rad + 2, scz = cz;
        for (int k = 1; k <= top - gy + 1; k++) {
            double ang = Math.PI + k * 0.45;
            int sx = (int) Math.round(scx + Math.cos(ang) * 4), sz = (int) Math.round(scz + Math.sin(ang) * 4);
            int sy = top - k;
            if (sy < gy - 1) break;
            set(w, sx, sy, sz, r.nextDouble() < 0.3 ? Material.MOSSY_COBBLESTONE : Material.COBBLESTONE);
            set(w, sx, sy + 1, sz, Material.AIR);
            set(w, sx, sy + 2, sz, Material.AIR);
        }
    }

    private void buildCave(Mark m, Random r) {
        World w = m.base.getWorld();
        int cx = m.base.getBlockX(), gy = m.base.getBlockY(), cz = m.base.getBlockZ();
        int a = 11, b = 7;
        int cy = Math.max(w.getMinHeight() + b + 4, gy - 20);
        for (int dx = -a - 2; dx <= a + 2; dx++) for (int dy = -b - 2; dy <= b + 2; dy++) for (int dz = -a - 2; dz <= a + 2; dz++) {
            double e = Math.sqrt((dx * dx + dz * dz) / (double) (a * a) + (dy * dy) / (double) (b * b));
            int x = cx + dx, y = cy + dy, z = cz + dz;
            if (e < 1.0) set(w, x, y, z, Material.AIR);
            else if (e < 1.25) set(w, x, y, z, r.nextDouble() < 0.6 ? Material.CALCITE : Material.AMETHYST_BLOCK);
            else if (e < 1.4 && w.getBlockAt(x, y, z).isLiquid()) set(w, x, y, z, Material.SMOOTH_BASALT);
        }
        // 頂上的燈
        for (int i = 0; i < 6; i++) {
            int dx = r.nextInt(13) - 6, dz = r.nextInt(13) - 6;
            int y = cy + (int) Math.floor(b * Math.sqrt(Math.max(0, 1 - (dx * dx + dz * dz) / (double) (a * a)))) ;
            set(w, cx + dx, y, cz + dz, light(m.element));
        }
        // 晶石（落在洞底）
        int placed = 0;
        for (int t = 0; t < 120 && placed < 24; t++) {
            int dx = r.nextInt(2 * a - 3) - (a - 2), dz = r.nextInt(2 * a - 3) - (a - 2);
            if ((dx * dx + dz * dz) > (a - 2) * (a - 2)) continue;
            int y = cy - b;
            while (y < cy + b && w.getBlockAt(cx + dx, y, cz + dz).getType() != Material.AIR) y++;
            if (y >= cy + b - 1) continue;
            String el = r.nextDouble() < 0.75 || m.element.isEmpty() ? (m.element.isEmpty() ? "fire" : m.element) : Elements.ALL.get(r.nextInt(Elements.ALL.size()));
            int h = 1 + (r.nextDouble() < 0.4 ? 1 : 0);
            for (int i = 0; i < h; i++) {
                set(w, cx + dx, y + i, cz + dz, glass(el));
                ores.put(key(w, cx + dx, y + i, cz + dz), "crystal:" + el);
            }
            placed++;
        }
        // 入口井：從地面直下到洞底，中間鷹架
        int sx = cx + a - 3;
        Location sg = ground(w, sx, cz);
        gy = sg == null ? gy : sg.getBlockY();
        int floor = cy - b + 2;
        while (floor < cy && w.getBlockAt(sx, floor, cz).getType() != Material.AIR) floor++;
        for (int y = floor; y <= gy + 1; y++) {
            for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) {
                if (dx == 0 && dz == 0) set(w, sx, y, cz, y <= gy - 1 ? Material.SCAFFOLDING : Material.AIR);
                else if (y > cy + b - 1 && y < gy) set(w, sx + dx, y, cz + dz, Material.AIR);
            }
        }
        // 地面標記
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (Math.abs(dx) == 2 || Math.abs(dz) == 2) set(w, sx + dx, gy - 1, cz + dz, Material.AMETHYST_BLOCK);
        }
        set(w, sx + 2, gy, cz + 2, Material.END_ROD);
        set(w, sx - 2, gy, cz - 2, Material.END_ROD);
    }

    private void buildCrater(Mark m, Random r) {
        World w = m.base.getWorld();
        int cx = m.base.getBlockX(), gy = m.base.getBlockY(), cz = m.base.getBlockZ();
        int rad = 14;
        int floor0 = gy - 1;
        for (int dx = -rad - 3; dx <= rad + 3; dx++) for (int dz = -rad - 3; dz <= rad + 3; dz++) {
            double d = Math.hypot(dx, dz);
            int x = cx + dx, z = cz + dz;
            if (d <= rad) {
                int depth = (int) Math.round(6 * (1 - (d / rad) * (d / rad)));
                int fy = floor0 - depth;
                for (int y = fy + 1; y <= gy + 10; y++) set(w, x, y, z, Material.AIR);
                double q = r.nextDouble();
                Material mt = d < rad * 0.4 ? (q < 0.4 ? Material.BLACKSTONE : q < 0.7 ? Material.BASALT : q < 0.85 ? Material.MAGMA_BLOCK : Material.OBSIDIAN)
                        : (q < 0.5 ? Material.COARSE_DIRT : q < 0.8 ? Material.GRAVEL : Material.TUFF);
                set(w, x, fy, z, mt);
                for (int y = fy - 1; y >= fy - 3; y--) if (!w.getBlockAt(x, y, z).getType().isSolid()) set(w, x, y, z, Material.STONE);
            } else if (d <= rad + 3) {
                int raise = d <= rad + 1.5 ? 2 : 1;
                Location g = ground(w, x, z);
                if (g == null) continue;
                for (int i = 0; i < raise; i++) set(w, x, g.getBlockY() + i, z, r.nextDouble() < 0.5 ? Material.GRAVEL : Material.COARSE_DIRT);
            }
        }
        // 隕石本體
        int coreY = floor0 - 5;
        for (int dx = -2; dx <= 2; dx++) for (int dy = 0; dy <= 3; dy++) for (int dz = -2; dz <= 2; dz++) {
            if (dx * dx + (dy - 1) * (dy - 1) + dz * dz > 6) continue;
            int x = cx + dx, y = coreY + dy, z = cz + dz;
            if (r.nextDouble() < 0.3) {
                set(w, x, y, z, Material.RAW_IRON_BLOCK);
                ores.put(key(w, x, y, z), "iron");
            } else set(w, x, y, z, r.nextDouble() < 0.5 ? Material.OBSIDIAN : Material.BLACKSTONE);
        }
        set(w, cx, coreY + 4, cz, Material.MAGMA_BLOCK);
    }

    // ------------------------------------------------------------ 互動

    private double factor(Location at) {
        Location sp = at.getWorld().getSpawnLocation();
        return Math.min(3.0, 1.0 + Math.hypot(at.getX() - sp.getX(), at.getZ() - sp.getZ()) / 600.0);
    }

    private int stochastic(double e) {
        int n = (int) Math.floor(e);
        if (rng.nextDouble() < e - n) n++;
        return n;
    }

    private void give(Player p, long gold, int low, int mid, List<ItemStack> items, String what) {
        PlayerData pd = plugin.data().get(p);
        if (pd == null) return;
        pd.gold += gold;
        pd.stoneLow += low;
        pd.stoneMid += mid;
        StringBuilder sb = new StringBuilder(what + "：+" + gold + " 金幣");
        if (low > 0) sb.append("、+").append(low).append(" 初階魔法石");
        if (mid > 0) sb.append("、+").append(mid).append(" 中階魔法石");
        for (ItemStack it : items) {
            if (it == null) continue;
            var left = p.getInventory().addItem(it);
            for (ItemStack l : left.values()) p.getWorld().dropItemNaturally(p.getLocation(), l);
            Component n = it.getItemMeta() != null && it.getItemMeta().customName() != null ? it.getItemMeta().customName() : Component.text(it.getType().name());
            sb.append("、").append(net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(n));
        }
        p.sendMessage(Component.text(sb.toString(), NamedTextColor.GOLD));
        plugin.stats().flash(p, Component.text("+" + gold + " 金幣", NamedTextColor.GOLD), 2);
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);
    }

    private ItemStack cheapStone() {
        return plugin.armor().createStone(CHEAP.get(rng.nextInt(CHEAP.size())), 1);
    }

    private void openChest(Player p, Block b, Mark m) {
        String k = key(b);
        Set<UUID> s = opened.computeIfAbsent(k, x -> new HashSet<>());
        if (s.contains(p.getUniqueId())) {
            p.sendActionBar(Component.text("你已經開過這個寶箱了（每人各一次）。", NamedTextColor.GRAY));
            return;
        }
        s.add(p.getUniqueId());
        dirty = true;
        double f = factor(b.getLocation());
        double mult = m.type.equals("island") ? 1.5 : 1.0;
        long gold = Math.round((25 + rng.nextDouble() * 20) * f * mult);
        int low = stochastic((4 + rng.nextDouble() * 4) * f * mult);
        int mid = stochastic((m.type.equals("lab") ? 1.0 : 0.6) * f * mult);
        List<ItemStack> items = new ArrayList<>();
        if (m.type.equals("lab") || m.type.equals("island") || rng.nextDouble() < 0.35) items.add(cheapStone());
        give(p, gold, low, mid, items, typeName(m.type) + "寶箱");
        p.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, b.getLocation().add(0.5, 1, 0.5), 12, 0.4, 0.3, 0.4);
    }

    private void bless(Player p, Mark m) {
        String ck = "bless:" + m.id + ":" + p.getUniqueId();
        long now = System.currentTimeMillis();
        Long until = cooldown.get(ck);
        if (until != null && until > now) {
            p.sendActionBar(Component.text("神殿的祝福還在恢復，約 " + Math.max(1, (until - now) / 60000) + " 分鐘後再來。", NamedTextColor.GRAY));
            return;
        }
        cooldown.put(ck, now + COOLDOWN_MS);
        dirty = true;
        plugin.stats().fill(p);
        p.sendMessage(Component.text(typeName(m.type) + "的祝福：血量與魔力回滿。", m.element.isEmpty() ? NamedTextColor.WHITE : Elements.color(m.element)));
        p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 30, 0.5, 0.8, 0.5, 0.2);
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_POWER_SELECT, 0.8f, 1.3f);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = false)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND || e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        Block b = e.getClickedBlock();
        String k = key(b);
        String cid = chests.get(k);
        if (cid != null) {
            e.setCancelled(true);
            Mark m = marks.get(cid);
            if (m != null) openChest(e.getPlayer(), b, m);
            return;
        }
        String aid = altars.get(k);
        if (aid != null) {
            e.setCancelled(true);
            Mark m = marks.get(aid);
            if (m != null) bless(e.getPlayer(), m);
            return;
        }
        UUID owner = barrels.get(k);
        if (owner != null) {
            e.setCancelled(true);
            Player p = e.getPlayer();
            Quest q = quests.get(p.getUniqueId());
            if (!owner.equals(p.getUniqueId()) || q == null) {
                p.sendActionBar(Component.text("這是別人委託要取回的物資。", NamedTextColor.GRAY));
                return;
            }
            q.have = q.need;
            removeBarrel(q);
            p.sendMessage(Component.text("取回物資了，回前哨站找前哨法師領賞。", NamedTextColor.AQUA));
            p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 1f, 1f);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onMage(PlayerInteractEntityEvent e) {
        Entity en = e.getRightClicked();
        String id = en.getPersistentDataContainer().get(mageKey, PersistentDataType.STRING);
        if (id == null) return;
        e.setCancelled(true);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Mark m = marks.get(id);
        if (m == null) return;
        talk(e.getPlayer(), m);
    }

    private void talk(Player p, Mark m) {
        Quest q = quests.get(p.getUniqueId());
        if (q != null && q.mark.equals(m.id)) {
            if (q.done()) {
                quests.remove(p.getUniqueId());
                cooldown.put("quest:" + m.id + ":" + p.getUniqueId(), System.currentTimeMillis() + COOLDOWN_MS);
                dirty = true;
                double f = factor(m.base);
                give(p, Math.round(40 * f), stochastic(8 * f), stochastic(0.8 * f), List.of(), "前哨委託完成");
            } else if (q.kill) {
                p.sendMessage(Component.text("前哨法師：附近的魔物還沒清完（" + q.have + "/" + q.need + "）。", NamedTextColor.AQUA));
            } else {
                p.sendMessage(Component.text("前哨法師：物資木桶在發光的地方，取回來給我。", NamedTextColor.AQUA));
            }
            return;
        }
        long now = System.currentTimeMillis();
        Long until = cooldown.get("quest:" + m.id + ":" + p.getUniqueId());
        if (until != null && until > now) {
            p.sendMessage(Component.text("前哨法師：謝謝你的幫忙，約 " + Math.max(1, (until - now) / 60000) + " 分鐘後再來看看。", NamedTextColor.AQUA));
            return;
        }
        if (q != null) {
            removeBarrel(q);
            p.sendMessage(Component.text("（你放下了另一個前哨站的委託。）", NamedTextColor.GRAY));
        }
        Quest nq = new Quest();
        nq.mark = m.id;
        if (rng.nextBoolean()) {
            Location b = barrelSpot(m.base);
            if (b != null) {
                nq.kill = false;
                nq.need = 1;
                nq.barrel = b;
                b.getBlock().setType(Material.BARREL, false);
                barrels.put(key(b), p.getUniqueId());
                quests.put(p.getUniqueId(), nq);
                p.sendMessage(Component.text("前哨法師：補給木桶掉在外面了，順著光柱找到它，打開取回來。", NamedTextColor.AQUA));
                return;
            }
        }
        nq.kill = true;
        nq.need = KILL_NEED;
        quests.put(p.getUniqueId(), nq);
        p.sendMessage(Component.text("前哨法師：附近魔物太多了，幫我清掉 " + KILL_NEED + " 隻。", NamedTextColor.AQUA));
    }

    private Location barrelSpot(Location base) {
        World w = base.getWorld();
        for (int t = 0; t < 10; t++) {
            double a = rng.nextDouble() * Math.PI * 2, d = 30 + rng.nextDouble() * 30;
            int x = (int) Math.floor(base.getX() + Math.cos(a) * d), z = (int) Math.floor(base.getZ() + Math.sin(a) * d);
            Location g = ground(w, x, z);
            if (g != null && g.getBlock().getType().isAir()) return g;
        }
        return null;
    }

    private void removeBarrel(Quest q) {
        if (q.barrel == null) return;
        String k = key(q.barrel);
        if (barrels.remove(k) != null && q.barrel.getWorld().isChunkLoaded(q.barrel.getBlockX() >> 4, q.barrel.getBlockZ() >> 4)
                && q.barrel.getBlock().getType() == Material.BARREL) q.barrel.getBlock().setType(Material.AIR, false);
        q.barrel = null;
    }

    /** 野外魔物被擊殺（WildService 呼叫）：算前哨委託。 */
    public void onWildKill(Player p, Location at) {
        Quest q = quests.get(p.getUniqueId());
        if (q == null || !q.kill || q.done()) return;
        Mark m = marks.get(q.mark);
        if (m == null || !m.base.getWorld().equals(at.getWorld()) || m.base.distance(at) > QUEST_RANGE) return;
        q.have++;
        if (q.done()) p.sendMessage(Component.text("清完了，回前哨站找前哨法師領賞。", NamedTextColor.AQUA));
        else p.sendActionBar(Component.text("前哨委託：" + q.have + "/" + q.need, NamedTextColor.AQUA));
    }

    /** 營地附近不生野怪。 */
    public boolean isSafe(Location at) {
        for (Mark m : marks.values()) {
            if (!m.type.equals("camp") || !m.base.getWorld().equals(at.getWorld())) continue;
            if (m.base.distanceSquared(at) < SAFE_RADIUS * SAFE_RADIUS) return true;
        }
        return false;
    }

    private void tick() {
        for (var en : quests.entrySet()) {
            Quest q = en.getValue();
            Player p = Bukkit.getPlayer(en.getKey());
            if (p == null || q.barrel == null || q.done() || !p.getWorld().equals(q.barrel.getWorld())) continue;
            if (p.getLocation().distanceSquared(q.barrel) > 160 * 160) continue;
            Location c = q.barrel.clone().add(0.5, 1, 0.5);
            for (int i = 0; i < 12; i++) p.spawnParticle(Particle.END_ROD, c.clone().add(0, i * 1.5, 0), 1, 0.05, 0.2, 0.05, 0);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Quest q = quests.remove(e.getPlayer().getUniqueId());
        if (q != null) removeBarrel(q);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Block b = e.getBlock();
        String k = key(b);
        if (chests.containsKey(k) || altars.containsKey(k) || barrels.containsKey(k)) {
            if (e.getPlayer().getGameMode() == org.bukkit.GameMode.CREATIVE && e.getPlayer().isOp()) {
                chests.remove(k);
                altars.remove(k);
                dirty = true;
                return;
            }
            e.setCancelled(true);
            return;
        }
        String ore = ores.remove(k);
        if (ore == null) return;
        dirty = true;
        e.setDropItems(false);
        e.setExpToDrop(0);
        Location at = b.getLocation().add(0.5, 0.5, 0.5);
        if (ore.startsWith("crystal:")) {
            String el = ore.substring(8);
            int n = 1 + (rng.nextDouble() < 0.35 ? 1 : 0);
            b.getWorld().dropItemNaturally(at, Essence.create(el, n));
            b.getWorld().spawnParticle(Particle.END_ROD, at, 10, 0.3, 0.3, 0.3, 0.05);
        } else {
            ItemStack st = cheapStone();
            if (st != null) b.getWorld().dropItemNaturally(at, st);
            b.getWorld().spawnParticle(Particle.LAVA, at, 6, 0.3, 0.3, 0.3, 0);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> { String k = key(b); return chests.containsKey(k) || altars.containsKey(k) || barrels.containsKey(k); });
    }
}
