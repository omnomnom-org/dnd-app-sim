package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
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

    @Test
    void theKitEverybodyGetsHasNoneOfTheNewHabits() {
        for (String classSlug : CLASSES) {
            for (int level = 1; level <= 20; level++) {
                assertThat(ClassKit.load(source, classSlug, level).habits()).as("%s %d", classSlug, level)
                        .isEqualTo(HeroHabits.RULES_25);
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
        assertThat(cleric.castingWays().slotsByNeed()).isTrue();
    }

    @Test
    void theSpellsOfTheHeroEverybodyGetsDoNot() {
        Combatant cleric = cleric(HeroHabits.RULES_25);

        assertThat(fromHigherSlots(cleric)).containsExactly(Dice.of(2, 4), 3, 0);
        assertThat(cleric.castingWays()).isSameAs(CastingWays.NONE);
    }

    @Test
    void theOldRulesAreNoneOfTheHabitsAndTheNewRulesAllOfThem() {
        assertThat(HeroHabits.RULES_25).isEqualTo(new HeroHabits(false, false, false, false));
        assertThat(HeroHabits.RULES_26).isEqualTo(new HeroHabits(true, true, true, true));
    }
}
