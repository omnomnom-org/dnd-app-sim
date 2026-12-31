package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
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
 * What the spells of a stat block are worth to the policy beside the attacks of the dragon that casts them. An attack is expected to
 * hit half the time ({@link SureBlow}) and a save to fail half the time, so the yardstick is a claw: it is worth half its damage, and
 * the dragon casts when the spell is worth strictly more.
 */
class SpellWorthPolicyTest {

    private static final int AC = 15;
    private static final int STURDY = 1000;
    private static final int FAILS = -50;
    private static final String DRAGON = "dragon";
    private static final String HERO = "hero";
    private static final String SPELL = "Spell";
    private static final Grid FIELD = Grid.open(40, 40);
    private static final Cell LAIR = new Cell(20, 20);
    /** 10 ft from the lair: in the claw's reach, and not at the dragon's elbow. */
    private static final Cell NEAR = new Cell(22, 20);

    private static Dice flat(int amount) {
        return Dice.of(0, 1, amount);
    }

    private static AttackProfile claw(int damage) {
        return SureBlow.even(AC, "Claw", AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(10).build();
    }

    private static CombatantSpec.Builder hero(String id, Cell at) {
        return CombatantSpec.builder(id, id, Side.PARTY, 5, AbilityScores.allTens(), AC, STURDY).position(at)
                .saveBonuses(Map.of(Ability.WIS, FAILS));
    }

    /** A hero whose axe deals 50 six times in ten: its turn is worth 30. */
    private static CombatantSpec.Builder threatening(String id, Cell at) {
        return hero(id, at).attacks(List.of(SureBlow.usual(AC, "Axe", AttackKind.MELEE, 50, DamageType.SLASHING).build()));
    }

    /** What the dragon does first in each of these rounds, in which nobody else does anything. */
    private static List<String> deeds(int rounds, Grid ground, CombatantSpec.Builder dragon, CombatantSpec.Builder... heroes) {
        Combatant beast = new Combatant(dragon.build());
        List<Combatant> all = new ArrayList<>(List.of(beast));
        for (CombatantSpec.Builder hero : heroes) {
            all.add(new Combatant(hero.build()));
        }
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(ground, all, new LabeledRandom(5))
                .policyFor(c -> c == beast ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).sink(log).build();
        List<String> deeds = new ArrayList<>();
        for (int i = 0; i < rounds; i++) {
            int before = log.events().size();
            fight.runRound();
            deeds.add(log.events().stream().skip(before).map(SpellWorthPolicyTest::deed).filter(deed -> !deed.isEmpty()).findFirst().orElse("nothing"));
        }
        return deeds;
    }

    private static String deed(CombatEvent event) {
        return switch (event) {
            case CombatEvent.Attack attack -> attack.weapon();
            case CombatEvent.SpellCast cast -> cast.spell();
            case CombatEvent.AbilityUse use -> use.ability();
            default -> "";
        };
    }

    private static CombatantSpec.Builder dragon(int claw) {
        return CombatantSpec.builder(DRAGON, DRAGON, Side.ENEMY, 10, AbilityScores.of(20, 30, 18, 10, 12, 14), 18, STURDY)
                .position(LAIR).attacks(List.of(claw(claw)));
    }

    // ---- a spell with an attack roll ---------------------------------------------------------------

    private static AttackProfile arrow(int damage, AttackProfile.Casting casting) {
        return SureBlow.even(AC, SPELL, AttackKind.RANGED, damage, DamageType.ACID).rangeFt(60).casting(casting).build();
    }

    private static ExtraDamage acid(int amount) {
        return new ExtraDamage(flat(amount), DamageType.ACID);
    }

    /** Whether a dragon with a claw for this much damage makes the one attack of its routine with the spell. */
    private static boolean shoots(int claw, AttackProfile spell, CombatantSpec.Builder hero) {
        CombatantSpec.Builder dragon = dragon(claw)
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(claw(claw), spell))))));
        return deeds(1, FIELD, dragon, hero).equals(List.of(SPELL));
    }

    /**
     * Half the time it hits for 20 and does 12 more later: 16. The other half it does half of the 20: 5. A claw for 42 is worth
     * the same, and the first of equals is made.
     */
    @Test
    void aHalfOnAMissCountsAndSoDoesWhatComesLater() {
        AttackProfile spell = arrow(20, new AttackProfile.Casting(SpellMark.at(2).hurtingLater(acid(12)), 1, true, null));
        assertThat(shoots(41, spell, hero(HERO, NEAR))).isTrue();
        assertThat(shoots(42, spell, hero(HERO, NEAR))).isFalse();

        AttackProfile over = arrow(20, new AttackProfile.Casting(SpellMark.at(2), 1));
        assertThat(shoots(19, over, hero(HERO, NEAR))).isTrue();
        assertThat(shoots(20, over, hero(HERO, NEAR))).isFalse();
    }

    @Test
    void nothingOfItCountsAgainstWhomItCannotHurt() {
        AttackProfile spell = arrow(20, new AttackProfile.Casting(SpellMark.at(2).hurtingLater(acid(12)), 1, true, null));
        assertThat(shoots(1, spell, hero(HERO, NEAR).damageResponses(Map.of(DamageType.ACID, DamageResponse.IMMUNE)))).isFalse();

        // The later damage is of a type of its own.
        AttackProfile burning = arrow(20,
                new AttackProfile.Casting(SpellMark.at(2).hurtingLater(new ExtraDamage(flat(12), DamageType.FIRE)), 1, true, null));
        CombatantSpec.Builder fireproof = hero(HERO, NEAR).damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE));
        assertThat(shoots(29, burning, fireproof)).isTrue();
        assertThat(shoots(30, burning, fireproof)).isFalse();
    }

    /** Hit or miss, the target saves against 24: 12, on top of the 10 that the attack is worth. */
    @Test
    void whatItBurstsIntoCountsForTheTarget() {
        SaveAction burst = new SaveAction(SPELL, Cost.ACTION, new Area.Sphere(5, 60), Ability.DEX, 15, flat(24), DamageType.COLD, List.of(),
                false, false, new Usage.AtWill(), List.of(), null, SpellMark.at(2));
        AttackProfile spell = arrow(20, new AttackProfile.Casting(SpellMark.at(2), 1, false, burst));
        assertThat(shoots(43, spell, hero(HERO, NEAR))).isTrue();
        assertThat(shoots(44, spell, hero(HERO, NEAR))).isFalse();
    }

    // ---- a spell that is saved against -------------------------------------------------------------

    private static SaveAction spell(Area area, Dice damage, boolean half, SpellMark mark, Rider... onFail) {
        return new SaveAction(SPELL, Cost.ACTION, area, Ability.WIS, 15, damage, damage == null ? null : DamageType.ACID, List.of(),
                half, false, new Usage.AtWill(), List.of(onFail), null, mark);
    }

    /** Three quarters of the 20 that a success halves, and half of the 12 that only a failure brings later: 21. */
    @Test
    void laterDamageCountsForWhoeverFails() {
        SaveAction cone = spell(new Area.Cone(60), flat(20), true, SpellMark.at(4).hurtingLater(acid(12)));
        assertThat(deeds(1, FIELD, dragon(41).saveActions(List.of(cone)), hero(HERO, NEAR))).containsExactly(SPELL);
        assertThat(deeds(1, FIELD, dragon(42).saveActions(List.of(cone)), hero(HERO, NEAR))).containsExactly("Claw");
        CombatantSpec.Builder proof = hero(HERO, NEAR).damageResponses(Map.of(DamageType.ACID, DamageResponse.IMMUNE));
        assertThat(deeds(1, FIELD, dragon(1).saveActions(List.of(cone)), proof)).containsExactly("Claw");
    }

    /** With 25 Hit Points left it cannot lose more, now and later together. */
    @Test
    void nowAndLaterTogetherAreNoMoreThanACreatureHasLeft() {
        SaveAction one = spell(new Area.Single(60), flat(30), true, SpellMark.at(4).hurtingLater(acid(30)));
        CombatantSpec.Builder hurt = CombatantSpec.builder(HERO, HERO, Side.PARTY, 5, AbilityScores.allTens(), AC, 25).position(NEAR);
        assertThat(deeds(1, FIELD, dragon(49).saveActions(List.of(one)), hurt)).containsExactly(SPELL);
        assertThat(deeds(1, FIELD, dragon(50).saveActions(List.of(one)), hurt)).containsExactly("Claw");
    }

    private static SaveAction held(Condition condition) {
        return spell(new Area.Single(60), null, false, SpellMark.heldAt(5), Rider.of(condition, Rider.Until.MINUTE));
    }

    /** Two turns of the hero are 60, and half the time the spell takes them. While it holds, the dragon does not cast it at the other. */
    @Test
    void aCreatureThatConcentratesCastsNoSecondSpellThatNeedsIt() {
        assertThat(deeds(3, FIELD, dragon(59).saveActions(List.of(held(Condition.PARALYZED))),
                threatening(HERO, NEAR), threatening("other", new Cell(20, 22)))).containsExactly(SPELL, "Claw", "Claw");
        // One that it does not concentrate on it casts at the other as well.
        SaveAction free = spell(new Area.Single(60), null, false, SpellMark.at(5), Rider.of(Condition.PARALYZED, Rider.Until.MINUTE));
        assertThat(deeds(3, FIELD, dragon(59).saveActions(List.of(free)),
                threatening(HERO, NEAR), threatening("other", new Cell(20, 22)))).containsExactly(SPELL, SPELL, "Claw");
    }

    /** The same of a spell in the place of one attack of its routine. */
    @Test
    void norInThePlaceOfAnAttack() {
        SaveAction hold = held(Condition.PARALYZED);
        CombatantSpec.Builder dragon = dragon(40).saveActions(List.of(hold))
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(claw(40)), List.of(hold))))));
        assertThat(deeds(2, FIELD, dragon, threatening(HERO, NEAR), threatening("other", new Cell(20, 22)))).containsExactly(SPELL, "Claw");
    }

    /** A spell for two creatures goes at those it does something to; the second aim is not spent on one that it would do nothing to. */
    @Test
    void aSpellForSeveralIsAimedAtWhomItIsWorthSomethingAgainst() {
        SaveAction forTwo = spell(new Area.Single(60, 2), null, false, SpellMark.at(5), Rider.of(Condition.PARALYZED, Rider.Until.MINUTE));
        Combatant dragon = new Combatant(dragon(1).saveActions(List.of(forTwo)).build());
        Combatant held = new Combatant(threatening("held", new Cell(20, 22)).build());
        held.addCondition(Condition.PARALYZED);
        Combatant free = new Combatant(threatening(HERO, NEAR).build());
        EventLog log = new EventLog();
        Encounter.builder(FIELD, List.of(dragon, held, free), new LabeledRandom(5))
                .policyFor(c -> c == dragon ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).sink(log).build().runRound();
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1).allMatch(cast -> cast.targets() == 1);
        assertThat(free.hasCondition(Condition.PARALYZED)).isTrue();
    }

    // ---- hiding ------------------------------------------------------------------------------------

    private static final SelfSpell HIDING = new SelfSpell(SPELL, SpellMark.heldAt(2), new Rider(
            Set.of(Condition.INVISIBLE), Rider.Until.OPEN, null, Limits.NONE.endingOn(Limits.EndedBy.OWN_DEED), null, true));

    /** The axe hits two fifths of 0.6 less often: 12 of its 50. When it is hidden already, the dragon claws, which ends that. */
    @Test
    void aSpellOnItselfIsWorthWhatItSparesAndIsNotCastTwice() {
        assertThat(deeds(3, FIELD, dragon(23).selfSpells(List.of(HIDING)), threatening(HERO, NEAR))).containsExactly(SPELL, "Claw", SPELL);
        assertThat(deeds(3, FIELD, dragon(24).selfSpells(List.of(HIDING)), threatening(HERO, NEAR))).containsOnly("Claw");
    }

    private static SelfSpell withoutConcentration(Condition condition) {
        return new SelfSpell(SPELL, SpellMark.at(2), new Rider(
                Set.of(condition), Rider.Until.OPEN, null, Limits.NONE.endingOn(Limits.EndedBy.OWN_DEED), null, true));
    }

    /** It is not cast twice either; and a creature that concentrates on another spell, whose hero it holds, can hide from the other so. */
    @Test
    void oneThatAsksForNoConcentrationGoesBesideAnother() {
        CombatantSpec.Builder hides = dragon(1).selfSpells(List.of(withoutConcentration(Condition.INVISIBLE)));

        assertThat(deeds(3, FIELD, hides, threatening(HERO, NEAR))).containsExactly(SPELL, "Claw", SPELL);
        assertThat(deeds(2, FIELD, hides.saveActions(List.of(held(Condition.PARALYZED))), threatening(HERO, NEAR), threatening("other", new Cell(20, 22))))
                .containsExactly(SPELL, SPELL);
    }

    /** What it does to its caster otherwise is not weighed. */
    @Test
    void aSpellThatHidesNobodyIsNotCast() {
        assertThat(deeds(1, FIELD, dragon(1).selfSpells(List.of(withoutConcentration(Condition.DEAFENED))), threatening(HERO, NEAR))).containsExactly("Claw");
    }

    /** It has to be worth more than a breath too, and is not when there is nobody to hide from. */
    @Test
    void whateverElseTheActionCouldDoCounts() {
        SaveAction breath = new SaveAction("Breath", Cost.ACTION, new Area.Cone(30), Ability.WIS, 15, flat(24), DamageType.ACID, List.of(),
                false, false, new Usage.AtWill(), List.of(), null, null);
        assertThat(deeds(1, FIELD, dragon(1).selfSpells(List.of(HIDING)).saveActions(List.of(breath)), threatening(HERO, NEAR)))
                .containsExactly("Breath");
        assertThat(deeds(1, FIELD, dragon(1).selfSpells(List.of(HIDING)), hero(HERO, NEAR))).containsExactly("Claw");
    }

    /** Its movement is still there, and it comes near for its next turn. */
    @Test
    void aCreatureThatHidesClosesIn() {
        Combatant dragon = new Combatant(dragon(1).selfSpells(List.of(HIDING)).build());
        Combatant hero = new Combatant(threatening(HERO, new Cell(27, 20)).build());
        Encounter.builder(FIELD, List.of(dragon, hero), new LabeledRandom(5))
                .policyFor(c -> c == dragon ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).build().runRound();
        assertThat(dragon.hasCondition(Condition.INVISIBLE)).isTrue();
        assertThat(dragon.position()).isEqualTo(new Cell(25, 20));
    }

    // ---- running and groveling ---------------------------------------------------------------------

    private static SaveAction compelling(Limits.Compulsion compulsion, Rider.Until until, Condition... conditions) {
        return spell(new Area.Single(60), null, false, SpellMark.at(3),
                new Rider(Set.of(conditions), until, null, Limits.NONE.compelling(compulsion), null, false));
    }

    /**
     * A hero that runs from the dragon loses two turns, 60, half the time. One that has nowhere to run keeps them, and is only
     * Frightened: two fifths.
     */
    @ParameterizedTest
    @CsvSource({"true, 60", "false, 24"})
    void fearIsWorthTheTurnsOfAHeroThatHasSomewhereToRun(boolean room, int clawWorthTheSame) {
        // A passage one cell wide: the hero stands 10 ft from the dragon, with the end of it at its back or far behind it.
        Grid passage = Grid.open(room ? 20 : 3, 1);
        SaveAction fear = compelling(Limits.Compulsion.FLIGHT, Rider.Until.MINUTE, Condition.FRIGHTENED);
        for (int claw : new int[] {clawWorthTheSame - 1, clawWorthTheSame}) {
            assertThat(deeds(1, passage, dragon(claw).position(new Cell(0, 0)).saveActions(List.of(fear)), threatening(HERO, new Cell(2, 0))))
                    .containsExactly(claw < clawWorthTheSame ? SPELL : "Claw");
        }
    }

    @Test
    void aHeroThatIsHeldWhereItStandsRunsNowhere() {
        SaveAction fear = compelling(Limits.Compulsion.FLIGHT, Rider.Until.MINUTE, Condition.FRIGHTENED);
        assertThat(deeds(1, FIELD, dragon(24).saveActions(List.of(fear)), threatening(HERO, NEAR).speedFt(0))).containsExactly("Claw");
        assertThat(deeds(1, FIELD, dragon(23).saveActions(List.of(fear)), threatening(HERO, NEAR).speedFt(0))).containsExactly(SPELL);
    }

    /** Groveling is one turn, all of it. */
    @Test
    void commandIsWorthOneTurn() {
        SaveAction command = compelling(Limits.Compulsion.GROVEL, Rider.Until.END_OF_TARGET_TURN);
        assertThat(deeds(1, FIELD, dragon(29).saveActions(List.of(command)), threatening(HERO, NEAR))).containsExactly(SPELL);
        assertThat(deeds(1, FIELD, dragon(30).saveActions(List.of(command)), threatening(HERO, NEAR))).containsExactly("Claw");
    }

    /** On its own turn everybody else has a turn before the dragon's next. */
    @ParameterizedTest
    @EnumSource(value = Rider.Until.class, names = {"START_OF_SOURCE_TURN", "END_OF_SOURCE_TURN"})
    void whatLastsUntilTheDragonsNextTurnTakesOneTurnOfEverybody(Rider.Until until) {
        SaveAction gaze = spell(new Area.Single(60), null, false, SpellMark.at(3), Rider.of(Condition.STUNNED, until));
        for (int dexterity : new int[] {1, 100}) { // the hero comes after the dragon, or before it
            CombatantSpec.Builder hero = CombatantSpec.builder(HERO, HERO, Side.PARTY, 5, AbilityScores.of(10, dexterity, 10, 10, 10, 10), AC, STURDY)
                    .position(NEAR).attacks(List.of(SureBlow.usual(AC, "Axe", AttackKind.MELEE, 50, DamageType.SLASHING).build()));
            assertThat(deeds(1, FIELD, dragon(29).saveActions(List.of(gaze)), hero)).as("Dexterity %s", dexterity).containsExactly(SPELL);
            assertThat(deeds(1, FIELD, dragon(30).saveActions(List.of(gaze)), hero)).as("Dexterity %s", dexterity).containsExactly("Claw");
        }
    }
}
