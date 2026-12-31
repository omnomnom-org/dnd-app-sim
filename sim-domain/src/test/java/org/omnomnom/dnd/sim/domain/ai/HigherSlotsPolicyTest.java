package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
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
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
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

/** The slot the policy casts from for a hero that picks its slots by need. */
class HigherSlotsPolicyTest {

    private static final Grid FIELD = Grid.open(40, 20);
    private static final Cell CASTER = new Cell(10, 10);
    private static final CastingWays BY_NEED = new CastingWays(true, false, null);
    private static final Spell HEALING_WORD = SpellCatalog.fromHigherSlots(SpellCatalog.HEALING_WORD);
    private static final Spell HOLD_PERSON = SpellCatalog.fromHigherSlots(SpellCatalog.HOLD_PERSON);

    private static Combatant caster(List<Integer> slots, CastingWays ways, Spell spell) {
        return new Combatant(CombatantSpec.builder("cleric", "cleric", Side.PARTY, 9, AbilityScores.allTens(), 15, 100)
                .position(CASTER)
                .spellcasting(new SpellcastingSpec(Ability.WIS,
                        slots.stream().map(level -> new SpellcastingSpec.Slot(level, 1)).toList(), List.of(), List.of(spell), false,
                        ways))
                .build());
    }

    private static Combatant friend(int maxHp, int missing) {
        Combatant friend = new Combatant(CombatantSpec.builder("friend", "friend", Side.PARTY, 9, AbilityScores.allTens(), 15, maxHp)
                .position(new Cell(11, 10))
                .build());
        friend.takeDamage(missing);
        return friend;
    }

    private static CombatantSpec.Builder foe(String id, Cell at) {
        return CombatantSpec.builder(id, id, Side.ENEMY, 5, AbilityScores.allTens(), 15, 1000).position(at)
                .creatureType("humanoid")
                .saveBonuses(Map.of(Ability.WIS, -30)) // every one it is sent to is held, so the targets are those
                .attacks(List.of(SureBlow.usual(15, "Axe", AttackKind.MELEE, 20, DamageType.SLASHING).build()));
    }

