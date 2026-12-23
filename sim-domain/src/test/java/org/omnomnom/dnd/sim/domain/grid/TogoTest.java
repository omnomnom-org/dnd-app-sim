package org.omnomnom.dnd.sim.domain.grid;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** What a search for the walk still to do hands back: {@link Togo.Found} goes by the cells it holds, not by its array. */
class TogoTest {

    @Test
    void whatWasFoundIsEqualByTheCellsItHoldsAndTheAnswerAboutTheFence() {
        Togo.Found found = new Togo.Found(new int[] {4, 9}, true);

        assertThat(found)
                .isEqualTo(new Togo.Found(new int[] {4, 9}, true))
                .hasSameHashCodeAs(new Togo.Found(new int[] {4, 9}, true))
                .isNotEqualTo(new Togo.Found(new int[] {4, 9}, false))
                .isNotEqualTo(new Togo.Found(new int[] {9, 4}, true))
                .isNotEqualTo(new Togo.Found(new int[] {4}, true))
                .isNotEqualTo("Found[nearest=[4, 9], fenced=true]")
                .hasToString("Found[nearest=[4, 9], fenced=true]");
        assertThat(found.hashCode())
                .isNotEqualTo(new Togo.Found(new int[] {4, 9}, false).hashCode())
                .isNotEqualTo(new Togo.Found(new int[] {9, 4}, true).hashCode());
        assertThat(new Togo.Found(new int[0], false)).hasToString("Found[nearest=[], fenced=false]");
    }

    @Test
    void aSearchAnswersWithTheCellsNearestAGoalAndWhetherItStoodBesideTheFence() {
        Grid grid = Grid.open(5, 1);
        Patch whole = Passage.builder(grid).build().patch(0, 0, 5, 1);
        whole.fence(grid);
        boolean[] wanted = new boolean[whole.size()];
        wanted[whole.index(0, 0)] = true;
        wanted[whole.index(1, 0)] = true;

        Togo.Found found = Togo.nearest(whole, new int[] {whole.index(4, 0)}, wanted);

        assertThat(found).isEqualTo(new Togo.Found(new int[] {whole.index(1, 0)}, false));
    }
}
