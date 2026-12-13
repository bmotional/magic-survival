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
 * 技能的實體外觀（材質包模型，2026-12-13【草稿】技能手感改版）。火系先做樣品，使用者實測認可後推到冰、雷、地、毒、召喚。
 * 元素參數 el 用技能的元素名（fire / ice / lightning / earth / poison / summon），模型名是 fx_<元素>_<零件>。
 *
 * 規則：每個技能都要有「看得到邊界的實體」。衝擊波環的外緣＝傷害範圍邊緣；焦痕的大小＝傷害範圍，留幾秒再淡掉。
 * 不破壞方塊：碎石是一次性的方塊外觀顯示物件，飛一下就縮小消失。
 * 只是視覺：範圍、傷害、機制都在呼叫端。全伺服器同時存在的物件有上限（CAP），超過就先不放次要的（碎石、焦痕）。
 */
public final class SkillFx {
    private SkillFx() {}

    private static final int CAP = 220;
    private static final Set<Display> LIVE = new HashSet<>();
    private static final Random RNG = new Random();

    // ------------------------------------------------------------------ 對外

    /** 命中閃光（面向鏡頭，2～3 tick）。size＝直徑（格）。 */
    public static void flash(MagicSurvivalPlugin plugin, Location at, double size) {
        flash(plugin, "fire", at, size);
    }

    public static void flash(MagicSurvivalPlugin plugin, String el, Location at, double size) {
        if (LIVE.size() >= CAP + 30) return;
        float roll = RNG.nextFloat() * 6.28f;
        ItemDisplay d = item(at, model(el, "flash"), Display.Billboard.CENTER, billboardTf(size * 0.45, roll));
        later(plugin, 1, () -> {
            d.setInterpolationDelay(0);
            d.setInterpolationDuration(2);
            d.setTransformation(billboardTf(size, roll + 0.3f));
        });
        later(plugin, 4, () -> kill(d));
    }

    /** 地面衝擊波環：從中心擴到 radius（外緣＝範圍邊緣）後停住、淡掉。grow＝擴散時間（tick）。 */
    public static void ring(MagicSurvivalPlugin plugin, Location center, double radius, int grow) {
        ring(plugin, "fire", center, radius, grow);
    }

    public static void ring(MagicSurvivalPlugin plugin, String el, Location center, double radius, int grow) {
        if (LIVE.size() >= CAP + 30) return;
        float spin = RNG.nextFloat() * 6.28f;
        Location at = ground(center, 0.07 + RNG.nextDouble() * 0.01);
        ItemDisplay d = item(at, model(el, "ring1"), Display.Billboard.FIXED, flatTf(radius * 0.4, spin));
        later(plugin, 1, () -> flat(d, radius * 2, spin + 0.25f, Math.max(1, grow)));
        later(plugin, grow + 3, () -> setModel(d, model(el, "ring2")));
        later(plugin, grow + 6, () -> setModel(d, model(el, "ring3")));
        later(plugin, grow + 9, () -> kill(d));
    }

    /** 地面焦痕：大小＝範圍，留 life tick，最後 1 秒分兩段淡掉。 */
    public static void scorch(MagicSurvivalPlugin plugin, Location center, double radius, int life) {
        mark(plugin, "fire", center, radius, life);
    }

    /** 地面痕跡（火：焦痕；冰：冰霜；雷：電灼；地：裂地；毒：毒液；召喚：召喚陣）。大小＝範圍，留 life tick。 */
    public static void mark(MagicSurvivalPlugin plugin, String el, Location center, double radius, int life) {
        if (LIVE.size() >= CAP) return;
        float spin = RNG.nextFloat() * 6.28f;
        Location at = ground(center, 0.035 + RNG.nextDouble() * 0.01);       // 高度微微錯開，疊在一起時不會閃
        String part = el.equals("fire") ? "scorch" : "mark";
        ItemDisplay d = item(at, model(el, part + "1"), Display.Billboard.FIXED, flatTf(radius * 1.7, spin));
        later(plugin, 1, () -> flat(d, radius * 2.3, spin, 3));     // 貼圖痕跡邊緣在 86%，放大到剛好蓋滿範圍
        later(plugin, Math.max(2, life - 20), () -> setModel(d, model(el, part + "2")));
        later(plugin, Math.max(3, life - 10), () -> setModel(d, model(el, part + "3")));
        later(plugin, life, () -> kill(d));
    }

    /** 預兆（延遲才落下的招）：淡淡的元素痕跡從中心長到整個範圍，ticks 後剛好長滿、消失（落下時由命中特效接手）。
     *  12/13 使用者：白色範圍只在拿著寶石時出現，放出去後要用技能自己的樣子看範圍。 */
    public static void omen(MagicSurvivalPlugin plugin, String el, Location center, double radius, int ticks) {
        if (LIVE.size() >= CAP) return;
        float spin = RNG.nextFloat() * 6.28f;
        Location at = ground(center, 0.03);
        String part = el.equals("fire") ? "scorch" : "mark";
        ItemDisplay d = item(at, model(el, part + "3"), Display.Billboard.FIXED, flatTf(radius * 0.3, spin));
        later(plugin, 1, () -> flat(d, radius * 2.3, spin + 0.4f, Math.max(2, ticks - 3)));
        later(plugin, Math.max(2, ticks * 2 / 3), () -> setModel(d, model(el, part + "2")));
        later(plugin, ticks + 1, () -> kill(d));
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
        return orb("fire", at, size);
    }

