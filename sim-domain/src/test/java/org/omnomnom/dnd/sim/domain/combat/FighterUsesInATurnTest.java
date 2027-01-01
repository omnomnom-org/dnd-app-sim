package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.SneakAttackFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** Second Wind and Action Surge as the engine plays them, for a creature of level 5 that carries the pools. */
class FighterUsesInATurnTest {

    private static final int SPEED = 30;
    private static final int MAX_HP = 60;
    private static final Grid FIELD = Grid.open(30, 12);
    private static final Cell HERE = at(5, 5);
    private static final Cell BESIDE = at(6, 5);
    private static final String HERO = "hero";
    private static final AttackProfile SWORD = Skirmish.melee("Sword", 5, 1);
    private static final SaveAction CONE = new SaveAction("cone", SaveAction.Cost.ACTION, new Area.Cone(15), Ability.DEX, 15,
            Dice.of(0, 1, 10), DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.Pool(ResourceIds.BREATH_WEAPON),
            List.of(), null, null);

    private final Combatant foe = new Combatant(
            Skirmish.spec("foe", Side.ENEMY, 500, BESIDE).saveBonuses(Map.of(Ability.DEX, -50, Ability.WIS, -50)).build());

    private static ResourceSpec secondWind(int uses) {
        return new ResourceSpec(ResourceIds.SECOND_WIND, uses, Recharge.of(1), Recharge.FULL);
    }

    private static ResourceSpec actionSurge(int uses) {
        return new ResourceSpec(ResourceIds.ACTION_SURGE, uses, Recharge.FULL, Recharge.FULL);
    }

    private static CombatantSpec.Builder fighter(ResourceSpec... pools) {
        return Skirmish.spec(HERO, Side.PARTY, MAX_HP, HERE)
                .attacks(List.of(SWORD))
                .extraAttacks(1)
                .resources(List.of(pools));
    }

    private Skirmish fight(Combatant hero) {
        return Skirmish.on(FIELD, hero, foe);
    }

    private static int attacksMade(TurnApi turn, Combatant target) {
        int made = 0;
        while (turn.attack(target, SWORD).isPresent()) {
            made++;
        }
        return made;
    }

    private static List<CombatEvent.AbilityUse> uses(Skirmish skirmish) {
        return skirmish.of(CombatEvent.AbilityUse.class);
    }

    // ---- Second Wind -----------------------------------------------------------------------------------

    /** 1d10 plus the level, the die from a stream of the creature's own. */
    @Test
    void secondWindHealsATenSidedDieAndTheLevelForTheBonusAction() {
        Combatant hero = new Combatant(fighter(secondWind(3)).build());
        hero.setHp(10);
        Skirmish skirmish = fight(hero);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        int expected = Dice.of(1, 10, 5).roll(new LabeledRandom(Skirmish.SEED).stream(HERO + ":second-wind"));

        assertThat(turn.secondWind()).hasValue(expected);

        assertThat(hero.hp()).isEqualTo(10 + expected);
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(turn.resources().action()).isTrue();
        assertThat(hero.resourceCount(ResourceIds.SECOND_WIND)).isEqualTo(2);
        assertThat(skirmish.events()).containsExactly(
                CombatEvent.AbilityUse.harmless(HERO, "Second Wind", "bonus-action"),
                new CombatEvent.Heal(HERO, HERO, expected));
    }

    @Test
    void secondWindNeverTakesTheCreatureAboveItsMaximum() {
        Combatant hero = new Combatant(fighter(secondWind(3)).build());
        hero.setHp(MAX_HP - 2);

        assertThat(fight(hero).turnOf(hero, SPEED).secondWind()).hasValue(2);

        assertThat(hero.hp()).isEqualTo(MAX_HP);
    }

    @Test
    void secondWindNeedsAUseAndABonusActionAndACreatureThatCanAct() {
        Combatant none = new Combatant(fighter().build());
        none.setHp(10);
        Combatant spent = new Combatant(fighter(secondWind(2)).build());
        spent.setHp(10);
        TurnApi turn = fight(spent).turnOf(spent, SPEED);
        turn.secondWind();
        int hp = spent.hp();

        assertThat(turn.secondWind()).as("no second Bonus Action").isEmpty();
        assertThat(fight(none).turnOf(none, SPEED).secondWind()).isEmpty();
        assertThat(spent.hp()).isEqualTo(hp);
        assertThat(spent.resourceCount(ResourceIds.SECOND_WIND)).isEqualTo(1);

        spent.applyEffect(EffectSpec.of("somebody", "stun", new Ending.Rounds(3), Condition.STUNNED));
        assertThat(fight(spent).turnOf(spent, SPEED).secondWind()).isEmpty();
        assertThat(spent.resourceCount(ResourceIds.SECOND_WIND)).isEqualTo(1);
    }

