package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.content.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.build.HeroFidelity;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * What the answer says of the class features of a hero: the gaps of the table, in its words. No gap is said twice: a row
 * whose {@code with} names another row the hero has a gap in is left out.
 *
 * <p>For a hero whose spells a person chose, the rows about a list the person named step aside, from the entries, the
 * line and the tier alike, and what the chosen spells lack is said in their place. With the prepared spells named these
 * are the rows about spellcasting, Magical Secrets and Words of Creation; with the Magical Discoveries named, theirs; with a spell
 * named for Mystic Arcanum, that one. A table of a
 * subclass's spells always steps aside, as each of its spells has an entry of its own. The Ranger's row about spell
 * slots always stays, as no choice of spells changes it.
 *
 * <p>The feats and the magic items a person named are judged by the same rule, and each has an entry. With the feat of
 * level 19 named, the row of the Epic Boon steps aside.
 *
 * <p>Each trait of a species a person named has an entry too. A trait is never a big gap, and one that is played adds
 * nothing to what the hero has played.
 */
final class FidelityReport {

    private static final String FEATURE = "feature";
    private static final String EPIC_BOON = "-epic-boon";
    private static final String SPELLCASTING = "-spellcasting";
    private static final String PACT_MAGIC = "warlock-pact-magic";
    private static final String RANGER_SPELLCASTING = "ranger-spellcasting";
    private static final String MAGICAL_SECRETS = "bard-magical-secrets";
    private static final String MAGICAL_DISCOVERIES = "lore-magical-discoveries";
    private static final String WORDS_OF_CREATION = "bard-words-of-creation";
    private static final String MYSTIC_ARCANUM = "warlock-mystic-arcanum";

    /** Chosen spells, feats or items are a big gap if at least this part of them is not played: a third. */
    private static final int BIG_PART = 3;

    private FidelityReport() {}

    /**
     * The spells a person chose, as far as they change what is said of the class features.
     *
     * @param prepared whether the person named the prepared spells
     * @param discoveries whether the person named the Magical Discoveries
     * @param arcanum whether the person named a spell for Mystic Arcanum
     * @param counted how many spells the lists that the person named hold
     * @param unplayed how many of those are not played
     * @param entries the entry for the spells as a whole and one for each spell
     */
    record Chosen(boolean prepared, boolean discoveries, boolean arcanum, int counted, int unplayed, List<HeroView.Graded> entries) {}

    /**
     * The background and feats a person named, as far as they change what is said of the hero.
     *
     * @param epicBoonNamed whether the person named the feat of level 19, so that nothing is missing there
     * @param entries one entry for each feat named
     */
    record Feats(boolean epicBoonNamed, List<HeroView.Graded> entries) {

        static final Feats NONE = new Feats(false, List.of());
    }

    /**
     * The magic items a person named, as far as they change what is said of the hero.
     *
     * @param entries one entry for each item named
     */
    record Items(List<HeroView.Graded> entries) {

        static final Items NONE = new Items(List.of());
    }

    /**
     * The traits of the species a person named.
     *
     * @param entries one entry for each trait the hero has
     */
    record Traits(List<HeroView.Graded> entries) {

        static final Traits NONE = new Traits(List.of());
    }

    /** What a person named for a hero besides its spells. */
    record Named(Feats feats, Items items, Traits traits) {}

    /** The fidelity of a hero who chose no spells, no items and no species. */
    static HeroView.Fidelity of(HeroFidelity features, Feats feats) {
        return of(features, new Named(feats, Items.NONE, Traits.NONE));
    }

    /** The fidelity of a hero who chose no spells. */
    static HeroView.Fidelity of(HeroFidelity features, Named named) {
        Feats feats = named.feats();
        Items items = named.items();
        HeroFidelity judged = features.instead(
                row -> saidByFeats(row, feats), instead(feats), instead(items.entries(), "magic item"),
                instead(named.traits()));
        return fidelity(judged, entriesOf(named, List.of()));
    }

    /** The fidelity of a hero whose spells a person chose. */
    static HeroView.Fidelity of(HeroFidelity features, Named named, Chosen chosen) {
        Feats feats = named.feats();
        Items items = named.items();
        Predicate<FeatureFidelity> aside = row -> saidByFeats(row, feats) || saidBySpells(row, chosen);
        HeroFidelity judged = features.instead(
                aside, instead(feats), instead(items.entries(), "magic item"), instead(named.traits()),
                instead(features, aside, chosen));
        return fidelity(judged, entriesOf(named, chosen.entries()));
    }

