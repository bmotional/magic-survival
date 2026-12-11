package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/**
 * 首領外觀：把材質包裡的方塊模型（boss_<id>）貼在首領身上。
 * 首領本體（碰撞、血量、AI）仍是原版怪物，只是變成隱形；模型用物品展示實體每 tick 傳送到本體位置、跟著視線轉向。
 * 移動時有簡單的程式動畫：上下起伏、左右搖擺、身體前傾；靜止時輕微呼吸。
 * 沒載入材質包的玩家會看到隱形怪（只有名字和血條），所以測試要接受伺服器材質包。
 */
public final class BossVisual {
    private BossVisual() {}

    private static final Set<UUID> ACTIVE = new HashSet<>();
    /** 可由 /ms bossoffset 即時調整的高度微調（正值＝模型往下）。 */
    public static volatile double OFFSET = 0;
    private static final java.util.Map<UUID, ItemDisplay> LAST = new java.util.HashMap<>();

    /** 除錯：回報目前某隻首領本體與模型的位置差。 */
    public static String debug(Mob mob) {
        ItemDisplay d = LAST.get(mob.getUniqueId());
        if (d == null || !d.isValid()) return "沒有模型";
        Location a = mob.getLocation(), b = d.getLocation();
        return String.format("本體 (%.1f, %.1f, %.1f) 視線角 %.0f　模型 (%.1f, %.1f, %.1f) 角度 %.0f　乘客數 %d　是否騎乘 %s　動畫tick %d　最近錯誤 %s　%s",
                a.getX(), a.getY(), a.getZ(), a.getYaw(), b.getX(), b.getY(), b.getZ(), b.getYaw(), mob.getPassengers().size(), d.isInsideVehicle(), TICKS.getOrDefault(mob.getUniqueId(), 0), ERR, END);
    }
    public static volatile String ERR = "無";
    private static final java.util.Map<UUID, Integer> TICKS = new java.util.HashMap<>();
    private static NamespacedKey tag;

