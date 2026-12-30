package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * A creature as the target of its own help: a heal or a buff it casts on itself, and Lay on Hands, which is a touch.
 * The seed lets all five be the caster (Cure Wounds: "A creature you touch"; Healing Word: "A creature of your choice
 * that you can see within range"; Lay On Hands: "a creature (which could be yourself)"; Bless: "up to three creatures
 * within range"; Haste: "a willing creature that you can see within range").
 */
class SelfTargetingTest {

    private static final Grid OPEN = Grid.open(20, 12);
    private static final int SPEED = 30;
    private static final String CASTER = "caster";
    private static final String BLESS = "bless";
    private static final String HASTE = "haste";
    private static final int POOL = 20;

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    /** A level 5 caster of 40 Hit Points with slots of levels 1 and 3 and the given spells. */
    private static Combatant casterWith(Cell at, Spell... spells) {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.WIS,
                List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(3, 2)), List.of(), List.of(spells), false);
        return new Combatant(Skirmish.spec(CASTER, Side.PARTY, 40, at).spellcasting(casting).build());
    }

    private static Combatant paladin(Cell at) {
        return new Combatant(Skirmish.spec(CASTER, Side.PARTY, 40, at)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, POOL)))
                .build());
    }

    private static List<String> blessed(Skirmish skirmish, String buff) {
        return skirmish.of(CombatEvent.BuffApplied.class).stream().filter(b -> b.buff().equals(buff)).map(CombatEvent.BuffApplied::target).toList();
    }

    // ---- heals ---------------------------------------------------------------------------------

    @Test
    void aHealerCanTouchItself() {
        Combatant healer = casterWith(at(5, 5), SpellCatalog.CURE_WOUNDS);
        healer.takeDamage(30);
        Skirmish skirmish = Skirmish.on(OPEN, healer, Skirmish.foe("foe", at(15, 5)));
        TurnApi turn = skirmish.turnOf(healer, SPEED);

        assertThat(turn.castSpell(SpellCatalog.CURE_WOUNDS, healer)).isPresent();

        assertThat(healer.hp()).isGreaterThan(10);
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).singleElement()
                .satisfies(cast -> assertThat(cast.healing()).isEqualTo(healer.hp() - 10));
        assertThat(turn.resources().action()).isFalse();
        assertThat(healer.slotCount(1)).isEqualTo(3);
    }

    @Test
    void aHealerCanSpeakAHealingWordToItselfAndKeepItsAction() {
        Combatant healer = casterWith(at(5, 5), SpellCatalog.HEALING_WORD);
        healer.takeDamage(30);
        Skirmish skirmish = Skirmish.on(OPEN, healer, Skirmish.foe("foe", at(15, 5)));
        TurnApi turn = skirmish.turnOf(healer, SPEED);

        assertThat(turn.castSpell(SpellCatalog.HEALING_WORD, healer)).isPresent();

        assertThat(healer.hp()).isGreaterThan(10);
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(turn.resources().action()).isTrue();
    }

    // ---- buffs ---------------------------------------------------------------------------------

    @Test
    void aBlessingOnTwoAlliesCoversItsCasterAsTheThird() {
        Combatant priest = casterWith(at(5, 5), SpellCatalog.BLESS);
        Combatant first = Skirmish.hero("first", 20, at(6, 5));
        Combatant second = Skirmish.hero("second", 20, at(7, 5));
        Skirmish skirmish = Skirmish.on(OPEN, first, priest, second);

        assertThat(skirmish.turnOf(priest, SPEED).castSpell(SpellCatalog.BLESS, second)).isPresent();

        // The creature named first, then the others in the order of the roster, the caster among them.
        assertThat(blessed(skirmish, BLESS)).containsExactly("second", "first", CASTER);
        assertThat(priest.hasBuff(BLESS)).isTrue();
        assertThat(priest.concentratingOn()).isEqualTo(BLESS);
    }

    @Test
    void theCasterTakesItsPlaceInTheRosterAmongThoseABlessingCovers() {
        // Three creatures at most: the one named, then roster order. The caster stands before two of its three allies
        // in the roster, so it is covered and the last ally is not.
        Combatant priest = casterWith(at(5, 5), SpellCatalog.BLESS);
        Combatant first = Skirmish.hero("first", 20, at(6, 5));
        Combatant second = Skirmish.hero("second", 20, at(7, 5));
        Combatant third = Skirmish.hero("third", 20, at(8, 5));
        Skirmish skirmish = Skirmish.on(OPEN, first, priest, second, third);

        assertThat(skirmish.turnOf(priest, SPEED).castSpell(SpellCatalog.BLESS, third)).isPresent();

        assertThat(blessed(skirmish, BLESS)).containsExactly("third", "first", CASTER);
        assertThat(second.hasBuff(BLESS)).isFalse();
    }

    @Test
    void aCasterAloneBlessesItselfOnce() {
        Combatant priest = casterWith(at(5, 5), SpellCatalog.BLESS);
        Skirmish skirmish = Skirmish.on(OPEN, priest, Skirmish.foe("foe", at(15, 5)));

        assertThat(skirmish.turnOf(priest, SPEED).castSpell(SpellCatalog.BLESS, priest)).isPresent();

        assertThat(blessed(skirmish, BLESS)).containsExactly(CASTER);
        assertThat(priest.buffAttackBonuses()).hasSize(1);
    }

    @Test
    void hasteCanBeCastOnOneself() {
        Combatant mage = casterWith(at(5, 5), SpellCatalog.HASTE);
        Combatant ally = Skirmish.hero("ally", 20, at(6, 5));
        Skirmish skirmish = Skirmish.on(OPEN, ally, mage);
        int armorClass = mage.effectiveAc();

        assertThat(skirmish.turnOf(mage, SPEED).castSpell(SpellCatalog.HASTE, mage)).isPresent();

        // One creature only, and it is the one named: the ally that stands first in the roster gets nothing.
        assertThat(blessed(skirmish, HASTE)).containsExactly(CASTER);
        assertThat(mage.effectiveAc()).isEqualTo(armorClass + 2);
        assertThat(mage.hasExtraAttackAction()).isTrue();
        assertThat(ally.hasBuff(HASTE)).isFalse();
    }

    // ---- Lay on Hands --------------------------------------------------------------------------

    @Test
    void layOnHandsDoesNotReachAnAllyTwoCellsAway() {
        Combatant paladin = paladin(at(5, 5));
        Combatant ally = Skirmish.hero("ally", 20, at(7, 5));
        ally.takeDamage(15);
        Skirmish skirmish = Skirmish.on(OPEN, paladin, ally);
        TurnApi turn = skirmish.turnOf(paladin, SPEED);

        assertThat(turn.layOnHands(ally)).isEmpty();

        assertThat(ally.hp()).isEqualTo(5);
        assertThat(paladin.resourceCount(ResourceIds.LAY_ON_HANDS)).isEqualTo(POOL);
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(skirmish.events()).isEmpty();
    }

    @Test
    void layOnHandsReachesAnAllyOnAnAdjacentCellDiagonalsIncluded() {
        Combatant paladin = paladin(at(5, 5));
        Combatant ally = Skirmish.hero("ally", 20, at(6, 6));
        ally.takeDamage(15);
        Skirmish skirmish = Skirmish.on(OPEN, paladin, ally);
        TurnApi turn = skirmish.turnOf(paladin, SPEED);

        assertThat(turn.layOnHands(ally)).hasValue(15);

        assertThat(ally.hp()).isEqualTo(20);
        assertThat(paladin.resourceCount(ResourceIds.LAY_ON_HANDS)).isEqualTo(POOL - 15);
        assertThat(turn.resources().bonus()).isFalse();
    }

    @Test
    void aPaladinLaysHandsOnItself() {
        Combatant paladin = paladin(at(5, 5));
        paladin.takeDamage(30);
        Skirmish skirmish = Skirmish.on(OPEN, paladin, Skirmish.foe("foe", at(15, 5)));
        TurnApi turn = skirmish.turnOf(paladin, SPEED);

        assertThat(turn.layOnHands(paladin)).hasValue(POOL);

        assertThat(paladin.hp()).isEqualTo(10 + POOL);
        assertThat(paladin.resourceCount(ResourceIds.LAY_ON_HANDS)).isZero();
        assertThat(skirmish.of(CombatEvent.Heal.class)).containsExactly(new CombatEvent.Heal(CASTER, CASTER, POOL));
        assertThat(turn.resources().action()).isTrue();
    }
}
