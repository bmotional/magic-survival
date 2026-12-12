package com.magicsurvival.core.boss;

import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.List;

/** 半人馬（火，藍階）：火矢（普攻）、火箭雨、繞場馳射（柵欄與草捆擋箭）、火燒草捆。 */
final class CentaurKit extends BossKit {
    private long nShot, nRain, nGallop, nHay;
    private final List<int[]> bales = new ArrayList<>();

    CentaurKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nShot = now + 2500; nRain = now + 6000; nGallop = now + 14000; nHay = now + 10000;
        for (int[] b : new int[][]{{-12, -8}, {11, -8}, {-12, 8}, {11, 8}, {-4, -13}, {3, -13}, {-4, 13}, {3, 13}}) bales.add(b);
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nGallop) { gallop(now); return; }
        if (now >= nRain) { rain(in, now); return; }
        if (now >= nHay && hayNear(in) != null) { hay(in, now); return; }
        if (now >= nShot && dist < 18) {
            nShot = now + 2000;
            arrow(near, 2.5, "火矢", true);
        }
    }

    /** 視線是否被方塊（柵欄、草捆、木樁）擋住。 */
    private boolean blocked(Location from, Location to) {
        Vector d = to.toVector().subtract(from.toVector()).setY(0);
        double len = d.length();
        if (len < 0.5) return false;
        d.multiply(1 / len);
        World w = from.getWorld();
        double y = a.center().getY() + 1.2;
        for (double s = 1.2; s < len - 0.6; s += 0.4) {
            if (w.getBlockAt((int) Math.floor(from.getX() + d.getX() * s), (int) Math.floor(y), (int) Math.floor(from.getZ() + d.getZ() * s)).getType().isSolid()) return true;
        }
        return false;
    }

    private void trail(Location from, Location to) {
        Vector d = to.toVector().subtract(from.toVector());
        double len = d.length();
        if (len < 0.1) return;
        d.multiply(1 / len);
        for (double s = 0; s < len; s += 0.6)
            from.getWorld().spawnParticle(Particle.FLAME, from.getX() + d.getX() * s, from.getY() + 1.4 + d.getY() * s, from.getZ() + d.getZ() * s, 1, 0, 0, 0, 0);
    }

    /** 射一支火矢：splash＝落點 1.5 格濺射。被掩體擋住就沒事。 */
    private void arrow(Player t, double base, String move, boolean splash) {
        cast(14);
        act("rock");
        Location from = bossLoc().clone();
        a.face(t.getLocation());
        sound(from, Sound.ENTITY_SKELETON_SHOOT, 1.6f, 0.7f);
        Location spot = ground(t.getLocation());
        if (splash) disc(spot, 1.5, 10);
        later(10, () -> {
            Location to = splash ? spot : ground(t.getLocation());
            if (blocked(from, to)) {
                trail(from, to.clone().add(dirTo(to, from).multiply(Math.max(0, dxz(from, to) - 2))));
                sound(to, Sound.BLOCK_WOOD_HIT, 1.2f, 0.8f);
                return;
            }
            trail(from, to);
            to.getWorld().spawnParticle(Particle.LAVA, to, 4, 0.4, 0.1, 0.4, 0);
            sound(to, Sound.ENTITY_ARROW_HIT, 1.2f, 0.8f);
            List<Player> hits = splash ? a.near(to, 1.5) : (dxz(t.getLocation(), to) < 1.2 ? List.of(t) : List.of());
            for (Player p : hits) { hit(p, base, move); burn(p, 3); }
        });
    }

    private void rain(List<Player> in, long now) {
        nRain = now + 9000;
        int w = warn();
        cast(w + 10);
        act("volley");
        sound(bossLoc(), Sound.ENTITY_ARROW_SHOOT, 2f, 0.5f);
        int n = hard() ? 4 : 3;
        List<Location> spots = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            Player p = in.get(i % in.size());
            Location base = ground(p.getLocation());
            Location s = i < in.size() ? base : a.groundNear(base, 3, 7);
            spots.add(s == null ? base : ground(s));
        }
        for (Location s : spots) {
            disc(s, 4, w);
            loop(w - 10, 2, 5, k -> s.getWorld().spawnParticle(Particle.FLAME, s.clone().add(0, 6 - k, 0), 12, 2, 0.3, 2, 0.02));
            later(w, () -> {
                sound(s, Sound.ENTITY_ARROW_HIT, 1.5f, 0.6f);
                s.getWorld().spawnParticle(Particle.FLAME, s.clone().add(0, 0.3, 0), 50, 2, 0.2, 2, 0.03);
                for (Player p : a.near(s, 4)) { hit(p, 3, "火箭雨"); burn(p, 3); }
            });
        }
    }

    /** 繞場馳射：沿著競技場外圈跑約 6 秒，每秒往內射一箭；之後喘 2 秒。 */
    private void gallop(long now) {
        nGallop = now + 22000;
        int run = 120;
        cast(run + 50);
        Location c = a.center();
        double R = a.half() - 5;
        Location b = bossLoc();
        final double[] ang = {Math.atan2(b.getZ() - c.getZ(), b.getX() - c.getX())};
        final int[] dir = {rnd.nextBoolean() ? 1 : -1};
        say("半人馬揚起前蹄，沿著柵欄狂奔起來！");
        sound(b, Sound.ENTITY_HORSE_GALLOP, 2f, 0.7f);
        // 先跑到外圈起點
        Location st = new Location(c.getWorld(), c.getX() + Math.cos(ang[0]) * R, c.getY(), c.getZ() + Math.sin(ang[0]) * R);
        loop(0, 1, 10, k -> a.place(lerp(bossLoc(), st, 0.25)));
        double speed = Math.toRadians(360.0 / 140);      // 約 7 秒一圈
        loop(10, 1, run, k -> {
            if (nightmare() && k == run / 2) { dir[0] = -dir[0]; sound(bossLoc(), Sound.ENTITY_HORSE_ANGRY, 2f, 0.8f); }
            ang[0] += speed * dir[0];
            Location to = new Location(c.getWorld(), c.getX() + Math.cos(ang[0]) * R, c.getY(), c.getZ() + Math.sin(ang[0]) * R);
            to.setYaw(yawOf(new Vector(-Math.sin(ang[0]) * dir[0], 0, Math.cos(ang[0]) * dir[0])));
            a.place(to);
            if (k % 4 == 0) to.getWorld().spawnParticle(Particle.BLOCK, to, 6, 0.6, 0.1, 0.6, 0, Material.DIRT.createBlockData());
            if (k % 8 == 0) sound(to, Sound.ENTITY_HORSE_GALLOP, 1.2f, 0.8f);
            if (k % 20 == 10) {
                Player t = random(a.inside());
                if (t != null) shotFromRun(t);
            }
        });
        later(10 + run, () -> say("牠停下來喘著粗氣，鬃毛上冒著熱氣。"));
    }

    private Location lerp(Location from, Location to, double f) {
        Location l = from.clone().add(to.clone().subtract(from).multiply(f));
        l.setY(a.center().getY());
        return l;
    }

    private void shotFromRun(Player t) {
        Location from = bossLoc().clone();
        Location to = ground(t.getLocation());
        line(from, dirTo(from, to), dxz(from, to) + 1, 1.0, 8);
        sound(from, Sound.ENTITY_SKELETON_SHOOT, 1.4f, 0.8f);
        later(8, () -> {
            if (blocked(from, to)) { trail(from, from.clone().add(dirTo(from, to).multiply(Math.max(1, dxz(from, to) - 1)))); sound(to, Sound.BLOCK_WOOD_HIT, 1f, 0.8f); return; }
            trail(from, to);
            for (Player p : a.inside()) {
                if (onLine(from, dirTo(from, to), dxz(from, to) + 1, 0.8, p.getLocation())) { hit(p, 2.5, "繞場馳射"); burn(p, 2); }
            }
        });
    }

    private int[] hayNear(List<Player> in) {
        int[] best = null;
        double bd = 1e9;
        Location c = a.center();
        for (int[] b : bales) {
            Location l = c.clone().add(b[0] + 1, 0, b[1] + 1);
            if (l.getWorld().getBlockAt(l.getBlockX() - 1, (int) c.getY(), l.getBlockZ() - 1).getType() != Material.HAY_BLOCK) continue;
            for (Player p : in) {
                double d = dxz(l, p.getLocation());
                if (d < bd && d < 7) { bd = d; best = b; }
            }
        }
        return best;
    }

    private void hay(List<Player> in, long now) {
        int[] b = hayNear(in);
        if (b == null) return;
        bales.remove(b);
        nHay = now + 14000;
        cast(14);
        act("rock");
        Location c = a.center();
        Location bl = c.clone().add(b[0] + 1, 0, b[1] + 1);
        a.face(bl);
        trail(bossLoc(), bl);
        sound(bl, Sound.ITEM_FIRECHARGE_USE, 1.5f, 0.8f);
        say("一支火矢釘進草捆，乾草冒出了白煙……");
        shrink(bl, 3, 40, FIRE);
        loop(0, 4, 10, k -> bl.getWorld().spawnParticle(Particle.FLAME, bl.clone().add(0, 1, 0), 10, 0.7, 0.6, 0.7, 0.02));
        later(40, () -> {
            World w = bl.getWorld();
            for (int dx = 0; dx < 2; dx++) for (int dz = 0; dz < 2; dz++) for (int y = 0; y <= 1; y++) {
                var blk = w.getBlockAt((int) c.getX() + b[0] + dx, (int) c.getY() + y, (int) c.getZ() + b[1] + dz);
                if (blk.getType() == Material.HAY_BLOCK) blk.setType(Material.AIR, false);
            }
            sound(bl, Sound.ENTITY_BLAZE_SHOOT, 2f, 0.5f);
            loop(0, 10, 12, k -> {          // 6 秒火海（場地）
                w.spawnParticle(Particle.FLAME, bl.clone().add(0, 0.3, 0), 30, 1.8, 0.3, 1.8, 0.02);
                w.spawnParticle(Particle.LARGE_SMOKE, bl.clone().add(0, 1, 0), 3, 1, 0.5, 1, 0.01);
                if (k % 2 == 0) for (Player p : a.near(bl, 3)) { fieldHit(p, 1.2, "草捆火海（場地）"); burn(p, 2); }
            });
        });
    }
}
