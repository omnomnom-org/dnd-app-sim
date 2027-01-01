package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.SeedTables;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.Mastery;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.item.ItemShelf;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/** The weapons a person names for the masteries of a hero, on the hero its kit builds. */
class ClassKitMasteriesTest {

    private static final AbilityScores BASE = AbilityScores.of(15, 14, 13, 10, 12, 8);
    private static final List<String> WITH_MASTERY = List.of("barbarian", "fighter", "paladin", "ranger", "rogue");
    /** The eight main weapons that a hero here can be given. */
    private static final List<String> MAIN_WEAPONS = List.of(Gear.GREATAXE, Gear.GREATSWORD, Gear.LONGSWORD, Gear.RAPIER,
            Gear.SHORTSWORD, Gear.HANDAXE, Gear.LONGBOW, Gear.SHORTBOW);

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static ClassKit kit(String classSlug, int level, HeroHabits habits, String... named) {
        return ClassKit.load(source, classSlug, level, habits)
                .with(new HeroChoices(null, null, null, null, ItemChoices.NONE, null, Set.of(named)));
    }

    private static Combatant hero(ClassKit kit, String weapon, boolean shield) {
        WeaponInfo held = source.weapon(weapon);
        return kit.martial("hero", "H", Side.PARTY, new Cell(0, 0), BASE,
                new Loadout(held, false, kit.armorFor(BASE), shield, null));
    }

