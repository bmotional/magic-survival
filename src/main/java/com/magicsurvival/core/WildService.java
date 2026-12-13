package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * 野外魔物：取消原版怪物的自然生成，改由這裡依距離分區生成白怪、藍怪、稀有怪。
 * 外觀：全部野怪都有自製骨架模型（Def.model），原版身體只當隱形的判定框與行走 AI。
 */
public final class WildService implements Listener {
    public enum Tier { WHITE, BLUE, RARE }

    /** 魔物資料：外觀（原版身體）、血量、傷害（直接取代原版傷害）、元素。 */
    public record Def(String id, String name, Tier tier, String element, EntityType body, double scale,
                      double hp, double dmg, String note, String model, double vis) {
        /** 沒有自製模型的魔物（借用原版外觀）。 */
        public Def(String id, String name, Tier tier, String element, EntityType body, double scale,
                   double hp, double dmg, String note) {
            this(id, name, tier, element, body, scale, hp, dmg, note, null, 0);
        }
    }

    private static final Map<String, Def> DEFS = new java.util.LinkedHashMap<>();

    private static void add(Def d) { DEFS.put(d.id(), d); }

    static {
        add(new Def("stone_wolf", "石皮狼", Tier.WHITE, "", EntityType.WOLF, 1.5, 10, 1.0, "近戰衝撞，成群出現", "stonewolf", 1.4));
        add(new Def("boar_man", "荒野野豬人", Tier.WHITE, "", EntityType.ZOMBIE, 1.35, 18, 2.0, "慢但血厚，攻擊擊退", "boarman", 0.95));
        add(new Def("ember_lizard", "炎蜥", Tier.BLUE, "fire", EntityType.BLAZE, 0.95, 24, 2.5, "遠程吐火，點燃", "emberlizard", 0.85));
        add(new Def("frost_walker", "霜行者", Tier.BLUE, "ice", EntityType.STRAY, 1.2, 26, 2.0, "冰箭，命中緩速", "frostwalker", 0.82));
        add(new Def("thunder_bird", "雷羽鳥", Tier.BLUE, "lightning", EntityType.PHANTOM, 1.1, 22, 3.0, "飛行俯衝", "thunderbird", 1.2));
        // 自製骨架模型：body 只是隱形的本體（決定判定框與行走 AI），外觀由 model 的骨架模型負責
        add(new Def("rock_beast", "裂岩甲獸", Tier.BLUE, "earth", EntityType.RAVAGER, 0.75, 30, 2.6, "厚甲四足獸，近戰衝撞", "rockbeast", 1.2));
        add(new Def("bog_toad", "瘴沼蟾", Tier.BLUE, "poison", EntityType.RAVAGER, 0.6, 20, 2.6, "撲咬（有基礎傷害）並使人中毒", "bogtoad", 1.2));
        // 第二批（暫定）：每屬性第二隻藍怪（比第一隻略強）、其餘屬性的稀有怪、遠程白怪
        add(new Def("rock_thrower", "碎石投手", Tier.WHITE, "", EntityType.SKELETON, 1.2, 12, 1.4, "遠程拋石", "rockthrower", 0.8));
        add(new Def("lava_salamander", "熔岩蠑螈", Tier.BLUE, "fire", EntityType.RAVAGER, 0.8, 32, 3.0, "近戰灼傷（命中後持續燃燒傷害）", "lavasalamander", 1.25));
        add(new Def("ice_wolf", "霜牙狼", Tier.BLUE, "ice", EntityType.WOLF, 1.5, 28, 2.4, "成群撲咬，命中緩速", "icewolf", 1.5));
        add(new Def("storm_hawk", "雷霆鷹", Tier.BLUE, "lightning", EntityType.PHANTOM, 1.3, 26, 3.4, "高速俯衝", "stormhawk", 1.5));
        add(new Def("rock_golem", "碎岩傀儡", Tier.BLUE, "earth", EntityType.ZOMBIE, 1.5, 40, 3.0, "笨重但血厚，重擊擊退", "rockgolem", 1.05));
        add(new Def("marsh_scorpion", "沼澤毒蠍", Tier.BLUE, "poison", EntityType.RAVAGER, 0.65, 28, 2.4, "毒針（命中後持續中毒）", "marshscorpion", 1.2));
        add(new Def("frost_king", "霜牙狼王", Tier.RARE, "ice", EntityType.RAVAGER, 1.15, 105, 4.0, "冰環（緩速）", "frostking", 2.0));
        add(new Def("storm_queen", "風暴鷹后", Tier.RARE, "lightning", EntityType.PHANTOM, 1.7, 90, 4.5, "雷環（短暫暈眩）", "stormqueen", 2.0));
        add(new Def("quake_colossus", "碎地巨像", Tier.RARE, "earth", EntityType.IRON_GOLEM, 1.3, 150, 4.5, "震地環（擊退並暈眩）", "quakecolossus", 1.25));
        add(new Def("snake_mother", "蛇母", Tier.RARE, "poison", EntityType.ZOMBIE, 1.5, 100, 3.8, "毒環（中毒）", "snakemother", 0.9));
        add(new Def("ash_king", "灰燼獸王", Tier.RARE, "fire", EntityType.RAVAGER, 1.2, 110, 4.0, "火焰環、血量一半時召喚炎蜥", "ashking", 1.15));
        // 封測前草稿（12/12）：離出生點 600 格外才出現的第二隻藍怪與第二隻稀有怪（強度約 1.2 倍，掉落 1.2 倍），先借原版外觀
        add(new Def("scorch_scorpion", "焦岩蠍", Tier.BLUE, "fire", EntityType.SPIDER, 1.15, 38, 3.2, "鉗夾後接尾刺燃燒；被冰傷打中岩殼碎裂", "scorchscorpion", 1.6));
        add(new Def("snow_mane", "雪鬃獸", Tier.BLUE, "ice", EntityType.POLAR_BEAR, 1.2, 42, 3.0, "丟雪球緩速、近身拍擊；低血量凍成冰繭回血", "snowmane", 1.1));
        add(new Def("thunder_goat", "雷角山羊", Tier.BLUE, "lightning", EntityType.GOAT, 1.3, 36, 3.4, "低頭頂撞擊退；站高處時電擊會跳人", "thundergoat", 1.0));
        add(new Def("gravel_worm", "礫行蠕蟲", Tier.BLUE, "earth", EntityType.SILVERFISH, 2.6, 40, 3.2, "鑽進土裡，從腳下鑽出咬擊", "gravelworm", 1.4));
        add(new Def("spore_shroom", "孢子菇人", Tier.BLUE, "poison", EntityType.ZOMBIE, 1.1, 34, 2.8, "孢子雲模糊視線；死亡爆出毒孢子圈", "sporeshroom", 0.83));
        add(new Def("muspel_guard", "穆斯貝爾火衛", Tier.RARE, "fire", EntityType.PIGLIN_BRUTE, 1.6, 140, 5.0, "炎劍橫掃留下火地；每掉 25% 血更快", "muspelguard", 1.08));
        add(new Def("ice_bear_king", "冰甲熊王", Tier.RARE, "ice", EntityType.POLAR_BEAR, 1.9, 150, 5.0, "冰甲吸收傷害；火系一擊擊碎", "icebearking", 1.75));
        add(new Def("thunder_cyclops", "雷霆獨眼", Tier.RARE, "lightning", EntityType.ZOMBIE, 2.1, 160, 5.0, "直線雷霆留下電場；正面打眼睛傷害提高", "thundercyclops", 1.37));
        add(new Def("stone_jotun", "石心約頓", Tier.RARE, "earth", EntityType.IRON_GOLEM, 1.7, 180, 5.0, "磨石投擲；投完石心露出是弱點", "stonejotun", 1.53));
        add(new Def("nidhogg_whelp", "尼德霍格幼龍", Tier.RARE, "poison", EntityType.RAVAGER, 0.9, 150, 4.8, "腐蝕吐息與毒灘", "nidhoggwhelp", 1.0));
    }

