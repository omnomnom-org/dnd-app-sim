package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** Creature types and condition immunities: who a save-or-condition effect can take hold of, and who it cannot. */
class CreatureTypeAndImmunityTest {

    private static final String HUMANOID = "humanoid";
    private static final String FIEND = "fiend";

    private static final SpellKind.Control HOLD = (SpellKind.Control) SpellCatalog.HOLD_PERSON.kind();
    private static final SpellKind.Control PATTERN = (SpellKind.Control) SpellCatalog.HYPNOTIC_PATTERN.kind();

    private static final AttackProfile DAGGER =
            AttackProfile.builder("Dagger", AttackKind.MELEE, 5, Dice.of(1, 4, 2), DamageType.PIERCING).reachFt(5).build();
    private static final AttackProfile GREATAXE =
            AttackProfile.builder("Greataxe", AttackKind.MELEE, 7, Dice.of(2, 12, 5), DamageType.SLASHING).reachFt(5).build();

    /** A dangerous enemy that fails every Wisdom save. */
    /** Farther from the caster than a Hypnotic Pattern is wide, so that it does not catch the one who casts it. */
    private static final Cell OUT_OF_THE_PATTERN = new Cell(7, 2);

    private static Combatant foe(String type, Set<Condition> immunities) {
        return new Combatant(CombatantSpec.builder("foe", "Foe", Side.ENEMY, 1, AbilityScores.of(18, 12, 16, 8, 10, 8), 14, 120)
                .attacks(List.of(GREATAXE))
                .saveBonuses(Map.of(Ability.WIS, -50))
                .creatureType(type)
                .conditionImmunities(immunities)
                .position(new Cell(4, 2))
                .build());
    }

