package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * 新手引導（設計書「封測前設計草稿」第一、五部分）：
 * 主城 4 個修為任務、開局 NPC 走訪、旅者日誌（系統說明與 NPC 名錄）、情境提示、NPC 頭上的任務圖示。
 */
public class GuideService implements Listener {

    /** 任務：kind＝完成判定的事件種類。 */
    public record Quest(String id, String npc, String npcName, String name, String desc, String kind, int goal, String teach) {}

    public static final List<Quest> QUESTS = List.of(
            new Quest("first_spell", "gem_merchant", "寶石商人", "第一道咒文",
                    "用技能寶石擊倒 5 隻野外魔物（技能造成最後一擊才算，魔法陣平 A 不算）。", "skill_kill", 5, "寶石與施放"),
            new Quest("odd_beast", "hunter", "老獵人", "毛色不同的野獸",
                    "在任一屬性生態區擊倒 1 隻藍色名字的魔物（有出手打到就算）。", "blue_kill", 1, "生態區、元素與相剋"),
            new Quest("forge_fire", "refiner", "提煉師", "鍛爐的火",
                    "挖到鑽石，拿來提煉所提煉一次（結果不論）。", "refine", 1, "挖礦與提煉"),
            new Quest("far_tower", "scout", "城門斥候", "遠方的塔",
                    "在野外找到任一座要塞，走進小木屋就算，不必挑戰。", "fort", 1, "要塞與副本入口"));

    /** 任務獎勵【暫定】：修為 1、金幣與少量初階魔法石。 */
    private static final int REWARD_GOLD = 30, REWARD_LOW = 8;

    /** 走訪順序（第五部分：寶石商人、鐵匠、傳送使者、老獵人、城門斥候）。 */
    private static final String[] TOUR = {"gem_merchant", "refiner", "traveler", "hunter", "scout"};
    private static final Map<String, String> INTRO = Map.of(
            "gem_merchant", "寶石商人：賣技能寶石、防具底子與工藝石，也幫你升級寶石。第一個任務在這裡接。",
            "refiner", "提煉師：把用不到的技能寶石退成魔法石，也收鑽石提煉。挖到鑽石記得來找他。",
            "traveler", "傳送使者：帶你出城到野外，也發傳送祭壇。回城隨時按 Shift+F 詠唱。",
            "hunter", "老獵人：熟悉野外各地的魔物。藍色名字的魔物比較強，掉落也比較好。",
            "scout", "城門斥候：知道遠方要塞的消息。要塞裡住著首領，打倒首領才拿得到修為。");

    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey journalKey, iconKey;
    private final Map<UUID, Integer> tourStep = new HashMap<>();
    private final Map<UUID, Long> tourStart = new HashMap<>();
    /** NPC 代號 → {可接（金色！）, 待回報（綠色？）} 兩個只給特定玩家看的圖示。 */
    private final Map<String, TextDisplay[]> icons = new LinkedHashMap<>();

