package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * 小地圖已拿掉（2026-12-13 使用者定案：暫不考慮，封測後也不加，原因見設計書）。
 * 這裡只負責清掉舊版發出去的「小地圖／大地圖」物品：玩家上線、打開箱子、撿起掉落物時，
 * 有舊標記的地圖直接移除，不會留下壞掉的空白地圖。
 */
public class MinimapCleanup implements Listener {
    private final NamespacedKey key;

    public MinimapCleanup(MagicSurvivalPlugin plugin) {
        this.key = new NamespacedKey(plugin, "minimap");
    }

    public void start() {
        for (Player p : Bukkit.getOnlinePlayers()) clean(p);
    }

    private boolean old(ItemStack it) {
        return it != null && it.getType() == Material.FILLED_MAP && it.hasItemMeta()
                && it.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    private void clean(Inventory inv) {
        if (inv == null) return;
        ItemStack[] items = inv.getContents();
        for (int i = 0; i < items.length; i++) {
            if (old(items[i])) inv.setItem(i, null);
        }
    }

    private void clean(Player p) {
        clean(p.getInventory());
        clean(p.getEnderChest());
        if (old(p.getItemOnCursor())) p.setItemOnCursor(null);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        clean(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onOpen(InventoryOpenEvent e) {
        clean(e.getInventory());
        if (e.getPlayer() instanceof Player p) clean(p);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onPickup(EntityPickupItemEvent e) {
        if (old(e.getItem().getItemStack())) {
            e.setCancelled(true);
            e.getItem().remove();
        }
    }
}
