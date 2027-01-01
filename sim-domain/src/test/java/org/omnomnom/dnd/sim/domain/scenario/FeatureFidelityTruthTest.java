package org.omnomnom.dnd.sim.domain.scenario;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.function.Predicate;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.build.CasterPackage;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.FreeCast;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.opt.campaign.Campaign;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Seeds;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/**
 * Holds the table of features against the fights. A feature graded as played has to show: a hero who lacks it fights,
 * or is built, otherwise, or, where no hero can lack it, an event of the fight shows it. A feature graded as not played,
 * or as without effect, must be one the hero can lose without any fight of levels 5 and 20 changing.
 *
 * <p>The second holds much less than the first. These rows are of features that are played, and could be graded as not
 * played and stay green here. Losing them takes nothing from the hero that this test can see: both Unarmored Defenses,
 * Lay on Hands, Eldritch Invocations, Fiend Spells, Metamagic. They work between the fights of a day only: Arcane
 * Recovery, Sorcerous Restoration, Natural Recovery. The two fights of each scenario at those levels do not show them:
 * Persistent Rage, Empowered Strikes, Aura of Courage, Sculpt Spells, Nature's Ward, Roving, the Ranger's Epic Boon.
 * So a change that plays a feature which is graded as not played is said here only if those fights show it.
 *
 * <p>Each row says how it shows ({@code shown}): {@code fight@L} in the solo and party scenarios of level L,
 * {@code duel@L:monster} against that monster alone, {@code day@L} over adventuring days, {@code sign@L} by an event
 * that nothing else of the hero makes, {@code built} on the built hero.
 */
class FeatureFidelityTruthTest {

    private static final String HERO = "hero";
    /** How often each scenario is fought to find a difference; fewer at the levels whose fights are long. */
    private static final int RUNS = 3;
    private static final int RUNS_FROM_SEVENTEEN = 2;
    /** How often each scenario is fought where nothing may differ. */
    private static final int RUNS_UNCHANGED = 2;
    private static final int DUEL_SEEDS = 3;
    /**
     * The proofs that show in few fights only, and how often each scenario, or the duel, is fought for them: with the
     * usual number they would hang on the seed.
     */
    private static final Map<String, Integer> SELDOM = Map.of(
            "bard-countercharm", 30,
            "devotion-aura-of-devotion", 12,
            "ranger-roving", 24,
            "druid-wild-shape", 30);
    private static final int DAYS = 60;
    private static final int[] UNCHANGED_LEVELS = {5, 20};
    private static final int HIGHEST_SPELL = 9;
    private static final String EPIC_BOON = "-epic-boon";

    /** What the fights of one level are made of, and the base logs fought so far, by class. */
    private record Level(MartialCatalog catalog, Map<Role, Fillers.Filler> fillers, List<Scenario> solo,
            List<PartyScenario> party, Map<String, Map<Integer, List<CombatEvent>>> fought) {}

