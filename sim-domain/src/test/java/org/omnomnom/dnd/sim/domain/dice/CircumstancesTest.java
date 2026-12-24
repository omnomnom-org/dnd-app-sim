package org.omnomnom.dnd.sim.domain.dice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** One Advantage and one Disadvantage make a plain roll, however many there are of each and in whatever order. */
class CircumstancesTest {

    private static final Circumstances FOR = Circumstances.advantageIf(true);
    private static final Circumstances AGAINST = Circumstances.disadvantageIf(true);

    @Test
    void aSourceThatDoesNotHoldBringsNothing() {
        assertThat(Circumstances.advantageIf(false)).isEqualTo(Circumstances.NONE);
        assertThat(Circumstances.disadvantageIf(false)).isEqualTo(Circumstances.NONE);
        assertThat(Circumstances.NONE.net()).isEqualTo(Advantage.NORMAL);
    }

    @Test
    void oneSideAloneDecidesTheRoll() {
        assertThat(FOR.and(Circumstances.NONE).and(FOR).net()).isEqualTo(Advantage.ADVANTAGE);
        assertThat(AGAINST.and(AGAINST).net()).isEqualTo(Advantage.DISADVANTAGE);
    }

    @Test
    void twoOfOneAgainstOneOfTheOtherIsStillAPlainRoll() {
        assertThat(FOR.and(AGAINST).and(FOR).net()).isEqualTo(Advantage.NORMAL);
        assertThat(FOR.and(AGAINST).and(AGAINST).net()).isEqualTo(Advantage.NORMAL);
        assertThat(FOR.and(FOR.and(AGAINST)).net()).isEqualTo(Advantage.NORMAL);
    }
}
