package com.magicsurvival.core.boss;

/** 首領 id → 專屬招式。巨魔、哈耳庇厄沿用 DungeonService 內建的招式；九頭蛇的本體招式也在那裡，這裡只補斷頸與螃蟹。 */
public final class Kits {
    private Kits() {}

    public static BossKit create(String id, BossArena a) {
        return switch (id) {
            case "minotaur" -> new MinotaurKit(a);
            case "satyr" -> new SatyrKit(a);
            case "draugr" -> new DraugrKit(a);
            case "centaur" -> new CentaurKit(a);
            case "sphinx" -> new SphinxKit(a);
            case "frost_giant" -> new FrostGiantKit(a);
            case "valkyrie" -> new ValkyrieKit(a);
            case "medusa" -> new MedusaKit(a);
            case "cerberus" -> new CerberusKit(a);
            case "ares" -> new AresKit(a);
            case "hel" -> new HelKit(a);
            case "fenrir" -> new FenrirKit(a);
            case "hydra" -> new HydraKit(a);
            case "cacus" -> new CacusKit(a);
            case "arachne" -> new ArachneKit(a);
            case "skadi" -> new SkadiKit(a);
            case "siren" -> new SirenKit(a);
            case "jormungandr" -> new JormungandrKit(a);
            case "typhon" -> new TyphonKit(a);
            case "nidhogg" -> new NidhoggKit(a);
            default -> null;
        };
    }
}
