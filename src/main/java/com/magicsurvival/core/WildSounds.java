package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Creeper;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;

import java.util.HashMap;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/**
 * 野外魔物的叫聲（12/13）：原版身體的聲音跟外觀對不上的（例如野豬人用殭屍聲、蠍子用劫掠獸聲），
 * 把本體設成靜音，改由這裡播合物種的聲音（原版音效＋調音高，沒有外部音檔）。
 * 原版聲音本來就合適的（狼、骷髏、北極熊…）不在表裡，維持原樣。
 */
final class WildSounds implements Listener {

    /** 一種聲音：音效、音量、音高（實際播放時再加 ±8% 隨機）。 */
    record S(Sound sound, float vol, float pitch) { }

    /** 一隻魔物的整組聲音。stride：走幾格響一次腳步（0＝不播腳步）。 */
    record Set(S ambient, S hurt, S death, S step, double stride, S attack, S shoot) { }

    private static S s(Sound snd, double vol, double pitch) { return new S(snd, (float) vol, (float) pitch); }

    static final Map<String, Set> TABLE = new HashMap<>();

    static {
        // ---- 地表第一、二批（借殭屍、劫掠獸、夜魘身體的）
        TABLE.put("boar_man", new Set(s(Sound.ENTITY_HOGLIN_AMBIENT, 1, 1.05), s(Sound.ENTITY_HOGLIN_HURT, 1, 1.05), s(Sound.ENTITY_HOGLIN_DEATH, 1, 1.05),
                s(Sound.ENTITY_HOGLIN_STEP, 0.5, 1.1), 1.4, s(Sound.ENTITY_HOGLIN_ATTACK, 1, 1.1), null));
        TABLE.put("ember_lizard", new Set(s(Sound.ENTITY_STRIDER_AMBIENT, 0.8, 1.3), s(Sound.ENTITY_CAT_HISS, 0.9, 0.8), s(Sound.ENTITY_STRIDER_DEATH, 1, 1.3),
                s(Sound.ENTITY_STRIDER_STEP, 0.4, 1.4), 1.0, s(Sound.ENTITY_CAT_HISS, 0.9, 0.7), s(Sound.ENTITY_BLAZE_SHOOT, 0.9, 1.3)));
        TABLE.put("thunder_bird", new Set(s(Sound.ENTITY_PARROT_AMBIENT, 1, 0.6), s(Sound.ENTITY_PARROT_HURT, 1, 0.6), s(Sound.ENTITY_PARROT_DEATH, 1, 0.6),
                s(Sound.ENTITY_ENDER_DRAGON_FLAP, 0.35, 1.7), 2.5, s(Sound.ENTITY_PARROT_AMBIENT, 1, 0.5), null));
        TABLE.put("storm_hawk", new Set(s(Sound.ENTITY_PARROT_AMBIENT, 1, 0.8), s(Sound.ENTITY_PARROT_HURT, 1, 0.8), s(Sound.ENTITY_PARROT_DEATH, 1, 0.8),
                s(Sound.ENTITY_ENDER_DRAGON_FLAP, 0.4, 1.5), 2.5, s(Sound.ENTITY_PARROT_AMBIENT, 1, 0.7), null));
        TABLE.put("storm_queen", new Set(s(Sound.ENTITY_PARROT_AMBIENT, 1.4, 0.5), s(Sound.ENTITY_PARROT_HURT, 1.4, 0.5), s(Sound.ENTITY_PARROT_DEATH, 1.4, 0.5),
                s(Sound.ENTITY_ENDER_DRAGON_FLAP, 0.6, 1.2), 3.0, s(Sound.ENTITY_PARROT_AMBIENT, 1.4, 0.45), null));
        TABLE.put("rock_beast", new Set(s(Sound.ENTITY_RAVAGER_AMBIENT, 0.8, 1.2), s(Sound.ENTITY_RAVAGER_HURT, 0.9, 1.2), s(Sound.ENTITY_RAVAGER_DEATH, 0.9, 1.2),
                s(Sound.BLOCK_STONE_STEP, 0.7, 0.7), 1.6, s(Sound.ENTITY_RAVAGER_ATTACK, 0.9, 1.2), null));
        TABLE.put("bog_toad", new Set(s(Sound.ENTITY_FROG_AMBIENT, 1.2, 0.6), s(Sound.ENTITY_FROG_HURT, 1.2, 0.6), s(Sound.ENTITY_FROG_DEATH, 1.2, 0.6),
                s(Sound.BLOCK_MUD_STEP, 0.6, 0.8), 1.4, s(Sound.ENTITY_FROG_TONGUE, 1.2, 0.6), null));
        TABLE.put("rock_thrower", new Set(s(Sound.ENTITY_PILLAGER_AMBIENT, 0.8, 1.3), s(Sound.ENTITY_PILLAGER_HURT, 0.9, 1.3), s(Sound.ENTITY_PILLAGER_DEATH, 0.9, 1.3),
                s(Sound.BLOCK_STONE_STEP, 0.35, 1.2), 1.2, s(Sound.ENTITY_PLAYER_ATTACK_WEAK, 0.8, 0.9), s(Sound.ENTITY_WITCH_THROW, 1, 0.8)));
        TABLE.put("lava_salamander", new Set(s(Sound.ENTITY_STRIDER_AMBIENT, 1, 0.6), s(Sound.ENTITY_STRIDER_HURT, 1, 0.6), s(Sound.ENTITY_STRIDER_DEATH, 1, 0.6),
                s(Sound.ENTITY_STRIDER_STEP, 0.6, 0.7), 1.5, s(Sound.ENTITY_CAT_HISS, 1, 0.5), null));
        TABLE.put("rock_golem", new Set(s(Sound.BLOCK_GRINDSTONE_USE, 0.5, 0.6), s(Sound.BLOCK_STONE_BREAK, 1, 0.7), s(Sound.BLOCK_DEEPSLATE_BREAK, 1.2, 0.5),
                s(Sound.ENTITY_IRON_GOLEM_STEP, 0.7, 1.1), 1.6, s(Sound.ENTITY_IRON_GOLEM_ATTACK, 1, 1.0), null));
        TABLE.put("marsh_scorpion", new Set(s(Sound.ENTITY_SPIDER_AMBIENT, 0.9, 0.8), s(Sound.ENTITY_SPIDER_HURT, 0.9, 0.8), s(Sound.ENTITY_SPIDER_DEATH, 0.9, 0.8),
                s(Sound.ENTITY_SPIDER_STEP, 0.5, 0.8), 1.2, s(Sound.ENTITY_SPIDER_HURT, 0.8, 1.2), null));
        TABLE.put("frost_king", new Set(s(Sound.ENTITY_WOLF_GROWL, 1.4, 0.6), s(Sound.ENTITY_WOLF_HURT, 1.4, 0.6), s(Sound.ENTITY_WOLF_DEATH, 1.4, 0.55),
                s(Sound.BLOCK_SNOW_STEP, 0.8, 0.7), 1.8, s(Sound.ENTITY_WOLF_GROWL, 1.4, 0.75), null));
        TABLE.put("quake_colossus", new Set(s(Sound.BLOCK_GRINDSTONE_USE, 0.8, 0.5), s(Sound.BLOCK_DEEPSLATE_BREAK, 1.4, 0.6), s(Sound.BLOCK_DEEPSLATE_BREAK, 2, 0.4),
                s(Sound.ENTITY_IRON_GOLEM_STEP, 1, 0.7), 2.0, s(Sound.ENTITY_IRON_GOLEM_ATTACK, 1.4, 0.7), null));
        TABLE.put("snake_mother", new Set(s(Sound.ENTITY_CAT_HISS, 1.2, 0.6), s(Sound.ENTITY_WITCH_HURT, 1.2, 0.7), s(Sound.ENTITY_WITCH_DEATH, 1.2, 0.6),
                s(Sound.BLOCK_SAND_STEP, 0.5, 0.7), 1.6, s(Sound.ENTITY_CAT_HISS, 1.2, 0.5), null));
        TABLE.put("ash_king", new Set(s(Sound.ENTITY_RAVAGER_AMBIENT, 1.2, 0.8), s(Sound.ENTITY_RAVAGER_HURT, 1.2, 0.8), s(Sound.ENTITY_RAVAGER_DEATH, 1.2, 0.75),
                s(Sound.ENTITY_RAVAGER_STEP, 0.8, 0.8), 1.8, s(Sound.ENTITY_RAVAGER_ROAR, 1.2, 1.0), null));
        TABLE.put("lantern_wraith", new Set(s(Sound.ENTITY_VEX_AMBIENT, 1, 0.6), s(Sound.ENTITY_VEX_HURT, 1, 0.6), s(Sound.ENTITY_VEX_DEATH, 1, 0.6),
                null, 0, s(Sound.ENTITY_VEX_CHARGE, 1, 0.6), s(Sound.ENTITY_BLAZE_SHOOT, 0.7, 0.6)));
        TABLE.put("scorch_scorpion", new Set(s(Sound.ENTITY_SPIDER_AMBIENT, 1, 0.6), s(Sound.ENTITY_SPIDER_HURT, 1, 0.6), s(Sound.ENTITY_SPIDER_DEATH, 1, 0.55),
                s(Sound.BLOCK_BASALT_STEP, 0.7, 0.8), 1.3, s(Sound.ENTITY_SPIDER_HURT, 1, 1.0), null));
        TABLE.put("gravel_worm", new Set(s(Sound.ENTITY_SILVERFISH_AMBIENT, 1, 0.5), s(Sound.ENTITY_SILVERFISH_HURT, 1, 0.5), s(Sound.ENTITY_SILVERFISH_DEATH, 1, 0.45),
                s(Sound.BLOCK_GRAVEL_STEP, 0.7, 0.8), 1.0, s(Sound.ENTITY_SILVERFISH_HURT, 1, 0.7), null));
        TABLE.put("spore_shroom", new Set(s(Sound.BLOCK_FUNGUS_STEP, 1, 0.6), s(Sound.ENTITY_PUFFER_FISH_BLOW_OUT, 1, 0.7), s(Sound.ENTITY_PUFFER_FISH_BLOW_UP, 1.2, 0.5),
                s(Sound.BLOCK_FUNGUS_STEP, 0.5, 0.9), 1.2, s(Sound.BLOCK_FUNGUS_BREAK, 1, 0.7), null));
        TABLE.put("muspel_guard", new Set(s(Sound.ENTITY_BLAZE_AMBIENT, 1, 0.5), s(Sound.ENTITY_IRON_GOLEM_HURT, 1, 0.8), s(Sound.ENTITY_BLAZE_DEATH, 1.4, 0.45),
                s(Sound.BLOCK_NETHERITE_BLOCK_STEP, 0.8, 0.7), 1.6, s(Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1.2, 0.6), null));
        TABLE.put("ice_bear_king", new Set(s(Sound.ENTITY_POLAR_BEAR_AMBIENT, 1.4, 0.6), s(Sound.ENTITY_POLAR_BEAR_HURT, 1.4, 0.6), s(Sound.ENTITY_POLAR_BEAR_DEATH, 1.4, 0.55),
                s(Sound.ENTITY_POLAR_BEAR_STEP, 1, 0.7), 2.0, s(Sound.ENTITY_POLAR_BEAR_WARNING, 1.4, 0.6), null));
        TABLE.put("thunder_cyclops", new Set(s(Sound.ENTITY_RAVAGER_AMBIENT, 1.2, 0.55), s(Sound.ENTITY_RAVAGER_HURT, 1.2, 0.6), s(Sound.ENTITY_RAVAGER_DEATH, 1.4, 0.5),
                s(Sound.ENTITY_IRON_GOLEM_STEP, 1, 0.6), 2.2, s(Sound.ENTITY_RAVAGER_ATTACK, 1.2, 0.6), null));
        TABLE.put("stone_jotun", new Set(s(Sound.BLOCK_GRINDSTONE_USE, 0.9, 0.4), s(Sound.BLOCK_DEEPSLATE_BREAK, 1.4, 0.5), s(Sound.BLOCK_DEEPSLATE_BREAK, 2, 0.35),
                s(Sound.ENTITY_IRON_GOLEM_STEP, 1.2, 0.55), 2.4, s(Sound.ENTITY_IRON_GOLEM_ATTACK, 1.4, 0.55), s(Sound.ENTITY_WITCH_THROW, 1.2, 0.4)));
        TABLE.put("nidhogg_whelp", new Set(s(Sound.ENTITY_ENDER_DRAGON_GROWL, 0.7, 1.7), s(Sound.ENTITY_ENDER_DRAGON_HURT, 0.8, 1.6), s(Sound.ENTITY_RAVAGER_DEATH, 1.2, 0.9),
                s(Sound.ENTITY_RAVAGER_STEP, 0.7, 1.1), 1.8, s(Sound.ENTITY_ENDER_DRAGON_GROWL, 0.6, 1.9), null));
        // ---- 地下、召喚小怪
        TABLE.put("sulfur_gecko", new Set(s(Sound.ENTITY_FROG_AMBIENT, 0.7, 1.7), s(Sound.ENTITY_FROG_HURT, 0.9, 1.6), s(Sound.ENTITY_FROG_DEATH, 0.9, 1.5),
                s(Sound.BLOCK_SAND_STEP, 0.4, 1.4), 0.7, null, null));
        TABLE.put("cotton_sprite", new Set(s(Sound.ENTITY_ALLAY_AMBIENT_WITHOUT_ITEM, 0.6, 1.3), s(Sound.ENTITY_ALLAY_HURT, 0.9, 1.3), s(Sound.ENTITY_ALLAY_DEATH, 0.9, 1.2),
                null, 0, null, null));
        TABLE.put("cave_olm", new Set(s(Sound.ENTITY_AXOLOTL_IDLE_AIR, 0.8, 0.7), s(Sound.ENTITY_AXOLOTL_HURT, 1, 0.7), s(Sound.ENTITY_AXOLOTL_DEATH, 1, 0.65),
                s(Sound.BLOCK_MUD_STEP, 0.5, 1.2), 1.0, s(Sound.ENTITY_AXOLOTL_ATTACK, 1, 0.7), null));
        TABLE.put("lost_dwarf", new Set(s(Sound.ENTITY_PILLAGER_AMBIENT, 0.9, 0.8), s(Sound.ENTITY_PILLAGER_HURT, 1, 0.8), s(Sound.ENTITY_PILLAGER_DEATH, 1, 0.8),
                s(Sound.BLOCK_STONE_STEP, 0.4, 1.1), 1.0, s(Sound.BLOCK_ANVIL_LAND, 0.4, 1.6), s(Sound.ENTITY_WITCH_THROW, 1, 0.9)));
        TABLE.put("hatchling", new Set(s(Sound.ENTITY_CAT_HISS, 0.5, 1.6), s(Sound.ENTITY_CAT_HISS, 0.6, 1.3), s(Sound.ENTITY_SILVERFISH_DEATH, 0.7, 1.2),
                null, 0, s(Sound.ENTITY_CAT_HISS, 0.6, 1.5), null));
    }

