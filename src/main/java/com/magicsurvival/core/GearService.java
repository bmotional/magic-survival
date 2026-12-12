package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.Tag;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPotionEffectEvent;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryAction;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerToggleFlightEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.RecipeChoice;
import org.bukkit.inventory.ShapedRecipe;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.util.Vector;

import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;

/**
 * 裝備詞綴、工藝台、手套／項鍊／腰帶三個新欄位、外觀開關與傳奇腰帶（設計書「工藝台」與「傳奇腰帶」，12/12 決定）。
 */
public final class GearService implements Listener {
    public static final String[] RARITY_NAME = {"普通", "魔法", "稀有"};
    private static final NamedTextColor[] RARITY_COLOR = {NamedTextColor.WHITE, NamedTextColor.BLUE, NamedTextColor.YELLOW};
    private static final TextColor ORANGE = TextColor.color(0xFF8C1A);
    public static final String[] ACC_NAME = {"手套", "項鍊"};
    /** 手套、項鍊的價格（照長靴：學徒 200、行者 500、賢者 1000）【暫定】。 */
    public static final int[] ACC_PRICE = {200, 500, 1000};
    /** 強行刻詞綴的花費（12/12 決定）：T5 初階 20、T4 初階 50、T3 中階 15、T2 高階 8。 */
    private static final String[] FORCE_TIER = {"", "", "high", "mid", "low", "low"};
    private static final int[] FORCE_AMT = {0, 0, 8, 15, 50, 20};
    /** 高階工藝石：首領戰每人掉 1 顆的機率，與抽哪顆的權重（混沌 4、神聖 3、崇高 2、破裂 1）。 */
    public static final double[] HIGH_STONE_BOSS = {0.10, 0.25, 0.50, 1.0};
    private static final String[] HIGH_STONES = {"chaos", "divine", "exalt", "fracture"};
    private static final int[] HIGH_WEIGHT = {4, 3, 2, 1};

    private final MagicSurvivalPlugin plugin;
    private final Random rng = new Random();
    private final NamespacedKey kRarity, kAffix, kAccPart, kAccSeries, kBelt, kBeltRoll, kTable, kRecipe;
    /** 反序列化快取：字串 → 物品（避免每 0.5 秒重解）。 */
    private final Map<String, ItemStack> decoded = new HashMap<>();
    /** 腰帶的即時狀態。 */
    private final Map<UUID, Long> lastMove = new HashMap<>();
    private final Map<UUID, Long> stormUntil = new HashMap<>();
    private final Map<UUID, Long> jumpReady = new HashMap<>();
    private final Set<UUID> flightByBelt = new HashSet<>();
    private final Set<UUID> noFall = new HashSet<>();
    private final Set<UUID> extendingSlow = new HashSet<>();

