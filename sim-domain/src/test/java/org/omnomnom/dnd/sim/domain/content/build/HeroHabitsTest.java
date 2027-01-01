package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/** Which habits a hero is built with. */
class HeroHabitsTest {

    private static final List<String> CLASSES = List.of("barbarian", "bard", "cleric", "druid", "fighter", "monk",
            "paladin", "ranger", "rogue", "sorcerer", "warlock", "wizard");

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    /** Whether it picks slots by need, and whether it reckons a mark by its weapon. */
    private static List<Boolean> ways(Combatant hero) {
        return List.of(hero.picksSlotsByNeed(), hero.marksByWeapons());
    }

    @Test
    void theKitEverybodyGetsHasAllOfTheNewHabits() {
        for (String classSlug : CLASSES) {
            for (int level = 1; level <= 20; level++) {
                assertThat(ClassKit.load(source, classSlug, level).habits()).as("%s %d", classSlug, level)
                        .isEqualTo(HeroHabits.RULES_26);
            }
        }
    }

    @Test
    void theHabitsAKitWasLoadedWithStayWithTheHeroAPersonPutsTogether() {
        ClassKit kit = ClassKit.load(source, "cleric", 5, HeroHabits.RULES_26);

        assertThat(kit.with(new HeroChoices(null)).habits()).isEqualTo(HeroHabits.RULES_26);
    }

    /** A cleric of level 5 with the spells that count slots, built with these habits. */
    private static Combatant cleric(HeroHabits habits) {
        return ClassKit.load(source, "cleric", 5, habits)
                .with(new HeroChoices(null, new SpellPicks(null, List.of("healing-word", "bless", "hold-person"), null)))
                .caster("c", "Cleric", Side.PARTY, new Cell(0, 0), AbilityScores.allTens());
    }

    /** What the cleric's spells give: the word's dice and whom Bless covers from level 3, whom Hold Person adds from 4. */
    private static List<Object> fromHigherSlots(Combatant cleric) {
        Map<String, SpellKind> kinds = cleric.spells().stream().collect(Collectors.toMap(Spell::id, Spell::kind));
        SpellKind.Heal word = (SpellKind.Heal) kinds.get("healing-word");
        SpellKind.Buff bless = (SpellKind.Buff) kinds.get("bless");
        SpellKind.FurtherTargets held = ((SpellKind.Control) kinds.get("hold-person")).targets();
        return List.of(word.dice().at(3, 5), bless.targetsAt(3), held == null ? 0 : held.at(4));
    }

    @Test
    void theSpellsOfAHeroWithTheNewHabitsGetMoreFromAHigherSlot() {
        Combatant cleric = cleric(HeroHabits.RULES_26);

        assertThat(fromHigherSlots(cleric)).containsExactly(Dice.of(6, 4), 5, 2);
        assertThat(ways(cleric)).containsExactly(true, false);
    }

    @Test
    void theSpellsOfAHeroOfTheOldRulesDoNot() {
        Combatant cleric = cleric(HeroHabits.RULES_25);

        assertThat(fromHigherSlots(cleric)).containsExactly(Dice.of(2, 4), 3, 0);
        assertThat(ways(cleric)).containsExactly(false, false);
    }

    /** A ranger of level 5 with a longbow. */
    private static Combatant ranger(HeroHabits habits) {
        return ClassKit.load(source, "ranger", 5, habits).martial("r", "Ranger", Side.PARTY, new Cell(0, 0),
                AbilityScores.allTens(), new Loadout(source.weapon("Longbow"), false, null, false, null));
    }

    /** The seed: four slots of level 1 and two of level 2 at level 5, the paladin's table. */
    @Test
    void aRangerWithItsSlotsHasThemAndReckonsAMarkByItsWeapon() {
        Combatant ranger = ranger(new HeroHabits(false, true, false, false, false, false, false, false));

        assertThat(List.of(ranger.slotCount(1), ranger.slotCount(2), ranger.slotCount(3))).containsExactly(4, 2, 0);
        assertThat(ways(ranger)).containsExactly(false, true);
    }

    @Test
    void theRangerEverybodyGetsHasItsSlots() {
        Combatant ranger = ranger(HeroHabits.STANDARD);

        assertThat(List.of(ranger.slotCount(1), ranger.slotCount(2), ranger.slotCount(3))).containsExactly(4, 2, 0);
        assertThat(ways(ranger)).containsExactly(true, true);
    }

    @Test
    void theRangerOfTheOldRulesHasNoSlots() {
        Combatant ranger = ranger(HeroHabits.RULES_25);

        assertThat(ranger.slotCount(1)).isZero();
        assertThat(ways(ranger)).containsExactly(false, false);
    }

    private static final HeroHabits LAND = new HeroHabits(false, false, false, true, false, false, false, false);
    /** The Circle Spells of the Arid land that the simulator plays. */
    private static final List<String> ARID = List.of("fire-bolt", "burning-hands", "fireball", "blight");

    /** Those of them in the cantrips and spells a druid of the level is built with. */
    private static List<String> aridOf(int level, HeroHabits habits, SpellPicks picks) {
        ClassKit kit = ClassKit.load(source, "druid", level, habits);
        Combatant druid = (picks == null ? kit : kit.with(new HeroChoices(null, picks)))
                .caster("d", "Druid", Side.PARTY, new Cell(0, 0), AbilityScores.allTens());
        return Stream.concat(druid.cantrips().stream(), druid.spells().stream()).map(Spell::id).filter(ARID::contains).toList();
    }

    /** The seed's table: Burning Hands and Fire Bolt from level 3, Fireball from 5, Blight from 7. */
    @ParameterizedTest
    @CsvSource({"2, ''", "3, fire-bolt burning-hands", "5, fire-bolt burning-hands fireball",
            "7, fire-bolt burning-hands fireball blight"})
    void aDruidWithItsCircleSpellsHasThoseOfTheAridLandFromTheirLevels(int level, String spells) {
        assertThat(aridOf(level, LAND, null)).isEqualTo(spells.isEmpty() ? List.of() : List.of(spells.split(" ")));
    }

    @Test
    void theDruidEverybodyGetsHasThemAll() {
        assertThat(aridOf(9, HeroHabits.STANDARD, null)).containsExactlyElementsOf(ARID);
        assertThat(ClassKit.load(source, "druid", 9).alwaysPrepared()).containsAll(ARID);
    }

    @Test
    void theDruidOfTheOldRulesHasNoneOfThem() {
        assertThat(aridOf(9, HeroHabits.RULES_25, null)).isEmpty();
        assertThat(ClassKit.load(source, "druid", 9, HeroHabits.RULES_25).alwaysPrepared()).isEmpty();
    }

    @Test
    void theyAreAlwaysPreparedWhateverAPersonChooses() {
        SpellPicks picks = new SpellPicks(List.of("produce-flame"), List.of("cure-wounds"), null);

        assertThat(aridOf(7, LAND, picks)).containsExactlyElementsOf(ARID);
        assertThat(ClassKit.load(source, "druid", 7, LAND).alwaysPrepared()).containsAll(ARID);
    }

    @Test
    void theOldRulesAreNoneOfTheHabitsAndTheNewRulesAllOfThem() {
        assertThat(HeroHabits.RULES_25).isEqualTo(new HeroHabits(false, false, false, false, false, false, false, false));
        assertThat(HeroHabits.RULES_26).isEqualTo(new HeroHabits(true, true, true, true, true, true, true, true));
    }
}
