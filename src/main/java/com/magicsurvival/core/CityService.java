package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.FileConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 主城：位置、重生、未選元素的出城限制、回城詠唱。 */
public class CityService {
    private final MagicSurvivalPlugin plugin;
    private final Map<UUID, BukkitTask> casts = new HashMap<>();

    public CityService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    public Location city() {
        FileConfiguration c = plugin.getConfig();
        String name = c.getString("city.world", "");
        World w = name.isEmpty() ? null : Bukkit.getWorld(name);
        if (w == null) {
            return Bukkit.getWorlds().get(0).getSpawnLocation();
        }
        return new Location(w, c.getDouble("city.x"), c.getDouble("city.y"), c.getDouble("city.z"),
                (float) c.getDouble("city.yaw"), (float) c.getDouble("city.pitch"));
    }

    public void setCity(Location l) {
        FileConfiguration c = plugin.getConfig();
        c.set("city.world", l.getWorld().getName());
        c.set("city.x", l.getX());
        c.set("city.y", l.getY());
        c.set("city.z", l.getZ());
        c.set("city.yaw", l.getYaw());
        c.set("city.pitch", l.getPitch());
        plugin.saveConfig();
    }

    public double radius() {
        return plugin.getConfig().getDouble("city.radius", 48);
    }

    public boolean inCityRange(Location l) {
        Location c = city();
        if (l.getWorld() == null || !l.getWorld().equals(c.getWorld())) return false;
        double dx = l.getX() - c.getX();
        double dz = l.getZ() - c.getZ();
        double r = radius();
        return dx * dx + dz * dz <= r * r;
    }

    public void teleportToCity(Player p) {
        p.setFallDistance(0);
        p.setFireTicks(0);
        p.teleport(city());
    }

    /** 離開主城去野外：主世界出生點的地表。 */
    public void goWild(Player p) {
        if (plugin.story() != null && plugin.story().blockExit(p)) return;
        if (plugin.death().blocked(p)) {
            p.sendMessage(Component.text("現在不能傳送。", NamedTextColor.RED));
            return;
        }
        World w = Bukkit.getWorlds().get(0);
        if (w == null || w.getName().equals(CityBuilder.WORLD)) {
            p.sendMessage(Component.text("找不到野外世界。", NamedTextColor.RED));
            return;
        }
        PlayerData d = plugin.data().get(p);
        if (d != null && plugin.stats().inCombat(d)) {
            p.sendMessage(Component.text("戰鬥中無法傳送。", NamedTextColor.RED));
            return;
        }
        Location s = w.getSpawnLocation();
        java.util.Random rnd = new java.util.Random();
        int x = s.getBlockX() + rnd.nextInt(25) - 12, z = s.getBlockZ() + rnd.nextInt(25) - 12;
        int y = w.getHighestBlockYAt(x, z) + 1;
        p.setFallDistance(0);
        p.teleport(new Location(w, x + 0.5, y, z + 0.5));
        p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
        p.sendMessage(Component.text("你來到了野外。想回主城按 Shift+F 詠唱。", NamedTextColor.GRAY));
    }

    /** 主世界死亡（測試版簡化）：直接回主城，狀態補滿，不掉物品。 */
    public void onDeath(Player p) {
        cancelCast(p, null);
        if (plugin.story() != null && plugin.story().handleDeath(p)) return;
        if (plugin.dungeon() != null && plugin.dungeon().handleDeath(p)) return;
        if (plugin.ruins() != null && plugin.ruins().handleDeath(p)) return;
        if (plugin.death() != null && plugin.death().onDeath(p)) return;
        PlayerData d = plugin.data().get(p);
        if (d != null) {
            d.hp = d.maxHp();
            d.mana = d.maxMana();
            d.lastCombatMs = 0;
            plugin.stats().sync(p, d);
        }
        for (PotionEffect e : p.getActivePotionEffects()) {
            p.removePotionEffect(e.getType());
        }
        teleportToCity(p);
        p.sendMessage(Component.text("你倒下了，回到了主城。", NamedTextColor.RED));
    }

    public void startReturnCast(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        if (plugin.death().blocked(p)) {
            p.sendMessage(Component.text(plugin.death().isDowned(p) ? "倒地時不能回城。" : "在靈界不能回城，殺滿亡魂或等人救你。", NamedTextColor.RED));
            return;
        }
        if (casts.containsKey(p.getUniqueId())) {
            p.sendMessage(Component.text("正在詠唱回城中。", NamedTextColor.GRAY));
            return;
        }
        if (d.element.isEmpty()) {
            p.sendMessage(Component.text("請先選擇元素。", NamedTextColor.GRAY));
            return;
        }
        if (plugin.stats().inCombat(d)) {
            p.sendMessage(Component.text("戰鬥中無法回城。", NamedTextColor.RED));
            return;
        }
        if (inCityRange(p.getLocation())) {
            p.sendMessage(Component.text("你已經在主城了。", NamedTextColor.GRAY));
            return;
        }
        final int total = Math.max(1, plugin.getConfig().getInt("return-cast-seconds", 5));
        BukkitTask task = new BukkitRunnable() {
            int left = total;

            @Override
            public void run() {
                if (!p.isOnline()) {
                    casts.remove(p.getUniqueId());
                    cancel();
                    return;
                }
                if (left <= 0) {
                    casts.remove(p.getUniqueId());
                    cancel();
                    teleportToCity(p);
                    p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
                    return;
                }
                p.showTitle(Title.title(Component.empty(),
                        Component.text("回城詠唱 " + left, NamedTextColor.LIGHT_PURPLE),
                        Title.Times.times(Duration.ZERO, Duration.ofMillis(1100), Duration.ZERO)));
                left--;
            }
        }.runTaskTimer(plugin, 0L, 20L);
        casts.put(p.getUniqueId(), task);
    }

    /** 中斷詠唱。reason 不為 null 時通知玩家。 */
    public void cancelCast(Player p, String reason) {
        BukkitTask t = casts.remove(p.getUniqueId());
        if (t == null) return;
        t.cancel();
        p.clearTitle();
        if (reason != null) {
            p.sendMessage(Component.text(reason, NamedTextColor.RED));
        }
    }
}
