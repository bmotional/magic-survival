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
