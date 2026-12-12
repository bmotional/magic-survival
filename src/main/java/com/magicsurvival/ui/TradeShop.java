package com.magicsurvival.ui;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.core.ArmorService;
import com.magicsurvival.core.Elements;
import com.magicsurvival.core.GearService;
import com.magicsurvival.core.Gems;
import com.magicsurvival.core.Skills;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.TradeSelectEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.Merchant;
import org.bukkit.inventory.MerchantInventory;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * 主城商人：原版村民交易畫面（2026-12-13 定案）。
 * <p>
 * 一個商人一類：寶石、防具（含全部維修）、工藝石用金幣買；金錠商人是原版的金錠交易。
 * 金幣交易的付款格只放「百金幣／十金幣」圖示，代表從金幣餘額扣款：
 * 選到買得起的交易時伺服器幫你把圖示放進付款格，拿走商品時扣餘額，圖示永遠不會進背包。
 * 拿走就買、不再確認；Shift 點擊：可堆疊的東西一次最多 10 個，裝備一次 1 件。
 */
public class TradeShop implements Listener {

    public static final String GEMS = "gems", ARMOR = "armor", STONES = "stones", BARTER = "barter";

    /** 寶石售價（金幣）：初階 40、中階 150；高階（大招）不賣。 */
    public static final int GEM_PRICE = 40, GEM_PRICE_MID = 150;
    /** 每個元素的入門寶石。 */
    public static final List<String> STARTER = List.of("fireball", "ice_shard", "lightning_strike", "rock_shot", "venom_bolt", "summon_imp");

    private static final int MAX_USES = 99999;
    /** 標題印在材質包畫的淺色羊皮紙標題列上，用深棕色。 */
    private static final net.kyori.adventure.text.format.TextColor TITLE = net.kyori.adventure.text.format.TextColor.color(0x3B2A1A);
    private static final int BULK = 10;

    /** 一筆金幣交易。make 給物品；special 不給物品而是做一件事（回傳實收金幣，-1 表示沒做成）。 */
    private record Offer(String name, ItemStack display, int price, int shown, String lock, boolean bulk,
                         Function<Player, ItemStack> make, BiFunction<Player, PlayerData, Integer> special) {}

    private record Session(String shop, List<Offer> offers, boolean virtual) {}

    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey coinKey;
    private final Map<UUID, Session> sessions = new HashMap<>();

    public TradeShop(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.coinKey = new NamespacedKey(plugin, "shop_coin");
    }

    private static Component t(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    // ------------------------------------------------------------ 金幣圖示

    /** 百金幣（100）或十金幣（10）的付款圖示。 */
    private ItemStack coin(int value, int amount) {
        ItemStack st = new ItemStack(Material.GOLD_NUGGET, Math.max(1, amount));
        ItemMeta m = st.getItemMeta();
        m.customName(t(value == 100 ? "百金幣" : "十金幣", NamedTextColor.GOLD));
        m.lore(List.of(t("代表從你的金幣餘額扣款，不會進背包", NamedTextColor.GRAY)));
        m.setItemModel(new NamespacedKey("magicsurvival", value == 100 ? "coin_100" : "coin_10"));
        m.setMaxStackSize(99);
        m.getPersistentDataContainer().set(coinKey, PersistentDataType.INTEGER, value);
        st.setItemMeta(m);
        return st;
    }

    public boolean isCoin(ItemStack st) {
        return st != null && st.hasItemMeta() && st.getItemMeta().getPersistentDataContainer().has(coinKey, PersistentDataType.INTEGER);
    }

    /** 價格換成付款格要放的圖示（百、十各一格）。 */
    private List<ItemStack> coins(int shown) {
        List<ItemStack> out = new ArrayList<>();
        int h = shown / 100, ten = (shown % 100) / 10;
        if (h > 0) out.add(coin(100, h));
        if (ten > 0) out.add(coin(10, ten));
        if (out.isEmpty()) out.add(coin(10, 1));
        return out;
    }

    private static int roundUp10(int v) { return (v + 9) / 10 * 10; }

    // ------------------------------------------------------------ 開店

    public void open(Player p, String shop) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        p.closeInventory();
        String title = switch (shop) {
            case ARMOR -> "防具商人";
            case STONES -> "工藝石商人";
            case BARTER -> "金錠商人";
            default -> "寶石商人";
        };
        boolean virtual = !BARTER.equals(shop);
        Merchant m = Bukkit.createMerchant(virtual
                ? Component.text(title + "　｜　金幣 " + d.gold, TITLE)
                : Component.text(title + "　｜　用金錠交易", TITLE));
        List<MerchantRecipe> recipes = new ArrayList<>();
        List<Offer> offers = List.of();
        if (virtual) {
            offers = switch (shop) {
                case ARMOR -> armorOffers(p, d);
                case STONES -> stoneOffers();
                default -> gemOffers(d);
            };
            for (Offer o : offers) recipes.add(recipe(o, d));
        } else {
            recipes.addAll(plugin.barter().recipes());
        }
        m.setRecipes(recipes);
        sessions.put(p.getUniqueId(), new Session(shop, offers, virtual));
        p.openMerchant(m, true);
        if (virtual) p.playSound(p.getLocation(), Sound.ENTITY_VILLAGER_TRADE, 0.6f, 1.1f);
    }

