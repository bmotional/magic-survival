package com.magicsurvival.ui;

import com.magicsurvival.MagicSurvivalPlugin;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.potion.PotionType;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * 黃金交易品：原本要跟豬布林以物易物才拿得到的東西，改在主城商人用金錠買（封測定案，價格【暫定】）。
 * 從背包扣金錠，不是扣金幣。
 */
public class BarterMenu {
    private static final ClickCallback.Options OPT = ClickCallback.Options.builder()
            .uses(ClickCallback.UNLIMITED_USES).lifetime(Duration.ofMinutes(30)).build();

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

    private static Component t(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }

    private static int ingots(Player p) {
        int n = 0;
        for (ItemStack s : p.getInventory().getStorageContents()) {
            if (s != null && s.getType() == Material.GOLD_INGOT && !s.hasItemMeta()) n += s.getAmount();
        }
        return n;
    }

    private static void take(Player p, int amount) {
        ItemStack[] c = p.getInventory().getStorageContents();
        for (int i = 0; i < c.length && amount > 0; i++) {
            ItemStack s = c[i];
            if (s == null || s.getType() != Material.GOLD_INGOT || s.hasItemMeta()) continue;
            int use = Math.min(amount, s.getAmount());
            s.setAmount(s.getAmount() - use);
            amount -= use;
            c[i] = s.getAmount() <= 0 ? null : s;
        }
        p.getInventory().setStorageContents(c);
    }

    public void open(Player p, Runnable back) {
        int have = ingots(p);
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(t("以前要拿金錠跟豬布林換的東西，在這裡直接用金錠買。", NamedTextColor.GRAY), 420));
        body.add(DialogBody.plainMessage(t("你背包裡有 " + have + " 個金錠（扣的是金錠，不是金幣）", NamedTextColor.GOLD), 420));
        List<ActionButton> bs = new ArrayList<>();
        for (Offer o : OFFERS) {
            NamedTextColor col = have >= o.ingots() ? NamedTextColor.YELLOW : NamedTextColor.GRAY;
            bs.add(ActionButton.create(t(o.name() + "　" + o.ingots() + " 金錠", col), null, 150, click(p, who -> {
                if (ingots(who) < o.ingots()) {
                    who.sendMessage(t("金錠不夠（需要 " + o.ingots() + " 個）。", NamedTextColor.RED));
                } else {
                    take(who, o.ingots());
                    var left = who.getInventory().addItem(o.make().get());
                    for (var it : left.values()) who.getWorld().dropItem(who.getLocation(), it);
                    who.playSound(who.getLocation(), Sound.ENTITY_PIGLIN_ADMIRING_ITEM, 0.8f, 1.2f);
                    who.sendMessage(t("用 " + o.ingots() + " 個金錠換到「" + o.name() + "」。", NamedTextColor.GREEN));
                }
                open(who, back);
            })));
        }
        ActionButton exit = ActionButton.create(t("返回", NamedTextColor.GRAY), null, 200, click(p, who -> back.run()));
        try {
            Dialog d = Dialog.create(b -> b.empty()
                    .base(DialogBase.builder(Component.text("黃金交易品", NamedTextColor.GOLD).decoration(TextDecoration.BOLD, true))
                            .canCloseWithEscape(true)
                            .pause(false)
                            .afterAction(DialogBase.DialogAfterAction.NONE)
                            .body(body).build())
                    .type(DialogType.multiAction(bs).columns(3).exitAction(exit).build()));
            p.showDialog(d);
        } catch (Throwable ex) {
            p.sendMessage(Component.text("介面錯誤：" + ex, NamedTextColor.RED));
            plugin.getLogger().log(java.util.logging.Level.WARNING, "介面錯誤", ex);
        }
    }

    private DialogAction click(Player p, java.util.function.Consumer<Player> run) {
        return DialogAction.customClick((view, audience) -> {
            if (!(audience instanceof Player who)) return;
            try {
                run.accept(who);
            } catch (Throwable ex) {
                who.sendMessage(Component.text("介面錯誤：" + ex, NamedTextColor.RED));
                plugin.getLogger().log(java.util.logging.Level.WARNING, "介面錯誤", ex);
            }
        }, OPT);
    }
}
