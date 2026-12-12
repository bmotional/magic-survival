package com.magicsurvival.core.boss;

import com.magicsurvival.data.PlayerData;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.WitherSkeleton;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 海拉（召喚，金階）。「生」階段：冥杖亡魂彈、召喚亡者；「死」階段：生死兩分、飢之盤；兩段之間喘 4 秒。
 * 50%：亡者上限 6 → 8；25% 起：萬物同泣（無敵，4 座淚火盆 12 秒內都要有人站滿 2 秒）。
 */
final class HelKit extends BossKit {
    private long nOrb, nSummon, nSplit, nPlate, phaseAt, nWeep;
    private char mode = 'A';         // A 生、B 死、R 喘息
    private int lastMode = 'A';
    private final List<WitherSkeleton> undead = new ArrayList<>();
    private final Map<UUID, Long> undeadHit = new HashMap<>();
    private boolean weeping;
    private long stunnedUntil;
    private int splitSide = 1;
    private boolean halfMsg;

    HelKit(BossArena a) { super(a); }

    @Override public void start() {
        long now = System.currentTimeMillis();
        phaseAt = now;
        nOrb = now + 2500; nSummon = now + 4000; nSplit = now; nPlate = now; nWeep = 0;
    }

    @Override public boolean owns(Entity e) { return e instanceof WitherSkeleton w && undead.contains(w); }

    @Override public boolean chases() { return !weeping; }

    @Override public double takenMult(Player src) {
        if (weeping) return 0;
        return System.currentTimeMillis() < stunnedUntil ? 1.4 : 1.0;
    }

    private int cap() { return a.hpFrac() <= 0.5 ? 8 : 6; }

    @Override public void field(List<Player> in, long now) {
        undead.removeIf(u -> !u.isValid() || u.isDead());
        if (!halfMsg && a.hpFrac() <= 0.5) { halfMsg = true; say("冥界的裂縫越張越大，更多的亡者擠了上來。"); }
        driveUndead(in, now);
        if (!weeping && a.hpFrac() <= 0.25 && now >= nWeep && now >= stunnedUntil) { weep(now); return; }
        if (weeping) return;
        long dur = mode == 'R' ? 4000 : 20000;
        if (now - phaseAt >= dur) {
            if (mode == 'R') {
                mode = lastMode == 'A' ? 'B' : 'A';
                if (mode == 'B') { say("海拉轉過了臉，那一半屬於死亡的面容對著你。"); sound(bossLoc(), Sound.ENTITY_WITHER_AMBIENT, 1.5f, 0.5f); }
                else { say("海拉轉過了臉，活人的那一半在冷笑。"); sound(bossLoc(), Sound.ENTITY_ALLAY_AMBIENT_WITHOUT_ITEM, 1.5f, 0.5f); }
            } else {
                lastMode = mode;
                mode = 'R';
            }
            phaseAt = now;
        }
        if (mode == 'B' && now >= nPlate) { nPlate = now + 1000; plate(in); }
    }

    @Override public void decide(List<Player> in, Player near, double dist, long now) {
        if (weeping || mode == 'R') return;
        if (mode == 'A') {
            if (now >= nSummon && undead.size() < cap()) { summonUndead(in, now); return; }
            if (now >= nOrb) { orbs(near, now); }
        } else {
            if (now >= nSplit) { split(now); }
        }
    }

    // ───── 亡者 ─────
    private void summonUndead(List<Player> in, long now) {
        nSummon = now + 12000;
        cast(16);
        act("slam");
        sound(bossLoc(), Sound.ENTITY_EVOKER_PREPARE_SUMMON, 2f, 0.6f);
        int n = Math.min(cap() - undead.size(), 3 + rnd.nextInt(2));
        for (int i = 0; i < n; i++) spawnUndead(in);
    }

    private void spawnUndead(List<Player> in) {
        Player p = random(in.isEmpty() ? a.inside() : in);
        if (p == null) return;
        Location s = a.groundNear(p.getLocation(), 4, 9);
        if (s == null) s = randomSpot(5);
        final Location at = s;
        shrink(at, 1.5, 40, DEATH);
        loop(0, 4, 10, k -> at.getWorld().spawnParticle(Particle.SOUL, at.clone().add(0, 0.2, 0), 3, 0.6, 0.05, 0.6, 0.01));
        later(40, () -> {
            if (undead.size() >= cap()) return;
            int np = Math.max(1, a.inside().size());
            WitherSkeleton u = summon(WitherSkeleton.class, at, 40 * (1 + 0.5 * (np - 1)), 0.9, "亡者");
            if (u.getEquipment() != null) u.getEquipment().setItemInMainHand(new ItemStack(Material.STONE_SWORD));
            undead.add(u);
            sound(at, Sound.ENTITY_SKELETON_AMBIENT, 1.5f, 0.5f);
        });
    }

