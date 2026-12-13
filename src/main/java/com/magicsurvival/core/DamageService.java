package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ArmorStand;
import org.bukkit.entity.Display;
import org.bukkit.entity.Enemy;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.persistence.PersistentDataType;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.Random;
import java.util.UUID;

/** 玩家對怪物的傷害管線：算傷害、暴擊、傷害數字、燃燒（持續傷害歸屬施放者）。 */
public class DamageService {
    /** 燃燒：每秒 20%，持續 6 秒（設計書【暫定】）。 */
    private static final double BURN_PER_SEC = 0.20;
    private static final long BURN_MS = 6000;

    private final MagicSurvivalPlugin plugin;
    private final Random rng = new Random();
    private final NamespacedKey targetKey;
    private final NamespacedKey hpScaleKey;
    private final NamespacedKey elementKey;
    private final Map<UUID, Burn> burns = new HashMap<>();
    /** 中毒：同一個目標只有一份毒，新的毒比較強就換掉，時間取較長者。 */
    private final Map<UUID, Burn> poisons = new HashMap<>();
    /** 腐蝕：目標受到的傷害倍率與到期時間。 */
    private final Map<UUID, double[]> corrode = new HashMap<>();
    /** 硬控（凍結）：免疫到期時間、我們關掉 AI 的目標。 */
    private final Map<UUID, Long> ccImmune = new HashMap<>();
    private final java.util.Set<UUID> frozenByUs = new java.util.HashSet<>();
    /** 召喚物標記：玩家技能打不到、不會被當成怪物。 */
    public final NamespacedKey summonKey;
    private boolean poisonTick = false;
    /** 我們自己造成傷害的瞬間為 true，讓監聽器不要把它當成玩家的左鍵攻擊。 */
    public boolean hitting = false;
    private boolean burnTick = false;

    /** dps 是每秒傷害的實際數值（施放當下快照）。 */
    private static final class Burn {
        final UUID owner;
        final double dps;
        long endMs;
        Burn(UUID owner, double dps, long endMs) {
            this.owner = owner;
            this.dps = dps;
            this.endMs = endMs;
        }
    }

