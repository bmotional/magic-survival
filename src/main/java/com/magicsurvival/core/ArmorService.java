package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;

/**
 * 防具（白色底子）與耐久、工藝石頭道具。
 * 護甲值換成獨立減傷乘區：減傷 = 全身護甲 ÷ 400，上限 30%（詞綴的減傷比例也併進這個乘區）。耐久歸零只鎖定、不會毀掉；鎖定的裝備不提供任何效果。
 */
public final class ArmorService {
    public static final String[] SERIES = {"學徒", "行者", "賢者"};
    public static final int[] REQ_XP = {0, 11, 21};            // 累積修為門檻
    private static final double[] VAL_MULT = {1.0, 1.5, 2.0};   // 原生防禦 1 : 1.5 : 2
    private static final double[] PRICE_MULT = {1.0, 2.5, 5.0};
    private static final int[] DUR = {300, 450, 600};
    public static final String[] PARTS = {"head", "chest", "legs", "boots"};
    private static final String[] PART_NAME = {"頭冠", "法袍", "護腿", "長靴"};
    private static final int[] BASE_ARMOR = {6, 14, 12, 8};     // 一套 40
    private static final int[] BASE_PRICE = {160, 360, 300, 200};
    public static final double MAX_REDUCTION = 0.30;
    private static final double REPAIR_RATE = 0.08;             // 全部修滿＝買價的 8%
    /** 工藝石頭：id, 名稱, 外觀, 商人售價（0＝不賣）, 野外掉落權重（0＝不從野外掉）。 */
    public record Stone(String id, String name, Material icon, int price, double weight) {}
    public static final List<Stone> STONES = List.of(
            new Stone("reforge", "重鑄石", Material.CLAY_BALL, 40, 3),
            new Stone("transmute", "變變石", Material.SLIME_BALL, 40, 3),
            new Stone("augment", "增幅石", Material.PRISMARINE_SHARD, 80, 2),
            new Stone("alter", "改造石", Material.PRISMARINE_CRYSTALS, 80, 2),
            new Stone("regal", "富豪石", Material.EMERALD, 80, 1.5),
            new Stone("alchemy", "點金石", Material.GLOWSTONE_DUST, 120, 1),
            new Stone("chaos", "混沌石", Material.ENDER_PEARL, 0, 0),
            new Stone("exalt", "崇高石", Material.ENDER_EYE, 0, 0),
            new Stone("fracture", "破裂石", Material.HEART_OF_THE_SEA, 0, 0),
            new Stone("divine", "神聖石", Material.NAUTILUS_SHELL, 0, 0));

    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey kTier, kPart, kDur, kDurMax, kStone;
    private final java.util.Map<java.util.UUID, Long> lastWear = new java.util.HashMap<>();
    private final java.util.Random rng = new java.util.Random();

