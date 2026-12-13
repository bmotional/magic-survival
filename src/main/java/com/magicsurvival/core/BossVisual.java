package com.magicsurvival.core;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mob;
import org.bukkit.entity.TextDisplay;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 首領外觀：一組 ItemDisplay（身體、頭、雙手、雙腿各一個模型）騎在隱形的本體上，
 * 每 tick 依移動與動作計算各骨頭的旋轉。骨架資料（關節位置）由 tools/gen_boss.py 輸出到 bossrig/*.json。
 */
public final class BossVisual {
    private BossVisual() {}

    /** 可由 /ms bossoffset 即時調整的高度微調（正值＝模型往下）。 */
    public static volatile double OFFSET = 0;
    public static volatile String ERR = "無";
    public static volatile String END = "未結束";
    private static final Set<UUID> ACTIVE = new HashSet<>();
    private static final Map<UUID, Entry> BY_MOB = new HashMap<>();
    private static final List<Entry> ENTRIES = new ArrayList<>();
    private static org.bukkit.scheduler.BukkitTask timer;
    private static NamespacedKey tag;

    /** 除錯：回報首領本體與模型的位置差。 */
    public static String debug(Mob mob) {
        Entry e = BY_MOB.get(mob.getUniqueId());
        if (e == null) return "沒有模型（" + END + "）錯誤：" + ERR;
        ItemDisplay d = e.bones.get(0).disp;
        Location a = mob.getLocation(), b = d.getLocation();
        return String.format("本體 (%.1f, %.1f, %.1f) 視線角 %.0f　模型 (%.1f, %.1f, %.1f)　骨頭 %d　動作 %s　tick %d　錯誤 %s　%s",
                a.getX(), a.getY(), a.getZ(), a.getYaw(), b.getX(), b.getY(), b.getZ(), e.bones.size(),
                e.action == null ? "無" : e.action, e.t, ERR, END);
    }

    private static ItemStack stack(String model) {
        ItemStack it = new ItemStack(Material.PAPER);
        ItemMeta m = it.getItemMeta();
        m.setItemModel(new NamespacedKey("magicsurvival", model));
        it.setItemMeta(m);
        return it;
    }

    /** 清掉沒有人管的模型（插件重載、伺服器異常關閉後可能殘留在原地）。 */
    private static long lastCleanup = 0;
    public static void cleanup(MagicSurvivalPlugin plugin) {
        long now = System.currentTimeMillis();
        if (now - lastCleanup < 5000) return;        // 野怪會一直生成，不要每次都掃全世界
        lastCleanup = now;
        if (tag == null) tag = new NamespacedKey(plugin, "boss_visual");
        for (var w : Bukkit.getWorlds()) {
            for (Entity e : w.getEntitiesByClass(ItemDisplay.class)) {
                if (e.getPersistentDataContainer().has(tag, PersistentDataType.BYTE) && !ACTIVE.contains(e.getUniqueId())) e.remove();
            }
        }
    }

    private static final class Bone {
        final String name, key; final ItemDisplay disp; final Vector3f pivot, off;
        final int idx;       // 名稱裡的數字（hd3、head2 → 3），讓多頭首領的每顆頭擺動節奏不同
        Matrix4f lastM;      // 上一 tick 實際套上的變換（死亡動畫從這個姿勢倒下去）
        Bone(String name, ItemDisplay disp, Vector3f pivot, Vector3f off) {
            this.name = name; this.disp = disp; this.pivot = pivot; this.off = off;
            this.key = name.replaceAll("Z\\d+$", "");      // 大型首領的骨頭被切成 <骨>Z1、<骨>Z2…，動作都跟著原骨
            String d = key.replaceAll("\\D", "");
            this.idx = d.isEmpty() ? 0 : Integer.parseInt(d);
        }
    }

    /** scale：模型比例（1.0＝模型 48 像素高＝3 格高）。 */
    public static void attach(MagicSurvivalPlugin plugin, Mob mob, String bossId, double scale) {
        attach(plugin, mob, bossId, scale, 0);
    }

