package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/**
 * 火系技能的實體外觀（材質包模型，2026-12-13【草稿】，技能手感改版的火系樣品，等實測）。
 *
 * 規則：每個技能都要有「看得到邊界的實體」。衝擊波環的外緣＝傷害範圍邊緣；焦痕的大小＝傷害範圍，留幾秒再淡掉。
 * 不破壞方塊：碎石是一次性的方塊外觀顯示物件，飛一下就縮小消失。
 * 只是視覺：範圍、傷害、機制都在呼叫端。全伺服器同時存在的物件有上限（CAP），超過就先不放次要的（碎石、焦痕）。
 */
public final class FireFx {
    private FireFx() {}

    private static final int CAP = 220;
    private static final Set<Display> LIVE = new HashSet<>();
    private static final Random RNG = new Random();

    // ------------------------------------------------------------------ 對外

    /** 命中閃光（面向鏡頭，2～3 tick）。size＝直徑（格）。 */
    public static void flash(MagicSurvivalPlugin plugin, Location at, double size) {
        if (LIVE.size() >= CAP + 30) return;
        float roll = RNG.nextFloat() * 6.28f;
        ItemDisplay d = item(at, "fx_fire_flash", Display.Billboard.CENTER, billboardTf(size * 0.45, roll));
        later(plugin, 1, () -> {
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(2);
            d.setTransformation(billboardTf(size, roll + 0.3f));
        });
        later(plugin, 4, () -> kill(d));
    }

    /** 地面衝擊波環：從中心擴到 radius（外緣＝範圍邊緣）後停住、淡掉。grow＝擴散時間（tick）。 */
    public static void ring(MagicSurvivalPlugin plugin, Location center, double radius, int grow) {
        if (LIVE.size() >= CAP + 30) return;
        float spin = RNG.nextFloat() * 6.28f;
        Location at = ground(center, 0.07);
        ItemDisplay d = item(at, "fx_fire_ring1", Display.Billboard.FIXED, flatTf(radius * 0.4, spin));
        later(plugin, 1, () -> flat(d, radius * 2, spin + 0.25f, Math.max(1, grow)));
        later(plugin, grow + 3, () -> setModel(d, "fx_fire_ring2"));
        later(plugin, grow + 6, () -> setModel(d, "fx_fire_ring3"));
        later(plugin, grow + 9, () -> kill(d));
    }

    /** 地面焦痕：大小＝範圍，留 life tick，最後 1 秒分兩段淡掉。 */
    public static void scorch(MagicSurvivalPlugin plugin, Location center, double radius, int life) {
        if (LIVE.size() >= CAP) return;
        float spin = RNG.nextFloat() * 6.28f;
        Location at = ground(center, 0.035 + RNG.nextDouble() * 0.01);       // 高度微微錯開，疊在一起時不會閃
        ItemDisplay d = item(at, "fx_fire_scorch1", Display.Billboard.FIXED, flatTf(radius * 1.7, spin));
        later(plugin, 1, () -> flat(d, radius * 2.3, spin, 3));     // 貼圖焦黑邊緣在 86%，放大到剛好蓋滿範圍
        later(plugin, life - 20, () -> setModel(d, "fx_fire_scorch2"));
        later(plugin, life - 10, () -> setModel(d, "fx_fire_scorch3"));
        later(plugin, life, () -> kill(d));
    }

    /** 火柱：從地面竄起（寬＝範圍直徑），維持 hold tick 後變細、消失。 */
    public static void column(MagicSurvivalPlugin plugin, Location center, double radius, double height, int hold) {
        if (LIVE.size() >= CAP + 30) return;
        Location base = ground(center, 0);
        double w = radius * 2;
        ItemDisplay d = item(base, "fx_fire_column", Display.Billboard.FIXED, columnTf(w * 0.7, 0.2, 0f));
        later(plugin, 1, () -> column(d, w, height, 0.6f, 3));
        later(plugin, 4 + hold, () -> column(d, w * 0.25, height * 1.15, 1.2f, 6));
        later(plugin, 11 + hold, () -> kill(d));
    }

    /** 地面燃燒的火焰（火焰衝刺軌跡）：size＝直徑，留 life tick。 */
    public static ItemDisplay patch(MagicSurvivalPlugin plugin, Location center, double size, int life) {
        if (LIVE.size() >= CAP) return null;
        float spin = RNG.nextFloat() * 6.28f;
        ItemDisplay d = item(ground(center, 0.06 + RNG.nextDouble() * 0.01), "fx_fire_patch", Display.Billboard.FIXED, flatTf(size * 0.3, spin));
        later(plugin, 1, () -> flat(d, size, spin + 0.2f, 3));
        later(plugin, life - 6, () -> flat(d, size * 0.4, spin + 0.6f, 6));
        later(plugin, life, () -> kill(d));
        return d;
    }

