package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.feature.SneakAttackFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** What Steady Aim costs and does, asked of the turn itself: the engine's part, whoever plays the creature. */
class SteadyAimTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final String ROGUE = "rogue";
    private static final String OGRE = "ogre";

    private static CombatantSpec.Builder rogueSpec() {
        return Skirmish.spec(ROGUE, Side.PARTY, 40, at(2, 5)).features(List.of(SteadyAimFeature::new)).extraAttacks(1);
    }

    private static Combatant aRogue() {
        return new Combatant(rogueSpec().build());
    }

    private static Combatant anOgre() {
        return Skirmish.foe(OGRE, at(3, 5), melee("Club", 5, 3));
    }

    /** The faces of the attack rolls {@code attacker} has made, in order. */
    private static List<Integer> rolledBy(Combatant attacker, Skirmish skirmish) {
        return skirmish.of(CombatEvent.Attack.class).stream()
                .filter(a -> a.attacker().equals(attacker.id())).map(CombatEvent.Attack::d20).toList();
    }

    private static Faces faces(Combatant attacker, String weapon, Combatant target) {
        return Faces.of(attacker.id() + ":" + weapon + ":" + target.id());
    }

    /**
     * Eight turns, each with two weapons of its own: the first attack of the turn has Advantage, hit or miss, and the
     * second is a plain roll.
     */
    @Test
    void theNextAttackRollHasAdvantageAndOnlyThatOne() {
        Combatant rogue = aRogue();
        Combatant ogre = anOgre();
        Skirmish skirmish = Skirmish.on(OPEN, rogue, ogre);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            TurnApi turn = skirmish.turnOf(rogue, SPEED);
            assertThat(turn.steadyAim()).isTrue();
            assertThat(turn.attack(ogre, melee("First " + i, 5, 1))).isPresent();
            assertThat(turn.attack(ogre, melee("Second " + i, 5, 1))).isPresent();
            skirmish.effects().turnEnds(rogue);
            expected.add(faces(rogue, "First " + i, ogre).withAdvantage());
            expected.add(faces(rogue, "Second " + i, ogre).plain());
        }
        assertThat(rolledBy(rogue, skirmish)).containsExactlyElementsOf(expected);
        assertThat(expected).as("the faces tell Advantage from a plain roll").isNotEqualTo(plainFaces(rogue, ogre));
    }

    private static List<Integer> plainFaces(Combatant rogue, Combatant ogre) {
        List<Integer> plain = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            plain.add(faces(rogue, "First " + i, ogre).plain());
            plain.add(faces(rogue, "Second " + i, ogre).plain());
        }
        return plain;
    }

    @Test
    void itCostsTheBonusActionAndIsLoggedAsAnAbility() {
        Combatant rogue = aRogue();
        Skirmish skirmish = Skirmish.on(OPEN, rogue, anOgre());
        TurnApi turn = skirmish.turnOf(rogue, SPEED);

        assertThat(turn.steadyAim()).isTrue();

        assertThat(turn.resources().bonus()).isFalse();
        assertThat(turn.resources().action()).isTrue();
        assertThat(skirmish.events()).containsExactly(new CombatEvent.AbilityUse(ROGUE, "Steady Aim", "bonus-action", 0, 0));
        assertThat(turn.steadyAim()).as("a second time, without the Bonus Action").isFalse();
        assertThat(skirmish.events()).hasSize(1);
    }

    @Test
    void itsSpeedIsNothingUntilTheTurnEnds() {
        Combatant rogue = aRogue();
        Skirmish skirmish = Skirmish.on(OPEN, rogue, anOgre());
        TurnApi turn = skirmish.turnOf(rogue, SPEED);

        assertThat(turn.steadyAim()).isTrue();

        assertThat(turn.resources().movementFt()).isZero();
        assertThat(turn.move(Skirmish.route(at(2, 5), at(2, 6)))).isEqualTo(MoveOutcome.REFUSED);
        assertThat(turn.dash()).isFalse();
        assertThat(turn.resources().action()).as("the Dash that was refused cost nothing").isTrue();
        assertThat(Conditions.effectiveSpeedFt(rogue)).isZero();
        skirmish.effects().turnEnds(rogue);
        assertThat(Conditions.effectiveSpeedFt(rogue)).isEqualTo(SPEED);
    }

    /** Its Speed is 0, so it can neither right itself nor walk with the movement a broken grip would give it. */
    @Test
    void nothingElseGivesItItsMovementBack() {
        Combatant rogue = aRogue();
        rogue.addCondition(Condition.PRONE);
        Limits.Hold weakGrip = new Limits.Hold(0, false, 5, 1, null);
        rogue.applyEffect(EffectSpec.of(OGRE, "Grip", Ending.OPEN, Condition.GRAPPLED).limiting(Limits.NONE.withHold(weakGrip)));
        Skirmish skirmish = Skirmish.on(OPEN, rogue, anOgre());
        TurnApi turn = skirmish.turnOf(rogue, SPEED);
        assertThat(turn.steadyAim()).isTrue();

        assertThat(turn.escape()).isTrue();

        assertThat(turn.resources().movementFt()).isZero();
        assertThat(turn.standUp()).isFalse();
        assertThat(rogue.hasCondition(Condition.PRONE)).isTrue();
    }

    @Test
    void aCreatureThatHasTakenAStepCannotAim() {
        Combatant rogue = aRogue();
        Skirmish skirmish = Skirmish.on(OPEN, rogue, anOgre());
        TurnApi turn = skirmish.turnOf(rogue, SPEED);
        assertThat(turn.move(Skirmish.route(at(2, 5), at(2, 6)))).isEqualTo(MoveOutcome.ARRIVED);

        assertThat(turn.steadyAim()).isFalse();

        assertThat(turn.resources().bonus()).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 5);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).isEmpty();
    }

    /** The second step of the walk leaves the ogre's reach, and its blow brings the walk to an end after one step. */
    @Test
    void aWalkCutShortAfterOneStepIsAMoveAndOneRefusedIsNone() {
        Combatant rogue = aRogue();
        AttackProfile tangling = AttackProfile.builder("Net", AttackKind.MELEE, 20, Dice.of(0, 1, 1), DamageType.BLUDGEONING)
                .onHit(Rider.of(Condition.RESTRAINED, Rider.Until.END_OF_THIS_TURN)).build();
        Skirmish skirmish = Skirmish.on(OPEN, rogue, Skirmish.foe(OGRE, at(3, 5), tangling));
        TurnApi refused = skirmish.turnOf(rogue, 0);
        assertThat(refused.move(Skirmish.route(at(2, 5), at(2, 6)))).isEqualTo(MoveOutcome.REFUSED);
        assertThat(refused.resources().moved()).isFalse();

        TurnApi turn = skirmish.turnOf(rogue, SPEED);
        assertThat(turn.move(Skirmish.route(at(2, 5), at(2, 6), at(1, 7), at(0, 8)))).isEqualTo(MoveOutcome.STOPPED);

        assertThat(rogue.position()).isEqualTo(at(2, 6));
        assertThat(turn.resources().moved()).isTrue();
        assertThat(turn.steadyAim()).isFalse();
    }

    /** Standing up spends movement and takes no step. */
    @Test
    void aCreatureThatStoodUpCanStillAim() {
        Combatant rogue = aRogue();
        rogue.addCondition(Condition.PRONE);
        TurnApi turn = Skirmish.on(OPEN, rogue, anOgre()).turnOf(rogue, SPEED);
        assertThat(turn.standUp()).isTrue();
        assertThat(turn.steadyAim()).isTrue();
    }

    @Test
    void aCreatureWithoutTheFeatureOrUnableToActCannotAim() {
        Combatant fighter = Skirmish.hero("fighter", 40, at(2, 6));
        Combatant stunned = aRogue();
        stunned.addCondition(Condition.STUNNED);
        Skirmish skirmish = Skirmish.on(OPEN, fighter, stunned, anOgre());

        assertThat(skirmish.turnOf(fighter, SPEED).steadyAim()).isFalse();
        assertThat(skirmish.turnOf(stunned, SPEED).steadyAim()).isFalse();

        assertThat(skirmish.events()).isEmpty();
    }

    /** Eight turns that aim and make no attack, each followed by one that does not aim: nothing is carried over. */
    @Test
    void anAdvantageThatIsNotUsedIsGoneWhenTheTurnEnds() {
        Combatant rogue = aRogue();
        Combatant ogre = anOgre();
        Skirmish skirmish = Skirmish.on(OPEN, rogue, ogre);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            assertThat(skirmish.turnOf(rogue, SPEED).steadyAim()).isTrue();
            skirmish.effects().turnEnds(rogue);
            assertThat(skirmish.turnOf(rogue, SPEED).attack(ogre, melee("Later " + i, 5, 1))).isPresent();
            expected.add(faces(rogue, "Later " + i, ogre).plain());
        }
        assertThat(rolledBy(rogue, skirmish)).containsExactlyElementsOf(expected);
    }

    /** A save is no attack roll: a Sacred Flame leaves the Advantage for the blow that follows. */
    @Test
    void aSavingThrowDoesNotUseItUp() {
        Combatant rogue = aRogue();
        Combatant ogre = anOgre();
        Skirmish skirmish = Skirmish.on(OPEN, rogue, ogre);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            TurnApi turn = skirmish.turnOf(rogue, SPEED);
            assertThat(turn.steadyAim()).isTrue();
            assertThat(turn.castSpell(SpellCatalog.SACRED_FLAME, ogre)).isPresent();
            turn.resources().action = true;
            assertThat(turn.attack(ogre, melee("After " + i, 5, 1))).isPresent();
            expected.add(faces(rogue, "After " + i, ogre).withAdvantage());
            skirmish.effects().turnEnds(rogue);
        }
        assertThat(rolledBy(rogue, skirmish)).containsExactlyElementsOf(expected);
    }

    /** No ally near: the dice of a Sneak Attack come with the Advantage, and not without it. */
    @Test
    void aSneakAttackRidesOnIt() {
        int sneakDice = 40;
        AttackProfile rapier = AttackProfile.builder("Rapier", AttackKind.MELEE, 20, Dice.of(0, 1, 1), DamageType.PIERCING).finesse(true).build();
        Combatant rogue = new Combatant(rogueSpec().features(List.of(() -> new SneakAttackFeature(sneakDice), SteadyAimFeature::new)).build());
        Combatant ogre = new Combatant(Skirmish.spec(OGRE, Side.ENEMY, 2000, at(3, 5)).build());
        Skirmish skirmish = Skirmish.on(OPEN, rogue, ogre);

        assertThat(skirmish.turnOf(rogue, SPEED).attack(ogre, rapier)).hasValue(1);
        TurnApi aimed = skirmish.turnOf(rogue, SPEED);
        assertThat(aimed.steadyAim()).isTrue();

        assertThat(aimed.attack(ogre, rapier).orElseThrow()).isGreaterThanOrEqualTo(1 + sneakDice);
    }

    /** A bow with the ogre beside the archer: the two cancel, the roll is plain and no Sneak Attack rides on it. */
    @Test
    void besideAnEnemyAnAimedShotIsAPlainRollWithNoSneakAttack() {
        Combatant rogue = new Combatant(rogueSpec().features(List.of(() -> new SneakAttackFeature(40), SteadyAimFeature::new)).build());
        Combatant ogre = new Combatant(Skirmish.spec(OGRE, Side.ENEMY, 2000, at(3, 5)).build());
        Skirmish skirmish = Skirmish.on(OPEN, rogue, ogre);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            TurnApi turn = skirmish.turnOf(rogue, SPEED);
            assertThat(turn.steadyAim()).isTrue();
            assertThat(turn.attack(ogre, Skirmish.ranged("Bow " + i, 1))).hasValue(1);
            expected.add(faces(rogue, "Bow " + i, ogre).plain());
            skirmish.effects().turnEnds(rogue);
        }
        assertThat(rolledBy(rogue, skirmish)).containsExactlyElementsOf(expected);
    }
}
