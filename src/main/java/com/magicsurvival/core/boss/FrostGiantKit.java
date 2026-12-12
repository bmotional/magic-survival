package com.magicsurvival.core.boss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 霜巨人（冰，藍階）：冰棍橫掃、冰柱崩落、霜息（掃射疊寒霜）、冰面碎裂。 */
final class FrostGiantKit extends BossKit {
    private long nMelee, nIcicle, nBreath, nCrack;
    private final Stacks frost = new Stacks("寒霜", 3, 4000);

    FrostGiantKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nIcicle = now + 5000; nBreath = now + 10000; nCrack = now + 14000;
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nBreath && dist < 10) { breath(near, now); return; }
        if (now >= nCrack && dist < 14) { crack(now); return; }
        if (now >= nIcicle) { icicles(in, now); return; }
        if (now >= nMelee && dist < 3 + a.bodyRadius() + 0.6) {
            nMelee = now + 2200;
            meleeCone("冰棍橫掃", 3.0, 3.0, 60, 1.0, 12);
        }
    }

    private void icicles(List<Player> in, long now) {
        nIcicle = now + 9000;
        cast(14);
        act("slam");
        sound(bossLoc(), Sound.ENTITY_IRON_GOLEM_ATTACK, 1.5f, 0.5f);
        int w = warn();
        List<Location> spots = new ArrayList<>();
        for (Player p : in) { if (spots.size() < 4) spots.add(ground(p.getLocation())); }
        while (spots.size() < 4) spots.add(randomSpot(4));
        for (Location s : spots) {
            disc(s, 2.5, w);
            loop(0, 3, w / 3, k -> {
                s.getWorld().spawnParticle(Particle.SNOWFLAKE, s.clone().add(0, 7 - k * 0.6, 0), 6, 0.4, 0.3, 0.4, 0.01);
                s.getWorld().spawnParticle(Particle.DUST, s.clone().add(0, 0.1, 0), 6, 1.2, 0, 1.2, 0, new Particle.DustOptions(org.bukkit.Color.fromRGB(40, 60, 80), 1.6f));
            });
            later(w, () -> {
                sound(s, Sound.BLOCK_GLASS_BREAK, 1.6f, 0.6f);
                s.getWorld().spawnParticle(Particle.BLOCK, s.clone().add(0, 0.6, 0), 40, 1, 0.5, 1, 0, Material.PACKED_ICE.createBlockData());
                for (Player p : a.near(s, 2.5)) { hit(p, 3.0, "冰柱崩落"); slow(p, 50, 1); }
            });
        }
    }

    private void breath(Player t, long now) {
        nBreath = now + 15000;
        int w = warn(), sweep = 60;
        cast(w + sweep + 10);
        act("gust");
        Location o = bossLoc().clone();
        Vector f0 = dirTo(o, t.getLocation());
        a.face(o.clone().add(f0));
        double r = 9 + a.bodyRadius();
        final int side = rnd.nextBoolean() ? 1 : -1;
        Vector start = rotate(f0, -60 * side);
        cone(o, start, r, 30, w);
        sound(o, Sound.ENTITY_POLAR_BEAR_WARNING, 2f, 0.5f);
        Map<UUID, Long> last = new HashMap<>();
        later(w, () -> loop(0, 2, sweep / 2, k -> {
            double prog = (double) (k * 2) / sweep;          // 0 → 1
            double deg;
            if (nightmare()) deg = prog < 0.5 ? -60 + 240 * prog : 60 - 240 * (prog - 0.5);     // 來回掃
            else deg = -60 + 120 * prog;
            Vector f = rotate(f0, deg * side);
            a.face(bossLoc().add(f));
            Location b = bossLoc();
            for (double d = 1.5; d <= r; d += 1.2) {
                Vector off = rotate(f, rnd.nextDouble() * 60 - 30).multiply(d);
                b.getWorld().spawnParticle(Particle.SNOWFLAKE, b.clone().add(off).add(0, 1.2, 0), 2, 0.2, 0.2, 0.2, 0.02);
            }
            if (k % 4 == 0) sound(b, Sound.BLOCK_POWDER_SNOW_STEP, 1.5f, 0.5f);
            long nowMs = System.currentTimeMillis();
            for (Player p : inCone(a.inside(), b, f, r, 30)) {
                if (nowMs - last.getOrDefault(p.getUniqueId(), 0L) < 1000) continue;
                last.put(p.getUniqueId(), nowMs);
                hit(p, 1.2, "霜息");
                slow(p, 30, 0);
                if (frost.add(p)) freeze(p, 30, "寒霜疊滿，全身結冰");
            }
        }));
    }

    private void crack(long now) {
        nCrack = now + 12000;
        int w = Math.min(warn(), 24);
        cast(w + 14);
        act("slam");
        Location o = ground(bossLoc());
        sound(o, Sound.BLOCK_GLASS_BREAK, 2f, 0.4f);
        int n = hard() ? 8 : 4 + rnd.nextInt(3);
        double base = rnd.nextDouble() * 360;
        List<Vector> dirs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Vector d = rotate(new Vector(1, 0, 0), base + i * 360.0 / n);
            dirs.add(d);
            line(o.clone().add(d.clone().multiply(1.5)), d, a.half() * 1.2, 1.6, w);
        }
        later(w, () -> {
            for (Vector d : dirs) {
                for (double s = 2; s < a.half() * 1.2; s += 1.0)
                    o.getWorld().spawnParticle(Particle.BLOCK, o.clone().add(d.clone().multiply(s)).add(0, 0.2, 0), 3, 0.3, 0.1, 0.3, 0, Material.ICE.createBlockData());
            }
            for (Player p : a.inside()) {
                for (Vector d : dirs) {
                    if (onLine(o.clone().add(d.clone().multiply(1.5)), d, a.half() * 1.2, 0.85, p.getLocation())) {
                        hit(p, 1.5, "冰面碎裂");
                        freeze(p, 20, "腳下的冰裂開，把你凍住了");
                        break;
                    }
                }
            }
        });
    }
}
