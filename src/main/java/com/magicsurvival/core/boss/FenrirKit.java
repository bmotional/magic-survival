package com.magicsurvival.core.boss;

import com.magicsurvival.core.BossVisual;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 芬里爾（冰，金階）：冰爪拍擊、裂顎咬、冰原撲擊、天地之口、掙鏈、芬布爾寒嚎、日月追獵。
 * 模型放大 1.5 倍（肩高約 13 格、身長約 36 格）；咬與撲之前會把頭壓到玩家的高度停一下，這時最容易看清牠的臉，
 * 臉（雙眼到口鼻）是弱點：打中傷害 ×1.5【草稿】。
 * 100–60%：被鎖在中央巨岩 16 格內；60%：鎖鏈鬆到 30 格、掙鏈更快；30%：鎖鏈斷了，自由行動、日月追獵、天地之口更頻繁。
 */
final class FenrirKit extends BossKit {
    private static final double ROCK = 9.5;
    private long nMelee, nJaw, nChain, nHowl, nHunt, nBite, nPounce;
    /** 臉部弱點的中心與口鼻（模型像素，跟 tools/gen_boss_red.py 的 FEN_FACE 同一點）。 */
    private static final double[] FACE = {8, 186, -174}, MOUTH = {8, 156, -182}, EYE_L = {-6, 188.5, -158}, EYE_R = {22, 188.5, -158};
    /** 低頭咬的時候，嘴落在身體中心前方約 18.5 格。 */
    private static final double BITE_REACH = 18.5, BITE_R = 4.5;
    private static final double WEAK_MULT = 1.5;
    private org.bukkit.entity.Slime face;
    private int phase = 0;
    private final Stacks frost = new Stacks("寒霜", 3, 6000);
    private boolean blizzard;
    private final Map<UUID, Location> lastPos = new HashMap<>();
    private final Map<UUID, Long> stillSince = new HashMap<>();

    FenrirKit(BossArena a) { super(a); }

