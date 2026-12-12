package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.ArrayList;
import java.util.Set;

/**
 * 副本限定效果的總清除與保險（2026-12-13）。
 *
 * 進任何副本（一般副本、首領戰、劇情章節）時，在玩家身上記一個標記（存在玩家存檔裡，伺服器當機也還在）。
 * 每一條離開路線都會呼叫 {@link #clean(Player)}；另外在登入、重生、換世界、以及每 2 秒檢查一次：
 * 有標記、但已經不在任何副本裡的人，就把副本效果清掉；人還卡在副本世界的話送回主城。
 *
 * 只清副本會給的東西：祭壇祝福、首領的沉默／易傷／定身、副本的負面藥水、副本夜空與天氣、副本血條、
 * 塔防的「聖火守護之杖」、副本的無敵時間。光環、天賦、裝備、腰帶的加成都是從資料重新算，不會被清掉。
 */
public final class InstanceGuard implements Listener {
    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey key;

    /** 副本招式會上的負面藥水（玩家自己不會想留著）。 */
    private static final Set<PotionEffectType> DEBUFFS = Set.of(
            PotionEffectType.SLOWNESS, PotionEffectType.BLINDNESS, PotionEffectType.NAUSEA,
            PotionEffectType.DARKNESS, PotionEffectType.POISON, PotionEffectType.WEAKNESS,
            PotionEffectType.MINING_FATIGUE, PotionEffectType.LEVITATION, PotionEffectType.WITHER);

    public InstanceGuard(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "in_instance");
        Bukkit.getScheduler().runTaskTimer(plugin, this::sweep, 40L, 40L);
    }

    // ------------------------------------------------------------ 標記

    /** 進副本時呼叫。kind 只是記錄用（ruin、boss、story）。 */
    public void mark(Player p, String kind) {
        p.getPersistentDataContainer().set(key, PersistentDataType.STRING, kind);
    }

    public boolean marked(Player p) {
        return p.getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    private static boolean inDungeonWorld(Player p) {
        return p.getWorld().getName().equals(CityBuilder.DUNGEON_WORLD);
    }

    /** 人在副本世界，而且還是某一場副本的成員。 */
    public boolean inside(Player p) {
        if (!inDungeonWorld(p)) return false;
        return (plugin.ruins() != null && plugin.ruins().inRun(p))
                || (plugin.dungeon() != null && plugin.dungeon().involved(p))
                || (plugin.story() != null && plugin.story().inRun(p));
    }

    // ------------------------------------------------------------ 清除

    /** 清掉所有副本限定的效果（可以重複呼叫）。不移動玩家。 */
    public void clean(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d != null) {
            d.clearBless();
            if (d.invulnUntilMs > System.currentTimeMillis()) d.invulnUntilMs = 0;
            Auras.applyMove(p, d);          // 移速重新從光環、天賦、裝備、腰帶計算
        }
        Status.clearBossEffects(p);
        Status.releaseHold(p);
        for (PotionEffect e : new ArrayList<>(p.getActivePotionEffects())) {
            PotionEffectType t = e.getType();
            boolean stunLock = t.equals(PotionEffectType.JUMP_BOOST) && e.getAmplifier() >= 100;     // 定身用的跳躍封鎖
            if (DEBUFFS.contains(t) || stunLock) p.removePotionEffect(t);
        }
        p.resetPlayerTime();                 // 一般副本「星空」房的夜空、首領戰的固定時間
        if (plugin.dungeon() != null) {
            plugin.dungeon().clearEnv(p);    // 首領戰的固定天氣
            plugin.dungeon().hideBars(p);
        }
        if (plugin.ruins() != null) plugin.ruins().hideBars(p);
        RuinDefense.takeTool(plugin, p);
        p.setFireTicks(0);
        p.setFreezeTicks(0);
        p.getPersistentDataContainer().remove(key);
    }

    /** 有標記、但已經不在副本裡：清掉；人還在副本世界就送回主城。回傳是否動過。 */
    private boolean check(Player p) {
        if (!p.isOnline()) return false;
        if (!inside(p)) {
            boolean ruinsMember = plugin.ruins() != null && plugin.ruins().inRun(p);
            // 塔防之杖只在一般副本裡有用：不在一般副本就收走（當機重開也一樣）
            if (!ruinsMember) RuinDefense.takeTool(plugin, p);
        }
        if (inside(p)) return false;
        PlayerData d = plugin.data().get(p);
        boolean blessLeft = d != null && (d.blessSpell != 0 || d.blessMove != 0 || d.blessMregen != 0 || d.blessCdr != 0 || d.blessTaken != 0);
        if (!marked(p) && !blessLeft) return false;
        clean(p);
        if (inDungeonWorld(p)) {
            plugin.city().teleportToCity(p);
            p.sendMessage(Component.text("你離開副本時那一場已經結束了，送你回主城，副本裡的臨時效果也清掉了。", NamedTextColor.GRAY));
        }
        return true;
    }

    private void sweep() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            try {
                check(p);
            } catch (Throwable ex) {
                plugin.getLogger().warning("[副本保險] 清除 " + p.getName() + " 失敗：" + ex);
            }
        }
    }

    // ------------------------------------------------------------ 事件

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            if (check(p)) return;
            // 沒有標記但人在副本世界（舊版留下來的、或標記遺失）：一樣送回主城
            if (inDungeonWorld(p) && !inside(p)) {
                clean(p);
                plugin.city().teleportToCity(p);
                p.sendMessage(Component.text("你離線時副本已經結束，送你回主城。", NamedTextColor.GRAY));
            }
        }, 20L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> check(p), 2L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent e) {
        if (!e.getFrom().getName().equals(CityBuilder.DUNGEON_WORLD)) return;
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> check(p), 1L);
    }

    /** 塔防之杖不能丟出去、也不能放進箱子之類的容器（才不會被帶出副本）。 */
    @EventHandler(ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (RuinDefense.isTool(plugin, e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onClick(InventoryClickEvent e) {
        InventoryType top = e.getView().getTopInventory().getType();
        if (top == InventoryType.CRAFTING || top == InventoryType.PLAYER) return;
        ItemStack hot = e.getHotbarButton() >= 0 ? e.getWhoClicked().getInventory().getItem(e.getHotbarButton()) : null;
        if (RuinDefense.isTool(plugin, e.getCurrentItem()) || RuinDefense.isTool(plugin, e.getCursor()) || RuinDefense.isTool(plugin, hot)) {
            e.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onDrag(InventoryDragEvent e) {
        InventoryType top = e.getView().getTopInventory().getType();
        if (top == InventoryType.CRAFTING || top == InventoryType.PLAYER) return;
        if (RuinDefense.isTool(plugin, e.getOldCursor())) e.setCancelled(true);
    }
}
