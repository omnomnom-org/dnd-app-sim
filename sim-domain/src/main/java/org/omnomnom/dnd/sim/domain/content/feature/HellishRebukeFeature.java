package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.StrikeBack;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/**
 * The Hellish Rebuke of an infernal tiefling from level 3. The SRD 5.2.1: a Reaction "in response to taking damage from a
 * creature that you can see within 60 feet of yourself"; that creature makes a Dexterity saving throw and takes 2d10 Fire
 * damage, or half as much on a success. Once between Long Rests without a spell slot, and this simulator spends no slot on
 * it: the tiefling casts it at the first damage from a creature that Fire hurts. It is a spell, so not in the form of a
 * Beast, while raging or while something bars the tiefling from casting.
 *
 * @param dc the difficulty of the save
 * @param noHandBesideWeapon whether both hands are full while the weapon is out, so that a Reaction, which frees none, cannot
 *     make the gestures; only for a hero whose habits mind its hands
 */
public record HellishRebukeFeature(int dc, boolean noHandBesideWeapon) implements Feature {

    public static final String ID = "hellish-rebuke";

    private static final int RANGE_FT = 60;

    /** A tiefling whose hands are never in the way. */
    public HellishRebukeFeature(int dc) {
        this(dc, false);
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Optional<StrikeBack> strikesBack(Combatant self, Combatant source, int distanceFt) {
        boolean handFree = !noHandBesideWeapon || !self.hasItsWeaponOut();
        boolean casts = handFree && self.canCastSpells() && !isRaging(self) && distanceFt <= RANGE_FT && Conditions.sees(self, source)
                && !source.isUnhurtBy(DamageType.FIRE) && self.spendResource(ID, 1);
        return casts
                ? Optional.of(new StrikeBack("Hellish Rebuke", Ability.DEX, dc, Dice.of(2, 10), DamageType.FIRE, true))
                : Optional.empty();
    }

    private static boolean isRaging(Combatant self) {
        return self.features().stream().anyMatch(f -> f instanceof RageFeature rage && rage.isRaging());
    }
}
