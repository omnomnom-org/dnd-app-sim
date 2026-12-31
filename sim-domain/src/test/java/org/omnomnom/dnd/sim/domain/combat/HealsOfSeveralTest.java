package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;

import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** The heals that reach more than one creature, or give back a fixed amount, and what they end. */
class HealsOfSeveralTest {

    private static final Grid OPEN = Grid.open(60, 20);
    private static final int SPEED = 30;
    private static final int MAX = 400;

    private static Combatant cleric(Spell... spells) {
        return new Combatant(CombatantSpec.builder("cleric", "cleric", Side.PARTY, 17, AbilityScores.allTens(), 15, MAX)
                .position(at(10, 10))
                .spellcasting(new SpellcastingSpec(Ability.WIS,
                        List.of(new SpellcastingSpec.Slot(3, 1), new SpellcastingSpec.Slot(5, 1), new SpellcastingSpec.Slot(6, 1),
                                new SpellcastingSpec.Slot(7, 1), new SpellcastingSpec.Slot(9, 1)),
                        List.of(), List.of(spells), false))
                .build());
    }

    private static Combatant friend(String id, Cell at, int max, int missing) {
        Combatant friend = Skirmish.hero(id, max, at);
        friend.setHp(max - missing);
        return friend;
    }

    private static Combatant foe() {
        Combatant foe = Skirmish.foe("foe", at(40, 10));
        foe.setHp(1);
        return foe;
    }

    private static Skirmish fight(Combatant cleric, List<Combatant> others) {
        List<Combatant> all = new ArrayList<>(List.of(cleric));
        all.addAll(others);
        return Skirmish.on(OPEN, all.toArray(Combatant[]::new));
    }

