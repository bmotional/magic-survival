package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import com.magicsurvival.data.PlayerData;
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
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPortalEnterEvent;
import org.bukkit.event.entity.EntityPortalEvent;
import org.bukkit.event.player.PlayerPortalEvent;
import org.bukkit.event.player.PlayerQuitEvent;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 世界之樹：劇情章節的入口（2026-12-13）。
 * 主城東南角有一座傳送台（CityPlan.treePad），序章通關後站上去一秒，傳到副本世界裡的世界之樹場景。
 * 樹前的傳送門打開選章介面；後方的傳送台站一秒回主城。
 * 章節解鎖＝前一章通關＋首殺指定階級的任一首領（第一章白、第二章藍、第三章紅）。
 * 第一到三章的劇情內容還沒做：已解鎖的章節點下去會說「劇情製作中」。
 */
public final class WorldTreeService implements Listener {

    /** 場景改版時加一，下次開服會清掉重蓋。 */
    public static final int VERSION = 1;
    /** 場景中心（樹幹正中）；玩家站的地面高度是 Y0。 */
    public static final int TX = -200_000, Y0 = 100, TZ = 0;
    private static final int ISLAND_R = 34;
    /** 選章傳送門（相對 TZ 的 z）、回城傳送台中心 z、抵達點 z。 */
    private static final int GATE_Z = 14, BACK_Z = 29;
    private static final double ARRIVE_Z = 24.5, GATE_PUSH_Z = 17.5;
    /** 站在傳送台上要幾次檢查（每 5 tick 一次）才傳送：4＝一秒。 */
    private static final int PAD_CHECKS = 4;

    public record Chapter(String id, String name, String prev, String prevName, String tier) {}

    /** 世界之樹這邊的章節。內容做好的章節，之後在 enter() 接上。 */
    public static final List<Chapter> CHAPTERS = List.of(
            new Chapter("1", "第一章", "0", "序章", "白"),
            new Chapter("2", "第二章", "1", "第一章", "藍"),
            new Chapter("3", "第三章", "2", "第二章", "紅"));

    private final MagicSurvivalPlugin plugin;
    private final Map<UUID, Integer> onCityPad = new HashMap<>();
    private final Map<UUID, Integer> onBackPad = new HashMap<>();
    private final Map<UUID, Long> gateCooldown = new HashMap<>();
    private final Map<UUID, Long> lockMsg = new HashMap<>();
    private final List<TextDisplay> treeLabels = new ArrayList<>();
    private TextDisplay cityLabel;
    private boolean built;

    public WorldTreeService(MagicSurvivalPlugin plugin) {
        this.plugin = plugin;
    }

