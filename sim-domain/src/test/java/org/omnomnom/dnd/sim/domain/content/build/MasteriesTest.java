package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;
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
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/** Who can use the mastery property of which weapon, and which heroes have one on their attacks. */
class MasteriesTest {

    private static final Set<Mastery> TACTICAL = Set.of(Mastery.PUSH, Mastery.SAP, Mastery.SLOW);

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static BuildSpec.Builder hero(String classSlug, int level, String weapon) {
        return BuildSpec.builder("Hero", source.classInfo(classSlug), level, AbilityScores.allTens(), source.weapon(weapon))
                .habits(HeroHabits.RULES_26);
    }

    private static List<Mastery> properties(Combatant hero) {
        return hero.spec().attacks().stream()
                .map(attack -> attack.wielding() == null ? null : attack.wielding().mastery())
                .toList();
    }

    @ParameterizedTest
    @CsvSource({
            "Battleaxe, TOPPLE", "Blowgun, VEX", "Club, SLOW", "Dagger, NICK",
            "Dart, VEX", "Flail, SAP", "Glaive, GRAZE", "Greataxe, CLEAVE",
            "Greatclub, PUSH", "Greatsword, GRAZE", "Halberd, CLEAVE", "Hand Crossbow, VEX",
            "Handaxe, VEX", "Heavy Crossbow, PUSH", "Javelin, SLOW", "Lance, TOPPLE",
            "Light Crossbow, SLOW", "Light Hammer, NICK", "Longbow, SLOW", "Longsword, SAP",
            "Mace, SAP", "Maul, TOPPLE", "Morningstar, SAP", "Musket, SLOW",
            "Pike, PUSH", "Pistol, VEX", "Quarterstaff, TOPPLE", "Rapier, VEX",
            "Scimitar, NICK", "Shortbow, VEX", "Shortsword, VEX", "Sickle, NICK",
            "Sling, SLOW", "Spear, SAP", "Trident, TOPPLE", "Warhammer, PUSH",
            "War Pick, SAP", "Whip, SLOW"
    })
    void eachWeaponHasThePropertyTheSeedGivesIt(String weapon, Mastery property) {
        assertThat(source.weapon(weapon).mastery()).isEqualTo(property);
    }

    @ParameterizedTest
    @ValueSource(strings = {"fighter", "barbarian"})
    void aClassWithAColumnForItHasLearnedAsManyKindsAsItsTableSays(String classSlug) {
        try (SeedTables tables = SeedTables.open()) {
            for (int level = 1; level <= 20; level++) {
                assertThat(Masteries.of(hero(classSlug, level, "Greataxe").build())).as("%s %d", classSlug, level)
                        .hasSize(tables.column(classSlug, level, "weaponMastery"));
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"paladin, Longsword", "ranger, Longsword", "rogue, Rapier"})
    void theOthersHaveLearnedTwoAtEveryLevel(String classSlug, String weapon) {
        for (int level = 1; level <= 20; level++) {
            assertThat(Masteries.of(hero(classSlug, level, weapon).build())).as("%s %d", classSlug, level).hasSize(2);
        }
    }

    /** The main weapon, the second one, and then the row of the class until the number is full. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "fighter|1|Greatsword|Javelin|Greatsword,Javelin,Longsword",
            "fighter|1|Longbow|Shortsword|Longbow,Shortsword,Greatsword",
            "fighter|16|Greataxe|Javelin|Greataxe,Javelin,Greatsword,Longsword,Longbow,Shortsword",
            "barbarian|1|Greataxe|Handaxe|Greataxe,Handaxe",
            "barbarian|4|Greatsword|Handaxe|Greatsword,Handaxe,Greataxe",
            "barbarian|1|Longbow||Greataxe,Handaxe",
            "paladin|1|Greatsword|Javelin|Greatsword,Javelin",
            "paladin|1|Longsword||Longsword,Javelin",
            "ranger|1|Longbow|Shortsword|Longbow,Shortsword",
            "rogue|1|Rapier|Shortbow|Rapier,Shortbow",
            "rogue|1|Shortsword||Shortsword,Rapier",
    })
    void theStandardHeroLearnsWhatItCarriesFirst(String classSlug, int level, String weapon, String second, String kinds) {
        BuildSpec.Builder spec = hero(classSlug, level, weapon);
        if (second != null) {
            spec.secondWeapon(new SecondWeapon(source.weapon(second), false));
        }

        assertThat(Masteries.of(spec.build())).containsExactlyInAnyOrderElementsOf(Arrays.asList(kinds.split(",")));
    }

    private static Stream<MartialCatalog> catalogs(HeroHabits habits, int level) {
        MartialCatalog catalog = MartialCatalog.load(source, MonsterCatalog.load(source), level);
        for (ReferenceBuilds.Build build : ReferenceBuilds.ALL) {
            catalog = catalog.with(build.genome().classSlug(),
                    ClassKit.load(source, build.genome().classSlug().code(), level, habits));
        }
        return Stream.of(catalog);
    }

    /** What the reference build of a class has on its attacks under the new rules: its main weapon's, then the second's. */
    private static List<Mastery> ofNewRules(String build) {
        return switch (build) {
            case "fighter" -> List.of(Mastery.GRAZE, Mastery.SLOW);
            case "barbarian" -> List.of(Mastery.CLEAVE, Mastery.VEX);
            case "rogue" -> List.of(Mastery.VEX, Mastery.VEX);
            case "ranger" -> List.of(Mastery.SLOW, Mastery.VEX);
            case "paladin" -> List.of(Mastery.SAP, Mastery.SLOW);
            default -> List.of();
        };
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 5, 11, 17})
    void underTheRulesInForceNoHeroHasAPropertyOnAnyAttack(int level) {
        MartialCatalog catalog = catalogs(HeroHabits.RULES_25, level).findFirst().orElseThrow();

        for (ReferenceBuilds.Build build : ReferenceBuilds.ALL) {
            assertThat(properties(Genomes.build(build.genome(), catalog, "hero"))).as(build.name())
                    .isNotEmpty()
                    .containsOnlyNulls();
        }
    }

