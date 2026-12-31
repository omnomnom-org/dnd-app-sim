package org.omnomnom.dnd.sim.domain.opt.campaign;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/** What a short rest gives back between the fights of an adventuring day. */
class CampaignTest {

    @Test
    void aShortRestHealsTheFractionOfTheMaximumRoundedDown() {
        // Half of 27 is 13.5: 13 back, not 14.
        assertThat(Campaign.shortRestHeal(27, 0.5)).isEqualTo(13);
        assertThat(Campaign.shortRestHeal(28, 0.5)).isEqualTo(14);
        assertThat(Campaign.shortRestHeal(45, 0.3)).isEqualTo(13);
        assertThat(Campaign.shortRestHeal(1, Campaign.DEFAULT_SHORT_REST_HEAL_FRACTION)).isZero();
    }

    @Test
    void aShortRestWithNoFractionOrAllOfItHealsNothingOrEverything() {
        assertThat(Campaign.shortRestHeal(27, 0)).isZero();
        assertThat(Campaign.shortRestHeal(27, 1)).isEqualTo(27);
    }
}