    /** drop：模型相對本體往下移的格數（飛行首領的判定框比身體小，要讓判定框落在身體中央）。 */
    public static void attach(MagicSurvivalPlugin plugin, Mob mob, String bossId, double scale, double drop) {
        cleanup(plugin);
        if (tag == null) tag = new NamespacedKey(plugin, "boss_visual");
        mob.addPotionEffect(new PotionEffect(PotionEffectType.INVISIBILITY, PotionEffect.INFINITE_DURATION, 0, false, false, false));
        if (mob.getEquipment() != null) mob.getEquipment().clear();
        final float s = (float) scale;
        final float lift = 1.5f * s;          // 模型中心在 (8,8,8)、腳底在 −16 像素：整體上移 1.5 格×比例，腳才踩在地上
        List<Bone> bones = new ArrayList<>();
        try (var in = plugin.getResource("bossrig/" + bossId + ".json")) {
            JsonObject root = JsonParser.parseReader(new InputStreamReader(in)).getAsJsonObject();
            for (var el : root.getAsJsonArray("bones")) {
                JsonObject o = el.getAsJsonObject();
                String bn = o.get("bone").getAsString();
                var pv = o.getAsJsonArray("pivot");
                Vector3f pivot = new Vector3f(pv.get(0).getAsFloat(), pv.get(1).getAsFloat(), pv.get(2).getAsFloat());
                Vector3f off = new Vector3f();
                if (o.has("offset")) { var of = o.getAsJsonArray("offset"); off.set(of.get(0).getAsFloat(), of.get(1).getAsFloat(), of.get(2).getAsFloat()); }
                Location sl0 = mob.getLocation().clone(); sl0.setYaw(0); sl0.setPitch(0);   // 原版怪生成時朝向是隨機的，顯示實體會沿用而讓模型永遠歪一個角度
                ItemDisplay disp = mob.getWorld().spawn(sl0, ItemDisplay.class, e -> {
                    e.setItemStack(stack("boss_" + bossId + "_" + bn.toLowerCase()));
                    e.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                    e.setBrightness(new Display.Brightness(14, 14));
                    e.setTeleportDuration(2);
                    e.setInterpolationDelay(0);
                    e.setInterpolationDuration(2);
                    e.setViewRange(2.5f);
                    e.setPersistent(false);
                    e.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
                    e.setTransformationMatrix(new Matrix4f().translate(0, lift, 0).scale(s));
                });
                ACTIVE.add(disp.getUniqueId());
                mob.addPassenger(disp);          // 乘客由遊戲自動跟著本體移動
                bones.add(new Bone(bn, disp, pivot, off));
            }
        } catch (Throwable ex) {
            mob.removePotionEffect(PotionEffectType.INVISIBILITY);      // 模型載不出來時，寧可顯示原版外觀，也不要讓首領隱形
            ERR = "載入骨架失敗：" + ex + " @ " + (ex.getStackTrace().length > 0 ? ex.getStackTrace()[0] : "");
            plugin.getLogger().warning(ERR);
            for (var pl : Bukkit.getOnlinePlayers()) if (pl.isOp()) pl.sendMessage("§c[首領模型] " + ERR);
            return;
        }
        Entry e = new Entry(plugin, mob, bones, s, lift);
        e.base = switch (bossId) { case "minotaur" -> -0.8; case "ares" -> -0.25; case "hel" -> -0.1; case "medusa" -> -0.6; default -> -0.9; };
        e.drop = drop;
        e.flier = byNameHas(bones, "wingL");
        ENTRIES.add(e);
        BY_MOB.put(mob.getUniqueId(), e);
        if (timer == null || timer.isCancelled()) timer = Bukkit.getScheduler().runTaskTimer(plugin, () -> tickAll(plugin), 1L, 1L);
    }

    /** 野外魔物：原版 AI 的身體朝向會落後視線，所以有目標時直接面向目標。 */
    public static void attachWild(MagicSurvivalPlugin plugin, Mob mob, String modelId, double scale) {
        attachWild(plugin, mob, modelId, scale, 0, 4);
    }

    /**
     * 野外魔物的朝向規則（12/13）：身體與頭朝移動方向；只有在「交戰距離內（engage 格）看得到目標」、出招中、
     * 或站著不動時才轉向目標；閒晃停下來時只轉頭左右張望。drop：模型往下移的格數（飄浮怪的判定框對齊身體）。
     */
    public static void attachWild(MagicSurvivalPlugin plugin, Mob mob, String modelId, double scale, double drop, double engage) {
        if (BY_MOB.containsKey(mob.getUniqueId())) return;        // 已經掛著模型（區塊重新載入時避免重複）
        attach(plugin, mob, modelId, scale, drop);
        Entry e = BY_MOB.get(mob.getUniqueId());
        if (e != null) {
            e.wild = true; e.engage = engage;
            Double top = tops(plugin).get(modelId);
            e.topBlocks = top == null ? -1 : top / 16.0 * scale - drop;
        }
    }

    private static Map<String, Double> TOPS;

    /** 每個模型的頭頂高度（模型像素，腳底＝0），由 tools/gen_wild.py 產生。 */
    private static Map<String, Double> tops(MagicSurvivalPlugin plugin) {
        if (TOPS != null) return TOPS;
        TOPS = new HashMap<>();
        try (var in = plugin.getResource("bossrig/_wildtops.json")) {
            if (in != null) for (var en : JsonParser.parseReader(new InputStreamReader(in)).getAsJsonObject().entrySet())
                TOPS.put(en.getKey(), en.getValue().getAsDouble());
        } catch (Throwable ignored) { }
        return TOPS;
    }

    /** 接下來 ticks 個 tick 身體固定朝 yaw（度），出招方向固定的技能用，免得衝過目標時身體甩向身後。 */
    public static void lockYaw(Mob mob, float yaw, int ticks) {
        if (mob == null) return;
        Entry e = BY_MOB.get(mob.getUniqueId());
        if (e == null) return;
        e.lockYaw = yaw;
        e.lockUntil = e.t + Math.max(1, ticks);
    }

    /** 這隻有沒有掛著自製模型。 */
    public static boolean has(Mob mob) { return mob != null && BY_MOB.containsKey(mob.getUniqueId()); }

    /** 觸發動作：melee（單手揮擊）、slam（雙手高舉重擊）、rock（單手投擲）、charge（低頭衝撞）。 */
    public static void act(Mob mob, String action) {
        if (mob == null) return;
        Entry e = BY_MOB.get(mob.getUniqueId());
        if (e == null) return;
        e.action = action;
        e.actionT = 0;
        e.actionDur = 0;
    }

