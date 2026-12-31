package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AuraOfProtectionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.CountercharmFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DangerSenseFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * How likely a creature is to fail a save, asked before anything is rolled. Against DC 11 with nothing added a plain roll fails half the
 * time, with Advantage a quarter of the time and with Disadvantage three quarters.
 */
class ChanceToFailTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final double CLOSE = 1e-12;
    private static final int DC = 11;
    private static final String HERO = "hero";

    private static CombatantSpec.Builder spec(Feature... features) {
        return Skirmish.spec(HERO, Side.PARTY, 100, at(6, 5))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, 1), ResourceSpec.longRest(ResourceIds.INDOMITABLE, 1)))
                .features(List.of(features).stream().map(FeatureFactory::shared).toList());
    }

    private static Combatant hero(Feature... features) {
        return new Combatant(spec(features).build());
    }

    private static SavingThrow save(Ability ability) {
        return SavingThrow.against(ability, DC);
    }

    private static double chance(Combatant saver, SavingThrow save) {
        return new Rolls(Skirmish.on(OPEN, saver).ctx()).chanceToFail(saver, save);
    }

    @ParameterizedTest
    @CsvSource({"11, 0.5", "2, 0.05", "1, 0", "21, 1", "30, 1", "16, 0.75"})
    void isTheShareOfTheDieThatDoesNotReachTheDc(int dc, double fails) {
        assertThat(chance(hero(), SavingThrow.against(Ability.WIS, dc))).isCloseTo(fails, within(CLOSE));
    }

    @Test
    void conditionsCountAsInTheRoll() {
        Combatant held = hero();
        held.addCondition(Condition.RESTRAINED);
        assertThat(chance(held, save(Ability.DEX))).as("Restrained, Dexterity").isCloseTo(0.75, within(CLOSE));
        assertThat(chance(held, save(Ability.WIS))).isCloseTo(0.5, within(CLOSE));

        Combatant paralyzed = hero();
        paralyzed.addCondition(Condition.PARALYZED);
        assertThat(chance(paralyzed, save(Ability.DEX))).as("fails without a roll").isEqualTo(1);
        assertThat(chance(paralyzed, save(Ability.WIS))).isCloseTo(0.5, within(CLOSE));
    }

    @Test
    void dangerSenseCountsWhileItsBearerCanAct() {
        Combatant barbarian = hero(new DangerSenseFeature());
        assertThat(chance(barbarian, save(Ability.DEX))).isCloseTo(0.25, within(CLOSE));

        barbarian.addCondition(Condition.INCAPACITATED);
        assertThat(chance(barbarian, save(Ability.DEX))).isCloseTo(0.5, within(CLOSE));
    }

    @Test
    void rageCountsForStrengthWhileItLasts() {
        Combatant barbarian = hero(new RageFeature(2, false));
        Skirmish skirmish = Skirmish.on(OPEN, barbarian);
        Rolls rolls = new Rolls(skirmish.ctx());
        assertThat(rolls.chanceToFail(barbarian, save(Ability.STR))).isCloseTo(0.5, within(CLOSE));

        skirmish.turnOf(barbarian, 30).startLastingFeature();
        assertThat(rolls.chanceToFail(barbarian, save(Ability.STR))).isCloseTo(0.25, within(CLOSE));
        assertThat(rolls.chanceToFail(barbarian, save(Ability.DEX))).isCloseTo(0.5, within(CLOSE));
    }

    @Test
    void magicResistanceCountsAgainstASpellAndNotAgainstABreath() {
        Combatant resistant = hero(new MonsterTraits.MagicResistance());
        assertThat(chance(resistant, save(Ability.DEX).ofMagic(true))).isCloseTo(0.25, within(CLOSE));
        assertThat(chance(resistant, save(Ability.DEX))).isCloseTo(0.5, within(CLOSE));
    }

    @Test
    void whoIsProofAgainstMagicCannotFailAgainstASpell() {
        Combatant rakshasa = hero(new MonsterTraits.GreaterMagicResistance());
        rakshasa.addCondition(Condition.PARALYZED);
        assertThat(chance(rakshasa, save(Ability.DEX).ofMagic(true))).isZero();
        assertThat(chance(rakshasa, save(Ability.DEX))).isEqualTo(1);
    }

    /** A paladin with Charisma 16 adds 3 to the saves of its side within 10 ft of it: the hero stands in column 6. */
    @ParameterizedTest
    @CsvSource({"5, 0.35", "4, 0.35", "3, 0.5"})
    void anAuraCountsWithinTenFeetOfWhoHasIt(int column, double fails) {
        Combatant paladin = new Combatant(CombatantSpec
                .builder("paladin", "paladin", Side.PARTY, 5, AbilityScores.of(10, 10, 10, 10, 10, 16), 10, 100)
                .position(at(column, 5)).features(List.of(AuraOfProtectionFeature::new)).build());
        Combatant ally = hero();
        Skirmish skirmish = Skirmish.on(OPEN, ally, paladin);

        assertThat(new Rolls(skirmish.ctx()).chanceToFail(ally, save(Ability.WIS))).isCloseTo(fails, within(CLOSE));
    }

    @Test
    void theFormOfABeastSavesWithTheBeastsBonus() {
        Combatant druid = hero();
        CombatantSpec bear = Skirmish.spec("bear", Side.ENEMY, 34, at(1, 1)).saveBonuses(Map.of(Ability.STR, 6)).build();
        assertThat(chance(druid, save(Ability.STR))).isCloseTo(0.5, within(CLOSE));

        druid.enterForm(bear);
        assertThat(chance(druid, save(Ability.STR))).isCloseTo(0.2, within(CLOSE));
    }

    /** The four faces of a d4 one by one: at DC 2 only a 1 on it leaves nothing to fail, and no mean of the die says so. */
    @Test
    void theDiceOfABlessAreTakenAtEveryFace() {
        Combatant blessed = hero();
        blessed.applyBuff(new BuffSpec("bless", "cleric", 10, null, Dice.of(1, 4), 0, false, null, false));

        assertThat(chance(blessed, save(Ability.WIS))).isCloseTo(0.375, within(CLOSE));
        // Needed on the d20 is 1, 0, -1 or -2: nothing fails. With the DC at 23 it is 22 to 19: 1, 1, 0.95 and 0.9.
        assertThat(chance(blessed, SavingThrow.against(Ability.WIS, 2))).isZero();
        assertThat(chance(blessed, SavingThrow.against(Ability.WIS, 23))).isCloseTo(0.9625, within(CLOSE));
    }

    /** A bard beside the hero would have a failed save against a fear rolled again, with Advantage: half of a quarter of the time it fails both. */
    @Test
    void anAllysReactionThatWouldHaveItRolledAgainCounts() {
        Combatant hero = hero();
        Combatant bard = new Combatant(Skirmish.spec("bard", Side.PARTY, 100, at(7, 5)).features(List.of(CountercharmFeature::new)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, bard);
        Rolls rolls = new Rolls(skirmish.ctx());
        SavingThrow fear = save(Ability.WIS).withConditionAtStake(true).withMindAtStake(Condition.FRIGHTENED, Condition.FRIGHTENED);

        assertThat(rolls.chanceToFail(hero, fear)).isCloseTo(0.125, within(CLOSE));
        assertThat(rolls.chanceToFail(hero, save(Ability.WIS))).as("no fear").isCloseTo(0.5, within(CLOSE));

        skirmish.ctx().reactions().spend(bard);
        assertThat(rolls.chanceToFail(hero, fear)).as("the Reaction is gone").isCloseTo(0.5, within(CLOSE));
    }

    /** What is rolled comes out as often as was said, with a Bless and an ally's Reaction together. */
    @Test
    void theRollsComeOutAsSaid() {
        Combatant hero = hero();
        hero.applyBuff(new BuffSpec("bless", "cleric", 10, null, Dice.of(1, 4), 0, false, null, false));
        Combatant bard = new Combatant(Skirmish.spec("bard", Side.PARTY, 100, at(7, 5)).features(List.of(CountercharmFeature::new)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, bard);
        Rolls rolls = new Rolls(skirmish.ctx());
        SavingThrow fear = SavingThrow.against(Ability.WIS, 16).withConditionAtStake(true)
                .withMindAtStake(Condition.FRIGHTENED, Condition.FRIGHTENED);
        double said = rolls.chanceToFail(hero, fear);

        int rolled = 20_000;
        int failed = 0;
        for (int i = 0; i < rolled; i++) {
            skirmish.ctx().reactions().startTurnOf(bard);
            failed += rolls.save("save " + i, hero, fear, "tag " + i).success() ? 0 : 1;
        }

        assertThat((double) failed / rolled).isCloseTo(said, within(0.01));
    }

    @Test
    void askingRollsSpendsAndLogsNothing() {
        Combatant legend = hero(new MonsterTraits.LegendaryResistance(1), new IndomitableFeature(17));
        legend.applyBuff(new BuffSpec("bless", "cleric", 10, null, Dice.of(1, 4), 0, false, null, false));
        Combatant bard = new Combatant(Skirmish.spec("bard", Side.PARTY, 100, at(7, 5)).features(List.of(CountercharmFeature::new)).build());
        Skirmish skirmish = Skirmish.on(OPEN, legend, bard);
        SavingThrow fear = SavingThrow.against(Ability.WIS, 40).withConditionAtStake(true)
                .withMindAtStake(Condition.FRIGHTENED, Condition.FRIGHTENED);

        assertThat(skirmish.turnOf(bard, 30).chanceToFail(legend, fear)).as("neither a way out nor a way of its own counts").isEqualTo(1);

        assertThat(skirmish.events()).isEmpty();
        assertThat(skirmish.ctx().reactions().available(bard)).isTrue();
        assertThat(legend.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(1);
        assertThat(new Rolls(skirmish.ctx()).save("a", legend, fear, "a").success()).as("the one use is still there").isTrue();
    }
}
