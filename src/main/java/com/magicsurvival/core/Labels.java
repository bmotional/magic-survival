package com.magicsurvival.core;

import org.bukkit.Color;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.EntitiesLoadEvent;

/**
 * 漂浮文字的統一樣式（2026-12-13，使用者實測：字沒上色、外層陰影讓字糊掉看不清楚）。
 * 所有 TextDisplay 都套這一套：
 * 不加文字陰影（大字的陰影會跟字黏成一團）、不穿牆（穿牆模式字會變半透明）、
 * 文字完全不透明、固定全亮（夜裡或屋簷下不會變暗變灰）、深色實底。
 * 字的顏色由各處自己給（標題用元素／階級色，說明用白或黃）。
 */
public final class Labels implements Listener {

    /**
     * 舊版存在世界裡的標字（要塞、建築副本講台、主城 NPC 頭上）是改版前生成的，
     * 區塊載入時把還帶著陰影或穿牆的舊樣式換成新樣式，不必等它們重生。
     */
    @EventHandler
    public void onLoad(EntitiesLoadEvent e) {
        for (Entity en : e.getEntities())
            if (en instanceof TextDisplay d && (d.isShadowed() || d.isSeeThrough() || d.isDefaultBackground())) readable(d);
    }

    /** 一般標字：深色、幾乎不透明的底。 */
    public static void readable(TextDisplay d) {
        readable(d, 200);
    }

    /** bgAlpha：底色不透明度 0～255（傷害數字用淡一點，才不會整片黑框）。 */
    public static void readable(TextDisplay d, int bgAlpha) {
        d.setShadowed(false);
        d.setSeeThrough(false);
        d.setTextOpacity((byte) -1);
        d.setBrightness(new Display.Brightness(15, 15));
        d.setDefaultBackground(false);
        d.setBackgroundColor(Color.fromARGB(Math.max(0, Math.min(255, bgAlpha)), 10, 10, 16));
    }
}
