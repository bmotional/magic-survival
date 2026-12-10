package com.magicsurvival.ui;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.Skills;
import com.magicsurvival.core.Talents;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/** Q 技能介面與 F 天賦介面：整面自製背景的樹狀版面（箱子只負責點擊，背包三排也拿來放節點）。 */
public class GameMenus implements Listener {
    private enum Kind { SKILL, TALENT }

    private static final class Holder implements InventoryHolder {
        final Kind kind;
        final String[] ids = new String[90];
        Inventory inv;
        Holder(Kind k) { kind = k; }
        @Override public Inventory getInventory() { return inv; }
    }

    private final MagicSurvivalPlugin plugin;
    private final InventoryStash stash;

    public GameMenus(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.stash = new InventoryStash(plugin);
    }

    public void restoreStash(Player p) {
        stash.restore(p);
    }

    /** 關服時把還開著介面的玩家背包還原。 */
    public void shutdown() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.getOpenInventory().getTopInventory().getHolder() instanceof Holder) p.closeInventory();
            stash.restore(p);
        }
    }

    private static Component t(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    /** 有材質包時用自製圖示（skill_<id>），沒載入就用原版物品。 */
    private ItemStack icon(Player p, String id, Material fallback, String name, NamedTextColor c, List<Component> lore) {
        ItemStack it = item(fallback, name, c, lore);
        if (plugin.stats().usesOrb(p)) {
            ItemMeta m = it.getItemMeta();
            m.setItemModel(new org.bukkit.NamespacedKey("magicsurvival", "skill_" + id));
            it.setItemMeta(m);
        }
        return it;
    }

    private static ItemStack item(Material m, String name, NamedTextColor c, List<Component> lore) {
        ItemStack it = new ItemStack(m);
        ItemMeta meta = it.getItemMeta();
        meta.displayName(t(name, c));
        meta.lore(lore);
        it.setItemMeta(meta);
        return it;
    }

    /** 放進視窗格號（0–53 箱子，其餘是玩家背包／快捷欄）。 */
    private void put(Player p, Holder h, int raw, ItemStack it) {
        if (raw < 54) h.inv.setItem(raw, it);
        else if (raw <= 80) p.getInventory().setItem(9 + (raw - 54), it);
        else p.getInventory().setItem(raw - 81, it);
    }

    private void clearAll(Player p, Holder h) {
        h.inv.clear();
        p.getInventory().setStorageContents(new ItemStack[36]);
        java.util.Arrays.fill(h.ids, null);
    }

    private boolean begin(Player p, Holder h, TreeGui g, String title) {
        p.closeInventory();                       // 先關掉別的介面（會還原背包），再重新暫存
        if (!stash.stash(p)) {
            p.sendMessage(t("目前無法開啟介面，請稍後再試。", NamedTextColor.RED));
            return false;
        }
        h.inv = Bukkit.createInventory(h, 54, g.title(plugin.stats().usesOrb(p), title));
        return true;
    }

    private static ItemStack glow(ItemStack it, boolean on, int amount) {
        it.setAmount(Math.max(1, amount));
        if (on) {
            ItemMeta m = it.getItemMeta();
            m.setEnchantmentGlintOverride(true);
            it.setItemMeta(m);
        }
        return it;
    }

    // ------------------------------------------------------------ 技能

    public void openSkills(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        if (d.element.isEmpty()) {
            p.sendMessage(t("請先選擇元素。", NamedTextColor.RED));
            return;
        }
        Holder h = new Holder(Kind.SKILL);
        TreeGui g = TreeGui.load(plugin, "skill");
        if (!begin(p, h, g, "技能")) return;
        render(p, h);
        p.openInventory(h.inv);
    }

    private void render(Player p, Holder h) {
        PlayerData d = plugin.data().get(p);
        TreeGui g = TreeGui.load(plugin, "skill");
        clearAll(p, h);
        for (TreeGui.Node n : g.nodes) {
            int slot = n.slot();
            if (n.id().equals("root")) {
                put(p, h, slot, item(Material.BLAZE_POWDER, "元素：火", NamedTextColor.GOLD,
                        List.of(t("測試版只有火系技能", NamedTextColor.GRAY), t("左鍵解鎖／升級，右鍵裝備到技能槽", NamedTextColor.GRAY))));
                continue;
            }
            Skills.Def def = Skills.get(n.id());
            if (def == null) continue;
            int lv = d.skillLevel(def.id());
            List<Component> lore = new ArrayList<>();
            lore.add(t(def.desc(), NamedTextColor.GRAY));
            lore.add(t("冷卻 " + (int) def.cd() + " 秒　魔力 " + (int) def.mana() + "　範圍 " + def.rangeText(), NamedTextColor.DARK_AQUA));
            if (lv <= 0) {
                lore.add(t("未解鎖：左鍵花費 " + def.unlockAmount() + " 個" + PlayerData.tierName(def.unlockTier()), NamedTextColor.YELLOW));
            } else {
                lore.add(t("等級 " + lv + "／" + Skills.MAX_LEVEL + "　傷害 " + (int) Math.round(def.coef() * Skills.levelMult(lv) * 100) + "%", NamedTextColor.GREEN));
                if (lv < Skills.MAX_LEVEL) {
                    lore.add(t("左鍵升級：" + Skills.upgradeAmount(lv + 1) + " 個" + PlayerData.tierName(Skills.upgradeTier(lv + 1)), NamedTextColor.YELLOW));
                }
                lore.add(t("右鍵：裝備到技能槽", NamedTextColor.YELLOW));
            }
            h.ids[slot] = def.id();
            put(p, h, slot, lv > 0 ? glow(icon(p, def.id(), def.icon(), def.name() + "　" + lv + "／" + Skills.MAX_LEVEL, NamedTextColor.GOLD, lore), true, lv)
                    : item(Material.BARRIER, def.name() + "（未解鎖）", NamedTextColor.DARK_GRAY, lore));
        }
        String[] lab = {"上", "右", "下", "左"};
        for (int i = 0; i < 4; i++) {
            TreeGui.Node n = g.node("slot" + i);
            if (n == null) continue;
            Skills.Def def = d.slots[i].isEmpty() ? null : Skills.get(d.slots[i]);
            h.ids[n.slot()] = "slot" + i;
            String sn = "技能槽（" + lab[i] + "）：" + (def == null ? "空" : def.name());
            put(p, h, n.slot(), def == null
                    ? item(Material.GRAY_STAINED_GLASS_PANE, sn, NamedTextColor.DARK_GRAY, List.of(t("右鍵技能裝備到這裡", NamedTextColor.GRAY)))
                    : icon(p, def.id(), def.icon(), sn, NamedTextColor.GOLD, List.of(t("點擊卸下", NamedTextColor.GRAY))));
        }
        TreeGui.Node n;
        if ((n = g.node("stone_low")) != null) put(p, h, n.slot(), item(Material.LAPIS_LAZULI, "初階魔法石 " + d.stoneLow, NamedTextColor.WHITE, List.of()));
        if ((n = g.node("stone_mid")) != null) put(p, h, n.slot(), item(Material.AMETHYST_SHARD, "中階魔法石 " + d.stoneMid, NamedTextColor.AQUA, List.of()));
        if ((n = g.node("stone_high")) != null) put(p, h, n.slot(), item(Material.NETHER_STAR, "高階魔法石 " + d.stoneHigh, NamedTextColor.LIGHT_PURPLE, List.of()));
    }

    // ------------------------------------------------------------ 天賦

    public void openTalents(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        if (d.element.isEmpty()) {
            p.sendMessage(t("請先選擇元素。", NamedTextColor.RED));
            return;
        }
        Holder h = new Holder(Kind.TALENT);
        TreeGui g = TreeGui.load(plugin, "talent");
        if (!begin(p, h, g, "天賦")) return;
        renderTalents(p, h);
        p.openInventory(h.inv);
    }

    private void renderTalents(Player p, Holder h) {
        PlayerData d = plugin.data().get(p);
        TreeGui g = TreeGui.load(plugin, "talent");
        clearAll(p, h);
        for (TreeGui.Node n : g.nodes) {
            int slot = n.slot();
            if (n.id().equals("root")) {
                put(p, h, slot, item(Material.EXPERIENCE_BOTTLE, "修為：已用 " + d.talentPointsUsed() + "／" + d.xpTotal + "（上限 " + PlayerData.XP_CAP + "）",
                        NamedTextColor.GREEN, List.of(t("可用 " + d.xpAvailable() + " 點", NamedTextColor.GRAY))));
                continue;
            }
            Talents.Def def = Talents.get(n.id());
            if (def == null) continue;
            int lv = d.tl(def.id());
            h.ids[slot] = def.id();
            put(p, h, slot, glow(icon(p, def.id(), def.icon(), def.name() + "　" + lv + "／" + Talents.MAX_LEVEL,
                    lv > 0 ? NamedTextColor.GOLD : NamedTextColor.GRAY,
                    List.of(t("每級：" + def.perLevel(), NamedTextColor.GRAY), t("分類：" + def.category(), NamedTextColor.DARK_GRAY))), lv > 0, lv));
        }
        TreeGui.Node n;
        if ((n = g.node("legend")) != null) put(p, h, n.slot(), item(Material.PAPER, "操作", NamedTextColor.WHITE,
                List.of(t("左鍵：+1 級", NamedTextColor.GRAY), t("右鍵：-1 級", NamedTextColor.GRAY),
                        t("格子上的數字＝目前等級", NamedTextColor.GRAY))));
        if ((n = g.node("reset")) != null) {
            put(p, h, n.slot(), item(Material.REDSTONE_BLOCK, "重置全部天賦（測試版免費）", NamedTextColor.RED, List.of()));
            h.ids[n.slot()] = "reset";
        }
        if ((n = g.node("stats")) != null) {
            put(p, h, n.slot(), item(Material.BOOK, "目前屬性", NamedTextColor.AQUA, List.of(
                    t("生命 " + fmt(d.maxHp()) + "　魔力 " + fmt(d.maxMana()) + "（回復 " + fmt(d.manaRegen()) + "／秒）", NamedTextColor.GRAY),
                    t("平 A 傷害 " + fmt(d.baseAttack()) + "　元素傷害 ×" + fmt(d.elementMult()), NamedTextColor.GRAY),
                    t("暴擊率 " + fmt(d.critChance() * 100) + "%　暴擊傷害 ×" + fmt(d.critMult()), NamedTextColor.GRAY),
                    t("受到傷害 ×" + fmt(d.takenMult()) + "　冷卻 ×" + fmt(d.cooldownMult()), NamedTextColor.GRAY),
                    t("魔力消耗 ×" + fmt(d.manaCostMult()) + "　範圍 +" + fmt(d.rangeBonus()) + " 格　移速 +" + fmt(d.moveSpeedBonus() * 100) + "%", NamedTextColor.GRAY))));
        }
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format("%.2f", v);
    }

    // ------------------------------------------------------------ 點擊與保護

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int raw = e.getRawSlot();
        String id = raw >= 0 && raw < 90 ? h.ids[raw] : null;
        if (id == null) return;
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        boolean left = e.getClick() == ClickType.LEFT || e.getClick() == ClickType.SHIFT_LEFT;
        boolean right = e.getClick() == ClickType.RIGHT || e.getClick() == ClickType.SHIFT_RIGHT;
        if (h.kind == Kind.SKILL) {
            clickSkill(p, d, h, id, left, right);
            render(p, h);
        } else {
            clickTalent(p, d, id, left, right);
            renderTalents(p, h);
        }
        plugin.stats().sync(p, d);
    }

    @EventHandler
    public void onDrag(InventoryDragEvent e) {
        if (e.getInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getInventory().getHolder() instanceof Holder && e.getPlayer() instanceof Player p) stash.restore(p);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        stash.restore(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (e.getEntity() instanceof Player p && p.getOpenInventory().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onDropItem(PlayerDropItemEvent e) {
        if (e.getPlayer().getOpenInventory().getTopInventory().getHolder() instanceof Holder) e.setCancelled(true);
    }

    private void clickSkill(Player p, PlayerData d, Holder h, String id, boolean left, boolean right) {
        if (id.startsWith("slot")) {
            d.slots[Integer.parseInt(id.substring(4))] = "";
            return;
        }
        Skills.Def def = Skills.get(id);
        if (def == null) return;
        int lv = d.skillLevel(id);
        if (left) {
            String tier;
            int amt;
            if (lv <= 0) {
                tier = def.unlockTier();
                amt = def.unlockAmount();
            } else if (lv >= Skills.MAX_LEVEL) {
                return;
            } else {
                tier = Skills.upgradeTier(lv + 1);
                amt = Skills.upgradeAmount(lv + 1);
            }
            if (d.stones(tier) < amt) {
                p.sendMessage(t("需要 " + amt + " 個" + PlayerData.tierName(tier) + "，目前只有 " + d.stones(tier), NamedTextColor.RED));
                return;
            }
            d.addStones(tier, -amt);
            d.skills.put(id, lv + 1);
            p.sendMessage(t(def.name() + " " + (lv <= 0 ? "解鎖！" : "升到 " + (lv + 1) + " 級"), NamedTextColor.GREEN));
        } else if (right && lv > 0) {
            for (int i = 0; i < 4; i++) if (d.slots[i].equals(id)) d.slots[i] = "";
            for (int i = 0; i < 4; i++) {
                if (d.slots[i].isEmpty()) {
                    d.slots[i] = id;
                    return;
                }
            }
            p.sendMessage(t("四個技能槽都滿了，先點下方的槽卸下一個。", NamedTextColor.RED));
        }
    }

    private void clickTalent(Player p, PlayerData d, String id, boolean left, boolean right) {
        if (id.equals("reset")) {
            d.talents.clear();
            d.xpSpent = 0;
            return;
        }
        int lv = d.tl(id);
        if (left) {
            if (lv >= Talents.MAX_LEVEL) return;
            if (d.xpAvailable() <= 0) {
                p.sendMessage(t("修為點數不足。", NamedTextColor.RED));
                return;
            }
            d.talents.put(id, lv + 1);
        } else if (right && lv > 0) {
            if (lv == 1) d.talents.remove(id);
            else d.talents.put(id, lv - 1);
        }
        d.xpSpent = d.talentPointsUsed();
    }
}
