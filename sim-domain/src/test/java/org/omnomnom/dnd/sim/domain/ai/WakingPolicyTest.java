package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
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

/**
 * Whom a creature spends its action on to wake. Damage is a flat amount and an attack is expected to hit half the time, so that a
 * creature whose attack deals 20 expects 10 of its action, and 10 of the turn of a sleeper that attacks as it does.
 */
class WakingPolicyTest {

    private static final Grid OPEN = Grid.open(30, 20);
    private static final TurnPolicy POLICY = TacticalPolicy.DEFAULT;
    private static final String HERO = "hero";
    private static final String BEAST = "beast";
    private static final String SLEEPER = "sleeper";
    private static final String SECOND_SLEEPER = "second";
    private static final String CASTER = "caster";
    private static final String FREE = "free";
    private static final String KILLER = "killer";
    private static final String WAKE = "Wake";
    private static final String BREATH = "Fire Breath";
    private static final int STURDY = 1000;
    private static final int AC = 15;
    private static final int FAILS = -50;
    /** Whoever has these acts first, and after it whoever has the others. */
    private static final AbilityScores QUICK = new AbilityScores(10, 1000, 10, 10, 10, 10);
    private static final AbilityScores SECOND = new AbilityScores(10, 500, 10, 10, 10, 10);

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    private static AttackProfile melee(int damage) {
        return SureBlow.even(AC, "Axe", AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int damage) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, STURDY).position(at).attacks(List.of(melee(damage)))
                .saveBonuses(Map.of(Ability.WIS, FAILS, Ability.DEX, FAILS));
    }

    private static Combatant hero(Cell at) {
        return new Combatant(spec(HERO, Side.PARTY, at, 20).build());
    }

    private static Combatant beast(Cell at, int damage) {
        return new Combatant(spec(BEAST, Side.ENEMY, at, damage).build());
    }

    private static EffectSpec sleep(Ending until) {
        return EffectSpec.of(BEAST, "Sleep Breath", until, Condition.UNCONSCIOUS)
                .limiting(Limits.NONE.endingOnDamage().endingOn(Limits.EndedBy.WAKING));
    }

    private static Combatant asleep(String id, Cell at, int damage) {
        Combatant ally = new Combatant(spec(id, Side.PARTY, at, damage).build());
        ally.applyEffect(sleep(Ending.OPEN));
        return ally;
    }

    /** One round in which only {@code active} does anything. */
    private static EventLog roundOf(Combatant active, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(active));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, all, new LabeledRandom(7)).policyFor(c -> c == active ? POLICY : TurnPolicy.IDLE).sink(log).build();
        fight.runRound();
        return log;
    }

    private static List<String> woken(EventLog log) {
        return log.of(ConditionChange.class).stream().filter(c -> ConditionChange.WOKEN.equals(c.cause())).map(ConditionChange::target).toList();
    }

    // ---- what it is worth ------------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"21, true", "20, true", "19, false"})
    void aSleeperIsWokenWhenItIsWorthAtLeastAsMuchAsTheAction(int sleepersDamage, boolean woken) {
        EventLog log = roundOf(hero(at(5, 5)), asleep(SLEEPER, at(4, 5), sleepersDamage), beast(at(6, 5), 1));
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(woken ? 1 : 0).allMatch(use -> use.ability().equals(WAKE));
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(woken ? 0 : 1);
        assertThat(woken(log)).hasSize(woken ? 1 : 0);
    }

    /**
     * What counts is what each is expected to do to that opponent, by its bonus and the other's Armor Class: against 25 the axe
     * hits once in twenty and is worth 1, and a sword that hits six times in ten is worth 6.
     */
    @Test
    void aSleeperThatHitsWhereTheCreatureMissesIsWoken() {
        AttackProfile sword = SureBlow.usual(25, "Sword", AttackKind.MELEE, 10, DamageType.SLASHING).reachFt(5).build();
        Combatant sleeper = new Combatant(spec(SLEEPER, Side.PARTY, at(4, 5), 1).attacks(List.of(sword)).build());
        sleeper.applyEffect(sleep(Ending.OPEN));
        assertThat(woken(roundOf(hero(at(5, 5)), sleeper, new Combatant(spec(BEAST, Side.ENEMY, at(6, 5), 1).ac(25).build())))).containsExactly(SLEEPER);
    }

    private static Combatant sleepingCaster(int spellDamage) {
        Spell bolt = new Spell("bolt", "Bolt", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, spellDamage), DamageType.FIRE));
        Combatant caster = new Combatant(spec(CASTER, Side.PARTY, at(4, 5), 2)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(bolt), List.of(), false)).build());
        caster.applyEffect(sleep(Ending.OPEN));
        return caster;
    }

    /** A caster is worth the best damage spell it can cast, which hits nine times in twenty here; the axe is worth 10. */
    @ParameterizedTest
    @CsvSource({"23, true", "22, false"})
    void aSleepingCasterIsWorthItsSpell(int spellDamage, boolean woken) {
        assertThat(woken(roundOf(hero(at(5, 5)), sleepingCaster(spellDamage), beast(at(6, 5), 1)))).hasSize(woken ? 1 : 0);
    }

    /** And of two sleepers it is the one to wake when its spell is worth more than the other's axe, 13.5 here against 12. */
    @Test
    void ofAnAxeAndABetterSpellTheSpellIsWoken() {
        assertThat(woken(roundOf(hero(at(5, 5)), asleep(SLEEPER, at(4, 6), 24), sleepingCaster(30), beast(at(6, 5), 1)))).containsExactly(CASTER);
    }

    /** A sleeper that the only opponent has charmed could do nothing to it: it sleeps on, and the creature attacks. */
    @Test
    void aSleeperCharmedByTheOpponentIsNotWoken() {
        Combatant sleeper = asleep(SLEEPER, at(4, 5), 100);
        sleeper.applyEffect(EffectSpec.of(BEAST, "Charm", Ending.OPEN, Condition.CHARMED));
        EventLog log = roundOf(hero(at(5, 5)), sleeper, beast(at(6, 5), 1));
        assertThat(woken(log)).isEmpty();
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
    }

    /** Neither has anything to attack with: the one is worth nothing, and the other's action is worth no more. */
    @Test
    void aCreatureWithNothingToDoWakesWhoeverSleeps() {
        Combatant bystander = new Combatant(spec(HERO, Side.PARTY, at(5, 5), 1).attacks(List.of()).build());
        Combatant sleeper = new Combatant(spec(SLEEPER, Side.PARTY, at(4, 5), 1).attacks(List.of()).build());
        sleeper.applyEffect(sleep(Ending.OPEN));
        assertThat(woken(roundOf(bystander, sleeper, beast(at(6, 5), 1)))).containsExactly(SLEEPER);
        assertThat(woken(roundOf(bystander, asleep(SLEEPER, at(4, 5), 1), beast(at(6, 5), 1)))).containsExactly(SLEEPER);
    }

    /** At one half to fail the save, all of its damage or half of it: three quarters. */
    private static SaveAction breath(int damage) {
        return new SaveAction(BREATH, SaveAction.Cost.ACTION, new Area.Cone(15), Ability.DEX, 15, Dice.of(0, 1, damage), DamageType.FIRE,
                List.of(), true, false, new SaveAction.Usage.PerDay(1), List.of(), null, null);
    }

    private static Combatant sleepingDragon(int breathDamage) {
        Combatant sleeper = new Combatant(spec(SLEEPER, Side.PARTY, at(4, 5), 10).saveActions(List.of(breath(breathDamage))).build());
        sleeper.applyEffect(sleep(Ending.OPEN));
        return sleeper;
    }

    /** A sleeper's bite is worth 5 and the creature's axe 10: it is woken for a breath that is worth as much, 10.5 and not 9.75. */
    @ParameterizedTest
    @CsvSource({"14, true", "13, false"})
    void aSleeperIsWorthItsBreath(int breathDamage, boolean woken) {
        assertThat(woken(roundOf(hero(at(5, 5)), sleepingDragon(breathDamage), beast(at(6, 5), 1)))).hasSize(woken ? 1 : 0);
    }

    /** Nor would it breathe at one that has charmed it. */
    @Test
    void aCharmedSleeperIsNotWokenForItsBreath() {
        Combatant sleeper = sleepingDragon(100);
        sleeper.applyEffect(EffectSpec.of(BEAST, "Charm", Ending.OPEN, Condition.CHARMED));
        assertThat(woken(roundOf(hero(at(5, 5)), sleeper, beast(at(6, 5), 1)))).isEmpty();
    }

    /** A breath that is ready is a part of what the action could do; one that is spent is not. */
    @ParameterizedTest
    @CsvSource({"59, true", "60, false"})
    void aBreathThatIsReadyCounts(int sleepersDamage, boolean breathes) {
        Combatant dragon = new Combatant(spec(HERO, Side.PARTY, at(5, 5), 20).saveActions(List.of(breath(40))).build());
        EventLog log = roundOf(dragon, asleep(SLEEPER, at(4, 5), sleepersDamage), beast(at(6, 5), 1));
        assertThat(log.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::ability).containsExactly(breathes ? BREATH : WAKE);
    }

    // ---- whom, and from how far -------------------------------------------------------------------------

    @Test
    void theOneWorthMostIsWokenAndOfEqualsTheNearest() {
        Combatant beast = beast(at(6, 5), 1);
        assertThat(woken(roundOf(hero(at(5, 5)), asleep("weaker", at(4, 5), 22), asleep("stronger", at(4, 6), 23), beast))).containsExactly("stronger");
        assertThat(woken(roundOf(hero(at(5, 5)), asleep("away", at(2, 5), 23), asleep("beside", at(4, 6), 23), beast))).containsExactly("beside");
        // The better one is worth the walk.
        EventLog log = roundOf(hero(at(5, 5)), asleep("away", at(2, 5), 24), asleep("beside", at(5, 6), 23), beast(at(20, 5), 1));
        assertThat(woken(log)).containsExactly("away");
        assertThat(log.of(CombatEvent.Move.class)).first().matches(move -> move.costFt() == 10);
    }

    /** With 30 feet it gets beside one seven cells away, past a strike of the beast. One it cannot get to this turn it does not walk towards. */
    @ParameterizedTest
    @CsvSource({"12, true", "13, false"})
    void itWalksToASleeperThatItReachesThisTurn(int x, boolean reached) {
        EventLog log = roundOf(hero(at(5, 5)), asleep(SLEEPER, at(x, 5), 50), beast(at(4, 5), 1));
        assertThat(woken(log)).hasSize(reached ? 1 : 0);
        assertThat(log.of(CombatEvent.Move.class)).hasSize(reached ? 1 : 0);
        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(reached ? 1 : 0);
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(reached ? 0 : 1);
    }

    /** The sleeper gives 40, its own action 10. A strike on the way that is expected to cost less than the 30 between them is borne. */
    @ParameterizedTest
    @CsvSource({"59, true", "60, false"})
    void itWalksPastAStrikeThatCostsLessThanWhatIsGained(int strike, boolean goes) {
        assertThat(woken(roundOf(hero(at(5, 5)), asleep(SLEEPER, at(9, 5), 80), beast(at(4, 5), strike)))).hasSize(goes ? 1 : 0);
    }

    /** An equal gains nothing in its next turn: the creature walks to it when that costs nothing, and takes no strike for it. */
    @ParameterizedTest
    @CsvSource({"11, true", "4, false"})
    void itWalksToAnEqualWhenNobodyStrikesAtIt(int beast, boolean goes) {
        assertThat(woken(roundOf(hero(at(5, 5)), asleep(SLEEPER, at(9, 5), 20), beast(at(beast, 5), 1)))).hasSize(goes ? 1 : 0);
    }

    /** Whoever is worth most cannot be reached, so the next is asked about. */
    @Test
    void aSleeperOutOfReachDoesNotStandInTheWayOfTheNext() {
        assertThat(woken(roundOf(hero(at(5, 5)), asleep("far", at(20, 5), 100), asleep("near", at(4, 5), 21), beast(at(6, 5), 1)))).containsExactly("near");
    }

    /** One that has either an action or a Bonus Action has its action for this. */
    @Test
    void aCreatureWithOneOfTheTwoActionsWakesASleeperToo() {
        Combatant hero = hero(at(5, 5));
        hero.applyEffect(EffectSpec.of(BEAST, "Slowing Breath", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        assertThat(woken(roundOf(hero, asleep(SLEEPER, at(4, 5), 21), beast(at(6, 5), 1)))).containsExactly(SLEEPER);
    }

    // ---- the rest of its turn ---------------------------------------------------------------------------

    /** The action is spent and nothing else: with the movement it has left it closes in on whom it would have attacked. */
    @ParameterizedTest
    @CsvSource({"4, 30", "2, 20", "11, 5", "12, 0"})
    void whoeverWakesAnAllyClosesInWithTheMovementItHasLeft(int sleeper, int leftFt) {
        EventLog log = roundOf(hero(at(5, 5)), asleep(SLEEPER, at(sleeper, 5), 100), beast(at(25, 5), 1));
        assertThat(woken(log)).containsExactly(SLEEPER);
        List<CombatEvent> events = log.events();
        int woke = events.indexOf(log.of(CombatEvent.AbilityUse.class).getFirst());
        List<CombatEvent> after = events.subList(woke, events.size()).stream().filter(CombatEvent.Move.class::isInstance).toList();
        assertThat(after.stream().map(CombatEvent.Move.class::cast).mapToInt(CombatEvent.Move::costFt).sum()).isEqualTo(leftFt);
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(log.of(CombatEvent.Attack.class)).isEmpty();
    }

    /** An attack that a Haste would pay for is not made, as after a spell. */
    @Test
    void whoeverWakesAnAllyAttacksNobodyThoughItIsHasted() {
        Combatant hero = hero(at(5, 5));
        hero.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, null, false));
        EventLog log = roundOf(hero, asleep(SLEEPER, at(4, 5), 100), beast(at(6, 5), 1));
        assertThat(woken(log)).containsExactly(SLEEPER);
        assertThat(log.of(CombatEvent.Attack.class)).isEmpty();
    }

    /** A caster closes in no nearer than its spell needs. */
    @Test
    void aCasterThatWokeAnAllyStaysAtTheRangeOfItsSpell() {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.INT, List.of(), List.of(SpellCatalog.FIRE_BOLT), List.of(), false);
        Combatant caster = new Combatant(spec(HERO, Side.PARTY, at(5, 5), 1).spellcasting(casting).build());
        EventLog log = roundOf(caster, asleep(SLEEPER, at(4, 5), 100), beast(at(25, 5), 1));
        assertThat(woken(log)).containsExactly(SLEEPER);
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    /** A save action, a Quickened cantrip and a mark are for the Bonus Action, which a creature that has only one of the two has not left. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whoeverWakesAnAllyKeepsItsBonusAction(boolean oneOfTheTwo) {
        SaveAction gaze = new SaveAction("Gaze", SaveAction.Cost.BONUS_ACTION, new Area.Single(60), Ability.DEX, 15, Dice.of(0, 1, 4),
                DamageType.PSYCHIC, List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        SpellcastingSpec quickens = new SpellcastingSpec(Ability.CHA, List.of(), List.of(SpellCatalog.FIRE_BOLT), List.of(), false);
        SpellcastingSpec marks = new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(SpellCatalog.HUNTERS_MARK), false);
        assertThat(uses(whoWakes(spec(HERO, Side.PARTY, at(5, 5), 20).saveActions(List.of(gaze)), oneOfTheTwo)))
                .isEqualTo(oneOfTheTwo ? List.of(WAKE) : List.of(WAKE, "Gaze"));
        assertThat(spells(whoWakes(spec(HERO, Side.PARTY, at(5, 5), 20).spellcasting(quickens)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.SORCERY, 2))), oneOfTheTwo)))
                .isEqualTo(oneOfTheTwo ? List.of() : List.of(SpellCatalog.FIRE_BOLT.name()));
        assertThat(spells(whoWakes(spec(HERO, Side.PARTY, at(5, 5), 20).spellcasting(marks)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, 2))), oneOfTheTwo)))
                .isEqualTo(oneOfTheTwo ? List.of() : List.of(SpellCatalog.HUNTERS_MARK.name()));
    }

    private static List<String> uses(EventLog log) {
        return log.of(CombatEvent.AbilityUse.class).stream().map(CombatEvent.AbilityUse::ability).toList();
    }

    private static List<String> spells(EventLog log) {
        return log.of(CombatEvent.SpellCast.class).stream().map(CombatEvent.SpellCast::spell).toList();
    }

    /** The turn of a creature that wakes the one beside it, with a beast on its other side. */
    private static EventLog whoWakes(CombatantSpec.Builder spec, boolean oneOfTheTwo) {
        Combatant helper = new Combatant(spec.build());
        if (oneOfTheTwo) {
            helper.applyEffect(EffectSpec.of(BEAST, "Slowing Breath", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        }
        EventLog log = roundOf(helper, asleep(SLEEPER, at(4, 5), 100), beast(at(6, 5), 1));
        assertThat(woken(log)).containsExactly(SLEEPER);
        assertThat(log.of(CombatEvent.Attack.class)).isEmpty();
        return log;
    }

    // ---- whom it would not help ------------------------------------------------------------------------

    /** The beast acts between the two: what lasts to its next turn is over by then, unless it lasts to the end of the sleeper's. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aSleeperThatIsAwakeByItsNextTurnAnywayIsLeft(boolean overByThen) {
        Combatant hero = new Combatant(CombatantSpec.builder(HERO, HERO, Side.PARTY, 5, QUICK, AC, STURDY).position(at(5, 5)).attacks(List.of(melee(20))).build());
        Combatant sleeper = new Combatant(spec(SLEEPER, Side.PARTY, at(4, 5), 100).build());
        Combatant beast = new Combatant(CombatantSpec.builder(BEAST, BEAST, Side.ENEMY, 5, SECOND, AC, STURDY)
                .position(at(6, 5)).build());
        sleeper.applyEffect(sleep(overByThen ? Ending.startOfTurnOf(BEAST) : Ending.endOfTurnOf(SLEEPER)));
        assertThat(woken(roundOf(hero, sleeper, beast))).hasSize(overByThen ? 0 : 1);
    }

    @Test
    void aSleeperThatSomethingElseKeepsFromActingIsLeft() {
        Combatant sleeper = asleep(SLEEPER, at(4, 5), 100);
        sleeper.applyEffect(EffectSpec.of(BEAST, "Hold", new Ending.Rounds(10), Condition.PARALYZED));
        EventLog log = roundOf(hero(at(5, 5)), sleeper, beast(at(6, 5), 1));
        assertThat(woken(log)).isEmpty();
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
    }

    // ---- Hypnotic Pattern --------------------------------------------------------------------------------

    /** Whoever casts it, with its last slot: the other side's fighter that is still free shakes the one beside it awake, which has its turn then. */
    @ParameterizedTest
    @EnumSource(Side.class)
    void bothSidesShakeTheirOwnOutOfAHypnoticPattern(Side casters) {
        Side others = casters == Side.PARTY ? Side.ENEMY : Side.PARTY;
        SpellcastingSpec casting = new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(3, 1)), List.of(), List.of(SpellCatalog.HYPNOTIC_PATTERN), false);
        Combatant caster = new Combatant(CombatantSpec.builder(CASTER, CASTER, casters, 5, QUICK, AC, STURDY).position(at(2, 5)).spellcasting(casting).build());
        Combatant charmed = new Combatant(spec(SLEEPER, others, at(16, 5), 30).build());
        Combatant free = new Combatant(CombatantSpec.builder(FREE, FREE, others, 5, SECOND, AC, STURDY)
                .position(at(15, 5)).attacks(List.of(melee(20))).saveBonuses(Map.of(Ability.WIS, 1000)).build());
        List<Combatant> all = List.of(caster, charmed, free);
        EventLog log = new EventLog();
        TurnPolicy castsIt = turn -> turn.castSpell(SpellCatalog.HYPNOTIC_PATTERN, charmed);
        Encounter.builder(OPEN, all, new LabeledRandom(7)).policyFor(c -> c == caster ? castsIt : POLICY).sink(log).build().runRound();

        assertThat(woken(log)).containsExactly(SLEEPER);
        assertThat(caster.concentratingOn()).isNull();
        assertThat(log.of(CombatEvent.Turn.class)).extracting(CombatEvent.Turn::id).containsExactly(CASTER, FREE, SLEEPER);
        assertThat(log.of(CombatEvent.ControlDenied.class)).isEmpty();
    }

    /**
     * A fight in which somebody casts a Hypnotic Pattern in the first round on {@code SLEEPER} and {@code SECOND_SLEEPER}, if they are in
     * it, and casts it anew whenever it can and concentrates on nothing. {@code FREE} stands beside them, is not caught, and acts from
     * then on; {@code KILLER} stands beside the caster and strikes it down in the second round.
     *
     * @param order the ids in the order of initiative
     */
    private static EventLog twoRoundsOfAPattern(Side casters, int slots, String... order) {
        Side others = casters == Side.PARTY ? Side.ENEMY : Side.PARTY;
        SpellcastingSpec casting = new SpellcastingSpec(
                Ability.INT, List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(3, slots)), List.of(),
                List.of(SpellCatalog.HEX, SpellCatalog.HYPNOTIC_PATTERN), false);
        Map<String, CombatantSpec.Builder> specs = Map.of(
                CASTER, spec(CASTER, casters, at(2, 5), 1).attacks(List.of()).spellcasting(casting),
                FREE, spec(FREE, others, at(15, 5), 20).saveBonuses(Map.of(Ability.WIS, 1000)),
                SLEEPER, spec(SLEEPER, others, at(16, 5), 30),
                SECOND_SLEEPER, spec(SECOND_SLEEPER, others, at(16, 6), 30),
                KILLER, spec(KILLER, others, at(3, 5), 2 * STURDY));
        Map<String, Combatant> all = new LinkedHashMap<>();
        for (String id : order) {
            all.put(id, new Combatant(specs.get(id).abilities(new AbilityScores(10, 10_000 - 1000 * all.size(), 10, 10, 10, 10)).build()));
        }
        Combatant caster = all.get(CASTER);
        TurnPolicy castsIt = turn -> {
            if (caster.concentratingOn() == null) {
                turn.castSpell(SpellCatalog.HYPNOTIC_PATTERN, all.get(SLEEPER));
            }
        };
        TurnPolicy onceItIsCast = turn -> {
            if (caster.concentratingOn() != null) {
                POLICY.act(turn);
            }
        };
        Map<String, TurnPolicy> policies = Map.of(CASTER, castsIt, FREE, onceItIsCast, KILLER, onceItIsCast);
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.copyOf(all.values()), new LabeledRandom(7))
                .policyFor(c -> policies.getOrDefault(c.id(), TurnPolicy.IDLE)).sink(log).build();
        fight.runRound();
        fight.runRound();
        return log;
    }

    /** Whose turns the pattern took. */
    private static List<String> denied(EventLog log) {
        return log.of(CombatEvent.ControlDenied.class).stream().map(CombatEvent.ControlDenied::victim).toList();
    }

    /**
     * To wake the last sleeper is to end the caster's concentration, and the caster casts its pattern anew when its turn comes. So
     * the last is left while the caster has a slot for that, whether the caster acts before it or after it.
     */
    @ParameterizedTest
    @EnumSource(Side.class)
    void theLastSleeperIsLeftWhileTheCasterHasASlotForThePattern(Side casters) {
        EventLog sleeperNext = twoRoundsOfAPattern(casters, 4, FREE, SLEEPER, CASTER);
        assertThat(woken(sleeperNext)).isEmpty();
        assertThat(sleeperNext.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(denied(sleeperNext)).containsExactly(SLEEPER);

        EventLog casterNext = twoRoundsOfAPattern(casters, 4, FREE, CASTER, SLEEPER);
        assertThat(woken(casterNext)).isEmpty();
        assertThat(casterNext.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(denied(casterNext)).containsExactly(SLEEPER, SLEEPER);
    }

    /** While somebody else is still held the caster keeps its concentration, and casts nothing anew. */
    @Test
    void oneOfTwoSleepersIsWokenThoughTheCasterIsNext() {
        EventLog log = twoRoundsOfAPattern(Side.PARTY, 4, FREE, CASTER, SLEEPER, SECOND_SLEEPER);
        assertThat(woken(log)).containsExactly(SLEEPER);
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(denied(log)).containsExactly(SLEEPER, SECOND_SLEEPER, SECOND_SLEEPER);
    }

    /** Everybody knows how many slots a caster has left. One that has none for the pattern, but for a Hex, cannot cast it anew. */
    @Test
    void theLastSleeperOfACasterThatIsOutOfSlotsIsWoken() {
        EventLog casterNext = twoRoundsOfAPattern(Side.PARTY, 1, FREE, CASTER, SLEEPER);
        assertThat(woken(casterNext)).containsExactly(SLEEPER);
        assertThat(denied(casterNext)).containsExactly(SLEEPER);

        EventLog sleeperNext = twoRoundsOfAPattern(Side.PARTY, 1, FREE, SLEEPER, CASTER);
        assertThat(woken(sleeperNext)).containsExactly(SLEEPER);
        assertThat(denied(sleeperNext)).isEmpty();
    }

    /** A creature that has either an action or a Bonus Action knows as much. */
    @Test
    void aCreatureWithOneOfTheTwoActionsLeavesTheLastSleeperToo() {
        SpellcastingSpec casting = new SpellcastingSpec(
                Ability.INT, List.of(new SpellcastingSpec.Slot(3, 4)), List.of(), List.of(SpellCatalog.HYPNOTIC_PATTERN), false);
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), 20).abilities(QUICK).build());
        hero.applyEffect(EffectSpec.of(BEAST, "Slowing Breath", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        Combatant caster = new Combatant(spec(BEAST, Side.ENEMY, at(6, 5), 1).abilities(SECOND).spellcasting(casting).build());
        caster.setConcentratingOn(SpellCatalog.HYPNOTIC_PATTERN.id());
        Combatant sleeper = new Combatant(spec(SLEEPER, Side.PARTY, at(4, 5), 100).build());
        sleeper.applyEffect(sleep(Ending.OPEN).heldBy(BEAST));
        assertThat(woken(roundOf(hero, caster, sleeper))).isEmpty();
    }

    /** The pattern goes with its caster: there is nobody left to wake. */
    @Test
    void nobodyIsLeftAsleepByACasterThatIsDown() {
        EventLog log = twoRoundsOfAPattern(Side.PARTY, 4, KILLER, FREE, CASTER, SLEEPER);
        assertThat(log.of(CombatEvent.ConcentrationBroken.class)).hasSize(1);
        assertThat(log.of(CombatEvent.AbilityUse.class)).isEmpty();
        assertThat(denied(log)).containsExactly(SLEEPER);
    }

    /** A dragon's sleep needs no concentration: that the dragon is next changes nothing, though it concentrates on something else. */
    @Test
    void theSleeperOfABreathIsWokenThoughTheDragonIsNext() {
        SpellcastingSpec casting = new SpellcastingSpec(
                Ability.CHA, List.of(new SpellcastingSpec.Slot(3, 4)), List.of(), List.of(SpellCatalog.HOLD_PERSON), false);
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), 20).abilities(QUICK).build());
        Combatant dragon = new Combatant(spec(BEAST, Side.ENEMY, at(6, 5), 1).abilities(SECOND).spellcasting(casting).build());
        dragon.setConcentratingOn(SpellCatalog.HOLD_PERSON.id());
        Combatant sleeper = asleep(SLEEPER, at(4, 5), 100);
        sleeper.applyEffect(EffectSpec.of(BEAST, "Curse", Ending.OPEN, Condition.POISONED).heldBy(BEAST));
        assertThat(woken(roundOf(hero, dragon, sleeper))).containsExactly(SLEEPER);
    }

    /** An action that would do its own side more harm than good is no worse than none: no strike is taken for an ally worth nothing. */
    @Test
    void nobodyTakesAStrikeForNothing() {
        boolean[] woke = {true};
        Combatant hero = hero(at(5, 5));
        Combatant harmless = new Combatant(spec(SLEEPER, Side.PARTY, at(9, 5), 1).attacks(List.of()).build());
        harmless.applyEffect(sleep(Ending.OPEN));
        Combatant beast = beast(at(4, 5), 1);
        TurnPolicy asks = (TurnApi turn) -> woke[0] = WakingTactics.wokeAnAlly(turn, new MovementTactics(turn, TacticsWeights.DEFAULT), beast, () -> -5);
        Encounter.builder(OPEN, List.of(hero, harmless, beast), new LabeledRandom(7)).policyFor(c -> c == hero ? asks : TurnPolicy.IDLE).build().runRound();
        assertThat(woke[0]).isFalse();
    }

    /** It asks nobody about anything when nobody sleeps: what its action is worth is not worked out a second time. */
    @Test
    void whatTheActionIsWorthIsAskedOnlyWhenSomebodySleeps() {
        boolean[] asked = {false};
        Combatant hero = hero(at(5, 5));
        Combatant beast = beast(at(6, 5), 1);
        TurnPolicy asks = (TurnApi turn) -> assertThat(WakingTactics.wokeAnAlly(turn, new MovementTactics(turn, TacticsWeights.DEFAULT), beast, () -> {
            asked[0] = true;
            return 0;
        })).isFalse();
        List<Combatant> all = List.of(hero, new Combatant(spec("friend", Side.PARTY, at(4, 5), 30).build()), beast);
        Encounter.builder(OPEN, all, new LabeledRandom(7)).policyFor(c -> c == hero ? asks : TurnPolicy.IDLE).build().runRound();
        assertThat(asked[0]).isFalse();
    }
}