    private void driveUndead(List<Player> in, long now) {
        for (WitherSkeleton u : undead) {
            Player t = nearestTo(u.getLocation(), 40);
            if (t == null) continue;
            double d = dxz(u.getLocation(), t.getLocation());
            if (d > 1.6) stepToward(u, t.getLocation(), 0.55);
            else if (now >= undeadHit.getOrDefault(u.getUniqueId(), 0L)) {
                undeadHit.put(u.getUniqueId(), now + 1500);
                u.swingMainHand();
                hit(t, 1.2, "亡者");
                slow(t, 30, 0);
            }
        }
    }

    // ───── 「生」：冥杖亡魂彈 ─────
    private void orbs(Player t, long now) {
        nOrb = now + 3000;
        cast(14);
        act("rock");
        sound(bossLoc(), Sound.ENTITY_VEX_CHARGE, 1.6f, 0.6f);
        Location from = bossLoc().add(0, 2, 0);
        Vector f = dirTo(from, t.getLocation());
        for (int i = -1; i <= 1; i++) {
            Vector d = rotate(f, i * 18);
            final Location pos = ground(from).add(0, 1.2, 0);
            final boolean[] done = {false};
            loop(4 + (i + 1) * 4, 1, 60, k -> {
                if (done[0]) return;
                pos.add(d.clone().multiply(0.35));
                pos.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, pos, 4, 0.15, 0.15, 0.15, 0.01);
                pos.getWorld().spawnParticle(Particle.DUST, pos, 2, 0.2, 0.2, 0.2, 0, new Particle.DustOptions(DEATH, 1.6f));
                boolean boom = k == 59 || pos.getBlock().getType().isSolid();
                for (Player p : a.inside()) if (p.getLocation().add(0, 1, 0).distance(pos) < 1.3) boom = true;
                if (boom) {
                    done[0] = true;
                    sound(pos, Sound.ENTITY_VEX_DEATH, 1.4f, 0.6f);
                    pos.getWorld().spawnParticle(Particle.SOUL, pos, 20, 1, 0.5, 1, 0.02);
                    for (Player p : a.near(ground(pos), 2)) { hit(p, 2.2, "冥杖亡魂彈"); slow(p, 40, 1); }
                }
            });
        }
    }

    // ───── 「死」：生死兩分、飢之盤 ─────
    private void split(long now) {
        long life = hard() ? 10000 : 8000;
        nSplit = now + life + 3000;
        int w = warn();
        cast(w + 6);
        act("slam");
        splitSide = -splitSide;
        Location c = a.center();
        double deg = hard() ? 45 : 0;
        Vector axis = rotate(new Vector(1, 0, 0), deg);         // 分界線方向
        Vector norm = new Vector(-axis.getZ(), 0, axis.getX()).multiply(splitSide);   // 死亡那一側
        say(splitSide > 0 ? "冥界的那一半亮起了藍黑色的光。" : "生與死換了邊。");
        sound(c, Sound.BLOCK_SCULK_SHRIEKER_SHRIEK, 2f, 0.5f);
        double H = a.half();
        loop(0, 4, w / 4, k -> {
            for (double s = -H; s <= H; s += 1.5) {
                Location l = c.clone().add(axis.clone().multiply(s));
                l.getWorld().spawnParticle(Particle.DUST, l.getX(), c.getY() + 0.2, l.getZ(), 1, 0, 0, 0, 0, new Particle.DustOptions(org.bukkit.Color.RED, 1.8f));
            }
            for (int i = 0; i < 30; i++) {
                Location l = c.clone().add(axis.clone().multiply((rnd.nextDouble() * 2 - 1) * H)).add(norm.clone().multiply(rnd.nextDouble() * H));
                l.getWorld().spawnParticle(Particle.DUST, l.getX(), c.getY() + 0.2, l.getZ(), 1, 0, 0, 0, 0, new Particle.DustOptions(DEATH, 1.2f));
            }
        });
        later(w, () -> loop(0, 5, (int) (life / 250), k -> {
            for (int i = 0; i < 40; i++) {
                Location l = c.clone().add(axis.clone().multiply((rnd.nextDouble() * 2 - 1) * H)).add(norm.clone().multiply(rnd.nextDouble() * H));
                l.getWorld().spawnParticle(Particle.DUST, l.getX(), c.getY() + 0.3, l.getZ(), 1, 0, 0.2, 0, 0, new Particle.DustOptions(DEATH, 1.6f));
            }
            if (k % 4 != 0) return;
            for (Player p : a.inside()) {
                Vector rel = p.getLocation().toVector().subtract(c.toVector()).setY(0);
                if (rel.dot(norm) > 0) {
                    fieldHit(p, 1.2, "死亡之地（場地）");
                    healBoss(0.003, 1.0);
                    p.getWorld().spawnParticle(Particle.SCULK_SOUL, p.getLocation().add(0, 1, 0), 3, 0.3, 0.4, 0.3, 0.02);
                }
            }
        }));
    }

    /** 飢之盤：每隻亡者拉一道光束到 10 格內最近的玩家，吸血補給海拉；殺掉亡者或離遠就斷。 */
    private void plate(List<Player> in) {
        for (WitherSkeleton u : undead) {
            Player t = nearestTo(u.getLocation(), 10);
            if (t == null) continue;
            Location from = u.getLocation().add(0, 1.6, 0);
            Vector d = t.getLocation().add(0, 1, 0).toVector().subtract(from.toVector());
            double len = d.length();
            d.normalize();
            for (double s = 0; s < len; s += 0.5)
                from.getWorld().spawnParticle(Particle.DUST, from.clone().add(d.clone().multiply(s)), 1, 0, 0, 0, 0, new Particle.DustOptions(DEATH, 1.0f));
            hit(t, 0.7, "飢之盤");
            healBoss(0.002, 1.0);
        }
    }

    // ───── 萬物同泣 ─────
    private void weep(long now) {
        weeping = true;
        nWeep = now + 45000;
        a.casting(true);
        a.hold(true);
        say("「若萬物都為他哭泣，我便放手。」");
        sound(bossLoc(), Sound.ENTITY_ALLAY_DEATH, 2f, 0.5f);
        Location c = a.center();
        List<Location> spots = new ArrayList<>();
        double base = rnd.nextDouble() * Math.PI * 2;
        for (int i = 0; i < 4; i++) {
            double ang = base + i * Math.PI / 2;
            Location g = a.groundNear(c.clone().add(Math.cos(ang) * 8, 0, Math.sin(ang) * 8), 0, 0.1);
            spots.add(g == null ? ground(c.clone().add(Math.cos(ang) * 8, 0, Math.sin(ang) * 8)) : g);
        }
        List<ItemDisplay> pans = new ArrayList<>();
        for (Location s : spots) pans.add(prop(s.clone().add(0, 0.6, 0), Material.CAULDRON, 1.2, 0, 0));
        int[] prog = new int[4];          // 每座火盆累積站了幾個 0.25 秒
        boolean[] lit = new boolean[4];
        for (Player p : a.inside()) p.sendActionBar(net.kyori.adventure.text.Component.text("四座淚火盆，各站滿 2 秒才點得亮！", net.kyori.adventure.text.format.NamedTextColor.AQUA));
        loop(0, 5, 48, k -> {          // 12 秒
            for (int i = 0; i < 4; i++) {
                Location s = spots.get(i);
                if (lit[i]) { s.getWorld().spawnParticle(Particle.SOUL_FIRE_FLAME, s.clone().add(0, 1.2, 0), 6, 0.3, 0.4, 0.3, 0.02); continue; }
                ring(s, 1.6, org.bukkit.Color.fromRGB(120, 180, 255), 1.2f);
                if (!a.near(s, 1.6).isEmpty()) {
                    prog[i]++;
                    s.getWorld().spawnParticle(Particle.FALLING_WATER, s.clone().add(0, 1.6, 0), 4, 0.3, 0.2, 0.3, 0);
                    if (prog[i] >= 8) {
                        lit[i] = true;
                        if (pans.get(i).isValid()) pans.get(i).setItemStack(new ItemStack(Material.SOUL_CAMPFIRE));
                        sound(s, Sound.ITEM_FIRECHARGE_USE, 1.6f, 1.4f);
                    }
                }
            }
            if (nightmare() && k % 16 == 8 && undead.size() < cap()) spawnUndead(a.inside());
            if (k == 47) {
                boolean all = lit[0] && lit[1] && lit[2] && lit[3];
                for (ItemDisplay d : pans) d.remove();
                weeping = false;
                a.hold(false);
                if (all) {
                    say("哭聲傳遍了冥界。海拉的手第一次鬆開了。");
                    sound(bossLoc(), Sound.ENTITY_WITHER_HURT, 2f, 0.5f);
                    stunnedUntil = System.currentTimeMillis() + 6000;
                    a.casting(true);
                    a.unlock(120);
                    loop(0, 5, 24, j -> bossLoc().getWorld().spawnParticle(Particle.CRIT, bossLoc().add(0, a.boss().getHeight() + 0.3, 0), 8, 0.6, 0.2, 0.6, 0));
                } else {
                    say("並非萬物都肯為他落淚。冥界的寒氣湧了上來。");
                    sound(bossLoc(), Sound.ENTITY_WITHER_SPAWN, 1.5f, 0.6f);
                    for (Player p : a.inside()) {
                        PlayerData d = plugin.data().get(p);
                        double amt = d == null ? 10 : d.maxHp() * 0.7;
                        a.hurt(p, amt, "萬物同泣（失敗）", false);
                        hitFx(p.getLocation());
                    }
                    healBoss(0.05, 1.0);
                    a.unlock(10);
                }
                phaseAt = System.currentTimeMillis();
            }
        });
    }
}
