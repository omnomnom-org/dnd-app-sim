package org.omnomnom.dnd.sim.domain.content.feature;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.TurnResources;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Frenzy: "If you use Reckless Attack while your Rage is active, you deal extra damage to the first target you hit on your turn
 * with a Strength-based attack."
 */
class FrenzyTest {

    private static final int BLOW = 10;
    private static final int RAGE = 3;
    private static final String BARBARIAN = "barbarian";

    private static final AttackProfile AXE = attack("Axe", AttackKind.MELEE, DamageType.SLASHING, Ability.STR, AttackProfile.Hold.IN_HAND);
    private static final AttackProfile JAVELIN = attack("Javelin", AttackKind.RANGED, DamageType.PIERCING, Ability.STR, AttackProfile.Hold.THROWN);
    private static final AttackProfile DAGGER = attack("Dagger", AttackKind.MELEE, DamageType.PIERCING, Ability.DEX, AttackProfile.Hold.IN_HAND);
    private static final Combatant OGRE = creature("ogre", Side.ENEMY, 6);

    private static AttackProfile attack(String name, AttackKind kind, DamageType type, Ability ability, AttackProfile.Hold hold) {
        return AttackProfile.builder(name, kind, 40, Dice.of(0, 1, BLOW), type).reachFt(5).rangeFt(30).wielding(ability, hold).build();
    }

    private static Combatant creature(String id, Side side, int x) {
        return new Combatant(spec(id, side, x).build());
    }

    private static CombatantSpec.Builder spec(String id, Side side, int x) {
        return CombatantSpec.builder(id, id, side, 9, AbilityScores.allTens(), 10, 1000).position(new Cell(x, 5)).attacks(List.of(AXE));
    }

    private static Combatant barbarian(int rages) {
        List<FeatureFactory> features = List.of(() -> new RageFeature(RAGE, false), RecklessAttackFeature::new, () -> new FrenzyFeature(RAGE));
        return new Combatant(spec(BARBARIAN, Side.PARTY, 5).features(features).extraAttacks(1)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, rages))).build());
    }

    private static <F extends Feature> F featureOf(Combatant barbarian, Class<F> kind) {
        return barbarian.features().stream().filter(kind::isInstance).map(kind::cast).findFirst().orElseThrow();
    }

    /** What Frenzy adds to a hit of a barbarian that rages and has attacked recklessly this turn, or not. */
    private static List<String> added(boolean rages, boolean recklessly, AttackProfile weapon, TurnResources turn, boolean reaction) {
        Combatant barbarian = barbarian(1);
        if (rages) {
            featureOf(barbarian, RageFeature.class).startAsBonusAction(barbarian);
        }
        if (recklessly) {
            featureOf(barbarian, RecklessAttackFeature.class).outgoingAttack(barbarian, OGRE, AXE);
        }
        return featureOf(barbarian, FrenzyFeature.class)
                .onHit(new OnHitContext(barbarian, OGRE, weapon, false, Advantage.NORMAL, false, reaction, turn)).stream()
                .map(extra -> extra.damage().count() + "d" + extra.damage().sides() + "+" + extra.damage().bonus() + " " + extra.type()).toList();
    }

    /** As many six-sided dice as the Rage Damage bonus, "the same type as the weapon". */
    @Test
    void itAddsADieForEachPointOfTheRageBonusOfTheWeaponsType() {
        assertThat(added(true, true, AXE, CombatantTestAccess.freshTurn(), false)).containsExactly("3d6+0 SLASHING");
        assertThat(added(true, true, JAVELIN, CombatantTestAccess.freshTurn(), false)).containsExactly("3d6+0 PIERCING");
    }

    @ParameterizedTest(name = "Rage {0}, reckless {1}")
    @CsvSource({"false, true", "true, false", "false, false"})
    void itAsksForARageAndARecklessAttack(boolean rages, boolean recklessly) {
        assertThat(added(rages, recklessly, AXE, CombatantTestAccess.freshTurn(), false)).isEmpty();
    }

    @Test
    void itIsForStrengthAndForTheBarbariansOwnTurn() {
        assertThat(added(true, true, DAGGER, CombatantTestAccess.freshTurn(), false)).as("with Dexterity").isEmpty();
        assertThat(added(true, true, AXE, CombatantTestAccess.freshTurn(), true)).as("as a Reaction").isEmpty();
        assertThat(added(true, true, AXE, null, false)).as("on somebody else's turn").isEmpty();
    }

    // ---- in a fight ----------------------------------------------------------------------------

    /**
     * Two hits a turn: the first of each has the dice and the second has not. The ogre that walks away from the barbarian on its own
     * turn is struck as it goes, still recklessly and in the Rage, and that hit has none either.
     */
    @Test
    void inAFightItComesOnceOnEachTurnOfItsOwnAndWithNoOpportunityAttack() {
        Combatant barbarian = barbarian(1);
        Combatant stays = creature("stays", Side.ENEMY, 4);
        Combatant goes = creature("goes", Side.ENEMY, 6);
        List<Integer> blows = new ArrayList<>();
        List<Integer> strikes = new ArrayList<>();

        fight(barbarian, stays, goes).events().forEach(event -> {
            if (event instanceof CombatEvent.Attack a && a.attacker().equals(BARBARIAN)) {
                blows.add(a.damage());
            } else if (event instanceof CombatEvent.Opportunity o && o.attacker().equals(BARBARIAN)) {
                strikes.add(o.damage());
            }
        });

        assertThat(blows).hasSize(4);
        assertThat(List.of(blows.get(0), blows.get(2))).as("the first of each turn").allSatisfy(dealt -> assertThat(dealt).isGreaterThanOrEqualTo(BLOW + RAGE + 3));
        assertThat(List.of(blows.get(1), blows.get(3))).as("the second").containsOnly(BLOW + RAGE);
        assertThat(strikes).containsExactly(BLOW + RAGE);
    }

    /** Two rounds: the barbarian rages and strikes one of the two twice; the other walks away in the first. */
    private static EventLog fight(Combatant barbarian, Combatant stays, Combatant goes) {
        EventLog log = new EventLog();
        TurnPolicy strikesTwice = api -> {
            api.startLastingFeature();
            api.attack(stays, AXE);
            api.attack(stays, AXE);
        };
        TurnPolicy walksOff = api -> {
            if (api.self().position().x() == 6) {
                api.move(new Route(List.of(new Cell(6, 5), new Cell(7, 5), new Cell(8, 5))));
            }
        };
        Encounter fight = Encounter.builder(Grid.open(20, 12), List.of(barbarian, stays, goes), new LabeledRandom(7))
                .policyFor(c -> c == barbarian ? strikesTwice : c == goes ? walksOff : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        fight.runRound();
        return log;
    }
}
