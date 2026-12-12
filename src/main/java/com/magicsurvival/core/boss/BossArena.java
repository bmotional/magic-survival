package com.magicsurvival.core.boss;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Location;
import org.bukkit.entity.Mob;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;

import java.util.List;

/** 一場首領戰提供給專屬招式（BossKit）的介面：場地、首領本體、玩家、傷害與移動。 */
public interface BossArena {
    MagicSurvivalPlugin plugin();
    Mob boss();
    String bossId();
    /** 競技場中心；Y＝玩家站立的地面高度。 */
    Location center();
    int half();
    int ceil();
    /** 0 簡單、1 中等、2 困難、3 夢魘。 */
    int difficulty();
    List<Player> inside();
    List<Player> near(Location c, double r);
    Player nearest();
    /** 首領剩餘血量比例（0～1）。 */
    double hpFrac();
    boolean casting();
    void casting(boolean b);
    void unlock(int ticks);
    /** 首領傷害玩家。move＝招式名稱（戰後報告用）；field＝場地危險物（不是首領本體打的）。 */
    void hurt(Player p, double amount, String move, boolean field);
    void knock(Player p, Location from, double strength);
    void narrate(String s);
    /** 地面行走一步（貼地、遇牆不走）。 */
    void groundStep(Vector v);
    /** 直接移到某處（保留模型乘客）。 */
    void place(Location l);
    void face(Location toward);
    Location groundNear(Location base, double minD, double maxD);
    /** 追擊速度倍率。 */
    void chaseSpeed(double mul);
    /** 站著不動（不追擊）。 */
    void hold(boolean b);
    /** 強制追擊某位玩家（null＝追最近的人）。 */
    void chaseTarget(Player p);
    /** 拴住：首領只能在離中心 r 格內移動（0＝不拴）。 */
    void leash(double r);
    Fx fx();
    /** 本體判定框半徑（格），近戰距離要加上它。 */
    double bodyRadius();
}
