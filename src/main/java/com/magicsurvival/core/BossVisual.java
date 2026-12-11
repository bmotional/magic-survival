package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * 首領外觀：把材質包裡的方塊模型（boss_<id>）貼在首領身上。
 * 首領本體（碰撞、血量、AI）仍是原版怪物，只是變成隱形；模型用物品展示實體跟著本體移動、轉向。
 * 沒載入材質包的玩家會看到隱形怪（只有名字和血條），所以測試要接受伺服器材質包。
 */
public final class BossVisual {
    private BossVisual() {}

    private static ItemStack stack(String model) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("magicsurvival", model));
        it.setItemMeta(m);
        return it;
    }

    /** scale：模型比例（1.0＝模型 48 像素高＝3 格高）。 */
    public static void attach(MagicSurvivalPlugin plugin, Mob mob, String bossId, double scale) {
        mob.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, PotionEffect.INFINITE_DURATION, 0, false, false, false));
        if (mob.getEquipment() != null) mob.getEquipment().clear();
        final float s = (float) scale;
        ItemDisplay disp = mob.getWorld().spawn(mob.getLocation(), ItemDisplay.class, e -> {
            e.setItemStack(stack("boss_" + bossId));
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setBrightness(new Display.Brightness(14, 14));
            // 模型中心在 (8,8,8)、腳底在 −16 像素：整體上移 1.5 格×比例，腳才會踩在實體位置
            e.setTransformation(new Transformation(new Vector3f(0, 1.5f * s, 0), new Quaternionf(), new Vector3f(s, s, s), new Quaternionf()));
            e.setTeleportDuration(2);
            e.setInterpolationDuration(2);
            e.setViewRange(2.5f);
            e.setPersistent(false);
        });
        mob.addPassenger(disp);          // 乘客會自動跟著本體移動，比每 tick 傳送穩
        // 乘客的位置由載具決定：下一刻量出實際高度差，把它扣掉，腳才會踩在地上
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!disp.isValid() || !mob.isValid()) return;
            double dy = disp.getLocation().getY() - mob.getLocation().getY();
            disp.setTransformation(new Transformation(new Vector3f(0, (float) (1.5f * s - dy), 0), new Quaternionf(), new Vector3f(s, s, s), new Quaternionf()));
        }, 3L);
        new BukkitRunnable() {
            @Override
            public void run() {
                if (!mob.isValid() || mob.isDead() || !disp.isValid()) {
                    if (disp.isValid()) disp.remove();
                    cancel();
                    return;
                }
                disp.setRotation(mob.getBodyYaw() + 180f, 0f);       // 模型正面朝 −z，實體正面朝 +z
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }
}
