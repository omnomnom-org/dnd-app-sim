package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Size;

/**
 * An engine-ready monster, independent of placement. Immutable, so one template spawns any number of fights.
 *
 * @param legendaryActions legendary actions per round; 0 for a monster with no legendary option the engine plays
 * @param creatureType the creature type in lower case; null if the seed gives none
 * @param demon whether its stat block shows it to be a demon ({@link MonsterCompiler#DEMONIC_RESTORATION})
 * @param conditionImmunities conditions the monster can never have
 * @param routines the ways the monster may spend its Attack action; empty only for a monster without attacks
 * @param legendaryOptions what a legendary action may be spent on, each an attack or a save action
 * @param features the traits the engine plays (Regeneration)
 * @param fidelity how much of the stat block is modelled
 * @param saveActions the actions and bonus actions that force saving throws (a breath weapon, a roar), in the
 *     transcription's order (the seed's sort order, in which the sections come interleaved). Those that cost a
 *     legendary action are among the {@code legendaryOptions}
 * @param specialMoves the actions and bonus actions that move it (a charge, a teleport), in the transcription's order
 * @param selfSpells the spells of its action Spellcasting that it casts on itself, at will
 * @param size its size, the larger one where the stat block names two; a spawned monster does not have it yet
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
        int legendaryActions,
        String creatureType,
        boolean demon,
        Set<Condition> conditionImmunities,
        List<AttackRoutine> routines,
        List<LegendaryOption> legendaryOptions,
        List<FeatureFactory> features,
        MonsterFidelity fidelity,
        List<SaveAction> saveActions,
        List<SpecialMove> specialMoves,
        List<SelfSpell> selfSpells,
        Size size) {

    public MonsterTemplate {
        saveBonuses = Map.copyOf(saveBonuses);
        damageResponses = Map.copyOf(damageResponses);
        attacks = List.copyOf(attacks);
        conditionImmunities = conditionImmunities.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(conditionImmunities));
        routines = List.copyOf(routines);
        legendaryOptions = List.copyOf(legendaryOptions);
        features = List.copyOf(features);
        saveActions = List.copyOf(saveActions);
        specialMoves = List.copyOf(specialMoves);
        selfSpells = List.copyOf(selfSpells);
    }

    /**
     * How many attacks its Attack action makes at most, and none for a monster without attacks. A part of a routine that is
     * always a save action ("and uses Constrict") is none.
     */
    public int attacksPerTurn() {
        return routines.stream().mapToInt(r -> (int) r.slots().stream().filter(s -> !s.options().isEmpty()).count()).max().orElse(0);
    }

    /** How many parts its longest routine has, attacks and save actions alike: what its Attack action pays for. */
    int longestRoutine() {
        return routines.stream().mapToInt(r -> r.slots().size()).max().orElse(0);
    }
}
