package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import io.papermc.paper.registry.data.dialog.ActionButton;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 一場一般副本的共通部分：隊伍、死亡機會、休息區、怪物與精英詞綴、祝福、結算。 */
abstract class RuinRun {
    final RuinService svc;
    final MagicSurvivalPlugin plugin;
    final RuinService.Building b;
    final int diff, slot;
    final String element;
    final World w;
    /** 這一場在副本世界的原點。 */
    final Location base;

    final Map<UUID, Location> origin = new LinkedHashMap<>();
    final Map<UUID, Integer> chances = new HashMap<>();
    final Set<UUID> eliminated = new HashSet<>();
    final Set<UUID> firstClear = new HashSet<>();
    /** 這一場生成的實體（怪、石像、寶箱怪）。 */
    final Set<UUID> mine = new HashSet<>();
    final Set<UUID> passiveMobs = new HashSet<>();
    final Map<UUID, Set<String>> blessed = new HashMap<>();
    final Map<UUID, List<String>> offers = new HashMap<>();
    /** 精英怪的詞綴。 */
    final Map<UUID, Set<String>> elites = new HashMap<>();
    final Map<UUID, Long> summonAt = new HashMap<>();
    /** 已經發給大家的寶箱價值（首通加倍時再補一次）。 */
    double chestPaid = 0;
    int partySize = 1;
    boolean over;
    long startMs;
    Location rest;
    /** 這一場蓋過的方塊範圍，結束時清掉。 */
    final List<int[]> boxes = new ArrayList<>();

    RuinRun(RuinService svc, RuinService.Building b, int diff, int slot) {
        this.svc = svc;
        this.plugin = svc.plugin;
        this.b = b;
        this.diff = diff;
        this.slot = slot;
        this.element = b.element == null ? "" : b.element;
        this.w = plugin.cityBuilder().dungeonWorld();
        this.base = new Location(w, 100_000 + slot * 2_000, 100, 0);
    }

    // ------------------------------------------------------------ 子類別

    abstract void build();

    abstract void begin(List<Player> party);

    abstract void step(long now);

    /** 復活點（目前所在房間的入口）。 */
    abstract Location respawnPoint(Player p);

    abstract String title();

    void onMobGone(LivingEntity le, Player killer) { }

    boolean onBlockClick(Player p, Block bl) { return false; }

    /** 收起這一場給這位玩家看的血條（離開副本時）。 */
    void hideBars(Player p) { }

    // ------------------------------------------------------------ 共通

    boolean member(Player p) { return origin.containsKey(p.getUniqueId()); }

    boolean has(UUID u) { return mine.contains(u); }

    boolean passive(Entity e) { return passiveMobs.contains(e.getUniqueId()); }

