package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Hypnotic Pattern by its text: a creature that fails its save is Incapacitated with a Speed of 0 for the duration,
 * repeats no save, and is freed by any damage it takes.
 */
class HypnoticPatternTest {

    private static final Grid OPEN = Grid.open(30, 12);
    private static final String TURN_ENDS = "tick";
    private static final int SPEED = 30;
    private static final int NEVER = -1000;
    private static final String WIZARD = "wizard";

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    private static Combatant wizardAt(Cell at) {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(2, 4), new SpellcastingSpec.Slot(3, 4)),
                List.of(SpellCatalog.FIRE_BOLT), List.of(SpellCatalog.HYPNOTIC_PATTERN, SpellCatalog.HOLD_PERSON), false);
        return new Combatant(Skirmish.spec(WIZARD, Side.PARTY, 60, at).spellcasting(casting).build());
    }

    /** A creature of 200 Hit Points that never makes a Wisdom save. */
    private static CombatantSpec.Builder victim(String id, Cell at) {
        return Skirmish.spec(id, Side.ENEMY, 200, at).saveBonuses(Map.of(Ability.WIS, NEVER));
    }

    /** A wizard and two creatures under its pattern. */
    private record Scene(Skirmish skirmish, Combatant wizard, Combatant first, Combatant second) {

        DamageApplier applier() {
            return skirmish.applier();
        }

        void endTurnOfFirst() {
            skirmish.effects().endOfTurnOf(first, TURN_ENDS);
        }
    }

    private static Scene patterned(CombatantSpec.Builder firstSpec) {
        Combatant wizard = wizardAt(at(2, 5));
        Combatant first = new Combatant(firstSpec.build());
        Combatant second = new Combatant(victim("second", at(13, 5)).build());
        Skirmish skirmish = Skirmish.on(OPEN, wizard, first, second);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, first);
        assertThat(Conditions.canAct(first)).isFalse();
        assertThat(Conditions.canAct(second)).isFalse();
        return new Scene(skirmish, wizard, first, second);
    }

    private static Scene patterned() {
        return patterned(victim("first", at(12, 5)));
    }

    @Test
    void theSpellOfTheCatalogHasNoRepeatSaveEndsOnDamageAndStopsMovement() {
        SpellKind.Control pattern = (SpellKind.Control) SpellCatalog.HYPNOTIC_PATTERN.kind();
        SpellKind.Control hold = (SpellKind.Control) SpellCatalog.HOLD_PERSON.kind();

        assertThat(pattern.repeatSaveEndsEffect()).isFalse();
        assertThat(pattern.endsOnDamage()).isTrue();
        assertThat(pattern.speedZero()).isTrue();
        assertThat(hold.repeatSaveEndsEffect()).isTrue();
        assertThat(hold.endsOnDamage()).isFalse();
        assertThat(hold.speedZero()).isFalse();
    }

    @Test
    void noSaveIsRepeatedAtTheEndOfAVictimsTurnsAndTheEffectLastsItsTenRounds() {
        Scene scene = patterned();

        // Nine turns pass and the creature is still held.
        for (int turn = 0; turn < 9; turn++) {
            scene.endTurnOfFirst();
        }
        assertThat(Conditions.canAct(scene.first())).isFalse();
        assertThat(scene.first().heldUntilDamaged()).isTrue();

        scene.endTurnOfFirst();
        assertThat(scene.skirmish().of(CombatEvent.ConditionChange.class)).last().isEqualTo(CombatEvent.ConditionChange.lost(
                scene.first().id(), Condition.INCAPACITATED, WIZARD, CombatEvent.ConditionChange.ENDED));
        // Nothing was drawn from the stream its saves would have come from.
        assertThat(scene.skirmish().ctx().rng().next(TURN_ENDS)).isEqualTo(new LabeledRandom(Skirmish.SEED).next(TURN_ENDS));
        assertThat(Conditions.canAct(scene.first())).isTrue();
        assertThat(scene.first().heldUntilDamaged()).isFalse();
    }

    @Test
    void onePointOfDamageFreesTheCreatureThatTakesItAndNoOther() {
        Scene scene = patterned();

        scene.applier().deal(scene.wizard(), scene.first(), Damage.of(DamageType.FORCE, 1));

        assertThat(Conditions.canAct(scene.first())).isTrue();
        assertThat(scene.first().hasCondition(Condition.INCAPACITATED)).isFalse();
        assertThat(Conditions.canAct(scene.second())).isFalse();
        assertThat(scene.wizard().concentratingOn()).isEqualTo("hypnotic-pattern");
        assertThat(scene.skirmish().of(CombatEvent.ConcentrationBroken.class)).isEmpty();
    }

    /** The text has it end "if someone else uses an action to shake the creature out of its stupor" too: that is not played yet. */
    @Test
    void nobodyShakesACreatureOutOfIt() {
        Scene scene = patterned();
        Combatant friend = Skirmish.foe("friend", at(11, 5));

        TurnApi turn = Skirmish.on(OPEN, scene.wizard(), scene.first(), scene.second(), friend).turnOf(friend, SPEED);

        assertThat(scene.first().canBeWoken()).isFalse();
        assertThat(turn.wake(scene.first())).isFalse();
        assertThat(turn.resources().action()).isTrue();
        assertThat(Conditions.canAct(scene.first())).isFalse();
    }

    @Test
    void damageThatTheCreaturesImmunityReducesToNothingDoesNotFreeIt() {
        Scene scene = patterned(victim("first", at(12, 5)).damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)));

        assertThat(scene.skirmish().turnOf(scene.wizard(), SPEED).castSpell(SpellCatalog.FIRE_BOLT, scene.first())).hasValue(0);

        assertThat(scene.first().hp()).isEqualTo(scene.first().maxHp());
        assertThat(Conditions.canAct(scene.first())).isFalse();
    }

    @Test
    void damageThatTemporaryHitPointsSoakUpFreesItAllTheSame() {
        Scene scene = patterned();
        scene.first().grantTempHp(10);

        scene.applier().deal(scene.wizard(), scene.first(), Damage.of(DamageType.FORCE, 4));

        assertThat(scene.first().hp()).isEqualTo(scene.first().maxHp());
        assertThat(Conditions.canAct(scene.first())).isTrue();
    }

    @Test
    void theSpeedOfACreatureUnderThePatternIsZeroUntilItIsFreed() {
        Scene scene = patterned();
        Combatant incapacitatedOnly = new Combatant(victim("other", at(20, 5)).build());
        incapacitatedOnly.applyEffect(EffectSpec.of(WIZARD, "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED));

        assertThat(Conditions.effectiveSpeedFt(scene.first())).isZero();
        // The condition alone does not stop a creature's movement: the spell says so of itself.
        assertThat(Conditions.effectiveSpeedFt(incapacitatedOnly)).isEqualTo(SPEED);

        scene.applier().deal(scene.wizard(), scene.first(), Damage.of(DamageType.FORCE, 1));

        assertThat(Conditions.effectiveSpeedFt(scene.first())).isEqualTo(SPEED);
    }

    @Test
    void whenDamageFreesTheLastCreatureThePatternHeldItsCasterIsNoLongerConcentrating() {
        Scene scene = patterned();

        scene.applier().deal(scene.wizard(), scene.first(), Damage.of(DamageType.FORCE, 1));
        scene.applier().deal(scene.wizard(), scene.second(), Damage.of(DamageType.FORCE, 1));

        assertThat(scene.wizard().concentratingOn()).isNull();
        assertThat(scene.skirmish().of(CombatEvent.ConcentrationBroken.class)).isEmpty();
    }

    @Test
    void aCreatureHeldByHoldPersonIsNotFreedByDamage() {
        Combatant wizard = wizardAt(at(2, 5));
        Combatant held = new Combatant(victim("held", at(8, 5)).build());
        Skirmish skirmish = Skirmish.on(OPEN, wizard, held);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, held);
        assertThat(held.hasCondition(Condition.PARALYZED)).isTrue();

        skirmish.applier().deal(wizard, held, Damage.of(DamageType.FORCE, 5));

        assertThat(held.hasCondition(Condition.PARALYZED)).isTrue();
        assertThat(held.heldUntilDamaged()).isFalse();
    }
}