    public GuideService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.journalKey = new NamespacedKey(plugin, "journal");
        this.iconKey = new NamespacedKey(plugin, "quest_icon");
    }

    public void start() {
        Bukkit.getScheduler().runTaskLater(plugin, this::spawnIcons, 120L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 140L, 20L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tourTick, 160L, 5L);
    }

    // ------------------------------------------------------------ 共用

    private static Component t(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private static final ClickCallback.Options OPT = ClickCallback.Options.builder()
            .uses(ClickCallback.UNLIMITED_USES).lifetime(Duration.ofMinutes(10)).build();

    private DialogAction act(Consumer<Player> run) {
        return DialogAction.customClick((view, aud) -> {
            if (aud instanceof Player pl) {
                try { run.accept(pl); } catch (Throwable ex) {
                    plugin.getLogger().log(java.util.logging.Level.WARNING, "引導介面錯誤", ex);
                }
            }
        }, OPT);
    }

    private ActionButton btn(String label, NamedTextColor c, int w, Consumer<Player> run) {
        return ActionButton.create(Component.text(label, c), null, w, act(run));
    }

    private void show(Player p, String title, List<Component> lines, List<ActionButton> bs) {
        List<DialogBody> body = new ArrayList<>();
        for (Component c : lines) body.add(DialogBody.plainMessage(c, 360));
        var base = DialogBase.builder(Component.text(title, NamedTextColor.GOLD).decoration(TextDecoration.BOLD, true))
                .canCloseWithEscape(true).pause(false).body(body).build();
        var type = DialogType.multiAction(bs).columns(1).build();
        p.showDialog(Dialog.create(b -> b.empty().base(base).type(type)));
    }

    public static Quest questOf(String npc) {
        for (Quest q : QUESTS) if (q.npc().equals(npc)) return q;
        return null;
    }

    private static int state(PlayerData d, Quest q) { return d.questState.getOrDefault(q.id(), 0); }

    // ------------------------------------------------------------ 任務

    /**
     * NPC 被右鍵時先問這裡：有任務可接或可回報就開任務對話框並回傳 true；
     * shop 不為 null 時，對話框多一個「先看商店」。老獵人、城門斥候沒有商店，一律由這裡處理。
     */
    public boolean onNpc(Player p, String npc, Runnable shop) {
        Quest q = questOf(npc);
        PlayerData d = plugin.data().get(p);
        if (q == null || d == null) return false;
        int st = state(d, q);
        if (shop != null && (st == 1 || st == 3)) return false;
        List<Component> lines = new ArrayList<>();
        List<ActionButton> bs = new ArrayList<>();
        switch (st) {
            case 0 -> {
                lines.add(t(q.npcName() + "：「" + greet(npc) + "」", NamedTextColor.GRAY));
                lines.add(t("任務：" + q.name(), NamedTextColor.GOLD));
                lines.add(t(q.desc(), NamedTextColor.WHITE));
                lines.add(t("獎勵：修為 +1、金幣 " + REWARD_GOLD + "、初階魔法石 " + REWARD_LOW + "（每個任務一生一次）", NamedTextColor.GREEN));
                bs.add(btn("接受任務", NamedTextColor.GREEN, 220, who -> accept(who, q)));
            }
            case 1 -> {
                lines.add(t("任務進行中：" + q.name(), NamedTextColor.GOLD));
                lines.add(t(q.desc(), NamedTextColor.WHITE));
                lines.add(t("進度：" + d.questProg.getOrDefault(q.id(), 0) + "／" + q.goal(), NamedTextColor.YELLOW));
                lines.add(t(tip(npc), NamedTextColor.GRAY));
            }
            case 2 -> {
                lines.add(t(q.npcName() + "：「做得好。」", NamedTextColor.GRAY));
                lines.add(t("任務完成：" + q.name(), NamedTextColor.GREEN));
                bs.add(btn("回報並領取獎勵", NamedTextColor.GREEN, 220, who -> report(who, q)));
            }
            default -> {
                lines.add(t(q.npcName() + "：「" + tip(npc) + "」", NamedTextColor.GRAY));
            }
        }
        if (shop != null) bs.add(btn("先看商店", NamedTextColor.AQUA, 220, who -> shop.run()));
        bs.add(btn("關閉", NamedTextColor.GRAY, 220, who -> who.closeDialog()));
        show(p, q.npcName(), lines, bs);
        return true;
    }

    private static String greet(String npc) {
        return switch (npc) {
            case "gem_merchant" -> "寶石是魔法師的武器。先用它打倒幾隻野獸，讓我看看你的本事。";
            case "hunter" -> "野外有些魔物的名字是藍色的，牠們吃過元素之力。去打倒一隻給我看。";
            case "refiner" -> "鑽石裡藏著魔力。挖一顆帶來，我教你怎麼提煉。";
            case "scout" -> "遠方有小木屋模樣的要塞，裡面封著首領。先去找一座，走進去看看就好。";
            default -> "我有件事想拜託你。";
        };
    }

    private static String tip(String npc) {
        return switch (npc) {
            case "gem_merchant" -> "拿起技能寶石按左鍵施放，按 Q 可以看你的寶石。";
            case "hunter" -> "沙漠是火、雪原是冰、山地是風暴、峽谷石地是地面、沼澤黑森林是毒。火冰互剋、風暴與地面互剋。";
            case "refiner" -> "鑽石在深層地底。挖到之後直接來找我。";
            case "scout" -> "要塞外面掛著旗子：顏色是階級（白、藍、紅、金），圖案是元素。離主城越遠，階級越高。";
            default -> "";
        };
    }

    private void accept(Player p, Quest q) {
        PlayerData d = plugin.data().get(p);
        if (d == null || state(d, q) != 0) return;
        d.questState.put(q.id(), 1);
        d.questProg.put(q.id(), 0);
        p.closeDialog();
        p.playSound(p.getLocation(), Sound.UI_TOAST_IN, 0.8f, 1.2f);
        p.sendMessage(Component.text("接受任務「" + q.name() + "」：" + q.desc(), NamedTextColor.GOLD));
        refreshIcons(p);
    }

    private void report(Player p, Quest q) {
        PlayerData d = plugin.data().get(p);
        if (d == null || state(d, q) != 2) return;
        d.questState.put(q.id(), 3);
        d.questsDone++;
        d.xpTotal = Math.min(PlayerData.XP_CAP, d.xpTotal + 1);
        d.gold += REWARD_GOLD;
        d.addStones("low", REWARD_LOW);
        p.closeDialog();
        p.playSound(p.getLocation(), Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.2f);
        p.sendMessage(Component.text("任務「" + q.name() + "」回報完成：修為 +1、金幣 +" + REWARD_GOLD
                + "、初階魔法石 +" + REWARD_LOW + "。", NamedTextColor.GREEN));
        plugin.sidebar().update(p);
        refreshIcons(p);
    }

    /** 事件來源呼叫：kind＝skill_kill、blue_kill、refine、fort。 */
    public void event(Player p, String kind) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        for (Quest q : QUESTS) {
            if (!q.kind().equals(kind) || state(d, q) != 1) continue;
            int n = d.questProg.getOrDefault(q.id(), 0) + 1;
            d.questProg.put(q.id(), n);
            if (n >= q.goal()) {
                d.questState.put(q.id(), 2);
                p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.4f);
                p.sendMessage(Component.text("任務「" + q.name() + "」完成！回主城找" + q.npcName() + "回報。", NamedTextColor.GREEN));
            } else {
                p.sendActionBar(Component.text("任務「" + q.name() + "」" + n + "／" + q.goal(), NamedTextColor.GOLD));
            }
        }
    }

    /** /progress 用：每個任務一行。 */
    public List<Component> progressLines(PlayerData d) {
        List<Component> out = new ArrayList<>();
        for (Quest q : QUESTS) {
            int st = state(d, q);
            String s = switch (st) {
                case 1 -> "進行中 " + d.questProg.getOrDefault(q.id(), 0) + "／" + q.goal();
                case 2 -> "完成，待回報";
                case 3 -> "已完成";
                default -> "未接（" + q.npcName() + "）";
            };
            out.add(Component.text((st == 3 ? "✔" : "✘") + q.name() + "：" + s, st == 3 ? NamedTextColor.GREEN : st == 2 ? NamedTextColor.YELLOW : NamedTextColor.GRAY));
        }
        return out;
    }

    // ------------------------------------------------------------ 定時：要塞木屋、第一次拿到魔法石

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().get(p);
            if (d == null) continue;
            if (plugin.fort().insideHut(p.getLocation())) {
                event(p, "fort");
                hint(p, "fort");
            }
            if (d.stoneLow + d.stoneMid + d.stoneHigh > 0) hint(p, "stone");
        }
        refreshAllIcons();
    }

    // ------------------------------------------------------------ 情境提示

    private static final Map<String, String[]> HINTS = Map.of(
            "down", new String[]{"你倒地了。", "death"},
            "spirit", new String[]{"你進入了靈界。", "death"},
            "fort", new String[]{"你發現了一座要塞。", "fort"},
            "stone", new String[]{"你拿到了魔法石。", "stones"});

    /** 每種情境一生一次：聊天欄一行，點一下直接打開日誌的對應頁。 */
    public void hint(Player p, String kind) {
        PlayerData d = plugin.data().get(p);
        String[] h = HINTS.get(kind);
        if (d == null || h == null || !d.hintsSeen.add(kind)) return;
        String page = h[1];
        p.sendMessage(Component.text(h[0] + "翻開旅者日誌看說明 ", NamedTextColor.GRAY)
                .append(Component.text("[點這裡]", NamedTextColor.AQUA, TextDecoration.UNDERLINED)
                        .hoverEvent(HoverEvent.showText(Component.text("打開旅者日誌的這一頁")))
                        .clickEvent(ClickEvent.callback(a -> { if (a instanceof Player pl) openPage(pl, page); }, OPT))));
    }

    // ------------------------------------------------------------ 旅者日誌

    public ItemStack journal() {
        ItemStack it = new ItemStack(Material.BOOK);
        var m = it.getItemMeta();
        m.displayName(t("旅者日誌", NamedTextColor.GOLD));
        m.lore(List.of(t("右鍵翻開：系統說明與 NPC 名錄", NamedTextColor.GRAY),
                t("不能丟棄；弄丟了輸入 /journal 重領", NamedTextColor.DARK_GRAY)));
        m.setEnchantmentGlintOverride(true);
        m.getPersistentDataContainer().set(journalKey, PersistentDataType.BYTE, (byte) 1);
        it.setItemMeta(m);
        return it;
    }

    public boolean isJournal(ItemStack it) {
        return it != null && it.hasItemMeta() && it.getItemMeta().getPersistentDataContainer().has(journalKey, PersistentDataType.BYTE);
    }

    public boolean hasJournal(Player p) {
        for (ItemStack it : p.getInventory().getContents()) if (isJournal(it)) return true;
        return false;
    }

    /** 背包裡沒有就補一本（滿了就掉在腳邊）。 */
    public void giveJournal(Player p) {
        if (hasJournal(p)) return;
        var left = p.getInventory().addItem(journal());
        for (ItemStack it : left.values()) p.getWorld().dropItemNaturally(p.getLocation(), it);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!isJournal(e.getItem())) return;
        e.setCancelled(true);
        openJournal(e.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent e) {
        if (!isJournal(e.getItemDrop().getItemStack())) return;
        e.setCancelled(true);
        e.getPlayer().sendMessage(Component.text("旅者日誌不能丟棄。", NamedTextColor.GRAY));
    }

    /** 頁面代號與標題，目錄依這個順序。 */
    private static final String[][] PAGES = {
            {"controls", "操作"}, {"elements", "元素與相剋"}, {"xp", "修為與天賦"}, {"stones", "魔法石與兌換"},
            {"fort", "要塞與首領"}, {"dungeon", "副本規則"}, {"death", "死亡與靈界"}, {"curse", "詛咒"},
            {"quests", "主城任務"}, {"npcs", "NPC 名錄"}};

    private List<Component> pageText(String id) {
        return switch (id) {
            case "controls" -> List.of(
                    h("操作"),
                    l("魔法陣拿在手上：左鍵平 A。"),
                    l("技能寶石拿在手上：左鍵施放，右鍵設定與升級。"),
                    l("Q：打開技能／寶石介面。"),
                    l("Shift+F：詠唱回城。"),
                    l("出城：找傳送使者。"),
                    l("傳送祭壇擺在野外右鍵激活，之後能從主城傳過去。"));
            case "elements" -> List.of(
                    h("元素與相剋"),
                    l("火、冰互剋；風暴、地面互剋。互剋的雙方對彼此傷害都 +25%。毒與召喚中立。"),
                    l("生態區決定魔物元素：沙漠惡地＝火、雪原冰刺＝冰、山地高地＝風暴、峽谷石地＝地面、沼澤黑森林＝毒。"),
                    l("名字顏色：白＝普通、藍＝強化、金＝稀有。"));
            case "xp" -> List.of(
                    h("修為與天賦"),
                    l("修為上限 60，用來點天賦。"),
                    l("來源：每隻首領每個難度的首殺各 1 點；主城 4 個任務各 1 點。"),
                    l("切換主修元素時修為全部退還重配，任務與首殺不會重給。"));
            case "stones" -> List.of(
                    h("魔法石"),
                    l("初階、中階、高階三種，用來升級技能寶石。換算：中階＝10 初階，高階＝50 初階。"),
                    l("來源：野外魔物、首領、提煉鑽石。離主城越遠掉越多。"),
                    l("提煉師可把寶石退成它花掉的全部魔法石。"));
            case "fort" -> List.of(
                    h("要塞與首領"),
                    l("野外的小木屋就是要塞，右鍵講台開面板。"),
                    l("旗子顏色＝階級（白藍紅金），圖案＝元素；首領名字在面板裡才看得到。"),
                    l("一次性：出發後要塞就消耗掉，成功或失敗都一樣。"),
                    l("離主城越遠，高階要塞越多。"));
            case "dungeon" -> List.of(
                    h("副本規則"),
                    l("隊長選難度：簡單、中等、困難、夢魘。"),
                    l("每人死亡機會：簡單 6 次，每升一級少 1 次；用完就淘汰，獎勵減半。"),
                    l("每多一位隊員，首領血量 +50%。"),
                    l("首殺每隻首領每個難度各給 1 點修為。"));
            case "death" -> List.of(
                    h("死亡與靈界"),
                    l("血量歸零先倒地；隊友按住潛行可以把你拉起來。"),
                    l("倒地太久就死亡，留下屍體並進入靈界。物品會安全保管。"),
                    l("回來的方法：隊友長按屍體救你，或在靈界殺滿亡魂回主城（損失 10% 金幣）。"));
            case "curse" -> List.of(
                    h("詛咒"),
                    l("可以自己選詛咒等級：野外魔物對你更硬、更痛，但金幣與魔法石更多。"),
                    l("元素與毒抗性也會降低，到 80 級為止；物理抗性不受影響。"),
                    l("每個首領首殺讓詛咒上限 +1 級，最高 84 級。只能在主城調整。"),
                    l("高階魔法石要詛咒 23 級以上才會掉。"));
            case "quests" -> {
                List<Component> c = new ArrayList<>();
                c.add(h("主城任務"));
                for (Quest q : QUESTS) c.add(l(q.name() + "（" + q.npcName() + "）：" + q.desc()));
                yield c;
            }
            case "npcs" -> List.of(
                    h("NPC 名錄"),
                    l("寶石商人（東側神殿）：寶石、防具、工藝石。任務 1。"),
                    l("提煉師（西側神殿）：寶石退石、提煉鑽石。任務 3。"),
                    l("傳送使者（北側神殿）：出城、傳送祭壇。"),
                    l("老獵人（廣場西南）：任務 2。"),
                    l("城門斥候（南門）：任務 4。"));
            default -> List.of(h("旅者日誌"));
        };
    }

    private static Component h(String s) { return Component.text(s + "\n\n", NamedTextColor.DARK_RED, TextDecoration.BOLD); }

    private static Component l(String s) { return Component.text("・" + s + "\n", NamedTextColor.BLACK); }

    private Component page(String id) {
        Component c = Component.empty();
        for (Component x : pageText(id)) c = c.append(x);
        return c;
    }

    /** 整本：第一頁是目錄，點標題跳頁。 */
    public void openJournal(Player p) {
        List<Component> pages = new ArrayList<>();
        Component toc = Component.text("旅者日誌\n\n", NamedTextColor.DARK_RED, TextDecoration.BOLD);
        for (int i = 0; i < PAGES.length; i++) {
            toc = toc.append(Component.text("・" + PAGES[i][1] + "\n", NamedTextColor.DARK_BLUE)
                    .clickEvent(ClickEvent.changePage(i + 2)));
        }
        pages.add(toc);
        for (String[] pg : PAGES) pages.add(page(pg[0]));
        p.openBook(Book.book(Component.text("旅者日誌"), Component.text("主城"), pages));
    }

    /** 只開一頁（情境提示用），頁尾可回整本。 */
    public void openPage(Player p, String id) {
        Component c = page(id).append(Component.text("\n[翻開整本日誌]", NamedTextColor.DARK_BLUE, TextDecoration.UNDERLINED)
                .clickEvent(ClickEvent.callback(a -> { if (a instanceof Player pl) openJournal(pl); }, OPT)));
        p.openBook(Book.book(Component.text("旅者日誌"), Component.text("主城"), List.of(c)));
    }

    // ------------------------------------------------------------ 開局走訪

    public void startTour(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null || d.tourDone != 0) return;
        giveJournal(p);
        tourStep.put(p.getUniqueId(), 0);
        tourStart.put(p.getUniqueId(), System.currentTimeMillis());
        p.sendMessage(Component.text("城門嚮導：「歡迎來到主城！跟著地上的光點走一圈，認識一下城裡的人。」 ", NamedTextColor.GOLD)
                .append(Component.text("[跳過走訪]", NamedTextColor.GRAY, TextDecoration.UNDERLINED)
                        .clickEvent(ClickEvent.callback(a -> { if (a instanceof Player pl) endTour(pl, true); }, OPT))));
    }

    private void endTour(Player p, boolean skipped) {
        if (tourStep.remove(p.getUniqueId()) == null) return;
        tourStart.remove(p.getUniqueId());
        PlayerData d = plugin.data().get(p);
        if (d != null) d.tourDone = 1;
        p.sendMessage(Component.text(skipped ? "已跳過走訪。" : "走訪結束。", NamedTextColor.GRAY)
                .append(Component.text("頭上有金色「！」的 NPC 有任務可接；說明都在旅者日誌裡（右鍵翻開）。", NamedTextColor.YELLOW)));
        refreshIcons(p);
    }

    private Location npcLoc(World w, String id) {
        for (CityPlan.Npc n : CityPlan.build().npcs()) if (n.id().equals(id)) return new Location(w, n.x(), n.y(), n.z());
        return null;
    }

    private void tourTick() {
        if (tourStep.isEmpty()) return;
        World city = plugin.cityBuilder().world();
        for (UUID u : new ArrayList<>(tourStep.keySet())) {
            Player p = Bukkit.getPlayer(u);
            if (p == null || city == null || !p.getWorld().equals(city)
                    || System.currentTimeMillis() - tourStart.getOrDefault(u, 0L) > 6 * 60_000L) {
                tourStep.remove(u);
                tourStart.remove(u);
                PlayerData d = p == null ? null : plugin.data().get(p);
                if (d != null) d.tourDone = 1;
                continue;
            }
            int step = tourStep.get(u);
            Location target = npcLoc(city, TOUR[step]);
            if (target == null) { endTour(p, false); continue; }
            Location from = p.getLocation();
            double dist = from.distance(target);
            if (dist < 3.5) {
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_CHIME, 0.7f, 1.4f);
                p.sendMessage(Component.text(INTRO.get(TOUR[step]), NamedTextColor.YELLOW));
                if (step + 1 >= TOUR.length) endTour(p, false);
                else tourStep.put(u, step + 1);
                continue;
            }
            // 地上的光點：從玩家腳邊往下一位 NPC，只給這位玩家看
            org.bukkit.util.Vector dir = target.toVector().subtract(from.toVector()).setY(0);
            double len = dir.length();
            if (len < 0.01) continue;
            dir.multiply(1.0 / len);
            for (double s = 1.5; s < Math.min(len, 14); s += 1.0) {
                Location at = from.clone().add(dir.clone().multiply(s));
                at.setY(Math.floor(from.getY()) + 0.15);
                p.spawnParticle(Particle.END_ROD, at, 1, 0, 0, 0, 0);
            }
        }
    }

    // ------------------------------------------------------------ NPC 頭上的任務圖示

    private void spawnIcons() {
        World w = plugin.cityBuilder().world();
        if (w == null) return;
        for (Entity e : w.getEntities()) if (e.getPersistentDataContainer().has(iconKey, PersistentDataType.STRING)) e.remove();
        icons.clear();
        for (Quest q : QUESTS) {
            Location at = npcLoc(w, q.npc());
            if (at == null) continue;
            at.add(0, 3.35, 0);
            w.getChunkAt(at).load();
            TextDisplay[] pair = new TextDisplay[2];
            for (int i = 0; i < 2; i++) {
                final boolean ready = i == 1;
                pair[i] = w.spawn(at, TextDisplay.class, td -> {
                    td.text(Component.text(ready ? "？" : "！", ready ? NamedTextColor.GREEN : NamedTextColor.GOLD, TextDecoration.BOLD));
                    td.setBillboard(Display.Billboard.CENTER);
                    td.setSeeThrough(true);
                    td.setShadowed(true);
                    td.setDefaultBackground(false);
                    td.setBackgroundColor(org.bukkit.Color.fromARGB(0, 0, 0, 0));
                    td.setTransformation(new org.bukkit.util.Transformation(new org.joml.Vector3f(), new org.joml.AxisAngle4f(),
                            new org.joml.Vector3f(2.4f, 2.4f, 2.4f), new org.joml.AxisAngle4f()));
                    td.setVisibleByDefault(false);
                    td.setPersistent(false);
                    td.getPersistentDataContainer().set(iconKey, PersistentDataType.STRING, q.npc());
                });
            }
            icons.put(q.npc(), pair);
        }
        refreshAllIcons();
    }

    private void refreshAllIcons() {
        for (Player p : Bukkit.getOnlinePlayers()) refreshIcons(p);
    }

    private void refreshIcons(Player p) {
        if (icons.isEmpty()) return;
        PlayerData d = plugin.data().get(p);
        boolean touring = tourStep.containsKey(p.getUniqueId());
        for (var en : icons.entrySet()) {
            Quest q = questOf(en.getKey());
            int st = d == null || q == null ? 3 : state(d, q);
            boolean showAvail = !touring && st == 0, showReady = st == 2;
            TextDisplay[] pair = en.getValue();
            if (pair[0] == null || !pair[0].isValid() || pair[1] == null || !pair[1].isValid()) {
                Bukkit.getScheduler().runTask(plugin, this::spawnIcons);
                return;
            }
            if (showAvail) p.showEntity(plugin, pair[0]); else p.hideEntity(plugin, pair[0]);
            if (showReady) p.showEntity(plugin, pair[1]); else p.hideEntity(plugin, pair[1]);
        }
    }
}