    public void start() {
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            try {
                ensureBuilt();
            } catch (Throwable ex) {
                plugin.getLogger().log(java.util.logging.Level.SEVERE, "[世界之樹] 蓋場景時出錯", ex);
            }
        }, 100L);
        Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 40L, 5L);
    }

    public void shutdown() {
        for (TextDisplay t : treeLabels) if (t.isValid()) t.remove();
        treeLabels.clear();
        if (cityLabel != null && cityLabel.isValid()) cityLabel.remove();
    }

    // ------------------------------------------------------------ 條件

    public static boolean firstKillTier(PlayerData d, String tier) {
        for (String id : d.bossKills) {
            BossRegistry.Boss b = BossRegistry.find(id);
            if (b != null && tier.equals(b.tier())) return true;
        }
        return false;
    }

    public static boolean unlocked(PlayerData d, Chapter c) {
        return d.storyCleared.contains(c.prev()) && firstKillTier(d, c.tier());
    }

    private static List<Component> conditionLines(PlayerData d, Chapter c) {
        boolean prev = d.storyCleared.contains(c.prev());
        boolean kill = firstKillTier(d, c.tier());
        return List.of(
                Component.text((prev ? "✔ " : "✘ ") + "通過" + c.prevName(), prev ? NamedTextColor.GREEN : NamedTextColor.RED),
                Component.text((kill ? "✔ " : "✘ ") + "首殺任一" + c.tier() + "階首領", kill ? NamedTextColor.GREEN : NamedTextColor.RED));
    }

    // ------------------------------------------------------------ 傳送

    public boolean inScene(Location l) {
        return l.getWorld() != null && l.getWorld().getName().equals(CityBuilder.DUNGEON_WORLD)
                && Math.abs(l.getX() - TX) < 60 && Math.abs(l.getZ() - TZ) < 60;
    }

    /** 傳到世界之樹（不檢查序章，鎖在呼叫的地方判斷）。 */
    public void teleport(Player p) {
        if (!ensureBuilt()) {
            p.sendMessage(Component.text("世界之樹還沒準備好，請稍後再試。", NamedTextColor.RED));
            return;
        }
        World w = plugin.cityBuilder().dungeonWorld();
        p.setFallDistance(0);
        p.teleport(new Location(w, TX + 0.5, Y0, TZ + ARRIVE_Z, 180f, -10f));
        ensureTreeLabels(w);
        p.playSound(p.getLocation(), Sound.BLOCK_AMETHYST_BLOCK_RESONATE, 0.8f, 0.8f);
        p.sendMessage(Component.text("這裡是世界之樹。走進樹前的傳送門選擇劇情章節；站上後方的傳送台一秒回主城。", NamedTextColor.GREEN));
    }

    private void tick() {
        World city = plugin.cityBuilder().world();
        if (city != null) {
            ensureCityLabel(city);
            for (Player p : city.getPlayers()) {
                Location l = p.getLocation();
                boolean on = Math.abs(l.getBlockX() - CityPlan.TREE_PAD_X) <= 1 && Math.abs(l.getBlockZ() - CityPlan.TREE_PAD_Z) <= 1
                        && l.getY() >= CityPlan.FLOOR + 1 && l.getY() < CityPlan.FLOOR + 2.5;
                if (!on) {
                    onCityPad.remove(p.getUniqueId());
                    continue;
                }
                if (plugin.story() != null && plugin.story().lockedOut(p)) {
                    onCityPad.remove(p.getUniqueId());
                    throttled(p, "先完成序章（主城南門內的傳送門），才能去世界之樹。");
                    continue;
                }
                int n = onCityPad.merge(p.getUniqueId(), 1, Integer::sum);
                p.getWorld().spawnParticle(Particle.SPORE_BLOSSOM_AIR, l.clone().add(0, 1, 0), 12, 0.6, 0.8, 0.6, 0);
                if (n == 1) p.sendActionBar(Component.text("站穩一秒，前往世界之樹……", NamedTextColor.GREEN));
                if (n >= PAD_CHECKS) {
                    onCityPad.remove(p.getUniqueId());
                    if (plugin.death().blocked(p)) continue;
                    teleport(p);
                }
            }
        }
        World dw = Bukkit.getWorld(CityBuilder.DUNGEON_WORLD);
        if (dw == null) return;
        boolean anyone = false;
        for (Player p : dw.getPlayers()) {
            Location l = p.getLocation();
            if (!inScene(l)) continue;
            anyone = true;
            if (l.getY() < Y0 - 25) {
                p.setFallDistance(0);
                p.teleport(new Location(dw, TX + 0.5, Y0, TZ + ARRIVE_Z, 180f, 0f));
                continue;
            }
            int rx = l.getBlockX() - TX, rz = l.getBlockZ() - TZ;
            if (rz == GATE_Z && Math.abs(rx) <= 1 && l.getBlockY() >= Y0 && l.getBlockY() <= Y0 + 2) {
                touchGate(p);
                continue;
            }
            boolean back = Math.abs(rx) <= 1 && Math.abs(rz - BACK_Z) <= 1 && l.getY() < Y0 + 1.5;
            if (!back) {
                onBackPad.remove(p.getUniqueId());
                continue;
            }
            int n = onBackPad.merge(p.getUniqueId(), 1, Integer::sum);
            dw.spawnParticle(Particle.END_ROD, l.clone().add(0, 0.2, 0), 6, 0.6, 0.1, 0.6, 0.01);
            if (n == 1) p.sendActionBar(Component.text("站穩一秒，回主城……", NamedTextColor.YELLOW));
            if (n >= PAD_CHECKS) {
                onBackPad.remove(p.getUniqueId());
                plugin.city().teleportToCity(p);
            }
        }
        if (anyone) ensureTreeLabels(dw);
    }

    private void throttled(Player p, String msg) {
        long now = System.currentTimeMillis();
        Long last = lockMsg.get(p.getUniqueId());
        if (last != null && now - last < 4000) return;
        lockMsg.put(p.getUniqueId(), now);
        p.sendMessage(Component.text(msg, NamedTextColor.RED));
    }

    // ------------------------------------------------------------ 選章傳送門

    @EventHandler
    public void onPortalTouch(EntityPortalEnterEvent e) {
        if (!(e.getEntity() instanceof Player p) || !inScene(e.getLocation())) return;
        Bukkit.getScheduler().runTask(plugin, () -> {
            if (p.isOnline() && inScene(p.getLocation())) touchGate(p);
        });
    }

    /** 場景裡的傳送門只是外觀，不會把人送去地獄。 */
    @EventHandler(ignoreCancelled = true)
    public void onPortal(PlayerPortalEvent e) {
        if (inScene(e.getFrom())) e.setCancelled(true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onEntityPortal(EntityPortalEvent e) {
        if (inScene(e.getFrom())) e.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        UUID u = e.getPlayer().getUniqueId();
        onCityPad.remove(u);
        onBackPad.remove(u);
        gateCooldown.remove(u);
        lockMsg.remove(u);
    }

    private void touchGate(Player p) {
        long now = System.currentTimeMillis();
        Long last = gateCooldown.get(p.getUniqueId());
        if (last != null && now - last < 1500) return;
        gateCooldown.put(p.getUniqueId(), now);
        World w = p.getWorld();
        p.setFallDistance(0);
        p.teleport(new Location(w, TX + 0.5, Y0, TZ + GATE_PUSH_Z, 180f, 0f));
        p.playSound(p.getLocation(), Sound.BLOCK_PORTAL_TRIGGER, 0.25f, 1.6f);
        openMenu(p);
    }

    public void openMenu(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        List<ActionButton> buttons = new ArrayList<>();
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(Component.text("世界之樹的根脈連著九個世界。走進哪一段記憶，由你決定。", NamedTextColor.GRAY), 300));
        // 序章重玩：暫時換成全新角色從頭玩，結束後原本的角色完整還原
        boolean prologue = plugin.story().cleared(d);
        NamedTextColor pc = prologue ? NamedTextColor.AQUA : NamedTextColor.DARK_GRAY;
        buttons.add(ActionButton.create(
                Component.text("序章　承環之人（重玩）", pc),
                Component.text("暫時換成全新角色，從頭體驗新手教學", pc).append(Component.newline())
                        .append(Component.text("打完、回城詠唱離開或下線，原本的角色都會完整還原", NamedTextColor.GRAY)).append(Component.newline())
                        .append(Component.text("重玩不給修為、寶石與任何物品", NamedTextColor.GRAY)),
                200,
                DialogAction.customClick((view, audience) -> {
                    if (audience instanceof Player who) replayPrologue(who);
                }, ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).build())));
        body.add(DialogBody.plainMessage(Component.text("序章：可以重玩，會暫時換成全新角色，結束後還原。", NamedTextColor.GOLD), 300));
        for (Chapter c : CHAPTERS) {
            boolean cleared = d.storyCleared.contains(c.id());
            boolean open = cleared || unlocked(d, c);
            String state = cleared ? "已通過（可重玩）" : open ? "已解鎖" : "未解鎖";
            NamedTextColor col = cleared ? NamedTextColor.AQUA : open ? NamedTextColor.GREEN : NamedTextColor.DARK_GRAY;
            Component tip = Component.text(c.name() + "　" + state, col);
            for (Component line : conditionLines(d, c)) tip = tip.append(Component.newline()).append(line);
            buttons.add(ActionButton.create(
                    Component.text(c.name() + "　" + state, col),
                    tip,
                    200,
                    DialogAction.customClick((view, audience) -> {
                        if (audience instanceof Player who) choose(who, c);
                    }, ClickCallback.Options.builder().uses(ClickCallback.UNLIMITED_USES).build())));
            Component line = Component.text(c.name() + "：", NamedTextColor.GOLD);
            List<Component> conds = conditionLines(d, c);
            line = line.append(conds.get(0)).append(Component.text("　")).append(conds.get(1));
            body.add(DialogBody.plainMessage(line, 300));
        }
        body.add(DialogBody.plainMessage(Component.text("每章第一次通關給 1 點修為；重玩不再給。", NamedTextColor.YELLOW), 300));
        Dialog dialog = Dialog.create(b -> b.empty()
                .base(DialogBase.builder(Component.text("世界之樹　劇情章節", NamedTextColor.GREEN).decoration(TextDecoration.BOLD, true))
                        .canCloseWithEscape(true)
                        .body(body)
                        .build())
                .type(DialogType.multiAction(buttons).columns(1).build()));
        p.showDialog(dialog);
    }

    private void replayPrologue(Player p) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        p.closeDialog();
        if (!plugin.story().cleared(d)) {
            p.sendMessage(Component.text("先完成序章才能重玩。", NamedTextColor.RED));
            return;
        }
        if (!plugin.story().beginReplay(p))
            p.sendMessage(Component.text("現在沒辦法重玩序章。", NamedTextColor.RED));
    }

    private void choose(Player p, Chapter c) {
        PlayerData d = plugin.data().get(p);
        if (d == null) return;
        p.closeDialog();
        boolean open = d.storyCleared.contains(c.id()) || unlocked(d, c);
        if (!open) {
            p.sendMessage(Component.text(c.name() + "還沒解鎖，需要：", NamedTextColor.RED));
            for (Component line : conditionLines(d, c)) p.sendMessage(Component.text("・").append(line));
            return;
        }
        // 章節內容做好後在這裡接上（進副本、給修為）
        p.sendMessage(Component.text(c.name() + "的劇情還在製作中，做好後從這裡進入。", NamedTextColor.YELLOW));
    }

    // ------------------------------------------------------------ 標示

    private void ensureCityLabel(World city) {
        if (cityLabel != null && cityLabel.isValid()) return;
        // 放在傳送台面向廣場的那個角、樹冠外，站在地上平視就看得到（原本在樹冠上方，要飛起來才看得到）
        Location at = new Location(city, CityPlan.TREE_PAD_X - 3.0, CityPlan.FLOOR + 2.3, CityPlan.TREE_PAD_Z - 3.0);
        if (!at.isChunkLoaded()) return;
        cityLabel = label(at, Component.text("世界之樹傳送點", NamedTextColor.GREEN, TextDecoration.BOLD)
                .append(Component.newline()).append(Component.text("劇情章節（序章通關後）", NamedTextColor.WHITE)));
    }

    private void ensureTreeLabels(World w) {
        boolean ok = !treeLabels.isEmpty();
        for (TextDisplay t : treeLabels) if (!t.isValid()) ok = false;
        if (ok) return;
        for (TextDisplay t : treeLabels) if (t.isValid()) t.remove();
        treeLabels.clear();
        treeLabels.add(label(new Location(w, TX + 0.5, Y0 + 7, TZ + 8.5),
                Component.text("世界之樹", NamedTextColor.GREEN, TextDecoration.BOLD)));
        treeLabels.add(label(new Location(w, TX + 0.5, Y0 + 5.4, TZ + GATE_Z + 0.5),
                Component.text("劇情章節", NamedTextColor.GOLD, TextDecoration.BOLD)
                        .append(Component.newline()).append(Component.text("走進傳送門選擇章節", NamedTextColor.GRAY))));
        treeLabels.add(label(new Location(w, TX + 0.5, Y0 + 2.2, TZ + BACK_Z + 0.5),
                Component.text("回主城", NamedTextColor.YELLOW, TextDecoration.BOLD)
                        .append(Component.newline()).append(Component.text("站上去一秒", NamedTextColor.GRAY))));
    }

    private TextDisplay label(Location at, Component text) {
        return at.getWorld().spawn(at, TextDisplay.class, t -> {
            t.text(text);
            t.setBillboard(Display.Billboard.CENTER);
            t.setPersistent(false);
            t.setShadowed(true);
            t.setSeeThrough(false);
            t.setTextOpacity((byte) -1);                       // 文字完全不透明
            t.setBrightness(new Display.Brightness(15, 15));   // 樹冠下、夜裡也一樣亮
            t.setDefaultBackground(false);
            t.setBackgroundColor(Color.fromARGB(220, 8, 20, 10)); // 深色、幾乎不透明的底
        });
    }

    // ------------------------------------------------------------ 蓋場景

    /** 場景還沒蓋或改版了就蓋（同步，只在第一次或改版後跑一次）。 */
    public boolean ensureBuilt() {
        World w = plugin.cityBuilder().dungeonWorld();
        if (w == null) return false;
        if (built) return true;
        for (int cx = (TX - 48) >> 4; cx <= (TX + 48) >> 4; cx++)
            for (int cz = (TZ - 48) >> 4; cz <= (TZ + 48) >> 4; cz++) w.getChunkAt(cx, cz);
        int have = plugin.getConfig().getInt("worldtree.version", 0);
        if (have < VERSION) {
            long t0 = System.currentTimeMillis();
            if (have > 0) clear(w);
            build(w);
            plugin.getConfig().set("worldtree.version", VERSION);
            plugin.saveConfig();
            plugin.getLogger().info("[世界之樹] 場景蓋好了（" + (System.currentTimeMillis() - t0) + " ms）");
        }
        built = true;
        return true;
    }

    private void clear(World w) {
        BlockData air = Bukkit.createBlockData("minecraft:air");
        for (int x = -42; x <= 42; x++)
            for (int z = -42; z <= 42; z++)
                for (int y = Y0 - 30; y <= Y0 + 52; y++) w.getBlockAt(TX + x, y, TZ + z).setBlockData(air, false);
    }

    private final Map<String, BlockData> bd = new HashMap<>();

    private BlockData data(String s) {
        return bd.computeIfAbsent(s, Bukkit::createBlockData);
    }

    private void set(World w, int x, int y, int z, String s) {
        w.getBlockAt(TX + x, y, TZ + z).setBlockData(data(s), false);
    }

    private boolean air(World w, int x, int y, int z) {
        return w.getBlockAt(TX + x, y, TZ + z).getType().isAir();
    }

    private static int hash(int x, int y, int z) {
        int h = x * 73856093 ^ y * 19349663 ^ z * 83492791;
        h ^= h >>> 13;
        h *= 0x5bd1e995;
        h ^= h >>> 15;
        return h & 0x7fffffff;
    }

    private static boolean onPath(int x, int z) {
        return Math.abs(x) <= 1 && z >= 7 && z <= BACK_Z + 2;
    }

    private void build(World w) {
        final String WOOD = "minecraft:oak_wood";
        // 浮空島
        for (int x = -ISLAND_R - 2; x <= ISLAND_R + 2; x++) {
            for (int z = -ISLAND_R - 2; z <= ISLAND_R + 2; z++) {
                double r = Math.hypot(x, z) + (hash(x, 0, z) % 100) / 60.0;
                if (r > ISLAND_R) continue;
                int h = hash(x, 1, z) % 100;
                String top = h < 58 ? "minecraft:grass_block" : h < 78 ? "minecraft:moss_block" : h < 90 ? "minecraft:podzol" : "minecraft:rooted_dirt";
                set(w, x, Y0 - 1, z, top);
                int depth = 2 + (int) ((ISLAND_R - r) * 0.45) + hash(x, 2, z) % 3;
                for (int k = 1; k <= depth; k++) {
                    int y = Y0 - 1 - k;
                    String m = k <= 2 ? "minecraft:dirt" : (hash(x, y, z) % 5 == 0 ? "minecraft:tuff" : k > depth - 3 ? "minecraft:deepslate" : "minecraft:stone");
                    set(w, x, y, z, m);
                }
            }
        }
        // 樹根：八條，往外越來越細、越埋越深；東南那條被啃斷
        for (int j = 0; j < 8; j++) {
            double b = j * Math.PI / 4 + Math.PI / 8;
            double len = 22 + (j * 5 % 7);
            for (double s = 0; s <= len - 4.5; s += 0.5) {
                double t = s / (len - 4.5);
                if (j == 1 && t > 0.45 && t < 0.6) continue;           // 咬斷的缺口
                double r = 4.5 + s;
                double cx = Math.cos(b) * r + Math.sin(s * 0.4 + j) * 0.8;
                double cz = Math.sin(b) * r + Math.cos(s * 0.35 + j * 2) * 0.8;
                double cy = Y0 - 1 + 2.4 * Math.pow(1 - t, 1.3);
                double rad = 0.5 + 1.5 * (1 - t);
                boolean chewed = j == 1 && (t > 0.38 && t < 0.67);
                sphere(w, cx, cy, cz, rad, chewed ? "minecraft:stripped_oak_wood" : WOOD, false);
            }
        }
        // 咬痕周圍：幽匿、骨塊，裂縫一路通到島邊（尼德霍格從底下爬上來）
        double bite = Math.PI / 4 + Math.PI / 8;
        double biteR = 4.5 + 0.52 * (22 + 5 - 4.5);
        int bx = (int) Math.round(Math.cos(bite) * biteR), bz = (int) Math.round(Math.sin(bite) * biteR);
        for (int x = -4; x <= 4; x++) {
            for (int z = -4; z <= 4; z++) {
                if (x * x + z * z > 16 || onPath(bx + x, bz + z)) continue;
                int h = hash(bx + x, 7, bz + z) % 6;
                if (h < 3 && !air(w, bx + x, Y0 - 1, bz + z)) set(w, bx + x, Y0 - 1, bz + z, h == 0 ? "minecraft:bone_block" : "minecraft:sculk");
            }
        }
        for (double r = biteR; r <= ISLAND_R + 1; r += 0.5) {
            int x = (int) Math.round(Math.cos(bite + Math.sin(r * 0.5) * 0.06) * r);
            int z = (int) Math.round(Math.sin(bite + Math.sin(r * 0.5) * 0.06) * r);
            if (onPath(x, z) || air(w, x, Y0 - 1, z)) continue;
            set(w, x, Y0 - 1, z, ((int) (r * 2)) % 3 == 0 ? "minecraft:crying_obsidian" : "minecraft:blackstone");
            set(w, x, Y0 - 2, z, "minecraft:sculk");
        }
        // 樹幹
        for (int y = Y0 - 1; y <= Y0 + 34; y++) {
            double rr = 5.2 - 2.0 * (y - Y0) / 34.0 + (y < Y0 + 3 ? (Y0 + 3 - y) * 0.7 : 0);
            int R = (int) Math.ceil(rr);
            for (int x = -R; x <= R; x++)
                for (int z = -R; z <= R; z++)
                    if (x * x + z * z <= rr * rr) set(w, x, y, z, WOOD);
        }
        // 樹枝與樹冠
        List<double[]> blobs = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            double a = i * 2 * Math.PI / 7 + 0.5;
            double h0 = Y0 + 18 + (i * 3 % 7);
            double L = 12 + (i % 3) * 2;
            double ex = 0, ey = 0, ez = 0;
            for (double s = 0; s <= L; s += 0.5) {
                ex = Math.cos(a) * (3 + s);
                ez = Math.sin(a) * (3 + s);
                ey = h0 + s * 0.55;
                sphere(w, ex, ey, ez, 1.5 - s / L * 0.7, WOOD, false);
            }
            blobs.add(new double[]{ex, ey + 2, ez, 5.5 + (i % 2), 5.5 + (i % 2)});
        }
        blobs.add(new double[]{0, Y0 + 36, 0, 10, 6});
        for (double[] bl : blobs) leaves(w, bl[0], bl[1], bl[2], bl[3], bl[4]);
        // 往樹走的小徑與燈
        for (int z = 7; z <= BACK_Z + 2; z++)
            for (int x = -1; x <= 1; x++)
                set(w, x, Y0 - 1, z, hash(x, 9, z) % 3 == 0 ? "minecraft:mossy_stone_bricks" : "minecraft:stone_bricks");
        for (int z : new int[]{10, 20, 25}) {
            for (int x : new int[]{-2, 2}) {
                set(w, x, Y0, z, "minecraft:mossy_cobblestone_wall");
                set(w, x, Y0 + 1, z, "minecraft:lantern");
            }
        }
        // 選章傳送門：黑曜石框，兩側木柱與杜鵑葉
        for (int x = -2; x <= 2; x++) {
            for (int y = Y0 - 1; y <= Y0 + 3; y++) {
                boolean frame = x == -2 || x == 2 || y == Y0 - 1 || y == Y0 + 3;
                set(w, x, y, GATE_Z, frame ? "minecraft:obsidian" : "minecraft:nether_portal[axis=x]");
            }
        }
        for (int x : new int[]{-3, 3}) {
            for (int y = Y0; y <= Y0 + 4; y++) set(w, x, y, GATE_Z, WOOD);
            set(w, x, Y0 + 5, GATE_Z, "minecraft:flowering_azalea_leaves[persistent=true]");
        }
        for (int x = -2; x <= 2; x++) set(w, x, Y0 + 4, GATE_Z, "minecraft:azalea_leaves[persistent=true]");
        // 回主城的傳送台
        for (int x = -2; x <= 2; x++) {
            for (int dz = -2; dz <= 2; dz++) {
                boolean inner = Math.abs(x) <= 1 && Math.abs(dz) <= 1;
                set(w, x, Y0 - 1, BACK_Z + dz, inner ? (x == 0 && dz == 0 ? "minecraft:chiseled_quartz_block" : "minecraft:quartz_block") : "minecraft:smooth_quartz");
            }
        }
        // 島上的草與花（避開小徑、傳送門與樹根）
        String[] plants = {"minecraft:short_grass", "minecraft:short_grass", "minecraft:short_grass", "minecraft:fern",
                "minecraft:azure_bluet", "minecraft:lily_of_the_valley", "minecraft:cornflower", "minecraft:moss_carpet"};
        for (int x = -ISLAND_R; x <= ISLAND_R; x++) {
            for (int z = -ISLAND_R; z <= ISLAND_R; z++) {
                if (onPath(x, z) || Math.abs(z - GATE_Z) <= 1 && Math.abs(x) <= 3) continue;
                int h = hash(x, 11, z) % 100;
                if (h >= 30) continue;
                String below = w.getBlockAt(TX + x, Y0 - 1, TZ + z).getType().name();
                if (!below.equals("GRASS_BLOCK") && !below.equals("MOSS_BLOCK")) continue;
                if (!air(w, x, Y0, z)) continue;
                set(w, x, Y0, z, plants[h % plants.length]);
            }
        }
    }

    private void sphere(World w, double cx, double cy, double cz, double rad, String mat, boolean onlyAir) {
        int x0 = (int) Math.floor(cx - rad), x1 = (int) Math.ceil(cx + rad);
        int y0 = (int) Math.floor(cy - rad), y1 = (int) Math.ceil(cy + rad);
        int z0 = (int) Math.floor(cz - rad), z1 = (int) Math.ceil(cz + rad);
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++) {
                    double dx = x + 0.5 - cx, dy = y + 0.5 - cy, dz = z + 0.5 - cz;
                    if (dx * dx + dy * dy + dz * dz > rad * rad) continue;
                    if (onPath(x, z) && y >= Y0 - 1 && y <= Y0 + 3) continue;
                    if (onlyAir && !air(w, x, y, z)) continue;
                    set(w, x, y, z, mat);
                }
    }

    private void leaves(World w, double cx, double cy, double cz, double rxz, double ry) {
        int x0 = (int) Math.floor(cx - rxz), x1 = (int) Math.ceil(cx + rxz);
        int y0 = (int) Math.floor(cy - ry), y1 = (int) Math.ceil(cy + ry);
        int z0 = (int) Math.floor(cz - rxz), z1 = (int) Math.ceil(cz + rxz);
        for (int x = x0; x <= x1; x++)
            for (int y = y0; y <= y1; y++)
                for (int z = z0; z <= z1; z++) {
                    double dx = (x + 0.5 - cx) / rxz, dy = (y + 0.5 - cy) / ry, dz = (z + 0.5 - cz) / rxz;
                    double d = dx * dx + dy * dy + dz * dz;
                    if (d > 1) continue;
                    int h = hash(x, y, z);
                    if (d > 0.7 && h % 5 == 0) continue;               // 邊緣留點縫
                    if (!air(w, x, y, z)) continue;
                    String m = h % 60 == 0 ? "minecraft:shroomlight"
                            : h % 9 == 0 ? "minecraft:flowering_azalea_leaves[persistent=true]"
                            : h % 4 == 0 ? "minecraft:azalea_leaves[persistent=true]"
                            : "minecraft:oak_leaves[persistent=true]";
                    set(w, x, y, z, m);
                }
    }
}
