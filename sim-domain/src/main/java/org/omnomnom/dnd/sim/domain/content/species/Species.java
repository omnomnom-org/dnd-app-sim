package org.omnomnom.dnd.sim.domain.content.species;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.Coded;

/** A species of the SRD 5.2.1, in the order of the alphabet. */
public enum Species implements Coded {
    DRAGONBORN("dragonborn", "Dragonborn", 30, "Draconic Ancestry"),
    DWARF("dwarf", "Dwarf", 30, null),
    ELF("elf", "Elf", 30, "Elven Lineage"),
    GNOME("gnome", "Gnome", 30, "Gnomish Lineage"),
    GOLIATH("goliath", "Goliath", 35, "Giant Ancestry"),
    HALFLING("halfling", "Halfling", 30, null),
    HUMAN("human", "Human", 30, null),
    ORC("orc", "Orc", 30, null),
    TIEFLING("tiefling", "Tiefling", 30, "Fiendish Legacy");

    private final String code;
    private final String title;
    private final int speedFt;
    private final String optionName;

    Species(String code, String title, int speedFt, String optionName) {
        this.code = code;
        this.title = title;
        this.speedFt = speedFt;
        this.optionName = optionName;
    }

    @Override
    public String code() {
        return code;
    }

    /** Its name in the SRD. */
    public String title() {
        return title;
    }

    /** The Speed of the species, before what an option adds. */
    public int speedFt() {
        return speedFt;
    }

    /** What the SRD calls the choice among its options; empty for a species with nothing to choose. */
    public Optional<String> optionName() {
        return Optional.ofNullable(optionName);
    }

    /** Its options, in the order of the SRD; none for a species with nothing to choose. */
    public List<SpeciesOption> options() {
        return Arrays.stream(SpeciesOption.values()).filter(option -> option.species() == this).toList();
    }

    public static Optional<Species> bySlug(String slug) {
        return Arrays.stream(values()).filter(species -> species.code.equals(slug)).findFirst();
    }
}
