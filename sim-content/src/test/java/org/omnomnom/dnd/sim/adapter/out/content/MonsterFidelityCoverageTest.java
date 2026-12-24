package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Tier;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * The monsters the service plays, compiled from the bundled seeds: that nothing in a stat block is silently dropped,
 * how many monsters are modelled how completely, and what a sample of them look like.
 */
class MonsterFidelityCoverageTest {

    private static final String MULTIATTACK = "Multiattack";
    private static final Map<String, String> GAP_SECTION = Map.of(
            "trait", MonsterFidelity.SECTION_TRAIT,
            "action", MonsterFidelity.SECTION_ACTION,
            "bonus_action", MonsterFidelity.SECTION_BONUS_ACTION,
            "reaction", MonsterFidelity.SECTION_REACTION,
            "legendary_action", MonsterFidelity.SECTION_LEGENDARY_ACTION);

    static SqliteContentSource source;
    static List<MonsterSource> sources;
    static MonsterCatalog catalog;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        sources = source.monsterSources();
        catalog = MonsterCatalog.load(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static Gap gap(String section, String name) {
        return new Gap(section, name);
    }

    // ---- nothing is silently dropped -----------------------------------------------------------

    /** How the template accounts for one row of the stat block, or null if it does not. */
    private static String accountedFor(ActionRow row, MonsterSource src, MonsterTemplate t) {
        String section = GAP_SECTION.get(row.actionSection());
        if (t.fidelity().gaps().contains(gap(section, row.actionName()))) {
            return "gap";
        }
        if (row.attackKind() != null) {
            return t.attacks().stream().anyMatch(a -> a.name().equals(row.actionName())) ? "attack" : null;
        }
        if (row.actionName().equals(MULTIATTACK)) {
            return src.mechanics().routines().isEmpty() ? null : "multiattack";
        }
        if (section.equals(MonsterFidelity.SECTION_LEGENDARY_ACTION)) {
            return t.legendaryOptions().stream().anyMatch(o -> o.name().equals(row.actionName())) ? "legendary option" : null;
        }
        String kind = src.mechanics().rows().stream()
                .filter(r -> r.section().equals(section) && r.name().equals(row.actionName()))
                .map(MonsterMechanics.Row::kind)
                .findFirst().orElse("");
        if (kind.equals(MonsterMechanics.REGENERATION)) {
            return t.features().isEmpty() ? null : "trait";
        }
        return kind.equals(MonsterMechanics.NON_COMBAT) ? kind : null;
    }

    @Test
    void everyRowOfEveryStatBlockIsPlayedSetAsideOrListedAsAGap() {
        List<String> dropped = new ArrayList<>();
        int rows = 0;
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            for (ActionRow row : src.actions()) {
                rows++;
                if (accountedFor(row, src, t) == null) {
                    dropped.add(t.slug() + " / " + row.actionSection() + " / " + row.actionName());
                }
            }
        }
        assertThat(rows).isEqualTo(1392);
        assertThat(dropped).as("stat-block rows the compiler neither plays, sets aside as non-combat, nor lists as a gap").isEmpty();
    }

