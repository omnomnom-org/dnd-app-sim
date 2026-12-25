package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Route;

/** What a charge, a rampage and a teleport do, what they cost, and when the engine refuses them: then nothing is spent or logged. */
class SpecialMovesTest {

    private static final String BEAST = "beast";
    private static final String BONUS_ACTION = "bonus-action";
    private static final int SPEED = 30;
    private static final Cell HOME = at(5, 5);
    private static final AttackProfile REND = Skirmish.melee("Rend", 5, 10);
    private static final AttackProfile FIST = Skirmish.melee("Fist", 5, 1);

    private static final SpecialMove.Charge CHARGE = new SpecialMove.Charge("Charge", true);
    private static final SpecialMove.Rampage RAMPAGE = new SpecialMove.Rampage("Rampage", REND, new Usage.PerDay(1));
    private static final SpecialMove.Teleport BLINK = new SpecialMove.Teleport("Teleport", Cost.BONUS_ACTION, 40, new Usage.Recharge(4));

    private static CombatantSpec.Builder beast(SpecialMove... moves) {
        return Skirmish.spec(BEAST, Side.ENEMY, 100, HOME).speedFt(SPEED).attacks(List.of(REND)).specialMoves(List.of(moves));
    }

    private static CombatEvent.AbilityUse used(String move, String cost) {
        return CombatEvent.AbilityUse.harmless(BEAST, move, cost);
    }

    // ---- charge --------------------------------------------------------------------------------

    @Test
    void aChargeAddsToTheMovementOfTheTurn() {
        Combatant troll = new Combatant(beast(CHARGE).speedFt(35).build());
        Combatant hero = Skirmish.hero("hero", 100, at(20, 5));
        Skirmish skirmish = Skirmish.on(Grid.open(24, 12), troll, hero);
        TurnApi turn = skirmish.turnOf(troll, 35);
        assertThat(turn.availableMoves()).containsExactly(CHARGE);
        assertThat(turn.charge(CHARGE)).isTrue();
        assertThat(turn.resources().movementFt()).as("half of 35 ft, rounded down").isEqualTo(35 + 17);
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(skirmish.events()).containsExactly(used("Charge", BONUS_ACTION));
        assertThat(turn.charge(CHARGE)).as("one Bonus Action a turn").isFalse();
        assertThat(turn.resources().movementFt()).isEqualTo(52);
        assertThat(skirmish.turnOf(troll, 35).charge(CHARGE)).as("at will").isTrue();
    }

    @Test
    void aChargeAtFullSpeedAddsAllOfIt() {
        SpecialMove.Charge full = new SpecialMove.Charge("Charge", false);
        Combatant xorn = new Combatant(beast(full).build());
        TurnApi turn = Skirmish.on(Grid.open(24, 12), xorn).turnOf(xorn, 10);
        assertThat(turn.charge(full)).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(10 + SPEED);
        assertThat(turn.charge(CHARGE)).as("not its own").isFalse();
    }

    @ParameterizedTest
    @EnumSource(names = {"PRONE", "GRAPPLED", "STUNNED"})
    void whoLiesProneIsHeldOrCannotActDoesNotCharge(Condition condition) {
        Combatant troll = new Combatant(beast(CHARGE).build());
        Skirmish skirmish = Skirmish.on(Grid.open(24, 12), troll);
        TurnApi turn = skirmish.turnOf(troll, SPEED);
        troll.addCondition(condition);
        assertThat(turn.charge(CHARGE)).isFalse();
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(turn.resources().movementFt()).isEqualTo(SPEED);
        assertThat(skirmish.events()).isEmpty();
    }

    // ---- rampage -------------------------------------------------------------------------------

    /** A gnoll beside a hero with as many Hit Points of 100 as given, and another hero three cells further off. */
    private static final class Pack {
        final Combatant gnoll = new Combatant(beast(RAMPAGE).build());
        final Combatant near = Skirmish.hero("near", 100, at(6, 5));
        final Combatant far = Skirmish.hero("far", 100, at(9, 5));
        final Skirmish skirmish = Skirmish.on(Grid.open(24, 12), gnoll, near, far);
        final TurnApi turn = skirmish.turnOf(gnoll, SPEED);