    public ArmorService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        kTier = new NamespacedKey(plugin, "armor_tier");
        kPart = new NamespacedKey(plugin, "armor_part");
        kDur = new NamespacedKey(plugin, "armor_dur");
        kDurMax = new NamespacedKey(plugin, "armor_dur_max");
        kStone = new NamespacedKey(plugin, "craft_stone");
    }

    public NamespacedKey tierKey() { return kTier; }
    public NamespacedKey partKey() { return kPart; }
    public NamespacedKey stoneKey() { return kStone; }

    public void start() {
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                PlayerData d = plugin.data().get(p);
                if (d != null) refresh(p, d);
            }
        }, 20L, 10L);
    }

    // ------------------------------------------------------------ 道具

    public static int partIndex(String part) {
        for (int i = 0; i < PARTS.length; i++) if (PARTS[i].equals(part)) return i;
        return 0;
    }

    public static int armorValue(int tier, int part) { return (int) Math.round(BASE_ARMOR[part] * VAL_MULT[tier]); }

    public static int price(int tier, int part) { return (int) Math.round(BASE_PRICE[part] * PRICE_MULT[tier]); }

    public static int durMax(int tier) { return DUR[tier]; }

    public static String partName(int tier, int part) { return SERIES[tier] + PART_NAME[part]; }

    private static Material material(int tier, int part) {
        String pre = switch (tier) { case 0 -> "LEATHER_"; case 1 -> "CHAINMAIL_"; default -> "IRON_"; };
        String suf = switch (part) { case 0 -> "HELMET"; case 1 -> "CHESTPLATE"; case 2 -> "LEGGINGS"; default -> "BOOTS"; };
        return Material.valueOf(pre + suf);
    }

    public ItemStack create(int tier, int part) {
        ItemStack st = new ItemStack(material(tier, part));
        ItemMeta m = st.getItemMeta();
        m.customName(Component.text(partName(tier, part), NamedTextColor.WHITE).decoration(TextDecoration.ITALIC, false));
        m.setUnbreakable(true);
        m.addItemFlags(ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE, ItemFlag.HIDE_ADDITIONAL_TOOLTIP);
        var pdc = m.getPersistentDataContainer();
        pdc.set(kTier, PersistentDataType.INTEGER, tier);
        pdc.set(kPart, PersistentDataType.STRING, PARTS[part]);
        pdc.set(kDur, PersistentDataType.INTEGER, DUR[tier]);
        pdc.set(kDurMax, PersistentDataType.INTEGER, DUR[tier]);
        st.setItemMeta(m);
        relore(st);
        return st;
    }

    public void relore(ItemStack st) {
        ItemMeta m = st.getItemMeta();
        var pdc = m.getPersistentDataContainer();
        Integer tier = pdc.get(kTier, PersistentDataType.INTEGER);
        if (tier == null) return;
        int part = partIndex(pdc.get(kPart, PersistentDataType.STRING));
        int dur = pdc.getOrDefault(kDur, PersistentDataType.INTEGER, 0);
        int max = pdc.getOrDefault(kDurMax, PersistentDataType.INTEGER, DUR[tier]);
        List<Component> lore = new ArrayList<>();
        lore.add(line("護甲 " + armorValue(tier, part), NamedTextColor.AQUA));
        lore.add(line("耐久 " + dur + "/" + max, dur <= 0 ? NamedTextColor.RED : dur < max * 0.25 ? NamedTextColor.YELLOW : NamedTextColor.GRAY));
        if (dur <= 0) lore.add(line("已鎖定：到主城商人維修後才有效果", NamedTextColor.RED));
        if (plugin.gear() != null) plugin.gear().decorate(m, lore, partName(tier, part));
        m.lore(lore);
        st.setItemMeta(m);
    }

    private static Component line(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    public boolean isArmor(ItemStack st) {
        return st != null && st.hasItemMeta() && st.getItemMeta().getPersistentDataContainer().has(kTier, PersistentDataType.INTEGER);
    }

    public ItemStack createStone(String id, int amount) {
        for (Stone s : STONES) {
            if (!s.id().equals(id)) continue;
            ItemStack st = new ItemStack(s.icon(), amount);
            ItemMeta m = st.getItemMeta();
            m.customName(Component.text(s.name(), NamedTextColor.LIGHT_PURPLE).decoration(TextDecoration.ITALIC, false));
            m.lore(List.of(line("工藝石頭：放進工藝台改造裝備的詞綴", NamedTextColor.GRAY), line(GearService.stoneDesc(id), NamedTextColor.DARK_AQUA)));
            m.getPersistentDataContainer().set(kStone, PersistentDataType.STRING, id);
            st.setItemMeta(m);
            return st;
        }
        return null;
    }

    /** 野外怪物擊殺時的工藝石頭掉落機率（只會掉便宜的 6 種）。 */
    public ItemStack rollStoneDrop(WildService.Tier tier) {
        double chance = switch (tier) { case WHITE -> 0.02; case BLUE -> 0.06; case RARE -> 0.4; };
        chance = plugin.getConfig().getDouble("wild.stone." + tier.name().toLowerCase(), chance);
        if (rng.nextDouble() >= chance) return null;
        double total = 0;
        for (Stone s : STONES) total += s.weight();
        double r = rng.nextDouble() * total;
        for (Stone s : STONES) {
            if (s.weight() <= 0) continue;
            r -= s.weight();
            if (r <= 0) return createStone(s.id(), 1);
        }
        return createStone("reforge", 1);
    }

    // ------------------------------------------------------------ 效果與耐久

    private ItemStack[] worn(Player p) {
        var inv = p.getInventory();
        return new ItemStack[]{inv.getHelmet(), inv.getChestplate(), inv.getLeggings(), inv.getBoots()};
    }

    private int durOf(ItemStack st) {
        return st.getItemMeta().getPersistentDataContainer().getOrDefault(kDur, PersistentDataType.INTEGER, 0);
    }

    /** 重新計算身上有效的護甲與詞綴，換成減傷。鎖定（耐久 0）的不算。 */
    public void refresh(Player p, PlayerData d) {
        double dr = plugin.gear() == null ? 0 : plugin.gear().recompute(p, d);
        int total = 0;
        for (ItemStack st : worn(p)) {
            if (!isArmor(st) || durOf(st) <= 0) continue;
            var pdc = st.getItemMeta().getPersistentDataContainer();
            int tier = pdc.getOrDefault(kTier, PersistentDataType.INTEGER, 0);
            total += armorValue(tier, partIndex(pdc.get(kPart, PersistentDataType.STRING)));
        }
        d.armorReduction = Math.min(MAX_REDUCTION, total / 400.0 + dr);
        Auras.applyMove(p, d);
    }

    /** 防具是否鎖定（耐久 0）。 */
    public boolean locked(ItemStack st) { return isArmor(st) && durOf(st) <= 0; }

    /** 被打到：每件穿著的防具耐久 −1（0.5 秒內只算一次，避免持續傷害瞬間磨光）。 */
    public void onHit(Player p) {
        long now = System.currentTimeMillis();
        Long last = lastWear.get(p.getUniqueId());
        if (last != null && now - last < 500) return;
        lastWear.put(p.getUniqueId(), now);
        wear(p, 1, 0);
    }

    /** 死亡：每件穿著的防具再扣 15% 最大耐久（不會低於 0，也不會損毀）。 */
    public void onDeath(Player p) {
        wear(p, 0, 0.15);
    }

    private void wear(Player p, int flat, double frac) {
        var inv = p.getInventory();
        EquipmentSlot[] slots = {EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET};
        ItemStack[] w = worn(p);
        boolean changed = false;
        for (int i = 0; i < 4; i++) {
            ItemStack st = w[i];
            if (!isArmor(st)) continue;
            ItemMeta m = st.getItemMeta();
            var pdc = m.getPersistentDataContainer();
            int dur = pdc.getOrDefault(kDur, PersistentDataType.INTEGER, 0);
            if (dur <= 0) continue;
            int max = pdc.getOrDefault(kDurMax, PersistentDataType.INTEGER, dur);
            int nd = Math.max(0, dur - flat - (int) Math.round(max * frac));
            pdc.set(kDur, PersistentDataType.INTEGER, nd);
            st.setItemMeta(m);
            relore(st);
            inv.setItem(slots[i], st);
            changed = true;
            if (nd <= 0) p.sendMessage(Component.text("防具耐久歸零，已鎖定（到主城商人維修）。", NamedTextColor.RED));
        }
        if (changed) {
            PlayerData d = plugin.data().get(p);
            if (d != null) refresh(p, d);
        }
    }

    // ------------------------------------------------------------ 維修

    private int repairCost(ItemStack st) {
        var pdc = st.getItemMeta().getPersistentDataContainer();
        int tier = pdc.getOrDefault(kTier, PersistentDataType.INTEGER, 0);
        int part = partIndex(pdc.get(kPart, PersistentDataType.STRING));
        int dur = pdc.getOrDefault(kDur, PersistentDataType.INTEGER, 0);
        int max = pdc.getOrDefault(kDurMax, PersistentDataType.INTEGER, DUR[tier]);
        if (dur >= max) return 0;
        double missing = (max - dur) / (double) max;
        return Math.max(1, (int) Math.ceil(price(tier, part) * REPAIR_RATE * missing));
    }

    /** 身上與背包裡所有防具的維修總價。 */
    public int totalRepairCost(Player p) {
        int sum = 0;
        for (ItemStack st : p.getInventory().getContents()) if (isArmor(st)) sum += repairCost(st);
        return sum;
    }

    /** 全部維修。金幣不夠就不修。回傳花費，-1 表示金幣不夠。 */
    public int repairAll(Player p, PlayerData d) {
        int cost = totalRepairCost(p);
        if (cost <= 0) return 0;
        if (d.gold < cost) return -1;
        d.gold -= cost;
        var inv = p.getInventory();
        for (int i = 0; i < inv.getSize(); i++) {
            ItemStack st = inv.getItem(i);
            if (!isArmor(st)) continue;
            ItemMeta m = st.getItemMeta();
            var pdc = m.getPersistentDataContainer();
            pdc.set(kDur, PersistentDataType.INTEGER, pdc.getOrDefault(kDurMax, PersistentDataType.INTEGER, 1));
            st.setItemMeta(m);
            relore(st);
            inv.setItem(i, st);
        }
        refresh(p, d);
        return cost;
    }
}
