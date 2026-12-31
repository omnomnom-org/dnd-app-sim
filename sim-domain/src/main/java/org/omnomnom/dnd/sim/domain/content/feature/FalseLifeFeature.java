package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * False Life of the chthonic tiefling, cast before a fight. The SRD 5.2.1: "You gain 2d4 + 4 Temporary Hit Points." The legacy
 * gives one casting without a spell slot between Long Rests, and it is cast before the first fight that there is one for.
 */
public final class FalseLifeFeature implements Feature {

    /** The id of the feature and of the pool that holds its casting. */
    public static final String ID = "false-life";

    private static final String NAME = "False Life";
    private static final Dice ROLLED = Dice.of(2, 4);
    private static final int ADDED = 4;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public Optional<CombatEvent> beforeTheFight(Combatant self, LabeledRandom rng) {
        if (!self.canCastSpells() || !self.spendResource(ID)) {
            return Optional.empty();
        }
        self.grantTempHp(ROLLED.roll(rng.stream(self.id() + ":" + ID)) + ADDED);
        return Optional.of(new CombatEvent.SpellCast(self.id(), NAME, 1, 1, 0, 0, 0));
    }
}