    /** 鎖鏈長度從巨岩邊緣算起：16 格、30 格、斷了。 */
    private double leashR() { return phase == 0 ? ROCK + 16 : phase == 1 ? ROCK + 30 : 0; }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nJaw = now + 9000; nChain = now + 14000; nHowl = now + 20000; nHunt = now;
        nBite = now + 5000; nPounce = now + 11000;
        spawnFace();
        a.leash(leashR());
        Location c = a.center();
        double ang = Math.toRadians(-90 + 22.5);
        double r0 = ROCK + a.bodyRadius() + 4;
        Location st = a.groundNear(c.clone().add(Math.cos(ang) * r0, 0, Math.sin(ang) * r0), 0, 0.1);
        if (st != null) a.place(st);
    }

    @Override public void field(List<Player> in, long now) {
        double hp = a.hpFrac();
        if (phase == 0 && hp <= 0.6) {
            phase = 1;
            say("鎖鏈發出了一聲輕得像貓步的脆響。");
            sound(a.center(), org.bukkit.Sound.BLOCK_ANVIL_LAND, 2f, 1.6f);
            a.leash(leashR());
        }
        if (phase == 1 && hp <= 0.3) {
            phase = 2;
            say("鎖鏈斷了。諸神黃昏開始了。");
            sound(a.center(), Sound.ENTITY_WITHER_BREAK_BLOCK, 3f, 0.5f);
            sound(a.center(), Sound.ENTITY_WOLF_GROWL, 3f, 0.5f);
            a.leash(0);
            a.chaseSpeed(1.2);
        }
        if (blizzard) {
            for (Player p : in) {
                UUID id = p.getUniqueId();
                Location l = p.getLocation();
                Location last = lastPos.get(id);
                if (last == null || dxz(last, l) > 0.35) { lastPos.put(id, l.clone()); stillSince.put(id, now); continue; }
                if (now - stillSince.getOrDefault(id, now) >= 1500) {
                    stillSince.put(id, now);
                    p.getWorld().spawnParticle(Particle.SNOWFLAKE, l.clone().add(0, 1, 0), 15, 0.3, 0.6, 0.3, 0.02);
                    if (frost.add(p)) freeze(p, 30, "站著不動，被暴風雪凍住了");
                    else slow(p, 30, 0);
                }
            }
        }
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        long jawCd = phase == 2 ? 8000 : 12000;
        if (phase == 2 && now >= nHunt) { hunt(now); return; }
        if (now >= nJaw) { nJaw = now + jawCd; jaw(in); if (hard()) later(10, () -> jaw(a.inside())); return; }
        if (phase < 2 && now >= nChain) { chainSweep(now); return; }
        if ((phase >= 1 || nightmare()) && now >= nHowl) { howl(now); return; }
        if (now >= nPounce && dist > 16) { Player t = random(in); if (t != null && dxz(t.getLocation(), bossLoc()) > 16) { pounce(t, now); return; } }
        if (now >= nBite && Math.abs(dist - BITE_REACH) < BITE_R) { bite(near, now); return; }      // 玩家正好在低頭時嘴會落下的地方
        if (now >= nMelee && dist < 7 + a.bodyRadius() * 0.4) {
            nMelee = now + 2400;
            cast(18);
            act("melee");
            Location o = bossLoc();
            Vector f = dirTo(o, near.getLocation());
            a.face(o.clone().add(f));
            double r = 7 + a.bodyRadius() * 0.4;
            cone(o, f, r, 60, 12);
            later(12, () -> {
                sound(bossLoc(), Sound.ENTITY_IRON_GOLEM_ATTACK, 2f, 0.5f);
                for (Player p : inCone(a.inside(), bossLoc(), f, r, 60)) {
                    hit(p, 3.0, "冰爪拍擊");
                    a.knock(p, bossLoc(), 1.0);
                    if (frost.add(p)) freeze(p, 30, "寒霜疊滿，全身結冰");
                }
            });
        }
    }

    /** 天地之口：天色變暗，半徑 10 的巨顎陰影，2 秒後重擊。 */
    private void jaw(List<Player> in) {
        Player t = random(in);
        if (t == null) return;
        cast(14);
        act("slam");
        Location s = ground(t.getLocation());
        for (Player p : a.inside()) blur(p, 30);
        sound(s, Sound.ENTITY_WARDEN_ROAR, 1.6f, 0.5f);
        disc(s, 10, 40);
        loop(0, 4, 10, k -> {
            ring(s, 10, Color.fromRGB(20, 20, 40), 2.2f);
            ring(s, 10 * (1 - k / 10.0), Color.fromRGB(60, 60, 90), 1.6f);
            if (k % 3 == 0) sound(s, Sound.ENTITY_WARDEN_HEARTBEAT, 2f, 0.5f);
        });
        later(40, () -> {
            sound(s, Sound.ENTITY_GENERIC_EXPLODE, 2.5f, 0.4f);
            s.getWorld().spawnParticle(Particle.EXPLOSION, s, 8, 4, 0.5, 4, 0);
            s.getWorld().spawnParticle(Particle.SNOWFLAKE, s.clone().add(0, 1, 0), 120, 5, 1, 5, 0.05);
            for (Player p : a.near(s, 10)) { hit(p, 5.5, "天地之口"); launch(p, 0.5); }
        });
    }

    /** 掙鏈：芬里爾繞著巨岩跑半圈，拖著的鎖鏈掃過地面（跳不過；躲到鎖鏈長度外或巨岩另一側）。 */
    private void chainSweep(long now) {
        nChain = now + (phase == 1 ? 11000 : 15000);
        int w = warn();
        int dur = phase == 1 ? 30 : 40;
        cast(w + dur + 10);
        a.hold(true);
        Location c = a.center();
        Location b = bossLoc();
        double R = Math.max(ROCK + a.bodyRadius() + 1, Math.min(leashR(), dxz(b, c)));
        double ang0 = Math.atan2(b.getZ() - c.getZ(), b.getX() - c.getX());
        int side = rnd.nextBoolean() ? 1 : -1;
        sound(b, Sound.ITEM_ARMOR_EQUIP_CHAIN, 2f, 0.5f);
        say("芬里爾猛地一扯，鎖鏈在冰原上橫掃過來！");
        // 預警：半圓的掃過範圍
        loop(0, 3, w / 3, k -> {
            for (int i = 0; i <= 18; i++) {
                double ang = ang0 + side * Math.PI * i / 18;
                for (double r = ROCK; r <= R + 3; r += 1.5)
                    c.getWorld().spawnParticle(Particle.DUST, c.getX() + Math.cos(ang) * r, c.getY() + 0.15, c.getZ() + Math.sin(ang) * r, 1, 0, 0, 0, 0,
                            new Particle.DustOptions(Color.RED, 1.2f));
            }
        });
        Set<UUID> hitSet = new HashSet<>();
        later(w, () -> loop(0, 1, dur, k -> {
            double ang = ang0 + side * Math.PI * (k + 1) / dur;
            Location to = new Location(c.getWorld(), c.getX() + Math.cos(ang) * R, c.getY(), c.getZ() + Math.sin(ang) * R);
            Location g = a.groundNear(to, 0, 0.1);
            if (g != null) { g.setYaw(yawOf(new Vector(-Math.sin(ang) * side, 0, Math.cos(ang) * side))); a.place(g); }
            Vector d = new Vector(Math.cos(ang), 0, Math.sin(ang));
            for (double r = ROCK; r <= R + 3; r += 0.8)
                c.getWorld().spawnParticle(Particle.CRIT, c.getX() + d.getX() * r, c.getY() + 0.4, c.getZ() + d.getZ() * r, 1, 0, 0, 0, 0);
            for (Player p : a.inside()) {
                double pr = dxz(p.getLocation(), c);
                if (pr < ROCK - 0.5 || pr > R + 3) continue;
                double pa = Math.atan2(p.getLocation().getZ() - c.getZ(), p.getLocation().getX() - c.getX());
                double diff = Math.abs(Math.atan2(Math.sin(pa - ang), Math.cos(pa - ang)));
                if (diff * pr < 1.2 && hitSet.add(p.getUniqueId())) {
                    hit(p, 4.0, "掙鏈");
                    p.setVelocity(new Vector(-Math.sin(ang) * side, 0.3, Math.cos(ang) * side).multiply(1.2));
                }
            }
            if (k == dur - 1) a.hold(false);
        }));
    }

    /** 芬布爾寒嚎：8 秒暴風雪，站著不動超過 1.5 秒就疊寒霜，3 層凍結。 */
    private void howl(long now) {
        nHowl = now + 24000;
        cast(24);
        act("gust");
        sound(bossLoc(), Sound.ENTITY_WOLF_GROWL, 3f, 0.4f);
        say("芬里爾仰天長嚎，芬布爾之冬降臨了。別停下腳步！");
        blizzard = true;
        lastPos.clear(); stillSince.clear();
        loop(0, 4, 40, k -> {
            for (Player p : a.inside()) {
                p.spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0, 3, 0), 60, 6, 3, 6, 0.08);
                p.spawnParticle(Particle.CLOUD, p.getLocation().add(0, 2, 0), 10, 6, 2, 6, 0.02);
            }
            if (k == 39) blizzard = false;
        });
    }

    // ───────── 臉部弱點 ─────────

    /** 臉的判定：隱形、不會動的史萊姆，每 tick 貼到模型臉上（打中它＝打中芬里爾 ×1.5）。 */
    private void spawnFace() {
        Location at = bossLoc().add(0, 8, 0);
        face = summon(org.bukkit.entity.Slime.class, at, 1000, 7.0, null);
        face.setSize(1);                                // 換尺寸會重設生命，所以下面再補回來
        var mh = face.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        if (mh != null) { mh.setBaseValue(1000); face.setHealth(1000); }
        var sc = face.getAttribute(org.bukkit.attribute.Attribute.SCALE);
        if (sc != null) sc.setBaseValue(7.0);          // 約 3.6 格見方：雙眼到口鼻
        face.setInvisible(true);
        face.setGravity(false);
        face.setCollidable(false);
        face.setInvulnerable(false);
        loop(1, 1, Integer.MAX_VALUE, k -> followFace());
    }

    private void followFace() {
        if (face == null || face.isDead()) return;
        Location p = BossVisual.modelPoint(a.boss(), "head", FACE[0], FACE[1], FACE[2]);
        if (p == null) return;
        p.subtract(0, face.getHeight() / 2, 0);
        p.setYaw(0); p.setPitch(0);
        face.teleport(p);
    }

    @Override public double weakMult(org.bukkit.entity.Entity e) { return face != null && face.equals(e) ? WEAK_MULT : 0; }
    @Override public boolean hasWeakPoint() { return face != null && !face.isDead(); }

    private Location mp(String bone, double[] px) {
        Location l = BossVisual.modelPoint(a.boss(), bone, px[0], px[1], px[2]);
        return l == null ? bossLoc() : l;
    }

    /** 低頭時的冷氣與發亮的眼睛：讓玩家注意到臉。 */
    private void breath(int k) {
        Location m = mp("jaw", MOUTH);
        m.getWorld().spawnParticle(Particle.SNOWFLAKE, m, 8, 0.8, 0.4, 0.8, 0.04);
        if (k % 2 == 0) m.getWorld().spawnParticle(Particle.CLOUD, m, 3, 0.6, 0.3, 0.6, 0.01);
        for (double[] e : new double[][]{EYE_L, EYE_R}) {
            Location l = mp("head", e);
            l.getWorld().spawnParticle(Particle.DUST, l, 2, 0.1, 0.1, 0.1, 0, new Particle.DustOptions(Color.fromRGB(150, 235, 255), 1.6f));
            if (k % 4 == 0) l.getWorld().spawnParticle(Particle.END_ROD, l, 1, 0.05, 0.05, 0.05, 0.005);
        }
    }

    // ───────── 裂顎咬、冰原撲擊 ─────────

    /** 裂顎咬：轉向目標、把頭壓到玩家的高度停住（預警），然後一口咬下嘴前的圓。 */
    private void bite(Player t, long now) {
        nBite = now + (phase == 2 ? 7000 : 9500);
        int low = 10, hold = warn(), total = low + hold + 12;
        cast(total + 4);
        Location o = bossLoc();
        a.face(t.getLocation());
        Vector f = dirTo(o, t.getLocation());
        Location spot = ground(o.clone().add(f.clone().multiply(BITE_REACH)));
        BossVisual.act(a.boss(), "bite", total);
        sound(o, Sound.ENTITY_WOLF_GROWL, 3f, 0.45f);
        later(low - 2, () -> disc(spot, BITE_R, hold + 2));
        loop(low, 1, hold, this::breath);
        later(low + hold + 2, () -> {
            sound(spot, Sound.ENTITY_EVOKER_FANGS_ATTACK, 3f, 0.5f);
            sound(spot, Sound.BLOCK_GLASS_BREAK, 2f, 0.6f);
            spot.getWorld().spawnParticle(Particle.SNOWFLAKE, spot.clone().add(0, 1, 0), 60, 2.5, 1, 2.5, 0.08);
            spot.getWorld().spawnParticle(Particle.CRIT, spot.clone().add(0, 1.5, 0), 30, 2, 1, 2, 0.3);
            for (Player p : a.near(spot, BITE_R)) {
                hit(p, 4.0, "裂顎咬");
                if (frost.add(p)) freeze(p, 30, "寒霜疊滿，全身結冰");
                else slow(p, 40, 1);
            }
        });
    }

    /** 冰原撲擊：伏低盯住一名玩家（落點出現紅圈），然後高高躍起砸在那裡。 */
    private void pounce(Player t, long now) {
        nPounce = now + (phase == 2 ? 12000 : 16000);
        int low = 10, hold = warn() + 6, air = 14, total = low + hold + 24;
        Location o = bossLoc();
        Location to = clampLanding(o, ground(t.getLocation()));
        if (to == null) { nPounce = now + 3000; return; }
        cast(total + 4);
        a.hold(true);
        a.face(to);
        BossVisual.act(a.boss(), "pounce", total);
        sound(o, Sound.ENTITY_WOLF_GROWL, 3f, 0.35f);
        say("芬里爾伏低了身子，盯住了 " + t.getName() + "。");
        double r = 7 + a.bodyRadius() * 0.3;
        later(low - 2, () -> disc(to, r, hold + air));
        loop(low, 1, hold, this::breath);
        final Location from = o.clone();
        final double peak = 7 + Math.min(6, dxz(from, to) * 0.12);
        later(low + hold, () -> {
            sound(from, Sound.ENTITY_RAVAGER_ROAR, 3f, 0.5f);
            from.getWorld().spawnParticle(Particle.SNOWFLAKE, from.clone().add(0, 1, 0), 80, 4, 0.5, 4, 0.1);
            loop(0, 1, air, k -> {
                double u = (k + 1) / (double) air;
                Location l = from.clone().add(to.clone().subtract(from).toVector().multiply(u));
                l.setY(from.getY() + (to.getY() - from.getY()) * u + Math.sin(Math.PI * u) * peak);
                l.setYaw(yawOf(dirTo(from, to)));
                a.place(l);
                if (k == air - 1) land(to, r);
            });
        });
        later(total, () -> a.hold(false));
    }

    private void land(Location to, double r) {
        Location g = to.clone();
        g.setYaw(a.boss().getLocation().getYaw());
        a.place(g);
        sound(g, Sound.ENTITY_GENERIC_EXPLODE, 2.5f, 0.5f);
        sound(g, Sound.BLOCK_GLASS_BREAK, 3f, 0.4f);
        g.getWorld().spawnParticle(Particle.EXPLOSION, g, 6, 3, 0.4, 3, 0);
        g.getWorld().spawnParticle(Particle.SNOWFLAKE, g.clone().add(0, 1, 0), 140, r * 0.6, 1, r * 0.6, 0.08);
        for (Player p : a.near(g, r)) {
            hit(p, 5.0, "冰原撲擊");
            a.knock(p, g, 1.5);
            if (frost.add(p)) freeze(p, 30, "寒霜疊滿，全身結冰");
        }
    }

    /** 撲擊的落點：不超出鎖鏈長度、離牆夠遠（身體很長，頭不能插進牆裡）、不落在巨岩上。 */
    private Location clampLanding(Location from, Location to) {
        if (to == null) return null;
        Location c = a.center();
        double x = to.getX(), z = to.getZ();
        double lim = a.half() - 16;
        x = Math.max(c.getX() - lim, Math.min(c.getX() + lim, x));
        z = Math.max(c.getZ() - lim, Math.min(c.getZ() + lim, z));
        double ox = x - c.getX(), oz = z - c.getZ(), od = Math.hypot(ox, oz);
        double minR = ROCK + a.bodyRadius() + 1;
        if (leashR() > 0 && od > leashR()) { x = c.getX() + ox / od * leashR(); z = c.getZ() + oz / od * leashR(); od = leashR(); }
        if (od < minR) {
            if (od < 0.5) return null;
            x = c.getX() + ox / od * minR; z = c.getZ() + oz / od * minR;
        }
        Location g = a.groundNear(new Location(c.getWorld(), x, from.getY() + 2, z), 0, 0.1);
        return g == null ? null : g;
    }

    /** 日月追獵：金色的斯庫爾與銀色的哈提沿場邊反向奔跑 10 秒，各橫越戰場一次（打不到牠們）。 */
    private void hunt(long now) {
        nHunt = now + 30000;
        cast(16);
        sound(bossLoc(), Sound.ENTITY_WOLF_GROWL, 3f, 1.2f);
        say("天空中的狼影落了下來：斯庫爾追著太陽，哈提追著月亮。");
        Location c = a.center();
        double R = a.half() - 6;
        for (int s = 0; s < 2; s++) {
            final int dir = s == 0 ? 1 : -1;
            final Color col = s == 0 ? GOLD : Color.fromRGB(200, 210, 230);
            final double[] ang = {rnd.nextDouble() * Math.PI * 2};
            final int crossAt = 40 + rnd.nextInt(100);
            final boolean[] crossing = {false};
            final Location[] pos = {c.clone().add(Math.cos(ang[0]) * R, 0, Math.sin(ang[0]) * R)};
            final Vector[] cd = {null};
            final int w = warn();
            Set<UUID> hitSet = new HashSet<>();
            loop(0, 1, 200, k -> {
                if (!crossing[0]) {
                    ang[0] += dir * 0.025;
                    pos[0] = c.clone().add(Math.cos(ang[0]) * R, 0, Math.sin(ang[0]) * R);
                    if (k == crossAt) {
                        crossing[0] = true;
                        Location start = pos[0].clone();
                        Vector toward = dirTo(start, c);
                        cd[0] = toward;
                        line(start, toward, 2 * R, 3, w);
                        sound(start, Sound.ENTITY_WOLF_GROWL, 2f, dir > 0 ? 0.7f : 1.1f);
                    }
                } else if (k > crossAt + w) {
                    Location np = pos[0].clone().add(cd[0].clone().multiply(1.1));
                    if (dxz(np, c) > R + 0.5 && k > crossAt + w + 5) {
                        crossing[0] = false;
                        ang[0] = Math.atan2(np.getZ() - c.getZ(), np.getX() - c.getX());
                    } else {
                        pos[0] = np;
                        for (Player p : a.near(ground(np), 1.8)) {
                            if (hitSet.add(p.getUniqueId())) { hit(p, 4.0, "日月追獵"); a.knock(p, np, 1.4); }
                        }
                    }
                }
                Location l = pos[0].clone().add(0, 1, 0);
                l.getWorld().spawnParticle(Particle.DUST, l, 14, 0.7, 0.5, 0.7, 0, new Particle.DustOptions(col, 2.0f));
                l.getWorld().spawnParticle(Particle.END_ROD, l, 1, 0.4, 0.3, 0.4, 0.01);
            });
        }
    }

    @Override public void stop() {
        a.leash(0);
        if (face != null && !face.isDead()) face.remove();
        face = null;
    }

    @Override public void onDeath(List<Player> in) {
        if (face != null && !face.isDead()) face.remove();
        face = null;
    }
}
