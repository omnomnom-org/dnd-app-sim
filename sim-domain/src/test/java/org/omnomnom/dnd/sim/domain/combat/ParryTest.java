package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Parry and Riposte. The hero's blow comes at the knight with a total the test knows, from a replay of its stream, and the
 * knight's Armor Class is set by it.
 */
class ParryTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final String HERO = "hero";
    private static final String KNIGHT = "knight";
    private static final Parry PARRY = new Parry("Parry", 2, null);
    private static final AttackProfile RAPIER = Skirmish.melee("Rapier", 5, 6);
    private static final Parry RIPOSTE = new Parry("Riposte", 3, RAPIER);
    private static final CombatEvent.AbilityUse PARRIED = CombatEvent.AbilityUse.harmless(KNIGHT, "Parry", "reaction");

    private static final class Hits implements Feature {
        private int count;

        @Override
        public String id() {
            return "hits";
        }

        @Override
        public List<ExtraDamage> onHit(OnHitContext ctx) {
            count++;
            return List.of();
        }
    }

    private final Hits hits = new Hits();
    private final Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 100, at(5, 5)).extraAttacks(3).features(List.of(() -> hits)).build());

    private static AttackProfile sword(int critRange) {
        return AttackProfile.builder("Sword", AttackKind.MELEE, 20, Dice.of(0, 1, 7), DamageType.SLASHING).critRange(critRange).reachFt(10)
                .onHit(Rider.of(Condition.PRONE, Rider.Until.OPEN)).build();
    }

    private static int totalOf(AttackProfile attack) {
        int d20 = Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream(HERO + ":" + attack.name() + ":" + KNIGHT));
        assertThat(d20).isBetween(2, 19);
        return d20 + attack.attackBonus();
    }

    /** A knight whose Armor Class the first blow of this attack reaches with {@code over} to spare. */
    private static Combatant knight(Parry how, AttackProfile attack, int over, int x) {
        return new Combatant(Skirmish.spec(KNIGHT, Side.ENEMY, 100, at(x, 5)).ac(totalOf(attack) - over).attacks(List.of(RAPIER))
                .features(List.of(() -> new MonsterTraits.Parries(how))).build());
    }

    @ParameterizedTest
    @CsvSource({"0, 2, true", "1, 2, true", "2, 2, false", "2, 3, true", "3, 3, false"})
    void aHitThatTheBonusCanTurnIsAMissInEveryRespect(int over, int bonus, boolean parried) {
        Combatant knight = knight(new Parry("Parry", bonus, null), sword(20), over, 6);
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);
        assertThat(skirmish.turnOf(hero, SPEED).attack(knight, sword(20))).hasValue(parried ? 0 : 7);
        assertThat(knight.hp()).isEqualTo(parried ? 100 : 93);
        assertThat(knight.hasCondition(Condition.PRONE)).isEqualTo(!parried);
        assertThat(hits.count).isEqualTo(parried ? 0 : 1);
        assertThat(skirmish.ctx().reactions().available(knight)).as("the reaction is kept for what it can turn").isEqualTo(!parried);
        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::hit).containsExactly(!parried);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).hasSize(parried ? 1 : 0);
        if (parried) {
            assertThat(skirmish.events()).element(0).isEqualTo(PARRIED);
        }
    }

    @Test
    void noParryTurnsACriticalHitNorABowshot() {
        Combatant knight = knight(PARRY, sword(20), 0, 6);
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);
        assertThat(skirmish.turnOf(hero, SPEED).attack(knight, sword(2))).hasValue(7);
        AttackProfile bow = Skirmish.ranged("Bow", 4);
        Combatant target = knight(PARRY, bow, 0, 8);
        Skirmish second = Skirmish.on(OPEN, hero, target);
        assertThat(second.turnOf(hero, SPEED).attack(target, bow)).hasValue(4);
        assertThat(second.of(CombatEvent.AbilityUse.class)).isEmpty();
    }

    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"INCAPACITATED", "STUNNED"})
    void whoCannotReactCannotParry(Condition condition) {
        Combatant knight = knight(PARRY, sword(20), 0, 6);
        knight.addCondition(condition);
        assertThat(Skirmish.on(OPEN, hero, knight).turnOf(hero, SPEED).attack(knight, sword(20))).hasValue(7);
    }

    /** One reaction a round, for a parry or an opportunity attack, whichever comes first. */
    @Test
    void aKnightThatHasParriedStrikesAtNobodyWhoLeavesAndTheOtherWayRound() {
        AttackProfile again = AttackProfile.builder("Sword", AttackKind.MELEE, 40, Dice.of(0, 1, 7), DamageType.SLASHING).build();
        Combatant knight = knight(PARRY, sword(20), 0, 6);
        Skirmish skirmish = Skirmish.on(OPEN, hero, knight);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        turn.attack(knight, sword(20));
        assertThat(turn.attack(knight, again)).as("no second parry").hasValue(7);
        assertThat(turn.threats()).isEmpty();
        turn.move(route(at(5, 5), at(4, 5)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).isEmpty();
        skirmish.ctx().reactions().startTurnOf(knight);
        assertThat(turn.threats()).hasSize(1);

        Combatant struck = knight(PARRY, sword(20), 0, 6);
        hero.setPosition(at(5, 5));
        Skirmish second = Skirmish.on(OPEN, hero, struck);
        TurnApi leaving = second.turnOf(hero, SPEED);
        leaving.move(route(at(5, 5), at(4, 5)));
        assertThat(second.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(leaving.attack(struck, sword(20))).as("it has struck already").hasValue(7);
    }

    /** "On a miss, the pirate makes one Rapier attack against the triggering creature if within range." */
    @Test
    void aRiposteStrikesBackAtWhomItReaches() {
        Combatant pirate = knight(RIPOSTE, sword(20), 0, 6);
        Skirmish skirmish = Skirmish.on(OPEN, hero, pirate);
        assertThat(skirmish.turnOf(hero, SPEED).attack(pirate, sword(20))).hasValue(0);
        assertThat(hero.hp()).isEqualTo(94);
        List<CombatEvent> events = new ArrayList<>(skirmish.events());
        assertThat(events).hasSize(2).first().isEqualTo(new CombatEvent.AbilityUse(KNIGHT, "Riposte", "reaction", 1, 6, 6));
        assertThat(events.get(1)).isInstanceOf(CombatEvent.Attack.class);

        Combatant distant = knight(RIPOSTE, sword(20), 0, 7);
        Skirmish second = Skirmish.on(OPEN, hero, distant);
        assertThat(second.turnOf(hero, SPEED).attack(distant, sword(20))).hasValue(0);
        assertThat(hero.hp()).as("ten feet away").isEqualTo(94);
        assertThat(second.of(CombatEvent.AbilityUse.class)).containsExactly(CombatEvent.AbilityUse.harmless(KNIGHT, "Riposte", "reaction"));
    }

    @Test
    void aHeroStruckDownByARiposteHasNoFurtherAttack() {
        hero.setHp(6);
        Combatant pirate = knight(RIPOSTE, sword(20), 0, 6);
        TurnApi turn = Skirmish.on(OPEN, hero, pirate).turnOf(hero, SPEED);
        assertThat(turn.attack(pirate, sword(20))).hasValue(0);
        assertThat(hero.isDying()).isTrue();
        assertThat(turn.attack(pirate, sword(20))).isEmpty();
    }
}
