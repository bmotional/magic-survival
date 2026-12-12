package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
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
        // 主城不會有怪物：每 5 秒清掉不是 NPC 的生物（防止被帶進來或殘留）
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            World cw = world();
            if (cw == null) return;
            for (org.bukkit.entity.LivingEntity le : cw.getLivingEntities()) {
                if (le instanceof org.bukkit.entity.Player || le instanceof org.bukkit.entity.ArmorStand) continue;
                if (le.getPersistentDataContainer().has(npcKey, PersistentDataType.STRING)) continue;
                le.remove();
            }
        }, 100L, 100L);
        // 固定白天、晴天
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            World cw = world();
            if (cw == null) return;
            cw.setTime(6000);
            if (cw.hasStorm()) cw.setStorm(false);
        }, 100L, 100L);
    }

    public static final String DUNGEON_WORLD = "ms_dungeon";
    public static final String SPIRIT_WORLD = "ms_spirit";
    public static final double SPIRIT_RADIUS = 33;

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

    public boolean isSpirit(World w) {
        return w != null && w.getName().equals(SPIRIT_WORLD);
    }

    /** 靈界：永久共用的空白世界，中間一塊黑暗圓盤，永遠是夜晚。 */
    public World spiritWorld() {
        World w = Bukkit.getWorld(SPIRIT_WORLD);
        if (w == null) {
            try {
                WorldCreator wc = new WorldCreator(SPIRIT_WORLD);
                wc.generator(new VoidGen());
                wc.generateStructures(false);
                w = wc.createWorld();
            } catch (Throwable ex) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "無法建立靈界世界", ex);
                return null;
            }
        }
        if (w == null) return null;
        w.setSpawnFlags(false, false);
        w.setTime(18000);
        w.getWorldBorder().setCenter(0.5, 0.5);
        w.getWorldBorder().setSize(SPIRIT_RADIUS * 2 - 2);
        if (w.getBlockAt(0, 64, 0).getType().isAir()) {
            int r = (int) SPIRIT_RADIUS;
            java.util.Random rnd = new java.util.Random(7);
            for (int x = -r; x <= r; x++) {
                for (int z = -r; z <= r; z++) {
                    double dist = Math.hypot(x, z);
                    if (dist > SPIRIT_RADIUS) continue;
                    org.bukkit.Material m = rnd.nextInt(6) == 0 ? org.bukkit.Material.BLACKSTONE
                            : rnd.nextInt(8) == 0 ? org.bukkit.Material.DEEPSLATE_TILES : org.bukkit.Material.SOUL_SOIL;
                    w.getBlockAt(x, 64, z).setType(m, false);
                    w.getBlockAt(x, 63, z).setType(org.bukkit.Material.DEEPSLATE, false);
                    if (dist > SPIRIT_RADIUS - 1.5 && (x + z) % 5 == 0) w.getBlockAt(x, 65, z).setType(org.bukkit.Material.SOUL_LANTERN, false);
                }
            }
            w.getBlockAt(4, 65, 4).setType(org.bukkit.Material.SOUL_LANTERN, false);
        }
        // 舊版放過營火在出生點，會燒到人：清掉
        if (w.getBlockAt(0, 65, 0).getType() == org.bukkit.Material.SOUL_CAMPFIRE) w.getBlockAt(0, 65, 0).setType(org.bukkit.Material.AIR, false);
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
            boolean found = false, label = false;
            for (Entity e : l.getNearbyEntities(3, 4, 3)) {
                String id = e.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
                if (n.id().equals(id)) found = true;
                if ((n.id() + "_label").equals(id)) label = true;
            }
            if (!found) {
                for (Entity e : l.getNearbyEntities(3, 4, 3)) {
                    String id = e.getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
                    if ((n.id() + "_label").equals(id)) e.remove();
                }
                spawn(w, n);
            } else if (!label) spawnLabel(w, n);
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
            v.setProfession(switch (n.profession()) {
                case "TOOLSMITH" -> Villager.Profession.TOOLSMITH;
                case "CARTOGRAPHER" -> Villager.Profession.CARTOGRAPHER;
                case "FLETCHER" -> Villager.Profession.FLETCHER;
                case "WEAPONSMITH" -> Villager.Profession.WEAPONSMITH;
                case "ARMORER" -> Villager.Profession.ARMORER;
                case "CLERIC" -> Villager.Profession.CLERIC;
                case "MASON" -> Villager.Profession.MASON;
                default -> Villager.Profession.LIBRARIAN;
            });
            v.setGlowing(true);
            v.setCustomNameVisible(false);
            v.setRotation(n.yaw(), 0);
            v.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, n.id());
        });
        spawnLabel(w, n);
    }

    /** 頭上的身分文字：放大、金色粗體、深色底、隔牆也看得到。 */
    private void spawnLabel(World w, CityPlan.Npc n) {
        Location l = new Location(w, n.x(), n.y() + 2.55, n.z());
        w.spawn(l, org.bukkit.entity.TextDisplay.class, t -> {
            t.text(Component.text(n.name(), NamedTextColor.GOLD, net.kyori.adventure.text.format.TextDecoration.BOLD));
            t.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
            t.setSeeThrough(true);
            t.setShadowed(true);
            t.setBackgroundColor(org.bukkit.Color.fromARGB(170, 20, 10, 40));
            t.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(),
                    new org.joml.AxisAngle4f(), new org.joml.Vector3f(1.8f, 1.8f, 1.8f), new org.joml.AxisAngle4f()));
            t.setViewRange(1.5f);
            t.setPersistent(true);
            t.getPersistentDataContainer().set(npcKey, PersistentDataType.STRING, n.id() + "_label");
        });
    }

    @EventHandler
    public void onNpc(PlayerInteractEntityEvent e) {
        String id = e.getRightClicked().getPersistentDataContainer().get(npcKey, PersistentDataType.STRING);
        if (id == null) return;
        e.setCancelled(true);
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        Player pl = e.getPlayer();
        switch (id) {
            case "gem_merchant" -> plugin.shop().open(pl, com.magicsurvival.ui.TradeShop.GEMS);
            case "armor_merchant" -> plugin.shop().open(pl, com.magicsurvival.ui.TradeShop.ARMOR);
            case "stone_merchant" -> plugin.shop().open(pl, com.magicsurvival.ui.TradeShop.STONES);
            case "gold_merchant" -> plugin.shop().open(pl, com.magicsurvival.ui.TradeShop.BARTER);
            case "refiner" -> plugin.menus().openRefiner(pl);
            case "traveler" -> plugin.menus().openTraveler(pl);
            case "hunter", "scout" -> plugin.guide().talk(pl, id);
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

    /** 主城任何人都不能破壞或放置（只有管理員在創造模式例外，方便修整）。 */
    /** 主城與副本世界都鎖住：不能破壞、放置、燒、炸、流水。 */
    private boolean locked(World w) {
        return w != null && (w.getName().equals(WORLD) || w.getName().equals(DUNGEON_WORLD));
    }

    @EventHandler(ignoreCancelled = true)
    public void onFluid(org.bukkit.event.block.BlockFromToEvent e) {
        if (locked(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonOut(org.bukkit.event.block.BlockPistonExtendEvent e) {
        if (locked(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPistonIn(org.bukkit.event.block.BlockPistonRetractEvent e) {
        if (locked(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBlockExplode(org.bukkit.event.block.BlockExplodeEvent e) {
        if (locked(e.getBlock().getWorld())) e.blockList().clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void onSpreadFire(org.bukkit.event.block.BlockSpreadEvent e) {
        if (locked(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onMobChange(org.bukkit.event.entity.EntityChangeBlockEvent e) {
        if (locked(e.getBlock().getWorld()) && !(e.getEntity() instanceof org.bukkit.entity.Player)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteractBlock(org.bukkit.event.player.PlayerInteractEvent e) {
        // 踩踏（耕地、壓力板以外的破壞型互動）與用物品改方塊（打火石、鋤頭、斧頭削皮、骨粉）
        if (e.getClickedBlock() == null || !locked(e.getClickedBlock().getWorld()) || mayBuild(e.getPlayer())) return;
        if (e.getAction() == org.bukkit.event.block.Action.PHYSICAL && e.getClickedBlock().getType() == Material.FARMLAND) { e.setCancelled(true); return; }
        if (e.getAction() == org.bukkit.event.block.Action.RIGHT_CLICK_BLOCK && e.getItem() != null) {
            String t = e.getItem().getType().name();
            if (t.endsWith("_HOE") || t.endsWith("_AXE") || t.endsWith("_SHOVEL") || t.equals("FLINT_AND_STEEL") || t.equals("BONE_MEAL") || t.equals("FIRE_CHARGE")) e.setCancelled(true);
        }
    }

    private boolean mayBuild(org.bukkit.entity.Player p) {
        return p.isOp() && p.getGameMode() == GameMode.CREATIVE;
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (locked(e.getBlock().getWorld()) && !mayBuild(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (locked(e.getBlock().getWorld()) && !mayBuild(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucket(org.bukkit.event.player.PlayerBucketEmptyEvent e) {
        if (locked(e.getBlock().getWorld()) && !mayBuild(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBucketFill(org.bukkit.event.player.PlayerBucketFillEvent e) {
        if (locked(e.getBlock().getWorld()) && !mayBuild(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onIgnite(org.bukkit.event.block.BlockIgniteEvent e) {
        if (locked(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBurn(org.bukkit.event.block.BlockBurnEvent e) {
        if (locked(e.getBlock().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onExplode(org.bukkit.event.entity.EntityExplodeEvent e) {
        if (locked(e.getLocation().getWorld())) e.blockList().clear();
    }

    @EventHandler(ignoreCancelled = true)
    public void onHanging(org.bukkit.event.hanging.HangingBreakByEntityEvent e) {
        if (isCity(e.getEntity().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onFrame(org.bukkit.event.entity.EntityDamageByEntityEvent e) {
        if (isCity(e.getEntity().getWorld()) && !(e.getEntity() instanceof org.bukkit.entity.Player)) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPvp(org.bukkit.event.entity.EntityDamageByEntityEvent e) {
        if (isCity(e.getEntity().getWorld()) && e.getEntity() instanceof org.bukkit.entity.Player) e.setCancelled(true);
    }
}
