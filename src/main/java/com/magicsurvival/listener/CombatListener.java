package com.magicsurvival.listener;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerRespawnEvent;

/** 虛擬血量：把原版傷害與回血都接到 StatsService。 */
public class CombatListener implements Listener {
    private final MagicSurvivalPlugin plugin;

    public CombatListener(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        if (d.god) {
            e.setCancelled(true);
            return;
        }
        double amount = e.getFinalDamage();
        if (e instanceof org.bukkit.event.entity.EntityDamageByEntityEvent be) {
            double w = plugin.wild().incomingDamage(be.getDamager(), d, p);
            if (w >= 0) amount = w;     // 野外魔物：固定傷害 ＋ 元素相剋
        }
        // 原版血量不扣，真正的傷害交給虛擬血量（擊退與受傷動畫仍保留）
        e.setDamage(0);
        plugin.stats().damage(p, amount);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRegain(EntityRegainHealthEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        EntityRegainHealthEvent.RegainReason r = e.getRegainReason();
        e.setCancelled(true);
        if (r == EntityRegainHealthEvent.RegainReason.SATIATED
                || r == EntityRegainHealthEvent.RegainReason.REGEN) {
            return; // 原版自然回血關閉，改由插件回復
        }
        PlayerData d = plugin.data().get(p);
        if (d != null) {
            plugin.stats().heal(p, e.getAmount() * d.maxHp() / 20.0);
        }
    }

    /** 保險：萬一真的死亡（例如其他插件），也一律回主城、不掉物品。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent e) {
        e.setKeepInventory(true);
        e.setKeepLevel(true);
        e.getDrops().clear();
        e.setDroppedExp(0);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        e.setRespawnLocation(plugin.city().city());
        PlayerData d = plugin.data().get(p);
        if (d != null) {
            d.hp = d.maxHp();
            d.mana = d.maxMana();
            d.lastCombatMs = 0;
        }
        plugin.getServer().getScheduler().runTask(plugin, () -> plugin.stats().fill(p));
    }
}
