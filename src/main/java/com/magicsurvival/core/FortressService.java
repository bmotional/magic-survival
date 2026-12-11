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
        f.boss = DungeonService.SUPPORTED.contains(boss.toLowerCase()) ? boss.toLowerCase() : "troll";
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
        var b = BossRegistry.find(f.boss);
        return b == null ? "白" : b.tier();
    }

    private List<Component> infoLines(Fort f) {
        String el = Elements.ofBoss(f.boss);
        List<Component> lines = new ArrayList<>();
        lines.add(t("首領：" + name(f) + "【" + Elements.name(el) + "】　階級：" + bossTier(f), Elements.color(el)));
        lines.add(t("難度：" + DungeonService.DIFF_NAME[f.difficulty] + "　每人死亡機會：" + (6 - f.difficulty)
                + "　首領血量每多一人 +50%", NamedTextColor.GRAY));
        lines.add(t("隊伍（" + f.party.size() + "／" + MAX_PARTY + "）", NamedTextColor.YELLOW));
        for (UUID u : f.party) {
            Player m = Bukkit.getPlayer(u);
            String nm = m == null ? "（離線）" : m.getName();
            if (u.equals(f.leader)) lines.add(t("　★ " + nm + "（隊長）", NamedTextColor.GOLD));
            else if (f.ready.contains(u)) lines.add(t("　✔ " + nm + "　已準備", NamedTextColor.GREEN));
            else lines.add(t("　✘ " + nm + "　尚未準備", NamedTextColor.RED));
        }
        return lines;
    }

    /** 隊長的面板。 */
    private void openPanel(Fort f, Player p) {
        if (!forts.containsKey(f.id) || f.started || !p.getUniqueId().equals(f.leader)) return;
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
        if (!forts.containsKey(f.id) || f.started || !f.party.contains(p.getUniqueId())) return;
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
        p.sendMessage(Component.text("你加入了隊伍。", NamedTextColor.GREEN));
        notifyLeader(f, Component.text(p.getName() + " 加入了隊伍。", NamedTextColor.GREEN));
        openMember(f, p);
    }

    private void toggleReady(Fort f, Player p) {
        if (!forts.containsKey(f.id) || f.started || !f.party.contains(p.getUniqueId()) || p.getUniqueId().equals(f.leader)) {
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
