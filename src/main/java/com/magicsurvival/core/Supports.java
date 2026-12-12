package com.magicsurvival.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 輔助寶石（買在技能寶石上的附加欄位）。只對帶有對應標籤的技能生效，多個輔助之間一律連乘。
 * 數值全部【暫定】。配方靠首領首殺解鎖（unlockBoss）。
 */
public final class Supports {
    /** needTag 空字串＝任何技能都能用；group 相同的輔助不能同時裝。 */
    public record Def(String id, String name, String desc, String needTag, double mana, double dmg, double area,
                      double castSpeed, int projectiles, String group, String tier, int baseCost, String unlockBoss,
                      boolean enabled) {}

    private static final Map<String, Def> ALL = new LinkedHashMap<>();

    static {
        add(new Def("multi", "多重投射", "多發射 3 個投射物，單發傷害 ×0.80，魔力 ×1.10。", "projectile",
                1.10, 0.80, 1.0, 0, 3, "multi", "low", 8, "troll", true));
        add(new Def("area_up", "範圍擴大", "技能範圍 ×1.30，魔力 ×1.15。", "area",
                1.15, 1.0, 1.30, 0, 0, "", "low", 8, "troll", true));
        add(new Def("fast_cast", "快速施放", "施放速度 +40%，魔力 ×1.10。", "spell",
                1.10, 1.0, 1.0, 0.40, 0, "", "low", 10, "minotaur", true));
        add(new Def("spell_up", "法術傷害提升", "法術傷害 ×1.35，魔力 ×1.20。", "spell",
                1.20, 1.35, 1.0, 0, 0, "", "low", 12, "minotaur", true));
        add(new Def("multi_great", "高階多重投射", "多發射 6 個投射物，單發傷害 ×0.65，魔力 ×1.30。", "projectile",
                1.30, 0.65, 1.0, 0, 6, "multi", "mid", 5, "minotaur", true));
        add(new Def("chain", "連鎖", "連鎖技能多跳 1 個敵人，魔力 ×1.25。", "chain",
                1.25, 1.0, 1.0, 0, 0, "", "mid", 6, "hydra", true));
    }

    private Supports() {}

    private static void add(Def d) { ALL.put(d.id(), d); }

    public static Def get(String id) { return ALL.get(id); }

    /** 寶石上存的輔助格式是「代號@購買價」。 */
    public static String idOf(String entry) {
        int i = entry.indexOf('@');
        return i < 0 ? entry : entry.substring(0, i);
    }

    public static int paidOf(String entry) {
        String[] f = entry.split("@");
        if (f.length < 2) return 0;
        try {
            return Integer.parseInt(f[1]);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    public static List<Def> all() { return List.copyOf(ALL.values()); }

    /** 第三段是 x 代表這個輔助被停用（仍佔欄位，同組互斥的輔助可以來回切換）。 */
    public static boolean isOff(String entry) {
        String[] f = entry.split("@");
        return f.length > 2 && f[2].equals("x");
    }

    public static String entry(String id, int paid, boolean off) {
        return id + "@" + paid + (off ? "@x" : "");
    }

    /** 第 slot（從 0 起算）個輔助的價格：基本價 × (1, 1.5, 2, 3, 4)。 */
    public static int cost(Def d, int slot) {
        double[] f = {1, 1.5, 2, 3, 4};
        return (int) Math.ceil(d.baseCost() * f[Math.min(slot, f.length - 1)]);
    }

    public static boolean fits(Def d, Skills.Def skill) {
        return d.needTag().isEmpty() || skill.has(d.needTag());
    }

    /** 施放當下合計出來的修正。 */
    public record Mods(double mana, double dmg, double area, double castSpeed, int projectiles, int chains) {
        public static final Mods NONE = new Mods(1, 1, 1, 0, 0, 0);
    }

    public static Mods mods(Skills.Def skill, List<String> supports) {
        double mana = 1, dmg = 1, area = 1, cs = 0;
        int proj = 0, chains = 0;
        for (String entry : supports) {
            if (isOff(entry)) continue;
            Def d = get(idOf(entry));
            if (d == null || !d.enabled() || !fits(d, skill)) continue;
            mana *= d.mana();
            dmg *= d.dmg();
            area *= d.area();
            cs += d.castSpeed();
            proj += d.projectiles();
            if (d.id().equals("chain")) chains++;
        }
        return new Mods(mana, dmg, area, cs, proj, chains);
    }
}
