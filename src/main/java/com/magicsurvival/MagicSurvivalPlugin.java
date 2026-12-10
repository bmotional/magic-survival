package com.magicsurvival;

import com.magicsurvival.command.AdminCommand;
import com.magicsurvival.core.CityService;
import com.magicsurvival.core.MagicCircle;
import com.magicsurvival.core.SidebarService;
import com.magicsurvival.core.StatsService;
import com.magicsurvival.data.DataStore;
import com.magicsurvival.data.PlayerData;
import com.magicsurvival.listener.CircleListener;
import com.magicsurvival.listener.CombatListener;
import com.magicsurvival.listener.PlayerListener;
import com.magicsurvival.ui.ElementMenu;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

public final class MagicSurvivalPlugin extends JavaPlugin {
    private DataStore data;
    private StatsService stats;
    private CityService city;
    private com.magicsurvival.core.DamageService damage;
    private com.magicsurvival.core.CombatService combat;
    private com.magicsurvival.core.WheelService wheel;
    private com.magicsurvival.ui.GameMenus menus;
    private com.magicsurvival.core.DungeonService dungeon;
    private com.magicsurvival.core.FortressService fort;
    private SidebarService sidebar;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        MagicCircle.init(this);
        data = new DataStore(this);
        stats = new StatsService(this);
        damage = new com.magicsurvival.core.DamageService(this);
        combat = new com.magicsurvival.core.CombatService(this);
        wheel = new com.magicsurvival.core.WheelService(this);
        menus = new com.magicsurvival.ui.GameMenus(this);
        Bukkit.getPluginManager().registerEvents(menus, this);
        dungeon = new com.magicsurvival.core.DungeonService(this);
        Bukkit.getPluginManager().registerEvents(dungeon, this);
        fort = new com.magicsurvival.core.FortressService(this);
        Bukkit.getPluginManager().registerEvents(fort, this);
        city = new CityService(this);
        sidebar = new SidebarService(this);

        Bukkit.getPluginManager().registerEvents(new PlayerListener(this), this);
        Bukkit.getPluginManager().registerEvents(new CombatListener(this), this);
        Bukkit.getPluginManager().registerEvents(new CircleListener(this), this);

        AdminCommand cmd = new AdminCommand(this);
        for (String name : new String[]{"ms", "element", "circle", "progress", "hud"}) {
            if (getCommand(name) != null) {
                getCommand(name).setExecutor(cmd);
                getCommand(name).setTabCompleter(cmd);
            }
        }

        Bukkit.getScheduler().runTaskTimer(this, stats::tick, 5L, 5L);
        Bukkit.getScheduler().runTaskTimer(this, sidebar::updateAll, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, data::saveAll, 6000L, 6000L);

        // 支援 /reload：已在線的玩家重新建立資料
        for (Player p : Bukkit.getOnlinePlayers()) setupPlayer(p);
        getLogger().info("MagicSurvival 已啟用。");
    }

    @Override
    public void onDisable() {
        if (menus != null) menus.shutdown();
        if (dungeon != null) dungeon.shutdown();
        if (data != null) data.saveAll();
    }

    /** 玩家進入時的初始化。 */
    public void setupPlayer(Player p) {
        menus.restoreStash(p);
        PlayerData d = data.load(p);
        MagicCircle.dedupe(p);
        sidebar.create(p);
        stats.sync(p, d);
        if (!d.visited || d.element.isEmpty()) {
            d.visited = true;
            city.teleportToCity(p);
        }
        if (d.element.isEmpty()) {
            Bukkit.getScheduler().runTaskLater(this, () -> {
                PlayerData now = data.get(p);
                if (p.isOnline() && now != null && now.element.isEmpty()) {
                    ElementMenu.open(this, p);
                }
            }, 20L);
        }
    }

    public DataStore data() { return data; }
    public StatsService stats() { return stats; }
    public com.magicsurvival.core.DamageService damage() { return damage; }
    public com.magicsurvival.core.CombatService combat() { return combat; }
    public com.magicsurvival.core.WheelService wheel() { return wheel; }
    public com.magicsurvival.ui.GameMenus menus() { return menus; }
    public com.magicsurvival.core.DungeonService dungeon() { return dungeon; }
    public com.magicsurvival.core.FortressService fort() { return fort; }
    public CityService city() { return city; }
    public SidebarService sidebar() { return sidebar; }
}
