package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

/** 魔法陣：測試期以末影之眼加自訂標記代替，原版行為由 CircleListener 取消。 */
public final class MagicCircle {
    private static NamespacedKey key;
    /** 材質包裡的物品外觀：assets/magicsurvival/items/magic_circle.json */
    private static final NamespacedKey MODEL = new NamespacedKey("magicsurvival", "magic_circle");

    private MagicCircle() {}

    public static void init(MagicSurvivalPlugin plugin) {
        key = new NamespacedKey(plugin, "magic_circle");
    }

    public static ItemStack create() {
        ItemStack item = new ItemStack(Material.ENDER_EYE);
        ItemMeta meta = item.getItemMeta();
        meta.displayName(Component.text("魔法陣", NamedTextColor.LIGHT_PURPLE)
                .decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("左鍵：平 A", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("技能請用技能寶石（左鍵施放）", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Q：我的寶石　F：天賦", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("Shift + F：回主城", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        meta.setMaxStackSize(1);
        meta.setItemModel(MODEL);
        meta.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        item.setItemMeta(meta);
        return item;
    }

    public static boolean is(ItemStack item) {
        if (item == null || item.getType() != Material.ENDER_EYE || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    public static boolean has(Player p) {
        for (ItemStack s : p.getInventory().getContents()) {
            if (is(s)) return true;
        }
        return false;
    }

    /** 只保留背包裡最前面（最舊）的一個魔法陣，其餘清除；沒有就補一個。 */
    public static void dedupe(Player p) {
        org.bukkit.inventory.PlayerInventory inv = p.getInventory();
        ItemStack[] contents = inv.getContents();
        boolean kept = false;
        for (int i = 0; i < contents.length; i++) {
            ItemStack s = contents[i];
            if (!is(s)) continue;
            if (!kept) {
                kept = true;
                boolean changed = false;
                if (s.getAmount() > 1) {
                    s.setAmount(1);
                    changed = true;
                }
                // 舊版發出的魔法陣沒有自訂外觀，順手補上
                ItemMeta m = s.getItemMeta();
                if (!MODEL.equals(m.hasItemModel() ? m.getItemModel() : null)) {
                    m.setItemModel(MODEL);
                    s.setItemMeta(m);
                    changed = true;
                }
                if (changed) inv.setItem(i, s);
            } else {
                inv.setItem(i, null);
            }
        }
        if (is(p.getItemOnCursor())) {
            if (kept) {
                p.setItemOnCursor(null);
            } else {
                kept = true;
            }
        }
        if (!kept) {
            inv.addItem(create());
        }
    }

    /** 沒有魔法陣才發。回傳是否有發。 */
    public static boolean giveIfMissing(Player p) {
        if (has(p)) return false;
        p.getInventory().addItem(create());
        return true;
    }
}
