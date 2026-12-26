package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.CaughtFriends;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.SculptSpellsFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** "A point you choose": an area spell may be aimed at any place in its range, and not only where somebody stands. */
class CastAtAPointTest {

    private static final int HP = 100;
    private static final int BLAST = 28;
    private static final int NEVER = -60;
    private static final int SPEED = 30;

    private static final Spell FIREBALL = new Spell("fireball", "Fireball", 3, Spell.CastingTime.ACTION, 150, false,
            SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, BLAST), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                    .over(new Area.Sphere(20, 150)));

    private final Combatant mage = creature("mage", Side.PARTY, at(2, 5));
    private final Combatant fighter = creature("fighter", Side.PARTY, at(14, 5));
    private final Combatant ogre = creature("ogre", Side.ENEMY, at(15, 5));

    private static Combatant creature(String id, Side side, Cell cell) {
        return new Combatant(spec(id, side, cell).build());
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell cell) {
        return Skirmish.spec(id, side, HP, cell).saveBonuses(Map.of(Ability.DEX, NEVER, Ability.WIS, NEVER)).spellcasting(new SpellcastingSpec(
                Ability.INT, List.of(new SpellcastingSpec.Slot(1, 1), new SpellcastingSpec.Slot(3, 1), new SpellcastingSpec.Slot(4, 1)),
                List.of(SpellCatalog.FIRE_BOLT), List.of(FIREBALL, SpellCatalog.HYPNOTIC_PATTERN, SpellCatalog.BLESS), false))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.SORCERY, 2)));
    }

    /** 20 ft past the ogre: him it reaches, and not the fighter before him. What it costs and what is told of it are a cast's. */
    @Test
    void itReachesTheOgreAndNotTheFighter() {
        Skirmish skirmish = Skirmish.on(Grid.open(30, 12), mage, fighter, ogre);
        TurnApi turn = skirmish.turnOf(mage, SPEED);
        assertThat(turn.castSpellAt(FIREBALL, at(19, 5), 4, false)).hasValue(BLAST);
        assertThat(List.of(ogre.hp(), fighter.hp())).containsExactly(HP - BLAST, HP);
        assertThat(skirmish.events()).containsExactly(new CombatEvent.SpellCast("mage", "Fireball", 4, 1, BLAST, BLAST, 0));
        assertThat(turn.resources().action()).isFalse();
        assertThat(turn.castSpellAt(FIREBALL, at(19, 5), 3, false)).as("no second action").isEmpty();
    }

    @Test
    void aFriendThatStandsThereIsCaughtAsEver() {
        Skirmish skirmish = Skirmish.on(Grid.open(30, 12), mage, fighter, ogre);
        assertThat(skirmish.turnOf(mage, SPEED).castSpellAt(FIREBALL, at(18, 5), null, false)).hasValue(BLAST);
        assertThat(skirmish.of(CaughtFriends.class)).containsExactly(new CaughtFriends("mage", "Fireball", 1, BLAST, BLAST));
    }

    /** Out of range, off the field, in a wall, where it reaches no opponent. Nothing is spent. */
    @ParameterizedTest
    @CsvSource({"33, 5", "19, -1", "19, 6", "20, 5"})
    void somePlacesAreNone(int x, int y) {
        Combatant near = creature("ogre", Side.ENEMY, at(x == 33 ? 30 : 15, 5));
        Skirmish skirmish = Skirmish.on(Grid.builder(40, 12).wall(at(19, 6)).build(), mage, fighter, near);
        TurnApi turn = skirmish.turnOf(mage, SPEED);
        assertThat(turn.castSpellAt(FIREBALL, at(x, y), 3, false)).isEmpty();
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.castSpellAt(FIREBALL, at(x == 33 ? 32 : 19, 5), 3, false)).as("the slot is there still, and next to it is one").hasValue(BLAST);
    }

    /** Only an area has a point. */
    @Test
    void aSpellWithoutAnAreaHasNoPoint() {
        TurnApi turn = Skirmish.on(Grid.open(30, 12), mage, fighter, ogre).turnOf(mage, SPEED);
        assertThat(turn.castSpellAt(SpellCatalog.FIRE_BOLT, ogre.position(), 0, false)).isEmpty();
        assertThat(turn.castSpellAt(SpellCatalog.BLESS, fighter.position(), 1, false)).isEmpty();
        assertThat(turn.resources().action()).isTrue();
    }

    /** Whom it is charmed by it does not aim at; beside that one it may, and catches it. */
    @Test
    void notAtACharmer() {
        mage.applyEffect(EffectSpec.of(ogre.id(), "Charm", Ending.OPEN, Condition.CHARMED));
        TurnApi turn = Skirmish.on(Grid.open(30, 12), mage, ogre).turnOf(mage, SPEED);
        assertThat(turn.castSpellAt(FIREBALL, ogre.position(), 3, false)).isEmpty();
        assertThat(turn.castSpellAt(FIREBALL, at(16, 5), 3, false)).hasValue(BLAST);
    }

    @Test
    void quickenedItTakesTheBonusActionAndTwoSorceryPoints() {
        TurnApi turn = Skirmish.on(Grid.open(30, 12), mage, fighter, ogre).turnOf(mage, SPEED);
        assertThat(turn.castSpellAt(FIREBALL, at(19, 5), 3, true)).hasValue(BLAST);
        assertThat(List.of(turn.resources().action(), turn.resources().bonus())).containsExactly(true, false);
        assertThat(mage.resourceCount(ResourceIds.SORCERY)).isZero();
    }

    @Test
    void whoeverCannotActDoesNotCast() {
        mage.applyEffect(EffectSpec.of(ogre.id(), "Stun", Ending.OPEN, Condition.STUNNED));
        OptionalInt dealt = Skirmish.on(Grid.open(30, 12), mage, fighter, ogre).turnOf(mage, SPEED).castSpellAt(FIREBALL, at(19, 5), 3, false);
        assertThat(dealt).isEmpty();
        assertThat(ogre.hp()).isEqualTo(HP);
    }

    // ---- whom a spell could catch, wherever it is aimed ------------------------------------------

    /** All that are open to it, near or far. An evoker takes four others out of it, those with the fewest Hit Points, and never itself. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anEvokerNeedsToSpareOnlyWhomItCannotTakeOut(boolean sculpts) {
        CombatantSpec.Builder caster = spec("caster", Side.PARTY, at(2, 5));
        FeatureFactory sculpt = FeatureFactory.shared(new SculptSpellsFeature(SpellCatalog.EVOCATIONS_WITH_AN_AREA));
        Combatant evoker = new Combatant(caster.features(sculpts ? List.of(sculpt) : List.of()).build());
        Combatant[] all = {evoker, creature("f1", Side.PARTY, at(9, 5)), creature("f2", Side.PARTY, at(29, 5)), creature("f3", Side.PARTY, at(9, 7)),
            creature("f4", Side.PARTY, at(9, 9)), creature("f5", Side.PARTY, at(9, 11)), ogre};
        for (int i = 2; i < 6; i++) {
            all[i].takeDamage(i);
        }
        Caught caught = Skirmish.on(Grid.open(30, 12), all).turnOf(evoker, SPEED).openTo(FIREBALL);
        assertThat(caught.victims()).containsExactly(ogre);
        assertThat(caught.friends()).containsExactlyInAnyOrderElementsOf(sculpts ? List.of(evoker, all[1]) : List.of(all).subList(0, 6));
    }
}
