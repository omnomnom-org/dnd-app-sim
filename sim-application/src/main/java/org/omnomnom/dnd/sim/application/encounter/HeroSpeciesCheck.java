package org.omnomnom.dnd.sim.application.encounter;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;

/**
 * Turns the species a person named for a hero into that of the domain, and says what is wrong with it. It refuses nothing
 * itself: {@link HeroFeatCheck} does, together with everything else that is wrong with the party.
 */
final class HeroSpeciesCheck {

    private static final String UNKNOWN = "unknown-species";
    private static final String MISSING = "species-option-missing";
    private static final String NO_SUCH_OPTION = "species-option-unknown";
    private static final String NO_SUCH_CANTRIP = "species-cantrip";
    private static final String OPTION = ".species.option";
    private static final String CANTRIP = ".species.cantrip";
    private static final String WIZARD = "wizard";

    private HeroSpeciesCheck() {}

    /**
     * What can be read of the species of a hero.
     *
     * @param sound the choice as far as the rules of feats and items can ask it; null if none was named, if nobody knows
     *     the species, or if one with options was named without a sound one
     * @param faults what is wrong with it; empty for one that can be played, and for none
     */
    record Read(SpeciesChoice sound, List<FieldError> faults) {

        private static final Read NOTHING = new Read(null, List.of());

        private static Read refused(SpeciesChoice sound, String code, String field, String text) {
            return new Read(sound, List.of(new FieldError(field, text, code)));
        }
    }

    /**
     * @param scope the request path of the party member
     */
    static Read read(PartyMemberSpec.Hero hero, String scope) {
        PartyMemberSpec.SpeciesPick pick = hero.species();
        if (pick == null) {
            return Read.NOTHING;
        }
        Optional<Species> species = Species.bySlug(pick.species());
        if (species.isEmpty()) {
            return Read.refused(null, UNKNOWN, scope + ".species.species", "there is no species \"" + pick.species()
                    + "\" here; it is one of " + Arrays.stream(Species.values()).map(Species::code).collect(Collectors.joining(", ")));
        }
        return of(species.get(), pick.option(), scope);
    }

    private static Read of(Species species, String option, String scope) {
        List<String> options = species.options().stream().map(SpeciesOption::code).toList();
        String who = article(species.code());
        if (options.isEmpty()) {
            SpeciesChoice plain = new SpeciesChoice(species, null);
            return option == null
                    ? new Read(plain, List.of())
                    : Read.refused(plain, NO_SUCH_OPTION, scope + OPTION, who + " has nothing to choose: leave option out");
        }
        if (option == null) {
            return Read.refused(null, MISSING, scope + OPTION,
                    who + " has " + choiceOf(species) + ": name " + either(options));
        }
        return SpeciesOption.bySlug(option)
                .filter(known -> known.species() == species)
                .map(known -> new Read(new SpeciesChoice(species, known), List.of()))
                .orElseGet(() -> Read.refused(null, NO_SUCH_OPTION, scope + OPTION,
                        who + " has no option \"" + option + "\"; name " + either(options)));
    }

    /** The choice of a hero as the domain holds it; null for a hero whose species is not named, or cannot be read. */
    static SpeciesChoice choiceOf(PartyMemberSpec.Hero hero) {
        return read(hero, "").sound();
    }

    /**
     * The choice of a hero with the cantrip it names, as far as that is a cantrip it may name; null as for {@link #choiceOf}.
     *
     * @param spells the spell of the reference data with an id, if there is one
     */
    static SpeciesChoice chosen(PartyMemberSpec.Hero hero, Function<String, Optional<SpellEntry>> spells) {
        SpeciesChoice choice = choiceOf(hero);
        if (choice == null || hero.species().cantrip() == null) {
            return choice;
        }
        return wizardCantrip(hero.species().cantrip(), spells).map(choice::withCantrip).orElse(choice);
    }

    /**
     * What is wrong with the cantrip that was named. Nothing is said of one beside a species that cannot be read.
     *
     * @param scope the request path of the party member
     */
    static List<FieldError> cantripFaults(PartyMemberSpec.Hero hero, String scope, Function<String, Optional<SpellEntry>> spells) {
        SpeciesChoice choice = choiceOf(hero);
        if (choice == null || hero.species().cantrip() == null) {
            return List.of();
        }
        String named = hero.species().cantrip();
        if (choice.option() != SpeciesOption.HIGH_ELF) {
            return List.of(new FieldError(scope + CANTRIP, "only a high elf chooses a cantrip", NO_SUCH_CANTRIP));
        }
        return wizardCantrip(named, spells).isPresent()
                ? List.of()
                : List.of(new FieldError(scope + CANTRIP, "'" + named + "' is no wizard cantrip", NO_SUCH_CANTRIP));
    }

    private static Optional<SpellEntry> wizardCantrip(String slug, Function<String, Optional<SpellEntry>> spells) {
        return spells.apply(slug).filter(spell -> spell.level() == 0 && spell.classes().contains(WIZARD));
    }

    /**
     * The species as the rules of items ask it. A name that nobody knows may be that of a dwarf misspelt, so nothing that a
     * dwarf may do is refused on top of it.
     */
    static SpeciesChoice forItems(PartyMemberSpec.Hero hero) {
        return isUnknown(hero) ? new SpeciesChoice(Species.DWARF, null) : choiceOf(hero);
    }

    /** Whether a species was named that nobody knows. */
    static boolean isUnknown(PartyMemberSpec.Hero hero) {
        return hero.species() != null && Species.bySlug(hero.species().species()).isEmpty();
    }

    /** What the SRD's name of the choice among the options of a species is called in a sentence. */
    private static String choiceOf(Species species) {
        return switch (species) {
            case DRAGONBORN -> "an ancestry";
            case ELF, GNOME -> "a lineage";
            case GOLIATH -> "a giant ancestry";
            case TIEFLING -> "a legacy";
            case DWARF, HALFLING, HUMAN, ORC -> throw new IllegalArgumentException("nothing to choose: " + species.code());
        };
    }

    private static String article(String noun) {
        return ("aeiou".indexOf(noun.charAt(0)) < 0 ? "a " : "an ") + noun;
    }

    /** "a, b or c". */
    private static String either(List<String> codes) {
        return String.join(", ", codes.subList(0, codes.size() - 1)) + " or " + codes.getLast();
    }
}
