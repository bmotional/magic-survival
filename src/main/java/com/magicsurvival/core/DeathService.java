package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.attribute.Attribute;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerArmorStandManipulateEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * 野外死亡系統（設計書第 8 節）：倒地 → 死亡留下屍體並進入靈界 → 他人長按屍體救回，或在靈界殺滿怪物回主城。
 * 物品安全：進靈界前先把整個背包寫成檔案（deathstash/UUID.bin），確認寫入成功才清空背包；
 * 只有確實還給玩家之後才刪檔。上線時若發現殘留的檔案而玩家不在靈界，會自動還原。
 */
public final class DeathService implements Listener {
    private static final long PULL_MS = 3000;      // 拉起倒地者：按住潛行
    private static final long REVIVE_MS = 3000;    // 救屍體：手持魔法陣按住潛行
    private static final double REACH = 2.8;
    private static final double REVIVE_MANA_FRAC = 0.30;   // 【暫定】
    private static final long DOWN_MS_DEFAULT = 40_000;
    private static final long WINDOW_MS = 10_000;          // 死前 10 秒內打過算助攻

    private final MagicSurvivalPlugin plugin;
    private final File dir;
    private final NamespacedKey corpseKey;
    private final NamespacedKey spiritMobKey;
    private final Random rng = new Random();

    private static final class Down {
        long until;
        BossBar bar;
    }

    private static final class Progress {
        UUID target;
        long since;
    }

    private final Map<UUID, Down> downed = new HashMap<>();
    private final Map<UUID, Progress> pulling = new HashMap<>();
    private final Map<UUID, Progress> reviving = new HashMap<>();
    private final Map<UUID, Location> lastSafe = new HashMap<>();
    private final Map<UUID, BossBar> spiritBars = new HashMap<>();
    private final Map<UUID, Map<UUID, Long>> hits = new HashMap<>();
    private final Map<UUID, Long> hintAt = new HashMap<>();
    private int tickCount = 0;
    private final Map<UUID, org.bukkit.block.Block> barriers = new HashMap<>();
    private final Map<UUID, String> pullInfo = new HashMap<>();
    private final File barrierFile;

