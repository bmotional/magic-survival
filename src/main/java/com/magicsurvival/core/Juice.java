package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 打擊手感（2026-12-13【草稿】，技能手感改版）：畫面震動、頓幀、命中音效。
 *
 * 畫面震動：用「受傷時鏡頭歪一下」的動畫（不轉玩家的視角、不鎖滑鼠），強的招連續晃 2～3 下，往爆炸那一側歪。
 * （12/13 實測：舊版用轉視角做震動，會讓視角像被鎖住，已改掉。）
 * 頓幀：命中的一般怪物定住幾個 tick，讓「打中」那一下看得清楚（首領與玩家不定）。
 * 命中音效：每個元素一種「打到了」的聲音，疊在怪物受傷聲上，每段傷害都響，聽得出段數。
 * config.yml 的 fx.shake、fx.hitstop、fx.hit-sound 可整個關掉。
 */
public final class Juice {
    private Juice() {}

    /** 正在震的玩家：最後一次晃動的 tick（同時被好幾個爆炸震到時不疊加）。 */
    private static final Map<UUID, Integer> SHAKE_UNTIL = new HashMap<>();
    /** 每隻怪最後一次播命中音效的 tick（同一 tick 多段只響一次）。 */
    private static final Map<UUID, Integer> LAST_HIT_SOUND = new HashMap<>();

    /**
     * 以 center 為中心震動 radius 格內的玩家。strength：輕 0.5 以下晃 1 下、中 0.9 晃 2 下、重 1.6 晃 3 下。
     */
    public static void shake(MagicSurvivalPlugin plugin, Location center, double radius, double strength) {
        if (!plugin.getConfig().getBoolean("fx.shake", true) || center.getWorld() == null) return;
        for (Player p : center.getWorld().getPlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR) continue;
            double d = p.getLocation().distance(center);
            if (d > radius) continue;
            double s = strength * (1.0 - 0.7 * d / radius);
            shake(plugin, p, s, yawFrom(p, center));
        }
    }

    /** 只震一位玩家（方向隨機）。 */
    public static void shake(MagicSurvivalPlugin plugin, Player p, double strength) {
        shake(plugin, p, strength, (float) (Math.random() * 360));
    }

    private static void shake(MagicSurvivalPlugin plugin, Player p, double strength, float yaw) {
        if (!plugin.getConfig().getBoolean("fx.shake", true) || strength < 0.15) return;
        int times = strength < 0.45 ? 1 : strength < 1.1 ? 2 : 3;
        int now = Bukkit.getCurrentTick();
        Integer busy = SHAKE_UNTIL.get(p.getUniqueId());
        if (busy != null && busy >= now) return;
        SHAKE_UNTIL.put(p.getUniqueId(), now + (times - 1) * 3 + 2);
        for (int i = 0; i < times; i++) {
            final float y = yaw + (i % 2 == 0 ? 0 : 180);       // 左右交替歪，像被震了好幾下
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (p.isOnline() && !p.isDead()) p.sendHurtAnimation(y);
            }, Math.max(0, i * 3L));
        }
    }

    /** 爆炸點相對玩家面向的方位（受傷動畫往那一側歪）。 */
    private static float yawFrom(Player p, Location center) {
        Location me = p.getLocation();
        double dx = center.getX() - me.getX(), dz = center.getZ() - me.getZ();
        if (dx * dx + dz * dz < 0.01) return (float) (Math.random() * 360);
        double world = Math.toDegrees(Math.atan2(-dx, dz));
        return (float) (world - me.getYaw());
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
        if (crit) w.playSound(at, Sound.ENTITY_PLAYER_ATTACK_CRIT, SoundCategory.PLAYERS, 0.8f, 0.85f * j);
    }

    /** 頓幀：一般怪物定住 ticks 個 tick（首領、玩家不定）。 */
    public static void hitstop(MagicSurvivalPlugin plugin, LivingEntity e, int ticks) {
        if (!plugin.getConfig().getBoolean("fx.hitstop", true)) return;
        if (e instanceof Player || !e.isValid()) return;
        if (plugin.damage() != null && plugin.damage().bossTier(e) != null) return;
        e.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 9, false, false, false));
        e.setVelocity(new Vector(0, Math.min(0, e.getVelocity().getY()), 0));
    }
}
