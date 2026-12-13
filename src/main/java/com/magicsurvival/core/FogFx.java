package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/**
 * 場地特效（材質包模型）：取代原版藥水漩渦粒子。目前只有毒霧樣品（2026-12-13【草稿】，等實測）。
 *
 * 毒霧＝貼地兩層慢慢反向旋轉的霧毯＋一團團往上翻滾、變大、轉動、最後淡掉的霧團（永遠面向鏡頭）。
 * 只是視覺：範圍、傷害、機制都在呼叫端，這裡不碰。
 *
 * 效能：全伺服器同時存在的霧實體有上限（CAP），超過就先不補新的霧團（霧毯照放，範圍看得出來）；
 * 霧團只在出生、消散兩個時間點更新，中間的移動、變大、轉動都交給客戶端內插，伺服器不必每 tick 送封包。
 */
public final class FogFx {
    private FogFx() {}

    /** 全伺服器同時存在的霧實體上限（約 8～10 朵毒雲同時開）。 */
    private static final int CAP = 200;
    /** 霧團壽命（tick）。 */
    private static final int PUFF_LIFE = 34;
    private static final Set<ItemDisplay> LIVE = new HashSet<>();
    private static final Random RNG = new Random();

    // ------------------------------------------------------------------ 對外

    /**
     * 持續的毒雲：center 為地面中心、radius 為半徑（格）、ticks 為持續時間。
     * 霧毯一出現就鋪滿範圍；霧團隨機在範圍內冒出、翻滾上升後淡掉。
     */
    public static void poisonCloud(MagicSurvivalPlugin plugin, Location center, double radius, int ticks) {
        World w = center.getWorld();
        if (w == null) return;
        Location c = center.clone();
        double r = Math.max(1.0, radius);
        ItemDisplay low = carpet(c.clone().add(0, 0.10, 0), r * 2.10, 0f);
        ItemDisplay high = carpet(c.clone().add(0, 0.42, 0), r * 1.70, 1.3f);
        // 同時存在的霧團數：範圍越大越多（半徑 3 約 8 團，半徑 4.5 約 18 團）
        int alive = (int) Math.max(6, Math.min(20, r * r * 0.9));
        double perTick = alive / (double) PUFF_LIFE;
        // 一開始先冒一批，免得前半秒只有地毯
        for (int i = 0; i < alive / 2; i++) puff(plugin, randomIn(c, r * 0.85), 0.9 + RNG.nextDouble() * 0.5, PUFF_LIFE - 6);

        new BukkitRunnable() {
            int t = 0;
            double owed = 0;
            float spinLow = 0f, spinHigh = 1.3f;

            @Override
            public void run() {
                if (t >= ticks) {
                    fadeOut(plugin, low, r * 2.20, spinLow + 0.4f);
                    fadeOut(plugin, high, r * 1.85, spinHigh - 0.5f);
                    cancel();
                    return;
                }
                if (t % 20 == 0) {                                   // 霧毯：每秒轉一段、輕微呼吸
                    spinLow += 0.55f;
                    spinHigh -= 0.75f;
                    double breathe = (t / 20) % 2 == 0 ? 1.04 : 0.97;
                    flat(low, r * 2.10 * breathe, spinLow, 20);
                    flat(high, r * 1.70 / breathe, spinHigh, 20);
                }
                if (t % 4 == 0 && t < ticks - 12) {                  // 霧團：每 4 tick 補一次，快結束時不補
                    owed += perTick * 4;
                    while (owed >= 1) {
                        owed -= 1;
                        if (LIVE.size() >= CAP) { owed = 0; break; }
                        puff(plugin, randomIn(c, r * 0.85), 0.9 + RNG.nextDouble() * 0.6, PUFF_LIFE);
                    }
                }
                t++;
            }
        }.runTaskTimer(plugin, 2L, 1L);
    }

    /**
     * 一次性的毒霧爆開（腐蝕、瘟疫、毒彈命中）：霧團從中心往外噴、變大、淡掉，約 1 秒。
     * onGround＝貼地時另外鋪一圈很快散開的霧毯（在半空中爆開就不鋪）。
     */
    public static void poisonBurst(MagicSurvivalPlugin plugin, Location center, double radius, boolean onGround) {
        World w = center.getWorld();
        if (w == null) return;
        double r = Math.max(0.8, radius);
        int n = (int) Math.max(5, Math.min(10, r * 2.6));
        if (LIVE.size() + n > CAP + 40) n = Math.max(2, CAP + 40 - LIVE.size());
        double base = RNG.nextDouble() * Math.PI * 2;
        for (int i = 0; i < n; i++) {
            double ang = base + i * Math.PI * 2 / n + (RNG.nextDouble() - 0.5) * 0.6;
            double d = r * (0.55 + RNG.nextDouble() * 0.3);
            Location from = center.clone().add(Math.cos(ang) * 0.3, onGround ? 0.35 : 0, Math.sin(ang) * 0.3);
            Location to = center.clone().add(Math.cos(ang) * d, (onGround ? 0.6 : 0) + (RNG.nextDouble() - 0.3) * 0.6, Math.sin(ang) * d);
            burstPuff(plugin, from, to, 0.6 + r * 0.25);
        }
        if (onGround && LIVE.size() < CAP + 40) {
            ItemDisplay splash = carpet(center.clone().add(0, 0.12, 0), r * 0.5, RNG.nextFloat() * 6f);
            Bukkit.getScheduler().runTaskLater(plugin, () -> flat(splash, r * 2.1, 1.2f, 7), 2L);
            Bukkit.getScheduler().runTaskLater(plugin, () -> fadeOut(plugin, splash, r * 2.3, 1.8f), 10L);
        }
    }

