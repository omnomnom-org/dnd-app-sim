package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** Lying Prone, standing up and staying away from what one fears: the seed's sentences, in the engine. */
class ProneAndFearTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final String HERO = "hero";
    private static final String WOLF = "wolf";
    private static final String BITE = "Bite";
    private static final int NEVER = -1000;

    private final Combatant wolf = Skirmish.foe(WOLF, at(6, 5));

    private static EffectSpec knockedProneBy(String who) {
        return EffectSpec.of(who, BITE, Ending.OPEN, Condition.PRONE);
    }

    private static Combatant heroOfSpeed(int speedFt) {
        return new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).speedFt(speedFt).build());
    }

    private static Circumstances rollOf(Skirmish skirmish, Combatant attacker, Combatant target) {
        return new Rolls(skirmish.ctx()).attackCircumstances(attacker, target);
    }

    // ---- standing up -----------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"30, 15", "25, 12"})
    void standingUpTakesHalfTheSpeedRoundedDown(int speedFt, int costFt) {
        Combatant hero = heroOfSpeed(speedFt);
        Skirmish skirmish = Skirmish.on(OPEN, hero, wolf);
        skirmish.effects().apply(hero, knockedProneBy(WOLF));
        TurnApi turn = skirmish.turnOf(hero, speedFt);

        assertThat(turn.standUp()).isTrue();

        assertThat(hero.hasCondition(Condition.PRONE)).isFalse();
        assertThat(turn.resources().movementFt()).isEqualTo(speedFt - costFt);
        assertThat(turn.resources().action()).isTrue();
        assertThat(skirmish.events()).containsExactly(
                ConditionChange.gained(HERO, Condition.PRONE, WOLF, BITE),
                ConditionChange.lost(HERO, Condition.PRONE, WOLF, ConditionChange.STOOD_UP));
        assertThat(turn.standUp()).as("it is up already").isFalse();
    }

    @Test
    void standingUpEndsWhatEveryWolfDidToIt() {
        Combatant hero = heroOfSpeed(SPEED);
        Skirmish skirmish = Skirmish.on(OPEN, hero, wolf);
        skirmish.effects().apply(hero, knockedProneBy(WOLF));
        skirmish.effects().apply(hero, knockedProneBy("another wolf"));
        assertThat(skirmish.turnOf(hero, SPEED).standUp()).isTrue();
        assertThat(hero.effects().active()).isEmpty();
        assertThat(skirmish.of(ConditionChange.class)).hasSize(2);
    }

    @Test
    void aCreatureWithTooLittleMovementLeftOrHeldInPlaceStaysDown() {
        Combatant hero = heroOfSpeed(SPEED);
        Skirmish skirmish = Skirmish.on(OPEN, hero, wolf);
        hero.applyEffect(knockedProneBy(WOLF));
        assertThat(skirmish.turnOf(hero, 14).standUp()).isFalse();
        assertThat(skirmish.turnOf(hero, 15).standUp()).isTrue();

        hero.applyEffect(knockedProneBy(WOLF));
        hero.addCondition(Condition.RESTRAINED);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        assertThat(turn.standUp()).isFalse();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
        assertThat(hero.hasCondition(Condition.PRONE)).isTrue();
    }

    @Test
    void standingUpIsNoUseAgainstAnEffectThatKeepsItsBearerProne() {
        Combatant hero = heroOfSpeed(SPEED);
        Skirmish skirmish = Skirmish.on(OPEN, hero, wolf);
        hero.applyEffect(EffectSpec.of(WOLF, "Hideous Laughter", new Ending.Rounds(10), Condition.PRONE, Condition.INCAPACITATED));
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        assertThat(turn.standUp()).isFalse();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
        // Nor when a wolf has knocked it down as well: it would lie there all the same, and have paid for it.
        hero.applyEffect(knockedProneBy(WOLF));
        assertThat(turn.standUp()).isFalse();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
    }

    @Test
    void aProneCreatureDoesNotWalkButMayAct() {
        Combatant hero = heroOfSpeed(SPEED);
        Skirmish skirmish = Skirmish.on(OPEN, hero, wolf);
        hero.applyEffect(knockedProneBy(WOLF));
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        assertThat(turn.move(route(at(5, 5), at(4, 5)))).isEqualTo(MoveOutcome.REFUSED);
        assertThat(turn.attack(wolf, Skirmish.melee("Sword", 5, 3))).isPresent();
    }

    /** Knocks down whatever its owner hits, with a save nobody here can make. */
    private static final Feature SWEEP = new Feature() {
        @Override
        public String id() {
            return "sweep";
        }

        @Override
        public Optional<HitEffect> onHitEffect(OnHitContext ctx) {
            return Optional.of(new HitEffect(Ability.CON, 30, Condition.PRONE));
        }
    };

    @Test
    void aMoverKnockedProneByAnOpportunityAttackStopsOnTheCellItWasLeaving() {
        Combatant hero = heroOfSpeed(SPEED);
        Combatant sweeper = new Combatant(Skirmish.spec("sweeper", Side.ENEMY, 100, at(4, 5))
                .attacks(List.of(Skirmish.melee("Claw", 5, 4))).features(List.of(FeatureFactory.shared(SWEEP))).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, sweeper);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        assertThat(turn.move(route(at(5, 5), at(6, 5), at(7, 5)))).isEqualTo(MoveOutcome.STOPPED);
        assertThat(hero.position()).isEqualTo(at(5, 5));
        assertThat(hero.hasCondition(Condition.PRONE)).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
    }

    // ---- back from 0 Hit Points --------------------------------------------------------------------

    @Test
    void aCreatureHealedFromZeroHitPointsLiesProneAndIsAttackedLikeOne() {
        Combatant hero = heroOfSpeed(SPEED);
        Combatant cleric = new Combatant(Skirmish.spec("cleric", Side.PARTY, 40, at(5, 6))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(), List.of(SpellCatalog.HEALING_WORD), false))
                .build());
        Combatant archer = Skirmish.foe("archer", at(12, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, cleric, wolf, archer);
        hero.takeDamage(40);

        skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.HEALING_WORD, hero);

        assertThat(hero.isConscious()).isTrue();
        assertThat(skirmish.of(ConditionChange.class)).containsExactly(ConditionChange.gained(HERO, Condition.PRONE, HERO, "Unconscious"));
        assertThat(rollOf(skirmish, wolf, hero)).isEqualTo(Circumstances.advantageIf(true));
        assertThat(rollOf(skirmish, archer, hero)).isEqualTo(Circumstances.disadvantageIf(true));
        assertThat(rollOf(skirmish, hero, wolf)).isEqualTo(Circumstances.disadvantageIf(true));

        // Healed again while it is up, it is not knocked down again.
        assertThat(skirmish.turnOf(hero, SPEED).standUp()).isTrue();
        skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.HEALING_WORD, hero);
        assertThat(hero.hasCondition(Condition.PRONE)).isFalse();
    }

    @Test
    void layOnHandsBringsItBackProneToo() {
        Combatant hero = heroOfSpeed(SPEED);
        Combatant paladin = new Combatant(Skirmish.spec("paladin", Side.PARTY, 40, at(5, 6))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 10))).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, paladin, wolf);
        hero.takeDamage(40);
        assertThat(skirmish.turnOf(paladin, SPEED).layOnHands(hero)).hasValue(10);
        assertThat(hero.hasCondition(Condition.PRONE)).isTrue();
    }

    /** With this seed the first death save of the hero is a natural 20; the test says so. */
    private static final long SEED_OF_A_NATURAL_TWENTY = 1;

    @Test
    void aNaturalTwentyBringsItBackProneToo() {
        long seed = SEED_OF_A_NATURAL_TWENTY;
        while (Dice.rollD20(new LabeledRandom(seed).stream("death:" + HERO)) != 20) {
            seed++;
        }
        Combatant hero = heroOfSpeed(SPEED);
        hero.takeDamage(40);
        Combatant ally = Skirmish.hero("ally", 40, at(20, 5));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(hero, ally, wolf), new LabeledRandom(seed)).policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        assertThat(hero.hp()).isEqualTo(1);
        assertThat(log.of(ConditionChange.class)).containsExactly(ConditionChange.gained(HERO, Condition.PRONE, HERO, "Unconscious"));
    }

    @Test
    void aCreatureThatWakesStaysProne() {
        Combatant hero = heroOfSpeed(SPEED);
        Skirmish skirmish = Skirmish.on(OPEN, hero, wolf);
        skirmish.effects().apply(hero, EffectSpec.of(WOLF, "Sleep", Ending.OPEN, Condition.UNCONSCIOUS).limiting(Limits.NONE.endingOnDamage()));
        assertThat(skirmish.applier().deal(wolf, hero, Damage.of(DamageType.FORCE, 1)).damage()).isEqualTo(1);
        assertThat(hero.conditionList()).containsExactly(Condition.PRONE);
        assertThat(skirmish.of(ConditionChange.class)).containsExactly(
                ConditionChange.gained(HERO, Condition.UNCONSCIOUS, WOLF, "Sleep"),
                ConditionChange.lost(HERO, Condition.UNCONSCIOUS, WOLF, ConditionChange.DAMAGE),
                ConditionChange.gained(HERO, Condition.PRONE, HERO, "Unconscious"));
    }

    // ---- fear --------------------------------------------------------------------------------------

    private static EffectSpec roaredAtBy(String who) {
        return EffectSpec.of(who, "Roar", new Ending.Rounds(10), Condition.FRIGHTENED);
    }

    @Test
    void aFrightenedCreatureAttacksWithDisadvantageUntilWhatItFearsIsDead() {
        Combatant hero = heroOfSpeed(SPEED);
        Combatant other = Skirmish.foe("other", at(4, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, wolf, other);
        hero.applyEffect(roaredAtBy(WOLF));
        assertThat(rollOf(skirmish, hero, wolf)).isEqualTo(Circumstances.disadvantageIf(true));
        assertThat(rollOf(skirmish, hero, other)).isEqualTo(Circumstances.disadvantageIf(true));
        wolf.setDead(true);
        assertThat(rollOf(skirmish, hero, other)).isEqualTo(Circumstances.NONE);
        assertThat(hero.hasCondition(Condition.FRIGHTENED)).isTrue();
    }

    @Test
    void aWalkEndsBeforeTheStepThatComesNearerToWhatIsFeared() {
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(12, 5)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, wolf);
        hero.applyEffect(roaredAtBy(WOLF));
        TurnApi turn = skirmish.turnOf(hero, SPEED);

        // Two steps that keep the distance of six cells, one that shortens it.
        assertThat(turn.move(route(at(12, 5), at(12, 6), at(12, 7), at(11, 7)))).isEqualTo(MoveOutcome.STOPPED);
        assertThat(hero.position()).isEqualTo(at(12, 7));
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 10);
        assertThat(skirmish.of(CombatEvent.Move.class)).containsExactly(
                new CombatEvent.Move(HERO, at(12, 5), at(12, 7), 10, List.of(at(12, 5), at(12, 6), at(12, 7))));

        assertThat(turn.move(route(at(12, 7), at(13, 7)))).as("away from it").isEqualTo(MoveOutcome.ARRIVED);
        wolf.setDead(true);
        assertThat(turn.move(route(at(13, 7), at(12, 7), at(11, 7)))).as("nothing left to fear").isEqualTo(MoveOutcome.ARRIVED);
    }

    @Test
    void aFrightenedCreatureDoesNotTeleportNearerEither() {
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(12, 5)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, wolf);
        hero.applyEffect(roaredAtBy(WOLF));
        MovementResolver movement = skirmish.resolvers().movement();
        assertThat(movement.teleport(hero, at(10, 5), SPEED)).isFalse();
        assertThat(hero.position()).isEqualTo(at(12, 5));
        assertThat(movement.teleport(hero, at(14, 5), SPEED)).isTrue();
    }

    // ---- stunned -----------------------------------------------------------------------------------

    @Test
    void aMoverStunnedOnItsWalkFinishesItAndThenCannotAct() {
        Feature stun = new Feature() {
            @Override
            public String id() {
                return "stun";
            }

            @Override
            public Optional<HitEffect> onHitEffect(OnHitContext ctx) {
                return Optional.of(new HitEffect(Ability.CON, 30, Condition.STUNNED));
            }
        };
        Combatant hero = heroOfSpeed(SPEED);
        Combatant monk = new Combatant(Skirmish.spec("monk", Side.ENEMY, 100, at(4, 5))
                .attacks(List.of(Skirmish.melee("Fist", 5, 4))).features(List.of(FeatureFactory.shared(stun)))
                .saveBonuses(Map.of(Ability.CON, NEVER)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, monk);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        assertThat(turn.move(route(at(5, 5), at(6, 5), at(7, 5)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(hero.hasCondition(Condition.STUNNED)).isTrue();
        assertThat(turn.dash()).isFalse();
        assertThat(turn.attack(monk, Skirmish.melee("Sword", 20, 3))).isEmpty();
    }
}
