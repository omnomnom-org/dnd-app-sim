package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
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
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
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

/**
 * One spell at a time, as the shared policy plays it: what a caster does with the one spell slot of its turn, and how
 * a sorcerer casts two spells in a turn within the rule of Quickened Spell.
 */
class SpellTurnPolicyTest {

    private static final long SEED = 11;
    private static final Grid FIELD = Grid.open(30, 12);
    private static final String CASTER = "caster";
    private static final String ALLY = "ally";
    private static final String FOE = "foe";
    private static final String WORD = "Healing Word";
    private static final String BOLT = "Guiding Bolt";
    private static final String FLAME = "Sacred Flame";
    private static final String FIREBALL = "Fireball";
    private static final String FIRE_BOLT = "Fire Bolt";
    private static final int POINTS = 6;

    private static final TurnPolicy POLICY = TacticalPolicy.DEFAULT;

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    private static AttackProfile sword(int damage) {
        return AttackProfile.builder("Sword", AttackKind.MELEE, 5, Dice.of(1, 8, damage), DamageType.SLASHING).reachFt(5).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.of(10, 10, 10, 10, 16, 16), 13, hp).position(at);
    }

    private static Combatant creature(String id, Side side, Cell at, int hp, AttackProfile... attacks) {
        return new Combatant(spec(id, side, at, hp).attacks(List.of(attacks)).build());
    }

    /** A level 5 caster of 60 Hit Points with slots of levels 1 and 3, one cantrip and these spells. */
    private static CombatantSpec.Builder casterSpec(Cell at, Ability ability, Spell cantrip, Spell... spells) {
        SpellcastingSpec casting = new SpellcastingSpec(ability,
                List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(3, 2)), List.of(cantrip), List.of(spells), false);
        return spec(CASTER, Side.PARTY, at, 60).spellcasting(casting);
    }

    private static Combatant cleric(Cell at, Spell... spells) {
        return new Combatant(casterSpec(at, Ability.WIS, SpellCatalog.SACRED_FLAME, spells).build());
    }

    /** A caster of Charisma with Fire Bolt and six Sorcery Points. */
    private static Combatant sorcerer(Cell at, Spell... spells) {
        return new Combatant(casterSpec(at, Ability.CHA, SpellCatalog.FIRE_BOLT, spells)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.SORCERY, POINTS)))
                .build());
    }

    /** One round in which {@code actor} is played by the policy and everybody else stands still. */
    private static EventLog turn(Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(FIELD, all, new LabeledRandom(SEED))
                .policyFor(c -> c == actor ? POLICY : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    private static List<String> castBy(EventLog log) {
        return log.of(CombatEvent.SpellCast.class).stream().filter(s -> s.caster().equals(CASTER)).map(CombatEvent.SpellCast::spell).toList();
    }

    // ---- one slot a turn ---------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"0, true", "100, false"})
    void aHealerThatSpentTheTurnsSlotOnAWordCastsItsCantripAndNotALevelledSpell(int alliesHp, boolean wordFirst) {
        // With the ally standing, the action goes to Guiding Bolt. With the ally at 0 the word takes the turn's slot,
        // and the action is the cantrip: before, it was Guiding Bolt all the same, a second slot in one turn.
        Combatant cleric = cleric(at(1, 5), SpellCatalog.HEALING_WORD, SpellCatalog.GUIDING_BOLT);
        Combatant ally = creature(ALLY, Side.PARTY, at(5, 5), 100);
        CombatantTestAccess.setHp(ally, alliesHp);
        ally.stabilize();

        EventLog log = turn(cleric, ally, creature(FOE, Side.ENEMY, at(11, 5), 100));

        assertThat(castBy(log)).isEqualTo(wordFirst ? List.of(WORD, FLAME) : List.of(BOLT));
        // One slot is gone either way: the word's, or the bolt's (which the policy casts from a level 3 slot).
        assertThat(cleric.slotCount(1) + cleric.slotCount(3)).isEqualTo(5);
    }

    @Test
    void aHealerThatSpentTheTurnsSlotDoesNotWalkTowardsAnAllyItCouldNotBless() {
        // The word reaches the fallen swordsman 45 ft off, who is then the ally worth blessing. Bless carries 30 ft and
        // would be a second slot: the healer stays where it is and casts its cantrip.
        Combatant cleric = cleric(at(1, 5), SpellCatalog.HEALING_WORD, SpellCatalog.BLESS);
        Combatant ally = creature(ALLY, Side.PARTY, at(10, 5), 100, sword(60));
        CombatantTestAccess.setHp(ally, 0);
        ally.stabilize();

        EventLog log = turn(cleric, ally, creature(FOE, Side.ENEMY, at(12, 5), 100));

        assertThat(castBy(log)).containsExactly(WORD, FLAME);
        assertThat(cleric.position()).isEqualTo(at(1, 5));
    }

    // ---- one concentration ----------------------------------------------------------------------

    /**
     * A caster keeps what holds. Two swordsmen worth holding stand together 60 ft off: a wizard that concentrates on
     * nothing casts its pattern at them. One that already holds a third creature casts neither the pattern nor Hold
     * Person, which would end the hold it has, and throws its Fireball at the two.
     */
    @ParameterizedTest
    @CsvSource({"false, Hypnotic Pattern", "true, Fireball"})
    void aCasterThatHoldsACreatureCastsNoSecondSpellThatNeedsConcentration(boolean holdsOne, String cast) {
        Combatant wizard = new Combatant(casterSpec(at(1, 5), Ability.INT, SpellCatalog.FIRE_BOLT,
                SpellCatalog.HYPNOTIC_PATTERN, SpellCatalog.HOLD_PERSON, SpellCatalog.FIREBALL).build());
        Combatant held = creature("held", Side.ENEMY, at(1, 11), 200);
        if (holdsOne) {
            held.applyEffect(EffectSpec.of(CASTER, "Hold Person", new Ending.Rounds(10), Condition.PARALYZED).heldBy(CASTER));
            wizard.setConcentratingOn("hold-person");
        }
        Combatant first = creature(FOE, Side.ENEMY, at(13, 5), 200, sword(40));
        Combatant second = creature("other", Side.ENEMY, at(14, 5), 200, sword(40));

        EventLog log = turn(wizard, held, first, second);

        assertThat(castBy(log)).containsExactly(cast);
        assertThat(log.of(CombatEvent.ConcentrationBroken.class)).isEmpty();
        assertThat(held.hasCondition(Condition.PARALYZED)).isEqualTo(holdsOne);
    }

    @Test
    void twoCastersOfOneBuffDoNotTakeItFromEachOtherInTurn() {
        // Three swordsmen are worth blessing, and two clerics can do it. The first that acts does. The second would
        // give them nothing they do not have, and the first, left sustaining nothing, would bless them again: it
        // casts its flame, and so does the first from then on.
        List<Combatant> all = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            all.add(creature("swordsman-" + i, Side.PARTY, at(4, 4 + i), 100, sword(60)));
        }
        all.add(cleric(at(1, 5), SpellCatalog.BLESS));
        all.add(new Combatant(spec("other", Side.PARTY, at(1, 7), 60).spellcasting(new SpellcastingSpec(Ability.WIS,
                List.of(new SpellcastingSpec.Slot(1, 4)), List.of(SpellCatalog.SACRED_FLAME), List.of(SpellCatalog.BLESS), false)).build()));
        all.add(creature(FOE, Side.ENEMY, at(9, 5), 500));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, all, new LabeledRandom(SEED))
                .policyFor(c -> c.spells().isEmpty() ? TurnPolicy.IDLE : POLICY).sink(log).build();
        fight.rollInitiative();
        for (int round = 0; round < 3; round++) {
            fight.runRound();
        }

        List<String> cast = log.of(CombatEvent.SpellCast.class).stream().map(CombatEvent.SpellCast::spell).toList();
        assertThat(cast).containsExactly("Bless", FLAME, FLAME, FLAME, FLAME, FLAME);
        assertThat(log.of(CombatEvent.ConcentrationBroken.class)).isEmpty();
    }

    // ---- creatures that cannot act, and creatures that damage would free ----------------------------

    /** A creature under a pattern cast by somebody else: Incapacitated until it is damaged. */
    private static Combatant patterned(String id, Cell at, int hp, AttackProfile... attacks) {
        Combatant c = creature(id, Side.ENEMY, at, hp, attacks);
        c.applyEffect(EffectSpec.of("somebody", "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).endingOnDamage()).heldBy("somebody"));
        return c;
    }

    private static Combatant wizard(Cell at, Spell... spells) {
        return new Combatant(casterSpec(at, Ability.INT, SpellCatalog.FIRE_BOLT, spells).build());
    }

    private static List<String> attackedBy(EventLog log) {
        return log.of(CombatEvent.Attack.class).stream().filter(a -> a.attacker().equals(CASTER)).map(CombatEvent.Attack::target).toList();
    }

    @Test
    void aControlSpellIsAimedAtACreatureThatCanActAndNotAtTheMoreDangerousOneThatCannot() {
        Combatant wizard = wizard(at(1, 5), SpellCatalog.HOLD_PERSON);
        Combatant stunned = creature("stunned", Side.ENEMY, at(9, 3), 200, sword(60));
        stunned.applyEffect(EffectSpec.of("somebody", "Stunning Strike", new Ending.Rounds(10), Condition.STUNNED));
        Combatant free = creature(FOE, Side.ENEMY, at(9, 7), 200, sword(20));

        EventLog log = turn(wizard, stunned, free);

        assertThat(castBy(log)).containsExactly("Hold Person");
        assertThat(stunned.hasCondition(Condition.PARALYZED)).isFalse();
        // It was aimed at the one that is up: that one is held unless it saved, and then nothing is sustained.
        assertThat(free.hasCondition(Condition.PARALYZED)).isEqualTo(wizard.concentratingOn() != null);
    }

    @Test
    void noControlSpellIsCastWhenTheOnlyEnemyCannotActAsItIs() {
        Combatant wizard = wizard(at(1, 5), SpellCatalog.HOLD_PERSON);
        Combatant stunned = creature(FOE, Side.ENEMY, at(9, 5), 200, sword(60));
        stunned.applyEffect(EffectSpec.of("somebody", "Stunning Strike", new Ending.Rounds(10), Condition.STUNNED));

        EventLog log = turn(wizard, stunned);

        assertThat(castBy(log)).containsExactly(FIRE_BOLT);
    }

    @Test
    void aPatternIsNotCastAtTheLastEnemyAbleToAct() {
        // One held monster and nobody else to fight is no gain: the first hit frees it. Two are worth holding
        // (aCasterThatHoldsACreatureCastsNoSecondSpellThatNeedsConcentration, its first row).
        Combatant wizard = wizard(at(1, 5), SpellCatalog.HYPNOTIC_PATTERN);

        EventLog log = turn(wizard, creature(FOE, Side.ENEMY, at(13, 5), 200, sword(40)));

        assertThat(castBy(log)).containsExactly(FIRE_BOLT);
        assertThat(wizard.slotCount(3)).isEqualTo(2);
    }

    @Test
    void anAttackerLeavesTheCreatureThatDamageWouldFreeAndGoesForTheOneThatIsUp() {
        // The patterned one is beside the swordsman and nearly dead: by the score it is the one to kill. It is left
        // alone while another enemy stands, 15 ft further on.
        Combatant swordsman = creature(CASTER, Side.PARTY, at(5, 5), 100, sword(5));
        Combatant held = patterned("held", at(6, 5), 200, sword(10));
        CombatantTestAccess.setHp(held, 3);
        Combatant up = creature(FOE, Side.ENEMY, at(9, 5), 200, sword(10));

        EventLog log = turn(swordsman, held, up);

        assertThat(attackedBy(log)).containsExactly(FOE);
        assertThat(held.heldUntilDamaged()).isTrue();
    }

    /**
     * The one that is up is out of reach this turn. The patterned one beside the attacker is left alone all the same,
     * by a weapon and by a stat block's routine, and a ranger marks the one that is up: the attacker walks up to it.
     */
    @ParameterizedTest
    @CsvSource({"false, false", "true, false", "false, true"})
    void anAttackerThatCannotReachTheOneThatIsUpStillDoesNotWakeTheSleeping(boolean routine, boolean marks) {
        AttackProfile blade = sword(5);
        CombatantSpec.Builder build = spec(CASTER, Side.PARTY, at(5, 5), 100).attacks(List.of(blade));
        if (routine) {
            build.routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(blade))))));
        }
        if (marks) {
            build.resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, 1)))
                    .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(SpellCatalog.HUNTERS_MARK), false));
        }
        Combatant attacker = new Combatant(build.build());
        Combatant held = patterned("held", at(6, 5), 200, sword(10));
        Combatant up = creature(FOE, Side.ENEMY, at(20, 5), 200, sword(10));

        EventLog log = turn(attacker, held, up);

        assertThat(attackedBy(log)).isEmpty();
        assertThat(held.heldUntilDamaged()).isTrue();
        assertThat(feetBetween(attacker, up)).isLessThan(75);
        assertThat(attacker.markedTarget()).isEqualTo(marks ? FOE : null);
    }

    @Test
    void whenOnlyPatternedEnemiesStandOneOfThemIsAttackedAndTheOtherLeftAsleep() {
        Combatant swordsman = new Combatant(spec(CASTER, Side.PARTY, at(5, 5), 100).attacks(List.of(sword(5))).extraAttacks(1).build());
        Combatant first = patterned("first", at(6, 5), 200, sword(10));
        Combatant second = patterned("second", at(5, 6), 200, sword(10));

        EventLog log = turn(swordsman, first, second);

        // Both swings go to the one the first swing went to, whether or not it landed.
        assertThat(attackedBy(log)).containsExactly("first", "first");
        assertThat(second.heldUntilDamaged()).isTrue();
    }

    /**
     * A Fireball that would also wake two patterned creatures is thrown only when it is still worth more than the
     * cantrip. It averages 28, 21 a target at the assumed save; waking a swordsman costs two rounds of its 24.5, six
     * in ten of which hit. With one creature up beside the two asleep it is worth 63 less 58.8 for the waking and 4.5 for the
     * slot, less than nothing: the cantrip is cast. With three up it is worth 42 more, and is thrown.
     */
    @ParameterizedTest
    @CsvSource({"1, Fire Bolt", "3, Fireball"})
    void anAreaIsThrownOverTheSleepingOnlyWhenThoseItCatchesAwakeAreWorthTheWaking(int awake, String cast) {
        Combatant wizard = wizard(at(1, 5), SpellCatalog.FIREBALL);
        List<Combatant> others = new ArrayList<>();
        others.add(patterned("asleep-1", at(14, 4), 200, sword(20)));
        others.add(patterned("asleep-2", at(14, 6), 200, sword(20)));
        for (int i = 0; i < awake; i++) {
            others.add(creature("awake-" + i, Side.ENEMY, at(13, 4 + i), 200, sword(10)));
        }

        EventLog log = turn(wizard, others.toArray(Combatant[]::new));

        assertThat(castBy(log)).containsExactly(cast);
        assertThat(others.get(0).heldUntilDamaged()).isEqualTo(awake == 1);
    }

    // ---- fall back on what reaches ---------------------------------------------------------------

    private static int feetBetween(Combatant a, Combatant b) {
        return GridMath.distanceFt(a.position(), b.position());
    }

    /**
     * Burning Hands from a level 3 slot is its best spell and carries 15 ft; the foe is more than a move short of that. The wizard casts
     * Fire Bolt from where it stands. It walks up to throw the other on its next turn only where nobody could come to blows with it
     * at the end of that walk: not to a foe with a blade that is 30 ft off then, which walks up and strikes; but to one that is 40 ft off
     * then, and to one that shoots, for that shoots it wherever it stands.
     */
    @ParameterizedTest
    @CsvSource({"60, false, 60", "70, false, 40", "60, true, 30"})
    void aCasterWhoseChosenSpellCannotReachCastsWhatDoesAndComesNearerOnlyWhereNobodyStrikesIt(int feetOff, boolean shoots, int then) {
        Combatant wizard = wizard(at(1, 5), SpellCatalog.BURNING_HANDS);
        AttackProfile bow = AttackProfile.builder("Bow", AttackKind.RANGED, 5, Dice.of(1, 8, 12), DamageType.PIERCING).rangeFt(150).build();
        Cell there = at(1 + feetOff / 5, 5);
        Combatant foe = shoots ? creature(FOE, Side.ENEMY, there, 200, sword(10), bow) : creature(FOE, Side.ENEMY, there, 200, sword(10));

        EventLog log = turn(wizard, foe);

        assertThat(castBy(log)).containsExactly(FIRE_BOLT);
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(feetBetween(wizard, foe)).isEqualTo(then);
        assertThat(wizard.slotCount(3)).isEqualTo(2);
    }

    /** Alone it would come within the walk of the foe, and stays. At the pace of its friend, who walks 30 ft, it does not come so near, and goes. */
    @ParameterizedTest
    @CsvSource({"false, 75", "true, 45"})
    void aFastCasterComesNearerAsFarAsItsFriendWalks(boolean withAFriend, int then) {
        Combatant wizard = new Combatant(casterSpec(at(1, 5), Ability.INT, SpellCatalog.FIRE_BOLT, SpellCatalog.BURNING_HANDS).speedFt(50).build());
        Combatant foe = creature(FOE, Side.ENEMY, at(16, 5), 200, sword(10));
        if (withAFriend) {
            turn(wizard, foe, creature("friend", Side.PARTY, at(0, 5), 200, sword(10)));
        } else {
            turn(wizard, foe);
        }
        assertThat(feetBetween(wizard, foe)).isEqualTo(then);
    }

    @Test
    void aCasterGoesNearerForASpellThatIsCastFromAfar() {
        // The same spell carrying 60 ft, and the foe 100 ft off: it goes on until it is near enough for the next turn.
        Spell farther = new Spell("shatter", "Shatter", 1, Spell.CastingTime.ACTION, 60, false, SpellCatalog.BURNING_HANDS.kind());
        Combatant wizard = wizard(at(1, 5), farther);
        Combatant foe = creature(FOE, Side.ENEMY, at(21, 5), 200);

        EventLog log = turn(wizard, foe);

        assertThat(castBy(log)).containsExactly(FIRE_BOLT);
        assertThat(feetBetween(wizard, foe)).isEqualTo(70);
    }

    /**
     * The same when the choice was the weapon: its sword is worth more than its cantrip, and the foe is out of reach
     * of a move and a swing. From 50 ft the flame reaches at once, so it is cast and the caster closes in after it.
     * From 80 ft nothing reaches until the caster has made its plain move, and then the flame does: it walks and
     * casts, and does not Dash up to a foe it could do something to.
     */
    @ParameterizedTest
    @CsvSource({"11, 20", "17, 50"})
    void aCasterWhoseWeaponCannotReachCastsTheCantripThatDoes(int foeX, int feetAfter) {
        Combatant cleric = new Combatant(casterSpec(at(1, 5), Ability.WIS, SpellCatalog.SACRED_FLAME).attacks(List.of(sword(20))).build());
        Combatant foe = creature(FOE, Side.ENEMY, at(foeX, 5), 200);

        EventLog log = turn(cleric, foe);

        assertThat(castBy(log)).containsExactly(FLAME);
        assertThat(attackedBy(log)).isEmpty();
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(feetBetween(cleric, foe)).isEqualTo(feetAfter);
    }

    @Test
    void aCasterThatAPlainMoveBringsNearEnoughForItsCantripDoesNotDashForItsBestSpell() {
        // Burning Hands is its best spell and carries 15 ft; Sacred Flame carries 60, and the unarmed foe is 80 ft
        // off. Nothing reaches from where it stands. A Dash would end 20 ft off with nothing cast.
        Combatant cleric = cleric(at(1, 5), SpellCatalog.BURNING_HANDS);
        Combatant foe = creature(FOE, Side.ENEMY, at(17, 5), 200);

        EventLog log = turn(cleric, foe);

        assertThat(castBy(log)).containsExactly(FLAME);
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(feetBetween(cleric, foe)).isEqualTo(50);
    }

    @Test
    void aFallbackHasOneSlotATurnToo() {
        // The word for the fallen ally took the turn's slot. The sword is the best of what is left and cannot reach;
        // of what does, Guiding Bolt is worth more than the flame and would be a second slot.
        Combatant cleric = new Combatant(casterSpec(at(1, 5), Ability.WIS, SpellCatalog.SACRED_FLAME, SpellCatalog.HEALING_WORD,
                SpellCatalog.GUIDING_BOLT).attacks(List.of(sword(20))).build());
        Combatant ally = creature(ALLY, Side.PARTY, at(1, 8), 100);
        CombatantTestAccess.setHp(ally, 0);
        ally.stabilize();

        EventLog log = turn(cleric, ally, creature(FOE, Side.ENEMY, at(11, 5), 200));

        assertThat(castBy(log)).containsExactly(WORD, FLAME);
    }

    /**
     * What a fallback spell is aimed at is somebody in its range; what it is worth is asked of the whole field. The
     * most dangerous enemy is 140 ft off, out of Hold Person's reach this turn, and the pattern reaches only the
     * nearer one. That one is worth holding while the far one can act, and not when it is the last that can.
     */
    @ParameterizedTest
    @CsvSource({"false, Hypnotic Pattern", "true, Fire Bolt"})
    void aFallbackPatternCountsTheEnemiesOutOfItsRangeAmongThoseAbleToAct(boolean farOneStunned, String cast) {
        Combatant wizard = wizard(at(1, 5), SpellCatalog.HOLD_PERSON, SpellCatalog.HYPNOTIC_PATTERN);
        // Hold Person carries 60 ft: neither the near one, 95 ft off, nor the far one can be brought into it by a move.
        Combatant near = creature("near", Side.ENEMY, at(20, 5), 200, sword(30));
        Combatant far = creature(FOE, Side.ENEMY, at(29, 5), 200, sword(60));
        if (farOneStunned) {
            far.applyEffect(EffectSpec.of("somebody", "Stunning Strike", new Ending.Rounds(10), Condition.STUNNED));
        }

        EventLog log = turn(wizard, near, far);

        assertThat(castBy(log)).containsExactly(cast);
    }

    @Test
    void aFallbackHoldIsAimedAtTheMostDangerousCreatureInRangeThatCanAct() {
        // The ogre far off is the one it would hold. In range stand a stunned knight, more dangerous than the guard
        // beside it, and the guard: the guard is held.
        Combatant wizard = wizard(at(1, 5), SpellCatalog.HOLD_PERSON);
        Combatant knight = creature("knight", Side.ENEMY, at(9, 3), 200, sword(40));
        knight.applyEffect(EffectSpec.of("somebody", "Stunning Strike", new Ending.Rounds(10), Condition.STUNNED));
        Combatant guard = creature("guard", Side.ENEMY, at(9, 7), 200, sword(20));
        Combatant ogre = creature(FOE, Side.ENEMY, at(25, 5), 200, sword(80));

        EventLog log = turn(wizard, knight, guard, ogre);

        assertThat(castBy(log)).containsExactly("Hold Person");
        assertThat(knight.hasCondition(Condition.PARALYZED)).isFalse();
        assertThat(ogre.hasCondition(Condition.PARALYZED)).isFalse();
        assertThat(guard.hasCondition(Condition.PARALYZED)).isEqualTo(wizard.concentratingOn() != null);
    }

    @Test
    void aFallbackLeavesASleepingCreatureInItsRangeAlone() {
        // Only the patterned one is within Sacred Flame's 60 ft. The other is up and out of everything's reach, so
        // nothing is done to the sleeper and the caster walks on.
        Combatant cleric = cleric(at(1, 5));
        Combatant asleep = patterned("asleep", at(8, 5), 200, sword(10));
        Combatant up = creature(FOE, Side.ENEMY, at(26, 5), 200);

        EventLog log = turn(cleric, asleep, up);

        assertThat(castBy(log)).isEmpty();
        assertThat(asleep.heldUntilDamaged()).isTrue();
        assertThat(feetBetween(cleric, up)).isLessThan(125);
    }

    @Test
    void aCasterWithNothingThatReachesButItsDaggerStabsTheEnemyBesideIt() {
        // Hold Person is meant for the ogre 100 ft off, too far for this turn. Held, the unarmed goblin beside the
        // caster would be worth nothing, and the caster has no cantrip: what reaches is the dagger.
        Combatant caster = new Combatant(spec(CASTER, Side.PARTY, at(1, 5), 60)
                .attacks(List.of(sword(1)))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(2, 2)), List.of(),
                        List.of(SpellCatalog.HOLD_PERSON), false))
                .build());
        Combatant goblin = creature("goblin", Side.ENEMY, at(2, 5), 200);
        Combatant ogre = creature(FOE, Side.ENEMY, at(21, 5), 200, sword(60));

        EventLog log = turn(caster, goblin, ogre);

        assertThat(attackedBy(log)).containsExactly("goblin");
        assertThat(castBy(log)).isEmpty();
        assertThat(caster.slotCount(2)).isEqualTo(2);
    }

    /**
     * What a fallback is worth is weighed as the first choice was: a spell has to be worth more than the weapon, and a
     * flame that averages 9, made good half the time, is worth just what a blow of 9 is that lands as often.
     */
    @Test
    void aFallbackTakesTheWeaponWhenTheSpellIsWorthNoMore() {
        AttackProfile mace = AttackProfile.builder("Mace", AttackKind.MELEE, 5, Dice.of(0, 1, 9), DamageType.BLUDGEONING).reachFt(5).build();
        Combatant caster = new Combatant(casterSpec(at(1, 5), Ability.WIS, SpellCatalog.SACRED_FLAME, SpellCatalog.HOLD_PERSON)
                .attacks(List.of(mace)).build());
        // Hold Person is meant for the ogre, out of its reach this turn; it is worth nothing on the unarmed goblin.
        Combatant goblin = creature("goblin", Side.ENEMY, at(2, 5), 200);
        Combatant ogre = creature(FOE, Side.ENEMY, at(21, 5), 200, sword(60));

        EventLog log = turn(caster, goblin, ogre);

        assertThat(attackedBy(log)).containsExactly("goblin");
        assertThat(castBy(log)).isEmpty();
    }

    @Test
    void anUnarmedCasterFallsBackOnASpellThatFallsJustShortOfItsSlotAsItWouldHaveChosenIt() {
        // One Hit Point is all there is to burn beside it, for a slot weighed at 1.5. It has nothing else to do, and
        // the action step would cast at such a target too.
        Combatant caster = new Combatant(spec(CASTER, Side.PARTY, at(5, 5), 60)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(),
                        List.of(SpellCatalog.BURNING_HANDS), false))
                .build());
        Combatant beside = creature("beside", Side.ENEMY, at(5, 6), 1);
        Combatant far = creature(FOE, Side.ENEMY, at(20, 5), 200, sword(30));

        EventLog log = turn(caster, beside, far);

        assertThat(castBy(log)).containsExactly("Burning Hands");
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
    }

    @Test
    void aCasterWithNothingThatReachesAtAllWalksOnOrDashesAsBefore() {
        // No cantrip and no weapon: nothing reaches the foe 70 ft off, which has nothing to strike with. The
        // movement policy's Dash is what is left, and the turn ends on it. A plain move would bring the foe within
        // Hold Person's 60 ft, but holding a creature that does nothing is worth nothing and keeps nobody from a Dash.
        Combatant caster = new Combatant(spec(CASTER, Side.PARTY, at(1, 5), 60)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(2, 2)), List.of(),
                        List.of(SpellCatalog.BURNING_HANDS, SpellCatalog.HOLD_PERSON), false))
                .build());
        Combatant foe = creature(FOE, Side.ENEMY, at(15, 5), 200);

        EventLog log = turn(caster, foe);

        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(new CombatEvent.Dash(CASTER));
        assertThat(castBy(log)).isEmpty();
        assertThat(feetBetween(caster, foe)).isEqualTo(15);
    }

    @Test
    void aCasterBesideAnOpponentDoesNotDashAwayToBringItsOwnFireToBearOnAFarOne() {
        // The wounded one 50 ft off is the one it would rather burn, and Burning Hands starts from the caster: a move
        // does not bring it within 15 ft. The swordsman beside the caster is in the fire as the caster stands. It
        // burns that one; before, it walked or Dashed out of the swordsman's reach and cast nothing.
        Combatant wizard = wizard(at(5, 5), SpellCatalog.BURNING_HANDS);
        Combatant beside = creature("beside", Side.ENEMY, at(5, 6), 200, sword(2));
        Combatant far = creature(FOE, Side.ENEMY, at(15, 5), 200, sword(2));
        CombatantTestAccess.setHp(far, 5);

        EventLog log = turn(wizard, beside, far);

        assertThat(castBy(log)).containsExactly("Burning Hands");
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(beside.hp()).isLessThan(200);
    }

    // ---- Quickened Spell ---------------------------------------------------------------------------

    @Test
    void aSorcererQuickensItsLevelledSpellAndCastsItsCantripWithTheAction() {
        // Two spells in the turn, the levelled one first: the engine allows that pair only with the levelled spell
        // Quickened (SpellsOfATurnTest). One slot, two Sorcery Points, and nothing left of the turn.
        Combatant sorcerer = sorcerer(at(1, 5), SpellCatalog.FIREBALL);
        Combatant first = creature(FOE, Side.ENEMY, at(13, 5), 200);
        Combatant second = creature("other", Side.ENEMY, at(14, 5), 200);

        EventLog log = turn(sorcerer, first, second);

        assertThat(castBy(log)).containsExactly(FIREBALL, FIRE_BOLT);
        assertThat(sorcerer.slotCount(3)).isEqualTo(1);
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(POINTS - ResourceIds.QUICKENED_SPELL_COST);
    }

    @Test
    void aSorcererWithoutThePointsCastsItsLevelledSpellWithTheActionAndNothingElse() {
        Combatant sorcerer = sorcerer(at(1, 5), SpellCatalog.FIREBALL);
        sorcerer.spendResource(ResourceIds.SORCERY, POINTS - 1);
        Combatant first = creature(FOE, Side.ENEMY, at(13, 5), 200);
        Combatant second = creature("other", Side.ENEMY, at(14, 5), 200);

        EventLog log = turn(sorcerer, first, second);

        assertThat(castBy(log)).containsExactly(FIREBALL);
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(1);
    }

    @Test
    void aSorcererWhoseActionIsACantripStillQuickensASecondOne() {
        // No levelled spell is cast, so a Quickened cantrip after the action's cantrip is within the rule, as before.
        Combatant sorcerer = sorcerer(at(1, 5));

        EventLog log = turn(sorcerer, creature(FOE, Side.ENEMY, at(13, 5), 200));

        assertThat(castBy(log)).containsExactly(FIRE_BOLT, FIRE_BOLT);
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(POINTS - ResourceIds.QUICKENED_SPELL_COST);
    }

    /** A creature that every attack hits and that makes no Wisdom or Dexterity save, with a sword of this worth. */
    private static Combatant target(String id, Cell at, int hp, int sword) {
        return target(id, at, 1, hp, sword);
    }

    private static Combatant target(String id, Cell at, int armorClass, int hp, int sword) {
        Combatant c = new Combatant(spec(id, Side.ENEMY, at, 200).ac(armorClass).attacks(List.of(sword(sword)))
                .saveBonuses(Map.of(Ability.WIS, -1000, Ability.DEX, -1000)).build());
        CombatantTestAccess.setHp(c, hp);
        return c;
    }

    @Test
    void theCantripOfThePairGoesAtTheDamageTargetAndNotAtTheCreatureHeld() {
        // The ogre is the one to hold, the wounded orc the one to hurt: the hold is Quickened at the first and the
        // bolt thrown at the second.
        Combatant sorcerer = sorcerer(at(1, 5), SpellCatalog.HOLD_PERSON);
        Combatant ogre = target("ogre", at(9, 3), 200, 60);
        Combatant orc = target("orc", at(9, 7), 20, 40);

        EventLog log = turn(sorcerer, ogre, orc);

        assertThat(castBy(log)).containsExactly("Hold Person", FIRE_BOLT);
        assertThat(ogre.hasCondition(Condition.PARALYZED)).isTrue();
        assertThat(ogre.hp()).isEqualTo(200);
        assertThat(orc.hp()).isLessThan(20);
    }

    @Test
    void noPairIsPlannedForADamageTargetOutOfTheCantripsRange() {
        // The Fireball carries 150 ft and the bolt 120. At 130 ft the spell takes the action, and no point is spent.
        Combatant sorcerer = sorcerer(at(1, 5), SpellCatalog.FIREBALL);

        EventLog log = turn(sorcerer, target(FOE, at(27, 5), 200, 5));

        assertThat(castBy(log)).containsExactly(FIREBALL);
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(POINTS);
    }

    @Test
    void aFallbackOnALevelledSpellIsAPairToo() {
        // Hold Person is meant for the ogre 100 ft off and cannot be brought to bear. Of what reaches, the Fireball is
        // worth most, and it is cast as the first choice would have been: Quickened, with the bolt after it.
        Combatant sorcerer = sorcerer(at(1, 5), SpellCatalog.HOLD_PERSON, SpellCatalog.FIREBALL);
        Combatant ogre = target("ogre", at(21, 5), 200, 60);

        EventLog log = turn(sorcerer, ogre);

        assertThat(castBy(log)).containsExactly(FIREBALL, FIRE_BOLT);
        assertThat(sorcerer.slotCount(3)).isEqualTo(1);
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(POINTS - ResourceIds.QUICKENED_SPELL_COST);
    }

    /**
     * The sorcerer would hold the ogre 155 ft off, cannot, and falls back on a Quickened Fireball that drops everybody in
     * range of its bolt. The bolt is not thrown and the action is left, but the fallback was the turn's deed: it walks on
     * towards the ogre and does not spend the action on a Dash.
     */
    @Test
    void aSorcererWhoseFallbackLeavesItsCantripNobodyDoesNotDash() {
        Combatant sorcerer = sorcerer(at(1, 5), SpellCatalog.HOLD_PERSON, SpellCatalog.FIREBALL);
        List<Combatant> goblins = List.of(target("one", at(6, 5), 8, 1), target("two", at(7, 5), 8, 1), target("three", at(6, 6), 8, 1));
        List<Combatant> all = new ArrayList<>(goblins);
        all.add(sorcerer);
        all.add(target("ogre", at(32, 5), 200, 60));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(40, 12), all, new LabeledRandom(SEED))
                .policyFor(c -> c == sorcerer ? POLICY : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();

        assertThat(castBy(log)).containsExactly(FIREBALL);
        assertThat(goblins).hasSize(3).noneMatch(Combatant::isConscious);
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(POINTS - ResourceIds.QUICKENED_SPELL_COST);
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(log.of(CombatEvent.Move.class)).extracting(CombatEvent.Move::costFt).containsExactly(30);
    }

    /**
     * The first spell drops the creature it was aimed at, which is hard enough to hit that the Fireball is worth its slot, and
     * the bolt goes at the best of the others in its range: the wounded one, not the one that is whole, and not the fallen one.
     */
    @Test
    void whenTheFirstSpellDropsTheTargetTheCantripGoesAtTheBestOfTheOthers() {
        Combatant sorcerer = sorcerer(at(1, 5), SpellCatalog.FIREBALL);
        Combatant falls = target(FOE, at(7, 5), 15, 14, 5);
        Combatant whole = target("whole", at(14, 3), 200, 5);
        Combatant wounded = target("wounded", at(14, 8), 100, 5);

        EventLog log = turn(sorcerer, falls, whole, wounded);

        assertThat(castBy(log)).containsExactly(FIREBALL, FIRE_BOLT);
        assertThat(falls.isConscious()).isFalse();
        assertThat(whole.hp()).isEqualTo(200);
        assertThat(wounded.hp()).isLessThan(100);
    }

    /**
     * Nobody is left for the bolt: the first spell dropped its target, and the only other enemy that is up is 140 ft
     * off, past the bolt's 120. Nothing is thrown at the fallen one; nor at a sleeping one in range, since an enemy is
     * up.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whenNobodyWorthItIsLeftInRangeTheCantripIsNotThrown(boolean oneSleepsInRange) {
        Combatant sorcerer = sorcerer(at(1, 5), SpellCatalog.FIREBALL);
        Combatant falls = target(FOE, at(5, 5), 15, 14, 5);
        Combatant far = target("far", at(29, 5), 200, 5);
        Combatant asleep = patterned("asleep", at(14, 5), 200, sword(5));

        EventLog log = oneSleepsInRange ? turn(sorcerer, falls, far, asleep) : turn(sorcerer, falls, far);

        assertThat(castBy(log)).containsExactly(FIREBALL);
        assertThat(falls.isConscious()).isFalse();
        assertThat(far.hp()).isEqualTo(200);
        assertThat(asleep.heldUntilDamaged()).isTrue();
    }

    /**
     * A sorcerer that knows Hypnotic Pattern does not wake what it has just put to sleep. Two swordsmen sleep, one of
     * them its damage target, and the bolt goes at the one that stands apart. When nobody is up any more it goes at
     * the better-scored of the sleepers, as every attack does then: one has to be woken.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void theCantripWakesWhatTheFirstSpellPutToSleepOnlyWhenNobodyIsUp(boolean oneStandsApart) {
        Combatant sorcerer = sorcerer(at(1, 5), SpellCatalog.HYPNOTIC_PATTERN);
        Combatant whole = target("whole", at(13, 3), 200, 40);
        Combatant wounded = target("wounded", at(12, 3), 60, 40);
        Combatant apart = target("apart", at(12, 10), 200, 5);

        EventLog log = oneStandsApart ? turn(sorcerer, whole, wounded, apart) : turn(sorcerer, whole, wounded);

        assertThat(castBy(log)).containsExactly("Hypnotic Pattern", FIRE_BOLT);
        assertThat(whole.heldUntilDamaged()).isTrue();
        assertThat(wounded.heldUntilDamaged()).isEqualTo(oneStandsApart);
        assertThat(wounded.hp() < 60).isEqualTo(!oneStandsApart);
        assertThat(apart.hp() < 200).isEqualTo(oneStandsApart);
    }

    /**
     * The same rule for the cantrip that follows a cantrip. The first bolt drops its target; the Quickened one goes at
     * the other, or is not cast, and its Sorcery Points kept, when there is no other.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aQuickenedCantripAfterACantripIsAimedWhenItIsCastToo(boolean thereIsAnother) {
        Combatant sorcerer = sorcerer(at(1, 5));
        Combatant falls = target(FOE, at(7, 5), 1, 5);
        Combatant other = target("other", at(9, 5), 200, 5);

        EventLog log = thereIsAnother ? turn(sorcerer, falls, other) : turn(sorcerer, falls);

        assertThat(falls.isConscious()).isFalse();
        assertThat(castBy(log)).hasSize(thereIsAnother ? 2 : 1).containsOnly(FIRE_BOLT);
        assertThat(other.hp() < 200).isEqualTo(thereIsAnother);
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(thereIsAnother ? POINTS - ResourceIds.QUICKENED_SPELL_COST : POINTS);
    }

    /**
     * The sorcerer's fights are the fights they were before the rule: the same two spells of a turn are cast in the
     * same order from the same streams, only the one that is Quickened changed. The digests are those of this same
     * fight on the engine before the rule (a sorcerer with Fireball, Scorching Ray and Fire Bolt against four
     * swordsmen, everybody played by the policy, to the end), so that this is held and not assumed. It is so of a fight
     * on which no later rule bears: the second spell that is aimed when it is cast, a swordsman that gets up and lies Prone,
     * the rays that go on to the next, the Disadvantage beside an enemy, the chance by which an attack is weighed, the step away from
     * whoever can be left behind: the swordsmen have a Speed of 80 feet, so that nobody can. A digest that
     * agrees by luck would not show that, so the seeds are those whose fight is the same on three engines: before the rule, of
     * rules version 5, and this one. These are the first three.
     */
    @ParameterizedTest
    @CsvSource({
        "13, c4c8ac154325cc2b",
        "35, 77168852b0447b46",
        "38, 6907151fe34d39ff"
    })
    void aSorcerersFightIsTheFightItWasBeforeTheRuleOfQuickenedSpell(long seed, String digestBefore) {
        assertThat(digest(sorcerersFight(seed))).isEqualTo(digestBefore);
    }

    static List<CombatEvent> sorcerersFight(long seed) {
        Combatant sorcerer = sorcerer(at(2, 5), SpellCatalog.FIREBALL, SpellCatalog.SCORCHING_RAY);
        List<Combatant> all = new ArrayList<>(List.of(sorcerer));
        for (int i = 0; i < 4; i++) {
            all.add(new Combatant(spec("swordsman-" + i, Side.ENEMY, at(16 + i % 2, 3 + i), 45).speedFt(80).attacks(List.of(sword(3))).build()));
        }
        EventLog log = new EventLog();
        Encounter.builder(FIELD, all, new LabeledRandom(seed)).policyFor(c -> TacticalPolicy.DEFAULT).sink(log).build().run(20);
        return log.events();
    }

    /** Of the events as those engines wrote them: they did not say what the damage took away, nor what a Dash cost. */
    static String digest(List<CombatEvent> events) {
        String asWrittenThen = events.toString().replaceAll(", taken=\\d+", "").replace(", cost=null]", "]");
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(asWrittenThen.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash).substring(0, 16);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
