package com.magicsurvival.listener;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.MagicCircle;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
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
        if (plugin.story() != null && plugin.story().inRun(p)) return;     // 劇情第一章裡才選主修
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
}
