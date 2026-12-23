package org.omnomnom.dnd.sim.testsupport;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/** The rules the generator of the golden inputs chooses by, where they can be held without playing a sweep. */
class GoldenInputsTest {

    static SqliteContentSource source;
    static GoldenInputs inputs;

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        inputs = new GoldenInputs(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    @Test
    void theBuildsAreFourOfEveryClassAtEveryLevelLegalAsWrittenAndTheSameEveryTime() {
        List<ObjectNode> builds = inputs.builds();
        assertThat(builds).hasSize(4 * 12 * 4).isEqualTo(new GoldenInputs(source).builds());
        MonsterCatalog monsters = MonsterCatalog.load(source);
        Map<Integer, MartialCatalog> catalogs = new HashMap<>();
        for (int i = 0; i < builds.size(); i++) {
            ObjectNode build = builds.get(i);
            int level = build.get("level").asInt();
            Genome genome = GenomeJson.read(build.get("genome"));
            assertThat(level).isEqualTo(GoldenInputs.LEVELS.get(i / 48));
            assertThat(genome.classSlug()).isEqualTo(BuildClass.ALL_CLASSES.get(i / 4 % 12));
            MartialCatalog catalog = catalogs.computeIfAbsent(level, l -> MartialCatalog.load(source, monsters, l));
            assertThat(Genomes.repair(genome, catalog)).as("build %d", i).isEqualTo(genome);
            assertThat(GenomeJson.read(GenomeJson.write(genome))).isEqualTo(genome);
        }
    }

    @Test
    void theEvaluatorHeroesAreTheFirstBuildOfEachClassInTheSlotOfItsRole() {
        JsonNode heroes = inputs.evaluatorInput().get("heroes");
        List<ObjectNode> builds = inputs.builds();
        assertThat(heroes).hasSize(48);
        for (int i = 0; i < 48; i++) {
            assertThat(heroes.get(i).get("genome")).isEqualTo(builds.get(4 * i).get("genome"));
        }
        assertThat(heroes.get(0).get("name").asString()).isEqualTo("fighter-3");
        assertThat(heroes.get(0).get("role").asString()).isEqualTo("tank");
        assertThat(heroes.get(47).get("name").asString()).isEqualTo("druid-17");
        assertThat(heroes.get(47).get("role").asString()).isEqualTo("healer");
        assertThat(GoldenInputs.ROLE_OF).containsOnlyKeys(BuildClass.ALL_CLASSES);
    }

    @Test
    void theSlotsAskFourShortRunsForThreeFrontsAndTwoLongRunsForFourBuilds() {
        assertThat(GoldenInputs.SLOTS).extracting(GoldenInputs.Slot::name).containsExactly("A", "B", "C", "D", "E", "F");
        assertThat(GoldenInputs.SLOTS).filteredOn(GoldenInputs.Slot::threeFronts).extracting(GoldenInputs.Slot::level, GoldenInputs.Slot::generations)
                .containsExactly(org.assertj.core.api.Assertions.tuple(3, 0), org.assertj.core.api.Assertions.tuple(5, 1),
                        org.assertj.core.api.Assertions.tuple(11, 1), org.assertj.core.api.Assertions.tuple(17, 0));
        assertThat(GoldenInputs.SLOTS).filteredOn(s -> !s.threeFronts()).extracting(GoldenInputs.Slot::generations).containsExactly(4, 6);
    }

    @Test
    void aLevelsPoolRunsFromAQuarterOfOneCharactersLowBudgetToTheHighBudgetOfFour() {
        Map<Double, Integer> xpByCr = source.xpByChallengeRating();
        MonsterCatalog monsters = MonsterCatalog.load(source);
        // Level 3: 37.5 to 1,600 XP, challenge ratings 1/4 to 4. Level 17: 1,125 to 46,800, ratings 5 to 22.
        double[][] bounds = {{3, 0.25, 4}, {5, 1, 8}, {11, 3, 16}, {17, 5, 22}};
        for (double[] bound : bounds) {
            List<String> pool = inputs.pool((int) bound[0]);
            assertThat(pool).isNotEmpty().isSorted().doesNotHaveDuplicates().allSatisfy(slug -> {
                assertThat(monsters.require(slug).cr()).as(slug).isBetween(bound[1], bound[2]);
                assertThat(monsters.require(slug).attacks()).as(slug).isNotEmpty();
            });
            long inTheSeed = monsters.all().stream()
                    .filter(t -> !t.attacks().isEmpty() && t.cr() >= bound[1] && t.cr() <= bound[2] && xpByCr.containsKey(t.cr())).count();
            assertThat(pool).as("the pool of level %s holds every such monster", bound[0]).hasSize((int) inTheSeed);
        }
        assertThat(inputs.pool(3)).contains("goblin-warrior", "owlbear").doesNotContain("goblin-minion", "troll");
    }

    @Test
    void aSweepHoldsEveryKindOfEventAndEnoughOfThoseOnlyMonstersMake() {
        Map<String, Integer> kinds = new HashMap<>();
        for (int i = 0; i < 17; i++) {
            kinds.put("kind-" + i, 1);
        }
        kinds.put("legendary", 50);
        kinds.put("recharge", 50);
        kinds.put("ability", 100);
        assertThat(GoldenInputs.holdsEveryKind(kinds)).isTrue();
        for (String scarce : List.of("legendary", "recharge", "ability")) {
            Map<String, Integer> short1 = new HashMap<>(kinds);
            short1.merge(scarce, -1, Integer::sum);
            assertThat(GoldenInputs.holdsEveryKind(short1)).as("one %s event short", scarce).isFalse();
        }
        Map<String, Integer> nineteen = new HashMap<>(kinds);
        nineteen.remove("kind-0");
        assertThat(GoldenInputs.holdsEveryKind(nineteen)).isFalse();
    }

    @Test
    void aFightOfTheSweepPutsEveryCreatureOnACellOfItsOwnAndIsTheSameEveryTime() {
        JsonNode sweep = inputs.sweepOf(1).get("scenarios");
        assertThat(sweep).hasSize(GoldenInputs.SWEEP_FIGHTS).isEqualTo(new GoldenInputs(source).sweepOf(1).get("scenarios"))
                .isNotEqualTo(inputs.sweepOf(2).get("scenarios"));
        for (JsonNode fight : sweep) {
            JsonNode combatants = fight.get("combatants");
            assertThat(combatants.valueStream().map(c -> c.get("position")).distinct().count()).as(fight.get("name").asString())
                    .isEqualTo(combatants.size());
            assertThat(combatants.size()).isBetween(2, 8);
            assertThat(fight.get("plans").propertyNames()).hasSameSizeAs(combatants);
            assertThat(fight.get("roundCap").asInt()).isEqualTo(4);
        }
    }
}
