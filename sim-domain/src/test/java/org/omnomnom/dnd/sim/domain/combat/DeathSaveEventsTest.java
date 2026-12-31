package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import tools.jackson.databind.ObjectMapper;

/**
 * The log says when a creature at 0 Hit Points fails a death save because it took damage, so that whoever replays a
 * log can count a creature's failures: one {@code DeathSave} with the cause {@code damage} and no roll for each
 * failure, after whatever dealt the damage and before the {@code Death} if it kills.
 */
class DeathSaveEventsTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final String BREATH = "Breath";
    private static final String DRAGON = "dragon";
    private static final String DOWN = "down";
    private static final String UP = "up";

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    /** A cone of 30 ft for a fixed 20 Fire damage against a Dexterity save nobody here makes, at will, an action. */
    private static SaveAction fireBreath() {
        return new SaveAction(BREATH, SaveAction.Cost.ACTION, new Area.Cone(30), Ability.DEX, 15, Dice.of(0, 1, 20), DamageType.FIRE,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
    }

    private static Combatant dragonAt(Cell at) {
        return new Combatant(Skirmish.spec(DRAGON, Side.ENEMY, 300, at).saveActions(List.of(fireBreath())).build());
    }

    private static Combatant standing(Cell at) {
        return new Combatant(Skirmish.spec(UP, Side.PARTY, 500, at).saveBonuses(Map.of(Ability.DEX, -1000)).build());
    }

    /** A creature of the party at 0 Hit Points, not stable, so that it rolls its own death saves as well. */
    private static Combatant dying(Cell at, int maxHp) {
        Combatant c = new Combatant(Skirmish.spec(DOWN, Side.PARTY, maxHp, at).build());
        c.setHp(0);
        return c;
    }

    @Test
    void damageAtZeroHitPointsLogsADeathSaveFailedWithoutARoll() {
        Combatant dragon = dragonAt(at(5, 5));
        Combatant down = dying(at(8, 5), 100);
        Skirmish skirmish = Skirmish.on(OPEN, dragon, standing(at(7, 5)), down);

        skirmish.turnOf(dragon, SPEED).useSaveAction(fireBreath(), at(7, 5));

        CombatEvent.DeathSave failed = CombatEvent.DeathSave.failedByDamage(DOWN);
        assertThat(failed).isEqualTo(new CombatEvent.DeathSave(DOWN, 0, false, CombatEvent.DeathSave.DAMAGE, null));
        assertThat(skirmish.of(CombatEvent.DeathSave.class)).containsExactly(failed);
        assertThat(down.deathFailures()).isEqualTo(1);
        // Like everything else the damage caused, it is in the log before the event of the action that dealt it.
        assertThat(skirmish.events()).containsSubsequence(failed, new CombatEvent.AbilityUse(DRAGON, BREATH, "action", 1, 20, 20));
    }

    @Test
    void damageThatKillsAtZeroHitPointsLogsTheFailureAndThenTheDeath() {
        Combatant dragon = dragonAt(at(5, 5));
        // 20 damage is its Hit Point maximum and more: it dies of this one.
        Combatant down = dying(at(8, 5), 15);
        Skirmish skirmish = Skirmish.on(OPEN, dragon, standing(at(7, 5)), down);

        skirmish.turnOf(dragon, SPEED).useSaveAction(fireBreath(), at(7, 5));

        assertThat(down.dead()).isTrue();
        assertThat(skirmish.events()).containsSubsequence(CombatEvent.DeathSave.failedByDamage(DOWN), new CombatEvent.Death(DOWN));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, 1, 2})
    void oneEventIsLoggedForEachFailureTheDamageCost(int failures) {
        // A critical hit on a creature at 0 Hit Points costs two death saves; damage to a conscious creature none.
        Combatant dragon = dragonAt(at(5, 5));
        Combatant down = dying(at(8, 5), 100);
        Skirmish skirmish = Skirmish.on(OPEN, dragon, down);
        DamageApplier applier = skirmish.applier();

        applier.settle(dragon, down, new DamageApplier.Landed(false, new DamageOutcome(0, 0, false, false, failures), 7, 0, List.of()));

        assertThat(skirmish.events()).isEqualTo(Collections.nCopies(failures, CombatEvent.DeathSave.failedByDamage(DOWN)));
    }

    @Test
    void aRolledDeathSaveNamesNoCauseAndShowsItsRoll() {
        Combatant down = dying(at(8, 5), 100);
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(down, standing(at(7, 5)), dragonAt(at(20, 5))), new LabeledRandom(11))
                .policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();

        fight.runRound();

        List<CombatEvent.DeathSave> saves = log.of(CombatEvent.DeathSave.class);
        assertThat(saves).hasSize(1);
        assertThat(saves.get(0).cause()).isNull();
        assertThat(saves.get(0).d20()).isBetween(1, 20);
        assertThat(saves.get(0)).isEqualTo(CombatEvent.DeathSave.rolled(DOWN, saves.get(0).d20(), saves.get(0).success()));
    }

    /**
     * What a reader of the log makes of a creature's failed death saves. A rolled 1 is two failures and every other
     * death save that did not succeed is one, whether it was rolled or came of damage. The count starts again when
     * the creature gets up: a rolled 20 puts it back on 1 Hit Point, and whenever it falls anew it starts from none.
     */
    private static int failuresReadFrom(List<CombatEvent> events, String id) {
        int failures = 0;
        for (CombatEvent event : events) {
            if (event instanceof CombatEvent.Down fell && fell.id().equals(id)) {
                failures = 0;
            } else if (event instanceof CombatEvent.DeathSave save && save.id().equals(id)) {
                failures = save.d20() == 20 ? 0 : failures + failuresOf(save);
            }
        }
        return failures;
    }

    private static int failuresOf(CombatEvent.DeathSave save) {
        if (save.success()) {
            return 0;
        }
        return save.d20() == 1 ? 2 : 1;
    }

    /**
     * A reader of the log counts what the engine counts. Over three rounds in which a creature lies at 0 Hit Points
     * in a dragon's breath and rolls its own saves between, until it dies of them or a 20 gets it up and the breath
     * drops it again.
     */
    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 4, 5, 6, 7, 8})
    void theFailuresOfACreatureCanBeCountedFromTheLog(long seed) {
        Combatant down = dying(at(8, 5), 100);
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(down, standing(at(7, 5)), dragonAt(at(5, 5))), new LabeledRandom(seed))
                .policyFor(c -> c.id().equals(DRAGON) ? api -> api.useSaveAction(fireBreath(), at(7, 5)) : TurnPolicy.IDLE)
                .sink(log).build();
        fight.rollInitiative();

        for (int round = 0; round < 3; round++) {
            fight.runRound();
        }

        assertThat(log.of(CombatEvent.DeathSave.class)).filteredOn(save -> save.cause() != null).isNotEmpty();
        assertThat(log.of(CombatEvent.DeathSave.class)).filteredOn(save -> save.cause() == null).isNotEmpty();
        assertThat(failuresReadFrom(log.events(), DOWN)).isEqualTo(down.deathFailures());
        assertThat(log.of(CombatEvent.Death.class)).hasSize(down.dead() ? 1 : 0);
    }

    @Test
    void theJsonOfADeathSaveHasACauseOnlyWhenDamageCausedItAndABonusOnlyWhenThereWasOne() {
        ObjectMapper mapper = new ObjectMapper();

        assertThat(EventJson.toJson(mapper, CombatEvent.DeathSave.failedByDamage(DOWN)))
                .isEqualTo(mapper.readTree("{\"kind\":\"deathSave\",\"id\":\"down\",\"d20\":0,\"success\":false,\"cause\":\"damage\"}"));
        assertThat(EventJson.toJson(mapper, CombatEvent.DeathSave.rolled(DOWN, 7, false)))
                .isEqualTo(mapper.readTree("{\"kind\":\"deathSave\",\"id\":\"down\",\"d20\":7,\"success\":false}"));
        assertThat(EventJson.toJson(mapper, CombatEvent.DeathSave.rolled(DOWN, 7, 9, true)))
                .isEqualTo(mapper.readTree("{\"kind\":\"deathSave\",\"id\":\"down\",\"d20\":7,\"success\":true,\"bonus\":9}"));
    }
}
