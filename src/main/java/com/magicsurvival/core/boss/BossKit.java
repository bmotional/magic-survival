package com.magicsurvival.core.boss;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.BossRegistry;
import com.magicsurvival.core.BossVisual;
import com.magicsurvival.core.Markers;
import com.magicsurvival.core.Status;
import com.magicsurvival.core.Warn;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.IntConsumer;

/**
 * 一隻首領的專屬招式。DungeonService 的 Run 負責場地、血條、死亡、追擊；這裡只負責「出什麼招」。
 * 共用規則（設計書）：預警時間 簡單 1.8 秒／中等 1.5／困難 1.3／夢魘 1.0；本體招式＝紅色圓盤或長條（Warn，預設首領傷害樣式）；
 * 場地危險物＝由外往內收縮的圈；命中時紫色粒子；旁白一律第三人稱。
 */
public abstract class BossKit {
    protected final BossArena a;
    protected final MagicSurvivalPlugin plugin;
    protected final ThreadLocalRandom rnd = ThreadLocalRandom.current();
    private static final int[] WARN = {36, 30, 26, 20};

    protected BossKit(BossArena a) {
        this.a = a;
        this.plugin = a.plugin();
    }

    // ───────── 生命週期 ─────────
    /** 開打時呼叫一次。 */
    public void start() {}
    /** 每 4 tick，首領沒在施法時呼叫：決定下一招。 */
    public abstract void decide(List<Player> in, Player near, double dist, long now);
    /** 每 4 tick 都會呼叫（施法中也會）：場地機制、階段判斷、持續效果。 */
    public void field(List<Player> in, long now) {}
    /** 戰鬥結束（勝、敗、放棄、中止）時呼叫；特效零件由 Fx 統一清掉。 */
    public void stop() {}
    /** 首領倒下時呼叫（在清場之前）：死亡演出、旁白。 */
    public void onDeath(List<Player> in) {}
    /** 首領受到的傷害倍率；0 以下＝無敵（取消這次傷害）。 */
    public double takenMult(Player src) { return 1.0; }
    /** 玩家打中首領或首領的召喚物時呼叫（element 是傷害的元素；燃燒跳傷算 fire）。 */
    public void onPlayerHit(Player src, LivingEntity target, double amount, String element) {}
    /** 這個實體是不是這隻首領的召喚物（小怪、戰旗）：打它也算首領戰。 */
    public boolean owns(org.bukkit.entity.Entity e) { return false; }
    /** 這個實體是首領的弱點判定時回傳傷害倍率（例如 1.5）；不是就回傳 0。 */
    public double weakMult(org.bukkit.entity.Entity e) { return 0; }
    /** 首領有沒有弱點判定。 */
    public boolean hasWeakPoint() { return false; }
    /** 首領是否會自己追擊（false＝站著不動，招式自己移動）。 */
    public boolean chases() { return true; }

    // ───────── 難度與數值 ─────────
    protected int diff() { return a.difficulty(); }
    protected boolean easy() { return a.difficulty() == 0; }
    protected boolean hard() { return a.difficulty() >= 2; }
    protected boolean nightmare() { return a.difficulty() >= 3; }
    /** 預警時間（tick）。 */
    protected int warn() { return WARN[Math.max(0, Math.min(3, a.difficulty()))]; }

    /** 階級傷害倍率【草稿】：白 1.0／藍 1.2／紅 1.5／金 1.8。 */
    protected double tierMult() {
        var b = BossRegistry.find(a.bossId());
        String t = b == null ? "白" : b.tier();
        return switch (t) { case "藍" -> 1.2; case "紅" -> 1.5; case "金" -> 1.8; default -> 1.0; };
    }

    protected double dmg(double base) { return base * tierMult(); }

    // ───────── 施法與排程（全部登記在 Fx，戰鬥結束自動取消） ─────────
    /** 進入施法狀態 ticks 個 tick（期間不追擊、不出別的招）。 */
    protected void cast(int ticks) {
        a.casting(true);
        a.unlock(ticks);
    }

    protected boolean alive() { return a.boss() != null && !a.boss().isDead(); }

    protected BukkitTask later(long ticks, Runnable r) {
        return a.fx().task(new BukkitRunnable() {
            @Override public void run() { if (alive()) r.run(); }
        }.runTaskLater(plugin, Math.max(1, ticks)));
    }

