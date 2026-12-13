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
    /** 暫時走出域（過河、踩到別的溫度帶）的時間；8 秒內回來不重播標題。 */
    private final Map<UUID, Long> outSince = new HashMap<>();
    private static final long GRACE_MS = 8000;
    private final Random rng = new Random();
    private int ticks;

    public ZoneService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        Essence.init(plugin);
        World w = Bukkit.getWorlds().get(0);
        Location sp = w.getSpawnLocation();
        Zones.Sampler sampler = null;
        try {
            org.bukkit.generator.BiomeProvider bp = w.vanillaBiomeProvider();
            sampler = (x, y, z) -> bp.getBiome(w, x, y, z);
            sampler.biome((int) sp.getX(), 100, (int) sp.getZ());
        } catch (Throwable ex) {
            sampler = null;
            plugin.getLogger().warning("元素生態域：讀不到原版生態，改成不分溫度帶（" + ex + "）");
        }
        boolean summon = plugin.getConfig().getBoolean("worldgen.summon-zone", true);
        Zones.MAIN = new Zones(w.getSeed(), sp.getX(), sp.getZ(), sampler, summon);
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
            UUID id = p.getUniqueId();
            String was = inside.get(id);
            long now = System.currentTimeMillis();
            if (el == null && was != null) {
                Long since = outSince.putIfAbsent(id, now);
                if (since == null || now - since < GRACE_MS) continue;       // 還在緩衝時間內，先不算離開
                inside.remove(id);
                outSince.remove(id);
                p.resetPlayerWeather();
                p.sendActionBar(Component.text("離開了" + Zones.name(was), NamedTextColor.GRAY));
                continue;
            }
            outSince.remove(id);
            if (el != null && !el.equals(was)) {
                inside.put(id, el);
                p.showTitle(Title.title(Component.text(Zones.name(el), Elements.color(el)),
                        Component.text(el.equals("summon") ? "亡靈出沒・無屬性魔物・獎勵較好" : Elements.name(el) + "元素生態域・魔物較強、獎勵較好", NamedTextColor.GRAY),
                        Title.Times.times(Duration.ofMillis(300), Duration.ofMillis(1800), Duration.ofMillis(600))));
                switch (el) {
                    case "ice", "lightning", "poison" -> p.setPlayerWeather(WeatherType.DOWNFALL);
                    default -> p.setPlayerWeather(WeatherType.CLEAR);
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
        outSince.remove(e.getPlayer().getUniqueId());
    }

    /** 借地獄生態的域裡，床不會爆炸（保險）。 */
    @EventHandler
    public void onBed(io.papermc.paper.event.player.PlayerBedFailEnterEvent e) {
        if (Zones.elementAt(e.getBed().getLocation()) != null) e.setWillExplode(false);
    }

    /** 玩家目前所在的元素生態域（含離開緩衝）；不在域裡回傳 null。 */
    public String current(Player p) { return inside.get(p.getUniqueId()); }

    /** 管理員查詢：目前所在生態域。 */
    public String describe(Location at) {
        Zones.Hit h = Zones.hitAt(at);
        Zones zs = Zones.MAIN;
        String band = "";
        if (zs != null && zs.bands()) {
            Zones.Band b = zs.bandAt(at.getBlockX(), at.getBlockZ());
            band = "　這一欄溫度帶：" + bandName(b);
        }
        if (h == null) return "這裡不在元素生態域裡。" + band;
        Zones.Zone z = h.zone();
        return String.format("%s【%s】%s帶　中心 %.0f, %.0f　半徑約 %.0f　離邊緣 %.0f 格", Zones.name(z.element()), z.element().equals("summon") ? "無屬性亡靈" : Elements.name(z.element()),
                bandName(z.band()), z.cx(), z.cz(), z.r(), h.inset());
    }

    static String bandName(Zones.Band b) {
        if (b == null) return "水域";
        return switch (b) { case HOT -> "熱"; case TEMPERATE -> "溫"; case COLD -> "寒"; };
    }

    /** 管理員統計：出生點周圍 radius 格內，生態域佔陸地多少、各元素各佔多少。 */
    public java.util.List<String> survey(int radius) {
        Zones zs = Zones.MAIN;
        if (zs == null) return java.util.List.of("生態域還沒啟用。");
        int step = Math.max(16, radius / 120);
        int[] c = zs.survey(radius, step);
        java.util.List<String> out = new java.util.ArrayList<>();
        int land = Math.max(1, c[0]);
        int zone = 0;
        for (int i = 1; i < c.length; i++) zone += c[i];
        out.add(String.format("出生點周圍 %d 格（每 %d 格取一點、不算水域）：生態域佔陸地 %.1f%%", radius, step, zone * 100.0 / land));
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Zones.ELEMENTS.size(); i++) {
            if (c[1 + i] == 0 && Zones.ELEMENTS.get(i).equals("summon")) continue;
            sb.append(Zones.ELEMENTS.get(i).equals("summon") ? "亡靈" : Elements.name(Zones.ELEMENTS.get(i))).append(String.format(" %.0f%%　", zone == 0 ? 0 : c[1 + i] * 100.0 / zone));
        }
        out.add("各元素佔生態域：" + sb.toString().trim());
        if (!zs.bands()) out.add("注意：讀不到原版生態，目前不分溫度帶。");
        return out;
    }
}