    private static ItemStack stack(String model) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("magicsurvival", model));
        it.setItemMeta(m);
        return it;
    }

    /** 清掉沒有人管的模型（插件重載、伺服器異常關閉後可能殘留在原地）。 */
    public static void cleanup(MagicSurvivalPlugin plugin) {
        if (tag == null) tag = new NamespacedKey(plugin, "boss_visual");
        for (var w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntitiesByClass(ItemDisplay.class)) {
                if (e.getPersistentDataContainer().has(tag, PersistentDataType.BYTE) && !ACTIVE.contains(e.getUniqueId())) e.remove();
            }
        }
    }

    /** scale：模型比例（1.0＝模型 48 像素高＝3 格高）。 */
    public static void attach(MagicSurvivalPlugin plugin, Mob mob, String bossId, double scale) {
        cleanup(plugin);
        mob.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, PotionEffect.INFINITE_DURATION, 0, false, false, false));
        if (mob.getEquipment() != null) mob.getEquipment().clear();
        final float s = (float) scale;
        final float lift = 1.5f * s;          // 模型中心在 (8,8,8)、腳底在 −16 像素：整體上移 1.5 格×比例，腳才踩在地上
        ItemDisplay disp = mob.getWorld().spawn(mob.getLocation(), ItemDisplay.class, e -> {
            e.setItemStack(stack("boss_" + bossId));
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setBrightness(new Display.Brightness(14, 14));
            e.setTransformation(new Transformation(new Vector3f(0, lift, 0), new Quaternionf(), new Vector3f(s, s, s), new Quaternionf()));
            e.setTeleportDuration(2);
            e.setInterpolationDelay(0);
            e.setInterpolationDuration(2);
            e.setViewRange(2.5f);
            e.setPersistent(false);
            e.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
        });
        ACTIVE.add(disp.getUniqueId());
        mob.addPassenger(disp);          // 乘客由遊戲自動跟著本體移動（每 tick 傳送模型在這邊實測不會動）
        LAST.put(mob.getUniqueId(), disp);
        ENTRIES.add(new Entry(plugin, mob, disp, s, lift));
        if (timer == null || timer.isCancelled()) timer = Bukkit.getScheduler().runTaskTimer(plugin, () -> tickAll(plugin), 1L, 1L);

    }

    public static volatile String END = "未結束";
    private static final java.util.List<Entry> ENTRIES = new java.util.ArrayList<>();
    private static org.bukkit.scheduler.BukkitTask timer;

    private static final class Entry {
        final MagicSurvivalPlugin plugin; final Mob mob; final ItemDisplay disp; final float s, lift;
        boolean done = false, detached = false;
        Location last;
        double phase = 0, move = 0, dy = 0, yawAcc = Double.NaN;
        int t = 0;
        Entry(MagicSurvivalPlugin plugin, Mob mob, ItemDisplay disp, float s, float lift) {
            this.plugin = plugin; this.mob = mob; this.disp = disp; this.s = s; this.lift = lift; this.last = mob.getLocation();
        }
        void tick() {
                TICKS.merge(mob.getUniqueId(), 1, Integer::sum);
                if (!detached && !mob.isDead() && !disp.isDead()) { /* isValid 在競技場會誤報 false，不能拿來判斷 */ }
                else {
                    END = "結束原因: mob.isValid=" + mob.isValid() + " dead=" + mob.isDead() + " disp.isValid=" + disp.isValid();
                    if (disp.isValid()) disp.remove();
                    ACTIVE.remove(disp.getUniqueId());
                    done = true;
                    return;
                }
                t++;
                Location l = mob.getLocation();
                double dx = l.getX() - last.getX(), dz = l.getZ() - last.getZ();
                double sp = Math.sqrt(dx * dx + dz * dz);        // 每 tick 水平移動格數
                last = l.clone();
                move += (Math.min(1.0, sp / 0.12) - move) * 0.25;   // 平滑的「正在移動」程度 0~1
                phase += 0.12 + sp * 2.2;
                if (!disp.isInsideVehicle()) mob.addPassenger(disp);
                // 朝向：用視線方向（會轉向目標）；模型正面朝 −z、實體正面朝 +z
                // 乘客的實體角度會被載具鎖住，所以把朝向寫進模型自己的旋轉（展開角度避免 359→0 倒轉一圈）
                double yy = l.getYaw();
                if (Double.isNaN(yawAcc)) yawAcc = yy;
                double diff = ((yy - yawAcc) % 360 + 540) % 360 - 180;
                yawAcc += diff * 0.35;
                // 乘客的實際高度由載具決定：每 tick 量出與本體的高度差，扣掉，腳才踩在地上
                double dyNow = disp.getLocation().getY() - l.getY();
                if (Math.abs(dyNow - dy) > 0.02) dy = dyNow;
                var sa = mob.getAttribute(org.bukkit.attribute.Attribute.SCALE);
                double mobScale = sa == null ? 1.0 : sa.getValue();   // 客戶端的騎乘高度會隨載具縮放，伺服端量到的是未縮放值
                double dyEff = dy + OFFSET;   // 迴圈修好後實測：不需要再乘縮放（乘了會下沉）
                float bob = (float) (Math.abs(Math.sin(phase)) * 0.30 * move) * s;   // 步伐起伏
                float breathe = (float) (1.0 + Math.sin(t * 0.09) * 0.03 * (1 - move));
                Quaternionf rot = new Quaternionf()
                        .rotateY((float) Math.toRadians(-yawAcc))
                        .rotateZ((float) (Math.sin(phase) * 0.16 * move))     // 左右搖擺
                        .rotateX((float) (-0.22 * move));                      // 移動時身體前傾
                disp.setInterpolationDelay(0);
                disp.setInterpolationDuration(2);
                disp.setTransformation(new Transformation(new Vector3f(0, (float) (lift + bob - dyEff), 0), rot, new Vector3f(s, s * breathe, s), new Quaternionf()));
        }
    }

    /** 副本結束或首領死亡時，由 DungeonService 呼叫，立刻移除模型。 */
    public static void detach(Mob mob) {
        for (Entry e : ENTRIES) if (e.mob == mob) { e.detached = true; }
        ItemDisplay d = LAST.remove(mob.getUniqueId());
        if (d != null) { ACTIVE.remove(d.getUniqueId()); d.remove(); }
    }

    private static void tickAll(MagicSurvivalPlugin plugin) {
        for (int k = ENTRIES.size() - 1; k >= 0; k--) {
            Entry e = ENTRIES.get(k);
            try { e.tick(); } catch (Throwable ex) {
                ERR = ex.toString() + " @ " + (ex.getStackTrace().length > 0 ? ex.getStackTrace()[0] : "");
                plugin.getLogger().warning("BossVisual 動畫例外: " + ERR);
            }
            if (e.done) ENTRIES.remove(k);
        }
    }

}
