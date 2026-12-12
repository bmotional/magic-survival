package com.magicsurvival.core.boss;

import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Zombie;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 尼德霍格（毒，金階）：咬擊、啃根（把一條巨根咬斷，倒下時沿線命中並留下腐地；根不會長回來）、腐蝕吐息、
 * 屍翼掠空（60% 起；飛一圈投下亡者）、蛀空（30% 起；鑽進地底，腐地從外圈往內蔓延，隆起後鑽出，之後有 4 秒破綻）。
 * 腐蝕：每層受到治療 −10%、最大生命 −2%，最多 5 層（夢魘 7 層）；6 秒沒再疊就每 2 秒退一層。
 */
final class NidhoggKit extends BossKit {
    private static final Color ROT = Color.fromRGB(90, 70, 40);
    private long nMelee, nRoot, nBreath, nFly, nBurrow;
    private int phase = 0;
    private final boolean[] rootDown = new boolean[Layouts.NIDHOGG_ROOTS.length];
    private boolean under;
    private double rotR = 999;

    private final Map<UUID, int[]> rot = new HashMap<>();
    private final Map<UUID, long[]> rotTime = new HashMap<>();      // {最後一次疊層, 最後一次退層}
    private final Map<Zombie, int[]> dead = new HashMap<>();
    private final Map<Zombie, Long> deadSwing = new HashMap<>();

    NidhoggKit(BossArena a) { super(a); }

    private int rotMax() { return nightmare() ? 7 : 5; }

    @Override public void start() {
        long now = System.currentTimeMillis();
        nMelee = now + 2500; nBreath = now + 7000; nRoot = now + 12000; nFly = Long.MAX_VALUE; nBurrow = Long.MAX_VALUE;
    }

    @Override public double takenMult(Player src) { return under ? 0 : 1.0; }

    @Override public boolean owns(Entity e) { return e instanceof Zombie z && dead.containsKey(z); }

    @Override public void onPlayerHit(Player src, LivingEntity target, double amount, String element) {
        if (!(target instanceof Zombie z)) return;
        int[] h = dead.get(z);
        if (h == null) return;
        z.setHealth(z.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue());
        if (++h[0] >= 3) {
            dead.remove(z); deadSwing.remove(z);
            z.getWorld().spawnParticle(Particle.SOUL, z.getLocation().add(0, 1, 0), 12, 0.3, 0.5, 0.3, 0.02);
            z.remove();
        }
    }

    // ───────── 腐蝕 ─────────
    private void addRot(Player p, int n) {
        int[] c = rot.computeIfAbsent(p.getUniqueId(), k -> new int[1]);
        c[0] = Math.min(rotMax(), c[0] + n);
        long now = System.currentTimeMillis();
        rotTime.put(p.getUniqueId(), new long[]{now, now});
        applyRot(p, c[0]);
        p.sendActionBar(Component.text("腐蝕 " + c[0] + "／" + rotMax() + "（治療 −" + c[0] * 10 + "%，最大生命 −" + c[0] * 2 + "%）", NamedTextColor.GOLD));
    }

