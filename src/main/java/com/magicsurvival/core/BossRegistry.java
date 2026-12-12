package com.magicsurvival.core;

import java.util.List;

/** 15 隻首領名單（設計書暫定名單；藍階「斯芬克斯」是塞壬的暫代候選）。 */
public final class BossRegistry {
    public record Boss(String id, String name, String tier) {}

    public static final List<String> TIERS = List.of("白", "藍", "紅", "金");

    public static final List<Boss> ALL = List.of(
            new Boss("harpy", "哈耳庇厄", "白"),
            new Boss("satyr", "薩堤", "白"),
            new Boss("troll", "巨魔", "白"),
            new Boss("draugr", "亡靈戰士", "白"),
            new Boss("cacus", "卡庫斯", "白"),
            new Boss("centaur", "半人馬", "藍"),
            new Boss("sphinx", "斯芬克斯", "藍"),
            new Boss("frost_giant", "霜巨人", "藍"),
            new Boss("valkyrie", "女武神", "藍"),
            new Boss("arachne", "阿拉克涅", "藍"),
            new Boss("minotaur", "彌諾陶洛斯", "紅"),
            new Boss("hydra", "九頭蛇", "紅"),
            new Boss("medusa", "美杜莎", "紅"),
            new Boss("cerberus", "地獄三頭犬", "紅"),
            new Boss("skadi", "斯卡蒂", "紅"),
            new Boss("siren", "塞壬", "紅"),
            new Boss("ares", "阿瑞斯", "金"),
            new Boss("hel", "海拉", "金"),
            new Boss("fenrir", "芬里爾", "金"),
            new Boss("jormungandr", "耶夢加得", "金"),
            new Boss("typhon", "堤豐", "金"),
            new Boss("nidhogg", "尼德霍格", "金"));

    private BossRegistry() {}

    public static Boss find(String id) {
        for (Boss b : ALL) {
            if (b.id().equalsIgnoreCase(id)) return b;
        }
        return null;
    }
}
