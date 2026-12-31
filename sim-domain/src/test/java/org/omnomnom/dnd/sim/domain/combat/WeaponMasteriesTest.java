package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.feature.GiftOfAHit;
import org.omnomnom.dnd.sim.domain.content.feature.HeroicInspirationFeature;
import org.omnomnom.dnd.sim.domain.content.feature.HillsTumbleFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The weapon masteries: what each property of a weapon does with an attack that is made with it. */
class WeaponMasteriesTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final String HERO = "hero";
    private static final String FOE = "foe";
    private static final String BLADE = "Blade";
    private static final int DAMAGE = 7;
    /** Armor Class that only a natural 20 reaches: an attack at +20 misses it, with the dice of {@link Skirmish#SEED}. */
    private static final int OUT_OF_REACH_AC = 100;
    private static final String SAP = "mastery-sap";
    private static final String VEX = "mastery-vex";
    private static final String SLOW = "mastery-slow";
    private static final String TOPPLE = "mastery-topple";
    private static final Set<Mastery> TACTICAL = Set.of(Mastery.PUSH, Mastery.SAP, Mastery.SLOW);

    // ---- creatures -------------------------------------------------------------------------------

    private static AttackProfile blade(Mastery mastery) {
        return weapon(BLADE, AttackKind.MELEE, 20, mastery, Set.of());
    }

    private static AttackProfile weapon(String name, AttackKind kind, int bonus, Mastery mastery, Set<Mastery> anyOf) {
        return weapon(name, kind, bonus, DAMAGE, Ability.STR, mastery, anyOf);
    }

    private static AttackProfile weapon(
            String name, AttackKind kind, int bonus, int damage, Ability ability, Mastery mastery, Set<Mastery> anyOf) {
        AttackProfile.Builder built = AttackProfile.builder(name, kind, bonus, Dice.of(0, 1, damage), DamageType.SLASHING)
                .wielding(new AttackProfile.Wielding(ability, AttackProfile.Hold.IN_HAND, null, 0, mastery, anyOf));
        return kind == AttackKind.MELEE ? built.reachFt(5).build() : built.rangeFt(120).build();
    }

    private static CombatantSpec.Builder strong(String id, Cell at) {
        return Skirmish.spec(id, Side.PARTY, 40, at).abilities(AbilityScores.of(18, 16, 10, 10, 10, 10));
    }

    private static Combatant wielder() {
        return new Combatant(strong(HERO, at(5, 5)).build());
    }

    private static Combatant wielder(UnaryOperator<CombatantSpec.Builder> more) {
        return new Combatant(more.apply(strong(HERO, at(5, 5))).build());
    }

    private static Combatant foe(Cell at) {
        return foe(FOE, at);
    }

    private static Combatant foe(String id, Cell at) {
        return new Combatant(Skirmish.spec(id, Side.ENEMY, 100, at).build());
    }

    private static Combatant foe(String id, Cell at, UnaryOperator<CombatantSpec.Builder> more) {
        return new Combatant(more.apply(Skirmish.spec(id, Side.ENEMY, 100, at)).build());
    }

    private static Combatant beside() {
        return foe(at(6, 5));
    }

    private static Combatant armored() {
        return new Combatant(
                CombatantSpec.builder(FOE, FOE, Side.ENEMY, 5, AbilityScores.allTens(), OUT_OF_REACH_AC, 100).position(at(6, 5)).build());
    }

    private static Skirmish fight(Combatant... all) {
        return Skirmish.on(OPEN, all);
    }

    private static void attack(Skirmish fight, Combatant self, Combatant target, AttackProfile profile) {
        assertThat(fight.turnOf(self, 30).attack(target, profile)).isPresent();
    }

    private static List<CombatEvent.Attack> attacks(Skirmish fight) {
        return fight.of(CombatEvent.Attack.class);
    }

    /** The Speed the creature has now, with what the effects on it take off. */
    private static int speedOf(Combatant c) {
        return c.effects().slowed(c.speedFt());
    }

    private static Advantage rollOf(Skirmish fight, Combatant attacker, Combatant target) {
        Circumstances waiting = new Rolls(fight.ctx()).attackCircumstances(attacker, target);
        return waiting.net();
    }

    // ---- Sap --------------------------------------------------------------------------------------

    @Test
    void aSappedCreatureRollsItsNextAttackAtDisadvantageAndNoOther() {
        Combatant hero = wielder();
        Combatant foe = beside();
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(Mastery.SAP));

        assertThat(rollOf(fight, foe, hero)).isEqualTo(Advantage.DISADVANTAGE);
        assertThat(rollOf(fight, foe, hero)).isEqualTo(Advantage.NORMAL);
    }

    @Test
    void aSapIsGoneAtTheStartOfTheWieldersNextTurnAndNotBefore() {
        Combatant hero = wielder();
        Combatant foe = beside();
        Skirmish fight = fight(hero, foe);
        attack(fight, hero, foe, blade(Mastery.SAP));

        fight.effects().turnEnds(hero);
        fight.effects().turnStarts(foe);
        fight.effects().turnEnds(foe);
        assertThat(foe.effects().isUnderAny(SAP)).isTrue();

        fight.effects().turnStarts(hero);
        assertThat(foe.effects().isUnderAny(SAP)).isFalse();
    }

    @Test
    void aSapNeedsNoDamage() {
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5), it -> it.damageResponses(Map.of(DamageType.SLASHING, DamageResponse.IMMUNE)));
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(Mastery.SAP));

        assertThat(attacks(fight).getFirst().damage()).isZero();
        assertThat(foe.effects().isUnderAny(SAP)).isTrue();
    }

    // ---- Vex and Slow -----------------------------------------------------------------------------

    @Test
    void theWielderAloneHasAdvantageOnItsNextAttackAgainstTheVexedCreature() {
        Combatant hero = wielder();
        Combatant friend = new Combatant(strong("friend", at(5, 6)).build());
        Combatant foe = beside();
        Combatant other = foe("other", at(7, 5));
        Skirmish fight = fight(hero, friend, foe, other);

        attack(fight, hero, foe, blade(Mastery.VEX));

        assertThat(rollOf(fight, friend, foe)).isEqualTo(Advantage.NORMAL);
        assertThat(rollOf(fight, hero, other)).isEqualTo(Advantage.NORMAL);
        assertThat(rollOf(fight, hero, foe)).isEqualTo(Advantage.ADVANTAGE);
        assertThat(rollOf(fight, hero, foe)).isEqualTo(Advantage.NORMAL);
    }

    @Test
    void aVexLastsToTheEndOfTheWieldersNextTurn() {
        Combatant hero = wielder();
        Combatant foe = beside();
        Skirmish fight = fight(hero, foe);
        attack(fight, hero, foe, blade(Mastery.VEX));

        fight.effects().turnEnds(hero);
        assertThat(foe.effects().isUnderAny(VEX)).isTrue();

        fight.effects().turnStarts(hero);
        assertThat(foe.effects().isUnderAny(VEX)).isTrue();

        fight.effects().turnEnds(hero);
        assertThat(foe.effects().isUnderAny(VEX)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = Mastery.class, names = {"VEX", "SLOW"})
    void aHitThatDealsNoDamageNeitherVexesNorSlows(Mastery mastery) {
        Combatant hero = wielder();
        Combatant foe = foe(FOE, at(6, 5), it -> it.damageResponses(Map.of(DamageType.SLASHING, DamageResponse.IMMUNE)));
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(mastery));

        assertThat(attacks(fight).getFirst().hit()).isTrue();
        assertThat(foe.effects().isUnderAny(VEX)).isFalse();
        assertThat(foe.effects().isUnderAny(SLOW)).isFalse();
    }

    @Test
    void twoSlowsTakeTenFeetAndNotTwentyUntilTheWieldersTurnComesRound() {
        Combatant hero = wielder();
        Combatant friend = new Combatant(strong("friend", at(6, 6)).build());
        Combatant foe = beside();
        Skirmish fight = fight(hero, friend, foe);

        attack(fight, hero, foe, blade(Mastery.SLOW));
        assertThat(speedOf(foe)).isEqualTo(20);

        attack(fight, friend, foe, blade(Mastery.SLOW));
        assertThat(speedOf(foe)).isEqualTo(20);

        fight.effects().turnStarts(hero);
        fight.effects().turnStarts(friend);
        assertThat(speedOf(foe)).isEqualTo(30);
    }

    @ParameterizedTest
    @EnumSource(value = Mastery.class, names = {"SAP", "VEX", "SLOW", "TOPPLE", "PUSH", "CLEAVE"})
    void aMissBringsNothingButWhatGrazeDeals(Mastery mastery) {
        Combatant hero = wielder();
        Combatant foe = armored();
        Skirmish fight = fight(hero, foe);

        attack(fight, hero, foe, blade(mastery));

        assertThat(attacks(fight)).hasSize(1).allSatisfy(made -> assertThat(made.hit()).isFalse());
        assertThat(foe.hp()).isEqualTo(100);
        assertThat(foe.effects().active()).isEmpty();
        assertThat(foe.position()).isEqualTo(at(6, 5));
    }

    // ---- Topple -----------------------------------------------------------------------------------

    private static long seed(java.util.function.LongPredicate wanted) {
        return LongStream.range(0, 100_000).filter(wanted).findFirst().orElseThrow();
    }

    private static int d20(long seed, String label) {
        return Dice.rollDie(new LabeledRandom(seed).stream(label), 20);
    }

    /** Counts the saves that the creature is asked for. */
    private static final class Counted implements Feature {
        private final List<Ability> asked = new ArrayList<>();

        @Override
        public String id() {
            return "counted";
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            asked.add(save.ability());
            return Circumstances.NONE;
        }
    }

    // ---- Cleave -----------------------------------------------------------------------------------

    private static List<String> targets(Skirmish fight) {
        return attacks(fight).stream().map(CombatEvent.Attack::target).toList();
    }

    // ---- with the traits of a species -------------------------------------------------------------

    private static Combatant hillGiant(int uses) {
        return wielder(it -> it.features(List.of(FeatureFactory.shared(new HillsTumbleFeature())))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, uses))));
    }

    /** Frost's Chill is not Slow: each has a name of its own, so the two take 20 feet off. */
    @Test
    void aFrostsChillAndASlowBothSlowTheTarget() {
        Combatant hero = wielder(it -> it.features(List.of(GiftOfAHit::frostsChill))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, 1))));
        Combatant foe = beside();

        attack(fight(hero, foe), hero, foe, blade(Mastery.SLOW));

        assertThat(speedOf(foe)).isEqualTo(10);
    }

    /** Answers damage with its Reaction. */
    private static final class Answering implements Feature {
        @Override
        public String id() {
            return "answering";
        }

        @Override
        public java.util.Optional<StrikeBack> strikesBack(Combatant self, Combatant source, int distanceFt) {
            return java.util.Optional.of(StrikeBack.unsaved("Answer", Dice.of(0, 1, 1), DamageType.FIRE));
        }
    }

}
