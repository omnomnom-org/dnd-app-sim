package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.adapter.out.content.SeedTables;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.evaluation.EvalResult;
import org.omnomnom.dnd.sim.domain.opt.evaluation.SoloEvaluator;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.domain.scenario.Scenario;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/**
 * The twelve class builds and the six fillers at every level from 1 to 20, held against the seed's tables: what a
 * hero has at a level is what the seed gives its class by then, and every one of them can fight there.
 */
class HeroesAtEveryLevelTest {

    /** The sum of the standard array, which every build starts from, and of the background's two increases. */
    private static final int SCORES_BEFORE_FEATS = 72 + 3;
    private static final String DRACONIC_RESILIENCE = "draconic-sorcery-draconic-resilience";

    /**
     * The seed's feature behind each feature a hero of a class can carry. A hero carries it from that feature's level
     * on. Great Weapon Fighting is not here: it goes by the weapon of the build.
     */
    private static final Map<String, Map<String, String>> FEATURES = Map.ofEntries(
            Map.entry("barbarian", Map.of("rage", "barbarian-rage", "reckless-attack", "barbarian-reckless-attack",
                    "frenzy", "berserker-frenzy", "danger-sense", "barbarian-danger-sense",
                    "feral-instinct", "barbarian-feral-instinct", "relentless-rage", "barbarian-relentless-rage")),
            Map.entry("fighter", Map.of("remarkable-athlete", "champion-remarkable-athlete",
                    "indomitable", "fighter-indomitable", "studied-attacks", "fighter-studied-attacks")),
            Map.entry("rogue", Map.of("sneak-attack", "rogue-sneak-attack", "steady-aim", "rogue-steady-aim",
                    "cunning-action", "rogue-cunning-action", "uncanny-dodge", "rogue-uncanny-dodge", "evasion", "rogue-evasion")),
            Map.entry("ranger", Map.of("colossus-slayer", "hunter-hunters-prey",
                    "relentless-hunter", "ranger-relentless-hunter", "precise-hunter", "ranger-precise-hunter")),
            // Divine Smite comes with Paladin's Smite, which has the spell always prepared.
            Map.entry("paladin", Map.of("divine-smite", "paladin-paladins-smite", "aura-of-protection", "paladin-aura-of-protection")),
            Map.entry("monk", Map.of("martial-arts", "monk-martial-arts", "cunning-action", "monk-monks-focus",
                    "stunning-strike", "monk-stunning-strike", "deflect", "monk-deflect-attacks", "evasion", "monk-evasion",
                    "self-restoration", "monk-self-restoration", "disciplined-survivor", "monk-disciplined-survivor")),
            Map.entry("wizard", Map.of("sculpt-spells", "evoker-sculpt-spells", ResourceIds.SLOT_RECOVERY, "wizard-arcane-recovery")),
            Map.entry("cleric", Map.of()),
            Map.entry("bard", Map.of("countercharm", "bard-countercharm")),
            Map.entry("sorcerer", Map.of(ResourceIds.SORCEROUS_RESTORATION, "sorcerer-sorcerous-restoration")),
            Map.entry("warlock", Map.of("dark-ones-blessing", "fiend-patron-dark-ones-blessing")),
            Map.entry("druid", Map.of("wild-shape", "druid-wild-shape", ResourceIds.SLOT_RECOVERY, "land-natural-recovery",
                    "natures-ward", "land-natures-ward")));

    /**
     * The spells of a package that the class or its fixed subclass has always prepared, and from which class level (SRD
     * 5.2.1): Life Domain Spells, Fiend Spells, the two Magical Discoveries and Favored Enemy.
     */
    private static final Map<String, Map<String, Integer>> ALWAYS_PREPARED = Map.of(
            "cleric", Map.of("bless", 3, "cure-wounds", 3),
            "warlock", Map.of("burning-hands", 3, "scorching-ray", 3, "fireball", 5),
            "bard", Map.of("bless", 6, "haste", 6),
            "ranger", Map.of("hunters-mark", 1));

