package com.magicsurvival.ui;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.Skills;
import com.magicsurvival.core.Talents;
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
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

/**
 * Q 技能介面與 F 天賦介面：原版「對話框」，沒有物品格、不碰玩家背包（跟選元素同一套）。
 * 天賦：主頁六大分類 → 分類頁加點；技能：主頁技能列表 → 技能頁升級／裝備。
 * 點完會重開一個新的對話框以更新內容。
 */
public class GameMenus implements Listener {
    private static final ClickCallback.Options OPT = ClickCallback.Options.builder()
            .uses(ClickCallback.UNLIMITED_USES).lifetime(Duration.ofMinutes(30)).build();

    /** 字型圖示順序，必須和 tools/gen_dialog_art.py 的 ICON_IDS 一致。 */
    private static final List<String> ICON_IDS = List.of("ember_pillar", "blast", "meteor", "meteor_shower", "fire_dash", "detonate",
            "spell_mastery", "element_boost", "crit_rate", "crit_damage", "vitality", "guard",
            "cooldown", "mana_cap", "mana_regen", "mana_save", "range", "move_speed");
    private static final net.kyori.adventure.key.Key ICON_FONT = net.kyori.adventure.key.Key.key("magicsurvival", "icons");

    /** 技能樹的三條線（由上到下）；連線只是視覺。 */
    private static final String[][] SKILL_LINES = {{"ember_pillar", "blast"}, {"fire_dash", "detonate"}, {"meteor", "meteor_shower"}};

    private final MagicSurvivalPlugin plugin;
    private final InventoryStash legacy;

    public GameMenus(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.legacy = new InventoryStash(plugin);
    }

    /** 舊版箱子介面殘留的背包暫存檔：進入時還原。 */
    public void restoreStash(Player p) {
        legacy.restore(p);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        legacy.restore(e.getPlayer());
    }

    public void shutdown() {}

    // ------------------------------------------------------------ 共用

