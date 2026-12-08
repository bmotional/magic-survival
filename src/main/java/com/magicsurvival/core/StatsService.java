package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 虛擬血量、魔力、戰鬥狀態。玩家原版血量只當顯示用，真正的數值在 PlayerData。 */
public class StatsService {
    private static final int BAR_LEN = 20;
    private static final double TICK_SECONDS = 0.25; // tick() 每 5 個遊戲刻執行一次

    private final MagicSurvivalPlugin plugin;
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
        d.markCombat();
        d.hp -= amount;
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
        d.hp = Math.min(d.maxHp(), d.hp + amount);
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

    public void forget(Player p) {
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
            if (!combat && d.hp < d.maxHp()) {
                d.hp = Math.min(d.maxHp(), d.hp + d.maxHp() * hpPct * TICK_SECONDS);
                sync(p, d);
            }
            p.sendActionBar(manaBar(p, d));
        }
    }

    private Component manaBar(Player p, PlayerData d) {
        int filled = (int) Math.round(BAR_LEN * d.mana / d.maxMana());
        filled = Math.max(0, Math.min(BAR_LEN, filled));
        Component bar = Component.text("魔力 ", NamedTextColor.AQUA)
                .append(Component.text("█".repeat(filled), NamedTextColor.AQUA))
                .append(Component.text("█".repeat(BAR_LEN - filled), NamedTextColor.DARK_GRAY))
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
