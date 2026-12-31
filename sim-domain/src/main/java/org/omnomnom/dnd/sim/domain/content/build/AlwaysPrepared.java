package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import java.util.stream.Stream;

/**
 * The spells a class, or the fixed subclass this simulator builds, always has prepared, each row with the seed's feature
 * that says so and the class level it says so from. Written out rather than read from the features' text, which is
 * prose; a test holds every row against that text. Such a spell takes no place among the prepared spells.
 */
final class AlwaysPrepared {

    private static final String CLERIC = "cleric";
    private static final String WARLOCK = "warlock";
    private static final String SORCERER = "sorcerer";
    private static final String PALADIN = "paladin";
    private static final String DRUID = "druid";

    private static final String LIFE_DOMAIN_SPELLS = "life-domain-spells";
    private static final String FIEND_SPELLS = "fiend-patron-fiend-spells";
    private static final String DRACONIC_SPELLS = "draconic-sorcery-draconic-spells";
    private static final String OATH_SPELLS = "devotion-oath-of-devotion-spells";
    private static final String CIRCLE_SPELLS_FEATURE = "land-circle-of-the-land-spells";

    private static final String BURNING_HANDS = "burning-hands";
    private static final String FIREBALL = "fireball";

    /** The spells a class has from a level of a feature. */
    record Row(String classSlug, String feature, int level, List<String> spells) {}

    static final List<Row> ROWS = List.of(
            row(CLERIC, LIFE_DOMAIN_SPELLS, 3, "aid", "bless", "cure-wounds", "lesser-restoration"),
            row(CLERIC, LIFE_DOMAIN_SPELLS, 5, "mass-healing-word", "revivify"),
            row(CLERIC, LIFE_DOMAIN_SPELLS, 7, "aura-of-life", "death-ward"),
            row(CLERIC, LIFE_DOMAIN_SPELLS, 9, "greater-restoration", "mass-cure-wounds"),
            row(WARLOCK, FIEND_SPELLS, 3, BURNING_HANDS, "command", "scorching-ray", "suggestion"),
            row(WARLOCK, FIEND_SPELLS, 5, FIREBALL, "stinking-cloud"),
            row(WARLOCK, FIEND_SPELLS, 7, "fire-shield", "wall-of-fire"),
            row(WARLOCK, FIEND_SPELLS, 9, "geas", "insect-plague"),
            row(WARLOCK, "warlock-contact-patron", 9, "contact-other-plane"),
            row(SORCERER, DRACONIC_SPELLS, 3, "alter-self", "chromatic-orb", "command", "dragons-breath"),
            row(SORCERER, DRACONIC_SPELLS, 5, "fear", "fly"),
            row(SORCERER, DRACONIC_SPELLS, 7, "arcane-eye", "charm-monster"),
            row(SORCERER, DRACONIC_SPELLS, 9, "legend-lore", "summon-dragon"),
            row(PALADIN, "paladin-paladins-smite", 2, "divine-smite"),
            row(PALADIN, "paladin-faithful-steed", 5, "find-steed"),
            row(PALADIN, OATH_SPELLS, 3, "protection-from-evil-and-good", "shield-of-faith"),
            row(PALADIN, OATH_SPELLS, 5, "aid", "zone-of-truth"),
            row(PALADIN, OATH_SPELLS, 9, "beacon-of-hope", "dispel-magic"),
            row(PALADIN, OATH_SPELLS, 13, "freedom-of-movement", "guardian-of-faith"),
            row(PALADIN, OATH_SPELLS, 17, "commune", "flame-strike"),
            row("ranger", "ranger-favored-enemy", 1, "hunters-mark"),
            row(DRUID, "druid-druidic", 1, "speak-with-animals"),
            row("bard", "bard-words-of-creation", 20, "power-word-heal", "power-word-kill"));

    /** The druid's Circle of the Land Spells, of all four kinds of land. No request can choose a land yet. */
    static final List<Row> CIRCLE_SPELLS = List.of(
            row(DRUID, CIRCLE_SPELLS_FEATURE, 3, "blur", BURNING_HANDS, "fire-bolt", "fog-cloud", "hold-person",
                    "misty-step", "acid-splash", "ray-of-sickness", "web"),
            row(DRUID, CIRCLE_SPELLS_FEATURE, 5, FIREBALL, "sleet-storm", "lightning-bolt", "stinking-cloud"),
            row(DRUID, CIRCLE_SPELLS_FEATURE, 7, "blight", "ice-storm", "freedom-of-movement", "polymorph"),
            row(DRUID, CIRCLE_SPELLS_FEATURE, 9, "wall-of-stone", "cone-of-cold", "tree-stride", "insect-plague"));

    /** Of those, the ones of the Arid land: what a druid has whose habits give it its Circle Spells. */
    static final List<Row> ARID_LAND = List.of(
            row(DRUID, CIRCLE_SPELLS_FEATURE, 3, "blur", BURNING_HANDS, "fire-bolt"),
            row(DRUID, CIRCLE_SPELLS_FEATURE, 5, FIREBALL),
            row(DRUID, CIRCLE_SPELLS_FEATURE, 7, "blight"),
            row(DRUID, CIRCLE_SPELLS_FEATURE, 9, "wall-of-stone"));

    private AlwaysPrepared() {}

    /** The spells a hero of the class and level always has prepared. */
    static List<String> of(String classSlug, int level) {
        return slugs(ROWS, classSlug, level).toList();
    }

    /** The Circle Spells a hero of the class and level would have with one land or another. */
    static List<String> circleSpells(String classSlug, int level) {
        return slugs(CIRCLE_SPELLS, classSlug, level).toList();
    }

    /** The Circle Spells a hero of the class and level has of the Arid land. */
    static List<String> aridLand(String classSlug, int level) {
        return slugs(ARID_LAND, classSlug, level).toList();
    }

    private static Stream<String> slugs(List<Row> rows, String classSlug, int level) {
        return rows.stream()
                .filter(row -> row.classSlug().equals(classSlug) && row.level() <= level)
                .flatMap(row -> row.spells().stream())
                .distinct();
    }

    private static Row row(String classSlug, String feature, int level, String... spells) {
        return new Row(classSlug, feature, level, List.of(spells));
    }
}
