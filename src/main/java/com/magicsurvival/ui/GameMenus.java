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
        lines.add(t("詛咒：" + (d.curseSel() > 0 ? d.curseSel() + " 級「" + PlayerData.curseName(d.curseSel()) + "」" : "關閉")
                + "　（上限 " + d.curseCap() + " 級）", d.curseSel() > 0 ? NamedTextColor.DARK_PURPLE : NamedTextColor.GRAY));
        List<ActionButton> bs = new ArrayList<>();
        bs.add(btn(p, "裝備欄 ▶", NamedTextColor.GOLD, "手套、項鍊、傳奇腰帶，與防具外觀開關", 200, who -> plugin.gear().openEquip(who)));
        bs.add(btn(p, "詛咒設定 ▶", NamedTextColor.DARK_PURPLE, "查看與調整詛咒等級（只能在主城調整）", 200, who -> openCurse(who)));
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

    /** 【草稿】寶石售價（金幣）：初階 40、中階 150；高階（大招）不賣，打紅、金階首領首殺才會掉。 */
    private static final int GEM_PRICE = 40;
    private static final int GEM_PRICE_MID = 150;
    /** 每個元素的入門寶石（新手禮：主修元素的這一顆第一次免費）。 */
    private static final List<String> MERCHANT_STOCK = List.of("fireball", "ice_shard", "lightning_strike", "rock_shot", "venom_bolt", "summon_imp");

    private static int gemPrice(Skills.Def def) {
        return "mid".equals(def.unlockTier()) ? GEM_PRICE_MID : GEM_PRICE;
    }

    public void openMerchant(Player p) {
        PlayerData d = plugin.data().get(p);
        openMerchant(p, d == null || d.element.isEmpty() ? "fire" : d.element);
    }

    /** 寶石商人：一次看一個元素，上面可以切換到其他元素。 */
    public void openMerchant(Player p, String el) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        List<Component> lines = new ArrayList<>();
        lines.add(t("金幣 " + d.gold + "　｜　初階寶石 " + GEM_PRICE + " 金、中階 " + GEM_PRICE_MID + " 金", NamedTextColor.GOLD));
        boolean freeLeft = !d.freeGemUsed && !d.element.isEmpty();
        if (freeLeft) {
            lines.add(t("新手禮：主修（" + com.magicsurvival.core.Elements.name(d.element) + "系）的入門寶石第一顆免費（★）", NamedTextColor.GREEN));
        }
        lines.add(t("現在看的是：" + com.magicsurvival.core.Elements.name(el) + "系。大招寶石不賣，打紅階、金階首領首殺會掉。", NamedTextColor.GRAY));
        List<ActionButton> bs = new ArrayList<>();
        for (String other : com.magicsurvival.core.Elements.PLAYABLE) {
            if (other.equals(el)) continue;
            final String o = other;
            bs.add(btn(p, Component.text(com.magicsurvival.core.Elements.name(o) + "系寶石 ▶", com.magicsurvival.core.Elements.color(o)),
                    "切換到" + com.magicsurvival.core.Elements.name(o) + "系", 120, who -> openMerchant(who, o)));
        }
        List<Skills.Def> defs = new ArrayList<>();
        for (Skills.Def df : Skills.all(el)) if (MERCHANT_STOCK.contains(df.id())) defs.add(df);
        for (Skills.Def df : Skills.all(el)) if (!MERCHANT_STOCK.contains(df.id()) && !"high".equals(df.unlockTier())) defs.add(df);
        for (Skills.Def def : defs) {
            final String id = def.id();
            final boolean main = def.element().equals(d.element);
            final boolean free = freeLeft && main && MERCHANT_STOCK.contains(id);
            final int price = gemPrice(def);
            String label = (free ? "★ " : "") + def.name() + ("mid".equals(def.unlockTier()) ? "（中階）" : "") + "　" + (free ? "免費" : price + "金");
            bs.add(btn(p, withIcon(p, id, Component.text(label, com.magicsurvival.core.Elements.color(def.element()))), def.desc(), 150, who -> {
                PlayerData dd = plugin.data().get(who);
                if (dd == null) return;
                boolean isFree = !dd.freeGemUsed && !dd.element.isEmpty() && Skills.get(id).element().equals(dd.element) && MERCHANT_STOCK.contains(id);
                long cost = isFree ? 0 : price;
                if (dd.gold < cost) {
                    who.sendMessage(t("金幣不夠（需要 " + price + "）。", NamedTextColor.RED));
                } else {
                    dd.gold -= cost;
                    if (isFree) dd.freeGemUsed = true;
                    var left = who.getInventory().addItem(com.magicsurvival.core.Gems.create(id));
                    for (var it : left.values()) who.getWorld().dropItem(who.getLocation(), it);
                    who.playSound(who.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
                    who.sendMessage(t("買到了「" + Skills.get(id).name() + "寶石」" + (isFree ? "（新手禮，免費）。" : "。"), NamedTextColor.GREEN));
                }
                openMerchant(who, el);
            }));
        }
        bs.add(btn(p, "防具與工藝石 ▶", NamedTextColor.GOLD, "買防具底子、工藝石頭，維修裝備", 200, who -> openArmorShop(who)));
        bs.add(btn(p, "魔法石兌換 ▶", NamedTextColor.AQUA, "初階、中階、高階魔法石互相兌換（雙向，收金幣手續費）", 200, who -> openExchange(who)));
        bs.add(btn(p, "黃金交易品 ▶", NamedTextColor.YELLOW, "以前跟豬布林換的東西，改用金錠在這裡買", 200, who -> plugin.barter().open(who, () -> openMerchant(who))));
        show(p, Component.text("寶石商人", NamedTextColor.GOLD), lines, bs, 2, null);
    }

    /** 詛咒設定：查看每級效果，只能在主城調整。 */
    public void openCurse(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        boolean city = plugin.cityBuilder().isCity(p.getWorld());
        int lv = d.curseSel();
        int cap = d.curseCap();
        List<Component> lines = new ArrayList<>();
        lines.add(t("詛咒：你打野外魔物變弱、被野外魔物打變痛、元素與毒抗性降低，換來更多金幣與魔法石。首領、副本、靈界、PvP 不受影響。", NamedTextColor.GRAY));
        lines.add(t("目前：" + (lv > 0 ? lv + " 級「" + PlayerData.curseName(lv) + "」" : "關閉") + "　上限：" + cap + " 級（每個首領首殺 +1 級，最高 " + PlayerData.CURSE_MAX + "）", NamedTextColor.LIGHT_PURPLE));
        lines.add(t("每級：怪物強度約 +1.3%、受到的傷害 +1.6%、元素與毒抗性每 3 級 −2 點（到 " + PlayerData.CURSE_RESIST_STOP + " 級為止，物理抗性不受影響）；金幣 +4.7%、魔法石 +6%。高階魔法石要 " + PlayerData.CURSE_HIGH_STONE + " 級以上。", NamedTextColor.GRAY));
        if (lv > 0) {
            lines.add(t("現在：輸出 ×" + fmt(1.0 / (1 + PlayerData.CURSE_OUT * lv)) + "、受傷 +" + Math.round(PlayerData.CURSE_TAKEN * 100 * lv) + "%、元素與毒抗性 −" + Math.round(PlayerData.curseResist(lv) * 100)
                    + "　金幣 ×" + fmt(1 + PlayerData.CURSE_GOLD * lv) + "、魔法石 ×" + fmt(1 + PlayerData.CURSE_STONE * lv), NamedTextColor.YELLOW));
        }
        if (!city) lines.add(t("要回到主城才能調整。", NamedTextColor.RED));
        List<ActionButton> bs = new ArrayList<>();
        if (city) {
            bs.add(btn(p, "降低 1 級", lv > 0 ? NamedTextColor.GREEN : NamedTextColor.GRAY, null, 150, who -> setCurse(who, d.curseSel() - 1)));
            bs.add(btn(p, "提高 1 級", lv < cap ? NamedTextColor.GREEN : NamedTextColor.GRAY, null, 150, who -> setCurse(who, d.curseSel() + 1)));
            bs.add(btn(p, lv > 0 ? "關閉詛咒" : "開啟（恢復 " + Math.min(d.curseLast, Math.max(1, cap)) + " 級）", lv > 0 ? NamedTextColor.RED : NamedTextColor.GREEN,
                    null, 150, who -> setCurse(who, d.curseSel() > 0 ? 0 : Math.min(d.curseLast, d.curseCap()))));
        }
        show(p, Component.text("詛咒", NamedTextColor.DARK_PURPLE), lines, bs, 2, btn(p, "返回", NamedTextColor.GRAY, null, 200, who -> openTalents(who)));
    }

    private void setCurse(Player p, int level) {
        PlayerData d = plugin.data().get(p);
        if (d == null || !plugin.cityBuilder().isCity(p.getWorld())) return;
        int old = d.curseSel();
        int nl = Math.max(0, Math.min(level, d.curseCap()));
        if (old > 0) d.curseLast = old;
        d.curseLevel = nl;
        if (nl > 0) d.curseLast = nl;
        p.sendMessage(t(nl > 0 ? "詛咒調整為 " + nl + " 級「" + PlayerData.curseName(nl) + "」。" : "詛咒已關閉。", NamedTextColor.LIGHT_PURPLE));
        openCurse(p);
    }

    /** 防具商店：三個系列依累積修為開放；另有維修與便宜工藝石。 */
    public void openArmorShop(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        var as = plugin.armor();
        List<Component> lines = new ArrayList<>();
        lines.add(t("防具商人：買白色底子，之後用工藝石頭改造詞綴。", NamedTextColor.GRAY));
        lines.add(t("你的金幣：" + d.gold + "　累積修為：" + d.xpTotal + "　目前護甲減傷 " + Math.round(d.armorReduction * 1000) / 10.0 + "%", NamedTextColor.GOLD));
        List<ActionButton> bs = new ArrayList<>();
        for (int tier = 0; tier < 3; tier++) {
            final int tr = tier;
            boolean open = d.xpTotal >= com.magicsurvival.core.ArmorService.REQ_XP[tier];
            for (int part = 0; part < 4; part++) {
                final int pt = part;
                int price = com.magicsurvival.core.ArmorService.price(tier, part);
                String label = com.magicsurvival.core.ArmorService.partName(tier, part) + "　" + price + " 金幣";
                String tip = open ? "護甲 " + com.magicsurvival.core.ArmorService.armorValue(tier, part) + "　耐久 " + com.magicsurvival.core.ArmorService.durMax(tier)
                        : "需要累積修為 " + com.magicsurvival.core.ArmorService.REQ_XP[tier] + " 以上";
                bs.add(btn(p, label, open && d.gold >= price ? NamedTextColor.GREEN : NamedTextColor.GRAY, tip, 150, who -> {
                    PlayerData dd = plugin.data().get(who);
                    if (dd == null) return;
                    if (dd.xpTotal < com.magicsurvival.core.ArmorService.REQ_XP[tr]) {
                        who.sendMessage(t("累積修為不夠（需要 " + com.magicsurvival.core.ArmorService.REQ_XP[tr] + "）。", NamedTextColor.RED));
                    } else if (dd.gold < price) {
                        who.sendMessage(t("金幣不夠（需要 " + price + "）。", NamedTextColor.RED));
                    } else {
                        dd.gold -= price;
                        var left = who.getInventory().addItem(plugin.armor().create(tr, pt));
                        for (var it : left.values()) who.getWorld().dropItem(who.getLocation(), it);
                        who.playSound(who.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
                        who.sendMessage(t("買到了「" + com.magicsurvival.core.ArmorService.partName(tr, pt) + "」。", NamedTextColor.GREEN));
                    }
                    openArmorShop(who);
                }));
            }
        }
        for (int tier = 0; tier < 3; tier++) {               // 手套、項鍊（沒有耐久）【暫定：商人賣，等確認】
            final int tr = tier;
            boolean open = d.xpTotal >= com.magicsurvival.core.ArmorService.REQ_XP[tier];
            final int price = com.magicsurvival.core.GearService.ACC_PRICE[tier];
            for (int part = 4; part <= 5; part++) {
                final int pt = part;
                String nm = com.magicsurvival.core.ArmorService.SERIES[tier] + com.magicsurvival.core.GearService.ACC_NAME[part - 4];
                String tip = open ? "放進裝備欄（天賦選單 ▶ 裝備欄），沒有耐久" : "需要累積修為 " + com.magicsurvival.core.ArmorService.REQ_XP[tier] + " 以上";
                bs.add(btn(p, nm + "　" + price + " 金幣", open && d.gold >= price ? NamedTextColor.GREEN : NamedTextColor.GRAY, tip, 150, who -> {
                    PlayerData dd = plugin.data().get(who);
                    if (dd == null) return;
                    if (dd.xpTotal < com.magicsurvival.core.ArmorService.REQ_XP[tr]) {
                        who.sendMessage(t("累積修為不夠（需要 " + com.magicsurvival.core.ArmorService.REQ_XP[tr] + "）。", NamedTextColor.RED));
                    } else if (dd.gold < price) {
                        who.sendMessage(t("金幣不夠（需要 " + price + "）。", NamedTextColor.RED));
                    } else {
                        dd.gold -= price;
                        var left = who.getInventory().addItem(plugin.gear().createAccessory(tr, pt));
                        for (var it : left.values()) who.getWorld().dropItem(who.getLocation(), it);
                        who.playSound(who.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.2f);
                        who.sendMessage(t("買到了「" + nm + "」。", NamedTextColor.GREEN));
                    }
                    openArmorShop(who);
                }));
            }
        }
        for (var st : com.magicsurvival.core.ArmorService.STONES) {
            if (st.price() <= 0) continue;
            final String sid = st.id();
            final int price = st.price();
            bs.add(btn(p, st.name() + "　" + price + " 金幣", d.gold >= price ? NamedTextColor.LIGHT_PURPLE : NamedTextColor.GRAY,
                    com.magicsurvival.core.GearService.stoneDesc(sid) + "（放進工藝台使用）", 150, who -> {
                        PlayerData dd = plugin.data().get(who);
                        if (dd == null) return;
                        if (dd.gold < price) {
                            who.sendMessage(t("金幣不夠（需要 " + price + "）。", NamedTextColor.RED));
                        } else {
                            dd.gold -= price;
                            var left = who.getInventory().addItem(plugin.armor().createStone(sid, 1));
                            for (var it : left.values()) who.getWorld().dropItem(who.getLocation(), it);
                            who.playSound(who.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.4f);
                        }
                        openArmorShop(who);
                    }));
        }
        int cost = as.totalRepairCost(p);
        bs.add(btn(p, cost > 0 ? "全部維修　" + cost + " 金幣" : "裝備都完好", cost > 0 && d.gold >= cost ? NamedTextColor.GREEN : NamedTextColor.GRAY,
                "維修身上與背包裡所有防具的耐久", 200, who -> {
                    PlayerData dd = plugin.data().get(who);
                    if (dd == null) return;
                    int r = plugin.armor().repairAll(who, dd);
                    if (r < 0) who.sendMessage(t("金幣不夠。", NamedTextColor.RED));
                    else if (r > 0) { who.playSound(who.getLocation(), Sound.BLOCK_ANVIL_USE, 0.6f, 1.2f); who.sendMessage(t("維修完成，花了 " + r + " 金幣。", NamedTextColor.GREEN)); }
                    openArmorShop(who);
                }));
        show(p, Component.text("防具與工藝石", NamedTextColor.GOLD), lines, bs, 2, btn(p, "返回", NamedTextColor.GRAY, null, 200, who -> openMerchant(who)));
    }

    /** 魔法石兌換：初階:中階 = 10:1、中階:高階 = 5:1（價值 1:10:50），雙向，每次收金幣手續費。 */
    private record Rate(String from, String to, int fromAmt, int toAmt, int fee) {}

    private static final Rate[] RATES = {
            new Rate("low", "mid", 10, 1, 5),
            new Rate("mid", "low", 1, 10, 5),
            new Rate("mid", "high", 5, 1, 25),
            new Rate("high", "mid", 1, 5, 25),
    };

    public void openExchange(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        List<Component> lines = new ArrayList<>();
        lines.add(t("魔法石兌換：價值 初階 1、中階 10、高階 50，雙向都能換，每次收金幣手續費。", NamedTextColor.GRAY));
        lines.add(t("你有　初階 " + d.stoneLow + "　中階 " + d.stoneMid + "　高階 " + d.stoneHigh + "　金幣 " + d.gold, NamedTextColor.AQUA));
        List<ActionButton> bs = new ArrayList<>();
        for (Rate r : RATES) {
            String desc = r.fromAmt() + " " + PlayerData.tierName(r.from()) + " → " + r.toAmt() + " " + PlayerData.tierName(r.to()) + "（手續費 " + r.fee() + " 金幣）";
            boolean ok = d.stones(r.from()) >= r.fromAmt() && d.gold >= r.fee();
            bs.add(btn(p, "換 1 次：" + r.fromAmt() + PlayerData.tierName(r.from()).substring(0, 2) + " → " + r.toAmt() + PlayerData.tierName(r.to()).substring(0, 2),
                    ok ? NamedTextColor.GREEN : NamedTextColor.GRAY, desc, 200, who -> exchange(who, r, 1)));
            bs.add(btn(p, "全部換", ok ? NamedTextColor.GREEN : NamedTextColor.GRAY, "能換幾次就換幾次，每次各收手續費", 200, who -> exchange(who, r, Integer.MAX_VALUE)));
        }
        show(p, Component.text("魔法石兌換", NamedTextColor.AQUA), lines, bs, 2, btn(p, "返回", NamedTextColor.GRAY, null, 200, who -> openMerchant(who)));
    }

    private void exchange(Player p, Rate r, int times) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        int max = Math.min(d.stones(r.from()) / r.fromAmt(), r.fee() == 0 ? Integer.MAX_VALUE : (int) (d.gold / r.fee()));
        int n = Math.min(times, max);
        if (n <= 0) {
            p.sendMessage(t("材料或金幣不夠（需要 " + r.fromAmt() + " " + PlayerData.tierName(r.from()) + " ＋ " + r.fee() + " 金幣）。", NamedTextColor.RED));
        } else {
            d.addStones(r.from(), -r.fromAmt() * n);
            d.addStones(r.to(), r.toAmt() * n);
            d.gold -= (long) r.fee() * n;
            p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 1f, 1.4f);
            p.sendMessage(t("兌換了 " + n + " 次：獲得 " + (r.toAmt() * n) + " " + PlayerData.tierName(r.to()) + "，手續費 " + (r.fee() * n) + " 金幣。", NamedTextColor.GREEN));
        }
        openExchange(p);
    }

    // ------------------------------------------------------------ 技能寶石

    private static int slotOfGem(Player p, String uid) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            var g = com.magicsurvival.core.Gems.read(inv.getItem(i));
            if (g != null && g.uid().equals(uid)) return i;
        }
        return -1;
    }

    private static List<com.magicsurvival.core.Gems.Gem> gemsOf(Player p) {
        List<com.magicsurvival.core.Gems.Gem> out = new ArrayList<>();
        for (var it : p.getInventory().getContents()) {
            var g = com.magicsurvival.core.Gems.read(it);
            if (g != null) out.add(g);
        }
        return out;
    }

    /** Q：列出身上的寶石，點進去設定。 */
    public void openGems(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        List<Component> lines = new ArrayList<>();
        lines.add(t("拿起寶石：左鍵施放，右鍵設定。魔法陣只負責平 A。", NamedTextColor.GRAY));
        lines.add(t("魔法石　初階 " + d.stoneLow + "　中階 " + d.stoneMid + "　高階 " + d.stoneHigh + "　金幣 " + d.gold, NamedTextColor.AQUA));
        List<ActionButton> bs = new ArrayList<>();
        for (var g : gemsOf(p)) {
            Skills.Def def = Skills.get(g.skill());
            if (def == null) continue;
            final String uid = g.uid();
            bs.add(btn(p, withIcon(p, g.skill(), Component.text(def.name() + "　Lv " + g.level() + "　輔助 " + g.supports().size(), NamedTextColor.GOLD)),
                    def.desc(), 200, who -> openGem(who, uid)));
        }
        if (bs.isEmpty()) lines.add(t("你還沒有技能寶石。去主城東邊的寶石商人買一顆吧。", NamedTextColor.YELLOW));
        show(p, Component.text("我的技能寶石", NamedTextColor.GOLD), lines, bs, 1, null);
    }

    /** 右鍵寶石：升級、購買輔助、啟用／停用輔助。 */
    public void openGem(Player p, String uid) {
        if (plugin.death().inSpirit(p)) {
            p.sendMessage(Component.text("在靈界不能升級或改裝寶石，回到主城再處理。", NamedTextColor.GRAY));
            return;
        }
        PlayerData d = plugin.data().get(p);
        int slot = slotOfGem(p, uid);
        if (d == null || slot < 0) return;
        var g = com.magicsurvival.core.Gems.read(p.getInventory().getItem(slot));
        Skills.Def def = g == null ? null : Skills.get(g.skill());
        if (def == null) return;
        var mods = com.magicsurvival.core.Supports.mods(def, g.supports());
        List<Component> lines = new ArrayList<>();
        lines.add(t("Lv " + g.level() + "／" + Skills.MAX_LEVEL + "　傷害 " + (int) Math.round(def.coef() * Skills.levelMult(g.level()) * mods.dmg() * 100) + "%　"
                + (def.cd() > 0 ? "冷卻 " + (int) def.cd() + " 秒　" : "前搖 " + String.format("%.2f", def.windup() / Math.max(0.2, 1 + mods.castSpeed())) + " 秒　")
                + "魔力 " + String.format("%.1f", def.mana() * mods.mana()), NamedTextColor.GREEN));
        StringBuilder sup = new StringBuilder("輔助 " + g.supports().size() + "／" + com.magicsurvival.core.Gems.MAX_SUPPORTS + "：");
        if (g.supports().isEmpty()) sup.append("無");
        for (int i = 0; i < g.supports().size(); i++) {
            var sd = com.magicsurvival.core.Supports.get(com.magicsurvival.core.Supports.idOf(g.supports().get(i)));
            sup.append(sd == null ? "?" : sd.name()).append(i < g.supports().size() - 1 ? "、" : "");
        }
        lines.add(t(sup.toString(), NamedTextColor.AQUA));
        lines.add(t("魔法石　初階 " + d.stoneLow + "　中階 " + d.stoneMid + "　高階 " + d.stoneHigh, NamedTextColor.YELLOW));
        List<ActionButton> bs = new ArrayList<>();
        if (def.has("aura")) {
            boolean on = d.auras.containsKey(def.id());
            bs.add(btn(p, on ? "● 光環運作中（點擊關閉）" : "○ 光環已關閉（點擊開啟）", on ? NamedTextColor.GREEN : NamedTextColor.GRAY,
                    com.magicsurvival.core.Auras.describe(def.id(), g.level()), 190, who -> {
                        com.magicsurvival.core.Auras.toggle(plugin, who, def, g.level());
                        openGem(who, uid);
                    }));
        }
        if (def.id().equals("earthquake")) {
            boolean only = d.quakeNearbyOnly;
            bs.add(btn(p, only ? "● 只在身邊有敵人時才震（點擊改成一直震）" : "○ 一直震（點擊改成只在身邊有敵人時才震）", only ? NamedTextColor.GREEN : NamedTextColor.GRAY,
                    "一直震：沒有敵人也會出現震動特效與聲音。安全區一律暫停。", 190, who -> {
                        PlayerData dd = plugin.data().get(who);
                        if (dd != null) dd.quakeNearbyOnly = !dd.quakeNearbyOnly;
                        openGem(who, uid);
                    }));
        }
        if (g.level() < Skills.MAX_LEVEL) {
            String tier = Skills.upgradeTier(g.level() + 1);
            int amt = Skills.upgradeAmount(g.level() + 1);
            bs.add(btn(p, "升級　" + amt + " " + PlayerData.tierName(tier), d.stones(tier) >= amt ? NamedTextColor.GREEN : NamedTextColor.RED,
                    "把這顆寶石升到 " + (g.level() + 1) + " 級", 190, who -> gemUpgrade(who, uid)));
        }
        if (g.supports().size() < com.magicsurvival.core.Gems.MAX_SUPPORTS) {
            for (var sd : com.magicsurvival.core.Supports.all()) {
                if (!com.magicsurvival.core.Supports.fits(sd, def)) continue;
                boolean owned = false;
                for (String e : g.supports()) {
                    var od = com.magicsurvival.core.Supports.get(com.magicsurvival.core.Supports.idOf(e));
                    if (od != null && od.id().equals(sd.id())) owned = true;
                }
                if (owned) continue;
                final String sid = sd.id();
                if (!sd.enabled()) {
                    bs.add(btn(p, "？" + sd.name() + "（未開放）", NamedTextColor.DARK_GRAY, sd.desc(), 190, who -> openGem(who, uid)));
                } else if (!d.bossKills.contains(sd.unlockBoss())) {
                    var boss = com.magicsurvival.core.BossRegistry.find(sd.unlockBoss());
                    bs.add(btn(p, "？" + sd.name() + "（首殺" + (boss == null ? sd.unlockBoss() : boss.name()) + "解鎖）", NamedTextColor.DARK_GRAY, sd.desc(), 190, who -> openGem(who, uid)));
                } else {
                    int cost = com.magicsurvival.core.Supports.cost(sd, g.supports().size());
                    bs.add(btn(p, "＋" + sd.name() + "　" + cost + " " + PlayerData.tierName(sd.tier()),
                            d.stones(sd.tier()) >= cost ? NamedTextColor.GREEN : NamedTextColor.RED, sd.desc(), 190, who -> gemBuy(who, uid, sid)));
                }
            }
        }
        for (int i = 0; i < g.supports().size(); i++) {
            String entry = g.supports().get(i);
            var sd = com.magicsurvival.core.Supports.get(com.magicsurvival.core.Supports.idOf(entry));
            final int idx = i;
            boolean off = com.magicsurvival.core.Supports.isOff(entry);
            String nm = sd == null ? "?" : sd.name();
            bs.add(btn(p, (off ? "○ 已停用 " : "● 啟用中 ") + nm, off ? NamedTextColor.GRAY : NamedTextColor.GREEN,
                    (sd == null ? "" : sd.desc()) + (sd != null && !sd.group().isEmpty() ? "（同類輔助只能啟用一個，啟用它會自動停用另一個）" : ""),
                    190, who -> gemToggle(who, uid, idx)));
        }
        show(p, Component.text(def.name() + "寶石", NamedTextColor.GOLD), lines, bs, 2, null);
    }

    private void gemWrite(Player p, int slot, com.magicsurvival.core.Gems.Gem g) {
        var item = p.getInventory().getItem(slot);
        com.magicsurvival.core.Gems.write(item, g);
        p.getInventory().setItem(slot, item);
    }

    private void gemUpgrade(Player p, String uid) {
        PlayerData d = plugin.data().get(p);
        int slot = slotOfGem(p, uid);
        if (d == null || slot < 0) return;
        var g = com.magicsurvival.core.Gems.read(p.getInventory().getItem(slot));
        if (g == null || g.level() >= Skills.MAX_LEVEL) return;
        String tier = Skills.upgradeTier(g.level() + 1);
        int amt = Skills.upgradeAmount(g.level() + 1);
        if (d.stones(tier) < amt) {
            p.sendMessage(t("需要 " + amt + " 個" + PlayerData.tierName(tier) + "，目前只有 " + d.stones(tier), NamedTextColor.RED));
        } else {
            d.addStones(tier, -amt);
            var ng = new com.magicsurvival.core.Gems.Gem(g.uid(), g.skill(), g.level() + 1, g.supports(),
                    g.low() + (tier.equals("low") ? amt : 0), g.mid() + (tier.equals("mid") ? amt : 0), g.high() + (tier.equals("high") ? amt : 0));
            gemWrite(p, slot, ng);
            p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.6f, 1.4f);
        }
        openGem(p, uid);
    }

    private void gemBuy(Player p, String uid, String sid) {
        PlayerData d = plugin.data().get(p);
        int slot = slotOfGem(p, uid);
        var sd = com.magicsurvival.core.Supports.get(sid);
        if (d == null || slot < 0 || sd == null) return;
        var g = com.magicsurvival.core.Gems.read(p.getInventory().getItem(slot));
        if (g == null || g.supports().size() >= com.magicsurvival.core.Gems.MAX_SUPPORTS || !sd.enabled()
                || !d.bossKills.contains(sd.unlockBoss())) return;
        int cost = com.magicsurvival.core.Supports.cost(sd, g.supports().size());
        if (d.stones(sd.tier()) < cost) {
            p.sendMessage(t("需要 " + cost + " 個" + PlayerData.tierName(sd.tier()) + "，目前只有 " + d.stones(sd.tier()), NamedTextColor.RED));
        } else {
            d.addStones(sd.tier(), -cost);
            List<String> sup = new ArrayList<>(g.supports());
            sup.add(com.magicsurvival.core.Supports.entry(sid, cost, false));
            var ng = new com.magicsurvival.core.Gems.Gem(g.uid(), g.skill(), g.level(), sup,
                    g.low() + (sd.tier().equals("low") ? cost : 0), g.mid() + (sd.tier().equals("mid") ? cost : 0), g.high() + (sd.tier().equals("high") ? cost : 0));
            gemWrite(p, slot, ng);
            p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_CHIME, 1f, 1.2f);
        }
        openGem(p, uid);
    }

    /** 啟用或停用輔助。同組（例如兩種多重投射）一次只能啟用一個，啟用其中一個會自動停用其他。 */
    private void gemToggle(Player p, String uid, int idx) {
        int slot = slotOfGem(p, uid);
        if (slot < 0) return;
        var g = com.magicsurvival.core.Gems.read(p.getInventory().getItem(slot));
        if (g == null || idx < 0 || idx >= g.supports().size()) return;
        List<String> sup = new ArrayList<>(g.supports());
        String cur = sup.get(idx);
        var cd = com.magicsurvival.core.Supports.get(com.magicsurvival.core.Supports.idOf(cur));
        boolean turnOn = com.magicsurvival.core.Supports.isOff(cur);
        sup.set(idx, com.magicsurvival.core.Supports.entry(com.magicsurvival.core.Supports.idOf(cur), com.magicsurvival.core.Supports.paidOf(cur), !turnOn));
        if (turnOn && cd != null && !cd.group().isEmpty()) {
            for (int i = 0; i < sup.size(); i++) {
                if (i == idx) continue;
                var od = com.magicsurvival.core.Supports.get(com.magicsurvival.core.Supports.idOf(sup.get(i)));
                if (od != null && od.group().equals(cd.group())) {
                    sup.set(i, com.magicsurvival.core.Supports.entry(od.id(), com.magicsurvival.core.Supports.paidOf(sup.get(i)), true));
                }
            }
        }
        gemWrite(p, slot, new com.magicsurvival.core.Gems.Gem(g.uid(), g.skill(), g.level(), sup, g.low(), g.mid(), g.high()));
        openGem(p, uid);
    }

    // ------------------------------------------------------------ 傳送使者

    public void openTraveler(Player p) {
        List<Component> lines = new ArrayList<>();
        lines.add(t("傳送使者：要出城冒險嗎？回城請按 Shift+F 詠唱。", NamedTextColor.GRAY));
        List<ActionButton> bs = new ArrayList<>();
        bs.add(btn(p, "前往野外", NamedTextColor.GREEN, "傳送到主世界的出生點附近", 200, who -> plugin.city().goWild(who)));
        bs.add(btn(p, "更換主修元素", NamedTextColor.AQUA, "更換魔法陣平 A 的元素；寶石不受影響，每 5 分鐘一次", 200,
                who -> com.magicsurvival.ui.ElementMenu.open(plugin, who, true)));
        bs.add(btn(p, "領取傳送祭壇", NamedTextColor.LIGHT_PURPLE, "擺在野外，右鍵激活，之後就能從主城的傳送祭壇回來", 200, who -> {
            var left = who.getInventory().addItem(plugin.altars().item());
            for (var it : left.values()) who.getWorld().dropItem(who.getLocation(), it);
            who.sendMessage(t("拿到一座傳送祭壇。", NamedTextColor.GREEN));
        }));
        show(p, Component.text("傳送使者", NamedTextColor.GOLD), lines, bs, 1, null);
    }

    // ------------------------------------------------------------ 傳送祭壇

    /** 野外的傳送祭壇：看狀態、激活或取消激活。 */
    public void openAltar(Player p, String id) {
        PlayerData d = plugin.data().get(p);
        var a = plugin.altars().get(id);
        if (d == null || a == null) return;
        boolean on = id.equals(d.activeAltar);
        List<Component> lines = new ArrayList<>();
        lines.add(t("擺放者：" + a.ownerName() + "　位置：" + com.magicsurvival.core.AltarService.where(a), NamedTextColor.GRAY));
        lines.add(t(on ? "對你而言：已激活（從主城傳送祭壇會傳到這裡）" : "對你而言：未激活", on ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
        List<ActionButton> bs = new ArrayList<>();
        bs.add(btn(p, on ? "取消激活" : "激活這座祭壇", on ? NamedTextColor.RED : NamedTextColor.GREEN,
                on ? null : "激活後，原本激活的祭壇會自動取消", 220, who -> {
                    plugin.altars().toggle(who, id);
                    openAltar(who, id);
                }));
        show(p, Component.text("傳送祭壇", NamedTextColor.LIGHT_PURPLE), lines, bs, 1, null);
    }

    /** 主城傳送祭壇：傳送到自己激活的那座。 */
    public void openCityAltar(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        var a = plugin.altars().get(d.activeAltar);
        List<Component> lines = new ArrayList<>();
        lines.add(t(a == null ? "你還沒有激活任何傳送祭壇。到野外擺一座並右鍵激活它。"
                : "你激活的祭壇：" + com.magicsurvival.core.AltarService.where(a) + "（" + a.ownerName() + "）", a == null ? NamedTextColor.YELLOW : NamedTextColor.GREEN));
        List<ActionButton> bs = new ArrayList<>();
        if (a != null) bs.add(btn(p, "傳送過去", NamedTextColor.GREEN, null, 220, who -> plugin.altars().teleportToActive(who)));
        bs.add(btn(p, "前往野外出生點", NamedTextColor.GRAY, "沒有祭壇時的備用出口", 220, who -> plugin.city().goWild(who)));
        show(p, Component.text("主城傳送祭壇", NamedTextColor.GOLD), lines, bs, 1, null);
    }

    // ------------------------------------------------------------ 創造模式物品目錄

    /** 元素假人蛋：無元素與六個元素各一種。 */
    public void openDummyEggs(Player p) {
        List<Component> lines = new ArrayList<>();
        lines.add(t("點一下拿一顆蛋，對地面右鍵生成不會動的訓練假人。用來測試元素相剋。", NamedTextColor.GRAY));
        lines.add(t("相剋是雙向的：火 ↔ 冰、風暴 ↔ 地，互剋的雙方對彼此傷害都 +25%；毒、召喚中立", NamedTextColor.YELLOW));
        List<ActionButton> bs = new ArrayList<>();
        for (String el : com.magicsurvival.core.DummyService.kinds()) {
            NamedTextColor c = el.equals("none") ? NamedTextColor.YELLOW : com.magicsurvival.core.Elements.color(el);
            bs.add(btn(p, "假人蛋：" + com.magicsurvival.core.DummyService.label(el), c, null, 170, who -> {
                var left = who.getInventory().addItem(plugin.dummies().egg(el));
                for (var it : left.values()) who.getWorld().dropItem(who.getLocation(), it);
                openDummyEggs(who);
            }));
        }
        bs.add(btn(p, "返回物品目錄", NamedTextColor.GRAY, null, 170, who -> openItems(who)));
        show(p, Component.text("元素假人蛋", NamedTextColor.YELLOW), lines, bs, 2, null);
    }

    public void openItems(Player p) {
        List<Component> lines = new ArrayList<>();
        lines.add(t("創造模式物品目錄：點一下就拿到一個。", NamedTextColor.GRAY));
        List<ActionButton> bs = new ArrayList<>();
        for (Skills.Def def : Skills.everything()) {
            final String id = def.id();
            bs.add(btn(p, withIcon(p, id, Component.text(def.name() + "寶石", com.magicsurvival.core.Elements.color(def.element()))), def.desc(), 150, who -> {
                var left = who.getInventory().addItem(com.magicsurvival.core.Gems.create(id));
                for (var it : left.values()) who.getWorld().dropItem(who.getLocation(), it);
                openItems(who);
            }));
        }
        bs.add(btn(p, "傳送祭壇", NamedTextColor.LIGHT_PURPLE, null, 150, who -> {
            var left = who.getInventory().addItem(plugin.altars().item());
            for (var it : left.values()) who.getWorld().dropItem(who.getLocation(), it);
            openItems(who);
        }));
        bs.add(btn(p, "元素假人蛋 ▶", NamedTextColor.YELLOW, "測試相剋用的訓練假人", 150, who -> openDummyEggs(who)));
        bs.add(btn(p, "魔法陣", NamedTextColor.LIGHT_PURPLE, null, 150, who -> com.magicsurvival.core.MagicCircle.giveIfMissing(who)));
        bs.add(btn(p, "裝備與工藝 ▶", NamedTextColor.GOLD, "工藝台、工藝石、手套、項鍊、傳奇腰帶", 150, who -> openGearCatalog(who)));
        show(p, Component.text("物品目錄", NamedTextColor.GOLD), lines, bs, 3, null);
    }

    private void giveItem(Player who, org.bukkit.inventory.ItemStack it) {
        if (it == null) return;
        var left = who.getInventory().addItem(it);
        for (var x : left.values()) who.getWorld().dropItem(who.getLocation(), x);
    }

    public void openGearCatalog(Player p) {
        var g = plugin.gear();
        List<Component> lines = new ArrayList<>();
        lines.add(t("創造模式：裝備與工藝的測試物品，點一下拿一個（工藝石一次 10 顆）。", NamedTextColor.GRAY));
        List<ActionButton> bs = new ArrayList<>();
        bs.add(btn(p, "工藝台", NamedTextColor.GOLD, null, 150, who -> { giveItem(who, g.createTable()); openGearCatalog(who); }));
        for (var st : com.magicsurvival.core.ArmorService.STONES) {
            final String sid = st.id();
            bs.add(btn(p, st.name() + " ×10", NamedTextColor.LIGHT_PURPLE, com.magicsurvival.core.GearService.stoneDesc(sid), 150,
                    who -> { giveItem(who, plugin.armor().createStone(sid, 10)); openGearCatalog(who); }));
        }
        for (int tier = 0; tier < 3; tier++) {
            for (int part = 4; part <= 5; part++) {
                final int tr = tier, pt = part;
                bs.add(btn(p, com.magicsurvival.core.ArmorService.SERIES[tier] + com.magicsurvival.core.GearService.ACC_NAME[part - 4], NamedTextColor.WHITE, null, 150,
                        who -> { giveItem(who, g.createAccessory(tr, pt)); openGearCatalog(who); }));
            }
        }
        for (var b : com.magicsurvival.core.Belts.ALL) {
            final String id = b.id();
            bs.add(btn(p, b.name(), NamedTextColor.GOLD, String.join("；", b.lines()), 150, who -> { giveItem(who, g.createBelt(id)); openGearCatalog(who); }));
        }
        bs.add(btn(p, "返回物品目錄", NamedTextColor.GRAY, null, 150, who -> openItems(who)));
        show(p, Component.text("裝備與工藝", NamedTextColor.GOLD), lines, bs, 3, null);
    }

    // ------------------------------------------------------------ 提煉所

    public void openRefiner(Player p) {
        List<Component> lines = new ArrayList<>();
        lines.add(t("提煉師：把寶石交給我，寶石會消失，我會退還它累計花費的全部魔法石。重複的傳奇腰帶也可以交給我換中階魔法石。", NamedTextColor.GRAY));
        List<ActionButton> bs = new ArrayList<>();
        for (var g : gemsOf(p)) {
            Skills.Def def = Skills.get(g.skill());
            if (def == null) continue;
            final String uid = g.uid();
            bs.add(btn(p, withIcon(p, g.skill(), Component.text(def.name() + " Lv " + g.level() + "　退 " + g.low() + "／" + g.mid() + "／" + g.high(), NamedTextColor.GOLD)),
                    "退還 初階 " + g.low() + "、中階 " + g.mid() + "、高階 " + g.high(), 220, who -> refineConfirm(who, uid)));
        }
        if (bs.isEmpty()) lines.add(t("你身上沒有技能寶石。", NamedTextColor.YELLOW));
        var inv0 = p.getInventory().getStorageContents();
        for (int i = 0; i < inv0.length; i++) {
            String bid = plugin.gear().beltIdOf(inv0[i]);
            var bdef = bid == null ? null : com.magicsurvival.core.Belts.get(bid);
            if (bdef == null) continue;
            final int slot = i;
            final org.bukkit.inventory.ItemStack snap = inv0[i].clone();
            bs.add(btn(p, Component.text("提煉傳奇腰帶「" + bdef.name() + "」　換中階 ×" + BELT_REFINE_MID, NamedTextColor.GOLD),
                    "腰帶會消失，換 " + BELT_REFINE_MID + " 顆中階魔法石", 220, who -> refineBeltConfirm(who, slot, snap, bdef.name())));
        }
        int dia = countDiamonds(p);
        lines.add(t("鑽石提煉【暫定】：一顆鑽石換 " + DIA_MIN + "～" + DIA_MAX + " 顆初階魔法石。你身上有 " + dia + " 顆鑽石。", NamedTextColor.AQUA));
        bs.add(btn(p, Component.text("提煉 1 顆鑽石", dia > 0 ? NamedTextColor.AQUA : NamedTextColor.DARK_GRAY),
                dia > 0 ? "消耗 1 顆鑽石" : "身上沒有鑽石", 220, who -> refineDiamond(who, 1)));
        if (dia > 1) bs.add(btn(p, Component.text("全部提煉（" + dia + " 顆）", NamedTextColor.AQUA), "消耗身上所有鑽石", 220,
                who -> refineDiamond(who, countDiamonds(who))));
        show(p, Component.text("提煉所", NamedTextColor.GOLD), lines, bs, 1, null);
    }

    /** 重複的傳奇腰帶交給提煉師：腰帶消失，換中階魔法石。 */
    private static final int BELT_REFINE_MID = 5;

    private void refineBeltConfirm(Player p, int slot, org.bukkit.inventory.ItemStack snap, String name) {
        List<Component> lines = new ArrayList<>();
        lines.add(t("確定要提煉傳奇腰帶「" + name + "」嗎？", NamedTextColor.RED));
        lines.add(t("腰帶會永遠消失，換到中階魔法石 ×" + BELT_REFINE_MID + "。", NamedTextColor.YELLOW));
        List<ActionButton> bs = new ArrayList<>();
        bs.add(btn(p, "確定提煉", NamedTextColor.RED, null, 160, who -> {
            PlayerData d = plugin.data().get(who);
            var cur = who.getInventory().getItem(slot);
            if (d == null || cur == null || !cur.isSimilar(snap) || plugin.gear().beltIdOf(cur) == null) { openRefiner(who); return; }
            cur.setAmount(cur.getAmount() - 1);
            who.getInventory().setItem(slot, cur.getAmount() <= 0 ? null : cur);
            d.addStones("mid", BELT_REFINE_MID);
            who.playSound(who.getLocation(), Sound.BLOCK_ANVIL_USE, 0.6f, 1.3f);
            who.sendMessage(t("提煉完成，得到中階魔法石 ×" + BELT_REFINE_MID + "。", NamedTextColor.GREEN));
            plugin.sidebar().update(who);
            openRefiner(who);
        }));
        bs.add(btn(p, "取消", NamedTextColor.GRAY, null, 160, who -> openRefiner(who)));
        show(p, Component.text("提煉所", NamedTextColor.GOLD), lines, bs, 2, null);
    }

    /** 鑽石提煉【暫定】：可升級的提煉器還沒設計，先由提煉師代為提煉，等於最低等級的提煉器（只出初階）。 */
    private static final int DIA_MIN = 2, DIA_MAX = 5;

    private int countDiamonds(Player p) {
        int n = 0;
        for (org.bukkit.inventory.ItemStack it : p.getInventory().getStorageContents()) {
            if (it != null && it.getType() == org.bukkit.Material.DIAMOND && !it.hasItemMeta()) n += it.getAmount();
        }
        return n;
    }

    private void refineDiamond(Player p, int want) {
        PlayerData d = plugin.data().get(p);
        if (d == null || want <= 0) { openRefiner(p); return; }
        int left = want, used = 0;
        org.bukkit.inventory.ItemStack[] inv = p.getInventory().getStorageContents();
        for (int i = 0; i < inv.length && left > 0; i++) {
            var it = inv[i];
            if (it == null || it.getType() != org.bukkit.Material.DIAMOND || it.hasItemMeta()) continue;
            int take = Math.min(left, it.getAmount());
            it.setAmount(it.getAmount() - take);
            left -= take;
            used += take;
        }
        p.getInventory().setStorageContents(inv);
        if (used <= 0) { openRefiner(p); return; }
        java.util.Random r = new java.util.Random();
        int got = 0;
        for (int i = 0; i < used; i++) got += DIA_MIN + r.nextInt(DIA_MAX - DIA_MIN + 1);
        d.addStones("low", got);
        p.playSound(p.getLocation(), Sound.BLOCK_BLASTFURNACE_FIRE_CRACKLE, 0.8f, 1.2f);
        p.sendMessage(t("提煉了 " + used + " 顆鑽石，得到初階魔法石 ×" + got + "。", NamedTextColor.GREEN));
        plugin.guide().event(p, "refine");
        plugin.sidebar().update(p);
        openRefiner(p);
    }

    private void refineConfirm(Player p, String uid) {
        int slot = slotOfGem(p, uid);
        if (slot < 0) return;
        var g = com.magicsurvival.core.Gems.read(p.getInventory().getItem(slot));
        Skills.Def def = g == null ? null : Skills.get(g.skill());
        if (def == null) return;
        List<Component> lines = new ArrayList<>();
        lines.add(t("確定要提煉「" + def.name() + "寶石 Lv " + g.level() + "」嗎？", NamedTextColor.RED));
        lines.add(t("寶石會永遠消失，退還 初階 " + g.low() + "、中階 " + g.mid() + "、高階 " + g.high() + " 魔法石。", NamedTextColor.YELLOW));
        List<ActionButton> bs = new ArrayList<>();
        bs.add(btn(p, "確定提煉", NamedTextColor.RED, null, 160, who -> {
            PlayerData d = plugin.data().get(who);
            int s2 = slotOfGem(who, uid);
            if (d == null || s2 < 0) return;
            var g2 = com.magicsurvival.core.Gems.read(who.getInventory().getItem(s2));
            if (g2 == null) return;
            who.getInventory().setItem(s2, null);
            d.addStones("low", g2.low());
            d.addStones("mid", g2.mid());
            d.addStones("high", g2.high());
            who.playSound(who.getLocation(), Sound.BLOCK_ANVIL_USE, 0.6f, 1.3f);
            who.sendMessage(t("提煉完成，退還 初階 " + g2.low() + "、中階 " + g2.mid() + "、高階 " + g2.high() + " 魔法石。", NamedTextColor.GREEN));
            openRefiner(who);
        }));
        bs.add(btn(p, "取消", NamedTextColor.GRAY, null, 160, who -> openRefiner(who)));
        show(p, Component.text("提煉確認", NamedTextColor.RED), lines, bs, 2, null);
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