        Pack(int hp) {
            near.takeDamage(100 - hp);
        }

        /** Round the near hero, to the cell beside the far one. */
        static Route toTheFarHero() {
            return route(HOME, at(6, 6), at(7, 6), at(8, 5));
        }
    }

    @Test
    void aRampageIsAWalkOfHalfTheSpeedAndAnAttack() {
        Pack pack = new Pack(50);
        assertThat(pack.turn.attack(pack.near, REND)).hasValue(10);
        assertThat(pack.turn.rampage(RAMPAGE, pack.far, Pack.toTheFarHero())).isTrue();
        assertThat(pack.gnoll.position()).isEqualTo(at(8, 5));
        assertThat(pack.far.hp()).isEqualTo(90);
        assertThat(pack.turn.resources().movementFt()).as("the walk is its own, not the turn's").isEqualTo(SPEED);
        assertThat(pack.turn.resources().bonus()).isFalse();
        assertThat(pack.skirmish.events()).extracting(e -> e.getClass().getSimpleName())
                .containsExactly("Attack", "AbilityUse", "Move", "Attack");
        assertThat(pack.skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(used("Rampage", BONUS_ACTION));
        pack.near.setPosition(at(7, 5));
        TurnApi next = pack.skirmish.turnOf(pack.gnoll, SPEED);
        assertThat(next.attack(pack.near, REND)).isPresent();
        assertThat(next.attack(pack.near, REND)).as("one attack a turn").isEmpty();
        assertThat(next.resources().hurtTheBloodied()).as("there would be a reason for it").isTrue();
        assertThat(next.availableMoves()).as("once a day").isEmpty();
        assertThat(next.rampage(RAMPAGE, pack.near, null)).isFalse();
    }

    /** "To a creature that is already Bloodied": at half its Hit Points or fewer before the hit, not because of it. */
    @Test
    void theCreatureMustHaveBeenBloodiedBeforeTheHit() {
        Pack pack = new Pack(51);
        assertThat(pack.turn.rampage(RAMPAGE, pack.near, null)).as("before any attack").isFalse();
        assertThat(pack.turn.attack(pack.near, REND)).hasValue(10);
        assertThat(pack.near.isBloodied()).isTrue();
        assertThat(pack.turn.resources().hurtTheBloodied()).isFalse();
        assertThat(pack.turn.rampage(RAMPAGE, pack.near, null)).isFalse();
        TurnApi next = pack.skirmish.turnOf(pack.gnoll, SPEED);
        assertThat(next.attack(pack.near, REND)).isPresent();
        assertThat(next.rampage(RAMPAGE, pack.near, null)).isTrue();
        assertThat(pack.near.hp()).isEqualTo(51 - 30);
    }

    @Test
    void anAttackThatDoesNoDamageIsNoReasonForIt() {
        Combatant gnoll = new Combatant(beast(RAMPAGE).build());
        Combatant ghost = new Combatant(Skirmish.spec("ghost", Side.PARTY, 100, at(6, 5))
                .damageResponses(Map.of(DamageType.SLASHING, DamageResponse.IMMUNE)).build());
        ghost.takeDamage(60);
        TurnApi turn = Skirmish.on(Grid.open(24, 12), gnoll, ghost).turnOf(gnoll, SPEED);
        assertThat(turn.attack(ghost, REND)).hasValue(0);
        assertThat(turn.rampage(RAMPAGE, ghost, null)).isFalse();
        assertThat(turn.resources().bonus()).isTrue();
    }

    /** A rampage is the creature's own Bonus Action: of three attacks in one turn the bard is credited with the last alone. */
    @Test
    void theAttackOfARampageIsNoGiftOfHaste() {
        Pack pack = new Pack(50);
        pack.gnoll.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, null, false));
        TurnApi turn = TurnActions.begin(pack.gnoll, new TurnResources(SPEED, 1), pack.skirmish.resolvers());

