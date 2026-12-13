package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.WeakHashMap;

/**
 * 敵方技能預警（2026-12-13【草稿】，等實測）：讓玩家分得出「腳下要來的是什麼」。
 *
 * 一、地面標示：依來源 × 類型分四種貼圖（tools/gen_warn.py），都不用玩家技能的橘色。
 *   首領傷害＝紅、鋸齒邊；首領控制＝紫、漩渦；場地傷害＝黃綠、虛線邊＋斜紋；場地牽制＝青、點點邊＋泡泡。
 *   另有一片同色「倒數填色」從中心長到滿（長條從首領那端往外長），長滿的那一刻就是命中。
 *   分類規則：有暈眩、緩速、致盲、定身等控制效果的歸「控制／牽制」；只有傷害（含擊退）的歸「傷害」。
 *
 * 二、文字提示：畫面最上方、首領血條下面的「警示列」（Boss 條），顏色跟地面標示一樣，
 *   寫招式名與類型，被瞄準的人多一個「▶ 瞄準你」；條會從滿倒數到空＝命中。
 *   不用動作列：動作列一直在顯示法力／生命球；不用副標題：在畫面正中間會擋視線，而且旁白在用。
 *   每人最多同時 3 條；同名招式只留一條（九頭齊噬幾顆頭同時咬只顯示一條 ×4）。
 *
 * 只是視覺：範圍、傷害、時間都在呼叫端，這裡不碰。
 */
public final class Warn {
    private Warn() {}

    public enum Kind {
        BOSS_DMG("首領傷害", "boss_dmg", TextColor.color(255, 70, 80), BossBar.Color.RED),
        BOSS_CC("首領控制", "boss_cc", TextColor.color(200, 120, 255), BossBar.Color.PURPLE),
        FIELD_DMG("場地傷害", "field_dmg", TextColor.color(200, 255, 40), BossBar.Color.GREEN),
        FIELD_CC("場地牽制", "field_cc", TextColor.color(60, 225, 245), BossBar.Color.BLUE);

        public final String label, tex;
        public final TextColor color;
        public final BossBar.Color bar;

        Kind(String label, String tex, TextColor color, BossBar.Color bar) {
            this.label = label; this.tex = tex; this.color = color; this.bar = bar;
        }
    }

    // ═════════════ 地面標示 ═════════════

    /** 外框＋倒數填色。外框由呼叫端移除（remove，或用 removeLater）；填色長滿後自己消失；超過 30 秒的一律由安全網收掉。 */
    public static final class Mark {
        public final ItemDisplay edge, fill;

        Mark(ItemDisplay edge, ItemDisplay fill) { this.edge = edge; this.fill = fill; }

        public void moveTo(Location at, float yaw) {
            Markers.moveTo(edge, at, yaw);       // Markers.moveTo 會一起移動填色
        }

        public void remove() {
            if (edge != null && edge.isValid()) edge.remove();
            if (fill != null && fill.isValid()) fill.remove();
        }

        public boolean valid() { return edge != null && edge.isValid(); }
    }

    private static final Map<ItemDisplay, ItemDisplay> FILL = new WeakHashMap<>();
    /** 每片預警的出生時間：安全網，超過 MAX_AGE_MS 一定收掉（12/13 修：野怪預警忘了收，地上留著不消失）。 */
    private static final Map<ItemDisplay, Long> BORN = new WeakHashMap<>();
    private static final long MAX_AGE_MS = 30_000;
    private static BukkitRunnable sweeper;

    private static void born(MagicSurvivalPlugin plugin, ItemDisplay d) {
        if (d == null) return;
        BORN.put(d, System.currentTimeMillis());
        if (sweeper == null) {
            sweeper = new BukkitRunnable() {
                @Override public void run() {
                    long now = System.currentTimeMillis();
                    for (Iterator<Map.Entry<ItemDisplay, Long>> it = BORN.entrySet().iterator(); it.hasNext(); ) {
                        Map.Entry<ItemDisplay, Long> e = it.next();
                        ItemDisplay d = e.getKey();
                        if (d == null || !d.isValid()) { it.remove(); continue; }
                        if (now - e.getValue() > MAX_AGE_MS) { d.remove(); it.remove(); }
                    }
                }
            };
            sweeper.runTaskTimer(plugin, 100L, 100L);
        }
    }
    private static final Map<ItemDisplay, Boolean> EDGES = new WeakHashMap<>();

