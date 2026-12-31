package org.omnomnom.dnd.sim.application.content;

import java.util.Arrays;
import java.util.List;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesRules;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesTrait;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;

/**
 * The species as heroes of one class and level may name them. Every grade and sentence comes from {@link SpeciesRules},
 * which the answer about a hero asks too.
 */
final class SpeciesListing {

    private SpeciesListing() {}

    /** @param wizardCantrips the Wizard spell list's cantrips, of which a high elf names one */
    static List<ContentService.SpeciesView> of(SpeciesRules rules, List<SpellEntry> wizardCantrips) {
        List<ContentService.SpeciesCantripView> cantrips = wizardCantrips.stream()
                .map(cantrip -> new ContentService.SpeciesCantripView(cantrip.slug(), cantrip.name(), rules.cantripGrade(cantrip)))
                .toList();
        return Arrays.stream(Species.values()).map(species -> view(species, rules, cantrips)).toList();
    }

    /** A trait that reads the same whichever option is picked stands with the species, any other with its option. */
    private static ContentService.SpeciesView view(
            Species species, SpeciesRules rules, List<ContentService.SpeciesCantripView> cantrips) {
        List<SpeciesOption> options = species.options();
        List<List<SpeciesTrait>> listed = options.isEmpty()
                ? List.of(rules.listed(species, null))
                : options.stream().map(option -> rules.listed(species, option)).toList();
        List<SpeciesTrait> shared = listed.getFirst().stream()
                .filter(trait -> listed.stream().allMatch(traits -> traits.contains(trait)))
                .toList();
        List<ContentService.SpeciesOptionView> picks = options.stream()
                .map(option -> new ContentService.SpeciesOptionView(option.code(), option.title(), ownSpeedFt(species, option),
                        views(rules.listed(species, option).stream().filter(trait -> !shared.contains(trait)).toList()),
                        option == SpeciesOption.HIGH_ELF ? cantrips : null))
                .toList();
        return new ContentService.SpeciesView(species.code(), species.title(), species.speedFt(),
                species.optionName().orElse(null), picks, views(shared));
    }

    /** The Speed of an option that is not that of its species; null for any other. */
    private static Integer ownSpeedFt(Species species, SpeciesOption option) {
        int speed = new SpeciesChoice(species, option).speedFt();
        return speed == species.speedFt() ? null : speed;
    }

    private static List<ContentService.SpeciesTraitView> views(List<SpeciesTrait> traits) {
        return traits.stream()
                .map(trait -> new ContentService.SpeciesTraitView(trait.name(),
                        trait.fromLevel() > 1 ? trait.fromLevel() : null, trait.grade(), trait.text()))
                .toList();
    }
}
