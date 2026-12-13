package com.magicsurvival.core;

import com.magicsurvival.MagicSurvivalPlugin;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Sound;
import org.bukkit.SoundCategory;
import org.bukkit.World;
import org.bukkit.entity.LivingEntity;
import org.bukkit.persistence.PersistentDataType;

import java.util.Map;

/**
 * 命中聲音第四層「身體被打到的材質聲」（2026-12-13【草稿】，技能手感第三輪，跟使用者討論定的五層聲音）：
 * 1 前搖蓄力 → 2 出手 → 3 技能命中（Juice.hitSound，依元素）→ 4 這裡：身體材質 → 5 怪物叫聲（WildSounds，之後加節流）。
 * 第 3、4 層同一刻響；材質分五種：肉、骨、石／金屬、鱗甲、黏液／元素體。
 * 野怪用 wild_id、首領用首領 id 對照；認不出的照原版生物種類猜，最後當成肉。
 */
public final class HitMaterial {
    private HitMaterial() {}

    public enum Kind { FLESH, BONE, STONE, SCALE, SOFT }

    private static final Map<String, Kind> BY_ID = Map.ofEntries(
            // 野怪
            Map.entry("stone_wolf", Kind.STONE), Map.entry("boar_man", Kind.FLESH), Map.entry("ember_lizard", Kind.SCALE),
            Map.entry("frost_walker", Kind.SOFT), Map.entry("thunder_bird", Kind.FLESH), Map.entry("rock_beast", Kind.STONE),
            Map.entry("bog_toad", Kind.SOFT), Map.entry("rock_thrower", Kind.STONE), Map.entry("lava_salamander", Kind.SCALE),
            Map.entry("ice_wolf", Kind.FLESH), Map.entry("storm_hawk", Kind.FLESH), Map.entry("rock_golem", Kind.STONE),
            Map.entry("marsh_scorpion", Kind.SCALE), Map.entry("frost_king", Kind.FLESH), Map.entry("storm_queen", Kind.FLESH),
            Map.entry("quake_colossus", Kind.STONE), Map.entry("snake_mother", Kind.SCALE), Map.entry("ash_king", Kind.FLESH),
            Map.entry("scorch_scorpion", Kind.SCALE), Map.entry("snow_mane", Kind.FLESH), Map.entry("thunder_goat", Kind.FLESH),
            Map.entry("gravel_worm", Kind.SCALE), Map.entry("spore_shroom", Kind.SOFT), Map.entry("muspel_guard", Kind.STONE),
            Map.entry("ice_bear_king", Kind.STONE), Map.entry("thunder_cyclops", Kind.FLESH), Map.entry("stone_jotun", Kind.STONE),
            Map.entry("nidhogg_whelp", Kind.SCALE), Map.entry("crypt_sword", Kind.BONE), Map.entry("crypt_archer", Kind.BONE),
            Map.entry("cave_olm", Kind.SOFT), Map.entry("cotton_sprite", Kind.SOFT), Map.entry("sulfur_gecko", Kind.SCALE),
            Map.entry("cave_slime", Kind.SOFT), Map.entry("cave_slime_small", Kind.SOFT), Map.entry("lost_dwarf", Kind.FLESH),
            Map.entry("abyss_keeper", Kind.STONE), Map.entry("drowned_ghost", Kind.SOFT), Map.entry("abyss_fish", Kind.SCALE),
            Map.entry("sea_priest", Kind.FLESH), Map.entry("trial_wind", Kind.SOFT), Map.entry("nether_flame", Kind.SOFT),
            Map.entry("wailing_soul", Kind.SOFT), Map.entry("slag", Kind.STONE), Map.entry("slag_small", Kind.STONE),
            Map.entry("nether_jailer", Kind.STONE), Map.entry("nether_boar", Kind.FLESH), Map.entry("void_walker", Kind.SOFT),
            Map.entry("void_clam", Kind.STONE), Map.entry("grave_digger", Kind.FLESH), Map.entry("lantern_wraith", Kind.SOFT),
            Map.entry("grave_knight", Kind.STONE), Map.entry("hatchling", Kind.SCALE),
            // 首領
            Map.entry("harpy", Kind.FLESH), Map.entry("satyr", Kind.FLESH), Map.entry("troll", Kind.FLESH),
            Map.entry("draugr", Kind.BONE), Map.entry("cacus", Kind.FLESH), Map.entry("centaur", Kind.FLESH),
            Map.entry("sphinx", Kind.FLESH), Map.entry("frost_giant", Kind.FLESH), Map.entry("valkyrie", Kind.STONE),
            Map.entry("arachne", Kind.FLESH), Map.entry("minotaur", Kind.FLESH), Map.entry("hydra", Kind.SCALE),
            Map.entry("medusa", Kind.SCALE), Map.entry("cerberus", Kind.FLESH), Map.entry("skadi", Kind.FLESH),
            Map.entry("siren", Kind.SCALE), Map.entry("ares", Kind.STONE), Map.entry("hel", Kind.BONE),
            Map.entry("fenrir", Kind.FLESH), Map.entry("jormungandr", Kind.SCALE), Map.entry("typhon", Kind.SCALE),
            Map.entry("antaeus", Kind.FLESH), Map.entry("nidhogg", Kind.SCALE));