    // ---- Action Surge ----------------------------------------------------------------------------------

    @Test
    void actionSurgeGivesTheActionBackOnceItsAttacksAreMade() {
        Combatant hero = new Combatant(fighter(actionSurge(1)).build());
        Skirmish skirmish = fight(hero);
        TurnApi turn = skirmish.turnOf(hero, SPEED);

        assertThat(turn.actionSurge()).as("the action is still there").isFalse();
        turn.attack(foe, SWORD);
        assertThat(turn.actionSurge()).as("an attack of the action is left").isFalse();
        turn.attack(foe, SWORD);
        assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(1);

        assertThat(turn.actionSurge()).isTrue();

        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.resources().bonus()).isTrue();
        assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE)).isZero();
        assertThat(uses(skirmish)).containsExactly(CombatEvent.AbilityUse.harmless(HERO, "Action Surge", "none"));
        assertThat(attacksMade(turn, foe)).isEqualTo(2);
    }

    @Test
    void ofTwoUsesOneIsUsedOnATurn() {
        Combatant hero = new Combatant(fighter(actionSurge(2)).build());
        Skirmish skirmish = fight(hero);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        attacksMade(turn, foe);
        turn.actionSurge();
        attacksMade(turn, foe);

        assertThat(turn.actionSurge()).isFalse();
        assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(1);

        TurnApi next = skirmish.turnOf(hero, SPEED);
        attacksMade(next, foe);
        assertThat(next.actionSurge()).isTrue();
    }

    @Test
    void anActionSpentOnSomethingElseComesBackTooAndNoneWithoutAUseOrForACreatureThatCannotAct() {
        Combatant dasher = new Combatant(fighter(actionSurge(1)).build());
        TurnApi turn = fight(dasher).turnOf(dasher, SPEED);
        turn.dash();
        assertThat(turn.actionSurge()).isTrue();

        Combatant without = new Combatant(fighter().build());
        TurnApi plain = fight(without).turnOf(without, SPEED);
        plain.dash();
        assertThat(plain.actionSurge()).isFalse();
        assertThat(plain.resources().action()).isFalse();

        Combatant stunned = new Combatant(fighter(actionSurge(1)).build());
        TurnApi late = fight(stunned).turnOf(stunned, SPEED);
        late.dash();
        stunned.applyEffect(EffectSpec.of("somebody", "stun", new Ending.Rounds(3), Condition.STUNNED));
        assertThat(late.actionSurge()).isFalse();
        assertThat(stunned.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(1);
    }

    /** "Either an action or a Bonus Action": an action that the Bonus Action took with it was never taken. */
    @Test
    void anActionThatWasLostIsNotOneThatWasTaken() {
        Combatant hero = new Combatant(fighter(actionSurge(1), secondWind(2)).build());
        TurnApi turn = TurnActions.begin(hero, new TurnResources(SPEED, 0, true), fight(hero).resolvers());
        turn.secondWind();

        assertThat(turn.resources().action()).isFalse();
        assertThat(turn.actionSurge()).isFalse();
        assertThat(hero.resourceCount(ResourceIds.ACTION_SURGE)).isEqualTo(1);
    }

    /** A Breath Weapon takes the place of an attack of the Attack action, and the further action has such attacks. */
    @Test
    void aBreathIsAllowedAmongTheAttacksOfTheSurgeAndOnlyOnceInEachAction() {
        Combatant hero = new Combatant(fighter(actionSurge(1), ResourceSpec.longRest(ResourceIds.BREATH_WEAPON, 3))
                .inPlaceOfAnAttack(List.of(CONE))
                .build());
        TurnApi turn = fight(hero).turnOf(hero, SPEED);
        assertThat(turn.breathe(CONE, List.of(BESIDE))).isPresent();
        assertThat(turn.breathe(CONE, List.of(BESIDE))).as("one in an action").isEmpty();
        turn.attack(foe, SWORD);

        assertThat(turn.actionSurge()).isTrue();

        assertThat(turn.breathe(CONE, List.of(BESIDE))).isPresent();
        assertThat(turn.breathe(CONE, List.of(BESIDE))).isEmpty();
        assertThat(attacksMade(turn, foe)).isEqualTo(1);
        assertThat(hero.resourceCount(ResourceIds.BREATH_WEAPON)).isEqualTo(1);
    }

    /** What is done once a turn is done once, however many actions the turn has. */
    @Test
    void sneakAttackStaysOnceInATurnWithASurge() {
        AttackProfile rapier = AttackProfile.builder("Rapier", AttackKind.MELEE, 20, Dice.of(0, 1, 1), DamageType.PIERCING)
                .reachFt(5).finesse(true).build();
        Combatant hero = new Combatant(fighter(actionSurge(1))
                .attacks(List.of(rapier))
                .features(List.of(() -> new SneakAttackFeature(2)))
                .build());
        Combatant friend = Skirmish.hero("friend", 100, at(6, 6));
        Skirmish skirmish = Skirmish.on(FIELD, hero, friend, foe);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        turn.attack(foe, rapier);
        turn.attack(foe, rapier);
        turn.actionSurge();
        turn.attack(foe, rapier);
        turn.attack(foe, rapier);

        assertThat(skirmish.of(CombatEvent.Attack.class)).hasSize(4)
                .filteredOn(attack -> attack.damage() > 1)
                .hasSize(1);
    }

    // ---- the Magic action ------------------------------------------------------------------------------

    private static Combatant caster() {
        return new Combatant(fighter(actionSurge(1))
                .spellcasting(new SpellcastingSpec(Ability.INT,
                        List.of(new SpellcastingSpec.Slot(1, 2), new SpellcastingSpec.Slot(3, 2)),
                        List.of(SpellCatalog.FIRE_BOLT), List.of(SpellCatalog.HEALING_WORD, SpellCatalog.FIREBALL), false))
                .build());
    }

    @Test
    void aSpellThatTakesTheActionIsRefusedWithTheSurgesAction() {
        Combatant hero = caster();
        TurnApi turn = fight(hero).turnOf(hero, SPEED);
        attacksMade(turn, foe);
        turn.actionSurge();

        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, foe)).isEqualTo(OptionalInt.empty());
        assertThat(turn.castSpellAt(SpellCatalog.FIREBALL, at(12, 5), null, false)).isEqualTo(OptionalInt.empty());

        assertThat(turn.resources().action()).isTrue();
        assertThat(hero.slotCount(3)).isEqualTo(2);
    }

    /** What takes a Bonus Action is no Magic action, and a spell of the ordinary action is cast before or after none. */
    @Test
    void aSpellOfTheOrdinaryActionAndOneForABonusActionAreAllowed() {
        Combatant hero = caster();
        TurnApi first = fight(hero).turnOf(hero, SPEED);

        assertThat(first.castSpell(SpellCatalog.FIRE_BOLT, foe)).isPresent();
        assertThat(first.actionSurge()).isTrue();
        assertThat(attacksMade(first, foe)).isEqualTo(2);

        hero.setHp(10);
        hero.regainResource(ResourceIds.ACTION_SURGE, 1);
        TurnApi second = fight(hero).turnOf(hero, SPEED);
        attacksMade(second, foe);
        second.actionSurge();
        assertThat(second.castSpell(SpellCatalog.HEALING_WORD, hero)).isPresent();
    }

    /** The one spell a creature casts on itself with the action is a Magic action like any other. */
    @Test
    void aSpellOnItselfIsRefusedTooWithTheSurgesAction() {
        SelfSpell unseen = new SelfSpell("Invisibility", SpellMark.heldAt(2),
                new Rider(Set.of(Condition.INVISIBLE), Rider.Until.OPEN, null, Limits.NONE, null, true));
        Combatant hero = new Combatant(fighter(actionSurge(1)).selfSpells(List.of(unseen)).build());
        Skirmish skirmish = fight(hero);
        TurnResources turn = new TurnResources(SPEED, 0);
        TurnApi api = TurnActions.begin(hero, turn, skirmish.resolvers());
        api.dash();
        api.actionSurge();

        assertThat(skirmish.resolvers().castOnItself(hero, unseen, turn)).isFalse();
    }
}
