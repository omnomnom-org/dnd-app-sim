package org.omnomnom.dnd.sim.domain.combat;

import java.util.Set;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * How a creature that would drop to 0 Hit Points stays up: most by a Constitution save (Undead Fortitude, Relentless Rage).
 *
 * @param name what the log calls it; null when the log does not name it
 * @param dc of the save; of no account without one
 * @param hitPoints what its Hit Points are once it stays up
 * @param needsSave whether it stays up only after a successful save
 */
public record LastStand(String name, int dc, int hitPoints, boolean needsSave) {

    /** One that hangs on a Constitution save. */
    public LastStand(String name, int dc, int hitPoints) {
        this(name, dc, hitPoints, true);
    }

    /** One that asks for no save: the creature stays up. */
    public static LastStand unfailing(String name, int hitPoints) {
        return new LastStand(name, 0, hitPoints, false);
    }

    /** What a person is told it is: the one that the log does not name is a monster's Undead Fortitude. */
    String shown() {
        return name != null ? name : "Undead Fortitude";
    }

    /**
     * Whether the damage that is left when the creature is at 0 Hit Points comes to its Hit Point maximum, which kills it
     * outright. Hit Points lost without damage never do.
     *
     * @param types what kinds of damage are in {@code dealt}; none when the Hit Points are lost without damage
     */
    public static boolean diesOutright(Combatant self, int dealt, Set<DamageType> types) {
        return !types.isEmpty() && dealt - self.hp() - self.tempHp() >= self.maxHp();
    }
}
