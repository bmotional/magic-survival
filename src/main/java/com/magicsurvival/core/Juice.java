package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import io.papermc.paper.entity.LookAnchor;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 打擊手感（2026-12-13【草稿】，技能手感改版，先用在火系樣品）：畫面震動與頓幀。
 *
 * 畫面震動：伺服器送「看向某一點」讓視角微微抖幾下（不移動位置），強度依距離衰減，越抖越小、最後回到原本方向。
 * 頓幀：命中的一般怪物定住幾個 tick，讓「打中」那一下看得清楚（首領與玩家不定）。
 * config.yml 的 fx.shake、fx.hitstop 可整個關掉。
 */
public final class Juice {
    private Juice() {}

    /** 震動的抖動順序（乘上強度，單位：度）：越來越小，最後一格回到 0。 */
    private static final double[] YAW = {1.0, -0.85, 0.6, -0.4, 0.2, -0.08, 0.0};
    private static final double[] PITCH = {-0.7, 0.75, -0.5, 0.3, -0.15, 0.05, 0.0};
    /** 正在震的玩家（同時被兩個爆炸震到時，取強的那個重來，不疊加）。 */
    private static final Map<UUID, Shake> SHAKING = new HashMap<>();

    private record Shake(BukkitRunnable task, double strength) {}

    /**
     * 以 center 為中心震動 radius 格內的玩家。strength＝最大抖動角度（度）：
     * 輕 0.5（爆焰）、中 0.9（火柱）、重 1.6（隕石）。
     */
    public static void shake(MagicSurvivalPlugin plugin, Location center, double radius, double strength) {
        if (!plugin.getConfig().getBoolean("fx.shake", true) || center.getWorld() == null) return;
        for (Player p : center.getWorld().getPlayers()) {
            if (p.getGameMode() == GameMode.SPECTATOR) continue;
            double d = p.getLocation().distance(center);
            if (d > radius) continue;
            double s = strength * (1.0 - 0.7 * d / radius);
            shake(plugin, p, s);
        }
    }

    /** 只震一位玩家。 */
    public static void shake(MagicSurvivalPlugin plugin, Player p, double strength) {
        if (!plugin.getConfig().getBoolean("fx.shake", true) || strength < 0.05) return;
        Shake old = SHAKING.get(p.getUniqueId());
        if (old != null) {
            if (old.strength() >= strength) return;
            old.task().cancel();
        }
        BukkitRunnable task = new BukkitRunnable() {
            int i = 0;
            double lastYaw = 0, lastPitch = 0;

            @Override
            public void run() {
                if (!p.isOnline() || i >= YAW.length) {
                    SHAKING.remove(p.getUniqueId());
                    cancel();
                    return;
                }
                // 以「玩家現在的方向扣掉上一次加的偏移」為基準，滑鼠在震動中的移動不會被吃掉
                Location now = p.getLocation();
                double yaw = now.getYaw() - lastYaw + YAW[i] * strength;
                double pitch = clampPitch(now.getPitch() - lastPitch + PITCH[i] * strength);
                lastYaw = YAW[i] * strength;
                lastPitch = PITCH[i] * strength;
                Location eye = p.getEyeLocation();
                Vector dir = direction(yaw, pitch).multiply(10);
                p.lookAt(eye.getX() + dir.getX(), eye.getY() + dir.getY(), eye.getZ() + dir.getZ(), LookAnchor.EYES);
                i++;
            }

            @Override
            public synchronized void cancel() throws IllegalStateException {
                super.cancel();
                Shake s = SHAKING.get(p.getUniqueId());
                if (s != null && s.task() == this) SHAKING.remove(p.getUniqueId());
            }
        };
        SHAKING.put(p.getUniqueId(), new Shake(task, strength));
        task.runTaskTimer(plugin, 0L, 1L);
    }

    private static double clampPitch(double p) {
        return Math.max(-89.5, Math.min(89.5, p));
    }

    private static Vector direction(double yaw, double pitch) {
        double y = Math.toRadians(yaw), x = Math.toRadians(pitch);
        double xz = Math.cos(x);
        return new Vector(-xz * Math.sin(y), -Math.sin(x), xz * Math.cos(y));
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
