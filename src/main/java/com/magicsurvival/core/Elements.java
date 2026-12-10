package com.magicsurvival.core;

import net.kyori.adventure.text.format.NamedTextColor;

import java.util.List;

/**
 * 元素與相剋規則（設計書【草稿】，數值皆為暫定）。
 * 相剋是一個環：火 → 冰 → 風 → 岩 → 雷 → 毒 → 火（箭頭左邊剋右邊）。
 * 攻擊端看「技能本身的元素」，受擊端看「玩家的主修元素」。
 */
public final class Elements {
    /** 相剋環的順序：每個元素剋它後面的那一個。 */
    public static final List<String> RING = List.of("fire", "ice", "wind", "rock", "lightning", "poison");
    /** 目前做出來、玩家可以當主修的元素。 */
    public static final List<String> PLAYABLE = List.of("fire", "ice");

    /** 技能打到被剋制的目標。 */
    public static final double ATTACK_WEAK = 1.25;
    /** 首領的元素剋你的主修元素時，你受到的傷害。 */
    public static final double INCOMING_WEAK = 1.25;
    /** 你的主修元素剋首領的元素時，你受到的傷害。 */
    public static final double INCOMING_RESIST = 0.80;
    /** 主修元素相同的寶石魔力消耗。 */
    public static final double MANA_SAME = 0.90;
    /** 跨元素寶石的魔力消耗。 */
    public static final double MANA_CROSS = 1.10;

    private Elements() {}

    /** 首領的元素（暫定）：巨魔＝冰（北歐霜巨人系），彌諾陶洛斯＝風。 */
    public static String ofBoss(String bossId) {
        return switch (bossId == null ? "" : bossId) {
            case "troll" -> "ice";
            case "minotaur" -> "wind";
            default -> "";
        };
    }

    public static String name(String el) {
        return switch (el == null ? "" : el) {
            case "fire" -> "火";
            case "ice" -> "冰";
            case "wind" -> "風";
            case "rock" -> "岩";
            case "lightning" -> "雷";
            case "poison" -> "毒";
            default -> "無";
        };
    }

    public static NamedTextColor color(String el) {
        return switch (el == null ? "" : el) {
            case "fire" -> NamedTextColor.GOLD;
            case "ice" -> NamedTextColor.AQUA;
            case "wind" -> NamedTextColor.GREEN;
            case "rock" -> NamedTextColor.GRAY;
            case "lightning" -> NamedTextColor.YELLOW;
            case "poison" -> NamedTextColor.DARK_GREEN;
            default -> NamedTextColor.WHITE;
        };
    }

    /** a 剋 b？ */
    public static boolean beats(String a, String b) {
        int i = RING.indexOf(a);
        return i >= 0 && RING.get((i + 1) % RING.size()).equals(b);
    }

    /** 技能（元素 skillEl）打向目標（元素 targetEl）的傷害倍率；目標沒有元素就是 1。 */
    public static double attack(String skillEl, String targetEl) {
        return beats(skillEl, targetEl) ? ATTACK_WEAK : 1.0;
    }

    /** 首領（元素 bossEl）打到玩家（主修 playerEl）的傷害倍率。 */
    public static double incoming(String bossEl, String playerEl) {
        if (beats(bossEl, playerEl)) return INCOMING_WEAK;
        if (beats(playerEl, bossEl)) return INCOMING_RESIST;
        return 1.0;
    }

    /** 寶石元素與主修元素的魔力倍率。還沒選主修時不加不減。 */
    public static double manaMult(String main, String skillEl) {
        if (main == null || main.isEmpty()) return 1.0;
        return main.equals(skillEl) ? MANA_SAME : MANA_CROSS;
    }
}
