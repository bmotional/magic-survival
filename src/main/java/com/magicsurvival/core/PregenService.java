package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitTask;

import java.util.ArrayList;
import java.util.List;

/**
 * 預先生成（2026-12-13 定案）：開新世界時預先生成主城（野外世界出生點）周圍 1500 格的區塊，
 * 讓要塞在開服時就生成好，小地圖箭頭才找得到。由內往外一圈一圈生成，進度存在 config，關服後接著做。
 * 已經生成過的區塊直接跳過，所以舊世界也只會補上還沒生成的地方。
 */
public class PregenService {
    private final MagicSurvivalPlugin plugin;
    private BukkitTask task;
    private BossBar bar;
    private World world;
    private int cx, cz, maxRing, ring, idx;
    private List<int[]> ringCells = new ArrayList<>();
    private final java.util.concurrent.atomic.AtomicInteger inFlight = new java.util.concurrent.atomic.AtomicInteger();
    private final java.util.concurrent.atomic.AtomicLong doneA = new java.util.concurrent.atomic.AtomicLong(), genA = new java.util.concurrent.atomic.AtomicLong();
    private long total = 0;
    private int ticks = 0;
    private int lastPct = -1;
    private boolean paused = false;
    private long startMs;

    public PregenService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    private int radius() { return Math.max(0, plugin.getConfig().getInt("pregen.radius", 1500)); }

    private String key(World w) { return "pregen." + w.getUID(); }

