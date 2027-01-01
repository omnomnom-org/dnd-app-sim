package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.HalfSaves;

/**
 * When the policy speaks a word of power, which goes by the Hit Points the creature has now, and whom it holds with a spell that goes to
 * more creatures from a higher slot.
 */
class WordsAndHoldsChoiceTest {

    private static final Grid FIELD = Grid.open(40, 20);
    private static final int STURDY = 1000;
    private static final Cell CASTER = new Cell(2, 10);
    private static final Cell AHEAD = new Cell(16, 10);
    private static final String MAGE = "mage";
    private static final String FLAT = "flat";

    /** A spell of the fifth level with a fixed damage, half of it on a save: the policy takes three quarters of it for its worth. */
    private static Spell flat(int damage) {
        return new Spell(FLAT, FLAT, 5, Spell.CastingTime.ACTION, 150, false, SpellKind.SaveDamage.of(Ability.DEX,
                (slot, level) -> Dice.of(0, 1, damage), DamageType.FORCE, SpellKind.OnSuccess.HALF));
    }

    private static CombatantSpec.Builder foe(String id, Cell at, int hp) {
        return CombatantSpec.builder(id, id, Side.ENEMY, 5, AbilityScores.allTens(), 15, hp).position(at)
                .saveBonuses(Map.of(Ability.WIS, -60));
    }

    /** A foe whose turns are worth something to take from it. */
    private static CombatantSpec.Builder brute(String id, Cell at, int hp) {
        return foe(id, at, hp).attacks(List.of(SureBlow.usual(15, "Axe", AttackKind.MELEE, 80, DamageType.SLASHING).build()));
    }

    /** What the mage did with its one slot on its first turn, and to whom. */
    private record Turn(String spell, List<Combatant> foes) {}

