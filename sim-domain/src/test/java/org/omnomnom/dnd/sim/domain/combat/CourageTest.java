package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveResult;
import org.omnomnom.dnd.sim.domain.combat.Limits.Compulsion;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.AbilityUse;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.AuraOfProtectionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.CountercharmFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SelfRestorationFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/** What heroes have against fear, charm and poison: Mindless Rage, the paladin's auras, Self-Restoration and Countercharm. */
class CourageTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final String DRAGON = "dragon";
    private static final String HERO = "hero";
    private static final String PALADIN = "paladin";
    private static final String BARD = "bard";
    private static final String FEAR = "Fear";
    private static final String TAG = "tag";
    private static final int SPEED = 30;
    private static final int NEVER = -1000;
    private static final int LEVEL = 17;

    private static final Rider TERRIFIED =
            new Rider(Set.of(Condition.FRIGHTENED), Until.MINUTE, null, Limits.NONE.compelling(Compulsion.FLIGHT), null, false);
    private static final SaveAction TERROR = word(FEAR, SpellMark.heldAt(3), TERRIFIED);
    private static final AbilityUse COUNTERCHARM = AbilityUse.harmless(BARD, "Countercharm", AbilityUse.REACTION);
    private static final AbilityUse INDOMITABLE = AbilityUse.harmless(HERO, "Indomitable", AbilityUse.NO_COST);
    private static final AbilityUse RESTORED = AbilityUse.harmless(HERO, "Self-Restoration", AbilityUse.NO_COST);

    private static SaveAction word(String name, SpellMark mark, Rider... onFail) {
        return new SaveAction(name, Cost.ACTION, new Area.Emanation(60), Ability.WIS, 15, null, null, List.of(), false, false, new Usage.AtWill(),
                List.of(onFail), null, mark);
    }

    private static CombatantSpec.Builder heroSpec(String id, Cell at, Feature... features) {
        return Skirmish.spec(id, Side.PARTY, 100, at).saveBonuses(Map.of(Ability.WIS, NEVER))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, 1), ResourceSpec.longRest(ResourceIds.INDOMITABLE, 3)))
                .features(List.of(features).stream().map(FeatureFactory::shared).toList());
    }

    private static Combatant hero(String id, Cell at, Feature... features) {
        return new Combatant(heroSpec(id, at, features).build());
    }

    private static Combatant paladin(Cell at) {
        return hero(PALADIN, at, new AuraOfProtectionFeature(Set.of(Condition.CHARMED, Condition.FRIGHTENED)));
    }

    private static Combatant dragon(Cell at, SaveAction... actions) {
        // A Dexterity of 100 puts its initiative above anything a hero can roll.
        return new Combatant(Skirmish.spec(DRAGON, Side.ENEMY, 300, at).abilities(AbilityScores.of(10, 100, 10, 10, 10, 10))
                .saveActions(List.of(actions)).build());
    }

    private static EffectSpec from(String name, Condition... conditions) {
        return EffectSpec.of(DRAGON, name, new Ending.Rounds(10), conditions);
    }

    private static void frighten(Skirmish skirmish, Combatant... whom) {
        for (Combatant c : whom) {
            skirmish.effects().apply(c, TERRIFIED.effect(skirmish.ctx().roster().find(DRAGON).orElseThrow(), FEAR, c));
        }
    }

    /** Nobody has drawn from this stream. */
    private static void assertUntouched(Skirmish skirmish, String stream) {
        assertThat(skirmish.ctx().rng().next(stream)).as(stream).isEqualTo(new LabeledRandom(Skirmish.SEED).next(stream));
    }

    // ---- the auras -----------------------------------------------------------------------------------

    /** Of three in the area the two within 10 ft of the paladin are no targets of it and roll nothing; the third fears as it would alone. */
    @Test
    void whoStandsInTheAuraIsNotFrightenedAndMakesNoSave() {
        Combatant paladin = paladin(at(8, 5));
        Combatant near = hero("near", at(10, 5));
        Combatant far = hero("far", at(11, 5));
        Combatant dragon = dragon(at(5, 5), TERROR);
        Skirmish skirmish = Skirmish.on(OPEN, paladin, near, far, dragon);
        TurnApi turn = skirmish.turnOf(dragon, SPEED);

        assertThat(turn.saveActionVictims(TERROR, dragon.position())).containsExactly(far);
        assertThat(turn.useSaveAction(TERROR, dragon.position())).isPresent();

        assertThat(skirmish.events()).containsExactly(ConditionChange.gained("far", Condition.FRIGHTENED, DRAGON, FEAR),
                new CombatEvent.SpellCast(DRAGON, FEAR, 3, 1, 0, 0, 0));
        assertUntouched(skirmish, "dragon:Fear:near:save");
        assertUntouched(skirmish, "dragon:Fear:paladin:save");
    }

    /** With nobody to catch there is nothing to use it on. */
    @Test
    void anActionThatOnlyFrightensHasNoTargetAmongThem() {
        Combatant dragon = dragon(at(5, 5), TERROR);
        Skirmish skirmish = Skirmish.on(OPEN, paladin(at(8, 5)), dragon);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(TERROR, dragon.position())).isEmpty();
        assertThat(skirmish.events()).isEmpty();
        assertThat(dragon.concentratingOn()).isNull();
    }

    /** What hurts, pushes or does anything else beside the fright asks everybody for a save. */
    @Test
    void anActionThatDoesMoreCatchesThemAll() {
        Combatant dragon = dragon(at(5, 5));
        Combatant paladin = paladin(at(8, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin, dragon);
        Rider fright = Rider.of(Condition.FRIGHTENED, Until.MINUTE);
        SaveAction hurts = new SaveAction("Roar", Cost.ACTION, new Area.Emanation(60), Ability.WIS, 15, Dice.of(0, 1, 5), DamageType.THUNDER,
                List.of(), false, false, new Usage.AtWill(), List.of(fright), null, null);
        SaveAction pushes = word("Gust", null, Rider.of(Condition.FRIGHTENED, Until.MINUTE).moving(new ForcedMove(ForcedMove.Way.AWAY, 10)));
        SaveAction slows = word("Chill", null, fright, new Rider(Set.of(), Until.MINUTE, null, Limits.NONE.withSpeed(Limits.Speed.HALVED), null, false));
        SaveAction laterOn = word("Doom", SpellMark.at(1).hurtingLater(new ExtraDamage(Dice.of(0, 1, 9), DamageType.NECROTIC)), fright);
        for (SaveAction action : List.of(hurts, pushes, slows, laterOn)) {
            assertThat(action.passesOver(paladin)).as(action.name()).isFalse();
        }
        assertThat(word("Scare", null, fright, fright).passesOver(paladin)).isTrue();
        assertThat(word("Scare", null, fright, Rider.of(Condition.POISONED, Until.MINUTE)).passesOver(paladin)).isFalse();
        assertThat(skirmish.events()).isEmpty();
    }

    /** "that condition has no effect on that ally while there": it is there again outside, and nothing of that is an event. */
    @Test
    void whoWalksInFearsNothingUntilItWalksOut() {
        Combatant hero = hero(HERO, at(11, 5));
        Combatant dragon = dragon(at(5, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin(at(8, 5)), hero, dragon);
        frighten(skirmish, hero);
        int events = skirmish.events().size();
        assertThat(hero.hasCondition(Condition.FRIGHTENED)).isTrue();
        assertThat(MovementRules.fearedBy(skirmish.ctx(), hero)).containsExactly(dragon);

        hero.setPosition(at(10, 5));
        assertThat(hero.hasCondition(Condition.FRIGHTENED)).isFalse();
        assertThat(hero.conditionList()).isEmpty();
        assertThat(hero.effects().compelling(Compulsion.FLIGHT)).as("nor does it run").isEmpty();
        assertThat(MovementRules.fearedBy(skirmish.ctx(), hero)).isEmpty();
        assertThat(hero.effects().sustainedBy(DRAGON)).as("no spell held it").isFalse();
        assertThat(hero.effects().active()).hasSize(1);

        hero.setPosition(at(11, 5));
        assertThat(hero.conditionList()).containsExactly(Condition.FRIGHTENED);
        assertThat(hero.effects().compelling(Compulsion.FLIGHT)).hasSize(1);
        assertThat(skirmish.events()).hasSize(events);
    }

    /** The spell runs on while its only victim stands in the aura, so its caster goes on concentrating on it. */
    @Test
    void aSpellWithoutEffectForNowIsStillHeld() {
        Combatant hero = hero(HERO, at(12, 5));
        Combatant dragon = dragon(at(5, 5), TERROR);
        Skirmish skirmish = Skirmish.on(OPEN, paladin(at(8, 5)), hero, dragon);
        skirmish.turnOf(dragon, SPEED).useSaveAction(TERROR, dragon.position());
        hero.setPosition(at(9, 5));
        assertThat(hero.hasCondition(Condition.FRIGHTENED)).isFalse();
        assertThat(hero.effects().sustainedBy(DRAGON)).isTrue();
        skirmish.resolvers().concentration().afterADeedOf(dragon);
        assertThat(dragon.concentratingOn()).isEqualTo(FEAR);
        skirmish.applier().deal(hero, dragon, Damage.of(DamageType.FIRE, 299));
        assertThat(dragon.concentratingOn()).isNull();
        assertThat(skirmish.of(ConditionChange.class)).last().isEqualTo(ConditionChange.lost(HERO, Condition.FRIGHTENED, DRAGON, ConditionChange.ENDED));
        assertThat(hero.effects().active()).isEmpty();
    }

    /** "The aura is inactive while you have the Incapacitated condition", and there is none of an enemy, nor of one that is not in the fight. */
    @ParameterizedTest
    @ValueSource(strings = {"incapacitated", "asleep", "down", "an enemy", "without courage"})
    void withoutAPaladinThatCanActThereIsNoAura(String why) {
        Combatant paladin = switch (why) {
            case "an enemy" -> new Combatant(Skirmish.spec(PALADIN, Side.ENEMY, 100, at(8, 5))
                    .features(List.of(() -> new AuraOfProtectionFeature(Set.of(Condition.FRIGHTENED)))).build());
            case "without courage" -> hero(PALADIN, at(8, 5), new AuraOfProtectionFeature(Set.of(Condition.CHARMED)));
            default -> paladin(at(8, 5));
        };
        Combatant hero = hero(HERO, at(9, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin, hero, dragon(at(5, 5)));
        switch (why) {
            case "incapacitated" -> paladin.addCondition(Condition.INCAPACITATED);
            case "asleep" -> paladin.addCondition(Condition.UNCONSCIOUS);
            case "down" -> paladin.setHp(0);
            default -> {
                // an enemy or without courage: built above, and nothing more happens to it
            }
        }
        assertThat(hero.isImmuneTo(Condition.FRIGHTENED)).isFalse();
        frighten(skirmish, hero);
        assertThat(hero.hasCondition(Condition.FRIGHTENED)).isTrue();
    }

    /** Whoever is sent away is in nobody's aura, though the cell it will come back to is. */
    @Test
    void whoIsAwayIsNotInTheAura() {
        Combatant hero = hero(HERO, at(9, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin(at(8, 5)), hero, dragon(at(5, 5)));
        assertThat(hero.isImmuneTo(Condition.FRIGHTENED)).isTrue();
        skirmish.effects().apply(hero, from("Banish", Condition.INCAPACITATED).limiting(Limits.NONE.sendingAway()));
        assertThat(hero.isImmuneTo(Condition.FRIGHTENED)).isFalse();
    }

    /** The paladin itself is in it, wherever it goes: a fright that came over it while it could not act is gone as soon as it can. */
    @Test
    void aPaladinThatComesToIsNotFrightened() {
        Combatant paladin = paladin(at(8, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin, dragon(at(5, 5)));
        paladin.addCondition(Condition.STUNNED);
        frighten(skirmish, paladin);
        assertThat(paladin.conditionList()).containsExactlyInAnyOrder(Condition.STUNNED, Condition.FRIGHTENED);
        paladin.removeCondition(Condition.STUNNED);
        assertThat(paladin.conditionList()).isEmpty();
        assertThat(skirmish.ctx().roster().wards(paladin, at(20, 5), Condition.FRIGHTENED)).isTrue();
    }

    /** Of a curse with two conditions the one that nothing keeps off is felt, and all else that it does with it. */
    @Test
    void anEffectWithAnotherConditionIsFeltWithoutThisOne() {
        Combatant hero = hero(HERO, at(12, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin(at(8, 5)), hero, dragon(at(5, 5)));
        skirmish.effects().apply(hero, from("Curse", Condition.CHARMED, Condition.POISONED).limiting(Limits.NONE.withoutHealing().withSpeed(Limits.Speed.ZERO)));
        skirmish.effects().apply(hero, from("Gloom", Condition.CHARMED).limiting(Limits.NONE.withoutReactions().withSpeed(new Limits.Speed.Slower(10))));
        assertThat(Conditions.canReact(hero)).isFalse();
        hero.setPosition(at(9, 5));
        assertThat(hero.conditionList()).containsExactly(Condition.POISONED);
        assertThat(hero.effects().keepsFromHealing()).isTrue();
        assertThat(hero.effects().slowed(SPEED)).isZero();
        assertThat(Conditions.canReact(hero)).as("Gloom gives nothing but charm").isTrue();
        skirmish.effects().endConditions(hero, Set.of(Condition.POISONED), ConditionChange.ENDED);
        assertThat(hero.effects().slowed(SPEED)).isEqualTo(SPEED);
        assertThat(hero.effects().keepsFromHealing()).isFalse();
        skirmish.effects().apply(hero, from("Mud").limiting(Limits.NONE.withSpeed(new Limits.Speed.Slower(5))));
        assertThat(hero.effects().slowed(SPEED)).as("of what slows it only the mud").isEqualTo(SPEED - 5);
        hero.setPosition(at(12, 5));
        assertThat(hero.conditionList()).containsExactly(Condition.CHARMED);
        assertThat(hero.effects().slowed(SPEED)).as("the curse goes on with what it has left").isZero();
    }

    /** "While Frightened, the target has the Paralyzed condition": where nothing frightens it, it moves. What else paralyses it does so there too. */
    @Test
    void whatHangsOnAFrightIsNotFeltWithoutIt() {
        Combatant hero = hero(HERO, at(12, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin(at(8, 5)), hero, dragon(at(5, 5)));
        skirmish.effects().apply(hero, from("Gaze", Condition.FRIGHTENED, Condition.PARALYZED).limiting(Limits.NONE.hangingOn(Condition.FRIGHTENED)));
        assertThat(hero.conditionList()).containsExactlyInAnyOrder(Condition.FRIGHTENED, Condition.PARALYZED);
        assertThat(Conditions.canAct(hero)).isFalse();
        hero.setPosition(at(9, 5));
        assertThat(hero.hasCondition(Condition.PARALYZED)).isFalse();
        assertThat(hero.conditionList()).isEmpty();
        assertThat(Conditions.canAct(hero)).isTrue();
        skirmish.effects().apply(hero, from("Touch", Condition.PARALYZED));
        assertThat(hero.conditionList()).containsExactly(Condition.PARALYZED);
        assertThat(Conditions.canAct(hero)).isFalse();
        hero.setPosition(at(12, 5));
        skirmish.effects().endConditions(hero, Set.of(Condition.FRIGHTENED), ConditionChange.ENDED);
        assertThat(hero.conditionList()).as("the touch is still there").containsExactly(Condition.PARALYZED);
    }

    /** A paladin that cannot act has no aura, so what hangs on its own fright holds it; another paladin beside it frees it. */
    @Test
    void anAuraThatIsOutDoesNotComeBackByItself() {
        Combatant paladin = paladin(at(8, 5));
        Combatant other = hero("other", at(20, 5), new AuraOfProtectionFeature(Set.of(Condition.FRIGHTENED)));
        Skirmish skirmish = Skirmish.on(OPEN, paladin, other, dragon(at(5, 5)));
        EffectSpec gaze = from("Gaze", Condition.FRIGHTENED, Condition.PARALYZED).limiting(Limits.NONE.hangingOn(Condition.FRIGHTENED));
        for (Combatant each : List.of(paladin, other)) {
            each.addCondition(Condition.STUNNED);
            skirmish.effects().apply(each, gaze);
            each.removeCondition(Condition.STUNNED);
            assertThat(each.conditionList()).containsExactlyInAnyOrder(Condition.FRIGHTENED, Condition.PARALYZED);
        }
        other.setPosition(at(9, 5));
        assertThat(paladin.conditionList()).as("neither has an aura").hasSize(2);
        assertThat(other.conditionList()).hasSize(2);
        skirmish.effects().endConditions(other, Set.of(Condition.FRIGHTENED), ConditionChange.ENDED);
        assertThat(paladin.conditionList()).isEmpty();
        other.setPosition(at(20, 5));
        assertThat(paladin.conditionList()).hasSize(2);
    }

    /** The next fight has its own paladin, or none: what kept the fear off in this one keeps nothing off after it. */
    @Test
    void theAuraEndsWithTheFight() {
        Combatant hero = hero(HERO, at(9, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin(at(8, 5)), hero, dragon(at(5, 5)));
        assertThat(skirmish.ctx().roster().wards(hero, Condition.FRIGHTENED)).isTrue();
        assertThat(hero.isImmuneTo(Condition.FRIGHTENED)).isTrue();
        hero.leaveTheFight();
        assertThat(hero.isImmuneTo(Condition.FRIGHTENED)).isFalse();
    }

    /** It runs for the far wall, and past the paladin only as far as the aura: there it is afraid no more and turns round. */
    @Test
    void whoRunsStopsWhereItIsNotAfraid() {
        Combatant hero = hero(HERO, at(7, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, paladin(at(14, 5)), hero("friend", at(12, 5)), dragon(at(5, 5)));
        frighten(skirmish, hero);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        skirmish.resolvers().compulsions().flees((TurnActions) turn, TurnPolicy.IDLE);
        assertThat(hero.position()).as("the first cell in the aura is the one of its friend").isEqualTo(at(13, 5));
        assertThat(hero.hasCondition(Condition.FRIGHTENED)).isFalse();
        assertThat(turn.resources().action()).as("the Dash is spent").isFalse();
    }

    // ---- Mindless Rage ---------------------------------------------------------------------------------

    private static Combatant barbarian(Cell at, boolean mindless) {
        return new Combatant(heroSpec(HERO, at, new RageFeature(3, false, mindless)).attacks(List.of(Skirmish.melee("Axe", 5, 4))).build());
    }

    /** Before the Rage it is caught, as anybody; the Rage ends the fright and with it the flight; while it lasts there is none. */
    @Test
    void theRageEndsTheFrightAndKeepsItOff() {
        Combatant barbarian = barbarian(at(7, 5), true);
        Combatant dragon = dragon(at(5, 5), TERROR);
        Skirmish skirmish = Skirmish.on(OPEN, barbarian, dragon);
        TurnApi turn = skirmish.turnOf(dragon, SPEED);
        assertThat(turn.saveActionVictims(TERROR, dragon.position())).containsExactly(barbarian);
        turn.useSaveAction(TERROR, dragon.position());
        skirmish.effects().apply(barbarian, from("Song", Condition.CHARMED, Condition.POISONED));
        skirmish.effects().apply(barbarian, from("Web", Condition.RESTRAINED));
        assertThat(barbarian.effects().compelling(Compulsion.FLIGHT)).hasSize(1);
        assertThat(dragon.concentratingOn()).isEqualTo(FEAR);

        assertThat(skirmish.turnOf(barbarian, SPEED).startLastingFeature()).isTrue();

        assertThat(dragon.concentratingOn()).as("nobody is under its spell any more").isNull();
        assertThat(barbarian.conditionList()).containsExactlyInAnyOrder(Condition.RESTRAINED, Condition.POISONED);
        assertThat(barbarian.effects().compelling(Compulsion.FLIGHT)).isEmpty();
        assertThat(skirmish.of(ConditionChange.class)).filteredOn(change -> !change.applied()).containsExactly(
                ConditionChange.lost(HERO, Condition.FRIGHTENED, DRAGON, ConditionChange.ENDED),
                ConditionChange.lost(HERO, Condition.CHARMED, DRAGON, ConditionChange.ENDED));
        assertThat(skirmish.turnOf(dragon, SPEED).saveActionVictims(TERROR, dragon.position())).isEmpty();
        assertThat(barbarian.isImmuneTo(Condition.POISONED)).isFalse();
        barbarian.leaveTheFight();
        assertThat(barbarian.isImmuneTo(Condition.FRIGHTENED)).as("no Rage outlasts the fight").isFalse();
    }

    /** A song that holds it where it is ends with the charm, and it has the movement of its turn. */
    @Test
    void theRageGivesItItsMovementBack() {
        Combatant barbarian = barbarian(at(7, 5), true);
        Skirmish skirmish = Skirmish.on(OPEN, barbarian, dragon(at(5, 5)));
        skirmish.effects().apply(barbarian, from("Song", Condition.CHARMED).limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO)));
        TurnApi turn = skirmish.turnOf(barbarian, Conditions.effectiveSpeedFt(barbarian));
        assertThat(turn.resources().movementFt()).isZero();
        turn.startLastingFeature();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
    }

    /** One of level 5 rages, and is as frightened as before. */
    @Test
    void anotherRageKeepsNothingOff() {
        Combatant barbarian = barbarian(at(7, 5), false);
        Skirmish skirmish = Skirmish.on(OPEN, barbarian, dragon(at(5, 5)));
        frighten(skirmish, barbarian);
        assertThat(barbarian.isImmuneOnItsTurnTo(Condition.FRIGHTENED)).isFalse();
        assertThat(skirmish.turnOf(barbarian, SPEED).startLastingFeature()).isTrue();
        assertThat(barbarian.hasCondition(Condition.FRIGHTENED)).isTrue();
        assertThat(barbarian.isImmuneTo(Condition.FRIGHTENED)).isFalse();
    }

    /** With a use left it will rage on its turn, and then neither condition costs it anything; without one it is like anybody. */
    @Test
    void itsNextTurnIsKnownBeforehand() {
        Combatant barbarian = barbarian(at(7, 5), true);
        assertThat(barbarian.isImmuneTo(Condition.FRIGHTENED)).isFalse();
        assertThat(barbarian.isImmuneOnItsTurnTo(Condition.FRIGHTENED)).isTrue();
        assertThat(barbarian.isImmuneOnItsTurnTo(Condition.CHARMED)).isTrue();
        assertThat(barbarian.isImmuneOnItsTurnTo(Condition.POISONED)).isFalse();
        barbarian.spendResource(ResourceIds.RAGE, 1);
        assertThat(barbarian.isImmuneOnItsTurnTo(Condition.FRIGHTENED)).isFalse();
    }

    /**
     * A fight in which the dragon does {@code first} on its first turn and no more, and the hero plays by the policy of all heroes. The
     * dragon begins.
     */
    private static EventLog fight(int rounds, SaveAction first, Combatant dragon, Combatant hero, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(dragon, hero));
        all.addAll(List.of(others));
        boolean[] done = {false};
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(OPEN, all, new LabeledRandom(Skirmish.SEED)).policyFor(c -> c == hero ? TacticalPolicy.DEFAULT : api -> {
            if (c == dragon && !done[0]) {
                done[0] = true;
                api.useSaveAction(first, dragon.position());
            }
        }).sink(log).build();
        IntStream.range(0, rounds).forEach(i -> e.runRound());
        return log;
    }

    /** It would rage first in any case, and does so before it runs: then it does not run but strikes. */
    @Test
    void aBarbarianRagesBeforeItWouldRun() {
        EventLog mindless = fight(1, TERROR, dragon(at(5, 5), TERROR), barbarian(at(7, 5), true));
        assertThat(mindless.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(mindless.of(CombatEvent.Attack.class)).isNotEmpty();
        assertThat(mindless.of(ConditionChange.class)).containsExactly(ConditionChange.gained(HERO, Condition.FRIGHTENED, DRAGON, FEAR),
                ConditionChange.lost(HERO, Condition.FRIGHTENED, DRAGON, ConditionChange.ENDED));

        for (Combatant runs : List.of(barbarian(at(7, 5), false), withoutARage())) {
            EventLog log = fight(1, TERROR, dragon(at(5, 5), TERROR), runs);
            assertThat(log.of(CombatEvent.Dash.class)).hasSize(1);
            assertThat(log.of(CombatEvent.Attack.class)).isEmpty();
        }
    }

    /** Any other Rage ends no fright, so it is not begun before the run but after it, as before. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void onlyARageThatHelpsComesBeforeTheRun(boolean mindless) {
        Combatant barbarian = barbarian(at(7, 5), mindless);
        Skirmish skirmish = Skirmish.on(OPEN, barbarian, dragon(at(5, 5)));
        TurnApi turn = skirmish.turnOf(barbarian, SPEED);
        TacticalPolicy.DEFAULT.beforeItRuns(turn);
        assertThat(barbarian.resourceCount(ResourceIds.RAGE)).isEqualTo(mindless ? 0 : 1);
    }

    private static Combatant withoutARage() {
        Combatant spent = barbarian(at(7, 5), true);
        spent.spendResource(ResourceIds.RAGE, 1);
        return spent;
    }

    // ---- Self-Restoration --------------------------------------------------------------------------------

    private static Combatant monk() {
        return hero(HERO, at(7, 5), new SelfRestorationFeature());
    }

    /** Whether something ended, and what is left of the conditions afterwards. */
    private static List<Condition> afterItsTurn(Skirmish skirmish, Combatant c) {
        SelfRestoration.afterTheTurnOf(c, skirmish.effects(), skirmish.ctx());
        return c.conditionList();
    }

    /** One of the three a turn, whatever gave it and however often: the flight before the poison before the charm by one of two. */
    @Test
    void aMonkRidsItselfOfOneConditionATurn() {
        Combatant monk = monk();
        Skirmish skirmish = Skirmish.on(OPEN, monk, dragon(at(5, 5)), Skirmish.foe("imp", at(20, 5)));
        assertThat(SelfRestoration.afterTheTurnOf(monk, skirmish.effects(), skirmish.ctx())).isFalse();
        assertThat(skirmish.events()).isEmpty();
        frighten(skirmish, monk);
        skirmish.effects().apply(monk, from("Bite", Condition.POISONED));
        skirmish.effects().apply(monk, EffectSpec.of("imp", "Sting", new Ending.Rounds(3), Condition.POISONED));
        skirmish.effects().apply(monk, from("Song", Condition.CHARMED));
        skirmish.effects().apply(monk, from("Web", Condition.RESTRAINED));
        int before = skirmish.events().size();

        List<Set<Condition>> afterEachTurn = Stream.generate(() -> Set.copyOf(afterItsTurn(skirmish, monk))).limit(4).toList();
        assertThat(afterEachTurn).containsExactly(Set.of(Condition.POISONED, Condition.CHARMED, Condition.RESTRAINED),
                Set.of(Condition.CHARMED, Condition.RESTRAINED), Set.of(Condition.RESTRAINED), Set.of(Condition.RESTRAINED));
        assertThat(skirmish.events().subList(before, skirmish.events().size())).containsExactly(
                RESTORED, ConditionChange.lost(HERO, Condition.FRIGHTENED, DRAGON, ConditionChange.ENDED),
                RESTORED, ConditionChange.lost(HERO, Condition.POISONED, "imp", ConditionChange.ENDED),
                RESTORED, ConditionChange.lost(HERO, Condition.CHARMED, DRAGON, ConditionChange.ENDED));
    }

    /** On the same turn it is rid of what ends by itself and of one thing more. */
    @Test
    void itTakesOneOffBesideWhatEndsAnyway() {
        Combatant monk = monk();
        Skirmish skirmish = Skirmish.on(OPEN, monk, dragon(at(5, 5)));
        skirmish.effects().apply(monk, EffectSpec.of(DRAGON, "Dust", Ending.endOfTurnOf(HERO), Condition.BLINDED));
        skirmish.effects().apply(monk, from("Bite", Condition.POISONED));
        skirmish.effects().turnStarts(monk);
        assertThat(skirmish.effects().turnEnds(monk)).isTrue();
        assertThat(monk.conditionList()).isEmpty();

        skirmish.effects().apply(monk, from("Bite", Condition.POISONED));
        monk.setDead(true);
        assertThat(skirmish.effects().turnEnds(monk)).as("the dead do nothing").isFalse();
    }

    /** Which goes first: what takes its turns, then the charm of the only one left to fight, then a poison, a fright, any other charm. */
    @ParameterizedTest
    @CsvSource({"FRIGHTENED, POISONED, false, POISONED", "FRIGHTENED, CHARMED, true, FRIGHTENED", "POISONED, CHARMED, false, CHARMED", "POISONED, CHARMED, true, POISONED"})
    void itRidsItselfOfWhatCostsItTheMost(Condition one, Condition other, boolean twoFoes, Condition gone) {
        Combatant monk = monk();
        Combatant dragon = dragon(at(5, 5));
        Skirmish skirmish = twoFoes ? Skirmish.on(OPEN, monk, dragon, Skirmish.foe("imp", at(20, 5))) : Skirmish.on(OPEN, monk, dragon);
        skirmish.effects().apply(monk, from("One", one));
        skirmish.effects().apply(monk, from("Other", other));
        assertThat(afterItsTurn(skirmish, monk)).containsExactly(gone == one ? other : one);
    }

    /** In the aura a monk does not feel that it would run, but it will not stay there: the flight goes before the poison that it feels. */
    @Test
    void itRidsItselfOfAFlightThatItDoesNotFeelFirst() {
        Combatant monk = monk();
        Skirmish skirmish = Skirmish.on(OPEN, monk, paladin(at(20, 5)), dragon(at(5, 5)));
        frighten(skirmish, monk);
        skirmish.effects().apply(monk, from("Bite", Condition.POISONED));
        monk.setPosition(at(19, 5));
        assertThat(monk.conditionList()).containsExactly(Condition.POISONED);
        assertThat(afterItsTurn(skirmish, monk)).containsExactly(Condition.POISONED);
        monk.setPosition(at(7, 5));
        assertThat(monk.conditionList()).as("the fright is gone for good").containsExactly(Condition.POISONED);
    }

    /** "While Poisoned, the target has the Paralyzed condition": rid of the poison it moves again, on the turn after the one it lost. */
    @Test
    void whatHangsOnTheConditionGoesWithIt() {
        Rider tentacles = new Rider(Set.of(Condition.POISONED, Condition.PARALYZED), Until.MINUTE, new RepeatSave(Ability.WIS, 15, true),
                Limits.NONE.hangingOn(Condition.POISONED), null, false);
        SaveAction hold = word("Tentacles", null, Rider.of(Condition.CHARMED, Until.MINUTE), tentacles);
        EventLog log = fight(2, hold, dragon(at(5, 5), hold),
                new Combatant(heroSpec(HERO, at(6, 5), new SelfRestorationFeature()).attacks(List.of(Skirmish.melee("Fist", 5, 4))).build()),
                Skirmish.foe("imp", at(7, 5)));
        assertThat(log.of(CombatEvent.ControlDenied.class)).hasSize(1);
        assertThat(log.of(AbilityUse.class)).filteredOn(RESTORED::equals).hasSize(2);
        // The imp is the dragon's own and stands in the area as well, so only the hero's losses are read.
        assertThat(log.of(ConditionChange.class)).filteredOn(change -> !change.applied() && HERO.equals(change.target()))
                .extracting(ConditionChange::condition).containsExactly(Condition.PARALYZED, Condition.POISONED, Condition.CHARMED);
        assertThat(log.of(CombatEvent.Attack.class)).isNotEmpty();
        assertThat(tentacles.isTakenOffBy(monk())).isTrue();
        assertThat(TERRIFIED.isTakenOffBy(monk())).isTrue();
        assertThat(Rider.of(Condition.RESTRAINED, Until.MINUTE).isTakenOffBy(monk())).isFalse();
        assertThat(TERRIFIED.isTakenOffBy(hero(HERO, at(1, 1)))).isFalse();
    }

    /** A dragon whose Fear the last of its victims has thrown off lets go of the spell. */
    @Test
    void whenNobodyFearsAnyMoreTheSpellIsOver() {
        Combatant dragon = dragon(at(5, 5), TERROR);
        EventLog log = fight(1, TERROR, dragon, monk());
        assertThat(dragon.concentratingOn()).isNull();
        assertThat(log.of(CombatEvent.Dash.class)).as("the turn that the fright cost it").hasSize(1);
        assertThat(log.of(ConditionChange.class)).last().isEqualTo(ConditionChange.lost(HERO, Condition.FRIGHTENED, DRAGON, ConditionChange.ENDED));
    }

    // ---- Countercharm --------------------------------------------------------------------------------------

    private static Combatant bard(Cell at) {
        return hero(BARD, at, new CountercharmFeature());
    }

    private static SavingThrow againstFear(Combatant saver) {
        return SavingThrow.against(Ability.WIS, 15).withAtStake(Stream.of(TERRIFIED.burden()), saver);
    }

    /** The better of two new dice counts, with all that the first roll had: here a -5, and a Disadvantage that takes the Advantage back. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void theBardHasTheSaveRolledAgainWithAdvantage(boolean hindered) {
        for (int i = 0; i < 12; i++) {
            Combatant hero = new Combatant(heroSpec(HERO, at(7, 5)).saveBonuses(Map.of(Ability.WIS, -20))
                    .features(List.of(() -> hindered ? new Hindered() : new AuraOfProtectionFeature())).build());
            Skirmish skirmish = Skirmish.on(OPEN, hero, bard(at(13, 5)));
            SaveResult result = new Rolls(skirmish.ctx()).save("save " + i, hero, againstFear(hero), TAG);
            Rng again = new LabeledRandom(Skirmish.SEED).stream("save " + i + ":helped");
            int first = Dice.rollD20(again);
            int counts = hindered ? first : Math.max(first, Dice.rollD20(again));
            assertThat(result).isEqualTo(new SaveResult(counts, counts - 20, false));
            assertThat(skirmish.events()).containsExactly(COUNTERCHARM);
        }
    }

    /** Has Disadvantage on every save. */
    private static final class Hindered implements Feature {

        @Override
        public String id() {
            return "hindered";
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            return Circumstances.disadvantageIf(true);
        }
    }

    /** One Reaction a round, for the first who fails; 30 ft and no farther; for itself as well; and not by a bard that cannot react. */
    @Test
    void itTakesTheBardsReaction() {
        Combatant one = hero("one", at(7, 5));
        Combatant bard = bard(at(13, 5));
        Combatant far = hero("far", at(6, 5));
        Skirmish skirmish = Skirmish.on(OPEN, far, one, bard);
        Rolls rolls = new Rolls(skirmish.ctx());
        rolls.save("far", far, againstFear(far), TAG);
        assertThat(skirmish.events()).as("35 ft away").isEmpty();
        rolls.save("one", one, againstFear(one), TAG);
        rolls.save("two", one, againstFear(one), TAG);
        rolls.save("three", bard, againstFear(bard), TAG);
        assertThat(skirmish.events()).as("one a round").containsExactly(COUNTERCHARM);
        assertUntouched(skirmish, "two:helped");

        skirmish.ctx().reactions().startTurnOf(bard);
        bard.addCondition(Condition.INCAPACITATED);
        rolls.save("four", one, againstFear(one), TAG);
        assertThat(skirmish.events()).hasSize(1);
        bard.removeCondition(Condition.INCAPACITATED);
        rolls.save("five", bard, againstFear(bard), TAG);
        assertThat(skirmish.events()).as("for itself").containsExactly(COUNTERCHARM, COUNTERCHARM);
    }

    /** Only a save against charm or fear, only a failed one, and only with a turn at stake: not for one that cannot be frightened. */
    @ParameterizedTest
    @CsvSource({"CHARMED, true", "FRIGHTENED, true", "POISONED, false", "PARALYZED, false", "PRONE, false"})
    void itIsForCharmAndFearAlone(Condition condition, boolean helps) {
        Combatant hero = hero(HERO, at(7, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, bard(at(9, 5)));
        SavingThrow save = SavingThrow.against(Ability.WIS, 15).withAtStake(Stream.of(new Burden(Set.of(condition), Limits.NONE)), hero);
        new Rolls(skirmish.ctx()).save("a", hero, save, TAG);
        assertThat(skirmish.events()).isEqualTo(helps ? List.of(COUNTERCHARM) : List.of());

        Combatant bold = new Combatant(heroSpec("bold", at(8, 5)).saveBonuses(Map.of(Ability.WIS, 100)).build());
        Skirmish other = Skirmish.on(OPEN, bold, bard(at(9, 5)));
        new Rolls(other.ctx()).save("a", bold, save, TAG);
        assertThat(other.events()).as("it succeeds").isEmpty();
    }

    /** A failure that brings nothing for the creature to fear is worth no Reaction: it stands in the aura, or lies at 0 Hit Points. */
    @Test
    void theBardDoesNothingForWhomNothingIsAtStake() {
        Combatant hero = hero(HERO, at(7, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin(at(8, 5)), hero, bard(at(9, 5)));
        assertThat(againstFear(hero)).isEqualTo(SavingThrow.against(Ability.WIS, 15));
        SavingThrow known = againstFear(hero(HERO, at(20, 5)));
        hero.setHp(0);
        new Rolls(skirmish.ctx()).save("a", hero, known, TAG);
        assertThat(skirmish.events()).isEmpty();
    }

    /** A barbarian that will rage on its turn loses nothing by the fright; one without a use left does, and so does one whose Rage keeps nothing off. */
    @Test
    void theBardDoesNothingForABarbarianThatIsAboutToRage() {
        Combatant barbarian = barbarian(at(7, 5), true);
        Skirmish skirmish = Skirmish.on(OPEN, barbarian, bard(at(9, 5)));
        Rolls rolls = new Rolls(skirmish.ctx());
        rolls.save("a", barbarian, againstFear(barbarian), TAG);
        assertThat(skirmish.events()).isEmpty();
        barbarian.spendResource(ResourceIds.RAGE, 1);
        rolls.save("b", barbarian, againstFear(barbarian), TAG);
        assertThat(skirmish.events()).containsExactly(COUNTERCHARM);
        assertThat(againstFear(barbarian(at(7, 5), false)).turnAtStake()).isTrue();
    }

    /**
     * "To make a saving throw against an effect that applies the Charmed or Frightened condition": the effect is one that does, also where
     * the fright itself does nothing. In the aura a turn is still lost to the rakshasa's Baleful Command, and the bard helps.
     */
    @Test
    void theBardHelpsAgainstWhatComesWithAFright() {
        Combatant hero = hero(HERO, at(7, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin(at(8, 5)), hero, bard(at(9, 5)));
        Burden command = new Burden(Set.of(Condition.FRIGHTENED, Condition.INCAPACITATED), Limits.NONE);
        new Rolls(skirmish.ctx()).save("a", hero, SavingThrow.against(Ability.WIS, 18).withAtStake(Stream.of(command), hero), TAG);
        assertThat(skirmish.events()).containsExactly(COUNTERCHARM);
    }

    /** Whatever else a feature may help with, nobody is asked for a Reaction when half a walk is all that is at stake, or damage. */
    @ParameterizedTest
    @CsvSource({"PRONE, 0", "RESTRAINED, 1"})
    void anAllyIsAskedOnlyWhenATurnIsAtStake(Condition condition, int helps) {
        Feature always = new Feature() {
            @Override
            public String id() {
                return "always";
            }

            @Override
            public Optional<SaveReroll> rerollsForAnAlly(Combatant self, SavingThrow save, int distanceFt) {
                return Optional.of(new SaveReroll("Countercharm", 0));
            }
        };
        Combatant hero = hero(HERO, at(7, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, hero(BARD, at(9, 5), always));
        SavingThrow save = SavingThrow.against(Ability.WIS, 15).withDamageAtStake(90);
        new Rolls(skirmish.ctx()).save("a", hero, save.withAtStake(Stream.of(new Burden(Set.of(condition), Limits.NONE)), hero), TAG);
        assertThat(skirmish.events()).hasSize(helps);
    }

    /** The Reaction is back in a round and a use of Indomitable is not, so the bard is heard first; a fighter that fails again rolls once more. */
    @Test
    void theFightersOwnWayComesAfterTheBards() {
        Combatant fighter = hero(HERO, at(7, 5), new IndomitableFeature(LEVEL));
        Skirmish skirmish = Skirmish.on(OPEN, fighter, bard(at(9, 5)));
        new Rolls(skirmish.ctx()).save("a", fighter, againstFear(fighter), TAG);
        assertThat(skirmish.events()).containsExactly(COUNTERCHARM, INDOMITABLE);
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(2);

        Combatant lucky = new Combatant(heroSpec(HERO, at(7, 5), new IndomitableFeature(LEVEL)).saveBonuses(Map.of(Ability.WIS, 13)).build());
        for (int i = 0; i < 60; i++) {
            Skirmish next = Skirmish.on(OPEN, lucky, bard(at(9, 5)));
            boolean saved = new Rolls(next.ctx()).save("a" + i, lucky, againstFear(lucky), TAG).success();
            assertThat(next.events()).as("no use is spent after the bard has turned it").isIn(List.of(), List.of(COUNTERCHARM));
            assertThat(saved).isTrue();
        }
    }

    // ---- the repeated save -------------------------------------------------------------------------------

    private static final RepeatSave AGAIN = new RepeatSave(Ability.WIS, 15, true);
    private static final Limits WEAK = Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, true, Dice.of(1, 6)));

    private static List<CombatEvent> repeating(Feature feature, EffectSpec... effects) {
        Combatant hero = hero(HERO, at(7, 5), feature);
        Skirmish skirmish = Skirmish.on(OPEN, hero, bard(at(9, 5)), dragon(at(5, 5)));
        for (EffectSpec effect : effects) {
            skirmish.effects().apply(hero, effect);
        }
        int before = skirmish.events().size();
        skirmish.effects().turnStarts(hero);
        skirmish.effects().endOfTurnOf(hero, "1");
        return skirmish.events().subList(before, skirmish.events().size()).stream().filter(AbilityUse.class::isInstance).toList();
    }

    /**
     * At stake is what it was the first time: a weakness is worth no use of Indomitable, a fright is one, and of two effects of one name
     * all that they do counts. The bard hears a repeated save as well.
     */
    @Test
    void aRepeatedSaveIsWorthWhatTheFirstWas() {
        EffectSpec weakness = from("Breath").limiting(WEAK).repeating(AGAIN);
        EffectSpec fright = from("Breath", Condition.FRIGHTENED).repeating(AGAIN);
        EffectSpec poison = from("Breath", Condition.POISONED).repeating(AGAIN);
        IndomitableFeature indomitable = new IndomitableFeature(LEVEL);
        assertThat(repeating(indomitable, weakness)).isEmpty();
        assertThat(repeating(indomitable, poison)).containsExactly(INDOMITABLE);
        assertThat(repeating(indomitable, fright)).containsExactly(COUNTERCHARM, INDOMITABLE);
        assertThat(repeating(indomitable, weakness, poison)).containsExactly(INDOMITABLE);
        EffectSpec mostHarmless = from("Breath", Condition.PRONE).repeating(AGAIN);
        assertThat(repeating(indomitable, mostHarmless)).as("half a walk is not worth it").isEmpty();
        EffectSpec endless = from("Breath", Condition.POISONED).repeating(new RepeatSave(Ability.WIS, 15, false));
        assertThat(repeating(indomitable, endless)).as("nothing hangs on a save that ends nothing").isEmpty();
    }

    /** With a second stage a failure brings that; the first is over either way, and at stake no more. */
    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"PETRIFIED", "PRONE"})
    void theSecondStageIsAtStakeToo(Condition then) {
        EffectSpec turning = from("Gaze", Condition.RESTRAINED).repeating(RepeatSave.onceOr(Ability.WIS, 15, from("Gaze", then)));
        assertThat(repeating(new IndomitableFeature(LEVEL), turning)).isEqualTo(then == Condition.PRONE ? List.of() : List.of(INDOMITABLE));
    }
}
