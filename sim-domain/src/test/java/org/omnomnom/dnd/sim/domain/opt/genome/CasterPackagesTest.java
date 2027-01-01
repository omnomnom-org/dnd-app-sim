package org.omnomnom.dnd.sim.domain.opt.genome;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.build.CasterPackage;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.build.MageArmor;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.scenario.PartyScenarios;
import org.omnomnom.dnd.sim.domain.scenario.PartyTemplate;

/** The fixed packages casters are built from, checked against what the seed lets each class use. */
class CasterPackagesTest {

    private static final int[] LEVELS = {3, 5, 11, 17};
    private static final List<Integer> CASTING_STAT_FIRST = List.of(5, 2, 1, 0, 3, 4);
    private static final List<Integer> WISDOM_FIRST = List.of(5, 1, 2, 3, 0, 4);

    /** The Circle Spells of the Arid land that the engine plays, which the druid of the longer lists has too. */
    private static final Set<String> ARID_LAND = Set.of("fire-bolt", "burning-hands", "fireball", "blight");

    /** The heroes of today: the lists the tests below name are theirs. */
    static final Map<Integer, MartialCatalog> CATALOGS = new LinkedHashMap<>();
    /** The heroes of the longer standard lists, which nobody plays yet. */
    static final Map<Integer, MartialCatalog> LONGER = new LinkedHashMap<>();
    static final Map<Integer, Map<Role, Fillers.Filler>> FILLERS = new LinkedHashMap<>();
    static final Map<String, Set<String>> SPELL_LISTS = new HashMap<>();
    static MonsterCatalog MONSTERS;
    /** By level, the druid with the spells of rules version 25: its cantrip against a foe at range is Produce Flame. */
    static final Map<Integer, MartialCatalog> DRUIDS_OF_RULES_25 = new LinkedHashMap<>();
    static Map<Double, Integer> XP_BY_CR;
    /** The warlock's and the bard's packages at levels that are not checkpoints, keyed "class level". */
    static final Map<String, CasterPackage> BETWEEN_CHECKPOINTS = new HashMap<>();
    static String FIEND_SPELLS_TEXT;
    static String MAGICAL_DISCOVERIES_TEXT;
    static int MAGICAL_DISCOVERIES_LEVEL;

