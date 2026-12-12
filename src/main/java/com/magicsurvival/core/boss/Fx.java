package com.magicsurvival.core.boss;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;

/**
 * 首領技能的共用特效零件登記簿（設計書：特效用顯示實體做成共用零件）。
 * 每場首領戰一份；首領死亡、全員離開或放棄、伺服器關閉、管理員強制中止時 clear()，副本結束再 sweep() 掃一遍場上殘留。
 */
public final class Fx {
    private static NamespacedKey tag;
    private final MagicSurvivalPlugin plugin;
    private final List<Entity> ents = new ArrayList<>();
    private final List<BukkitTask> tasks = new ArrayList<>();

    public Fx(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        if (tag == null) tag = new NamespacedKey(plugin, "boss_fx");
    }

    public static NamespacedKey tag() { return tag; }

    public static boolean isFx(Entity e) {
        return tag != null && e.getPersistentDataContainer().has(tag, PersistentDataType.BYTE);
    }

    /** 登記一個特效實體（打上標記，結束時一定會被移除）。 */
    public <T extends Entity> T track(T e) {
        if (e == null) return null;
        e.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
        e.setPersistent(false);
        ents.add(e);
        return e;
    }

    public BukkitTask task(BukkitTask t) {
        tasks.add(t);
        if (tasks.size() > 400) tasks.removeIf(BukkitTask::isCancelled);
        return t;
    }

    public void clear() {
        for (BukkitTask t : tasks) t.cancel();
        tasks.clear();
        for (Entity e : ents) if (e.isValid()) e.remove();
        ents.clear();
    }

    /** 掃場：移除競技場範圍內所有特效實體與地面標示（首領模型由 BossVisual 自己移除）。 */
    public static void sweep(Location center, int half, int ceil) {
        if (center == null || center.getWorld() == null) return;
        World w = center.getWorld();
        for (Entity e : w.getNearbyEntities(center.clone().add(0, ceil / 2.0, 0), half + 4, ceil / 2.0 + 8, half + 4)) {
            if (e instanceof Player) continue;
            if (isFx(e) || e instanceof Display) e.remove();
        }
    }
}
