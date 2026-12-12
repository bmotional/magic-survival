package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.inventory.Book;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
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
import java.util.List;
import java.util.Map;

/**
 * 新手引導：旅者日誌（系統說明與 NPC 名錄）與情境提示。
 * 2026-12-13 起拿掉主城 4 個修為任務與開局走訪，新手教學改由劇情副本第一章負責；
 * 已拿過任務修為的玩家資料保留不回收（PlayerData 的 quest 欄位照舊讀寫）。
 */
public class GuideService implements Listener {

    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey journalKey;

    public GuideService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.journalKey = new NamespacedKey(plugin, "journal");
    }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 140L, 20L);
    }

    // ------------------------------------------------------------ 共用

    private static Component t(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private static final ClickCallback.Options OPT = ClickCallback.Options.builder()
            .uses(ClickCallback.UNLIMITED_USES).lifetime(Duration.ofMinutes(10)).build();

    // ------------------------------------------------------------ 主城 NPC 閒聊

    /** 老獵人、城門斥候沒有商店，右鍵只說一句提示（原本的修為任務已拿掉）。 */
    public void talk(Player p, String npc) {
        String name = switch (npc) {
            case "hunter" -> "老獵人";
            case "scout" -> "城門斥候";
            default -> null;
        };
        if (name == null) return;
        p.sendMessage(Component.text(name + "：「" + tip(npc) + "」", NamedTextColor.GRAY));
    }

    private static String tip(String npc) {
        return switch (npc) {
            case "hunter" -> "沙漠是火、雪原是冰、山地是風暴、峽谷石地是地面、沼澤黑森林是毒。火冰互剋、風暴與地面互剋。名字藍色的魔物比較強，掉落也比較好。";
            case "scout" -> "要塞外面掛著旗子：顏色是階級（白、藍、紅、金），圖案是元素。離主城越遠，階級越高。";
            default -> "";
        };
    }

    // ------------------------------------------------------------ 定時：要塞木屋、第一次拿到魔法石（情境提示）

    private void tick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().get(p);
            if (d == null) continue;
            if (plugin.fort().insideHut(p.getLocation())) hint(p, "fort");
            if (d.stoneLow + d.stoneMid + d.stoneHigh > 0) hint(p, "stone");
        }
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
            {"npcs", "NPC 名錄"}};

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
                    l("來源：每隻首領每個難度的首殺各 1 點；劇情副本（製作中）。"),
                    l("切換主修元素時修為全部退還重配，首殺不會重給。"));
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
                    l("每個首領首殺讓詛咒上限 +1 級，最高 88 級。只能在主城調整。"),
                    l("高階魔法石要詛咒 23 級以上才會掉。"));
            case "npcs" -> List.of(
                    h("NPC 名錄"),
                    l("寶石商人（東側神殿）：技能寶石。"),
                    l("防具商人（東側神殿左邊）：防具、手套、項鍊、全部維修。"),
                    l("工藝石商人（東側神殿右邊）：工藝石頭。"),
                    l("金錠商人（東側神殿後方）：用金錠換原版雜貨。"),
                    l("提煉師（西側神殿）：寶石退石、提煉鑽石、魔法石兌換。"),
                    l("傳送使者（北側神殿）：出城、傳送祭壇。"),
                    l("老獵人（廣場西南）：生態區與魔物的消息。"),
                    l("城門斥候（南門）：要塞的消息。"));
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
}
