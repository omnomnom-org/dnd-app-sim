package org.omnomnom.dnd.sim.domain.content.species;

import java.util.Objects;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * The species a person named for a hero.
 *
 * @param option the one picked of its options; null for a species with nothing to choose
 */
public record SpeciesChoice(Species species, SpeciesOption option) {

    /** The Speed that most species have, and that a hero without one is built with. */
    private static final int STANDARD_SPEED_FT = 30;
    /** The Speed of a wood elf, five feet over that of the other elves. */
    private static final int WOOD_ELF_SPEED_FT = 35;

    public SpeciesChoice {
        Objects.requireNonNull(species);
        boolean fits = option == null ? species.options().isEmpty() : option.species() == species;
        if (!fits) {
            throw new IllegalArgumentException("not an option of " + species.code() + ": " + option);
        }
    }

    /** The option that was picked, of a species that has some. */
    public SpeciesOption picked() {
        return Optional.ofNullable(option).orElseThrow(() -> new IllegalStateException("nothing to choose for " + species.code()));
    }

    /** The damage the hero has Resistance to by its species. */
    public Optional<DamageType> resistance() {
        if (species == Species.DWARF) {
            return Optional.of(DamageType.POISON);
        }
        return option == null ? Optional.empty() : option.damage();
    }

    /** The Speed of a hero with these picks, before what its armor and its class do to it. */
    public int speedFt() {
        return option == SpeciesOption.WOOD_ELF ? WOOD_ELF_SPEED_FT : species.speedFt();
    }

    /** The feet that its species adds to the Speed of a hero, beside what its armor and its class do to it. */
    public int extraSpeedFt() {
        return speedFt() - STANDARD_SPEED_FT;
    }
}
