package com.magicsurvival.core;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.block.Block;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.IronGolem;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitRunnable;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * 古堡、孤塔、地下墓窟：一層一層的房間。房間都是程式蓋的，進到哪一間才蓋哪一間。
 * 防呆引路：清完的房間出口打開，地上有往傳送踏板的粒子路線、動作列顯示距離；站上踏板就整隊傳到下一間；
 * 60 秒沒進展會在聊天欄給「回到房間入口」；掉出地圖自動傳回入口。
 */
final class RuinCastle extends RuinRun {
    static final List<String> COMBAT = List.of("hall", "pillars", "bridge", "cages", "patrol");
    static final List<String> TRAP = List.of("vents", "boulder", "axes");
    static final List<String> PUZZLE = List.of("statues", "memory", "plates");
    static final List<String> ELITE = List.of("duel", "twin");
    private static final int VEST = 4;
    /** 割草（12/13 實測後）：每間戰鬥房的擊殺數（簡單／普通／困難／夢魘），每多一個隊友 +20%。 */
    static final int[] HORDE_QUOTA = {30, 45, 60, 80};
    /** 雜兵：白怪，血量 ×0.7（約現在房間怪的 35%）、傷害 ×0.6；每 15 隻一隻藍色小隊長。 */
    static final double GRUNT_HP = 0.7, GRUNT_DMG = 0.6;
    static final int CAPTAIN_EVERY = 15;

    static final class Room {
        final String kind;
        int floor, idx;
        int ox, oy, oz, wd, ln, ht;
        boolean built, cleared;
        int phase;
        long t0, nextAt;
        final Set<UUID> group = new HashSet<>();
        // 割草：殺滿 quota 隻才算清完
        int quota, spawned, lastKilled;
        final Set<UUID> horde = new HashSet<>();
        final List<Location> gates = new ArrayList<>();
        long hordeNext, barAt;
        Room(String kind) { this.kind = kind; }
    }

    private final List<List<Room>> floors = new ArrayList<>();
    private int curF = 0, curR = 0;
    private Room cur;
    private long lastProgress;
    private boolean countdown;
    private ItemDisplay padBeam;
    private BukkitRunnable roomTask;
    private RuinBoss boss;
    // 各房間的執行狀態
    private final List<LivingEntity> statues = new ArrayList<>();
    private final Map<UUID, String> statueEl = new HashMap<>();
    private final Set<UUID> statueLit = new HashSet<>();
    private final Map<UUID, UUID> twins = new HashMap<>();
    private UUID throneGuard;
    private Location chestAt;
    private boolean mimic, chestOpen;
    private UUID mimicId;
    private int[] seq;
    private int seqIdx;
    private final Map<UUID, Integer> lastPlate = new HashMap<>();
    private long plateSince;
    private boolean plateCovered;
    private int patrolWp;
    private final List<Location> waypoints = new ArrayList<>();
    private final Set<Long> ventHit = new HashSet<>();
    private final int[] ventState = new int[12];

    RuinCastle(RuinService svc, RuinService.Building b, int diff, int slot) {
        super(svc, b, diff, slot);
    }

    @Override String title() { return RuinService.typeName(b.type); }

    private boolean tower() { return b.type.equals("tower"); }

    private boolean crypt() { return b.type.equals("crypt"); }

    // ------------------------------------------------------------ 抽房間

    private String pickFrom(List<String> l, Set<String> used, boolean repeat) {
        List<String> c = new ArrayList<>();
        for (String s : l) if (!used.contains(s)) c.add(s);
        if (c.isEmpty()) {
            if (!repeat) return null;
            c.addAll(l);
        }
        String s = c.get(svc.rng.nextInt(c.size()));
        used.add(s);
        return s;
    }

    private String pickSide(Set<String> used) {
        double r = svc.rng.nextDouble();
        List<String> cat = r < 0.4 ? COMBAT : r < 0.7 ? TRAP : PUZZLE;
        String s = pickFrom(cat, used, false);
        if (s == null) s = pickFrom(TRAP, used, false);
        if (s == null) s = pickFrom(PUZZLE, used, false);
        if (s == null) s = pickFrom(COMBAT, used, true);
        return s;
    }

    @Override
    void build() {
        int nf = RuinService.FLOORS[diff] + (tower() ? 1 : 0);
        Set<String> used = new HashSet<>();
        for (int f = 0; f < nf - 1; f++) {
            List<String> kinds = new ArrayList<>();
            if (tower()) {
                if (f % 2 == 0) kinds.add(diff >= 1 && f % 4 == 0 ? pickFrom(ELITE, used, true) : pickFrom(COMBAT, used, true));
                else kinds.add(svc.rng.nextBoolean() ? pickFrom(TRAP, used, true) : pickFrom(PUZZLE, used, true));
            } else {
                kinds.add(diff >= 1 ? pickFrom(ELITE, used, true) : pickFrom(COMBAT, used, true));
                kinds.add(pickSide(used));
                java.util.Collections.shuffle(kinds, svc.rng);
            }
            List<Room> fl = new ArrayList<>();
            for (String k : kinds) fl.add(new Room(k));
            floors.add(fl);
        }
        // 招牌房：放在中間那一層，取代一間
        int sf = Math.max(0, (nf - 1) / 2 - (nf > 3 ? 0 : 1));
        if (sf < floors.size()) {
            List<Room> fl = floors.get(sf);
            String sig = tower() ? "stars" : crypt() ? "coffin" : "throne";
            fl.set(fl.size() - 1, new Room(sig));
        }
        // 寶庫：每座 1～2 間，加在某幾層的最後
        int chests = 1 + (svc.rng.nextBoolean() ? 1 : 0);
        List<Integer> fs = new ArrayList<>();
        for (int i = 0; i < floors.size(); i++) fs.add(i);
        java.util.Collections.shuffle(fs, svc.rng);
        for (int i = 0; i < chests && i < fs.size(); i++) floors.get(fs.get(i)).add(new Room("vault"));
        List<Room> last = new ArrayList<>();
        last.add(new Room("boss"));
        floors.add(last);
        for (int f = 0; f < floors.size(); f++) {
            for (int i = 0; i < floors.get(f).size(); i++) {
                Room r = floors.get(f).get(i);
                r.floor = f;
                r.idx = i;
                dims(r);
                r.ox = base.getBlockX() + f * 100;
                r.oz = base.getBlockZ() + i * 70;
                r.oy = base.getBlockY() + (tower() ? f * 9 : crypt() ? -f * 8 : f * 6);
            }
        }
    }

    private static void dims(Room r) {
        int[] d = switch (r.kind) {
            // 戰鬥房 12/13 加大約 2 倍面積（割草要空間，移動速度才有用）
            case "hall" -> new int[]{29, 41, 9};
            case "pillars" -> new int[]{29, 41, 10};
            case "bridge" -> new int[]{21, 45, 10};
            case "cages" -> new int[]{31, 31, 8};
            case "patrol" -> new int[]{31, 37, 8};
            case "vents" -> new int[]{7, 33, 6};
            case "boulder" -> new int[]{9, 33, 16};
            case "axes" -> new int[]{9, 31, 7};
            case "statues" -> new int[]{15, 19, 8};
            case "memory" -> new int[]{13, 17, 7};
            case "plates" -> new int[]{15, 17, 7};
            case "duel" -> new int[]{25, 31, 8};
            case "twin" -> new int[]{27, 33, 8};
            case "vault" -> new int[]{9, 11, 6};
            case "throne" -> new int[]{27, 37, 11};
            case "stars" -> new int[]{29, 29, 8};
            case "coffin" -> new int[]{25, 37, 8};
            default -> new int[]{35, 35, 13};
        };
        r.wd = d[0];
        r.ln = d[1];
        r.ht = d[2];
    }

    // ------------------------------------------------------------ 進場與推進

    @Override
    void begin(List<Player> party) {
        cur = floors.get(0).get(0);
        buildRoom(cur);
        for (Player p : party) {
            p.teleport(entry(cur));
            p.setFallDistance(0);
        }
        enterRoom(cur);
    }

    Location entry(Room r) {
        Location l = new Location(w, r.ox + r.wd / 2 + 0.5, r.oy + 1, r.oz + 1.5);
        l.setYaw(0);
        return l;
    }

    Location pad(Room r) {
        int y = r.kind.equals("boulder") ? r.oy + slope(r.ln - 1) : r.oy;
        return new Location(w, r.ox + r.wd / 2 + 0.5, y + 1, r.oz + r.ln + 2 + 0.5);
    }

    Location center(Room r) {
        return new Location(w, r.ox + r.wd / 2.0, r.oy + 1, r.oz + r.ln / 2.0);
    }

    @Override
    Location respawnPoint(Player p) {
        return cur == null ? rest : entry(cur);
    }

    private boolean lastOfFloor(Room r) {
        List<Room> fl = floors.get(r.floor);
        return fl.get(fl.size() - 1) == r;
    }

    private String nextLabel() {
        if (lastOfFloor(cur)) {
            return curF + 1 == floors.size() - 1 ? "往首領房" : (crypt() ? "往下一層" : "往上一層");
        }
        return "往下一間";
    }

