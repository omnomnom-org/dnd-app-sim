package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.content.feature.FiresBurnFeature;
import org.omnomnom.dnd.sim.domain.content.feature.HeroicInspirationFeature;
import org.omnomnom.dnd.sim.domain.content.feature.LuckFeature;
import org.omnomnom.dnd.sim.domain.content.feature.PowerfulBuildFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessEnduranceFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SaveAdvantageFeature;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.CoreRules;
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

    static CombatantSpec lay(CombatantSpec hero, SpeciesChoice choice) {
        List<Feature> features = new ArrayList<>();
        List<ResourceSpec> pools = new ArrayList<>(hero.resources());
        traits(choice, hero.level(), features, pools);
        List<FeatureFactory> all = new ArrayList<>(hero.features());
        features.forEach(feature -> all.add(FeatureFactory.shared(feature)));
        return hero.toBuilder()
                .maxHp(hero.maxHp() + (choice.species() == Species.DWARF ? hero.level() : 0))
                .speedFt(hero.speedFt() + choice.extraSpeedFt())
                .damageResponses(responses(hero, choice))
                .features(all)
                .resources(pools)
                .build();
    }

    /** The hero's own responses and the Resistance of its species, which adds nothing to one it has already. */
    private static Map<DamageType, DamageResponse> responses(CombatantSpec hero, SpeciesChoice choice) {
        Map<DamageType, DamageResponse> responses = new EnumMap<>(DamageType.class);
        responses.putAll(hero.damageResponses());
        choice.resistance().ifPresent(type -> responses.putIfAbsent(type, DamageResponse.RESISTANT));
        return responses;
    }

    private static void traits(SpeciesChoice choice, int level, List<Feature> features, List<ResourceSpec> pools) {
        switch (choice.species()) {
            case DWARF -> features.add(against("dwarven-resilience", Condition.POISONED));
            case ELF -> features.add(against("fey-ancestry", Condition.CHARMED));
            case GNOME -> features.add(
                    new SaveAdvantageFeature("gnomish-cunning", Set.of(), EnumSet.of(Ability.INT, Ability.WIS, Ability.CHA)));
            case GOLIATH -> {
                features.add(new PowerfulBuildFeature());
                if (choice.option() == SpeciesOption.FIRES_BURN) {
                    features.add(new FiresBurnFeature());
                    pools.add(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, CoreRules.proficiencyBonus(level)));
                }
            }
            case HALFLING -> {
                features.add(against("brave", Condition.FRIGHTENED));
                features.add(new LuckFeature());
            }
            case HUMAN -> {
                features.add(new HeroicInspirationFeature());
                pools.add(ResourceSpec.longRest(ResourceIds.HEROIC_INSPIRATION, 1));
            }
            case ORC -> {
                features.add(new RelentlessEnduranceFeature());
                pools.add(ResourceSpec.longRest(ResourceIds.RELENTLESS_ENDURANCE, 1));
            }
            case DRAGONBORN, TIEFLING -> {
                // Their one played trait is the Resistance, which stands among the damage responses.
            }
        }
    }

    private static Feature against(String id, Condition condition) {
        return new SaveAdvantageFeature(id, Set.of(condition), Set.of());
    }
}
