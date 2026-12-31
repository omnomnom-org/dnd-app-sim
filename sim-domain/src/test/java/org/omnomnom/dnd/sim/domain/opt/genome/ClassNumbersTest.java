package org.omnomnom.dnd.sim.domain.opt.genome;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * The class numbers a build gets from the seed at the four checkpoint levels: the monk's Martial Arts die and Flurry of
 * Blows, the fighting styles of fighter, paladin and ranger, and the Champion's critical hits.
 */
class ClassNumbersTest {

    private static final int[] LEVELS = {3, 5, 11, 17};
    private static final List<Integer> STRENGTH_FIRST = List.of(0, 2, 1, 5, 3, 4);
    private static final List<Integer> DEXTERITY_FIRST = List.of(3, 0, 1, 4, 2, 5);

    static final Map<Integer, MartialCatalog> CATALOGS = new LinkedHashMap<>();

    @BeforeAll
    static void open() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            for (int level : LEVELS) {
                CATALOGS.put(level, MartialCatalog.load(source, monsters, level));
            }
        }
    }

    private static Combatant hero(BuildClass c, List<Integer> assignment, String weapon, boolean shield, boolean twoHanded, FightingStyle style,
            int level) {
        MartialCatalog catalog = CATALOGS.get(level);
        return Genomes.build(new Genome(c, assignment, weapon, null, shield, twoHanded, style), catalog, "hero");
    }

    private static AttackProfile weapon(Combatant c) {
        return c.attacks().get(0);
    }

    private static List<String> featureIds(Combatant c) {
        return c.features().stream().map(Feature::id).toList();
    }

    // ---- monk ---------------------------------------------------------------------------------------------------

    /** The seed's Martial Arts column: d6 at levels 1 to 4, d8 from 5, d10 from 11, d12 from 17. */
    @Test
    void theMonksUnarmedStrikeRollsTheMartialArtsDieOfItsLevel() {
        Map<Integer, Integer> die = Map.of(3, 6, 5, 8, 11, 10, 17, 12);
        for (int level : LEVELS) {
            Combatant monk = hero(BuildClass.MONK, DEXTERITY_FIRST, "Rapier", false, false, null, level);
            assertThat(weapon(monk).damage().count()).isEqualTo(1);
            assertThat(weapon(monk).damage().sides()).as("level %d", level).isEqualTo(die.get(level));
            assertThat(CATALOGS.get(level).progressionFor(BuildClass.MONK).martialArtsDie()).isEqualTo(die.get(level));
        }
        // Dexterity 15 +2 +2 (level 4) +1 (level 8) = 20 at level 11: 1d10 + 5, attack +5 +4.
        Combatant eleven = hero(BuildClass.MONK, DEXTERITY_FIRST, "Rapier", false, false, null, 11);
        assertThat(weapon(eleven).damage()).isEqualTo(Dice.of(1, 10, 5));
        assertThat(weapon(eleven).attackBonus()).isEqualTo(9);
    }

    /** Flurry of Blows is two Unarmed Strikes, and three from level 10 (Heightened Focus); without it, one bonus strike. */
    @Test
    void aFlurryOfBlowsIsTwoStrikesAndThreeFromLevelTen() {
        Map<Integer, Integer> strikes = Map.of(3, 2, 5, 2, 11, 3, 17, 3);
        for (int level : LEVELS) {
            Combatant monk = hero(BuildClass.MONK, DEXTERITY_FIRST, "Rapier", false, false, null, level);
            Feature martialArts = monk.features().stream().filter(f -> f.id().equals("martial-arts")).findFirst().orElseThrow();
            assertThat(martialArts.bonusAttackActions(monk)).as("level %d before a turn", level).isEqualTo(1);
            assertThat(martialArts.strikesOnItsTurn(monk)).as("level %d on a turn that began now", level).isEqualTo(strikes.get(level));
            int focus = monk.resourceCount("focus");
            assertThat(focus).isEqualTo(level);
            martialArts.onTurnStart(monk);
            assertThat(martialArts.bonusAttackActions(monk)).as("level %d", level).isEqualTo(strikes.get(level));
            martialArts.onBonusStrike(monk);
            assertThat(monk.resourceCount("focus")).isEqualTo(focus - 1);
        }
    }

    // ---- fighting styles ----------------------------------------------------------------------------------------

    /** Dexterity 15 +2 = 17 at level 3 (+3), proficiency +2, Archery +2. */
    @Test
    void anEvolvedRangerShootsWithArchery() {
        Combatant archer = hero(BuildClass.RANGER, DEXTERITY_FIRST, "Longbow", false, true, FightingStyle.ARCHERY, 3);
        assertThat(weapon(archer).attackBonus()).isEqualTo(3 + 2 + 2);
        Combatant defender = hero(BuildClass.RANGER, DEXTERITY_FIRST, "Longbow", false, true, FightingStyle.DEFENSE, 3);
        assertThat(weapon(defender).attackBonus()).isEqualTo(3 + 2);
        // Scale mail 14 + 2 of its Dexterity 3 (studded leather would give 15), and 1 more with Defense.
        assertThat(archer.ac()).isEqualTo(16);
        assertThat(defender.ac()).isEqualTo(17);
        // Dexterity 20 at level 11 (+5), proficiency +4, Archery +2; damage 1d8 + 5.
        Combatant eleven = hero(BuildClass.RANGER, DEXTERITY_FIRST, "Longbow", false, true, FightingStyle.ARCHERY, 11);
        assertThat(weapon(eleven).attackBonus()).isEqualTo(5 + 4 + 2);
        assertThat(weapon(eleven).damage()).isEqualTo(Dice.of(1, 8, 5));
    }

    /** Chain mail 16 (the armor of level 3), shield 2, Defense 1. */
    @Test
    void aPaladinHasAStyleToo() {
        Combatant paladin = hero(BuildClass.PALADIN, List.of(0, 4, 2, 5, 3, 1), "Longsword", true, false, FightingStyle.DEFENSE, 3);
        assertThat(paladin.ac()).isEqualTo(16 + 2 + 1);
        Combatant greatsword = hero(BuildClass.PALADIN, List.of(0, 4, 2, 5, 3, 1), "Greatsword", false, true, FightingStyle.GREAT_WEAPON, 3);
        assertThat(greatsword.ac()).isEqualTo(16);
        assertThat(featureIds(greatsword)).contains("great-weapon-fighting");
        assertThat(featureIds(paladin)).isNotEmpty().doesNotContain("great-weapon-fighting");
    }

    @Test
    void greatWeaponFightingComesWithTheBuildThatCanUseIt() {
        Combatant fighter = hero(BuildClass.FIGHTER, STRENGTH_FIRST, "Greatsword", false, true, FightingStyle.GREAT_WEAPON, 5);
        assertThat(featureIds(fighter)).containsExactly("remarkable-athlete", "great-weapon-fighting");
        assertThat(fighter.ac()).isEqualTo(17); // splint at level 5, no Defense before the Champion's second style
        Combatant defender = hero(BuildClass.FIGHTER, STRENGTH_FIRST, "Greatsword", false, true, FightingStyle.DEFENSE, 5);
        assertThat(featureIds(defender)).containsExactly("remarkable-athlete");
        assertThat(defender.ac()).isEqualTo(18);
    }

    /** From level 7 a Champion has a second style: a fighter with a greatsword then has both that do something for it. */
    @Test
    void aChampionOfLevelSevenOrMoreHasItsSecondStyle() {
        Map<Integer, List<String>> features = Map.of(
                11, List.of("remarkable-athlete", "indomitable", "great-weapon-fighting"),
                17, List.of("remarkable-athlete", "indomitable", "studied-attacks", "great-weapon-fighting"));
        for (int level : new int[] {11, 17}) {
            for (FightingStyle gene : List.of(FightingStyle.GREAT_WEAPON, FightingStyle.DEFENSE)) {
                Combatant fighter = hero(BuildClass.FIGHTER, STRENGTH_FIRST, "Greatsword", false, true, gene, level);
                assertThat(featureIds(fighter)).as("level %d, %s", level, gene).containsExactlyElementsOf(features.get(level));
                assertThat(fighter.ac()).as("level %d, %s", level, gene).isEqualTo(18 + 1);
            }
        }
        // An archer: Archery and Defense. Dexterity 20 at level 11 (+5), proficiency +4, Archery +2. With Strength 12 it
        // is too weak for any heavy armor: studded leather 12 + 5, and 1 for Defense.
        Combatant archer = hero(BuildClass.FIGHTER, DEXTERITY_FIRST, "Longbow", false, true, FightingStyle.DEFENSE, 11);
        assertThat(weapon(archer).attackBonus()).isEqualTo(5 + 4 + 2);
        assertThat(archer.ac()).isEqualTo(17 + 1);
    }

    // ---- Champion -----------------------------------------------------------------------------------------------

    /** Improved Critical at level 3 (19 or 20), Superior Critical at level 15 (18 to 20). */
    @Test
    void aChampionsCriticalRangeWidensAtTheSeedsLevels() {
        Map<Integer, Integer> lowestCrit = Map.of(3, 19, 5, 19, 11, 19, 17, 18);
        for (int level : LEVELS) {
            Combatant fighter = hero(BuildClass.FIGHTER, STRENGTH_FIRST, "Greatsword", false, true, FightingStyle.GREAT_WEAPON, level);
            assertThat(weapon(fighter).critRangeOrDefault()).as("level %d", level).isEqualTo(lowestCrit.get(level));
            Combatant paladin = hero(BuildClass.PALADIN, STRENGTH_FIRST, "Greatsword", false, true, FightingStyle.GREAT_WEAPON, level);
            assertThat(weapon(paladin).critRangeOrDefault()).as("paladin, level %d", level).isEqualTo(20);
        }
    }

    /**
     * A fighter in plate at level 17, by hand. Strength 15 +2 (background) +2 (level 4) +1 (level 6) = 20; Constitution
     * 14 +1 +1 (6) +2 (8) +2 (12) = 20; Dexterity 13 +2 (14) +2 (16) = 17. Attack +5 +6 = +11; greatsword 2d6 + 5 with
     * Great Weapon Fighting; plate 18 + Defense 1 = 19; Hit Points 10 + 5 + 16 x (6 + 5) = 191; critical hit on 18;
     * two Extra Attacks; Speed 30 (Strength 20 against the 15 plate asks for).
     */
    @Test
    void aFighterInPlateAtSeventeenByHand() {
        Combatant fighter = hero(BuildClass.FIGHTER, STRENGTH_FIRST, "Greatsword", false, true, FightingStyle.GREAT_WEAPON, 17);
        assertThat(weapon(fighter).attackBonus()).isEqualTo(11);
        assertThat(weapon(fighter).damage()).isEqualTo(Dice.of(2, 6, 5));
        assertThat(fighter.ac()).isEqualTo(19);
        assertThat(fighter.maxHp()).isEqualTo(191);
        assertThat(weapon(fighter).critRangeOrDefault()).isEqualTo(18);
        assertThat(fighter.extraAttacks()).isEqualTo(2);
        assertThat(fighter.speedFt()).isEqualTo(30);
        // A fighter with Strength as its lowest score (8) is not put in plate: studded leather 12 + 5 (Dexterity 20),
        // 1 for Defense (the Champion's second style beside Archery), full Speed.
        Combatant weak = hero(BuildClass.FIGHTER, List.of(5, 0, 1, 4, 2, 3), "Longbow", false, true, FightingStyle.ARCHERY, 17);
        assertThat(weak.abilities().str()).isEqualTo(8);
        assertThat(weak.ac()).isEqualTo(12 + 5 + 1);
        assertThat(weak.speedFt()).isEqualTo(30);
        // Told to wear plate all the same (a genome from outside may say so), it keeps it and is 10 ft slower.
        Combatant inPlate = Genomes.build(new Genome(BuildClass.FIGHTER, List.of(5, 0, 1, 4, 2, 3), "Longbow", "Plate Armor", false, true,
                FightingStyle.ARCHERY), CATALOGS.get(17), "hero");
        assertThat(inPlate.ac()).isEqualTo(18 + 1);
        assertThat(inPlate.speedFt()).isEqualTo(20);
    }
}