    @ParameterizedTest
    @ValueSource(ints = {1, 5, 11, 17})
    void underTheNewRulesTheClassesWithWeaponMasteryHaveItOnEveryAttackAndNoOtherClassDoes(int level) {
        MartialCatalog catalog = catalogs(HeroHabits.RULES_26, level).findFirst().orElseThrow();

        for (ReferenceBuilds.Build build : ReferenceBuilds.ALL) {
            List<Mastery> expected = ofNewRules(build.name());
            List<Mastery> carried = properties(Genomes.build(build.genome(), catalog, "hero"));
            if (expected.isEmpty()) {
                assertThat(carried).as(build.name()).isNotEmpty().containsOnlyNulls();
            } else {
                assertThat(carried).as(build.name()).isEqualTo(expected);
            }
        }
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Greatsword|GRAZE|",
            "Javelin||SLOW",
    })
    void weaponsThatABuildNamesAreTheWholeListUnderEitherHabits(String named, Mastery main, Mastery second) {
        for (HeroHabits habits : List.of(HeroHabits.RULES_25, HeroHabits.RULES_26)) {
            BuildSpec spec = hero("fighter", 5, "Greatsword")
                    .secondWeapon(new SecondWeapon(source.weapon("Javelin"), true))
                    .habits(habits)
                    .masteries(source, List.of(named))
                    .build();

            assertThat(CharacterCompiler.weaponAttacks(spec)).extracting(attack -> attack.wielding().mastery())
                    .containsExactly(main, second);
        }
    }

    @ParameterizedTest
    @CsvSource({"barbarian, Longbow", "rogue, Greataxe"})
    void aNamedWeaponThatTheClassCannotMasterGivesNothing(String classSlug, String weapon) {
        AttackProfile attack = CharacterCompiler.weaponAttack(hero(classSlug, 5, weapon).masteries(source, List.of(weapon)).build());

        assertThat(attack.wielding().mastery()).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "Longsword,Vorpal Stick|weapon not found: Vorpal Stick",
            "Longsword,|named null, which is no weapon",
            "Longsword,Javelin,Longsword|named twice: Longsword",
    })
    void aNameThatIsNoKindOfItsOwnIsRefused(String named, String message) {
        BuildSpec.Builder spec = hero("fighter", 5, "Longsword");
        List<String> names = Arrays.asList(named.split(",", -1)).stream().map(name -> name.isEmpty() ? null : name).toList();

        assertThatThrownBy(() -> spec.masteries(source, names))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(message);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "fighter|3|Greataxe,Greatsword,Javelin,Longsword|a fighter of level 3 has 3 weapon masteries, 4 named",
            "barbarian|1|Greataxe,Handaxe,Longsword|a barbarian of level 1 has 2 weapon masteries, 3 named",
            "rogue|20|Rapier,Shortbow,Shortsword|a rogue of level 20 has 2 weapon masteries, 3 named",
            "wizard|5|Dagger|a wizard of level 5 has 0 weapon masteries, 1 named",
            "monk|5|Shortsword|a monk of level 5 has 0 weapon masteries, 1 named",
    })
    void moreKindsThanTheClassHasLearnedAtItsLevelAreRefused(String classSlug, int level, String named, String message) {
        BuildSpec.Builder spec = hero(classSlug, level, "Dagger").masteries(source, List.of(named.split(",")));

        assertThatThrownBy(spec::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
            "fighter|3|Greataxe,Greatsword,Javelin",
            "fighter|4|Greataxe,Greatsword,Javelin,Longsword",
            "barbarian|4|Greataxe,Handaxe,Longsword",
    })
    void asManyKindsAsItHasLearnedAreTaken(String classSlug, int level, String named) {
        BuildSpec spec = hero(classSlug, level, "Greataxe").masteries(source, List.of(named.split(","))).build();

        assertThat(Masteries.of(spec)).containsExactlyInAnyOrder(named.split(","));
    }

    @Test
    void namingNoListLeavesTheStandardKinds() {
        BuildSpec spec = hero("rogue", 5, "Rapier").habits(HeroHabits.RULES_26).masteries(source, null).build();

        assertThat(Masteries.of(spec)).containsExactlyInAnyOrder("Rapier", "Shortbow");
    }

    @ParameterizedTest
    @CsvSource({"8, false", "9, true", "20, true"})
    void fromTheLevelOfTacticalMasterAPropertyMayBeExchanged(int level, boolean may) {
        AttackProfile attack = CharacterCompiler.weaponAttack(hero("fighter", level, "Greatsword").build());

        assertThat(attack.wielding().anyOf()).isEqualTo(may ? TACTICAL : Set.of());
    }

    @Test
    void aWeaponWhosePropertyIsNotLearnedHasNothingToExchange() {
        AttackProfile attack = CharacterCompiler.weaponAttack(
                hero("fighter", 9, "Greatsword").masteries(source, List.of("Longsword")).build());

        assertThat(attack.wielding().anyOf()).isEmpty();
    }

    @Test
    void aMonsterHasNoProperty() {
        assertThat(MonsterCatalog.load(source).all().stream()
                .flatMap(template -> MonsterCompiler.spawn(template, new MonsterCompiler.Placement("m", Side.ENEMY, new Cell(0, 0)))
                        .spec().attacks().stream())
                .map(AttackProfile::wielding))
                .isNotEmpty()
                .containsOnlyNulls();
    }
}
