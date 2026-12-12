package com.magicsurvival.world;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.Elements;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.WeatherType;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** 元素生態域：生成時塗地表（ZonePainter），進出時顯示名稱、個人天氣、粒子、雷域的閃電。 */
public final class ZoneService implements Listener {
    private final MagicSurvivalPlugin plugin;
    private final Map<UUID, String> inside = new HashMap<>();
    private final Random rng = new Random();
    private int ticks;

    public ZoneService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        Essence.init(plugin);
        World w = Bukkit.getWorlds().get(0);
        Location sp = w.getSpawnLocation();
        Zones.MAIN = new Zones(w.getSeed(), sp.getX(), sp.getZ());
        if (plugin.getConfig().getBoolean("worldgen.zones", true)) {
            w.getPopulators().add(new ZonePainter(Zones.MAIN));
            plugin.getLogger().info("元素生態域：已掛上生成（只影響之後新生成的區塊）。");
        }
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, 10L);
    }

    private void tick() {
        ticks++;
        for (Player p : Bukkit.getOnlinePlayers()) {
            String el = Zones.elementAt(p.getLocation());
            String was = inside.get(p.getUniqueId());
            if (!java.util.Objects.equals(el, was)) {
                if (el == null) {
                    inside.remove(p.getUniqueId());
                    p.resetPlayerWeather();
                    p.sendActionBar(Component.text("離開了" + Zones.name(was), NamedTextColor.GRAY));
                } else {
                    inside.put(p.getUniqueId(), el);
                    p.showTitle(Title.title(Component.text(Zones.name(el), Elements.color(el)),
                            Component.text(Elements.name(el) + "元素生態域・魔物較強、獎勵較好", NamedTextColor.GRAY),
                            Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(1800), Duration.ofMillis(600))));
                    switch (el) {
                        case "ice", "lightning", "poison" -> p.setPlayerWeather(WeatherType.DOWNFALL);
                        default -> p.setPlayerWeather(WeatherType.CLEAR);
                    }
                }
            }
            if (el == null) continue;
            particles(p, el);
            if (el.equals("lightning") && ticks % 16 == 0 && rng.nextDouble() < 0.5) {
                double a = rng.nextDouble() * Math.PI * 2, d = 18 + rng.nextDouble() * 22;
                Location at = p.getLocation().add(Math.cos(a) * d, 0, Math.sin(a) * d);
                at.setY(p.getWorld().getHighestBlockYAt(at) + 1);
                p.getWorld().strikeLightningEffect(at);       // 只有效果，不傷人、不點火
            }
        }
    }

    private void particles(Player p, String el) {
        Location c = p.getLocation().add(0, 1.5, 0);
        Particle pt = switch (el) {
            case "fire" -> Particle.ASH;
            case "ice" -> Particle.SNOWFLAKE;
            case "lightning" -> Particle.ELECTRIC_SPARK;
            case "earth" -> Particle.WHITE_ASH;
            case "poison" -> Particle.SPORE_BLOSSOM_AIR;
            default -> Particle.SOUL;
        };
        p.spawnParticle(pt, c, 6, 6, 3, 6, 0.01);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        inside.remove(e.getPlayer().getUniqueId());
    }

    /** 借地獄生態的域裡，床不會爆炸（保險）。 */
    @EventHandler
    public void onBed(io.papermc.paper.event.player.PlayerBedFailEnterEvent e) {
        if (Zones.elementAt(e.getBed().getLocation()) != null) e.setWillExplode(false);
    }

    /** 管理員查詢：目前所在生態域。 */
    public String describe(Location at) {
        Zones.Hit h = Zones.hitAt(at);
        if (h == null) return "這裡不在元素生態域裡。";
        Zones.Zone z = h.zone();
        return String.format("%s【%s】中心 %.0f, %.0f　半徑約 %.0f　離邊緣 %.0f 格", Zones.name(z.element()), Elements.name(z.element()),
                z.cx(), z.cz(), z.r(), h.inset());
    }
}
