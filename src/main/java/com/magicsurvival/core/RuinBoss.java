package com.magicsurvival.core;

import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * 一般副本的副本王（6 隻，依建築元素決定）。身體是野外魔物系統的怪，招式由這裡控制。
 * 每個招式都先有預警（地上光圈、標題、聲音）再生效。
 */
final class RuinBoss {
    private final RuinRun run;
    final String kind;
    private final Location center;
    private final double radius;
    /** 塔防裡沒有中央的土圈和樹：安泰俄斯改成站著不動時回血，拉冬的盤樹改成原地。 */
    private final boolean arena;
    private LivingEntity body;
    private BossBar bar;
    private final Set<UUID> viewers = new HashSet<>();
    private long nextSkill;
    private int skillN;
    private boolean busy;
    private long crackUntil;
    private int crackHits;
    private long lastHitMs;
    private boolean stopped;

    RuinBoss(RuinRun run, String kind, Location center, double radius) {
        this(run, kind, center, radius, true);
    }

    RuinBoss(RuinRun run, String kind, Location center, double radius, boolean arena) {
        this.run = run;
        this.kind = kind;
        this.center = center.clone();
        this.radius = radius;
        this.arena = arena;
    }

    static String kindFor(String element) {
        return switch (element == null ? "" : element) {
            case "fire" -> "talos";
            case "ice" -> "hraesvelgr";
            case "lightning" -> "aeolus";
            case "earth" -> "antaeus";
            case "poison" -> "ladon";
            default -> "argus";
        };
    }

    static String nameOf(String kind) {
        return switch (kind) {
            case "talos" -> "塔羅斯";
            case "hraesvelgr" -> "赫瑞斯維爾格";
            case "aeolus" -> "埃俄羅斯";
            case "antaeus" -> "安泰俄斯";
            case "ladon" -> "拉冬";
            default -> "百眼阿爾戈斯";
        };
    }

    private static String elementOf(String kind) {
        return switch (kind) {
            case "talos" -> "fire";
            case "hraesvelgr" -> "ice";
            case "aeolus" -> "lightning";
            case "antaeus" -> "earth";
            case "ladon" -> "poison";
            default -> "";
        };
    }

    private WildService.Def def() {
        String el = elementOf(kind);
        String id = "ruin_king_" + kind;
        return switch (kind) {
            case "talos" -> new WildService.Def(id, nameOf(kind), WildService.Tier.BLUE, el, EntityType.IRON_GOLEM, 1.5, 280, 6.0, "副本王");
            case "hraesvelgr" -> new WildService.Def(id, nameOf(kind), WildService.Tier.BLUE, el, EntityType.PHANTOM, 2.6, 240, 6.0, "副本王");
            case "aeolus" -> new WildService.Def(id, nameOf(kind), WildService.Tier.BLUE, el, EntityType.ZOMBIE, 1.7, 260, 5.5, "副本王");
            case "antaeus" -> new WildService.Def(id, nameOf(kind), WildService.Tier.BLUE, el, EntityType.VINDICATOR, 1.8, 260, 6.0, "副本王");
            case "ladon" -> new WildService.Def(id, nameOf(kind), WildService.Tier.BLUE, el, EntityType.RAVAGER, 1.2, 290, 6.0, "副本王");
            default -> new WildService.Def(id, nameOf(kind), WildService.Tier.BLUE, el, EntityType.ZOMBIE, 2.4, 300, 6.5, "副本王");
        };
    }

    LivingEntity spawn(Location at) {
        body = run.spawnMob(def(), at, 1.0, false);
        if (body == null) return null;
        body.customName(Component.text("【副本王】" + nameOf(kind), NamedTextColor.GOLD));
        body.setCustomNameVisible(true);
        body.setRemoveWhenFarAway(false);
        String el = elementOf(kind);
        bar = BossBar.bossBar(Component.text(nameOf(kind) + (el.isEmpty() ? "" : "（" + Elements.name(el) + "）"), el.isEmpty() ? NamedTextColor.WHITE : Elements.color(el)),
                1f, barColor(el), BossBar.Overlay.NOTCHED_10);
        nextSkill = System.currentTimeMillis() + 5000;
        run.w.playSound(at, Sound.ENTITY_WITHER_SPAWN, 0.8f, 1.2f);
        run.titleAll(nameOf(kind), intro(), NamedTextColor.GOLD);
        return body;
    }

