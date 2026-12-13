package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * 第三批技能（2026-12-13【草稿】）：冰霜滑行、冰牢、雷暴、大地衝鋒、毒系、寒霜光環與地震光環的週期效果。
 * 數值全部暫定，等實測。
 */
final class ElementSkills {
    private final MagicSurvivalPlugin plugin;
    private final CombatService c;
    private final Random rng = new Random();
    private final Map<UUID, Long> quakeNextMs = new HashMap<>();
    private long tick = 0;

    ElementSkills(MagicSurvivalPlugin plugin, CombatService c) {
        this.plugin = plugin;
        this.c = c;
        Bukkit.getScheduler().runTaskTimer(plugin, this::pulse, 40L, 2L);
    }

    private DamageService dmg() { return plugin.damage(); }

    // ---------------------------------------------------------------- 冰

    /** 冰霜滑行：向前滑約 5 格，沿路留下 3 秒冰霜，踩到的敵人受一次傷害、持續緩速。 */
    void frostGlide(Player p, PlayerData d, double coef) {
        Vector dir = c.flat(p);
        World w = p.getWorld();
        w.playSound(p.getLocation(), Sound.BLOCK_POWDER_SNOW_STEP, 1f, 0.8f);
        w.playSound(p.getLocation(), Sound.ENTITY_PLAYER_HURT_FREEZE, 0.5f, 1.6f);
        p.setVelocity(dir.clone().multiply(1.4).setY(0.1));
        p.setFallDistance(0);
        List<Location> trail = new ArrayList<>();
        Set<UUID> hit = new HashSet<>();
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || t > 60) { cancel(); return; }
                if (t < 8) {
                    Location here = p.getLocation().clone();
                    trail.add(here);
                    // 實體外觀：滑過的地方留一條冰霜帶，寬＝判定範圍，留到效果結束
                    if (t % 2 == 0) SkillFx.mark(plugin, "ice", here, 1.4, 60 - t);
                }
                for (Location l : trail) {
                    if (t % 8 == 0) {
                        w.spawnParticle(Particle.SNOWFLAKE, l.clone().add(0, 0.15, 0), 1, 0.35, 0.05, 0.35, 0.0);
                    }
                    if (t % 10 == 0) {
                        for (LivingEntity e : c.targets(l, 1.4)) {
                            if (hit.add(e.getUniqueId())) c.strike(p, d, e, coef, false, "ice");
                            c.chill(e, 40);
                        }
                    }
                }
                t++;
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    /** 冰牢：瞄準處冰封，傷害並凍結 1.5 秒（首領依階級縮短，之後 3 秒免疫）。 */
    void icePrison(Player p, PlayerData d, double coef, double am) {
        Location at = c.aim(p, 25);
        double r = (2.5 + d.rangeBonus()) * am;
        World w = at.getWorld();
        Markers.removeLater(plugin, Markers.disc(plugin, at, 2 * r, null), 10);
        w.playSound(at, Sound.BLOCK_GLASS_PLACE, 1f, 0.6f);
        w.playSound(at, Sound.ENTITY_PLAYER_HURT_FREEZE, 1f, 0.8f);
        // 實體外觀：冰霜環＋地面結霜（大小＝範圍）；被凍住的敵人四周立起冰晶柱圍成牢籠
        SkillFx.flash(plugin, "ice", at.clone().add(0, 1, 0), r * 1.4);
        SkillFx.ring(plugin, "ice", at, r, 3);
        SkillFx.mark(plugin, "ice", at, r, 50);
        for (int k = 0; k < 12; k++) {
            double a = rng.nextDouble() * Math.PI * 2, rr = rng.nextDouble() * r;
            w.spawnParticle(Particle.BLOCK, at.clone().add(Math.cos(a) * rr, 0.3 + rng.nextDouble() * 1.5, Math.sin(a) * rr), 2, 0.1, 0.1, 0.1, Material.PACKED_ICE.createBlockData());
        }
        for (LivingEntity e : c.targets(at, r)) {
            c.strike(p, d, e, coef, false, "ice");
            if (dmg().freeze(e, 30)) {
                double cage = Math.max(0.7, e.getWidth() * 0.75 + 0.3);
                double tall = Math.max(1.4, e.getHeight() * 1.2);
                for (int k = 0; k < 5; k++) {
                    double a = Math.PI * 2 * k / 5 + rng.nextDouble() * 0.4;
                    SkillFx.spike(plugin, "ice", e.getLocation().add(Math.cos(a) * cage, 0, Math.sin(a) * cage), 0.75, tall, 24);
                }
                new BukkitRunnable() {
                    int t = 0;

                    @Override
                    public void run() {
                        if (!e.isValid() || t++ > 6) { cancel(); return; }
                        w.spawnParticle(Particle.BLOCK, e.getLocation().add(0, e.getHeight() * 0.5, 0), 8, 0.35, e.getHeight() * 0.35, 0.35, Material.ICE.createBlockData());
                    }
                }.runTaskTimer(plugin, 0L, 5L);
            } else {
                c.chill(e, 40);
            }
        }
    }

