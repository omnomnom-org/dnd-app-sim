package org.omnomnom.dnd.sim.application.encounter;

import java.util.Optional;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.Feat;
import org.omnomnom.dnd.sim.domain.content.build.FeatChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesRules;

/** What the answer says of the species a person named: the species itself, and an entry for each trait of it. */
final class SpeciesReport {

    private static final String TRAIT = "trait";

    private SpeciesReport() {}

    /**
     * @param species the species and what was picked of its options, as the answer names them
     * @param fidelity what the traits change of what is said of the hero
     */
    record Told(HeroView.SpeciesEntry species, FidelityReport.Traits fidelity) {}

    /**
     * @param spec a hero who named a species
     * @param kit the kit of the class it is built with
     */
    static Told of(PartyMemberSpec.Hero spec, ClassKit kit) {
        SpeciesChoice choice = HeroSpeciesCheck.chosen(spec, kit.spellRules()::spell);
        Optional<String> versatile = HeroFeatCheck.choicesOf(spec).feats().stream()
                .filter(feat -> feat.from() == FeatChoice.Source.SPECIES)
                .map(FeatChoice::feat)
                .map(Feat::title)
                .findFirst();
        SpeciesRules rules = new SpeciesRules(
                spec.genome().classSlug().code(), spec.level(), kit.isCaster(), kit.holdsShield());
        HeroView.SpeciesEntry entry = new HeroView.SpeciesEntry(
                choice.species().code(),
                choice.species().title(),
                choice.option() == null ? null : choice.option().code(),
                choice.option() == null ? null : choice.option().title());
        return new Told(entry, new FidelityReport.Traits(rules.of(choice, versatile).stream()
                .map(trait -> new HeroView.Graded(
                        TRAIT, trait.name(), HeroView.Source.USER.code(), trait.grade().code(), trait.text()))
                .toList()));
    }
}
