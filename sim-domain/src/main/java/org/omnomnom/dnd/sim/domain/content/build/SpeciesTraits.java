package org.omnomnom.dnd.sim.domain.content.build;

import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AdrenalineRushFeature;
import org.omnomnom.dnd.sim.domain.content.feature.HeroicInspirationFeature;
import org.omnomnom.dnd.sim.domain.content.feature.LuckFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessEnduranceFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SaveAdvantageFeature;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.CoreRules;

/** The traits of a species that are no spell and, but for the goliath's gifts, no act of the hero's own turn. */
final class SpeciesTraits {

    private SpeciesTraits() {}

    static void add(SpeciesChoice choice, CombatantSpec hero, List<FeatureFactory> features, List<ResourceSpec> pools) {
        switch (choice.species()) {
            case DWARF -> features.add(shared(against("dwarven-resilience", Condition.POISONED)));
            case ELF -> features.add(shared(against("fey-ancestry", Condition.CHARMED)));
            case GNOME -> features.add(shared(
                    new SaveAdvantageFeature("gnomish-cunning", Set.of(), EnumSet.of(Ability.INT, Ability.WIS, Ability.CHA))));
            case GOLIATH -> GiantTraits.add(choice.picked(), hero.level(), features, pools);
            case HALFLING -> {
                features.add(shared(against("brave", Condition.FRIGHTENED)));
                features.add(shared(new LuckFeature()));
            }
            case HUMAN -> {
                features.add(shared(new HeroicInspirationFeature()));
                pools.add(ResourceSpec.longRest(ResourceIds.HEROIC_INSPIRATION, 1));
            }
            case ORC -> {
                int proficiency = CoreRules.proficiencyBonus(hero.level());
                features.add(shared(new AdrenalineRushFeature(proficiency)));
                pools.add(new ResourceSpec(ResourceIds.ADRENALINE_RUSH, proficiency, Recharge.FULL, Recharge.FULL));
                features.add(shared(new RelentlessEnduranceFeature()));
                pools.add(ResourceSpec.longRest(ResourceIds.RELENTLESS_ENDURANCE, 1));
            }
            case DRAGONBORN -> pools.add(ResourceSpec.longRest(ResourceIds.BREATH_WEAPON, CoreRules.proficiencyBonus(hero.level())));
            case TIEFLING -> {
                // What a legacy brings is spells.
            }
        }
    }

    private static FeatureFactory shared(Feature stateless) {
        return FeatureFactory.shared(stateless);
    }

    private static Feature against(String id, Condition condition) {
        return new SaveAdvantageFeature(id, Set.of(condition), Set.of());
    }
}
