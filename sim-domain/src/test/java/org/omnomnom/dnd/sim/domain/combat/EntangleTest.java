package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** Entangle holds whoever stands in its circle, friend or foe, but for the one who casts it. */
class EntangleTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int NEVER_SAVES = -60;
    /** A check of d20 + 10 makes the caster's DC of 11 whatever the die says. */
    private static final AbilityScores STRONG = AbilityScores.of(30, 10, 10, 10, 10, 10);
    private static final Cell CENTRE = at(4, 5);

    private static CombatantSpec.Builder neverSaves(String id, Side side, Cell at) {
        return Skirmish.spec(id, side, 40, at).saveBonuses(Map.of(Ability.STR, NEVER_SAVES));
    }

    private static Combatant druid() {
        return new Combatant(neverSaves("druid", Side.PARTY, at(2, 5))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(),
                        List.of(SpellCatalog.ENTANGLE), false))
                .build());
    }

    private static Skirmish castAt(Cell point, Combatant druid, Combatant... others) {
        Combatant[] all = new Combatant[others.length + 1];
        all[0] = druid;
        System.arraycopy(others, 0, all, 1, others.length);
        Skirmish fight = Skirmish.on(OPEN, all);
        fight.turnOf(druid, 0).castSpellAt(SpellCatalog.ENTANGLE, point, 1, false);
        return fight;
    }

    @Test
    void itHoldsFriendAndFoeAndNotTheOneWhoCastsIt() {
        Combatant druid = druid();
        Combatant friend = new Combatant(neverSaves("friend", Side.PARTY, at(5, 5)).build());
        Combatant foe = new Combatant(neverSaves("foe", Side.ENEMY, CENTRE).build());
        Combatant outside = new Combatant(neverSaves("outside", Side.ENEMY, at(12, 5)).build());

        Skirmish fight = castAt(CENTRE, druid, friend, foe, outside);

        assertThat(List.of(friend, foe)).isNotEmpty().allSatisfy(held -> {
            assertThat(held.hasCondition(Condition.RESTRAINED)).isTrue();
            assertThat(held.effects().holds()).singleElement()
                    .satisfies(plants -> assertThat(plants.limits().hold()).isEqualTo(Limits.Hold.ofSpell(druid.spellSaveDc())));
        });
        assertThat(druid.isHeld()).isFalse();
        assertThat(druid.hasCondition(Condition.RESTRAINED)).isFalse();
        assertThat(outside.isHeld()).isFalse();
        assertThat(druid.concentratingOn()).isEqualTo("entangle");
        assertThat(fight.of(CombatEvent.CaughtFriends.class)).singleElement()
                .satisfies(caught -> assertThat(caught.friends()).isEqualTo(1));
    }

    @Test
    void whoeverGetsFreeLeavesTheOthersHeld() {
        Combatant druid = druid();
        Combatant friend = new Combatant(CombatantSpec.builder("friend", "friend", Side.PARTY, 5, STRONG, 1, 40)
                .position(at(5, 5)).saveBonuses(Map.of(Ability.STR, NEVER_SAVES)).build());
        Combatant foe = new Combatant(neverSaves("foe", Side.ENEMY, CENTRE).build());
        Skirmish fight = castAt(CENTRE, druid, friend, foe);

        assertThat(fight.turnOf(friend, 0).escape()).isTrue();
        fight.resolvers().concentration().settle();

        assertThat(friend.isHeld()).isFalse();
        assertThat(friend.hasCondition(Condition.RESTRAINED)).isFalse();
        assertThat(foe.isHeld()).isTrue();
        assertThat(druid.concentratingOn()).isEqualTo("entangle");

        fight.resolvers().concentration().end(druid);
        assertThat(foe.isHeld()).isFalse();
    }

    /** The plants are there for whoever saves against them as well, and the caster goes on concentrating on them. */
    @Test
    void theGroundIsDifficultForAsLongAsTheSpellLasts() {
        Combatant druid = druid();
        Combatant spry = new Combatant(Skirmish.spec("spry", Side.ENEMY, 40, CENTRE).saveBonuses(Map.of(Ability.STR, 60)).build());

        Skirmish fight = castAt(CENTRE, druid, spry);

        assertThat(spry.isHeld()).isFalse();
        assertThat(druid.concentratingOn()).isEqualTo("entangle");
        assertThat(fight.ctx().grid().isDifficult(CENTRE)).isTrue();
        assertThat(fight.ctx().grid().isDifficult(at(7, 5))).isFalse();
        assertThat(fight.ctx().grounds().harm()).isEmpty();

        fight.resolvers().concentration().end(druid);
        assertThat(fight.ctx().grid()).isSameAs(OPEN);
    }

    @ParameterizedTest
    @CsvSource({"RESTRAINED, false", "GRAPPLED, true"})
    void onlyImmunityToBeingRestrainedKeepsTheHoldOff(Condition immuneTo, boolean held) {
        Combatant foe = new Combatant(neverSaves("foe", Side.ENEMY, CENTRE).conditionImmunities(Set.of(immuneTo)).build());

        castAt(CENTRE, druid(), foe);

        assertThat(foe.isHeld()).isEqualTo(held);
        assertThat(foe.hasCondition(Condition.RESTRAINED)).isEqualTo(held);
    }
}
