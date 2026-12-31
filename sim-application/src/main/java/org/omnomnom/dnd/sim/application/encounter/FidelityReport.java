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
 * whose {@code with} names another row the hero has a gap in is left out.
 *
 * <p>For a hero whose spells a person chose, the rows about a list the person named step aside, from the entries, the
 * line and the tier alike, and what the chosen spells lack is said in their place. With the prepared spells named these
 * are the rows about spellcasting, Magical Secrets and Words of Creation; with the Magical Discoveries named, theirs; with a spell
 * named for Mystic Arcanum, that one. A table of a
 * subclass's spells always steps aside, as each of its spells has an entry of its own. The Ranger's row about spell
 * slots always stays, as no choice of spells changes it.
 */
final class FidelityReport {

    private static final String FEATURE = "feature";
    private static final String SPELLCASTING = "-spellcasting";
    private static final String PACT_MAGIC = "warlock-pact-magic";
    private static final String RANGER_SPELLCASTING = "ranger-spellcasting";
    private static final String MAGICAL_SECRETS = "bard-magical-secrets";
    private static final String MAGICAL_DISCOVERIES = "lore-magical-discoveries";
    private static final String WORDS_OF_CREATION = "bard-words-of-creation";
    private static final String MYSTIC_ARCANUM = "warlock-mystic-arcanum";

    /** A big gap is one of at least this part of the chosen spells: a third. */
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

    /** The fidelity of a hero who chose no spells. */
    static HeroView.Fidelity of(HeroFidelity features) {
        return new HeroView.Fidelity(features.tier().code(), features.text(), entries(features));
    }

    /** The fidelity of a hero whose spells a person chose. */
    static HeroView.Fidelity of(HeroFidelity features, Chosen chosen) {
        Predicate<FeatureFidelity> aside = row -> saidBySpells(row, chosen);
        HeroFidelity judged = features.instead(aside, instead(features, aside, chosen));
        List<HeroView.Graded> entries = new ArrayList<>(entries(judged));
        entries.addAll(chosen.entries());
        return new HeroView.Fidelity(judged.tier().code(), judged.text(), List.copyOf(entries));
    }

    /**
     * What the chosen spells add to the line and the tier. They add no big gap to a Ranger, whose row about the slots
     * says it. The row about the prepared spells, once aside, still counts as played if a chosen spell is played.
     */
    private static HeroFidelity.Instead instead(HeroFidelity features, Predicate<FeatureFidelity> aside, Chosen chosen) {
        boolean slotsMissing = features.held().stream().anyMatch(row -> RANGER_SPELLCASTING.equals(row.slug()));
        boolean most = !slotsMissing && chosen.unplayed() > 0 && BIG_PART * chosen.unplayed() >= chosen.counted();
        String missedMost = most ? missedMost(chosen) : null;
        boolean missedLess = chosen.entries().stream().anyMatch(FidelityReport::misses);
        boolean preparedAside = features.held().stream().anyMatch(row -> aboutPrepared(row) && aside.test(row));
        int played = preparedAside && chosen.counted() > chosen.unplayed() ? 1 : 0;
        return new HeroFidelity.Instead(missedMost, missedLess, played);
    }

    private static String missedMost(Chosen chosen) {
        if (chosen.unplayed() < chosen.counted()) {
            return chosen.unplayed() + " of the " + chosen.counted() + " chosen spells";
        }
        return switch (chosen.counted()) {
            case 1 -> "the only chosen spell";
            case 2 -> "both chosen spells";
            default -> "all " + chosen.counted() + " chosen spells";
        };
    }

    private static boolean misses(HeroView.Graded entry) {
        return !SpellGrade.FULL.code().equals(entry.grade()) && !SpellGrade.NO_EFFECT.code().equals(entry.grade());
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
