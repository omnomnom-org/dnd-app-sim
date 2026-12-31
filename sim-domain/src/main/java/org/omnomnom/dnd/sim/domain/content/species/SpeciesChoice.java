package org.omnomnom.dnd.sim.domain.content.species;

import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * The species a person named for a hero.
 *
 * @param option the one picked of its options; null for a species with nothing to choose
 * @param cantrip what a high elf has of the cantrips; nothing comes of it for anybody else
 */
public record SpeciesChoice(Species species, SpeciesOption option, SpellEntry cantrip) {

    /**
     * The cantrip the SRD gives a high elf that replaces none: "You know the Prestidigitation cantrip." Nothing in a fight comes
     * of it.
     */
    public static final SpellEntry PRESTIDIGITATION = new SpellEntry("prestidigitation", "Prestidigitation", 0, Set.of("wizard"),
            SpellGrade.NO_EFFECT, "Does nothing in a fight.");

    /** The Speed that most species have, and that a hero without one is built with. */
    private static final int STANDARD_SPEED_FT = 30;
    /** The Speed of a wood elf, five feet over that of the other elves. */
    private static final int WOOD_ELF_SPEED_FT = 35;

    public SpeciesChoice {
        Objects.requireNonNull(species);
        Objects.requireNonNull(cantrip);
        boolean fits = option == null ? species.options().isEmpty() : option.species() == species;
        if (!fits) {
            throw new IllegalArgumentException("not an option of " + species.code() + ": " + option);
        }
    }

    /** The choice of somebody who named no cantrip. */
    public SpeciesChoice(Species species, SpeciesOption option) {
        this(species, option, PRESTIDIGITATION);
    }

    /**
     * The same choice with the cantrip that a high elf has in place of Prestidigitation: of the Wizard spell list, which the
     * caller has seen to.
     */
    public SpeciesChoice withCantrip(SpellEntry chosen) {
        return new SpeciesChoice(species, option, chosen.slug().equals(PRESTIDIGITATION.slug()) ? PRESTIDIGITATION : chosen);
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
