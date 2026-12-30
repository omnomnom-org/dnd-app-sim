package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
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
 * How the policy plays a routine with save actions in it: part by part, each the better of its attack and its save action. A
 * hit and a failed save are both expected half the time, so an attack for 20 and a save action for 20 are worth the same.
 */
class RoutineSaveActionPolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#even} hits it half the time. */
    private static final int AC = 15;
    private static final String BEAST = "beast";
    private static final TurnPolicy POLICY = HalfSaves.told(TacticalPolicy.DEFAULT);
    private static final AttackProfile CLAW = claw("Claw", 20);
    private static final AttackProfile BITE = claw("Bite", 30);
    private static final int STURDY = 1000;
    /** With it no attack roll of these tests comes up a natural 1, which would miss. */
    private static final long SEED = 11;
    private static final Cell LAIR = new Cell(10, 10);
    private static final Cell EAST = new Cell(11, 10);

    private static AttackProfile claw(String name, int damage) {
        return SureBlow.even(AC, name, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(10).build();
    }

    /** Dexterity or this much Fire damage, nothing on a success. */
    private static SaveAction action(String name, Area area, int damage, Usage usage) {
        return new SaveAction(name, Cost.ACTION, area, Ability.DEX, 15, Dice.of(0, 1, damage), DamageType.FIRE,
                List.of(), false, false, usage, List.of(), null, null);
    }

    /** One for "each enemy" in its area, as the planetar's is: it does not catch the beast itself. */
    private static SaveAction eachEnemy(String name, Area area, int damage) {
        return new SaveAction(name, Cost.ACTION, area, Ability.DEX, 15, Dice.of(0, 1, damage), DamageType.FIRE,
                List.of(), false, false, new Usage.AtWill(), List.of(), SaveAction.TargetState.ENEMY, null);
    }

    private static SaveAction breath(int damage) {
        return action("Breath", new Area.Cone(30), damage, new Usage.AtWill());
    }

    private static Slot attack(AttackProfile attack) {
        return new Slot(List.of(attack));
    }

    private static Slot attackOr(AttackProfile attack, SaveAction... actions) {
        return new Slot(List.of(attack), List.of(actions));
    }

    private static Slot use(SaveAction... actions) {
        return new Slot(List.of(), List.of(actions));
    }

    private static AttackRoutine routine(Slot... parts) {
        return new AttackRoutine(List.of(parts));
    }

    /** A creature that moves 30 ft a turn and has these routines, and the save actions given beside those in the routines. */
    private static Combatant beast(List<AttackRoutine> routines, SaveAction... others) {
        List<Slot> parts = routines.stream().flatMap(r -> r.slots().stream()).toList();
        List<SaveAction> own = new ArrayList<>(parts.stream().flatMap(s -> s.saveActions().stream()).distinct().toList());
        own.addAll(Arrays.asList(others));
        return new Combatant(CombatantSpec.builder(BEAST, "Beast", Side.ENEMY, 10, AbilityScores.allTens(), 18, STURDY).position(LAIR)
                .attacks(parts.stream().flatMap(s -> s.options().stream()).distinct().toList())
                .extraAttacks(routines.stream().mapToInt(r -> r.slots().size()).max().orElseThrow() - 1)
                .routines(routines).saveActions(own).build());
    }

    private static Combatant hero(String id, Cell at) {
        return hero(id, at, STURDY);
    }

    /** A hero that fails every save, stands still and cannot attack. */
    private static Combatant hero(String id, Cell at, int hp) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 5, AbilityScores.allTens(), AC, hp)
                .saveBonuses(Map.of(Ability.DEX, -50)).position(at).build());
    }

    private static List<CombatEvent> fight(int rounds, Combatant... all) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(40, 40), List.of(all), new LabeledRandom(SEED))
                .policyFor(c -> c.id().equals(BEAST) ? POLICY : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        for (int round = 0; round < rounds; round++) {
            e.runRound();
        }
        return log.events();
    }

    /** What the beast does, in order: each attack by its name and target, each save action in brackets with how many it catches, a Dash. */
    private static List<String> deeds(int rounds, Combatant... all) {
        return fight(rounds, all).stream().flatMap(event -> switch (event) {
            case CombatEvent.Attack a -> List.of(a.weapon() + " at " + a.target()).stream();
            case CombatEvent.AbilityUse use -> List.of("[" + use.ability() + " on " + use.targets() + "]").stream();
            case CombatEvent.Dash dash -> List.of("Dash").stream();
            default -> List.<String>of().stream();
        }).toList();
    }

    /**
     * "It can replace one attack with a use of Spellcasting to cast Scorching Ray": in the part of the routine that offers it, when
     * it is worth more than the claw. The first ray drops the enemy beside it; of the others the rest go at the one its attacks
     * would go at next, and never at one that fire does not hurt.
     */
    @Test
    void theRaysOfASpellInTheRoutineGoOnToTheNextWorthAttacking() {
        AttackProfile rays = AttackProfile.builder("Rays", AttackKind.RANGED, 50, Dice.of(0, 1, 10), DamageType.FIRE).rangeFt(60)
                .casting(new AttackProfile.Casting(SpellMark.at(2), 3)).build();
        AttackRoutine routine = routine(new Slot(List.of(CLAW, rays)));
        Combatant fireproof = new Combatant(CombatantSpec.builder("a", "a", Side.PARTY, 5, AbilityScores.allTens(), 15, 5)
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).position(new Cell(14, 10)).build());
        Combatant first = hero("b", new Cell(13, 10), 1);
        Combatant weak = hero("c", new Cell(16, 10), 15);
        Combatant sturdy = hero("d", new Cell(15, 10));

        List<CombatEvent> events = fight(1, beast(List.of(routine)), first, fireproof, sturdy, weak);

        assertThat(events).filteredOn(CombatEvent.SpellCast.class::isInstance).containsExactly(new CombatEvent.SpellCast(BEAST, "Rays", 2, 2, 30, 16, 0));
        assertThat(first.isConscious() || weak.isConscious()).isFalse();
        assertThat(fireproof.hp()).isEqualTo(5);
        assertThat(sturdy.hp()).isEqualTo(STURDY);
    }

    @Test
    void ofAnAttackAndASaveActionWorthTheSameItIsTheAttack() {
        assertThat(deeds(1, beast(List.of(routine(attack(BITE), attackOr(CLAW, breath(20))))), hero("a", EAST)))
                .containsExactly("Bite at a", "Claw at a");
        assertThat(deeds(1, beast(List.of(routine(attack(BITE), attackOr(CLAW, breath(21))))), hero("a", EAST)))
                .containsExactly("Bite at a", "[Breath on 1]");
    }

    /** The part it is stands where the stat block has it, between the attacks, and takes the place of one only. */
    @Test
    void theRestOfTheRoutineIsMadeAroundIt() {
        SaveAction onceADay = action("Breath", new Area.Cone(30), 100, new Usage.PerDay(1));
        AttackRoutine routine = routine(attack(BITE), attackOr(CLAW, onceADay), attack(BITE));
        assertThat(deeds(2, beast(List.of(routine)), hero("a", EAST)))
                .containsExactly("Bite at a", "[Breath on 1]", "Bite at a", "Bite at a", "Claw at a", "Bite at a");
    }

    // ---- an attack beside the routine ----------------------------------------------------------

    private static Combatant hasted(Combatant creature) {
        creature.applyBuff(new BuffSpec("haste", BEAST, 10, null, null, 2, true, null, false));
        return creature;
    }

    /** Haste gives "one attack only": it is the best one, and never the Breath, however much more that would do. */
    @Test
    void whatHasteGivesIsOneAttackAfterTheRoutine() {
        List<AttackRoutine> routines = List.of(routine(attack(CLAW), attackOr(BITE, breath(100)), attack(CLAW)));

        assertThat(deeds(1, beast(routines), hero("a", EAST))).containsExactly("Claw at a", "[Breath on 1]", "Claw at a");
        assertThat(deeds(1, hasted(beast(routines)), hero("a", EAST))).containsExactly("Claw at a", "[Breath on 1]", "Claw at a", "Bite at a");
    }

    /** Two Claws take the first; the third goes at whoever else is in reach, and nobody walks for it. */
    @Test
    void theAttackBesideTheRoutineGoesAtWhoeverIsLeftInReach() {
        List<AttackRoutine> routines = List.of(routine(attack(CLAW), attack(CLAW)));

        assertThat(deeds(1, hasted(beast(routines)), hero("a", EAST, 40), hero("b", new Cell(9, 10))))
                .containsExactly("Claw at a", "Claw at a", "Claw at b");
        assertThat(deeds(1, hasted(beast(routines)), hero("a", EAST, 40), hero("b", new Cell(7, 10))))
                .containsExactly("Claw at a", "Claw at a");
    }

    /** The Tail reaches 10 ft and the Fang 5: the Fang is lost, and the Tail comes once more and not twice. */
    @Test
    void anAttackOfTheRoutineThatIsLostIsNotMadeUpFor() {
        AttackProfile fang = AttackProfile.builder("Fang", AttackKind.MELEE, 50, Dice.of(0, 1, 5), DamageType.PIERCING).reachFt(5).build();
        Combatant rooted = new Combatant(beast(List.of(routine(attack(CLAW), attack(fang), attack(fang)))).spec().toBuilder().speedFt(0).build());

        assertThat(deeds(1, hasted(rooted), hero("a", new Cell(12, 10)))).containsExactly("Claw at a", "Claw at a");
    }

    /** The Longbow deals the most when it hits. Beside an enemy both of two rolls would have to, and the Bite is worth more. */
    @ParameterizedTest
    @CsvSource({"11, Bite at a", "20, Longbow at a"})
    void theAttackBesideTheRoutineIsTheBestFromWhereTheCreatureStands(int x, String last) {
        AttackProfile longbow = SureBlow.even(AC, "Longbow", AttackKind.RANGED, 40, DamageType.PIERCING).rangeFt(150).build();
        Combatant archer = beast(List.of(routine(new Slot(List.of(BITE, longbow)))));

        assertThat(deeds(1, hasted(archer), hero("a", new Cell(x, 10))).getLast()).isEqualTo(last);
    }

    @Test
    void afterADashNoAttackFollows() {
        assertThat(deeds(1, hasted(beast(List.of(routine(attack(CLAW))))), hero("a", new Cell(30, 10)))).containsExactly("Dash");
    }

    /** A creature that only ever uses save actions has nothing to make one attack with. */
    @Test
    void aCreatureWithoutAnAttackMakesNone() {
        assertThat(deeds(1, hasted(beast(List.of(routine(use(breath(10)), use(breath(10)))))), hero("a", EAST)))
                .containsExactly("[Breath on 1]", "[Breath on 1]");
    }

    // ---- which routine, and whether at all -----------------------------------------------------

    /** Alone the breath would beat the bite. With the bite before it, it is worth more still. */
    @Test
    void whatAloneBeatsTheAttacksIsUsedInTheRoutineThatHasIt() {
        assertThat(deeds(1, beast(List.of(routine(attack(BITE), use(breath(100))))), hero("a", EAST)))
                .containsExactly("Bite at a", "[Breath on 1]");
    }

    @Test
    void anotherActionThatIsWorthMoreThanTheWholeRoutineIsUsedAlone() {
        SaveAction inferno = action("Inferno", new Area.Cone(30), 131, new Usage.PerDay(1));
        AttackRoutine routine = routine(attack(BITE), use(breath(100)));
        assertThat(deeds(2, beast(List.of(routine), inferno), hero("a", EAST)))
                .containsExactly("[Inferno on 1]", "Bite at a", "[Breath on 1]");
        SaveAction ember = action("Ember", new Area.Cone(30), 130, new Usage.PerDay(1));
        assertThat(deeds(1, beast(List.of(routine), ember), hero("a", EAST))).containsExactly("Bite at a", "[Breath on 1]");
    }

    /** "The planetar makes three Radiant Sword attacks or uses Holy Burst twice": two caught are worth more than the swords, one is not. */
    @Test
    void aRoutineOfNothingElseIsChosenByWhatItCatches() {
        SaveAction burst = eachEnemy("Burst", new Area.Sphere(20, 120), 25);
        List<AttackRoutine> either = List.of(routine(attack(CLAW), attack(CLAW), attack(CLAW)), routine(use(burst), use(burst)));
        assertThat(deeds(1, beast(either), hero("a", EAST))).containsExactly("Claw at a", "Claw at a", "Claw at a");
        assertThat(deeds(1, beast(either), hero("a", EAST), hero("b", new Cell(12, 11)))).containsExactly("[Burst on 2]", "[Burst on 2]");
    }

    /** 45 ft off the claws do not reach after a walk of 30 ft, but the breath does: it walks, loses the bite and breathes. */
    @Test
    void outOfTheReachOfItsAttacksItDoesWhatOfTheRoutineReaches() {
        Cell far = new Cell(19, 10);
        AttackRoutine routine = routine(attack(BITE), attackOr(CLAW, breath(21)));
        assertThat(deeds(1, beast(List.of(routine)), hero("a", far))).containsExactly("[Breath on 1]");
        // With the breath spent there is nothing to do from there but the walk.
        SaveAction onceADay = action("Breath", new Area.Cone(30), 21, new Usage.PerDay(1));
        Combatant spent = beast(List.of(routine(attack(BITE), attackOr(CLAW, onceADay))));
        assertThat(deeds(1, spent, hero("a", new Cell(26, 10)))).as("80 ft away it Dashes, for from 50 ft even the breath is short").contains("Dash");
        assertThat(deeds(1, beast(List.of(routine(attack(BITE), attackOr(CLAW, onceADay)))), hero("a", new Cell(22, 10))))
                .as("60 ft away its move brings it within 30").containsExactly("[Breath on 1]");
    }

    /**
     * 90 ft off its walk brings the hero within the 60 ft of the glare. On its next turn there is nothing the glare could do, to a
     * hero that has become immune or because it is spent: that is no reason to stay within its range and not to Dash.
     */
    @Test
    void aPartThatWouldDoNothingDoesNotKeepItFromADash() {
        Cell far = new Cell(28, 10);
        SaveAction glare = new SaveAction("Glare", Cost.ACTION, new Area.Single(60), Ability.WIS, 15, Dice.of(0, 1, 40), DamageType.PSYCHIC,
                List.of(), false, true, new Usage.AtWill(), List.of(), null, null);
        Combatant steadfast = new Combatant(CombatantSpec.builder("a", "a", Side.PARTY, 5, AbilityScores.allTens(), AC, STURDY)
                .saveBonuses(Map.of(Ability.WIS, 50)).position(far).build());
        assertThat(deeds(2, beast(List.of(routine(attack(BITE), use(glare)))), steadfast)).containsExactly("[Glare on 1]", "Dash");
        SaveAction once = action("Gaze", new Area.Single(60), 40, new Usage.PerDay(1));
        assertThat(deeds(2, beast(List.of(routine(attack(BITE), attackOr(CLAW, once)))), hero("a", far))).containsExactly("[Gaze on 1]", "Dash");
        SaveAction again = action("Gaze", new Area.Single(60), 40, new Usage.AtWill());
        assertThat(deeds(2, beast(List.of(routine(attack(BITE), attackOr(CLAW, again)))), hero("a", far))).containsExactly("[Gaze on 1]", "[Gaze on 1]");
    }

    /** A bite reaches 10 ft and the coils 5: it goes near enough for both, and not nearer than its attacks need when the coils only take the place of one. */
    @Test
    void itClosesInForAPartThatIsNeverAnAttack() {
        SaveAction coils = action("Constrict", new Area.Single(5), 50, new Usage.AtWill());
        Cell twoCells = new Cell(12, 10);
        assertThat(deeds(1, beast(List.of(routine(attack(BITE), use(coils)))), hero("a", twoCells)))
                .containsExactly("Bite at a", "[Constrict on 1]");
        assertThat(deeds(1, beast(List.of(routine(attack(BITE), attackOr(CLAW, coils)))), hero("a", twoCells)))
                .containsExactly("Bite at a", "Claw at a");
    }

    /** A gaze that reaches 60 ft takes it no nearer than the bite, which reaches 10. */
    @Test
    void aPartThatReachesFartherThanTheAttacksBringsItNoNearer() {
        Combatant beast = beast(List.of(routine(attack(BITE), use(action("Gaze", new Area.Single(60), 40, new Usage.AtWill())))));
        assertThat(deeds(1, beast, hero("a", new Cell(16, 10)))).containsExactly("Bite at a", "[Gaze on 1]");
        assertThat(beast.position()).isEqualTo(new Cell(14, 10));
    }

    /**
     * Two heroes in reach, the one it attacks nearly down and the other fresh. The gaze is expected to do 40, but no more than what
     * is left: it is for the wounded one, and not worth the claw there, however much more it would do to the other.
     */
    @Test
    void whatCatchesOneCreatureIsForTheOneItAttacks() {
        AttackRoutine routine = routine(attack(BITE), attackOr(CLAW, action("Gaze", new Area.Single(60), 80, new Usage.AtWill())));
        Combatant dying = hurt(hero("dying", EAST), 961);
        Combatant fresh = hero("fresh", new Cell(10, 11));
        assertThat(deeds(1, beast(List.of(routine)), fresh, dying)).as("9 of 39 are left after the bite").containsExactly("Bite at dying", "Claw at dying");
        assertThat(fresh.hp()).isEqualTo(STURDY);
        Combatant wounded = hurt(hero("wounded", EAST), 900);
        assertThat(deeds(1, beast(List.of(routine)), fresh, wounded)).as("70 of 100").containsExactly("Bite at wounded", "[Gaze on 1]");
        assertThat(wounded.isConscious()).isFalse();
        assertThat(fresh.hp()).isEqualTo(STURDY);
    }

    /** The claw reaches the one it attacks and the gaze does not: that part is the claw, though the gaze would do more to the hero beside it. */
    @Test
    void whatDoesNotReachTheOneItAttacksIsUsedOnNobodyElse() {
        SaveAction gaze = action("Gaze", new Area.Single(5), 80, new Usage.AtWill());
        Combatant beside = hero("beside", new Cell(10, 11));
        Combatant farther = hurt(hero("farther", new Cell(12, 10)), 900);
        assertThat(deeds(1, beast(List.of(routine(attack(BITE), attackOr(CLAW, gaze)))), beside, farther)).containsExactly("Bite at farther", "Claw at farther");
        assertThat(beside.hp()).isEqualTo(STURDY);
    }

    /** An area goes where it does most, and so does a part that is no attack, or whose attack reaches nobody. */
    @Test
    void anythingElseIsAimedAsWellAsItCanBe() {
        Combatant[] heroes = {hero("fresh", new Cell(10, 11)), hurt(hero("dying", EAST), 961)};
        assertThat(deeds(1, beast(List.of(routine(attack(BITE), attackOr(CLAW, eachEnemy("Burst", new Area.Sphere(5, 60), 80))))), heroes[0], heroes[1]))
                .containsExactly("Bite at dying", "[Burst on 2]");
        SaveAction gaze = action("Gaze", new Area.Single(60), 80, new Usage.AtWill());
        Combatant fresh = hero("fresh", new Cell(10, 11));
        assertThat(deeds(1, beast(List.of(routine(attack(BITE), use(gaze)))), fresh, hurt(hero("dying", EAST), 961))).containsExactly("Bite at dying", "[Gaze on 1]");
        assertThat(fresh.hp()).isEqualTo(STURDY - 80);
    }

    /**
     * A blow on its way holds it two paces from the hero it goes for. The bite carries that far; its pincers do not, and would have
     * to make do with the guard beside it. The gaze in their place does not: it is for the hero, to whom it does most.
     */
    @Test
    void whatCatchesOneCreatureDoesNotMakeDoWithWhomTheAttackIsLeftWith() {
        AttackProfile pincers = SureBlow.even(AC, "Pincers", AttackKind.MELEE, 20, DamageType.SLASHING).reachFt(5).build();
        AttackProfile hook = SureBlow.even(18, "Hook", AttackKind.MELEE, 1, DamageType.SLASHING).reachFt(5)
                .onHit(Rider.of(Condition.RESTRAINED, Rider.Until.OPEN)).build();
        SaveAction gaze = action("Gaze", new Area.Single(60), 80, new Usage.AtWill());
        Combatant guard = new Combatant(hero("guard", EAST, 30).spec().toBuilder().attacks(List.of(hook)).build());
        Combatant target = hurt(hero("target", new Cell(14, 10)), 500);

        assertThat(deeds(1, beast(List.of(routine(attack(BITE), attackOr(pincers, gaze)))), guard, target)).containsExactly("Bite at target", "[Gaze on 1]");
        assertThat(target.hp()).isEqualTo(STURDY - 500 - 30 - 80);
        assertThat(guard.hp()).isEqualTo(30);
    }

    /** What a routine is chosen for is what it will do: 80 to the fresh hero is no reason for the one that goes at the other. */
    @Test
    void aRoutineIsChosenByWhatItDoesToTheOneItAttacks() {
        SaveAction gaze = action("Gaze", new Area.Single(60), 80, new Usage.AtWill());
        List<AttackRoutine> either = List.of(routine(attackOr(CLAW, gaze)), routine(attack(BITE)));
        assertThat(deeds(1, beast(either), hero("fresh", new Cell(10, 11)), hurt(hero("dying", EAST), 991))).containsExactly("Bite at dying");
        // Nor does it turn to the fresh one with the gaze alone: 40 there is no more than the routine that has the gaze is counted for.
        assertThat(deeds(1, beast(List.of(either.getFirst())), hero("fresh", new Cell(10, 11)), hurt(hero("dying", EAST), 991))).containsExactly("Claw at dying");
    }

    /** From 60 ft the claw reaches nobody: then the glare, for one who lies Prone, is for the other hero, and worth more than the burst. */
    @Test
    void outOfTheReachOfItsAttackAPartCountsForWhomeverItCatches() {
        SaveAction glare = new SaveAction("Glare", Cost.ACTION, new Area.Single(60), Ability.DEX, 15, Dice.of(0, 1, 80), DamageType.FIRE,
                List.of(), false, false, new Usage.AtWill(), List.of(), SaveAction.TargetState.PRONE, null);
        SaveAction burst = action("Burst", new Area.Sphere(5, 60), 20, new Usage.AtWill());
        Combatant lying = hero("lying", new Cell(28, 20));
        lying.addCondition(Condition.PRONE);
        assertThat(deeds(1, beast(List.of(routine(attackOr(CLAW, glare)), routine(use(burst)))), hurt(hero("dying", new Cell(28, 10)), 900), lying))
                .containsExactly("[Glare on 1]");
        assertThat(lying.hp()).isEqualTo(STURDY - 80);
    }

    private static Combatant hurt(Combatant hero, int damage) {
        hero.takeDamage(damage);
        return hero;
    }

    /**
     * The Jaws drop the wounded hero 10 ft away, and the Fang, which reaches 5 ft, is left with the frail one at hand. The Glare in
     * the Fang's place is then for that one too, though it reaches a third who has more to lose.
     */
    @Test
    void onceTheTargetHasDroppedWhatCatchesOneCreatureIsForWhomTheAttackGoesOnWith() {
        AttackProfile fang = SureBlow.even(AC, "Fang", AttackKind.MELEE, 10, DamageType.PIERCING).reachFt(5).build();
        List<AttackRoutine> routines = List.of(routine(attack(claw("Tail", 60))),
                routine(attack(claw("Jaws", 20)), attackOr(fang, action("Glare", new Area.Single(60), 80, new Usage.AtWill()))));
        Combatant frail = hero("frail", new Cell(10, 11), 12);
        Combatant sturdy = hero("sturdy", new Cell(10, 18));

        assertThat(deeds(1, beast(routines), hurt(hero("wounded", new Cell(12, 10)), STURDY - 5), frail, sturdy))
                .containsExactly("Jaws at wounded", "[Glare on 1]");
        assertThat(List.of(frail.isConscious(), sturdy.hp() == STURDY)).containsExactly(false, true);
    }

    /**
     * The same when the Jaws turn the wounded hero to stone and leave it a Hit Point: it is out of the fight, though not at 0, so the
     * Fang does not fall short of it but goes on with the frail one, and the Glare with it.
     */
    @Test
    void whomTheRoutineHasTurnedToStoneItGoesOnFrom() {
        AttackProfile jaws = SureBlow.even(AC, "Jaws", AttackKind.MELEE, 4, DamageType.PIERCING).reachFt(20)
                .onHit(Rider.of(Condition.PETRIFIED, Rider.Until.OPEN)).build();
        AttackProfile fang = SureBlow.even(AC, "Fang", AttackKind.MELEE, 10, DamageType.PIERCING).reachFt(5).build();
        List<AttackRoutine> routines = List.of(routine(attack(claw("Tail", 60))),
                routine(attack(jaws), attackOr(fang, action("Glare", new Area.Single(60), 80, new Usage.AtWill()))));
        Combatant stone = hurt(hero("wounded", new Cell(12, 10)), STURDY - 5);
        Combatant frail = hero("frail", new Cell(10, 11), 12);
        Combatant sturdy = hero("sturdy", new Cell(10, 18));

        assertThat(deeds(1, beast(routines), stone, frail, sturdy)).containsExactly("Jaws at wounded", "[Glare on 1]");
        assertThat(List.of(stone.isConscious(), stone.isInTheFight(), frail.isConscious(), sturdy.hp() == STURDY)).containsExactly(true, false, false, true);
    }

    /** An attack that would reach the one of stone goes on as well: nobody strikes at whom it has turned to stone. */
    @Test
    void anAttackThatReachesTheOneOfStoneIsNotMadeAtIt() {
        AttackProfile jaws = SureBlow.even(AC, "Jaws", AttackKind.MELEE, 4, DamageType.PIERCING).reachFt(20)
                .onHit(Rider.of(Condition.PETRIFIED, Rider.Until.OPEN)).build();
        AttackProfile fang = SureBlow.even(AC, "Fang", AttackKind.MELEE, 10, DamageType.PIERCING).reachFt(20).build();
        Combatant stone = hurt(hero("wounded", new Cell(12, 10)), STURDY - 5);

        assertThat(deeds(1, beast(List.of(routine(attack(jaws), attack(fang)))), stone, hero("sturdy", new Cell(10, 12))))
                .containsExactly("Jaws at wounded", "Fang at sturdy");
        assertThat(stone.isConscious()).isTrue();
    }

    /** The bite drops the first hero: the save action goes at the other, and so does the last claw. */
    @Test
    void eachPartIsWeighedAgainstWhoeverStillStands() {
        Combatant beast = beast(List.of(routine(attack(BITE), use(action("Gaze", new Area.Single(60), 40, new Usage.AtWill())), attack(CLAW))));
        assertThat(deeds(1, beast, hero("a", EAST, 5), hero("b", new Cell(10, 11))))
                .containsExactly("Bite at a", "[Gaze on 1]", "Claw at b");

        // An action that may take the place of the claw is for the one the claw would now go at.
        Combatant other = hero("b", new Cell(10, 11));
        SaveAction gaze = action("Gaze", new Area.Single(60), 80, new Usage.AtWill());
        assertThat(deeds(1, beast(List.of(routine(attack(BITE), attackOr(CLAW, gaze)))), hero("a", EAST, 5), other)).containsExactly("Bite at a", "[Gaze on 1]");
        assertThat(other.hp()).isEqualTo(STURDY - 80);
    }

    /** What it might do with a save action is not in how dangerous others take a creature to be. */
    @Test
    void theThreatOfACreatureIsThatOfItsAttacks() {
        assertThat(TacticalPolicy.threatOf(beast(List.of(routine(attack(BITE), attackOr(CLAW, breath(200))))))).isEqualTo(50);
    }
}
