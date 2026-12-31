package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** A spell that changes the ground: what its cast lays, and how long it lies. */
class SpikeGrowthTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final Cell CENTRE = at(10, 5);
    /** 20 feet about the centre: nine squares across and nine down. */
    private static final int CELLS = 81;

    private static Combatant druid() {
        return new Combatant(Skirmish.spec("druid", Side.PARTY, 40, at(2, 5))
                .spellcasting(new SpellcastingSpec(Ability.WIS,
                        List.of(new SpellcastingSpec.Slot(1, 1), new SpellcastingSpec.Slot(2, 1)), List.of(),
                        List.of(SpellCatalog.SPIKE_GROWTH, SpellCatalog.ENTANGLE), false))
                .build());
    }

    private static Skirmish cast(Combatant druid, Combatant... others) {
        Combatant[] all = new Combatant[others.length + 1];
        all[0] = druid;
        System.arraycopy(others, 0, all, 1, others.length);
        Skirmish fight = Skirmish.on(OPEN, all);
        assertThat(fight.turnOf(druid, 0).castSpellAt(SpellCatalog.SPIKE_GROWTH, CENTRE, 2, false)).isPresent();
        return fight;
    }

    @Test
    void itGrowsOverTheSphereAndHurtsNobodyAtOnce() {
        Combatant druid = druid();
        Combatant foe = Skirmish.foe("foe", CENTRE);
        Combatant friend = Skirmish.hero("friend", 40, at(9, 5));

        Skirmish fight = cast(druid, foe, friend);

        assertThat(fight.of(CombatEvent.GroundLaid.class)).singleElement()
                .satisfies(laid -> assertThat(laid.cells()).hasSize(CELLS).contains(at(6, 1), at(14, 9)).doesNotContain(at(15, 5)));
        assertThat(fight.of(CombatEvent.SpellCast.class)).singleElement()
                .extracting(CombatEvent.SpellCast::targets, CombatEvent.SpellCast::damage)
                .containsExactly(1, 0);
        assertThat(List.of(foe.hp(), friend.hp())).containsExactly(foe.maxHp(), friend.maxHp());
        assertThat(druid.concentratingOn()).isEqualTo("spike-growth");
        assertThat(druid.slotCount(2)).isZero();
        assertThat(fight.ctx().grid().isDifficult(CENTRE)).isTrue();
        assertThat(fight.ctx().grid().isDifficult(at(15, 5))).isFalse();
    }

    @Test
    void whoeverWalksThereLaterTakesARollForEverySquare() {
        Combatant druid = druid();
        Combatant foe = Skirmish.foe("foe", CENTRE);
        Skirmish fight = cast(druid, foe);

        fight.turnOf(foe, 30).move(Skirmish.route(CENTRE, at(11, 5), at(12, 5), at(13, 5)));

        assertThat(foe.position()).isEqualTo(at(13, 5));
        assertThat(fight.of(CombatEvent.AbilityUse.class)).isNotEmpty().hasSize(3).allSatisfy(hurt -> {
            assertThat(hurt.ability()).isEqualTo("Spike Growth");
            assertThat(hurt.damage()).isBetween(2, 8);
        });
        assertThat(foe.maxHp() - foe.hp())
                .isEqualTo(fight.of(CombatEvent.AbilityUse.class).stream().mapToInt(CombatEvent.AbilityUse::damage).sum());
    }

    @Test
    void theMapIsTheVerySameAgainOnceTheConcentrationEnds() {
        Combatant druid = druid();
        Skirmish fight = cast(druid, Skirmish.foe("foe", CENTRE));

        fight.resolvers().concentration().end(druid);

        assertThat(fight.ctx().grid()).isSameAs(OPEN);
        assertThat(fight.of(CombatEvent.GroundLifted.class)).hasSize(1);
    }

    /** Spike Growth lasts 10 minutes and Entangle 1: a round is six seconds, and the caster may still be concentrating. */
    @ParameterizedTest
    @CsvSource({"spike-growth, 100", "entangle, 10"})
    void theGroundIsGoneWhenTheSpellHasRunItsTime(String id, int rounds) {
        Spell spell = SpellCatalog.byId(id);
        Combatant druid = druid();
        Combatant foe = Skirmish.foe("foe", CENTRE);
        AtomicBoolean cast = new AtomicBoolean();
        List<Boolean> heldOnItsTurn = new ArrayList<>();
        TurnPolicy once = turn -> {
            heldOnItsTurn.add(druid.concentratingOn() != null);
            if (!cast.getAndSet(true)) {
                turn.castSpellAt(spell, CENTRE, spell.level(), false);
            }
        };
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(druid, foe), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> c == druid ? once : TurnPolicy.IDLE).sink(log).build();
        for (int round = 0; round < rounds; round++) {
            fight.runRound();
        }
        assertThat(log.of(CombatEvent.GroundLifted.class)).isEmpty();

        fight.runRound();

        assertThat(log.of(CombatEvent.GroundLifted.class)).hasSize(1);
        assertThat(druid.concentratingOn()).isNull();
        // In the turn at whose start the ground goes it is free to concentrate on something else.
        assertThat(heldOnItsTurn).hasSize(rounds + 1).endsWith(true, false);
    }
}
