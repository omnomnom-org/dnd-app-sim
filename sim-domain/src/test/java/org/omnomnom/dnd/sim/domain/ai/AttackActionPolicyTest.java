package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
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
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.MartialArtsFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** How the policy makes its attacks: whether it takes aim first, and where the attacks go when their target has dropped. */
class AttackActionPolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#usual} hits it six times in ten. */
    private static final int AC = 12;
    private static final long SEED = 11;
    private static final Grid FIELD = Grid.open(40, 12);
    private static final String ACTOR = "actor";
    private static final String NEAR = "near";
    private static final String FAR = "far";
    private static final String AIM = "Steady Aim";

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    /** A melee attack at +20 with this reach that deals exactly {@code damage}. */
    private static AttackProfile melee(String name, int reachFt, int damage) {
        return SureBlow.usual(AC, name, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(reachFt).build();
    }

    /** A shortbow: 80 ft, and 320 at long range. */
    private static AttackProfile bow(int damage) {
        return SureBlow.usual(AC, "Bow", AttackKind.RANGED, damage, DamageType.PIERCING)
                .rangeFt(80).rangeLongFt(320).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, hp).position(at);
    }

    /** An opponent of these Hit Points whose one attack deals {@code damage}; the more, the rather it is attacked. */
    private static Combatant foe(String id, Cell at, int hp, int damage) {
        return new Combatant(spec(id, Side.ENEMY, at, hp).attacks(List.of(melee("Club", 5, damage))).build());
    }

    /** The creature under a Hypnotic Pattern: any damage would free it. */
    private static Combatant asleep(Combatant c) {
        c.applyEffect(EffectSpec.of("somebody", "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).endingOnDamage()).heldBy("somebody"));
        return c;
    }

    private static Combatant rogue(Cell at, AttackProfile weapon) {
        return new Combatant(spec(ACTOR, Side.PARTY, at, 60).attacks(List.of(weapon)).features(List.of(SteadyAimFeature::new)).build());
    }

    /** One round in which {@code actor} is played by the policy and everybody else stands still. */
    private static EventLog turn(Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(FIELD, all, new LabeledRandom(SEED))
                .policyFor(c -> c == actor ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    /** Whom the actor attacked with its action, in order. */
    private static List<String> attacked(EventLog log) {
        return log.of(CombatEvent.Attack.class).stream().filter(a -> a.attacker().equals(ACTOR)).map(CombatEvent.Attack::target).toList();
    }

    private static List<String> abilities(EventLog log) {
        return log.of(CombatEvent.AbilityUse.class).stream().map(CombatEvent.AbilityUse::ability).toList();
    }

    private static List<CombatEvent.Move> moves(EventLog log) {
        return log.of(CombatEvent.Move.class).stream().filter(m -> m.id().equals(ACTOR)).toList();
    }

    // ---- Steady Aim --------------------------------------------------------------------------------

    /** It would rather attack the dangerous one 20 ft away, and could walk there; it stays and aims at the one beside it. */
    @Test
    void aRogueThatCanAttackFromWhereItStandsStaysAndAims() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));

        EventLog log = turn(rogue, foe(NEAR, at(6, 5), 100, 1), foe(FAR, at(9, 5), 100, 30));

        assertThat(abilities(log)).containsExactly(AIM);
        assertThat(attacked(log)).containsExactly(NEAR);
        assertThat(moves(log)).isEmpty();
    }

    /** Of two it can attack from where it stands it aims at the one it would rather attack. */
    @Test
    void ofThoseInReachItAimsAtTheBest() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));

        EventLog log = turn(rogue, foe(NEAR, at(6, 5), 100, 1), foe("dangerous", at(4, 5), 100, 30));

        assertThat(abilities(log)).containsExactly(AIM);
        assertThat(attacked(log)).containsExactly("dangerous");
    }

    @Test
    void aRogueWithNobodyInReachWalksAndAttacksWithoutAiming() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));

        EventLog log = turn(rogue, foe(FAR, at(9, 5), 100, 30));

        assertThat(abilities(log)).isEmpty();
        assertThat(attacked(log)).containsExactly(FAR);
        assertThat(moves(log)).hasSize(1);
    }

    /** 100 ft is past the bow's 80 and within its 320: it can attack from where it stands. */
    @ParameterizedTest
    @CsvSource({"30", "100"})
    void anArcherInRangeAims(int distanceFt) {
        Combatant rogue = rogue(at(5, 5), bow(4));

        EventLog log = turn(rogue, foe(FAR, at(5 + distanceFt / 5, 5), 100, 30));

        assertThat(abilities(log)).containsExactly(AIM);
        assertThat(attacked(log)).containsExactly(FAR);
        assertThat(moves(log)).isEmpty();
    }

    /** The sleeper beside it is not worth waking while somebody else is up: it does not aim at it, and walks. */
    @Test
    void itDoesNotAimAtACreatureItWouldNotAttack() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));
        Combatant asleep = asleep(foe(NEAR, at(6, 5), 100, 1));

        EventLog log = turn(rogue, asleep, foe(FAR, at(9, 5), 100, 1));

        assertThat(abilities(log)).isEmpty();
        assertThat(attacked(log)).containsExactly(FAR);
        assertThat(asleep.heldUntilDamaged()).isTrue();
    }

    /** Under the dretch's Fetid Cloud it has its action or its Bonus Action, not both: it attacks, and does not aim. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aRogueWithOneOfTheTwoAttacksWithoutAiming(boolean oneOfTheTwo) {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));
        if (oneOfTheTwo) {
            rogue.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        }

        EventLog log = turn(rogue, foe(NEAR, at(6, 5), 100, 1));

        assertThat(abilities(log)).isEqualTo(oneOfTheTwo ? List.of() : List.of(AIM));
        assertThat(attacked(log)).containsExactly(NEAR);
    }

    /** Its action goes to a cantrip that is worth more than its dagger: there is no attack of the weapon to aim. */
    @Test
    void aCreatureWhoseActionGoesToASpellDoesNotAim() {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA, List.of(), List.of(SpellCatalog.FIRE_BOLT), List.of(), false);
        Combatant trickster = new Combatant(spec(ACTOR, Side.PARTY, at(5, 5), 60).attacks(List.of(melee("Dagger", 5, 1)))
                .spellcasting(casting).features(List.of(SteadyAimFeature::new)).build());

        EventLog log = turn(trickster, foe(NEAR, at(6, 5), 100, 5));

        assertThat(abilities(log)).isEmpty();
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
    }

    /** Prone beside its enemy it stands up, which is no step, and aims. */
    @Test
    void aRogueThatStoodUpAims() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 4));
        rogue.addCondition(Condition.PRONE);

        EventLog log = turn(rogue, foe(NEAR, at(6, 5), 100, 1));

        assertThat(rogue.hasCondition(Condition.PRONE)).isFalse();
        assertThat(abilities(log)).containsExactly(AIM);
        assertThat(attacked(log)).containsExactly(NEAR);
    }

    // ---- the rest of the attacks -------------------------------------------------------------------

    private static final int SPEED = 30;

    private static CombatantSpec.Builder fighter(int extraAttacks) {
        return spec(ACTOR, Side.PARTY, at(5, 5), 60).attacks(List.of(melee("Sword", 5, 10))).extraAttacks(extraAttacks).speedFt(SPEED);
    }

    private static Combatant fallen(String id, Cell at) {
        Combatant c = foe(id, at, 5, 30);
        c.takeDamage(5);
        return c;
    }

    /** The first blow drops the goblin; the second goes to the one beside it, without a step. */
    @Test
    void theSecondAttackGoesToTheNextEnemyInReachWhenTheFirstDropsItsTarget() {
        Combatant first = foe(NEAR, at(6, 5), 10, 30);
        Combatant second = foe("second", at(6, 6), 100, 5);

        EventLog log = turn(new Combatant(fighter(1).build()), first, second);

        assertThat(attacked(log)).containsExactly(NEAR, "second");
        assertThat(first.isConscious()).isFalse();
        assertThat(second.hp()).isEqualTo(90);
        assertThat(moves(log)).isEmpty();
    }

    /** 15 ft off it walks between the two attacks; 40 ft off, past its Speed, the second is lost and it stays. */
    @ParameterizedTest
    @CsvSource({"9, true", "14, false"})
    void itWalksToTheNextEnemyOnlyIfThatOneCanBeReached(int x, boolean reached) {
        Combatant next = foe(FAR, at(x, 5), 100, 5);
        Combatant fighter = new Combatant(fighter(1).build());

        EventLog log = turn(fighter, foe(NEAR, at(6, 5), 10, 30), next);

        assertThat(attacked(log)).isEqualTo(reached ? List.of(NEAR, FAR) : List.of(NEAR));
        assertThat(moves(log)).hasSize(reached ? 1 : 0);
    }

    /** The movement it spent to get to the first is gone: with 10 ft left, one 15 ft further on is not reached. */
    @Test
    void itWalksWithTheMovementItHasLeft() {
        EventLog log = turn(new Combatant(fighter(1).build()), foe(NEAR, at(10, 5), 10, 30), foe(FAR, at(14, 5), 100, 5));

        assertThat(attacked(log)).containsExactly(NEAR);
        assertThat(moves(log)).hasSize(1);
    }

    /** Of the three in reach that are left, the most dangerous of those that are up; the first of the two that are equal. */
    @Test
    void theNextTargetIsTheBestScoredThatStands() {
        EventLog log = turn(new Combatant(fighter(1).build()), foe(NEAR, at(6, 5), 10, 30), foe("harmless", at(6, 6), 100, 1),
                foe("dangerous", at(6, 4), 100, 12), foe("as dangerous", at(4, 5), 100, 12), fallen("down", at(4, 4)));

        assertThat(attacked(log)).containsExactly(NEAR, "dangerous");
    }

    /** Three attacks, three goblins; and an ally in reach that nobody strikes. */
    @Test
    void everyAttackThatIsLeftFindsATargetOfItsOwn() {
        Combatant ally = new Combatant(spec("ally", Side.PARTY, at(4, 5), 40).build());

        EventLog log = turn(new Combatant(fighter(2).build()), foe("one", at(6, 5), 10, 30), foe("two", at(6, 6), 10, 20),
                foe("three", at(6, 4), 10, 10), ally);

        assertThat(attacked(log)).containsExactly("one", "two", "three");
        assertThat(ally.hp()).isEqualTo(40);
    }

    /** A swordsman leaves the sleeper beside it alone while somebody is up, and has to wake it when nobody else is left. */
    @ParameterizedTest
    @CsvSource({"true", "false"})
    void theNextAttackWakesASleeperOnlyWhenNobodyElseIsUp(boolean oneIsUp) {
        Combatant asleep = asleep(foe("asleep", at(6, 6), 100, 5));
        Combatant first = foe(NEAR, at(6, 5), 10, 30);
        Combatant outOfReach = foe(FAR, at(25, 5), 100, 5);

        EventLog log = oneIsUp ? turn(new Combatant(fighter(1).build()), first, asleep, outOfReach)
                : turn(new Combatant(fighter(1).build()), first, asleep);

        assertThat(attacked(log)).isEqualTo(oneIsUp ? List.of(NEAR) : List.of(NEAR, "asleep"));
        assertThat(asleep.heldUntilDamaged()).isEqualTo(oneIsUp);
    }

    /** The one attack of Haste and the strikes of a Flurry are attacks like the others: they go on to the next. */
    @ParameterizedTest
    @CsvSource({"1, false, 2", "2, false, 3", "1, true, 3"})
    void theAttacksThatHasteAndMartialArtsGiveFollowTheSameRule(int strikes, boolean hasted, int attacks) {
        Combatant monk = new Combatant(fighter(0).features(List.of(() -> new MartialArtsFeature(strikes)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.FOCUS, 5))).build());
        if (hasted) {
            monk.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, null, false));
        }

        EventLog log = turn(monk, foe(NEAR, at(6, 5), 10, 30), foe("next", at(6, 6), 500, 5));

        assertThat(attacked(log)).hasSize(attacks).startsWith(NEAR, "next").containsOnlyOnce(NEAR);
    }

    /** An archer's next target is any within its long range: it does not walk for the other. */
    @Test
    void anArcherShootsTheNextWithoutWalking() {
        Combatant archer = new Combatant(fighter(1).attacks(List.of(bow(10))).build());

        EventLog log = turn(archer, foe(NEAR, at(15, 5), 10, 30), foe(FAR, at(30, 5), 100, 5));

        assertThat(attacked(log)).containsExactly(NEAR, FAR);
        assertThat(moves(log)).isEmpty();
    }

    /** Aimed and hasted: the aim holds it where it stands, so the attack that is left goes to nobody out of reach. */
    @Test
    void aRogueThatAimedDoesNotWalkForTheAttackThatIsLeft() {
        Combatant rogue = rogue(at(5, 5), melee("Rapier", 5, 10));
        rogue.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, null, false));

        EventLog log = turn(rogue, foe(NEAR, at(6, 5), 10, 5), foe(FAR, at(9, 5), 100, 5));

        assertThat(abilities(log)).containsExactly(AIM);
        assertThat(attacked(log)).containsExactly(NEAR);
        assertThat(moves(log)).isEmpty();
    }

    // ---- a stat block's routine --------------------------------------------------------------------

    private static final AttackProfile BITE = melee("Bite", 10, 15);
    private static final AttackProfile CLAW = melee("Claw", 5, 8);

    private static AttackRoutine routine(AttackProfile... attacks) {
        return new AttackRoutine(List.of(attacks).stream().map(a -> new AttackRoutine.Slot(List.of(a))).toList());
    }

    private static Combatant monster(AttackRoutine routine) {
        List<AttackProfile> attacks = routine.slots().stream().flatMap(s -> s.options().stream()).distinct().toList();
        return new Combatant(spec(ACTOR, Side.ENEMY, at(5, 5), 100).attacks(attacks).extraAttacks(routine.slots().size() - 1)
                .routines(List.of(routine)).build());
    }

    private static Combatant hero(String id, Cell at, int hp, int damage) {
        return new Combatant(spec(id, Side.PARTY, at, hp).attacks(List.of(melee("Sword", 5, damage))).build());
    }

    private static List<String> weapons(EventLog log) {
        return log.of(CombatEvent.Attack.class).stream().map(CombatEvent.Attack::weapon).toList();
    }

    /** The bite drops the hero, and both claws go to the one beside it, each with the profile of its own. */
    @Test
    void whatIsLeftOfARoutineGoesToTheNextHero() {
        EventLog log = turn(monster(routine(BITE, CLAW, CLAW)), hero(NEAR, at(6, 5), 15, 30), hero("next", at(6, 6), 100, 5));

        assertThat(attacked(log)).containsExactly(NEAR, "next", "next");
        assertThat(weapons(log)).containsExactly("Bite", "Claw", "Claw");
    }

    /**
     * The first bite drops the hero beside it. The second reaches the best-scored of the others, 10 ft off; the claw does not
     * reach that one and goes to the hero it does reach. It makes the attacks of its routine and no more, and takes no step.
     */
    @Test
    void eachAttackOfARoutineGoesToSomebodyItReaches() {
        EventLog log = turn(monster(routine(BITE, BITE, CLAW)), hero("one", at(6, 5), 15, 40),
                hero("two paces off", at(7, 5), 100, 25), hero("beside", at(6, 6), 100, 1));

        assertThat(attacked(log)).containsExactly("one", "two paces off", "beside");
        assertThat(weapons(log)).containsExactly("Bite", "Bite", "Claw");
        assertThat(moves(log)).isEmpty();
    }

    /** Of the two the claws reach they go to the better-scored, though the harmless one is the first in the fight's order. */
    @Test
    void whatIsLeftOfARoutineGoesToTheBestScoredHeroInReach() {
        EventLog log = turn(monster(routine(BITE, CLAW, CLAW)), hero(NEAR, at(6, 5), 15, 40), hero("harmless", at(6, 6), 100, 1),
                hero("dangerous", at(6, 4), 100, 20));

        assertThat(attacked(log)).containsExactly(NEAR, "dangerous", "dangerous");
    }

    /** The claws reach only a sleeper while another hero is up: they are lost. */
    @Test
    void whatIsLeftOfARoutineDoesNotWakeASleeperWhileAnotherIsUp() {
        Combatant asleep = asleep(hero("asleep", at(6, 6), 100, 5));

        EventLog log = turn(monster(routine(BITE, CLAW, CLAW)), hero(NEAR, at(6, 5), 15, 30), asleep, hero(FAR, at(20, 5), 100, 5));

        assertThat(attacked(log)).containsExactly(NEAR);
        assertThat(asleep.heldUntilDamaged()).isTrue();
    }

    /** Nobody else is in reach: the claws are lost, and it does not walk for them. */
    @Test
    void aRoutineDoesNotWalkForTheRest() {
        EventLog log = turn(monster(routine(BITE, CLAW, CLAW)), hero(NEAR, at(6, 5), 15, 30), hero(FAR, at(9, 5), 100, 5));

        assertThat(attacked(log)).containsExactly(NEAR);
        assertThat(moves(log)).isEmpty();
    }

    // ---- the rays of a spell -----------------------------------------------------------------------

    /** A warlock with the two beams of level 5, each of which hits and drops a goblin of 1 Hit Point. */
    private static Combatant warlock() {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA, List.of(), List.of(SpellCatalog.ELDRITCH_BLAST), List.of(), true);
        return new Combatant(spec(ACTOR, Side.PARTY, at(5, 5), 60).abilities(AbilityScores.of(10, 10, 10, 10, 10, 20)).spellcasting(casting).build());
    }

    private static Combatant wounded(Combatant c, int hp) {
        CombatantTestAccess.setHp(c, hp);
        return c;
    }

    /**
     * The first beam drops its target. The second goes at the best-scored of the others: the dangerous one, not the harmless
     * one nearer by, not the one past the spell's 120 ft, and not the sleeper, whatever its score, while another is up.
     */
    @Test
    void theBeamThatIsLeftGoesAtTheBestOfTheOthers() {
        Combatant first = wounded(foe(NEAR, at(9, 5), 100, 30), 1);
        Combatant dangerous = foe("dangerous", at(12, 5), 100, 20);
        Combatant harmless = foe("harmless", at(11, 5), 100, 1);
        Combatant tooFar = foe("too far", at(33, 5), 100, 30);
        Combatant asleep = asleep(wounded(foe("asleep", at(10, 5), 100, 30), 1));

        turn(warlock(), first, harmless, tooFar, asleep, dangerous);

        assertThat(first.isConscious()).isFalse();
        assertThat(dangerous.hp()).isLessThan(100);
        assertThat(harmless.hp()).isEqualTo(100);
        assertThat(tooFar.hp()).isEqualTo(100);
        assertThat(asleep.heldUntilDamaged()).isTrue();
    }

    /** Also for a warlock that has its action or its Bonus Action, not both: the blast is its action. */
    @Test
    void theBeamThatIsLeftGoesOnForACreatureWithOneOfTheTwoAsWell() {
        Combatant warlock = warlock();
        warlock.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        Combatant other = foe("other", at(12, 5), 100, 20);

        turn(warlock, wounded(foe(NEAR, at(9, 5), 100, 30), 1), other);

        assertThat(other.hp()).isLessThan(100);
    }

    /** With nobody else up, the beam that is left wakes a sleeper: somebody has to be woken next. */
    @Test
    void theBeamThatIsLeftWakesASleeperWhenNobodyElseIsUp() {
        Combatant asleep = asleep(foe("asleep", at(10, 5), 100, 30));

        turn(warlock(), wounded(foe(NEAR, at(9, 5), 100, 30), 1), asleep);

        assertThat(asleep.heldUntilDamaged()).isFalse();
        assertThat(asleep.hp()).isLessThan(100);
    }

    /**
     * A level 5 bard with its two cantrips. The wisp is worth 5.4 (two eight-sided dice, six times in ten) and the
     * mockery 3.5 for its damage and a fifth of what is expected of the strongest attack of its target, which hits six times in
     * ten: 1.8 of a club that deals 15, 1.92 of one that deals 16. It is one blow that is hindered: a creature that strikes
     * twice with 15 is worth no more.
     */
    @ParameterizedTest
    @CsvSource({"15, 1, Starry Wisp", "16, 1, Vicious Mockery", "15, 2, Starry Wisp"})
    void aBardMocksACreatureWhoseNextBlowIsWorthHindering(int club, int blows, String cantrip) {
        SpellcastingSpec casting = new SpellcastingSpec(
                Ability.CHA, List.of(), List.of(SpellCatalog.STARRY_WISP, SpellCatalog.VICIOUS_MOCKERY), List.of(), false);
        Combatant bard = new Combatant(spec(ACTOR, Side.PARTY, at(5, 5), 60).spellcasting(casting).build());

        Combatant target = new Combatant(spec(NEAR, Side.ENEMY, at(10, 5), 100).attacks(List.of(melee("Club", 5, club)))
                .extraAttacks(blows - 1).build());

        EventLog log = turn(bard, target);

        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly(cantrip);
    }

    /** A spell of so many rays, each of which deals exactly {@code damage}. */
    private static Spell rays(String name, int level, int count, int damage) {
        return new Spell(name, name, level, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, casterLevel) -> Dice.of(0, 1, damage), DamageType.FORCE).withRays(count));
    }

    /**
     * No sorcerer of the libraries has a cantrip of several rays; one that had would lose none either. The first spell, a
     * Quickened levelled one or a cantrip, leaves the goblin 1 Hit Point; the first ray of the cantrip that follows drops it,
     * and the second goes to the other.
     */
    @ParameterizedTest
    @CsvSource({"true, 101", "false, 21"})
    void theRaysOfASecondSpellGoOnToTheNextEnemyToo(boolean afterALevelledSpell, int goblinsHp) {
        Spell twoRays = rays("Two Rays", 0, 2, 10);
        Spell bolt = rays("Great Bolt", 3, 1, 100);
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(3, 1)), List.of(twoRays),
                afterALevelledSpell ? List.of(bolt) : List.of(), false);
        Combatant sorcerer = new Combatant(spec(ACTOR, Side.PARTY, at(5, 5), 60).abilities(AbilityScores.of(10, 10, 10, 10, 10, 20))
                .spellcasting(casting).resources(List.of(ResourceSpec.longRest(ResourceIds.SORCERY, 2))).build());
        Combatant goblin = wounded(foe(NEAR, at(9, 5), 200, 30), goblinsHp);
        Combatant other = foe(FAR, at(21, 5), 1000, 1);

        EventLog log = turn(sorcerer, goblin, other);

        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell)
                .containsExactly(afterALevelledSpell ? "Great Bolt" : "Two Rays", "Two Rays");
        assertThat(goblin.isConscious()).isFalse();
        assertThat(other.hp()).isEqualTo(990);
    }

    /** A monster that is held in place: a rock and a tail that reaches 10 ft, or two slams at whom stands beside it. */
    private static Combatant monsterHeldInPlace() {
        AttackProfile slam = melee("Slam", 5, 14);
        AttackProfile tail = melee("Tail", 10, 3);
        AttackProfile rock = SureBlow.usual(AC, "Rock", AttackKind.RANGED, 20, DamageType.BLUDGEONING).rangeFt(60).build();
        return new Combatant(spec(ACTOR, Side.ENEMY, at(5, 5), 100).attacks(List.of(slam, tail, rock)).extraAttacks(1)
                .routines(List.of(routine(slam, slam), routine(rock, tail))).speedFt(0).build());
    }

    /**
     * It throws its rock at the hero it would rather attack. The tail goes there too when it reaches that hero, who is then 10 ft
     * off, though another stands as near. From 15 ft it does not, and goes to the best-scored of those it reaches.
     */
    @ParameterizedTest
    @CsvSource({"7, dangerous", "8, dull"})
    void anAttackOfARoutineThatDoesNotReachTheTargetGoesToSomebodyItReaches(int x, String struckByTheTail) {
        EventLog log = turn(monsterHeldInPlace(), hero("harmless", at(7, 6), 100, 1), hero("dangerous", at(x, 5), 100, 40),
                hero("dull", at(7, 4), 100, 2));

        assertThat(weapons(log)).containsExactly("Rock", "Tail");
        assertThat(attacked(log)).containsExactly("dangerous", struckByTheTail);
    }

    /**
     * In a corridor the harmless hero stands before the dangerous one, whom it cannot get at with its claw. It goes at the first
     * with all it has, and its bite does not go past that one to the second, though it would carry that far.
     */
    @Test
    void anAttackThatReachesTheTargetGoesAtTheTarget() {
        Combatant monster = monster(routine(BITE, CLAW));
        Combatant harmless = hero("harmless", at(6, 5), 100, 1);
        Grid corridor = Grid.builder(12, 6).fillRect(0, 0, 12, 5, true, false).build();
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(corridor, List.of(monster, harmless, hero("dangerous", at(7, 5), 100, 40)), new LabeledRandom(SEED))
                .policyFor(c -> c == monster ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();

        assertThat(attacked(log)).containsExactly("harmless", "harmless");
    }

    /** Nobody is within the tail's 10 ft, or only somebody whom the blow would wake: it is lost. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anAttackOfARoutineThatReachesNobodyIsLost(boolean asleepBesideIt) {
        Combatant other = asleepBesideIt ? asleep(hero("asleep", at(7, 6), 100, 1)) : hero(FAR, at(8, 6), 100, 1);

        EventLog log = turn(monsterHeldInPlace(), hero("dangerous", at(8, 5), 100, 40), other);

        assertThat(weapons(log)).containsExactly("Rock");
        assertThat(attacked(log)).containsExactly("dangerous");
    }

    /**
     * Nor does the tail go to a neighbour that is of stone for good, who is out of the fight, or to one that has charmed the
     * monster, however dangerous: it goes to the dull hero whom it reaches as well.
     */
    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"PETRIFIED", "CHARMED"})
    void anAttackThatFallsShortGoesToNoNeighbourOfStoneAndToNoCharmer(Condition condition) {
        Combatant monster = monsterHeldInPlace();
        Combatant spared = hero("spared", at(7, 6), 100, 40);
        if (condition == Condition.CHARMED) {
            monster.applyEffect(EffectSpec.of("spared", "Charm", Ending.OPEN, Condition.CHARMED));
        } else {
            spared.applyEffect(EffectSpec.of("medusa", "Petrifying Gaze", Ending.OPEN, Condition.PETRIFIED));
        }

        EventLog log = turn(monster, spared, hero("dangerous", at(8, 5), 100, 40), hero("dull", at(7, 4), 100, 2));

        assertThat(weapons(log)).containsExactly("Rock", "Tail");
        assertThat(attacked(log)).containsExactly("dangerous", "dull");
    }

    /**
     * On its way to the hero it would rather attack it is struck, and the blow holds it where it is: past the guard, two paces from
     * that hero. Its claws go at the guard.
     */
    @Test
    void aWalkThatWasCutShortStillLeavesItSomebodyToAttack() {
        EventLog log = turn(monster(routine(CLAW, CLAW)), guard(Side.PARTY), hero("dangerous", at(9, 5), 100, 40));

        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(attacked(log)).containsExactly("guard", "guard");
    }

    /** The same with the Attack action of a hero, who has a second attack by its Extra Attack. */
    @Test
    void norAreTheAttacksOfAHeroLostWhenItsWalkWasCutShort() {
        EventLog log = turn(new Combatant(fighter(1).position(at(5, 5)).build()), guard(Side.ENEMY), foe("dangerous", at(9, 5), 100, 40));

        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(attacked(log)).containsExactly("guard", "guard");
    }

    /** Beside the actor, on its way east. Its blow holds whom it hits where they are. */
    private static Combatant guard(Side side) {
        AttackProfile hook = SureBlow.usual(AC, "Hook", AttackKind.MELEE, 1, DamageType.SLASHING).reachFt(5)
                .onHit(Rider.of(Condition.RESTRAINED, Rider.Until.OPEN)).build();
        return new Combatant(spec("guard", side, at(6, 5), 100).attacks(List.of(hook)).build());
    }

    /**
     * A corridor one cell wide with the goblin in it and the ogre behind. The way to the ogre was asked about first and was
     * barred; the goblin drops, and the fighter goes over it to the ogre.
     */
    @Test
    void theFallenCanBeWalkedOverToTheNextEnemy() {
        Grid corridor = Grid.open(12, 1);
        Combatant fighter = new Combatant(fighter(1).position(at(2, 0)).build());
        List<Combatant> all = List.of(fighter, foe(NEAR, at(3, 0), 10, 1), foe(FAR, at(5, 0), 10, 30));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(corridor, all, new LabeledRandom(SEED))
                .policyFor(c -> c == fighter ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();

        assertThat(attacked(log)).containsExactly(NEAR, FAR);
        assertThat(fighter.position()).isEqualTo(at(4, 0));
    }
}