    private static List<String> mastered(Combatant hero) {
        return hero.attacks().stream()
                .map(attack -> attack.name() + " " + attack.wielding().mastery())
                .toList();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Longsword|Longsword SAP,Javelin null",
            "Javelin|Longsword null,Javelin SLOW",
            "Longsword,Javelin|Longsword SAP,Javelin SLOW",
            "Warhammer,Maul|Longsword null,Javelin null",
            "''|Longsword null,Javelin null",
    })
    void theNamedWeaponsAndNoOthersAreMasteredWhereTheHabitsGiveNoMastery(String named, String attacks) {
        String[] names = named.isEmpty() ? new String[0] : named.split(",");

        Combatant hero = hero(kit("fighter", 5, HeroHabits.RULES_25, names), Gear.LONGSWORD, false);

        assertThat(mastered(hero)).containsExactly(attacks.split(","));
    }

    @Test
    void aListThatIsNamedIsNotToppedUpWhereTheHabitsGiveMastery() {
        Combatant hero = hero(kit("fighter", 5, HeroHabits.RULES_26, Gear.JAVELIN), Gear.LONGSWORD, false);

        assertThat(mastered(hero)).containsExactly("Longsword null", "Javelin SLOW");
    }

    @ParameterizedTest
    @CsvSource({"9", "13", "20"})
    void aNamedListBringsNoTacticalMaster(int level) {
        Combatant hero = hero(kit("fighter", level, HeroHabits.RULES_25, Gear.GREATSWORD), Gear.GREATSWORD, false);

        assertThat(hero.attacks().getFirst())
                .satisfies(attack -> assertThat(attack.wielding().mastery()).isEqualTo(Mastery.GRAZE))
                .satisfies(attack -> assertThat(attack.wielding().anyOf()).isEmpty());
    }

    @Test
    void whereTheHabitsGiveMasteryANamedListHasTacticalMaster() {
        Combatant hero = hero(kit("fighter", 9, HeroHabits.RULES_26, Gear.GREATSWORD), Gear.GREATSWORD, false);

        assertThat(hero.attacks().getFirst().wielding().anyOf()).isNotEmpty();
    }

    @Test
    void aNamedListBringsNeitherSecondWindNorActionSurge() {
        Combatant hero = hero(kit("fighter", 5, HeroHabits.RULES_25, Gear.GREATSWORD), Gear.GREATSWORD, false);

        assertThat(List.of(hero.resourceCount(ResourceIds.SECOND_WIND), hero.resourceCount(ResourceIds.ACTION_SURGE)))
                .containsExactly(0, 0);
    }

    /**
     * No monster has a size, so a Push would throw a Huge creature, and Topple asks a save that nothing here measured. No
     * weapon that a hero of a class with Weapon Mastery can carry has either.
     */
    @ParameterizedTest
    @ValueSource(ints = {1, 5, 20})
    void noWeaponThatAHeroCanCarryHasPushToppleOrNick(int level) {
        Set<Mastery> carried = EnumSet.noneOf(Mastery.class);
        for (String classSlug : WITH_MASTERY) {
            ClassKit kit = kit(classSlug, level, HeroHabits.RULES_25);
            for (String weapon : MAIN_WEAPONS.stream()
                    .filter(name -> kit.classInfo().training().isProficientWith(source.weapon(name)))
                    .toList()) {
                for (boolean shield : new boolean[] {false, true}) {
                    if (shield && !kit.classInfo().training().canUseShield()) {
                        continue;
                    }
                    hero(kit, weapon, shield).attacks().stream()
                            .map(AttackProfile::name)
                            .map(name -> source.weapon(name).mastery())
                            .filter(Objects::nonNull)
                            .forEach(carried::add);
                }
            }
        }

        assertThat(carried).isNotEmpty().doesNotContain(Mastery.PUSH, Mastery.TOPPLE, Mastery.NICK);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "fighter|1|3", "fighter|3|3", "fighter|4|4", "fighter|9|4", "fighter|10|5", "fighter|16|6", "fighter|20|6",
            "barbarian|1|2", "barbarian|3|2", "barbarian|4|3", "barbarian|10|4", "barbarian|20|4",
            "paladin|1|2", "paladin|20|2", "ranger|1|2", "ranger|20|2", "rogue|1|2", "rogue|20|2",
            "monk|20|0", "wizard|20|0", "cleric|5|0",
    })
    void asManyKindsMayBeNamedAsTheClassHasLearnedAtItsLevel(String classSlug, int level, int learned) {
        assertThat(ClassKit.load(source, classSlug, level).masteryRules().learned()).isEqualTo(learned);
    }

    /** Where the seed has the number in a column of the class table, it is the one that may be named. */
    @ParameterizedTest
    @ValueSource(strings = {"fighter", "barbarian"})
    void theNumbersAreThoseOfTheClassTable(String classSlug) {
        try (SeedTables tables = SeedTables.open()) {
            for (int level = 1; level <= 20; level++) {
                assertThat(ClassKit.load(source, classSlug, level).masteryRules().learned())
                        .as("%s %d", classSlug, level)
                        .isEqualTo(tables.column(classSlug, level, "weaponMastery"));
            }
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "barbarian|Longbow|a barbarian masters Melee weapons only; the Longbow is a Ranged one",
            "barbarian|Blowgun|a barbarian masters Melee weapons only; the Blowgun is a Ranged one",
            "rogue|Greataxe|a rogue is not proficient with the Greataxe",
            "rogue|Longbow|a rogue is not proficient with the Longbow",
            "barbarian|Greatsword|", "barbarian|Javelin|", "rogue|Rapier|", "rogue|Shortbow|", "rogue|Scimitar|",
            "fighter|Blowgun|", "paladin|Longbow|", "ranger|Maul|",
    })
    void aWeaponTheClassCannotMasterIsBarredWithItsReason(String classSlug, String weapon, String reason) {
        MasteryRules rules = ClassKit.load(source, classSlug, 5).masteryRules();

        assertThat(rules.barred(source.weapon(weapon)).orElse(null)).isEqualTo(reason);
    }

    @Test
    void anItemThatTrainsTheBowsLetsARogueNameThem() {
        ItemShelf.Named bracers = new ItemShelf(source.items()).find("bracers-of-archery").orElseThrow();
        ClassKit kit = ClassKit.load(source, "rogue", 5).with(new HeroChoices(null, null, null, null,
                new ItemChoices(List.of(new ItemChoice(bracers.item(), bracers.kind(), null, null)))));

        assertThat(Stream.of(Gear.LONGBOW, Gear.SHORTBOW)
                .map(name -> kit.masteryRules().barred(source.weapon(name))))
                .isNotEmpty()
                .allSatisfy(reason -> assertThat(reason).isEmpty());
    }

    @Test
    void theReferenceDataHasThirtyEightWeaponsByName() {
        assertThat(source.weapons())
                .extracting(WeaponInfo::name)
                .hasSize(38)
                .doesNotHaveDuplicates()
                .isSorted()
                .contains(Gear.LONGSWORD, "War Pick");
    }

    @Test
    void everyPropertyButNickIsPlayed() {
        assertThat(Arrays.stream(Mastery.values()).filter(mastery -> !mastery.isPlayed()))
                .containsExactly(Mastery.NICK);
    }
}
