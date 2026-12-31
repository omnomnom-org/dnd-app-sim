package org.omnomnom.dnd.sim.domain.opt.genome;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.HeroChoices;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;

/** The builds a hero somebody put together is filled in from, at every level from 1 to 20. */
class HeroKitsTest {

    /** The rows as they were measured: class, role, assignment, weapon, shield or two hands, style. */
    private static final List<String> ROWS = List.of(
            "fighter tank 021534 Longsword shield defense",
            "fighter sustained-dps 021534 Greatsword two great-weapon",
            "barbarian tank 021534 Longsword shield -",
            "barbarian sustained-dps 021534 Greataxe two -",
            "rogue sustained-dps 501324 Shortbow two -",
            "rogue burst 501324 Rapier one -",
            "ranger tank 301425 Rapier shield defense",
            "ranger sustained-dps 301425 Longbow two archery",
            "paladin tank 041532 Longsword shield defense",
            "paladin burst 041532 Greatsword two defense",
            "paladin buffer 041532 Longsword shield defense",
            "monk burst 302415 Shortsword one -",
            "monk controller 302415 Shortsword one -",
            "wizard burst 521034 Shortsword one -",
            "wizard controller 521034 Shortsword one -",
            "cleric healer 231504 Shortsword one -",
            "bard healer 512430 Shortsword one -",
            "bard controller 512430 Shortsword one -",
            "bard buffer 512430 Shortsword one -",
            "sorcerer burst 512430 Shortsword one -",
            "sorcerer controller 512430 Shortsword one -",
            "warlock sustained-dps 521430 Shortsword one -",
            "warlock controller 521430 Shortsword one -",
            "druid healer 521304 Shortsword one -");

    private static SqliteContentSource source;
    private static MonsterCatalog monsters;
    private static final Map<Integer, MartialCatalog> CATALOGS = new ConcurrentHashMap<>();

    @BeforeAll
    static void open() {
        source = SqliteContentSource.open();
        monsters = MonsterCatalog.load(source);
    }

    @AfterAll
    static void close() {
        CATALOGS.clear();
        source.close();
    }

    private static MartialCatalog catalog(int level) {
        return CATALOGS.computeIfAbsent(level, l -> MartialCatalog.load(source, monsters, l));
    }

    static Stream<Integer> levels() {
        return IntStream.rangeClosed(1, 20).boxed();
    }

    private static String describe(Role role, Genome g) {
        StringBuilder assignment = new StringBuilder();
        g.abilityAssignment().forEach(assignment::append);
        String hands = g.twoHanded() ? "two" : "one";
        return String.join(" ", g.classSlug().code(), role.code(), assignment, g.weaponName(), g.shield() ? "shield" : hands,
                g.fightingStyle() == null ? "-" : g.fightingStyle().code());
    }

    @Test
    void theRoleRowsAreTheMeasuredOnes() {
        Stream<String> rows = BuildClass.ALL_CLASSES.stream().flatMap(c -> HeroKits.roles(c).stream()
                .map(role -> describe(role, HeroKits.forRole(c, role).orElseThrow())));
        assertThat(rows).containsExactlyInAnyOrderElementsOf(ROWS);
    }

    @Test
    void everyClassOffersTheRoleItsReferenceBuildTakesAndAssignsEveryScoreOnce() {
        assertThat(ReferenceBuilds.ALL).isNotEmpty().hasSize(BuildClass.ALL_CLASSES.size()).allSatisfy(build -> {
            BuildClass c = build.genome().classSlug();
            assertThat(HeroKits.roles(c)).contains(build.role());
            assertThat(Stream.concat(Stream.of(HeroKits.standard(c)), HeroKits.roles(c).stream()
                    .map(role -> HeroKits.forRole(c, role).orElseThrow())).toList())
                    .isNotEmpty()
                    .allSatisfy(row -> assertThat(row.abilityAssignment()).containsExactlyInAnyOrder(0, 1, 2, 3, 4, 5));
        });
    }

    @Test
    void aPairThatIsNotInTheTableHasNoBuild() {
        assertThat(HeroKits.forRole(BuildClass.BARBARIAN, Role.HEALER)).isEmpty();
        assertThat(HeroKits.forRole(BuildClass.CLERIC, Role.BUFFER)).isEmpty();
        assertThat(HeroKits.roles(BuildClass.PALADIN)).containsExactly(Role.TANK, Role.BURST, Role.BUFFER);
    }

    /**
     * A row is what the hero is given, so repair must leave it alone but for the armor it adds. From level 7 a Champion
     * has both styles and is recorded with Defense; a paladin and a ranger have no style at level 1.
     */
    @ParameterizedTest
    @MethodSource("levels")
    void everyRowSurvivesRepairUnchangedButForItsArmor(int level) {
        MartialCatalog catalog = catalog(level);
        for (BuildClass c : BuildClass.ALL_CLASSES) {
            for (Role role : HeroKits.roles(c)) {
                Genome row = HeroKits.forRole(c, role).orElseThrow();
                Genome repaired = Genomes.repair(row, catalog);
                FightingStyle style = row.fightingStyle();
                if (c == BuildClass.FIGHTER && role == Role.SUSTAINED_DPS && level >= 7) {
                    style = FightingStyle.DEFENSE;
                }
                if (!c.isCaster() && !catalog.kitFor(c).hasFightingStyle()) {
                    style = null;
                }
                assertThat(repaired).as("%s %s at level %s", c.code(), role.code(), level)
                        .isEqualTo(new Genome(c, row.abilityAssignment(), row.weaponName(), repaired.armorName(), row.shield(),
                                row.twoHanded(), style));
            }
        }
    }

    @Test
    void aKitWithASheetGivesThoseScoresAndNoOthersAndLeavesTheSharedKitAlone() {
        ClassKit shared = catalog(20).kitFor(BuildClass.BARBARIAN);
        AbilityScores sheet = AbilityScores.of(12, 13, 14, 9, 8, 7);
        AbilityScores base = Genomes.abilitiesFrom(HeroKits.standard(BuildClass.BARBARIAN).abilityAssignment());
        ClassKit own = shared.with(new HeroChoices(sheet));
        assertThat(own.scores(base)).isEqualTo(sheet);
        assertThat(shared.scores(base).str()).isEqualTo(24);

        MartialCatalog mine = catalog(20).with(BuildClass.BARBARIAN, own);
        Combatant hero = Genomes.build(HeroKits.standard(BuildClass.BARBARIAN), mine, "hero");
        assertThat(hero.abilities()).isEqualTo(sheet);
        assertThat(catalog(20).kitFor(BuildClass.BARBARIAN)).isSameAs(shared);
        assertThat(mine.kitFor(BuildClass.FIGHTER)).isSameAs(catalog(20).kitFor(BuildClass.FIGHTER));
    }

    @Test
    void theArmorRuleReadsTheSheet() {
        ClassKit shared = catalog(5).kitFor(BuildClass.FIGHTER);
        AbilityScores base = Genomes.abilitiesFrom(HeroKits.standard(BuildClass.FIGHTER).abilityAssignment());
        ClassKit weak = shared.with(new HeroChoices(AbilityScores.of(10, 14, 13, 12, 11, 8)));
        assertThat(shared.armorFor(base).name()).isEqualTo("Splint Armor");
        assertThat(weak.armorFor(base).name()).isEqualTo("Scale Mail");
    }
}
