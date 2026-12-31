package org.omnomnom.dnd.sim.domain.content.build;

import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * A hero as far as what an item does for it depends on the hero: {@link ClassKit#wearing} makes it.
 *
 * @param hasSpellAttack it has a spell or cantrip that makes an attack roll
 * @param sheet its scores are those of a sheet the person gave
 */
public record Wearing(Arms arms, Worn worn, Scores scores, boolean hasSpellAttack, boolean sheet) {

    /**
     * What a hero holds and carries.
     *
     * @param weapon the main weapon
     * @param twoHanded it is held in both hands
     * @param second the weapon beside it; null for none
     */
    public record Arms(WeaponInfo weapon, boolean twoHanded, SecondWeapon second) {}

    /**
     * What a hero has on.
     *
     * @param bare what it would wear with no item at all; null for none
     * @param without what it would wear with the scores its items give but no item that is its armor or changes it; null
     *     for none
     * @param armor what it wears; null for none
     * @param named the armor is one the person named
     * @param shield it carries a shield, an item's counted in
     * @param shieldDeclined the person said it carries none
     */
    public record Worn(ArmorInfo bare, ArmorInfo without, ArmorInfo armor, boolean named, boolean shield, boolean shieldDeclined) {}

    /**
     * A hero's scores on the way to those it fights with.
     *
     * @param own without any item
     * @param raised with what the manuals and tomes add
     * @param worn with the belts and the other items that set a score
     */
    public record Scores(AbilityScores own, AbilityScores raised, AbilityScores worn) {}
}