        assertThat(turn.attack(pack.near, REND)).isPresent();
        assertThat(turn.rampage(RAMPAGE, pack.near, null)).isTrue();
        assertThat(pack.skirmish.of(CombatEvent.Attack.class)).hasSize(2);
        assertThat(pack.skirmish.of(CombatEvent.BuffBoost.class)).isEmpty();

        assertThat(turn.attack(pack.near, REND)).hasValue(10);
        assertThat(pack.skirmish.of(CombatEvent.BuffBoost.class)).containsExactly(new CombatEvent.BuffBoost("bard", "haste", BEAST, 1, 10));
    }

    @Test
    void aRampageThatWouldComeToNothingIsRefused() {
        Pack pack = new Pack(50);
        assertThat(pack.turn.attack(pack.near, REND)).isPresent();
        int logged = pack.skirmish.events().size();
        assertThat(pack.turn.rampage(RAMPAGE, pack.far, null)).as("out of reach").isFalse();
        assertThat(pack.turn.rampage(RAMPAGE, pack.far, route(HOME, at(6, 6)))).as("the walk ends out of reach").isFalse();
        assertThat(pack.turn.rampage(RAMPAGE, pack.far, route(HOME, at(6, 6), at(7, 7), at(8, 7), at(8, 6)))).as("20 ft").isFalse();
        assertThat(pack.turn.rampage(new SpecialMove.Rampage("Rampage", FIST, new Usage.PerDay(1)), pack.near, null)).as("not its own").isFalse();
        pack.far.takeDamage(1000);
        assertThat(pack.turn.rampage(RAMPAGE, pack.far, Pack.toTheFarHero())).as("down").isFalse();
        assertThat(pack.skirmish.events()).hasSize(logged);
        assertThat(pack.turn.rampage(RAMPAGE, pack.near, null)).as("nothing was spent").isTrue();
    }

    /** The walk leaves the reach of the hero it began beside, who strikes; knocked down, the gnoll does not arrive and makes no attack. */
    @Test
    void theWalkProvokesAndMayBeCutShort() {
        Rider prone = Rider.of(Condition.PRONE, Rider.Until.OPEN);
        AttackProfile trip = AttackProfile.builder("Trip", AttackKind.MELEE, 20, Dice.of(0, 1, 3), DamageType.BLUDGEONING).reachFt(5).onHit(prone).build();
        Combatant gnoll = new Combatant(beast(RAMPAGE).build());
        Combatant near = new Combatant(Skirmish.spec("near", Side.PARTY, 100, at(6, 5)).attacks(List.of(trip)).build());
        near.takeDamage(60);
        Combatant far = Skirmish.hero("far", 100, at(9, 5));
        Skirmish skirmish = Skirmish.on(Grid.open(24, 12), gnoll, near, far);
        TurnApi turn = skirmish.turnOf(gnoll, SPEED);
        assertThat(turn.attack(near, REND)).isPresent();
        assertThat(turn.rampage(RAMPAGE, far, Pack.toTheFarHero())).isTrue();
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).singleElement().extracting(CombatEvent.Opportunity::damage).isEqualTo(3);
        assertThat(gnoll.position()).isEqualTo(at(7, 6));
        assertThat(far.hp()).isEqualTo(100);
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(turn.availableMoves()).isEmpty();
    }

    /** Struck down on the walk, it attacks nobody, though the one it was after stands beside it. */
    @Test
    void whoFallsOnTheWalkMakesNoAttack() {
        Combatant gnoll = new Combatant(beast(RAMPAGE).build());
        Combatant near = new Combatant(Skirmish.spec("near", Side.PARTY, 100, at(6, 5)).attacks(List.of(FIST)).build());
        near.takeDamage(60);
        Combatant beside = Skirmish.hero("beside", 100, at(5, 6));
        Skirmish skirmish = Skirmish.on(Grid.open(24, 12), gnoll, near, beside);
        TurnApi turn = skirmish.turnOf(gnoll, SPEED);
        assertThat(turn.attack(near, REND)).isPresent();
        gnoll.takeDamage(99);
        turn.rampage(RAMPAGE, beside, route(HOME, at(4, 5)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(gnoll.isConscious()).isFalse();
        assertThat(beside.hp()).isEqualTo(100);
    }

    /** A creature that holds somebody in a way that keeps the attack of its rampage off them cannot go on at them. */
    @Test
    void aRampageAtWhomItsHoldSparesIsRefused() {
        AttackProfile jaws = AttackProfile.builder("Jaws", AttackKind.MELEE, 20, Dice.of(0, 1, 3), DamageType.PIERCING).reachFt(5)
                .onHit(new Rider(Set.of(Condition.GRAPPLED), Rider.Until.OPEN, null,
                        Limits.NONE.withHold(new Limits.Hold(15, false, 5, 1, "Rend")), null, false)).build();
        Combatant gnoll = new Combatant(beast(RAMPAGE).attacks(List.of(jaws, REND)).build());
        Combatant held = Skirmish.hero("held", 100, at(6, 5));
        Combatant other = Skirmish.hero("other", 100, at(5, 6));
        held.takeDamage(60);
        TurnApi turn = Skirmish.on(Grid.open(24, 12), gnoll, held, other).turnOf(gnoll, SPEED);
        assertThat(turn.attack(held, jaws)).hasValue(3);
        assertThat(held.isHeldBy(gnoll)).isTrue();
        assertThat(turn.rampage(RAMPAGE, held, null)).isFalse();
        assertThat(turn.rampage(RAMPAGE, other, null)).isTrue();
    }

    // ---- teleport ------------------------------------------------------------------------------

    @Test
    void aTeleportProvokesNothingAndBreaksHolds() {
        AttackProfile grab = AttackProfile.builder("Grab", AttackKind.MELEE, 20, Dice.of(0, 1, 3), DamageType.BLUDGEONING).reachFt(5)
                .onHit(new Rider(Set.of(Condition.GRAPPLED), Rider.Until.OPEN, null,
                        Limits.NONE.withHold(new Limits.Hold(15, false, 5, 1, null)), null, false)).build();
        Combatant dog = new Combatant(beast(BLINK).build());
        Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, 100, at(6, 5)).attacks(List.of(grab)).build());
        Skirmish skirmish = Skirmish.on(Grid.open(24, 12), dog, hero);
        assertThat(skirmish.turnOf(hero, SPEED).attack(dog, grab)).isPresent();
        assertThat(dog.isHeld()).isTrue();
        TurnApi turn = skirmish.turnOf(dog, 0);
        assertThat(turn.teleport(BLINK, at(13, 5))).isTrue();
        assertThat(dog.position()).isEqualTo(at(13, 5));
        assertThat(dog.isHeld()).isFalse();
        assertThat(turn.resources().movementFt()).as("free, it has the movement of its Speed").isEqualTo(SPEED);
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(used("Teleport", BONUS_ACTION));
        List<CombatEvent> all = skirmish.events();
        assertThat(all.get(all.indexOf(used("Teleport", BONUS_ACTION)) + 1)).isEqualTo(
                new CombatEvent.Move(BEAST, HOME, at(13, 5), 40, List.of(HOME, at(13, 5))));
    }

    @Test
    void aTeleportThatCostsTheActionLeavesNoAttack() {
        SpecialMove.Teleport far = new SpecialMove.Teleport("Teleport", Cost.ACTION, 120, new Usage.AtWill());
        Combatant demon = new Combatant(beast(far).extraAttacks(2).build());
        Combatant hero = Skirmish.hero("hero", 100, at(20, 5));
        Skirmish skirmish = Skirmish.on(Grid.open(24, 12), demon, hero);
        TurnApi turn = skirmish.turnOf(demon, SPEED);
        assertThat(turn.teleport(far, at(19, 5))).isTrue();
        assertThat(turn.attack(hero, REND)).isEmpty();
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(turn.teleport(far, HOME)).isFalse();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(used("Teleport", "action"));
        assertThat(skirmish.turnOf(demon, SPEED).teleport(far, HOME)).as("at will").isTrue();
    }

    @Test
    void aTeleportThatCannotLandIsRefused() {
        Combatant dog = new Combatant(beast(BLINK).build());
        Combatant hero = Skirmish.hero("hero", 100, at(8, 5));
        Skirmish skirmish = Skirmish.on(Grid.open(24, 12), dog, hero);
        TurnApi turn = skirmish.turnOf(dog, SPEED);
        assertThat(turn.teleport(BLINK, at(14, 5))).as("45 ft").isFalse();
        assertThat(turn.teleport(BLINK, hero.position())).as("taken").isFalse();
        assertThat(turn.teleport(BLINK, HOME)).as("where it is").isFalse();
        assertThat(turn.teleport(new SpecialMove.Teleport("Teleport", Cost.BONUS_ACTION, 60, new Usage.AtWill()), at(6, 5))).as("not its own").isFalse();
        dog.addCondition(Condition.STUNNED);
        assertThat(turn.teleport(BLINK, at(6, 5))).as("Incapacitated").isFalse();
        assertThat(skirmish.events()).isEmpty();
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(turn.availableMoves()).containsExactly(BLINK);
    }

    /** A Recharge move is counted, rolled for and logged as a Recharge action is, from a stream of its own name. */
    @Test
    void aSpentTeleportRollsToRecharge() {
        Combatant dog = new Combatant(beast(BLINK).build());
        Skirmish skirmish = Skirmish.on(Grid.open(24, 12), dog);
        skirmish.resolvers().saveActions().rechargeAtTurnStart(dog);
        assertThat(skirmish.events()).as("nothing spent, nothing rolled").isEmpty();
        assertThat(skirmish.turnOf(dog, SPEED).teleport(BLINK, at(6, 5))).isTrue();
        assertThat(skirmish.turnOf(dog, SPEED).teleport(BLINK, at(7, 5))).isFalse();
        for (int turns = 0; turns < 20 && skirmish.turnOf(dog, SPEED).availableMoves().isEmpty(); turns++) {
            skirmish.resolvers().saveActions().rechargeAtTurnStart(dog);
        }
        List<CombatEvent.Recharge> rolls = skirmish.of(CombatEvent.Recharge.class);
        assertThat(rolls).isNotEmpty().allMatch(r -> r.ability().equals("Teleport") && r.recharged() == r.d6() >= 4);
        assertThat(rolls.getLast().recharged()).isTrue();
        assertThat(skirmish.turnOf(dog, SPEED).teleport(BLINK, at(7, 5))).isTrue();
    }

    // ---- what a creature may have --------------------------------------------------------------

    @Test
    void aMoveHasANameOfItsOwnAndPaysOnItsTurn() {
        SaveAction roar = new SaveAction("Charge", Cost.ACTION, new Area.Single(5), Ability.STR, 15, Dice.of(0, 1, 5), DamageType.THUNDER,
                List.of(), false, false, new Usage.AtWill(), List.of(), null, null);
        CombatantSpec.Builder twice = beast(CHARGE, new SpecialMove.Charge("Charge", false));
        assertThatThrownBy(twice::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name of its own");
        CombatantSpec.Builder asASaveAction = beast(CHARGE).saveActions(List.of(roar));
        assertThatThrownBy(asASaveAction::build).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("name of its own");
        assertThat(beast(CHARGE, BLINK, RAMPAGE).build().toBuilder().build().specialMoves()).containsExactly(CHARGE, BLINK, RAMPAGE);
        AttackProfile bow = Skirmish.ranged("Bow", 5);
        Usage usage = new Usage.AtWill();
        assertThatThrownBy(() -> new SpecialMove.Rampage("Rampage", bow, usage)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new SpecialMove.Teleport("Teleport", Cost.BONUS_ACTION, 0, usage)).isInstanceOf(IllegalArgumentException.class);
        assertThat(Stream.of(Cost.LEGENDARY, Cost.NOTHING)).isNotEmpty().allSatisfy(cost ->
                assertThatThrownBy(() -> new SpecialMove.Teleport("Teleport", cost, 30, usage)).isInstanceOf(IllegalArgumentException.class));
    }
}
