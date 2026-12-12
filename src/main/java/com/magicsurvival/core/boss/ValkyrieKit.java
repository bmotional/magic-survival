package com.magicsurvival.core.boss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** 女武神（風暴，藍階，飛行）：雷矛投擲、擇殺、三矛雷陣、天雷掃場。 */
final class ValkyrieKit extends BossKit {
    private long nSpear, nMark, nTri, nSweep;

    ValkyrieKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nSpear = now + 3000; nMark = now + 9000; nTri = now + 14000; nSweep = now + 20000;
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nSweep) { sweep(now); return; }
        if (now >= nTri) { trident(near, now); return; }
        if (now >= nMark) { mark(in, now); return; }
        if (now >= nSpear) { spear(near, now); }
    }

    private void bolt(Location at) {
        at.getWorld().strikeLightningEffect(at);
        at.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, at.clone().add(0, 1, 0), 40, 1.2, 1, 1.2, 0.2);
    }

    private void spear(Player t, long now) {
        nSpear = now + 2200;
        cast(16);
        act("volley");
        Location spot = ground(t.getLocation());
        disc(spot, 1.5, 12);
        sound(bossLoc(), Sound.ITEM_TRIDENT_THROW, 1.6f, 0.8f);
        later(12, () -> {
            Location from = bossLoc();
            Vector d = spot.toVector().subtract(from.toVector());
            for (double s = 0; s < d.length(); s += 0.7) {
                Location l = from.clone().add(d.clone().normalize().multiply(s));
                l.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, l, 2, 0.05, 0.05, 0.05, 0.02);
            }
            sound(spot, Sound.ITEM_TRIDENT_HIT_GROUND, 1.6f, 0.8f);
            spot.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, spot.clone().add(0, 0.5, 0), 20, 0.6, 0.3, 0.6, 0.15);
            for (Player p : a.near(spot, 1.5)) hit(p, 2.5, "雷矛投擲");
        });
    }

    /** 擇殺：鐘聲、金色光環罩住一人 4 秒，之後落雷（半徑 4，隊友別靠近）。 */
    private void mark(List<Player> in, long now) {
        nMark = now + 16000;
        cast(20);
        act("gust");
        sound(bossLoc(), Sound.BLOCK_BELL_USE, 2f, 0.6f);
        Player t1 = random(in);
        markOne(t1);
        if (hard()) {
            Player t2 = null;
            for (Player p : in) if (p != t1) { t2 = p; break; }
            if (t2 != null) markOne(t2);
            else later(40, () -> { if (t1.isOnline()) markOne(t1); });
        }
    }

    private void markOne(Player t) {
        say("女武神的目光落在 " + t.getName() + " 身上，戰死者的名單上多了一個名字。");
        sound(t.getLocation(), Sound.BLOCK_BELL_RESONATE, 1.5f, 1.2f);
        halo(t, 80, GOLD);
        final ItemDisplay[] m = {null};
        later(60, () -> m[0] = disc(ground(t.getLocation()), 4, 22));
        loop(60, 2, 10, k -> { if (m[0] != null) com.magicsurvival.core.Markers.moveTo(m[0], ground(t.getLocation()), 0f); });
        later(80, () -> {
            Location s = ground(t.getLocation());
            bolt(s);
            for (Player p : a.near(s, 4)) { hit(p, 4.0, "擇殺"); slow(p, 30, 1); }
        });
    }

    /** 三矛雷陣：三支長矛插成三角形，1 秒後矛與矛之間連上雷電 5 秒。 */
    private void trident(Player t, long now) {
        nTri = now + 18000;
        cast(24);
        act("volley");
        Location c = ground(t.getLocation());
        double R = 6;
        double base = rnd.nextDouble() * Math.PI * 2;
        List<Location> pts = new ArrayList<>();
        List<ItemDisplay> spears = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            double ang = base + i * Math.PI * 2 / 3;
            Location p = c.clone().add(Math.cos(ang) * R, 0, Math.sin(ang) * R);
            pts.add(p);
            spears.add(prop(p.clone().add(0, 1.2, 0), Material.TRIDENT, 2.0, 0, 180));
            sound(p, Sound.ITEM_TRIDENT_HIT_GROUND, 1.5f, 0.7f);
        }
        int w = 20;
        for (int i = 0; i < 3; i++) {
            Location p1 = pts.get(i), p2 = pts.get((i + 1) % 3);
            line(p1, dirTo(p1, p2), dxz(p1, p2), 1.6, w);
        }
        final double[] rot = {0};
        later(w, () -> loop(0, 2, 50, k -> {
            if (nightmare()) {           // 雷陣緩緩旋轉
                rot[0] += 1.2;
                for (int i = 0; i < 3; i++) {
                    double ang = base + i * Math.PI * 2 / 3 + Math.toRadians(rot[0]);
                    Location p = c.clone().add(Math.cos(ang) * R, 0, Math.sin(ang) * R);
                    pts.set(i, p);
                    if (spears.get(i).isValid()) spears.get(i).teleport(p.clone().add(0, 1.2, 0));
                }
            }
            for (int i = 0; i < 3; i++) {
                Location p1 = pts.get(i), p2 = pts.get((i + 1) % 3);
                Vector d = p2.toVector().subtract(p1.toVector());
                double len = d.length();
                d.normalize();
                for (double s = 0; s < len; s += 0.8)
                    p1.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, p1.clone().add(d.clone().multiply(s)).add(0, 0.6 + rnd.nextDouble() * 0.8, 0), 1, 0, 0, 0, 0);
                if (k % 5 == 0) {
                    for (Player p : a.inside()) {
                        if (onLine(p1, d, len, 0.9, p.getLocation()) && p.getLocation().getY() < c.getY() + 2.2) {
                            hit(p, 1.2, "三矛雷陣");
                            slow(p, 30, 1);
                        }
                    }
                }
            }
            if (k % 10 == 0) sound(c, Sound.BLOCK_BEACON_AMBIENT, 1.2f, 2f);
            if (k == 49) for (ItemDisplay s : spears) s.remove();
        }));
    }

    /** 天雷掃場：一道 3 格寬的雷幕從場地一側掃到另一側，只留一個發光的缺口。 */
    private void sweep(long now) {
        nSweep = now + 22000;
        int w = warn();
        int travel = 70;
        cast(w + travel + 10);
        act("gust");
        say("天空裂開，雷幕從神殿的一端壓了過來！");
        sound(bossLoc(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 2f, 0.6f);
        Location c = a.center();
        double H = a.half() - 1;
        boolean alongX = rnd.nextBoolean();
        int sign = rnd.nextBoolean() ? 1 : -1;
        Vector move = alongX ? new Vector(sign, 0, 0) : new Vector(0, 0, sign);
        Vector across = alongX ? new Vector(0, 0, 1) : new Vector(1, 0, 0);
        double gap = (rnd.nextDouble() * 2 - 1) * (H - 4);
        Location startC = c.clone().add(move.clone().multiply(-H));
        line(startC.clone().add(across.clone().multiply(-H)), across, 2 * H, 3, w);
        java.util.Set<java.util.UUID> struck = new java.util.HashSet<>();
        later(w, () -> loop(0, 1, travel, k -> {
            double pos = -H + 2 * H * k / (travel - 1);
            Location mid = c.clone().add(move.clone().multiply(pos));
            for (double s = -H; s <= H; s += 1.0) {
                boolean safe = Math.abs(s - gap) < 1.6;
                Location l = mid.clone().add(across.clone().multiply(s));
                if (safe) { if (k % 2 == 0) l.getWorld().spawnParticle(Particle.END_ROD, l.clone().add(0, 0.8, 0), 1, 0.1, 0.5, 0.1, 0); }
                else if ((k + (int) s) % 2 == 0) l.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, l.clone().add(0, 0.5 + rnd.nextDouble() * 2, 0), 1, 0.4, 0.3, 0.4, 0.05);
            }
            if (k % 10 == 0) sound(mid, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1.4f, 1.2f);
            for (Player p : a.inside()) {
                Vector rel = p.getLocation().toVector().subtract(mid.toVector());
                double along = rel.dot(move), side = rel.dot(across);
                if (Math.abs(along) <= 1.5 && Math.abs(side - gap) >= 1.6 && struck.add(p.getUniqueId())) {
                    hit(p, 3.5, "天雷掃場");
                    p.setVelocity(move.clone().multiply(1.2).setY(0.4));
                }
            }
        }));
    }
}
