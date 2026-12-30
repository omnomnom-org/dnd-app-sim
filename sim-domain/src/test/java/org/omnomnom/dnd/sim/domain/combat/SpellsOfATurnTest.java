package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * What a turn allows of spells: one spell slot, and Quickened Spell as it is written. A cast against either rule is
 * refused with nothing spent, like any other illegal cast, and the turn knows what was cast on it.
 */
class SpellsOfATurnTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final int POINTS = 6;
    private static final String CASTER = "caster";
    private static final String FIREBALL = "Fireball";
    private static final String FIRE_BOLT = "Fire Bolt";

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    /** A caster with four level 1 slots and two of level 3, six Sorcery Points, Fire Bolt and these spells. */
    private static Combatant casterWith(Spell... spells) {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA,
                List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(3, 2)), List.of(SpellCatalog.FIRE_BOLT), List.of(spells), false);
        return new Combatant(Skirmish.spec(CASTER, Side.PARTY, 40, at(2, 5))
                .spellcasting(casting)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.SORCERY, POINTS)))
                .build());
    }

    private static Combatant ogre() {
        return Skirmish.foe("ogre", at(8, 5));
    }

    private static List<String> spellsCast(Skirmish skirmish) {
        return skirmish.of(CombatEvent.SpellCast.class).stream().map(CombatEvent.SpellCast::spell).toList();
    }

    // ---- one slot a turn ---------------------------------------------------------------------------

    @Test
    void aSecondSlotSpellInATurnIsRefusedAndSpendsNothing() {
        Combatant caster = casterWith(SpellCatalog.HEALING_WORD, SpellCatalog.GUIDING_BOLT);
        Combatant ogre = ogre();
        Skirmish skirmish = Skirmish.on(OPEN, caster, ogre);
        TurnApi turn = skirmish.turnOf(caster, SPEED);

        assertThat(turn.castSpell(SpellCatalog.HEALING_WORD, caster)).isPresent();
        assertThat(turn.castSpell(SpellCatalog.GUIDING_BOLT, ogre)).isEmpty();

        assertThat(caster.slotCount(1)).isEqualTo(3);
        assertThat(turn.resources().action()).isTrue();
        assertThat(spellsCast(skirmish)).containsExactly("Healing Word");
        assertThat(ogre.hp()).isEqualTo(ogre.maxHp());
    }

    @Test
    void aCantripAfterASlotSpellIsAllowed() {
        Combatant caster = casterWith(SpellCatalog.HEALING_WORD);
        Combatant ogre = ogre();
        Skirmish skirmish = Skirmish.on(OPEN, caster, ogre);
        TurnApi turn = skirmish.turnOf(caster, SPEED);

        assertThat(turn.castSpell(SpellCatalog.HEALING_WORD, caster)).isPresent();
        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre)).isPresent();

        assertThat(spellsCast(skirmish)).containsExactly("Healing Word", FIRE_BOLT);
    }

    @Test
    void theTurnKnowsWhatWasCastAndANewTurnStartsClean() {
        Combatant caster = casterWith(SpellCatalog.GUIDING_BOLT);
        Combatant ogre = ogre();
        Skirmish skirmish = Skirmish.on(OPEN, caster, ogre);
        TurnApi first = skirmish.turnOf(caster, SPEED);
        assertThat(first.resources().slotSpent()).isFalse();
        assertThat(first.resources().levelledSpellCast()).isFalse();
        assertThat(first.resources().quickened()).isFalse();

        first.castSpell(SpellCatalog.GUIDING_BOLT, ogre);

        assertThat(first.resources().slotSpent()).isTrue();
        assertThat(first.resources().levelledSpellCast()).isTrue();
        assertThat(first.resources().quickened()).isFalse();
        TurnApi next = skirmish.turnOf(caster, SPEED);
        assertThat(next.resources().slotSpent()).isFalse();
        assertThat(next.castSpell(SpellCatalog.GUIDING_BOLT, ogre)).isPresent();
        assertThat(caster.slotCount(1)).isEqualTo(2);
    }

    @Test
    void aCastRefusedForItsRangeLeavesTheTurnsSlotUnspent() {
        Combatant caster = casterWith(SpellCatalog.BURNING_HANDS, SpellCatalog.GUIDING_BOLT);
        Combatant ogre = ogre();
        Skirmish skirmish = Skirmish.on(OPEN, caster, ogre);
        TurnApi turn = skirmish.turnOf(caster, SPEED);

        // The ogre is 30 ft off and Burning Hands carries 15.
        assertThat(turn.castSpell(SpellCatalog.BURNING_HANDS, ogre)).isEmpty();

        assertThat(turn.resources().slotSpent()).isFalse();
        assertThat(turn.resources().levelledSpellCast()).isFalse();
        assertThat(turn.castSpell(SpellCatalog.GUIDING_BOLT, ogre)).isPresent();
    }

    // ---- Quickened Spell ---------------------------------------------------------------------------

    @Test
    void aQuickenedLevelledSpellAndThenACantripWithTheActionIsALegalTurn() {
        Combatant caster = casterWith(SpellCatalog.FIREBALL);
        Combatant ogre = ogre();
        Skirmish skirmish = Skirmish.on(OPEN, caster, ogre);
        TurnApi turn = skirmish.turnOf(caster, SPEED);

        assertThat(turn.castSpell(SpellCatalog.FIREBALL, ogre, 3, true)).isPresent();
        assertThat(turn.resources().quickened()).isTrue();
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre)).isPresent();

        assertThat(spellsCast(skirmish)).containsExactly(FIREBALL, FIRE_BOLT);
        assertThat(caster.slotCount(3)).isEqualTo(1);
        assertThat(caster.resourceCount(ResourceIds.SORCERY)).isEqualTo(POINTS - ResourceIds.QUICKENED_SPELL_COST);
    }

    @Test
    void aCantripCannotBeQuickenedAfterALevelledSpell() {
        Combatant caster = casterWith(SpellCatalog.FIREBALL);
        Combatant ogre = ogre();
        Skirmish skirmish = Skirmish.on(OPEN, caster, ogre);
        TurnApi turn = skirmish.turnOf(caster, SPEED);

        assertThat(turn.castSpell(SpellCatalog.FIREBALL, ogre)).isPresent();
        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre, 0, true)).isEmpty();

        assertThat(spellsCast(skirmish)).containsExactly(FIREBALL);
        assertThat(caster.resourceCount(ResourceIds.SORCERY)).isEqualTo(POINTS);
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(turn.resources().quickened()).isFalse();
    }

    @Test
    void noLevelledSpellFollowsAQuickenedCantrip() {
        Combatant caster = casterWith(SpellCatalog.FIREBALL);
        Combatant ogre = ogre();
        Skirmish skirmish = Skirmish.on(OPEN, caster, ogre);
        TurnApi turn = skirmish.turnOf(caster, SPEED);

        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre, 0, true)).isPresent();
        assertThat(turn.castSpell(SpellCatalog.FIREBALL, ogre)).isEmpty();

        assertThat(spellsCast(skirmish)).containsExactly(FIRE_BOLT);
        assertThat(caster.slotCount(3)).isEqualTo(2);
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.resources().slotSpent()).isFalse();
    }

    @Test
    void aQuickenedCantripAndThenACantripWithTheActionIsALegalTurn() {
        Combatant caster = casterWith();
        Combatant ogre = ogre();
        Skirmish skirmish = Skirmish.on(OPEN, caster, ogre);
        TurnApi turn = skirmish.turnOf(caster, SPEED);

        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre, 0, true)).isPresent();
        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre)).isPresent();

        assertThat(spellsCast(skirmish)).containsExactly(FIRE_BOLT, FIRE_BOLT);
        assertThat(caster.resourceCount(ResourceIds.SORCERY)).isEqualTo(POINTS - ResourceIds.QUICKENED_SPELL_COST);
    }

    /**
     * The rule asks for a levelled spell cast, not for a slot spent: a free smite is one. No build of a single class
     * comes to this, so the turn is made by hand: the smite's Bonus Action is given back, or it alone would stop the
     * second spell.
     */
    @Test
    void nothingIsQuickenedAfterALevelledSpellThatCostNoSlot() {
        Combatant caster = casterWith();
        Combatant ogre = ogre();
        TurnApi turn = Skirmish.on(OPEN, caster, ogre).turnOf(caster, SPEED);
        assertThat(turn.resources().castLevelledSpellAsBonusAction(false)).isTrue();
        turn.resources().bonus = true;
        assertThat(turn.resources().slotSpent()).isFalse();

        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre, 0, true)).isEmpty();

        assertThat(caster.resourceCount(ResourceIds.SORCERY)).isEqualTo(POINTS);
        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre)).isPresent();
    }

    /** Nor does a smite follow a Quickened spell, free or not; made by hand for the same reasons. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void noSmiteFollowsAQuickenedSpell(boolean expendsSlot) {
        Combatant caster = casterWith();
        Combatant ogre = ogre();
        TurnApi turn = Skirmish.on(OPEN, caster, ogre).turnOf(caster, SPEED);
        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre, 0, true)).isPresent();
        turn.resources().bonus = true;

        assertThat(turn.resources().castLevelledSpellAsBonusAction(expendsSlot)).isFalse();

        assertThat(turn.resources().bonus()).isTrue();
        assertThat(turn.resources().levelledSpellCast()).isFalse();
        assertThat(turn.resources().slotSpent()).isFalse();
    }

    @Test
    void onlyASpellCastAsAnActionCanBeQuickened() {
        Combatant caster = casterWith(SpellCatalog.HEALING_WORD);
        Skirmish skirmish = Skirmish.on(OPEN, caster, ogre());
        TurnApi turn = skirmish.turnOf(caster, SPEED);

        assertThat(turn.castSpell(SpellCatalog.HEALING_WORD, caster, 1, true)).isEmpty();

        assertThat(caster.resourceCount(ResourceIds.SORCERY)).isEqualTo(POINTS);
        assertThat(caster.slotCount(1)).isEqualTo(4);
        assertThat(skirmish.events()).isEmpty();
    }
}
