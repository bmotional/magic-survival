package com.magicsurvival.data;

import org.bukkit.configuration.file.YamlConfiguration;

import com.magicsurvival.core.Skills;
import com.magicsurvival.core.Talents;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** 玩家資料。存檔欄位依設計書【草稿】。 */
public class PlayerData {
    public static final int XP_CAP = 60;

    public final UUID uuid;
    public String name = "";
    public boolean visited = false;
    /** 空字串＝尚未選擇元素。測試版只有 "fire"。 */
    public String element = "";
    public int xpTotal = 0;
    /** 靈界狀態（死亡的瞬間就存檔，下線再上線會回到靈界）。 */
    public boolean spirit = false;
    /** 開啟中的光環：技能代號 → 寶石等級。倒地、死亡、靈界時暫停（auraSuspended）。 */
    public final java.util.Map<String, Integer> auras = new java.util.LinkedHashMap<>();
    public boolean auraSuspended = false;
    /** 詛咒：玩家在主城選的生效等級（0＝關閉）與關閉前的等級（方便一鍵重開）。 */
    /** 首領首殺：每隻首領每個難度只有第一次給 1 點修為。key＝首領代號:難度。bossXp＝累計從首殺得到的修為（詛咒上限用，不受花費、重置影響）。 */
    public final Set<String> bossClears = new LinkedHashSet<>();
    public int bossXp = 0;
    public int curseLevel = 0;
    public int curseLast = 1;
    /** 詛咒最高級數＝全部首領首殺數（22 隻 × 4 難度）。 */
    public static final int CURSE_MAX = 88;
    /** 稱號：原本 8 級的名字，攤到 60 級（每 7.5 級換一個），60 級以上都是「終焉」。 */
    public static final String[] CURSE_NAMES = {"（無）", "冥影", "蝕心", "噬魂", "厄夜", "冥河", "塔爾塔羅斯", "諸神黃昏", "終焉"};
    public static String curseName(int lv) {
        if (lv <= 0) return CURSE_NAMES[0];
        return CURSE_NAMES[Math.min(8, Math.max(1, (int) Math.ceil(lv / 7.5)))];
    }
    /**
     * 每級效果（12/12 決定）：把原本 8 級的總效果切成 60 份，61～88 級照同樣每級數值延伸。
     * 你對野外怪的輸出 ÷(1+0.8/60×級)、受到的傷害 +0.96/60×級、抗性每 3 級 −2 點、金幣 +2.8/60×級、魔法石 +3.6/60×級。
     */
    public static final double CURSE_OUT = 0.8 / 60, CURSE_TAKEN = 0.96 / 60, CURSE_RESIST = 0.40 / 60,
            CURSE_GOLD = 2.8 / 60, CURSE_STONE = 3.6 / 60;
    /** 高階魔法石要詛咒這個等級以上才會掉（原本 3 級，換算成新級數 23）。 */
    public static final int CURSE_HIGH_STONE = 23;
    /** 詛咒壓抗性只算到這一級，之後只加怪物強度與獎勵。 */
    public static final int CURSE_RESIST_STOP = 80;
    public static double curseResist(int lv) { return CURSE_RESIST * Math.min(lv, CURSE_RESIST_STOP); }
    /** 詛咒等級上限：每個首領首殺 +1 級（不含 NPC 任務）。 */
    public int curseCap() { return Math.min(CURSE_MAX, bossXp); }
    /** 實際生效的詛咒等級。 */
    public int curseSel() { return Math.max(0, Math.min(curseLevel, curseCap())); }
    /** 防具護甲換成的減傷（0~0.25），由 ArmorService 定時更新，不存檔。 */
    public double armorReduction = 0.0;
    /** 裝備詞綴加總（GearService 每 0.5 秒重算，不存檔）。百分比都用小數（0.15＝15%）。 */
    public double eqHp, eqMana, eqSpell, eqSummon, eqMove, eqFlat, eqCast, eqMregen, eqHregenPct, eqCdr;
    /** 傳奇腰帶的即時效果（GearService 重算，不存檔）。 */
    public double beltHp, beltHpPct, beltSpell, beltCdr, beltCdrCap, beltMove, beltTakenMult = 1.0, beltRootDr,
            beltHealMult = 1.0, beltGeneral, beltWildTaken = 1.0, beltLoot, beltBasicMult = 1.0;
    /** 首領戰暫時效果（尼德霍格的腐蝕）：受到治療倍率、最大生命扣減比例。不存檔，戰鬥結束歸零。 */
    public transient double bossHealMult = 1.0, bossHpCut = 0;
    public boolean beltNoHregen, beltBurn;
    /** 盾女之誓的減免、世界樹根帶正在生效的每秒回復、緩速時間倍率、赫爾墨斯二段跳冷卻（秒，0＝沒有）。 */
    public double beltShield, beltRootRegen, beltSlowMult = 1.0, beltJumpCd;
    /** 元素抗性上限（約頓之腰可提高到 80%）。 */
    public double resCapElem = 0.75;
    /** 手套、項鍊、腰帶（序列化後的物品，Base64；空字串＝沒穿）。 */
    public String gearGloves = "", gearNeck = "", gearBelt = "";
    /** 外觀開關：true＝身上看不到頭、胸、腿、鞋（效果照常）。 */
    public boolean hideArmor = false;
    public int spiritLeft = 0;
    public int spiritTotal = 0;
    public int xpSpent = 0;
    public int stoneLow = 0;
    public int stoneMid = 0;
    public int stoneHigh = 0;
    public long gold = 0;
    /** 主修元素的第一顆免費寶石是否已領。 */
    public boolean freeGemUsed = false;
    /** 地震光環：只在身邊有敵人時才震（預設開）。 */
    public boolean quakeNearbyOnly = true;
    /** 上次更換主修元素的時間（不存檔，重新登入就重算）。 */
    public long elementChangedMs = 0;
    /** 目前激活的傳送祭壇代號（空＝沒有）。每個玩家獨立。 */
    public String activeAltar = "";
    public double hp;
    public double mana;
    /** 真實取得的首領首殺紀錄（用管理指令補記也會寫在這裡）。 */
    public final Set<String> bossKills = new LinkedHashSet<>();
    public int questsDone = 0;
    /** 主城修為任務：任務代號 → 狀態（1 進行中、2 完成待回報、3 已回報）；questProg＝目前進度。 */
    public final Map<String, Integer> questState = new LinkedHashMap<>();
    public final Map<String, Integer> questProg = new LinkedHashMap<>();
    /** 開局 NPC 走訪：0＝還沒看過，1＝看完或跳過。 */
    public int tourDone = 0;
    /** 劇情副本：已通關的章節、已領過修為的章節、序章目前做到第幾步（0＝還沒開始）。 */
    public final Set<String> storyCleared = new LinkedHashSet<>();
    public final Set<String> storyXp = new LinkedHashSet<>();
    public int storyStep = 0;
    /** 已經出現過的情境提示（每種一生一次）。 */
    public final Set<String> hintsSeen = new LinkedHashSet<>();
    /** 圓球左緣離畫面中央的距離（遊戲介面像素）。-1＝使用設定檔預設值。 */
    public int hudX = -1;

