package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Allay;
import org.bukkit.entity.Blaze;
import org.bukkit.entity.CaveSpider;
import org.bukkit.entity.Entity;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.entity.Wolf;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 召喚系（2026-12-13【草稿】）：限時召喚物，跟著主人、自動打附近敵人。
 * 召喚物不會受傷（時間到就消失），原版攻擊全部取消，改用我們自己的傷害（元素＝召喚，中立）。
 * 主人倒地、死亡、離線、換世界、進主城，召喚物就消失。
 */
public final class SummonService implements Listener {
    public static final long DURATION_MS = 20_000;
    public static final int TOTAL_CAP = 6;

    private final MagicSurvivalPlugin plugin;
    private final CombatService c;
    private final Map<UUID, List<Sum>> byOwner = new HashMap<>();
    private final Map<UUID, Sum> byEntity = new HashMap<>();

    private static final class Sum {
        final LivingEntity e;
        final String type;
        final UUID owner;
        final double coef;
        final long born;
        long until;
        long nextAtk;
        boolean empowered;
        LivingEntity focus;
        Sum(LivingEntity e, String type, UUID owner, double coef, long until) {
            this.e = e;
            this.type = type;
            this.owner = owner;
            this.coef = coef;
            this.born = System.currentTimeMillis();
            this.until = until;
        }
    }

