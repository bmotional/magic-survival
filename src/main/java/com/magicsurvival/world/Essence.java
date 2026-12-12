package com.magicsurvival.world;

import com.magicsurvival.core.Elements;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;

import java.util.List;

/** 元素精華（設計書：只做掉落與兌換昇華點；兌換尚未開放）。 */
public final class Essence {
    /** 在該元素的生態域裡，精華掉率倍率（設計書【定稿】×2；野怪掉精華做出來時乘上）。 */
    public static final double ZONE_MULT = 2.0;
    private static NamespacedKey key;

    private Essence() {}

    public static void init(Plugin plugin) { key = new NamespacedKey(plugin, "essence"); }

    static Material icon(String el) {
        return switch (el) {
            case "fire" -> Material.BLAZE_POWDER;
            case "ice" -> Material.PRISMARINE_CRYSTALS;
            case "lightning" -> Material.GLOWSTONE_DUST;
            case "earth" -> Material.FLINT;
            case "poison" -> Material.FERMENTED_SPIDER_EYE;
            default -> Material.GHAST_TEAR;
        };
    }

    public static ItemStack create(String el, int amount) {
        ItemStack it = new ItemStack(icon(el), Math.max(1, amount));
        var meta = it.getItemMeta();
        meta.customName(Component.text(Elements.name(el) + "元素精華", Elements.color(el)).decoration(TextDecoration.ITALIC, false));
        meta.lore(List.of(
                Component.text("從水晶洞窟的元素晶石採到的精華。", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("之後可以兌換昇華點（尚未開放）。", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false)));
        meta.setEnchantmentGlintOverride(true);
        if (key != null) meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, el);
        it.setItemMeta(meta);
        return it;
    }
}
