package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * Petrified (the seed: "You have Resistance to all damage", "You have Immunity to the Poisoned condition") and, when nothing of a
 * fight ends it, out of the fight. And Charmed: "You can't attack the charmer or target the charmer with damaging abilities or
 * magical effects."
 */
class StoneAndCharmTest {

    private static final Grid OPEN = Grid.open(20, 12);
    private static final String HERO = "hero";
    private static final String MEDUSA = "medusa";
    private static final String GAZE = "Petrifying Gaze";
    private static final String BREATH = "Breath";
    private static final String BOLT = "bolt";
    private static final int SPEED = 30;
    private static final int FULL = 20;
    private static final int NEVER = -1000;

    private static final AttackProfile CLAW = Skirmish.melee("Claw", 5, 4);
    private static final EffectSpec STONE = EffectSpec.of(MEDUSA, GAZE, Ending.OPEN, Condition.PETRIFIED);

    private final Combatant medusa = Skirmish.foe(MEDUSA, at(6, 5), CLAW);
    private final Combatant friend = Skirmish.hero("friend", 40, at(8, 8));

    private static Combatant heroAt(Cell at) {
        return new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at).attacks(List.of(CLAW)).build());
    }

    // ---- stone -----------------------------------------------------------------------------------------

    @Test
    void aCreatureOfStoneIsOutOfTheFightAndKeepsItsCell() {
        Combatant hero = heroAt(at(5, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, friend, medusa);
        skirmish.effects().apply(hero, STONE);

        assertThat(hero.isConscious()).isTrue();
        assertThat(hero.isInTheFight()).isFalse();
        TurnApi turn = skirmish.turnOf(medusa, SPEED);
        assertThat(turn.enemies()).containsExactly(friend);
        assertThat(turn.attack(hero, CLAW)).isEmpty();
        assertThat(turn.passage().canEnter(hero.position())).isTrue();
        assertThat(turn.passage().canStop(hero.position())).isFalse();
        TurnApi friends = skirmish.turnOf(friend, SPEED);
        assertThat(friends.allies()).isEmpty();
        assertThat(friends.allAllies()).as("no heal brings it back").isEmpty();
        assertThat(skirmish.ctx().roster().anyStillStanding(Side.PARTY)).isTrue();
        friend.setHp(0);
        assertThat(skirmish.ctx().roster().anyStillStanding(Side.PARTY)).isFalse();
    }

    /** What a time or a save ends is a condition like another. */
    @ParameterizedTest
    @EnumSource(Rider.Until.class)
    void onlyWhatNothingEndsTakesACreatureOutOfTheFight(Rider.Until until) {
        Combatant hero = heroAt(at(5, 5));
        hero.applyEffect(Rider.of(Condition.PETRIFIED, until).effect(medusa, GAZE, hero));
        assertThat(hero.isInTheFight()).isEqualTo(until != Rider.Until.OPEN);
        assertThat(Conditions.canAct(hero)).isFalse();

        Combatant saving = heroAt(at(5, 5));
        saving.applyEffect(STONE.repeating(new RepeatSave(Ability.CON, 15, true)));
        assertThat(saving.isInTheFight()).isTrue();
    }

    @Test
    void stoneResistsAllDamageItIsNotImmuneToAndCannotBePoisoned() {
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5))
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE, DamageType.COLD, DamageResponse.VULNERABLE)).build());
        EffectSpec poison = EffectSpec.of(MEDUSA, "Snake Hair", new Ending.Rounds(10), Condition.POISONED);
        assertThat(hero.damageResponseFor(DamageType.SLASHING)).isEqualTo(DamageResponse.NORMAL);
        assertThat(hero.isImmuneTo(Condition.POISONED)).isFalse();

        hero.applyEffect(STONE);
        hero.applyEffect(poison);

        assertThat(hero.damageResponseFor(DamageType.SLASHING)).isEqualTo(DamageResponse.RESISTANT);
        assertThat(hero.damageResponseFor(DamageType.COLD)).as("beside its vulnerability").isEqualTo(DamageResponse.RESISTANT_AND_VULNERABLE);
        assertThat(hero.damageResponseFor(DamageType.FIRE)).isEqualTo(DamageResponse.IMMUNE);
        assertThat(hero.isImmuneTo(Condition.POISONED)).isTrue();
        assertThat(hero.isImmuneTo(Condition.PRONE)).isFalse();
        assertThat(hero.conditionList()).containsExactly(Condition.PETRIFIED);
        assertThat(hero.effects().takes(poison)).isFalse();
    }

    /** Halved, rounded down, and then doubled: the one does not take the place of the other. */
    @Test
    void stoneIsAsVulnerableAsItWas() {
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(5, 5))
                .damageResponses(Map.of(DamageType.COLD, DamageResponse.VULNERABLE)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, medusa);
        skirmish.applier().deal(medusa, hero, Damage.of(DamageType.COLD, 7));
        assertThat(hero.hp()).isEqualTo(26);
        hero.applyEffect(STONE);
        skirmish.applier().deal(medusa, hero, Damage.of(DamageType.COLD, 7));
        assertThat(hero.hp()).isEqualTo(20);
        skirmish.applier().deal(medusa, hero, Damage.of(DamageType.FIRE, 7));
        assertThat(hero.hp()).isEqualTo(17);
    }

    /** An area hurts what stands in it as stone, by half, and that counts; nothing is aimed at it and it is no target. */
    @Test
    void anAreaHurtsACreatureOfStone() {
        SaveAction breath = new SaveAction(BREATH, SaveAction.Cost.ACTION, new Area.Cone(30), Ability.DEX, 15, Dice.of(0, 1, FULL),
                DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant breather = new Combatant(Skirmish.spec(MEDUSA, Side.ENEMY, 100, at(2, 5)).saveActions(List.of(breath)).build());
        Combatant hero = heroAt(at(5, 5));
        Combatant other = new Combatant(Skirmish.spec("other", Side.PARTY, 40, at(6, 5)).saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, other, breather);
        skirmish.effects().apply(hero, STONE);
        TurnApi turn = skirmish.turnOf(breather, SPEED);
        assertThat(turn.saveActionVictims(breath, hero.position())).containsExactly(other);

        assertThat(turn.useSaveAction(breath, hero.position())).hasValue(FULL + FULL / 2);

        assertThat(hero.hp()).isEqualTo(40 - FULL / 2);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class))
                .containsExactly(new CombatEvent.AbilityUse(MEDUSA, BREATH, "action", 1, FULL + FULL / 2, FULL + FULL / 2));
    }

    // ---- charm -----------------------------------------------------------------------------------------

    private static EffectSpec charm() {
        return EffectSpec.of(MEDUSA, "Charm", Ending.startOfTurnOf(MEDUSA), Condition.CHARMED);
    }

    @Test
    void aCharmedCreatureCanTurnOnAnybodyButItsCharmer() {
        Combatant hero = heroAt(at(5, 5));
        Combatant other = Skirmish.foe("other", at(5, 6));
        Skirmish skirmish = Skirmish.on(OPEN, hero, medusa, other);
        skirmish.effects().apply(hero, charm());

        TurnApi turn = skirmish.turnOf(hero, SPEED);
        assertThat(turn.enemies()).containsExactly(other);
        assertThat(turn.attack(medusa, CLAW)).isEmpty();
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.attack(other, CLAW)).hasValue(4);
        // The charmer walks off, and gets no blow for it; nor does the hero go free of the charmer's.
        skirmish.turnOf(medusa, SPEED).move(route(at(6, 5), at(7, 5), at(8, 5)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(skirmish.turnOf(medusa, SPEED).enemies()).containsExactly(hero);

        skirmish.effects().turnStarts(medusa);
        assertThat(skirmish.turnOf(hero, SPEED).enemies()).containsExactly(medusa, other);
    }

    @Test
    void theCharmedStillWardOffAWalkOfAnybodyElse() {
        Combatant hero = heroAt(at(5, 5));
        Combatant other = Skirmish.foe("other", at(5, 6));
        Skirmish skirmish = Skirmish.on(OPEN, hero, medusa, other);
        skirmish.effects().apply(hero, charm());
        skirmish.turnOf(other, SPEED).move(route(at(5, 6), at(5, 7), at(5, 8)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).hasSize(1);
    }

    private static Spell rays(int count) {
        return new Spell(BOLT, "Bolt", 1, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 30), DamageType.FIRE).withRays(count));
    }

    private static Spell burst() {
        return new Spell("burst", "Burst", 1, Spell.CastingTime.ACTION, 120, false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, FULL), DamageType.FIRE, SpellKind.OnSuccess.HALF).over(new Area.Sphere(20, 120)));
    }

    private static Combatant mage(Spell... spells) {
        return new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(2, 5)).abilities(new AbilityScores(10, 10, 10, 30, 10, 10))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(), List.of(spells), false)).build());
    }

    /** No spell and no ray of one goes at the charmer; an area thrown at somebody else may still catch it. */
    @Test
    void noSpellIsAimedAtTheCharmer() {
        Spell bolt = rays(2);
        Spell burst = burst();
        Combatant mage = mage(bolt, burst);
        Combatant other = new Combatant(Skirmish.spec("other", Side.ENEMY, 10, at(8, 5)).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, medusa, other);
        skirmish.effects().apply(mage, charm());

        assertThat(skirmish.turnOf(mage, SPEED).castSpell(bolt, medusa)).isEmpty();
        assertThat(skirmish.turnOf(mage, SPEED).castSpell(burst, medusa)).isEmpty();
        assertThat(mage.slotCount(1)).isEqualTo(4);
        // The first ray drops the other one, and the second has nobody to go at.
        assertThat(skirmish.turnOf(mage, SPEED).castSpell(bolt, other, null, false, List.of(medusa))).isPresent();
        assertThat(other.isConscious()).isFalse();
        assertThat(medusa.hp()).isEqualTo(100);

        Combatant third = Skirmish.foe("third", at(8, 6));
        Skirmish second = Skirmish.on(OPEN, mage, medusa, third);
        assertThat(second.turnOf(mage, SPEED).castSpell(burst, third)).isPresent();
        assertThat(medusa.hp()).isLessThan(100);
    }

    /** The same for a save action: not at the charmer, though an area may catch it. */
    @Test
    void noSaveActionIsAimedAtTheCharmer() {
        SaveAction breath = new SaveAction(BREATH, SaveAction.Cost.ACTION, new Area.Cone(30), Ability.DEX, 15, Dice.of(0, 1, FULL),
                DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 40, at(2, 5)).saveActions(List.of(breath)).build());
        Combatant other = Skirmish.foe("other", at(7, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, medusa, other);
        skirmish.effects().apply(hero, charm());
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        assertThat(turn.saveActionVictims(breath, medusa.position())).isEmpty();
        assertThat(turn.saveActionVictims(breath, other.position())).containsExactly(medusa, other);
    }

    @Test
    void aCharmOfAnotherCreatureIsNoCharmOfThisOne() {
        Combatant hero = heroAt(at(5, 5));
        hero.applyEffect(EffectSpec.of("another", "Charm", Ending.OPEN, Condition.CHARMED));
        hero.applyEffect(EffectSpec.of(MEDUSA, "Snake Hair", Ending.OPEN, Condition.POISONED));
        assertThat(hero.isCharmedBy(medusa)).isFalse();
        assertThat(Set.copyOf(hero.conditionList())).containsExactlyInAnyOrder(Condition.CHARMED, Condition.POISONED);
    }
}