    private static Combatant caster(Spell... spells) {
        return new Combatant(CombatantSpec.builder("caster", "Caster", Side.PARTY, 5, AbilityScores.of(8, 14, 14, 18, 12, 10), 13, 40)
                .attacks(List.of(DAGGER))
                .spellcasting(new SpellcastingSpec(
                        Ability.INT,
                        List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(2, 3), new SpellcastingSpec.Slot(3, 2)),
                        List.of(), List.of(spells), false))
                .position(new Cell(2, 2))
                .build());
    }

    /** One round in which the caster follows {@code policy} and the foe stands still. */
    private static EventLog round(Combatant caster, Combatant foe, TurnPolicy policy) {
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(12, 12), List.of(caster, foe), new LabeledRandom(3))
                .policyFor(c -> c == caster ? policy : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        return log;
    }

    private static TurnPolicy cast(Spell spell, int slot) {
        return api -> api.castSpell(spell, api.enemies().get(0), slot, false);
    }

    // ---- who an effect can take hold of --------------------------------------------------------

    @Test
    void anEffectLimitedToACreatureTypeSparesTheOthers() {
        assertThat(Conditions.isSusceptibleTo(foe(HUMANOID, Set.of()), HOLD)).isTrue();
        assertThat(Conditions.isSusceptibleTo(foe(FIEND, Set.of()), HOLD)).isFalse();
        // A creature whose type is not known (a character, a reference-engine monster) is not held back by the limit.
        assertThat(Conditions.isSusceptibleTo(foe(null, Set.of()), HOLD)).isTrue();
        assertThat(Conditions.isSusceptibleTo(foe(FIEND, Set.of()), PATTERN)).isTrue();
    }

    @Test
    void aCreatureImmuneToTheConditionOrToWhatCarriesItIsSpared() {
        assertThat(Conditions.isSusceptibleTo(foe(HUMANOID, Set.of(Condition.PARALYZED)), HOLD)).isFalse();
        assertThat(Conditions.isSusceptibleTo(foe(HUMANOID, Set.of(Condition.CHARMED)), HOLD)).isTrue();
        // Hypnotic Pattern incapacitates by charming.
        assertThat(Conditions.isSusceptibleTo(foe(FIEND, Set.of(Condition.CHARMED)), PATTERN)).isFalse();
        assertThat(Conditions.isSusceptibleTo(foe(FIEND, Set.of(Condition.INCAPACITATED)), PATTERN)).isFalse();
    }

    @Test
    void anImmuneCreatureNeverGainsTheCondition() {
        Combatant c = foe(FIEND, Set.of(Condition.POISONED, Condition.STUNNED));
        assertThat(c.isImmuneTo(Condition.STUNNED)).isTrue();
        assertThat(c.isImmuneTo(Condition.PRONE)).isFalse();
        c.addCondition(Condition.STUNNED);
        c.applyEffect(EffectSpec.of("caster", "Effect", new Ending.Rounds(3), Condition.POISONED));
        c.addCondition(Condition.PRONE);
        assertThat(c.conditionList()).containsExactly(Condition.PRONE);
        assertThat(Conditions.canAct(c)).isTrue();
    }

    // ---- casting -------------------------------------------------------------------------------

    @Test
    void holdPersonParalyzesAHumanoid() {
        Combatant caster = caster(SpellCatalog.HOLD_PERSON);
        Combatant target = foe(HUMANOID, Set.of());
        round(caster, target, cast(SpellCatalog.HOLD_PERSON, 2));
        assertThat(target.hasCondition(Condition.PARALYZED)).isTrue();
        assertThat(caster.slotCount(2)).isEqualTo(2);
    }

    @Test
    void holdPersonDoesNothingToAFiendButTheSlotIsStillSpent() {
        Combatant caster = caster(SpellCatalog.HOLD_PERSON);
        Combatant target = foe(FIEND, Set.of());
        EventLog log = round(caster, target, cast(SpellCatalog.HOLD_PERSON, 2));
        assertThat(target.hasCondition(Condition.PARALYZED)).isFalse();
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(log.of(CombatEvent.SpellCast.class).get(0).targets()).isZero();
        assertThat(caster.slotCount(2)).isEqualTo(2);
    }

    @Test
    void holdPersonDoesNothingToAHumanoidThatCannotBeParalyzed() {
        Combatant target = foe(HUMANOID, Set.of(Condition.PARALYZED));
        round(caster(SpellCatalog.HOLD_PERSON), target, cast(SpellCatalog.HOLD_PERSON, 2));
        assertThat(target.hasCondition(Condition.PARALYZED)).isFalse();
    }

    @Test
    void hypnoticPatternSparesACreatureThatCannotBeCharmed() {
        Combatant open = foe(FIEND, Set.of());
        open.setPosition(OUT_OF_THE_PATTERN);
        round(caster(SpellCatalog.HYPNOTIC_PATTERN), open, cast(SpellCatalog.HYPNOTIC_PATTERN, 3));
        assertThat(open.hasCondition(Condition.INCAPACITATED)).isTrue();

        Combatant unfazed = foe(FIEND, Set.of(Condition.CHARMED));
        unfazed.setPosition(OUT_OF_THE_PATTERN);
        round(caster(SpellCatalog.HYPNOTIC_PATTERN), unfazed, cast(SpellCatalog.HYPNOTIC_PATTERN, 3));
        assertThat(unfazed.hasCondition(Condition.INCAPACITATED)).isFalse();
    }

    // ---- the policy ----------------------------------------------------------------------------

    @Test
    void thePolicyHoldsAHumanoidButDoesNotWasteTheSpellOnAFiend() {
        Combatant caster = caster(SpellCatalog.HOLD_PERSON);
        EventLog held = round(caster, foe(HUMANOID, Set.of()), TacticalPolicy.DEFAULT);
        assertThat(held.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly("Hold Person");

        Combatant other = caster(SpellCatalog.HOLD_PERSON);
        EventLog fought = round(other, foe(FIEND, Set.of()), TacticalPolicy.DEFAULT);
        assertThat(fought.of(CombatEvent.SpellCast.class)).isEmpty();
        assertThat(fought.of(CombatEvent.Attack.class)).anyMatch(a -> a.attacker().equals("caster"));
        assertThat(other.slotCount(2)).isEqualTo(3);
    }

    @Test
    void thePolicyAimsControlAtAnEnemyItCanTakeHoldOf() {
        Combatant caster = caster(SpellCatalog.HOLD_PERSON);
        // The fiend is the bigger threat, but only the humanoid can be held.
        Combatant fiend = foe(FIEND, Set.of());
        Combatant guard = new Combatant(CombatantSpec.builder("guard", "Guard", Side.ENEMY, 1, AbilityScores.of(14, 12, 12, 10, 10, 10), 14, 60)
                .attacks(List.of(DAGGER))
                .extraAttacks(2)
                .saveBonuses(Map.of(Ability.WIS, -50))
                .creatureType(HUMANOID)
                .position(new Cell(4, 4))
                .build());
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(Grid.open(12, 12), List.of(caster, fiend, guard), new LabeledRandom(3))
                .policyFor(c -> c == caster ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE)
                .sink(log)
                .build();
        e.rollInitiative();
        e.runRound();
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(guard.hasCondition(Condition.PARALYZED)).isTrue();
        assertThat(fiend.hasCondition(Condition.PARALYZED)).isFalse();
    }
}
