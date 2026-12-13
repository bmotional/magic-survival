package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 技能寶石：真實道具，全部資料存在道具本身（技能、等級、已買輔助、累計花費的魔法石）。
 * 資料格式（單一字串）：編號|技能|等級|輔助以逗號分隔|低階花費|中階花費|高階花費
 */
public final class Gems {
    private static NamespacedKey key;
    private static NamespacedKey previewKey;
    /** 選技能時地上的範圍預覽怎麼畫（每顆寶石自己記）：實心填色（預設）、只畫外框、不顯示。 */
    public static final String[] PREVIEW_NAMES = {"實心填色", "只畫外框", "不顯示"};
    public static final int MAX_SUPPORTS = 5;

    public record Gem(String uid, String skill, int level, List<String> supports, int low, int mid, int high) {
        public Gem withLevel(int lv) { return new Gem(uid, skill, lv, supports, low, mid, high); }
        public int spent() { return low + mid + high; }
    }

    private Gems() {}

    public static void init(MagicSurvivalPlugin plugin) {
        key = new NamespacedKey(plugin, "skill_gem");
        previewKey = new NamespacedKey(plugin, "preview_mode");
    }

    public static ItemStack create(String skill) {
        ItemStack item = new ItemStack(Material.AMETHYST_SHARD);
        write(item, new Gem(UUID.randomUUID().toString().substring(0, 8), skill, 1, new ArrayList<>(), 0, 0, 0));
        return item;
    }

    public static boolean is(ItemStack item) {
        if (item == null || item.getType() != Material.AMETHYST_SHARD || !item.hasItemMeta()) return false;
        return item.getItemMeta().getPersistentDataContainer().has(key, PersistentDataType.STRING);
    }

    public static Gem read(ItemStack item) {
        if (!is(item)) return null;
        String raw = item.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (raw == null) return null;
        try {
            String[] f = raw.split("\\|", -1);
            List<String> sup = new ArrayList<>();
            if (!f[3].isEmpty()) sup.addAll(List.of(f[3].split(",")));
            return new Gem(f[0], f[1], Integer.parseInt(f[2]), sup,
                    Integer.parseInt(f[4]), Integer.parseInt(f[5]), Integer.parseInt(f[6]));
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** 範圍預覽方式：0 實心、1 外框、2 不顯示；不是寶石或沒設過就是 0。 */
    public static int previewMode(ItemStack item) {
        if (!is(item)) return 0;
        Integer v = item.getItemMeta().getPersistentDataContainer().get(previewKey, PersistentDataType.INTEGER);
        return v == null ? 0 : Math.floorMod(v, PREVIEW_NAMES.length);
    }

    public static void setPreviewMode(ItemStack item, int mode) {
        if (!is(item)) return;
        ItemMeta meta = item.getItemMeta();
        meta.getPersistentDataContainer().set(previewKey, PersistentDataType.INTEGER, Math.floorMod(mode, PREVIEW_NAMES.length));
        item.setItemMeta(meta);
    }

    /** 寫回道具並重建名稱與說明。 */
    public static void write(ItemStack item, Gem g) {
        Skills.Def def = Skills.get(g.skill());
        ItemMeta meta = item.getItemMeta();
        String raw = g.uid() + "|" + g.skill() + "|" + g.level() + "|" + String.join(",", g.supports())
                + "|" + g.low() + "|" + g.mid() + "|" + g.high();
        meta.getPersistentDataContainer().set(key, PersistentDataType.STRING, raw);
        String nm = def == null ? g.skill() : def.name();
        if (def != null) meta.setItemModel(new NamespacedKey("magicsurvival", "skill_" + g.skill()));   // 背包裡直接顯示技能專屬圖示（暫定）
        meta.displayName(line(nm + "寶石　Lv " + g.level(), NamedTextColor.LIGHT_PURPLE));
        List<Component> lore = new ArrayList<>();
        if (def != null) {
            lore.add(line(def.desc(), NamedTextColor.GRAY));
            lore.add(line((def.cd() > 0 ? "冷卻 " + (int) def.cd() + " 秒" : "前搖 " + def.windup() + " 秒")
                    + "　魔力 " + (int) def.mana(), NamedTextColor.GREEN));
        }
        StringBuilder sb = new StringBuilder("輔助 " + g.supports().size() + "／" + MAX_SUPPORTS);
        for (String e : g.supports()) {
            Supports.Def sd = Supports.get(Supports.idOf(e));
            if (sd != null) sb.append(Supports.isOff(e) ? "　○" : "　●").append(sd.name());
        }
        lore.add(line(sb.toString(), NamedTextColor.AQUA));
        lore.add(line("左鍵：施放　右鍵：設定與升級", NamedTextColor.YELLOW));
        meta.lore(lore);
        meta.setMaxStackSize(1);
        item.setItemMeta(meta);
    }

    private static Component line(String s, NamedTextColor c) {
        return Component.text(s, c).decoration(TextDecoration.ITALIC, false);
    }
}
