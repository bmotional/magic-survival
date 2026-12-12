package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.World;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Stream;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * 世界自動備份（2026-12-13 定案）：開服前由 tools/update.ps1 備一份（下載新外掛之前），
 * 伺服器開著時每 6 小時再備一份，兩種共用伺服器資料夾裡的 backups/，只留最新 10 份。
 * 內容：所有已載入世界的資料夾＋外掛資料夾 plugins/MagicSurvival。
 * 做法：先存檔並暫停自動存檔，背景執行緒壓縮，完成後恢復自動存檔。
 */
public class BackupService {
    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm");

    private final MagicSurvivalPlugin plugin;
    private volatile boolean running = false;

    public BackupService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    private boolean enabled() { return plugin.getConfig().getBoolean("backup.enabled", true); }
    private double hours() { return Math.max(0.5, plugin.getConfig().getDouble("backup.interval-hours", 6)); }
    private int keep() { return Math.max(1, plugin.getConfig().getInt("backup.keep", 10)); }

    public File folder() {
        return new File(Bukkit.getWorldContainer().getAbsoluteFile(), "backups");
    }

    public void start() {
        long period = (long) (hours() * 3600 * 20);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            if (enabled()) run(null);
        }, period, period);
    }

    public boolean isRunning() { return running; }

    /** 開始一次備份。回傳 false＝已經有一份在跑。who 不是 null 時完成後也通知他。 */
    public boolean run(org.bukkit.command.CommandSender who) {
        if (running) return false;
        running = true;
        broadcast("[備份] 開始備份世界，可能會稍微卡一下。", NamedTextColor.GRAY);
        try {
            plugin.data().saveAll();
            plugin.saveConfig();
        } catch (Throwable ex) {
            plugin.getLogger().warning("備份前存玩家資料失敗：" + ex);
        }
        List<World> paused = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) {
            try {
                w.save();
                if (w.isAutoSave()) {
                    w.setAutoSave(false);
                    paused.add(w);
                }
            } catch (Throwable ex) {
                plugin.getLogger().warning("備份前存檔失敗 " + w.getName() + "：" + ex);
            }
        }
        List<File> roots = new ArrayList<>();
        for (World w : Bukkit.getWorlds()) roots.add(w.getWorldFolder().getAbsoluteFile());
        roots.add(plugin.getDataFolder().getAbsoluteFile());
        roots = outermost(roots);
        final List<File> sources = roots;
        final File base = Bukkit.getWorldContainer().getAbsoluteFile();
        final File out = new File(folder(), LocalDateTime.now().format(TS) + "_auto.zip");
        final long t0 = System.currentTimeMillis();
        Bukkit.getScheduler().runTaskAsynchronously(plugin, () -> {
            String err = null;
            long size = 0;
            try {
                size = zip(base, sources, out);
                prune(folder(), keep());
            } catch (Throwable ex) {
                err = ex.toString();
                plugin.getLogger().log(java.util.logging.Level.WARNING, "備份失敗", ex);
            }
            final String fe = err;
            final long fs = size;
            Bukkit.getScheduler().runTask(plugin, () -> {
                for (World w : paused) w.setAutoSave(true);
                running = false;
                long sec = (System.currentTimeMillis() - t0) / 1000;
                if (fe == null) {
                    String m = "[備份] 完成：" + out.getName() + "（" + mb(fs) + "，" + sec + " 秒）。";
                    plugin.getLogger().info(m);
                    broadcast(m, NamedTextColor.GRAY);
                } else {
                    broadcast("[備份] 失敗：" + fe, NamedTextColor.RED);
                }
                if (who != null && !(who instanceof org.bukkit.entity.Player)) {      // 玩家已經收到廣播；後台另外回覆
                    who.sendMessage(fe == null ? "備份完成：" + out.getName() : "備份失敗：" + fe);
                }
            });
        });
        return true;
    }

    private static String mb(long bytes) {
        return String.format("%.1f MB", bytes / 1048576.0);
    }

    private void broadcast(String s, NamedTextColor c) {
        Component m = Component.text(s, c);
        for (var p : Bukkit.getOnlinePlayers()) p.sendMessage(m);
    }

    /** 只留最外層的資料夾（新版世界可能把地獄、終界放在主世界資料夾裡面，不要重複壓）。 */
    static List<File> outermost(List<File> in) {
        List<File> out = new ArrayList<>();
        for (File f : in) {
            if (!f.exists()) continue;
            boolean inside = false;
            for (File g : in) {
                if (g != f && g.exists() && !g.equals(f) && f.toPath().normalize().startsWith(g.toPath().normalize())) { inside = true; break; }
            }
            if (!inside && !out.contains(f)) out.add(f);
        }
        return out;
    }

    /** 壓縮成 zip（先寫 .part 再改名，壓到一半當機不會留下壞檔）。回傳檔案大小。 */
    static long zip(File base, List<File> sources, File out) throws IOException {
        Files.createDirectories(out.getParentFile().toPath());
        File part = new File(out.getParentFile(), out.getName() + ".part");
        Path bp = base.toPath().normalize();
        try (OutputStream fos = Files.newOutputStream(part.toPath());
             ZipOutputStream zos = new ZipOutputStream(new java.io.BufferedOutputStream(fos, 1 << 16))) {
            zos.setLevel(Deflater.BEST_SPEED);
            byte[] buf = new byte[1 << 16];
            for (File src : sources) {
                List<Path> files;
                try (Stream<Path> s = Files.walk(src.toPath())) {
                    files = s.filter(Files::isRegularFile).toList();
                }
                for (Path f : files) {
                    String name = f.getFileName().toString();
                    if (name.equals("session.lock")) continue;
                    Path rel = f.toAbsolutePath().normalize();
                    String entry = rel.startsWith(bp) ? bp.relativize(rel).toString() : src.getName() + "/" + src.toPath().relativize(f);
                    entry = entry.replace('\\', '/');
                    try (InputStream in = Files.newInputStream(f)) {
                        zos.putNextEntry(new ZipEntry(entry));
                        int n;
                        while ((n = in.read(buf)) > 0) zos.write(buf, 0, n);
                        zos.closeEntry();
                    } catch (IOException ex) {
                        // 單一檔案讀不到（被鎖住）就跳過，不讓整份備份失敗
                    }
                }
            }
        }
        Files.move(part.toPath(), out.toPath(), StandardCopyOption.REPLACE_EXISTING);
        return out.length();
    }

    /** 開服前與開著時的備份共用一個資料夾，依檔名（時間開頭）只留最新 keep 份。 */
    static void prune(File dir, int keep) {
        File[] zips = dir.listFiles((d, n) -> n.endsWith(".zip"));
        if (zips == null || zips.length <= keep) return;
        Arrays.sort(zips, Comparator.comparing(File::getName).reversed());
        for (int i = keep; i < zips.length; i++) {
            if (!zips[i].delete()) zips[i].deleteOnExit();
        }
    }

    public List<String> status() {
        List<String> l = new ArrayList<>();
        File[] zips = folder().listFiles((d, n) -> n.endsWith(".zip"));
        int n = zips == null ? 0 : zips.length;
        l.add("備份資料夾：" + folder().getPath() + "（" + n + " 份，保留最新 " + keep() + " 份）");
        if (zips != null && zips.length > 0) {
            Arrays.sort(zips, Comparator.comparing(File::getName).reversed());
            l.add("最新：" + zips[0].getName() + "（" + mb(zips[0].length()) + "）");
        }
        l.add(running ? "正在備份中。" : "每 " + hours() + " 小時自動備份一次。");
        return l;
    }
}