    /** 火球本體（跟著投射物移動用）：面向鏡頭。 */
    public static ItemDisplay orb(Location at, double size) {
        if (LIVE.size() >= CAP + 30) return null;
        ItemDisplay d = item(at, "fx_fire_orb", Display.Billboard.CENTER, billboardTf(size, RNG.nextFloat() * 6.28f));
        d.setTeleportDuration(1);
        return d;
    }

    /** 讓火球本體跟到新位置，順便慢慢自轉。 */
    public static void follow(ItemDisplay d, Location at, double size, float roll) {
        if (d == null || !d.isValid()) return;
        d.teleport(at);
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(2);
        d.setTransformation(billboardTf(size, roll));
    }

    /** 火球的殘焰：在原地縮小、淡掉（拖尾用）。 */
    public static void ember(MagicSurvivalPlugin plugin, Location at, double size) {
        if (LIVE.size() >= CAP) return;
        float roll = RNG.nextFloat() * 6.28f;
        ItemDisplay d = item(at, "fx_fire_orb", Display.Billboard.CENTER, billboardTf(size, roll));
        later(plugin, 1, () -> {
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(5);
            d.setTransformation(billboardTf(size * 0.15, roll + 1f));
        });
        later(plugin, 6, () -> kill(d));
    }

    public static void remove(ItemDisplay d) {
        kill(d);
    }

    /**
     * 隕石本體：從 from 斜斜落到 to，花 ticks 個 tick（最多 59），一路自轉並留下殘焰。
     * 落地那一刻由呼叫端處理（爆炸、傷害），這裡只負責飛行外觀，抵達時自己消失。
     */
    public static void meteor(MagicSurvivalPlugin plugin, Location from, Location to, int ticks, double size) {
        if (LIVE.size() >= CAP + 30) return;
        int dur = Math.max(2, Math.min(59, ticks));
        Location start = from.clone();
        ItemDisplay rock = item(start, "fx_fire_meteor", Display.Billboard.FIXED, cubeTf(size, 0f, 0f));
        ItemDisplay glow = item(start, "fx_fire_orb", Display.Billboard.CENTER, billboardTf(size * 2.4, 0f));
        Vector step = to.toVector().subtract(from.toVector()).multiply(1.0 / dur);
        later(plugin, 1, () -> {
            for (ItemDisplay d : new ItemDisplay[]{rock, glow}) {
                if (!d.isValid()) continue;
                d.setTeleportDuration(dur - 1);
                d.teleport(to);
            }
            rock.setInterpolationDelay(0);
            rock.setInterpolationDuration(dur - 1);
            rock.setTransformation(cubeTf(size, 5.5f, 3.1f));
        });
        // 殘焰：每 2 tick 在隕石走過的地方留一團，越後面越小
        for (int t = 2; t < dur; t += 2) {
            final int k = t;
            later(plugin, t, () -> ember(plugin, start.clone().add(step.clone().multiply(k - 1)), size * 1.6));
        }
        later(plugin, dur, () -> { kill(rock); kill(glow); });
    }

    /**
     * 假碎石：腳下方塊外觀的小塊往外噴、落地、縮小消失（不破壞方塊）。n＝塊數。
     */
    public static void debris(MagicSurvivalPlugin plugin, Location center, double radius, int n) {
        World w = center.getWorld();
        if (w == null) return;
        BlockData data = center.clone().add(0, -0.5, 0).getBlock().getBlockData();
        if (data.getMaterial().isAir() || !data.getMaterial().isSolid()) data = Material.BLACKSTONE.createBlockData();
        n = Math.min(n, Math.max(0, CAP - LIVE.size()));
        for (int i = 0; i < n; i++) {
            double ang = RNG.nextDouble() * Math.PI * 2;
            double out = radius * (0.35 + RNG.nextDouble() * 0.55);
            double up = 1.2 + RNG.nextDouble() * 1.8;
            float s = (float) (0.22 + RNG.nextDouble() * 0.22);
            Location start = ground(center, 0.2).add(Math.cos(ang) * 0.6, 0, Math.sin(ang) * 0.6);
            Location peak = start.clone().add(Math.cos(ang) * out * 0.55, up, Math.sin(ang) * out * 0.55);
            Location land = ground(center, 0.05).add(Math.cos(ang) * out, 0, Math.sin(ang) * out);
            BlockData bd = data;
            BlockDisplay b = w.spawn(start, BlockDisplay.class, e -> {
                e.setBlock(bd);
                e.setTransformation(blockTf(s, 0f, 0f));
                e.setBrightness(new Display.Brightness(12, 12));
                e.setViewRange(1.0f);
                e.setShadowRadius(0f);
                e.setPersistent(false);
            });
            LIVE.add(b);
            float rx = (RNG.nextFloat() - 0.5f) * 8f, rz = (RNG.nextFloat() - 0.5f) * 8f;
            later(plugin, 1, () -> {
                if (!b.isValid()) return;
                b.setTeleportDuration(6);
                b.teleport(peak);
                b.setInterpolationDelay(0);
                b.setInterpolationDuration(14);
                b.setTransformation(blockTf(s, rx, rz));
            });
            later(plugin, 7, () -> {
                if (!b.isValid()) return;
                b.setTeleportDuration(8);
                b.teleport(land);
            });
            later(plugin, 22, () -> {
                if (!b.isValid()) return;
                b.setInterpolationDelay(0);
                b.setInterpolationDuration(8);
                b.setTransformation(blockTf(0.02f, rx, rz));
            });
            later(plugin, 31, () -> kill(b));
        }
    }