    @BeforeAll
    static void open() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            MONSTERS = monsters;
            XP_BY_CR = source.xpByChallengeRating();
            for (int level : LEVELS) {
                CATALOGS.put(level, MartialCatalog.load(source, monsters, level, HeroHabits.RULES_25));
                LONGER.put(level, MartialCatalog.load(source, monsters, level, HeroHabits.RULES_26));
                FILLERS.put(level, Fillers.load(source, level, HeroHabits.RULES_25));
                DRUIDS_OF_RULES_25.put(level,
                        CATALOGS.get(level).with(BuildClass.DRUID, ClassKit.load(source, "druid", level, HeroHabits.RULES_25)));
            }
            for (BuildClass c : BuildClass.ALL_CLASSES) {
                SPELL_LISTS.put(c.code(), source.spellList(c.code()));
            }
            for (int level : new int[] {2, 4, 5, 6}) {
                for (String caster : List.of("warlock", "bard")) {
                    BETWEEN_CHECKPOINTS.put(caster + " " + level,
                            ClassKit.load(source, caster, level, HeroHabits.RULES_25).casterPackage());
                }
            }
            FIEND_SPELLS_TEXT = source.featureText("fiend-patron-fiend-spells");
            MAGICAL_DISCOVERIES_TEXT = source.featureText("lore-magical-discoveries");
            MAGICAL_DISCOVERIES_LEVEL = source.classInfo("bard").featureLevels().get("lore-magical-discoveries");
        }
    }

    private static Combatant hero(BuildClass c, List<Integer> assignment, int level) {
        return hero(CATALOGS.get(level), c, assignment);
    }

    private static Combatant hero(MartialCatalog catalog, BuildClass c, List<Integer> assignment) {
        return Genomes.build(new Genome(c, assignment, "Rapier", null, false, false, null), catalog, "hero");
    }

    // ---- armor, shield and weapon -------------------------------------------------------------------------------

    @Test
    void everyPackageWieldsWhatItsClassMayUse() {
        for (int level : LEVELS) {
            for (BuildClass c : BuildClass.CASTER_CLASSES) {
                CasterPackage pkg = CATALOGS.get(level).casterPackageFor(c);
                ClassTraining training = CATALOGS.get(level).classByName(c).training();
                assertThat(training.isProficientWith(pkg.weapon())).as("%s weapon %s", c.code(), pkg.weapon().name()).isTrue();
                if (pkg.shield()) {
                    assertThat(training.canUseShield()).as("%s shield", c.code()).isTrue();
                }
            }
        }
    }

    /**
     * A caster's armor is no part of its package: it is the best its class is trained for that the level can pay for.
     * A cleric (light and medium, Dexterity 13, +1) wears scale mail at levels 3 and 5 and half plate from 11, always
     * with its shield; a bard, a warlock and a druid (light) studded leather; a wizard and a sorcerer none.
     */
    @Test
    void aCasterWearsTheBestArmorItsClassLevelAndStrengthAllow() {
        AbilityScores base = Genomes.abilitiesFrom(CASTING_STAT_FIRST); // Strength 8, Dexterity 13, Constitution 14
        Map<Integer, String> clericArmor = Map.of(3, "Scale Mail", 5, "Scale Mail", 11, "Half-Plate Armor", 17, "Half-Plate Armor");
        Map<Integer, Integer> clericAc = Map.of(3, 14 + 1 + 2, 5, 14 + 1 + 2, 11, 15 + 1 + 2, 17, 15 + 1 + 2);
        for (int level : LEVELS) {
            MartialCatalog catalog = CATALOGS.get(level);
            assertThat(catalog.kitFor(BuildClass.CLERIC).armorFor(base).name()).as("level %d", level).isEqualTo(clericArmor.get(level));
            assertThat(hero(BuildClass.CLERIC, CASTING_STAT_FIRST, level).ac()).as("level %d", level).isEqualTo(clericAc.get(level));
            for (BuildClass light : List.of(BuildClass.BARD, BuildClass.WARLOCK, BuildClass.DRUID)) {
                assertThat(catalog.kitFor(light).armorFor(base).name()).as("%s at %d", light.code(), level).isEqualTo("Studded Leather Armor");
                assertThat(hero(light, CASTING_STAT_FIRST, level).ac()).as("%s at %d", light.code(), level).isEqualTo(12 + 1);
            }
            for (BuildClass none : List.of(BuildClass.WIZARD, BuildClass.SORCERER)) {
                assertThat(catalog.kitFor(none).armorFor(base)).as("%s at %d", none.code(), level).isNull();
            }
        }
    }

    /** A bard is proficient with simple weapons only, so it carries a light crossbow, not the rapier it used to. */
    @Test
    void theBardCarriesASimpleWeapon() {
        assertThat(CATALOGS.get(3).casterPackageFor(BuildClass.BARD).weapon().name()).isEqualTo("Light Crossbow");
        // Dexterity 14 +1 from the background (+2), proficiency +2 at level 3; 1d8 + 2 at 80 feet.
        Combatant bard = hero(BuildClass.BARD, List.of(5, 1, 2, 4, 3, 0), 3);
        assertThat(bard.attacks().get(0).name()).isEqualTo("Light Crossbow");
        assertThat(bard.attacks().get(0).attackBonus()).isEqualTo(2 + 2);
        assertThat(bard.attacks().get(0).damage()).isEqualTo(Dice.of(1, 8, 2));
        assertThat(bard.attacks().get(0).rangeFt()).isEqualTo(80);
        Combatant filler = FILLERS.get(3).get(Role.BUFFER).make("f", Side.PARTY, new Cell(0, 0));
        assertThat(filler.attacks().get(0).name()).isEqualTo("Light Crossbow");
    }

    // ---- Mage Armor ---------------------------------------------------------------------------------------------

    /**
     * The seed has Mage Armor on the sorcerer's and the wizard's list and on no other, and a package has the spell
     * exactly when its class does. Neither class is trained for any armor; armor would rule the spell out when the
     * hero is compiled.
     */
    @Test
    void onlyAClassWithMageArmorOnItsListHasIt() {
        for (BuildClass c : BuildClass.CASTER_CLASSES) {
            boolean onList = SPELL_LISTS.get(c.code()).contains(MageArmor.SPELL_ID);
            assertThat(onList).as(c.code()).isEqualTo(c == BuildClass.WIZARD || c == BuildClass.SORCERER);
            for (int level : LEVELS) {
                CasterPackage pkg = CATALOGS.get(level).casterPackageFor(c);
                assertThat(pkg.mageArmor()).as("%s at %d", c.code(), level).isEqualTo(onList);
                if (onList) {
                    assertThat(CATALOGS.get(level).classByName(c).training().armor()).as("%s at %d", c.code(), level).isEmpty();
                }
            }
        }
    }

    /** A wizard with Dexterity 13 (+1): Armor Class 13 + 1, and one level 1 slot of its four already spent. */
    @Test
    void aWizardStartsTheFightInMageArmorWithOneSlotSpent() {
        for (int level : LEVELS) {
            Combatant wizard = hero(BuildClass.WIZARD, CASTING_STAT_FIRST, level);
            assertThat(wizard.abilities().dex()).isEqualTo(13);
            assertThat(wizard.ac()).as("level %d", level).isEqualTo(14);
            assertThat(wizard.slotCount(1)).as("level %d", level).isEqualTo(3);
            assertThat(wizard.slotCount(2)).as("level %d", level).isEqualTo(level == 3 ? 2 : 3);
        }
    }

    @Test
    void theWizardFillerHasMageArmorToo() {
        // Dexterity 13 (+1) at levels 3 and 5.
        Combatant filler = FILLERS.get(5).get(Role.CONTROLLER).make("f", Side.PARTY, new Cell(0, 0));
        assertThat(filler.ac()).isEqualTo(13 + 1);
        assertThat(filler.slotCount(1)).isEqualTo(3);
    }

    /**
     * A Draconic sorcerer has 10 + Dexterity + Charisma. With Charisma 17 or more that is at least Mage Armor's 13 +
     * Dexterity, and it keeps its slot; a sorcerer that put its lowest score in Charisma casts the spell.
     */
    @Test
    void aSorcererCastsMageArmorOnlyWhenDraconicResilienceIsWorse() {
        // Charisma 15 +2 = 17 (+3), Dexterity 13 (+1) at level 3.
        Combatant charismatic = hero(BuildClass.SORCERER, List.of(5, 2, 1, 4, 3, 0), 3);
        assertThat(charismatic.ac()).isEqualTo(10 + 1 + 3);
        assertThat(charismatic.slotCount(1)).isEqualTo(4);
        // Charisma 8 (-1), Dexterity 13 (+1): Draconic Resilience gives 10, Mage Armor 14.
        Combatant dull = hero(BuildClass.SORCERER, List.of(0, 2, 1, 4, 3, 5), 3);
        assertThat(dull.abilities().cha()).isEqualTo(8);
        assertThat(dull.ac()).isEqualTo(13 + 1);
        assertThat(dull.slotCount(1)).isEqualTo(3);
    }

    @Test
    void castersInArmorKeepEverySlot() {
        assertThat(hero(BuildClass.CLERIC, CASTING_STAT_FIRST, 5).slotCount(1)).isEqualTo(4);
        assertThat(hero(BuildClass.BARD, CASTING_STAT_FIRST, 5).slotCount(1)).isEqualTo(4);
        assertThat(hero(BuildClass.DRUID, CASTING_STAT_FIRST, 5).slotCount(1)).isEqualTo(4);
    }

    // ---- what comes back at a Short Rest --------------------------------------------------------------------------

    private static void expend(Combatant caster, int... levels) {
        for (int level : levels) {
            assertThat(caster.spendSlot(level)).as("a slot of level %d", level).isTrue();
        }
    }

    /** The slots of each level from 1 to 9 the caster has expended. */
    private static List<Integer> expended(Combatant caster, Combatant fresh) {
        return IntStream.rangeClosed(1, 9).map(level -> fresh.slotCount(level) - caster.slotCount(level)).boxed().toList();
    }

    /**
     * Arcane Recovery at level 5: three levels of slots, the highest that fits first, once. At level 11 six: the slot of level 5
     * and one of level 1, for of level 6 or more none comes back.
     */
    @ParameterizedTest
    @CsvSource({
        "WIZARD, 3, 2 2 1, 1 1 0 0 0 0 0 0 0",
        "WIZARD, 5, 3 3 2 1, 1 1 1 0 0 0 0 0 0",
        "WIZARD, 5, 2 2 1, 0 1 0 0 0 0 0 0 0",
        "WIZARD, 5, 1 1, 0 0 0 0 0 0 0 0 0",
        "WIZARD, 11, 6 5 5 4 1 1, 1 0 0 1 1 1 0 0 0",
        "WIZARD, 17, 9 8 7 6 5 5 4 4, 0 0 0 1 1 1 1 1 1",
        "DRUID, 5, 3 2 1, 1 1 1 0 0 0 0 0 0",
        "DRUID, 11, 6 4 4 3, 0 0 1 1 0 1 0 0 0",
        "SORCERER, 11, 3 2 1, 1 1 1 0 0 0 0 0 0",
        "CLERIC, 11, 3 2 1, 1 1 1 0 0 0 0 0 0"
    })
    void aWizardAndADruidOfTheLandGetSlotsBackAtTheLastShortRest(BuildClass c, int level, String spent, String left) {
        Combatant fresh = hero(c, CASTING_STAT_FIRST, level);
        Combatant caster = hero(c, CASTING_STAT_FIRST, level);
        expend(caster, Arrays.stream(spent.split(" ")).mapToInt(Integer::parseInt).toArray());

        caster.shortRest();

        assertThat(expended(caster, fresh)).isEqualTo(Arrays.stream(left.split(" ")).map(Integer::valueOf).toList());
    }

    /**
     * At a rest that others follow the feature is held until the highest expended slots that fit come to the full combined level
     * (3, 6 and 9 at levels 5, 11 and 17). Two slots of level 2 are more than 3 levels expended, but only one of them could come
     * back; and with 5, 4 and 2 expended the pick is the 5 and leaves a level over, though the 4 and the 2 would make the 6.
     */
    @ParameterizedTest
    @CsvSource({
        "WIZARD, 5, 2, false", "WIZARD, 5, 1 1, false", "WIZARD, 5, 2 2, false", "WIZARD, 5, 2 1, true", "WIZARD, 5, 3, true",
        "WIZARD, 5, 3 3, true", "WIZARD, 11, 5, false", "WIZARD, 11, 6 5, false", "WIZARD, 11, 5 4 2, false", "WIZARD, 11, 5 1, true",
        "WIZARD, 11, 3 3, true", "WIZARD, 17, 5 3, false", "WIZARD, 17, 5 4, true", "DRUID, 11, 4, false", "DRUID, 11, 4 2, true"
    })
    void theSlotsAreGivenBackWhenTheHighestThatFitComeToTheFullAmount(BuildClass c, int level, String spent, boolean used) {
        Combatant fresh = hero(c, CASTING_STAT_FIRST, level);
        Combatant caster = hero(c, CASTING_STAT_FIRST, level);
        expend(caster, Arrays.stream(spent.split(" ")).mapToInt(Integer::parseInt).toArray());
        List<Integer> before = expended(caster, fresh);

        caster.shortRest(false);

        assertThat(caster.resourceCount(ResourceIds.SLOT_RECOVERY)).isEqualTo(used ? 0 : 1);
        assertThat(expended(caster, fresh).equals(before)).as("nothing came back").isNotEqualTo(used);

        caster.shortRest(true);

        assertThat(caster.resourceCount(ResourceIds.SLOT_RECOVERY)).as("the day's last rest").isZero();
        assertThat(expended(caster, fresh)).isNotEqualTo(before);
    }

    @Test
    void theSlotsComeBackOnceADay() {
        Combatant fresh = hero(BuildClass.WIZARD, CASTING_STAT_FIRST, 5);
        Combatant wizard = hero(BuildClass.WIZARD, CASTING_STAT_FIRST, 5);
        wizard.shortRest(); // nothing is expended: the use is kept
        expend(wizard, 1);
        wizard.shortRest();
        assertThat(expended(wizard, fresh)).containsOnly(0);
        expend(wizard, 1);
        wizard.shortRest();
        assertThat(expended(wizard, fresh).get(0)).as("used, though it gave back one level of three").isEqualTo(1);
        wizard.longRest();
        expend(wizard, 3);
        wizard.shortRest();
        assertThat(expended(wizard, fresh)).as("the next day").containsOnly(0);
    }

    /** Sorcerous Restoration, from level 5: half the level in points, rounded down, once a day. */
    @ParameterizedTest
    @CsvSource({"3, 3, 0", "5, 5, 2", "5, 1, 1", "11, 11, 5", "17, 17, 8", "17, 4, 4"})
    void aSorcererGetsPointsBackAtTheLastShortRest(int level, int spent, int back) {
        Combatant sorcerer = hero(BuildClass.SORCERER, CASTING_STAT_FIRST, level);
        sorcerer.shortRest(); // nothing is expended: the use is kept
        sorcerer.spendResource(ResourceIds.SORCERY, spent);
        sorcerer.shortRest();
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(level - spent + back);
        sorcerer.spendResource(ResourceIds.SORCERY, 1);
        int now = sorcerer.resourceCount(ResourceIds.SORCERY);
        sorcerer.shortRest();
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).as("the second rest").isEqualTo(now);
        sorcerer.longRest();
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(level);
    }

    @ParameterizedTest
    @CsvSource({"5, 1, 0", "5, 2, 2", "5, 5, 2", "11, 4, 0", "11, 5, 5", "17, 7, 0", "17, 8, 8"})
    void thePointsAreGivenBackWhenAsManyAreExpended(int level, int spent, int back) {
        Combatant sorcerer = hero(BuildClass.SORCERER, CASTING_STAT_FIRST, level);
        sorcerer.spendResource(ResourceIds.SORCERY, spent);

        sorcerer.shortRest(false);
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(level - spent + back);

        sorcerer.shortRest(true);
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).as("the day's last rest").isEqualTo(level - spent + (back == 0 ? spent : back));
    }

    // ---- Wild Shape ---------------------------------------------------------------------------------------------

    /**
     * The seed: "You regain one expended use when you finish a Short Rest, and you regain all expended uses when you finish a
     * Long Rest. You gain additional uses when you reach certain Druid levels".
     */
    @ParameterizedTest
    @CsvSource({"3, 2", "5, 2", "11, 3", "17, 4"})
    void aDruidHasTheUsesOfItsTableAndGetsOneBackOnAShortRest(int level, int uses) {
        Combatant druid = hero(BuildClass.DRUID, CASTING_STAT_FIRST, level);
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(uses);
        druid.spendResource(ResourceIds.WILD_SHAPE, uses);

        druid.shortRest();
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(1);

        druid.longRest();
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(uses);
    }

    /**
     * What a druid of the package does with its slots spent, against a monster 25 ft away and against one beside it, where its
     * Produce Flame has Disadvantage. Its cantrip grows with it and the Beast does not: from level 11 it seldom gains by a form.
     * An ogre, with its Armor Class of 11, it then hits nearly always, with two rolls that must both hit as well; a dire wolf has 14.
     */
    @ParameterizedTest
    @CsvSource({
        "3, ogre, Bite, Bite", "5, ogre, Bite, Bite", "11, ogre, Produce Flame, Produce Flame", "11, dire-wolf, Produce Flame, Rend",
        "17, dire-wolf, Produce Flame, Produce Flame",
    })
    void aDruidWithoutASlotTakesTheFormWhileTheBeastDoesMoreThanTheCantrip(int level, String monster, String atADistance, String besideIt) {
        assertThat(whatItDoesWithoutASlot(level, monster, new Cell(10, 5))).isEqualTo(atADistance);
        assertThat(whatItDoesWithoutASlot(level, monster, new Cell(6, 5))).isEqualTo(besideIt);
    }

    private static String whatItDoesWithoutASlot(int level, String slug, Cell at) {
        Combatant druid = hero(DRUIDS_OF_RULES_25.get(level), BuildClass.DRUID, WISDOM_FIRST);
        druid.setPosition(new Cell(5, 5));
        while (!druid.availableSlotLevels().isEmpty()) {
            druid.spendSlot(druid.availableSlotLevels().get(0));
        }
        Combatant monster = MonsterCompiler.spawn(MONSTERS.require(slug), new MonsterCompiler.Placement(slug, Side.ENEMY, at));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(20, 12), List.of(druid, monster), new LabeledRandom(3))
                .policyFor(c -> c == druid ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log.events().stream().flatMap(event -> switch (event) {
            case CombatEvent.Attack attack -> Stream.of(attack.weapon());
            case CombatEvent.SpellCast cast -> Stream.of(cast.spell());
            default -> Stream.<String>empty();
        }).findFirst().orElseThrow();
    }

    // ---- spells -------------------------------------------------------------------------------------------------

    private static List<String> ids(List<Spell> spells) {
        return spells.stream().map(Spell::id).toList();
    }

    /**
     * The spell ids a hero of a class may hold at a level beyond its class's list, by the seed's subclass text.
     *
     * <p>The Fiend patron's table gives a warlock Burning Hands and Scorching Ray from level 3 and Fireball from level
     * 5 ("always prepared"). The College of Lore's Magical Discoveries lets a bard learn two spells of the cleric,
     * druid or wizard list from the level of the feature. Both texts are held against the seed here.
     */
    private static Set<String> subclassSpells(BuildClass c, int level) {
        Set<String> out = new HashSet<>();
        if (c == BuildClass.WARLOCK) {
            assertThat(FIEND_SPELLS_TEXT).contains("always have the listed spells prepared")
                    .contains("3 | Burning Hands, Command, Scorching Ray, Suggestion").contains("5 | Fireball, Stinking Cloud");
            if (level >= 3) {
                out.addAll(List.of("burning-hands", "scorching-ray"));
            }
            if (level >= 5) {
                out.add("fireball");
            }
        }
        if (c == BuildClass.BARD && level >= MAGICAL_DISCOVERIES_LEVEL) {
            assertThat(MAGICAL_DISCOVERIES_TEXT)
                    .contains("You learn two spells of your choice. These spells can come from the Cleric, Druid, or Wizard spell list");
            out.addAll(SPELL_LISTS.get("cleric"));
            out.addAll(SPELL_LISTS.get("druid"));
            out.addAll(SPELL_LISTS.get("wizard"));
        }
        return out;
    }

    /** Every spell is on the class's list or given by the subclass's text; a bard holds at most two that are not on its list. */
    private static void assertLegalSpells(BuildClass c, int level, List<String> held) {
        Set<String> classList = SPELL_LISTS.get(c.code());
        Set<String> allowed = new HashSet<>(classList);
        allowed.addAll(subclassSpells(c, level));
        assertThat(allowed).as("%s at level %d", c.code(), level).containsAll(held);
        if (c == BuildClass.BARD) {
            assertThat(held.stream().filter(id -> !classList.contains(id)).count()).as("off-list bard spells at level %d", level)
                    .isLessThanOrEqualTo(2);
        }
        if (c != BuildClass.BARD && c != BuildClass.WARLOCK) {
            assertThat(classList).as("%s at level %d", c.code(), level).containsAll(held);
        }
    }

    /** What a package of the longer lists holds, its Arcana among it and a druid's Circle Spells left out. */
    private static List<String> everythingOfTheLongerLists(BuildClass c, CasterPackage pkg) {
        List<String> held = new ArrayList<>(ids(pkg.cantrips()));
        held.addAll(ids(pkg.spells()));
        pkg.freeCasts().forEach(cast -> held.add(cast.spell().id()));
        if (c == BuildClass.DRUID) {
            held.removeAll(ARID_LAND);
        }
        return held;
    }

    /**
     * No package holds a spell its class may not have: every spell is on the class's list in the seed or is one the
     * seed's text gives the subclass built here (the Fiend patron's always-prepared spells, the Lore bard's two
     * Magical Discoveries), at any level.
     */
    @Test
    void everySpellOfEveryPackageIsOneTheSeedGivesItsClass() {
        int checked = 0;
        for (int level : LEVELS) {
            MartialCatalog catalog = CATALOGS.get(level);
            for (BuildClass c : BuildClass.CASTER_CLASSES) {
                CasterPackage pkg = catalog.casterPackageFor(c);
                List<String> held = new ArrayList<>(ids(pkg.cantrips()));
                held.addAll(ids(pkg.spells()));
                assertLegalSpells(c, level, held);
                assertLegalSpells(c, level, everythingOfTheLongerLists(c, LONGER.get(level).casterPackageFor(c)));
                checked += held.size();
            }
            SpellcastingSpec paladin = catalog.gishSpellcastingFor(BuildClass.PALADIN);
            assertThat(SPELL_LISTS.get("paladin")).containsAll(ids(paladin.cantrips())).containsAll(ids(paladin.spells()));
            assertThat(SPELL_LISTS.get("ranger")).containsAll(ids(catalog.gishSpellcastingFor(BuildClass.RANGER).spells()));
            checked += paladin.spells().size();
        }
        assertThat(checked).isGreaterThan(70);
        assertThat(MAGICAL_DISCOVERIES_LEVEL).isEqualTo(6);
    }

    /** The same for the hero each class compiles to: what it can cast in a fight is what the seed gives its class. */
    @Test
    void everyCompiledHeroCastsOnlySpellsTheSeedGivesItsClass() {
        for (int level : LEVELS) {
            for (BuildClass c : BuildClass.ALL_CLASSES) {
                for (MartialCatalog catalog : List.of(CATALOGS.get(level), LONGER.get(level))) {
                    Combatant hero = hero(catalog, c, CASTING_STAT_FIRST);
                    List<String> held = new ArrayList<>(ids(hero.cantrips()));
                    held.addAll(ids(hero.spells()));
                    // What the longer lists hold from beyond the class's list: the Circle Spells of the druid's land,
                    // and the Flame Strike of the Oath of Devotion.
                    if (catalog == LONGER.get(level) && c == BuildClass.DRUID) {
                        held.removeAll(ARID_LAND);
                    }
                    if (catalog == LONGER.get(level) && c == BuildClass.PALADIN && level >= 17) {
                        assertThat(held).contains("flame-strike");
                        held.remove("flame-strike");
                    }
                    assertLegalSpells(c, level, held);
                }
            }
        }
        assertThat(hero(BuildClass.WIZARD, CASTING_STAT_FIRST, 5).spells()).isNotEmpty();
        assertThat(hero(BuildClass.PALADIN, CASTING_STAT_FIRST, 5).spells()).isNotEmpty();
    }

    /**
     * The levels are the seed's and not the first level a slot would allow. A level 2 warlock has slots for Burning
     * Hands and no patron yet (the table starts at 3), so Hex is all it casts with them; a level 5 bard has slots for Bless and Haste and learns them at 6.
     */
    @Test
    void subclassSpellsArriveAtTheLevelTheSeedGives() {
        assertThat(ids(BETWEEN_CHECKPOINTS.get("warlock 2").spells())).containsExactly("hex");
        assertThat(BETWEEN_CHECKPOINTS.get("warlock 2").slots()).isNotEmpty();
        assertThat(ids(BETWEEN_CHECKPOINTS.get("warlock 4").spells()))
                .containsExactly("hold-person", "mind-spike", "hex", "burning-hands", "scorching-ray");
        assertThat(ids(BETWEEN_CHECKPOINTS.get("warlock 5").spells())).contains("fireball");
        assertThat(ids(BETWEEN_CHECKPOINTS.get("bard 5").spells()))
                .containsExactly("cure-wounds", "healing-word", "hold-person", "hypnotic-pattern");
        assertThat(ids(BETWEEN_CHECKPOINTS.get("bard 6").spells()))
                .containsExactly("cure-wounds", "healing-word", "hold-person", "hypnotic-pattern", "bless", "haste");
        assertThat(ids(BETWEEN_CHECKPOINTS.get("bard 4").spells())).containsExactly("cure-wounds", "healing-word", "hold-person");
    }

    /** A spell that neither the class list nor the subclass text gives is not legal, whoever holds it. */
    @Test
    void theLegalityCheckRefusesWhatTheSeedDoesNotGive() {
        assertThat(subclassSpells(BuildClass.WARLOCK, 3)).containsExactlyInAnyOrder("burning-hands", "scorching-ray");
        assertThat(subclassSpells(BuildClass.WARLOCK, 5)).contains("fireball").doesNotContain("haste", "bless");
        assertThat(subclassSpells(BuildClass.BARD, 5)).isEmpty();
        assertThat(subclassSpells(BuildClass.BARD, 6)).contains("bless", "haste");
        assertThat(subclassSpells(BuildClass.WIZARD, 17)).isEmpty();
        assertThat(SPELL_LISTS.get("warlock")).contains("hold-person", "mind-spike", "hypnotic-pattern")
                .doesNotContain("burning-hands", "scorching-ray", "fireball");
        assertThat(SPELL_LISTS.get("cleric")).contains("bless");
        assertThat(SPELL_LISTS.get("wizard")).contains("haste");
    }

    /** A package holds no spell above the highest slot its class has at the level. */
    @Test
    void everySpellOfAPackageHasASlotAtItsLevel() {
        for (int level : LEVELS) {
            for (BuildClass c : BuildClass.CASTER_CLASSES) {
                for (MartialCatalog catalog : List.of(CATALOGS.get(level), LONGER.get(level))) {
                    CasterPackage pkg = catalog.casterPackageFor(c);
                    int highest = pkg.slots().stream().mapToInt(SpellcastingSpec.Slot::level).max().orElseThrow();
                    assertThat(pkg.spells()).as("%s at level %d", c.code(), level).isNotEmpty()
                            .allMatch(spell -> spell.level() <= highest);
                }
            }
        }
        // A level 3 wizard has slots of levels 1 and 2: no Fireball and no Hypnotic Pattern yet.
        assertThat(ids(CATALOGS.get(3).casterPackageFor(BuildClass.WIZARD).spells())).containsExactly("burning-hands", "scorching-ray", "hold-person", "shield");
        assertThat(ids(CATALOGS.get(5).casterPackageFor(BuildClass.WIZARD).spells()))
                .containsExactly("burning-hands", "scorching-ray", "fireball", "hold-person", "hypnotic-pattern", "shield");
    }

    /**
     * Bless and Haste are not bard spells. The bard heals, holds and, from level 5, casts Hypnotic Pattern; from the
     * level of Magical Discoveries (6, so at 11 and 17 here) the Lore bard has learned Bless and Haste.
     */
    @Test
    void theBardCastsBardSpellsAndItsTwoMagicalDiscoveries() {
        CasterPackage three = CATALOGS.get(3).casterPackageFor(BuildClass.BARD);
        assertThat(ids(three.cantrips())).containsExactly("starry-wisp", "vicious-mockery");
        assertThat(ids(three.spells())).containsExactly("cure-wounds", "healing-word", "hold-person");
        assertThat(ids(CATALOGS.get(5).casterPackageFor(BuildClass.BARD).spells()))
                .containsExactly("cure-wounds", "healing-word", "hold-person", "hypnotic-pattern");
        for (int level : new int[] {11, 17}) {
            assertThat(ids(CATALOGS.get(level).casterPackageFor(BuildClass.BARD).spells()))
                    .containsExactly("cure-wounds", "healing-word", "hold-person", "hypnotic-pattern", "bless", "haste");
        }
        assertThat(SPELL_LISTS.get("bard")).contains("cure-wounds", "healing-word", "starry-wisp").doesNotContain("bless", "haste");
    }

    /** The order is the one the engine gets them in, and so the one that decides between spells that are worth the same. */
    @Test
    void theLongerListsOfTheBardAndTheWarlockAddToTodaysInThisOrder() {
        assertThat(ids(LONGER.get(17).casterPackageFor(BuildClass.BARD).spells()))
                .containsExactly("cure-wounds", "healing-word", "hold-person", "hypnotic-pattern", "bless", "haste",
                        "mass-healing-word", "mass-cure-wounds", "hold-monster", "befuddlement", "power-word-heal");
        assertThat(ids(LONGER.get(17).casterPackageFor(BuildClass.WARLOCK).spells()))
                .containsExactly("hold-person", "mind-spike", "hypnotic-pattern", "hex", "burning-hands", "scorching-ray",
                        "fireball", "hold-monster");
    }

    /**
     * Mind Spike, Hypnotic Pattern and Hex are warlock spells; Burning Hands and Scorching Ray (from level 3) and Fireball
     * (from level 5) are the Fiend patron's always-prepared spells that the engine plays.
     */
    @Test
    void theWarlocksPactSlotsHaveSpellsToGoTo() {
        assertThat(ids(CATALOGS.get(3).casterPackageFor(BuildClass.WARLOCK).spells()))
                .containsExactly("hold-person", "mind-spike", "hex", "burning-hands", "scorching-ray");
        for (int level : new int[] {5, 11, 17}) {
            assertThat(ids(CATALOGS.get(level).casterPackageFor(BuildClass.WARLOCK).spells()))
                    .containsExactly("hold-person", "mind-spike", "hypnotic-pattern", "hex", "burning-hands", "scorching-ray", "fireball");
        }
    }

    /**
     * At every level, against every monster of that level's solo library and of the party libraries of the three
     * reference parties (six, four and three members, who meet different monsters), the warlock holds a spell it can
     * cast with a Pact Magic slot and that can affect the monster: damage the monster is not immune to, or a condition
     * that can take hold of it. Against the iron golem, which the parties of three and of six meet at level 17, that is Hex
     * and nothing else: it is immune to fire, to psychic damage and to charms.
     */
    @Test
    void theWarlockHasASlotSpellForEveryMonsterOfTheLibraries() {
        int monstersChecked = 0;
        Map<Integer, Set<String>> without = new TreeMap<>();
        for (int level : LEVELS) {
            MartialCatalog catalog = CATALOGS.get(level);
            CasterPackage pkg = catalog.casterPackageFor(BuildClass.WARLOCK);
            CasterPackage longer = LONGER.get(level).casterPackageFor(BuildClass.WARLOCK);
            List<MonsterTemplate> library = new ArrayList<>();
            catalog.scenarios().forEach(scenario -> library.addAll(scenario.plan()));
            for (PartyTemplate party : PartyTemplate.ALL) {
                PartyScenarios.load(MONSTERS, XP_BY_CR, party.roles().size(), level).forEach(scenario -> library.addAll(scenario.plan()));
            }
            for (MonsterTemplate monster : library) {
                Combatant spawned = MonsterCompiler.spawn(monster, new MonsterCompiler.Placement("m", Side.ENEMY, new Cell(0, 0)));
                if (Stream.of(pkg, longer).anyMatch(
                        held -> held.spells().stream().noneMatch(spell -> canAffect(spell, spawned)))) {
                    without.computeIfAbsent(level, l -> new TreeSet<>()).add(monster.slug());
                }
                monstersChecked++;
            }
        }
        assertThat(monstersChecked).isGreaterThan(400);
        assertThat(without).as("monsters of the libraries the warlock has no slot spell for, by level").isEmpty();
        assertThat(PartyTemplate.ALL).extracting(party -> party.roles().size()).containsExactly(6, 4, 3);
        Combatant ironGolem = MonsterCompiler.spawn(MONSTERS.find("iron-golem"), new MonsterCompiler.Placement("m", Side.ENEMY, new Cell(0, 0)));
        for (Map<Integer, MartialCatalog> catalogs : List.of(CATALOGS, LONGER)) {
            assertThat(catalogs.get(17).casterPackageFor(BuildClass.WARLOCK).spells())
                    .filteredOn(spell -> canAffect(spell, ironGolem))
                    .containsExactly(SpellCatalog.HEX);
        }
        // Hold Person alone, the package of old, affects none of them: no monster of the libraries is a Humanoid.
        Combatant goblin = MonsterCompiler.spawn(MONSTERS.find("goblin-warrior"), new MonsterCompiler.Placement("m", Side.ENEMY, new Cell(0, 0)));
        assertThat(canAffect(SpellCatalog.HOLD_PERSON, goblin)).isFalse();
        assertThat(canAffect(SpellCatalog.MIND_SPIKE, goblin)).isTrue();
        // The libraries built by rule hold a monster neither Mind Spike nor a charm touches: the Fiend's fire is the answer.
        Combatant golem = MonsterCompiler.spawn(MONSTERS.find("stone-golem"), new MonsterCompiler.Placement("m", Side.ENEMY, new Cell(0, 0)));
        assertThat(canAffect(SpellCatalog.MIND_SPIKE, golem)).isFalse();
        assertThat(canAffect(SpellCatalog.byId("hypnotic-pattern"), golem)).isFalse();
        assertThat(canAffect(SpellCatalog.byId("fireball"), golem)).isTrue();
    }

    /**
     * Whether a spell does anything to a monster: a control spell it is susceptible to, or damage of a type it is not
     * immune to. Mind Spike deals Psychic damage (see {@link #mindSpikeIsWhatTheSeedSays}); the Fiend patron's spells
     * deal Fire, which is what the warlock has left against a stone golem, immune to Psychic damage and to charms.
     */
    private static boolean canAffect(Spell spell, Combatant monster) {
        return switch (spell.kind()) {
            case SpellKind.Control control -> Conditions.isSusceptibleTo(monster, control);
            case SpellKind.AttackDamage attack -> monster.damageResponseFor(attack.damageType()) != DamageResponse.IMMUNE;
            case SpellKind.SaveDamage save -> monster.damageResponseFor(save.damageType()) != DamageResponse.IMMUNE;
            case SpellKind.Mark mark -> monster.damageResponseFor(mark.damageType()) != DamageResponse.IMMUNE;
            default -> false;
        };
    }

    /** Hunter's Mark and Hex: level 1, a Bonus Action, 90 feet, concentration, 1d6 on every hit; the Hex moves a turn later. */
    @Test
    void theTwoMarksAreWhatTheSeedSays() {
        for (Spell mark : List.of(SpellCatalog.HUNTERS_MARK, SpellCatalog.HEX)) {
            assertThat(mark.level()).isEqualTo(1);
            assertThat(mark.rangeFt()).isEqualTo(90);
            assertThat(mark.concentration()).isTrue();
            assertThat(mark.action()).isEqualTo(Spell.CastingTime.BONUS);
            assertThat(SpellCatalog.byId(mark.id())).isSameAs(mark);
        }
        assertThat(SpellCatalog.HUNTERS_MARK.kind()).isEqualTo(new SpellKind.Mark(Dice.of(1, 6), DamageType.FORCE, false));
        assertThat(SpellCatalog.HEX.kind()).isEqualTo(new SpellKind.Mark(Dice.of(1, 6), DamageType.NECROTIC, true));
    }

    /** Starry Wisp: a ranged spell attack for 1d8 Radiant at 60 feet, a die more at levels 5, 11 and 17. */
    @Test
    void starryWispIsWhatTheSeedSays() {
        Spell wisp = SpellCatalog.STARRY_WISP;
        assertThat(wisp.level()).isZero();
        assertThat(wisp.rangeFt()).isEqualTo(60);
        assertThat(wisp.concentration()).isFalse();
        assertThat(wisp.action()).isEqualTo(Spell.CastingTime.ACTION);
        SpellKind.AttackDamage kind = (SpellKind.AttackDamage) wisp.kind();
        assertThat(kind.damageType()).isEqualTo(DamageType.RADIANT);
        assertThat(kind.rays()).isEqualTo(1);
        assertThat(kind.addSpellMod()).isFalse();
        assertThat(kind.damage().at(0, 4)).isEqualTo(Dice.of(1, 8));
        assertThat(kind.damage().at(0, 5)).isEqualTo(Dice.of(2, 8));
        assertThat(kind.damage().at(0, 11)).isEqualTo(Dice.of(3, 8));
        assertThat(kind.damage().at(0, 17)).isEqualTo(Dice.of(4, 8));
        assertThat(SpellCatalog.byId("starry-wisp")).isSameAs(wisp);
    }

    /** Vicious Mockery: 60 feet, a Wisdom save for 1d6 Psychic or nothing, a die more at levels 5, 11 and 17, and the hindrance. */
    @Test
    void viciousMockeryIsWhatTheSeedSays() {
        Spell mockery = SpellCatalog.VICIOUS_MOCKERY;
        assertThat(mockery.level()).isZero();
        assertThat(mockery.rangeFt()).isEqualTo(60);
        assertThat(mockery.concentration()).isFalse();
        assertThat(mockery.action()).isEqualTo(Spell.CastingTime.ACTION);
        SpellKind.SaveDamage kind = (SpellKind.SaveDamage) mockery.kind();
        assertThat(kind.save()).isEqualTo(Ability.WIS);
        assertThat(kind.damageType()).isEqualTo(DamageType.PSYCHIC);
        assertThat(kind.onSuccess()).isEqualTo(SpellKind.OnSuccess.NONE);
        assertThat(kind.area()).isNull();
        assertThat(kind.hindersNextAttack()).isTrue();
        assertThat(((SpellKind.SaveDamage) SpellCatalog.SACRED_FLAME.kind()).hindersNextAttack()).isFalse();
        assertThat(kind.damage().at(0, 4)).isEqualTo(Dice.of(1, 6));
        assertThat(kind.damage().at(0, 5)).isEqualTo(Dice.of(2, 6));
        assertThat(kind.damage().at(0, 11)).isEqualTo(Dice.of(3, 6));
        assertThat(kind.damage().at(0, 17)).isEqualTo(Dice.of(4, 6));
        assertThat(SpellCatalog.byId("vicious-mockery")).isSameAs(mockery);
    }

    /** Mind Spike: level 2, 120 feet, concentration; a Wisdom save for 3d8 Psychic, half on a success, 1d8 more a slot level. */
    @Test
    void mindSpikeIsWhatTheSeedSays() {
        Spell spike = SpellCatalog.MIND_SPIKE;
        assertThat(spike.level()).isEqualTo(2);
        assertThat(spike.rangeFt()).isEqualTo(120);
        assertThat(spike.concentration()).isTrue();
        assertThat(spike.action()).isEqualTo(Spell.CastingTime.ACTION);
        SpellKind.SaveDamage kind = (SpellKind.SaveDamage) spike.kind();
        assertThat(kind.save()).isEqualTo(Ability.WIS);
        assertThat(kind.damageType()).isEqualTo(DamageType.PSYCHIC);
        assertThat(kind.onSuccess()).isEqualTo(SpellKind.OnSuccess.HALF);
        assertThat(kind.area()).isNull();
        assertThat(kind.damage().at(2, 3)).isEqualTo(Dice.of(3, 8));
        assertThat(kind.damage().at(3, 5)).isEqualTo(Dice.of(4, 8));
        assertThat(kind.damage().at(5, 17)).isEqualTo(Dice.of(6, 8));
        assertThat(SpellCatalog.byId("mind-spike")).isSameAs(spike);
    }
}
