package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * An aura that a creature saves against when it starts its turn in it: the ghast's Stench ("any creature that starts its turn in
 * a 5-foot Emanation originating from the ghast. Failure: The target has the Poisoned condition until the start of its next
 * turn. Success: The target is immune to this ghast's Stench for 24 hours"), the pit fiend's Fear Aura, the sea hag's Vile
 * Appearance.
 */
class AurasTest {

    private static final Grid OPEN = Grid.open(20, 12);
    private static final String HERO = "hero";
    private static final String GHAST = "ghast";
    private static final String STENCH = "Stench";
    private static final int ALWAYS = 1000;
    private static final int NEVER = -1000;

    private static SaveAction stench(int radiusFt, TargetState needs) {
        return new SaveAction(STENCH, SaveAction.Cost.NOTHING, new Area.Emanation(radiusFt), Ability.CON, 10, null, null, List.of(), false, true,
                new SaveAction.Usage.AtWill(), List.of(Rider.of(Condition.POISONED, Until.START_OF_TARGET_TURN)), needs, null);
    }

    private static Combatant ghast(String id, int x, FeatureFactory aura) {
        return new Combatant(Skirmish.spec(id, Side.ENEMY, 40, at(x, 2)).features(List.of(aura)).build());
    }

    private static Combatant ghast(String id, int x) {
        return ghast(id, x, () -> new MonsterTraits.Emanates(stench(10, null), false));
    }

