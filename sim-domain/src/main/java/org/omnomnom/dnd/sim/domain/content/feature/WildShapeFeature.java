package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;

/**
 * Wild Shape (Druid). For a Bonus Action and a use of the feature the druid takes the form of a Beast, and "gain[s] a number
 * of Temporary Hit Points equal to [its] Druid level". It fights with the Beast's stat block and casts nothing ({@link
 * Combatant#enterForm}); what it concentrates on goes on. "You stay in that form ... until you use Wild Shape again, have the
 * Incapacitated condition, or die": the form outlasts the Temporary Hit Points, and they outlast the form.
 *
 * <p>Not played: the other forms a druid knows (it has the one that attacks best), and that a form lasts hours, from one
 * fight into the next.
 */
public final class WildShapeFeature implements Feature {

    private final CombatantSpec beast;
    private final int druidLevel;

    /**
     * @param beast the stat block of the Beast the druid takes the form of
     * @param druidLevel the hero's levels as a druid
     */
    public WildShapeFeature(CombatantSpec beast, int druidLevel) {
        this.beast = beast;
        this.druidLevel = druidLevel;
    }

    @Override
    public String id() {
        return "wild-shape";
    }

    @Override
    public Optional<CombatantSpec> formToTake(Combatant self) {
        return self.resourceCount(ResourceIds.WILD_SHAPE) > 0 ? Optional.of(beast) : Optional.empty();
    }

    @Override
    public boolean takeForm(Combatant self) {
        if (!self.spendResource(ResourceIds.WILD_SHAPE)) {
            return false;
        }
        self.enterForm(beast);
        self.grantTempHp(druidLevel);
        return true;
    }

    @Override
    public void onIncapacitated(Combatant self) {
        self.clearForm();
    }
}
