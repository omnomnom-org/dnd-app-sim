package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.DivineSmiteFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/** What holds a creature and how that ends, and what else an effect does to its bearer beside its conditions. */
class HoldsAndLimitsTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final String HERO = "hero";
    private static final String WORM = "worm";
    private static final String BITE = "Bite";
    private static final int EASY = 2;
    private static final int IMPOSSIBLE = 40;
    private static final int REACH = 10;

    private final Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).build());
    private final Combatant worm = Skirmish.foe(WORM, at(6, 5));
    private final Combatant other = Skirmish.foe("other", at(4, 5));
    private final Skirmish skirmish = Skirmish.on(OPEN, hero, worm, other);

    private static EffectSpec bite(int escapeDc) {
        return EffectSpec.of(WORM, BITE, Ending.OPEN, Condition.GRAPPLED, Condition.RESTRAINED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(escapeDc, false, REACH, 1, null)));
    }

    private static List<ConditionChange> letGo(String cause) {
        return List.of(
                ConditionChange.gained(HERO, Condition.GRAPPLED, WORM, BITE), ConditionChange.gained(HERO, Condition.RESTRAINED, WORM, BITE),
                ConditionChange.lost(HERO, Condition.GRAPPLED, WORM, cause), ConditionChange.lost(HERO, Condition.RESTRAINED, WORM, cause));
    }

    private Circumstances rollOf(Combatant attacker, Combatant target) {
        return new Rolls(skirmish.ctx()).attackCircumstances(attacker, target);
    }

    // ---- a hold and its end ------------------------------------------------------------------------

    @Test
    void aGrappledCreatureHasNoSpeedAndDisadvantageAgainstAnybodyButItsGrappler() {
        hero.applyEffect(EffectSpec.of(WORM, "Pincer", Ending.OPEN, Condition.GRAPPLED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(14, false, REACH, 2, null))));
        assertThat(Conditions.effectiveSpeedFt(hero)).isZero();
        assertThat(rollOf(hero, worm)).isEqualTo(Circumstances.NONE);
        assertThat(rollOf(hero, other)).isEqualTo(Circumstances.disadvantageIf(true));

        // Grappled by both, it attacks either without Disadvantage.
        hero.applyEffect(EffectSpec.of("other", "Pincer", Ending.OPEN, Condition.GRAPPLED));
        assertThat(rollOf(hero, other)).isEqualTo(Circumstances.NONE);
    }

    @Test
    void theHoldEndsTheMomentItsHolderCannotAct() {
        skirmish.effects().apply(hero, bite(EASY));
        skirmish.effects().apply(worm, EffectSpec.of(HERO, "Stunning Strike", Ending.startOfTurnOf(HERO), Condition.STUNNED));
        assertThat(hero.conditionList()).isEmpty();
        assertThat(skirmish.of(ConditionChange.class)).filteredOn(e -> e.target().equals(HERO))
                .containsExactlyElementsOf(letGo(ConditionChange.LET_GO));
    }

    @Test
    void theHoldEndsWhenItsHolderDrops() {
        skirmish.effects().apply(hero, bite(EASY));
        skirmish.applier().deal(hero, worm, Damage.of(DamageType.FORCE, 99));
        assertThat(hero.isHeld()).isTrue();
        skirmish.applier().deal(hero, worm, Damage.of(DamageType.FORCE, 1));
        assertThat(hero.isHeld()).isFalse();
        assertThat(skirmish.of(ConditionChange.class)).containsExactlyElementsOf(letGo(ConditionChange.LET_GO));
    }

    @Test
    void theHoldEndsWhenTheCreatureHeldDropsAndItsOtherEffectsGoOn() {
        skirmish.effects().apply(hero, bite(EASY));
        skirmish.effects().apply(hero, EffectSpec.of("other", "Sting", Ending.OPEN, Condition.POISONED));
        skirmish.applier().deal(worm, hero, Damage.of(DamageType.FORCE, 40));
        assertThat(hero.isHeld()).isFalse();
        assertThat(hero.conditionList()).containsExactly(Condition.POISONED, Condition.UNCONSCIOUS);
    }

    @Test
    void aHolderThatWalksOutOfItsReachLetsGoOnTheStepThatLeavesIt() {
        skirmish.effects().apply(hero, bite(EASY));
        assertThat(skirmish.turnOf(worm, SPEED).move(route(at(6, 5), at(7, 5)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(hero.isHeld()).as("10 ft away, in reach").isTrue();

        assertThat(skirmish.turnOf(worm, SPEED).move(route(at(7, 5), at(8, 5), at(9, 5)))).isEqualTo(MoveOutcome.ARRIVED);

        assertThat(hero.isHeld()).isFalse();
        List<CombatEvent> log = skirmish.events();
        // Let go between the step onto (8, 5) and the next.
        assertThat(log.subList(log.size() - 4, log.size())).containsExactly(
                new CombatEvent.Move(WORM, at(7, 5), at(8, 5), 5, List.of(at(7, 5), at(8, 5))),
                ConditionChange.lost(HERO, Condition.GRAPPLED, WORM, ConditionChange.LET_GO),
                ConditionChange.lost(HERO, Condition.RESTRAINED, WORM, ConditionChange.LET_GO),
                new CombatEvent.Move(WORM, at(8, 5), at(9, 5), 5, List.of(at(8, 5), at(9, 5))));
    }

    @Test
    void aHolderThatTeleportsAwayLetsGo() {
        skirmish.effects().apply(hero, bite(EASY));
        assertThat(skirmish.resolvers().movement().teleport(worm, at(12, 5), 60)).isTrue();
        assertThat(hero.isHeld()).isFalse();
    }

    /**
     * Struck and seized as it leaves an ally's cell, a creature cannot stay there: it is put back on the last free cell it
     * walked over. That is out of the reach of what seized it, which lets go.
     */
    @Test
    void aCreatureSeizedOnAnOccupiedCellAndPutBackOutOfReachIsLetGo() {
        AttackProfile pincer = AttackProfile.builder(BITE, AttackKind.MELEE, 20, Dice.of(0, 1, 1), DamageType.PIERCING).reachFt(5)
                .onHit(new Rider(Set.of(Condition.GRAPPLED), Rider.Until.OPEN, null,
                        Limits.NONE.withHold(new Limits.Hold(IMPOSSIBLE, false, 5, 1, null)), null, false)).build();
        Combatant mover = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(3, 3)).build());
        Combatant friend = Skirmish.hero("friend", 40, at(4, 4));
        Skirmish fight = Skirmish.on(OPEN, mover, friend, Skirmish.foe(WORM, at(5, 5), pincer));
        assertThat(fight.turnOf(mover, SPEED).move(route(at(3, 3), at(4, 4), at(3, 5)))).isEqualTo(MoveOutcome.STOPPED);
        assertThat(mover.position()).isEqualTo(at(3, 3));
        assertThat(mover.isHeld()).isFalse();
        assertThat(fight.of(ConditionChange.class)).containsExactly(
                ConditionChange.gained(HERO, Condition.GRAPPLED, WORM, BITE),
                ConditionChange.lost(HERO, Condition.GRAPPLED, WORM, ConditionChange.LET_GO));
    }

    // ---- breaking free -----------------------------------------------------------------------------

    @Test
    void anEscapeSpendsTheActionAndGivesTheMovementBackOnASuccess() {
        skirmish.effects().apply(hero, bite(EASY));
        TurnApi turn = skirmish.turnOf(hero, 0);
        assertThat(turn.escape()).isTrue();
        assertThat(turn.resources().action()).isFalse();
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
        assertThat(hero.conditionList()).isEmpty();
        assertThat(skirmish.events()).endsWith(
                CombatEvent.AbilityUse.harmless(HERO, "Escape", "action"),
                ConditionChange.lost(HERO, Condition.GRAPPLED, WORM, ConditionChange.ESCAPED),
                ConditionChange.lost(HERO, Condition.RESTRAINED, WORM, ConditionChange.ESCAPED));
        assertThat(turn.escape()).as("free, and without an action").isFalse();
    }

    @Test
    void anEscapeThatFailsSpendsTheActionAllTheSame() {
        skirmish.effects().apply(hero, bite(IMPOSSIBLE));
        TurnApi turn = skirmish.turnOf(hero, 0);
        assertThat(turn.escape()).isFalse();
        assertThat(turn.resources().action()).isFalse();
        assertThat(turn.resources().movementFt()).isZero();
        assertThat(hero.isHeld()).isTrue();
        assertThat(skirmish.events()).last().isEqualTo(CombatEvent.AbilityUse.harmless(HERO, "Escape", "action"));
    }

    @Test
    void theMovementGivenBackIsLessWhatWasSpentBeforeTheHold() {
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        assertThat(turn.move(route(at(5, 5), at(5, 6), at(5, 5)))).isEqualTo(MoveOutcome.ARRIVED);
        skirmish.effects().apply(hero, bite(EASY));
        assertThat(turn.escape()).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 10);
    }

    // ---- another end of a Speed of 0 during the creature's own turn ------------------------------------

    private static final AttackProfile KILLING = melee("Sword", REACH, 1000);
    private static final SaveAction KILLING_ROAR = new SaveAction("Roar", SaveAction.Cost.ACTION, new Area.Emanation(10), Ability.WIS, 40,
            Dice.of(0, 1, 1000), DamageType.THUNDER, List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);

    private static Combatant armed() {
        return new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).attacks(List.of(KILLING)).saveActions(List.of(KILLING_ROAR))
                .abilities(AbilityScores.of(10, 10, 10, 10, 1000, 10))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(SpellCatalog.SACRED_FLAME), List.of(), false)).build());
    }

    @Test
    void whoKillsItsHolderHasItsMovementBackByWhateverItKilledItWith() {
        List<Consumer<TurnApi>> ways = List.of(
                turn -> turn.attack(turn.enemies().getFirst(), KILLING),
                turn -> turn.useSaveAction(KILLING_ROAR, at(5, 5)),
                turn -> turn.castSpell(SpellCatalog.SACRED_FLAME, turn.enemies().getFirst()));
        for (int way = 0; way < ways.size(); way++) {
            Combatant held = armed();
            Combatant holder = new Combatant(Skirmish.spec(WORM, Side.ENEMY, 5, at(6, 5)).saveBonuses(Map.of(Ability.DEX, -1000)).build());
            Skirmish fight = Skirmish.on(OPEN, held, holder, Skirmish.foe("other", at(20, 5)));
            fight.effects().apply(held, bite(IMPOSSIBLE));
            TurnApi turn = fight.turnOf(held, Conditions.effectiveSpeedFt(held));
            assertThat(turn.resources().movementFt()).isZero();
            ways.get(way).accept(turn);
            assertThat(holder.isConscious()).as("way %d", way).isFalse();
            assertThat(turn.resources().movementFt()).as("way %d", way).isEqualTo(SPEED);
            assertThat(turn.move(route(at(5, 5), at(5, 6)))).isEqualTo(MoveOutcome.ARRIVED);
        }
    }

    /** It has its movement back once: whatever else it does on that turn gives it no more, whether it has walked since or not. */
    @Test
    void whoIsFreeHasItsMovementBackOnlyOnce() {
        Combatant held = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).attacks(List.of(KILLING)).extraAttacks(2).build());
        Combatant holder = new Combatant(Skirmish.spec(WORM, Side.ENEMY, 5, at(6, 5)).build());
        Combatant next = new Combatant(Skirmish.spec("next", Side.ENEMY, 5000, at(4, 5)).build());
        Skirmish fight = Skirmish.on(OPEN, held, holder, next);
        fight.effects().apply(held, bite(IMPOSSIBLE));
        TurnApi turn = fight.turnOf(held, Conditions.effectiveSpeedFt(held));
        turn.attack(holder, KILLING);
        assertThat(turn.attack(next, KILLING)).isPresent();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
        assertThat(turn.move(route(at(5, 5), at(5, 6)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(turn.attack(next, KILLING)).isPresent();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 5);
    }

    /** Whoever has walked all it can has none left after an attack either: only a Speed of 0 that ends gives any back. */
    @Test
    void whoHasWalkedItsWholeSpeedGetsNoneBackForAnAttack() {
        Combatant walker = armed();
        Combatant foe = new Combatant(Skirmish.spec("other", Side.ENEMY, 5000, at(6, 5)).build());
        TurnApi turn = Skirmish.on(OPEN, walker, foe).turnOf(walker, 10);
        assertThat(turn.move(route(at(5, 5), at(5, 6), at(5, 5)))).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(turn.attack(foe, KILLING)).isPresent();
        assertThat(turn.resources().movementFt()).isZero();
    }

    /** Whoever was held only after it had walked keeps what was left, and no more. */
    @Test
    void theMovementIsNotGivenTwice() {
        Combatant held = armed();
        Combatant holder = new Combatant(Skirmish.spec(WORM, Side.ENEMY, 5, at(6, 5)).build());
        Skirmish fight = Skirmish.on(OPEN, held, holder, Skirmish.foe("other", at(20, 5)));
        TurnApi turn = fight.turnOf(held, SPEED);
        turn.move(route(at(5, 5), at(5, 6), at(5, 5)));
        fight.effects().apply(held, bite(IMPOSSIBLE));
        assertThat(turn.move(route(at(5, 5), at(5, 6)))).isEqualTo(MoveOutcome.REFUSED);
        turn.attack(holder, KILLING);
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED - 10);
    }

    @Test
    void whoHurtsSomebodyElseStaysWhereItIsHeld() {
        Combatant held = armed();
        Combatant bystander = new Combatant(Skirmish.spec("other", Side.ENEMY, 5, at(4, 5)).build());
        Skirmish fight = Skirmish.on(OPEN, held, worm, bystander);
        fight.effects().apply(held, bite(IMPOSSIBLE));
        TurnApi turn = fight.turnOf(held, 0);
        turn.attack(bystander, KILLING);
        assertThat(turn.resources().movementFt()).isZero();
    }

    @Test
    void aCreatureThatIsNotHeldOrCannotActDoesNotEscape() {
        assertThat(skirmish.turnOf(hero, SPEED).escape()).isFalse();
        hero.applyEffect(bite(EASY));
        hero.addCondition(Condition.STUNNED);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        assertThat(turn.escape()).isFalse();
        assertThat(turn.resources().action()).isTrue();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).isEmpty();
    }

    @Test
    void theCheckUsesTheBetterOfStrengthAndDexterityAgainstTheHighestDc() {
        int roll = Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream("hero:escape"));
        for (AbilityScores scores : List.of(AbilityScores.of(16, 8, 10, 10, 10, 10), AbilityScores.of(8, 16, 10, 10, 10, 10))) {
            for (int aboveTheRoll : new int[] {3, 4}) {
                Combatant strong = new Combatant(CombatantSpec.builder(HERO, HERO, Side.PARTY, 5, scores, 1, 40).position(at(5, 5)).build());
                Skirmish fight = Skirmish.on(OPEN, strong, worm, other);
                strong.applyEffect(bite(roll + aboveTheRoll));
                strong.applyEffect(EffectSpec.of("other", "Claw", Ending.OPEN, Condition.GRAPPLED)
                        .limiting(Limits.NONE.withHold(new Limits.Hold(EASY, false, REACH, 1, null))));
                assertThat(fight.turnOf(strong, 0).escape()).isEqualTo(aboveTheRoll == 3);
                assertThat(strong.effects().holds()).hasSize(aboveTheRoll == 3 ? 0 : 2);
            }
        }
    }

    /** One of the grips is hard to escape from, and it is one check against all of them. */
    @Test
    void oneStickyGripAmongSeveralIsEnoughForDisadvantage() {
        String prey = "prey"; // whose first two rolls differ, the lower one second
        int plain = Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream(prey + ":escape"));
        int lower = Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream(prey + ":escape"), Advantage.DISADVANTAGE);
        assertThat(lower).isLessThan(plain);
        for (boolean firstIsSticky : new boolean[] {true, false}) {
            Combatant held = Skirmish.hero(prey, 40, at(5, 5));
            Skirmish fight = Skirmish.on(OPEN, held, worm, other);
            for (String holder : List.of(WORM, "other")) {
                held.applyEffect(EffectSpec.of(holder, BITE, Ending.OPEN, Condition.GRAPPLED)
                        .limiting(Limits.NONE.withHold(new Limits.Hold(plain, holder.equals(WORM) == firstIsSticky, REACH, 1, null))));
            }
            assertThat(fight.turnOf(held, 0).escape()).as("first sticky: %s", firstIsSticky).isFalse();
        }
    }

    /** Twelve checks in a row, each against exactly what it should come to and against one more, on the same stream. */
    private static void assertEscapeRolls(Advantage advantage, boolean stickyGrip, Condition... conditions) {
        Combatant held = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).build());
        List.of(conditions).forEach(held::addCondition);
        Rolls reached = new Rolls(Skirmish.on(OPEN, held).ctx());
        Rolls missed = new Rolls(Skirmish.on(OPEN, held).ctx());
        Rng same = new LabeledRandom(Skirmish.SEED).stream("hero:escape");
        for (int i = 0; i < 12; i++) {
            int roll = Dice.rollD20(same, advantage);
            assertThat(reached.escapes(held, roll, stickyGrip, false, true)).isTrue();
            assertThat(missed.escapes(held, roll + 1, stickyGrip, false, true)).isFalse();
        }
    }

    @Test
    void aPoisonedOrFrightenedCreatureAndOneInAStickyGripRollTheCheckWithDisadvantage() {
        assertEscapeRolls(Advantage.NORMAL, false);
        assertEscapeRolls(Advantage.NORMAL, false, Condition.RESTRAINED);
        assertEscapeRolls(Advantage.DISADVANTAGE, true);
        assertEscapeRolls(Advantage.DISADVANTAGE, false, Condition.POISONED);
        assertEscapeRolls(Advantage.DISADVANTAGE, false, Condition.FRIGHTENED);
    }

    // ---- limits -----------------------------------------------------------------------------------

    private static EffectSpec limited(String source, Limits limits) {
        return EffectSpec.of(source, "Breath", Ending.OPEN).limiting(limits);
    }

    private static EffectSpec slowing(String source, String name, int ft) {
        return EffectSpec.of(source, name, Ending.OPEN).limiting(Limits.NONE.withSpeed(new Limits.Speed.Slower(ft)));
    }

    /** "When two or more game features have the same name, only the effects of one of them, the most potent one, apply." */
    @Test
    void ofWhatSlowsACreatureOnlyTheWorstOfOneNameCounts() {
        Combatant slow = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).speedFt(60).build());
        slow.applyEffect(slowing("a", "Breath", 10));
        assertThat(Conditions.effectiveSpeedFt(slow)).isEqualTo(50);
        slow.applyEffect(slowing("b", "Breath", 15));
        assertThat(Conditions.effectiveSpeedFt(slow)).as("the worse of the two").isEqualTo(45);
        slow.applyEffect(slowing("c", "Breath", 10));
        assertThat(Conditions.effectiveSpeedFt(slow)).isEqualTo(45);
        slow.applyEffect(slowing("a", "Ray", 10));
        assertThat(Conditions.effectiveSpeedFt(slow)).as("another name").isEqualTo(35);
    }

    @Test
    void halvingIsOnceAndToAWholeCellAndComesBeforeWhatSlows() {
        Combatant slow = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).speedFt(25).build());
        slow.applyEffect(slowing("a", "Breath", 5));
        slow.applyEffect(limited("c", Limits.NONE.withSpeed(Limits.Speed.HALVED)));
        assertThat(Conditions.effectiveSpeedFt(slow)).as("25 halved is 10, less 5").isEqualTo(5);
        slow.applyEffect(slowing("a", "Ray", 10));
        assertThat(Conditions.effectiveSpeedFt(slow)).as("never below 0").isZero();

        Combatant halved = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).speedFt(30).build());
        halved.applyEffect(limited("a", Limits.NONE.withSpeed(Limits.Speed.HALVED)));
        halved.applyEffect(limited("b", Limits.NONE.withSpeed(Limits.Speed.HALVED)));
        assertThat(Conditions.effectiveSpeedFt(halved)).isEqualTo(15);
        halved.applyEffect(limited("c", Limits.NONE.withSpeed(Limits.Speed.ZERO)));
        assertThat(Conditions.effectiveSpeedFt(halved)).isZero();
        Combatant oddly = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).speedFt(25).build());
        oddly.applyEffect(limited("a", Limits.NONE.withSpeed(Limits.Speed.HALVED)));
        assertThat(Conditions.effectiveSpeedFt(oddly)).as("12 ft is two cells").isEqualTo(10);
    }

    @Test
    void aCreatureWithoutReactionsIsNoThreatToAWalker() {
        Combatant guard = Skirmish.foe("guard", at(5, 6), melee("Claw", 5, 4));
        Skirmish fight = Skirmish.on(OPEN, hero, guard);
        assertThat(fight.turnOf(hero, SPEED).threats()).hasSize(1);
        guard.applyEffect(limited(HERO, Limits.NONE.withoutReactions()));
        assertThat(Conditions.canReact(guard)).isFalse();
        assertThat(Conditions.canAct(guard)).isTrue();
        assertThat(fight.turnOf(hero, SPEED).threats()).isEmpty();
    }

    @Test
    void aCreatureThatCannotRegainHitPointsIsHealedForNothing() {
        hero.takeDamage(20);
        hero.applyEffect(limited(WORM, Limits.NONE.withoutHealing()));
        assertThat(hero.canRegainHitPoints()).isFalse();
        assertThat(skirmish.effects().heal(hero, 10)).isZero();
        assertThat(hero.hp()).isEqualTo(20);
        hero.takeDamage(20);
        assertThat(skirmish.effects().heal(hero, 10)).isZero();
        assertThat(hero.isDying()).isTrue();
        assertThat(hero.deathSave(20, 0).revived()).isFalse();
    }

    @Test
    void theFirstOfActionAndBonusActionTakesTheOther() {
        TurnResources byAction = new TurnResources(SPEED, 0, true);
        byAction.spendAction();
        assertThat(byAction.bonus()).isFalse();
        TurnResources byBonus = new TurnResources(SPEED, 0, true);
        byBonus.spendBonus();
        assertThat(byBonus.action()).isFalse();
        TurnResources both = new TurnResources(SPEED, 0);
        both.spendAction();
        assertThat(both.bonus()).isTrue();
        both.spendBonus();
        assertThat(both.action()).isFalse();
    }

    /** What a Haste gives is "an additional action": none for one that took its Bonus Action, and one more attack for one that attacks. */
    @Test
    void theBonusActionTakesTheActionOfAHasteAsWell() {
        TurnResources byBonus = new TurnResources(SPEED, 1, true);
        byBonus.spendBonus();
        assertThat(byBonus.extraAttackActions()).isZero();
        TurnResources byAction = new TurnResources(SPEED, 1, true);
        byAction.spendAction();
        assertThat(byAction.extraAttackActions()).isEqualTo(1);
        TurnResources both = new TurnResources(SPEED, 1);
        both.spendBonus();
        assertThat(both.extraAttackActions()).isEqualTo(1);
    }

    /**
     * A smite is cast on a hit, while the attack is still being resolved and its action not yet counted as spent. A paladin with one of the
     * two has begun on its action all the same: it strikes twice and smites nobody, and its slot and its free smite are left.
     */
    @ParameterizedTest
    @CsvSource({"false, 0", "false, 1", "true, 0", "true, 1"})
    void aPaladinUnderTheBreathStrikesAndDoesNotSmite(boolean slowed, int freeOnes) {
        AttackProfile sword = AttackProfile.builder("Sword", AttackKind.MELEE, 100, Dice.of(0, 1, 5), DamageType.SLASHING).build();
        Combatant paladin = new Combatant(Skirmish.spec("paladin", Side.PARTY, 40, at(5, 6)).attacks(List.of(sword)).extraAttacks(1)
                .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 1)), List.of(), List.of(), false))
                .features(List.of(DivineSmiteFeature::new))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.FREE_DIVINE_SMITE, freeOnes))).build());
        if (slowed) {
            paladin.applyEffect(limited(WORM, Limits.NONE.withActionOrBonus()));
        }
        List<Integer> dealt = new ArrayList<>();
        TurnPolicy strikes = api -> {
            dealt.add(api.attack(worm, sword).orElseThrow());
            dealt.add(api.attack(worm, sword).orElseThrow());
            assertThat(api.resources().bonus()).isFalse();
        };
        Encounter fight = Encounter.builder(OPEN, List.of(paladin, worm), new LabeledRandom(1))
                .policyFor(c -> c == paladin ? strikes : TurnPolicy.IDLE).build();
        fight.rollInitiative();
        fight.runRound();

        assertThat(dealt.getFirst() > 5).as("the first hit carries a smite").isEqualTo(!slowed);
        assertThat(dealt.getLast()).isEqualTo(5);
        assertThat(paladin.resourceCount(ResourceIds.FREE_DIVINE_SMITE)).isEqualTo(slowed ? freeOnes : 0);
        assertThat(paladin.availableSlotLevels().isEmpty()).as("the slot is spent").isEqualTo(!slowed && freeOnes == 0);
    }

    @Test
    void anEncounterGivesACreatureUnderTheBreathOneOfTheTwo() {
        hero.applyEffect(limited(WORM, Limits.NONE.withActionOrBonus()));
        boolean[] bonusLeft = {true};
        TurnPolicy dashes = api -> {
            assertThat(api.dash()).isTrue();
            bonusLeft[0] = api.resources().bonus();
        };
        Encounter fight = Encounter.builder(OPEN, List.of(hero, worm), new LabeledRandom(1)).policyFor(c -> c == hero ? dashes : TurnPolicy.IDLE).build();
        fight.rollInitiative();
        fight.runRound();
        assertThat(bonusLeft[0]).isFalse();
    }

    // ---- the next attack roll ------------------------------------------------------------------------

    @ParameterizedTest
    @EnumSource(value = Limits.NextAttack.class, names = {"NOTHING", "FROM_ITS_SOURCE_WITH_ADVANTAGE"}, mode = EnumSource.Mode.EXCLUDE)
    void whatWaitsForTheNextAttackRollIsUsedUpByIt(Limits.NextAttack what) {
        boolean own = what != Limits.NextAttack.AGAINST_IT_WITH_ADVANTAGE;
        Circumstances expected = what == Limits.NextAttack.OWN_WITH_DISADVANTAGE
                ? Circumstances.disadvantageIf(true) : Circumstances.advantageIf(true);
        // From two creatures: one roll takes both.
        hero.applyEffect(limited(WORM, Limits.NONE.withNextAttack(what)));
        hero.applyEffect(limited("other", Limits.NONE.withNextAttack(what)));

        // A roll the other way round leaves it where it is.
        assertThat(own ? rollOf(other, hero) : rollOf(hero, other)).isEqualTo(Circumstances.NONE);
        Circumstances thisRoll = own ? rollOf(hero, other) : rollOf(other, hero);
        Circumstances theNext = own ? rollOf(hero, other) : rollOf(other, hero);
        assertThat(List.of(thisRoll, theNext)).containsExactly(expected, Circumstances.NONE);
        assertThat(hero.effects().active()).isEmpty();
    }

    /** One that waits for the roll of whoever caused it: each takes its own, and nobody the other's. */
    @Test
    void whatWaitsForItsSourceIsLeftByEverybodyElse() {
        hero.applyEffect(limited(WORM, Limits.NONE.withNextAttack(Limits.NextAttack.FROM_ITS_SOURCE_WITH_ADVANTAGE)));
        assertThat(List.of(rollOf(other, hero), rollOf(hero, worm), rollOf(worm, hero), rollOf(worm, hero)))
                .containsExactly(Circumstances.NONE, Circumstances.NONE, Circumstances.advantageIf(true), Circumstances.NONE);
        assertThat(hero.effects().active()).isEmpty();
    }

    @Test
    void aMissUsesItUpAndSoDoesASpellAttack() {
        AttackProfile wild = AttackProfile.builder("Wild", AttackKind.MELEE, -100, Dice.of(0, 1, 1), DamageType.SLASHING).build();
        hero.applyEffect(limited(WORM, Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_DISADVANTAGE)));
        skirmish.turnOf(hero, SPEED).attack(worm, wild);
        assertThat(hero.effects().active()).isEmpty();

        Combatant mage = new Combatant(Skirmish.spec("mage", Side.PARTY, 40, at(5, 7))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(SpellCatalog.FIRE_BOLT), List.of(), false)).build());
        mage.applyEffect(limited(WORM, Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_DISADVANTAGE)));
        Skirmish.on(OPEN, mage, worm).turnOf(mage, SPEED).castSpell(SpellCatalog.FIRE_BOLT, worm);
        assertThat(mage.effects().active()).isEmpty();
    }

    @Test
    void anEffectThatWaitsForARollDoesNothingElse() {
        Limits slows = Limits.NONE.withSpeed(Limits.Speed.ZERO);
        assertThatThrownBy(() -> slows.withNextAttack(Limits.NextAttack.OWN_WITH_ADVANTAGE)).isInstanceOf(IllegalArgumentException.class);
        EffectSpec poisons = EffectSpec.of(WORM, BITE, Ending.OPEN, Condition.POISONED);
        Limits waits = Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_ADVANTAGE);
        assertThatThrownBy(() -> poisons.limiting(waits)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- concentration ------------------------------------------------------------------------------

    @Test
    void aHeroThatIsParalyzedByAMonsterLosesItsConcentration() {
        Combatant mage = new Combatant(Skirmish.spec("mage", Side.PARTY, 40, at(5, 7))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(2, 1)), List.of(), List.of(SpellCatalog.HOLD_PERSON), false))
                .build());
        Combatant held = new Combatant(Skirmish.spec("held", Side.ENEMY, 40, at(8, 7)).saveBonuses(Map.of(Ability.WIS, -1000)).build());
        Skirmish fight = Skirmish.on(OPEN, mage, held, worm);
        fight.turnOf(mage, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);
        assertThat(held.hasCondition(Condition.PARALYZED)).isTrue();

        new Riders(new Rolls(fight.ctx()), fight.effects(), fight.resolvers().concentration(), new ForcedMovement(fight.ctx(), fight.effects()), null)
                .impose(mage, EffectSpec.of(WORM, "Touch", Ending.startOfTurnOf(WORM), Condition.PARALYZED));

        assertThat(mage.concentratingOn()).isNull();
        assertThat(held.hasCondition(Condition.PARALYZED)).isFalse();
        assertThat(fight.events()).endsWith(
                ConditionChange.gained("mage", Condition.PARALYZED, WORM, "Touch"),
                new CombatEvent.ConcentrationBroken("mage"),
                ConditionChange.lost("held", Condition.PARALYZED, "mage", ConditionChange.ENDED));
    }
}
