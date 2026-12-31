package org.omnomnom.dnd.sim.testsupport;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.FightGoldens;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.opt.search.Nsga2;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;
import org.omnomnom.dnd.sim.domain.scenario.Difficulty;
import org.omnomnom.dnd.sim.domain.scenario.XpBudget;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Chooses the inputs of the golden tests that hold characters and optimizer runs, by rule and from nothing but this
 * repository: {@code reference/opt-input.json}, {@code reference/eval-input.json} and
 * {@code reference/build-sweep.json.gz}. The same engine always chooses the same inputs.
 *
 * <pre>
 * ./gradlew :sim-domain:chooseGoldenInputs      then      ./gradlew recordGoldenFiles
 * </pre>
 *
 * <p>Every hero is drawn with {@link Genomes#randomGenome}, so it is a legal character as it is written. Where an
 * input has to make the engine show something (an optimizer run that ends on three fronts, a sweep that logs every
 * kind of event), the seed is the smallest that does, and the generator fails, naming what it looked for, if none
 * does: that is a finding about the libraries or the engine, not something to work around with a hand-picked seed.
 *
 * <p>The committed files are held to this generator: {@code GoldenInputsTest} generates them again and compares, so
 * none can be edited by hand. Choose the inputs again when that test says the generator chooses otherwise now, or a
 * golden test says they no longer hold what they should (both name this task), and not otherwise: an input that
 * changes hands the recorder a reason for every changed outcome of its file, and the guard on the rules version then
 * speaks only through the golden files of the inputs that stayed.
 */
public final class GoldenInputs {

    /** The checkpoint levels the service builds heroes and libraries for. */
    static final List<Integer> LEVELS = List.of(3, 5, 11, 17);

    /** How many builds of each class at each level the optimizer input holds. */
    static final int BUILDS_A_CLASS = 4;

    /** The highest seed tried for an optimizer run, and for the build sweep. */
    static final int MAX_RUN_SEED = 64;
    static final int MAX_SWEEP_SEED = 16;

    static final int SWEEP_FIGHTS = 220;

    /** What the build sweep has to log at least, beside one event of every kind there is. */
    static final Map<String, Integer> SWEEP_NEEDS = Map.of("legendary", 50, "recharge", 50, "ability", 100);
    /**
     * The kinds only ground that stays makes. No standard spell list names a spell that lays ground, so no hero built
     * by rule can log them: {@code GoldenInputsTest} holds that, and fails the day a list names one.
     */
    static final Set<String> KINDS_OF_GROUND = Set.of("groundLaid", "groundLifted");
    /** The events a log names otherwise than the engine does. */
    private static final Map<String, String> LOGGED_AS =
            Map.of("SpellCast", "spell", "AbilityUse", "ability", "ConditionChange", "condition");
    /** The kinds of event a sweep logs, as a log names them: read off the engine, so that a new one is asked for unbidden. */
    static final Set<String> KINDS_ASKED = Arrays.stream(CombatEvent.class.getPermittedSubclasses())
            .map(GoldenInputs::loggedAs)
            .filter(kind -> !KINDS_OF_GROUND.contains(kind))
            .collect(Collectors.toUnmodifiableSet());

    private static final long BUILD_SEED = 20261011;
    private static final long POINT_SEED = 20261012;

    private static final String LEVEL = "level";
    private static final String GENOME = "genome";
    private static final String CLASSES = "classes";
    private static final String SCENARIOS = "scenarios";
    private static final String POLICY = "policy";

    /** The party slot the hero of a class takes in the evaluator input. */
    static final Map<BuildClass, Role> ROLE_OF = Map.ofEntries(
            Map.entry(BuildClass.FIGHTER, Role.TANK), Map.entry(BuildClass.BARBARIAN, Role.TANK), Map.entry(BuildClass.PALADIN, Role.TANK),
            Map.entry(BuildClass.ROGUE, Role.BURST), Map.entry(BuildClass.MONK, Role.BURST),
            Map.entry(BuildClass.RANGER, Role.SUSTAINED_DPS), Map.entry(BuildClass.WARLOCK, Role.SUSTAINED_DPS),
            Map.entry(BuildClass.WIZARD, Role.CONTROLLER), Map.entry(BuildClass.SORCERER, Role.CONTROLLER),
            Map.entry(BuildClass.CLERIC, Role.HEALER), Map.entry(BuildClass.DRUID, Role.HEALER), Map.entry(BuildClass.BARD, Role.BUFFER));

    /**
     * An optimizer run to record.
     *
     * @param classes the classes the run is limited to; empty for all
     * @param threeFronts whether the run has to end on three fronts; a run of several generations ends on one front
     *     whatever the library, and is recorded for its breeding and selection
     */
    record Slot(String name, int level, int population, int generations, int evalRuns, List<BuildClass> classes, boolean threeFronts) {}

    static final List<Slot> SLOTS = List.of(
            new Slot("A", 3, 16, 0, 4, List.of(), true),
            new Slot("B", 5, 16, 1, 4, List.of(), true),
            new Slot("C", 11, 16, 1, 4, List.of(), true),
            new Slot("D", 17, 16, 0, 4, List.of(), true),
            new Slot("E", 3, 12, 4, 2, List.of(BuildClass.FIGHTER, BuildClass.BARBARIAN, BuildClass.WIZARD, BuildClass.CLERIC), false),
            new Slot("F", 5, 16, 6, 2, List.of(), false));

    private final ContentSource source;
    private final MonsterCatalog monsters;
    private final Map<Integer, MartialCatalog> catalogs = new HashMap<>();

    GoldenInputs(ContentSource source) {
        this.source = source;
        this.monsters = MonsterCatalog.load(source);
    }

    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("usage: <directory of the reference inputs>");
        }
        Path directory = Path.of(args[0]);
        try (SqliteContentSource source = SqliteContentSource.open()) {
            GoldenInputs inputs = new GoldenInputs(source);
            Files.writeString(directory.resolve("opt-input.json"), inputs.optimizerInput() + "\n");
            Files.writeString(directory.resolve("eval-input.json"), GoldenFile.render(inputs.evaluatorInput()) + "\n");
            Files.write(directory.resolve("build-sweep.json.gz"), gzip(inputs.buildSweep() + "\n"));
        }
    }

    private static byte[] gzip(String text) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return bytes.toByteArray();
    }

    private MartialCatalog catalog(int level) {
        return catalogs.computeIfAbsent(level, l -> MartialCatalog.load(source, monsters, l));
    }

    private static ObjectNode object() {
        return TestJson.MAPPER.createObjectNode();
    }

    private static <T> T pick(List<T> list, Rng rng) {
        return list.get((int) Math.floor(rng.next() * list.size()));
    }

    /** A whole number from {@code low} to {@code high}, both included. */
    private static int between(int low, int high, Rng rng) {
        return low + (int) Math.floor(rng.next() * (high - low + 1));
    }

    // ---- builds --------------------------------------------------------------------------------

    /** Four builds of every class at every checkpoint level, each a legal character as written. */
    List<ObjectNode> builds() {
        LabeledRandom random = new LabeledRandom(BUILD_SEED);
        List<ObjectNode> out = new ArrayList<>();
        for (int level : LEVELS) {
            for (BuildClass c : BuildClass.ALL_CLASSES) {
                for (int i = 0; i < BUILDS_A_CLASS; i++) {
                    Genome g = Genomes.randomGenome(catalog(level), random, "b:" + level + ":" + c.code() + ":" + i, List.of(c));
                    ObjectNode build = object();
                    build.put(LEVEL, level);
                    build.set(GENOME, GenomeJson.write(g));
                    out.add(build);
                }
            }
        }
        return out;
    }

    // ---- the optimizer input -------------------------------------------------------------------

    /** The document of {@code opt-input.json}. */
    ObjectNode optimizerInput() {
        ObjectNode doc = object();
        doc.put("$comment", "Chosen by ./gradlew :sim-domain:chooseGoldenInputs (GoldenInputs). Do not edit.");
        ArrayNode operators = doc.putArray("operators");
        for (int i = 0; i < 90; i++) {
            ObjectNode chain = operators.addObject();
            if (i % 3 == 2) {
                chain.putArray(CLASSES).add("fighter").add("wizard").add("monk");
            } else {
                chain.putNull(CLASSES);
            }
        }
        List<ObjectNode> builds = builds();
        doc.putArray("builds").addAll(builds);
        doc.set("sortCases", sortCases());
        ArrayNode runs = doc.putArray("runs");
        SLOTS.forEach(slot -> runs.add(run(slot)));
        // Every build is given its days: at each level some clear one and some never do.
        ArrayNode days = doc.putArray("campaignCases");
        builds.forEach(b -> days.add(b.deepCopy()));
        doc.set("anchors", anchors());
        return doc;
    }

    /** Six sets of points with ties, for the sort and crowding cores: 12 to 47 points of small or larger whole numbers. */
    private static ArrayNode sortCases() {
        LabeledRandom random = new LabeledRandom(POINT_SEED);
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (int c = 0; c < 6; c++) {
            Rng rng = random.stream("pts:" + c);
            ArrayNode points = out.addObject().putArray("points");
            for (int p = 0; p < 12 + c * 7; p++) {
                ArrayNode point = points.addArray();
                for (int axis = 0; axis < 6; axis++) {
                    point.add((int) Math.floor(rng.next() * (c % 2 == 0 ? 4 : 50)));
                }
            }
        }
        return out;
    }

    /** The vectors normalized against the anchor at levels 3 and 11: one the reference engine once computed, and two made up. */
    private static ArrayNode anchors() {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        double[][] first = {{0.4, 33.5, 0.16428571428571428, -32.3, 0, 0}, {0.125, 81.875, 0.002717391304347826, -44.75, 0, 0}};
        int[] levels = {3, 11};
        for (int i = 0; i < levels.length; i++) {
            ObjectNode anchor = out.addObject();
            anchor.put(LEVEL, levels[i]);
            ArrayNode vectors = anchor.putArray("vectors");
            for (double[] vector : new double[][] {first[i], {0.5, 40, 0.3, -20, 1, 0}, {1, 0, 0, -50, 0, 3}}) {
                ArrayNode v = vectors.addArray();
                for (double x : vector) {
                    v.add(x);
                }
            }
        }
        return out;
    }

    /** The run of a slot under the smallest seed that fulfils the slot's condition. */
    private ObjectNode run(Slot slot) {
        for (int seed = 1; seed <= MAX_RUN_SEED; seed++) {
            Nsga2.Options options = Nsga2.Options.defaults().withPopulation(slot.population()).withGenerations(slot.generations())
                    .withEvalRuns(slot.evalRuns()).withClasses(slot.classes().isEmpty() ? null : slot.classes());
            Nsga2.Result result = Nsga2.run(catalog(slot.level()), new LabeledRandom(seed), options);
            if (fulfils(slot, result)) {
                return runJson(slot, seed);
            }
        }
        throw new IllegalStateException("slot " + slot.name() + " (level " + slot.level() + ", " + slot.generations()
                + " generations): no seed from 1 to " + MAX_RUN_SEED + " gives a run that "
                + (slot.threeFronts() ? "ends with four builds, two of them on the front, and three ranks" : "ends with four builds")
                + ". The solo library of that level no longer tells builds apart: see docs/scenarios.md.");
    }

    /** Whether a run holds what its slot is recorded for. */
    static boolean fulfils(Slot slot, Nsga2.Result result) {
        long builds = result.population().stream().map(i -> Genomes.key(i.genome())).distinct().count();
        if (!slot.threeFronts()) {
            return builds >= 4;
        }
        long onTheFront = result.front().stream().map(i -> Genomes.key(i.genome())).distinct().count();
        long ranks = result.population().stream().map(Nsga2.Individual::rank).distinct().count();
        return builds >= 4 && onTheFront >= 2 && ranks >= 3;
    }

    private static ObjectNode runJson(Slot slot, int seed) {
        ObjectNode run = object();
        for (String part : new String[] {"spec", "config"}) {
            ObjectNode n = run.putObject(part);
            n.put(LEVEL, slot.level());
            n.put("seed", seed);
            n.put("populationSize", slot.population());
            n.put("generations", slot.generations());
            n.put("evalRuns", slot.evalRuns());
        }
        ObjectNode spec = (ObjectNode) run.get("spec");
        if (slot.classes().isEmpty()) {
            spec.putNull(CLASSES);
        } else {
            ArrayNode classes = spec.putArray(CLASSES);
            slot.classes().forEach(c -> classes.add(c.code()));
        }
        return run;
    }

    // ---- the evaluator input -------------------------------------------------------------------

    /** The document of {@code eval-input.json}: the first build of each class at each level, in the party slot of its class's role. */
    ObjectNode evaluatorInput() {
        ObjectNode doc = object();
        doc.put("$comment", "Chosen by ./gradlew :sim-domain:chooseGoldenInputs (GoldenInputs). Do not edit.");
        doc.put("soloRuns", 4);
        doc.put("partyRuns", 2);
        ArrayNode heroes = doc.putArray("heroes");
        List<ObjectNode> builds = builds();
        for (int i = 0; i < builds.size(); i += BUILDS_A_CLASS) {
            ObjectNode build = builds.get(i);
            Genome genome = GenomeJson.read(build.get(GENOME));
            ObjectNode hero = heroes.addObject();
            hero.put("name", genome.classSlug().code() + "-" + build.get(LEVEL).asInt());
            hero.put(LEVEL, build.get(LEVEL).asInt());
            hero.put("role", ROLE_OF.get(genome.classSlug()).code());
            hero.set(GENOME, build.get(GENOME));
        }
        return doc;
    }

    // ---- the build sweep -----------------------------------------------------------------------

    /**
     * The monsters a fight of a level draws from: every monster of the seed that has an attack and whose XP lies between
     * a quarter of one character's Low budget and the High budget of four, in slug order. Monsters the engine plays
     * only in part are in the pool on purpose: the sweep pins the engine, and what it pins should include every kind
     * of stat block.
     */
    List<String> pool(int level) {
        Map<Double, Integer> xpByCr = source.xpByChallengeRating();
        double lowest = XpBudget.perCharacter(level, Difficulty.LOW) / 4.0;
        int highest = XpBudget.of(level, Difficulty.HIGH, 4);
        Predicate<MonsterTemplate> inBudget = t -> xpByCr.containsKey(t.cr()) && xpByCr.get(t.cr()) >= lowest && xpByCr.get(t.cr()) <= highest;
        return monsters.all().stream().filter(t -> !t.attacks().isEmpty()).filter(inBudget).map(MonsterTemplate::slug)
                .sorted(Comparator.naturalOrder()).toList();
    }

    private static String loggedAs(Class<?> event) {
        String name = event.getSimpleName();
        return LOGGED_AS.getOrDefault(name, Character.toLowerCase(name.charAt(0)) + name.substring(1));
    }

    /** The document of {@code build-sweep.json.gz}: the sweep of the smallest seed that logs what a sweep has to. */
    ObjectNode buildSweep() throws IOException {
        Set<String> missing = new TreeSet<>();
        for (int seed = 1; seed <= MAX_SWEEP_SEED; seed++) {
            ObjectNode doc = sweepOf(seed);
            Map<String, Integer> kinds = FightGoldens.eventKinds(doc.get(SCENARIOS), source);
            if (holdsEveryKind(kinds)) {
                return doc;
            }
            missing.addAll(KINDS_ASKED);
            missing.removeAll(kinds.keySet());
        }
        throw new IllegalStateException("no build sweep of a seed from 1 to " + MAX_SWEEP_SEED + " logs every kind of event with at least "
                + SWEEP_NEEDS + ": look at what the engine no longer logs, first of all " + missing);
    }

    /** Whether a sweep logs every kind of event, and enough of the kinds only monsters make. */
    static boolean holdsEveryKind(Map<String, Integer> kinds) {
        return kinds.keySet().containsAll(KINDS_ASKED) && SWEEP_NEEDS.entrySet().stream().allMatch(need -> kinds.getOrDefault(need.getKey(), 0) >= need.getValue());
    }

    /** 220 fights of one to four party members against one to four monsters, on a 24 by 12 open grid, four rounds long. */
    ObjectNode sweepOf(int seed) {
        LabeledRandom random = new LabeledRandom(seed);
        ObjectNode doc = object();
        doc.put("$comment", "Chosen by ./gradlew :sim-domain:chooseGoldenInputs (GoldenInputs), seed " + seed
                + ". Heroes are genomes built by Genomes.build; do not edit.");
        ArrayNode fights = doc.putArray(SCENARIOS);
        for (int n = 0; n < SWEEP_FIGHTS; n++) {
            fights.add(fight(n, random));
        }
        return doc;
    }

    private ObjectNode fight(int n, LabeledRandom random) {
        String label = "build:" + n;
        Rng rng = random.stream(label);
        int level = pick(LEVELS, rng);
        Set<List<Integer>> taken = new HashSet<>();
        ObjectNode fight = object();
        fight.put("name", String.format("build-%03d", n));
        fight.put("seed", 1 + (long) Math.floor(rng.next() * Integer.MAX_VALUE));
        fight.put("roundCap", 4);
        fight.putObject("grid").put("width", 24).put("height", 12);
        ArrayNode combatants = fight.putArray("combatants");
        int members = between(1, 4, rng);
        for (int i = 0; i < members; i++) {
            combatants.add(member(i, level, rng, random, label, taken));
        }
        List<String> pool = pool(level);
        int enemies = between(1, 4, rng);
        for (int i = 0; i < enemies; i++) {
            ObjectNode enemy = combatant("e" + i, "enemy", freeCell(8, 20, rng, taken));
            enemy.put("monster", pick(pool, rng));
            combatants.add(enemy);
        }
        ObjectNode plans = fight.putObject("plans");
        combatants.forEach(c -> plans.putArray(c.get("id").asString()).add(POLICY));
        return fight;
    }

    /** A party member: one in four a filler of the reference party, the others heroes of any class; one in seven starts hurt. */
    private ObjectNode member(int i, int level, Rng rng, LabeledRandom random, String label, Set<List<Integer>> taken) {
        ObjectNode member = combatant("p" + i, "party", freeCell(1, 4, rng, taken));
        if (rng.next() < 0.25) {
            member.put("filler", pick(List.of(Role.values()), rng).code());
            member.put(LEVEL, level);
        } else {
            ObjectNode hero = member.putObject(RecipeFactory.HERO);
            hero.put(LEVEL, level);
            hero.set(GENOME, GenomeJson.write(Genomes.randomGenome(catalog(level), random, label + ":hero:" + i, null)));
        }
        if (rng.next() < 1.0 / 7) {
            member.put("startHp", pick(List.of(0, 1, 5, 12), rng));
        }
        return member;
    }

    private static ObjectNode combatant(String id, String side, List<Integer> cell) {
        ObjectNode c = object();
        c.put("id", id);
        c.put("name", id);
        c.put("side", side);
        c.putArray("position").add(cell.get(0)).add(cell.get(1));
        return c;
    }

    /** A cell of the columns given and the rows 1 to 10 that nobody has yet: the engine refuses two creatures on one cell. */
    private static List<Integer> freeCell(int firstColumn, int lastColumn, Rng rng, Set<List<Integer>> taken) {
        List<Integer> cell = List.of(between(firstColumn, lastColumn, rng), between(1, 10, rng));
        while (!taken.add(cell)) {
            cell = List.of(between(firstColumn, lastColumn, rng), between(1, 10, rng));
        }
        return cell;
    }
}