    /** 技能等級（沒有＝未解鎖）。 */
    public final Map<String, Integer> skills = new LinkedHashMap<>();
    /** 4 個技能槽：上、右、下、左。空字串＝沒裝備。 */
    public final String[] slots = {"", "", "", ""};
    /** 天賦配點。 */
    public final Map<String, Integer> talents = new LinkedHashMap<>();

    // 不存檔的執行期狀態
    public long lastCombatMs = 0;
    public boolean god = false;
    /** 復活後短暫無敵（不存檔）。 */
    public long invulnUntilMs = 0;

    public PlayerData(UUID uuid) {
        this.uuid = uuid;
        this.hp = maxHp();
        this.mana = maxMana();
    }

    public int tl(String id) { return talents.getOrDefault(id, 0); }
    public int skillLevel(String id) { return skills.getOrDefault(id, 0); }

    public double maxHp() { return Math.max(1.0, (20.0 + 10.0 * tl("vitality") + eqHp + beltHp) * (1.0 - beltHpPct) * (1.0 - bossHpCut)); }
    /** 沒扣掉光環保留之前的最大魔力。 */
    public double totalMana() { return 100.0 + 50.0 * tl("mana_cap") + eqMana; }
    /** 光環保留的魔力比例（暫停時為 0）。 */
    public double reserveFrac() {
        if (auraSuspended) return 0.0;
        double r = 0;
        for (String id : auras.keySet()) r += com.magicsurvival.core.Auras.reserve(id);
        return Math.min(0.95, r);
    }
    /** 可使用的最大魔力＝總魔力扣掉光環保留。 */
    public double maxMana() { return totalMana() * (1.0 - reserveFrac()); }
    public double auraTakenMult() {
        if (auraSuspended) return 1.0;
        double m = 1.0;
        for (var e : auras.entrySet()) m *= 1.0 - com.magicsurvival.core.Auras.reduction(e.getKey(), e.getValue());
        return m;
    }
    /** 一般副本的祝福祭壇（只到這一場結束，不存檔）。 */
    public double blessSpell, blessMove, blessMregen, blessCdr, blessTaken;
    public void clearBless() { blessSpell = blessMove = blessMregen = blessCdr = blessTaken = 0; }
    public double manaRegen() { return (1.0 + 1.0 * tl("mana_regen") + eqMregen) * (1.0 + blessMregen); }
    /** 平 A 基礎傷害。 */
    public double baseAttack() { return 1.0 + 0.5 * tl("spell_mastery") + eqFlat; }
    public double elementMult() { return 1.0 + 0.25 * tl("element_boost"); }