    private static BossBar.Color barColor(String el) {
        return switch (el) {
            case "fire" -> BossBar.Color.RED;
            case "ice" -> BossBar.Color.BLUE;
            case "lightning" -> BossBar.Color.YELLOW;
            case "earth" -> BossBar.Color.GREEN;
            case "poison" -> BossBar.Color.PURPLE;
            default -> BossBar.Color.WHITE;
        };
    }

    private String intro() {
        return switch (kind) {
            case "talos" -> "火線別踩；裂口打開時集中打牠";
            case "hraesvelgr" -> "颶風會把人吹開；被抓走落地會受傷";
            case "aeolus" -> "強風輪流從四個方向吹；雷雲跟著誰，誰就快跑";
            case "antaeus" -> (arena ? "站在中央土圈會回血，把牠拉出去打" : "站著不動會回血，一直逼牠移動");
            case "ladon" -> "毒蘋果落地成毒灘；看到大圈就跑出去";
            default -> "眼睛睜開時繞到牠背後；地上光圈出現就跳開";
        };
    }

    boolean isBody(UUID u) { return body != null && body.getUniqueId().equals(u); }

    boolean dead() { return body == null || body.isDead() || !body.isValid(); }

    LivingEntity body() { return body; }

    double maxHp() {
        var a = body == null ? null : body.getAttribute(Attribute.MAX_HEALTH);
        return a == null ? 1 : a.getValue();
    }

    private double unit() { return 5.0 * run.dmgMult(); }

    /** 離開副本的人：收起血條（之後也不會再顯示給他）。 */
    void hide(Player p) {
        if (bar != null) p.hideBossBar(bar);
        viewers.remove(p.getUniqueId());
    }

    void stop() {
        stopped = true;
        if (bar != null) {
            for (UUID u : viewers) { Player p = Bukkit.getPlayer(u); if (p != null) p.hideBossBar(bar); }
        }
        viewers.clear();
    }

    double onHit(Player src, double amount, String el) {
        lastHitMs = System.currentTimeMillis();
        if (kind.equals("talos") && System.currentTimeMillis() < crackUntil) {
            amount *= 1.5;
            if (++crackHits >= 4 && body != null) {
                crackUntil = 0;
                body.setAI(false);
                run.w.spawnParticle(Particle.LAVA, body.getLocation().add(0, 2, 0), 20, 0.6, 0.6, 0.6, 0);
                run.titleAll("", "塔羅斯僵直了！", NamedTextColor.GOLD);
                Bukkit.getScheduler().runTaskLater(run.plugin, () -> { if (!dead()) body.setAI(true); }, 60L);
            }
        }
        return amount;
    }

    // ------------------------------------------------------------ 每 5 tick

    void tick(long now) {
        if (stopped || dead()) return;
        if (bar != null) {
            float f = (float) Math.max(0, Math.min(1, body.getHealth() / maxHp()));
            bar.progress(f);
            for (Player p : run.active()) if (viewers.add(p.getUniqueId())) p.showBossBar(bar);
        }
        passive(now);
        if (busy || now < nextSkill) return;
        skillN++;
        nextSkill = now + 8000 - run.diff * 700L;
        boolean first = skillN % 2 == 1;
        switch (kind) {
            case "talos" -> { if (first) blazeRun(); else crack(); }
            case "hraesvelgr" -> { if (first) gale(); else snatch(); }
            case "aeolus" -> { if (first) windBag(); else thunderCloud(); }
            case "antaeus" -> grapple();
            case "ladon" -> { if (first) poisonApples(); else coilSweep(); }
            default -> { if (first) gaze(); else clubSpin(); }
        }
    }

