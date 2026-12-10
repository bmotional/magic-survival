package com.magicsurvival.ui;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;

import java.util.List;

/**
 * 用字型把樹狀圖拼在對話框的文字裡（字型 magicsurvival:tree，由 tools/gen_tree_glyphs.py 產生）。
 * 每個節點 27 介面像素（三行字高），欄距 34，連線佔一行。節點字元 = U+F000 + 序號*24 + 變體。
 */
public final class TreePicture {
    /** 節點序號順序，必須與 tools/gen_tree_glyphs.py 的 ICON_IDS 一致。 */
    public static final List<String> IDS = List.of("ember_pillar", "blast", "meteor", "meteor_shower", "fire_dash", "detonate",
            "spell_mastery", "element_boost", "crit_rate", "crit_damage", "vitality", "guard",
            "cooldown", "mana_cap", "mana_regen", "mana_save", "range", "move_speed");

    private static final Key FONT = Key.key("magicsurvival", "tree");
    private static final char GAP = '', BACK = '', EMPTY = '', PAD = '', RING = '';
    private static final char CONN_DIM = '', CONN_GOLD = '';

    /** @param variant 0 鎖定、1 可點、1+等級 已點；@param linkGold 它上方的連線是否點亮 */
    public record Cell(String id, int variant, boolean linkGold) {}

    private TreePicture() {}

    public static int variant(int level, boolean available) {
        return level > 0 ? 1 + level : (available ? 1 : 0);
    }

    /** @param columns 每欄由上到下的節點；@param selected 要加選取環的節點 id（可為 null） */
    public static Component build(List<List<Cell>> columns, String selected) {
        int rows = 0;
        for (List<Cell> c : columns) rows = Math.max(rows, c.size());
        StringBuilder sb = new StringBuilder();
        for (int t = 0; t < rows; t++) {
            sb.append(PAD);
            for (int c = 0; c < columns.size(); c++) {
                List<Cell> col = columns.get(c);
                if (col.size() > t) {
                    Cell cell = col.get(t);
                    int n = IDS.indexOf(cell.id());
                    sb.append((char) (0xF000 + n * 24 + cell.variant()));
                    if (cell.id().equals(selected)) sb.append(BACK).append(RING);
                } else {
                    sb.append(EMPTY);
                }
                if (c < columns.size() - 1) sb.append(GAP);
            }
            sb.append("\n \n ");                       // 節點佔三行：第一行放字元，後兩行留白
            if (t < rows - 1) {
                sb.append('\n').append(PAD);
                for (int c = 0; c < columns.size(); c++) {
                    List<Cell> col = columns.get(c);
                    if (col.size() > t + 1) sb.append(col.get(t + 1).linkGold() ? CONN_GOLD : CONN_DIM);
                    else sb.append(EMPTY);
                    if (c < columns.size() - 1) sb.append(GAP);
                }
                sb.append('\n');
            }
        }
        return Component.text(sb.toString()).font(FONT).color(NamedTextColor.WHITE).shadowColor(ShadowColor.none());
    }
}
