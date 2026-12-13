package com.magicsurvival.core;

import org.bukkit.Material;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** windup＝施放前搖（秒）；cd＝冷卻（秒，0＝無冷卻，只限大招與位移）。
 * 技能表（六種元素）。數值依設計書【暫定】火系基礎係數草案。 */
public final class Skills {
    public static final int MAX_LEVEL = 20;

    /** @param coef 基礎係數（單位：倍），最終 = coef × 等級倍率 */
    public record Def(String id, String name, String element, double cd, double windup, double mana, double coef,
                      String unlockTier, int unlockAmount, Material icon, String desc, String rangeText,
                      java.util.Set<String> tags) {
        public boolean has(String tag) { return tags.contains(tag); }
    }

    private static final Map<String, Def> ALL = new LinkedHashMap<>();

    static {
        add(new Def("ember_pillar", "烈焰火柱", "fire", 0, 0.4, 6, 2.5, "low", 10, Material.BLAZE_ROD,
                "瞄準的地面先出現預警，稍後火焰由下往上轟出，不擊飛。", "半徑 2.5 格", java.util.Set.of("area", "fire", "spell")));
        add(new Def("blast", "爆焰", "fire", 0, 0.5, 8, 3.4, "low", 20, Material.TNT,
                "以自己為中心的爆炸，輕微擊退，不破壞方塊。", "半徑 4 格", java.util.Set.of("area", "fire", "spell")));
        add(new Def("meteor", "隕石", "fire", 8, 0.7, 25, 12.0, "high", 3, Material.MAGMA_BLOCK,
                "延遲落下的巨大火球。落點傷害最高，往外遞減到 1/3。", "半徑 5 格", java.util.Set.of("area", "fire", "spell")));
        add(new Def("meteor_shower", "流星雨", "fire", 40, 0.8, 60, 6.0, "high", 10, Material.NETHER_STAR,
                "約 4 秒內落下 12 顆流星，施放期間可自由移動。", "半徑 8 格", java.util.Set.of("area", "fire", "spell")));
        add(new Def("fire_dash", "火焰衝刺", "fire", 4, 0.0, 8, 1.5, "low", 5, Material.FEATHER,
                "向前短距離衝刺，沿途與留下的火焰軌跡造成傷害。", "距離約 7 格", java.util.Set.of("movement", "fire")));
        add(new Def("detonate", "引爆", "fire", 0, 0.3, 10, 2.0, "low", 20, Material.GUNPOWDER,
                "引爆自己點燃的敵人，把剩餘燃燒傷害一次結算並加成 150%。", "半徑 8 格", java.util.Set.of("area", "fire", "spell", "dot")));
        add(new Def("fireball", "火球", "fire", 0, 0.35, 4, 1.8, "low", 5, Material.FIRE_CHARGE,
                "朝準心射出一顆火球，命中時小範圍爆炸。", "爆炸半徑 1.5 格", java.util.Set.of("projectile", "area", "fire", "spell")));
        add(new Def("ice_shard", "冰錐", "ice", 0, 0.3, 4, 2.2, "low", 5, Material.SNOWBALL,
                "朝準心射出一枚冰錐，命中時小範圍冰爆，並讓敵人緩速。", "爆炸半徑 1.5 格", java.util.Set.of("projectile", "area", "ice", "spell")));
        add(new Def("frost_nova", "霜凍新星", "ice", 0, 0.5, 8, 4.2, "low", 20, Material.PACKED_ICE,
                "以自己為中心的冰爆，敵人緩速 3 秒，不擊退。", "半徑 4 格", java.util.Set.of("area", "ice", "spell")));
        add(new Def("lightning_strike", "雷擊", "lightning", 0, 0.3, 5, 2.4, "low", 5, Material.LIGHTNING_ROD,
                "瞄準處落下一道閃電，單體高傷害。", "射程 30 格", java.util.Set.of("spell", "lightning")));
        add(new Def("chain_lightning", "連鎖閃電", "lightning", 0, 0.35, 9, 3.0, "low", 20, Material.COPPER_INGOT,
                "命中準心前的敵人後，再跳向附近最多 3 個敵人，每跳傷害遞減。", "跳躍 3 次", java.util.Set.of("spell", "lightning", "chain")));
        add(new Def("wind_step", "風之步", "lightning", 3, 0.0, 10, 0, "low", 10, Material.PHANTOM_MEMBRANE,
                "向前方瞬間衝刺 8 格（遇牆會停），衝刺的瞬間短暫無敵。這是所有元素中最強的純位移。", "距離 8 格", java.util.Set.of("movement", "lightning")));
        add(new Def("hurricane", "颶風", "lightning", 10, 0.6, 22, 9.0, "mid", 5, Material.WIND_CHARGE,
                "瞄準處捲起 3 秒颶風，把範圍內的敵人吸向中心並持續傷害。", "半徑 4.5 格", java.util.Set.of("area", "lightning", "spell")));
        add(new Def("wind_blessing", "風之祝福", "lightning", 0, 0, 0, 0, "low", 15, Material.FEATHER,
                "光環：保留 20% 魔力，施法速度 +10%（1 級）到 +30%（20 級），移動速度 +5% 到 +15%。", "保留 20% 魔力", java.util.Set.of("aura", "lightning")));
        add(new Def("granite_shield", "花崗岩護盾", "earth", 0, 0, 0, 0, "low", 10, Material.GRANITE,
                "光環：保留 20% 魔力，受到的傷害降低 10%（1 級）到 30%（20 級）。左鍵寶石開關；倒地、死亡後自動暫停，復活後恢復。", "保留 20% 魔力", java.util.Set.of("aura", "earth")));
        add(new Def("rock_shot", "碎石彈", "earth", 0, 0.35, 4, 2.6, "low", 5, Material.COBBLESTONE,
                "朝準心射出一塊岩石，單體高傷害並擊退。", "單體", java.util.Set.of("projectile", "earth", "spell")));
        add(new Def("earth_spike", "地刺", "earth", 0, 0.5, 8, 3.6, "low", 20, Material.POINTED_DRIPSTONE,
                "瞄準處的地面升起石刺，範圍傷害並定身 1.5 秒。", "半徑 2.5 格", java.util.Set.of("area", "earth", "spell")));
        add(new Def("sandstorm", "沙塵暴", "earth", 8, 0.7, 20, 8.4, "mid", 5, Material.SAND,
                "原地捲起 3 秒的沙塵暴，持續傷害，並讓敵人「模糊」（攻擊玩家的傷害降低 40%）。", "半徑 4.5 格", java.util.Set.of("area", "earth", "spell")));
        add(new Def("blizzard", "暴風雪", "ice", 8, 0.7, 20, 9.8, "mid", 5, Material.BLUE_ICE,
                "在瞄準處降下 3 秒的暴風雪，持續傷害並讓敵人緩速。", "半徑 4 格", java.util.Set.of("area", "ice", "spell")));
    }

