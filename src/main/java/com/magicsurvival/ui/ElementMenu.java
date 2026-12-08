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
    public static final int SLOT_FIRE = 4;

    private final Inventory inv;

    public ElementMenu() {
        inv = Bukkit.createInventory(this, 9, Component.text("選擇你的元素"));
        ItemStack fire = new ItemStack(Material.BLAZE_POWDER);
        ItemMeta meta = fire.getItemMeta();
        meta.displayName(Component.text("火系", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("測試版唯一的元素", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("點擊選擇", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false)));
        fire.setItemMeta(meta);
        inv.setItem(SLOT_FIRE, fire);
    }

    @Override
    public Inventory getInventory() {
        return inv;
    }

    public static void open(Player p) {
        p.openInventory(new ElementMenu().getInventory());
    }
}
