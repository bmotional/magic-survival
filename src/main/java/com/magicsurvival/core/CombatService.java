package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.RayTraceResult;
import org.bukkit.util.Vector;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/** 平 A 與火系技能的施放。傷害一律走 DamageService。 */
public class CombatService {
    private static final long BASIC_INTERVAL_MS = 600;

    private final MagicSurvivalPlugin plugin;
    private final Random rng = new Random();
    private final Map<UUID, Long> lastBasic = new HashMap<>();
    private final Map<UUID, Map<String, Long>> cooldowns = new HashMap<>();
    private final Map<UUID, String> selected = new HashMap<>();
    private final Map<UUID, Long> casting = new HashMap<>();
    /** 前搖期間再按的施放：排成下一次，前搖結束馬上接著放（只記最後一次）。 */
    private record Pending(Skills.Def def, int lv, Supports.Mods mods) {}
    private final Map<UUID, Pending> queued = new HashMap<>();
    private final Map<UUID, BukkitRunnable> previews = new HashMap<>();
    private final Map<UUID, ItemDisplay> previewMarks = new HashMap<>();
    private final Map<UUID, Integer> previewModes = new HashMap<>();

    private final ElementSkills extra;
    private final SummonService summons;

    public CombatService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.extra = new ElementSkills(plugin, this);
        this.summons = new SummonService(plugin, this);
        Bukkit.getPluginManager().registerEvents(summons, plugin);
    }

    public SummonService summons() { return summons; }

    private DamageService dmg() {
        return plugin.damage();
    }

    // ---------------------------------------------------------------- 提示

    public void hint(Player p, String text, NamedTextColor color) {
        p.showTitle(Title.title(Component.empty(), Component.text(text, color),
                Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ofMillis(300))));
    }

    // ---------------------------------------------------------------- 選擇與左鍵

    public String selected(Player p) {
        return selected.get(p.getUniqueId());
    }

    public long cooldownLeftMs(Player p, String id) {
        Map<String, Long> m = cooldowns.get(p.getUniqueId());
        if (m == null) return 0;
        return Math.max(0, m.getOrDefault(id, 0L) - System.currentTimeMillis());
    }

    public void resetCooldowns(Player p) {
        cooldowns.remove(p.getUniqueId());
    }

    public void select(Player p, String id) {
        select(p, id, false);
    }

    /** quiet＝拿起寶石時自動開啟範圍預覽，不跳「已選」提示。 */
    public void select(Player p, String id, boolean quiet) {
        deselect(p);
        selected.put(p.getUniqueId(), id);
        Skills.Def def = Skills.get(id);
        if (def == null) return;
        if (!quiet) hint(p, "已選「" + def.name() + "」，按左鍵施放（切換物品即取消）", NamedTextColor.YELLOW);
        BukkitRunnable r = new BukkitRunnable() {
            @Override
            public void run() {
                if (!p.isOnline() || !selected.containsKey(p.getUniqueId())
                        || !(MagicCircle.is(p.getInventory().getItemInMainHand()) || Gems.is(p.getInventory().getItemInMainHand()))) {
                    deselect(p);
                    return;
                }
                preview(p, def);
            }
        };
        r.runTaskTimer(plugin, 2L, 2L);
        previews.put(p.getUniqueId(), r);
    }

    public void deselect(Player p) {
        selected.remove(p.getUniqueId());
        BukkitRunnable r = previews.remove(p.getUniqueId());
        if (r != null) r.cancel();
        ItemDisplay m = previewMarks.remove(p.getUniqueId());
        if (m != null && m.isValid()) m.remove();
        previewModes.remove(p.getUniqueId());
    }

    /** 有地面範圍預覽的技能（寶石設定裡才會出現「範圍預覽」選項）。 */
    public static boolean hasPreview(String id) {
        return switch (id) {
            case "ember_pillar", "meteor", "meteor_shower", "blast", "frost_nova", "blizzard", "lightning_strike", "hurricane",
                 "earth_spike", "sandstorm", "detonate", "plague", "ice_prison", "corrosion", "toxic_cloud", "thunderstorm",
                 "fire_dash" -> true;
            default -> false;
        };
    }

    /** 範圍預覽：只有施法者自己看得到。有材質包時貼在地面發光；沒載入材質包才退回粒子圈。 */
    private void preview(Player p, Skills.Def def) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        double range = d.rangeBonus();
        double am = 1.0;
        Gems.Gem hg = Gems.read(p.getInventory().getItemInMainHand());
        if (hg != null && hg.skill().equals(def.id())) am = Supports.mods(def, hg.supports()).area();
        // 範圍預覽方式（每顆寶石自己設）：0 實心、1 外框、2 不顯示；換了方式就把舊的標示拿掉重畫
        int mode = hg != null && hg.skill().equals(def.id()) ? Gems.previewMode(p.getInventory().getItemInMainHand()) : 0;
        Integer was = previewModes.put(p.getUniqueId(), mode);
        if (was != null && was != mode) {
            ItemDisplay old = previewMarks.remove(p.getUniqueId());
            if (old != null && old.isValid()) old.remove();
        }
        if (mode == 2) return;
        Location at;
        double diameter;
        boolean line = false;
        switch (def.id()) {
            case "ember_pillar" -> { at = aim(p, 25); diameter = 2 * (2.5 + range) * am; }
            case "meteor" -> { at = aim(p, 30); diameter = 2 * (5 + range) * am; }
            case "meteor_shower" -> { at = aim(p, 25); diameter = 2 * (8 + range) * am; }
            case "blast", "frost_nova" -> { at = p.getLocation(); diameter = 2 * (4 + range) * am; }
            case "blizzard" -> { at = aim(p, 25); diameter = 2 * (4 + range) * am; }
            case "lightning_strike" -> { at = aim(p, 30); diameter = 2.4; }
            case "hurricane" -> { at = aim(p, 25); diameter = 2 * (4.5 + range) * am; }
            case "earth_spike" -> { at = aim(p, 25); diameter = 2 * (2.5 + range) * am; }
            case "sandstorm" -> { at = p.getLocation(); diameter = 2 * (4.5 + range) * am; }
            case "detonate", "plague" -> { at = p.getLocation(); diameter = 2 * (8 + range) * am; }
            case "ice_prison" -> { at = aim(p, 25); diameter = 2 * (2.5 + range) * am; }
            case "corrosion" -> { at = aim(p, 25); diameter = 2 * (3.2 + range) * am; }
            case "toxic_cloud" -> { at = aim(p, 25); diameter = 2 * (3.6 + range) * am; }
            case "thunderstorm" -> { at = p.getLocation(); diameter = 2 * (8 + range); }
            case "fire_dash" -> {
                Vector dir = flat(p);
                at = p.getLocation().add(dir.multiply(3.5));
                diameter = 7;
                line = true;
            }
            default -> { return; }
        }
        if (!plugin.stats().usesOrb(p)) {
            if (line) {
                Vector dir = flat(p);
                for (double t = 1; t <= 7; t += 1) {
                    p.spawnParticle(Particle.FLAME, p.getLocation().add(dir.clone().multiply(t)).add(0, 0.2, 0), 1, 0, 0, 0, 0);
                }
            } else {
                ring(p, at, diameter / 2, true);
            }
            return;
        }
        float yaw = p.getLocation().getYaw();
        ItemDisplay m = previewMarks.get(p.getUniqueId());
        if (m == null || !m.isValid()) {
            m = mode == 1
                    ? (line ? Markers.boxOutline(plugin, at, 2.0, diameter, yaw, p) : Markers.discOutline(plugin, at, diameter, p))
                    : (line ? Markers.box(plugin, at, 2.0, diameter, yaw, p) : Markers.disc(plugin, at, diameter, p));
            previewMarks.put(p.getUniqueId(), m);
        }
        Markers.moveTo(m, at, line ? yaw : 0f);
    }

    private void ring(Player to, Location c, double r, boolean onlyTo) {
        int n = Math.max(16, (int) (r * 10));
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            Location l = c.clone().add(Math.cos(a) * r, 0.15, Math.sin(a) * r);
            if (onlyTo) to.spawnParticle(Particle.FLAME, l, 1, 0, 0, 0, 0);
            else c.getWorld().spawnParticle(Particle.FLAME, l, 1, 0, 0, 0, 0);
        }
    }

    private void ringAll(Location c, double r) {
        int n = Math.max(16, (int) (r * 10));
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n;
            c.getWorld().spawnParticle(Particle.FLAME, c.clone().add(Math.cos(a) * r, 0.15, Math.sin(a) * r), 1, 0, 0, 0, 0);
        }
    }

    /** 手持魔法陣按左鍵：有選好的技能就施放，沒有就是平 A。 */
    public void onLeftClick(Player p) {
        if (plugin.death().isDowned(p)) return;
        if (plugin.cityBuilder().isCity(p.getWorld())) {
            hint(p, "主城是安全地區，不能攻擊", NamedTextColor.YELLOW);
            return;
        }
        PlayerData d = plugin.data().get(p);
        if (d == null || d.element.isEmpty()) return;
        String id = selected.get(p.getUniqueId());
        if (id != null) {
            deselect(p);
            Skills.Def def = Skills.get(id);
            if (def != null) cast(p, def);
            return;
        }
        basicAttack(p, d);
    }

    // ---------------------------------------------------------------- 目標與瞄準

    Vector flat(Player p) {
        Vector v = p.getLocation().getDirection().setY(0);
        if (v.lengthSquared() < 1e-6) v = new Vector(0, 0, 1);
        return v.normalize();
    }

    /** 視線打到的位置；打不到方塊就取最遠點再往下找地面，再找不到就用玩家腳下的高度（朝天空放也有效）。 */
    public Location aim(Player p, double max) {
        World w = p.getWorld();
        Location eye = p.getEyeLocation();
        RayTraceResult r = w.rayTraceBlocks(eye, eye.getDirection(), max, FluidCollisionMode.NEVER, true);
        if (r != null) {
            return r.getHitPosition().toLocation(w).add(0, 0.05, 0);
        }
        Location end = eye.clone().add(eye.getDirection().multiply(max));
        RayTraceResult down = w.rayTraceBlocks(end, new Vector(0, -1, 0), 64, FluidCollisionMode.NEVER, true);
        if (down != null) return down.getHitPosition().toLocation(w).add(0, 0.05, 0);
        end.setY(p.getLocation().getY());
        return end;
    }

    List<LivingEntity> targets(Location c, double r) {
        List<LivingEntity> out = new ArrayList<>();
        for (LivingEntity e : c.getWorld().getNearbyLivingEntities(c, r, Math.max(r, 3), r)) {
            if (dmg().isTarget(e)) out.add(e);
        }
        return out;
    }

    // ---------------------------------------------------------------- 平 A

    private void basicAttack(Player p, PlayerData d) {
        long now = System.currentTimeMillis();
        Long last = lastBasic.get(p.getUniqueId());
        if (last != null && now - last < BASIC_INTERVAL_MS * d.beltBasicMult) return;
        lastBasic.put(p.getUniqueId(), now);

        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection().normalize();
        World w = p.getWorld();
        w.playSound(eye, shotSound(d.element), 0.35f, 1.5f);
        final Particle tp = trailOf(d.element);
        new BukkitRunnable() {
            final Location pos = eye.clone().add(dir.clone().multiply(0.8));
            int ticks = 0;

            @Override
            public void run() {
                if (!p.isOnline()) {
                    cancel();
                    return;
                }
                for (int i = 0; i < 2; i++) {
                    pos.add(dir.clone().multiply(0.6));
                    trail(w, tp, pos, 3, 0.05, 0.01);
                    LivingEntity hit = null;
                    for (LivingEntity e : w.getNearbyLivingEntities(pos, 0.8)) {
                        if (dmg().isTarget(e)) {
                            hit = e;
                            break;
                        }
                    }
                    if (hit != null || !pos.getBlock().isPassable()) {
                        impact(p, d, pos, hit);
                        cancel();
                        return;
                    }
                }
                if (++ticks > 24) cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 平 A 命中：主目標 100%，周圍最多再 2 個目標吃 30% 濺射。 */
    private void impact(Player p, PlayerData d, Location at, LivingEntity primary) {
        World w = at.getWorld();
        trail(w, trailOf(d.element), at, 14, 0.3, 0.05);
        if ("earth".equals(d.element)) w.spawnParticle(Particle.BLOCK, at, 10, 0.25, 0.25, 0.25, org.bukkit.Material.STONE.createBlockData());
        w.playSound(at, hitSound(d.element), 0.4f, 1.2f);
        int splash = primary == null ? 3 : 2;
        dmg().basicHit(true);
        try {
            if (primary != null) {
                DamageService.Roll r = dmg().roll(d, 1.0, true);
                dmg().hit(p, primary, r.amount(), r.crit(), d.element);
            }
            for (LivingEntity e : targets(at, 1.5)) {
                if (e == primary) continue;
                if (splash-- <= 0) break;
                DamageService.Roll r = dmg().roll(d, 0.3, false);
                dmg().hit(p, e, r.amount(), false, d.element);
            }
        } finally {
            dmg().basicHit(false);
        }
    }

    // ---------------------------------------------------------------- 技能

    public boolean cast(Player p, Skills.Def def) {
        return cast(p, def, 0, Supports.Mods.NONE);
    }

    /** 手持技能寶石左鍵：用寶石本身的等級施放。 */
    public boolean castGem(Player p, org.bukkit.inventory.ItemStack item) {
        Gems.Gem g = Gems.read(item);
        Skills.Def def = g == null ? null : Skills.get(g.skill());
        if (def == null) return false;
        return cast(p, def, g.level(), Supports.mods(def, g.supports()));
    }

    /** lvOverride > 0 時用它當技能等級（寶石），否則讀玩家資料（舊輪盤）。 */
    public boolean cast(Player p, Skills.Def def, int lvOverride, Supports.Mods mods) {
        if (plugin.death().isDowned(p)) return false;
        if (Status.isStunned(p)) {
            hint(p, "暈眩中，無法施放技能", NamedTextColor.RED);
            return false;
        }
        if (Status.isSilenced(p) && !def.has("aura")) {
            hint(p, "被沉默了，只能平 A", NamedTextColor.LIGHT_PURPLE);
            return false;
        }
        if (plugin.cityBuilder().isCity(p.getWorld())) {
            hint(p, "主城是安全地區，不能施放技能", NamedTextColor.YELLOW);
            return false;
        }
        PlayerData d = plugin.data().get(p);
        if (d == null) return false;
        final int lv = lvOverride > 0 ? lvOverride : d.skillLevel(def.id());
        if (def.has("aura")) {            // 光環：左鍵只切換開關，不扣魔力、不進冷卻
            Auras.toggle(plugin, p, def, lv);
            return false;
        }
        if (lv <= 0) {
            hint(p, "尚未解鎖「" + def.name() + "」", NamedTextColor.RED);
            return false;
        }
        if (casting.containsKey(p.getUniqueId())) {
            queued.put(p.getUniqueId(), new Pending(def, lvOverride, mods));
            p.sendActionBar(Component.text("已排入下一次施放：" + def.name(), NamedTextColor.GOLD));
            return true;
        }
        long left = cooldownLeftMs(p, def.id());
        if (left > 0) {
            hint(p, def.name() + " 冷卻中 " + String.format("%.1f", left / 1000.0) + " 秒", NamedTextColor.RED);
            return false;
        }
        if (def.id().equals("detonate") && !hasBurning(p, d)) {
            hint(p, "附近沒有被你點燃的敵人", NamedTextColor.RED);
            return false;
        }
        if (def.id().equals("plague") && !extra.hasPoisoned(p, d)) {
            hint(p, "身邊 8 格內沒有中毒的敵人", NamedTextColor.RED);
            return false;
        }
        if (def.id().equals("command") && !summons.has(p)) {
            hint(p, "你現在沒有召喚物", NamedTextColor.RED);
            return false;
        }
        double cost = manaOf(d, def, mods);
        if (d.mana < cost) {
            hint(p, "魔力不足（需要 " + String.format("%.1f", cost) + "）", NamedTextColor.RED);
            return false;
        }
        double windup = def.windup() / Math.max(0.2, d.castSpeed() + mods.castSpeed());
        if (windup <= 0.01) {
            fire(p, d, def, lv, mods);
            return true;
        }
        casting.put(p.getUniqueId(), System.currentTimeMillis());
        int total = Math.max(1, (int) Math.round(windup * 20));
        Location from = p.getLocation().clone();
        p.getWorld().playSound(from, Sound.BLOCK_BEACON_POWER_SELECT, 0.4f, 1.8f);
        // 前搖緩速（12/13 使用者：位移技能以外，施法前搖要慢下來）：前搖越長越慢，但不會停住；放出去那一刻剛好結束，視野回彈
        if (plugin.getConfig().getBoolean("fx.windup-slow", true)) {
            int amp = total <= 8 ? 0 : total <= 12 ? 1 : 2;
            p.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, total, amp, false, false, false));
        }
        final String chargeEl = def.element();
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead()) {
                    casting.remove(p.getUniqueId());
                    queued.remove(p.getUniqueId());
                    cancel();
                    return;
                }
                if (++t >= total) {
                    casting.remove(p.getUniqueId());
                    cancel();
                    PlayerData dd = plugin.data().get(p);
                    if (dd == null) {
                        queued.remove(p.getUniqueId());
                        return;
                    }
                    double c = manaOf(dd, def, mods);
                    if (dd.mana < c) {
                        hint(p, "魔力不足（需要 " + String.format("%.1f", c) + "）", NamedTextColor.RED);
                        queued.remove(p.getUniqueId());
                        return;
                    }
                    fire(p, dd, def, lv, mods);
                    Pending nx = queued.remove(p.getUniqueId());
                    if (nx != null) Bukkit.getScheduler().runTask(plugin, () -> cast(p, nx.def(), nx.lv(), nx.mods()));
                    return;
                }
                int bars = 10, on = bars * t / total;
                p.sendActionBar(Component.text("施放中 " + "█".repeat(on) + "░".repeat(bars - on), NamedTextColor.GOLD));
                charge(p, chargeEl, (double) t / total, t);
            }
        }.runTaskTimer(plugin, 1L, 1L);
        return true;
    }

    /**
     * 前搖的蓄力感：元素粒子從身邊往手心收攏（半徑隨進度縮小），每 3 tick 一聲蓄力音，音高越來越高。
     */
    private void charge(Player p, String el, double prog, int t) {
        World w = p.getWorld();
        Location eye = p.getEyeLocation();
        Vector dir = eye.getDirection();
        Vector right = dir.clone().crossProduct(new Vector(0, 1, 0));
        if (right.lengthSquared() < 1e-4) right = new Vector(1, 0, 0);
        right.normalize();
        Location hand = eye.clone().add(dir.clone().multiply(0.7)).add(right.clone().multiply(0.3)).add(0, -0.35, 0);
        Particle tp = trailOf(el);
        double rad = 0.25 + 1.1 * (1 - prog);
        for (int k = 0; k < 3; k++) {
            double a = Math.random() * Math.PI * 2, b = Math.random() * Math.PI - Math.PI / 2;
            Location at = hand.clone().add(Math.cos(a) * Math.cos(b) * rad, Math.sin(b) * rad, Math.sin(a) * Math.cos(b) * rad);
            trail(w, tp, at, 1, 0, 0);
        }
        if (t % 3 == 1) w.playSound(hand, Sound.BLOCK_AMETHYST_BLOCK_RESONATE, SoundCategory.PLAYERS, 0.35f, (float) (0.6 + 1.1 * prog));
    }

    /** 放招的後座力（0～1）。位移技能自己會動，只揮手；輕的投射物只揮手加一點點。 */
    private static double recoilOf(String id) {
        return switch (id) {
            case "fireball", "ice_shard", "rock_shot", "venom_bolt" -> 0.15;
            case "toxic_cloud", "corrosion", "summon_imp", "summon_wolf", "summon_spider", "summon_stormbird" -> 0.2;
            case "ember_pillar", "plague", "ice_prison", "blizzard", "lightning_strike" -> 0.3;
            case "frost_nova", "chain_lightning", "sandstorm", "detonate", "summon_golem" -> 0.4;
            case "blast", "earth_spike" -> 0.45;
            case "hurricane", "meteor_shower", "thunderstorm" -> 0.55;
            case "meteor" -> 0.75;
            default -> 0.0;                                     // 位移技能、號令
        };
    }

    /** 魔力消耗：基礎 × 天賦折扣 × 輔助 × 元素（同主修 ×0.9，跨元素 ×1.1）。 */
    private double manaOf(PlayerData d, Skills.Def def, Supports.Mods m) {
        return def.mana() * d.manaCostMult() * m.mana() * Elements.manaMult(d.element, def.element());
    }

    /** 玩家毒系的粒子顏色：偏紅的梅紫，跟召喚的藍紫、首領控制預警的亮紫分開。 */
    static final Particle.DustOptions POISON_DUST = new Particle.DustOptions(org.bukkit.Color.fromRGB(150, 52, 138), 1.1f);

    private static void trail(World w, Particle tp, Location pos, int n, double off, double speed) {
        if (tp == Particle.DUST) w.spawnParticle(tp, pos, n, off, off, off, 0.0, POISON_DUST);
        else w.spawnParticle(tp, pos, n, off, off, off, speed);
    }

    /** 平 A 的軌跡粒子：每個元素不同。 */
    private static Particle trailOf(String el) {
        return switch (el == null ? "" : el) {
            case "ice" -> Particle.SNOWFLAKE;
            case "lightning" -> Particle.ELECTRIC_SPARK;
            case "earth" -> Particle.CRIT;
            case "poison" -> Particle.DUST;                      // 玩家的毒是梅紫色（12/13 使用者：不跟首領搶綠色）
            case "summon" -> Particle.WITCH;
            default -> Particle.FLAME;
        };
    }

    private static Sound shotSound(String el) {
        return switch (el == null ? "" : el) {
            case "ice" -> Sound.ENTITY_SNOW_GOLEM_SHOOT;
            case "lightning" -> Sound.ENTITY_BREEZE_SHOOT;
            case "earth" -> Sound.BLOCK_STONE_HIT;
            case "poison" -> Sound.ENTITY_LLAMA_SPIT;
            case "summon" -> Sound.ENTITY_EVOKER_CAST_SPELL;
            default -> Sound.ENTITY_BLAZE_SHOOT;
        };
    }

    private static Sound hitSound(String el) {
        return switch (el == null ? "" : el) {
            case "ice" -> Sound.BLOCK_GLASS_BREAK;
            case "lightning" -> Sound.ENTITY_BREEZE_WIND_BURST;
            case "earth" -> Sound.BLOCK_STONE_BREAK;
            case "poison" -> Sound.ENTITY_SLIME_SQUISH_SMALL;
            case "summon" -> Sound.ENTITY_VEX_HURT;
            default -> Sound.ENTITY_GENERIC_BURN;
        };
    }

    void chill(LivingEntity e, int ticks) {
        e.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, ticks, 1, false, true));
    }

    /** 前搖結束：扣魔力、記冷卻（有冷卻的技能）、真正放出技能。 */
    private void fire(Player p, PlayerData d, Skills.Def def, int lv, Supports.Mods m) {
        d.mana -= manaOf(d, def, m);
        if (plugin.gear() != null) plugin.gear().onSkillCast(p);
        if (def.cd() > 0) {
            cooldowns.computeIfAbsent(p.getUniqueId(), k -> new HashMap<>())
                    .put(def.id(), System.currentTimeMillis() + (long) (def.cd() * 1000 * d.cooldownMult()));
        }
        double coef = def.coef() * Skills.levelMult(lv) * m.dmg();
        double am = m.area();
        // 放出去的那一下：每招都有出手聲（輕的短促、重的低沉），再加後座力
        double rc = recoilOf(def.id());
        if (rc > 0) {
            Location eye = p.getEyeLocation();
            p.getWorld().playSound(eye, Sound.ENTITY_PLAYER_ATTACK_SWEEP, SoundCategory.PLAYERS, (float) (0.25 + 0.4 * rc), (float) (1.5 - 0.8 * rc));
            if (!def.id().equals("fireball") && !def.id().equals("ice_shard") && !def.id().equals("rock_shot") && !def.id().equals("venom_bolt"))
                p.getWorld().playSound(eye, shotSound(def.element()), SoundCategory.PLAYERS, (float) (0.3 + 0.3 * rc), (float) (1.2 - 0.5 * rc));
        }
        Juice.recoil(plugin, p, rc);
        switch (def.id()) {
            case "ember_pillar" -> pillar(p, d, coef, am);
            case "blast" -> blast(p, d, coef, am);
            case "meteor" -> meteor(p, d, coef, def.coef() * m.dmg(), am);
            case "meteor_shower" -> shower(p, d, coef, am);
            case "fire_dash" -> dash(p, d, coef);
            case "detonate" -> detonate(p, d, coef, am);
            case "fireball" -> shoot(p, d, coef, am, 1 + m.projectiles(), "fire");
            case "ice_shard" -> shoot(p, d, coef, am, 1 + m.projectiles(), "ice");
            case "frost_nova" -> nova(p, d, coef, am);
            case "blizzard" -> blizzard(p, d, coef, am);
            case "lightning_strike" -> bolt(p, d, coef, am);
            case "chain_lightning" -> chain(p, d, coef, m.chains());
            case "wind_step" -> windStep(p, d);
            case "hurricane" -> hurricane(p, d, coef, am);
            case "rock_shot" -> shoot(p, d, coef, am, 1 + m.projectiles(), "earth");
            case "earth_spike" -> spike(p, d, coef, am);
            case "sandstorm" -> sandstorm(p, d, coef, am);
            case "frost_glide" -> extra.frostGlide(p, d, coef);
            case "ice_prison" -> extra.icePrison(p, d, coef, am);
            case "thunderstorm" -> extra.thunderstorm(p, d, coef, am);
            case "earth_charge" -> extra.earthCharge(p, d, coef);
            case "venom_bolt" -> shoot(p, d, coef, am, 1 + m.projectiles(), "poison");
            case "toxic_cloud" -> extra.toxicCloud(p, d, coef, am);
            case "corrosion" -> extra.corrosion(p, d, coef, am);
            case "plague" -> extra.plague(p, d, coef, am);
            case "summon_imp", "summon_wolf", "summon_spider", "summon_stormbird", "summon_golem" -> summons.summon(p, d, def.id(), coef);
            case "command" -> summons.command(p);
            default -> { }
        }
    }

    /** 投射物技能（火球、冰錐）：朝準心射出 n 顆（多重投射時左右展開），命中或撞牆時小範圍爆炸。 */
    private void shoot(Player p, PlayerData d, double coef, double am, int n, String el) {
        final boolean ice = el.equals("ice");
        final boolean earth = el.equals("earth");
        final boolean poison = el.equals("poison");
        Location eye = p.getEyeLocation();
        World w = p.getWorld();
        w.playSound(eye, ice ? Sound.ENTITY_SNOW_GOLEM_SHOOT : earth ? Sound.BLOCK_STONE_BREAK : poison ? Sound.ENTITY_LLAMA_SPIT : Sound.ENTITY_BLAZE_SHOOT, 0.8f, 0.9f);
        double blastR = (earth ? 1.0 : poison ? 1.6 : 1.5) * am + d.rangeBonus() * 0.3;
        double spread = Math.min(70.0, 9.0 * (n - 1));
        // 第一人稱視角的起點偏移與近距離無粒子範圍（可在 config.yml 的 fireball 底下調整）
        final double offR = plugin.getConfig().getDouble("fireball.offset-right", 0.35);
        final double offD = plugin.getConfig().getDouble("fireball.offset-down", 0.28);
        final double offF = plugin.getConfig().getDouble("fireball.offset-forward", 0.6);
        final double clearD = plugin.getConfig().getDouble("fireball.clear-distance", 2.0);
        // 這一次施放裡，每個目標只會被命中一次（所有投射物共用）
        final java.util.Set<java.util.UUID> hitOnce = new java.util.HashSet<>();
        for (int i = 0; i < n; i++) {
            double off = n == 1 ? 0 : -spread / 2 + spread * i / (n - 1);
            Vector dir = eye.getDirection().clone().normalize();
            double rad = Math.toRadians(off);
            double cx = Math.cos(rad), sx = Math.sin(rad);
            Vector shot = new Vector(dir.getX() * cx - dir.getZ() * sx, dir.getY(), dir.getX() * sx + dir.getZ() * cx).normalize();
            // 起點偏到右手側偏下，多顆再左右錯開，避免第一人稱時擋住準心
            Vector right = dir.clone().crossProduct(new Vector(0, 1, 0));
            if (right.lengthSquared() < 1e-6) right = new Vector(1, 0, 0);
            right.normalize();
            double lat = offR + (n == 1 ? 0 : (i - (n - 1) / 2.0) * 0.14);
            Location startPos = eye.clone().add(right.multiply(lat)).add(0, -offD, 0).add(shot.clone().multiply(offF));
            final boolean fire = el.equals("fire");
            final double bodySize = ice ? 0.62 : earth ? 0.55 : poison ? 0.5 : 0.55;
            new BukkitRunnable() {
                final Location pos = startPos.clone();
                int ticks = 0;
                ItemDisplay body = null;        // 投射物本體（實體外觀），離開眼前 clearD 格後才出現
                float roll = 0f;

                @Override
                public synchronized void cancel() throws IllegalStateException {
                    super.cancel();
                    SkillFx.remove(body);
                }

                @Override
                public void run() {
                    if (!p.isOnline()) {
                        cancel();
                        return;
                    }
                    for (int k = 0; k < 2; k++) {
                        pos.add(shot.clone().multiply(0.7));
                        // 剛出手的前幾格不放粒子，之後才漸漸變多，畫面中央不會被糊住
                        double dist2 = pos.distanceSquared(eye);
                        if (dist2 > clearD * clearD) {
                            int cnt = dist2 > (clearD + 1.8) * (clearD + 1.8) ? 3 : 1;
                            if (earth) w.spawnParticle(Particle.BLOCK, pos, cnt, 0.06, 0.06, 0.06, org.bukkit.Material.STONE.createBlockData());
                            else if (poison) w.spawnParticle(Particle.DUST, pos, cnt, 0.06, 0.06, 0.06, 0.0, POISON_DUST);
                            else w.spawnParticle(ice ? Particle.SNOWFLAKE : Particle.FLAME, pos, cnt, 0.05, 0.05, 0.05, 0.01);
                            if (cnt > 1) w.spawnParticle(ice ? Particle.CLOUD : earth ? Particle.CRIT : Particle.SMOKE, pos, 1, 0.04, 0.04, 0.04, 0.0);
                        }
                        LivingEntity hit = null;
                        for (LivingEntity e : w.getNearbyLivingEntities(pos, 0.9)) {
                            if (dmg().isTarget(e) && !hitOnce.contains(e.getUniqueId())) {
                                hit = e;
                                break;
                            }
                        }
                        if (hit != null || !pos.getBlock().isPassable()) {
                            // 落點：閃光＋衝擊環（外緣＝爆炸範圍）＋地面痕跡；毒彈的痕跡是毒霧本身
                            SkillFx.flash(plugin, el, pos, blastR * (poison ? 1.2 : 1.8));
                            if (!poison) {
                                SkillFx.ring(plugin, el, pos, blastR, 3);
                                SkillFx.mark(plugin, el, pos, blastR, 50);
                            }
                            if (earth) SkillFx.debris(plugin, pos, blastR, 3);
                            if (poison) {
                                w.spawnParticle(Particle.DUST, pos, 16, blastR * 0.4, blastR * 0.3, blastR * 0.4, 0.0, POISON_DUST);
                                FogFx.poisonBurst(plugin, pos, blastR, false);
                                w.playSound(pos, Sound.ENTITY_SLIME_SQUISH, 0.8f, 1.3f);
                            } else if (earth) {
                                w.spawnParticle(Particle.BLOCK, pos, 12, blastR * 0.4, blastR * 0.3, blastR * 0.4, org.bukkit.Material.COBBLESTONE.createBlockData());
                                w.playSound(pos, Sound.BLOCK_STONE_BREAK, 1f, 0.7f);
                            } else if (ice) {
                                w.spawnParticle(Particle.SNOWFLAKE, pos, 10, blastR * 0.4, blastR * 0.3, blastR * 0.4, 0.05);
                                w.spawnParticle(Particle.BLOCK, pos, 18, blastR * 0.3, blastR * 0.3, blastR * 0.3, org.bukkit.Material.ICE.createBlockData());
                                w.playSound(pos, Sound.BLOCK_GLASS_BREAK, 0.8f, 1.2f);
                            } else {
                                w.spawnParticle(Particle.EXPLOSION, pos, 1);
                                w.spawnParticle(Particle.FLAME, pos, 10, blastR * 0.4, blastR * 0.3, blastR * 0.4, 0.05);
                                w.playSound(pos, Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 1.4f);
                            }
                            for (LivingEntity e : targets(pos, blastR)) {
                                if (!hitOnce.add(e.getUniqueId())) continue;       // 已被這次施放命中過
                                strike(p, d, e, e == hit ? coef : coef * (earth ? 0.3 : poison ? 0.5 : 0.6), el.equals("fire"), el);
                                if (ice) chill(e, 50);
                                if (poison) dmg().poison(p, e, (e == hit ? coef : coef * 0.5) * 0.2, 8000);     // 8 秒總毒傷 ≈ 命中傷害的 1.6 倍
                                if (earth && e == hit) {
                                    Vector kb = shot.clone().setY(0);
                                    if (kb.lengthSquared() > 1e-6) e.setVelocity(e.getVelocity().add(kb.normalize().multiply(0.7).setY(0.25)));
                                }
                            }
                            cancel();
                            return;
                        }
                    }
                    if (pos.distanceSquared(eye) > clearD * clearD) {
                        roll += ice ? 0f : 0.6f;          // 冰錐不轉（菱形冰晶），其他慢慢自轉
                        if (body == null) body = SkillFx.orb(el, pos, bodySize);
                        else SkillFx.follow(body, pos, bodySize, roll);
                    }
                    if (++ticks > 22) cancel();
                }
            }.runTaskTimer(plugin, 0L, 1L);
        }
    }

    private boolean hasBurning(Player p, PlayerData d) {
        for (LivingEntity e : targets(p.getLocation(), 8 + d.rangeBonus())) {
            if (dmg().isBurningBy(p, e)) return true;
        }
        return false;
    }

    private void strike(Player p, PlayerData d, LivingEntity e, double coef, boolean burn) {
        strike(p, d, e, coef, burn, "fire");
    }

    /** 一次技能傷害：元素決定增傷（只加同主修）與剋制加成。 */
    void strike(Player p, PlayerData d, LivingEntity e, double coef, boolean burn, String el) {
        strike(p, d, e, coef, burn, el, el);
    }

    /** sound＝命中音效用的元素（颶風算雷系傷害，但聽起來是風）。 */
    void strike(Player p, PlayerData d, LivingEntity e, double coef, boolean burn, String el, String sound) {
        DamageService.Roll r = dmg().roll(d, coef, true, el);
        dmg().hit(p, e, r.amount(), r.crit(), el);
        Juice.hitSound(plugin, e, sound, r.crit());
        if (burn) dmg().ignite(p, e);
    }

    private void pillar(Player p, PlayerData d, double coef, double am) {
        Location c = aim(p, 25);
        double r = (2.5 + d.rangeBonus()) * am;
        SkillFx.omen(plugin, "fire", c, r, 16);                    // 預兆：地面焦痕長滿＝火柱冒出
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline()) {
                    cancel();
                    return;
                }
                if (t < 16) {
                    t++;
                    return;
                }
                World w = c.getWorld();
                // 實體外觀：火柱（粗細＝範圍）＋衝擊環＋閃光＋焦痕；粒子只剩少量火星
                SkillFx.column(plugin, c, r, 5.5, 8);
                SkillFx.ring(plugin, c, r, 3);
                SkillFx.flash(plugin, c.clone().add(0, 1.2, 0), r * 1.6);
                SkillFx.scorch(plugin, c, r, 80);
                Juice.groundJolt(plugin, c, r + 4, 0.7);
                for (double h = 0.5; h < 6; h += 1.5) {
                    w.spawnParticle(Particle.FLAME, c.getX(), c.getY() + h, c.getZ(), 4, r * 0.3, 0.2, r * 0.3, 0.05);
                    w.spawnParticle(Particle.LAVA, c.getX(), c.getY() + h, c.getZ(), 1, r * 0.3, 0.1, r * 0.3, 0);
                }
                w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.6f, 1.3f);
                w.playSound(c, Sound.ITEM_FIRECHARGE_USE, 1f, 0.6f);
                for (LivingEntity e : targets(c, r)) {
                    strike(p, d, e, coef, true);
                }
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void blast(Player p, PlayerData d, double coef, double am) {
        Location c = p.getLocation();
        double r = (4 + d.rangeBonus()) * am;
        World w = c.getWorld();
        w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.7f, 1.1f);
        w.playSound(c, Sound.ITEM_FIRECHARGE_USE, 0.8f, 0.7f);
        // 實體外觀：衝擊環從腳下擴到範圍邊緣、焦痕、幾塊假碎石；自己腳下不放閃光（第一人稱會被閃到）
        SkillFx.ring(plugin, c, r, 4);
        SkillFx.scorch(plugin, c, r, 60);
        SkillFx.debris(plugin, c, r, 5);
        Juice.groundJolt(plugin, c, r + 3, 0.45, p);          // 自己在爆心不被震（施放者的手感是後座力）
        new BukkitRunnable() {
            int t = 1;

            @Override
            public void run() {
                double rr = r * t / 5.0;
                w.spawnParticle(Particle.FLAME, c.clone().add(0, 0.6, 0), 8, rr * 0.4, 0.3, rr * 0.4, 0.04);
                if (++t > 5) cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
        for (LivingEntity e : targets(c, r)) {
            strike(p, d, e, coef, true);
            Vector kb = e.getLocation().toVector().subtract(c.toVector()).setY(0);
            if (kb.lengthSquared() > 1e-4) {
                e.setVelocity(e.getVelocity().add(kb.normalize().multiply(0.55).setY(0.25)));
            }
        }
    }

    private void meteor(Player p, PlayerData d, double centerCoef, double baseCoef, double am) {
        Location c = aim(p, 30);
        double r = (5 + d.rangeBonus()) * am;
        double edgeCoef = centerCoef / 3.0;        // 設計書：落點中心 1200%、擴散區 400%
        World w = c.getWorld();
        SkillFx.omen(plugin, "fire", c, r, 30);
        // 實體隕石：從施放者背後的高空斜斜落下（觀眾看得到它從哪裡來、往哪裡去）
        Vector back = c.toVector().subtract(p.getLocation().toVector()).setY(0);
        if (back.lengthSquared() < 1e-4) back = flat(p);
        back.normalize();
        Location sky = c.clone().add(back.getX() * -7, 16, back.getZ() * -7);
        SkillFx.meteor(plugin, sky, c.clone().add(0, 0.7, 0), 30, 1.4);
        w.playSound(c, Sound.ENTITY_GHAST_SHOOT, 1f, 0.5f);
        w.playSound(p.getLocation(), Sound.ENTITY_BLAZE_SHOOT, 0.6f, 0.5f);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline()) {
                    cancel();
                    return;
                }
                if (t < 30) {
                    t++;
                    return;
                }
                // 落地：閃光 → 衝擊環擴到範圍邊緣 → 焦痕留 5 秒 → 碎石噴開；畫面重震、命中的怪頓一下
                SkillFx.flash(plugin, c.clone().add(0, 1.0, 0), r * 1.5);
                SkillFx.ring(plugin, c, r, 5);
                SkillFx.scorch(plugin, c, r, 100);
                SkillFx.debris(plugin, c, r, 12);
                Juice.groundJolt(plugin, c, 18, 1.4);
                w.spawnParticle(Particle.EXPLOSION_EMITTER, c, 1);
                w.spawnParticle(Particle.FLAME, c, 40, r * 0.4, 0.5, r * 0.4, 0.08);
                w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1.2f, 0.6f);
                w.playSound(c, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, 1f, 0.6f);
                Bukkit.getScheduler().runTaskLater(plugin, () -> w.playSound(c, Sound.BLOCK_LAVA_EXTINGUISH, 0.8f, 0.7f), 6L);
                // 單一傷害事件：每個目標只算一次，依距落點遞減
                for (LivingEntity e : targets(c, r)) {
                    double dist = Math.min(1.0, e.getLocation().distance(c) / r);
                    double coef = centerCoef + (edgeCoef - centerCoef) * dist;
                    strike(p, d, e, coef, true);
                    Juice.hitstop(plugin, e, 4);
                }
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    private void shower(Player p, PlayerData d, double coef, double am) {
        Location c = aim(p, 25);
        double r = (8 + d.rangeBonus()) * am;
        double hitR = (2.5 + d.rangeBonus() / 2.0) * am;
        World w = c.getWorld();
        for (int i = 0; i < 12; i++) {
            long delay = i * 6L;
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (!p.isOnline()) return;
                double a = rng.nextDouble() * 2 * Math.PI;
                double rad = Math.sqrt(rng.nextDouble()) * r;
                Location pt = c.clone().add(Math.cos(a) * rad, 0, Math.sin(a) * rad);
                SkillFx.omen(plugin, "fire", pt, hitR, 9);
                double ta = rng.nextDouble() * 2 * Math.PI;
                SkillFx.meteor(plugin, pt.clone().add(Math.cos(ta) * 3, 9, Math.sin(ta) * 3), pt.clone().add(0, 0.4, 0), 8, 0.6);
                Bukkit.getScheduler().runTaskLater(plugin, () -> {
                    SkillFx.flash(plugin, pt.clone().add(0, 0.6, 0), hitR * 1.3);
                    SkillFx.ring(plugin, pt, hitR, 3);
                    SkillFx.scorch(plugin, pt, hitR, 60);
                    SkillFx.debris(plugin, pt, hitR, 3);
                    Juice.groundJolt(plugin, pt, 8, 0.35);
                    w.spawnParticle(Particle.FLAME, pt, 12, hitR * 0.4, 0.3, hitR * 0.4, 0.05);
                    w.playSound(pt, Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 1.0f);
                    for (LivingEntity e : targets(pt, hitR)) strike(p, d, e, coef, false);
                }, 8L);
            }, delay);
        }
    }

    private void dash(Player p, PlayerData d, double coef) {
        Vector dir = flat(p);
        World w = p.getWorld();
        w.playSound(p.getLocation(), Sound.ENTITY_BLAZE_SHOOT, 0.8f, 0.8f);
        p.setVelocity(dir.clone().multiply(1.9).setY(0.12));
        List<Location> trail = new ArrayList<>();
        Set<UUID> hit = new HashSet<>();
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || t > 60) {
                    cancel();
                    return;
                }
                if (t < 8) {
                    Location here = p.getLocation().clone();
                    trail.add(here);
                    // 實體外觀：地上燃燒的火焰帶，寬度＝判定範圍（直徑 2.8 格），燒到軌跡結束
                    if (t % 2 == 0) SkillFx.patch(plugin, here, 2.8, 60 - t);
                }
                for (Location l : trail) {
                    if (t % 6 == 0) w.spawnParticle(Particle.FLAME, l.clone().add(0, 0.2, 0), 1, 0.3, 0.1, 0.3, 0.01);
                    if (t % 5 == 0) {
                        for (LivingEntity e : targets(l, 1.4)) {
                            if (hit.add(e.getUniqueId())) strike(p, d, e, coef, false);
                        }
                    }
                }
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 霜凍新星：以自己為中心的冰爆，敵人緩速 3 秒。 */
    private void nova(Player p, PlayerData d, double coef, double am) {
        Location c = p.getLocation();
        double r = (4 + d.rangeBonus()) * am;
        World w = c.getWorld();
        w.playSound(c, Sound.BLOCK_GLASS_BREAK, 0.9f, 0.8f);
        w.playSound(c, Sound.ENTITY_PLAYER_HURT_FREEZE, 0.8f, 1.0f);
        // 實體外觀：冰霜環擴到範圍邊緣、地面結霜、邊緣一圈冰刺竄出
        SkillFx.ring(plugin, "ice", c, r, 4);
        SkillFx.mark(plugin, "ice", c, r, 70);
        int spikes = (int) Math.max(8, Math.min(18, r * 2.2));
        double sa = Math.random() * Math.PI * 2;
        for (int k = 0; k < spikes; k++) {
            double a = sa + Math.PI * 2 * k / spikes;
            Location at = c.clone().add(Math.cos(a) * r * 0.88, 0, Math.sin(a) * r * 0.88);
            Bukkit.getScheduler().runTaskLater(plugin, () -> SkillFx.spike(plugin, "ice", at, 0.8, 1.3 + Math.random() * 0.6, 12), 4L);
        }
        Juice.groundJolt(plugin, c, r + 3, 0.4, p);
        new BukkitRunnable() {
            int t = 1;

            @Override
            public void run() {
                double rr = r * t / 5.0;
                for (int k = 0; k < 24; k += 3) {
                    double a = Math.PI * 2 * k / 24;
                    w.spawnParticle(Particle.SNOWFLAKE, c.getX() + Math.cos(a) * rr, c.getY() + 0.3, c.getZ() + Math.sin(a) * rr, 1, 0.1, 0.2, 0.1, 0.01);
                }
                if (++t > 5) cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
        for (LivingEntity e : targets(c, r)) {
            strike(p, d, e, coef, false, "ice");
            chill(e, 60);
        }
    }

    /** 暴風雪：瞄準處 3 秒、每 0.5 秒一次傷害（總傷害 = coef）。 */
    private void blizzard(Player p, PlayerData d, double coef, double am) {
        Location c = aim(p, 25);
        double r = (4 + d.rangeBonus()) * am;
        World w = c.getWorld();
        w.playSound(c, Sound.ENTITY_PLAYER_HURT_FREEZE, 1f, 0.7f);
        // 實體外觀：範圍上空一片雪雲、地面積雪（大小＝範圍）
        SkillFx.cloud(plugin, "ice", c, r, 6.5, 64);
        SkillFx.mark(plugin, "ice", c, r, 66);
        final int pulses = 6;
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline()) {
                    cancel();
                    return;
                }
                w.spawnParticle(Particle.SNOWFLAKE, c.clone().add(0, 3.5, 0), 30, r * 0.5, 2.0, r * 0.5, 0.02);
                w.spawnParticle(Particle.CLOUD, c.clone().add(0, 1.0, 0), 4, r * 0.4, 0.4, r * 0.4, 0.01);
                for (LivingEntity e : targets(c, r)) {
                    strike(p, d, e, coef / pulses, false, "ice");
                    chill(e, 40);
                }
                if (++t >= pulses) cancel();
            }
        }.runTaskTimer(plugin, 0L, 10L);
    }

    /** 雷擊：瞄準處落雷（只有特效，不傷環境），範圍約 1.2 格。 */
    private void bolt(Player p, PlayerData d, double coef, double am) {
        Location c = aim(p, 30);
        World w = c.getWorld();
        double hr = 1.2 * am + d.rangeBonus() * 0.2;
        w.strikeLightningEffect(c);
        // 實體外觀：落點閃光、電灼痕跡、一圈電環（外緣＝範圍）
        SkillFx.flash(plugin, "lightning", c.clone().add(0, 1, 0), 3.5);
        SkillFx.ring(plugin, "lightning", c, hr, 2);
        SkillFx.mark(plugin, "lightning", c, hr, 60);
        Juice.groundJolt(plugin, c, 8, 0.4);
        w.spawnParticle(Particle.ELECTRIC_SPARK, c.clone().add(0, 1, 0), 12, 0.4, 0.8, 0.4, 0.2);
        for (LivingEntity e : targets(c, hr)) {
            strike(p, d, e, coef, false, "lightning");
            Juice.hitstop(plugin, e, 2);
        }
    }

    /** 連鎖閃電：準心前方的第一個敵人，再跳最多 3 個，每跳 ×0.75。
     *  手感（12/13 使用者：打擊感不夠）：一跳一跳錯開 2 tick、粗電弧閃兩次、每跳一聲爆裂且音高往上爬、頓幀 3、施放者小震。 */
    private void chain(Player p, PlayerData d, double coef, int extraJumps) {
        Location eye = p.getEyeLocation();
        World w = p.getWorld();
        var hit = w.rayTraceEntities(eye, eye.getDirection(), 20, 0.6, e -> e instanceof LivingEntity le && e != p && dmg().isTarget(le));
        LivingEntity first = null;
        if (hit != null && hit.getHitEntity() instanceof LivingEntity le) first = le;
        if (first == null) {
            double best = 1e9;
            for (LivingEntity e : targets(eye.clone().add(eye.getDirection().multiply(6)), 6)) {
                double ds = e.getLocation().distanceSquared(eye);
                if (ds < best) { best = ds; first = e; }
            }
        }
        w.playSound(eye, Sound.ENTITY_LIGHTNING_BOLT_THUNDER, SoundCategory.PLAYERS, 0.5f, 1.8f);
        w.playSound(eye, Sound.ITEM_TRIDENT_THUNDER, SoundCategory.PLAYERS, 0.35f, 1.6f);
        Location hand = eye.clone().add(eye.getDirection().multiply(0.8)).add(0, -0.3, 0);
        SkillFx.flash(plugin, "lightning", hand, 1.2);
        if (first == null) return;
        final LivingEntity start = first;
        final int jumps = 4 + extraJumps;
        new BukkitRunnable() {
            LivingEntity cur = start;
            Location from = hand;
            final Set<UUID> done = new HashSet<>();
            double mult = 1.0;
            int i = 0;

            @Override
            public void run() {
                if (!p.isOnline() || cur == null || !cur.isValid() || i >= jumps) { cancel(); return; }
                Location to = cur.getLocation().add(0, cur.getHeight() * 0.6, 0);
                if (from.getWorld() != to.getWorld()) { cancel(); return; }
                // 實體外觀：粗電弧（兩道交錯，3 tick 後再閃一次）＋目標身上大閃光＋腳下一小塊電灼
                SkillFx.beam(plugin, "lightning", from, to, 1.3, 7);
                SkillFx.beam(plugin, "lightning", from, to, 0.7, 4);
                final Location f0 = from.clone(), t0 = to.clone();
                Bukkit.getScheduler().runTaskLater(plugin, () -> SkillFx.beam(plugin, "lightning", f0, t0, 1.0, 3), 3L);
                SkillFx.flash(plugin, "lightning", to, 2.6);
                SkillFx.mark(plugin, "lightning", cur.getLocation(), 0.9, 30);
                w.spawnParticle(Particle.ELECTRIC_SPARK, to, 14, 0.3, 0.4, 0.3, 0.35);
                w.playSound(to, Sound.ENTITY_FIREWORK_ROCKET_BLAST, SoundCategory.PLAYERS, 0.7f, 1.3f + i * 0.15f);
                w.playSound(to, Sound.ENTITY_LIGHTNING_BOLT_IMPACT, SoundCategory.PLAYERS, 0.5f, 1.1f + i * 0.15f);
                strike(p, d, cur, coef * mult, false, "lightning");
                Juice.hitstop(plugin, cur, 3);
                done.add(cur.getUniqueId());
                mult *= 0.75;
                i++;
                from = to;
                LivingEntity next = null;
                double best = 1e9;
                for (LivingEntity e : targets(to, 6)) {
                    if (done.contains(e.getUniqueId())) continue;
                    double ds = e.getLocation().distanceSquared(to);
                    if (ds < best) { best = ds; next = e; }
                }
                cur = next;
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    /** 風之步：向前最多 8 格，遇牆停下，終點懸空會縮短；衝刺瞬間無敵 0.5 秒。
     *  手感（12/13 使用者：像單純瞬移）：改成 4 tick 的真衝刺（每 tick 推一次速度，鏡頭會拉寬）、
     *  風聲、殘影氣流，落地一陣風把身邊的小怪吹開（不造成傷害）。 */
    private void windStep(Player p, PlayerData d) {
        Vector dir = flat(p);
        World w = p.getWorld();
        Location start = p.getLocation().clone();
        double dist = 0;
        for (double t = 0.5; t <= 8.0; t += 0.5) {
            Location l = start.clone().add(dir.clone().multiply(t));
            if (!l.getBlock().isPassable() || !l.clone().add(0, 1, 0).getBlock().isPassable()) break;
            boolean ground = false;
            for (int k = 0; k <= 3; k++) {
                if (!l.clone().add(0, -1 - k, 0).getBlock().isPassable()) { ground = true; break; }
            }
            if (ground) dist = t;
        }
        final int steps = 4;
        final double perTick = dist / steps;
        SkillFx.ring(plugin, "wind", start, 1.8, 3);
        SkillFx.flash(plugin, "lightning", start.clone().add(0, 1, 0), 1.4);
        w.playSound(start, Sound.ENTITY_BREEZE_JUMP, SoundCategory.PLAYERS, 1f, 1.2f);
        w.playSound(start, Sound.ITEM_TRIDENT_RIPTIDE_1, SoundCategory.PLAYERS, 0.7f, 1.5f);
        // 12/13 使用者：不要晃自己的鏡頭。改成衝出去時移速（視野）拉高，到了之後 1.5 秒內快速遞減
        Juice.boost(plugin, p, 1.0, steps + 2, 30);
        d.invulnUntilMs = Math.max(d.invulnUntilMs, System.currentTimeMillis() + 500);
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline()) { cancel(); return; }
                p.setFallDistance(0);
                Location at = p.getLocation();
                if (t < steps) {
                    p.setVelocity(dir.clone().multiply(perTick).setY(0.02));
                    // 殘影氣流：身後拉出一條風
                    for (int k = 0; k < 3; k++) {
                        Location l = at.clone().add(dir.clone().multiply(-0.4 * k)).add(0, 0.3 + k * 0.4, 0);
                        w.spawnParticle(Particle.CLOUD, l, 1, 0.1, 0.15, 0.1, 0.0);
                        w.spawnParticle(Particle.SWEEP_ATTACK, l, 1, 0.1, 0.2, 0.1, 0.0);
                    }
                    t++;
                    return;
                }
                // 到了：煞車、一圈風環、把身邊小怪吹開
                p.setVelocity(dir.clone().multiply(0.25).setY(0));
                SkillFx.ring(plugin, "wind", at, 3.0, 3);
                w.playSound(at, Sound.ENTITY_BREEZE_WIND_BURST, SoundCategory.PLAYERS, 0.9f, 1.3f);
                w.spawnParticle(Particle.GUST, at.clone().add(0, 0.6, 0), 1, 0, 0, 0, 0);
                for (LivingEntity e : targets(at, 3.0)) {
                    if (dmg().bossTier(e) != null) continue;
                    Vector out = e.getLocation().toVector().subtract(at.toVector()).setY(0);
                    if (out.lengthSquared() < 0.01) out = dir.clone();
                    e.setVelocity(out.normalize().multiply(0.7).setY(0.3));
                }
                cancel();
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 颶風：3 秒，敵人被捲進來繞著中心轉，每 0.5 秒一次傷害，最後一陣爆風把小怪甩出去（總傷害＝coef）。
     *  手感（12/13 使用者：看不出颶風、刺眼、沒聲音）：灰白半透明的內外兩層反轉漏斗、螺旋氣流、持續風聲、收尾爆風＋震動。 */
    private void hurricane(Player p, PlayerData d, double coef, double am) {
        Location c = aim(p, 25);
        double r = (4.5 + d.rangeBonus()) * am;
        World w = c.getWorld();
        w.playSound(c, Sound.ENTITY_BREEZE_WIND_BURST, SoundCategory.PLAYERS, 1f, 0.6f);
        w.playSound(c, Sound.ITEM_ELYTRA_FLYING, SoundCategory.PLAYERS, 0.8f, 0.7f);
        // 實體外觀：外層寬漏斗慢轉、內層窄漏斗反向快轉（外層寬＝範圍直徑），開場一圈風環
        SkillFx.twister(plugin, "wind", c, r, 8, 62, 0.35f);
        SkillFx.twister(plugin, "wind", c, r * 0.5, 9.5, 62, -0.7f);
        SkillFx.ring(plugin, "wind", c, r, 4);
        final int pulses = 5;
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline()) { cancel(); return; }
                // 螺旋氣流：三條旋臂往上捲
                double base = t * 0.45;
                for (int arm = 0; arm < 3; arm++) {
                    for (int k = 0; k < 4; k++) {
                        double h = 0.4 + k * 1.6, rr = r * (0.35 + 0.18 * k), a = base + arm * 2.094 + k * 0.5;
                        Location l = c.clone().add(Math.cos(a) * rr, h, Math.sin(a) * rr);
                        w.spawnParticle(Particle.CLOUD, l, 0, -Math.sin(a) * 0.35, 0.08, Math.cos(a) * 0.35, 1.0);
                    }
                }
                if (t % 10 == 0 && t > 0) w.playSound(c, Sound.ENTITY_BREEZE_WHIRL, SoundCategory.PLAYERS, 1f, 0.6f);
                // 每 2 tick 把敵人往繞圈的方向推（往內＋切線＋一點點上抬），看起來是被捲進去轉
                for (LivingEntity e : targets(c, r)) {
                    Vector in = c.toVector().subtract(e.getLocation().toVector()).setY(0);
                    if (in.lengthSquared() < 0.04) continue;
                    double dd = in.length();
                    in.multiply(1 / dd);
                    Vector tan = new Vector(-in.getZ(), 0, in.getX());
                    boolean boss = dmg().bossTier(e) != null;
                    Vector v = boss ? in.multiply(0.06)
                            : in.multiply(dd > 1.2 ? 0.16 : 0.02).add(tan.multiply(0.32)).setY(0.06);
                    e.setVelocity(e.getVelocity().multiply(0.5).add(v));
                }
                if (t % 10 == 0 && t / 10 < pulses) {
                    for (LivingEntity e : targets(c, r)) strike(p, d, e, coef / 7.5, false, "lightning", "wind");
                }
                if (t >= 60) {
                    // 收尾爆風：一圈往外的風環、閃一下、震動，小怪被甩出去
                    SkillFx.ring(plugin, "wind", c, r * 1.15, 3);
                    SkillFx.flash(plugin, "lightning", c.clone().add(0, 1.5, 0), 3.0);
                    w.playSound(c, Sound.ENTITY_BREEZE_WIND_BURST, SoundCategory.PLAYERS, 1.2f, 0.8f);
                    w.playSound(c, Sound.ENTITY_WIND_CHARGE_WIND_BURST, SoundCategory.PLAYERS, 1f, 0.6f);
                    w.spawnParticle(Particle.GUST_EMITTER_LARGE, c.clone().add(0, 1, 0), 1, 0, 0, 0, 0);
                    Juice.groundJolt(plugin, c, r + 5, 0.6);
                    for (LivingEntity e : targets(c, r * 1.15)) {
                        strike(p, d, e, coef / 3, false, "lightning", "wind");
                        if (dmg().bossTier(e) != null) continue;
                        Vector out = e.getLocation().toVector().subtract(c.toVector()).setY(0);
                        if (out.lengthSquared() < 0.01) out = new Vector(1, 0, 0);
                        e.setVelocity(out.normalize().multiply(0.9).setY(0.55));
                    }
                    cancel();
                    return;
                }
                t += 2;
            }
        }.runTaskTimer(plugin, 0L, 2L);
    }

    /** 地刺：瞄準處先預警，稍後石刺升起，範圍傷害並定身 1.5 秒。 */
    private void spike(Player p, PlayerData d, double coef, double am) {
        Location c = aim(p, 25);
        double r = (2.5 + d.rangeBonus()) * am;
        SkillFx.omen(plugin, "earth", c, r, 10);                   // 預兆：裂地長滿＝石刺竄出
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (!p.isOnline()) return;
            World w = c.getWorld();
            // 實體外觀：範圍內竄出一叢石刺、裂地、衝擊環、假碎石
            int n = (int) Math.max(6, Math.min(14, r * r * 0.9));
            for (int k = 0; k < n; k++) {
                double a = Math.random() * Math.PI * 2, rr = Math.sqrt(Math.random()) * r * 0.9;
                Location at = c.clone().add(Math.cos(a) * rr, 0, Math.sin(a) * rr);
                SkillFx.spike(plugin, "earth", at, 0.8 + Math.random() * 0.4, 1.4 + Math.random() * 0.9, 18);
            }
            SkillFx.ring(plugin, "earth", c, r, 3);
            SkillFx.mark(plugin, "earth", c, r, 70);
            SkillFx.debris(plugin, c, r, 5);
            Juice.groundJolt(plugin, c, r + 6, 0.8);
            w.playSound(c, Sound.BLOCK_STONE_BREAK, 1f, 0.6f);
            w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.4f, 1.6f);
            for (LivingEntity e : targets(c, r)) {
                strike(p, d, e, coef, false, "earth");
                e.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, 30, 6, false, true));
                Juice.hitstop(plugin, e, 3);
            }
        }, 10L);
    }

    /** 沙塵暴：原地 3 秒、每 0.5 秒一次傷害（總傷害＝coef），並讓敵人「模糊」。 */
    private void sandstorm(Player p, PlayerData d, double coef, double am) {
        Location c = p.getLocation().clone();
        double r = (4.5 + d.rangeBonus()) * am;
        World w = c.getWorld();
        w.playSound(c, Sound.ITEM_ELYTRA_FLYING, 1f, 0.6f);
        // 實體外觀：自己周圍一支沙塵旋風（寬＝範圍直徑），開場一圈沙環
        SkillFx.twister(plugin, "earth", c, r, 5.5, 62);
        SkillFx.ring(plugin, "earth", c, r, 4);
        final int pulses = 6;
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline()) { cancel(); return; }
                w.spawnParticle(Particle.BLOCK, c.clone().add(0, 1.2, 0), 18, r * 0.5, 0.8, r * 0.5, org.bukkit.Material.SAND.createBlockData());
                w.spawnParticle(Particle.CLOUD, c.clone().add(0, 0.8, 0), 5, r * 0.4, 0.4, r * 0.4, 0.02);
                for (LivingEntity e : targets(c, r)) {
                    strike(p, d, e, coef / pulses, false, "earth");
                    dmg().blur(e, 4000);
                }
                if (++t >= pulses) cancel();
            }
        }.runTaskTimer(plugin, 0L, 10L);
    }

    private void detonate(Player p, PlayerData d, double coef, double am) {
        Location c = p.getLocation();
        double r = (8 + d.rangeBonus()) * am;
        World w = c.getWorld();
        w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 0.8f, 1.4f);
        SkillFx.ring(plugin, c, r, 5);                     // 一圈外擴的環，讓人看到引爆範圍有多大
        int n = 0;
        for (LivingEntity e : targets(c, r)) {
            double remain = dmg().consumeBurn(p, e);
            if (remain < 0) continue;
            DamageService.Roll roll = dmg().roll(d, coef, true, "fire");
            dmg().hit(p, e, roll.amount() + remain * 1.5, roll.crit(), "fire");
            Location at = e.getLocation();
            // 每個被引爆的敵人身上：延遲一點點依序爆開（一串連爆比同時爆更好看）
            long delay = Math.min(10, n * 2L);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                SkillFx.flash(plugin, at.clone().add(0, 1, 0), 2.4);
                SkillFx.ring(plugin, at, 1.6, 2);
                w.spawnParticle(Particle.FLAME, at.clone().add(0, 1, 0), 12, 0.4, 0.5, 0.4, 0.06);
                w.playSound(at, Sound.ENTITY_GENERIC_EXPLODE, 0.5f, 1.5f);
            }, Math.max(1, delay));
            n++;
        }
    }

    public void forget(Player p) {
        deselect(p);
        extra.forget(p);
        summons.removeAll(p);
        lastBasic.remove(p.getUniqueId());
        cooldowns.remove(p.getUniqueId());
        casting.remove(p.getUniqueId());
        queued.remove(p.getUniqueId());
    }
}
