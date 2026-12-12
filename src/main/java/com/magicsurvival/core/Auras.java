package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.Iterator;
import java.util.Map;

/**
 * 光環：開啟後「保留」一部分最大魔力（變灰、不能用），換取持續的數值加強。
 * 倒地、死亡、進靈界時暫停，復活後如果原本是開的就自動恢復。
 */
public final class Auras {
    /** 保留魔力比例（暫定）。 */
    public static final double MAX_TOTAL_RESERVE = 0.80;

    private Auras() {}

    public static boolean isAura(String skillId) {
        Skills.Def d = Skills.get(skillId);
        return d != null && d.has("aura");
    }

    public static double reserve(String skillId) {
        return switch (skillId) {
            case "granite_shield", "wind_blessing", "frost_aura", "venom_aura" -> 0.20;
            case "earthquake" -> 0.25;
            default -> 0.0;
        };
    }

    /** 花崗岩護盾：1 級減傷 10%，20 級 30%，中間線性。 */
    public static double reduction(String skillId, int level) {
        if (skillId.equals("granite_shield")) {
            return 0.10 + 0.20 * (Math.max(1, Math.min(20, level)) - 1) / 19.0;
        }
        return 0.0;
    }

    private static double t(int level) { return (Math.max(1, Math.min(20, level)) - 1) / 19.0; }

    /** 寒霜光環：對緩速中的敵人增傷 +5%~+15%。 */
    public static double frostBonus(int level) { return 0.05 + 0.10 * t(level); }

    /** 劇毒光環：中毒每秒傷害倍率 1.2~1.5（沒開就是 1）。 */
    public static double venomMult(PlayerData d) {
        if (d.auraSuspended) return 1.0;
        Integer lv = d.auras.get("venom_aura");
        return lv == null ? 1.0 : 1.20 + 0.30 * t(lv);
    }

    /** 風之祝福：施法速度 +10%~+30%。 */
    public static double castBonus(PlayerData d) {
        if (d.auraSuspended) return 0;
        Integer lv = d.auras.get("wind_blessing");
        return lv == null ? 0 : 0.10 + 0.20 * t(lv);
    }

    /** 風之祝福：移速 +5%~+15%。 */
    public static double moveBonus(PlayerData d) {
        if (d.auraSuspended) return 0;
        Integer lv = d.auras.get("wind_blessing");
        return lv == null ? 0 : 0.05 + 0.10 * t(lv);
    }

    private static final org.bukkit.NamespacedKey SPEED_KEY = new org.bukkit.NamespacedKey("magicsurvival", "aura_speed");

    /** 把光環的移速加成套到玩家身上（沒有就移除）。 */
    public static void applyMove(Player p, PlayerData d) {
        var attr = p.getAttribute(org.bukkit.attribute.Attribute.MOVEMENT_SPEED);
        if (attr == null) return;
        // 光環、天賦、鞋子詞綴、腰帶相加；總移速上限 1.8 倍（+80%），最低 0.5 倍
        double want = Math.max(-0.5, Math.min(0.8, moveBonus(d) + d.moveSpeedBonus()));
        var cur = attr.getModifier(SPEED_KEY);
        if (cur != null && Math.abs(cur.getAmount() - want) < 1e-9) return;
        if (cur != null) attr.removeModifier(SPEED_KEY);
        if (Math.abs(want) > 1e-9) attr.addModifier(new org.bukkit.attribute.AttributeModifier(SPEED_KEY, want, org.bukkit.attribute.AttributeModifier.Operation.ADD_SCALAR));
    }