    private MerchantRecipe recipe(Offer o, PlayerData d) {
        ItemStack result = o.display().clone();
        ItemMeta im = result.getItemMeta();
        List<Component> lore = im.hasLore() && im.lore() != null ? new ArrayList<>(im.lore()) : new ArrayList<>();
        lore.add(Component.empty());
        if (o.shown() != o.price()) lore.add(t("價格 " + o.shown() + " 金幣（實收 " + o.price() + "）", NamedTextColor.GOLD));
        else lore.add(t("價格 " + o.price() + " 金幣", NamedTextColor.GOLD));
        if (o.lock() != null) lore.add(t(o.lock(), NamedTextColor.RED));
        else if (d.gold < o.price()) lore.add(t("金幣不夠（你有 " + d.gold + "）", NamedTextColor.RED));
        else if (o.bulk()) lore.add(t("Shift 點擊一次買 " + BULK + " 個", NamedTextColor.GRAY));
        im.lore(lore);
        result.setItemMeta(im);
        MerchantRecipe r = new MerchantRecipe(result, 0, MAX_USES, false);
        r.setIngredients(coins(o.shown()));
        if (o.lock() != null || d.gold < o.price()) r.setUses(MAX_USES);   // 顯示成劃掉
        return r;
    }

    // ------------------------------------------------------------ 各商人的貨

    private static int gemPrice(Skills.Def def) {
        return "mid".equals(def.unlockTier()) ? GEM_PRICE_MID : GEM_PRICE;
    }

    /** 寶石商人：主修元素排最前面，入門寶石排在各元素的第一個；大招寶石不賣。 */
    private List<Offer> gemOffers(PlayerData d) {
        List<String> els = new ArrayList<>();
        if (!d.element.isEmpty() && Elements.PLAYABLE.contains(d.element)) els.add(d.element);
        for (String el : Elements.PLAYABLE) if (!els.contains(el)) els.add(el);
        List<Offer> out = new ArrayList<>();
        for (String el : els) {
            List<Skills.Def> defs = new ArrayList<>();
            for (Skills.Def df : Skills.all(el)) if (STARTER.contains(df.id())) defs.add(df);
            for (Skills.Def df : Skills.all(el)) {
                if (!STARTER.contains(df.id()) && "low".equals(df.unlockTier())) defs.add(df);
            }
            for (Skills.Def df : Skills.all(el)) if ("mid".equals(df.unlockTier())) defs.add(df);
            for (Skills.Def def : defs) {
                final String id = def.id();
                ItemStack disp = Gems.create(id);
                ItemMeta im = disp.getItemMeta();
                List<Component> lore = im.lore() == null ? new ArrayList<>() : new ArrayList<>(im.lore());
                lore.add(0, t(Elements.name(def.element()) + "系" + ("mid".equals(def.unlockTier()) ? "・中階" : "・初階")
                        + (STARTER.contains(id) ? "・入門" : ""), Elements.color(def.element())));
                im.lore(lore);
                disp.setItemMeta(im);
                int price = gemPrice(def);
                out.add(new Offer(def.name() + "寶石", disp, price, roundUp10(price), null, false, who -> Gems.create(id), null));
            }
        }
        return out;
    }

