package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.IntBinaryOperator;
import java.util.function.ToIntFunction;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * What the engine's rolls are made with: every source of Advantage and Disadvantage of an attack is netted once, and a
 * saving throw knows the conditions of the creature that makes it.
 *
 * <p>Each attack is made with twelve weapons that differ by name only, so from twelve streams. Which of the first two
 * faces of a stream the event shows tells a plain roll (the first) from Advantage (the higher) and Disadvantage (the
 * lower), and among twelve pairs both the higher and the lower come first often enough to tell all three apart.
 */
class RollCircumstancesTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final IntBinaryOperator PLAIN = (first, second) -> first;
    private static final IntBinaryOperator WITH_ADVANTAGE = Math::max;
    private static final IntBinaryOperator WITH_DISADVANTAGE = Math::min;
    private static final String ATTACKER = "attacker";
    private static final String TARGET = "target";
    private static final int NEVER = -1000;
    private static final int ALWAYS = 1000;

    /** Reckless Attack: the attacks of its owner have Advantage. */
    private static final Feature RECKLESS = new Feature() {
        @Override
        public String id() {
            return "reckless";
        }

        @Override
        public OutgoingAttackMods outgoingAttack(Combatant self, Combatant target, AttackProfile weapon) {
            return new OutgoingAttackMods(true, false, 0);
        }
    };

    private static Combatant attacker(Feature... features) {
        return new Combatant(Skirmish.spec(ATTACKER, Side.PARTY, 100, at(2, 2))
                .extraAttacks(11)
                .features(List.of(features).stream().map(FeatureFactory::shared).toList())
                .build());
    }

    private static List<String> twelveNames() {
        List<String> names = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            names.add("Weapon " + i);
        }
        return names;
    }

    /** Every attack of {@code attacker} on {@code target} was rolled the way {@code kept} picks one of two faces. */
    private static void assertRolled(
            Combatant attacker, Combatant target, boolean ranged, IntBinaryOperator kept, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(attacker, target));
        all.addAll(List.of(others));
        Skirmish skirmish = Skirmish.on(OPEN, all.toArray(Combatant[]::new));
        TurnApi turn = skirmish.turnOf(attacker, 30);
        LabeledRandom sameStreams = new LabeledRandom(Skirmish.SEED);
        List<Integer> expected = new ArrayList<>();
        for (String name : twelveNames()) {
            AttackProfile weapon = ranged ? Skirmish.ranged(name, 1) : Skirmish.melee(name, 5, 1);
            assertThat(turn.attack(target, weapon)).isPresent();
            Rng stream = sameStreams.stream(ATTACKER + ":" + name + ":" + TARGET);
            int first = Dice.rollD20(stream);
            expected.add(kept.applyAsInt(first, Dice.rollD20(stream)));
        }
        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::d20).containsExactlyElementsOf(expected);
    }

    @Test
    void advantageDisadvantageAndMoreAdvantageMakeAPlainRoll() {
        // Netted in stages the conditions come to a plain roll first, and Reckless Attack then turns it into Advantage.
        Combatant poisoned = attacker(RECKLESS);
        poisoned.addCondition(Condition.POISONED);
        Combatant restrained = Skirmish.foe(TARGET, at(3, 2));
        restrained.addCondition(Condition.RESTRAINED);
        assertRolled(poisoned, restrained, false, PLAIN);
    }

    @Test
    void twoSourcesOfDisadvantageDoNotOutweighOneOfAdvantage() {
        Combatant attacker = attacker(RECKLESS);
        attacker.addCondition(Condition.POISONED);
        Combatant farAndProne = Skirmish.foe(TARGET, at(8, 2));
        farAndProne.addCondition(Condition.PRONE);
        assertRolled(attacker, farAndProne, true, PLAIN);
    }

    @Test
    void oneSideAloneDecides() {
        assertRolled(attacker(RECKLESS), Skirmish.foe(TARGET, at(3, 2)), false, WITH_ADVANTAGE);
        Combatant poisoned = attacker();
        poisoned.addCondition(Condition.POISONED);
        assertRolled(poisoned, Skirmish.foe(TARGET, at(3, 2)), false, WITH_DISADVANTAGE);
        assertRolled(attacker(), Skirmish.foe(TARGET, at(3, 2)), false, PLAIN);
    }

    // ---- a ranged attack with an enemy at arm's length ------------------------------------------

    private static final int RAYS = 12;

    private static Combatant farOff() {
        return Skirmish.foe(TARGET, at(12, 2));
    }

    /** Every shot of {@code attacker} at an ogre 50 ft off was rolled so, with {@code others} about. */
    private static void assertShotsRolled(IntBinaryOperator kept, Combatant attacker, Combatant... others) {
        assertRolled(attacker, farOff(), true, kept, others);
    }

    @Test
    void aShotWithAnEnemyBesideTheArcherHasDisadvantageWhomeverItIsAimedAt() {
        assertShotsRolled(WITH_DISADVANTAGE, attacker(), Skirmish.foe("beside", at(3, 3)));
        assertRolled(attacker(), Skirmish.foe(TARGET, at(3, 2)), true, WITH_DISADVANTAGE);
    }

    @Test
    void anEnemyTwoCellsOffDoesNotHinderAShot() {
        assertShotsRolled(PLAIN, attacker(), Skirmish.foe("near", at(4, 2)));
        assertShotsRolled(PLAIN, attacker());
    }

    @Test
    void neitherAnEnemyThatCannotActNorOneThatCannotSeeNorOneThatIsDownNorAnAllyHindersAShot() {
        Combatant stunned = Skirmish.foe("stunned", at(3, 2));
        stunned.addCondition(Condition.STUNNED);
        Combatant blinded = Skirmish.foe("blinded", at(3, 3));
        blinded.addCondition(Condition.BLINDED);
        Combatant fallen = Skirmish.foe("fallen", at(1, 2));
        fallen.takeDamage(fallen.hp());
        assertThat(fallen.isDying()).isTrue();
        assertShotsRolled(PLAIN, attacker(), stunned, blinded, fallen, Skirmish.hero("ally", 40, at(2, 3)));
    }

    @Test
    void aBlowIsNeverHinderedByTheEnemiesBesideTheAttacker() {
        assertRolled(attacker(), Skirmish.foe(TARGET, at(3, 2)), false, PLAIN, Skirmish.foe("beside", at(1, 2)));
    }

    @Test
    void closeCombatAndAdvantageMakeAPlainRoll() {
        assertShotsRolled(PLAIN, attacker(RECKLESS), Skirmish.foe("beside", at(3, 3)));
    }

    private static Combatant archer(Side side) {
        return new Combatant(Skirmish.spec(ATTACKER, side, 100, at(2, 2)).extraAttacks(11).build());
    }

    /** The rule is for every creature: a hero beside a monster hinders its shots, and its own side does not. */
    @Test
    void aMonstersShotsAreHinderedByAHeroBesideIt() {
        Combatant far = Skirmish.hero(TARGET, 100, at(12, 2));
        assertRolled(archer(Side.ENEMY), far, true, WITH_DISADVANTAGE, Skirmish.hero("beside", 40, at(3, 3)));
        assertRolled(archer(Side.ENEMY), far, true, PLAIN, Skirmish.foe("its friend", at(3, 3)));
    }

    /**
     * Each of the rays of a spell is a ranged attack of its own. The faces of a spell's rolls are not in the log, so the
     * damage tells: every ray that comes up 11 or more hits, and deals 1.
     */
    @Test
    void everyRayOfASpellIsHinderedByAnEnemyBesideTheCaster() {
        assertThat(raysThatHit(Skirmish.foe("beside", at(3, 3)))).isEqualTo(raysOf(Faces::withDisadvantage));
        assertThat(raysThatHit(Skirmish.foe("near", at(4, 2)))).isEqualTo(raysOf(Faces::plain)).isGreaterThan(raysOf(Faces::withDisadvantage));
    }

    private static int raysThatHit(Combatant other) {
        Spell rays = new Spell("rays", "Rays", 0, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 1), DamageType.FORCE).withRays(RAYS));
        Combatant caster = new Combatant(Skirmish.spec(ATTACKER, Side.PARTY, 40, at(2, 2))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(rays), List.of(), false)).build());
        int hitOnAnEleven = 11 + caster.spellAttackBonus();
        Combatant target = new Combatant(CombatantSpec.builder(TARGET, TARGET, Side.ENEMY, 5, AbilityScores.allTens(), hitOnAnEleven, 100)
                .position(at(12, 2)).build());
        return Skirmish.on(OPEN, caster, target, other).turnOf(caster, 30).castSpell(rays, target).orElseThrow();
    }

    private static int raysOf(ToIntFunction<Faces> kept) {
        int hits = 0;
        for (int ray = 0; ray < RAYS; ray++) {
            hits += kept.applyAsInt(Faces.of(ATTACKER + ":rays:" + TARGET + ":atk:" + ray)) >= 11 ? 1 : 0;
        }
        return hits;
    }

    // ---- saving throws -------------------------------------------------------------------------

    private static final String SAVE = "a save";

    private static Combatant saver(int dexAndWis) {
        return new Combatant(Skirmish.spec("saver", Side.PARTY, 40, at(2, 2))
                .saveBonuses(Map.of(Ability.DEX, dexAndWis, Ability.WIS, dexAndWis)).build());
    }

    private static AttackResolver.SaveResult save(Skirmish skirmish, Combatant saver, Ability ability, int dc) {
        return new Rolls(skirmish.ctx()).save(SAVE, saver, SavingThrow.against(ability, dc), "tag");
    }

    @Test
    void aParalyzedCreatureFailsADexteritySaveAndNothingIsDrawn() {
        Combatant paralyzed = saver(ALWAYS);
        paralyzed.addCondition(Condition.PARALYZED);
        paralyzed.applyBuff(new BuffSpec("bless", "cleric", 10, null, Dice.of(1, 4), 0, false, null, false));
        Skirmish skirmish = Skirmish.on(OPEN, paralyzed);

        assertThat(save(skirmish, paralyzed, Ability.DEX, 1).success()).isFalse();

        // Both streams are still at their first draw: neither the d20 nor the d4 was rolled and thrown away.
        LabeledRandom untouched = new LabeledRandom(Skirmish.SEED);
        String bless = "saver:buff-save:bless:tag";
        assertThat(skirmish.ctx().rng().next(SAVE)).isEqualTo(untouched.next(SAVE));
        assertThat(skirmish.ctx().rng().next(bless)).isEqualTo(untouched.next(bless));
    }

    @Test
    void aParalyzedCreatureRollsItsWisdomSave() {
        Combatant paralyzed = saver(ALWAYS);
        paralyzed.addCondition(Condition.PARALYZED);
        assertThat(save(Skirmish.on(OPEN, paralyzed), paralyzed, Ability.WIS, 20).success()).isTrue();
    }

    @Test
    void aRestrainedCreatureKeepsTheLowerOfTwoRollsOnADexteritySaveOnly() {
        Combatant restrained = saver(0);
        restrained.addCondition(Condition.RESTRAINED);
        Skirmish skirmish = Skirmish.on(OPEN, restrained);
        Rng dex = new LabeledRandom(Skirmish.SEED).stream(SAVE);
        for (int i = 0; i < 12; i++) {
            int lower = Math.min(Dice.rollD20(dex), Dice.rollD20(dex));
            assertThat(save(skirmish, restrained, Ability.DEX, 10).d20()).isEqualTo(lower);
        }
        int plain = Dice.rollD20(dex);
        assertThat(save(skirmish, restrained, Ability.WIS, 10).d20()).isEqualTo(plain);
    }

    @Test
    void aFreeCreatureRollsAsItAlwaysDid() {
        Combatant free = saver(NEVER);
        assertThat(save(Skirmish.on(OPEN, free), free, Ability.DEX, 1))
                .isEqualTo(AttackResolver.resolveSave(new LabeledRandom(Skirmish.SEED).stream(SAVE), AttackResolver.SaveParams.of(NEVER, 1)));
    }
}