    /** 開服後呼叫：還沒做完就開始（或接著做）。 */
    public void start() {
        if (!plugin.getConfig().getBoolean("pregen.enabled", true)) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> begin(false), 200L);
    }

    public boolean running() { return task != null; }

    /** restart＝從頭再檢查一次（已生成的會跳過）。回傳說明文字。 */
    public String begin(boolean restart) {
        if (task != null) return "預先生成已經在進行中。";
        World w = Bukkit.getWorlds().get(0);
        if (w == null) return "找不到野外世界。";
        world = w;
        int r = radius();
        if (r <= 0) return "預先生成半徑是 0，已關閉。";
        String k = key(w);
        if (!restart && plugin.getConfig().getBoolean(k + ".done", false)
                && plugin.getConfig().getInt(k + ".radius", 0) >= r) return "這個世界已經預先生成完成（半徑 " + r + " 格）。";
        Location c = w.getSpawnLocation();
        cx = c.getBlockX() >> 4;
        cz = c.getBlockZ() >> 4;
        maxRing = (r + 15) / 16;
        ring = restart ? 0 : Math.max(0, plugin.getConfig().getInt(k + ".ring", 0));
        if (plugin.getConfig().getInt(k + ".radius", r) != r) ring = 0;     // 半徑改過就從頭檢查
        total = 0;
        for (int i = 0; i <= maxRing; i++) total += cellsOf(i).size();
        long d0 = 0;
        for (int i = 0; i < ring; i++) d0 += cellsOf(i).size();
        doneA.set(d0);
        idx = 0;
        ringCells = cellsOf(ring);
        genA.set(0);
        inFlight.set(0);
        paused = false;
        startMs = System.currentTimeMillis();
        plugin.getConfig().set(k + ".done", false);
        plugin.getConfig().set(k + ".radius", r);
        plugin.saveConfig();
        bar = BossBar.bossBar(Component.text("世界預先生成中…", NamedTextColor.AQUA), 0f, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
        plugin.getLogger().info("開始預先生成 " + w.getName() + " 出生點周圍 " + r + " 格（共 " + total + " 個區塊，從第 " + ring + " 圈開始）。");
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
        return "開始預先生成出生點周圍 " + r + " 格（共 " + total + " 個區塊）。";
    }

    /** 第 i 圈（正方形的一圈）中，中心落在半徑內的區塊。 */
    private List<int[]> cellsOf(int i) {
        List<int[]> out = new ArrayList<>();
        int r = radius();
        if (i == 0) {
            out.add(new int[]{cx, cz});
            return out;
        }
        for (int dx = -i; dx <= i; dx++) {
            for (int dz = -i; dz <= i; dz++) {
                if (Math.max(Math.abs(dx), Math.abs(dz)) != i) continue;
                double d = Math.hypot(dx * 16, dz * 16);
                if (d > r + 8) continue;
                out.add(new int[]{cx + dx, cz + dz});
            }
        }
        return out;
    }

    private void tick() {
        if (world == null || Bukkit.getWorld(world.getUID()) == null) { stop("野外世界已卸載"); return; }
        updateBar();
        if (paused) return;
        boolean busy = !Bukkit.getOnlinePlayers().isEmpty();
        int maxFlight = busy ? 8 : 24;
        double tps = 20;
        try { tps = Bukkit.getTPS()[0]; } catch (Throwable ignored) {}
        if (tps < 15) maxFlight = Math.min(maxFlight, 2);
        int issued = 0;
        while (inFlight.get() < maxFlight && issued < (busy ? 4 : 12)) {
            if (idx >= ringCells.size()) {
                if (inFlight.get() > 0) return;            // 這一圈全部生成完才算一圈，存進度
                ring++;
                plugin.getConfig().set(key(world) + ".ring", ring);
                if (ring % 8 == 0) {
                    plugin.saveConfig();
                    plugin.fort().scan(ring * 16.0);       // 漏判的要塞格子補判斷
                }
                if (ring > maxRing) { finish(); return; }
                ringCells = cellsOf(ring);
                idx = 0;
                continue;
            }
            int[] c = ringCells.get(idx++);
            if (world.isChunkGenerated(c[0], c[1])) { doneA.incrementAndGet(); continue; }
            inFlight.incrementAndGet();
            issued++;
            world.getChunkAtAsync(c[0], c[1], true).whenComplete((ch, ex) -> {
                inFlight.decrementAndGet();
                doneA.incrementAndGet();
                if (ex == null) genA.incrementAndGet();
            });
        }
    }

    private void updateBar() {
        if (bar == null) return;
        long done = doneA.get(), generated = genA.get();
        float p = total <= 0 ? 1f : Math.min(1f, done / (float) total);
        int pct = (int) (p * 100);
        bar.progress(p);
        bar.name(Component.text((paused ? "預先生成已暫停 " : "世界預先生成中 ") + pct + "%（完成前可能會有點卡）", NamedTextColor.AQUA));
        if (ticks++ % 20 == 0) for (Player pl : Bukkit.getOnlinePlayers()) pl.showBossBar(bar);
        if (pct != lastPct && pct % 5 == 0) {
            lastPct = pct;
            long sec = (System.currentTimeMillis() - startMs) / 1000;
            plugin.getLogger().info("預先生成 " + pct + "%（" + done + "/" + total + " 區塊，新生成 " + generated + "，" + sec + " 秒）");
        }
    }

    private void finish() {
        String k = key(world);
        plugin.getConfig().set(k + ".done", true);
        plugin.getConfig().set(k + ".ring", ring);
        plugin.saveConfig();
        int n = plugin.fort().scan(radius() + 64.0);
        long sec = (System.currentTimeMillis() - startMs) / 1000;
        plugin.getLogger().info("預先生成完成：新生成 " + genA.get() + " 個區塊，花了 " + sec + " 秒；補判斷要塞格子 " + n + " 格。");
        for (Player pl : Bukkit.getOnlinePlayers()) pl.sendMessage(Component.text("世界預先生成完成。", NamedTextColor.GREEN));
        stop(null);
    }

    private void stop(String why) {
        if (task != null) task.cancel();
        task = null;
        if (bar != null) for (Player pl : Bukkit.getOnlinePlayers()) pl.hideBossBar(bar);
        bar = null;
        if (why != null) plugin.getLogger().warning("預先生成停止：" + why);
    }

    public String pause(boolean p) {
        if (task == null) return "預先生成沒有在進行。";
        paused = p;
        return p ? "預先生成已暫停（關服後下次開服會自動接著做）。" : "預先生成繼續。";
    }

    public void shutdown() {
        if (world != null && task != null) {
            plugin.getConfig().set(key(world) + ".ring", ring);
            plugin.saveConfig();
        }
        stop(null);
    }

    public List<String> status() {
        List<String> l = new ArrayList<>();
        World w = Bukkit.getWorlds().get(0);
        if (task != null) {
            l.add((paused ? "已暫停：" : "進行中：") + doneA.get() + "/" + total + " 區塊（第 " + ring + "/" + maxRing + " 圈），新生成 " + genA.get() + " 個。");
        } else if (w != null && plugin.getConfig().getBoolean(key(w) + ".done", false)) {
            l.add("已完成：出生點周圍 " + plugin.getConfig().getInt(key(w) + ".radius", radius()) + " 格。");
        } else {
            l.add("尚未完成（下次開服會自動進行，或用 /ms pregen start）。");
        }
        return l;
    }
}
