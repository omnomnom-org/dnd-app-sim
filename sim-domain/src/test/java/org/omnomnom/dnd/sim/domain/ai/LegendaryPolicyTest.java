package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.HalfSaves;

/**
 * Which of its legendary options a boss takes, by the measures of its own turn. The boss does nothing on its turn: it has nothing to
 * attack with there. An attack is expected to hit half the time ({@link SureBlow}), so a claw is worth half its damage, and a save
 * to fail half the time; a hero's axe deals 50 six times in ten, so that a turn of it is worth 30.
 */
class LegendaryPolicyTest {

    private static final int AC = 15;
    private static final int STURDY = 1000;
    private static final int FAILS = -50;
    private static final String DRAGON = "dragon";
    private static final String FIRST = "first";
    private static final String LAST = "last";
    private static final String CLAW = "Claw";
    private static final String GAZE = "Gaze";
    private static final String UNSEEN = "Unseen";
    private static final Grid FIELD = Grid.open(40, 40);
    private static final Cell LAIR = new Cell(20, 20);
    private static final Cell EAST = new Cell(22, 20);
    private static final Cell WEST = new Cell(18, 20);
    /** Dexterity that decides who comes first, whatever the d20 shows. */
    private static final int EARLY = 200;
    private static final int LATE = 1;

    private static LegendaryOption claw(int damage) {
        return option(SureBlow.even(AC, CLAW, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(10).build());
    }

    private static LegendaryOption option(AttackProfile attack) {
        return new LegendaryOption(attack.name(), List.of(attack), 0, false);
    }

    private static SaveAction gaze(Dice damage, SpellMark mark, Rider... riders) {
        return new SaveAction(GAZE, Cost.LEGENDARY, new Area.Single(60), Ability.WIS, 15, damage, damage == null ? null : DamageType.PSYCHIC,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(riders), null, mark);
    }

    private static LegendaryOption stunning(Until until) {
        return LegendaryOption.of(gaze(null, null, Rider.of(Condition.STUNNED, until)), false);
    }

    private static CombatantSpec.Builder dragon(int actions, LegendaryOption... options) {
        return CombatantSpec.builder(DRAGON, DRAGON, Side.ENEMY, 10, AbilityScores.of(10, 100, 10, 10, 10, 10), 18, STURDY).position(LAIR)
                .legendaryActions(actions).legendaryOptions(List.of(options));
    }

    /** A hero with an axe; one that is early has its turn before the dragon, one that is late after it. */
    private static CombatantSpec.Builder hero(String id, int dexterity, Cell at) {
        return unarmed(id, dexterity, at, STURDY)
                .attacks(List.of(SureBlow.usual(AC, "Axe", AttackKind.MELEE, 50, DamageType.SLASHING).build()));
    }

    private static CombatantSpec.Builder unarmed(String id, int dexterity, Cell at, int hp) {
        return CombatantSpec.builder(id, id, Side.PARTY, 5, AbilityScores.of(10, dexterity, 10, 10, 10, 10), AC, hp).position(at)
                .saveBonuses(Map.of(Ability.WIS, FAILS));
    }

    /** What the dragon does in so many rounds, each deed with whose turn it came after: {@code "last: Claw"}. */
    private static List<String> deeds(int rounds, CombatantSpec.Builder... creatures) {
        return deeds(rounds, Arrays.stream(creatures).map(CombatantSpec.Builder::build).map(Combatant::new).toArray(Combatant[]::new));
    }

    private static List<String> deeds(int rounds, Combatant... creatures) {
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, List.of(creatures), new LabeledRandom(3))
                .policyFor(c -> c.id().equals(DRAGON) ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).sink(log).build();
        for (int i = 0; i < rounds; i++) {
            fight.runRound();
        }
        List<String> deeds = new ArrayList<>();
        String turn = "";
        for (CombatEvent event : log.events()) {
            switch (event) {
                case CombatEvent.Turn t -> turn = t.id();
                case CombatEvent.Legendary attack -> deeds.add(turn + ": " + CLAW);
                case CombatEvent.AbilityUse use -> deeds.add(turn + ": " + use.ability());
                case CombatEvent.SpellCast cast -> deeds.add(turn + ": " + cast.spell());
                default -> { /* nothing that the dragon does */ }
            }
        }
        return deeds;
    }

