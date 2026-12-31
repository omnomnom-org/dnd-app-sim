package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * A monster that cannot cast spells (Befuddlement) casts none, whichever way its stat block gives it one: as an attack, on itself, as a
 * save action, in a routine or as a legendary option. Without the bar it casts each of them.
 */
class BarredMonsterTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final int SPEED = 30;
    private static final String UNSEEN = "Invisibility";
    private static final String ZAP_NAME = "Zap";
    private static final int CLAW_DAMAGE = 3;
    private static final AttackProfile CLAW = Skirmish.melee("Claw", 5, CLAW_DAMAGE);
    private static final AttackProfile ZAP = AttackProfile
            .builder(ZAP_NAME, AttackKind.RANGED, 20, Dice.of(0, 1, 30), DamageType.LIGHTNING)
            .rangeFt(90).casting(new AttackProfile.Casting(SpellMark.at(1), 1)).build();
    private static final SelfSpell INVISIBILITY =
            new SelfSpell(UNSEEN, SpellMark.heldAt(2), new Rider(Set.of(Condition.INVISIBLE), Until.OPEN, null, Limits.NONE, null, true));
    private static final SaveAction BREATH = cone("Breath", null);
    private static final SaveAction BOLT = cone("Bolt", SpellMark.at(3));

    private static SaveAction cone(String name, SpellMark mark) {
        return new SaveAction(name, Cost.ACTION, new Area.Cone(60), Ability.WIS, 15, Dice.of(0, 1, 10), DamageType.LIGHTNING, List.of(), true,
                false, new Usage.AtWill(), List.of(), null, mark);
    }

    private static CombatantSpec.Builder monster() {
        return Skirmish.spec("monster", Side.ENEMY, 200, at(2, 5)).attacks(List.of(CLAW, ZAP));
    }

    private static Combatant built(CombatantSpec.Builder spec, boolean barred) {
        Combatant monster = new Combatant(spec.build());
        if (barred) {
            monster.effects().apply(EffectSpec.of("hero", "Befuddlement", Ending.OPEN).limiting(Limits.NONE.barringSpells()), 0);
        }
        return monster;
    }

    private static Combatant hero(int x) {
        return Skirmish.hero("hero", 200, at(x, 5));
    }

    private static List<String> spells(List<CombatEvent.SpellCast> cast) {
        return cast.stream().map(CombatEvent.SpellCast::spell).toList();
    }

    /** One round in which nobody acts on their own turn: what happens is what legendary actions do. */
    private static EventLog legendaryRound(Combatant boss, Combatant hero) {
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(boss, hero), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aSpellAsAnAttackIsNotCast(boolean barred) {
        Combatant monster = built(monster(), barred);
        Combatant hero = hero(6);
        Skirmish skirmish = Skirmish.on(OPEN, monster, hero);
        boolean cast = skirmish.resolvers().monsterSpells().cast(monster, hero, ZAP, List.of(), Cost.ACTION, null).isPresent();
        assertThat(cast).isEqualTo(!barred);
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).hasSize(barred ? 0 : 1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aSpellOnItselfIsNotCast(boolean barred) {
        Combatant monster = built(monster().selfSpells(List.of(INVISIBILITY)), barred);
        boolean cast = Skirmish.on(OPEN, monster, hero(6)).turnOf(monster, SPEED).castOnItself(INVISIBILITY);
        assertThat(cast).isEqualTo(!barred);
        assertThat(monster.hasCondition(Condition.INVISIBLE)).isEqualTo(!barred);
    }

    /** The breath beside the spell is no spell, and stays. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aSpellAsASaveActionIsNotUsed(boolean barred) {
        Combatant first = built(monster().saveActions(List.of(BREATH, BOLT)), barred);
        Combatant second = built(monster().saveActions(List.of(BREATH, BOLT)), barred);
        boolean spell = Skirmish.on(OPEN, first, hero(6)).turnOf(first, SPEED).useSaveAction(BOLT, at(3, 5)).isPresent();
        boolean breath = Skirmish.on(OPEN, second, hero(6)).turnOf(second, SPEED).useSaveAction(BREATH, at(3, 5)).isPresent();
        assertThat(List.of(spell, breath)).containsExactly(!barred, true);
    }

    /** The routine with the spell is the stronger one; the other is what is left. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aSpellInARoutineIsNotCast(boolean barred) {
        List<AttackRoutine> routines = List.of(
                new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(ZAP)))),
                new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(CLAW)))));
        Combatant monster = built(monster().routines(routines), barred);
        Skirmish skirmish = Skirmish.on(OPEN, monster, hero(3));
        TacticalPolicy.DEFAULT.act(skirmish.turnOf(monster, SPEED));
        assertThat(spells(skirmish.of(CombatEvent.SpellCast.class))).isEqualTo(barred ? List.of() : List.of(ZAP_NAME));
        assertThat(skirmish.of(CombatEvent.Attack.class).stream().map(CombatEvent.Attack::weapon))
                .isEqualTo(barred ? List.of("Claw") : List.of());
    }

    /** The hero is beside it: barred, it takes the claw, which is the weaker of its two options. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aLegendaryAttackThatIsASpellIsNotMade(boolean barred) {
        Combatant boss = built(monster().legendaryActions(1).legendaryOptions(List.of(
                new LegendaryOption(ZAP_NAME, List.of(ZAP), 0, false),
                new LegendaryOption("Claw", List.of(CLAW), 0, false))), barred);
        EventLog log = legendaryRound(boss, hero(3));
        assertThat(spells(log.of(CombatEvent.SpellCast.class))).isEqualTo(barred ? List.of() : List.of(ZAP_NAME));
        assertThat(log.of(CombatEvent.Legendary.class).stream().map(CombatEvent.Legendary::damage))
                .isEqualTo(barred ? List.of(CLAW_DAMAGE) : List.of());
    }

    /** Nobody is in reach of the claw, so the spell on itself is what there is to do. */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void aLegendarySpellOnItselfIsNotCast(boolean barred) {
        Combatant boss = built(monster().legendaryActions(1).legendaryOptions(List.of(
                LegendaryOption.of("Cloaked Flight", INVISIBILITY, false),
                new LegendaryOption("Claw", List.of(CLAW), 0, false))), barred);
        EventLog log = legendaryRound(boss, hero(30));
        assertThat(spells(log.of(CombatEvent.SpellCast.class))).isEqualTo(barred ? List.of() : List.of(UNSEEN));
        assertThat(boss.hasCondition(Condition.INVISIBLE)).isEqualTo(!barred);
    }
}
