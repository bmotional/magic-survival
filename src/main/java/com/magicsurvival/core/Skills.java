package com.magicsurvival.core;

import org.bukkit.Material;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** windup＝施放前搖（秒）；cd＝冷卻（秒，0＝無冷卻，只限大招與位移）。
 * 技能表（測試版只有火系 6 個）。數值依設計書【暫定】火系基礎係數草案。 */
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
