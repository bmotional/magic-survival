package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.Mob;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.scheduler.BukkitRunnable;

import java.util.ArrayList;
import java.util.List;

/** 測試版首領副本：巨魔競技場（單一實例）。進入、戰鬥、結算、離開。 */
/** 測試版首領副本：每一組玩家各自一座競技場（最多同時 6 組，在副本世界裡錯開位置）。進入、戰鬥、結算、離開。 */
public class DungeonService implements Listener {
    public static final java.util.Set<String> SUPPORTED = java.util.Set.of("troll", "minotaur", "harpy", "satyr", "draugr", "centaur", "sphinx", "frost_giant", "valkyrie",
            "medusa", "hydra", "cerberus", "ares", "hel", "fenrir",
            "cacus", "arachne", "skadi", "siren", "jormungandr", "typhon", "nidhogg");

    /**
     * 首領規格表（新增首領只要在這裡加一行、在 ArenaBuilder 加場地、在 gen_boss.py 加模型）。
     * body＝隱形本體（判定框）；scale＝本體倍率；vis＝模型倍率；drop＝模型下移（飛行首領）；chase＝地面追擊每 tick 步長；
     * flier＝飛行 AI（羽刃連射／俯衝／陣風）；charge＝遠距離招式用衝撞（否則擲石）。
     */
    record Spec(EntityType body, double scale, double hp, double vis, double drop, double chase, boolean flier, boolean charge,
                NamedTextColor col, BossBar.Color bar, String intro) {}

    private static final java.util.Map<String, Spec> SPECS = new java.util.HashMap<>();
    static {
        SPECS.put("troll", new Spec(EntityType.IRON_GOLEM, 1.3, 400, 1.2, 0, 0.2, false, false, NamedTextColor.DARK_GREEN, BossBar.Color.GREEN, "你踏進了巨魔的巢穴……"));
        SPECS.put("minotaur", new Spec(EntityType.RAVAGER, 2.35, 600, 1.0, 0, 0.27, false, true, NamedTextColor.DARK_RED, BossBar.Color.RED, "你踏進了彌諾陶洛斯的競技場……"));
        SPECS.put("harpy", new Spec(EntityType.PHANTOM, 3.2, 320, 1.3, 1.4, 0.2, true, false, NamedTextColor.YELLOW, BossBar.Color.WHITE, "風在競技場裡盤旋，羽毛從天而降……"));
        // 以下為暫定規格（第二批）
        SPECS.put("satyr", new Spec(EntityType.ZOMBIE, 1.3, 360, 0.95, 0, 0.22, false, false, NamedTextColor.GREEN, BossBar.Color.GREEN, "林間空地傳來笛聲與醉意的笑……"));
        SPECS.put("draugr", new Spec(EntityType.ZOMBIE, 1.4, 420, 1.0, 0, 0.2, false, false, NamedTextColor.DARK_GRAY, BossBar.Color.WHITE, "古塚的石門在你身後關上，亡者緩緩睜眼……"));
        SPECS.put("centaur", new Spec(EntityType.RAVAGER, 1.3, 520, 1.25, 0, 0.26, false, false, NamedTextColor.GOLD, BossBar.Color.YELLOW, "草原上蹄聲雷動，半人馬拉開了長弓……"));
        SPECS.put("sphinx", new Spec(EntityType.RAVAGER, 1.3, 560, 1.0, 0, 0.2, false, false, NamedTextColor.GOLD, BossBar.Color.YELLOW, "黃沙之中，斯芬克斯抬起了頭：答不出，就留下來吧。"));
        SPECS.put("frost_giant", new Spec(EntityType.IRON_GOLEM, 2.0, 700, 1.75, 0, 0.18, false, false, NamedTextColor.AQUA, BossBar.Color.BLUE, "冰廳深處，霜巨人踏碎了冰面……"));
        // 紅階以上（暫定）：模型以 1 格＝1 公尺的真實比例製作，倍率一律 1.0；判定框倍率依體型換算
        SPECS.put("medusa", new Spec(EntityType.IRON_GOLEM, 1.25, 800, 1.0, 0, 0.16, false, false, NamedTextColor.GREEN, BossBar.Color.GREEN, "石像群中，蛇髮的低語在你耳邊響起：別看她的眼睛……"));
        SPECS.put("hydra", new Spec(EntityType.RAVAGER, 4.0, 1200, 1.0, 0, 0.12, false, false, NamedTextColor.DARK_GREEN, BossBar.Color.GREEN, "沼澤翻湧，九顆蛇頭同時從霧中抬起……"));
        SPECS.put("cerberus", new Spec(EntityType.RAVAGER, 2.7, 1000, 1.0, 0, 0.3, false, false, NamedTextColor.RED, BossBar.Color.RED, "冥府之門前，三雙燃燒的眼睛同時盯上了你……"));
        SPECS.put("ares", new Spec(EntityType.IRON_GOLEM, 2.65, 1500, 1.0, 0, 0.2, false, false, NamedTextColor.DARK_RED, BossBar.Color.RED, "戰鼓震天，戰神阿瑞斯拔出了他的長矛。"));
        SPECS.put("hel", new Spec(EntityType.IRON_GOLEM, 1.7, 1600, 1.0, 0, 0.18, false, false, NamedTextColor.DARK_PURPLE, BossBar.Color.PURPLE, "海姆冥界的寒風吹熄了所有的光，亡者女王抬起頭。"));
        SPECS.put("fenrir", new Spec(EntityType.RAVAGER, 6.0, 2200, 1.5, 0, 0.3, false, false, NamedTextColor.AQUA, BossBar.Color.BLUE, "鎖鏈崩斷的聲音響徹冰原，芬里爾張開了嘴。"));
        // 第三批（12/13）：還沒有專屬模型，先用原版身體顯示（見 hasRig）
        SPECS.put("cacus", new Spec(EntityType.HUSK, 1.5, 420, 1.0, 0, 0.21, false, false, NamedTextColor.GOLD, BossBar.Color.RED, "濃煙從洞口湧出，卡庫斯拖著燒紅的手走了出來……"));
        SPECS.put("arachne", new Spec(EntityType.SPIDER, 2.2, 560, 1.0, 0, 0.24, false, false, NamedTextColor.DARK_GREEN, BossBar.Color.GREEN, "石柱間掛滿了蛛網，織女阿拉克涅從暗處垂了下來……"));
        SPECS.put("skadi", new Spec(EntityType.STRAY, 2.8, 900, 1.0, 0, 0.24, false, false, NamedTextColor.AQUA, BossBar.Color.BLUE, "山口的風雪停了一瞬，斯卡蒂踩著雪板從北坡滑下。"));
        SPECS.put("siren", new Spec(EntityType.DROWNED, 1.75, 850, 1.0, 0, 0.22, false, false, NamedTextColor.DARK_AQUA, BossBar.Color.BLUE, "礁島上傳來歌聲……別聽得太入神。"));
        SPECS.put("jormungandr", new Spec(EntityType.ELDER_GUARDIAN, 3.0, 2300, 1.0, 0, 0.22, false, false, NamedTextColor.DARK_AQUA, BossBar.Color.BLUE, "海面下的巨大身軀圍成了一個環——你已經在環裡了。"));
        SPECS.put("typhon", new Spec(EntityType.GIANT, 1.0, 2400, 1.0, 0, 0.16, false, false, NamedTextColor.DARK_RED, BossBar.Color.RED, "火山口裡站起一個比山還高的身影：堤豐。"));
        SPECS.put("nidhogg", new Spec(EntityType.RAVAGER, 3.2, 2300, 1.0, 0, 0.24, false, false, NamedTextColor.DARK_GREEN, BossBar.Color.GREEN, "世界樹的根下傳來啃咬聲，黑龍尼德霍格抬起了頭。"));
        SPECS.put("valkyrie", new Spec(EntityType.PHANTOM, 3.2, 480, 1.3, 1.4, 0.2, true, false, NamedTextColor.WHITE, BossBar.Color.PURPLE, "天空神殿的鐘聲響起，女武神振翅而來……"));
    }

    private static final long MELEE_CD = 2000, SLAM_CD = 10000, ROCK_CD = 8000;
    public static final String[] DIFF_NAME = {"簡單", "中等", "困難", "夢魘"};
    private static final int MAX_RUNS = 6;
    private static final int SLOT_SPACING = 400;

    private final MagicSurvivalPlugin plugin;
    private final List<Run> runs = new ArrayList<>();

