package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.grid.Area;

/** The roster against its own eligibility rules, on the real seed. */
class MonsterRosterTest {

    static SqliteContentSource source;
    static MonsterCatalog monsters;
    static Map<Double, Integer> xpByCr;
    static MonsterRoster roster;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
        xpByCr = source.xpByChallengeRating();
        roster = MonsterRoster.load(monsters, xpByCr);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static MonsterRoster.Entry entry(String slug) {
        return roster.entries().stream().filter(e -> e.monster().slug().equals(slug)).findFirst().orElseThrow();
    }

    /** A monster as the catalog has it but for its attacks. */
    private static MonsterTemplate withoutAttacks(MonsterTemplate t) {
        return new MonsterTemplate(t.slug(), t.name(), t.cr(), t.ac(), t.maxHp(), t.abilities(), t.speedFt(), t.saveBonuses(),
                t.damageResponses(), List.of(), t.legendaryActions(), t.creatureType(), t.demon(), t.conditionImmunities(), t.routines(),
                t.legendaryOptions(), t.features(), t.fidelity(), t.saveActions(), t.specialMoves(), t.selfSpells(), t.size());
    }

    @Test
    void theRosterHoldsFiftyNineEligibleMonstersInOrderOfChallengeRating() {
        assertThat(roster.entries()).hasSize(59).extracting(e -> e.monster().slug()).containsExactlyElementsOf(MonsterRoster.SLUGS).doesNotHaveDuplicates();
        assertThat(roster.entries()).isNotEmpty().allSatisfy(e -> {
            assertThat(MonsterRoster.ineligible(e.monster(), xpByCr)).as(e.monster().slug()).isEmpty();
            assertThat(e.monster().fidelity().tier()).isNotEqualTo(MonsterFidelity.Tier.MINIMAL);
            assertThat(e.monster().speedFt()).isGreaterThanOrEqualTo(30);
            assertThat(e.xp()).isEqualTo(xpByCr.get(e.monster().cr())).isPositive();
        });
        assertThat(roster.entries()).extracting(e -> e.monster().cr()).isSorted();
        List<String> full = roster.entries().stream().map(MonsterRoster.Entry::monster)
                .filter(m -> m.fidelity().tier() == MonsterFidelity.Tier.FULL).map(MonsterTemplate::slug).toList();
        assertThat(full).hasSize(47);
    }

    @Test
    void anAreaMonsterIsOneThatHurtsWithASavingThrow() {
        assertThat(MonsterRoster.kindOf(monsters.require("winter-wolf"))).isEqualTo(MonsterRoster.Kind.AREA);
        // The dretch's Fetid Cloud poisons and the dust mephit's Blinding Breath blinds: neither does any damage.
        assertThat(monsters.require("dretch").saveActions()).isNotEmpty();
        assertThat(MonsterRoster.kindOf(monsters.require("dretch"))).isEqualTo(MonsterRoster.Kind.MELEE);
        assertThat(monsters.require("dust-mephit").saveActions()).isNotEmpty();
        assertThat(MonsterRoster.kindOf(monsters.require("dust-mephit"))).isEqualTo(MonsterRoster.Kind.MELEE);
    }

    /** "Trample. Dexterity Saving Throw: DC 18, one creature within 5 feet that has the Prone condition." An attack does as much. */
    @Test
    void whatHurtsOnlyOneCreatureMakesNoAreaMonster() {
        assertThat(monsters.require("mammoth").saveActions()).singleElement().satisfies(trample -> {
            assertThat(trample.dealsDamage()).isTrue();
            assertThat(trample.area()).isInstanceOf(Area.Single.class);
        });
        assertThat(MonsterRoster.kindOf(monsters.require("mammoth"))).isEqualTo(MonsterRoster.Kind.MELEE);
        // The behir constricts one creature and breathes lightning over a line of them.
        assertThat(MonsterRoster.kindOf(monsters.require("behir"))).isEqualTo(MonsterRoster.Kind.AREA);
    }