    @Test
    void aMultiattackIsEitherPlayedInFullOrItsMissingPartsAreListed() {
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            boolean hasMultiattack = src.actions().stream().anyMatch(a -> a.actionName().equals(MULTIATTACK));
            if (!hasMultiattack) {
                assertThat(t.routines().size()).as(t.slug()).isLessThanOrEqualTo(1);
                continue;
            }
            long attackSlots = src.mechanics().routines().stream()
                    .filter(r -> r.condition() == null)
                    .flatMap(r -> r.steps().stream())
                    .filter(s -> !s.attacks().isEmpty())
                    .count();
            boolean listed = t.fidelity().gaps().stream()
                    .anyMatch(g -> g.section().equals(MonsterFidelity.SECTION_MULTIATTACK) || g.section().equals(MonsterFidelity.SECTION_ACTION));
            assertThat(attackSlots > 0 && !t.routines().isEmpty() || listed).as(t.slug()).isTrue();
        }
    }

    // ---- how complete the models are -----------------------------------------------------------

    @Test
    void theTiersOnlyMoveForward() {
        Map<Tier, Long> counts = new EnumMap<>(Tier.class);
        catalog.all().forEach(t -> counts.merge(t.fidelity().tier(), 1L, Long::sum));
        // A ratchet. Modelling more of the stat blocks moves monsters up a tier: update the numbers when it does. A
        // change in the other direction means something that was played no longer is.
        assertThat(counts).as("monsters by how completely they are modelled")
                .containsEntry(Tier.FULL, 58L)
                .containsEntry(Tier.PARTIAL, 140L)
                .containsEntry(Tier.MINIMAL, 143L);
        assertThat(catalog.all().stream().filter(t -> !t.attacks().isEmpty())).hasSize(337);
        assertThat(catalog.all().stream().filter(t -> t.attacks().isEmpty()).map(MonsterTemplate::slug))
                .containsExactlyInAnyOrder("seahorse", "shrieker-fungus", "vampire-bat", "vampire-mist");
    }

    @Test
    void theGapsAreMostlyWhatTheLaterPhasesModel() {
        Map<String, Long> bySection = catalog.all().stream()
                .flatMap(t -> t.fidelity().gaps().stream())
                .collect(Collectors.groupingBy(Gap::section, Collectors.counting()));
        assertThat(bySection.keySet()).containsExactlyInAnyOrder(
                MonsterFidelity.SECTION_ACTION, MonsterFidelity.SECTION_MULTIATTACK, MonsterFidelity.SECTION_BONUS_ACTION,
                MonsterFidelity.SECTION_REACTION, MonsterFidelity.SECTION_LEGENDARY_ACTION, MonsterFidelity.SECTION_TRAIT,
                MonsterFidelity.SECTION_ON_HIT);
    }

    // ---- a sample of monsters ------------------------------------------------------------------

    private static List<List<String>> routine(MonsterTemplate t, int index) {
        return t.routines().get(index).slots().stream()
                .map(s -> s.options().stream().map(AttackProfile::name).distinct().toList())
                .toList();
    }

    @Test
    void aMonsterWithNothingMissingIsFull() {
        MonsterTemplate scout = catalog.require("scout");
        assertThat(scout.fidelity().tier()).isEqualTo(Tier.FULL);
        assertThat(scout.fidelity().gaps()).isEmpty();
        assertThat(scout.creatureType()).isEqualTo("humanoid");
        assertThat(routine(scout, 0)).containsExactly(List.of("Shortsword", "Longbow"), List.of("Shortsword", "Longbow"));
    }

    @Test
    void theHezrouMakesItsThreeAttacks() {
        MonsterTemplate hezrou = catalog.require("hezrou");
        assertThat(routine(hezrou, 0)).containsExactly(List.of("Rend"), List.of("Rend"), List.of("Rend"));
        assertThat(hezrou.attacksPerTurn()).isEqualTo(3);
        assertThat(hezrou.creatureType()).isEqualTo("fiend");
        assertThat(hezrou.conditionImmunities()).containsExactly(Condition.POISONED);
        assertThat(hezrou.fidelity().tier()).isEqualTo(Tier.PARTIAL);
        assertThat(hezrou.fidelity().gaps()).containsExactly(
                gap(MonsterFidelity.SECTION_TRAIT, "Magic Resistance"),
                gap(MonsterFidelity.SECTION_TRAIT, "Stench"),
                gap(MonsterFidelity.SECTION_BONUS_ACTION, "Leap"));
    }

    @Test
    void theTrollRegenerates() {
        MonsterTemplate troll = catalog.require("troll");
        assertThat(troll.features()).hasSize(1);
        assertThat(routine(troll, 0)).containsExactly(List.of("Rend"), List.of("Rend"), List.of("Rend"));
        assertThat(troll.fidelity().gaps()).containsExactly(
                gap(MonsterFidelity.SECTION_TRAIT, "Loathsome Limbs"), gap(MonsterFidelity.SECTION_BONUS_ACTION, "Charge"));
        // With its Regeneration played, nothing of the shield guardian that matters in a fight is missing.
        assertThat(catalog.require("shield-guardian").fidelity().tier()).isEqualTo(Tier.FULL);
        assertThat(catalog.all().stream().filter(t -> !t.features().isEmpty()).map(MonsterTemplate::slug))
                .containsExactlyInAnyOrder("oni", "shield-guardian", "troll", "troll-limb");
        assertThat(MonsterCatalog.loadLegacy(source).require("troll").features()).isEmpty();
    }

    @Test
    void theTyrannosaurusBitesAndLashesItsTail() {
        MonsterTemplate rex = catalog.require("tyrannosaurus-rex");
        assertThat(routine(rex, 0)).containsExactly(List.of("Bite"), List.of("Tail"));
        assertThat(rex.fidelity().gaps()).containsExactly(
                gap(MonsterFidelity.SECTION_ON_HIT, "Bite"), gap(MonsterFidelity.SECTION_ON_HIT, "Tail"));
    }

    @Test
    void theYoungRedDragonMatchesItsStatBlock() {
        MonsterTemplate young = catalog.require("young-red-dragon");
        assertThat(young.legendaryActions()).isZero();
        assertThat(young.legendaryOptions()).isEmpty();
        assertThat(routine(young, 0)).containsExactly(List.of("Rend"), List.of("Rend"), List.of("Rend"));
        assertThat(young.fidelity().tier()).isEqualTo(Tier.MINIMAL);
        assertThat(young.fidelity().gaps()).containsExactly(gap(MonsterFidelity.SECTION_ACTION, "Fire Breath"));
        // The reference engine's version keeps its three legendary actions.
        assertThat(MonsterCatalog.loadLegacy(source).require("young-red-dragon").legendaryActions()).isEqualTo(3);
    }

    @Test
    void theAdultRedDragonPounces() {
        MonsterTemplate adult = catalog.require("adult-red-dragon");
        assertThat(adult.legendaryActions()).isEqualTo(3);
        assertThat(adult.legendaryOptions()).extracting(LegendaryOption::name).containsExactly("Pounce");
        LegendaryOption pounce = adult.legendaryOptions().get(0);
        assertThat(pounce.moveFt()).isEqualTo(20); // half of 40 ft
        assertThat(pounce.provokes()).isTrue();
        assertThat(pounce.attacks()).extracting(AttackProfile::name).containsExactly("Rend");
        // Spellcasting is listed once, as the action it is, though the Multiattack also offers it as a swap.
        assertThat(adult.fidelity().gaps()).containsExactly(
                gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Commanding Presence"),
                gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Fiery Rays"),
                gap(MonsterFidelity.SECTION_TRAIT, "Legendary Resistance"),
                gap(MonsterFidelity.SECTION_ACTION, "Fire Breath"),
                gap(MonsterFidelity.SECTION_ACTION, "Spellcasting"));
    }

    @Test
    void aGoblinIsAFeyAndDealsItsExtraDamageOnlyWithAdvantage() {
        MonsterTemplate goblin = catalog.require("goblin-warrior");
        assertThat(goblin.creatureType()).isEqualTo("fey");
        assertThat(goblin.attacks()).extracting(AttackProfile::averageDamage).containsExactly(5.5, 5.5);
        assertThat(MonsterCatalog.loadLegacy(source).require("goblin-warrior").attacks())
                .extracting(AttackProfile::averageDamage).containsExactly(8.0, 8.0);
    }

    @Test
    void tinyBeastsCanBite() {
        for (String slug : List.of("rat", "bat", "cat", "frog", "hawk", "lizard", "owl", "raven", "weasel", "badger", "crab")) {
            MonsterTemplate t = catalog.require(slug);
            assertThat(t.attacks()).as(slug).hasSize(1);
            assertThat(t.attacks().get(0).averageDamage()).as(slug).isEqualTo(1.0);
        }
        assertThat(MonsterCatalog.loadLegacy(source).require("rat").attacks()).isEmpty();
    }

    @Test
    void attacksThatCanBeThrownHaveARangedTwin() {
        MonsterTemplate ogre = catalog.require("ogre");
        Map<String, Long> profiles = ogre.attacks().stream().collect(Collectors.groupingBy(AttackProfile::name, Collectors.counting()));
        assertThat(profiles).containsEntry("Greatclub", 1L).containsEntry("Javelin", 2L);
        assertThat(ogre.attacks().stream().collect(Collectors.toMap(a -> a.name() + ":" + a.kind().name(), Function.identity())))
                .containsKeys("Javelin:MELEE", "Javelin:RANGED");
    }

    @Test
    void aSwapGoesOnTheWeakestAttack() {
        // "three Ice Spear attacks; it can replace one attack with a Tail attack": the Tail is the stronger attack.
        assertThat(routine(catalog.require("ice-devil"), 0))
                .containsExactly(List.of("Ice Spear"), List.of("Ice Spear"), List.of("Ice Spear", "Tail"));
    }

    @Test
    void theLibraryMonstersAreNotAllHumanoids() {
        // What Hold Person can and cannot take hold of in the scenario library.
        assertThat(catalog.require("bandit").creatureType()).isEqualTo("humanoid");
        assertThat(catalog.require("bugbear-warrior").creatureType()).isEqualTo("fey");
        assertThat(catalog.require("hobgoblin-warrior").creatureType()).isEqualTo("fey");
        assertThat(catalog.require("gnoll-warrior").creatureType()).isEqualTo("fiend");
        assertThat(catalog.require("ogre").creatureType()).isEqualTo("giant");
    }
}
