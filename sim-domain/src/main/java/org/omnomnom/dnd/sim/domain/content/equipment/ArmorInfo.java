package org.omnomnom.dnd.sim.domain.content.equipment;

/**
 * Armor resolved from the seeds.
 *
 * @param dexCap null when Dexterity is uncapped (or not added)
 * @param strengthRequirement the Strength score the armor asks of its wearer; null when it asks for none
 * @param costCp its price in copper pieces (100 to the gold piece)
 */
public record ArmorInfo(
        String name, Category category, int baseAc, boolean addsDex, Integer dexCap, Integer strengthRequirement, int costCp) {

    /** Armor that asks for no Strength and costs nothing, for tests and tools. */
    public ArmorInfo(String name, Category category, int baseAc, boolean addsDex, Integer dexCap) {
        this(name, category, baseAc, addsDex, dexCap, null, 0);
    }

    /** The Dexterity modifier this armor lets its wearer add to Armor Class, after any cap. */
    public int dexBonus(int dexMod) {
        if (!addsDex) {
            return 0;
        }
        return dexCap != null ? Math.min(dexMod, dexCap) : dexMod;
    }

    /** This armor made so that it asks for no Strength. */
    public ArmorInfo withoutStrengthRequirement() {
        return new ArmorInfo(name, category, baseAc, addsDex, dexCap, null, costCp);
    }

    /** Whether a wearer with this Strength score falls short of what the armor asks. */
    public boolean isTooHeavyFor(int strengthScore) {
        return strengthRequirement != null && strengthScore < strengthRequirement;
    }

    public enum Category {
        LIGHT,
        MEDIUM,
        HEAVY,
        SHIELD
    }
}
