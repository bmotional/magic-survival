package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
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
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;

import java.io.File;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 一般副本（設計書第七部分、第二批第三部分）：地圖上隨機生成的建築（古堡、孤塔、地下墓窟、聖火祭壇），
 * 右鍵入口講台開面板，選難度後整隊傳進副本世界的獨立空間。
 * 城堡類是一層一層的房間（房間池、招牌房、祝福祭壇、副本王）；聖火祭壇是塔防「守護聖火」。
 */
public class RuinService implements Listener {
    // ---- 數值（設計書【暫定】／【草稿】） ----
    static final double[] HP_MULT = {1.3, 2.0, 3.0, 4.5};
    static final double[] DMG_MULT = {1.0, 1.3, 1.7, 2.2};
    static final int[] CHANCES = {6, 5, 4, 3};
    static final int[] FLOORS = {3, 4, 5, 6};
    static final int[] WAVES = {8, 10, 12, 15};
    /** 一場約得多少（等值初階石）與初階／中階比例。 */
    static final double[] VALUE = {40, 105, 255, 500};
    static final double[][] SPLIT = {{1.0, 0.0}, {0.6, 0.4}, {0.3, 0.7}, {0.2, 0.8}};
    static final long COOLDOWN_MS = 3_600_000L;
    static final int MAX_PARTY = 4, MAX_RUNS = 8;
    static final double PARTY_RANGE = 12;

    // ---- 生成 ----
    private static final int CELL = 384;
    private static final double CHANCE = 0.40, MIN_CITY = 200, MIN_FORT = 96, MIN_GAP = 128;
    private static final long SALT_POS = 0x5255494E504F53L, SALT_ROLL = 0x5255494E524F4CL;

    static final class Building {
        String id;
        Location base;
        String type;          // castle / tower / crypt / altar
        String element = "";
        int maxDiff;
    }

    final MagicSurvivalPlugin plugin;
    final Map<String, Building> buildings = new LinkedHashMap<>();
    private final Set<String> regions = new HashSet<>();
    private final Map<String, Map<UUID, Long>> cooldown = new HashMap<>();
    private final Map<UUID, Set<String>> cleared = new HashMap<>();
    final List<RuinRun> runs = new ArrayList<>();
    /** 所有一般副本裡的怪（不受詛咒、輸出不打折）。 */
    final Set<UUID> mobs = new HashSet<>();
    private final Map<String, Integer> chosenDiff = new HashMap<>();
    private final File file;
    final Random rng = new Random();

