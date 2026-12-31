package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * An engine-ready monster, independent of placement. Immutable, so one template spawns any number of fights.
 *
 * @param multiattack the hand-authored Multiattack of a legacy template; empty otherwise
 * @param legendaryActions legendary actions per round
 * @param creatureType the creature type in lower case; null for a legacy template
 * @param conditionImmunities conditions the monster can never have; empty for a legacy template
 * @param routines the ways the monster may spend its Attack action; empty for a legacy template, which repeats its
 *     strongest attack
 * @param legendaryOptions the attacks a legendary action may make; empty for a legacy template
 * @param features the traits the engine plays (Regeneration); empty for a legacy template
 * @param fidelity how much of the stat block is modelled; null for a legacy template, which is not graded
 */
public record MonsterTemplate(
        String slug,
        String name,
        double cr,
        int ac,
        int maxHp,
        AbilityScores abilities,
        int speedFt,
        Map<Ability, Integer> saveBonuses,
        Map<DamageType, DamageResponse> damageResponses,
        List<AttackProfile> attacks,
        List<MultiattackEntry> multiattack,
        int legendaryActions,
        String creatureType,
        Set<Condition> conditionImmunities,
        List<AttackRoutine> routines,
        List<LegendaryOption> legendaryOptions,
        List<FeatureFactory> features,
        MonsterFidelity fidelity) {

    public MonsterTemplate {
        saveBonuses = Map.copyOf(saveBonuses);
        damageResponses = Map.copyOf(damageResponses);
        attacks = List.copyOf(attacks);
        multiattack = List.copyOf(multiattack);
        conditionImmunities = conditionImmunities.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(conditionImmunities));
        routines = List.copyOf(routines);
        legendaryOptions = List.copyOf(legendaryOptions);
        features = List.copyOf(features);
    }

    /** Multiattack as an attack name to repeat and how many times. */
    public record MultiattackEntry(String action, int count) {}

    /** How many attacks its Attack action makes: the longest routine, or the hand-authored count of a legacy template. */
    public int attacksPerTurn() {
        if (routines.isEmpty()) {
            return multiattack.stream().mapToInt(MultiattackEntry::count).sum();
        }
        return routines.stream().mapToInt(r -> r.slots().size()).max().orElseThrow();
    }
}