    // ---- an attack beside a save action -------------------------------------------------------------

    /** Half the time the gaze takes a turn of 30: 15. The claw stands first and is the first of equals. */
    @ParameterizedTest
    @CsvSource({"30, Claw", "29, Gaze"})
    void theOptionWorthTheMostIsTaken(int claw, String taken) {
        assertThat(deeds(1, dragon(1, claw(claw), stunning(Until.END_OF_TARGET_TURN)), hero(LAST, LATE, EAST))).containsExactly("last: " + taken);
    }

    /** The damage of the gaze counts for as often as it is expected to be failed: 20 of 40 with the claw's 20 beside it. */
    @ParameterizedTest
    @CsvSource({"40, Claw", "39, Gaze"})
    void damageIsWorthWhatIsExpectedOfIt(int claw, String taken) {
        LegendaryOption gaze = LegendaryOption.of(gaze(Dice.of(0, 1, 40), null), false);
        assertThat(deeds(1, dragon(1, claw(claw), gaze), hero(LAST, LATE, EAST))).containsExactly("last: " + taken);
    }

    /** A claw is worth no more than its target has left: 10 of the nearest hero's, less than the turn of the other. */
    @ParameterizedTest
    @CsvSource({"10, Gaze", "15, Claw"})
    void anAttackIsWorthNoMoreThanTheTargetHasLeft(int left, String taken) {
        CombatantSpec.Builder nearly = unarmed(FIRST, EARLY, new Cell(21, 20), left);
        assertThat(deeds(1, dragon(1, claw(200), stunning(Until.END_OF_TARGET_TURN)), nearly, hero(LAST, LATE, WEST)))
                .startsWith("first: " + taken);
    }

    /** With an enemy at its elbow a shot needs two rolls that hit: a quarter of its 60, against the gaze's 20, and else half of them. */
    @ParameterizedTest
    @CsvSource({"22, false", "21, true"})
    void aShotBesideAnEnemyIsWorthLess(int x, boolean gazes) {
        LegendaryOption spit = option(SureBlow.even(AC, "Spit", AttackKind.RANGED, 60, DamageType.ACID).rangeFt(60).build());
        LegendaryOption gaze = LegendaryOption.of(gaze(Dice.of(0, 1, 40), null), false);
        assertThat(deeds(1, dragon(1, spit, gaze), hero(LAST, LATE, new Cell(x, 20)))).hasSize(1).allMatch(deed -> deed.endsWith(GAZE) == gazes);
    }

    /** An area is aimed where it is worth the most, not where it catches the most: at the one that has something to lose. */
    @Test
    void aSaveActionIsAimedWhereItIsWorthTheMost() {
        SaveAction roar = new SaveAction("Roar", Cost.LEGENDARY, new Area.Sphere(5, 60), Ability.WIS, 15, null, null, List.of(), false, false,
                new SaveAction.Usage.AtWill(), List.of(Rider.of(Condition.STUNNED, Until.MINUTE)), null, null);
        Combatant armed = new Combatant(hero(LAST, LATE, WEST).build());
        Combatant one = new Combatant(unarmed("one", EARLY, EAST, STURDY).build());
        Combatant other = new Combatant(unarmed("other", EARLY, new Cell(23, 20), STURDY).build());

        assertThat(deeds(1, new Combatant(dragon(1, LegendaryOption.of(roar, false)).build()), one, other, armed)).hasSize(1);
        assertThat(armed.hasCondition(Condition.STUNNED)).isTrue();
        assertThat(one.hasCondition(Condition.STUNNED)).isFalse();
    }

    /** The one that has 10 left is worth 10 of the 20 it is expected to take, and is finished all the same before the next one is hurt. */
    @Test
    void aSpellForOneCreatureDoesNotPassOverWhomItCouldFinish() {
        LegendaryOption gaze = LegendaryOption.of(gaze(Dice.of(0, 1, 40), null), false);
        Combatant nearly = new Combatant(unarmed(FIRST, EARLY, EAST, 10).build());
        Combatant fresh = new Combatant(unarmed(LAST, EARLY, WEST, STURDY).build());
        assertThat(deeds(1, new Combatant(dragon(1, gaze).build()), nearly, fresh)).isNotEmpty();
        assertThat(nearly.isConscious()).isFalse();
    }