    /** 伺服器關閉時清掉所有還在場上的霧。 */
    public static void clearAll() {
        for (ItemDisplay d : LIVE) if (d.isValid()) d.remove();
        LIVE.clear();
    }

    // ------------------------------------------------------------------ 零件

    private static ItemStack stack(String model) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("magicsurvival", model));
        it.setItemMeta(m);
        return it;
    }

    private static Location randomIn(Location c, double r) {
        double ang = RNG.nextDouble() * Math.PI * 2, d = Math.sqrt(RNG.nextDouble()) * r;
        return c.clone().add(Math.cos(ang) * d, 0.15 + RNG.nextDouble() * 0.35, Math.sin(ang) * d);
    }

    private static ItemDisplay spawn(Location at, String model, Display.Billboard bb, Transformation tf) {
        Location l = at.clone();
        l.setYaw(0);
        l.setPitch(0);
        ItemDisplay e = l.getWorld().spawn(l, ItemDisplay.class, d -> {
            d.setItemStack(stack(model));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setBillboard(bb);
            d.setBrightness(new Display.Brightness(12, 12));     // 微微發光，暗處也看得出是毒
            d.setTransformation(tf);
            d.setViewRange(1.0f);
            d.setShadowRadius(0f);
            d.setPersistent(false);
        });
        LIVE.add(e);
        return e;
    }

    private static void kill(ItemDisplay d) {
        if (d == null) return;
        LIVE.remove(d);
        if (d.isValid()) d.remove();
    }

    // ---- 霧毯（平放、繞垂直軸轉）

    private static Transformation flatTf(double size, float spin) {
        Quaternionf rot = new Quaternionf().rotateY(spin).rotateX((float) Math.toRadians(-90));
        return new Transformation(new Vector3f(), rot, new Vector3f((float) size, (float) size, 1f), new Quaternionf());
    }

    private static ItemDisplay carpet(Location at, double size, float spin) {
        return spawn(at, "fog_poison_carpet1", Display.Billboard.FIXED, flatTf(size * 0.35, spin));
    }

    private static void flat(ItemDisplay d, double size, float spin, int ticks) {
        if (d == null || !d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(flatTf(size, spin));
    }

    private static void fadeOut(MagicSurvivalPlugin plugin, ItemDisplay d, double size, float spin) {
        if (d == null || !d.isValid()) { kill(d); return; }
        d.setItemStack(stack("fog_poison_carpet2"));
        flat(d, size, spin, 12);
        Bukkit.getScheduler().runTaskLater(plugin, () -> kill(d), 12L);
    }

    // ---- 霧團（面向鏡頭；位移用傳送內插，大小與自轉用變形內插）

    private static Transformation puffTf(double size, float roll) {
        return new Transformation(new Vector3f(), new Quaternionf().rotateZ(roll),
                new Vector3f((float) size, (float) size, 1f), new Quaternionf());
    }

    /** 冒出來 → 往上飄 0.6 格、變大、慢慢轉 → 分兩段淡掉 → 移除。 */
    private static void puff(MagicSurvivalPlugin plugin, Location at, double size, int life) {
        String shape = RNG.nextBoolean() ? "a" : "b";
        float roll = RNG.nextFloat() * 6.28f;
        float turn = (RNG.nextBoolean() ? 1 : -1) * (0.5f + RNG.nextFloat() * 0.6f);
        ItemDisplay d = spawn(at, "fog_poison_puff" + shape + "1", Display.Billboard.CENTER, puffTf(size * 0.45, roll));
        d.setTeleportDuration(Math.min(59, life - 2));
        Location up = at.clone().add((RNG.nextDouble() - 0.5) * 0.5, 0.45 + RNG.nextDouble() * 0.35, (RNG.nextDouble() - 0.5) * 0.5);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!d.isValid()) { kill(d); return; }
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(life - 2);
            d.setTransformation(puffTf(size * 1.6, roll + turn));
            d.teleport(up);
        }, 2L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (d.isValid()) d.setItemStack(stack("fog_poison_puff" + shape + "2")); }, life * 55L / 100);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (d.isValid()) d.setItemStack(stack("fog_poison_puff" + shape + "3")); }, life * 80L / 100);
        Bukkit.getScheduler().runTaskLater(plugin, () -> kill(d), life);
    }

    /** 爆開用：從 from 噴到 to，同時變大、淡掉，約 18 tick。 */
    private static void burstPuff(MagicSurvivalPlugin plugin, Location from, Location to, double size) {
        String shape = RNG.nextBoolean() ? "a" : "b";
        float roll = RNG.nextFloat() * 6.28f;
        int life = 18;
        ItemDisplay d = spawn(from, "fog_poison_puff" + shape + "1", Display.Billboard.CENTER, puffTf(size * 0.4, roll));
        d.setTeleportDuration(8);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!d.isValid()) { kill(d); return; }
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(life - 2);
            d.setTransformation(puffTf(size * 1.5, roll + 0.8f));
            d.teleport(to);
        }, 2L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (d.isValid()) d.setItemStack(stack("fog_poison_puff" + shape + "2")); }, 9L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (d.isValid()) d.setItemStack(stack("fog_poison_puff" + shape + "3")); }, 14L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> kill(d), life);
    }
}