    private void applyRot(Player p, int n) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        d.bossHealMult = Math.max(0, 1.0 - 0.10 * n);
        d.bossHpCut = 0.02 * n;
        if (d.hp > d.maxHp()) d.hp = d.maxHp();
        plugin.stats().sync(p, d);
    }

    @Override public void field(List<Player> in, long now) {
        double hp = a.hpFrac();
        if (phase == 0 && hp <= 0.6) { phase = 1; say("黑龍從根下飛起。"); nFly = now + 2000; }
        if (phase == 1 && hp <= 0.3) { phase = 2; say("世界樹的根被蛀空了。"); nBurrow = now + 2000; }
        // 腐蝕退層
        for (var e : new ArrayList<>(rot.entrySet())) {
            long[] t = rotTime.get(e.getKey());
            if (t == null || e.getValue()[0] <= 0) continue;
            if (now - t[0] > 6000 && now - t[1] >= 2000) {
                t[1] = now;
                e.getValue()[0]--;
                Player p = Bukkit.getPlayer(e.getKey());
                if (p != null) applyRot(p, e.getValue()[0]);
            }
        }
        // 蛀空：外圈腐地
        if (rotR < a.half()) {
            Location c = a.center();
            World w = c.getWorld();
            for (int i = 0; i < 40; i++) {
                double ang = rnd.nextDouble() * Math.PI * 2, d = rotR + rnd.nextDouble() * (a.half() - rotR);
                w.spawnParticle(Particle.DUST, c.getX() + Math.cos(ang) * d, c.getY() + 0.15, c.getZ() + Math.sin(ang) * d, 1, 0, 0, 0, 0, new Particle.DustOptions(ROT, 1.6f));
            }
            if (now % 1000 < 200) for (Player p : in) if (dxz(p.getLocation(), c) > rotR) { fieldHit(p, 1.2, "腐地"); if (now % 2000 < 200) addRot(p, 1); }
        }
        // 亡者
        for (Zombie z : new ArrayList<>(dead.keySet())) {
            if (z.isDead() || !z.isValid()) { dead.remove(z); deadSwing.remove(z); continue; }
            Player t = nearestTo(z.getLocation(), 40);
            if (t == null) continue;
            if (dxz(z.getLocation(), t.getLocation()) > 1.6) stepToward(z, t.getLocation(), 0.55);
            else if (now - deadSwing.getOrDefault(z, 0L) > 1200) {
                deadSwing.put(z, now);
                z.swingMainHand();
                hit(t, 1.5, "亡者");
            }
        }
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (phase >= 2 && now >= nBurrow) { burrow(in, now); return; }
        if (phase >= 1 && now >= nFly) { fly(now); return; }
        if (now >= nRoot && rootLeft() > 0) { gnaw(now); return; }
        if (now >= nBreath && dist < 14 + a.bodyRadius()) { breath(near, now); return; }
        if (now >= nMelee && dist < 7 + a.bodyRadius() + 0.5) {
            nMelee = now + 2200;
            meleeCone("咬擊", 3.2, 7, 60, 0.8, 12, p -> addRot(p, 1));
        }
    }

    // ───────── 啃根 ─────────
    private int rootLeft() { int n = 0; for (boolean b : rootDown) if (!b) n++; return n; }

    private void gnaw(long now) {
        nRoot = now + 20000;
        int bites = hard() ? Math.min(2, rootLeft()) : 1;
        int w = Math.max(warn(), 40);
        cast(bites * (w + 10) + 10);
        a.hold(true);
        for (int i = 0; i < bites; i++) {
            later(1 + i * (w + 10), () -> {
                List<Integer> up = new ArrayList<>();
                for (int k = 0; k < rootDown.length; k++) if (!rootDown[k]) up.add(k);
                if (up.isEmpty()) return;
                int r = up.get(rnd.nextInt(up.size()));
                rootDown[r] = true;
                biteRoot(r, w);
            });
        }
        later(bites * (w + 10), () -> a.hold(false));
    }

    private void biteRoot(int idx, int w) {
        int[] r = Layouts.NIDHOGG_ROOTS[idx];
        Location c = a.center();
        World wd = c.getWorld();
        Location from = new Location(wd, c.getBlockX() + r[0] + 0.5, c.getY(), c.getBlockZ() + r[1] + 0.5);
        Location to = new Location(wd, c.getBlockX() + r[2] + 0.5, c.getY(), c.getBlockZ() + r[3] + 0.5);
        Vector dir = to.toVector().subtract(from.toVector()).setY(0);
        double len = dir.length();
        dir.normalize();
        Location mid = from.clone().add(dir.clone().multiply(len / 2));
        Vector side = new Vector(-dir.getZ(), 0, dir.getX());
        Location bite = a.groundNear(mid.clone().add(side.clone().multiply(a.bodyRadius() + 3)), 0, 2);
        if (bite != null) a.place(bite);
        a.face(mid);
        act("melee");
        say("尼德霍格咬住了一條世界樹的巨根……根要倒了，離開它！");
        line(from, dir, len, 7, w);
        loop(0, 5, w / 5, k -> { sound(mid, Sound.BLOCK_WOOD_BREAK, 2f, 0.5f); wd.spawnParticle(Particle.BLOCK, mid.clone().add(0, 1, 0), 15, 1, 0.5, 1, 0, Material.MANGROVE_LOG.createBlockData()); });
        later(w, () -> {
            for (int[] cell : Layouts.rootCells(r)) {
                Block b = wd.getBlockAt(c.getBlockX() + cell[0], c.getBlockY() + cell[1], c.getBlockZ() + cell[2]);
                if (b.getType() != Material.AIR && b.getType() != Material.BARRIER) b.setType(Material.AIR, false);
            }
            sound(mid, Sound.ENTITY_GENERIC_EXPLODE, 3f, 0.6f);
            for (double d = 0; d <= len; d += 2) wd.spawnParticle(Particle.BLOCK, from.clone().add(dir.clone().multiply(d)).add(0, 1, 0), 10, 1.5, 0.6, 1.5, 0, Material.MANGROVE_LOG.createBlockData());
            for (Player p : a.inside()) if (onLine(from, dir, len, 3.5, p.getLocation())) { hit(p, 4.0, "倒下的巨根"); addRot(p, 1); }
            loop(0, 10, 12, k -> {                  // 6 秒腐地
                for (double d = 0; d <= len; d += 1.5) {
                    Location l = from.clone().add(dir.clone().multiply(d));
                    wd.spawnParticle(Particle.DUST, l.getX(), c.getY() + 0.15, l.getZ(), 2, 1.5, 0, 1.5, 0, new Particle.DustOptions(ROT, 1.5f));
                }
                if (k % 2 == 0) for (Player p : a.inside()) if (onLine(from, dir, len, 3.5, p.getLocation())) { fieldHit(p, 1.0, "腐地"); addRot(p, 1); }
            });
        });
    }

    // ───────── 腐蝕吐息 ─────────
    private void breath(Player near, long now) {
        nBreath = now + 10000;
        int w = Math.max(warn(), 30);
        Location o = bossLoc().clone();
        Vector f = dirTo(o, near.getLocation());
        a.face(o.clone().add(f));
        cast(w + 8);
        act("cast");
        cone(o, f, 14 + a.bodyRadius(), 30, w);
        later(w, () -> {
            sound(o, Sound.ENTITY_ENDER_DRAGON_GROWL, 2f, 0.7f);
            for (double d = 2; d <= 14 + a.bodyRadius(); d += 1) for (int s = -2; s <= 2; s++) {
                Location l = bossLoc().add(rotate(f, s * 12).multiply(d)).add(0, 1, 0);
                l.getWorld().spawnParticle(Particle.DUST, l, 1, 0.3, 0.3, 0.3, 0, new Particle.DustOptions(ROT, 1.6f));
            }
            for (Player p : inCone(a.inside(), bossLoc(), f, 14 + a.bodyRadius(), 30)) { hit(p, 3.0, "腐蝕吐息"); addRot(p, nightmare() ? 2 : 1); }
        });
    }

    // ───────── 屍翼掠空 ─────────
    private void fly(long now) {
        nFly = now + 26000;
        int dur = 80;
        cast(dur + 20);
        a.hold(true);
        under = true;                              // 飛在空中打不到
        say("尼德霍格振翅升空，繞著洞窟飛了一圈，屍體從牠爪下掉落！");
        sound(bossLoc(), Sound.ENTITY_ENDER_DRAGON_FLAP, 3f, 0.6f);
        Location c = a.center();
        double R = Math.min(30, a.half() - 10), a0 = rnd.nextDouble() * Math.PI * 2;
        int w = Math.max(warn(), 30);
        loop(0, 1, dur, k -> {
            double ang = a0 + 2 * Math.PI * k / dur;
            Location l = new Location(c.getWorld(), c.getX() + Math.cos(ang) * R, c.getY() + 9, c.getZ() + Math.sin(ang) * R);
            l.setYaw((float) Math.toDegrees(ang) + 180);
            a.place(l);
            if (k % 16 == 0) {
                Location drop = randomSpot(6);
                Player t = random(a.inside());
                if (t != null && rnd.nextBoolean()) drop = ground(t.getLocation());
                Location dp = drop;
                shrink(dp, 2.5, w, DEATH);
                later(w, () -> {
                    sound(dp, Sound.ENTITY_ZOMBIE_BREAK_WOODEN_DOOR, 2f, 0.5f);
                    for (Player p : a.near(dp, 2.5)) { fieldHit(p, 3.0, "屍翼掠空"); addRot(p, 1); }
                    for (int i = 0; i < 2; i++) {
                        Location sl = a.groundNear(dp, 0.5, 1.8);
                        Zombie z = summon(Zombie.class, sl != null ? sl : dp, 1000, 1.0, "亡者（3 下）");
                        dead.put(z, new int[1]);
                    }
                });
            }
            if (k == dur - 1) {
                Player t = a.nearest();
                Location land = a.groundNear(t != null ? t.getLocation() : c, 8, 12);
                a.place(land != null ? land : c.clone());
                under = false;
                sound(bossLoc(), Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.7f);
                later(20, () -> a.hold(false));
            }
        });
    }

    // ───────── 蛀空 ─────────
    private void burrow(List<Player> in, long now) {
        nBurrow = now + 40000;
        int spread = 160, bulge = 30, window = 80;
        boolean fake = nightmare();
        cast(spread + bulge * (fake ? 2 : 1) + window + 10);
        a.hold(true);
        under = true;
        a.boss().setInvulnerable(true);
        Location c = a.center();
        say("尼德霍格鑽進了地底……腐爛從洞窟外圈往內蔓延！往中間靠！");
        sound(bossLoc(), Sound.BLOCK_ROOTED_DIRT_BREAK, 3f, 0.5f);
        Location down = bossLoc().clone(); down.setY(c.getY() - 30);
        a.place(down);
        double from = a.half(), to = 12;
        loop(0, 4, spread / 4, k -> rotR = from - (from - to) * (k + 1) / (spread / 4.0));
        later(spread, () -> {
            if (fake) {
                Player t = random(a.inside());
                Location f = t == null ? randomSpot(6) : ground(t.getLocation());
                disc(f, 4, bulge);
                bulgeFx(f, bulge);
                later(bulge, () -> say("地面只是鼓了一下——牠不在那裡！"));
            }
            later(fake ? bulge : 1, () -> {
                Player t = random(a.inside());
                Location spot = t == null ? randomSpot(6) : ground(t.getLocation());
                disc(spot, 4, bulge);
                bulgeFx(spot, bulge);
                later(bulge, () -> {
                    under = false;
                    a.boss().setInvulnerable(false);
                    Location g = a.groundNear(spot, 0, 0.1);
                    a.place(g != null ? g : spot);
                    rotR = 999;
                    sound(spot, Sound.ENTITY_RAVAGER_ROAR, 3f, 0.5f);
                    spot.getWorld().spawnParticle(Particle.BLOCK, spot.clone().add(0, 1, 0), 80, 2.5, 1, 2.5, 0, Material.ROOTED_DIRT.createBlockData());
                    for (Player p : a.near(spot, 4 + a.bodyRadius())) { hit(p, 4.0, "蛀空"); launch(p, 1.0); addRot(p, 1); }
                    say("牠鑽出來了，正喘著氣——現在打！");
                    later(window, () -> a.hold(false));
                });
            });
        });
    }

    private void bulgeFx(Location l, int ticks) {
        loop(0, 3, ticks / 3, k -> {
            l.getWorld().spawnParticle(Particle.BLOCK, l.clone().add(0, 0.3, 0), 10, 1.5, 0.1, 1.5, 0, Material.ROOTED_DIRT.createBlockData());
            if (k % 3 == 0) sound(l, Sound.BLOCK_ROOTED_DIRT_BREAK, 2f, 0.6f);
        });
    }

    @Override public void stop() {
        if (a.boss() != null) a.boss().setInvulnerable(false);
        for (UUID id : rot.keySet()) {
            Player p = Bukkit.getPlayer(id);
            PlayerData d = p == null ? null : plugin.data().get(p);
            if (d == null) continue;
            d.bossHealMult = 1.0;
            d.bossHpCut = 0;
            plugin.stats().sync(p, d);
        }
        rot.clear();
        for (Zombie z : dead.keySet()) z.remove();
        dead.clear();
    }
}
