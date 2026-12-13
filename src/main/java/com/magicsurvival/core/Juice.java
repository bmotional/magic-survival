package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeModifier;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 打擊手感（2026-12-13【草稿】，技能手感第三輪）。
 *
 * 12/13 使用者：「受傷式」的鏡頭歪斜像被怪打，第一人稱不要沒有原因的震動。所以不再晃鏡頭，改成：
 * 後座力 recoil：放招那一下，施放者揮手、身體被往後推一點（重招推多一點），前搖的緩速在放出時解除，視野回彈。
 * 地面震盪 groundJolt：招式砸到地面時，落點噴出真實地面的碎屑；站在附近地上的玩家與小怪依距離被往上震一下、
 * 腳下揚起碎屑、聽到一聲悶響（越近越強，太遠沒感覺，人在空中不受影響）。
 * 頓幀 hitstop：只用在單發重擊；同一隻怪 1 秒內只停一次；停 2～4 tick 後才把擊退放出去。
 * 命中音效：每個元素一種「打到了」的聲音，疊在怪物受傷聲上，每段傷害都響，聽得出段數。
 * config.yml 的 fx.recoil、fx.ground-jolt、fx.hitstop、fx.hit-sound 可整個關掉。
 */
public final class Juice {
    private Juice() {}

    /** 每位玩家最後一次被地面震盪的 tick（好幾個爆炸同時落地時不疊加）。 */
    private static final Map<UUID, Integer> LAST_JOLT = new HashMap<>();
    /** 每隻怪最後一次播命中音效的 tick（同一 tick 多段只響一次）。 */
    private static final Map<UUID, Integer> LAST_HIT_SOUND = new HashMap<>();
    /** 每隻怪最後一次頓幀的 tick（1 秒內只停一次，避免多段招把怪一直卡住）。 */
    private static final Map<UUID, Integer> LAST_HITSTOP = new HashMap<>();

