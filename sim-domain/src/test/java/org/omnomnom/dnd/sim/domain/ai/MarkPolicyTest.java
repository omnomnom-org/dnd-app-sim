package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.HalfSaves;

/** When the policy marks a creature with Hunter's Mark or Hex, whom, and when it moves the mark. */
class MarkPolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#usual} hits it six times in ten. */
    private static final int AC = 15;
    private static final long SEED = 11;
    private static final Grid FIELD = Grid.open(40, 12);
    private static final String ACTOR = "actor";
    private static final String FIRST = "first";
    private static final String NEXT = "next";
    private static final String MARK = "Hunter's Mark";
    private static final String HEX = "Hex";
    private static final String BLAST = "Eldritch Blast";

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    private static AttackProfile sword(int damage) {
        return SureBlow.usual(AC, "Sword", AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.of(10, 10, 10, 10, 10, 16), AC, hp).position(at);
    }

    private static Combatant foe(String id, Cell at, int hp, int damage) {
        return new Combatant(spec(id, Side.ENEMY, at, hp).attacks(List.of(sword(damage))).build());
    }

    private static Combatant ranger(int uses) {
        return new Combatant(spec(ACTOR, Side.PARTY, at(5, 5), 60).attacks(List.of(sword(10)))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(SpellCatalog.HUNTERS_MARK), false))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, uses))).build());
    }

    /** A ranger with two slots of level 1 beside its free uses, its weapon hitting for {@code damage}. */
    private static Combatant rangerWithSlots(boolean countsItsWeapon, int uses, int damage, Spell... cantrips) {
        return new Combatant(spec(ACTOR, Side.PARTY, at(5, 5), 60).attacks(List.of(sword(damage)))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(cantrips),
                        List.of(SpellCatalog.HUNTERS_MARK), false, new CastingWays(false, countsItsWeapon, null)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, uses))).build());
    }

    /** A level 5 warlock: two beams of 8.5 on average, a dagger, and two slots of level 3. */
    private static Combatant warlock(Spell... others) {
        List<Spell> spells = new ArrayList<>(List.of(others));
        spells.add(SpellCatalog.HEX);
        return new Combatant(spec(ACTOR, Side.PARTY, at(5, 5), 60).attacks(List.of(sword(4)))
                .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(3, 2)),
                        List.of(SpellCatalog.ELDRITCH_BLAST), spells, true)).build());
    }

    private static Combatant marking(Combatant caster, String spellId, String target) {
        caster.setConcentratingOn(spellId);
        caster.setMarkedTarget(target);
        return caster;
    }

    private static Combatant fallen(Combatant c) {
        c.takeDamage(c.hp());
        return c;
    }

    /** One round in which {@code actor} is played by the policy and everybody else stands still. */
    private static EventLog turn(Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(FIELD, all, new LabeledRandom(SEED))
                .policyFor(c -> c == actor ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    private static List<String> casts(EventLog log) {
        return log.of(CombatEvent.SpellCast.class).stream().map(CombatEvent.SpellCast::spell).toList();
    }

    private static List<String> marked(EventLog log) {
        return log.of(CombatEvent.Marked.class).stream().map(CombatEvent.Marked::target).toList();
    }

    // ---- Hunter's Mark -----------------------------------------------------------------------------

    /** The creature it marked is down: the mark goes on the one it now attacks, and no use is spent. */
    @Test
    void aRangerMovesItsMarkToTheCreatureItAttacksNext() {
        Combatant ranger = marking(ranger(1), ResourceIds.HUNTERS_MARK, FIRST);

        EventLog log = turn(ranger, fallen(foe(FIRST, at(6, 5), 10, 5)), foe("far", at(20, 5), 100, 30), foe(NEXT, at(6, 6), 100, 5));

        assertThat(marked(log)).containsExactly(NEXT);
        assertThat(casts(log)).isEmpty();
        assertThat(ranger.resourceCount(ResourceIds.HUNTERS_MARK)).isEqualTo(1);
        assertThat(log.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::target).containsExactly(NEXT);
    }

    /** While the marked creature stands the mark stays on it, though the ranger attacks another. */
    @Test
    void aMarkIsNotMovedWhileItsCreatureStands() {
        Combatant ranger = marking(ranger(1), ResourceIds.HUNTERS_MARK, FIRST);

        EventLog log = turn(ranger, foe(FIRST, at(20, 5), 100, 5), foe(NEXT, at(6, 6), 100, 5));

        assertThat(marked(log)).isEmpty();
        assertThat(ranger.markedTarget()).isEqualTo(FIRST);
        assertThat(log.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::target).containsExactly(NEXT);
    }

    @ParameterizedTest
    @CsvSource({"1, true", "0, false"})
    void aRangerMarksWithAFreeUseAndNotWithoutOne(int uses, boolean marks) {
        EventLog log = turn(ranger(uses), foe(NEXT, at(6, 6), 100, 5));

        assertThat(casts(log)).isEqualTo(marks ? List.of(MARK) : List.of());
        assertThat(marked(log)).isEqualTo(marks ? List.of(NEXT) : List.of());
    }

    /** Without a free use a mark takes a slot, for a ranger that reckons what it is worth by its weapon; else there is none. */
    @ParameterizedTest
    @CsvSource({"true, 1", "false, 2"})
    void aRangerWithoutAFreeUseMarksFromASlot(boolean countsItsWeapon, int slotsLeft) {
        Combatant ranger = rangerWithSlots(countsItsWeapon, 0, 10);

        EventLog log = turn(ranger, foe(NEXT, at(6, 6), 100, 5));

        assertThat(casts(log)).isEqualTo(countsItsWeapon ? List.of(MARK) : List.of());
        assertThat(ranger.slotCount(1)).isEqualTo(slotsLeft);
    }

    @Test
    void aFreeUseComesBeforeASlot() {
        Combatant ranger = rangerWithSlots(true, 1, 10);

        EventLog log = turn(ranger, foe(NEXT, at(6, 6), 100, 5));

        assertThat(casts(log)).containsExactly(MARK);
        assertThat(ranger.resourceCount(ResourceIds.HUNTERS_MARK)).isZero();
        assertThat(ranger.slotCount(1)).isEqualTo(2);
    }

    /** A die that the next hit would not need: the creature has no more than one hit's damage in it. */
    @Test
    void aMarkThatWouldAddNothingKeepsTheSlot() {
        assertThat(casts(turn(rangerWithSlots(true, 0, 10), foe(NEXT, at(6, 6), 10, 5)))).isEmpty();
    }

    /**
     * Of the weapon and an attack cantrip the die is reckoned on the one that deals more in a turn. The blast deals more than
     * this weapon, and a creature of five Hit Points has nothing left for the die after one beam of it, so no slot is spent;
     * reckoned by the weapon alone it would be.
     */
    @ParameterizedTest
    @CsvSource({"true, false", "false, true"})
    void theDieIsReckonedOnWhatDealsMore(boolean blasts, boolean marks) {
        Spell[] cantrips = blasts ? new Spell[] {SpellCatalog.ELDRITCH_BLAST} : new Spell[0];

        EventLog log = turn(rangerWithSlots(true, 0, 1, cantrips), foe(NEXT, at(6, 6), 5, 5));

        assertThat(casts(log).contains(MARK)).isEqualTo(marks);
    }

    /**
     * The weapon hits for 10. At two attacks that hit six times in ten the die adds 42 in ten rounds, at one attack 21, and at
     * two against an Armor Class of 20 only 24.5, each less 1.5 for the slot. The other spell of the slot is worth 31.5 less
     * 1.5: more than the mark of one attack or of the hard target, and less than that of two attacks on the easy one.
     */
    @ParameterizedTest
    @CsvSource({"1, 15, true", "0, 15, false", "1, 20, false"})
    void aMarkByWeaponIsWorthWhatItsAttacksHit(int extraAttacks, int armorClass, boolean marks) {
        Combatant ranger = new Combatant(spec(ACTOR, Side.PARTY, at(5, 5), 60).attacks(List.of(sword(10))).extraAttacks(extraAttacks)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(),
                        List.of(SpellCatalog.HUNTERS_MARK, ruin(1, 63)), false, new CastingWays(false, true, null)))
                .build());
        Combatant target = new Combatant(foe(NEXT, at(6, 6), 1000, 5).spec().toBuilder().ac(armorClass).build());

        assertThat(casts(turn(ranger, target))).containsExactly(marks ? MARK : "Ruin");
    }

    @Test
    void aCreatureThatConcentratesOnSomethingElseDoesNotMark() {
        Combatant ranger = ranger(1);
        ranger.setConcentratingOn("bless");

        assertThat(casts(turn(ranger, foe(NEXT, at(6, 6), 100, 5)))).isEmpty();
    }

    // ---- an action or a Bonus Action, not both ---------------------------------------------------------

    private static Combatant inTheCloud(boolean inIt, Combatant c) {
        if (inIt) {
            c.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        }
        return c;
    }

    /** Under the dretch's Fetid Cloud a mark would cost the attack: it is not cast, and its use is kept. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aRangerWithOneOfTheTwoAttacksWithoutMarking(boolean oneOfTheTwo) {
        Combatant ranger = inTheCloud(oneOfTheTwo, ranger(1));

        EventLog log = turn(ranger, foe(NEXT, at(6, 6), 100, 5));

        assertThat(casts(log)).isEqualTo(oneOfTheTwo ? List.of() : List.of(MARK));
        assertThat(ranger.resourceCount(ResourceIds.HUNTERS_MARK)).isEqualTo(oneOfTheTwo ? 1 : 0);
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
    }

    /** Nor is one moved: it stays on the fallen creature until the ranger has both again. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aRangerWithOneOfTheTwoAttacksWithoutMovingItsMark(boolean oneOfTheTwo) {
        Combatant ranger = inTheCloud(oneOfTheTwo, marking(ranger(1), ResourceIds.HUNTERS_MARK, FIRST));

        EventLog log = turn(ranger, fallen(foe(FIRST, at(6, 5), 10, 5)), foe(NEXT, at(6, 6), 100, 5));

        assertThat(marked(log)).isEqualTo(oneOfTheTwo ? List.of() : List.of(NEXT));
        assertThat(ranger.markedTarget()).isEqualTo(oneOfTheTwo ? FIRST : NEXT);
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
    }

    /** A Hex that would pay for its slot is not cast either, and the slot is kept. */
    @Test
    void aWarlockWithOneOfTheTwoBlastsWithoutHexing() {
        Combatant warlock = inTheCloud(true, warlock());

        assertThat(casts(turn(warlock, foe(NEXT, at(12, 5), 100, 5)))).containsExactly(BLAST);
        assertThat(warlock.slotCount(3)).isEqualTo(2);
    }

    // ---- Hex ---------------------------------------------------------------------------------------

    /**
     * The mark adds 3.5 to each of two hits a turn, of which six in ten hit: 4.2 a round, for a slot worth 4.5. The blasts
     * deal 10.2 a turn, so 10 Hit Points are one round's work (4.2 is less than 4.5) and 13 are two (8.4 is more).
     */
    @ParameterizedTest
    @CsvSource({"10, false", "13, true"})
    void aWarlockCastsHexWhenItPaysForItsSlotBeforeTheFightIsOver(int hp, boolean hexes) {
        EventLog log = turn(warlock(), foe(NEXT, at(12, 5), hp, 5));

        assertThat(casts(log)).isEqualTo(hexes ? List.of(HEX, BLAST) : List.of(BLAST));
        assertThat(marked(log)).isEqualTo(hexes ? List.of(NEXT) : List.of());
    }

    /** On a creature that Necrotic damage cannot hurt it is worth nothing, nor when the blasts it would add to cannot hurt it. */
    @ParameterizedTest
    @CsvSource({"FIRE, true", "NECROTIC, false", "FORCE, false"})
    void aHexIsNotCastOnACreatureItCannotHurt(DamageType immuneTo, boolean hexes) {
        Combatant target = new Combatant(spec(NEXT, Side.ENEMY, at(12, 5), 100).attacks(List.of(sword(5)))
                .damageResponses(Map.of(immuneTo, DamageResponse.IMMUNE)).build());

        assertThat(casts(turn(warlock(), target)).contains(HEX)).isEqualTo(hexes);
    }

    /**
     * Against the slot's best other use: a Mind Spike is worth 13.5 less 4.5. Three rounds of Hex are worth 12.6 less 4.5 and
     * four are worth 16.8 less 4.5, and at 10.2 a turn 30 Hit Points last three rounds and 31 last four. (The Mind Spike
     * itself is not cast: the blast costs no slot and is worth 10.2.)
     */
    @ParameterizedTest
    @CsvSource({"30, false", "31, true"})
    void aWarlockCastsHexWhenItIsWorthMoreThanItsOtherSpells(int hp, boolean hexes) {
        EventLog log = turn(warlock(SpellCatalog.MIND_SPIKE), foe(NEXT, at(12, 5), hp, 5));

        assertThat(casts(log)).isEqualTo(hexes ? List.of(HEX, BLAST) : List.of(BLAST));
    }

    /** At most ten rounds are counted: 42 less 4.5 is more than a spell worth 41.5 less 4.5 and less than one worth 42.5. */
    @ParameterizedTest
    @CsvSource({"83, Hex", "85, Ruin"})
    void theRoundsOfAHexAreCountedUpToTen(int damage, String first) {
        assertThat(casts(turn(warlock(ruin(damage)), foe(NEXT, at(12, 5), 1000, 5)))).startsWith(first);
    }

    /** A spell of level 3 that deals this much to whoever fails its save, and nothing else. */
    private static Spell ruin(int damage) {
        return ruin(3, damage);
    }

    private static Spell ruin(int level, int damage) {
        return new Spell("ruin", "Ruin", level, Spell.CastingTime.ACTION, 120, false,
                SpellKind.SaveDamage.of(Ability.WIS, (slot, heroLevel) -> Dice.of(0, 1, damage), DamageType.PSYCHIC, SpellKind.OnSuccess.NONE));
    }

    /**
     * The blasts hit an Armor Class of 10 0.85 of the time and one of 20 0.35 of it, and only a hit adds the die: in ten rounds
     * 59.5 against somebody in rags and 24.5 against somebody in plate. The other spell is worth 41.5 to either.
     */
    @ParameterizedTest
    @CsvSource({"10, Hex", "20, Ruin"})
    void aHexIsWorthLessTheHarderItsTargetIsToHit(int armorClass, String first) {
        Combatant target = new Combatant(foe(NEXT, at(12, 5), 1000, 5).spec().toBuilder().ac(armorClass).build());

        assertThat(casts(turn(warlock(ruin(83)), target))).startsWith(first);
    }

    /**
     * The same against a spell with an attack roll, worth 48 less 4.5, wherever the enemy stands: beside the warlock it would
     * be made at Disadvantage, and a levelled spell is not marked down for that.
     */
    @ParameterizedTest
    @ValueSource(ints = {12, 6})
    void theOtherSpellIsWorthTheSameBesideAnEnemy(int x) {
        Spell lance = new Spell("lance", "Lance", 3, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 80), DamageType.FORCE));

        assertThat(casts(turn(warlock(lance), foe(NEXT, at(x, 5), 1000, 5)))).startsWith("Lance");
    }

    /**
     * What the die adds to a hit is no more than what a hit leaves the damage target: nothing to a creature of 8 Hit Points,
     * however many others stand behind it. To one of 10 it adds 1.5, and that pays because the rounds are counted by the Hit
     * Points of all the enemies: the 10 alone would be one round's work.
     */
    @ParameterizedTest
    @CsvSource({"8, false", "10, true", "12, true"})
    void aHexIsWorthNothingOnACreatureThatOneBeamDrops(int hp, boolean hexes) {
        Combatant target = foe(NEXT, at(12, 5), 100, 30);
        CombatantTestAccess.setHp(target, hp);

        EventLog log = turn(warlock(), target, foe("others", at(20, 5), 300, 1));

        assertThat(casts(log).contains(HEX)).isEqualTo(hexes);
        assertThat(casts(log)).contains(BLAST);
    }

    /** It curses the creature its blasts go at, and not the weaker one its dagger could reach. */
    @Test
    void aWarlockCursesTheCreatureItBlasts() {
        EventLog log = turn(warlock(), foe("beside", at(6, 5), 100, 1), foe(NEXT, at(15, 5), 100, 30));

        assertThat(marked(log)).containsExactly(NEXT);
    }

    /** No second slot in a turn, and no second concentration. */
    @Test
    void aWarlockThatHoldsSomethingDoesNotCastHex() {
        Combatant warlock = warlock();
        warlock.setConcentratingOn("hold-person");

        assertThat(casts(turn(warlock, foe(NEXT, at(12, 5), 100, 5)))).containsExactly(BLAST);
    }

    /** Its cursed creature was down as the turn began: the curse moves, for no slot. */
    @Test
    void aWarlockMovesItsHexToTheNextDamageTarget() {
        Combatant warlock = marking(warlock(), SpellCatalog.HEX.id(), FIRST);

        EventLog log = turn(warlock, fallen(foe(FIRST, at(8, 5), 10, 5)), foe(NEXT, at(12, 5), 100, 5));

        assertThat(marked(log)).containsExactly(NEXT);
        assertThat(casts(log)).containsExactly(BLAST);
        assertThat(warlock.slotCount(3)).isEqualTo(2);
    }
}
