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
    private com.magicsurvival.core.TestKitService testKit;
    private com.magicsurvival.core.FortressService fort;
    private SidebarService sidebar;
    private com.magicsurvival.core.StoryService story;
    private com.magicsurvival.core.WorldTreeService worldTree;
    private com.magicsurvival.core.CityBuilder cityBuilder;
    private com.magicsurvival.core.AltarService altars;
    private com.magicsurvival.core.DummyService dummies;
    private com.magicsurvival.core.TargetBarService targetBar;
    private com.magicsurvival.core.DeathService death;
    private com.magicsurvival.core.WildService wild;
    private com.magicsurvival.core.ArmorService armor;
    private com.magicsurvival.core.GuideService guide;
    private com.magicsurvival.core.BackupService backup;
    private com.magicsurvival.core.PregenService pregen;
    private com.magicsurvival.core.EndService end;
    private com.magicsurvival.ui.BarterMenu barter;
    private com.magicsurvival.world.ZoneService zones;
    private com.magicsurvival.world.LandmarkService landmarks;

    @Override
    public void onEnable() {
        saveDefaultConfig();
        MagicCircle.init(this);
        com.magicsurvival.core.Gems.init(this);
        data = new DataStore(this);
        stats = new StatsService(this);
        damage = new com.magicsurvival.core.DamageService(this);
        combat = new com.magicsurvival.core.CombatService(this);
        wheel = new com.magicsurvival.core.WheelService(this);
        menus = new com.magicsurvival.ui.GameMenus(this);
        Bukkit.getPluginManager().registerEvents(menus, this);
        Bukkit.getPluginManager().registerEvents(new com.magicsurvival.core.Labels(), this);   // 舊標字換成清楚的新樣式
        dungeon = new com.magicsurvival.core.DungeonService(this);
        Bukkit.getPluginManager().registerEvents(dungeon, this);
        testKit = new com.magicsurvival.core.TestKitService(this);
        Bukkit.getPluginManager().registerEvents(testKit, this);
        fort = new com.magicsurvival.core.FortressService(this);
        Bukkit.getPluginManager().registerEvents(fort, this);
        ruins = new com.magicsurvival.core.RuinService(this);
        Bukkit.getPluginManager().registerEvents(ruins, this);
        city = new CityService(this);
        cityBuilder = new com.magicsurvival.core.CityBuilder(this);
        altars = new com.magicsurvival.core.AltarService(this);
        Bukkit.getPluginManager().registerEvents(altars, this);
        targetBar = new com.magicsurvival.core.TargetBarService(this);
        death = new com.magicsurvival.core.DeathService(this);
        wild = new com.magicsurvival.core.WildService(this);
        gear = new com.magicsurvival.core.GearService(this);
        Bukkit.getPluginManager().registerEvents(gear, this);
        armor = new com.magicsurvival.core.ArmorService(this);
        armor.start();
        gear.start();
        guide = new com.magicsurvival.core.GuideService(this);
        Bukkit.getPluginManager().registerEvents(guide, this);
        guide.start();
        dummies = new com.magicsurvival.core.DummyService(this);
        Bukkit.getPluginManager().registerEvents(dummies, this);
        Bukkit.getPluginManager().registerEvents(cityBuilder, this);
        sidebar = new SidebarService(this);
        story = new com.magicsurvival.core.StoryService(this);
        Bukkit.getPluginManager().registerEvents(story, this);
        story.start();
        // 副本限定效果的總清除與保險（任何方式離開副本都清掉，登入、重生、換世界時再檢查一次）
        guard = new com.magicsurvival.core.InstanceGuard(this);
        Bukkit.getPluginManager().registerEvents(guard, this);
        worldTree = new com.magicsurvival.core.WorldTreeService(this);
        Bukkit.getPluginManager().registerEvents(worldTree, this);
        worldTree.start();

        Bukkit.getPluginManager().registerEvents(new PlayerListener(this), this);
        Bukkit.getPluginManager().registerEvents(new CombatListener(this), this);
        Bukkit.getPluginManager().registerEvents(new CircleListener(this), this);
        Bukkit.getPluginManager().registerEvents(death, this);
        death.start();
        Bukkit.getPluginManager().registerEvents(wild, this);
        wild.start();
        com.magicsurvival.core.BossVisual.cleanup(this);

        AdminCommand cmd = new AdminCommand(this);
        for (String name : new String[]{"ms", "element", "circle", "progress", "hud", "wild", "items", "leave", "journal"}) {
            if (getCommand(name) != null) {
                getCommand(name).setExecutor(cmd);
                getCommand(name).setTabCompleter(cmd);
            }
        }

        Bukkit.getScheduler().runTaskTimer(this, stats::tick, 5L, 5L);
        Bukkit.getScheduler().runTaskTimer(this, () -> com.magicsurvival.core.Auras.tick(this), 100L, 100L);
        Bukkit.getScheduler().runTaskTimer(this, sidebar::updateAll, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(this, data::saveAll, 6000L, 6000L);
        // 保險：魔法陣不見（被其他模組或操作弄丟）時自動補一個。連續兩次檢查（約 6 秒）都沒有才補，
        // 且開著容器畫面或手上拿著東西時不補，避免把「暫時在游標上」的魔法陣當成遺失。
        final java.util.Set<java.util.UUID> missing = new java.util.HashSet<>();
        Bukkit.getScheduler().runTaskTimer(this, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                var gm = p.getGameMode();
                boolean busy = p.getOpenInventory().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING
                        || (p.getOpenInventory().getCursor() != null && !p.getOpenInventory().getCursor().getType().isAir());
                if (data.get(p) == null || busy || gm == org.bukkit.GameMode.CREATIVE || gm == org.bukkit.GameMode.SPECTATOR
                        || com.magicsurvival.core.MagicCircle.has(p)) {
                    missing.remove(p.getUniqueId());
                    continue;
                }
                if (missing.add(p.getUniqueId())) continue;
                missing.remove(p.getUniqueId());
                com.magicsurvival.core.MagicCircle.giveIfMissing(p);
                p.sendMessage(net.kyori.adventure.text.Component.text("魔法陣不見了，已補發一個。", net.kyori.adventure.text.format.NamedTextColor.GOLD));
            }
        }, 60L, 60L);

        cityBuilder.start();

        // 封測前：世界備份、預先生成、移除終界龍、黃金交易品
        barter = new com.magicsurvival.ui.BarterMenu(this);
        // 商人交易畫面與裝備欄按鈕（2026-12-13）
        shop = new com.magicsurvival.ui.TradeShop(this);
        Bukkit.getPluginManager().registerEvents(shop, this);
        equipButton = new com.magicsurvival.ui.EquipButton(this);
        Bukkit.getPluginManager().registerEvents(equipButton, this);
        backup = new com.magicsurvival.core.BackupService(this);
        backup.start();
        pregen = new com.magicsurvival.core.PregenService(this);
        pregen.start();
        // 小地圖已拿掉（暫不考慮）；只清掉舊版發出去的地圖物品
        var minimapCleanup = new com.magicsurvival.core.MinimapCleanup(this);
        Bukkit.getPluginManager().registerEvents(minimapCleanup, this);
        minimapCleanup.start();
        end = new com.magicsurvival.core.EndService(this);
        Bukkit.getPluginManager().registerEvents(end, this);
        end.start();

        // 世界生成：元素生態域、地標建築、地形奇觀（只影響之後新生成的區塊）
        zones = new com.magicsurvival.world.ZoneService(this);
        Bukkit.getPluginManager().registerEvents(zones, this);
        landmarks = new com.magicsurvival.world.LandmarkService(this);
        Bukkit.getPluginManager().registerEvents(landmarks, this);

        // 支援 /reload：已在線的玩家重新建立資料
        for (Player p : Bukkit.getOnlinePlayers()) setupPlayer(p);
        getLogger().info("MagicSurvival 已啟用。");
    }

    @Override
    public void onDisable() {
        com.magicsurvival.core.FogFx.clearAll();
        com.magicsurvival.core.SkillFx.clearAll();
        com.magicsurvival.core.Warn.clearAll();
        if (story != null) story.shutdown();
        if (worldTree != null) worldTree.shutdown();
        if (menus != null) menus.shutdown();
        if (shop != null) shop.shutdown();
        if (dungeon != null) dungeon.shutdown();
        if (ruins != null) ruins.shutdown();
        if (testKit != null) testKit.shutdown();
        if (death != null) death.shutdown();
        if (pregen != null) pregen.shutdown();
        if (landmarks != null) landmarks.shutdown();
        if (data != null) data.saveAll();
    }

    /** 玩家進入時的初始化。 */
    public void setupPlayer(Player p) {
        menus.restoreStash(p);
        PlayerData d = data.load(p);
        story.onJoin(p);
        d = data.get(p);
        MagicCircle.dedupe(p);
        com.magicsurvival.core.Juice.clearBoost(p);       // 位移技能加速中下線的殘留
        sidebar.create(p);
        stats.sync(p, d);
        death.onJoin(p);
        // 還沒通過劇情序章：站到主城傳送門前（序章裡選主修、拿入門寶石）
        boolean needStory = !story.cleared(d);
        if (needStory) {
            d.visited = true;
            story.sendToPortal(p);
            return;
        }
        if (!d.visited || d.element.isEmpty()) {
            d.visited = true;
            city.teleportToCity(p);
        }
        if (!d.element.isEmpty()) guide.giveJournal(p);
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
    public com.magicsurvival.core.TestKitService testKit() { return testKit; }
    public com.magicsurvival.core.FortressService fort() { return fort; }
    private com.magicsurvival.core.RuinService ruins;
    public com.magicsurvival.core.RuinService ruins() { return ruins; }
    public CityService city() { return city; }
    public com.magicsurvival.core.CityBuilder cityBuilder() { return cityBuilder; }
    public com.magicsurvival.core.AltarService altars() { return altars; }
    public com.magicsurvival.core.DummyService dummies() { return dummies; }
    public com.magicsurvival.core.TargetBarService targetBar() { return targetBar; }
    public com.magicsurvival.core.DeathService death() { return death; }
    public com.magicsurvival.core.WildService wild() { return wild; }
    public com.magicsurvival.world.ZoneService zones() { return zones; }
    public com.magicsurvival.world.LandmarkService landmarks() { return landmarks; }
    public com.magicsurvival.core.ArmorService armor() { return armor; }
    private com.magicsurvival.core.GearService gear;
    public com.magicsurvival.core.GearService gear() { return gear; }
    public com.magicsurvival.core.GuideService guide() { return guide; }
    public SidebarService sidebar() { return sidebar; }
    public com.magicsurvival.core.StoryService story() { return story; }
    private com.magicsurvival.core.InstanceGuard guard;
    public com.magicsurvival.core.InstanceGuard guard() { return guard; }

    public com.magicsurvival.core.WorldTreeService worldTree() { return worldTree; }
    public com.magicsurvival.core.BackupService backup() { return backup; }
    public com.magicsurvival.core.PregenService pregen() { return pregen; }
    public com.magicsurvival.ui.BarterMenu barter() { return barter; }
    private com.magicsurvival.ui.TradeShop shop;
    public com.magicsurvival.ui.TradeShop shop() { return shop; }
    private com.magicsurvival.ui.EquipButton equipButton;
    public com.magicsurvival.ui.EquipButton equipButton() { return equipButton; }
}
