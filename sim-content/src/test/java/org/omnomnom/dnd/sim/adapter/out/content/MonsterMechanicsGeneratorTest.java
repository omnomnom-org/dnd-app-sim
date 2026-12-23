package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** How the generator reads what an attack does beyond its damage. (The whole output is covered by the file test.) */
class MonsterMechanicsGeneratorTest {

    @Test
    void anAttackThatOnlyDealsDamageHasNoLabels() {
        assertThat(MonsterMechanicsGenerator.riderLabels("Melee Attack Roll: +7, reach 5 ft. Hit: 13 (2d8 + 4) Slashing damage."))
                .hasValueSatisfying(labels -> assertThat(labels).isEmpty());
        assertThat(MonsterMechanicsGenerator.riderLabels(
                        "Ranged Attack Roll: +9, range 150/600 ft. Hit: 17 (2d10 + 6) Piercing damage plus 7 (2d6) Cold damage."))
                .hasValueSatisfying(labels -> assertThat(labels).isEmpty());
        assertThat(MonsterMechanicsGenerator.riderLabels("Melee Attack Roll: +1, reach 5 ft. Hit: 1 (1d4 \u2212 1) Piercing damage."))
                .hasValueSatisfying(labels -> assertThat(labels).isEmpty());
    }

    @Test
    void conditionsAHitImposesAreLabelled() {
        assertThat(MonsterMechanicsGenerator.riderLabels("Melee Attack Roll: +10, reach 15 ft. Hit: 25 (4d8 + 7) Bludgeoning damage. "
                        + "If the target is a Huge or smaller creature, it has the Prone condition."))
                .hasValueSatisfying(labels -> assertThat(labels).containsExactly("prone"));
        assertThat(MonsterMechanicsGenerator.riderLabels("Melee Attack Roll: +10, reach 10 ft. Hit: 33 (4d12 + 7) Piercing damage. "
                        + "If the target is a Large or smaller creature, it has the Grappled condition (escape DC 17). "
                        + "While Grappled, the target has the Restrained condition and can't be targeted by the tyrannosaurus's Tail."))
                .hasValueSatisfying(labels -> assertThat(labels).containsExactly("grappled", "restrained"));
    }

    @Test
    void damageDealtOnlyUnderAConditionIsLabelled() {
        assertThat(MonsterMechanicsGenerator.riderLabels("Melee Attack Roll: +4, reach 5 ft. Hit: 5 (1d6 + 2) Slashing damage, "
                        + "plus 2 (1d4) Slashing damage if the attack roll had Advantage."))
                .hasValueSatisfying(labels -> assertThat(labels).containsExactly("extra-damage"));
    }

    @Test
    void aConditionOnTheAttackRollIsLabelled() {
        assertThat(MonsterMechanicsGenerator.riderLabels("Melee or Ranged Attack Roll: +4 (with Advantage if the target is Grappled by "
                        + "the bugbear), reach 10 ft. or range 20/60 ft. Hit: 9 (3d4 + 2) Bludgeoning damage."))
                .hasValueSatisfying(labels -> assertThat(labels).containsExactly("conditional-advantage"));
    }

    @Test
    void anEffectWithNoKnownWordIsStillLabelled() {
        assertThat(MonsterMechanicsGenerator.riderLabels("Melee Attack Roll: +7, reach 5 ft. Hit: 14 (2d8 + 5) Piercing damage, and the "
                        + "target has Disadvantage on the next attack roll it makes before the end of its next turn."))
                .hasValueSatisfying(labels -> assertThat(labels).containsExactly("other"));
    }

    @Test
    void textThatIsNotAnAttackIsNotRead() {
        assertThat(MonsterMechanicsGenerator.riderLabels("Dexterity Saving Throw: DC 21, each creature in a 60-foot Cone.")).isEmpty();
    }
}
