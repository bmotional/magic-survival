package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockExplodeEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityExplodeEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.io.File;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 傳送祭壇：玩家在野外擺放，右鍵可激活或取消激活（每個玩家同時只能激活一個，各人獨立判斷，祭壇大家共用）。
 * 主城有一座「主城傳送祭壇」，右鍵後傳送到自己激活的那座。
 */
public class AltarService implements Listener {
    public record Altar(String id, String world, int x, int y, int z, String owner, String ownerName) {}

    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey itemKey;
    private final Map<String, Altar> altars = new LinkedHashMap<>();
    private final File file;

    public AltarService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.itemKey = new NamespacedKey(plugin, "altar_item");
        this.file = new File(plugin.getDataFolder(), "altars.yml");
        load();
    }

    // ------------------------------------------------------------ 存檔

    private void load() {
        if (!file.exists()) return;
        YamlConfiguration c = YamlConfiguration.loadConfiguration(file);
        if (!c.isConfigurationSection("altars")) return;
        for (String id : c.getConfigurationSection("altars").getKeys(false)) {
            String b = "altars." + id + ".";
            altars.put(id, new Altar(id, c.getString(b + "world", ""), c.getInt(b + "x"), c.getInt(b + "y"), c.getInt(b + "z"),
                    c.getString(b + "owner", ""), c.getString(b + "owner-name", "")));
        }
    }

    private void save() {
        YamlConfiguration c = new YamlConfiguration();
        for (Altar a : altars.values()) {
            String b = "altars." + a.id() + ".";
            c.set(b + "world", a.world());
            c.set(b + "x", a.x());
            c.set(b + "y", a.y());
            c.set(b + "z", a.z());
            c.set(b + "owner", a.owner());
            c.set(b + "owner-name", a.ownerName());
        }
        try {
            plugin.getDataFolder().mkdirs();
            c.save(file);
        } catch (java.io.IOException ex) {
            plugin.getLogger().warning("傳送祭壇存檔失敗：" + ex.getMessage());
        }
    }

    // ------------------------------------------------------------ 道具

    public ItemStack item() {
        ItemStack it = new ItemStack(Material.LODESTONE);
        ItemMeta m = it.getItemMeta();
        m.displayName(Component.text("傳送祭壇", NamedTextColor.LIGHT_PURPLE).decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(
                Component.text("擺在野外，右鍵激活。", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("在主城的傳送祭壇就能傳送到你激活的祭壇。", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
        m.getPersistentDataContainer().set(itemKey, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    public boolean isItem(ItemStack it) {
        return it != null && it.getType() == Material.LODESTONE && it.hasItemMeta()
                && it.getItemMeta().getPersistentDataContainer().has(itemKey, PersistentDataType.BYTE);
    }

    // ------------------------------------------------------------ 查詢

    public Altar at(Block b) {
        if (b == null || b.getType() != Material.LODESTONE) return null;
        for (Altar a : altars.values()) {
            if (a.world().equals(b.getWorld().getName()) && a.x() == b.getX() && a.y() == b.getY() && a.z() == b.getZ()) return a;
        }
        return null;
    }

    public Altar get(String id) {
        return id == null || id.isEmpty() ? null : altars.get(id);
    }

    public boolean isCityAltar(Block b) {
        return b != null && b.getType() == Material.LODESTONE && plugin.cityBuilder().isCity(b.getWorld())
                && b.getX() == CityPlan.ALTAR_X && b.getY() == CityPlan.ALTAR_Y && b.getZ() == CityPlan.ALTAR_Z;
    }

    public static String where(Altar a) {
        return a.world() + " " + a.x() + ", " + a.y() + ", " + a.z();
    }

    // ------------------------------------------------------------ 激活與傳送

    public void toggle(Player p, String id) {
        PlayerData d = plugin.data().get(p);
        if (d == null || get(id) == null) return;
        if (id.equals(d.activeAltar)) {
            d.activeAltar = "";
            p.sendMessage(Component.text("已取消激活這座傳送祭壇。", NamedTextColor.GRAY));
        } else {
            d.activeAltar = id;      // 自動取消先前激活的那座（每人只有一個欄位）
            p.sendMessage(Component.text("已激活這座傳送祭壇，原本激活的已自動取消。", NamedTextColor.GREEN));
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.7f, 1.4f);
        }
    }

    public void teleportToActive(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        if (plugin.story() != null && plugin.story().blockExit(p)) return;
        if (plugin.death().blocked(p)) {
            p.sendMessage(Component.text("現在不能傳送。", NamedTextColor.RED));
            return;
        }
        Altar a = get(d.activeAltar);
        if (a == null) {
            d.activeAltar = "";
            p.sendMessage(Component.text("你還沒有激活任何傳送祭壇。到野外擺一座並右鍵激活它。", NamedTextColor.YELLOW));
            return;
        }
        World w = plugin.getServer().getWorld(a.world());
        if (w == null || w.getBlockAt(a.x(), a.y(), a.z()).getType() != Material.LODESTONE) {
            altars.remove(a.id());
            d.activeAltar = "";
            save();
            p.sendMessage(Component.text("那座傳送祭壇已經不存在了。", NamedTextColor.RED));
            return;
        }
        if (plugin.stats().inCombat(d)) {
            p.sendMessage(Component.text("戰鬥中無法傳送。", NamedTextColor.RED));
            return;
        }
        p.setFallDistance(0);
        p.teleport(new Location(w, a.x() + 0.5, a.y() + 1, a.z() + 0.5));
        p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 1f, 1f);
    }

    // ------------------------------------------------------------ 事件

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (!isItem(e.getItemInHand())) return;
        String wn = e.getBlock().getWorld().getName();
        if (wn.equals(CityBuilder.WORLD) || wn.equals(CityBuilder.DUNGEON_WORLD)) {
            e.setCancelled(true);
            e.getPlayer().sendMessage(Component.text("傳送祭壇只能擺在野外。", NamedTextColor.RED));
            return;
        }
        Block b = e.getBlock();
        String id = UUID.randomUUID().toString().substring(0, 6);
        altars.put(id, new Altar(id, b.getWorld().getName(), b.getX(), b.getY(), b.getZ(),
                e.getPlayer().getUniqueId().toString(), e.getPlayer().getName()));
        save();
        e.getPlayer().sendMessage(Component.text("傳送祭壇已擺好，右鍵它可以激活。", NamedTextColor.GREEN));
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        Altar a = at(e.getBlock());
        if (a == null) return;
        Player p = e.getPlayer();
        if (!a.owner().equals(p.getUniqueId().toString()) && !p.isOp()) {
            e.setCancelled(true);
            p.sendMessage(Component.text("這是 " + a.ownerName() + " 擺的傳送祭壇，只有他能拆。", NamedTextColor.RED));
            return;
        }
        altars.remove(a.id());
        save();
        e.setDropItems(false);
        if (p.getGameMode() != GameMode.CREATIVE) e.getBlock().getWorld().dropItemNaturally(e.getBlock().getLocation().add(0.5, 0.5, 0.5), item());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteract(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getHand() != EquipmentSlot.HAND) return;
        Block b = e.getClickedBlock();
        Player p = e.getPlayer();
        if (isCityAltar(b)) {
            e.setCancelled(true);
            plugin.menus().openCityAltar(p);
            return;
        }
        Altar a = at(b);
        if (a == null) return;
        if (p.isSneaking() && p.getInventory().getItemInMainHand().getType().isBlock()
                && !p.getInventory().getItemInMainHand().getType().isAir()) return;   // 蹲下拿方塊＝想蓋在旁邊
        e.setCancelled(true);
        plugin.menus().openAltar(p, a.id());
    }

    /** 爆炸不會炸掉傳送祭壇。 */
    @EventHandler(ignoreCancelled = true)
    public void onExplode(EntityExplodeEvent e) {
        e.blockList().removeIf(b -> at(b) != null || isCityAltar(b));
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(BlockExplodeEvent e) {
        e.blockList().removeIf(b -> at(b) != null || isCityAltar(b));
    }
}
