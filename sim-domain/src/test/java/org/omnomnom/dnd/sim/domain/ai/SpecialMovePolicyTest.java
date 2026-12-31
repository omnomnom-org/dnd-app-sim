package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** When the policy makes a creature's special moves: a beast with one Rend a turn, a reach of 5 ft and a Speed of 30 ft. */
class SpecialMovePolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#even} hits it half the time. */
    private static final int AC = 15;
    private static final String BEAST = "beast";
    /** Few or no other wishes than to finish off the wounded, and a strike on the way is taken only for next to nothing. */
    private static final TacticsWeights WEIGHTS = TacticsWeights.DEFAULT;
    private static final TurnPolicy POLICY = TacticalPolicy.create(WEIGHTS);
    private static final int STURDY = 1000;
    /** With it no attack roll of these tests comes up a natural 1, which would miss. */
    private static final long SEED = 11;
    private static final Cell HOME = new Cell(5, 10);
    private static final AttackProfile REND = melee("Rend", 20);

    private static final SpecialMove CHARGE = new SpecialMove.Charge("Charge", true);
    private static final SpecialMove RAMPAGE = new SpecialMove.Rampage("Rampage", REND, new Usage.PerDay(1));

    private static SpecialMove teleport(Cost cost, int rangeFt) {
        return new SpecialMove.Teleport("Teleport", cost, rangeFt, new Usage.AtWill());
    }

    private static AttackProfile melee(String name, int damage) {
        return SureBlow.even(AC, name, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static Combatant beast(SpecialMove... moves) {
        return new Combatant(CombatantSpec.builder(BEAST, "Beast", Side.ENEMY, 10, AbilityScores.allTens(), 18, STURDY).position(HOME)
                .attacks(List.of(REND)).routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(REND))))))
                .specialMoves(List.of(moves)).build());
    }

    /** A hero that stands still, this many feet to the east of where the beast begins. */
    private static Combatant hero(String id, int feetAway, AttackProfile... attacks) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 5, AbilityScores.allTens(), AC, STURDY)
                .position(new Cell(HOME.x() + feetAway / 5, HOME.y())).attacks(List.of(attacks)).build());
    }

    private static Combatant hurt(Combatant hero, int damage) {
        hero.takeDamage(damage);
        return hero;
    }

    /**
     * What the beast does, in order: each attack by its name and target, each move of its stat block and each Dash by its name,
     * and where it stands after each step that it makes, in feet east of where it began.
     */
    private static List<String> deeds(int rounds, Combatant... all) {
        return deedsBy(POLICY, rounds, all);
    }

    private static List<String> deedsBy(TurnPolicy policy, int rounds, Combatant... all) {
        return deedsOn(Grid.open(60, 20), policy, rounds, all);
    }

    private static List<String> deedsOn(Grid ground, TurnPolicy policy, int rounds, Combatant... all) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(ground, List.of(all), new LabeledRandom(SEED))
                .policyFor(c -> c.id().equals(BEAST) ? policy : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        for (int round = 0; round < rounds; round++) {
            e.runRound();
        }
        return log.events().stream().flatMap(event -> switch (event) {
            case CombatEvent.Attack a -> Stream.of(a.weapon() + " at " + a.target());
            case CombatEvent.AbilityUse use -> Stream.of(use.ability());
            case CombatEvent.Dash dash -> Stream.of("Dash");
            case CombatEvent.Move move -> Stream.of("to " + (move.to().x() - HOME.x()) * 5);
            case CombatEvent.Opportunity strike -> Stream.of("struck by " + strike.attacker());
            default -> Stream.<String>empty();
        }).toList();
    }

    // ---- charge --------------------------------------------------------------------------------

    @Test
    void itChargesWhenItCouldAttackNobodyWithoutIt() {
        assertThat(deeds(1, beast(CHARGE), hero("a", 35))).as("30 ft and an arm's length").containsExactly("to 30", "Rend at a");
        assertThat(deeds(1, beast(CHARGE), hero("a", 40))).containsExactly("Charge", "to 35", "Rend at a");
        assertThat(deeds(1, beast(CHARGE), hero("a", 50))).containsExactly("Charge", "to 45", "Rend at a");
        assertThat(deeds(1, beast(), hero("a", 50))).as("a beast without a charge").containsExactly("Dash", "to 45");
    }

    /** With 45 ft it does not get there either: it is that much nearer. */
    @Test
    void aChargeNeedNotArrive() {
        assertThat(deeds(1, beast(CHARGE), hero("a", 200, melee("Sword", 5)))).containsExactly("Charge", "Dash", "to 75");
        assertThat(deeds(1, beast(CHARGE), hero("a", 80, melee("Sword", 5)))).containsExactly("Charge", "to 45");
    }

    /** It would rather attack the wounded hero. With the other in hand it keeps its charge; with neither, the charge decides whom it gets at. */
    @Test
    void whomItGetsAtIsWorkedOutAgain() {
        assertThat(deeds(1, beast(CHARGE), hurt(hero("hurt", 80), 900), hero("fresh", 30))).containsExactly("to 25", "Rend at fresh");
        assertThat(deeds(1, beast(CHARGE), hurt(hero("hurt", 80), 900), hero("fresh", 45))).containsExactly("Charge", "to 40", "Rend at fresh");
        assertThat(deeds(1, beast(CHARGE), hurt(hero("hurt", 50), 900), hero("fresh", 45))).containsExactly("Charge", "to 45", "Rend at hurt");
    }

    /** 30 ft off in a straight line and 45 on foot, round a wall 15 ft to the east of it: what it knew of the ground was for 30 ft. */
    @Test
    void afterAChargeItLooksAtTheGroundAgain() {
        assertThat(deedsOn(wall(6, 15), POLICY, 1, beast(CHARGE), hero("a", 30))).containsExactly("Charge", "to 25", "Rend at a");
    }

    /** Behind a closed wall there is nowhere to go; and round the hero its own friends stand, so that it gets no nearer than they leave it. */
    @Test
    void aChargeThatBringsItNoNearerIsNotMade() {
        assertThat(deedsOn(wall(0, 19), POLICY, 2, beast(CHARGE), hero("a", 40))).isEmpty();
        assertThat(deeds(2, hemmedIn(hero("a", 35)))).containsExactly("to 25");
        // The one it would rather have is out of its way; another it gets at with the charge alone.
        Combatant fresh = hero("fresh", 0);
        fresh.setPosition(new Cell(HOME.x(), HOME.y() + 9));
        assertThat(deeds(1, hemmedIn(hurt(hero("hurt", 35), 900), fresh))).containsExactly("Charge", "to 0", "Rend at fresh");
    }

    /** A beast that charges, these heroes, and the friends of the beast's that stand all round the first of them. */
    private static Combatant[] hemmedIn(Combatant... heroes) {
        List<Combatant> all = new ArrayList<>(List.of(beast(CHARGE)));
        all.addAll(List.of(heroes));
        Cell hero = heroes[0].position();
        for (Cell cell : GridMath.cellsWithin(hero, 5)) {
            if (!cell.equals(hero)) {
                all.add(new Combatant(CombatantSpec.builder("friend" + all.size(), "Friend", Side.ENEMY, 5, AbilityScores.allTens(), AC, STURDY).position(cell).build()));
            }
        }
        return all.toArray(Combatant[]::new);
    }

    /** The map with a wall 15 ft to the east of where the beast begins, from one row to another. */
    private static Grid wall(int from, int to) {
        Grid.Builder ground = Grid.builder(60, 20);
        for (int y = from; y <= to; y++) {
            ground.wall(new Cell(HOME.x() + 3, y));
        }
        return ground.build();
    }

    // ---- teleport ------------------------------------------------------------------------------

    @Test
    void itTeleportsToTheNearestCellFromWhichItCanAttack() {
        SpecialMove blink = teleport(Cost.BONUS_ACTION, 60);
        assertThat(deeds(1, beast(blink), hero("a", 35))).as("on foot when it can").containsExactly("to 30", "Rend at a");
        assertThat(deeds(1, beast(blink), hero("a", 65))).containsExactly("Teleport", "to 60", "Rend at a");
        assertThat(deeds(1, beast(blink), hero("a", 70, melee("Sword", 5)))).as("no cell in range from which it can").containsExactly("to 30");
        assertThat(deeds(1, beast(blink), hurt(hero("hurt", 95), 900), hero("fresh", 60)))
                .as("the one it can get at").containsExactly("Teleport", "to 55", "Rend at fresh");
        assertThat(deeds(1, beast(blink), hurt(hero("hurt", 80), 900), hero("fresh", 60)))
                .as("from there the one it would rather is in hand").containsExactly("Teleport", "to 55", "to 75", "Rend at hurt");
        assertThat(deeds(1, beast(blink), hurt(hero("hurt", 60), 900), hero("fresh", 55)))
                .as("the one it would rather").containsExactly("Teleport", "to 55", "Rend at hurt");
    }

    /** The one it would rather is out of its range. Of two that are not, far from each other, it goes to the wounded one, last in order. */
    @Test
    void itTeleportsToTheBestOfThoseItCanGetAt() {
        Combatant wounded = hurt(hero("wounded", 15), 500);
        wounded.setPosition(new Cell(8, 0));
        assertThat(deeds(1, beast(teleport(Cost.BONUS_ACTION, 60)), hurt(hero("dying", 200), 990), hero("fresh", 60), wounded))
                .containsExactly("Teleport", "to 10", "Rend at wounded");
    }

    @Test
    void aTeleportThatIsItsActionComesATurnBeforeTheAttack() {
        assertThat(deeds(2, beast(teleport(Cost.ACTION, 120)), hero("a", 100))).containsExactly("Teleport", "to 95", "Rend at a");
    }

    /** What holds it leaves it a hero to attack, or does not. */
    @Test
    void heldOutOfReachItTeleports() {
        for (int feetAway : new int[] {5, 10}) {
            Combatant beast = beast(teleport(Cost.BONUS_ACTION, 60));
            beast.addCondition(Condition.RESTRAINED);
            assertThat(deeds(1, beast, hero("a", feetAway))).first().isEqualTo(feetAway == 5 ? "Rend at a" : "Teleport");
        }
    }

    // ---- rampage -------------------------------------------------------------------------------

    @Test
    void itRampagesOnceItHasHurtTheBloodied() {
        assertThat(deeds(2, beast(RAMPAGE), hurt(hero("a", 5), 500))).as("once a day").containsExactly("Rend at a", "Rampage", "Rend at a", "Rend at a");
        assertThat(deeds(2, beast(RAMPAGE), hurt(hero("a", 5), 480))).as("Bloodied by the first Rend, a reason from the second on")
                .containsExactly("Rend at a", "Rend at a", "Rampage", "Rend at a");
        assertThat(deeds(1, beast(), hurt(hero("a", 5), 500))).containsExactly("Rend at a");
    }

    /** The one it attacked drops: the rampage takes it to another within 15 ft and an arm's length, by a walk of its own. */
    @Test
    void aRampageGoesOnToTheBestItCanReach() {
        assertThat(deeds(1, beast(RAMPAGE), hurt(hero("a", 35), 990), hero("b", 50))).containsExactly("to 30", "Rend at a", "Rampage", "to 45", "Rend at b");
        assertThat(deeds(1, beast(RAMPAGE), hurt(hero("a", 35), 990), hero("b", 55))).as("more than 15 ft and a reach of 5").containsExactly("to 30", "Rend at a");
        assertThat(deeds(1, beast(RAMPAGE), hurt(hero("a", 5), 990), hero("b", 20), hurt(hero("c", 15), 100))).as("the wounded first")
                .containsExactly("Rend at a", "Rampage", "to 10", "Rend at c");
    }

    /** The dying one is 25 ft away: farther than it may go, however much the creature would rather have it. */
    @Test
    void aRampageIsForWhomItCanGetAt() {
        assertThat(deeds(1, beast(RAMPAGE), hurt(hero("a", 5), 990), hurt(hero("dying", 30), 990), hero("c", 20)))
                .containsExactly("Rend at a", "Rampage", "to 15", "Rend at c");
    }

    /** Knocked down since its turn began, it goes on at whom it can reach from where it lies: a creature that lies Prone does not walk. */
    @Test
    void whoLiesProneRampagesWhereItIs() {
        Combatant a = hurt(hero("a", 5), 500);
        TurnPolicy lyingDown = api -> {
            api.self().addCondition(Condition.PRONE);
            api.attack(a, REND);
            SpecialMoveTactics.rampage(api, new MovementTactics(api, WEIGHTS));
        };
        assertThat(deedsBy(lyingDown, 1, beast(RAMPAGE), a, hurt(hero("dying", 20), 990))).containsExactly("Rend at a", "Rampage", "Rend at a");
    }

    /** Whom a Hypnotic Pattern holds any damage would free: it goes on at the other, though that one is less wounded. */
    @Test
    void aRampageWakesNobody() {
        Combatant asleep = hurt(hero("asleep", -5), 900);
        asleep.applyEffect(EffectSpec.of("somebody", "Hypnotic Pattern", new Ending.Rounds(10), Condition.INCAPACITATED)
                .limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO).endingOnDamage()).heldBy("somebody"));
        assertThat(deeds(1, beast(RAMPAGE), asleep, hurt(hero("a", 5), 500))).containsExactly("Rend at a", "Rampage", "Rend at a");
    }

    /** It could walk to the wounded one, past the hero beside it, whose strike would take more than it tolerates. */
    @Test
    void itTakesNoMoreOnTheWalkThanOnAnyOther() {
        Combatant[] calm = {beast(RAMPAGE), hurt(hero("a", 35, melee("Sword", 5)), 600), hurt(hero("b", 50), 990)};
        assertThat(deeds(1, calm)).containsExactly("to 30", "Rend at a", "Rampage", "to 40", "struck by a", "to 45", "Rend at b");
        Combatant[] wary = {beast(RAMPAGE), hurt(hero("a", 35, melee("Ruin", STURDY)), 600), hurt(hero("b", 50), 990)};
        assertThat(deeds(1, wary)).containsExactly("to 30", "Rend at a", "Rampage", "Rend at a");
    }

    // ---- an action or a Bonus Action -----------------------------------------------------------

    /** Under the Fetid Cloud it has one of the two: no charge, rampage or Bonus Action teleport may cost it its action. */
    @Test
    void withOneOfActionAndBonusActionTheActionComesFirst() {
        for (SpecialMove move : List.of(CHARGE, RAMPAGE, teleport(Cost.BONUS_ACTION, 60))) {
            Combatant beast = underTheCloud(beast(move));
            assertThat(deeds(1, beast, hero("a", 50, melee("Sword", 5)))).as(move.name()).containsExactly("to 30");
            assertThat(deeds(1, underTheCloud(beast(move)), hurt(hero("a", 5), 600))).as(move.name()).containsExactly("Rend at a");
        }
        assertThat(deeds(1, underTheCloud(beast(teleport(Cost.ACTION, 60))), hero("a", 50))).as("which it is").containsExactly("Teleport", "to 45");
    }

    private static Combatant underTheCloud(Combatant beast) {
        beast.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        return beast;
    }
}
