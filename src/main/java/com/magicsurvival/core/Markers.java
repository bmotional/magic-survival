package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Material;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/** 貼在地面上的發光範圍標示（材質包的 range_disc / range_box），取代浮在空中的火花粒子。 */
public final class Markers {
    private Markers() {}

    private static ItemStack stack(String model) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("magicsurvival", model));
        it.setItemMeta(m);
        return it;
    }

    private static ItemDisplay spawn(MagicSurvivalPlugin plugin, Location at, String model, double w, double l, float yaw, Player only) {
        Location loc = at.clone();
        loc.setYaw(yaw);
        loc.setPitch(0);
        loc.add(0, 0.03, 0);
        return loc.getWorld().spawn(loc, ItemDisplay.class, e -> {
            e.setItemStack(stack(model));
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setTransformation(new Transformation(new Vector3f(),
                    new Quaternionf(new AxisAngle4f((float) Math.toRadians(-90), 1, 0, 0)),
                    new Vector3f((float) w, (float) l, 1f), new Quaternionf()));
            e.setTeleportDuration(2);
            e.setViewRange(1.5f);
            e.setPersistent(false);
            if (only != null) {
                e.setVisibleByDefault(false);
                only.showEntity(plugin, e);
            }
        });
    }

    /** 圓形範圍，diameter 為直徑（格）。only＝只有這位玩家看得到；null＝所有人。 */
    public static ItemDisplay disc(MagicSurvivalPlugin plugin, Location center, double diameter, Player only) {
        return spawn(plugin, center, "range_disc", diameter, diameter, 0f, only);
    }

    /** 只畫外框的圓（寶石的範圍預覽選「只畫外框」時用）。 */
    public static ItemDisplay discOutline(MagicSurvivalPlugin plugin, Location center, double diameter, Player only) {
        return spawn(plugin, center, "range_disc_line", diameter, diameter, 0f, only);
    }

    public static ItemDisplay boxOutline(MagicSurvivalPlugin plugin, Location center, double width, double length, float yaw, Player only) {
        return spawn(plugin, center, "range_box_line", width, length, yaw, only);
    }

    /** 長方形範圍（衝刺路線）：width 為寬、length 沿 yaw 前方，center 為中心點。 */
    public static ItemDisplay box(MagicSurvivalPlugin plugin, Location center, double width, double length, float yaw, Player only) {
        return spawn(plugin, center, "range_box", width, length, yaw, only);
    }

    /** 直立光柱：width 為寬（格）、height 為高（格），base 為底部中心；用 pulse 動畫更新寬度。 */
    public static ItemDisplay beam(MagicSurvivalPlugin plugin, Location base, double width, double height) {
        Location loc = base.clone().add(0, height / 2.0, 0);
        return loc.getWorld().spawn(loc, ItemDisplay.class, e -> {
            e.setItemStack(stack("light_beam"));
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                    new Vector3f((float) width, (float) height, (float) width), new Quaternionf()));
            e.setInterpolationDuration(20);
            e.setViewRange(3f);
            e.setPersistent(false);
        });
    }

    /** 改變光柱寬度（平滑過渡），做呼吸感。 */
    public static void pulse(ItemDisplay d, double width, double height) {
        if (d == null || !d.isValid()) return;
        d.setInterpolationDelay(0);
        d.setInterpolationDuration(20);
        d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(),
                new Vector3f((float) width, (float) height, (float) width), new Quaternionf()));
    }

    public static void moveTo(ItemDisplay d, Location at, float yaw) {
        if (d == null || !d.isValid()) return;
        Location l = at.clone().add(0, Warn.isEdge(d) ? 0.045 : 0.03, 0);
        l.setYaw(yaw);
        l.setPitch(0);
        d.teleport(l);
        Warn.follow(d, at, yaw);
    }

    /** ticks 後自動移除（預警外框的倒數填色也一起）。 */
    public static void removeLater(MagicSurvivalPlugin plugin, ItemDisplay d, long ticks) {
        if (d == null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (d.isValid()) d.remove();
            Warn.dropFill(d);
        }, ticks);
    }
}
