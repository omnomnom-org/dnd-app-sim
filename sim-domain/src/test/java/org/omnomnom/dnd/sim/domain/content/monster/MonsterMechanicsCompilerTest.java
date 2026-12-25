package org.omnomnom.dnd.sim.domain.content.monster;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.DamageAura;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Parry;
import org.omnomnom.dnd.sim.domain.combat.RepeatSave;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.ConditionalDamage;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.FlatDamage;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.OnHit;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Replacement;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Routine;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Row;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Step;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.DamageRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.DefenseRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.MonsterRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.SpeedRow;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler.Placement;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Tier;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * What {@link MonsterCompiler#compile} makes of a stat block's rows together with the transcription of its prose.
 * ({@code MonsterCompilerTest} covers the structured rows alone.)
 */
class MonsterMechanicsCompilerTest {

    private static final int PIERCING = 8;
    private static final int POISON = 9;
    private static final int SLASHING = 12;

    private static final String BITE = "Bite";
    private static final String CLAW = "Claw";
    private static final String TAIL = "Tail";
    private static final String BREATH = "Fire Breath";

    // A beast with three attacks: Bite 2d10+4 (15), Claw 1d8+4 (8.5), Tail 2d8+4 (13), and a breath weapon.
    private static final List<ActionRow> ACTIONS = List.of(
            new ActionRow(1, "action", BITE, "melee", 7, 10, null, null),
            new ActionRow(2, "action", CLAW, "melee", 7, 5, null, null),
            new ActionRow(3, "action", TAIL, "melee", 7, 15, null, null),
            new ActionRow(4, "action", BREATH, null, null, null, null, null));
    private static final List<DamageRow> DAMAGE = List.of(
            new DamageRow(1, 0, 2, 10, 4, 15, PIERCING),
            new DamageRow(2, 0, 1, 8, 4, 8, SLASHING),
            new DamageRow(3, 0, 2, 8, 4, 13, 2));

    private static MonsterSource beast(MonsterMechanics mechanics) {
        return new MonsterSource(
                new MonsterRow("beast", "Beast", 15, 100, 18, 12, 16, 3, 12, 6, 5, "Beast"),
                ACTIONS, DAMAGE, List.of(), List.of(), List.of(new SpeedRow("walk", 40)), mechanics);
    }

    /** Mechanics with only a Multiattack. */
    private static MonsterMechanics multiattack(List<Routine> routines, List<Replacement> replacements) {
        return new MonsterMechanics(routines, replacements, 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of());
    }

    private static Step attacks(int count, String... names) {
        return new Step(count, List.of(names), List.of());
    }

    private static List<List<String>> names(AttackRoutine routine) {
        return routine.slots().stream().map(s -> s.options().stream().map(AttackProfile::name).toList()).toList();
    }

    // ---- attacks -------------------------------------------------------------------------------

    @Test
    void anAttackThatCanBeMadeEitherWayGetsAProfileForEach() {
        MonsterTemplate t = MonsterCompiler.compile(MonsterCompilerTest.GOBLIN_MINION);
        assertThat(t.attacks()).extracting(AttackProfile::name).containsExactly("Dagger", "Dagger");
        AttackProfile inReach = t.attacks().get(0);
        AttackProfile thrown = t.attacks().get(1);
        assertThat(inReach.kind()).isEqualTo(AttackKind.MELEE);
        assertThat(inReach.reachFt()).isEqualTo(5);
        assertThat(inReach.rangeFt()).isNull();
        assertThat(thrown.kind()).isEqualTo(AttackKind.RANGED);
        assertThat(thrown.rangeFt()).isEqualTo(20);
        assertThat(thrown.rangeLongFt()).isEqualTo(60);
        assertThat(thrown.damage()).isEqualTo(inReach.damage());
        // Without Multiattack its Attack action is one attack, made either way.
        assertThat(t.routines()).hasSize(1);
        assertThat(t.routines().get(0).slots()).hasSize(1);
        assertThat(t.routines().get(0).slots().get(0).options()).containsExactly(inReach, thrown);
    }

    @Test
    void plainNumberDamageTheSeedLeavesOutIsRestored() {
        MonsterSource rat = new MonsterSource(
                new MonsterRow("rat", "Rat", 10, 1, 2, 11, 9, 2, 10, 4, 0, "Beast"),
                List.of(new ActionRow(1, "action", BITE, "melee", 2, 5, null, null)), List.of());
        MonsterTemplate bare = MonsterCompiler.compile(rat);
        assertThat(bare.attacks()).isEmpty();
        assertThat(bare.fidelity().tier()).isEqualTo(Tier.MINIMAL);
        assertThat(bare.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_ACTION, BITE));

        MonsterMechanics flat = new MonsterMechanics(List.of(), List.of(), 0, List.of(),
                Map.of(BITE, new FlatDamage(1, DamageType.PIERCING)), Map.of(), Map.of(), Map.of(), List.of());
        MonsterTemplate t = MonsterCompiler.compile(rat.withMechanics(flat));
        assertThat(t.attacks()).hasSize(1);
        assertThat(t.attacks().get(0).averageDamage()).isEqualTo(1.0);
        assertThat(t.attacks().get(0).damageType()).isEqualTo(DamageType.PIERCING);
        assertThat(t.fidelity().tier()).isEqualTo(Tier.FULL);
    }

    @Test
    void plainNumberDamageAddsToTheDiceOfAMixedAttack() {
        // Spider: "1 Piercing damage plus 2 (1d4) Poison damage"; the seed holds only the poison.
        MonsterSource spider = new MonsterSource(
                new MonsterRow("spider", "Spider", 12, 1, 2, 14, 8, 1, 10, 2, 0, "Beast"),
                List.of(new ActionRow(1, "action", BITE, "melee", 4, 5, null, null)),
                List.of(new DamageRow(1, 0, 1, 4, 0, 2, POISON)));
        MonsterMechanics flat = new MonsterMechanics(List.of(), List.of(), 0, List.of(),
                Map.of(BITE, new FlatDamage(1, DamageType.PIERCING)), Map.of(), Map.of(), Map.of(), List.of());
        AttackProfile bite = MonsterCompiler.compile(spider.withMechanics(flat)).attacks().get(0);
        assertThat(bite.damageType()).isEqualTo(DamageType.POISON);
        assertThat(bite.extraDamage()).hasSize(1);
        assertThat(bite.extraDamage().get(0).type()).isEqualTo(DamageType.PIERCING);
        assertThat(bite.averageDamage()).isEqualTo(2.5 + 1);
    }

    @Test
    void damageDealtOnlyUnderAConditionIsLeftOut() {
        // Goblin Warrior: "5 (1d6 + 2) Slashing damage, plus 2 (1d4) Slashing damage if the attack roll had Advantage."
        MonsterSource goblin = new MonsterSource(
                new MonsterRow("goblin", "Goblin", 15, 10, 8, 15, 10, 10, 8, 8, 0.25, "Fey"),
                List.of(new ActionRow(1, "action", "Scimitar", "melee", 4, 5, null, null)),
                List.of(new DamageRow(1, 0, 1, 6, 2, 5, SLASHING), new DamageRow(1, 1, 1, 4, 0, 2, SLASHING)));
        assertThat(MonsterCompiler.compile(goblin).attacks().get(0).averageDamage()).isEqualTo(3.5 + 2 + 2.5);

        MonsterMechanics conditional = new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(),
                Map.of("Scimitar", List.of(new ConditionalDamage(1, null, false))), Map.of(),
                Map.of("Scimitar", new OnHit(List.of(), List.of("extra-damage"))), List.of());
        MonsterTemplate t = MonsterCompiler.compile(goblin.withMechanics(conditional));
        assertThat(t.attacks().get(0).averageDamage()).isEqualTo(3.5 + 2);
        assertThat(t.attacks().get(0).extraDamage()).isEmpty();
        assertThat(t.attacks().get(0).conditionalDamage()).isEmpty();
        // What the hit does beyond its damage is listed, so the template is not called complete.
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_ON_HIT, "Scimitar"));
        assertThat(t.fidelity().tier()).isEqualTo(Tier.PARTIAL);
    }

    /** A condition the engine knows puts the damage on the profile, beside what every hit deals. */
    @Test
    void damageForAConditionTheEngineKnowsGoesOntoTheProfile() {
        MonsterSource goblin = new MonsterSource(
                new MonsterRow("goblin", "Goblin", 15, 10, 8, 15, 10, 10, 8, 8, 0.25, "Fey"),
                List.of(new ActionRow(1, "action", "Scimitar", "melee", 4, 5, null, null)),
                List.of(new DamageRow(1, 0, 1, 6, 2, 5, SLASHING), new DamageRow(1, 1, 1, 4, 0, 2, SLASHING)));
        MonsterMechanics mechanics = new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(),
                Map.of("Scimitar", List.of(new ConditionalDamage(1, AttackWhen.ADVANTAGE, false))), Map.of(),
                Map.of("Scimitar", new OnHit(List.of(), List.of(), AttackWhen.TARGET_HELD)), List.of());
        MonsterTemplate t = MonsterCompiler.compile(goblin.withMechanics(mechanics));
        AttackProfile scimitar = t.attacks().get(0);
        assertThat(scimitar.averageDamage()).isEqualTo(3.5 + 2);
        assertThat(scimitar.extraDamage()).isEmpty();
        assertThat(scimitar.conditionalDamage()).containsExactly(new AttackProfile.Conditional(
                new ExtraDamage(Dice.of(1, 4, 0), DamageType.SLASHING), AttackWhen.ADVANTAGE, false));
        assertThat(scimitar.advantageWhen()).isEqualTo(AttackWhen.TARGET_HELD);
        assertThat(t.fidelity().tier()).isEqualTo(Tier.FULL);
    }

    // ---- traits and reactions --------------------------------------------------------------------------

    private static MonsterTemplate beastWith(Row row) {
        List<ActionRow> actions = List.of(ACTIONS.get(0), new ActionRow(9, row.section(), row.name(), null, null, null, null, null));
        MonsterMechanics m = new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(), List.of(row));
        return MonsterCompiler.compile(new MonsterSource(
                new MonsterRow("beast", "Beast", 15, 100, 18, 12, 16, 3, 12, 6, 5, "Beast"), actions, List.of(DAMAGE.get(0))).withMechanics(m));
    }

    private static Stream<Arguments> traits() {
        return Stream.of(
                Arguments.of(MonsterMechanics.Trait.Plain.PACK_TACTICS, MonsterTraits.PackTactics.class),
                Arguments.of(MonsterMechanics.Trait.Plain.BLOODIED_FURY, MonsterTraits.Bloodied.class),
                Arguments.of(MonsterMechanics.Trait.Plain.BLOODIED_MELEE_FURY, MonsterTraits.Bloodied.class),
                Arguments.of(MonsterMechanics.Trait.Plain.BLOODIED_FRENZY, MonsterTraits.Bloodied.class),
                Arguments.of(MonsterMechanics.Trait.Plain.BLOOD_FRENZY, MonsterTraits.BloodFrenzy.class),
                Arguments.of(MonsterMechanics.Trait.Plain.MAGIC_RESISTANCE, MonsterTraits.MagicResistance.class),
                Arguments.of(MonsterMechanics.Trait.Plain.GREATER_MAGIC_RESISTANCE, MonsterTraits.GreaterMagicResistance.class),
                Arguments.of(MonsterMechanics.Trait.Plain.BLURRED_FORM, MonsterTraits.BlurredForm.class),
                Arguments.of(MonsterMechanics.Trait.Plain.AGILE, MonsterTraits.Agile.class),
                Arguments.of(MonsterMechanics.Trait.Plain.UNDEAD_FORTITUDE, MonsterTraits.UndeadFortitude.class),
                Arguments.of(new MonsterMechanics.Trait.LegendaryResistance(3), MonsterTraits.LegendaryResistance.class),
                Arguments.of(new MonsterMechanics.Trait.Absorption(DamageType.FIRE), MonsterTraits.Absorption.class),
                Arguments.of(new MonsterMechanics.Trait.Parry(2, null), MonsterTraits.Parries.class),
                Arguments.of(new MonsterMechanics.Trait.Parry(2, BITE), MonsterTraits.Parries.class));
    }

    /** Every trait the transcription can name is played as a feature that each creature has for itself, and is no gap. */
    @ParameterizedTest
    @MethodSource("traits")
    void aRecognizedTraitIsAFeatureOfTheTemplate(MonsterMechanics.Trait trait, Class<? extends Feature> feature) {
        MonsterTemplate t = beastWith(new Row("trait", "Its Trait", "some-kind", trait));
        assertThat(t.features()).hasSize(1);
        assertThat(t.features().get(0).create()).isExactlyInstanceOf(feature).isNotSameAs(t.features().get(0).create());
        assertThat(t.fidelity().gaps()).isEmpty();
    }

    @Test
    void aRowWithoutATraitIsAGap() {
        MonsterTemplate t = beastWith(new Row("trait", "Its Trait", "other"));
        assertThat(t.features()).isEmpty();
        assertThat(t.fidelity().gaps()).containsExactly(new Gap("trait", "Its Trait"));
    }

    /** What burns around it takes the damage of the seed's row. What else the text says is not played, and the row stays a gap. */
    @Test
    void anAuraBurnsWithTheDamageOfTheSeed() {
        ActionRow heat = new ActionRow(9, "trait", "Heat Aura", null, null, null, null, null);
        List<DamageRow> damage = List.of(DAMAGE.get(0), new DamageRow(9, 0, 3, 10, 0, 16, POISON));
        for (List<String> unread : List.of(List.<String>of(), List.of("burning"))) {
            for (List<DamageRow> rows : List.of(damage, List.of(DAMAGE.get(0)))) {
                for (MonsterMechanics.Aura when : MonsterMechanics.Aura.values()) {
                    MonsterMechanics m = new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                            List.of(new Row("trait", "Heat Aura", "damage-aura", new MonsterMechanics.Trait.DamageAura(15, when, unread))));
                    MonsterTemplate t = MonsterCompiler.compile(new MonsterSource(new MonsterRow("beast", "Beast", 15, 100, 18, 12, 16, 3, 12, 6, 5, "Beast"),
                            List.of(ACTIONS.get(0), heat), rows).withMechanics(m));
                    boolean played = rows.size() == 2;
                    DamageAura burns = new DamageAura("Heat Aura", 15, Dice.of(3, 10), DamageType.POISON);
                    assertThat(t.features()).extracting(f -> (Object) f.create())
                            .isEqualTo(played ? List.of(new MonsterTraits.Burns(burns, when == MonsterMechanics.Aura.UNLESS_INCAPACITATED)) : List.of());
                    assertThat(t.fidelity().gaps()).isEqualTo(played && unread.isEmpty() ? List.of() : List.of(new Gap("trait", "Heat Aura")));
                }
            }
        }
    }

    /** The counterattack is one of the monster's own melee attacks, or the reaction is not played at all. */
    @Test
    void aRiposteWithAnAttackTheMonsterCannotMakeAtWillIsAGap() {
        MonsterTemplate answers = beastWith(new Row("reaction", "Riposte", "parry", new MonsterMechanics.Trait.Parry(3, BITE)));
        assertThat(answers.features().get(0).create().parry()).contains(new Parry("Riposte", 3, answers.attacks().get(0)));
        MonsterTemplate cannot = beastWith(new Row("reaction", "Riposte", "parry", new MonsterMechanics.Trait.Parry(3, "Rapier")));
        assertThat(cannot.features()).isEmpty();
        assertThat(cannot.fidelity().gaps()).containsExactly(new Gap("reaction", "Riposte"));
    }

    /** What was read of a hit goes onto every way the attack can be made; a grip reaches as far as each of them does. */
    @Test
    void whatAHitDoesGoesOntoItsProfilesAndOnlyWhatWasNotReadIsAGap() {
        MonsterSource thrower = new MonsterSource(
                new MonsterRow("thrower", "Thrower", 15, 10, 8, 15, 10, 10, 8, 8, 0.25, "Fey"),
                List.of(new ActionRow(1, "action", "Chain", "melee_or_ranged", 4, 10, 30, 60)),
                List.of(new DamageRow(1, 0, 1, 6, 2, 5, SLASHING)));
        Rider.Save save = new Rider.Save(Ability.CON, 12);
        MonsterMechanics.Effect held = new MonsterMechanics.Effect(Set.of(Condition.GRAPPLED), Rider.Until.OPEN, null, false,
                new MonsterMechanics.Grip(14, 2, false, null), Limits.NONE, false);
        MonsterMechanics.Effect sickened = new MonsterMechanics.Effect(Set.of(Condition.POISONED), Rider.Until.MINUTE, save, true, null, Limits.NONE, false);
        for (List<String> unread : List.of(List.<String>of(), List.of("forced-movement"))) {
            MonsterMechanics m = new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(),
                    Map.of("Chain", new OnHit(List.of(held, sickened), unread)), List.of());
            MonsterTemplate t = MonsterCompiler.compile(thrower.withMechanics(m));
            assertThat(t.attacks()).hasSize(2);
            Rider poison = new Rider(Set.of(Condition.POISONED), Rider.Until.MINUTE, new RepeatSave(Ability.CON, 12, true), Limits.NONE, save, false);
            assertThat(t.attacks().get(0).onHit()).containsExactly(gripReaching(10), poison);
            assertThat(t.attacks().get(1).onHit()).containsExactly(gripReaching(60), poison);
            assertThat(t.fidelity().gaps()).hasSize(unread.size());
        }
    }

    /** The cockatrice, and a breath: a second stage follows on the save that the first one was failed at, whoever asked for it. */
    @Test
    void aSecondStageFollowsOnTheSaveOfTheFirst() {
        MonsterMechanics.Effect stone = new MonsterMechanics.Effect(Set.of(Condition.PETRIFIED), Rider.Until.OPEN, null, false, null, Limits.NONE, false);
        Rider.Save save = new Rider.Save(Ability.CON, 11);
        MonsterMechanics.Effect stiff = new MonsterMechanics.Effect(Set.of(Condition.RESTRAINED), Rider.Until.OPEN, save, false, null, Limits.NONE, false).followedBy(stone);
        Rider printed = new Rider(Set.of(Condition.RESTRAINED), Rider.Until.OPEN, new RepeatSave(Ability.CON, 11, true), Limits.NONE, save, false)
                .followedBy(Rider.of(Condition.PETRIFIED, Rider.Until.OPEN));
        assertThat(MonsterRiders.of(List.of(stiff), 5)).containsExactly(printed);
        MonsterMechanics.Effect breath = new MonsterMechanics.Effect(Set.of(Condition.RESTRAINED), Rider.Until.OPEN, null, false, null, Limits.NONE, false).followedBy(stone);
        assertThat(MonsterRiders.ofFailedSave(List.of(breath), 30, save)).containsExactly(printed.after(null));
    }

    private static Rider gripReaching(int feet) {
        return new Rider(Set.of(Condition.GRAPPLED), Rider.Until.OPEN, null, Limits.NONE.withHold(new Limits.Hold(14, false, feet, 2, null)), null, false);
    }

    /** The rakshasa is Vulnerable to the weapons of the blessed, not to every point of a spear. */
    @Test
    void aDefenceThatHoldsOnlySometimesIsAGapAndIsNotApplied() {
        String note = "piercing damage from weapons wielded by creatures under the effect of a bless spell";
        MonsterSource plain = beast(MonsterMechanics.NONE);
        MonsterSource noted = new MonsterSource(plain.monster(), plain.actions(), plain.damage(), plain.saves(),
                List.of(new DefenseRow("vulnerability", PIERCING, null, note), new DefenseRow("immunity", null, 11, null)), plain.speeds(), MonsterMechanics.NONE);
        MonsterTemplate t = MonsterCompiler.compile(noted);
        assertThat(t.damageResponses()).isEmpty();
        assertThat(t.conditionImmunities()).hasSize(1);
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_TRAIT, note));
    }

    @Test
    void anAttackThatIsNotAtWillIsAGapNotAnAttack() {
        MonsterMechanics recharge = new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(), Map.of(),
                Map.of(TAIL, "Recharge 5-6"), Map.of(), List.of());
        MonsterTemplate t = MonsterCompiler.compile(beast(recharge));
        assertThat(t.attacks()).extracting(AttackProfile::name).containsExactly(BITE, CLAW);
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_ACTION, TAIL));
        assertThat(t.fidelity().tier()).isEqualTo(Tier.MINIMAL);
    }

    // ---- Multiattack ---------------------------------------------------------------------------

    @Test
    void aMultiattackBecomesARoutineWithASlotForEachAttack() {
        MonsterMechanics m = multiattack(List.of(new Routine(List.of(attacks(1, BITE), attacks(2, CLAW)), null)), List.of());
        MonsterTemplate t = MonsterCompiler.compile(beast(m));
        assertThat(t.routines()).hasSize(2);
        assertThat(names(t.routines().get(0))).containsExactly(List.of(BITE), List.of(CLAW), List.of(CLAW));
        // The Tail is in no Multiattack, so it stays available as a single attack.
        assertThat(names(t.routines().get(1))).containsExactly(List.of(TAIL));
        assertThat(t.attacksPerTurn()).isEqualTo(3);
        Combatant spawned = MonsterCompiler.spawn(t, new Placement("b", Side.ENEMY, new Cell(0, 0)));
        assertThat(spawned.extraAttacks()).isEqualTo(2);
        assertThat(spawned.spec().routines()).isEqualTo(t.routines());
    }

    @Test
    void aMonsterOnTheBoardIsDeadAtZeroHitPoints() {
        MonsterTemplate t = MonsterCompiler.compile(beast(multiattack(List.of(), List.of())));
        Combatant spawned = MonsterCompiler.spawn(t, new Placement("b", Side.ENEMY, new Cell(0, 0)));
        spawned.takeDamage(t.maxHp());
        assertThat(spawned.dead()).isTrue();
    }

    @Test
    void aMultiattackWithAlternativesBecomesOneRoutineEach() {
        MonsterMechanics m = multiattack(
                List.of(new Routine(List.of(attacks(2, BITE)), null), new Routine(List.of(attacks(3, CLAW, TAIL)), null)), List.of());
        MonsterTemplate t = MonsterCompiler.compile(beast(m));
        assertThat(t.routines()).hasSize(2);
        assertThat(names(t.routines().get(0))).containsExactly(List.of(BITE), List.of(BITE));
        assertThat(names(t.routines().get(1))).containsExactly(List.of(CLAW, TAIL), List.of(CLAW, TAIL), List.of(CLAW, TAIL));
    }

    @Test
    void aSwapWidensTheWeakestAttacksOfTheRoutine() {
        // "one Bite and two Claws; it can replace one attack with a Tail": the monster gives up a Claw, not its Bite.
        MonsterMechanics one = multiattack(List.of(new Routine(List.of(attacks(1, BITE), attacks(2, CLAW)), null)),
                List.of(new Replacement(1, null, List.of(TAIL), List.of())));
        assertThat(names(MonsterCompiler.compile(beast(one)).routines().get(0)))
                .containsExactly(List.of(BITE), List.of(CLAW), List.of(CLAW, TAIL));

        MonsterMechanics any = multiattack(List.of(new Routine(List.of(attacks(1, BITE), attacks(2, CLAW)), null)),
                List.of(new Replacement(0, null, List.of(TAIL), List.of())));
        assertThat(names(MonsterCompiler.compile(beast(any)).routines().get(0)))
                .containsExactly(List.of(BITE, TAIL), List.of(CLAW, TAIL), List.of(CLAW, TAIL));

        MonsterMechanics named = multiattack(List.of(new Routine(List.of(attacks(1, BITE), attacks(2, CLAW)), null)),
                List.of(new Replacement(1, BITE, List.of(TAIL), List.of())));
        assertThat(names(MonsterCompiler.compile(beast(named)).routines().get(0)))
                .containsExactly(List.of(BITE, TAIL), List.of(CLAW), List.of(CLAW));
    }

    @Test
    void partsOfAMultiattackThatAreNotAttacksAreGaps() {
        MonsterMechanics m = new MonsterMechanics(
                List.of(new Routine(List.of(attacks(2, CLAW), new Step(1, List.of(), List.of(BREATH, "Roar"))), null)),
                List.of(new Replacement(1, null, List.of(), List.of("Spellcasting"))),
                0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                List.of(new Row(MonsterFidelity.SECTION_ACTION, BREATH, "save")));
        MonsterTemplate t = MonsterCompiler.compile(beast(m));
        assertThat(names(t.routines().get(0))).containsExactly(List.of(CLAW), List.of(CLAW));
        // The breath weapon is listed once, as the action it is; the others as parts of the Multiattack.
        assertThat(t.fidelity().gaps()).containsExactly(
                new Gap(MonsterFidelity.SECTION_MULTIATTACK, "Roar"),
                new Gap(MonsterFidelity.SECTION_MULTIATTACK, "Spellcasting"),
                new Gap(MonsterFidelity.SECTION_ACTION, BREATH));
        assertThat(t.fidelity().tier()).isEqualTo(Tier.MINIMAL);
    }

    @Test
    void anAlternativeThatNeedsAConditionIsAGap() {
        MonsterMechanics m = multiattack(List.of(
                new Routine(List.of(attacks(2, CLAW)), null),
                new Routine(List.of(attacks(3, CLAW)), "if it used Hasten this turn")), List.of());
        MonsterTemplate t = MonsterCompiler.compile(beast(m));
        assertThat(names(t.routines().get(0))).containsExactly(List.of(CLAW), List.of(CLAW));
        assertThat(t.attacksPerTurn()).isEqualTo(2);
        assertThat(t.fidelity().gaps()).contains(new Gap(MonsterFidelity.SECTION_MULTIATTACK, "if it used Hasten this turn"));
    }

    @Test
    void aMultiattackNamingAnAttackTheMonsterLacksIsAGap() {
        MonsterMechanics m = multiattack(List.of(new Routine(List.of(attacks(1, BITE), attacks(1, "Gore")), null)), List.of());
        MonsterTemplate t = MonsterCompiler.compile(beast(m));
        assertThat(names(t.routines().get(0))).containsExactly(List.of(BITE));
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_MULTIATTACK, "Gore"));
    }

    // ---- legendary actions ---------------------------------------------------------------------

    @Test
    void legendaryAttacksBecomeOptionsAndTheRestGaps() {
        MonsterMechanics m = new MonsterMechanics(List.of(), List.of(), 3,
                List.of(new MonsterMechanics.LegendaryOption("Pounce", List.of(BITE), true, 0, true, null, false),
                        new MonsterMechanics.LegendaryOption("Blink", List.of(CLAW), false, 30, false, null, false),
                        new MonsterMechanics.LegendaryOption("Frightful Presence", List.of(), false, 0, false, null, false)),
                Map.of(), Map.of(), Map.of(), Map.of(), List.of());
        MonsterTemplate t = MonsterCompiler.compile(beast(m));
        assertThat(t.legendaryActions()).isEqualTo(3);
        AttackProfile bite = t.attacks().get(0);
        AttackProfile claw = t.attacks().get(1);
        assertThat(t.legendaryOptions()).containsExactly(
                new LegendaryOption("Pounce", List.of(bite), 20, true), // half of 40 ft
                new LegendaryOption("Blink", List.of(claw), 30, false));
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Frightful Presence"));
        Combatant spawned = MonsterCompiler.spawn(t, new Placement("b", Side.ENEMY, new Cell(0, 0)));
        assertThat(spawned.legendaryRemaining()).isEqualTo(3);
        assertThat(spawned.spec().legendaryOptions()).isEqualTo(t.legendaryOptions());
    }

    @Test
    void halfSpeedIsRoundedDownToAWholeCell() {
        MonsterMechanics m = new MonsterMechanics(List.of(), List.of(), 3,
                List.of(new MonsterMechanics.LegendaryOption("Pounce", List.of(BITE), true, 0, true, null, false)),
                Map.of(), Map.of(), Map.of(), Map.of(), List.of());
        MonsterSource slow = new MonsterSource(beast(m).monster(), ACTIONS, DAMAGE, List.of(), List.of(),
                List.of(new SpeedRow("walk", 30)), m);
        assertThat(MonsterCompiler.compile(slow).legendaryOptions().get(0).moveFt()).isEqualTo(15);
        MonsterSource slower = new MonsterSource(beast(m).monster(), ACTIONS, DAMAGE, List.of(), List.of(),
                List.of(new SpeedRow("walk", 25)), m);
        assertThat(MonsterCompiler.compile(slower).legendaryOptions().get(0).moveFt()).isEqualTo(10);
    }

    @Test
    void aMonsterWhoseLegendaryActionsAreNotAttacksTakesNone() {
        MonsterMechanics m = new MonsterMechanics(List.of(), List.of(), 3,
                List.of(new MonsterMechanics.LegendaryOption("Frightful Presence", List.of(), false, 0, false, null, false)),
                Map.of(), Map.of(), Map.of(), Map.of(), List.of());
        MonsterTemplate t = MonsterCompiler.compile(beast(m));
        assertThat(t.legendaryActions()).isZero();
        assertThat(t.legendaryOptions()).isEmpty();
    }

    // ---- type, immunities, fidelity ------------------------------------------------------------

    @Test
    void readsTheCreatureTypeAndConditionImmunities() {
        MonsterSource src = new MonsterSource(
                beast(MonsterMechanics.NONE).monster(), ACTIONS, DAMAGE, List.of(),
                List.of(new DefenseRow("immunity", POISON, null), new DefenseRow("immunity", null, 11),
                        new DefenseRow("immunity", null, 9), new DefenseRow("resistance", null, 2)),
                List.of(), MonsterMechanics.NONE);
        MonsterTemplate t = MonsterCompiler.compile(src);
        assertThat(t.creatureType()).isEqualTo("beast");
        assertThat(t.conditionImmunities()).containsExactlyInAnyOrder(Condition.POISONED, Condition.PARALYZED);
        Combatant spawned = MonsterCompiler.spawn(t, new Placement("b", Side.ENEMY, new Cell(0, 0)));
        assertThat(spawned.creatureType()).isEqualTo("beast");
        assertThat(spawned.isImmuneTo(Condition.PARALYZED)).isTrue();
        assertThat(spawned.isImmuneTo(Condition.STUNNED)).isFalse();
    }

    @Test
    void rowsWithNoBearingOnAFightAreNotGaps() {
        MonsterMechanics m = new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(), Map.of(),
                List.of(new Row(MonsterFidelity.SECTION_TRAIT, "Amphibious", MonsterMechanics.NON_COMBAT),
                        new Row(MonsterFidelity.SECTION_TRAIT, "Pack Tactics", "other"),
                        new Row(MonsterFidelity.SECTION_REACTION, "Parry", "other")));
        MonsterTemplate t = MonsterCompiler.compile(beast(m));
        assertThat(t.fidelity().gaps()).containsExactly(
                new Gap(MonsterFidelity.SECTION_TRAIT, "Pack Tactics"), new Gap(MonsterFidelity.SECTION_REACTION, "Parry"));
        assertThat(t.fidelity().tier()).isEqualTo(Tier.PARTIAL);
    }

    @Test
    void gradesByWhatIsMissing() {
        Gap trait = new Gap(MonsterFidelity.SECTION_TRAIT, "Pack Tactics");
        Gap action = new Gap(MonsterFidelity.SECTION_ACTION, BREATH);
        Gap part = new Gap(MonsterFidelity.SECTION_MULTIATTACK, "Roar");
        assertThat(MonsterFidelity.of(List.of(), true).tier()).isEqualTo(Tier.FULL);
        assertThat(MonsterFidelity.of(List.of(trait), true).tier()).isEqualTo(Tier.PARTIAL);
        assertThat(MonsterFidelity.of(List.of(trait, action), true).tier()).isEqualTo(Tier.MINIMAL);
        assertThat(MonsterFidelity.of(List.of(part), true).tier()).isEqualTo(Tier.MINIMAL);
        assertThat(MonsterFidelity.of(List.of(), false).tier()).isEqualTo(Tier.MINIMAL);
        assertThat(Tier.PARTIAL.code()).isEqualTo("partial");
    }
}
