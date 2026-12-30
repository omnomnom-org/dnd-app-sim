package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine.Slot;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.HalfSaves;

/**
 * What a creature does differently against somebody easy to hit and somebody hard to hit. Each test has one choice and the
 * Armor Classes on both sides of where it turns: with an attack bonus of 3 an Armor Class of 12 is hit six times in ten.
 */
class ChanceToHitPolicyTest {

    private static final String ACTOR = "actor";
    private static final String BLADE = "Blade";
    private static final String BOW = "Bow";
    private static final String BOLT = "Bolt";
    private static final String BREATH = "Breath";
    private static final Cell HERE = new Cell(5, 5);
    private static final int BESIDE = 6;
    private static final int OFF = 10;
    /** What a level 5 caster of these tests adds to its spell attacks. */
    private static final int BONUS = 3;

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int armorClass, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), armorClass, hp).position(at);
    }

    private static CombatantSpec.Builder actor(AttackProfile... attacks) {
        return spec(ACTOR, Side.ENEMY, HERE, 15, 100).attacks(List.of(attacks));
    }

    /** A creature with this one routine. */
    private static Combatant playing(Slot... slots) {
        List<AttackProfile> attacks = Arrays.stream(slots).flatMap(s -> s.options().stream()).distinct().toList();
        List<SaveAction> saves = Arrays.stream(slots).flatMap(s -> s.saveActions().stream()).distinct().toList();
        return new Combatant(actor(attacks.toArray(AttackProfile[]::new)).saveActions(saves).extraAttacks(slots.length - 1)
                .routines(List.of(new AttackRoutine(List.of(slots)))).build());
    }

    private static Combatant hero(int x, int armorClass) {
        return new Combatant(spec("hero", Side.PARTY, new Cell(x, 5), armorClass, 200).build());
    }

    private static AttackProfile blade(int bonus, int damage) {
        return SureBlow.builder(BLADE, AttackKind.MELEE, bonus, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static AttackProfile bow(int bonus, int damage) {
        return SureBlow.builder(BOW, AttackKind.RANGED, bonus, damage, DamageType.PIERCING).rangeFt(80).rangeLongFt(320).build();
    }

    /** A Bolt for 10 with an attack roll. */
    private static CombatantSpec.Builder knowingABolt(int level, CombatantSpec.Builder creature) {
        Spell bolt = new Spell("bolt", BOLT, level, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, casterLevel) -> Dice.of(0, 1, 10), DamageType.FIRE));
        return creature.spellcasting(level == 0
                ? new SpellcastingSpec(Ability.CHA, List.of(), List.of(bolt), List.of(), false)
                : new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(level, 1)), List.of(), List.of(bolt), false));
    }

    private static EventLog turn(Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(40, 12), all, new LabeledRandom(11))
                .policyFor(c -> c == actor ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    /** What the actor attacks with and casts, in order. */
    private static List<String> deeds(EventLog log) {
        return log.events().stream().flatMap(event -> switch (event) {
            case CombatEvent.Attack attack -> Stream.of(attack.weapon());
            case CombatEvent.SpellCast cast -> Stream.of(cast.spell());
            case CombatEvent.AbilityUse use -> Stream.of(use.ability());
            default -> Stream.<String>of();
        }).toList();
    }

    /**
     * A bow for 10 beside an enemy and a blade. Two rolls that nearly always hit are hardly worse than one, so the easier the
     * target the stronger the blade must be: at 5 it is 9.03 against 8.55 and 9.5. Whom one roll in ten hits, two hit one time
     * in a hundred, and a blade for 2 is the better of them.
     */
    @ParameterizedTest
    @CsvSource({"5, 9, Bow", "5, 10, Blade", "12, 6, Bow", "12, 7, Blade", "17, 3, Bow", "17, 4, Blade", "22, 2, Blade"})
    void theHarderToHitTheSoonerAnArcherDrawsItsBlade(int armorClass, int bladeDeals, String weapon) {
        AttackProfile bow = bow(BONUS, 10);
        AttackProfile blade = blade(BONUS, bladeDeals);

        assertThat(deeds(turn(playing(new Slot(List.of(bow, blade))), hero(BESIDE, armorClass)))).as("in a routine").containsExactly(weapon);
        assertThat(deeds(turn(new Combatant(actor(bow, blade).build()), hero(BESIDE, armorClass)))).as("without one").containsExactly(weapon);
    }

    /** Of two weapons at the same distance the surer one is for the armoured: 12 at a bonus of 0 against 9 at a bonus of 6. */
    @ParameterizedTest
    @CsvSource({"5, Maul", "12, Blade", "17, Blade"})
    void ofTwoWeaponsOfARoutineTheSurerOneIsForTheArmoured(int armorClass, String weapon) {
        AttackProfile maul = SureBlow.builder("Maul", AttackKind.MELEE, 0, 12, DamageType.BLUDGEONING).reachFt(5).build();

        assertThat(deeds(turn(playing(new Slot(List.of(maul, blade(6, 9)))), hero(BESIDE, armorClass)))).containsExactly(weapon);
    }

    /** And so of two routines: two blows of 12 at a bonus of 0 against two of 9 at a bonus of 6. */
    @ParameterizedTest
    @CsvSource({"5, Maul", "17, Blade"})
    void ofTwoRoutinesTheSurerOneIsForTheArmoured(int armorClass, String weapon) {
        AttackProfile maul = SureBlow.builder("Maul", AttackKind.MELEE, 0, 12, DamageType.BLUDGEONING).reachFt(5).build();
        AttackProfile blade = blade(6, 9);
        AttackRoutine mauls = new AttackRoutine(List.of(new Slot(List.of(maul)), new Slot(List.of(maul))));
        AttackRoutine blades = new AttackRoutine(List.of(new Slot(List.of(blade)), new Slot(List.of(blade))));
        Combatant ogre = new Combatant(actor(maul, blade).extraAttacks(1).routines(List.of(mauls, blades)).build());

        assertThat(deeds(turn(ogre, hero(BESIDE, armorClass)))).containsExactly(weapon, weapon);
    }

    /**
     * A weapon for 7 at a bonus of 8 against a Bolt for 10 at 3: 5.95 against 6 for an Armor Class of 12, and 4.55 against 4
     * for one of 16. Beside an enemy the Bolt needs two rolls: 3.6 at 12, and still 8.1 against 6.65 at 6.
     */
    @ParameterizedTest
    @CsvSource({"12, false, Bolt", "16, false, Bow", "12, true, Blade", "6, true, Bolt"})
    void aCasterUsesItsWeaponOnWhomItsSpellsSeldomHit(int armorClass, boolean beside, String deed) {
        AttackProfile weapon = beside ? blade(8, 7) : bow(8, 7);

        assertThat(deeds(turn(new Combatant(knowingABolt(0, actor(weapon)).build()), hero(beside ? BESIDE : OFF, armorClass)))).containsExactly(deed);
    }

    /** A levelled Bolt less 1.5 for its slot against the same weapon: 7.5 against 6.65 at an Armor Class of 6, 4.5 against 5.95 at 12. */
    @ParameterizedTest
    @CsvSource({"6, Bolt", "12, Blade"})
    void aLevelledSpellIsWeighedByItsOwnChanceToo(int armorClass, String deed) {
        assertThat(deeds(turn(new Combatant(knowingABolt(1, actor(blade(8, 7))).build()), hero(BESIDE, armorClass)))).containsExactly(deed);
    }

    /** A Breath that half the saves turn aside does 7 whatever the armour. The blade for 10 does 7.5 and 3.5. */
    @ParameterizedTest
    @CsvSource({"9, Blade", "17, Breath"})
    void whomItCannotHitItBreathesOn(int armorClass, String deed) {
        SaveAction breath = new SaveAction(BREATH, Cost.ACTION, new Area.Cone(15), Ability.DEX, 12, Dice.of(0, 1, 14), DamageType.FIRE,
                List.of(), false, false, new Usage.AtWill(), List.of(), null, null);
        AttackProfile blade = blade(BONUS, 10);

        assertThat(deeds(turn(playing(new Slot(List.of(blade), List.of(breath))), hero(BESIDE, armorClass)))).as("in place of an attack")
                .containsExactly(deed);
        assertThat(deeds(turn(new Combatant(actor(blade).saveActions(List.of(breath)).build()), hero(BESIDE, armorClass)))).as("as its action")
                .containsExactly(deed);
    }

    /**
     * Whom its attack is expected to finish it rather attacks: 10 at six in ten finish the last 6 Hit Points, and against an
     * Armor Class of 14 they are expected to leave 1. The other is the more dangerous.
     */
    @ParameterizedTest
    @CsvSource({"12, weak", "14, dangerous"})
    void whomItCanFinishHangsOnItsArmorClass(int armorClass, String attacked) {
        Combatant weak = new Combatant(spec("weak", Side.PARTY, new Cell(OFF, 5), armorClass, 6).attacks(List.of(blade(BONUS, 1))).build());
        Combatant dangerous = new Combatant(spec("dangerous", Side.PARTY, new Cell(OFF, 6), 12, 100).attacks(List.of(blade(BONUS, 22))).build());

        EventLog log = turn(new Combatant(actor(bow(BONUS, 10)).build()), weak, dangerous);

        assertThat(log.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::target).containsExactly(attacked);
    }

    /** What a spell adds to the Armor Class is in sight as the armour is: at 12 the bow beside the enemy, at 14 the blade. */
    @Test
    void anArmorClassThatASpellHasRaisedCounts() {
        AttackProfile bow = bow(BONUS, 10);
        AttackProfile blade = blade(BONUS, 6);
        Combatant hasted = hero(BESIDE, 12);
        hasted.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, null, false));

        assertThat(deeds(turn(new Combatant(actor(bow, blade).build()), hero(BESIDE, 12)))).containsExactly(BOW);
        assertThat(deeds(turn(new Combatant(actor(bow, blade).build()), hasted))).containsExactly(BLADE);
    }
}
