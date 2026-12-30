package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Hypnotic Pattern is aimed at the point where it does the most, whether or not a friend is in the way. It reaches 15 ft from that point,
 * and an ogre is worth the more the harder it strikes. The ogres never make the save and nobody but the mage does anything.
 */
class PatternPointPolicyTest {

    private static final int AC = 13;
    private static final int NEVER = -1000;
    private static final Grid FIELD = Grid.open(40, 16);

    private static CombatantSpec.Builder spec(String id, Side side, int x, int y, AttackProfile... attacks) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, 200).position(new Cell(x, y)).attacks(List.of(attacks))
                .saveBonuses(Map.of(Ability.WIS, NEVER));
    }

    private static AttackProfile sword(int damage) {
        return SureBlow.usual(AC, "Sword", AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static Combatant ogre(String id, int x, int y, int damage) {
        return new Combatant(spec(id, Side.ENEMY, x, y, sword(damage)).build());
    }

    private static Combatant mage() {
        return new Combatant(spec("mage", Side.PARTY, 2, 8).spellcasting(new SpellcastingSpec(Ability.INT,
                List.of(new SpellcastingSpec.Slot(3, 2)), List.of(), List.of(SpellCatalog.HYPNOTIC_PATTERN), false)).build());
    }

    /** The mage's turn: how many the spell caught, which must be the only one it cast. */
    private static int caught(Combatant... others) {
        Combatant mage = mage();
        List<Combatant> all = new ArrayList<>(List.of(mage));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter.builder(FIELD, all, new LabeledRandom(7)).policyFor(c -> c == mage ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE)
                .sink(log).build().runRound();
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        return log.of(CombatEvent.SpellCast.class).getFirst().targets();
    }

    private static boolean isHeld(Combatant c) {
        return !Conditions.canAct(c);
    }

    /** Two ogres 30 ft apart are both in it from the point halfway between them, and at 35 ft no point holds both. */
    @ParameterizedTest
    @CsvSource({"22, 2", "23, 1"})
    void itGoesOffBetweenTwo(int x, int targets) {
        assertThat(caught(ogre("near", 16, 8, 30), ogre("far", x, 8, 30))).isEqualTo(targets);
    }

    @ParameterizedTest
    @CsvSource({"40, false", "70, true"})
    void itTakesTheTwoOrTheOneThatIsWorthMoreThanBoth(int damage, boolean theOne) {
        Combatant lone = ogre("lone", 16, 2, damage);
        Combatant first = ogre("first", 16, 14, 30);
        Combatant second = ogre("second", 17, 14, 30);

        assertThat(caught(lone, first, second)).isEqualTo(theOne ? 1 : 2);

        assertThat(List.of(isHeld(lone), isHeld(first), isHeld(second))).containsExactly(theOne, !theOne, !theOne);
    }

    /**
     * The points that hold both ogres lie on a line across the gap between them, and the fighter stands beyond one end of it or the other,
     * too far from either ogre to be caught by a spell aimed at it.
     */
    @ParameterizedTest
    @ValueSource(ints = {2, 14})
    void ofTheEqualPointsItTakesOneThatSparesAFriend(int y) {
        Combatant fighter = new Combatant(spec("fighter", Side.PARTY, 19, y, sword(30)).build());

        assertThat(caught(ogre("near", 16, 8, 30), ogre("far", 22, 8, 30), fighter)).isEqualTo(2);

        assertThat(isHeld(fighter)).isFalse();
    }
}
