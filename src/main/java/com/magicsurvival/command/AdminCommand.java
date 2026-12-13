package com.magicsurvival.command;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.BossRegistry;
import com.magicsurvival.core.MagicCircle;
import com.magicsurvival.data.PlayerData;
import com.magicsurvival.ui.ElementMenu;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.command.TabCompleter;
import org.bukkit.Location;
import org.bukkit.entity.Player;

import java.util.ArrayList;
import java.util.List;

/** /ms（管理）、/element（選元素）、/circle（重領魔法陣）。 */
public class AdminCommand implements CommandExecutor, TabCompleter {
    private static final List<String> SUBS = List.of("armor", "craftstone", "bossdebug", "bossoffset", "curse", "bossxp", 
            "help", "info", "heal", "god", "element", "xp", "stone", "resetall", "setcity", "tpcity", "circle",
            "progress", "boss", "hud", "reselect", "dummy", "wildstat", "mob", "mobclear", "die", "spirit", "rescue", "chances", "fakeally", "cd", "unlock", "dungeon", "testkit", "report", "fort",
            "gold", "gem", "gemlv", "gemadd", "cheat", "buildcity", "wild", "ruin", "backup", "pregen", "zone", "landmark", "wonder", "story");

    private final MagicSurvivalPlugin plugin;