    public static ItemDisplay orb(String el, Location at, double size) {
        if (LIVE.size() >= CAP + 30) return null;
        ItemDisplay d = item(at, model(el, "orb"), Display.Billboard.CENTER, billboardTf(size, RNG.nextFloat() * 6.28f));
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

    /** 從地面竄出的刺（冰刺、石刺）：寬 width、高 height，維持 hold tick 後縮回地下。 */
    public static void spike(MagicSurvivalPlugin plugin, String el, Location base, double width, double height, int hold) {
        if (LIVE.size() >= CAP) return;
        float spin = RNG.nextFloat() * 6.28f;
        Location at = ground(base, -0.15);
        ItemDisplay d = item(at, model(el, "spike"), Display.Billboard.FIXED, columnTf(width * 0.6, 0.05, spin));
        later(plugin, 1, () -> column(d, width, height, spin, 3));
        later(plugin, 4 + hold, () -> column(d, width * 0.7, 0.05, spin, 5));
        later(plugin, 10 + hold, () -> kill(d));
    }

    /** 旋風（颶風、沙塵暴）：寬＝範圍直徑，一直自轉，留 life tick。 */
    public static void twister(MagicSurvivalPlugin plugin, String el, Location center, double radius, double height, int life) {
        twister(plugin, el, center, radius, height, life, 0.3f);
    }

    /** speed＝每 tick 轉幾弧度，負的就反方向轉（颶風用內外兩層反轉）。 */
    public static void twister(MagicSurvivalPlugin plugin, String el, Location center, double radius, double height, int life, float speed) {
        if (LIVE.size() >= CAP + 30) return;
        Location base = ground(center, 0);
        double w = radius * 2;
        float s0 = RNG.nextFloat() * 6.28f;
        ItemDisplay d = item(base, model(el, "twister"), Display.Billboard.FIXED, columnTf(w * 0.3, height * 0.4, s0));
        later(plugin, 1, () -> column(d, w, height, s0 + speed * 5, 5));
        for (int t = 6; t < life - 6; t += 5) {
            final float a = s0 + speed * (t + 4);
            later(plugin, t, () -> column(d, w, height, a, 5));
        }
        later(plugin, life - 6, () -> column(d, w * 0.3, height * 1.1, s0 + speed * life, 6));
        later(plugin, life, () -> kill(d));
    }

    /** 光束（連鎖閃電的電弧）：從 from 連到 to，寬 width，留 life tick。 */
    public static void beam(MagicSurvivalPlugin plugin, String el, Location from, Location to, double width, int life) {
        if (LIVE.size() >= CAP + 30) return;
        Vector dir = to.toVector().subtract(from.toVector());
        double len = dir.length();
        if (len < 0.05) return;
        Location mid = from.clone().add(dir.clone().multiply(0.5));
        Quaternionf rot = new Quaternionf().rotationTo(new Vector3f(0, 1, 0), new Vector3f((float) (dir.getX() / len), (float) (dir.getY() / len), (float) (dir.getZ() / len)))
                .rotateY(RNG.nextFloat() * 6.28f);              // 每道電弧轉個角度，疊起來才不會一模一樣
        Transformation tf = new Transformation(new Vector3f(), rot, new Vector3f((float) width, (float) len, (float) width), new Quaternionf());
        ItemDisplay d = item(mid, model(el, "bolt"), Display.Billboard.FIXED, tf);
        later(plugin, life, () -> kill(d));
    }

    /** 空中的雲（暴風雪、雷暴）：平放在 center 上方 height 格，寬＝範圍直徑，留 life tick。 */
    public static void cloud(MagicSurvivalPlugin plugin, String el, Location center, double radius, double height, int life) {
        if (LIVE.size() >= CAP + 30) return;
        float spin = RNG.nextFloat() * 6.28f;
        Location at = ground(center, height);
        ItemDisplay d = item(at, model(el, "cloud"), Display.Billboard.FIXED, flatTf(radius * 1.2, spin));
        later(plugin, 1, () -> flat(d, radius * 2.4, spin + 0.3f, 6));
        for (int t = 8; t < life - 8; t += 10) {
            final float a = spin + 0.3f + t * 0.01f;
            later(plugin, t, () -> flat(d, radius * 2.4, a, 10));
        }
        later(plugin, life - 8, () -> flat(d, radius * 1.4, spin + life * 0.01f, 8));
        later(plugin, life, () -> kill(d));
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
        rock.setTeleportDuration(1);
        glow.setTeleportDuration(1);
        // 每 tick 往前移一小段（一次長距離的平滑傳送，客戶端常會直接跳到終點，隕石就提早落地）
        for (int t = 1; t < dur; t++) {
            final int k = t;
            later(plugin, t, () -> {
                Location at = start.clone().add(step.clone().multiply(k));
                float spin = k * 0.18f;
                for (ItemDisplay d : new ItemDisplay[]{rock, glow}) if (d.isValid()) d.teleport(at);
                if (rock.isValid()) {
                    rock.setInterpolationDelay(0);
                    rock.setInterpolationDuration(1);
                    rock.setTransformation(cubeTf(size, spin, spin * 0.55f));
                }
                if (k % 2 == 0) ember(plugin, start.clone().add(step.clone().multiply(k - 1)), size * 1.6);
            });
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

    /** 元素名轉模型名：技能的 lightning 在材質包叫 storm（雷＋風）；wind 是颶風、風之步用的灰白風（只有 twister、ring）。 */
    private static String model(String el, String part) {
        String k = el.equals("lightning") ? "storm" : el;
        return "fx_" + k + "_" + part;
    }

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