    private final MagicSurvivalPlugin plugin;
    private final WildService wild;
    private final Random rng = new Random();
    /** 換了聲音的魔物：上次記錄的位置、累積的步距、上次哀嚎的時間、自爆蓄力。 */
    private final Map<UUID, Track> tracked = new HashMap<>();

    private static final class Track {
        final Set set; Location last; double walked; long lastHurt, nextAmbient; int fuse;
        Track(Set set) { this.set = set; }
    }

    WildSounds(MagicSurvivalPlugin plugin, WildService wild) {
        this.plugin = plugin;
        this.wild = wild;
    }

    void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::fast, 20L, 2L);
    }

    /** 生成或重新載入時呼叫：表裡有的就靜音本體，改由這裡播。 */
    void setup(LivingEntity le, WildService.Def d) {
        Set set = TABLE.get(d.id());
        if (set == null) return;
        le.setSilent(true);
        Track t = new Track(set);
        t.last = le.getLocation();
        t.nextAmbient = System.currentTimeMillis() + 2000 + rng.nextInt(6000);
        tracked.put(le.getUniqueId(), t);
    }

    private void play(Entity e, S x) {
        if (x == null) return;
        e.getWorld().playSound(e.getLocation(), x.sound(), SoundCategory.HOSTILE, x.vol(), x.pitch() * (0.92f + rng.nextFloat() * 0.16f));
    }

    /** 每 0.5 秒（WildService 的週期）：隨機叫一聲，平均 6～10 秒一次；被打中或剛叫過就等久一點。 */
    void tick(LivingEntity le, WildService.Def d) {
        Track t = tracked.get(le.getUniqueId());
        if (t == null) return;
        long now = System.currentTimeMillis();
        if (now < t.nextAmbient) return;
        t.nextAmbient = now + 5000 + rng.nextInt(7000);
        play(le, t.set.ambient());
    }

    /** 每 2 tick：腳步（依走過的距離）、硫磺壁虎的引信聲與膨脹。 */
    private void fast() {
        var it = tracked.entrySet().iterator();
        while (it.hasNext()) {
            var en = it.next();
            Entity e = Bukkit.getEntity(en.getKey());
            if (!(e instanceof LivingEntity le) || !e.isValid() || e.isDead()) { it.remove(); continue; }
            Track t = en.getValue();
            Location l = e.getLocation();
            if (t.last != null && t.last.getWorld() == l.getWorld() && t.set.step() != null && t.set.stride() > 0) {
                double dx = l.getX() - t.last.getX(), dz = l.getZ() - t.last.getZ();
                double d = Math.sqrt(dx * dx + dz * dz);
                if (d < 2 && (le.isOnGround() || le instanceof org.bukkit.entity.Flying || le.getType() == org.bukkit.entity.EntityType.PHANTOM)) {
                    t.walked += d;
                    if (t.walked >= t.set.stride()) { t.walked = 0; play(e, t.set.step()); }
                }
            }
            t.last = l;
            if (e instanceof Creeper c) {
                int f = c.getFuseTicks();
                if (f > 0 && t.fuse == 0) {
                    e.getWorld().playSound(l, Sound.ENTITY_CREEPER_PRIMED, SoundCategory.HOSTILE, 1f, 0.7f);
                }
                if (f != t.fuse) BossVisual.grow(c, f > 0 ? 1.0 + 0.35 * f / Math.max(1, c.getMaxFuseTicks()) : 1.0);
                t.fuse = f;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHurt(EntityDamageEvent e) {
        Track t = tracked.get(e.getEntity().getUniqueId());
        if (t == null || !(e.getEntity() instanceof LivingEntity le) || e.getFinalDamage() <= 0) return;
        long now = System.currentTimeMillis();
        // 五層命中聲的第 5 層（12/13 技能手感第三輪）：叫聲比命中聲晚 2 tick 才出來，同一隻 0.7 秒內只叫一次，連段不會吵
        if (now - t.lastHurt < 700) return;
        t.lastHurt = now;
        t.nextAmbient = Math.max(t.nextAmbient, now + 3000);
        if (le.getHealth() - e.getFinalDamage() > 0)
            Bukkit.getScheduler().runTaskLater(plugin, () -> { if (le.isValid() && !le.isDead()) play(le, t.set.hurt()); }, 2L);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(EntityDeathEvent e) {
        Track t = tracked.remove(e.getEntity().getUniqueId());
        if (t != null) play(e.getEntity(), t.set.death());
    }

    /** 近戰出手（原版的出手聲被靜音了）。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onAttack(EntityDamageByEntityEvent e) {
        Track t = tracked.get(e.getDamager().getUniqueId());
        if (t != null) play(e.getDamager(), t.set.attack());
    }

    /** 遠程出手：射箭、丟東西、火球（原版的出手聲被靜音了）；模型同時做投擲動作。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onShoot(ProjectileLaunchEvent e) {
        Projectile pr = e.getEntity();
        if (!(pr.getShooter() instanceof LivingEntity sh) || !wild.isWild(sh)) return;
        Track t = tracked.get(sh.getUniqueId());
        if (t != null) play(sh, t.set.shoot());
        if (sh instanceof Mob m && BossVisual.has(m)) BossVisual.act(m, "rock");
    }
}