    /** Of two it takes the one that has more to lose by it, though that one stands second. */
    @Test
    void aSpellForOneCreatureGoesAtWhomItTakesTheMostFrom() {
        Combatant unarmed = new Combatant(unarmed(FIRST, LATE, EAST, STURDY).build());
        Combatant armed = new Combatant(hero(LAST, LATE, WEST).build());
        LegendaryOption gaze = LegendaryOption.of(gaze(Dice.of(0, 1, 4), null, Rider.of(Condition.STUNNED, Until.MINUTE)), true);
        assertThat(deeds(1, new Combatant(dragon(1, gaze).build()), unarmed, armed)).hasSize(1);
        assertThat(armed.hasCondition(Condition.STUNNED)).isTrue();
        assertThat(unarmed.hasCondition(Condition.STUNNED)).isFalse();
    }

    // ---- nothing worth doing ----------------------------------------------------------------------

    /** Then the legendary action is kept for a better moment. */
    @Test
    void nothingIsDoneWhenNothingIsWorthAnything() {
        CombatantSpec.Builder proof = hero(LAST, LATE, EAST).damageResponses(Map.of(DamageType.SLASHING, DamageResponse.IMMUNE))
                .conditionImmunities(Set.of(Condition.STUNNED));
        Combatant dragon = new Combatant(dragon(1, claw(100), stunning(Until.MINUTE)).build());
        assertThat(deeds(1, dragon, new Combatant(proof.build()))).isEmpty();
        assertThat(dragon.legendaryRemaining()).isEqualTo(1);
    }

    /** One it holds already it strikes, and one that it does not it holds first. */
    @Test
    void aHeroIsHeldBeforeItIsStruckAndNotTwice() {
        LegendaryOption hold = LegendaryOption.of(gaze(null, SpellMark.heldAt(5), Rider.of(Condition.PARALYZED, Until.MINUTE)), false);
        // The held hero has no turn of its own to name the second deed by.
        assertThat(deeds(2, dragon(1, claw(50), hold), hero(LAST, LATE, EAST))).containsExactly("last: Gaze", "dragon: Claw");
    }

    // ---- what the boss's own next turn ends --------------------------------------------------------

    /**
     * The first hero has its next turn after the dragon's when it has just acted, and so has the last one then: nobody loses
     * anything by it. After the last hero's turn only the first still has one before the dragon.
     */
    @ParameterizedTest
    @EnumSource(value = Until.class, names = {"START_OF_SOURCE_TURN", "END_OF_SOURCE_TURN"})
    void whatEndsWithTheBossesNextTurnIsKeptForOneThatHasATurnBeforeIt(Until until) {
        Combatant first = new Combatant(hero(FIRST, EARLY, EAST).build());
        Combatant last = new Combatant(hero(LAST, LATE, WEST).build());
        assertThat(deeds(1, new Combatant(dragon(3, stunning(until)).build()), first, last)).containsExactly("last: " + GAZE);
        assertThat(first.hasCondition(Condition.STUNNED)).isTrue();
        assertThat(last.hasCondition(Condition.STUNNED)).isFalse();
    }

    /** What lasts longer is worth its two turns whoever comes next. */
    @Test
    void whatLastsLongerIsNotKept() {
        assertThat(deeds(1, dragon(3, stunning(Until.MINUTE)), hero(FIRST, EARLY, EAST), hero(LAST, LATE, WEST)))
                .containsExactly("first: " + GAZE, "last: " + GAZE);
    }

    // ---- hiding ------------------------------------------------------------------------------------

    private static final SelfSpell HIDING = new SelfSpell(UNSEEN, SpellMark.heldAt(2), new Rider(
            Set.of(Condition.INVISIBLE), Until.OPEN, null, Limits.NONE.endingOn(Limits.EndedBy.OWN_DEED), null, true));

    private static LegendaryOption hide() {
        return LegendaryOption.of(UNSEEN, HIDING, false);
    }

