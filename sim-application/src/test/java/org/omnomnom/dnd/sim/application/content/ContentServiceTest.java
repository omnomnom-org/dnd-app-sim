package org.omnomnom.dnd.sim.application.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;

class ContentServiceTest {

    static ContentService content;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            content = new ContentService(ContentCatalogs.load(source));
        }
    }

    @Test
    void pagingByCursorNeverSkipsOrRepeatsAMonster() {
        List<String> all = content.monsters(null, null, null, 400, null).items().stream().map(ContentService.MonsterView::slug).toList();
        assertThat(all).hasSize(341).isSorted();
        // Following the cursor one monster at a time visits every slug exactly once, including neighbors that differ in one
        // character or by a trailing letter.
        List<String> walked = new ArrayList<>();
        String cursor = null;
        do {
            ContentService.MonsterPage page = content.monsters(null, null, null, 1, cursor);
            page.items().forEach(m -> walked.add(m.slug()));
            cursor = page.nextCursor();
        } while (cursor != null);
        assertThat(walked).isEqualTo(all);
        // Starting after each slug yields the next one first.
        for (int i = 0; i < all.size() - 1; i++) {
            assertThat(content.monsters(null, null, null, 1, all.get(i)).items().get(0).slug()).isEqualTo(all.get(i + 1));
        }
        assertThat(content.monsters(null, null, null, 1, all.get(all.size() - 1)).items()).isEmpty();
    }

    @Test
    void thereIsNoNextCursorWhenThePageHoldsEverythingLeft() {
        int wolves = content.monsters("wolf", null, null, 400, null).items().size();
        assertThat(wolves).isGreaterThan(1);
        assertThat(content.monsters("wolf", null, null, wolves, null).nextCursor()).isNull();
        assertThat(content.monsters("wolf", null, null, wolves - 1, null).nextCursor()).isNotNull();
    }

    @Test
    void aMonsterCarriesItsTypeItsAttacksAndHowCompletelyItIsModelled() {
        ContentService.MonsterView troll = content.monsters("troll", 5.0, 5.0, 10, null).items().stream()
                .filter(m -> m.slug().equals("troll")).findFirst().orElseThrow();
        assertThat(troll.creatureType()).isEqualTo("giant");
        assertThat(troll.attacksPerTurn()).isEqualTo(3);
        assertThat(troll.hasAttack()).isTrue();
        assertThat(troll.fidelity().tier()).isEqualTo("partial");
        assertThat(troll.fidelity().gaps()).containsExactly(
                new ContentService.GapView("trait", "Loathsome Limbs"),
                new ContentService.GapView("bonus-action", "Charge"));

        List<ContentService.MonsterView> all = content.monsters(null, null, null, 400, null).items();
        assertThat(all).allMatch(m -> m.creatureType() != null && m.fidelity() != null);
        assertThat(all).filteredOn(m -> !m.hasAttack()).allMatch(m -> m.attacksPerTurn() == 0 && m.fidelity().tier().equals("minimal"));
        assertThat(all).filteredOn(m -> m.fidelity().tier().equals("full")).allMatch(m -> m.fidelity().gaps().isEmpty()).hasSize(68);
    }

    @Test
    void aMonsterWhoseSaveActionIsPlayedListsOnlyWhatItDoesBeyondItsDamage() {
        List<ContentService.MonsterView> all = content.monsters(null, null, null, 400, null).items();
        // The ghost's Horrific Visage is played; that it also frightens is listed. Possession deals no damage.
        ContentService.MonsterView ghost = all.stream().filter(m -> m.slug().equals("ghost")).findFirst().orElseThrow();
        assertThat(ghost.fidelity().gaps())
                .contains(new ContentService.GapView("on-fail", "Horrific Visage"), new ContentService.GapView("action", "Possession"))
                .doesNotContain(new ContentService.GapView("action", "Horrific Visage"));
        assertThat(ghost.fidelity().tier()).isEqualTo("minimal");
        // The lich's only legendary option the engine plays is a save action, and it counts as attack options do.
        ContentService.MonsterView lich = all.stream().filter(m -> m.slug().equals("lich")).findFirst().orElseThrow();
        assertThat(lich.legendaryActions()).isEqualTo(3);
        // Whether a monster can be an enemy is still about attack rolls.
        assertThat(all).filteredOn(m -> !m.hasAttack()).extracting(ContentService.MonsterView::slug)
                .containsExactlyInAnyOrder("seahorse", "shrieker-fungus", "vampire-bat", "vampire-mist");
    }

    @Test
    void challengeRatingBoundsAreInclusive() {
        List<ContentService.MonsterView> all = content.monsters(null, null, null, 400, null).items();
        double cr = all.stream().filter(m -> m.cr() == 1.0).findFirst().orElseThrow().cr();
        assertThat(content.monsters(null, cr, cr, 400, null).items()).isNotEmpty().allMatch(m -> m.cr() == cr);
        long expected = all.stream().filter(m -> m.cr() == cr).count();
        assertThat(content.monsters(null, cr, cr, 400, null).items()).hasSize((int) expected);
    }

    private ContentService.ScenarioView scenario(int level, int partySize, String id) {
        return content.scenarios(level, partySize).stream().filter(s -> s.id().equals(id)).findFirst().orElseThrow();
    }

    /** Replaces the fixed and per-member counts of the hand-written party scenarios: the rule sizes each party's own. */
    @Test
    void partyScenariosAreSizedAndListedForOnePartySize() {
        ContentService.ScenarioView forFour = scenario(11, 4, "party-l11-pack-moderate");
        assertThat(forFour.enemies()).containsExactly(new ContentService.EnemyView("shield-guardian", 4));
        assertThat(forFour.budget()).isEqualTo(4 * 2900);
        assertThat(forFour.xp()).isEqualTo(4 * 2900);
        assertThat(forFour.partySize()).isEqualTo(4);
        assertThat(forFour.difficulty()).isEqualTo("moderate");
        assertThat(forFour.shape()).isEqualTo("pack");
        ContentService.ScenarioView forSix = scenario(11, 6, "party-l11-pack-moderate");
        assertThat(forSix.enemies()).containsExactly(new ContentService.EnemyView("shield-guardian", 6));
        assertThat(forSix.budget()).isEqualTo(6 * 2900);
        // A leader first, then its followers; the leader depends on the party's budget.
        assertThat(scenario(11, 6, "party-l11-mixed-high").enemies())
                .containsExactly(new ContentService.EnemyView("adult-white-dragon", 1), new ContentService.EnemyView("troll", 8));
        assertThat(scenario(11, 4, "party-l11-mixed-high").enemies())
                .containsExactly(new ContentService.EnemyView("remorhaz", 1), new ContentService.EnemyView("wyvern", 4));
        // A solo scenario is sized for one character whatever party size is asked.
        assertThat(scenario(11, 6, "solo-l11-single-low")).isEqualTo(scenario(11, 1, "solo-l11-single-low"))
                .satisfies(s -> {
                    assertThat(s.partySize()).isEqualTo(1);
                    assertThat(s.budget()).isEqualTo(1900);
                    assertThat(s.enemies()).containsExactly(new ContentService.EnemyView("troll", 1));
                });
        assertThat(content.scenarios(11, 4)).hasSize(12 + 6);
    }

    @Test
    void aPartySizeTheEncounterEndpointDoesNotTakeIsRefused() {
        for (int size : new int[] {0, 7}) {
            assertThatThrownBy(() -> content.scenarios(11, size))
                    .isInstanceOfSatisfying(UnprocessableException.class, e -> assertThat(e.code()).isEqualTo("invalid-party-size"));
        }
    }

    @Test
    void weaponPropertiesUseTheSeedNames() {
        ContentService.WeaponView greatsword = content.weapons(3).stream().filter(w -> w.name().equals("Greatsword")).findFirst().orElseThrow();
        assertThat(greatsword.properties()).contains("two-handed", "heavy");
        assertThat(greatsword.properties()).isSorted();
    }
}
