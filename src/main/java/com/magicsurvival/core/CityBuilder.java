package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Villager;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;

/** 主城：專用的虛空世界 ms_city，依 CityPlan 蓋出空中浮島，並放置商人 NPC。 */
public class CityBuilder implements Listener {
    public static final String WORLD = "ms_city";
    private static final int PER_TICK = 20000;

    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey npcKey;
    private boolean building = false;

    /** 完全空白的世界。 */
    public static class VoidGen extends ChunkGenerator {
        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, CityPlan.SPAWN_X, CityPlan.SPAWN_Y, CityPlan.SPAWN_Z);
        }
    }

    public CityBuilder(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.npcKey = new NamespacedKey(plugin, "npc");
    }

    public World world() {
        return Bukkit.getWorld(WORLD);
    }

    public boolean isCity(World w) {
        return w != null && w.getName().equals(WORLD);
    }

    /** 啟動時呼叫：確保世界已載入；版本比設定新就（重新）建造。 */
    public void start() {
        World w = ensureWorld();
        if (w == null) return;
        int built = plugin.getConfig().getInt("city.version", 0);
        if (built < CityPlan.VERSION) {
            build(built > 0);
        } else {
            Bukkit.getScheduler().runTaskLater(plugin, this::ensureNpcs, 40L);
        }
        // 固定白天、晴天
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            World cw = world();
            if (cw == null) return;
            cw.setTime(6000);
            if (cw.hasStorm()) cw.setStorm(false);
        }, 100L, 100L);
    }

    public static final String DUNGEON_WORLD = "ms_dungeon";

    /** 副本專用的空白世界（沒有世界邊界、沒有怪物自然生成）。 */
    public World dungeonWorld() {
        World w = Bukkit.getWorld(DUNGEON_WORLD);
        if (w != null) return w;
        try {
            WorldCreator wc = new WorldCreator(DUNGEON_WORLD);
            wc.generator(new VoidGen());
            wc.generateStructures(false);
            w = wc.createWorld();
        } catch (Throwable ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "無法建立副本世界", ex);
            return null;
        }
        return w;
    }

    private World ensureWorld() {
        World w = Bukkit.getWorld(WORLD);
        if (w != null) return w;
        try {
            WorldCreator wc = new WorldCreator(WORLD);
            wc.generator(new VoidGen());
            wc.generateStructures(false);
            w = wc.createWorld();
        } catch (Throwable ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "無法建立主城世界", ex);
            return null;
        }
        if (w != null) {
            w.getWorldBorder().setCenter(0.5, 0.5);
            w.getWorldBorder().setSize(89);
        }
        return w;
    }

    /** 蓋主城。clearFirst＝重建時先清掉舊建築。分批在多個 tick 內完成，避免卡頓。 */
    public void build(boolean clearFirst) {
        if (building) return;
        World w = ensureWorld();
        if (w == null) return;
        building = true;
        w.getWorldBorder().setCenter(0.5, 0.5);
        w.getWorldBorder().setSize(89);
        CityPlan plan = CityPlan.build();
        List<int[]> ops = new ArrayList<>();       // x,y,z,blockDataIndex
        List<BlockData> palette = new ArrayList<>();
        Map<String, Integer> index = new HashMap<>();
        BlockData air = Bukkit.createBlockData(org.bukkit.Material.AIR);
        palette.add(air);
        index.put("AIR|", 0);
        if (clearFirst) {
            for (int x = -47; x <= 47; x++) {
                for (int z = -47; z <= 47; z++) {
                    if (Math.hypot(x, z) > 47) continue;
                    for (int y = 30; y <= 84; y++) ops.add(new int[]{x, y, z, 0});
                }
            }
        }
        plan.emit((x, y, z, mat, data) -> {
            String k = mat + "|" + data;
            Integer i = index.get(k);
            if (i == null) {
                try {
                    BlockData bd = Bukkit.createBlockData("minecraft:" + mat.toLowerCase() + data);
                    i = palette.size();
                    palette.add(bd);
                } catch (Throwable ex) {
                    plugin.getLogger().warning("主城方塊無法建立：" + k + "（" + ex.getMessage() + "），改用石磚。");
                    i = -1;
                }
                index.put(k, i);
            }
            if (i < 0) {
                BlockData fb = Bukkit.createBlockData(org.bukkit.Material.STONE_BRICKS);
                String fk = "FALLBACK|";
                Integer fi = index.get(fk);
                if (fi == null) {
                    fi = palette.size();
                    palette.add(fb);
                    index.put(fk, fi);
                }
                i = fi;
            }
            ops.add(new int[]{x, y, z, i});
        });
        plugin.getLogger().info("開始建造主城：" + ops.size() + " 個方塊。");
        new BukkitRunnable() {
            int pos = 0;

            @Override
            public void run() {
                int end = Math.min(ops.size(), pos + PER_TICK);
                for (; pos < end; pos++) {
                    int[] o = ops.get(pos);
                    w.getBlockAt(o[0], o[1], o[2]).setBlockData(palette.get(o[3]), false);
                }
                if (pos >= ops.size()) {
                    cancel();
                    finish(plan, w);
                }
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    private void finish(CityPlan plan, World w) {
        building = false;
        plugin.city().setCity(new Location(w, CityPlan.SPAWN_X, CityPlan.SPAWN_Y, CityPlan.SPAWN_Z, CityPlan.SPAWN_YAW, 0));
        plugin.getConfig().set("city.radius", 46.0);
        plugin.getConfig().set("city.version", CityPlan.VERSION);
        plugin.saveConfig();
        w.setSpawnLocation((int) CityPlan.SPAWN_X, (int) CityPlan.SPAWN_Y, (int) CityPlan.SPAWN_Z);
        spawnNpcs(plan, w);
        plugin.getLogger().info("主城建造完成。出生點已設為主城。");
    }

    // ------------------------------------------------------------ NPC

    private void spawnNpcs(CityPlan plan, World w) {
        for (Entity e : w.getEntities()) {
            if (e.getPersistentDataContainer().has(npcKey, PersistentDataType.STRING)) e.remove();
        }
        for (CityPlan.Npc n : plan.npcs()) spawn(w, n);
    }

    /** 重新啟動時：缺少的 NPC 補回來。 */
    private void ensureNpcs() {
        World w = world();
        if (w == null) return;
        CityPlan plan = CityPlan.build();
        for (CityPlan.Npc n : plan.npcs()) {
            Location l = new Location(w, n.x(), n.y(), n.z());
            w.getChunkAt(l).load();
            boolean found = false;
            for (Entity e : l.getNearbyEntities(3, 3, 3)) {
                String id = e.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
                if (n.id().equals(id)) found = true;
            }
            if (!found) spawn(w, n);
        }
    }

    private void spawn(World w, CityPlan.Npc n) {
        Location l = new Location(w, n.x(), n.y(), n.z(), n.yaw(), 0);
        w.getChunkAt(l).load();
        w.spawn(l, Villager.class, v -> {
            v.setAI(false);
            v.setInvulnerable(true);
            v.setSilent(true);
            v.setPersistent(true);
            v.setRemoveWhenFarAway(false);
            v.setCollidable(false);
            v.setProfession("TOOLSMITH".equals(n.profession()) ? Villager.Profession.TOOLSMITH
                    : "CARTOGRAPHER".equals(n.profession()) ? Villager.Profession.CARTOGRAPHER : Villager.Profession.LIBRARIAN);
            v.customName(Component.text(n.name(), NamedTextColor.GOLD));
            v.setCustomNameVisible(true);
            v.setRotation(n.yaw(), 0);
            v.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, n.id());
        });
    }

    @EventHandler
    public void onNpc(PlayerInteractEntityEvent e) {
        String id = e.getRightClicked().getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
        if (id == null) return;
        e.setCancelled(true);
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        switch (id) {
            case "gem_merchant" -> plugin.menus().openMerchant(e.getPlayer());
            case "refiner" -> plugin.menus().openRefiner(e.getPlayer());
            case "traveler" -> plugin.menus().openTraveler(e.getPlayer());
            default -> { }
        }
    }

    // ------------------------------------------------------------ 保護

    /** 主城裡不會自然生怪。 */
    @EventHandler
    public void onSpawn(CreatureSpawnEvent e) {
        String wn = e.getLocation().getWorld().getName();
        if (!wn.equals(WORLD) && !wn.equals(DUNGEON_WORLD)) return;
        if (e.getSpawnReason() == CreatureSpawnEvent.SpawnReason.CUSTOM) return;
        e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (isCity(e.getBlock().getWorld()) && e.getPlayer().getGameMode() != GameMode.CREATIVE) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (isCity(e.getBlock().getWorld()) && e.getPlayer().getGameMode() != GameMode.CREATIVE) e.setCancelled(true);
    }
}
