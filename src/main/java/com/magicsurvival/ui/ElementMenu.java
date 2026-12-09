package com.magicsurvival.ui;

import com.magicsurvival.MagicSurvivalPlugin;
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

import java.util.List;

/**
 * 選擇元素的介面：改用原版「對話框」，沒有物品格、不會出現背包，也不能用 Esc 關掉。
 * 測試版只有火系。大圖示是自訂字型字元（見 tools/gen_icons.py 的 make_gui）。
 */
public final class ElementMenu {
    private static final Key GUI_FONT = Key.key("magicsurvival", "gui");

    private ElementMenu() {}

    public static void open(MagicSurvivalPlugin plugin, Player p) {
        Component icon = Component.text(Character.toString(0xE600)).font(GUI_FONT).color(NamedTextColor.WHITE);
        // 大圖示比一行文字高，後面補空行把位置留出來（每行 9 像素，圖高 72）
        Component iconBlock = icon.append(Component.text("\n".repeat(8)));

        ActionButton fire = ActionButton.create(
                Component.text("火系　選擇", NamedTextColor.GOLD),
                Component.text("測試版唯一的元素"),
                200,
                DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player who) choose(plugin, who, "fire");
                }, ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).build()));

        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("選擇你的元素", NamedTextColor.GOLD)
                                .decoration(TextDecoration.BOLD, true))
                        .canCloseWithEscape(false)
                        .body(List.of(
                                DialogBody.plainMessage(Component.text("離開主城前，先選擇你要修習的元素。", NamedTextColor.GRAY), 300),
                                DialogBody.plainMessage(iconBlock, 300),
                                DialogBody.plainMessage(Component.text("火系：爆發與範圍傷害", NamedTextColor.YELLOW), 300)))
                        .build())
                .type(DialogType.multiAction(List.of(fire)).columns(1).build()));
        p.showDialog(dialog);
    }

    private static void choose(MagicSurvivalPlugin plugin, Player p, String element) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        d.element = element;
        p.playSound(p.getLocation(), Sound.ITEM_FIRECHARGE_USE, 1f, 1f);
        p.sendMessage(Component.text("你選擇了火系，現在可以離開主城了。", NamedTextColor.GOLD));
        plugin.sidebar().update(p);
    }
}
