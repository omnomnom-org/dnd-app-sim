package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.build.AbilityProgression;
import org.omnomnom.dnd.sim.domain.content.build.Background;
import org.omnomnom.dnd.sim.domain.content.build.BackgroundChoice;
import org.omnomnom.dnd.sim.domain.content.build.Feat;
import org.omnomnom.dnd.sim.domain.content.build.FeatChoice;
import org.omnomnom.dnd.sim.domain.content.build.FeatChoices;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** The parts of the check and of the report on named feats that no request can tell apart today. */
class HeroFeatChecksTest {

    @Test
    void thePrerequisitesAreHeldAgainstTheScoresOfTheHerosRole() {
        PartyMemberSpec.Hero burst = new PartyMemberSpec.Hero(
                null, null, 5, Role.BURST, null, GenomeInput.of(BuildClass.SORCERER));

        // Dexterity 14 of the role, not the 13 of the standard sorcerer.
        assertThat(HeroFeatCheck.scores(burst, BuildClass.SORCERER, "party[0]"))
                .isEqualTo(AbilityScores.of(8, 14, 13, 10, 12, 15));
    }

    @Test
    void theBackgroundOfTheAnswerHasWhatWentUpAndNotWhatWasAsked() {
        BackgroundChoice soldier = new BackgroundChoice(Background.SOLDIER, List.of(Ability.STR, Ability.STR, Ability.CON));
        ClassInfo fighter = new ClassInfo("fighter", 10, List.of(), List.of(4), ClassTraining.EVERYTHING, Map.of());
        List<AbilityProgression.Step> steps = AbilityProgression
                .walk(AbilityScores.of(19, 10, 10, 10, 10, 10), new FeatChoices(soldier, List.of()), fighter, 1)
                .steps();

        assertThat(FeatReport.raisedByBackground(soldier, false, steps)).containsExactly(Ability.STR, Ability.CON);
        assertThat(FeatReport.raisedByBackground(soldier, true, List.of()))
                .containsExactly(Ability.STR, Ability.STR, Ability.CON);
    }

    @ParameterizedTest
    @CsvSource({"BACKGROUND, , 20", "CLASS, ABILITY_SCORE_IMPROVEMENT, 20", "CLASS, BOON_OF_FATE, 30"})
    void anIncreaseThatWasLostStopsAtTheMaximumOfItsFeat(FeatChoice.Source from, Feat feat, int most) {
        AbilityProgression.Step step = new AbilityProgression.Step(
                from, null, feat, null, List.of(), 1, AbilityScores.of(30, 10, 10, 10, 10, 10));

        assertThat(FeatReport.most(step)).isEqualTo(most);
    }
}