    /** 指定長度的動作（tick）：bite（低頭預警後咬下）、pounce（伏低預警後撲出）由招式決定預警多久。 */
    public static void act(Mob mob, String action, int ticks) {
        act(mob, action);
        if (mob == null) return;
        Entry e = BY_MOB.get(mob.getUniqueId());
        if (e != null) e.actionDur = Math.max(1, ticks);
    }

    /**
     * 模型上某一點目前在世界裡的位置（跟著動作、轉向、伏低）。座標用 tools/gen_boss*.py 的模型像素
     * （x 以 8 為中線、腳底 y＝0、前方是 −z），bone 是那一點跟著動的骨頭（head、jaw、body…）。沒有模型時回傳 null。
     */
    public static Location modelPoint(Mob mob, String bone, double x, double y, double z) {
        if (mob == null) return null;
        Entry e = BY_MOB.get(mob.getUniqueId());
        if (e == null || e.bones.isEmpty()) return null;
        Matrix4f m = e.mats.get(bone);
        if (m == null) m = e.mats.get("body");
        if (m == null) return null;
        Vector3f v = new Vector3f((float) (-(x - 8) / 16.0), (float) ((y - 24) / 16.0), (float) (-(z - 8) / 16.0));
        m.transformPosition(v);
        return e.bones.get(0).disp.getLocation().add(v.x, v.y, v.z);
    }

    /** 模型膨脹／縮回（亡靈戰士的膨脹劈砍）：每 tick 往目標倍率靠近一點。 */
    public static void grow(Mob mob, double to) {
        if (mob == null) return;
        Entry e = BY_MOB.get(mob.getUniqueId());
        if (e != null) e.growTo = (float) to;
    }

    /**
     * 受擊閃一下（2026-12-13【草稿】技能手感第三輪）：本體隱形，原版受傷變紅只會出現在看不到的本體上，
     * 所以模型自己閃：外框紅光約 0.15 秒，身體被打得往下一壓（0.1 秒）。持續傷害（燒、毒）不閃。
     */
    public static void hurt(Entity mob) {
        if (mob == null) return;
        Entry e = BY_MOB.get(mob.getUniqueId());
        if (e != null && e.dying < 0) e.flashUntil = e.t + 3;
    }

    /** 副本結束或首領死亡時由 DungeonService 呼叫，立刻移除模型。 */
    public static void detach(Mob mob) {
        Entry e = BY_MOB.remove(mob.getUniqueId());
        if (e == null) return;
        e.detached = true;
        for (Bone b : e.bones) { ACTIVE.remove(b.disp.getUniqueId()); b.disp.remove(); }
        e.dropPlate();
    }

    private static void tickAll(MagicSurvivalPlugin plugin) {
        for (int k = ENTRIES.size() - 1; k >= 0; k--) {
            Entry e = ENTRIES.get(k);
            try { e.tick(); } catch (Throwable ex) {
                ERR = ex.toString() + " @ " + (ex.getStackTrace().length > 0 ? ex.getStackTrace()[0] : "");
                plugin.getLogger().warning("BossVisual 動畫例外: " + ERR);
            }
            if (e.done) ENTRIES.remove(k);
        }
    }

    private static boolean byNameHas(List<Bone> bones, String n) {
        for (Bone b : bones) if (b.name.equals(n)) return true;
        return false;
    }

    private static double ease(double u) { u = Math.max(0, Math.min(1, u)); return u * u * (3 - 2 * u); }
    private static double lerp(double a, double b, double u) { return a + (b - a) * u; }

    private static final class Entry {
        final MagicSurvivalPlugin plugin; final Mob mob; final List<Bone> bones; final float s, lift;
        float grow = 1f, growTo = 1f;
        boolean done = false, detached = false;
        Location last;
        double phase = 0, move = 0, dy = 0, yawAcc = Double.NaN;
        int t = 0;
        String action = null;
        int actionT = 0, actionDur = 0;
        /** 每根骨頭這一 tick 的變換（切塊平移之前），給 modelPoint 用。 */
        final Map<String, Matrix4f> mats = new HashMap<>();
        /** 武器平常的傾斜（刃頭朝前），避免直立的武器穿進前臂。 */
        double base = -0.9;
        double drop = 0;
        boolean flier = false, wild = false;
        /** 野外魔物頭上的名字與血量：本體隱形後原版名牌不會顯示，改用文字顯示實體擺在模型頭頂。 */
        TextDisplay plate;
        String plateKey = "";
        double topBlocks = -1;
        /** 受擊閃光到哪一 tick 為止、外框紅光現在是否開著。 */
        int flashUntil = -1;
        boolean glowOn = false;
        /** 死亡動畫：第幾 tick（-1＝還活著）、總長、往哪邊倒、倒地支點高度。 */
        int dying = -1, dyingDur = 8;
        float tipSign = 1f, pivotY = 0f;
        /** 野外魔物：交戰距離（格）、頭部左右轉角（弧度，正值＝往左）與張望的目標角、下次換張望方向的 tick。 */
        double engage = 4, headYaw = 0, headYawTo = 0;
        int nextGlance = 0;
        final Map<String, Bone> byName = new HashMap<>();

        Entry(MagicSurvivalPlugin plugin, Mob mob, List<Bone> bones, float s, float lift) {
            this.plugin = plugin; this.mob = mob; this.bones = bones; this.s = s; this.lift = lift; this.last = mob.getLocation();
            for (Bone b : bones) byName.put(b.key, b);
        }

