package com.magicsurvival.core.boss;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.List;

/** 斯芬克斯（地面，藍階）：獅爪、謎題（站對符號地磚）、流沙、沙暴振翅。 */
final class SphinxKit extends BossKit {
    private static final String[] SYM = {"太陽", "月亮", "星星"};
    private static final Material[] ICON = {Material.SUNFLOWER, Material.CLOCK, Material.NETHER_STAR};
    private static final Color SAND = Color.fromRGB(230, 200, 120);
    private long nMelee, nRiddle, nSand, nWing;

    SphinxKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nRiddle = now + 12000; nSand = now + 6000; nWing = now + 9000;
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nRiddle) { riddle(now); return; }
        if (now >= nWing && dist < 9) { wings(near, now); return; }
        if (now >= nSand) { quicksand(in, now); return; }
        if (now >= nMelee && dist < 2.5 + a.bodyRadius() + 0.6) {
            nMelee = now + 2000;
            meleeCone("獅爪", 3.0, 2.5, 55, 0.7, 10);
        }
    }

    private BlockDisplay tile(Location at, double size) {
        Location l = at.clone().add(-size / 2, 0.02, -size / 2);
        l.setYaw(0); l.setPitch(0);
        BlockDisplay d = l.getWorld().spawn(l, BlockDisplay.class, e -> {
            e.setBlock(Material.GOLD_BLOCK.createBlockData());
            e.setBrightness(new Display.Brightness(15, 15));
            e.setGlowing(true);
            e.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f((float) size, 0.06f, (float) size), new Quaternionf()));
            e.setPersistent(false);
        });
        return a.fx().track(d);
    }

    private ItemDisplay icon(Location at, Material m, double s) {
        ItemDisplay d = prop(at, m, s, 0, 0);
        d.setBillboard(Display.Billboard.VERTICAL);
        return d;
    }

    private void riddle(long now) {
        nRiddle = now + 24000;
        int judge = 80;      // 4 秒
        cast(judge + 20);
        a.hold(true);
        say("斯芬克斯低聲發問……");
        sound(bossLoc(), Sound.ENTITY_ELDER_GUARDIAN_AMBIENT, 1.5f, 0.6f);
        Location c = a.center();
        List<Location> spots = new ArrayList<>();
        double base = rnd.nextDouble() * Math.PI * 2;
        for (int i = 0; i < 3; i++) {
            double ang = base + i * Math.PI * 2 / 3;
            Location g = a.groundNear(c.clone().add(Math.cos(ang) * 9, 0, Math.sin(ang) * 9), 0, 0.1);
            spots.add(g == null ? ground(c.clone().add(Math.cos(ang) * 9, 0, Math.sin(ang) * 9)) : g);
        }
        List<Object> parts = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            parts.add(tile(spots.get(i), 3));
            parts.add(icon(spots.get(i).clone().add(0, 1.4, 0), ICON[i], 1.2));
        }
        final int[] ans = {rnd.nextInt(3)};
        final ItemDisplay[] head = {icon(bossLoc().add(0, a.boss().getHeight() + 1.2, 0), ICON[ans[0]], 1.6)};
        for (Player p : a.inside()) p.sendActionBar(Component.text("站到和斯芬克斯頭頂相同符號的金色地磚上！", NamedTextColor.GOLD));
        loop(0, 10, judge / 10, k -> {
            Location h = bossLoc().add(0, a.boss().getHeight() + 1.2, 0);
            if (head[0].isValid()) head[0].teleport(h);
            h.getWorld().spawnParticle(Particle.END_ROD, h, 3, 0.3, 0.3, 0.3, 0.01);
            if (k % 2 == 0) sound(h, Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 0.8f + k * 0.08f);
        });
        if (hard()) later(judge / 2, () -> {        // 困難：中途換一次符號
            int nx = (ans[0] + 1 + rnd.nextInt(2)) % 3;
            ans[0] = nx;
            head[0].remove();
            head[0] = icon(bossLoc().add(0, a.boss().getHeight() + 1.2, 0), ICON[nx], 1.6);
            sound(bossLoc(), Sound.ENTITY_ILLUSIONER_MIRROR_MOVE, 1.5f, 1f);
            for (Player p : a.inside()) p.sendActionBar(Component.text("符號變了！", NamedTextColor.GOLD));
        });
        later(judge, () -> {
            a.hold(false);
            head[0].remove();
            for (Object o : parts) ((org.bukkit.entity.Entity) o).remove();
            Location right = spots.get(ans[0]);
            for (Player p : a.inside()) {
                if (dxz(p.getLocation(), right) <= 2.0) {
                    p.sendActionBar(Component.text("答對了。", NamedTextColor.GREEN));
                    continue;
                }
                hit(p, 1.5, "謎題答錯");
                silence(p, 60);
            }
            say("「答不出的，就閉上嘴吧。」");
            if (nightmare()) for (int i = 0; i < 3; i++) if (i != ans[0]) vortex(spots.get(i), 3, 0);
        });
    }

    private void quicksand(List<Player> in, long now) {
        nSand = now + 11000;
        cast(14);
        act("slam");
        int n = in.size() > 1 || hard() ? 3 : 2;
        int w = Math.min(warn(), 24);
        for (int i = 0; i < n; i++) {
            Player p = in.get(i % in.size());
            Location s = i < in.size() ? ground(p.getLocation()) : a.groundNear(p.getLocation(), 4, 8);
            if (s == null) s = ground(p.getLocation());
            vortex(ground(s), 4, w);
        }
    }

    /** 流沙漩渦（場地）：預警收縮圈後持續 3 秒，緩速並把人往中心拖。 */
    private void vortex(Location s, double r, int w) {
        if (w > 0) shrink(s, r, w, SAND);
        later(Math.max(1, w), () -> {
            sound(s, Sound.BLOCK_SAND_BREAK, 1.6f, 0.5f);
            loop(0, 4, 15, k -> {
                for (int i = 0; i < 10; i++) {
                    double ang = 2 * Math.PI * i / 10 + k * 0.5;
                    double rr = r * (1 - (k % 5) / 5.0);
                    s.getWorld().spawnParticle(Particle.FALLING_DUST, s.getX() + Math.cos(ang) * rr, s.getY() + 0.2, s.getZ() + Math.sin(ang) * rr, 1, 0, 0, 0, 0,
                            Material.SAND.createBlockData());
                }
                for (Player p : a.near(s, r)) {
                    slow(p, 20, 2);
                    pull(p, s, 0.22);
                    if (k % 5 == 0) fieldHit(p, 0.6, "流沙（場地）");
                }
            });
        });
    }

    private void wings(Player t, long now) {
        nWing = now + 12000;
        int w = 24;
        cast(w + 10);
        act("gust");
        Location o = bossLoc().clone();
        Vector f = dirTo(o, t.getLocation());
        a.face(o.clone().add(f));
        sound(o, Sound.ENTITY_ENDER_DRAGON_FLAP, 2f, 0.6f);
        double r = 10 + a.bodyRadius();
        cone(o, f, r, 35, w);
        later(w, () -> {
            for (int i = 0; i < 40; i++) {
                Vector d = rotate(f, rnd.nextDouble() * 70 - 35).multiply(rnd.nextDouble() * r);
                o.getWorld().spawnParticle(Particle.FALLING_DUST, o.clone().add(d).add(0, 1, 0), 2, 0.2, 0.4, 0.2, 0, Material.SAND.createBlockData());
            }
            sound(o, Sound.ENTITY_ENDER_DRAGON_FLAP, 2.5f, 0.4f);
            for (Player p : inCone(a.inside(), bossLoc(), f, r, 35)) {
                hit(p, 2.0, "沙暴振翅");
                p.setVelocity(f.clone().multiply(1.6).setY(0.3));
                blur(p, 80);
            }
        });
    }
}
