package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.content.feature.GiftOfAHit;
import org.omnomnom.dnd.sim.domain.content.feature.HellishRebukeFeature;
import org.omnomnom.dnd.sim.domain.content.feature.HeroicInspirationFeature;
import org.omnomnom.dnd.sim.domain.content.feature.HillsTumbleFeature;
import org.omnomnom.dnd.sim.domain.content.feature.LuckFeature;
import org.omnomnom.dnd.sim.domain.content.feature.PowerfulBuildFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessEnduranceFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SaveAdvantageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StonesEnduranceFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StormsThunderFeature;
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

    private static final int HELLISH_REBUKE_LEVEL = 3;

    private SpeciesLayer() {}

    static CombatantSpec lay(CombatantSpec hero, SpeciesChoice choice) {
        List<FeatureFactory> features = new ArrayList<>();
        List<ResourceSpec> pools = new ArrayList<>(hero.resources());
        traits(choice, hero, features, pools);
        List<FeatureFactory> all = new ArrayList<>(hero.features());
        all.addAll(features);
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

    private static void traits(SpeciesChoice choice, CombatantSpec hero, List<FeatureFactory> features, List<ResourceSpec> pools) {
        switch (choice.species()) {
            case DWARF -> features.add(shared(against("dwarven-resilience", Condition.POISONED)));
            case ELF -> features.add(shared(against("fey-ancestry", Condition.CHARMED)));
            case GNOME -> features.add(shared(
                    new SaveAdvantageFeature("gnomish-cunning", Set.of(), EnumSet.of(Ability.INT, Ability.WIS, Ability.CHA))));
            case GOLIATH -> {
                features.add(shared(new PowerfulBuildFeature()));
                ancestry(choice.picked()).ifPresent(gift -> {
                    features.add(gift);
                    pools.add(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, CoreRules.proficiencyBonus(hero.level())));
                });
            }
            case HALFLING -> {
                features.add(shared(against("brave", Condition.FRIGHTENED)));
                features.add(shared(new LuckFeature()));
            }
            case HUMAN -> {
                features.add(shared(new HeroicInspirationFeature()));
                pools.add(ResourceSpec.longRest(ResourceIds.HEROIC_INSPIRATION, 1));
            }
            case ORC -> {
                features.add(shared(new RelentlessEnduranceFeature()));
                pools.add(ResourceSpec.longRest(ResourceIds.RELENTLESS_ENDURANCE, 1));
            }
            case TIEFLING -> {
                if (choice.picked() == SpeciesOption.INFERNAL && hero.level() >= HELLISH_REBUKE_LEVEL) {
                    features.add(shared(new HellishRebukeFeature(spellSaveDc(hero))));
                    pools.add(ResourceSpec.longRest(HellishRebukeFeature.ID, 1));
                }
            }
            case DRAGONBORN -> {
                // Its one played trait is the Resistance, which stands among the damage responses.
            }
        }
    }

    /** The goliath's gift of Giant Ancestry, where it is played. */
    private static Optional<FeatureFactory> ancestry(SpeciesOption gift) {
        return switch (gift) {
            case FIRES_BURN -> Optional.of(GiftOfAHit::firesBurn);
            case FROSTS_CHILL -> Optional.of(GiftOfAHit::frostsChill);
            case HILLS_TUMBLE -> Optional.of(shared(new HillsTumbleFeature()));
            case STONES_ENDURANCE -> Optional.of(shared(new StonesEnduranceFeature()));
            case STORMS_THUNDER -> Optional.of(shared(new StormsThunderFeature()));
            default -> Optional.empty();
        };
    }

    /**
     * The difficulty of the saves against the spells of a lineage or legacy: by the ability of the hero's class where it
     * casts spells, and else by the best of Intelligence, Wisdom and Charisma, which a species lets its member choose.
     */
    private static int spellSaveDc(CombatantSpec hero) {
        int ability = hero.spellcasting() != null
                ? hero.abilities().modifier(hero.spellcasting().ability())
                : Math.max(hero.abilities().modifier(Ability.CHA),
                        Math.max(hero.abilities().modifier(Ability.INT), hero.abilities().modifier(Ability.WIS)));
        return 8 + CoreRules.proficiencyBonus(hero.level()) + ability;
    }

    private static FeatureFactory shared(Feature stateless) {
        return FeatureFactory.shared(stateless);
    }

    private static Feature against(String id, Condition condition) {
        return new SaveAdvantageFeature(id, Set.of(condition), Set.of());
    }
}
