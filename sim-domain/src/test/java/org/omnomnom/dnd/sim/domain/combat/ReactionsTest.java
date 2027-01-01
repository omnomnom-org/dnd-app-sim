package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.foe;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.hero;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/** One reaction a round for each creature: spent when used, back at the start of the creature's own turn. */
class ReactionsTest {

    @Test
    void everyCreatureStartsAFightWithItsReaction() {
        Reactions reactions = new Reactions();

        assertThat(reactions.available(hero("a", 10, at(0, 0)))).isTrue();
        assertThat(reactions.available(foe("b", at(1, 0)))).isTrue();
    }

    @Test
    void aReactionIsSpentByTheCreatureThatUsesItAndNoOther() {
        Reactions reactions = new Reactions();
        Combatant spender = foe("spender", at(0, 0));
        Combatant other = foe("other", at(1, 0));

        reactions.spend(spender);

        assertThat(reactions.available(spender)).isFalse();
        assertThat(reactions.available(other)).isTrue();
    }

    @Test
    void aReactionCannotBeSpentTwiceInARound() {
        Reactions reactions = new Reactions();
        Combatant spender = foe("spender", at(0, 0));
        reactions.spend(spender);

        assertThatThrownBy(() -> reactions.spend(spender))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("spender");
        assertThat(reactions.available(spender)).isFalse();
    }

    @Test
    void theListenerHearsEachReactionThatIsSpentAndNoneThatIsRefused() {
        List<String> heard = new ArrayList<>();
        Reactions reactions = new Reactions(heard::add);
        Combatant spender = foe("spender", at(0, 0));
        reactions.spend(spender);

        assertThatThrownBy(() -> reactions.spend(spender)).isInstanceOf(IllegalStateException.class);
        assertThat(heard).containsExactly("spender");
    }

    @Test
    void theReactionIsBackAtTheStartOfTheCreaturesOwnTurnAndNotOfAnothers() {
        Reactions reactions = new Reactions();
        Combatant spender = foe("spender", at(0, 0));
        Combatant other = foe("other", at(1, 0));
        reactions.spend(spender);

        reactions.startTurnOf(other);
        assertThat(reactions.available(spender)).isFalse();

        reactions.startTurnOf(spender);
        assertThat(reactions.available(spender)).isTrue();
        reactions.spend(spender);
        assertThat(reactions.available(spender)).isFalse();
    }

    @Test
    void aTurnStartingWithTheReactionUnspentChangesNothing() {
        Reactions reactions = new Reactions();
        Combatant creature = foe("creature", at(0, 0));

        reactions.startTurnOf(creature);

        assertThat(reactions.available(creature)).isTrue();
    }
}
