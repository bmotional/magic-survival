package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** 右鍵輪盤（按住模式）：按住右鍵開啟 → 轉動視角選擇 → 放開確認，中央＝取消。 */
public class WheelService {
    private static final double DEAD_ZONE = 6.0;
    /** 轉動超過這個角度就開始預亮該方向（還沒選中）。 */
    private static final double HINT_ZONE = 2.0;
    /** 超過這麼久沒收到右鍵事件，視為已放開。 */
    private static final long RELEASE_MS = 300;
    private static final net.kyori.adventure.key.Key WHEEL_FONT = net.kyori.adventure.key.Key.key("magicsurvival", "wheel");
    private static final String[] ARROW = {"↑", "→", "↓", "←"};

    private final MagicSurvivalPlugin plugin;
    private final Map<UUID, State> open = new HashMap<>();
    private final Map<UUID, Long> lastWarn = new HashMap<>();

    private static final class State {
        final float yaw0, pitch0;
        int sector = -1;
        long lastSeen = System.currentTimeMillis();
        BukkitRunnable task;
        State(float y, float p) { yaw0 = y; pitch0 = p; }
    }

    public WheelService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isOpen(Player p) {
        return open.containsKey(p.getUniqueId());
    }

    /** 每次偵測到右鍵事件（按住時客戶端約每 0.2 秒送一次）。第一次開輪盤，之後只刷新「還按著」的時間。 */
    public void press(Player p) {
        State st = open.get(p.getUniqueId());
        if (st != null) st.lastSeen = System.currentTimeMillis();
        else open(p);
    }

    private void open(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null || d.element.isEmpty()) return;
        boolean any = false;
        for (String s : d.slots) if (!s.isEmpty()) any = true;
        if (!any) {
            long now = System.currentTimeMillis();
            Long w = lastWarn.get(p.getUniqueId());
            if (w == null || now - w > 2500) {
                lastWarn.put(p.getUniqueId(), now);
                plugin.combat().hint(p, "還沒裝備技能：按 Q 開技能介面", NamedTextColor.RED);
            }
            return;
        }
        plugin.combat().deselect(p);
        State st = new State(p.getLocation().getYaw(), p.getLocation().getPitch());
        st.task = new BukkitRunnable() {
            @Override
            public void run() {
                if (!p.isOnline() || !MagicCircle.is(p.getInventory().getItemInMainHand())) {
                    close(p);
                    return;
                }
                if (System.currentTimeMillis() - st.lastSeen > RELEASE_MS) {
                    confirm(p);
                    return;
                }
                update(p, d, st);
            }
        };
        st.task.runTaskTimer(plugin, 0L, 1L);
        open.put(p.getUniqueId(), st);
    }

    private void update(Player p, PlayerData d, State st) {
        double dy = wrap(p.getLocation().getYaw() - st.yaw0);
        double dp = p.getLocation().getPitch() - st.pitch0;
        double mag = Math.hypot(dy, dp);
        int dir = mag >= HINT_ZONE ? (Math.abs(dy) > Math.abs(dp) ? (dy > 0 ? 1 : 3) : (dp > 0 ? 2 : 0)) : -1;
        int sec = mag >= DEAD_ZONE ? dir : -1;     // 選中
        st.sector = sec;
        // 四個技能的名稱、冷卻、魔力狀態：顯示在動作列（輪盤圖在畫面中央）
        Component line = Component.empty();
        for (int i = 0; i < 4; i++) {
            Skills.Def def = d.slots[i].isEmpty() ? null : Skills.get(d.slots[i]);
            String name = def == null ? "（空）" : def.name();
            long cd = def == null ? 0 : plugin.combat().cooldownLeftMs(p, def.id());
            boolean poor = def != null && d.mana < def.mana() * d.manaCostMult();
            String extra = cd > 0 ? " " + String.format("%.1f", cd / 1000.0) + "s" : (poor ? " 魔力不足" : "");
            boolean sel = i == sec;
            NamedTextColor col = def == null ? NamedTextColor.DARK_GRAY
                    : (cd > 0 || poor) ? NamedTextColor.RED
                    : sel ? NamedTextColor.GOLD : NamedTextColor.GRAY;
            Component part = Component.text(ARROW[i] + " " + name + extra + "   ", col);
            if (sel) part = part.decorate(net.kyori.adventure.text.format.TextDecoration.BOLD);
            line = line.append(part);
        }
        if (plugin.stats().usesOrb(p)) {
            // 材質包輪盤：底圖 + 選中扇區。標題只有單行，所以 2x2 的上下排用不同 ascent，
            // 排與排之間用負空白退回起點。每片前進 17、接縫退 1，一排 32。
            // 垂直置中：標題在 (畫面中心, 文字頂 −10)，基線在頂下 7，故 ascent 取 16−3＝13（見 gen_wheel.py）。
            String seam = "\uE7F1", back = "\uE7F2";
            StringBuilder sb = new StringBuilder();
            appendBlock(sb, 0xE700, seam, back);
            if (sec >= 0) {
                sb.append(back);
                appendBlock(sb, 0xE710 + 0x10 * sec, seam, back);
            } else if (dir >= 0) {
                sb.append(back);
                appendBlock(sb, 0xE750 + 0x10 * dir, seam, back);     // 預亮：轉了一點，還沒到選中
            }
            Component wheel = Component.text(sb.toString()).font(WHEEL_FONT).color(NamedTextColor.WHITE)
                    .shadowColor(net.kyori.adventure.text.format.ShadowColor.none());
            p.showTitle(Title.title(wheel, Component.empty(),
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(300), Duration.ZERO)));
            p.sendActionBar(line);
        } else {
            p.showTitle(Title.title(Component.empty(), line,
                    Title.Times.times(Duration.ZERO, Duration.ofMillis(300), Duration.ZERO)));
            p.sendActionBar(Component.text(sec < 0 ? "按住右鍵、轉動視角選擇，放開確認（中央＝取消）" : "放開右鍵確認", NamedTextColor.YELLOW));
        }
    }

    /** 一個 2x2 區塊：左上、右上、（退回一排）左下、右下，結尾停在一排寬（32）的位置。 */
    private static void appendBlock(StringBuilder sb, int base, String seam, String back) {
        sb.appendCodePoint(base).append(seam).appendCodePoint(base + 1).append(seam).append(back);
        sb.appendCodePoint(base + 2).append(seam).appendCodePoint(base + 3).append(seam);
    }

    private static double wrap(double a) {
        while (a > 180) a -= 360;
        while (a < -180) a += 360;
        return a;
    }

    private void confirm(Player p) {
        State st = open.get(p.getUniqueId());
        PlayerData d = plugin.data().get(p);
        close(p);
        if (st == null || d == null || st.sector < 0) return;
        String id = d.slots[st.sector];
        if (id.isEmpty()) return;
        long cd = plugin.combat().cooldownLeftMs(p, id);
        if (cd > 0) {
            plugin.combat().hint(p, "冷卻中 " + String.format("%.1f", cd / 1000.0) + " 秒", NamedTextColor.RED);
            return;
        }
        plugin.combat().select(p, id);
    }

    public void close(Player p) {
        State st = open.remove(p.getUniqueId());
        if (st != null && st.task != null) st.task.cancel();
        if (st != null) p.clearTitle();
    }
}
