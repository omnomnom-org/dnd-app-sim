package org.omnomnom.dnd.sim.domain.opt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.opt.search.Nsga2;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.JsonNode;

/**
 * Compares the parts of the optimizer that are pure functions with the original TypeScript ones
 * ({@code tools/reference/gen-opt.mts}): the genome operators draw for draw, which fight nothing and depend only on
 * the labelled random streams and the fixed lists of weapons and armor, and the NSGA-II sort and crowding cores on
 * tied synthetic points. Everything that runs fights (the solo evaluator, full NSGA-II runs with their reports, the
 * adventuring day, the anchor) is compared with this engine's own recorded behaviour in {@link OptimizerGoldenTest}.
 */
class OptimizerParityTest {

    private static final double EPS = 1e-9;

    static SqliteContentSource source;
    static MonsterCatalog monsters;
    static JsonNode expected;
    static final Map<Integer, MartialCatalog> catalogs = new HashMap<>();

    @BeforeAll
    static void open() throws Exception {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.loadLegacy(source);
        expected = TestJson.load("/reference/opt-expected.json");
    }

    @AfterAll
    static void close() {
        source.close();
    }

    static MartialCatalog catalog(int level) {
        return catalogs.computeIfAbsent(level, l -> MartialCatalog.load(source, monsters, l));
    }

    static Genome genome(JsonNode n) {
        List<Integer> assignment = new ArrayList<>();
        n.get("abilityAssignment").forEach(a -> assignment.add(a.asInt()));
        return new Genome(
                BuildClass.fromCode(n.get("classSlug").asString()),
                assignment,
                n.get("weaponName").asString(),
                n.hasNonNull("armorName") ? n.get("armorName").asString() : null,
                n.get("shield").asBoolean(),
                n.get("twoHanded").asBoolean(),
                n.hasNonNull("fightingStyle") ? FightingStyle.valueOf(n.get("fightingStyle").asString().toUpperCase().replace('-', '_')) : null);
    }

    static List<BuildClass> classes(JsonNode n) {
        if (n == null || n.isNull()) {
            return null;
        }
        List<BuildClass> out = new ArrayList<>();
        n.forEach(c -> out.add(BuildClass.fromCode(c.asString())));
        return out;
    }

    static double[] vec(JsonNode n) {
        double[] v = new double[n.size()];
        for (int i = 0; i < v.length; i++) {
            v[i] = n.get(i).isString() ? Double.POSITIVE_INFINITY : n.get(i).asDouble();
        }
        return v;
    }

    private static void assertVec(double[] got, JsonNode want, String what) {
        assertThat(got).as(what).hasSize(want.size());
        for (int i = 0; i < got.length; i++) {
            if (want.get(i).isString()) {
                assertThat(got[i]).as(what + "[" + i + "]").isEqualTo(Double.POSITIVE_INFINITY);
            } else {
                assertThat(got[i]).as(what + "[" + i + "]").isCloseTo(want.get(i).asDouble(), within(EPS));
            }
        }
    }

    @Test
    void genomeOperatorsDrawForDraw() {
        MartialCatalog cat = catalog(3);
        LabeledRandom random = new LabeledRandom(20261010);
        JsonNode chains = expected.get("operators");
        assertThat(chains.size()).isEqualTo(90);
        for (int i = 0; i < chains.size(); i++) {
            JsonNode c = chains.get(i);
            List<BuildClass> classes = classes(c.get("classes"));
            Genome g = Genomes.randomGenome(cat, random, "r:" + i, classes);
            assertThat(g).as("random " + i).isEqualTo(genome(c.get("g")));
            Genome m = Genomes.mutate(g, cat, random, "m:" + i, classes);
            assertThat(m).as("mutate " + i).isEqualTo(genome(c.get("m")));
            Genome m2 = Genomes.mutate(m, cat, random, "m2:" + i, classes);
            assertThat(m2).as("mutate again " + i).isEqualTo(genome(c.get("m2")));
            Genome g2 = Genomes.randomGenome(cat, random, "r2:" + i, null);
            assertThat(g2).as("random 2 " + i).isEqualTo(genome(c.get("g2")));
            Genome x = Genomes.crossover(g, g2, cat, random, "x:" + i);
            assertThat(x).as("crossover " + i).isEqualTo(genome(c.get("x")));
            assertThat(List.of(Genomes.key(g), Genomes.key(m), Genomes.key(x))).as("keys " + i)
                    .containsExactly(c.get("keys").get(0).asString(), c.get("keys").get(1).asString(), c.get("keys").get(2).asString());
        }
    }

    @Test
    void sortAndCrowdingCoresMatchOnTiedPoints() {
        for (JsonNode c : expected.get("sortCases")) {
            List<double[]> points = new ArrayList<>();
            c.get("points").forEach(p -> points.add(vec(p)));
            List<List<Integer>> fronts = Nsga2.fastNonDominatedSort(points);
            JsonNode wantFronts = c.get("fronts");
            assertThat(fronts).hasSize(wantFronts.size());
            for (int f = 0; f < fronts.size(); f++) {
                List<Integer> want = new ArrayList<>();
                wantFronts.get(f).forEach(i -> want.add(i.asInt()));
                assertThat(fronts.get(f)).as("front " + f).containsExactlyElementsOf(want);
                assertVec(Nsga2.crowdingDistances(points, fronts.get(f)), c.get("crowding").get(f), "crowding of front " + f);
            }
        }
    }
}