    public AdminCommand(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    @Override
    public boolean onCommand(CommandSender s, Command cmd, String label, String[] a) {
        String name = cmd.getName().toLowerCase();
        if (name.equals("element")) return element(s);
        if (name.equals("journal")) {
            if (!(s instanceof Player jp)) return true;
            if (plugin.guide().hasJournal(jp)) plugin.guide().openJournal(jp);
            else {
                plugin.guide().giveJournal(jp);
                msg(s, "已補發旅者日誌。", NamedTextColor.GREEN);
            }
            return true;
        }
        if (name.equals("circle")) return circle(s);
        if (name.equals("hud")) return hud(s, a);
        if (name.equals("items")) {
            if (s instanceof Player p && (p.getGameMode() == org.bukkit.GameMode.CREATIVE || p.isOp())) plugin.menus().openItems(p);
            else msg(s, "只有創造模式（或管理員）能用這個指令。", NamedTextColor.RED);
            return true;
        }
        if (name.equals("leave")) {
            if (s instanceof Player p && !plugin.story().leaveCommand(p) && !plugin.dungeon().leave(p))
                msg(s, "你現在不在結算小屋或序章裡。", NamedTextColor.YELLOW);
            return true;
        }
        if (name.equals("wild")) {
            if (s instanceof Player p) plugin.city().goWild(p);
            return true;
        }
        if (name.equals("progress")) {
            if (s instanceof Player p && plugin.data().get(p) != null) showProgress(s, p);
            return true;
        }
        if (!s.hasPermission("magicsurvival.admin")) {
            msg(s, "你沒有權限。", NamedTextColor.RED);
            return true;
        }
        if (a.length == 0 || a[0].equalsIgnoreCase("help")) {
            help(s);
            return true;
        }
        switch (a[0].toLowerCase()) {
            case "info" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                PlayerData d = plugin.data().get(t);
                msg(s, t.getName() + "：元素=" + (d.element.isEmpty() ? "無" : d.element)
                        + " 生命=" + (int) d.hp + "/" + (int) d.maxHp()
                        + " 魔力=" + (int) d.mana + "/" + (int) d.maxMana()
                        + " 修為=" + d.xpAvailable() + "（累計" + d.xpTotal + "/" + PlayerData.XP_CAP + "）"
                        + " 魔法石=" + d.stoneLow + "/" + d.stoneMid + "/" + d.stoneHigh
                        + " 金幣=" + d.gold, NamedTextColor.GRAY);
            }
            case "heal" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                plugin.stats().fill(t);
                msg(s, "已補滿 " + t.getName() + " 的生命與魔力。", NamedTextColor.GREEN);
            }
            case "god" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                PlayerData d = plugin.data().get(t);
                d.god = !d.god;
                msg(s, t.getName() + " 無敵模式：" + (d.god ? "開" : "關"), NamedTextColor.GREEN);
            }
            case "element" -> {
                if (a.length < 2) {
                    msg(s, "用法：/ms element <fire|ice|lightning|earth|none> [玩家]", NamedTextColor.RED);
                    return true;
                }
                Player t = target(s, a, 2);
                if (t == null) return true;
                PlayerData d = plugin.data().get(t);
                String want = a[1].equalsIgnoreCase("none") ? "" : a[1].toLowerCase();
                if (!want.isEmpty() && !com.magicsurvival.core.Elements.PLAYABLE.contains(want)) {
                    msg(s, "目前可用的元素：fire、ice、lightning、earth、none", NamedTextColor.RED);
                    return true;
                }
                d.element = want;
                plugin.sidebar().update(t);
                msg(s, t.getName() + " 的元素設為 " + (d.element.isEmpty() ? "無" : d.element), NamedTextColor.GREEN);
            }
            case "xp" -> {
                Integer n = number(s, a, 1, "用法：/ms xp <數量> [玩家]（負數＝扣除）");
                if (n == null) return true;
                Player t = target(s, a, 2);
                if (t == null) return true;
                PlayerData d = plugin.data().get(t);
                d.xpTotal = Math.max(d.xpSpent, Math.min(PlayerData.XP_CAP, d.xpTotal + n));
                msg(s, t.getName() + " 修為累計 " + d.xpTotal + "/" + PlayerData.XP_CAP
                        + "，可用 " + d.xpAvailable(), NamedTextColor.GREEN);
            }
            case "stone" -> {
                if (a.length < 3) {
                    msg(s, "用法：/ms stone <low|mid|high> <數量> [玩家]", NamedTextColor.RED);
                    return true;
                }
                Integer n = number(s, a, 2, "用法：/ms stone <low|mid|high> <數量> [玩家]");
                if (n == null) return true;
                Player t = target(s, a, 3);
                if (t == null) return true;
                PlayerData d = plugin.data().get(t);
                switch (a[1].toLowerCase()) {
                    case "low" -> d.stoneLow = Math.max(0, d.stoneLow + n);
                    case "mid" -> d.stoneMid = Math.max(0, d.stoneMid + n);
                    case "high" -> d.stoneHigh = Math.max(0, d.stoneHigh + n);
                    default -> {
                        msg(s, "階級請用 low、mid 或 high。", NamedTextColor.RED);
                        return true;
                    }
                }
                msg(s, t.getName() + " 魔法石：" + d.stoneLow + "/" + d.stoneMid + "/" + d.stoneHigh,
                        NamedTextColor.GREEN);
            }
            case "resetall" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                PlayerData d = plugin.data().get(t);
                d.element = "";
                d.xpTotal = 0;
                d.xpSpent = 0;
                d.stoneLow = 0;
                d.stoneMid = 0;
                d.stoneHigh = 0;
                d.gold = 0;
                plugin.stats().fill(t);
                plugin.city().teleportToCity(t);
                msg(s, "已重置 " + t.getName() + " 的所有資料。", NamedTextColor.GREEN);
            }
            case "progress" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                showProgress(s, t);
            }
            case "boss" -> {
                if (a.length >= 2 && (a[1].equalsIgnoreCase("all") || a[1].equalsIgnoreCase("none"))) {
                    Player t = target(s, a, 2);
                    if (t == null) return true;
                    PlayerData d = plugin.data().get(t);
                    if (a[1].equalsIgnoreCase("all")) for (BossRegistry.Boss b : BossRegistry.ALL) d.bossKills.add(b.id());
                    else d.bossKills.clear();
                    msg(s, t.getName() + " 的首領首殺：" + d.bossKills.size() + " 隻。", NamedTextColor.GREEN);
                    return true;
                }
                if (a.length < 3) {
                    msg(s, "用法：/ms boss <add|remove> <首領代號> [玩家]；/ms boss all（全部首殺）；/ms boss none（清空）", NamedTextColor.RED);
                    return true;
                }
                BossRegistry.Boss b = BossRegistry.find(a[2]);
                if (b == null) {
                    msg(s, "找不到首領代號 " + a[2] + "（用 /ms progress 看代號清單）", NamedTextColor.RED);
                    return true;
                }
                Player t = target(s, a, 3);
                if (t == null) return true;
                PlayerData d = plugin.data().get(t);
                if (a[1].equalsIgnoreCase("add")) {
                    d.bossKills.add(b.id());
                } else if (a[1].equalsIgnoreCase("remove")) {
                    d.bossKills.remove(b.id());
                } else {
                    msg(s, "請用 add 或 remove。", NamedTextColor.RED);
                    return true;
                }
                msg(s, t.getName() + " 首殺紀錄：" + d.bossKills.size() + "/" + BossRegistry.ALL.size(),
                        NamedTextColor.GREEN);
            }
            case "reselect" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                PlayerData d = plugin.data().get(t);
                plugin.city().cancelCast(t, null);
                d.element = "";
                d.refundForElementReset();
                plugin.stats().fill(t);
                plugin.city().teleportToCity(t);
                plugin.sidebar().update(t);
                plugin.getServer().getScheduler().runTaskLater(plugin, () -> {
                    PlayerData now = plugin.data().get(t);
                    if (t.isOnline() && now != null && now.element.isEmpty()) ElementMenu.open(plugin, t);
                }, 10L);
                msg(s, t.getName() + " 已回到未選擇元素的狀態，送回主城並重新開啟選擇介面。", NamedTextColor.GREEN);
            }
            case "story" -> {
                String sub = a.length > 1 ? a[1].toLowerCase() : "";
                var st = plugin.story();
                switch (sub) {
                    case "pass" -> {
                        Player t = target(s, a, 2);
                        if (t == null) return true;
                        String ch = a.length > 3 ? a[3] : "0";
                        st.pass(t, ch);
                        msg(s, t.getName() + " 已記錄通過" + ("0".equals(ch) ? "序章" : "第 " + ch + " 章（只記錄通關，不給修為）") + "。", NamedTextColor.GREEN);
                    }
                    case "reset" -> {
                        Player t = target(s, a, 2);
                        if (t == null) return true;
                        if (st.trying(t)) {
                            msg(s, t.getName() + " 正在試玩，先用 /ms story try exit 結束。", NamedTextColor.RED);
                            return true;
                        }
                        st.reset(t);
                        msg(s, t.getName() + " 的序章已重置（修為不會再給一次），並送到主城傳送門前。", NamedTextColor.GREEN);
                    }
                    case "step" -> {
                        if (!(s instanceof Player p)) return true;
                        Integer n = number(s, a, 2, "/ms story step <1-12>");
                        if (n == null) return true;
                        if (!st.jump(p, n)) msg(s, "你要先在序章裡，步驟是 1 到 12。", NamedTextColor.RED);
                    }
                    case "tree" -> {
                        if (!(s instanceof Player p)) return true;
                        if (st.inRun(p)) {
                            msg(s, "你在序章裡，先離開再去。", NamedTextColor.RED);
                            return true;
                        }
                        plugin.worldTree().teleport(p);
                    }
                    case "enter" -> {
                        if (!(s instanceof Player p)) return true;
                        if (st.inRun(p)) {
                            msg(s, "你已經在序章裡了。", NamedTextColor.YELLOW);
                        } else if (!st.safeStart(p) && !st.inRun(p)) {
                            msg(s, "沒能開始序章（倒地、靈界中不行；有錯誤的話已寫進後台紀錄）。", NamedTextColor.RED);
                        }
                    }
                    case "try" -> {
                        if (!(s instanceof Player p)) return true;
                        if (a.length > 2 && a[2].equalsIgnoreCase("exit")) {
                            if (!st.exitTry(p)) msg(s, "你現在沒有在試玩。", NamedTextColor.YELLOW);
                        } else if (st.trying(p)) {
                            msg(s, "你已經在試玩了。要結束請用 /ms story try exit。", NamedTextColor.YELLOW);
                        } else if (!st.beginTry(p)) {
                            msg(s, "現在不能開始試玩（倒地、靈界或副本中不行）。", NamedTextColor.RED);
                        }
                    }
                    default -> {
                        Player t = target(s, a, 1);
                        if (t == null) return true;
                        PlayerData d = plugin.data().get(t);
                        msg(s, t.getName() + "　序章：" + (d.storyCleared.contains("0") ? "已通過" : "未通過")
                                + "　目前步驟 " + d.storyStep + (st.inRun(t) ? "（在副本裡）" : "") + (st.trying(t) ? "　試玩中" : "")
                                + "　已通過的章節 " + d.storyCleared + "（0＝序章）　已給修為的章節 " + d.storyXp, NamedTextColor.YELLOW);
                    }
                }
            }
            case "dummy" -> {
                if (!(s instanceof Player p)) {
                    msg(s, "只有玩家能用。", NamedTextColor.RED);
                    return true;
                }
                // /ms dummy [元素] [生命]；元素可寫 fire ice wind rock lightning poison，不寫就是無元素
                double hp = 500;
                String el = "none";
                int ai = 1;
                if (a.length > 1 && com.magicsurvival.core.DummyService.kinds().contains(a[1].toLowerCase())) {
                    el = a[1].toLowerCase();
                    ai = 2;
                }
                if (a.length > ai) {
                    try { hp = Double.parseDouble(a[ai]); } catch (NumberFormatException ignored) { }
                }
                plugin.dummies().spawn(p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(5)), el, hp);
                msg(s, "已在前方 5 格生成訓練假人（" + com.magicsurvival.core.DummyService.label(el) + "，生命 " + (int) hp + "，不會動）。", NamedTextColor.GREEN);
            }
            case "mob" -> {
                if (!(s instanceof Player p)) return true;
                if (a.length < 2 || com.magicsurvival.core.WildService.get(a[1]) == null) {
                    msg(s, "用法：/ms mob <" + String.join("|", com.magicsurvival.core.WildService.ids()) + "> [距離倍率 1~3]", NamedTextColor.YELLOW);
                    return true;
                }
                double f = 1.0;
                if (a.length > 2) { try { f = Math.max(1, Math.min(3, Double.parseDouble(a[2]))); } catch (NumberFormatException ex) { } }
                Location at = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(6));
                at.setY(p.getLocation().getY() + 1);
                plugin.wild().spawn(com.magicsurvival.core.WildService.get(a[1]), at, f);
                msg(s, "已生成 " + com.magicsurvival.core.WildService.get(a[1]).name() + "。", NamedTextColor.GREEN);
            }
            case "wildstat" -> {
                double dist = 100;
                if (a.length > 1) { try { dist = Math.max(0, Double.parseDouble(a[1])); } catch (NumberFormatException ex) { } }
                for (String line : plugin.wild().report(dist)) msg(s, line, NamedTextColor.AQUA);
            }
            case "mobclear" -> msg(s, "已清除 " + plugin.wild().clearAll() + " 隻野外魔物。", NamedTextColor.GREEN);
            case "die" -> {
                if (!(s instanceof Player p)) return true;
                String er = plugin.death().adminDown(p);
                if (er != null) msg(s, er, NamedTextColor.YELLOW);
            }
            case "spirit" -> {
                if (!(s instanceof Player p) || a.length < 2) { msg(s, "用法：/ms spirit <剩餘擊殺數>（在靈界時改剩餘數，0＝直接完成）", NamedTextColor.YELLOW); return true; }
                int n;
                try { n = Integer.parseInt(a[1]); } catch (NumberFormatException ex) { msg(s, "請輸入數字。", NamedTextColor.RED); return true; }
                String er = plugin.death().adminSetLeft(p, n);
                if (er != null) msg(s, er, NamedTextColor.YELLOW);
            }
            case "rescue" -> {
                if (!(s instanceof Player p)) return true;
                String er = plugin.death().adminRescueSelf(p);
                if (er != null) msg(s, er, NamedTextColor.YELLOW);
            }
            case "chances" -> {
                if (!(s instanceof Player p) || a.length < 2) { msg(s, "用法：/ms chances <數字>（副本內設定自己的剩餘死亡機會）", NamedTextColor.YELLOW); return true; }
                int n;
                try { n = Integer.parseInt(a[1]); } catch (NumberFormatException ex) { msg(s, "請輸入數字。", NamedTextColor.RED); return true; }
                if (!plugin.dungeon().setChances(p, n)) msg(s, "你不在副本內。", NamedTextColor.YELLOW);
            }
            case "fakeally" -> {
                int n = 0;
                if (a.length > 1) { try { n = Integer.parseInt(a[1]); } catch (NumberFormatException ex) { msg(s, "請輸入 0~5。", NamedTextColor.RED); return true; } }
                plugin.dungeon().setTestExtra(n);
                msg(s, "下一場副本首領生命按多 " + plugin.dungeon().testExtra() + " 位隊友計算（0＝關閉）。", NamedTextColor.GREEN);
            }
            case "dungeon" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("stop")) {
                    String er = plugin.dungeon().abort();
                    msg(s, er == null ? "已強制結束副本。" : er, er == null ? NamedTextColor.GREEN : NamedTextColor.YELLOW);
                    return true;
                }
                java.util.List<Player> party = new java.util.ArrayList<>();
                if (a.length > 1 && a[1].equalsIgnoreCase("all")) party.addAll(plugin.getServer().getOnlinePlayers());
                else if (s instanceof Player p) party.add(p);
                String bossArg = a.length > 2 ? a[2] : (a.length > 1 && !a[1].equalsIgnoreCase("all") ? a[1] : "troll");
                boolean all = a.length > 1 && a[1].equalsIgnoreCase("all");
                int dIdx = all ? 3 : 2;
                int diff = a.length > dIdx ? com.magicsurvival.core.TestKitService.parseDifficulty(a[dIdx]) : 0;
                if (diff < 0) { msg(s, "難度請填 簡單／中等／困難／夢魘（或 0～3）。", NamedTextColor.RED); return true; }
                String err = plugin.dungeon().enter(party, null, bossArg, diff);
                msg(s, err == null ? "副本開始（" + party.size() + " 人，" + com.magicsurvival.core.DungeonService.DIFF_NAME[diff] + "）。" : err, err == null ? NamedTextColor.GREEN : NamedTextColor.RED);
            }
            case "testkit" -> {
                if (!(s instanceof Player p)) { msg(s, "只有玩家能用。", NamedTextColor.RED); return true; }
                if (a.length > 1 && a[1].equalsIgnoreCase("restore")) {
                    msg(s, plugin.testKit().restore(p) ? "已還原。" : "你沒有測試配裝的快照。", NamedTextColor.YELLOW);
                    return true;
                }
                if (a.length < 2) { msg(s, "用法：/ms testkit <首領代號> [簡單|中等|困難|夢魘] [fire|ice|lightning|earth]，或 /ms testkit restore", NamedTextColor.YELLOW); return true; }
                int diff = a.length > 2 ? com.magicsurvival.core.TestKitService.parseDifficulty(a[2]) : 1;
                if (diff < 0) { msg(s, "難度請填 簡單／中等／困難／夢魘（或 0～3）。", NamedTextColor.RED); return true; }
                String el = a.length > 3 ? com.magicsurvival.core.TestKitService.parseElement(a[3]) : null;
                if (a.length > 3 && el == null) { msg(s, "元素請填 fire、ice、lightning 或 earth。", NamedTextColor.RED); return true; }
                String err = plugin.testKit().start(p, a[1].toLowerCase(), diff, el);
                if (err != null) msg(s, err, NamedTextColor.RED);
            }
            case "report" -> {
                java.io.File f = new java.io.File(plugin.getDataFolder(), "reports.log");
                if (!f.exists()) { msg(s, "還沒有戰後報告。", NamedTextColor.YELLOW); return true; }
                try {
                    java.util.List<String> lines = java.nio.file.Files.readAllLines(f.toPath());
                    int from = lines.size() - 1;
                    while (from > 0 && !lines.get(from).contains("戰後報告：")) from--;
                    for (int i = Math.max(0, from); i < lines.size(); i++) msg(s, lines.get(i), NamedTextColor.GRAY);
                } catch (java.io.IOException ex) { msg(s, "讀不到報告：" + ex.getMessage(), NamedTextColor.RED); }
            }
            case "backup" -> {
                String sub = a.length > 1 ? a[1].toLowerCase() : "status";
                if (sub.equals("now")) {
                    boolean ok = plugin.backup().run(s);
                    msg(s, ok ? "開始備份（世界存檔＋外掛資料），完成會公告。" : "上一次備份還在進行中。", ok ? NamedTextColor.YELLOW : NamedTextColor.RED);
                } else {
                    for (String line : plugin.backup().status()) msg(s, line, NamedTextColor.YELLOW);
                    msg(s, "/ms backup now：立刻備份一次", NamedTextColor.GRAY);
                }
                return true;
            }
            case "zone" -> {
                if (a.length > 1 && a[1].equalsIgnoreCase("stats")) {
                    int rad = 4000;
                    if (a.length > 2) try { rad = Math.max(500, Math.min(20000, Integer.parseInt(a[2]))); } catch (NumberFormatException ignored) { }
                    for (String line : plugin.zones().survey(rad)) msg(s, line, NamedTextColor.YELLOW);
                    return true;
                }
                if (!(s instanceof Player p)) { msg(s, "只能在遊戲裡使用。", NamedTextColor.RED); return true; }
                msg(s, plugin.zones().describe(p.getLocation()), NamedTextColor.YELLOW);
                msg(s, "/ms zone stats [半徑]：統計出生點周圍生態域佔比", NamedTextColor.GRAY);
                return true;
            }
            case "landmark", "wonder" -> {
                // /ms landmark <temple|outpost|lab|camp> [元素]、/ms wonder <island|cave|crater> [元素]、list、reset
                String sub = a.length > 1 ? a[1].toLowerCase() : "list";
                var ls = plugin.landmarks();
                switch (sub) {
                    case "list" -> {
                        var l = ls.list();
                        if (l.isEmpty()) msg(s, "還沒有地標或奇觀。", NamedTextColor.YELLOW);
                        for (String line : l) msg(s, line, NamedTextColor.YELLOW);
                    }
                    case "reset" -> {
                        if (s instanceof Player p) msg(s, ls.resetPlayer(p), NamedTextColor.YELLOW);
                    }
                    default -> {
                        if (!(s instanceof Player p)) { msg(s, "只能在遊戲裡使用。", NamedTextColor.RED); return true; }
                        String el = a.length > 2 ? a[2].toLowerCase() : null;
                        if ("none".equals(el)) el = "";
                        msg(s, ls.createHere(p.getLocation(), sub, el), NamedTextColor.YELLOW);
                    }
                }
                return true;
            }
            case "pregen" -> {
                String sub = a.length > 1 ? a[1].toLowerCase() : "status";
                switch (sub) {
                    case "start" -> msg(s, plugin.pregen().begin(false), NamedTextColor.YELLOW);
                    case "restart" -> msg(s, plugin.pregen().begin(true), NamedTextColor.YELLOW);
                    case "pause" -> msg(s, plugin.pregen().pause(true), NamedTextColor.YELLOW);
                    case "resume" -> msg(s, plugin.pregen().pause(false), NamedTextColor.YELLOW);
                    default -> {
                        for (String line : plugin.pregen().status()) msg(s, line, NamedTextColor.YELLOW);
                        msg(s, "/ms pregen start｜restart｜pause｜resume", NamedTextColor.GRAY);
                    }
                }
                return true;
            }
            case "fort" -> {
                String sub = a.length > 1 ? a[1].toLowerCase() : "place";   // place [troll|minotaur]
                if (sub.equals("list")) {
                    var l = plugin.fort().list();
                    msg(s, l.isEmpty() ? "沒有要塞。" : String.join("、", l), NamedTextColor.YELLOW);
                } else if (sub.equals("scan")) {
                    double r = 2000;
                    try { if (a.length > 2) r = Double.parseDouble(a[2]); } catch (NumberFormatException ex) { msg(s, "半徑要是數字。", NamedTextColor.RED); return true; }
                    int n = plugin.fort().scan(r);
                    msg(s, n < 0 ? "野外世界沒有開啟要塞生成。" : "已排入 " + n + " 格檢查（只看已生成的地形），稍後用 /ms fort stats 看結果。", NamedTextColor.YELLOW);
                } else if (sub.equals("stats")) {
                    for (String line : plugin.fort().stats()) msg(s, line, NamedTextColor.YELLOW);
                } else if (sub.equals("remove") && a.length > 2) {
                    msg(s, plugin.fort().remove(a[2]) ? "已移除（木屋保留為一般建築）。" : "找不到這個要塞代號。", NamedTextColor.YELLOW);
                } else if (s instanceof Player p) {
                    Location at = p.getLocation().add(p.getLocation().getDirection().setY(0).normalize().multiply(7));
                    String bossArg = a.length > 2 ? a[2] : (a.length > 1 && !a[1].equalsIgnoreCase("place") ? a[1] : "troll");
                    String id = plugin.fort().place(at, bossArg);
                    msg(s, "已在前方放置" + (com.magicsurvival.core.BossRegistry.find(bossArg) != null && com.magicsurvival.core.DungeonService.SUPPORTED.contains(bossArg.toLowerCase()) ? com.magicsurvival.core.BossRegistry.find(bossArg).name() : "巨魔") + "要塞 " + id + "。門朝南（z+），講台在木屋北側內。走進去右鍵講台。", NamedTextColor.GREEN);
                }
            }
            case "ruin" -> {
                // /ms ruin here <castle|tower|crypt|altar> [元素]、start <種類> <0-3> [元素]、stop、list、cdreset、remove <代號>
                String sub = a.length > 1 ? a[1].toLowerCase() : "list";
                var rs = plugin.ruins();
                switch (sub) {
                    case "list" -> { for (String line : rs.list()) msg(s, line, NamedTextColor.YELLOW); }
                    case "stop" -> { String err = rs.adminStop(); msg(s, err == null ? "已中止所有一般副本。" : err, err == null ? NamedTextColor.GREEN : NamedTextColor.RED); }
                    case "remove" -> msg(s, a.length > 2 && rs.remove(a[2]) ? "已移除（建築方塊保留）。" : "找不到這個代號。", NamedTextColor.YELLOW);
                    case "cdreset" -> {
                        Player t = target(s, a, 2);
                        if (t == null) return true;
                        rs.adminResetCooldown(t);
                        msg(s, "已清除 " + t.getName() + " 的一般副本冷卻。", NamedTextColor.GREEN);
                    }
                    case "here" -> {
                        if (!(s instanceof Player p)) { msg(s, "要在遊戲裡用。", NamedTextColor.RED); return true; }
                        String err = rs.adminPlace(p, a.length > 2 ? a[2].toLowerCase() : "castle", a.length > 3 ? a[3].toLowerCase() : null);
                        msg(s, err == null ? "已在腳下附近蓋好，右鍵講台開副本。" : err, err == null ? NamedTextColor.GREEN : NamedTextColor.RED);
                    }
                    case "start" -> {
                        if (!(s instanceof Player p)) { msg(s, "要在遊戲裡用。", NamedTextColor.RED); return true; }
                        int diff = 0;
                        try { if (a.length > 3) diff = Integer.parseInt(a[3]); } catch (NumberFormatException ex) { msg(s, "難度填 0～3。", NamedTextColor.RED); return true; }
                        String err = rs.adminStart(p, a.length > 2 ? a[2].toLowerCase() : "castle", diff, a.length > 4 ? a[4].toLowerCase() : null);
                        if (err != null) msg(s, err, NamedTextColor.RED);
                    }
                    default -> msg(s, "/ms ruin here|start|stop|list|cdreset|remove", NamedTextColor.GRAY);
                }
            }
            case "cd" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                plugin.combat().resetCooldowns(t);
                PlayerData d = plugin.data().get(t);
                d.mana = d.maxMana();
                msg(s, "已清除冷卻並補滿魔力。", NamedTextColor.GREEN);
            }
            case "unlock" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                PlayerData d = plugin.data().get(t);
                for (var def : com.magicsurvival.core.Skills.all("fire")) d.skills.put(def.id(), 1);
                int i = 0;
                for (var def : com.magicsurvival.core.Skills.all("fire")) {
                    if (i < 4) d.slots[i++] = def.id();
                }
                msg(s, "已解鎖全部火系技能 1 級並裝備前四個（測試用）。", NamedTextColor.GREEN);
            }
            case "hud" -> hud(s, java.util.Arrays.copyOfRange(a, 1, a.length));
            case "setcity" -> {
                if (!(s instanceof Player p)) {
                    msg(s, "只有玩家能用。", NamedTextColor.RED);
                    return true;
                }
                plugin.city().setCity(p.getLocation());
                msg(s, "主城位置已設定為你目前的位置。", NamedTextColor.GREEN);
            }
            case "tpcity" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                plugin.city().teleportToCity(t);
            }
            case "gem" -> {
                if (!(s instanceof Player gp) || a.length < 2 || com.magicsurvival.core.Skills.get(a[1]) == null) {
                    msg(s, "用法：/ms gem <技能代號>（ember_pillar blast meteor meteor_shower fire_dash detonate fireball ice_shard frost_nova blizzard granite_shield rock_shot earth_spike sandstorm lightning_strike chain_lightning wind_step hurricane wind_blessing）", NamedTextColor.RED);
                    return true;
                }
                gp.getInventory().addItem(com.magicsurvival.core.Gems.create(a[1]));
                msg(s, "已給你一顆 " + com.magicsurvival.core.Skills.get(a[1]).name() + " 寶石。", NamedTextColor.GREEN);
            }
            case "curse" -> {
                Player t = target(s, a, 2);
                if (t == null || a.length < 2) { msg(s, "用法：/ms curse <0-8> [玩家]（直接設定生效等級，不受主城與上限限制）", NamedTextColor.RED); return true; }
                PlayerData d = plugin.data().get(t);
                try { d.curseLevel = Math.max(0, Math.min(PlayerData.CURSE_MAX, Integer.parseInt(a[1]))); } catch (NumberFormatException ex) { return true; }
                if (d.curseLevel > 0) { d.curseLast = d.curseLevel; d.bossXp = Math.max(d.bossXp, d.curseLevel); }
                msg(s, t.getName() + " 的詛咒等級：" + d.curseLevel + "（上限 " + d.curseCap() + "）", NamedTextColor.GREEN);
            }
            case "bossxp" -> {
                Player t = target(s, a, 2);
                if (t == null || a.length < 2) { msg(s, "用法：/ms bossxp <數量> [玩家]（設定首殺累計修為，影響詛咒上限；清除首殺紀錄）", NamedTextColor.RED); return true; }
                PlayerData d = plugin.data().get(t);
                try { d.bossXp = Math.max(0, Math.min(60, Integer.parseInt(a[1]))); } catch (NumberFormatException ex) { return true; }
                d.bossClears.clear();
                msg(s, t.getName() + " 的首殺累計修為：" + d.bossXp + "（詛咒上限 " + d.curseCap() + "）", NamedTextColor.GREEN);
            }
            case "bossoffset" -> {
                if (a.length < 2) { msg(s, "目前偏移 " + com.magicsurvival.core.BossVisual.OFFSET + "（正值＝模型往下，用法 /ms bossoffset <數字>）", NamedTextColor.YELLOW); return true; }
                try { com.magicsurvival.core.BossVisual.OFFSET = Double.parseDouble(a[1]); } catch (NumberFormatException e) { msg(s, "請輸入數字", NamedTextColor.RED); return true; }
                msg(s, "已設定偏移 " + com.magicsurvival.core.BossVisual.OFFSET, NamedTextColor.GREEN);
            }
            case "bossdebug" -> {
                var dg = plugin.dungeon();
                msg(s, dg.debugBoss(), NamedTextColor.YELLOW);
            }
            case "armor" -> {
                if (!(s instanceof Player ap) || a.length < 2) { msg(s, "用法：/ms armor <1-3>（給一整套該系列防具）", NamedTextColor.RED); return true; }
                int tier;
                try { tier = Integer.parseInt(a[1]) - 1; } catch (NumberFormatException ex) { tier = -1; }
                if (tier < 0 || tier > 2) { msg(s, "系列要寫 1、2 或 3。", NamedTextColor.RED); return true; }
                for (int i = 0; i < 4; i++) ap.getInventory().addItem(plugin.armor().create(tier, i));
                msg(s, "已給你一套「" + com.magicsurvival.core.ArmorService.SERIES[tier] + "」防具。", NamedTextColor.GREEN);
            }
            case "craftstone" -> {
                if (!(s instanceof Player cp) || a.length < 2 || plugin.armor().createStone(a[1], 1) == null) {
                    msg(s, "用法：/ms craftstone <reforge|transmute|augment|alter|regal|alchemy|chaos|exalt|fracture|divine> [數量]", NamedTextColor.RED);
                    return true;
                }
                int n = 1;
                try { if (a.length > 2) n = Math.max(1, Math.min(64, Integer.parseInt(a[2]))); } catch (NumberFormatException ignored) { }
                cp.getInventory().addItem(plugin.armor().createStone(a[1], n));
                msg(s, "已給你工藝石頭。", NamedTextColor.GREEN);
            }
            case "cheat" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                PlayerData d = plugin.data().get(t);
                for (BossRegistry.Boss b : BossRegistry.ALL) d.bossKills.add(b.id());
                d.stoneLow = Math.max(d.stoneLow, 999);
                d.stoneMid = Math.max(d.stoneMid, 999);
                d.stoneHigh = Math.max(d.stoneHigh, 999);
                d.gold = Math.max(d.gold, 9999);
                msg(s, "測試用：已解鎖全部首領首殺（全部輔助配方）、各階魔法石 999、金幣 9999。", NamedTextColor.GREEN);
            }
            case "gemlv" -> {
                if (!(s instanceof Player gp) || a.length < 2) {
                    msg(s, "用法：/ms gemlv <1-20>（手上拿著技能寶石）", NamedTextColor.RED);
                    return true;
                }
                var g = com.magicsurvival.core.Gems.read(gp.getInventory().getItemInMainHand());
                if (g == null) {
                    msg(s, "請先拿起技能寶石。", NamedTextColor.RED);
                    return true;
                }
                int lv;
                try {
                    lv = Math.max(1, Math.min(com.magicsurvival.core.Skills.MAX_LEVEL, Integer.parseInt(a[1])));
                } catch (NumberFormatException ex) {
                    msg(s, "等級要是整數。", NamedTextColor.RED);
                    return true;
                }
                var it = gp.getInventory().getItemInMainHand();
                com.magicsurvival.core.Gems.write(it, g.withLevel(lv));
                gp.getInventory().setItemInMainHand(it);
                msg(s, "寶石等級設為 " + lv + "。", NamedTextColor.GREEN);
            }
            case "gemadd" -> {
                if (!(s instanceof Player gp) || a.length < 2) {
                    msg(s, "用法：/ms gemadd <輔助代號>（multi area_up fast_cast spell_up multi_great）；/ms gemadd clear 清空輔助", NamedTextColor.RED);
                    return true;
                }
                var g = com.magicsurvival.core.Gems.read(gp.getInventory().getItemInMainHand());
                if (g == null) {
                    msg(s, "請先拿起技能寶石。", NamedTextColor.RED);
                    return true;
                }
                java.util.List<String> sup = new java.util.ArrayList<>(g.supports());
                if (a[1].equalsIgnoreCase("clear")) sup.clear();
                else if (com.magicsurvival.core.Supports.get(a[1]) == null) {
                    msg(s, "找不到輔助代號。", NamedTextColor.RED);
                    return true;
                } else if (sup.size() >= com.magicsurvival.core.Gems.MAX_SUPPORTS) {
                    msg(s, "輔助欄位已滿。", NamedTextColor.RED);
                    return true;
                } else sup.add(a[1] + "@0");
                var it = gp.getInventory().getItemInMainHand();
                com.magicsurvival.core.Gems.write(it, new com.magicsurvival.core.Gems.Gem(g.uid(), g.skill(), g.level(), sup, g.low(), g.mid(), g.high()));
                gp.getInventory().setItemInMainHand(it);
                msg(s, "已更新寶石的輔助（測試用，不花魔法石）。", NamedTextColor.GREEN);
            }
            case "wild" -> {
                Player t = target(s, a, 1);
                if (t != null) plugin.city().goWild(t);
            }
            case "buildcity" -> {
                plugin.cityBuilder().build(true);
                msg(s, "開始重建主城（分批進行，完成後後台會顯示）。", NamedTextColor.GREEN);
            }
            case "gold" -> {
                Player t = target(s, a, 1);
                if (t == null || a.length < 3) {
                    msg(s, "用法：/ms gold <玩家> <數量>", NamedTextColor.RED);
                    return true;
                }
                PlayerData d = plugin.data().get(t);
                try {
                    d.gold = Math.max(0, d.gold + Long.parseLong(a[2]));
                } catch (NumberFormatException ex) {
                    msg(s, "數量要是整數。", NamedTextColor.RED);
                    return true;
                }
                msg(s, t.getName() + " 的金幣現在是 " + d.gold + "。", NamedTextColor.GREEN);
            }
            case "circle" -> {
                Player t = target(s, a, 1);
                if (t == null) return true;
                t.getInventory().addItem(MagicCircle.create());
                msg(s, "已給 " + t.getName() + " 一個魔法陣。", NamedTextColor.GREEN);
            }
            default -> help(s);
        }
        return true;
    }

    /** /hud x <數字>｜/hud orb｜/hud text：玩家自己調整魔力顯示。 */
    private boolean hud(CommandSender s, String[] a) {
        if (!(s instanceof Player p) || plugin.data().get(p) == null) {
            msg(s, "只有玩家能用。", NamedTextColor.RED);
            return true;
        }
        PlayerData d = plugin.data().get(p);
        if (a.length >= 1 && (a[0].equalsIgnoreCase("orb") || a[0].equalsIgnoreCase("text"))) {
            boolean orb = a[0].equalsIgnoreCase("orb");
            plugin.stats().setOrb(p, orb);
            msg(s, "已切換為" + (orb ? "圓球" : "文字魔力條") + "顯示。", NamedTextColor.GREEN);
        } else if (a.length >= 2 && a[0].equalsIgnoreCase("x")) {
            try {
                int x = Integer.parseInt(a[1]);
                if (x < 40 || x > 500) {
                    msg(s, "請輸入 40 到 500 之間的數字（越大越靠近畫面左邊）。", NamedTextColor.RED);
                    return true;
                }
                d.hudX = x;
                msg(s, "圓球位置已設為 " + x + "。", NamedTextColor.GREEN);
            } catch (NumberFormatException ex) {
                msg(s, "用法：/hud x <40-500>", NamedTextColor.RED);
            }
        } else {
            msg(s, "用法：/hud x <40-500>（越大越靠近畫面左邊，目前 "
                    + (d.hudX >= 0 ? d.hudX : plugin.getConfig().getInt("hud-x", 190))
                    + "）｜/hud orb｜/hud text", NamedTextColor.GRAY);
        }
        return true;
    }

    private boolean element(CommandSender s) {
        if (!(s instanceof Player p)) {
            msg(s, "只有玩家能用。", NamedTextColor.RED);
            return true;
        }
        PlayerData d = plugin.data().get(p);
        if (d == null) return true;
        if (!d.element.isEmpty()) {
            msg(s, "你已經選擇了元素。切換元素的功能之後再做。", NamedTextColor.GRAY);
            return true;
        }
        ElementMenu.open(plugin, p);
        return true;
    }

    private boolean circle(CommandSender s) {
        if (!(s instanceof Player p)) {
            msg(s, "只有玩家能用。", NamedTextColor.RED);
            return true;
        }
        if (MagicCircle.giveIfMissing(p)) {
            msg(s, "已重新領取魔法陣。", NamedTextColor.LIGHT_PURPLE);
        } else {
            msg(s, "你身上已經有魔法陣了。", NamedTextColor.GRAY);
        }
        return true;
    }

    /** 列出首領首殺進度（已完成綠色、未完成灰色）。 */
    private void showProgress(CommandSender s, Player t) {
        PlayerData d = plugin.data().get(t);
        msg(s, t.getName() + " 的進度　首領首殺 " + d.bossKills.size() + "/" + BossRegistry.ALL.size()
                + (d.questsDone > 0 ? "　舊任務修為 " + d.questsDone + " 點（保留）" : "")
                + "　劇情序章：" + (d.storyCleared.contains("0") ? "已通過" : d.storyStep > 0 ? "做到第 " + d.storyStep + " 步" : "還沒開始"), NamedTextColor.YELLOW);
        for (String tier : BossRegistry.TIERS) {
            Component line = Component.text(tier + "階：", NamedTextColor.WHITE);
            for (BossRegistry.Boss b : BossRegistry.ALL) {
                if (!b.tier().equals(tier)) continue;
                boolean done = d.bossKills.contains(b.id());
                line = line.append(Component.text((done ? "✔" : "✘") + b.name() + " ",
                        done ? NamedTextColor.GREEN : NamedTextColor.GRAY));
            }
            s.sendMessage(line);
        }
        if (s.hasPermission("magicsurvival.admin")) {
            StringBuilder ids = new StringBuilder("代號：");
            for (BossRegistry.Boss b : BossRegistry.ALL) ids.append(b.id()).append(' ');
            msg(s, ids.toString(), NamedTextColor.DARK_GRAY);
        }
    }

    private void help(CommandSender s) {
        msg(s, "/ms info|heal|god|tpcity|circle|resetall [玩家]", NamedTextColor.GRAY);
        msg(s, "/ms element <fire|ice|lightning|earth|none> [玩家]　/ms xp <數量> [玩家]　/ms reselect [玩家]（重選元素並送回主城）", NamedTextColor.GRAY);
        msg(s, "/ms stone <low|mid|high> <數量> [玩家]　/ms setcity", NamedTextColor.GRAY);
        msg(s, "/ms dummy [元素] [生命]（訓練假人）　/ms cd [玩家]（清冷卻補魔）　/ms unlock [玩家]（解鎖並裝備火系技能）", NamedTextColor.GRAY);
        msg(s, "/ms fort [place] [首領代號]、/ms fort list、/ms fort remove 代號、/ms fort scan [半徑]、/ms fort stats（要塞）", NamedTextColor.GRAY);
        msg(s, "/ms dungeon [all] <首領代號> [簡單|中等|困難|夢魘]（進入副本；all＝全體在線玩家）　/ms dungeon stop", NamedTextColor.GRAY);
        msg(s, "/ms testkit <首領代號> [難度] [元素]（換上該進度的測試配裝並開打，結束自動還原）　/ms testkit restore　/ms report（看最近一場戰後報告）", NamedTextColor.GRAY);
        msg(s, "/ms progress [玩家]　/ms boss <add|remove> <代號> [玩家]", NamedTextColor.GRAY);
        msg(s, "/ms story（看狀態）　/ms story pass <玩家> [章節，0＝序章]　/ms story reset <玩家>　/ms story step <1-12>（自己在序章裡跳步）　/ms story try｜try exit（全新角色試玩序章，結束還原）　/ms story enter（不走傳送門，直接進序章）　/ms story tree（傳送到世界之樹）", NamedTextColor.GRAY);
        msg(s, "/ms zone（目前所在元素生態域）　/ms zone stats [半徑]（生態域佔比）　/ms landmark <temple|outpost|lab|camp> [元素]　/ms wonder <island|cave|crater> [元素]　/ms landmark list|reset", NamedTextColor.GRAY);
    }

    private Player target(CommandSender s, String[] a, int idx) {
        Player t = null;
        if (a.length > idx) {
            t = Bukkit.getPlayerExact(a[idx]);
            if (t == null) {
                msg(s, "找不到玩家 " + a[idx], NamedTextColor.RED);
                return null;
            }
        } else if (s instanceof Player p) {
            t = p;
        } else {
            msg(s, "請指定玩家。", NamedTextColor.RED);
            return null;
        }
        if (plugin.data().get(t) == null) {
            msg(s, "該玩家資料尚未載入。", NamedTextColor.RED);
            return null;
        }
        return t;
    }

    private Integer number(CommandSender s, String[] a, int idx, String usage) {
        if (a.length <= idx) {
            msg(s, usage, NamedTextColor.RED);
            return null;
        }
        try {
            return Integer.parseInt(a[idx]);
        } catch (NumberFormatException ex) {
            msg(s, usage, NamedTextColor.RED);
            return null;
        }
    }

    private void msg(CommandSender s, String text, NamedTextColor color) {
        s.sendMessage(Component.text(text, color));
    }

    @Override
    public List<String> onTabComplete(CommandSender s, Command cmd, String label, String[] a) {
        List<String> out = new ArrayList<>();
        if (!cmd.getName().equalsIgnoreCase("ms") || !s.hasPermission("magicsurvival.admin")) return out;
        if (a.length == 1) {
            for (String x : SUBS) if (x.startsWith(a[0].toLowerCase())) out.add(x);
        } else if (a.length == 2 && a[0].equalsIgnoreCase("stone")) {
            out.addAll(List.of("low", "mid", "high"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("craftstone")) {
            for (var st : com.magicsurvival.core.ArmorService.STONES) out.add(st.id());
        } else if (a.length == 2 && a[0].equalsIgnoreCase("hud")) {
            out.addAll(List.of("orb", "text"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("ruin")) {
            out.addAll(List.of("here", "start", "stop", "list", "cdreset", "remove"));
        } else if (a.length == 3 && a[0].equalsIgnoreCase("ruin") && (a[1].equalsIgnoreCase("here") || a[1].equalsIgnoreCase("start"))) {
            out.addAll(List.of("castle", "tower", "crypt", "altar"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("landmark")) {
            out.addAll(List.of("temple", "outpost", "lab", "camp", "list", "reset"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("wonder")) {
            out.addAll(List.of("island", "cave", "crater", "list", "reset"));
        } else if (a.length == 3 && (a[0].equalsIgnoreCase("landmark") || a[0].equalsIgnoreCase("wonder"))) {
            out.addAll(List.of("fire", "ice", "lightning", "earth", "poison", "summon", "none"));
        } else if (a.length == 2 && a[0].equalsIgnoreCase("story")) {
            out.addAll(List.of("pass", "reset", "step", "try", "enter", "tree"));
        } else if (a.length == 3 && a[0].equalsIgnoreCase("story") && a[1].equalsIgnoreCase("try")) {
            out.add("exit");
        } else if (a.length == 3 && a[0].equalsIgnoreCase("story") && (a[1].equalsIgnoreCase("pass") || a[1].equalsIgnoreCase("reset"))) {
            for (Player op : Bukkit.getOnlinePlayers()) out.add(op.getName());
        } else if (a.length == 2 && a[0].equalsIgnoreCase("element")) {
            out.addAll(List.of("fire", "ice", "lightning", "earth", "none"));
        }
        return out;
    }
}