    private static Combatant hero(int save) {
        return new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(4, 2)).saveBonuses(Map.of(Ability.CON, save)).build());
    }

    private static void starts(Skirmish skirmish, Combatant c) {
        skirmish.effects().turnStarts(c);
        skirmish.resolvers().startOfTurn().comesTo(c);
    }

    private static CombatEvent.AbilityUse asked(String who, int targets) {
        return new CombatEvent.AbilityUse(who, STENCH, "none", targets, 0, 0);
    }

    @Test
    void aCreatureThatStartsItsTurnInItSavesAndIsPoisonedUntilItsNextOne() {
        Combatant hero = hero(NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, hero, ghast(GHAST, 6));
        starts(skirmish, hero);
        assertThat(hero.conditionList()).containsExactly(Condition.POISONED);
        starts(skirmish, hero);
        assertThat(skirmish.events()).containsExactly(
                asked(GHAST, 1), ConditionChange.gained(HERO, Condition.POISONED, GHAST, STENCH),
                ConditionChange.lost(HERO, Condition.POISONED, GHAST, ConditionChange.ENDED),
                asked(GHAST, 1), ConditionChange.gained(HERO, Condition.POISONED, GHAST, STENCH));
    }

    @Test
    void nobodyElseIsAsked() {
        Combatant hero = hero(NEVER);
        Combatant ghast = ghast(GHAST, 7); // 15 feet away, and its aura reaches 10
        Combatant friend = ghast("friend", 7);
        Skirmish skirmish = Skirmish.on(OPEN, hero, ghast, friend);
        starts(skirmish, hero);
        starts(skirmish, ghast);
        starts(skirmish, friend);
        assertThat(skirmish.events()).isEmpty();
        // The hero walks up to it on its own turn: it is only the start of a turn that counts.
        hero.setPosition(at(6, 2));
        starts(skirmish, ghast);
        assertThat(skirmish.events()).isEmpty();
    }

    @Test
    void whoeverSucceedsIsNotAskedAgainByThatOneAndSeveralAskInRosterOrder() {
        Combatant hero = hero(ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, ghast("second", 5), hero, ghast("first", 6));
        starts(skirmish, hero);
        starts(skirmish, hero);
        assertThat(skirmish.events()).containsExactly(asked("second", 1), asked("first", 1));
        assertThat(hero.conditionList()).isEmpty();
    }

    @Test
    void itIsThereAsLongAsItsOwnerIsUpAndTheFearAuraOnlyWhileThatOneCanAct() {
        for (boolean unlessIncapacitated : new boolean[] {false, true}) {
            Combatant hero = hero(NEVER);
            Combatant owner = ghast(GHAST, 5, () -> new MonsterTraits.Emanates(stench(10, null), unlessIncapacitated));
            Skirmish skirmish = Skirmish.on(OPEN, hero, owner);
            owner.addCondition(Condition.STUNNED);
            starts(skirmish, hero);
            assertThat(skirmish.of(CombatEvent.AbilityUse.class)).hasSize(unlessIncapacitated ? 0 : 1);
            owner.removeCondition(Condition.STUNNED);
            starts(skirmish, hero);
            assertThat(skirmish.of(CombatEvent.AbilityUse.class)).hasSize(unlessIncapacitated ? 1 : 2);
            owner.setHp(0);
            starts(skirmish, hero);
            assertThat(skirmish.of(CombatEvent.AbilityUse.class)).hasSize(unlessIncapacitated ? 1 : 2);
        }
    }

    /** Its turn comes round at 0 Hit Points too: it saves, and nothing comes of a failure; a success counts when it is up again. */
    @Test
    void aCreatureAtZeroHitPointsSavesAndNothingComesUponIt() {
        for (int save : new int[] {NEVER, ALWAYS}) {
            Combatant hero = hero(save);
            hero.setHp(0);
            Skirmish skirmish = Skirmish.on(OPEN, hero, ghast(GHAST, 5));
            starts(skirmish, hero);
            assertThat(skirmish.events()).containsExactly(asked(GHAST, 0));
            hero.setHp(10);
            starts(skirmish, hero);
            assertThat(skirmish.of(CombatEvent.AbilityUse.class)).hasSize(save == ALWAYS ? 1 : 2);
            assertThat(hero.hasCondition(Condition.POISONED)).isEqualTo(save == NEVER);
        }
    }

    /** A creature of stone starts its turns like one at 0 Hit Points: it saves, and is no target, nor does anything come upon it. */
    @Test
    void aCreatureOfStoneSavesAndNothingComesUponIt() {
        Combatant hero = hero(NEVER);
        hero.applyEffect(EffectSpec.of("medusa", "Petrifying Gaze", Ending.OPEN, Condition.PETRIFIED));
        SaveAction fear = new SaveAction("Fear Aura", SaveAction.Cost.NOTHING, new Area.Emanation(10), Ability.CON, 10, null, null, List.of(),
                false, true, new SaveAction.Usage.AtWill(), List.of(Rider.of(Condition.FRIGHTENED, Until.START_OF_TARGET_TURN)), null, null);
        Skirmish skirmish = Skirmish.on(OPEN, hero, ghast(GHAST, 5, () -> new MonsterTraits.Emanates(fear, false)));
        starts(skirmish, hero);
        assertThat(skirmish.events()).containsExactly(new CombatEvent.AbilityUse(GHAST, "Fear Aura", "none", 0, 0, 0));
        assertThat(hero.conditionList()).containsExactly(Condition.PETRIFIED);
    }

    /** "Any Beast or Humanoid that ... can see the hag's true form." */
    @ParameterizedTest
    @CsvSource({"beast,,true", "humanoid,,true", ",,true", "giant,,false", "humanoid,BLINDED,false", "humanoid,UNCONSCIOUS,false", "humanoid,PRONE,true"})
    void theHagFrightensThoseWhoSeeHer(String type, Condition condition, boolean asked) {
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(4, 2)).creatureType(type).build());
        if (condition != null) {
            hero.addCondition(condition);
        }
        Skirmish skirmish = Skirmish.on(OPEN, hero,
                ghast("hag", 9, () -> new MonsterTraits.Emanates(stench(30, TargetState.BEAST_OR_HUMANOID_THAT_SEES), false)));
        starts(skirmish, hero);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).hasSize(asked ? 1 : 0);
    }

    /** In a fight: after what ends at the start of the turn and what the turn costs, and before the creature acts. */
    @Test
    void itIsAskedForBeforeTheCreatureActsAndAfterWhatItsEffectsCostIt() {
        Combatant hero = hero(NEVER);
        Combatant ghast = ghast(GHAST, 5);
        List<List<Condition>> asItActs = new ArrayList<>();
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(hero, ghast), new LabeledRandom(3))
                .policyFor(c -> c == hero ? api -> asItActs.add(hero.conditionList()) : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        hero.applyEffect(new Rider(Set.of(Condition.PRONE), Until.OPEN, null,
                Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(0, 1, 1), DamageType.ACID, null)), null, false).effect(ghast, "Acid", hero));
        fight.runRound();
        fight.runRound();
        assertThat(asItActs).containsExactly(List.of(Condition.POISONED, Condition.PRONE), List.of(Condition.POISONED, Condition.PRONE));
        assertThat(log.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::ability).containsExactly("Acid", STENCH, "Acid", STENCH);
    }
}
