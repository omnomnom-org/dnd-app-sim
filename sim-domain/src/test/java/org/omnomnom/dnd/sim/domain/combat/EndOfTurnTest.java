package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What burns around a creature at the end of each of its turns: "At the end of each of the balor's turns, each creature in a 5-foot
 * Emanation originating from the balor takes 13 (3d8) Fire damage."
 */
class EndOfTurnTest {

    private static final Grid OPEN = Grid.open(20, 12);
    private static final String BALOR = "balor";
    private static final String HERO = "hero";
    private static final String FIRE_AURA = "Fire Aura";

    private static DamageAura flat(int radiusFt, int damage) {
        return new DamageAura(FIRE_AURA, radiusFt, Dice.of(0, 1, damage), DamageType.FIRE);
    }

    private static CombatantSpec.Builder balor(DamageAura aura, boolean unlessIncapacitated) {
        return Skirmish.spec(BALOR, Side.ENEMY, 100, at(5, 5)).features(List.of(() -> new MonsterTraits.Burns(aura, unlessIncapacitated)));
    }

    private static Combatant balor(int radiusFt, int damage) {
        return new Combatant(balor(flat(radiusFt, damage), false).build());
    }

    private static CombatEvent.AbilityUse burnt(int targets, int damage) {
        return new CombatEvent.AbilityUse(BALOR, FIRE_AURA, "none", targets, damage, damage);
    }

    private static List<CombatEvent> endOfTurn(Combatant... all) {
        Skirmish skirmish = Skirmish.on(OPEN, all);
        skirmish.resolvers().endOfTurn().of(all[0]);
        return skirmish.events();
    }

    // ---- whom, and how much ------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"5, 6, true", "5, 7, false", "10, 7, true", "10, 8, false"})
    void itBurnsWhoeverIsInTheEmanation(int radiusFt, int x, boolean burns) {
        Combatant hero = Skirmish.hero(HERO, 40, at(x, 5));
        List<CombatEvent> events = endOfTurn(balor(radiusFt, 13), hero);
        assertThat(hero.hp()).isEqualTo(burns ? 27 : 40);
        assertThat(events).isEqualTo(burns ? List.of(burnt(1, 13)) : List.of());
    }