    /** 元素增傷區：天賦元素強化只加給和主修元素相同的技能；法術傷害詞綴、焚身帶不分元素都吃；召喚物傷害只加給召喚技能。 */
    public double elementMultFor(String skillElement) {
        double v = skillElement != null && skillElement.equals(element) ? elementMult() : 1.0;
        v += eqSpell + beltSpell + blessSpell;
        if ("summon".equals(skillElement)) v += eqSummon;
        return v;
    }
    /** 通用增傷區（狂戰士之帶：生命低於 50% 時加成）。 */
    public double generalMult() { return 1.0 + (beltGeneral > 0 && hp < maxHp() * 0.5 ? beltGeneral : 0.0); }
    public double critChance() { return Math.min(1.0, 0.05 + 0.15 * tl("crit_rate")); }
    public double critMult() { return 1.5 + 0.50 * tl("crit_damage"); }
    /** 受傷乘區（有下限 0.2）。 */
    /** 受到傷害的總下限：最多減到只剩 15%。 */
    public static final double TAKEN_FLOOR = 0.15;
    /** 抗性：上限 75%，可被詛咒壓到負值（最低 −100%）。鍵：fire ice lightning poison physical。詞綴會寫進這裡（尚未實作）。 */
    public final java.util.Map<String, Double> resists = new java.util.HashMap<>();
    public double resist(String type) {
        double cap = "fire".equals(type) || "ice".equals(type) || "lightning".equals(type) ? resCapElem : 0.75;
        return Math.max(-1.0, Math.min(cap, resists.getOrDefault(type, 0.0)));
    }
    /** 抗性乘區：和減傷不同乘區，相乘計算。 */
    public double resistMult(String type) { return 1.0 - resist(type); }
    /** 野外怪的詛咒會壓低元素與毒抗性（物理不受影響）：先算裝備抗性（上限 75%），再扣詛咒點數，最低 −100%。 */
    public double resistMult(String type, double curseMinus) {
        if ("physical".equals(type)) curseMinus = 0;
        return 1.0 - Math.max(-1.0, resist(type) - curseMinus);
    }
    public double takenMult() { return Math.max(TAKEN_FLOOR, (1.0 - 0.05 * tl("guard")) * (1.0 - armorReduction) * auraTakenMult() * (1.0 - beltRootDr) * beltTakenMult * (1.0 - blessTaken)); }
    public double cooldownMult() { return 1.0 - Math.min(beltCdrCap > 0 ? beltCdrCap : 0.6, 0.10 * tl("cooldown") + eqCdr + beltCdr + blessCdr); }
    /** 施放速度倍率（裝備、天賦、輔助寶石之後會加進來）。 */
    public double castSpeed() { return 1.0 + com.magicsurvival.core.Auras.castBonus(this) + eqCast; }
    public double manaCostMult() { return Math.max(0.4, 1.0 - 0.10 * tl("mana_save")); }
    public double rangeBonus() { return Math.min(6.0, 1.0 * tl("range")); }
    public double moveSpeedBonus() { return 0.08 * tl("move_speed") + eqMove + beltMove + blessMove; }

    public int xpAvailable() { return xpTotal - talentPointsUsed(); }

