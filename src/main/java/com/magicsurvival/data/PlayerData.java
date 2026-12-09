package com.magicsurvival.data;

import org.bukkit.configuration.file.YamlConfiguration;

import java.util.ArrayList;
import java.util.LinkedHashSet;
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
    public int xpSpent = 0;
    public int stoneLow = 0;
    public int stoneMid = 0;
    public int stoneHigh = 0;
    public long gold = 0;
    public double hp;
    public double mana;
    /** 真實取得的首領首殺紀錄（用管理指令補記也會寫在這裡）。 */
    public final Set<String> bossKills = new LinkedHashSet<>();
    public int questsDone = 0;
    /** 圓球左緣離畫面中央的距離（遊戲介面像素）。-1＝使用設定檔預設值。 */
    public int hudX = -1;

    // 不存檔的執行期狀態
    public long lastCombatMs = 0;
    public boolean god = false;

    public PlayerData(UUID uuid) {
        this.uuid = uuid;
        this.hp = maxHp();
        this.mana = maxMana();
    }

    public double maxHp() { return 20.0; }
    public double maxMana() { return 100.0; }
    public double manaRegen() { return 1.0; }

    public int xpAvailable() { return xpTotal - xpSpent; }

    /**
     * 重選元素時退還已使用的成長資源。目前只有天賦點（修為已用歸零）；
     * 之後有技能等級與解鎖材料時，在這裡一併退還。
     */
    public void refundForElementReset() {
        xpSpent = 0;
    }

    public void markCombat() { lastCombatMs = System.currentTimeMillis(); }

    public void load(YamlConfiguration c) {
        name = c.getString("name", "");
        visited = c.getBoolean("visited", false);
        element = c.getString("element", "");
        xpTotal = c.getInt("xp.total", 0);
        xpSpent = c.getInt("xp.spent", 0);
        stoneLow = c.getInt("stones.low", 0);
        stoneMid = c.getInt("stones.mid", 0);
        stoneHigh = c.getInt("stones.high", 0);
        gold = c.getLong("gold", 0);
        hp = Math.min(maxHp(), c.getDouble("hp", maxHp()));
        mana = Math.min(maxMana(), c.getDouble("mana", maxMana()));
        if (hp <= 0) hp = maxHp();
        bossKills.clear();
        bossKills.addAll(c.getStringList("progress.boss-kills"));
        questsDone = c.getInt("progress.quests-done", 0);
        hudX = c.getInt("hud.x", -1);
    }

    public void save(YamlConfiguration c) {
        c.set("name", name);
        c.set("visited", visited);
        c.set("element", element);
        c.set("xp.total", xpTotal);
        c.set("xp.spent", xpSpent);
        c.set("stones.low", stoneLow);
        c.set("stones.mid", stoneMid);
        c.set("stones.high", stoneHigh);
        c.set("gold", gold);
        c.set("hp", hp);
        c.set("mana", mana);
        c.set("progress.boss-kills", new ArrayList<>(bossKills));
        c.set("progress.quests-done", questsDone);
        c.set("hud.x", hudX);
    }
}