    public DeathService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "deathstash");
        dir.mkdirs();
        this.barrierFile = new File(dir, "barriers.txt");
        this.corpseKey = new NamespacedKey(plugin, "corpse");
        this.spiritMobKey = new NamespacedKey(plugin, "spirit_mob");
    }

    // ------------------------------------------------------------ 狀態查詢

    public boolean isDowned(Player p) {
        return downed.containsKey(p.getUniqueId());
    }

    public boolean inSpirit(Player p) {
        PlayerData d = plugin.data().get(p);
        return d != null && d.spirit;
    }

    /** 倒地或在靈界：不能回城、傳送、組隊攻堅。 */
    public boolean blocked(Player p) {
        return isDowned(p) || inSpirit(p);
    }

    public boolean isSpiritMob(Entity e) {
        return e.getPersistentDataContainer().has(spiritMobKey, PersistentDataType.BYTE);
    }

    private long downMs() {
        return (long) (plugin.getConfig().getDouble("death.down-seconds", 40) * 1000);
    }

    private int quota(PlayerData d) {
        int lo = plugin.getConfig().getInt("death.quota-min", 20);
        int hi = plugin.getConfig().getInt("death.quota-max", 200);
        double per = plugin.getConfig().getDouble("death.quota-per-xp", 3.0);
        return (int) Math.max(lo, Math.min(hi, lo + d.xpTotal * per));
    }

    // ------------------------------------------------------------ 死亡入口

    /** 玩家虛擬血量歸零時呼叫（CityService.onDeath）。回傳 true＝已處理。 */
    public boolean onDeath(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return false;
        World w = p.getWorld();
        if (plugin.cityBuilder().isCity(w) || w.getName().equals(CityBuilder.DUNGEON_WORLD)) return false;
        if (plugin.cityBuilder().isSpirit(w) || d.spirit) {
            // 靈界死亡：不倒地、不留屍體，原地重生，進度保留
            d.hp = d.maxHp();
            d.mana = d.maxMana();
            d.invulnUntilMs = System.currentTimeMillis() + 3000;
            plugin.stats().sync(p, d);
            for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
            p.teleport(spiritSpawn());
            p.sendMessage(Component.text("你在靈界倒下了，但進度保留。", NamedTextColor.GRAY));
            return true;
        }
        if (downed.containsKey(p.getUniqueId())) {
            die(p, false);
            return true;
        }
        if (p.getLocation().getY() < w.getMinHeight() + 2) {
            die(p, false);   // 虛空直接判死（暫定）
            return true;
        }
        down(p, d);
        return true;
    }

    private void down(Player p, PlayerData d) {
        Auras.setSuspended(p, d, true);
        Down st = new Down();
        st.until = System.currentTimeMillis() + downMs();
        st.bar = BossBar.bossBar(Component.text("倒地中", NamedTextColor.RED), 1f, BossBar.Color.RED, BossBar.Overlay.PROGRESS);
        p.showBossBar(st.bar);
        downed.put(p.getUniqueId(), st);
        plugin.guide().hint(p, "down");
        plugin.city().cancelCast(p, null);
        plugin.combat().deselect(p);
        plugin.wheel().close(p);
        p.closeInventory();
        double frac = plugin.getConfig().getDouble("death.down-hp-fraction", 0.3);
        d.hp = Math.max(1, d.maxHp() * frac);
        d.mana = 0;
        d.lastCombatMs = 0;
        plugin.stats().sync(p, d);
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 20 * 120, 4, false, false, false));
        p.setGlowing(true);
        try { p.setPose(Pose.SWIMMING, true); } catch (Throwable ignored) { }
        placeBarrier(p);
        p.showTitle(Title.title(Component.text("你倒下了", NamedTextColor.DARK_RED),
                Component.text("等待隊友拉起（" + (downMs() / 1000) + " 秒）", NamedTextColor.GRAY)));
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_DEATH, 0.8f, 0.8f);
        for (Player q : p.getWorld().getPlayers()) {
            if (q != p && q.getLocation().distanceSquared(p.getLocation()) < 40 * 40) {
                q.sendMessage(Component.text(p.getName() + " 倒下了！靠近他按住 Shift 約 3 秒可以拉起。", NamedTextColor.RED));
            }
        }
    }

    private void clearDown(Player p) {
        Down st = downed.remove(p.getUniqueId());
        if (st != null) p.hideBossBar(st.bar);
        p.removePotionEffect(PotionEffectType.SLOWNESS);
        p.setGlowing(false);
        try { p.setPose(Pose.STANDING, false); } catch (Throwable ignored) { }
        removeBarrier(p.getUniqueId());
        pullInfo.remove(p.getUniqueId());
    }

    /** 頭上放一格看不見的屏障，讓伺服器與所有人的畫面都真的進入趴著（爬行）姿勢。 */
    private void placeBarrier(Player p) {
        org.bukkit.block.Block head = p.getLocation().getBlock().getRelative(0, 1, 0);
        if (!head.getType().isAir()) return;
        head.setType(Material.BARRIER, false);
        barriers.put(p.getUniqueId(), head);
        saveBarriers();
    }

    private void removeBarrier(UUID id) {
        org.bukkit.block.Block b = barriers.remove(id);
        if (b != null && b.getType() == Material.BARRIER) b.setType(Material.AIR, false);
        saveBarriers();
    }

    private void saveBarriers() {
        try {
            StringBuilder sb = new StringBuilder();
            for (org.bukkit.block.Block b : barriers.values()) {
                sb.append(b.getWorld().getName()).append(',').append(b.getX()).append(',').append(b.getY()).append(',').append(b.getZ()).append('\n');
            }
            Files.writeString(barrierFile.toPath(), sb.toString());
        } catch (Throwable ignored) { }
    }

    /** 啟動時清掉上次當機留下的屏障。 */
    private void cleanBarriers() {
        if (!barrierFile.exists()) return;
        try {
            for (String line : Files.readAllLines(barrierFile.toPath())) {
                String[] a = line.split(",");
                if (a.length != 4) continue;
                World w = Bukkit.getWorld(a[0]);
                if (w == null) continue;
                var b = w.getBlockAt(Integer.parseInt(a[1]), Integer.parseInt(a[2]), Integer.parseInt(a[3]));
                if (b.getType() == Material.BARRIER) b.setType(Material.AIR, false);
            }
            Files.writeString(barrierFile.toPath(), "");
        } catch (Throwable ignored) { }
    }

    /** 伺服器關閉：把所有倒地屏障拿掉。 */
    public void shutdown() {
        for (UUID id : new java.util.ArrayList<>(barriers.keySet())) removeBarrier(id);
    }

    /** 被拉起：恢復部分血量，短暫無敵。 */
    public void pullUp(Player p) {
        if (!isDowned(p)) return;
        clearDown(p);
        PlayerData d = plugin.data().get(p);
        if (d != null) {
            Auras.setSuspended(p, d, false);
            d.hp = Math.max(d.hp, d.maxHp() * 0.4);
            d.mana = d.maxMana() * 0.3;
            d.invulnUntilMs = System.currentTimeMillis() + 3000;
            plugin.stats().sync(p, d);
        }
        p.sendMessage(Component.text("你被拉起來了！", NamedTextColor.GREEN));
        p.getWorld().spawnParticle(Particle.TOTEM_OF_UNDYING, p.getLocation().add(0, 1, 0), 25, 0.4, 0.6, 0.4, 0.2);
        p.playSound(p.getLocation(), Sound.ITEM_TOTEM_USE, 0.6f, 1.4f);
    }

    // ------------------------------------------------------------ 真正死亡 → 靈界

    private void die(Player p, boolean quitting) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        clearDown(p);
        Auras.setSuspended(p, d, true);
        plugin.armor().onDeath(p);
        Location at = p.getLocation().clone();
        Location safe = lastSafe.get(p.getUniqueId());
        if (at.getY() < p.getWorld().getMinHeight() + 2 && safe != null) at = safe.clone();
        if (!saveStash(p, at)) {
            // 存檔失敗：絕對不清背包。讓玩家在原地復活，下次再試。
            d.hp = d.maxHp();
            d.invulnUntilMs = System.currentTimeMillis() + 5000;
            plugin.stats().sync(p, d);
            p.sendMessage(Component.text("系統無法保管你的物品，這次死亡取消（物品沒有丟失）。請回報管理員。", NamedTextColor.RED));
            return;
        }
        p.closeInventory();
        p.setItemOnCursor(null);
        java.util.List<ItemStack> gems = new java.util.ArrayList<>();
        for (ItemStack it : p.getInventory().getContents()) {
            if (it != null && Gems.is(it)) gems.add(it.clone());
        }
        p.getInventory().clear();
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        MagicCircle.giveIfMissing(p);
        // 技能寶石帶進靈界（保管檔裡的原件在出靈界時會整個取代背包，所以不會多出來）
        for (ItemStack g : gems) p.getInventory().addItem(g);
        d.spirit = true;
        d.spiritTotal = quota(d);
        d.spiritLeft = d.spiritTotal;
        d.hp = d.maxHp();
        d.mana = d.maxMana();
        d.lastCombatMs = 0;
        d.invulnUntilMs = System.currentTimeMillis() + 3000;
        plugin.data().save(d);          // 死亡的瞬間就寫入存檔
        plugin.stats().sync(p, d);
        plugin.city().cancelCast(p, null);
        plugin.combat().deselect(p);
        spawnCorpse(p.getUniqueId(), p.getName(), at);
        for (Player q : at.getWorld().getPlayers()) {
            if (q != p && q.getLocation().distanceSquared(at) < 60 * 60) {
                q.sendMessage(Component.text(p.getName() + " 死亡了。手持魔法陣、靠近屍體按住 Shift 可以救回（需要魔力）。", NamedTextColor.RED));
            }
        }
        if (quitting) return;       // 下線中：下次上線時自動傳進靈界
        enterSpirit(p, d);
    }

    private void enterSpirit(Player p, PlayerData d) {
        p.teleport(spiritSpawn());
        plugin.guide().hint(p, "spirit");
        p.showTitle(Title.title(Component.text("你進入了靈界", NamedTextColor.DARK_PURPLE),
                Component.text("擊殺 " + d.spiritLeft + " 隻亡魂才能回到主城（或等人救你）", NamedTextColor.GRAY)));
        p.sendMessage(Component.text("靈界：魔法陣和技能寶石跟著你，其他物品都安全保管。殺滿亡魂回主城（損失 10% 金幣），或等隊友救你。", NamedTextColor.LIGHT_PURPLE));
    }

    private Location spiritSpawn() {
        World w = plugin.cityBuilder().spiritWorld();
        return new Location(w, 0.5, 65, 0.5);
    }

    // ------------------------------------------------------------ 物品保管

    private File binFile(UUID id) { return new File(dir, id + ".bin"); }
    private File metaFile(UUID id) { return new File(dir, id + ".yml"); }

    private boolean saveStash(Player p, Location at) {
        try {
            ItemStack[] src = p.getInventory().getContents();
            ItemStack[] items = new ItemStack[src.length];
            for (int i = 0; i < src.length; i++) items[i] = src[i] == null ? new ItemStack(Material.AIR) : src[i];
            byte[] bytes = ItemStack.serializeItemsAsBytes(items);
            File bin = binFile(p.getUniqueId());
            File tmp = new File(dir, p.getUniqueId() + ".bin.tmp");
            Files.write(tmp.toPath(), bytes);
            Files.move(tmp.toPath(), bin.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            if (!bin.exists() || bin.length() == 0) return false;
            YamlConfiguration y = new YamlConfiguration();
            y.set("world", at.getWorld().getName());
            y.set("x", at.getX());
            y.set("y", at.getY());
            y.set("z", at.getZ());
            y.set("name", p.getName());
            y.save(metaFile(p.getUniqueId()));
            return true;
        } catch (Throwable ex) {
            plugin.getLogger().severe("保管物品失敗：" + ex.getMessage());
            return false;
        }
    }

    /** 把保管的物品還給玩家（取代目前背包）。成功才刪檔。 */
    private boolean restoreStash(Player p) {
        File bin = binFile(p.getUniqueId());
        if (!bin.exists()) return false;
        try {
            ItemStack[] items = ItemStack.deserializeItemsFromBytes(Files.readAllBytes(bin.toPath()));
            var inv = p.getInventory();
            inv.clear();
            inv.setContents(java.util.Arrays.copyOf(items, Math.min(items.length, inv.getContents().length)));
            MagicCircle.dedupe(p);
            MagicCircle.giveIfMissing(p);
            bin.delete();
            metaFile(p.getUniqueId()).delete();
            return true;
        } catch (Throwable ex) {
            plugin.getLogger().severe("還原物品失敗（檔案保留 " + bin.getPath() + "）：" + ex.getMessage());
            return false;
        }
    }

    // ------------------------------------------------------------ 屍體

    private Location corpseLoc(UUID id) {
        File f = metaFile(id);
        if (!f.exists()) return null;
        YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
        World w = Bukkit.getWorld(y.getString("world", ""));
        if (w == null) return null;
        return new Location(w, y.getDouble("x"), y.getDouble("y"), y.getDouble("z"));
    }

    private ArmorStand findCorpse(UUID owner, Location at) {
        if (at == null || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return null;
        for (Entity e : at.getWorld().getNearbyEntities(at, 3, 4, 3)) {
            if (e instanceof ArmorStand a) {
                String o = a.getPersistentDataContainer().get(corpseKey, PersistentDataType.STRING);
                if (owner.toString().equals(o)) return a;
            }
        }
        return null;
    }

    private void spawnCorpse(UUID owner, String name, Location at) {
        if (findCorpse(owner, at) != null) return;
        ArmorStand a = at.getWorld().spawn(at.clone().add(0, 0.0, 0), ArmorStand.class, as -> {
            as.setGravity(false);
            as.setInvulnerable(true);
            as.setArms(false);
            as.setBasePlate(false);
            as.setPersistent(false);
            as.setCustomNameVisible(true);
            as.customName(Component.text(name + " 的屍體", NamedTextColor.GRAY));
            as.setGlowing(true);
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            if (head.getItemMeta() instanceof SkullMeta sm) {
                sm.setOwningPlayer(Bukkit.getOfflinePlayer(owner));
                head.setItemMeta(sm);
            }
            as.getEquipment().setHelmet(head);
            as.getPersistentDataContainer().set(corpseKey, PersistentDataType.STRING, owner.toString());
        });
        a.setRotation(rng.nextFloat() * 360f, 0);
    }

    private void removeCorpse(UUID owner) {
        Location at = corpseLoc(owner);
        ArmorStand a = findCorpse(owner, at);
        if (a != null) a.remove();
    }

    /** 啟動後、區塊重新載入後，都靠這裡把屍體補回來（屍體實體不存檔，檔案才是真相）。 */
    private void maintainCorpses() {
        File[] files = dir.listFiles((d, n) -> n.endsWith(".yml"));
        if (files == null) return;
        for (File f : files) {
            String n = f.getName();
            UUID id;
            try { id = UUID.fromString(n.substring(0, n.length() - 4)); } catch (Exception ex) { continue; }
            Location at = corpseLoc(id);
            if (at == null || !at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) continue;
            if (findCorpse(id, at) == null) {
                YamlConfiguration y = YamlConfiguration.loadConfiguration(f);
                spawnCorpse(id, y.getString("name", "玩家"), at);
            }
            at.getWorld().spawnParticle(Particle.SOUL, at.clone().add(0, 1.0, 0), 4, 0.3, 0.5, 0.3, 0.01);
        }
    }

    // ------------------------------------------------------------ 救回與完成靈界

    /** 其他玩家救回：在屍體處復活。 */
    public boolean revive(UUID ownerId) {
        Player owner = Bukkit.getPlayer(ownerId);
        PlayerData d = owner == null ? null : plugin.data().get(owner);
        if (owner == null || d == null || !d.spirit) return false;
        Location at = corpseLoc(ownerId);
        if (at == null) return false;
        removeCorpse(ownerId);
        owner.teleport(at.clone().add(0, 0.3, 0));
        if (!restoreStash(owner)) {
            owner.sendMessage(Component.text("還原物品時發生問題，檔案已保留，請聯絡管理員。", NamedTextColor.RED));
        }
        endSpirit(owner, d);
        d.hp = d.maxHp() * 0.5;
        d.mana = d.maxMana() * 0.3;
        d.invulnUntilMs = System.currentTimeMillis() + 4000;
        plugin.stats().sync(owner, d);
        owner.setGlowing(true);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (owner.isOnline()) owner.setGlowing(false); }, 40L);
        owner.sendMessage(Component.text("有人把你救回來了！", NamedTextColor.GREEN));
        owner.playSound(owner.getLocation(), Sound.ITEM_TOTEM_USE, 0.8f, 1.2f);
        plugin.data().save(d);
        return true;
    }

    private void endSpirit(Player p, PlayerData d) {
        Auras.setSuspended(p, d, false);
        d.spirit = false;
        d.spiritLeft = 0;
        d.spiritTotal = 0;
        BossBar b = spiritBars.remove(p.getUniqueId());
        if (b != null) p.hideBossBar(b);
    }

    private void finishQuota(Player p, PlayerData d) {
        removeCorpse(p.getUniqueId());
        plugin.city().teleportToCity(p);
        if (!restoreStash(p)) {
            p.sendMessage(Component.text("還原物品時發生問題，檔案已保留，請聯絡管理員。", NamedTextColor.RED));
        }
        endSpirit(p, d);
        long lost = d.gold / 10;
        d.gold -= lost;
        d.hp = d.maxHp();
        d.mana = d.maxMana();
        plugin.stats().sync(p, d);
        plugin.data().save(d);
        p.sendMessage(Component.text("你完成了靈界的試煉，回到了主城。損失 " + lost + " 金幣（10%）。", NamedTextColor.GOLD));
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.3f);
    }

    // ------------------------------------------------------------ 管理測試用

    public String adminSetLeft(Player p, int n) {
        PlayerData d = plugin.data().get(p);
        if (d == null || !d.spirit) return "你不在靈界。";
        d.spiritLeft = Math.max(0, n);
        if (d.spiritLeft == 0) finishQuota(p, d);
        return null;
    }

    /** 模擬被別人救：把自己的屍體當成被救起。 */
    public String adminRescueSelf(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null || !d.spirit) return "你不在靈界。";
        return revive(p.getUniqueId()) ? null : "找不到屍體。";
    }

    public String adminDown(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return "沒有資料。";
        if (isDowned(p)) return "已經倒地。";
        if (d.spirit) return "你在靈界，不會倒地。";
        d.hp = 0;
        plugin.city().onDeath(p);
        return null;
    }

    // ------------------------------------------------------------ 擊殺計數（靈界）

    public void noteHit(Player src, LivingEntity target) {
        if (!isSpiritMob(target)) return;
        hits.computeIfAbsent(target.getUniqueId(), k -> new HashMap<>()).put(src.getUniqueId(), System.currentTimeMillis());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onMobDeath(EntityDeathEvent e) {
        if (!isSpiritMob(e.getEntity())) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        Map<UUID, Long> h = hits.remove(e.getEntity().getUniqueId());
        long now = System.currentTimeMillis();
        java.util.Set<UUID> credit = new java.util.HashSet<>();
        if (h != null) {
            for (Map.Entry<UUID, Long> en : h.entrySet()) if (now - en.getValue() <= WINDOW_MS) credit.add(en.getKey());
        }
        Player k = e.getEntity().getKiller();
        if (k != null) credit.add(k.getUniqueId());
        for (UUID id : credit) {
            Player q = Bukkit.getPlayer(id);
            PlayerData d = q == null ? null : plugin.data().get(q);
            if (d == null || !d.spirit || d.spiritLeft <= 0) continue;
            d.spiritLeft--;
            if (d.spiritLeft <= 0) finishQuota(q, d);
            else plugin.stats().flash(q, Component.text("還需擊殺 " + d.spiritLeft, NamedTextColor.LIGHT_PURPLE), 2);
        }
    }

    // ------------------------------------------------------------ 週期更新

    public void start() {
        Bukkit.getScheduler().runTaskLater(plugin, this::cleanBarriers, 20L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 20L, 5L);
    }

    private void tick() {
        tickCount++;
        long now = System.currentTimeMillis();
        // 倒地計時
        Iterator<Map.Entry<UUID, Down>> it = new java.util.ArrayList<>(downed.entrySet()).iterator();
        while (it.hasNext()) {
            var en = it.next();
            Player p = Bukkit.getPlayer(en.getKey());
            if (p == null) { downed.remove(en.getKey()); continue; }
            Down st = en.getValue();
            long left = st.until - now;
            if (left <= 0) { die(p, false); continue; }
            org.bukkit.block.Block hb = barriers.get(en.getKey());
            org.bukkit.block.Block want = p.getLocation().getBlock().getRelative(0, 1, 0);
            if (hb == null || !hb.equals(want)) { removeBarrier(en.getKey()); placeBarrier(p); }
            st.bar.progress((float) Math.max(0, Math.min(1, left / (double) downMs())));
            String pi = pullInfo.remove(en.getKey());
            st.bar.name(pi != null ? Component.text(pi, NamedTextColor.GREEN)
                    : Component.text("倒地中　" + (left / 1000 + 1) + " 秒（等待隊友按住 Shift 拉起）", NamedTextColor.RED));
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().get(p);
            if (d == null) continue;
            // 記錄最近的安全位置（虛空死亡時當屍體位置）
            if (!d.spirit && !isDowned(p) && p.isOnGround() && !plugin.cityBuilder().isCity(p.getWorld())
                    && !plugin.cityBuilder().isSpirit(p.getWorld()) && !p.getWorld().getName().equals(CityBuilder.DUNGEON_WORLD)
                    && !p.getLocation().getBlock().isLiquid()) {
                lastSafe.put(p.getUniqueId(), p.getLocation().clone());
            }
            if (d.spirit) updateSpiritBar(p, d);
            if (!d.spirit && !isDowned(p)) handleRescue(p, d, now);
            else { pulling.remove(p.getUniqueId()); reviving.remove(p.getUniqueId()); }
        }
        if (tickCount % 8 == 0) {
            maintainCorpses();
            spiritTick();
        }
    }

    private void handleRescue(Player p, PlayerData d, long now) {
        UUID id = p.getUniqueId();
        if (!p.isSneaking() || p.isDead()) {
            pulling.remove(id);
            reviving.remove(id);
            // 附近有倒地者時，偶爾提示一下怎麼拉起
            if (tickCount % 8 == 0) hintNearbyDowned(p);
            return;
        }
        // 先找倒地者
        Player down = null;
        double best = REACH * REACH;
        for (Player q : p.getWorld().getPlayers()) {
            if (q == p || !isDowned(q)) continue;
            double dd = q.getLocation().distanceSquared(p.getLocation());
            if (dd <= best) { best = dd; down = q; }
        }
        if (down != null) {
            reviving.remove(id);
            Progress pr = pulling.get(id);
            if (pr == null || !pr.target.equals(down.getUniqueId())) {
                pr = new Progress();
                pr.target = down.getUniqueId();
                pr.since = now;
                pulling.put(id, pr);
            }
            long el = now - pr.since;
            plugin.stats().flash(p, Component.text("拉起 " + down.getName() + " " + bar(el, PULL_MS), NamedTextColor.GREEN), 1);
            pullInfo.put(down.getUniqueId(), p.getName() + " 正在拉起你 " + bar(el, PULL_MS));
            down.getWorld().spawnParticle(Particle.HEART, down.getLocation().add(0, 0.8, 0), 1, 0.3, 0.2, 0.3, 0);
            if (el >= PULL_MS) {
                pulling.remove(id);
                pullUp(down);
                p.sendMessage(Component.text("你拉起了 " + down.getName() + "。", NamedTextColor.GREEN));
            }
            return;
        }
        pulling.remove(id);
        // 再找屍體（手持魔法陣）
        if (!MagicCircle.is(p.getInventory().getItemInMainHand())) { reviving.remove(id); return; }
        UUID owner = null;
        double bestC = REACH * REACH;
        File[] files = dir.listFiles((x, n) -> n.endsWith(".yml"));
        if (files != null) {
            for (File f : files) {
                String n = f.getName();
                UUID oid;
                try { oid = UUID.fromString(n.substring(0, n.length() - 4)); } catch (Exception ex) { continue; }
                if (oid.equals(id)) continue;
                Location at = corpseLoc(oid);
                if (at == null || at.getWorld() != p.getWorld()) continue;
                double dd = at.distanceSquared(p.getLocation());
                if (dd <= bestC) { bestC = dd; owner = oid; }
            }
        }
        if (owner == null) { reviving.remove(id); return; }
        Player op = Bukkit.getPlayer(owner);
        PlayerData od = op == null ? null : plugin.data().get(op);
        if (od == null || !od.spirit) {
            if (tickCount % 8 == 0) plugin.stats().flash(p, Component.text("對方不在線上，現在救不了", NamedTextColor.GRAY), 2);
            reviving.remove(id);
            return;
        }
        double cost = d.maxMana() * REVIVE_MANA_FRAC;
        if (d.mana < cost) {
            plugin.stats().flash(p, Component.text("魔力不足（需要 " + (int) cost + "）", NamedTextColor.RED), 1);
            reviving.remove(id);
            return;
        }
        Progress pr = reviving.get(id);
        if (pr == null || !pr.target.equals(owner)) {
            pr = new Progress();
            pr.target = owner;
            pr.since = now;
            reviving.put(id, pr);
        }
        long el = now - pr.since;
        plugin.stats().flash(p, Component.text("救回 " + op.getName() + " " + bar(el, REVIVE_MS), NamedTextColor.LIGHT_PURPLE), 1);
        if (el >= REVIVE_MS) {
            reviving.remove(id);
            d.mana -= cost;
            if (revive(owner)) p.sendMessage(Component.text("你救回了 " + op.getName() + "。", NamedTextColor.GREEN));
        }
    }

    private void hintNearbyDowned(Player p) {
        long now = System.currentTimeMillis();
        Long last = hintAt.get(p.getUniqueId());
        if (last != null && now - last < 3000) return;
        for (Player q : p.getWorld().getPlayers()) {
            if (q != p && isDowned(q) && q.getLocation().distanceSquared(p.getLocation()) < 15 * 15) {
                hintAt.put(p.getUniqueId(), now);
                plugin.stats().flash(p, Component.text(q.getName() + " 倒地了！靠近按住 Shift 拉起", NamedTextColor.RED), 2);
                return;
            }
        }
    }

    private static String bar(long el, long total) {
        int n = (int) Math.min(10, el * 10 / total);
        return "█".repeat(n) + "░".repeat(10 - n);
    }

    private void updateSpiritBar(Player p, PlayerData d) {
        BossBar b = spiritBars.get(p.getUniqueId());
        if (b == null) {
            b = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.PURPLE, BossBar.Overlay.PROGRESS);
            spiritBars.put(p.getUniqueId(), b);
            p.showBossBar(b);
        }
        int total = Math.max(1, d.spiritTotal);
        b.name(Component.text("靈界　還需擊殺 " + d.spiritLeft + " ／ " + total, NamedTextColor.LIGHT_PURPLE));
        b.progress(Math.max(0f, Math.min(1f, 1f - d.spiritLeft / (float) total)));
    }

    /** 靈界怪物：每位玩家附近維持一定數量。 */
    private void spiritTick() {
        World w = Bukkit.getWorld(CityBuilder.SPIRIT_WORLD);
        if (w == null) return;
        w.setTime(18000);
        int cap = plugin.getConfig().getInt("death.spirit-mobs-per-player", 5);
        java.util.List<Player> ps = new java.util.ArrayList<>();
        for (Player p : w.getPlayers()) {
            PlayerData d = plugin.data().get(p);
            if (d != null && d.spirit) ps.add(p);
        }
        // 沒人或離太遠的亡魂清掉
        for (Entity e : w.getEntities()) {
            if (!isSpiritMob(e)) continue;
            boolean near = false;
            for (Player p : ps) if (p.getLocation().distanceSquared(e.getLocation()) < 45 * 45) { near = true; break; }
            if (!near) e.remove();
        }
        for (Player p : ps) {
            int n = 0;
            for (Entity e : p.getNearbyEntities(26, 12, 26)) if (isSpiritMob(e)) n++;
            for (int i = n; i < cap && i < n + 2; i++) spawnSpiritMob(p);
        }
    }

    private void spawnSpiritMob(Player p) {
        World w = p.getWorld();
        for (int tries = 0; tries < 8; tries++) {
            double ang = rng.nextDouble() * Math.PI * 2;
            double dist = 9 + rng.nextDouble() * 8;
            double x = p.getLocation().getX() + Math.cos(ang) * dist;
            double z = p.getLocation().getZ() + Math.sin(ang) * dist;
            if (Math.hypot(x, z) > CityBuilder.SPIRIT_RADIUS - 3) continue;
            Location at = new Location(w, x, 65, z);
            boolean skel = rng.nextInt(4) == 0;
            Entity e = w.spawnEntity(at, skel ? EntityType.SKELETON : EntityType.ZOMBIE);
            e.getPersistentDataContainer().set(spiritMobKey, PersistentDataType.BYTE, (byte) 1);
            plugin.damage().markTarget(e);
            if (e instanceof Mob m) {
                m.setRemoveWhenFarAway(true);
                m.setCanPickupItems(false);
                m.customName(Component.text("亡魂", NamedTextColor.DARK_PURPLE));
                m.setCustomNameVisible(false);
                if (m.getEquipment() != null) m.getEquipment().clear();
                var ad = m.getAttribute(Attribute.ATTACK_DAMAGE);
                if (ad != null) ad.setBaseValue(plugin.getConfig().getDouble("death.spirit-mob-damage", 6));
                var hp = m.getAttribute(Attribute.MAX_HEALTH);
                if (hp != null) {
                    hp.setBaseValue(plugin.getConfig().getDouble("death.spirit-mob-hp", 30));
                    m.setHealth(hp.getBaseValue());
                }
            }
            return;
        }
    }

    // ------------------------------------------------------------ 上線與下線

    /** 玩家上線（資料已載入）。 */
    public void onJoin(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            if (d.spirit) {
                d.auraSuspended = true;
                if (!binFile(p.getUniqueId()).exists()) {
                    // 保險：沒有保管檔卻在靈界，不要讓人卡死
                    endSpirit(p, d);
                    plugin.city().teleportToCity(p);
                    return;
                }
                if (d.spiritLeft <= 0) d.spiritLeft = Math.max(1, quota(d));
                if (d.spiritTotal <= 0) d.spiritTotal = d.spiritLeft;
                MagicCircle.giveIfMissing(p);
                p.teleport(spiritSpawn());
                p.sendMessage(Component.text("你還在靈界，還需擊殺 " + d.spiritLeft + " 隻。", NamedTextColor.LIGHT_PURPLE));
            } else if (binFile(p.getUniqueId()).exists()) {
                // 殘留保管檔但玩家不在靈界：還給他
                if (restoreStash(p)) p.sendMessage(Component.text("已還原你保管中的物品。", NamedTextColor.GREEN));
            }
        }, 5L);
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        UUID id = p.getUniqueId();
        if (isDowned(p)) die(p, true);       // 倒地時下線視同死亡（防逃避）
        clearBars(p);
        pulling.remove(id);
        reviving.remove(id);
        lastSafe.remove(id);
        hintAt.remove(id);
    }

    private void clearBars(Player p) {
        Down st = downed.remove(p.getUniqueId());
        if (st != null) p.hideBossBar(st.bar);
        BossBar b = spiritBars.remove(p.getUniqueId());
        if (b != null) p.hideBossBar(b);
    }

    // ------------------------------------------------------------ 限制

    /** 倒地者與靈界玩家不能被其他玩家攻擊，也不能攻擊其他玩家。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPvp(EntityDamageByEntityEvent e) {
        if (!(e.getEntity() instanceof Player v)) return;
        Entity dm = e.getDamager();
        Player a = null;
        if (dm instanceof Player pp) a = pp;
        else if (dm instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Player sp) a = sp;
        if (a == null || a == v) return;
        if (blocked(v) || blocked(a)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (blocked(e.getPlayer()) && !e.getPlayer().getGameMode().equals(org.bukkit.GameMode.CREATIVE)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (blocked(e.getPlayer()) && !e.getPlayer().getGameMode().equals(org.bukkit.GameMode.CREATIVE)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (blocked(e.getPlayer())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onStand(PlayerArmorStandManipulateEvent e) {
        if (e.getRightClicked().getPersistentDataContainer().has(corpseKey, PersistentDataType.STRING)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onCorpseHit(EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof ArmorStand a && a.getPersistentDataContainer().has(corpseKey, PersistentDataType.STRING)) e.setCancelled(true);
    }
}
