package com.magicsurvival.core;

import org.bukkit.Material;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 天賦表（測試用暫定）：4 類 12 種，每種上限 6 級，每級 1 點修為。 */
public final class Talents {
    public static final int MAX_LEVEL = 6;

    public record Def(String id, String name, String category, String perLevel, Material icon) {}

    public static final List<String> CATEGORIES = List.of("技能冷卻", "技能範圍", "機動性", "技能傷害", "防禦面", "魔力");
    private static final Map<String, Def> ALL = new LinkedHashMap<>();

    static {
        add("spell_mastery", "法術精通", "技能傷害", "平 A 基礎傷害 +0.5", Material.ENCHANTED_BOOK);
        add("element_boost", "元素強化", "技能傷害", "當前元素傷害 +25%", Material.BLAZE_POWDER);
        add("crit_rate", "暴擊率", "技能傷害", "暴擊機率 +15%", Material.GOLD_NUGGET);
        add("crit_damage", "暴擊傷害", "技能傷害", "暴擊傷害 +50%", Material.REDSTONE);
        add("vitality", "體魄", "防禦面", "最大生命 +10", Material.APPLE);
        add("guard", "護體", "防禦面", "受到傷害 -10%（最低剩 20%）", Material.SHIELD);
        add("cooldown", "冷卻縮減", "技能冷卻", "技能冷卻 -10%（總上限 60%）", Material.CLOCK);
        add("mana_cap", "魔力容量", "魔力", "最大魔力 +50", Material.LAPIS_LAZULI);
        add("mana_regen", "魔力回復", "魔力", "魔力回復 +1／秒", Material.AMETHYST_SHARD);
        add("mana_save", "魔力節省", "魔力", "技能消耗 -10%（最低剩 40%）", Material.GLOW_INK_SAC);
        add("range", "技能範圍", "技能範圍", "技能範圍 +1 格（總上限 +6 格）", Material.SPYGLASS);
        add("move_speed", "移動速度", "機動性", "移動速度 +8%", Material.LEATHER_BOOTS);
    }

    /** 前置條件（草稿）：id → {父天賦, 父天賦需要的等級}。只在同一分類內鏈狀解鎖。 */
    private static final Map<String, Object[]> PREREQ = new LinkedHashMap<>();

    static {
        PREREQ.put("element_boost", new Object[]{"spell_mastery", 3});
        PREREQ.put("crit_rate", new Object[]{"element_boost", 3});
        PREREQ.put("crit_damage", new Object[]{"crit_rate", 3});
        PREREQ.put("guard", new Object[]{"vitality", 3});
        PREREQ.put("mana_regen", new Object[]{"mana_cap", 3});
        PREREQ.put("mana_save", new Object[]{"mana_regen", 3});
    }

    /** 沒有前置條件回傳 null；否則 {父天賦 id, 需要等級}。 */
    public static Object[] prereq(String id) {
        return PREREQ.get(id);
    }

    /** 以此天賦為前置條件的天賦清單。 */
    public static List<String> dependents(String id) {
        List<String> out = new java.util.ArrayList<>();
        for (var e : PREREQ.entrySet()) if (e.getValue()[0].equals(id)) out.add(e.getKey());
        return out;
    }

    private Talents() {}

    private static void add(String id, String name, String cat, String per, Material icon) {
        ALL.put(id, new Def(id, name, cat, per, icon));
    }

    public static Def get(String id) {
        return ALL.get(id);
    }

    public static List<Def> all() {
        return List.copyOf(ALL.values());
    }

    public static List<Def> inCategory(String cat) {
        return ALL.values().stream().filter(d -> d.category().equals(cat)).toList();
    }
}