    private void enterRoom(Room r) {
        long now = System.currentTimeMillis();
        r.t0 = now;
        r.phase = 0;
        r.nextAt = now + 2000;
        lastProgress = now;
        countdown = false;
        String[] info = info(r);
        int total = 0;
        for (List<Room> fl : floors) total += fl.size();
        int n = 0;
        for (int f = 0; f < r.floor; f++) n += floors.get(f).size();
        n += r.idx + 1;
        titleAll(info[0], "第 " + (r.floor + 1) + " 層　" + info[1], RuinService.elColor(element));
        broadcast(Component.text("【第 " + (r.floor + 1) + "／" + floors.size() + " 層・第 " + n + "／" + total + " 間】" + info[0] + "：" + info[1], NamedTextColor.YELLOW));
        setupRoom(r);
    }

    private String[] info(Room r) {
        return switch (r.kind) {
            case "hall" -> new String[]{"大廳混戰", "怪物從三個方向不斷湧進來，殺滿數量才開門"};
            case "pillars" -> new String[]{"柱廳", "遠程怪站在後方高台，柱子可以擋"};
            case "bridge" -> new String[]{"斷橋", "窄橋兩頭都有怪；掉下去走兩端的台階回來，不會受傷"};
            case "cages" -> new String[]{"牢籠", "每 8 秒打開一個籠子，怪物從籠裡湧出，殺滿數量才開門"};
            case "patrol" -> new String[]{"守衛巡邏", "巡邏隊還沒發現你，一開打援軍就會湧進來"};
            case "vents" -> new String[]{"噴火口走廊", "地上的噴口變紅 1 秒後噴火，從兩排之間走過去"};
            case "boulder" -> new String[]{"滾石坡道", "巨石會從坡頂滾下來，躲進兩側的凹槽，走到坡頂"};
            case "axes" -> new String[]{"擺錘斧", "地上的紅線是斧頭掃過的地方，看準空檔走過去"};
            case "statues" -> new String[]{"元素石像", "用相剋的元素技能打石像，4 座全亮就開門"};
            case "memory" -> new String[]{"記憶燈序", "記住牆上燈亮的順序，照順序踩地上同顏色的板子"};
            case "plates" -> new String[]{"壓力板", "兩塊壓力板要同時有人站 2 秒"};
            case "duel" -> new String[]{"精英決鬥", "一隻精英帶著一群雜兵"};
            case "twin" -> new String[]{"雙精英", "兩隻精英靠太近會互相加持，把牠們拉開"};
            case "vault" -> new String[]{"寶庫", "右鍵打開寶箱（小心寶箱怪）"};
            case "throne" -> new String[]{"王座廳", "殺滿侍從的數量，王座守衛才會起身"};
            case "stars" -> new String[]{"觀星台", "天上會落下星光，看到地上的光圈就快走開"};
            case "coffin" -> new String[]{"棺室", "棺材一具一具打開，怪物從棺裡湧出，殺滿數量才開門"};
            default -> new String[]{RuinBoss.nameOf(RuinBoss.kindFor(element)), "副本王"};
        };
    }

