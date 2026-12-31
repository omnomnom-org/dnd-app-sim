package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.HellishRebukeFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StonesEnduranceFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StormsThunderFeature;
import org.omnomnom.dnd.sim.domain.content.feature.UncannyDodgeFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The traits of a species that take a Reaction about damage: Stone's Endurance, Storm's Thunder and Hellish Rebuke. */
class ReactionTraitsTest {

    private static final Grid OPEN = Grid.open(30, 12);
    private static final String HERO = "hero";
    private static final String FOE = "foe";
    private static final int HP = 100;
    private static final int DC = 30;
    private static final String STONE_STREAM = HERO + ":" + ResourceIds.GIANT_ANCESTRY;

    private static Combatant hero(int hp, int constitution, UnaryOperator<CombatantSpec.Builder> more, Feature... features) {
        List<FeatureFactory> factories = List.of(features).stream().map(FeatureFactory::shared).toList();
        CombatantSpec.Builder spec = CombatantSpec.builder(HERO, HERO, Side.PARTY, 5,
                AbilityScores.of(10, 10, constitution, 10, 10, 10), 1, hp).position(at(5, 5)).features(factories)
                .resources(List.of(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, 3),
                        ResourceSpec.longRest(HellishRebukeFeature.ID, 1)));
        return new Combatant(more.apply(spec).build());
    }

    private static Combatant goliath(Feature gift) {
        return hero(HP, 14, b -> b, gift);
    }

    private static Combatant tiefling() {
        return hero(HP, 10, b -> b, new HellishRebukeFeature(DC));
    }

    private static Combatant foe(int x, UnaryOperator<CombatantSpec.Builder> more) {
        return new Combatant(more.apply(Skirmish.spec(FOE, Side.ENEMY, HP, at(x, 5))).build());
    }

    private static Combatant foe() {
        return foe(6, b -> b);
    }

    private static Dealt deal(Skirmish skirmish, Combatant from, Combatant to, int amount) {
        return skirmish.applier().deal(from, to, Damage.of(DamageType.FIRE, amount));
    }

    private static int uses(Combatant hero) {
        return hero.resourceCount(ResourceIds.GIANT_ANCESTRY);
    }

    private static List<CombatEvent.AbilityUse> answers(Skirmish skirmish) {
        return skirmish.of(CombatEvent.AbilityUse.class);
    }

    private static int firstRoll(long seed, String label, int sides) {
        return Dice.rollDie(new LabeledRandom(seed).stream(label), sides);
    }

    private static long seedOfAOne() {
        long seed = 0;
        while (firstRoll(seed, STONE_STREAM, 12) != 1) {
            seed++;
        }
        return seed;
    }

    // ---- Stone's Endurance ---------------------------------------------------------------------

    /** With a Constitution of 14 the roll takes off 8 on average, the half left out: less damage than that is let be. */
    @ParameterizedTest
    @CsvSource({"7, 0", "8, 1", "40, 1"})
    void stonesEnduranceWaitsForDamageThatDoesNotWasteIt(int damage, int used) {
        Combatant goliath = goliath(new StonesEnduranceFeature());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, goliath, foe);
        Dealt dealt = deal(skirmish, foe, goliath, damage);
        int roll = firstRoll(Skirmish.SEED, STONE_STREAM, 12) + 2;

        assertThat(uses(goliath)).isEqualTo(3 - used);
        assertThat(dealt.damage()).isEqualTo(used == 0 ? damage : Math.max(0, damage - roll));
    }

    @Test
    void stonesEnduranceTakesSmallDamageThatWouldDropThem() {
        Combatant goliath = hero(3, 14, b -> b, new StonesEnduranceFeature());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, goliath, foe);

        deal(skirmish, foe, goliath, 3);

        assertThat(uses(goliath)).isEqualTo(2);
        assertThat(goliath.hp()).isEqualTo(3);
    }

    /** 3 Hit Points and 2 Temporary ones: 4 damage would not drop them and 5 would, and both are less than the roll takes off. */
    @ParameterizedTest
    @CsvSource({"4, 0", "5, 1"})
    void temporaryHitPointsCountAsWhatStandsBetweenThemAndDropping(int damage, int used) {
        Combatant goliath = hero(3, 14, b -> b, new StonesEnduranceFeature());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, goliath, foe);
        goliath.grantTempHp(2);

        deal(skirmish, foe, goliath, damage);

        assertThat(uses(goliath)).isEqualTo(3 - used);
    }

    @Test
    void stonesEnduranceTakesItsRollOffBeforeAResistanceHalvesTheRest() {
        Combatant goliath = hero(HP, 14, b -> b.damageResponses(Map.of(DamageType.FIRE, DamageResponse.RESISTANT)),
                new StonesEnduranceFeature());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, goliath, foe);
        Dealt dealt = deal(skirmish, foe, goliath, 41);
        int roll = firstRoll(Skirmish.SEED, STONE_STREAM, 12) + 2;

        assertThat(dealt.damage()).isEqualTo((41 - roll) / 2);
    }

    @Test
    void stonesEnduranceLessensTheHitOfAnAttackToo() {
        Combatant goliath = goliath(new StonesEnduranceFeature());
        AttackProfile club = Skirmish.melee("Club", 5, 20);
        Combatant foe = foe(6, b -> b.attacks(List.of(club)));
        Skirmish skirmish = Skirmish.on(OPEN, goliath, foe);

        skirmish.turnOf(foe, 30).attack(goliath, club);

        assertThat(uses(goliath)).isEqualTo(2);
        assertThat(goliath.hp()).isGreaterThan(HP - 20);
    }

    @Test
    void stonesEnduranceTakesNothingOffOnARollBelowNone() {
        Combatant goliath = hero(HP, 6, b -> b, new StonesEnduranceFeature());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.seeded(seedOfAOne(), OPEN, goliath, foe);

        assertThat(deal(skirmish, foe, goliath, 20).damage()).isEqualTo(20);
    }

    @Test
    void stonesEnduranceIsOneReactionARound() {
        Combatant goliath = goliath(new StonesEnduranceFeature());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, goliath, foe);

        deal(skirmish, foe, goliath, 20);

        assertThat(deal(skirmish, foe, goliath, 20).damage()).isEqualTo(20);
        assertThat(uses(goliath)).isEqualTo(2);
    }

    @Test
    void aGoliathWhoCannotReactEnduresNothing() {
        Combatant goliath = goliath(new StonesEnduranceFeature());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, goliath, foe);
        goliath.addCondition(Condition.STUNNED);

        assertThat(deal(skirmish, foe, goliath, 20).damage()).isEqualTo(20);
        assertThat(uses(goliath)).isEqualTo(3);
    }

    /** Uncanny Dodge costs no use of a day, so it goes before. */
    @Test
    void aRogueDodgesBeforeAGoliathEndures() {
        Combatant goliath = hero(HP, 14, b -> b, new StonesEnduranceFeature(), new UncannyDodgeFeature());
        AttackProfile club = Skirmish.melee("Club", 5, 20);
        Combatant foe = foe(6, b -> b.attacks(List.of(club)));
        Skirmish skirmish = Skirmish.on(OPEN, goliath, foe);

        skirmish.turnOf(foe, 30).attack(goliath, club);

        assertThat(uses(goliath)).isEqualTo(3);
        assertThat(goliath.hp()).isEqualTo(HP - 10);
    }

    // ---- Storm's Thunder -----------------------------------------------------------------------

    /** 12 squares are 60 feet. */
    @ParameterizedTest
    @CsvSource({"17, 1", "18, 0"})
    void stormsThunderAnswersUpToSixtyFeet(int x, int answered) {
        Combatant goliath = goliath(new StormsThunderFeature());
        Combatant foe = foe(x, b -> b);
        Skirmish skirmish = Skirmish.on(OPEN, goliath, foe);

        deal(skirmish, foe, goliath, 5);

        assertThat(answers(skirmish)).hasSize(answered);
        assertThat(uses(goliath)).isEqualTo(3 - answered);
    }

    @Test
    void stormsThunderDealsItsDieToWhoeverHurtThem() {
        Combatant goliath = goliath(new StormsThunderFeature());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, goliath, foe);

        deal(skirmish, foe, goliath, 5);
        int roll = firstRoll(Skirmish.SEED, STONE_STREAM + ":back:" + FOE, 8);

        assertThat(answers(skirmish)).containsExactly(
                new CombatEvent.AbilityUse(HERO, "Storm's Thunder", CombatEvent.AbilityUse.REACTION, 1, roll, roll));
        assertThat(foe.hp()).isEqualTo(HP - roll);
    }

    @ParameterizedTest
    @EnumSource(value = DamageResponse.class, names = {"IMMUNE"})
    void damageThatCostsNothingAndAFoeThatThunderDoesNotHurtAreNotAnswered(DamageResponse immune) {
        Combatant goliath = hero(HP, 14, b -> b.damageResponses(Map.of(DamageType.FIRE, immune)),
                new StormsThunderFeature());
        Combatant deaf = foe(6, b -> b.damageResponses(Map.of(DamageType.THUNDER, immune)));
        Skirmish skirmish = Skirmish.on(OPEN, goliath, deaf);

        deal(skirmish, deaf, goliath, 5);
        skirmish.applier().deal(deaf, goliath, Damage.of(DamageType.COLD, 5));

        assertThat(answers(skirmish)).isEmpty();
        assertThat(uses(goliath)).isEqualTo(3);
    }

    @Test
    void anAllyIsNotAnswered() {
        Combatant goliath = goliath(new StormsThunderFeature());
        Combatant friend = new Combatant(Skirmish.spec("friend", Side.PARTY, HP, at(6, 5)).build());
        Skirmish skirmish = Skirmish.on(OPEN, goliath, friend);

        deal(skirmish, friend, goliath, 5);

        assertThat(answers(skirmish)).isEmpty();
    }

    /** "You can't attack the charmer or target the charmer with damaging abilities or magical effects." */
    @ParameterizedTest
    @CsvSource({"Storm's Thunder", "Hellish Rebuke"})
    void nobodyStrikesBackAtWhoeverHasCharmedThem(String answer) {
        Combatant hero = "Hellish Rebuke".equals(answer) ? tiefling() : goliath(new StormsThunderFeature());
        Combatant charmer = foe();
        Combatant other = new Combatant(Skirmish.spec("other", Side.ENEMY, HP, at(6, 6)).build());
        hero.applyEffect(EffectSpec.of(FOE, "Charm", Ending.OPEN, Condition.CHARMED));
        Skirmish skirmish = Skirmish.on(OPEN, hero, charmer, other);

        deal(skirmish, charmer, hero, 20);
        assertThat(answers(skirmish)).isEmpty();
        assertThat(charmer.hp()).isEqualTo(HP);

        deal(skirmish, other, hero, 20);
        assertThat(answers(skirmish)).extracting(CombatEvent.AbilityUse::ability).containsExactly(answer);
    }

    // ---- Hellish Rebuke ------------------------------------------------------------------------

    /** 12 squares are 60 feet. */
    @ParameterizedTest
    @CsvSource({"17, 1", "18, 0"})
    void theRebukeReachesSixtyFeet(int x, int answered) {
        Combatant tiefling = tiefling();
        Combatant foe = foe(x, b -> b);
        Skirmish skirmish = Skirmish.on(OPEN, tiefling, foe);

        deal(skirmish, foe, tiefling, 5);

        assertThat(answers(skirmish)).hasSize(answered);
    }

    @ParameterizedTest
    @CsvSource({"-50, 1", "50, 2"})
    void theRebukeIsTwoTensOfFireHalvedOnASave(int saveBonus, int divisor) {
        Combatant tiefling = tiefling();
        Combatant foe = foe(6, b -> b.saveBonuses(Map.of(Ability.DEX, saveBonus)));
        Skirmish skirmish = Skirmish.on(OPEN, tiefling, foe);
        LabeledRandom rng = new LabeledRandom(Skirmish.SEED);
        int roll = Dice.of(2, 10).roll(rng.stream(HERO + ":" + HellishRebukeFeature.ID + ":back:" + FOE));

        deal(skirmish, foe, tiefling, 5);

        assertThat(foe.hp()).isEqualTo(HP - roll / divisor);
        assertThat(answers(skirmish)).extracting(CombatEvent.AbilityUse::ability).containsExactly("Hellish Rebuke");
    }

    @Test
    void theRebukeIsCastOnceBetweenLongRests() {
        Combatant tiefling = tiefling();
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, tiefling, foe);
        deal(skirmish, foe, tiefling, 5);
        skirmish.ctx().reactions().startTurnOf(tiefling);

        deal(skirmish, foe, tiefling, 5);

        assertThat(answers(skirmish)).hasSize(1);
    }

    @Test
    void theRebukeIsNotCastAtOneThatFireDoesNotHurtOrThatIsNotSeen() {
        Combatant tiefling = tiefling();
        Combatant fireproof = foe(6, b -> b.damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)));
        Combatant unseen = new Combatant(Skirmish.spec("unseen", Side.ENEMY, HP, at(4, 5)).build());
        Skirmish skirmish = Skirmish.on(OPEN, tiefling, fireproof, unseen);
        unseen.addCondition(Condition.INVISIBLE);

        deal(skirmish, fireproof, tiefling, 5);
        deal(skirmish, unseen, tiefling, 5);

        assertThat(answers(skirmish)).isEmpty();
        assertThat(tiefling.resourceCount(HellishRebukeFeature.ID)).isOne();
    }

    /**
     * With a slot for it left they could still cast Shield at the next hit, and with none they could not. Below the level from
     * which the Reaction is kept for it they strike back first.
     */
    @ParameterizedTest
    @CsvSource({"4, 1, 0", "17, 1, 0", "4, 0, 1", "3, 1, 1", "1, 1, 1"})
    void aCasterKeepsTheirReactionWhileTheyCanStillCastShield(int level, int slots, int answered) {
        SpellcastingSpec shield = new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, slots)), List.of(),
                List.of(SpellCatalog.SHIELD), false);
        for (Feature gift : List.of(new StormsThunderFeature(), new HellishRebukeFeature(DC))) {
            Combatant hero = hero(HP, 14, b -> b.spellcasting(shield).level(level), gift);
            Combatant foe = foe();
            Skirmish skirmish = Skirmish.on(OPEN, hero, foe);

            deal(skirmish, foe, hero, 5);

            assertThat(answers(skirmish)).hasSize(answered);
        }
    }

    @Test
    void aRagingTieflingCastsNoRebuke() {
        RageFeature rage = new RageFeature(2, false);
        Combatant tiefling = new Combatant(Skirmish.spec(HERO, Side.PARTY, HP, at(5, 5))
                .features(List.of(FeatureFactory.shared(new HellishRebukeFeature(DC)), () -> rage))
                .resources(List.of(ResourceSpec.longRest(HellishRebukeFeature.ID, 1),
                        ResourceSpec.longRest(ResourceIds.RAGE, 2))).build());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, tiefling, foe);
        skirmish.turnOf(tiefling, 30).startLastingFeature();

        deal(skirmish, foe, tiefling, 5);

        assertThat(rage.isRaging()).isTrue();
        assertThat(answers(skirmish)).isEmpty();
    }
}
