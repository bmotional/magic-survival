package com.magicsurvival.core;

import net.kyori.adventure.text.format.NamedTextColor;

import java.util.List;
import java.util.Map;

/**
 * 元素與相剋規則（設計書【定稿】：相剋是雙向的）。
 * 火與冰、風暴（風＋雷）與地（地、岩、沙、木）互相克制，雙方對彼此的傷害都提高（暫訂 +25%）；毒、召喚中立。
 * 攻擊端看「技能本身的元素」，受擊端看「玩家的主修元素」。
 */
public final class Elements {
    /** 全部元素。 */
    public static final List<String> ALL = List.of("fire", "ice", "lightning", "earth", "poison", "summon");
    /** 目前做出來、玩家可以當主修的元素。 */
    public static final List<String> PLAYABLE = List.of("fire", "ice", "lightning", "earth", "poison", "summon");
    /** 互相克制的配對。 */
    private static final Map<String, String> OPPOSE = Map.of("fire", "ice", "ice", "fire", "lightning", "earth", "earth", "lightning");

    /** 互剋的雙方，對彼此的傷害倍率（暫定）。 */
    public static final double OPPOSED = 1.25;
    /** 主修元素相同的寶石魔力消耗。 */
    public static final double MANA_SAME = 0.90;
    /** 跨元素寶石的魔力消耗。 */
    public static final double MANA_CROSS = 1.10;

    private Elements() {}

    /** 首領的元素（暫定）：巨魔＝冰（北歐霜巨人系），彌諾陶洛斯＝地。 */
    public static String ofBoss(String bossId) {
        return switch (bossId == null ? "" : bossId) {
            case "troll" -> "ice";
            case "minotaur" -> "earth";
            case "harpy", "valkyrie" -> "lightning";
            case "satyr" -> "poison";
            case "draugr", "sphinx" -> "earth";
            case "centaur" -> "fire";
            case "frost_giant" -> "ice";
            case "medusa" -> "earth";
            case "hydra" -> "poison";
            case "cerberus", "ares" -> "fire";
            case "hel" -> "summon";
            case "fenrir" -> "ice";
            case "cacus" -> "fire";
            case "arachne", "nidhogg" -> "poison";
            case "skadi" -> "ice";
            case "siren", "jormungandr" -> "lightning";
            case "typhon" -> "earth";
            default -> "";
        };
    }

    public static String name(String el) {
        return switch (el == null ? "" : el) {
            case "fire" -> "火";
            case "ice" -> "冰";
            case "lightning" -> "風暴";
            case "earth" -> "地面";
            case "poison" -> "毒";
            case "summon" -> "召喚";
            default -> "無";
        };
    }

    public static NamedTextColor color(String el) {
        return switch (el == null ? "" : el) {
            case "fire" -> NamedTextColor.GOLD;
            case "ice" -> NamedTextColor.AQUA;
            case "lightning" -> NamedTextColor.YELLOW;
            case "earth" -> NamedTextColor.GRAY;
            case "poison" -> NamedTextColor.DARK_GREEN;
            case "summon" -> NamedTextColor.LIGHT_PURPLE;
            default -> NamedTextColor.WHITE;
        };
    }

    /** a 和 b 是互相克制的一對嗎？（雙向，所以順序不重要。） */
    public static boolean opposed(String a, String b) {
        return a != null && b != null && b.equals(OPPOSE.get(a));
    }

    /** 技能（元素 skillEl）打向目標（元素 targetEl）的傷害倍率；目標沒有元素就是 1。 */
    public static double attack(String skillEl, String targetEl) {
        return opposed(skillEl, targetEl) ? OPPOSED : 1.0;
    }

    /** 首領（元素 bossEl）打到玩家（主修 playerEl）的傷害倍率：互剋時雙方對彼此都加成。 */
    /** 傷害類型（給抗性用）：火、冰、雷（風暴的電）、毒各有抗性；風、地、召喚、無屬性都算物理。 */
    public static String damageType(String el) {
        return switch (el == null ? "" : el) {
            case "fire", "ice", "lightning", "poison" -> el;
            default -> "physical";
        };
    }

    public static double incoming(String bossEl, String playerEl) {
        return opposed(bossEl, playerEl) ? OPPOSED : 1.0;
    }

    /** 寶石元素與主修元素的魔力倍率。還沒選主修時不加不減。 */
    public static double manaMult(String main, String skillEl) {
        if (main == null || main.isEmpty()) return 1.0;
        return main.equals(skillEl) ? MANA_SAME : MANA_CROSS;
    }
}
