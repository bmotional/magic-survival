package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 野外稀有怪與第二批藍怪的招牌技能（設計書「封測前設計草稿・二、野外魔物補齊」）。
 * 預警一律「大而慢」：地面圈／扇形／直線先亮，時間到才結算；顏色跟首領同一套（12/13 定案：傷害紅、控制紫）。
 */
final class WildAbilities {
    private final MagicSurvivalPlugin plugin;
    private final WildService wild;
    private final Random rng = new Random();
    /** 蛇母的蛇卵（打破就不會孵化）。 */
    private final Set<UUID> eggs = new HashSet<>();

    WildAbilities(MagicSurvivalPlugin plugin, WildService wild) {
        this.plugin = plugin;
        this.wild = wild;
    }

    boolean isEgg(Entity e) { return eggs.contains(e.getUniqueId()); }

    // ------------------------------------------------------------ 生成時

    void onSpawn(LivingEntity le, WildService.Live lv) {
        String id = lv.def.id();
        var eq = le.getEquipment();
        switch (id) {
            case "frost_king" -> {
                // 帶 2 隻石皮狼巡行（召喚出的小怪：不給獎勵）
                WildService.Def wolf = WildService.get("stone_wolf");
                for (int i = 0; i < 2; i++) {
                    LivingEntity w = wild.spawn(wolf, le.getLocation().add(rng.nextDouble() * 3 - 1.5, 0, rng.nextDouble() * 3 - 1.5), lv.factor);
                    if (w != null) wild.markMinion(w);
                }
            }
            // 12/13 起全部野怪都有自製模型（劍、斧、鎬、菇傘都做在模型上）：不再拿看得見的原版裝備。
            // 原版 AI 要靠手上的東西才會射箭、丟三叉戟的，給一把「看不見的」（物品模型是空的）。
            case "muspel_guard" -> { if (le instanceof org.bukkit.entity.PiglinAbstract pa) pa.setImmuneToZombification(true); }
            case "crypt_archer" -> holdHidden(eq, Material.BOW);
            case "drowned_ghost" -> { if (rng.nextDouble() < 0.1) holdHidden(eq, Material.TRIDENT); }
            case "nether_boar" -> { if (le instanceof org.bukkit.entity.Hoglin h) h.setImmuneToZombification(true); }
            case "cotton_sprite" -> lv.noRetarget = true;        // 中立：被玩家打了才會反擊
            // 掘墓人、墓燈幽魂、亡骸騎士用自訂模型（鏟子、墓燈、大劍都做在模型上），不拿原版裝備
            default -> { }
        }
    }

    /** 手上拿著但畫面上看不到（物品模型 magicsurvival:hidden 是空的）：讓原版 AI 照常射箭、丟三叉戟，外觀交給自製模型。 */
    private static void holdHidden(org.bukkit.inventory.EntityEquipment eq, Material m) {
        if (eq == null) return;
        ItemStack it = new ItemStack(m);
        var meta = it.getItemMeta();
        meta.setItemModel(new org.bukkit.NamespacedKey("magicsurvival", "hidden"));
        it.setItemMeta(meta);
        eq.setItemInMainHand(it);
        eq.setItemInMainHandDropChance(0f);
    }

    // ------------------------------------------------------------ 每 0.5 秒

    /** 回傳 true＝這隻有自己的技能（不再套用舊的通用技能環）。 */
    boolean tick(LivingEntity k, WildService.Live lv, Player nearest, double distSq, long now) {
        double dist = nearest == null ? 999 : Math.sqrt(distSq);
        switch (lv.def.id()) {
            case "frost_king" -> frostHowl(k, lv, dist, now);
            case "storm_queen" -> stormFeathers(k, lv, nearest, dist, now);
            case "quake_colossus" -> quakeStomp(k, lv, nearest, dist, now);
            case "snake_mother" -> hatch(k, lv, dist, now);
            case "snow_mane" -> snowMane(k, lv, nearest, dist, now);
            case "thunder_goat" -> goatRam(k, lv, nearest, dist, now);
            case "gravel_worm" -> burrow(k, lv, nearest, dist, now);
            case "spore_shroom" -> spores(k, lv, now);
            case "muspel_guard" -> flameSweep(k, lv, nearest, dist, now);
            case "ice_bear_king" -> iceArmor(k, lv, dist, now);
            case "thunder_cyclops" -> boltThrow(k, lv, nearest, dist, now);
            case "stone_jotun" -> stoneThrow(k, lv, nearest, dist, now);
            case "nidhogg_whelp" -> rotBreath(k, lv, nearest, dist, now);
            case "lost_dwarf" -> pickThrow(k, lv, nearest, dist, now);
            case "abyss_keeper" -> { }          // 沿用原版深暗之域的玩法，不加技能環
            case "grave_digger" -> digGrave(k, lv, dist, now);
            case "lantern_wraith" -> ghostFire(k, lv, nearest, dist, now);
            case "grave_knight" -> graveKnight(k, lv, nearest, dist, now);
            case "cotton_sprite" -> silkSpray(k, lv, now);
            default -> { return false; }
        }
        return true;
    }

    // ------------------------------------------------------------ 第一隻稀有怪