    // 封測前草稿三（12/12）：地下、水域、冥府、虛空的替代魔物。不進地表隨機池，只取代原版怪物的生成。
    static {
        add(new Def("crypt_sword", "墓窟遺骸", Tier.WHITE, "", EntityType.SKELETON, 1.1, 14, 1.6, "持劍近戰（地下）", "cryptsword", 0.75));
        add(new Def("crypt_archer", "墓窟遺骸", Tier.WHITE, "", EntityType.SKELETON, 1.1, 11, 1.4, "持弓遠程（地下）", "cryptarcher", 0.75));
        add(new Def("cave_olm", "盲眼洞螈", Tier.WHITE, "", EntityType.SPIDER, 0.85, 10, 1.3, "會爬牆，命中緩速", "caveolm", 1.3));
        add(new Def("cotton_sprite", "棉絮精靈", Tier.WHITE, "", EntityType.BAT, 1.0, 8, 1.0, "飄在洞裡的棉球；被打了才會噴絲網讓人變慢", "cottonsprite", 1.0));
        add(new Def("sulfur_gecko", "硫磺壁虎", Tier.WHITE, "", EntityType.CREEPER, 0.7, 10, 3.0, "鼓起來發光後自爆，不破壞方塊", "sulfurgecko", 1.0));
        add(new Def("cave_slime", "洞窟黏怪", Tier.WHITE, "", EntityType.SLIME, 1.0, 12, 1.2, "打碎後分裂", "caveslime", 1.1));
        add(new Def("lost_dwarf", "迷失的矮人礦工", Tier.BLUE, "earth", EntityType.ZOMBIE, 0.75, 30, 2.6, "丟鎬子；工藝石掉率較高（Y 0 以下）", "lostdwarf", 0.73));
        add(new Def("abyss_keeper", "深淵守門者", Tier.RARE, "earth", EntityType.WARDEN, 1.0, 160, 5.0, "看不見人，靠聲音找人（深暗之域）", "abysskeeper", 1.05));
        add(new Def("drowned_ghost", "溺亡水鬼", Tier.WHITE, "", EntityType.DROWNED, 1.0, 14, 1.6, "水中近戰，偶爾持三叉戟", "drownedghost", 0.67));
        add(new Def("abyss_fish", "海淵守衛魚", Tier.BLUE, "lightning", EntityType.GUARDIAN, 1.0, 26, 2.6, "海底神殿的守衛", "abyssfish", 1.15));
        add(new Def("sea_priest", "海神祭司", Tier.RARE, "lightning", EntityType.ELDER_GUARDIAN, 1.0, 120, 4.0, "海底神殿的祭司", "seapriest", 2.7));
        add(new Def("trial_wind", "試煉風靈", Tier.BLUE, "lightning", EntityType.BREEZE, 1.0, 24, 2.6, "試煉密室的風", "trialwind", 0.9));
        add(new Def("nether_flame", "冥火精", Tier.BLUE, "fire", EntityType.BLAZE, 1.0, 26, 2.6, "飄浮、連射火球", "netherflame", 0.88));
        add(new Def("wailing_soul", "哀泣魂靈", Tier.BLUE, "fire", EntityType.GHAST, 0.6, 24, 3.0, "遠程火球，死前哭嚎", "wailingsoul", 1.4));
        add(new Def("slag", "熔渣塊", Tier.WHITE, "fire", EntityType.MAGMA_CUBE, 1.0, 14, 1.6, "打碎後分裂", "slag", 1.15));
        add(new Def("nether_jailer", "冥府獄卒", Tier.BLUE, "earth", EntityType.WITHER_SKELETON, 1.1, 34, 3.0, "冥府堡壘的看守", "netherjailer", 0.9));
        add(new Def("nether_boar", "冥府野豬", Tier.WHITE, "", EntityType.HOGLIN, 1.0, 18, 2.0, "食物與皮革來源", "netherboar", 0.93));
        add(new Def("void_walker", "虛空行者", Tier.BLUE, "", EntityType.ENDERMAN, 1.0, 30, 3.0, "會瞬移，盯著牠看不會被惹怒", "voidwalker", 1.0));
        add(new Def("void_clam", "虛空貝", Tier.WHITE, "", EntityType.SHULKER, 1.0, 12, 1.4, "固定在城市牆上射漂浮彈", "voidclam", 1.05));
    }

    // 亡魂墓原（12/13）：無屬性亡靈系列，只在亡魂墓原出現（不進一般隨機池）。白怪沿用墓窟遺骸。
    static {
        add(new Def("grave_digger", "掘墓人", Tier.BLUE, "", EntityType.WITHER_SKELETON, 0.9, 30, 2.6, "停下來挖墳 2 秒，挖完爬出 2 隻遺骸；挖的時候打夠痛會被打斷", "gravedigger", 0.82));
        add(new Def("lantern_wraith", "墓燈幽魂", Tier.BLUE, "", EntityType.SKELETON, 1.0, 22, 2.2, "黑袍幽影提著墓燈；中距離丟鬼火，落點先亮圈", "lanternwraith", 0.78));
        add(new Def("grave_knight", "亡骸騎士", Tier.RARE, "", EntityType.WITHER_SKELETON, 1.5, 130, 4.4, "斷魂斬（直線預警）；血量剩 2/3、1/3 時召來亡者行軍", "graveknight", 1.25));
    }
    /** 亡魂墓原的魔物（依階級）。 */
    static final java.util.Set<String> UNDEAD = java.util.Set.of("crypt_sword", "crypt_archer", "grave_digger", "lantern_wraith", "grave_knight");
    static final java.util.Set<String> SPECIAL = java.util.Set.of("crypt_sword", "crypt_archer", "cave_olm", "cotton_sprite", "sulfur_gecko", "cave_slime",
            "lost_dwarf", "abyss_keeper", "drowned_ghost", "abyss_fish", "sea_priest", "trial_wind", "nether_flame", "wailing_soul", "slag",
            "nether_jailer", "nether_boar", "void_walker", "void_clam", "grave_digger", "lantern_wraith", "grave_knight");
    static final Def CAVE_SLIME_SMALL = new Def("cave_slime_small", "洞窟黏怪", Tier.WHITE, "", EntityType.SLIME, 1.0, 4, 0.8, "分裂出的小塊", "caveslime", 0.55);
    static final Def SLAG_SMALL = new Def("slag_small", "熔渣塊", Tier.WHITE, "fire", EntityType.MAGMA_CUBE, 1.0, 5, 1.0, "分裂出的小塊", "slag", 0.58);
    /** 冥府強度固定等同主世界 1000 格。 */
    static final double NETHER_FACTOR = 1.0 + 1000.0 / 600.0;

    /** 也查得到不在隨機池裡的小怪（重新載入區塊時用）。 */
    static Def anyDef(String id) {
        if (id == null) return null;
        Def d = DEFS.get(id);
        if (d != null) return d;
        return switch (id) {
            case "blind_spider" -> DEFS.get("cave_olm");        // 舊名：不做蟲類後改成洞螈、壁虎
            case "sulfur_beetle" -> DEFS.get("sulfur_gecko");
            case "hatchling" -> HATCHLING;
            case "cave_slime_small" -> CAVE_SLIME_SMALL;
            case "slag_small" -> SLAG_SMALL;
            default -> null;
        };
    }

    /** 600 格外才出現、掉落 1.2 倍的第二批。 */
    static final java.util.Set<String> FAR = java.util.Set.of("scorch_scorpion", "snow_mane", "thunder_goat", "gravel_worm", "spore_shroom",
            "muspel_guard", "ice_bear_king", "thunder_cyclops", "stone_jotun", "nidhogg_whelp");
    static final double FAR_DIST = 600, FAR_BUDGET = 1.2;
    /** 蛇母孵出的小毒蛇（召喚小怪，不在隨機池裡）。 */
    static final Def HATCHLING = new Def("hatchling", "小毒蛇", Tier.WHITE, "poison", EntityType.SILVERFISH, 1.3, 6, 1.2, "蛇母孵出的小蛇", "hatchling", 1.2);

    public static Def get(String id) { return DEFS.get(id); }
    public static java.util.Set<String> ids() { return DEFS.keySet(); }

