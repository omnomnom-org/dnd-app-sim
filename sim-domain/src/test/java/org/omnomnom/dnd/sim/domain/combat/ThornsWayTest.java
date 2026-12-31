package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.ranged;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * Who walks through ground that hurts and who goes round it, by the shared policy. The thorns are laid by the creature that is
 * walked to, so nobody else is on the field for the walker to go after.
 */
class ThornsWayTest {

    private static final Grid FIELD = Grid.open(24, 12);
    private static final Ground.Harm SPIKES = new Ground.Harm(Dice.of(2, 4), DamageType.PIERCING);
    private static final int FAR = 120;
    private static final Cell START = at(0, 0);
    private static final Cell PREY = at(10, 0);

    /** Columns 4 and 5 down to the row given. */
    private static Set<Cell> hedge(int rows) {
        Set<Cell> cells = new LinkedHashSet<>();
        for (int x = 4; x <= 5; x++) {
            for (int y = 0; y < rows; y++) {
                cells.add(at(x, y));
            }
        }
        return cells;
    }

    /** All but the two bottom rows: a way round is there, and far longer than the way through. */
    private static final Set<Cell> HEDGE = hedge(10);

    /** From one edge of the field to the other: no way round. */
    private static final Set<Cell> WALL = hedge(12);

    private static Combatant walker(Cell from, int hp, AttackProfile... attacks) {
        return new Combatant(Skirmish.spec("walker", Side.ENEMY, hp, from).attacks(List.of(attacks)).build());
    }

    private static Skirmish field(Set<Cell> thorns, Combatant walker, Combatant prey) {
        Skirmish fight = Skirmish.on(FIELD, prey, walker);
        fight.ctx().grounds().lay(new Ground(prey.id(), "Spike Growth", thorns, true, SPIKES));
        return fight;
    }

    private static void turn(Skirmish fight, Combatant walker) {
        TacticalPolicy.DEFAULT.act(fight.turnOf(walker, FAR));
    }

    private static List<Cell> walked(Skirmish fight) {
        List<Cell> cells = new ArrayList<>();
        fight.of(CombatEvent.Move.class).forEach(move -> cells.addAll(move.path()));
        return cells;
    }

    private static List<String> attacks(Skirmish fight) {
        return fight.of(CombatEvent.Attack.class).stream().map(CombatEvent.Attack::weapon).toList();
    }

    /** A wolf of 11 Hit Points goes round and a giant of 200 goes through; 20 damage is a quarter of 80 Hit Points. */
    @ParameterizedTest
    @CsvSource({"11, false", "79, false", "80, true", "200, true"})
    void theStrongWalkThroughAndTheWeakGoRound(int hp, boolean through) {
        Combatant walker = walker(START, hp, melee("Bite", 5, 3));
        Combatant prey = Skirmish.hero("prey", 500, PREY);
        Skirmish fight = field(HEDGE, walker, prey);

        turn(fight, walker);

        assertThat(walked(fight)).isNotEmpty();
        assertThat(walked(fight).stream().anyMatch(HEDGE::contains)).isEqualTo(through);
        assertThat(walker.hp() < hp).isEqualTo(through);
        assertThat(attacks(fight)).containsExactly("Bite");
    }

    @Test
    void whoStandsInTheThornsWalksOnInThem() {
        Combatant walker = walker(at(4, 0), 30, melee("Bite", 5, 3));
        Combatant prey = Skirmish.hero("prey", 500, PREY);
        Skirmish fight = field(HEDGE, walker, prey);

        turn(fight, walker);

        assertThat(walked(fight)).contains(at(5, 0));
        assertThat(walker.hp()).isBetween(30 - 8, 30 - 2);
        assertThat(attacks(fight)).containsExactly("Bite");
    }

    @Test
    void aCreatureWalledInByThornsThatHasNothingElseGoesThroughAndAttacks() {
        Combatant walker = walker(START, 30, melee("Bite", 5, 3));
        Combatant prey = Skirmish.hero("prey", 500, PREY);
        Skirmish fight = field(WALL, walker, prey);

        turn(fight, walker);

        assertThat(walker.hp()).isLessThan(30);
        assertThat(attacks(fight)).containsExactly("Bite");
    }

    /** Ten damage is expected on the way: a bite of 30 is worth that beside a bow of 1, a bite of 12 beside a bow of 10 is not. */
    @ParameterizedTest
    @CsvSource({"30, 1, Bite, true", "12, 10, Bow, false"})
    void shutOffItTakesTheWayThroughOrShootsWhicheverIsWorthMore(int bite, int bow, String with, boolean through) {
        Combatant walker = walker(START, 40, melee("Bite", 5, bite), ranged("Bow", bow));
        Combatant prey = Skirmish.hero("prey", 500, PREY);
        Skirmish fight = field(WALL, walker, prey);

        turn(fight, walker);

        assertThat(attacks(fight)).containsExactly(with);
        assertThat(walker.hp() < 40).isEqualTo(through);
        assertThat(walked(fight).stream().anyMatch(WALL::contains)).isEqualTo(through);
    }

    /**
     * A healer walks through thorns for an ally it cannot get to otherwise only when the heal is worth more than the walk costs:
     * two cells of thorns are expected to do 10 damage and Cure Wounds restores 9 on average, one does 5. For an ally at 0 Hit
     * Points nothing is set against the walk.
     */
    @ParameterizedTest
    @CsvSource({"2, 2, false", "2, 0, true", "1, 2, true"})
    void aFriendGoesThroughOnlyForAHelpThatIsWorthIt(int columns, int allyHp, boolean goes) {
        Combatant healer = new Combatant(Skirmish.spec("healer", Side.PARTY, 30, START)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(),
                        List.of(SpellCatalog.CURE_WOUNDS), false))
                .build());
        Combatant ally = Skirmish.hero("ally", 40, PREY);
        Combatant enemy = new Combatant(Skirmish.spec("foe", Side.ENEMY, 100, at(23, 11)).build());
        Skirmish fight = Skirmish.on(FIELD, healer, ally, enemy);
        Set<Cell> thorns = columns == 2 ? WALL : Set.copyOf(WALL.stream().filter(cell -> cell.x() == 4).toList());
        fight.ctx().grounds().lay(new Ground("foe", "Spike Growth", thorns, true, SPIKES));
        ally.loseHitPoints(40 - allyHp);

        turn(fight, healer);

        assertThat(healer.hp() < 30).isEqualTo(goes);
        assertThat(fight.of(CombatEvent.SpellCast.class)).hasSize(goes ? 1 : 0);
    }
}