    /**
     * Two heroes still come when the dragon first chooses, after the turn of a minion of its own, and one when it chooses next, after the
     * turn of the first. Each of them would strike at it with 50 and, Invisible, it is hit two fifths of 0.6 less often: that spares it 12 a
     * hero. It hides when that is more than its claw, and a claw that ends the hiding has to be worth more than what that still
     * spares it. After the last hero there is nothing left to hide from.
     */
    @ParameterizedTest
    @CsvSource({"49, Claw, Claw", "47, Unseen, Claw", "25, Unseen, Claw", "24, Unseen, ", "1, Unseen, "})
    void hidingIsWorthWhatItSparesUntilTheNextTurn(int claw, String afterTheMinion, String afterTheFirst) {
        List<String> expected = new ArrayList<>(List.of("minion: " + afterTheMinion));
        if (afterTheFirst != null) {
            expected.add("first: " + afterTheFirst);
        }
        expected.add("last: " + CLAW);
        assertThat(deeds(1, dragon(3, claw(claw), hide()), minion(), hero(FIRST, 55, EAST), hero(LAST, LATE, WEST))).isEqualTo(expected);
    }

    /** It comes right after the dragon and does nothing: its turn is when the dragon chooses with all heroes still to come. */
    private static CombatantSpec.Builder minion() {
        return CombatantSpec.builder("minion", "minion", Side.ENEMY, 1, AbilityScores.of(10, 77, 10, 10, 10, 10), AC, STURDY).position(new Cell(30, 30));
    }

    /** One that cannot act strikes at nobody, and one without a weapon hurts nobody. */
    @Test
    void nobodyHidesFromWhomItHasNothingToFear() {
        Combatant stunned = new Combatant(hero(FIRST, 55, EAST).build());
        stunned.addCondition(Condition.STUNNED);
        Combatant unarmed = new Combatant(unarmed(LAST, LATE, WEST, STURDY).build());
        assertThat(deeds(1, new Combatant(dragon(1, hide()).build()), new Combatant(minion().build()), stunned, unarmed)).isEmpty();
    }

