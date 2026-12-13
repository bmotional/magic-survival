package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.entity.Villager;
import org.bukkit.entity.Zombie;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.entity.EntityTargetEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;

import java.io.File;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 劇情副本序章「承環之人」：新手教學。
 * 主城南門的傳送門 → 副本世界裡每人一份的「根脈聖所」，12 步教會選主修、平 A、寶石施放、魔法石、
 * 升級寶石、輔助、修為，最後打一隻會預警重砸的小首領「裂隙看守」。只能單人。
 * 通關前不能用傳送使者出城、不能用主城傳送祭壇；回城詠唱照常。
 * 【草稿】台詞、數值、場地全部暫定，等實測。
 */
public final class StoryService implements Listener {
    public static final String CH1 = "0";      // 序章（舊資料的 "1" 在 PlayerData 轉成 "0"）
    public static final int STEPS = 12;
    /** 序章教的輔助：快速施放（六顆入門寶石都有「法術」標籤，都能裝）。 */
    public static final String TEACH_SUPPORT = "fast_cast";
    /** 序章給的初階魔法石：升 2 級 2 顆 ＋ 第一個輔助 10 顆。 */
    private static final int STONES = 12;
    /** 房間之間的門：在哪個 z、到第幾步打開。 */
    private static final int[] DOOR_Z = {15, 32, 52, 67}, DOOR_STEP = {3, 5, 7, 11};
    private static final int WRAITH_STONES = 4;

    // 主城傳送門（南門內、柱廊與城牆之間，門面朝北）
    public static final int PORTAL_Z = 41, PORTAL_Y0 = 65, PORTAL_Y1 = 67, PORTAL_X0 = -1, PORTAL_X1 = 1;
    public static final double FRONT_X = 0.5, FRONT_Y = 65, FRONT_Z = 38.5;

    // 副本世界裡的位置：x 往負方向遠離其他副本，每個名額沿 z 排開
    private static final int X0 = -100_000, Y = 100, SLOT_DZ = 200;

    private static final String[] NAMES = {"", "甦醒", "選主修", "平 A", "拿到寶石", "第一次施放", "魔法石",
            "打開寶石介面", "升級寶石", "輔助", "修為", "裂隙看守", "結尾"};

    private static final String[] LINES = {"",
            "魔法陣選中了你。世界樹的根斷了，元素從裂縫流出來，你得學會駕馭它。",
            "選一條根脈當你的根。序章裡隨時對我按右鍵，就能換一條試試別的風格。",
            "陣就是你的手，先學會揮手。",
            "寶石是凝結的咒文，握在手上才唸得出來。",
            "裂隙開了，拿起寶石對付它們。",
            "那是元素結晶，大家叫它魔法石，寶石吃了會成長。",
            "寶石介面有兩種開法：拿著寶石按右鍵，或拿著魔法陣按 Q。學會一種就好。",
            "把魔法石餵給寶石就能升級。升級按鈕我幫你用 ▶ ◀ 標出來了。",
            "咒文可以加上修飾。輔助一樣在寶石介面裝，點有 ▶ ◀ 標記的「＋快速施放」試試。",
            "你通過了。這是你的第一分修為，靈魂能多扛一點元素了。",
            "地上發光的地方就是它要砸的地方，躲開再打。",
            "這樣的裂隙遍地都是，要塞裡封著被腐化的神話，還有人看見巨蛇在啃樹根。去主城，傳送使者會送你出去。"};

    /** 薇拉定時提醒、右鍵對話時說的「具體要做什麼」。 */
    private static final String[] HINTS = {"",
            "到我這邊來，地上的金色光點會帶路。",
            "往前走到六座發光的根脈石碑，對任一座按右鍵，選一個主修元素。對我按右鍵也能選。",
            "把魔法陣拿在手上，對著練習靶按左鍵，打 3 下就好。",
            "寶石已經放進你的背包了。",
            "按數字鍵把寶石拿到手上，對著元素殘影按左鍵施放。3 隻都要用寶石打死；有平 A 打死的，等 3 隻都倒下，裂隙會再放出 3 隻。",
            "地上發光的白色石頭就是魔法石。走到它旁邊就會自動撿起來，不用按任何鍵。12 個全部撿完，前面的門才會打開。",
            "打開寶石介面：拿著寶石按右鍵，或拿著魔法陣按 Q，兩種都可以。",
            "在寶石介面點有 ▶ ◀ 標記的綠色「升級」按鈕，把寶石升到 2 級。還沒打開的話：拿著寶石按右鍵，或拿著魔法陣按 Q，再點那顆寶石。",
            "在同一個寶石介面點有 ▶ ◀ 標記的「＋快速施放」，買下就會裝上並啟用。",
            "先按 Esc 關掉介面，再按 F 打開天賦，任選一個分類點 1 點。",
            "地上出現發光的圈就快躲開，它砸完會停一下，趁那時候用寶石打它。",
            ""};

    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey tagKey;
    private final Map<UUID, Run> runs = new HashMap<>();
    private final Set<UUID> tries = new HashSet<>();
    private final Set<UUID> replays = new HashSet<>();   // 從世界之樹重玩序章（也算在 tries 裡）
    private final Map<UUID, Long> portalMsg = new HashMap<>();
    private final Set<UUID> pendingPortal = new HashSet<>();
    private final File tryDir;

    private final class Run {
        final UUID who;
        final int slot;
        final World w;
        int step;
        int basic, kills, missing, slamCd = 100, slamLeft = -1, endIn = -1;
        int waves;                       // 第 5 步已經放出幾波元素殘影
        int ticks;                       // 自己數，每 5 tick 加 1（伺服器 tick 數跟排程不一定對齊）
        int idle;                        // 這一步已經過了幾次 tick（每 20 秒提醒一次）
        boolean toppedUp;
        Villager vera;
        final List<Entity> stuff = new ArrayList<>();
        final List<Zombie> wraiths = new ArrayList<>();
        Zombie guardian;
        Location slamAt;
        final Map<Long, String> steles = new HashMap<>();
        final Map<UUID, Boolean> lastBasic = new HashMap<>();

        Run(UUID who, int slot, World w) {
            this.who = who;
            this.slot = slot;
            this.w = w;
        }

        Location at(double rx, double ry, double rz) { return new Location(w, X0 + rx + 0.5, Y + ry, slot * SLOT_DZ + rz + 0.5); }
        Location at(double rx, double ry, double rz, float yaw) { Location l = at(rx, ry, rz); l.setYaw(yaw); return l; }
        int bx(int rx) { return X0 + rx; }
        int bz(int rz) { return slot * SLOT_DZ + rz; }
    }