    private static SqliteContentSource source;
    private static MonsterCatalog monsters;
    private static final Map<Integer, Level> LEVELS = new HashMap<>();

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
    }

    @AfterAll
    static void close() {
        source.close();
        LEVELS.clear();
    }

    // ---- played -------------------------------------------------------------------------------

    static Stream<Arguments> playedRows() {
        try (SqliteContentSource seed = SqliteContentSource.open()) {
            return seed.featureFidelity().stream()
                    .filter(row -> row.shown() != null)
                    .map(row -> Arguments.of(row.classSlug(), row.slug(), row.shown()))
                    .toList()
                    .stream();
        }
    }

    @ParameterizedTest(name = "{1} {2}")
    @MethodSource("playedRows")
    void aFeatureGradedAsPlayedShows(String classSlug, String slug, String shown) {
        if ("built".equals(shown)) {
            assertBuiltShows(classSlug, slug);
            return;
        }
        String[] kindAndRest = shown.split("@", 2);
        String[] levelAndMonster = kindAndRest[1].split(":", 2);
        int level = Integer.parseInt(levelAndMonster[0]);
        switch (kindAndRest[0]) {
            case "fight" -> assertThat(firstChangedFight(classSlug, slug, level,
                            SELDOM.getOrDefault(slug, level < 17 ? RUNS : RUNS_FROM_SEVENTEEN)))
                    .as("a fight that a hero without %s fights otherwise", slug).isPresent();
            case "duel" -> assertThat(IntStream.range(0, SELDOM.getOrDefault(slug, DUEL_SEEDS)).anyMatch(seed -> !duel(
                            classSlug, level(level).catalog(), levelAndMonster[1], seed)
                            .equals(duel(classSlug, without(classSlug, slug, level), levelAndMonster[1], seed))))
                    .as("a duel against %s that a hero without %s fights otherwise", levelAndMonster[1], slug).isTrue();
            case "day" -> assertThat(day(classSlug, without(classSlug, slug, level)))
                    .as("days of a hero without %s", slug).isNotEqualTo(day(classSlug, level(level).catalog()));
            case "sign" -> assertSign(classSlug, slug, level);
            default -> throw new AssertionError("no way to show a feature: " + shown);
        }
    }

    /** What a feature changes about the hero before any fight. */
    private static void assertBuiltShows(String classSlug, String slug) {
        if (slug.endsWith(EPIC_BOON)) {
            AbilityScores with = built(classSlug, level(19).catalog()).abilities();
            AbilityScores lacking = built(classSlug, without(classSlug, slug, 19)).abilities();
            assertThat(with).as("the scores of a hero without %s", slug).isNotEqualTo(lacking);
            return;
        }
        Combatant hero = built(classSlug, level(5).catalog());
        AbilityScores scores = hero.abilities();
        switch (slug) {
            case "barbarian-unarmored-defense" ->
                assertThat(hero.ac()).isEqualTo(10 + scores.modifier(Ability.DEX) + scores.modifier(Ability.CON));
            case "monk-unarmored-defense" ->
                assertThat(hero.ac()).isEqualTo(10 + scores.modifier(Ability.DEX) + scores.modifier(Ability.WIS));
            // Agonizing Blast: the blast that adds Charisma to its damage.
            case "warlock-eldritch-invocations" ->
                assertThat(hero.cantrips()).containsExactly(SpellCatalog.ELDRITCH_BLAST);
            default -> throw new AssertionError("no way to see on the built hero: " + slug);
        }
    }

    private static void assertSign(String classSlug, String slug, int level) {
        Predicate<List<CombatEvent>> sign = switch (slug) {
            case "paladin-lay-on-hands" -> log -> log.stream()
                    .anyMatch(e -> e instanceof CombatEvent.Heal(var healer, var target, var amount) && HERO.equals(healer));
            case "sorcerer-metamagic" -> log -> mostInOneTurn(log, e -> spellCast(e) != null) > 1;
            case "monk-martial-arts" -> log -> mostInOneTurn(log, FeatureFidelityTruthTest::attacks) > 1;
            case "fiend-patron-fiend-spells" -> log -> log.stream()
                    .anyMatch(e -> SpellCatalog.FIREBALL.name().equals(spellCast(e)));
            default -> throw new AssertionError("no sign is known for " + slug);
        };
        assertThat(showsSign(classSlug, level(level).catalog(), level, sign)).as("the sign of %s", slug).isTrue();
        // Only the Sorcery Points Metamagic spends can be taken away. The other signs have no such hero: without
        // Martial Arts there is no die for the strike, and Lay on Hands and the patron's spells are given whatever the
        // class says it has.
        if ("sorcerer-metamagic".equals(slug)) {
            assertThat(showsSign(classSlug, without(classSlug, "sorcerer-font-of-magic", level), level, sign))
                    .as("two spells in a turn of a sorcerer without points").isFalse();
        }
    }

    /** The spell the hero casts in an event, or null for any other event. */
    private static String spellCast(CombatEvent event) {
        if (event instanceof CombatEvent.SpellCast(var caster, var spell, var slot, var targets, var damage, var taken,
                var healing, var cost) && HERO.equals(caster)) {
            return spell;
        }
        return null;
    }

    private static boolean attacks(CombatEvent event) {
        return event instanceof CombatEvent.Attack(var attacker, var target, var weapon, var d20, var hit, var crit,
                var damage, var taken) && HERO.equals(attacker);
    }

    private static boolean showsSign(String classSlug, MartialCatalog catalog, int level, Predicate<List<CombatEvent>> sign) {
        return IntStream.range(0, fights(level, RUNS)).anyMatch(i -> sign.test(fight(classSlug, catalog, level, RUNS, i)));
    }

    /** The most events of a kind the hero makes in one of its own turns. */
    private static int mostInOneTurn(List<CombatEvent> log, Predicate<CombatEvent> counted) {
        int most = 0;
        int now = 0;
        boolean own = false;
        for (CombatEvent event : log) {
            if (event instanceof CombatEvent.Turn(var id, var round)) {
                own = HERO.equals(id);
                now = 0;
            } else if (own && counted.test(event)) {
                now++;
                most = Math.max(most, now);
            }
        }
        return most;
    }

    // ---- not played ---------------------------------------------------------------------------

    static Stream<Arguments> unplayedRows() {
        try (SqliteContentSource seed = SqliteContentSource.open()) {
            List<FeatureFidelity> rows = seed.featureFidelity();
            List<Arguments> out = new ArrayList<>();
            for (int level : UNCHANGED_LEVELS) {
                Map<String, FeatureFidelity> held = new HashMap<>();
                rows.stream().filter(row -> row.from() <= level).forEach(row -> held.merge(row.slug(), row,
                        (earlier, later) -> later.from() > earlier.from() ? later : earlier));
                rows.stream()
                        .filter(row -> held.get(row.slug()) == row)
                        .filter(row -> row.grade() == SpellGrade.NOT_PLAYED || row.grade() == SpellGrade.NO_EFFECT)
                        .forEach(row -> out.add(Arguments.of(row.classSlug(), row.slug(), level)));
            }
            return out.stream();
        }
    }

    @ParameterizedTest(name = "{1} at {2}")
    @MethodSource("unplayedRows")
    void aFeatureGradedAsNotPlayedChangesNoFight(String classSlug, String slug, int level) {
        assertThat(firstChangedFight(classSlug, slug, level, RUNS_UNCHANGED))
                .as("the first fight that a hero without %s fights otherwise: its row is out of date", slug).isEmpty();
    }

    /** No row may say that a standard list stops at level 3: each full caster's reaches past it, and holds level 9. */
    @ParameterizedTest
    @ValueSource(strings = {"bard", "cleric", "sorcerer", "warlock", "wizard"})
    void theStandardListOfAFullCasterReachesTheNinthLevel(String classSlug) {
        CasterPackage caster = ClassKit.load(source, classSlug, 20).casterPackage();

        // A warlock has the spells above level 5 as its Mystic Arcanum, which it casts without a slot.
        assertThat(Stream.concat(caster.spells().stream(), caster.freeCasts().stream().map(FreeCast::spell)))
                .as("the standard list of the %s", classSlug)
                .extracting(Spell::level).contains(HIGHEST_SPELL);
        assertThat(source.featureFidelity()).filteredOn(row -> row.classSlug().equals(classSlug) && row.text() != null)
                .isNotEmpty()
                .extracting(FeatureFidelity::text)
                .noneMatch(text -> text.contains("above level 3"));
    }

    // ---- the fights ---------------------------------------------------------------------------

    private static OptionalInt firstChangedFight(String classSlug, String slug, int level, int runs) {
        MartialCatalog lacking = without(classSlug, slug, level);
        return IntStream.range(0, fights(level, runs))
                .filter(i -> !base(classSlug, level, runs, i).equals(fight(classSlug, lacking, level, runs, i)))
                .findFirst();
    }

    private static List<CombatEvent> base(String classSlug, int level, int runs, int index) {
        Level of = level(level);
        return of.fought().computeIfAbsent(classSlug + " " + runs, key -> new HashMap<>())
                .computeIfAbsent(index, i -> fight(classSlug, of.catalog(), level, runs, i));
    }

    private static int fights(int level, int runs) {
        return (level(level).solo().size() + level(level).party().size()) * runs;
    }

    /** One fight of a level: the solo scenarios first, then the party's, each {@code runs} times. */
    private static List<CombatEvent> fight(String classSlug, MartialCatalog catalog, int level, int runs, int index) {
        Level of = level(level);
        ReferenceBuilds.Build build = build(classSlug);
        int scenario = index / runs;
        int run = index % runs;
        Combatant hero = built(classSlug, catalog);
        if (scenario < of.solo().size()) {
            Scenario solo = of.solo().get(scenario);
            hero.setPosition(solo.heroStart());
            List<Combatant> all = new ArrayList<>(List.of(hero));
            all.addAll(solo.spawnEnemies());
            return log(solo.grid(), all, new LabeledRandom(Seeds.seedFrom(solo.id(), run)));
        }
        PartyScenario party = of.party().get(scenario - of.solo().size());
        List<Combatant> all = new ArrayList<>(PartyScenarios.assemble(
                of.fillers(), PartyTemplate.ALL.get(0), hero, build.role(), party.partyCells()));
        all.addAll(party.spawnEnemies());
        return log(party.grid(), all, new LabeledRandom(Seeds.seedFrom("party", party.id(), run)));
    }

    private static List<CombatEvent> duel(String classSlug, MartialCatalog catalog, String monster, int seed) {
        Combatant hero = built(classSlug, catalog);
        hero.setPosition(new Cell(10, 20));
        Combatant enemy = MonsterCompiler.spawn(
                monsters.all().stream().filter(t -> t.slug().equals(monster)).findFirst().orElseThrow(),
                new MonsterCompiler.Placement("m", Side.ENEMY, new Cell(24, 20)));
        return log(Grid.open(40, 40), new ArrayList<>(List.of(hero, enemy)), new LabeledRandom(seed));
    }

    private static List<CombatEvent> log(Grid grid, List<Combatant> all, LabeledRandom random) {
        EventLog log = new EventLog();
        Encounter.builder(grid, all, random).policyFor(c -> TacticalPolicy.DEFAULT).sink(log).build().run(50);
        return List.copyOf(log.events());
    }

    private static Campaign.Result day(String classSlug, MartialCatalog catalog) {
        return Campaign.evaluateAdventuringDay(build(classSlug).genome(), catalog, DAYS);
    }

    private static Combatant built(String classSlug, MartialCatalog catalog) {
        return Genomes.build(build(classSlug).genome(), catalog, HERO);
    }

    private static ReferenceBuilds.Build build(String classSlug) {
        return ReferenceBuilds.ALL.stream().filter(b -> b.name().equals(classSlug)).findFirst().orElseThrow();
    }

    private static Level level(int level) {
        return LEVELS.computeIfAbsent(level, l -> new Level(
                MartialCatalog.load(source, monsters, l),
                Fillers.load(source, l),
                ScenarioLibrary.load(monsters, source.xpByChallengeRating(), l),
                PartyScenarios.load(monsters, source.xpByChallengeRating(), PartyTemplate.ALL.get(0).roles().size(), l),
                new HashMap<>()));
    }

    // ---- a class that lacks a feature ----------------------------------------------------------

    /** The catalog of a level in which the class of the hero lacks one feature. */
    private static MartialCatalog without(String classSlug, String slug, int level) {
        BuildClass c = build(classSlug).genome().classSlug();
        return level(level).catalog().with(c, ClassKit.load(lacking(classSlug, slug), classSlug, level));
    }

    /** The content, but for one feature of one class, wherever the content says that the class has it. */
    private static ContentSource lacking(String classSlug, String slug) {
        assertThat(source.classInfo(classSlug).featureLevels()).containsKey(slug);
        return (ContentSource) Proxy.newProxyInstance(FeatureFidelityTruthTest.class.getClassLoader(),
                new Class<?>[] {ContentSource.class}, (proxy, method, args) -> {
                    Object answer;
                    try {
                        answer = method.invoke(source, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (args == null || !classSlug.equals(args[0])) {
                        return answer;
                    }
                    return switch (method.getName()) {
                        case "classInfo" -> lacking((ClassInfo) answer, slug);
                        case "progression" -> lacking((BuildProgression) answer, slug);
                        case "spellSlots" -> slug.endsWith("-spellcasting") || slug.endsWith("pact-magic") ? List.of() : answer;
                        default -> answer;
                    };
                });
    }

    private static ClassInfo lacking(ClassInfo info, String slug) {
        Map<String, Integer> features = new HashMap<>(info.featureLevels());
        features.remove(slug);
        List<Integer> feats = new ArrayList<>(info.featLevels());
        if (slug.endsWith("ability-score-improvement")) {
            feats.removeIf(level -> level < 19);
        }
        if (slug.endsWith(EPIC_BOON)) {
            feats.removeIf(level -> level == 19);
        }
        return new ClassInfo(info.slug(), info.hitDieSides(), info.saveProficiencies(), feats, info.training(), features);
    }

    /** The values of the class table that belong to a feature, zero without it. */
    private static BuildProgression lacking(BuildProgression table, String slug) {
        int extra = table.extraAttacks();
        if (slug.endsWith("two-extra-attacks")) {
            extra = Math.min(extra, 1);
        } else if (slug.endsWith("three-extra-attacks")) {
            extra = Math.min(extra, 2);
        } else if (slug.endsWith("-extra-attack")) {
            extra = 0;
        }
        return new BuildProgression(
                zeroFor("barbarian-rage", slug, table.rageUses()),
                zeroFor("barbarian-rage", slug, table.rageDamageBonus()),
                zeroFor("rogue-sneak-attack", slug, table.sneakAttackDice()),
                extra,
                zeroFor("monk-martial-arts", slug, table.martialArtsDie()),
                zeroFor("druid-wild-shape", slug, table.wildShapeUses()),
                zeroFor("monk-unarmored-movement", slug, table.unarmoredMovementFt()),
                zeroFor("ranger-favored-enemy", slug, table.favoredEnemyUses()));
    }

    private static int zeroFor(String feature, String slug, int value) {
        return feature.equals(slug) ? 0 : value;
    }
}
