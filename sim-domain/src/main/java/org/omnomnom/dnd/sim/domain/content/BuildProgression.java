package org.omnomnom.dnd.sim.domain.content;

/**
 * Numeric feature values pulled from the class tables for a class at a level. A zero means "none": the feature is
 * absent or its table column does not apply to the class.
 *
 * @param martialArtsDie the faces of the monk's Martial Arts die (6 for a d6)
 */
public record BuildProgression(int rageUses, int rageDamageBonus, int sneakAttackDice, int extraAttacks, int martialArtsDie) {

    public static final BuildProgression NONE = new BuildProgression(0, 0, 0, 0, 0);

    /** The values of a class without a Martial Arts die. */
    public BuildProgression(int rageUses, int rageDamageBonus, int sneakAttackDice, int extraAttacks) {
        this(rageUses, rageDamageBonus, sneakAttackDice, extraAttacks, 0);
    }
}
