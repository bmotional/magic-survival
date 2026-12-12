package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 虛擬血量、魔力、戰鬥狀態。玩家原版血量只當顯示用，真正的數值在 PlayerData。 */
public class StatsService {
    private static final int BAR_LEN = 20;
    private static final double TICK_SECONDS = 0.25; // tick() 每 5 個遊戲刻執行一次

    private static final Key HUD_FONT = Key.key("magicsurvival", "hud");
    private static final int ORB_LEVELS = 24;
    /** 兩半圓球合起來的寬度（遊戲介面像素）：每半 33、中間往回 1。改圓球大小時要同步。 */
    private static final int ORB_WIDTH = 65;

    private final MagicSurvivalPlugin plugin;
    /** 改用文字魔力條的玩家（預設都用圓球；伺服器要求材質包，沒載入的人進不來）。 */
    private final Set<UUID> textMode = new HashSet<>();
    private final Map<UUID, Component> extra = new HashMap<>();
    private final Map<UUID, Long> extraUntil = new HashMap<>();

    public StatsService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean inCombat(PlayerData d) {
        long ms = (long) (plugin.getConfig().getDouble("combat-seconds", 5) * 1000);
        return System.currentTimeMillis() - d.lastCombatMs < ms;
    }

    /** 唯一的受傷入口（之後所有傷害都走這裡）。 */
    public void damage(Player p, double amount) {
        PlayerData d = plugin.data().get(p);
        if (d == null || d.god || amount <= 0) return;
        if (plugin.cityBuilder() != null && plugin.cityBuilder().isCity(p.getWorld())) return;   // 主城是安全地區
        if (System.currentTimeMillis() < d.invulnUntilMs) return;
        d.markCombat();
        double fin = amount * d.takenMult() * Status.takenMult(p);
        if (d.beltShield > 0) {                    // 盾女腰帶：單次超過 20% 最大生命的部分減免
            double cap = d.maxHp() * 0.20;
            if (fin > cap) fin = cap + (fin - cap) * (1 - d.beltShield);
        }
        d.hp -= fin;
        plugin.armor().onHit(p);
        plugin.city().cancelCast(p, "受到傷害，回城詠唱中斷");
        if (d.hp <= 0) {
            plugin.city().onDeath(p);
        } else {
            sync(p, d);
        }
    }

    public void heal(Player p, double amount) {
        PlayerData d = plugin.data().get(p);
        if (d == null || amount <= 0) return;
        if (plugin.death() != null && plugin.death().isDowned(p)) return;   // 倒地者只能被拉起
        d.hp = Math.min(d.maxHp(), d.hp + amount * d.beltHealMult * d.bossHealMult);
        sync(p, d);
    }

    public void fill(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        d.hp = d.maxHp();
        d.mana = d.maxMana();
        sync(p, d);
    }

    /** 扣魔力。不夠就不扣，回傳 false（技能系統之後使用）。 */
    public boolean spendMana(Player p, double amount) {
        PlayerData d = plugin.data().get(p);
        if (d == null || d.mana < amount) return false;
        d.mana -= amount;
        return true;
    }