    /** 每 period tick 跑一次 body(第幾次)，共 count 次；首領死亡就停。 */
    protected BukkitTask loop(long delay, long period, int count, IntConsumer body) {
        return a.fx().task(new BukkitRunnable() {
            int k = 0;
            @Override public void run() {
                if (!alive() || k >= count) { cancel(); return; }
                body.accept(k++);
            }
        }.runTaskTimer(plugin, Math.max(0, delay), Math.max(1, period)));
    }

    // ───────── 預警標示（2026-12-13：改用 Warn 的敵方預警，不再和玩家技能共用橘色圈） ─────────
    /** 圓形預警，預設「首領傷害」樣式（紅、鋸齒邊），附倒數填色。 */
    protected ItemDisplay disc(Location c, double r, long ticks) { return disc(Warn.Kind.BOSS_DMG, c, r, ticks); }

    protected ItemDisplay disc(Warn.Kind k, Location c, double r, long ticks) {
        Location g = c.clone(); g.setY(a.center().getY());
        Warn.Mark m = Warn.disc(plugin, k, g, r, (int) ticks);
        a.fx().track(m.edge);
        if (m.fill != null) a.fx().track(m.fill);
        Markers.removeLater(plugin, m.edge, ticks);
        return m.edge;
    }

    /** 長條：從 from 沿 dir 延伸 len 格，寬 width（預設「首領傷害」樣式）。 */
    protected ItemDisplay line(Location from, Vector dir, double len, double width, long ticks) {
        return line(Warn.Kind.BOSS_DMG, from, dir, len, width, ticks);
    }

    protected ItemDisplay line(Warn.Kind k, Location from, Vector dir, double len, double width, long ticks) {
        Vector d = flat(dir);
        Location mid = from.clone().add(d.clone().multiply(len / 2));
        mid.setY(a.center().getY());
        Warn.Mark m = Warn.box(plugin, k, mid, width, len, yawOf(d), (int) ticks);
        a.fx().track(m.edge);
        if (m.fill != null) a.fx().track(m.fill);
        Markers.removeLater(plugin, m.edge, ticks);
        return m.edge;
    }

    /** 文字提示（畫面上方警示列）：招式名＋類型，target 會看到「▶ 瞄準你」。 */
    protected void warnText(Warn.Kind k, String name, long ticks, Player target) {
        Warn.say(plugin, a.inside(), k, name, (int) ticks, target);
    }

    /** 扇形預警（紅色粒子描邊＋內部稀疏填點），ticks 內每 3 tick 畫一次。 */
    protected void cone(Location origin, Vector fwd, double r, double halfDeg, long ticks) {
        final Location o = origin.clone(); o.setY(a.center().getY() + 0.15);
        final Vector f = flat(fwd);
        loop(0, 3, (int) Math.max(1, ticks / 3), k -> drawCone(o, f, r, halfDeg, Color.RED));
    }

    protected void drawCone(Location o, Vector f, double r, double halfDeg, Color col) {
        World w = o.getWorld();
        double base = Math.atan2(f.getZ(), f.getX()), h = Math.toRadians(halfDeg);
        Particle.DustOptions dust = new Particle.DustOptions(col, 1.5f);
        for (double d = 1; d <= r; d += 0.8) {
            for (int s = -1; s <= 1; s += 2) {
                double ang = base + s * h;
                w.spawnParticle(Particle.DUST, o.getX() + Math.cos(ang) * d, o.getY(), o.getZ() + Math.sin(ang) * d, 1, 0, 0, 0, 0, dust);
            }
        }
        int n = (int) Math.max(6, r * halfDeg / 12);
        for (int i = 0; i <= n; i++) {
            double ang = base - h + 2 * h * i / n;
            w.spawnParticle(Particle.DUST, o.getX() + Math.cos(ang) * r, o.getY(), o.getZ() + Math.sin(ang) * r, 1, 0, 0, 0, 0, dust);
            w.spawnParticle(Particle.DUST, o.getX() + Math.cos(ang) * r * 0.55, o.getY(), o.getZ() + Math.sin(ang) * r * 0.55, 1, 0, 0, 0, 0,
                    new Particle.DustOptions(col, 0.9f));
        }
    }

    /** 場地危險物預警：外圈固定、內圈由外往中心收縮，收到中心就生效。 */
    protected void shrink(Location c, double r, long ticks, Color col) {
        final Location o = c.clone(); o.setY(a.center().getY());
        final int n = (int) Math.max(1, ticks / 2);
        loop(0, 2, n, k -> {
            ring(o, r, col, 1.4f);
            ring(o, r * (1.0 - (double) k / n), col, 1.0f);
        });
    }