    @Test
    void aMonsterTheEngineUnderstatesIsNotEligible() {
        // None of the spirit naga's spells is played; the roc flies and walks 20 ft.
        assertThat(MonsterRoster.ineligible(monsters.require("spirit-naga"), xpByCr)).hasValueSatisfying(r -> assertThat(r).contains("minimal"));
        assertThat(MonsterRoster.ineligible(monsters.require("roc"), xpByCr)).hasValueSatisfying(r -> assertThat(r).contains("walks 20 ft"));
        // The limit is 30 ft, not "more than 20": the animated armor walks 25 ft and is out, a monster at 30 ft is in.
        assertThat(MonsterRoster.ineligible(monsters.require("animated-armor"), xpByCr)).hasValueSatisfying(r -> assertThat(r).contains("walks 25 ft"));
        assertThat(MonsterRoster.MIN_SPEED_FT).isEqualTo(30);
        assertThat(monsters.require("owlbear").speedFt()).isGreaterThan(MonsterRoster.MIN_SPEED_FT);
        assertThat(roster.entries()).extracting(e -> e.monster().speedFt()).contains(MonsterRoster.MIN_SPEED_FT);
        assertThat(MonsterRoster.ineligible(withoutAttacks(monsters.require("owlbear")), xpByCr)).hasValueSatisfying(r -> assertThat(r).contains("no attack"));
        Map<Double, Integer> withoutRatingThree = new HashMap<>(xpByCr);
        withoutRatingThree.remove(3.0);
        assertThat(MonsterRoster.ineligible(monsters.require("owlbear"), withoutRatingThree)).hasValueSatisfying(r -> assertThat(r).contains("no XP"));
        assertThat(MonsterRoster.ineligible(monsters.require("owlbear"), xpByCr)).isEmpty();
    }

    @Test
    void anIneligibleDuplicateOrMisplacedMonsterStopsTheRoster() {
        List<MonsterTemplate> withTheRoc = List.of(monsters.require("owlbear"), monsters.require("roc"));
        assertThatThrownBy(() -> MonsterRoster.of(withTheRoc, xpByCr)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("roc")
                .hasMessageContaining("not eligible");
        List<MonsterTemplate> twice = List.of(monsters.require("owlbear"), monsters.require("owlbear"));
        assertThatThrownBy(() -> MonsterRoster.of(twice, xpByCr)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("twice");
        List<MonsterTemplate> descending = List.of(monsters.require("troll"), monsters.require("owlbear"));
        assertThatThrownBy(() -> MonsterRoster.of(descending, xpByCr)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("out of order");
        // Two monsters of one rating are in order whichever comes first.
        assertThat(MonsterRoster.of(List.of(monsters.require("winter-wolf"), monsters.require("owlbear")), xpByCr).entries()).hasSize(2);
    }

    @Test
    void aMonstersKindIsReadFromItsTemplate() {
        assertThat(entry("owlbear").kind()).isEqualTo(MonsterRoster.Kind.MELEE);
        assertThat(entry("knight").kind()).isEqualTo(MonsterRoster.Kind.RANGED);
        // The winter wolf bites and breathes: the breath makes it an area monster.
        assertThat(entry("winter-wolf").kind()).isEqualTo(MonsterRoster.Kind.AREA);
        assertThat(entry("owlbear").xp()).isEqualTo(700);
        assertThat(roster.entries()).filteredOn(MonsterRoster.Entry::legendary).extracting(e -> e.monster().slug())
                .containsExactly("adult-white-dragon", "ancient-white-dragon");
    }

    @Test
    void everyRatingUpToTenHasAMeleeAndARangedMonster() {
        for (double rating : new double[] {0.25, 0.5, 1, 2, 3, 4, 5, 6, 7, 8, 9}) {
            assertThat(roster.entries()).filteredOn(e -> e.monster().cr() == rating).extracting(MonsterRoster.Entry::kind)
                    .as("challenge rating %s", rating).contains(MonsterRoster.Kind.MELEE, MonsterRoster.Kind.RANGED);
        }
    }
}
