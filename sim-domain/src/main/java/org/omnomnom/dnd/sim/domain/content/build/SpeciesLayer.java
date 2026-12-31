package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * What a species lays over a finished hero: Hit Points, Speed, Resistance, traits and their uses. The class is built first, as
 * it is without a species, so that nothing of the hero moves but what its traits give it. Its features come after those of the
 * class, which are asked first: a raging orc tries Relentless Rage before Relentless Endurance, and a human spends its Heroic
 * Inspiration after Indomitable.
 */
final class SpeciesLayer {

    private SpeciesLayer() {}

    /**
     * @param habits the hero's habits, which what its species adds follows like the rest of what it casts
     * @param carried what it has its hands on
     */
    static CombatantSpec lay(CombatantSpec hero, SpeciesChoice choice, HeroHabits habits, HabitCasting.Carried carried) {
        List<FeatureFactory> features = new ArrayList<>(hero.features());
        List<ResourceSpec> pools = new ArrayList<>(hero.resources());
        List<SpecialMove> moves = new ArrayList<>(hero.specialMoves());
        SpeciesTraits.add(choice, hero, features, pools);
        SpeciesActions.steps(choice, hero, moves, pools);
        SpeciesSpells.traits(choice, hero, habits.freeHands() && carried.bothHandsFull(), features, pools);
        SpellcastingSpec casting = SpeciesSpells.casting(choice, hero, pools);
        if (casting != null) {
            casting = HabitCasting.of(casting, habits, carried);
        }
        return hero.toBuilder()
                .maxHp(hero.maxHp() + (choice.species() == Species.DWARF ? hero.level() : 0))
                .speedFt(hero.speedFt() + choice.extraSpeedFt())
                .damageResponses(responses(hero, choice))
                .features(features)
                .resources(pools)
                .inPlaceOfAnAttack(SpeciesActions.breaths(hero, choice))
                .specialMoves(moves)
                .spellcasting(casting)
                .build();
    }

    /** The hero's own responses and the Resistance of its species, which adds nothing to one it has already. */
    private static Map<DamageType, DamageResponse> responses(CombatantSpec hero, SpeciesChoice choice) {
        Map<DamageType, DamageResponse> responses = new EnumMap<>(DamageType.class);
        responses.putAll(hero.damageResponses());
        choice.resistance().ifPresent(type -> responses.putIfAbsent(type, DamageResponse.RESISTANT));
        return responses;
    }
}
