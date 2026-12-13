package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/** 怪物血量條：準心指到的怪物、或你最近打到的怪物，名字、元素與血量顯示在畫面上方。
 *  打到後 6 秒、移開準心 1.5 秒都沒再碰到，或怪物死亡就收起來。首領有自己的血條，不重複顯示。 */
public final class TargetBarService {
    private static final long SHOW_MS = 6000;
    private static final long LOOK_MS = 1500;
    private static final double LOOK_RANGE = 24;

    private final MagicSurvivalPlugin plugin;
    private final Map<UUID, Entry> bars = new HashMap<>();

    private static final class Entry {
        final BossBar bar;
        UUID target;
        long lastHit;
        long lastLook;

        Entry(BossBar bar, UUID target, long lastHit) {
            this.bar = bar;
            this.target = target;
            this.lastHit = lastHit;
        }
    }

    public TargetBarService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 5L, 5L);
    }

    /** 玩家打到了目標。 */
    public void touch(Player src, LivingEntity target) {
        if (plugin.dungeon() != null && plugin.dungeon().isBoss(target)) {
            hide(src);
            return;
        }
        Entry e = bars.get(src.getUniqueId());
        if (e == null) {
            BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
            e = new Entry(bar, target.getUniqueId(), System.currentTimeMillis());
            bars.put(src.getUniqueId(), e);
            src.showBossBar(bar);
        }
        e.target = target.getUniqueId();
        e.lastHit = System.currentTimeMillis();
        e.lastLook = 0;
        refresh(e, target);
    }

    /** 準心指到了目標（剛打到的那隻優先：打到後 1.5 秒內準心掃過別隻不換）。 */
    private void look(Player src, LivingEntity target) {
        if (plugin.dungeon() != null && plugin.dungeon().isBoss(target)) return;
        long now = System.currentTimeMillis();
        Entry e = bars.get(src.getUniqueId());
        if (e == null) {
            BossBar bar = BossBar.bossBar(Component.empty(), 1f, BossBar.Color.RED, BossBar.Overlay.NOTCHED_10);
            e = new Entry(bar, target.getUniqueId(), 0);
            bars.put(src.getUniqueId(), e);
            src.showBossBar(bar);
        }
        if (!target.getUniqueId().equals(e.target)) {
            if (now - e.lastHit <= LOOK_MS) return;   // 剛打到的那隻先留著，準心掃過別隻不會立刻換掉
            e.target = target.getUniqueId();
            e.lastHit = 0;
        }
        e.lastLook = now;
        refresh(e, target);
    }

    /** 準心指著的怪物（會被方塊擋住）。 */
    private LivingEntity aimed(Player p) {
        if (p.getGameMode() == org.bukkit.GameMode.SPECTATOR) return null;
        var eye = p.getEyeLocation();
        var r = p.getWorld().rayTrace(eye, eye.getDirection(), LOOK_RANGE, org.bukkit.FluidCollisionMode.NEVER, true, 0.35,
                en -> en != p && en instanceof LivingEntity le && !le.isDead() && plugin.damage().isTarget(le)
                        && (le instanceof org.bukkit.entity.Enemy || le.customName() != null));
        return r != null && r.getHitEntity() instanceof LivingEntity le ? le : null;
    }

    private void refresh(Entry e, LivingEntity t) {
        var attr = t.getAttribute(Attribute.MAX_HEALTH);
        double max = attr == null ? Math.max(1, t.getHealth()) : attr.getValue();
        double hp = Math.max(0, t.getHealth());
        String el = plugin.damage().elementOf(t);
        Component name = t.customName() != null ? t.customName() : t.name();
        String tag = el.isEmpty() ? "" : "【" + Elements.name(el) + "】";
        boolean named = !tag.isEmpty() && net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(name).contains(tag);
        Component title = name.append(Component.text(named ? "" : tag, Elements.color(el)))
                .append(Component.text("　" + (int) Math.ceil(hp) + " / " + (int) Math.ceil(max), NamedTextColor.WHITE));
        e.bar.name(title);
        e.bar.progress((float) Math.max(0, Math.min(1, hp / max)));
        e.bar.color(switch (el) {
            case "ice" -> BossBar.Color.BLUE;
            case "earth" -> BossBar.Color.GREEN;
            case "lightning" -> BossBar.Color.YELLOW;
            case "poison" -> BossBar.Color.PURPLE;
            case "summon" -> BossBar.Color.PINK;
            default -> BossBar.Color.RED;
        });
    }

    private void tick() {
        long now = System.currentTimeMillis();
        for (Player p : Bukkit.getOnlinePlayers()) {
            LivingEntity le = aimed(p);
            if (le != null) look(p, le);
        }
        for (Iterator<Map.Entry<UUID, Entry>> it = bars.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Entry> me = it.next();
            Player p = Bukkit.getPlayer(me.getKey());
            Entry e = me.getValue();
            Entity t = Bukkit.getEntity(e.target);
            boolean gone = p == null || !p.isOnline() || (now - e.lastHit > SHOW_MS && now - e.lastLook > LOOK_MS)
                    || !(t instanceof LivingEntity le) || le.isDead() || !le.isValid()
                    || (p.getWorld() != t.getWorld());
            if (gone) {
                if (p != null) p.hideBossBar(e.bar);
                it.remove();
                continue;
            }
            refresh(e, (LivingEntity) t);
        }
    }

    private void hide(Player p) {
        Entry e = bars.remove(p.getUniqueId());
        if (e != null) p.hideBossBar(e.bar);
    }

    public void forget(Player p) {
        hide(p);
    }
}
