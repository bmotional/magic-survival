package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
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

    private static final class Holder implements InventoryHolder {
        final Fort fort;
        Inventory inv;
        Holder(Fort f) { fort = f; }
        @Override public Inventory getInventory() { return inv; }
    }

    private final MagicSurvivalPlugin plugin;
    private final Map<String, Fort> forts = new LinkedHashMap<>();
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
            forts.put(id, f);
        }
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
        }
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
        World w = at.getWorld();
        int cx = at.getBlockX(), cy = at.getBlockY() - 1, cz = at.getBlockZ();
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                w.getBlockAt(cx + x, cy, cz + z).setType(Material.STONE_BRICKS, false);
                for (int h = 1; h <= 5; h++) w.getBlockAt(cx + x, cy + h, cz + z).setType(Material.AIR, false);
                boolean edge = Math.abs(x) == 4 || Math.abs(z) == 4;
                boolean corner = Math.abs(x) == 4 && Math.abs(z) == 4;
                if (edge) {
                    for (int h = 1; h <= 4; h++) {
                        w.getBlockAt(cx + x, cy + h, cz + z).setType(corner ? Material.STRIPPED_SPRUCE_LOG : Material.SPRUCE_PLANKS, false);
                    }
                }
                w.getBlockAt(cx + x, cy + 5, cz + z).setType(Material.SPRUCE_SLAB, false);
            }
        }
        // 門（南側，z+4）與窗
        for (int h = 1; h <= 2; h++) w.getBlockAt(cx, cy + h, cz + 4).setType(Material.AIR, false);
        w.getBlockAt(cx - 2, cy + 2, cz + 4).setType(Material.GLASS_PANE, false);
        w.getBlockAt(cx + 2, cy + 2, cz + 4).setType(Material.GLASS_PANE, false);
        w.getBlockAt(cx - 4, cy + 2, cz).setType(Material.GLASS_PANE, false);
        w.getBlockAt(cx + 4, cy + 2, cz).setType(Material.GLASS_PANE, false);
        // 燈與機關（講台）
        for (int[] l : new int[][]{{-3, -3}, {3, -3}, {-3, 3}, {3, 3}}) {
            w.getBlockAt(cx + l[0], cy + 4, cz + l[1]).setType(Material.LANTERN, false);
            w.getBlockAt(cx + l[0], cy + 4, cz + l[1]).setBlockData(Material.LANTERN.createBlockData("[hanging=false]"), false);
        }
        Block lectern = w.getBlockAt(cx, cy + 1, cz - 2);
        lectern.setType(Material.LECTERN, false);
        if (lectern.getBlockData() instanceof Directional d) {
            d.setFacing(BlockFace.SOUTH);
            lectern.setBlockData(d, false);
        }
        w.getBlockAt(cx - 3, cy + 1, cz - 3).setType(Material.BARREL, false);
        w.getBlockAt(cx + 3, cy + 1, cz - 3).setType(Material.CAMPFIRE, false);
        String id = "f" + (System.currentTimeMillis() % 100000000L);
        Fort f = new Fort();
        f.id = id;
        f.boss = boss.equals("minotaur") ? "minotaur" : "troll";
        f.base = new Location(w, cx + 0.5, cy + 1, cz + 0.5);
        forts.put(id, f);
        save();
        label(f);
        return id;
    }

    private void label(Fort f) {
        Location l = f.base.clone().add(0, 2.6, -1.5);
        TextDisplay td = f.base.getWorld().spawn(l, TextDisplay.class, e -> {
            e.text(Component.text(name(f) + "要塞（" + Elements.name(Elements.ofBoss(f.boss)) + "）\n右鍵講台開啟面板", NamedTextColor.GOLD));
            e.setBillboard(Display.Billboard.CENTER);
            e.setPersistent(true);
            e.addScoreboardTag("ms_fort_label_" + f.id);
        });
    }

    private static String name(Fort f) {
        return f.boss.equals("minotaur") ? "彌諾陶洛斯" : "巨魔";
    }

    private void removeLabel(Fort f) {
        for (var e : f.base.getWorld().getNearbyEntities(f.base, 6, 6, 6)) {
            if (e.getScoreboardTags().contains("ms_fort_label_" + f.id)) e.remove();
        }
    }

    /** 副本結束：木屋變一般建築——移除安全區、機關與標示。 */
    public void consume(String id) {
        Fort f = forts.remove(id);
        if (f == null) return;
        removeLabel(f);
        Block lec = f.base.getWorld().getBlockAt(f.base.getBlockX(), f.base.getBlockY(), f.base.getBlockZ() - 2);
        if (lec.getType() == Material.LECTERN) lec.setType(Material.AIR);
        save();
    }

    public List<String> list() {
        List<String> out = new ArrayList<>();
        for (Fort f : forts.values()) {
            out.add(f.id + "（" + f.base.getBlockX() + "," + f.base.getBlockY() + "," + f.base.getBlockZ() + "）");
        }
        return out;
    }

    public boolean remove(String id) {
        if (!forts.containsKey(id)) return false;
        consume(id);
        return true;
    }

    // ------------------------------------------------------------ 安全區

    private Fort zone(Location l) {
        if (l == null || l.getWorld() == null) return null;
        for (Fort f : forts.values()) {
            if (!f.base.getWorld().equals(l.getWorld())) continue;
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
        open(f, p);
    }

    private static Component t(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private static ItemStack item(Material m, String name, NamedTextColor c, String... lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(t(name, c));
        List<Component> ls = new ArrayList<>();
        for (String s : lore) ls.add(t(s, NamedTextColor.GRAY));
        meta.lore(ls);
        it.setItemMeta(meta);
        return it;
    }

    private void open(Fort f, Player p) {
        Holder h = new Holder(f);
        h.inv = Bukkit.createInventory(h, 27, Component.text(name(f) + "要塞"));
        render(h);
        p.openInventory(h.inv);
    }

    private void render(Holder h) {
        Fort f = h.fort;
        Inventory inv = h.inv;
        inv.clear();
        inv.setItem(4, item(Material.IRON_BLOCK,
                "要塞：" + name(f), NamedTextColor.GOLD, "首領階級：" + (f.boss.equals("minotaur") ? "紅" : "白") + "　元素：" + Elements.name(Elements.ofBoss(f.boss)), "難度：" + DungeonService.DIFF_NAME[f.difficulty], "全隊共用死亡機會：" + (6 - f.difficulty),
                "首領血量每多一人 +50%"));
        int slot = 10;
        for (UUID u : f.party) {
            Player m = Bukkit.getPlayer(u);
            boolean lead = u.equals(f.leader);
            boolean rd = f.ready.contains(u);
            inv.setItem(slot++, item(Material.PLAYER_HEAD, m == null ? "（離線）" : m.getName(),
                    lead ? NamedTextColor.GOLD : NamedTextColor.WHITE, lead ? "隊長" : "隊員", lead ? "" : (rd ? "已準備" : "尚未準備")));
        }
        while (slot < 10 + MAX_PARTY) inv.setItem(slot++, item(Material.GRAY_STAINED_GLASS_PANE, "空位", NamedTextColor.DARK_GRAY));
        inv.setItem(18, item(Material.PAPER, "邀請附近玩家", NamedTextColor.AQUA, "對 20 格內、不在副本與隊伍中的玩家",
                "發出邀請（60 秒內有效）"));
        boolean confirming = System.currentTimeMillis() < f.confirmUntil;
        inv.setItem(22, confirming
                ? item(Material.RED_CONCRETE, "再按一次確認出發", NamedTextColor.RED, "失敗將永久消耗這個要塞")
                : item(Material.LIME_CONCRETE, "出發", NamedTextColor.GREEN, "全員需在入口 20 格內", "出發後入口立即失效"));
        inv.setItem(20, item(Material.COMPARATOR, "難度：" + DungeonService.DIFF_NAME[f.difficulty], NamedTextColor.YELLOW,
                "點擊切換（簡單／中等／困難／夢魘）", "死亡機會 " + (6 - f.difficulty) + "，首領血量 ×" + new double[]{1.0, 1.3, 1.7, 2.2}[f.difficulty]));
        inv.setItem(26, item(Material.BARRIER, "關閉並解除鎖定", NamedTextColor.RED));
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getInventory()) return;
        Fort f = h.fort;
        if (!p.getUniqueId().equals(f.leader)) return;
        f.lockUntil = System.currentTimeMillis() + LOCK_IDLE_MS;
        switch (e.getSlot()) {
            case 18 -> invite(f, p);
            case 20 -> {
                f.difficulty = (f.difficulty + 1) % 4;
                f.confirmUntil = 0;
            }
            case 22 -> start(f, p);
            case 26 -> {
                release(f);
                p.closeInventory();
                return;
            }
            default -> { return; }
        }
        render(h);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(org.bukkit.event.inventory.InventoryCloseEvent e) {
        // 關掉面板不解鎖（隊伍與邀請保留，閒置逾時自動解鎖）
    }

    private void release(Fort f) {
        f.leader = null;
        f.party.clear();
        f.ready.clear();
        f.confirmUntil = 0;
    }

    private void invite(Fort f, Player leader) {
        int n = 0;
        for (Player q : f.base.getWorld().getPlayers()) {
            if (f.party.contains(q.getUniqueId())) continue;
            if (q.getLocation().distance(f.base) > START_RANGE) continue;
            if (plugin.dungeon().isInside(q) || inAnyParty(q)) continue;
            n++;
            Component accept = Component.text("[接受]", NamedTextColor.GREEN, TextDecoration.BOLD)
                    .clickEvent(ClickEvent.callback(aud -> {
                        if (!(aud instanceof Player pl)) return;
                        join(f, pl);
                    }, ClickCallback.Options.builder().uses(1).lifetime(Duration.ofSeconds(60)).build()));
            q.sendMessage(Component.text(leader.getName() + " 邀請你攻堅" + name(f) + "要塞。", NamedTextColor.GOLD)
                    .append(Component.text(" ")).append(accept).append(Component.text("（60 秒內有效）", NamedTextColor.GRAY)));
        }
        leader.sendMessage(Component.text(n == 0 ? "附近沒有可邀請的玩家。" : "已邀請 " + n + " 位玩家。", NamedTextColor.YELLOW));
    }

    private boolean inAnyParty(Player q) {
        for (Fort f : forts.values()) if (f.party.contains(q.getUniqueId())) return true;
        return false;
    }

    private void join(Fort f, Player p) {
        if (!forts.containsKey(f.id) || f.started || f.leader == null) {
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
        p.sendMessage(Component.text("你加入了隊伍。準備好了就按：", NamedTextColor.GREEN)
                .append(Component.text("[準備]", NamedTextColor.AQUA, TextDecoration.BOLD)
                        .clickEvent(ClickEvent.callback(aud -> {
                            if (aud instanceof Player pl) toggleReady(f, pl);
                        }, ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).lifetime(Duration.ofMinutes(10)).build())))
                .append(Component.text("（再按一次取消）", NamedTextColor.GRAY)));
        Player leader = Bukkit.getPlayer(f.leader);
        if (leader != null) {
            leader.sendMessage(Component.text(p.getName() + " 加入了隊伍。", NamedTextColor.GREEN));
            if (leader.getOpenInventory().getTopInventory().getHolder() instanceof Holder h && h.fort == f) render(h);
        }
    }

    private void toggleReady(Fort f, Player p) {
        if (!forts.containsKey(f.id) || f.started || !f.party.contains(p.getUniqueId()) || p.getUniqueId().equals(f.leader)) {
            p.sendMessage(Component.text("現在不能準備。", NamedTextColor.RED));
            return;
        }
        boolean now = f.ready.add(p.getUniqueId());
        if (!now) f.ready.remove(p.getUniqueId());
        p.sendMessage(Component.text(now ? "你已準備。" : "你取消了準備。", now ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
        Player leader = f.leader == null ? null : Bukkit.getPlayer(f.leader);
        if (leader != null) {
            leader.sendMessage(Component.text(p.getName() + (now ? " 準備好了。" : " 取消了準備。"), now ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
            if (leader.getOpenInventory().getTopInventory().getHolder() instanceof Holder h && h.fort == f) render(h);
        }
    }

    private void start(Fort f, Player leader) {
        // 有隊員還沒按「準備」就不能出發（單人直接出發）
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
            if (m.getLocation().distance(f.base) > START_RANGE || !m.getWorld().equals(f.base.getWorld())) {
                leader.sendMessage(Component.text(m.getName() + " 離入口超過 20 格，無法出發。", NamedTextColor.RED));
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
        leader.closeInventory();
    }
}