    /** A ray is an attack like any other, and from a spell that asks for a save nobody is hidden. */
    @ParameterizedTest
    @CsvSource({"true, minion: Unseen", "false, "})
    void itHidesFromTheAttackOfASpellAndNotFromASave(boolean ray, String deed) {
        SpellKind kind = ray
                ? SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 50), DamageType.FIRE)
                : SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, 50), DamageType.FIRE, SpellKind.OnSuccess.HALF);
        Spell spell = new Spell("spell", "Spell", 0, Spell.CastingTime.ACTION, 60, false, kind);
        Combatant wizard = new Combatant(unarmed(FIRST, 55, EAST, STURDY)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(spell), List.of(), false)).build());
        assertThat(deeds(1, new Combatant(dragon(1, hide()).build()), new Combatant(minion().build()), wizard))
                .isEqualTo(deed == null ? List.of() : List.of(deed));
    }

    /** To hide it would have to let go of the hero that it holds. */
    @Test
    void aDragonThatConcentratesDoesNotHide() {
        LegendaryOption hold = LegendaryOption.of(gaze(null, SpellMark.heldAt(5), Rider.of(Condition.PARALYZED, Until.MINUTE)), true);
        assertThat(deeds(1, dragon(3, hold, hide()), minion(), hero(FIRST, 55, EAST), hero(LAST, LATE, WEST))).containsExactly("minion: " + GAZE);
    }

    /** A gaze that hurts nobody and is no spell gives nobody away, and so costs nothing; as a spell it would end the hiding, and so it would if it hurt. */
    @ParameterizedTest
    @CsvSource({"false, 0, true", "true, 0, false", "false, 11, false", "false, 13, true"})
    void onlyADeedThatEndsTheHidingHasToBeWorthMore(boolean spell, int damage, boolean gazes) {
        LegendaryOption gaze = LegendaryOption.of(gaze(damage == 0 ? null : Dice.of(0, 1, damage), spell ? SpellMark.at(1) : null,
                Rider.of(Condition.FRIGHTENED, Until.END_OF_TARGET_TURN)), true);
        // Hiding is worth 24 with both to come. Then the gaze is worth two fifths of a turn half the time, 6, and half its damage; and what hiding still spares 12.
        List<String> deeds = deeds(1, dragon(2, hide(), gaze), minion(), hero(FIRST, 55, EAST), hero(LAST, LATE, WEST));
        assertThat(deeds).startsWith("minion: " + UNSEEN).element(1).isEqualTo(gazes ? "first: " + GAZE : "last: " + GAZE);
    }

    // ---- whom an option goes at ----------------------------------------------------------------------

    private static Combatant asleep(Combatant c) {
        c.applyEffect(EffectSpec.of(DRAGON, "Sleep", new Ending.Rounds(10), Condition.INCAPACITATED).limiting(Limits.NONE.endingOnDamage()));
        return c;
    }

    private static List<String> struck(int rounds, Combatant... creatures) {
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, List.of(creatures), new LabeledRandom(3))
                .policyFor(c -> c.id().equals(DRAGON) ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).sink(log).build();
        for (int i = 0; i < rounds; i++) {
            fight.runRound();
        }
        return log.of(CombatEvent.Legendary.class).stream().map(CombatEvent.Legendary::target).toList();
    }

    private static Combatant idle(String id, Cell at, int hp) {
        return new Combatant(unarmed(id, EARLY, at, hp).build());
    }

    /** 20 expected of a claw: a fiftieth of 1000 at 5 ft, a fifth of 100 at 10 ft. */
    @Test
    void anAttackGoesAtWhomItTakesTheGreatestShareFrom() {
        assertThat(struck(1, new Combatant(dragon(1, claw(40)).build()), idle(FIRST, new Cell(21, 20), STURDY), idle(LAST, WEST, 100)))
                .containsExactly(LAST);
    }

    private static Combatant hurt(String id, Cell at, int maxHp, int left) {
        Combatant c = idle(id, at, maxHp);
        c.takeDamage(maxHp - left);
        return c;
    }

    /** 20 expected of a claw: a fifth of the 100 that the second has left of its 1000, a twenty-fifth of the 500 of the first. */
    @Test
    void anAttackGoesByWhatIsLeftAndNotByWhatThereWas() {
        assertThat(struck(1, new Combatant(dragon(1, claw(40)).build()), idle(FIRST, new Cell(21, 20), 500), hurt(LAST, WEST, STURDY, 100)))
                .containsExactly(LAST);
    }

    /** The claw hits the nearer one, who has less left, one time in twenty: 2 of its 100, against 20 of the other's 150. */
    @Test
    void anAttackDoesNotGoByWhoHasTheLeastLeft() {
        Combatant armoured = new Combatant(CombatantSpec
                .builder(FIRST, FIRST, Side.PARTY, 5, AbilityScores.of(10, EARLY, 10, 10, 10, 10), AC + 9, 100).position(new Cell(21, 20)).build());
        assertThat(struck(1, new Combatant(dragon(1, claw(40)).build()), armoured, idle(LAST, WEST, 150))).containsExactly(LAST);
    }

    /** 100 expected of a claw is more than either has left, and eight times over what the second has. */
    @Test
    void anAttackCountsTheShareBeyondWhatIsLeft() {
        assertThat(struck(1, new Combatant(dragon(1, claw(200)).build()), idle(FIRST, new Cell(21, 20), 80), idle(LAST, WEST, 10)))
                .containsExactly(LAST);
    }

    /** The weak one stands 90 ft off, and the claw reaches 10 and walks 20: then the next in order. */
    @Test
    void whomItCannotGetToIsPassedOver() {
        LegendaryOption pounce = new LegendaryOption(CLAW, claw(40).attacks(), 20, true);
        assertThat(struck(1, new Combatant(dragon(1, pounce).build()), idle(FIRST, new Cell(21, 20), STURDY), idle(LAST, new Cell(2, 20), 10)))
                .containsExactly(FIRST);
    }

    /** It walks past the one beside it to the one it takes more from. */
    @Test
    void itWalksToWhomItTakesTheMostFrom() {
        LegendaryOption pounce = new LegendaryOption(CLAW, claw(40).attacks(), 20, true);
        assertThat(struck(1, new Combatant(dragon(1, pounce).build()), idle(FIRST, new Cell(21, 20), STURDY), idle(LAST, new Cell(16, 20), 100)))
                .containsExactly(LAST);
    }

    @ParameterizedTest
    @CsvSource({"false, last", "true, first"})
    void aSleeperIsLetLieWhileAnybodyElseIsUp(boolean both, String target) {
        Combatant near = asleep(idle(FIRST, new Cell(21, 20), 100));
        Combatant far = idle(LAST, WEST, STURDY);
        assertThat(struck(1, new Combatant(dragon(1, claw(40)).build()), near, both ? asleep(far) : far)).containsExactly(target);
    }

    @Test
    void aSpellForOneLetsASleeperLie() {
        LegendaryOption gaze = LegendaryOption.of(gaze(Dice.of(0, 1, 40), null), true);
        Combatant sleeper = asleep(idle(FIRST, EAST, 100));
        Combatant up = idle(LAST, WEST, STURDY);
        assertThat(deeds(1, new Combatant(dragon(1, gaze).build()), sleeper, up)).hasSize(1);
        assertThat(sleeper.hp()).isEqualTo(100);
        assertThat(up.hp()).isLessThan(STURDY);
    }

    /** A spell for two has a second creature to take, and takes none rather than wake the sleeper. */
    @Test
    void aSpellForSeveralWakesNobody() {
        SaveAction both = new SaveAction(GAZE, Cost.LEGENDARY, new Area.Single(60, 2), Ability.WIS, 15, Dice.of(0, 1, 40), DamageType.PSYCHIC,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, SpellMark.at(2));
        Combatant sleeper = asleep(idle(FIRST, EAST, 100));
        Combatant up = idle(LAST, WEST, STURDY);
        assertThat(deeds(1, new Combatant(dragon(1, LegendaryOption.of(both, true)).build()), sleeper, up)).hasSize(1);
        assertThat(sleeper.hp()).isEqualTo(100);
        assertThat(up.hp()).isLessThan(STURDY);
    }

    /** 40 of 500 is more than 40 of 1000. */
    @Test
    void aSpellThatDoesDamageGoesAtWhomItTakesTheGreatestShareFrom() {
        LegendaryOption gaze = LegendaryOption.of(gaze(Dice.of(0, 1, 40), null), true);
        Combatant fresh = idle(FIRST, EAST, STURDY);
        Combatant hurt = idle(LAST, WEST, 500);
        assertThat(deeds(1, new Combatant(dragon(1, gaze).build()), fresh, hurt)).hasSize(1);
        assertThat(hurt.hp()).isLessThan(500);
    }

    @Test
    void aSpellGoesByWhatIsLeftAndNotByWhatThereWas() {
        LegendaryOption gaze = LegendaryOption.of(gaze(Dice.of(0, 1, 40), null), true);
        Combatant whole = idle(FIRST, EAST, 500);
        Combatant hurt = hurt(LAST, WEST, STURDY, 100);
        assertThat(deeds(1, new Combatant(dragon(1, gaze).build()), whole, hurt)).hasSize(1);
        assertThat(whole.hp()).isEqualTo(500);
        assertThat(hurt.hp()).isLessThan(100);
    }

    /** Proof against the fire in it, the nearer one is to lose 10 of its 100, against 20 of the other's 150. */
    @Test
    void aSpellDoesNotGoByWhoHasTheLeastLeft() {
        SaveAction blaze = new SaveAction(GAZE, Cost.LEGENDARY, new Area.Single(60), Ability.WIS, 15, Dice.of(0, 1, 20), DamageType.PSYCHIC,
                List.of(new ExtraDamage(Dice.of(0, 1, 20), DamageType.FIRE)), false, false, new SaveAction.Usage.AtWill(), List.of(), null,
                null);
        Combatant proof = new Combatant(unarmed(FIRST, EARLY, EAST, 100)
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).build());
        Combatant other = idle(LAST, WEST, 150);
        assertThat(deeds(1, new Combatant(dragon(1, LegendaryOption.of(blaze, true)).build()), proof, other)).hasSize(1);
        assertThat(proof.hp()).isEqualTo(100);
        assertThat(other.hp()).isLessThan(150);
    }

    /** 20 expected, more than either has left: all of what each has, and more of it for the second. */
    @Test
    void aSpellCountsTheShareBeyondWhatIsLeft() {
        LegendaryOption gaze = LegendaryOption.of(gaze(Dice.of(0, 1, 40), null), true);
        Combatant low = idle(FIRST, EAST, 16);
        Combatant lower = idle(LAST, WEST, 10);
        assertThat(deeds(1, new Combatant(dragon(1, gaze).build()), low, lower)).hasSize(1);
        assertThat(lower.isConscious()).isFalse();
        assertThat(low.hp()).isEqualTo(16);
    }

    /** The gaze goes at the one with 10 left, 40 ft off, and is worth those 10 of its 200; the claw reaches only the other. */
    @ParameterizedTest
    @CsvSource({"22, Claw", "18, Gaze"})
    void aSpellIsWorthNoMoreThanWhomItGoesAtHasLeft(int claw, String taken) {
        LegendaryOption gaze = LegendaryOption.of(gaze(Dice.of(0, 1, 200), null), true);
        assertThat(deeds(1, new Combatant(dragon(1, claw(claw), gaze).build()), idle(FIRST, new Cell(28, 20), 10), idle(LAST, WEST, STURDY)))
                .containsExactly("last: " + taken);
    }

    /** A turn of 60 is more than one of 30, and what is left of either says nothing of that. */
    @Test
    void aSpellWithoutDamageGoesAtWhomItCostsTheMost() {
        Combatant weak = new Combatant(hero(FIRST, LATE, EAST).maxHp(100).build());
        Combatant strong = new Combatant(hero(LAST, LATE, WEST)
                .attacks(List.of(SureBlow.usual(AC, "Axe", AttackKind.MELEE, 100, DamageType.SLASHING).build())).build());
        assertThat(deeds(1, new Combatant(dragon(1, stunning(Until.MINUTE)).build()), weak, strong)).isNotEmpty();
        assertThat(strong.hasCondition(Condition.STUNNED)).isTrue();
    }

    /** The gaze does a little damage, a tenth of what the weak one has. What it is cast for is the turn of 60, not the one of 30. */
    @Test
    void aSpellThatKeepsFromActingGoesAtWhomItCostsTheMostWhateverDamageItDoes() {
        LegendaryOption banish = LegendaryOption.of(gaze(Dice.of(0, 1, 20), null, Rider.of(Condition.INCAPACITATED, Until.MINUTE)), true);
        Combatant weak = new Combatant(hero(FIRST, LATE, EAST).maxHp(100).build());
        Combatant strong = new Combatant(hero(LAST, LATE, WEST)
                .attacks(List.of(SureBlow.usual(AC, "Axe", AttackKind.MELEE, 100, DamageType.SLASHING).build())).build());
        assertThat(deeds(1, new Combatant(dragon(1, banish).build()), weak, strong)).isNotEmpty();
        assertThat(strong.hasCondition(Condition.INCAPACITATED)).isTrue();
        assertThat(weak.hp()).isEqualTo(100);
    }

    /** Three rays that kill: the weakest, then the next weakest at 90 ft, and not the one beside it. */
    @Test
    void theRaysThatAreLeftGoOnInTheSameOrder() {
        LegendaryOption rays = option(SureBlow.builder("Rays", AttackKind.RANGED, 100, 40, DamageType.FIRE).rangeFt(120)
                .casting(new AttackProfile.Casting(SpellMark.at(2), 3)).build());
        Combatant near = idle(FIRST, new Cell(22, 20), STURDY);
        Combatant weak = idle("weak", new Cell(10, 20), 10);
        Combatant next = idle(LAST, new Cell(38, 20), 300);
        deeds(1, new Combatant(dragon(1, rays).build()), near, weak, next);
        assertThat(weak.isConscious()).isFalse();
        assertThat(near.hp()).isEqualTo(STURDY);
        assertThat(next.hp()).isLessThan(300);
    }

    /** Three rays that kill, and one hero up: the two that are left over are lost rather than wake the sleeper beside the boss. */
    @Test
    void noRayThatIsLeftWakesASleeper() {
        LegendaryOption rays = option(SureBlow.builder("Rays", AttackKind.RANGED, 100, 40, DamageType.FIRE).rangeFt(120)
                .casting(new AttackProfile.Casting(SpellMark.at(2), 3)).build());
        Combatant sleeper = asleep(idle(FIRST, new Cell(22, 20), STURDY));
        Combatant up = idle(LAST, new Cell(10, 20), 10);
        deeds(1, new Combatant(dragon(1, rays).build()), sleeper, up);
        assertThat(up.isConscious()).isFalse();
        assertThat(sleeper.hp()).isEqualTo(STURDY);
    }
}
