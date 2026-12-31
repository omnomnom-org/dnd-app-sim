package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.ranged;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.EnsnaringStrikeFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The vines of Ensnaring Strike: cast on a hit, for the Bonus Action and a slot, and only where they are worth it. */
class EnsnaringStrikeTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final String RANGER = "ranger";
    private static final String WORM = "worm";
    private static final String VINES = "ensnaring-strike";
    private static final int ARROW = 3;
    private static final int NEVER_SAVES = -60;
    private static final int ALWAYS_SAVES = 60;
    private static final AttackProfile BOW = ranged("Bow", ARROW);
    private static final AttackProfile BLADE = melee("Blade", 5, ARROW);
    private static final AttackProfile WILD =
            AttackProfile.builder("Wild shot", AttackKind.RANGED, -60, Dice.of(0, 1, ARROW), DamageType.PIERCING).rangeFt(120).build();

    private static Combatant ranger(SpellcastingSpec.Slot... slots) {
        return new Combatant(Skirmish.spec(RANGER, Side.PARTY, 40, at(2, 5))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(slots), List.of(), List.of(SpellCatalog.ENSNARING_STRIKE), false))
                .attacks(List.of(BOW, BLADE))
                .extraAttacks(1)
                .features(List.of(EnsnaringStrikeFeature::new))
                .build());
    }

    private static Combatant ranger() {
        return ranger(new SpellcastingSpec.Slot(1, 3));
    }

    private static CombatantSpec.Builder worm(String id, int strengthSave) {
        return Skirmish.spec(id, Side.ENEMY, 100, at(10, 5)).saveBonuses(Map.of(Ability.STR, strengthSave));
    }

    private static Combatant worm() {
        return new Combatant(worm(WORM, NEVER_SAVES).build());
    }

    /** One shot of the ranger's, on a turn of its own, in a fight of the two. */
    private static Skirmish shot(Combatant ranger, Combatant target) {
        Skirmish fight = Skirmish.on(OPEN, ranger, target);
        fight.turnOf(ranger, 0).attack(target, BOW);
        return fight;
    }

    @Test
    void aHitCastsItForTheBonusActionAndASlotAndTheCasterConcentratesOnIt() {
        Combatant ranger = ranger();
        Combatant worm = worm();
        Skirmish fight = Skirmish.on(OPEN, ranger, worm);
        TurnApi turn = fight.turnOf(ranger, 0);

        turn.attack(worm, BOW);

        assertThat(turn.resources().bonus()).isFalse();
        assertThat(turn.resources().slotSpent()).isTrue();
        assertThat(ranger.availableSlotLevels()).containsExactly(1);
        assertThat(ranger.concentratingOn()).isEqualTo(VINES);
        assertThat(worm.hasCondition(Condition.RESTRAINED)).isTrue();
        assertThat(worm.effects().holds()).singleElement().satisfies(vines -> assertThat(vines.name()).isEqualTo("Ensnaring Strike"));
        assertThat(worm.effects().holds().getFirst().limits().hold()).isEqualTo(Limits.Hold.ofSpell(ranger.spellSaveDc()));

        fight.resolvers().concentration().end(ranger);
        assertThat(worm.isHeld()).isFalse();
        assertThat(worm.hasCondition(Condition.RESTRAINED)).isFalse();
    }

    @Test
    void aMissCastsNothing() {
        Combatant ranger = ranger(new SpellcastingSpec.Slot(1, 1));
        Combatant worm = worm();
        Skirmish fight = Skirmish.on(OPEN, ranger, worm);
        TurnApi turn = fight.turnOf(ranger, 0);

        turn.attack(worm, WILD);

        assertThat(worm.hp()).isEqualTo(100);
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(ranger.availableSlotLevels()).containsExactly(1);
    }

    @Test
    void aSaveLeavesNothingBehindAndTheTurnsSecondHitCastsNoSecond() {
        Combatant ranger = ranger(new SpellcastingSpec.Slot(1, 2));
        Combatant worm = new Combatant(worm(WORM, ALWAYS_SAVES).build());
        Skirmish fight = Skirmish.on(OPEN, ranger, worm);
        TurnApi turn = fight.turnOf(ranger, 0);

        turn.attack(worm, BOW);
        turn.attack(worm, BOW);

        assertThat(worm.hp()).isEqualTo(100 - 2 * ARROW);
        assertThat(worm.effects().active()).isEmpty();
        assertThat(ranger.concentratingOn()).isNull();
        assertThat(ranger.slotCount(1)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"15, true", "14, false"})
    void itIsCastOnATargetThatHasEnoughHitPointsLeftAfterTheHit(int left, boolean cast) {
        Combatant worm = worm();
        worm.takeDamage(100 - ARROW - left);

        shot(ranger(), worm);

        assertThat(worm.hp()).isEqualTo(left);
        assertThat(worm.isHeld()).isEqualTo(cast);
    }

    @Test
    void aRangerWhoseSlotsAreSpentShootsAndKeepsTheBonusAction() {
        Combatant ranger = ranger(new SpellcastingSpec.Slot(1, 1));
        ranger.spendSlot(1);
        Combatant worm = worm();
        Skirmish fight = Skirmish.on(OPEN, ranger, worm);
        TurnApi turn = fight.turnOf(ranger, 0);

        turn.attack(worm, BOW);

        assertThat(worm.hp()).isEqualTo(100 - ARROW);
        assertThat(worm.isHeld()).isFalse();
        assertThat(turn.resources().bonus()).isTrue();
    }

    @Test
    void aHitThatIsNotWorthTheVinesKeepsTheBonusAction() {
        Combatant ranger = ranger(new SpellcastingSpec.Slot(1, 1));
        ranger.setConcentratingOn("hunters-mark");
        Combatant worm = worm();
        Skirmish fight = Skirmish.on(OPEN, ranger, worm);
        TurnApi turn = fight.turnOf(ranger, 0);

        turn.attack(worm, BOW);

        assertThat(worm.hp()).isEqualTo(100 - ARROW);
        assertThat(turn.resources().bonus()).isTrue();
    }

    @Test
    void itIsNotCastByOneThatConcentratesAlready() {
        Combatant ranger = ranger(new SpellcastingSpec.Slot(1, 1));
        ranger.setConcentratingOn("hunters-mark");
        Combatant worm = worm();

        shot(ranger, worm);

        assertThat(worm.isHeld()).isFalse();
        assertThat(ranger.concentratingOn()).isEqualTo("hunters-mark");
        assertThat(ranger.availableSlotLevels()).containsExactly(1);
    }

    @Test
    void itIsNotCastOnACreatureThatIsHeldAlready() {
        Combatant ranger = ranger(new SpellcastingSpec.Slot(1, 1));
        Combatant worm = worm();
        worm.applyEffect(EffectSpec.of("other", "Pincer", Ending.OPEN, Condition.GRAPPLED)
                .limiting(Limits.NONE.withHold(Limits.Hold.ofSpell(12))));

        shot(ranger, worm);

        assertThat(worm.effects().holds()).hasSize(1);
        assertThat(ranger.availableSlotLevels()).containsExactly(1);
    }

    @ParameterizedTest
    @CsvSource({"RESTRAINED, false", "GRAPPLED, true"})
    void onlyImmunityToBeingRestrainedKeepsItFromBeingCast(Condition immuneTo, boolean cast) {
        Combatant ranger = ranger(new SpellcastingSpec.Slot(1, 1));
        Combatant worm = new Combatant(worm(WORM, NEVER_SAVES).conditionImmunities(Set.of(immuneTo)).build());

        shot(ranger, worm);

        assertThat(worm.isHeld()).isEqualTo(cast);
        assertThat(ranger.availableSlotLevels().isEmpty()).isEqualTo(cast);
    }

    @Test
    void anAttackOutsideTheRangersOwnTurnCastsNothing() {
        Combatant ranger = ranger(new SpellcastingSpec.Slot(1, 1));
        Combatant worm = new Combatant(worm(WORM, NEVER_SAVES).position(at(3, 5)).build());
        Skirmish fight = Skirmish.on(OPEN, ranger, worm);

        fight.turnOf(worm, 30).move(route(at(3, 5), at(4, 5), at(5, 5)));

        assertThat(fight.of(CombatEvent.Opportunity.class)).as("the worm was struck as it left").isNotEmpty();
        assertThat(worm.isHeld()).isFalse();
        assertThat(ranger.availableSlotLevels()).containsExactly(1);
    }

    /** The lowest slot the ranger has, and one more d6 for each level of it above the first. */
    @ParameterizedTest
    @CsvSource({"1, 1", "2, 2", "3, 3"})
    void whatTheVinesCostGrowsWithTheSlot(int slotLevel, int dice) {
        Combatant worm = worm();

        shot(ranger(new SpellcastingSpec.Slot(slotLevel, 1), new SpellcastingSpec.Slot(slotLevel + 1, 1)), worm);

        assertThat(worm.effects().holds().getFirst().limits().ongoing())
                .isEqualTo(new Limits.Ongoing(Dice.of(dice, 6), DamageType.PIERCING, null));
    }

    /** A worm whose second die of the save comes up higher than its first, so that Advantage shows. */
    private static String luckyTheSecondTime() {
        return IntStream.range(0, 100).mapToObj(i -> WORM + i)
                .filter(id -> saveDie(id, Advantage.ADVANTAGE) > saveDie(id, Advantage.NORMAL))
                .findFirst().orElseThrow();
    }

    private static int saveDie(String id, Advantage advantage) {
        return Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream(RANGER + ":" + VINES + ":" + id + ":save"), advantage);
    }

    /** It is a Strength save against a spell, which creatures from size Large make with Advantage. */
    @ParameterizedTest
    @CsvSource({"MEDIUM, false, true", "LARGE, false, false", "HUGE, false, false", "MEDIUM, true, false"})
    void aLargeCreatureAndOneThatResistsMagicSaveWithAdvantage(Size size, boolean resistsMagic, boolean held) {
        String id = luckyTheSecondTime();
        Combatant ranger = ranger();
        List<FeatureFactory> traits = resistsMagic ? List.of(MonsterTraits.MagicResistance::new) : List.of();
        Combatant worm = new Combatant(worm(id, ranger.spellSaveDc() - saveDie(id, Advantage.ADVANTAGE))
                .size(size).features(traits).build());

        shot(ranger, worm);

        assertThat(worm.isHeld()).isEqualTo(held);
    }

    @Test
    void aLegendaryResistanceIsSpentOnIt() {
        Combatant worm = new Combatant(worm(WORM, NEVER_SAVES).features(List.of(() -> new MonsterTraits.LegendaryResistance(1))).build());

        shot(ranger(), worm);

        assertThat(worm.isHeld()).isFalse();
    }

    /** The policy shoots as it always does and never takes it for a spell of its action: the vines come with the hit. */
    @Test
    void thePolicyCastsItByHittingAndNeverAsAnActionOfItsOwn() {
        Combatant ranger = ranger();
        Combatant worm = worm();
        Encounter fight = Encounter.builder(OPEN, List.of(ranger, worm), new LabeledRandom(1))
                .policyFor(c -> c == ranger ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).build();
        fight.rollInitiative();

        fight.runRound();
        fight.runRound();

        assertThat(worm.hasCondition(Condition.RESTRAINED)).isTrue();
        assertThat(ranger.availableSlotLevels()).containsExactly(1);
        assertThat(ranger.slotCount(1)).isEqualTo(2);
        assertThat(worm.hp()).isLessThan(100 - 2 * ARROW);
    }

    @Test
    void theCreatureHeldPaysAtTheStartOfItsTurns() {
        Combatant ranger = ranger();
        Combatant worm = worm();
        TurnPolicy shootsOnce = turn -> {
            if (!turn.enemies().getFirst().isHeld()) {
                turn.attack(turn.enemies().getFirst(), BOW);
            }
        };
        Encounter fight = Encounter.builder(OPEN, List.of(ranger, worm), new LabeledRandom(1))
                .policyFor(c -> c == ranger ? shootsOnce : TurnPolicy.IDLE).build();
        fight.rollInitiative();

        fight.runRound();
        fight.runRound();

        assertThat(worm.hp()).isBetween(100 - ARROW - 12, 100 - ARROW - 1);
    }
}
