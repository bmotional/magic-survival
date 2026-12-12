package com.magicsurvival.core.boss;

import com.magicsurvival.core.Status;
import com.magicsurvival.data.PlayerData;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 阿瑞斯（火，金階）：長矛橫掃、萬人戰吼（沉默）、盾牌推進、燃矛火環、嗜血。
 * 100–60%：橫掃／戰吼／燃矛；60%：兩面戰旗燃起（可打破）＋盾牌推進；30%：嗜血解鎖、所有冷卻 −25%。
 */
final class AresKit extends BossKit {
    private static final int[][] POLES = {{-26, -18}, {26, -18}, {-26, 18}, {26, 18}, {-37, 0}, {37, 0}, {0, -34}, {0, 34}};
    private long nMelee, nCry, nSpear, nShield, nBlood;
    private int phase = 0;
    private boolean shielding;
    private Vector shieldDir;
    private Player crowned;
    private long crownUntil;
    private final List<Zombie> banners = new ArrayList<>();
    private final List<ItemDisplay> flags = new ArrayList<>();
    private final List<int[]> bannerAt = new ArrayList<>();
    private boolean reraised;
    private long rerise = 0, nPulse;

    AresKit(BossArena a) { super(a); }

    private double cdm() { return phase >= 2 ? 0.75 : 1.0; }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nCry = now + 9000; nSpear = now + 5000; nShield = now; nBlood = now;
    }

    @Override public boolean owns(Entity e) { return e instanceof Zombie z && banners.contains(z); }

    @Override public double takenMult(Player src) {
        double m = 1.0;
        if (shielding && src != null && shieldDir != null && inCone(bossLoc(), shieldDir, src.getLocation(), 60, 70)) m *= 0.2;
        if (crowned != null && System.currentTimeMillis() < crownUntil && src != null && src != crowned) m *= 1.2;
        return m;
    }

    @Override public void field(List<Player> in, long now) {
        double hp = a.hpFrac();
        if (phase == 0 && hp <= 0.6) {
            phase = 1;
            say("營地兩側的戰旗燃起，恐懼與驚惶加入了戰場。");
            sound(bossLoc(), Sound.EVENT_RAID_HORN, 3f, 0.8f);
            raiseBanners();
            nPulse = now + 3000;
        }
        if (phase == 1 && hp <= 0.3) {
            phase = 2;
            say("戰神第一次見了血，發出上萬人齊吼。");
            sound(bossLoc(), Sound.ENTITY_RAVAGER_ROAR, 3f, 0.4f);
        }
        // 戰旗：每 6 秒脈衝一次，8 格內緩速
        banners.removeIf(z -> {
            if (z.isValid() && !z.isDead()) return false;
            Location l = z.getLocation();
            sound(l, Sound.BLOCK_WOOD_BREAK, 2f, 0.6f);
            l.getWorld().spawnParticle(Particle.FLAME, l.clone().add(0, 2, 0), 40, 0.5, 1.5, 0.5, 0.05);
            for (int i = 0; i < flags.size(); i++) {
                ItemDisplay f = flags.get(i);
                if (f.isValid() && dxz(f.getLocation(), l) < 1.5) f.remove();
            }
            say("一面戰旗倒下了。");
            return true;
        });
        if (phase >= 1 && banners.isEmpty() && hard() && !reraised) {
            if (rerise == 0) rerise = now + 20000;
            else if (now >= rerise) { reraised = true; say("倒下的戰旗又被看不見的手扶了起來。"); raiseBanners(); }
        }
        if (!banners.isEmpty() && now >= nPulse) {
            nPulse = now + 6000;
            for (Zombie z : banners) {
                Location c = ground(z.getLocation());
                ring(c, 8, FIRE, 1.6f);
                ring(c, 4, FIRE, 1.2f);
                sound(c, Sound.ENTITY_BLAZE_AMBIENT, 1.5f, 0.6f);
                for (Player p : a.near(c, 8)) { slow(p, 60, 1); p.sendActionBar(net.kyori.adventure.text.Component.text("戰旗的威壓讓你的腳步變得沉重", net.kyori.adventure.text.format.NamedTextColor.RED)); }
            }
        }
        if (crowned != null && now >= crownUntil) { crowned = null; a.chaseTarget(null); a.chaseSpeed(1.0); }
    }

    private void raiseBanners() {
        List<int[]> pool = new ArrayList<>(List.of(POLES));
        java.util.Collections.shuffle(pool);
        Location c = a.center();
        int n = a.inside().size();
        double hp = 120 * (1 + 0.5 * (Math.max(1, n) - 1)) * new double[]{1, 1.3, 1.7, 2.2}[diff()];
        for (int i = 0; i < 2; i++) {
            int[] q = pool.get(i);
            Location at = a.groundNear(c.clone().add(q[0] + 0.5, 0, q[1] + 2.5), 0, 0.1);
            if (at == null) at = ground(c.clone().add(q[0] + 0.5, 0, q[1] + 2.5));
            Zombie z = summon(Zombie.class, at, hp, 1.0, "戰旗");
            z.setInvisible(true);
            banners.add(z);
            flags.add(prop(at.clone().add(0, 2.2, 0), Material.RED_BANNER, 2.4, 0, 0));
            at.getWorld().spawnParticle(Particle.FLAME, at.clone().add(0, 2, 0), 40, 0.4, 1.5, 0.4, 0.05);
        }
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (phase >= 2 && now >= nBlood) { bloodlust(in, now); return; }
        if (phase >= 1 && now >= nShield && dist < 14) { shield(near, now); return; }
        if (now >= nCry && dist < 16) { warCry(now); return; }
        if (now >= nSpear) { spear(near, now); return; }
        if (now >= nMelee && dist < 6 + a.bodyRadius() * 0.5) {
            nMelee = now + (long) (2400 * cdm());
            cast(18);
            act("melee");
            Location o = bossLoc();
            Vector f = dirTo(o, near.getLocation());
            a.face(o.clone().add(f));
            double r = 6 + a.bodyRadius() * 0.5;
            cone(o, f, r, 75, 12);
            later(12, () -> {
                sound(bossLoc(), Sound.ENTITY_PLAYER_ATTACK_SWEEP, 2f, 0.5f);
                for (Player p : inCone(a.inside(), bossLoc(), f, r, 75)) { hit(p, 3.0, "長矛橫掃"); burn(p, 2); a.knock(p, bossLoc(), 0.9); }
            });
        }
    }

    private void warCry(long now) {
        nCry = now + (long) (16000 * cdm());
        int w = 24;
        cast(w + 8);
        act("slam");
        Location c = ground(bossLoc());
        disc(c, 16, w);
        sound(c, Sound.EVENT_RAID_HORN, 2f, 1.2f);
        later(w, () -> {
            sound(c, Sound.ENTITY_RAVAGER_ROAR, 3f, 0.5f);
            for (double r = 4; r <= 16; r += 4) ring(c, r, org.bukkit.Color.RED, 2f);
            for (Player p : a.near(c, 16)) { silence(p, 50); hitFx(p.getLocation()); }
        });
    }

    private void spear(Player t, long now) {
        nSpear = now + (long) (10000 * cdm());
        cast(14);
        act("rock");
        sound(bossLoc(), Sound.ITEM_TRIDENT_THROW, 2f, 0.5f);
        Location s1 = ground(t.getLocation());
        fireRing(s1);
        if (nightmare()) {
            Vector back = dirTo(bossLoc(), s1);
            Location s2 = ground(s1.clone().add(back.multiply(7)));
            fireRing(s2);
        }
    }

    /** 燃矛：落點 3 格爆炸，之後一道 1 格高的火環由 3 格擴散到 12 格（跳過去就沒事）。 */
    private void fireRing(Location s) {
        int w = warn();
        disc(s, 3, w);
        ItemDisplay sp = prop(s.clone().add(0, 8, 0), Material.TRIDENT, 3.0, 0, 180);
        loop(0, 1, w, k -> { if (sp.isValid()) sp.teleport(s.clone().add(0, 8 - 7.0 * k / w, 0)); });
        later(w, () -> {
            sound(s, Sound.ENTITY_GENERIC_EXPLODE, 1.6f, 0.7f);
            s.getWorld().spawnParticle(Particle.FLAME, s.clone().add(0, 0.5, 0), 60, 1.5, 0.3, 1.5, 0.05);
            for (Player p : a.near(s, 3)) { hit(p, 3.5, "燃矛"); burn(p, 3); }
            Set<UUID> burned = new HashSet<>();
            loop(0, 1, 60, k -> {
                double r = 3 + 9.0 * k / 59;
                int n = (int) (r * 6);
                for (int i = 0; i < n; i += 2) {
                    double ang = 2 * Math.PI * i / n + k * 0.05;
                    s.getWorld().spawnParticle(Particle.FLAME, s.getX() + Math.cos(ang) * r, s.getY() + 0.3, s.getZ() + Math.sin(ang) * r, 1, 0, 0.15, 0, 0);
                }
                for (Player p : a.inside()) {
                    double d = dxz(p.getLocation(), s);
                    if (Math.abs(d - r) < 0.7 && p.getLocation().getY() - a.center().getY() < 0.9 && burned.add(p.getUniqueId())) {
                        hit(p, 2.5, "燃矛火環");
                        burn(p, 3);
                    }
                }
            });
            later(60, sp::remove);
        });
    }

    private void shield(Player t, long now) {
        nShield = now + (long) (14000 * cdm());
        int w = warn(), dur = 80;
        cast(w + dur + 6);
        act("charge");
        Location o = bossLoc().clone();
        Vector d = dirTo(o, t.getLocation());
        shieldDir = d;
        a.face(o.clone().add(d));
        line(o, d, Math.min(20, clearDist(o, d, 20)), 7, w);
        sound(o, Sound.ITEM_SHIELD_BLOCK, 2f, 0.5f);
        say("阿瑞斯舉起盾牌，一步步碾了過來。");
        Set<UUID> walled = new HashSet<>();
        later(w, () -> {
            shielding = true;
            loop(0, 1, dur, k -> {
                a.groundStep(d.clone().multiply(0.28));
                Location b = bossLoc();
                if (k % 6 == 0) sound(b, Sound.ENTITY_IRON_GOLEM_STEP, 1.6f, 0.6f);
                Location front = b.clone().add(d.clone().multiply(a.bodyRadius() + 1));
                b.getWorld().spawnParticle(Particle.CRIT, front.clone().add(0, 1, 0), 6, 1.5, 0.8, 1.5, 0);
                for (Player p : a.inside()) {
                    Vector rel = p.getLocation().toVector().subtract(b.toVector()).setY(0);
                    double along = rel.dot(d), side = Math.abs(rel.getX() * d.getZ() - rel.getZ() * d.getX());
                    if (along > 0 && along < a.bodyRadius() + 2.5 && side < 3.5) {
                        p.setVelocity(d.clone().multiply(0.9).setY(0.15));
                        if (k % 10 == 0) hit(p, 1.0, "盾牌推進");
                        if (!walled.contains(p.getUniqueId())) Status.watchWall(plugin, p, d, 6, () -> {
                            if (walled.add(p.getUniqueId())) { hit(p, 3.0, "盾牌推進（撞牆）"); stun(p, 40, "被盾牌壓在牆上"); }
                        });
                    }
                }
                if (k == dur - 1) shielding = false;
            });
        });
    }

    private void bloodlust(List<Player> in, long now) {
        nBlood = now + (long) (20000 * cdm());
        Player low = null;
        double lf = 2;
        for (Player p : in) {
            PlayerData d = plugin.data().get(p);
            if (d == null) continue;
            double f = d.hp / d.maxHp();
            if (f < lf) { lf = f; low = p; }
        }
        if (low == null) return;
        crowned = low;
        crownUntil = now + 6000;
        cast(10);
        sound(bossLoc(), Sound.ENTITY_WITHER_SPAWN, 1f, 1.6f);
        say("阿瑞斯嗅到了血味，目光死死盯住 " + low.getName() + "。");
        halo(low, 120, org.bukkit.Color.RED);
        a.chaseTarget(low);
        a.chaseSpeed(1.3);
        for (Player p : in) if (p != low) p.sendActionBar(net.kyori.adventure.text.Component.text("趁牠追人時猛攻：你對阿瑞斯的傷害 +20%", net.kyori.adventure.text.format.NamedTextColor.GOLD));
    }

    @Override public void stop() { a.chaseTarget(null); }
}