    public SummonService(MagicSurvivalPlugin plugin, CombatService c) {
        this.plugin = plugin;
        this.c = c;
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 5L);
    }

    private DamageService dmg() { return plugin.damage(); }

    public static int cap(String type) {
        return switch (type) {
            case "summon_imp" -> 3;
            case "summon_golem" -> 1;
            default -> 2;
        };
    }

    private static String nameOf(String type) {
        return switch (type) {
            case "summon_imp" -> "小惡魔";
            case "summon_wolf" -> "霜狼";
            case "summon_spider" -> "毒蛛";
            case "summon_stormbird" -> "雷鳥";
            case "summon_golem" -> "石魔像";
            default -> "召喚物";
        };
    }

    private static long interval(String type) {
        return switch (type) {
            case "summon_imp", "summon_golem" -> 1500;
            case "summon_stormbird" -> 2000;
            default -> 1000;
        };
    }

    public boolean has(Player p) {
        List<Sum> l = byOwner.get(p.getUniqueId());
        return l != null && !l.isEmpty();
    }

    public boolean isSummon(Entity e) {
        return e != null && e.getPersistentDataContainer().has(dmg().summonKey, PersistentDataType.STRING);
    }

    // ---------------------------------------------------------------- 召喚

    void summon(Player p, PlayerData d, String type, double coef) {
        List<Sum> mine = byOwner.computeIfAbsent(p.getUniqueId(), k -> new ArrayList<>());
        int same = 0;
        for (Sum s : mine) if (s.type.equals(type)) same++;
        if (same >= cap(type)) removeOldest(mine, type);
        if (mine.size() >= TOTAL_CAP) removeOldest(mine, null);
        Location at = p.getLocation().add(c.flat(p).multiply(1.5)).add(0, 0.2, 0);
        if (!at.getBlock().isPassable()) at = p.getLocation();
        World w = p.getWorld();
        String label = p.getName() + " 的" + nameOf(type);
        java.util.function.Consumer<LivingEntity> setup = en -> {
            en.setPersistent(false);
            en.getPersistentDataContainer().set(dmg().summonKey, PersistentDataType.STRING, p.getUniqueId().toString());
            en.setInvulnerable(true);
            en.setCollidable(false);
            en.customName(Component.text(label, NamedTextColor.LIGHT_PURPLE));
            en.setCustomNameVisible(false);
            en.setCanPickupItems(false);
            if (en instanceof Mob m) m.setRemoveWhenFarAway(false);
        };
        LivingEntity e = switch (type) {
            case "summon_imp" -> w.spawn(at, Blaze.class, b -> setup.accept(b));
            case "summon_wolf" -> w.spawn(at, Wolf.class, wf -> {
                setup.accept(wf);
                wf.setTamed(true);
                wf.setOwner(p);
            });
            case "summon_spider" -> w.spawn(at, CaveSpider.class, s -> setup.accept(s));
            case "summon_stormbird" -> w.spawn(at.clone().add(0, 1.2, 0), Allay.class, a -> setup.accept(a));
            case "summon_golem" -> w.spawn(at, IronGolem.class, g -> {
                setup.accept(g);
                g.setPlayerCreated(true);
                var sc = g.getAttribute(org.bukkit.attribute.Attribute.SCALE);
                if (sc != null) sc.setBaseValue(0.65);
            });
            default -> null;
        };
        if (e == null) return;
        Sum s = new Sum(e, type, p.getUniqueId(), coef, System.currentTimeMillis() + DURATION_MS);
        s.nextAtk = System.currentTimeMillis() + 500;
        mine.add(s);
        byEntity.put(e.getUniqueId(), s);
        // 實體外觀：腳下浮出召喚陣，召喚物出現時閃一下
        SkillFx.mark(plugin, "summon", e.getLocation(), Math.max(1.0, e.getWidth() * 1.2), 30);
        SkillFx.flash(plugin, "summon", e.getLocation().add(0, e.getHeight() * 0.5, 0), Math.max(2.0, e.getHeight() * 1.6));
        w.spawnParticle(Particle.WITCH, e.getLocation().add(0, e.getHeight() * 0.5, 0), 12, 0.4, 0.6, 0.4, 0.05);
        w.playSound(at, Sound.ENTITY_EVOKER_PREPARE_SUMMON, 0.7f, 1.4f);
        p.sendActionBar(Component.text("召喚了" + nameOf(type) + "（20 秒）　召喚物 " + mine.size() + "／" + TOTAL_CAP, NamedTextColor.LIGHT_PURPLE));
    }

    private void removeOldest(List<Sum> mine, String type) {
        Sum old = null;
        for (Sum s : mine) if ((type == null || s.type.equals(type)) && (old == null || s.born < old.born)) old = s;
        if (old != null) remove(old, mine);
    }

    private void remove(Sum s, List<Sum> mine) {
        if (mine != null) mine.remove(s);
        byEntity.remove(s.e.getUniqueId());
        if (s.e.isValid()) {
            s.e.getWorld().spawnParticle(Particle.WITCH, s.e.getLocation().add(0, s.e.getHeight() * 0.5, 0), 8, 0.3, 0.4, 0.3, 0.02);
            SkillFx.flash(plugin, "summon", s.e.getLocation().add(0, s.e.getHeight() * 0.5, 0), 1.6);
            s.e.remove();
        }
    }

    public void removeAll(Player p) {
        List<Sum> mine = byOwner.remove(p.getUniqueId());
        if (mine == null) return;
        for (Sum s : new ArrayList<>(mine)) remove(s, null);
    }

    /** 號令：全部召喚物衝向準心的敵人，下一擊 ×2，存在時間 +5 秒。 */
    void command(Player p) {
        List<Sum> mine = byOwner.get(p.getUniqueId());
        if (mine == null || mine.isEmpty()) return;
        Location eye = p.getEyeLocation();
        var ray = p.getWorld().rayTraceEntities(eye, eye.getDirection(), 30, 0.8, en -> en instanceof LivingEntity le && dmg().isTarget(le));
        LivingEntity target = ray != null && ray.getHitEntity() instanceof LivingEntity le ? le : null;
        if (target == null) {
            double best = 1e9;
            for (LivingEntity e : c.targets(c.aim(p, 30), 6)) {
                double ds = e.getLocation().distanceSquared(eye);
                if (ds < best) { best = ds; target = e; }
            }
        }
        p.getWorld().playSound(p.getLocation(), Sound.EVENT_RAID_HORN, 0.5f, 1.6f);
        for (Sum s : mine) {
            s.until += 5000;
            s.empowered = true;
            s.nextAtk = Math.min(s.nextAtk, System.currentTimeMillis());
            if (target != null) {
                s.focus = target;
                if (s.e instanceof Mob m) {
                    m.setTarget(target);
                    m.getPathfinder().moveTo(target.getLocation(), 1.6);
                }
            }
            s.e.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, s.e.getLocation().add(0, s.e.getHeight() + 0.3, 0), 3, 0.2, 0.1, 0.2, 0);
        }
        if (target != null) {
            // 實體外觀：目標腳下一圈召喚環、身上閃一下，每隻召喚物身上也閃一下
            SkillFx.ring(plugin, "summon", target.getLocation(), Math.max(1.2, target.getWidth()), 3);
            SkillFx.flash(plugin, "summon", target.getLocation().add(0, target.getHeight() * 0.6, 0), 2.2);
            target.getWorld().spawnParticle(Particle.WITCH, target.getLocation().add(0, target.getHeight() + 0.5, 0), 8, 0.2, 0.3, 0.2, 0.02);
        }
    }

    // ---------------------------------------------------------------- 每 5 tick

    private void tick() {
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, List<Sum>>> it = byOwner.entrySet().iterator(); it.hasNext(); ) {
            var en = it.next();
            Player p = Bukkit.getPlayer(en.getKey());
            List<Sum> mine = en.getValue();
            boolean gone = p == null || !p.isOnline() || p.isDead()
                    || (plugin.death() != null && plugin.death().blocked(p))
                    || (plugin.cityBuilder() != null && plugin.cityBuilder().isCity(p.getWorld()));
            for (Sum s : new ArrayList<>(mine)) {
                if (gone || !s.e.isValid() || now >= s.until || !s.e.getWorld().equals(p.getWorld())) {
                    remove(s, mine);
                    continue;
                }
                act(p, s, now);
            }
            if (mine.isEmpty()) it.remove();
        }
    }

    private void act(Player p, Sum s, long now) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        LivingEntity me = s.e;
        if (me.getLocation().distanceSquared(p.getLocation()) > 24 * 24) {
            me.teleport(p.getLocation().add(0, s.type.equals("summon_stormbird") ? 1.5 : 0.2, 0));
            if (me instanceof Mob m) m.setTarget(null);
        }
        LivingEntity t = s.focus;
        if (t == null || !t.isValid() || !dmg().isTarget(t) || t.getLocation().distanceSquared(p.getLocation()) > 20 * 20) {
            s.focus = null;
            t = null;
            double best = 1e9;
            for (LivingEntity e : c.targets(p.getLocation(), 12)) {
                if (!dmg().isHostileTarget(e)) continue;
                double ds = e.getLocation().distanceSquared(me.getLocation());
                if (ds < best) { best = ds; t = e; }
            }
        }
        if (me instanceof Mob m) {
            if (t != null) {
                if (m.getTarget() != t) m.setTarget(t);
                if (me instanceof Allay) m.getPathfinder().moveTo(t.getLocation().add(0, 2.5, 0), 1.2);
            } else {
                if (m.getTarget() != null) m.setTarget(null);
                if (me.getLocation().distanceSquared(p.getLocation()) > 16) m.getPathfinder().moveTo(p.getLocation(), 1.3);
            }
        }
        if (s.type.equals("summon_golem") && (now / 250) % 12 == 0) taunt(me);
        if (t == null || now < s.nextAtk) return;
        double dist = me.getLocation().distance(t.getLocation());
        double reach = switch (s.type) {
            case "summon_imp" -> 12;
            case "summon_stormbird" -> 10;
            case "summon_golem" -> 3.2;
            default -> 2.6;
        };
        if (dist > reach) return;
        if ((s.type.equals("summon_imp") || s.type.equals("summon_stormbird")) && !me.hasLineOfSight(t)) return;
        s.nextAtk = now + interval(s.type);
        double mult = s.empowered ? 2.0 : 1.0;
        s.empowered = false;
        attack(p, d, s, t, s.coef * mult);
    }

    private void hit(Player p, PlayerData d, LivingEntity t, double coef) {
        DamageService.Roll r = dmg().roll(d, coef, true, "summon");
        dmg().hit(p, t, r.amount(), r.crit(), "summon");
        Juice.hitSound(plugin, t, "summon", r.crit());
    }

    private void attack(Player p, PlayerData d, Sum s, LivingEntity t, double coef) {
        LivingEntity me = s.e;
        World w = me.getWorld();
        switch (s.type) {
            case "summon_imp" -> {
                Location from = me.getEyeLocation();
                Location to = t.getLocation().add(0, t.getHeight() * 0.5, 0);
                line(w, from, to, Particle.FLAME);
                w.playSound(from, Sound.ENTITY_BLAZE_SHOOT, 0.4f, 1.6f);
                w.spawnParticle(Particle.FLAME, to, 10, 0.2, 0.2, 0.2, 0.03);
                hit(p, d, t, coef);
            }
            case "summon_wolf" -> {
                me.swingMainHand();
                w.playSound(me.getLocation(), Sound.ENTITY_WOLF_GROWL, 0.5f, 1.3f);
                hit(p, d, t, coef);
                c.chill(t, 40);
                w.spawnParticle(Particle.SNOWFLAKE, t.getLocation().add(0, t.getHeight() * 0.5, 0), 8, 0.2, 0.3, 0.2, 0.01);
            }
            case "summon_spider" -> {
                me.swingMainHand();
                w.playSound(me.getLocation(), Sound.ENTITY_SPIDER_AMBIENT, 0.5f, 1.5f);
                hit(p, d, t, coef);
                dmg().poison(p, t, coef * 0.25, 3000);
            }
            case "summon_stormbird" -> {
                w.playSound(me.getLocation(), Sound.ENTITY_ALLAY_AMBIENT_WITHOUT_ITEM, 0.6f, 0.6f);
                Location from = me.getLocation().add(0, 0.4, 0);
                LivingEntity cur = t;
                java.util.Set<UUID> done = new java.util.HashSet<>();
                double m = 1.0;
                for (int i = 0; i < 3 && cur != null; i++) {
                    Location to = cur.getLocation().add(0, cur.getHeight() * 0.6, 0);
                    line(w, from, to, Particle.ELECTRIC_SPARK);
                    hit(p, d, cur, coef * m);
                    done.add(cur.getUniqueId());
                    m *= 0.75;
                    from = to;
                    LivingEntity next = null;
                    double best = 1e9;
                    for (LivingEntity e : c.targets(to, 5)) {
                        if (done.contains(e.getUniqueId())) continue;
                        double ds = e.getLocation().distanceSquared(to);
                        if (ds < best) { best = ds; next = e; }
                    }
                    cur = next;
                }
            }
            case "summon_golem" -> {
                me.swingMainHand();
                w.playSound(me.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 0.7f, 1.0f);
                hit(p, d, t, coef);
                if (dmg().bossTier(t) == null) {
                    Vector kb = t.getLocation().toVector().subtract(me.getLocation().toVector()).setY(0);
                    if (kb.lengthSquared() > 1e-4) t.setVelocity(t.getVelocity().add(kb.normalize().multiply(0.6).setY(0.3)));
                }
            }
            default -> { }
        }
    }

    /** 石魔像嘲諷：身邊 6 格的一般怪物改打它（首領不吃）。 */
    private void taunt(LivingEntity golem) {
        boolean any = false;
        for (LivingEntity e : c.targets(golem.getLocation(), 6)) {
            if (!(e instanceof Mob m) || !dmg().isHostileTarget(e) || dmg().bossTier(e) != null) continue;
            if (m.getTarget() != golem) { m.setTarget(golem); any = true; }
        }
        if (any) {
            golem.getWorld().playSound(golem.getLocation(), Sound.ENTITY_IRON_GOLEM_REPAIR, 0.6f, 0.6f);
            golem.getWorld().spawnParticle(Particle.ANGRY_VILLAGER, golem.getLocation().add(0, golem.getHeight() + 0.2, 0), 4, 0.3, 0.1, 0.3, 0);
        }
    }

    private void line(World w, Location from, Location to, Particle pt) {
        double len = from.distance(to);
        if (len < 0.01) return;
        Vector step = to.toVector().subtract(from.toVector()).normalize();
        for (double k = 0; k < len; k += 0.4) w.spawnParticle(pt, from.clone().add(step.clone().multiply(k)), 1, 0.03, 0.03, 0.03, 0);
    }

    // ---------------------------------------------------------------- 原版行為攔截

    /** 召喚物不受任何傷害（時間到才消失）。 */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onHurt(EntityDamageEvent e) {
        if (isSummon(e.getEntity())) e.setCancelled(true);
    }

    /** 召喚物的原版攻擊（咬、拳、火球）全部取消，改由上面的 attack() 造成傷害。 */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onSummonAttack(EntityDamageByEntityEvent e) {
        Entity src = e.getDamager();
        if (src instanceof Projectile pr && pr.getShooter() instanceof Entity sh) src = sh;
        if (isSummon(src)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onLaunch(ProjectileLaunchEvent e) {
        if (e.getEntity().getShooter() instanceof Entity sh && isSummon(sh)) e.setCancelled(true);
    }

    /** 召喚物不會把玩家或其他召喚物當目標。 */
    @EventHandler(priority = EventPriority.HIGH)
    public void onTarget(EntityTargetEvent e) {
        if (!isSummon(e.getEntity())) return;
        Entity t = e.getTarget();
        if (t == null) return;
        if (t instanceof Player || isSummon(t) || !dmg().isTarget(t)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onInteract(PlayerInteractEntityEvent e) {
        if (isSummon(e.getRightClicked())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        removeAll(e.getPlayer());
    }
}