    private static ItemStack stack(String model) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("magicsurvival", model));
        it.setItemMeta(m);
        return it;
    }

    private static final Quaternionf FLAT = new Quaternionf(new AxisAngle4f((float) Math.toRadians(-90), 1, 0, 0));

    private static ItemDisplay plane(Location at, String model, double y, float yaw, Transformation tr) {
        Location loc = at.clone();
        loc.setYaw(yaw);
        loc.setPitch(0);
        loc.add(0, y, 0);
        return loc.getWorld().spawn(loc, ItemDisplay.class, e -> {
            e.setItemStack(stack(model));
            e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
            e.setBrightness(new Display.Brightness(15, 15));
            e.setTransformation(tr);
            e.setTeleportDuration(2);
            e.setViewRange(1.5f);
            e.setPersistent(false);
        });
    }

    /** 圓形預警：radius 半徑（格）；countdown＞0 時加倒數填色（tick）。 */
    public static Mark disc(MagicSurvivalPlugin plugin, Kind k, Location center, double radius, int countdown) {
        float dia = (float) (radius * 2);
        ItemDisplay edge = plane(center, "warn_" + k.tex + "_disc", 0.045, 0f,
                new Transformation(new Vector3f(), FLAT, new Vector3f(dia, dia, 1f), new Quaternionf()));
        ItemDisplay fill = null;
        if (countdown > 1) {
            fill = plane(center, "warn_" + k.tex + "_fill", 0.03, 0f,
                    new Transformation(new Vector3f(), FLAT, new Vector3f(0.05f, 0.05f, 1f), new Quaternionf()));
            grow(plugin, fill, new Transformation(new Vector3f(), FLAT, new Vector3f(dia, dia, 1f), new Quaternionf()), countdown);
            FILL.put(edge, fill);
        }
        EDGES.put(edge, Boolean.TRUE);
        born(plugin, edge);
        born(plugin, fill);
        return new Mark(edge, fill);
    }

    /** 長條預警：mid 為中心、length 沿 yaw 前方；填色從後端（首領那端）往前長。 */
    public static Mark box(MagicSurvivalPlugin plugin, Kind k, Location mid, double width, double length, float yaw, int countdown) {
        float w = (float) width, l = (float) length;
        ItemDisplay edge = plane(mid, "warn_" + k.tex + "_box", 0.045, yaw,
                new Transformation(new Vector3f(), FLAT, new Vector3f(w, l, 1f), new Quaternionf()));
        ItemDisplay fill = null;
        if (countdown > 1) {
            float l0 = 0.05f;
            fill = plane(mid, "warn_" + k.tex + "_fillbox", 0.03, yaw,
                    new Transformation(new Vector3f(0, 0, -(l - l0) / 2f), FLAT, new Vector3f(w, l0, 1f), new Quaternionf()));
            grow(plugin, fill, new Transformation(new Vector3f(), FLAT, new Vector3f(w, l, 1f), new Quaternionf()), countdown);
            FILL.put(edge, fill);
        }
        EDGES.put(edge, Boolean.TRUE);
        born(plugin, edge);
        born(plugin, fill);
        return new Mark(edge, fill);
    }

    /** 下一 tick 開始內插到目標大小（同一 tick 改的話客戶端會直接跳到終點），長滿後移除。 */
    private static void grow(MagicSurvivalPlugin plugin, ItemDisplay fill, Transformation to, int ticks) {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!fill.isValid()) return;
            fill.setInterpolationDelay(0);
            fill.setInterpolationDuration(Math.max(1, ticks - 1));
            fill.setTransformation(to);
        }, 1L);
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (fill.isValid()) fill.remove(); }, ticks + 1L);
    }

    /** 這片是不是預警外框（Markers.moveTo 用來決定貼地高度）。 */
    static boolean isEdge(ItemDisplay d) { return EDGES.containsKey(d); }

    /** Markers.moveTo 呼叫：外框移動時填色跟著走（at＝地面點）。 */
    static void follow(ItemDisplay edge, Location at, float yaw) {
        ItemDisplay f = FILL.get(edge);
        if (f == null || !f.isValid()) return;
        Location fl = at.clone().add(0, 0.03, 0);
        fl.setYaw(yaw);
        fl.setPitch(0);
        f.teleport(fl);
    }

    /** 外框被移除時，順便收掉還沒長滿的填色。 */
    static void dropFill(ItemDisplay edge) {
        ItemDisplay f = FILL.remove(edge);
        if (f != null && f.isValid()) f.remove();
    }

    /** 外框連同填色 ticks 後移除。 */
    public static Mark removeLater(MagicSurvivalPlugin plugin, Mark m, long ticks) {
        if (m == null) return null;
        Bukkit.getScheduler().runTaskLater(plugin, m::remove, Math.max(1, ticks));
        return m;
    }

    // ═════════════ 文字提示（畫面上方的警示列） ═════════════

    private static final class Alert {
        final String key;
        final Kind kind;
        final BossBar bar;
        long start, end;
        boolean you;
        int count = 1;

        Alert(String key, Kind kind, BossBar bar, long start, long end, boolean you) {
            this.key = key; this.kind = kind; this.bar = bar; this.start = start; this.end = end; this.you = you;
        }

        Component title() {
            Component c = Component.text("⚠ " + key, kind.color, TextDecoration.BOLD);
            if (count > 1) c = c.append(Component.text(" ×" + count, kind.color, TextDecoration.BOLD));
            c = c.append(Component.text("　" + kind.label, kind.color).decoration(TextDecoration.BOLD, false));
            if (you) c = c.append(Component.text("　▶ 瞄準你", NamedTextColor.WHITE, TextDecoration.BOLD));
            return c;
        }
    }

    private static final int MAX_BARS = 3;
    private static final long LINGER_MS = 200;
    private static final Map<UUID, List<Alert>> ALERTS = new HashMap<>();
    private static BukkitRunnable ticker;

    /**
     * 顯示文字提示給 viewers：ticks 內倒數到命中。targets 裡的人多一個「▶ 瞄準你」（可為 null）。
     * 同名招式還在顯示時只延長、×次數，不再多開一條。
     */
    public static void say(MagicSurvivalPlugin plugin, Collection<Player> viewers, Kind k, String name, int ticks, Collection<Player> targets) {
        if (viewers == null || viewers.isEmpty()) return;
        long now = System.currentTimeMillis();
        long end = now + Math.max(1, ticks) * 50L;
        for (Player p : viewers) {
            if (p == null || !p.isOnline()) continue;
            boolean you = targets != null && targets.contains(p);
            List<Alert> list = ALERTS.computeIfAbsent(p.getUniqueId(), u -> new ArrayList<>());
            Alert found = null;
            for (Alert a : list) if (a.key.equals(name) && a.kind == k && now <= a.end + LINGER_MS) { found = a; break; }
            if (found != null) {
                boolean overlapping = now < found.end;
                if (overlapping) found.count++; else { found.count = 1; found.start = now; found.you = false; }
                if (end > found.end) found.end = end;
                found.you |= you;
                found.bar.name(found.title());
                continue;
            }
            if (list.size() >= MAX_BARS) {                    // 太多就先拿掉最快結束的那條
                Alert first = list.get(0);
                for (Alert a : list) if (a.end < first.end) first = a;
                p.hideBossBar(first.bar);
                list.remove(first);
            }
            Alert a = new Alert(name, k, BossBar.bossBar(Component.empty(), 1f, k.bar, BossBar.Overlay.PROGRESS), now, end, you);
            a.bar.name(a.title());
            list.add(a);
            p.showBossBar(a.bar);
        }
        startTicker(plugin);
    }

    public static void say(MagicSurvivalPlugin plugin, Collection<Player> viewers, Kind k, String name, int ticks, Player target) {
        say(plugin, viewers, k, name, ticks, target == null ? null : List.of(target));
    }

    private static void startTicker(MagicSurvivalPlugin plugin) {
        if (ticker != null) return;
        ticker = new BukkitRunnable() {
            @Override public void run() {
                long now = System.currentTimeMillis();
                for (Iterator<Map.Entry<UUID, List<Alert>>> it = ALERTS.entrySet().iterator(); it.hasNext(); ) {
                    var e = it.next();
                    Player p = Bukkit.getPlayer(e.getKey());
                    for (Iterator<Alert> ai = e.getValue().iterator(); ai.hasNext(); ) {
                        Alert a = ai.next();
                        if (p == null || !p.isOnline() || now > a.end + LINGER_MS) {
                            if (p != null) p.hideBossBar(a.bar);
                            ai.remove();
                            continue;
                        }
                        double span = Math.max(1, a.end - a.start);
                        a.bar.progress((float) Math.max(0, Math.min(1, (a.end - now) / span)));
                    }
                    if (e.getValue().isEmpty()) it.remove();
                }
                if (ALERTS.isEmpty()) { cancel(); ticker = null; }
            }
        };
        ticker.runTaskTimer(plugin, 1L, 2L);
    }

    /** 立刻收掉某位玩家的所有警示列（離開競技場、倒地）。 */
    public static void clear(Player p) {
        List<Alert> list = ALERTS.remove(p.getUniqueId());
        if (list != null) for (Alert a : list) p.hideBossBar(a.bar);
    }

    /** 插件關閉時收掉所有警示列。 */
    public static void clearAll() {
        for (var e : ALERTS.entrySet()) {
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) for (Alert a : e.getValue()) p.hideBossBar(a.bar);
        }
        ALERTS.clear();
        if (ticker != null) { ticker.cancel(); ticker = null; }
        for (ItemDisplay d : new ArrayList<>(BORN.keySet())) if (d != null && d.isValid()) d.remove();
        BORN.clear();
        if (sweeper != null) { sweeper.cancel(); sweeper = null; }
    }
}