    private static Component t(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private DialogAction act(Player p, Consumer<Player> run) {
        return DialogAction.customClick((view, audience) -> {
            if (!(audience instanceof Player who)) return;
            try {
                run.accept(who);
            } catch (Throwable ex) {
                report(who, ex);
            }
        }, OPT);
    }

    /** 介面出錯時直接在聊天欄顯示原因並寫進後台，方便回報。 */
    private void report(Player who, Throwable ex) {
        who.sendMessage(Component.text("介面錯誤：" + ex, NamedTextColor.RED));
        plugin.getLogger().log(java.util.logging.Level.WARNING, "介面錯誤", ex);
    }

    private ActionButton btn(Player p, String label, NamedTextColor color, String tip, int width, Consumer<Player> run) {
        return btn(p, Component.text(label, color), tip, width, run);
    }

    private ActionButton btn(Player p, Component label, String tip, int width, Consumer<Player> run) {
        return ActionButton.create(label, tip == null ? null : Component.text(tip), width, act(p, run));
    }

    /** 有載入材質包時回傳圖示字元加一個空格，否則回傳空字串。 */
    private Component ico(Player p, String id) {
        int i = ICON_IDS.indexOf(id);
        if (i < 0 || !plugin.stats().usesOrb(p)) return Component.empty();
        return Component.text(Character.toString(0xE900 + i)).font(ICON_FONT).color(NamedTextColor.WHITE)
                .shadowColor(net.kyori.adventure.text.format.ShadowColor.none());
    }

    /** 圖示＋名稱。文字必須和圖示分開成兩個同層元件，否則會繼承圖示字型而變成方框。 */
    private Component withIcon(Player p, String id, Component label) {
        Component ic = ico(p, id);
        if (ic.equals(Component.empty())) return label;
        return Component.text().append(ic).append(Component.text(" ")).append(label).build();
    }

    private Component banner(Player p) {
        if (!plugin.stats().usesOrb(p)) return Component.empty();
        return Component.text(Character.toString(0xE9F0)).font(ICON_FONT).color(NamedTextColor.WHITE)
                .shadowColor(net.kyori.adventure.text.format.ShadowColor.none());
    }

    private static String fmt(double v) {
        return v == Math.rint(v) ? String.valueOf((long) v) : String.format("%.2f", v);
    }

    private void show(Player p, Component title, List<Component> lines, List<ActionButton> buttons, int columns, ActionButton exit) {
        List<DialogBody> body = new ArrayList<>();
        Component bn = banner(p);
        if (!bn.equals(Component.empty())) body.add(DialogBody.plainMessage(bn, 420));
        for (Component c : lines) body.add(DialogBody.plainMessage(c, 420));
        var type = DialogType.multiAction(buttons).columns(columns);
        if (exit != null) type.exitAction(exit);
        Dialog dialog;
        try {
            dialog = Dialog.create(b -> b.empty()
                    .base(DialogBase.builder(title.decoration(TextDecoration.BOLD, true))
                            .canCloseWithEscape(true)
                            .pause(false)
                            .afterAction(DialogBase.DialogAfterAction.NONE)
                            .body(body).build())
                    .type(type.build()));
        } catch (Throwable ex) {
            report(p, ex);
            return;
        }
        try {
            p.showDialog(dialog);
        } catch (Throwable ex) {
            report(p, ex);
        }
    }

    private boolean ready(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return false;
        if (d.element.isEmpty()) {
            p.sendMessage(t("請先選擇元素。", NamedTextColor.RED));
            return false;
        }
        return true;
    }

    // ------------------------------------------------------------ 天賦

    private Component talentPicture(PlayerData d, String selected) {
        List<List<TreePicture.Cell>> cols = new ArrayList<>();
        for (String cat : Talents.CATEGORIES) {
            List<TreePicture.Cell> col = new ArrayList<>();
            for (Talents.Def def : Talents.inCategory(cat)) {
                int lv = d.tl(def.id());
                boolean open = Talents.unlocked(d, def.id());
                col.add(new TreePicture.Cell(def.id(), TreePicture.variant(lv, open), open));
            }
            cols.add(col);
        }
        return TreePicture.build(cols, selected);
    }

    private String talentHeader(PlayerData d) {
        return "修為　可用 " + d.xpAvailable() + " 點　已用 " + d.talentPointsUsed() + "／" + d.xpTotal + "（上限 " + PlayerData.XP_CAP + "）";
    }

    public void openTalents(Player p) {
        if (!ready(p)) return;
        PlayerData d = plugin.data().get(p);
        boolean pack = plugin.stats().usesOrb(p);
        List<Component> lines = new ArrayList<>();
        lines.add(t(talentHeader(d), NamedTextColor.GREEN));
        if (pack) lines.add(talentPicture(d, null));
        lines.add(t("生命 " + fmt(d.maxHp()) + "　魔力 " + fmt(d.maxMana()) + "（每秒 " + fmt(d.manaRegen()) + "）　平 A " + fmt(d.baseAttack())
                + "　元素 ×" + fmt(d.elementMult()) + "　暴擊 " + fmt(d.critChance() * 100) + "% ×" + fmt(d.critMult()), NamedTextColor.GRAY));
        lines.add(t("受傷 ×" + fmt(d.takenMult()) + "　冷卻 ×" + fmt(d.cooldownMult()) + "　耗魔 ×" + fmt(d.manaCostMult())
                + "　範圍 +" + fmt(d.rangeBonus()) + "　移速 +" + fmt(d.moveSpeedBonus() * 100) + "%", NamedTextColor.GRAY));
        List<ActionButton> bs = new ArrayList<>();
        for (String cat : Talents.CATEGORIES) {
            int used = 0;
            for (Talents.Def def : Talents.inCategory(cat)) used += d.tl(def.id());
            final String c = cat;
            bs.add(btn(p, cat + "　" + used + " 點", used > 0 ? NamedTextColor.GOLD : NamedTextColor.WHITE,
                    "進入「" + cat + "」加點", 150, who -> openTalentCategory(who, c)));
        }
        bs.add(btn(p, "重置全部天賦（測試版免費）", NamedTextColor.RED, "退回所有已加的點數", 150, who -> {
            PlayerData dd = plugin.data().get(who);
            if (dd == null) return;
            dd.talents.clear();
            dd.xpSpent = 0;
            plugin.stats().sync(who, dd);
            openTalents(who);
        }));
        show(p, Component.text("天賦樹", NamedTextColor.GOLD), lines, bs, 3, null);
    }

    private void openTalentCategory(Player p, String cat) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        boolean pack = plugin.stats().usesOrb(p);
        List<Component> lines = new ArrayList<>();
        lines.add(t(talentHeader(d), NamedTextColor.GREEN));
        lines.add(t("【" + cat + "】", NamedTextColor.YELLOW));
        List<ActionButton> bs = new ArrayList<>();
        for (Talents.Def def : Talents.inCategory(cat)) {
            int lv = d.tl(def.id());
            boolean open = Talents.unlocked(d, def.id());
            final String id = def.id();
            String text = (open ? (lv >= Talents.MAX_LEVEL ? "★ " : "＋ ") : "✖ ") + def.name() + "　" + lv + "／" + Talents.MAX_LEVEL
                    + (open ? "　" + def.perLevel() + "／級"
                            : "　需本分支較低層投入 " + Talents.need(def.id()) + " 點（目前 " + Talents.pointsBelow(d, def.id()) + "）");
            bs.add(btn(p, withIcon(p, def.id(), Component.text(text,
                            !open ? NamedTextColor.RED : lv >= Talents.MAX_LEVEL ? NamedTextColor.YELLOW : lv > 0 ? NamedTextColor.GOLD : NamedTextColor.WHITE)),
                    "每級：" + def.perLevel(), 340, who -> {
                        PlayerData dd = plugin.data().get(who);
                        if (dd == null) return;
                        int cur = dd.tl(id);
                        if (!Talents.unlocked(dd, id)) who.sendMessage(t("要先在本分支較低層投入 " + Talents.need(id) + " 點。", NamedTextColor.RED));
                        else if (cur >= Talents.MAX_LEVEL) who.sendMessage(t("已經是最高等級。", NamedTextColor.GRAY));
                        else if (dd.xpAvailable() <= 0) who.sendMessage(t("修為點數不足。", NamedTextColor.RED));
                        else {
                            dd.talents.put(id, cur + 1);
                            dd.xpSpent = dd.talentPointsUsed();
                            who.playSound(who.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 0.8f, 1.3f);
                            plugin.stats().sync(who, dd);
                        }
                        openTalentCategory(who, cat);
                    }));
            bs.add(btn(p, "－ 退一級", NamedTextColor.GRAY, null, 90, who -> {
                PlayerData dd = plugin.data().get(who);
                if (dd == null) return;
                int cur = dd.tl(id);
                if (cur <= 0) {
                    openTalentCategory(who, cat);
                    return;
                }
                dd.talents.put(id, cur - 1);                    // 先試退，若讓高層失去解鎖資格就還原
                String blocker = null;
                for (Talents.Def other : Talents.inCategory(cat)) {
                    if (dd.tl(other.id()) > 0 && !Talents.unlocked(dd, other.id())) blocker = other.name();
                }
                if (blocker != null) {
                    dd.talents.put(id, cur);
                    who.sendMessage(t("不能再退：「" + blocker + "」需要這裡的點數才能維持，請先退掉它。", NamedTextColor.RED));
                } else {
                    if (cur - 1 == 0) dd.talents.remove(id);
                    dd.xpSpent = dd.talentPointsUsed();
                    plugin.stats().sync(who, dd);
                }
                openTalentCategory(who, cat);
            }));
        }
        ActionButton back = btn(p, "返回", NamedTextColor.WHITE, null, 150, this::openTalents);
        show(p, Component.text("天賦・" + cat, NamedTextColor.GOLD), lines, bs, 2, back);
    }

