package org.omnomnom.dnd.sim.domain.content;

/**
 * Numeric feature values pulled from the class tables for a class at a level. A zero means "none": the feature is
 * absent or its table column does not apply to the class.
 *
 * @param martialArtsDie the faces of the monk's Martial Arts die (6 for a d6)
 * @param wildShapeUses how often a druid can use Wild Shape between two Long Rests, before what a Short Rest gives back
 * @param unarmoredMovementFt how much faster a monk without armor and Shield is, in feet
 * @param favoredEnemyUses how often a ranger casts Hunter's Mark without a spell slot between two Long Rests
 */
public record BuildProgression(
        int rageUses, int rageDamageBonus, int sneakAttackDice, int extraAttacks, int martialArtsDie, int wildShapeUses,
        int unarmoredMovementFt, int favoredEnemyUses) {

    public static final BuildProgression NONE = new BuildProgression(0, 0, 0, 0, 0, 0, 0, 0);

    /** The values of a class that is neither a monk, a druid nor a ranger. */
    public BuildProgression(int rageUses, int rageDamageBonus, int sneakAttackDice, int extraAttacks) {
        this(rageUses, rageDamageBonus, sneakAttackDice, extraAttacks, 0, 0, 0, 0);
    }
}
