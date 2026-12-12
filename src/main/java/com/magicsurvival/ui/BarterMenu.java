package com.magicsurvival.ui;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Material;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MerchantRecipe;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 黃金交易品：原本要跟豬布林以物易物才拿得到的東西，改在主城商人用金錠買（封測定案，價格【暫定】）。
 * 從背包扣金錠，不是扣金幣。2026-12-13 起改成金錠商人的原版交易畫面（TradeShop 開店）。
 */
public class BarterMenu {
    private record Offer(String name, int ingots, Supplier<ItemStack> make) {}

    private static final List<Offer> OFFERS = List.of(
            new Offer("靈魂疾行附魔書", 8, () -> book(Enchantment.SOUL_SPEED)),
            new Offer("靈魂疾行鐵靴", 6, () -> {
                ItemStack s = new ItemStack(Material.IRON_BOOTS);
                s.addUnsafeEnchantment(Enchantment.SOUL_SPEED, 1);
                return s;
            }),
            new Offer("抗火藥水", 4, () -> potion(Material.POTION, PotionType.FIRE_RESISTANCE)),
            new Offer("抗火飛濺藥水", 4, () -> potion(Material.SPLASH_POTION, PotionType.FIRE_RESISTANCE)),
            new Offer("水瓶", 1, () -> potion(Material.POTION, PotionType.WATER)),
            new Offer("鐵粒 ×18", 1, () -> new ItemStack(Material.IRON_NUGGET, 18)),
            new Offer("終界珍珠 ×2", 4, () -> new ItemStack(Material.ENDER_PEARL, 2)),
            new Offer("線 ×6", 1, () -> new ItemStack(Material.STRING, 6)),
            new Offer("地獄石英 ×8", 1, () -> new ItemStack(Material.QUARTZ, 8)),
            new Offer("黑曜石", 1, () -> new ItemStack(Material.OBSIDIAN, 1)),
            new Offer("哭泣黑曜石 ×2", 1, () -> new ItemStack(Material.CRYING_OBSIDIAN, 2)),
            new Offer("火焰彈", 1, () -> new ItemStack(Material.FIRE_CHARGE, 1)),
            new Offer("皮革 ×3", 1, () -> new ItemStack(Material.LEATHER, 3)),
            new Offer("靈魂沙 ×5", 1, () -> new ItemStack(Material.SOUL_SAND, 5)),
            new Offer("地獄磚 ×5", 1, () -> new ItemStack(Material.NETHER_BRICK, 5)),
            new Offer("光靈箭 ×9", 2, () -> new ItemStack(Material.SPECTRAL_ARROW, 9)),
            new Offer("礫石 ×12", 1, () -> new ItemStack(Material.GRAVEL, 12)),
            new Offer("黑石 ×12", 1, () -> new ItemStack(Material.BLACKSTONE, 12)));

    private final MagicSurvivalPlugin plugin;

    public BarterMenu(MagicSurvivalPlugin plugin) { this.plugin = plugin; }

    private static ItemStack book(Enchantment ench) {
        ItemStack s = new ItemStack(Material.ENCHANTED_BOOK);
        EnchantmentStorageMeta m = (EnchantmentStorageMeta) s.getItemMeta();
        m.addStoredEnchant(ench, 1, true);
        s.setItemMeta(m);
        return s;
    }

    private static ItemStack potion(Material type, PotionType pt) {
        ItemStack s = new ItemStack(type);
        PotionMeta m = (PotionMeta) s.getItemMeta();
        m.setBasePotionType(pt);
        s.setItemMeta(m);
        return s;
    }

    /** 原版交易：付真的金錠，交給原版處理（拿走就買）。超過 64 個金錠時拆成兩格。 */
    public List<MerchantRecipe> recipes() {
        List<MerchantRecipe> out = new ArrayList<>();
        for (Offer o : OFFERS) {
            MerchantRecipe r = new MerchantRecipe(o.make().get(), 0, 99999, false);
            int n = o.ingots();
            r.addIngredient(new ItemStack(Material.GOLD_INGOT, Math.min(64, n)));
            if (n > 64) r.addIngredient(new ItemStack(Material.GOLD_INGOT, Math.min(64, n - 64)));
            out.add(r);
        }
        return out;
    }
}
