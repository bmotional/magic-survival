package com.magicsurvival.core.boss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** 卡庫斯（火，白階）：炭拳、噴煙（前方扇形燃燒＋模糊）、掀洞頂（三個收縮圈落石）。 */
final class CacusKit extends BossKit {
    private long nMelee, nSmoke, nRoof;

    CacusKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nSmoke = now + 6000; nRoof = now + 10000;
        a.boss().setVisualFire(true);
    }

    @Override public void field(List<Player> in, long now) {
        // 煙只在地面低處飄（不擋視線）
        if (now % 1000 < 200) {
            for (Player p : in) p.spawnParticle(Particle.CAMPFIRE_COSY_SMOKE, p.getLocation().add(0, 0.2, 0), 2, 4, 0.05, 4, 0.002);
        }
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nRoof) { roof(in, now); return; }
        if (now >= nSmoke && dist < 7 + a.bodyRadius()) { smoke(near, now); return; }
        if (now >= nMelee && dist < 2.5 + a.bodyRadius() + 0.6) {
            nMelee = now + 2000;
            meleeCone("炭拳", 2.5, 2.5, 50, 0.6, 10);
        }
    }

    private void smoke(Player near, long now) {
        nSmoke = now + 8000;
        int w = Math.max(warn(), 30);
        boolean twice = nightmare();
        cast(w + 8 + (twice ? w + 8 : 0));
        Location o = bossLoc().clone();
        Vector f = dirTo(o, near.getLocation());
        a.face(o.clone().add(f));
        breath(f, w);
        if (twice) later(w + 8, () -> {
            Vector back = f.clone().multiply(-1);
            a.face(bossLoc().clone().add(back));
            say("卡庫斯猛地轉身，又吸了一口氣。");
            breath(back, w);
        });
    }

    private void breath(Vector f, int w) {
        Location o = bossLoc().clone();
        cone(o, f, 6 + a.bodyRadius(), 45, w);
        loop(0, 4, w / 4, k -> {
            Location h = bossLoc().add(0, a.boss().getHeight() * 0.8, 0);
            h.getWorld().spawnParticle(Particle.FLAME, h, 4, 0.2, 0.2, 0.2, 0.01);
        });
        later(w, () -> {
            Location b = bossLoc();
            sound(b, Sound.ENTITY_BLAZE_SHOOT, 2f, 0.6f);
            for (double d = 1; d <= 6 + a.bodyRadius(); d += 0.7) {
                for (int s = -3; s <= 3; s++) {
                    Vector v = rotate(f, s * 14).multiply(d);
                    Location l = b.clone().add(v).add(0, 1, 0);
                    l.getWorld().spawnParticle(Particle.LARGE_SMOKE, l, 1, 0.2, 0.2, 0.2, 0.01);
                    if (s % 2 == 0) l.getWorld().spawnParticle(Particle.FLAME, l, 1, 0.2, 0.2, 0.2, 0.01);
                }
            }
            for (Player p : inCone(a.inside(), b, f, 6 + a.bodyRadius(), 45)) {
                hit(p, 3.0, "噴煙");
                burn(p, 3);
                blur(p, 40);
            }
        });
    }

    private void roof(List<Player> in, long now) {
        nRoof = now + 13000;
        cast(18);
        act("slam");
        sound(bossLoc(), Sound.ENTITY_IRON_GOLEM_ATTACK, 2f, 0.5f);
        say("卡庫斯捶打洞壁，洞頂的石塊開始鬆動。");
        int w = Math.max(warn(), 30);
        List<Location> spots = new ArrayList<>();
        Player t = random(in);
        if (t != null) spots.add(ground(t.getLocation()));
        while (spots.size() < 3) spots.add(randomSpot(3));
        for (Location s : spots) {
            shrink(s, 2.5, w, FIRE);
            loop(0, 3, w / 3, k -> s.getWorld().spawnParticle(Particle.FALLING_DUST, s.clone().add(0, 7, 0), 4, 0.6, 0.1, 0.6, 0, Material.STONE.createBlockData()));
            later(w, () -> {
                sound(s, Sound.BLOCK_STONE_BREAK, 2f, 0.5f);
                s.getWorld().spawnParticle(Particle.BLOCK, s.clone().add(0, 0.5, 0), 50, 1.2, 0.4, 1.2, 0, Material.STONE.createBlockData());
                for (Player p : a.near(s, 2.5)) { fieldHit(p, 3.5, "掀洞頂"); stun(p, 10, "被落石砸到"); }
                if (hard()) loop(10, 10, 6, k -> {         // 困難：落石燒成小火區 3 秒
                    s.getWorld().spawnParticle(Particle.FLAME, s.clone().add(0, 0.2, 0), 12, 1.2, 0.05, 1.2, 0.01);
                    for (Player p : a.near(s, 2.2)) burn(p, 2);
                });
            });
        }
    }
}
