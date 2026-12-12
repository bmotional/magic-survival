package com.magicsurvival.core.boss;

import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 耶夢加得（風暴，金階）：身體圍成場地的環，戰鬥中逐步收緊（60%、30%）。
 * 咬擊、尾掃（沿環內側掃半圈，要跳）、巨浪（往內推＋淺水減速）、破水突襲（潛下去追人，最後 1 秒鎖定）、
 * 索爾之鉤（只在她潛水時出現：站上去 3 秒把頭拉出水面，8 秒內受傷 +50%）、九步之毒（疊滿觸發重擊）。
 */
final class JormungandrKit extends BossKit {
    private static final Color SEA = Color.fromRGB(40, 120, 160);
    private static final int SEGMENTS = 64;
    private long nMelee, nSweep, nWave, nDive, nRing;
    private int phase = 0;
    private double ring = Layouts.JORM_RING[0];
    private final List<ItemDisplay> body = new ArrayList<>();
    private Stacks venom;

    private boolean diving, hooked;
    private long hookedUntil;
    private Location totem;
    private ItemDisplay totemProp;
    private final Map<UUID, Long> onTotem = new HashMap<>();

    JormungandrKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nSweep = now + 8000; nWave = now + 13000; nDive = now + 19000; nRing = now + 6000;
        venom = new Stacks("九步之毒", nightmare() ? 7 : 9, 6000);
        Location c = a.center();
        for (int i = 0; i < SEGMENTS; i++) {
            double ang = 2 * Math.PI * i / SEGMENTS;
            body.add(prop(segAt(c, ang, ring), i % 2 == 0 ? Material.DARK_PRISMARINE : Material.PRISMARINE_BRICKS, 3.4, (float) Math.toDegrees(-ang), 0));
        }
        a.leash(ring - 6);
    }

    private Location segAt(Location c, double ang, double r) {
        return new Location(c.getWorld(), c.getX() + Math.cos(ang) * r, c.getY() + 1.4, c.getZ() + Math.sin(ang) * r);
    }

    @Override public double takenMult(Player src) {
        if (diving && !hooked) return 0;
        return hooked && System.currentTimeMillis() < hookedUntil ? 1.5 : 1.0;
    }

    private void poisonHit(Player p) {
        if (venom.add(p)) {
            hit(p, 5.0, "九步之毒");
            poison(p, 4);
            p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, 1, 0), 30, 0.5, 0.8, 0.5, 0, new Particle.DustOptions(POISON, 1.6f));
        }
    }

    @Override public void field(List<Player> in, long now) {
        double hp = a.hpFrac();
        if (phase == 0 && hp <= 0.6) { phase = 1; say("巨蛇收緊了身體。"); tighten(Layouts.JORM_RING[1]); }
        if (phase == 1 && hp <= 0.3) { phase = 2; say("巨蛇咬住了自己的尾巴。"); tighten(Layouts.JORM_RING[2]); }
        Location c = a.center();
        if (now >= nRing) {                       // 環外的人被身體擠回來
            nRing = now + 1000;
            for (Player p : in) {
                if (dxz(p.getLocation(), c) <= ring + 0.5) continue;
                fieldHit(p, 2.0, "巨蛇的身體");
                pull(p, c, 1.0);
            }
        }
        if (diving && totem != null && !hooked) {
            totem.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, totem.clone().add(0, 1.5, 0), 6, 0.4, 0.8, 0.4, 0.02);
            boolean any = false;
            for (Player p : a.near(totem, 1.6)) {
                any = true;
                long since = onTotem.computeIfAbsent(p.getUniqueId(), k -> now);
                p.sendActionBar(net.kyori.adventure.text.Component.text("索爾之鉤 " + String.format("%.1f", Math.min(3, (now - since) / 1000.0)) + "／3 秒",
                        net.kyori.adventure.text.format.NamedTextColor.GOLD));
                if (now - since >= 3000) { hook(); break; }
            }
            if (!any) onTotem.clear();
        }
    }

    private void tighten(double to) {
        double from = ring;
        Location c = a.center();
        sound(c, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 3f, 0.5f);
        loop(0, 2, 30, k -> {
            ring = from + (to - from) * (k + 1) / 30.0;
            for (int i = 0; i < body.size(); i++) body.get(i).teleport(segAt(c, 2 * Math.PI * i / SEGMENTS, ring));
            if (k == 29) a.leash(ring - 6);
        });
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nDive && in.size() > 0) { dive(in, now); return; }
        if (now >= nSweep) { sweep(now); return; }
        if (now >= nWave) { wave(now); return; }
        if (now >= nMelee && dist < 8 + a.bodyRadius() + 0.5) {
            nMelee = now + 2400;
            meleeCone("咬擊", 3.0, 8, 60, 0.8, 12, this::poisonHit);
        }
    }

    // ───────── 尾掃 ─────────
    private void sweep(long now) {
        nSweep = now + (phase >= 2 ? 9000 : 12000);
        int w = Math.max(warn(), 30);
        cast(12);
        Location c = a.center();
        World wd = c.getWorld();
        double a0 = rnd.nextDouble() * Math.PI * 2;
        double inner = Math.max(6, ring - 10);
        say("巨蛇的尾巴沿著身體內側掃了過來——跳！");
        loop(0, 4, w / 4, k -> {
            for (double t = 0; t <= Math.PI; t += 0.06) for (double r = inner; r <= ring; r += 3)
                wd.spawnParticle(Particle.DUST, c.getX() + Math.cos(a0 + t) * r, c.getY() + 0.15, c.getZ() + Math.sin(a0 + t) * r, 1, 0, 0, 0, 0,
                        new Particle.DustOptions(Color.RED, 1.3f));
        });
        int steps = phase >= 2 ? 20 : 30;
        later(w, () -> {
            Set<UUID> hitSet = new HashSet<>();
            sound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 3f, 0.5f);
            loop(0, 1, steps, k -> {
                double ang = a0 + Math.PI * (k + 1) / steps;
                for (double r = inner; r <= ring; r += 1.5)
                    wd.spawnParticle(Particle.BLOCK, c.getX() + Math.cos(ang) * r, c.getY() + 0.6, c.getZ() + Math.sin(ang) * r, 2, 0.3, 0.3, 0.3, 0,
                            Material.DARK_PRISMARINE.createBlockData());
                for (Player p : a.inside()) {
                    Location l = p.getLocation();
                    double d = dxz(l, c);
                    if (d < inner - 0.5 || d > ring + 1 || hitSet.contains(p.getUniqueId())) continue;
                    double pa = Math.atan2(l.getZ() - c.getZ(), l.getX() - c.getX());
                    double diff = Math.abs(Math.atan2(Math.sin(pa - ang), Math.cos(pa - ang)));
                    if (diff * d > 1.8) continue;
                    if (l.getY() - c.getY() > 0.9) continue;          // 跳起來就過了
                    hitSet.add(p.getUniqueId());
                    hit(p, 3.5, "尾掃");
                    a.knock(p, c.clone().add(Math.cos(ang) * (d + 3), 0, Math.sin(ang) * (d + 3)), 1.0);
                    poisonHit(p);
                }
            });
        });
    }

    // ───────── 巨浪 ─────────
    private void wave(long now) {
        nWave = now + 15000;
        cast(12);
        act("cast");
        double ang = rnd.nextDouble() * Math.PI * 2;
        waveFrom(ang);
        if (hard()) later(30, () -> waveFrom(ang + Math.PI));
    }

    private void waveFrom(double ang) {
        Location c = a.center();
        World wd = c.getWorld();
        int w = Math.max(warn(), 30);
        Location from = c.clone().add(Math.cos(ang) * ring, 0, Math.sin(ang) * ring);
        Vector dir = new Vector(-Math.cos(ang), 0, -Math.sin(ang));
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());
        line(from, dir, ring, 20, w);
        say("巨浪從環外打了進來！");
        later(w, () -> {
            Set<UUID> hitSet = new HashSet<>();
            sound(from, Sound.AMBIENT_UNDERWATER_ENTER, 3f, 0.5f);
            loop(0, 1, 25, k -> {
                double f = ring * (k + 1) / 25;
                Location front = from.clone().add(dir.clone().multiply(f));
                for (double s = -10; s <= 10; s += 2) {
                    Location l = front.clone().add(side.clone().multiply(s));
                    wd.spawnParticle(Particle.SPLASH, l.getX(), c.getY() + 0.8, l.getZ(), 5, 0.5, 0.4, 0.3, 0);
                }
                for (Player p : a.inside()) {
                    Vector rel = p.getLocation().toVector().subtract(from.toVector()).setY(0);
                    double along = rel.dot(dir), across = Math.abs(rel.dot(side));
                    if (across > 10 || Math.abs(along - f) > 1.6 || hitSet.contains(p.getUniqueId())) continue;
                    hitSet.add(p.getUniqueId());
                    hit(p, 3.0, "巨浪");
                    p.setVelocity(dir.clone().multiply(1.3).setY(0.35));
                    later(10, () -> { slow(p, 80, 1); p.sendActionBar(net.kyori.adventure.text.Component.text("淺水拖住了你的腳步",
                            net.kyori.adventure.text.format.NamedTextColor.AQUA)); });
                }
            });
        });
    }

    // ───────── 破水突襲＋索爾之鉤 ─────────
    private void dive(List<Player> in, long now) {
        nDive = now + 22000;
        Player target = random(in);
        if (target == null) return;
        int chase = 60, lock = 20;
        cast(chase + lock + 20);
        a.hold(true);
        diving = true; hooked = false;
        onTotem.clear();
        Location c = a.center();
        Location start = bossLoc().clone();
        sound(start, Sound.ENTITY_GUARDIAN_HURT, 3f, 0.4f);
        start.getWorld().spawnParticle(Particle.SPLASH, start, 80, 2, 1, 2, 0.2);
        say("巨蛇潛進了水底……盯上了 " + target.getName() + "！快去踩索爾之鉤！");
        a.boss().setInvulnerable(true);
        Location under = start.clone(); under.setY(c.getY() - 30);
        a.place(under);
        Location tg = randomSpot(8);
        for (int i = 0; i < 6 && dxz(tg, target.getLocation()) < 12; i++) tg = randomSpot(8);
        totem = tg;
        totemProp = prop(tg.clone().add(0, 1, 0), Material.LIGHTNING_ROD, 2.2, 0, 0);
        Location[] mark = {ground(start)};
        loop(0, 1, chase, k -> {
            if (hooked) return;
            Location t = ground(target.getLocation());
            Vector d = t.toVector().subtract(mark[0].toVector()).setY(0);
            double len = d.length();
            if (len > 0.05) mark[0].add(d.multiply(Math.min(0.42, len) / len));
            mark[0].getWorld().spawnParticle(Particle.BUBBLE_POP, mark[0].clone().add(0, 0.3, 0), 8, 1, 0.1, 1, 0.05);
            if (k % 10 == 0) sound(mark[0], Sound.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT, 2f, 0.6f);
        });
        later(chase, () -> { if (!hooked) disc(mark[0], 3, lock); });
        later(chase + lock, () -> {
            if (hooked) return;
            emerge(mark[0]);
        });
    }

    private void emerge(Location at) {
        endDive();
        Location g = a.groundNear(at, 0, 0.1);
        a.place(g != null ? g : at);
        sound(at, Sound.ENTITY_GENERIC_SPLASH, 3f, 0.5f);
        at.getWorld().spawnParticle(Particle.SPLASH, at.clone().add(0, 1, 0), 120, 2.5, 1.5, 2.5, 0.3);
        for (Player p : a.near(at, 3 + a.bodyRadius())) {
            hit(p, 4.0, "破水突襲");
            launch(p, 1.1);
            poisonHit(p);
        }
        later(20, () -> a.hold(false));
    }

    private void hook() {
        hooked = true;
        hookedUntil = System.currentTimeMillis() + 8000;
        Location at = totem.clone();
        endDive();
        Location g = a.groundNear(at, 2, 5);
        a.place(g != null ? g : at);
        at.getWorld().strikeLightningEffect(at);
        say("索爾之鉤咬住了巨蛇！牠的頭被拖出水面——8 秒內全力輸出！");
        cast(160);
        a.hold(true);
        loop(0, 10, 16, k -> bossLoc().getWorld().spawnParticle(Particle.ELECTRIC_SPARK, bossLoc().add(0, 2, 0), 20, 2, 1, 2, 0.05));
        later(160, () -> { hooked = false; a.hold(false); });
    }

    private void endDive() {
        diving = false;
        a.boss().setInvulnerable(false);
        if (totemProp != null) { totemProp.remove(); totemProp = null; }
        totem = null;
        onTotem.clear();
    }

    @Override public void stop() {
        if (a.boss() != null) a.boss().setInvulnerable(false);
        a.leash(0);
    }
}
