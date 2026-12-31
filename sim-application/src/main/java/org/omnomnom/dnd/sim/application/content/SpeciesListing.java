package org.omnomnom.dnd.sim.application.content;

import java.util.Arrays;
import java.util.List;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesRules;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesTrait;

/**
 * The species as heroes of one class and level may name them. Every grade and sentence comes from {@link SpeciesRules},
 * which the answer about a hero asks too.
 */
final class SpeciesListing {

    private SpeciesListing() {}

    static List<ContentService.SpeciesView> of(SpeciesRules rules) {
        return Arrays.stream(Species.values()).map(species -> view(species, rules)).toList();
    }

    /** A trait that reads the same whichever option is picked stands with the species, any other with its option. */
    private static ContentService.SpeciesView view(Species species, SpeciesRules rules) {
        List<SpeciesOption> options = species.options();
        List<List<SpeciesTrait>> listed = options.isEmpty()
                ? List.of(rules.listed(species, null))
                : options.stream().map(option -> rules.listed(species, option)).toList();
        List<SpeciesTrait> shared = listed.getFirst().stream()
                .filter(trait -> listed.stream().allMatch(traits -> traits.contains(trait)))
                .toList();
        List<ContentService.SpeciesOptionView> picks = options.stream()
                .map(option -> new ContentService.SpeciesOptionView(option.code(), option.title(),
                        views(rules.listed(species, option).stream().filter(trait -> !shared.contains(trait)).toList())))
                .toList();
        return new ContentService.SpeciesView(species.code(), species.title(), species.speedFt(),
                species.optionName().orElse(null), picks, views(shared));
    }

    private static List<ContentService.SpeciesTraitView> views(List<SpeciesTrait> traits) {
        return traits.stream()
                .map(trait -> new ContentService.SpeciesTraitView(trait.name(),
                        trait.fromLevel() > 1 ? trait.fromLevel() : null, trait.grade(), trait.text()))
                .toList();
    }
}
