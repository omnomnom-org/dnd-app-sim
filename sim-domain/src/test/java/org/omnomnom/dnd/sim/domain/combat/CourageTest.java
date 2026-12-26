package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Limits.Compulsion;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.AuraOfProtectionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** What heroes have against fear, charm and poison: Mindless Rage and the paladin's auras. */
class CourageTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final String DRAGON = "dragon";
    private static final String HERO = "hero";
    private static final String PALADIN = "paladin";
    private static final String FEAR = "Fear";
    private static final int SPEED = 30;
    private static final int NEVER = -1000;

    private static final Rider TERRIFIED =
            new Rider(Set.of(Condition.FRIGHTENED), Until.MINUTE, null, Limits.NONE.compelling(Compulsion.FLIGHT), null, false);
    private static final SaveAction TERROR = word(FEAR, SpellMark.heldAt(3), TERRIFIED);

    private static SaveAction word(String name, SpellMark mark, Rider... onFail) {
        return new SaveAction(name, Cost.ACTION, new Area.Emanation(60), Ability.WIS, 15, null, null, List.of(), false, false, new Usage.AtWill(),
                List.of(onFail), null, mark);
    }

    private static CombatantSpec.Builder heroSpec(String id, Cell at, Feature... features) {
        return Skirmish.spec(id, Side.PARTY, 100, at).saveBonuses(Map.of(Ability.WIS, NEVER))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, 1)))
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
            default -> { }
        }
        assertThat(hero.isImmuneTo(Condition.FRIGHTENED)).isFalse();
        frighten(skirmish, hero);
        assertThat(hero.hasCondition(Condition.FRIGHTENED)).isTrue();
    }

    /** The paladin itself is in it: a fright that came over it while it could not act is gone as soon as it can. */
    @Test
    void aPaladinThatComesToIsNotFrightened() {
        Combatant paladin = paladin(at(8, 5));
        Skirmish skirmish = Skirmish.on(OPEN, paladin, dragon(at(5, 5)));
        paladin.addCondition(Condition.STUNNED);
        frighten(skirmish, paladin);
        assertThat(paladin.conditionList()).containsExactlyInAnyOrder(Condition.STUNNED, Condition.FRIGHTENED);
        paladin.removeCondition(Condition.STUNNED);
        assertThat(paladin.conditionList()).isEmpty();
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
        hero.setPosition(at(12, 5));
        assertThat(hero.conditionList()).containsExactly(Condition.CHARMED);
        assertThat(hero.effects().slowed(SPEED)).as("the curse goes on with what it has left").isZero();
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

    private static Combatant withoutARage() {
        Combatant spent = barbarian(at(7, 5), true);
        spent.spendResource(ResourceIds.RAGE, 1);
        return spent;
    }
}