        /** 動作長度（tick）。 */
        private int duration() {
            if (actionDur > 0) return actionDur;
            return switch (action) { case "melee" -> 12; case "slam" -> 30; case "rock" -> 22; case "charge" -> 56; case "dive" -> 30; case "volley" -> 36; case "gust" -> 36; case "land" -> 46; default -> 1; };
        }

        String nameKey = null;

        /**
         * 模型零件是「紙」物品的展示實體；有些客戶端模組（Jade、WTHIT 這類準心提示）會指到零件而顯示「紙」。
         * 所以把每個零件和它的物品都取成怪物的名字，指到哪一塊都顯示怪物名。
         */
        void syncNames() {
            Component name = mob.customName() != null ? mob.customName() : mob.name();
            String key = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(name);
            if (key.equals(nameKey)) return;
            nameKey = key;
            Component clean = name.decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false);
            for (Bone b : bones) {
                if (b.disp.isDead()) continue;
                b.disp.customName(clean);
                b.disp.setCustomNameVisible(false);
                ItemStack it = b.disp.getItemStack();
                if (it != null && it.getType() != Material.AIR) {
                    ItemMeta im = it.getItemMeta();
                    im.itemName(clean);
                    it.setItemMeta(im);
                    b.disp.setItemStack(it);
                }
            }
            if (plate != null && !plate.isDead()) plate.customName(clean);
        }

        /** 鎖定身體朝向（度）到第 until 個 tick：衝撞、吐息這類朝固定方向出招時不要跟著目標轉。 */
        double lockYaw = Double.NaN;
        int lockUntil = 0;

        void dropPlate() {
            if (plate != null) { ACTIVE.remove(plate.getUniqueId()); if (!plate.isDead()) plate.remove(); plate = null; plateKey = ""; }
        }

