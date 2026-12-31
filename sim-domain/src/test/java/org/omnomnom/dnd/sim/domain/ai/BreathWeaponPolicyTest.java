package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.SneakAttackFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.HalfSaves;

/**
 * When the policy gives one attack of a turn, or its cantrip, for a Breath Weapon. Damage is a flat amount and everybody but
 * the breather stands still and fails every save. The policy is told that a save is failed half the time, so a breath is
 * expected to do three quarters of its damage to each creature it catches, and an attack of {@link SureBlow#even} half of its
 * damage.
 */
class BreathWeaponPolicyTest {

    private static final int AC = 15;
    private static final String HERO = "hero";
    private static final String CONE = "Breath Weapon, cone";
    private static final String LINE = "Breath Weapon, line";
    private static final String SWORD = "Sword";
    private static final String BOLT = "Bolt";
    private static final Cell HERE = new Cell(10, 10);
    private static final Cell EAST = new Cell(11, 10);

    private static SaveAction breath(String name, Area area, int damage) {
        return new SaveAction(name, SaveAction.Cost.ACTION, area, Ability.DEX, 15, Dice.of(0, 1, damage), DamageType.FIRE,
                List.of(), true, false, new SaveAction.Usage.Pool(ResourceIds.BREATH_WEAPON), List.of(), null, null);
    }

    private static List<SaveAction> breaths(int damage) {
        return List.of(breath(CONE, new Area.Cone(15), damage), breath(LINE, new Area.Line(30, 5), damage));
    }

