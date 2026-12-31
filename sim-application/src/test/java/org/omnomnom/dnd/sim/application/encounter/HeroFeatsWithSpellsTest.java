package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** A hero who names feats and spells at once: the answer tells of both, and its entries keep their order. */
class HeroFeatsWithSpellsTest {

    /** The entries of the class features come first, then those of the feats, then those of the spells. */
    private static final List<String> ORDER = List.of("feature", "feat", "spell");

    private static final String ALERT = "alert";
    private static final String SKILLED = "skilled";

    private static ContentCatalogs catalogs;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source);
        }
    }

    private static HeroView view(int level, BuildClass c, SpellPicks picks) {
        List<PartyMemberSpec.FeatPick> feats = List.of(feat(ALERT), feat(SKILLED));
        PartyMemberSpec.Hero hero = new PartyMemberSpec.Hero(null, null, level, null, null, GenomeInput.of(c),
                List.of(new PartyMemberSpec.SpellsChoice(null, picks)), null, feats, null, List.of(), null);
        return HeroResolver.resolve(hero, "hero", "party[0]", catalogs.heroes(level).martial()).view();
    }

    private static PartyMemberSpec.FeatPick feat(String slug) {
        return new PartyMemberSpec.FeatPick(slug, "other", null, null, List.of(), null, null);
    }

    /** The names of the entries that tell of what was chosen, after those of the class features. */
    private static List<String> chosen(HeroView view) {
        return view.fidelity().entries().stream()
                .filter(entry -> !"feature".equals(entry.of()))
                .map(HeroView.Graded::name)
                .toList();
    }

    private static void assertBothStandInOrder(HeroView view) {
        assertThat(view.feats()).extracting(HeroView.FeatEntry::feat).startsWith(ALERT, SKILLED);
        assertThat(view.fidelity().entries())
                .extracting(HeroView.Graded::of)
                .containsSubsequence(ORDER)
                .isSortedAccordingTo(Comparator.comparingInt(ORDER::indexOf));
    }

    @Test
    void aWarlockWithFeatsAndAnArcanum() {
        HeroView view = view(13, BuildClass.WARLOCK, new SpellPicks(null, null, null, List.of("finger-of-death")));

        assertBothStandInOrder(view);
        assertThat(view.spells().getFirst().mysticArcanum()).containsExactly("finger-of-death");
        assertThat(chosen(view)).startsWith(ALERT, SKILLED, "spells", "finger-of-death");
    }

    @Test
    void aClericWithFeatsAndNamedHeals() {
        HeroView view = view(17, BuildClass.CLERIC, new SpellPicks(null, List.of("heal", "mass-heal"), null));

        assertBothStandInOrder(view);
        assertThat(view.spells().getFirst().prepared()).containsExactly("heal", "mass-heal");
        assertThat(chosen(view)).startsWith(ALERT, SKILLED, "spells", "heal", "mass-heal");
    }
}
