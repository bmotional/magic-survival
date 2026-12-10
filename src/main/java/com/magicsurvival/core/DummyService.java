package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Husk;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

/** 測試用的元素訓練假人：用指令或「元素假人蛋」生成，不會動，可以驗證相剋傷害。 */
public final class DummyService implements Listener {
    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey eggKey;

    public DummyService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.eggKey = new NamespacedKey(plugin, "dummy_egg");
    }

    /** 蛋可以選的元素：無元素加上相剋環裡的六個。 */
    public static List<String> kinds() {
        java.util.ArrayList<String> out = new java.util.ArrayList<>();
        out.add("none");
        out.addAll(Elements.ALL);
        return out;
    }

    private static Material eggOf(String el) {
        return switch (el) {
            case "fire" -> Material.BLAZE_SPAWN_EGG;
            case "ice" -> Material.STRAY_SPAWN_EGG;
            case "lightning" -> Material.CREEPER_SPAWN_EGG;
            case "earth" -> Material.ARMADILLO_SPAWN_EGG;
            case "poison" -> Material.CAVE_SPIDER_SPAWN_EGG;
            case "summon" -> Material.EVOKER_SPAWN_EGG;
            default -> Material.HUSK_SPAWN_EGG;
        };
    }

    public static String label(String el) {
        return "none".equals(el) || el.isEmpty() ? "無元素" : Elements.name(el) + "系";
    }

    public ItemStack egg(String el) {
        ItemStack it = new ItemStack(eggOf(el));
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text("元素假人蛋：" + label(el), "none".equals(el) ? NamedTextColor.YELLOW : Elements.color(el))
                .decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(Component.text("對地面右鍵：生成一個不會動的訓練假人", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("用來測試元素相剋傷害（只有創造模式或管理員拿得到）", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false)));
        m.getPersistentDataContainer().set(eggKey, PersistentDataType.STRING, el);
        it.setItemMeta(m);
        return it;
    }

    public Husk spawn(Location at, String el, double hp) {
        return at.getWorld().spawn(at, Husk.class, h -> {
            h.setAI(false);
            h.setSilent(true);
            h.setRemoveWhenFarAway(false);
            h.setPersistent(true);
            h.setFireTicks(0);
            h.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).setBaseValue(hp);
            h.setHealth(hp);
            boolean none = el.isEmpty() || el.equals("none");
            h.customName(Component.text("訓練假人" + (none ? "" : "【" + Elements.name(el) + "】"),
                    none ? NamedTextColor.YELLOW : Elements.color(el)));
            h.setCustomNameVisible(true);
            h.getEquipment().clear();
            plugin.damage().markTarget(h);
            if (!none) plugin.damage().setElement(h, el);
        });
    }

    @EventHandler
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        ItemStack it = e.getItem();
        if (it == null || !it.hasItemMeta()) return;
        String el = it.getItemMeta().getPersistentDataContainer().get(eggKey, PersistentDataType.STRING);
        if (el == null) return;
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (plugin.cityBuilder().isCity(p.getWorld())) {
            p.sendMessage(Component.text("主城不能放假人。", NamedTextColor.YELLOW));
            return;
        }
        Location at = e.getClickedBlock().getRelative(e.getBlockFace()).getLocation().add(0.5, 0, 0.5);
        spawn(at, el, 500);
        if (p.getGameMode() != GameMode.CREATIVE) it.setAmount(it.getAmount() - 1);
    }
}
