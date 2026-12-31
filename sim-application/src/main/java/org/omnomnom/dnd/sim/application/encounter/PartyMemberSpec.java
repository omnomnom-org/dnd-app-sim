package org.omnomnom.dnd.sim.application.encounter;

import java.util.List;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** One member of the party in an encounter request. */
public sealed interface PartyMemberSpec {

    /** The caller-chosen id, or null for the default. */
    String id();

    /** A build compiled from a (partial) genome, at the request's level; a field left out is drawn from the seed. */
    record Build(String id, GenomeInput genome) implements PartyMemberSpec {}

    /**
     * A hero somebody put together: a build that names its level. A field left out is filled from the build of its role,
     * else from the standard build of its class; what is named is played as named or refused.
     *
     * @param name the name shown in the answer, or null for the default
     * @param role the role whose build fills the fields left out, or null
     * @param abilityScores the six scores of a sheet, played as they are, or null for the scores of the rules
     * @param spells the spells chosen, class by class; empty for the standard ones
     * @param background the background named, or null
     * @param feats the feats named; empty for none
     * @param baseScores the scores the hero was created with, in the place of the array of its build, or null
     * @param items the magic items named; empty for none
     * @param species the species named, or null
     */
    record Hero(String id, String name, int level, Role role, AbilityScores abilityScores, GenomeInput genome,
            List<SpellsChoice> spells, BackgroundPick background, List<FeatPick> feats, AbilityScores baseScores,
            List<ItemPick> items, SpeciesPick species)
            implements PartyMemberSpec {

        public Hero {
            spells = spells == null ? List.of() : List.copyOf(spells);
            feats = feats == null ? List.of() : List.copyOf(feats);
            items = items == null ? List.of() : List.copyOf(items);
        }

        /** A hero who names no species. */
        public Hero(String id, String name, int level, Role role, AbilityScores abilityScores, GenomeInput genome,
                List<SpellsChoice> spells, BackgroundPick background, List<FeatPick> feats, AbilityScores baseScores,
                List<ItemPick> items) {
            this(id, name, level, role, abilityScores, genome, spells, background, feats, baseScores, items, null);
        }

        /** A hero who names no background and no feats. */
        public Hero(String id, String name, int level, Role role, AbilityScores abilityScores, GenomeInput genome,
                List<SpellsChoice> spells) {
            this(id, name, level, role, abilityScores, genome, spells, null, List.of(), null, List.of());
        }

        /** A hero who casts the standard spells and names no background and no feats. */
        public Hero(String id, String name, int level, Role role, AbilityScores abilityScores, GenomeInput genome) {
            this(id, name, level, role, abilityScores, genome, List.of());
        }

        /** Whether a species was named. */
        boolean namesSpecies() {
            return species != null;
        }

        /** Whether a magic item was named. */
        boolean namesItems() {
            return !items.isEmpty();
        }

        /** Whether a background or a feat was named. */
        boolean namesFeats() {
            return background != null || !feats.isEmpty();
        }
    }

    /**
     * The background named for a hero, as it was sent: nothing of it is checked yet.
     *
     * @param raise the abilities it raises by 1 each, an ability named twice for +2; empty if none were named
     */
    record BackgroundPick(String slug, List<String> raise) {

        public BackgroundPick {
            raise = raise == null ? List.of() : List.copyOf(raise);
        }
    }

    /**
     * One feat named for a hero, as it was sent: nothing of it is checked yet, and every value but {@code feat} may be
     * null.
     *
     * @param from where the hero has it from: class, background, species or other
     * @param level the level of the class that gives it
     * @param ofClass the class that gives it
     * @param raise the abilities it raises by 1 each; empty if none were named
     */
    record FeatPick(String feat, String from, Integer level, String ofClass, List<String> raise, String swap, String list) {

        public FeatPick {
            raise = raise == null ? List.of() : List.copyOf(raise);
        }
    }

    /**
     * The species named for a hero, as it was sent: nothing of it is checked yet.
     *
     * @param option what was picked of its options, or null
     */
    record SpeciesPick(String species, String option) {}

    /**
     * One magic item named for a hero, as it was sent: nothing of it is checked yet.
     *
     * @param item the item, or one of its kinds
     * @param on which weapon a magic weapon is, or null
     * @param base the armor the item is made as, or null
     */
    record ItemPick(String item, String on, String base) {}

    /**
     * The spells chosen for one class of a hero.
     *
     * @param ofClass the class, or null for the hero's only one
     */
    record SpellsChoice(BuildClass ofClass, SpellPicks picks) {}

    /**
     * A frozen reference-party filler for a role.
     *
     * @param name the name shown in the answer, or null for the default
     * @param level the filler's level, or null for the request's
     */
    record Filler(String id, Role role, String name, Integer level) implements PartyMemberSpec {

        public Filler(String id, Role role) {
            this(id, role, null, null);
        }
    }
}
