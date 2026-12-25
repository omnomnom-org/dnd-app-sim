package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/** What an attack in the form of a Beast counts for, by its bonus to hit; what comes of it in a fight is in {@link WildShapePolicyTest}. */
class FootingTest {

    private static final double ASSUMED_CHANCE = 0.6;
    private static final int DAMAGE = 12;

    /** The druid's spell attack is at +3. However good the Beast's bonus, a natural 1 misses, and however bad, a natural 20 hits. */
    @ParameterizedTest
    @CsvSource({"3, 0.6", "4, 0.65", "1, 0.5", "9, 0.9", "10, 0.95", "11, 0.95", "40, 0.95", "-8, 0.05", "-9, 0.05", "-40, 0.05"})
    void aBeastHitsByAFaceOfTheDieForEachPointOfItsBonusWithinWhatADieCanShow(int attackBonus, double chance) {
        Combatant druid = new Combatant(CombatantSpec.builder("druid", "Druid", Side.PARTY, 5, AbilityScores.allTens(), 14, 40)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(), false)).build());
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, attackBonus, Dice.of(0, 1, DAMAGE), DamageType.PIERCING).reachFt(5).build();
        Footing itsOwn = new Footing(druid, false, ASSUMED_CHANCE, null, false);

        assertThat(itsOwn.worth(bite)).isEqualTo(DAMAGE);
        assertThat(itsOwn.asABeast().worth(bite) * ASSUMED_CHANCE).isCloseTo(DAMAGE * chance, within(1e-9));
    }
}
