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

    /** 組出標題字串：負空白 n 像素（二進位組合 U+E400 起的負空白字元）。 */
    private static void back(StringBuilder sb, int n) {
        for (int k = 0; k < 10; k++) {
            if ((n & (1 << k)) != 0) sb.append(Character.toString(0xE400 + k));
        }
    }

    /**
     * 標題：背景圖被切成 4x2 小塊（原版字型單張不能超過 256 像素），逐塊拼回去。
     * 每塊字元的前進寬度比圖寬多 1 像素，所以每塊後面退 1 像素；第二排前先退回整排寬度。
     * 沒載入材質包時只會看到幾個方框，不影響操作。
     */
    private static Component title() {
        StringBuilder sb = new StringBuilder();
        back(sb, (BG_WIDTH - 176) / 2 + 8);      // 標題起點在介面左邊 8 像素處
        for (int r = 0; r < 2; r++) {
            for (int c = 0; c < 4; c++) {
                sb.append(Character.toString(0xE510 + r * 4 + c));
                back(sb, 1);
            }
            if (r == 0) back(sb, BG_WIDTH);
        }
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
