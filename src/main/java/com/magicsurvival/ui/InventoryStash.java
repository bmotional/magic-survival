package com.magicsurvival.ui;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.nio.file.Files;

/**
 * 舊版箱子介面會把背包暫存到檔案；已停用。這裡只保留「若還有殘留的暫存檔就還原」，避免舊資料遺失。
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