    /** 防具商人：第一筆是全部維修，之後是三階防具四部位、手套與項鍊。 */
    private List<Offer> armorOffers(Player p, PlayerData d) {
        List<Offer> out = new ArrayList<>();
        int cost = plugin.armor().totalRepairCost(p);
        ItemStack rep = new ItemStack(Material.ANVIL);
        ItemMeta rm = rep.getItemMeta();
        rm.customName(t(cost > 0 ? "全部維修" : "全部維修（裝備都完好）", NamedTextColor.GREEN));
        rm.lore(List.of(t("修好身上與背包裡所有防具的耐久", NamedTextColor.GRAY), t("不會拿到物品", NamedTextColor.DARK_GRAY)));
        rep.setItemMeta(rm);
        out.add(new Offer("全部維修", rep, Math.max(cost, 1), roundUp10(Math.max(cost, 1)), cost > 0 ? null : "裝備都完好，不用維修", false, null,
                (who, dd) -> {
                    if (plugin.armor().totalRepairCost(who) <= 0) {
                        who.sendActionBar(t("裝備都完好，不用維修。", NamedTextColor.GRAY));
                        return -1;
                    }
                    int r = plugin.armor().repairAll(who, dd);
                    if (r > 0) who.playSound(who.getLocation(), Sound.BLOCK_ANVIL_USE, 0.6f, 1.2f);
                    return r;
                }));
        for (int tier = 0; tier < 3; tier++) {
            final int tr = tier;
            String lock = d.xpTotal >= ArmorService.REQ_XP[tier] ? null : "需要累積修為 " + ArmorService.REQ_XP[tier] + " 以上";
            for (int part = 0; part < 4; part++) {
                final int pt = part;
                int price = ArmorService.price(tier, part);
                out.add(new Offer(ArmorService.partName(tier, part), plugin.armor().create(tier, part), price, roundUp10(price), lock, false,
                        who -> plugin.armor().create(tr, pt), null));
            }
            int ap = GearService.ACC_PRICE[tier];
            for (int part = 4; part <= 5; part++) {
                final int pt = part;
                out.add(new Offer(ArmorService.SERIES[tier] + GearService.ACC_NAME[part - 4], plugin.gear().createAccessory(tier, part), ap, roundUp10(ap), lock, false,
                        who -> plugin.gear().createAccessory(tr, pt), null));
            }
        }
        return out;
    }

    /** 工藝石商人：只賣便宜的 6 種（混沌、崇高、破裂、神聖不賣）。 */
    private List<Offer> stoneOffers() {
        List<Offer> out = new ArrayList<>();
        for (var st : ArmorService.STONES) {
            if (st.price() <= 0) continue;
            final String sid = st.id();
            out.add(new Offer(st.name(), plugin.armor().createStone(sid, 1), st.price(), roundUp10(st.price()), null, true,
                    who -> plugin.armor().createStone(sid, 1), null));
        }
        return out;
    }

    // ------------------------------------------------------------ 新手入門寶石

    /**
     * 主修元素的入門寶石。【暫定】劇情副本第一章還沒做，先在選完主修元素時直接給；
     * 第一章做好後改成在第一章第 4 步給（freeGemUsed 記錄是否已經給過）。
     */
    public void giveStarter(Player p, PlayerData d) {
        if (d.freeGemUsed || d.element.isEmpty()) return;
        for (String id : STARTER) {
            Skills.Def def = Skills.get(id);
            if (def == null || !def.element().equals(d.element)) continue;
            d.freeGemUsed = true;
            give(p, Gems.create(id));
            p.sendMessage(t("你拿到了入門寶石「" + def.name() + "」。拿在手上左鍵施放，右鍵設定。", NamedTextColor.GREEN));
            return;
        }
    }

    // ------------------------------------------------------------ 交易畫面的事件