    /** 伺服器關閉時清掉所有還在場上的特效。 */
    public static void clearAll() {
        for (Display d : LIVE) if (d.isValid()) d.remove();
        LIVE.clear();
    }

    // ------------------------------------------------------------------ 零件

    private static void later(MagicSurvivalPlugin plugin, long ticks, Runnable r) {
        Bukkit.getScheduler().runTaskLater(plugin, r, Math.max(1, ticks));
    }

    private static ItemStack stack(String model) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("magicsurvival", model));
        it.setItemMeta(m);
        return it;
    }

    /** 找 c 附近的地面（往下最多 4 格、卡在方塊裡就往上最多 3 格），回傳地面上方 lift 格；找不到就用原高度。 */
    private static Location ground(Location c, double lift) {
        Location l = c.clone();
        l.setYaw(0);
        l.setPitch(0);
        World w = l.getWorld();
        int x = l.getBlockX(), z = l.getBlockZ(), y = l.getBlockY();
        Integer top = null;
        if (!w.getBlockAt(x, y, z).isPassable()) {
            for (int k = 1; k <= 3; k++) if (w.getBlockAt(x, y + k, z).isPassable()) { top = y + k; break; }
        } else {
            for (int k = 0; k <= 4; k++) if (!w.getBlockAt(x, y - k - 1, z).isPassable()) { top = y - k; break; }
        }
        if (top != null) l.setY(top);
        return l.add(0, lift, 0);
    }

    private static ItemDisplay item(Location at, String model, Display.Billboard bb, Transformation tf) {
        Location l = at.clone();
        l.setYaw(0);
        l.setPitch(0);
        ItemDisplay e = l.getWorld().spawn(l, ItemDisplay.class, d -> {
            d.setItemStack(stack(model));
            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            d.setBillboard(bb);
            d.setBrightness(new Display.Brightness(15, 15));
            d.setTransformation(tf);
            d.setViewRange(1.5f);
            d.setShadowRadius(0f);
            d.setPersistent(false);
        });
        LIVE.add(e);
        return e;
    }

    private static void setModel(ItemDisplay d, String model) {
        if (d != null && d.isValid()) d.setItemStack(stack(model));
    }

    private static void kill(Display d) {
        if (d == null) return;
        LIVE.remove(d);
        if (d.isValid()) d.remove();
    }

    private static Transformation billboardTf(double size, float roll) {
        return new Transformation(new Vector3f(), new Quaternionf().rotateZ(roll),
                new Vector3f((float) size, (float) size, 1f), new Quaternionf());
    }

    private static Transformation flatTf(double size, float spin) {
        Quaternionf rot = new Quaternionf().rotateY(spin).rotateX((float) Math.toRadians(-90));
        return new Transformation(new Vector3f(), rot, new Vector3f((float) size, (float) size, 1f), new Quaternionf());
    }

    private static void flat(ItemDisplay d, double size, float spin, int ticks) {
        if (d == null || !d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(flatTf(size, spin));
    }

    /** 火柱：模型中心在實體位置，所以往上平移半個高度，底部才會貼地。 */
    private static Transformation columnTf(double width, double height, float spin) {
        return new Transformation(new Vector3f(0f, (float) (height / 2), 0f), new Quaternionf().rotateY(spin),
                new Vector3f((float) width, (float) height, (float) width), new Quaternionf());
    }

    private static void column(ItemDisplay d, double width, double height, float spin, int ticks) {
        if (d == null || !d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(ticks);
        d.setTransformation(columnTf(width, height, spin));
    }

    private static Transformation cubeTf(double size, float rx, float ry) {
        return new Transformation(new Vector3f(), new Quaternionf().rotateX(rx).rotateY(ry),
                new Vector3f((float) size, (float) size, (float) size), new Quaternionf());
    }

    /** 方塊顯示的原點在角落，平移半格讓它繞中心轉。 */
    private static Transformation blockTf(float s, float rx, float rz) {
        Quaternionf rot = new Quaternionf().rotateX(rx).rotateZ(rz);
        Vector3f half = new Vector3f(-s / 2, -s / 2, -s / 2);
        rot.transform(half);
        return new Transformation(half, rot, new Vector3f(s, s, s), new Quaternionf());
    }
}
