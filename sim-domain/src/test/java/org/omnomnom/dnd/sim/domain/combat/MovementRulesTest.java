package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.foe;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.hero;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.ranged;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.Passage;
import org.omnomnom.dnd.sim.domain.grid.Zone;

/**
 * The rules of movement, each test named after the rule it pins. The passing rule (2024, as the owner of the project
 * confirmed it: "Enemies block movement unless incapacitated") is decided in {@link MovementRules#passageFor} and
 * nowhere else, so a change of that rule is a change there and in the tests of this first section.
 */
class MovementRulesTest {

    private static final Grid OPEN = Grid.open(10, 10);
    private static final Cell THERE = at(5, 5);
    private static final int CELL_FT = 5;

    private static Passage passageOf(Combatant mover, Combatant... others) {
        Combatant[] all = new Combatant[others.length + 1];
        all[0] = mover;
        System.arraycopy(others, 0, all, 1, others.length);
        return MovementRules.passageFor(Skirmish.on(OPEN, all).ctx(), mover);
    }

    private static Combatant mover() {
        return hero("mover", 20, at(1, 1));
    }

    // ---- what another creature's cell is to a mover ---------------------------------------------

    @Test
    void anAllysCellIsPassedFreelyAndNotStoppedOn() {
        Passage passage = passageOf(mover(), hero("ally", 20, THERE));

        assertThat(passage.canEnter(THERE)).isTrue();
        assertThat(passage.costFt(THERE)).isEqualTo(CELL_FT);
        assertThat(passage.canStop(THERE)).isFalse();
    }

    @Test
    void anAllyThatIsDownOrIncapacitatedIsStillPassedFreely() {
        Combatant down = hero("down", 20, THERE);
        down.takeDamage(20);
        Combatant stunned = hero("stunned", 20, at(6, 6));
        stunned.addCondition(Condition.STUNNED);

        Passage passage = passageOf(mover(), down, stunned);

        for (Cell cell : List.of(THERE, at(6, 6))) {
            assertThat(passage.canEnter(cell)).as("%s", cell).isTrue();
            assertThat(passage.costFt(cell)).as("%s", cell).isEqualTo(CELL_FT);
            assertThat(passage.canStop(cell)).as("%s", cell).isFalse();
        }
    }

    @Test
    void anOpponentThatCanActBlocksItsCell() {
        Passage passage = passageOf(mover(), foe("opponent", THERE));

        assertThat(passage.canEnter(THERE)).isFalse();
        assertThat(passage.canStop(THERE)).isFalse();
    }

