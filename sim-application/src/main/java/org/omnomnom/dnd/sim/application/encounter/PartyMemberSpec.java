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
     */
    record Hero(String id, String name, int level, Role role, AbilityScores abilityScores, GenomeInput genome,
            List<SpellsChoice> spells) implements PartyMemberSpec {

        public Hero {
            spells = spells == null ? List.of() : List.copyOf(spells);
        }

        /** A hero who casts the standard spells. */
        public Hero(String id, String name, int level, Role role, AbilityScores abilityScores, GenomeInput genome) {
            this(id, name, level, role, abilityScores, genome, List.of());
        }
    }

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