    /** The casts of the caster's first turn. */
    private static List<CombatEvent.SpellCast> firstTurn(Combatant caster, List<Combatant> others) {
        List<Combatant> all = new ArrayList<>(List.of(caster));
        all.addAll(others);
        EventLog log = new EventLog();
        Encounter.builder(FIELD, all, new LabeledRandom(5))
                .policyFor(c -> c == caster ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build().runRound();
        return log.of(CombatEvent.SpellCast.class);
    }

    private static List<Integer> healsFrom(CastingWays ways, int maxHp, int missing) {
        Combatant cleric = caster(List.of(1, 2, 3, 4), ways, HEALING_WORD);
        List<Combatant> others = List.of(friend(maxHp, missing), new Combatant(foe("far", new Cell(38, 10)).build()));
        return firstTurn(cleric, others).stream().map(CombatEvent.SpellCast::slotLevel).toList();
    }

    /**
     * Healing Word of a hero without a modifier restores 5 a slot level on average. The lowest slot that gives all that is
     * missing; where none does, the highest there is.
     */
    @ParameterizedTest
    @CsvSource({"16, 10, 2", "18, 11, 3", "30, 20, 4", "60, 40, 4"})
    void theSlotIsTheOneThePatientNeeds(int maxHp, int missing, int slot) {
        assertThat(healsFrom(BY_NEED, maxHp, missing)).containsExactly(slot);
    }

    /** A friend at 0 misses all they have: of 9 a slot of level 2 gives that back, and of 60 none does. */
    @ParameterizedTest
    @CsvSource({"9, 2", "16, 4", "60, 4"})
    void aFriendWhoIsDownGetsTheSlotByTheSameRule(int maxHp, int slot) {
        assertThat(healsFrom(BY_NEED, maxHp, maxHp)).containsExactly(slot);
    }

    /** Today's Healing Word restores as much from every slot, so none above the lowest is spent on it. */
    @Test
    void aHealThatGetsNothingFromAHigherSlotIsCastFromTheLowest() {
        Combatant cleric = caster(List.of(1, 2, 3, 4), BY_NEED, SpellCatalog.HEALING_WORD);
        List<Combatant> others = List.of(friend(60, 40), new Combatant(foe("far", new Cell(38, 10)).build()));
        assertThat(firstTurn(cleric, others)).extracting(CombatEvent.SpellCast::slotLevel).containsExactly(1);
    }

    @Test
    void aHeroOfTheOrdinaryWaysAlwaysTakesTheLowestSlot() {
        assertThat(healsFrom(CastingWays.NONE, 16, 10)).containsExactly(1);
    }

    /** From a slot of level 4 it goes to two more than the one; the row of today to that one alone. */
    @ParameterizedTest
    @CsvSource({"true, 3", "false, 1"})
    void holdPersonFromAHigherSlotTakesMore(boolean higher, int targets) {
        Combatant cleric = caster(List.of(4), CastingWays.NONE, higher ? HOLD_PERSON : SpellCatalog.HOLD_PERSON);
        List<Combatant> foes = List.of(new Combatant(foe("one", new Cell(13, 10)).build()),
                new Combatant(foe("two", new Cell(13, 11)).build()), new Combatant(foe("three", new Cell(13, 9)).build()));
        assertThat(firstTurn(cleric, foes)).extracting(CombatEvent.SpellCast::targets).containsExactly(targets);
    }

    /** With no slot of level 1 left, Bless is cast from level 2 and goes to four: three fighters and the caster. */
    @ParameterizedTest
    @CsvSource({"true, 4", "false, 3"})
    void blessFromAHigherSlotIsGivenToOneMore(boolean higher, int targets) {
        Combatant cleric = caster(List.of(2), CastingWays.NONE, higher ? SpellCatalog.fromHigherSlots(SpellCatalog.BLESS) : SpellCatalog.BLESS);
        List<Combatant> others = List.of(fighter("one", new Cell(11, 10)), fighter("two", new Cell(11, 11)),
                fighter("three", new Cell(11, 9)), new Combatant(foe("far", new Cell(38, 10)).build()));
        assertThat(firstTurn(cleric, others)).extracting(CombatEvent.SpellCast::targets).containsExactly(targets);
    }

    /**
     * The caster's mace does 140 and a fighter's sword 40. Bless on three of the four is worth less than the turn the mace
     * would have, and on all four it is worth more: from a level 2 slot it is cast only by one that counts the fourth.
     */
    @Test
    void theFourthOfABlessCountsInWhatItIsWorth() {
        Combatant cleric = new Combatant(CombatantSpec.builder("cleric", "cleric", Side.PARTY, 9, AbilityScores.allTens(), 15, 100)
                .position(CASTER)
                .attacks(List.of(SureBlow.usual(15, "Mace", AttackKind.MELEE, 140, DamageType.BLUDGEONING).build()))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(2, 1)), List.of(), List.of(
                        SpellCatalog.fromHigherSlots(SpellCatalog.BLESS)), false))
                .build());
        List<Combatant> others = List.of(fighter("one", new Cell(11, 10)), fighter("two", new Cell(11, 11)),
                fighter("three", new Cell(11, 9)), new Combatant(foe("near", new Cell(9, 10)).build()));
        assertThat(firstTurn(cleric, others)).extracting(CombatEvent.SpellCast::targets).containsExactly(4);
    }

    private static Combatant fighter(String id, Cell at) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 9, AbilityScores.allTens(), 15, 100)
                .position(at)
                .attacks(List.of(SureBlow.usual(15, "Sword", AttackKind.MELEE, 40, DamageType.SLASHING).build()))
                .build());
    }
}
