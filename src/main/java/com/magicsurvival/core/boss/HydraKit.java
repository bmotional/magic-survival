package com.magicsurvival.core.boss;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Spider;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;

import java.util.List;

/**
 * 九頭蛇的補充規則（本體招式仍由 DungeonService 原有的九頭蛇程式負責）：
 * 火燒斷頸、赫拉的巨蟹（困難以上）、不死之首壓巨石（純演出）。
 */
final class HydraKit extends BossKit {
    private static final double[] TOP = {1.0, 0.75, 0.5, 0.25};
    private static final double REGEN_PER_SEC = 0.004;   // 【草稿】每秒回最大血量的 0.4%
    private int maxTier = 0;
    private long lastFire = 0, lastRegen = 0;
    private boolean regenOn = false, crabDone = false;
    private Spider crab;
    private long crabHit = 0;

    HydraKit(BossArena a) { super(a); }

    @Override public boolean chases() { return true; }
    @Override public boolean owns(Entity e) { return crab != null && crab.equals(e); }

    @Override public void start() { long now = System.currentTimeMillis(); lastFire = now; lastRegen = now; }

    private int tierNow() { double f = a.hpFrac(); return f > 0.75 ? 0 : f > 0.5 ? 1 : f > 0.25 ? 2 : 3; }

    @Override public void decide(List<Player> in, Player near, double dist, long now) { /* 本體招式由原九頭蛇程式處理 */ }

    @Override public void field(List<Player> in, long now) {
        int t = tierNow();
        if (t > maxTier) { maxTier = t; lastFire = Math.max(lastFire, now - 5000); }
        // ── 火燒斷頸 ──
        if (maxTier >= 1) {
            boolean should = now - lastFire >= 10000;
            if (should && !regenOn) {
                regenOn = true;
                say("斷頸處冒出新的肉芽。");
                Location l = bossLoc();
                if (l != null) sound(l, Sound.ENTITY_SLIME_SQUISH, 1.5f, 0.6f);
            }
            if (regenOn) {
                double secs = (now - lastRegen) / 1000.0;
                if (secs > 0) healBoss(REGEN_PER_SEC * secs, TOP[maxTier] - 0.001);
                Location l = bossLoc();
                if (l != null && rnd.nextInt(4) == 0)
                    l.getWorld().spawnParticle(Particle.HAPPY_VILLAGER, l.clone().add(0, 3, 0), 6, 1.5, 1, 1.5, 0);
            }
        }
        lastRegen = now;
        // ── 赫拉的巨蟹 ──
        if (hard() && !crabDone && a.hpFrac() <= 0.5) { crabDone = true; spawnCrab(); }
        if (crab != null) {
            if (!crab.isValid() || crab.isDead()) crab = null;
            else {
                Player p = nearestTo(crab.getLocation(), 40);
                if (p != null) {
                    double d = dxz(crab.getLocation(), p.getLocation());
                    if (d > 1.5) stepToward(crab, p.getLocation(), 0.45);
                    else if (now >= crabHit) {
                        crabHit = now + 1600;
                        crab.swingMainHand();
                        sound(crab.getLocation(), Sound.ENTITY_SPIDER_HURT, 1f, 0.6f);
                        hit(p, 0.8, "巨蟹夾腳");
                        slow(p, 40, 1);
                    }
                }
            }
        }
    }

    private void spawnCrab() {
        Location at = randomSpot(5);
        var b = a.boss();
        double hp = b == null ? 200 : b.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue() * 0.08;
        at.getWorld().spawnParticle(Particle.SPLASH, at.clone().add(0, 0.5, 0), 80, 1.2, 0.3, 1.2, 0.1);
        sound(at, Sound.ENTITY_SLIME_SQUISH, 1.8f, 0.4f);
        crab = summon(Spider.class, at, hp, 0.8, "赫拉的巨蟹");
        say("一隻巨蟹從淺水裡爬了出來，鉗子喀喀作響。");
    }

    @Override public void onPlayerHit(Player src, LivingEntity target, double amount, String element) {
        if (target != a.boss() || !"fire".equals(element)) return;
        lastFire = System.currentTimeMillis();
        if (regenOn) {
            regenOn = false;
            say("傷口焦黑，不再蠕動。");
            Location l = bossLoc();
            if (l != null) l.getWorld().spawnParticle(Particle.LARGE_SMOKE, l.clone().add(0, 3, 0), 30, 1.5, 1, 1.5, 0.02);
        }
    }

    @Override public void onDeath(List<Player> in) {
        Location c = bossLoc();
        if (c == null) c = a.center();
        final Location at = ground(c);
        say("赫拉克勒斯把不死之首埋進巨石之下。");
        // 不死之首嘶叫一下，然後巨石落下（在清場之後才生成，所以用伺服器排程，不交給首領的特效清單）
        at.getWorld().spawnParticle(Particle.DUST, at.clone().add(0, 1.2, 0), 40, 0.4, 0.4, 0.4, 0,
                new Particle.DustOptions(GOLD, 2f));
        sound(at, Sound.ENTITY_CAT_HISS, 2f, 0.5f);
        var plugin = a.plugin();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            ItemDisplay rock = at.getWorld().spawn(at.clone().add(0, 9, 0), ItemDisplay.class, d -> {
                d.setItemStack(new org.bukkit.inventory.ItemStack(Material.STONE));
                d.setPersistent(false);
                d.setTransformation(new Transformation(new Vector3f(), new AxisAngle4f(), new Vector3f(4f, 4f, 4f), new AxisAngle4f()));
            });
            final int[] k = {0};
            Bukkit.getScheduler().runTaskTimer(plugin, task -> {
                k[0]++;
                if (!rock.isValid()) { task.cancel(); return; }
                if (k[0] <= 10) {
                    rock.teleport(at.clone().add(0, 9 - 0.8 * k[0] + 0.0, 0));
                    if (k[0] == 10) {
                        at.getWorld().playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 2f, 0.5f);
                        at.getWorld().playSound(at, Sound.BLOCK_STONE_BREAK, 2f, 0.5f);
                        at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0, 0.5, 0), 120, 2, 0.5, 2, 0.1, Material.STONE.createBlockData());
                    }
                }
                if (k[0] >= 170) { rock.remove(); task.cancel(); }
            }, 1L, 1L);
        }, 20L);
    }

    @Override public void stop() { if (crab != null && crab.isValid()) crab.remove(); crab = null; }
}