    /** Rolled once for them all, and each takes it as it can. Its own side stands in it unharmed, and so does it. */
    @Test
    void everyOpponentTakesTheSameByItsOwnResponse() {
        Combatant balor = new Combatant(balor(new DamageAura(FIRE_AURA, 5, Dice.of(3, 8), DamageType.FIRE), false).build());
        Combatant hero = Skirmish.hero(HERO, 40, at(6, 5));
        Combatant tiefling = new Combatant(Skirmish.spec("tiefling", Side.PARTY, 40, at(6, 6)).damageResponses(Map.of(DamageType.FIRE, DamageResponse.RESISTANT)).build());
        Combatant proof = new Combatant(Skirmish.spec("proof", Side.PARTY, 40, at(6, 4)).damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).build());
        Combatant friend = Skirmish.foe("friend", at(4, 5));
        List<CombatEvent> events = endOfTurn(balor, hero, tiefling, proof, friend);
        int rolled = 40 - hero.hp();
        assertThat(rolled).isBetween(3, 24);
        assertThat(40 - tiefling.hp()).isEqualTo(rolled / 2);
        assertThat(List.of(proof.hp(), friend.hp(), balor.hp())).containsExactly(40, 100, 100);
        assertThat(events).containsExactly(burnt(3, rolled + rolled / 2));
    }

    /** At 0 Hit Points it is a failed death save, and no damage dealt, as with every area; the dead it leaves alone. */
    @Test
    void theFallenBurnToo() {
        Combatant fallen = Skirmish.hero(HERO, 40, at(6, 5));
        fallen.setHp(0);
        assertThat(endOfTurn(balor(5, 13), fallen)).containsExactly(CombatEvent.DeathSave.failedByDamage(HERO), burnt(0, 0));
        Combatant dead = Skirmish.hero(HERO, 10, at(6, 5));
        dead.setHp(0);
        assertThat(endOfTurn(balor(5, 13), dead)).containsExactly(CombatEvent.DeathSave.failedByDamage(HERO), new CombatEvent.Death(HERO), burnt(0, 0));
        assertThat(endOfTurn(balor(5, 13), dead)).isEmpty();
    }

    /** One of stone has Resistance to the damage. It is hurt, but is nobody who stands against the balor. */
    @Test
    void oneOfStoneIsHurtAndNotCounted() {
        Combatant stone = Skirmish.hero(HERO, 40, at(6, 5));
        stone.applyEffect(EffectSpec.of("medusa", "Petrifying Gaze", Ending.OPEN, Condition.PETRIFIED));
        assertThat(endOfTurn(balor(5, 13), stone)).containsExactly(burnt(0, 6));
        assertThat(stone.hp()).isEqualTo(34);
    }

    /** It is damage like any other: it wakes whoever sleeps, and shakes a concentration. */
    @Test
    void whatDamageEndsItEnds() {
        Combatant hero = Skirmish.hero(HERO, 40, at(6, 5));
        hero.applyEffect(EffectSpec.of("dragon", "Sleep Breath", Ending.OPEN, Condition.INCAPACITATED).limiting(Limits.NONE.endingOnDamage()));
        assertThat(endOfTurn(balor(5, 13), hero)).containsExactly(
                ConditionChange.lost(HERO, Condition.INCAPACITATED, "dragon", ConditionChange.DAMAGE), burnt(1, 13));
    }

    // ---- while it is there -------------------------------------------------------------------------------

    /** The azer's is there "unless the azer has the Incapacitated condition", the balor's always. Neither's at 0 Hit Points, or as stone. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void itIsThereWhileItsOwnerIsUpAndTheAzersOnlyWhileThatOneCanAct(boolean unlessIncapacitated) {
        Combatant owner = new Combatant(balor(flat(5, 1), unlessIncapacitated).build());
        Combatant hero = Skirmish.hero(HERO, 40, at(6, 5));
        owner.addCondition(Condition.STUNNED);
        assertThat(endOfTurn(owner, hero)).hasSize(unlessIncapacitated ? 0 : 1);
        owner.removeCondition(Condition.STUNNED);
        assertThat(endOfTurn(owner, hero)).containsExactly(burnt(1, 1));
        owner.applyEffect(EffectSpec.of(HERO, "Flesh to Stone", Ending.OPEN, Condition.PETRIFIED));
        assertThat(endOfTurn(owner, hero)).isEmpty();
        Combatant down = new Combatant(balor(flat(5, 1), unlessIncapacitated).build());
        down.setHp(0);
        assertThat(endOfTurn(down, hero)).isEmpty();
    }

    // ---- in a fight -----------------------------------------------------------------------------------

    /** Once a turn of its owner's, after all it did, and before what others do between two turns; not on anybody else's. */
    @Test
    void itComesAtTheEndOfEachOfItsOwnersTurns() {
        Combatant balor = new Combatant(balor(flat(5, 5), false).attacks(List.of(Skirmish.melee("Blade", 5, 3))).build());
        Combatant hero = Skirmish.hero(HERO, 400, at(6, 5));
        Combatant boss = new Combatant(Skirmish.spec("boss", Side.ENEMY, 100, at(7, 5)).legendaryActions(1)
                .legendaryOptions(List.of(new LegendaryOption("Lash", List.of(Skirmish.melee("Tail", 5, 2)), 0, false))).build());
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(balor, hero, boss), new LabeledRandom(3))
                .policyFor(c -> c == balor ? api -> api.attack(hero, balor.spec().attacks().get(0)) : TurnPolicy.IDLE).sink(log).build();
        fight.runRound();
        fight.runRound();
        List<Class<?>> deeds = log.events().stream().<Class<?>>map(Object::getClass)
                .filter(List.of(CombatEvent.Attack.class, CombatEvent.AbilityUse.class, CombatEvent.Legendary.class)::contains).toList();
        assertThat(deeds).containsSubsequence(CombatEvent.Attack.class, CombatEvent.AbilityUse.class, CombatEvent.Legendary.class,
                CombatEvent.Attack.class, CombatEvent.AbilityUse.class);
        assertThat(log.of(CombatEvent.AbilityUse.class)).containsExactly(burnt(1, 5), burnt(1, 5));
    }

    /** The turn comes round though it does nothing with it. A save at the end of that turn is made first: the azer that is free then burns. */
    @ParameterizedTest
    @CsvSource({"false, 0, 1", "true, 0, 0", "true, 1000, 1"})
    void aTurnItLosesEndsToo(boolean unlessIncapacitated, int save, int burns) {
        Combatant owner = new Combatant(balor(flat(5, 5), unlessIncapacitated).saveBonuses(Map.of(Ability.WIS, save)).build());
        owner.applyEffect(EffectSpec.of(HERO, "Hold Monster", Ending.OPEN, Condition.PARALYZED).repeating(new RepeatSave(Ability.WIS, 500, true)));
        EventLog log = new EventLog();
        Encounter.builder(OPEN, List.of(owner, Skirmish.hero(HERO, 40, at(6, 5))), new LabeledRandom(3)).sink(log).build().runRound();
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(burns);
        assertThat(log.of(CombatEvent.ControlDenied.class)).hasSize(1);
    }

    /** What lasts "until the end of its turn" is still there when the turn ends. */
    @Test
    void whatLastsToTheEndOfTheTurnStillHoldsTheAzer() {
        Combatant azer = new Combatant(balor(flat(5, 5), true).build());
        azer.applyEffect(EffectSpec.of(HERO, "Stun", Ending.endOfTurnOf(BALOR), Condition.STUNNED));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(azer, Skirmish.hero(HERO, 40, at(6, 5))), new LabeledRandom(3)).sink(log).build();
        fight.runRound();
        assertThat(log.of(CombatEvent.AbilityUse.class)).isEmpty();
        fight.runRound();
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(1);
    }

    /** One that dies on its own turn has no end of it. The last hero that the fire drops ends the fight. */
    @Test
    void itEndsTheFightAndEndsWithItsOwner() {
        AbilityScores quick = new AbilityScores(10, 1000, 10, 10, 10, 10);
        Combatant balor = new Combatant(CombatantSpec.builder(BALOR, BALOR, Side.ENEMY, 5, quick, 1, 100).position(at(5, 5))
                .features(List.of(() -> new MonsterTraits.Burns(flat(5, 13), false))).build());
        Combatant hero = Skirmish.hero(HERO, 13, at(6, 5));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(balor, hero), new LabeledRandom(3)).sink(log).build();
        assertThat(fight.run()).isEqualTo(new Encounter.RunResult(1, Side.ENEMY));
        assertThat(log.of(CombatEvent.Down.class)).containsExactly(new CombatEvent.Down(HERO));

        Combatant dies = new Combatant(CombatantSpec.builder(BALOR, BALOR, Side.ENEMY, 5, quick, 1, 100).position(at(5, 5))
                .features(List.of(() -> new MonsterTraits.Burns(flat(5, 13), false))).build());
        Combatant survivor = Skirmish.hero(HERO, 13, at(6, 5));
        Encounter other = Encounter.builder(OPEN, List.of(dies, survivor), new LabeledRandom(3))
                .policyFor(c -> c == dies ? api -> dies.setHp(0) : TurnPolicy.IDLE).build();
        assertThat(other.run().winner()).isEqualTo(Side.PARTY);
        assertThat(survivor.hp()).isEqualTo(13);
    }
}