    private static Combatant mage(int slot, List<Spell> spells) {
        return new Combatant(CombatantSpec.builder(MAGE, MAGE, Side.PARTY, 17, AbilityScores.allTens(), 15, STURDY)
                .position(CASTER)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(slot, 1)), List.of(), spells, false))
                .build());
    }

    /** The same mage with one slot of the ninth level, which keeps the word that kills if {@code keeps}. */
    private static Combatant keeper(boolean keeps, List<Spell> spells) {
        return keeper(keeps, List.of(), spells);
    }

    private static Combatant keeper(boolean keeps, List<Spell> cantrips, List<Spell> spells) {
        return new Combatant(CombatantSpec.builder(MAGE, MAGE, Side.PARTY, 17, AbilityScores.allTens(), 15, STURDY)
                .position(CASTER)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(9, 1)), cantrips, spells, false,
                        new CastingWays(false, false, null, keeps)))
                .build());
    }

    private static Turn casts(int slot, List<Spell> spells, CombatantSpec.Builder... others) {
        return casts(mage(slot, spells), others);
    }

    private static Turn casts(Combatant mage, CombatantSpec.Builder... others) {
        List<Combatant> foes = Arrays.stream(others).map(spec -> new Combatant(spec.build())).toList();
        List<Combatant> all = new ArrayList<>(List.of(mage));
        all.addAll(foes);
        EventLog log = new EventLog();
        Encounter.builder(FIELD, all, new LabeledRandom(5))
                .policyFor(c -> c == mage ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).sink(log).build().runRound();
        return new Turn(log.of(CombatEvent.SpellCast.class).stream().findFirst().map(CombatEvent.SpellCast::spell).orElse("nothing"),
                foes);
    }

    private static List<String> downIn(Turn turn) {
        return turn.foes().stream().filter(c -> c.hp() == 0).map(Combatant::id).toList();
    }

    /** A death is worth all the creature has left; above 100 it is 12d12, 78 on the average. */
    @ParameterizedTest
    @CsvSource({"100, Power Word Kill", "101, flat"})
    void theWordThatKillsIsWorthAllThatIsLeft(int hp, String expected) {
        assertThat(casts(9, List.of(flat(120), SpellCatalog.POWER_WORD_KILL), foe("ogre", AHEAD, hp)).spell()).isEqualTo(expected);
    }

    /** It goes to the enemy on whom it is worth the most: 90 left to take, against 78 of damage; 60 left, against the same. */
    @ParameterizedTest
    @CsvSource({"90, weak", "60, sturdy"})
    void theWordGoesToWhomItIsWorthTheMost(int left, String struck) {
        Turn turn = casts(9, List.of(SpellCatalog.POWER_WORD_KILL), foe("sturdy", AHEAD, 200), foe("weak", new Cell(16, 9), left));
        assertThat(turn.foes().stream().filter(c -> c.hp() < c.maxHp()).map(Combatant::id).toList()).containsExactly(struck);
    }

    /**
     * Who keeps the word casts the spell of 40 (worth 16.5 above its slot) at one the word cannot kill, and the word at one it can.
     * With a spell of 10, which is not worth its slot, there is nothing better, and the word is spoken for its damage.
     */
    @ParameterizedTest
    @CsvSource({"false, 40, 101, Power Word Kill", "true, 40, 101, flat", "true, 40, 100, Power Word Kill",
            "true, 10, 101, Power Word Kill"})
    void theWordThatKillsIsKeptForOneItKillsWhileAnotherSpellIsWorthCasting(boolean keeps, int other, int hp, String expected) {
        Turn turn = casts(keeper(keeps, List.of(flat(other), SpellCatalog.POWER_WORD_KILL)), foe("ogre", AHEAD, hp));

        assertThat(turn.spell()).isEqualTo(expected);
    }

    /** The word's 78 damage are worth more than a death of 70; who keeps it takes the death. */
    @ParameterizedTest
    @CsvSource({"false, sturdy", "true, weak"})
    void aKeptWordGoesToOneItKillsEvenWhereItsDamageIsMore(boolean keeps, String struck) {
        Turn turn = casts(keeper(keeps, List.of(flat(40), SpellCatalog.POWER_WORD_KILL)),
                foe("sturdy", AHEAD, 200), foe("weak", new Cell(16, 9), 70));

        assertThat(turn.foes().stream().filter(c -> c.hp() < c.maxHp()).map(Combatant::id).toList()).containsExactly(struck);
    }

    /** A cantrip takes no slot and is no other spell worth casting: with only that beside it, the word is spoken for its damage. */
    @Test
    void aCantripDoesNotKeepTheWordBack() {
        Combatant mage = keeper(true, List.of(SpellCatalog.FIRE_BOLT), List.of(SpellCatalog.POWER_WORD_KILL));

        Turn turn = casts(mage, foe("ogre", AHEAD, 101));

        assertThat(turn.spell()).isEqualTo("Power Word Kill");
    }

    /** Of two it kills, a kept word goes to the one with more left to take, wherever that one stands in the order. */
    @ParameterizedTest
    @CsvSource({"60, 90, second", "90, 60, first"})
    void aKeptWordGoesToTheOneItKillsOnWhomItIsWorthTheMost(int first, int second, String struck) {
        Turn turn = casts(keeper(true, List.of(flat(40), SpellCatalog.POWER_WORD_KILL)),
                foe("sturdy", AHEAD, 200), foe("first", new Cell(16, 9), first), foe("second", new Cell(16, 11), second));

        assertThat(turn.spell()).isEqualTo("Power Word Kill");
        assertThat(downIn(turn)).containsExactly(struck);
    }

    /** With 70 taken off the caster's damage rolls, 12d12 is worth less than the death of one with 30 Hit Points left. */
    @ParameterizedTest
    @CsvSource({"false, sturdy", "true, weak"})
    void whatComesOffTheCastersDamageCountsAgainstTheWord(boolean burdened, String struck) {
        Combatant mage = mage(9, List.of(SpellCatalog.POWER_WORD_KILL));
        if (burdened) {
            mage.applyEffect(EffectSpec.of("foe", "Giggling", Ending.OPEN)
                    .limiting(Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, false, Dice.of(0, 1, 70)))));
        }
        Turn turn = casts(mage, foe("sturdy", AHEAD, 200), foe("weak", new Cell(16, 9), 30));
        assertThat(turn.foes().stream().filter(c -> c.hp() < c.maxHp()).map(Combatant::id).toList()).containsExactly(struck);
    }

    /** Death is no damage, so no immunity keeps it off; the damage it does above 100 is Psychic. */
    @Test
    void anImmunityToItsDamageKeepsNoDeathOff() {
        Turn dies = casts(9, List.of(SpellCatalog.POWER_WORD_KILL),
                foe("ogre", AHEAD, 90).damageResponses(Map.of(DamageType.PSYCHIC, DamageResponse.IMMUNE)));
        Turn kept = casts(9, List.of(SpellCatalog.POWER_WORD_KILL),
                foe("ogre", AHEAD, 101).damageResponses(Map.of(DamageType.PSYCHIC, DamageResponse.IMMUNE)));
        assertThat(downIn(dies)).containsExactly("ogre");
        assertThat(kept.spell()).isEqualTo("nothing");
    }

    /** Up to 150 Hit Points the stun takes the creature's turns; above, its Speed alone is worth nothing next to a damage spell. */
    @ParameterizedTest
    @CsvSource({"150, Power Word Stun", "151, flat"})
    void theWordThatStunsIsWorthTheTurnsItTakes(int hp, String expected) {
        assertThat(casts(9, List.of(flat(40), SpellCatalog.POWER_WORD_STUN), brute("ogre", AHEAD, hp)).spell()).isEqualTo(expected);
    }

    /** At more than 150 Hit Points the stun is not spoken at all: a Speed of 0 is worth nothing to the policy. */
    @Test
    void theStunIsNotSpokenAboveAHundredAndFifty() {
        assertThat(casts(9, List.of(SpellCatalog.POWER_WORD_STUN), brute("ogre", AHEAD, 151)).spell()).isEqualTo("nothing");
    }

    /** One that no magic keeps hold of loses a single turn to the stun, so the lesser of two brutes that loses two is worth more. */
    @ParameterizedTest
    @CsvSource({"false, strong", "true, lesser"})
    void theStunOfOneThatShakesItOffAtOnceIsWorthASingleTurn(boolean proof, String stunned) {
        CombatantSpec.Builder strong = brute("strong", AHEAD, 100);
        if (proof) {
            strong.features(List.of(() -> new MonsterTraits.GreaterMagicResistance()));
        }
        CombatantSpec.Builder lesser = foe("lesser", new Cell(16, 9), 100)
                .attacks(List.of(SureBlow.usual(15, "Axe", AttackKind.MELEE, 50, DamageType.SLASHING).build()));
        Turn turn = casts(9, List.of(SpellCatalog.POWER_WORD_STUN), strong, lesser);
        assertThat(turn.foes().stream().filter(c -> c.hasCondition(Condition.STUNNED)).map(Combatant::id).toList()).containsExactly(stunned);
    }

    @Test
    void whoCannotBeStunnedIsNotWorthTheWord() {
        CombatantSpec.Builder ogre = brute("ogre", AHEAD, 100).conditionImmunities(Set.of(Condition.STUNNED));
        assertThat(casts(9, List.of(flat(40), SpellCatalog.POWER_WORD_STUN), ogre).spell()).isEqualTo(FLAT);
    }

    private static List<String> paralyzedIn(Turn turn) {
        return turn.foes().stream().filter(c -> c.hasCondition(Condition.PARALYZED)).map(Combatant::id).toList();
    }

    /** From a level 6 slot it holds two, from a level 5 slot one; the further one only has to be within range of the caster. */
    @ParameterizedTest
    @CsvSource({"5, 20, 1", "6, 20, 2", "6, 30, 1"})
    void holdMonsterNamesTheFurtherOnes(int slot, int secondX, int held) {
        Turn turn = casts(slot, List.of(SpellCatalog.HOLD_MONSTER), brute("one", AHEAD, STURDY), brute("two", new Cell(secondX, 2), STURDY));
        assertThat(paralyzedIn(turn)).hasSize(held);
    }

    /** Hold Monster carries 90 feet: one that stands farther off is not counted for what a higher slot holds. */
    @Test
    void whoIsOutOfRangeIsNotCountedAmongTheHeld() {
        Turn turn = casts(6, List.of(flat(80), SpellCatalog.HOLD_MONSTER), brute("one", AHEAD, STURDY),
                brute("two", new Cell(30, 10), STURDY));
        assertThat(turn.spell()).isEqualTo(FLAT);
    }

    /** Twice the worth of a hold beats a damage spell that one hold does not. */
    @Test
    void theFurtherOnesCountForTheChoice() {
        Spell strong = flat(80);
        Turn one = casts(6, List.of(strong, SpellCatalog.HOLD_MONSTER), brute("one", AHEAD, STURDY));
        Turn two = casts(6, List.of(strong, SpellCatalog.HOLD_MONSTER), brute("one", AHEAD, STURDY), brute("two", new Cell(16, 2), STURDY));
        assertThat(List.of(one.spell(), two.spell())).containsExactly(FLAT, "Hold Monster");
    }
}
