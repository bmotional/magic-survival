package com.magicsurvival.core.boss;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** 薩堤（毒，白階）：羊角頂撞、酒囊潑灑（毒酒池）、潘神之笛（吸人）。 */
final class SatyrKit extends BossKit {
    private long nMelee, nFlask, nFlute;

    SatyrKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nFlask = now + 4000; nFlute = now + 11000;
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nFlute && dist < 10) { flute(now); return; }
        if (now >= nFlask && dist > 3.5) { flask(in, near, now); return; }
        if (now >= nMelee && dist < 2.5 + a.bodyRadius() + 0.6) {
            nMelee = now + 2000;
            meleeCone("羊角頂撞", 2.5, 2.5, 50, 0.8, 10);
        }
    }

    private void flask(List<Player> in, Player near, long now) {
        nFlask = now + 7000;
        int w = warn();
        cast(14);
        act("rock");
        sound(bossLoc(), Sound.ENTITY_WITCH_THROW, 1.5f, 0.8f);
        List<Location> spots = new ArrayList<>();
        Player t1 = random(in);
        if (t1 == null) t1 = near;
        spots.add(ground(t1.getLocation()));
        if (nightmare()) {
            Player t2 = null;
            for (Player p : in) if (p != t1) { t2 = p; break; }
            if (t2 != null) spots.add(ground(t2.getLocation()));
            else {        // 單人：前後各一瓶
                Vector f = t1.getLocation().getDirection().setY(0);
                f = flat(f);
                spots.add(ground(t1.getLocation().clone().add(f.multiply(-4))));
            }
        }
        int poolTicks = nightmare() ? 120 : 80;
        for (Location s : spots) {
            shrink(s, 3, w, POISON);
            loop(0, 3, w / 3, k -> s.getWorld().spawnParticle(Particle.ITEM_SLIME, s.clone().add(0, 4 - k * 0.3, 0), 3, 0.2, 0.2, 0.2, 0));
            later(w, () -> {
                sound(s, Sound.ENTITY_SPLASH_POTION_BREAK, 1.6f, 0.7f);
                s.getWorld().spawnParticle(Particle.DUST, s.clone().add(0, 0.6, 0), 60, 1.5, 0.4, 1.5, 0, new Particle.DustOptions(POISON, 1.8f));
                for (Player p : a.near(s, 3)) { hit(p, 2.5, "酒囊潑灑"); poison(p, 4); }
                loop(10, 10, poolTicks / 10, k -> {        // 毒酒池（場地）
                    s.getWorld().spawnParticle(Particle.DUST, s.clone().add(0, 0.2, 0), 25, 1.6, 0.05, 1.6, 0, new Particle.DustOptions(POISON, 1.6f));
                    for (Player p : a.near(s, 3)) {
                        poison(p, 3);
                        blur(p, 30);
                    }
                });
            });
        }
    }

    private void flute(long now) {
        nFlute = now + 15000;
        int channel = 30;
        cast(channel + 30 + (hard() ? 24 : 4));
        act("gust");
        Location c = ground(bossLoc());
        disc(c, 8, channel);
        loop(0, 3, channel / 3, k -> {
            Location h = bossLoc().add(0, a.boss().getHeight(), 0);
            h.getWorld().spawnParticle(Particle.NOTE, h, 3, 0.6, 0.3, 0.6, 1);
            if (k % 3 == 0) sound(h, Sound.BLOCK_NOTE_BLOCK_FLUTE, 1.6f, 0.6f + k * 0.08f);
        });
        later(channel, () -> {
            say("笛聲變得黏膩甜美，雙腳不由自主地朝薩堤走去……");
            loop(0, 3, 10, k -> {          // 1.5 秒吸人
                Location b = bossLoc();
                for (Player p : a.near(ground(b), 8.5)) {
                    pull(p, b, 0.45);
                    p.getWorld().spawnParticle(Particle.NOTE, p.getLocation().add(0, 2, 0), 1, 0.2, 0.2, 0.2, 1);
                }
            });
            if (hard()) later(30, () -> {
                Location b = ground(bossLoc());
                disc(b, 3, 12);
                later(12, () -> {
                    sound(b, Sound.ENTITY_GOAT_RAM_IMPACT, 2f, 0.8f);
                    b.getWorld().spawnParticle(Particle.EXPLOSION, b, 2, 1, 0.1, 1, 0);
                    for (Player p : a.near(b, 3 + a.bodyRadius())) { hit(p, 2.5, "羊蹄跺地"); a.knock(p, b, 1.3); }
                });
            });
        });
    }
}
