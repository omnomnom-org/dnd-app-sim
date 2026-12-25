package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.Walks;

/**
 * Help that arrives: whom the shared policy heals and with what, how far it walks to do it, when a creature heals or
 * buffs itself, and that a heal which cannot be delivered never costs the turn. Every weapon here hits on anything
 * but a natural 1 for a fixed amount, and the policy expects a hit half the time ({@link SureBlow}), so the numbers a rule
 * turns on are exact.
 */
class HelpPolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#even} hits it half the time. */
    private static final int AC = 15;
    private static final long SEED = 11;
    private static final Grid FIELD = Grid.open(30, 12);
    private static final String HEALER = "healer";
    private static final String ALLY = "ally";
    private static final String FOE = "foe";
    private static final String FIGHTER = "fighter";
    private static final String GUARD = "guard";
    private static final String SWORD = "Sword";
    private static final String CURE = "Cure Wounds";
    private static final String WORD = "Healing Word";
    private static final String FLAME = "Sacred Flame";
    private static final String BLESS = "bless";
    private static final String WARD = "ward";

    private static final TurnPolicy POLICY = TacticalPolicy.DEFAULT;

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    private static AttackProfile swordOf(int damage) {
        return SureBlow.even(AC, SWORD, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.of(10, 10, 10, 10, 16, 10), AC, hp).position(at);
    }

    private static Combatant creature(String id, Side side, Cell at, int hp, AttackProfile... attacks) {
        return new Combatant(spec(id, side, at, hp).attacks(List.of(attacks)).build());
    }

    /** A level 5 creature of 100 Hit Points with Wisdom 16, slots of levels 1 and 3, and these cantrips and spells. */
    private static CombatantSpec.Builder casterSpec(Cell at, List<Spell> cantrips, Spell... spells) {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.WIS,
                List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(3, 2)), cantrips, List.of(spells), false);
        return spec(HEALER, Side.PARTY, at, 100).spellcasting(casting);
    }

    /** A caster with no weapon, whose action goes to Sacred Flame when it goes to nothing else. */
    private static Combatant caster(Cell at, Spell... spells) {
        return new Combatant(casterSpec(at, List.of(SpellCatalog.SACRED_FLAME), spells).build());
    }

    /** A paladin: a sword, a pool of Lay on Hands, these spells and no cantrip, so that its action is its sword's. */
    private static Combatant paladin(Cell at, int pool, int swordDamage, Spell... spells) {
        return new Combatant(casterSpec(at, List.of(), spells)
                .attacks(List.of(swordOf(swordDamage)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, pool)))
                .build());
    }

    /** An ally of 100 Hit Points that has this many left; at 0 it lies stable, so that it rolls nothing of its own. */
    private static Combatant companion(String id, Cell at, int hpLeft, AttackProfile... attacks) {
        Combatant c = creature(id, Side.PARTY, at, 100, attacks);
        CombatantTestAccess.setHp(c, hpLeft);
        c.stabilize();
        return c;
    }

    /** One round in which {@code actor} is played by the policy and everybody else stands still. */
    private static EventLog turn(Grid grid, Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(grid, all, new LabeledRandom(SEED))
                .policyFor(c -> c == actor ? POLICY : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    /** A fight in which {@code actor} is played by the policy and everybody else stands still, ready for its rounds. */
    private static Encounter fight(EventLog log, Grid grid, Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        Encounter e = Encounter.builder(grid, all, new LabeledRandom(SEED))
                .policyFor(c -> c == actor ? POLICY : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        return e;
    }

    private static int feetBetween(Combatant a, Combatant b) {
        return GridMath.distanceFt(a.position(), b.position());
    }

    private static List<String> castBy(EventLog log, String caster) {
        return log.of(CombatEvent.SpellCast.class).stream().filter(s -> s.caster().equals(caster)).map(CombatEvent.SpellCast::spell).toList();
    }

    private static List<CombatEvent.Move> movesOf(EventLog log, String id) {
        return log.of(CombatEvent.Move.class).stream().filter(m -> m.id().equals(id)).toList();
    }

    private static List<String> attackedBy(EventLog log, String attacker) {
        return log.of(CombatEvent.Attack.class).stream().filter(a -> a.attacker().equals(attacker)).map(CombatEvent.Attack::target).toList();
    }

    // ---- a touch that has to be carried ----------------------------------------------------------

    @Test
    void aHealerWalksToAnAllyAtZeroHitPointsAndTouchesIt() {
        // 30 ft off: five steps bring the healer beside it, and the heal is cast the same turn.
        Combatant healer = caster(at(1, 5), SpellCatalog.CURE_WOUNDS);
        Combatant down = companion(ALLY, at(7, 5), 0);

        EventLog log = turn(FIELD, healer, down, creature(FOE, Side.ENEMY, at(28, 5), 100));

        assertThat(movesOf(log, HEALER)).containsExactly(Walks.straight(HEALER, at(1, 5), at(6, 5), 25));
        assertThat(castBy(log, HEALER)).containsExactly(CURE);
        assertThat(down.isConscious()).isTrue();
    }

    @Test
    void aHealerThatCannotArriveWalksTowardsTheAllyAndStillUsesItsAction() {
        // 60 ft off: the healer gets half-way, cannot touch, and casts what it has at the opponent in range. Before,
        // the heal was attempted from where it stood, refused, and the turn was over.
        Combatant healer = caster(at(1, 5), SpellCatalog.CURE_WOUNDS);
        Combatant down = companion(ALLY, at(13, 5), 0);

        EventLog log = turn(FIELD, healer, down, creature(FOE, Side.ENEMY, at(18, 5), 100));

        assertThat(movesOf(log, HEALER)).containsExactly(Walks.straight(HEALER, at(1, 5), at(7, 5), 30));
        assertThat(castBy(log, HEALER)).containsExactly(FLAME);
        assertThat(down.isDying()).isTrue();
        assertThat(healer.slotCount(1)).isEqualTo(4);
    }

    @Test
    void aHealingWordInRangeRaisesAnAllyAndLeavesTheAction() {
        Combatant healer = caster(at(1, 5), SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD);
        Combatant down = companion(ALLY, at(9, 5), 0);

        EventLog log = turn(FIELD, healer, down, creature(FOE, Side.ENEMY, at(12, 5), 100));

        assertThat(castBy(log, HEALER)).containsExactly(WORD, FLAME);
        assertThat(movesOf(log, HEALER)).isEmpty();
        assertThat(down.isConscious()).isTrue();
    }

    @Test
    void anAllyAtZeroBeyondTheWordIsWalkedToForTheTouch() {
        // 70 ft off: the word does not carry, so the healer walks for its touch, and is then within the word's range.
        Combatant healer = caster(at(1, 5), SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD);
        Combatant down = companion(ALLY, at(15, 5), 0);

        EventLog log = turn(FIELD, healer, down, creature(FOE, Side.ENEMY, at(18, 5), 100));

        assertThat(movesOf(log, HEALER)).containsExactly(Walks.straight(HEALER, at(1, 5), at(7, 5), 30));
        assertThat(castBy(log, HEALER)).containsExactly(WORD, FLAME);
        assertThat(down.isConscious()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"39, true", "40, false"})
    void anAllyIsWalkedToBelowTwoFifthsOfItsHitPointsAndNotAtTwoFifths(int hpLeft, boolean healed) {
        Combatant healer = caster(at(1, 5), SpellCatalog.CURE_WOUNDS);
        Combatant hurt = companion(ALLY, at(5, 5), hpLeft);

        EventLog log = turn(FIELD, healer, hurt, creature(FOE, Side.ENEMY, at(11, 5), 100));

        assertThat(castBy(log, HEALER)).containsExactly(healed ? CURE : FLAME);
        assertThat(feetBetween(healer, hurt)).isEqualTo(healed ? 5 : 20);
        assertThat(Integer.signum(hurt.hp() - hpLeft)).isEqualTo(healed ? 1 : 0);
    }

    @Test
    void aHealerThatWillNotLeaveAReachGoesAsFarAsItMayAndSpeaksTheWordFromThere() {
        // The guard beside it would strike for 50 if it left, 25 as the policy expects it, and it risks a quarter of
        // the 50 Hit Points it has left: it will not go. Its ally is 65 ft off, five feet beyond the word. It takes
        // the one step that stays in the guard's reach, speaks the word from there, and keeps its action.
        Combatant healer = caster(at(5, 5), SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD);
        CombatantTestAccess.setHp(healer, 50);
        Combatant guard = creature(GUARD, Side.ENEMY, at(5, 6), 100, swordOf(50));
        Combatant hurt = companion(ALLY, at(18, 5), 30);

        EventLog log = turn(FIELD, healer, hurt, guard);

        assertThat(movesOf(log, HEALER)).hasSize(1);
        assertThat(feetBetween(healer, guard)).isEqualTo(5);
        assertThat(feetBetween(healer, hurt)).isEqualTo(60);
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(castBy(log, HEALER)).containsExactly(WORD, FLAME);
        assertThat(hurt.hp()).isGreaterThan(30);
    }

    // ---- a heal that reaches comes before one that must be carried --------------------------------

    @Test
    void aWordThatReachesAConsciousAllyIsSpokenAndNoWalkIsMadeForTheTouch() {
        // 20 ft off and below two fifths. The touch would take a walk and the action; the word reaches from here.
        Combatant healer = caster(at(1, 5), SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD);
        Combatant hurt = companion(ALLY, at(5, 5), 30);

        EventLog log = turn(FIELD, healer, hurt, creature(FOE, Side.ENEMY, at(11, 5), 100));

        assertThat(castBy(log, HEALER)).containsExactly(WORD, FLAME);
        assertThat(movesOf(log, HEALER)).isEmpty();
        assertThat(hurt.hp()).isGreaterThan(30);
    }

    @Test
    void aConsciousAllyWithinTouchGetsTheTouchThoughTheWordReachesToo() {
        // Both heals reach from where the healer stands, so no walk is in question: the stronger one is cast.
        Combatant healer = caster(at(4, 5), SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD);
        Combatant hurt = companion(ALLY, at(5, 5), 30);

        EventLog log = turn(FIELD, healer, hurt, creature(FOE, Side.ENEMY, at(11, 5), 100));

        assertThat(castBy(log, HEALER)).containsExactly(CURE);
        assertThat(hurt.hp()).isGreaterThan(30);
    }

    @Test
    void anAllyAtZeroWithinTouchGetsTheWordAndTheHealerKeepsItsAction() {
        Combatant healer = caster(at(4, 5), SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD);
        Combatant down = companion(ALLY, at(5, 5), 0);

        EventLog log = turn(FIELD, healer, down, creature(FOE, Side.ENEMY, at(11, 5), 100));

        assertThat(castBy(log, HEALER)).containsExactly(WORD, FLAME);
        assertThat(down.isConscious()).isTrue();
    }

    @Test
    void aHealerWhoseBonusActionIsSpentWalksForTheTouchThoughItsWordWouldReach() {
        // The paladin lays hands on itself first, which takes its Bonus Action: the word cannot be spoken this turn,
        // so nothing of its own reaches the ally 20 ft off, and the touch is carried there.
        Combatant paladin = paladin(at(1, 5), 40, 5, SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD);
        CombatantTestAccess.setHp(paladin, 30);
        Combatant hurt = companion(ALLY, at(5, 5), 20);

        EventLog log = turn(FIELD, paladin, hurt, creature(FOE, Side.ENEMY, at(28, 5), 100));

        assertThat(log.of(CombatEvent.Heal.class)).containsExactly(new CombatEvent.Heal(HEALER, HEALER, 40));
        assertThat(movesOf(log, HEALER)).containsExactly(Walks.straight(HEALER, at(1, 5), at(4, 5), 15));
        assertThat(castBy(log, HEALER)).containsExactly(CURE);
        assertThat(hurt.hp()).isGreaterThan(20);
    }

    // ---- a walk for a heal must be worth the heal ---------------------------------------------------

    /**
     * A touch restores 12 on average. Leaving the guard's reach is expected to cost half its sword: 11 for a sword of
     * 22, 12 for one of 24. The healer has all its 100 Hit Points and would risk 25 of them, so only the worth of the
     * heal holds it back: for a conscious ally the walk is made when it costs less than the heal restores. For an
     * ally at 0 Hit Points the worth of the heal is not asked.
     */
    @ParameterizedTest
    @CsvSource({"22, 30, true", "24, 30, false", "24, 0, true"})
    void aConsciousAllyIsWalkedToOnlyWhenTheStrikeOnTheWayCostsLessThanTheHealRestores(int guardsSword, int hpLeft, boolean walks) {
        Combatant healer = caster(at(5, 5), SpellCatalog.CURE_WOUNDS);
        Combatant guard = creature(GUARD, Side.ENEMY, at(5, 6), 100, swordOf(guardsSword));
        Combatant hurt = companion(ALLY, at(10, 5), hpLeft);

        EventLog log = turn(FIELD, healer, hurt, guard);

        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(walks ? 1 : 0);
        assertThat(castBy(log, HEALER)).containsExactly(walks ? CURE : FLAME);
        assertThat(feetBetween(healer, hurt)).isEqualTo(walks ? 5 : 25);
    }

    /**
     * A heal restores no more than was lost. An ally of 10 Hit Points with 3 left can get 7 back, not the 12 a touch
     * averages: the walk is made past a sword of 12, expected to cost 6, and not past one of 14, expected to cost 7.
     */
    @ParameterizedTest
    @CsvSource({"12, true", "14, false"})
    void aHealIsWorthNoMoreThanItsPatientHasLost(int guardsSword, boolean walks) {
        Combatant healer = caster(at(5, 5), SpellCatalog.CURE_WOUNDS);
        Combatant guard = creature(GUARD, Side.ENEMY, at(5, 6), 100, swordOf(guardsSword));
        Combatant small = creature(ALLY, Side.PARTY, at(10, 5), 10);
        CombatantTestAccess.setHp(small, 3);

        EventLog log = turn(FIELD, healer, small, guard);

        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(walks ? 1 : 0);
        assertThat(castBy(log, HEALER)).containsExactly(walks ? CURE : FLAME);
    }

    // ---- nobody out of reach stands in the way of the next ----------------------------------------

    @Test
    void anAllyAtZeroOutOfReachDoesNotKeepTheHealFromOneThatCanBeHealed() {
        // The fallen ally is 120 ft off: no heal reaches it and no walk arrives this turn. The hurt one 20 ft off is
        // next in need and is healed; the healer does not set out for the fallen one on a turn it healed somebody.
        Combatant healer = caster(at(1, 5), SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD);
        Combatant down = companion("fallen", at(25, 5), 0);
        Combatant hurt = companion(ALLY, at(5, 5), 30);

        EventLog log = turn(FIELD, healer, down, hurt, creature(FOE, Side.ENEMY, at(11, 5), 100));

        assertThat(castBy(log, HEALER)).containsExactly(WORD, FLAME);
        assertThat(hurt.hp()).isGreaterThan(30);
        assertThat(down.isDying()).isTrue();
        assertThat(movesOf(log, HEALER)).isEmpty();
    }

    @Test
    void aHealerHealsItselfWhenTheAllyAtZeroCannotBeReached() {
        // 100 ft off, and the healer has the word only: it cannot be healed this turn. The healer is next in need.
        Combatant healer = caster(at(1, 5), SpellCatalog.HEALING_WORD);
        CombatantTestAccess.setHp(healer, 10);
        Combatant down = companion(ALLY, at(21, 5), 0);

        EventLog log = turn(FIELD, healer, down, creature(FOE, Side.ENEMY, at(11, 5), 100));

        assertThat(castBy(log, HEALER)).containsExactly(WORD, FLAME);
        assertThat(healer.hp()).isGreaterThan(10);
        assertThat(down.isDying()).isTrue();
    }

    @Test
    void aHealerThatWillNotSpendItsActionOnItselfHealsTheNextInNeed() {
        // The druid is the worse off, and against a sword of 26 its touch does not buy a round: it does not heal
        // itself. That does not keep the touch from the ally beside it, which is next in need.
        Combatant druid = caster(at(5, 5), SpellCatalog.CURE_WOUNDS);
        CombatantTestAccess.setHp(druid, 20);
        Combatant hurt = companion(ALLY, at(6, 5), 30);

        EventLog log = turn(FIELD, druid, hurt, creature(FOE, Side.ENEMY, at(8, 5), 100, swordOf(26)));

        assertThat(castBy(log, HEALER)).containsExactly(CURE);
        assertThat(hurt.hp()).isGreaterThan(30);
        assertThat(druid.hp()).isEqualTo(20);
    }

    @Test
    void whenNobodyCanBeHealedTheHealerSetsOutForTheNeediestAlly() {
        // Both are 60 ft off, one each way, and the touch is all the healer has: neither can be healed this turn.
        // It walks towards the one at 0 Hit Points, whichever comes first in the roster, and then casts what it has.
        Combatant healer = caster(at(14, 5), SpellCatalog.CURE_WOUNDS);
        Combatant hurt = companion(ALLY, at(2, 5), 30);
        Combatant down = companion("fallen", at(26, 5), 0);

        EventLog log = turn(FIELD, healer, hurt, down, creature(FOE, Side.ENEMY, at(14, 11), 100));

        assertThat(movesOf(log, HEALER)).containsExactly(Walks.straight(HEALER, at(14, 5), at(20, 5), 30));
        assertThat(castBy(log, HEALER)).containsExactly(FLAME);
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
    }

    // ---- a walk for an ally is not taken back ------------------------------------------------------

    @Test
    void aHealerWhoseAllyIsMoreThanAMoveAwayGetsNearerEveryRoundAndHealsWhenItArrives() {
        // 40 ft off, one move and two steps. With its opponent out of reach behind it the paladin used to Dash back
        // to where it began, every round. A turn that walked for an ally takes no Dash.
        Combatant paladin = paladin(at(10, 5), 0, 5, SpellCatalog.CURE_WOUNDS);
        Combatant down = companion(ALLY, at(18, 5), 0);
        EventLog log = new EventLog();
        Encounter fight = fight(log, Grid.open(40, 12), paladin, down, creature(FOE, Side.ENEMY, at(4, 5), 100));

        fight.runRound();
        assertThat(feetBetween(paladin, down)).isEqualTo(10);
        assertThat(down.isDying()).isTrue();
        fight.runRound();

        assertThat(feetBetween(paladin, down)).isEqualTo(5);
        assertThat(down.isConscious()).isTrue();
        assertThat(castBy(log, HEALER)).containsExactly(CURE);
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
    }

    @Test
    void aClericWalkingToAFarAllyStillCastsWhatReachesAndNeverTurnsBack() {
        // 70 ft off. From where the first move ends its cantrip still reaches the opponent; from where the second
        // ends, nothing does, and it stays there rather than Dash back. The third round it arrives and heals.
        Combatant cleric = caster(at(10, 5), SpellCatalog.CURE_WOUNDS);
        Combatant down = companion(ALLY, at(24, 5), 0);
        EventLog log = new EventLog();
        Encounter fight = fight(log, Grid.open(40, 12), cleric, down, creature(FOE, Side.ENEMY, at(4, 5), 100));

        List<Integer> feetAfterEachRound = new ArrayList<>();
        for (int round = 0; round < 3; round++) {
            fight.runRound();
            feetAfterEachRound.add(feetBetween(cleric, down));
        }

        assertThat(feetAfterEachRound).containsExactly(40, 10, 5);
        assertThat(castBy(log, HEALER)).containsExactly(FLAME, CURE);
        assertThat(down.isConscious()).isTrue();
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
    }

    @Test
    void aCasterWalkingToAFarAllyToBlessItGetsNearerEveryRoundAndBlessesWhenInRange() {
        // The fighter is 125 ft off and the blessing carries 30: three moves and a step. The opponent behind the
        // priest is out of its sword's reach after the first, and it does not Dash back to it.
        Combatant priest = paladin(at(8, 5), 0, 2, SpellCatalog.BLESS);
        Combatant fighter = companion(FIGHTER, at(33, 5), 100, swordOf(20));
        EventLog log = new EventLog();
        Encounter fight = fight(log, Grid.open(40, 12), priest, fighter, creature(FOE, Side.ENEMY, at(6, 5), 100));

        List<Integer> feetAfterEachRound = new ArrayList<>();
        for (int round = 0; round < 4; round++) {
            fight.runRound();
            feetAfterEachRound.add(feetBetween(priest, fighter));
        }

        assertThat(feetAfterEachRound).containsExactly(95, 65, 35, 30);
        assertThat(log.of(CombatEvent.BuffApplied.class))
                .containsExactly(new CombatEvent.BuffApplied(HEALER, BLESS, FIGHTER), new CombatEvent.BuffApplied(HEALER, BLESS, HEALER));
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
    }

    @Test
    void aHealerThatCouldMakeNoWalkForItsAllyMayStillDash() {
        // The fallen ally lies walled in, 10 ft off, and the paladin already stands as near as anybody can get: there
        // is no walk to make for it. Only a walk made for an ally keeps a creature from Dashing. Its opponent is 60 ft
        // off and has nothing to strike with, so the paladin Dashes up to it.
        Grid.Builder walled = Grid.builder(30, 12);
        for (Cell wall : List.of(at(2, 1), at(3, 1), at(4, 1), at(2, 2), at(4, 2), at(2, 3), at(3, 3), at(4, 3))) {
            walled.wall(wall);
        }
        Combatant paladin = paladin(at(5, 2), 0, 5, SpellCatalog.CURE_WOUNDS);
        Combatant down = companion(ALLY, at(3, 2), 0);
        Combatant foe = creature(FOE, Side.ENEMY, at(17, 2), 100);

        EventLog log = turn(walled.build(), paladin, down, foe);

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(new CombatEvent.Dash(HEALER));
        assertThat(feetBetween(paladin, foe)).isEqualTo(5);
        assertThat(down.isDying()).isTrue();
    }

    // ---- a creature as its own patient -----------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"39, true", "40, false"})
    void aPaladinAloneLaysHandsOnItselfBelowTwoFifthsAndAttacksTheSameTurn(int hpLeft, boolean healed) {
        Combatant paladin = paladin(at(5, 5), 30, 5);
        CombatantTestAccess.setHp(paladin, hpLeft);

        EventLog log = turn(FIELD, paladin, creature(FOE, Side.ENEMY, at(6, 5), 100));

        assertThat(log.of(CombatEvent.Heal.class)).hasSize(healed ? 1 : 0).isSubsetOf(new CombatEvent.Heal(HEALER, HEALER, 30));
        assertThat(attackedBy(log, HEALER)).containsExactly(FOE);
        assertThat(paladin.hp()).isEqualTo(healed ? hpLeft + 30 : hpLeft);
    }

    @Test
    void aPaladinThatLaidHandsOnItselfStillReachesItsOwnTouch() {
        // Lay on Hands takes the Bonus Action, and its 5 points leave the paladin at 15 of 100: still in need. The
        // word wants the Bonus Action that is gone; the touch is worth the action against a sword of 4 (12 for 2).
        Combatant paladin = paladin(at(5, 5), 5, 5, SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD);
        CombatantTestAccess.setHp(paladin, 10);

        EventLog log = turn(FIELD, paladin, creature(FOE, Side.ENEMY, at(6, 5), 100, swordOf(4)));

        assertThat(log.of(CombatEvent.Heal.class)).containsExactly(new CombatEvent.Heal(HEALER, HEALER, 5));
        assertThat(castBy(log, HEALER)).containsExactly(CURE);
        assertThat(attackedBy(log, HEALER)).isEmpty();
    }

    @Test
    void aClericAloneSpeaksAHealingWordToItselfAndThenCasts() {
        Combatant cleric = caster(at(5, 5), SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD);
        CombatantTestAccess.setHp(cleric, 30);

        EventLog log = turn(FIELD, cleric, creature(FOE, Side.ENEMY, at(8, 5), 100, swordOf(100)));

        // The word comes before the touch whatever the enemy threatens: it costs no action.
        assertThat(castBy(log, HEALER)).containsExactly(WORD, FLAME);
        assertThat(cleric.hp()).isGreaterThan(30);
    }

    /** A touch on oneself heals 2d8 + 3, 12 on average. The enemy's sword is expected to deal half its damage a round. */
    @ParameterizedTest
    @CsvSource({"22, true", "24, true", "26, false"})
    void theActionGoesToHealingOneselfOnlyWhenTheHealBuysARound(int swordDamage, boolean heals) {
        Combatant druid = caster(at(5, 5), SpellCatalog.CURE_WOUNDS);
        CombatantTestAccess.setHp(druid, 30);

        EventLog log = turn(FIELD, druid, creature(FOE, Side.ENEMY, at(8, 5), 100, swordOf(swordDamage)));

        assertThat(castBy(log, HEALER)).containsExactly(heals ? CURE : FLAME);
        assertThat(Integer.signum(druid.hp() - 30)).isEqualTo(heals ? 1 : 0);
    }

    /** An enemy that the healer has charmed cannot turn on it: its sword does not count, and a touch buys the round. */
    @ParameterizedTest
    @CsvSource({HEALER + ", true", "somebody-else, false"})
    void anEnemyThatTheHealerHasCharmedIsNothingToFear(String charmer, boolean heals) {
        Combatant druid = caster(at(5, 5), SpellCatalog.CURE_WOUNDS);
        CombatantTestAccess.setHp(druid, 30);
        Combatant foe = creature(FOE, Side.ENEMY, at(8, 5), 100, swordOf(26));
        foe.applyEffect(EffectSpec.of(charmer, "Charm", Ending.OPEN, Condition.CHARMED));

        EventLog log = turn(FIELD, druid, foe);

        assertThat(castBy(log, HEALER)).containsExactly(heals ? CURE : FLAME);
    }

    /** What a caster is expected to do to the healer is weighed too: 12 of the touch against 21 of a Fireball, and 6.6 of a Fire Bolt. */
    @ParameterizedTest
    @CsvSource({"3, false", "0, true"})
    void theActionGoesToHealingOneselfOnlyWhenTheHealBuysARoundOfSpells(int slotOfLevel3, boolean heals) {
        Combatant druid = caster(at(5, 5), SpellCatalog.CURE_WOUNDS);
        CombatantTestAccess.setHp(druid, 30);
        SpellcastingSpec casting = new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(3, slotOfLevel3)),
                List.of(SpellCatalog.FIRE_BOLT), List.of(SpellCatalog.FIREBALL), false);

        EventLog log = turn(FIELD, druid, new Combatant(spec(FOE, Side.ENEMY, at(8, 5), 100).spellcasting(casting).build()));

        assertThat(castBy(log, HEALER)).containsExactly(heals ? CURE : FLAME);
    }

    /**
     * A ray for 18 at a spell attack bonus of 6 is expected to do 10.8 to a healer in armour of 15, and 13.5 to one of 12. With
     * a sword for 15 beside it the enemy does one or the other, not both.
     */
    @ParameterizedTest
    @CsvSource({"15, true", "12, false"})
    void aSpellAttackOnTheHealerIsWeighedByItsArmorClass(int armorClass, boolean heals) {
        Combatant druid = new Combatant(casterSpec(at(5, 5), List.of(SpellCatalog.SACRED_FLAME), SpellCatalog.CURE_WOUNDS).ac(armorClass).build());
        CombatantTestAccess.setHp(druid, 30);
        Spell ray = new Spell("ray", "Ray", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 18), DamageType.FIRE));
        Combatant foe = new Combatant(spec(FOE, Side.ENEMY, at(8, 5), 100).attacks(List.of(swordOf(15)))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(ray), List.of(), false)).build());

        EventLog log = turn(FIELD, druid, foe);

        assertThat(castBy(log, HEALER)).containsExactly(heals ? CURE : FLAME);
    }

    @Test
    void anEnemyThatCannotActThreatensNothingWhenTheHealIsWeighed() {
        Combatant druid = caster(at(5, 5), SpellCatalog.CURE_WOUNDS);
        CombatantTestAccess.setHp(druid, 30);
        Combatant stunned = creature(FOE, Side.ENEMY, at(8, 5), 100, swordOf(26));
        stunned.addCondition(Condition.STUNNED);

        EventLog log = turn(FIELD, druid, stunned);

        assertThat(castBy(log, HEALER)).containsExactly(CURE);
    }

    @Test
    void anAllyAtZeroIsHealedBeforeTheHealerItself() {
        Combatant healer = caster(at(1, 5), SpellCatalog.HEALING_WORD);
        CombatantTestAccess.setHp(healer, 10);
        Combatant down = companion(ALLY, at(9, 5), 0);

        turn(FIELD, healer, down, creature(FOE, Side.ENEMY, at(12, 5), 100));

        assertThat(down.isConscious()).isTrue();
        assertThat(healer.hp()).isEqualTo(10);
    }

    @Test
    void ofTwoEquallyHurtTheAllyIsHealedBeforeTheHealer() {
        Combatant healer = caster(at(1, 5), SpellCatalog.HEALING_WORD);
        CombatantTestAccess.setHp(healer, 30);
        Combatant hurt = companion(ALLY, at(9, 5), 30);

        turn(FIELD, healer, hurt, creature(FOE, Side.ENEMY, at(12, 5), 100));

        assertThat(hurt.hp()).isGreaterThan(30);
        assertThat(healer.hp()).isEqualTo(30);
    }

    @Test
    void theHealerHealsItselfWhenItIsTheWorseOff() {
        Combatant healer = caster(at(1, 5), SpellCatalog.HEALING_WORD);
        CombatantTestAccess.setHp(healer, 20);
        Combatant hurt = companion(ALLY, at(9, 5), 30);

        turn(FIELD, healer, hurt, creature(FOE, Side.ENEMY, at(12, 5), 100));

        assertThat(healer.hp()).isGreaterThan(20);
        assertThat(hurt.hp()).isEqualTo(30);
    }

    // ---- Lay on Hands ----------------------------------------------------------------------------

    @Test
    void layOnHandsGoesToTheNeediestThePaladinCanTouch() {
        // The worst off stands 15 ft away and is out of it; of the two in touch the ally is worse off than the paladin.
        Combatant paladin = paladin(at(5, 5), 50, 5);
        CombatantTestAccess.setHp(paladin, 30);
        Combatant near = companion("near", at(6, 5), 20);
        Combatant far = companion("far", at(8, 5), 10);

        EventLog log = turn(FIELD, paladin, near, far, creature(FOE, Side.ENEMY, at(5, 6), 100));

        assertThat(log.of(CombatEvent.Heal.class)).containsExactly(new CombatEvent.Heal(HEALER, "near", 50));
        assertThat(far.hp()).isEqualTo(10);
        assertThat(paladin.hp()).isEqualTo(30);
    }

    @Test
    void aPaladinDoesNotWalkToLayOnHands() {
        Combatant paladin = paladin(at(5, 5), 50, 5);
        Combatant far = companion("far", at(8, 5), 10);

        EventLog log = turn(FIELD, paladin, far, creature(FOE, Side.ENEMY, at(5, 6), 100));

        assertThat(log.of(CombatEvent.Heal.class)).isEmpty();
        assertThat(movesOf(log, HEALER)).isEmpty();
        assertThat(attackedBy(log, HEALER)).containsExactly(FOE);
    }

    // ---- buffs -----------------------------------------------------------------------------------

    @Test
    void aPaladinsBlessingCoversItselfBesideTwoAllies() {
        Combatant paladin = paladin(at(5, 5), 0, 5, SpellCatalog.BLESS);
        Combatant first = companion("first", at(6, 5), 100, swordOf(20));
        Combatant second = companion("second", at(7, 5), 100, swordOf(20));

        EventLog log = turn(FIELD, paladin, first, second, creature(FOE, Side.ENEMY, at(5, 6), 100));

        assertThat(log.of(CombatEvent.BuffApplied.class).stream().map(CombatEvent.BuffApplied::target))
                .containsExactlyInAnyOrder(HEALER, "first", "second");
        assertThat(attackedBy(log, HEALER)).isEmpty();
    }

    @Test
    void aPaladinAloneAttacksRatherThanBlessItself() {
        // Three rounds of a blessing on its own sword are worth 2.1; the swing it would give up is worth 5.
        Combatant paladin = paladin(at(5, 5), 0, 10, SpellCatalog.BLESS);

        EventLog log = turn(FIELD, paladin, creature(FOE, Side.ENEMY, at(5, 6), 100));

        assertThat(log.of(CombatEvent.BuffApplied.class)).isEmpty();
        assertThat(attackedBy(log, HEALER)).containsExactly(FOE);
        assertThat(paladin.slotCount(1)).isEqualTo(4);
    }

    /**
     * A lone caster does not cast Haste on itself, though its estimate says it should: an attack more each round and +2
     * Armor Class are worth half the sword and 1 a round, so over three rounds and less the 4.5 of a level 3 slot, one
     * and a half swords less 1.5, against half a sword for the swing given up. Measured, it loses fights by it. The
     * same caster beside a swordsman with the better sword casts it, on him.
     */
    @ParameterizedTest
    @ValueSource(ints = {2, 10})
    void aLoneCasterDoesNotHasteItselfAndHastesAnAllyWhenItHasOne(int swordDamage) {
        Combatant alone = paladin(at(5, 5), 0, swordDamage, SpellCatalog.HASTE);
        EventLog itsOwn = turn(FIELD, alone, creature(FOE, Side.ENEMY, at(5, 6), 100));
        Combatant accompanied = paladin(at(5, 5), 0, swordDamage, SpellCatalog.HASTE);
        EventLog withAnAlly = turn(FIELD, accompanied, companion(FIGHTER, at(6, 5), 100, swordOf(20)), creature(FOE, Side.ENEMY, at(5, 6), 100));

        assertThat(itsOwn.of(CombatEvent.BuffApplied.class)).isEmpty();
        assertThat(attackedBy(itsOwn, HEALER)).containsExactly(FOE);
        assertThat(alone.slotCount(3)).isEqualTo(2);
        assertThat(withAnAlly.of(CombatEvent.BuffApplied.class)).containsExactly(new CombatEvent.BuffApplied(HEALER, "haste", FIGHTER));
        assertThat(accompanied.slotCount(3)).isEqualTo(1);
    }

    @Test
    void theRuleAgainstHastingOneselfAloneIsAboutHasteAndNotAboutBuffs() {
        // Nothing keeps a lone caster from a blessing on itself but what it is worth. Against a foe that it expects to hit
        // one time in five, 0.36 of a sword of 20 less the slot's 1.5 is 5.7, and the swing is worth 4.
        Combatant alone = paladin(at(5, 5), 0, 20, SpellCatalog.BLESS, SpellCatalog.HASTE);
        Combatant armoured = new Combatant(spec(FOE, Side.ENEMY, at(5, 6), 100).ac(AC + 6).build());
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, List.of(alone, armoured), new LabeledRandom(SEED))
                .policyFor(c -> c == alone ? POLICY : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();

        fight.runRound();

        assertThat(log.of(CombatEvent.BuffApplied.class)).containsExactly(new CombatEvent.BuffApplied(HEALER, BLESS, HEALER));
    }

    /**
     * The caster's own sword counts towards what a blessing is worth when it has allies too. A blessing is worth
     * 0.12 of a sword a round: over three rounds and less the 1.5 of its slot, 0.36 of the swords it covers less
     * 1.5. The paladin's swing is worth 5. With an ally's sword of 10 beside its own 10 the blessing is worth 5.7 and
     * is cast; on the ally's alone it would be worth 2.1. With an ally's sword of 8 it is worth 4.98, and is not.
     */
    @ParameterizedTest
    @CsvSource({"10, true", "8, false"})
    void theCastersOwnSwordCountsTowardsWhatABlessingOnItsAlliesIsWorth(int alliesSword, boolean blesses) {
        Combatant paladin = paladin(at(5, 5), 0, 10, SpellCatalog.BLESS);
        Combatant fighter = companion(FIGHTER, at(6, 5), 100, swordOf(alliesSword));

        EventLog log = turn(FIELD, paladin, fighter, creature(FOE, Side.ENEMY, at(5, 6), 100));

        assertThat(log.of(CombatEvent.BuffApplied.class).stream().map(CombatEvent.BuffApplied::target).toList())
                .hasSize(blesses ? 2 : 0)
                .isSubsetOf(FIGHTER, HEALER)
                .doesNotHaveDuplicates();
        assertThat(attackedBy(log, HEALER)).hasSize(blesses ? 0 : 1).isSubsetOf(FOE);
    }

    /** The swing that a blessing is weighed against is the one it would make this turn: none, when it gets to nobody. */
    @ParameterizedTest
    @CsvSource({"6, false", "20, true"})
    void aSwingThatWouldNotBeMadeIsNothingToGiveUpForABlessing(int foesColumn, boolean blesses) {
        Combatant paladin = paladin(at(5, 5), 0, 10, SpellCatalog.BLESS);

        EventLog log = turn(FIELD, paladin, companion(FIGHTER, at(5, 6), 100, swordOf(8)), creature(FOE, Side.ENEMY, at(foesColumn, 5), 100));

        assertThat(log.of(CombatEvent.BuffApplied.class)).hasSize(blesses ? 2 : 0);
        assertThat(attackedBy(log, HEALER)).hasSize(blesses ? 0 : 1);
    }

    /**
     * The price of a slot is 1.5 for each level of the spell. A ward of +4 Armor Class that is a level 3 spell is
     * worth 6 over three rounds and 1.5 after its slot: more than a sword of 2 (worth 1), not more than one of 3
     * (worth 1.5). Priced as a level 1 spell it would beat both.
     */
    @ParameterizedTest
    @CsvSource({"2, true", "3, false"})
    void aBuffOfAHigherLevelPaysForItsSlotByTheLevel(int swordDamage, boolean wards) {
        Spell ward = new Spell(WARD, "Ward", 3, Spell.CastingTime.ACTION, 30, true, new SpellKind.Buff(WARD, 1, 10, null, null, 4, false));
        Combatant caster = paladin(at(5, 5), 0, swordDamage, ward);

        EventLog log = turn(FIELD, caster, creature(FOE, Side.ENEMY, at(5, 6), 100));

        assertThat(log.of(CombatEvent.BuffApplied.class))
                .hasSize(wards ? 1 : 0)
                .isSubsetOf(new CombatEvent.BuffApplied(HEALER, WARD, HEALER));
        assertThat(attackedBy(log, HEALER)).hasSize(wards ? 0 : 1).isSubsetOf(FOE);
    }

    /**
     * A ward of +4 Armor Class is worth 2 a round to the policy: 6 over the three rounds a buff is weighed over, 4.5
     * after the price of a level 1 slot. A sword of 8 is worth 4 at a hit half the time, one of 9 exactly 4.5, one
     * of 10 is worth 5. The ward is cast only when it is worth more.
     */
    @ParameterizedTest
    @CsvSource({"8, true", "9, false", "10, false"})
    void aBuffIsCastOnlyWhenItBeatsWhatTheActionWouldOtherwiseDo(int swordDamage, boolean wards) {
        Spell ward = new Spell(WARD, "Ward", 1, Spell.CastingTime.ACTION, 30, true, new SpellKind.Buff(WARD, 1, 10, null, null, 4, false));
        Combatant caster = paladin(at(5, 5), 0, swordDamage, ward);

        EventLog log = turn(FIELD, caster, creature(FOE, Side.ENEMY, at(5, 6), 100));

        assertThat(log.of(CombatEvent.BuffApplied.class))
                .hasSize(wards ? 1 : 0)
                .isSubsetOf(new CombatEvent.BuffApplied(HEALER, WARD, HEALER));
        assertThat(attackedBy(log, HEALER)).hasSize(wards ? 0 : 1).isSubsetOf(FOE);
    }

    @Test
    void anArmedCasterWalksIntoRangeOfItsAlliesBeforeItBlesses() {
        // Its blessing would reach itself from where it stands. It has an ally to bless, 45 ft off: it walks first.
        Combatant priest = paladin(at(1, 5), 0, 2, SpellCatalog.BLESS);
        Combatant fighter = companion(FIGHTER, at(10, 5), 100, swordOf(20));

        EventLog log = turn(FIELD, priest, fighter, creature(FOE, Side.ENEMY, at(28, 5), 100));

        assertThat(movesOf(log, HEALER)).containsExactly(Walks.straight(HEALER, at(1, 5), at(4, 5), 15));
        assertThat(log.of(CombatEvent.BuffApplied.class))
                .containsExactly(new CombatEvent.BuffApplied(HEALER, BLESS, FIGHTER), new CombatEvent.BuffApplied(HEALER, BLESS, HEALER));
    }

    @Test
    void aBlessingIsNotSpentOnItsCasterAloneWhenItsAlliesAreOutOfReach() {
        // The fighter is 125 ft off: a turn's walk does not bring it into range, and the slot is kept.
        Combatant priest = paladin(at(1, 5), 0, 2, SpellCatalog.BLESS);
        Combatant fighter = companion(FIGHTER, at(26, 5), 100, swordOf(20));

        EventLog log = turn(FIELD, priest, fighter, creature(FOE, Side.ENEMY, at(28, 11), 100));

        assertThat(log.of(CombatEvent.BuffApplied.class)).isEmpty();
        assertThat(priest.slotCount(1)).isEqualTo(4);
        assertThat(movesOf(log, HEALER)).isNotEmpty();
    }
}
