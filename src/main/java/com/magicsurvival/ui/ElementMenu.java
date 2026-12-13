package com.magicsurvival.ui;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.Elements;
import com.magicsurvival.data.PlayerData;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Sound;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/**
 * 選擇元素的介面：改用原版「對話框」，沒有物品格、不會出現背包，也不能用 Esc 關掉。
 * 測試版只有火系。大圖示是自訂字型字元（見 tools/gen_icons.py 的 make_gui）。
 */
public final class ElementMenu {
    private static final Key GUI_FONT = Key.key("magicsurvival", "gui");

    private ElementMenu() {}

    public static void open(MagicSurvivalPlugin plugin, Player p) {
        open(plugin, p, false);
    }

    /** 劇情序章：右鍵根脈石碑（可以按 Esc 關掉，再點一次石碑就好）。 */
    public static void openStele(MagicSurvivalPlugin plugin, Player p, String stele) {
        open(plugin, p, false, true, stele);
    }

    /** 劇情序章：右鍵先知薇拉。hint＝這一步具體要做的事，放在最上面。隨時能換，入門寶石跟著換。 */
    public static void openVera(MagicSurvivalPlugin plugin, Player p, String hint) {
        open(plugin, p, false, true, "vera:" + hint);
    }

    /** reselect＝在主城更換主修元素（可以按 Esc 關掉；有冷卻）。 */
    public static void open(MagicSurvivalPlugin plugin, Player p, boolean reselect) {
        open(plugin, p, reselect, reselect, null);
    }

    private static void open(MagicSurvivalPlugin plugin, Player p, boolean reselect, boolean escapable, String stele) {
        PlayerData d = plugin.data().get(p);
        Component icon = Component.text(Character.toString(0xE600)).font(GUI_FONT).color(NamedTextColor.WHITE);
        // 大圖示比一行文字高，後面補空行把位置留出來（每行 9 像素，圖高 72）
        Component iconBlock = icon.append(Component.text("\n".repeat(8)));

        List<ActionButton> buttons = new ArrayList<>();
        for (String el : Elements.PLAYABLE) {
            boolean now = d != null && el.equals(d.element);
            buttons.add(ActionButton.create(
                    Component.text(Elements.name(el) + "系　" + (now ? "（目前主修）" : "選擇"), Elements.color(el)),
                    Component.text(blurb(el)),
                    200,
                    DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player who) choose(plugin, who, el, reselect);
                    }, ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).build())));
        }

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text(reselect ? "更換主修元素" : "選擇你的主修元素", NamedTextColor.GOLD)
                                .decoration(TextDecoration.BOLD, true))
                        .canCloseWithEscape(escapable)
                        .body(List.of(
                                DialogBody.plainMessage(stele == null ? Component.empty()
                                        : stele.startsWith("vera:") ? Component.text("現在要做的事：" + stele.substring(5), NamedTextColor.YELLOW)
                                        .append(Component.text("\n\n【先知薇拉】想試試別的風格？序章裡隨時對我按右鍵就能換主修，手上的入門寶石會一起換成新元素的，等級和輔助都保留。不換就按 Esc 關掉。", NamedTextColor.WHITE))
                                        : Component.text("你把手放上" + Elements.name(stele) + "之根脈。六條根脈任選一條，序章裡隨時對先知薇拉按右鍵也能換。", Elements.color(stele)), 300),
                                DialogBody.plainMessage(Component.text("主修元素決定魔法陣平 A 的元素。和主修相同的寶石有增傷與魔力折扣，其他元素的寶石照樣能用。", NamedTextColor.GRAY), 300),
                                DialogBody.plainMessage(iconBlock, 300),
                                DialogBody.plainMessage(Component.text("元素相剋是雙向的：火 ↔ 冰、風暴 ↔ 地，互剋的雙方對彼此傷害都 +25%；毒、召喚不剋也不被剋", NamedTextColor.YELLOW), 300)))
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).build()));
        p.showDialog(dialog);
    }

    private static String blurb(String el) {
        return switch (el) {
            case "fire" -> "爆發與範圍傷害，附帶燃燒";
            case "ice" -> "控場與緩速，穩定輸出";
            case "lightning" -> "速度、連鎖與位移，來去如風";
            case "earth" -> "防禦、重擊與地形，搭配光環";
            case "poison" -> "中毒持續傷害、傳染與腐蝕，越拖越痛";
            case "summon" -> "召喚幫手替你作戰，自己躲在後面";
            default -> "";
        };
    }

    private static final long RESELECT_COOLDOWN_MS = 5 * 60_000L;

    private static void choose(MagicSurvivalPlugin plugin, Player p, String element, boolean reselect) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        if (element.equals(d.element)) {
            p.sendMessage(Component.text("你本來就是" + Elements.name(element) + "系主修。", NamedTextColor.GRAY));
            return;
        }
        if (reselect) {
            if (!plugin.cityBuilder().isCity(p.getWorld())) {
                p.sendMessage(Component.text("只能在主城更換主修元素。", NamedTextColor.RED));
                return;
            }
            long left = d.elementChangedMs + RESELECT_COOLDOWN_MS - System.currentTimeMillis();
            if (left > 0) {
                p.sendMessage(Component.text("還要等 " + (left / 1000 + 1) + " 秒才能再次更換主修元素。", NamedTextColor.RED));
                return;
            }
            d.elementChangedMs = System.currentTimeMillis();
        }
        d.element = element;
        p.playSound(p.getLocation(), "ice".equals(element) ? Sound.BLOCK_AMETHYST_BLOCK_CHIME : Sound.ITEM_FIRECHARGE_USE, 1f, 1f);
        p.sendMessage(Component.text("你的主修元素是" + Elements.name(element) + "系。", Elements.color(element)));
        plugin.sidebar().update(p);
        // 入門寶石改在劇情序章第 4 步給；旅者日誌在序章通關時給
        if (!reselect) {
            if (plugin.story() != null && plugin.story().inRun(p)) plugin.story().onElementChosen(p);
            else if (plugin.story() != null && plugin.story().cleared(d)) plugin.guide().giveJournal(p);
        }
    }
}
