package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo.Category;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * The armor rule on the catalog's eight armors, written out here with the seed's numbers: best Armor Class among the
 * armors the class is trained for, the level's budget pays for and the hero is strong enough for; the first of equals.
 */
class ArmorChoiceTest {

    private static final ArmorInfo STUDDED = new ArmorInfo("Studded Leather Armor", Category.LIGHT, 12, true, null, null, 4_500);
    private static final ArmorInfo CHAIN_SHIRT = new ArmorInfo("Chain Shirt", Category.MEDIUM, 13, true, 2, null, 5_000);
    private static final ArmorInfo SCALE_MAIL = new ArmorInfo("Scale Mail", Category.MEDIUM, 14, true, 2, null, 5_000);
    private static final ArmorInfo BREASTPLATE = new ArmorInfo("Breastplate", Category.MEDIUM, 14, true, 2, null, 40_000);
    private static final ArmorInfo HALF_PLATE = new ArmorInfo("Half-Plate Armor", Category.MEDIUM, 15, true, 2, null, 75_000);
    private static final ArmorInfo CHAIN_MAIL = new ArmorInfo("Chain Mail", Category.HEAVY, 16, false, 0, 13, 7_500);
    private static final ArmorInfo SPLINT = new ArmorInfo("Splint Armor", Category.HEAVY, 17, false, 0, 15, 20_000);
    private static final ArmorInfo PLATE = new ArmorInfo("Plate Armor", Category.HEAVY, 18, false, 0, 15, 150_000);
    private static final List<ArmorInfo> CATALOG =
            List.of(STUDDED, CHAIN_SHIRT, SCALE_MAIL, BREASTPLATE, HALF_PLATE, CHAIN_MAIL, SPLINT, PLATE);
    /** The catalog as it would be without scale mail, to show what the chain shirt and the breastplate are worth alone. */
    private static final List<ArmorInfo> WITHOUT_SCALE_MAIL = List.of(STUDDED, CHAIN_SHIRT, BREASTPLATE, HALF_PLATE, CHAIN_MAIL, SPLINT, PLATE);

    private static final ClassTraining ALL_ARMOR = training(Category.LIGHT, Category.MEDIUM, Category.HEAVY, Category.SHIELD);
    private static final ClassTraining LIGHT_AND_MEDIUM = training(Category.LIGHT, Category.MEDIUM, Category.SHIELD);
    private static final ClassTraining LIGHT = training(Category.LIGHT);

    private static ClassTraining training(Category... armor) {
        return new ClassTraining(Set.of(armor), Set.of(WeaponInfo.Category.SIMPLE), Set.of());
    }

    private static AbilityScores scores(int str, int dex) {
        return AbilityScores.of(str, dex, 10, 10, 10, 10);
    }

    private static ArmorInfo best(ClassTraining training, int str, int dex, int level) {
        return ArmorChoice.best(CATALOG, training, scores(str, dex), level);
    }

    /** Scale mail stands after the chain shirt and before the breastplate. */
    @Test
    void theCatalogIsTheEightArmorsLightestFirst() {
        assertThat(ArmorChoice.CATALOG).containsExactly(
                "Studded Leather Armor", "Chain Shirt", "Scale Mail", "Breastplate", "Half-Plate Armor", "Chain Mail", "Splint Armor",
                "Plate Armor");
        assertThat(CATALOG).extracting(ArmorInfo::name).containsExactlyElementsOf(ArmorChoice.CATALOG);
    }

    /** 100 GP below level 5, 500 GP from 5, 5,000 GP from 11. */
    @Test
    void theBudgetStepsUpAtLevelsFiveAndEleven() {
        assertThat(ArmorChoice.budgetGp(1)).isEqualTo(100);
        assertThat(ArmorChoice.budgetGp(4)).isEqualTo(100);
        assertThat(ArmorChoice.budgetGp(5)).isEqualTo(500);
        assertThat(ArmorChoice.budgetGp(10)).isEqualTo(500);
        assertThat(ArmorChoice.budgetGp(11)).isEqualTo(5_000);
        assertThat(ArmorChoice.budgetGp(20)).isEqualTo(5_000);
    }

