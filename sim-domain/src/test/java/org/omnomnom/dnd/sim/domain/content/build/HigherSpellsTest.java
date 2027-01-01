package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/** The longer standard spell lists, which only a kit with the habit of them has. */
class HigherSpellsTest {

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static ClassKit kit(String classSlug, int level, HeroHabits habits) {
        return ClassKit.load(source, classSlug, level, habits);
    }

    /** What each class gets beyond today's lists, each spell with the class level it stands from. */
    static Stream<Arguments> newSpells() {
        return Stream.of(
                Arguments.of("wizard", Map.of("mind-spike", 3, "vitriolic-sphere", 7, "cone-of-cold", 9, "disintegrate", 11,
                        "sunburst", 15, "meteor-swarm", 17)),
                Arguments.of("sorcerer", Map.of("vitriolic-sphere", 7, "cone-of-cold", 9, "disintegrate", 11,
                        "fire-storm", 13, "sunburst", 15, "meteor-swarm", 17)),
                Arguments.of("cleric", Map.of("mass-healing-word", 5, "flame-strike", 9, "mass-cure-wounds", 9, "heal", 11,
                        "fire-storm", 13, "sunburst", 15, "mass-heal", 17)),
                Arguments.of("bard", Map.of("mass-healing-word", 5, "mass-cure-wounds", 9, "hold-monster", 9,
                        "befuddlement", 15, "power-word-heal", 17, "power-word-kill", 20)),
                Arguments.of("druid", Map.of("ice-storm", 7, "cone-of-cold", 9, "mass-cure-wounds", 9, "heal", 11,
                        "fire-storm", 13, "sunburst", 15)),
                Arguments.of("warlock", Map.of("hold-monster", 9, "circle-of-death", 11, "finger-of-death", 13,
                        "befuddlement", 15, "weird", 17)),
                Arguments.of("paladin", Map.of("flame-strike", 17)),
                Arguments.of("ranger", Map.of("cure-wounds", 1, "ensnaring-strike", 1)));
    }

    @ParameterizedTest
    @MethodSource("newSpells")
    void eachNewSpellStandsFromItsLevelAndNotOneBelowWithTheNewHabitsOnly(String classSlug, Map<String, Integer> from) {
        for (int level = 1; level <= 20; level++) {
            int at = level;
            Set<String> now = kit(classSlug, level, HeroHabits.RULES_26).classSpells();
            Set<String> today = kit(classSlug, level, HeroHabits.RULES_25).classSpells();

            assertThat(today).as("%s %d today", classSlug, level).isNotEmpty().doesNotContainAnyElementsOf(from.keySet());
            assertThat(now).as("%s %d", classSlug, level).containsAll(today);
            assertThat(now.stream().filter(from::containsKey)).as("%s %d", classSlug, level)
                    .containsExactlyInAnyOrderElementsOf(
                            from.keySet().stream().filter(spell -> from.get(spell) <= at).toList());
        }
    }

    @ParameterizedTest
    @CsvSource({
        "barbarian", "bard", "cleric", "druid", "fighter", "monk", "paladin", "ranger", "rogue", "sorcerer", "warlock", "wizard"
    })
    void noStandardListIsAboveWhatTheClassTableGives(String classSlug) {
        for (int level = 1; level <= 20; level++) {
            SpellRules rules = kit(classSlug, level, HeroHabits.RULES_26).spellRules();
            if (!rules.casts()) {
                continue;
            }
            SpellPicks lists = rules.standard();

            assertThat(lists.cantrips()).as("%s %d", classSlug, level)
                    .hasSizeLessThanOrEqualTo(rules.allowed().cantrips());
            assertThat(lists.prepared()).as("%s %d", classSlug, level).isNotEmpty()
                    .hasSizeLessThanOrEqualTo(rules.allowed().prepared())
                    .allSatisfy(id -> assertThat(rules.spell(id).orElseThrow().level()).as(id)
                            .isLessThanOrEqualTo(rules.highestSlot()));
        }
    }

    /** The differences: what a feature has always prepared and today's lists do not hold. */
    @ParameterizedTest
    @CsvSource({
        "cleric, 4, ''",
        "cleric, 5, mass-healing-word",
        "cleric, 8, mass-healing-word",
        "cleric, 9, mass-healing-word mass-cure-wounds",
        "paladin, 16, ''",
        "paladin, 17, flame-strike",
        "bard, 19, ''",
        "bard, 20, power-word-heal power-word-kill",
        "wizard, 20, ''",
        "sorcerer, 20, ''",
        "warlock, 20, ''"
    })
    void whatAFeatureAlwaysPreparesIsSaidToBeOnceItIsHeld(String classSlug, int level, String added) {
        Set<String> today = kit(classSlug, level, HeroHabits.RULES_25).alwaysPrepared();

        Set<String> more = kit(classSlug, level, HeroHabits.RULES_26).alwaysPrepared().stream()
                .filter(spell -> !today.contains(spell))
                .collect(Collectors.toSet());

        assertThat(more).containsExactlyInAnyOrder(added.isEmpty() ? new String[0] : added.split(" "));
    }

    private static Combatant caster(String classSlug, int level, HeroHabits habits) {
        return kit(classSlug, level, habits).caster("c", classSlug, Side.PARTY, new Cell(0, 0), AbilityScores.allTens());
    }

    /** The habit of keeping the word that kills goes with the word, and with the new habits only. */
    @ParameterizedTest
    @CsvSource({"bard, 20, true", "bard, 19, false", "sorcerer, 20, false"})
    void whoHasPowerWordKillKeepsItForOneItKills(String classSlug, int level, boolean keeps) {
        assertThat(caster(classSlug, level, HeroHabits.RULES_26).keepsTheKillingWord()).isEqualTo(keeps);
        assertThat(caster(classSlug, level, HeroHabits.RULES_25).keepsTheKillingWord()).isFalse();
    }

    @Test
    void aWizardWhoNamesPowerWordKillKeepsItToo() {
        Combatant wizard = kit("wizard", 17, HeroHabits.RULES_26)
                .with(new HeroChoices(null, new SpellPicks(null, List.of("power-word-kill", "fireball"), null)))
                .caster("w", "Wizard", Side.PARTY, new Cell(0, 0), AbilityScores.allTens());

        assertThat(wizard.keepsTheKillingWord()).isTrue();
    }

    @Test
    void aClericOfFiveHasOneMassHealingWord() {
        assertThat(caster("cleric", 5, HeroHabits.RULES_26).spells()).extracting(Spell::id)
                .containsOnlyOnce("mass-healing-word");
    }

    @Test
    void aWarlockOfSeventeenCastsFourArcanaOnceEachWithoutASlot() {
        List<String> arcana = List.of("circle-of-death", "finger-of-death", "befuddlement", "weird");

        Combatant warlock = caster("warlock", 17, HeroHabits.RULES_26);

        assertThat(warlock.spells()).extracting(Spell::id).containsAll(arcana);
        assertThat(arcana).extracting(warlock::resourceCount).containsExactly(1, 1, 1, 1);
        assertThat(IntStream.rangeClosed(6, 9).map(warlock::slotCount).sum()).isZero();
        assertThat(kit("warlock", 17, HeroHabits.RULES_26).casterPackage().freeCasts())
                .extracting(cast -> cast.spell().id() + " of " + cast.source())
                .containsExactlyElementsOf(arcana.stream().map(id -> id + " of " + SpellRules.MYSTIC_ARCANUM).toList());
        assertThat(kit("warlock", 17, HeroHabits.RULES_25).casterPackage().freeCasts()).isEmpty();
    }
}