    // ------------------------------------------------------------ 主城商人

    /** 【暫定】初階技能寶石售價（金幣）。高階技能的寶石之後靠首領首殺取得。 */
    private static final int GEM_PRICE = 40;

    public void openMerchant(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        List<Component> lines = new ArrayList<>();
        lines.add(t("寶石商人：用金幣買一顆技能寶石吧。", NamedTextColor.GRAY));
        lines.add(t("你的金幣：" + d.gold + "　　每顆 " + GEM_PRICE + " 金幣", NamedTextColor.GOLD));
        List<ActionButton> bs = new ArrayList<>();
        for (Skills.Def def : Skills.all("fire")) {
            if (!def.unlockTier().equals("low")) continue;
            final String id = def.id();
            bs.add(btn(p, withIcon(p, id, Component.text(def.name(), NamedTextColor.GOLD)), def.desc(), 150, who -> {
                PlayerData dd = plugin.data().get(who);
                if (dd == null) return;
                if (dd.gold < GEM_PRICE) {
                    who.sendMessage(t("金幣不夠（需要 " + GEM_PRICE + "）。", NamedTextColor.RED));
                } else {
                    dd.gold -= GEM_PRICE;
                    var left = who.getInventory().addItem(com.magicsurvival.core.Gems.create(id));
                    for (var it : left.values()) who.getWorld().dropItem(who.getLocation(), it);
                    who.playSound(who.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
                    who.sendMessage(t("買到了「" + Skills.get(id).name() + "寶石」。", NamedTextColor.GREEN));
                }
                openMerchant(who);
            }));
        }
        show(p, Component.text("寶石商人", NamedTextColor.GOLD), lines, bs, 2, null);
    }

    public void openRefiner(Player p) {
        p.sendMessage(t("提煉師：提煉所還在整修，之後再來吧。", NamedTextColor.GRAY));
    }

    // ------------------------------------------------------------ 技能

    public void openSkills(Player p) {
        if (!ready(p)) return;
        PlayerData d = plugin.data().get(p);
        List<Component> lines = new ArrayList<>();
        String[] lab = {"上", "右", "下", "左"};
        StringBuilder sb = new StringBuilder("技能槽　");
        for (int i = 0; i < 4; i++) {
            Skills.Def def = d.slots[i].isEmpty() ? null : Skills.get(d.slots[i]);
            sb.append(lab[i]).append("：").append(def == null ? "空" : def.name()).append(i < 3 ? "　" : "");
        }
        lines.add(t(sb.toString(), NamedTextColor.YELLOW));
        lines.add(t("魔法石　初階 " + d.stoneLow + "　中階 " + d.stoneMid + "　高階 " + d.stoneHigh, NamedTextColor.AQUA));
        List<ActionButton> bs = new ArrayList<>();
        for (Skills.Def def : Skills.all(d.element)) {
            int lv = d.skillLevel(def.id());
            final String id = def.id();
            bs.add(btn(p, withIcon(p, id, Component.text(def.name() + (lv > 0 ? "　Lv " + lv : "　未解鎖"), lv > 0 ? NamedTextColor.GOLD : NamedTextColor.GRAY)),
                    def.desc(), 150, who -> openSkill(who, id)));
        }
        show(p, Component.text("技能（元素：火）", NamedTextColor.GOLD), lines, bs, 3, null);
    }

    private void openSkill(Player p, String id) {
        PlayerData d = plugin.data().get(p);
        Skills.Def def = Skills.get(id);
        if (d == null || def == null) return;
        int lv = d.skillLevel(id);
        List<Component> lines = new ArrayList<>();
        lines.add(t((lv > 0 ? "Lv " + lv + "／" + Skills.MAX_LEVEL + "　傷害 " + (int) Math.round(def.coef() * Skills.levelMult(lv) * 100) + "%　" : "")
                + (def.cd() > 0 ? "冷卻 " + (int) def.cd() + " 秒　" : "前搖 " + def.windup() + " 秒　") + "魔力 " + (int) def.mana() + "　範圍 " + def.rangeText(), NamedTextColor.GREEN));
        List<ActionButton> bs = new ArrayList<>();
        if (lv <= 0) {
            lines.add(t("未解鎖：需要 " + def.unlockAmount() + " 個" + PlayerData.tierName(def.unlockTier()) + "（目前 " + d.stones(def.unlockTier()) + "）", NamedTextColor.YELLOW));
            bs.add(btn(p, "解鎖", NamedTextColor.GREEN, def.desc(), 150, who -> {
                upgrade(who, id);
                openSkill(who, id);
            }));
        } else {
            if (lv < Skills.MAX_LEVEL) {
                String tier = Skills.upgradeTier(lv + 1);
                int amt = Skills.upgradeAmount(lv + 1);
                lines.add(t("升級需要 " + amt + " 個" + PlayerData.tierName(tier) + "（目前 " + d.stones(tier) + "）", NamedTextColor.YELLOW));
                bs.add(btn(p, "升級到 " + (lv + 1) + " 級", NamedTextColor.GREEN, def.desc(), 150, who -> {
                    upgrade(who, id);
                    openSkill(who, id);
                }));
            }
            String[] lab = {"上", "右", "下", "左"};
            for (int i = 0; i < 4; i++) {
                final int slot = i;
                boolean here = d.slots[i].equals(id);
                bs.add(btn(p, "裝備到「" + lab[i] + "」" + (here ? "（已裝備）" : d.slots[i].isEmpty() ? "" : "（換掉）"),
                        here ? NamedTextColor.DARK_GRAY : NamedTextColor.GOLD, null, 150, who -> {
                            PlayerData dd = plugin.data().get(who);
                            if (dd == null) return;
                            for (int k = 0; k < 4; k++) if (dd.slots[k].equals(id)) dd.slots[k] = "";
                            dd.slots[slot] = id;
                            who.playSound(who.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.4f);
                            openSkill(who, id);
                        }));
            }
            if (d.slots[0].equals(id) || d.slots[1].equals(id) || d.slots[2].equals(id) || d.slots[3].equals(id)) {
                bs.add(btn(p, "卸下", NamedTextColor.RED, null, 150, who -> {
                    PlayerData dd = plugin.data().get(who);
                    if (dd == null) return;
                    for (int k = 0; k < 4; k++) if (dd.slots[k].equals(id)) dd.slots[k] = "";
                    openSkill(who, id);
                }));
            }
        }
        ActionButton back = btn(p, "返回", NamedTextColor.WHITE, null, 150, this::openSkills);
        show(p, Component.text("技能・" + def.name(), NamedTextColor.GOLD), lines, bs, 2, back);
    }

    private void upgrade(Player p, String id) {
        PlayerData d = plugin.data().get(p);
        Skills.Def def = Skills.get(id);
        if (d == null || def == null) return;
        int lv = d.skillLevel(id);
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
        plugin.stats().sync(p, d);
    }
}
