package com.magicsurvival.ui;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

import java.util.List;

/** 選擇元素的介面。測試版只有火系。 */
public class ElementMenu implements InventoryHolder {
    /** 3 排箱子的正中央格子，剛好落在背景圖安靜的中央區。 */
    public static final int SLOT_FIRE = 13;
    /** 背景圖寬度（遊戲像素），與 tools/gen_icons.py 的輸出一致；箱子介面寬 176，背景置中。 */
    private static final int BG_WIDTH = 268;

    private final Inventory inv;

    public ElementMenu() {
        inv = Bukkit.createInventory(this, 27, title());
        ItemStack fire = new ItemStack(Material.BLAZE_POWDER);
        ItemMeta meta = fire.getItemMeta();
        meta.setItemModel(new org.bukkit.NamespacedKey("magicsurvival", "element_fire"));
        meta.displayName(Component.text("火系", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("測試版唯一的元素", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("點擊選擇", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)));
        fire.setItemMeta(meta);
        inv.setItem(SLOT_FIRE, fire);
    }

    /** 標題：先用負空白退到背景圖的左緣，再放背景字元。沒載入材質包時只會看到幾個方框，不影響操作。 */
    private static Component title() {
        int back = (BG_WIDTH - 176) / 2 + 8;     // 標題起點在介面左邊 8 像素處
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < 10; k++) {
            if ((back & (1 << k)) != 0) sb.append(Character.toString(0xE400 + k));
        }
        sb.append(Character.toString(0xE500));
        return Component.text(sb.toString())
                .font(net.kyori.adventure.key.Key.key("magicsurvival", "gui"))
                .color(NamedTextColor.WHITE);
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }

    public static void open(Player p) {
        p.openInventory(new ElementMenu().getInventory());
    }
}
