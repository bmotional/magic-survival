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
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.ArrayList;
import java.util.List;

/** Q 技能介面與 F 天賦介面（測試版用 9×6 箱子，之後換成貼圖版面）。 */
public class GameMenus implements Listener {
    private enum Kind { SKILL, TALENT }

    private static final class Holder implements InventoryHolder {
        final Kind kind;
        final String[] ids = new String[54];
        Inventory inv;
        Holder(Kind k) { kind = k; }
        @Override public Inventory getInventory() { return inv; }
    }

    private final MagicSurvivalPlugin plugin;

    public GameMenus(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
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

    // ------------------------------------------------------------ 技能

    public void openSkills(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        if (d.element.isEmpty()) {
            p.sendMessage(t("請先選擇元素。", NamedTextColor.RED));
            return;
        }
        Holder h = new Holder(Kind.SKILL);
        h.inv = Bukkit.createInventory(h, 54, Component.text("技能（左鍵解鎖／升級，右鍵裝備）"));
        render(p, h);
        p.openInventory(h.inv);
    }

    private void render(Player p, Holder h) {
        PlayerData d = plugin.data().get(p);
        Inventory inv = h.inv;
        inv.clear();
        java.util.Arrays.fill(h.ids, null);
        inv.setItem(0, item(Material.BLAZE_POWDER, "元素：火", NamedTextColor.GOLD, List.of(t("測試版只有火系技能", NamedTextColor.GRAY))));
        inv.setItem(2, item(Material.LAPIS_LAZULI, "初階魔法石 " + d.stoneLow, NamedTextColor.WHITE, List.of()));
        inv.setItem(3, item(Material.AMETHYST_SHARD, "中階魔法石 " + d.stoneMid, NamedTextColor.AQUA, List.of()));
        inv.setItem(4, item(Material.NETHER_STAR, "高階魔法石 " + d.stoneHigh, NamedTextColor.LIGHT_PURPLE, List.of()));
        int slot = 9;
        for (Skills.Def def : Skills.all(d.element)) {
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
            inv.setItem(slot, lv > 0 ? icon(p, def.id(), def.icon(), def.name(), NamedTextColor.GOLD, lore)
                    : item(Material.BARRIER, def.name() + "（未解鎖）", NamedTextColor.DARK_GRAY, lore));
            slot++;
        }
        String[] lab = {"上", "右", "下", "左"};
        int[] sp = {46, 48, 50, 52};
        for (int i = 0; i < 4; i++) {
            Skills.Def def = d.slots[i].isEmpty() ? null : Skills.get(d.slots[i]);
            h.ids[sp[i]] = "slot" + i;
            String sn = "技能槽（" + lab[i] + "）：" + (def == null ? "空" : def.name());
            inv.setItem(sp[i], def == null
                    ? item(Material.GRAY_STAINED_GLASS_PANE, sn, NamedTextColor.DARK_GRAY, List.of(t("點擊卸下", NamedTextColor.GRAY)))
                    : icon(p, def.id(), def.icon(), sn, NamedTextColor.GOLD, List.of(t("點擊卸下", NamedTextColor.GRAY))));
        }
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
        h.inv = Bukkit.createInventory(h, 54, g.title(plugin.stats().usesOrb(p), "天賦（左鍵 +1，右鍵 -1）"));
        renderTalents(p, h);
        p.openInventory(h.inv);
    }

    private void renderTalents(Player p, Holder h) {
        PlayerData d = plugin.data().get(p);
        Inventory inv = h.inv;
        TreeGui g = TreeGui.load(plugin, "talent");
        inv.clear();
        java.util.Arrays.fill(h.ids, null);
        for (TreeGui.Node n : g.nodes) {
            int slot = n.slot();
            if (n.id().equals("root")) {
                inv.setItem(slot, item(Material.EXPERIENCE_BOTTLE, "修為：已用 " + d.talentPointsUsed() + "／" + d.xpTotal + "（上限 " + PlayerData.XP_CAP + "）",
                        NamedTextColor.GREEN, List.of(t("可用 " + d.xpAvailable() + " 點", NamedTextColor.GRAY))));
                continue;
            }
            Talents.Def def = Talents.get(n.id());
            if (def == null) continue;
            int lv = d.tl(def.id());
            h.ids[slot] = def.id();
            ItemStack it = icon(p, def.id(), def.icon(), def.name() + "　" + lv + "／" + Talents.MAX_LEVEL,
                    lv > 0 ? NamedTextColor.GOLD : NamedTextColor.GRAY,
                    List.of(t("每級：" + def.perLevel(), NamedTextColor.GRAY), t("分類：" + def.category(), NamedTextColor.DARK_GRAY)));
            it.setAmount(Math.max(1, lv));
            if (lv > 0) {
                ItemMeta m = it.getItemMeta();
                m.setEnchantmentGlintOverride(true);
                it.setItemMeta(m);
            }
            inv.setItem(slot, it);
        }
        TreeGui.Node legend = g.node("legend");
        if (legend != null) inv.setItem(legend.slot(), item(Material.PAPER, "操作", NamedTextColor.WHITE,
                List.of(t("左鍵：+1 級", NamedTextColor.GRAY), t("右鍵：-1 級", NamedTextColor.GRAY),
                        t("格子上的數字＝目前等級", NamedTextColor.GRAY))));
        TreeGui.Node reset = g.node("reset");
        if (reset != null) {
            inv.setItem(reset.slot(), item(Material.REDSTONE_BLOCK, "重置全部天賦（測試版免費）", NamedTextColor.RED, List.of()));
            h.ids[reset.slot()] = "reset";
        }
    }

    // ------------------------------------------------------------ 點擊

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getInventory().getHolder() instanceof Holder h)) return;
        e.setCancelled(true);
        if (!(e.getWhoClicked() instanceof Player p)) return;
        if (e.getClickedInventory() != e.getInventory()) return;
        String id = e.getSlot() >= 0 && e.getSlot() < 54 ? h.ids[e.getSlot()] : null;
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