    /**
     * 後座力：weight 0～1（輕招 0.15、一般 0.3～0.45、重招 0.6～0.8）。一定會揮手；0.15 以上把人往視線反方向推。
     */
    public static void recoil(MagicSurvivalPlugin plugin, Player p, double weight) {
        p.swingMainHand();
        if (!plugin.getConfig().getBoolean("fx.recoil", true) || weight < 0.15) return;
        Vector back = p.getLocation().getDirection().setY(0);
        if (back.lengthSquared() < 1e-4) return;
        double w = Math.min(1.2, weight);
        back.normalize().multiply(-(0.06 + 0.32 * w));
        Vector v = p.getVelocity();
        double y = p.isOnGround() ? Math.max(v.getY(), 0.04 * w) : v.getY();
        p.setVelocity(new Vector(v.getX() + back.getX(), y, v.getZ() + back.getZ()));
        if (w >= 0.4) p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_KNOCKBACK, SoundCategory.PLAYERS, (float) (0.2 + 0.4 * w), 0.6f);
    }

    /**
     * 地面震盪：招式砸在 center，radius 格內站在地上的玩家與小怪被往上震一下。strength：輕 0.35、中 0.6～0.8、重 1.4。
     */
    public static void groundJolt(MagicSurvivalPlugin plugin, Location center, double radius, double strength) {
        groundJolt(plugin, center, radius, strength, null);
    }

    /** 同上，except（通常是站在爆心的施放者）不被震。 */
    public static void groundJolt(MagicSurvivalPlugin plugin, Location center, double radius, double strength, Player except) {
        World w = center.getWorld();
        if (w == null || !plugin.getConfig().getBoolean("fx.ground-jolt", true)) return;
        BlockData ground = groundUnder(center);
        int n = (int) Math.min(70, 10 + strength * 30);
        w.spawnParticle(Particle.BLOCK, center.clone().add(0, 0.2, 0), n, radius * 0.22, 0.15, radius * 0.22, 0.2, ground);
        if (strength >= 0.6) w.spawnParticle(Particle.POOF, center.clone().add(0, 0.3, 0), (int) (6 + strength * 8), radius * 0.3, 0.1, radius * 0.3, 0.04);
        int now = Bukkit.getCurrentTick();
        for (Player p : w.getPlayers()) {
            if (p == except || p.getGameMode() == GameMode.SPECTATOR || p.isFlying() || !p.isOnGround()) continue;
            double d = p.getLocation().distance(center);
            if (d > radius) continue;
            double s = strength * (1.0 - d / radius);
            if (s < 0.12) continue;
            Integer last = LAST_JOLT.get(p.getUniqueId());
            if (last != null && now - last < 6) continue;
            LAST_JOLT.put(p.getUniqueId(), now);
            Location feet = p.getLocation();
            w.spawnParticle(Particle.BLOCK, feet.clone().add(0, 0.1, 0), (int) (4 + s * 10), 0.4, 0.05, 0.4, 0.15, groundUnder(feet));
            Vector v = p.getVelocity();
            p.setVelocity(new Vector(v.getX(), Math.max(v.getY(), Math.min(0.28, 0.08 + 0.18 * Math.min(s, 1.2))), v.getZ()));
            p.playSound(feet, Sound.BLOCK_DEEPSLATE_BREAK, SoundCategory.PLAYERS, (float) Math.min(1.0, 0.25 + 0.5 * s), 0.5f);
        }
        if (LAST_JOLT.size() > 200) LAST_JOLT.entrySet().removeIf(en -> now - en.getValue() > 40);
        // 範圍內沒被打到的小怪也會被震得跳一下（被打到的會吃頓幀，這一跳會被頓幀吃掉）
        for (org.bukkit.entity.Entity e : w.getNearbyEntities(center, radius * 0.7, 2.5, radius * 0.7)) {
            if (!(e instanceof LivingEntity le) || e instanceof Player || !le.isOnGround()) continue;
            if (e instanceof org.bukkit.entity.ArmorStand) continue;
            if (plugin.damage() != null && plugin.damage().bossTier(le) != null) continue;
            double d = e.getLocation().distance(center);
            double s = strength * (1.0 - d / radius);
            if (s < 0.2) continue;
            Vector v = le.getVelocity();
            le.setVelocity(new Vector(v.getX(), Math.max(v.getY(), Math.min(0.3, 0.1 + 0.2 * s)), v.getZ()));
        }
    }

    /** 落點底下的真實方塊（往下找 4 格；找不到就用泥土）。 */
    private static BlockData groundUnder(Location at) {
        Block b = at.getBlock();
        for (int i = 0; i < 5; i++) {
            if (b.getType().isSolid()) return b.getBlockData();
            b = b.getRelative(BlockFace.DOWN);
        }
        return Material.DIRT.createBlockData();
    }

    private static final NamespacedKey BOOST_KEY = new NamespacedKey("magicsurvival", "skill_boost");

    /**
     * 位移技能的速度加成（也讓視野跟著拉寬）：先維持 hold tick 的 peak，再用 decay tick 快速遞減到 0。
     * 用移速屬性做，不用藥水，這樣不會蓋掉玩家身上其他的速度效果。
     */
    public static void boost(MagicSurvivalPlugin plugin, Player p, double peak, int hold, int decay) {
        new org.bukkit.scheduler.BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || t > hold + decay) {
                    clearBoost(p);
                    cancel();
                    return;
                }
                double k = t <= hold ? 1.0 : 1.0 - (double) (t - hold) / decay;
                setBoost(p, peak * k * k);
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private static void setBoost(Player p, double amount) {
        var attr = p.getAttribute(Attribute.MOVEMENT_SPEED);
        if (attr == null) return;
        if (attr.getModifier(BOOST_KEY) != null) attr.removeModifier(BOOST_KEY);
        if (amount > 0.01) attr.addModifier(new AttributeModifier(BOOST_KEY, amount, AttributeModifier.Operation.ADD_SCALAR));
    }

    /** 拿掉位移加成（下線、重進時清掉殘留）。 */
    public static void clearBoost(Player p) {
        var attr = p.getAttribute(Attribute.MOVEMENT_SPEED);
        if (attr != null && attr.getModifier(BOOST_KEY) != null) attr.removeModifier(BOOST_KEY);
    }

    /**
     * 命中音效：疊在怪物受傷聲上的「技能打到了」聲音。每個元素一種：
     * 火＝悶燒爆裂、冰＝碎冰、雷＝電擊爆響、地＝岩石重擊、毒＝濕黏腐蝕、召喚＝魔法撕咬。爆擊多一聲重擊。
     */
    private static int SOUND_TICK = -1, SOUNDS_THIS_TICK = 0;

    public static void hitSound(MagicSurvivalPlugin plugin, LivingEntity e, String el, boolean crit) {
        if (!plugin.getConfig().getBoolean("fx.hit-sound", true) || !e.isValid()) return;
        int now = Bukkit.getCurrentTick();
        Integer last = LAST_HIT_SOUND.get(e.getUniqueId());
        if (last != null && last == now) return;
        if (SOUND_TICK != now) { SOUND_TICK = now; SOUNDS_THIS_TICK = 0; }
        if (++SOUNDS_THIS_TICK > 8) return;                   // 同一刻打中一大群時不要炸耳朵
        LAST_HIT_SOUND.put(e.getUniqueId(), now);
        if (LAST_HIT_SOUND.size() > 2000) LAST_HIT_SOUND.entrySet().removeIf(en -> now - en.getValue() > 40);
        World w = e.getWorld();
        Location at = e.getLocation().add(0, e.getHeight() * 0.5, 0);
        float j = 0.9f + (float) Math.random() * 0.2f;        // 每段音高微微不同，連段聽得出是好幾下
        switch (el) {
            case "fire" -> {
                w.playSound(at, Sound.ENTITY_BLAZE_HURT, SoundCategory.PLAYERS, 0.35f, 1.5f * j);
                w.playSound(at, Sound.BLOCK_FIRE_EXTINGUISH, SoundCategory.PLAYERS, 0.25f, 1.3f * j);
            }
            case "ice" -> {
                w.playSound(at, Sound.BLOCK_GLASS_BREAK, SoundCategory.PLAYERS, 0.45f, 1.5f * j);
                w.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_HIT, SoundCategory.PLAYERS, 0.8f, 0.9f * j);
            }
            case "lightning" -> {
                w.playSound(at, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, SoundCategory.PLAYERS, 0.35f, 1.7f * j);
                w.playSound(at, Sound.BLOCK_AMETHYST_CLUSTER_BREAK, SoundCategory.PLAYERS, 0.6f, 1.6f * j);
            }
            case "earth" -> {
                w.playSound(at, Sound.BLOCK_BASALT_BREAK, SoundCategory.PLAYERS, 0.8f, 0.7f * j);
                w.playSound(at, Sound.ENTITY_IRON_GOLEM_HURT, SoundCategory.PLAYERS, 0.25f, 1.4f * j);
            }
            case "poison" -> {
                w.playSound(at, Sound.ENTITY_SLIME_SQUISH_SMALL, SoundCategory.PLAYERS, 0.6f, 0.8f * j);
                w.playSound(at, Sound.BLOCK_HONEY_BLOCK_STEP, SoundCategory.PLAYERS, 0.5f, 0.7f * j);
            }
            case "wind" -> {
                w.playSound(at, Sound.ENTITY_BREEZE_HURT, SoundCategory.PLAYERS, 0.4f, 1.3f * j);
                w.playSound(at, Sound.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, 0.45f, 1.2f * j);
            }
            case "summon" -> w.playSound(at, Sound.ENTITY_EVOKER_FANGS_ATTACK, SoundCategory.PLAYERS, 0.35f, 1.5f * j);
            default -> w.playSound(at, Sound.ENTITY_PLAYER_ATTACK_STRONG, SoundCategory.PLAYERS, 0.5f, j);
        }
        HitMaterial.play(plugin, e, at, j, crit);             // 第 4 層：身體材質聲（同一刻）
        if (crit) w.playSound(at, Sound.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 0.8f, 0.85f * j);
    }

    /**
     * 頓幀：一般怪物停 ticks 個 tick，之後才被擊退（首領、玩家不停）。只給單發重擊用；同一隻怪 1 秒內只停一次。
     * 要在套完擊退之後呼叫：這裡先把速度收起來，停完再還給牠。
     */
    public static void hitstop(MagicSurvivalPlugin plugin, LivingEntity e, int ticks) {
        if (!plugin.getConfig().getBoolean("fx.hitstop", true)) return;
        if (e instanceof Player || !e.isValid()) return;
        if (plugin.damage() != null && plugin.damage().bossTier(e) != null) return;
        int now = Bukkit.getCurrentTick();
        Integer last = LAST_HITSTOP.get(e.getUniqueId());
        if (last != null && now - last < 20) return;
        LAST_HITSTOP.put(e.getUniqueId(), now);
        if (LAST_HITSTOP.size() > 2000) LAST_HITSTOP.entrySet().removeIf(en -> now - en.getValue() > 40);
        Vector held = e.getVelocity().clone();
        e.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 9, false, false, false));
        e.setVelocity(new Vector(0, Math.min(0, held.getY()), 0));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!e.isValid()) return;
            Vector v = e.getVelocity();
            e.setVelocity(new Vector(v.getX() + held.getX(), Math.max(v.getY(), held.getY()), v.getZ() + held.getZ()));
        }, ticks);
    }
}
