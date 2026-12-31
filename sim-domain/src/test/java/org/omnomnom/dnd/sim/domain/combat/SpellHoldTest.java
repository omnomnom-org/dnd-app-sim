package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The hold of a spell: it is nobody's grip, so it goes its own way where a grip would break or be kept off. */
class SpellHoldTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final String CASTER = "caster";
    private static final String PREY = "prey";
    private static final String VINES = "Vines";
    private static final String BITE = "Bite";
    private static final int EASY = 2;
    /** Strength -5 and Dexterity +10, so which of the two a check is made with shows. */
    private static final AbilityScores NIMBLE_WEAKLING = AbilityScores.of(1, 30, 10, 10, 10, 10);

    private final Combatant caster = Skirmish.hero(CASTER, 40, at(5, 5));

    private static int firstCheck() {
        return Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream(PREY + ":escape"));
    }

    private static Combatant prey(Condition... immuneTo) {
        return new Combatant(CombatantSpec.builder(PREY, PREY, Side.ENEMY, 5, NIMBLE_WEAKLING, 1, 40)
                .conditionImmunities(Set.of(immuneTo)).position(at(6, 5)).build());
    }

    private static EffectSpec vines(int escapeDc) {
        return EffectSpec.of(CASTER, VINES, Ending.OPEN, Condition.RESTRAINED)
                .limiting(Limits.NONE.withHold(Limits.Hold.ofSpell(escapeDc)))
                .heldBy(CASTER);
    }

    private static EffectSpec bite(int escapeDc) {
        return EffectSpec.of("worm", BITE, Ending.OPEN, Condition.GRAPPLED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(escapeDc, false, 10, 1, null)));
    }

    @Test
    void aSpellsHoldIsEscapedByStrengthAlone() {
        for (int aboveStrength : new int[] {0, 1}) {
            Combatant held = prey();
            Skirmish fight = Skirmish.on(OPEN, caster, held);
            fight.effects().apply(held, vines(firstCheck() - 5 + aboveStrength));

            assertThat(fight.turnOf(held, 0).escape()).as("%s above the check", aboveStrength).isEqualTo(aboveStrength == 0);

            assertThat(held.isHeld()).isEqualTo(aboveStrength != 0);
        }
    }

    @Test
    void aSpellsHoldAmongSeveralMakesTheOneCheckOneOfStrengthAgainstTheHardest() {
        for (int aboveStrength : new int[] {0, 1}) {
            Combatant held = prey();
            Combatant worm = Skirmish.foe("worm", at(7, 5));
            Skirmish fight = Skirmish.on(OPEN, caster, held, worm);
            fight.effects().apply(held, bite(EASY - 10));
            fight.effects().apply(held, vines(firstCheck() - 5 + aboveStrength));

            assertThat(fight.turnOf(held, 0).escape()).isEqualTo(aboveStrength == 0);

            assertThat(held.effects().holds()).hasSize(aboveStrength == 0 ? 0 : 2);
        }
    }

    @Test
    void aSpellsHoldLastsHoweverFarOffItsCasterWalksAndThroughADropOfItsBearer() {
        Combatant held = prey();
        Skirmish fight = Skirmish.on(OPEN, caster, held);
        fight.effects().apply(held, vines(EASY));
        caster.setConcentratingOn(VINES);

        assertThat(fight.resolvers().movement().teleport(caster, at(26, 5), 200)).isTrue();
        assertThat(fight.turnOf(caster, 30).move(route(at(26, 5), at(27, 5)))).isEqualTo(MoveOutcome.ARRIVED);
        fight.applier().deal(caster, held, Damage.of(DamageType.FORCE, 40));

        assertThat(held.isHeld()).isTrue();
        assertThat(held.hasCondition(Condition.RESTRAINED)).isTrue();
    }

    @Test
    void aSpellsHoldEndsWithTheConcentrationThatACasterWhoCannotActLoses() {
        Combatant held = prey();
        Skirmish fight = Skirmish.on(OPEN, caster, held);
        fight.effects().apply(held, vines(EASY));
        caster.setConcentratingOn(VINES);

        fight.effects().apply(caster, EffectSpec.of("worm", "Daze", Ending.OPEN, Condition.STUNNED));
        assertThat(held.isHeld()).as("stunned, and the concentration not yet lost").isTrue();

        fight.resolvers().concentration().afterItCannotAct(caster);
        assertThat(held.isHeld()).isFalse();
    }

    @Test
    void immunityToBeingRestrainedKeepsASpellsHoldOffAndImmunityToBeingGrappledDoesNot() {
        Combatant slippery = prey(Condition.GRAPPLED);
        Skirmish.on(OPEN, caster, slippery).effects().apply(slippery, vines(EASY));
        assertThat(slippery.isHeld()).isTrue();
        assertThat(slippery.hasCondition(Condition.RESTRAINED)).isTrue();

        Combatant unbound = prey(Condition.RESTRAINED);
        Skirmish.on(OPEN, caster, unbound).effects().apply(unbound,
                vines(EASY).limiting(Limits.NONE.withHold(Limits.Hold.ofSpell(EASY))
                        .withOngoing(new Limits.Ongoing(Dice.of(1, 6), DamageType.PIERCING, null))));
        assertThat(unbound.effects().active()).isEmpty();
    }
}