    private void passive(long now) {
        if (!kind.equals("antaeus")) return;
        if (now % 1000 >= 250) return;
        boolean grounded = body.isOnGround() && body.getVelocity().getY() <= 0.05;
        boolean heal;
        if (arena) heal = grounded && flat(body.getLocation(), center) < 3.6;
        else heal = grounded && now - lastHitMs > 2500;
        if (!heal) return;
        body.setHealth(Math.min(maxHp(), body.getHealth() + maxHp() * 0.015));
        run.w.spawnParticle(Particle.HAPPY_VILLAGER, body.getLocation().add(0, 1, 0), 6, 0.5, 0.8, 0.5, 0);
    }

    private static double flat(Location a, Location b) {
        double dx = a.getX() - b.getX(), dz = a.getZ() - b.getZ();
        return Math.sqrt(dx * dx + dz * dz);
    }

    private Player randomTarget() {
        List<Player> ps = run.active();
        if (ps.isEmpty()) return null;
        return ps.get(run.svc.rng.nextInt(ps.size()));
    }

    private void later(long ticks, Runnable r) {
        Bukkit.getScheduler().runTaskLater(run.plugin, () -> { if (!stopped && !dead() && !run.over) r.run(); }, ticks);
    }

    private ItemDisplay warnDisc(Location c, double diameter, long ticks) {
        Location l = c.clone();
        ItemDisplay d = Warn.disc(run.plugin, Warn.Kind.BOSS_DMG, l, diameter / 2, (int) ticks).edge;   // 敵方預警樣式（紅），不和玩家技能共用橘色
        Markers.removeLater(run.plugin, d, ticks);
        return d;
    }

    // ------------------------------------------------------------ 塔羅斯

    private void blazeRun() {
        busy = true;
        run.broadcast(Component.text("塔羅斯開始繞場奔跑，會留下火線！", NamedTextColor.RED));
        body.setAI(false);
        final List<Location> trail = new ArrayList<>();
        final double r = Math.max(4, radius - 2);
        final double start = Math.atan2(body.getLocation().getZ() - center.getZ(), body.getLocation().getX() - center.getX());
        new org.bukkit.scheduler.BukkitRunnable() {
            int i = 0;
            @Override public void run() {
                if (stopped || dead() || run.over) { cancel(); return; }
                if (i <= 40) {
                    double a = start + 2 * Math.PI * i / 40.0;
                    Location l = new Location(run.w, center.getX() + r * Math.cos(a), center.getY(), center.getZ() + r * Math.sin(a));
                    l.setYaw((float) Math.toDegrees(a) + 180);
                    body.teleport(l);
                    trail.add(l.clone());
                }
                for (int k = 0; k < trail.size(); k += 2) run.w.spawnParticle(Particle.FLAME, trail.get(k).clone().add(0, 0.2, 0), 1, 0.15, 0.05, 0.15, 0.005);
                if (i % 10 == 0) {
                    for (Player p : run.active()) {
                        for (Location l : trail) {
                            if (l.distanceSquared(p.getLocation()) < 1.5 * 1.5) { run.hurt(p, unit() * 0.5, "fire"); p.setFireTicks(30); break; }
                        }
                    }
                }
                if (i == 41) { body.setAI(true); busy = false; }
                if (++i > 40 + 100) cancel();
            }
        }.runTaskTimer(run.plugin, 20L, 1L);
    }

    private void crack() {
        crackUntil = System.currentTimeMillis() + 5000;
        crackHits = 0;
        run.broadcast(Component.text("塔羅斯身上的裂口打開了！趁現在集中打牠（受到傷害 +50%，打中 4 次會僵直）", NamedTextColor.GOLD));
        body.setGlowing(true);
        later(100, () -> body.setGlowing(false));
        for (Player p : run.active()) {
            Location c = p.getLocation().clone();
            warnDisc(c, 3.0, 24);
            later(24, () -> {
                run.w.spawnParticle(Particle.LAVA, c.clone().add(0, 0.3, 0), 12, 0.6, 0.2, 0.6, 0);
                run.w.playSound(c, Sound.BLOCK_LAVA_POP, 1f, 0.8f);
                for (Player q : run.active()) if (q.getLocation().distanceSquared(c) < 1.6 * 1.6) run.hurt(q, unit(), "fire");
            });
        }
    }