    private Session session(Player p, org.bukkit.inventory.Inventory top) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null || !(top instanceof MerchantInventory)) return null;
        return s;
    }

    private void clearCoins(MerchantInventory mi) {
        for (int i = 0; i < 2; i++) if (isCoin(mi.getItem(i))) mi.setItem(i, null);
    }

    /** 選交易：先把付款格的金幣圖示清掉（原版會把付款格的東西退回背包），下一刻買得起才放回去。 */
    @EventHandler(priority = EventPriority.HIGH)
    public void onSelect(TradeSelectEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        MerchantInventory mi = e.getInventory();
        Session s = session(p, mi);
        if (s == null || !s.virtual()) return;
        clearCoins(mi);
        final int idx = e.getIndex();
        Bukkit.getScheduler().runTask(plugin, () -> fill(p, idx));
    }

    private void fill(Player p, int idx) {
        Session s = sessions.get(p.getUniqueId());
        if (s == null || !s.virtual() || !(p.getOpenInventory().getTopInventory() instanceof MerchantInventory mi)) return;
        if (mi.getSelectedRecipeIndex() != idx) return;
        if (idx < 0 || idx >= s.offers().size()) return;
        Offer o = s.offers().get(idx);
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        clearCoins(mi);
        if (mi.getItem(0) != null || mi.getItem(1) != null) return;     // 付款格有別的東西就不動
        if (o.lock() != null) {
            p.sendActionBar(t(o.lock(), NamedTextColor.RED));
            return;
        }
        if (d.gold < o.price()) {
            p.sendActionBar(t("金幣不夠：需要 " + o.price() + "，你有 " + d.gold, NamedTextColor.RED));
            return;
        }
        List<ItemStack> c = coins(o.shown());
        mi.setItem(0, c.get(0));
        if (c.size() > 1) mi.setItem(1, c.get(1));
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Session s = session(p, e.getView().getTopInventory());
        if (s == null || !s.virtual()) return;
        MerchantInventory mi = (MerchantInventory) e.getView().getTopInventory();
        int raw = e.getRawSlot();
        if (raw == 2) {
            e.setCancelled(true);
            ClickType ct = e.getClick();
            if (ct == ClickType.LEFT || ct == ClickType.RIGHT || ct == ClickType.SHIFT_LEFT || ct == ClickType.SHIFT_RIGHT) {
                if (isCoin(mi.getItem(0))) buy(p, mi, s, e.isShiftClick());
            }
            Bukkit.getScheduler().runTask(plugin, p::updateInventory);
            return;
        }
        if (raw == 0 || raw == 1) {
            e.setCancelled(true);
            return;
        }
        // 自己的背包：不讓 Shift 把東西塞進付款格，也不讓按數字鍵或雙擊動到上面三格
        if (e.isShiftClick() || e.getClick() == ClickType.DOUBLE_CLICK || isCoin(e.getCursor()) || isCoin(e.getCurrentItem())) {
            e.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        Session s = session(p, e.getView().getTopInventory());
        if (s == null || !s.virtual()) return;
        for (int raw : e.getRawSlots()) if (raw < 3) { e.setCancelled(true); return; }
    }

    private void buy(Player p, MerchantInventory mi, Session s, boolean shift) {
        int idx = mi.getSelectedRecipeIndex();
        if (idx < 0 || idx >= s.offers().size()) return;
        Offer o = s.offers().get(idx);
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        if (o.lock() != null) {
            p.sendActionBar(t(o.lock(), NamedTextColor.RED));
            clearCoins(mi);
            return;
        }
        int times = shift && o.bulk() ? BULK : 1;
        int bought = 0;
        long spent = 0;
        for (int i = 0; i < times; i++) {
            if (d.gold < o.price()) break;
            if (o.special() != null) {
                int r = o.special().apply(p, d);
                if (r >= 0) { bought++; spent += r; }
                break;
            }
            d.gold -= o.price();
            spent += o.price();
            give(p, o.make().apply(p));
            bought++;
        }
        if (bought == 0) {
            if (o.special() == null) p.sendActionBar(t("金幣不夠：需要 " + o.price() + "，你有 " + d.gold, NamedTextColor.RED));
            clearCoins(mi);
            return;
        }
        if (o.special() == null) p.playSound(p.getLocation(), Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.8f, 1.2f);
        p.sendActionBar(t((o.special() == null ? "買到「" + o.name() + "」" + (bought > 1 ? " ×" + bought : "") : o.name() + "完成")
                + "　−" + spent + " 金幣　剩 " + d.gold, NamedTextColor.GOLD));
        if (o.special() != null || d.gold < o.price()) clearCoins(mi);
    }

    private static void give(Player p, ItemStack it) {
        if (it == null) return;
        var left = p.getInventory().addItem(it);
        for (var x : left.values()) p.getWorld().dropItem(p.getLocation(), x);
    }

    /** 關畫面時（原版把付款格退回背包之前）把金幣圖示清掉。 */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getPlayer() instanceof Player p)) return;
        Session s = sessions.get(p.getUniqueId());
        if (s == null) return;
        if (e.getInventory() instanceof MerchantInventory mi) {
            clearCoins(mi);
            sessions.remove(p.getUniqueId());
        }
    }

    // ------------------------------------------------------------ 保險：金幣圖示跑出來就收掉

    @EventHandler(priority = EventPriority.LOWEST)
    public void onAnyClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p)) return;
        boolean ours = session(p, e.getView().getTopInventory()) != null;
        if (isCoin(e.getCursor())) {
            e.setCancelled(true);
            p.setItemOnCursor(null);
        }
        if (isCoin(e.getCurrentItem()) && !(ours && e.getRawSlot() >= 0 && e.getRawSlot() < 2)) {
            e.setCancelled(true);
            e.setCurrentItem(null);
        }
    }

    @EventHandler
    public void onDrop(PlayerDropItemEvent e) {
        if (isCoin(e.getItemDrop().getItemStack())) e.getItemDrop().remove();
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        purge(e.getPlayer());
    }

    public void purge(Player p) {
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) if (isCoin(inv.getItem(i))) inv.setItem(i, null);
        if (isCoin(p.getItemOnCursor())) p.setItemOnCursor(null);
    }

    public void shutdown() {
        for (UUID id : new ArrayList<>(sessions.keySet())) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) p.closeInventory();
        }
        sessions.clear();
    }
}
