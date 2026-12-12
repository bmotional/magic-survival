package com.magicsurvival.core.boss;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** 彌諾陶洛斯（地面，紅階）：牛角橫掃、衝撞（撞牆自暈）、踐踏、怒吼；半血狂暴連續衝撞。 */
final class MinotaurKit extends BossKit {
    private long nMelee, nStomp, nCharge, nRoar, lastStomp;
    private boolean enraged;
    private boolean stunnedSelf;

    MinotaurKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nStomp = now + 6000; nCharge = now + 5000; nRoar = now + 12000;
    }

    @Override public double takenMult(Player src) { return stunnedSelf ? 1.25 : 1.0; }

    @Override public void field(List<Player> in, long now) {
        if (!enraged && a.hpFrac() <= 0.5) {
            enraged = true;
            say("彌諾陶洛斯的鼻息噴出白霧，雙眼一片血紅。");
            sound(bossLoc(), Sound.ENTITY_RAVAGER_ROAR, 2.5f, 0.5f);
            a.chaseSpeed(1.15);
        }
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        double reach = 3 + a.bodyRadius();
        if (now >= nRoar && dist < 12) { roar(now); return; }
        if (now >= nStomp && dist < 6 + a.bodyRadius()) {
            stomp(now);
            if (hard() && enraged) later(warn() + 14, () -> { Player t = a.nearest(); if (t != null) charge(t, 1, System.currentTimeMillis()); });
            return;
        }
        if (now >= nCharge && dist > 5 && now - lastStomp >= 2500) {
            charge(near, enraged && !easy() ? 2 : 1, now);
            return;
        }
        if (now >= nMelee && dist < reach + 0.6) {
            nMelee = now + 2000;
            meleeCone("牛角橫掃", 3.0, 3.0, 60, 1.0, 10);
        }
    }

    private void roar(long now) {
        nRoar = now + 20000;
        int w = warn();
        cast(w + 10);
        act("slam");
        sound(bossLoc(), Sound.ENTITY_RAVAGER_ROAR, 2f, 0.7f);
        disc(bossLoc(), 12, w);
        later(w, () -> {
            Location c = bossLoc();
            sound(c, Sound.ENTITY_RAVAGER_ROAR, 3f, 0.45f);
            ring(ground(c), 6, org.bukkit.Color.RED, 2f);
            ring(ground(c), 12, org.bukkit.Color.RED, 2f);
            for (Player p : a.near(ground(c), 12)) {
                vulnerable(p, 8000, 1.2);
                hitFx(p.getLocation());
                if (nightmare()) slow(p, 80, 0);
            }
        });
    }

    private void stomp(long now) {
        nStomp = now + 10000;
        lastStomp = now;
        int w = warn();
        cast(w + 8);
        act("slam");
        Location c = ground(bossLoc());
        sound(c, Sound.ENTITY_RAVAGER_STEP, 2f, 0.5f);
        disc(c, 6, w);
        later(w, () -> {
            c.getWorld().spawnParticle(Particle.EXPLOSION, c, 4, 2, 0.2, 2, 0);
            sound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.5f, 0.6f);
            for (Player p : a.near(c, 6)) {
                hit(p, 4, "踐踏");
                slow(p, 40, 1);
                launch(p, 0.5);
                blur(p, 40);
                later(6, () -> stun(p, 10, "被踐踏震倒"));
            }
        });
    }

    private void charge(Player target, int times, long now) {
        if (target == null) return;
        nCharge = now + 9000;
        int w = warn();
        Location from = bossLoc().clone();
        Vector d = dirTo(from, target.getLocation());
        double free = clearDist(from, d, 18);
        double len = Math.max(4, free);
        boolean wall = free < 18;
        cast(w + 40);
        a.face(from.clone().add(d));
        act("charge");
        sound(from, Sound.ENTITY_RAVAGER_ROAR, 1.5f, 1.0f);
        line(from, d, len, 3.2, w);
        Set<UUID> hit = new HashSet<>();
        final int steps = (int) Math.ceil(len / 1.2);
        later(w, () -> loop(0, 1, steps, k -> {
            a.groundStep(d.clone().multiply(1.2));
            Location l = bossLoc();
            l.getWorld().spawnParticle(Particle.CLOUD, l, 6, 0.6, 0.1, 0.6, 0.02);
            for (Player p : a.near(ground(l), 2.2 + a.bodyRadius() * 0.6)) {
                if (!hit.add(p.getUniqueId())) continue;
                hit(p, 5, "衝撞");
                p.setVelocity(d.clone().multiply(1.6).setY(0.4));
            }
            if (k == steps - 1) {
                if (wall) selfStun();
                else if (times > 1) later(12, () -> { Player t = a.nearest(); charge(t, times - 1, System.currentTimeMillis()); });
                else a.unlock(4);
            }
        }));
    }

    private void selfStun() {
        int t = nightmare() ? 40 : 60;
        Location l = bossLoc();
        sound(l, Sound.ENTITY_IRON_GOLEM_DAMAGE, 2f, 0.5f);
        sound(l, Sound.ENTITY_RAVAGER_STUNNED, 2f, 0.8f);
        say("牛角狠狠撞進牆裡，彌諾陶洛斯晃著腦袋，一時站不穩。");
        stunnedSelf = true;
        cast(t);
        loop(0, 5, t / 5, k -> l.getWorld().spawnParticle(Particle.CRIT, bossLoc().add(0, a.boss().getHeight() + 0.3, 0), 8, 0.6, 0.2, 0.6, 0));
        later(t, () -> stunnedSelf = false);
    }
}
