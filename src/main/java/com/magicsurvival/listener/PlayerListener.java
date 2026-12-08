package com.magicsurvival.listener;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.MagicCircle;
import com.magicsurvival.data.PlayerData;
import com.magicsurvival.ui.ElementMenu;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerResourcePackStatusEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 進出服務、元素選擇介面、未選元素不能出主城。 */
public class PlayerListener implements Listener {
    private final MagicSurvivalPlugin plugin;
    private final Map<UUID, Long> warned = new HashMap<>();

    public PlayerListener(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        plugin.setupPlayer(e.getPlayer());
    }

    /** 材質包載入成功就改用圓球顯示，失敗或拒絕則維持文字魔力條。 */
    @EventHandler
    public void onPackStatus(PlayerResourcePackStatusEvent e) {
        PlayerResourcePackStatusEvent.Status st = e.getStatus();
        if (st == PlayerResourcePackStatusEvent.Status.SUCCESSFULLY_LOADED) {
            plugin.stats().setPackLoaded(e.getPlayer(), true);
        } else if (st == PlayerResourcePackStatusEvent.Status.DECLINED
                || st == PlayerResourcePackStatusEvent.Status.FAILED_DOWNLOAD
                || st == PlayerResourcePackStatusEvent.Status.FAILED_RELOAD
                || st == PlayerResourcePackStatusEvent.Status.INVALID_URL
                || st == PlayerResourcePackStatusEvent.Status.DISCARDED) {
            plugin.stats().setPackLoaded(e.getPlayer(), false);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        plugin.city().cancelCast(p, null);
        plugin.stats().forget(p);
        plugin.sidebar().remove(p);
        plugin.data().unload(p);
        warned.remove(p.getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent e) {
        if (!e.hasChangedPosition()) return;
        Player p = e.getPlayer();
        PlayerData d = plugin.data().get(p);
        if (d == null || !d.element.isEmpty()) return;
        Location to = e.getTo();
        if (plugin.city().inCityRange(to)) return;
        e.setCancelled(true);
        plugin.city().teleportToCity(p);
        long now = System.currentTimeMillis();
        Long last = warned.get(p.getUniqueId());
        if (last == null || now - last > 3000) {
            warned.put(p.getUniqueId(), now);
            p.sendMessage(Component.text("請先選擇元素，才能離開主城。", NamedTextColor.RED));
        }
    }

    @EventHandler
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof ElementMenu)) return;
        e.setCancelled(true);
        if (e.getClickedInventory() == null || e.getClickedInventory() != e.getView().getTopInventory()) return;
        if (e.getSlot() != ElementMenu.SLOT_FIRE) return;
        Player p = (Player) e.getWhoClicked();
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        d.element = "fire";
        p.closeInventory();
        p.playSound(p.getLocation(), Sound.ITEM_FIRECHARGE_USE, 1f, 1f);
        p.sendMessage(Component.text("你選擇了火系，現在可以離開主城了。", NamedTextColor.GOLD));
        plugin.sidebar().update(p);
    }

    /** 沒選元素就關掉介面時，下一刻重新打開。 */
    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof ElementMenu)) return;
        if (!(e.getPlayer() instanceof Player p)) return;
        PlayerData d = plugin.data().get(p);
        if (d == null || !d.element.isEmpty()) return;
        plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
            PlayerData now = plugin.data().get(p);
            if (p.isOnline() && now != null && now.element.isEmpty()) {
                ElementMenu.open(p);
            }
        }, 2L);
    }
}
