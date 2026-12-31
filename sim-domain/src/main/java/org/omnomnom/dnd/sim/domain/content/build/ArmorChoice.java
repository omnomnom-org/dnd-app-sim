package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Picks;
import org.omnomnom.dnd.sim.domain.core.Tiers;

/**
 * The armor a hero wears when nobody chose one for it: the best it is trained for, can afford at its level and is
 * strong enough for. Armor is not a gene (it would have one right answer) and not a constant of the class: it is a
 * fixed function of the class, the hero's scores and its level, with no random draw.
 *
 * <p>Prices are the seed's. The budgets are not in the seed: they stand for the wealth a character of that level
 * starts with. Below level 5 it is 100 GP, a figure of the simulator (what starting equipment can hold: studded leather
 * at 45 GP, a chain shirt or scale mail at 50, chain mail at 75). From level 5 it is 500 GP (splint at 200, a
 * breastplate at 400) and from level 11 it is 5,000 GP (half plate at 750, plate at 1,500), the sums of the table
 * "Starting Equipment at Higher Levels" of the SRD 5.2.1 (page 24) without its die rolls and the normal starting
 * equipment. From level 17 that table gives 20,000 GP, which buys no armor here that 5,000 GP does not.
 *
 * <p>Scale mail's Disadvantage on Stealth is not modelled (nothing in the arena hides), so it is never worse than a
 * chain shirt at the same price, and a breastplate only equals it: with all three in the catalog the rule gives
 * nobody a chain shirt or a breastplate. Both stay in the catalog for a build that names them.
 */
public final class ArmorChoice {

    /** The armors a build may wear, lightest first. Of two that give the same Armor Class the first is worn. */
    public static final List<String> CATALOG = List.of(
            Gear.STUDDED_LEATHER_ARMOR, Gear.CHAIN_SHIRT, Gear.SCALE_MAIL, Gear.BREASTPLATE, Gear.HALF_PLATE_ARMOR, Gear.CHAIN_MAIL,
            Gear.SPLINT_ARMOR, Gear.PLATE_ARMOR);

    private static final int COPPER_TO_THE_GOLD_PIECE = 100;

    private ArmorChoice() {}

    /** The gold pieces a hero of a level has for its armor. */
    static int budgetGp(int level) {
        return Tiers.pick(level, 100, Tiers.from(5, 500), Tiers.from(11, 5_000));
    }

    /**
     * Among {@code armors}, those the class is trained for, whose price fits the level's budget and whose Strength
     * requirement the hero meets, the one that gives the highest Armor Class at the hero's Dexterity; the first of
     * equals. Null when there is none, and the hero goes unarmored.
     *
     * @param scores the hero's scores at the level, background and increases counted in
     */
    public static ArmorInfo best(List<ArmorInfo> armors, ClassTraining training, AbilityScores scores, int level) {
        return best(armors, training, scores, level, true);
    }

    /**
     * The same, or with no Strength asked for.
     *
     * @param strengthCounts false for a hero whose armor asks for no Strength, whichever it is
     */
    static ArmorInfo best(List<ArmorInfo> armors, ClassTraining training, AbilityScores scores, int level, boolean strengthCounts) {
        int budgetCp = budgetGp(level) * COPPER_TO_THE_GOLD_PIECE;
        int dexMod = scores.modifier(Ability.DEX);
        List<ArmorInfo> wearable = armors.stream()
                .filter(training::canWear)
                .filter(armor -> armor.costCp() <= budgetCp)
                .filter(armor -> !strengthCounts || !armor.isTooHeavyFor(scores.get(Ability.STR)))
                .toList();
        return Picks.firstMax(wearable, armor -> armor.baseAc() + armor.dexBonus(dexMod)).orElse(null);
    }
}
