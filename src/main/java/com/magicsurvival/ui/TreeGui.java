package com.magicsurvival.ui;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.Style;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 整面自製背景的介面（天賦樹、技能樹）：仍是 9×6 箱子負責點擊，但背景由材質包字型畫在標題上，
 * 格子位置由 trees/&lt;page&gt;.json 決定，與 tools/gen_tree.py 共用同一份配置。
 */
public final class TreeGui {
    public record Node(String id, int row, int col, String parent) {
        /** 視窗內的格號（rawSlot）：0–53 箱子；54–80 背包三排；81–89 快捷欄。row 0–5 箱子、6–8 背包、9 快捷欄。 */
        public int slot() {
            if (row <= 5) return row * 9 + col;
            if (row <= 8) return 54 + (row - 6) * 9 + col;
            return 81 + col;
        }
    }

    private static final Key FONT = Key.key("magicsurvival", "tree");
    private static final Map<String, TreeGui> CACHE = new LinkedHashMap<>();

    private final int pageIndex;
    public final List<Node> nodes = new ArrayList<>();
    public final List<Node> footer = new ArrayList<>();

    private TreeGui(int pageIndex) { this.pageIndex = pageIndex; }

    public static TreeGui load(MagicSurvivalPlugin plugin, String page) {
        return CACHE.computeIfAbsent(page, k -> {
            TreeGui g = new TreeGui(List.of("talent", "skill").indexOf(k));
            try (var in = plugin.getResource("trees/" + k + ".json")) {
                JsonObject o = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                read(o.getAsJsonArray("nodes"), g.nodes);
                if (o.has("footer")) read(o.getAsJsonArray("footer"), g.footer);
            } catch (Exception e) {
                plugin.getLogger().warning("讀取 trees/" + k + ".json 失敗：" + e.getMessage());
            }
            return g;
        });
    }

    private static void read(JsonArray arr, List<Node> out) {
        for (JsonElement e : arr) {
            JsonObject n = e.getAsJsonObject();
            out.add(new Node(n.get("id").getAsString(), n.get("row").getAsInt(), n.get("col").getAsInt(),
                    n.has("parent") ? n.get("parent").getAsString() : null));
        }
    }

    public Node node(String id) {
        for (Node n : nodes) if (n.id().equals(id)) return n;
        for (Node n : footer) if (n.id().equals(id)) return n;
        return null;
    }

    /** 標題＝整面背景（4 片）＋金色標題文字。沒載入材質包時只回傳純文字。 */
    public Component title(boolean packLoaded, String text) {
        if (!packLoaded) return Component.text(text, NamedTextColor.WHITE);
        char b = (char) (0xE800 + 0x10 * pageIndex);
        String bg = "" + '' + b + '' + (char) (b + 1) + ''
                + (char) (b + 2) + '' + (char) (b + 3) + '';
        Style st = Style.style().font(FONT).color(NamedTextColor.WHITE).shadowColor(ShadowColor.none()).build();
        return Component.text().append(Component.text(bg, st))
                .append(Component.text(text, NamedTextColor.GOLD)).build();
    }
}