    public RuinService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.file = new File(plugin.getDataFolder(), "ruins.yml");
        load();
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, 5L);
    }

    // ------------------------------------------------------------ 名稱

    static String typeName(String t) {
        return switch (t) {
            case "castle" -> "古堡遺跡";
            case "tower" -> "孤塔";
            case "crypt" -> "地下墓窟";
            case "altar" -> "聖火祭壇";
            default -> "遺跡";
        };
    }

    static String elName(String el) {
        return el == null || el.isEmpty() ? "無元素" : Elements.name(el);
    }

    static NamedTextColor elColor(String el) {
        return el == null || el.isEmpty() ? NamedTextColor.WHITE : Elements.color(el);
    }

    static Component t(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    // ------------------------------------------------------------ 存檔

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration c = YamlConfiguration.loadConfiguration(file);
        if (c.isConfigurationSection("buildings")) {
            for (String id : c.getConfigurationSection("buildings").getKeys(false)) {
                String k = "buildings." + id + ".";
                World w = Bukkit.getWorld(c.getString(k + "world", ""));
                if (w == null) continue;
                Building b = new Building();
                b.id = id;
                b.base = new Location(w, c.getDouble(k + "x"), c.getDouble(k + "y"), c.getDouble(k + "z"));
                b.type = c.getString(k + "type", "castle");
                b.element = c.getString(k + "element", "");
                b.maxDiff = c.getInt(k + "max", 1);
                buildings.put(id, b);
            }
        }
        regions.addAll(c.getStringList("regions"));
        if (c.isConfigurationSection("cooldown")) {
            for (String id : c.getConfigurationSection("cooldown").getKeys(false)) {
                var sec = c.getConfigurationSection("cooldown." + id);
                Map<UUID, Long> m = new HashMap<>();
                for (String u : sec.getKeys(false)) {
                    try { m.put(UUID.fromString(u), sec.getLong(u)); } catch (IllegalArgumentException ignored) { }
                }
                cooldown.put(id, m);
            }
        }
        if (c.isConfigurationSection("cleared")) {
            for (String u : c.getConfigurationSection("cleared").getKeys(false)) {
                try { cleared.put(UUID.fromString(u), new HashSet<>(c.getStringList("cleared." + u))); } catch (IllegalArgumentException ignored) { }
            }
        }
    }

    void save() {
        YamlConfiguration c = new YamlConfiguration();
        for (Building b : buildings.values()) {
            String k = "buildings." + b.id + ".";
            c.set(k + "world", b.base.getWorld().getName());
            c.set(k + "x", b.base.getX());
            c.set(k + "y", b.base.getY());
            c.set(k + "z", b.base.getZ());
            c.set(k + "type", b.type);
            c.set(k + "element", b.element);
            c.set(k + "max", b.maxDiff);
        }
        c.set("regions", new ArrayList<>(regions));
        long now = System.currentTimeMillis();
        for (var en : cooldown.entrySet()) {
            for (var e2 : en.getValue().entrySet()) {
                if (e2.getValue() > now) c.set("cooldown." + en.getKey() + "." + e2.getKey(), e2.getValue());
            }
        }
        for (var en : cleared.entrySet()) c.set("cleared." + en.getKey(), new ArrayList<>(en.getValue()));
        try {
            plugin.getDataFolder().mkdirs();
            c.save(file);
        } catch (IOException ex) {
            plugin.getLogger().warning("ruins.yml 存檔失敗：" + ex.getMessage());
        }
    }

    // ------------------------------------------------------------ 冷卻與首通

    long cooldownLeft(String bid, UUID u) {
        Map<UUID, Long> m = cooldown.get(bid);
        if (m == null) return 0;
        Long until = m.get(u);
        return until == null ? 0 : Math.max(0, until - System.currentTimeMillis());
    }

    void setCooldown(String bid, UUID u) {
        cooldown.computeIfAbsent(bid, k -> new HashMap<>()).put(u, System.currentTimeMillis() + COOLDOWN_MS);
    }

    boolean hasCleared(UUID u, String bid) {
        Set<String> s = cleared.get(u);
        return s != null && s.contains(bid);
    }

    void markCleared(UUID u, String bid) {
        cleared.computeIfAbsent(u, k -> new HashSet<>()).add(bid);
    }

    // ------------------------------------------------------------ 地圖生成

    private static boolean genWorld(World w) {
        if (w.getName().startsWith("ms_")) return false;
        return w.getEnvironment() == World.Environment.NORMAL && w.equals(Bukkit.getWorlds().get(0));
    }

    private static String regionKey(World w, int gx, int gz) {
        return w.getName() + ":" + gx + ":" + gz;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onChunkLoad(org.bukkit.event.world.ChunkLoadEvent e) {
        if (!e.isNewChunk()) return;
        World w = e.getWorld();
        if (!genWorld(w)) return;
        int cx = e.getChunk().getX(), cz = e.getChunk().getZ();
        int n = CELL / 16;
        int gx = Math.floorDiv(cx, n), gz = Math.floorDiv(cz, n);
        int[] c = FortressService.candidateChunk(w.getSeed(), gx, gz, n, SALT_POS);
        if (c[0] != cx || c[1] != cz || regions.contains(regionKey(w, gx, gz))) return;
        Bukkit.getScheduler().runTask(plugin, () -> decide(w, gx, gz));
    }

    private void decide(World w, int gx, int gz) {
        String key = regionKey(w, gx, gz);
        if (!regions.add(key)) return;
        try {
            int[] c = FortressService.candidateChunk(w.getSeed(), gx, gz, CELL / 16, SALT_POS);
            if (!w.isChunkLoaded(c[0], c[1])) { regions.remove(key); return; }
            int bx = c[0] * 16 + 8, bz = c[1] * 16 + 8;
            Location spawn = w.getSpawnLocation();
            double dist = Math.hypot(bx - spawn.getX(), bz - spawn.getZ());
            if (dist < MIN_CITY) return;
            for (Location f : plugin.fort().spots()) {
                if (f.getWorld().equals(w) && Math.hypot(f.getX() - bx, f.getZ() - bz) < MIN_FORT) return;
            }
            for (Building b : buildings.values()) {
                if (b.base.getWorld().equals(w) && Math.hypot(b.base.getX() - bx, b.base.getZ() - bz) < MIN_GAP) return;
            }
            Random r = new Random(FortressService.cellSeed(w.getSeed(), gx, gz, SALT_ROLL));
            if (r.nextDouble() >= CHANCE) return;
            double x = r.nextDouble() * 100;
            String type = x < 30 ? "castle" : x < 60 ? "tower" : x < 85 ? "crypt" : "altar";
            Location at = ground(w, bx, bz);
            if (at == null) return;
            Building b = create(at, type, mainElement(at), maxDiffFor(dist), "r" + gx + "_" + gz);
            plugin.getLogger().info("生成一般副本建築 " + b.id + "：" + typeName(type) + "【" + elName(b.element) + "】 @ " + bx + "," + at.getBlockY() + "," + bz);
        } finally {
            save();
        }
    }

    /** 所有一般副本建築的位置（地標、奇觀生成時避開）。 */
    public java.util.List<Location> bases() {
        java.util.List<Location> l = new java.util.ArrayList<>();
        for (Building b : buildings.values()) l.add(b.base);
        return l;
    }

    static int maxDiffFor(double dist) {
        return dist < 600 ? 1 : dist < 1200 ? 2 : 3;
    }

    static String mainElement(Location at) {
        String best = "";
        double bw = 0;
        for (var en : WildService.zoneOf(at).entrySet()) {
            if (en.getValue() > bw) { bw = en.getValue(); best = en.getKey(); }
        }
        return best;
    }

    /** 地面（樹幹、樹葉、草不算）；水面回傳 null。回傳的是地面上方一格。 */
    private static Location ground(World w, int x, int z) {
        int y = w.getHighestBlockYAt(x, z, org.bukkit.HeightMap.MOTION_BLOCKING_NO_LEAVES);
        Block top = w.getBlockAt(x, y, z);
        while (y > w.getMinHeight() + 1 && (Tag.LOGS.isTagged(top.getType()) || Tag.LEAVES.isTagged(top.getType())
                || (!top.getType().isSolid() && !top.isLiquid()))) top = w.getBlockAt(x, --y, z);
        if (top.isLiquid() || top.getType() == Material.ICE) return null;
        return new Location(w, x, y + 1, z);
    }

    Building create(Location at, String type, String element, int maxDiff, String id) {
        Building b = new Building();
        b.id = id;
        b.base = at.getBlock().getLocation();
        b.type = type;
        b.element = element == null ? "" : element;
        b.maxDiff = Math.max(0, Math.min(3, maxDiff));
        buildings.put(id, b);
        RuinShell.build(this, b);
        save();
        return b;
    }

    /** 講台的位置：古堡與祭壇在圍牆裡往南 3 格，孤塔與墓窟在門口外往南 4 格。 */
    static Location lectern(Building b) {
        return b.base.clone().add(0, 0, b.type.equals("tower") || b.type.equals("crypt") ? 4 : 3);
    }

    static int radius(Building b) {
        return b.type.equals("castle") ? 9 : b.type.equals("altar") ? 8 : 5;
    }

    private Building near(Location l, double extra) {
        for (Building b : buildings.values()) {
            if (!b.base.getWorld().equals(l.getWorld())) continue;
            double r = radius(b) + extra;
            if (Math.abs(l.getX() - b.base.getX()) <= r && Math.abs(l.getZ() - b.base.getZ()) <= r
                    && l.getY() >= b.base.getY() - 4 && l.getY() <= b.base.getY() + 22) return b;
        }
        return null;
    }

    // ------------------------------------------------------------ 保護與入口

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (mayBuild(e.getPlayer())) return;
        if (near(e.getBlock().getLocation(), 0.5) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (mayBuild(e.getPlayer())) return;
        if (near(e.getBlock().getLocation(), 0.5) != null) e.setCancelled(true);
    }

    // 外殼（地表的建築本體）：爆炸、水桶、點火、燃燒、流水、活塞、非玩家搬方塊也擋掉（12/13 實測後補上）
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onShellExplode(org.bukkit.event.entity.EntityExplodeEvent e) {
        e.blockList().removeIf(bl -> near(bl.getLocation(), 0.5) != null);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onShellBlockExplode(org.bukkit.event.block.BlockExplodeEvent e) {
        e.blockList().removeIf(bl -> near(bl.getLocation(), 0.5) != null);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShellBucket(org.bukkit.event.player.PlayerBucketEmptyEvent e) {
        if (mayBuild(e.getPlayer())) return;
        if (near(e.getBlock().getLocation(), 1.5) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShellBucketFill(org.bukkit.event.player.PlayerBucketFillEvent e) {
        if (mayBuild(e.getPlayer())) return;
        if (near(e.getBlock().getLocation(), 0.5) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShellIgnite(org.bukkit.event.block.BlockIgniteEvent e) {
        if (e.getPlayer() != null && mayBuild(e.getPlayer())) return;
        if (near(e.getBlock().getLocation(), 0.5) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShellBurn(org.bukkit.event.block.BlockBurnEvent e) {
        if (near(e.getBlock().getLocation(), 0.5) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShellFlow(org.bukkit.event.block.BlockFromToEvent e) {
        if (near(e.getToBlock().getLocation(), 0.5) != null) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShellPistonExtend(org.bukkit.event.block.BlockPistonExtendEvent e) {
        for (Block bl : e.getBlocks()) {
            if (near(bl.getLocation(), 0.5) != null || near(bl.getRelative(e.getDirection()).getLocation(), 0.5) != null) { e.setCancelled(true); return; }
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onShellPistonRetract(org.bukkit.event.block.BlockPistonRetractEvent e) {
        for (Block bl : e.getBlocks()) if (near(bl.getLocation(), 0.5) != null) { e.setCancelled(true); return; }
    }

    @EventHandler(ignoreCancelled = true)
    public void onShellChange(org.bukkit.event.entity.EntityChangeBlockEvent e) {
        if (e.getEntity() instanceof Player) return;
        if (near(e.getBlock().getLocation(), 0.5) != null) e.setCancelled(true);
    }

    /** 副本的怪一律不吃窒息傷害（大體型的怪生在牆邊或王座上不會卡死）。 */
    @EventHandler(ignoreCancelled = true)
    public void onMobSuffocate(org.bukkit.event.entity.EntityDamageEvent e) {
        if (e.getCause() == org.bukkit.event.entity.EntityDamageEvent.DamageCause.SUFFOCATION && owns(e.getEntity())) e.setCancelled(true);
    }

    private static boolean mayBuild(Player p) {
        return p.isOp() && p.getGameMode() == GameMode.CREATIVE;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        // 塔防的建造工具
        if ((e.getAction() == Action.RIGHT_CLICK_AIR || e.getAction() == Action.RIGHT_CLICK_BLOCK) && RuinDefense.isTool(plugin, e.getItem())) {
            RuinRun r = runOf(p);
            e.setCancelled(true);
            if (r instanceof RuinDefense d) d.openShop(p);
            return;
        }
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Block b = e.getClickedBlock();
        if (b == null) return;
        if (b.getWorld().getName().equals(CityBuilder.DUNGEON_WORLD)) {
            RuinRun r = runOf(p);
            if (r != null && r.onBlockClick(p, b)) e.setCancelled(true);
            return;
        }
        if (b.getType() != Material.LECTERN) return;
        Building bd = near(b.getLocation(), 1);
        if (bd == null) return;
        e.setCancelled(true);
        openPanel(bd, p);
    }

    // ------------------------------------------------------------ 面板（對話框）

    private static final ClickCallback.Options OPT = ClickCallback.Options.builder()
            .uses(ClickCallback.UNLIMITED_USES).lifetime(Duration.ofMinutes(10)).build();

    DialogAction act(Consumer<Player> run) {
        return DialogAction.customClick((view, aud) -> {
            if (!(aud instanceof Player pl)) return;
            try {
                run.accept(pl);
            } catch (Throwable ex) {
                pl.sendMessage(Component.text("介面錯誤：" + ex, NamedTextColor.RED));
                plugin.getLogger().log(java.util.logging.Level.WARNING, "一般副本介面錯誤", ex);
            }
        }, OPT);
    }

    ActionButton btn(String label, NamedTextColor c, String tip, int w, Consumer<Player> run) {
        return ActionButton.create(Component.text(label, c), tip == null ? null : Component.text(tip), w, act(run));
    }

    void showDialog(Player p, Component title, List<Component> lines, List<ActionButton> bs, int cols, ActionButton exit) {
        List<DialogBody> body = new ArrayList<>();
        for (Component c : lines) body.add(DialogBody.plainMessage(c, 380));
        var type = DialogType.multiAction(bs).columns(cols);
        if (exit != null) type.exitAction(exit);
        var base = DialogBase.builder(title.decoration(TextDecoration.BOLD, true))
                .canCloseWithEscape(true).pause(false).body(body);
        p.showDialog(Dialog.create(b -> b.empty().base(base.build()).type(type.build())));
    }

    static String mins(long ms) {
        long m = (ms + 59_999) / 60_000;
        return m + " 分";
    }

    /** 面板上的隊伍：隊長加上附近、沒在冷卻、沒在其他副本裡的玩家，最多 4 人。 */
    private List<Player> partyFor(Building b, Player leader, List<Component> notes) {
        List<Player> party = new ArrayList<>();
        party.add(leader);
        for (Player q : leader.getWorld().getPlayers()) {
            if (q.equals(leader) || q.getLocation().distance(leader.getLocation()) > PARTY_RANGE) continue;
            PlayerData d = plugin.data().get(q);
            if (d == null || d.element.isEmpty() || d.spirit) continue;
            long cd = cooldownLeft(b.id, q.getUniqueId());
            if (cd > 0) {
                if (notes != null) notes.add(t("　" + q.getName() + "：這棟還在冷卻（剩 " + mins(cd) + "），這次不能一起進", NamedTextColor.DARK_GRAY));
                continue;
            }
            if (runOf(q) != null || plugin.dungeon().involved(q)) continue;
            if (party.size() >= MAX_PARTY) {
                if (notes != null) notes.add(t("　" + q.getName() + "：隊伍已滿 4 人", NamedTextColor.DARK_GRAY));
                continue;
            }
            party.add(q);
        }
        return party;
    }

    void openPanel(Building b, Player p) {
        int diff = Math.min(b.maxDiff, chosenDiff.getOrDefault(b.id, Math.min(1, b.maxDiff)));
        chosenDiff.put(b.id, diff);
        boolean td = b.type.equals("altar");
        List<Component> lines = new ArrayList<>();
        lines.add(t(typeName(b.type) + "【" + elName(b.element) + "】　這裡最高能開：" + DungeonService.DIFF_NAME[b.maxDiff], elColor(b.element)));
        if (td) {
            lines.add(t("守護聖火：怪物分 " + WAVES[diff] + " 波衝向中央的聖火，最後一波是副本王。用打怪賺的火種擺圖騰與陷阱（拿著聖火工具右鍵）。", NamedTextColor.GRAY));
        } else {
            int floors = FLOORS[diff] + (b.type.equals("tower") ? 1 : 0);
            lines.add(t("一層一層往" + (b.type.equals("crypt") ? "下" : "上") + "走，共 " + floors + " 層，最後一層是副本王；每層打完可以三選一臨時祝福。", NamedTextColor.GRAY));
        }
        lines.add(t("難度：" + DungeonService.DIFF_NAME[diff] + "　每人死亡機會 " + CHANCES[diff] + "　怪物血量 ×" + fmt(HP_MULT[diff])
                + "、傷害 ×" + fmt(DMG_MULT[diff]) + "（每多一人怪物血量 +50%）", NamedTextColor.YELLOW));
        long cd = cooldownLeft(b.id, p.getUniqueId());
        List<Component> notes = new ArrayList<>();
        List<Player> party = partyFor(b, p, notes);
        StringBuilder sb = new StringBuilder("隊伍（" + (int) PARTY_RANGE + " 格內，最多 " + MAX_PARTY + " 人）：");
        for (int i = 0; i < party.size(); i++) {
            Player q = party.get(i);
            if (i > 0) sb.append("、");
            sb.append(q.getName());
            if (!hasCleared(q.getUniqueId(), b.id)) sb.append("（首通加倍）");
        }
        lines.add(t(sb.toString(), NamedTextColor.WHITE));
        lines.addAll(notes);
        if (cd > 0) lines.add(t("你這棟還在冷卻，剩 " + mins(cd) + "。每棟建築每人冷卻 1 小時（現實時間）。", NamedTextColor.RED));
        else lines.add(t("每棟建築每人冷卻 1 小時；第一次通關這棟的人這場獎勵加倍。", NamedTextColor.DARK_GRAY));
        List<ActionButton> bs = new ArrayList<>();
        for (int d = 0; d <= b.maxDiff; d++) {
            final int dd = d;
            bs.add(btn((d == diff ? "▶ " : "") + DungeonService.DIFF_NAME[d], d == diff ? NamedTextColor.GOLD : NamedTextColor.GRAY, null, 90, who -> {
                chosenDiff.put(b.id, dd);
                openPanel(b, who);
            }));
        }
        bs.add(btn("出發（" + party.size() + " 人）", cd > 0 ? NamedTextColor.DARK_GRAY : NamedTextColor.GREEN, "全隊一起傳進副本", 200, who -> {
            String err = start(b, who, chosenDiff.getOrDefault(b.id, 0));
            if (err != null) who.sendMessage(Component.text(err, NamedTextColor.RED));
        }));
        showDialog(p, Component.text(typeName(b.type), elColor(b.element)), lines, bs, Math.min(5, b.maxDiff + 1),
                btn("關閉", NamedTextColor.GRAY, null, 200, who -> { }));
    }

    static String fmt(double v) {
        return v == Math.floor(v) ? String.valueOf((int) v) : String.valueOf(v);
    }

    // ------------------------------------------------------------ 開場與進行中的副本

    String start(Building b, Player leader, int diff) {
        diff = Math.max(0, Math.min(b.maxDiff, diff));
        if (cooldownLeft(b.id, leader.getUniqueId()) > 0) return "你這棟還在冷卻，剩 " + mins(cooldownLeft(b.id, leader.getUniqueId())) + "。";
        if (runOf(leader) != null || plugin.dungeon().involved(leader)) return "你已經在副本裡了。";
        if (plugin.stats().inCombat(plugin.data().get(leader))) return "戰鬥中不能進副本。";
        List<Player> party = partyFor(b, leader, null);
        return startWith(b, party, diff);
    }

    String startWith(Building b, List<Player> party, int diff) {
        if (runs.size() >= MAX_RUNS) return "副本空間都在使用中，請稍後再試。";
        World w = plugin.cityBuilder().dungeonWorld();
        if (w == null) return "副本世界載入失敗。";
        int slot = 0;
        while (true) {
            boolean used = false;
            for (RuinRun r : runs) if (r.slot == slot) used = true;
            if (!used) break;
            slot++;
        }
        RuinRun r = b.type.equals("altar") ? new RuinDefense(this, b, diff, slot) : new RuinCastle(this, b, diff, slot);
        runs.add(r);
        try {
            r.start(party);
        } catch (Throwable ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "一般副本開始失敗", ex);
            r.finish(false, "副本建造失敗", true);
            runs.remove(r);
            return "副本建造失敗：" + ex;
        }
        save();
        return null;
    }

    RuinRun runOf(Player p) {
        for (RuinRun r : runs) if (r.member(p)) return r;
        return null;
    }

    private RuinRun runOfMob(UUID u) {
        for (RuinRun r : runs) if (r.has(u)) return r;
        return null;
    }

    private void tick() {
        for (RuinRun r : new ArrayList<>(runs)) {
            if (r.over) { runs.remove(r); continue; }
            try {
                r.tick();
            } catch (Throwable ex) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "一般副本更新錯誤", ex);
            }
        }
    }

    // ------------------------------------------------------------ 其他系統呼叫的掛鉤

    /** DamageService：玩家打中東西（元素石像、精英詞綴、副本王的弱點）。 */
    public double onHit(Player src, LivingEntity target, double amount, String element) {
        RuinRun r = runOfMob(target.getUniqueId());
        return r == null ? amount : r.onHit(src, target, amount, element == null ? "" : element);
    }

    /** 是不是一般副本的怪（輸出不受詛咒影響）。 */
    public boolean owns(Entity e) {
        return mobs.contains(e.getUniqueId());
    }

    /** CityService：玩家在副本世界死亡。 */
    public boolean handleDeath(Player p) {
        RuinRun r = runOf(p);
        return r != null && r.handleDeath(p);
    }

    /** WildService：一般副本的怪近戰打中玩家（吸血、雙精英加持）。 */
    public double onMobHit(Entity src, Player vp, double v) {
        RuinRun r = runOfMob(src.getUniqueId());
        return r == null ? v : r.onMobHit(src, vp, v);
    }

    public void shutdown() {
        for (RuinRun r : new ArrayList<>(runs)) r.finish(false, "伺服器關閉", true);
        runs.clear();
        save();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onMobDeath(EntityDeathEvent e) {
        RuinRun r = runOfMob(e.getEntity().getUniqueId());
        if (r == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        r.mobDied(e.getEntity(), e.getEntity().getKiller());
    }

    /** 巡邏中的怪、塔防的怪不會主動找玩家。 */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        if (!(e.getTarget() instanceof Player)) return;
        RuinRun r = runOfMob(e.getEntity().getUniqueId());
        if (r != null && r.passive(e.getEntity())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        RuinRun r = runOf(e.getPlayer());
        if (r != null) r.leave(e.getPlayer(), "離線");
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline() || !p.getWorld().getName().equals(CityBuilder.DUNGEON_WORLD)) return;
            if (runOf(p) != null || plugin.dungeon().involved(p)) return;
            if (p.getLocation().getX() < 90_000) return;      // 首領副本的競技場由首領副本自己處理
            plugin.city().teleportToCity(p);
            p.sendMessage(Component.text("你離線時一般副本已經結束，送你回主城。", NamedTextColor.GRAY));
        }, 20L);
    }

    @EventHandler(ignoreCancelled = true)
    public void onShopClick(InventoryClickEvent e) {
        if (e.getInventory().getHolder() instanceof RuinDefense.Shop shop) {
            e.setCancelled(true);
            if (e.getWhoClicked() instanceof Player p && e.getClickedInventory() == e.getInventory()) shop.click(p, e.getSlot());
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onShopDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof RuinDefense.Shop) e.setCancelled(true);
    }

    // ------------------------------------------------------------ 管理指令

    public String adminPlace(Player p, String type, String element) {
        if (!List.of("castle", "tower", "crypt", "altar").contains(type)) return "種類請填 castle、tower、crypt、altar。";
        String el = element == null ? mainElement(p.getLocation()) : element.equals("none") ? "" : element;
        if (!el.isEmpty() && !Elements.ALL.contains(el)) return "元素請填 fire、ice、lightning、earth、poison 或 none。";
        Location at = p.getLocation().getBlock().getLocation();
        at.add(0, 0, -4);
        Building b = create(at, type, el, 3, "a" + Long.toString(System.currentTimeMillis() % 10_000_000L, 36));
        return null == b ? "建造失敗。" : null;
    }

    public String adminStart(Player p, String type, int diff, String element) {
        Building b = null;
        for (Building x : buildings.values()) {
            if (x.type.equals(type) && x.base.getWorld().equals(p.getWorld()) && x.base.distance(p.getLocation()) < 40) { b = x; break; }
        }
        if (b == null) {
            b = new Building();
            b.id = "test_" + type;
            b.base = p.getLocation().getBlock().getLocation();
            b.type = type;
            b.maxDiff = 3;
        }
        if (element != null) b.element = element.equals("none") ? "" : element;
        if (runOf(p) != null) return "你已經在一般副本裡了。";
        cooldown.computeIfAbsent(b.id, k -> new HashMap<>()).remove(p.getUniqueId());
        List<Player> party = new ArrayList<>();
        party.add(p);
        return startWith(b, party, Math.max(0, Math.min(3, diff)));
    }

    public String adminStop() {
        if (runs.isEmpty()) return "目前沒有進行中的一般副本。";
        for (RuinRun r : new ArrayList<>(runs)) r.finish(false, "管理員中止", false);
        return null;
    }

    public void adminResetCooldown(Player p) {
        for (Map<UUID, Long> m : cooldown.values()) m.remove(p.getUniqueId());
        save();
    }

    public List<String> list() {
        List<String> out = new ArrayList<>();
        for (Building b : buildings.values()) {
            out.add(b.id + "：" + typeName(b.type) + "【" + elName(b.element) + "】最高" + DungeonService.DIFF_NAME[b.maxDiff]
                    + " @ " + b.base.getWorld().getName() + " " + b.base.getBlockX() + "," + b.base.getBlockY() + "," + b.base.getBlockZ());
        }
        out.add("進行中的一般副本：" + runs.size() + " 場");
        return out;
    }

    public boolean remove(String id) {
        Building b = buildings.remove(id);
        if (b == null) return false;
        for (Entity en : b.base.getWorld().getNearbyEntities(lectern(b), 3, 4, 3)) if (en instanceof TextDisplay) en.remove();
        save();
        return true;
    }

    // ------------------------------------------------------------ 外殼用的工具

    static void label(Building b) {
        Location at = lectern(b).clone().add(0.5, 2.3, 0.5);
        for (Entity en : at.getWorld().getNearbyEntities(at, 1.5, 2, 1.5)) if (en instanceof TextDisplay) en.remove();
        at.getWorld().spawn(at, TextDisplay.class, d -> {
            d.text(Component.text(typeName(b.type) + "【" + elName(b.element) + "】", elColor(b.element), TextDecoration.BOLD)
                    .append(Component.newline())
                    .append(Component.text("最高難度：" + DungeonService.DIFF_NAME[b.maxDiff], NamedTextColor.YELLOW))
                    .append(Component.newline())
                    .append(Component.text("右鍵講台開始", NamedTextColor.GRAY)));
            d.setBillboard(Display.Billboard.CENTER);
            d.setPersistent(true);
            d.setSeeThrough(false);
        });
    }

    static void lecternBlock(Location at) {
        Block lb = at.getBlock();
        lb.setType(Material.LECTERN, false);
        if (lb.getBlockData() instanceof Directional dir) {
            dir.setFacing(BlockFace.SOUTH);
            lb.setBlockData(dir, false);
        }
    }
}
