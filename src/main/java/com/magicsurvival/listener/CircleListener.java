package com.magicsurvival.listener;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.MagicCircle;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.ItemStack;

/** 魔法陣與按鍵規則：Q、F、Shift+F，以及取消末影之眼的原版行為。 */
public class CircleListener implements Listener {
    private final MagicSurvivalPlugin plugin;

    public CircleListener(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    /** 右鍵：可互動方塊優先；魔法陣本身不會丟出、不會放進終界傳送門框架。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent e) {
        if (!MagicCircle.is(e.getItem())) return;
        if (e.getClickedBlock() != null && e.getClickedBlock().getType() == Material.END_PORTAL_FRAME) {
            e.setCancelled(true);
            return;
        }
        e.setUseItemInHand(Event.Result.DENY);
    }

    /** Q：手持魔法陣時不丟出（之後改為開技能介面）；其他物品照常丟。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (!MagicCircle.is(e.getItemDrop().getItemStack())) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(Component.text("技能介面將在第二階段開放。", NamedTextColor.GRAY));
    }

    /** F：永遠不換手；Shift+F 回主城；手持魔法陣單按 F 開天賦介面（之後）。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onSwap(PlayerSwapHandItemsEvent e) {
        e.setCancelled(true);
        Player p = e.getPlayer();
        if (p.isSneaking()) {
            plugin.city().startReturnCast(p);
            return;
        }
        if (MagicCircle.is(p.getInventory().getItemInMainHand())) {
            p.sendMessage(Component.text("天賦介面將在第三階段開放。", NamedTextColor.GRAY));
        }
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