    private static AttackProfile sword(int damage) {
        return SureBlow.even(AC, SWORD, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static CombatantSpec.Builder dragonborn(int breathDamage, AttackProfile attack) {
        return CombatantSpec.builder(HERO, "Hero", Side.PARTY, 5, AbilityScores.allTens(), AC, 500)
                .attacks(List.of(attack))
                .inPlaceOfAnAttack(breaths(breathDamage))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.BREATH_WEAPON, 3)))
                .position(HERE);
    }

    private static Combatant creature(String id, Side side, Cell at) {
        return new Combatant(CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, 1000)
                .saveBonuses(Map.of(Ability.DEX, -50))
                .position(at)
                .build());
    }

    private static Combatant goblin(String id, Cell at) {
        return creature(id, Side.ENEMY, at);
    }

    /** One turn of the hero. */
    private static EventLog turn(CombatantSpec.Builder hero, Combatant... others) {
        EventLog log = new EventLog();
        List<Combatant> all = new ArrayList<>(List.of(others));
        all.add(0, new Combatant(hero.build()));
        TurnPolicy policy = HalfSaves.told(TacticalPolicy.DEFAULT);
        Encounter encounter = Encounter.builder(Grid.open(30, 30), all, new LabeledRandom(7))
                .policyFor(c -> c.id().equals(HERO) ? policy : TurnPolicy.IDLE)
                .sink(log)
                .build();
        encounter.runRound();
        return log;
    }

    /** What the hero did, in order: each ability by its name, each attack by its weapon. */
    private static List<String> deeds(EventLog log) {
        return log.events().stream().flatMap(BreathWeaponPolicyTest::deed).filter(Objects::nonNull).toList();
    }

    private static Stream<String> deed(CombatEvent event) {
        return switch (event) {
            case CombatEvent.AbilityUse use when use.source().equals(HERO) -> Stream.of(use.ability());
            case CombatEvent.Attack attack when attack.attacker().equals(HERO) -> Stream.of(attack.weapon());
            case CombatEvent.SpellCast cast when cast.caster().equals(HERO) -> Stream.of(cast.spell());
            default -> Stream.empty();
        };
    }

    private static Combatant[] threeGoblins() {
        return new Combatant[] {goblin("a", EAST), goblin("b", new Cell(12, 10)), goblin("c", new Cell(12, 11))};
    }

    @Test
    void oneAttackOfTwoBecomesABreathThatCatchesThreeAndTheOtherIsMade() {
        List<String> did = deeds(turn(dragonborn(8, sword(20)).extraAttacks(1), threeGoblins()));

        assertThat(did).hasSize(2);
        assertThat(did.get(0)).startsWith("Breath Weapon");
        assertThat(did.get(1)).isEqualTo(SWORD);
    }

    @Test
    void againstOneCreatureAWeakBreathLeavesBothAttacks() {
        assertThat(deeds(turn(dragonborn(8, sword(20)).extraAttacks(1), goblin("a", EAST)))).containsExactly(SWORD, SWORD);
    }

    @Test
    void aBreathThatDoesMoreThanAnAttackToOneCreatureTakesItsPlaceOnceATurn() {
        List<String> did = deeds(turn(dragonborn(16, sword(20)).extraAttacks(1), goblin("a", EAST)));

        assertThat(did).hasSize(2);
        assertThat(did.get(0)).startsWith("Breath Weapon");
        assertThat(did.get(1)).isEqualTo(SWORD);
    }

    @Test
    void aBreathThatWouldCatchAFriendInEveryAimIsNotUsed() {
        Combatant[] around = {
            goblin("a", EAST), creature("north", Side.PARTY, new Cell(11, 9)), creature("south", Side.PARTY, new Cell(11, 11)),
            creature("behind", Side.PARTY, new Cell(12, 10)), creature("further-north", Side.PARTY, new Cell(12, 9)),
            creature("further-south", Side.PARTY, new Cell(12, 11))
        };

        assertThat(deeds(turn(dragonborn(40, sword(20)).extraAttacks(1), around))).containsExactly(SWORD, SWORD);
    }

    private static Feature steadyAim() {
        return new Feature() {
            @Override
            public String id() {
                return "steady-aim";
            }

            @Override
            public boolean steadyAim() {
                return true;
            }
        };
    }

    private static AttackProfile rapier() {
        return SureBlow.even(AC, SWORD, AttackKind.MELEE, 20, DamageType.PIERCING).finesse(true).reachFt(5).build();
    }

    /** A rogue's one attack carries its Sneak Attack, which the breath does not: 13.5 of the attack against 12 of the breath. */
    @Test
    void theSneakAttackOfTheOneAttackCountsForTheAttackAndSteadyAimIsStillTaken() {
        CombatantSpec.Builder rogue = dragonborn(16, rapier())
                .features(List.of(FeatureFactory.shared(steadyAim()), () -> new SneakAttackFeature(2)));

        assertThat(deeds(turn(rogue, goblin("a", EAST)))).containsExactly("Steady Aim", SWORD);
    }

    @Test
    void noSteadyAimIsTakenOnATurnOfABreath() {
        CombatantSpec.Builder rogue = dragonborn(16, rapier()).features(List.of(FeatureFactory.shared(steadyAim())));

        assertThat(deeds(turn(rogue, goblin("a", EAST)))).singleElement().asString().startsWith("Breath Weapon");
    }

    /** The same attack without the Sneak Attack is worth 10, and the breath of 12 takes its place. */
    @Test
    void withoutASneakAttackTheSameBreathTakesTheAttacksPlace() {
        assertThat(deeds(turn(dragonborn(16, sword(20)), goblin("a", EAST)))).singleElement().asString().startsWith("Breath Weapon");
    }

    @Test
    void aStrikeOfAMonkStillFollowsTheBreath() {
        Feature strikes = new Feature() {
            @Override
            public String id() {
                return "a-strike-more";
            }

            @Override
            public int bonusAttackActions(Combatant self) {
                return 1;
            }
        };
        CombatantSpec.Builder monk = dragonborn(16, sword(20)).features(List.of(FeatureFactory.shared(strikes)));

        List<String> did = deeds(turn(monk, goblin("a", EAST)));

        assertThat(did).hasSize(2);
        assertThat(did.get(0)).startsWith("Breath Weapon");
        assertThat(did.get(1)).isEqualTo(SWORD);
    }

    private static CombatantSpec.Builder caster(int breathDamage, SpellcastingSpec casting) {
        return dragonborn(breathDamage, sword(2))
                .attacks(List.of())
                .spellcasting(casting);
    }

    private static Spell bolt(int level, int damage) {
        return new Spell("bolt", BOLT, level, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, casterLevel) -> Dice.of(0, 1, damage), DamageType.FORCE));
    }

    private static List<String> casterTurn(int breathDamage, Spell spell) {
        boolean cantrip = spell.level() == 0;
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA,
                cantrip ? List.of() : List.of(new SpellcastingSpec.Slot(spell.level(), 2)),
                cantrip ? List.of(spell) : List.of(), cantrip ? List.of() : List.of(spell), false);
        return deeds(turn(caster(breathDamage, casting), goblin("a", EAST)));
    }

    @Test
    void aCantripGivesWayToABreathThatDoesMore() {
        assertThat(casterTurn(40, bolt(0, 30))).singleElement().asString().startsWith("Breath Weapon");
    }

    @Test
    void aCantripThatDoesMoreThanTheBreathIsCast() {
        assertThat(casterTurn(8, bolt(0, 30))).containsExactly(BOLT);
    }

    @Test
    void aSpellThatTakesASlotIsNeverGivenUpForABreath() {
        assertThat(casterTurn(200, bolt(1, 30))).containsExactly(BOLT);
    }

    /** 40 ft away the sword is out of reach even after a walk, and the Cone is not. */
    @Test
    void whatItCannotAttackItWalksUpToAndBreathesOnInsteadOfDashing() {
        EventLog log = turn(dragonborn(8, sword(20)), goblin("a", new Cell(18, 10)));

        assertThat(deeds(log)).singleElement().asString().startsWith("Breath Weapon");
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(log.of(CombatEvent.Move.class)).isNotEmpty();
    }

    /** Without a breath left the same creature Dashes: it is the breath that keeps it from it above. */
    @Test
    void withNoBreathLeftItDashes() {
        CombatantSpec.Builder spent = dragonborn(8, sword(20))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.BREATH_WEAPON, 0)));

        EventLog log = turn(spent, goblin("a", new Cell(18, 10)));

        assertThat(deeds(log)).isEmpty();
        assertThat(log.of(CombatEvent.Dash.class)).isNotEmpty();
    }
}