    /** Chain mail (75 GP) at 3 and 4, splint (200 GP) from 5, plate (1,500 GP) from 11. */
    @Test
    void aStrongFighterWearsChainMailThenSplintThenPlate() {
        assertThat(best(ALL_ARMOR, 17, 13, 3)).isEqualTo(CHAIN_MAIL);
        assertThat(best(ALL_ARMOR, 17, 13, 4)).isEqualTo(CHAIN_MAIL);
        assertThat(best(ALL_ARMOR, 19, 13, 5)).isEqualTo(SPLINT);
        assertThat(best(ALL_ARMOR, 19, 13, 10)).isEqualTo(SPLINT);
        assertThat(best(ALL_ARMOR, 20, 13, 11)).isEqualTo(PLATE);
        assertThat(best(ALL_ARMOR, 20, 13, 17)).isEqualTo(PLATE);
    }

    /** Splint and plate ask for Strength 15, chain mail for 13: below that the hero wears something else. */
    @Test
    void armorTheHeroIsTooWeakForIsNotWorn() {
        // Strength 14, Dexterity 10 at level 11: no plate, no splint; chain mail (16) beats half plate (15).
        assertThat(best(ALL_ARMOR, 14, 10, 11)).isEqualTo(CHAIN_MAIL);
        assertThat(best(ALL_ARMOR, 15, 10, 11)).isEqualTo(PLATE);
        // Strength 12: no heavy armor at all. Dexterity 12 (+1): half plate 16.
        assertThat(best(ALL_ARMOR, 12, 12, 11)).isEqualTo(HALF_PLATE);
        // At level 3, Dexterity 12 (+1): chain mail 16 with Strength 13, scale mail 14 + 1 without it.
        assertThat(best(ALL_ARMOR, 13, 12, 3)).isEqualTo(CHAIN_MAIL);
        assertThat(best(ALL_ARMOR, 12, 12, 3)).isEqualTo(SCALE_MAIL);
    }

    /** A Dexterity fighter of level 17 with Strength 8 and Dexterity 20: studded leather 17, not plate. */
    @Test
    void aDexterityFighterIsNotPutInPlate() {
        assertThat(best(ALL_ARMOR, 8, 20, 17)).isEqualTo(STUDDED);
        assertThat(best(ALL_ARMOR, 8, 20, 3)).isEqualTo(STUDDED);
    }

    /** Of two armors that give the same Armor Class the first in the catalog's order is worn: the lighter one. */
    @Test
    void equalArmorClassGoesToTheFirstInTheCatalog() {
        // Dexterity 18 (+4) at level 3: studded 16, scale mail 14 + 2 = 16.
        assertThat(best(LIGHT_AND_MEDIUM, 10, 18, 3)).isEqualTo(STUDDED);
        // Dexterity 16 (+3): studded 15, scale mail 16. Dexterity 14 (+2): studded 14, scale mail 16.
        assertThat(best(LIGHT_AND_MEDIUM, 10, 16, 3)).isEqualTo(SCALE_MAIL);
        assertThat(best(LIGHT_AND_MEDIUM, 10, 14, 3)).isEqualTo(SCALE_MAIL);
        // Dexterity 18 (+4) at level 5: studded 16, scale mail 16, breastplate 16.
        assertThat(best(LIGHT_AND_MEDIUM, 10, 18, 5)).isEqualTo(STUDDED);
        // Dexterity 16 (+3) at level 5: scale mail 16 and breastplate 16: scale mail comes first.
        assertThat(best(LIGHT_AND_MEDIUM, 10, 16, 5)).isEqualTo(SCALE_MAIL);
        // Dexterity 20 (+5) at level 11: studded 17, half plate 17.
        assertThat(best(LIGHT_AND_MEDIUM, 10, 20, 11)).isEqualTo(STUDDED);
        assertThat(best(LIGHT_AND_MEDIUM, 10, 18, 11)).isEqualTo(HALF_PLATE);
        // Strength 15, Dexterity 14 at level 5: half plate is too dear, scale mail 16, splint 17.
        assertThat(best(ALL_ARMOR, 15, 14, 5)).isEqualTo(SPLINT);
        // Strength 13, Dexterity 14: scale mail 16 and chain mail 16: scale mail comes first, at level 3 and at 5.
        assertThat(best(ALL_ARMOR, 13, 14, 3)).isEqualTo(SCALE_MAIL);
        assertThat(best(ALL_ARMOR, 13, 14, 5)).isEqualTo(SCALE_MAIL);
    }

