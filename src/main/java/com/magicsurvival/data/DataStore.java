package com.magicsurvival.data;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.entity.Player;
import org.bukkit.configuration.file.YamlConfiguration;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 玩家資料存取：每位玩家一個 YAML 檔（players/UUID.yml）。 */
public class DataStore {
    private final MagicSurvivalPlugin plugin;
    private final File dir;
    private final Map<UUID, PlayerData> cache = new HashMap<>();

    public DataStore(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "players");
        if (!dir.exists() && !dir.mkdirs()) {
            plugin.getLogger().warning("無法建立資料夾：" + dir);
        }
    }

    public PlayerData load(Player p) {
        PlayerData d = new PlayerData(p.getUniqueId());
        File f = file(p.getUniqueId());
        if (f.exists()) {
            d.load(YamlConfiguration.loadConfiguration(f));
        }
        d.name = p.getName();
        cache.put(p.getUniqueId(), d);
        return d;
    }

    public PlayerData get(Player p) {
        return cache.get(p.getUniqueId());
    }

    public void save(PlayerData d) {
        YamlConfiguration c = new YamlConfiguration();
        d.save(c);
        try {
            c.save(file(d.uuid));
        } catch (IOException e) {
            plugin.getLogger().warning("存檔失敗 " + d.uuid + "：" + e.getMessage());
        }
    }

    public void unload(Player p) {
        PlayerData d = cache.remove(p.getUniqueId());
        if (d != null) save(d);
    }

    public void saveAll() {
        for (PlayerData d : cache.values()) save(d);
    }

    private File file(UUID id) {
        return new File(dir, id + ".yml");
    }
}
