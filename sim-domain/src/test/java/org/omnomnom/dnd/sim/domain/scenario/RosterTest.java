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

/** The roster against its own eligibility rules, on the real seed. */
class RosterTest {

    static SqliteContentSource source;
    static MonsterCatalog monsters;
    static Map<Double, Integer> xpByCr;
    static Roster roster;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
        xpByCr = source.xpByChallengeRating();
        roster = Roster.load(monsters, xpByCr);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static Roster.Entry entry(String slug) {
        return roster.entries().stream().filter(e -> e.monster().slug().equals(slug)).findFirst().orElseThrow();
    }

    /** A monster as the catalog has it but for its attacks. */
    private static MonsterTemplate withoutAttacks(MonsterTemplate t) {
        return new MonsterTemplate(t.slug(), t.name(), t.cr(), t.ac(), t.maxHp(), t.abilities(), t.speedFt(), t.saveBonuses(),
                t.damageResponses(), List.of(), t.legendaryActions(), t.creatureType(), t.conditionImmunities(), t.routines(),
                t.legendaryOptions(), t.features(), t.fidelity(), t.saveActions());
    }

    @Test
    void theRosterHoldsFiftyNineEligibleMonstersInOrderOfChallengeRating() {
        assertThat(roster.entries()).hasSize(59).extracting(e -> e.monster().slug()).containsExactlyElementsOf(Roster.SLUGS).doesNotHaveDuplicates();
        assertThat(roster.entries()).isNotEmpty().allSatisfy(e -> {
            assertThat(Roster.ineligible(e.monster(), xpByCr)).as(e.monster().slug()).isEmpty();
            assertThat(e.monster().fidelity().tier()).isNotEqualTo(MonsterFidelity.Tier.MINIMAL);
            assertThat(e.monster().speedFt()).isGreaterThanOrEqualTo(30);
            assertThat(e.xp()).isEqualTo(xpByCr.get(e.monster().cr())).isPositive();
        });
        assertThat(roster.entries()).extracting(e -> e.monster().cr()).isSorted();
        assertThat(roster.entries()).filteredOn(e -> e.monster().fidelity().tier() == MonsterFidelity.Tier.FULL).hasSize(21);
    }

    @Test
    void aMonsterTheEngineUnderstatesIsNotEligible() {
        // The adult red dragon's Spellcasting is not played; the roc flies and walks 20 ft.
        assertThat(Roster.ineligible(monsters.require("adult-red-dragon"), xpByCr)).hasValueSatisfying(r -> assertThat(r).contains("minimal"));
        assertThat(Roster.ineligible(monsters.require("roc"), xpByCr)).hasValueSatisfying(r -> assertThat(r).contains("walks 20 ft"));
        assertThat(Roster.ineligible(withoutAttacks(monsters.require("owlbear")), xpByCr)).hasValueSatisfying(r -> assertThat(r).contains("no attack"));
        Map<Double, Integer> withoutRatingThree = new HashMap<>(xpByCr);
        withoutRatingThree.remove(3.0);
        assertThat(Roster.ineligible(monsters.require("owlbear"), withoutRatingThree)).hasValueSatisfying(r -> assertThat(r).contains("no XP"));
        assertThat(Roster.ineligible(monsters.require("owlbear"), xpByCr)).isEmpty();
    }

    @Test
    void anIneligibleDuplicateOrMisplacedMonsterStopsTheRoster() {
        List<MonsterTemplate> withTheRoc = List.of(monsters.require("owlbear"), monsters.require("roc"));
        assertThatThrownBy(() -> Roster.of(withTheRoc, xpByCr)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("roc")
                .hasMessageContaining("not eligible");
        List<MonsterTemplate> twice = List.of(monsters.require("owlbear"), monsters.require("owlbear"));
        assertThatThrownBy(() -> Roster.of(twice, xpByCr)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("twice");
        List<MonsterTemplate> descending = List.of(monsters.require("troll"), monsters.require("owlbear"));
        assertThatThrownBy(() -> Roster.of(descending, xpByCr)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("out of order");
        // Two monsters of one rating are in order whichever comes first.
        assertThat(Roster.of(List.of(monsters.require("winter-wolf"), monsters.require("owlbear")), xpByCr).entries()).hasSize(2);
    }

    @Test
    void aMonstersKindIsReadFromItsTemplate() {
        assertThat(entry("owlbear").kind()).isEqualTo(Roster.Kind.MELEE);
        assertThat(entry("knight").kind()).isEqualTo(Roster.Kind.RANGED);
        // The winter wolf bites and breathes: the breath makes it an area monster.
        assertThat(entry("winter-wolf").kind()).isEqualTo(Roster.Kind.AREA);
        assertThat(entry("owlbear").xp()).isEqualTo(700);
        assertThat(roster.entries()).filteredOn(Roster.Entry::legendary).extracting(e -> e.monster().slug())
                .containsExactly("adult-white-dragon", "ancient-white-dragon");
    }

    @Test
    void everyRatingUpToTenHasAMeleeAndARangedMonster() {
        for (double rating : new double[] {0.25, 0.5, 1, 2, 3, 4, 5, 6, 7, 8, 9}) {
            assertThat(roster.entries()).filteredOn(e -> e.monster().cr() == rating).extracting(Roster.Entry::kind)
                    .as("challenge rating %s", rating).contains(Roster.Kind.MELEE, Roster.Kind.RANGED);
        }
    }
}
