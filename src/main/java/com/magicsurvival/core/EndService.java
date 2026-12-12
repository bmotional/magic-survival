package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.boss.DragonBattle;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

/**
 * 封測定案：移除終界龍。
 * 第一次進終界就沒有龍：出口傳送門直接開好、龍蛋直接放在傳送門上、第一個終界折躍門直接出現；
 * 在傳送門上放終界水晶（重生龍）會被擋下。
 * 原版沒有公開的開關，所以這裡用反射把「龍已經打過」的狀態寫進去；反射失敗時改成每 5 秒清掉龍、擋下龍生成。
 */
public class EndService implements Listener {
    private final MagicSurvivalPlugin plugin;
    private boolean warned = false;

    public EndService(MagicSurvivalPlugin plugin) { this.plugin = plugin; }

    private boolean enabled() { return plugin.getConfig().getBoolean("end.remove-dragon", true); }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (!enabled()) return;
            for (World w : Bukkit.getWorlds()) {
                if (w.getEnvironment() == World.Environment.THE_END) apply(w);
            }
        }, 60L, 100L);
    }

    @EventHandler
    public void onEnter(PlayerChangedWorldEvent e) {
        World w = e.getPlayer().getWorld();
        if (!enabled() || w.getEnvironment() != World.Environment.THE_END) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> apply(w), 1L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> apply(w), 40L);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        if (enabled() && e.getEntityType() == EntityType.ENDER_DRAGON
                && e.getLocation().getWorld().getEnvironment() == World.Environment.THE_END
                && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.COMMAND
                && e.getSpawnReason() != CreatureSpawnEvent.SpawnReason.SPAWNER_EGG) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCrystal(EntityPlaceEvent e) {
        if (!enabled() || e.getEntityType() != EntityType.END_CRYSTAL) return;
        World w = e.getBlock().getWorld();
        if (w.getEnvironment() != World.Environment.THE_END) return;
        Location c = portal(w);
        int px = c == null ? 0 : c.getBlockX(), pz = c == null ? 0 : c.getBlockZ();
        Block b = e.getBlock();
        if (Math.abs(b.getX() - px) <= 8 && Math.abs(b.getZ() - pz) <= 8) {
            e.setCancelled(true);
            Player p = e.getPlayer();
            if (p != null) p.sendMessage(Component.text("這個伺服器沒有終界龍，傳送門上不能放終界水晶。", NamedTextColor.YELLOW));
        }
    }

    private static Location portal(World w) {
        DragonBattle b = w.getEnderDragonBattle();
        return b == null ? null : b.getEndPortalLocation();
    }

    /** 每次都可以重跑：只有還沒做的步驟才會真的動手。 */
    public void apply(World w) {
        DragonBattle b = w.getEnderDragonBattle();
        if (b == null) return;
        for (EnderDragon d : w.getEntitiesByClass(EnderDragon.class)) d.remove();
        try { b.getBossBar().setVisible(false); b.getBossBar().removeAll(); } catch (Throwable ignored) {}
        try {
            if (b.getRespawnPhase() != DragonBattle.RespawnPhase.NONE) b.setRespawnPhase(DragonBattle.RespawnPhase.NONE);
        } catch (Throwable ignored) {}

        if (!w.isChunkLoaded(0, 0)) return;          // 中央島還沒載入時先不動，等有人進來
        try { b.generateEndPortal(true); } catch (Throwable ex) { warn("開啟出口傳送門", ex); }
        markKilled(b);

        String k = "end." + w.getUID() + ".";
        if (!plugin.getConfig().getBoolean(k + "gateway", false)) {
            if (spawnGateway(b)) {
                plugin.getConfig().set(k + "gateway", true);
                plugin.saveConfig();
            }
        }
        if (!plugin.getConfig().getBoolean(k + "egg", false)) {
            Location p = b.getEndPortalLocation();
            if (p != null) {
                Block top = w.getHighestBlockAt(p.getBlockX(), p.getBlockZ(), HeightMap.MOTION_BLOCKING).getRelative(0, 1, 0);
                if (top.getType().isAir()) top.setType(Material.DRAGON_EGG, false);
                plugin.getConfig().set(k + "egg", true);
                plugin.saveConfig();
                plugin.getLogger().info("終界：已開啟出口傳送門、放好龍蛋（" + top.getX() + "," + top.getY() + "," + top.getZ() + "）");
            }
        }
    }

    /** 把原版戰鬥狀態寫成「龍已經被打過」，原版就不會再生龍。 */
    private void markKilled(DragonBattle b) {
        try {
            Method m = b.getClass().getMethod("setPreviouslyKilled", boolean.class);
            m.invoke(b, true);
        } catch (Throwable ignored) {}
        try {
            Object fight = handle(b);
            if (fight == null) return;
            setField(fight, "dragonKilled", true);
            setField(fight, "previouslyKilled", true);
            Field f = findField(fight.getClass(), "dragonUUID");
            if (f != null) f.set(fight, null);
        } catch (Throwable ex) {
            warn("寫入終界龍狀態", ex);
        }
    }

    private boolean spawnGateway(DragonBattle b) {
        try {
            Method count = b.getClass().getMethod("getGatewayCount");
            if (((Number) count.invoke(b)).intValue() > 0) return true;
        } catch (Throwable ignored) {}
        try {
            b.getClass().getMethod("spawnNewGateway").invoke(b);
            return true;
        } catch (Throwable ignored) {}
        try {
            Object fight = handle(b);
            if (fight != null) {
                Method m = fight.getClass().getDeclaredMethod("spawnNewGateway");
                m.setAccessible(true);
                m.invoke(fight);
                return true;
            }
        } catch (Throwable ex) {
            warn("產生終界折躍門", ex);
        }
        return false;
    }

    private static Object handle(DragonBattle b) throws Exception {
        Field f = findField(b.getClass(), "handle");
        return f == null ? null : f.get(b);
    }

    private static void setField(Object o, String name, boolean v) throws Exception {
        Field f = findField(o.getClass(), name);
        if (f != null) f.setBoolean(o, v);
    }

    private static Field findField(Class<?> c, String name) {
        for (Class<?> k = c; k != null; k = k.getSuperclass()) {
            try {
                Field f = k.getDeclaredField(name);
                f.setAccessible(true);
                return f;
            } catch (NoSuchFieldException ignored) {}
        }
        return null;
    }

    private void warn(String what, Throwable ex) {
        if (warned) return;
        warned = true;
        plugin.getLogger().warning("終界：" + what + "失敗（改用每 5 秒清龍）：" + ex);
    }
}
