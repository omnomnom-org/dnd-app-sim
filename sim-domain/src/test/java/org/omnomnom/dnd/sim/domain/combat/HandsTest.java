package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * A caster whose weapon and Shield fill both its hands: what casting does to the weapon, and what the weapon does to
 * casting.
 */
class HandsTest {

    private static final Grid OPEN = Grid.open(20, 20);
    private static final String CLERIC = "cleric";
    private static final String MACE = "Mace";
    private static final int HP = 40;
    private static final int SPEED = 30;
    private static final AttackProfile CLUB = Skirmish.melee("Club", 5, 7);
    private static final AttackProfile JAVELIN = Skirmish.ranged("Javelin", 1);

    private final Combatant ogre = Skirmish.foe("ogre", at(5, 5), CLUB);
    private final Combatant friend = Skirmish.hero("friend", HP, at(7, 5));

    /**
     * A cleric beside the ogre with a mace in the one hand and a Shield on the other arm, and an Armor Class that the ogre's
     * first blow reaches by so little that a Shield would turn it.
     */
    private static Combatant cleric() {
        int d20 = Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream("ogre:Club:" + CLERIC));
        assertThat(d20).isBetween(2, 19);
        CastingWays ways = new CastingWays(false, false, new CastingWays.FullHands(MACE, Set.of("cure-wounds", "shield")));
        Combatant cleric = new Combatant(Skirmish.spec(CLERIC, Side.PARTY, HP, at(6, 5)).ac(d20 + CLUB.attackBonus() - 1)
                .attacks(List.of(Skirmish.melee(MACE, 5, 3), JAVELIN))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(),
                        List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.HEALING_WORD, SpellCatalog.SHIELD), false, ways))
                .build());
        cleric.takeDamage(1);
        return cleric;
    }

    private Skirmish fight(Combatant cleric) {
        friend.takeDamage(20);
        return Skirmish.on(OPEN, cleric, friend, ogre);
    }

    /** Whether the cleric would strike at the ogre if it walked away now. */
    private boolean threatens(Skirmish skirmish) {
        return !skirmish.turnOf(ogre, SPEED).threats().isEmpty();
    }

    private static void cure(Skirmish skirmish, Combatant cleric, Combatant on) {
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.CURE_WOUNDS, on)).isPresent();
    }

    @Test
    void aSpellThatAsksForAHandPutsTheWeaponAway() {
        Combatant cleric = cleric();
        Skirmish skirmish = fight(cleric);
        assertThat(threatens(skirmish)).isTrue();

        cure(skirmish, cleric, friend);

        assertThat(threatens(skirmish)).isFalse();
    }

    @Test
    void aSpellThatAsksForNoneLeavesItInTheHand() {
        Combatant cleric = cleric();
        Skirmish skirmish = fight(cleric);

        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.HEALING_WORD, friend)).isPresent();

        assertThat(threatens(skirmish)).isTrue();
    }

    /** An attack of its own with that weapon draws it; one with another weapon does not. */
    @ParameterizedTest
    @CsvSource({"Mace, true", "Javelin, false"})
    void theNextAttackWithItDrawsIt(String weapon, boolean drawn) {
        Combatant cleric = cleric();
        Skirmish skirmish = fight(cleric);
        cure(skirmish, cleric, friend);
        AttackProfile attack = cleric.activeAttacks().stream().filter(a -> a.name().equals(weapon)).findFirst().orElseThrow();

        assertThat(skirmish.turnOf(cleric, SPEED).attack(ogre, attack)).isPresent();

        assertThat(threatens(skirmish)).isEqualTo(drawn);
    }

    @Test
    void itHasItInHandAgainInTheNextFight() {
        Combatant cleric = cleric();
        Skirmish skirmish = fight(cleric);
        cure(skirmish, cleric, friend);

        cleric.leaveTheFight();

        assertThat(threatens(skirmish)).isTrue();
    }

    /** The form of a Beast has its own attack, which no hand holds. */
    @Test
    void aBeastStrikesThoughTheWeaponIsAway() {
        Combatant cleric = cleric();
        Skirmish skirmish = fight(cleric);
        cure(skirmish, cleric, friend);

        cleric.enterForm(Skirmish.spec("bear", Side.PARTY, 30, at(6, 5)).attacks(List.of(Skirmish.melee("Bite", 5, 5))).build());

        assertThat(threatens(skirmish)).isTrue();
    }

    /** Whether the ogre's blow is turned by a Shield that the cleric puts up. */
    private boolean turnedByAShield(Skirmish skirmish, Combatant cleric) {
        skirmish.turnOf(ogre, SPEED).attack(cleric, CLUB);
        return skirmish.of(CombatEvent.SpellCast.class).stream().anyMatch(cast -> cast.spell().equals("Shield"));
    }

    /** As a Reaction it can free no hand: the blow lands, and the slot is kept. */
    @Test
    void itPutsUpNoShieldWithBothHandsFull() {
        Combatant cleric = cleric();
        Skirmish skirmish = fight(cleric);

        assertThat(turnedByAShield(skirmish, cleric)).isFalse();

        assertThat(cleric.slotCount(1)).isEqualTo(4);
    }

    @Test
    void onceTheWeaponIsAwayItPutsOneUp() {
        Combatant cleric = cleric();
        Skirmish skirmish = fight(cleric);
        cure(skirmish, cleric, friend);

        assertThat(turnedByAShield(skirmish, cleric)).isTrue();
    }
}
