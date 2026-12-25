package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/** What an attack is expected to deal to whom it goes at: its damage times the chance that its bonus beats the Armor Class. */
class FootingTest {

    private static final double CLOSE = 1e-12;
    private static final int BONUS = 5;
    private static final String MONSTER = "monster";
    private static final Combatant MONSTER_ITSELF = new Combatant(creature(MONSTER, Side.ENEMY, 15).build());

    private static CombatantSpec.Builder creature(String id, Side side, int armorClass) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), armorClass, 100);
    }

    private static Combatant hero(int armorClass) {
        return new Combatant(creature("hero", Side.PARTY, armorClass).build());
    }

    private static AttackProfile.Builder attackFor10(AttackKind kind) {
        return AttackProfile.builder("Attack", kind, BONUS, Dice.of(0, 1, 10), DamageType.SLASHING);
    }

    private static Footing at(boolean beset, Combatant target) {
        return new Footing(MONSTER_ITSELF, beset, true, target, false);
    }

    /**
     * Against an Armor Class of 9 more than the bonus one roll hits six times in ten, and of a shot beside an enemy, 0.36. A 20
     * always hits and a 1 never does, whatever the numbers.
     */
    @ParameterizedTest
    @CsvSource({"14, 6, 3.6", "10, 8, 6.4", "22, 2, 0.4", "7, 9.5, 9.025", "-5, 9.5, 9.025", "25, 0.5, 0.025", "60, 0.5, 0.025"})
    void anAttackIsWorthItsDamageTimesTheChanceThatItHits(int armorClass, double plain, double shotBesideAnEnemy) {
        AttackProfile blade = attackFor10(AttackKind.MELEE).build();
        AttackProfile bow = attackFor10(AttackKind.RANGED).build();
        Combatant hero = hero(armorClass);

        assertThat(at(false, hero).worth(MONSTER_ITSELF, blade)).isCloseTo(plain, within(CLOSE));
        assertThat(at(true, hero).worth(MONSTER_ITSELF, blade)).as("a blade beside an enemy").isCloseTo(plain, within(CLOSE));
        assertThat(at(false, hero).worth(MONSTER_ITSELF, bow)).isCloseTo(plain, within(CLOSE));
        assertThat(at(true, hero).worth(MONSTER_ITSELF, bow)).isCloseTo(shotBesideAnEnemy, within(CLOSE));
    }

    /** Against whom the creature holds one of two rolls has to hit: 0.84 of its damage at 9 more than the bonus. */
    @ParameterizedTest
    @CsvSource({"14, 8.4, 6", "22, 3.6, 2", "7, 9.975, 9.5"})
    void anAttackWithAdvantageOnWhomItHoldsNeedsOneRollOfTwo(int armorClass, double held, double free) {
        AttackProfile crush = attackFor10(AttackKind.MELEE).advantageWhen(AttackWhen.TARGET_HELD).build();
        Combatant hero = hero(armorClass);
        assertThat(at(false, hero).worth(MONSTER_ITSELF, crush)).isCloseTo(free, within(CLOSE));

        hold(hero, "ogre");
        assertThat(at(false, hero).worth(MONSTER_ITSELF, crush)).as("held by somebody else").isCloseTo(free, within(CLOSE));

        hold(hero, MONSTER);
        assertThat(at(false, hero).worth(MONSTER_ITSELF, crush)).isCloseTo(held, within(CLOSE));
        assertThat(at(false, hero).worth(MONSTER_ITSELF, attackFor10(AttackKind.MELEE).build())).as("an attack without that").isCloseTo(free, within(CLOSE));
    }

    /** Disadvantage and Advantage together make a plain roll, not the product of the two. */
    @Test
    void anAttackWithBothIsAPlainRoll() {
        AttackProfile lash = attackFor10(AttackKind.RANGED).advantageWhen(AttackWhen.TARGET_HELD).build();
        Combatant hero = hero(14);
        hold(hero, MONSTER);

        assertThat(at(true, hero).worth(MONSTER_ITSELF, lash)).isCloseTo(6, within(CLOSE));
        assertThat(at(false, hero).worth(MONSTER_ITSELF, lash)).isCloseTo(8.4, within(CLOSE));
    }

    /** What a target is proof against is left out before the chance is taken; and what a spell adds to its Armor Class counts. */
    @Test
    void theTargetsOwnArmorClassAndDefencesCount() {
        AttackProfile flaming = attackFor10(AttackKind.MELEE)
                .extraDamage(List.of(new ExtraDamage(Dice.of(0, 1, 20), DamageType.FIRE))).build();
        Combatant salamander = new Combatant(creature("salamander", Side.PARTY, 14)
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).build());

        assertThat(at(false, hero(14)).worth(MONSTER_ITSELF, flaming)).isCloseTo(18, within(CLOSE));
        assertThat(at(false, salamander).worth(MONSTER_ITSELF, flaming)).isCloseTo(6, within(CLOSE));
    }

    /** With nobody in mind there is no chance to take, and it is what the attack deals when it hits. */
    @Test
    void withNobodyInMindItIsWhatAHitDeals() {
        assertThat(Footing.FREE.worth(MONSTER_ITSELF, attackFor10(AttackKind.RANGED).build())).isEqualTo(10);
    }

    private static void hold(Combatant hero, String holder) {
        hero.applyEffect(EffectSpec.of(holder, "Grab", Ending.OPEN, Condition.GRAPPLED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(12, false, 10, 1, null))));
    }
}