    private static SqliteContentSource source;
    private static SeedTables seed;
    private static MonsterCatalog monsters;
    private static final Map<Integer, MartialCatalog> CATALOGS = new ConcurrentHashMap<>();
    private static final Map<Integer, Map<Role, Fillers.Filler>> FILLERS = new ConcurrentHashMap<>();

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        seed = SeedTables.open();
        monsters = MonsterCatalog.load(source);
    }

    @AfterAll
    static void close() {
        CATALOGS.clear();
        FILLERS.clear();
        seed.close();
        source.close();
    }

    /** A hero to look at: a reference build or a filler, of a class, at a level. */
    private record Hero(String name, String classSlug, int level, boolean greatWeapon, Function<Integer, Combatant> make) {

        Combatant compile() {
            return make.apply(level);
        }

        @Override
        public String toString() {
            return name + " at level " + level;
        }
    }

    private static MartialCatalog catalog(int level) {
        return CATALOGS.computeIfAbsent(level, l -> MartialCatalog.load(source, monsters, l));
    }

    private static Map<Role, Fillers.Filler> fillers(int level) {
        return FILLERS.computeIfAbsent(level, l -> Fillers.load(source, l));
    }

    static Stream<Hero> heroes() {
        return IntStream.rangeClosed(1, 20).boxed().flatMap(level -> {
            Stream<Hero> builds = ReferenceBuilds.ALL.stream().map(build -> new Hero(
                    build.name(), build.genome().classSlug().code(), level, "fighter".equals(build.name()),
                    at -> Genomes.build(build.genome(), catalog(at), "hero")));
            Stream<Hero> fillers = Stream.of(Role.values()).map(role -> new Hero(
                    "filler " + role, fillerClass(role), level, false,
                    at -> fillers(at).get(role).make("hero", Side.PARTY, new Cell(0, 0))));
            return Stream.concat(builds, fillers);
        });
    }

    private static String fillerClass(Role role) {
        return switch (role) {
            case TANK -> "fighter";
            case SUSTAINED_DPS -> "ranger";
            case BURST -> "rogue";
            case HEALER -> "cleric";
            case CONTROLLER -> "wizard";
            case BUFFER -> "bard";
        };
    }

    private static boolean has(Hero hero, String seedFeature) {
        return hero.level() >= seed.featureLevel(seedFeature).orElseThrow(() -> new AssertionError("no seed feature " + seedFeature));
    }

    @ParameterizedTest
    @MethodSource("heroes")
    void levelProficiencyBonusAndHitPointsAreThoseOfTheSeed(Hero hero) {
        Combatant c = hero.compile();
        int die = seed.hitDie(hero.classSlug());
        int con = c.abilities().modifier(Ability.CON);
        int expected = die + con + (hero.level() - 1) * Math.max(1, die / 2 + 1 + con);
        if ("sorcerer".equals(hero.classSlug()) && has(hero, DRACONIC_RESILIENCE)) {
            expected += hero.level(); // 3 at level 3 and 1 more at each later level
        }
        assertThat(c.level()).isEqualTo(hero.level());
        assertThat(c.proficiencyBonus()).isEqualTo(seed.proficiencyBonus(hero.level()));
        assertThat(c.maxHp()).isEqualTo(expected);
    }

    /**
     * The ranger's slots are not modelled. A wizard, and a sorcerer of level 2, has cast Mage Armor before the fight and
     * so has one level 1 slot fewer: a level 1 sorcerer prepares Shield instead, and from level 3 has Draconic
     * Resilience.
     */
    @ParameterizedTest
    @MethodSource("heroes")
    void spellSlotsAreThoseOfTheClassTable(Hero hero) {
        SpellcastingSpec casting = hero.compile().spec().spellcasting();
        List<SeedTables.Slots> expected = new ArrayList<>(
                "ranger".equals(hero.classSlug()) ? List.of() : seed.spellSlots(hero.classSlug(), hero.level()));
        boolean mageArmor = "wizard".equals(hero.classSlug())
                || "sorcerer".equals(hero.classSlug()) && hero.level() > 1 && !has(hero, DRACONIC_RESILIENCE);
        if (mageArmor) {
            expected.replaceAll(s -> s.spellLevel() == 1 ? new SeedTables.Slots(1, s.count() - 1) : s);
        }
        List<SeedTables.Slots> actual = casting == null
                ? List.of()
                : casting.slots().stream().map(s -> new SeedTables.Slots(s.level(), s.count())).toList();
        assertThat(actual).containsExactlyElementsOf(expected);
    }

    /**
     * No hero holds more prepared spells or cantrips than its class table gives. What is always prepared does not count,
     * Divine Smite from Paladin's Smite among it; a Mage Armor that was cast before the fight does. The table is the
     * seed's, which is wrong against SRD 5.2.1 in two columns, neither with an effect on a package: a wizard of level 14
     * to 20 may prepare more than the seed says (18, 19, 21, 22, 23, 24 and 25), and a druid of level 7 and of level 16
     * knows one cantrip fewer than it says (3 and 4).
     */
    @ParameterizedTest
    @MethodSource("heroes")
    void noHeroHoldsMoreSpellsThanItsClassTableGives(Hero hero) {
        Combatant c = hero.compile();
        Map<String, Integer> always = ALWAYS_PREPARED.getOrDefault(hero.classSlug(), Map.of());
        long prepared = c.spells().stream()
                .filter(spell -> hero.level() < always.getOrDefault(spell.id(), Integer.MAX_VALUE))
                .count();
        if (hasCastMageArmor(hero, c)) {
            prepared++;
        }
        boolean smites = c.features().stream().anyMatch(feature -> "divine-smite".equals(feature.id()));
        if (smites && !has(hero, "paladin-paladins-smite")) {
            prepared++;
        }
        assertThat(prepared).isLessThanOrEqualTo(seed.column(hero.classSlug(), hero.level(), "preparedSpells"));
        assertThat(c.cantrips()).hasSizeLessThanOrEqualTo(seed.column(hero.classSlug(), hero.level(), "cantripsKnown"));
    }

    /** What a request's answer says of a hero's spells comes from its kit: held against the same tables as above. */
    @ParameterizedTest
    @MethodSource("heroes")
    void theKitKnowsWhatIsAlwaysPreparedAndWhetherMageArmorWasCast(Hero hero) {
        ClassKit kit = catalog(hero.level()).kitFor(BuildClass.fromCode(hero.classSlug()));
        List<String> expected = ALWAYS_PREPARED.getOrDefault(hero.classSlug(), Map.of()).entrySet().stream()
                .filter(spell -> hero.level() >= spell.getValue())
                .map(Map.Entry::getKey)
                .toList();
        Combatant c = hero.compile();
        assertThat(kit.alwaysPrepared()).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(kit.castMageArmor(c)).isEqualTo(hasCastMageArmor(hero, c));
    }

    /** A level 1 slot that is gone before the first fight went into Mage Armor. */
    private static boolean hasCastMageArmor(Hero hero, Combatant c) {
        SpellcastingSpec casting = c.spec().spellcasting();
        if (casting == null || casting.slots().isEmpty()) {
            return false;
        }
        int ofTheTable = seed.spellSlots(hero.classSlug(), hero.level()).stream()
                .filter(slots -> slots.spellLevel() == 1)
                .mapToInt(SeedTables.Slots::count)
                .sum();
        return c.slotCount(1) < ofTheTable;
    }

    /** The class tables give a paladin and a sorcerer of level 1 two prepared spells (docs/hero-builds.md, Levels). */
    @Test
    void aLevelOnePaladinAndSorcererHoldTheTwoSpellsChosenForThem() {
        assertThat(heroes().filter(hero -> hero.level() == 1 && "paladin".equals(hero.classSlug())))
                .isNotEmpty()
                .allSatisfy(hero -> assertThat(hero.compile().spells()).extracting(Spell::id)
                        .containsExactly("bless", "cure-wounds"));
        assertThat(heroes().filter(hero -> hero.level() == 1 && "sorcerer".equals(hero.classSlug())))
                .isNotEmpty()
                .allSatisfy(hero -> assertThat(hero.compile().spells()).extracting(Spell::id)
                        .containsExactly("burning-hands", "shield"));
    }

    @ParameterizedTest
    @MethodSource("heroes")
    void usesOfTheClassResourcesAreThoseOfTheSeed(Hero hero) {
        Map<String, Integer> actual = new TreeMap<>();
        for (ResourceSpec resource : hero.compile().spec().resources()) {
            actual.put(resource.id(), resource.max());
        }
        assertThat(actual).containsExactlyEntriesOf(expectedResources(hero));
    }

    private static Map<String, Integer> expectedResources(Hero hero) {
        String c = hero.classSlug();
        int level = hero.level();
        Map<String, Integer> out = new TreeMap<>();
        switch (c) {
            case "barbarian" -> {
                out.put(ResourceIds.RAGE, seed.column(c, level, "rageCount"));
                put(out, hero, "barbarian-relentless-rage", ResourceIds.RELENTLESS_RAGE, ResourceIds.RELENTLESS_RAGE_USES);
            }
            // The seed gives the second and third use in the text of the feature alone: at levels 13 and 17.
            case "fighter" -> put(out, hero, "fighter-indomitable", ResourceIds.INDOMITABLE, indomitableUses(level));
            case "ranger" -> out.put(ResourceIds.HUNTERS_MARK, seed.column(c, level, "favoredEnemies"));
            case "paladin" -> {
                out.put(ResourceIds.LAY_ON_HANDS, 5 * level); // the seed, in its text: "five times your Paladin level"
                put(out, hero, "paladin-paladins-smite", ResourceIds.FREE_DIVINE_SMITE, 1);
            }
            case "monk" -> out.put(ResourceIds.FOCUS, seed.column(c, level, "focusPoints"));
            case "wizard" -> put(out, hero, "wizard-arcane-recovery", ResourceIds.SLOT_RECOVERY, 1);
            case "sorcerer" -> {
                out.put(ResourceIds.SORCERY, seed.column(c, level, "sorceryPoints"));
                put(out, hero, "sorcerer-sorcerous-restoration", ResourceIds.SORCEROUS_RESTORATION, 1);
            }
            case "druid" -> {
                out.put(ResourceIds.WILD_SHAPE, seed.column(c, level, "wildShapeUses"));
                put(out, hero, "land-natural-recovery", ResourceIds.SLOT_RECOVERY, 1);
            }
            default -> {
                // no resource of this class is played
            }
        }
        out.values().removeIf(uses -> uses == 0); // a column that gives none yet
        return out;
    }

    private static int indomitableUses(int level) {
        if (level >= 17) {
            return 3;
        }
        return level >= 13 ? 2 : 1;
    }

    private static void put(Map<String, Integer> out, Hero hero, String seedFeature, String resource, int uses) {
        if (has(hero, seedFeature)) {
            out.put(resource, uses);
        }
    }

    @ParameterizedTest
    @MethodSource("heroes")
    void aHeroCarriesTheFeaturesOfItsLevelAndNoneBefore(Hero hero) {
        List<String> expected = new ArrayList<>(FEATURES.get(hero.classSlug()).entrySet().stream()
                .filter(feature -> has(hero, feature.getValue()))
                .map(Map.Entry::getKey)
                .toList());
        if (hero.greatWeapon() && has(hero, "fighter-fighting-style")) {
            expected.add("great-weapon-fighting");
        }
        assertThat(hero.compile().features().stream().map(Feature::id)).containsExactlyInAnyOrderElementsOf(expected);
    }

    @ParameterizedTest
    @MethodSource("heroes")
    void extraAttacksAreThoseOfTheSeed(Hero hero) {
        int expected = seed.classFeatures(hero.classSlug()).stream()
                .filter(feature -> feature.level() <= hero.level())
                .mapToInt(feature -> switch (feature.name()) {
                    case "Extra Attack" -> 1;
                    case "Two Extra Attacks" -> 2;
                    case "Three Extra Attacks" -> 3;
                    default -> 0;
                })
                .max()
                .orElse(0);
        assertThat(hero.compile().extraAttacks()).isEqualTo(expected);
    }

    /**
     * A class gains a feat at the level of its Ability Score Improvement row, at the levels that row's text names and
     * at that of its Epic Boon; each raises a build's scores by 2 in all. Primal Champion and Body and Mind raise two
     * scores by 4 each.
     */
    @ParameterizedTest
    @MethodSource("heroes")
    void featLevelsAreThoseOfTheSeed(Hero hero) {
        List<Integer> expected = new ArrayList<>();
        for (SeedTables.Feature feature : seed.classFeatures(hero.classSlug())) {
            if ("Ability Score Improvement".equals(feature.name())) {
                expected.add(feature.level());
                expected.addAll(numbersAfter(feature.description(), "again at"));
            } else if ("Epic Boon".equals(feature.name())) {
                expected.add(feature.level());
            }
        }
        Combatant c = hero.compile();
        int scores = Stream.of(Ability.values()).mapToInt(c.abilities()::get).sum();
        long feats = expected.stream().filter(level -> level <= hero.level()).count();
        assertThat(source.classInfo(hero.classSlug()).featLevels()).containsExactlyInAnyOrderElementsOf(expected);
        boolean raisedByTheClass = "barbarian".equals(hero.classSlug()) && has(hero, "barbarian-primal-champion")
                || "monk".equals(hero.classSlug()) && has(hero, "monk-body-and-mind");
        assertThat(scores).isEqualTo(SCORES_BEFORE_FEATS + 2 * (int) feats + (raisedByTheClass ? 8 : 0));
    }

    /**
     * SRD 5.2.1, Primal Champion: "Your Strength and Constitution scores increase by 4, to a maximum of 25." The
     * reference barbarian has Strength 15, Dexterity 13 and Constitution 14 before the background (+2 Strength, +1
     * Constitution) and five feats: 20, 15 and 20 at level 19, and 24, 15 and 24 at level 20.
     */
    @Test
    void primalChampionRaisesTheBarbariansHitPointsArmorClassAndAttack() {
        Combatant nineteen = reference("barbarian", 19);
        Combatant twenty = reference("barbarian", 20);

        assertThat(nineteen.abilities()).isEqualTo(AbilityScores.of(20, 15, 20, 8, 12, 10));
        assertThat(twenty.abilities()).isEqualTo(AbilityScores.of(24, 15, 24, 8, 12, 10));
        // Hit Points with a d12: 12 + 7, and 19 levels of 7 + 7. At 19: 12 + 5, and 18 levels of 7 + 5.
        assertThat(nineteen.maxHp()).isEqualTo(233);
        assertThat(twenty.maxHp()).isEqualTo(285);
        // Unarmored Defense: 10 + Dexterity 2 + Constitution 7.
        assertThat(twenty.ac()).isEqualTo(19);
        // Greataxe: Strength 7 + proficiency 6 to hit, 1d12 + 7.
        assertThat(twenty.attacks().get(0).attackBonus()).isEqualTo(13);
        assertThat(twenty.attacks().get(0).damage().mean()).isEqualTo(6.5 + 7);
        assertThat(twenty.saveBonus(Ability.STR)).isEqualTo(13);
        assertThat(twenty.saveBonus(Ability.CON)).isEqualTo(13);
    }

    /**
     * SRD 5.2.1, Body and Mind: "Your Dexterity and Wisdom scores increase by 4, to a maximum of 25." The reference
     * monk has Dexterity 15, Constitution 13 and Wisdom 14 before the background (+2 Dexterity, +1 Wisdom) and five
     * feats: 20, 15 and 20 at level 19, and 24, 15 and 24 at level 20.
     */
    @Test
    void bodyAndMindRaisesTheMonksArmorClassAttackAndSaves() {
        Combatant nineteen = reference("monk", 19);
        Combatant twenty = reference("monk", 20);

        assertThat(nineteen.abilities()).isEqualTo(AbilityScores.of(12, 20, 15, 10, 20, 8));
        assertThat(twenty.abilities()).isEqualTo(AbilityScores.of(12, 24, 15, 10, 24, 8));
        // Hit Points with a d8 and Constitution 2: 8 + 2, and 19 levels of 5 + 2.
        assertThat(twenty.maxHp()).isEqualTo(143);
        // Unarmored Defense: 10 + Dexterity + Wisdom.
        assertThat(nineteen.ac()).isEqualTo(20);
        assertThat(twenty.ac()).isEqualTo(24);
        // Unarmed Strike: Dexterity 7 + proficiency 6 to hit, 1d12 + 7.
        assertThat(twenty.attacks().get(0).attackBonus()).isEqualTo(13);
        assertThat(twenty.attacks().get(0).damage().mean()).isEqualTo(6.5 + 7);
        // Stunning Strike's difficulty is 8 + proficiency 6 + the Wisdom modifier, now 7.
        assertThat(twenty.abilityMod(Ability.WIS)).isEqualTo(7);
        assertThat(twenty.saveBonus(Ability.DEX)).isEqualTo(13);
    }

    private static Combatant reference(String name, int level) {
        return ReferenceBuilds.ALL.stream()
                .filter(build -> build.name().equals(name))
                .map(build -> Genomes.build(build.genome(), catalog(level), "hero"))
                .findFirst()
                .orElseThrow();
    }

    private static List<Integer> numbersAfter(String text, String words) {
        String rest = text.substring(text.indexOf(words) + words.length());
        return Stream.of(rest.split("\\D+")).filter(number -> !number.isEmpty()).map(Integer::valueOf).toList();
    }

    /** Agonizing Blast is an invocation of a warlock of level 2 and higher (SRD 5.2.1); the seed has no invocations. */
    @Test
    void theWarlocksBlastAddsCharismaFromLevelTwoOn() {
        List<Boolean> adds = heroes()
                .filter(hero -> "warlock".equals(hero.classSlug()))
                .map(hero -> ((SpellKind.AttackDamage) hero.compile().cantrips().get(0).kind()).addSpellMod())
                .toList();
        List<Boolean> expected = IntStream.rangeClosed(1, 20).mapToObj(level -> level >= 2).toList();
        assertThat(adds).containsExactlyElementsOf(expected);
    }

    /**
     * A hero that compiles may still throw in a fight: each one fights its level's library once, monsters that are
     * sized to the level.
     */
    @ParameterizedTest
    @MethodSource("heroes")
    void everyHeroFightsItsLevelsLibrary(Hero hero) {
        List<Scenario> scenarios = catalog(hero.level()).scenarios();
        EvalResult result = SoloEvaluator.evaluate(id -> hero.compile(), scenarios, 1);
        assertThat(scenarios).isNotEmpty();
        assertThat(result.runs()).isEqualTo(scenarios.size());
        assertThat(result.avgRounds()).isPositive();
    }
}
