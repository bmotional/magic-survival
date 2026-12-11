package com.magicsurvival.listener;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.MagicCircle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.GameMode;
import org.bukkit.Material;
import com.magicsurvival.data.PlayerData;
import org.bukkit.entity.Player;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 魔法陣與按鍵規則：Q、F、Shift+F，以及取消末影之眼的原版行為。 */
public class CircleListener implements Listener {
    /** 按住按鍵會連續觸發事件：兩次事件間隔不到這個時間（毫秒）視為同一次按壓。 */
    private static final long PRESS_GAP_MS = 600;

    private final MagicSurvivalPlugin plugin;
    private final Map<UUID, Long> lastDrop = new HashMap<>();
    private final Map<UUID, Long> lastSwap = new HashMap<>();
    private final Map<UUID, Long> lastRight = new HashMap<>();

    public CircleListener(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    /** 右鍵：可互動方塊優先；魔法陣本身不會丟出、不會放進終界傳送門框架。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent e) {
        if (com.magicsurvival.core.Gems.is(e.getItem())) {
            gemInteract(e);
            return;
        }
        if (!MagicCircle.is(e.getItem())) return;
        if (e.getClickedBlock() != null && e.getClickedBlock().getType() == Material.END_PORTAL_FRAME) {
            e.setCancelled(true);
            return;
        }
        e.setUseItemInHand(Event.Result.DENY);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        Action a = e.getAction();
        if (a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK) {
            e.setCancelled(true);
            if (plugin.wheel().isOpen(p)) return;
            plugin.combat().onLeftClick(p);
        } else if (a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK) {
            // 可互動方塊（箱子、門、工作台等）優先，不開輪盤
            if (a == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null && e.getClickedBlock().getType().isInteractable()
                    && !p.isSneaking()) return;
            e.setCancelled(true);
            if (!repeat(lastRight, p)) plugin.combat().hint(p, "技能改用技能寶石：拿起寶石，左鍵施放（Q 看我的寶石）", NamedTextColor.YELLOW);
        }
    }

    /** 技能寶石：左鍵施放；右鍵開設定（可互動方塊優先）。 */
    private void gemInteract(PlayerInteractEvent e) {
        e.setUseItemInHand(Event.Result.DENY);
        if (e.getHand() != EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        Action a = e.getAction();
        if (a == Action.LEFT_CLICK_AIR || a == Action.LEFT_CLICK_BLOCK) {
            e.setCancelled(true);
            plugin.combat().castGem(p, e.getItem());
        } else if (a == Action.RIGHT_CLICK_AIR || a == Action.RIGHT_CLICK_BLOCK) {
            if (a == Action.RIGHT_CLICK_BLOCK && e.getClickedBlock() != null && e.getClickedBlock().getType().isInteractable()
                    && !p.isSneaking()) return;
            e.setCancelled(true);
            if (repeat(lastRight, p)) return;
            com.magicsurvival.core.Gems.Gem gg = com.magicsurvival.core.Gems.read(e.getItem());
            if (gg != null) plugin.menus().openGem(p, gg.uid());
        }
    }

    /** 手持魔法陣不能挖方塊、不能用原版近戰打人。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        ItemStack h = e.getPlayer().getInventory().getItemInMainHand();
        if (MagicCircle.is(h) || com.magicsurvival.core.Gems.is(h)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMelee(EntityDamageByEntityEvent e) {
        if (plugin.damage().hitting) return;
        if (e.getDamager() instanceof Player gp && com.magicsurvival.core.Gems.is(gp.getInventory().getItemInMainHand())) {
            e.setCancelled(true);
            plugin.combat().castGem(gp, gp.getInventory().getItemInMainHand());
            return;
        }
        if (e.getDamager() instanceof Player p && MagicCircle.is(p.getInventory().getItemInMainHand())) {
            // 貼身左鍵打到實體時不會觸發「左鍵空氣」事件，所以要在這裡改成施放平 A／已選技能
            e.setCancelled(true);
            if (!plugin.wheel().isOpen(p)) plugin.combat().onLeftClick(p);
        }
    }

    @EventHandler
    public void onHeld(PlayerItemHeldEvent e) {
        plugin.combat().deselect(e.getPlayer());
        plugin.wheel().close(e.getPlayer());
        ItemStack n = e.getPlayer().getInventory().getItem(e.getNewSlot());
        com.magicsurvival.core.Gems.Gem g = com.magicsurvival.core.Gems.read(n);
        if (g != null) plugin.combat().select(e.getPlayer(), g.skill(), true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        plugin.combat().forget(e.getPlayer());
        plugin.wheel().close(e.getPlayer());
        plugin.targetBar().forget(e.getPlayer());
    }

    /** 擊殺怪物回魔力 +5（防刷規則之後補）。 */
    @EventHandler
    public void onKill(EntityDeathEvent e) {
        Player k = e.getEntity().getKiller();
        if (k == null || !plugin.damage().isTargetType(e.getEntity())) return;
        if (plugin.death().isSpiritMob(e.getEntity())) return;     // 靈界怪物不給任何獎勵
        if (plugin.wild().isWild(e.getEntity())) {                  // 野外魔物：只回魔力，金幣與魔法石改成掉落物
            PlayerData wd = plugin.data().get(k);
            if (wd != null) wd.mana = Math.min(wd.maxMana(), wd.mana + 5);
            return;
        }
        PlayerData d = plugin.data().get(k);
        if (d != null) {
            d.mana = Math.min(d.maxMana(), d.mana + 5);
            // 【暫定】擊殺怪物掉金幣 2–4，給商人買第一顆技能寶石用
            int g = 2 + (int) (Math.random() * 3);
            d.gold += g;
            plugin.stats().flash(k, Component.text("+" + g + " 金幣", NamedTextColor.GOLD), 2);
        }
    }

    /** Q：手持魔法陣時不丟出（之後改為開技能介面）；其他物品照常丟。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (!MagicCircle.is(e.getItemDrop().getItemStack())) return;
        e.setCancelled(true);
        if (repeat(lastDrop, e.getPlayer())) return;
        plugin.wheel().close(e.getPlayer());
        plugin.menus().openGems(e.getPlayer());
    }

    /** F：永遠不換手；Shift+F 回主城；單按 F 任何時候都開天賦介面。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (repeat(lastSwap, p)) return;
        if (p.isSneaking()) {
            plugin.city().startReturnCast(p);
            return;
        }
        plugin.wheel().close(p);
        plugin.menus().openTalents(p);
    }

    /** 切回生存時，只保留一個魔法陣（創造模式可以複製）。 */
    @EventHandler
    public void onGameMode(PlayerGameModeChangeEvent e) {
        GameMode g = e.getNewGameMode();
        if (g == GameMode.CREATIVE || g == GameMode.SPECTATOR) return;
        Player p = e.getPlayer();
        plugin.getServer().getScheduler().runTask(plugin, () -> MagicCircle.dedupe(p));
    }

    /** 同一次按壓只處理一次：事件連發時一直刷新時間，放開超過間隔後才算新的按壓。 */
    private boolean repeat(Map<UUID, Long> map, Player p) {
        long now = System.currentTimeMillis();
        Long last = map.put(p.getUniqueId(), now);
        return last != null && now - last < PRESS_GAP_MS;
    }

    /** 魔法陣不能當合成材料。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepareCraft(PrepareItemCraftEvent e) {
        for (ItemStack s : e.getInventory().getMatrix()) {
            if (MagicCircle.is(s)) {
                e.getInventory().setResult(null);
                return;
            }
        }
    }
}
