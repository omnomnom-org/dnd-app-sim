package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.feature.GiftOfAHit;
import org.omnomnom.dnd.sim.domain.content.feature.HeroicInspirationFeature;
import org.omnomnom.dnd.sim.domain.content.feature.HillsTumbleFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessEnduranceFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.MonsterRow;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The weapon masteries: what each property of a weapon does with an attack that is made with it. */
class WeaponMasteriesTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final String HERO = "hero";
    private static final String FOE = "foe";
    private static final String BLADE = "Blade";
    private static final int DAMAGE = 7;
    /** Armor Class that only a natural 20 reaches: an attack at +20 misses it, with the dice of {@link Skirmish#SEED}. */
    private static final int OUT_OF_REACH_AC = 100;
    private static final String SAP = "mastery-sap";
    private static final String VEX = "mastery-vex";
    private static final String SLOW = "mastery-slow";
    private static final String TOPPLE = "mastery-topple";
    private static final Set<Mastery> TACTICAL = Set.of(Mastery.PUSH, Mastery.SAP, Mastery.SLOW);

    // ---- creatures -------------------------------------------------------------------------------

    private static AttackProfile blade(Mastery mastery) {
        return weapon(BLADE, AttackKind.MELEE, 20, mastery, Set.of());
    }

    private static AttackProfile weapon(String name, AttackKind kind, int bonus, Mastery mastery, Set<Mastery> anyOf) {
        return weapon(name, kind, bonus, DAMAGE, Ability.STR, mastery, anyOf);
    }

    private static AttackProfile weapon(
            String name, AttackKind kind, int bonus, int damage, Ability ability, Mastery mastery, Set<Mastery> anyOf) {
        AttackProfile.Builder built = AttackProfile.builder(name, kind, bonus, Dice.of(0, 1, damage), DamageType.SLASHING)
                .wielding(new AttackProfile.Wielding(ability, AttackProfile.Hold.IN_HAND, null, 0, mastery, anyOf));
        return kind == AttackKind.MELEE ? built.reachFt(5).build() : built.rangeFt(120).build();
    }

    private static CombatantSpec.Builder strong(String id, Cell at) {
        return Skirmish.spec(id, Side.PARTY, 40, at).abilities(AbilityScores.of(18, 16, 10, 10, 10, 10));
    }

    private static Combatant wielder() {
        return new Combatant(strong(HERO, at(5, 5)).build());
    }

    private static Combatant wielder(UnaryOperator<CombatantSpec.Builder> more) {
        return new Combatant(more.apply(strong(HERO, at(5, 5))).build());
    }

    private static Combatant foe(Cell at) {
        return foe(FOE, at);
    }

    private static Combatant foe(String id, Cell at) {
        return new Combatant(Skirmish.spec(id, Side.ENEMY, 100, at).build());
    }

    private static Combatant foe(String id, Cell at, UnaryOperator<CombatantSpec.Builder> more) {
        return new Combatant(more.apply(Skirmish.spec(id, Side.ENEMY, 100, at)).build());
    }

    private static Combatant beside() {
        return foe(at(6, 5));
    }

    private static Combatant armored() {
        return new Combatant(
                CombatantSpec.builder(FOE, FOE, Side.ENEMY, 5, AbilityScores.allTens(), OUT_OF_REACH_AC, 100).position(at(6, 5)).build());
    }

    private static Skirmish fight(Combatant... all) {
        return Skirmish.on(OPEN, all);
    }

    private static void attack(Skirmish fight, Combatant self, Combatant target, AttackProfile profile) {
        assertThat(fight.turnOf(self, 30).attack(target, profile)).isPresent();
    }

    private static List<CombatEvent.Attack> attacks(Skirmish fight) {
        return fight.of(CombatEvent.Attack.class);
    }

    /** The Speed the creature has now, with what the effects on it take off. */
    private static int speedOf(Combatant c) {
        return c.effects().slowed(c.speedFt());
    }

    private static Advantage rollOf(Skirmish fight, Combatant attacker, Combatant target) {
        Circumstances waiting = new Rolls(fight.ctx()).attackCircumstances(attacker, target);
        return waiting.net();
    }

    // ---- Sap --------------------------------------------------------------------------------------

    @Test
    void aSappedCreatureRollsItsNextAttackAtDisadvantageAndNoOther() {
        Combatant hero = wielder();
        Combatant foe = beside();
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(Mastery.SAP));

        assertThat(rollOf(fight, foe, hero)).isEqualTo(Advantage.DISADVANTAGE);
        assertThat(rollOf(fight, foe, hero)).isEqualTo(Advantage.NORMAL);
    }

    @Test
    void aSapIsGoneAtTheStartOfTheWieldersNextTurnAndNotBefore() {
        Combatant hero = wielder();
        Combatant foe = beside();
        Skirmish fight = fight(hero, foe);
        attack(fight, hero, foe, blade(Mastery.SAP));

        fight.effects().turnEnds(hero);
        fight.effects().turnStarts(foe);
        fight.effects().turnEnds(foe);
        assertThat(foe.effects().isUnderAny(SAP)).isTrue();

        fight.effects().turnStarts(hero);
        assertThat(foe.effects().isUnderAny(SAP)).isFalse();
    }

    @Test
    void aSapNeedsNoDamage() {
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5), it -> it.damageResponses(Map.of(DamageType.SLASHING, DamageResponse.IMMUNE)));
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(Mastery.SAP));

        assertThat(attacks(fight).getFirst().damage()).isZero();
        assertThat(foe.effects().isUnderAny(SAP)).isTrue();
    }

    // ---- Vex and Slow -----------------------------------------------------------------------------

    @Test
    void theWielderAloneHasAdvantageOnItsNextAttackAgainstTheVexedCreature() {
        Combatant hero = wielder();
        Combatant friend = new Combatant(strong("friend", at(5, 6)).build());
        Combatant foe = beside();
        Combatant other = foe("other", at(7, 5));
        Skirmish fight = fight(hero, friend, foe, other);

        attack(fight, hero, foe, blade(Mastery.VEX));

        assertThat(rollOf(fight, friend, foe)).isEqualTo(Advantage.NORMAL);
        assertThat(rollOf(fight, hero, other)).isEqualTo(Advantage.NORMAL);
        assertThat(rollOf(fight, hero, foe)).isEqualTo(Advantage.ADVANTAGE);
        assertThat(rollOf(fight, hero, foe)).isEqualTo(Advantage.NORMAL);
    }

    @Test
    void aVexLastsToTheEndOfTheWieldersNextTurn() {
        Combatant hero = wielder();
        Combatant foe = beside();
        Skirmish fight = fight(hero, foe);
        attack(fight, hero, foe, blade(Mastery.VEX));

        fight.effects().turnEnds(hero);
        assertThat(foe.effects().isUnderAny(VEX)).isTrue();

        fight.effects().turnStarts(hero);
        assertThat(foe.effects().isUnderAny(VEX)).isTrue();

        fight.effects().turnEnds(hero);
        assertThat(foe.effects().isUnderAny(VEX)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = Mastery.class, names = {"VEX", "SLOW"})
    void aHitThatDealsNoDamageNeitherVexesNorSlows(Mastery mastery) {
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5), it -> it.damageResponses(Map.of(DamageType.SLASHING, DamageResponse.IMMUNE)));
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(mastery));

        assertThat(attacks(fight).getFirst().hit()).isTrue();
        assertThat(foe.effects().isUnderAny(VEX)).isFalse();
        assertThat(foe.effects().isUnderAny(SLOW)).isFalse();
    }

    /** "If you hit a creature with this weapon and deal damage to it": dealt, whatever of it reaches the Hit Points. */
    @ParameterizedTest
    @CsvSource({"VEX, mastery-vex", "SLOW, mastery-slow"})
    void aHitWhoseDamageTakesNoHitPointOffStillVexesAndSlows(Mastery mastery, String effect) {
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5), it -> it.features(List.of(RelentlessEnduranceFeature::new))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RELENTLESS_ENDURANCE, 1))));
        foe.setHp(1);
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(mastery));

        assertThat(attacks(fight).getFirst())
                .extracting(CombatEvent.Attack::damage, CombatEvent.Attack::taken)
                .containsExactly(DAMAGE, 0);
        assertThat(foe.effects().isUnderAny(effect)).isTrue();
    }

    @Test
    void twoSlowsTakeTenFeetAndNotTwentyUntilTheWieldersTurnComesRound() {
        Combatant hero = wielder();
        Combatant friend = new Combatant(strong("friend", at(6, 6)).build());
        Combatant foe = beside();
        Skirmish fight = fight(hero, friend, foe);

        attack(fight, hero, foe, blade(Mastery.SLOW));
        assertThat(speedOf(foe)).isEqualTo(20);

        attack(fight, friend, foe, blade(Mastery.SLOW));
        assertThat(speedOf(foe)).isEqualTo(20);

        fight.effects().turnStarts(hero);
        fight.effects().turnStarts(friend);
        assertThat(speedOf(foe)).isEqualTo(30);
    }

    @ParameterizedTest
    @EnumSource(value = Mastery.class, names = {"SAP", "VEX", "SLOW", "TOPPLE", "PUSH", "CLEAVE"})
    void aMissBringsNothingButWhatGrazeDeals(Mastery mastery) {
        Combatant hero = wielder();
        Combatant foe = armored();
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(mastery));

        assertThat(attacks(fight)).singleElement().satisfies(made -> assertThat(made.hit()).isFalse());
        assertThat(foe.hp()).isEqualTo(100);
        assertThat(foe.effects().active()).isEmpty();
        assertThat(foe.position()).isEqualTo(at(6, 5));
    }

    // ---- Topple -----------------------------------------------------------------------------------

    /** The save of a Topple has a DC that the d20 of the target meets exactly or misses by one. */
    @ParameterizedTest
    @CsvSource({"STR, 5, 15", "DEX, 5, 14", "STR, 9, 16"})
    void toppleAsksAConstitutionSaveAgainstEightTheAbilityOfTheAttackAndTheProficiency(Ability ability, int level, int dc) {
        assertThat(toppled(ability, level, dc - 1)).isTrue();
        assertThat(toppled(ability, level, dc)).isFalse();
    }

    private static boolean toppled(Ability ability, int level, int face) {
        String save = HERO + ":topple:" + FOE + Rolls.SAVE_SUFFIX;
        long seed = seed(s -> d20(s, save) == face && d20(s, HERO + ":" + BLADE + ":" + FOE) > 1);
        Combatant hero = new Combatant(CombatantSpec
                .builder(HERO, HERO, Side.PARTY, level, AbilityScores.of(18, 16, 10, 10, 10, 10), 1, 40).position(at(5, 5)).build());
        Combatant foe = beside();
        Skirmish fight = Skirmish.seeded(seed, OPEN, hero, foe);
        AttackProfile hammer = weapon(BLADE, AttackKind.MELEE, 20, DAMAGE, ability, Mastery.TOPPLE, Set.of());

        attack(fight, hero, foe, hammer);

        return foe.hasCondition(Condition.PRONE);
    }

    private static long seed(java.util.function.LongPredicate wanted) {
        return LongStream.range(0, 100_000).filter(wanted).findFirst().orElseThrow();
    }

    private static int d20(long seed, String label) {
        return Dice.rollDie(new LabeledRandom(seed).stream(label), 20);
    }

    /** Counts the saves that the creature is asked for, and what they are against. */
    private static final class Counted implements Feature {
        private final List<Ability> asked = new ArrayList<>();
        private final List<Set<Condition>> atStake = new ArrayList<>();

        @Override
        public String id() {
            return "counted";
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            asked.add(save.ability());
            atStake.add(save.conditionsAtStake());
            return Circumstances.NONE;
        }
    }

    @Test
    void aCreatureThatCanFallIsAskedForTheSave() {
        Counted counted = new Counted();
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5), it -> it.features(List.of(() -> counted)));

        attack(fight(hero, foe), hero, foe, blade(Mastery.TOPPLE));

        assertThat(counted.asked).containsExactly(Ability.CON);
    }

    /** A creature that saves better against being knocked down has to know that it is what the save is against. */
    @Test
    void theSaveSaysThatProneIsAtStake() {
        Counted counted = new Counted();
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5), it -> it.features(List.of(() -> counted)));

        attack(fight(hero, foe), hero, foe, blade(Mastery.TOPPLE));

        assertThat(counted.atStake).containsExactly(Set.of(Condition.PRONE));
    }

    @Test
    void aCreatureThatCannotBeProneIsAskedForNoSave() {
        Counted counted = new Counted();
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5),
                it -> it.features(List.of(() -> counted)).conditionImmunities(Set.of(Condition.PRONE)));

        attack(fight(hero, foe), hero, foe, blade(Mastery.TOPPLE));

        assertThat(counted.asked).isEmpty();
        assertThat(foe.hasCondition(Condition.PRONE)).isFalse();
    }

    @Test
    void aCreatureThatLiesAlreadyIsAskedForNoSave() {
        Counted counted = new Counted();
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5), it -> it.features(List.of(() -> counted)));
        Skirmish fight = fight(hero, foe);
        fight.effects().apply(foe, EffectSpec.of(HERO, "trip", Ending.OPEN, Condition.PRONE));

        attack(fight, hero, foe, blade(Mastery.TOPPLE));

        assertThat(counted.asked).isEmpty();
        assertThat(foe.effects().isUnderAny(TOPPLE)).isFalse();
    }

    @Test
    void nothingComesUponACreatureThatTheHitHasDropped() {
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5), it -> it.features(List.of()));
        foe.setHp(3);
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(Mastery.TOPPLE));

        assertThat(foe.isConscious()).isFalse();
        assertThat(foe.effects().isUnderAny(TOPPLE)).isFalse();
    }

    // ---- Push -------------------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"MEDIUM, 8", "LARGE, 8", "HUGE, 6"})
    void pushMovesACreatureThatIsLargeOrSmallerTenFeetAway(Size size, int endsAt) {
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5), it -> it.size(size));

        attack(fight(hero, foe), hero, foe, blade(Mastery.PUSH));

        assertThat(foe.position()).isEqualTo(at(endsAt, 5));
    }

    /** The size is the one of the monster's stat block: a Large one is moved, a Huge one stands. */
    @ParameterizedTest
    @CsvSource({"LARGE, 8", "HUGE, 6"})
    void aPushReadsTheSizeOfAMonstersStatBlock(Size size, int endsAt) {
        MonsterSource brute = new MonsterSource(new MonsterRow("brute", "Brute", 12, 100, 8, 10, 10, 10, 10, 10, 1), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of(size), MonsterMechanics.NONE);
        Combatant hero = wielder();
        Combatant foe = MonsterCompiler.spawn(MonsterCompiler.compile(brute),
                new MonsterCompiler.Placement(FOE, Side.ENEMY, at(6, 5)));

        attack(fight(hero, foe), hero, foe, blade(Mastery.PUSH));

        assertThat(foe.position()).isEqualTo(at(endsAt, 5));
    }

    @Test
    void aPushStopsAtAWall() {
        Combatant hero = wielder();
        Combatant foe = beside();
        Skirmish fight = Skirmish.on(Grid.builder(24, 12).wall(at(8, 5)).build(), hero, foe);

        attack(fight, hero, foe, blade(Mastery.PUSH));

        assertThat(foe.position()).isEqualTo(at(7, 5));
    }

    @Test
    void aPushComesOnlyWithTheLastAttackOfTheTurn() {
        Combatant hero = wielder(it -> it.extraAttacks(1));
        Combatant foe = beside();
        Skirmish fight = fight(hero, foe);
        TurnApi turn = fight.turnOf(hero, 30);

        assertThat(turn.attack(foe, blade(Mastery.PUSH))).isPresent();
        assertThat(foe.position()).isEqualTo(at(6, 5));

        assertThat(turn.attack(foe, blade(Mastery.PUSH))).isPresent();
        assertThat(foe.position()).isEqualTo(at(8, 5));
    }

    private static final ResourceSpec A_SURGE = new ResourceSpec(ResourceIds.ACTION_SURGE, 2, Recharge.FULL, Recharge.FULL);

    /** With an Action Surge to come, the last attack of the Attack action is not the last of the turn. */
    @Test
    void aPushWaitsForTheLastAttackOfAnActionSurge() {
        Combatant hero = wielder(it -> it.extraAttacks(1).resources(List.of(A_SURGE)));
        Combatant foe = beside();
        Skirmish fight = fight(hero, foe);
        TurnApi turn = fight.turnOf(hero, 30);

        assertThat(turn.attack(foe, blade(Mastery.PUSH))).isPresent();
        assertThat(turn.attack(foe, blade(Mastery.PUSH))).isPresent();
        assertThat(foe.position()).as("the surge is still to come").isEqualTo(at(6, 5));

        assertThat(turn.actionSurge()).isTrue();
        assertThat(turn.attack(foe, blade(Mastery.PUSH))).isPresent();
        assertThat(foe.position()).isEqualTo(at(6, 5));

        assertThat(turn.attack(foe, blade(Mastery.PUSH))).isPresent();
        assertThat(foe.position()).as("the second use of the day is none of this turn").isEqualTo(at(8, 5));
    }

    @Test
    void oneTurnHasOneCleaveWithAnActionSurgeToo() {
        Combatant hero = wielder(it -> it.resources(List.of(A_SURGE)));
        Combatant first = beside();
        Combatant second = foe("second", at(6, 6));
        Skirmish fight = fight(hero, first, second);
        TurnApi turn = fight.turnOf(hero, 30);
        assertThat(turn.attack(first, blade(Mastery.CLEAVE))).isPresent();
        assertThat(turn.actionSurge()).isTrue();

        assertThat(turn.attack(first, blade(Mastery.CLEAVE))).isPresent();

        assertThat(attacks(fight)).hasSize(3);
    }

    @Test
    void anOpportunityAttackPushesNobodyOffItsWalk() {
        AttackProfile hammer = blade(Mastery.PUSH);
        Combatant hero = wielder(it -> it.attacks(List.of(hammer)));
        Combatant foe = beside();
        Skirmish fight = fight(hero, foe);

        MoveOutcome outcome = fight.turnOf(foe, 30).move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(fight.of(CombatEvent.Opportunity.class)).singleElement().satisfies(made -> assertThat(made.hit()).isTrue());
        assertThat(outcome).isEqualTo(MoveOutcome.ARRIVED);
        assertThat(foe.position()).isEqualTo(at(8, 5));
    }

    @Test
    void aPushMovesNobodyButItsTarget() {
        Combatant hero = wielder();
        Combatant friend = new Combatant(strong("friend", at(5, 6)).build());
        Combatant foe = beside();
        Combatant other = foe("other", at(6, 6));

        attack(fight(hero, friend, foe, other), hero, foe, blade(Mastery.PUSH));

        assertThat(List.of(hero.position(), friend.position(), other.position())).containsExactly(at(5, 5), at(5, 6), at(6, 6));
        assertThat(foe.position()).isEqualTo(at(8, 5));
    }

    @Test
    void aCreaturePushedIntoThornsIsHurtByThem() {
        Combatant hero = wielder();
        Combatant foe = beside();
        Combatant druid = Skirmish.hero("druid", 40, at(20, 0));
        Skirmish fight = fight(hero, foe, druid);
        fight.ctx().grounds().lay(new Ground("druid", "Spike Growth", Set.of(at(7, 5), at(8, 5)), true,
                new Ground.Harm(Dice.of(0, 1, 2), DamageType.PIERCING)));
        druid.setConcentratingOn("spike-growth");

        attack(fight, hero, foe, blade(Mastery.PUSH));

        assertThat(foe.hp()).isEqualTo(100 - DAMAGE - 2 - 2);
    }

    // ---- Graze ------------------------------------------------------------------------------------

    @Test
    void aMissByARagingBarbarianDealsTheStrengthModifierAndNoRage() {
        RageFeature rage = new RageFeature(2, false);
        Combatant hero = wielder(it -> it.features(List.of(() -> rage))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, 1))));
        assertThat(rage.startAsBonusAction(hero)).isTrue();
        Combatant foe = armored();
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(Mastery.GRAZE));

        assertThat(foe.hp()).isEqualTo(96);
        assertThat(attacks(fight)).containsExactly(new CombatEvent.Attack(HERO, FOE, BLADE, attacks(fight).getFirst().d20(), false,
                false, 4, 4));
    }

    @ParameterizedTest
    @CsvSource({"8, 0", "10, 0", "12, 1", "20, 5"})
    void aGrazeDealsTheModifierOfTheAbilityAndNothingForNoneOrLess(int score, int dealt) {
        Combatant hero = new Combatant(strong(HERO, at(5, 5)).abilities(AbilityScores.of(score, 10, 10, 10, 10, 10)).build());
        Combatant foe = armored();
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(Mastery.GRAZE));

        assertThat(100 - foe.hp()).isEqualTo(dealt);
        assertThat(attacks(fight).getFirst().damage()).isEqualTo(dealt);
    }

    @Test
    void aGrazeUsesTheAbilityOfTheAttack() {
        Combatant hero = wielder();
        Combatant foe = armored();
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, weapon(BLADE, AttackKind.MELEE, 20, DAMAGE, Ability.DEX, Mastery.GRAZE, Set.of()));

        assertThat(100 - foe.hp()).isEqualTo(3);
    }

    @Test
    void aGrazeIsHalvedByResistance() {
        Combatant hero = wielder();
        Combatant foe = new Combatant(CombatantSpec
                .builder(FOE, FOE, Side.ENEMY, 5, AbilityScores.allTens(), OUT_OF_REACH_AC, 100).position(at(6, 5))
                .damageResponses(Map.of(DamageType.SLASHING, DamageResponse.RESISTANT)).build());

        attack(fight(hero, foe), hero, foe, blade(Mastery.GRAZE));

        assertThat(foe.hp()).isEqualTo(98);
    }

    @Test
    void aGrazeHasTheTypeThatAHitWouldHaveHadAgainstThatCreature() {
        Combatant hero = wielder();
        Combatant foe = new Combatant(CombatantSpec
                .builder(FOE, FOE, Side.ENEMY, 5, AbilityScores.allTens(), OUT_OF_REACH_AC, 100).position(at(6, 5))
                .damageResponses(Map.of(DamageType.SLASHING, DamageResponse.RESISTANT)).build());
        AttackProfile eitherWay = AttackProfile.builder(BLADE, AttackKind.MELEE, 20, Dice.of(0, 1, DAMAGE), DamageType.SLASHING)
                .reachFt(5)
                .wielding(new AttackProfile.Wielding(
                        Ability.STR, AttackProfile.Hold.IN_HAND, DamageType.PIERCING, 0, Mastery.GRAZE, Set.of()))
                .build();

        attack(fight(hero, foe), hero, foe, eitherWay);

        assertThat(100 - foe.hp()).isEqualTo(4);
    }

    @Test
    void aGrazeCanDropTheTarget() {
        Combatant hero = wielder();
        Combatant foe = armored();
        foe.setHp(3);
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(Mastery.GRAZE));

        assertThat(foe.isConscious()).isFalse();
        assertThat(fight.of(CombatEvent.Down.class)).extracting(CombatEvent.Down::id).containsExactly(FOE);
    }

    @Test
    void aHitThatIsParriedGrazes() {
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5),
                it -> it.features(List.of(() -> new MonsterTraits.Parries(new Parry("Parry", 100, null)))));
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(Mastery.GRAZE));

        assertThat(attacks(fight)).singleElement().satisfies(made -> assertThat(made.hit()).isFalse());
        assertThat(foe.hp()).isEqualTo(96);
    }

    @Test
    void aMissedOpportunityAttackGrazesAndTheLogHasIt() {
        AttackProfile greatsword = blade(Mastery.GRAZE);
        Combatant hero = wielder(it -> it.attacks(List.of(greatsword)));
        Combatant foe = armored();
        Skirmish fight = fight(hero, foe);

        fight.turnOf(foe, 30).move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(fight.of(CombatEvent.Opportunity.class))
                .containsExactly(new CombatEvent.Opportunity(HERO, FOE, false, 4, 4));
        assertThat(foe.hp()).isEqualTo(96);
    }

    /** A human's last attack of a turn, missed from the second round on, is rolled again; Graze waits for that roll. */
    @ParameterizedTest
    @CsvSource({"false, 4", "true, 7"})
    void aHumanGrazesOnlyWithTheRollThatStands(boolean secondHits, int dealt) {
        String label = HERO + ":" + BLADE + ":" + FOE;
        long seed = seed(s -> d20(s, label) <= 5
                && (secondHits ? d20(s, label + ":reroll") >= 15 : d20(s, label + ":reroll") <= 5));
        Combatant hero = wielder(it -> it.features(List.of(FeatureFactory.shared(new HeroicInspirationFeature())))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.HEROIC_INSPIRATION, 1))));
        Combatant foe = new Combatant(CombatantSpec.builder(FOE, FOE, Side.ENEMY, 5, AbilityScores.allTens(), 30, 100)
                .position(at(6, 5)).build());
        Skirmish fight = Skirmish.seeded(seed, OPEN, hero, foe);
        fight.ctx().nextRound();
        fight.ctx().nextRound();

        attack(fight, hero, foe, blade(Mastery.GRAZE));

        assertThat(attacks(fight)).singleElement().satisfies(made -> assertThat(made.hit()).isEqualTo(secondHits));
        assertThat(100 - foe.hp()).isEqualTo(dealt);
    }

    // ---- Cleave -----------------------------------------------------------------------------------

    private static List<String> targets(Skirmish fight) {
        return attacks(fight).stream().map(CombatEvent.Attack::target).toList();
    }

    @Test
    void aHitGoesOnToASecondCreatureWithTheWeaponsDamageAndNoModifier() {
        Combatant hero = wielder();
        Combatant first = beside();
        Combatant second = foe("second", at(6, 6));
        Skirmish fight = fight(hero, first, second);

        attack(fight, hero, first, blade(Mastery.CLEAVE));

        assertThat(targets(fight)).containsExactly(FOE, "second");
        assertThat(100 - first.hp()).isEqualTo(DAMAGE);
        assertThat(100 - second.hp()).isEqualTo(DAMAGE - 4);
    }

    @Test
    void aCleaveOfAWeakWielderKeepsItsNegativeModifier() {
        Combatant hero = new Combatant(strong(HERO, at(5, 5)).abilities(AbilityScores.of(8, 10, 10, 10, 10, 10)).build());
        Combatant first = beside();
        Combatant second = foe("second", at(6, 6));

        attack(fight(hero, first, second), hero, first, blade(Mastery.CLEAVE));

        assertThat(100 - second.hp()).isEqualTo(DAMAGE);
    }

    @Test
    void aCleaveKeepsTheRageBonus() {
        RageFeature rage = new RageFeature(2, false);
        Combatant hero = wielder(it -> it.features(List.of(() -> rage))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, 1))));
        assertThat(rage.startAsBonusAction(hero)).isTrue();
        Combatant first = beside();
        Combatant second = foe("second", at(6, 6));

        attack(fight(hero, first, second), hero, first, blade(Mastery.CLEAVE));

        assertThat(100 - second.hp()).isEqualTo(DAMAGE - 4 + 2);
    }

    @ParameterizedTest
    @CsvSource({
        // too far from the first, though in reach
        "4, 5, 10",
        // too far from the wielder, though beside the first
        "7, 5, 5"
    })
    void aCreatureTooFarFromEitherIsNotCleaved(int x, int y, int reach) {
        Combatant hero = wielder();
        Combatant first = beside();
        Combatant second = foe("second", at(x, y));
        Skirmish fight = fight(hero, first, second);
        AttackProfile axe = AttackProfile.builder(BLADE, AttackKind.MELEE, 20, Dice.of(0, 1, DAMAGE), DamageType.SLASHING)
                .reachFt(reach)
                .wielding(new AttackProfile.Wielding(Ability.STR, AttackProfile.Hold.IN_HAND, null, 0, Mastery.CLEAVE, Set.of()))
                .build();

        attack(fight, hero, first, axe);

        assertThat(targets(fight)).containsExactly(FOE);
    }

    @Test
    void aThrownWeaponDoesNotCleaveAndNeitherDoesAFriend() {
        Combatant hero = wielder();
        Combatant friend = new Combatant(strong("friend", at(6, 6)).build());
        Combatant first = beside();
        Combatant second = foe("second", at(6, 4));
        Skirmish fight = fight(hero, friend, first, second);

        attack(fight, hero, first, weapon(BLADE, AttackKind.RANGED, 20, Mastery.CLEAVE, Set.of()));

        assertThat(targets(fight)).containsExactly(FOE);
        assertThat(friend.hp()).isEqualTo(40);
    }

    @Test
    void theCreatureWithTheFewestHitPointsIsCleaved() {
        Combatant hero = wielder();
        Combatant first = beside();
        Combatant strong = foe("strong", at(6, 6));
        Combatant weak = foe("weak", at(6, 4));
        weak.setHp(50);
        Skirmish fight = fight(hero, first, strong, weak);

        attack(fight, hero, first, blade(Mastery.CLEAVE));

        assertThat(targets(fight)).containsExactly(FOE, "weak");
    }

    /** One that is out of reach is passed over for one that is not, however few its Hit Points. */
    @Test
    void theCleaveGoesToACreatureInReachThoughOneOutOfReachIsWeaker() {
        Combatant hero = wielder();
        Combatant first = beside();
        Combatant far = foe("far", at(7, 5));
        far.setHp(10);
        Combatant near = foe("near", at(6, 6));
        Skirmish fight = fight(hero, first, far, near);

        attack(fight, hero, first, blade(Mastery.CLEAVE));

        assertThat(targets(fight)).containsExactly(FOE, "near");
    }

    @Test
    void oneTurnHasOneCleaveWhateverTheNumberOfItsHits() {
        Combatant hero = wielder(it -> it.extraAttacks(1));
        Combatant first = beside();
        Combatant second = foe("second", at(6, 6));
        Combatant third = foe("third", at(6, 4));
        Skirmish fight = fight(hero, first, second, third);
        TurnApi turn = fight.turnOf(hero, 30);

        assertThat(turn.attack(first, blade(Mastery.CLEAVE))).isPresent();
        assertThat(turn.attack(first, blade(Mastery.CLEAVE))).isPresent();

        assertThat(attacks(fight)).hasSize(3);
    }

    @Test
    void aHitWithNobodyBesideItLeavesTheCleaveOfTheTurn() {
        Combatant hero = wielder(it -> it.extraAttacks(1));
        Combatant alone = foe("alone", at(4, 5));
        Combatant first = beside();
        Combatant second = foe("second", at(6, 6));
        Skirmish fight = fight(hero, alone, first, second);
        TurnApi turn = fight.turnOf(hero, 30);

        assertThat(turn.attack(alone, blade(Mastery.CLEAVE))).isPresent();
        assertThat(turn.attack(first, blade(Mastery.CLEAVE))).isPresent();

        assertThat(targets(fight)).containsExactly("alone", FOE, "second");
    }

    /** The grip of a creature's own tail, say: the one it holds so cannot be what the same attack is aimed at. */
    @Test
    void aCreatureSparedFromTheAttackIsNotCleaved() {
        Combatant hero = wielder();
        Combatant first = beside();
        Combatant held = foe("held", at(6, 6));
        Combatant free = foe("free", at(6, 4));
        held.setHp(10);
        Skirmish fight = fight(hero, first, held, free);
        fight.effects().apply(held, EffectSpec.of(HERO, "grip", Ending.OPEN)
                .limiting(Limits.NONE.withHold(new Limits.Hold(12, false, 5, 1, BLADE))));

        attack(fight, hero, first, blade(Mastery.CLEAVE));

        assertThat(targets(fight)).containsExactly(FOE, "free");
    }

    private static void holdUntilDamaged(Combatant c) {
        c.applyEffect(EffectSpec.of("caster", "Hypnotic Pattern", Ending.OPEN, Condition.INCAPACITATED)
                .limiting(Limits.NONE.endingOnDamage()));
    }

    /** To hit a creature under a Hypnotic Pattern is to wake it, and nobody has to make the second attack of a Cleave. */
    @Test
    void aCleavePassesOverASleeperToOneWithMoreHitPoints() {
        Combatant hero = wielder();
        Combatant first = beside();
        Combatant sleeper = foe("sleeper", at(6, 6));
        Combatant awake = foe("awake", at(6, 4));
        sleeper.setHp(10);
        holdUntilDamaged(sleeper);
        Skirmish fight = fight(hero, first, sleeper, awake);

        attack(fight, hero, first, blade(Mastery.CLEAVE));

        assertThat(targets(fight)).containsExactly(FOE, "awake");
        assertThat(sleeper.heldUntilDamaged()).isTrue();
    }

    @Test
    void aHitBesideSleepersOnlyLeavesTheCleaveOfTheTurn() {
        Combatant hero = wielder(it -> it.extraAttacks(1));
        Combatant byTheSleeper = foe("by-the-sleeper", at(4, 5));
        Combatant sleeper = foe("sleeper", at(4, 6));
        Combatant first = beside();
        Combatant second = foe("second", at(6, 6));
        holdUntilDamaged(sleeper);
        Skirmish fight = fight(hero, byTheSleeper, sleeper, first, second);
        TurnApi turn = fight.turnOf(hero, 30);

        assertThat(turn.attack(byTheSleeper, blade(Mastery.CLEAVE))).isPresent();
        assertThat(turn.attack(first, blade(Mastery.CLEAVE))).isPresent();

        assertThat(targets(fight)).containsExactly("by-the-sleeper", FOE, "second");
    }

    /** What damage does not end is no reason to leave a creature alone: it is as good a target as it gets. */
    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"PARALYZED", "STUNNED", "PRONE", "INCAPACITATED"})
    void aCreatureHeldBySomethingThatDamageDoesNotEndIsStillCleaved(Condition condition) {
        Combatant hero = wielder();
        Combatant first = beside();
        Combatant held = foe("held", at(6, 6));
        Combatant other = foe("other", at(6, 4));
        held.setHp(10);
        held.applyEffect(EffectSpec.of("caster", "Hold Person", Ending.OPEN, condition));
        Skirmish fight = fight(hero, first, held, other);

        attack(fight, hero, first, blade(Mastery.CLEAVE));

        assertThat(targets(fight)).containsExactly(FOE, "held");
    }

    @Test
    void aWielderThatTheFirstHitHasBroughtDownDoesNotCleave() {
        SaveAction burst = new SaveAction("Death Burst", SaveAction.Cost.NOTHING, new Area.Emanation(5), Ability.DEX, 10,
                Dice.of(0, 1, 9), DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant hero = wielder();
        Combatant first = foe(FOE, at(6, 5),
                it -> it.diesAtZero(true).features(List.of(() -> new MonsterTraits.DeathBurst(burst))));
        Combatant second = foe("second", at(6, 6));
        hero.setHp(1);
        first.setHp(1);
        Skirmish fight = fight(hero, first, second);

        attack(fight, hero, first, blade(Mastery.CLEAVE));

        assertThat(hero.isConscious()).isFalse();
        assertThat(targets(fight)).containsExactly(FOE);
    }

    @Test
    void anOpportunityAttackInAnothersTurnCleavesAgainAndTheLogHasBoth() {
        AttackProfile axe = blade(Mastery.CLEAVE);
        Combatant hero = wielder(it -> it.attacks(List.of(axe)));
        Combatant first = beside();
        Combatant second = foe("second", at(6, 6));
        Skirmish fight = fight(hero, first, second);
        attack(fight, hero, first, axe);
        assertThat(attacks(fight)).hasSize(2);

        fight.effects().turnStarts(first);
        fight.turnOf(first, 30).move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(fight.of(CombatEvent.Opportunity.class))
                .extracting(CombatEvent.Opportunity::target)
                .containsExactlyInAnyOrder(FOE, "second");
    }

    // ---- Tactical Master --------------------------------------------------------------------------

    @Test
    void theSecondAttackOfACleaveMayUseSapInItsTurn() {
        Combatant hero = wielder();
        Combatant first = beside();
        Combatant second = foe("second", at(6, 6));
        Skirmish fight = fight(hero, first, second);
        fight.effects().apply(first, EffectSpec.of(HERO, SAP, Ending.OPEN));

        attack(fight, hero, first, weapon(BLADE, AttackKind.MELEE, 20, Mastery.CLEAVE, TACTICAL));

        assertThat(targets(fight)).containsExactly(FOE, "second");
        assertThat(second.effects().isUnderAny(SAP)).isTrue();
    }

    @Test
    void theFirstAttackSapsAndTheNextUsesTheWeaponsOwnProperty() {
        Combatant hero = wielder(it -> it.extraAttacks(1));
        Combatant foe = beside();
        Skirmish fight = fight(hero, foe);
        TurnApi turn = fight.turnOf(hero, 30);

        assertThat(turn.attack(foe, weapon(BLADE, AttackKind.MELEE, 20, Mastery.GRAZE, TACTICAL))).isPresent();
        assertThat(foe.effects().isUnderAny(SAP)).isTrue();
        int afterTheFirst = foe.hp();

        assertThat(turn.attack(foe, weapon("Wild", AttackKind.MELEE, -100, Mastery.GRAZE, TACTICAL))).isPresent();
        assertThat(afterTheFirst - foe.hp()).isEqualTo(4);
    }

    /** What is chosen is chosen before the roll: a miss with Sap chosen does not graze. */
    @Test
    void aMissWithSapChosenDoesNotGraze() {
        Combatant hero = wielder();
        Combatant foe = armored();
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, weapon(BLADE, AttackKind.MELEE, 20, Mastery.GRAZE, TACTICAL));

        assertThat(foe.hp()).isEqualTo(100);
    }

    // ---- with the traits of a species -------------------------------------------------------------

    private static Combatant hillGiant(int uses) {
        return wielder(it -> it.features(List.of(FeatureFactory.shared(new HillsTumbleFeature())))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, uses))));
    }

    @Test
    void aTumbleThatLaysTheTargetDownLeavesToppleNothingToAsk() {
        Counted counted = new Counted();
        Combatant hero = hillGiant(1);
        Combatant friend = new Combatant(strong("friend", at(6, 6)).build());
        Combatant foe = foe(FOE, at(6, 5), it -> it.features(List.of(() -> counted)));

        attack(fight(hero, friend, foe), hero, foe, blade(Mastery.TOPPLE));

        assertThat(foe.hasCondition(Condition.PRONE)).isTrue();
        assertThat(foe.effects().isUnderAny(TOPPLE)).isFalse();
        assertThat(counted.asked).isEmpty();
    }

    @Test
    void aTumbleThatIsNotWorthItLeavesToppleToAsk() {
        Counted counted = new Counted();
        Combatant hero = hillGiant(1);
        Combatant foe = foe(FOE, at(6, 5), it -> it.features(List.of(() -> counted)));

        attack(fight(hero, foe), hero, foe, blade(Mastery.TOPPLE));

        assertThat(hero.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(1);
        assertThat(counted.asked).containsExactly(Ability.CON);
    }

    /** Frost's Chill is not Slow: each has a name of its own, so the two take 20 feet off. */
    @Test
    void aFrostsChillAndASlowBothSlowTheTarget() {
        Combatant hero = wielder(it -> it.features(List.of(GiftOfAHit::frostsChill))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, 1))));
        Combatant foe = beside();

        attack(fight(hero, foe), hero, foe, blade(Mastery.SLOW));

        assertThat(speedOf(foe)).isEqualTo(10);
    }

    @ParameterizedTest
    @CsvSource({"1, 0", "2, 0", "3, 1"})
    void aCleaveThatHitsMayBurnAsOftenAsTheTraitHasUses(int uses, int left) {
        Combatant hero = wielder(it -> it.features(List.of(GiftOfAHit::firesBurn))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, uses))));
        Combatant first = beside();
        Combatant second = foe("second", at(6, 6));
        Skirmish fight = fight(hero, first, second);

        attack(fight, hero, first, blade(Mastery.CLEAVE));

        assertThat(attacks(fight)).hasSize(2);
        assertThat(hero.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(left);
    }

    @Test
    void aCleaveThatMissesBurnsNothing() {
        Combatant hero = wielder(it -> it.features(List.of(GiftOfAHit::firesBurn))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, 2))));
        Combatant first = beside();
        Combatant second = new Combatant(CombatantSpec
                .builder("second", "second", Side.ENEMY, 5, AbilityScores.allTens(), OUT_OF_REACH_AC, 100).position(at(6, 6)).build());
        String cleaving = HERO + ":" + BLADE + ":cleave:second";
        long seed = seed(s -> d20(s, HERO + ":" + BLADE + ":" + FOE) > 1 && d20(s, cleaving) < 20);
        Skirmish fight = Skirmish.seeded(seed, OPEN, hero, first, second);

        attack(fight, hero, first, blade(Mastery.CLEAVE));

        assertThat(attacks(fight)).extracting(CombatEvent.Attack::hit).containsExactly(true, false);
        assertThat(hero.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(1);
    }

    /** Answers damage with its Reaction. */
    private static final class Answering implements Feature {
        @Override
        public String id() {
            return "answering";
        }

        @Override
        public java.util.Optional<StrikeBack> strikesBack(Combatant self, Combatant source, int distanceFt) {
            return java.util.Optional.of(StrikeBack.unsaved("Answer", Dice.of(0, 1, 1), DamageType.FIRE));
        }
    }

    @Test
    void damageIsAnsweredOnlyWhenTheCleaveIsDoneToo() {
        Combatant hero = wielder();
        Combatant first = foe(FOE, at(6, 5), it -> it.features(List.of(Answering::new)));
        Combatant second = foe("second", at(6, 6));
        Skirmish fight = fight(hero, first, second);

        attack(fight, hero, first, blade(Mastery.CLEAVE));

        assertThat(fight.events().stream()
                .filter(e -> e instanceof CombatEvent.Attack || e instanceof CombatEvent.AbilityUse)
                .map(e -> e.getClass().getSimpleName()))
                .containsExactly("Attack", "Attack", "AbilityUse");
    }
}