    public GearService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        kRarity = new NamespacedKey(plugin, "gear_rarity");
        kAffix = new NamespacedKey(plugin, "gear_affix");
        kAccPart = new NamespacedKey(plugin, "gear_acc");
        kAccSeries = new NamespacedKey(plugin, "gear_series");
        kBelt = new NamespacedKey(plugin, "belt_id");
        kBeltRoll = new NamespacedKey(plugin, "belt_roll");
        kTable = new NamespacedKey(plugin, "craft_table");
        kRecipe = new NamespacedKey(plugin, "craft_table_recipe");
    }

    public void start() {
        // 工藝台配方：上排 3 鐵錠、中排 木板・合成台・木板、下排 3 木板（12/12 決定）
        try {
            Bukkit.removeRecipe(kRecipe);
            ShapedRecipe r = new ShapedRecipe(kRecipe, createTable());
            r.shape("III", "PCP", "PPP");
            r.setIngredient('I', Material.IRON_INGOT);
            r.setIngredient('C', Material.CRAFTING_TABLE);
            r.setIngredient('P', new RecipeChoice.MaterialChoice(Tag.PLANKS));
            Bukkit.addRecipe(r);
        } catch (Exception ex) {
            plugin.getLogger().warning("工藝台配方註冊失敗：" + ex.getMessage());
        }
        Bukkit.getScheduler().runTaskTimer(plugin, this::beltTick, 20L, 5L);
    }

    private static Component line(String s, TextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private static void give(Player p, ItemStack it) {
        if (it == null) return;
        var left = p.getInventory().addItem(it);
        for (var x : left.values()) p.getWorld().dropItem(p.getLocation(), x);
    }

    // ================================================================ 物品辨識

    private ArmorService armor() { return plugin.armor(); }

    /** 部位：0 頭、1 胸、2 腿、3 鞋、4 手套、5 項鍊；-1＝不是能改詞綴的裝備。 */
    public int partOf(ItemStack st) {
        if (st == null || !st.hasItemMeta()) return -1;
        var pdc = st.getItemMeta().getPersistentDataContainer();
        if (pdc.has(armor().tierKey(), PersistentDataType.INTEGER)) return ArmorService.partIndex(pdc.get(armor().partKey(), PersistentDataType.STRING));
        String a = pdc.get(kAccPart, PersistentDataType.STRING);
        if ("gloves".equals(a)) return 4;
        if ("neck".equals(a)) return 5;
        return -1;
    }

    public int seriesOf(ItemStack st) {
        var pdc = st.getItemMeta().getPersistentDataContainer();
        Integer t = pdc.get(armor().tierKey(), PersistentDataType.INTEGER);
        if (t == null) t = pdc.get(kAccSeries, PersistentDataType.INTEGER);
        return t == null ? 0 : Math.max(0, Math.min(2, t));
    }

    public boolean isGear(ItemStack st) { return partOf(st) >= 0; }

    public boolean isBelt(ItemStack st) {
        return st != null && st.hasItemMeta() && st.getItemMeta().getPersistentDataContainer().has(kBelt, PersistentDataType.STRING);
    }

    public String beltIdOf(ItemStack st) {
        return isBelt(st) ? st.getItemMeta().getPersistentDataContainer().get(kBelt, PersistentDataType.STRING) : null;
    }

    public boolean isTable(ItemStack st) {
        return st != null && st.hasItemMeta() && st.getItemMeta().getPersistentDataContainer().has(kTable, PersistentDataType.BYTE);
    }

    public String stoneOf(ItemStack st) {
        if (st == null || !st.hasItemMeta()) return null;
        return st.getItemMeta().getPersistentDataContainer().get(armor().stoneKey(), PersistentDataType.STRING);
    }

    public int rarity(ItemStack st) {
        return st.getItemMeta().getPersistentDataContainer().getOrDefault(kRarity, PersistentDataType.INTEGER, 0);
    }

    public List<Affixes.Roll> rolls(ItemStack st) {
        return Affixes.decode(st.getItemMeta().getPersistentDataContainer().get(kAffix, PersistentDataType.STRING));
    }

    private void write(ItemStack st, int rarity, List<Affixes.Roll> rolls) {
        ItemMeta m = st.getItemMeta();
        var pdc = m.getPersistentDataContainer();
        pdc.set(kRarity, PersistentDataType.INTEGER, rarity);
        pdc.set(kAffix, PersistentDataType.STRING, Affixes.encode(rolls));
        st.setItemMeta(m);
        relore(st);
    }

    public void relore(ItemStack st) {
        if (st == null || !st.hasItemMeta()) return;
        if (armor().isArmor(st)) { armor().relore(st); return; }
        if (isBelt(st)) { reloreBelt(st); return; }
        int part = partOf(st);
        if (part < 4) return;
        ItemMeta m = st.getItemMeta();
        List<Component> lore = new ArrayList<>();
        lore.add(line(ACC_NAME[part - 4] + "（只在裝備欄有效，身上不顯示）", NamedTextColor.GRAY));
        decorate(m, lore, ArmorService.SERIES[seriesOf(st)] + ACC_NAME[part - 4]);
        m.lore(lore);
        st.setItemMeta(m);
    }

    /** 防具與飾品共用：名稱顏色依稀有度，說明欄加上詞綴與前後綴數量。 */
    public void decorate(ItemMeta m, List<Component> lore, String baseName) {
        var pdc = m.getPersistentDataContainer();
        int r = pdc.getOrDefault(kRarity, PersistentDataType.INTEGER, 0);
        List<Affixes.Roll> rolls = Affixes.decode(pdc.get(kAffix, PersistentDataType.STRING));
        m.customName(Component.text(baseName, RARITY_COLOR[Math.max(0, Math.min(2, r))]).decoration(TextDecoration.ITALIC, false));
        lore.add(line(RARITY_NAME[Math.max(0, Math.min(2, r))] + "裝備", RARITY_COLOR[Math.max(0, Math.min(2, r))]));
        for (int pass = 0; pass < 2; pass++) {
            for (Affixes.Roll a : rolls) {
                if (a.def() == null || a.def().prefix() != (pass == 0)) continue;
                String txt = (a.fractured() ? "破裂　" : "") + Affixes.format(a.def(), a.value()) + "　T" + a.tier();
                lore.add(line(txt, a.fractured() ? NamedTextColor.RED : NamedTextColor.AQUA));
            }
        }
        if (r > 0) {
            int max = r == 1 ? 1 : 3;
            lore.add(line("前綴 " + Affixes.count(rolls, true) + "／" + max + "　後綴 " + Affixes.count(rolls, false) + "／" + max, NamedTextColor.DARK_GRAY));
        }
        m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
    }

    // ================================================================ 建立物品

    public ItemStack createAccessory(int series, int part) {
        ItemStack st = new ItemStack(part == 4 ? Material.LEATHER : Material.AMETHYST_SHARD);
        ItemMeta m = st.getItemMeta();
        var pdc = m.getPersistentDataContainer();
        pdc.set(kAccPart, PersistentDataType.STRING, part == 4 ? "gloves" : "neck");
        pdc.set(kAccSeries, PersistentDataType.INTEGER, series);
        pdc.set(kRarity, PersistentDataType.INTEGER, 0);
        m.setMaxStackSize(1);
        st.setItemMeta(m);
        relore(st);
        return st;
    }

    public ItemStack createBelt(Belts.Def def, double[] v) {
        ItemStack st = new ItemStack(Material.LEAD);
        ItemMeta m = st.getItemMeta();
        var pdc = m.getPersistentDataContainer();
        pdc.set(kBelt, PersistentDataType.STRING, def.id());
        pdc.set(kBeltRoll, PersistentDataType.STRING, joinRolls(v));
        m.setMaxStackSize(1);
        m.setEnchantmentGlintOverride(true);
        st.setItemMeta(m);
        reloreBelt(st);
        return st;
    }

    public ItemStack createBelt(String id) {
        Belts.Def d = Belts.get(id);
        return d == null ? null : createBelt(d, Belts.roll(d, rng));
    }

    private static String joinRolls(double[] v) {
        StringBuilder sb = new StringBuilder();
        for (double x : v) { if (sb.length() > 0) sb.append(','); sb.append(x); }
        return sb.toString();
    }

    private double[] beltRolls(ItemStack st) {
        String s = st.getItemMeta().getPersistentDataContainer().getOrDefault(kBeltRoll, PersistentDataType.STRING, "");
        if (s.isEmpty()) return new double[0];
        String[] a = s.split(",");
        double[] v = new double[a.length];
        for (int i = 0; i < a.length; i++) { try { v[i] = Double.parseDouble(a[i]); } catch (NumberFormatException ignored) { } }
        return v;
    }

    private Belts.Def beltDef(ItemStack st) {
        return Belts.get(st.getItemMeta().getPersistentDataContainer().get(kBelt, PersistentDataType.STRING));
    }

    private void reloreBelt(ItemStack st) {
        Belts.Def d = beltDef(st);
        if (d == null) return;
        ItemMeta m = st.getItemMeta();
        m.customName(Component.text(d.name(), ORANGE).decoration(TextDecoration.ITALIC, false));
        List<Component> lore = new ArrayList<>();
        lore.add(line("傳奇腰帶（放進裝備欄的腰帶格才有效）", ORANGE));
        for (String s : Belts.effectLines(d, beltRolls(st))) lore.add(line(s, NamedTextColor.AQUA));
        for (String s : d.sides()) lore.add(line("副作用：" + s, NamedTextColor.RED));
        lore.add(line("神聖石可以重擲括號裡的浮動數字", NamedTextColor.DARK_GRAY));
        m.lore(lore);
        m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        st.setItemMeta(m);
    }

    public ItemStack createTable() {
        ItemStack st = new ItemStack(Material.CRAFTING_TABLE);
        ItemMeta m = st.getItemMeta();
        m.customName(Component.text("工藝台", NamedTextColor.GOLD).decoration(TextDecoration.ITALIC, false));
        m.lore(List.of(line("拿在手上按右鍵打開，不能放到地上", NamedTextColor.GRAY),
                line("一格放裝備、一格放工藝石，或強行刻上指定詞綴", NamedTextColor.GRAY)));
        m.getPersistentDataContainer().set(kTable, PersistentDataType.BYTE, (byte) 1);
        m.setMaxStackSize(1);
        st.setItemMeta(m);
        return st;
    }

    public static String stoneDesc(String id) {
        return switch (id) {
            case "reforge" -> "魔法、稀有 → 移除詞綴變回普通（破裂那條保留）";
            case "transmute" -> "普通 → 魔法，抽 1 條";
            case "augment" -> "只有 1 條的魔法 → 補上另一側 1 條";
            case "alter" -> "魔法 → 重抽為 1～2 條（破裂那條保留）";
            case "regal" -> "魔法 → 升為稀有，再加 1 條";
            case "alchemy" -> "普通 → 升為稀有，抽 3～6 條";
            case "chaos" -> "稀有 → 重抽為 3～6 條（破裂那條保留）";
            case "exalt" -> "1～5 條的稀有 → 加 1 條";
            case "fracture" -> "至少 4 條的稀有 → 隨機 1 條永久鎖定";
            case "divine" -> "魔法、稀有、傳奇腰帶 → 重擲數值，階級不變";
            default -> "";
        };
    }

    // ================================================================ 工藝石規則

    private boolean addRandom(List<Affixes.Roll> rolls, int part, int series, int rarity) {
        int max = rarity == 1 ? 1 : 3;
        List<Boolean> sides = new ArrayList<>();
        for (boolean pre : new boolean[]{true, false}) {
            if (Affixes.count(rolls, pre) < max && !Affixes.candidates(part, pre, rolls).isEmpty()) sides.add(pre);
        }
        if (sides.isEmpty()) return false;
        boolean pre = sides.get(rng.nextInt(sides.size()));
        List<Affixes.Def> c = Affixes.candidates(part, pre, rolls);
        Affixes.Def d = c.get(rng.nextInt(c.size()));
        int tier = Affixes.rollTier(series, rng);
        rolls.add(new Affixes.Roll(d.id(), tier, Affixes.rollValue(d, tier, rng), false));
        return true;
    }

    private static Affixes.Roll fracturedOf(List<Affixes.Roll> rolls) {
        for (Affixes.Roll r : rolls) if (r.fractured()) return r;
        return null;
    }

    /** 對裝備使用一顆工藝石。成功回傳 null（裝備已改好），失敗回傳原因（裝備不變）。 */
    public String applyStone(ItemStack gear, String stone) {
        if (gear == null || stone == null) return "要放一件裝備和一顆工藝石";
        if (isBelt(gear)) {
            if (!stone.equals("divine")) return "傳奇腰帶只能用神聖石";
            Belts.Def d = beltDef(gear);
            if (d == null) return "這條腰帶壞掉了";
            ItemMeta m = gear.getItemMeta();
            m.getPersistentDataContainer().set(kBeltRoll, PersistentDataType.STRING, joinRolls(Belts.roll(d, rng)));
            gear.setItemMeta(m);
            reloreBelt(gear);
            return null;
        }
        int part = partOf(gear);
        if (part < 0) return "這個東西不能改造";
        int series = seriesOf(gear);
        int r = rarity(gear);
        List<Affixes.Roll> rolls = rolls(gear);
        Affixes.Roll fr = fracturedOf(rolls);
        switch (stone) {
            case "reforge" -> {
                if (r == 0) return "重鑄石不能用在普通裝備";
                rolls.clear();
                if (fr != null) { rolls.add(fr); write(gear, 1, rolls); } else write(gear, 0, rolls);
            }
            case "transmute" -> {
                if (r != 0) return "變變石只能用在普通裝備";
                if (!addRandom(rolls, part, series, 1)) return "這件裝備沒有能抽的詞綴";
                write(gear, 1, rolls);
            }
            case "augment" -> {
                if (r != 1 || rolls.size() != 1) return "增幅石只能用在只有 1 條詞綴的魔法裝備";
                if (!addRandom(rolls, part, series, 1)) return "另一側沒有能抽的詞綴";
                write(gear, 1, rolls);
            }
            case "alter" -> {
                if (r != 1) return "改造石只能用在魔法裝備";
                if (fr != null && rolls.size() == 1 && Affixes.candidates(part, !fr.def().prefix(), List.of(fr)).isEmpty()) return "除了破裂那條，沒有能重抽的詞綴";
                int n = 1 + rng.nextInt(2);
                rolls.clear();
                if (fr != null) rolls.add(fr);
                int guard = 0;
                while (rolls.size() < n && guard++ < 4) if (!addRandom(rolls, part, series, 1)) break;
                if (rolls.isEmpty()) addRandom(rolls, part, series, 1);
                write(gear, 1, rolls);
            }
            case "regal" -> {
                if (r != 1) return "富豪石只能用在魔法裝備";
                if (!addRandom(rolls, part, series, 2)) return "這件裝備已經沒有能加的詞綴";
                write(gear, 2, rolls);
            }
            case "alchemy" -> {
                if (r != 0) return "點金石只能用在普通裝備";
                int n = 3 + rng.nextInt(4);
                for (int i = 0; i < n; i++) if (!addRandom(rolls, part, series, 2)) break;
                if (rolls.isEmpty()) return "這件裝備沒有能抽的詞綴";
                write(gear, 2, rolls);
            }
            case "chaos" -> {
                if (r != 2) return "混沌石只能用在稀有裝備";
                int n = 3 + rng.nextInt(4);
                rolls.clear();
                if (fr != null) rolls.add(fr);
                int guard = 0;
                while (rolls.size() < n && guard++ < 8) if (!addRandom(rolls, part, series, 2)) break;
                if (rolls.isEmpty()) return "這件裝備沒有能抽的詞綴";
                write(gear, 2, rolls);
            }
            case "exalt" -> {
                if (r != 2 || rolls.isEmpty() || rolls.size() > 5) return "崇高石只能用在 1～5 條詞綴的稀有裝備";
                if (!addRandom(rolls, part, series, 2)) return "這件裝備已經沒有能加的詞綴";
                write(gear, 2, rolls);
            }
            case "fracture" -> {
                if (r != 2 || rolls.size() < 4) return "破裂石只能用在至少 4 條詞綴的稀有裝備";
                if (fr != null) return "每件裝備最多 1 條破裂詞綴";
                int i = rng.nextInt(rolls.size());
                rolls.set(i, rolls.get(i).fracture());
                write(gear, 2, rolls);
            }
            case "divine" -> {
                if (r == 0) return "神聖石不能用在普通裝備";
                boolean any = false;
                for (int i = 0; i < rolls.size(); i++) {
                    Affixes.Roll a = rolls.get(i);
                    if (a.fractured() || a.def() == null) continue;
                    rolls.set(i, new Affixes.Roll(a.id(), a.tier(), Affixes.rollValue(a.def(), a.tier(), rng), false));
                    any = true;
                }
                if (!any) return "只有破裂詞綴，沒有能重擲的數值";
                write(gear, r, rolls);
            }
            default -> { return "不認得這顆石頭"; }
        }
        return null;
    }

    // ---------------------------------------------------------------- 強行刻詞綴

    /** 能強行刻上的詞綴（普通刻上變魔法；魔法、稀有只補空著的那一側）。 */
    public List<Affixes.Def> forceCandidates(ItemStack gear) {
        List<Affixes.Def> out = new ArrayList<>();
        if (gear == null || isBelt(gear)) return out;
        int part = partOf(gear);
        if (part < 0) return out;
        int r = rarity(gear);
        int max = r == 2 ? 3 : 1;
        List<Affixes.Roll> rolls = rolls(gear);
        for (boolean pre : new boolean[]{true, false}) {
            if (Affixes.count(rolls, pre) >= max) continue;
            out.addAll(Affixes.candidates(part, pre, rolls));
        }
        return out;
    }

    /** 能強行刻的最高階級：最高 T2，學徒系列只到 T3。 */
    public int forceBest(ItemStack gear) { return Math.max(2, Affixes.SERIES_BEST[seriesOf(gear)]); }

    public static String forceCostText(int tier) {
        return FORCE_AMT[tier] + " " + PlayerData.tierName(FORCE_TIER[tier]);
    }

    public String force(Player p, ItemStack gear, String affixId, int tier) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return "讀不到你的資料";
        Affixes.Def def = Affixes.get(affixId);
        if (def == null || !forceCandidates(gear).contains(def)) return "這件裝備不能再刻這條詞綴";
        if (tier < forceBest(gear) || tier > 5) return "這件裝備刻不到 T" + tier;
        String st = FORCE_TIER[tier];
        int amt = FORCE_AMT[tier];
        if (d.stones(st) < amt) return PlayerData.tierName(st) + "不夠（需要 " + amt + "，你有 " + d.stones(st) + "）";
        d.addStones(st, -amt);
        List<Affixes.Roll> rolls = rolls(gear);
        rolls.add(new Affixes.Roll(def.id(), tier, Affixes.rollValue(def, tier, rng), false));
        write(gear, Math.max(1, rarity(gear)), rolls);
        return null;
    }

    // ================================================================ 數值加總

    private ItemStack decode(String s) {
        if (s == null || s.isEmpty()) return null;
        ItemStack c = decoded.get(s);
        if (c != null) return c;
        try {
            c = ItemStack.deserializeBytes(Base64.getDecoder().decode(s));
        } catch (Exception ex) {
            return null;
        }
        if (decoded.size() > 512) decoded.clear();
        decoded.put(s, c);
        return c;
    }

    private static String encodeItem(ItemStack st) {
        if (st == null || st.getType().isAir()) return "";
        return Base64.getEncoder().encodeToString(st.serializeAsBytes());
    }

    public ItemStack slotItem(PlayerData d, int slot) {
        return decode(switch (slot) { case 0 -> d.gearGloves; case 1 -> d.gearNeck; default -> d.gearBelt; });
    }

    public void setSlotItem(PlayerData d, int slot, ItemStack st) {
        String s = encodeItem(st);
        switch (slot) {
            case 0 -> d.gearGloves = s;
            case 1 -> d.gearNeck = s;
            default -> d.gearBelt = s;
        }
    }

    /** 重算裝備詞綴與腰帶效果，回傳要加進護甲乘區的減傷比例。ArmorService 每 0.5 秒呼叫。 */
    public double recompute(Player p, PlayerData d) {
        d.eqHp = d.eqMana = d.eqSpell = d.eqSummon = d.eqMove = d.eqFlat = d.eqCast = d.eqMregen = d.eqHregenPct = d.eqCdr = 0;
        double dr = 0, resElem = 0, resPhys = 0, resPoison = 0;
        var inv = p.getInventory();
        List<ItemStack> worn = new ArrayList<>();
        for (ItemStack st : new ItemStack[]{inv.getHelmet(), inv.getChestplate(), inv.getLeggings(), inv.getBoots()}) {
            if (armor().isArmor(st) && !armor().locked(st)) worn.add(st);
        }
        ItemStack gl = slotItem(d, 0), nk = slotItem(d, 1);
        if (gl != null && partOf(gl) == 4) worn.add(gl);
        if (nk != null && partOf(nk) == 5) worn.add(nk);
        for (ItemStack st : worn) {
            for (Affixes.Roll a : rolls(st)) {
                double v = a.value();
                switch (a.id()) {
                    case "life" -> d.eqHp += v;
                    case "dr" -> dr += v;
                    case "mana" -> d.eqMana += v;
                    case "spell" -> d.eqSpell += v;
                    case "summon" -> d.eqSummon += v;
                    case "move" -> d.eqMove += v;
                    case "flat" -> d.eqFlat += v;
                    case "res_elem" -> resElem += v;
                    case "res_phys" -> resPhys += v;
                    case "res_poison" -> resPoison += v;
                    case "cast" -> d.eqCast += v;
                    case "mregen" -> d.eqMregen += v;
                    case "hregen" -> d.eqHregenPct += v;
                    case "cdr" -> d.eqCdr += v;
                    default -> { }
                }
            }
        }
        d.eqMove = Math.min(0.35, d.eqMove);       // 鞋子移速詞綴上限 35%
        d.resists.put("fire", resElem);
        d.resists.put("ice", resElem);
        d.resists.put("lightning", resElem);
        d.resists.put("physical", resPhys);
        d.resists.put("poison", resPoison);
        applyBelt(p, d);
        if (d.hp > d.maxHp()) d.hp = d.maxHp();
        if (d.mana > d.maxMana()) d.mana = d.maxMana();
        applyLook(p, d);
        return dr;
    }

    private void applyBelt(Player p, PlayerData d) {
        d.beltHp = d.beltHpPct = d.beltSpell = d.beltCdr = d.beltCdrCap = d.beltMove = d.beltRootDr = d.beltGeneral = d.beltLoot = 0;
        d.beltShield = d.beltRootRegen = d.beltJumpCd = 0;
        d.beltTakenMult = d.beltHealMult = d.beltWildTaken = d.beltBasicMult = d.beltSlowMult = 1.0;
        d.beltNoHregen = d.beltBurn = false;
        d.resCapElem = 0.75;
        ItemStack b = slotItem(d, 2);
        Belts.Def def = b != null && isBelt(b) ? beltDef(b) : null;
        if (def == null) return;
        double[] v = beltRolls(b);
        double v0 = v.length > 0 ? v[0] : def.ranges().get(0).lo();
        long now = System.currentTimeMillis();
        UUID id = p.getUniqueId();
        switch (def.id()) {
            case "jotunn" -> { d.beltHp = v0; d.resCapElem = 0.80; d.beltMove = -0.10; }
            case "shieldmaiden" -> { d.beltShield = v0; d.beltHealMult = 0.6; }
            case "yggdrasil" -> {
                Long lm = lastMove.get(id);
                if (lm != null && now - lm >= 1000) {
                    d.beltRootRegen = v0;
                    d.beltRootDr = v.length > 1 ? v[1] : 0.10;
                }
            }
            case "sleipnir" -> {
                d.beltMove = v0 + (now - d.lastCombatMs >= 3000 ? 0.15 : 0);
                d.beltSlowMult = 1.3;
            }
            case "hermes" -> { d.beltHpPct = 0.10; d.beltJumpCd = v0; }
            case "stormwalker" -> {
                Long u = stormUntil.get(id);
                if (u != null && now < u) d.beltMove = v0;
                d.beltBasicMult = 1.15;
            }
            case "berserker" -> { d.beltGeneral = v0; d.beltTakenMult = 1.15; d.beltNoHregen = true; }
            case "surtr" -> { d.beltSpell = v0; d.beltBurn = true; }
            case "odin" -> { d.beltCdr = v0; d.beltCdrCap = 0.70; d.beltHpPct = 0.25; }
            case "fafnir" -> { d.beltLoot = v0; d.beltWildTaken = 1.25; }
            default -> { }
        }
    }

    // ================================================================ 外觀開關

    private static final EquipmentSlot[] ARMOR_SLOTS = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};

    /** 頭、胸、腿、鞋：關掉外觀時把穿戴模型拿掉（效果照常），打開時還原。 */
    @SuppressWarnings("UnstableApiUsage")
    private void applyLook(Player p, PlayerData d) {
        var inv = p.getInventory();
        for (int i = 0; i < 4; i++) {
            ItemStack st = inv.getItem(ARMOR_SLOTS[i]);
            if (!armor().isArmor(st)) continue;
            var eq = st.getData(io.papermc.paper.datacomponent.DataComponentTypes.EQUIPPABLE);
            if (eq == null) continue;
            net.kyori.adventure.key.Key want = d.hideArmor ? null : assetOf(st.getType());
            net.kyori.adventure.key.Key cur = eq.assetId();
            if (java.util.Objects.equals(cur, want)) continue;
            st.setData(io.papermc.paper.datacomponent.DataComponentTypes.EQUIPPABLE,
                    io.papermc.paper.datacomponent.item.Equippable.equippable(ARMOR_SLOTS[i]).assetId(want).build());
            inv.setItem(ARMOR_SLOTS[i], st);
        }
    }

    private static net.kyori.adventure.key.Key assetOf(Material m) {
        String n = m.name();
        String a = n.startsWith("LEATHER_") ? "leather" : n.startsWith("CHAINMAIL_") ? "chainmail" : n.startsWith("IRON_") ? "iron"
                : n.startsWith("GOLDEN_") ? "gold" : n.startsWith("DIAMOND_") ? "diamond" : "netherite";
        return net.kyori.adventure.key.Key.key("minecraft", a);
    }

    // ================================================================ 腰帶的即時效果

    private void beltTick() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            PlayerData d = plugin.data().get(p);
            if (d == null) continue;
            UUID id = p.getUniqueId();
            boolean hermes = d.beltJumpCd > 0 && !d.spirit && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE);
            if (hermes) {
                if (((org.bukkit.entity.Entity) p).isOnGround()) {
                    noFall.remove(id);
                    long ready = jumpReady.getOrDefault(id, 0L);
                    if (System.currentTimeMillis() >= ready && !p.getAllowFlight()) {
                        p.setAllowFlight(true);
                        flightByBelt.add(id);
                    }
                }
            } else if (flightByBelt.remove(id) && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)) {
                p.setAllowFlight(false);
                p.setFlying(false);
            }
        }
    }

    /** 走動就重置世界樹根帶的計時（只看水平位移）。 */
    @EventHandler(ignoreCancelled = true)
    public void onMove(org.bukkit.event.player.PlayerMoveEvent e) {
        var f = e.getFrom();
        var t = e.getTo();
        if (Math.abs(f.getX() - t.getX()) > 0.01 || Math.abs(f.getZ() - t.getZ()) > 0.01 || Math.abs(f.getY() - t.getY()) > 0.3) {
            lastMove.put(e.getPlayer().getUniqueId(), System.currentTimeMillis());
        } else {
            lastMove.putIfAbsent(e.getPlayer().getUniqueId(), System.currentTimeMillis());
        }
    }

    /** 位移技能、擊退也算移動（CombatService、首領呼叫）。 */
    public void markMoved(Player p) { lastMove.put(p.getUniqueId(), System.currentTimeMillis()); }

    /** 施放技能：暴風行者腰帶的加速 2 秒（只刷新時間、不疊加）。 */
    public void onSkillCast(Player p) {
        stormUntil.put(p.getUniqueId(), System.currentTimeMillis() + 2000);
        PlayerData d = plugin.data().get(p);
        if (d != null && "stormwalker".equals(beltId(d))) applyBelt(p, d);
        if (d != null) Auras.applyMove(p, d);
    }

    public String beltId(PlayerData d) {
        ItemStack b = slotItem(d, 2);
        return b != null && isBelt(b) ? b.getItemMeta().getPersistentDataContainer().get(kBelt, PersistentDataType.STRING) : null;
    }

    /** 赫爾墨斯翼帶：空中再跳一次（朝面向方向衝刺）。 */
    @EventHandler(priority = EventPriority.HIGH)
    public void onToggleFlight(PlayerToggleFlightEvent e) {
        Player p = e.getPlayer();
        if (!flightByBelt.contains(p.getUniqueId())) return;
        if (p.getGameMode() != GameMode.SURVIVAL && p.getGameMode() != GameMode.ADVENTURE) return;
        e.setCancelled(true);
        p.setAllowFlight(false);
        p.setFlying(false);
        flightByBelt.remove(p.getUniqueId());
        PlayerData d = plugin.data().get(p);
        if (d == null || d.beltJumpCd <= 0 || Status.isStunned(p)) return;
        Vector dir = p.getLocation().getDirection().setY(0);
        if (dir.lengthSquared() < 1e-6) dir = new Vector(0, 0, 0); else dir.normalize().multiply(0.9);
        p.setVelocity(dir.setY(0.55));
        p.setFallDistance(0);
        noFall.add(p.getUniqueId());
        markMoved(p);
        jumpReady.put(p.getUniqueId(), System.currentTimeMillis() + (long) (d.beltJumpCd * 1000));
        p.getWorld().playSound(p.getLocation(), Sound.ENTITY_PHANTOM_FLAP, 0.8f, 1.6f);
        p.getWorld().spawnParticle(org.bukkit.Particle.CLOUD, p.getLocation(), 8, 0.3, 0.1, 0.3, 0.02);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onFall(EntityDamageEvent e) {
        if (e.getCause() != EntityDamageEvent.DamageCause.FALL || !(e.getEntity() instanceof Player p)) return;
        if (noFall.remove(p.getUniqueId())) e.setCancelled(true);
    }

    /** 斯雷普尼爾韁帶的副作用：受到的緩速時間 +30%。 */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onPotion(EntityPotionEffectEvent e) {
        if (!(e.getEntity() instanceof Player p)) return;
        PotionEffect ne = e.getNewEffect();
        if (ne == null || ne.getType() != PotionEffectType.SLOWNESS || ne.getAmplifier() >= 4) return;
        if (e.getAction() != EntityPotionEffectEvent.Action.ADDED && e.getAction() != EntityPotionEffectEvent.Action.CHANGED) return;
        if (extendingSlow.contains(p.getUniqueId())) return;
        PlayerData d = plugin.data().get(p);
        if (d == null || d.beltSlowMult <= 1.0) return;
        e.setCancelled(true);
        PotionEffect longer = new PotionEffect(ne.getType(), (int) Math.round(ne.getDuration() * d.beltSlowMult), ne.getAmplifier(), ne.isAmbient(), ne.hasParticles(), ne.hasIcon());
        extendingSlow.add(p.getUniqueId());
        try {
            p.addPotionEffect(longer);
        } finally {
            extendingSlow.remove(p.getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID id = e.getPlayer().getUniqueId();
        if (flightByBelt.remove(id)) { e.getPlayer().setAllowFlight(false); e.getPlayer().setFlying(false); }
        lastMove.remove(id);
        stormUntil.remove(id);
        noFall.remove(id);
    }

    // ================================================================ 掉落

    public ItemStack rollHighStone() {
        int total = 0;
        for (int w : HIGH_WEIGHT) total += w;
        int r = rng.nextInt(total);
        for (int i = 0; i < HIGH_STONES.length; i++) {
            r -= HIGH_WEIGHT[i];
            if (r < 0) return armor().createStone(HIGH_STONES[i], 1);
        }
        return armor().createStone("chaos", 1);
    }

    /** 首領戰結算：高階工藝石與傳奇腰帶（被淘汰的人機率減半）。 */
    public void bossRewards(Player p, String bossId, int difficulty, double mult) {
        int df = Math.max(0, Math.min(3, difficulty));
        if (rng.nextDouble() < HIGH_STONE_BOSS[df] * mult) {
            ItemStack s = rollHighStone();
            give(p, s);
            p.sendMessage(Component.text("得到高階工藝石：", NamedTextColor.LIGHT_PURPLE).append(s.getItemMeta().customName()));
        }
        if (rng.nextDouble() < Belts.BOSS_CHANCE[df] * mult) {
            Belts.Def b = Belts.pick(Belts.fromBoss(bossId), rng);
            if (b != null) announceBelt(p, b);
        }
        if (rng.nextDouble() < ACC_BOSS[df] * mult) {
            var bt = BossRegistry.find(bossId);
            String tr = bt == null ? "白" : bt.tier();
            dropAccessory(p, tr.equals("白") ? 0 : tr.equals("藍") ? 1 : 2);
        }
    }

    /** 首領與副本掉有詞綴的手套、項鍊（12/12 決定兩種來源都有；機率【暫定】）。 */
    public static final double[] ACC_BOSS = {0.08, 0.15, 0.25, 0.40};
    public static final double[] ACC_DUNGEON = {0.05, 0.10, 0.15, 0.25};

    public ItemStack rollAccessory(int series) {
        ItemStack st = createAccessory(series, rng.nextBoolean() ? 4 : 5);
        applyStone(st, rng.nextDouble() < 0.7 ? "transmute" : "alchemy");
        return st;
    }

    private void dropAccessory(Player p, int series) {
        ItemStack st = rollAccessory(series);
        give(p, st);
        p.sendMessage(Component.text("得到裝備：", NamedTextColor.AQUA).append(st.getItemMeta().customName()));
    }

    /** 一般副本結算：傳奇腰帶。 */
    /** 一般副本每場平均掉幾顆高階工藝石（設計書：0.3／0.8／1.5／2.5）。 */
    public static final double[] HIGH_STONE_DUNGEON = {0.3, 0.8, 1.5, 2.5};

    /** 一般副本結算：高階工藝石（stoneMult 含首通加倍與淘汰減半）、傳奇腰帶與飾品（beltMult 不含首通加倍）。 */
    public void dungeonRewards(Player p, int difficulty, String element, double stoneMult, double beltMult) {
        int df = Math.max(0, Math.min(3, difficulty));
        double e = HIGH_STONE_DUNGEON[df] * stoneMult;
        int n = (int) Math.floor(e) + (rng.nextDouble() < e - Math.floor(e) ? 1 : 0);
        for (int i = 0; i < n; i++) {
            ItemStack s = rollHighStone();
            give(p, s);
            p.sendMessage(Component.text("得到高階工藝石：", NamedTextColor.LIGHT_PURPLE).append(s.getItemMeta().customName()));
        }
        dungeonBelt(p, difficulty, element, beltMult);
    }

    public void dungeonBelt(Player p, int difficulty, String element, double mult) {
        int df = Math.max(0, Math.min(3, difficulty));
        if (rng.nextDouble() < Belts.DUNGEON_CHANCE[df] * mult) {
            Belts.Def b = Belts.pick(Belts.fromDungeon(df, element), rng);
            if (b != null) announceBelt(p, b);
        }
        if (rng.nextDouble() < ACC_DUNGEON[df] * mult) dropAccessory(p, Math.min(2, df));
    }

    private void announceBelt(Player p, Belts.Def b) {
        give(p, createBelt(b, Belts.roll(b, rng)));
        p.playSound(p.getLocation(), Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.8f, 1.2f);
        p.sendMessage(Component.text("得到傳奇腰帶「", ORANGE).append(Component.text(b.name(), ORANGE, TextDecoration.BOLD)).append(Component.text("」！", ORANGE)));
    }

    // ================================================================ 工藝台

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent e) {
        if (e.getAction() != Action.RIGHT_CLICK_AIR && e.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        if (!isTable(e.getItem())) return;
        e.setCancelled(true);
        if (e.getHand() == EquipmentSlot.OFF_HAND && isTable(e.getPlayer().getInventory().getItemInMainHand())) return;
        openTable(e.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent e) {
        if (isTable(e.getItemInHand())) e.setCancelled(true);
    }

    /** 箱子介面共用的持有者：記住這個介面是哪一種、裡面暫放的東西。 */
    private static final class Menu implements InventoryHolder {
        final String kind;      // table、equip、view、pick
        Inventory inv;
        ItemStack gear, stone;
        String mode = "main";   // main、affix、tier、confirm
        String affix;
        int tier;
        List<Affixes.Def> list = List.of();
        List<UUID> people = List.of();
        Menu(String kind) { this.kind = kind; }
        @Override public Inventory getInventory() { return inv; }
    }

    private static ItemStack icon(Material m, Component name, List<Component> lore) {
        ItemStack st = new ItemStack(m);
        ItemMeta im = st.getItemMeta();
        im.customName(name.decoration(TextDecoration.ITALIC, false));
        if (lore != null) im.lore(lore);
        im.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        st.setItemMeta(im);
        return st;
    }

    private static ItemStack pane(String name) {
        return icon(Material.GRAY_STAINED_GLASS_PANE, Component.text(name, NamedTextColor.GRAY), null);
    }

    private static final int T_GEAR = 10, T_STONE = 12, T_INFO = 14, T_USE = 22, T_FORCE = 24;

    public void openTable(Player p) {
        Menu m = new Menu("table");
        m.inv = Bukkit.createInventory(m, 27, Component.text("工藝台", NamedTextColor.GOLD));
        renderTable(p, m);
        p.openInventory(m.inv);
    }

    private void renderTable(Player p, Menu m) {
        Inventory inv = m.inv;
        for (int i = 0; i < 27; i++) inv.setItem(i, pane(" "));
        PlayerData d = plugin.data().get(p);
        String bal = d == null ? "" : "你的魔法石：初階 " + d.stoneLow + "　中階 " + d.stoneMid + "　高階 " + d.stoneHigh;
        switch (m.mode) {
            case "affix" -> {
                inv.setItem(4, icon(Material.ENCHANTED_BOOK, Component.text("選要刻的詞綴", NamedTextColor.LIGHT_PURPLE),
                        List.of(line("只列出這件還有空位、而且還沒有的詞綴", NamedTextColor.GRAY))));
                for (int i = 0; i < m.list.size() && i < 14; i++) {
                    Affixes.Def a = m.list.get(i);
                    inv.setItem(9 + i, icon(a.prefix() ? Material.PAPER : Material.MAP,
                            Component.text(a.name(), NamedTextColor.AQUA),
                            List.of(line(a.prefix() ? "前綴" : "後綴", NamedTextColor.GRAY), line("點一下選這條", NamedTextColor.GREEN))));
                }
                inv.setItem(T_USE, icon(Material.ARROW, Component.text("返回", NamedTextColor.GRAY), null));
            }
            case "tier" -> {
                Affixes.Def a = Affixes.get(m.affix);
                inv.setItem(4, icon(Material.ENCHANTED_BOOK, Component.text("選階級：" + (a == null ? "" : a.name()), NamedTextColor.LIGHT_PURPLE),
                        List.of(line(bal, NamedTextColor.AQUA))));
                int best = forceBest(m.gear);
                for (int t = best; t <= 5; t++) {
                    boolean ok = d != null && d.stones(FORCE_TIER[t]) >= FORCE_AMT[t];
                    inv.setItem(9 + t, icon(ok ? Material.LIME_DYE : Material.GRAY_DYE, Component.text("T" + t, ok ? NamedTextColor.GREEN : NamedTextColor.GRAY),
                            List.of(line("數值範圍 " + (a == null ? "" : Affixes.range(a, t)), NamedTextColor.AQUA),
                                    line("花費 " + forceCostText(t), ok ? NamedTextColor.YELLOW : NamedTextColor.RED))));
                }
                inv.setItem(T_USE, icon(Material.ARROW, Component.text("返回", NamedTextColor.GRAY), null));
            }
            case "confirm" -> {
                Affixes.Def a = Affixes.get(m.affix);
                String what = (a == null ? "" : a.name()) + "　T" + m.tier;
                inv.setItem(13, icon(Material.ENCHANTED_BOOK, Component.text("確定要刻上「" + what + "」嗎？", NamedTextColor.LIGHT_PURPLE),
                        List.of(line("數值範圍 " + (a == null ? "" : Affixes.range(a, m.tier)) + "，刻上後在範圍內隨機", NamedTextColor.AQUA),
                                line("花費 " + forceCostText(m.tier), NamedTextColor.YELLOW), line(bal, NamedTextColor.GRAY))));
                inv.setItem(11, icon(Material.LIME_CONCRETE, Component.text("確定刻上", NamedTextColor.GREEN), null));
                inv.setItem(15, icon(Material.RED_CONCRETE, Component.text("取消", NamedTextColor.RED), null));
            }
            default -> {
                inv.setItem(1, pane("↓ 放裝備（防具、手套、項鍊、腰帶）"));
                inv.setItem(3, pane("↓ 放工藝石"));
                inv.setItem(T_GEAR, m.gear);
                inv.setItem(T_STONE, m.stone);
                String sid = stoneOf(m.stone);
                List<Component> info = new ArrayList<>();
                String err;
                if (m.gear == null) err = "左邊放一件裝備";
                else if (sid == null) err = "右邊放一顆工藝石";
                else err = applyStone(m.gear.clone(), sid);
                if (sid != null) info.add(line(stoneDesc(sid), NamedTextColor.AQUA));
                info.add(line(err == null ? "可以使用：按下方「使用」，消耗 1 顆" : err, err == null ? NamedTextColor.GREEN : NamedTextColor.RED));
                info.add(line("沒有失敗機率，風險只在重擲的結果", NamedTextColor.DARK_GRAY));
                inv.setItem(T_INFO, icon(Material.BOOK, Component.text("說明", NamedTextColor.YELLOW), info));
                inv.setItem(T_USE, icon(err == null ? Material.LIME_CONCRETE : Material.GRAY_CONCRETE,
                        Component.text("使用", err == null ? NamedTextColor.GREEN : NamedTextColor.GRAY), err == null ? null : List.of(line(err, NamedTextColor.RED))));
                List<Affixes.Def> fc = forceCandidates(m.gear);
                inv.setItem(T_FORCE, icon(Material.ENCHANTED_BOOK, Component.text("強行刻詞綴", fc.isEmpty() ? NamedTextColor.GRAY : NamedTextColor.LIGHT_PURPLE),
                        List.of(line("指定一條詞綴直接刻上（最高 T2，學徒系列最高 T3）", NamedTextColor.GRAY),
                                line("T5 初階 20、T4 初階 50、T3 中階 15、T2 高階 8", NamedTextColor.YELLOW),
                                line(m.gear == null ? "先在左邊放一件裝備" : fc.isEmpty() ? "這件已經沒有空位能刻" : "還能刻 " + fc.size() + " 種詞綴",
                                        fc.isEmpty() ? NamedTextColor.RED : NamedTextColor.GREEN))));
            }
        }
    }

    private boolean fitsTable(int slot, ItemStack st) {
        if (slot == T_GEAR) return isGear(st) || isBelt(st);
        if (slot == T_STONE) return stoneOf(st) != null;
        return false;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu m)) return;
        if (!(e.getWhoClicked() instanceof Player p)) return;
        int raw = e.getRawSlot();
        int topSize = e.getView().getTopInventory().getSize();
        if (raw >= topSize) {          // 自己的背包：一般點擊照常，Shift 點擊改成手動放進對應格
            if (e.isShiftClick()) {
                e.setCancelled(true);
                ItemStack it = e.getCurrentItem();
                if (it == null || it.getType().isAir()) return;
                shiftIn(p, m, it, e.getSlot());
            } else if (e.getAction() == InventoryAction.COLLECT_TO_CURSOR) {
                e.setCancelled(true);
            }
            return;
        }
        e.setCancelled(true);
        if (e.getClick() == ClickType.NUMBER_KEY || e.getClick() == ClickType.SWAP_OFFHAND || e.getClick() == ClickType.DOUBLE_CLICK) return;
        switch (m.kind) {
            case "table" -> clickTable(p, m, raw, e.isShiftClick());
            case "equip" -> clickEquip(p, m, raw, e.isShiftClick());
            case "pick" -> clickPick(p, m, raw);
            default -> { }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getView().getTopInventory().getHolder() instanceof Menu)) return;
        int top = e.getView().getTopInventory().getSize();
        for (int s : e.getRawSlots()) if (s < top) { e.setCancelled(true); return; }
    }

    /** 手動放入／取出一格（游標與格子互換）。回傳新的格子內容。 */
    private ItemStack swapWithCursor(Player p, ItemStack inSlot, boolean ok) {
        ItemStack cur = p.getItemOnCursor();
        boolean curEmpty = cur == null || cur.getType().isAir();
        if (curEmpty) {
            if (inSlot != null) p.setItemOnCursor(inSlot);
            return null;
        }
        if (!ok) return inSlot;
        if (inSlot != null && inSlot.isSimilar(cur) && inSlot.getAmount() < inSlot.getMaxStackSize()) {
            int move = Math.min(cur.getAmount(), inSlot.getMaxStackSize() - inSlot.getAmount());
            inSlot.setAmount(inSlot.getAmount() + move);
            cur.setAmount(cur.getAmount() - move);
            p.setItemOnCursor(cur.getAmount() <= 0 ? null : cur);
            return inSlot;
        }
        p.setItemOnCursor(inSlot);
        return cur;
    }

    private void shiftIn(Player p, Menu m, ItemStack it, int slot) {
        if (m.kind.equals("table") && m.mode.equals("main")) {
            if ((isGear(it) || isBelt(it)) && m.gear == null) {
                m.gear = it;
                p.getInventory().setItem(slot, null);
            } else if (stoneOf(it) != null) {
                if (m.stone == null) { m.stone = it; p.getInventory().setItem(slot, null); }
                else if (m.stone.isSimilar(it)) {
                    int move = Math.min(it.getAmount(), m.stone.getMaxStackSize() - m.stone.getAmount());
                    m.stone.setAmount(m.stone.getAmount() + move);
                    it.setAmount(it.getAmount() - move);
                    p.getInventory().setItem(slot, it.getAmount() <= 0 ? null : it);
                }
            }
            renderTable(p, m);
        } else if (m.kind.equals("equip")) {
            int s = equipSlotFor(it);
            PlayerData d = plugin.data().get(p);
            if (d == null) return;
            if (s < 0) {                                   // 防具：對應的身上那格空著就直接穿上
                for (int a = 0; a < 4; a++) {
                    if (!fitsArmor(it, a)) continue;
                    ItemStack worn = p.getInventory().getItem(ARMOR_SLOTS[a]);
                    if (worn != null && !worn.getType().isAir()) return;
                    ItemStack one = it.clone();
                    one.setAmount(1);
                    p.getInventory().setItem(ARMOR_SLOTS[a], one);
                    it.setAmount(it.getAmount() - 1);
                    p.getInventory().setItem(slot, it.getAmount() <= 0 ? null : it);
                    afterEquip(p, d, m);
                    return;
                }
                return;
            }
            if (slotItem(d, s) != null) return;
            setSlotItem(d, s, it);
            p.getInventory().setItem(slot, null);
            afterEquip(p, d, m);
        }
    }

    private void clickTable(Player p, Menu m, int raw, boolean shift) {
        switch (m.mode) {
            case "main" -> {
                if (raw == T_GEAR || raw == T_STONE) {
                    ItemStack cur = p.getItemOnCursor();
                    boolean ok = cur != null && !cur.getType().isAir() && fitsTable(raw, cur);
                    if (raw == T_GEAR) {
                        if (shift && m.gear != null) { give(p, m.gear); m.gear = null; }
                        else m.gear = swapWithCursor(p, m.gear, ok);
                    } else {
                        if (shift && m.stone != null) { give(p, m.stone); m.stone = null; }
                        else m.stone = swapWithCursor(p, m.stone, ok);
                    }
                } else if (raw == T_USE) {
                    String sid = stoneOf(m.stone);
                    if (m.gear == null || sid == null) return;
                    String err = applyStone(m.gear, sid);
                    if (err != null) {
                        p.sendMessage(Component.text(err, NamedTextColor.RED));
                        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.6f);
                    } else {
                        m.stone.setAmount(m.stone.getAmount() - 1);
                        if (m.stone.getAmount() <= 0) m.stone = null;
                        p.playSound(p.getLocation(), Sound.BLOCK_SMITHING_TABLE_USE, 0.8f, 1.2f);
                    }
                } else if (raw == T_FORCE) {
                    List<Affixes.Def> fc = forceCandidates(m.gear);
                    if (fc.isEmpty()) return;
                    m.list = fc;
                    m.mode = "affix";
                }
            }
            case "affix" -> {
                if (raw == T_USE) m.mode = "main";
                else if (raw >= 9 && raw - 9 < m.list.size() && raw - 9 < 14) {
                    m.affix = m.list.get(raw - 9).id();
                    m.mode = "tier";
                }
            }
            case "tier" -> {
                if (raw == T_USE) m.mode = "affix";
                else if (raw >= 9 + forceBest(m.gear) && raw <= 14) {
                    m.tier = raw - 9;
                    m.mode = "confirm";
                }
            }
            case "confirm" -> {
                if (raw == 15) m.mode = "tier";
                else if (raw == 11) {
                    String err = force(p, m.gear, m.affix, m.tier);
                    if (err != null) {
                        p.sendMessage(Component.text(err, NamedTextColor.RED));
                        m.mode = "tier";
                    } else {
                        p.playSound(p.getLocation(), Sound.BLOCK_ENCHANTMENT_TABLE_USE, 0.8f, 1.2f);
                        p.sendMessage(Component.text("刻上了。", NamedTextColor.GREEN));
                        m.mode = "main";
                    }
                }
            }
            default -> { }
        }
        renderTable(p, m);
    }

    @EventHandler
    public void onClose(InventoryCloseEvent e) {
        if (!(e.getInventory().getHolder() instanceof Menu m)) return;
        if (!(e.getPlayer() instanceof Player p)) return;
        if (m.kind.equals("table")) {
            give(p, m.gear);
            give(p, m.stone);
            m.gear = null;
            m.stone = null;
        }
    }

    // ================================================================ 裝備欄（七格角色面板，2026-12-13）

    /**
     * 4 列箱子畫面：第 3 欄由上到下是頭、胸、腿、鞋（和身上穿的同步），第 5 欄是手套、項鍊、腰帶，
     * 第 7 欄是裝備加總、外觀開關、查看附近玩家。空格顯示淡色剪影提示該放什麼。
     */
    private static final int[] E_ARMOR = {2, 11, 20, 29};
    private static final int E_GLOVES = 4, E_NECK = 13, E_BELT = 22, E_INFO = 6, E_LOOK = 15, E_VIEW = 24;
    private static final String[] SLOT_MODEL = {"slot_helmet", "slot_chest", "slot_legs", "slot_boots", "slot_gloves", "slot_necklace", "slot_belt"};
    private static final String[] SLOT_NAME = {"頭盔", "胸甲", "護腿", "靴子", "手套", "項鍊", "腰帶（傳奇）"};

    private int equipSlotFor(ItemStack st) {
        int part = partOf(st);
        if (part == 4) return 0;
        if (part == 5) return 1;
        if (isBelt(st)) return 2;
        return -1;
    }

    /** 這件東西能不能穿在第 a 格（0 頭、1 胸、2 腿、3 鞋）。照物品本身的穿戴部位判斷，跟原版一樣。 */
    @SuppressWarnings("UnstableApiUsage")
    private boolean fitsArmor(ItemStack st, int a) {
        if (st == null || st.getType().isAir()) return false;
        if (partOf(st) >= 4 || isBelt(st)) return false;
        var eq = st.getData(io.papermc.paper.datacomponent.DataComponentTypes.EQUIPPABLE);
        EquipmentSlot es = eq != null ? eq.slot() : st.getType().getEquipmentSlot();
        return es == ARMOR_SLOTS[a];
    }

    /** 從身上脫下來的防具：如果因為「隱藏外觀」拿掉了穿戴模型，先還原。 */
    @SuppressWarnings("UnstableApiUsage")
    private ItemStack withLook(ItemStack st, int a) {
        if (!armor().isArmor(st)) return st;
        var eq = st.getData(io.papermc.paper.datacomponent.DataComponentTypes.EQUIPPABLE);
        if (eq == null || eq.assetId() != null) return st;
        st.setData(io.papermc.paper.datacomponent.DataComponentTypes.EQUIPPABLE,
                io.papermc.paper.datacomponent.item.Equippable.equippable(ARMOR_SLOTS[a]).assetId(assetOf(st.getType())).build());
        return st;
    }

    private static ItemStack silhouette(int i) {
        ItemStack st = icon(Material.LIGHT_GRAY_STAINED_GLASS_PANE, Component.text(SLOT_NAME[i] + "（空）", NamedTextColor.DARK_GRAY),
                List.of(line("拿著" + SLOT_NAME[i].replace("（傳奇）", "") + "點這格放上去，", NamedTextColor.GRAY),
                        line("或在下面背包 Shift 點一下", NamedTextColor.GRAY)));
        ItemMeta im = st.getItemMeta();
        im.setItemModel(new NamespacedKey("magicsurvival", SLOT_MODEL[i]));
        st.setItemMeta(im);
        return st;
    }

    public void openEquip(Player p) {
        Menu m = new Menu("equip");
        m.inv = Bukkit.createInventory(m, 36, Component.text("裝備欄", NamedTextColor.GOLD));
        renderEquip(p, m);
        p.openInventory(m.inv);
    }

    private void renderEquip(Player p, Menu m) {
        PlayerData d = plugin.data().get(p);
        Inventory inv = m.inv;
        for (int i = 0; i < inv.getSize(); i++) inv.setItem(i, pane(" "));
        if (d == null) return;
        var pi = p.getInventory();
        for (int a = 0; a < 4; a++) {
            ItemStack w = pi.getItem(ARMOR_SLOTS[a]);
            inv.setItem(E_ARMOR[a], w == null || w.getType().isAir() ? silhouette(a) : withLook(w.clone(), a));
        }
        int[] acc = {E_GLOVES, E_NECK, E_BELT};
        for (int s = 0; s < 3; s++) {
            ItemStack it = slotItem(d, s);
            inv.setItem(acc[s], it == null ? silhouette(4 + s) : it.clone());
        }
        inv.setItem(E_INFO, icon(Material.BOOK, Component.text("裝備加總", NamedTextColor.YELLOW), summary(d)));
        inv.setItem(E_LOOK, icon(d.hideArmor ? Material.GLASS : Material.LEATHER_CHESTPLATE,
                Component.text("防具外觀：" + (d.hideArmor ? "隱藏" : "顯示"), d.hideArmor ? NamedTextColor.GRAY : NamedTextColor.GREEN),
                List.of(line("只管頭、胸、腿、鞋四件；隱藏時效果照常", NamedTextColor.GRAY), line("點一下切換（只影響你自己）", NamedTextColor.YELLOW))));
        inv.setItem(E_VIEW, icon(Material.SPYGLASS, Component.text("查看附近玩家的裝備", NamedTextColor.AQUA), null));
    }

    private List<Component> summary(PlayerData d) {
        List<Component> l = new ArrayList<>();
        l.add(line("生命 +" + Math.round(d.eqHp) + "　魔力 +" + Math.round(d.eqMana) + "　基礎點傷 +" + String.format("%.2f", d.eqFlat), NamedTextColor.AQUA));
        l.add(line("法術傷害 +" + pct(d.eqSpell) + "　召喚物傷害 +" + pct(d.eqSummon) + "　施法速度 +" + pct(d.eqCast), NamedTextColor.AQUA));
        l.add(line("冷卻 +" + pct(d.eqCdr) + "　移速 +" + pct(d.eqMove) + "　每秒魔力 +" + String.format("%.1f", d.eqMregen) + "　每秒生命 +" + String.format("%.2f", d.eqHregenPct * 100) + "%", NamedTextColor.AQUA));
        l.add(line("抗性　元素 " + pct(d.resist("fire")) + "　物理 " + pct(d.resist("physical")) + "　毒 " + pct(d.resist("poison")), NamedTextColor.AQUA));
        l.add(line("護甲減傷 " + pct(d.armorReduction) + "（上限 30%）", NamedTextColor.GRAY));
        return l;
    }

    private static String pct(double v) { return Math.round(v * 1000) / 10.0 + "%"; }

    private void clickEquip(Player p, Menu m, int raw, boolean shift) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        if (raw == E_LOOK) {
            d.hideArmor = !d.hideArmor;
            applyLook(p, d);
            p.playSound(p.getLocation(), Sound.UI_BUTTON_CLICK, 0.6f, 1.2f);
            renderEquip(p, m);
            return;
        }
        if (raw == E_VIEW) { openPick(p); return; }
        for (int a = 0; a < 4; a++) {
            if (raw == E_ARMOR[a]) { clickArmor(p, d, m, a, shift); return; }
        }
        int s = raw == E_GLOVES ? 0 : raw == E_NECK ? 1 : raw == E_BELT ? 2 : -1;
        if (s < 0) return;
        ItemStack cur = slotItem(d, s);
        cur = cur == null ? null : cur.clone();
        if (shift) {
            if (cur == null) return;
            give(p, cur);
            setSlotItem(d, s, null);
        } else {
            ItemStack c = p.getItemOnCursor();
            boolean ok = c != null && !c.getType().isAir() && equipSlotFor(c) == s;
            if (c != null && !c.getType().isAir() && !ok) { wrongSlot(p, 4 + s); return; }
            setSlotItem(d, s, swapWithCursor(p, cur, ok));
        }
        afterEquip(p, d, m);
    }

    private void wrongSlot(Player p, int i) {
        p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 0.6f, 0.6f);
        p.sendActionBar(Component.text("這格只能放" + SLOT_NAME[i], NamedTextColor.RED));
    }

    /** 防具四格：直接改身上穿的那件。 */
    private void clickArmor(Player p, PlayerData d, Menu m, int a, boolean shift) {
        var inv = p.getInventory();
        EquipmentSlot es = ARMOR_SLOTS[a];
        ItemStack worn = inv.getItem(es);
        boolean has = worn != null && !worn.getType().isAir();
        ItemStack c = p.getItemOnCursor();
        boolean curEmpty = c == null || c.getType().isAir();
        boolean bound = has && worn.containsEnchantment(org.bukkit.enchantments.Enchantment.BINDING_CURSE) && p.getGameMode() != GameMode.CREATIVE;
        if (shift || curEmpty) {
            if (!has) return;
            if (bound) { p.sendActionBar(Component.text("這件有綁定詛咒，脫不下來", NamedTextColor.RED)); return; }
            inv.setItem(es, null);
            ItemStack off = withLook(worn.clone(), a);
            if (shift) give(p, off); else p.setItemOnCursor(off);
        } else {
            if (!fitsArmor(c, a)) { wrongSlot(p, a); return; }
            if (bound) { p.sendActionBar(Component.text("這件有綁定詛咒，脫不下來", NamedTextColor.RED)); return; }
            ItemStack one = c.clone();
            one.setAmount(1);
            inv.setItem(es, one);
            ItemStack off = has ? withLook(worn.clone(), a) : null;
            if (c.getAmount() > 1) {
                c.setAmount(c.getAmount() - 1);
                p.setItemOnCursor(c);
                give(p, off);
            } else {
                p.setItemOnCursor(off);
            }
        }
        afterEquip(p, d, m);
    }

    private void afterEquip(Player p, PlayerData d, Menu m) {
        plugin.armor().refresh(p, d);
        plugin.stats().sync(p, d);
        p.playSound(p.getLocation(), Sound.ITEM_ARMOR_EQUIP_LEATHER, 0.6f, 1.1f);
        renderEquip(p, m);
    }

    private void openPick(Player p) {
        Menu m = new Menu("pick");
        List<UUID> ids = new ArrayList<>();
        for (Player o : p.getWorld().getPlayers()) {
            if (o.equals(p) || o.getLocation().distanceSquared(p.getLocation()) > 32 * 32) continue;
            ids.add(o.getUniqueId());
            if (ids.size() >= 18) break;
        }
        m.people = ids;
        m.inv = Bukkit.createInventory(m, 27, Component.text("附近的玩家", NamedTextColor.AQUA));
        for (int i = 0; i < 27; i++) m.inv.setItem(i, pane(" "));
        for (int i = 0; i < ids.size(); i++) {
            Player o = Bukkit.getPlayer(ids.get(i));
            if (o == null) continue;
            ItemStack head = new ItemStack(Material.PLAYER_HEAD);
            var sm = (org.bukkit.inventory.meta.SkullMeta) head.getItemMeta();
            sm.setOwningPlayer(o);
            sm.customName(Component.text(o.getName(), NamedTextColor.YELLOW).decoration(TextDecoration.ITALIC, false));
            head.setItemMeta(sm);
            m.inv.setItem(i, head);
        }
        if (ids.isEmpty()) m.inv.setItem(13, pane("32 格內沒有其他玩家"));
        m.inv.setItem(26, icon(Material.ARROW, Component.text("返回", NamedTextColor.GRAY), null));
        p.openInventory(m.inv);
    }

    private void clickPick(Player p, Menu m, int raw) {
        if (raw == 26) { openEquip(p); return; }
        if (raw < 0 || raw >= m.people.size()) return;
        Player o = Bukkit.getPlayer(m.people.get(raw));
        if (o != null) openView(p, o);
    }

    /** 查看別人的裝備（唯讀）。 */
    public void openView(Player p, Player o) {
        PlayerData od = plugin.data().get(o);
        Menu m = new Menu("view");
        m.inv = Bukkit.createInventory(m, 9, Component.text(o.getName() + " 的裝備", NamedTextColor.AQUA));
        var inv = o.getInventory();
        ItemStack[] a = {inv.getHelmet(), inv.getChestplate(), inv.getLeggings(), inv.getBoots()};
        for (int i = 0; i < 4; i++) m.inv.setItem(i, a[i] == null ? pane("（沒穿）") : a[i].clone());
        m.inv.setItem(4, pane(" "));
        for (int s = 0; s < 3; s++) {
            ItemStack it = od == null ? null : slotItem(od, s);
            m.inv.setItem(5 + s, it == null ? pane("（沒穿）") : it.clone());
        }
        m.inv.setItem(8, pane(" "));
        p.openInventory(m.inv);
    }
}
