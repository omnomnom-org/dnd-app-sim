package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.content.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.build.HeroFidelity;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * What the answer says of the class features of a hero: the gaps of the table, in its words. No gap is said twice: a row
 * whose {@code with} names another row the hero has a gap in is left out, and so is, for a hero whose spells a person
 * chose, a row the entries of the spells say, or make untrue.
 */
final class FidelityReport {

    private static final String FEATURE = "feature";
    private static final String SPELLCASTING = "-spellcasting";
    private static final String PACT_MAGIC = "warlock-pact-magic";
    /** Its row is about the Ranger's slots, which no choice of spells changes. */
    private static final String RANGER_SPELLCASTING = "ranger-spellcasting";
    /** The name of the row a full caster has from level 7; untrue of a hero that holds such a spell. */
    private static final String ABOVE_LEVEL_THREE = "Spells above level 3";
    private static final String MAGICAL_SECRETS = "bard-magical-secrets";
    private static final String MAGICAL_DISCOVERIES = "lore-magical-discoveries";
    /** The tables of spells a subclass always has prepared; each of their spells has an entry of its own. */
    private static final Set<String> SUBCLASS_SPELLS = Set.of("life-domain-spells", "devotion-oath-of-devotion-spells",
            "fiend-patron-fiend-spells", "draconic-sorcery-draconic-spells");

    private FidelityReport() {}

    /**
     * The spells a person chose, as far as they change what is said of the class features.
     *
     * @param prepared whether the person named the prepared spells
     * @param discoveries whether the person named the Magical Discoveries
     * @param aboveLevelThree whether the hero holds a spell above level 3
     * @param entries the entry for the spells as a whole and one for each spell
     */
    record Chosen(boolean prepared, boolean discoveries, boolean aboveLevelThree, List<HeroView.Graded> entries) {}

    /** The fidelity of a hero who chose no spells. */
    static HeroView.Fidelity of(HeroFidelity features) {
        return new HeroView.Fidelity(features.tier().code(), features.text(), entries(features, row -> true));
    }

    /** The fidelity of a hero whose spells a person chose; the tier stays that of the class features. */
    static HeroView.Fidelity of(HeroFidelity features, Chosen chosen) {
        List<HeroView.Graded> entries = new ArrayList<>(entries(features, row -> !saidBySpells(row, chosen)));
        entries.addAll(chosen.entries());
        List<String> mostMissed = features.gaps().stream()
                .filter(row -> row.gap() == FeatureFidelity.Weight.MAIN)
                .map(FeatureFidelity::name)
                .filter(name -> !(chosen.aboveLevelThree() && ABOVE_LEVEL_THREE.equals(name)))
                .toList();
        boolean anyGap = entries.stream().anyMatch(entry -> !SpellGrade.FULL.code().equals(entry.grade())
                && !SpellGrade.NO_EFFECT.code().equals(entry.grade()));
        return new HeroView.Fidelity(features.tier().code(), HeroFidelity.textOf(mostMissed, anyGap), List.copyOf(entries));
    }

    private static boolean saidBySpells(FeatureFidelity row, Chosen chosen) {
        String slug = row.slug();
        boolean whole = slug.equals(PACT_MAGIC) || slug.endsWith(SPELLCASTING) && !slug.equals(RANGER_SPELLCASTING);
        return whole
                || SUBCLASS_SPELLS.contains(slug)
                || chosen.prepared() && slug.equals(MAGICAL_SECRETS)
                || chosen.discoveries() && slug.equals(MAGICAL_DISCOVERIES);
    }

    private static List<HeroView.Graded> entries(HeroFidelity features, Predicate<FeatureFidelity> shown) {
        Set<String> slugs = features.gaps().stream().map(FeatureFidelity::slug).collect(Collectors.toSet());
        return features.gaps().stream()
                .filter(row -> row.with() == null || !slugs.contains(row.with()))
                .filter(shown)
                .map(row -> new HeroView.Graded(
                        FEATURE, row.name(), HeroView.Source.STANDARD.code(), row.grade().code(), row.text()))
                .toList();
    }
}