    public StoryService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.tagKey = new NamespacedKey(plugin, "ms_story");
        this.tryDir = new File(plugin.getDataFolder(), "story-try");
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 10L, 5L);
    }

    // ------------------------------------------------------------ 狀態查詢

    public boolean cleared(PlayerData d) { return d != null && d.storyCleared.contains(CH1); }

    public boolean inRun(Player p) { return runs.containsKey(p.getUniqueId()); }

    public boolean trying(Player p) { return tries.contains(p.getUniqueId()); }

    /** 還沒通過序章：不能出城。 */
    public boolean lockedOut(Player p) {
        PlayerData d = plugin.data().get(p);
        return d != null && !cleared(d);
    }

    /** 出城鎖：被擋下時順便告訴玩家要做什麼。 */
    public boolean blockExit(Player p) {
        if (!lockedOut(p)) return false;
        p.sendMessage(Component.text("先走進主城傳送門完成序章（主城南門內）。", NamedTextColor.RED));
        return true;
    }

    /** 序章教的輔助在章節裡視為已解鎖。 */
    public boolean teaches(Player p, String supportId) {
        return TEACH_SUPPORT.equals(supportId) && inRun(p);
    }

    public int step(Player p) {
        Run r = runs.get(p.getUniqueId());
        return r == null ? 0 : r.step;
    }

    // ------------------------------------------------------------ 進服

    /** setupPlayer 一開始呼叫：上次試玩到一半當機的話，把角色還原。 */
    public void onJoin(Player p) {
        File f = tryFile(p.getUniqueId());
        if (f.exists()) restore(p, false);
    }

    /** 還沒通過序章的新玩家：站到傳送門前。 */
    public void sendToPortal(Player p) {
        World w = plugin.cityBuilder().world();
        if (w == null) {
            plugin.city().teleportToCity(p);
            return;
        }
        p.setFallDistance(0);
        p.teleport(new Location(w, FRONT_X, FRONT_Y, FRONT_Z, 0f, 0f));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            p.showTitle(Title.title(Component.text("走進前方的傳送門", NamedTextColor.LIGHT_PURPLE),
                    Component.text("劇情　序章「承環之人」", NamedTextColor.GOLD),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(4), Duration.ofMillis(600))));
            p.sendMessage(Component.text("歡迎來到主城。走進前方的紫色傳送門開始序章，學會戰鬥之後才能出城冒險。", NamedTextColor.LIGHT_PURPLE));
        }, 20L);
    }

    // ------------------------------------------------------------ 開始、結束

    public boolean start(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null || runs.containsKey(p.getUniqueId())) return false;
        World w = plugin.cityBuilder().dungeonWorld();
        if (w == null) {
            p.sendMessage(Component.text("副本世界還沒準備好，請稍後再試。", NamedTextColor.RED));
            return false;
        }
        int slot = 0;
        Set<Integer> used = new HashSet<>();
        for (Run r : runs.values()) used.add(r.slot);
        while (used.contains(slot)) slot++;
        Run r = new Run(p.getUniqueId(), slot, w);
        runs.put(p.getUniqueId(), r);
        plugin.guard().mark(p, "story");
        for (int cx = (X0 - 16) >> 4; cx <= (X0 + 16) >> 4; cx++)
            for (int cz = (r.bz(-8)) >> 4; cz <= (r.bz(100)) >> 4; cz++) w.addPluginChunkTicket(cx, cz, plugin);
        build(r);
        spawnVera(r, r.at(0, 0, 7, 180f));
        p.setFoodLevel(20);                                // 序章裡不會餓
        p.setSaturation(20f);
        p.setExhaustion(0f);
        p.setPlayerTime(6000, false);                      // 序章固定白天、晴天
        p.setPlayerWeather(org.bukkit.WeatherType.CLEAR);
        spawnLabels(r);
        for (int i = -1; i <= 1; i++) {
            final int rx = i * 4;
            LivingEntity t = plugin.dummies().spawn(r.at(rx, 0, 26, 180f), "none", 100000);
            t.customName(Component.text("練習靶", NamedTextColor.YELLOW));
            t.setPersistent(false);
            t.getPersistentDataContainer().set(tagKey, PersistentDataType.STRING, "dummy:" + p.getUniqueId());
            r.stuff.add(t);
        }
        int s = Math.max(1, Math.min(STEPS, d.storyStep));
        p.setFallDistance(0);
        p.teleport(checkpoint(r, s));
        p.playSound(p.getLocation(), Sound.BLOCK_PORTAL_TRAVEL, 0.4f, 1.4f);
        if (s > 1) p.sendMessage(Component.text("從第 " + s + " 步「" + NAMES[s] + "」接著開始。", NamedTextColor.GRAY));
        begin(p, r, s);
        if (tries.contains(p.getUniqueId())) leaveHint(p);
        return true;
    }

    private void spawnVera(Run r, Location at) {
        r.vera = r.w.spawn(at, Villager.class, v -> {
            v.setAI(false);
            v.setInvulnerable(true);
            v.setSilent(true);
            v.setPersistent(false);
            v.setCollidable(false);
            v.setProfession(Villager.Profession.CLERIC);
            v.setGlowing(true);
            v.customName(Component.text("先知薇拉", NamedTextColor.GOLD, TextDecoration.BOLD));
            v.setCustomNameVisible(true);
            v.getPersistentDataContainer().set(tagKey, PersistentDataType.STRING, "vera:" + r.who);
        });
        r.stuff.add(r.vera);
    }

    /** 序章與所有副本（都在副本世界裡，含世界之樹）不會餓：飢餓值不會往下掉（吃東西照常）。 */
    @EventHandler(ignoreCancelled = true)
    public void onHunger(org.bukkit.event.entity.FoodLevelChangeEvent e) {
        if (!(e.getEntity() instanceof Player p) || e.getFoodLevel() >= p.getFoodLevel()) return;
        if (runs.containsKey(p.getUniqueId()) || p.getWorld().getName().equals(CityBuilder.DUNGEON_WORLD)) e.setCancelled(true);
    }

    /** 薇拉不會受傷（創造模式的拳頭也打不動）。 */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onVeraHurt(org.bukkit.event.entity.EntityDamageEvent e) {
        String tag = e.getEntity().getPersistentDataContainer().get(tagKey, PersistentDataType.STRING);
        if (tag != null && tag.startsWith("vera:")) e.setCancelled(true);
    }

    /** 結束副本（離開、下線、通關都走這裡）。不動玩家位置。 */
    private void end(Run r) {
        runs.remove(r.who);
        Player who = Bukkit.getPlayer(r.who);
        if (who != null) {
            plugin.guard().clean(who);       // 章節裡的定身、負面效果不帶出去
            who.resetPlayerTime();
            who.resetPlayerWeather();
        }
        for (Entity e : r.stuff) if (e.isValid()) e.remove();
        for (Zombie z : r.wraiths) if (z.isValid()) z.remove();
        if (r.guardian != null && r.guardian.isValid()) r.guardian.remove();
        for (Entity e : r.w.getNearbyEntities(r.at(0, 0, 45), 20, 12, 55)) {
            if (e instanceof Item) e.remove();
        }
        r.w.removePluginChunkTickets(plugin);
        for (Run o : runs.values()) {      // 其他人的票要補回來
            for (int cx = (X0 - 16) >> 4; cx <= (X0 + 16) >> 4; cx++)
                for (int cz = (o.bz(-8)) >> 4; cz <= (o.bz(100)) >> 4; cz++) o.w.addPluginChunkTicket(cx, cz, plugin);
        }
    }

    /** 離開副本（回城詠唱、管理指令等）：進度停在這一步。 */
    private void leave(Player p, Run r) {
        end(r);
        if (tries.contains(p.getUniqueId())) {
            restore(p, true);
            return;
        }
        p.sendMessage(Component.text("你離開了序章，進度停在第 " + r.step + " 步。走進主城傳送門可以接著玩。", NamedTextColor.YELLOW));
    }

    public void shutdown() {
        for (Run r : new ArrayList<>(runs.values())) {
            Player p = Bukkit.getPlayer(r.who);
            end(r);
            if (p != null) plugin.city().teleportToCity(p);
        }
        for (UUID u : new ArrayList<>(tries)) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) restore(p, false);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent e) {
        Player p = e.getPlayer();
        Run r = runs.get(p.getUniqueId());
        if (r != null) {
            end(r);
            plugin.city().teleportToCity(p);
        }
        if (tries.contains(p.getUniqueId())) restore(p, false);
    }

    // ------------------------------------------------------------ 步驟

    private Location checkpoint(Run r, int s) {
        return switch (s) {
            case 1 -> r.at(0, 0, 1, 0f);
            case 2 -> r.at(0, 0, 8, 0f);
            case 3, 4 -> r.at(0, 0, 19, 0f);
            case 5, 6 -> r.at(0, 0, 35, 0f);
            case 7, 8, 9, 10 -> r.at(0, 0, 56, 0f);
            case 11 -> r.at(0, 0, 68, 0f);
            default -> r.at(0, 0, 78, 0f);
        };
    }

    private Location veraSpot(Run r, int s) {
        return switch (s) {
            case 1, 2 -> r.at(0, 0, 7, 180f);
            case 3, 4 -> r.at(-3, 0, 19, 90f);
            case 5, 6 -> r.at(-4, 0, 34, 0f);
            case 7, 8, 9, 10 -> r.at(0, 0, 60, 180f);
            case 11 -> r.at(-6, 0, 70, 0f);
            default -> r.at(0, 0, 76, 180f);
        };
    }

    /** 地上光點指向的地方。 */
    private Location target(Run r, int s) {
        return switch (s) {
            case 2 -> r.at(0, 0, 11);
            case 3, 4 -> r.at(0, 0, 25);
            case 5, 6 -> r.at(0, 0, 44);
            case 11 -> r.at(0, 0, 80);
            default -> r.vera != null && r.vera.isValid() ? r.vera.getLocation() : veraSpot(r, s);
        };
    }

    private void begin(Player p, Run r, int s) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        r.step = s;
        r.basic = 0;
        r.kills = 0;
        r.missing = 0;
        r.toppedUp = false;
        r.idle = 0;
        d.storyStep = s;
        if (r.vera != null && r.vera.isValid()) r.vera.teleport(veraSpot(r, s));
        for (int i = 0; i < DOOR_Z.length; i++) if (s >= DOOR_STEP[i]) openDoor(r, DOOR_Z[i], s == DOOR_STEP[i]);
        p.showTitle(Title.title(Component.text(NAMES[s], NamedTextColor.GOLD),
                Component.text("序章　第 " + s + "／" + STEPS + " 步", NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(400))));
        say(p, s);
        remind(p, r);
        switch (s) {
            case 4 -> giveGem(p, d, true);
            case 5 -> {
                for (Zombie z : r.wraiths) if (z.isValid()) z.remove();
                r.wraiths.clear();
                r.waves = 0;
                r.w.spawnParticle(Particle.REVERSE_PORTAL, r.at(0, 1.5, 46), 120, 1.5, 1.2, 0.4, 0.05);
                r.w.playSound(r.at(0, 1, 46), Sound.BLOCK_END_PORTAL_SPAWN, 0.5f, 1.6f);
            }
            case 6 -> {
                // 中途下線再回來：地上沒有魔法石了就補在腳邊
                int ground = 0;
                for (Entity e : r.w.getNearbyEntities(r.at(0, 0, 45), 20, 10, 25)) {
                    if (e instanceof Item it && it.getItemStack().getType() == Material.QUARTZ) ground += it.getItemStack().getAmount();
                }
                int need = STONES - d.stoneLow - ground;
                if (need > 0) plugin.wild().dropItem(p.getLocation().add(0, 0.5, 0), "low", need);
            }
            case 10 -> {
                if (d.storyXp.add(CH1)) {
                    d.xpTotal += 1;
                    p.sendMessage(Component.text("獲得 1 點修為（序章）。", NamedTextColor.GOLD));
                }
                plugin.stats().sync(p, d);
                plugin.sidebar().update(p);
            }
            case 11 -> spawnGuardian(p, r);
            case 12 -> r.endIn = 160;
            default -> { }
        }
        plugin.data().save(plugin.data().get(p));
    }

    private void say(Player p, int s) {
        if (LINES[s].isEmpty()) return;
        p.sendMessage(Component.text("【先知薇拉】", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(LINES[s], NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false)));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_CELEBRATE, 0.5f, 1.2f);
    }

    /** 薇拉提醒現在具體要做什麼。 */
    private void remind(Player p, Run r) {
        if (HINTS[r.step].isEmpty()) return;
        p.sendMessage(Component.text("【先知薇拉】", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text(HINTS[r.step], NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, false)));
        p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_AMBIENT, 0.5f, 1.3f);
    }

    private void advance(Player p, Run r) {
        p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
        if (r.step >= STEPS) return;
        begin(p, r, r.step + 1);
    }

    /** 管理指令：跳到某一步。 */
    public boolean jump(Player p, int s) {
        Run r = runs.get(p.getUniqueId());
        if (r == null || s < 1 || s > STEPS) return false;
        if (r.guardian != null && r.guardian.isValid()) r.guardian.remove();
        r.guardian = null;
        p.teleport(checkpoint(r, s));
        begin(p, r, s);
        return true;
    }

    private String prompt(Player p, Run r, PlayerData d) {
        return switch (r.step) {
            case 1 -> "走到先知薇拉身邊（跟著地上的光點）";
            case 2 -> "右鍵任一座根脈石碑（或對薇拉按右鍵），選擇主修元素";
            case 3 -> "拿著魔法陣，左鍵平 A 打練習靶（" + r.basic + "／3）";
            case 4 -> "收下入門寶石";
            case 5 -> heldGem(p) ? "左鍵施放寶石，擊殺元素殘影（" + r.kills + "／3，平 A 打死的不算）"
                    : "按數字鍵把寶石拿到手上，再左鍵施放（" + r.kills + "／3）";
            case 6 -> "走到發光的魔法石旁邊會自動撿起，撿完 12 個門才會開（" + Math.min(d.stoneLow, STONES) + "／" + STONES + "）";
            case 7 -> "打開寶石介面：拿著寶石按右鍵，或拿著魔法陣按 Q";
            case 8 -> "寶石介面裡點有 ▶ ◀ 標記的「升級」，升到 2 級（拿寶石右鍵或魔法陣按 Q 打開）";
            case 9 -> "寶石介面裡點有 ▶ ◀ 標記的「＋快速施放」裝上輔助";
            case 10 -> "按 Esc 關掉介面，再按 F 打開天賦，任選一個分類點 1 點";
            case 11 -> "擊敗裂隙看守：地上發光的圈是它要砸的地方，先躲開";
            default -> "聽薇拉說完，馬上送你回主城";
        };
    }

    // ------------------------------------------------------------ 每 5 tick

    private void tick() {
        World city = plugin.cityBuilder().world();
        if (city != null) {
            for (Player p : city.getPlayers()) {
                Location l = p.getLocation();
                if (l.getBlockZ() != PORTAL_Z || l.getBlockY() < PORTAL_Y0 || l.getBlockY() > PORTAL_Y1
                        || l.getBlockX() < PORTAL_X0 || l.getBlockX() > PORTAL_X1) continue;
                enterPortal(p);
            }
        }
        for (Run r : new ArrayList<>(runs.values())) {
            Player p = Bukkit.getPlayer(r.who);
            if (p == null || !p.isOnline()) {
                end(r);
                continue;
            }
            if (!p.getWorld().equals(r.w) || Math.abs(p.getLocation().getX() - X0) > 40
                    || Math.abs(p.getLocation().getZ() - r.bz(45)) > 80) {
                leave(p, r);
                continue;
            }
            if (p.getLocation().getY() < Y - 15) {      // 掉出場地
                p.setFallDistance(0);
                p.teleport(checkpoint(r, r.step));
            }
            tickRun(p, r);
        }
    }

    /** 站進傳送門方塊：原版每 tick 都會觸發，比 5 tick 一次的位置檢查可靠。 */
    @EventHandler
    public void onPortalTouch(EntityPortalEnterEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        if (!plugin.cityBuilder().isCity(e.getLocation().getWorld()) || !portalBlock(e.getLocation())) return;
        if (runs.containsKey(p.getUniqueId()) || !pendingPortal.add(p.getUniqueId())) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            pendingPortal.remove(p.getUniqueId());
            if (p.isOnline()) enterPortal(p);
        });
    }

    /** 跑步穿過傳送門時，兩次位置檢查之間可能整個跨過去：用移動的起點終點補判斷。 */
    @EventHandler(ignoreCancelled = true)
    public void onPortalWalk(PlayerMoveEvent e) {
        Location f = e.getFrom(), t = e.getTo();
        if (f.getBlockZ() == t.getBlockZ() && t.getBlockZ() != PORTAL_Z) return;
        if (!plugin.cityBuilder().isCity(t.getWorld())) return;
        double z0 = Math.min(f.getZ(), t.getZ()), z1 = Math.max(f.getZ(), t.getZ());
        if (z1 < PORTAL_Z || z0 >= PORTAL_Z + 1) return;
        if (t.getX() < PORTAL_X0 - 0.3 || t.getX() >= PORTAL_X1 + 1.3) return;
        if (t.getY() < PORTAL_Y0 - 0.5 || t.getY() >= PORTAL_Y1 + 1) return;
        Player p = e.getPlayer();
        if (runs.containsKey(p.getUniqueId()) || !pendingPortal.add(p.getUniqueId())) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            pendingPortal.remove(p.getUniqueId());
            if (p.isOnline()) enterPortal(p);
        });
    }

    private static boolean portalBlock(Location l) {
        return l.getBlockZ() == PORTAL_Z && l.getBlockY() >= PORTAL_Y0 - 1 && l.getBlockY() <= PORTAL_Y1
                && l.getBlockX() >= PORTAL_X0 && l.getBlockX() <= PORTAL_X1;
    }

    private void enterPortal(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null || runs.containsKey(p.getUniqueId())) return;
        if (cleared(d) && !trying(p)) {
            long now = System.currentTimeMillis();
            Long last = portalMsg.get(p.getUniqueId());
            if (last == null || now - last > 5000) {
                portalMsg.put(p.getUniqueId(), now);
                p.sendMessage(Component.text("你已經完成序章了。劇情章節和序章重玩都在主城東南角的世界之樹傳送台。", NamedTextColor.GRAY));
            }
            return;
        }
        if (plugin.death().blocked(p)) return;
        plugin.getLogger().info("[劇情] " + p.getName() + " 走進主城傳送門，開始序章" + (trying(p) ? "（試玩）" : ""));
        if (!safeStart(p) && !runs.containsKey(p.getUniqueId())) {
            Long last = portalMsg.get(p.getUniqueId());
            long now = System.currentTimeMillis();
            if (last == null || now - last > 5000) {
                portalMsg.put(p.getUniqueId(), now);
                p.sendMessage(Component.text("序章現在打不開。", NamedTextColor.RED));
            }
        }
    }

    /** 開副本時出錯：清乾淨、告訴玩家，錯誤寫進後台紀錄，不會把試玩角色還原掉。 */
    public boolean safeStart(Player p) {
        try {
            return start(p);
        } catch (Throwable ex) {
            plugin.getLogger().log(java.util.logging.Level.SEVERE, "[劇情] 開序章時出錯（" + p.getName() + "）", ex);
            Run r = runs.get(p.getUniqueId());
            if (r != null) {
                try { end(r); } catch (Throwable ignored) { runs.remove(p.getUniqueId()); }
            }
            p.sendMessage(Component.text("序章開啟時出錯了，錯誤已寫進伺服器後台紀錄（logs/latest.log，搜尋「劇情」）。", NamedTextColor.RED));
            return false;
        }
    }

    private void tickRun(Player p, Run r) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        r.ticks++;
        if (++r.idle % 80 == 0) remind(p, r);   // 同一步卡 20 秒，薇拉再說一次要做什麼
        p.sendActionBar(Component.text(prompt(p, r, d), NamedTextColor.YELLOW));
        if (r.vera == null || !r.vera.isValid()) spawnVera(r, veraSpot(r, r.step));   // 薇拉不見了就補回來
        if (r.ticks % 40 == 0) {           // 每 10 秒再壓一次白天晴天（其他系統可能改過）
            p.setPlayerTime(6000, false);
            p.setPlayerWeather(org.bukkit.WeatherType.CLEAR);
        }
        if (r.step != 11 && r.step != 12 && r.ticks % 2 == 0) dots(p, target(r, r.step));
        // 寶石不見：薇拉再給一顆（連續約 5 秒找不到才補，避免背包滿掉在地上時重複給）
        if (r.step >= 5 && r.step <= 11 && !hasGem(p)) {
            if (++r.missing >= 20) {
                r.missing = 0;
                giveGem(p, d, false);
            }
        } else r.missing = 0;
        switch (r.step) {
            case 1 -> {
                if (r.vera != null && p.getLocation().distanceSquared(r.vera.getLocation()) <= 9) advance(p, r);
            }
            case 2 -> {
                if (!d.element.isEmpty()) advance(p, r);
            }
            case 4 -> {
                if (hasGem(p)) advance(p, r);
            }
            case 5 -> tickWraiths(p, r);
            case 6 -> {
                if (d.stoneLow >= STONES) advance(p, r);
            }
            case 8 -> {
                if (maxGemLevel(p) >= 2) advance(p, r);
                else if (d.stoneLow < Skills.upgradeAmount(2)) {
                    d.stoneLow = Skills.upgradeAmount(2);
                    if (!r.toppedUp) p.sendMessage(Component.text("【先知薇拉】魔法石不夠？這些給你。", NamedTextColor.GOLD));
                    r.toppedUp = true;
                }
            }
            case 9 -> {
                if (hasActiveSupport(p)) advance(p, r);
                else {
                    Supports.Def sd = Supports.get(TEACH_SUPPORT);
                    int cost = sd == null ? 0 : Supports.cost(sd, 0);
                    if (d.stoneLow < cost) {          // 魔法石拿去多升級了也不會卡關：不夠就補到剛好
                        d.stoneLow = cost;
                        if (!r.toppedUp) p.sendMessage(Component.text("【先知薇拉】魔法石不夠買輔助？這些給你。", NamedTextColor.GOLD));
                        r.toppedUp = true;
                    }
                }
            }
            case 10 -> {
                if (d.talentPointsUsed() >= 1) advance(p, r);
            }
            case 11 -> tickGuardian(p, r);
            case 12 -> {
                if (r.endIn > 0 && (r.endIn -= 5) <= 0) finish(p, r);
            }
            default -> { }
        }
    }

    private void dots(Player p, Location to) {
        if (to == null) return;
        Location from = p.getLocation();
        double dx = to.getX() - from.getX(), dz = to.getZ() - from.getZ();
        double dist = Math.hypot(dx, dz);
        if (dist < 2.5) return;
        dx /= dist;
        dz /= dist;
        Particle.DustOptions gold = new Particle.DustOptions(Color.fromRGB(255, 214, 90), 1.3f);
        for (double t = 1.5; t < Math.min(dist, 14); t += 1.2) {
            p.spawnParticle(Particle.DUST, from.getX() + dx * t, Y + 0.15, from.getZ() + dz * t, 1, 0, 0, 0, 0, gold);
        }
    }

    // ------------------------------------------------------------ 寶石

    private boolean heldGem(Player p) { return Gems.is(p.getInventory().getItemInMainHand()); }

    private boolean hasGem(Player p) {
        for (ItemStack it : p.getInventory().getContents()) if (Gems.is(it)) return true;
        return false;
    }

    private int maxGemLevel(Player p) {
        int lv = 0;
        for (ItemStack it : p.getInventory().getContents()) {
            Gems.Gem g = Gems.read(it);
            if (g != null) lv = Math.max(lv, g.level());
        }
        return lv;
    }

    private boolean hasActiveSupport(Player p) {
        for (ItemStack it : p.getInventory().getContents()) {
            Gems.Gem g = Gems.read(it);
            if (g == null) continue;
            for (String e : g.supports()) if (!Supports.isOff(e)) return true;
        }
        return false;
    }

    private void giveGem(Player p, PlayerData d, boolean first) {
        String name = plugin.shop().giveStarterFor(p, d.element);
        if (name == null) return;
        d.freeGemUsed = true;
        if (!first) p.sendMessage(Component.text("【先知薇拉】寶石弄丟了？再給你一顆「" + name + "」。", NamedTextColor.GOLD));
    }

    /** GameMenus.openGems（魔法陣按 Q）與 openGem（寶石按右鍵）打開前呼叫：兩種開法都算第 7 步完成。 */
    public void onGemsOpened(Player p) {
        Run r = runs.get(p.getUniqueId());
        if (r != null && r.step == 7) advance(p, r);
    }

    /** GameMenus 升級或買輔助之後呼叫：馬上判斷第 8、9 步，重開的介面就會標下一個按鈕。 */
    public void onGemChanged(Player p) {
        Run r = runs.get(p.getUniqueId());
        if (r == null) return;
        if (r.step == 8 && maxGemLevel(p) >= 2) advance(p, r);
        else if (r.step == 9 && hasActiveSupport(p)) advance(p, r);
    }

    /** ElementMenu 選完主修呼叫。第 2 步就往下走；之後換主修，入門寶石一起換成新元素的。 */
    public void onElementChosen(Player p) {
        Run r = runs.get(p.getUniqueId());
        if (r == null) return;
        if (r.step <= 2) {
            if (r.step == 2) advance(p, r);
            return;
        }
        PlayerData d = plugin.data().get(p);
        if (d != null) swapGems(p, d.element);
    }

    /** 把背包裡的入門寶石換成新元素的入門寶石：等級、魔法石紀錄保留，還能用的輔助保留，不能用的退回魔法石。 */
    private void swapGems(Player p, String element) {
        String to = null;
        for (String id : com.magicsurvival.ui.TradeShop.STARTER) {
            Skills.Def df = Skills.get(id);
            if (df != null && df.element().equals(element)) to = id;
        }
        Skills.Def def = to == null ? null : Skills.get(to);
        PlayerData d = plugin.data().get(p);
        if (def == null || d == null) return;
        int swapped = 0;
        ItemStack[] inv = p.getInventory().getContents();
        for (int i = 0; i < inv.length; i++) {
            Gems.Gem g = Gems.read(inv[i]);
            if (g == null || g.skill().equals(to) || !com.magicsurvival.ui.TradeShop.STARTER.contains(g.skill())) continue;
            List<String> keep = new ArrayList<>();
            int low = g.low(), mid = g.mid(), high = g.high();
            for (String e : g.supports()) {
                Supports.Def sd = Supports.get(Supports.idOf(e));
                if (sd == null || Supports.fits(sd, def)) {
                    keep.add(e);
                    continue;
                }
                int paid = Supports.paidOf(e);           // 新技能裝不了：退回魔法石
                d.addStones(sd.tier(), paid);
                switch (sd.tier()) {
                    case "low" -> low = Math.max(0, low - paid);
                    case "mid" -> mid = Math.max(0, mid - paid);
                    default -> high = Math.max(0, high - paid);
                }
            }
            ItemStack item = inv[i];
            Gems.write(item, new Gems.Gem(g.uid(), to, g.level(), keep, low, mid, high));
            p.getInventory().setItem(i, item);
            swapped++;
        }
        if (swapped > 0) {
            p.sendMessage(Component.text("你的入門寶石換成了「" + def.name() + "」，等級和輔助都保留。", NamedTextColor.GREEN));
        } else if (!hasGem(p) && runOf(p) != null && runOf(p).step >= 5) {
            giveGem(p, d, false);
        }
    }

    private Run runOf(Player p) { return runs.get(p.getUniqueId()); }

    /** GameMenus 用：序章第幾步（不在序章回傳 0）。 */
    public int tutorialStep(Player p) {
        Run r = runs.get(p.getUniqueId());
        return r == null ? 0 : r.step;
    }

    // ------------------------------------------------------------ 怪

    /** DamageService.hit 呼叫：記錄平 A 次數與最後一下是不是技能。 */
    public void noteHit(Player src, LivingEntity target, boolean basic) {
        Run r = runs.get(src.getUniqueId());
        if (r == null) return;
        String tag = target.getPersistentDataContainer().get(tagKey, PersistentDataType.STRING);
        if (tag == null) return;
        if (tag.startsWith("dummy:") && basic && r.step == 3) {
            if (++r.basic >= 3) advance(src, r);
        }
        if (tag.startsWith("wraith:") || tag.startsWith("guardian:")) r.lastBasic.put(target.getUniqueId(), basic);
    }

    private void tickWraiths(Player p, Run r) {
        r.wraiths.removeIf(z -> !z.isValid());
        // 一波 3 隻：全部倒下還沒用寶石殺滿 3 隻，才一次再放 3 隻
        if (!r.wraiths.isEmpty() || r.kills >= 3 || r.ticks % 4 != 0) return;
        if (r.waves > 0) {
            p.sendMessage(Component.text("【先知薇拉】", NamedTextColor.GOLD, TextDecoration.BOLD)
                    .append(Component.text("有幾隻是平 A 打死的，不算。裂隙又放出 3 隻了，這次用寶石打（已經算 " + r.kills + "／3）。",
                            NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, false)));
        }
        r.waves++;
        for (double rx : new double[]{-3, 0, 3}) spawnWraith(p, r, rx);
        r.w.playSound(r.at(0, 1, 46), Sound.BLOCK_END_PORTAL_SPAWN, 0.4f, 1.8f);
    }

    private void spawnWraith(Player p, Run r, double rx) {
        Location at = r.at(rx, 0, 44 + Math.random() * 3);
        r.w.spawnParticle(Particle.REVERSE_PORTAL, at.clone().add(0, 1, 0), 30, 0.3, 0.6, 0.3, 0.02);
        r.wraiths.add(r.w.spawn(at, Zombie.class, z -> {
            z.setAdult();
            z.setShouldBurnInDay(false);
            z.setCanPickupItems(false);
            z.setPersistent(false);
            z.setGlowing(true);
            z.customName(Component.text("元素殘影", NamedTextColor.AQUA));
            z.setCustomNameVisible(true);
            z.getEquipment().clear();
            z.getAttribute(Attribute.MAX_HEALTH).setBaseValue(6);
            z.setHealth(6);
            if (z.getAttribute(Attribute.ATTACK_DAMAGE) != null) z.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(1.0);
            if (z.getAttribute(Attribute.MOVEMENT_SPEED) != null) z.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(0.19);
            if (z.getAttribute(Attribute.SPAWN_REINFORCEMENTS) != null) z.getAttribute(Attribute.SPAWN_REINFORCEMENTS).setBaseValue(0);
            z.getPersistentDataContainer().set(tagKey, PersistentDataType.STRING, "wraith:" + p.getUniqueId());
            plugin.damage().markTarget(z);
            z.setTarget(p);
        }));
    }

    private void spawnGuardian(Player p, Run r) {
        if (r.guardian != null && r.guardian.isValid()) r.guardian.remove();
        r.slamCd = 80;
        r.slamLeft = -1;
        r.guardian = r.w.spawn(r.at(0, 0, 84, 180f), Zombie.class, z -> {
            z.setAdult();
            z.setShouldBurnInDay(false);
            z.setCanPickupItems(false);
            z.setPersistent(false);
            z.customName(Component.text("裂隙看守", NamedTextColor.RED, TextDecoration.BOLD));
            z.setCustomNameVisible(true);
            z.getEquipment().clear();
            z.getEquipment().setHelmet(new ItemStack(Material.CRYING_OBSIDIAN));
            z.getAttribute(Attribute.MAX_HEALTH).setBaseValue(60);
            z.setHealth(60);
            if (z.getAttribute(Attribute.SCALE) != null) z.getAttribute(Attribute.SCALE).setBaseValue(1.8);
            if (z.getAttribute(Attribute.ATTACK_DAMAGE) != null) z.getAttribute(Attribute.ATTACK_DAMAGE).setBaseValue(2.0);
            if (z.getAttribute(Attribute.MOVEMENT_SPEED) != null) z.getAttribute(Attribute.MOVEMENT_SPEED).setBaseValue(0.17);
            if (z.getAttribute(Attribute.KNOCKBACK_RESISTANCE) != null) z.getAttribute(Attribute.KNOCKBACK_RESISTANCE).setBaseValue(1.0);
            if (z.getAttribute(Attribute.SPAWN_REINFORCEMENTS) != null) z.getAttribute(Attribute.SPAWN_REINFORCEMENTS).setBaseValue(0);
            z.getPersistentDataContainer().set(tagKey, PersistentDataType.STRING, "guardian:" + p.getUniqueId());
            plugin.damage().markTarget(z);
        });
        r.w.playSound(r.guardian.getLocation(), Sound.ENTITY_WARDEN_EMERGE, 0.6f, 1.3f);
    }

    /** 小首領：每約 5 秒選玩家腳下畫一個發光圈，1.5 秒後重砸（半徑 3 格），砸的時候自己站著不動。 */
    private void tickGuardian(Player p, Run r) {
        Zombie g = r.guardian;
        if (g == null || !g.isValid()) return;
        // 玩家還沒走進競技場時不動
        boolean inArena = p.getLocation().getZ() >= r.bz(68);
        g.setAI(inArena && r.slamLeft < 0);
        if (!inArena) return;
        if (r.slamLeft >= 0) {
            r.slamLeft -= 5;
            ring(r.w, r.slamAt, 3.0, r.slamLeft < 10);
            if (r.slamLeft <= 0) {
                r.slamLeft = -1;
                r.w.playSound(r.slamAt, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 0.7f);
                r.w.spawnParticle(Particle.EXPLOSION, r.slamAt.clone().add(0, 0.5, 0), 4, 1.2, 0.2, 1.2, 0);
                r.w.spawnParticle(Particle.BLOCK, r.slamAt.clone().add(0, 0.2, 0), 60, 1.5, 0.1, 1.5, 0, Material.DEEPSLATE.createBlockData());
                Location pl = p.getLocation();
                if (Math.hypot(pl.getX() - r.slamAt.getX(), pl.getZ() - r.slamAt.getZ()) <= 3.0 && Math.abs(pl.getY() - r.slamAt.getY()) < 2.5) {
                    plugin.stats().damage(p, 7.0);
                    p.setVelocity(p.getVelocity().setY(0.5));
                }
            }
            return;
        }
        r.slamCd -= 5;
        if (r.slamCd > 0 || g.getLocation().distanceSquared(p.getLocation()) > 18 * 18) return;
        r.slamCd = 100;
        r.slamLeft = 30;
        r.slamAt = p.getLocation().clone();
        r.slamAt.setY(Y);
        g.setAI(false);
        Location look = g.getLocation();
        look.setDirection(r.slamAt.toVector().subtract(look.toVector()));
        g.teleport(look);
        r.w.playSound(g.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 0.8f, 1.2f);
    }

    private void ring(World w, Location c, double rad, boolean hot) {
        Particle.DustOptions col = new Particle.DustOptions(hot ? Color.fromRGB(255, 60, 40) : Color.fromRGB(255, 170, 60), 1.6f);
        for (int i = 0; i < 28; i++) {
            double a = Math.PI * 2 * i / 28;
            w.spawnParticle(Particle.DUST, c.getX() + Math.cos(a) * rad, Y + 0.12, c.getZ() + Math.sin(a) * rad, 1, 0, 0, 0, 0, col);
        }
        for (int i = 0; i < 10; i++) {
            double a = Math.random() * Math.PI * 2, d = Math.sqrt(Math.random()) * rad;
            w.spawnParticle(Particle.DUST, c.getX() + Math.cos(a) * d, Y + 0.12, c.getZ() + Math.sin(a) * d, 1, 0, 0, 0, 0, col);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onMobDeath(EntityDeathEvent e) {
        String tag = e.getEntity().getPersistentDataContainer().get(tagKey, PersistentDataType.STRING);
        if (tag == null) return;
        e.getDrops().clear();
        e.setDroppedExp(0);
        UUID owner;
        try {
            owner = UUID.fromString(tag.substring(tag.indexOf(':') + 1));
        } catch (RuntimeException ex) {
            return;
        }
        Run r = runs.get(owner);
        Player p = Bukkit.getPlayer(owner);
        if (r == null || p == null) return;
        Boolean basic = r.lastBasic.remove(e.getEntity().getUniqueId());
        if (tag.startsWith("wraith:") && r.step == 5) {
            if (basic == null || basic) {
                p.sendMessage(Component.text("這隻是平 A 打死的，不算。用寶石的技能擊殺才算。", NamedTextColor.YELLOW));
                return;
            }
            r.kills++;
            plugin.wild().dropItem(e.getEntity().getLocation().add(0, 0.5, 0), "low", WRAITH_STONES);
            if (r.kills >= 3) {
                for (Zombie z : r.wraiths) if (z.isValid()) z.remove();
                r.wraiths.clear();
                advance(p, r);
            }
        } else if (tag.startsWith("guardian:") && r.step == 11) {
            r.guardian = null;
            p.showTitle(Title.title(Component.text("裂隙看守倒下了", NamedTextColor.GOLD),
                    Component.empty(), Title.Times.times(Duration.ofMillis(200), Duration.ofSeconds(2), Duration.ofMillis(500))));
            PlayerData d = plugin.data().get(p);
            if (d != null) {
                d.hp = d.maxHp();
                d.mana = d.maxMana();
                plugin.stats().sync(p, d);
            }
            advance(p, r);
        }
    }

    /** 殘影只追玩家，不去打薇拉。 */
    @EventHandler(ignoreCancelled = true)
    public void onTarget(EntityTargetEvent e) {
        String tag = e.getEntity().getPersistentDataContainer().get(tagKey, PersistentDataType.STRING);
        if (tag == null || e.getTarget() == null) return;
        if (!(e.getTarget() instanceof Player)) e.setCancelled(true);
    }

    // ------------------------------------------------------------ 死亡

    /** CityService.onDeath 最先呼叫。章節裡沒有倒地與靈界：補滿、回到這一步的起點。 */
    public boolean handleDeath(Player p) {
        Run r = runs.get(p.getUniqueId());
        if (r == null) return false;
        PlayerData d = plugin.data().get(p);
        if (d != null) {
            d.hp = d.maxHp();
            d.mana = d.maxMana();
            d.lastCombatMs = 0;
            plugin.stats().sync(p, d);
        }
        for (PotionEffect e : p.getActivePotionEffects()) p.removePotionEffect(e.getType());
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.teleport(checkpoint(r, r.step));
        if (r.step == 11) spawnGuardian(p, r);
        p.sendMessage(Component.text("你倒下了。沒關係，從這一步的起點重新開始，東西都還在。", NamedTextColor.YELLOW));
        return true;
    }

    // ------------------------------------------------------------ 通關

    private void finish(Player p, Run r) {
        end(r);
        PlayerData d = plugin.data().get(p);
        plugin.city().teleportToCity(p);
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.7f, 1f);
        if (tries.contains(p.getUniqueId())) {
            boolean replay = replays.contains(p.getUniqueId());
            restore(p, true);
            p.showTitle(Title.title(Component.text(replay ? "序章重玩完成" : "試玩完成", NamedTextColor.GOLD),
                    Component.text("角色已還原，不記錄通關", NamedTextColor.GRAY),
                    Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(3), Duration.ofMillis(600))));
            return;
        }
        if (d == null) return;
        d.storyCleared.add(CH1);
        d.storyStep = 0;
        d.freeGemUsed = true;
        plugin.guide().giveJournal(p);
        plugin.sidebar().update(p);
        plugin.data().save(plugin.data().get(p));
        p.showTitle(Title.title(Component.text("序章完成", NamedTextColor.GOLD, TextDecoration.BOLD),
                Component.text("到北側神殿找傳送使者，出發冒險吧", NamedTextColor.YELLOW),
                Title.Times.times(Duration.ofMillis(300), Duration.ofSeconds(5), Duration.ofMillis(800))));
        cityGuide(p);
    }

    private void cityGuide(Player p) {
        p.sendMessage(Component.text("序章完成！你拿到了旅者日誌，右鍵可以隨時查看提示。主城的人能幫你：", NamedTextColor.GOLD));
        String[][] rows = {
                {"傳送使者（北側神殿）", "出城去野外、更換主修元素、領取傳送祭壇"},
                {"世界之樹傳送台（東南角）", "選擇劇情章節、重玩序章；第一章要先首殺任一白階首領"},
                {"寶石商人（東側神殿）", "買技能寶石（主修的入門寶石也在這裡賣）"},
                {"防具商人（東側神殿）", "買防具、維修防具"},
                {"工藝石商人（東側神殿）", "買工藝石，改造裝備詞綴"},
                {"金錠商人（東側神殿）", "用金錠交易"},
                {"提煉師（西側神殿）", "魔法石兌換與提煉"},
                {"主城傳送祭壇（南門內）", "傳送到你在野外激活的傳送祭壇"},
                {"老獵人、城門斥候", "跟他們聊聊野外的事"}};
        for (String[] row : rows) {
            p.sendMessage(Component.text("・" + row[0] + "：", NamedTextColor.YELLOW).append(Component.text(row[1], NamedTextColor.GRAY)));
        }
        p.sendMessage(Component.text("在野外想回主城：按 Shift+F 詠唱。", NamedTextColor.LIGHT_PURPLE));
    }

    // ------------------------------------------------------------ 管理指令

    /** /ms story pass：直接記錄通關（第一次才給修為）。 */
    public void pass(Player t, String ch) {
        PlayerData d = plugin.data().get(t);
        if (d == null) return;
        Run r = runs.get(t.getUniqueId());
        if (r != null) {
            end(r);
            plugin.city().teleportToCity(t);
        }
        d.storyCleared.add(ch);
        if (CH1.equals(ch)) {
            d.storyStep = 0;
            if (d.storyXp.add(CH1)) d.xpTotal += 1;
            d.freeGemUsed = true;
            plugin.guide().giveJournal(t);
        }
        plugin.stats().sync(t, d);
        plugin.sidebar().update(t);
    }

    /** /ms story reset：回到沒玩過的狀態（修為已經給過的不會再給）。 */
    public void reset(Player t) {
        PlayerData d = plugin.data().get(t);
        if (d == null) return;
        Run r = runs.get(t.getUniqueId());
        if (r != null) end(r);
        d.storyCleared.remove(CH1);
        d.storyStep = 0;
        sendToPortal(t);
    }

    // ------------------------------------------------------------ 試玩模式

    private File tryFile(UUID u) { return new File(tryDir, u + ".yml"); }

    /** /ms story try：把角色整個收起來，換成全新角色從傳送門前開始；結束時全部還原。 */
    public boolean beginTry(Player p) { return beginTry(p, false); }

    /** 世界之樹重玩序章：一樣換成全新角色，但直接進序章；結束時還原，不記錄、不給任何東西。 */
    public boolean beginReplay(Player p) {
        if (!beginTry(p, true)) return false;
        if (!safeStart(p) && !runs.containsKey(p.getUniqueId())) {
            restore(p, true);
            return false;
        }
        return true;
    }

    private boolean beginTry(Player p, boolean replay) {
        PlayerData d = plugin.data().get(p);
        if (d == null || tries.contains(p.getUniqueId()) || runs.containsKey(p.getUniqueId())) return false;
        if (plugin.death().blocked(p)) return false;
        YamlConfiguration snap = new YamlConfiguration();
        d.save(snap);
        ItemStack[] inv = p.getInventory().getContents();
        for (int i = 0; i < inv.length; i++) if (inv[i] != null && !inv[i].getType().isAir()) snap.set("_try.inv." + i, inv[i]);
        snap.set("_try.world", p.getWorld().getName());
        snap.set("_try.x", p.getLocation().getX());
        snap.set("_try.y", p.getLocation().getY());
        snap.set("_try.z", p.getLocation().getZ());
        try {
            tryDir.mkdirs();
            snap.save(tryFile(p.getUniqueId()));
        } catch (Exception ex) {
            p.sendMessage(Component.text("無法保存角色，試玩取消。", NamedTextColor.RED));
            return false;
        }
        tries.add(p.getUniqueId());
        if (replay) replays.add(p.getUniqueId());
        plugin.city().cancelCast(p, null);
        String name = d.name;
        d.load(new YamlConfiguration());
        d.name = name;
        d.visited = true;
        p.getInventory().clear();
        MagicCircle.giveIfMissing(p);
        plugin.stats().fill(p);
        plugin.stats().sync(p, d);
        plugin.sidebar().update(p);
        if (replay) {
            p.sendMessage(Component.text("重玩序章：你暫時是全新角色。打完、按 Shift+F 回城詠唱離開，或下線，原本的角色都會完整還原。", NamedTextColor.LIGHT_PURPLE));
            return true;
        }
        p.sendMessage(Component.text("試玩模式：你現在是全新角色。打完序章、輸入 /ms story try exit，或下線，都會還原原本的角色（不記錄通關）。", NamedTextColor.LIGHT_PURPLE));
        sendToPortal(p);
        return true;
    }

    /** /leave：試玩、重玩的人直接結束並還原；新玩家回到主城傳送門前（進度保留）。 */
    public boolean leaveCommand(Player p) {
        Run r = runs.get(p.getUniqueId());
        if (tries.contains(p.getUniqueId())) return exitTry(p);
        if (r == null) return false;
        end(r);
        p.sendMessage(Component.text("你離開了序章，進度停在第 " + r.step + " 步。走進主城傳送門可以接著玩。", NamedTextColor.YELLOW));
        sendToPortal(p);
        return true;
    }

    private void leaveHint(Player p) {
        p.sendMessage(Component.text("想直接結束：", NamedTextColor.GRAY)
                .append(Component.text("［點這裡離開］", NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                        .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/leave"))
                        .hoverEvent(net.kyori.adventure.text.event.HoverEvent.showText(Component.text("結束並還原原本的角色"))))
                .append(Component.text("　或輸入 /leave", NamedTextColor.GRAY)));
    }

    public boolean exitTry(Player p) {
        if (!tries.contains(p.getUniqueId())) return false;
        Run r = runs.get(p.getUniqueId());
        if (r != null) end(r);
        restore(p, true);
        return true;
    }

    /** 還原試玩前的角色。back＝送回原本的位置。 */
    private void restore(Player p, boolean back) {
        File f = tryFile(p.getUniqueId());
        tries.remove(p.getUniqueId());
        boolean replay = replays.remove(p.getUniqueId());
        if (!f.exists()) return;
        YamlConfiguration snap = YamlConfiguration.loadConfiguration(f);
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        d.load(snap);
        p.getInventory().clear();
        if (snap.isConfigurationSection("_try.inv")) {
            for (String k : snap.getConfigurationSection("_try.inv").getKeys(false)) {
                try {
                    p.getInventory().setItem(Integer.parseInt(k), snap.getItemStack("_try.inv." + k));
                } catch (RuntimeException ignored) { }
            }
        }
        plugin.stats().sync(p, d);
        plugin.sidebar().update(p);
        plugin.data().save(d);
        if (!f.delete()) f.deleteOnExit();
        if (back) {
            World w = Bukkit.getWorld(snap.getString("_try.world", ""));
            Location was = w == null ? null : new Location(w, snap.getDouble("_try.x"), snap.getDouble("_try.y"), snap.getDouble("_try.z"));
            if (was != null && plugin.worldTree().inScene(was)) plugin.worldTree().teleport(p);
            else if (w != null && !w.getName().equals(plugin.cityBuilder().dungeonWorld() == null ? "" : plugin.cityBuilder().dungeonWorld().getName())) {
                p.teleport(was);
            } else plugin.city().teleportToCity(p);
        }
        p.sendMessage(Component.text(replay ? "序章重玩結束，原本的角色已還原。" : "試玩結束，原本的角色已還原。", NamedTextColor.LIGHT_PURPLE));
    }

    // ------------------------------------------------------------ 互動

    @EventHandler(priority = EventPriority.HIGH)
    public void onVera(PlayerInteractEntityEvent e) {
        String tag = e.getRightClicked().getPersistentDataContainer().get(tagKey, PersistentDataType.STRING);
        if (tag == null || !tag.startsWith("vera:")) return;
        e.setCancelled(true);
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        Run r = runs.get(p.getUniqueId());
        if (r == null) return;
        PlayerData d = plugin.data().get(p);
        if (r.step >= 5 && r.step <= 11 && d != null && !hasGem(p)) {
            giveGem(p, d, false);
            return;
        }
        say(p, r.step);
        remind(p, r);
        if (tries.contains(p.getUniqueId())) leaveHint(p);
        if (r.step >= 2 && r.step < STEPS) com.magicsurvival.ui.ElementMenu.openVera(plugin, p, HINTS[r.step]);
    }

    /** 元素殘影、裂隙看守不會被太陽燒（技能點火是 ByEntity／ByBlock，照常）。 */
    @EventHandler(ignoreCancelled = true)
    public void onSunBurn(org.bukkit.event.entity.EntityCombustEvent e) {
        if (e.getClass() != org.bukkit.event.entity.EntityCombustEvent.class) return;
        String tag = e.getEntity().getPersistentDataContainer().get(tagKey, PersistentDataType.STRING);
        if (tag != null && (tag.startsWith("wraith:") || tag.startsWith("guardian:"))) e.setCancelled(true);
    }

    /** 序章裡不能丟道具（手持魔法陣按 Q 照常開寶石介面，由 CircleListener 處理）。 */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onDrop(org.bukkit.event.player.PlayerDropItemEvent e) {
        Player p = e.getPlayer();
        if (!inRun(p) || MagicCircle.is(e.getItemDrop().getItemStack())) return;
        e.setCancelled(true);
        p.sendActionBar(Component.text("序章裡不能丟道具。", NamedTextColor.RED));
    }

    /** 舊的序章場地可能還留著附魔台：一律不能打開。 */
    @EventHandler(priority = EventPriority.HIGH)
    public void onTable(PlayerInteractEvent e) {
        if (e.getClickedBlock() == null || e.getClickedBlock().getType() != Material.ENCHANTING_TABLE) return;
        if (!inArea(e.getClickedBlock().getLocation())) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(Component.text("祭壇只是裝飾，不用放東西。寶石介面：拿著寶石按右鍵，或拿著魔法陣按 Q。", NamedTextColor.YELLOW));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onStele(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_BLOCK || e.getClickedBlock() == null) return;
        if (e.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        Player p = e.getPlayer();
        Run r = runs.get(p.getUniqueId());
        if (r == null) return;
        var b = e.getClickedBlock();
        String el = r.steles.get(key(b.getX(), b.getY(), b.getZ()));
        if (el == null) return;
        e.setCancelled(true);
        if (r.step < 2) {
            p.sendMessage(Component.text("先去跟先知薇拉說話。", NamedTextColor.YELLOW));
            return;
        }
        com.magicsurvival.ui.ElementMenu.openStele(plugin, p, el);
    }

    @EventHandler(ignoreCancelled = true)
    public void onBreak(BlockBreakEvent e) {
        if (inArea(e.getBlock().getLocation()) && e.getPlayer().getGameMode() != org.bukkit.GameMode.CREATIVE) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (inArea(e.getBlock().getLocation()) && e.getPlayer().getGameMode() != org.bukkit.GameMode.CREATIVE) e.setCancelled(true);
    }

    /** 聖所不自然生怪；主城的傳送門不生殭屍豬人。 */
    @EventHandler(ignoreCancelled = true)
    public void onSpawn(CreatureSpawnEvent e) {
        var reason = e.getSpawnReason();
        if (plugin.cityBuilder().isCity(e.getLocation().getWorld()) && reason == CreatureSpawnEvent.SpawnReason.NETHER_PORTAL) {
            e.setCancelled(true);
            return;
        }
        if (inArea(e.getLocation()) && (reason == CreatureSpawnEvent.SpawnReason.NATURAL || reason == CreatureSpawnEvent.SpawnReason.REINFORCEMENTS)) {
            e.setCancelled(true);
        }
    }

    /** 主城傳送門只是外觀，不會把人送去地獄。 */
    @EventHandler(ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        if (plugin.cityBuilder().isCity(e.getFrom().getWorld())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent e) {
        if (plugin.cityBuilder().isCity(e.getFrom().getWorld())) e.setCancelled(true);
    }

    private boolean inArea(Location l) {
        World dw = Bukkit.getWorld(CityBuilder.DUNGEON_WORLD);
        return dw != null && dw.equals(l.getWorld()) && l.getX() < X0 + 30 && l.getX() > X0 - 30;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x + 4_194_304) << 38) | ((long) (y + 2048) << 26) | (z + 33_554_432L);
    }

    // ------------------------------------------------------------ 場地

    private void set(Run r, int rx, int ry, int rz, Material m) {
        r.w.getBlockAt(r.bx(rx), Y + ry, r.bz(rz)).setType(m, false);
    }

    private static final Material[][] STELE = {
            {Material.RED_NETHER_BRICKS, Material.MAGMA_BLOCK},
            {Material.PACKED_ICE, Material.BLUE_ICE},
            {Material.WAXED_CUT_COPPER, Material.WAXED_COPPER_BULB},
            {Material.MOSSY_COBBLESTONE, Material.MOSS_BLOCK},
            {Material.GREEN_TERRACOTTA, Material.VERDANT_FROGLIGHT},
            {Material.PURPUR_PILLAR, Material.CRYING_OBSIDIAN}};

    /** 根脈聖所：25 × 95 的長廊，依序是甦醒大廳、練習靶場、裂隙、祭壇、看守競技場。 */
    private void build(Run r) {
        for (int rz = -3; rz <= 93; rz++) {
            for (int rx = -13; rx <= 13; rx++) {
                boolean edge = Math.abs(rx) == 13 || rz == -3 || rz == 93;
                Material floor;
                if (rz < 15) floor = (Math.abs(rx) + rz) % 7 == 0 ? Material.CHISELED_DEEPSLATE : Material.POLISHED_DEEPSLATE;
                else if (rz < 32) floor = Material.DEEPSLATE_TILES;
                else if (rz < 52) floor = (rx * 7 + rz * 3) % 5 == 0 ? Material.CRACKED_DEEPSLATE_TILES : Material.TUFF_BRICKS;
                else if (rz < 66) floor = Material.POLISHED_BLACKSTONE_BRICKS;
                else floor = (rx + rz) % 2 == 0 ? Material.POLISHED_BLACKSTONE : Material.BLACKSTONE;
                if (rx % 6 == 0 && rz % 6 == 0 && !edge) floor = Material.SEA_LANTERN;
                set(r, rx, -2, rz, Material.DEEPSLATE);
                set(r, rx, -1, rz, edge ? Material.DEEPSLATE_BRICKS : floor);
                for (int ry = 0; ry <= 6; ry++) {
                    Material m = Material.AIR;
                    if (edge && ry <= 4) m = Material.DEEPSLATE_BRICKS;
                    if (edge && ry == 5) m = (rx + rz) % 8 == 0 ? Material.LANTERN : Material.AIR;
                    set(r, rx, ry, rz, m);
                }
            }
        }
        // 房間之間的牆：中間的門先封住，這一關做完才打開
        for (int gz : DOOR_Z) {
            for (int rx = -12; rx <= 12; rx++) for (int ry = 0; ry <= 5; ry++) set(r, rx, ry, gz, Material.DEEPSLATE_BRICKS);
            for (int ry = 0; ry <= 3; ry++) { set(r, -2, ry, gz, Material.POLISHED_BLACKSTONE); set(r, 2, ry, gz, Material.POLISHED_BLACKSTONE); }
            for (int rx = -2; rx <= 2; rx++) set(r, rx, 3, gz, Material.CHISELED_POLISHED_BLACKSTONE);
            for (int rx = -1; rx <= 1; rx++) for (int ry = 0; ry <= 2; ry++) set(r, rx, ry, gz, Material.TINTED_GLASS);
            set(r, -3, 2, gz, Material.SOUL_LANTERN);
            set(r, 3, 2, gz, Material.SOUL_LANTERN);
        }
        // 六座根脈石碑
        r.steles.clear();
        int[] xs = {-10, -6, -2, 2, 6, 10};
        for (int i = 0; i < 6; i++) {
            String el = com.magicsurvival.core.Elements.PLAYABLE.get(i);
            set(r, xs[i], 0, 11, Material.POLISHED_BLACKSTONE);
            set(r, xs[i], 1, 11, STELE[i][0]);
            set(r, xs[i], 2, 11, STELE[i][0]);
            set(r, xs[i], 3, 11, STELE[i][1]);
            for (int ry = 0; ry <= 3; ry++) r.steles.put(key(r.bx(xs[i]), Y + ry, r.bz(11)), el);
        }
        // 裂隙：哭泣黑曜石的裂縫
        for (int rx = -2; rx <= 2; rx++) {
            set(r, rx, -1, 47, Material.CRYING_OBSIDIAN);
            if (Math.abs(rx) <= 1) set(r, rx, -1, 48, Material.OBSIDIAN);
        }
        // 祭壇
        for (int rx = -2; rx <= 2; rx++) for (int rz = 56; rz <= 60; rz++) {
            if (Math.abs(rx) == 2 || rz == 56 || rz == 60) set(r, rx, -1, rz, Material.GOLD_BLOCK);
        }
        set(r, 0, 0, 58, Material.GILDED_BLACKSTONE);     // 只是裝飾，不能互動
        set(r, 0, 1, 58, Material.AMETHYST_CLUSTER);
        // 看守競技場邊的柱子
        for (int[] c : new int[][]{{-9, 72}, {9, 72}, {-9, 88}, {9, 88}}) {
            for (int ry = 0; ry <= 3; ry++) set(r, c[0], ry, c[1], Material.POLISHED_BLACKSTONE_BRICK_WALL);
            set(r, c[0], 4, c[1], Material.SOUL_LANTERN);
        }
    }

    /** 打開一道門（重複呼叫沒關係）。fx＝這一步剛解鎖，放特效與聲音。 */
    private void openDoor(Run r, int gz, boolean fx) {
        for (int rx = -1; rx <= 1; rx++) for (int ry = 0; ry <= 2; ry++) set(r, rx, ry, gz, Material.AIR);
        if (!fx) return;
        Location at = r.at(0, 1.2, gz);
        r.w.spawnParticle(Particle.REVERSE_PORTAL, at, 80, 1.0, 1.0, 0.3, 0.05);
        r.w.playSound(at, Sound.BLOCK_BEACON_ACTIVATE, 0.8f, 1.3f);
        Player p = Bukkit.getPlayer(r.who);
        if (p != null) p.sendMessage(Component.text("前方的門打開了。", NamedTextColor.AQUA));
    }

    private void spawnLabels(Run r) {
        int[] xs = {-10, -6, -2, 2, 6, 10};
        for (int i = 0; i < 6; i++) {
            String el = com.magicsurvival.core.Elements.PLAYABLE.get(i);
            label(r, r.at(xs[i], 4.4, 11), Component.text(com.magicsurvival.core.Elements.name(el) + "之根脈", com.magicsurvival.core.Elements.color(el), TextDecoration.BOLD));
        }
        label(r, r.at(0, 3.2, 47), Component.text("裂隙", NamedTextColor.DARK_PURPLE, TextDecoration.BOLD));
        label(r, r.at(0, 3.0, 58), Component.text("寶石祭壇", NamedTextColor.GOLD, TextDecoration.BOLD)
                .append(Component.text("\n這裡只是裝飾，不用放東西", NamedTextColor.WHITE).decoration(TextDecoration.BOLD, false))
                .append(Component.text("\n寶石介面：拿著寶石按右鍵，或拿著魔法陣按 Q", NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, false))
                .append(Component.text("\n升級寶石、裝輔助都在裡面", NamedTextColor.YELLOW).decoration(TextDecoration.BOLD, false)));
    }

    private void label(Run r, Location at, Component text) {
        r.stuff.add(r.w.spawn(at, TextDisplay.class, t -> {
            t.text(text);
            t.setBillboard(org.bukkit.entity.Display.Billboard.CENTER);
            t.setPersistent(false);
            t.setShadowed(true);
            t.setBackgroundColor(Color.fromARGB(150, 20, 10, 40));
        }));
    }
}