    /** The entries of what was chosen, in their order: feats, items, traits and then spells. */
    private static List<HeroView.Graded> entriesOf(Named named, List<HeroView.Graded> spells) {
        return Stream.of(named.feats().entries(), named.items().entries(), named.traits().entries(), spells)
                .flatMap(List::stream)
                .toList();
    }

    /** What the traits add to the line and the tier: never a big gap, and nothing to what is played. */
    private static HeroFidelity.Instead instead(Traits traits) {
        return new HeroFidelity.Instead(null, traits.entries().stream().anyMatch(FidelityReport::misses), 0);
    }

    /** The features that are left and then what was chosen, under the line and tier drawn from both. */
    private static HeroView.Fidelity fidelity(HeroFidelity judged, List<HeroView.Graded> chosen) {
        List<HeroView.Graded> entries = new ArrayList<>(entries(judged));
        entries.addAll(chosen);
        return new HeroView.Fidelity(judged.tier().code(), judged.text(), List.copyOf(entries));
    }

    /** What the named feats add to the line and the tier. */
    private static HeroFidelity.Instead instead(Feats feats) {
        return instead(feats.entries(), "feat");
    }

    /** What named things add to the line and the tier, counted by their grade: none of them is a big thing played. */
    private static HeroFidelity.Instead instead(List<HeroView.Graded> entries, String thing) {
        int unplayed = (int) entries.stream()
                .filter(entry -> SpellGrade.NOT_PLAYED.code().equals(entry.grade()))
                .count();
        return new HeroFidelity.Instead(missedMost(unplayed, entries.size(), thing),
                entries.stream().anyMatch(FidelityReport::misses), 0);
    }

    /**
     * What the chosen spells add to the line and the tier. They add no big gap to a Ranger, whose row about the slots
     * says it. The row about the prepared spells, once aside, still counts as played if a chosen spell is played.
     */
    private static HeroFidelity.Instead instead(HeroFidelity features, Predicate<FeatureFidelity> aside, Chosen chosen) {
        boolean slotsMissing = features.held().stream().anyMatch(row -> RANGER_SPELLCASTING.equals(row.slug()));
        String missedMost = slotsMissing ? null : missedMost(chosen.unplayed(), chosen.counted(), "spell");
        boolean missedLess = chosen.entries().stream().anyMatch(FidelityReport::misses);
        boolean preparedAside = features.held().stream().anyMatch(row -> aboutPrepared(row) && aside.test(row));
        int played = preparedAside && chosen.counted() > chosen.unplayed() ? 1 : 0;
        return new HeroFidelity.Instead(missedMost, missedLess, played);
    }

    /** The name of the big gap that chosen things make, or null if too few of them are missing for one. */
    private static String missedMost(int unplayed, int counted, String thing) {
        if (unplayed == 0 || BIG_PART * unplayed < counted) {
            return null;
        }
        if (unplayed < counted) {
            return unplayed + " of the " + counted + " chosen " + thing + "s";
        }
        return switch (counted) {
            case 1 -> "the only chosen " + thing;
            case 2 -> "both chosen " + thing + "s";
            default -> "all " + counted + " chosen " + thing + "s";
        };
    }

    private static boolean misses(HeroView.Graded entry) {
        return !SpellGrade.FULL.code().equals(entry.grade()) && !SpellGrade.NO_EFFECT.code().equals(entry.grade());
    }

    private static boolean saidByFeats(FeatureFidelity row, Feats feats) {
        return feats.epicBoonNamed() && row.slug().endsWith(EPIC_BOON);
    }

    private static boolean saidBySpells(FeatureFidelity row, Chosen chosen) {
        String slug = row.slug();
        return HeroFidelity.SUBCLASS_SPELLS.contains(slug)
                || chosen.prepared() && (aboutPrepared(row) || MAGICAL_SECRETS.equals(slug) || WORDS_OF_CREATION.equals(slug))
                || chosen.discoveries() && MAGICAL_DISCOVERIES.equals(slug)
                || chosen.arcanum() && MYSTIC_ARCANUM.equals(slug);
    }

    private static boolean aboutPrepared(FeatureFidelity row) {
        String slug = row.slug();
        return PACT_MAGIC.equals(slug) || slug.endsWith(SPELLCASTING) && !RANGER_SPELLCASTING.equals(slug);
    }

    private static List<HeroView.Graded> entries(HeroFidelity features) {
        Set<String> slugs = features.gaps().stream().map(FeatureFidelity::slug).collect(Collectors.toSet());
        return features.gaps().stream()
                .filter(row -> row.with() == null || !slugs.contains(row.with()))
                .map(row -> new HeroView.Graded(
                        FEATURE, row.name(), HeroView.Source.STANDARD.code(), row.grade().code(), row.text()))
                .toList();
    }
}
