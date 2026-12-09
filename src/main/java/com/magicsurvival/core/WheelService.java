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

/** 右鍵輪盤（切換模式）：右鍵開啟 → 轉動視角選擇 → 再按右鍵確認，中央＝取消。 */
public class WheelService {
    private static final double DEAD_ZONE = 8.0;
    private static final String[] ARROW = {"↑", "→", "↓", "←"};

    private final MagicSurvivalPlugin plugin;
    private final Map<UUID, State> open = new HashMap<>();

    private static final class State {
        final float yaw0, pitch0;
        int sector = -1;
        BukkitRunnable task;
        State(float y, float p) { yaw0 = y; pitch0 = p; }
    }

    public WheelService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    public boolean isOpen(Player p) {
        return open.containsKey(p.getUniqueId());
    }

    public void toggle(Player p) {
        if (isOpen(p)) confirm(p);
        else open(p);
    }

    private void open(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null || d.element.isEmpty()) return;
        boolean any = false;
        for (String s : d.slots) if (!s.isEmpty()) any = true;
        if (!any) {
            plugin.combat().hint(p, "還沒裝備技能：按 Q 開技能介面", NamedTextColor.RED);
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
                update(p, d, st);
            }
        };
        st.task.runTaskTimer(plugin, 0L, 2L);
        open.put(p.getUniqueId(), st);
    }

    private void update(Player p, PlayerData d, State st) {
        double dy = wrap(p.getLocation().getYaw() - st.yaw0);
        double dp = p.getLocation().getPitch() - st.pitch0;
        int sec = -1;
        if (Math.hypot(dy, dp) >= DEAD_ZONE) {
            sec = Math.abs(dy) > Math.abs(dp) ? (dy > 0 ? 1 : 3) : (dp > 0 ? 2 : 0);
        }
        st.sector = sec;
        Component line = Component.empty();
        for (int i = 0; i < 4; i++) {
            Skills.Def def = d.slots[i].isEmpty() ? null : Skills.get(d.slots[i]);
            String name = def == null ? "（空）" : def.name();
            boolean sel = i == sec;
            Component part = Component.text(ARROW[i] + " " + name + "   ",
                    sel ? NamedTextColor.GOLD : (def == null ? NamedTextColor.DARK_GRAY : NamedTextColor.GRAY));
            if (sel) part = part.decorate(net.kyori.adventure.text.format.TextDecoration.BOLD);
            line = line.append(part);
        }
        p.showTitle(Title.title(Component.empty(), line,
                Title.Times.times(Duration.ZERO, Duration.ofMillis(300), Duration.ZERO)));
        p.sendActionBar(Component.text(sec < 0 ? "轉動視角選擇，再按右鍵確認（中央＝取消）" : "再按右鍵確認", NamedTextColor.YELLOW));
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
        plugin.combat().select(p, id);
    }

    public void close(Player p) {
        State st = open.remove(p.getUniqueId());
        if (st != null && st.task != null) st.task.cancel();
        if (st != null) p.clearTitle();
    }
}
