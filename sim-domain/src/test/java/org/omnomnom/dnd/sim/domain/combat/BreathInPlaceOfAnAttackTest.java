package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** A save action used in place of one of the attacks of the Attack action, out of a pool of the day: a Breath Weapon. */
class BreathInPlaceOfAnAttackTest {

    private static final int SPEED = 30;
    private static final int PER_LONG_REST = 2;
    private static final AttackProfile SWORD = Skirmish.melee("Sword", 5, 1);
    private static final SaveAction CONE = breath("cone", new Area.Cone(15));
    private static final SaveAction LINE = breath("line", new Area.Line(30, 5));
    private static final Cell FOE_AT = at(6, 5);

    private final Combatant foe = new Combatant(
            Skirmish.spec("foe", Side.ENEMY, 500, FOE_AT).saveBonuses(Map.of(Ability.DEX, -50)).build());
    private final Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, 100, at(5, 5))
            .attacks(List.of(SWORD))
            .extraAttacks(2)
            .inPlaceOfAnAttack(List.of(CONE, LINE))
            .resources(List.of(ResourceSpec.longRest(ResourceIds.BREATH_WEAPON, PER_LONG_REST)))
            .build());
    private final Skirmish skirmish = Skirmish.on(Grid.open(24, 12), hero, foe);

    private static SaveAction breath(String name, Area area) {
        return new SaveAction(name, SaveAction.Cost.ACTION, area, Ability.DEX, 15, Dice.of(0, 1, 10), DamageType.FIRE, List.of(),
                true, false, new SaveAction.Usage.Pool(ResourceIds.BREATH_WEAPON), List.of(), null, null);
    }

    private boolean breathes(TurnApi turn, SaveAction action) {
        return turn.breathe(action, List.of(FOE_AT)).isPresent();
    }

    private boolean strikes(TurnApi turn) {
        return turn.attack(foe, SWORD).isPresent();
    }

    private int left() {
        return hero.resourceCount(ResourceIds.BREATH_WEAPON);
    }

    @Test
    void itTakesThePlaceOfOneAttackAndLeavesTheOthers() {
        TurnApi turn = skirmish.turnOf(hero, SPEED);

        assertThat(breathes(turn, CONE)).isTrue();
        assertThat(turn.resources().attacksRemaining()).isEqualTo(2);
        assertThat(turn.resources().action()).isFalse();
        assertThat(strikes(turn)).isTrue();
        assertThat(strikes(turn)).isTrue();
        assertThat(strikes(turn)).isFalse();
        assertThat(foe.hp()).isEqualTo(500 - 12);
    }

    @Test
    void itTakesTheLastAttackToo() {
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        strikes(turn);
        strikes(turn);

        assertThat(breathes(turn, LINE)).isTrue();
        assertThat(strikes(turn)).isFalse();
    }

    @Test
    void conesAndLinesDrawFromOnePoolAndOneATurnIsUsed() {
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        breathes(turn, CONE);

        assertThat(turn.breaths()).isEmpty();
        assertThat(breathes(turn, LINE)).isFalse();
        assertThat(left()).isEqualTo(PER_LONG_REST - 1);
    }

    @Test
    void theUsesComeBackAfterALongRestAndNotAfterAShortOne() {
        breathes(skirmish.turnOf(hero, SPEED), CONE);
        breathes(skirmish.turnOf(hero, SPEED), LINE);

        assertThat(left()).isZero();
        assertThat(skirmish.turnOf(hero, SPEED).breaths()).isEmpty();
        hero.shortRest();
        assertThat(left()).isZero();
        hero.longRest();
        assertThat(skirmish.turnOf(hero, SPEED).breaths()).containsExactly(CONE, LINE);
    }

    /** What Haste gives is "one attack only", and no attack of the Attack action. */
    @Test
    void anExtraActionForOneAttackDoesNotPayForIt() {
        TurnApi turn = TurnActions.begin(hero, new TurnResources(SPEED, 1), skirmish.resolvers());
        for (int attack = 0; attack < 3; attack++) {
            assertThat(strikes(turn)).isTrue();
        }

        assertThat(breathes(turn, CONE)).isFalse();
        assertThat(left()).isEqualTo(PER_LONG_REST);
        assertThat(strikes(turn)).isTrue();
    }

    @Test
    void anActionThatIsNotOfTheBreathersIsRefused() {
        TurnApi turn = skirmish.turnOf(hero, SPEED);

        assertThat(breathes(turn, breath("another", new Area.Cone(15)))).isFalse();
        assertThat(left()).isEqualTo(PER_LONG_REST);
    }
}