    private static CombatEvent.SpellCast cast(Skirmish skirmish, Combatant cleric, Spell spell, Combatant target, int slot) {
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(spell, target, slot, false)).isPresent();
        return skirmish.of(CombatEvent.SpellCast.class).getFirst();
    }

    private static List<String> healed(List<Combatant> others, List<Integer> before) {
        List<String> healed = new ArrayList<>();
        for (int i = 0; i < others.size(); i++) {
            if (others.get(i).hp() > before.get(i)) {
                healed.add(others.get(i).id());
            }
        }
        return healed;
    }

    private static void give(Skirmish skirmish, Combatant c, Condition condition) {
        skirmish.effects().apply(c, EffectSpec.of("foe", condition.name(), Ending.OPEN, condition));
    }

    // ---- Whom -------------------------------------------------------------------------------------

    /** Six of the eight who miss something, those who miss the most, and each gets the one roll. */
    @Test
    void sixAreHealedByOneRollThoseWhoMissTheMost() {
        Combatant cleric = cleric(SpellCatalog.MASS_CURE_WOUNDS);
        List<Combatant> others = Stream.of(100, 110, 120, 130, 140, 150, 60, 50)
                .map(missing -> friend("f" + missing, new Cell(12, 5 + missing / 20), MAX, missing))
                .toList();
        List<Integer> before = others.stream().map(Combatant::hp).toList();
        CombatEvent.SpellCast spell = cast(fight(cleric, others), cleric, SpellCatalog.MASS_CURE_WOUNDS, others.get(5), 5);
        assertThat(healed(others, before)).containsExactly("f100", "f110", "f120", "f130", "f140", "f150");
        List<Integer> gains = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            gains.add(others.get(i).hp() - before.get(i));
        }
        assertThat(gains).isNotEmpty().containsOnly(gains.getFirst());
        assertThat(gains.getFirst()).isBetween(5, 40);
        assertThat(spell.targets()).isEqualTo(6);
        assertThat(spell.healing()).isEqualTo(6 * gains.getFirst());
    }

    /** The one it is aimed at is always among them, however little they miss. */
    @Test
    void theOneItIsAimedAtIsAmongThem() {
        Combatant cleric = cleric(SpellCatalog.MASS_HEALING_WORD);
        List<Combatant> others = Stream.of(100, 110, 120, 130, 140, 150, 3)
                .map(missing -> friend("f" + missing, new Cell(12, 5 + missing / 20), MAX, missing))
                .toList();
        List<Integer> before = others.stream().map(Combatant::hp).toList();
        cast(fight(cleric, others), cleric, SpellCatalog.MASS_HEALING_WORD, others.get(6), 3);
        assertThat(healed(others, before)).containsExactly("f110", "f120", "f130", "f140", "f150", "f3");
    }

    /** A dying friend comes before one who misses more. */
    @Test
    void theDyingComeFirst() {
        Combatant cleric = cleric(SpellCatalog.MASS_HEALING_WORD);
        List<Combatant> others = new ArrayList<>(Stream.of(100, 110, 120, 130, 140, 150)
                .map(missing -> friend("f" + missing, new Cell(12, 5 + missing / 20), MAX, missing))
                .toList());
        others.add(friend("down", new Cell(12, 4), 20, 20));
        cast(fight(cleric, others), cleric, SpellCatalog.MASS_HEALING_WORD, others.get(5), 3);
        assertThat(others.get(6).isConscious()).isTrue();
        assertThat(others.getFirst().hp()).isEqualTo(MAX - 100);
    }

    /** Mass Cure Wounds reaches who stands within 30 feet of one point; a word reaches whoever is within 60 feet. */
    @ParameterizedTest
    @CsvSource({"Mass Cure Wounds, 5, 'near,by'", "Mass Healing Word, 3, 'near,by,across'"})
    void aSphereKeepsToOnePointAndAWordDoesNot(String name, int slot, String reached) {
        Spell spell = SpellCatalog.MASS_HEALING_WORD.name().equals(name) ? SpellCatalog.MASS_HEALING_WORD : SpellCatalog.MASS_CURE_WOUNDS;
        Combatant cleric = cleric(spell);
        // "near" and "by" are about 50 feet ahead of the cleric, "across" 50 feet behind: no one sphere holds both.
        List<Combatant> others = List.of(
                friend("near", new Cell(21, 10), MAX, 200), friend("by", new Cell(20, 10), MAX, 100),
                friend("across", new Cell(0, 10), MAX, 100), friend("far", new Cell(23, 10), MAX, 300));
        List<Integer> before = others.stream().map(Combatant::hp).toList();
        cast(fight(cleric, others), cleric, spell, others.getFirst(), slot);
        assertThat(healed(others, before)).containsExactlyInAnyOrder(reached.split(","));
    }

    /** The point is put where the most is missing: beside the one it is aimed at, not necessarily on them. */
    @Test
    void thePointOfTheSphereIsWhereTheMostIsMissing() {
        Combatant cleric = cleric(SpellCatalog.MASS_CURE_WOUNDS);
        // 55 feet apart: only a point between the two holds both.
        List<Combatant> others = List.of(
                friend("aimed", new Cell(10, 0), MAX, 100), friend("low", new Cell(10, 11), MAX, 200),
                friend("side", new Cell(4, 0), MAX, 10));
        List<Integer> before = others.stream().map(Combatant::hp).toList();
        cast(fight(cleric, others), cleric, SpellCatalog.MASS_CURE_WOUNDS, others.getFirst(), 5);
        assertThat(healed(others, before)).contains("aimed", "low");
    }

    /** Two spheres reach as many: the one with more Hit Points missing under it is taken, whichever side it lies on. */
    @ParameterizedTest
    @CsvSource({"10, 200, low", "200, 10, high"})
    void ofTwoPointsThatReachAsManyTheOneWithMoreMissingIsTaken(int high, int low, String healedWithIt) {
        Combatant cleric = cleric(SpellCatalog.MASS_CURE_WOUNDS);
        // 80 feet apart: no sphere holds both "high" and "low", and each shares one with "aimed" between them.
        List<Combatant> others = List.of(
                friend("aimed", new Cell(20, 10), MAX, 100), friend("high", new Cell(20, 2), MAX, high),
                friend("low", new Cell(20, 18), MAX, low));
        List<Integer> before = others.stream().map(Combatant::hp).toList();
        cast(fight(cleric, others), cleric, SpellCatalog.MASS_CURE_WOUNDS, others.getFirst(), 5);
        assertThat(healed(others, before)).containsExactly("aimed", healedWithIt);
    }

    /** Befuddlement "can also be ended by the Greater Restoration, Heal, or Wish spell": Heal ends it, another heal does not. */
    @ParameterizedTest
    @CsvSource({"heal, 6, false", "mass-cure-wounds, 5, true"})
    void healLetsABefuddledFriendCastAgain(String slug, int slot, boolean stillBarred) {
        Spell spell = Stream.of(SpellCatalog.HEAL, SpellCatalog.MASS_CURE_WOUNDS).filter(s -> s.id().equals(slug)).findFirst()
                .orElseThrow();
        Combatant cleric = cleric(spell);
        Combatant friend = friend("friend", new Cell(12, 10), MAX, 100);
        friend.applyEffect(EffectSpec.of("foe", "Befuddlement", Ending.OPEN).limiting(Limits.NONE.barringSpells()));
        cast(fight(cleric, List.of(friend)), cleric, spell, friend, slot);
        assertThat(friend.isBarredFromSpells()).isEqualTo(stillBarred);
    }

    @Test
    void noFoeAndNoDeadFriendIsHealed() {
        Combatant cleric = cleric(SpellCatalog.MASS_HEALING_WORD);
        Combatant hurt = friend("hurt", at(12, 10), MAX, 100);
        Combatant dead = friend("dead", at(12, 9), MAX, MAX);
        dead.setDead(true);
        Combatant foe = foe();
        foe.setHp(5);
        CombatEvent.SpellCast spell = cast(fight(cleric, List.of(hurt, dead, foe)), cleric, SpellCatalog.MASS_HEALING_WORD, hurt, 3);
        assertThat(spell.targets()).isEqualTo(1);
        assertThat(dead.hp()).isZero();
        assertThat(dead.dead()).isTrue();
        assertThat(foe.hp()).isEqualTo(5);
    }

    // ---- How much ---------------------------------------------------------------------------------

    /** 2d4 from a third level slot and one die more from each level above, one roll for all of them. */
    @ParameterizedTest
    @CsvSource({"3, 2, 8", "5, 4, 16", "9, 8, 32"})
    void massHealingWordRollsOneDieMoreForEachLevel(int slot, int least, int most) {
        Combatant cleric = cleric(SpellCatalog.MASS_HEALING_WORD);
        Combatant hurt = friend("hurt", at(12, 10), MAX, 100);
        Combatant other = friend("other", at(12, 9), MAX, 90);
        cast(fight(cleric, List.of(hurt, other)), cleric, SpellCatalog.MASS_HEALING_WORD, hurt, slot);
        assertThat(hurt.hp() - (MAX - 100)).isBetween(least, most).isEqualTo(other.hp() - (MAX - 90));
    }

    /** 70, and 10 more for each slot level above 6. */
    @ParameterizedTest
    @CsvSource({"6, 70", "7, 80", "9, 100"})
    void healGivesAFixedAmount(int slot, int amount) {
        Combatant cleric = cleric(SpellCatalog.HEAL);
        Combatant hurt = friend("hurt", at(12, 10), MAX, 200);
        cast(fight(cleric, List.of(hurt)), cleric, SpellCatalog.HEAL, hurt, slot);
        assertThat(hurt.hp()).isEqualTo(MAX - 200 + amount);
    }

    @Test
    void noHealGoesOverTheMaximum() {
        Combatant cleric = cleric(SpellCatalog.HEAL);
        Combatant hurt = friend("hurt", at(12, 10), MAX, 3);
        CombatEvent.SpellCast spell = cast(fight(cleric, List.of(hurt)), cleric, SpellCatalog.HEAL, hurt, 6);
        assertThat(hurt.hp()).isEqualTo(MAX);
        assertThat(spell.healing()).isEqualTo(3);
    }

    /** 700 in all, to each what they miss until none is left: the dying first, then whoever misses the most. */
    @Test
    void massHealGivesSevenHundredInAll() {
        Combatant cleric = cleric(SpellCatalog.MASS_HEAL);
        List<Combatant> others = List.of(
                friend("first", at(12, 10), 500, 350), friend("second", at(12, 9), 500, 300),
                friend("third", at(12, 8), 500, 200), friend("down", at(12, 7), 90, 90));
        CombatEvent.SpellCast spell = cast(fight(cleric, others), cleric, SpellCatalog.MASS_HEAL, others.getFirst(), 9);
        assertThat(others).extracting(Combatant::hp).containsExactly(500, 460, 300, 90);
        assertThat(spell.healing()).isEqualTo(700);
    }

    /** Six is no limit for it. */
    @Test
    void massHealReachesAllWhoNeedIt() {
        Combatant cleric = cleric(SpellCatalog.MASS_HEAL);
        List<Combatant> others = Stream.iterate(1, i -> i + 1).limit(8)
                .map(i -> friend("f" + i, at(12, i), MAX, 20))
                .toList();
        CombatEvent.SpellCast spell = cast(fight(cleric, others), cleric, SpellCatalog.MASS_HEAL, others.getFirst(), 9);
        assertThat(others).isNotEmpty().allSatisfy(c -> assertThat(c.hp()).isEqualTo(MAX));
        assertThat(spell.targets()).isEqualTo(8);
    }

    @Test
    void powerWordHealGivesBackEverything() {
        Combatant cleric = cleric(SpellCatalog.POWER_WORD_HEAL);
        Combatant hurt = friend("hurt", at(12, 10), MAX, MAX);
        cast(fight(cleric, List.of(hurt)), cleric, SpellCatalog.POWER_WORD_HEAL, hurt, 9);
        assertThat(hurt.hp()).isEqualTo(MAX);
        assertThat(hurt.isConscious()).isTrue();
        // They do not stand up by it.
        assertThat(hurt.hasCondition(Condition.PRONE)).isTrue();
    }

    // ---- What it ends -----------------------------------------------------------------------------

    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"BLINDED", "DEAFENED", "POISONED"})
    void healAndMassHealEndThese(Condition condition) {
        Stream.of(SpellCatalog.HEAL, SpellCatalog.MASS_HEAL).forEach(spell -> {
            Combatant cleric = cleric(spell);
            Combatant hurt = friend("hurt", at(12, 10), MAX, 100);
            Skirmish skirmish = fight(cleric, List.of(hurt));
            give(skirmish, hurt, condition);
            cast(skirmish, cleric, spell, hurt, spell.level());
            assertThat(hurt.hasCondition(condition)).isFalse();
        });
    }

    @Test
    void healEndsNoStun() {
        Combatant cleric = cleric(SpellCatalog.HEAL);
        Combatant hurt = friend("hurt", at(12, 10), MAX, 100);
        Skirmish skirmish = fight(cleric, List.of(hurt));
        give(skirmish, hurt, Condition.STUNNED);
        cast(skirmish, cleric, SpellCatalog.HEAL, hurt, 6);
        assertThat(hurt.hasCondition(Condition.STUNNED)).isTrue();
    }

    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"CHARMED", "FRIGHTENED", "PARALYZED", "POISONED", "STUNNED"})
    void powerWordHealEndsThese(Condition condition) {
        Combatant cleric = cleric(SpellCatalog.POWER_WORD_HEAL);
        Combatant hurt = friend("hurt", at(12, 10), MAX, 100);
        Skirmish skirmish = fight(cleric, List.of(hurt));
        give(skirmish, hurt, condition);
        cast(skirmish, cleric, SpellCatalog.POWER_WORD_HEAL, hurt, 9);
        assertThat(hurt.hasCondition(condition)).isFalse();
    }

    /** A friend who misses nothing but is held by what Power Word Heal ends is one it helps; Heal ends it too. */
    @Test
    void aHealOfOneEndsAConditionOfOneWhoMissesNothing() {
        Combatant cleric = cleric(SpellCatalog.HEAL);
        Combatant sick = friend("sick", at(12, 9), MAX, 0);
        Skirmish skirmish = fight(cleric, List.of(sick));
        give(skirmish, sick, Condition.POISONED);
        cast(skirmish, cleric, SpellCatalog.HEAL, sick, 6);
        assertThat(sick.hasCondition(Condition.POISONED)).isFalse();
    }

    /** "Creatures healed by this spell": who gets none of the 700 keeps their conditions, whether whole or left with nothing. */
    @Test
    void massHealEndsNoConditionOfOneItDoesNotHeal() {
        Combatant cleric = cleric(SpellCatalog.MASS_HEAL);
        List<Combatant> others = List.of(
                friend("first", at(12, 10), 800, 700), friend("second", at(12, 9), 500, 100), friend("well", at(12, 8), MAX, 0));
        Skirmish skirmish = fight(cleric, others);
        others.forEach(c -> give(skirmish, c, Condition.POISONED));
        cast(skirmish, cleric, SpellCatalog.MASS_HEAL, others.getFirst(), 9);
        assertThat(others).extracting(c -> c.hasCondition(Condition.POISONED)).containsExactly(false, true, true);
    }
}
