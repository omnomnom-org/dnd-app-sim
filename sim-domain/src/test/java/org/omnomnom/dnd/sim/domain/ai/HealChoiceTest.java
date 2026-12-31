package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** Which heal the policy casts when a hero has several: the one that really heals the most, of those it has a slot for. */
class HealChoiceTest {

    private static final Grid FIELD = Grid.open(40, 20);
    private static final Cell CLERIC = new Cell(10, 10);
    private static final int MAX = 100;

    private static CombatantSpec.Builder hero(String id, Cell at) {
        return CombatantSpec.builder(id, id, Side.PARTY, 17, AbilityScores.allTens(), 15, MAX).position(at);
    }

    private static Combatant friend(String id, Cell at, int missing) {
        Combatant friend = new Combatant(hero(id, at).build());
        friend.takeDamage(missing);
        return friend;
    }

    /** As many friends beside the cleric, each missing the same. */
    private static List<Combatant> friends(int count, int missing) {
        return IntStream.range(0, count).mapToObj(i -> friend("f" + i, new Cell(11, 9 + i), missing)).toList();
    }

    private static Combatant cleric(List<Integer> slots, List<Spell> spells) {
        return new Combatant(hero("cleric", CLERIC)
                .spellcasting(new SpellcastingSpec(Ability.WIS,
                        slots.stream().map(level -> new SpellcastingSpec.Slot(level, 1)).toList(), List.of(), spells, false))
                .build());
    }

    private static Combatant foe(Cell at, int damage) {
        return new Combatant(CombatantSpec.builder("foe", "foe", Side.ENEMY, 5, AbilityScores.allTens(), 15, 1000).position(at)
                .attacks(List.of(SureBlow.usual(15, "Axe", AttackKind.MELEE, damage, DamageType.SLASHING).build()))
                .build());
    }

    /** The spells the cleric cast on its first turn. */
    private static List<String> casts(Combatant cleric, List<Combatant> friends, Combatant foe) {
        List<Combatant> all = new ArrayList<>(List.of(cleric));
        all.addAll(friends);
        all.add(foe);
        EventLog log = new EventLog();
        Encounter.builder(FIELD, all, new LabeledRandom(5))
                .policyFor(c -> c == cleric ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build().runRound();
        return log.of(CombatEvent.SpellCast.class).stream().map(CombatEvent.SpellCast::spell).toList();
    }

    private static Combatant farFoe() {
        return foe(new Cell(38, 10), 5);
    }

    /** 70 for one against 22 for each of those it reaches. */
    @ParameterizedTest
    @CsvSource({"3, Heal", "4, Mass Cure Wounds"})
    void theHealThatHealsTheMostInAll(int hurt, String spell) {
        Combatant cleric = cleric(List.of(1, 5, 6),
                List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.MASS_CURE_WOUNDS, SpellCatalog.HEAL));
        assertThat(casts(cleric, friends(hurt, 80), farFoe())).containsExactly(spell);
    }

    /** A dying friend gets the word. For that one alone both words restore the same, and the lower slot is taken. */
    @ParameterizedTest
    @CsvSource({"0, Healing Word", "1, Mass Healing Word"})
    void aWordForTheDying(int alsoHurt, String spell) {
        Combatant cleric = cleric(List.of(1, 3), List.of(SpellCatalog.HEALING_WORD, SpellCatalog.MASS_HEALING_WORD));
        List<Combatant> friends = new ArrayList<>(friends(alsoHurt, 30));
        friends.add(friend("down", new Cell(9, 10), MAX));
        assertThat(casts(cleric, friends, farFoe())).containsExactly(spell);
    }

    /** What is divided counts by what it really gives to each. */
    @ParameterizedTest
    @CsvSource({"1, Heal", "3, Mass Heal"})
    void whatIsDividedCountsByWhatEachGets(int hurt, String spell) {
        Combatant cleric = cleric(List.of(6, 9), List.of(SpellCatalog.HEAL, SpellCatalog.MASS_HEAL));
        assertThat(casts(cleric, friends(hurt, 65), farFoe())).containsExactly(spell);
    }

    /** 700 in all is less than the 750 that one of them misses, however many more there are who miss something. */
    @Test
    void whatIsDividedRestoresNoMoreThanThereIsOfIt() {
        Combatant cleric = cleric(List.of(9), List.of(SpellCatalog.MASS_HEAL, SpellCatalog.POWER_WORD_HEAL));
        List<Combatant> friends = Stream.of(9, 10, 11).map(row -> {
            Combatant friend = new Combatant(CombatantSpec.builder("f" + row, "f", Side.PARTY, 17, AbilityScores.allTens(), 15, 800)
                    .position(new Cell(11, row)).build());
            friend.takeDamage(row == 9 ? 750 : 100);
            return friend;
        }).toList();
        assertThat(casts(cleric, friends, farFoe())).containsExactly("Power Word Heal");
    }

    @ParameterizedTest
    @CsvSource({"1, Cure Wounds", "5, Mass Cure Wounds"})
    void aHealWithoutASlotForItIsNotTried(int slot, String spell) {
        Combatant cleric = cleric(List.of(slot), List.of(SpellCatalog.MASS_CURE_WOUNDS, SpellCatalog.CURE_WOUNDS));
        assertThat(casts(cleric, friends(2, 80), farFoe())).containsExactly(spell);
    }

    /**
     * The cleric itself is badly hurt and faces 40 a turn. A heal of one that gives it 22 buys no round; one that gives 22 to each
     * of three does.
     */
    @ParameterizedTest
    @CsvSource({"0, false", "2, true"})
    void itHealsItselfWhenWhatItHealsInAllBuysARound(int othersHurt, boolean heals) {
        Combatant cleric = cleric(List.of(5), List.of(SpellCatalog.MASS_CURE_WOUNDS));
        cleric.takeDamage(70);
        assertThat(casts(cleric, friends(othersHurt, 50), foe(new Cell(9, 10), 40)).contains("Mass Cure Wounds")).isEqualTo(heals);
    }
}
