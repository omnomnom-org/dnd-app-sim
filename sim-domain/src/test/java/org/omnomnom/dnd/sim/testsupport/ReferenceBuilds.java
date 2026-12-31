package org.omnomnom.dnd.sim.testsupport;

import java.util.List;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;

/**
 * One sensible build a class, the heroes the scenario libraries are measured with: 15 in the attack or casting score;
 * the fighter a greatsword, the barbarian a greataxe, the rogue a rapier, the ranger a longbow, the paladin a longsword
 * and a shield; the casters as packaged. They name no armor: each wears what the rule gives its class, scores and
 * level. The role is the party slot the build takes when it is measured in a reference party.
 *
 * <p>The repository has no default build of a class; these twelve stand in for it wherever a library is measured
 * (the bands of {@code ScenarioBandsTest}, the tables of docs/scenarios.md). Changing one changes what those bands
 * are measured with: do it on purpose and say so.
 */
public final class ReferenceBuilds {

    /** A class build and the party slot it takes. */
    public record Build(String name, Genome genome, Role role) {}

    public static final List<Build> ALL = List.of(
            martial("fighter", BuildClass.FIGHTER, List.of(0, 2, 1, 5, 3, 4), "Greatsword", false, true, FightingStyle.GREAT_WEAPON, Role.TANK),
            martial("barbarian", BuildClass.BARBARIAN, List.of(0, 2, 1, 5, 3, 4), "Greataxe", false, true, null, Role.TANK),
            martial("rogue", BuildClass.ROGUE, List.of(5, 0, 1, 3, 2, 4), "Rapier", false, false, null, Role.BURST),
            martial("ranger", BuildClass.RANGER, List.of(3, 0, 1, 4, 2, 5), "Longbow", false, true, FightingStyle.ARCHERY, Role.SUSTAINED_DPS),
            martial("paladin", BuildClass.PALADIN, List.of(0, 4, 2, 5, 3, 1), "Longsword", true, false, FightingStyle.DEFENSE, Role.TANK),
            martial("monk", BuildClass.MONK, List.of(3, 0, 2, 4, 1, 5), "Shortsword", false, false, null, Role.BURST),
            caster("wizard", BuildClass.WIZARD, List.of(5, 2, 1, 0, 3, 4), Role.CONTROLLER),
            caster("cleric", BuildClass.CLERIC, List.of(2, 3, 1, 5, 0, 4), Role.HEALER),
            caster("bard", BuildClass.BARD, List.of(5, 1, 2, 4, 3, 0), Role.BUFFER),
            caster("sorcerer", BuildClass.SORCERER, List.of(5, 2, 1, 4, 3, 0), Role.CONTROLLER),
            caster("warlock", BuildClass.WARLOCK, List.of(5, 2, 1, 4, 3, 0), Role.SUSTAINED_DPS),
            caster("druid", BuildClass.DRUID, List.of(5, 2, 1, 3, 0, 4), Role.HEALER));

    private ReferenceBuilds() {}

    private static Build martial(String name, BuildClass c, List<Integer> assignment, String weapon, boolean shield, boolean twoHanded,
            FightingStyle style, Role role) {
        return new Build(name, new Genome(c, assignment, weapon, null, shield, twoHanded, style), role);
    }

    /** A caster is built from its class's package: its gear genes are not looked at. */
    private static Build caster(String name, BuildClass c, List<Integer> assignment, Role role) {
        return new Build(name, new Genome(c, assignment, "Shortsword", null, false, false, null), role);
    }
}
