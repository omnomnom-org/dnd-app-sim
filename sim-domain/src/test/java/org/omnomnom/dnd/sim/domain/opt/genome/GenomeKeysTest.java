package org.omnomnom.dnd.sim.domain.opt.genome;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Loadout;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * One hero, one key. The optimizer caches evaluations and lists its builds by {@link Genomes#key}, so two genomes that
 * compile to the same hero must not have two keys. From the level of the Champion's second Fighting Style a fighter
 * has every style that does something for it whichever its genome names, so the repair settles the style gene there.
 */
class GenomeKeysTest {

    private static final List<Integer> STRENGTH_FIRST = List.of(0, 2, 1, 5, 3, 4);
    private static final List<Integer> DEXTERITY_FIRST = List.of(5, 0, 1, 4, 2, 3);
    private static final List<FightingStyle> STYLES = List.of(FightingStyle.ARCHERY, FightingStyle.DEFENSE, FightingStyle.GREAT_WEAPON);
    private static final String GREATSWORD = "Greatsword";

    static final Map<Integer, MartialCatalog> CATALOGS = new LinkedHashMap<>();
    static ClassKit fighterAtSix;
    static ClassKit fighterAtSeven;

    @BeforeAll
    static void open() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            MonsterCatalog monsters = MonsterCatalog.load(source);
            for (int level : new int[] {3, 5, 11, 17}) {
                CATALOGS.put(level, MartialCatalog.load(source, monsters, level));
            }
            fighterAtSix = ClassKit.load(source, "fighter", 6);
            fighterAtSeven = ClassKit.load(source, "fighter", 7);
        }
    }

    /** Every number and feature a fight reads from a compiled hero: two heroes with the same sheet are one hero. */
    private static List<Object> sheet(Combatant c) {
        return List.of(c.abilities(), c.ac(), c.maxHp(), c.speedFt(), c.attacks(), c.extraAttacks(),
                c.features().stream().map(Feature::id).toList(), c.spec().resources(), c.spec().saveProficiencies());
    }

    /** The genes of a genome but for its ability assignment. */
    private static String gear(Genome g) {
        return String.join("|", g.weaponName(), String.valueOf(g.armorName()), String.valueOf(g.shield()), String.valueOf(g.twoHanded()),
                String.valueOf(g.fightingStyle()));
    }

    /** The distinct fighters the operators make at a level, by key: random genomes, each mutated and crossed thirty times. */
    private static Map<String, Genome> operatorMadeFighters(MartialCatalog catalog) {
        List<BuildClass> fighters = List.of(BuildClass.FIGHTER);
        LabeledRandom random = new LabeledRandom(7_000L + catalog.level());
        Map<String, Genome> byKey = new LinkedHashMap<>();
        for (int chain = 0; chain < 500; chain++) {
            Genome a = Genomes.randomGenome(catalog, random, "a:" + chain, fighters);
            Genome b = Genomes.randomGenome(catalog, random, "b:" + chain, fighters);
            byKey.put(Genomes.key(a), a);
            byKey.put(Genomes.key(b), b);
            for (int step = 0; step < 30; step++) {
                a = Genomes.mutate(a, catalog, random, "m:" + chain + ":" + step, fighters);
                b = Genomes.crossover(a, b, catalog, random, "x:" + chain + ":" + step);
                byKey.put(Genomes.key(a), a);
                byKey.put(Genomes.key(b), b);
            }
        }
        return byKey;
    }

    /** The genomes of a sample grouped by the hero they compile to. */
    private static Map<List<Object>, List<Genome>> byHero(Map<String, Genome> byKey, MartialCatalog catalog) {
        Map<List<Object>, List<Genome>> out = new LinkedHashMap<>();
        for (Genome g : byKey.values()) {
            out.computeIfAbsent(sheet(Genomes.build(g, catalog, "hero")), hero -> new ArrayList<>()).add(g);
        }
        return out;
    }

    /**
     * 31,000 operator-made fighters a level. At level 11 no two distinct keys compile to the same fighter. At level 17
     * none do that differ in a gene of their gear: what is left is two ability assignments that reach the same capped
     * scores (the 15 and the 14 swapped are both 20 by then), which the docs list as a known gap.
     */
    @Test
    void fromTheChampionsSecondStyleNoTwoKeysAreOneFighter() {
        for (int level : new int[] {11, 17}) {
            MartialCatalog catalog = CATALOGS.get(level);
            Map<String, Genome> byKey = operatorMadeFighters(catalog);
            assertThat(byKey.size()).as("distinct keys at level %d", level).isGreaterThan(3_000);
            assertThat(byKey.values()).extracting(Genome::fightingStyle).as("level %d", level).containsOnly(FightingStyle.DEFENSE);
            Map<List<Object>, List<Genome>> heroes = byHero(byKey, catalog);
            for (List<Genome> oneHero : heroes.values()) {
                assertThat(oneHero.stream().map(GenomeKeysTest::gear).distinct().toList())
                        .as("keys of one fighter at level %d: %s", level, oneHero.stream().map(Genomes::key).toList())
                        .hasSize(1);
            }
            if (level == 11) {
                assertThat(heroes).as("level 11: as many fighters as keys").hasSize(byKey.size());
            }
        }
    }

    /** Below the second style the gene still chooses: the sample holds all three styles, and no two keys are one fighter. */
    @Test
    void beforeTheSecondStyleEveryStyleIsItsOwnFighter() {
        for (int level : new int[] {3, 5}) {
            MartialCatalog catalog = CATALOGS.get(level);
            Map<String, Genome> byKey = operatorMadeFighters(catalog);
            assertThat(byKey.values()).extracting(Genome::fightingStyle).as("level %d", level)
                    .contains(FightingStyle.ARCHERY, FightingStyle.DEFENSE, FightingStyle.GREAT_WEAPON);
            assertThat(byHero(byKey, catalog)).as("level %d: as many fighters as keys", level).hasSize(byKey.size());
        }
    }

    /** The grips a weapon can be held with: a Two-Handed weapon in two hands, a versatile one either way, any other in one. */
    private static List<Boolean> grips(WeaponInfo weapon) {
        if (weapon.has(WeaponProperty.TWO_HANDED)) {
            return List.of(true);
        }
        return weapon.versatileDiceCount() == null ? List.of(false) : List.of(false, true);
    }

    private static Combatant fighter(ClassKit kit, AbilityScores base, WeaponInfo weapon, boolean twoHanded, FightingStyle style) {
        return kit.martial("hero", "Hero", Side.PARTY, new Cell(0, 0), base, new Loadout(weapon, twoHanded, kit.armorFor(base), false, style));
    }

    /**
     * What the settling rests on, shown without the repair: compiled straight from the kit, a fighter of level 11 or
     * 17 is the same hero whichever of the styles that do something for it it names, with every weapon and grip. At
     * level 5 the same styles give different heroes.
     */
    @Test
    void fromTheSecondStyleEveryUsefulStyleGivesTheSameFighter() {
        AbilityScores base = Genomes.abilitiesFrom(STRENGTH_FIRST);
        int withTwoStyles = 0;
        for (int level : new int[] {5, 11, 17}) {
            MartialCatalog catalog = CATALOGS.get(level);
            ClassKit kit = catalog.kitFor(BuildClass.FIGHTER);
            for (WeaponInfo weapon : catalog.weapons()) {
                for (boolean twoHanded : grips(weapon)) {
                    List<FightingStyle> useful = STYLES.stream().filter(style -> style.doesSomethingFor(weapon, twoHanded, true)).toList();
                    List<List<Object>> heroes = useful.stream().map(style -> sheet(fighter(kit, base, weapon, twoHanded, style))).distinct().toList();
                    String what = weapon.name() + (twoHanded ? " in two hands" : "") + " at level " + level;
                    assertThat(useful).as(what).contains(FightingStyle.DEFENSE);
                    assertThat(heroes).as(what).hasSize(level == 5 ? useful.size() : 1);
                    withTwoStyles += useful.size() == 2 ? 1 : 0;
                }
            }
        }
        // Greataxe, greatsword, the longsword in two hands, longbow and shortbow, at three levels.
        assertThat(withTwoStyles).isEqualTo(3 * 5);
    }

    /**
     * The settled style is Defense, the first in the order the second style is taken, for every fighter in armor from
     * level 7 (the level of "Additional Fighting Style" in the seed) and for nobody else: not a fighter of level 6,
     * and not a paladin or a ranger at any level, who have one style and choose it.
     */
    @Test
    void onlyAChampionWithItsSecondStyleHasASettledStyle() {
        WeaponInfo greatsword = CATALOGS.get(3).weaponByName(GREATSWORD);
        WeaponInfo longbow = CATALOGS.get(3).weaponByName("Longbow");
        assertThat(fighterAtSix.settledStyle(greatsword, true, true)).isEmpty();
        assertThat(fighterAtSeven.settledStyle(greatsword, true, true)).contains(FightingStyle.DEFENSE);
        assertThat(fighterAtSeven.settledStyle(longbow, true, true)).contains(FightingStyle.DEFENSE);
        // Without armor Defense does nothing, and the style of the weapon is the first left.
        assertThat(fighterAtSeven.settledStyle(greatsword, true, false)).contains(FightingStyle.GREAT_WEAPON);
        assertThat(fighterAtSeven.settledStyle(longbow, true, false)).contains(FightingStyle.ARCHERY);
        for (MartialCatalog catalog : CATALOGS.values()) {
            Optional<FightingStyle> fighters = catalog.kitFor(BuildClass.FIGHTER).settledStyle(greatsword, true, true);
            assertThat(fighters.isPresent()).as("fighter at level %d", catalog.level()).isEqualTo(catalog.level() >= 7);
            for (BuildClass other : List.of(BuildClass.PALADIN, BuildClass.RANGER, BuildClass.BARBARIAN)) {
                assertThat(catalog.kitFor(other).settledStyle(greatsword, true, true)).as("%s at %d", other.code(), catalog.level()).isEmpty();
            }
        }
    }

    /**
     * The repair: at levels 3 and 5 a fighter keeps the style it names; at 11 and 17 it is recorded with Defense and
     * is still the hero with both styles (Great Weapon Fighting on its greatsword, Archery's +2 on its longbow). A
     * paladin and a ranger keep theirs at every level.
     */
    @Test
    void repairSettlesAFightersStyleAndTheHeroKeepsBothStyles() {
        for (MartialCatalog catalog : CATALOGS.values()) {
            int level = catalog.level();
            boolean settled = level >= 7;
            Genome greatWeapon = new Genome(BuildClass.FIGHTER, STRENGTH_FIRST, GREATSWORD, null, false, true, FightingStyle.GREAT_WEAPON);
            Genome defense = new Genome(BuildClass.FIGHTER, STRENGTH_FIRST, GREATSWORD, null, false, true, FightingStyle.DEFENSE);
            Genome archer = new Genome(BuildClass.FIGHTER, DEXTERITY_FIRST, "Longbow", null, false, true, FightingStyle.ARCHERY);
            assertThat(Genomes.repair(greatWeapon, catalog).fightingStyle()).as("level %d", level)
                    .isEqualTo(settled ? FightingStyle.DEFENSE : FightingStyle.GREAT_WEAPON);
            assertThat(Genomes.repair(archer, catalog).fightingStyle()).as("level %d", level)
                    .isEqualTo(settled ? FightingStyle.DEFENSE : FightingStyle.ARCHERY);
            String keyOfGreatWeapon = Genomes.key(Genomes.repair(greatWeapon, catalog));
            String keyOfDefense = Genomes.key(Genomes.repair(defense, catalog));
            List<Object> heroOfGreatWeapon = sheet(Genomes.build(greatWeapon, catalog, "hero"));
            List<Object> heroOfDefense = sheet(Genomes.build(defense, catalog, "hero"));
            if (settled) {
                assertThat(keyOfGreatWeapon).as("one key at level %d", level).isEqualTo(keyOfDefense);
                assertThat(heroOfGreatWeapon).as("one hero at level %d", level).isEqualTo(heroOfDefense);
            } else {
                assertThat(keyOfGreatWeapon).as("two keys at level %d", level).isNotEqualTo(keyOfDefense);
                assertThat(heroOfGreatWeapon).as("two heroes at level %d", level).isNotEqualTo(heroOfDefense);
            }
            assertThat(Genomes.build(greatWeapon, catalog, "hero").features().stream().map(Feature::id).toList())
                    .as("level %d", level).contains("great-weapon-fighting");
            for (BuildClass other : List.of(BuildClass.PALADIN, BuildClass.RANGER)) {
                Genome theirs = new Genome(other, STRENGTH_FIRST, GREATSWORD, null, false, true, FightingStyle.GREAT_WEAPON);
                assertThat(Genomes.repair(theirs, catalog).fightingStyle()).as("%s at %d", other.code(), level)
                        .isEqualTo(FightingStyle.GREAT_WEAPON);
            }
        }
        // Dexterity 20 at level 11 (+5), proficiency +4, Archery +2: the archer recorded with Defense still has Archery.
        Genome archer = new Genome(BuildClass.FIGHTER, DEXTERITY_FIRST, "Longbow", null, false, true, FightingStyle.ARCHERY);
        Combatant eleven = Genomes.build(archer, CATALOGS.get(11), "hero");
        assertThat(eleven.attacks().get(0).attackBonus()).isEqualTo(5 + 4 + 2);
        assertThat(eleven.ac()).isEqualTo(12 + 5 + 1);
    }
}
