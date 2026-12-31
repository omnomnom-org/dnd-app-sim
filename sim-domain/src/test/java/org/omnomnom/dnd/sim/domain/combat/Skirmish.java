package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * A fight laid out by hand whose movement a test drives directly: no initiative, no rounds and no policy, so that a
 * test says exactly who walks where and when a turn starts. The creatures are the test's own; the engine parts are
 * the ones an {@link Encounter} wires together.
 */
final class Skirmish {

    /**
     * With this seed no attack roll of the tests that use it comes up a natural 1, so an attack at +20 against Armor
     * Class 1 always hits. A test that needs a hit says so by asserting the hit.
     */
    static final long SEED = 7;

    private final FightContext ctx;
    private final Resolvers resolvers;
    private final EventLog log = new EventLog();

    private Skirmish(Grid grid, long seed, Combatant... all) {
        this.ctx = new FightContext(grid, List.of(all), new LabeledRandom(seed), log);
        this.resolvers = Resolvers.create(ctx);
    }

    private Skirmish(EventSink sink, Grid grid, Combatant... all) {
        this.ctx = new FightContext(grid, List.of(all), new LabeledRandom(SEED), sink);
        this.resolvers = Resolvers.create(ctx);
    }

    static Skirmish on(Grid grid, Combatant... all) {
        return new Skirmish(grid, SEED, all);
    }

    /** The same with a sink of the test's own, which then has the events in the place of {@link #events}. */
    static Skirmish heardBy(EventSink sink, Grid grid, Combatant... all) {
        return new Skirmish(sink, grid, all);
    }

    /** The same with dice of another seed, for a test that needs a face. */
    static Skirmish seeded(long seed, Grid grid, Combatant... all) {
        return new Skirmish(grid, seed, all);
    }

    FightContext ctx() {
        return ctx;
    }

    Resolvers resolvers() {
        return resolvers;
    }

    /** What damage goes through in a fight, over this one's concentration and effects. */
    DamageApplier applier() {
        DamageApplier applier = new DamageApplier(ctx, new Rolls(ctx), resolvers.concentration(), resolvers.effects());
        applier.atDeath(resolvers.saveActions()::useAtDeath);
        return applier;
    }

    /** What effects go through in a fight. */
    Effects effects() {
        return resolvers.effects();
    }

    /** What pushes and pulls in a fight. */
    ForcedMovement forcedMovement() {
        return new ForcedMovement(ctx, effects(), new GroundDamage(ctx, applier()));
    }

    /** The turn of {@code c} with this much movement and a fresh action and bonus action. */
    TurnApi turnOf(Combatant c, int movementFt) {
        return TurnActions.begin(c, new TurnResources(movementFt, 0), resolvers);
    }

    List<CombatEvent> events() {
        return log.events();
    }

    <T extends CombatEvent> List<T> of(Class<T> type) {
        return log.of(type);
    }

    // ---- creatures and routes ------------------------------------------------------------------

    /** A melee attack at +20 that deals exactly {@code damage}, with a reach of {@code reachFt}. */
    static AttackProfile melee(String name, int reachFt, int damage) {
        return AttackProfile.builder(name, AttackKind.MELEE, 20, Dice.of(0, 1, damage), DamageType.SLASHING).reachFt(reachFt).build();
    }

    /** A ranged attack at +20 that deals exactly {@code damage} out to 120 ft. */
    static AttackProfile ranged(String name, int damage) {
        return AttackProfile.builder(name, AttackKind.RANGED, 20, Dice.of(0, 1, damage), DamageType.PIERCING).rangeFt(120).build();
    }

    /** A creature of Armor Class 1 with a Speed of 30 ft and all ability scores 10. */
    static CombatantSpec.Builder spec(String id, Side side, int hp, Cell at) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), 1, hp).position(at);
    }

    static Combatant hero(String id, int hp, Cell at) {
        return new Combatant(spec(id, Side.PARTY, hp, at).build());
    }

    static Combatant foe(String id, Cell at, AttackProfile... attacks) {
        return new Combatant(spec(id, Side.ENEMY, 100, at).attacks(List.of(attacks)).build());
    }

    /** The walk that starts on the first cell and steps onto each of the others in turn. */
    static Route route(Cell... cells) {
        return new Route(List.of(cells));
    }

    static Cell at(int x, int y) {
        return new Cell(x, y);
    }
}