    static final class Live {
        Def def;
        /** 召喚出的小怪：不給回魔、不給獎勵。 */
        boolean minion;
        long restUntil, crackUntil, coreUntil, cocoonUntil, shieldUntil;
        double cocoonTaken, shield;
        boolean cocoonUsed, busy;
        int stage, hits;
        double factor;
        final java.util.Map<UUID, Double> dealt = new java.util.HashMap<>();
        /** 最後一下是技能（不是平 A）打的玩家；最後一下是平 A 時為 null。 */
        UUID lastSkill;
        long nextRing;
        /** 最後一次有玩家在 32 格內的時間：太久沒人靠近就自己消失，免得躲在洞裡、牆後的怪一直佔著生成名額。 */
        long lastNear = System.currentTimeMillis();
        boolean summoned;
        /** 掘墓人挖墳中（到這個時間爬出遺骸）與挖的期間受到的傷害；叫出來的小怪。 */
        long digUntil;
        double digTaken;
        final java.util.List<UUID> kids = new java.util.ArrayList<>();
        /** 一般副本的怪：不受詛咒影響；塔防的怪不自動追人（由副本自己控制）。 */
        boolean noCurse, noRetarget;
        int cs(PlayerData pd) { return noCurse ? 0 : pd.curseSel(); }
    }

    /** 一般副本：調整血量與傷害倍率，標成不給野外獎勵、不受詛咒影響的副本怪。 */
    public void tune(LivingEntity le, double hpMult, double dmgMult, boolean noRetarget) {
        Live lv = live.get(le.getUniqueId());
        if (lv == null) return;
        lv.minion = true;
        lv.noCurse = true;
        lv.noRetarget = noRetarget;
        lv.factor = Math.max(0.2, 1.0 + (dmgMult - 1.0) * 2.0);      // 招式傷害用 dmgFactor(factor) = dmgMult
        var pdc = le.getPersistentDataContainer();
        pdc.set(factorKey, PersistentDataType.DOUBLE, lv.factor);
        pdc.set(dmgKey, PersistentDataType.DOUBLE, lv.def.dmg() * dmgMult);
        double hp = Math.max(1, lv.def.hp() * hpMult);
        var mh = le.getAttribute(Attribute.MAX_HEALTH);
        if (mh != null) {
            if (hp > 1024) { plugin.damage().setHpScale(le, hp / 1024); hp = 1024; }
            mh.setBaseValue(hp);
            le.setHealth(hp);
        }
    }

    /** 一般副本：巡邏怪被驚動、塔防怪等改回（或取消）自動追人。 */
    public void setNoRetarget(LivingEntity le, boolean v) {
        Live lv = live.get(le.getUniqueId());
        if (lv != null) lv.noRetarget = v;
    }

    /** 野外魔物的定義（給一般副本查元素、階級）。 */
    public Def defOf(Entity e) {
        Live lv = live.get(e.getUniqueId());
        return lv == null ? null : lv.def;
    }

    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey idKey, dmgKey, dropKey, factorKey;
    private final Map<UUID, Live> live = new HashMap<>();
    private final Random rng = new Random();
    private final WildAbilities abilities;
    private final WildSounds sounds;
    private int tickCount = 0;