    @Test
    void anOpponentHeldInPlaceButNotIncapacitatedStillBlocks() {
        Combatant restrained = foe("restrained", THERE);
        restrained.addCondition(Condition.RESTRAINED);
        Combatant prone = foe("prone", at(6, 6));
        prone.addCondition(Condition.PRONE);

        Passage passage = passageOf(mover(), restrained, prone);

        assertThat(passage.canEnter(THERE)).isFalse();
        assertThat(passage.canEnter(at(6, 6))).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"INCAPACITATED", "STUNNED", "PARALYZED", "PETRIFIED", "UNCONSCIOUS"})
    void anIncapacitatedOpponentIsPassedAtDoubleCostAndNotStoppedOn(Condition condition) {
        Combatant opponent = foe("opponent", THERE);
        opponent.addCondition(condition);

        Passage passage = passageOf(mover(), opponent);

        assertThat(passage.canEnter(THERE)).isTrue();
        assertThat(passage.costFt(THERE)).isEqualTo(2 * CELL_FT);
        assertThat(passage.canStop(THERE)).isFalse();
    }

    @Test
    void anOpponentAtZeroHitPointsIsPassedAtDoubleCostWhetherDyingOrStable() {
        Combatant dying = foe("dying", THERE);
        dying.takeDamage(100);
        Combatant stable = foe("stable", at(6, 6));
        stable.takeDamage(100);
        stable.stabilize();

        Passage passage = passageOf(mover(), dying, stable);

        for (Cell cell : List.of(THERE, at(6, 6))) {
            assertThat(passage.canEnter(cell)).as("%s", cell).isTrue();
            assertThat(passage.costFt(cell)).as("%s", cell).isEqualTo(2 * CELL_FT);
            assertThat(passage.canStop(cell)).as("%s", cell).isFalse();
        }
    }

    @Test
    void aDeadCreatureIsNoObstacleWhicheverSideItWasOn() {
        Combatant deadOpponent = foe("dead-opponent", THERE);
        deadOpponent.setDead(true);
        Combatant deadAlly = hero("dead-ally", 20, at(6, 6));
        deadAlly.setDead(true);

        Passage passage = passageOf(mover(), deadOpponent, deadAlly);

        for (Cell cell : List.of(THERE, at(6, 6))) {
            assertThat(passage.canEnter(cell)).as("%s", cell).isTrue();
            assertThat(passage.costFt(cell)).as("%s", cell).isEqualTo(CELL_FT);
            assertThat(passage.canStop(cell)).as("%s", cell).isTrue();
        }
    }

    @Test
    void theMoversOwnCellCarriesNoMark() {
        Combatant mover = mover();

        Passage passage = passageOf(mover, foe("opponent", THERE));

        assertThat(passage.canStop(mover.position())).isTrue();
    }

    @Test
    void sidesAreTheMoversOwnSoAMonsterPassesMonstersAndIsBlockedByHeroes() {
        Combatant monster = foe("monster", at(1, 1));
        Skirmish skirmish = Skirmish.on(OPEN, monster, foe("pack-mate", THERE), hero("hero", 20, at(6, 6)));

        Passage passage = MovementRules.passageFor(skirmish.ctx(), monster);

        assertThat(passage.canEnter(THERE)).isTrue();
        assertThat(passage.canEnter(at(6, 6))).isFalse();
    }

    // ---- the passage along a walk ---------------------------------------------------------------

    /**
     * A walk asks about its own cells only, so its passage is worked out from the creatures standing on them. On
     * every one of those cells it must say what the passage for the whole map says, whoever stands there.
     */
    @Test
    void thePassageAlongAWalkSaysOfTheWalksCellsWhatThePassageOfTheWholeMapSays() {
        Combatant mover = mover();
        Combatant down = foe("down", at(3, 3));
        down.takeDamage(down.maxHp());
        Combatant dead = hero("dead", 20, at(4, 4));
        dead.takeDamage(1000);
        Skirmish skirmish = Skirmish.on(
                OPEN, mover, hero("ally", 20, at(2, 2)), down, dead, foe("opponent", THERE), foe("elsewhere", at(8, 2)));
        List<Cell> walk = List.of(at(1, 1), at(2, 2), at(3, 3), at(4, 4), THERE, at(6, 6));

        Passage along = MovementRules.passageAlong(skirmish.ctx(), mover, walk);
        Passage whole = MovementRules.passageFor(skirmish.ctx(), mover);

        for (Cell cell : walk) {
            assertThat(along.canEnter(cell)).as("can enter %s", cell).isEqualTo(whole.canEnter(cell));
            assertThat(along.canStop(cell)).as("can stop on %s", cell).isEqualTo(whole.canStop(cell));
            assertThat(along.costFt(cell)).as("cost of %s", cell).isEqualTo(whole.costFt(cell));
        }
        assertThat(walk.stream().filter(whole::canStop)).containsExactly(at(1, 1), at(4, 4), at(6, 6));
        assertThat(along.costFt(at(3, 3))).as("a downed opponent's cell").isEqualTo(2 * CELL_FT);
        assertThat(along.canEnter(THERE)).as("an opponent's cell").isFalse();
    }

    /** Nobody off the walk is looked at: a creature elsewhere leaves no mark, where the whole map's passage has one. */
    @Test
    void thePassageAlongAWalkSaysNothingOfTheCellsOffIt() {
        Combatant mover = mover();
        Skirmish skirmish = Skirmish.on(OPEN, mover, foe("beside", at(2, 1)), foe("far", at(8, 8)));

        Passage along = MovementRules.passageAlong(skirmish.ctx(), mover, List.of(at(1, 1), at(1, 2), at(1, 3)));

        assertThat(along.canEnter(at(2, 1))).isTrue();
        assertThat(along.canEnter(at(8, 8))).isTrue();
        assertThat(MovementRules.passageFor(skirmish.ctx(), mover).canEnter(at(2, 1))).isFalse();
    }

    // ---- what a creature strikes with -----------------------------------------------------------

    @Test
    void theOpportunityWeaponIsTheStrongestMeleeAttackAndTheFirstOfEquals() {
        Combatant armed = foe("armed", THERE,
                melee("Dagger", 5, 2), ranged("Longbow", 30), melee("Greataxe", 5, 9), melee("Halberd", 10, 9));

        assertThat(MovementRules.opportunityWeapon(armed, mover())).map(AttackProfile::name).contains("Greataxe");
    }

    @Test
    void theStrongestIsTheOneThatDealsTheMostToTheMover() {
        AttackProfile stinger = AttackProfile.builder("Stinger", AttackKind.MELEE, 5, Dice.of(0, 1, 12), DamageType.POISON).reachFt(5).build();
        Combatant armed = foe("armed", THERE, stinger, melee("Claw", 5, 4));
        Combatant undead = new Combatant(Skirmish.spec("undead", Side.PARTY, 100, at(4, 5)).damageResponses(Map.of(DamageType.POISON, DamageResponse.IMMUNE)).build());

        assertThat(MovementRules.opportunityWeapon(armed, mover())).contains(stinger);
        assertThat(MovementRules.opportunityWeapon(armed, undead)).map(AttackProfile::name).contains("Claw");
    }

    @Test
    void aCreatureWithNoMeleeAttackHasNoOpportunityWeapon() {
        assertThat(MovementRules.opportunityWeapon(foe("archer", THERE, ranged("Longbow", 30)), mover())).isEmpty();
        assertThat(MovementRules.opportunityWeapon(foe("unarmed", THERE), mover())).isEmpty();
    }

    /** A creature is taken to hold its main weapon between its turns: what it carries beside that strikes nobody then. */
    @Test
    void aWeaponThatIsNotInHandMakesNoOpportunityAttackAndIsNoThreat() {
        AttackProfile carried = AttackProfile.builder("Shortsword", AttackKind.MELEE, 20, Dice.of(0, 1, 9), DamageType.PIERCING).reachFt(5)
                .wielding(Ability.DEX, AttackProfile.Hold.STOWED).build();
        AttackProfile held = AttackProfile.builder("Dagger", AttackKind.MELEE, 20, Dice.of(0, 1, 2), DamageType.PIERCING).reachFt(5)
                .wielding(Ability.DEX, AttackProfile.Hold.IN_HAND).build();
        Combatant mover = mover();
        Combatant archer = foe("archer", at(2, 1), ranged("Longbow", 30), carried);
        Combatant fencer = foe("fencer", at(1, 2), held, carried);

        assertThat(MovementRules.opportunityWeapon(archer, mover)).isEmpty();
        assertThat(MovementRules.opportunityWeapon(fencer, mover)).contains(held);
        assertThat(MovementRules.threatsTo(Skirmish.on(OPEN, mover, archer, fencer).ctx(), mover)).containsExactly(new Threat(fencer, held));
    }

    @Test
    void aWildShapeFormStrikesWithTheFormsAttack() {
        Combatant druid = foe("druid", THERE, melee("Staff", 5, 3));
        AttackProfile bite = melee("Bite", 5, 1);
        druid.enterForm(Skirmish.spec("beast", Side.PARTY, 10, THERE).attacks(List.of(bite)).build());

        assertThat(MovementRules.opportunityWeapon(druid, mover())).contains(bite);
    }

    // ---- who strikes at a mover -----------------------------------------------------------------

    @Test
    void theThreatsAreTheOpponentsThatCanStrikeInRosterOrderEachWithItsWeaponAndReach() {
        Combatant mover = mover();
        AttackProfile glaive = melee("Glaive", 10, 6);
        AttackProfile claw = melee("Claw", 5, 4);
        Combatant second = foe("second", at(3, 3), claw);
        Combatant first = foe("first", THERE, glaive);
        Skirmish skirmish = Skirmish.on(OPEN, first, mover, hero("ally", 20, at(2, 2)), second);

        List<Threat> threats = MovementRules.threatsTo(skirmish.ctx(), mover);

        assertThat(threats).containsExactly(new Threat(first, glaive), new Threat(second, claw));
        assertThat(threats.get(0).zone()).isEqualTo(new Zone(THERE, 10));
        assertThat(threats.get(1).zone()).isEqualTo(new Zone(at(3, 3), 5));
    }

    @Test
    void aCreatureIsNoThreatWithoutAMeleeAttackOrWhileItCannotReactOrOnceItsReactionIsSpent() {
        Combatant mover = mover();
        AttackProfile claw = melee("Claw", 5, 4);
        Combatant archer = foe("archer", at(2, 1), ranged("Longbow", 30));
        Combatant stunned = foe("stunned", at(1, 2), claw);
        stunned.addCondition(Condition.STUNNED);
        Combatant down = foe("down", at(2, 2), claw);
        down.takeDamage(100);
        Combatant spent = foe("spent", at(0, 1), claw);
        Combatant ready = foe("ready", at(0, 0), claw);
        Combatant ally = new Combatant(Skirmish.spec("ally", Side.PARTY, 20, at(1, 0)).attacks(List.of(claw)).build());
        Skirmish skirmish = Skirmish.on(OPEN, mover, archer, stunned, down, spent, ready, ally);
        skirmish.ctx().reactions().spend(spent);

        assertThat(MovementRules.threatsTo(skirmish.ctx(), mover)).containsExactly(new Threat(ready, claw));

        skirmish.ctx().reactions().startTurnOf(spent);
        stunned.removeCondition(Condition.STUNNED);
        assertThat(MovementRules.threatsTo(skirmish.ctx(), mover))
                .extracting(threat -> threat.creature().id())
                .containsExactly("stunned", "spent", "ready");
    }
}