    // ------------------------------------------------------------ 赫瑞斯維爾格

    private void gale() {
        run.titleAll("", "冰翼颶風！", NamedTextColor.AQUA);
        run.w.playSound(body.getLocation(), Sound.ENTITY_PHANTOM_FLAP, 2f, 0.5f);
        later(20, () -> {
            Location bl = body.getLocation();
            for (Player p : run.active()) {
                Vector d = p.getLocation().toVector().subtract(bl.toVector()).setY(0);
                if (d.lengthSquared() < 0.01) d = new Vector(1, 0, 0);
                if (d.lengthSquared() > 14 * 14) continue;
                p.setVelocity(d.normalize().multiply(1.3).setY(0.35));
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1));
                run.hurt(p, unit() * 0.4, "ice");
                run.w.spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0, 1, 0), 15, 0.4, 0.6, 0.4, 0.05);
            }
        });
    }

    private void snatch() {
        Player t = randomTarget();
        if (t == null) return;
        t.showTitle(net.kyori.adventure.title.Title.title(Component.empty(), Component.text("巨鷹盯上你了！", NamedTextColor.RED)));
        run.broadcast(Component.text("赫瑞斯維爾格盯上了 " + t.getName() + "。", NamedTextColor.YELLOW));
        later(25, () -> {
            if (!t.isOnline() || !run.member(t)) return;
            run.w.playSound(t.getLocation(), Sound.ENTITY_PHANTOM_SWOOP, 1.5f, 0.6f);
            t.setVelocity(new Vector(0, 1.5, 0));
            later(30, () -> {
                if (!t.isOnline()) return;
                t.setVelocity(new Vector(0, -1.2, 0));
                later(12, () -> {
                    t.setFallDistance(0);
                    run.hurt(t, unit() * 0.8, "ice");
                    run.w.spawnParticle(Particle.CLOUD, t.getLocation(), 15, 0.5, 0.1, 0.5, 0.05);
                });
            });
        });
    }

    // ------------------------------------------------------------ 埃俄羅斯

    private void windBag() {
        busy = true;
        run.broadcast(Component.text("埃俄羅斯解開了風袋！強風會輪流從四個方向吹。", NamedTextColor.YELLOW));
        final int[][] dirs = {{0, 1}, {1, 0}, {0, -1}, {-1, 0}};
        final String[] names = {"往南吹", "往東吹", "往北吹", "往西吹"};
        int start = run.svc.rng.nextInt(4);
        for (int k = 0; k < 4; k++) {
            final int di = (start + k) % 4;
            final long at = 20L + k * 30L;
            later(at, () -> { for (Player p : run.active()) p.sendActionBar(Component.text("強風即將" + names[di] + "！抓好位置", NamedTextColor.YELLOW)); });
            later(at + 15, () -> {
                Vector v = new Vector(dirs[di][0], 0, dirs[di][1]).multiply(1.1).setY(0.2);
                for (Player p : run.active()) {
                    p.setVelocity(v);
                    run.hurt(p, unit() * 0.25, "lightning");
                    run.w.spawnParticle(Particle.CLOUD, p.getLocation().add(0, 1, 0), 10, 0.3, 0.5, 0.3, 0.1);
                }
                run.w.playSound(center, Sound.ITEM_ELYTRA_FLYING, 0.6f, 1.4f);
            });
        }
        later(20 + 4 * 30 + 16, () -> busy = false);
    }

    private void thunderCloud() {
        Player t = randomTarget();
        if (t == null) return;
        run.broadcast(Component.text("雷雲跟上了 " + t.getName() + "，3 秒後落雷！", NamedTextColor.YELLOW));
        new org.bukkit.scheduler.BukkitRunnable() {
            int i = 0;
            @Override public void run() {
                if (stopped || run.over || !t.isOnline()) { cancel(); return; }
                Location c = t.getLocation().clone().add(0, 3.2, 0);
                run.w.spawnParticle(Particle.CLOUD, c, 8, 0.8, 0.15, 0.8, 0);
                if (i == 50) {
                    Location g = t.getLocation().clone();
                    run.w.strikeLightningEffect(g);
                    for (Player p : run.active()) if (p.getLocation().distanceSquared(g) < 2.2 * 2.2) run.hurt(p, unit() * 1.1, "lightning");
                }
                if (++i > 60) cancel();
            }
        }.runTaskTimer(run.plugin, 0L, 1L);
    }

    // ------------------------------------------------------------ 安泰俄斯

    private void grapple() {
        Location bl = body.getLocation();
        Vector f = bl.getDirection().setY(0);
        if (f.lengthSquared() < 0.01) f = new Vector(0, 0, 1);
        f.normalize();
        Location front = bl.clone().add(f.clone().multiply(2.5));
        Markers.removeLater(run.plugin, Warn.box(run.plugin, Warn.Kind.BOSS_CC, front, 3, 5, bl.getYaw(), 24).edge, 24L);
        run.titleAll("", "安泰俄斯要擒抱了，離開牠前方！", NamedTextColor.RED);
        final Vector ff = f;
        later(24, () -> {
            Location b2 = body.getLocation();
            for (Player p : run.active()) {
                Vector d = p.getLocation().toVector().subtract(b2.toVector()).setY(0);
                double along = d.dot(ff);
                double side = d.clone().subtract(ff.clone().multiply(along)).length();
                if (along < 0 || along > 5 || side > 1.6) continue;
                p.teleport(b2.clone().add(ff.clone().multiply(1.2)));
                Status.stun(run.plugin, p, 30, "被擒抱");
                run.hurt(p, unit() * 1.2, "earth");
                run.w.spawnParticle(Particle.BLOCK, p.getLocation(), 20, 0.5, 0.1, 0.5, 0, org.bukkit.Material.DIRT.createBlockData());
                run.w.playSound(p.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.6f);
                break;
            }
        });
    }

    // ------------------------------------------------------------ 拉冬

    private void poisonApples() {
        run.broadcast(Component.text("毒蘋果從樹上掉下來了！", NamedTextColor.DARK_GREEN));
        List<Location> pts = new ArrayList<>();
        for (Player p : run.active()) pts.add(p.getLocation().clone());
        for (int i = 0; i < 2 + run.diff; i++) {
            double a = run.svc.rng.nextDouble() * Math.PI * 2, d = 2 + run.svc.rng.nextDouble() * (radius - 3);
            pts.add(new Location(run.w, center.getX() + Math.cos(a) * d, center.getY(), center.getZ() + Math.sin(a) * d));
        }
        for (Location c : pts) {
            warnDisc(c, 3.2, 30);
            later(30, () -> {
                run.w.playSound(c, Sound.BLOCK_SLIME_BLOCK_BREAK, 1f, 0.6f);
                new org.bukkit.scheduler.BukkitRunnable() {
                    int i = 0;
                    @Override public void run() {
                        if (stopped || run.over || i > 100) { cancel(); return; }
                        run.w.spawnParticle(Particle.DUST, c.clone().add(0, 0.15, 0), 6, 0.8, 0.02, 0.8, 0, new Particle.DustOptions(Color.fromRGB(90, 160, 40), 1.4f));
                        if (i % 20 == 0) {
                            for (Player p : run.active()) {
                                if (p.getLocation().distanceSquared(c) < 1.7 * 1.7) {
                                    run.hurt(p, unit() * 0.35, "poison");
                                    p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 40, 0));
                                }
                            }
                        }
                        i += 5;
                    }
                }.runTaskTimer(run.plugin, 0L, 5L);
            });
        }
    }

    private void coilSweep() {
        busy = true;
        final Location c = arena ? center.clone() : body.getLocation().clone();
        if (arena) {
            Location l = c.clone().add(1.5, 0, 0);
            l.setY(body.getLocation().getY());
            body.teleport(l);
        }
        body.setAI(false);
        final double r = 6;
        warnDisc(c, r * 2, 30);
        run.titleAll("", "拉冬盤住樹準備甩尾，跑出大圈！", NamedTextColor.RED);
        later(30, () -> {
            for (Player p : run.active()) {
                if (flat(p.getLocation(), c) > r) continue;
                run.hurt(p, unit() * 1.3, "poison");
                Vector d = p.getLocation().toVector().subtract(c.toVector()).setY(0);
                if (d.lengthSquared() < 0.01) d = new Vector(1, 0, 0);
                p.setVelocity(d.normalize().multiply(1.1).setY(0.4));
            }
            for (int a = 0; a < 360; a += 10) {
                double rad = Math.toRadians(a);
                run.w.spawnParticle(Particle.SWEEP_ATTACK, c.clone().add(Math.cos(rad) * 3.5, 1, Math.sin(rad) * 3.5), 1);
            }
            run.w.playSound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.5f, 0.5f);
            body.setAI(true);
            busy = false;
        });
        later(32, () -> { if (!dead()) body.setAI(true); busy = false; });
    }

    // ------------------------------------------------------------ 百眼阿爾戈斯

    private void gaze() {
        busy = true;
        run.titleAll("百眼睜開", "繞到牠背後！", NamedTextColor.YELLOW);
        run.w.playSound(body.getLocation(), Sound.ENTITY_ELDER_GUARDIAN_CURSE, 0.7f, 1.4f);
        body.setAI(false);
        later(40, () -> {
            Location bl = body.getLocation();
            Vector f = bl.getDirection().setY(0);
            if (f.lengthSquared() < 0.01) f = new Vector(0, 0, 1);
            f.normalize();
            for (Player p : run.active()) {
                Vector d = p.getLocation().toVector().subtract(bl.toVector()).setY(0);
                if (d.lengthSquared() < 0.01 || d.normalize().dot(f) < 0.2) continue;
                Status.vulnerable(p, 8000, 1.3);
                p.sendMessage(Component.text("你被百眼盯上了：8 秒內受到的傷害 +30%。", NamedTextColor.RED));
                run.w.spawnParticle(Particle.DUST, p.getLocation().add(0, 2.2, 0), 10, 0.2, 0.2, 0.2, 0, new Particle.DustOptions(Color.YELLOW, 1.5f));
            }
            body.setAI(true);
            busy = false;
        });
        later(42, () -> { if (!dead()) body.setAI(true); busy = false; });
    }

    private void clubSpin() {
        final double r = 5;
        Location c = body.getLocation().clone();
        warnDisc(c, r * 2, 26);
        run.titleAll("", "巨棒迴旋！跳開或跑出圈", NamedTextColor.RED);
        later(26, () -> {
            Location bl = body.getLocation();
            for (Player p : run.active()) {
                if (flat(p.getLocation(), bl) > r) continue;
                if (!p.isOnGround() && p.getLocation().getY() > bl.getY() + 0.6) continue;
                run.hurt(p, unit() * 1.3, "");
                Vector d = p.getLocation().toVector().subtract(bl.toVector()).setY(0);
                if (d.lengthSquared() < 0.01) d = new Vector(1, 0, 0);
                p.setVelocity(d.normalize().multiply(0.9).setY(0.3));
            }
            run.w.playSound(bl, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.5f, 0.4f);
            for (int a = 0; a < 360; a += 15) {
                double rad = Math.toRadians(a);
                run.w.spawnParticle(Particle.SWEEP_ATTACK, bl.clone().add(Math.cos(rad) * 3, 1, Math.sin(rad) * 3), 1);
            }
        });
    }

    /** 塔防：往聖火走。 */
    void walkTo(Location goal) {
        if (dead() || busy) return;
        if (body instanceof Mob m && m.hasAI()) m.getPathfinder().moveTo(goal, 1.0);
    }

    Entity entity() { return body; }
}