    private static NamespacedKey wildKey;

    public static Kind of(MagicSurvivalPlugin plugin, LivingEntity e) {
        if (wildKey == null) wildKey = new NamespacedKey(plugin, "wild_id");
        String id = e.getPersistentDataContainer().get(wildKey, PersistentDataType.STRING);
        if (id == null && plugin.dungeon() != null) id = plugin.dungeon().bossIdOf(e);
        if (id != null) {
            Kind k = BY_ID.get(id);
            if (k != null) return k;
        }
        return switch (e.getType()) {
            case SKELETON, WITHER_SKELETON, STRAY, BOGGED, SKELETON_HORSE -> Kind.BONE;
            case IRON_GOLEM, SHULKER -> Kind.STONE;
            case SLIME, MAGMA_CUBE, BLAZE, VEX, BREEZE, GHAST, ALLAY -> Kind.SOFT;
            case SILVERFISH, ENDERMITE, GUARDIAN, ELDER_GUARDIAN, TURTLE, ARMADILLO, CAVE_SPIDER, SPIDER -> Kind.SCALE;
            default -> Kind.FLESH;
        };
    }

    /**
     * 播材質聲（跟 Juice.hitSound 同一刻）。12/13 使用者：擊中的肉感聲要最大聲，比施法聲明顯，打中跟打空聽得出差別。
     * 音量 1 已是原版上限（再大只會傳更遠），爆擊另有一聲重擊。
     */
    public static void play(MagicSurvivalPlugin plugin, LivingEntity e, Location at, float j, boolean crit) {
        World w = at.getWorld();
        if (w == null) return;
        switch (of(plugin, e)) {
            case FLESH -> {
                w.playSound(at, Sound.ENTITY_PLAYER_ATTACK_STRONG, SoundCategory.PLAYERS, 1.0f, 0.75f * j);
                w.playSound(at, Sound.ENTITY_GOAT_RAM_IMPACT, SoundCategory.PLAYERS, 0.5f, 1.4f * j);
            }
            case BONE -> {
                w.playSound(at, Sound.BLOCK_BONE_BLOCK_BREAK, SoundCategory.PLAYERS, 1.0f, 1.15f * j);
                w.playSound(at, Sound.ENTITY_PLAYER_ATTACK_STRONG, SoundCategory.PLAYERS, 0.5f, 1.0f * j);
            }
            case STONE -> {
                w.playSound(at, Sound.BLOCK_STONE_BREAK, SoundCategory.PLAYERS, 0.9f, 0.8f * j);
                w.playSound(at, Sound.BLOCK_CHAIN_HIT, SoundCategory.PLAYERS, 0.9f, 0.7f * j);
            }
            case SCALE -> {
                w.playSound(at, Sound.ITEM_ARMOR_EQUIP_TURTLE, SoundCategory.PLAYERS, 0.9f, 1.3f * j);
                w.playSound(at, Sound.ENTITY_PLAYER_ATTACK_STRONG, SoundCategory.PLAYERS, 0.7f, 0.9f * j);
            }
            case SOFT -> {
                w.playSound(at, Sound.ENTITY_SLIME_SQUISH_SMALL, SoundCategory.PLAYERS, 0.9f, 1.0f * j);
                w.playSound(at, Sound.BLOCK_WOOL_HIT, SoundCategory.PLAYERS, 0.8f, 0.8f * j);
            }
        }
    }
}