    // ---------------------------------------------------------------- 風暴

    /** 雷暴：約 6 秒、15 道閃電，落在自己身邊 8 格內（優先打敵人），施放期間可以移動。 */
    void thunderstorm(Player p, PlayerData d, double coef, double am) {
        final double radius = 8 + d.rangeBonus();
        final double hitR = 1.6 * am + d.rangeBonus() * 0.2;
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_LIGHTNING_BOLT_THUNDER, 0.8f, 0.7f);
        new BukkitRunnable() {
            int n = 0;

            @Override
            public void run() {
                if (!p.isOnline() || p.isDead() || n >= 15) { cancel(); return; }
                n++;
                Location me = p.getLocation();
                World w = me.getWorld();
                List<LivingEntity> near = c.targets(me, radius);
                Location at;
                if (!near.isEmpty() && rng.nextDouble() < 0.7) {
                    at = near.get(rng.nextInt(near.size())).getLocation();
                } else {
                    double a = rng.nextDouble() * Math.PI * 2, rr = 2 + rng.nextDouble() * (radius - 2);
                    at = me.clone().add(Math.cos(a) * rr, 0, Math.sin(a) * rr);
                    at = w.getHighestBlockAt(at).getLocation().add(0.5, 1, 0.5);
                    if (Math.abs(at.getY() - me.getY()) > 6) at.setY(me.getY());
                }
                w.strikeLightningEffect(at);
                // 實體外觀：每道雷的落點閃光、電環（外緣＝範圍）、電灼痕跡
                SkillFx.flash(plugin, "lightning", at.clone().add(0, 1, 0), 3.0);
                SkillFx.ring(plugin, "lightning", at, hitR, 2);
                SkillFx.mark(plugin, "lightning", at, hitR, 50);
                w.spawnParticle(Particle.ELECTRIC_SPARK, at.clone().add(0, 1, 0), 10, 0.5, 0.8, 0.5, 0.2);
                for (LivingEntity e : c.targets(at, hitR)) {
                    c.strike(p, d, e, coef, false, "lightning");
                    Juice.hitstop(plugin, e, 2);
                }
            }
        }.runTaskTimer(plugin, 0L, 8L);
    }

    // ---------------------------------------------------------------- 地面

    /** 大地衝鋒：向前約 4 格，撞開路上的敵人；衝鋒中與之後 1 秒受到的傷害減半。 */
    void earthCharge(Player p, PlayerData d, double coef) {
        Vector dir = c.flat(p);
        World w = p.getWorld();
        w.playSound(p.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 0.6f, 1.3f);
        p.setVelocity(dir.clone().multiply(1.25).setY(0.08));
        Status.vulnerable(p, 1500, 0.5);
        Set<UUID> hit = new HashSet<>();
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || t++ > 12) { cancel(); return; }
                Location l = p.getLocation();
                // 實體外觀：衝過的路面裂開（寬＝判定範圍）
                if (t % 2 == 0 && t < 10) SkillFx.mark(plugin, "earth", l, 1.6, 50);
                w.spawnParticle(Particle.BLOCK, l.clone().add(0, 0.2, 0), 3, 0.4, 0.1, 0.4, Material.DIRT.createBlockData());
                for (LivingEntity e : c.targets(l, 1.6)) {
                    if (!hit.add(e.getUniqueId())) continue;
                    c.strike(p, d, e, coef, false, "earth");
                    SkillFx.debris(plugin, e.getLocation(), 1.4, 3);
                    Juice.hitstop(plugin, e, 3);
                    Juice.shake(plugin, p, 0.4);
                    w.playSound(e.getLocation(), Sound.BLOCK_STONE_BREAK, 0.8f, 0.7f);
                    if (dmg().bossTier(e) == null) e.setVelocity(e.getVelocity().add(dir.clone().multiply(0.9).setY(0.35)));
                }
            }
        }.runTaskTimer(plugin, 0L, 1L);
    }

    // ---------------------------------------------------------------- 毒

    /** 毒雲：瞄準處 8 秒，每秒一次傷害（每次 coef/5）並讓裡面的敵人中毒 5 秒。12/13 使用者：毒要更持久、範圍更大，魔力才划算。 */
    void toxicCloud(Player p, PlayerData d, double coef, double am) {
        Location at = c.aim(p, 25);
        double r = (3.6 + d.rangeBonus()) * am;
        World w = at.getWorld();
        w.playSound(at, Sound.ENTITY_SPLASH_POTION_BREAK, 1f, 0.6f);
        Markers.removeLater(plugin, Markers.disc(plugin, at, 2 * r, null), 160);
        FogFx.poisonCloud(plugin, at, r, 160);                       // 材質包毒霧（取代藥水漩渦粒子）
        new BukkitRunnable() {
            int t = 0;

            @Override
            public void run() {
                if (!p.isOnline() || t >= 8) { cancel(); return; }
                t++;
                w.spawnParticle(Particle.DUST, at.clone().add(0, 0.4, 0), 6, r * 0.4, 0.3, r * 0.4, 0.0, CombatService.POISON_DUST);
                for (LivingEntity e : c.targets(at, r)) {
                    c.strike(p, d, e, coef / 5, false, "poison");
                    dmg().poison(p, e, coef * 0.14, 5000);
                }
            }
        }.runTaskTimer(plugin, 0L, 20L);
    }

    /** 腐蝕：範圍傷害，讓敵人 9 秒內受到的傷害 +20%（首領 +10%）。 */
    void corrosion(Player p, PlayerData d, double coef, double am) {
        Location at = c.aim(p, 25);
        double r = (3.2 + d.rangeBonus()) * am;
        World w = at.getWorld();
        Markers.removeLater(plugin, Markers.disc(plugin, at, 2 * r, null), 10);
        w.playSound(at, Sound.BLOCK_LAVA_EXTINGUISH, 0.8f, 1.4f);
        w.spawnParticle(Particle.BLOCK, at.clone().add(0, 0.5, 0), 40, r * 0.4, 0.4, r * 0.4, Material.SLIME_BLOCK.createBlockData());
        FogFx.poisonBurst(plugin, at, r, true);
        for (LivingEntity e : c.targets(at, r)) {
            c.strike(p, d, e, coef, false, "poison");
            dmg().corrode(e, dmg().bossTier(e) == null ? 1.20 : 1.10, 9000);
        }
    }

    boolean hasPoisoned(Player p, PlayerData d) {
        for (LivingEntity e : c.targets(p.getLocation(), 8 + d.rangeBonus())) if (dmg().isPoisoned(e)) return true;
        return false;
    }

    /** 瘟疫：身邊每個中毒的敵人爆出毒霧，把毒傳給它周圍 4 格的敵人並刷新時間，自己也吃一小段傷害。 */
    void plague(Player p, PlayerData d, double coef, double am) {
        World w = p.getWorld();
        w.playSound(p.getLocation(), Sound.ENTITY_WITCH_DRINK, 1f, 0.6f);
        double spreadR = 4 * am;
        List<LivingEntity> sick = new ArrayList<>();
        for (LivingEntity e : c.targets(p.getLocation(), 8 + d.rangeBonus())) if (dmg().isPoisoned(e)) sick.add(e);
        for (LivingEntity src : sick) {
            Location l = src.getLocation().add(0, src.getHeight() * 0.5, 0);
            FogFx.poisonBurst(plugin, l, spreadR, false);
            c.strike(p, d, src, coef, false, "poison");
            for (LivingEntity e : c.targets(src.getLocation(), spreadR)) {
                if (e != src) dmg().spreadPoison(src, e, 8000);
            }
        }
    }

    // ---------------------------------------------------------------- 光環週期

    private void pulse() {
        tick += 2;
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().get(p);
            if (d == null || d.auraSuspended || d.auras.isEmpty()) continue;
            if (plugin.cityBuilder() != null && plugin.cityBuilder().isCity(p.getWorld())) continue;
            if (d.auras.containsKey("frost_aura") && tick % 10 == 0) frostAura(p);
            if (d.auras.containsKey("earthquake")) earthquake(p, d);
            if (tick % 60 == 0) auraLook(p, d);
        }
    }

    /** 光環的實體外觀：每 3 秒在腳下浮出一圈淡淡的環。寒霜光環的環＝作用範圍（4 格），其他是自身增益的小環。 */
    private void auraLook(Player p, PlayerData d) {
        if (p.isInvisible() || p.getGameMode() == org.bukkit.GameMode.SPECTATOR) return;
        Location me = p.getLocation();
        if (d.auras.containsKey("frost_aura")) SkillFx.ring(plugin, "ice", me, 4, 8);
        if (d.auras.containsKey("granite_shield")) SkillFx.ring(plugin, "earth", me, 1.1, 5);
        if (d.auras.containsKey("wind_blessing")) SkillFx.ring(plugin, "lightning", me, 1.1, 5);
        if (d.auras.containsKey("venom_aura")) SkillFx.ring(plugin, "poison", me, 1.1, 5);
    }

    private void frostAura(Player p) {
        Location me = p.getLocation();
        List<LivingEntity> near = c.targets(me, 4);
        if (near.isEmpty()) return;
        for (LivingEntity e : near) {
            if (!e.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS)
                    || e.getPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS).getDuration() < 15) {
                e.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, 30, 0, false, true));
            }
            p.getWorld().spawnParticle(Particle.SNOWFLAKE, e.getLocation().add(0, e.getHeight() * 0.6, 0), 2, 0.2, 0.2, 0.2, 0.0);
        }
    }

    /** 在安全區（主城、要塞小木屋周圍）地震暫停。 */
    private boolean safe(Player p) {
        if (plugin.fort() != null && plugin.fort().inSafeZone(p.getLocation())) return true;
        return plugin.death() != null && plugin.death().blocked(p);
    }

    private void earthquake(Player p, PlayerData d) {
        long now = System.currentTimeMillis();
        Long next = quakeNextMs.get(p.getUniqueId());
        if (next != null && now < next) return;
        if (safe(p)) return;
        // 找身上等級最高的地震寶石，讀它的輔助（範圍擴大、法術傷害提升、快速施放）
        Gems.Gem best = null;
        for (ItemStack st : p.getInventory().getContents()) {
            Gems.Gem g = Gems.read(st);
            if (g != null && g.skill().equals("earthquake") && (best == null || g.level() > best.level())) best = g;
        }
        Skills.Def def = Skills.get("earthquake");
        if (best == null || def == null) return;
        Supports.Mods m = Supports.mods(def, best.supports());
        long interval = (long) (1000 / Math.max(0.5, 1.0 + m.castSpeed()));
        quakeNextMs.put(p.getUniqueId(), now + interval);
        if (!p.isOnGround()) return;                       // 人在空中不震
        Location me = p.getLocation();
        double r = (4 + d.rangeBonus()) * m.area();
        List<LivingEntity> hit = new ArrayList<>();
        for (LivingEntity e : me.getWorld().getNearbyLivingEntities(me, r, 2, r)) {
            if (!dmg().isTarget(e) || !e.isOnGround()) continue;
            if (Math.abs(e.getLocation().getY() - me.getY()) > 1.01) continue;      // 只打跟自己同一層地面（Y ±1）
            double dx = e.getLocation().getX() - me.getX(), dz = e.getLocation().getZ() - me.getZ();
            if (dx * dx + dz * dz > r * r) continue;
            hit.add(e);
        }
        if (hit.isEmpty() && d.quakeNearbyOnly) return;    // 設定：身邊沒敵人就不震（不出特效、不出聲）
        World w = me.getWorld();
        var below = me.clone().add(0, -0.5, 0).getBlock().getBlockData();
        if (below.getMaterial().isAir()) below = Material.DIRT.createBlockData();
        // 實體外觀：每次震動一圈裂地環（外緣＝範圍），幾塊碎石跳起
        SkillFx.ring(plugin, "earth", me, r, 4);
        SkillFx.debris(plugin, me, r, 3);
        int n = Math.max(8, (int) (r * 3));
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n, rr = r * (0.3 + 0.7 * rng.nextDouble());
            w.spawnParticle(Particle.BLOCK, me.getX() + Math.cos(a) * rr, me.getY() + 0.1, me.getZ() + Math.sin(a) * rr, 2, 0.1, 0.05, 0.1, below);
        }
        w.playSound(me, Sound.BLOCK_ROOTED_DIRT_BREAK, 0.6f, 0.6f);
        double coef = def.coef() * Skills.levelMult(best.level()) * m.dmg();
        for (LivingEntity e : hit) c.strike(p, d, e, coef, false, "earth");
    }

    void forget(Player p) { quakeNextMs.remove(p.getUniqueId()); }
}
