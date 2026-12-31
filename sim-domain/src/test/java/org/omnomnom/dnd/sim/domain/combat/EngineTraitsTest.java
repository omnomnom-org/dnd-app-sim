package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.DeflectAttacksFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessRageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.UncannyDodgeFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What the engine gives a feature to hook into beside the rolls of one ability: a way to stay up that asks for no save,
 * a 1 rolled again, Advantage to break a grip, and Resistance that counts after what a Reaction takes off.
 */
class EngineTraitsTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final String HERO = "hero";
    private static final String FOE = "foe";

    /** Stays up with 1 Hit Point without a save, and counts how often it is asked. */
    private static final class Stays implements Feature {
        private final List<Integer> asked = new ArrayList<>();

        @Override
        public String id() {
            return "stays";
        }

        @Override
        public java.util.Optional<LastStand> saveAgainstDropping(Combatant self, int dealt, Set<DamageType> types,
                boolean critical) {
            asked.add(dealt);
            return java.util.Optional.of(LastStand.unfailing("Stays", 1));
        }
    }

    private static final class Lucky implements Feature {
        @Override
        public String id() {
            return "lucky";
        }

        @Override
        public boolean rerollsOnes() {
            return true;
        }
    }

    private static final class Strong implements Feature {
        @Override
        public String id() {
            return "strong";
        }

        @Override
        public boolean advantageOnGrips() {
            return true;
        }
    }

    // ---- staying up ----------------------------------------------------------------------------

    private static Combatant raging(int conSave, Feature after) {
        RageFeature rage = new RageFeature(3, false);
        Combatant barbarian = new Combatant(Skirmish.spec(HERO, Side.PARTY, 100, at(6, 5)).saveBonuses(Map.of(Ability.CON, conSave))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, 5),
                        new ResourceSpec(ResourceIds.RELENTLESS_RAGE, ResourceIds.RELENTLESS_RAGE_USES, Recharge.FULL, Recharge.FULL)))
                .features(List.of(() -> rage, () -> new RelentlessRageFeature(11), () -> after)).build());
        barbarian.setHp(10);
        rage.startAsBonusAction(barbarian);
        return barbarian;
    }

    private static Skirmish struck(Combatant hero, int damage) {
        AttackProfile fist = AttackProfile.builder("Fist", AttackKind.MELEE, 20, Dice.of(0, 1, damage), DamageType.COLD).build();
        Combatant foe = Skirmish.foe(FOE, at(5, 5), fist);
        Skirmish skirmish = Skirmish.on(OPEN, hero, foe);
        assertThat(skirmish.turnOf(foe, SPEED).attack(hero, fist)).hasValue(damage);
        return skirmish;
    }

    private static List<String> used(Skirmish skirmish) {
        return skirmish.of(CombatEvent.AbilityUse.class).stream().map(CombatEvent.AbilityUse::ability).toList();
    }

    @Test
    void afterAFailedSaveTheNextWayOfStayingUpIsAsked() {
        Stays stays = new Stays();
        Combatant barbarian = raging(-200, stays);
        Skirmish skirmish = struck(barbarian, 30);

        assertThat(barbarian.hp()).isEqualTo(1);
        assertThat(barbarian.isConscious()).isTrue();
        assertThat(stays.asked).containsExactly(30);
        assertThat(used(skirmish)).containsExactly("Relentless Rage", "Stays");
        assertThat(skirmish.of(CombatEvent.Down.class)).isEmpty();
        assertThat(skirmish.of(CombatEvent.Heal.class)).isEmpty();
    }

    @Test
    void theOneThatWorksIsTheLastAsked() {
        Stays stays = new Stays();
        Combatant barbarian = raging(200, stays);
        Skirmish skirmish = struck(barbarian, 30);

        assertThat(barbarian.hp()).isEqualTo(22);
        assertThat(stays.asked).isEmpty();
        assertThat(used(skirmish)).containsExactly("Relentless Rage");
    }

    @Test
    void onlyDamageKillsOutright() {
        Combatant hero = Skirmish.hero(HERO, 20, at(1, 1));
        hero.setHp(5);

        assertThat(LastStand.diesOutright(hero, 24, Set.of(DamageType.COLD))).isFalse();
        assertThat(LastStand.diesOutright(hero, 25, Set.of(DamageType.COLD))).isTrue();
        assertThat(LastStand.diesOutright(hero, 25, Set.of())).isFalse();
    }

    // ---- a 1 rolled again ----------------------------------------------------------------------

    @Test
    void aDieThatShowsAOneIsRolledOnceMore() {
        assertThat(Dice.rollD20(ScriptedRng.faces(1, 15), Advantage.NORMAL, true)).isEqualTo(15);
        assertThat(Dice.rollD20(ScriptedRng.faces(1, 1, 15), Advantage.NORMAL, true)).isEqualTo(1);
        assertThat(Dice.rollD20(ScriptedRng.faces(1, 15), Advantage.NORMAL, false)).isEqualTo(1);
        // of two dice only one is rolled again
        assertThat(Dice.rollD20(ScriptedRng.faces(1, 1, 7, 19), Advantage.ADVANTAGE, true)).isEqualTo(7);
        assertThat(Dice.rollD20(ScriptedRng.faces(3, 1, 12), Advantage.ADVANTAGE, true)).isEqualTo(12);
        assertThat(Dice.rollD20(ScriptedRng.faces(1, 18, 9), Advantage.DISADVANTAGE, true)).isEqualTo(9);
    }

    @ParameterizedTest
    @EnumSource(Advantage.class)
    void theChanceWithARerolledOneIsThatOfAllTheFaces(Advantage advantage) {
        for (int target = 0; target <= 23; target++) {
            int reached = 0;
            for (int first = 1; first <= 20; first++) {
                for (int second = 1; second <= 20; second++) {
                    for (int third = 1; third <= 20; third++) {
                        if (Dice.rollD20(ScriptedRng.faces(first, second, third), advantage, true) >= target) {
                            reached++;
                        }
                    }
                }
            }
            assertThat(Dice.chanceToHit(target, advantage, true)).as("target %d", target).isCloseTo(reached / 8000.0, within(1e-12));
            assertThat(Dice.chanceToHit(target, advantage, false)).isEqualTo(Dice.chanceToHit(target, advantage));
        }
    }

    /** A seed whose stream of this name rolls a 1 first and something else after it. */
    private static long seedOfAOne(String label) {
        return LongStream.range(0, 10_000)
                .filter(seed -> {
                    var stream = new LabeledRandom(seed).stream(label);
                    return Dice.rollDie(stream, 20) == 1 && Dice.rollDie(stream, 20) != 1;
                })
                .findFirst().orElseThrow();
    }

    /** What the stream of this name rolls after its first face. */
    private static int secondFace(long seed, String label) {
        var stream = new LabeledRandom(seed).stream(label);
        Dice.rollDie(stream, 20);
        return Dice.rollDie(stream, 20);
    }

    private static Combatant with(Feature feature, AttackProfile... attacks) {
        return new Combatant(Skirmish.spec(HERO, Side.PARTY, 50, at(6, 5)).attacks(List.of(attacks))
                .features(feature == null ? List.of() : List.of(() -> feature)).build());
    }

    private static int attackRollOf(Combatant hero, long seed, AttackProfile attack) {
        Combatant foe = Skirmish.foe(FOE, at(5, 5));
        Skirmish skirmish = Skirmish.seeded(seed, OPEN, hero, foe);
        skirmish.turnOf(hero, SPEED).attack(foe, attack);
        return skirmish.of(CombatEvent.Attack.class).getFirst().d20();
    }

    @Test
    void aLuckyAttackRollsItsOneAgain() {
        AttackProfile blade = Skirmish.melee("Blade", 5, 1);
        String label = HERO + ":Blade:" + FOE;
        long seed = seedOfAOne(label);

        assertThat(attackRollOf(with(null, blade), seed, blade)).isEqualTo(1);
        assertThat(attackRollOf(with(new Lucky(), blade), seed, blade)).isEqualTo(secondFace(seed, label));
    }

    @Test
    void aLuckySaveRollsItsOneAgain() {
        long seed = seedOfAOne("save");
        SavingThrow save = SavingThrow.against(Ability.WIS, 10);
        Combatant plain = with(null);
        Combatant lucky = with(new Lucky());

        assertThat(new Rolls(Skirmish.seeded(seed, OPEN, plain).ctx()).save("save", plain, save, "save").d20()).isEqualTo(1);
        assertThat(new Rolls(Skirmish.seeded(seed, OPEN, lucky).ctx()).save("save", lucky, save, "save").d20())
                .isEqualTo(secondFace(seed, "save"));
    }

    @Test
    void aLuckyDeathSaveAndInitiativeRollTheirOnesAgain() {
        long dying = seedOfAOne("death:" + HERO);
        Combatant down = with(new Lucky());
        down.setHp(0);

        assertThat(new Rolls(Skirmish.seeded(dying, OPEN, down).ctx()).deathSave(down).d20())
                .isEqualTo(secondFace(dying, "death:" + HERO));

        long first = seedOfAOne("initiative:" + HERO);
        assertThat(Initiative.roll(List.of(with(new Lucky())), new LabeledRandom(first)).event().order().getFirst().total())
                .isEqualTo(secondFace(first, "initiative:" + HERO));
    }

    // ---- breaking a grip -----------------------------------------------------------------------

    /** A seed of which the escape rolls low and then high. */
    private static long seedOfLowThenHigh() {
        return LongStream.range(0, 10_000)
                .filter(seed -> {
                    var stream = new LabeledRandom(seed).stream(HERO + ":escape");
                    return Dice.rollDie(stream, 20) <= 5 && Dice.rollDie(stream, 20) >= 15;
                })
                .findFirst().orElseThrow();
    }

    private static boolean escapes(Feature feature, long seed, boolean atDisadvantage, boolean inAGrip) {
        Combatant hero = with(feature);
        return new Rolls(Skirmish.seeded(seed, OPEN, hero).ctx()).escapes(hero, 12, atDisadvantage, false, inAGrip);
    }

    @Test
    void theAdvantageCountsForAGripAndNotForASpellsHold() {
        long seed = seedOfLowThenHigh();

        assertThat(escapes(null, seed, false, true)).isFalse();
        assertThat(escapes(new Strong(), seed, false, true)).isTrue();
        assertThat(escapes(new Strong(), seed, false, false)).isFalse();
        // against the Disadvantage of a grip that asks for it, the two cancel
        assertThat(escapes(new Strong(), seed, true, true)).isFalse();
    }

    private static int escapedFrom(Feature feature, long seed, Limits.Hold hold) {
        Combatant hero = with(feature);
        Combatant foe = Skirmish.foe(FOE, at(5, 5));
        Skirmish skirmish = Skirmish.seeded(seed, OPEN, hero, foe);
        skirmish.effects().apply(hero, EffectSpec.of(FOE, "Coils", Ending.OPEN, Condition.GRAPPLED).limiting(Limits.NONE.withHold(hold)));
        skirmish.effects().escapes(hero);
        return hero.conditionList().size();
    }

    @Test
    void inAFightAMonstersGripIsEscapedWithItAndASpellsHoldIsNot() {
        long seed = seedOfLowThenHigh();
        Limits.Hold grip = new Limits.Hold(12, false, 10, 1, null);

        assertThat(escapedFrom(null, seed, grip)).isEqualTo(1);
        assertThat(escapedFrom(new Strong(), seed, grip)).isZero();
        assertThat(escapedFrom(new Strong(), seed, Limits.Hold.ofSpell(12))).isEqualTo(1);
    }

    @Test
    void aLuckySpellAttackRollsItsOneAgain() {
        String label = HERO + ":bolt:" + FOE + ":atk:0";
        long seed = seedOfAOne(label);

        assertThat(hitByABolt(null, seed)).isZero();
        assertThat(hitByABolt(new Lucky(), seed)).isEqualTo(7);
    }

    /** What a bolt of 7 takes off a foe of Armor Class 1, which only a natural 1 misses. */
    private static int hitByABolt(Feature feature, long seed) {
        Spell bolt = new Spell("bolt", "Bolt", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 7), DamageType.FIRE));
        Combatant mage = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(2, 5)).abilities(AbilityScores.of(10, 10, 10, 30, 10, 10))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(), List.of(bolt), false))
                .features(feature == null ? List.of() : List.of(() -> feature)).build());
        Combatant foe = Skirmish.foe(FOE, at(6, 5));
        Skirmish.seeded(seed, OPEN, mage, foe).turnOf(mage, SPEED).castSpell(bolt, foe, 0, false, List.of());
        return foe.maxHp() - foe.hp();
    }

    @Test
    void theChanceToFailASaveReckonsWithARerolledOne() {
        SavingThrow save = SavingThrow.against(Ability.WIS, 10);
        Combatant lucky = with(new Lucky());

        assertThat(new Rolls(Skirmish.on(OPEN, lucky).ctx()).chanceToFail(lucky, save))
                .isCloseTo(1 - Dice.chanceToHit(10, Advantage.NORMAL, true), within(1e-12));
    }

    // ---- less of the damage, then Resistance ---------------------------------------------------

    private static Damage.Component of(int amount, DamageType type) {
        return new Damage.Component(type, amount);
    }

    private static int hitTakes(Combatant hero, Damage.Component... components) {
        Combatant foe = Skirmish.foe(FOE, at(5, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, foe);
        return skirmish.applier().landHit(foe, hero, new Damage(List.of(components), false)).dealt();
    }

    private static Combatant resistingFire(Feature feature) {
        return new Combatant(CombatantSpec.builder("adept", "adept", Side.PARTY, 3, AbilityScores.of(10, 16, 10, 10, 10, 10), 1, 200)
                .position(at(6, 5)).features(List.of(() -> feature)).damageResponses(Map.of(DamageType.FIRE, DamageResponse.RESISTANT))
                .build());
    }

    /** Uncanny Dodge halves and Resistance halves again; taking half first and Resistance second is what the SRD asks. */
    @Test
    void theReactionComesOffBeforeResistance() {
        // 20 Fire, deflected by 1d10 + 3 + 13: what is left is halved
        int reduction = 16 + Dice.rollDie(new LabeledRandom(Skirmish.SEED).stream("adept:deflect"), 10);
        Combatant monk = resistingFire(new DeflectAttacksFeature(13, true));

        assertThat(hitTakes(monk, of(40, DamageType.FIRE))).isEqualTo((40 - reduction) / 2);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void whatIsTakenOffComesFromTheDamageInItsOrder(boolean fireFirst) {
        // 9 and 9 halved to 9: 9 is taken off the first and then Resistance halves the fire that is left
        Combatant rogue = resistingFire(new UncannyDodgeFeature());
        Damage.Component fire = of(9, DamageType.FIRE);
        Damage.Component slashing = of(9, DamageType.SLASHING);

        assertThat(hitTakes(rogue, fireFirst ? fire : slashing, fireFirst ? slashing : fire)).isEqualTo(fireFirst ? 9 : 4);
    }
}