    private void roomCleared(Room r) {
        if (r.cleared) return;
        r.cleared = true;
        lastProgress = System.currentTimeMillis();
        stopRoomTask();
        for (LivingEntity s : statues) { mine.remove(s.getUniqueId()); s.remove(); }
        statues.clear();
        for (Player p : active()) p.resetPlayerTime();
        if (r.kind.equals("boss")) return;
        // 開門：鐵柵欄拿掉、踏板發亮
        int cz = r.oz + r.ln;
        int yb = r.kind.equals("boulder") ? r.oy + slope(r.ln - 1) : r.oy;
        for (int dx = -1; dx <= 1; dx++) for (int dy = 1; dy <= 3; dy++) set(r.ox + r.wd / 2 + dx, yb + dy, cz, Material.AIR);
        Location pd = pad(r);
        set(pd.getBlockX(), pd.getBlockY() - 1, pd.getBlockZ(), Material.GOLD_BLOCK);
        if (padBeam != null && padBeam.isValid()) padBeam.remove();
        padBeam = Markers.beam(plugin, pd.clone().add(0, 0, 0), 0.8, 6);
        w.playSound(pd, Sound.BLOCK_IRON_DOOR_OPEN, 1.2f, 0.8f);
        for (Player p : active()) {
            p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_PLING, 1f, 1.6f);
            p.sendMessage(Component.text("房間清完了！出口打開，跟著地上的光點走到發光的踏板，站上去就全隊一起傳送。", NamedTextColor.GREEN));
        }
        if (lastOfFloor(r)) offerBlessings();
    }

    private void advance() {
        countdown = false;
        if (padBeam != null && padBeam.isValid()) padBeam.remove();
        padBeam = null;
        List<Room> fl = floors.get(curF);
        if (curR + 1 < fl.size()) curR++;
        else { curF++; curR = 0; }
        if (curF >= floors.size()) { finish(true, "通關", false); return; }
        Room prev = cur;
        cur = floors.get(curF).get(curR);
        buildRoom(cur);
        for (Player p : active()) {
            p.teleport(entry(cur));
            p.setFallDistance(0);
            p.playSound(p.getLocation(), Sound.ENTITY_ENDERMAN_TELEPORT, 0.8f, 1.1f);
        }
        // 上一間的方塊晚一點清掉
        final Room old = prev;
        Bukkit.getScheduler().runTaskLater(plugin, () -> { if (!over) clearRoom(old); }, 100L);
        enterRoom(cur);
    }

    @Override
    void step(long now) {
        if (cur == null) return;
        // 掉出地圖：傳回房間入口
        for (Player p : active()) {
            if (p.getLocation().getY() < cur.oy - 8 || p.getLocation().getY() > cur.oy + 40) {
                p.teleport(entry(cur));
                p.setFallDistance(0);
                p.sendMessage(Component.text("你掉出房間了，已經傳回房間入口。", NamedTextColor.GRAY));
            }
        }
        if (now - lastProgress > 60_000) {
            lastProgress = now;
            for (Player p : active()) offerReturn(p);
        }
        if (!cur.cleared) {
            roomTick(cur, now);
            return;
        }
        Location pd = pad(cur);
        boolean on = false;
        for (Player p : active()) {
            guide(p, pd, nextLabel());
            Location l = p.getLocation();
            if (Math.abs(l.getX() - pd.getX()) < 1.4 && Math.abs(l.getZ() - pd.getZ()) < 1.4 && Math.abs(l.getY() - pd.getY()) < 2) on = true;
        }
        // 有人站上踏板就整隊傳送（12/13 實測：不再刻意等 3 秒）
        if (on && !countdown) {
            countdown = true;
            w.playSound(pd, Sound.BLOCK_BEACON_POWER_SELECT, 1f, 1.2f);
            advance();
        }
    }

    // ------------------------------------------------------------ 蓋房間

    private int slope(int zLocal) { return Math.max(0, zLocal) / 3; }

    private Material wallMat() {
        return tower() ? Material.DEEPSLATE_BRICKS : crypt() ? Material.MOSSY_STONE_BRICKS : Material.STONE_BRICKS;
    }

    private Material floorMat() {
        return tower() ? Material.POLISHED_DEEPSLATE : crypt() ? Material.COBBLESTONE : Material.POLISHED_ANDESITE;
    }

    private Material accent() { return RuinShell.wall(element, crypt() ? Material.BONE_BLOCK : Material.CHISELED_STONE_BRICKS); }

    private Material lightMat() { return RuinShell.light(element); }

    void clearRoom(Room r) {
        int[] bx = {r.ox - 4, r.oy - 6, r.oz - 2, r.ox + r.wd + 3, r.oy + r.ht + 2, r.oz + r.ln + VEST + 1};
        clearBox(bx);
    }

    private void buildRoom(Room r) {
        if (r.built) return;
        r.built = true;
        track(r.ox - 4, r.oy - 6, r.oz - 2, r.ox + r.wd + 3, r.oy + r.ht + 2, r.oz + r.ln + VEST + 1);
        clearRoom(r);
        if (r.kind.equals("boulder")) { buildSlope(r); return; }
        int x0 = r.ox - 1, x1 = r.ox + r.wd, z0 = r.oz - 1, z1 = r.oz + r.ln + VEST, y0 = r.oy, y1 = r.oy + r.ht;
        Material wall = wallMat(), fl = floorMat(), acc = accent(), lt = lightMat();
        boolean roof = !r.kind.equals("stars");
        for (int x = x0; x <= x1; x++) {
            for (int z = z0; z <= z1; z++) {
                boolean edge = x == x0 || x == x1 || z == z0 || z == z1;
                set(x, y0, z, edge ? wall : ((x + z) % 6 == 0 ? acc : (crypt() && (x * 7 + z * 3) % 11 == 0 ? Material.BONE_BLOCK : fl)));
                if (roof) set(x, y1, z, wall);
                if (edge) for (int y = y0 + 1; y < y1; y++) set(x, y, z, wall);
            }
        }
        // 出口牆與門（清完才打開）
        int ez = r.oz + r.ln;
        for (int x = x0; x <= x1; x++) for (int y = y0 + 1; y < y1; y++) set(x, y, ez, wall);
        for (int dx = -1; dx <= 1; dx++) for (int dy = 1; dy <= 3; dy++) set(r.ox + r.wd / 2 + dx, y0 + dy, ez, Material.IRON_BARS);
        Location pd = pad(r);
        set(pd.getBlockX(), pd.getBlockY() - 1, pd.getBlockZ(), Material.CRYING_OBSIDIAN);
        // 燈：牆上每隔幾格一顆（墓窟暗一檔）
        int step = crypt() ? 8 : 5;
        for (int z = r.oz + 2; z < r.oz + r.ln; z += step) {
            set(x0, y0 + 3, z, lt);
            set(x1, y0 + 3, z, lt);
        }
        set(r.ox + r.wd / 2, y0 + 3, z1, lt);
        if (!roof) {
            for (int x = x0; x <= x1; x += 4) { set(x, y1, z0, lt); set(x, y1, z1, lt); }
        }
        decorate(r);
        ensurePath(r);
    }

    private void buildSlope(Room r) {
        Material wall = wallMat(), fl = floorMat(), lt = lightMat();
        int top = r.oy + r.ht;
        for (int xl = -3; xl <= r.wd + 2; xl++) {
            for (int zl = -1; zl <= r.ln + VEST; zl++) {
                int x = r.ox + xl, z = r.oz + zl;
                int h = r.oy + slope(Math.min(zl, r.ln - 1));
                boolean inside = xl >= 0 && xl < r.wd && zl >= 0 && zl < r.ln + VEST;
                boolean niche = (xl == -1 || xl == -2 || xl == r.wd || xl == r.wd + 1) && zl >= 0 && zl < r.ln && (zl % 8 == 6 || zl % 8 == 7);
                if (xl < -2 || xl > r.wd + 1) {
                    if (zl >= 0 && zl < r.ln && (zl % 8 == 6 || zl % 8 == 7)) for (int y = h; y <= h + 4; y++) set(x, y, z, wall);
                    continue;
                }
                for (int y = r.oy; y <= h; y++) set(x, y, z, fl);
                if (inside || niche) {
                    for (int y = h + 1; y < top; y++) set(x, y, z, Material.AIR);
                    if (niche) { for (int y = h + 4; y < top; y++) set(x, y, z, wall); }
                } else {
                    for (int y = h + 1; y < top; y++) set(x, y, z, wall);
                }
                set(x, top, z, wall);
                if (zl == -1 || zl == r.ln + VEST) for (int y = h + 1; y < top; y++) set(x, y, z, wall);
            }
        }
        int ez = r.oz + r.ln, yb = r.oy + slope(r.ln - 1);
        for (int x = r.ox; x < r.ox + r.wd; x++) for (int y = yb + 1; y < top; y++) set(x, y, ez, wall);
        for (int dx = -1; dx <= 1; dx++) for (int dy = 1; dy <= 3; dy++) set(r.ox + r.wd / 2 + dx, yb + dy, ez, Material.IRON_BARS);
        Location pd = pad(r);
        set(pd.getBlockX(), pd.getBlockY() - 1, pd.getBlockZ(), Material.CRYING_OBSIDIAN);
        for (int z = r.oz + 3; z < r.oz + r.ln; z += 6) set(r.ox - 1, r.oy + slope(z - r.oz) + 4, z, lt);
        for (int z = r.oz + 3; z < r.oz + r.ln; z += 6) set(r.ox + r.wd, r.oy + slope(z - r.oz) + 4, z, lt);
        ensurePath(r);
    }

    private void decorate(Room r) {
        int cx = r.ox + r.wd / 2, y0 = r.oy;
        Material acc = accent(), lt = lightMat();
        switch (r.kind) {
            case "pillars" -> {
                for (int pz = r.oz + 6; pz < r.oz + r.ln - 8; pz += 6) for (int s : new int[]{-9, -4, 4, 9}) {
                    int px = cx + s;
                    for (int ax = 0; ax <= 1; ax++) for (int az = 0; az <= 1; az++) for (int y = 1; y < r.ht; y++) set(px + ax, y0 + y, pz + az, acc);
                }
                // 遠程看台分在左右兩側，中間 7 格是通往出口的主通道（格局規則：擺設不擋主通道）
                for (int x = r.ox; x < r.ox + r.wd; x++) {
                    if (Math.abs(x - cx) <= 3) continue;
                    for (int z = r.oz + r.ln - 5; z < r.oz + r.ln; z++) {
                        set(x, y0 + 1, z, wallMat());
                        set(x, y0 + 2, z, floorMat());
                    }
                }
                for (int s : new int[]{-5, -4, 4, 5}) set(cx + s, y0 + 1, r.oz + r.ln - 6, floorMat());
            }
            case "bridge" -> {
                for (int x = r.ox; x < r.ox + r.wd; x++) for (int z = r.oz + 4; z < r.oz + r.ln - 4; z++) {
                    set(x, y0 - 4, z, floorMat());
                    for (int y = y0 - 3; y <= y0; y++) set(x, y, z, Material.AIR);
                    set(r.ox - 1, y0 - 3, z, wallMat());
                    set(r.ox + r.wd, y0 - 3, z, wallMat());
                    for (int y = y0 - 4; y < y0; y++) { set(r.ox - 1, y, z, wallMat()); set(r.ox + r.wd, y, z, wallMat()); }
                }
                for (int z = r.oz + 4; z < r.oz + r.ln - 4; z++) for (int x = cx - 2; x <= cx + 2; x++) set(x, y0, z, acc);
                // 坑兩端的台階（靠牆）
                int sx = r.ox + 1;
                set(sx, y0 - 1, r.oz + 4, floorMat()); set(sx, y0 - 2, r.oz + 5, floorMat()); set(sx, y0 - 3, r.oz + 6, floorMat());
                for (int y = y0 - 3; y < y0 - 1; y++) set(sx, y, r.oz + 4, floorMat());
                set(sx, y0 - 3, r.oz + 5, floorMat());
                int ez = r.oz + r.ln - 5;
                set(sx, y0 - 1, ez, floorMat()); set(sx, y0 - 2, ez - 1, floorMat()); set(sx, y0 - 3, ez - 2, floorMat());
                for (int y = y0 - 3; y < y0 - 1; y++) set(sx, y, ez, floorMat());
                set(sx, y0 - 3, ez - 1, floorMat());
            }
            case "cages" -> {
                for (Location c : cageCenters(r)) cage(c, Material.IRON_BARS);
            }
            case "vents" -> {
                for (int k = 0; k < 10; k++) {
                    int z = r.oz + 4 + 3 * k;
                    for (int x = r.ox; x < r.ox + r.wd; x++) set(x, y0, z, Material.POLISHED_BLACKSTONE);
                }
            }
            case "axes" -> {
                for (int k = 0; k < 3; k++) {
                    int z = r.oz + 8 + 7 * k;
                    for (int x = r.ox; x < r.ox + r.wd; x++) set(x, y0, z, Material.RED_TERRACOTTA);
                }
            }
            case "statues" -> {
                for (int i = 0; i < 4; i++) set(statueX(r, i), y0, r.oz + r.ln - 7, Material.CHISELED_STONE_BRICKS);
            }
            case "memory" -> {
                for (int i = 0; i < 4; i++) {
                    int x = r.ox + 1 + i * 3;
                    for (int ax = 0; ax <= 1; ax++) for (int az = 0; az <= 1; az++) set(x + ax, y0, r.oz + 8 + az, plateColor(i));
                    set(x, y0 + 3, r.oz + r.ln, lampOff(i));
                    set(x + 1, y0 + 3, r.oz + r.ln, lampOff(i));
                }
            }
            case "plates" -> {
                for (int px : new int[]{r.ox + 2, r.ox + r.wd - 3}) {
                    set(px, y0, r.oz + 8, Material.CHISELED_STONE_BRICKS);
                    set(px, y0 + 1, r.oz + 8, Material.LIGHT_WEIGHTED_PRESSURE_PLATE);
                }
            }
            case "vault" -> {
                chestAt = new Location(w, cx, y0 + 1, r.oz + r.ln / 2);
                set(cx, y0 + 1, r.oz + r.ln / 2, Material.CHEST);
                set(cx - 2, y0 + 1, r.oz + r.ln / 2 + 2, Material.GOLD_BLOCK);
                set(cx + 2, y0 + 1, r.oz + r.ln / 2 + 2, Material.GOLD_BLOCK);
            }
            case "throne" -> {
                // 王座台加寬；守衛站的地方前後左右 3 格、往上到天花板都淨空，大體型的怪才不會卡進方塊
                int tz = throneZ(r);
                for (int x = cx - 4; x <= cx + 4; x++) for (int z = tz - 3; z <= tz + 3; z++) set(x, y0 + 1, z, Material.POLISHED_BLACKSTONE);
                set(cx, y0 + 2, tz + 3, Material.GOLD_BLOCK);
                set(cx, y0 + 3, tz + 3, Material.GOLD_BLOCK);
                for (int s : new int[]{-4, 4}) for (int y = 2; y <= 4; y++) set(cx + s, y0 + y, tz + 3, Material.QUARTZ_PILLAR);
                for (int z = r.oz + 2; z < tz - 3; z++) set(cx, y0, z, Material.RED_WOOL);
            }
            case "coffin" -> {
                for (Location c : coffins(r)) {
                    set(c.getBlockX(), y0 + 1, c.getBlockZ(), Material.POLISHED_BASALT);
                    set(c.getBlockX(), y0 + 1, c.getBlockZ() + 1, Material.POLISHED_BASALT);
                    set(c.getBlockX(), y0 + 2, c.getBlockZ(), Material.DARK_OAK_SLAB);
                    set(c.getBlockX(), y0 + 2, c.getBlockZ() + 1, Material.DARK_OAK_SLAB);
                }
            }
            case "boss" -> {
                String k = RuinBoss.kindFor(element);
                int cz = r.oz + r.ln / 2;
                if (k.equals("ladon")) {
                    for (int y = 1; y <= 6; y++) set(cx, y0 + y, cz, Material.OAK_LOG);
                    for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++) for (int y = 5; y <= 7; y++) {
                        if (Math.abs(dx) + Math.abs(dz) + (y - 6) * 2 > 5 || (dx == 0 && dz == 0 && y < 7)) continue;
                        Block bl = w.getBlockAt(cx + dx, y0 + y, cz + dz);
                        var lv = (org.bukkit.block.data.type.Leaves) Material.OAK_LEAVES.createBlockData();
                        lv.setPersistent(true);
                        bl.setBlockData(lv, false);
                    }
                } else if (k.equals("antaeus")) {
                    for (int dx = -3; dx <= 3; dx++) for (int dz = -3; dz <= 3; dz++)
                        if (dx * dx + dz * dz <= 10) set(cx + dx, y0, cz + dz, (dx + dz) % 2 == 0 ? Material.ROOTED_DIRT : Material.COARSE_DIRT);
                } else {
                    for (int s : new int[]{-8, 8}) for (int t : new int[]{-8, 8})
                        for (int y = 1; y < r.ht; y++) set(cx + s, y0 + y, cz + t, y == 4 ? lt : acc);
                }
            }
            default -> { }
        }
    }

    private List<Location> cageCenters(Room r) {
        return List.of(new Location(w, r.ox + 3, r.oy + 1, r.oz + 4), new Location(w, r.ox + r.wd - 4, r.oy + 1, r.oz + 4),
                new Location(w, r.ox + 3, r.oy + 1, r.oz + r.ln - 4), new Location(w, r.ox + r.wd - 4, r.oy + 1, r.oz + r.ln - 4));
    }

    private void cage(Location c, Material m) {
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) {
            if (Math.abs(dx) < 2 && Math.abs(dz) < 2) continue;
            for (int y = 0; y < 3; y++) set(c.getBlockX() + dx, c.getBlockY() + y, c.getBlockZ() + dz, m);
        }
        for (int dx = -2; dx <= 2; dx++) for (int dz = -2; dz <= 2; dz++) set(c.getBlockX() + dx, c.getBlockY() + 3, c.getBlockZ() + dz, m == Material.AIR ? Material.AIR : Material.IRON_BARS);
    }

    private List<Location> coffins(Room r) {
        List<Location> l = new ArrayList<>();
        for (int i = 0; r.oz + 4 + i * 6 < r.oz + r.ln - 6; i++) {
            l.add(new Location(w, r.ox + 1, r.oy + 1, r.oz + 4 + i * 6));
            l.add(new Location(w, r.ox + r.wd - 2, r.oy + 1, r.oz + 4 + i * 6));
        }
        return l;
    }

    private int statueX(Room r, int i) { return r.ox + 2 + i * 3 + (i >= 2 ? 1 : 0); }

    private static Material plateColor(int i) {
        return switch (i) { case 0 -> Material.RED_CONCRETE; case 1 -> Material.BLUE_CONCRETE; case 2 -> Material.YELLOW_CONCRETE; default -> Material.LIME_CONCRETE; };
    }

    private static Material lampOff(int i) {
        return switch (i) { case 0 -> Material.RED_WOOL; case 1 -> Material.BLUE_WOOL; case 2 -> Material.YELLOW_WOOL; default -> Material.LIME_WOOL; };
    }

    private static String colorName(int i) {
        return switch (i) { case 0 -> "紅"; case 1 -> "藍"; case 2 -> "黃"; default -> "綠"; };
    }

    // ------------------------------------------------------------ 房間開場

    private Location at(Room r, double xl, double zl) {
        return new Location(w, r.ox + xl + 0.5, r.oy + 1.1, r.oz + zl + 0.5);
    }

    private void spawnGroup(Room r, int n, double xl, double zl, double spread) {
        for (int i = 0; i < n; i++) {
            double x = Math.max(0.5, Math.min(r.wd - 1.5, xl + (svc.rng.nextDouble() - 0.5) * spread));
            double z = Math.max(1.5, Math.min(r.ln - 1.5, zl + (svc.rng.nextDouble() - 0.5) * spread));
            LivingEntity le = spawnNormal(at(r, x, z));
            if (le != null) r.group.add(le.getUniqueId());
        }
    }

    private int waveSize() { return 3 + diff + (partySize >= 3 ? 1 : 0); }

    private void setupRoom(Room r) {
        int cx = r.wd / 2;
        switch (r.kind) {
            case "hall" -> startHorde(r, 1.0, gates3(r));
            case "pillars" -> {
                int ranged = 2 + diff / 2;
                List<WildService.Def> rd = new ArrayList<>();
                for (WildService.Tier t : new WildService.Tier[]{WildService.Tier.WHITE, WildService.Tier.BLUE}) {
                    for (WildService.Def d : pool(t)) {
                        EntityType bt = d.body();
                        if (bt == EntityType.SKELETON || bt == EntityType.STRAY || bt == EntityType.BLAZE) rd.add(d);
                    }
                }
                for (int i = 0; i < ranged; i++) {
                    WildService.Def d = rd.isEmpty() ? pickNormal() : rd.get(svc.rng.nextInt(rd.size()));
                    int k = i / 2, sx = Math.min(cx - 4, 2 + k * 4);
                    double x = i % 2 == 0 ? r.ox + sx : r.ox + r.wd - 1 - sx;
                    LivingEntity le = spawnMob(d, new Location(w, x + 0.5, r.oy + 3.1, r.oz + r.ln - 3 + 0.5), 1.0, false);
                    if (le != null) r.group.add(le.getUniqueId());
                }
                startHorde(r, 0.8, List.of(at(r, 1, r.ln * 0.3), at(r, 1, r.ln * 0.6), at(r, r.wd - 2, r.ln * 0.45)));
            }
            case "bridge" -> startHorde(r, 1.0, List.of(at(r, cx - 4, r.ln - 2), at(r, cx + 4, r.ln - 2), at(r, cx, r.ln - 2)));
            case "patrol" -> {
                waypoints.clear();
                waypoints.add(at(r, 3, 4));
                waypoints.add(at(r, r.wd - 4, 4));
                waypoints.add(at(r, r.wd - 4, r.ln - 4));
                waypoints.add(at(r, 3, r.ln - 4));
                patrolWp = 2;
                for (int i = 0; i < 4 + diff; i++) {
                    LivingEntity le = spawnMob(pickNormal(), at(r, r.wd - 4 - (i % 2) * 1.5, r.ln - 6 - i), 1.0, true);
                    if (le != null) r.group.add(le.getUniqueId());
                }
            }
            case "statues" -> {
                String[] els = {"fire", "ice", "lightning", "earth"};
                Set<String> mains = new HashSet<>();
                for (Player p : active()) { var pd = plugin.data().get(p); if (pd != null) mains.add(pd.element); }
                for (int i = 0; i < 4; i++) {
                    String el = els[i];
                    String need = opposite(el);
                    boolean any = !mains.contains(need);
                    Location l = new Location(w, statueX(r, i) + 0.5, r.oy + 1, r.oz + r.ln - 7 + 0.5);
                    l.setYaw(180);
                    IronGolem g = w.spawn(l, IronGolem.class, e -> {
                        e.setAI(false);
                        e.setInvulnerable(true);
                        e.setSilent(true);
                        e.setPersistent(false);
                        e.setRemoveWhenFarAway(false);
                        e.customName(Component.text(Elements.name(el) + "之石像（" + (any ? "任何技能都能打亮" : "用" + Elements.name(need) + "元素技能打亮") + "）", Elements.color(el)));
                        e.setCustomNameVisible(true);
                    });
                    plugin.damage().markTarget(g);
                    plugin.damage().setElement(g, el);
                    statues.add(g);
                    statueEl.put(g.getUniqueId(), any ? "*" : need);
                    mine.add(g.getUniqueId());
                }
                broadcast(Component.text("火與冰相剋、風暴與地面相剋；隊伍裡沒人主修的那一種，用任何技能打都可以。", NamedTextColor.GRAY));
            }
            case "memory" -> {
                seq = new int[4 + (diff >= 2 ? 1 : 0)];
                for (int i = 0; i < seq.length; i++) seq[i] = svc.rng.nextInt(4);
                seqIdx = 0;
                lastPlate.clear();
                r.nextAt = System.currentTimeMillis() + 2500;
            }
            case "plates" -> {
                plateCovered = active().size() <= 1;
                plateSince = 0;
                if (plateCovered) {
                    set(r.ox + r.wd - 3, r.oy + 1, r.oz + 8, Material.MOSSY_COBBLESTONE);
                    broadcast(Component.text("你一個人：右邊的壓力板已經被石塊壓住了，站左邊那塊就好。", NamedTextColor.GRAY));
                }
            }
            case "duel" -> {
                LivingEntity e = spawnElite(at(r, cx, r.ln - 5), affixCount());
                if (e != null) r.group.add(e.getUniqueId());
                startHorde(r, 0.5, gates3(r));
            }
            case "twin" -> {
                LivingEntity a = spawnElite(at(r, 3, r.ln - 5), affixCount());
                LivingEntity bb = spawnElite(at(r, r.wd - 4, r.ln - 5), affixCount());
                if (a != null) r.group.add(a.getUniqueId());
                if (bb != null) r.group.add(bb.getUniqueId());
                if (a != null && bb != null) {
                    twins.put(a.getUniqueId(), bb.getUniqueId());
                    twins.put(bb.getUniqueId(), a.getUniqueId());
                }
                startHorde(r, 0.5, gates3(r));
            }
            case "vault" -> {
                mimic = svc.rng.nextDouble() < 0.25;
                chestOpen = false;
                mimicId = null;
            }
            case "throne" -> {
                Location tl = new Location(w, r.ox + cx + 0.5, r.oy + 2, throneZ(r) + 0.5);
                tl.setYaw(180);
                LivingEntity g = spawnElite(tl, Math.max(1, affixCount()));
                if (g != null) {
                    throneGuard = g.getUniqueId();
                    g.setAI(false);
                    g.customName(Component.text("【王座守衛】", NamedTextColor.GOLD).append(g.customName() == null ? Component.empty() : g.customName()));
                    r.group.add(g.getUniqueId());
                }
                startHorde(r, 1.0, List.of(at(r, 1, r.ln * 0.35), at(r, r.wd - 2, r.ln * 0.35), at(r, 1, r.ln * 0.6), at(r, r.wd - 2, r.ln * 0.6)));
            }
            case "stars" -> {
                for (Player p : active()) p.setPlayerTime(18000, false);
                startHorde(r, 1.0, gates3(r));
            }
            case "coffin" -> {
                r.nextAt = System.currentTimeMillis() + 3000;
                startHorde(r, 1.0, List.of());
            }
            case "cages" -> {
                r.nextAt = System.currentTimeMillis() + 3000;
                startHorde(r, 1.0, List.of());
            }
            case "vents", "boulder", "axes" -> startTrap(r);
            case "boss" -> {
                r.nextAt = System.currentTimeMillis() + 2500;
            }
            default -> { }
        }
    }

    static String opposite(String el) {
        return switch (el) { case "fire" -> "ice"; case "ice" -> "fire"; case "lightning" -> "earth"; default -> "lightning"; };
    }

    /** 王座台的中心：離出口 14 格，門前留淨空區。 */
    private static int throneZ(Room r) { return r.oz + r.ln - 14; }

    // ------------------------------------------------------------ 格局規則：自動檢查路徑（12/13）

    private boolean passable(int x, int y, int z, int doorZ) {
        Material m = w.getBlockAt(x, y, z).getType();
        if (m == Material.IRON_BARS && z == doorZ) return true;      // 出口的鐵柵欄當作已經打開
        return !m.isSolid();
    }

    private boolean standable(int x, int y, int z, int doorZ) {
        return w.getBlockAt(x, y - 1, z).getType().isSolid() && passable(x, y, z, doorZ) && passable(x, y + 1, z, doorZ);
    }

    /** 從入口落點模擬玩家走到傳送踏板（可上一格台階、可往下跳三格）；走得到回傳 true。 */
    boolean pathOk(Room r) {
        int doorZ = r.oz + r.ln;
        Location s = entry(r), t = pad(r);
        int sx = s.getBlockX(), sy = s.getBlockY(), sz = s.getBlockZ();
        int tx = t.getBlockX(), ty = t.getBlockY(), tz = t.getBlockZ();
        int minX = r.ox - 3, maxX = r.ox + r.wd + 2, minZ = r.oz - 1, maxZ = r.oz + r.ln + VEST;
        int minY = r.oy - 6, maxY = r.oy + r.ht + 1;
        java.util.ArrayDeque<int[]> q = new java.util.ArrayDeque<>();
        Set<Long> seen = new HashSet<>();
        q.add(new int[]{sx, sy, sz});
        seen.add(key(sx, sy, sz));
        int[][] dir = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
        while (!q.isEmpty() && seen.size() < 200_000) {
            int[] c = q.poll();
            if (c[0] == tx && c[2] == tz && Math.abs(c[1] - ty) <= 1) return true;
            for (int[] d : dir) {
                int nx = c[0] + d[0], nz = c[2] + d[1];
                if (nx < minX || nx > maxX || nz < minZ || nz > maxZ) continue;
                for (int dy = 1; dy >= -3; dy--) {
                    int ny = c[1] + dy;
                    if (ny < minY || ny > maxY) continue;
                    if (dy == 1 && !passable(c[0], c[1] + 2, c[2], doorZ)) continue;   // 往上踩需要頭頂有空間
                    if (dy < 0) {
                        boolean clear = true;
                        for (int yy = ny + 1; yy <= c[1]; yy++) if (!passable(nx, yy + 1, nz, doorZ) || !passable(nx, yy, nz, doorZ)) { clear = false; break; }
                        if (!clear) continue;
                    }
                    if (!standable(nx, ny, nz, doorZ)) continue;
                    if (seen.add(key(nx, ny, nz))) q.add(new int[]{nx, ny, nz});
                    break;
                }
            }
        }
        return false;
    }

    private static long key(int x, int y, int z) {
        return (((long) x & 0x3FFFFFL) << 42) | (((long) (y + 512) & 0xFFFL) << 30) | ((long) z & 0x3FFFFFFFL);
    }

    /** 蓋好房間後檢查；走不到出口就沿中線挖出 3 格寬、3 格高的通道，並記錄是哪種房間。 */
    private void ensurePath(Room r) {
        if (r.kind.equals("boss") || r.kind.equals("boulder")) return;
        if (pathOk(r)) return;
        int cx = r.ox + r.wd / 2;
        for (int z = r.oz; z < r.oz + r.ln; z++) for (int x = cx - 1; x <= cx + 1; x++) {
            set(x, r.oy, z, floorMat());
            for (int y = r.oy + 1; y <= r.oy + 3; y++) set(x, y, z, Material.AIR);
        }
        plugin.getLogger().warning("一般副本格局檢查：「" + r.kind + "」房走不到出口，已自動挖出中央通道（請修這種房間的格局）");
    }

    // ------------------------------------------------------------ 割草（12/13）

    /** 左、右、後方三個出怪口。 */
    private List<Location> gates3(Room r) {
        return List.of(at(r, 1, r.ln * 0.4), at(r, r.wd - 2, r.ln * 0.6), at(r, r.wd / 2.0, r.ln - 3));
    }

    private int hordeCap() { return 18 + 2 * (Math.max(1, partySize) - 1); }

    private void startHorde(Room r, double share, List<Location> gates) {
        r.quota = Math.max(1, (int) Math.round(HORDE_QUOTA[diff] * (1 + 0.2 * (Math.max(1, partySize) - 1)) * share));
        r.spawned = 0;
        r.lastKilled = 0;
        r.horde.clear();
        r.gates.clear();
        r.gates.addAll(gates);
        r.hordeNext = System.currentTimeMillis() + 1200;
        r.barAt = 0;
    }

    private WildService.Def pickGrunt() {
        List<WildService.Def> l = new ArrayList<>();
        for (WildService.Def d : pool(WildService.Tier.WHITE)) {
            EntityType bt = d.body();
            if (bt == EntityType.SLIME || bt == EntityType.MAGMA_CUBE) continue;     // 會分裂，算不到擊殺
            l.add(d);
        }
        return l.isEmpty() ? pick(WildService.Tier.WHITE) : l.get(svc.rng.nextInt(l.size()));
    }

    /** 每 tick 補怪、顯示擊殺數；殺滿而且場上清空就回傳 true。沒有割草的房間直接回傳 true。 */
    private boolean hordeTick(Room r, long now) {
        if (r.quota <= 0) return true;
        r.horde.removeIf(u -> {
            Entity e = Bukkit.getEntity(u);
            return e == null || e.isDead() || !e.isValid();
        });
        int alive = r.horde.size();
        int killed = r.spawned - alive;
        if (killed != r.lastKilled) { r.lastKilled = killed; lastProgress = now; }
        if (r.spawned < r.quota && alive < hordeCap() && now >= r.hordeNext && !r.gates.isEmpty()) {
            int n = Math.min(3, Math.min(hordeCap() - alive, r.quota - r.spawned));
            Location g = r.gates.get(svc.rng.nextInt(r.gates.size()));
            for (int i = 0; i < n; i++) {
                r.spawned++;
                Location at = g.clone().add((svc.rng.nextDouble() - 0.5) * 2.4, 0, (svc.rng.nextDouble() - 0.5) * 2.4);
                at.setX(Math.max(r.ox + 0.6, Math.min(r.ox + r.wd - 0.6, at.getX())));
                at.setZ(Math.max(r.oz + 1.0, Math.min(r.oz + r.ln - 1.0, at.getZ())));
                LivingEntity le;
                if (r.spawned % CAPTAIN_EVERY == 0) {
                    WildService.Def d = pick(WildService.Tier.BLUE);
                    le = spawnMob(d, at, 1.0, false);
                    if (le != null) {
                        le.customName(Component.text("【小隊長】" + d.name(), NamedTextColor.AQUA));
                        le.setCustomNameVisible(true);
                    }
                } else {
                    le = spawnMob(pickGrunt(), at, GRUNT_HP, false, GRUNT_DMG);
                }
                if (le != null) {
                    r.horde.add(le.getUniqueId());
                    if (!element.isEmpty() && plugin.damage().elementOf(le).isEmpty()) plugin.damage().setElement(le, element);
                }
            }
            r.hordeNext = now + 600;
            alive = r.horde.size();
        }
        boolean allOut = r.spawned >= r.quota;
        if (now >= r.barAt) {
            r.barAt = now + 500;
            Component bar = Component.text("擊殺 " + Math.min(killed, r.quota) + "／" + r.quota, NamedTextColor.GOLD)
                    .append(Component.text(allOut ? "　剩 " + alive + " 隻" : "", NamedTextColor.GRAY));
            for (Player p : active()) p.sendActionBar(bar);
            if (allOut && alive <= 5) {
                for (UUID u : r.horde) { Entity e = Bukkit.getEntity(u); if (e != null) e.setGlowing(true); }
            }
        }
        return allOut && alive == 0;
    }

    // ------------------------------------------------------------ 房間進行

    private void roomTick(Room r, long now) {
        switch (r.kind) {
            case "hall" -> {
                if (hordeTick(r, now)) roomCleared(r);
            }
            case "pillars", "bridge", "duel", "twin" -> {
                if (r.kind.equals("twin")) twinLink();
                boolean done = hordeTick(r, now);
                if (done && allDead(r.group)) roomCleared(r);
            }
            case "cages" -> {
                if (r.phase < 4 && now >= r.nextAt) {
                    Location c = cageCenters(r).get(r.phase);
                    cage(c, Material.AIR);
                    w.playSound(c, Sound.BLOCK_IRON_DOOR_OPEN, 1f, 0.6f);
                    r.gates.add(c.clone().add(0.5, 0.1, 0.5));
                    r.hordeNext = now;
                    r.phase++;
                    r.nextAt = now + 8_000;
                    broadcast(Component.text("籠子打開了（" + r.phase + "／4），怪物不斷湧出！", NamedTextColor.RED));
                    lastProgress = now;
                }
                boolean done = hordeTick(r, now);
                if (r.phase >= 4 && done && allDead(r.group)) roomCleared(r);
            }
            case "patrol" -> patrolTick(r, now);
            case "vents", "boulder", "axes" -> {
                for (Player p : active()) {
                    int zl = p.getLocation().getBlockZ() - r.oz;
                    if (zl >= r.ln - 2) { roomCleared(r); return; }
                }
                if (r.kind.equals("vents")) ventTick(r, now);
                else if (r.kind.equals("boulder")) boulderTick(r, now);
            }
            case "statues" -> {
                if (!statues.isEmpty() && statueLit.size() >= 4) { statueLit.clear(); roomCleared(r); }
            }
            case "memory" -> memoryTick(r, now);
            case "plates" -> platesTick(r, now);
            case "vault" -> {
                if (chestOpen && (mimicId == null || allDead(r.group))) roomCleared(r);
            }
            case "throne" -> {
                Set<UUID> others = new HashSet<>(r.group);
                if (throneGuard != null) others.remove(throneGuard);
                boolean done = hordeTick(r, now);
                if (r.phase < 2 && done && allDead(others)) {
                    r.phase = 2;
                    Entity g = throneGuard == null ? null : Bukkit.getEntity(throneGuard);
                    if (g instanceof LivingEntity le) {
                        le.setAI(true);
                        w.playSound(le.getLocation(), Sound.ENTITY_RAVAGER_ROAR, 1.2f, 0.8f);
                    }
                    titleAll("王座守衛起身了", "現在可以打牠了", NamedTextColor.GOLD);
                    lastProgress = now;
                } else if (r.phase == 2 && allDead(r.group)) {
                    throneGuard = null;
                    roomCleared(r);
                }
            }
            case "stars" -> {
                if (now >= r.nextAt) {
                    r.nextAt = now + 3000;
                    starfall(r);
                }
                if (hordeTick(r, now)) roomCleared(r);
            }
            case "coffin" -> {
                List<Location> cs = coffins(r);
                if (r.phase < cs.size() && now >= r.nextAt) {
                    Location c = cs.get(r.phase);
                    set(c.getBlockX(), r.oy + 2, c.getBlockZ(), Material.AIR);
                    set(c.getBlockX(), r.oy + 2, c.getBlockZ() + 1, Material.AIR);
                    w.spawnParticle(Particle.SOUL, c.clone().add(0.5, 1.5, 1), 20, 0.3, 0.6, 0.5, 0.02);
                    w.playSound(c, Sound.BLOCK_WOODEN_DOOR_OPEN, 1f, 0.5f);
                    Location sp = c.clone().add(c.getBlockX() < r.ox + r.wd / 2 ? 1.5 : -0.5, 0.1, 1);
                    boolean eliteCoffin = r.phase == cs.size() - 1 && diff >= 2;
                    if (eliteCoffin) {
                        LivingEntity e = spawnElite(sp, affixCount());
                        if (e != null) r.group.add(e.getUniqueId());
                    }
                    r.gates.add(sp);
                    r.hordeNext = now;
                    r.phase++;
                    r.nextAt = now + 4000;
                    lastProgress = now;
                }
                boolean done = hordeTick(r, now);
                if (r.phase >= cs.size() && done && allDead(r.group)) roomCleared(r);
            }
            case "boss" -> {
                if (boss == null && now >= r.nextAt) {
                    Location c = center(r);
                    boss = new RuinBoss(this, RuinBoss.kindFor(element), c, r.wd / 2);
                    boss.spawn(new Location(w, c.getX(), r.oy + 1.1, r.oz + r.ln - 5));
                    lastProgress = now;
                }
                if (boss != null) boss.tick(now);
            }
            default -> { }
        }
    }

    private void twinLink() {
        for (var en : twins.entrySet()) {
            Entity a = Bukkit.getEntity(en.getKey()), bb = Bukkit.getEntity(en.getValue());
            if (a == null || bb == null || a.isDead() || bb.isDead()) continue;
            if (a.getLocation().distanceSquared(bb.getLocation()) > 36) continue;
            Location la = a.getLocation().add(0, 1.2, 0), lb = bb.getLocation().add(0, 1.2, 0);
            Vector d = lb.toVector().subtract(la.toVector());
            double len = d.length();
            if (len < 0.1) continue;
            d.multiply(1.0 / len);
            for (double s = 0; s < len; s += 0.6) w.spawnParticle(Particle.DUST, la.clone().add(d.clone().multiply(s)), 1, 0, 0, 0, 0, new Particle.DustOptions(Color.ORANGE, 1.2f));
        }
    }

    private boolean twinNear(UUID u) {
        UUID o = twins.get(u);
        if (o == null) return false;
        Entity a = Bukkit.getEntity(u), bb = Bukkit.getEntity(o);
        return a != null && bb != null && !bb.isDead() && a.getLocation().distanceSquared(bb.getLocation()) <= 36;
    }

    private void patrolTick(Room r, long now) {
        if (r.quota > 0) {
            boolean done = hordeTick(r, now);
            if (done && allDead(r.group)) roomCleared(r);
            return;
        }
        if (allDead(r.group)) { startHorde(r, 0.8, gates3(r)); return; }
        boolean alarm = false;
        for (UUID u : r.group) {
            if (!passiveMobs.contains(u)) { alarm = true; break; }
            Entity e = Bukkit.getEntity(u);
            if (e == null) continue;
            for (Player p : active()) if (p.getLocation().distanceSquared(e.getLocation()) < 7 * 7) { alarm = true; break; }
            if (alarm) break;
        }
        if (alarm) {
            boolean any = false;
            for (UUID u : new ArrayList<>(r.group)) {
                Entity e = Bukkit.getEntity(u);
                if (e != null && passiveMobs.contains(u)) { aggro(e); any = true; }
            }
            if (any) broadcast(Component.text("巡邏隊發現你們了！援軍從四面湧進來！", NamedTextColor.RED));
            startHorde(r, 0.8, gates3(r));
            return;
        }
        if (now < r.nextAt) return;
        r.nextAt = now + 1000;
        Location wp = waypoints.get(patrolWp);
        boolean reached = false;
        int i = 0;
        for (UUID u : r.group) {
            Entity e = Bukkit.getEntity(u);
            if (!(e instanceof Mob m)) continue;
            Location goal = wp.clone().add((i % 2) * 1.5 - 0.75, 0, -(i / 2) * 1.2);
            m.getPathfinder().moveTo(goal, 0.9);
            if (i == 0 && m.getLocation().distanceSquared(wp) < 4) reached = true;
            i++;
        }
        if (reached) patrolWp = (patrolWp + 1) % waypoints.size();
    }

    private void ventTick(Room r, long now) {
        long t = now - r.t0;
        int cycle = (int) (t / 4000);
        long ph = t % 4000;
        for (int k = 0; k < 10; k++) {
            long local = (ph - (k % 2 == 0 ? 0 : 2000) + 4000) % 4000;
            int st = local < 1000 ? 1 : local < 2000 ? 2 : 0;       // 1 預警、2 噴火、0 休息
            int z = r.oz + 4 + 3 * k;
            if (st != ventState[k]) {
                ventState[k] = st;
                Material m = st == 0 ? Material.POLISHED_BLACKSTONE : st == 1 ? Material.REDSTONE_BLOCK : Material.SHROOMLIGHT;
                for (int x = r.ox; x < r.ox + r.wd; x++) set(x, r.oy, z, m);
                if (st == 2) w.playSound(new Location(w, r.ox + r.wd / 2.0, r.oy + 1, z), Sound.ITEM_FIRECHARGE_USE, 0.8f, 0.7f);
            }
            if (st == 2) {
                for (int x = r.ox; x < r.ox + r.wd; x += 2) w.spawnParticle(Particle.FLAME, x + 0.5, r.oy + 1.2, z + 0.5, 6, 0.2, 0.6, 0.2, 0.02);
                long key = k * 100_000L + cycle;
                for (Player p : active()) {
                    Location l = p.getLocation();
                    if (l.getBlockZ() == z && l.getY() < r.oy + 3) {
                        long pk = key * 31 + p.getUniqueId().hashCode();
                        if (ventHit.add(pk)) {
                            hurt(p, 4.0 * dmgMult(), "fire");
                            p.setFireTicks(40);
                        }
                    }
                }
            }
        }
    }

    // 滾石與擺錘需要每 tick 移動，用房間自己的計時器
    private void startTrap(Room r) {
        stopRoomTask();
        if (r.kind.equals("vents")) { java.util.Arrays.fill(ventState, 0); ventHit.clear(); return; }
        if (r.kind.equals("axes")) {
            final List<ItemDisplay> axes = new ArrayList<>();
            for (int k = 0; k < 3; k++) {
                Location l = new Location(w, r.ox + r.wd / 2.0, r.oy + 2.2, r.oz + 8 + 7 * k + 0.5);
                axes.add(w.spawn(l, ItemDisplay.class, d -> {
                    d.setItemStack(new ItemStack(Material.IRON_AXE));
                    d.setTransformation(new Transformation(new Vector3f(), new Quaternionf(), new Vector3f(2.6f, 2.6f, 2.6f), new Quaternionf()));
                    d.setTeleportDuration(1);
                    d.setPersistent(false);
                }));
            }
            final Map<UUID, Long> cd = new HashMap<>();
            roomTask = new BukkitRunnable() {
                int tk = 0;
                @Override public void run() {
                    if (over || r.cleared) { for (ItemDisplay d : axes) d.remove(); cancel(); return; }
                    tk++;
                    long now = System.currentTimeMillis();
                    for (int k = 0; k < 3; k++) {
                        double ph = 2 * Math.PI * tk / (48.0 - diff * 4) + k * 2.1;
                        double x = r.ox + r.wd / 2.0 + 3.4 * Math.sin(ph);
                        double z = r.oz + 8 + 7 * k + 0.5;
                        ItemDisplay d = axes.get(k);
                        Location l = new Location(w, x, r.oy + 2.2, z);
                        l.setYaw((float) (Math.cos(ph) * 60));
                        d.teleport(l);
                        if (tk % 4 == 0) for (double sx = r.ox + 0.5; sx < r.ox + r.wd; sx += 1.0)
                            w.spawnParticle(Particle.DUST, sx, r.oy + 1.05, z, 1, 0, 0, 0, 0, new Particle.DustOptions(Color.RED, 1.0f));
                        for (Player p : active()) {
                            Location pl = p.getLocation();
                            if (Math.abs(pl.getX() - x) < 1.1 && Math.abs(pl.getZ() - z) < 0.9 && pl.getY() < r.oy + 4) {
                                Long last = cd.get(p.getUniqueId());
                                if (last != null && now - last < 1000) continue;
                                cd.put(p.getUniqueId(), now);
                                hurt(p, 5.0 * dmgMult(), "");
                                p.setVelocity(new Vector(0, 0.35, -0.8));
                                w.playSound(pl, Sound.ENTITY_PLAYER_ATTACK_SWEEP, 1f, 0.8f);
                            }
                        }
                    }
                }
            };
            roomTask.runTaskTimer(plugin, 1L, 1L);
        }
        // 滾石：由 boulderTick 決定何時滾，每顆石頭自己一個計時器
    }

    private void boulderTick(Room r, long now) {
        if (now < r.nextAt) return;
        r.nextAt = now + Math.max(1200, 2400 - diff * 250);
        final int lane = svc.rng.nextInt(3);
        final double lx = r.ox + 1.5 + lane * 3;
        final double startZ = r.oz + r.ln - 2.5;
        Location top = new Location(w, lx, r.oy + slope(r.ln - 3) + 1.5, startZ);
        w.spawnParticle(Particle.CLOUD, top, 12, 0.6, 0.4, 0.6, 0.02);
        w.playSound(top, Sound.BLOCK_GRINDSTONE_USE, 1f, 0.5f);
        Bukkit.getScheduler().runTaskLater(plugin, () -> {
            if (over || r.cleared) return;
            BlockDisplay bd = w.spawn(top, BlockDisplay.class, d -> {
                d.setBlock(Material.COBBLESTONE.createBlockData());
                d.setTransformation(new Transformation(new Vector3f(-0.9f, -0.9f, -0.9f), new Quaternionf(), new Vector3f(1.8f, 1.8f, 1.8f), new Quaternionf()));
                d.setTeleportDuration(1);
                d.setPersistent(false);
            });
            final Set<UUID> hit = new HashSet<>();
            new BukkitRunnable() {
                double z = startZ;
                @Override public void run() {
                    if (over || r.cleared || z < r.oz + 0.5) { bd.remove(); cancel(); return; }
                    z -= 0.45;
                    int zl = (int) Math.floor(z - r.oz);
                    double y = r.oy + slope(zl) + 1.9;
                    bd.teleport(new Location(w, lx, y, z));
                    for (Player p : active()) {
                        Location pl = p.getLocation();
                        if (Math.abs(pl.getX() - lx) < 1.4 && Math.abs(pl.getZ() - z) < 1.2 && Math.abs(pl.getY() - y) < 2 && hit.add(p.getUniqueId())) {
                            hurt(p, 5.0 * dmgMult(), "earth");
                            p.setVelocity(new Vector(0, 0.45, -0.9));
                        }
                    }
                }
            }.runTaskTimer(plugin, 1L, 1L);
        }, 16L);
    }

    private void memoryTick(Room r, long now) {
        if (r.phase == 0) {         // 播放順序
            if (now < r.nextAt) return;
            int i = (int) ((now - r.nextAt) / 900);
            long in = (now - r.nextAt) % 900;
            for (int k = 0; k < 4; k++) lamp(r, k, false);
            if (i >= seq.length) {
                r.phase = 1;
                seqIdx = 0;
                lastPlate.clear();
                broadcast(Component.text("照剛才的順序踩地上的色板（共 " + seq.length + " 步）。", NamedTextColor.AQUA));
                return;
            }
            if (in < 600) lamp(r, seq[i], true);
            return;
        }
        if (r.phase == 2) {         // 踩錯：打完冒出來的怪再重播
            if (allDead(r.group)) {
                r.phase = 0;
                r.nextAt = now + 1500;
                broadcast(Component.text("再看一次順序。", NamedTextColor.GRAY));
            }
            return;
        }
        for (Player p : active()) {
            Location l = p.getLocation();
            int plate = -1;
            int zl = l.getBlockZ() - r.oz;
            if ((zl == 8 || zl == 9) && l.getY() < r.oy + 2) {
                int xl = l.getBlockX() - r.ox - 1;
                if (xl >= 0 && xl % 3 != 2 && xl / 3 < 4) plate = xl / 3;
            }
            Integer last = lastPlate.put(p.getUniqueId(), plate);
            if (plate < 0 || (last != null && last == plate)) continue;
            if (plate == seq[seqIdx]) {
                seqIdx++;
                p.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BELL, 1f, 0.8f + seqIdx * 0.15f);
                lamp(r, plate, true);
                final int pl = plate;
                Bukkit.getScheduler().runTaskLater(plugin, () -> { if (!r.cleared) lamp(r, pl, false); }, 8L);
                if (seqIdx >= seq.length) {
                    for (int k = 0; k < 4; k++) lamp(r, k, true);
                    roomCleared(r);
                    return;
                }
                lastProgress = now;
            } else {
                r.phase = 2;
                int want = seq[seqIdx];
                seqIdx = 0;
                w.playSound(p.getLocation(), Sound.BLOCK_NOTE_BLOCK_BASS, 1f, 0.5f);
                broadcast(Component.text("踩錯了（應該是" + colorName(want) + "色）！打倒冒出來的怪再重來。", NamedTextColor.RED));
                spawnGroup(r, 3, r.wd / 2.0, 4, 6);
                return;
            }
        }
    }

    private void lamp(Room r, int i, boolean on) {
        int x = r.ox + 1 + i * 3;
        Material m = on ? Material.SEA_LANTERN : lampOff(i);
        set(x, r.oy + 3, r.oz + r.ln, m);
        set(x + 1, r.oy + 3, r.oz + r.ln, m);
        if (on) w.playSound(new Location(w, x + 1, r.oy + 3, r.oz + r.ln), Sound.BLOCK_NOTE_BLOCK_CHIME, 1f, 0.7f + i * 0.2f);
    }

    private void platesTick(Room r, long now) {
        Location a = new Location(w, r.ox + 2.5, r.oy + 1, r.oz + 8.5), bb = new Location(w, r.ox + r.wd - 2.5, r.oy + 1, r.oz + 8.5);
        boolean onA = false, onB = plateCovered;
        for (Player p : active()) {
            Location l = p.getLocation();
            if (Math.abs(l.getX() - a.getX()) < 1 && Math.abs(l.getZ() - a.getZ()) < 1 && Math.abs(l.getY() - a.getY()) < 1.5) onA = true;
            if (Math.abs(l.getX() - bb.getX()) < 1 && Math.abs(l.getZ() - bb.getZ()) < 1 && Math.abs(l.getY() - bb.getY()) < 1.5) onB = true;
        }
        int n = (onA ? 1 : 0) + (onB ? 1 : 0);
        for (Player p : active()) p.sendActionBar(Component.text("壓力板：" + n + "／2", n == 2 ? NamedTextColor.GREEN : NamedTextColor.YELLOW));
        if (n == 2) {
            if (plateSince == 0) plateSince = now;
            if (now - plateSince >= 2000) roomCleared(r);
        } else plateSince = 0;
    }

    private void starfall(Room r) {
        List<Location> pts = new ArrayList<>();
        for (Player p : active()) pts.add(p.getLocation().clone());
        int extra = 1 + diff / 2;
        for (int i = 0; i < extra; i++) pts.add(new Location(w, r.ox + 1 + svc.rng.nextDouble() * (r.wd - 2), r.oy + 1, r.oz + 1 + svc.rng.nextDouble() * (r.ln - 2)));
        final String el = element.isEmpty() ? "lightning" : element;
        for (Location l : pts) {
            final Location c = l.clone();
            c.setY(r.oy + 1);
            Markers.removeLater(plugin, Warn.disc(plugin, Warn.Kind.BOSS_DMG, c, 1.8, 24).edge, 24L);
            Bukkit.getScheduler().runTaskLater(plugin, () -> {
                if (over || r.cleared) return;
                for (double y = 0; y < 8; y += 0.5) w.spawnParticle(Particle.END_ROD, c.clone().add(0, y, 0), 1, 0.05, 0, 0.05, 0);
                w.spawnParticle(Particle.FIREWORK, c.clone().add(0, 0.5, 0), 20, 0.6, 0.3, 0.6, 0.05);
                w.playSound(c, Sound.ENTITY_FIREWORK_ROCKET_BLAST, 1f, 1.2f);
                for (Player p : active()) if (p.getLocation().distanceSquared(c) < 1.8 * 1.8 && Math.abs(p.getLocation().getY() - c.getY()) < 2.5) hurt(p, 3.5 * dmgMult(), el);
            }, 24L);
        }
    }

    private void stopRoomTask() {
        if (roomTask != null) { try { roomTask.cancel(); } catch (IllegalStateException ignored) { } }
        roomTask = null;
    }

    // ------------------------------------------------------------ 掛鉤

    @Override
    double onHit(org.bukkit.entity.Player src, LivingEntity target, double amount, String el) {
        UUID u = target.getUniqueId();
        String need = statueEl.get(u);
        if (need != null) {
            if (statueLit.contains(u)) return 0;
            if (need.equals("*") || need.equals(el)) {
                statueLit.add(u);
                target.setGlowing(true);
                target.customName(Component.text(target.customName() == null ? "石像" : "石像", NamedTextColor.GREEN).append(Component.text("（亮了）", NamedTextColor.GREEN)));
                Markers.beam(plugin, target.getLocation(), 0.6, 4);
                w.playSound(target.getLocation(), Sound.BLOCK_BEACON_ACTIVATE, 1f, 1.5f);
                broadcast(Component.text("石像亮起（" + statueLit.size() + "／4）", NamedTextColor.GREEN));
                lastProgress = System.currentTimeMillis();
            } else {
                src.sendActionBar(Component.text("這座石像要用" + Elements.name(need) + "元素的技能打", NamedTextColor.YELLOW));
            }
            return 0;
        }
        if (u.equals(throneGuard) && cur != null && cur.kind.equals("throne") && cur.phase < 2) {
            src.sendActionBar(Component.text("侍從還在，王座守衛現在打不動", NamedTextColor.YELLOW));
            return 0;
        }
        if (twins.containsKey(u) && twinNear(u)) amount *= 0.6;
        if (boss != null && boss.isBody(u)) amount = boss.onHit(src, amount, el);
        return super.onHit(src, target, amount, el);
    }

    @Override
    double onMobHit(Entity src, Player vp, double v) {
        if (twins.containsKey(src.getUniqueId()) && twinNear(src.getUniqueId())) v *= 1.3;
        return super.onMobHit(src, vp, v);
    }

    @Override
    void onSummoned(LivingEntity minion, LivingEntity elite) {
        if (cur != null && !cur.cleared) cur.group.add(minion.getUniqueId());
    }

    @Override
    void onMobGone(LivingEntity le, Player killer) {
        UUID u = le.getUniqueId();
        twins.remove(u);
        if (mimicId != null && mimicId.equals(u)) {
            payChest(le.getLocation());
            mimicId = null;
        }
        if (boss != null && boss.isBody(u)) {
            boss.stop();
            for (Player p : players()) p.sendMessage(Component.text("副本王倒下了！", NamedTextColor.GOLD));
            if (cur != null) cur.cleared = true;
            finish(true, "通關", false);
        }
    }

    @Override
    boolean onBlockClick(Player p, Block bl) {
        if (bl.getType() != Material.CHEST || chestAt == null || cur == null || !cur.kind.equals("vault")) return bl.getType() == Material.CHEST;
        if (bl.getX() != chestAt.getBlockX() || bl.getZ() != chestAt.getBlockZ() || chestOpen) return true;
        chestOpen = true;
        bl.setType(Material.AIR, false);
        Location c = chestAt.clone().add(0.5, 0, 0.5);
        lastProgress = System.currentTimeMillis();
        if (mimic) {
            WildService.Def d = new WildService.Def("ruin_mimic", "寶箱怪", WildService.Tier.BLUE, element, EntityType.ZOMBIE, 1.1, 45, 3.0, "寶箱變的怪");
            LivingEntity le = spawnMob(d, c, 1.0, false);
            if (le != null) {
                mimicId = le.getUniqueId();
                cur.group.add(mimicId);
                if (le.getEquipment() != null) le.getEquipment().setHelmet(new ItemStack(Material.CHEST));
                le.customName(Component.text("寶箱怪", NamedTextColor.GOLD));
            }
            titleAll("是寶箱怪！", "打倒牠照樣有寶", NamedTextColor.RED);
            w.playSound(c, Sound.ENTITY_ZOMBIE_AMBIENT, 1f, 0.5f);
        } else {
            payChest(c);
        }
        return true;
    }

    @Override
    void hideBars(Player p) {
        if (boss != null) boss.hide(p);
    }

    @Override
    void onFinish() {
        stopRoomTask();
        if (boss != null) boss.stop();
        for (Player p : players()) p.resetPlayerTime();
        if (padBeam != null && padBeam.isValid()) padBeam.remove();
        for (LivingEntity s : statues) s.remove();
        statues.clear();
    }
}