    protected void ring(Location c, double r, Color col, float size) {
        if (r < 0.3) return;
        World w = c.getWorld();
        int n = (int) Math.max(8, r * 7);
        Particle.DustOptions dust = new Particle.DustOptions(col, size);
        for (int i = 0; i < n; i++) {
            double ang = 2 * Math.PI * i / n;
            w.spawnParticle(Particle.DUST, c.getX() + Math.cos(ang) * r, c.getY() + 0.15, c.getZ() + Math.sin(ang) * r, 1, 0, 0, 0, 0, dust);
        }
    }

    /** 命中特效：紫色粒子（設計書：首領本體命中一律紫色）。 */
    protected void hitFx(Location l) {
        l.getWorld().spawnParticle(Particle.DUST, l.clone().add(0, 1, 0), 14, 0.35, 0.5, 0.35, 0,
                new Particle.DustOptions(Color.fromRGB(170, 60, 230), 1.6f));
        l.getWorld().spawnParticle(Particle.WITCH, l.clone().add(0, 1, 0), 6, 0.3, 0.4, 0.3, 0.02);
    }

    protected static final Color POISON = Color.fromRGB(140, 255, 40);
    protected static final Color FIRE = Color.fromRGB(255, 110, 30);
    protected static final Color ICE = Color.fromRGB(170, 230, 255);
    protected static final Color GOLD = Color.fromRGB(255, 210, 60);
    protected static final Color DEATH = Color.fromRGB(40, 50, 110);
    protected static final Color WHITE = Color.fromRGB(240, 240, 255);

    // ───────── 幾何 ─────────
    protected static Vector flat(Vector v) {
        Vector d = v.clone().setY(0);
        if (d.lengthSquared() < 1e-6) d = new Vector(0, 0, 1);
        return d.normalize();
    }

    protected static float yawOf(Vector d) { return (float) Math.toDegrees(Math.atan2(-d.getX(), d.getZ())); }

    protected static Vector dirTo(Location from, Location to) {
        return flat(to.toVector().subtract(from.toVector()));
    }

    protected static double dxz(Location p, Location q) { return Math.hypot(p.getX() - q.getX(), p.getZ() - q.getZ()); }

    protected static Vector rotate(Vector v, double deg) {
        double r = Math.toRadians(deg), c = Math.cos(r), s = Math.sin(r);
        return new Vector(v.getX() * c - v.getZ() * s, 0, v.getX() * s + v.getZ() * c);
    }

    protected Vector facing() {
        Location l = a.boss().getLocation();
        double yaw = Math.toRadians(l.getYaw());
        return new Vector(-Math.sin(yaw), 0, Math.cos(yaw));
    }

    protected boolean inCone(Location o, Vector f, Location p, double r, double halfDeg) {
        double dx = p.getX() - o.getX(), dz = p.getZ() - o.getZ();
        double d = Math.hypot(dx, dz);
        if (d > r) return false;
        if (d < 1.2) return true;
        Vector ff = flat(f);
        double cos = (dx * ff.getX() + dz * ff.getZ()) / d;
        return cos >= Math.cos(Math.toRadians(halfDeg));
    }

    protected boolean onLine(Location from, Vector dir, double len, double halfW, Location p) {
        Vector d = flat(dir);
        double rx = p.getX() - from.getX(), rz = p.getZ() - from.getZ();
        double along = rx * d.getX() + rz * d.getZ(), perp = Math.abs(rx * d.getZ() - rz * d.getX());
        return along >= -0.5 && along <= len && perp <= halfW;
    }

    protected List<Player> inCone(List<Player> in, Location o, Vector f, double r, double halfDeg) {
        List<Player> out = new ArrayList<>();
        for (Player p : in) if (inCone(o, f, p.getLocation(), r, halfDeg)) out.add(p);
        return out;
    }

    protected Player random(List<Player> in) { return in.isEmpty() ? null : in.get(rnd.nextInt(in.size())); }

    /** 到牆／柱子之前的直線距離（最多 maxLen）。 */
    protected double clearDist(Location from, Vector dir, double maxLen) {
        Vector d = flat(dir);
        World w = from.getWorld();
        double y = a.center().getY();
        for (double s = 1; s <= maxLen; s += 0.5) {
            double x = from.getX() + d.getX() * s, z = from.getZ() + d.getZ() * s;
            if (Math.abs(x - a.center().getX()) > a.half() - 1.5 || Math.abs(z - a.center().getZ()) > a.half() - 1.5) return s - 0.5;
            if (w.getBlockAt((int) Math.floor(x), (int) Math.floor(y + 1.2), (int) Math.floor(z)).getType().isSolid()) return s - 0.5;
        }
        return maxLen;
    }

