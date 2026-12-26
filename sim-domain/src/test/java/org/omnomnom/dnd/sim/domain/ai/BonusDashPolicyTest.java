package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** When a creature that may Dash for a Bonus Action does: alone, and to strike in the same turn. Everybody here has a Speed of 30 ft. */
class BonusDashPolicyTest {

    private static final int AC = 15;
    private static final int STURDY = 1000;
    private static final Grid FIELD = Grid.open(40, 20);
    private static final String MOVER = "mover";
    private static final String BRUTE = "brute";
    private static final String FRIEND = "friend";
    private static final String BONUS_ACTION = "bonus-action";
    private static final AttackProfile SWORD = SureBlow.even(AC, "Sword", AttackKind.MELEE, 10, DamageType.SLASHING).reachFt(5).build();

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, AttackProfile... attacks) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, STURDY).position(at).attacks(List.of(attacks));
    }

    private static Combatant brute(Cell at) {
        return new Combatant(spec(BRUTE, Side.ENEMY, at, SWORD).build());
    }

    /** One round in which {@code actor} is played by the policy and everybody else stands still. */
    private static EventLog turn(Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, all, new LabeledRandom(7))
                .policyFor(c -> c == actor ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    private static Combatant monk(Cell at, boolean dashes) {
        return new Combatant(spec(MOVER, Side.PARTY, at, SWORD).features(List.of(() -> new CunningActionFeature(dashes))).build());
    }

    @Test
    void aMonkAloneDashesForItsBonusActionAndStrikesInTheSameTurn() {
        Combatant monk = monk(at(10, 10), true);
        EventLog log = turn(monk, brute(at(19, 10)));
        assertThat(log.of(CombatEvent.Dash.class)).containsExactly(new CombatEvent.Dash(MOVER, BONUS_ACTION));
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
    }

    /** The one it would rather have, for its wounds, is too far off for a move and a Dash. */
    @Test
    void itDashesForAnotherWhereItDoesNotGetToTheOneItWants() {
        Combatant wounded = new Combatant(spec("wounded", Side.ENEMY, at(30, 10), SWORD).build());
        CombatantTestAccess.setHp(wounded, 100);
        EventLog log = turn(monk(at(10, 10), true), wounded, brute(at(19, 10)));
        assertThat(log.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::target).containsExactly(BRUTE);
    }

    /** Within a move it walks; past a move and a Dash it would strike nobody. */
    @ParameterizedTest
    @ValueSource(ints = {17, 24})
    void itDoesNotDashWhereItNeedNotOrWhereItWouldStrikeNobody(int x) {
        assertThat(turn(monk(at(10, 10), true), brute(at(x, 10))).of(CombatEvent.Dash.class)).doesNotContain(new CombatEvent.Dash(MOVER, BONUS_ACTION));
    }

    @Test
    void withAFriendStandingItGoesAtItsFriendsPace() {
        Combatant friend = new Combatant(spec(FRIEND, Side.PARTY, at(9, 9), SWORD).build());
        assertThat(turn(monk(at(10, 10), true), friend, brute(at(19, 10))).of(CombatEvent.Dash.class)).isEmpty();
        CombatantTestAccess.setHp(friend, 0);
        assertThat(turn(monk(at(10, 10), true), friend, brute(at(19, 10))).of(CombatEvent.Dash.class)).hasSize(1);
    }

    @Test
    void oneThatOnlyDisengagesForItsBonusActionDoesNotDash() {
        assertThat(turn(monk(at(10, 10), false), brute(at(19, 10))).of(CombatEvent.Dash.class)).isEmpty();
    }
}
