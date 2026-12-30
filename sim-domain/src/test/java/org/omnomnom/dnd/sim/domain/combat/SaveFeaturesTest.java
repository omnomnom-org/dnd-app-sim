package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.ai.TacticsWeights;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveResult;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.DangerSenseFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DisciplinedSurvivorFeature;
import org.omnomnom.dnd.sim.domain.content.feature.EvasionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.content.feature.MartialArtsFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/** What the features of a hero do for its saving throws, and what is at stake in each save of a fight. */
class SaveFeaturesTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final int LEVEL = 17;
    private static final int NEVER = -60;
    private static final int ALWAYS = 60;
    private static final String HERO = "hero";
    private static final String TAG = "tag";
    private static final CombatEvent.AbilityUse INDOMITABLE = CombatEvent.AbilityUse.harmless(HERO, "Indomitable", "none");
    private static final CombatEvent.AbilityUse SURVIVED = CombatEvent.AbilityUse.harmless(HERO, "Disciplined Survivor", "none");

    /** Notes the saves it is asked about. */
    private static final class Asked implements Feature {
        private final List<SavingThrow> saves = new ArrayList<>();

        @Override
        public String id() {
            return "asked";
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            saves.add(save);
            return Circumstances.NONE;
        }
    }

    private static CombatantSpec.Builder heroSpec(int saveBonus, Feature... features) {
        return Skirmish.spec(HERO, Side.PARTY, 100, at(6, 5)).resources(
                        List.of(ResourceSpec.longRest(ResourceIds.INDOMITABLE, 3), ResourceSpec.longRest(ResourceIds.FOCUS, 3),
                                ResourceSpec.longRest(ResourceIds.RAGE, 1)))
                .saveBonuses(Map.of(Ability.STR, saveBonus, Ability.DEX, saveBonus, Ability.CON, saveBonus, Ability.WIS, saveBonus))
                .features(List.of(features).stream().map(FeatureFactory::shared).toList());
    }

    private static Combatant aHero(int saveBonus, Feature... features) {
        return new Combatant(heroSpec(saveBonus, features).build());
    }

    private static SaveAction breath(Ability save, int damage, Rider... onFail) {
        return new SaveAction("Breath", SaveAction.Cost.ACTION, new Area.Cone(30), save, 15, Dice.of(0, 1, damage), DamageType.FIRE, List.of(),
                true, false, new SaveAction.Usage.AtWill(), List.of(onFail), null, null);
    }

    /** A dragon beside the hero uses the action on it. */
    private static Skirmish breathed(Combatant hero, SaveAction breath) {
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(5, 5)).saveActions(List.of(breath)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, dragon);
        skirmish.turnOf(dragon, SPEED).useSaveAction(breath, hero.position());
        return skirmish;
    }

    private static SavingThrow held(Ability ability) {
        return SavingThrow.against(ability, 15).withConditionAtStake(true);
    }

    // ---- what is at stake ----------------------------------------------------------------------

    /** The damage of a failure, after Evasion and after what the creature resists. */
    @ParameterizedTest
    @CsvSource({"DEX, false, false, 40", "DEX, true, false, 20", "CON, true, false, 40", "DEX, true, true, 10", "CON, false, true, 20"})
    void aSaveActionPutsTheDamageOfAFailureAtStake(Ability ability, boolean evades, boolean resists, int atStake) {
        Asked asked = new Asked();
        CombatantSpec.Builder spec = evades ? heroSpec(ALWAYS, asked, new EvasionFeature()) : heroSpec(ALWAYS, asked);
        breathed(new Combatant(spec.damageResponses(resists ? Map.of(DamageType.FIRE, DamageResponse.RESISTANT) : Map.of()).build()),
                breath(ability, 40));
        assertThat(asked.saves).containsExactly(SavingThrow.against(ability, 15).withDamageAtStake(atStake));
    }

    @Test
    void aSpellPutsItsDamageOrItsConditionAtStakeAndDamageTheConcentration() {
        Asked asked = new Asked();
        Combatant hero = aHero(ALWAYS, asked);
        Combatant mage = new Combatant(Skirmish.spec("mage", Side.ENEMY, 100, at(3, 5)).spellcasting(new SpellcastingSpec(Ability.INT,
                List.of(new SpellcastingSpec.Slot(3, 2)), List.of(),
                List.of(flatFire(), SpellCatalog.HYPNOTIC_PATTERN), false)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, mage);
        skirmish.turnOf(mage, SPEED).castSpell(flatFire(), hero);
        skirmish.turnOf(mage, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, hero);
        hero.setConcentratingOn("something");
        skirmish.applier().deal(mage, hero, Damage.of(DamageType.COLD, 30));

        int dc = mage.spellSaveDc();
        assertThat(asked.saves).containsExactly(
                SavingThrow.against(Ability.DEX, dc).ofMagic(true).withDamageAtStake(24),
                SavingThrow.against(Ability.WIS, dc).ofMagic(true).withConditionAtStake(true)
                        .withMindAtStake(Condition.INCAPACITATED, Condition.CHARMED),
                SavingThrow.against(Ability.CON, 15).withConcentrationAtStake());
    }

    /** A spell knows of Evasion as a breath does: with 24 at stake at 48 Hit Points a hero would roll again, with 12 it bears it. */
    @ParameterizedTest
    @CsvSource({"false, 24, 1", "true, 12, 0"})
    void aSpellPutsWhatEvasionLeavesOfItAtStake(boolean evades, int atStake, int uses) {
        Asked asked = new Asked();
        Combatant hero = evades ? aHero(NEVER, asked, new IndomitableFeature(LEVEL), new EvasionFeature()) : aHero(NEVER, asked, new IndomitableFeature(LEVEL));
        hero.setHp(48);
        Combatant mage = new Combatant(Skirmish.spec("mage", Side.ENEMY, 100, at(3, 5)).spellcasting(new SpellcastingSpec(Ability.INT,
                List.of(new SpellcastingSpec.Slot(3, 1)), List.of(), List.of(flatFire()), false)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, mage);
        skirmish.turnOf(mage, SPEED).castSpell(flatFire(), hero);
        assertThat(asked.saves).extracting(SavingThrow::damageAtStake).containsExactly(atStake);
        assertThat(hero.hp()).isEqualTo(48 - atStake);
        assertThat(hero.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(3 - uses);
    }

    /** Whoever is knocked down gets up for half a walk, and spends nothing on that; a breath that takes much is another matter, and so is a poison. */
    @ParameterizedTest
    @CsvSource({"PRONE, 10, 0", "PRONE, 26, 1", "POISONED, 10, 1"})
    void toBeKnockedDownIsNotWorthAReroll(Condition condition, int damage, int uses) {
        Combatant fighter = aHero(NEVER, new IndomitableFeature(LEVEL));
        breathed(fighter, breath(Ability.STR, damage, Rider.of(condition, Rider.Until.OPEN)));
        assertThat(fighter.hasCondition(condition)).isTrue();
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(3 - uses);
    }

    private static Spell flatFire() {
        return new Spell("fire", "Fire", 3, Spell.CastingTime.ACTION, 60, false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, 24), DamageType.FIRE,
                        SpellKind.OnSuccess.HALF));
    }

    @ParameterizedTest
    @CsvSource({"100, false, false, 0, false", "100, true, false, 0, true", "100, false, true, 0, true", "100, false, false, 25, false",
            "100, false, false, 26, true", "40, false, false, 11, true", "0, true, true, 50, false"})
    void aRerollIsForMoreThanAQuarterOfTheHitPointsLeft(int hp, boolean condition, boolean concentration, int damage, boolean worthIt) {
        Combatant hero = aHero(0);
        hero.setHp(hp);
        SavingThrow save = SavingThrow.against(Ability.DEX, 15).withConditionAtStake(condition).withDamageAtStake(damage);
        assertThat((concentration ? save.withConcentrationAtStake() : save).isWorthAReroll(hero)).isEqualTo(worthIt);
    }

    /** The engine cannot ask the policy, which walks past a blow by the same measure. */
    @Test
    void thePolicyBearsTheSameShare() {
        assertThat(SavingThrow.SHARE_OF_HIT_POINTS_TO_BEAR).isEqualTo(TacticsWeights.DEFAULT_PROVOKE_TOLERANCE);
    }

    // ---- rolled again --------------------------------------------------------------------------

    /** "you can reroll it with a bonus equal to your Fighter level. You must use the new roll": also when that is the worse one. */
    @Test
    void anIndomitableFighterRollsAgainWithItsLevelAndTheNewRollStands() {
        int worse = 0;
        int saved = 0;
        for (int i = 0; i < 40; i++) {
            Combatant fighter = aHero(-20, new IndomitableFeature(LEVEL)); // 15 against -20: every first roll fails
            Skirmish skirmish = Skirmish.on(OPEN, fighter);
            SaveResult result = new Rolls(skirmish.ctx()).save("save " + i, fighter, held(Ability.WIS), TAG);
            int first = d20("save " + i);
            int second = d20("save " + i + ":reroll");
            assertThat(result).isEqualTo(new SaveResult(second, second - 20 + LEVEL, second - 20 + LEVEL >= 15));
            assertThat(skirmish.events()).containsExactly(INDOMITABLE);
            assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(2);
            worse += second < first ? 1 : 0;
            saved += result.success() ? 1 : 0;
        }
        assertThat(worse).isPositive();
        assertThat(saved).isBetween(1, 39);
    }

    private static int d20(String stream) {
        return Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream(stream));
    }

    /** The second roll has all the first had: here Disadvantage, and the 3 that an ally's spell adds. */
    @Test
    void theSecondRollIsMadeAsTheFirstWas() {
        for (int i = 0; i < 12; i++) {
            Combatant monk = aHero(-20, new DisciplinedSurvivorFeature());
            monk.addCondition(Condition.RESTRAINED); // Disadvantage on Dexterity saves
            monk.applyBuff(new BuffSpec("bless", "cleric", 10, null, Dice.of(0, 1, 3), 0, false, null, false));
            Skirmish skirmish = Skirmish.on(OPEN, monk);
            SaveResult result = new Rolls(skirmish.ctx()).save("save " + i, monk, held(Ability.DEX), TAG);
            Rng again = new LabeledRandom(Skirmish.SEED).stream("save " + i + ":reroll");
            int worst = Math.min(Dice.rollD20(again), Dice.rollD20(again));
            assertThat(result).isEqualTo(new SaveResult(worst, worst - 20 + 3, false));
            assertThat(skirmish.events()).containsExactly(SURVIVED);
            assertThat(monk.resourceCount(ResourceIds.FOCUS)).isEqualTo(2);
        }
    }

    @Test
    void eachUseIsForOneFailureAndWithNoneLeftTheFailureStands() {
        Combatant fighter = aHero(NEVER, new IndomitableFeature(LEVEL));
        Skirmish skirmish = Skirmish.on(OPEN, fighter);
        Rolls rolls = new Rolls(skirmish.ctx());
        for (int i = 0; i < 4; i++) {
            assertThat(rolls.save("save " + i, fighter, held(Ability.WIS), TAG).success()).isFalse();
        }
        assertThat(skirmish.events()).as("one for each of three saves, none for the rerolls").containsExactly(INDOMITABLE, INDOMITABLE, INDOMITABLE);
        fighter.shortRest();
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isZero();
        fighter.longRest();
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(3);
    }

    /** Nothing is drawn, spent or logged for a save that succeeds, one with little at stake, and one that fails without a roll. */
    @ParameterizedTest
    @ValueSource(strings = {"a success", "little at stake", "no roll"})
    void nothingIsRolledAgainWithoutAReason(String why) {
        Combatant fighter = aHero("a success".equals(why) ? ALWAYS : NEVER, new IndomitableFeature(LEVEL), new DisciplinedSurvivorFeature());
        if ("no roll".equals(why)) {
            fighter.addCondition(Condition.PARALYZED);
        }
        Skirmish skirmish = Skirmish.on(OPEN, fighter);
        SavingThrow save = "little at stake".equals(why) ? SavingThrow.against(Ability.DEX, 15).withDamageAtStake(10) : held(Ability.DEX);
        new Rolls(skirmish.ctx()).save("a save", fighter, save, TAG);
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(3);
        assertThat(fighter.resourceCount(ResourceIds.FOCUS)).isEqualTo(3);
        assertThat(skirmish.events()).isEmpty();
        assertThat(skirmish.ctx().rng().next("a save:reroll")).isEqualTo(new LabeledRandom(Skirmish.SEED).next("a save:reroll"));
    }

    /** What turns the failure into a success comes first: then there is nothing to roll again. */
    @Test
    void aLegendaryResistanceComesFirst() {
        Combatant both = aHero(NEVER, new IndomitableFeature(LEVEL), new MonsterTraits.LegendaryResistance(1));
        Skirmish skirmish = Skirmish.on(OPEN, both);
        Rolls rolls = new Rolls(skirmish.ctx());
        assertThat(rolls.save("a", both, held(Ability.WIS), TAG).success()).isTrue();
        assertThat(both.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(3);
        assertThat(rolls.save("b", both, held(Ability.WIS), TAG).success()).isFalse();
        assertThat(both.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(2);
    }

    /** The use comes before the breath in the log, and a breath that takes little is not worth one. */
    @ParameterizedTest
    @CsvSource({"60, 100, 1", "25, 100, 0", "26, 100, 1", "26, 60, 1", "15, 60, 0"})
    void aBreathIsRolledAgainstAgainWhenItWouldTakeMuch(int damage, int hp, int uses) {
        Combatant fighter = aHero(NEVER, new IndomitableFeature(LEVEL));
        fighter.setHp(hp);
        Skirmish skirmish = breathed(fighter, breath(Ability.CON, damage));
        List<CombatEvent.AbilityUse> used = skirmish.of(CombatEvent.AbilityUse.class);
        assertThat(used).filteredOn(INDOMITABLE::equals).hasSize(uses);
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(3 - uses);
        if (uses > 0) {
            assertThat(used).first().isEqualTo(INDOMITABLE);
        }
    }

    /** The breath is for the ally who stands. The fighter at 0 fails its save, and one more death save by it, and spends nothing. */
    @Test
    void whoLiesAtZeroRollsNothingAgain() {
        Combatant fighter = aHero(NEVER, new IndomitableFeature(LEVEL));
        fighter.setHp(0);
        SaveAction breath = breath(Ability.CON, 90, Rider.of(Condition.POISONED, Rider.Until.OPEN));
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(5, 5)).saveActions(List.of(breath)).build());
        Skirmish skirmish = Skirmish.on(OPEN, fighter, Skirmish.hero("ally", 200, at(7, 5)), dragon);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(breath, at(7, 5))).isPresent();
        assertThat(skirmish.of(CombatEvent.DeathSave.class)).hasSize(1);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::ability).containsExactly("Breath");
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(3);
    }

    /** Whoever has turned to stone for good gets nothing of a breath but its damage: 20 of its 40 are no reason with 100 Hit Points. */
    @Test
    void whoIsOfStoneRollsNothingAgainForACondition() {
        Asked asked = new Asked();
        Combatant fighter = aHero(NEVER, asked, new IndomitableFeature(LEVEL));
        fighter.applyEffect(EffectSpec.of("medusa", "Gaze", Ending.OPEN, Condition.PETRIFIED));
        SaveAction breath = breath(Ability.CON, 40, Rider.of(Condition.RESTRAINED, Rider.Until.OPEN));
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(5, 5)).saveActions(List.of(breath)).build());
        Skirmish skirmish = Skirmish.on(OPEN, fighter, Skirmish.hero("ally", 200, at(7, 5)), dragon);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(breath, at(7, 5))).isPresent();
        assertThat(asked.saves).containsExactly(SavingThrow.against(Ability.CON, 15).withDamageAtStake(20));
        assertThat(fighter.hp()).isEqualTo(80);
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(3);
    }

    /** A save against losing one's concentration is one like the others, for which Danger Sense does nothing. */
    @Test
    void concentrationIsWorthAReroll() {
        Combatant fighter = aHero(NEVER, new DangerSenseFeature(), new IndomitableFeature(LEVEL));
        fighter.setConcentratingOn("something");
        Skirmish skirmish = Skirmish.on(OPEN, fighter);
        skirmish.applier().deal(fighter, fighter, Damage.of(DamageType.COLD, 4));
        assertThat(skirmish.events()).first().isEqualTo(INDOMITABLE);
        assertThat(skirmish.of(CombatEvent.ConcentrationBroken.class)).hasSize(1);
    }

    /** A Flurry whose point a save has taken is one strike: the turn has no other. */
    @Test
    void aFlurryThatCannotBePaidForEndsWithItsFirstStrike() {
        MartialArtsFeature martialArts = new MartialArtsFeature(3);
        Combatant monk = aHero(NEVER, martialArts, new DisciplinedSurvivorFeature());
        martialArts.onTurnStart(monk);
        TurnResources turn = new TurnResources(SPEED, 0);
        turn.bonusStrikes = martialArts.bonusAttackActions(monk);
        Rolls rolls = new Rolls(Skirmish.on(OPEN, monk).ctx());
        for (int i = 0; i < 3; i++) {
            rolls.save("save " + i, monk, held(Ability.WIS), TAG);
        }
        assertThat(turn.bonusStrikes).isEqualTo(3);
        turn.payBonusStrike(monk);
        assertThat(turn.bonusStrikes).isZero();
    }

    // ---- Advantage -----------------------------------------------------------------------------

    /** Whether the hero rolls this save with Advantage: over a dozen saves the better of two dice comes up each time. */
    private static boolean savesWithAdvantage(Combatant hero, Ability ability) {
        Rolls rolls = new Rolls(Skirmish.on(OPEN, hero).ctx());
        boolean better = true;
        boolean first = true;
        for (int i = 0; i < 12; i++) {
            Rng stream = new LabeledRandom(Skirmish.SEED).stream("save " + i);
            int one = Dice.rollD20(stream);
            int two = Dice.rollD20(stream);
            int kept = rolls.save("save " + i, hero, SavingThrow.against(ability, 10), TAG).d20();
            better &= kept == Math.max(one, two);
            first &= kept == one;
        }
        assertThat(better).isNotEqualTo(first);
        return better;
    }

    /** "You have Advantage on Dexterity saving throws unless you have the Incapacitated condition." */
    @Test
    void dangerSenseIsForDexterityUnlessIncapacitated() {
        Combatant barbarian = aHero(0, new DangerSenseFeature());
        assertThat(savesWithAdvantage(barbarian, Ability.DEX)).isTrue();
        assertThat(savesWithAdvantage(barbarian, Ability.CON)).isFalse();
        assertThat(savesWithAdvantage(barbarian, Ability.STR)).isFalse();
        barbarian.addCondition(Condition.INCAPACITATED);
        assertThat(savesWithAdvantage(barbarian, Ability.DEX)).isFalse();
    }

    @Test
    void aRagingBarbarianSavesWithAdvantageOnStrengthOnly() {
        RageFeature rage = new RageFeature(2, false);
        Combatant barbarian = aHero(0, rage);
        assertThat(savesWithAdvantage(barbarian, Ability.STR)).isFalse();
        rage.startAsBonusAction(barbarian);
        assertThat(savesWithAdvantage(barbarian, Ability.STR)).isTrue();
        assertThat(savesWithAdvantage(barbarian, Ability.DEX)).isFalse();
        assertThat(savesWithAdvantage(barbarian, Ability.CON)).isFalse();
    }
}
