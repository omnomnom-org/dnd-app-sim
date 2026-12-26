package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** Empowered Strikes. The seed: "it can deal your choice of Force damage or its normal damage type", and it deals whichever does more. */
class ChoiceOfDamageTest {

    private static final int DAMAGE = 10;
    private static final AttackProfile PLAIN = strike(null);
    private static final AttackProfile EMPOWERED = strike(DamageType.FORCE);

    /** A blow of 10 that hits but on a 1. */
    private static AttackProfile strike(DamageType orElse) {
        return new AttackProfile("Unarmed Strike", AttackKind.MELEE, 5, null, null, 100, Dice.of(0, 1, DAMAGE), DamageType.BLUDGEONING, List.of(), null,
                true, List.of(), null, List.of(), new AttackProfile.Wielding(Ability.DEX, AttackProfile.Hold.IN_HAND, orElse), null);
    }

    private static Combatant foe(Map<DamageType, DamageResponse> responses, List<FeatureFactory> features) {
        return new Combatant(Skirmish.spec("foe", Side.ENEMY, 100, at(6, 5)).damageResponses(responses).features(features).build());
    }

    private static int taken(AttackProfile weapon, Combatant foe) {
        Combatant monk = new Combatant(Skirmish.spec("monk", Side.PARTY, 50, at(5, 5)).attacks(List.of(weapon)).build());
        Skirmish skirmish = Skirmish.on(Grid.open(12, 12), monk, foe);
        skirmish.turnOf(monk, 30).attack(foe, weapon);
        CombatEvent.Attack made = skirmish.of(CombatEvent.Attack.class).getFirst();
        assertThat(List.of(made.hit(), made.crit())).containsExactly(true, false);
        return made.taken();
    }

    /** What comes through to a target that answers to Bludgeoning and Force like that, of the plain blow and of the empowered one. */
    @ParameterizedTest
    @CsvSource({"NORMAL, NORMAL, 10, 10", "RESISTANT, NORMAL, 5, 10", "IMMUNE, NORMAL, 0, 10", "VULNERABLE, NORMAL, 20, 20", "NORMAL, VULNERABLE, 10, 20",
            "NORMAL, RESISTANT, 10, 10", "RESISTANT, IMMUNE, 5, 5", "RESISTANT, RESISTANT, 5, 5", "IMMUNE, RESISTANT, 0, 5"})
    void itDealsWhicheverDoesMore(DamageResponse bludgeoning, DamageResponse force, int plain, int empowered) {
        Map<DamageType, DamageResponse> responses = Map.of(DamageType.BLUDGEONING, bludgeoning, DamageType.FORCE, force);
        assertThat(taken(PLAIN, foe(responses, List.of()))).isEqualTo(plain);
        assertThat(taken(EMPOWERED, foe(responses, List.of()))).isEqualTo(empowered);
    }

    /** The policy counts nothing for damage that cannot hurt the target, and goes by the same choice. */
    @Test
    void theEstimateGoesByTheSameChoice() {
        Combatant immune = foe(Map.of(DamageType.BLUDGEONING, DamageResponse.IMMUNE), List.of());
        assertThat(PLAIN.averageDamageTo(immune)).isZero();
        assertThat(EMPOWERED.averageDamageTo(immune)).isEqualTo(DAMAGE);
        Combatant immuneToBoth = foe(Map.of(DamageType.BLUDGEONING, DamageResponse.IMMUNE, DamageType.FORCE, DamageResponse.IMMUNE), List.of());
        assertThat(EMPOWERED.averageDamageTo(immuneToBoth)).isZero();
    }

    /** What the target would regain as Hit Points is worse than what it is immune to. */
    @Test
    void itIsNotFedWhatTheTargetAbsorbs() {
        Feature absorbs = new Feature() {
            @Override
            public String id() {
                return "absorbs";
            }

            @Override
            public boolean absorbs(DamageType type) {
                return type == DamageType.FORCE;
            }
        };
        Combatant golem = foe(Map.of(DamageType.BLUDGEONING, DamageResponse.IMMUNE), List.of(() -> absorbs));
        assertThat(EMPOWERED.typeAgainst(golem)).isEqualTo(DamageType.BLUDGEONING);
    }
}
