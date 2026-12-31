package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/** What a person reads of a feat, in the list and in the answer about a hero. */
class FeatPlayTest {

    private static final Pattern CODE_WORD = Pattern.compile("\\b(slot|stream|genome)\\b|\\b[Ii]t\\b");

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static FeatPlay.Held held(String weapon, boolean twoHanded, boolean armored) {
        return new FeatPlay.Held(source.weapon(weapon), twoHanded, armored);
    }

    @Test
    void everyTextIsASentenceThatBeginsWithTheFeatsNameAndHoldsNoWordOfTheCode() {
        FeatPlay.Held bare = held(Gear.LONGSWORD, false, false);
        FeatPlay.Held armed = held(Gear.GREATSWORD, false, true);
        assertThat(Arrays.asList(Feat.values())).isNotEmpty().allSatisfy(feat -> {
            for (FeatPlay play : new FeatPlay[] {FeatPlay.listed(feat), FeatPlay.of(feat, bare, true, false),
                    FeatPlay.of(feat, bare, false, true), FeatPlay.of(feat, armed, true, true)}) {
                assertThat(play.text()).startsWith(feat.title() + ": ").endsWith(".").doesNotContainPattern(CODE_WORD);
            }
        });
    }

    @Test
    void theGearDecidesOnlyForTheThreeStylesThatArePlayed() {
        FeatPlay.Held bare = held(Gear.LONGSWORD, false, false);
        FeatPlay.Held heavy = held(Gear.GREATSWORD, false, true);
        FeatPlay.Held bow = held(Gear.LONGBOW, false, true);
        assertThat(Arrays.asList(Feat.values())).isNotEmpty().allSatisfy(feat -> {
            boolean decides = feat == Feat.ARCHERY || feat == Feat.DEFENSE || feat == Feat.GREAT_WEAPON_FIGHTING;
            SpellGrade listed = FeatPlay.listed(feat).grade();
            assertThat(FeatPlay.of(feat, bare, true, false).grade()).as(feat.code())
                    .isEqualTo(decides ? SpellGrade.NO_EFFECT : listed);
        });
        assertThat(FeatPlay.of(Feat.ARCHERY, bow, true, false).grade()).isEqualTo(SpellGrade.FULL);
        assertThat(FeatPlay.of(Feat.ARCHERY, heavy, true, false).grade()).isEqualTo(SpellGrade.NO_EFFECT);
        assertThat(FeatPlay.of(Feat.DEFENSE, heavy, true, false).grade()).isEqualTo(SpellGrade.FULL);
        assertThat(FeatPlay.of(Feat.GREAT_WEAPON_FIGHTING, heavy, true, false).grade()).isEqualTo(SpellGrade.FULL);
        assertThat(FeatPlay.of(Feat.GREAT_WEAPON_FIGHTING, held(Gear.LONGSWORD, true, true), true, false).grade())
                .isEqualTo(SpellGrade.FULL);
    }

    @Test
    void anAlertTextSaysWhetherTheHeroTradesPlaces() {
        FeatPlay.Held any = held(Gear.LONGSWORD, false, true);
        assertThat(FeatPlay.of(Feat.ALERT, any, true, false).text()).contains("trades places with the ally");
        assertThat(FeatPlay.of(Feat.ALERT, any, false, false).text()).contains("never trades places, as you chose");
    }

    @Test
    void onASheetAFeatThatRaisesSaysTheScoresHoldTheIncrease() {
        FeatPlay.Held any = held(Gear.LONGSWORD, false, true);
        String told = "The increase is taken to be in the scores you gave.";
        assertThat(Arrays.asList(Feat.values())).isNotEmpty().allSatisfy(feat -> {
            assertThat(FeatPlay.of(feat, any, true, true).text().endsWith(told)).as(feat.code())
                    .isEqualTo(feat.raise().points() > 0);
            assertThat(FeatPlay.of(feat, any, true, false).text()).doesNotContain(told);
        });
    }
}
