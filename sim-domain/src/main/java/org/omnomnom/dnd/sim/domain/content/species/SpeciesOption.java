package org.omnomnom.dnd.sim.domain.content.species;

import java.util.Arrays;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.Coded;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/** What a person picks within a species: an ancestor, a lineage, a gift or a legacy. */
public enum SpeciesOption implements Coded {
    BLACK_DRAGON(Species.DRAGONBORN, "draconic-ancestor-black", "Black", DamageType.ACID),
    BLUE_DRAGON(Species.DRAGONBORN, "draconic-ancestor-blue", "Blue", DamageType.LIGHTNING),
    BRASS_DRAGON(Species.DRAGONBORN, "draconic-ancestor-brass", "Brass", DamageType.FIRE),
    BRONZE_DRAGON(Species.DRAGONBORN, "draconic-ancestor-bronze", "Bronze", DamageType.LIGHTNING),
    COPPER_DRAGON(Species.DRAGONBORN, "draconic-ancestor-copper", "Copper", DamageType.ACID),
    GOLD_DRAGON(Species.DRAGONBORN, "draconic-ancestor-gold", "Gold", DamageType.FIRE),
    GREEN_DRAGON(Species.DRAGONBORN, "draconic-ancestor-green", "Green", DamageType.POISON),
    RED_DRAGON(Species.DRAGONBORN, "draconic-ancestor-red", "Red", DamageType.FIRE),
    SILVER_DRAGON(Species.DRAGONBORN, "draconic-ancestor-silver", "Silver", DamageType.COLD),
    WHITE_DRAGON(Species.DRAGONBORN, "draconic-ancestor-white", "White", DamageType.COLD),
    DROW(Species.ELF, "elven-lineage-drow", "Drow", null),
    HIGH_ELF(Species.ELF, "elven-lineage-high-elf", "High Elf", null),
    WOOD_ELF(Species.ELF, "elven-lineage-wood-elf", "Wood Elf", null),
    FOREST_GNOME(Species.GNOME, "gnomish-lineage-forest-gnome", "Forest Gnome", null),
    ROCK_GNOME(Species.GNOME, "gnomish-lineage-rock-gnome", "Rock Gnome", null),
    CLOUDS_JAUNT(Species.GOLIATH, "giant-ancestry-clouds-jaunt", "Cloud's Jaunt", null),
    FIRES_BURN(Species.GOLIATH, "giant-ancestry-fires-burn", "Fire's Burn", null),
    FROSTS_CHILL(Species.GOLIATH, "giant-ancestry-frosts-chill", "Frost's Chill", null),
    HILLS_TUMBLE(Species.GOLIATH, "giant-ancestry-hills-tumble", "Hill's Tumble", null),
    STONES_ENDURANCE(Species.GOLIATH, "giant-ancestry-stones-endurance", "Stone's Endurance", null),
    STORMS_THUNDER(Species.GOLIATH, "giant-ancestry-storms-thunder", "Storm's Thunder", null),
    ABYSSAL(Species.TIEFLING, "fiendish-legacy-abyssal", "Abyssal", DamageType.POISON),
    CHTHONIC(Species.TIEFLING, "fiendish-legacy-chthonic", "Chthonic", DamageType.NECROTIC),
    INFERNAL(Species.TIEFLING, "fiendish-legacy-infernal", "Infernal", DamageType.FIRE);

    private final Species species;
    private final String code;
    private final String title;
    private final DamageType damage;

    SpeciesOption(Species species, String code, String title, DamageType damage) {
        this.species = species;
        this.code = code;
        this.title = title;
        this.damage = damage;
    }

    public Species species() {
        return species;
    }

    @Override
    public String code() {
        return code;
    }

    /** Its name in the SRD. */
    public String title() {
        return title;
    }

    /** The damage its owner has Resistance to by it; empty for an option that gives none. */
    public Optional<DamageType> damage() {
        return Optional.ofNullable(damage);
    }

    public static Optional<SpeciesOption> bySlug(String slug) {
        return Arrays.stream(values()).filter(option -> option.code.equals(slug)).findFirst();
    }
}
