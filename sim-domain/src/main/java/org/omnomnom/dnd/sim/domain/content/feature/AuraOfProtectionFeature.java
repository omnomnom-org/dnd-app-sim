package org.omnomnom.dnd.sim.domain.content.feature;

import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * Aura of Protection (Paladin, level 6+): every ally (and the paladin) within 10 ft adds the paladin's Charisma
 * modifier to its saving throws. The encounter collects the bonus through {@link #allySaveBonus}, so the engine
 * never needs to know this feature exists.
 *
 * <p>What later levels add is the same aura. The seed, Aura of Courage: "You and your allies have Immunity to the Frightened condition while
 * in your Aura of Protection. If a Frightened ally enters the aura, that condition has no effect on that ally while there." Aura of
 * Devotion (Oath of Devotion) says the same of Charmed.
 */
public final class AuraOfProtectionFeature implements Feature.WardsAllies {

    public static final String FEATURE_ID = "aura-of-protection";

    private static final int RANGE_FT = 10;

    private final Set<Condition> keepsOff;

    /** The aura without anything that later levels add. */
    public AuraOfProtectionFeature() {
        this(Set.of());
    }

    /** @param keepsOff the conditions that nobody in it is subject to */
    public AuraOfProtectionFeature(Set<Condition> keepsOff) {
        this.keepsOff = Set.copyOf(keepsOff);
    }

    @Override
    public String id() {
        return FEATURE_ID;
    }

    @Override
    public int allySaveBonus(Combatant self, Combatant saver, int distanceFt) {
        return distanceFt <= RANGE_FT ? self.abilityMod(Ability.CHA) : 0;
    }

    @Override
    public Set<Condition> wardsAllies(Combatant self, int distanceFt) {
        return distanceFt <= RANGE_FT ? keepsOff : Set.of();
    }

    @Override
    public Set<Condition> mayWardAllies() {
        return keepsOff;
    }
}
