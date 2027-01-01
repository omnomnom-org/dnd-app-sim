package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AdrenalineRushFeature;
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
 * When the policy takes a fighter's Second Wind and Action Surge, and what goes first where a species has a claim on the same
 * turn. Everybody but the hero stands still; the hero has a Speed of 30 ft and a sword that reaches 5 ft and does 10 damage.
 */
class FighterUsesPolicyTest {

    private static final int AC = 15;
    private static final int HIT_POINTS = 500;
    private static final String HERO = "hero";
    private static final String SWORD_NAME = "Sword";
    private static final String WIND = "Second Wind";
    private static final String SURGE = "Action Surge";
    private static final String RUSH = "Adrenaline Rush";
    private static final String DASH = "Dash bonus-action";
    private static final String JAUNT_NAME = "Cloud's Jaunt";
    private static final String BREATH = "Breath Weapon";
    private static final Cell HERE = new Cell(10, 10);
    private static final AttackProfile SWORD =
            SureBlow.even(AC, SWORD_NAME, AttackKind.MELEE, 10, DamageType.SLASHING).reachFt(5).build();

    private static CombatantSpec.Builder fighter(int level, List<ResourceSpec> resources) {
        int extraAttacks = level >= 11 ? 2 : level >= 5 ? 1 : 0;
        return CombatantSpec.builder(HERO, HERO, Side.PARTY, level, AbilityScores.allTens(), AC, HIT_POINTS)
                .position(HERE)
                .attacks(List.of(SWORD))
                .extraAttacks(extraAttacks)
                .resources(resources);
    }

    private static ResourceSpec surges(int uses) {
        return new ResourceSpec(ResourceIds.ACTION_SURGE, uses, Recharge.FULL, Recharge.FULL);
    }

    private static ResourceSpec winds(int uses) {
        return new ResourceSpec(ResourceIds.SECOND_WIND, uses, Recharge.of(1), Recharge.FULL);
    }

    private static Combatant brute(String id, int cellsEast, int hp) {
        Combatant brute = new Combatant(CombatantSpec
                .builder(id, id, Side.ENEMY, 5, AbilityScores.allTens(), AC, 1000)
                .saveBonuses(Map.of(Ability.DEX, -50))
                .diesAtZero(true)
                .position(new Cell(HERE.x() + cellsEast, HERE.y()))
                .build());
        CombatantTestAccess.setHp(brute, hp);
        return brute;
    }

    private static Combatant brute(int cellsEast) {
        return brute("brute", cellsEast, 1000);
    }

    private static Combatant hurt(CombatantSpec.Builder spec, int missing) {
        Combatant hero = new Combatant(spec.build());
        CombatantTestAccess.setHp(hero, HIT_POINTS - missing);
        return hero;
    }

    /** What the hero did in each of so many rounds, in which the policy plays it. */
    private static List<List<String>> rounds(int count, Combatant hero, Combatant... others) {
        return rounds(Grid.open(40, 30), count, hero, others);
    }

