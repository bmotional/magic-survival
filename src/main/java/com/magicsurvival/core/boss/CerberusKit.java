package com.magicsurvival.core.boss;

import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** 地獄三頭犬（火，紅階）：三頭輪咬、三頭吐息（旋轉火錐）、不許離開（鎖鏈拉回）、蛇尾反咬；66%／33% 各垂下一顆頭。 */
final class CerberusKit extends BossKit {
    private static final int[][] PILLARS = {{-30, -18}, {27, -18}, {-30, 16}, {27, 16}, {-16, -33}, {13, -33}, {-16, 31}, {13, 31}};
    private long nMelee, nBreath, nTail;
    private int heads = 3;
    private final Map<UUID, Long> farSince = new HashMap<>();
    private final Map<UUID, Long> chainCd = new HashMap<>();

    CerberusKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nBreath = now + 8000; nTail = now + 5000;
    }

    @Override public void field(List<Player> in, long now) {
        double hp = a.hpFrac();
        int want = hp > 0.66 ? 3 : hp > 0.33 ? 2 : 1;
        if (want < heads) {
            heads = want;
            say("一顆頭垂了下去，餘下的" + (heads == 2 ? "兩" : "一") + "顆更加狂怒。");
            sound(bossLoc(), Sound.ENTITY_WOLF_WHINE, 2f, 0.5f);
            sound(bossLoc(), Sound.ENTITY_RAVAGER_ROAR, 2.5f, 0.6f);
            a.chaseSpeed(1.0 + (3 - heads) * 0.12);
        }
        double limit = hard() ? 16 : 20;
        Location b = bossLoc();
        for (Player p : in) {
            UUID id = p.getUniqueId();
            if (dxz(p.getLocation(), b) <= limit) { farSince.remove(id); continue; }
            long since = farSince.computeIfAbsent(id, k -> now);
            if (now - since >= 3000 && now >= chainCd.getOrDefault(id, 0L)) {
                chainCd.put(id, now + 6000);
                farSince.remove(id);
                chain(p);
            }
        }
    }

    /** 不許離開：離太遠 3 秒，最近的鎖鏈柱發光，鐵鏈把人拖回來 1.5 秒。 */
    private void chain(Player p) {
        Location c = a.center();
        Location best = null;
        double bd = 1e9;
        for (int[] q : PILLARS) {
            Location l = c.clone().add(q[0] + 2, 0, q[1] + 2);
            double d = dxz(l, p.getLocation());
            if (d < bd) { bd = d; best = l; }
        }
        final Location pil = best;
        sound(pil, Sound.ITEM_ARMOR_EQUIP_CHAIN, 2f, 0.5f);
        sound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_CHAIN, 1.6f, 0.6f);
        p.sendActionBar(net.kyori.adventure.text.Component.text("冥府的鎖鏈纏上了你的腳踝！", net.kyori.adventure.text.format.NamedTextColor.RED));
        loop(0, 2, 15, k -> {
            Location top = pil.clone().add(0, 4, 0);
            top.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, top, 6, 1.2, 2, 1.2, 0.02);
            Vector d = p.getLocation().add(0, 1, 0).toVector().subtract(top.toVector());
            double len = d.length();
            d.normalize();
            for (double s = 0; s < len; s += 0.9) top.getWorld().spawnParticle(Particle.CRIT, top.clone().add(d.clone().multiply(s)), 1, 0, 0, 0, 0);
            pull(p, bossLoc(), 0.55);
            if (k == 0) hit(p, 1.5, "不許離開");
        });
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        Location b = bossLoc();
        if (now >= nTail) {
            for (Player p : in) {
                if (inCone(b, facing().multiply(-1), p.getLocation(), 6 + a.bodyRadius(), 60)) { tail(now); return; }
            }
        }
        if (now >= nBreath && dist < 14) { breath(near, now); return; }
        if (now >= nMelee && dist < 5 + a.bodyRadius() * 0.6) { bites(near, now); }
    }

    private void bites(Player t, long now) {
        nMelee = now + 2600;
        cast(10 + heads * 8 + 4);
        Location o = bossLoc();
        Vector f = dirTo(o, t.getLocation());
        a.face(o.clone().add(f));
        double r = 5 + a.bodyRadius() * 0.6;
        cone(o, f, r, 60, 10);
        for (int i = 0; i < heads; i++) {
            final int ii = i;
            later(10 + i * 8, () -> {
                act("melee");
                sound(bossLoc(), Sound.ENTITY_WOLF_GROWL, 1.8f, 0.6f + ii * 0.1f);
                Vector fi = rotate(f, (ii - 1) * 30);
                bossLoc().getWorld().spawnParticle(Particle.FLAME, bossLoc().add(fi.clone().multiply(3)).add(0, 1.5, 0), 10, 0.5, 0.4, 0.5, 0.02);
                for (Player p : inCone(a.inside(), bossLoc(), f, r, 60)) { hit(p, 1.8, "三頭輪咬"); a.knock(p, bossLoc(), 0.4); }
            });
        }
    }

    private void breath(Player t, long now) {
        nBreath = now + 13000;
        int w = warn(), dur = 60;
        cast(w + dur + 8);
        a.hold(true);
        act("gust");
        Location o = bossLoc().clone();
        Vector f0 = dirTo(o, t.getLocation());
        double r = 12 + a.bodyRadius() * 0.6;
        double[] offs = heads == 3 ? new double[]{-60, 0, 60} : heads == 2 ? new double[]{-40, 40} : new double[]{0};
        for (double off : offs) cone(o, rotate(f0, off), r, 20, w);
        sound(o, Sound.ENTITY_BLAZE_AMBIENT, 2f, 0.5f);
        double total = 90 + (3 - heads) * 30;
        int side = rnd.nextBoolean() ? 1 : -1;
        Map<UUID, Long> last = new HashMap<>();
        later(w, () -> loop(0, 2, dur / 2, k -> {
            double prog = (double) (k * 2) / dur;
            double rot = nightmare() ? (prog < 0.5 ? total * prog * 2 : total * (1 - (prog - 0.5) * 2)) : total * prog;
            Location b = bossLoc();
            if (k % 5 == 0) sound(b, Sound.ENTITY_BLAZE_SHOOT, 1.6f, 0.6f);
            long nowMs = System.currentTimeMillis();
            for (double off : offs) {
                Vector f = rotate(f0, off + rot * side);
                for (int i = 0; i < 6; i++) {
                    Vector d = rotate(f, rnd.nextDouble() * 40 - 20).multiply(1.5 + rnd.nextDouble() * (r - 1.5));
                    b.getWorld().spawnParticle(Particle.FLAME, b.clone().add(d).add(0, 1.0, 0), 1, 0.1, 0.2, 0.1, 0.01);
                }
                for (Player p : inCone(a.inside(), b, f, r, 20)) {
                    if (nowMs - last.getOrDefault(p.getUniqueId(), 0L) < 500) continue;
                    last.put(p.getUniqueId(), nowMs);
                    hit(p, 1.3, "三頭吐息");
                    burn(p, 3);
                }
            }
            if (k == dur / 2 - 1) a.hold(false);
        }));
    }

    private void tail(long now) {
        nTail = now + 8000;
        int w = Math.min(warn(), 24);
        cast(w + 8);
        Location o = bossLoc().clone();
        Vector back = facing().multiply(-1);
        double r = 6 + a.bodyRadius();
        cone(o, back, r, 60, w);
        sound(o, Sound.ENTITY_SILVERFISH_AMBIENT, 2f, 0.5f);
        later(w, () -> {
            sound(o, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 2f, 0.6f);
            for (Player p : inCone(a.inside(), bossLoc(), back, r, 60)) {
                hit(p, 2.5, "蛇尾反咬");
                poison(p, 4);
                a.knock(p, bossLoc(), 1.3);
            }
        });
    }
}
