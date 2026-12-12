package com.magicsurvival.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * 詞綴庫（設計書「預設詞綴庫」，12/12 決定先照這版上線測試）。
 * 部位編號：0 頭、1 胸、2 腿、3 鞋、4 手套、5 項鍊。每種詞綴一個群組（同一件不重複）。
 * 階級 T1～T5：基礎權重 2／8／20／30／40；系列上限 學徒 T3、行者 T2、賢者 T1；
 * 數值＝T1 滿值 × 區間百分比（T1 80～100、T2 60～80、T3 42～60、T4 26～42、T5 12～26）。
 */
public final class Affixes {
    private Affixes() {}

    public static final int HEAD = 1, CHEST = 2, LEGS = 4, BOOTS = 8, GLOVES = 16, NECK = 32;
    public static final int ARMOR = HEAD | CHEST | LEGS | BOOTS;
    public static final String[] PART_IDS = {"head", "chest", "legs", "boots", "gloves", "neck"};

    /** 顯示方式：INT 整數、PCT 百分比（小數一位）、DEC 小數兩位、DEC1 小數一位、HPPCT 最大生命百分比（小數兩位）。 */
    public enum Fmt { INT, PCT, DEC, DEC1, HPPCT }

    public record Def(String id, String name, boolean prefix, double t1, Fmt fmt, int parts) {}

    public static final List<Def> ALL = List.of(
            new Def("life", "最大生命", true, 40, Fmt.INT, ARMOR),
            new Def("dr", "減傷比例", true, 0.03, Fmt.PCT, ARMOR),
            new Def("mana", "最大魔力", true, 60, Fmt.INT, ARMOR),
            new Def("spell", "法術傷害", true, 0.15, Fmt.PCT, ARMOR),
            new Def("summon", "召喚物傷害", true, 0.15, Fmt.PCT, ARMOR),
            new Def("move", "移動速度", true, 0.35, Fmt.PCT, BOOTS),
            new Def("flat", "基礎點傷", true, 1.0, Fmt.DEC, GLOVES | NECK),
            new Def("res_elem", "元素抗性", false, 0.25, Fmt.PCT, ARMOR),
            new Def("res_phys", "物理抗性", false, 0.25, Fmt.PCT, ARMOR),
            new Def("res_poison", "毒抗性", false, 0.25, Fmt.PCT, ARMOR),
            new Def("cast", "施法速度", false, 0.10, Fmt.PCT, ARMOR),
            new Def("mregen", "每秒魔力回復", false, 1.5, Fmt.DEC1, ARMOR),
            new Def("hregen", "每秒生命回復", false, 0.006, Fmt.HPPCT, ARMOR),
            new Def("cdr", "冷卻速度", false, 0.10, Fmt.PCT, ARMOR));

    public static final int[] TIER_WEIGHT = {0, 2, 8, 20, 30, 40};
    public static final double[] BAND_LO = {0, 0.80, 0.60, 0.42, 0.26, 0.12};
    public static final double[] BAND_HI = {0, 1.00, 0.80, 0.60, 0.42, 0.26};
    /** 系列（0 學徒、1 行者、2 賢者）能抽到的最高階級。 */
    public static final int[] SERIES_BEST = {3, 2, 1};

    public static Def get(String id) {
        for (Def d : ALL) if (d.id().equals(id)) return d;
        return null;
    }

    public static int partBit(int part) { return 1 << part; }

    /** 一件裝備上的一條詞綴。fractured＝破裂（永久鎖定）。 */
    public record Roll(String id, int tier, double value, boolean fractured) {
        public Def def() { return get(id); }
        public String encode() { return id + ":" + tier + ":" + value + ":" + (fractured ? 1 : 0); }
        public Roll fracture() { return new Roll(id, tier, value, true); }
    }

