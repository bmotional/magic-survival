package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;

import java.io.File;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 測試配裝（【草稿】）：/ms testkit &lt;首領&gt; [難度] [元素]
 * 先把玩家目前的資料與背包存一份快照，換上「打到這隻首領時大約會有的」天賦與 4 顆技能寶石，然後直接開副本。
 * 離開副本（勝利、失敗、中止、斷線重登）後自動還原快照，測試中拿到的獎勵不會留下。
 */
public final class TestKitService implements Listener {
    private final MagicSurvivalPlugin plugin;
    private final File dir;
    /** 正在使用測試配裝的玩家 → 是否已經進過副本。 */
    private final Map<UUID, Boolean> active = new HashMap<>();
    private final Map<UUID, Integer> outside = new HashMap<>();

    public TestKitService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.dir = new File(plugin.getDataFolder(), "testkit");
        Bukkit.getScheduler().runTaskTimer(plugin, this::watch, 100L, 100L);
    }

    public static int parseDifficulty(String s) {
        if (s == null) return -1;
        return switch (s.toLowerCase()) {
            case "0", "easy", "簡單" -> 0;
            case "1", "normal", "medium", "中等" -> 1;
            case "2", "hard", "困難" -> 2;
            case "3", "nightmare", "夢魘" -> 3;
            default -> -1;
        };
    }

    public static String parseElement(String s) {
        if (s == null) return null;
        return switch (s.toLowerCase()) {
            case "fire", "火" -> "fire";
            case "ice", "冰" -> "ice";
            case "lightning", "雷", "閃電" -> "lightning";
            case "earth", "土", "地" -> "earth";
            case "poison", "毒" -> "poison";
            case "summon", "召喚" -> "summon";
            default -> null;
        };
    }

    public boolean has(Player p) { return active.containsKey(p.getUniqueId()) || file(p.getUniqueId()).exists(); }

    private File file(UUID id) { return new File(dir, id + ".yml"); }

    /** 套用測試配裝並開副本。回傳錯誤訊息，null＝成功。 */
    public String start(Player p, String bossId, int diff, String element) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return "讀不到你的資料。";
        BossRegistry.Boss boss = BossRegistry.find(bossId);
        if (boss == null || !DungeonService.SUPPORTED.contains(boss.id())) return "找不到這隻首領：" + bossId;
        if (plugin.dungeon().isInside(p)) return "你已經在副本裡了。";
        if (has(p)) return "你身上已經是測試配裝了，先用 /ms testkit restore 還原。";
        // 1) 快照
        try {
            dir.mkdirs();
            YamlConfiguration c = new YamlConfiguration();
            d.save(c);
            c.set("testkit.inv", new ArrayList<>(java.util.Arrays.asList(p.getInventory().getContents())));
            c.set("testkit.boss", boss.id());
            c.save(file(p.getUniqueId()));
        } catch (Exception ex) {
            return "存快照失敗，沒有更動你的資料：" + ex.getMessage();
        }
        // 2) 配裝
        int idx = 0;
        for (int i = 0; i < BossRegistry.ALL.size(); i++) if (BossRegistry.ALL.get(i).id().equals(boss.id())) idx = i;
        String el = element != null ? element : (Elements.PLAYABLE.contains(d.element) ? d.element : "fire");
        d.element = el;
        d.curseLevel = 0;
        d.auras.clear();
        d.xpTotal = Math.min(PlayerData.XP_CAP, idx * (diff + 1) + diff);
        d.talents.clear();
        int left = d.xpTotal;
        boolean progress = true;
        while (left > 0 && progress) {
            progress = false;
            for (Talents.Def t : Talents.all()) {
                if (left <= 0) break;
                if (d.tl(t.id()) >= Talents.MAX_LEVEL || !Talents.unlocked(d, t.id())) continue;
                d.talents.put(t.id(), d.tl(t.id()) + 1);
                left--;
                progress = true;
            }
        }
        d.xpSpent = d.talentPointsUsed();
        int lv = Math.min(Skills.MAX_LEVEL, 1 + idx + 2 * diff);
        List<Skills.Def> picks = new ArrayList<>();
        for (Skills.Def s : Skills.all(el)) if (!s.has("aura") && picks.size() < 4) picks.add(s);
        d.skills.clear();
        java.util.Arrays.fill(d.slots, "");
        p.getInventory().clear();
        for (int i = 0; i < picks.size(); i++) {
            Skills.Def s = picks.get(i);
            int low = 0, mid = 0;
            for (int l = 2; l <= lv; l++) {
                if (Skills.upgradeTier(l).equals("low")) low += Skills.upgradeAmount(l);
                else mid += Skills.upgradeAmount(l);
            }
            ItemStack gem = Gems.create(s.id());
            Gems.Gem g = Gems.read(gem);
            Gems.write(gem, new Gems.Gem(g.uid(), s.id(), lv, new ArrayList<>(), low, mid, 0));
            p.getInventory().setItem(i, gem);
            d.skills.put(s.id(), lv);
            d.slots[i] = s.id();
        }
        MagicCircle.giveIfMissing(p);
        d.hp = d.maxHp();
        d.mana = d.maxMana();
        plugin.stats().sync(p, d);
        active.put(p.getUniqueId(), false);
        outside.remove(p.getUniqueId());
        p.sendMessage(Component.text("（測試配裝）元素 " + el + "、天賦 " + d.xpSpent + " 點、4 顆寶石 Lv " + lv
                + "。離開副本後自動還原。", NamedTextColor.AQUA));
        // 3) 開副本
        String err = plugin.dungeon().enter(List.of(p), null, boss.id(), diff);
        if (err != null) { restore(p); return err; }
        active.put(p.getUniqueId(), true);
        return null;
    }

    /** 還原快照。回傳 false＝沒有快照。 */
    public boolean restore(Player p) {
        File f = file(p.getUniqueId());
        active.remove(p.getUniqueId());
        outside.remove(p.getUniqueId());
        if (!f.exists()) return false;
        PlayerData d = plugin.data().get(p);
        if (d == null) return false;
        YamlConfiguration c = YamlConfiguration.loadConfiguration(f);
        d.load(c);
        List<?> inv = c.getList("testkit.inv");
        p.getInventory().clear();
        if (inv != null) {
            ItemStack[] arr = new ItemStack[p.getInventory().getSize()];
            for (int i = 0; i < inv.size() && i < arr.length; i++) if (inv.get(i) instanceof ItemStack it) arr[i] = it;
            p.getInventory().setContents(arr);
        }
        d.hp = d.maxHp();
        d.mana = d.maxMana();
        plugin.stats().sync(p, d);
        if (!f.delete()) f.deleteOnExit();
        p.sendMessage(Component.text("（測試配裝）已還原你原本的天賦、技能與背包。", NamedTextColor.AQUA));
        return true;
    }

    /** 每 5 秒檢查：已經不在副本（含結算小屋）連續兩次，就還原。 */
    private void watch() {
        for (UUID id : new ArrayList<>(active.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p == null) continue;
            if (plugin.dungeon().involved(p)) { outside.remove(id); continue; }
            int n = outside.merge(id, 1, Integer::sum);
            if (n >= 2) restore(p);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        if (!file(p.getUniqueId()).exists()) return;
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (p.isOnline() && !plugin.dungeon().involved(p)) restore(p);
        }, 40L);
    }

    /** 關服前：把還在線上的測試配裝都還原。 */
    public void shutdown() {
        for (UUID id : new ArrayList<>(active.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) restore(p);
        }
    }
}
