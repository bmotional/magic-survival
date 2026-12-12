package com.magicsurvival.core.boss;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 塞壬（風暴，紅階）：音爪、致命歌聲（把 14 格內的人往她身邊拉 3 秒；抱著中央斷桅的人不受影響）、
 * 怒濤（從場邊推進的浪，1 格高可以跳過）、尖嘯（前方扇形沉默＋擊退）。被她打中有機率模糊。
 */
final class SirenKit extends BossKit {
    private static final Color SEA = Color.fromRGB(60, 170, 230);
    private long nMelee, nSong, nWave, nShriek, nPerch;

    SirenKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nShriek = now + 7000; nWave = now + 11000; nSong = now + 16000; nPerch = now + 20000;
        Location st = a.groundNear(a.center().clone().add(0, 0, -8), 0, 0.1);      // 上島
        if (st != null) a.place(st);
    }

    private Location mast() { Location c = a.center(); return new Location(c.getWorld(), c.getBlockX(), c.getY(), c.getBlockZ()); }

    private void maybeBlur(Player p) { if (rnd.nextInt(100) < 30) blur(p, 40); }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (nightmare() && now >= nPerch) { perch(now); return; }
        if (now >= nSong) { song(now); return; }
        if (now >= nWave) { wave(now); return; }
        if (now >= nShriek && dist < 10 + a.bodyRadius()) { shriek(bossLoc(), near.getLocation(), now, true); return; }
        if (now >= nMelee && dist < 5 + a.bodyRadius() + 0.5) {
            nMelee = now + 2000;
            meleeCone("音爪", 2.4, 5, 60, 0.5, 10, this::maybeBlur);
        }
    }

    // ───────── 致命歌聲 ─────────
    private void song(long now) {
        nSong = now + 22000;
        int sing = 40, pullT = 60;
        cast(sing + pullT);
        a.hold(true);
        act("cast");
        say("塞壬開始唱歌……歌聲讓人想走過去。抱住中央的斷桅！");
        Location m = mast();
        loop(0, 4, sing / 4, k -> {
            Location b = bossLoc().add(0, a.boss().getHeight(), 0);
            b.getWorld().spawnParticle(Particle.NOTE, b, 3, 1.2, 0.5, 1.2, 1);
            sound(b, Sound.BLOCK_NOTE_BLOCK_CHIME, 2f, 0.5f + k * 0.1f);
        });
        if (hard()) shrink(m, Layouts.SIREN_MAST_SAFE, sing + pullT, GOLD);
        later(sing, () -> loop(0, 4, pullT / 4, k -> {
            Location b = bossLoc();
            for (Player p : a.inside()) {
                if (dxz(p.getLocation(), m) <= Layouts.SIREN_MAST_SAFE) continue;
                if (dxz(p.getLocation(), b) > 14) continue;
                pull(p, b, 0.32);
                p.spawnParticle(Particle.NOTE, p.getLocation().add(0, 2, 0), 1, 0.3, 0.2, 0.3, 1);
            }
            if (k == pullT / 4 - 1) {
                a.hold(false);
                if (hard()) {                           // 困難：歌聲結束時雷劈斷桅
                    m.getWorld().strikeLightningEffect(m);
                    for (Player p : a.near(m, Layouts.SIREN_MAST_SAFE)) fieldHit(p, 3.5, "落雷");
                }
            }
        }));
    }

    // ───────── 怒濤 ─────────
    private void wave(long now) {
        nWave = now + 13000;
        int w = Math.max(warn(), 36);
        cast(12);
        act("cast");
        Location c = a.center();
        World wd = c.getWorld();
        double ang = rnd.nextInt(4) * Math.PI / 2;
        Vector dir = new Vector(-Math.cos(ang), 0, -Math.sin(ang));           // 從場邊往中央推
        double half = a.half() - 1;
        Location from = c.clone().add(-dir.getX() * half, 0, -dir.getZ() * half);
        say("海面隆起——浪要來了，準備跳！");
        line(from, dir, half * 2, half * 2, w);
        sound(from, Sound.AMBIENT_UNDERWATER_ENTER, 3f, 0.6f);
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());
        later(w, () -> {
            Set<UUID> hitSet = new HashSet<>();
            int steps = 30;
            loop(0, 1, steps, k -> {
                Location front = from.clone().add(dir.clone().multiply(half * 2 * (k + 1) / steps));
                for (double s = -half; s <= half; s += 2) {
                    Location l = front.clone().add(side.clone().multiply(s));
                    wd.spawnParticle(Particle.SPLASH, l.getX(), c.getY() + 0.6, l.getZ(), 4, 0.5, 0.3, 0.3, 0);
                    if ((int) s % 6 == 0) wd.spawnParticle(Particle.DUST, l.getX(), c.getY() + 0.8, l.getZ(), 1, 0.4, 0.2, 0.2, 0, new Particle.DustOptions(SEA, 1.6f));
                }
                for (Player p : a.inside()) {
                    Location l = p.getLocation();
                    double along = l.toVector().subtract(from.toVector()).dot(dir);
                    if (Math.abs(along - half * 2 * (k + 1) / steps) > 1.4 || hitSet.contains(p.getUniqueId())) continue;
                    if (l.getY() - c.getY() > 0.9) continue;                // 跳起來就過了
                    hitSet.add(p.getUniqueId());
                    hit(p, 3.0, "怒濤");
                    p.setVelocity(dir.clone().multiply(1.2).setY(0.3));
                }
            });
        });
    }

    // ───────── 尖嘯 ─────────
    private void shriek(Location o, Location toward, long now, boolean self) {
        if (self) nShriek = now + 10000;
        int w = Math.max(warn(), 30);
        Vector f = dirTo(o, toward);
        if (self) { cast(w + 6); a.face(o.clone().add(f)); act("cast"); }
        cone(o, f, 10 + (self ? a.bodyRadius() : 0), 30, w);
        later(w, () -> {
            sound(o, Sound.ENTITY_PHANTOM_SWOOP, 3f, 1.6f);
            for (double d = 1; d <= 10; d += 1) {
                Location l = o.clone().add(f.clone().multiply(d)).add(0, 1.2, 0);
                l.getWorld().spawnParticle(Particle.SONIC_BOOM, l, 1, 0, 0, 0, 0);
            }
            for (Player p : inCone(a.inside(), o, f, 10 + (self ? a.bodyRadius() : 0), 30)) {
                hit(p, 2.5, "尖嘯");
                silence(p, 40);
                a.knock(p, o, 1.2);
            }
        });
    }

    // ───────── 夢魘：換棲台 ─────────
    private void perch(long now) {
        nPerch = now + 20000;
        Location c = a.center();
        int[][] ps = Layouts.SIREN_PERCHES;
        int pick = rnd.nextInt(ps.length);
        cast(20);
        say("塞壬躍上礁岩，其他礁岩也傳來回音！");
        Location top = new Location(c.getWorld(), c.getBlockX() + ps[pick][0] + 1.5, c.getY() + 4, c.getBlockZ() + ps[pick][1] + 1.5);
        sound(bossLoc(), Sound.ENTITY_DOLPHIN_JUMP, 2f, 0.6f);
        a.place(top);
        for (int i = 0; i < ps.length; i++) {
            if (i == pick) continue;
            Location o = new Location(c.getWorld(), c.getBlockX() + ps[i][0] + 1.5, c.getY(), c.getBlockZ() + ps[i][1] + 1.5);
            Player t = nearestTo(o, 40);
            if (t != null) shriek(o, t.getLocation(), now, false);
        }
    }
}