    // ───────── 命中與效果 ─────────
    protected void hit(Player p, double base, String move) {
        a.hurt(p, dmg(base), move, false);
        hitFx(p.getLocation());
    }

    protected void fieldHit(Player p, double base, String move) {
        a.hurt(p, dmg(base), move, true);
    }

    protected void slow(Player p, int ticks, int amp) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, ticks, amp, false, false, true));
    }

    /** 模糊：視野變暗。 */
    protected void blur(Player p, int ticks) {
        p.addPotionEffect(new PotionEffect(PotionEffectType.DARKNESS, ticks + 20, 0, false, false, true));
    }

    protected void pull(Player p, Location to, double strength) {
        Vector v = to.toVector().subtract(p.getLocation().toVector()).setY(0);
        if (v.lengthSquared() < 0.8) return;
        p.setVelocity(v.normalize().multiply(strength).setY(0.08));
    }

    protected void launch(Player p, double up) {
        Vector v = p.getVelocity();
        p.setVelocity(new Vector(v.getX(), up, v.getZ()));
    }

    protected void stun(Player p, int ticks, String reason) { Status.stun(plugin, p, ticks, reason); }

    protected void freeze(Player p, int ticks, String reason) {
        if (Status.hold(plugin, p, ticks, "§b§l凍結！", reason))
            p.getWorld().spawnParticle(Particle.SNOWFLAKE, p.getLocation().add(0, 1, 0), 30, 0.4, 0.8, 0.4, 0.02);
    }

    protected void silence(Player p, int ticks) { Status.silence(p, ticks); }

    protected void vulnerable(Player p, long ms, double mult) {
        Status.vulnerable(p, ms, mult);
        p.sendActionBar(Component.text("易傷：受到的傷害增加", NamedTextColor.RED));
    }

    /** 持續傷害（中毒、燃燒、寒氣…）：每秒 perSec，共 seconds 秒；同名效果重複上身只刷新時間。 */
    private final Map<String, Long> dotUntil = new HashMap<>();

    protected void dot(Player p, String move, double perSec, int seconds, Color col) {
        String key = p.getUniqueId() + "|" + move;
        long until = System.currentTimeMillis() + seconds * 1000L;
        boolean running = dotUntil.getOrDefault(key, 0L) > System.currentTimeMillis();
        dotUntil.put(key, until);
        if (running) return;
        a.fx().task(new BukkitRunnable() {
            @Override public void run() {
                if (!alive() || !p.isOnline() || p.isDead() || System.currentTimeMillis() > dotUntil.getOrDefault(key, 0L)) { cancel(); return; }
                a.hurt(p, dmg(perSec), move, false);
                p.getWorld().spawnParticle(Particle.DUST, p.getLocation().add(0, 1, 0), 6, 0.3, 0.5, 0.3, 0, new Particle.DustOptions(col, 1.2f));
            }
        }.runTaskTimer(plugin, 20L, 20L));
    }

    protected void poison(Player p, int seconds) { dot(p, "中毒", 0.6, seconds, POISON); }

    protected void burn(Player p, int seconds) { dot(p, "燃燒", 0.7, seconds, FIRE); p.setFireTicks(Math.max(p.getFireTicks(), 20)); }

    /** 疊層（寒霜、石化…）：每次 +1，滿 max 層觸發 onFull 並歸零；decayMs 沒再疊就清空。 */
    protected final class Stacks {
        private final Map<UUID, int[]> n = new HashMap<>();
        private final Map<UUID, Long> last = new HashMap<>();
        final int max; final long decayMs; final String name;
        Stacks(String name, int max, long decayMs) { this.name = name; this.max = max; this.decayMs = decayMs; }

        /** 回傳是否疊滿。 */
        boolean add(Player p) {
            long now = System.currentTimeMillis();
            UUID id = p.getUniqueId();
            if (now - last.getOrDefault(id, 0L) > decayMs) n.remove(id);
            last.put(id, now);
            int[] c = n.computeIfAbsent(id, k -> new int[1]);
            c[0]++;
            if (c[0] >= max) { c[0] = 0; p.sendActionBar(Component.text(name + "疊滿了！", NamedTextColor.AQUA)); return true; }
            p.sendActionBar(Component.text(name + " " + c[0] + "／" + max, NamedTextColor.AQUA));
            return false;
        }

        int get(Player p) {
            if (System.currentTimeMillis() - last.getOrDefault(p.getUniqueId(), 0L) > decayMs) return 0;
            int[] c = n.get(p.getUniqueId());
            return c == null ? 0 : c[0];
        }
    }

    /** 頭頂光環（擇殺標記、嗜血冠冕）：ticks 內每 4 tick 畫一圈。 */
    protected void halo(Player p, long ticks, Color col) {
        loop(0, 4, (int) Math.max(1, ticks / 4), k -> {
            if (!p.isOnline()) return;
            Location h = p.getLocation().add(0, 2.4, 0);
            for (int i = 0; i < 10; i++) {
                double ang = 2 * Math.PI * i / 10 + k * 0.3;
                p.getWorld().spawnParticle(Particle.DUST, h.getX() + Math.cos(ang) * 0.5, h.getY(), h.getZ() + Math.sin(ang) * 0.5, 1, 0, 0, 0, 0,
                        new Particle.DustOptions(col, 1.2f));
            }
        });
    }

    // ───────── 顯示實體零件（長矛、戰旗、火盆…） ─────────
    protected ItemDisplay prop(Location at, Material mat, double scale, float yaw, float pitchDeg) {
        Location l = at.clone(); l.setYaw(0); l.setPitch(0);
        ItemDisplay d = l.getWorld().spawn(l, ItemDisplay.class, e -> {
            e.setItemStack(new ItemStack(mat));
            e.setBrightness(new Display.Brightness(15, 15));
            e.setTransformation(new Transformation(new Vector3f(),
                    new Quaternionf().rotateY((float) Math.toRadians(-yaw)).rotateX((float) Math.toRadians(pitchDeg)),
                    new Vector3f((float) scale, (float) scale, (float) scale), new Quaternionf()));
            e.setTeleportDuration(2);
            e.setPersistent(false);
        });
        return a.fx().track(d);
    }

    // ───────── 召喚物（亡者、螃蟹、戰旗）：AI 關閉，由招式自己驅動；死亡不掉落 ─────────
    protected <T extends org.bukkit.entity.Mob> T summon(Class<T> type, Location at, double hp, double scale, String name) {
        T m = at.getWorld().spawn(at, type, e -> {      // 預設生成原因是 CUSTOM，堡壘的生怪阻擋不會擋
            e.setAI(false);
            e.setSilent(true);
            e.setPersistent(false);
            e.setRemoveWhenFarAway(false);
            e.setCanPickupItems(false);
            if (e instanceof org.bukkit.entity.Zombie z) { z.setShouldBurnInDay(false); z.setBaby(false); }
            if (e instanceof org.bukkit.entity.AbstractSkeleton s) s.setShouldBurnInDay(false);
            var sc = e.getAttribute(org.bukkit.attribute.Attribute.SCALE);
            if (sc != null) sc.setBaseValue(scale);
            var mh = e.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
            if (mh != null) { mh.setBaseValue(Math.min(1000, hp)); e.setHealth(Math.min(1000, hp)); }
            if (e.getEquipment() != null) e.getEquipment().clear();
            if (name != null) { e.customName(Component.text(name, NamedTextColor.GRAY)); e.setCustomNameVisible(true); }
        });
        a.fx().track(m);
        plugin.damage().markTarget(m);
        plugin.damage().setElement(m, com.magicsurvival.core.Elements.ofBoss(a.bossId()));
        return m;
    }

    /** 召喚物往目標走一步（貼地、不穿牆）。 */
    protected void stepToward(org.bukkit.entity.Mob m, Location target, double speed) {
        Location l = m.getLocation();
        Vector d = target.toVector().subtract(l.toVector()).setY(0);
        double len = d.length();
        if (len < 0.05) return;
        d.multiply(Math.min(speed, len) / len);
        double nx = l.getX() + d.getX(), nz = l.getZ() + d.getZ();
        World w = l.getWorld();
        int by = (int) Math.floor(l.getY()) + 1;
        double floor = l.getY();
        for (int y = by; y >= by - 4; y--) {
            if (w.getBlockAt((int) Math.floor(nx), y, (int) Math.floor(nz)).getType().isSolid()) { floor = y + 1; break; }
        }
        if (floor - l.getY() > 1.1) return;
        if (w.getBlockAt((int) Math.floor(nx), (int) Math.floor(floor + 0.5), (int) Math.floor(nz)).getType().isSolid()) return;
        Location to = new Location(w, nx, floor, nz, yawOf(d), 0);
        m.teleport(to);
    }

    protected Player nearestTo(Location l, double max) {
        Player best = null;
        double bd = max;
        for (Player p : a.inside()) {
            double d = dxz(p.getLocation(), l);
            if (d < bd) { bd = d; best = p; }
        }
        return best;
    }

    /** 首領回血（比例；上限 cap＝最大生命的比例）。 */
    protected void healBoss(double frac, double cap) {
        var b = a.boss();
        if (b == null || b.isDead()) return;
        double max = b.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH).getValue();
        double to = Math.min(max * cap, b.getHealth() + max * frac);
        if (to > b.getHealth()) b.setHealth(to);
    }

    // ───────── 旁白與聲音 ─────────
    protected void say(String s) { a.narrate(s); }

    protected void sound(Location l, Sound s, float vol, float pitch) { l.getWorld().playSound(l, s, vol, pitch); }

    protected void act(String action) { BossVisual.act(a.boss(), action); }

    protected Location bossLoc() { return a.boss().getLocation(); }

    protected Location ground(Location l) { Location g = l.clone(); g.setY(a.center().getY()); return g; }

    /** 競技場內隨機一點（離牆至少 margin 格）。 */
    protected Location randomSpot(double margin) {
        double lim = a.half() - margin;
        Location c = a.center();
        for (int i = 0; i < 12; i++) {
            Location l = c.clone().add((rnd.nextDouble() * 2 - 1) * lim, 0, (rnd.nextDouble() * 2 - 1) * lim);
            Location g = a.groundNear(l, 0, 0.1);
            if (g != null) return g;
        }
        return c.clone();
    }

    /** 地面區域（毒池、腐地、火區…）：ticks 內每 10 tick 畫一次粒子，並對範圍內的玩家執行 each。 */
    protected void zone(Location c, double r, int ticks, Color col, java.util.function.Consumer<Player> each) {
        loop(0, 10, Math.max(1, ticks / 10), k -> {
            int n = (int) Math.max(6, r * r * 1.5);
            for (int i = 0; i < n; i++) {
                double ang = rnd.nextDouble() * Math.PI * 2, d = Math.sqrt(rnd.nextDouble()) * r;
                c.getWorld().spawnParticle(Particle.DUST, c.getX() + Math.cos(ang) * d, c.getY() + 0.15, c.getZ() + Math.sin(ang) * d, 1, 0, 0, 0, 0,
                        new Particle.DustOptions(col, 1.4f));
            }
            for (Player p : a.near(c, r)) each.accept(p);
        });
    }

    /** 同 meleeCone，命中的人再執行 extra（中毒、減速…）。 */
    protected void meleeCone(String move, double base, double r, double halfDeg, double knock, int windup, java.util.function.Consumer<Player> extra) {
        cast(windup + 6);
        act("melee");
        Location o = bossLoc().clone();
        Player t = a.nearest();
        Vector f = t == null ? facing() : dirTo(o, t.getLocation());
        a.face(o.clone().add(f));
        cone(o, f, r + a.bodyRadius(), halfDeg, windup);
        later(windup, () -> {
            for (Player p : inCone(a.inside(), bossLoc(), f, r + a.bodyRadius(), halfDeg)) {
                hit(p, base, move);
                if (knock > 0) a.knock(p, bossLoc(), knock);
                extra.accept(p);
            }
        });
    }

    /** 本體在面前的近戰：扇形 r、角度 halfDeg（短預警 0.5 秒，紅色扇形）。 */
    protected void meleeCone(String move, double base, double r, double halfDeg, double knock, int windup) {
        cast(windup + 6);
        act("melee");
        Location o = bossLoc().clone();
        Player t = a.nearest();
        Vector f = t == null ? facing() : dirTo(o, t.getLocation());
        a.face(o.clone().add(f));
        cone(o, f, r + a.bodyRadius(), halfDeg, windup);
        later(windup, () -> {
            for (Player p : inCone(a.inside(), bossLoc(), f, r + a.bodyRadius(), halfDeg)) {
                hit(p, base, move);
                if (knock > 0) a.knock(p, bossLoc(), knock);
            }
        });
    }
}