    static {
        // ---- 第三批：六種元素全開（2026-12-13【草稿】，數值暫定，等實測調整） ----
        add(new Def("frost_glide", "冰霜滑行", "ice", 5, 0.0, 8, 1.2, "low", 10, Material.ICE,
                "向前滑行 5 格，身後留下 3 秒的冰霜路徑，踩到的敵人受傷並緩速。", "距離 5 格", java.util.Set.of("movement", "ice")));
        add(new Def("ice_prison", "冰牢", "ice", 8, 0.5, 12, 2.0, "mid", 5, Material.LIGHT_BLUE_STAINED_GLASS,
                "瞄準處冰封一圈，傷害並凍結敵人 1.5 秒（首領凍得比較短，解凍後 3 秒內不會再被凍住）。", "半徑 2.5 格", java.util.Set.of("area", "ice", "spell")));
        add(new Def("frost_aura", "寒霜光環", "ice", 0, 0, 0, 0, "low", 15, Material.SNOW_BLOCK,
                "光環：保留 20% 魔力，身邊 4 格內的敵人持續緩速；你對緩速中的敵人傷害 +5%（1 級）到 +15%（20 級）。", "保留 20% 魔力", java.util.Set.of("aura", "ice")));
        add(new Def("thunderstorm", "雷暴", "lightning", 40, 0.8, 55, 3.0, "high", 10, Material.TRIDENT,
                "約 6 秒內在身邊隨機落下 15 道閃電，每道都有範圍傷害，施放期間可自由移動。", "身邊 8 格", java.util.Set.of("area", "lightning", "spell")));
        add(new Def("earth_charge", "大地衝鋒", "earth", 7, 0.0, 10, 2.0, "low", 10, Material.MUD_BRICKS,
                "向前衝鋒 4 格，撞開路上的敵人並造成傷害；衝鋒時與衝完後 1 秒受到的傷害減半。", "距離 4 格", java.util.Set.of("movement", "earth")));
        add(new Def("earthquake", "地震", "earth", 0, 0, 0, 1.0, "mid", 5, Material.CRACKED_STONE_BRICKS,
                "光環：保留 25% 魔力，每秒震動一次腳下，傷害身邊 4 格內、站在同一層地面上的敵人（飛在空中的不算）。進主城或要塞安全區自動停，離開再開始。右鍵寶石可設定「只在身邊有敵人時才震」。",
                "身邊 4 格", java.util.Set.of("aura", "area", "spell", "dot", "earth")));
        add(new Def("venom_bolt", "毒液彈", "poison", 0, 0.3, 4, 1.0, "low", 5, Material.SLIME_BALL,
                "朝準心射出一團毒液，命中時小範圍濺開並讓敵人中毒 8 秒（中毒傷害約為命中傷害的 1.6 倍）。", "濺射半徑 1.6 格", java.util.Set.of("projectile", "area", "poison", "spell", "dot")));
        add(new Def("toxic_cloud", "毒雲", "poison", 0, 0.5, 10, 2.5, "low", 20, Material.FERMENTED_SPIDER_EYE,
                "瞄準處留下 8 秒的毒雲，每秒傷害裡面的敵人並讓他們持續中毒。", "半徑 3.6 格", java.util.Set.of("area", "poison", "spell", "dot")));
        add(new Def("corrosion", "腐蝕", "poison", 0, 0.4, 10, 1.0, "low", 20, Material.SPIDER_EYE,
                "瞄準處噴出腐蝕液，傷害並讓敵人 9 秒內受到的傷害 +20%（首領 +10%，不疊加）。", "半徑 3.2 格", java.util.Set.of("area", "poison", "spell")));
        add(new Def("plague", "瘟疫", "poison", 0, 0.3, 12, 0.5, "mid", 5, Material.POISONOUS_POTATO,
                "身邊 8 格內每個中毒的敵人都會爆出毒霧，把中毒傳給它身邊 4 格的敵人（中毒 8 秒），並刷新中毒時間。", "身邊 8 格，傳染 4 格", java.util.Set.of("area", "poison", "spell", "dot")));
        add(new Def("venom_aura", "劇毒光環", "poison", 0, 0, 0, 0, "low", 15, Material.MOSS_BLOCK,
                "光環：保留 20% 魔力，你造成的中毒每秒傷害 +20%（1 級）到 +50%（20 級）。", "保留 20% 魔力", java.util.Set.of("aura", "poison")));
        add(new Def("summon_imp", "召喚小惡魔", "summon", 0, 0.6, 12, 0.6, "low", 5, Material.BLAZE_POWDER,
                "召喚 1 隻小惡魔，跟著你 20 秒，自動朝附近敵人丟火球。最多同時 3 隻，再召喚會換掉最舊的。", "攻擊距離 12 格", java.util.Set.of("summon", "spell")));
        add(new Def("summon_wolf", "召喚霜狼", "summon", 0, 0.6, 15, 0.5, "low", 10, Material.BONE,
                "召喚 1 隻霜狼，跟著你 20 秒，撲咬附近敵人並讓它緩速。最多同時 2 隻。", "近戰", java.util.Set.of("summon", "spell")));
        add(new Def("summon_spider", "召喚毒蛛", "summon", 0, 0.6, 15, 0.4, "low", 10, Material.STRING,
                "召喚 1 隻毒蛛，跟著你 20 秒，咬到的敵人會中毒。最多同時 2 隻。", "近戰", java.util.Set.of("summon", "spell")));
        add(new Def("summon_stormbird", "召喚雷鳥", "summon", 0, 0.6, 18, 0.7, "low", 20, Material.ECHO_SHARD,
                "召喚 1 隻雷鳥，飛在你身邊 20 秒，放出會再跳 2 個敵人的電擊。最多同時 2 隻。", "攻擊距離 10 格", java.util.Set.of("summon", "spell")));
        add(new Def("summon_golem", "召喚石魔像", "summon", 0, 0.8, 25, 0.8, "mid", 5, Material.IRON_BLOCK,
                "召喚 1 隻石魔像，跟著你 20 秒，重拳打敵人，並每 3 秒把附近一般怪物的注意力吸過去（首領不吃）。最多同時 1 隻。", "近戰，嘲諷 6 格", java.util.Set.of("summon", "spell")));
        add(new Def("command", "號令", "summon", 8, 0.0, 10, 0, "low", 10, Material.GOAT_HORN,
                "所有召喚物立刻衝向準心處的敵人，下一次攻擊傷害 ×2，並延長存在時間 5 秒。", "射程 30 格", java.util.Set.of("summon")));
    }

