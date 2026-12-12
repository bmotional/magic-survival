package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.HeightMap;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ItemFrame;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.MapMeta;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapCursor;
import org.bukkit.map.MapCursorCollection;
import org.bukkit.map.MapPalette;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 小地圖（設計書定稿＋暫定技術）：
 * - 副手固定一張小地圖（1 格＝1 像素，看自己周圍 128 格），切到保留的第 9 格就是放大的大地圖（1 像素＝2 格，看 256 格）。
 * - 玩家固定在正中央、北朝上、依高度上陰影的俯視圖；要塞用階級顏色的旗幟圖示；
 *   畫面裡沒有要塞時，400 格內最近的要塞在邊緣用紅色箭頭指方向。
 * - 只找「已經生成」的要塞（要塞只在新地形生成時才放，所以清單本來就只有已生成的）。
 * - 效能：每 0.25 秒重畫一次；地形按區塊快取、每 tick 最多算 12 個區塊，不會為了畫地圖去載入區塊。
 * 兩張地圖物品鎖在位置上：不能丟、不能移動、不能放進物品展示框；F 本來就不換手。創造與旁觀模式不管。
 */
public class MinimapService implements Listener {
    private static final int SLOT_BIG = 8;
    private static final int SLOT_OFF = 40;
    private static final double ARROW_RANGE = 400;
    private static final int REDRAW_TICKS = 5;
    private static final int TILE_TTL = 400;          // 20 秒後重算，玩家蓋的東西會慢慢出現在地圖上
    private static final int TILES_PER_TICK = 12;
    private static final int BG = 0x1C1C1C;

    private final MagicSurvivalPlugin plugin;
    private final NamespacedKey key;
    private MapView mini, big;

