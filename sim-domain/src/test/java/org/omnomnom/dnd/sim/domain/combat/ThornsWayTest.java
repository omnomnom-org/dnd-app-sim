package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.ranged;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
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

    /** Thorns pierce: one that takes none of that damage walks through, and one that takes half does at 40 Hit Points. */
    @ParameterizedTest
    @CsvSource({"IMMUNE, 11, true", "RESISTANT, 39, false", "RESISTANT, 40, true", "NORMAL, 40, false"})
    void whatTheThornsDoToACreatureDecidesItsWay(DamageResponse piercing, int hp, boolean through) {
        Combatant walker = piercedAs(piercing, hp, melee("Bite", 5, 3));
        Combatant prey = Skirmish.hero("prey", 500, PREY);
        Skirmish fight = field(HEDGE, walker, prey);

        turn(fight, walker);

        assertThat(walked(fight)).isNotEmpty();
        assertThat(walked(fight).stream().anyMatch(HEDGE::contains)).isEqualTo(through);
    }

    /** A bite of 18 less the 10 the walk is expected to cost is worth less than a bow of 10, less 5 it is worth more. */
    @ParameterizedTest
    @CsvSource({"NORMAL, Bow", "RESISTANT, Bite"})
    void halfTheDamageIsSetAgainstAWalkThatIsResisted(DamageResponse piercing, String with) {
        Combatant walker = piercedAs(piercing, 30, melee("Bite", 5, 18), ranged("Bow", 10));
        Combatant prey = Skirmish.hero("prey", 500, PREY);
        Skirmish fight = field(WALL, walker, prey);

        turn(fight, walker);

        assertThat(attacks(fight)).containsExactly(with);
    }

    private static Combatant piercedAs(DamageResponse piercing, int hp, AttackProfile... attacks) {
        return new Combatant(Skirmish.spec("walker", Side.ENEMY, hp, START)
                .attacks(List.of(attacks))
                .damageResponses(Map.of(DamageType.PIERCING, piercing))
                .build());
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

    /** What a shut-off creature's turn would be if it counted on the thorns being open to it: none of these is. */
    @ParameterizedTest
    @EnumSource(Hurry.class)
    void nothingThatOnlyTheWayThroughWouldRepayIsSpent(Hurry hurry) {
        Combatant walker = new Combatant(hurry.give(Skirmish.spec("walker", Side.ENEMY, 40, START)
                .attacks(List.of(melee("Bite", 5, 12), ranged("Bow", 10)))).build());
        Combatant prey = Skirmish.hero("prey", 500, PREY);
        Skirmish fight = field(WALL, walker, prey);

        TacticalPolicy.DEFAULT.act(fight.turnOf(walker, 30));

        assertThat(attacks(fight)).containsExactly("Bow");
        assertThat(fight.of(CombatEvent.AbilityUse.class)).isEmpty();
        assertThat(fight.of(CombatEvent.Dash.class)).isEmpty();
    }

    /** A Charge or a Dash for a Bonus Action: 15 ft or 30 ft more, neither of which takes anybody round a wall of thorns. */
    enum Hurry {
        CHARGE, DASH;

        private CombatantSpec.Builder give(CombatantSpec.Builder spec) {
            return this == CHARGE
                    ? spec.specialMoves(List.of(new SpecialMove.Charge("Charge", true)))
                    : spec.features(List.of(() -> new CunningActionFeature(true)));
        }
    }

    /**
     * The wounded one is 35 ft off and the way through the thorns to it costs 40: too far until the Dash, which the creature takes
     * for the one that stands at its side of the thorns. What was laid out for the shorter walk is dropped.
     */
    @Test
    void afterADashItPlansTheWayThroughAfresh() {
        Combatant walker = new Combatant(Skirmish.spec("walker", Side.ENEMY, 40, START)
                .attacks(List.of(melee("Bite", 5, 3)))
                .features(List.of(() -> new CunningActionFeature(true)))
                .build());
        Combatant wounded = Skirmish.hero("wounded", 500, at(7, 0));
        Combatant aside = Skirmish.hero("aside", 500, at(2, 11));
        Skirmish fight = Skirmish.on(FIELD, wounded, walker, aside);
        fight.ctx().grounds().lay(new Ground(wounded.id(), "Spike Growth", WALL, true, SPIKES));
        wounded.loseHitPoints(495);

        TacticalPolicy.DEFAULT.act(fight.turnOf(walker, 30));

        assertThat(walked(fight)).containsAnyElementsOf(WALL);
        assertThat(fight.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::target).containsExactly("wounded");
    }

    /** A rampage is a walk of 15 ft and a bite: the next one stands two squares on, beyond a column of thorns. */
    @ParameterizedTest
    @CsvSource({"true, 1", "false, 2"})
    void itDoesNotRampageThroughThorns(boolean thorns, int bites) {
        AttackProfile bite = melee("Bite", 5, 20);
        Combatant walker = new Combatant(Skirmish.spec("walker", Side.ENEMY, 40, at(3, 0))
                .attacks(List.of(bite))
                .specialMoves(List.of(new SpecialMove.Rampage("Rampage", bite, new SaveAction.Usage.PerDay(1))))
                .build());
        Combatant bloodied = Skirmish.hero("bloodied", 100, at(2, 0));
        Combatant next = Skirmish.hero("next", 100, at(6, 0));
        Skirmish fight = Skirmish.on(FIELD, bloodied, walker, next);
        Set<Cell> column = thorns ? Set.copyOf(WALL.stream().filter(cell -> cell.x() == 4).toList()) : Set.of();
        fight.ctx().grounds().lay(new Ground(next.id(), "Spike Growth", column, true, SPIKES));
        bloodied.loseHitPoints(90);

        TacticalPolicy.DEFAULT.act(fight.turnOf(walker, 30));

        assertThat(attacks(fight)).hasSize(bites);
    }

    /** A spell of 30 ft does nothing from the 35 ft at which the thorns would leave the creature, so it walks through to cast it. */
    @Test
    void aSpellOutOfRangeFromThisSideIsNoReasonToStay() {
        Spell spark = new Spell("spark", "Spark", 1, Spell.CastingTime.ACTION, 30, false,
                SpellKind.SaveDamage.of(Ability.WIS, Spell.upcastDice(1, 20, 6), DamageType.FIRE, SpellKind.OnSuccess.NONE));
        Combatant walker = new Combatant(Skirmish.spec("walker", Side.ENEMY, 40, START)
                .attacks(List.of(melee("Bite", 5, 3)))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 1)), List.of(),
                        List.of(spark), false))
                .build());
        Combatant prey = Skirmish.hero("prey", 500, PREY);
        Skirmish fight = field(WALL, walker, prey);

        turn(fight, walker);

        assertThat(walked(fight)).containsAnyElementsOf(WALL);
        assertThat(fight.of(CombatEvent.SpellCast.class)).hasSize(1);
    }
}
