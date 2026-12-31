package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.content.build.Background;
import org.omnomnom.dnd.sim.domain.content.build.Feat;
import org.omnomnom.dnd.sim.domain.core.Ability;

/**
 * The feats and backgrounds the domain knows, held against the seed. Where the SRD 5.2.1 says something else than the
 * seed, the domain follows the SRD and the difference is listed here; the seed is shared with other projects and is
 * not changed for it.
 */
class FeatSeedTest {

    /** The names that differ: the SRD writes this one with a hyphen. */
    private static final Map<String, String> NAMES = Map.of("two-weapon-fighting", "Two-Weapon Fighting");

    /** What the SRD asks for that the seed's prerequisite does not say. */
    private static final Map<Feat, Feat.Need> NEEDS = Map.of(
            Feat.ARCHERY, Feat.Need.FIGHTING_STYLE,
            Feat.DEFENSE, Feat.Need.FIGHTING_STYLE,
            Feat.GREAT_WEAPON_FIGHTING, Feat.Need.FIGHTING_STYLE,
            Feat.TWO_WEAPON_FIGHTING, Feat.Need.FIGHTING_STYLE,
            Feat.BOON_OF_SPELL_RECALL, Feat.Need.SPELLCASTING);

    /** The boons for which the SRD names fewer abilities than "one ability score of your choice". */
    private static final Map<Feat, List<Ability>> NARROWER = Map.of(
            Feat.BOON_OF_IRRESISTIBLE_OFFENSE, List.of(Ability.STR, Ability.DEX),
            Feat.BOON_OF_SPELL_RECALL, List.of(Ability.INT, Ability.WIS, Ability.CHA));

    private record SeedFeat(String slug, String name, String category, String prerequisite, int minLevel, boolean repeatable,
            String text) {}

    private static List<SeedFeat> seedFeats() throws SQLException {
        try (Connection c = SeedDatabase.open();
                Statement st = c.createStatement();
                ResultSet rows = st.executeQuery("SELECT featSlug, featName, featCategory, featPrereq, featMinLevel,"
                        + " featRepeatable, featDescription FROM Feat")) {
            List<SeedFeat> out = new ArrayList<>();
            while (rows.next()) {
                out.add(new SeedFeat(rows.getString(1), rows.getString(2), rows.getString(3), rows.getString(4), rows.getInt(5),
                        rows.getInt(6) == 1, rows.getString(7)));
            }
            return out;
        }
    }

    @Test
    void theFeatsAreThoseOfTheSeed() throws SQLException {
        List<SeedFeat> seed = seedFeats();
        assertThat(seed).hasSize(17).extracting(SeedFeat::slug)
                .containsExactlyInAnyOrderElementsOf(Stream.of(Feat.values()).map(Feat::code).toList());
        for (SeedFeat row : seed) {
            Feat feat = Feat.bySlug(row.slug()).orElseThrow();
            assertThat(feat.title()).isEqualTo(NAMES.getOrDefault(row.slug(), row.name()));
            assertThat(feat.category().code()).as(row.slug()).isEqualTo(row.category());
            assertThat(feat.repeatable()).as(row.slug()).isEqualTo(row.repeatable());
            // The seed leaves the level empty where the SRD asks for none: an origin and a style feat.
            assertThat(feat.minLevel()).as(row.slug()).isEqualTo(Math.max(1, row.minLevel()));
            assertThat(feat.need()).as(row.slug()).isEqualTo(NEEDS.getOrDefault(feat, prerequisite(row)));
        }
    }

    private static Feat.Need prerequisite(SeedFeat row) {
        return row.prerequisite() != null && row.prerequisite().contains("Strength or Dexterity 13+")
                ? Feat.Need.STR_OR_DEX_13
                : Feat.Need.NOTHING;
    }

    @Test
    void whatAFeatRaisesIsWhatItsTextSays() throws SQLException {
        List<SeedFeat> seed = seedFeats();
        assertThat(seed).isNotEmpty();
        for (SeedFeat row : seed) {
            Feat feat = Feat.bySlug(row.slug()).orElseThrow();
            boolean one = row.text().contains("of your choice by 1, to a maximum of 30");
            boolean strengthOrDexterity = row.text().contains("Increase your Strength or Dexterity score by 1, to a maximum of 20");
            boolean two = row.text().contains("Increase one ability score of your choice by 2");
            int points = one || strengthOrDexterity ? 1 : 0;
            assertThat(feat.raise().points()).as(row.slug()).isEqualTo(two ? 2 : points);
            if (one) {
                assertThat(feat.raise().maximum()).as(row.slug()).isEqualTo(30);
                assertThat(feat.raise().of()).as(row.slug())
                        .containsExactlyElementsOf(NARROWER.getOrDefault(feat, List.of(Ability.values())));
            } else if (two) {
                assertThat(feat.raise().maximum()).isEqualTo(20);
                assertThat(feat.raise().of()).containsExactly(Ability.values());
            } else if (strengthOrDexterity) {
                assertThat(feat.raise().maximum()).isEqualTo(20);
                assertThat(feat.raise().of()).containsExactly(Ability.STR, Ability.DEX);
            }
        }
    }

    @Test
    void theBackgroundsAreThoseOfTheSeed() throws SQLException {
        try (Connection c = SeedDatabase.open(); Statement st = c.createStatement()) {
            List<String> slugs = new ArrayList<>();
            try (ResultSet rows = st.executeQuery("SELECT b.backgroundSlug, b.backgroundName, f.featSlug FROM Background b"
                    + " JOIN Feat f ON f.featID = b.featID")) {
                while (rows.next()) {
                    Background background = Background.bySlug(rows.getString(1)).orElseThrow();
                    slugs.add(background.code());
                    assertThat(background.title()).isEqualTo(rows.getString(2));
                    assertThat(background.feat().code()).as(background.code()).isEqualTo(rows.getString(3));
                }
            }
            assertThat(slugs).containsExactlyInAnyOrderElementsOf(Stream.of(Background.values()).map(Background::code).toList());
            for (Background background : Background.values()) {
                assertThat(abilitiesOf(st, background)).as(background.code()).containsExactlyInAnyOrderElementsOf(background.abilities());
            }
        }
    }

    private static List<Ability> abilitiesOf(Statement st, Background background) throws SQLException {
        try (ResultSet rows = st.executeQuery("SELECT a.abilityCode FROM BackgroundAbility ba"
                + " JOIN Background b ON b.backgroundID = ba.backgroundID JOIN Ability a ON a.abilityID = ba.abilityID"
                + " WHERE b.backgroundSlug = '" + background.code() + "'")) {
            List<Ability> out = new ArrayList<>();
            while (rows.next()) {
                out.add(Ability.valueOf(rows.getString(1)));
            }
            return out;
        }
    }

    /** The SRD gives the sage the wizard's list; the seed notes a list for the acolyte only. */
    @Test
    void aBackgroundsMagicInitiateTakesTheListOfTheSrd() {
        assertThat(Background.ACOLYTE.spellList()).contains("cleric");
        assertThat(Background.SAGE.spellList()).contains("wizard");
        assertThat(Stream.of(Background.CRIMINAL, Background.SOLDIER)).isNotEmpty()
                .allSatisfy(background -> assertThat(background.spellList()).isEmpty());
    }
}
