package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.content.feature.StunningStrikeFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** What a monster's hit and a failed save against its actions do beyond damage, once a stat block says so. */
class RidersTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final String HERO = "hero";
    private static final String BEAST = "beast";
    private static final String BITE = "Bite";
    private static final String ROAR = "Roar";
    private static final int ALWAYS = 1000;
    private static final int NEVER = -1000;

    private static final Rider PRONE = Rider.of(Condition.PRONE, Until.OPEN);
    private static final Rider.Save CON_10 = new Rider.Save(Ability.CON, 10);

    private static AttackProfile bite(Rider... riders) {
        return AttackProfile.builder(BITE, AttackKind.MELEE, 20, Dice.of(0, 1, 5), DamageType.PIERCING).onHit(riders).build();
    }

    private static Rider grip(int limbs, String sparedFrom, Condition... conditions) {
        return new Rider(Set.of(conditions), Until.OPEN, null,
                Limits.NONE.withHold(new Limits.Hold(17, false, 5, limbs, sparedFrom)), null, false);
    }

    private static Combatant hero(String id, int hp, int conSave, int y) {
        return new Combatant(Skirmish.spec(id, Side.PARTY, hp, at(5, y)).saveBonuses(Map.of(Ability.CON, conSave)).build());
    }

    private static Combatant beast(AttackProfile... attacks) {
        return new Combatant(Skirmish.spec(BEAST, Side.ENEMY, 100, at(6, 5)).attacks(List.of(attacks)).extraAttacks(9).build());
    }

    private static ConditionChange gained(String who, Condition c, String cause) {
        return ConditionChange.gained(who, c, BEAST, cause);
    }

    @Test
    void aRiderIsNothingNewOnlyWhenNoConditionOfItIs() {
        Rider flash = new Rider(Set.of(Condition.BLINDED, Condition.DEAFENED), Until.START_OF_SOURCE_TURN, null, Limits.NONE, null, false);
        Combatant hero = hero(HERO, 40, 0, 5);
        assertThat(flash.isNothingNewTo(hero)).isFalse();
        hero.addCondition(Condition.DEAFENED);
        assertThat(flash.isNothingNewTo(hero)).as("it would blind it").isFalse();
        hero.addCondition(Condition.BLINDED);
        assertThat(flash.isNothingNewTo(hero)).isTrue();
        // One that only limits is always something.
        assertThat(new Rider(Set.of(), Until.START_OF_SOURCE_TURN, null, Limits.NONE.withoutReactions(), null, false).isNothingNewTo(hero)).isFalse();
    }

    // ---- on a hit ----------------------------------------------------------------------------------

    @Test
    void aHitKnocksItsTargetDownAfterTheDamageAndTheLogSaysSo() {
        Combatant hero = hero(HERO, 40, 0, 5);
        Combatant beast = beast(bite(PRONE));
        Skirmish skirmish = Skirmish.on(OPEN, hero, beast);
        assertThat(skirmish.turnOf(beast, SPEED).attack(hero, bite(PRONE))).hasValue(5);
        assertThat(skirmish.events()).satisfiesExactly(
                attack -> assertThat(attack).isInstanceOf(CombatEvent.Attack.class),
                change -> assertThat(change).isEqualTo(gained(HERO, Condition.PRONE, BITE)));
    }

    @Test
    void aMissDoesNothingBeyondDamage() {
        Combatant hero = hero(HERO, 40, 0, 5);
        AttackProfile wild = AttackProfile.builder(BITE, AttackKind.MELEE, -100, Dice.of(0, 1, 5), DamageType.PIERCING).onHit(PRONE).build();
        Combatant beast = beast(wild);
        assertThat(Skirmish.on(OPEN, hero, beast).turnOf(beast, SPEED).attack(hero, wild)).hasValue(0);
        assertThat(hero.hasCondition(Condition.PRONE)).isFalse();
    }

    @Test
    void anOpportunityAttackAndALegendaryAttackDoItToo() {
        Combatant walker = hero(HERO, 40, 0, 5);
        Combatant beast = beast(bite(PRONE));
        Skirmish skirmish = Skirmish.on(OPEN, walker, beast);
        assertThat(skirmish.turnOf(walker, SPEED).move(route(at(5, 5), at(4, 5)))).isEqualTo(MoveOutcome.STOPPED);
        assertThat(walker.position()).isEqualTo(at(5, 5));
        assertThat(walker.hasCondition(Condition.PRONE)).isTrue();

        Combatant other = hero("other", 40, 0, 6);
        Skirmish.on(OPEN, other, beast).resolvers().weapons().resolve(beast, other, bite(PRONE), WeaponAttackResolver.Source.LEGENDARY);
        assertThat(other.hasCondition(Condition.PRONE)).isTrue();
    }

    @Test
    void aTargetTheHitDropsGetsNothing() {
        Combatant hero = hero(HERO, 5, 0, 5);
        Combatant beast = beast(bite(PRONE));
        Skirmish skirmish = Skirmish.on(OPEN, hero, beast);
        skirmish.turnOf(beast, SPEED).attack(hero, bite(PRONE));
        assertThat(hero.isDying()).isTrue();
        assertThat(skirmish.of(ConditionChange.class)).isEmpty();
    }

    @Test
    void poisonUntilTheStartOfTheStingersTurnAndPoisonUntilTheEndOfTheVictimsAreAnchoredToTheRightCreature() {
        Map<Until, Ending> endings = Map.of(
                Until.START_OF_SOURCE_TURN, Ending.startOfTurnOf(BEAST), Until.END_OF_SOURCE_TURN, Ending.endOfTurnOf(BEAST),
                Until.START_OF_TARGET_TURN, Ending.startOfTurnOf(HERO), Until.END_OF_TARGET_TURN, Ending.endOfTurnOf(HERO),
                Until.END_OF_THIS_TURN, Ending.END_OF_THIS_TURN, Until.MINUTE, new Ending.Rounds(10), Until.OPEN, Ending.OPEN);
        assertThat(endings).hasSize(Until.values().length);
        endings.forEach((until, ending) -> {
            Combatant hero = hero(HERO, 40, 0, 5);
            Combatant beast = beast(bite());
            Skirmish.on(OPEN, hero, beast).turnOf(beast, SPEED).attack(hero, bite(Rider.of(Condition.POISONED, until)));
            assertThat(hero.effects().active()).singleElement()
                    .satisfies(e -> assertThat(e.spec()).isEqualTo(EffectSpec.of(BEAST, BITE, ending, Condition.POISONED)));
        });
    }

    /** The ghoul's claw. One d20 is drawn, from a stream of its own, whether or not it comes off. */
    @Test
    void aHitThatAsksForASaveDoesNothingOnASuccessAndRollsItOnce() {
        for (int bonus : new int[] {ALWAYS, NEVER}) {
            Combatant hero = hero(HERO, 40, bonus, 5);
            AttackProfile claw = bite(
                    Rider.of(Condition.PARALYZED, Until.END_OF_TARGET_TURN).after(CON_10), Rider.of(Condition.POISONED, Until.MINUTE).after(CON_10));
            Combatant beast = beast(claw);
            Skirmish skirmish = Skirmish.on(OPEN, hero, beast);
            skirmish.turnOf(beast, SPEED).attack(hero, claw);
            assertThat(hero.conditionList()).isEqualTo(bonus == ALWAYS ? List.of() : List.of(Condition.PARALYZED, Condition.POISONED));

            String label = "beast:Bite:rider:hero:save";
            var untouched = new LabeledRandom(Skirmish.SEED).stream(label);
            Dice.rollD20(untouched);
            assertThat(skirmish.ctx().rng().stream(label).next()).isEqualTo(untouched.next());
        }
    }

    @Test
    void aCreatureImmuneToAllOfItMakesNoSaveAndOneImmuneToPartTakesTheRest() {
        Combatant immune = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).conditionImmunities(Set.of(Condition.PARALYZED)).build());
        AttackProfile claw = bite(Rider.of(Condition.PARALYZED, Until.END_OF_TARGET_TURN).after(CON_10), PRONE);
        Combatant beast = beast(claw);
        Skirmish skirmish = Skirmish.on(OPEN, immune, beast);
        skirmish.turnOf(beast, SPEED).attack(immune, claw);
        assertThat(immune.conditionList()).containsExactly(Condition.PRONE);
        String label = "beast:Bite:rider:hero:save";
        assertThat(skirmish.ctx().rng().next(label)).isEqualTo(new LabeledRandom(Skirmish.SEED).next(label));
    }

    @Test
    void whatComesToTheAttackerIsOnTheAttackerUntilTheTurnIsOver() {
        Rider edge = new Rider(Set.of(), Until.END_OF_THIS_TURN, null,
                Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_ADVANTAGE), null, true);
        Combatant hero = hero(HERO, 40, 0, 5);
        Combatant beast = beast(bite(edge));
        Skirmish skirmish = Skirmish.on(OPEN, hero, beast);
        skirmish.effects().turnStarts(beast);
        skirmish.turnOf(beast, SPEED).attack(hero, bite(edge));
        assertThat(hero.effects().active()).isEmpty();
        assertThat(new Rolls(skirmish.ctx()).attackCircumstances(beast, hero)).isEqualTo(Circumstances.advantageIf(true));

        skirmish.turnOf(beast, SPEED).attack(hero, bite(edge));
        skirmish.effects().turnEnds(beast);
        assertThat(beast.effects().active()).isEmpty();
    }

    /** A monk's hit drops one ogre and leaves the other standing: it spends its Focus Point to stun the second alone. */
    @Test
    void whatAFeatureDoesOnAHitIsNotDoneToATargetTheHitDropped() {
        AttackProfile fist = Skirmish.melee("Unarmed Strike", 5, 5);
        Combatant monk = new Combatant(Skirmish.spec("monk", Side.PARTY, 40, at(6, 6)).attacks(List.of(fist)).extraAttacks(1)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.FOCUS, 2))).features(List.of(StunningStrikeFeature::new)).build());
        Combatant frail = new Combatant(Skirmish.spec("frail", Side.ENEMY, 5, at(5, 6)).saveBonuses(Map.of(Ability.CON, NEVER)).build());
        Combatant sturdy = new Combatant(Skirmish.spec("sturdy", Side.ENEMY, 40, at(7, 6)).saveBonuses(Map.of(Ability.CON, NEVER)).build());
        TurnApi turn = Skirmish.on(OPEN, monk, frail, sturdy).turnOf(monk, SPEED);

        assertThat(turn.attack(frail, fist)).hasValue(5);
        assertThat(frail.isDying()).isTrue();
        assertThat(monk.resourceCount(ResourceIds.FOCUS)).isEqualTo(2);
        assertThat(turn.attack(sturdy, fist)).hasValue(5);
        assertThat(monk.resourceCount(ResourceIds.FOCUS)).isEqualTo(1);
        assertThat(sturdy.hasCondition(Condition.STUNNED)).isTrue();
    }

    @Test
    void aHitThatDropsItsTargetGivesTheAttackerWhatIsItsAndTheTargetNothing() {
        Rider edge = new Rider(Set.of(), Until.END_OF_THIS_TURN, null,
                Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_ADVANTAGE), null, true);
        Combatant frail = hero(HERO, 5, 0, 5);
        Combatant sturdy = hero("sturdy", 40, 0, 6);
        AttackProfile rapier = bite(PRONE, edge);
        Combatant captain = beast(rapier);
        Skirmish skirmish = Skirmish.on(OPEN, frail, sturdy, captain);
        skirmish.turnOf(captain, SPEED).attack(frail, rapier);
        assertThat(frail.isConscious()).isFalse();
        assertThat(frail.effects().active()).isEmpty();
        assertThat(new Rolls(skirmish.ctx()).attackCircumstances(captain, sturdy)).isEqualTo(Circumstances.advantageIf(true));
    }

    // ---- limbs --------------------------------------------------------------------------------------

    @Test
    void anAttackHoldsAsManyCreaturesAsItHasLimbs() {
        AttackProfile pincer = bite(grip(2, null, Condition.GRAPPLED));
        Combatant beast = beast(pincer);
        List<Combatant> heroes = Stream.of(4, 5, 6).map(y -> hero("hero " + y, 40, 0, y)).toList();
        Skirmish skirmish = Skirmish.on(OPEN, heroes.get(0), heroes.get(1), heroes.get(2), beast);
        TurnApi turn = skirmish.turnOf(beast, SPEED);
        heroes.forEach(h -> assertThat(turn.attack(h, pincer)).hasValue(5));
        assertThat(heroes).extracting(Combatant::isHeld).containsExactly(true, true, false);
        assertThat(heroes).extracting(Combatant::hp).containsOnly(35);

        // A limb that lets go is free for the next.
        skirmish.applier().deal(beast, heroes.get(0), Damage.of(DamageType.FORCE, 35));
        turn.attack(heroes.get(2), pincer);
        assertThat(heroes.get(2).isHeld()).isTrue();
    }

    @Test
    void aSecondBiteOnTheCreatureHeldChangesNothingAndABiteHoldsOneCreature() {
        AttackProfile jaws = bite(grip(1, null, Condition.GRAPPLED, Condition.RESTRAINED));
        Combatant beast = beast(jaws);
        Combatant first = hero("first", 40, 0, 4);
        Combatant second = hero("second", 40, 0, 6);
        Skirmish skirmish = Skirmish.on(OPEN, first, second, beast);
        TurnApi turn = skirmish.turnOf(beast, SPEED);
        turn.attack(first, jaws);
        turn.attack(first, jaws);
        turn.attack(second, jaws);
        assertThat(first.effects().active()).hasSize(1);
        assertThat(second.effects().active()).isEmpty();
        assertThat(skirmish.of(ConditionChange.class)).containsExactly(
                gained("first", Condition.GRAPPLED, BITE), gained("first", Condition.RESTRAINED, BITE));
    }

    @Test
    void anAttackTheHeldCreatureIsSparedFromCannotBeAimedAtIt() {
        AttackProfile jaws = bite(grip(1, "Tail", Condition.GRAPPLED));
        AttackProfile tail = Skirmish.melee("Tail", 10, 7);
        Combatant beast = beast(jaws, tail);
        Combatant held = hero("held", 40, 0, 4);
        Combatant free = hero("free", 40, 0, 6);
        Combatant itsMate = new Combatant(Skirmish.spec("mate", Side.ENEMY, 100, at(4, 5)).attacks(List.of(jaws, tail)).build());
        Skirmish skirmish = Skirmish.on(OPEN, held, free, beast, itsMate);
        TurnApi turn = skirmish.turnOf(beast, SPEED);
        turn.attack(held, jaws);
        assertThat(turn.attack(held, tail)).isEmpty();
        assertThat(held.hp()).isEqualTo(35);
        assertThat(turn.attack(free, tail)).hasValue(7);
        assertThat(turn.attack(held, jaws)).hasValue(5);
        assertThat(skirmish.turnOf(itsMate, SPEED).attack(held, tail)).as("the tail of another").hasValue(7);
    }

    // ---- on a failed save ------------------------------------------------------------------------------

    private static SaveAction roar(Dice damage, Rider... riders) {
        return new SaveAction(ROAR, SaveAction.Cost.ACTION, new Area.Emanation(30), Ability.CON, 15, damage, damage == null ? null : DamageType.THUNDER,
                List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(riders), null, null);
    }

    private static Combatant roaring(SaveAction action) {
        return new Combatant(Skirmish.spec(BEAST, Side.ENEMY, 100, at(6, 5)).saveActions(List.of(action)).build());
    }

    @Test
    void whoFailsTheSaveAndStillStandsGetsTheRestAfterAllTheDamage() {
        SaveAction roar = roar(Dice.of(0, 1, 10), PRONE);
        Combatant falls = hero("falls", 10, NEVER, 4);
        Combatant stands = hero("stands", 40, NEVER, 5);
        Combatant saves = hero("saves", 40, ALWAYS, 6);
        Combatant beast = roaring(roar);
        Skirmish skirmish = Skirmish.on(OPEN, falls, stands, saves, beast);

        assertThat(skirmish.turnOf(beast, SPEED).useSaveAction(roar, beast.position())).hasValue(25);

        assertThat(falls.isDying()).isTrue();
        assertThat(stands.conditionList()).containsExactly(Condition.PRONE);
        assertThat(saves.conditionList()).isEmpty();
        assertThat(skirmish.events()).containsExactly(
                new CombatEvent.Down("falls"),
                new CombatEvent.AbilityUse(BEAST, ROAR, "action", 3, 25, 25),
                gained("stands", Condition.PRONE, ROAR));
    }

    @Test
    void anActionWithoutDamageDealsNoneAndRollsNone() {
        SaveAction roar = roar(null, Rider.of(Condition.FRIGHTENED, Until.START_OF_SOURCE_TURN));
        Combatant fails = hero("fails", 40, NEVER, 4);
        Combatant saves = hero("saves", 40, ALWAYS, 5);
        Combatant beast = roaring(roar);
        Skirmish skirmish = Skirmish.on(OPEN, fails, saves, beast);

        assertThat(skirmish.turnOf(beast, SPEED).useSaveAction(roar, beast.position())).hasValue(0);

        assertThat(roar.averageDamageTo(fails)).isZero();
        assertThat(fails.hp() + saves.hp()).isEqualTo(80);
        assertThat(skirmish.events()).containsExactly(
                new CombatEvent.AbilityUse(BEAST, ROAR, "action", 2, 0, 0), gained("fails", Condition.FRIGHTENED, ROAR));
    }

    @Test
    void aSaveActionNeedsDamageOrSomethingToDo() {
        assertThatThrownBy(() -> roar(null)).isInstanceOf(IllegalArgumentException.class);
        Rider withASave = PRONE.after(CON_10);
        assertThatThrownBy(() -> roar(null, withASave)).isInstanceOf(IllegalArgumentException.class);
        Set<Condition> none = Set.of();
        assertThatThrownBy(() -> new Rider(none, Until.OPEN, null, Limits.NONE, null, false)).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- what ends with the power to act -------------------------------------------------------------

    /** Counts how often its owner's features are told that it cannot act any more. */
    private static final class Told implements Feature {
        private int times;

        @Override
        public String id() {
            return "told";
        }

        @Override
        public void onIncapacitated(Combatant self) {
            times++;
        }
    }

    @ParameterizedTest
    @CsvSource({"STUNNED, 5, true", "PARALYZED, 5, true", "RESTRAINED, 5, false", "RESTRAINED, 40, true"})
    void aFeatureIsToldWhenItsOwnerCannotActAnyMore(Condition condition, int damage, boolean isTold) {
        Told told = new Told();
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5)).features(List.of(() -> told)).build());
        AttackProfile bite = AttackProfile.builder(BITE, AttackKind.MELEE, 20, Dice.of(0, 1, damage), DamageType.PIERCING)
                .onHit(Rider.of(condition, Until.OPEN)).build();
        Combatant beast = beast(bite);
        assertThat(Skirmish.on(OPEN, hero, beast).turnOf(beast, SPEED).attack(hero, bite)).hasValue(damage);
        assertThat(told.times > 0).isEqualTo(isTold);
    }
}
