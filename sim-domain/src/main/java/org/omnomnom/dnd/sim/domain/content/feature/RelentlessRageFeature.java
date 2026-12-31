package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.LastStand;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * Relentless Rage (barbarian, level 11). The seed: "If you drop to 0 Hit Points while your Rage is active and don't die outright, you
 * can make a DC 10 Constitution saving throw. If you succeed, your Hit Points instead change to a number equal to twice your Barbarian
 * level. Each time you use this feature after the first, the DC increases by 5. When you finish a Short or Long Rest, the DC resets
 * to 10." The barbarian uses it every time it can. How often it has since the last rest its resource pool counts.
 *
 * @param level the barbarian's level
 */
public record RelentlessRageFeature(int level) implements Feature {

    /** What the log calls it. */
    public static final String NAME = "Relentless Rage";

    private static final int FIRST_DC = 10;
    private static final int DC_STEP = 5;

    @Override
    public String id() {
        return ResourceIds.RELENTLESS_RAGE;
    }

    @Override
    public Optional<LastStand> saveAgainstDropping(Combatant self, int dealt, Set<DamageType> types, boolean critical) {
        int dc = FIRST_DC + DC_STEP * self.resourceSpent(ResourceIds.RELENTLESS_RAGE);
        return isRaging(self) && !diesOutright(self, dealt, types) && self.spendResource(ResourceIds.RELENTLESS_RAGE, 1)
                ? Optional.of(new LastStand(NAME, dc, 2 * level))
                : Optional.empty();
    }

    private static boolean isRaging(Combatant self) {
        return self.features().stream().anyMatch(f -> f instanceof RageFeature rage && rage.isRaging());
    }

    /** What is left of the damage at 0 Hit Points kills when it comes to the Hit Point maximum. Hit Points lost without damage never do. */
    private static boolean diesOutright(Combatant self, int dealt, Set<DamageType> types) {
        return !types.isEmpty() && dealt - self.hp() - self.tempHp() >= self.maxHp();
    }
}
