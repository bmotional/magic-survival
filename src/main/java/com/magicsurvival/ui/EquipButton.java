package com.magicsurvival.ui;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.inventory.PrepareItemCraftEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.List;

/**
 * 背包（E）左上 2×2 合成區：沒放材料時，合成結果格顯示「裝備欄」按鈕，點一下打開角色面板（2026-12-13 定案）。
 * 放材料時照常合成；創造模式不顯示。按鈕只存在合成結果格，跑到別處就刪掉。
 */
public class EquipButton implements Listener {

    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey key;

    public EquipButton(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "equip_button");
    }

    private ItemStack button() {
        ItemStack st = new ItemStack(Material.LEATHER_CHESTPLATE);
        ItemMeta m = st.getItemMeta();
        m.customName(Component.text("裝備欄", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false).decoration(TextDecoration.BOLD, true));
        m.lore(List.of(
                Component.text("點一下打開角色面板", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false),
                Component.text("頭盔、胸甲、護腿、靴子、手套、項鍊、腰帶", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        m.setItemModel(new NamespacedKey("magicsurvival", "equip_button"));
        m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP, ItemFlag.HIDE_DYE);
        m.getPersistentDataContainer().set(key, PersistentDataType.BYTE, (byte) 1);
        st.setItemMeta(m);
        return st;
    }

    public boolean isButton(ItemStack st) {
        return st != null && st.hasItemMeta() && st.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.BYTE);
    }

    private static boolean shows(Player p) {
        return p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE;
    }

    private static boolean emptyMatrix(CraftingInventory ci) {
        for (ItemStack it : ci.getMatrix()) if (it != null && !it.getType().isAir()) return false;
        return true;
    }

    /** 玩家沒開其他畫面時（看的是自己的背包），把按鈕放進合成結果格。 */
    public void place(Player p) {
        if (!p.isOnline() || p.isDead()) return;
        if (!(p.getOpenInventory().getTopInventory() instanceof CraftingInventory ci)) return;
        if (p.getOpenInventory().getType() != InventoryType.CRAFTING) return;
        if (!shows(p)) {
            if (isButton(ci.getResult())) ci.setResult(null);
            return;
        }
        if (!emptyMatrix(ci)) return;
        if (!isButton(ci.getResult())) ci.setResult(button());
    }

    private void placeLater(Player p, long ticks) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> place(p), ticks);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        purge(e.getPlayer());
        placeLater(e.getPlayer(), 10L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) { placeLater(e.getPlayer(), 2L); }

    @EventHandler
    public void onMode(PlayerGameModeChangeEvent e) { placeLater(e.getPlayer(), 1L); }

    /** 關背包時原版會清掉合成結果格，下一刻補回來；關別的畫面也順便確認一次。 */
    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (e.getPlayer() instanceof Player p) placeLater(p, 1L);
    }

    /** 2×2 合成格變空時放回按鈕；有材料時交給原版。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onPrepare(PrepareItemCraftEvent e) {
        if (e.getView().getType() != InventoryType.CRAFTING) return;
        if (!(e.getView().getPlayer() instanceof Player p)) return;
        CraftingInventory ci = e.getInventory();
        if (emptyMatrix(ci)) {
            if (shows(p)) ci.setResult(button());
        } else if (isButton(ci.getResult())) {
            ci.setResult(null);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        boolean onButton = isButton(e.getCurrentItem());
        if (onButton && e.getView().getType() == InventoryType.CRAFTING && e.getSlotType() == InventoryType.SlotType.RESULT) {
            e.setCancelled(true);
            Bukkit.getScheduler().runTask(plugin, () -> plugin.gear().openEquip(p));
            return;
        }
        if (onButton) {                      // 跑到別處的按鈕
            e.setCancelled(true);
            e.setCurrentItem(null);
        }
        if (isButton(e.getCursor())) {
            e.setCancelled(true);
            p.setItemOnCursor(null);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isButton(e.getItemDrop().getItemStack())) e.getItemDrop().remove();
    }

    public void purge(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) if (isButton(inv.getItem(i))) inv.setItem(i, null);
        if (isButton(p.getItemOnCursor())) p.setItemOnCursor(null);
    }
}