        /** 名牌：跟原版一樣看「名字是否顯示」，本體暫時隱形（例如鑽地）時也收起來。 */
        void tickPlate(Location l) {
            Component name = mob.customName();
            // 不能用 mob.isInvisible()：掛模型的本體一直有隱形藥水，那樣名牌永遠不會出現（鑽地時技能會把名字設成不顯示）
            if (name == null || !mob.isCustomNameVisible() || !mob.isValid()) { dropPlate(); return; }
            double h = Math.max(topBlocks > 0 ? topBlocks * grow : 0, mob.getHeight()) + 0.25;
            Location at = l.clone().add(0, h, 0);
            at.setYaw(0); at.setPitch(0);
            if (plate == null || plate.isDead() || !plate.isValid()) {
                plate = mob.getWorld().spawn(at, TextDisplay.class, d -> {
                    d.setBillboard(Display.Billboard.CENTER);
                    d.setPersistent(false);
                    Labels.readable(d);
                    d.setViewRange(0.4f);          // 約 25 格內看得到
                    d.setTeleportDuration(1);
                    d.getPersistentDataContainer().set(tag, PersistentDataType.BYTE, (byte) 1);
                    d.customName(name.decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false));
                    d.setCustomNameVisible(false);
                });
                ACTIVE.add(plate.getUniqueId());
                plateKey = "";
            } else if (plate.getLocation().distanceSquared(at) > 0.0004) plate.teleport(at);
            var attr = mob.getAttribute(org.bukkit.attribute.Attribute.MAX_HEALTH);
            double max = attr == null ? Math.max(1, mob.getHealth()) : attr.getValue();
            double hp = Math.max(0, mob.getHealth());
            int hpI = (int) Math.ceil(hp), maxI = (int) Math.ceil(max);
            String key = net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(name) + "|" + hpI + "/" + maxI;
            if (key.equals(plateKey)) return;
            plateKey = key;
            int fill = (int) Math.round(10 * Math.max(0, Math.min(1, hp / max)));
            if (hp > 0 && fill == 0) fill = 1;
            NamedTextColor bc = fill >= 6 ? NamedTextColor.GREEN : fill >= 3 ? NamedTextColor.YELLOW : NamedTextColor.RED;
            Component bar = Component.text("▮".repeat(fill), bc).append(Component.text("▮".repeat(10 - fill), NamedTextColor.DARK_GRAY))
                    .append(Component.text(" " + hpI + "/" + maxI, NamedTextColor.WHITE));
            plate.text(name.append(Component.newline()).append(bar));
        }

        void setGlow(boolean on) {
            if (on == glowOn) return;
            glowOn = on;
            for (Bone b : bones) {
                if (b.disp.isDead()) continue;
                if (on) b.disp.setGlowColorOverride(org.bukkit.Color.fromRGB(255, 70, 70));
                b.disp.setGlowing(on);
            }
        }

        /**
         * 死亡動畫（2026-12-13【草稿】技能手感第三輪）：野怪約 0.4 秒往旁邊倒下、邊縮小邊沉進地面，最後冒一團煙消失；
         * 掉落物照原版立刻掉。首領的死亡由副本流程另外處理（detach 直接收掉）。
         */
        private boolean deathFrame() {
            if (dying < 0) {
                dying = 0;
                dyingDur = wild ? 8 : 12;
                tipSign = java.util.concurrent.ThreadLocalRandom.current().nextBoolean() ? 1f : -1f;
                pivotY = (float) -(dy + OFFSET + drop);
                setGlow(false);
            }
            double u = ease((dying + 1) / (double) dyingDur);
            double yaw = Math.toRadians(Double.isNaN(yawAcc) ? 0 : -yawAcc);
            float fx = (float) Math.sin(yaw), fz = (float) Math.cos(yaw);           // 模型面向（繞這條軸往側邊倒）
            float ang = (float) (tipSign * Math.toRadians(80) * u);
            float sink = (float) (0.35 * u);
            float sc = (float) (1.0 - 0.45 * u);
            for (Bone b : bones) {
                if (b.lastM == null || b.disp.isDead()) continue;
                Matrix4f m = new Matrix4f().translate(0, pivotY - sink, 0).rotate(ang, fx, 0, fz).scale(sc)
                        .translate(0, -pivotY, 0).mul(b.lastM);
                b.disp.setInterpolationDelay(0);
                b.disp.setInterpolationDuration(2);
                b.disp.setTransformationMatrix(m);
            }
            dying++;
            if (dying <= dyingDur) return true;
            Location l = mob.getLocation();
            double w = Math.max(0.4, mob.getWidth() * Math.max(1f, grow));
            l.getWorld().spawnParticle(org.bukkit.Particle.POOF, l.clone().add(0, 0.4, 0), 6 + (int) (w * 5), w * 0.4, 0.3, w * 0.4, 0.02);
            return false;
        }

        void tick() {
            if (!detached && mob.isDead() && mob.getHealth() <= 0 && !bones.get(0).disp.isDead() && dying <= dyingDur) {
                if (deathFrame()) return;
            }
            if (detached || mob.isDead() || bones.get(0).disp.isDead()) {
                END = "結束：detached=" + detached + " mobDead=" + mob.isDead();
                for (Bone b : bones) { ACTIVE.remove(b.disp.getUniqueId()); if (!b.disp.isDead()) b.disp.remove(); }
                dropPlate();
                BY_MOB.remove(mob.getUniqueId(), this);
                done = true;
                return;
            }
            t++;
            Location l = mob.getLocation();
            if (t % 10 == 1) syncNames();
            if (plate != null) dropPlate();   // 頭上名牌已改成準心指到時在畫面上方顯示（TargetBarService）
            double dx = l.getX() - last.getX(), dz = l.getZ() - last.getZ();
            double sp = Math.sqrt(dx * dx + dz * dz);
            last = l.clone();
            move += (Math.min(1.0, sp / 0.12) - move) * 0.25;
            double size = 1.0;
            var sa = mob.getAttribute(org.bukkit.attribute.Attribute.SCALE);
            if (sa != null) size = Math.max(1.0, sa.getValue());
            double gait = size <= 1.2 ? 1.0 : 1.0 / (0.55 + 0.45 * size);       // 身軀越大，步頻越慢、步幅越大
            phase += (0.12 + sp * 2.2) * gait;
            for (Bone b : bones) {
                if (!b.disp.isInsideVehicle()) mob.addPassenger(b.disp);
                if (b.disp.getLocation().getYaw() != 0 || b.disp.getLocation().getPitch() != 0) b.disp.setRotation(0, 0);
            }

            double yy = l.getYaw();
            double turn = 0.35;
            if (wild) {
                // 身體朝向：出招中、交戰距離內看得到目標、剛被打（擊退中）→ 面向目標；在走動 → 面向移動方向；
                // 站著不動 → 有目標就慢慢轉向目標，沒有就維持原本方向。頭另外轉（見 headYaw）。
                var tgt = mob.getTarget();
                double gx = Double.NaN, gz = 0, tdist = 999;
                if (tgt != null && tgt.isValid() && tgt.getWorld().equals(l.getWorld())) {
                    Location tl = tgt.getLocation();
                    gx = tl.getX() - l.getX(); gz = tl.getZ() - l.getZ();
                    tdist = Math.sqrt(gx * gx + gz * gz);
                }
                boolean engaged = !Double.isNaN(gx) && (action != null || mob.getNoDamageTicks() > 0
                        || (tdist <= engage + mob.getWidth() * 0.5 && mob.hasLineOfSight(tgt)));
                boolean moving = sp > 0.03;
                double fx = Double.NaN, fz = 0;
                if (engaged) { fx = gx; fz = gz; }
                else if (moving) { fx = dx; fz = dz; }
                else if (!Double.isNaN(gx)) { fx = gx; fz = gz; turn = 0.12; }
                if (!Double.isNaN(fx) && fx * fx + fz * fz > 1e-4) yy = Math.toDegrees(Math.atan2(-fx, fz));
                else if (!Double.isNaN(yawAcc)) yy = yawAcc;
                if (t < lockUntil && !Double.isNaN(lockYaw)) { yy = lockYaw; turn = 0.5; }
                // 頭：交戰中正對前方；走動時若目標在 16 格內，頭先轉過去看（最多 50°）；閒著站定時隨機張望
                if (engaged || Double.isNaN(yawAcc)) headYawTo = 0;
                else if (!Double.isNaN(gx) && tdist < 16) {
                    double want = Math.toDegrees(Math.atan2(-gx, gz));
                    headYawTo = -Math.toRadians(Math.max(-50, Math.min(50, ((want - yawAcc) % 360 + 540) % 360 - 180)));   // 矩陣裡轉角與遊戲 yaw 方向相反
                } else if (moving) headYawTo = 0;
                else if (t >= nextGlance) {
                    var rnd = java.util.concurrent.ThreadLocalRandom.current();
                    headYawTo = rnd.nextDouble() < 0.3 ? 0 : Math.toRadians(rnd.nextDouble() * 80 - 40);
                    nextGlance = t + 40 + rnd.nextInt(60);
                }
                headYaw += (headYawTo - headYaw) * 0.15;
            }
            if (Double.isNaN(yawAcc)) yawAcc = yy;
            double diff = ((yy - yawAcc) % 360 + 540) % 360 - 180;
            yawAcc += diff * turn;
            double dyNow = bones.get(0).disp.getLocation().getY() - l.getY();
            if (Math.abs(dyNow - dy) > 0.02) dy = dyNow;
            double dyEff = dy + OFFSET + drop;

            // 基礎步態
            double w = Math.sin(phase) * move;
            double legSwing = 0.62 * w * (size <= 1.2 ? 1.0 : Math.min(1.45, 1.0 + (size - 1.2) * 0.14));
            double armWalk = 0.42 * w;
            double idle = Math.sin(t * 0.07) * 0.035 * (1 - move);
            double armL = -armWalk + idle, armR = armWalk - idle;
            double lean = -0.12 * move, headX = Math.sin(phase * 2) * 0.04 * move;
            double bob = Math.abs(Math.sin(phase)) * 0.16 * move * s;
            double legL = legSwing, legR = -legSwing;
            double sway = Math.sin(phase) * 0.05 * move;
            double strike = 0;    // 出招的力道（0～1）：沒有手臂的野獸用頭、頸、下顎做出撲咬
            Double wpnT = null;   // 武器的整體朝向（模型座標，正值＝刃頭往後、負值＝往前下）；null＝跟著手走並略微反向補償

            double wingF = 0;      // 翅膀拍動角（正值＝向上）
            // 有脖子的四足首領（芬里爾）：脖子、頭、下顎是一條關節鏈；crouch＝身體伏低的像素數（腿跟著壓縮）
            double neckA = Math.sin(t * 0.05) * 0.03, headAdd = 0, jawAdd = 0, crouch = 0;
            double legFront = Double.NaN, legHind = Double.NaN;
            boolean ownHead = false;   // 動作自己控制頭與下顎（不再套用 strike 的通用撲咬）
            if (flier) {
                wingF = 0.75 + Math.sin(t * 0.33) * 0.6;
                legL = 0.35 + Math.sin(t * 0.12) * 0.08; legR = 0.35 - Math.sin(t * 0.12) * 0.08;
                armL = armR = 0;
                lean = -0.28 * Math.min(1, move * 1.5);
                bob = Math.sin(t * 0.14) * 0.12 * s;
                sway = 0;
                headX = Math.sin(t * 0.1) * 0.05;
            }
            if (wild) { lean = 0; sway = 0; }
            // 動作覆蓋
            if (action != null) {
                int dur = duration();
                double u = (double) actionT / dur;
                if (actionT >= dur) { action = null; }
                else {
                    strike = Math.sin(Math.PI * Math.min(1, u));
                    switch (action) {
                        case "melee" -> {
                            double a = u < 0.35 ? lerp(0, 2.3, ease(u / 0.35)) : u < 0.55 ? lerp(2.3, 0.15, ease((u - 0.35) / 0.2)) : lerp(0.15, 0, ease((u - 0.55) / 0.45));
                            armR = a; armL = armL * 0.4 + a * 0.15;
                            wpnT = u < 0.35 ? lerp(base, 0.35, ease(u / 0.35)) : u < 0.55 ? lerp(0.35, -1.9, ease((u - 0.35) / 0.2)) : lerp(-1.9, base, ease((u - 0.55) / 0.45));
                            lean = u >= 0.35 && u < 0.6 ? -0.25 : lean;
                        }
                        case "slam" -> {
                            double a = u < 0.66 ? lerp(0, 2.9, ease(u / 0.66)) : u < 0.8 ? lerp(2.9, 0.1, ease((u - 0.66) / 0.14)) : lerp(0.1, 0, ease((u - 0.8) / 0.2));
                            armR = a; armL = a * 0.95;
                            wpnT = u < 0.66 ? lerp(base, 0.45, ease(u / 0.66)) : u < 0.8 ? lerp(0.45, -2.1, ease((u - 0.66) / 0.14)) : lerp(-2.1, base, ease((u - 0.8) / 0.2));
                            lean = u < 0.66 ? lerp(0, 0.15, ease(u / 0.66)) : u < 0.85 ? lerp(0.15, -0.42, ease((u - 0.66) / 0.14)) : lerp(-0.42, 0, ease((u - 0.85) / 0.15));
                            headX = lean * 0.5;
                        }
                        case "rock" -> {
                            double a = u < 0.6 ? lerp(0, 2.6, ease(u / 0.6)) : u < 0.75 ? lerp(2.6, 0.4, ease((u - 0.6) / 0.15)) : lerp(0.4, 0, ease((u - 0.75) / 0.25));
                            armR = a; armL = 0.8 * Math.min(1, u * 4) * (1 - ease((u - 0.8) / 0.2));
                            lean = u < 0.6 ? 0.1 : -0.2 * (1 - ease((u - 0.75) / 0.25));
                        }
                        case "charge" -> {
                            double in = ease(u * 10), out = 1 - ease((u - 0.9) * 10);
                            double k = Math.min(in, out);
                            lean = lerp(lean, -0.5, k);
                            armR = lerp(armR, -0.9, k); armL = lerp(armL, -0.9, k);
                            wpnT = lerp(base + armR * 0.7, -1.3, k);
                            headX = lerp(headX, -0.4, k);
                            legL = Math.sin(t * 0.9) * 0.8 * k + legL * (1 - k); legR = -Math.sin(t * 0.9) * 0.8 * k + legR * (1 - k);
                        }
                        case "dive" -> {
                            double k = ease(u * 4);
                            wingF = lerp(wingF, 1.35, ease(u * 3));
                            legL = legR = lerp(legL, 0.2, k);
                            lean = lerp(lean, 0.25, k);       // 蓄力時微微後仰
                        }
                        case "volley" -> {
                            wingF = 1.25 + Math.sin(t * 0.8) * 0.25;
                            lean = 0.18; headX = 0.1;
                        }
                        case "gust" -> {
                            wingF = u < 0.7 ? lerp(0.75, 1.7, ease(u / 0.7)) : lerp(1.7, -0.9, ease((u - 0.7) / 0.1));
                            lean = u < 0.7 ? 0.2 : -0.1;
                        }
                        case "bite" -> {
                            // 低頭到玩家的高度並停住（預警），最後 12 tick 咬下再抬頭
                            ownHead = true;
                            int at = actionT, low = Math.min(10, dur / 4), snap = Math.max(low, dur - 12);
                            double k = at < snap ? ease((double) at / low) : 1 - ease((at - snap - 4) / 8.0);
                            crouch = 20 * k;
                            neckA = lerp(neckA, -1.2, k);
                            headAdd = 0.6 * k;
                            if (at < snap) jawAdd = -0.3 * k + Math.sin(t * 0.7) * 0.03 * k;          // 張口低吼、微微顫動
                            else if (at < snap + 4) { double q = ease((at - snap) / 4.0); jawAdd = lerp(-0.45, 0.12, q); neckA += 0.25 * q; headAdd -= 0.15 * q; lean = -0.1; }
                            else jawAdd = 0.12 * k;
                        }
                        case "pounce" -> {
                            // 伏低預警 → 騰空（前腳前伸、後腳後蹬）→ 落地緩衝
                            ownHead = true;
                            int at = actionT, low = 10, jump = Math.max(low, dur - 24), land = jump + 14;
                            if (at < jump) {
                                double k = ease((double) at / low);
                                crouch = 22 * k; neckA = lerp(neckA, -1.1, k); headAdd = 0.55 * k; jawAdd = -0.2 * k;
                                legFront = -0.25 * k; legHind = 0.2 * k;
                            } else if (at < land) {
                                double q = ease((at - jump) / 4.0);
                                crouch = 22 * (1 - q); neckA = lerp(-1.1, -0.25, q); headAdd = lerp(0.55, 0.15, q); jawAdd = -0.55 * q;
                                legFront = lerp(-0.25, 0.95, q); legHind = lerp(0.2, -0.85, q); lean = -0.12 * q;
                            } else {
                                double q = ease((at - land) / 10.0);
                                double k = Math.sin(Math.PI * Math.min(1, (at - land) / 10.0));
                                crouch = 18 * k; neckA = lerp(-0.25, neckA, q); headAdd = 0.15 * (1 - q); jawAdd = -0.55 * (1 - q);
                                legFront = lerp(0.95, 0, q); legHind = lerp(-0.85, 0, q);
                            }
                        }
                        case "land" -> {
                            wingF = lerp(-0.2, 0.8, ease((u - 0.5) * 2)) + Math.sin(t * 0.25) * 0.08;
                            legL = legR = -0.1; lean = lerp(-0.2, 0, ease(u * 3));
                        }
                        default -> { }
                    }
                    actionT++;
                }
            }

            if (flier && action == null && sp > 0.9) { wingF = -0.7; lean = -0.9; legL = legR = 0.7; }   // 俯衝中：收翅、身體前傾
            grow += (growTo - grow) * 0.12f;
            float breathe = (float) (1.0 + Math.sin(t * 0.09) * 0.02 * (1 - move));
            setGlow(t < flashUntil);
            final boolean squash = t < flashUntil - 1;                       // 被打中的那一下身體往下一壓
            final float sqXZ = squash ? 1.06f : 1f, sqY = squash ? 0.92f : 1f;
            double wpnRel = wpnT != null ? wpnT - armR : base - armR * 0.3;
            final Bone neck = byName.get("neck"), head = byName.get("head");
            final double headA = headX + headAdd - (ownHead ? 0 : strike * (byName.containsKey("jaw") ? 0.3 : byName.containsKey("armR") ? 0 : 0.3));
            final double jawA = -(0.16 + Math.sin(t * 0.08) * 0.03 + (ownHead ? 0 : strike * 0.55)) + jawAdd;
            final float cr = (float) (crouch / 16.0);
            for (Bone b : bones) {
                // ItemDisplay 會先把模型繞 Y 轉 180°，所以矩陣座標裡「前」是 +z；
                // 關節位置要取 (−x, y, −z)、轉角取反，才等於在模型座標裡「正值＝往前」。
                Matrix4f m = new Matrix4f()
                        .translate(0, (float) (bob - dyEff), 0)
                        .rotateY((float) Math.toRadians(-yawAcc))
                        .rotateX((float) -lean)
                        .rotateZ((float) sway)
                        .translate(0, lift * sqY, 0)                            // 壓扁時腳底留在地上
                        .scale(s * breathe * grow * sqXZ, s * breathe * grow * sqY, s * breathe * grow * sqXZ);
                if (cr > 0.001) {
                    if (b.key.startsWith("leg")) {          // 腿以腳底為基準壓縮，腳掌留在地上
                        float hp = b.pivot.y + 1.5f;
                        float k = hp > 0.1f ? Math.max(0.3f, (hp - cr) / hp) : 1f;
                        m.translate(0, -1.5f, 0).scale(1, k, 1).translate(0, 1.5f, 0);
                    } else m.translate(0, -cr, 0);
                }
                switch (b.key) {
                    case "legL" -> joint(m, b, legL);
                    case "legR" -> joint(m, b, legR);
                    case "legFL" -> joint(m, b, Double.isNaN(legFront) ? legL * 0.8 : legFront + legL * 0.2);       // 四足：對角同時邁步
                    case "legFR" -> joint(m, b, Double.isNaN(legFront) ? legR * 0.8 : legFront + legR * 0.2);
                    case "legBL" -> joint(m, b, Double.isNaN(legHind) ? legR * 0.8 : legHind + legR * 0.2);
                    case "legBR" -> joint(m, b, Double.isNaN(legHind) ? legL * 0.8 : legHind + legL * 0.2);
                    case "neck" -> { jointY(m, b, headYaw * 0.5); joint(m, b, neckA); }
                    case "armL" -> joint(m, b, armL);
                    case "armR" -> joint(m, b, armR);
                    case "head" -> {
                        if (neck != null) { jointY(m, neck, headYaw * 0.5); joint(m, neck, neckA); }
                        jointY(m, b, neck != null ? headYaw * 0.5 : headYaw);
                        joint(m, b, headA);
                    }
                    case "head1", "head2", "head3" -> {
                        joint(m, b, headX + Math.sin(t * 0.06 + b.idx * 1.9) * 0.05 - strike * 0.35 * (b.idx == 1 ? 1 : 0.7));
                        jointY(m, b, Math.sin(t * 0.045 + b.idx * 2.1) * 0.08 + (b.idx == 2 ? 0.12 : b.idx == 3 ? -0.12 : 0) * strike);
                    }
                    case "jaw" -> {
                        if (neck != null) { jointY(m, neck, headYaw * 0.5); joint(m, neck, neckA); }
                        if (head != null) { jointY(m, head, neck != null ? headYaw * 0.5 : headYaw); if (neck != null) joint(m, head, headA); }
                        joint(m, b, jawA);
                    }
                    case "tail" -> jointY(m, b, Math.sin(t * 0.09) * 0.22 + Math.sin(phase) * 0.18 * move);
                    case "hair" -> { jointZ(m, b, Math.sin(t * 0.11) * 0.05); joint(m, b, Math.sin(t * 0.07 + 1) * 0.04); }
                    case "chain" -> jointZ(m, b, Math.sin(t * 0.08) * 0.04);
                    case "wisp" -> jointY(m, b, t * 0.02);
                    case "hd1", "hd2", "hd3", "hd4", "hd5", "hd6", "hd7", "hd8", "hd9" -> {
                        double ph = t * 0.05 + b.idx * 1.7;
                        joint(m, b, Math.sin(ph) * 0.1 - strike * (0.55 + 0.08 * (b.idx % 3)));
                        jointZ(m, b, Math.sin(t * 0.037 + b.idx * 2.3) * 0.12);
                    }
                    case "wingL" -> jointZ(m, b, -wingF);
                    case "wingR" -> jointZ(m, b, wingF);
                    case "weapon" -> {
                        Bone arm = byName.get("armR");
                        if (arm != null) joint(m, arm, armR);
                        joint(m, b, wpnRel);
                    }
                    default -> { }
                }
                mats.put(b.key, new Matrix4f(m));
                if (b.off.x != 0 || b.off.y != 0 || b.off.z != 0) m.translate(-b.off.x, b.off.y, -b.off.z);   // 大型首領切塊骨頭的平移（單位：模型格）
                b.disp.setInterpolationDelay(0);
                b.disp.setInterpolationDuration(2);
                b.disp.setTransformationMatrix(m);
                b.lastM = new Matrix4f(m);
            }
        }

        private static void jointZ(Matrix4f m, Bone b, double ang) {
            float px = -b.pivot.x, py = b.pivot.y, pz = -b.pivot.z;
            m.translate(px, py, pz).rotateZ((float) -ang).translate(-px, -py, -pz);
        }

        private static void jointY(Matrix4f m, Bone b, double ang) {
            float px = -b.pivot.x, py = b.pivot.y, pz = -b.pivot.z;
            m.translate(px, py, pz).rotateY((float) ang).translate(-px, -py, -pz);
        }

        private static void joint(Matrix4f m, Bone b, double ang) {
            float px = -b.pivot.x, py = b.pivot.y, pz = -b.pivot.z;
            m.translate(px, py, pz).rotateX((float) -ang).translate(-px, -py, -pz);
        }
    }
}
