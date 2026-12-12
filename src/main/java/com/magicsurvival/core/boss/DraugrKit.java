package com.magicsurvival.core.boss;

import com.magicsurvival.core.BossVisual;
import com.magicsurvival.core.Status;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;

/** 亡靈戰士（地面，白階）：古劍斬、遁土（鑽地突襲）、膨脹劈砍。 */
final class DraugrKit extends BossKit {
    private long nMelee, nBurrow, nCleave;
    private boolean sunk;

    DraugrKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nBurrow = now + 9000; nCleave = now + 6000;
    }

    @Override public double takenMult(Player src) { return sunk ? 0 : 1.0; }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nBurrow && dist > 4) { burrow(in, near, now); return; }
        if (now >= nCleave && dist < 6 + a.bodyRadius()) { cleave(near, now); return; }
        if (now >= nMelee && dist < 3 + a.bodyRadius() + 0.6) {
            nMelee = now + 2200;
            meleeCone("古劍斬", 2.5, 3.0, 60, 0.7, 10);
        }
    }

    private void burrow(List<Player> in, Player target, long now) {
        nBurrow = now + 13000;
        int follow = 20, lock = 20;
        cast(40 + follow + lock + 30 + (nightmare() ? 60 : 0));
        Location start = bossLoc().clone();
        sound(start, Sound.ENTITY_ZOMBIE_AMBIENT, 1.6f, 0.5f);
        say("亡靈戰士沉入墓土，地面下傳來刮擦聲……");
        loop(0, 2, 10, k -> {          // 0.5 秒慢慢沉下去
            start.getWorld().spawnParticle(Particle.BLOCK, start, 20, 0.8, 0.2, 0.8, 0, Material.COARSE_DIRT.createBlockData());
            a.place(bossLoc().add(0, -0.35, 0));
        });
        later(12, () -> { sunk = true; a.place(ground(start).add(0, -3.6, 0)); });
        later(20, () -> emerge(target, follow, lock, nightmare() ? 1 : 0, in));
    }

    /** 土圈追著目標，鎖定後從地底衝出。 */
    private void emerge(Player target, int follow, int lock, int more, List<Player> in) {
        final Location spot = ground(target.getLocation());
        loop(0, 2, (follow + lock) / 2, k -> {
            if (k * 2 < follow && target.isOnline() && !target.isDead()) {
                Location t = ground(target.getLocation());
                spot.setX(t.getX()); spot.setZ(t.getZ());
            }
            for (int i = 0; i < 14; i++) {
                double ang = 2 * Math.PI * i / 14 + k * 0.2;
                spot.getWorld().spawnParticle(Particle.BLOCK, spot.getX() + Math.cos(ang) * 2.5, spot.getY() + 0.2, spot.getZ() + Math.sin(ang) * 2.5,
                        2, 0.05, 0.05, 0.05, 0, Material.ROOTED_DIRT.createBlockData());
            }
            if (k * 2 == follow) { disc(spot, 2.5, lock); sound(spot, Sound.BLOCK_ROOTED_DIRT_BREAK, 1.5f, 0.6f); }
        });
        later(follow + lock, () -> {
            sunk = false;
            a.place(spot.clone().add(0, 0.05, 0));
            sound(spot, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 1.6f, 0.6f);
            spot.getWorld().spawnParticle(Particle.BLOCK, spot.clone().add(0, 0.5, 0), 80, 1.5, 0.6, 1.5, 0, Material.COARSE_DIRT.createBlockData());
            for (Player p : a.near(spot, 2.5 + a.bodyRadius() * 0.5)) {
                hit(p, 4, "遁土突襲");
                launch(p, 0.6);
            }
            if (hard()) {           // 墳手：落點周圍緩速
                for (int t = 0; t < 3; t++) {
                    final int tt = t;
                    later(1 + tt * 20, () -> {
                        spot.getWorld().spawnParticle(Particle.SOUL, spot.clone().add(0, 0.3, 0), 16, 1.5, 0.1, 1.5, 0.01);
                        for (Player p : a.near(spot, 3)) slow(p, 30, 2);
                    });
                }
            }
            if (more > 0) {          // 夢魘：再鑽一次，追另一位玩家
                later(20, () -> {
                    Player next = target;
                    for (Player p : a.inside()) if (p != target) { next = p; break; }
                    final Player nx = next;
                    sunk = true;
                    Location at = bossLoc().clone();
                    at.getWorld().spawnParticle(Particle.BLOCK, at, 30, 0.8, 0.2, 0.8, 0, Material.COARSE_DIRT.createBlockData());
                    a.place(ground(at).add(0, -3.6, 0));
                    later(6, () -> emerge(nx, follow, lock, more - 1, in));
                });
            } else {
                say("牠半截身子卡在土裡，正掙扎著爬出來。");
                a.unlock(30);
            }
        });
    }

    private void cleave(Player target, long now) {
        nCleave = now + 9000;
        int w = Math.max(warn(), 26);
        cast(w + 16);
        Location o = bossLoc().clone();
        Vector f = dirTo(o, target.getLocation());
        a.face(o.clone().add(f));
        BossVisual.grow(a.boss(), 1.3);
        sound(o, Sound.ENTITY_ZOMBIE_VILLAGER_CONVERTED, 1.5f, 0.5f);
        act("slam");
        double r = 5 + a.bodyRadius();
        cone(o, f, r, 45, w);
        later(w, () -> {
            sound(o, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 2f, 0.5f);
            o.getWorld().spawnParticle(Particle.SWEEP_ATTACK, o.clone().add(f.clone().multiply(2.5)).add(0, 1, 0), 6, 1.2, 0.3, 1.2, 0);
            for (Player p : inCone(a.inside(), bossLoc(), f, r, 45)) {
                hit(p, 5, "膨脹劈砍");
                Vector kb = dirTo(bossLoc(), p.getLocation());
                p.setVelocity(kb.clone().multiply(1.5).setY(0.35));
                Status.watchWall(plugin, p, kb, 14, () -> {
                    sound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.6f);
                    stun(p, 30, "被劈飛撞上牆");
                });
            }
            later(14, () -> BossVisual.grow(a.boss(), 1.0));
        });
    }
}
