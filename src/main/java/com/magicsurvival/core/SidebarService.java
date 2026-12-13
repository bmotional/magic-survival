package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.scoreboard.Criteria;
import org.bukkit.scoreboard.DisplaySlot;
import org.bukkit.scoreboard.Objective;
import org.bukkit.scoreboard.Scoreboard;
import org.bukkit.scoreboard.Team;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 側邊資訊欄：顯示確切生命、魔力、修為、魔法石（取代「E 畫面」想法，【草稿】）。 */
public class SidebarService {
    private static final int LINES = 6;

    private final MagicSurvivalPlugin plugin;
    private final Map<UUID, Scoreboard> boards = new HashMap<>();

    public SidebarService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    public void create(Player p) {
        Scoreboard sb = Bukkit.getScoreboardManager().getNewScoreboard();
        Objective obj = sb.registerNewObjective("ms", Criteria.DUMMY,
                Component.text("魔法生存", NamedTextColor.LIGHT_PURPLE));
        obj.setDisplaySlot(DisplaySlot.SIDEBAR);
        for (int i = 0; i < LINES; i++) {
            Team t = sb.registerNewTeam("l" + i);
            String entry = "§" + Integer.toHexString(i);
            t.addEntry(entry);
            obj.getScore(entry).setScore(LINES - i);
        }
        boards.put(p.getUniqueId(), sb);
        p.setScoreboard(sb);
        update(p);
    }

    public void remove(Player p) {
        boards.remove(p.getUniqueId());
    }

    public void updateAll() {
        for (Player p : Bukkit.getOnlinePlayers()) update(p);
    }

    public void update(Player p) {
        Scoreboard sb = boards.get(p.getUniqueId());
        PlayerData d = plugin.data().get(p);
        if (sb == null || d == null) return;
        String el = d.element.isEmpty() ? "未選擇" : Elements.name(d.element);
        set(sb, 0, Component.text("主修：", NamedTextColor.GRAY).append(Component.text(el, d.element.isEmpty() ? NamedTextColor.GOLD : Elements.color(d.element))));
        set(sb, 1, Component.text("生命：", NamedTextColor.GRAY)
                .append(Component.text((int) Math.ceil(d.hp) + "/" + (int) d.maxHp(), NamedTextColor.RED)));
        set(sb, 2, Component.text("魔力：", NamedTextColor.GRAY)
                .append(Component.text((int) d.mana + "/" + (int) d.maxMana() + (d.reserveFrac() > 0 ? "（保留 " + (int) (d.totalMana() - d.maxMana()) + "）" : ""), NamedTextColor.AQUA)));
        set(sb, 3, Component.text("修為：", NamedTextColor.GRAY)
                .append(Component.text(d.xpAvailable() + "（累計 " + d.xpTotal + "/" + PlayerData.XP_CAP + "）",
                        NamedTextColor.YELLOW)));
        set(sb, 4, Component.text("魔法石：", NamedTextColor.GRAY)
                .append(Component.text(d.stoneLow + "/" + d.stoneMid + "/" + d.stoneHigh, NamedTextColor.LIGHT_PURPLE)));
        set(sb, 5, Component.text("所在：", NamedTextColor.GRAY).append(where(p)));
    }

    /** 狀態欄「所在」：主城、元素生態域名稱、一般荒野、地獄、終界或副本。 */
    private Component where(Player p) {
        org.bukkit.Location l = p.getLocation();
        org.bukkit.World w = l.getWorld();
        if (w == null) return Component.text("—", NamedTextColor.DARK_GRAY);
        if (w.getName().startsWith("ms_")) return Component.text("副本", NamedTextColor.DARK_AQUA);
        switch (w.getEnvironment()) {
            case NETHER -> { return Component.text("地獄", NamedTextColor.DARK_RED); }
            case THE_END -> { return Component.text("終界", NamedTextColor.DARK_PURPLE); }
            default -> { }
        }
        try { if (plugin.city().inCityRange(l)) return Component.text("主城", NamedTextColor.WHITE); } catch (Throwable ignored) { }
        String el = plugin.zones() == null ? null : plugin.zones().current(p);
        if (el != null) return Component.text(com.magicsurvival.world.Zones.name(el), Elements.color(el));
        return Component.text("一般荒野", NamedTextColor.GREEN);
    }

    private void set(Scoreboard sb, int line, Component text) {
        Team t = sb.getTeam("l" + line);
        if (t != null) t.prefix(text);
    }
}
