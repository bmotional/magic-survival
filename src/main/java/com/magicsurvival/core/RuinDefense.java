package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 祭壇的塔防「守護聖火」：怪物從幾個入口走向中央的聖火，玩家用共用的「火種」擺防禦。
 * 引路：準備階段地上畫出每個入口到聖火的路線，入口上方標「怪物從這裡來」。
 */
final class RuinDefense extends RuinRun {
    static final int FLAME_HP = 100;

    /** 防禦：火種價格、名字、圖示、說明。 */
    record Kind(String id, String name, int cost, Material icon, String el, String desc) { }

    static final List<Kind> KINDS = List.of(
            new Kind("barricade", "石路障", 10, Material.MOSSY_COBBLESTONE, "", "擋住路，怪會繞路或打它（耐久 20）"),
            new Kind("spike", "地刺陷阱", 15, Material.DRIPSTONE_BLOCK, "earth", "踩在上面的怪每秒受傷"),
            new Kind("frost", "冰霜圖騰", 20, Material.PACKED_ICE, "ice", "5 格內的怪緩速，並受少量傷害"),
            new Kind("fire", "火焰圖騰", 25, Material.MAGMA_BLOCK, "fire", "4 格內的怪每秒燃燒受傷"),
            new Kind("poison", "毒霧圖騰", 25, Material.MOSS_BLOCK, "poison", "4 格內放毒霧，持續傷害"),
            new Kind("thunder", "雷霆圖騰", 30, Material.LIGHTNING_ROD, "lightning", "每 2 秒雷擊，連鎖打 7 格內最多 3 隻"));

    static final class Def {
        final Kind kind;
        final int x, y, z;
        final UUID owner;
        int hp = 20;
        final List<int[]> blocks = new ArrayList<>();
        Def(Kind kind, int x, int y, int z, UUID owner) { this.kind = kind; this.x = x; this.y = y; this.z = z; this.owner = owner; }
        Location center(org.bukkit.World w) { return new Location(w, x + 0.5, y, z + 0.5); }
    }

    private String map;
    private int fx, fy, fz;
    private Location flame;
    private final List<Location> gates = new ArrayList<>();
    private int flameHp = FLAME_HP;
    private int embers = 40;
    private int wave = 0;
    private int wavesCleared = 0;
    private long waveAt;
    private boolean inWave;
    private final Set<UUID> waveMobs = new HashSet<>();
    private final Map<UUID, Integer> tierOf = new HashMap<>();
    private final List<Def> defs = new ArrayList<>();
    private RuinBoss boss;
    private BossBar bar;
    private final Set<UUID> viewers = new HashSet<>();
    private boolean totemHitting;
    private final List<TextDisplay> gateLabels = new ArrayList<>();
    private long nextPath, nextTotem, lastBossHit;

    RuinDefense(RuinService svc, RuinService.Building b, int diff, int slot) {
        super(svc, b, diff, slot);
    }

    @Override String title() { return "守護聖火"; }

    private int waves() { return RuinService.WAVES[diff]; }

    // ------------------------------------------------------------ 工具

    private static NamespacedKey key(MagicSurvivalPlugin plugin) { return new NamespacedKey(plugin, "ruin_tool"); }

    static boolean isTool(MagicSurvivalPlugin plugin, ItemStack it) {
        if (it == null || it.getType() != Material.BLAZE_ROD || !it.hasItemMeta()) return false;
        return it.getItemMeta().getPersistentDataContainer().has(key(plugin), PersistentDataType.BYTE);
    }

