package com.magicsurvival.core.boss;

import com.magicsurvival.core.Status;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 堤豐（大地，金階）：巨拳（有機率暈眩）、擲山（落下的巨石留在場上當掩體，最多 4 顆）、大地翻騰（放射狀地裂依序噴發）、
 * 颶風之息（60% 起；把人往後吹 3 秒，撞到矮牆會暈）、埃特納之怒（30% 起；10 秒熔岩彈雨，之後每 40 秒一次）。
 */
final class TyphonKit extends BossKit {
    private long nMelee, nThrow, nQuake, nBreath, nEtna;
    private int phase = 0;
    private final List<List<Block>> boulders = new ArrayList<>();

    TyphonKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 3000; nThrow = now + 7000; nQuake = now + 13000; nBreath = now + 18000; nEtna = Long.MAX_VALUE;
        a.leash(Layouts.TYPHON_WALL - 3);
        Location st = a.groundNear(a.center().clone().add(0, 0, -28), 0, 0.1);     // 出生點在岩漿溝上，移進火山口
        if (st != null) a.place(st);                 // 不走出環形矮牆（牆外是岩漿溝）
    }

    @Override public void field(List<Player> in, long now) {
        double hp = a.hpFrac();
        if (phase == 0 && hp <= 0.6) { phase = 1; say("火山口開始冒煙。"); nBreath = now + 3000; }
        if (phase == 1 && hp <= 0.3) {
            phase = 2;
            say("宙斯的雷落在山頂，大地在他腳下崩裂。");
            a.center().getWorld().strikeLightningEffect(bossLoc());
            nEtna = now + 2000;
        }
        if (phase >= 1 && now % 1000 < 200) {
            Location b = bossLoc().add(0, a.boss().getHeight(), 0);
            b.getWorld().spawnParticle(Particle.LARGE_SMOKE, b, 6, 0.8, 0.4, 0.8, 0.02);
        }
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (phase >= 2 && now >= nEtna) { etna(now); return; }
        if (phase >= 1 && now >= nBreath && dist < 22) { breath(near, now); return; }
        if (now >= nQuake) { quake(now); return; }
        if (now >= nThrow && dist > 8) { throwRock(in, now); return; }
        if (now >= nMelee && dist < 8 + a.bodyRadius() + 0.5) {
            nMelee = now + 2600;
            meleeCone("巨拳", 4.0, 8, 75, 1.0, 14, p -> { if (rnd.nextInt(100) < 20) stun(p, 20, "被巨拳砸暈"); });
            return;
        }
        if (now >= nThrow) throwRock(in, now);
    }

    // ───────── 擲山 ─────────
    private void throwRock(List<Player> in, long now) {
        nThrow = now + 11000;
        int n = nightmare() ? 2 : 1;
        int w = Math.max(warn(), 36);
        cast(20);
        act("slam");
        say("堤豐從地上掰下一座小山，扔了過來！");
        for (int i = 0; i < n; i++) {
            Player t = random(in);
            Location spot = t == null ? randomSpot(10) : ground(t.getLocation());
            shrink(spot, 7, w, FIRE);
            loop(0, 3, w / 3, k -> spot.getWorld().spawnParticle(Particle.FALLING_DUST, spot.clone().add(0, 12, 0), 6, 2, 0.2, 2, 0,
                    Material.TUFF.createBlockData()));
            later(w, () -> {
                sound(spot, Sound.ENTITY_GENERIC_EXPLODE, 3f, 0.5f);
                spot.getWorld().spawnParticle(Particle.EXPLOSION, spot.clone().add(0, 1, 0), 6, 2, 1, 2, 0);
                for (Player p : a.near(spot, 7)) { hit(p, 4.5, "擲山"); a.knock(p, spot, 1.2); }
                boulder(spot);
            });
        }
    }

    private void boulder(Location at) {
        while (boulders.size() >= 4) {
            for (Block b : boulders.remove(0)) if (b.getType() == Material.TUFF || b.getType() == Material.COBBLED_DEEPSLATE) b.setType(Material.AIR, false);
        }
        World w = at.getWorld();
        int cx = at.getBlockX(), cy = a.center().getBlockY(), cz = at.getBlockZ();
        List<Block> set = new ArrayList<>();
        for (int x = -3; x <= 3; x++) for (int z = -3; z <= 3; z++) for (int y = 0; y <= 4; y++) {
            double d = Math.sqrt(x * x + z * z + (y - 1) * (y - 1) * 1.4);
            if (d > 3.2) continue;
            Block b = w.getBlockAt(cx + x, cy + y, cz + z);
            if (b.getType() != Material.AIR) continue;
            b.setType((x + y + z) % 3 == 0 ? Material.COBBLED_DEEPSLATE : Material.TUFF, false);
            set.add(b);
        }
        // 壓在巨石裡的人推出來
        for (Player p : a.near(at, 4)) { Vector v = dirTo(at, p.getLocation()); p.teleport(p.getLocation().add(v.multiply(4.5 - dxz(p.getLocation(), at))).add(0, 0.5, 0)); }
        boulders.add(set);
    }

    // ───────── 大地翻騰 ─────────
    private void quake(long now) {
        nQuake = now + 14000;
        int n = hard() ? 8 : 6;
        int w = Math.max(warn(), 30);
        cast(w + n * 5 + 6);
        act("slam");
        say("堤豐一腳踏下，大地從他腳邊裂開！");
        Location o = bossLoc().clone();
        double a0 = rnd.nextDouble() * 360;
        sound(o, Sound.ENTITY_RAVAGER_ROAR, 3f, 0.5f);
        for (int i = 0; i < n; i++) {
            Vector d = rotate(new Vector(1, 0, 0), a0 + i * 360.0 / n);
            double len = Math.max(6, clearDist(o, d, 32));
            line(o, d, len, 3, w + i * 5);
            int at = w + i * 5;
            later(at, () -> {
                sound(o, Sound.BLOCK_BASALT_BREAK, 3f, 0.5f);
                for (double s = 2; s <= len; s += 1.5) {
                    Location l = o.clone().add(d.clone().multiply(s));
                    l.getWorld().spawnParticle(Particle.LAVA, l.getX(), a.center().getY() + 0.5, l.getZ(), 2, 0.6, 0.2, 0.6, 0);
                    l.getWorld().spawnParticle(Particle.BLOCK, l.getX(), a.center().getY() + 0.5, l.getZ(), 4, 0.6, 0.4, 0.6, 0, Material.BASALT.createBlockData());
                }
                for (Player p : a.inside()) if (onLine(o, d, len, 1.6, p.getLocation())) { hit(p, 3.5, "大地翻騰"); launch(p, 0.8); }
            });
        }
    }

    // ───────── 颶風之息 ─────────
    private void breath(Player near, long now) {
        nBreath = now + 16000;
        int w = Math.max(warn(), 30);
        Location o = bossLoc().clone();
        Vector f = dirTo(o, near.getLocation());
        a.face(o.clone().add(f));
        cast(w + 60);
        a.hold(true);
        act("cast");
        say("堤豐吸了一口氣——他要吹出颶風了！別被吹到牆上！");
        cone(o, f, 22, 45, w);
        later(w, () -> {
            Set<UUID> caught = new HashSet<>();
            sound(o, Sound.ITEM_ELYTRA_FLYING, 3f, 0.5f);
            loop(0, 2, 30, k -> {
                Location b = bossLoc();
                for (double d = 2; d <= 22; d += 2) for (int s = -2; s <= 2; s++) {
                    Location l = b.clone().add(rotate(f, s * 18).multiply(d)).add(0, 1.2, 0);
                    l.getWorld().spawnParticle(Particle.CLOUD, l, 1, 0.3, 0.3, 0.3, 0.05);
                }
                for (Player p : inCone(a.inside(), b, f, 22, 45)) {
                    p.setVelocity(f.clone().multiply(0.55).setY(Math.max(0.05, p.getVelocity().getY())));
                    if (caught.add(p.getUniqueId())) {
                        fieldHit(p, 1.5, "颶風之息");
                        Status.watchWall(plugin, p, f, 60, () -> {
                            stun(p, 30, "被颶風摔到牆上");
                            fieldHit(p, 3.0, "颶風之息");
                        });
                    }
                }
                if (k == 29) a.hold(false);
            });
        });
    }

    // ───────── 埃特納之怒 ─────────
    private void etna(long now) {
        nEtna = now + 40000;
        say("埃特納火山噴發了！熔岩彈從天而降！");
        sound(a.center(), Sound.ENTITY_GENERIC_EXPLODE, 4f, 0.4f);
        int w = Math.max(warn(), 30);
        loop(0, 10, 20, k -> {
            List<Location> spots = new ArrayList<>();
            Player t = random(a.inside());
            if (t != null && k % 2 == 0) spots.add(ground(t.getLocation()));
            while (spots.size() < 3) spots.add(randomSpot(4));
            for (Location s : spots) {
                shrink(s, 3, w, FIRE);
                later(w, () -> {
                    s.getWorld().spawnParticle(Particle.LAVA, s.clone().add(0, 0.5, 0), 20, 1.2, 0.3, 1.2, 0);
                    sound(s, Sound.ENTITY_BLAZE_SHOOT, 2f, 0.5f);
                    for (Player p : a.near(s, 3)) { fieldHit(p, 3.0, "埃特納之怒"); burn(p, 3); }
                });
            }
        });
    }

    @Override public void stop() {
        for (List<Block> bs : boulders) for (Block b : bs) if (b.getType() == Material.TUFF || b.getType() == Material.COBBLED_DEEPSLATE) b.setType(Material.AIR, false);
        boulders.clear();
        a.leash(0);
    }
}