    public static String describe(String skillId, int level) {
        if (skillId.equals("granite_shield")) {
            return "保留 " + (int) Math.round(reserve(skillId) * 100) + "% 魔力，受到的傷害 -" + Math.round(reduction(skillId, level) * 1000) / 10.0 + "%";
        }
        if (skillId.equals("wind_blessing")) {
            return "保留 20% 魔力，施法速度 +" + Math.round((0.10 + 0.20 * t(level)) * 100) + "%，移速 +" + Math.round((0.05 + 0.10 * t(level)) * 100) + "%";
        }
        if (skillId.equals("frost_aura")) {
            return "保留 20% 魔力，身邊 4 格敵人緩速，對緩速敵人傷害 +" + Math.round(frostBonus(level) * 100) + "%";
        }
        if (skillId.equals("venom_aura")) {
            return "保留 20% 魔力，中毒每秒傷害 +" + Math.round((0.20 + 0.30 * t(level)) * 100) + "%";
        }
        if (skillId.equals("earthquake")) {
            return "保留 25% 魔力，每秒震傷身邊 4 格地面上的敵人（每次 " + Math.round(Skills.levelMult(level) * 100) + "% 傷害）";
        }
        return "";
    }

    /** 左鍵（或寶石選單）切換光環。 */
    public static void toggle(MagicSurvivalPlugin plugin, Player p, Skills.Def def, int level) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        if (d.auras.containsKey(def.id())) {
            d.auras.remove(def.id());
            applyMove(p, d);
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_DEACTIVATE, 0.6f, 1.2f);
            p.sendMessage(Component.text("已關閉「" + def.name() + "」，保留的魔力回來了。", NamedTextColor.GRAY));
            return;
        }
        if (plugin.death().blocked(p)) {
            p.sendMessage(Component.text("現在不能開啟光環。", NamedTextColor.RED));
            return;
        }
        if (plugin.stats().inCombat(d)) {
            p.sendMessage(Component.text("戰鬥中不能開啟光環（可以關閉）。", NamedTextColor.RED));
            return;
        }
        if (d.reserveFrac() + reserve(def.id()) > MAX_TOTAL_RESERVE + 1e-9) {
            p.sendMessage(Component.text("保留的魔力已經太多，無法再開啟。", NamedTextColor.RED));
            return;
        }
        d.auras.put(def.id(), Math.max(1, level));
        applyMove(p, d);
        d.mana = Math.min(d.mana, d.maxMana());
        plugin.stats().sync(p, d);
        p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 0.6f, 1.4f);
        p.sendMessage(Component.text("已開啟「" + def.name() + "」：" + describe(def.id(), level), NamedTextColor.GREEN));
    }

    /** 暫停／恢復（倒地、死亡、進出靈界）。有開著的光環才會提示。 */
    public static void setSuspended(Player p, PlayerData d, boolean suspended) {
        if (d.auraSuspended == suspended) return;
        d.auraSuspended = suspended;
        applyMove(p, d);
        if (d.auras.isEmpty()) return;
        d.mana = Math.min(d.mana, d.maxMana());
        p.sendMessage(Component.text(suspended ? "光環已暫停，復活後會自動恢復。" : "光環恢復了。", NamedTextColor.GRAY));
    }

    /** 每隔一段時間：確認光環寶石還在身上，並把等級同步成寶石目前的等級。 */
    public static void tick(MagicSurvivalPlugin plugin) {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().get(p);
            if (d == null) continue;
            if (d.auras.isEmpty()) { applyMove(p, d); continue; }
            Iterator<Map.Entry<String, Integer>> it = d.auras.entrySet().iterator();
            while (it.hasNext()) {
                var en = it.next();
                int found = 0;
                for (ItemStack st : p.getInventory().getContents()) {
                    Gems.Gem g = Gems.read(st);
                    if (g != null && g.skill().equals(en.getKey())) { found = Math.max(found, g.level()); }
                }
                if (found <= 0) {
                    it.remove();
                    d.mana = Math.min(d.mana, d.maxMana());
                    p.sendMessage(Component.text("光環寶石不在身上，光環已關閉。", NamedTextColor.GRAY));
                } else {
                    en.setValue(found);
                }
            }
            applyMove(p, d);
        }
    }
}
