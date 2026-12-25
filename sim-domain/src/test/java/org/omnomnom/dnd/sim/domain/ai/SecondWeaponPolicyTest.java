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
import org.omnomnom.dnd.sim.domain.combat.AttackProfile.Hold;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.feature.MartialArtsFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What a hero with two weapons does with them: which it uses, on whom, and whether it walks first. The sword here deals 9, the
 * javelin 7 out to 30 ft (120 at long range), the longbow 9 and the shortsword beside it 7. With an enemy at arm's length a
 * shot or a throw counts for 0.6 of that.
 */
class SecondWeaponPolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#usual} hits it six times in ten. */
    private static final int AC = 12;
    private static final long SEED = 11;
    private static final Grid FIELD = Grid.open(40, 12);
    private static final String HERO = "hero";
    private static final String NEAR = "near";
    private static final String FAR = "far";
    private static final int TOUGH = 500;

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    private static AttackProfile.Builder weapon(String name, AttackKind kind, int damage, DamageType type) {
        return SureBlow.usual(AC, name, kind, damage, type);
    }

    private static AttackProfile sword() {
        return weapon("Sword", AttackKind.MELEE, 9, DamageType.SLASHING).reachFt(5).wielding(Ability.STR, Hold.IN_HAND).build();
    }

    private static AttackProfile javelin() {
        return weapon("Javelin", AttackKind.RANGED, 7, DamageType.PIERCING).rangeFt(30).rangeLongFt(120).wielding(Ability.STR, Hold.THROWN).build();
    }

    private static AttackProfile longbow() {
        return weapon("Longbow", AttackKind.RANGED, 9, DamageType.PIERCING).rangeFt(150).rangeLongFt(600).wielding(Ability.DEX, Hold.IN_HAND).build();
    }

    private static AttackProfile shortsword() {
        return weapon("Shortsword", AttackKind.MELEE, 7, DamageType.PIERCING).reachFt(5).wielding(Ability.DEX, Hold.STOWED).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, hp).position(at);
    }

    private static CombatantSpec.Builder fighter(Cell at, int attacks) {
        return spec(HERO, Side.PARTY, at, 60).attacks(List.of(sword(), javelin())).extraAttacks(attacks - 1);
    }

    private static CombatantSpec.Builder archer(Cell at, int attacks) {
        return spec(HERO, Side.PARTY, at, 60).attacks(List.of(longbow(), shortsword())).extraAttacks(attacks - 1);
    }

    private static Combatant foe(String id, Cell at, int hp) {
        return foe(id, at, hp, 1);
    }

    /** An opponent whose club deals {@code damage}; the more, the rather it is attacked. */
    private static Combatant foe(String id, Cell at, int hp, int damage) {
        return new Combatant(spec(id, Side.ENEMY, at, hp).attacks(List.of(weapon("Club", AttackKind.MELEE, damage, DamageType.BLUDGEONING)
                .reachFt(5).build())).build());
    }

    private static Combatant friend(String id, Cell at) {
        return new Combatant(spec(id, Side.PARTY, at, 60).build());
    }

    /** One round in which the hero is played by the policy and everybody else stands still. */
    private static EventLog turn(Grid grid, CombatantSpec.Builder hero, Combatant... others) {
        Combatant actor = new Combatant(hero.build());
        return turn(grid, actor, others);
    }

    private static EventLog turn(Grid grid, Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(grid, all, new LabeledRandom(SEED))
                .policyFor(c -> c == actor ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    /** What the hero did, in order: its walks by their feet, its attacks by weapon and target, a Dash and an aim by name. */
    private static List<String> deeds(EventLog log) {
        List<String> deeds = new ArrayList<>();
        for (CombatEvent event : log.events()) {
            switch (event) {
                case CombatEvent.Move move -> deeds.add("walks " + move.costFt());
                case CombatEvent.Attack attack -> deeds.add(attack.weapon() + " at " + attack.target());
                case CombatEvent.Dash dash -> deeds.add("Dash of " + dash.id());
                case CombatEvent.AbilityUse use -> deeds.add(use.ability());
                default -> {
                    // What becomes of a deed, and what others do, is not asked here.
                }
            }
        }
        return deeds;
    }

    // ---- a hero that fights hand to hand --------------------------------------------------------

    @Test
    void withAFreePathItWalksUpAndStrikes() {
        assertThat(deeds(turn(FIELD, fighter(at(1, 5), 2), foe(FAR, at(6, 5), TOUGH)))).containsExactly("walks 20", "Sword at far", "Sword at far");
    }

    /** A corridor one cell wide in which a friend stands between the hero, 25 ft off, and the only enemy. */
    private static EventLog withTheWayClosed(CombatantSpec.Builder hero) {
        Grid.Builder corridor = Grid.builder(12, 7).wall(at(7, 3));
        for (int x = 0; x <= 7; x++) {
            corridor.wall(at(x, 2)).wall(at(x, 4));
        }
        return turn(corridor.build(), hero, friend("friend", at(5, 3)), foe(FAR, at(6, 3), TOUGH));
    }

    @Test
    void withTheWayClosedItWalksAsNearAsItCanAndThrows() {
        assertThat(deeds(withTheWayClosed(fighter(at(1, 3), 2)))).containsExactly("walks 15", "Javelin at far", "Javelin at far");
    }

    /** At level 5 a Fire Bolt deals 11 on average: more than one javelin, and less than the two of an Attack action. */
    @Test
    void whatItThrowsInTheWholeActionIsWeighedAgainstACantrip() {
        CombatantSpec.Builder fighter = fighter(at(1, 3), 2)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(SpellCatalog.FIRE_BOLT), List.of(), false));

        assertThat(deeds(withTheWayClosed(fighter))).containsExactly("walks 15", "Javelin at far", "Javelin at far");
    }

    /** 60 ft off: its move ends 30 ft away, the javelin's range. 65 ft off nothing carries from there, and it Dashes as before. */
    @ParameterizedTest
    @CsvSource({"13, walks 30, Javelin at far", "14, Dash of hero, walks 60"})
    void itThrowsBeforeItWouldDash(int x, String first, String second) {
        Combatant idle = new Combatant(spec(FAR, Side.ENEMY, at(x, 5), TOUGH).build());

        assertThat(deeds(turn(FIELD, fighter(at(1, 5), 1), idle))).containsExactly(first, second);
    }

    /** A javelin would carry to the sleeper from where a walk ends. Nobody wakes it for that, so the hero Dashes for the one that is up. */
    @Test
    void aSleeperIsNoReasonToWalkInPlaceOfADash() {
        Combatant sleeper = foe(NEAR, at(9, 9), TOUGH);
        sleeper.applyEffect(EffectSpec.of("caster", "Hypnotic Pattern", Ending.OPEN, Condition.INCAPACITATED).limiting(Limits.NONE.endingOnDamage()));
        Combatant idle = new Combatant(spec(FAR, Side.ENEMY, at(20, 5), TOUGH).build());

        assertThat(deeds(turn(FIELD, fighter(at(1, 5), 1), sleeper, idle))).containsExactly("Dash of hero", "walks 60");
    }

    /** The way to the enemy behind the wall leads away from it: it throws from where it stands and then goes. */
    @Test
    void whatCarriesOnlyFromWhereItStandsIsDoneBeforeTheWalk() {
        Grid.Builder walled = Grid.builder(30, 12);
        for (int x = 0; x <= 10; x++) {
            walled.wall(at(x, 5));
        }

        EventLog log = turn(walled.build(), fighter(at(1, 3), 1), foe(FAR, at(0, 8), TOUGH));

        assertThat(deeds(log)).containsExactly("Javelin at far", "walks 30");
    }

    @Test
    void heldInPlaceItThrows() {
        Combatant hero = new Combatant(fighter(at(1, 5), 1).build());
        hero.addCondition(Condition.RESTRAINED);

        assertThat(deeds(turn(FIELD, hero, foe(FAR, at(6, 5), TOUGH)))).containsExactly("Javelin at far");
    }

    /** A throw at arm's length counts for 0.6; and with an enemy there that cannot act, for all it is worth, which is less than the sword. */
    @ParameterizedTest
    @CsvSource({"true", "false"})
    void besideAnEnemyItStrikesAndDoesNotThrow(boolean stunned) {
        Combatant near = foe(NEAR, at(6, 5), TOUGH);
        if (stunned) {
            near.addCondition(Condition.STUNNED);
        }

        assertThat(deeds(turn(FIELD, fighter(at(5, 5), 2), near))).containsExactly("Sword at near", "Sword at near");
    }

    // ---- the attacks that are left --------------------------------------------------------------

    @Test
    void whenItsTargetHasDroppedItWalksToTheNextBeforeItThrows() {
        EventLog log = turn(FIELD, fighter(at(5, 5), 2), foe(NEAR, at(6, 5), 5), foe(FAR, at(11, 5), TOUGH));

        assertThat(deeds(log)).containsExactly("Sword at near", "walks 25", "Sword at far");
    }

    /** With 15 ft of movement left a walk brings the sword to one 20 ft off, and the javelin to one 45 ft off. Nobody farther off is walked to. */
    @ParameterizedTest
    @CsvSource({"12, walks 15, Sword at far", "13, , Javelin at far", "14, , Javelin at far", "15, walks 5, Javelin at far",
            "17, walks 15, Javelin at far", "18, , "})
    void andThrowsWhenItCannotWalkThere(int x, String walk, String attack) {
        EventLog log = turn(FIELD, fighter(at(5, 5), 2), foe(NEAR, at(9, 5), 5), foe(FAR, at(x, 5), TOUGH));

        List<String> expected = Stream.of("walks 15", "Sword at near", walk, attack).filter(Objects::nonNull).toList();
        assertThat(deeds(log)).containsExactlyElementsOf(expected);
    }

    /** It is 30 ft from the one and 45 from the other, which it would rather attack, and has 15 ft left to walk. */
    @Test
    void andThrowsFromWhereItStandsBeforeItWalksForABetterTarget() {
        EventLog log = turn(FIELD, fighter(at(5, 5), 2), foe(NEAR, at(9, 5), 5), foe(FAR, at(14, 5), TOUGH), foe("farther", at(17, 5), TOUGH, 40));

        assertThat(deeds(log)).containsExactly("walks 15", "Sword at near", "Javelin at far");
    }

    private static CombatantSpec.Builder monk(int daggerDeals) {
        AttackProfile fist = weapon("Fist", AttackKind.MELEE, 7, DamageType.BLUDGEONING).reachFt(5).wielding(Ability.DEX, Hold.IN_HAND).build();
        AttackProfile dagger = weapon("Dagger", AttackKind.RANGED, daggerDeals, DamageType.PIERCING).rangeFt(20).rangeLongFt(60)
                .wielding(Ability.DEX, Hold.THROWN).build();
        return spec(HERO, Side.PARTY, at(1, 5), 60).attacks(List.of(fist, dagger)).extraAttacks(1)
                .features(List.of(() -> new MartialArtsFeature(2)));
    }

    private static Combatant monkWithFocus() {
        return monkWithFocus(7);
    }

    private static Combatant monkWithFocus(int daggerDeals) {
        return new Combatant(monk(daggerDeals).resources(List.of(ResourceSpec.longRest(ResourceIds.FOCUS, 5))).build());
    }

    /**
     * What Martial Arts gives beside the action is a strike: after two daggers thrown it is lost. A Flurry of Blows costs its
     * Focus Point only where there is somebody to strike: not after two throws, nor after a Dash that brings the monk to nobody.
     */
    @ParameterizedTest
    @CsvSource({"6, walks 20;Fist at far;Fist at far;Fist at far;Fist at far, 4", "11, walks 30;Dagger at far;Dagger at far, 5",
            "30, Dash of hero;walks 60, 5"})
    void aMonkDoesNotThrowWithTheStrikesOfMartialArtsNorPaysForAFlurryItDoesNotMake(int x, String deeds, int focusLeft) {
        Combatant monk = monkWithFocus();

        assertThat(deeds(turn(FIELD, monk, foe(FAR, at(x, 5), TOUGH)))).containsExactly(deeds.split(";"));
        assertThat(monk.resourceCount(ResourceIds.FOCUS)).isEqualTo(focusLeft);
    }

    /** Whoever drops with the attacks of the action leaves nobody to flurry at; who stands with one attack more is worth the point. */
    @ParameterizedTest
    @CsvSource({"14, 2, 5", "15, 3, 4"})
    void norForOneWithNobodyLeftToStrike(int hp, int strikes, int focusLeft) {
        Combatant monk = monkWithFocus();

        assertThat(deeds(turn(FIELD, monk, foe(NEAR, at(2, 5), hp)))).hasSize(strikes);
        assertThat(monk.resourceCount(ResourceIds.FOCUS)).isEqualTo(focusLeft);
    }

    /** It is none of the strikes of Martial Arts, so it pays for no Flurry either. */
    @Test
    void theAttackThatHasteGivesCanBeAThrow() {
        Combatant hasted = monkWithFocus();
        hasted.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, null, false));

        assertThat(deeds(turn(FIELD, hasted, foe(FAR, at(11, 5), TOUGH))))
                .containsExactly("walks 30", "Dagger at far", "Dagger at far", "Dagger at far");
        assertThat(hasted.resourceCount(ResourceIds.FOCUS)).isEqualTo(5);
    }

    /**
     * The attack of Haste goes before the strikes of Martial Arts: whoever drops with the third blow costs no Focus Point, for no
     * Flurry has begun. The seed leaves the order open. Haste "gains an additional action on each of its turns", and the strike is
     * made "as a Bonus Action"; neither waits for the other or for the Attack action.
     */
    @ParameterizedTest
    @CsvSource({"21, 3, 5", "22, 4, 4"})
    void theAttackThatHasteGivesComesBeforeAFlurry(int hp, int blows, int focusLeft) {
        Combatant hasted = monkWithFocus();
        hasted.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, null, false));

        assertThat(deeds(turn(FIELD, hasted, foe(NEAR, at(2, 5), hp)))).hasSize(blows).containsOnly("Fist at near");
        assertThat(hasted.resourceCount(ResourceIds.FOCUS)).isEqualTo(focusLeft);
    }

    /** A dagger that deals 13 is worth more than a fist even thrown at arm's length; the strikes that are left are made by hand. */
    @Test
    void theStrikesOfMartialArtsAreMadeByHandThoughADaggerWereWorthMore() {
        assertThat(deeds(turn(FIELD, monkWithFocus(13), foe(FAR, at(2, 5), TOUGH))))
                .containsExactly("Dagger at far", "Dagger at far", "Fist at far", "Fist at far");
    }

    // ---- an archer -----------------------------------------------------------------------------

    @Test
    void anArcherWithNobodyBesideItShoots() {
        assertThat(deeds(turn(FIELD, archer(at(5, 5), 1), foe(FAR, at(10, 5), TOUGH)))).containsExactly("Longbow at far");
    }

    /** Held, it attacks from where it stands within the normal range of the bow, 150 ft. At long range it begins no Attack action. */
    @ParameterizedTest
    @CsvSource({"31, Longbow at far", "32, "})
    void anArcherThatIsHeldShootsWithinTheNormalRange(int x, String deed) {
        Combatant archer = new Combatant(archer(at(1, 5), 1).build());
        archer.addCondition(Condition.RESTRAINED);

        assertThat(deeds(turn(FIELD, archer, foe(FAR, at(x, 5), TOUGH)))).containsExactlyElementsOf(Stream.ofNullable(deed).toList());
    }

    /**
     * Beset, it goes at whom it would go at anyway, and Hunter's Mark on the same one: with the blade when that is the enemy
     * beside it, and with the bow when it is the one 75 ft off, although a shot at that one is worth less than the blade here.
     */
    @ParameterizedTest
    @CsvSource({"40, 1, near, Shortsword at near", "1, 40, far, Longbow at far"})
    void aBesetArcherDrawsItsBladeForTheOneItMeansToAttackAndForNobodyElse(int nearDeals, int farDeals, String marked, String deed) {
        CombatantSpec.Builder ranger = archer(at(5, 5), 1)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(SpellCatalog.HUNTERS_MARK), false))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, 2)));

        EventLog log = turn(FIELD, ranger, foe(NEAR, at(6, 5), TOUGH, nearDeals), foe(FAR, at(20, 5), TOUGH, farDeals));

        assertThat(log.of(CombatEvent.Marked.class)).extracting(CombatEvent.Marked::target).containsExactly(marked);
        assertThat(deeds(log)).containsExactly(deed);
    }

    /** Each attack asks again: the blade until the one beside it drops, then the bow, or the blade once more for another beside it. */
    @ParameterizedTest
    @CsvSource({"1, 40, Longbow at far", "40, 1, Shortsword at other"})
    void eachAttackIsMadeWithWhatIsWorthMostThen(int otherDeals, int farDeals, String second) {
        assertThat(deeds(turn(FIELD, archer(at(5, 5), 2), foe(NEAR, at(6, 5), 5, 100), foe("other", at(4, 5), TOUGH, otherDeals),
                foe(FAR, at(10, 5), TOUGH, farDeals)))).containsExactly("Shortsword at near", second);
    }

    // ---- a rogue that aims ---------------------------------------------------------------------

    /** The shortbow it carries, within its normal range only: 80 ft. From 85 it walks, and shoots from there. */
    @ParameterizedTest
    @CsvSource({"6, Rapier at foe", "16, Shortbow at foe", "21, Shortbow at foe"})
    void aRogueAimsWithTheRapierAtOneBesideItAndWithTheBowAtOneFartherOff(int x, String deed) {
        assertThat(deeds(turn(FIELD, rogue(), foe("foe", at(x, 5), TOUGH)))).containsExactly("Steady Aim", deed);
    }

    @Test
    void aRogueDoesNotAimPastTheNormalRangeOfTheBowItCarries() {
        assertThat(deeds(turn(FIELD, rogue(), foe("foe", at(22, 5), TOUGH)))).containsExactly("walks 30", "Shortbow at foe");
    }

    @Test
    void aRogueWithSomebodyBesideItStrikesThatOne() {
        assertThat(deeds(turn(FIELD, rogue(), foe(NEAR, at(6, 5), TOUGH), foe(FAR, at(9, 5), TOUGH, 40)))).containsExactly("Steady Aim", "Rapier at near");
    }

    private static CombatantSpec.Builder rogue() {
        AttackProfile rapier = weapon("Rapier", AttackKind.MELEE, 8, DamageType.PIERCING).reachFt(5).finesse(true).wielding(Ability.DEX, Hold.IN_HAND).build();
        AttackProfile shortbow = weapon("Shortbow", AttackKind.RANGED, 7, DamageType.PIERCING).rangeFt(80).rangeLongFt(320).wielding(Ability.DEX, Hold.STOWED).build();
        return spec(HERO, Side.PARTY, at(5, 5), 60).attacks(List.of(rapier, shortbow)).features(List.of(SteadyAimFeature::new));
    }

    // ---- what hurts whom -----------------------------------------------------------------------

    private static Combatant immune(Cell at, DamageType type) {
        return new Combatant(spec(FAR, Side.ENEMY, at, TOUGH).damageResponses(Map.of(type, DamageResponse.IMMUNE)).build());
    }

    /** No sword hurts the first, and it is thrown at; no javelin hurts the second, and it is walked up to and Dashed at. */
    @Test
    void aWeaponThatCannotHurtTheTargetIsNotUsedWhileAnotherCan() {
        assertThat(deeds(turn(FIELD, fighter(at(1, 5), 1), immune(at(6, 5), DamageType.SLASHING)))).containsExactly("Javelin at far");
        assertThat(deeds(turn(FIELD, fighter(at(1, 5), 1), immune(at(10, 5), DamageType.PIERCING)))).containsExactly("Dash of hero", "walks 40");
        assertThat(deeds(turn(FIELD, fighter(at(1, 5), 1), immune(at(2, 5), DamageType.SLASHING)))).containsExactly("Javelin at far");
    }

    @Test
    void norDoesItWalkUpToTheNextWithAWeaponThatCannotHurtIt() {
        assertThat(deeds(turn(FIELD, fighter(at(5, 5), 2), foe(NEAR, at(6, 5), 5), immune(at(11, 5), DamageType.SLASHING))))
                .containsExactly("Sword at near", "Javelin at far");
    }
}