    public MinimapService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
        this.key = new NamespacedKey(plugin, "minimap");
    }

    private boolean enabled() { return plugin.getConfig().getBoolean("minimap.enabled", true); }

    // ------------------------------------------------------------ 啟動

    public void start() {
        mini = view("minimap.mini-id", false);
        big = view("minimap.big-id", true);
        Bukkit.getScheduler().runTaskTimer(plugin, this::computeTiles, 1L, 1L);
        Bukkit.getScheduler().runTaskTimer(plugin, () -> {
            for (Player p : Bukkit.getOnlinePlayers()) {
                boolean busy = p.getOpenInventory().getType() != org.bukkit.event.inventory.InventoryType.CRAFTING
                        || (p.getOpenInventory().getCursor() != null && !p.getOpenInventory().getCursor().getType().isAir());
                if (!busy) ensure(p);
            }
        }, 40L, 40L);
        for (Player p : Bukkit.getOnlinePlayers()) ensure(p);
    }

    @SuppressWarnings("deprecation")
    private MapView view(String cfg, boolean isBig) {
        MapView v = null;
        int id = plugin.getConfig().getInt(cfg, -1);
        if (id >= 0) v = Bukkit.getMap(id);
        if (v == null) {
            v = Bukkit.createMap(Bukkit.getWorlds().get(0));
            plugin.getConfig().set(cfg, v.getId());
            plugin.saveConfig();
        }
        for (MapRenderer r : new ArrayList<>(v.getRenderers())) v.removeRenderer(r);
        v.setTrackingPosition(false);
        v.setUnlimitedTracking(false);
        v.setScale(MapView.Scale.CLOSEST);
        try { v.setLocked(true); } catch (Throwable ignored) {}
        v.addRenderer(new Render(isBig));
        return v;
    }

    // ------------------------------------------------------------ 物品

    public ItemStack item(boolean isBig) {
        ItemStack it = new ItemStack(Material.FILLED_MAP);
        MapMeta mm = (MapMeta) it.getItemMeta();
        mm.setMapView(isBig ? big : mini);
        mm.displayName(Component.text(isBig ? "大地圖" : "小地圖", NamedTextColor.AQUA).decoration(TextDecoration.ITALIC, false));
        mm.lore(List.of(
                Component.text(isBig ? "固定在第 9 格：切到這一格就是放大的地圖" : "固定在副手；切到第 9 格可以放大", NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false),
                Component.text("旗子＝要塞（顏色是階級），紅色箭頭＝400 格內最近的要塞", NamedTextColor.DARK_GRAY).decoration(TextDecoration.ITALIC, false)));
        mm.getPersistentDataContainer().set(key, PersistentDataType.STRING, isBig ? "big" : "mini");
        it.setItemMeta(mm);
        return it;
    }

    /** 回傳 "mini"、"big" 或 null。 */
    public String kind(ItemStack it) {
        if (it == null || it.getType() != Material.FILLED_MAP || !it.hasItemMeta()) return null;
        return it.getItemMeta().getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private boolean ours(ItemStack it) { return kind(it) != null; }

    private static boolean free(Player p) {
        GameMode g = p.getGameMode();
        return g == GameMode.CREATIVE || g == GameMode.SPECTATOR;
    }

    /** 把兩張地圖放回該在的位置，原本占著位置的東西移到背包（滿了就掉在腳邊），多出來的地圖收掉。 */
    public void ensure(Player p) {
        if (!enabled() || mini == null || !p.isOnline() || free(p)) return;
        PlayerInventory inv = p.getInventory();
        boolean onBig = inv.getHeldItemSlot() == SLOT_BIG;
        for (int i = 0; i < inv.getSize(); i++) {
            String k = kind(inv.getItem(i));
            if (k == null) continue;
            if (i == SLOT_BIG && k.equals("big")) continue;
            if (i == SLOT_OFF && k.equals("mini") && !onBig) continue;
            inv.setItem(i, null);
        }
        if (!"big".equals(kind(inv.getItem(SLOT_BIG)))) {
            ItemStack old = inv.getItem(SLOT_BIG);
            inv.setItem(SLOT_BIG, item(true));
            giveBack(p, old);
        }
        ItemStack off = inv.getItemInOffHand();
        if (onBig) {
            if (off != null && !off.getType().isAir()) {
                inv.setItemInOffHand(null);
                giveBack(p, off);
            }
        } else if (!"mini".equals(kind(off))) {
            inv.setItemInOffHand(item(false));
            giveBack(p, off);
        }
    }

    private void giveBack(Player p, ItemStack old) {
        if (old == null || old.getType().isAir() || ours(old)) return;
        var left = p.getInventory().addItem(old);
        for (ItemStack s : left.values()) p.getWorld().dropItemNaturally(p.getLocation(), s);
        p.sendMessage(Component.text("副手和第 9 格固定放地圖，原本的「" + plain(old) + "」移到背包了。", NamedTextColor.YELLOW));
    }

    private static String plain(ItemStack s) {
        if (s.hasItemMeta() && s.getItemMeta().hasDisplayName()) {
            return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText().serialize(s.getItemMeta().displayName());
        }
        return s.getType().name().toLowerCase();
    }

    // ------------------------------------------------------------ 事件

    @EventHandler
    public void onJoin(PlayerJoinEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> ensure(p), 20L);
    }

    @EventHandler
    public void onRespawn(PlayerRespawnEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> ensure(p), 5L);
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> ensure(p), 5L);
    }

    @EventHandler
    public void onGameMode(PlayerGameModeChangeEvent e) {
        Player p = e.getPlayer();
        Bukkit.getScheduler().runTaskLater(plugin, () -> ensure(p), 2L);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        last.remove(e.getPlayer().getUniqueId());
    }

    /** 切到第 9 格：副手的小地圖先收起來，大地圖才會用雙手置中顯示；切走時放回副手。 */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent e) {
        Player p = e.getPlayer();
        if (!enabled() || free(p)) return;
        PlayerInventory inv = p.getInventory();
        if (e.getNewSlot() == SLOT_BIG) {
            if ("mini".equals(kind(inv.getItemInOffHand()))) inv.setItemInOffHand(null);
        } else if (e.getPreviousSlot() == SLOT_BIG) {
            ItemStack off = inv.getItemInOffHand();
            if (off == null || off.getType().isAir()) inv.setItemInOffHand(item(false));
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrop(PlayerDropItemEvent e) {
        if (ours(e.getItemDrop().getItemStack())) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onClick(InventoryClickEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || free(p) || !enabled()) return;
        boolean lock = ours(e.getCurrentItem()) || ours(e.getCursor())
                || e.getClick() == ClickType.SWAP_OFFHAND
                || (e.getClick() == ClickType.NUMBER_KEY && e.getHotbarButton() == SLOT_BIG)
                || (e.getClickedInventory() instanceof PlayerInventory && (e.getSlot() == SLOT_BIG || e.getSlot() == SLOT_OFF));
        if (lock) e.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onDrag(InventoryDragEvent e) {
        if (!(e.getWhoClicked() instanceof Player p) || free(p) || !enabled()) return;
        if (ours(e.getOldCursor())) { e.setCancelled(true); return; }
        for (int raw : e.getRawSlots()) {
            if (e.getView().getInventory(raw) instanceof PlayerInventory) {
                int s = e.getView().convertSlot(raw);
                if (s == SLOT_BIG || s == SLOT_OFF) { e.setCancelled(true); return; }
            }
        }
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFrame(PlayerInteractEntityEvent e) {
        if (!(e.getRightClicked() instanceof ItemFrame)) return;
        PlayerInventory inv = e.getPlayer().getInventory();
        if (ours(inv.getItemInMainHand()) || ours(inv.getItemInOffHand())) e.setCancelled(true);
    }

    // ------------------------------------------------------------ 地形快取

    private record TileKey(UUID world, int cx, int cz, int band) {}

    private static final class Tile {
        final int[] rgb = new int[256];
        final short[] h = new short[256];
        final byte[] depth = new byte[256];
        int made;
    }

    private final Map<TileKey, Tile> tiles = new LinkedHashMap<>(4096, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<TileKey, Tile> e) { return size() > 9000; }
    };
    private final LinkedHashSet<TileKey> pending = new LinkedHashSet<>();

    private void computeTiles() {
        int n = 0;
        Iterator<TileKey> it = pending.iterator();
        int now = Bukkit.getCurrentTick();
        while (it.hasNext() && n < TILES_PER_TICK) {
            TileKey k = it.next();
            it.remove();
            World w = Bukkit.getWorld(k.world());
            if (w == null || !w.isChunkLoaded(k.cx(), k.cz())) continue;
            Tile t = new Tile();
            t.made = now;
            fill(w, k, t);
            tiles.put(k, t);
            n++;
        }
        if (pending.size() > 4000) pending.clear();
    }

    private void fill(World w, TileKey k, Tile t) {
        int min = w.getMinHeight();
        int bx0 = k.cx() << 4, bz0 = k.cz() << 4;
        for (int z = 0; z < 16; z++) {
            for (int x = 0; x < 16; x++) {
                int i = z * 16 + x, bx = bx0 + x, bz = bz0 + z;
                int rgb = 0, hy = min, dep = 0;
                if (k.band() == Integer.MIN_VALUE) {                 // 地表：從最高的方塊往下找第一個有顏色的
                    int y = w.getHighestBlockYAt(bx, bz, HeightMap.WORLD_SURFACE);
                    for (int s = 0; s < 24 && y >= min; s++, y--) {
                        Material m = w.getBlockAt(bx, y, bz).getType();
                        if (m == Material.WATER) {
                            int yy = y;
                            while (yy > min && dep < 15 && w.getBlockAt(bx, yy, bz).getType() == Material.WATER) { dep++; yy--; }
                            rgb = color(Material.WATER);
                            hy = y;
                            break;
                        }
                        int c = color(m);
                        if (c != 0) { rgb = c; hy = y; break; }
                    }
                } else {                                             // 地獄、副本：看玩家所在高度附近的地板
                    int top = Math.min(k.band() * 8 + 10, w.getMaxHeight() - 2);
                    for (int y = top; y > top - 40 && y > min; y--) {
                        Material m = w.getBlockAt(bx, y, bz).getType();
                        if (m.isAir() || !w.getBlockAt(bx, y + 1, bz).getType().isAir()) continue;
                        int c = color(m);
                        if (c == 0) continue;
                        rgb = c;
                        hy = y;
                        break;
                    }
                }
                t.rgb[i] = rgb;
                t.h[i] = (short) hy;
                t.depth[i] = (byte) dep;
            }
        }
    }

    // ------------------------------------------------------------ 顏色

    private static java.lang.reflect.Method mapColorMethod;
    private static boolean mapColorTried = false;
    private final Map<Material, Integer> matColor = new HashMap<>();
    private final Map<Integer, Byte> palette = new HashMap<>();

    /** 方塊的原版地圖底色（RGB，0＝透明）。 */
    private int color(Material m) {
        Integer c = matColor.get(m);
        if (c != null) return c;
        int v = 0;
        if (!m.isAir() && m.isBlock()) {
            try {
                if (!mapColorTried) {
                    mapColorTried = true;
                    mapColorMethod = org.bukkit.block.data.BlockData.class.getMethod("getMapColor");
                }
                if (mapColorMethod != null) {
                    Object col = mapColorMethod.invoke(m.createBlockData());
                    if (col instanceof org.bukkit.Color bc) v = bc.asRGB();
                }
            } catch (Throwable ignored) {
                v = 0;
            }
            if (v == 0 && mapColorMethod == null) v = fallback(m);
        }
        matColor.put(m, v);
        return v;
    }

    private static int fallback(Material m) {
        String n = m.name();
        if (m == Material.WATER) return 0x4040FF;
        if (m == Material.LAVA) return 0xFF0000;
        if (n.contains("LEAVES")) return 0x007C00;
        if (n.contains("GRASS") || n.contains("FERN")) return 0x7FB238;
        if (n.contains("SAND")) return 0xF7E9A3;
        if (n.contains("SNOW") || n.contains("ICE")) return 0xFFFFFF;
        if (n.contains("LOG") || n.contains("PLANKS") || n.contains("WOOD")) return 0x8F7748;
        if (n.contains("DIRT") || n.contains("MUD")) return 0x976D4D;
        if (n.contains("NETHERRACK")) return 0x700200;
        if (m.isSolid()) return 0x707070;
        return 0;
    }

    /** 陰影：0 暗、1 一般、2 亮（原版地圖的 180/220/255）。 */
    @SuppressWarnings("deprecation")
    private byte shade(int rgb, int s) {
        int key = (rgb << 2) | s;
        Byte b = palette.get(key);
        if (b != null) return b;
        int mul = s == 0 ? 180 : s == 1 ? 220 : 255;
        int r = ((rgb >> 16) & 255) * mul / 255, g = ((rgb >> 8) & 255) * mul / 255, bl = (rgb & 255) * mul / 255;
        byte v = MapPalette.matchColor(new java.awt.Color(r, g, bl));
        palette.put(key, v);
        return v;
    }

    // ------------------------------------------------------------ 繪製

    private final Map<UUID, int[]> last = new HashMap<>();     // [小地圖上次 tick, 大地圖上次 tick]

    private final class Render extends MapRenderer {
        private final boolean isBig;

        Render(boolean isBig) {
            super(true);
            this.isBig = isBig;
        }

        @Override
        public void render(MapView view, MapCanvas canvas, Player p) {
            try {
                draw(p, canvas, isBig);
            } catch (Throwable ex) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "小地圖繪製錯誤", ex);
            }
        }
    }

    private void draw(Player p, MapCanvas canvas, boolean isBig) {
        boolean onBig = p.getInventory().getHeldItemSlot() == SLOT_BIG;
        if (isBig != onBig) return;
        int now = Bukkit.getCurrentTick();
        int[] l = last.computeIfAbsent(p.getUniqueId(), u -> new int[]{-100, -100});
        int idx = isBig ? 1 : 0;
        if (now - l[idx] < REDRAW_TICKS) return;
        l[idx] = now;

        World w = p.getWorld();
        int scale = isBig ? 2 : 1;
        int half = 64 * scale;
        int px0 = p.getLocation().getBlockX() - half, pz0 = p.getLocation().getBlockZ() - half;
        boolean bandMode = w.getEnvironment() == World.Environment.NETHER || w.getName().equals(CityBuilder.DUNGEON_WORLD);
        int band = bandMode ? Math.floorDiv(p.getLocation().getBlockY(), 8) : Integer.MIN_VALUE;
        UUID wid = w.getUID();

        int[] prevH = new int[128];
        boolean havePrev = false;
        for (int py = 0; py < 128; py++) {
            int wz = pz0 + py * scale;
            int cz = wz >> 4;
            Tile tile = null;
            int tileCx = Integer.MIN_VALUE;
            int[] rowH = new int[128];
            for (int px = 0; px < 128; px++) {
                int wx = px0 + px * scale;
                int cx = wx >> 4;
                if (cx != tileCx) {
                    tileCx = cx;
                    tile = tile(w, wid, cx, cz, band, now);
                }
                if (tile == null) {
                    canvas.setPixel(px, py, shade(BG, 1));
                    rowH[px] = Integer.MIN_VALUE;
                    continue;
                }
                int i = (wz & 15) * 16 + (wx & 15);
                int rgb = tile.rgb[i], h = tile.h[i];
                rowH[px] = h;
                if (rgb == 0) {
                    canvas.setPixel(px, py, shade(BG, 0));
                    continue;
                }
                int s;
                int dep = tile.depth[i];
                if (dep > 0) {                                   // 水：依深度，和原版一樣帶一點棋盤紋
                    double d = dep * 0.1 + ((px + py) & 1) * 0.2;
                    s = d < 0.5 ? 2 : d > 0.9 ? 0 : 1;
                } else if (!havePrev || prevH[px] == Integer.MIN_VALUE) {
                    s = 1;
                } else {
                    s = h > prevH[px] ? 2 : h < prevH[px] ? 0 : 1;
                }
                canvas.setPixel(px, py, shade(rgb, s));
            }
            prevH = rowH;
            havePrev = true;
        }
        canvas.setCursors(cursors(p, w, scale));
    }

    private Tile tile(World w, UUID wid, int cx, int cz, int band, int now) {
        TileKey k = new TileKey(wid, cx, cz, band);
        Tile t = tiles.get(k);
        if (t == null || now - t.made > TILE_TTL) {
            if (w.isChunkLoaded(cx, cz)) pending.add(k);
        }
        return t;
    }

    @SuppressWarnings("deprecation")
    private MapCursorCollection cursors(Player p, World w, int scale) {
        MapCursorCollection cur = new MapCursorCollection();
        double ox = p.getLocation().getX(), oz = p.getLocation().getZ();
        double halfSpan = 64.0 * scale;
        Mark nearest = null;
        double best = Double.MAX_VALUE;
        boolean any = false;
        for (FortressService.Mark m : plugin.fort().activeMarks(w)) {
            double dx = m.x() - ox, dz = m.z() - oz;
            if (Math.abs(dx) < halfSpan - 2 && Math.abs(dz) < halfSpan - 2) {
                any = true;
                cur.addCursor(new MapCursor(coord(dx / scale), coord(dz / scale), (byte) 8, bannerOf(m.tier()), true));
            } else {
                double d = Math.hypot(dx, dz);
                if (d < best) { best = d; nearest = new Mark(dx, dz); }
            }
        }
        if (!any && nearest != null && best <= ARROW_RANGE) {
            double m = Math.max(Math.abs(nearest.dx()), Math.abs(nearest.dz()));
            double k = 58.0 / m;                          // 放在離邊緣約 6 像素的地方
            byte dir = dirOf(Math.toDegrees(Math.atan2(-nearest.dx(), nearest.dz())));
            cur.addCursor(new MapCursor(coord(nearest.dx() * k), coord(nearest.dz() * k), dir, MapCursor.Type.RED_MARKER, true));
        }
        cur.addCursor(new MapCursor((byte) 0, (byte) 0, dirOf(p.getLocation().getYaw()), MapCursor.Type.PLAYER, true));
        return cur;
    }

    private record Mark(double dx, double dz) {}

    /** 像素位移（以地圖中心為 0）換成游標座標（-128～127，一個像素＝2）。 */
    private static byte coord(double pixels) {
        int v = (int) Math.round(pixels * 2);
        return (byte) Math.max(-128, Math.min(127, v));
    }

    /** 原版轉向：0＝朝南（地圖下方），每格 22.5 度，順時針。 */
    private static byte dirOf(double yaw) {
        int d = (int) Math.round(yaw / 22.5);
        return (byte) (((d % 16) + 16) % 16);
    }

    private static MapCursor.Type bannerOf(String tier) {
        return switch (tier) {
            case "藍" -> MapCursor.Type.BANNER_BLUE;
            case "紅" -> MapCursor.Type.BANNER_RED;
            case "金" -> MapCursor.Type.BANNER_YELLOW;
            default -> MapCursor.Type.BANNER_WHITE;
        };
    }
}
