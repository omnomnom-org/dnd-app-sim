package org.omnomnom.dnd.sim.domain.combat;

/**
 * What a creature knows of a weapon that somebody else bears. Nothing shows that a weapon is magic: a creature learns it
 * by being hit with it, each for itself, and until then reckons with the weapon as a plain one.
 */
public final class WeaponKnowledge {

    private WeaponKnowledge() {}

    /**
     * How much of the weapon's attack roll and damage {@code observer} does not know of: its magic bonus, or 0 for a
     * weapon without one, for a bearer on the observer's side, and once the weapon has hit the observer.
     */
    public static int unseenBonus(Combatant bearer, AttackProfile weapon, Combatant observer) {
        int bonus = weapon.magicBonus();
        return bonus == 0 || bearer.side() == observer.side() || observer.knowsMagicOf(bearer, weapon) ? 0 : bonus;
    }
}