    public DamageService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.targetKey = new NamespacedKey(plugin, "ms_target");
        this.hpScaleKey = new NamespacedKey(plugin, "ms_hp_scale");
        this.elementKey = new NamespacedKey(plugin, "ms_el");
        this.summonKey = new NamespacedKey(plugin, "ms_summon");
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickBurns, 20L, 20L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tickPoisons, 30L, 20L);
    }

    /** 可以被玩家技能打的目標：敵對怪物，或被標記的（訓練假人、首領）。 */
    public boolean isTarget(Entity e) {
        if (!(e instanceof LivingEntity) || e instanceof Player || e instanceof ArmorStand) return false;
        if (e.isDead()) return false;
        if (plugin.cityBuilder() != null && plugin.cityBuilder().isCity(e.getWorld())) return false;   // 主城是安全地區
        return isTargetType(e);
    }

    /** 召喚物自己會去找的目標：敵對怪物與被標記的目標（不會主動去打牛羊）。 */
    public boolean isHostileTarget(Entity e) {
        return isTarget(e) && (e instanceof Enemy || e.getPersistentDataContainer().has(targetKey, PersistentDataType.BYTE));
    }

    /** 不論死活：是不是屬於「可被玩家技能攻擊」的種類（擊殺回魔用）。 */
    public boolean isTargetType(Entity e) {
        if (!(e instanceof LivingEntity) || e instanceof Player || e instanceof ArmorStand) return false;
        if (e.getPersistentDataContainer().has(summonKey, PersistentDataType.STRING)) return false;     // 玩家的召喚物
        if (e instanceof Enemy || e.getPersistentDataContainer().has(targetKey, PersistentDataType.BYTE)) return true;
        // 中立、被動生物（牛、羊、狼、蜜蜂…）也吃魔法傷害；寵物與村民、商人不算
        if (e instanceof org.bukkit.entity.Tameable t && t.isTamed()) return false;
        if (e instanceof org.bukkit.entity.Villager || e instanceof org.bukkit.entity.WanderingTrader) return false;
        return e instanceof org.bukkit.entity.Mob;
    }

    /** 給怪物（首領）標元素；沒標的就是無元素。 */
    public void setElement(Entity e, String el) {
        e.getPersistentDataContainer().set(elementKey, PersistentDataType.STRING, el);
    }

    public String elementOf(Entity e) {
        String v = e.getPersistentDataContainer().get(elementKey, PersistentDataType.STRING);
        return v == null ? "" : v;
    }

    private final Map<UUID, Long> blurUntil = new HashMap<>();

    /** 模糊：目標打玩家的傷害降低（野外魔物使用）。 */
    public void blur(Entity e, long ms) {
        blurUntil.put(e.getUniqueId(), System.currentTimeMillis() + ms);
    }

    public boolean isBlurred(Entity e) {
        Long u = blurUntil.get(e.getUniqueId());
        if (u == null) return false;
        if (System.currentTimeMillis() > u) { blurUntil.remove(e.getUniqueId()); return false; }
        return true;
    }

    /** 原版生命值上限是 1024；超過的首領用「實際生命 ÷ 上限」的倍數縮小每一下傷害，效果等同更多生命。 */
    public void setHpScale(Entity e, double scale) {
        e.getPersistentDataContainer().set(hpScaleKey, PersistentDataType.DOUBLE, scale);
    }

    /** 設定生命上限並補滿；超過原版上限 1024 的部分改用傷害縮放補足（setHealth 超過上限會直接報錯）。 */
    public void setMaxHealth(org.bukkit.entity.LivingEntity le, double hp) {
        hp = Math.max(1, hp);
        var mh = le.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        if (mh == null) return;
        if (hp > 1024) { setHpScale(le, hp / 1024); hp = 1024; }
        mh.setBaseValue(hp);
        le.setHealth(Math.min(hp, mh.getValue()));
    }

    public void markTarget(Entity e) {
        e.getPersistentDataContainer().set(targetKey, PersistentDataType.BYTE, (byte) 1);
    }

    /** 一次攻擊的最終數值：基礎攻擊 × 係數 × 元素增傷 ×（暴擊）。 */
    public record Roll(double amount, boolean crit) {}

    /** 沒指定元素時，用玩家的主修元素（魔法陣平 A）。 */
    public Roll roll(PlayerData d, double coefficient, boolean canCrit) {
        return roll(d, coefficient, canCrit, d.element);
    }

    public Roll roll(PlayerData d, double coefficient, boolean canCrit, String element) {
        double v = d.baseAttack() * coefficient * d.elementMultFor(element) * d.generalMult();
        boolean crit = canCrit && rng.nextDouble() < d.critChance();
        if (crit) v *= d.critMult();
        return new Roll(v, crit);
    }

    /** 對目標造成傷害（無敵幀歸零，讓多段傷害不被吞）。回傳是否真的打到。 */
    public boolean hit(Player src, LivingEntity target, double amount, boolean crit) {
        return hit(src, target, amount, crit, "");
    }

    /** 帶元素的傷害：技能元素剋目標元素就加成。 */
    /** 魔法陣平 A 的命中期間為 true。 */
    private boolean basicHit;

    public void basicHit(boolean b) { basicHit = b; }

    /** 弱點（首領的臉）判定：同一位玩家在同一 tick 打到弱點的時間，與打到本體的時間（同一下技能只算一次）。 */
    private final Map<UUID, Integer> weakTick = new HashMap<>(), bodyTick = new HashMap<>();
    private final Map<UUID, Long> weakFx = new HashMap<>();

    public boolean hit(Player src, LivingEntity target, double amount, boolean crit, String element) {
        if (!isTarget(target) || amount <= 0) return false;
        var dg = plugin.dungeon();
        if (dg != null) {
            var wk = dg.weakPoint(target);
            if (wk != null) {
                if (burnTick || poisonTick) return false;          // 持續傷害不算打中弱點（首領本體照常吃）
                int now = Bukkit.getCurrentTick();
                UUID id = src.getUniqueId();
                double mult = wk.mult();
                if (Integer.valueOf(now).equals(weakTick.get(id))) return true;          // 同一下已經算過弱點
                weakTick.put(id, now);
                if (Integer.valueOf(now).equals(bodyTick.get(id))) mult -= 1.0;        // 同一下已經打到身體：只補弱點的加成
                weakFeedback(src, target);
                return mult <= 0 || hitRaw(src, wk.boss(), amount * mult, crit, element);
            }
            if (!burnTick && !poisonTick && dg.hasWeakPoint(target)) {
                int now = Bukkit.getCurrentTick();
                UUID id = src.getUniqueId();
                if (Integer.valueOf(now).equals(weakTick.get(id))) return true;          // 同一下已經打到弱點（含本體那一份）
                bodyTick.put(id, now);
            }
        }
        return hitRaw(src, target, amount, crit, element);
    }

    /** 打中弱點的回饋：碎冰與高音，讓玩家知道這一下打在臉上。 */
    private void weakFeedback(Player src, LivingEntity weak) {
        long ms = System.currentTimeMillis();
        Long last = weakFx.get(src.getUniqueId());
        if (last != null && ms - last < 250) return;
        weakFx.put(src.getUniqueId(), ms);
        var l = weak.getLocation().add(0, weak.getHeight() / 2, 0);
        weak.getWorld().spawnParticle(org.bukkit.Particle.ENCHANTED_HIT, l, 18, 0.8, 0.8, 0.8, 0.3);
        weak.getWorld().spawnParticle(org.bukkit.Particle.SNOWFLAKE, l, 10, 0.6, 0.6, 0.6, 0.15);
        src.playSound(src.getLocation(), org.bukkit.Sound.BLOCK_AMETHYST_BLOCK_HIT, 1f, 1.6f);
        src.playSound(src.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_ATTACK_CRIT, 0.8f, 1.3f);
    }

    private boolean hitRaw(Player src, LivingEntity target, double amount, boolean crit, String element) {
        if (!isTarget(target) || amount <= 0) return false;
        if (poisonTick) element = "poison";
        double rel = Elements.attack(element, elementOf(target));
        amount *= rel;
        amount *= corrodeMult(target);
        PlayerData sd = plugin.data().get(src);
        if (sd != null && !sd.auraSuspended && sd.auras.containsKey("frost_aura") && isChilled(target)) {
            amount *= 1.0 + Auras.frostBonus(sd.auras.get("frost_aura"));
        }
        if (plugin.ruins() != null) {
            amount = plugin.ruins().onHit(src, target, amount, burnTick ? "fire" : element);
            if (amount <= 0.01) return true;
        }
        if (plugin.wild() != null && plugin.wild().isWild(target)) {
            amount = plugin.wild().modifyHit(src, target, amount, burnTick ? "fire" : element);
            if (amount <= 0.01) {       // 被冰甲之類完全吸收
                target.getWorld().spawnParticle(org.bukkit.Particle.SNOWFLAKE, target.getLocation().add(0, target.getHeight() * 0.6, 0), 6, 0.3, 0.3, 0.3, 0);
                return true;
            }
            PlayerData cd = plugin.data().get(src);
            if (cd != null && (plugin.ruins() == null || !plugin.ruins().owns(target))) amount *= com.magicsurvival.core.WildService.curseOutput(cd.curseSel());   // 詛咒：對野外怪的輸出降低
            plugin.wild().noteDamage(src, target, amount, !basicHit);
        }
        target.setNoDamageTicks(0);
        Double hs = target.getPersistentDataContainer().get(hpScaleKey, PersistentDataType.DOUBLE);
        double real = hs != null && hs > 1 ? amount / hs : amount;
        hitting = true;
        try {
            target.damage(real, src);
        } finally {
            hitting = false;
        }
        target.setNoDamageTicks(0);
        number(src, target, amount, crit, rel > 1.0);
        if (plugin.targetBar() != null) plugin.targetBar().touch(src, target);
        if (!burnTick && !poisonTick) com.magicsurvival.core.BossVisual.hurt(target);      // 模型受擊閃（持續傷害不閃）
        if (plugin.death() != null) plugin.death().noteHit(src, target);
        if (plugin.dungeon() != null) plugin.dungeon().noteHit(src, target, amount, burnTick ? "fire" : element);
        if (plugin.story() != null) plugin.story().noteHit(src, target, basicHit);
        PlayerData d = plugin.data().get(src);
        if (d != null) d.markCombat();
        return true;
    }

    private void number(Player src, LivingEntity t, double amount, boolean crit, boolean weak) {
        double dist = src.getLocation().distance(t.getLocation());
        // 比目標頭頂再高一點，並往玩家的方向挪出來，才不會埋進目標的模型裡
        var loc = t.getLocation().add((rng.nextDouble() - 0.5) * 0.8, t.getHeight() + 0.9, (rng.nextDouble() - 0.5) * 0.8);
        var toward = src.getEyeLocation().toVector().subtract(loc.toVector());
        if (toward.lengthSquared() > 1e-4) loc.add(toward.normalize().multiply(Math.min(1.4, 0.4 + dist * 0.12)));
        String text = (amount >= 10 ? String.format("%.0f", amount) : String.format("%.1f", amount)) + (weak ? "↑" : "") + (crit ? "!" : "");
        net.kyori.adventure.text.format.TextColor color = crit ? NamedTextColor.GOLD
                : weak ? net.kyori.adventure.text.format.TextColor.color(0xFF7A1A) : NamedTextColor.WHITE;
        // 越遠越大，才看得清楚；暴擊與剋制更大
        float s = (float) Math.min(5.5, (crit ? 2.8 : weak ? 2.4 : 2.0) * (0.8 + dist / 10.0));
        TextDisplay td = t.getWorld().spawn(loc, TextDisplay.class, e -> {
            e.text(Component.text(text, color, net.kyori.adventure.text.format.TextDecoration.BOLD));
            e.setBillboard(Display.Billboard.CENTER);
            e.setVisibleByDefault(false);
            e.setPersistent(false);
            Labels.readable(e, 150);
            e.setTeleportDuration(1);
            e.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(),
                    new org.joml.AxisAngle4f(), new org.joml.Vector3f(s, s, s), new org.joml.AxisAngle4f()));
        });
        src.showEntity(plugin, td);
        // 往上飄一小段再消失
        new org.bukkit.scheduler.BukkitRunnable() {
            int tick = 0;

            @Override
            public void run() {
                if (!td.isValid() || ++tick > 26) {
                    td.remove();
                    cancel();
                    return;
                }
                td.teleport(td.getLocation().add(0, 0.045, 0));
            }
        }.runTaskTimer(plugin, 1L, 1L);
    }

    // ---- 燃燒 ----

    public void ignite(Player src, LivingEntity target) {
        PlayerData d = plugin.data().get(src);
        if (d == null || !isTarget(target)) return;
        double dps = d.baseAttack() * d.elementMultFor("fire") * d.generalMult() * BURN_PER_SEC;
        burns.put(target.getUniqueId(), new Burn(src.getUniqueId(), dps, System.currentTimeMillis() + BURN_MS));
        target.setFireTicks(20 * 6);
    }

    /** 引爆：移除這位玩家點燃的目標身上的燃燒，回傳剩餘燃燒傷害總和。 */
    public double consumeBurn(Player src, LivingEntity target) {
        Burn b = burns.get(target.getUniqueId());
        if (b == null || !b.owner.equals(src.getUniqueId())) return -1;
        burns.remove(target.getUniqueId());
        target.setFireTicks(0);
        double remainSec = Math.max(0, (b.endMs - System.currentTimeMillis()) / 1000.0);
        return b.dps * remainSec;
    }

    public boolean isBurningBy(Player src, LivingEntity target) {
        Burn b = burns.get(target.getUniqueId());
        return b != null && b.owner.equals(src.getUniqueId());
    }

    // ---- 中毒 ----

    /** 中毒：每秒傷害＝基礎攻擊 × 毒系增傷 × coefPerSec ×（劇毒光環），持續 ms 毫秒，每秒跳一次，不吃元素剋制。 */
    public void poison(Player src, LivingEntity target, double coefPerSec, long ms) {
        PlayerData d = plugin.data().get(src);
        if (d == null || !isTarget(target) || coefPerSec <= 0) return;
        double dps = d.baseAttack() * coefPerSec * d.elementMultFor("poison") * d.generalMult() * Auras.venomMult(d);
        poisonRaw(src.getUniqueId(), target, dps, ms);
    }

    private void poisonRaw(UUID owner, LivingEntity target, double dps, long ms) {
        long end = System.currentTimeMillis() + ms;
        Burn cur = poisons.get(target.getUniqueId());
        if (cur == null || cur.dps <= dps) {
            Burn b = new Burn(owner, dps, Math.max(end, cur == null ? 0 : cur.endMs));
            poisons.put(target.getUniqueId(), b);
        } else {
            cur.endMs = Math.max(cur.endMs, end);
        }
        target.getWorld().spawnParticle(org.bukkit.Particle.DUST, target.getLocation().add(0, target.getHeight() * 0.6, 0), 6, 0.25, 0.3, 0.25, 0.0, CombatService.POISON_DUST);
    }

    public boolean isPoisoned(LivingEntity e) {
        Burn b = poisons.get(e.getUniqueId());
        return b != null && b.endMs > System.currentTimeMillis();
    }

    /** 瘟疫：把 from 身上的毒（原本的強度）傳給 to，並刷新 from 自己的時間。 */
    public boolean spreadPoison(LivingEntity from, LivingEntity to, long ms) {
        Burn b = poisons.get(from.getUniqueId());
        if (b == null || b.endMs <= System.currentTimeMillis() || !isTarget(to)) return false;
        b.endMs = Math.max(b.endMs, System.currentTimeMillis() + ms);
        poisonRaw(b.owner, to, b.dps, ms);
        return true;
    }

    private void tickPoisons() {
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, Burn>> it = poisons.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Burn> en = it.next();
            Burn b = en.getValue();
            Entity e = Bukkit.getEntity(en.getKey());
            Player owner = Bukkit.getPlayer(b.owner);
            if (e == null || e.isDead() || owner == null || now >= b.endMs) {
                it.remove();
                continue;
            }
            if (e instanceof LivingEntity le) {
                le.getWorld().spawnParticle(org.bukkit.Particle.DUST, le.getLocation().add(0, le.getHeight() * 0.7, 0), 4, 0.25, 0.3, 0.25, 0.0, CombatService.POISON_DUST);
                poisonTick = true;
                try { hit(owner, le, b.dps, false, "poison"); } finally { poisonTick = false; }
            }
        }
        corrode.values().removeIf(v -> v[1] < now);
        ccImmune.values().removeIf(v -> v < now);
    }

    // ---- 腐蝕 ----

    /** 腐蝕：ms 毫秒內受到的傷害 ×mult（不疊加，取較高者）。 */
    public void corrode(LivingEntity e, double mult, long ms) {
        double[] cur = corrode.get(e.getUniqueId());
        long until = System.currentTimeMillis() + ms;
        if (cur == null || cur[1] < System.currentTimeMillis() || cur[0] <= mult) corrode.put(e.getUniqueId(), new double[]{mult, until});
    }

    private double corrodeMult(Entity e) {
        double[] v = corrode.get(e.getUniqueId());
        return v != null && v[1] > System.currentTimeMillis() ? v[0] : 1.0;
    }

    /** 緩速中（寒霜光環的增傷條件）。 */
    public boolean isChilled(LivingEntity e) {
        return e.hasPotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS);
    }

    // ---- 硬控 ----

    /** 首領硬控時間倍率：白藍 0.5、紅 0.3、金 0.2；一般怪 1。 */
    public double ccMult(LivingEntity e) {
        String tier = bossTier(e);
        if (tier == null) return 1.0;
        return switch (tier) {
            case "金" -> 0.2;
            case "紅" -> 0.3;
            default -> 0.5;
        };
    }

    /** 首領的階級；不是首領回傳 null。認不出是哪隻的大型首領當成紅階。 */
    public String bossTier(LivingEntity e) {
        if (plugin.dungeon() != null) {
            String id = plugin.dungeon().bossIdOf(e);
            if (id != null) {
                var b = BossRegistry.find(id);
                return b == null ? "紅" : b.tier();
            }
        }
        if (e.getPersistentDataContainer().has(hpScaleKey, PersistentDataType.DOUBLE)) return "紅";
        var max = e.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
        if (max != null && max.getValue() >= 300) return "紅";
        return null;
    }

    /** 凍結：一般怪物停止行動；首領只會被大幅緩速且時間縮短。結束後 3 秒免疫。回傳是否成功。 */
    public boolean freeze(LivingEntity e, int ticks) {
        long now = System.currentTimeMillis();
        Long imm = ccImmune.get(e.getUniqueId());
        if (imm != null && imm > now) return false;
        boolean boss = bossTier(e) != null;
        int t = Math.max(4, (int) Math.round(ticks * ccMult(e)));
        ccImmune.put(e.getUniqueId(), now + t * 50L + 3000);
        e.addPotionEffect(new org.bukkit.potion.PotionEffect(org.bukkit.potion.PotionEffectType.SLOWNESS, t, 9, false, true));
        e.setVelocity(new org.bukkit.util.Vector(0, Math.min(0, e.getVelocity().getY()), 0));
        if (!boss && e instanceof org.bukkit.entity.Mob m && m.hasAI()) {
            m.setAI(false);
            frozenByUs.add(e.getUniqueId());
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (frozenByUs.remove(e.getUniqueId()) && e.isValid()) m.setAI(true);
            }, t);
        }
        return true;
    }

    private void tickBurns() {
        long now = System.currentTimeMillis();
        for (Iterator<Map.Entry<UUID, Burn>> it = burns.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Burn> en = it.next();
            Burn b = en.getValue();
            Entity e = Bukkit.getEntity(en.getKey());
            Player owner = Bukkit.getPlayer(b.owner);
            if (e == null || e.isDead() || owner == null || now >= b.endMs) {
                it.remove();
                continue;
            }
            if (e instanceof LivingEntity le) {
                burnTick = true;          // 燃燒跳傷害本身不帶元素（不吃相剋），但對首領機制（九頭蛇斷頸）算火焰傷害
                try { hit(owner, le, b.dps, false); } finally { burnTick = false; }
            }
        }
    }
}
