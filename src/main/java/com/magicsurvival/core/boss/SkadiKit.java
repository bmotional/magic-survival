package com.magicsurvival.core.boss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 斯卡蒂（冰，紅階）：旋斬、滑降（沿紅線滑過去，路面結冰）、雪崩（北坡的雪牆掃過大半個場地，只有躲在石柱後面安全；每次塌一根柱）、
 * 冰牙陷阱。被她打中都會被寒氣減速。
 */
final class SkadiKit extends BossKit {
    private long nMelee, nSlide, nAval, nTrap;
    private final boolean[] fallen = new boolean[Layouts.SKADI_PILLAR_X.length];
    private final List<Location> traps = new ArrayList<>();
    private final List<ItemDisplay> trapProps = new ArrayList<>();

    SkadiKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nSlide = now + 7000; nTrap = now + 11000; nAval = now + 16000;
        Location st = a.groundNear(a.center().clone().add(0, 0, Layouts.SKADI_PILLAR_Z - 7), 0, 0.1);    // 從北坡下來，站在坡腳
        if (st != null) a.place(st);
    }

    private void chill(Player p) { slow(p, 30, 1); p.setFreezeTicks(Math.max(p.getFreezeTicks(), 60)); }

    @Override public void field(List<Player> in, long now) {
        for (int i = 0; i < traps.size(); i++) {
            Location t = traps.get(i);
            t.getWorld().spawnParticle(Particle.SNOWFLAKE, t.clone().add(0, 0.3, 0), 3, 0.4, 0.1, 0.4, 0);
            for (Player p : a.near(t, 1.3)) {
                freeze(p, 40, "踩中了冰牙陷阱");
                fieldHit(p, 2.0, "冰牙陷阱");
                removeTrap(i);
                return;
            }
        }
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nAval) { avalanche(now); return; }
        if (now >= nTrap) { traps(in, now); return; }
        if (now >= nSlide && dist > 5) { slide(near, now); return; }
        if (now >= nMelee && dist < 4 + a.bodyRadius() + 0.5) {
            nMelee = now + 2200;
            meleeCone("旋斬", 2.6, 4, 180, 0.6, 10, this::chill);
            return;
        }
        if (now >= nSlide) slide(near, now);
    }

    // ───────── 滑降 ─────────
    private void slide(Player near, long now) {
        nSlide = now + 9000;
        int w = Math.max(warn(), 30);
        Location o = bossLoc().clone();
        Vector f = dirTo(o, near.getLocation());
        double len = Math.max(6, clearDist(o, f, 24));
        boolean two = nightmare();
        Vector f2 = rotate(f, rnd.nextBoolean() ? 90 : -90);
        Location mid = o.clone().add(f.clone().multiply(len));
        double len2 = two ? Math.max(4, clearDist(mid, f2, 14)) : 0;
        cast(w + 12 + (two ? 12 : 0));
        a.hold(true);
        a.face(o.clone().add(f));
        say("斯卡蒂壓低身子，雪板對準了前方。");
        line(o, f, len, 2.6, w);
        if (two) line(mid, f2, len2, 2.6, w);
        later(w, () -> run(o, f, len, () -> {
            if (two) run(mid, f2, len2, () -> a.hold(false)); else a.hold(false);
        }));
    }

    private void run(Location from, Vector dir, double len, Runnable then) {
        Set<UUID> hitSet = new HashSet<>();
        sound(from, Sound.ITEM_TRIDENT_RIPTIDE_1, 2f, 1.2f);
        int steps = 12;
        loop(0, 1, steps, k -> {
            Location at = from.clone().add(dir.clone().multiply(len * (k + 1) / steps));
            at.setYaw(yawOf(dir));
            Location g = a.groundNear(at, 0, 0.1);
            a.place(g != null ? g : at);
            at.getWorld().spawnParticle(Particle.SNOWFLAKE, at.clone().add(0, 0.4, 0), 10, 0.6, 0.2, 0.6, 0.05);
            for (Player p : a.near(at, 1.6 + a.bodyRadius())) {
                if (!hitSet.add(p.getUniqueId())) continue;
                hit(p, 3.0, "滑降");
                chill(p);
                launch(p, 0.9);
            }
            if (k == steps - 1) {
                icePath(from, dir, len);
                then.run();
            }
        });
    }

    private void icePath(Location from, Vector dir, double len) {
        loop(0, 10, 12, k -> {
            for (double d = 0; d <= len; d += 1.5) {
                Location l = from.clone().add(dir.clone().multiply(d));
                l.getWorld().spawnParticle(Particle.DUST, l.getX(), a.center().getY() + 0.1, l.getZ(), 2, 0.6, 0, 0.6, 0,
                        new Particle.DustOptions(ICE, 1.4f));
            }
            for (Player p : a.inside()) if (onLine(from, dir, len, 1.3, p.getLocation())) slow(p, 15, 2);
        });
    }

    // ───────── 雪崩 ─────────
    private void avalanche(long now) {
        nAval = now + 26000;
        int shake = 40;
        cast(shake + 10);
        act("cast");
        Location c = a.center();
        World w = c.getWorld();
        double north = c.getBlockZ() - a.half() + 2, south = c.getBlockZ() + a.half() - 1;
        say("斯卡蒂把長矛指向北坡——山在搖！躲到石柱後面！");
        line(new Location(w, c.getX(), c.getY(), c.getBlockZ() + Layouts.SKADI_SLOPE_Z + 6), new Vector(0, 0, -1), 10, 3, shake);
        sound(c, Sound.ENTITY_WARDEN_ROAR, 3f, 1.4f);
        loop(0, 4, shake / 4, k -> {
            for (Player p : a.inside()) p.spawnParticle(Particle.FALLING_DUST, p.getLocation().add(0, 3, -3), 6, 3, 0.5, 2, 0, Material.SNOW_BLOCK.createBlockData());
            sound(c.clone().add(0, 0, -a.half()), Sound.BLOCK_SNOW_BREAK, 3f, 0.5f);
        });
        later(shake, () -> {
            Set<UUID> hitSet = new HashSet<>();
            int steps = 30;
            sound(c, Sound.ENTITY_GENERIC_EXPLODE, 3f, 0.5f);
            loop(0, 1, steps, k -> {
                double z = north + (south - north) * (k + 1) / steps;
                for (double x = c.getBlockX() - a.half() + 1; x < c.getBlockX() + a.half(); x += 2) {
                    w.spawnParticle(Particle.SNOWFLAKE, x, c.getY() + 1.5, z, 3, 0.8, 1.2, 0.3, 0.02);
                    if ((int) x % 6 == 0) w.spawnParticle(Particle.BLOCK, x, c.getY() + 1, z, 4, 0.8, 0.8, 0.3, 0, Material.SNOW_BLOCK.createBlockData());
                }
                for (Player p : a.inside()) {
                    Location l = p.getLocation();
                    if (Math.abs(l.getZ() - z) > 1.6 || hitSet.contains(p.getUniqueId())) continue;
                    if (sheltered(l)) continue;
                    hitSet.add(p.getUniqueId());
                    hit(p, 4.5, "雪崩");
                    chill(p);
                    p.setVelocity(new Vector(0, 0.5, 1.4));
                }
                if (k == steps - 1) {
                    collapse();
                    if (hard()) snowballs();
                }
            });
        });
    }

    /** 躲在還沒塌的石柱正後方（南側 12 格內）。 */
    private boolean sheltered(Location l) {
        Location c = a.center();
        double rz = l.getZ() - c.getBlockZ(), rx = l.getX() - c.getBlockX();
        for (int i = 0; i < fallen.length; i++) {
            if (fallen[i]) continue;
            double px = Layouts.SKADI_PILLAR_X[i];
            if (rx >= px - 0.2 && rx <= px + 3.2 && rz > Layouts.SKADI_PILLAR_Z + 3 && rz < Layouts.SKADI_PILLAR_Z + 15) return true;
        }
        return false;
    }

    private void collapse() {
        List<Integer> up = new ArrayList<>();
        for (int i = 0; i < fallen.length; i++) if (!fallen[i]) up.add(i);
        if (up.size() <= 2) return;                // 最後兩根不會塌，雪崩永遠有地方躲
        int i = up.get(rnd.nextInt(up.size()));
        fallen[i] = true;
        Location c = a.center();
        World w = c.getWorld();
        int bx = c.getBlockX() + Layouts.SKADI_PILLAR_X[i], bz = c.getBlockZ() + Layouts.SKADI_PILLAR_Z, by = c.getBlockY();
        for (int dx = 0; dx < 3; dx++) for (int dz = 0; dz < 3; dz++) for (int y = 0; y <= 8; y++) {
            var b = w.getBlockAt(bx + dx, by + y, bz + dz);
            if (b.getType() != Material.AIR && b.getType() != Material.BARRIER) b.setType(y == 0 ? Material.SNOW_BLOCK : Material.AIR, false);
        }
        Location m = new Location(w, bx + 1.5, by + 2, bz + 1.5);
        w.spawnParticle(Particle.BLOCK, m, 80, 1.5, 2, 1.5, 0, Material.STONE.createBlockData());
        sound(m, Sound.BLOCK_STONE_BREAK, 3f, 0.5f);
        say("一根石柱被雪崩沖垮了。");
    }

    private void snowballs() {
        Location c = a.center();
        int w = Math.max(warn(), 30);
        for (int s = 0; s < 2; s++) {
            double x = c.getBlockX() + (rnd.nextDouble() * 2 - 1) * (a.half() - 6);
            Location from = new Location(c.getWorld(), x, c.getY(), c.getBlockZ() - a.half() + 3);
            Vector dir = new Vector(0, 0, 1);
            double len = 2 * a.half() - 6;
            line(from, dir, len, 3.2, w);
            later(w, () -> {
                Set<UUID> hitSet = new HashSet<>();
                loop(0, 1, 20, k -> {
                    Location at = from.clone().add(dir.clone().multiply(len * (k + 1) / 20));
                    at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0, 1, 0), 12, 1, 1, 0.5, 0, Material.SNOW_BLOCK.createBlockData());
                    for (Player p : a.near(at, 2)) if (hitSet.add(p.getUniqueId())) { hit(p, 3.0, "雪球"); chill(p); a.knock(p, at, 1.0); }
                });
            });
        }
    }

    // ───────── 冰牙陷阱 ─────────
    private void traps(List<Player> in, long now) {
        nTrap = now + 16000;
        cast(12);
        act("cast");
        say("斯卡蒂在雪地裡埋下了冰牙陷阱。");
        while (traps.size() > 3) removeTrap(0);
        for (int i = 0; i < 3; i++) {
            Player p = random(in);
            Location g = p == null ? null : a.groundNear(p.getLocation(), 3, 7);
            if (g == null) g = randomSpot(4);
            Location t = g.clone();
            traps.add(t);
            trapProps.add(prop(t.clone().add(0, 0.25, 0), Material.PACKED_ICE, 0.6, rnd.nextFloat() * 360, 0));
            later(160, () -> { int k = traps.indexOf(t); if (k >= 0) removeTrap(k); });
        }
    }

    private void removeTrap(int i) {
        if (i < 0 || i >= traps.size()) return;
        traps.remove(i);
        ItemDisplay d = trapProps.remove(i);
        if (d != null) d.remove();
    }
}