    public void gainMana(Player p, double amount) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        d.mana = Math.min(d.maxMana(), d.mana + amount);
    }

    /** 把虛擬血量換算成原版心數顯示。 */
    public void sync(Player p, PlayerData d) {
        if (d.hp <= 0) return;
        double ratio = Math.max(0.0, Math.min(1.0, d.hp / d.maxHp()));
        double shown = Math.max(0.5, Math.min(20.0, 20.0 * ratio));
        p.setHealth(shown);
    }

    /** 動作列魔力條右側短暫附加訊息（金幣、魔法石等，之後使用）。 */
    public void flash(Player p, Component message, int seconds) {
        extra.put(p.getUniqueId(), message);
        extraUntil.put(p.getUniqueId(), System.currentTimeMillis() + seconds * 1000L);
    }

    /** loaded=false 代表材質包沒載入成功，改用文字魔力條。 */
    public void setPackLoaded(Player p, boolean loaded) {
        setOrb(p, loaded);
    }

    public void setOrb(Player p, boolean orb) {
        if (orb) textMode.remove(p.getUniqueId()); else textMode.add(p.getUniqueId());
    }

    public boolean usesOrb(Player p) {
        return plugin.getConfig().getBoolean("hud-orb", true) && !textMode.contains(p.getUniqueId());
    }

    public void forget(Player p) {
        textMode.remove(p.getUniqueId());
        extra.remove(p.getUniqueId());
        extraUntil.remove(p.getUniqueId());
    }

    /** 每 5 個遊戲刻：回魔、回血、更新魔力條。 */
    public void tick() {
        double outMult = plugin.getConfig().getDouble("out-of-combat-mana-multiplier", 3.0);
        double hpPct = plugin.getConfig().getDouble("hp-regen-percent", 2.0) / 100.0;
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().get(p);
            if (d == null || p.isDead()) continue;
            boolean combat = inCombat(d);
            double mult = combat ? 1.0 : outMult;
            d.mana = Math.min(d.maxMana(), d.mana + d.manaRegen() * TICK_SECONDS * mult);
            if (plugin.death() != null && plugin.death().isDowned(p)) { p.sendActionBar(Component.text("倒地中", NamedTextColor.RED)); continue; }
            double regen = (combat || d.beltNoHregen ? 0 : hpPct) + (d.beltNoHregen ? 0 : d.eqHregenPct) + d.beltRootRegen;
            if (regen > 0 && d.hp < d.maxHp()) {
                d.hp = Math.min(d.maxHp(), d.hp + d.maxHp() * regen * d.beltHealMult * TICK_SECONDS);
                sync(p, d);
            }
            if (d.beltBurn && combat && d.hp > d.maxHp() * 0.10) {   // 蘇爾特爾焰帶：戰鬥中每秒失去 1% 最大生命
                d.hp = Math.max(d.maxHp() * 0.10, d.hp - d.maxHp() * 0.01 * TICK_SECONDS);
                sync(p, d);
            }
            p.sendActionBar(usesOrb(p) ? orb(p, d) : manaBar(p, d));
        }
    }

    /** 左下角紅藍圓球：左半紅（生命）、右半藍（魔力），圖片與字元對應見 tools/gen_orb.py。 */
    private Component orb(Player p, PlayerData d) {
        int x = d.hudX >= 0 ? d.hudX : plugin.getConfig().getInt("hud-x", 190);
        // 動作列文字以畫面中央為基準置中：總寬 = 2 * x 時，圓球左緣剛好在中央左邊 x 像素
        int spacer = Math.max(0, Math.min(1023, 2 * x - ORB_WIDTH));
        StringBuilder sb = new StringBuilder();
        sb.append(Character.toString(0xE100 + level(d.hp, d.maxHp())));
        sb.append(Character.toString(0xE0F0));
        sb.append(Character.toString(0xE200 + level(d.mana, d.maxMana())));
        for (int k = 0; k < 10; k++) {
            if ((spacer & (1 << k)) != 0) sb.append(Character.toString(0xE300 + k));
        }
        return Component.text(sb.toString()).font(HUD_FONT).color(NamedTextColor.WHITE);
    }

    private int level(double value, double max) {
        if (value <= 0) return 0;
        int lv = (int) Math.round(ORB_LEVELS * value / max);
        return Math.max(1, Math.min(ORB_LEVELS, lv));
    }

    private Component manaBar(Player p, PlayerData d) {
        double total = d.totalMana();
        int reservedBars = (int) Math.round(BAR_LEN * (total - d.maxMana()) / total);
        int filled = (int) Math.round(BAR_LEN * d.mana / total);
        filled = Math.max(0, Math.min(BAR_LEN, filled));
        Component bar = Component.text("魔力 ", NamedTextColor.AQUA)
                .append(Component.text("█".repeat(filled), NamedTextColor.AQUA))
                .append(Component.text("█".repeat(Math.max(0, BAR_LEN - filled - reservedBars)), NamedTextColor.DARK_GRAY))
                .append(Component.text("█".repeat(reservedBars), NamedTextColor.GRAY))
                .append(Component.text(" " + (int) d.mana + "/" + (int) d.maxMana(), NamedTextColor.WHITE));
        Long until = extraUntil.get(p.getUniqueId());
        if (until != null) {
            if (System.currentTimeMillis() < until) {
                bar = bar.append(Component.text("   ")).append(extra.get(p.getUniqueId()));
            } else {
                forget(p);
            }
        }
        return bar;
    }
}