    private ItemStack tool() {
        ItemStack it = new ItemStack(Material.BLAZE_ROD);
        it.editMeta(m -> {
            m.displayName(Component.text("聖火守護之杖", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
            m.lore(List.of(Component.text("右鍵打開建造選單", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                    Component.text("防禦會蓋在你看著的地面（或腳下）", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
            m.getPersistentDataContainer().set(key(plugin), PersistentDataType.BYTE, (byte) 1);
        });
        return it;
    }

    private void takeTool(Player p) { takeTool(plugin, p); }

    /** 收走身上（含副手、游標）所有聖火守護之杖。 */
    static void takeTool(MagicSurvivalPlugin plugin, Player p) {
        ItemStack[] c = p.getInventory().getContents();
        for (int i = 0; i < c.length; i++) if (isTool(plugin, c[i])) p.getInventory().setItem(i, null);
        if (isTool(plugin, p.getItemOnCursor())) p.setItemOnCursor(null);
    }

    /** 不在這一場的人看不到這一場的血條。 */
    @Override
    void hideBars(Player p) {
        if (bar != null) p.hideBossBar(bar);
        viewers.remove(p.getUniqueId());
        if (boss != null) boss.hide(p);
    }

    // ------------------------------------------------------------ 地圖

    @Override
    void build() {
        String[] maps = {"plain", "canyon", "court"};
        map = maps[svc.rng.nextInt(maps.length)];
        fx = base.getBlockX();
        fy = base.getBlockY();
        fz = base.getBlockZ() + (map.equals("court") ? 12 : 0);
        int bx = base.getBlockX(), bz = base.getBlockZ(), y = fy;
        track(bx - 26, y - 1, bz - 30, bx + 26, y + 10, bz + 30);
        clearBox(boxes.get(boxes.size() - 1));
        Material fl = Material.STONE_BRICKS, wall = RuinShell.wall(element, Material.POLISHED_ANDESITE), lt = RuinShell.light(element);
        switch (map) {
            case "plain" -> {
                for (int dx = -24; dx <= 24; dx++) for (int dz = -24; dz <= 24; dz++) {
                    double d = Math.sqrt(dx * dx + dz * dz);
                    if (d <= 22) set(bx + dx, y, bz + dz, (dx * dx + dz * dz) % 7 == 0 ? Material.MOSSY_STONE_BRICKS : fl);
                    else if (d <= 23.2) {
                        set(bx + dx, y, bz + dz, fl);
                        boolean gate = (Math.abs(dx) <= 1) || (Math.abs(dz) <= 1);
                        if (!gate) for (int h = 1; h <= 3; h++) set(bx + dx, y + h, bz + dz, h == 3 && (dx + dz) % 5 == 0 ? lt : wall);
                    }
                }
                for (int k = 0; k < 8; k++) {
                    double a = Math.PI / 8 + k * Math.PI / 4;
                    int px = bx + (int) Math.round(Math.cos(a) * 13), pz = bz + (int) Math.round(Math.sin(a) * 13);
                    for (int h = 1; h <= 4; h++) set(px, y + h, pz, h == 4 ? lt : Material.CHISELED_STONE_BRICKS);
                }
                gates.add(new Location(w, bx + 0.5, y + 1, bz - 20 + 0.5));
                gates.add(new Location(w, bx + 20 + 0.5, y + 1, bz + 0.5));
                gates.add(new Location(w, bx + 0.5, y + 1, bz + 20 + 0.5));
                gates.add(new Location(w, bx - 20 + 0.5, y + 1, bz + 0.5));
            }
            case "canyon" -> {
                for (int dx = -8; dx <= 8; dx++) for (int dz = -27; dz <= 27; dz++) {
                    set(bx + dx, y, bz + dz, Math.abs(dx) == 8 ? wall : fl);
                    if (Math.abs(dx) == 8) for (int h = 1; h <= 8; h++) set(bx + dx, y + h, bz + dz, h == 4 && dz % 6 == 0 ? lt : wall);
                    if (Math.abs(dz) == 27 && Math.abs(dx) > 1) for (int h = 1; h <= 8; h++) set(bx + dx, y + h, bz + dz, wall);
                }
                // 兩側的岩石讓路變彎
                for (int dz : new int[]{-14, 14}) for (int dx = -7; dx <= -2; dx++) for (int h = 1; h <= 2; h++) set(bx + dx, y + h, bz + dz, Material.COBBLESTONE);
                for (int dz : new int[]{-8, 8}) for (int dx = 2; dx <= 7; dx++) for (int h = 1; h <= 2; h++) set(bx + dx, y + h, bz + dz, Material.COBBLESTONE);
                gates.add(new Location(w, bx + 0.5, y + 1, bz - 25 + 0.5));
                gates.add(new Location(w, bx + 0.5, y + 1, bz + 25 + 0.5));
            }
            default -> {
                for (int dx = -21; dx <= 21; dx++) for (int dz = -21; dz <= 21; dz++) {
                    boolean edge = Math.abs(dx) == 21 || Math.abs(dz) == 21;
                    set(bx + dx, y, bz + dz, edge ? wall : ((dx + dz) % 9 == 0 ? Material.CRACKED_STONE_BRICKS : fl));
                    if (!edge) continue;
                    boolean gate = (dz == -21 && Math.abs(dx) <= 1) || (Math.abs(dx) == 21 && Math.abs(dz) <= 1);
                    if (!gate) for (int h = 1; h <= 4; h++) set(bx + dx, y + h, bz + dz, h == 4 && (dx + dz) % 6 == 0 ? lt : wall);
                }
                // 高台：在聖火旁，玩家可以站上去打
                for (int dx = 8; dx <= 13; dx++) for (int dz = 0; dz <= 5; dz++) for (int h = 1; h <= 3; h++) set(bx + dx, y + h, bz + dz, Material.STONE_BRICKS);
                for (int dx = 8; dx <= 9; dx++) {
                    for (int h = 1; h <= 2; h++) set(bx + dx, y + h, bz + 6, Material.STONE_BRICKS);
                    set(bx + dx, y + 1, bz + 7, Material.STONE_BRICKS);
                }
                // 廢墟殘牆
                for (int dx = -14; dx <= -9; dx++) for (int h = 1; h <= 2; h++) set(bx + dx, y + h, bz - 6, Material.MOSSY_STONE_BRICKS);
                for (int dz = -12; dz <= -8; dz++) for (int h = 1; h <= 2; h++) set(bx + 6, y + h, bz + dz, Material.MOSSY_STONE_BRICKS);
                gates.add(new Location(w, bx + 0.5, y + 1, bz - 19 + 0.5));
                gates.add(new Location(w, bx + 19 + 0.5, y + 1, bz + 0.5));
                gates.add(new Location(w, bx - 19 + 0.5, y + 1, bz + 0.5));
            }
        }
        // 聖火：石台上的火
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++) set(fx + dx, fy + 1, fz + dz, Material.CHISELED_STONE_BRICKS);
        set(fx, fy + 2, fz, Material.NETHERRACK);
        set(fx, fy + 3, fz, Material.FIRE);
        flame = new Location(w, fx + 0.5, fy + 2, fz + 0.5);
        for (Location g : gates) {
            gateLabels.add(w.spawn(g.clone().add(0, 3, 0), TextDisplay.class, d -> {
                d.text(Component.text("怪物從這裡來", NamedTextColor.RED, TextDecoration.BOLD));
                d.setBillboard(Display.Billboard.CENTER);
                d.setPersistent(false);
                Labels.readable(d);
            }));
        }
        bar = BossBar.bossBar(Component.text("聖火", NamedTextColor.GOLD), 1f, BossBar.Color.YELLOW, BossBar.Overlay.NOTCHED_10);
    }

    @Override
    void begin(List<Player> party) {
        for (Player p : party) {
            p.teleport(respawnPoint(p));
            p.setFallDistance(0);
            takeTool(p);
            p.getInventory().addItem(tool());
        }
        waveAt = System.currentTimeMillis() + 20_000;
        titleAll("守護聖火", "20 秒後第一波，先用聖火守護之杖擺防禦", NamedTextColor.GOLD);
        broadcast(Component.text("【守護聖火】怪物會從標著「怪物從這裡來」的入口走向中央的聖火。", NamedTextColor.GOLD));
        broadcast(Component.text("右鍵「聖火守護之杖」用火種（全隊共用）擺防禦；擊殺和守住一波都會加火種。共 " + waves() + " 波，最後一波是副本王。", NamedTextColor.YELLOW));
        broadcast(Component.text("聖火被怪摸到會掉血，歸零就失敗（已守住的波次照樣結算）。", NamedTextColor.GRAY));
    }

    @Override
    Location respawnPoint(Player p) {
        Location l = new Location(w, fx + 2.5, fy + 1, fz + 3.5);
        l.setYaw(180);
        return l;
    }

    @Override
    double failFraction() { return 0.8 * wavesCleared / (double) waves(); }

    // ------------------------------------------------------------ 進行

    @Override
    void step(long now) {
        if (bar != null) {
            bar.progress(Math.max(0f, Math.min(1f, flameHp / (float) FLAME_HP)));
            bar.name(Component.text("聖火　" + flameHp + "／" + FLAME_HP + "　第 " + Math.max(1, wave) + "／" + waves() + " 波", NamedTextColor.GOLD));
            for (Player p : active()) if (viewers.add(p.getUniqueId())) p.showBossBar(bar);
        }
        for (Player p : active()) {
            if (p.getLocation().getY() < fy - 6) { p.teleport(respawnPoint(p)); p.setFallDistance(0); }
            String phase = inWave ? "第 " + wave + " 波進行中" : "下一波 " + Math.max(0, (waveAt - now + 999) / 1000) + " 秒後";
            p.sendActionBar(Component.text("火種 " + embers + "　｜　" + phase, NamedTextColor.GOLD));
        }
        if (!inWave && now >= nextPath) {
            nextPath = now + 1000;
            drawPaths();
        }
        if (!inWave && now >= waveAt) startWave(now);
        if (inWave) waveTick(now);
        if (now >= nextTotem) {
            nextTotem = now + 1000;
            totems(now);
        }
        if (boss != null) boss.tick(now);
    }

    private void drawPaths() {
        for (Location g : gates) {
            var dir = flame.toVector().subtract(g.toVector()).setY(0);
            double len = dir.length();
            dir.multiply(1.0 / len);
            for (double s = 0; s < len - 2; s += 1.5) {
                Location l = g.clone().add(dir.clone().multiply(s));
                l.setY(fy + 1.15);
                for (Player p : active()) p.spawnParticle(Particle.DUST, l, 1, 0, 0, 0, 0, new Particle.DustOptions(Color.RED, 1.2f));
            }
        }
    }

    private void startWave(long now) {
        wave++;
        inWave = true;
        waveMobs.clear();
        boolean last = wave == waves();
        titleAll("第 " + wave + "／" + waves() + " 波", last ? "副本王來了！" : "守住聖火", last ? NamedTextColor.RED : NamedTextColor.GOLD);
        w.playSound(flame, Sound.EVENT_RAID_HORN, 3f, 1f);
        int n = 3 + wave / 2 + diff + (partySize - 1) * 2;
        double blue = Math.min(0.9, 0.1 + wave * 0.07 + diff * 0.1);
        for (int i = 0; i < n; i++) {
            Location g = gates.get(i % gates.size()).clone().add(svc.rng.nextDouble() - 0.5, 0.1, svc.rng.nextDouble() - 0.5);
            WildService.Def d = pick(svc.rng.nextDouble() < blue ? WildService.Tier.BLUE : WildService.Tier.WHITE);
            final int idx = i;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (over) return;
                LivingEntity le = spawnMob(d, g, 1.0, true);
                if (le != null) { waveMobs.add(le.getUniqueId()); tierOf.put(le.getUniqueId(), d.tier().ordinal()); }
            }, 10L * (idx / gates.size()));
        }
        if (wave % 5 == 0 && !last) {
            Location g = gates.get(svc.rng.nextInt(gates.size()));
            LivingEntity e = spawnElite(g, affixCount());
            if (e != null) {
                passiveMobs.add(e.getUniqueId());
                plugin.wild().setNoRetarget(e, true);
                waveMobs.add(e.getUniqueId());
                tierOf.put(e.getUniqueId(), 2);
            }
        }
        if (last) {
            Location g = gates.get(svc.rng.nextInt(gates.size()));
            boss = new RuinBoss(this, RuinBoss.kindFor(element), flame, 18, false);
            LivingEntity be = boss.spawn(g);
            if (be != null) { waveMobs.add(be.getUniqueId()); tierOf.put(be.getUniqueId(), 3); }
        }
        // 等生成完再開始判斷這波是否打完
        waveAt = now + 10L * 50 * (n / gates.size() + 2);
    }

    private void waveTick(long now) {
        Location fl = flame.clone();
        fl.setY(fy + 1);
        for (UUID u : new ArrayList<>(waveMobs)) {
            Entity e = Bukkit.getEntity(u);
            if (e == null || e.isDead()) { waveMobs.remove(u); continue; }
            double dx = e.getLocation().getX() - fl.getX(), dz = e.getLocation().getZ() - fl.getZ();
            double d2 = dx * dx + dz * dz;
            if (boss != null && boss.isBody(u)) {
                if (d2 < 3.2 * 3.2 && now - lastBossHit > 1000) {
                    lastBossHit = now;
                    damageFlame(8);
                } else if (d2 > 3 * 3 && now % 2000 < 250) boss.walkTo(fl);
                continue;
            }
            if (d2 < 2.2 * 2.2) {
                int t = tierOf.getOrDefault(u, 0);
                damageFlame(t == 0 ? 3 : t == 1 ? 6 : 15);
                w.spawnParticle(Particle.LARGE_SMOKE, e.getLocation().add(0, 1, 0), 10, 0.3, 0.5, 0.3, 0.02);
                waveMobs.remove(u);
                mine.remove(u);
                svc.mobs.remove(u);
                passiveMobs.remove(u);
                elites.remove(u);
                summonAt.remove(u);
                e.remove();
                if (over) return;
                continue;
            }
            if (passiveMobs.contains(u) && e instanceof Mob m && now % 1000 < 250) m.getPathfinder().moveTo(fl, 1.0);
        }
        // 障礙物：怪貼著路障會打它
        for (Def d : new ArrayList<>(defs)) {
            if (!d.kind.id().equals("barricade") || now % 1000 >= 250) continue;
            Location c = d.center(w);
            int hits = 0;
            for (UUID u : waveMobs) {
                Entity e = Bukkit.getEntity(u);
                if (e != null && e.getLocation().distanceSquared(c) < 2.3 * 2.3) hits++;
            }
            if (hits > 0) {
                d.hp -= hits;
                w.spawnParticle(Particle.BLOCK, c.clone().add(0, 1, 0), 6 * hits, 0.6, 0.4, 0.6, 0, Material.COBBLESTONE.createBlockData());
                if (d.hp <= 0) removeDef(d, "被打壞了");
            }
        }
        if (now >= waveAt && waveMobs.isEmpty()) endWave(now);
    }

    private void endWave(long now) {
        inWave = false;
        wavesCleared = wave;
        if (wave >= waves()) {
            finish(true, "通關", false);
            return;
        }
        embers += 10;
        waveAt = now + 12_000;
        broadcast(Component.text("守住第 " + wave + " 波！火種 +10（目前 " + embers + "）。12 秒後下一波。", NamedTextColor.GREEN));
        for (Player p : active()) p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
    }

    private void damageFlame(int n) {
        if (over) return;
        flameHp = Math.max(0, flameHp - n);
        w.playSound(flame, Sound.BLOCK_FIRE_EXTINGUISH, 1f, 0.8f);
        w.spawnParticle(Particle.FLAME, flame.clone().add(0, 1, 0), 15, 0.3, 0.4, 0.3, 0.03);
        for (Player p : active()) p.sendMessage(Component.text("聖火被碰到了！−" + n + "（剩 " + flameHp + "）", NamedTextColor.RED));
        if (flameHp <= 0) {
            set(fx, fy + 3, fz, Material.AIR);
            finish(false, "聖火熄滅了（守住 " + wavesCleared + "／" + waves() + " 波）", false);
        }
    }

    // ------------------------------------------------------------ 防禦

    private double totemMult(Kind k) {
        double m = hpMult();
        if (!k.el().isEmpty()) {
            for (Player p : active()) {
                PlayerData pd = plugin.data().get(p);
                if (pd != null && k.el().equals(pd.element)) { m *= 1.2; break; }
            }
        }
        return m;
    }

    private Player sourceFor(Def d) {
        Player o = Bukkit.getPlayer(d.owner);
        if (o != null && member(o) && o.getWorld().equals(w)) return o;
        List<Player> a = active();
        return a.isEmpty() ? null : a.get(0);
    }

    private List<LivingEntity> mobsNear(Location c, double r) {
        List<LivingEntity> out = new ArrayList<>();
        for (UUID u : waveMobs) {
            Entity e = Bukkit.getEntity(u);
            if (e instanceof LivingEntity le && !le.isDead() && le.getLocation().distanceSquared(c) <= r * r) out.add(le);
        }
        return out;
    }

    private void zap(Player src, LivingEntity t, double amount, String el) {
        totemHitting = true;
        try {
            plugin.damage().hit(src, t, amount, false, el);
        } finally {
            totemHitting = false;
        }
    }

    private void totems(long now) {
        boolean thunderTick = (now / 1000) % 2 == 0;
        for (Def d : new ArrayList<>(defs)) {
            Kind k = d.kind;
            Location c = d.center(w).add(0, 1, 0);
            Player src = sourceFor(d);
            if (src == null) return;
            double m = totemMult(k);
            switch (k.id()) {
                case "spike" -> {
                    for (LivingEntity le : mobsNear(c, 1.8)) zap(src, le, 3.0 * m, "earth");
                    w.spawnParticle(Particle.CRIT, c.clone().add(0, -0.8, 0), 6, 0.8, 0.05, 0.8, 0);
                }
                case "frost" -> {
                    for (LivingEntity le : mobsNear(c, 5)) {
                        le.addPotionEffect(new PotionEffect(PotionEffectType.SLOWNESS, 30, 1));
                        zap(src, le, 1.0 * m, "ice");
                    }
                    w.spawnParticle(Particle.SNOWFLAKE, c.clone().add(0, 1, 0), 10, 2, 0.4, 2, 0);
                }
                case "fire" -> {
                    for (LivingEntity le : mobsNear(c, 4)) {
                        zap(src, le, 2.5 * m, "fire");
                        w.spawnParticle(Particle.FLAME, le.getLocation().add(0, 1, 0), 6, 0.3, 0.5, 0.3, 0.01);
                    }
                    w.spawnParticle(Particle.FLAME, c.clone().add(0, 1, 0), 8, 0.3, 0.3, 0.3, 0.02);
                }
                case "poison" -> {
                    for (LivingEntity le : mobsNear(c, 4)) zap(src, le, 1.8 * m, "poison");
                    w.spawnParticle(Particle.DUST, c.clone(), 20, 2.5, 0.4, 2.5, 0, new Particle.DustOptions(Color.fromRGB(90, 160, 40), 1.5f));
                }
                case "thunder" -> {
                    if (!thunderTick) break;
                    List<LivingEntity> ms = mobsNear(c, 7);
                    ms.sort((a, bb) -> Double.compare(a.getLocation().distanceSquared(c), bb.getLocation().distanceSquared(c)));
                    Location from = c.clone().add(0, 1, 0);
                    for (int i = 0; i < Math.min(3, ms.size()); i++) {
                        LivingEntity le = ms.get(i);
                        Location to = le.getLocation().add(0, 1, 0);
                        line(from, to);
                        zap(src, le, 4.0 * m, "lightning");
                        from = to;
                    }
                    if (!ms.isEmpty()) w.playSound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 0.6f, 1.6f);
                }
                default -> { }
            }
        }
    }

    private void line(Location a, Location b) {
        var d = b.toVector().subtract(a.toVector());
        double len = d.length();
        if (len < 0.1) return;
        d.multiply(1.0 / len);
        for (double s = 0; s < len; s += 0.4) w.spawnParticle(Particle.ELECTRIC_SPARK, a.clone().add(d.clone().multiply(s)), 1, 0, 0, 0, 0);
    }

    @Override
    double onHit(Player src, LivingEntity target, double amount, String el) {
        UUID u = target.getUniqueId();
        boolean wasPassive = passiveMobs.contains(u);
        double v = super.onHit(src, target, amount, el);
        if (totemHitting && wasPassive && !passiveMobs.contains(u)) {
            passiveMobs.add(u);
            plugin.wild().setNoRetarget(target, true);
        }
        if (boss != null && boss.isBody(u)) v = boss.onHit(src, v, el);
        return v;
    }

    @Override
    void onMobGone(LivingEntity le, Player killer) {
        UUID u = le.getUniqueId();
        boolean ours = waveMobs.remove(u);
        Integer t = tierOf.remove(u);
        if (ours && t != null && t < 3) {
            int gain = t == 0 ? 2 : t == 1 ? 4 : 12;
            embers += gain;
        }
        if (boss != null && boss.isBody(u)) {
            boss.stop();
            broadcast(Component.text("副本王倒下了！", NamedTextColor.GOLD));
        }
    }

    @Override
    void onSummoned(LivingEntity minion, LivingEntity elite) {
        passiveMobs.add(minion.getUniqueId());
        plugin.wild().setNoRetarget(minion, true);
        waveMobs.add(minion.getUniqueId());
        tierOf.put(minion.getUniqueId(), 0);
    }

    // ------------------------------------------------------------ 建造選單

    final class Shop implements InventoryHolder {
        private final Inventory inv;
        Shop() {
            inv = Bukkit.createInventory(this, 9, Component.text("守護聖火：建造（火種 " + embers + "）"));
            for (int i = 0; i < KINDS.size(); i++) {
                Kind k = KINDS.get(i);
                ItemStack it = new ItemStack(k.icon());
                it.editMeta(m -> {
                    m.displayName(Component.text(k.name() + "　" + k.cost() + " 火種", embers >= k.cost() ? NamedTextColor.GOLD : NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
                    List<Component> lore = new ArrayList<>();
                    lore.add(Component.text(k.desc(), NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false));
                    if (!k.el().isEmpty()) lore.add(Component.text(Elements.name(k.el()) + "元素：隊伍有人主修就效果 +20%", Elements.color(k.el())).decoration(TextDecoration.ITALIC, false));
                    lore.add(Component.text("點一下：蓋在你看著的地面", NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
                    m.lore(lore);
                });
                inv.setItem(i, it);
            }
            ItemStack info = new ItemStack(Material.BLAZE_POWDER);
            info.editMeta(m -> {
                m.displayName(Component.text("火種：" + embers, NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
                m.lore(List.of(Component.text("擊殺白怪 +2、藍怪 +4、精英 +12，守住一波 +10", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                        Component.text("全隊共用", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false)));
            });
            inv.setItem(8, info);
        }

        @Override public @NotNull Inventory getInventory() { return inv; }

        void click(Player p, int slot) {
            if (slot < 0 || slot >= KINDS.size()) return;
            p.closeInventory();
            place(p, KINDS.get(slot));
        }
    }

    void openShop(Player p) {
        if (over || !member(p)) return;
        if (eliminated.contains(p.getUniqueId())) { p.sendMessage(Component.text("你已經被淘汰了。", NamedTextColor.GRAY)); return; }
        p.openInventory(new Shop().getInventory());
    }

    private boolean inArena(int x, int z) {
        int dx = x - base.getBlockX(), dz = z - base.getBlockZ();
        return switch (map) {
            case "plain" -> dx * dx + dz * dz <= 21 * 21;
            case "canyon" -> Math.abs(dx) <= 7 && Math.abs(dz) <= 26;
            default -> Math.abs(dx) <= 20 && Math.abs(dz) <= 20;
        };
    }

    private void place(Player p, Kind k) {
        if (embers < k.cost()) {
            p.sendMessage(Component.text("火種不夠（需要 " + k.cost() + "，現在 " + embers + "）。", NamedTextColor.RED));
            return;
        }
        Block t = p.getTargetBlockExact(6);
        if (t == null || t.getY() != fy) t = w.getBlockAt(p.getLocation().getBlockX(), fy, p.getLocation().getBlockZ());
        int x = t.getX(), z = t.getZ();
        if (t.getY() != fy || !inArena(x, z) || t.getType().isAir()) {
            p.sendMessage(Component.text("這裡不能蓋：要蓋在場地的地面上。", NamedTextColor.RED));
            return;
        }
        if ((x - fx) * (x - fx) + (z - fz) * (z - fz) < 9) {
            p.sendMessage(Component.text("離聖火太近了，往外一點。", NamedTextColor.RED));
            return;
        }
        for (Location g : gates) {
            if (Math.abs(g.getBlockX() - x) <= 1 && Math.abs(g.getBlockZ() - z) <= 1) {
                p.sendMessage(Component.text("不能把入口堵死，往裡面一點。", NamedTextColor.RED));
                return;
            }
        }
        for (Def d : defs) {
            if (Math.abs(d.x - x) <= 1 && Math.abs(d.z - z) <= 1) {
                p.sendMessage(Component.text("這裡已經有防禦了。", NamedTextColor.RED));
                return;
            }
        }
        // 上面要是空的
        for (int h = 1; h <= 2; h++) {
            if (!w.getBlockAt(x, fy + h, z).getType().isAir()) {
                p.sendMessage(Component.text("這裡上面有東西擋著。", NamedTextColor.RED));
                return;
            }
        }
        Def d = new Def(k, x, fy + 1, z, p.getUniqueId());
        switch (k.id()) {
            case "barricade" -> {
                boolean alongX = Math.abs(p.getLocation().getDirection().getZ()) >= Math.abs(p.getLocation().getDirection().getX());
                for (int o = -1; o <= 1; o++) {
                    int bx = alongX ? x + o : x, bz = alongX ? z : z + o;
                    if (!inArena(bx, bz)) continue;
                    for (int h = 1; h <= 2; h++) {
                        if (!w.getBlockAt(bx, fy + h, bz).getType().isAir()) continue;
                        set(bx, fy + h, bz, Material.MOSSY_COBBLESTONE);
                        d.blocks.add(new int[]{bx, fy + h, bz});
                    }
                }
            }
            case "spike" -> {
                for (int ox = -1; ox <= 1; ox++) for (int oz = -1; oz <= 1; oz++) {
                    if (!inArena(x + ox, z + oz)) continue;
                    Block fb = w.getBlockAt(x + ox, fy, z + oz);
                    if (fb.getType().isAir()) continue;
                    d.blocks.add(new int[]{x + ox, fy, z + oz, fb.getType().ordinal()});
                    set(x + ox, fy, z + oz, Material.DRIPSTONE_BLOCK);
                }
            }
            default -> {
                Material top = switch (k.id()) {
                    case "frost" -> Material.SEA_LANTERN;
                    case "fire" -> Material.SHROOMLIGHT;
                    case "poison" -> Material.VERDANT_FROGLIGHT;
                    default -> Material.LIGHTNING_ROD;
                };
                Material mid = switch (k.id()) {
                    case "frost" -> Material.PACKED_ICE;
                    case "fire" -> Material.NETHER_BRICKS;
                    case "poison" -> Material.MOSS_BLOCK;
                    default -> Material.COPPER_BLOCK;
                };
                set(x, fy + 1, z, mid);
                set(x, fy + 2, z, top);
                d.blocks.add(new int[]{x, fy + 1, z});
                d.blocks.add(new int[]{x, fy + 2, z});
            }
        }
        embers -= k.cost();
        defs.add(d);
        w.playSound(d.center(w), Sound.BLOCK_ANVIL_USE, 0.6f, 1.4f);
        broadcast(Component.text(p.getName() + " 蓋了" + k.name() + "（火種剩 " + embers + "）", NamedTextColor.YELLOW));
    }

    private void removeDef(Def d, String why) {
        defs.remove(d);
        for (int[] bl : d.blocks) {
            if (bl.length > 3) set(bl[0], bl[1], bl[2], Material.STONE_BRICKS);
            else set(bl[0], bl[1], bl[2], Material.AIR);
        }
        broadcast(Component.text(d.kind.name() + why + "。", NamedTextColor.GRAY));
    }

    @Override
    void cleanPlayer(Player p) {
        takeTool(p);
        if (bar != null) p.hideBossBar(bar);
        super.cleanPlayer(p);
    }

    @Override
    void onFinish() {
        if (boss != null) boss.stop();
        if (bar != null) for (UUID u : viewers) { Player p = Bukkit.getPlayer(u); if (p != null) p.hideBossBar(bar); }
        for (TextDisplay t : gateLabels) t.remove();
        gateLabels.clear();
    }
}
