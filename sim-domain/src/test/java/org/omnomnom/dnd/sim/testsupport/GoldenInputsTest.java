package org.omnomnom.dnd.sim.testsupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.zip.GZIPInputStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.content.build.SpellRules;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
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

    private static JsonNode committed(String resource) throws IOException {
        try (InputStream raw = GoldenInputsTest.class.getResourceAsStream("/reference/" + resource);
                InputStream in = resource.endsWith(".gz") ? new GZIPInputStream(raw) : raw) {
            return TestJson.MAPPER.readTree(in);
        }
    }

    private static final String CHOOSE_AGAIN = " is not what the generator chooses now. An input is never edited by hand: run"
            + " `./gradlew :sim-domain:chooseGoldenInputs`, then `./gradlew recordGoldenFiles`, and say in the pull request why the"
            + " choice moved (a hand edit, or a change to the engine or the libraries that gives a slot or the sweep another seed).";

    /**
     * The committed inputs are held to their generator, as the monster-mechanics file is to its own: each is generated
     * again and compared by what it holds. So an input cannot be edited by hand, and when a change to the engine makes
     * the generator choose otherwise (another smallest seed for an optimizer slot or for the sweep), this says so.
     */
    @Test
    void theCommittedInputsAreWhatTheGeneratorChooses() throws IOException {
        assertThat(difference("opt-input.json", inputs.optimizerInput())).as("reference/opt-input.json" + CHOOSE_AGAIN).isEmpty();
        assertThat(difference("eval-input.json", inputs.evaluatorInput())).as("reference/eval-input.json" + CHOOSE_AGAIN).isEmpty();
        assertThat(difference("build-sweep.json.gz", inputs.buildSweep())).as("reference/build-sweep.json.gz" + CHOOSE_AGAIN).isEmpty();
    }

    /** Where a committed input first differs from what the generator chooses, a member more or less included. */
    private static Optional<String> difference(String resource, JsonNode chosen) throws IOException {
        JsonNode committed = committed(resource);
        return GoldenFile.firstDifference(committed, chosen).or(() -> GoldenFile.firstDifference(chosen, committed));
    }

    /** A sweep is not asked for the two events of ground. That holds only while no standard list names a spell that lays any. */
    @Test
    void noStandardListLaysGroundSoNoSweepIsAskedForItsEvents() {
        List<String> standard = new ArrayList<>();
        for (BuildClass buildClass : BuildClass.values()) {
            for (int level = 1; level <= 20; level++) {
                SpellRules rules = ClassKit.load(source, buildClass.code(), level).spellRules();
                SpellPicks lists = rules.lists(new SpellPicks(null, null, null, null));
                standard.addAll(rules.alwaysPrepared());
                standard.addAll(lists.prepared());
                standard.addAll(lists.magicalDiscoveries() == null ? List.of() : lists.magicalDiscoveries());
            }
        }

        assertThat(standard.stream().distinct().map(SpellCatalog.all()::get).filter(Objects::nonNull).map(Spell::kind).toList())
                .isNotEmpty()
                .noneMatch(GoldenInputsTest::laysGround);
    }

    private static boolean laysGround(SpellKind kind) {
        return kind instanceof SpellKind.HurtfulGround || kind instanceof SpellKind.Control control && control.roughens();
    }

    /** The comparison is not a formality: one seed, one score or one monster changed by hand is seen. */
    @Test
    void anInputEditedByHandIsToldFromWhatTheGeneratorChooses() throws IOException {
        ObjectNode otherSeed = inputs.optimizerInput();
        ((ObjectNode) otherSeed.get("runs").get(3).get("spec")).put("seed", 3);
        assertThat(difference("opt-input.json", otherSeed)).hasValueSatisfying(where -> assertThat(where).contains("runs").contains("seed"));
        ObjectNode otherHero = inputs.evaluatorInput();
        ((ObjectNode) otherHero.get("heroes").get(0).get("genome")).put("weaponName", "Greatsword");
        assertThat(difference("eval-input.json", otherHero)).hasValueSatisfying(where -> assertThat(where).contains("weaponName"));
        ObjectNode aHeroLess = inputs.evaluatorInput();
        ((ObjectNode) aHeroLess.get("heroes").get(47)).remove("role");
        assertThat(difference("eval-input.json", aHeroLess)).isPresent();
        // The sweep of another seed is another input, so a seed picked by hand is seen too.
        assertThat(difference("build-sweep.json.gz", inputs.sweepOf(2))).isPresent();
        assertThat(difference("build-sweep.json.gz", inputs.sweepOf(1))).isEmpty();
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
                .containsExactly(tuple(3, 0), tuple(5, 1), tuple(11, 1), tuple(17, 0));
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
        assertThat(inputs.pool(3)).isNotEmpty().contains("goblin-warrior", "owlbear").doesNotContain("goblin-minion", "troll");
    }

    @Test
    void aSweepHoldsEveryKindOfEventAndEnoughOfThoseOnlyMonstersMake() {
        Map<String, Integer> kinds = new HashMap<>();
        for (int i = 0; i < GoldenInputs.EVENT_KINDS - 3; i++) {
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
        Map<String, Integer> oneKindShort = new HashMap<>(kinds);
        oneKindShort.remove("kind-0");
        assertThat(GoldenInputs.holdsEveryKind(oneKindShort)).isFalse();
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
