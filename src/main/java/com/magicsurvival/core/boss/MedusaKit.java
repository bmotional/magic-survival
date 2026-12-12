package com.magicsurvival.core.boss;

import com.magicsurvival.core.Status;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** 美杜莎（地面，紅階）：彎刀蛇髮、石化凝視（背對或躲柱後）、蛇髮毒箭、盤身絞纏；半血石像崩塌。 */
final class MedusaKit extends BossKit {
    private long nMelee, nGaze, nVenom, nCoil;
    private boolean cracked;
    private final Stacks stone = new Stacks("石化", 3, 15000);

    MedusaKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nGaze = now + 9000; nVenom = now + 5000; nCoil = now + 12000;
    }

    private long gazeCd() { return cracked ? 10000 : 14000; }

    @Override public void field(List<Player> in, long now) {
        if (!cracked && a.hpFrac() <= 0.5) {
            cracked = true;
            crackStatues();
        }
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (now >= nGaze) {
            nGaze = now + gazeCd();
            gaze();
            if (hard()) later(warn() + 16, () -> { if (alive()) venom(a.inside()); });
            if (nightmare() && rnd.nextDouble() < 0.4) later(60, this::gaze);
            return;
        }
        if (now >= nCoil && dist > 4 && dist < 9) { coil(near, now); return; }
        if (now >= nVenom && dist > 3) { nVenom = now + 9000; venom(in); return; }
        if (now >= nMelee && dist < 4 + a.bodyRadius() + 0.4) {
            nMelee = now + 2200;
            meleeCone("彎刀蛇髮", 3.0, 4.0, 60, 0.8, 10);
        }
    }

    private void gaze() {
        int w = warn();
        a.casting(true);
        a.unlock(w + 12);
        act("slam");
        say("她緩緩抬起了頭……");
        Location eye0 = bossLoc().add(0, a.boss().getHeight() * 0.9, 0);
        sound(eye0, Sound.ENTITY_CAT_HISS, 2f, 0.5f);
        sound(eye0, Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.8f, 1.4f);
        loop(0, 2, w / 2, k -> {
            Location e = bossLoc().add(0, a.boss().getHeight() * 0.9, 0);
            e.getWorld().spawnParticle(Particle.DUST, e, 8, 0.3, 0.1, 0.3, 0, new Particle.DustOptions(POISON, 1.8f));
            e.getWorld().spawnParticle(Particle.END_ROD, e, 2, 0.2, 0.1, 0.2, 0.01);
        });
        later(w, () -> {
            Location eye = bossLoc().add(0, a.boss().getHeight() * 0.9, 0);
            eye.getWorld().spawnParticle(Particle.END_ROD, eye, 30, 0.2, 0.2, 0.2, 0.25);
            sound(eye, Sound.BLOCK_STONE_PLACE, 2f, 0.5f);
            for (Player p : a.inside()) {
                Location pe = p.getEyeLocation();
                Vector to = eye.toVector().subtract(pe.toVector());
                double len = to.length();
                if (len < 0.5) continue;
                Vector dir = to.clone().multiply(1 / len);
                var ray = pe.getWorld().rayTraceBlocks(pe, dir, len - 0.8, FluidCollisionMode.NEVER, true);
                if (ray != null && ray.getHitBlock() != null) continue;           // 躲在掩體後
                boolean looking = pe.getDirection().dot(dir) > 0.5;
                if (looking) {
                    petrify(p, 40, "直視了她的眼睛");
                } else if (stone.add(p)) {
                    petrify(p, 40, "石化一層層爬滿了全身");
                } else {
                    slow(p, 40, 1);
                    p.getWorld().spawnParticle(Particle.BLOCK, p.getLocation().add(0, 0.5, 0), 12, 0.3, 0.3, 0.3, 0, Material.STONE.createBlockData());
                }
            }
        });
    }

    private void petrify(Player p, int ticks, String why) {
        hitFx(p.getLocation());
        if (Status.hold(plugin, p, ticks, "§7§l石化！", why))
            p.getWorld().spawnParticle(Particle.BLOCK, p.getLocation().add(0, 1, 0), 40, 0.4, 0.8, 0.4, 0, Material.STONE.createBlockData());
    }

    private void venom(List<Player> in) {
        if (in.isEmpty()) return;
        int w = warn();
        a.casting(true);
        a.unlock(w + 8);
        act("volley");
        sound(bossLoc(), Sound.ENTITY_LLAMA_SPIT, 2f, 0.6f);
        Location o = bossLoc().clone();
        List<Player> targets = new ArrayList<>(in);
        Collections.shuffle(targets);
        if (targets.size() > 3) targets = targets.subList(0, 3);
        double len = 14;
        List<Vector> lanes = new ArrayList<>();
        for (Player t : targets) {
            Vector f = dirTo(o, t.getLocation());
            for (int i = -2; i <= 2; i++) {
                Vector d = rotate(f, i * 12);
                lanes.add(d);
                line(o, d, len, 1.0, w);
            }
        }
        later(w, () -> {
            for (Vector d : lanes) {
                for (double s = 1; s < len; s += 0.9)
                    o.getWorld().spawnParticle(Particle.DUST, o.clone().add(d.clone().multiply(s)).add(0, 1.1, 0), 1, 0, 0, 0, 0, new Particle.DustOptions(POISON, 1.2f));
                Location end = ground(o.clone().add(d.clone().multiply(len - 1)));
                loop(0, 10, 6, k -> {         // 小毒池 3 秒（場地）
                    end.getWorld().spawnParticle(Particle.DUST, end.clone().add(0, 0.2, 0), 6, 0.7, 0.05, 0.7, 0, new Particle.DustOptions(POISON, 1.4f));
                    for (Player p : a.near(end, 1.5)) poison(p, 3);
                });
            }
            java.util.Set<java.util.UUID> once = new java.util.HashSet<>();
            for (Player p : a.inside())
                for (Vector d : lanes)
                    if (onLine(o, d, len, 0.6, p.getLocation()) && once.add(p.getUniqueId())) { hit(p, 2.0, "蛇髮毒箭"); poison(p, 4); }
        });
    }

    private void coil(Player t, long now) {
        nCoil = now + 11000;
        cast(20 + 22);
        act("charge");
        Location o = bossLoc().clone();
        Vector d = dirTo(o, t.getLocation());
        a.face(o.clone().add(d));
        double len = 9;
        line(o, d, len, 2.2, 20);
        sound(o, Sound.ENTITY_CAT_HISS, 1.8f, 0.7f);
        later(20, () -> {
            for (double s = 1; s < len; s += 0.6)
                o.getWorld().spawnParticle(Particle.DUST, o.clone().add(d.clone().multiply(s)).add(0, 0.6, 0), 2, 0.2, 0.2, 0.2, 0, new Particle.DustOptions(org.bukkit.Color.fromRGB(60, 120, 50), 1.6f));
            List<Player> caught = new ArrayList<>();
            for (Player p : a.inside()) if (onLine(o, d, len, 1.1, p.getLocation())) caught.add(p);
            for (Player p : caught) {
                hit(p, 1.5, "盤身絞纏");
                pull(p, bossLoc(), 1.4);
                slow(p, 50, 2);
            }
            if (!caught.isEmpty()) later(10, () -> {
                act("melee");
                for (Player p : a.near(ground(bossLoc()), 3.5 + a.bodyRadius())) hit(p, 3.0, "絞纏追擊");
            });
        });
    }

    /** 半血：一半的石像龜裂，5 秒後崩成碎石（場地變得更空曠，凝視更難躲）。 */
    private void crackStatues() {
        say("神殿裡的石像開始龜裂……");
        Location c = a.center();
        World w = c.getWorld();
        int cx = c.getBlockX(), cy = c.getBlockY(), cz = c.getBlockZ(), h = a.half();
        List<int[]> statues = new ArrayList<>();
        for (int x = -h; x <= h; x++) for (int z = -h; z <= h; z++) {
            if (w.getBlockAt(cx + x, cy + 5, cz + z).getType() == Material.CHISELED_STONE_BRICKS
                    && w.getBlockAt(cx + x, cy + 4, cz + z).getType() == Material.STONE) statues.add(new int[]{x, z});
        }
        Collections.shuffle(statues);
        List<int[]> pick = statues.subList(0, (statues.size() + 1) / 2);
        for (int[] s : pick) {
            Location l = new Location(w, cx + s[0] + 0.5, cy + 2.5, cz + s[1] + 0.5);
            loop(0, 10, 10, k -> {
                w.spawnParticle(Particle.BLOCK, l, 8, 0.4, 1.2, 0.4, 0, Material.STONE.createBlockData());
                if (k % 3 == 0) sound(l, Sound.BLOCK_STONE_HIT, 1f, 0.6f);
            });
            later(100, () -> {
                for (int y = 1; y <= 5; y++) for (int dx = -1; dx <= 2; dx++) {
                    var b = w.getBlockAt(cx + s[0] + dx, cy + y, cz + s[1]);
                    Material m = b.getType();
                    if (m == Material.STONE || m == Material.CHISELED_STONE_BRICKS || m == Material.IRON_BARS) b.setType(Material.AIR, false);
                }
                w.getBlockAt(cx + s[0], cy + 1, cz + s[1]).setType(Material.COBBLESTONE_SLAB, false);
                w.spawnParticle(Particle.EXPLOSION, l, 1);
                w.spawnParticle(Particle.BLOCK, l, 60, 0.8, 1.5, 0.8, 0, Material.STONE.createBlockData());
                sound(l, Sound.BLOCK_STONE_BREAK, 2f, 0.5f);
            });
        }
    }
}