    private static List<List<String>> rounds(Grid grid, int count, Combatant hero, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(hero));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        TurnPolicy policy = HalfSaves.told(TacticalPolicy.DEFAULT);
        Encounter encounter = Encounter.builder(grid, all, new LabeledRandom(7))
                .policyFor(c -> c == hero ? policy : TurnPolicy.IDLE)
                .sink(log)
                .build();
        List<List<String>> rounds = new ArrayList<>();
        for (int round = 0; round < count; round++) {
            int before = log.events().size();
            encounter.runRound();
            rounds.add(log.events().stream().skip(before).flatMap(FighterUsesPolicyTest::deed).filter(Objects::nonNull).toList());
        }
        return rounds;
    }

    private static List<String> turn(Combatant hero, Combatant... others) {
        return rounds(1, hero, others).getFirst();
    }

    private static Stream<String> deed(CombatEvent event) {
        return switch (event) {
            case CombatEvent.AbilityUse use when use.source().equals(HERO) -> Stream.of(use.ability());
            case CombatEvent.Attack attack when attack.attacker().equals(HERO) -> Stream.of(attack.weapon());
            case CombatEvent.Dash dash when dash.id().equals(HERO) -> Stream.of("Dash " + dash.cost());
            default -> Stream.empty();
        };
    }

    // ---- Second Wind ---------------------------------------------------------------------------

    /** 5 and its level: what the die gives on average, counted down. */
    @ParameterizedTest
    @CsvSource({"5, 9, false", "5, 10, true", "11, 15, false", "11, 16, true"})
    void aSecondWindIsTakenOnceAsMuchIsMissingAsItGivesOnAverage(int level, int missing, boolean taken) {
        Combatant hero = hurt(fighter(level, List.of(winds(2))), missing);

        List<String> deeds = turn(hero, brute(1));

        assertThat(deeds.contains(WIND)).isEqualTo(taken);
        assertThat(hero.resourceCount(ResourceIds.SECOND_WIND)).isEqualTo(taken ? 1 : 2);
    }

    @Test
    void aSecondWindComesBeforeTheAttacks() {
        Combatant hero = hurt(fighter(5, List.of(winds(2))), 100);

        assertThat(turn(hero, brute(1))).containsExactly(WIND, SWORD_NAME, SWORD_NAME);
        assertThat(hero.hp()).isGreaterThan(HIT_POINTS - 100);
    }

    @Test
    void oneThatCanTakeOnlyAnActionOrABonusActionAttacksInsteadOfCatchingItsBreath() {
        Combatant hero = hurt(fighter(5, List.of(winds(2))), 100);
        hero.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));

        assertThat(turn(hero, brute(1))).containsExactly(SWORD_NAME, SWORD_NAME);
    }

    /** With no Speed and its enemy far off the action has no use, and what was given up for it is asked for once more. */
    @Test
    void oneThatCanTakeOnlyOneOfThemCatchesItsBreathWhereItsActionHasNoUse() {
        Combatant hero = hurt(fighter(5, List.of(winds(2))).speedFt(0), 100);
        hero.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));

        assertThat(turn(hero, brute(20))).containsExactly(WIND);
    }

    @Test
    void noSecondWindIsSpentByOneThatCanRegainNoHitPoints() {
        Combatant hero = hurt(fighter(5, List.of(winds(2))), 100);
        hero.applyEffect(EffectSpec.of("devil", "Sting", Ending.OPEN).limiting(Limits.NONE.withoutHealing()));

        assertThat(turn(hero, brute(1))).containsExactly(SWORD_NAME, SWORD_NAME);
        assertThat(hero.resourceCount(ResourceIds.SECOND_WIND)).isEqualTo(2);
    }

    // ---- Action Surge --------------------------------------------------------------------------

    @Test
    void aFighterOfLevelFiveMakesFourAttacksInItsFirstTurnAndTwoInTheNext() {
        Combatant hero = new Combatant(fighter(5, List.of(surges(1))).build());

        assertThat(rounds(2, hero, brute(1))).containsExactly(
                List.of(SWORD_NAME, SWORD_NAME, SURGE, SWORD_NAME, SWORD_NAME),
                List.of(SWORD_NAME, SWORD_NAME));
    }

    @Test
    void oneThatCanTakeOnlyAnActionOrABonusActionSurgesAllTheSame() {
        Combatant hero = new Combatant(fighter(5, List.of(surges(1))).build());
        hero.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));

        assertThat(turn(hero, brute(1))).containsExactly(SWORD_NAME, SWORD_NAME, SURGE, SWORD_NAME, SWORD_NAME);
    }

    @Test
    void aFighterWithTwoUsesHasTwoInAFightAndNeverTwoInATurn() {
        Combatant hero = new Combatant(fighter(17, List.of(surges(2))).build());
        List<String> surged = List.of(SWORD_NAME, SWORD_NAME, SWORD_NAME, SURGE, SWORD_NAME, SWORD_NAME, SWORD_NAME);

        assertThat(rounds(3, hero, brute(1))).containsExactly(surged, surged, List.of(SWORD_NAME, SWORD_NAME, SWORD_NAME));
    }

    @Test
    void noSurgeIsSpentWithNobodyInReach() {
        Combatant hero = new Combatant(fighter(5, List.of(surges(1))).build());

        assertThat(turn(hero, brute(20))).isNotEmpty().doesNotContain(SURGE, SWORD_NAME);
        assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(1);
    }

    /** The two swings fell the one beside it, and the other stands farther off than the movement left reaches. */
    @Test
    void noSurgeIsSpentAfterTheEnemyInReachHasFallen() {
        Combatant hero = new Combatant(fighter(5, List.of(surges(1))).build());

        assertThat(turn(hero, brute("near", 1, 20), brute("far", 12, 1000))).containsExactly(SWORD_NAME, SWORD_NAME);
        assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(1);
    }

    @Test
    void theSurgeGoesToAnotherThatTheMovementLeftStillReaches() {
        Combatant hero = new Combatant(fighter(5, List.of(surges(1))).build());

        assertThat(turn(hero, brute("near", 1, 20), brute("next", 5, 1000)))
                .containsExactly(SWORD_NAME, SWORD_NAME, SURGE, SWORD_NAME, SWORD_NAME);
    }

    @Test
    void noSurgeIsSpentOnceTheLastEnemyHasFallen() {
        Combatant hero = new Combatant(fighter(5, List.of(surges(1))).build());

        assertThat(turn(hero, brute("near", 1, 20))).containsExactly(SWORD_NAME, SWORD_NAME);
        assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(1);
    }

    @Test
    void noSurgeIsSpentOnWhatTheMainWeaponCannotHurtWhileAnotherWeaponCan() {
        AttackProfile club = SureBlow.even(AC, "Club", AttackKind.MELEE, 4, DamageType.BLUDGEONING).reachFt(5).build();
        Combatant hero = new Combatant(fighter(5, List.of(surges(1))).attacks(List.of(SWORD, club)).build());
        Combatant skeleton = new Combatant(CombatantSpec
                .builder("skeleton", "skeleton", Side.ENEMY, 5, AbilityScores.allTens(), AC, 1000)
                .damageResponses(Map.of(DamageType.SLASHING, DamageResponse.IMMUNE))
                .position(new Cell(HERE.x() + 1, HERE.y()))
                .build());

        assertThat(turn(hero, skeleton)).containsExactly("Club", "Club");
        assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(1);
    }

    /** The one beside it that is left sleeps, and another is up: too far off for this turn, but nobody wakes the sleeper. */
    @Test
    void noSurgeIsSpentOnASleeperWhileAnotherEnemyIsUp() {
        Combatant hero = new Combatant(fighter(5, List.of(surges(1))).build());
        Combatant sleeper = brute("sleeper", -1, 1000);
        sleeper.applyEffect(EffectSpec.of("somebody", "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).endingOnDamage())
                .heldBy("somebody"));

        assertThat(turn(hero, brute("near", 1, 20), sleeper, brute("far", 12, 1000))).containsExactly(SWORD_NAME, SWORD_NAME);
        assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(1);
    }

    /**
     * In a passage one cell wide the way to the second enemy leads over where the first stands. Whether it can be reached is
     * asked anew for a surge: what was laid out while the first stood says that it cannot.
     */
    @Test
    void whetherASurgeHasAUseIsAskedOfTheGroundAsItIsNow() {
        Grid passage = Grid.builder(40, 30)
                .fillRect(0, HERE.y() - 1, 40, 1, true, null)
                .fillRect(0, HERE.y() + 1, 40, 1, true, null)
                .build();
        Combatant hero = new Combatant(fighter(5, List.of()).build());
        Combatant first = brute("first", 1, 10);
        List<Combatant> second = List.of(brute("second", 2, 1000));
        List<Boolean> reached = new ArrayList<>();
        TurnPolicy asking = api -> {
            MovementTactics moves = new MovementTactics(api, TacticsWeights.DEFAULT);
            reached.add(moves.canStillReach(5, second));
            api.attack(first, SWORD);
            reached.add(moves.canStillReach(5, second));
        };

        Encounter.builder(passage, List.of(hero, first, second.getFirst()), new LabeledRandom(7))
                .policyFor(c -> c == hero ? asking : TurnPolicy.IDLE)
                .build()
                .runRound();

        assertThat(reached).containsExactly(false, true);
    }

    /** The surge comes when no attack is left at all, the one that a Haste gives included. */
    @Test
    void theAttackOfAHasteIsMadeBeforeTheSurge() {
        Combatant hero = new Combatant(fighter(5, List.of(surges(1))).build());
        hero.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, null, false));

        assertThat(turn(hero, brute(1)))
                .containsExactly(SWORD_NAME, SWORD_NAME, SWORD_NAME, SURGE, SWORD_NAME, SWORD_NAME);
    }

    @Test
    void aBreathTakesTheAPlaceInEachActionOfASurge() {
        SaveAction breath = new SaveAction(BREATH, SaveAction.Cost.ACTION, new Area.Cone(15), Ability.DEX, 15, Dice.of(0, 1, 60),
                DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.Pool(ResourceIds.BREATH_WEAPON), List.of(), null, null);
        Combatant hero = new Combatant(fighter(5, List.of(surges(1), ResourceSpec.longRest(ResourceIds.BREATH_WEAPON, 3)))
                .inPlaceOfAnAttack(List.of(breath))
                .build());

        assertThat(turn(hero, brute(1))).containsExactly(BREATH, SWORD_NAME, SURGE, BREATH, SWORD_NAME);
    }

    // ---- beside a species ----------------------------------------------------------------------

    private static Combatant orc(List<ResourceSpec> uses, int missing) {
        List<ResourceSpec> resources = new ArrayList<>(uses);
        resources.add(new ResourceSpec(ResourceIds.ADRENALINE_RUSH, 3, Recharge.FULL, Recharge.FULL));
        return hurt(fighter(5, resources).features(List.of(FeatureFactory.shared(new AdrenalineRushFeature(3)))), missing);
    }

    private static Combatant goliath(List<ResourceSpec> uses, int missing) {
        List<ResourceSpec> resources = new ArrayList<>(uses);
        resources.add(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, 2));
        SpecialMove.Teleport jaunt = new SpecialMove.Teleport(JAUNT_NAME, SaveAction.Cost.BONUS_ACTION, 30,
                new SaveAction.Usage.Pool(ResourceIds.GIANT_ANCESTRY), 0, true);
        return hurt(fighter(5, resources).specialMoves(List.of(jaunt)), missing);
    }

    @Test
    void aHurtOrcCatchesItsBreathAndSoDoesNotRush() {
        Combatant orc = orc(List.of(winds(2)), 100);

        assertThat(turn(orc, brute(1))).containsExactly(WIND, SWORD_NAME, SWORD_NAME);
        assertThat(orc.resourceCount(ResourceIds.ADRENALINE_RUSH)).isEqualTo(3);
    }

    @Test
    void anUnhurtOrcRushesAfterTheAttacksOfItsSurge() {
        Combatant orc = orc(List.of(winds(2), surges(1)), 0);

        assertThat(turn(orc, brute(1))).containsExactly(SWORD_NAME, SWORD_NAME, SURGE, SWORD_NAME, SWORD_NAME, DASH, RUSH);
    }

    @Test
    void anOrcThatRushedToItsEnemySurgesThereToo() {
        Combatant orc = orc(List.of(surges(1)), 0);

        assertThat(turn(orc, brute(10))).containsExactly(DASH, RUSH, SWORD_NAME, SWORD_NAME, SURGE, SWORD_NAME, SWORD_NAME);
    }

    @Test
    void aHurtGoliathCatchesItsBreathAndSoDoesNotJump() {
        Combatant goliath = goliath(List.of(winds(2)), 100);

        assertThat(turn(goliath, brute(10))).contains(WIND).doesNotContain(JAUNT_NAME);
        assertThat(goliath.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(2);
    }

    @Test
    void anUnhurtGoliathJumpsAndThenSurges() {
        Combatant goliath = goliath(List.of(winds(2), surges(1)), 0);

        assertThat(turn(goliath, brute(10))).containsExactly(JAUNT_NAME, SWORD_NAME, SWORD_NAME, SURGE, SWORD_NAME, SWORD_NAME);
    }
}