    public int talentPointsUsed() {
        int n = 0;
        for (int v : talents.values()) n += v;
        return n;
    }

    /** 魔法石餘額讀寫（tier：low、mid、high）。 */
    public int stones(String tier) {
        return switch (tier) {
            case "low" -> stoneLow;
            case "mid" -> stoneMid;
            default -> stoneHigh;
        };
    }

    public void addStones(String tier, int n) {
        switch (tier) {
            case "low" -> stoneLow += n;
            case "mid" -> stoneMid += n;
            default -> stoneHigh += n;
        }
    }

    public static String tierName(String tier) {
        return switch (tier) {
            case "low" -> "初階魔法石";
            case "mid" -> "中階魔法石";
            default -> "高階魔法石";
        };
    }

    /** 技能全部退還成魔法石，並卸下技能槽。 */
    public void refundSkills() {
        for (Map.Entry<String, Integer> e : skills.entrySet()) {
            Skills.Def def = Skills.get(e.getKey());
            if (def == null || e.getValue() <= 0) continue;
            addStones(def.unlockTier(), def.unlockAmount());
            for (int lv = 2; lv <= e.getValue(); lv++) {
                addStones(Skills.upgradeTier(lv), Skills.upgradeAmount(lv));
            }
        }
        skills.clear();
        java.util.Arrays.fill(slots, "");
    }

    /** 重選元素時退還已使用的成長資源：天賦點歸零、技能退還成魔法石。 */
    public void refundForElementReset() {
        talents.clear();
        xpSpent = 0;
        refundSkills();
    }

    public void markCombat() { lastCombatMs = System.currentTimeMillis(); }

    public void load(YamlConfiguration c) {
        name = c.getString("name", "");
        visited = c.getBoolean("visited", false);
        element = c.getString("element", "");
        xpTotal = c.getInt("xp.total", 0);
        spirit = c.getBoolean("spirit.on", false);
        spiritLeft = c.getInt("spirit.left", 0);
        spiritTotal = c.getInt("spirit.total", 0);
        bossClears.clear();
        bossClears.addAll(c.getStringList("progress.boss-clears"));
        bossXp = c.getInt("progress.boss-xp", 0);
        curseLevel = c.getInt("curse.level", 0);
        curseLast = Math.max(1, c.getInt("curse.last", 1));
        if (c.getInt("curse.ver", 1) < 2) {      // 舊制 8 級 → 新制：同樣的效果約是 7.5 倍級數
            curseLevel = (int) Math.round(curseLevel * 7.5);
            curseLast = Math.max(1, (int) Math.round(curseLast * 7.5));
        }
        auras.clear();
        for (String s : c.getStringList("aura.on")) {
            String[] a = s.split(":");
            if (a.length == 2) { try { auras.put(a[0], Integer.parseInt(a[1])); } catch (NumberFormatException ignored) { } }
        }
        xpSpent = c.getInt("xp.spent", 0);
        stoneLow = c.getInt("stones.low", 0);
        stoneMid = c.getInt("stones.mid", 0);
        stoneHigh = c.getInt("stones.high", 0);
        gold = c.getLong("gold", 0);
        freeGemUsed = c.getBoolean("gem.freeUsed", false);
        quakeNearbyOnly = c.getBoolean("gem.quakeNearbyOnly", true);
        activeAltar = c.getString("altar.active", "");
        // 天賦還沒讀進來，這裡不能用 maxHp()／maxMana() 去夾，否則血量會被夾成基礎值 20
        hp = c.getDouble("hp", 1e9);
        mana = c.getDouble("mana", 1e9);
        bossKills.clear();
        bossKills.addAll(c.getStringList("progress.boss-kills"));
        questsDone = c.getInt("progress.quests-done", 0);
        questState.clear();
        questProg.clear();
        if (c.isConfigurationSection("quests")) {
            for (String q : c.getConfigurationSection("quests").getKeys(false)) {
                questState.put(q, c.getInt("quests." + q + ".state", 0));
                questProg.put(q, c.getInt("quests." + q + ".prog", 0));
            }
        }
        tourDone = c.getInt("tour.done", 0);
        storyCleared.clear();
        storyCleared.addAll(c.getStringList("story.cleared"));
        storyXp.clear();
        storyXp.addAll(c.getStringList("story.xp"));
        storyStep = c.getInt("story.step", 0);
        // 序章上線前就選好主修的老玩家：視為已通過序章，補 1 點修為（只做一次）
        int storyVer = c.getInt("story.ver", 0);
        if (storyVer < 1 && !element.isEmpty()) {
            storyCleared.add("0");
            if (storyXp.add("0")) xpTotal += 1;
        }
        // 2026-12-13 教學改叫序章（id "0"），世界之樹的劇情從第一章（id "1"）開始：舊紀錄的 "1" 其實是序章
        if (storyVer >= 1 && storyVer < 2) {
            if (storyCleared.remove("1")) storyCleared.add("0");
            if (storyXp.remove("1")) storyXp.add("0");
        }
        hintsSeen.clear();
        hintsSeen.addAll(c.getStringList("hints.seen"));
        hudX = c.getInt("hud.x", -1);
        gearGloves = c.getString("gear.gloves", "");
        gearNeck = c.getString("gear.neck", "");
        gearBelt = c.getString("gear.belt", "");
        hideArmor = c.getBoolean("gear.hide-armor", false);
        skills.clear();
        if (c.isConfigurationSection("skills")) {
            for (String k : c.getConfigurationSection("skills").getKeys(false)) skills.put(k, c.getInt("skills." + k));
        }
        List<String> sl = c.getStringList("skill-slots");
        for (int i = 0; i < 4; i++) slots[i] = i < sl.size() ? sl.get(i) : "";
        talents.clear();
        if (c.isConfigurationSection("talents")) {
            for (String k : c.getConfigurationSection("talents").getKeys(false)) talents.put(k, c.getInt("talents." + k));
        }
        xpSpent = talentPointsUsed();
        if (hp <= 0) hp = maxHp();
        hp = Math.min(maxHp(), hp);
        mana = Math.min(maxMana(), mana);
    }