    public DungeonService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        // 保險：不在副本世界的人，一律還原自己的天氣與時間
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (java.util.Iterator<java.util.UUID> it = envSet.iterator(); it.hasNext(); ) {
                Player q = Bukkit.getPlayer(it.next());
                if (q == null) { it.remove(); continue; }
                if (!q.getWorld().getName().equals(CityBuilder.DUNGEON_WORLD)) { resetEnv(q); it.remove(); }
            }
        }, 100L, 100L);
    }

    private final java.util.Set<java.util.UUID> envSet = new java.util.HashSet<>();

    /** 每隻首領固定的時間與天氣（只改打副本的人自己的畫面，不動主世界）。{時間(tick), 下雨(1)}；沒列的一律晴天正午。 */
    private static long[] envOf(String id) {
        return switch (id) {
            case "hydra" -> new long[]{12900, 1};
            case "fenrir", "hel", "troll", "draugr" -> new long[]{18000, 0};
            case "ares", "medusa" -> new long[]{12500, 0};
            case "cerberus" -> new long[]{14000, 0};
            case "harpy", "siren" -> new long[]{8000, 1};
            case "cacus", "arachne", "nidhogg" -> new long[]{18000, 0};
            case "skadi" -> new long[]{10000, 0};
            case "jormungandr" -> new long[]{13000, 1};
            case "typhon" -> new long[]{14000, 0};
            default -> new long[]{6000, 0};
        };
    }

    /** 有沒有專屬模型（沒有就直接顯示原版身體，不去載入骨架）。 */
    private boolean hasRig(String rig) {
        try (var in = plugin.getResource("bossrig/" + rig + ".json")) { return in != null; } catch (java.io.IOException e) { return false; }
    }

    private void applyEnv(Player p, String id) {
        long[] e = envOf(id);
        p.setPlayerTime(e[0], false);
        p.setPlayerWeather(e[1] == 1 ? org.bukkit.WeatherType.DOWNFALL : org.bukkit.WeatherType.CLEAR);
        envSet.add(p.getUniqueId());
    }

    private void resetEnv(Player p) {
        p.resetPlayerTime();
        p.resetPlayerWeather();
    }

    /** 離開副本：還原首領戰改過的時間與天氣（沒改過就不動，免得蓋掉生態域的天氣）。 */
    public void clearEnv(Player p) {
        if (envSet.remove(p.getUniqueId())) resetEnv(p);
    }

    /** 離開副本：收起所有首領戰的血條。 */
    public void hideBars(Player p) {
        for (Run r : runs) if (r.bar != null) p.hideBossBar(r.bar);
    }

    /** 是否有任何一場副本正在打。 */
    public boolean active() {
        for (Run r : runs) if (r.active()) return true;
        return false;
    }

    /** 競技場名額已滿。 */
    public boolean full() {
        return runs.size() >= MAX_RUNS;
    }

    /** /leave：在結算小屋裡的人可以不用等 10 秒，立刻回到原本的位置。 */
    public boolean leave(Player p) {
        for (Run r : runs) if (r.settled.contains(p.getUniqueId()) && r.origin.containsKey(p.getUniqueId())) { r.settled.remove(p.getUniqueId()); r.sendBack(p); return true; }
        return false;
    }

    private Run runOf(Player p) {
        for (Run r : runs) if (r.origin.containsKey(p.getUniqueId())) return r;
        return null;
    }

    /** 首領的弱點（芬里爾的臉）：打中它＝打中首領並乘上倍率。 */
    public record Weak(LivingEntity boss, double mult) {}

    /** 這個實體如果是某隻首領的弱點判定，回傳首領與倍率；否則 null。 */
    public Weak weakPoint(org.bukkit.entity.Entity e) {
        if (e == null) return null;
        for (Run r : runs) {
            if (r.troll == null || r.kit == null) continue;
            double m = r.kit.weakMult(e);
            if (m > 0) return new Weak(r.troll, m);
        }
        return null;
    }

    /** 這隻首領身上有沒有弱點判定（有的話，同一下技能同時打到身體和弱點只算一次）。 */
    public boolean hasWeakPoint(org.bukkit.entity.Entity e) {
        for (Run r : runs) if (r.troll != null && r.troll.equals(e) && r.kit != null) return r.kit.hasWeakPoint();
        return false;
    }

    /** 弱點判定本身不會受傷：原版攻擊（近戰、箭）轉給首領，其他傷害一律取消。 */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onWeakDamaged(org.bukkit.event.entity.EntityDamageEvent e) {
        Weak w = weakPoint(e.getEntity());
        if (w == null) return;
        e.setCancelled(true);
        if (plugin.damage().hitting || !(e instanceof EntityDamageByEntityEvent be) || !(e.getEntity() instanceof LivingEntity le)) return;
        Player p = be.getDamager() instanceof Player pl ? pl
                : be.getDamager() instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Player pl2 ? pl2 : null;
        if (p != null && e.getDamage() > 0) plugin.damage().hit(p, le, e.getDamage(), false);
    }

    /** 這個實體是不是某一場副本的首領（首領有自己的血條）。 */
    public boolean isBoss(org.bukkit.entity.Entity e) {
        for (Run r : runs) {
            if (r.troll == e) return true;
        }
        return false;
    }

    /** 這個實體如果是某一場副本的首領，回傳首領代號；否則 null（技能的硬控縮短用）。 */
    public String bossIdOf(org.bukkit.entity.Entity e) {
        for (Run r : runs) {
            if (r.troll == e) return r.bossId();
        }
        return null;
    }

    public boolean isInside(Player p) {
        Run r = runOf(p);
        return r != null && r.isInside(p);
    }

    /** 還跟某一場副本有關（戰場、復活室、休息區或結算小屋）。 */
    public boolean involved(Player p) { return runOf(p) != null; }

    public boolean handleDeath(Player p) {
        Run r = runOf(p);
        return r != null && r.handleDeath(p);
    }

    /** 測試用：下一場副本首領生命按「多幾位假隊友」計算（只影響人數加成）。 */
    private int testExtraMembers = 0;
    public void setTestExtra(int n) { testExtraMembers = Math.max(0, Math.min(5, n)); }
    public int testExtra() { return testExtraMembers; }

    /** 測試用：把自己在這場副本的剩餘死亡機會設為 n（0 以上）。回傳 false＝不在副本內。 */
    public boolean setChances(Player p, int n) {
        Run r = runOf(p);
        return r != null && r.setChances(p, n);
    }

    public String enter(List<Player> party) {
        return enter(party, null);
    }

    public String enter(List<Player> party, String fort) {
        return enter(party, fort, "troll");
    }

    public String enter(List<Player> party, String fort, String boss) {
        return enter(party, fort, boss, 0);
    }

    public String enter(List<Player> party, String fort, String boss, int diff) {
        if (party.isEmpty()) return "沒有玩家可以進入。";
        if (runs.size() >= MAX_RUNS) return "所有副本競技場都在使用中，請稍後。";
        for (Player p : party) {
            Run old = runOf(p);
            if (old != null && old.isInside(p)) return p.getName() + " 已經在副本裡了。";
        }
        int slot = 0;
        while (true) {
            boolean used = false;
            for (Run r : runs) if (r.slot == slot) used = true;
            if (!used) break;
            slot++;
        }
        Run r = new Run(slot);
        runs.add(r);
        String err = r.start(party, fort, boss, diff);
        if (err != null) runs.remove(r);
        return err;
    }

    /** 管理用：強制結束所有副本。 */
    /** 除錯：回報競技場裡首領與模型的位置。 */
    public String debugBoss() {
        for (Run r : runs) {
            if (r.troll != null && !r.troll.isDead()) return BossVisual.debug(r.troll);
        }
        return "目前沒有進行中的首領戰";
    }

    public String abort() {
        if (runs.isEmpty()) return "目前沒有進行中的副本。";
        for (Run r : new ArrayList<>(runs)) r.abortRun();
        return null;
    }

    public void shutdown() {
        for (Run r : new ArrayList<>(runs)) {
            // 關服前把還在名單上的人清乾淨、送回進來的地方（不消耗要塞小屋）
            for (java.util.UUID id : new ArrayList<>(r.origin.keySet())) {
                Player q = Bukkit.getPlayer(id);
                if (q == null) continue;
                try { r.sendBack(q); } catch (Throwable ex) { plugin.getLogger().warning("首領戰送回 " + q.getName() + " 失敗：" + ex); }
            }
            r.end(true);
        }
    }

    @EventHandler
    public void onDeath(EntityDeathEvent e) {
        if (com.magicsurvival.core.boss.Fx.isFx(e.getEntity())) { e.getDrops().clear(); e.setDroppedExp(0); }
        for (Run r : new ArrayList<>(runs)) {
            if (r.troll != null && e.getEntity().equals(r.troll)) {
                r.onBossDeath(e);
                return;
            }
        }
    }

    /** 首領不會被環境傷害弄死：頭伸進牆裡的窒息、擠壓、摔落、岩漿與火都不算。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onBossEnv(org.bukkit.event.entity.EntityDamageEvent e) {
        switch (e.getCause()) {
            case SUFFOCATION, CRAMMING, FALL, FLY_INTO_WALL, LAVA, FIRE, FIRE_TICK, HOT_FLOOR, DROWNING -> { }
            default -> { return; }
        }
        for (Run r : runs) {
            if (r.troll != null && e.getEntity().equals(r.troll)) {
                e.setCancelled(true);
                return;
            }
        }
    }

    /** 首領受到的傷害倍率：九頭蛇喘息 +30%；各首領的易傷、無敵（海拉萬物同泣）等由專屬招式決定。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onBossTaken(EntityDamageByEntityEvent e) {
        for (Run r : runs) {
            if (r.troll != null && e.getEntity().equals(r.troll)) {
                double m = r.hyTired ? 1.3 : 1.0;
                if (r.kit != null) {
                    Player src = e.getDamager() instanceof Player pl ? pl : null;
                    double k = r.kit.takenMult(src);
                    if (k <= 0) { e.setCancelled(true); return; }
                    m *= k;
                }
                if (m != 1.0) e.setDamage(e.getDamage() * m);
                return;
            }
        }
    }

    /** 玩家技能打中東西（DamageService 呼叫）：記錄輸出、交給首領的專屬機制（例如九頭蛇的火燒斷頸）。 */
    public void noteHit(Player src, LivingEntity target, double amount, String element) {
        for (Run r : runs) {
            if (r.troll == null) continue;
            if (target == r.troll || (r.kit != null && r.kit.owns(target))) { r.noteHit(src, target, amount, element); return; }
        }
    }

    /** 首領的原版攻擊一律取消，傷害全由首領 AI 自己結算。 */
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onVanilla(EntityDamageByEntityEvent e) {
        for (Run r : runs) {
            if (r.troll != null && e.getDamager().equals(r.troll)) {
                e.setCancelled(true);
                return;
            }
        }
        if (com.magicsurvival.core.boss.Fx.isFx(e.getDamager())) e.setCancelled(true);     // 召喚物的原版攻擊也取消
    }

    // ================================================================ 單一場副本

    private final class Run implements com.magicsurvival.core.boss.BossArena {
        final int slot;
        com.magicsurvival.core.boss.BossKit kit;
        com.magicsurvival.core.boss.Fx fx;
        boolean kitHold = false;
        int castTok = 0;
        Player forcedTarget;
        double leashR = 0;
        // ---- 戰後報告 ----
        final java.util.Map<String, double[]> rMove = new java.util.LinkedHashMap<>();      // 招式 → {實際扣血, 命中次數}
        final java.util.Map<java.util.UUID, double[]> rPlayer = new java.util.LinkedHashMap<>(); // 玩家 → {輸出, 承受, 倒下}
        final java.util.Map<java.util.UUID, String> rLastMove = new java.util.HashMap<>();
        final java.util.Map<java.util.UUID, String> rNames = new java.util.HashMap<>();
        final java.util.Map<String, Integer> rDeathBy = new java.util.LinkedHashMap<>();
        double rField, rBody;
        long rStart;
        boolean reported;

        Run(int slot) {
            this.slot = slot;
        }

    private int half = 16;            // 競技場半徑（依首領而不同）
    private int ceilH = 9;
    private Mob troll;
    private String bossId = "troll";
    private String bossName = "巨魔";
    private Spec spec() { return SPECS.getOrDefault(bossId, SPECS.get("troll")); }
    private BossBar bar;
    private BukkitRunnable ai;
    private long nextMelee, nextSlam, nextRock;
    private boolean casting;
    private Location center;
    /** 每位玩家各自的死亡機會（簡單難度 6：前 5 次死亡復活，第 6 次就被淘汰到休息區）。 */
    private final java.util.Map<java.util.UUID, Integer> chancesOf = new java.util.HashMap<>();
    /** 死亡機會用完、待在休息區的玩家。 */
    private final java.util.Set<java.util.UUID> eliminated = new java.util.HashSet<>();
    private String fortId;
    private final java.util.Map<java.util.UUID, Location> origin = new java.util.HashMap<>();
    private static final int START_CHANCES = 6;
    private int maxChances = START_CHANCES;
    private int difficulty;
        private static final double[] DIFF_HP = {1.0, 1.3, 1.7, 2.2};

    public boolean active() {
        return troll != null && !troll.isDead();
    }

    private Location arenaCenter() {
        World w = plugin.cityBuilder().dungeonWorld();
        if (w == null) w = plugin.city().city().getWorld();
        return new Location(w, slot * SLOT_SPACING, 150, 0, 0, 0);
    }

    private void build(Location c) {
        ArenaBuilder.build(c, bossId, half, ceilH);
    }

    /** 副本進行中、是參加者，而且人真的在競技場或復活室裡才算「副本內」。 */
    public boolean isInside(Player p) {
        return active() && origin.containsKey(p.getUniqueId()) && physicallyIn(p.getLocation());
    }

    private boolean physicallyIn(Location l) {
        if (center == null || l.getWorld() == null || !l.getWorld().equals(center.getWorld())) return false;
        boolean arena = Math.abs(l.getX() - center.getX()) <= half + 1 && Math.abs(l.getZ() - center.getZ()) <= half + 1
                && Math.abs(l.getY() - center.getY()) < ceilH + 6;
        Location rv = reviveCenter();
        boolean room = Math.abs(l.getX() - rv.getX()) <= 5 && Math.abs(l.getZ() - rv.getZ()) <= 5 && Math.abs(l.getY() - rv.getY()) < 8;
        return arena || room;
    }

    private final java.util.Map<java.util.UUID, Long> outSince = new java.util.HashMap<>();

    /** 離開副本範圍超過 4 秒（或離線）就取消參加資格，不會再被當成副本進行中。 */
    private void pruneMembers() {
        long now = System.currentTimeMillis();
        List<Player> left = new ArrayList<>();
        for (java.util.UUID id : new ArrayList<>(origin.keySet())) {
            Player q = Bukkit.getPlayer(id);
            if (q != null && q.isOnline() && physicallyIn(q.getLocation())) {
                outSince.remove(id);
                continue;
            }
            long since = outSince.computeIfAbsent(id, k -> now);
            if (q == null || !q.isOnline() || now - since > 4000) {
                origin.remove(id);
                outSince.remove(id);
                if (q != null && q.isOnline()) {
                    if (bar != null) q.hideBossBar(bar);
                    plugin.guard().clean(q);        // 被傳出競技場：副本效果一起清掉
                    left.add(q);
                }
            }
        }
        boolean over = origin.isEmpty();
        for (Player q : left) {
            q.sendMessage(Component.text("你已離開副本，不再參與這場攻堅。", NamedTextColor.YELLOW));
            if (over) q.sendMessage(Component.text("隊伍已全數離開，這場攻堅結束，這座小木屋已被消耗。", NamedTextColor.GRAY));
        }
    }

    /** 首領傷害玩家：首領元素與玩家主修元素互剋時 ×1.25（雙向，你打它也 ×1.25）。move＝招式名稱（戰後報告用）。 */
    private void hurt(Player p, double amount, String move) { hurt(p, amount, move, false); }

    @Override
    public void hurt(Player p, double amount, String move, boolean field) {
        PlayerData pd = plugin.data().get(p);
        double mult = pd == null ? 1.0 : Elements.incoming(Elements.ofBoss(bossId), pd.element) * pd.resistMult(Elements.damageType(Elements.ofBoss(bossId)));
        double before = pd == null ? 0 : pd.hp;
        rLastMove.put(p.getUniqueId(), move);
        plugin.stats().damage(p, amount * mult);
        double after = pd == null ? before : pd.hp;
        double lost = after > before ? before : before - after;     // 被打倒（血量重置）時算到歸零為止
        if (lost <= 0) return;
        double[] m = rMove.computeIfAbsent(move, k -> new double[2]);
        m[0] += lost; m[1]++;
        if (field) rField += lost; else rBody += lost;
        rPlayer.computeIfAbsent(p.getUniqueId(), k -> new double[3])[1] += lost;
        rNames.put(p.getUniqueId(), p.getName());
    }

    /** 玩家打中首領（或首領的召喚物）。 */
    void noteHit(Player src, LivingEntity target, double amount, String element) {
        if (target == troll) {
            rPlayer.computeIfAbsent(src.getUniqueId(), k -> new double[3])[0] += amount;
            rNames.put(src.getUniqueId(), src.getName());
        }
        if (kit != null) kit.onPlayerHit(src, target, amount, element);
    }

    /** 戰後報告：發給參加者，並寫進 plugins/MagicSurvival/reports.log。 */
    void report(String outcome) {
        if (reported || rStart == 0) return;
        reported = true;
        long sec = (System.currentTimeMillis() - rStart) / 1000;
        List<String> lines = new ArrayList<>();
        lines.add("──── 戰後報告：" + bossName + "（" + DIFF_NAME[difficulty] + "）" + outcome + "，用時 " + (sec / 60) + " 分 " + (sec % 60) + " 秒 ────");
        lines.add("首領造成的實際扣血：本體招式 " + Math.round(rBody) + "、場地 " + Math.round(rField));
        List<java.util.Map.Entry<String, double[]>> mv = new ArrayList<>(rMove.entrySet());
        mv.sort((x, y) -> Double.compare(y.getValue()[0], x.getValue()[0]));
        int k = 0;
        for (var e : mv) {
            if (++k > 8) break;
            lines.add("  " + k + ". " + e.getKey() + "：" + Math.round(e.getValue()[0]) + "（命中 " + (int) e.getValue()[1] + " 次）");
        }
        if (!rDeathBy.isEmpty()) {
            StringBuilder sb = new StringBuilder("倒下的原因：");
            for (var e : rDeathBy.entrySet()) sb.append(e.getKey()).append(" ×").append(e.getValue()).append("　");
            lines.add(sb.toString().trim());
        }
        for (var e : rPlayer.entrySet()) {
            double[] v = e.getValue();
            lines.add("  " + rNames.getOrDefault(e.getKey(), "?") + "：輸出 " + Math.round(v[0]) + "／承受 " + Math.round(v[1]) + "／倒下 " + (int) v[2] + " 次");
        }
        java.util.Set<java.util.UUID> to = new java.util.HashSet<>(rPlayer.keySet());
        to.addAll(origin.keySet());
        for (java.util.UUID u : to) {
            Player q = Bukkit.getPlayer(u);
            if (q == null || !q.isOnline()) continue;
            for (int i = 0; i < lines.size(); i++) q.sendMessage(Component.text(lines.get(i), i == 0 ? NamedTextColor.GOLD : NamedTextColor.GRAY));
        }
        try {
            java.io.File f = new java.io.File(plugin.getDataFolder(), "reports.log");
            f.getParentFile().mkdirs();
            try (java.io.FileWriter w = new java.io.FileWriter(f, java.nio.charset.StandardCharsets.UTF_8, true)) {
                w.write(java.time.LocalDateTime.now().withNano(0) + "\n");
                for (String l : lines) w.write(l + "\n");
                w.write("\n");
            }
        } catch (Exception ex) {
            plugin.getLogger().warning("寫入戰後報告失敗: " + ex);
        }
    }

    // ───────── BossArena：給專屬招式用的介面 ─────────
    @Override public MagicSurvivalPlugin plugin() { return plugin; }
    @Override public Mob boss() { return troll; }
    @Override public String bossId() { return bossId; }
    @Override public Location center() { return center; }
    @Override public int half() { return half; }
    @Override public int ceil() { return ceilH; }
    @Override public int difficulty() { return difficulty; }
    @Override public Player nearest() { return troll == null ? null : nearestIn(); }
    @Override public double hpFrac() {
        if (troll == null) return 0;
        return troll.getHealth() / troll.getAttribute(Attribute.MAX_HEALTH).getValue();
    }
    @Override public boolean casting() { return casting; }
    @Override public void casting(boolean b) { casting = b; }
    @Override public void place(Location l) {
        if (troll == null) return;
        troll.teleport(l, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
    }
    @Override public void chaseSpeed(double mul) { speedMul = mul; }
    @Override public void hold(boolean b) { kitHold = b; }
    @Override public void chaseTarget(Player p) { forcedTarget = p; }
    @Override public void leash(double r) { leashR = r; }
    @Override public com.magicsurvival.core.boss.Fx fx() { return fx; }
    @Override public double bodyRadius() { return troll == null ? 1 : troll.getWidth() / 2.0; }

    /** 管理用：強制結束這一場，參加者送回原位置。 */
    void abortRun() {
        for (java.util.UUID id : new ArrayList<>(origin.keySet())) {
            Player q = Bukkit.getPlayer(id);
            if (q != null) {
                if (physicallyIn(q.getLocation())) sendBack(q); else { origin.remove(id); plugin.guard().clean(q); }
            }
        }
        origin.clear();
        outSince.clear();
        end(true);
        consumeFort();
    }

    private int dirTick = 0;

    // ---- 卡住保險：首領追人時超過 4 秒幾乎沒移動（卡在水坑、樹根、牆角），就往玩家方向挪開一小段到有空間的地面 ----
    private Location stuckAt;
    private int stuckTicks = 0;

    private boolean roomFor(Location l, int rad) {
        World w = l.getWorld();
        for (int dx = -rad; dx <= rad; dx++) for (int dz = -rad; dz <= rad; dz++) for (int dy = 0; dy <= 2; dy++) {
            Material m = w.getBlockAt(l.getBlockX() + dx, l.getBlockY() + dy, l.getBlockZ() + dz).getType();
            if (m.isSolid() && m != Material.BARRIER) return false;
        }
        return true;
    }

    private void unstick(List<Player> in) {
        if (troll == null || troll.isDead() || casting || hyHold || in.isEmpty() || spec().flier()) { stuckTicks = 0; stuckAt = null; return; }
        Player near = null;
        double nd = 1e9;
        for (Player q : in) { double d = q.getLocation().distanceSquared(troll.getLocation()); if (d < nd) { nd = d; near = q; } }
        Location bl = troll.getLocation();
        double reach = Math.max(10, spec().scale() * 3.0);
        if (near == null || nd < reach * reach) { stuckTicks = 0; stuckAt = bl.clone(); return; }
        if (stuckAt == null || stuckAt.distanceSquared(bl) > 0.6 * 0.6) { stuckAt = bl.clone(); stuckTicks = 0; return; }
        stuckTicks += 4;
        if (stuckTicks < 200) return;       // 10 秒：條件刻意放嚴，只當最後一道保險
        plugin.getLogger().warning("[副本] " + bossId + " 在 (" + bl.getBlockX() + ", " + bl.getBlockY() + ", " + bl.getBlockZ() + ") 卡住超過 10 秒，已挪開；請檢查該處地形。");
        stuckTicks = 0;
        double dx = near.getLocation().getX() - bl.getX(), dz = near.getLocation().getZ() - bl.getZ();
        double len = Math.max(0.01, Math.sqrt(dx * dx + dz * dz));
        int rad = (int) Math.ceil(spec().scale() * 0.9);
        for (double ang : new double[]{0, 0.8, -0.8, 1.6, -1.6}) {
            double ca = Math.cos(ang), sa = Math.sin(ang);
            double ux = (dx * ca - dz * sa) / len, uz = (dx * sa + dz * ca) / len;
            for (double step : new double[]{6, 9}) {
                Location c = new Location(bl.getWorld(), bl.getX() + ux * step, center.getY(), bl.getZ() + uz * step);
                if (Math.abs(c.getX() - center.getX()) > half - rad - 2 || Math.abs(c.getZ() - center.getZ()) > half - rad - 2) continue;
                int gy = (int) center.getY() + 3;
                while (gy > center.getY() - 3 && !bl.getWorld().getBlockAt(c.getBlockX(), gy - 1, c.getBlockZ()).getType().isSolid()) gy--;
                c.setY(gy);
                if (roomFor(c, rad)) { troll.teleport(c); stuckAt = c.clone(); return; }
            }
        }
    }
    private final java.util.Set<java.util.UUID> settled = new java.util.HashSet<>();

    private void sendBack(Player p) {
        Location o = origin.remove(p.getUniqueId());
        Status.clearBossEffects(p);
        p.removePotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS);
        p.setFallDistance(0);
        p.setFireTicks(0);
        resetEnv(p);
        envSet.remove(p.getUniqueId());
        if (bar != null) p.hideBossBar(bar);
        plugin.guard().clean(p);
        if (o != null) p.teleport(o);
        else plugin.city().teleportToCity(p);
    }

    private void consumeFort() {
        if (fortId != null) plugin.fort().consume(fortId);
        fortId = null;
    }

    String start(List<Player> party, String fort, String boss, int diff) {
        difficulty = Math.max(0, Math.min(3, diff));
        bossId = SUPPORTED.contains(boss.toLowerCase()) ? boss.toLowerCase() : "troll";
        bossName = BossRegistry.find(bossId) == null ? "巨魔" : BossRegistry.find(bossId).name();
        half = ArenaBuilder.halfOf(bossId);
        ceilH = ArenaBuilder.heightOf(bossId);
        fortId = fort;
        origin.clear();
        settled.clear();
        center = arenaCenter();
        build(center);
        World w = center.getWorld();
        outSince.clear();
        int n = Math.max(1, party.size()) + testExtraMembers;
        for (Player p : party) {
            plugin.city().cancelCast(p, null);
            origin.put(p.getUniqueId(), p.getLocation().clone());
            plugin.guard().mark(p, "boss");
            p.teleport(center.clone().add(0, 0.2, half - 3).setDirection(new org.bukkit.util.Vector(0, 0, -1)));
            applyEnv(p, bossId);
            p.sendMessage(Component.text(spec().intro(), NamedTextColor.DARK_RED));
            String be = Elements.ofBoss(bossId);
            PlayerData pdd = plugin.data().get(p);
            double inc = pdd == null ? 1.0 : Elements.incoming(be, pdd.element);
            String note = inc > 1.0 ? "　你的主修和它互相克制，你受到的傷害 +25%（你打它也 +25%）" : "";
            p.sendMessage(Component.text("首領元素：" + Elements.name(be) + note, Elements.color(be)));
        }
        final Spec sp = spec();
        final boolean harpy = sp.flier();
        double hp = sp.hp() * (1 + 0.5 * (n - 1)) * DIFF_HP[difficulty];
        final double cap = Math.min(hp, 1000.0), hpScale = hp / cap;       // 原版生命值上限 1024：超過的用傷害縮放補足
        final int sOff = switch (bossId) {     // 出生點在北牆邊會壓到地形的首領：往場內移
            case "skadi" -> 20; case "siren" -> 22; case "typhon" -> 26;
            default -> Math.max(6, (int) Math.round(sp.scale() * 3));       // 大型首領離牆遠一點出生
        };
        Location spawnAt = center.clone().add(0, harpy ? 3.2 : 0.2, -half + sOff);
        {   // 出生點周圍清空：避免首領生在柱子、樹或石頭裡被卡住
            int rr = (int) Math.ceil(sp.scale() * 1.3) + 1, hh = (int) Math.ceil(sp.scale() * 3.2) + 2;
            for (int dx = -rr; dx <= rr; dx++) for (int dz = -rr; dz <= rr; dz++) for (int dy = 0; dy <= hh; dy++) {
                var b = w.getBlockAt(spawnAt.getBlockX() + dx, spawnAt.getBlockY() + dy, spawnAt.getBlockZ() + dz);
                if (b.getType() != Material.AIR && b.getType() != Material.BARRIER) b.setType(Material.AIR, false);
            }
        }
        Mob g = (Mob) w.spawnEntity(spawnAt, sp.body());
        if (g instanceof org.bukkit.entity.Zombie zb) { zb.setBaby(false); zb.setShouldBurnInDay(false); }
        if (g instanceof IronGolem ig) ig.setPlayerCreated(false);
        if (g instanceof org.bukkit.entity.Phantom ph) ph.setShouldBurnInDay(false);
        g.getAttribute(Attribute.SCALE).setBaseValue(sp.scale());
        g.getAttribute(Attribute.MAX_HEALTH).setBaseValue(cap);
        g.setHealth(cap);
        if (hpScale > 1.0) plugin.damage().setHpScale(g, hpScale);
        var msAttr = g.getAttribute(Attribute.MOVEMENT_SPEED);
        if (msAttr != null) msAttr.setBaseValue(sp.chase() * 1.12);
        if (harpy) { g.setGravity(false); g.setAI(false); }
        NamedTextColor nc = sp.col();
        final String bossEl = Elements.ofBoss(bossId);
        final String shownName = bossName + "【" + Elements.name(bossEl) + "】";
        g.customName(Component.text(shownName, nc));
        g.setCustomNameVisible(true);
        g.setRemoveWhenFarAway(false);
        g.setPersistent(false);
        plugin.damage().markTarget(g);
        plugin.damage().setElement(g, bossEl);
        troll = g;
        if (hasRig(bossId.replace("_", ""))) BossVisual.attach(plugin, g, bossId.replace("_", ""), sp.vis(), sp.drop());
        else { if (g instanceof org.bukkit.entity.AbstractSkeleton sk) sk.setShouldBurnInDay(false); if (g.getEquipment() != null) g.getEquipment().clear(); }
        if (harpy) startFlight(); else { troll.setAI(false); startChase(); }
        bar = BossBar.bossBar(Component.text(shownName, nc), 1f, sp.bar(), BossBar.Overlay.PROGRESS);
        for (Player pp : party) pp.showBossBar(bar);        // 一進場就看得到血條，不用等第一次檢查
        maxChances = START_CHANCES - difficulty;
        chancesOf.clear();
        eliminated.clear();
        for (Player pp : party) chancesOf.put(pp.getUniqueId(), maxChances);
        nextMelee = nextSlam = nextRock = System.currentTimeMillis() + 3000;
        casting = false;
        kitHold = false;
        speedMul = 1.0;
        forcedTarget = null;
        leashR = 0;
        fx = new com.magicsurvival.core.boss.Fx(plugin);
        rMove.clear(); rPlayer.clear(); rLastMove.clear(); rNames.clear(); rDeathBy.clear();
        rField = rBody = 0; rStart = System.currentTimeMillis(); reported = false;
        for (Player pp : party) { rPlayer.put(pp.getUniqueId(), new double[3]); rNames.put(pp.getUniqueId(), pp.getName()); }
        kit = com.magicsurvival.core.boss.Kits.create(bossId, this);
        if (kit != null) {
            try { kit.start(); } catch (Throwable ex) { plugin.getLogger().warning("[首領] " + bossId + " 開場例外: " + ex); }
        }
        ai = new BukkitRunnable() {
            @Override
            public void run() {
                tick();
            }
        };
        ai.runTaskTimer(plugin, 10L, 4L);
        if (bossId.equals("hydra")) hydraStart();
        return null;
    }

    @Override
    public List<Player> inside() {
        List<Player> out = new ArrayList<>();
        if (center == null) return out;
        for (Player p : center.getWorld().getPlayers()) {
            if (p.isDead() || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue;
            double dx = Math.abs(p.getLocation().getX() - center.getX());
            double dz = Math.abs(p.getLocation().getZ() - center.getZ());
            if (dx <= half && dz <= half && Math.abs(p.getLocation().getY() - center.getY()) < ceilH + 4) out.add(p);
        }
        return out;
    }

    private void tick() {
        if (troll == null || troll.isDead()) {
            end(false);
            return;
        }
        pruneMembers();
        List<Player> in = inside();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (in.contains(p)) p.showBossBar(bar);
            else p.hideBossBar(bar);
        }
        boolean anyMember = false;   // 在復活室等待中的人也算還在副本內
        for (Player q : Bukkit.getOnlinePlayers()) {
            if (origin.containsKey(q.getUniqueId())) { anyMember = true; break; }
        }
        if (in.isEmpty() && !anyMember) {
            end(true);
            consumeFort();
            return;
        }
        unstick(in);
        if (bossId.equals("fenrir")) {     // 芬布爾之冬：輕雪（粒子，只有自己看得到，不受生態域影響）
            for (Player pp : in) {
                pp.spawnParticle(org.bukkit.Particle.SNOWFLAKE, pp.getLocation().add(0, 6, 0), 90, 12, 5, 12, 0.03);
                pp.spawnParticle(org.bukkit.Particle.WHITE_ASH, pp.getLocation().add(0, 5, 0), 60, 12, 5, 12, 0.0);
            }
        }
        if (bossId.equals("harpy")) {     // 雨（九頭蛇改用沼澤生態域的真實降雨，不再手動補粒子與雨聲）（粒子；虛空世界的生態域下雨天氣可能看不到）
            for (Player pp : in) {
                if (dirTick % 12 == 0) pp.playSound(pp.getLocation(), org.bukkit.Sound.WEATHER_RAIN, 0.7f, 1.0f);
                pp.spawnParticle(org.bukkit.Particle.FALLING_WATER, pp.getLocation().add(0, 9, 0), 140, 13, 4, 13, 0.0);
                pp.spawnParticle(org.bukkit.Particle.RAIN, pp.getLocation().add(0, 0.2, 0), 25, 9, 0.1, 9, 0.0);
            }
        }
        if (++dirTick % 3 == 0) {      // 約每 0.6 秒更新一次「首領方向」提示（場地大、天色暗時用來找人）
            for (Player pp : in) {
                double dx = troll.getLocation().getX() - pp.getLocation().getX(), dz = troll.getLocation().getZ() - pp.getLocation().getZ();
                double dist = Math.sqrt(dx * dx + dz * dz);
                double ang = Math.toDegrees(Math.atan2(-dx, dz)) - pp.getLocation().getYaw();
                int k = (int) Math.round((((ang % 360) + 360) % 360) / 45.0) % 8;
                String arrow = new String[]{"⬆", "⬉", "⬅", "⬋", "⬇", "⬊", "➡", "⬈"}[k];
                pp.sendActionBar(Component.text("首領 " + arrow + " " + (int) dist + " 格", NamedTextColor.RED));
            }
        }
        double max = troll.getAttribute(Attribute.MAX_HEALTH).getValue();
        bar.progress((float) Math.max(0, Math.min(1, troll.getHealth() / max)));
        Player near = null;
        double best = 1e9;
        for (Player p : in) {
            double d = p.getLocation().distanceSquared(troll.getLocation());
            if (d < best) {
                best = d;
                near = p;
            }
        }
        if (near == null) return;
        long now = System.currentTimeMillis();
        double dist = Math.sqrt(best);
        if (kit != null) {
            try { kit.field(in, now); } catch (Throwable ex) { plugin.getLogger().warning("[首領] " + bossId + " 場地例外: " + ex); }
            if (troll == null || troll.isDead()) return;
        }
        if (spec().flier()) {
            if (kit != null) { if (!casting && hMode.equals("hover")) safeDecide(in, near, dist, now); }
            else harpyDecide(in);
            return;
        }
        troll.setTarget(near);
        if (casting) return;
        if (bossId.equals("hydra")) { hydraSkills(in, near, dist, now); return; }
        if (kit != null) { safeDecide(in, near, dist, now); return; }
        if (now >= nextSlam && dist < 6) {
            slam();
        } else if (now >= nextRock && dist > 5) {
            if (spec().charge()) charge(near);
            else rock(near);
        } else if (now >= nextMelee && dist < 3.6) {
            nextMelee = now + MELEE_CD;
            troll.swingMainHand();
            BossVisual.act(troll, "melee");
            Player tgt = null;                                   // 重敲：單體
            double bestD = 3.6;
            for (Player p : in) {
                double dd = p.getLocation().distance(troll.getLocation());
                if (dd < bestD) { bestD = dd; tgt = p; }
            }
            if (tgt != null) {
                hurt(tgt, 2.5, "重敲");
                knock(tgt, troll.getLocation(), 0.8);
            }
        }
    }

    private void safeDecide(List<Player> in, Player near, double dist, long now) {
        try { kit.decide(in, near, dist, now); }
        catch (Throwable ex) { casting = false; plugin.getLogger().warning("[首領] " + bossId + " 招式例外: " + ex); ex.printStackTrace(); }
    }

    // ───────────── 地面首領的追擊：自己走位並繞開障礙（原生尋路會在石柱間原地打轉） ─────────────
    private int chaseOff = 0;
    private int chaseT = 0;
    private int stuckT = 0;
    private int stuckSide = 1;
    private Location stuckRef;

    private void startChase() {
        if (flight != null) flight.cancel();
        chaseOff = 0;
        chaseT = 0;
        final double speed0 = spec().chase();
        flight = new BukkitRunnable() {
            @Override
            public void run() {
                if (troll == null || troll.isDead()) {
                    cancel();
                    return;
                }
                if (casting || hyHold || kitHold || (kit != null && !kit.chases())) { stuckT = 0; stuckRef = null; return; }
                final double speed = speed0 * speedMul;
                Player near = forcedTarget != null && forcedTarget.isOnline() && !forcedTarget.isDead() && isInside(forcedTarget) ? forcedTarget : nearestIn();
                if (near == null) return;
                Location l = troll.getLocation();
                // 卡住偵測：1 秒內幾乎沒移動就強制往側面繞一段（左右輪流）
                if (stuckRef == null) { stuckRef = l.clone(); stuckT = 0; }
                else if (++stuckT >= 20) {
                    double mv = Math.hypot(l.getX() - stuckRef.getX(), l.getZ() - stuckRef.getZ());
                    double dd = Math.hypot(near.getLocation().getX() - l.getX(), near.getLocation().getZ() - l.getZ());
                    if (mv < 0.8 && dd > 3.2) {
                        stuckSide = -stuckSide;
                        chaseOff = 100 * stuckSide;
                        chaseT = 40;
                    }
                    stuckRef = l.clone();
                    stuckT = 0;
                }
                double dx = near.getLocation().getX() - l.getX(), dz = near.getLocation().getZ() - l.getZ();
                double dist = Math.sqrt(dx * dx + dz * dz);
                troll.setRotation((float) Math.toDegrees(Math.atan2(-dx, dz)), 0f);
                if (dist < 2.6) return;
                double base = Math.atan2(dz, dx);
                double chosen = Double.NaN;
                if (chaseT > 0) {
                    chaseT--;
                    if (!blockedAt(l, base + Math.toRadians(chaseOff))) chosen = base + Math.toRadians(chaseOff);
                }
                if (Double.isNaN(chosen)) {
                    for (int off : new int[]{0, 35, -35, 70, -70, 105, -105, 140, -140}) {
                        if (!blockedAt(l, base + Math.toRadians(off))) {
                            chosen = base + Math.toRadians(off);
                            if (off != 0) { chaseOff = off; chaseT = 24; }
                            break;
                        }
                    }
                }
                if (Double.isNaN(chosen)) chosen = base;
                groundStep(new org.bukkit.util.Vector(Math.cos(chosen) * speed, 0, Math.sin(chosen) * speed));
            }
        };
        flight.runTaskTimer(plugin, 5L, 1L);
    }

    /** 地面首領用傳送移動（AI 關閉的生物吃不到速度）：水平走一步，高度貼著地面，一格高的台階直接踩上去。 */
    @Override
    public void groundStep(org.bukkit.util.Vector v) {
        Location l = troll.getLocation();
        double nx = l.getX() + v.getX(), nz = l.getZ() + v.getZ();
        double lim = half - 2 - (bossId.equals("fenrir") ? 14 : 0);      // 芬里爾身長 36 格：身體中心離牆遠一點，頭才不會插進牆裡
        nx = Math.max(center.getX() - lim, Math.min(center.getX() + lim, nx));
        nz = Math.max(center.getZ() - lim, Math.min(center.getZ() + lim, nz));
        if (leashR > 0) {         // 拴住（芬里爾）：離中心太遠就拉回圓周上
            double ox = nx - center.getX(), oz = nz - center.getZ(), od = Math.hypot(ox, oz);
            if (od > leashR) { nx = center.getX() + ox / od * leashR; nz = center.getZ() + oz / od * leashR; }
        }
        int by = (int) Math.floor(l.getY()) + 2;
        double floor = l.getY() - 4;
        for (int y = by; y >= by - 7; y--) {
            if (l.getWorld().getBlockAt((int) Math.floor(nx), y, (int) Math.floor(nz)).getType().isSolid()) { floor = y + 1; break; }
        }
        double ny = l.getY() + Math.max(-0.6, Math.min(0.6, floor - l.getY()));
        // 目標位置的身體高度（1.2、2.2）若被擋住就不走（避免穿牆、穿柱）
        Location to = new Location(l.getWorld(), nx, ny, nz, l.getYaw(), l.getPitch());
        if (solidAt(to, 0, 1.2, 0) || solidAt(to, 0, 2.2, 0)) return;
        troll.teleport(to, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
    }

    private boolean solidAt(Location l, double x, double y, double z) {
        return l.getWorld().getBlockAt((int) Math.floor(l.getX() + x), (int) Math.floor(l.getY() + y), (int) Math.floor(l.getZ() + z)).getType().isSolid();
    }

    /** 這個方向走 1.6～3.2 格內會不會撞到實心方塊（身體寬，左右各再探一點）。 */
    private boolean blockedAt(Location l, double ang) {
        double cx = Math.cos(ang), cz = Math.sin(ang);
        double px = -cz, pz = cx;
        double ps = Math.max(1.0, spec().scale() / 4.0);      // 體型特別大（芬里爾）的探得更遠更寬，才不會一頭撞進冰刺
        for (double d : new double[]{1.6 * ps, 3.2 * ps}) {
            for (double side : new double[]{0, 2.2 * ps, -2.2 * ps}) {
                double x = cx * d + px * side, z = cz * d + pz * side;
                if (solidAt(l, x, 1.2, z) || solidAt(l, x, 2.2, z)) return true;
            }
        }
        return false;
    }

    private boolean stepBlocked(Location l, double ang) {
        double x = Math.cos(ang) * 1.6, z = Math.sin(ang) * 1.6;
        return solidAt(l, x, 0.3, z) && !solidAt(l, x, 1.3, z) && !solidAt(l, x, 2.3, z);
    }

    // ───────────── 哈耳庇厄（風暴）：空中盤旋；羽刃連射、俯衝、陣風 ─────────────
    private BukkitRunnable flight;
    private String hMode = "hover";           // hover 盤旋、windup 俯衝前蓄力、strike 衝下、landed 落地喘息
    private int hT = 0;
    private double hAngle = 0;
    private int hStrafe = 1;
    private long hNextVolley, hNextDive, hNextGust;
    private org.bukkit.util.Vector hDir = new org.bukkit.util.Vector(0, 0, 1);
    private Location hSpot;
    private final java.util.Set<java.util.UUID> hHit = new java.util.HashSet<>();

    private double groundY() {
        return center.getY();
    }

    private void startFlight() {
        long now = System.currentTimeMillis();
        hMode = "hover";
        hT = 0;
        hNextVolley = now + 4000;
        hNextDive = now + 9000;
        hNextGust = now + 8000;
        if (flight != null) flight.cancel();
        flight = new BukkitRunnable() {
            @Override
            public void run() {
                if (troll == null || troll.isDead()) {
                    cancel();
                    return;
                }
                flightTick();
            }
        };
        flight.runTaskTimer(plugin, 5L, 1L);
    }

    private Player nearestIn() {
        Player near = null;
        double best = 1e9;
        for (Player p : inside()) {
            double d = p.getLocation().distanceSquared(troll.getLocation());
            if (d < best) { best = d; near = p; }
        }
        return near;
    }

    @Override
    public void face(Location toward) {
        Location l = troll.getLocation();
        double dx = toward.getX() - l.getX(), dz = toward.getZ() - l.getZ();
        if (dx * dx + dz * dz < 1e-4) return;
        troll.setRotation((float) Math.toDegrees(Math.atan2(-dx, dz)), 0f);
    }

    private void steer(double x, double y, double z, double maxSpeed, double gain) {
        Location l = troll.getLocation();
        org.bukkit.util.Vector v = new org.bukkit.util.Vector(x - l.getX(), y - l.getY(), z - l.getZ()).multiply(gain);
        if (v.length() > maxSpeed) v.normalize().multiply(maxSpeed);
        moveBy(v);
    }

    /** 飛行首領用傳送移動（AI 關閉的生物吃不到速度；保留乘客，模型才會跟著走）。 */
    private void moveBy(org.bukkit.util.Vector v) {
        Location l = troll.getLocation().add(v);
        double lim = half - 1.5;
        l.setX(Math.max(center.getX() - lim, Math.min(center.getX() + lim, l.getX())));
        l.setZ(Math.max(center.getZ() - lim, Math.min(center.getZ() + lim, l.getZ())));
        l.setY(Math.max(groundY() + 0.2, Math.min(groundY() + 6.6, l.getY())));
        troll.teleport(l, io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_PASSENGERS);
    }

    private void flightTick() {
        hT++;
        Location c = center;
        Player near = nearestIn();
        switch (hMode) {
            case "hover" -> {
                double hy = groundY() + 3.0 + Math.sin(hT * 0.1) * 0.35;
                Location l = troll.getLocation();
                if (casting) {
                    steer(l.getX(), hy, l.getZ(), 0.3, 0.3);       // 施法時停住，這是玩家的輸出窗口
                    if (near != null) face(near.getLocation());
                } else if (near == null) {
                    hAngle += 0.028;
                    steer(c.getX() + Math.cos(hAngle) * 8.5, hy, c.getZ() + Math.sin(hAngle) * 8.5, 0.4, 0.2);
                } else {
                    // 遠程拉扯：和最近的玩家保持約 11 格，橫向繞圈走位；被逼近就加速拉開，被逼到牆角就從頭頂飛越到另一側
                    face(near.getLocation());
                    double dx = l.getX() - near.getLocation().getX(), dz = l.getZ() - near.getLocation().getZ();
                    double dist = Math.sqrt(dx * dx + dz * dz);
                    if (dist < 0.1) { dx = 1; dz = 0; dist = 1; }
                    double ux = dx / dist, uz = dz / dist;
                    if (hT % 90 == 0) hStrafe = -hStrafe;
                    double want = 11;
                    double px = near.getLocation().getX() + ux * want + (-uz * hStrafe) * 3.5;
                    double pz = near.getLocation().getZ() + uz * want + (ux * hStrafe) * 3.5;
                    double lim = half - 3;
                    double cx = Math.max(c.getX() - lim, Math.min(c.getX() + lim, px));
                    double cz = Math.max(c.getZ() - lim, Math.min(c.getZ() + lim, pz));
                    boolean cornered = Math.hypot(cx - near.getLocation().getX(), cz - near.getLocation().getZ()) < 7.5;
                    double speed = dist < 7 ? 0.62 : 0.34;
                    if (cornered) {
                        // 飛越到玩家另一側
                        double ox = c.getX() - near.getLocation().getX(), oz = c.getZ() - near.getLocation().getZ();
                        double ol = Math.max(0.1, Math.hypot(ox, oz));
                        cx = Math.max(c.getX() - lim, Math.min(c.getX() + lim, c.getX() + ox / ol * 10));
                        cz = Math.max(c.getZ() - lim, Math.min(c.getZ() + lim, c.getZ() + oz / ol * 10));
                        speed = 0.7;
                        hy = groundY() + 4.6;
                    }
                    steer(cx, hy, cz, speed, 0.25);
                }
            }
            case "windup" -> {
                // 升到高處，預警線期間鎖定方向（前 12 tick 還會追蹤目標）
                if (hT < 12 && near != null) hSpot = near.getLocation().clone();
                Location l = troll.getLocation();
                steer(l.getX(), groundY() + 5.6, l.getZ(), 0.4, 0.25);
                if (hSpot != null) face(hSpot);
                if (hT >= 22) {
                    Location l2 = troll.getLocation();
                    org.bukkit.util.Vector d = new org.bukkit.util.Vector(hSpot.getX() - l2.getX(), (groundY() + 0.6) - l2.getY(), hSpot.getZ() - l2.getZ());
                    hDir = d.lengthSquared() < 1e-4 ? new org.bukkit.util.Vector(0, -1, 0) : d.normalize();
                    hHit.clear();
                    hMode = "strike";
                    hT = 0;
                    troll.getWorld().playSound(l2, Sound.ENTITY_PHANTOM_SWOOP, 1.4f, 0.8f);
                }
            }
            case "strike" -> {
                Location l = troll.getLocation();
                org.bukkit.util.Vector v = hDir.clone().multiply(1.5);
                boolean grounded = l.getY() <= groundY() + 0.9;
                if (grounded) v.setY(0);
                moveBy(v);
                troll.getWorld().spawnParticle(Particle.CLOUD, l, 4, 0.5, 0.3, 0.5, 0.02);
                troll.getWorld().spawnParticle(Particle.ELECTRIC_SPARK, l, 6, 0.6, 0.4, 0.6, 0.1);
                for (Player p : inside()) {
                    if (p.getLocation().distance(l.clone().add(0, 0.8, 0)) < 2.8 && hHit.add(p.getUniqueId())) {
                        hurt(p, 5, "俯衝");
                        knock(p, l, 1.2);
                        Status.stun(plugin, p, 20 + 4 * difficulty, "被俯衝撞暈");   // 暫定
                    }
                }
                double dxs = l.getX() - center.getX(), dzs = l.getZ() - center.getZ();
                boolean wall = Math.abs(dxs) > half - 3 || Math.abs(dzs) > half - 3;
                if ((grounded && hT > 6) || hT > 26 || wall) {
                    BossVisual.act(troll, "land");
                    troll.getWorld().playSound(l, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.3f);
                    if (difficulty >= 2 && bossId.equals("harpy")) {   // 困難：落地掀起一圈羽毛，半徑 3 小擊退
                        Location g = l.clone(); g.setY(center.getY() + 0.3);
                        for (int i = 0; i < 32; i++) {
                            double ang = Math.PI * 2 * i / 32;
                            g.getWorld().spawnParticle(Particle.CLOUD, g.getX() + Math.cos(ang) * 3, g.getY(), g.getZ() + Math.sin(ang) * 3, 2, 0.1, 0.1, 0.1, 0.02);
                        }
                        troll.getWorld().playSound(l, Sound.ENTITY_PHANTOM_FLAP, 1.5f, 0.8f);
                        for (Player p : inside()) if (p.getLocation().distance(g) <= 3.0) knock(p, g, 0.7);
                    }
                    hMode = "landed";
                    hT = 0;
                }
            }
            case "landed" -> {
                if (hT >= 44) {
                    hMode = "hover";
                    hT = 0;
                    casting = false;
                    hNextDive = System.currentTimeMillis() + 11000;
                }
            }
            default -> { }
        }
    }

    /** 每 4 tick 由主 AI 呼叫：決定下一招。 */
    private void harpyDecide(List<Player> in) {
        if (casting || !hMode.equals("hover")) return;
        long now = System.currentTimeMillis();
        double hpFrac = troll.getHealth() / troll.getAttribute(Attribute.MAX_HEALTH).getValue();
        Location l = troll.getLocation();
        double nearest = 1e9;
        for (Player p : in) {
            double dx = p.getLocation().getX() - l.getX(), dz = p.getLocation().getZ() - l.getZ();
            nearest = Math.min(nearest, Math.sqrt(dx * dx + dz * dz));
        }
        if (nearest > 1e8) return;
        // 近身就用陣風震開（反近戰）；拉得遠就俯衝逼近；中距離射羽刃
        if (nearest < 6.5 && now >= hNextGust) gust();
        else if (nearest > 9 && now >= hNextDive) dive();
        else if (nearest >= 5 && now >= hNextVolley) volley(hpFrac < 0.5 || difficulty >= 3 ? 5 : 3);
    }

    private void dive() {
        casting = true;
        hNextDive = System.currentTimeMillis() + 13000;
        hMode = "windup";
        hT = 0;
        Player t = nearestIn();
        hSpot = t == null ? center.clone() : t.getLocation().clone();
        BossVisual.act(troll, "dive");
        troll.getWorld().playSound(troll.getLocation(), Sound.ENTITY_PHANTOM_AMBIENT, 1.6f, 0.6f);
        Warn.say(plugin, inside(), Warn.Kind.BOSS_CC, "俯衝", 22, t);
        // 預警線：從哈耳庇厄正下方到目標點再延伸一小段
        new BukkitRunnable() {
            int k = 0;
            org.bukkit.entity.ItemDisplay mark;

            @Override
            public void run() {
                if (troll == null || troll.isDead() || !hMode.equals("windup")) {
                    if (mark != null) mark.remove();
                    cancel();
                    return;
                }
                Location a = troll.getLocation();
                double dx = hSpot.getX() - a.getX(), dz = hSpot.getZ() - a.getZ();
                double len = Math.sqrt(dx * dx + dz * dz) + 5;
                Location mid = a.clone().add(dx / 2, 0, dz / 2);
                mid.setY(center.getY());
                float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
                if (mark != null) mark.remove();
                mark = Warn.box(plugin, Warn.Kind.BOSS_CC, mid, 5.6, Math.max(4, len), yaw, 0).edge;   // 寬 5.6＝俯衝實際命中半徑 2.8 的兩倍（原本 3 格太窄）
                if (++k > 22) { if (mark != null) mark.remove(); cancel(); }
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    private void volley(int lanes) {
        casting = true;
        hNextVolley = System.currentTimeMillis() + 7000;
        BossVisual.act(troll, "volley");
        troll.getWorld().playSound(troll.getLocation(), Sound.ENTITY_PHANTOM_BITE, 1.4f, 1.4f);
        Player t = nearestIn();
        if (t == null) { casting = false; return; }
        Location from = troll.getLocation().clone();
        double base = Math.atan2(t.getLocation().getZ() - from.getZ(), t.getLocation().getX() - from.getX());
        final double spread = Math.toRadians(lanes == 5 ? 16 : 24);
        final double[] ang = new double[lanes];
        final org.bukkit.entity.ItemDisplay[] marks = new org.bukkit.entity.ItemDisplay[lanes];
        for (int i = 0; i < lanes; i++) {
            ang[i] = base + (i - (lanes - 1) / 2.0) * spread;
            Location mid = from.clone().add(Math.cos(ang[i]) * 9, 0, Math.sin(ang[i]) * 9);
            mid.setY(center.getY());
            float yaw = (float) Math.toDegrees(Math.atan2(-Math.cos(ang[i]), Math.sin(ang[i])));
            marks[i] = Warn.box(plugin, Warn.Kind.BOSS_DMG, mid, 1.9, 18.0, yaw, 24).edge;   // 寬 1.9＝實際命中寬度（原本 1.6）
        }
        Warn.say(plugin, inside(), Warn.Kind.BOSS_DMG, "羽刃連射", 24, (Player) null);
        new BukkitRunnable() {
            int k = 0;

            @Override
            public void run() {
                if (troll == null || troll.isDead()) {
                    for (var m : marks) if (m != null) m.remove();
                    cancel();
                    return;
                }
                k++;
                if (k < 24) return;
                for (var m : marks) if (m != null) m.remove();
                World w = from.getWorld();
                for (int i = 0; i < lanes; i++) {
                    double cx = Math.cos(ang[i]), cz = Math.sin(ang[i]);
                    for (double d = 1.5; d <= 18; d += 0.9) {
                        w.spawnParticle(Particle.CLOUD, from.getX() + cx * d, center.getY() + 1.0, from.getZ() + cz * d, 1, 0.05, 0.3, 0.05, 0.01);
                        w.spawnParticle(Particle.ELECTRIC_SPARK, from.getX() + cx * d, center.getY() + 1.0, from.getZ() + cz * d, 1, 0.1, 0.3, 0.1, 0.05);
                    }
                    for (Player p : inside()) {
                        double rx = p.getLocation().getX() - from.getX(), rz = p.getLocation().getZ() - from.getZ();
                        double along = rx * cx + rz * cz, perp = Math.abs(rx * cz - rz * cx);
                        if (along > 0 && along < 18 && perp < 0.95) {
                            hurt(p, 3.5, "羽刃連射");
                        }
                    }
                }
                w.playSound(from, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.6f, 1.8f);
                casting = false;
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void gust() {
        casting = true;
        hNextGust = System.currentTimeMillis() + 11000;
        BossVisual.act(troll, "gust");
        troll.getWorld().playSound(troll.getLocation(), Sound.ENTITY_PHANTOM_FLAP, 2f, 0.5f);
        Location c0 = troll.getLocation().clone();
        c0.setY(center.getY());
        org.bukkit.entity.ItemDisplay mark = Warn.disc(plugin, Warn.Kind.BOSS_CC, c0, 8.0, 26).edge;
        Warn.say(plugin, inside(), Warn.Kind.BOSS_CC, "陣風", 26, (Player) null);
        new BukkitRunnable() {
            int k = 0;

            @Override
            public void run() {
                if (troll == null || troll.isDead()) {
                    if (mark != null) mark.remove();
                    cancel();
                    return;
                }
                k++;
                if (k < 26) return;
                if (mark != null) mark.remove();
                World w = c0.getWorld();
                for (int i = 0; i < 48; i++) {
                    double a = 2 * Math.PI * i / 48;
                    for (double r = 2; r <= 8; r += 2) {
                        w.spawnParticle(Particle.CLOUD, c0.getX() + Math.cos(a) * r, c0.getY() + 0.5, c0.getZ() + Math.sin(a) * r, 1, 0.1, 0.1, 0.1, 0.05);
                    }
                }
                w.playSound(c0, Sound.ENTITY_PHANTOM_SWOOP, 2f, 0.6f);
                for (Player p : inside()) {
                    double dx = p.getLocation().getX() - c0.getX(), dz = p.getLocation().getZ() - c0.getZ();
                    if (dx * dx + dz * dz <= 8 * 8) {
                        hurt(p, 2, "陣風");
                        knock(p, c0, 1.6);
                        Status.stun(plugin, p, 12 + 3 * difficulty, "被強風吹暈");   // 暫定
                    }
                }
                casting = false;
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 擊退：從 from 往外推，並稍微挑起。 */
    @Override
    public void knock(Player p, Location from, double strength) {
        org.bukkit.util.Vector v = p.getLocation().toVector().subtract(from.toVector()).setY(0);
        if (v.lengthSquared() < 1e-4) v = new org.bukkit.util.Vector(0, 0, 1);
        p.setVelocity(v.normalize().multiply(strength).setY(0.35));
    }

    private void ring(Location c, double r) {
        int n = (int) (r * 10);
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            c.getWorld().spawnParticle(Particle.DUST, c.clone().add(Math.cos(a) * r, 0.15, Math.sin(a) * r), 1, 0, 0, 0, 0,
                    new Particle.DustOptions(org.bukkit.Color.RED, 1.4f));
        }
    }

    private void slam() {
        casting = true;
        BossVisual.act(troll, "slam");
        nextSlam = System.currentTimeMillis() + SLAM_CD;
        Location c = troll.getLocation().clone();
        troll.setAI(false);
        troll.getWorld().playSound(c, Sound.ENTITY_RAVAGER_ROAR, 1f, 0.7f);
        Markers.removeLater(plugin, Warn.disc(plugin, Warn.Kind.BOSS_CC, c, 3.5, 20).edge, 22);
        Warn.say(plugin, inside(), Warn.Kind.BOSS_CC, "震地", 20, (Player) null);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (troll == null || troll.isDead()) {
                    cancel();
                    return;
                }
                if (t < 20) {
                    t++;
                    return;
                }
                c.getWorld().spawnParticle(Particle.EXPLOSION, c, 3, 1.5, 0.2, 1.5, 0);
                c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.6f);
                for (Player p : inside()) {
                    if (p.getLocation().distance(c) <= 3.5) {
                        hurt(p, 4, "震地");
                        knock(p, c, 1.1);
                        Status.stun(plugin, p, 24 + 6 * difficulty, "被重擊震暈");
                    }
                }
                if (difficulty >= 3 && bossId.equals("troll")) {        // 夢魘：連敲兩下，第二下範圍大一圈
                    BossVisual.act(troll, "slam");
                    Markers.removeLater(plugin, Warn.disc(plugin, Warn.Kind.BOSS_CC, c, 5.0, 20).edge, 20);
                    Warn.say(plugin, inside(), Warn.Kind.BOSS_CC, "震地（第二下）", 20, (Player) null);
                    plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                        if (troll == null || troll.isDead()) { casting = false; return; }
                        c.getWorld().spawnParticle(Particle.EXPLOSION, c, 5, 2.5, 0.2, 2.5, 0);
                        c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.5f);
                        for (Player p : inside()) {
                            if (p.getLocation().distance(c) <= 5.0) {
                                hurt(p, 4, "震地（第二下）");
                                knock(p, c, 1.1);
                                Status.stun(plugin, p, 24 + 6 * difficulty, "被重擊震暈");
                            }
                        }
                        casting = false;
                    }, 20L);
                } else casting = false;
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 彌諾陶洛斯衝撞：1 秒預警（地面長條）後直線衝出，路徑上的玩家吃 5 點。 */
    private void charge(Player target) {
        casting = true;
        BossVisual.act(troll, "charge");
        nextRock = System.currentTimeMillis() + 12000;
        Location from = troll.getLocation().clone();
        org.bukkit.util.Vector dir = target.getLocation().toVector().subtract(from.toVector()).setY(0);
        if (dir.lengthSquared() < 1e-4) dir = new org.bukkit.util.Vector(0, 0, 1);
        dir.normalize();
        final org.bukkit.util.Vector d = dir;
        float yaw = (float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ()));
        // 預警對齊實際命中：衝 12 步×1.1 格＝13.2 格，路上離首領 2.6 格內都會被撞（原本畫成寬 3、長 14，比實際窄）
        Location mid = from.clone().add(d.clone().multiply(13.2 / 2));
        mid.setY(center.getY());
        Markers.removeLater(plugin, Warn.box(plugin, Warn.Kind.BOSS_DMG, mid, 5.2, 13.2 + 5.2, yaw, 20).edge, 22);
        Warn.say(plugin, inside(), Warn.Kind.BOSS_DMG, "衝撞", 20, target);
        troll.setAI(false);
        troll.getWorld().playSound(from, Sound.ENTITY_RAVAGER_ROAR, 1f, 1.0f);
        java.util.Set<java.util.UUID> hit = new java.util.HashSet<>();
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (troll == null || troll.isDead()) {
                    cancel();
                    return;
                }
                t++;
                if (t < 20) return;
                if (t < 20 + 12) {
                    groundStep(d.clone().multiply(1.1));
                    troll.getWorld().spawnParticle(Particle.CLOUD, troll.getLocation(), 6, 0.6, 0.1, 0.6, 0.02);
                    for (Player p : inside()) {
                        if (p.getLocation().distance(troll.getLocation()) < 2.6 && hit.add(p.getUniqueId())) {
                            hurt(p, 5, "衝撞");
                            p.setVelocity(d.clone().multiply(1.9).setY(0.35));          // 被撞飛
                            Status.watchWall(plugin, p, d, 14, () -> {                  // 撞上牆或柱子：額外傷害＋暈眩
                                hurt(p, 3, "衝撞（撞牆）");
                                p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PLAYER_ATTACK_CRIT, 1f, 0.6f);
                                p.getWorld().spawnParticle(Particle.EXPLOSION, p.getLocation().add(0, 1, 0), 1);
                                Status.stun(plugin, p, 36 + 10 * difficulty, "被撞上牆壁");
                            });
                        }
                    }
                    return;
                }
                casting = false;
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 擲石：落點先追著目標約 0.6 秒，之後鎖定；地面圓盤預警 1 秒，半徑 2.2。 */
    private void rock(Player target) {
        casting = true;
        BossVisual.act(troll, "rock");
        nextRock = System.currentTimeMillis() + ROCK_CD;
        Location spot = target.getLocation().clone();
        troll.getWorld().playSound(troll.getLocation(), Sound.ENTITY_IRON_GOLEM_ATTACK, 1f, 0.6f);
        org.bukkit.entity.ItemDisplay mark = Warn.disc(plugin, Warn.Kind.BOSS_DMG, spot, 2.2, 20).edge;
        Warn.say(plugin, inside(), Warn.Kind.BOSS_DMG, "投石", 20, target);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (troll == null || troll.isDead()) {
                    if (mark != null) mark.remove();
                    cancel();
                    return;
                }
                if (t < 20) {
                    if (t < 12 && target.isOnline()) {
                        spot.setX(target.getLocation().getX());
                        spot.setY(target.getLocation().getY());
                        spot.setZ(target.getLocation().getZ());
                        Markers.moveTo(mark, spot, 0f);
                    }
                    spot.getWorld().spawnParticle(Particle.BLOCK, spot.clone().add(0, 8 - t * 0.4, 0), 8, 0.3, 0.3, 0.3, 0,
                            Material.STONE.createBlockData());
                    t++;
                    return;
                }
                if (mark != null) mark.remove();
                spot.getWorld().spawnParticle(Particle.EXPLOSION, spot, 2, 0.5, 0.2, 0.5, 0);
                spot.getWorld().playSound(spot, Sound.BLOCK_STONE_BREAK, 1.5f, 0.5f);
                for (Player p : inside()) {
                    if (p.getLocation().distance(spot) <= 2.2) {
                        hurt(p, 3, "投石");
                        knock(p, spot, 0.9);
                    }
                }
                if (difficulty >= 2 && bossId.equals("troll")) {        // 困難：碎成冰渣，半徑 2 的緩速地面 3 秒
                    final Location ice = spot.clone();
                    new BukkitRunnable() {
                        int k = 0;
                        @Override public void run() {
                            if (troll == null || troll.isDead() || ++k > 12) { cancel(); return; }
                            for (int i = 0; i < 24; i++) {
                                double ang = Math.PI * 2 * i / 24;
                                ice.getWorld().spawnParticle(Particle.DUST, ice.getX() + Math.cos(ang) * 2, ice.getY() + 0.15, ice.getZ() + Math.sin(ang) * 2, 1, 0, 0, 0, 0,
                                        new Particle.DustOptions(org.bukkit.Color.fromRGB(235, 245, 255), 1.3f));
                            }
                            ice.getWorld().spawnParticle(Particle.SNOWFLAKE, ice.clone().add(0, 0.3, 0), 8, 1.2, 0.1, 1.2, 0.01);
                            for (Player p : inside())
                                if (p.getLocation().distance(ice) <= 2.0)
                                    p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, 20, 1, false, false, true));
                        }
                    }.runTaskTimer(plugin, 0L, 5L);
                }
                casting = false;
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // ═════════════ 九頭蛇專屬戰鬥（【暫定】）：A 階段本體輸出＋場地控制；B 階段本體控制＋場地輸出；喘息；每 25% 血量升階 ═════════════
    private char hyMode = 'A';             // A 本體攻擊、T 轉換、B 場地毒、R 喘息
    private long hyModeAt = 0;
    private int hyTier = 0;
    private boolean hyHold = false;        // 轉換與喘息時首領站著不動
    private boolean hyTired = false;       // 喘息：受到的傷害 +30%
    private double speedMul = 1.0;
    private BukkitRunnable hyTask;
    private long hNextSpit, hNextPounce, hNextBites, hNextMist, hNextTail, hNextMelee, hNextGasP, hNextGasR;
    private int hyRot = 0;
    private final List<HGas> gases = new ArrayList<>();
    private final java.util.Map<java.util.UUID, Long> gasSince = new java.util.HashMap<>();
    private final java.util.Map<java.util.UUID, Long> gasLast = new java.util.HashMap<>();
    private final java.util.Map<java.util.UUID, Long> gasHitAt = new java.util.HashMap<>();
    private final java.util.Map<java.util.UUID, Long> nextErupt = new java.util.HashMap<>();
    private final java.util.Map<java.util.UUID, Long> slowMsgAt = new java.util.HashMap<>();

    private static final double[] HY_DMG = {1.0, 1.2, 1.45, 1.7};            // 毒傷倍率
    private static final double[] HY_COVER = {0.20, 0.30, 0.40, 0.45};       // 毒氣覆蓋率上限
    private static final int[] HY_CYC = {18, 15, 12, 10};                    // A、B 各自的秒數
    private static final double[] HY_R = {4.5, 4.8, 5.1, 5.4};               // 毒氣區半徑（大而慢）
    private static final long[] HY_SP = {3500, 3000, 2500, 2200};            // A：玩家腳下毒氣間隔
    private static final long[] HY_SR = {5000, 4200, 3500, 3000};            // A：隨機毒氣間隔
    private static final long[] HY_ER = {2200, 1900, 1600, 1300};            // B：噴發期間，每位玩家腳下噴發間隔
    // 張弛節奏：每個階段內分「緊」與「鬆」，緊的時候毒氣密集，鬆的時候不再生成新毒氣（血越低越緊）
    private static final long[] HY_ACT_A = {6000, 6500, 7000, 7500}, HY_CALM_A = {3500, 3000, 2500, 2000};
    private static final long[] HY_ACT_B = {3000, 3500, 4000, 4500}, HY_CALM_B = {4000, 3000, 2200, 1500};
    private static final double HY_REF_AREA = Math.PI * 28 * 28;             // 覆蓋率的基準面積

    private final class HGas {
        final Location c; final double r, dps; final long warnEnd, end; final Warn.Mark mark;
        HGas(Location c, double r, double dps, long warnEnd, long end, Warn.Mark mark) {
            this.c = c; this.r = r; this.dps = dps; this.warnEnd = warnEnd; this.end = end; this.mark = mark;
        }
    }

    private int tierOf() {
        if (troll == null) return hyTier;
        double f = troll.getHealth() / troll.getAttribute(Attribute.MAX_HEALTH).getValue();
        return f > 0.75 ? 0 : f > 0.5 ? 1 : f > 0.25 ? 2 : 3;
    }

    /** 第三人稱旁白（不直接說「現在是第幾階段」）。 */
    @Override
    public void narrate(String s) {
        Component c = Component.text(s, NamedTextColor.GRAY, net.kyori.adventure.text.format.TextDecoration.ITALIC);
        net.kyori.adventure.title.Title t = net.kyori.adventure.title.Title.title(Component.empty(), c,
                net.kyori.adventure.title.Title.Times.times(java.time.Duration.ofMillis(300), java.time.Duration.ofMillis(2600), java.time.Duration.ofMillis(500)));
        for (Player p : inside()) { p.sendMessage(c); p.showTitle(t); }
    }

    private void hydraStart() {
        long now = System.currentTimeMillis();
        hyMode = 'A'; hyModeAt = now; hyTier = 0; hyHold = false; hyTired = false; speedMul = 1.0;
        hNextSpit = hNextPounce = hNextBites = hNextMist = hNextTail = hNextMelee = now + 3000;
        hNextGasP = now + 2500; hNextGasR = now + 4500;
        gases.clear(); gasSince.clear(); gasLast.clear(); gasHitAt.clear(); nextErupt.clear(); slowMsgAt.clear();
        hyTask = new BukkitRunnable() {
            @Override
            public void run() {
                try { hydraField(); } catch (Throwable ex) { plugin.getLogger().warning("九頭蛇場地例外: " + ex); }
            }
        };
        hyTask.runTaskTimer(plugin, 20L, 5L);
    }

    private void hydraStop() {
        if (hyTask != null) { hyTask.cancel(); hyTask = null; }
        clearGas();
        hyHold = false; hyTired = false; speedMul = 1.0;
    }

    private void clearGas() {
        for (HGas g : gases) if (g.mark != null) g.mark.remove();
        gases.clear();
    }

    private void setHyMode(char m, long now) {
        hyMode = m; hyModeAt = now;
        hyHold = (m == 'T' || m == 'R');
        hyTired = (m == 'R');
        speedMul = (m == 'B') ? 1.1 : 1.0;
        if (troll == null) return;
        Location l = troll.getLocation();
        switch (m) {
            case 'T' -> {
                bar.color(BossBar.Color.PURPLE);
                l.getWorld().playSound(l, Sound.ENTITY_RAVAGER_ROAR, 2f, 0.55f);
                narrate("水面忽然平靜，九雙眼睛由赤紅轉為幽綠。");
            }
            case 'R' -> {
                clearGas();
                l.getWorld().playSound(l, Sound.ENTITY_RAVAGER_STUNNED, 2f, 0.7f);
                narrate("瘴氣漸散，牠大口喘息，傷口間滲出墨綠的黏液。");
            }
            case 'A' -> {
                bar.color(BossBar.Color.GREEN);
                l.getWorld().playSound(l, Sound.ENTITY_RAVAGER_ROAR, 2f, 0.8f);
                narrate("牠甩了甩頭，赤紅的眼睛再度睜開。");
            }
            default -> { }
        }
    }

    private double gasArea() {
        double a = 0;
        for (HGas g : gases) a += Math.PI * g.r * g.r;
        return a;
    }

    /** 場地毒沼（「場地牽制」樣式：青色點點邊＋泡泡）：預警期間倒數填色，生效後外框留著標出毒沼邊界。 */
    private HGas addGas(Location c, double r, long warnMs, long lifeMs, double dps) {
        long now = System.currentTimeMillis();
        Warn.Mark mark = Warn.disc(plugin, Warn.Kind.FIELD_CC, c, r, (int) (warnMs / 50));
        HGas g = new HGas(c.clone(), r, dps, now + warnMs, now + warnMs + lifeMs, mark);
        gases.add(g);
        return g;
    }

    @Override
    public Location groundNear(Location base, double minD, double maxD) {
        java.util.concurrent.ThreadLocalRandom rnd = java.util.concurrent.ThreadLocalRandom.current();
        World w = base.getWorld();
        for (int k = 0; k < 8; k++) {
            double a = rnd.nextDouble() * Math.PI * 2, d = minD + rnd.nextDouble() * (maxD - minD);
            double x = base.getX() + Math.cos(a) * d, z = base.getZ() + Math.sin(a) * d;
            if (Math.abs(x - center.getX()) > half - 5 || Math.abs(z - center.getZ()) > half - 5) continue;
            int fx = (int) Math.floor(x), fz = (int) Math.floor(z), by = (int) Math.floor(base.getY()) + 3;
            for (int y = by; y >= by - 9; y--) {
                if (w.getBlockAt(fx, y, fz).getType().isSolid()) {
                    if (!w.getBlockAt(fx, y + 1, fz).getType().isSolid() && !w.getBlockAt(fx, y + 2, fz).getType().isSolid())
                        return new Location(w, x, y + 1.02, z);
                    break;
                }
            }
        }
        return null;
    }

    @Override
    public List<Player> near(Location c, double r) {
        List<Player> out = new ArrayList<>();
        for (Player p : inside()) {
            Location pl = p.getLocation();
            if (Math.hypot(pl.getX() - c.getX(), pl.getZ() - c.getZ()) <= r && Math.abs(pl.getY() - c.getY()) < 3.0) out.add(p);
        }
        return out;
    }

    /** 場地節拍（每 0.25 秒）：階段切換、毒氣生成、毒氣傷害。 */
    private void hydraField() {
        if (troll == null || troll.isDead()) { hydraStop(); return; }
        long now = System.currentTimeMillis();
        List<Player> in = inside();
        int t = tierOf();
        if (t > hyTier) {
            hyTier = t;
            Location l = troll.getLocation();
            l.getWorld().playSound(l, Sound.ENTITY_RAVAGER_ROAR, 2f, 0.5f);
            l.getWorld().spawnParticle(Particle.DUST, l.clone().add(0, 3, 0), 80, 3, 2, 3, 0, new Particle.DustOptions(org.bukkit.Color.fromRGB(70, 200, 40), 2.2f));
            Location lg = groundNear(l, 0.0, 0.1);
            addGas(lg != null ? lg : l, 5.5, 0, 6000, 1.0 * HY_DMG[t]);      // 斷頸噴出的毒血
            Warn.say(plugin, in, Warn.Kind.FIELD_CC, "斷頸毒血", 40, (Player) null);
            narrate(new String[]{"", "一顆頭顱墜入泥水，斷頸湧出墨綠的血，新的頭從傷口裡鑽了出來。",
                    "又一顆頭顱斷落，沼澤的水面泛起腐臭的泡沫。",
                    "牠只剩下半口氣，卻比先前更加瘋狂，毒液從每一個斷頸噴湧而出。"}[t]);
        }
        double m = HY_DMG[hyTier];
        long dur = HY_CYC[hyTier] * 1000L;
        switch (hyMode) {
            case 'A' -> {
                if (now - hyModeAt >= dur) { setHyMode('T', now); break; }
                double cap = HY_COVER[hyTier] * HY_REF_AREA;
                long per = HY_ACT_A[hyTier] + HY_CALM_A[hyTier];
                boolean act = (now - hyModeAt) % per < HY_ACT_A[hyTier];          // 鬆的時候不生成新毒氣
                if (act && !in.isEmpty() && now >= hNextGasP) {         // 輪流針對每位玩家腳下
                    hNextGasP = now + HY_SP[hyTier];
                    if (gasArea() < cap) {
                        Player p = in.get(hyRot++ % in.size());
                        Location l = p.getLocation().clone();
                        Location g = groundNear(l, 0.0, 0.1);
                        addGas(g != null ? g : l, HY_R[hyTier], 2000, 7000, 0.7 * m);
                        Warn.say(plugin, in, Warn.Kind.FIELD_CC, "瘴氣毒沼", 40, p);
                    }
                }
                if (act && !in.isEmpty() && now >= hNextGasR) {         // 隨機一處
                    hNextGasR = now + HY_SR[hyTier];
                    if (gasArea() < cap) {
                        Player p = in.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(in.size()));
                        Location g = groundNear(p.getLocation(), 5, 16);
                        if (g != null) { addGas(g, HY_R[hyTier], 2000, 7000, 0.7 * m); Warn.say(plugin, in, Warn.Kind.FIELD_CC, "瘴氣毒沼", 40, (Player) null); }
                    }
                }
            }
            case 'T' -> { if (now - hyModeAt >= 2000) setHyMode('B', now); }
            case 'B' -> {
                if (now - hyModeAt >= dur) { setHyMode('R', now); break; }
                long perB = HY_ACT_B[hyTier] + HY_CALM_B[hyTier];
                boolean actB = (now - hyModeAt) % perB < HY_ACT_B[hyTier];        // 緊／鬆交替
                for (Player p : (actB ? in : new ArrayList<Player>())) {          // 毒氣主動追蹤每一位玩家
                    long nx = nextErupt.getOrDefault(p.getUniqueId(), hyModeAt + 900);
                    if (now < nx) continue;
                    nextErupt.put(p.getUniqueId(), now + HY_ER[hyTier] + java.util.concurrent.ThreadLocalRandom.current().nextInt(300));
                    final double mm = m;
                    strike(p, 3.4, 16, 30, Warn.Kind.FIELD_DMG, "毒氣噴發", spot -> {    // 場地噴發：黃綠虛線＋斜紋，約 1.5 秒（追蹤 0.8 秒＋鎖定 0.7 秒）
                        spot.getWorld().playSound(spot, Sound.ENTITY_SLIME_SQUISH, 1.6f, 0.5f);
                        spot.getWorld().playSound(spot, Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP, 1.6f, 0.6f);
                        spot.getWorld().spawnParticle(Particle.DUST, spot.clone().add(0, 1.6, 0), 90, 0.9, 1.7, 0.9, 0, new Particle.DustOptions(org.bukkit.Color.fromRGB(140, 255, 40), 2.2f));
                        for (Player q : near(spot, 3.4)) { hurt(q, 4.5 * mm, "毒氣噴發（場地）", true); knock(q, spot, 0.5); }
                        addGas(spot, 2.0, 0, 2000, 0.6 * mm);
                    });
                }
            }
            case 'R' -> { if (now - hyModeAt >= 4000) setHyMode('A', now); }
            default -> { }
        }
        tickGases(in, now);
    }

    private void tickGases(List<Player> in, long now) {
        java.util.Set<java.util.UUID> inGas = new java.util.HashSet<>();
        java.util.Map<java.util.UUID, Double> dmg = new java.util.HashMap<>();
        for (java.util.Iterator<HGas> it = gases.iterator(); it.hasNext(); ) {
            HGas g = it.next();
            if (now >= g.end) { if (g.mark != null) g.mark.remove(); it.remove(); continue; }
            World w = g.c.getWorld();
            if (now < g.warnEnd) continue;                         // 警示：只有地面標示（倒數填色），不扣血；生效後外框留著標出邊界
            w.spawnParticle(Particle.DUST, g.c.clone().add(0, 0.3, 0), (int) (g.r * 7), g.r * 0.6, 0.15, g.r * 0.6, 0,
                    new Particle.DustOptions(org.bukkit.Color.fromRGB(140, 255, 40), 2.0f));         // 亮綠的毒氣
            w.spawnParticle(Particle.SPORE_BLOSSOM_AIR, g.c.clone().add(0, 0.8, 0), 4, g.r * 0.5, 0.5, g.r * 0.5, 0);
            for (Player p : near(g.c, g.r)) {
                inGas.add(p.getUniqueId());
                dmg.merge(p.getUniqueId(), g.dps, Math::max);
            }
        }
        for (Player p : in) {
            java.util.UUID id = p.getUniqueId();
            if (inGas.contains(id)) {
                gasLast.put(id, now);
                gasSince.putIfAbsent(id, now);
                if (now >= gasHitAt.getOrDefault(id, 0L)) {            // 毒氣傷害每秒一次，多個毒氣重疊只取最高
                    gasHitAt.put(id, now + 1000);
                    hurt(p, dmg.get(id), "毒氣（場地）", true);
                    p.getWorld().playSound(p.getLocation(), Sound.ENTITY_SLIME_SQUISH_SMALL, 0.6f, 0.7f);
                }
                if (now - gasSince.get(id) >= 4000) {                  // 待太久：緩速＋提示
                    p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, 30, 0, false, false, false));
                    if (now >= slowMsgAt.getOrDefault(id, 0L)) {
                        slowMsgAt.put(id, now + 4000);
                        p.sendActionBar(Component.text("腳踝像陷進泥裡，每一步都更沉重。", NamedTextColor.GRAY, net.kyori.adventure.text.format.TextDecoration.ITALIC));
                    }
                }
            } else if (now - gasLast.getOrDefault(id, 0L) > 1500) {
                gasSince.remove(id);
            }
        }
    }

    private void ring(World w, Location c, double r, double dens, org.bukkit.Color col) {
        if (r < 0.4) return;
        int n = (int) (r * 8 * dens);
        for (int i = 0; i < n; i += 2) {
            double a = 2 * Math.PI * i / n;
            w.spawnParticle(Particle.DUST, c.clone().add(Math.cos(a) * r, 0.15, Math.sin(a) * r), 1, 0, 0, 0, 0, new Particle.DustOptions(col, 1.4f));
        }
    }

    /** 落點先追著目標、之後鎖定，時間到呼叫 impact。預警樣式依 kind（Warn），同時在畫面上方顯示招式名。 */
    private void strike(Player tgt, double radius, int follow, int total, Warn.Kind kind, String name, java.util.function.Consumer<Location> impact) {
        final Location spot = tgt.getLocation().clone();
        final Warn.Mark mark = Warn.disc(plugin, kind, spot, radius, total);
        Warn.say(plugin, inside(), kind, name, total, tgt);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (troll == null || troll.isDead()) {
                    mark.remove();
                    cancel();
                    return;
                }
                if (t < total) {
                    if (t < follow && tgt.isOnline() && !tgt.isDead()) {
                        spot.setX(tgt.getLocation().getX());
                        spot.setY(tgt.getLocation().getY());
                        spot.setZ(tgt.getLocation().getZ());
                        mark.moveTo(spot, 0f);
                    }
                    t++;
                    return;
                }
                mark.remove();
                impact.accept(spot.clone());
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    @Override
    public void unlock(int ticks) {
        final int tk = ++castTok;          // 只有最後一次 unlock 會解除（連續招式不會被前一招的計時器提早解鎖）
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (castTok == tk) casting = false; }, ticks);
    }

    /** 首領本體技能（地面追擊由 startChase 負責）。 */
    private void hydraSkills(List<Player> in, Player nearP, double dist, long now) {
        if (hyMode == 'T' || hyMode == 'R') return;
        int t = hyTier;
        double m = HY_DMG[t];
        if (hyMode == 'A') {
            if (now >= hNextBites) { hBites(in, m); return; }
            if (now >= hNextPounce && dist > 4 && dist < 14) { hPounce(nearP, m); return; }
            if (now >= hNextSpit && dist > 5) { hSpit(nearP, m); return; }
            if (now >= hNextMelee && dist < 3.8) {
                hNextMelee = now + 2000;
                troll.swingMainHand();
                BossVisual.act(troll, "melee");
                for (Player p : in) {
                    if (p.getLocation().distance(troll.getLocation()) < 4.2) { hurt(p, 3.5 * m, "撕咬"); knock(p, troll.getLocation(), 0.9); }
                }
            }
        } else {
            if (now >= hNextTail && dist < 5.5) { hTail(m); return; }
            if (now >= hNextMist && dist > 4) { hMist(nearP, m); return; }
        }
    }

    /** 毒液噴射（遠程，單體高傷害），落地留下一小灘毒。 */
    private void hSpit(Player target, double m) {
        casting = true;
        hNextSpit = System.currentTimeMillis() + 5000 - 400L * hyTier;
        BossVisual.act(troll, "rock");
        troll.getWorld().playSound(troll.getLocation(), Sound.ENTITY_LLAMA_SPIT, 1.6f, 0.5f);
        strike(target, 2.6, 18, 26, Warn.Kind.BOSS_DMG, "毒液噴射", spot -> {
            spot.getWorld().playSound(spot, Sound.ENTITY_GENERIC_EXPLODE, 1.0f, 1.4f);
            spot.getWorld().spawnParticle(Particle.DUST, spot.clone().add(0, 0.6, 0), 50, 1.0, 0.6, 1.0, 0, new Particle.DustOptions(org.bukkit.Color.fromRGB(120, 40, 160), 2.0f));
            spot.getWorld().spawnParticle(Particle.CRIT, spot.clone().add(0, 0.8, 0), 25, 1.0, 0.5, 1.0, 0.2);
            for (Player q : near(spot, 2.6)) { hurt(q, 4.5 * m, "毒液噴射"); knock(q, spot, 0.6); }
            addGas(spot, 2.0, 0, 3000, 0.6 * m);
        });
        unlock(34);
    }

    /** 蛇躍撲咬（近戰）：鎖定落點後整隻撲過去，落地範圍傷害。 */
    private void hPounce(Player target, double m) {
        casting = true;
        hNextPounce = System.currentTimeMillis() + 8000 - 500L * hyTier;
        BossVisual.act(troll, "slam");
        troll.getWorld().playSound(troll.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.6f, 0.9f);
        final double rad = 4.2;
        final Location spot = target.getLocation().clone();
        final Warn.Mark mark = Warn.disc(plugin, Warn.Kind.BOSS_DMG, spot, rad, 38);
        Warn.say(plugin, inside(), Warn.Kind.BOSS_DMG, "蛇躍撲咬", 38, target);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (troll == null || troll.isDead()) {
                    mark.remove();
                    cancel();
                    return;
                }
                t++;
                if (t <= 14 && target.isOnline() && !target.isDead()) {          // 前 0.5 秒追蹤，之後鎖定
                    spot.setX(target.getLocation().getX());
                    spot.setZ(target.getLocation().getZ());
                    spot.setY(target.getLocation().getY());
                    mark.moveTo(spot, 0f);
                }
                Location b = troll.getLocation();
                troll.setRotation((float) Math.toDegrees(Math.atan2(-(spot.getX() - b.getX()), spot.getZ() - b.getZ())), 0f);
                if (t > 28 && t <= 38) {                                         // 起跳：十步撲到落點
                    int left = 39 - t;
                    groundStep(new org.bukkit.util.Vector((spot.getX() - b.getX()) / left, 0, (spot.getZ() - b.getZ()) / left));
                    return;
                }
                if (t > 38) {
                    mark.remove();
                    Location c = troll.getLocation();
                    c.getWorld().spawnParticle(Particle.EXPLOSION, c, 3, 1.5, 0.2, 1.5, 0);
                    c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.6f);
                    for (Player q : near(c, rad)) { hurt(q, 5.0 * m, "蛇躍撲咬"); knock(q, c, 1.2); }
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
        unlock(48);
    }

    /** 九頭齊噬：幾顆頭同時各咬一個目標（人少時咬同一個人附近）。 */
    private void hBites(List<Player> in, double m) {
        casting = true;
        hNextBites = System.currentTimeMillis() + 14000 - 1000L * hyTier;
        BossVisual.act(troll, "melee");
        troll.getWorld().playSound(troll.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.4f, 1.1f);
        List<Player> sorted = new ArrayList<>(in);
        sorted.sort(java.util.Comparator.comparingDouble(p -> p.getLocation().distanceSquared(troll.getLocation())));
        int heads = 3 + hyTier / 2;
        for (int i = 0; i < heads; i++) {
            Player p = sorted.get(i % sorted.size());
            final long delay = i * 4L;                                           // 各顆頭錯開一點點
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (troll == null || troll.isDead() || !p.isOnline() || p.isDead()) return;
                strike(p, 2.2, 18, 30, Warn.Kind.BOSS_DMG, "九頭齊噬", spot -> {
                    spot.getWorld().playSound(spot, Sound.ENTITY_PLAYER_ATTACK_STRONG, 1.2f, 0.6f);
                    spot.getWorld().spawnParticle(Particle.DUST, spot.clone().add(0, 0.8, 0), 30, 0.8, 0.5, 0.8, 0, new Particle.DustOptions(org.bukkit.Color.fromRGB(120, 40, 160), 1.8f));
                    for (Player q : near(spot, 2.2)) { hurt(q, 3.5 * m, "九頭齊噬"); knock(q, spot, 0.6); }
                });
            }, delay);
        }
        unlock(46);
    }

    /** 毒霧彈（B 階段遠程）：低傷害，但緩速、致盲、視線搖晃。 */
    private void hMist(Player target, double m) {
        casting = true;
        hNextMist = System.currentTimeMillis() + 7000 - 500L * hyTier;
        BossVisual.act(troll, "rock");
        troll.getWorld().playSound(troll.getLocation(), Sound.ENTITY_LLAMA_SPIT, 1.6f, 0.4f);
        final int tier = hyTier;
        strike(target, 3.4, 20, 30, Warn.Kind.BOSS_CC, "毒霧彈", spot -> {
            spot.getWorld().playSound(spot, Sound.ENTITY_SLIME_SQUISH, 1.4f, 0.4f);
            spot.getWorld().spawnParticle(Particle.CLOUD, spot.clone().add(0, 1, 0), 40, 1.6, 0.8, 1.6, 0.02);
            spot.getWorld().spawnParticle(Particle.DUST, spot.clone().add(0, 1, 0), 50, 1.6, 0.8, 1.6, 0, new Particle.DustOptions(org.bukkit.Color.fromRGB(120, 40, 160), 2.0f));
            for (Player q : near(spot, 3.4)) {
                hurt(q, 1.2 * m, "毒霧彈");
                q.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, 100, 1, false, true, true));
                q.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS, 40 + 10 * tier, 0, false, false, true));
                q.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.NAUSEA, 120, 0, false, false, true));
            }
        });
        unlock(36);
    }

    /** 尾鞭橫掃（B 階段近戰）：低傷害、暈眩、重擊退。 */
    private void hTail(double m) {
        casting = true;
        hNextTail = System.currentTimeMillis() + 6500 - 400L * hyTier;
        BossVisual.act(troll, "slam");
        final Location c = troll.getLocation().clone();
        troll.getWorld().playSound(c, Sound.ENTITY_RAVAGER_ROAR, 1.4f, 0.7f);
        Location cg = groundNear(c, 0.0, 0.1);
        Warn.removeLater(plugin, Warn.disc(plugin, Warn.Kind.BOSS_CC, cg != null ? cg : c, 5.5, 26), 26);
        Warn.say(plugin, inside(), Warn.Kind.BOSS_CC, "尾鞭橫掃", 26, (Player) null);
        final int tier = hyTier;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (troll == null || troll.isDead()) return;
            c.getWorld().spawnParticle(Particle.EXPLOSION, c, 4, 2.5, 0.2, 2.5, 0);
            c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.7f);
            for (Player q : near(c, 5.5)) {
                hurt(q, 1.5 * m, "尾鞭橫掃");
                knock(q, c, 1.4);
                Status.stun(plugin, q, 22 + 6 * tier + 6 * difficulty, "被尾巴橫掃");
            }
        }, 26L);
        unlock(34);
    }

    private void hydraDeath(List<Player> in) {
        long now = System.currentTimeMillis();
        hydraStop();
        for (Player p : in) {                   // 死亡後短暫無敵，並解除所有控制效果
            PlayerData pd = plugin.data().get(p);
            if (pd != null) pd.invulnUntilMs = Math.max(pd.invulnUntilMs, now + 8000);
            p.removePotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS);
            p.removePotionEffect(org.bukkit.potion.PotionEffectType.BLINDNESS);
            p.removePotionEffect(org.bukkit.potion.PotionEffectType.NAUSEA);
            p.sendMessage(Component.text("九顆頭顱無力垂下，瘴氣隨水面緩緩散去。", NamedTextColor.GRAY, net.kyori.adventure.text.format.TextDecoration.ITALIC));
        }
    }

    boolean setChances(Player p, int n) {
        if (!isInside(p) && !eliminated.contains(p.getUniqueId())) return false;
        chancesOf.put(p.getUniqueId(), Math.max(0, n));
        p.sendMessage(Component.text("（測試）你的死亡機會改為 " + n + "。", NamedTextColor.GRAY));
        return true;
    }

    /** 副本內死亡：扣自己的一次機會；還有機會就送復活室再回戰場，用完就被淘汰到休息區。全員都被淘汰才算失敗。回傳 true＝已處理。 */
    public boolean handleDeath(Player p) {
        if (!isInside(p)) return false;
        final java.util.UUID id = p.getUniqueId();
        PlayerData d = plugin.data().get(p);
        if (eliminated.contains(id)) {
            // 在休息區裡又倒下（不該發生）：直接補滿血留在休息區
            if (d != null) {
                d.hp = d.maxHp();
                d.invulnUntilMs = System.currentTimeMillis() + 6000;
                plugin.stats().sync(p, d);
            }
            p.teleport(reviveCenter().clone().add(0.5, 0.2, 0.5));
            return true;
        }
        rPlayer.computeIfAbsent(id, k -> new double[3])[2]++;
        rDeathBy.merge(rLastMove.getOrDefault(id, "其他"), 1, Integer::sum);
        int left = chancesOf.getOrDefault(id, maxChances) - 1;
        chancesOf.put(id, left);
        if (d != null) {
            d.hp = d.maxHp();
            d.invulnUntilMs = System.currentTimeMillis() + 6000;      // 傳送期間與復活後都不會被打
            plugin.stats().sync(p, d);
        }
        buildReviveRoom();
        p.teleport(reviveCenter().clone().add(0.5, 0.2, 0.5));
        if (left > 0) {
            for (Player q : inside()) {
                q.sendMessage(Component.text(p.getName() + " 倒下了，剩餘死亡機會：" + left + "／" + maxChances, NamedTextColor.RED));
            }
            p.sendMessage(Component.text("復活中……你的剩餘死亡機會：" + left + "／" + maxChances, NamedTextColor.GRAY));
            p.showTitle(net.kyori.adventure.title.Title.title(Component.text("倒下了", NamedTextColor.DARK_RED),
                    Component.text("3 秒後回到戰場", NamedTextColor.GRAY)));
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline() || !active() || eliminated.contains(id)) return;
                p.teleport(center.clone().add(0, 0.2, half - 3).setDirection(new org.bukkit.util.Vector(0, 0, -1)));
                PlayerData dd = plugin.data().get(p);
                if (dd != null) dd.invulnUntilMs = System.currentTimeMillis() + 2000;
                p.playSound(p.getLocation(), Sound.ITEM_TOTEM_USE, 0.8f, 1.2f);
            }, 60L);
            // 放棄攻堅：點一下 → 再點一次確認（防誤觸），離開沒有任何獎勵
            var opt = net.kyori.adventure.text.event.ClickCallback.Options.builder().uses(1)
                    .lifetime(java.time.Duration.ofSeconds(30)).build();
            p.sendMessage(Component.text("[放棄攻堅]", NamedTextColor.GRAY, net.kyori.adventure.text.format.TextDecoration.BOLD)
                    .clickEvent(net.kyori.adventure.text.event.ClickEvent.callback(a1 -> {
                        if (!isInside(p)) return;
                        p.sendMessage(Component.text("[確定放棄，沒有任何獎勵]", NamedTextColor.RED, net.kyori.adventure.text.format.TextDecoration.BOLD)
                                .clickEvent(net.kyori.adventure.text.event.ClickEvent.callback(a2 -> {
                                    if (!isInside(p)) return;
                                    sendBack(p);
                                    p.sendMessage(Component.text("你放棄了攻堅。", NamedTextColor.GRAY));
                                }, opt)));
                    }, opt)));
            return true;
        }
        // 這位玩家的機會用完了：淘汰，留在休息區
        eliminated.add(id);
        for (Player q : inside()) {
            q.sendMessage(Component.text(p.getName() + " 的死亡機會用完了，被送到休息區。", NamedTextColor.DARK_RED));
        }
        p.showTitle(net.kyori.adventure.title.Title.title(Component.text("死亡機會用完了", NamedTextColor.DARK_RED),
                Component.text("你可以回主世界，或留在休息區等隊友", NamedTextColor.GRAY)));
        openRest(p);
        boolean allOut = true;
        for (java.util.UUID u : origin.keySet()) {
            Player q = Bukkit.getPlayer(u);
            if (q != null && q.isOnline() && !eliminated.contains(u)) {
                allOut = false;
                break;
            }
        }
        if (allOut) fail(p);
        return true;
    }

    /** 休息區的選單：回主世界（沒有獎勵）或留下。 */
    private void openRest(Player p) {
        var home = io.papermc.paper.registry.data.dialog.ActionButton.create(
                Component.text("回主世界（放棄獎勵）", NamedTextColor.RED), null, 220,
                io.papermc.paper.registry.data.dialog.action.DialogAction.customClick((view, aud) -> {
                    if (aud instanceof Player who && isInside(who)) {
                        sendBack(who);
                        who.sendMessage(Component.text("你回到了主世界。", NamedTextColor.GRAY));
                    }
                }, net.kyori.adventure.text.event.ClickCallback.Options.builder().uses(1)
                        .lifetime(java.time.Duration.ofMinutes(30)).build()));
        var stay = io.papermc.paper.registry.data.dialog.ActionButton.create(
                Component.text("留在休息區等隊友", NamedTextColor.GRAY), null, 220, null);
        var dialog = io.papermc.paper.dialog.Dialog.create(b -> b.empty()
                .base(io.papermc.paper.registry.data.dialog.DialogBase.builder(Component.text("死亡機會用完了", NamedTextColor.DARK_RED))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .body(List.of(io.papermc.paper.registry.data.dialog.body.DialogBody.plainMessage(
                                Component.text("你的死亡機會用完了。隊友打贏的話，你拿不到這場的獎勵；全隊都倒下則攻堅失敗。", NamedTextColor.GRAY), 300)))
                        .build())
                .type(io.papermc.paper.registry.data.dialog.type.DialogType.multiAction(List.of(home, stay)).columns(1).build()));
        p.showDialog(dialog);
    }

    /** 失敗：機會用完。全員送回主城，首領移除。 */
    private void fail(Player last) {
        List<Player> in = inside();
        for (java.util.UUID u : new ArrayList<>(origin.keySet())) {
            Player q = Bukkit.getPlayer(u);
            if (q != null && q.isOnline() && !in.contains(q)) in.add(q);       // 休息區裡的人也一起送回
        }
        if (!in.contains(last)) in.add(last);
        report("失敗");
        end(true);
        consumeFort();
        for (Player q : in) {
            PlayerData d = plugin.data().get(q);
            if (d != null) {
                d.hp = d.maxHp();
                d.mana = d.maxMana();
                d.lastCombatMs = 0;
                plugin.stats().sync(q, d);
            }
            sendBack(q);
            q.sendMessage(Component.text("攻堅失敗：全隊的死亡機會都用完了。", NamedTextColor.DARK_RED));
        }
    }

    private void end(boolean abandoned) {
        if (ai != null) ai.cancel();
        if (flight != null) flight.cancel();
        hydraStop();
        if (abandoned) report("（隊伍離開或中止）");
        stopKit();
        if (bar != null) {
            for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
        }
        if (troll != null) BossVisual.detach(troll);
        if (troll != null && !troll.isDead()) troll.remove();
        troll = null;
        casting = false;
        if (abandoned) release();
    }

    /** 停止專屬招式、清掉所有特效零件與場上殘留的顯示實體，解除玩家身上的首領狀態。 */
    private void stopKit() {
        if (kit != null) { try { kit.stop(); } catch (Throwable ignored) { } }
        kit = null;
        kitHold = false;
        if (fx != null) fx.clear();
        if (troll != null) BossVisual.detach(troll);
        if (center != null) com.magicsurvival.core.boss.Fx.sweep(center, half, ceilH);
        for (java.util.UUID u : origin.keySet()) {
            Player q = Bukkit.getPlayer(u);
            if (q != null) { Status.clearBossEffects(q); q.removePotionEffect(org.bukkit.potion.PotionEffectType.DARKNESS); }
        }
    }


        private Location deathLoc;

        void onBossDeath(EntityDeathEvent e) {
            e.getDrops().clear();
            e.setDroppedExp(0);
            deathLoc = e.getEntity().getLocation().clone();
            List<Player> in = inside();
            if (bossId.equals("hydra")) hydraDeath(in);
            if (kit != null) { try { kit.onDeath(in); } catch (Throwable ex) { plugin.getLogger().warning("[首領] 死亡演出例外: " + ex); } }
            if (ai != null) ai.cancel();
            if (flight != null) flight.cancel();
            for (Player p : Bukkit.getOnlinePlayers()) p.hideBossBar(bar);
            stopKit();
            troll = null;
            report("勝利");
            consumeFort();
            // 不在競技場裡的參加者也有獎勵：復活室裡的人全額，死亡機會用完留在休息區的人減半
            final String bId0 = bossId, bName0 = bossName;
            for (java.util.UUID u : new ArrayList<>(origin.keySet())) {
                Player q = Bukkit.getPlayer(u);
                if (q == null || !q.isOnline() || in.contains(q)) continue;
                settle(q, bId0, bName0, eliminated.contains(u) ? 0.5 : 1.0);
            }
            eliminated.clear();
            victory(in);
        }

        void release() {
            if (center != null) com.magicsurvival.core.boss.Fx.sweep(center, half, ceilH);
            runs.remove(this);
        }

    private Location reviveCenter() {
        return center.clone().add(-80, 0, 0);
    }

    private void buildReviveRoom() {
        Location c = reviveCenter();
        World w = c.getWorld();
        int y = c.getBlockY();
        for (int x = -3; x <= 3; x++) {
            for (int z = -3; z <= 3; z++) {
                boolean wall = Math.abs(x) == 3 || Math.abs(z) == 3;
                w.getBlockAt(c.getBlockX() + x, y - 1, c.getBlockZ() + z).setType(Material.POLISHED_DEEPSLATE, false);
                for (int h = 0; h < 4; h++) {
                    w.getBlockAt(c.getBlockX() + x, y + h, c.getBlockZ() + z).setType(wall ? Material.DEEPSLATE_BRICKS : Material.AIR, false);
                }
                w.getBlockAt(c.getBlockX() + x, y + 4, c.getBlockZ() + z).setType(Material.DEEPSLATE_BRICKS, false);
            }
        }
        for (int[] l : new int[][]{{-2, -2}, {2, -2}, {-2, 2}, {2, 2}}) {
            w.getBlockAt(c.getBlockX() + l[0], y, c.getBlockZ() + l[1]).setType(Material.SOUL_LANTERN, false);
        }
    }

    private Location settleCenter() {
        return center.clone().add(80, 0, 0);
    }

    private void buildSettle() {
        Location c = settleCenter();
        World w = c.getWorld();
        int y = c.getBlockY();
        for (int x = -5; x <= 5; x++) {
            for (int z = -5; z <= 5; z++) {
                boolean wall = Math.abs(x) == 5 || Math.abs(z) == 5;
                w.getBlockAt(c.getBlockX() + x, y - 1, c.getBlockZ() + z).setType(Material.POLISHED_BLACKSTONE_BRICKS, false);
                for (int h = 0; h < 5; h++) {
                    w.getBlockAt(c.getBlockX() + x, y + h, c.getBlockZ() + z).setType(wall ? Material.DEEPSLATE_BRICKS : Material.AIR, false);
                }
                w.getBlockAt(c.getBlockX() + x, y + 5, c.getBlockZ() + z).setType(Material.DEEPSLATE_BRICKS, false);
            }
        }
        for (int[] l : new int[][]{{-4, -4}, {4, -4}, {-4, 4}, {4, 4}}) {
            w.getBlockAt(c.getBlockX() + l[0], y, c.getBlockZ() + l[1]).setType(Material.SOUL_LANTERN, false);
        }
        w.getBlockAt(c.getBlockX(), y, c.getBlockZ() - 3).setType(Material.POLISHED_BLACKSTONE_PRESSURE_PLATE, false);
    }

    private static boolean passable(org.bukkit.block.Block b) {
        Material m = b.getType();
        return (m.isAir() || (!m.isSolid() && !b.isLiquid())) && m != Material.BARRIER && m != Material.SOUL_FIRE && m != Material.FIRE;
    }

    private static boolean standable(org.bukkit.block.Block b) {
        Material m = b.getType();
        return m.isSolid() && m != Material.BARRIER && m != Material.MAGMA_BLOCK && m != Material.CACTUS;
    }

    /** 出口門的位置：首領倒下的地方，自動修正到最近的安全平地（地面高度、頭上有三格空間、不是岩漿或水）。 */
    private Location safeExit(Location base) {
        World w = base.getWorld();
        int cx = base.getBlockX(), cy = base.getBlockY(), cz = base.getBlockZ();
        int lim = half - 6;
        int px = cx, pz = cz;
        if (deathLoc != null) {
            px = Math.max(cx - lim, Math.min(cx + lim, deathLoc.getBlockX()));
            pz = Math.max(cz - lim, Math.min(cz + lim, deathLoc.getBlockZ()));
        }
        for (int r = 0; r <= 16; r += 2) {
            for (int a = 0; a < (r == 0 ? 1 : 12); a++) {
                double ang = a * Math.PI * 2 / 12;
                int x = px + (int) Math.round(Math.cos(ang) * r), z = pz + (int) Math.round(Math.sin(ang) * r);
                if (Math.abs(x - cx) > lim || Math.abs(z - cz) > lim) continue;
                for (int y = cy - 2; y <= cy + 2; y++) {
                    if (standable(w.getBlockAt(x, y - 1, z)) && passable(w.getBlockAt(x, y, z)) && passable(w.getBlockAt(x, y + 1, z))
                            && passable(w.getBlockAt(x, y + 2, z))) {
                        return new Location(w, x + 0.5, y, z + 0.5);
                    }
                }
            }
        }
        return new Location(w, cx + 0.5, cy, cz + half - 5 + 0.5);      // 保底：玩家出生點旁
    }

    /** 勝利：首領倒下的位置出現踏板，踩上去進結算房領獎；60 秒沒踩的自動結算。 */
    private void victory(List<Player> in) {
        final String bId = bossId, bName = bossName;
        final Location base = center.clone();
        final Location pc = safeExit(base);
        buildSettle();
        final double H = 40;
        org.bukkit.entity.ItemDisplay ground = Markers.disc(plugin, pc, 5.0, null);
        org.bukkit.entity.ItemDisplay outer = Markers.beam(plugin, pc, 3.2, H);
        org.bukkit.entity.ItemDisplay inner = Markers.beam(plugin, pc, 1.1, H);
        java.util.Set<java.util.UUID> pending = new java.util.HashSet<>();
        for (Player p : in) {
            pending.add(p.getUniqueId());
            p.sendMessage(Component.text(bName + "倒下了！倒下的地方升起了光柱，走進光柱前往結算（30 秒後自動結算）。", NamedTextColor.GOLD));
            p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
        }
        World w = pc.getWorld();
        w.playSound(pc, Sound.BLOCK_BEACON_ACTIVATE, 3f, 1.2f);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                t += 2;
                // 呼吸感與環繞粒子
                if (t % 20 == 0) {
                    boolean wide = (t / 20) % 2 == 0;
                    Markers.pulse(outer, wide ? 3.6 : 2.8, H);
                    Markers.pulse(inner, wide ? 0.9 : 1.3, H);
                }
                for (int k = 0; k < 3; k++) {
                    double ang = t * 0.25 + k * Math.PI * 2 / 3;
                    double h = (t * 0.35 + k * 6) % 18;
                    double rad = 1.9 - h * 0.03;
                    w.spawnParticle(Particle.END_ROD, pc.clone().add(Math.cos(ang) * rad, 0.2 + h, Math.sin(ang) * rad), 1, 0, 0, 0, 0);
                }
                if (t % 6 == 0) {
                    w.spawnParticle(Particle.ENCHANT, pc.clone().add(0, 1.0, 0), 12, 1.6, 1.0, 1.6, 0.4);
                    w.spawnParticle(Particle.FLAME, pc.clone().add(0, 0.1, 0), 3, 1.4, 0.0, 1.4, 0.01);
                }
                if (t % 80 == 0) w.playSound(pc, Sound.BLOCK_BEACON_AMBIENT, 2.5f, 1.0f);
                for (Player p : Bukkit.getOnlinePlayers()) {
                    if (pending.contains(p.getUniqueId()) && p.getWorld().equals(w)) {
                        p.sendActionBar(Component.text("光柱在等著你（距離 " + (int) p.getLocation().distance(pc) + " 格）", NamedTextColor.GOLD));
                    }
                }
                boolean timeout = t >= 20 * 30;
                for (java.util.Iterator<java.util.UUID> it = pending.iterator(); it.hasNext(); ) {
                    Player p = Bukkit.getPlayer(it.next());
                    if (p == null || !p.isOnline()) {
                        it.remove();
                        continue;
                    }
                    double dx = p.getLocation().getX() - pc.getX(), dz = p.getLocation().getZ() - pc.getZ();
                    boolean inBeam = p.getWorld().equals(w) && dx * dx + dz * dz < 1.8 * 1.8;
                    if (inBeam || timeout) {
                        it.remove();
                        w.spawnParticle(Particle.END_ROD, p.getLocation().add(0, 1, 0), 30, 0.3, 0.8, 0.3, 0.15);
                        p.playSound(p.getLocation(), Sound.ITEM_TOTEM_USE, 0.7f, 1.6f);
                        settle(p, bId, bName, 1.0);
                    }
                }
                if (pending.isEmpty()) {
                    if (ground != null) ground.remove();
                    outer.remove();
                    inner.remove();
                    Bukkit.getScheduler().runTaskLater(plugin, () -> release(), 260L);   // 等結算室的人都回去，再讓出競技場名額
                    cancel();
                }
            }
        }.runTaskTimer(plugin, 2L, 2L);
    }

    private void settle(Player p, String bId, String bName, double mult) {
        PlayerData d = plugin.data().get(p);
        var bt = BossRegistry.find(bId);
        String tr = bt == null ? "白" : bt.tier();
        int baseLow = tr.equals("紅") || tr.equals("金") ? 12 : tr.equals("藍") ? 10 : 8;
        int baseMid = tr.equals("紅") || tr.equals("金") ? 4 : tr.equals("藍") ? 3 : 2;
        int low = (int) Math.max(1, Math.round(baseLow * mult)), mid = (int) Math.max(1, Math.round(baseMid * mult));
        if (d != null) {
            d.bossKills.add(bId);
            if (d.bossClears.add(bId + ":" + difficulty)) {      // 首殺：每隻首領每個難度各 1 點修為（含被淘汰、只領減半獎勵的人）
                d.xpTotal = Math.min(PlayerData.XP_CAP, d.xpTotal + 1);
                d.bossXp++;
                p.sendMessage(Component.text("首領首殺（" + DIFF_NAME[difficulty] + "）：修為 +1", NamedTextColor.GREEN));
                if (tr.equals("紅") || tr.equals("金")) {        // 【草稿】紅、金階首殺掉一顆該元素的大招寶石
                    String gem = Skills.bossDrop(Elements.ofBoss(bId), new java.util.Random());
                    if (gem != null) {
                        var left = p.getInventory().addItem(Gems.create(gem));
                        for (var it : left.values()) p.getWorld().dropItem(p.getLocation(), it);
                        p.sendMessage(Component.text("首殺獎勵：「" + Skills.get(gem).name() + "寶石」", NamedTextColor.LIGHT_PURPLE));
                    }
                }
            }
            d.stoneLow += low;
            d.stoneMid += mid;
            plugin.sidebar().update(p);
        }
        if (plugin.gear() != null) plugin.gear().bossRewards(p, bId, difficulty, mult);   // 高階工藝石、傳奇腰帶
        Location c = settleCenter();
        p.teleport(c.clone().add(0, 0.2, 2));
        settled.add(p.getUniqueId());
        p.sendMessage(Component.text("結算：獲得 初階魔法石 ×" + low + "、中階魔法石 ×" + mid
                + (mult < 1.0 ? "（死亡機會用完，獎勵減半）" : "") + "。10 秒後自動回到原本的位置。", NamedTextColor.GOLD));
        p.sendMessage(Component.text("[點這裡立刻離開]", NamedTextColor.GREEN, net.kyori.adventure.text.format.TextDecoration.BOLD)
                .clickEvent(net.kyori.adventure.text.event.ClickEvent.runCommand("/leave")).hoverEvent(Component.text("也可以輸入 /leave")));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && origin.containsKey(p.getUniqueId())) { settled.remove(p.getUniqueId()); sendBack(p); }
        }, 200L);
    }

    }
}