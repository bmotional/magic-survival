package com.magicsurvival.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * 傳奇腰帶（設計書第四部分，12/12 決定「照這版先上」）。
 * 每條的效果、副作用固定，只有浮動數字在範圍內隨機；神聖石重擲全部浮動數字。
 */
public final class Belts {
    private Belts() {}

    /** 浮動數字：顯示用的縮放（×100＝百分比）、小數位數。 */
    public record Range(double lo, double hi, double shown, int dec) {
        public double roll(Random rng) {
            double v = lo + rng.nextDouble() * (hi - lo);
            double f = Math.pow(10, dec) * shown;
            return Math.round(v * f) / f;
        }
        public String show(double v) { return dec == 0 ? String.valueOf(Math.round(v * shown)) : String.format("%." + dec + "f", v * shown); }
        public String span() { return show(lo) + "～" + show(hi); }
    }

    /**
     * id、名稱、浮動數字、效果行（%1、%2 換成數字與範圍）、副作用行、
     * 首領來源（元素集合，空＝不限；最低階級 0 白 1 藍 2 紅 3 金，-1＝只限金）、副本最低難度、副本元素限制、權重。
     */
    public record Def(String id, String name, List<Range> ranges, List<String> lines, List<String> sides,
                      Set<String> bossEl, int bossMinTier, boolean bossOnlyTop, int dungeonMin, String dungeonEl, double weight) {}

    private static Range pct(double lo, double hi) { return new Range(lo, hi, 100, 0); }

    public static final List<Def> ALL = List.of(
            new Def("jotunn", "約頓之腰", List.of(new Range(40, 60, 1, 0)),
                    List.of("最大生命 +%1", "元素抗性上限 75% → 80%"), List.of("移動速度 −10%"),
                    Set.of("ice", "earth"), 0, false, 2, null, 1),
            new Def("shieldmaiden", "盾女之誓", List.of(pct(0.30, 0.45)),
                    List.of("單次受到超過最大生命 20% 的傷害時，超出的部分 −%1%"), List.of("所有生命回復 −40%"),
                    Set.of(), 2, false, 2, null, 1),
            new Def("yggdrasil", "世界樹根帶", List.of(new Range(0.02, 0.03, 100, 1), pct(0.10, 0.15)),
                    List.of("站著不動 1 秒後：每秒回復 %1% 最大生命", "　　並且受到的傷害 −%2%"), List.of("移動、被擊退或用位移技能就中斷，要重新站 1 秒"),
                    Set.of("poison", "earth"), 0, false, 1, null, 1),
            new Def("sleipnir", "斯雷普尼爾韁帶", List.of(pct(0.15, 0.25)),
                    List.of("移動速度 +%1%", "脫離戰鬥 3 秒後再 +15%"), List.of("受到的緩速時間 +30%"),
                    Set.of("lightning"), 0, false, 0, null, 1),
            new Def("hermes", "赫爾墨斯翼帶", List.of(new Range(4.0, 6.0, 1, 1)),
                    List.of("在空中可以再跳一次（朝面向方向衝刺），冷卻 %1 秒", "這次落地不受摔落傷害"), List.of("最大生命 −10%"),
                    Set.of(), 1, false, 1, null, 1),
            new Def("stormwalker", "暴風行者腰帶", List.of(pct(0.30, 0.45)),
                    List.of("施放技能後 2 秒內，移動速度 +%1%"), List.of("平 A 間隔 +15%"),
                    Set.of("lightning", "fire"), 0, false, 0, null, 1),
            new Def("berserker", "狂戰士之帶", List.of(pct(0.30, 0.50)),
                    List.of("生命低於 50% 時，通用增傷 +%1%"), List.of("受到的傷害 +15%", "每秒生命回復詞綴無效"),
                    Set.of(), 2, false, 2, null, 1),
            new Def("surtr", "蘇爾特爾焚身帶", List.of(pct(0.40, 0.60)),
                    List.of("法術傷害 +%1%（元素增傷區）"), List.of("戰鬥中每秒失去 1% 最大生命（不低於 10%）"),
                    Set.of("fire"), 0, false, 1, "fire", 1),
            new Def("odin", "奧丁獨眼帶", List.of(pct(0.15, 0.25)),
                    List.of("冷卻縮減 +%1%", "冷卻縮減上限 60% → 70%"), List.of("最大生命 −25%"),
                    Set.of(), 3, false, 3, null, 1),
            new Def("fafnir", "法夫納黃金帶", List.of(pct(0.25, 0.40)),
                    List.of("野外怪物的金幣與魔法石掉落 +%1%"), List.of("受到野外怪物的傷害 +25%"),
                    Set.of(), 0, false, 0, null, 0.5));

    public static Def get(String id) {
        for (Def d : ALL) if (d.id().equals(id)) return d;
        return null;
    }

    public static double[] roll(Def d, Random rng) {
        double[] v = new double[d.ranges().size()];
        for (int i = 0; i < v.length; i++) v[i] = d.ranges().get(i).roll(rng);
        return v;
    }

    /** 說明欄：每個效果一行，浮動數字後面標範圍。 */
    public static List<String> effectLines(Def d, double[] v) {
        List<String> out = new ArrayList<>();
        for (String line : d.lines()) {
            String s = line;
            for (int i = 0; i < d.ranges().size(); i++) {
                Range r = d.ranges().get(i);
                double val = i < v.length ? v[i] : r.lo();
                s = s.replace("%" + (i + 1), r.show(val) + "（" + r.span() + "）");
            }
            out.add(s);
        }
        return out;
    }

    private static int tierIndex(String t) { return BossRegistry.TIERS.indexOf(t); }

    /** 首領戰能掉的腰帶。 */
    public static List<Def> fromBoss(String bossId) {
        String el = Elements.ofBoss(bossId);
        var b = BossRegistry.find(bossId);
        int tier = b == null ? 0 : Math.max(0, tierIndex(b.tier()));
        List<Def> out = new ArrayList<>();
        for (Def d : ALL) {
            if (!d.bossEl().isEmpty() && !d.bossEl().contains(el)) continue;
            if (tier < d.bossMinTier()) continue;
            out.add(d);
        }
        return out;
    }

    /** 一般副本能掉的腰帶（難度 0 簡單～3 夢魘，元素＝副本的元素）。 */
    public static List<Def> fromDungeon(int difficulty, String el) {
        List<Def> out = new ArrayList<>();
        for (Def d : ALL) {
            if (difficulty < d.dungeonMin()) continue;
            if (d.dungeonEl() != null && !d.dungeonEl().equals(el)) continue;
            out.add(d);
        }
        return out;
    }

    public static Def pick(List<Def> pool, Random rng) {
        double total = 0;
        for (Def d : pool) total += d.weight();
        if (total <= 0) return null;
        double r = rng.nextDouble() * total;
        for (Def d : pool) {
            r -= d.weight();
            if (r <= 0) return d;
        }
        return pool.get(pool.size() - 1);
    }

    /** 每人掉一條的機率（設計書草稿）。 */
    public static final double[] BOSS_CHANCE = {0.04, 0.08, 0.15, 0.25};
    public static final double[] DUNGEON_CHANCE = {0.02, 0.04, 0.08, 0.12};
}
