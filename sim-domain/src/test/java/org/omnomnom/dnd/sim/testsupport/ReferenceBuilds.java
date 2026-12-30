package org.omnomnom.dnd.sim.testsupport;

import java.util.List;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;

/**
 * One sensible build a class, the heroes the scenario libraries are measured with: 15 in the attack or casting score;
 * the fighter a greatsword, the barbarian a greataxe, the rogue a rapier, the ranger a longbow, the paladin a longsword
 * and a shield; the casters as packaged ({@link HeroKits#standard}). They name no armor: each wears what the rule
 * gives its class, scores and level. The role is the party slot the build takes when it is measured in a reference party.
 *
 * <p>The repository has no default build of a class; these twelve stand in for it wherever a library is measured
 * (the bands of {@code ScenarioBandsTest}, the tables of docs/scenarios.md). Changing one changes what those bands
 * are measured with: do it on purpose and say so.
 */
public final class ReferenceBuilds {

    /** A class build and the party slot it takes. */
    public record Build(String name, Genome genome, Role role) {}

    public static final List<Build> ALL = List.of(
            build("fighter", BuildClass.FIGHTER, Role.TANK),
            build("barbarian", BuildClass.BARBARIAN, Role.TANK),
            build("rogue", BuildClass.ROGUE, Role.BURST),
            build("ranger", BuildClass.RANGER, Role.SUSTAINED_DPS),
            build("paladin", BuildClass.PALADIN, Role.TANK),
            build("monk", BuildClass.MONK, Role.BURST),
            build("wizard", BuildClass.WIZARD, Role.CONTROLLER),
            build("cleric", BuildClass.CLERIC, Role.HEALER),
            build("bard", BuildClass.BARD, Role.BUFFER),
            build("sorcerer", BuildClass.SORCERER, Role.CONTROLLER),
            build("warlock", BuildClass.WARLOCK, Role.SUSTAINED_DPS),
            build("druid", BuildClass.DRUID, Role.HEALER));

    private ReferenceBuilds() {}

    private static Build build(String name, BuildClass c, Role role) {
        return new Build(name, HeroKits.standard(c), role);
    }
}
