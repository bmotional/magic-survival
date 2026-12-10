package com.magicsurvival.ui;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.nio.file.Files;

/**
 * 自製介面開啟期間，把玩家身上的 36 格背包內容先存到檔案並清空，讓介面可以用整個畫面（含背包那三排）。
 * 關閉、退出、重新進入（當機復原）時一律還原。檔案存在就代表「還沒還原」，所以不會被覆蓋兩次。
 */
public final class InventoryStash {
    private final MagicSurvivalPlugin plugin;
    private final File dir;

    public InventoryStash(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "stash");
        dir.mkdirs();
    }

    private File file(Player p) {
        return new File(dir, p.getUniqueId() + ".bin");
    }

    public boolean has(Player p) {
        return file(p).exists();
    }

    /** 存檔並清空。失敗就不清空，回傳 false（呼叫端不要開介面）。 */
    public boolean stash(Player p) {
        if (has(p)) return true;
        try {
            ItemStack[] items = p.getInventory().getStorageContents();
            Files.write(file(p).toPath(), ItemStack.serializeItemsAsBytes(items));
            p.getInventory().setStorageContents(new ItemStack[items.length]);
            return true;
        } catch (Exception e) {
            plugin.getLogger().warning("暫存背包失敗：" + e.getMessage());
            file(p).delete();
            return false;
        }
    }

    public void restore(Player p) {
        File f = file(p);
        if (!f.exists()) return;
        try {
            ItemStack[] items = ItemStack.deserializeItemsFromBytes(Files.readAllBytes(f.toPath()));
            p.getInventory().setStorageContents(items);
            f.delete();
        } catch (Exception e) {
            plugin.getLogger().severe("還原背包失敗（檔案保留在 " + f.getPath() + "）：" + e.getMessage());
        }
    }
}
