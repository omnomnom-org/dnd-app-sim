package org.omnomnom.dnd.sim.domain.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Regeneration;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.SaveAction;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Shape;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;

/** The save actions a transcription carries, and the seed columns of a row that forces a saving throw. */
class MonsterMechanicsTest {

    private static final SaveAction FIRE_BREATH =
            new SaveAction("action", "Fire Breath", Shape.CONE, 30, 0, 0, true, List.of(), false, false, List.of(), null);

    @Test
    void aStatBlockWithNothingTranscribedHasNoSaveActions() {
        assertThat(MonsterMechanics.NONE.saveActions()).isEmpty();
    }

    @Test
    void theShorterConstructorsLeaveTheSaveActionsEmpty() {
        MonsterMechanics withoutTrait =
                new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of());
        MonsterMechanics withTrait = new MonsterMechanics(
                List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(), new Regeneration(10, List.of()), List.of());

        assertThat(withoutTrait.saveActions()).isEmpty();
        assertThat(withTrait.saveActions()).isEmpty();
        assertThat(withTrait.regeneration()).isEqualTo(new Regeneration(10, List.of()));
    }

    @Test
    void carriesItsSaveActionsInOrder() {
        SaveAction tail = new SaveAction(
                "bonus-action", "Tail Sweep", Shape.SINGLE, 0, 0, 10, false, List.of(), false, false, List.of("prone"), null);
        MonsterMechanics mechanics = new MonsterMechanics(
                List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(), null, List.of(), List.of(FIRE_BREATH, tail));

        assertThat(mechanics.saveActions()).containsExactly(FIRE_BREATH, tail);
    }

    @Test
    void itsListsCannotBeChangedAfterwards() {
        List<SaveAction> given = new ArrayList<>(List.of(FIRE_BREATH));
        MonsterMechanics mechanics = new MonsterMechanics(
                List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(), null, List.of(), given);
        given.clear();
        assertThat(mechanics.saveActions()).containsExactly(FIRE_BREATH);
        List<SaveAction> held = mechanics.saveActions();
        assertThatThrownBy(() -> held.add(FIRE_BREATH)).isInstanceOf(UnsupportedOperationException.class);

        List<Integer> positions = new ArrayList<>(List.of(1));
        List<String> riders = new ArrayList<>(List.of("prone"));
        SaveAction swallow = new SaveAction("action", "Swallow", null, 0, 0, 0, false, positions, false, false, riders, "grappled");
        positions.clear();
        riders.clear();
        assertThat(swallow.conditionalDamage()).containsExactly(1);
        assertThat(swallow.riders()).containsExactly("prone");
        List<String> heldRiders = swallow.riders();
        assertThatThrownBy(() -> heldRiders.add("other")).isInstanceOf(UnsupportedOperationException.class);
        List<Integer> heldPositions = swallow.conditionalDamage();
        assertThatThrownBy(() -> heldPositions.add(0)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void anActionRowBuiltWithoutThemForcesNoSaveAndIsAtWill() {
        ActionRow rend = new ActionRow(1, "action", "Rend", "melee", 7, 10, null, null);
        assertThat(rend.saveAbilityID()).isNull();
        assertThat(rend.saveDc()).isNull();
        assertThat(rend.rechargeMin()).isNull();
        assertThat(rend.usesPerDay()).isNull();
        assertThat(rend).isEqualTo(new ActionRow(1, "action", "Rend", "melee", 7, 10, null, null, null, null, null, null));
    }
}