    private Skills() {}

    private static void add(Def d) {
        ALL.put(d.id(), d);
    }

    public static Def get(String id) {
        return ALL.get(id);
    }

    /** 所有技能（商人、管理指令用）。 */
    public static List<Def> everything() {
        return List.copyOf(ALL.values());
    }

    public static List<Def> all(String element) {
        return ALL.values().stream().filter(d -> d.element().equals(element)).toList();
    }

    /** 【草稿】紅、金階首領首殺掉的寶石：該元素隨機一顆高階（大招）寶石；該元素沒有高階寶石就改掉中階。 */
    public static String bossDrop(String element, java.util.Random rng) {
        for (String tier : List.of("high", "mid")) {
            List<Def> pool = ALL.values().stream().filter(d -> d.element().equals(element) && tier.equals(d.unlockTier())).toList();
            if (!pool.isEmpty()) return pool.get(rng.nextInt(pool.size())).id();
        }
        return null;
    }

    /** 等級倍率：1 級 110%，每級 +5%，20 級 205%。 */
    public static double levelMult(int level) {
        return 1.10 + 0.05 * (Math.max(1, level) - 1);
    }

    /** 升到第 level 級（2 到 20）需要的材料階級："low" 或 "mid"。 */
    public static String upgradeTier(int level) {
        return level <= 10 ? "low" : "mid";
    }

    /** 升到第 level 級需要的材料數量：2–10 級＝等級數；11–20 級＝等級減 8。 */
    public static int upgradeAmount(int level) {
        return level <= 10 ? level : level - 8;
    }
}