    /** 霜牙狼王「寒嚎」：嚎叫 1.2 秒預警，半徑 6 格緩速 3 秒。 */
    private void frostHowl(LivingEntity k, WildService.Live lv, double dist, long now) {
        if (dist > 8 || now < lv.nextRing) return;
        lv.nextRing = now + 9000;
        Location c = k.getLocation();
        k.getWorld().playSound(c, Sound.ENTITY_POLAR_BEAR_WARNING, 2f, 0.6f);
        warnCircle(k, c, 6, Warn.Kind.BOSS_CC, 24, () -> {
            for (Player p : near(c, 6)) {
                wild.skillDamage(lv, p, 0.6);
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1, false, true, true));
            }
            c.getWorld().spawnParticle(Particle.SNOWFLAKE, c.clone().add(0, 1, 0), 80, 3, 0.5, 3, 0.05);
        });
    }

    /** 風暴鷹后「雷暴羽陣」：地面標出 3 個圓，1.2 秒後落雷；放完落地休息 3 秒。 */
    private void stormFeathers(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        if (lv.restUntil > 0) {
            if (now >= lv.restUntil) {
                lv.restUntil = 0;
                k.setAI(true);
                k.setVelocity(new Vector(0, 0.8, 0));
            } else {
                k.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, k.getLocation().add(0, 0.6, 0), 3, 0.6, 0.3, 0.6, 0);
            }
            return;
        }
        if (nearest == null || dist > 18 || now < lv.nextRing) return;
        lv.nextRing = now + 10000;
        List<Player> ps = near(k.getLocation(), 18);
        if (ps.isEmpty()) return;
        List<Location> spots = new ArrayList<>();
        spots.add(nearest.getLocation());
        for (int i = 0; i < 2; i++) {
            Location b = ps.get(rng.nextInt(ps.size())).getLocation();
            spots.add(b.add(rng.nextDouble() * 5 - 2.5, 0, rng.nextDouble() * 5 - 2.5));
        }
        k.getWorld().playSound(k.getLocation(), Sound.ENTITY_PHANTOM_SWOOP, 2f, 0.6f);
        for (Location s : spots) {
            Location c = ground(s);
            warnCircle(k, c, 2.2, Warn.Kind.BOSS_DMG, 24, () -> {
                c.getWorld().strikeLightningEffect(c);
                for (Player p : near(c, 2.2)) {
                    wild.skillDamage(lv, p, 1.4);
                    Status.stun(plugin, p, 10, "雷擊");
                }
            });
        }
        // 放完技能落地休息 3 秒，是輸出窗口
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!k.isValid()) return;
            k.teleport(ground(k.getLocation()), io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
            k.setAI(false);
            lv.restUntil = System.currentTimeMillis() + 3000;
            k.getWorld().playSound(k.getLocation(), Sound.ENTITY_PHANTOM_FLAP, 1.5f, 0.6f);
        }, 30L);
    }

    /** 碎地巨像「地裂踐踏」：前方扇形 1.5 秒預警，命中擊飛。背後打符文核心 ×1.5（見 onHit）。 */
    private void quakeStomp(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        if (nearest == null || dist > 7 || now < lv.nextRing) return;
        lv.nextRing = now + 8000;
        Location c = k.getLocation();
        Vector dir = flat(nearest.getLocation().toVector().subtract(c.toVector()));
        face(k, dir);
        warnCone(k, c, dir, 7, 45, Warn.Kind.BOSS_DMG, 30, () -> {
            c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.6f);
            for (Player p : near(c, 7)) {
                if (!inCone(c, dir, 7, 45, p.getLocation())) continue;
                wild.skillDamage(lv, p, 1.3);
                p.setVelocity(flat(p.getLocation().toVector().subtract(c.toVector())).multiply(0.6).setY(0.9));
                Status.stun(plugin, p, 12, "震地");
            }
        });
    }

    /** 蛇母「孵化」：產下 3 顆蛇卵，3 秒後孵出小毒蛇；打破蛇卵就不會孵化。 */
    private void hatch(LivingEntity k, WildService.Live lv, double dist, long now) {
        if (dist > 14 || now < lv.nextRing) return;
        lv.nextRing = now + 12000;
        k.getWorld().playSound(k.getLocation(), Sound.ENTITY_TURTLE_LAY_EGG, 1.5f, 0.7f);
        for (int i = 0; i < 3; i++) {
            double a = Math.PI * 2 * i / 3 + rng.nextDouble();
            Location at = ground(k.getLocation().add(Math.cos(a) * 2.5, 0, Math.sin(a) * 2.5)).add(0, 0.1, 0);
            LivingEntity egg = (LivingEntity) at.getWorld().spawnEntity(at, EntityType.SLIME);
            if (egg instanceof org.bukkit.entity.Slime sl) sl.setSize(1);
            egg.setAI(false);
            egg.setPersistent(false);
            egg.setSilent(true);
            plugin.damage().setMaxHealth(egg, 8 * lv.factor);
            egg.customName(Component.text("蛇卵", NamedTextColor.DARK_GREEN));
            egg.setCustomNameVisible(true);
            plugin.damage().markTarget(egg);
            eggs.add(egg.getUniqueId());
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                eggs.remove(egg.getUniqueId());
                if (!egg.isValid() || egg.isDead()) return;
                Location l = egg.getLocation();
                egg.remove();
                l.getWorld().playSound(l, Sound.ENTITY_TURTLE_EGG_HATCH, 1.2f, 0.8f);
                LivingEntity s = wild.spawn(WildService.HATCHLING, l, lv.factor);
                if (s != null) wild.markMinion(s);
            }, 60L);
        }
    }

    // ------------------------------------------------------------ 第二隻藍怪

    /** 雪鬃獸：遠距離丟雪球緩速；血量 30% 以下凍成冰繭回血 3 秒，打碎冰繭可打斷。 */
    private void snowMane(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        double max = maxHp(k);
        if (lv.cocoonUntil > 0) {
            if (now >= lv.cocoonUntil) { endCocoon(k, lv, false); return; }
            k.setHealth(Math.min(max, k.getHealth() + max * 0.05));
            k.getWorld().spawnParticle(Particle.BLOCK, k.getLocation().add(0, 1, 0), 12, 0.6, 0.8, 0.6, Material.ICE.createBlockData());
            return;
        }
        if (!lv.cocoonUsed && k.getHealth() < max * 0.3) {
            lv.cocoonUsed = true;
            lv.cocoonUntil = now + 3000;
            lv.cocoonTaken = 0;
            k.setAI(false);
            k.getWorld().playSound(k.getLocation(), Sound.BLOCK_GLASS_PLACE, 1.5f, 0.6f);
            return;
        }
        if (nearest == null || dist < 5 || dist > 14 || now < lv.nextRing) return;
        lv.nextRing = now + 5000;
        Location from = k.getEyeLocation();
        Location to = nearest.getLocation().add(0, 1, 0);
        k.getWorld().playSound(from, Sound.ENTITY_SNOWBALL_THROW, 1.2f, 0.6f);
        lob(k, from, to, Particle.SNOWFLAKE, 12, end -> {
            for (Player p : near(end, 1.8)) {
                wild.skillDamage(lv, p, 0.8);
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1, false, true, true));
            }
        });
    }

    private void endCocoon(LivingEntity k, WildService.Live lv, boolean broken) {
        lv.cocoonUntil = 0;
        k.setAI(true);
        if (broken) {
            k.getWorld().playSound(k.getLocation(), Sound.BLOCK_GLASS_BREAK, 1.5f, 0.7f);
            k.getWorld().spawnParticle(Particle.BLOCK, k.getLocation().add(0, 1, 0), 40, 0.8, 0.8, 0.8, Material.ICE.createBlockData());
        }
    }

    /** 雷角山羊：低頭頂撞擊退；站在比目標高的地方時角會充電，下一次頂撞的電擊跳到附近另一名玩家。 */
    private void goatRam(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        if (nearest == null) return;
        if (!lv.busy && k instanceof Mob m && dist > 2.5) m.getPathfinder().moveTo(nearest, 1.2);
        if (lv.busy || dist > 10 || now < lv.nextRing) return;
        lv.nextRing = now + 4000;
        lv.busy = true;
        boolean charged = k.getLocation().getY() >= nearest.getLocation().getY() + 1.5;
        Vector dir = flat(nearest.getLocation().toVector().subtract(k.getLocation().toVector()));
        face(k, dir, 34);           // 預警 16 + 衝刺 10 + 收招：整段身體固定朝衝撞方向，衝過玩家也不會甩頭
        k.getWorld().playSound(k.getLocation(), Sound.ENTITY_GOAT_PREPARE_RAM, 1.5f, 0.8f);
        new BukkitRunnable() {
            int t = 0;
            final Set<UUID> hit = new HashSet<>();
            @Override public void run() {
                if (!k.isValid()) { lv.busy = false; cancel(); return; }
                t++;
                if (t <= 16) {            // 0.8 秒預警：角上電光
                    k.getWorld().spawnParticle(charged ? Particle.ELECTRIC_SPARK : Particle.CRIT, k.getEyeLocation(), charged ? 8 : 3, 0.3, 0.2, 0.3, 0.05);
                    return;
                }
                if (t == 17) k.setVelocity(dir.clone().multiply(1.4).setY(0.2));
                for (Player p : near(k.getLocation(), 2.0)) {
                    if (!hit.add(p.getUniqueId())) continue;
                    wild.skillDamage(lv, p, 1.0);
                    p.setVelocity(dir.clone().multiply(1.0).setY(0.4));
                    k.getWorld().playSound(p.getLocation(), Sound.ENTITY_GOAT_RAM_IMPACT, 1.5f, 1f);
                    if (charged) chain(lv, p);
                }
                if (t >= 26) { lv.busy = false; cancel(); }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void chain(WildService.Live lv, Player from) {
        Player best = null;
        double bd = 36;
        for (Player o : near(from.getLocation(), 6)) {
            if (o.equals(from)) continue;
            double d = o.getLocation().distanceSquared(from.getLocation());
            if (d < bd) { bd = d; best = o; }
        }
        if (best == null) return;
        Vector a = from.getLocation().add(0, 1, 0).toVector(), b = best.getLocation().add(0, 1, 0).toVector();
        for (double s = 0; s <= 1; s += 0.1) {
            Vector v = a.clone().add(b.clone().subtract(a).multiply(s));
            from.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, v.getX(), v.getY(), v.getZ(), 2, 0.05, 0.05, 0.05, 0);
        }
        wild.skillDamage(lv, best, 0.6);
        Status.stun(plugin, best, 8, "雷擊");
    }

    /** 礫行蠕蟲：鑽進土裡移動（地面翻土），從玩家腳下鑽出咬擊，鑽出前 1 秒預警。 */
    private void burrow(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        if (nearest == null || lv.busy || dist > 16 || now < lv.nextRing) return;
        lv.nextRing = now + 7000;
        lv.busy = true;
        k.setInvisible(true);
        k.setInvulnerable(true);
        k.setAI(false);
        k.setCustomNameVisible(false);
        k.getWorld().playSound(k.getLocation(), Sound.BLOCK_GRAVEL_BREAK, 1.5f, 0.6f);
        final Player tgt = nearest;
        new BukkitRunnable() {
            int t = 0;
            Location pos = k.getLocation();
            Location strike;
            @Override public void run() {
                if (!k.isValid()) { lv.busy = false; cancel(); return; }
                t++;
                if (t <= 30) {        // 地底移動 1.5 秒
                    Location goal = tgt.isValid() ? tgt.getLocation() : pos;
                    Vector step = goal.toVector().subtract(pos.toVector());
                    if (step.lengthSquared() > 0.6) pos = pos.add(step.normalize().multiply(0.6));
                    Location g = ground(pos);
                    g.getWorld().spawnParticle(Particle.BLOCK, g.clone().add(0, 0.1, 0), 6, 0.3, 0.05, 0.3, Material.GRAVEL.createBlockData());
                    return;
                }
                if (t == 31) {
                    strike = ground(tgt.isValid() ? tgt.getLocation() : pos);
                    warnCircle(k, strike, 1.8, Warn.Kind.BOSS_DMG, 20, () -> { });
                    return;
                }
                if (t >= 51) {
                    k.teleport(strike, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);   // 掛著模型（乘客）時一般傳送會失敗
                    k.setInvisible(false);
                    k.setInvulnerable(false);
                    k.setAI(true);
                    k.setCustomNameVisible(true);
                    strike.getWorld().spawnParticle(Particle.BLOCK, strike.clone().add(0, 0.5, 0), 40, 0.8, 0.5, 0.8, Material.GRAVEL.createBlockData());
                    strike.getWorld().playSound(strike, Sound.ENTITY_SILVERFISH_HURT, 1.5f, 0.5f);
                    for (Player p : near(strike, 1.8)) {
                        wild.skillDamage(lv, p, 1.4);
                        p.setVelocity(new Vector(0, 0.6, 0));
                    }
                    lv.busy = false;
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 孢子菇人：走路散出孢子雲，站在裡面模糊視線。 */
    private void spores(LivingEntity k, WildService.Live lv, long now) {
        Location c = k.getLocation();
        c.getWorld().spawnParticle(Particle.SPORE_BLOSSOM_AIR, c.clone().add(0, 0.8, 0), 10, 1.6, 0.5, 1.6, 0);
        if (now < lv.nextRing) return;
        lv.nextRing = now + 2000;
        for (Player p : near(c, 2.5)) p.addPotionEffect(new PotionEffect(PotionEffectType.BLINDNESS, 40, 0, false, true, true));
    }

    /** 迷失的矮人礦工：丟鎬子。 */
    private void pickThrow(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        if (nearest == null || dist < 4 || dist > 12 || now < lv.nextRing) return;
        lv.nextRing = now + 5000;
        k.getWorld().playSound(k.getLocation(), Sound.ENTITY_WITCH_THROW, 1.2f, 0.7f);
        lob(k, k.getEyeLocation(), nearest.getLocation().add(0, 1, 0), Particle.CRIT, 10, end -> {
            end.getWorld().spawnParticle(Particle.BLOCK, end, 10, 0.3, 0.3, 0.3, Material.STONE.createBlockData());
            for (Player p : near(end, 1.5)) wild.skillDamage(lv, p, 0.9);
        });
    }

    // ------------------------------------------------------------ 第二隻稀有怪

    /** 穆斯貝爾火衛「炎劍橫掃」：前方 180 度預警後掃出火線，留下 3 秒火地；每掉 25% 血更快。 */
    private void flameSweep(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        double max = maxHp(k);
        int stage = (int) Math.floor((1 - k.getHealth() / max) / 0.25);
        if (stage > lv.stage) {
            lv.stage = Math.min(3, stage);
            var sp = k.getAttribute(Attribute.MOVEMENT_SPEED);
            if (sp != null) sp.setBaseValue(sp.getBaseValue() * 1.12);
            k.getWorld().playSound(k.getLocation(), Sound.ENTITY_BLAZE_AMBIENT, 2f, 0.5f);
            k.getWorld().spawnParticle(Particle.FLAME, k.getLocation().add(0, 1.2, 0), 40, 0.6, 1, 0.6, 0.05);
        }
        if (lv.stage > 0) k.getWorld().spawnParticle(Particle.FLAME, k.getLocation().add(0, 1.2, 0), 2 * lv.stage, 0.4, 0.8, 0.4, 0.01);
        if (nearest == null || dist > 7 || now < lv.nextRing) return;
        lv.nextRing = now + 9000 - 1200L * lv.stage;
        Location c = k.getLocation();
        Vector dir = flat(nearest.getLocation().toVector().subtract(c.toVector()));
        face(k, dir);
        warnCone(k, c, dir, 6, 90, Warn.Kind.BOSS_DMG, 24, () -> {
            c.getWorld().playSound(c, Sound.ENTITY_BLAZE_SHOOT, 1.5f, 0.6f);
            for (Player p : near(c, 6)) {
                if (!inCone(c, dir, 6, 90, p.getLocation())) continue;
                wild.skillDamage(lv, p, 1.4);
                p.setFireTicks(60);
            }
            for (int i = -1; i <= 1; i++) {
                Vector d = rotate(dir, i * 50);
                Location z = ground(c.clone().add(d.multiply(3.5)));
                lingering(z, 1.8, Particle.FLAME, 3, p -> { wild.skillDamage(lv, p, 0.2); p.setFireTicks(20); });
            }
        });
    }

    /** 冰甲熊王「冰甲」：結出吸收傷害的冰甲 6 秒；火系一次命中就能擊碎（見 onHit）。 */
    private void iceArmor(LivingEntity k, WildService.Live lv, double dist, long now) {
        if (lv.shieldUntil > 0 && now >= lv.shieldUntil) { lv.shield = 0; lv.shieldUntil = 0; }
        if (lv.shield > 0) k.getWorld().spawnParticle(Particle.BLOCK, k.getLocation().add(0, 1, 0), 6, 0.8, 0.8, 0.8, Material.PACKED_ICE.createBlockData());
        if (dist > 12 || now < lv.nextRing) return;
        if (lv.nextRing == 0) { lv.nextRing = now + 4000; return; }
        lv.nextRing = now + 15000;
        lv.shield = maxHp(k) * 0.3;
        lv.shieldUntil = now + 6000;
        k.getWorld().playSound(k.getLocation(), Sound.BLOCK_GLASS_PLACE, 1.8f, 0.5f);
        for (Player p : near(k.getLocation(), 20)) p.sendActionBar(Component.text("冰甲熊王結出冰甲：用火系擊碎它", NamedTextColor.AQUA));
    }

    /** 雷霆獨眼「雷霆投擲」：直線雷霆，落點留下 3 秒電場；正面命中眼睛傷害提高（見 onHit）。 */
    private void boltThrow(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        if (nearest == null || dist < 3 || dist > 18 || now < lv.nextRing) return;
        lv.nextRing = now + 8000;
        Location c = k.getLocation();
        Vector dir = flat(nearest.getLocation().toVector().subtract(c.toVector()));
        face(k, dir);
        double len = Math.min(18, dist + 2);
        warnLine(k, c, dir, len, 1.6, Warn.Kind.BOSS_DMG, 24, () -> {
            for (Player p : near(c, len + 1)) {
                if (!inLine(c, dir, len, 1.6, p.getLocation())) continue;
                wild.skillDamage(lv, p, 1.5);
                Status.stun(plugin, p, 10, "雷擊");
            }
            Location end = ground(c.clone().add(dir.clone().multiply(len)));
            end.getWorld().strikeLightningEffect(end);
            lingering(end, 2.5, Particle.ELECTRIC_SPARK, 3, p -> wild.skillDamage(lv, p, 0.25));
        });
    }

    /** 石心約頓「磨石投擲」：遠程直線巨石，沿路破地；投擲後 2 秒石心發光露出（見 onHit）。 */
    private void stoneThrow(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        if (lv.coreUntil > now) k.getWorld().spawnParticle(Particle.END_ROD, k.getLocation().add(0, k.getHeight() * 0.6, 0), 3, 0.3, 0.3, 0.3, 0);
        if (nearest == null || dist < 4 || dist > 20 || now < lv.nextRing) return;
        lv.nextRing = now + 8000;
        Location c = k.getLocation();
        Vector dir = flat(nearest.getLocation().toVector().subtract(c.toVector()));
        face(k, dir);
        double len = Math.min(20, dist + 3);
        warnLine(k, c, dir, len, 2.0, Warn.Kind.BOSS_DMG, 24, () -> {
            c.getWorld().playSound(c, Sound.ENTITY_IRON_GOLEM_ATTACK, 2f, 0.5f);
            for (double s = 1; s <= len; s += 1) {
                Location at = ground(c.clone().add(dir.clone().multiply(s)));
                at.getWorld().spawnParticle(Particle.BLOCK, at.clone().add(0, 0.3, 0), 6, 0.5, 0.2, 0.5, Material.STONE.createBlockData());
            }
            for (Player p : near(c, len + 1)) {
                if (!inLine(c, dir, len, 2.0, p.getLocation())) continue;
                wild.skillDamage(lv, p, 1.6);
                p.setVelocity(dir.clone().multiply(1.0).setY(0.45));
            }
            lv.coreUntil = System.currentTimeMillis() + 2000;
            for (Player p : near(c, 24)) p.sendActionBar(Component.text("石心露出來了！", NamedTextColor.YELLOW));
        });
    }

    /** 尼德霍格幼龍「腐蝕吐息」：扇形毒霧並留下毒灘。 */
    private void rotBreath(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        if (nearest == null || dist > 8 || now < lv.nextRing) return;
        lv.nextRing = now + 9000;
        Location c = k.getLocation();
        Vector dir = flat(nearest.getLocation().toVector().subtract(c.toVector()));
        face(k, dir);
        k.getWorld().playSound(c, Sound.ENTITY_ENDER_DRAGON_GROWL, 1f, 1.6f);
        warnCone(k, c, dir, 7, 35, Warn.Kind.BOSS_DMG, 20, () -> {
            for (Player p : near(c, 7)) {
                if (!inCone(c, dir, 7, 35, p.getLocation())) continue;
                double d = wild.skillDamage(lv, p, 1.3);
                if (d > 0) wild.poison(p, d * 0.3);
            }
            for (double s : new double[]{3, 5.5}) {
                Location z = ground(c.clone().add(dir.clone().multiply(s)));
                lingering(z, 1.8, Particle.ITEM_SLIME, 4, p -> { double d = wild.skillDamage(lv, p, 0.2); if (d > 0) wild.poison(p, d); });
            }
        });
    }

    // ------------------------------------------------------------ 亡魂墓原（無屬性亡靈，12/13）

    /** 掘墓人：停下來挖墳 2 秒（腳邊冒土與魂火），挖完爬出 2 隻墓窟遺骸；挖的期間受到最大生命 12% 的傷害就被打斷。場上最多 4 隻。 */
    private void digGrave(LivingEntity k, WildService.Live lv, double dist, long now) {
        if (lv.digUntil == 0 && !k.hasAI()) k.setAI(true);        // 挖到一半區塊被卸載過：恢復行動
        if (lv.digUntil > 0) {
            Location c = k.getLocation();
            if (now < lv.digUntil) {
                c.getWorld().spawnParticle(Particle.BLOCK, c.clone().add(0, 0.2, 0), 14, 0.8, 0.1, 0.8, Material.SOUL_SOIL.createBlockData());
                c.getWorld().spawnParticle(Particle.SOUL, c.clone().add(0, 0.3, 0), 4, 0.8, 0.1, 0.8, 0.01);
                c.getWorld().playSound(c, Sound.BLOCK_GRAVEL_BREAK, 1f, 0.7f);
                return;
            }
            lv.digUntil = 0;
            k.setAI(true);
            BossVisual.act(k instanceof Mob bvm ? bvm : null, "slam");
            raiseDead(k, lv, 2, 2.5);
            return;
        }
        if (dist > 14 || now < lv.nextRing) return;
        if (aliveKids(lv) >= 4) { lv.nextRing = now + 4000; return; }
        lv.nextRing = now + 14000;
        lv.digUntil = now + 2000;
        lv.digTaken = 0;
        k.setAI(false);
        BossVisual.act(k instanceof Mob bvm ? bvm : null, "melee", 40);
        k.getWorld().playSound(k.getLocation(), Sound.ENTITY_SKELETON_AMBIENT, 1.5f, 0.5f);
    }

    private int aliveKids(WildService.Live lv) {
        lv.kids.removeIf(id -> { Entity e = Bukkit.getEntity(id); return e == null || e.isDead() || !e.isValid(); });
        return lv.kids.size();
    }

    /** 從地下爬出 n 隻墓窟遺骸（召喚出的小怪：不給獎勵）。 */
    private void raiseDead(LivingEntity k, WildService.Live lv, int n, double r) {
        Location c = k.getLocation();
        c.getWorld().playSound(c, Sound.ENTITY_ZOMBIE_VILLAGER_CURE, 0.8f, 0.5f);
        for (int i = 0; i < n; i++) {
            double a = Math.PI * 2 * i / n + rng.nextDouble();
            Location at = ground(c.clone().add(Math.cos(a) * r, 0, Math.sin(a) * r)).add(0, 1, 0);
            at.getWorld().spawnParticle(Particle.SOUL, at, 20, 0.4, 0.3, 0.4, 0.02);
            at.getWorld().spawnParticle(Particle.BLOCK, at, 20, 0.4, 0.2, 0.4, Material.SOUL_SOIL.createBlockData());
            WildService.Def d = WildService.get(rng.nextBoolean() ? "crypt_sword" : "crypt_archer");
            LivingEntity m = wild.spawn(d, at, lv.factor);
            if (m != null) { wild.markMinion(m); lv.kids.add(m.getUniqueId()); }
        }
    }

    /** 墓燈幽魂：身邊飄魂火；離玩家 3–16 格時丟鬼火，落點先亮圈 0.9 秒，命中緩速。 */
    private void ghostFire(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        k.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, k.getLocation().add(0, 1.2, 0), 3, 0.25, 0.5, 0.25, 0.01);
        if (nearest == null || dist < 3 || dist > 16 || now < lv.nextRing) return;
        lv.nextRing = now + 3500;
        Location a = k.getEyeLocation();
        Location b = ground(nearest.getLocation());
        k.getWorld().playSound(a, Sound.PARTICLE_SOUL_ESCAPE, 2f, 0.8f);
        BossVisual.act(k instanceof Mob bvm ? bvm : null, "rock");
        warnCircle(k, b, 1.6, Warn.Kind.BOSS_DMG, 18, () -> { });
        lob(k, a, b, Particle.SOUL_FIRE_FLAME, 18, at -> {
            at.getWorld().spawnParticle(Particle.SOUL, at.clone().add(0, 0.4, 0), 25, 0.8, 0.3, 0.8, 0.02);
            at.getWorld().playSound(at, Sound.BLOCK_SOUL_SAND_BREAK, 1.2f, 0.6f);
            for (Player p : near(at, 1.6)) {
                wild.skillDamage(lv, p, 0.8);
                p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 0, false, true, true));
            }
        });
    }

    /** 棉絮精靈被誰惹毛、惹毛到什麼時候（毫秒）。 */
    private final java.util.Map<UUID, UUID> angryAt = new java.util.HashMap<>();
    private final java.util.Map<UUID, Long> angryUntil = new java.util.HashMap<>();

    /** 棉絮精靈「噴絲網」：中立，被玩家打後 12 秒內每 3 秒朝那個人噴一團絲（落點先亮圈），打中緩速 II 2 秒。 */
    private void silkSpray(LivingEntity k, WildService.Live lv, long now) {
        k.getWorld().spawnParticle(Particle.WHITE_ASH, k.getLocation().add(0, 0.5, 0), 2, 0.25, 0.25, 0.25, 0);
        UUID id = k.getUniqueId();
        Long until = angryUntil.get(id);
        Player p = until != null && now < until ? Bukkit.getPlayer(angryAt.get(id)) : null;
        if (p == null || !p.getWorld().equals(k.getWorld()) || p.getLocation().distanceSquared(k.getLocation()) > 14 * 14) {
            if (until != null) { angryUntil.remove(id); angryAt.remove(id); }
            if (k instanceof Mob m && m.getTarget() != null) m.setTarget(null);
            return;
        }
        if (k instanceof Mob m && m.getTarget() != p) m.setTarget(p);
        if (now < lv.nextRing) return;
        lv.nextRing = now + 3000;
        Location a = k.getLocation().add(0, 0.4, 0);
        Location b = ground(p.getLocation());
        k.getWorld().playSound(a, Sound.ENTITY_LLAMA_SPIT, 1.2f, 1.5f);
        BossVisual.act(k instanceof Mob bvm ? bvm : null, "rock");
        warnCircle(k, b, 1.3, Warn.Kind.BOSS_CC, 14, () -> { });
        lob(k, a, b, Particle.WHITE_ASH, 14, at -> {
            at.getWorld().spawnParticle(Particle.CLOUD, at.clone().add(0, 0.3, 0), 12, 0.5, 0.15, 0.5, 0.01);
            at.getWorld().playSound(at, Sound.BLOCK_WOOL_PLACE, 1.2f, 1.2f);
            for (Player q : near(at, 1.3)) {
                wild.skillDamage(lv, q, 0.6);
                q.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 1, false, true, true));
            }
        });
    }

    /** 亡骸騎士：斷魂斬（前方 7 格直線，1.2 秒預警，擊退）；血量剩 2/3、1/3 時「亡者行軍」，地面亮圈 1.5 秒後爬出 3 隻遺骸。 */
    private void graveKnight(LivingEntity k, WildService.Live lv, Player nearest, double dist, long now) {
        double frac = k.getHealth() / maxHp(k);
        if ((lv.stage == 0 && frac <= 2.0 / 3) || (lv.stage == 1 && frac <= 1.0 / 3)) {
            lv.stage++;
            Location c = k.getLocation();
            k.getWorld().playSound(c, Sound.ENTITY_WITHER_AMBIENT, 1.2f, 0.6f);
            warnCircle(k, c, 4, Warn.Kind.BOSS_CC, 30, () -> raiseDead(k, lv, 3, 4));
            return;
        }
        if (nearest == null || dist > 7 || now < lv.nextRing) return;
        lv.nextRing = now + 7000;
        Location c = ground(k.getLocation());
        Vector dir = flat(nearest.getLocation().toVector().subtract(c.toVector()));
        face(k, dir);
        k.getWorld().playSound(c, Sound.ITEM_TRIDENT_RETURN, 1.5f, 0.5f);
        BossVisual.act(k instanceof Mob bvm ? bvm : null, "slam", 30);
        warnLine(k, c, dir, 7, 1.2, Warn.Kind.BOSS_DMG, 24, () -> {
            k.getWorld().playSound(c, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.6f, 0.6f);
            for (double s2 = 1; s2 <= 7; s2 += 1) {
                Location l = c.clone().add(dir.clone().multiply(s2));
                l.getWorld().spawnParticle(Particle.SWEEP_ATTACK, l.getX(), c.getY() + 1, l.getZ(), 1, 0, 0, 0, 0);
            }
            for (Player p : near(c, 8)) {
                if (!inLine(c, dir, 7, 1.2, p.getLocation())) continue;
                wild.skillDamage(lv, p, 1.0);
                p.setVelocity(dir.clone().multiply(1.1).setY(0.35));
            }
        });
    }

    // ------------------------------------------------------------ 被打、打人、死亡

    /** 玩家打到這隻：弱點、護甲、打斷。回傳修正後的傷害。 */
    double onHit(Player src, LivingEntity k, WildService.Live lv, double amount, String element) {
        long now = System.currentTimeMillis();
        if ("cotton_sprite".equals(lv.def.id())) {        // 被打才惹毛
            angryAt.put(k.getUniqueId(), src.getUniqueId());
            angryUntil.put(k.getUniqueId(), now + 12000);
        }
        switch (lv.def.id()) {
            case "quake_colossus" -> {            // 從背後打符文核心 ×1.5
                if (behind(k, src)) { amount *= 1.5; k.getWorld().spawnParticle(Particle.END_ROD, k.getLocation().add(0, k.getHeight() * 0.6, 0), 4, 0.2, 0.2, 0.2, 0.02); }
            }
            case "thunder_cyclops" -> {           // 正面命中獨眼 ×1.3
                if (inFront(k, src)) amount *= 1.3;
            }
            case "stone_jotun" -> {               // 石心露出時 ×1.5
                if (lv.coreUntil > now) amount *= 1.5;
            }
            case "scorch_scorpion" -> {           // 被冰傷打中岩殼碎裂，3 秒內受傷 +30%
                if (lv.crackUntil > now) amount *= 1.3;
                if ("ice".equals(element)) {
                    if (lv.crackUntil <= now) k.getWorld().playSound(k.getLocation(), Sound.BLOCK_STONE_BREAK, 1.2f, 0.7f);
                    lv.crackUntil = now + 3000;
                }
            }
            case "grave_digger" -> {              // 挖墳時受到最大生命 12% 的傷害就被打斷
                if (lv.digUntil > 0) {
                    lv.digTaken += amount;
                    if (lv.digTaken >= maxHp(k) * 0.12) {
                        lv.digUntil = 0;
                        lv.nextRing = now + 8000;
                        k.setAI(true);
                        k.getWorld().playSound(k.getLocation(), Sound.ITEM_SHIELD_BREAK, 1.5f, 0.8f);
                        k.getWorld().spawnParticle(Particle.CRIT, k.getLocation().add(0, 1.2, 0), 20, 0.4, 0.5, 0.4, 0.2);
                    }
                }
            }
            case "snow_mane" -> {                 // 冰繭：受到最大生命 15% 的傷害就碎掉
                if (lv.cocoonUntil > now) {
                    lv.cocoonTaken += amount;
                    if (lv.cocoonTaken >= maxHp(k) * 0.15) endCocoon(k, lv, true);
                }
            }
            case "ice_bear_king" -> {             // 冰甲吸收傷害；火系一次命中擊碎
                if (lv.shield > 0) {
                    if ("fire".equals(element)) {
                        lv.shield = 0;
                        lv.shieldUntil = 0;
                        k.getWorld().playSound(k.getLocation(), Sound.BLOCK_GLASS_BREAK, 1.8f, 0.6f);
                        k.getWorld().spawnParticle(Particle.BLOCK, k.getLocation().add(0, 1, 0), 50, 1, 1, 1, Material.PACKED_ICE.createBlockData());
                    } else {
                        double a = Math.min(lv.shield, amount);
                        lv.shield -= a;
                        amount -= a;
                    }
                }
            }
            default -> { }
        }
        return amount;
    }

    /** 這隻（或牠的投射物）打到玩家時的額外效果。回傳修正後的傷害。 */
    double onMelee(WildService.Live lv, Player vp, double v) {
        switch (lv.def.id()) {
            case "scorch_scorpion" -> {           // 鉗夾後接尾刺：每第二下追加燃燒
                if (++lv.hits % 2 == 0) { v *= 1.5; vp.setFireTicks(60); }
            }
            case "snake_mother", "hatchling" -> wild.poison(vp, v * 0.4);
            case "ice_bear_king" -> vp.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 40, 0, false, true, true));
            case "muspel_guard" -> vp.setFireTicks(40);
            case "cave_olm" -> vp.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 1, false, true, true));
            case "nether_jailer", "grave_digger", "grave_knight" -> Bukkit.getScheduler().runTask(plugin, () -> vp.removePotionEffect(PotionEffectType.WITHER));
            case "lantern_wraith" -> vp.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 0, false, true, true));
            default -> { }
        }
        return v;
    }

    void onDeath(LivingEntity k, WildService.Live lv) {
        if (lv.def.id().equals("cave_slime") || lv.def.id().equals("slag")) {      // 分裂成 2 小塊
            WildService.Def small = lv.def.id().equals("slag") ? WildService.SLAG_SMALL : WildService.CAVE_SLIME_SMALL;
            Location c = k.getLocation();
            Bukkit.getScheduler().runTask(plugin, () -> {
                for (int i = 0; i < 2; i++) {
                    LivingEntity m = wild.spawn(small, c.clone().add(rng.nextDouble() - 0.5, 0.2, rng.nextDouble() - 0.5), lv.factor);
                    if (m != null) wild.markMinion(m);
                }
            });
        }
        if (lv.def.id().equals("spore_shroom")) {      // 死亡時爆出毒孢子圈 3 秒
            Location c = k.getLocation();
            c.getWorld().playSound(c, Sound.BLOCK_FUNGUS_BREAK, 1.5f, 0.6f);
            lingering(c, 3, Particle.ITEM_SLIME, 3, p -> { double d = wild.skillDamage(lv, p, 0.25); if (d > 0) wild.poison(p, d); });
        }
    }

    /** 原版功能掉落的新來源（設計書草稿三的表）。 */
    List<ItemStack> vanillaDrops(WildService.Live lv) {
        List<ItemStack> out = new ArrayList<>();
        switch (lv.def.id()) {
            case "crypt_sword" -> add(out, Material.BONE, 0, 2);
            case "crypt_archer" -> { add(out, Material.BONE, 0, 2); add(out, Material.ARROW, 0, 3); }
            case "cave_olm" -> chance(out, Material.SPIDER_EYE, 0.33);
            case "cotton_sprite" -> add(out, Material.STRING, 1, 3);
            case "sulfur_gecko" -> add(out, Material.GUNPOWDER, 1, 2);
            case "cave_slime" -> add(out, Material.SLIME_BALL, 1, 3);
            case "drowned_ghost" -> { chance(out, Material.NAUTILUS_SHELL, 0.04); chance(out, Material.TRIDENT, 0.008); }
            case "abyss_fish" -> { add(out, Material.PRISMARINE_SHARD, 0, 2); chance(out, Material.PRISMARINE_CRYSTALS, 0.4); }
            case "sea_priest" -> { add(out, Material.PRISMARINE_SHARD, 2, 4); add(out, Material.WET_SPONGE, 1, 1); }
            case "trial_wind" -> add(out, Material.BREEZE_ROD, 1, 2);
            case "nether_flame" -> add(out, Material.BLAZE_ROD, 0, 1);
            case "wailing_soul" -> { add(out, Material.GHAST_TEAR, 0, 1); add(out, Material.GUNPOWDER, 0, 2); }
            case "slag" -> add(out, Material.MAGMA_CREAM, 0, 1);
            case "nether_jailer" -> { add(out, Material.BONE, 0, 2); add(out, Material.COAL, 0, 1); chance(out, Material.WITHER_SKELETON_SKULL, 0.025); }
            case "nether_boar" -> { add(out, Material.PORKCHOP, 2, 3); add(out, Material.LEATHER, 0, 1); }
            case "void_walker" -> add(out, Material.ENDER_PEARL, 0, 1);
            case "void_clam" -> chance(out, Material.SHULKER_SHELL, 0.5);
            default -> { }
        }
        return out;
    }

    private void add(List<ItemStack> out, Material m, int lo, int hi) {
        int n = lo + rng.nextInt(hi - lo + 1);
        if (n > 0) out.add(new ItemStack(m, n));
    }

    private void chance(List<ItemStack> out, Material m, double p) {
        if (rng.nextDouble() < p) out.add(new ItemStack(m));
    }

    // ------------------------------------------------------------ 工具

    private List<Player> near(Location c, double r) {
        List<Player> out = new ArrayList<>();
        for (Player p : c.getWorld().getPlayers()) {
            if (p.isDead() || p.getLocation().distanceSquared(c) > r * r) continue;
            if (p.getGameMode() == org.bukkit.GameMode.CREATIVE || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue;
            PlayerData d = plugin.data().get(p);
            if (d == null || d.spirit) continue;
            out.add(p);
        }
        return out;
    }

    private static double maxHp(LivingEntity k) {
        var mh = k.getAttribute(Attribute.MAX_HEALTH);
        return mh == null ? Math.max(1, k.getHealth()) : mh.getValue();
    }

    private static Vector flat(Vector v) {
        v.setY(0);
        return v.lengthSquared() < 1e-6 ? new Vector(1, 0, 0) : v.normalize();
    }

    private static Vector rotate(Vector v, double deg) {
        double r = Math.toRadians(deg), cs = Math.cos(r), sn = Math.sin(r);
        return new Vector(v.getX() * cs - v.getZ() * sn, 0, v.getX() * sn + v.getZ() * cs);
    }

    private static void face(LivingEntity k, Vector dir) {
        face(k, dir, 20);
    }

    /** 轉向出招方向，模型身體在 ticks 個 tick 內固定朝這邊（預警＋出招期間不跟著目標甩）。 */
    private static void face(LivingEntity k, Vector dir, int ticks) {
        Location l = k.getLocation();
        l.setDirection(dir);
        k.setRotation(l.getYaw(), 0);
        if (k instanceof Mob m) BossVisual.lockYaw(m, l.getYaw(), ticks);
    }

    private static Location ground(Location at) {
        World w = at.getWorld();
        int x = at.getBlockX(), z = at.getBlockZ();
        int y = Math.min(at.getBlockY() + 2, w.getMaxHeight() - 1);
        while (y > w.getMinHeight() && !w.getBlockAt(x, y - 1, z).getType().isSolid()) y--;
        return new Location(w, at.getX(), y, at.getZ());
    }

    private static boolean inCone(Location c, Vector dir, double r, double halfDeg, Location at) {
        Vector to = at.toVector().subtract(c.toVector()).setY(0);
        double d = to.length();
        if (d > r) return false;
        if (d < 0.8) return true;
        return to.normalize().dot(dir) >= Math.cos(Math.toRadians(halfDeg));
    }

    private static boolean inLine(Location c, Vector dir, double len, double width, Location at) {
        Vector to = at.toVector().subtract(c.toVector()).setY(0);
        double along = to.dot(dir);
        if (along < -0.5 || along > len) return false;
        double side = to.subtract(dir.clone().multiply(along)).length();
        return side <= width;
    }

    private static boolean behind(LivingEntity k, Player p) {
        Vector f = flat(k.getLocation().getDirection());
        Vector to = flat(p.getLocation().toVector().subtract(k.getLocation().toVector()));
        return f.dot(to) < -0.5;
    }

    private static boolean inFront(LivingEntity k, Player p) {
        Vector f = flat(k.getLocation().getDirection());
        Vector to = flat(p.getLocation().toVector().subtract(k.getLocation().toVector()));
        return f.dot(to) > 0.5;
    }

    /** 地面圈預警：跟首領同一套顏色（Warn，傷害紅、控制紫），填色長滿＝命中；施放者死掉就取消並收掉標示。 */
    private void warnCircle(LivingEntity owner, Location c, double r, Warn.Kind kind, int ticks, Runnable then) {
        Warn.Mark m = Warn.disc(plugin, kind, c, r, ticks);
        telegraph(owner, ticks, then, null, m);
    }

    /** 扇形預警：沒有扇形貼圖，用首領同色的粒子描出扇形（同 BossKit.cone）。 */
    private void warnCone(LivingEntity owner, Location c, Vector dir, double r, double halfDeg, Warn.Kind kind, int ticks, Runnable then) {
        Particle.DustOptions dust = new Particle.DustOptions(
                org.bukkit.Color.fromRGB(kind.color.red(), kind.color.green(), kind.color.blue()), 1.5f);
        double base = Math.atan2(dir.getZ(), dir.getX()), h = Math.toRadians(halfDeg);
        telegraph(owner, ticks, then, () -> {
            World w = c.getWorld();
            for (double d = 1; d <= r; d += 0.8) {
                for (int sgn = -1; sgn <= 1; sgn += 2) {
                    double ang = base + sgn * h;
                    w.spawnParticle(Particle.DUST, c.getX() + Math.cos(ang) * d, c.getY() + 0.15, c.getZ() + Math.sin(ang) * d, 1, 0, 0, 0, 0, dust);
                }
            }
            int n = (int) Math.max(8, r * halfDeg / 10);
            for (int i = 0; i <= n; i++) {
                double ang = base - h + 2 * h * i / n;
                w.spawnParticle(Particle.DUST, c.getX() + Math.cos(ang) * r, c.getY() + 0.15, c.getZ() + Math.sin(ang) * r, 1, 0, 0, 0, 0, dust);
            }
            for (double d = 2; d < r; d += 1.6) {
                for (double a = -halfDeg + 8; a <= halfDeg - 8; a += Math.max(10, halfDeg / 4)) {
                    double ang = base + Math.toRadians(a);
                    w.spawnParticle(Particle.DUST, c.getX() + Math.cos(ang) * d, c.getY() + 0.15, c.getZ() + Math.sin(ang) * d, 1, 0, 0, 0, 0, dust);
                }
            }
        }, null);
    }

    /** 直線預警：首領同色的長條，寬＝實際判定寬度（兩側各 width）。 */
    private void warnLine(LivingEntity owner, Location c, Vector dir, double len, double width, Warn.Kind kind, int ticks, Runnable then) {
        Location mid = c.clone().add(dir.clone().multiply(len / 2));
        float yaw = (float) Math.toDegrees(Math.atan2(-dir.getX(), dir.getZ()));
        Warn.Mark m = Warn.box(plugin, kind, mid, 2 * width, len, yaw, ticks);
        telegraph(owner, ticks, then, null, m);
    }

    private void telegraph(LivingEntity owner, int ticks, Runnable then, Runnable draw, Warn.Mark mark) {
        new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                if (!owner.isValid() || owner.isDead()) { cancel(); if (mark != null) mark.remove(); return; }
                if (t >= ticks) { cancel(); if (mark != null) mark.remove(); then.run(); return; }   // 時間到先收掉地面標示（12/13 修：原本沒收，標示永久留在地上）
                if (draw != null && t % 5 == 0) draw.run();
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 拋物：粒子從 a 飛到 b，花 ticks，到了才結算。 */
    private void lob(LivingEntity owner, Location a, Location b, Particle pt, int ticks, Consumer<Location> then) {
        new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                if (!owner.isValid()) { cancel(); return; }
                t++;
                double s = t / (double) ticks;
                Location l = a.clone().add(b.clone().subtract(a).toVector().multiply(s)).add(0, Math.sin(Math.PI * s) * 1.5, 0);
                l.getWorld().spawnParticle(pt, l, 4, 0.1, 0.1, 0.1, 0);
                if (t >= ticks) { cancel(); then.accept(b); }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 留在地上的區域（火地、電場、毒灘）：每 0.5 秒對站在裡面的人結算一次。 */
    private void lingering(Location c, double r, Particle pt, int seconds, Consumer<Player> each) {
        new BukkitRunnable() {
            int t = 0;
            @Override public void run() {
                if (t++ >= seconds * 2) { cancel(); return; }
                c.getWorld().spawnParticle(pt, c.clone().add(0, 0.2, 0), (int) (r * 8), r * 0.6, 0.1, r * 0.6, 0);
                for (Player p : near(c, r)) each.accept(p);
            }
        }.runTaskTimer(plugin, 0L, 10L);
    }
}
