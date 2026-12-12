package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 玩家狀態：暈眩（不能移動、跳躍、施放技能）。
 * 暈眩結束後有短暫免疫，避免被連續控到死；撞牆判定給「擊退」類技能用。
 */
public final class Status {
    private Status() {}

    private static final Map<UUID, Long> STUN_UNTIL = new HashMap<>();
    private static final Map<UUID, Long> IMMUNE_UNTIL = new HashMap<>();
    /** 暈眩結束後的免疫時間（毫秒）。 */
    public static final long IMMUNE_MS = 3000;

    public static boolean isStunned(Player p) {
        Long u = STUN_UNTIL.get(p.getUniqueId());
        return u != null && u > System.currentTimeMillis();
    }

    /** 暈眩 ticks 個 tick；免疫中或已暈眩（更長者優先）回傳 false。 */
    public static boolean stun(MagicSurvivalPlugin plugin, Player p, int ticks, String reason) {
        return hold(plugin, p, ticks, "§e§l暈眩！", reason);
    }

    // ---- 沉默與易傷（首領招式用；不存檔） ----
    private static final Map<UUID, Long> SILENT_UNTIL = new HashMap<>();
    private static final Map<UUID, double[]> VULN = new HashMap<>();

    /** 沉默：可以平 A，不能施放技能。 */
    public static void silence(Player p, int ticks) {
        long until = System.currentTimeMillis() + ticks * 50L;
        SILENT_UNTIL.merge(p.getUniqueId(), until, Math::max);
        p.sendTitle("§5§l沉默", "§7只能平 A，暫時不能施放技能", 0, Math.min(ticks, 30), 6);
    }

    public static boolean isSilenced(Player p) {
        Long u = SILENT_UNTIL.get(p.getUniqueId());
        return u != null && u > System.currentTimeMillis();
    }

    /** 易傷：ms 毫秒內受到的傷害 ×mult（取較高者）。 */
    public static void vulnerable(Player p, long ms, double mult) {
        long until = System.currentTimeMillis() + ms;
        double[] cur = VULN.get(p.getUniqueId());
        if (cur == null || cur[1] < System.currentTimeMillis() || cur[0] <= mult) VULN.put(p.getUniqueId(), new double[]{mult, until});
    }

    public static double takenMult(Player p) {
        double[] v = VULN.get(p.getUniqueId());
        return v != null && v[1] > System.currentTimeMillis() ? v[0] : 1.0;
    }

    /** 離開副本：解除定身狀態與之後的免疫時間（藥水由 InstanceGuard 一起清）。 */
    public static void releaseHold(Player p) {
        STUN_UNTIL.remove(p.getUniqueId());
        IMMUNE_UNTIL.remove(p.getUniqueId());
    }

    /** 清除首領戰附加的沉默與易傷（首領死亡、離開副本時）。 */
    public static void clearBossEffects(Player p) {
        SILENT_UNTIL.remove(p.getUniqueId());
        VULN.remove(p.getUniqueId());
    }

    /** 定身類控制（暈眩、凍結、石化），共用 3 秒免疫窗；title 是畫面中央的大字。 */
    public static boolean hold(MagicSurvivalPlugin plugin, Player p, int ticks, String title, String reason) {
        long now = System.currentTimeMillis();
        UUID id = p.getUniqueId();
        Long imm = IMMUNE_UNTIL.get(id);
        if (imm != null && imm > now && !isStunned(p)) return false;
        long until = now + ticks * 50L;
        Long cur = STUN_UNTIL.get(id);
        if (cur != null && cur > until) return false;
        boolean fresh = cur == null || cur <= now;
        STUN_UNTIL.put(id, until);
        IMMUNE_UNTIL.put(id, until + IMMUNE_MS);
        apply(p, ticks + 4);
        p.sendTitle(title, "§7" + reason, 0, Math.min(ticks, 30), 6);
        if (fresh) {
            new BukkitRunnable() {
                int k = 0;

                @Override
                public void run() {
                    if (!p.isOnline() || p.isDead() || !isStunned(p)) {
                        clear(p);
                        cancel();
                        return;
                    }
                    if (k++ % 3 == 0) {
                        Location h = p.getLocation().add(0, 2.2, 0);
                        for (int i = 0; i < 4; i++) {
                            double a = (k * 0.5) + i * Math.PI / 2;
                            p.getWorld().spawnParticle(Particle.CRIT, h.getX() + Math.cos(a) * 0.4, h.getY(), h.getZ() + Math.sin(a) * 0.4, 1, 0, 0, 0, 0);
                        }
                    }
                    long left = STUN_UNTIL.getOrDefault(p.getUniqueId(), 0L) - System.currentTimeMillis();
                    p.sendActionBar(Component.text((title.contains("暈眩") ? "暈眩中 " : "無法動彈 ") + String.format("%.1f", Math.max(0, left) / 1000.0) + " 秒", NamedTextColor.YELLOW));
                    apply(p, 6);       // 持續補上，免得延長暈眩時效果先到期
                }
            }.runTaskTimer(plugin, 1L, 1L);
        }
        return true;
    }

    private static void apply(Player p, int ticks) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, 6, false, false, false));
        p.addPotionEffect(new PotionEffect(PotionEffectType.JUMP_BOOST, ticks, 128, false, false, false));
    }

    public static void clear(Player p) {
        STUN_UNTIL.remove(p.getUniqueId());
        p.removePotionEffect(PotionEffectType.SLOWNESS);
        p.removePotionEffect(PotionEffectType.JUMP_BOOST);
    }

    /**
     * 擊退撞牆判定：接下來 maxTicks 內，玩家沿 dir 前進時若前方是實心方塊（牆、柱），執行 onWall（只會一次）。
     */
    public static void watchWall(MagicSurvivalPlugin plugin, Player p, Vector dir, int maxTicks, Runnable onWall) {
        Vector d = dir.clone().setY(0);
        if (d.lengthSquared() < 1e-6) return;
        d.normalize();
        new BukkitRunnable() {
            int k = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || k++ > maxTicks) {
                    cancel();
                    return;
                }
                Location l = p.getLocation();
                for (double h : new double[]{0.3, 1.3}) {
                    Block b = l.clone().add(d.getX() * 0.7, h, d.getZ() * 0.7).getBlock();
                    if (b.getType().isSolid()) {
                        onWall.run();
                        cancel();
                        return;
                    }
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }
}