    public static List<Roll> decode(String s) {
        List<Roll> out = new ArrayList<>();
        if (s == null || s.isEmpty()) return out;
        for (String e : s.split(";")) {
            String[] a = e.split(":");
            if (a.length < 3 || get(a[0]) == null) continue;
            try {
                out.add(new Roll(a[0], Integer.parseInt(a[1]), Double.parseDouble(a[2]), a.length > 3 && a[3].equals("1")));
            } catch (NumberFormatException ignored) { }
        }
        return out;
    }

    public static String encode(List<Roll> rolls) {
        StringBuilder sb = new StringBuilder();
        for (Roll r : rolls) {
            if (sb.length() > 0) sb.append(';');
            sb.append(r.encode());
        }
        return sb.toString();
    }

    /** 依系列抽階級（只看系列允許的範圍，權重重新正規化）。 */
    public static int rollTier(int series, Random rng) {
        int best = SERIES_BEST[Math.max(0, Math.min(2, series))];
        int total = 0;
        for (int t = best; t <= 5; t++) total += TIER_WEIGHT[t];
        int r = rng.nextInt(total);
        for (int t = best; t <= 5; t++) {
            r -= TIER_WEIGHT[t];
            if (r < 0) return t;
        }
        return 5;
    }

    /** 在階級區間內隨機一個數值，並照顯示精度取整，讓顯示的數字就是實際效果。 */
    public static double rollValue(Def d, int tier, Random rng) {
        double frac = BAND_LO[tier] + rng.nextDouble() * (BAND_HI[tier] - BAND_LO[tier]);
        return round(d, d.t1() * frac);
    }

    public static double round(Def d, double v) {
        return switch (d.fmt()) {
            case INT -> Math.max(1, Math.round(v));
            case PCT -> Math.max(0.001, Math.round(v * 1000) / 1000.0);
            case DEC -> Math.max(0.01, Math.round(v * 100) / 100.0);
            case DEC1 -> Math.max(0.1, Math.round(v * 10) / 10.0);
            case HPPCT -> Math.max(0.0001, Math.round(v * 10000) / 10000.0);
        };
    }

    public static String format(Def d, double v) {
        return switch (d.fmt()) {
            case INT -> d.name() + " +" + (long) Math.round(v);
            case PCT -> d.name() + " +" + trim(v * 100) + "%";
            case DEC -> d.name() + " +" + String.format("%.2f", v);
            case DEC1 -> d.name() + " +" + String.format("%.1f", v);
            case HPPCT -> d.name() + " +" + String.format("%.2f", v * 100) + "% 最大生命";
        };
    }

    /** 這條詞綴在這個階級的數值範圍文字。 */
    public static String range(Def d, int tier) {
        double lo = d.t1() * BAND_LO[tier], hi = d.t1() * BAND_HI[tier];
        return switch (d.fmt()) {
            case INT -> Math.round(lo) + "～" + Math.round(hi);
            case PCT -> trim(lo * 100) + "～" + trim(hi * 100) + "%";
            case DEC -> String.format("%.2f～%.2f", lo, hi);
            case DEC1 -> String.format("%.1f～%.1f", lo, hi);
            case HPPCT -> String.format("%.2f～%.2f%%", lo * 100, hi * 100);
        };
    }

    private static String trim(double v) {
        double r = Math.round(v * 10) / 10.0;
        return r == Math.floor(r) ? String.valueOf((long) r) : String.valueOf(r);
    }

    /** 這個部位、這一側還能加的詞綴（排除已出現的群組）。 */
    public static List<Def> candidates(int part, boolean prefix, List<Roll> have) {
        List<Def> out = new ArrayList<>();
        for (Def d : ALL) {
            if (d.prefix() != prefix || (d.parts() & partBit(part)) == 0) continue;
            boolean dup = false;
            for (Roll r : have) if (r.id().equals(d.id())) { dup = true; break; }
            if (!dup) out.add(d);
        }
        return out;
    }

    public static int count(List<Roll> have, boolean prefix) {
        int n = 0;
        for (Roll r : have) if (r.def() != null && r.def().prefix() == prefix) n++;
        return n;
    }
}