    /**
     * With scale mail in the catalog the rule gives nobody a chain shirt (one point less at the same price) or a
     * breastplate (the same Armor Class, later in the catalog), at any Strength, Dexterity or level. Without it each is
     * worn where scale mail is now.
     */
    @Test
    void scaleMailTakesThePlaceOfTheChainShirtAndTheBreastplate() {
        int chosen = 0;
        for (ClassTraining training : List.of(ALL_ARMOR, LIGHT_AND_MEDIUM)) {
            for (int level : new int[] {1, 3, 5, 10, 11, 17, 20}) {
                for (int str = 8; str <= 20; str++) {
                    for (int dex = 8; dex <= 20; dex++) {
                        assertThat(best(training, str, dex, level)).isNotIn(CHAIN_SHIRT, BREASTPLATE);
                        chosen++;
                    }
                }
            }
        }
        assertThat(chosen).isEqualTo(2 * 7 * 13 * 13);
        // Dexterity 14 (+2): studded 14, chain shirt 15. Dexterity 16 (+3) at level 5: studded 15, breastplate 16.
        assertThat(ArmorChoice.best(WITHOUT_SCALE_MAIL, LIGHT_AND_MEDIUM, scores(10, 14), 3)).isEqualTo(CHAIN_SHIRT);
        assertThat(ArmorChoice.best(WITHOUT_SCALE_MAIL, LIGHT_AND_MEDIUM, scores(10, 16), 5)).isEqualTo(BREASTPLATE);
        // Strength 13, Dexterity 14 at level 5: breastplate 16 and chain mail 16: the breastplate comes first.
        assertThat(ArmorChoice.best(WITHOUT_SCALE_MAIL, ALL_ARMOR, scores(13, 14), 5)).isEqualTo(BREASTPLATE);
    }

    @Test
    void onlyArmorTheClassIsTrainedForIsWorn() {
        assertThat(best(LIGHT, 20, 10, 17)).isEqualTo(STUDDED);
        assertThat(best(LIGHT_AND_MEDIUM, 20, 10, 17)).isEqualTo(HALF_PLATE);
        assertThat(best(training(), 20, 10, 17)).isNull();
        assertThat(ArmorChoice.best(List.of(), ALL_ARMOR, scores(20, 10), 17)).isNull();
    }

    /** The price that fits exactly is paid: a budget of 500 GP buys armor of 500 GP and not of 501. */
    @Test
    void thePriceMayEqualTheBudget() {
        ArmorInfo exact = new ArmorInfo("Exact", Category.LIGHT, 19, true, null, null, 50_000);
        ArmorInfo over = new ArmorInfo("Over", Category.LIGHT, 20, true, null, null, 50_100);
        assertThat(ArmorChoice.best(List.of(STUDDED, exact, over), LIGHT, scores(10, 10), 5)).isEqualTo(exact);
        assertThat(ArmorChoice.best(List.of(STUDDED, exact, over), LIGHT, scores(10, 10), 4)).isEqualTo(STUDDED);
    }
}
