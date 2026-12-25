package org.omnomnom.dnd.sim.domain.content.monster;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.RepeatSave;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Effect;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Grip;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.OnHit;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Replacement;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Routine;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Row;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Shape;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Step;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.DamageRow;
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
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * What {@link MonsterCompiler#compile} makes of the actions that force a saving throw for damage: which of them the
 * engine plays, with what numbers, and what the template's fidelity says about them and about the rest.
 */
class MonsterSaveActionsTest {

    // The seed's ids.
    private static final int DEX = 2;
    private static final int CON = 3;
    private static final int WIS = 5;
    private static final int BLUDGEONING = 2;
    private static final int COLD = 3;
    private static final int FIRE = 4;
    private static final int PIERCING = 8;
    private static final int PSYCHIC = 10;

    private static final String ACTION = "action";
    private static final String BONUS_ACTION = "bonus_action";
    private static final String LEGENDARY_ACTION = "legendary_action";

    private static final String BITE = "Bite";
    private static final String BREATH = "Fire Breath";
    private static final String BURST = "Burst";

    private static final int BITE_ID = 1;
    private static final int BREATH_ID = 2;
    private static final int BURST_ID = 3;

    private static final ActionRow BITE_ROW = new ActionRow(BITE_ID, ACTION, BITE, "melee", 7, 10, null, null);
    private static final DamageRow BITE_DAMAGE = new DamageRow(BITE_ID, 0, 2, 10, 4, 15, PIERCING);
    /** "Fire Breath (Recharge 5-6). Dexterity Saving Throw: DC 17 ... 56 (16d6) Fire damage." */
    private static final ActionRow BREATH_ROW = saveRow(BREATH_ID, ACTION, BREATH, DEX, 17, 5, null);
    private static final DamageRow BREATH_DAMAGE = new DamageRow(BREATH_ID, 0, 16, 6, 0, 56, FIRE);

    private static ActionRow saveRow(int id, String section, String name, Integer abilityId, Integer dc, Integer rechargeMin, Integer usesPerDay) {
        return new ActionRow(id, section, name, null, null, null, null, null, abilityId, dc, rechargeMin, usesPerDay);
    }

    /** The transcription of one save action, a 30 ft cone that a success halves unless a test says otherwise. */
    private static final class Prose {
        private String section = MonsterFidelity.SECTION_ACTION;
        private String name = BREATH;
        private Shape shape = Shape.CONE;
        private int sizeFt = 30;
        private int widthFt;
        private int rangeFt;
        private boolean halfOnSuccess = true;
        private List<Integer> conditionalDamage = List.of();
        private boolean oncePerRound;
        private boolean immuneOnSuccess;
        private List<Effect> onFail = List.of();
        private List<String> unread = List.of();
        private String unsupported;
        private boolean onDeath;
        private MonsterMechanics.Aura aura;

        Prose row(String section, String name) {
            this.section = section;
            this.name = name;
            return this;
        }

        Prose area(Shape shape, int sizeFt, int widthFt, int rangeFt) {
            this.shape = shape;
            this.sizeFt = sizeFt;
            this.widthFt = widthFt;
            this.rangeFt = rangeFt;
            return this;
        }

        Prose noneOnSuccess() {
            this.halfOnSuccess = false;
            return this;
        }

        Prose conditionalDamage(Integer... positions) {
            this.conditionalDamage = List.of(positions);
            return this;
        }

        Prose oncePerRound() {
            this.oncePerRound = true;
            return this;
        }

        Prose immuneOnSuccess() {
            this.immuneOnSuccess = true;
            return this;
        }

        Prose unread(String... labels) {
            this.unread = List.of(labels);
            return this;
        }

        Prose onFail(Effect... effects) {
            this.onFail = List.of(effects);
            return this;
        }

        Prose unsupported(String reason) {
            this.unsupported = reason;
            return this;
        }

        Prose aura(MonsterMechanics.Aura when) {
            this.aura = when;
            return this;
        }

        Prose onDeath() {
            this.onDeath = true;
            return this;
        }

        MonsterMechanics.SaveAction build() {
            return new MonsterMechanics.SaveAction(section, name, shape, sizeFt, widthFt, rangeFt, halfOnSuccess,
                    conditionalDamage, oncePerRound, immuneOnSuccess, onFail, unread, unsupported, onDeath, null, aura);
        }
    }

    private static Prose prose() {
        return new Prose();
    }

    /** Mechanics with these save actions, and a row of kind "save" for each as the mechanics file has them. */
    private static MonsterMechanics mechanics(Prose... saves) {
        return mechanics(List.of(), List.of(), 0, List.of(), saves);
    }

    private static MonsterMechanics mechanics(
            List<Routine> routines, List<Replacement> replacements, int legendaryUses,
            List<MonsterMechanics.LegendaryOption> legendaryOptions, Prose... saves) {
        List<MonsterMechanics.SaveAction> transcribed = new ArrayList<>();
        List<Row> rows = new ArrayList<>();
        for (Prose prose : saves) {
            MonsterMechanics.SaveAction save = prose.build();
            transcribed.add(save);
            if (!save.section().equals(MonsterFidelity.SECTION_LEGENDARY_ACTION)) {
                rows.add(new Row(save.section(), save.name(), "save"));
            }
        }
        return new MonsterMechanics(routines, replacements, legendaryUses, legendaryOptions, Map.of(), Map.of(), Map.of(),
                Map.of(), null, rows, transcribed, null);
    }

    private static MonsterSource monster(List<ActionRow> actions, List<DamageRow> damage, MonsterMechanics mechanics) {
        return new MonsterSource(
                new MonsterRow("drake", "Drake", 17, 150, 20, 10, 18, 10, 12, 14, 8, "Dragon"),
                actions, damage, List.of(), List.of(), List.of(new SpeedRow("walk", 40)), mechanics);
    }

    /** A drake with a Bite and the breath weapon as the seed row and the prose given describe it. */
    private static MonsterSource drake(ActionRow breath, List<DamageRow> breathDamage, Prose prose) {
        List<DamageRow> damage = new ArrayList<>(List.of(BITE_DAMAGE));
        damage.addAll(breathDamage);
        return monster(List.of(BITE_ROW, breath), damage, mechanics(prose));
    }

    private static MonsterTemplate compile(ActionRow breath, Prose prose) {
        return MonsterCompiler.compile(drake(breath, List.of(BREATH_DAMAGE), prose));
    }

    private static final Gap BREATH_GAP = new Gap(MonsterFidelity.SECTION_ACTION, BREATH);

    private static void assertNotPlayed(MonsterTemplate t) {
        assertThat(t.saveActions()).isEmpty();
        assertThat(t.legendaryOptions()).isEmpty();
        assertThat(t.fidelity().gaps()).containsExactly(BREATH_GAP);
        assertThat(t.fidelity().tier()).isEqualTo(Tier.MINIMAL);
    }

    // ---- a played action and its numbers --------------------------------------------------------

    @Test
    void aBreathWeaponBecomesASaveActionWithTheSeedsNumbersAndTheProsesShape() {
        MonsterTemplate t = compile(BREATH_ROW, prose());
        assertThat(t.saveActions()).containsExactly(new SaveAction(
                BREATH, Cost.ACTION, new Area.Cone(30), Ability.DEX, 17, Dice.of(16, 6, 0), DamageType.FIRE, List.of(),
                true, false, new Usage.Recharge(5), List.of(), null, null));
        // The action is played, so it is no longer missing, and nothing else of this stat block is.
        assertThat(t.fidelity().gaps()).isEmpty();
        assertThat(t.fidelity().tier()).isEqualTo(Tier.FULL);
        assertThat(t.attacks()).extracting(AttackProfile::name).containsExactly(BITE);
        assertThat(t.legendaryOptions()).isEmpty();
        assertThat(t.legendaryActions()).isZero();
    }

    @Test
    void aSpawnedMonsterCarriesItsSaveActions() {
        MonsterTemplate t = compile(BREATH_ROW, prose());
        Combatant spawned = MonsterCompiler.spawn(t, new Placement("d", Side.ENEMY, new Cell(0, 0)));
        assertThat(spawned.spec().saveActions()).isEqualTo(t.saveActions()).hasSize(1);
    }

    @Test
    void theAbilityAndTheDcAreTheSeedRows() {
        SaveAction gaze = compile(saveRow(BREATH_ID, ACTION, BREATH, WIS, 13, null, null), prose()).saveActions().get(0);
        assertThat(gaze.save()).isEqualTo(Ability.WIS);
        assertThat(gaze.dc()).isEqualTo(13);
        SaveAction spray = compile(saveRow(BREATH_ID, ACTION, BREATH, CON, 21, null, null), prose()).saveActions().get(0);
        assertThat(spray.save()).isEqualTo(Ability.CON);
        assertThat(spray.dc()).isEqualTo(21);
    }

    @Test
    void theUsageIsTheSeedRowsRechargeOrUsesADayOrAtWill() {
        assertThat(compile(saveRow(BREATH_ID, ACTION, BREATH, DEX, 17, 6, null), prose()).saveActions().get(0).usage())
                .isEqualTo(new Usage.Recharge(6));
        assertThat(compile(saveRow(BREATH_ID, ACTION, BREATH, DEX, 17, null, 3), prose()).saveActions().get(0).usage())
                .isEqualTo(new Usage.PerDay(3));
        assertThat(compile(saveRow(BREATH_ID, ACTION, BREATH, DEX, 17, null, null), prose()).saveActions().get(0).usage())
                .isEqualTo(new Usage.AtWill());
    }

    @Test
    void whatASuccessDoesIsTheProses() {
        SaveAction half = compile(BREATH_ROW, prose()).saveActions().get(0);
        assertThat(half.halfOnSuccess()).isTrue();
        assertThat(half.immuneOnSuccess()).isFalse();
        SaveAction none = compile(BREATH_ROW, prose().noneOnSuccess().immuneOnSuccess()).saveActions().get(0);
        assertThat(none.halfOnSuccess()).isFalse();
        assertThat(none.immuneOnSuccess()).isTrue();
    }

    @Test
    void theAreaIsBuiltFromTheShapeAndItsSizes() {
        assertThat(compile(BREATH_ROW, prose().area(Shape.CONE, 60, 0, 0)).saveActions().get(0).area())
                .isEqualTo(new Area.Cone(60));
        assertThat(compile(BREATH_ROW, prose().area(Shape.LINE, 90, 10, 0)).saveActions().get(0).area())
                .isEqualTo(new Area.Line(90, 10));
        assertThat(compile(BREATH_ROW, prose().area(Shape.EMANATION, 20, 0, 0)).saveActions().get(0).area())
                .isEqualTo(new Area.Emanation(20));
        assertThat(compile(BREATH_ROW, prose().area(Shape.SPHERE, 20, 0, 120)).saveActions().get(0).area())
                .isEqualTo(new Area.Sphere(20, 120));
        assertThat(compile(BREATH_ROW, prose().area(Shape.SINGLE, 0, 0, 60)).saveActions().get(0).area())
                .isEqualTo(new Area.Single(60));
    }

    // ---- damage ---------------------------------------------------------------------------------

    /** Three damage rows of the breath, given out of order: 2d6+4 Bludgeoning, 3d8 Fire, then 9 Cold as a plain number. */
    private static final List<DamageRow> THREE_ROWS = List.of(
            new DamageRow(BREATH_ID, 2, null, null, null, 9, COLD),
            new DamageRow(BREATH_ID, 0, 2, 6, 4, 11, BLUDGEONING),
            new DamageRow(BREATH_ID, 1, 3, 8, 0, 13, FIRE));

    @Test
    void theDamageIsEverySeedRowOfTheActionInOrder() {
        SaveAction a = MonsterCompiler.compile(drake(BREATH_ROW, THREE_ROWS, prose())).saveActions().get(0);
        assertThat(a.damage()).isEqualTo(Dice.of(2, 6, 4));
        assertThat(a.damageType()).isEqualTo(DamageType.BLUDGEONING);
        assertThat(a.extraDamage()).containsExactly(
                new ExtraDamage(Dice.of(3, 8, 0), DamageType.FIRE), new ExtraDamage(Dice.of(0, 1, 9), DamageType.COLD));
        // The Bite's damage row is not the breath's.
        Combatant anybody = MonsterCompiler.spawn(compile(BREATH_ROW, prose()), new Placement("d", Side.ENEMY, new Cell(0, 0)));
        assertThat(a.averageDamageTo(anybody)).isEqualTo(11.0 + 13.5 + 9.0);
    }

    @Test
    void damageAFailedSaveDoesNotAlwaysDealIsLeftOut() {
        SaveAction middleOut = MonsterCompiler.compile(drake(BREATH_ROW, THREE_ROWS, prose().conditionalDamage(1))).saveActions().get(0);
        assertThat(middleOut.damage()).isEqualTo(Dice.of(2, 6, 4));
        assertThat(middleOut.damageType()).isEqualTo(DamageType.BLUDGEONING);
        assertThat(middleOut.extraDamage()).containsExactly(new ExtraDamage(Dice.of(0, 1, 9), DamageType.COLD));

        // Without its first row, the first row that is left is the main damage.
        SaveAction firstOut = MonsterCompiler.compile(drake(BREATH_ROW, THREE_ROWS, prose().conditionalDamage(0))).saveActions().get(0);
        assertThat(firstOut.damage()).isEqualTo(Dice.of(3, 8, 0));
        assertThat(firstOut.damageType()).isEqualTo(DamageType.FIRE);
        assertThat(firstOut.extraDamage()).containsExactly(new ExtraDamage(Dice.of(0, 1, 9), DamageType.COLD));

        SaveAction onlyLast = MonsterCompiler.compile(drake(BREATH_ROW, THREE_ROWS, prose().conditionalDamage(0, 1))).saveActions().get(0);
        assertThat(onlyLast.damage()).isEqualTo(Dice.of(0, 1, 9));
        assertThat(onlyLast.damageType()).isEqualTo(DamageType.COLD);
        assertThat(onlyLast.extraDamage()).isEmpty();
    }

    @Test
    void anActionWithNoDamageLeftIsNotPlayed() {
        assertNotPlayed(MonsterCompiler.compile(drake(BREATH_ROW, THREE_ROWS, prose().conditionalDamage(0, 1, 2))));
        assertNotPlayed(MonsterCompiler.compile(drake(BREATH_ROW, List.of(), prose())));
    }

    // ---- what a failed save does beyond damage -------------------------------------------------------

    private static Effect effect(Condition condition, Rider.Until until, boolean repeats, Grip grip) {
        return new Effect(Set.of(condition), until, null, repeats, grip, Limits.NONE, false);
    }

    @Test
    void whatWasReadOfAFailedSaveIsPlayedAndIsNoGap() {
        MonsterTemplate t = compile(BREATH_ROW, prose().onFail(
                effect(Condition.FRIGHTENED, Rider.Until.MINUTE, true, null), effect(Condition.GRAPPLED, Rider.Until.OPEN, false, new Grip(16, 2, true, BITE))));
        // The save repeated is the action's own, and the grip reaches as far as the action does.
        assertThat(t.saveActions()).singleElement().satisfies(a -> assertThat(a.onFail()).containsExactly(
                new Rider(Set.of(Condition.FRIGHTENED), Rider.Until.MINUTE, new RepeatSave(Ability.DEX, 17, true), Limits.NONE, null, false),
                new Rider(Set.of(Condition.GRAPPLED), Rider.Until.OPEN, null, Limits.NONE.withHold(new Limits.Hold(16, true, 30, 2, BITE)), null, false)));
        assertThat(t.fidelity().gaps()).isEmpty();
        assertThat(t.fidelity().tier()).isEqualTo(Tier.FULL);
    }

    @Test
    void whatWasNotReadIsAGapThoughTheRestIsPlayed() {
        MonsterTemplate t = compile(BREATH_ROW, prose().onFail(effect(Condition.PRONE, Rider.Until.OPEN, false, null)).unread("forced-movement"));
        assertThat(t.saveActions().get(0).onFail()).hasSize(1);
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_ON_FAIL, BREATH));
    }

    @Test
    void anActionWithoutDamageIsPlayedForWhatElseItDoes() {
        MonsterTemplate t = MonsterCompiler.compile(drake(
                BREATH_ROW, List.of(), prose().noneOnSuccess().onFail(effect(Condition.FRIGHTENED, Rider.Until.START_OF_SOURCE_TURN, false, null))));
        SaveAction roar = t.saveActions().get(0);
        assertThat(roar.dealsDamage()).isFalse();
        assertThat(roar.damageType()).isNull();
        assertThat(roar.extraDamage()).isEmpty();
        assertThat(roar.onFail()).containsExactly(Rider.of(Condition.FRIGHTENED, Rider.Until.START_OF_SOURCE_TURN));
        assertThat(t.fidelity().tier()).isEqualTo(Tier.FULL);
    }

    // ---- what is not played stays the gap it was --------------------------------------------------

    @Test
    void anActionTheTranscriptionCannotPlayIsNotPlayed() {
        assertNotPlayed(compile(BREATH_ROW, prose().unsupported("grappled")));
        assertNotPlayed(compile(BREATH_ROW, prose().unsupported("no-damage")));
    }

    /** "The mephit explodes when it dies." No action of its turn: a feature that goes off then. */
    @Test
    void whatHappensWhenTheMonsterDiesIsAFeatureAndNoActionOfItsTurn() {
        String trait = MonsterFidelity.SECTION_TRAIT;
        ActionRow row = saveRow(BREATH_ID, trait, BREATH, DEX, 17, null, null);
        MonsterTemplate t = compile(row, prose().row(trait, BREATH).area(Shape.EMANATION, 5, 0, 0).onDeath());
        assertThat(t.saveActions()).isEmpty();
        assertThat(t.features()).hasSize(1);
        assertThat(t.features().get(0).create().onDeath()).hasValueSatisfying(burst -> {
            assertThat(burst.cost()).isEqualTo(SaveAction.Cost.NOTHING);
            assertThat(burst.dc()).isEqualTo(17);
        });
        assertThat(t.fidelity().gaps()).isEmpty();
        // Part of what it does was not read: played, and listed beside the damage.
        MonsterTemplate more = compile(row, prose().row(trait, BREATH).area(Shape.EMANATION, 5, 0, 0).onDeath().unread("other"));
        assertThat(more.features()).hasSize(1);
        assertThat(more.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_ON_FAIL, BREATH));
    }

    /** "Any creature that starts its turn in a 5-foot Emanation originating from the ghast": a feature too, and not one of its death. */
    @Test
    void whatATurnStartsInIsAFeatureAndNoActionOfItsTurn() {
        String trait = MonsterFidelity.SECTION_TRAIT;
        ActionRow row = saveRow(BREATH_ID, trait, BREATH, DEX, 17, null, null);
        for (MonsterMechanics.Aura when : MonsterMechanics.Aura.values()) {
            MonsterTemplate t = compile(row, prose().row(trait, BREATH).area(Shape.EMANATION, 5, 0, 0).aura(when));
            assertThat(t.saveActions()).isEmpty();
            assertThat(t.fidelity().gaps()).isEmpty();
            assertThat(t.features()).hasSize(1);
            Feature aura = t.features().getFirst().create();
            assertThat(aura.onDeath()).isEmpty();
            Combatant owner = MonsterCompiler.spawn(t, new MonsterCompiler.Placement("owner", Side.ENEMY, new Cell(0, 0)));
            assertThat(aura.aura(owner)).hasValueSatisfying(against -> {
                assertThat(against.cost()).isEqualTo(SaveAction.Cost.NOTHING);
                assertThat(against.dc()).isEqualTo(17);
            });
            owner.addCondition(Condition.STUNNED);
            assertThat(aura.aura(owner).isPresent()).as("while it is Incapacitated").isEqualTo(when == MonsterMechanics.Aura.ALWAYS);
        }
    }

    @Test
    void anActionWithoutAShapeIsNeverPlayed() {
        assertNotPlayed(compile(BREATH_ROW, prose().area(null, 0, 0, 0)));
        // Not even when sizes are given.
        assertNotPlayed(compile(BREATH_ROW, prose().area(null, 30, 5, 60)));
    }

    @Test
    void anActionWithoutASaveAbilityOrADcInTheSeedIsNotPlayed() {
        assertNotPlayed(compile(saveRow(BREATH_ID, ACTION, BREATH, null, 17, 5, null), prose()));
        assertNotPlayed(compile(saveRow(BREATH_ID, ACTION, BREATH, DEX, null, 5, null), prose()));
    }

    @Test
    void anActionWithoutItsSeedRowIsNotPlayed() {
        // The transcription names a row the stat block does not have in that section.
        assertNotPlayed(compile(saveRow(BREATH_ID, BONUS_ACTION, BREATH, DEX, 17, 5, null), prose()));
        MonsterTemplate otherName = compile(saveRow(BREATH_ID, ACTION, "Frost Breath", DEX, 17, 5, null), prose());
        assertThat(otherName.saveActions()).isEmpty();
        assertThat(otherName.fidelity().gaps()).contains(BREATH_GAP);
    }

    @Test
    void anAttackRollIsNotASaveAction() {
        // The transcription is only ever about rows that are not attack rolls; a row that is one stays an attack.
        ActionRow attack = new ActionRow(BREATH_ID, ACTION, BREATH, "melee", 7, 5, null, null, DEX, 17, null, null);
        MonsterTemplate t = compile(attack, prose());
        assertThat(t.saveActions()).isEmpty();
        assertThat(t.attacks()).extracting(AttackProfile::name).containsExactly(BITE, BREATH);
    }

    @Test
    void aTraitOrAReactionThatForcesASaveIsNotPlayed() {
        for (String section : List.of("trait", "reaction")) {
            MonsterTemplate t = MonsterCompiler.compile(monster(
                    List.of(BITE_ROW, saveRow(BREATH_ID, section, BREATH, DEX, 17, null, null)),
                    List.of(BITE_DAMAGE, BREATH_DAMAGE), mechanics(prose().row(section, BREATH))));
            assertThat(t.saveActions()).as(section).isEmpty();
            assertThat(t.fidelity().gaps()).as(section).containsExactly(new Gap(section, BREATH));
            assertThat(t.fidelity().tier()).as(section).isEqualTo(Tier.PARTIAL);
        }
    }

    @Test
    void numbersTheEngineDoesNotAcceptLeaveTheActionAGap() {
        // A Recharge is the lowest d6 roll that brings the action back: 2 to 6.
        assertNotPlayed(compile(saveRow(BREATH_ID, ACTION, BREATH, DEX, 17, 1, null), prose()));
        assertNotPlayed(compile(saveRow(BREATH_ID, ACTION, BREATH, DEX, 17, 7, null), prose()));
        assertThat(compile(saveRow(BREATH_ID, ACTION, BREATH, DEX, 17, 2, null), prose()).saveActions()).hasSize(1);
        assertNotPlayed(compile(saveRow(BREATH_ID, ACTION, BREATH, DEX, 17, null, 0), prose()));
        assertNotPlayed(compile(saveRow(BREATH_ID, ACTION, BREATH, DEX, 0, null, null), prose()));
        // An area needs every size its shape has.
        assertNotPlayed(compile(BREATH_ROW, prose().area(Shape.CONE, 0, 0, 0)));
        assertNotPlayed(compile(BREATH_ROW, prose().area(Shape.LINE, 60, 0, 0)));
        assertNotPlayed(compile(BREATH_ROW, prose().area(Shape.LINE, 0, 5, 0)));
        assertNotPlayed(compile(BREATH_ROW, prose().area(Shape.EMANATION, 0, 0, 0)));
        assertNotPlayed(compile(BREATH_ROW, prose().area(Shape.SPHERE, 20, 0, 0)));
        assertNotPlayed(compile(BREATH_ROW, prose().area(Shape.SPHERE, 0, 0, 90)));
        assertNotPlayed(compile(BREATH_ROW, prose().area(Shape.SINGLE, 0, 0, 0)));
    }

    @Test
    void anActionWithBothARechargeAndUsesADayIsNotPlayed() {
        assertNotPlayed(compile(saveRow(BREATH_ID, ACTION, BREATH, DEX, 17, 5, 1), prose()));
    }

    @Test
    void anAbilityTheSeedDoesNotKnowFailsLoudlyAsItDoesForAnAttack() {
        MonsterSource src = drake(saveRow(BREATH_ID, ACTION, BREATH, 99, 17, 5, null), List.of(BREATH_DAMAGE), prose());
        assertThatThrownBy(() -> MonsterCompiler.compile(src)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("abilityID");
    }

    @Test
    void onlyTheFirstSaveActionOfANameIsPlayed() {
        // A creature knows its save actions by name, so a bonus action named like an action cannot be a second one.
        MonsterSource src = monster(
                List.of(BITE_ROW, BREATH_ROW, saveRow(BURST_ID, BONUS_ACTION, BREATH, CON, 12, null, null)),
                List.of(BITE_DAMAGE, BREATH_DAMAGE, new DamageRow(BURST_ID, 0, 2, 6, 0, 7, COLD)),
                mechanics(prose(), prose().row(MonsterFidelity.SECTION_BONUS_ACTION, BREATH)));
        MonsterTemplate t = MonsterCompiler.compile(src);
        assertThat(t.saveActions()).extracting(SaveAction::cost).containsExactly(Cost.ACTION);
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_BONUS_ACTION, BREATH));
        // A creature with two save actions of one name could not be spawned.
        assertThat(MonsterCompiler.spawn(t, new Placement("d", Side.ENEMY, new Cell(0, 0))).spec().saveActions()).hasSize(1);
    }

    // ---- bonus actions and legendary actions ------------------------------------------------------

    @Test
    void aBonusActionCostsTheBonusAction() {
        MonsterSource src = monster(
                List.of(BITE_ROW, BREATH_ROW, saveRow(BURST_ID, BONUS_ACTION, BURST, WIS, 15, 5, null)),
                List.of(BITE_DAMAGE, BREATH_DAMAGE, new DamageRow(BURST_ID, 0, 8, 6, 0, 28, PSYCHIC)),
                mechanics(prose(), prose().row(MonsterFidelity.SECTION_BONUS_ACTION, BURST).area(Shape.EMANATION, 15, 0, 0)
                        .noneOnSuccess().immuneOnSuccess().oncePerRound()));
        MonsterTemplate t = MonsterCompiler.compile(src);
        // Stat-block order, each with its own cost.
        assertThat(t.saveActions()).extracting(SaveAction::name).containsExactly(BREATH, BURST);
        assertThat(t.saveActions().get(0).cost()).isEqualTo(Cost.ACTION);
        assertThat(t.saveActions().get(1)).isEqualTo(new SaveAction(
                BURST, Cost.BONUS_ACTION, new Area.Emanation(15), Ability.WIS, 15, Dice.of(8, 6, 0), DamageType.PSYCHIC, List.of(),
                false, true, new Usage.Recharge(5), List.of(), null, null));
        assertThat(t.fidelity().gaps()).isEmpty();
        assertThat(t.legendaryOptions()).isEmpty();
        Combatant spawned = MonsterCompiler.spawn(t, new Placement("d", Side.ENEMY, new Cell(0, 0)));
        assertThat(spawned.spec().saveActions()).isEqualTo(t.saveActions());
    }

    private static MonsterMechanics.LegendaryOption option(String name, String... attacks) {
        return new MonsterMechanics.LegendaryOption(name, List.of(attacks), false, 0, false, null, false);
    }

    /** A boss with a Bite, and a Burst (9d6 Cold, Constitution DC 20) among its legendary actions. */
    private static MonsterSource boss(List<MonsterMechanics.LegendaryOption> options, Prose... saves) {
        return monster(
                List.of(BITE_ROW, saveRow(BURST_ID, LEGENDARY_ACTION, BURST, CON, 20, null, null)),
                List.of(BITE_DAMAGE, new DamageRow(BURST_ID, 0, 9, 6, 0, 31, COLD)),
                mechanics(List.of(), List.of(), 3, options, saves));
    }

    private static Prose burst() {
        return prose().row(MonsterFidelity.SECTION_LEGENDARY_ACTION, BURST).area(Shape.EMANATION, 20, 0, 0);
    }

    @Test
    void aLegendarySaveActionBecomesALegendaryOption() {
        MonsterTemplate t = MonsterCompiler.compile(boss(List.of(option("Teleport"), option(BURST)), burst().oncePerRound()));
        SaveAction expected = new SaveAction(
                BURST, Cost.LEGENDARY, new Area.Emanation(20), Ability.CON, 20, Dice.of(9, 6, 0), DamageType.COLD, List.of(),
                true, false, new Usage.AtWill(), List.of(), null, null);
        assertThat(t.legendaryOptions()).containsExactly(LegendaryOption.of(expected, true));
        // It is not one of the actions of its own turn, and it is no longer a gap; the option that is not played still is.
        assertThat(t.saveActions()).isEmpty();
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Teleport"));
        assertThat(t.fidelity().tier()).isEqualTo(Tier.PARTIAL);
        // A save option counts towards the legendary actions as an attack option does: this boss has no other.
        assertThat(t.legendaryActions()).isEqualTo(3);
        Combatant spawned = MonsterCompiler.spawn(t, new Placement("b", Side.ENEMY, new Cell(0, 0)));
        assertThat(spawned.legendaryRemaining()).isEqualTo(3);
        assertThat(spawned.spec().legendaryOptions()).isEqualTo(t.legendaryOptions());
        assertThat(spawned.spec().saveActions()).isEmpty();
    }

    @Test
    void onceARoundIsTheProsesAndOnlyMattersForALegendaryOption() {
        LegendaryOption anyNumber = MonsterCompiler.compile(boss(List.of(option(BURST)), burst())).legendaryOptions().get(0);
        assertThat(anyNumber.oncePerRound()).isFalse();
        assertThat(anyNumber.saveAction().name()).isEqualTo(BURST);
        LegendaryOption once = MonsterCompiler.compile(boss(List.of(option(BURST)), burst().oncePerRound())).legendaryOptions().get(0);
        assertThat(once.oncePerRound()).isTrue();
        // For an action of its own turn the fact changes nothing.
        assertThat(compile(BREATH_ROW, prose().oncePerRound()).saveActions()).isEqualTo(compile(BREATH_ROW, prose()).saveActions());
    }

    @Test
    void legendaryOptionsKeepTheirStatBlockOrderWhateverTheyAre() {
        // The order is the engine's tie-break between options worth the same.
        MonsterTemplate t = MonsterCompiler.compile(boss(List.of(option(BURST), option("Snap", BITE)), burst()));
        assertThat(t.legendaryOptions()).extracting(LegendaryOption::name).containsExactly(BURST, "Snap");
        assertThat(t.legendaryOptions().get(0).attacks()).isEmpty();
        assertThat(t.legendaryOptions().get(1).saveAction()).isNull();
        assertThat(t.fidelity().gaps()).isEmpty();

        MonsterTemplate attackFirst = MonsterCompiler.compile(
                boss(List.of(option("Snap", BITE), option("Teleport"), option(BURST), option("Pounce", BITE)), burst()));
        assertThat(attackFirst.legendaryOptions()).extracting(LegendaryOption::name).containsExactly("Snap", BURST, "Pounce");
        assertThat(attackFirst.legendaryOptions().get(1).saveAction().name()).isEqualTo(BURST);
    }

    @Test
    void aLegendarySaveActionTheEngineCannotPlayStaysAGap() {
        MonsterTemplate t = MonsterCompiler.compile(boss(List.of(option(BURST)), burst().unsupported("no-damage")));
        assertThat(t.legendaryOptions()).isEmpty();
        assertThat(t.legendaryActions()).isZero();
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, BURST));
    }

    @Test
    void aLegendaryOptionThatMakesAnAttackStaysAnAttackAndItsSavingThrowIsListed() {
        // An option holds an attack or a save action. One that makes an attack keeps it; its saving throw is not
        // played, so it is listed, whether or not the engine could have played it on its own.
        Gap savingThrow = new Gap(MonsterFidelity.SECTION_ON_FAIL, BURST);
        for (Prose prose : List.of(burst(), burst().unread("prone"), burst().unsupported("no-damage"))) {
            MonsterTemplate t = MonsterCompiler.compile(boss(List.of(option(BURST, BITE)), prose));
            assertThat(t.legendaryOptions()).hasSize(1);
            assertThat(t.legendaryOptions().get(0).attacks()).extracting(AttackProfile::name).containsExactly(BITE);
            assertThat(t.legendaryOptions().get(0).saveAction()).isNull();
            assertThat(t.saveActions()).isEmpty();
            assertThat(t.fidelity().gaps()).containsExactly(savingThrow);
            assertThat(t.fidelity().tier()).isEqualTo(Tier.PARTIAL);
        }
        // An attack option that forces no saving throw has nothing to list,
        assertThat(MonsterCompiler.compile(boss(List.of(option(BURST, BITE)))).fidelity().gaps()).isEmpty();
        // not even when an action of the same name does force one.
        MonsterTemplate namesake = MonsterCompiler.compile(twice(null, prose().row(MonsterFidelity.SECTION_ACTION, BURST)));
        assertThat(namesake.saveActions()).extracting(SaveAction::name).containsExactly(BURST);
        assertThat(namesake.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, BURST));
        MonsterTemplate attackNamesake = MonsterCompiler.compile(monster(
                List.of(BITE_ROW, saveRow(BREATH_ID, ACTION, BURST, CON, 20, null, null)),
                List.of(BITE_DAMAGE, new DamageRow(BREATH_ID, 0, 9, 6, 0, 31, COLD)),
                mechanics(List.of(), List.of(), 3, List.of(option(BURST, BITE)), prose().row(MonsterFidelity.SECTION_ACTION, BURST))));
        assertThat(attackNamesake.saveActions()).extracting(SaveAction::name).containsExactly(BURST);
        assertThat(attackNamesake.legendaryOptions().get(0).attacks()).extracting(AttackProfile::name).containsExactly(BITE);
        assertThat(attackNamesake.fidelity().gaps()).isEmpty();
    }

    @Test
    void aLegendaryOptionNamingAnAttackTheMonsterLacksIsAGapWhateverItsSavingThrow() {
        MonsterTemplate t = MonsterCompiler.compile(boss(List.of(option(BURST, "Gore")), burst().unread("prone")));
        assertThat(t.legendaryOptions()).isEmpty();
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, BURST));
    }

    @Test
    void theSavingThrowOfAnAttackOptionIsListedWithTheLegendaryOptions() {
        MonsterMechanics m = new MonsterMechanics(List.of(), List.of(), 3,
                List.of(option("Teleport"), option(BURST, BITE)), Map.of(), Map.of(), Map.of(),
                Map.of(BITE, new OnHit(List.of(), List.of("prone"))), null, List.of(new Row(MonsterFidelity.SECTION_ACTION, BREATH, "save")),
                List.of(prose().unread("deafened").build(), burst().build()), null);
        MonsterTemplate t = MonsterCompiler.compile(monster(
                List.of(BITE_ROW, BREATH_ROW, saveRow(BURST_ID, LEGENDARY_ACTION, BURST, CON, 20, null, null)),
                List.of(BITE_DAMAGE, BREATH_DAMAGE, new DamageRow(BURST_ID, 0, 9, 6, 0, 31, COLD)), m));
        assertThat(t.fidelity().gaps()).containsExactly(
                new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Teleport"),
                new Gap(MonsterFidelity.SECTION_ON_FAIL, BURST),
                new Gap(MonsterFidelity.SECTION_ON_HIT, BITE),
                new Gap(MonsterFidelity.SECTION_ON_FAIL, BREATH));
    }

    // ---- one name, one save action ----------------------------------------------------------------

    /** A boss whose Burst is both an action (Recharge 5-6, unless at will) and a legendary action (at will). */
    private static MonsterSource twice(Integer actionRecharge, Prose... transcribed) {
        return monster(
                List.of(BITE_ROW, saveRow(BREATH_ID, ACTION, BURST, CON, 20, actionRecharge, null),
                        saveRow(BURST_ID, LEGENDARY_ACTION, BURST, CON, 20, null, null)),
                List.of(BITE_DAMAGE, new DamageRow(BREATH_ID, 0, 9, 6, 0, 31, COLD), new DamageRow(BURST_ID, 0, 9, 6, 0, 31, COLD)),
                mechanics(List.of(), List.of(), 3, List.of(option(BURST)), transcribed));
    }

    @Test
    void anActionAndALegendaryOptionOfOneNameAreOneSaveActionTheFirstTranscribed() {
        Prose action = prose().row(MonsterFidelity.SECTION_ACTION, BURST);
        Placement placement = new Placement("b", Side.ENEMY, new Cell(0, 0));
        // A creature knows its save actions by name, so only the entry transcribed first is played, whatever the
        // sections and whether or not the two are limited alike.
        for (Integer actionRecharge : new Integer[] {5, null}) {
            MonsterTemplate actionFirst = MonsterCompiler.compile(twice(actionRecharge, action, burst()));
            assertThat(actionFirst.saveActions()).extracting(SaveAction::name).containsExactly(BURST);
            assertThat(actionFirst.saveActions().get(0).cost()).isEqualTo(Cost.ACTION);
            assertThat(actionFirst.legendaryOptions()).isEmpty();
            assertThat(actionFirst.legendaryActions()).isZero();
            assertThat(actionFirst.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, BURST));
            assertThat(MonsterCompiler.spawn(actionFirst, placement).spec().saveActions()).hasSize(1);

            MonsterTemplate legendaryFirst = MonsterCompiler.compile(twice(actionRecharge, burst(), action));
            assertThat(legendaryFirst.saveActions()).isEmpty();
            assertThat(legendaryFirst.legendaryOptions()).extracting(LegendaryOption::name).containsExactly(BURST);
            assertThat(legendaryFirst.legendaryOptions().get(0).saveAction().usage()).isEqualTo(new Usage.AtWill());
            assertThat(legendaryFirst.legendaryActions()).isEqualTo(3);
            assertThat(legendaryFirst.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_ACTION, BURST));
            assertThat(MonsterCompiler.spawn(legendaryFirst, placement).spec().legendaryOptions()).hasSize(1);
        }
    }

    @Test
    void aLegendarySaveActionNeedsItsLegendaryOption() {
        MonsterTemplate t = MonsterCompiler.compile(boss(List.of(option("Teleport")), burst().unread("prone")));
        assertThat(t.legendaryOptions()).isEmpty();
        assertThat(t.saveActions()).isEmpty();
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Teleport"));
    }

    // ---- fidelity ---------------------------------------------------------------------------------

    @Test
    void whatAPlayedActionDoesBeyondItsDamageIsOneGap() {
        MonsterMechanics m = new MonsterMechanics(List.of(), List.of(), 0, List.of(), Map.of(), Map.of(), Map.of(),
                Map.of(BITE, new OnHit(List.of(), List.of("prone"))), null,
                List.of(new Row(MonsterFidelity.SECTION_TRAIT, "Pack Tactics", "other"), new Row(MonsterFidelity.SECTION_ACTION, BREATH, "save")),
                List.of(prose().unread("frightened", "deafened").build()), null);
        MonsterTemplate t = MonsterCompiler.compile(monster(List.of(BITE_ROW, BREATH_ROW), List.of(BITE_DAMAGE, BREATH_DAMAGE), m));
        assertThat(t.saveActions()).hasSize(1);
        // Two things unread, one gap; after what the attacks do on a hit and before the other rows.
        assertThat(t.fidelity().gaps()).containsExactly(
                new Gap(MonsterFidelity.SECTION_ON_HIT, BITE),
                new Gap(MonsterFidelity.SECTION_ON_FAIL, BREATH),
                new Gap(MonsterFidelity.SECTION_TRAIT, "Pack Tactics"));
    }

    @Test
    void saveActionsAndTheirRiderGapsKeepTheTranscriptionsOrder() {
        // The transcription lists the rows in the seed's sort order, which numbers each section from one: a bonus
        // action can come before an action. Neither the sections nor the names decide the order.
        MonsterSource src = monster(
                List.of(BITE_ROW, saveRow(BREATH_ID, BONUS_ACTION, "Mist", CON, 12, null, null), saveRow(BURST_ID, ACTION, "Zap", DEX, 14, null, null),
                        saveRow(4, ACTION, BURST, WIS, 16, null, null)),
                List.of(BITE_DAMAGE, new DamageRow(BREATH_ID, 0, 2, 6, 0, 7, COLD), new DamageRow(BURST_ID, 0, 3, 6, 0, 10, FIRE),
                        new DamageRow(4, 0, 4, 6, 0, 14, PSYCHIC)),
                mechanics(prose().row(MonsterFidelity.SECTION_BONUS_ACTION, "Mist").unread("blinded"),
                        prose().row(MonsterFidelity.SECTION_ACTION, "Zap").unread("prone"),
                        prose().row(MonsterFidelity.SECTION_ACTION, BURST).unread("frightened")));
        MonsterTemplate t = MonsterCompiler.compile(src);
        assertThat(t.saveActions()).extracting(SaveAction::name).containsExactly("Mist", "Zap", BURST);
        assertThat(t.saveActions()).extracting(SaveAction::cost).containsExactly(Cost.BONUS_ACTION, Cost.ACTION, Cost.ACTION);
        assertThat(t.fidelity().gaps()).containsExactly(
                new Gap(MonsterFidelity.SECTION_ON_FAIL, "Mist"),
                new Gap(MonsterFidelity.SECTION_ON_FAIL, "Zap"),
                new Gap(MonsterFidelity.SECTION_ON_FAIL, BURST));
    }

    @Test
    void ridersAloneLeaveAMonsterPartialNotMinimal() {
        MonsterTemplate t = compile(BREATH_ROW, prose().unread("prone"));
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_ON_FAIL, BREATH));
        assertThat(t.fidelity().tier()).isEqualTo(Tier.PARTIAL);
        assertThat(MonsterFidelity.of(List.of(new Gap(MonsterFidelity.SECTION_ON_FAIL, BREATH)), true).tier()).isEqualTo(Tier.PARTIAL);
        assertThat(MonsterFidelity.SECTION_ON_FAIL).isEqualTo("on-fail");
    }

    @Test
    void theRidersOfAnActionThatIsNotPlayedAreNotListedOnTheirOwn() {
        MonsterTemplate t = compile(BREATH_ROW, prose().unread("prone").unsupported("target-condition"));
        assertThat(t.fidelity().gaps()).containsExactly(BREATH_GAP);
    }

    @Test
    void theRidersOfALegendarySaveOptionAreListedToo() {
        MonsterTemplate t = MonsterCompiler.compile(boss(List.of(option(BURST)), burst().unread("deafened")));
        assertThat(t.legendaryOptions()).hasSize(1);
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_ON_FAIL, BURST));
        assertThat(t.fidelity().tier()).isEqualTo(Tier.PARTIAL);
    }

    private static MonsterSource multiattacker(List<Routine> routines, List<Replacement> replacements, Prose prose) {
        return monster(List.of(BITE_ROW, BREATH_ROW), List.of(BITE_DAMAGE, BREATH_DAMAGE),
                mechanics(routines, replacements, 0, List.of(), prose));
    }

    /** The names a slot goes by: its attacks, then the save actions it may be instead in brackets. */
    private static List<String> parts(MonsterTemplate t, int routine) {
        return t.routines().get(routine).slots().stream().map(slot -> Stream.concat(
                slot.options().stream().map(AttackProfile::name),
                slot.saveActions().stream().map(action -> "[" + action.name() + "]")).collect(Collectors.joining(" "))).toList();
    }

    @Test
    void aMultiattackStepThatUsesAPlayedSaveActionIsAPartOfTheRoutine() {
        // "The drake makes one Bite attack and uses Fire Breath twice."
        List<Routine> routines = List.of(new Routine(
                List.of(new Step(1, List.of(BITE), List.of()), new Step(2, List.of(), List.of(BREATH))), null));
        MonsterTemplate t = MonsterCompiler.compile(multiattacker(routines, List.of(), prose()));
        assertThat(parts(t, 0)).containsExactly("Bite", "[Fire Breath]", "[Fire Breath]");
        assertThat(t.routines()).hasSize(1);
        // It is the monster's own action, which it can also use alone, and nothing is missing.
        assertThat(t.routines().get(0).slots().get(1).saveActions()).isEqualTo(t.saveActions());
        assertThat(t.fidelity()).isEqualTo(MonsterFidelity.of(List.of(), true));
        // One attack; but its Attack action pays for three parts.
        assertThat(t.attacksPerTurn()).isEqualTo(1);
        assertThat(MonsterCompiler.spawn(t, new Placement("drake", Side.ENEMY, new Cell(0, 0))).extraAttacks()).isEqualTo(2);
    }

    @Test
    void aMultiattackSwapPutsThePlayedSaveActionBesideTheAttackItReplaces() {
        // "It can replace one attack with a use of Fire Breath.": of equal attacks the last.
        List<Routine> routines = List.of(new Routine(List.of(new Step(2, List.of(BITE), List.of())), null));
        MonsterTemplate one = MonsterCompiler.compile(multiattacker(
                routines, List.of(new Replacement(1, null, List.of(), List.of(BREATH))), prose().unread("prone")));
        assertThat(parts(one, 0)).containsExactly("Bite", "Bite [Fire Breath]");
        assertThat(one.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_ON_FAIL, BREATH));
        assertThat(one.attacksPerTurn()).isEqualTo(2);
        // "It can replace any attack": all of them; one that the text names: those.
        assertThat(parts(MonsterCompiler.compile(multiattacker(
                routines, List.of(new Replacement(0, null, List.of(), List.of(BREATH))), prose())), 0)).containsExactly("Bite [Fire Breath]", "Bite [Fire Breath]");
        assertThat(parts(MonsterCompiler.compile(multiattacker(
                routines, List.of(new Replacement(1, BITE, List.of(), List.of(BREATH))), prose())), 0)).containsExactly("Bite [Fire Breath]", "Bite [Fire Breath]");
    }

    @Test
    void aSwapReplacesAnAttackAndNotAPartThatIsNone() {
        // "The drake uses Fire Breath and makes one Bite attack. It can replace one attack with a use of Fire Breath."
        List<Routine> routines = List.of(new Routine(
                List.of(new Step(1, List.of(BITE), List.of()), new Step(1, List.of(), List.of(BREATH))), null));
        for (int count : new int[] {0, 1}) {
            MonsterTemplate t = MonsterCompiler.compile(multiattacker(
                    routines, List.of(new Replacement(count, null, List.of(), List.of(BREATH))), prose()));
            assertThat(parts(t, 0)).containsExactly("Bite [Fire Breath]", "[Fire Breath]");
        }
        // Two attacks are what it does not have.
        MonsterTemplate two = MonsterCompiler.compile(multiattacker(
                routines, List.of(new Replacement(2, null, List.of(), List.of(BREATH))), prose()));
        assertThat(two.routines()).hasSize(1);
        assertThat(parts(two, 0)).containsExactly("Bite", "[Fire Breath]");
    }

    /** The young brass dragon: "It can replace two attacks with a use of Sleep Breath." One use costs both. */
    @Test
    void oneUseThatTakesThePlaceOfTwoAttacksIsARoutineOfItsOwn() {
        List<Routine> routines = List.of(new Routine(List.of(new Step(3, List.of(BITE), List.of())), null));
        MonsterTemplate t = MonsterCompiler.compile(multiattacker(
                routines, List.of(new Replacement(2, null, List.of(), List.of(BREATH))), prose()));
        assertThat(t.routines()).hasSize(2);
        assertThat(parts(t, 0)).containsExactly("Bite", "Bite", "Bite");
        assertThat(parts(t, 1)).containsExactly("Bite", "[Fire Breath]");
        assertThat(t.fidelity().gaps()).isEmpty();
        assertThat(t.attacksPerTurn()).isEqualTo(3);
    }

    @Test
    void aSaveActionThatIsNoActionIsNoPartOfAMultiattack() {
        // A bonus action that a Multiattack names is not played in it: a routine pays with the Attack action.
        List<Routine> routines = List.of(new Routine(
                List.of(new Step(1, List.of(BITE), List.of()), new Step(1, List.of(), List.of(BREATH))), null));
        ActionRow asABonusAction = saveRow(BREATH_ID, BONUS_ACTION, BREATH, DEX, 17, 5, null);
        MonsterTemplate t = MonsterCompiler.compile(monster(List.of(BITE_ROW, asABonusAction), List.of(BITE_DAMAGE, BREATH_DAMAGE),
                mechanics(routines, List.of(), 0, List.of(), prose().row(MonsterFidelity.SECTION_BONUS_ACTION, BREATH))));
        assertThat(t.saveActions()).extracting(SaveAction::cost).containsExactly(Cost.BONUS_ACTION);
        assertThat(parts(t, 0)).containsExactly("Bite");
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_MULTIATTACK, BREATH));
    }

    @Test
    void aLegendaryOptionThatUsesASaveActionByNameIsThatActionAtALegendaryActionsCost() {
        MonsterMechanics.LegendaryOption again = new MonsterMechanics.LegendaryOption("Again", List.of(), false, 0, false, BREATH, true);
        MonsterMechanics.LegendaryOption unknown = new MonsterMechanics.LegendaryOption("Other", List.of(), false, 0, false, "Ice Breath", false);
        MonsterTemplate t = MonsterCompiler.compile(monster(List.of(BITE_ROW, BREATH_ROW), List.of(BITE_DAMAGE, BREATH_DAMAGE),
                mechanics(List.of(), List.of(), 3, List.of(again, unknown), prose())));
        SaveAction breath = t.saveActions().get(0);
        assertThat(t.legendaryOptions()).containsExactly(
                new LegendaryOption("Again", List.of(), 0, false, breath.at(Cost.LEGENDARY), true));
        assertThat(t.legendaryActions()).isEqualTo(3);
        assertThat(t.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Other"));
    }

    @Test
    void aMultiattackPartThatIsAlsoAMissingActionIsStillListedOnceAsTheAction() {
        List<Routine> routines = List.of(new Routine(
                List.of(new Step(1, List.of(BITE), List.of()), new Step(1, List.of(), List.of(BREATH))), null));
        MonsterTemplate t = MonsterCompiler.compile(multiattacker(routines, List.of(), prose().unsupported("own-space")));
        assertThat(t.saveActions()).isEmpty();
        assertThat(t.fidelity().gaps()).containsExactly(BREATH_GAP);
        assertThat(t.fidelity().tier()).isEqualTo(Tier.MINIMAL);
    }

    @Test
    void aMonsterWhoseOnlyDamageIsASaveActionOfItsOwnTurnCanAttackForItsGrade() {
        MonsterTemplate t = MonsterCompiler.compile(monster(List.of(BREATH_ROW), List.of(BREATH_DAMAGE), mechanics(prose())));
        assertThat(t.attacks()).isEmpty();
        assertThat(t.saveActions()).hasSize(1);
        assertThat(t.fidelity().gaps()).isEmpty();
        assertThat(t.fidelity().tier()).isEqualTo(Tier.FULL);
        // A bonus action is something to do on its own turn too.
        MonsterTemplate bonus = MonsterCompiler.compile(monster(
                List.of(saveRow(BREATH_ID, BONUS_ACTION, BREATH, DEX, 17, null, null)), List.of(BREATH_DAMAGE),
                mechanics(prose().row(MonsterFidelity.SECTION_BONUS_ACTION, BREATH))));
        assertThat(bonus.saveActions()).extracting(SaveAction::cost).containsExactly(Cost.BONUS_ACTION);
        assertThat(bonus.fidelity().tier()).isEqualTo(Tier.FULL);
        // Without it the monster can do nothing, whatever its gaps are.
        MonsterTemplate helpless = MonsterCompiler.compile(monster(
                List.of(saveRow(BREATH_ID, "trait", BREATH, DEX, 17, null, null)), List.of(BREATH_DAMAGE),
                mechanics(prose().row(MonsterFidelity.SECTION_TRAIT, BREATH))));
        assertThat(helpless.fidelity().tier()).isEqualTo(Tier.MINIMAL);
    }

    @Test
    void aMonsterThatOnlyRoarsCannotAttack() {
        // The roar is played, and nothing is missing, but the monster hurts nobody.
        MonsterTemplate t = MonsterCompiler.compile(monster(List.of(BREATH_ROW), List.of(),
                mechanics(prose().noneOnSuccess().onFail(effect(Condition.FRIGHTENED, Rider.Until.START_OF_SOURCE_TURN, false, null)))));
        assertThat(t.saveActions()).hasSize(1);
        assertThat(t.fidelity().gaps()).isEmpty();
        assertThat(t.fidelity().tier()).isEqualTo(Tier.MINIMAL);
    }

    @Test
    void aLegendarySaveOptionAloneDoesNotMakeAMonsterAbleToAttack() {
        // It has a legendary option the engine plays and no gap, but nothing to do on its own turn.
        MonsterTemplate t = MonsterCompiler.compile(monster(
                List.of(saveRow(BURST_ID, LEGENDARY_ACTION, BURST, CON, 20, null, null)),
                List.of(new DamageRow(BURST_ID, 0, 9, 6, 0, 31, COLD)),
                mechanics(List.of(), List.of(), 3, List.of(option(BURST)), burst())));
        assertThat(t.attacks()).isEmpty();
        assertThat(t.saveActions()).isEmpty();
        assertThat(t.legendaryOptions()).extracting(LegendaryOption::name).containsExactly(BURST);
        assertThat(t.fidelity().gaps()).isEmpty();
        assertThat(t.fidelity().tier()).isEqualTo(Tier.MINIMAL);
    }
}