    public void save(YamlConfiguration c) {
        c.set("name", name);
        c.set("visited", visited);
        c.set("element", element);
        c.set("xp.total", xpTotal);
        c.set("spirit.on", spirit);
        c.set("spirit.left", spiritLeft);
        c.set("spirit.total", spiritTotal);
        c.set("progress.boss-clears", new ArrayList<>(bossClears));
        c.set("progress.boss-xp", bossXp);
        c.set("curse.level", curseLevel);
        c.set("curse.ver", 2);
        c.set("curse.last", curseLast);
        java.util.List<String> al = new java.util.ArrayList<>();
        for (var e : auras.entrySet()) al.add(e.getKey() + ":" + e.getValue());
        c.set("aura.on", al);
        c.set("xp.spent", xpSpent);
        c.set("stones.low", stoneLow);
        c.set("stones.mid", stoneMid);
        c.set("stones.high", stoneHigh);
        c.set("gold", gold);
        c.set("gem.freeUsed", freeGemUsed);
        c.set("gem.quakeNearbyOnly", quakeNearbyOnly);
        c.set("altar.active", activeAltar);
        c.set("hp", hp);
        c.set("mana", mana);
        c.set("progress.boss-kills", new ArrayList<>(bossKills));
        c.set("progress.quests-done", questsDone);
        c.set("quests", null);
        for (Map.Entry<String, Integer> e : questState.entrySet()) {
            c.set("quests." + e.getKey() + ".state", e.getValue());
            c.set("quests." + e.getKey() + ".prog", questProg.getOrDefault(e.getKey(), 0));
        }
        c.set("tour.done", tourDone);
        c.set("story.ver", 2);
        c.set("story.cleared", new ArrayList<>(storyCleared));
        c.set("story.xp", new ArrayList<>(storyXp));
        c.set("story.step", storyStep);
        c.set("hints.seen", new ArrayList<>(hintsSeen));
        c.set("hud.x", hudX);
        c.set("gear.gloves", gearGloves);
        c.set("gear.neck", gearNeck);
        c.set("gear.belt", gearBelt);
        c.set("gear.hide-armor", hideArmor);
        c.set("skills", null);
        for (Map.Entry<String, Integer> e : skills.entrySet()) c.set("skills." + e.getKey(), e.getValue());
        c.set("skill-slots", java.util.Arrays.asList(slots));
        c.set("talents", null);
        for (Map.Entry<String, Integer> e : talents.entrySet()) c.set("talents." + e.getKey(), e.getValue());
    }
}
