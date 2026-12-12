package com.magicsurvival.core.boss;

import com.magicsurvival.core.Status;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Silverfish;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 阿拉克涅（毒，藍階）：毒螯、織網（柱與柱之間拉網，踩著超過 1 秒會被黏住）、
 * 吊絲毒落（爬上洞頂、落在紅圈上留下毒池）、纏繭（把一個人包成繭，隊友打兩下救出來）。
 */
final class ArachneKit extends BossKit {
    private static final Color WEB = Color.fromRGB(235, 235, 235);
    private long nMelee, nWeb, nDrop, nCocoon;
    private boolean aloft;

    private record Web(Location from, Vector dir, double len, long until) {}
    private final List<Web> webs = new ArrayList<>();
    private final Map<UUID, Long> onWebSince = new HashMap<>();

    /** 繭：被包住的人 → 繭本體（打兩下就破）。 */
    private final Map<UUID, Silverfish> cocoons = new HashMap<>();
    private final Map<UUID, ItemDisplay> cocoonProps = new HashMap<>();
    private final Map<Silverfish, int[]> cocoonHits = new HashMap<>();

    ArachneKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nWeb = now + 5000; nDrop = now + 12000; nCocoon = now + 18000;
    }

    @Override public double takenMult(Player src) { return aloft ? 0 : 1.0; }

    @Override public boolean owns(Entity e) { return e instanceof Silverfish s && cocoonHits.containsKey(s); }

    @Override public void onPlayerHit(Player src, LivingEntity target, double amount, String element) {
        if (!(target instanceof Silverfish s)) return;
        int[] h = cocoonHits.get(s);
        if (h == null) return;
        UUID owner = null;
        for (var e : cocoons.entrySet()) if (e.getValue() == s) owner = e.getKey();
        if (owner != null && owner.equals(src.getUniqueId())) return;     // 被包住的人不能自己打破
        s.setHealth(s.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
        if (++h[0] >= 2 && owner != null) breakCocoon(owner, src.getName() + " 把你從繭裡救了出來");
    }

    @Override public void field(List<Player> in, long now) {
        webs.removeIf(w -> w.until() < now);
        for (Web w : webs) {                      // 白色蛛絲
            for (double d = 0; d <= w.len(); d += 1.2) {
                Location l = w.from().clone().add(w.dir().clone().multiply(d)).add(0, 0.3, 0);
                l.getWorld().spawnParticle(Particle.DUST, l, 1, 0.25, 0.05, 0.25, 0, new Particle.DustOptions(WEB, 1.3f));
            }
        }
        for (Player p : in) {
            UUID id = p.getUniqueId();
            boolean on = false;
            for (Web w : webs) if (onLine(w.from(), w.dir(), w.len(), 0.9, p.getLocation())) { on = true; break; }
            if (!on) { onWebSince.remove(id); continue; }
            p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 12, 2, false, false, true));
            long since = onWebSince.computeIfAbsent(id, k -> now);
            if (now - since >= 1000) {
                onWebSince.remove(id);
                Status.hold(plugin, p, 20, "§f§l黏住了！", "在蛛網上待太久");
            }
        }
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nCocoon && in.size() >= 1) { cocoon(in, now); return; }
        if (now >= nDrop) { drop(in, now); return; }
        if (now >= nWeb) { weave(now); return; }
        if (now >= nMelee && dist < 3 + a.bodyRadius() + 0.6) {
            nMelee = now + 2000;
            meleeCone("毒螯", 2.4, 3, 50, 0.4, 10, p -> poison(p, 4));
        }
    }

    // ───────── 織網 ─────────
    private void weave(long now) {
        nWeb = now + 9000;
        int n = nightmare() ? 2 : 1;
        int w = Math.max(warn(), 30);
        cast(16);
        act("cast");
        sound(bossLoc(), Sound.ENTITY_SPIDER_AMBIENT, 2f, 0.6f);
        say("阿拉克涅吐出一條蛛絲，搭在兩根石柱之間。");
        int[][] ps = Layouts.ARACHNE_PILLARS;
        for (int i = 0; i < n; i++) {
            int x = rnd.nextInt(ps.length);
            int y = (x + 1 + rnd.nextInt(ps.length - 1)) % ps.length;     // 任兩根不同的柱子（有時會橫過中央）
            Location from = pillar(ps[x]), to = pillar(ps[y]);
            Vector d = to.toVector().subtract(from.toVector()).setY(0);
            double len = d.length();
            Vector dir = d.normalize();
            Location start = from.clone().add(dir.clone().multiply(1.8));
            double l2 = len - 3.6;
            line(start, dir, l2, 1.8, w);
            later(w, () -> {
                while (webs.size() >= 4) webs.remove(0);
                webs.add(new Web(start, dir, l2, System.currentTimeMillis() + 8000));
                sound(start, Sound.BLOCK_COBWEB_PLACE, 2f, 0.8f);
                for (Player p : a.inside()) if (onLine(start, dir, l2, 0.9, p.getLocation())) { fieldHit(p, 1.5, "織網"); slow(p, 40, 2); }
            });
        }
    }

    private Location pillar(int[] p) {
        Location c = a.center();
        return new Location(c.getWorld(), c.getBlockX() + p[0] + 1.5, c.getY(), c.getBlockZ() + p[1] + 1.5);
    }

    // ───────── 吊絲毒落 ─────────
    private void drop(List<Player> in, long now) {
        nDrop = now + 15000;
        int times = nightmare() ? 2 : 1;
        int climb = 40, w = Math.max(warn(), 30);
        int total = times * (climb + w) + 30;
        cast(total);
        a.hold(true);
        aloft = true;
        say("阿拉克涅順著蛛絲爬上了洞頂……");
        sound(bossLoc(), Sound.ENTITY_SPIDER_STEP, 2f, 0.5f);
        for (int t = 0; t < times; t++) {
            int base = t * (climb + w);
            later(base + 1, () -> {
                Location up = bossLoc().clone();
                up.setY(a.center().getY() + a.ceil() - 4);
                a.place(up);
            });
            later(base + climb - 1, () -> {
                Player tgt = random(a.inside());
                Location spot = tgt == null ? randomSpot(4) : ground(tgt.getLocation());
                disc(spot, 4, w);
                loop(0, 4, w / 4, k -> spot.getWorld().spawnParticle(Particle.DUST, spot.clone().add(0, a.ceil() - 4, 0), 4, 0.2, 2, 0.2, 0,
                        new Particle.DustOptions(WEB, 1.2f)));
                Location hang = spot.clone(); hang.setY(a.center().getY() + a.ceil() - 4);
                a.place(hang);
                later(w, () -> {
                    a.place(spot);
                    sound(spot, Sound.ENTITY_SPIDER_DEATH, 2f, 0.5f);
                    spot.getWorld().spawnParticle(Particle.ITEM_SLIME, spot.clone().add(0, 0.5, 0), 40, 2, 0.3, 2, 0.1);
                    for (Player p : a.near(spot, 4)) { hit(p, 3.0, "吊絲毒落"); poison(p, 4); }
                    zone(spot, 3, 80, POISON, p -> poison(p, 2));
                });
            });
        }
        later(times * (climb + w), () -> {
            aloft = false;
            say("她落地後喘了口氣——現在是出手的時候！");
        });
        later(total, () -> a.hold(false));
    }

    // ───────── 纏繭 ─────────
    private void cocoon(List<Player> in, long now) {
        nCocoon = now + 20000;
        Player near = a.nearest();
        List<Player> pool = new ArrayList<>(in);
        if (pool.size() > 1 && near != null) pool.remove(near);         // 優先包離她最遠那群裡的人
        Player t = random(pool);
        if (t == null || cocoons.containsKey(t.getUniqueId())) return;
        cast(16);
        act("cast");
        a.face(t.getLocation());
        say("阿拉克涅朝 " + t.getName() + " 吐出一團黏絲！");
        sound(bossLoc(), Sound.ENTITY_LLAMA_SPIT, 2f, 0.5f);
        Location from = bossLoc().add(0, 1.2, 0);
        loop(0, 1, 10, k -> {
            Location l = from.clone().add(t.getLocation().add(0, 1, 0).toVector().subtract(from.toVector()).multiply(k / 10.0));
            l.getWorld().spawnParticle(Particle.DUST, l, 4, 0.1, 0.1, 0.1, 0, new Particle.DustOptions(WEB, 1.6f));
        });
        later(10, () -> {
            if (!t.isOnline() || t.isDead() || !a.inside().contains(t)) return;
            if (!Status.hold(plugin, t, 60, "§f§l纏繭！", "被蛛絲裹住了，等隊友來救")) return;
            Status.silence(t, 60);
            Location at = t.getLocation();
            Silverfish s = summon(Silverfish.class, at, 1000, 2.5, "繭（打兩下）");
            s.setInvisible(true);
            cocoons.put(t.getUniqueId(), s);
            cocoonHits.put(s, new int[1]);
            cocoonProps.put(t.getUniqueId(), prop(at.clone().add(0, 1, 0), Material.COBWEB, 1.8, 0, 0));
            boolean solo = a.inside().size() <= 1;
            later(solo ? 40 : 60, () -> breakCocoon(t.getUniqueId(), solo ? "你掙破了繭" : "繭自己裂開了"));
        });
    }

    private void breakCocoon(UUID id, String why) {
        Silverfish s = cocoons.remove(id);
        ItemDisplay d = cocoonProps.remove(id);
        if (d != null) d.remove();
        if (s == null) return;
        Location at = s.getLocation();
        cocoonHits.remove(s);
        s.remove();
        Player p = org.bukkit.Bukkit.getPlayer(id);
        if (p != null) {
            Status.clear(p);
            p.sendActionBar(net.kyori.adventure.text.Component.text(why, net.kyori.adventure.text.format.NamedTextColor.WHITE));
        }
        sound(at, Sound.BLOCK_COBWEB_BREAK, 2f, 0.8f);
        at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0, 1, 0), 30, 0.5, 0.6, 0.5, 0, Material.COBWEB.createBlockData());
        if (hard()) {                             // 困難：繭破時噴出毒霧
            zone(at, 3, 60, POISON, q -> poison(q, 2));
        }
    }

    @Override public void stop() {
        for (UUID id : new ArrayList<>(cocoons.keySet())) breakCocoon(id, "繭散開了");
        webs.clear();
    }
}