    public WildService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.idKey = new NamespacedKey(plugin, "wild_id");
        this.dmgKey = new NamespacedKey(plugin, "wild_dmg");
        this.dropKey = new NamespacedKey(plugin, "wild_drop");
        this.factorKey = new NamespacedKey(plugin, "wild_factor");
        this.abilities = new WildAbilities(plugin, this);
        this.sounds = new WildSounds(plugin, this);
    }

    void markMinion(Entity e) {
        Live lv = live.get(e.getUniqueId());
        if (lv != null) lv.minion = true;
    }

    /** DamageService 呼叫：玩家打到野外魔物時的弱點、護甲修正。 */
    public double modifyHit(Player src, LivingEntity target, double amount, String element) {
        Live lv = live.get(target.getUniqueId());
        return lv == null ? amount : abilities.onHit(src, target, lv, amount, element);
    }

    /** 技能傷害（套用元素相剋、抗性、詛咒），回傳實際傷害；倒地、靈界中回傳 0。 */
    double skillDamage(Live lv, Player p, double mult) {
        PlayerData pd = plugin.data().get(p);
        if (pd == null || pd.spirit || p.isDead() || plugin.death().isDowned(p)) return 0;
        String el = lv.def.element();
        double dmg = lv.def.dmg() * mult * dmgFactor(lv.factor) * curseTaken(lv.cs(pd)) * (lv.noCurse ? 1.0 : pd.beltWildTaken)
                * (el.isEmpty() ? 1.0 : Elements.incoming(el, pd.element))
                * pd.resistMult(Elements.damageType(el), PlayerData.curseResist(lv.cs(pd)));
        plugin.stats().damage(p, dmg);
        return dmg;
    }

    public void start() {
        Bukkit.getPluginManager().registerEvents(sounds, plugin);
        sounds.start();
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, 10L);
    }

    /** 這隻實體打玩家時的固定傷害（沒有＝不是野外魔物）。 */
    public Double damageOf(Entity e) {
        return e.getPersistentDataContainer().get(dmgKey, PersistentDataType.DOUBLE);
    }

    public boolean isWild(Entity e) {
        return e.getPersistentDataContainer().has(idKey, PersistentDataType.STRING);
    }

    // ------------------------------------------------------------ 取消原版生成

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onNatural(CreatureSpawnEvent e) {
        CreatureSpawnEvent.SpawnReason reason = e.getSpawnReason();
        if (reason == CreatureSpawnEvent.SpawnReason.BUILD_WITHER) {       // 凋零：第一版攔截召喚
            e.setCancelled(true);
            for (Player p : e.getLocation().getNearbyPlayers(16)) p.sendMessage(Component.text("凋零的召喚被一股力量壓了下去。", NamedTextColor.DARK_PURPLE));
            return;
        }
        if (!(e.getEntity() instanceof org.bukkit.entity.Enemy)) return;
        switch (reason) {
            case NATURAL, CHUNK_GEN, JOCKEY, MOUNT, REINFORCEMENTS, PATROL, RAID, VILLAGE_INVASION, SPAWNER,
                 TRAP, LIGHTNING, NETHER_PORTAL, SILVERFISH_BLOCK, DROWNED, TRIAL_SPAWNER -> { }
            default -> { return; }
        }
        LivingEntity en = e.getEntity();
        Location at = e.getLocation();
        Def r = replacement(en, reason, at);
        boolean trial = reason == CreatureSpawnEvent.SpawnReason.TRIAL_SPAWNER;
        boolean structure = reason == CreatureSpawnEvent.SpawnReason.CHUNK_GEN;
        if (r == null) {
            if (!trial) e.setCancelled(true);       // 試煉密室沒有對應的就維持原樣
            return;
        }
        double f = at.getWorld().getEnvironment() == World.Environment.NETHER ? NETHER_FACTOR : factorAt(at);
        if (trial || structure || en.getType() == r.body()) {
            // 同一種身體：直接接手（保留試煉密室的計數、建築裡的實體不會消失）
            if (!trial && !structure && !roomFor(at)) { e.setCancelled(true); return; }
            Bukkit.getScheduler().runTask(plugin, () -> { if (en.isValid()) adopt(en, r, f); });
            return;
        }
        e.setCancelled(true);
        if (!roomFor(at)) return;
        Bukkit.getScheduler().runTask(plugin, () -> spawn(r, at, f));
    }

    /** 附近的玩家身邊還有沒有野外魔物的空位（沿用每人上限）。 */
    private boolean roomFor(Location at) {
        Player best = null;
        double bd = 64 * 64;
        for (Player p : at.getWorld().getPlayers()) {
            double d = p.getLocation().distanceSquared(at);
            if (d < bd) { bd = d; best = p; }
        }
        if (best == null) return false;
        int cap = plugin.getConfig().getInt("wild.per-player-cap", 6);
        return countNear(best, at.getY()) < cap;
    }

    /**
     * 玩家附近（水平 48 格、跟 y 相差 16 格內）有幾隻野外魔物。只算同一層：地底洞穴裡玩家碰不到的怪
     * 不會佔掉地表的名額，反過來也一樣。
     */
    private int countNear(Player p, double y) {
        int n = 0;
        for (Entity en : p.getNearbyEntities(48, 64, 48)) {
            if (!live.containsKey(en.getUniqueId())) continue;
            if (Math.abs(en.getLocation().getY() - y) <= 16) n++;
        }
        return n;
    }

    /** 原版怪物在這裡生成時，要換成哪一隻（null＝取消，不換）。 */
    private Def replacement(LivingEntity en, CreatureSpawnEvent.SpawnReason reason, Location at) {
        World w = at.getWorld();
        if (w.getName().startsWith("ms_")) return null;
        EntityType t = en.getType();
        switch (reason) {
            case JOCKEY, MOUNT, REINFORCEMENTS, PATROL, RAID, VILLAGE_INVASION, TRAP, LIGHTNING, NETHER_PORTAL, SILVERFISH_BLOCK, DROWNED -> { return null; }
            default -> { }
        }
        if (w.getEnvironment() == World.Environment.NETHER) {
            return switch (t) {
                case BLAZE -> get("nether_flame");
                case GHAST -> get("wailing_soul");
                case MAGMA_CUBE -> get("slag");
                case WITHER_SKELETON, SKELETON -> get("nether_jailer");
                case HOGLIN -> get("nether_boar");
                default -> null;            // 豬布林各型移除
            };
        }
        if (w.getEnvironment() == World.Environment.THE_END) {
            return switch (t) {
                case ENDERMAN -> get("void_walker");
                case SHULKER -> get("void_clam");
                default -> null;
            };
        }
        if (w.getEnvironment() != World.Environment.NORMAL) return null;
        boolean trial = reason == CreatureSpawnEvent.SpawnReason.TRIAL_SPAWNER;
        switch (t) {
            case GUARDIAN: return get("abyss_fish");
            case ELDER_GUARDIAN: return get("sea_priest");
            case BREEZE: return get("trial_wind");
            case WARDEN: return get("abyss_keeper");
            case DROWNED: return at.getBlock().isLiquid() ? get("drowned_ghost") : null;
            default: break;
        }
        boolean under = trial || reason == CreatureSpawnEvent.SpawnReason.SPAWNER || at.getBlockY() < w.getHighestBlockYAt(at) - 4;
        boolean deep = !trial && at.getBlockY() < 0 && rng.nextDouble() < 0.25;
        if (under) {
            return switch (t) {
                case ZOMBIE, HUSK, ZOMBIE_VILLAGER -> get(deep ? "lost_dwarf" : "crypt_sword");
                case SKELETON, STRAY, BOGGED -> get(deep ? "lost_dwarf" : "crypt_archer");
                case SPIDER, CAVE_SPIDER -> get(rng.nextBoolean() ? "cave_olm" : "cotton_sprite");   // 地下：洞螈、棉絮精靈各半
                case CREEPER -> get("sulfur_gecko");
                case SLIME -> get("cave_slime");
                case SILVERFISH -> trial ? get("crypt_sword") : null;
                default -> null;
            };
        }
        if (reason != CreatureSpawnEvent.SpawnReason.NATURAL) return null;
        // 地表：原版生成只在夜晚少量換成這幾種，其餘交給野外魔物系統
        long time = w.getTime();
        boolean night = time > 13000 && time < 23000;
        double fromSpawn = Math.hypot(at.getX() - w.getSpawnLocation().getX(), at.getZ() - w.getSpawnLocation().getZ());
        String biome;
        try { biome = at.getBlock().getBiome().getKey().getKey(); } catch (Throwable ex) { biome = ""; }
        return switch (t) {
            case SPIDER -> night && rng.nextDouble() < 0.3 ? get("cave_olm") : null;
            case CREEPER -> night && rng.nextDouble() < 0.3 ? get("sulfur_gecko") : null;
            case ENDERMAN -> night && fromSpawn > 600 && rng.nextDouble() < 0.2 ? get("void_walker") : null;
            case SLIME -> biome.contains("swamp") && rng.nextDouble() < 0.3 ? get("cave_slime") : null;
            default -> null;
        };
    }

    /** 村莊襲擊關閉。 */
    @EventHandler(ignoreCancelled = true)
    public void onRaid(org.bukkit.event.raid.RaidTriggerEvent e) { e.setCancelled(true); }

    /** 野外魔物的爆炸（硫磺壁虎、魂靈火球）不破壞方塊。 */
    @EventHandler(ignoreCancelled = true)
    public void onExplode(org.bukkit.event.entity.EntityExplodeEvent e) {
        Entity src = e.getEntity();
        if (src instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Entity sh) src = sh;
        if (src != null && isWild(src)) e.blockList().clear();
    }

    /** 虛空行者不搬方塊。 */
    @EventHandler(ignoreCancelled = true)
    public void onChangeBlock(org.bukkit.event.entity.EntityChangeBlockEvent e) {
        if (isWild(e.getEntity()) && !(e.getEntity() instanceof org.bukkit.entity.FallingBlock)) e.setCancelled(true);
    }

    /** 黏怪的分裂改由這裡生成（小塊算召喚小怪，不給獎勵）。 */
    @EventHandler(ignoreCancelled = true)
    public void onSplit(org.bukkit.event.entity.SlimeSplitEvent e) {
        if (isWild(e.getEntity())) e.setCancelled(true);
    }

    /** 野外魔物不怕太陽：取消「曬太陽起火」（原版殭屍、骷髏、夜魘的白天自焚）。被火技能、岩漿點燃不受影響（那是別的事件類型）。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSunBurn(org.bukkit.event.entity.EntityCombustEvent e) {
        if (e instanceof org.bukkit.event.entity.EntityCombustByEntityEvent || e instanceof org.bukkit.event.entity.EntityCombustByBlockEvent) return;
        if (isWild(e.getEntity())) e.setCancelled(true);
    }

    /** 野外魔物只攻擊玩家：不互相鎖定、不互相傷害（例如狼本來會咬骷髏）。 */
    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onTarget(org.bukkit.event.entity.EntityTargetLivingEntityEvent e) {
        if (!isWild(e.getEntity()) || e.getTarget() == null) return;
        if (!(e.getTarget() instanceof Player)) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onMobVsMob(org.bukkit.event.entity.EntityDamageByEntityEvent e) {
        if (e.getEntity() instanceof Player || !isWild(e.getEntity())) return;
        Entity src = e.getDamager();
        if (src instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Entity sh) src = sh;
        if (!(src instanceof Player) && !(src instanceof org.bukkit.entity.Projectile) && src != null && !src.getType().equals(EntityType.PLAYER)) {
            e.setCancelled(true);
        }
    }

    // ------------------------------------------------------------ 生成

    private World mainWorld() {
        return Bukkit.getWorlds().get(0);
    }

    /** 傷害隨距離只長一半（血量長得比傷害快），避免遠處變成一碰就死。 */
    private static double dmgFactor(double f) { return 1.0 + (f - 1.0) * 0.5; }

    /** DamageService 呼叫：記下每位玩家對這隻怪的傷害，死亡時依占比分金幣。 */
    public void noteDamage(Player src, Entity target, double amount) { noteDamage(src, target, amount, true); }

    public void noteDamage(Player src, Entity target, double amount, boolean skill) {
        Live lv = live.get(target.getUniqueId());
        if (lv == null) return;
        lv.dealt.merge(src.getUniqueId(), amount, Double::sum);
        lv.lastSkill = skill ? src.getUniqueId() : null;
    }

    private double factorAt(Location at) {
        Location sp = at.getWorld().getSpawnLocation();
        double dist = Math.hypot(at.getX() - sp.getX(), at.getZ() - sp.getZ());
        return Math.min(3.0, 1.0 + dist / 600.0);
    }

    private Tier rollTier(double dist) { return rollTier(dist, false); }

    /** inZone：在元素生態域裡，藍怪與稀有怪較多（設計書「追加：世界生成」【草稿】）。 */
    private Tier rollTier(double dist, boolean inZone) {
        double r = rng.nextDouble() * 100;
        double wh, bl;
        if (dist < 300) { wh = 85; bl = 15; }
        else if (dist < 800) { wh = inZone ? 45 : 60; bl = inZone ? 46 : 36; }
        else { wh = inZone ? 15 : 25; bl = inZone ? 72 : 68; }
        if (r < wh) return Tier.WHITE;
        if (r < wh + bl) return Tier.BLUE;
        return Tier.RARE;
    }

    private Def pick(Tier t) { return pick(t, java.util.Map.of(), 0); }

    /** 亡魂墓原：從無屬性亡靈裡挑這個階級的（白怪是兩種墓窟遺骸）。 */
    private Def pickUndead(Tier t) {
        java.util.List<Def> l = new java.util.ArrayList<>();
        for (String id : UNDEAD) { Def d = DEFS.get(id); if (d != null && d.tier() == t) l.add(d); }
        if (l.isEmpty()) return pick(t);
        return l.get(rng.nextInt(l.size()));
    }

    /**
     * 依生態區挑魔物。zone＝屬性→權重（空＝沒有屬性區，任何屬性都可能）。
     * 白怪不分區；該區沒有這個階級的魔物時往下降一階（稀有→藍→白）。
     */
    private Def pick(Tier t, java.util.Map<String, Double> zone, double dist) {
        java.util.List<Def> l = new java.util.ArrayList<>();
        java.util.List<Double> w = new java.util.ArrayList<>();
        double sum = 0;
        for (Def d : DEFS.values()) {
            if (d.tier() != t) continue;
            if (dist < FAR_DIST && FAR.contains(d.id())) continue;
            if (SPECIAL.contains(d.id())) continue;
            double wt = t == Tier.WHITE || zone.isEmpty() ? 1.0 : zone.getOrDefault(d.element(), 0.0);
            if (wt <= 0) continue;
            l.add(d); w.add(wt); sum += wt;
        }
        if (l.isEmpty()) return t == Tier.RARE ? pick(Tier.BLUE, zone, dist) : pick(Tier.WHITE, zone, dist);
        double r = rng.nextDouble() * sum;
        for (int i = 0; i < l.size(); i++) { r -= w.get(i); if (r <= 0) return l.get(i); }
        return l.get(l.size() - 1);
    }

    /** 這個位置的屬性區：依原版生態。空＝沒有屬性（平原、一般森林等，近出生點只出白怪）。 */
    public static java.util.Map<String, Double> zoneOf(Location at) {
        String ze = com.magicsurvival.world.Zones.elementAt(at);
        if (ze != null) {
            if (ze.equals("summon")) return java.util.Map.of("fire", 0.2, "ice", 0.2, "lightning", 0.2, "earth", 0.2, "poison", 0.2);
            return java.util.Map.of(ze, 1.0);
        }
        String b;
        try { b = at.getBlock().getBiome().getKey().getKey(); } catch (Throwable ex) { return java.util.Map.of(); }
        if (b.contains("wooded_badlands")) return java.util.Map.of("fire", 0.5, "earth", 0.5);
        if (b.contains("desert") || b.contains("badlands") || b.contains("eroded")) return java.util.Map.of("fire", 1.0);
        if (b.contains("savanna")) return java.util.Map.of("fire", 0.5, "earth", 0.5);
        if (b.contains("jagged") || b.contains("frozen_peaks") || b.contains("snowy_slopes")) return java.util.Map.of("lightning", 0.6, "ice", 0.4);
        if (b.contains("ice_spikes") || b.contains("snowy") || b.contains("frozen") || b.contains("grove")) return java.util.Map.of("ice", 1.0);
        if (b.contains("gravelly")) return java.util.Map.of("earth", 0.5, "lightning", 0.5);
        if (b.contains("windswept")) return java.util.Map.of("lightning", 1.0);
        if (b.contains("stony") || b.contains("dripstone") || b.contains("lush_caves") || b.contains("deep_dark")) return java.util.Map.of("earth", 1.0);
        if (b.contains("swamp") || b.contains("mangrove") || b.contains("dark_forest") || b.contains("pale_garden")) return java.util.Map.of("poison", 1.0);
        return java.util.Map.of();
    }

    /** 在指定位置生成一隻魔物。factor＝距離加成（血量與傷害倍率）。 */
    public LivingEntity spawn(Def d, Location at, double factor) { return spawn(d, at, factor, 0); }

    /**
     * 詛咒（玩家端，每級，12/12 改為 88 級制）：數值見 PlayerData.CURSE_*；怪物本身不受詛咒影響。
     * 金幣 +35%、魔法石 +45%。怪物本身不受詛咒影響。
     */
    public static double curseOutput(int c) { return 1.0 / (1.0 + PlayerData.CURSE_OUT * c); }
    public static double curseTaken(int c) { return 1.0 + PlayerData.CURSE_TAKEN * c; }
    /** 法夫納寶藏帶：魔法石數量加成，小數部分用機率進位。 */
    private static int lootRound(int n, double loot) {
        if (n <= 0 || loot <= 0) return n;
        double v = n * (1 + loot);
        int base = (int) Math.floor(v);
        return base + (Math.random() < v - base ? 1 : 0);
    }

    private static double curseGold(int c) { return 1.0 + PlayerData.CURSE_GOLD * c; }
    private static double curseStone(int c) { return 1.0 + PlayerData.CURSE_STONE * c; }

    public LivingEntity spawn(Def d, Location at, double factor, int ignored) {
        Entity e = at.getWorld().spawnEntity(at, d.body());
        if (!(e instanceof LivingEntity le)) { e.remove(); return null; }
        e.setPersistent(false);
        le.setRemoveWhenFarAway(true);
        adopt(le, d, factor);
        return le;
    }

    /** 把一隻實體變成野外魔物（新生成的，或原版生成後接手的：試煉密室、海底神殿、終界城市）。 */
    void adopt(LivingEntity le, Def d, double factor) {
        Entity e = le;
        var pdc = e.getPersistentDataContainer();
        pdc.set(idKey, PersistentDataType.STRING, d.id());
        pdc.set(dmgKey, PersistentDataType.DOUBLE, d.dmg() * dmgFactor(factor));
        pdc.set(factorKey, PersistentDataType.DOUBLE, factor);
        plugin.damage().markTarget(e);
        plugin.damage().setElement(e, d.element());
        le.setCanPickupItems(false);
        if (le.getEquipment() != null) le.getEquipment().clear();
        if (e instanceof org.bukkit.entity.Slime sl) sl.setSize(d.id().endsWith("_small") ? 1 : 2);
        var sc = le.getAttribute(Attribute.SCALE);
        if (sc != null) sc.setBaseValue(d.scale());
        plugin.damage().setMaxHealth(le, d.hp() * factor);
        if (e instanceof org.bukkit.entity.Zombie z) { z.setBaby(false); z.setShouldBurnInDay(false); }
        if (e instanceof org.bukkit.entity.AbstractSkeleton sk) sk.setShouldBurnInDay(false);
        if (e instanceof org.bukkit.entity.Phantom ph) { ph.setSize(1); ph.setShouldBurnInDay(false); }
        if (e instanceof org.bukkit.entity.Wolf w) w.setAngry(true);
        if (d.id().equals("boar_man") || d.id().equals("rock_golem")) {
            var kb = le.getAttribute(Attribute.ATTACK_KNOCKBACK);
            if (kb != null) kb.setBaseValue(1.5);
        }
        attachModel(le, d);
        NamedTextColor tc = d.tier() == Tier.RARE ? NamedTextColor.GOLD : d.tier() == Tier.BLUE ? NamedTextColor.AQUA : NamedTextColor.WHITE;
        // 屬性字用屬性顏色、名字用階級顏色（白／藍／金），畫面上方血條不再另外補一次屬性
        Component name = d.element().isEmpty() ? Component.text(d.name(), tc)
                : Component.text("【" + Elements.name(d.element()) + "】", Elements.color(d.element())).append(Component.text(d.name(), tc));
        le.customName(name);
        le.setCustomNameVisible(d.tier() != Tier.RARE);     // 稀有怪只有近距離才顯示名字
        Live lv = new Live();
        lv.def = d;
        lv.factor = factor;
        lv.nextRing = System.currentTimeMillis() + 5000;
        live.put(e.getUniqueId(), lv);
        abilities.onSpawn(le, lv);
    }

    /** 重新載入區塊時，把存檔裡的野外魔物接回來（只會出現在不會消失的實體：神殿祭司、虛空貝等）。 */
    @EventHandler
    public void onEntitiesLoad(org.bukkit.event.world.EntitiesLoadEvent e) {
        for (Entity en : e.getEntities()) {
            if (!(en instanceof LivingEntity le) || live.containsKey(en.getUniqueId())) continue;
            Def d = anyDef(en.getPersistentDataContainer().get(idKey, PersistentDataType.STRING));
            if (d == null) continue;
            Live lv = new Live();
            lv.def = d;
            Double f = en.getPersistentDataContainer().get(factorKey, PersistentDataType.DOUBLE);
            lv.factor = f == null ? 1.0 : f;
            lv.nextRing = System.currentTimeMillis() + 5000;
            live.put(le.getUniqueId(), lv);
            attachModel(le, d);          // 模型的顯示實體不存檔，區塊重新載入時要重新掛上
        }
    }

    /** 遠程為主的魔物：交戰距離拉長（距離內看得到人才轉身面對，其餘時間朝移動方向）。 */
    private static final java.util.Set<String> RANGED = java.util.Set.of("rock_thrower", "frost_walker", "ember_lizard", "crypt_archer", "cotton_sprite",
            "lantern_wraith", "nether_flame", "wailing_soul", "abyss_fish", "sea_priest", "trial_wind", "void_clam");
    private static final java.util.Set<String> MID = java.util.Set.of("snow_mane", "lost_dwarf", "stone_jotun", "thunder_cyclops", "nidhogg_whelp");

    /** 掛上自製模型與換音效（新生成、接手原版生成、區塊重新載入都走這裡）。 */
    private void attachModel(LivingEntity le, Def d) {
        sounds.setup(le, d);
        if (d.model() == null || !(le instanceof Mob vm)) return;
        double engage = RANGED.contains(d.id()) ? 14 : MID.contains(d.id()) ? 7 : 3.5;
        double drop = d.id().equals("wailing_soul") ? 1.2 : 0;      // 魂靈的頭對齊判定框，魂尾垂在下面
        BossVisual.attachWild(plugin, vm, d.model(), d.vis(), drop, engage);
    }

    private void trySpawnNear(Player p) {
        World w = p.getWorld();
        Location sp = w.getSpawnLocation();
        for (int tries = 0; tries < 6; tries++) {
            double ang = rng.nextDouble() * Math.PI * 2;
            double dist = 20 + rng.nextDouble() * 14;
            int x = (int) Math.floor(p.getLocation().getX() + Math.cos(ang) * dist);
            int z = (int) Math.floor(p.getLocation().getZ() + Math.sin(ang) * dist);
            if (!w.isChunkLoaded(x >> 4, z >> 4)) continue;
            int y = w.getHighestBlockYAt(x, z);
            var ground = w.getBlockAt(x, y, z);
            if (ground.isLiquid() || !ground.getType().isSolid()) continue;
            Location at = new Location(w, x + 0.5, y + 1, z + 0.5);
            double fromSpawn = Math.hypot(at.getX() - sp.getX(), at.getZ() - sp.getZ());
            if (plugin.landmarks() != null && plugin.landmarks().isSafe(at)) continue;      // 營地附近不生怪
            String zoneEl = com.magicsurvival.world.Zones.elementAt(at);
            Tier t = rollTier(fromSpawn, zoneEl != null);
            if (t == Tier.RARE) {
                int rare = 0;
                for (Entity en : p.getNearbyEntities(64, 64, 64)) {
                    Live lv = live.get(en.getUniqueId());
                    if (lv != null && lv.def.tier() == Tier.RARE) rare++;
                }
                if (rare >= 1) t = Tier.BLUE;
            }
            java.util.Map<String, Double> zone = zoneOf(at);
            if (zone.isEmpty() && t != Tier.WHITE && fromSpawn < 300) t = Tier.WHITE;     // 沒有屬性區：新手範圍只出白怪
            Def d = "summon".equals(zoneEl) ? pickUndead(t) : pick(t, zone, fromSpawn);      // 亡魂墓原只出無屬性亡靈
            if (d.body() == EntityType.PHANTOM || d.body() == EntityType.BLAZE) at.add(0, 4, 0);
            int pack = d.id().equals("stone_wolf") || d.id().equals("ice_wolf") ? 2 : 1;
            for (int i = 0; i < pack; i++) {
                spawn(d, at.clone().add(rng.nextDouble() * 2 - 1, 0, rng.nextDouble() * 2 - 1), factorAt(at));
            }
            return;
        }
    }

    // ------------------------------------------------------------ 週期

    private void tick() {
        tickCount++;
        long now = System.currentTimeMillis();
        World main = mainWorld();
        // 生成（約每 4 秒一次）
        if (tickCount % 8 == 0 && main != null) {
            int cap = plugin.getConfig().getInt("wild.per-player-cap", 6);
            for (Player p : main.getPlayers()) {
                PlayerData d = plugin.data().get(p);
                if (d == null || d.spirit || p.isDead() || plugin.death().isDowned(p)) continue;
                if (countNear(p, p.getLocation().getY()) < cap) trySpawnNear(p);
            }
        }
        // 行為與清理
        java.util.Iterator<Map.Entry<UUID, Live>> it = live.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            Entity e = Bukkit.getEntity(en.getKey());
            if (!(e instanceof LivingEntity le) || e.isDead() || !e.isValid()) { it.remove(); continue; }
            Live lv = en.getValue();
            Player nearest = null;
            double best = 20 * 20;
            boolean rareNear = false;
            for (Player p : e.getWorld().getPlayers()) {
                double dd = p.getLocation().distanceSquared(e.getLocation());
                if (dd < 24 * 24) rareNear = true;
                PlayerData pd = plugin.data().get(p);
                if (pd == null || pd.spirit || p.isDead() || plugin.death().isDowned(p)) continue;
                // 創造、旁觀模式不算目標：原版怪物不會鎖定他們，若仍拿來放技能，怪物會背對著人出招
                if (p.getGameMode() == org.bukkit.GameMode.CREATIVE || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) continue;
                if (dd < best) { best = dd; nearest = p; }
            }
            if (lv.def.tier() == Tier.RARE) le.setCustomNameVisible(rareNear && nearest != null && best < 20 * 20);
            // 太久沒有玩家靠近（32 格內）就收掉：一般怪 40 秒、稀有怪 3 分鐘。只收系統生成的（不存檔的）；
            // 建築與試煉密室接手的原版怪會存檔、只生一次，不能收
            boolean anyNear = false;
            for (Player p : e.getWorld().getPlayers())
                if (p.getLocation().distanceSquared(e.getLocation()) < 32 * 32) { anyNear = true; break; }
            if (anyNear) lv.lastNear = now;
            else if (!e.isPersistent() && !lv.minion && !e.getWorld().getName().startsWith("ms_") && now - lv.lastNear > (lv.def.tier() == Tier.RARE ? 180_000 : 40_000)) {
                if (le instanceof Mob vm) BossVisual.detach(vm);
                e.remove();
                it.remove();
                continue;
            }
            if (le instanceof Mob m && !lv.noRetarget) {
                // 目標跑遠（32 格外）、換了世界或已離線就放掉，否則模型會一直轉頭看著根本追不到的人，移動方向跟看的方向對不上
                if (m.getTarget() instanceof Player tp && (!tp.isOnline() || !tp.getWorld().equals(e.getWorld())
                        || tp.getLocation().distanceSquared(e.getLocation()) > 32 * 32)) m.setTarget(null);
                if (m.getTarget() == null && nearest != null) m.setTarget(nearest);
                else if (m.getTarget() instanceof Player tp && (plugin.death().isDowned(tp) || plugin.death().inSpirit(tp))) m.setTarget(nearest);
            }
            // 技能一律對準怪物正在追（模型正看著）的那個人，不是單純最近的人，避免朝身後的人放技能
            if (le instanceof Mob m && !lv.noRetarget && m.getTarget() instanceof Player tp && tp.getWorld().equals(e.getWorld())
                    && (tp.getGameMode() == org.bukkit.GameMode.SURVIVAL || tp.getGameMode() == org.bukkit.GameMode.ADVENTURE)) {
                double td = tp.getLocation().distanceSquared(e.getLocation());
                if (td < 20 * 20) { nearest = tp; best = td; }
            }
            sounds.tick(le, lv.def);
            if (!abilities.tick(le, lv, nearest, best, now) && lv.def.tier() == Tier.RARE) kingTick(le, lv, nearest, now);
        }
    }

    private void kingTick(LivingEntity k, Live lv, Player nearest, long now) {
        var mh = k.getAttribute(Attribute.MAX_HEALTH);
        double max = mh == null ? k.getHealth() : mh.getValue();
        if (lv.def.id().equals("ash_king") && !lv.summoned && k.getHealth() < max * 0.5) {
            lv.summoned = true;
            Def lizard = get("ember_lizard");
            for (int i = 0; i < 2; i++) {
                LivingEntity m = spawn(lizard, k.getLocation().add(rng.nextDouble() * 4 - 2, 2, rng.nextDouble() * 4 - 2), lv.factor);
                if (m != null) markMinion(m);
            }
            k.getWorld().playSound(k.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.5f, 0.7f);
        }
        if (nearest == null || now < lv.nextRing) return;
        if (nearest.getLocation().distanceSquared(k.getLocation()) > 7 * 7) return;
        lv.nextRing = now + 8000;
        final Location c = k.getLocation().clone();
        final double radius = 4.5;
        final String el = lv.def.element();
        // 前搖 1 秒：地面圈預警（跟首領同一套顏色：傷害紅）
        Warn.removeLater(plugin, Warn.disc(plugin, Warn.Kind.BOSS_DMG, c, radius, 20), 20);   // 爆開時收掉
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!k.isValid()) return;
            c.getWorld().spawnParticle(Particle.EXPLOSION, c, 1);
            c.getWorld().playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 0.8f);
            for (Player p : c.getWorld().getPlayers()) {
                if (p.getLocation().distanceSquared(c) > radius * radius) continue;
                PlayerData pd = plugin.data().get(p);
                if (pd == null || pd.spirit) continue;
                double dmg = lv.def.dmg() * 1.2 * dmgFactor(lv.factor) * curseTaken(lv.cs(pd)) * (lv.noCurse ? 1.0 : pd.beltWildTaken) * Elements.incoming(el, pd.element) * pd.resistMult(Elements.damageType(el), PlayerData.curseResist(lv.cs(pd)));
                plugin.stats().damage(p, dmg);
                switch (el) {
                    case "ice" -> p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 70, 1, false, true, true));
                    case "lightning" -> Status.stun(plugin, p, 14, "雷擊");
                    case "earth" -> {
                        p.setVelocity(p.getLocation().toVector().subtract(c.toVector()).setY(0).normalize().multiply(1.1).setY(0.35));
                        Status.stun(plugin, p, 18, "震地");
                    }
                    case "poison" -> poison(p, dmg * 0.25);
                    default -> p.setFireTicks(60);
                }
            }
        }, 20L);
    }

    // ------------------------------------------------------------ 傷害（玩家被打）

    /** CombatListener 呼叫：野外魔物（或牠射出的投射物）打玩家時，換成固定傷害並套用元素相剋。回傳 <0＝不是野外魔物。 */
    public double incomingDamage(Entity damager, PlayerData victim, Player vp) {
        Entity src = damager;
        if (damager instanceof org.bukkit.entity.Projectile pr && pr.getShooter() instanceof Entity sh) src = sh;
        Double dmg = damageOf(src);
        if (dmg == null) return -1;
        String el = plugin.damage().elementOf(src);
        Live srcLv = live.get(src.getUniqueId());
        int cs = srcLv != null ? srcLv.cs(victim) : victim.curseSel();
        double v = dmg * (el.isEmpty() ? 1.0 : Elements.incoming(el, victim.element)) * victim.resistMult(Elements.damageType(el), PlayerData.curseResist(cs)) * curseTaken(cs)
                * (srcLv != null && srcLv.noCurse ? 1.0 : victim.beltWildTaken);
        if (plugin.damage().isBlurred(src)) v *= 0.6;       // 模糊：傷害 -40%
        // 霜行者：命中緩速
        String id = src.getPersistentDataContainer().get(idKey, PersistentDataType.STRING);
        if ("frost_walker".equals(id)) vp.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 60, 1, false, true, true));
        if ("bog_toad".equals(id) || "marsh_scorpion".equals(id)) poison(vp, v * 0.4);
        if ("lava_salamander".equals(id)) vp.setFireTicks(40);
        if ("ice_wolf".equals(id)) vp.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 50, 0, false, true, true));
        Live slv = live.get(src.getUniqueId());
        if (slv != null) v = abilities.onMelee(slv, vp, v);
        if (slv != null && slv.noCurse && plugin.ruins() != null) v = plugin.ruins().onMobHit(src, vp, v);
        return v;
    }

    /** 毒：每秒一次、共 4 次的持續傷害（每次 = 單次命中的 40%，另有命中當下的基礎傷害）；中毒期間再被咬不會疊加。 */
    void poison(Player p, double perTick) {
        if (p.hasPotionEffect(PotionEffectType.POISON)) return;
        p.addPotionEffect(new PotionEffect(PotionEffectType.POISON, 90, 0, false, true, true));
        p.sendActionBar(Component.text("中毒！", NamedTextColor.DARK_GREEN));
        p.playSound(p.getLocation(), Sound.ENTITY_SPIDER_HURT, 0.8f, 0.6f);
        new org.bukkit.scheduler.BukkitRunnable() {
            int n = 0;
            @Override public void run() {
                if (!p.isOnline() || p.isDead() || ++n > 4) { cancel(); return; }
                PlayerData pd = plugin.data().get(p);
                if (pd == null || pd.spirit) { cancel(); return; }
                plugin.stats().damage(p, perTick);
                p.getWorld().spawnParticle(Particle.ITEM_SLIME, p.getLocation().add(0, 1, 0), 6, 0.3, 0.4, 0.3, 0);
            }
        }.runTaskTimer(plugin, 20L, 20L);
    }

    // ------------------------------------------------------------ 掉落

    /** 掉落金幣或魔法石（撿起來直接進餘額）。劇情序章也用。 */
    public void dropItem(Location at, String kind, int amount) {
        if (amount <= 0) return;
        Material m;
        String label;
        NamedTextColor col;
        switch (kind) {
            case "gold" -> { m = Material.GOLD_NUGGET; label = "金幣"; col = NamedTextColor.GOLD; }
            case "low" -> { m = Material.QUARTZ; label = "初階魔法石"; col = NamedTextColor.WHITE; }
            case "mid" -> { m = Material.LAPIS_LAZULI; label = "中階魔法石"; col = NamedTextColor.AQUA; }
            default -> { m = Material.ECHO_SHARD; label = "高階魔法石"; col = NamedTextColor.LIGHT_PURPLE; }
        }
        ItemStack st = new ItemStack(m, amount);
        var meta = st.getItemMeta();
        meta.customName(Component.text(label, col).decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
        meta.getPersistentDataContainer().set(dropKey, PersistentDataType.STRING, kind);
        st.setItemMeta(meta);
        Item it = at.getWorld().dropItemNaturally(at, st);
        it.setGlowing(true);
        it.setCustomNameVisible(false);
        it.setUnlimitedLifetime(false);
    }

    private int between(int lo, int hi) { return lo + rng.nextInt(hi - lo + 1); }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDeath(EntityDeathEvent e) {
        Live lv = live.remove(e.getEntity().getUniqueId());
        if (lv == null) {
            if (abilities.isEgg(e.getEntity())) { e.getDrops().clear(); e.setDroppedExp(0); }
            return;
        }
        e.getDrops().clear();
        e.setDroppedExp(0);
        abilities.onDeath(e.getEntity(), lv);
        if (lv.minion) return;          // 召喚出的小怪不給獎勵
        e.getDrops().addAll(abilities.vanillaDrops(lv));
        Location at = e.getEntity().getLocation();
        // 貢獻者：金幣依傷害占比、各乘自己的詛咒倍率，直接進帳號；魔法石掉地上共用，數量看貢獻者中詛咒最高的人。
        double total = 0;
        int maxCurse = 0;
        double loot = 0;
        for (var en : lv.dealt.entrySet()) {
            total += en.getValue();
            Player pl = Bukkit.getPlayer(en.getKey());
            PlayerData pd = pl == null ? null : plugin.data().get(pl);
            if (pd != null) { maxCurse = Math.max(maxCurse, pd.curseSel()); loot = Math.max(loot, pd.beltLoot); }
        }
        int[] dr = rollDrops(lv.def.tier(), lv.factor * (FAR.contains(lv.def.id()) ? FAR_BUDGET : 1.0), maxCurse);
        if (com.magicsurvival.world.Zones.elementAt(at) != null) {          // 元素生態域：金幣與魔法石 +25%
            for (int k = 0; k < 4; k++) dr[k] = stochastic(dr[k] * ZONE_REWARD);
        }
        if (plugin.landmarks() != null) {
            for (UUID u : lv.dealt.keySet()) {
                Player pl = Bukkit.getPlayer(u);
                if (pl != null) plugin.landmarks().onWildKill(pl, at);
            }
        }
        if (total > 0) {
            for (var en : lv.dealt.entrySet()) {
                Player pl = Bukkit.getPlayer(en.getKey());
                PlayerData pd = pl == null ? null : plugin.data().get(pl);
                if (pd == null) continue;
                long g = Math.round(dr[0] * (en.getValue() / total) * curseGold(pd.curseSel()) * (1 + pd.beltLoot));
                if (g <= 0) continue;
                pd.gold += g;
                plugin.stats().flash(pl, Component.text("+" + g + " 金幣", NamedTextColor.GOLD), 2);
            }
        }
        dropItem(at, "low", lootRound(dr[1], loot));
        dropItem(at, "mid", lootRound(dr[2], loot));
        dropItem(at, "high", lootRound(dr[3], loot));
        ItemStack stoneDrop = plugin.armor().rollStoneDrop(lv.def.tier());
        if (stoneDrop == null && lv.def.id().equals("lost_dwarf")) stoneDrop = plugin.armor().rollStoneDrop(lv.def.tier());     // 矮人礦工：工藝石掉率較高
        if (stoneDrop != null) at.getWorld().dropItemNaturally(at, stoneDrop);
    }

    /** 元素生態域裡的金幣、魔法石倍率（設計書【定稿】+25%）。 */
    public static final double ZONE_REWARD = 1.25;

    /** 魔法石價值（以低階石為單位）。全伺服器唯一的換算率：低 1、中 10、高 50。 */
    public static final double VALUE_LOW = 1, VALUE_MID = 10, VALUE_HIGH = 50;

    /** 每隻的預算（等值低階石，距離倍率 ×1 時）。調這裡就全局重算。 */
    private double budget(Tier t) {
        String k = "wild.budget." + t.name().toLowerCase();
        return plugin.getConfig().getDouble(k, switch (t) { case WHITE -> 0.22; case BLUE -> 1.15; case RARE -> 7.0; });
    }

    /** 預算分配比例 {低, 中, 高}。 */
    private double[] shares(Tier t) {
        return switch (t) {
            case WHITE -> new double[]{1.0, 0.0, 0.0};
            case BLUE -> new double[]{0.5, 0.5, 0.0};
            case RARE -> new double[]{0.30, 0.55, 0.15};
        };
    }

    private double goldBase(Tier t) {
        String k = "wild.gold." + t.name().toLowerCase();
        return plugin.getConfig().getDouble(k, switch (t) { case WHITE -> 2.0; case BLUE -> 4.5; case RARE -> 14.0; });
    }

    /** 期望值 e 轉成整數：整數部分保證給，小數部分用機率補。 */
    private int stochastic(double e) {
        int n = (int) Math.floor(e);
        if (rng.nextDouble() < e - n) n++;
        return n;
    }

    /** 一次擊殺的掉落：{金幣, 低階石, 中階石, 高階石}。實際掉落與 /ms wildstat 共用這一份。 */
    private int[] rollDrops(Tier t, double f) { return rollDrops(t, f, 0); }

    private int[] rollDrops(Tier t, double f, int curse) {
        double b = budget(t) * f * curseStone(curse);
        double[] sh = shares(t).clone();
        if (curse < PlayerData.CURSE_HIGH_STONE && sh[2] > 0) { sh[1] += sh[2]; sh[2] = 0; }      // 高階魔法石要詛咒 23 級以上才會掉
        int gold = Math.max(1, stochastic(goldBase(t) * f * (0.6 + rng.nextDouble() * 0.8)));
        return new int[]{gold, stochastic(b * sh[0] / VALUE_LOW), stochastic(b * sh[1] / VALUE_MID), stochastic(b * sh[2] / VALUE_HIGH)};
    }

    /** 模擬統計：在離出生點 dist 格處，各階生成比例與每隻的平均掉落。 */
    public java.util.List<String> report(double dist) {
        int n = 20000;
        double f = Math.min(3.0, 1.0 + dist / 600.0);
        int[] cnt = new int[3];
        for (int i = 0; i < n; i++) cnt[rollTier(dist).ordinal()]++;
        java.util.List<String> out = new java.util.ArrayList<>();
        out.add(String.format("距離 %.0f 格（倍率 ×%.2f）　生成比例：白 %.1f%%　藍 %.1f%%　稀有 %.1f%%",
                dist, f, cnt[0] * 100.0 / n, cnt[1] * 100.0 / n, cnt[2] * 100.0 / n));
        String[] nm = {"白怪", "藍怪", "稀有怪"};
        for (Tier t : Tier.values()) {
            double[] sum = new double[4];
            for (int i = 0; i < n; i++) {
                int[] d = rollDrops(t, f);
                for (int k = 0; k < 4; k++) sum[k] += d[k];
            }
            out.add(String.format("%s 每隻平均：金幣 %.1f　低階石 %.2f　中階石 %.2f　高階石 %.3f", nm[t.ordinal()],
                    sum[0] / n, sum[1] / n, sum[2] / n, sum[3] / n));
        }
        double mix = 0, mixLow = 0;
        for (Tier t : Tier.values()) {
            double w = cnt[t.ordinal()] / (double) n;
            double g = 0, l = 0;
            for (int i = 0; i < 4000; i++) { int[] d = rollDrops(t, f); g += d[0]; l += d[1]; }
            mix += w * g / 4000;
            mixLow += w * l / 4000;
        }
        double eq = 0;
        for (Tier t : Tier.values()) eq += cnt[t.ordinal()] / (double) n * budget(t) * f;
        out.add(String.format("綜合每殺 100 隻：金幣約 %.0f　低階石約 %.0f　等值低階石約 %.0f", mix * 100, mixLow * 100, eq * 100));
        out.add(String.format("若每分鐘殺 5 隻：每小時約 %.0f 等值低階石（1 中階＝10、1 高階＝50）", eq * 300));
        return out;
    }

    /** 撿起掉落的金幣與魔法石：直接進帳號，不佔背包格。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        ItemStack st = e.getItem().getItemStack();
        if (!st.hasItemMeta()) return;
        String kind = st.getItemMeta().getPersistentDataContainer().get(dropKey, PersistentDataType.STRING);
        if (kind == null) return;
        e.setCancelled(true);
        PlayerData d = plugin.data().get(p);
        if (d == null || d.spirit || plugin.death().isDowned(p)) return;
        int n = st.getAmount();
        e.getItem().remove();
        String label;
        switch (kind) {
            case "gold" -> { d.gold += n; label = "金幣"; }
            case "low" -> { d.stoneLow += n; label = "初階魔法石"; }
            case "mid" -> { d.stoneMid += n; label = "中階魔法石"; }
            default -> { d.stoneHigh += n; label = "高階魔法石"; }
        }
        plugin.stats().flash(p, Component.text("+" + n + " " + label, kind.equals("gold") ? NamedTextColor.GOLD : NamedTextColor.AQUA), 2);
        p.playSound(p.getLocation(), Sound.ENTITY_ITEM_PICKUP, 0.5f, kind.equals("gold") ? 1.6f : 1.2f);
    }

    /** 管理指令：清掉所有野外魔物。 */
    public int clearAll() {
        int n = 0;
        for (UUID id : new java.util.ArrayList<>(live.keySet())) {
            Entity e = Bukkit.getEntity(id);
            if (e != null) { e.remove(); n++; }
        }
        live.clear();
        return n;
    }
}