    List<Player> players() {
        List<Player> out = new ArrayList<>();
        for (UUID u : origin.keySet()) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && p.isOnline()) out.add(p);
        }
        return out;
    }

    /** 還在場上（沒被淘汰）的隊員。 */
    List<Player> active() {
        List<Player> out = new ArrayList<>();
        for (Player p : players()) if (!eliminated.contains(p.getUniqueId()) && p.getWorld().equals(w)) out.add(p);
        return out;
    }

    double hpMult() { return RuinService.HP_MULT[diff] * (1 + 0.5 * (partySize - 1)); }

    double dmgMult() { return RuinService.DMG_MULT[diff]; }

    void start(List<Player> party) {
        startMs = System.currentTimeMillis();
        partySize = Math.max(1, party.size());
        rest = base.clone().add(0, 40, -60);
        buildRest();
        build();
        for (Player p : party) {
            UUID u = p.getUniqueId();
            plugin.city().cancelCast(p, null);
            origin.put(u, p.getLocation().clone());
            chances.put(u, RuinService.CHANCES[diff]);
            if (!svc.hasCleared(u, b.id)) firstClear.add(u);
            svc.setCooldown(b.id, u);
            plugin.guard().mark(p, "ruin");
            PlayerData d = plugin.data().get(p);
            if (d != null) {
                d.clearBless();
                Auras.applyMove(p, d);
            }
        }
        begin(party);
        for (Player p : party) {
            p.sendMessage(Component.text(title() + "【" + RuinService.elName(element) + "】" + DungeonService.DIFF_NAME[diff]
                    + "　每人死亡機會 " + RuinService.CHANCES[diff] + "　" + partySize + " 人", RuinService.elColor(element)));
            if (firstClear.contains(p.getUniqueId())) p.sendMessage(Component.text("你第一次挑戰這棟建築：通關獎勵加倍。", NamedTextColor.GOLD));
        }
    }

    void tick() {
        if (over) return;
        long now = System.currentTimeMillis();
        // 離開副本世界（回城、被傳走）就不再算這一場的隊員
        for (Player p : players()) {
            if (!p.getWorld().equals(w)) {
                leave(p, "離開副本");
                if (over) return;
            }
        }
        for (UUID u : new ArrayList<>(origin.keySet())) if (Bukkit.getPlayer(u) == null) leave(null, u, "離線");
        if (over) return;
        eliteTick(now);
        step(now);
    }

    // ------------------------------------------------------------ 傷害

    /** 副本裡的機關、首領招式打玩家：套用元素相剋與抗性（不受詛咒）。 */
    void hurt(Player p, double amount, String el) {
        PlayerData pd = plugin.data().get(p);
        if (pd == null || pd.spirit || eliminated.contains(p.getUniqueId())) return;
        double v = amount * (el == null || el.isEmpty() ? 1.0 : Elements.incoming(el, pd.element))
                * pd.resistMult(Elements.damageType(el == null ? "" : el), 0);
        plugin.stats().damage(p, v);
    }

    double onHit(Player src, LivingEntity target, double amount, String el) {
        UUID u = target.getUniqueId();
        if (passiveMobs.contains(u)) aggro(target);
        Set<String> ax = elites.get(u);
        if (ax != null && ax.contains("shield")) {
            String me = plugin.damage().elementOf(target);
            if (me.isEmpty() || !Elements.opposed(el, me)) amount *= 0.5;
        }
        // 連結：附近有連結精英時，傷害分一半給牠
        if (ax == null || !ax.contains("link")) {
            for (var en : elites.entrySet()) {
                if (!en.getValue().contains("link")) continue;
                Entity le = Bukkit.getEntity(en.getKey());
                if (!(le instanceof LivingEntity lk) || lk.isDead() || !lk.getWorld().equals(target.getWorld())) continue;
                if (lk.getLocation().distanceSquared(target.getLocation()) > 8 * 8) continue;
                double share = amount * 0.5;
                amount -= share;
                lk.damage(Math.min(share, Math.max(0, lk.getHealth() - 0.5)));
                w.spawnParticle(Particle.ENCHANT, target.getLocation().add(0, 1, 0), 6, 0.3, 0.4, 0.3, 0.5);
                break;
            }
        }
        return amount;
    }

    double onMobHit(Entity src, Player vp, double v) {
        Set<String> ax = elites.get(src.getUniqueId());
        if (ax != null && ax.contains("leech") && src instanceof LivingEntity le) {
            var mh = le.getAttribute(Attribute.MAX_HEALTH);
            if (mh != null) le.setHealth(Math.min(mh.getValue(), le.getHealth() + mh.getValue() * 0.04));
            w.spawnParticle(Particle.HEART, le.getLocation().add(0, le.getHeight(), 0), 2, 0.3, 0.2, 0.3, 0);
        }
        return v;
    }

    void aggro(Entity e) {
        if (!passiveMobs.remove(e.getUniqueId())) return;
        if (e instanceof LivingEntity le) plugin.wild().setNoRetarget(le, false);
    }

    // ------------------------------------------------------------ 怪物

    private static final Set<EntityType> NO_ROOM = Set.of(EntityType.PHANTOM, EntityType.SILVERFISH, EntityType.GHAST,
            EntityType.SHULKER, EntityType.ENDERMAN, EntityType.GUARDIAN, EntityType.ELDER_GUARDIAN, EntityType.WARDEN);

    /** 這個元素、這個階級能出的怪（無元素建築：各元素混合）。 */
    List<WildService.Def> pool(WildService.Tier t) {
        List<WildService.Def> out = new ArrayList<>();
        for (String id : WildService.ids()) {
            if (WildService.SPECIAL.contains(id)) continue;
            WildService.Def d = WildService.get(id);
            if (d == null || d.tier() != t || NO_ROOM.contains(d.body())) continue;
            if (!element.isEmpty() && t != WildService.Tier.WHITE && !d.element().equals(element)) continue;
            out.add(d);
        }
        if (out.isEmpty() && t != WildService.Tier.WHITE) {
            for (String id : WildService.ids()) {
                WildService.Def d = WildService.get(id);
                if (d != null && d.tier() == t && !WildService.SPECIAL.contains(id) && !NO_ROOM.contains(d.body())) out.add(d);
            }
        }
        return out;
    }

    WildService.Def pick(WildService.Tier t) {
        List<WildService.Def> l = pool(t);
        if (l.isEmpty()) l = pool(WildService.Tier.WHITE);
        return l.get(svc.rng.nextInt(l.size()));
    }

    /** 依難度抽一般怪：簡單白怪為主，中等起藍怪為主。 */
    WildService.Def pickNormal() {
        double blue = switch (diff) { case 0 -> 0.2; case 1 -> 0.7; case 2 -> 0.85; default -> 1.0; };
        return pick(svc.rng.nextDouble() < blue ? WildService.Tier.BLUE : WildService.Tier.WHITE);
    }

    LivingEntity spawnMob(WildService.Def d, Location at, double hpExtra, boolean passive) {
        return spawnMob(d, at, hpExtra, passive, 1.0);
    }

    /** dmgScale：割草雜兵用（傷害打折）。 */
    LivingEntity spawnMob(WildService.Def d, Location at, double hpExtra, boolean passive, double dmgScale) {
        LivingEntity le = plugin.wild().spawn(d, at, 1.0);
        if (le == null) return null;
        plugin.wild().tune(le, hpMult() * hpExtra, dmgMult() * dmgScale, passive);
        mine.add(le.getUniqueId());
        svc.mobs.add(le.getUniqueId());
        if (passive) passiveMobs.add(le.getUniqueId());
        if (d.tier() == WildService.Tier.WHITE && !element.isEmpty()) {
            // 白怪也帶這棟建築的元素外觀（只是名字顏色），傷害仍是無元素
            le.setGlowing(false);
        }
        w.spawnParticle(Particle.LARGE_SMOKE, at.clone().add(0, 0.5, 0), 8, 0.3, 0.4, 0.3, 0.02);
        return le;
    }

    LivingEntity spawnNormal(Location at) { return spawnMob(pickNormal(), at, 1.0, false); }

    static final List<String> AFFIXES = List.of("burst", "swift", "shield", "leech", "link", "summon");

    static String affixName(String a) {
        return switch (a) {
            case "burst" -> "爆裂";
            case "swift" -> "疾行";
            case "shield" -> "元素護盾";
            case "leech" -> "吸血";
            case "link" -> "連結";
            default -> "召喚";
        };
    }

    /** 精英：中等是藍怪加強，困難起是稀有怪；詞綴困難 1 個、夢魘 2 個。 */
    LivingEntity spawnElite(Location at, int affixCount) {
        WildService.Def d = pick(diff >= 2 ? WildService.Tier.RARE : WildService.Tier.BLUE);
        LivingEntity le = spawnMob(d, at, diff >= 2 ? 1.3 : 2.2, false);
        if (le == null) return null;
        Set<String> ax = new HashSet<>();
        List<String> all = new ArrayList<>(AFFIXES);
        java.util.Collections.shuffle(all, svc.rng);
        for (int i = 0; i < affixCount && i < all.size(); i++) ax.add(all.get(i));
        elites.put(le.getUniqueId(), ax);
        StringBuilder sb = new StringBuilder("精英");
        for (String a : ax) sb.append("・").append(affixName(a));
        le.customName(Component.text("【" + sb + "】" + d.name(), NamedTextColor.GOLD));
        le.setCustomNameVisible(true);
        le.setGlowing(true);
        if (ax.contains("swift")) {
            var ms = le.getAttribute(Attribute.MOVEMENT_SPEED);
            if (ms != null) ms.setBaseValue(ms.getBaseValue() * 1.3);
        }
        if (ax.contains("summon")) summonAt.put(le.getUniqueId(), System.currentTimeMillis() + 15_000);
        return le;
    }

    int affixCount() { return diff >= 3 ? 2 : diff == 2 ? 1 : 0; }

    private void eliteTick(long now) {
        for (var en : new ArrayList<>(summonAt.entrySet())) {
            if (now < en.getValue()) continue;
            Entity e = Bukkit.getEntity(en.getKey());
            if (!(e instanceof LivingEntity le) || le.isDead()) { summonAt.remove(en.getKey()); continue; }
            summonAt.put(en.getKey(), now + 15_000);
            String el = plugin.damage().elementOf(le);
            for (int i = 0; i < 2; i++) {
                LivingEntity m = spawnMob(pick(WildService.Tier.WHITE), le.getLocation().clone().add(svc.rng.nextDouble() * 3 - 1.5, 0.2, svc.rng.nextDouble() * 3 - 1.5), 0.6, false);
                if (m != null && !el.isEmpty()) plugin.damage().setElement(m, el);
                if (m != null) onSummoned(m, le);
            }
            w.playSound(le.getLocation(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 1f, 1f);
        }
    }

    /** 召喚詞綴叫出的小怪要算進目前房間。 */
    void onSummoned(LivingEntity minion, LivingEntity elite) { }

    void mobDied(LivingEntity le, Player killer) {
        UUID u = le.getUniqueId();
        mine.remove(u);
        svc.mobs.remove(u);
        passiveMobs.remove(u);
        summonAt.remove(u);
        Set<String> ax = elites.remove(u);
        if (ax != null && ax.contains("burst")) burst(le.getLocation(), le);
        if (killer != null && member(killer)) {
            Set<String> bl = blessed.get(killer.getUniqueId());
            if (bl != null && bl.contains("kill")) {
                PlayerData pd = plugin.data().get(killer);
                if (pd != null) plugin.stats().heal(killer, pd.maxHp() * 0.02);
            }
        }
        onMobGone(le, killer);
    }

    private void burst(Location at, LivingEntity le) {
        final Location c = at.clone();
        final double dmg = 3.0 * dmgMult() * (1 + diff * 0.4);
        final String el = plugin.damage().elementOf(le);
        Markers.removeLater(plugin, Warn.disc(plugin, Warn.Kind.BOSS_DMG, c, 3, 20).edge, 20L);
        w.playSound(c, Sound.ENTITY_CREEPER_PRIMED, 1f, 0.8f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (over) return;
            w.spawnParticle(Particle.EXPLOSION, c, 2, 0.5, 0.3, 0.5, 0);
            w.playSound(c, Sound.ENTITY_GENERIC_EXPLODE, 1f, 1f);
            for (Player p : active()) if (p.getLocation().distanceSquared(c) < 9) hurt(p, dmg, el);
        }, 20L);
    }

    void removeMobs() {
        for (UUID u : new ArrayList<>(mine)) {
            Entity e = Bukkit.getEntity(u);
            if (e != null) e.remove();
            svc.mobs.remove(u);
        }
        mine.clear();
        passiveMobs.clear();
        elites.clear();
        summonAt.clear();
    }

    /** 某一群怪是不是都死光了。 */
    boolean allDead(Set<UUID> group) {
        group.removeIf(u -> {
            Entity e = Bukkit.getEntity(u);
            return e == null || e.isDead() || !e.isValid();
        });
        return group.isEmpty();
    }

    // ------------------------------------------------------------ 死亡、離開

    boolean handleDeath(Player p) {
        if (!member(p) || !p.getWorld().equals(w)) return false;
        UUID id = p.getUniqueId();
        PlayerData d = plugin.data().get(p);
        if (d != null) {
            d.hp = d.maxHp();
            d.mana = d.maxMana();
            d.invulnUntilMs = System.currentTimeMillis() + 6000;
            plugin.stats().sync(p, d);
        }
        p.setFireTicks(0);
        p.setFallDistance(0);
        if (eliminated.contains(id)) {
            p.teleport(rest);
            return true;
        }
        int left = chances.getOrDefault(id, 1) - 1;
        chances.put(id, left);
        if (left <= 0) {
            eliminated.add(id);
            p.teleport(rest);
            p.showTitle(Title.title(Component.text("淘汰", NamedTextColor.DARK_RED), Component.text("死亡機會用完了，在休息區等隊友", NamedTextColor.GRAY)));
            for (Player q : players()) q.sendMessage(Component.text(p.getName() + " 的死亡機會用完，被淘汰到休息區。", NamedTextColor.RED));
            if (active().isEmpty()) finish(false, "全隊都被淘汰", false);
            return true;
        }
        p.teleport(rest);
        p.showTitle(Title.title(Component.text("倒下了", NamedTextColor.DARK_RED), Component.text("3 秒後回到房間入口　剩餘死亡機會 " + left, NamedTextColor.GRAY)));
        for (Player q : players()) if (!q.equals(p)) q.sendMessage(Component.text(p.getName() + " 倒下了，剩餘死亡機會：" + left, NamedTextColor.RED));
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (over || !p.isOnline() || !member(p) || eliminated.contains(id)) return;
            p.teleport(respawnPoint(p));
            PlayerData dd = plugin.data().get(p);
            if (dd != null) dd.invulnUntilMs = System.currentTimeMillis() + 3000;
        }, 60L);
        return true;
    }

    void leave(Player p, String why) { leave(p, p.getUniqueId(), why); }

    void leave(Player p, UUID u, String why) {
        if (!origin.containsKey(u)) return;
        Location o = origin.remove(u);
        chances.remove(u);
        if (p != null) {
            cleanPlayer(p);
            if (p.getWorld().equals(w)) {
                if (o != null) p.teleport(o); else plugin.city().teleportToCity(p);
            }
            p.sendMessage(Component.text("你離開了一般副本（" + why + "），這場不會再給你獎勵。", NamedTextColor.YELLOW));
        }
        for (Player q : players()) q.sendMessage(Component.text((p == null ? "一位隊友" : p.getName()) + " 離開了副本。", NamedTextColor.GRAY));
        if (origin.isEmpty()) finish(false, "隊伍都離開了", false);
        else if (active().isEmpty()) finish(false, "全隊都被淘汰", false);
    }

    /** 離開這一場（任何路線）：清掉祝福、夜空、血條、塔防之杖、首領狀態與副本負面效果。 */
    void cleanPlayer(Player p) {
        hideBars(p);
        plugin.guard().clean(p);
        p.setFallDistance(0);
        blessed.remove(p.getUniqueId());
        offers.remove(p.getUniqueId());
    }

    // ------------------------------------------------------------ 結束與結算

    /** frac：這一場應得價值的比例（通關 0.8，寶箱另外先發）。 */
    void finish(boolean success, String reason, boolean now) {
        if (over) return;
        over = true;
        onFinish();
        removeMobs();
        List<Player> ps = players();
        for (Player p : ps) {
            if (success) {
                p.showTitle(Title.title(Component.text("通關！", NamedTextColor.GOLD), Component.text(title(), NamedTextColor.YELLOW)));
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 1f, 1f);
                settle(p, 0.8, true);
            } else {
                p.sendMessage(Component.text("副本結束：" + reason + "。已經打開的寶箱獎勵照樣保留。", NamedTextColor.RED));
                double frac = failFraction();
                if (frac > 0) settle(p, frac, false);
            }
        }
        long delay = now ? 0 : (success ? 160L : 60L);
        if (!now && success) for (Player p : ps) p.sendMessage(Component.text("8 秒後送你回到進來的地方。", NamedTextColor.GRAY));
        // 等待送回的這段時間，這一場仍然算「在副本裡」（RuinService 等 origin 清空才移除），
        // 伺服器在這段時間關閉的話，shutdown 會直接執行 sendHome。
        pendingNow = now;
        if (delay == 0) sendHome(); else Bukkit.getScheduler().runTaskLater(plugin, this::sendHome, delay);
        svc.save();
    }

    private boolean pendingNow;
    private boolean sentHome;

    /** 關服時：不排程、馬上送回並清掉方塊。 */
    void sendHomeNow() {
        pendingNow = true;
        sendHome();
    }

    /** 結束後把還在名單上的人清乾淨並送回進來的地方（只會做一次）。 */
    void sendHome() {
        if (sentHome) return;
        sentHome = true;
        try {
            for (UUID u : new ArrayList<>(origin.keySet())) {
                Player p = Bukkit.getPlayer(u);
                Location o = origin.get(u);
                if (p == null) continue;
                try {
                    cleanPlayer(p);
                    if (p.getWorld().equals(w)) {
                        if (o != null) p.teleport(o); else plugin.city().teleportToCity(p);
                    }
                } catch (Throwable ex) {
                    plugin.getLogger().warning("一般副本送回 " + p.getName() + " 失敗：" + ex);
                }
            }
        } finally {
            origin.clear();
            clearBoxes(pendingNow);
        }
    }

    void onFinish() { }

    /** 失敗時還能拿到的比例（塔防：照已經守住的波數）。 */
    double failFraction() { return 0; }

    void settle(Player p, double frac, boolean success) {
        UUID u = p.getUniqueId();
        PlayerData pd = plugin.data().get(p);
        if (pd == null) return;
        boolean first = success && firstClear.contains(u);
        boolean elim = eliminated.contains(u);
        double mult = (first ? 2.0 : 1.0) * (elim ? 0.5 : 1.0);
        double v = RuinService.VALUE[diff] * frac * mult + (first ? chestPaid : 0);
        int low = stochastic(v * RuinService.SPLIT[diff][0]);
        int mid = stochastic(v * RuinService.SPLIT[diff][1] / 10.0);
        pd.addStones("low", low);
        pd.addStones("mid", mid);
        p.sendMessage(Component.text("結算：初階魔法石 +" + low + (mid > 0 ? "、中階魔法石 +" + mid : "")
                + (first ? "（首通加倍）" : "") + (elim ? "（被淘汰，減半）" : ""), NamedTextColor.AQUA));
        if (success) {
            svc.markCleared(u, b.id);
            plugin.gear().dungeonRewards(p, diff, element, mult, elim ? 0.5 : 1.0);
        }
        plugin.sidebar().update(p);
    }

    /** 寶箱：每人各自拿一份（等值一場的 12%）。 */
    void payChest(Location at) {
        double v = RuinService.VALUE[diff] * 0.12;
        chestPaid += v;
        for (Player p : players()) {
            PlayerData pd = plugin.data().get(p);
            if (pd == null) continue;
            double mv = eliminated.contains(p.getUniqueId()) ? v * 0.5 : v;
            int low = stochastic(mv * RuinService.SPLIT[diff][0]);
            int mid = stochastic(mv * RuinService.SPLIT[diff][1] / 10.0);
            pd.addStones("low", low);
            pd.addStones("mid", mid);
            p.sendMessage(Component.text("寶箱：初階魔法石 +" + low + (mid > 0 ? "、中階魔法石 +" + mid : ""), NamedTextColor.GOLD));
            // 高階工藝石：一場平均的一部分從寶箱出
            if (svc.rng.nextDouble() < 0.35) plugin.gear().dungeonRewards(p, diff, element, 0.4, 0);
            plugin.sidebar().update(p);
        }
        w.spawnParticle(Particle.TOTEM_OF_UNDYING, at, 30, 0.5, 0.5, 0.5, 0.2);
        w.playSound(at, Sound.BLOCK_CHEST_OPEN, 1f, 1f);
    }

    int stochastic(double e) {
        int n = (int) Math.floor(e);
        if (svc.rng.nextDouble() < e - n) n++;
        return Math.max(0, n);
    }

    // ------------------------------------------------------------ 祝福祭壇

    static final List<String> BLESSINGS = List.of("spell", "move", "mregen", "cdr", "taken", "kill", "life");

    static String blessName(String k) {
        return switch (k) {
            case "spell" -> "法術傷害 +15%";
            case "move" -> "移動速度 +15%";
            case "mregen" -> "魔力回復 +50%";
            case "cdr" -> "冷卻速度 +15%";
            case "taken" -> "受到傷害 −10%";
            case "kill" -> "擊殺回復 2% 生命";
            default -> "復活：死亡機會 +1";
        };
    }

    void offerBlessings() {
        for (Player p : active()) {
            List<String> all = new ArrayList<>(BLESSINGS);
            java.util.Collections.shuffle(all, svc.rng);
            offers.put(p.getUniqueId(), new ArrayList<>(all.subList(0, 3)));
            showBlessings(p);
            p.sendMessage(Component.text("祝福祭壇：三選一臨時祝福（到這一場結束）。", NamedTextColor.LIGHT_PURPLE)
                    .append(Component.text(" [選擇祝福]", NamedTextColor.GOLD).clickEvent(ClickEvent.callback(a -> {
                        if (a instanceof Player pl) showBlessings(pl);
                    }, ClickCallback.Options.builder().uses(20).lifetime(Duration.ofMinutes(30)).build()))));
            p.playSound(p.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.3f);
        }
    }

    void showBlessings(Player p) {
        List<String> of = offers.get(p.getUniqueId());
        if (of == null || of.isEmpty() || over) {
            p.sendMessage(Component.text("現在沒有可以選的祝福。", NamedTextColor.GRAY));
            return;
        }
        List<ActionButton> bs = new ArrayList<>();
        for (String k : of) bs.add(svc.btn(blessName(k), NamedTextColor.LIGHT_PURPLE, null, 200, who -> chooseBlessing(who, k)));
        List<Component> lines = new ArrayList<>();
        lines.add(RuinService.t("選一個臨時祝福，效果到這一場結束。之後也可以點聊天欄的［選擇祝福］再打開。", NamedTextColor.GRAY));
        Set<String> have = blessed.getOrDefault(p.getUniqueId(), Set.of());
        if (!have.isEmpty()) {
            StringBuilder sb = new StringBuilder("已經有的祝福：");
            for (String k : have) sb.append(blessName(k)).append("　");
            lines.add(RuinService.t(sb.toString(), NamedTextColor.DARK_PURPLE));
        }
        svc.showDialog(p, Component.text("祝福祭壇", NamedTextColor.LIGHT_PURPLE), lines, bs, 1,
                svc.btn("稍後再選", NamedTextColor.GRAY, null, 200, who -> { }));
    }

    void chooseBlessing(Player p, String k) {
        List<String> of = offers.get(p.getUniqueId());
        if (of == null || !of.contains(k) || over || !member(p)) return;
        offers.remove(p.getUniqueId());
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        blessed.computeIfAbsent(p.getUniqueId(), x -> new HashSet<>()).add(k);
        switch (k) {
            case "spell" -> d.blessSpell += 0.15;
            case "move" -> { d.blessMove += 0.15; Auras.applyMove(p, d); }
            case "mregen" -> d.blessMregen += 0.5;
            case "cdr" -> d.blessCdr += 0.15;
            case "taken" -> d.blessTaken += 0.10;
            case "life" -> chances.merge(p.getUniqueId(), 1, Integer::sum);
            default -> { }
        }
        p.sendMessage(Component.text("得到祝福：" + blessName(k), NamedTextColor.LIGHT_PURPLE));
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);
    }

    // ------------------------------------------------------------ 引路

    /** 動作列顯示往目標的距離，並在地上畫一條粒子路線（只有自己看得到）。 */
    void guide(Player p, Location target, String label) {
        if (target == null || !p.getWorld().equals(target.getWorld())) return;
        Location from = p.getLocation();
        double dist = from.distance(target);
        p.sendActionBar(Component.text(label + " → " + (int) Math.round(dist) + " 格", NamedTextColor.GREEN));
        var dir = target.toVector().subtract(from.toVector());
        double len = dir.length();
        if (len < 0.5) return;
        dir.multiply(1.0 / len);
        for (double s = 1.2; s < Math.min(len, 24); s += 1.2) {
            Location l = from.clone().add(dir.clone().multiply(s));
            l.setY(Math.min(from.getY(), target.getY()) + 0.15 + (target.getY() - Math.min(from.getY(), target.getY())) * (s / len));
            p.spawnParticle(Particle.END_ROD, l, 1, 0, 0, 0, 0);
        }
        p.spawnParticle(Particle.HAPPY_VILLAGER, target.clone().add(0, 1, 0), 6, 0.4, 0.6, 0.4, 0);
    }

    static final ClickCallback.Options BACK_OPT = ClickCallback.Options.builder().uses(5).lifetime(Duration.ofMinutes(10)).build();

    void offerReturn(Player p) {
        p.sendMessage(Component.text("卡住了嗎？", NamedTextColor.GRAY)
                .append(Component.text(" [回到房間入口]", NamedTextColor.AQUA).clickEvent(ClickEvent.callback(a -> {
                    if (a instanceof Player pl && member(pl) && !over && !eliminated.contains(pl.getUniqueId())) {
                        pl.teleport(respawnPoint(pl));
                        pl.setFallDistance(0);
                    }
                }, BACK_OPT))));
    }

    void broadcast(Component c) {
        for (Player p : players()) p.sendMessage(c);
    }

    void titleAll(String big, String small, NamedTextColor c) {
        for (Player p : active()) p.showTitle(Title.title(Component.text(big, c), Component.text(small, NamedTextColor.GRAY),
                Title.Times.times(Duration.ofMillis(200), Duration.ofMillis(1800), Duration.ofMillis(400))));
    }

    // ------------------------------------------------------------ 方塊

    void set(int x, int y, int z, Material m) {
        w.getBlockAt(x, y, z).setType(m, false);
    }

    /** 記下一個要在結束時清掉的範圍（含邊界）。 */
    void track(int x0, int y0, int z0, int x1, int y1, int z1) {
        boxes.add(new int[]{Math.min(x0, x1), Math.min(y0, y1), Math.min(z0, z1), Math.max(x0, x1), Math.max(y0, y1), Math.max(z0, z1)});
    }

    void clearBox(int[] bx) {
        for (int x = bx[0]; x <= bx[3]; x++) for (int y = bx[1]; y <= bx[4]; y++) for (int z = bx[2]; z <= bx[5]; z++) {
            Block bl = w.getBlockAt(x, y, z);
            if (!bl.getType().isAir()) bl.setType(Material.AIR, false);
        }
    }

    void clearBoxes(boolean now) {
        List<int[]> list = new ArrayList<>(boxes);
        boxes.clear();
        for (Entity e : w.getNearbyEntities(base.clone().add(400, 0, 400), 700, 200, 700)) {
            if (!(e instanceof Player) && (e instanceof org.bukkit.entity.Display || e instanceof org.bukkit.entity.Item)) e.remove();
        }
        if (now) { for (int[] bx : list) clearBox(bx); return; }
        new org.bukkit.scheduler.BukkitRunnable() {
            int i = 0;
            @Override public void run() {
                if (i >= list.size()) { cancel(); return; }
                clearBox(list.get(i++));
            }
        }.runTaskTimer(plugin, 1L, 2L);
    }

    private void buildRest() {
        int x = rest.getBlockX(), y = rest.getBlockY() - 1, z = rest.getBlockZ();
        track(x - 5, y, z - 5, x + 5, y + 5, z + 5);
        clearBox(boxes.get(boxes.size() - 1));
        for (int dx = -5; dx <= 5; dx++) for (int dz = -5; dz <= 5; dz++) {
            boolean edge = Math.abs(dx) == 5 || Math.abs(dz) == 5;
            set(x + dx, y, z + dz, Material.SMOOTH_STONE);
            set(x + dx, y + 5, z + dz, (dx + dz) % 4 == 0 ? Material.GLOWSTONE : Material.SMOOTH_STONE);
            if (edge) for (int h = 1; h <= 4; h++) set(x + dx, y + h, z + dz, Material.WHITE_STAINED_GLASS);
        }
    }

    boolean inMobGroup(Mob m) { return mine.contains(m.getUniqueId()); }
}
