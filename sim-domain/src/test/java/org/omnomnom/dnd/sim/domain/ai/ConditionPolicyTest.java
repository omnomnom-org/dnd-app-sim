package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.Rider.Until;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.ConditionChange;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AuraOfProtectionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.MartialArtsFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SelfRestorationFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.testsupport.HalfSaves;

/**
 * What the policy does about conditions: a creature stands up first, breaks free only when it could do nothing else,
 * heals nobody who cannot be healed, and uses an action that only frightens or poisons when that is worth more than
 * its attacks. Damage is a flat amount and an attack is expected to hit half the time, so what is compared is exact.
 */
class ConditionPolicyTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#even} hits it half the time. */
    private static final int AC = 15;
    private static final Grid OPEN = Grid.open(30, 20);
    private static final TurnPolicy POLICY = HalfSaves.told(TacticalPolicy.DEFAULT);
    private static final String HERO = "hero";
    private static final String BEAST = "beast";
    private static final String ROAR = "Roar";
    private static final int STURDY = 1000;
    private static final int FAILS = -50;

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    private static AttackProfile melee(String name, int reachFt, int damage) {
        return SureBlow.even(AC, name, AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(reachFt).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, AttackProfile... attacks) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, STURDY).position(at).attacks(List.of(attacks))
                .saveBonuses(Map.of(Ability.WIS, FAILS));
    }

    /** One round in which only {@code active} does anything. */
    private static EventLog roundOf(Combatant active, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(active));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, all, new LabeledRandom(7)).policyFor(c -> c == active ? POLICY : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    private static EffectSpec grip(int escapeDc) {
        return EffectSpec.of(BEAST, "Bite", Ending.OPEN, Condition.GRAPPLED, Condition.RESTRAINED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(escapeDc, false, 15, 1, null)));
    }

    // ---- standing up -------------------------------------------------------------------------------

    @Test
    void aProneCreatureStandsUpFirstAndGoesOnWithTheMovementLeft() {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Sword", 5, 10)).build());
        hero.applyEffect(EffectSpec.of(BEAST, "Bite", Ending.OPEN, Condition.PRONE));
        // Three steps bring it beside the first; the second is five away, out of its reach this turn.
        EventLog log = roundOf(hero, new Combatant(spec(BEAST, Side.ENEMY, at(9, 5)).build()));
        assertThat(log.of(ConditionChange.class)).containsExactly(ConditionChange.lost(HERO, Condition.PRONE, BEAST, ConditionChange.STOOD_UP));
        assertThat(log.of(CombatEvent.Move.class)).singleElement().satisfies(m -> assertThat(m.costFt()).isEqualTo(15));
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
        assertThat(log.events().indexOf(log.of(ConditionChange.class).get(0))).isLessThan(log.events().indexOf(log.of(CombatEvent.Move.class).get(0)));

        Combatant farther = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Sword", 5, 10)).build());
        farther.applyEffect(EffectSpec.of(BEAST, "Bite", Ending.OPEN, Condition.PRONE));
        assertThat(roundOf(farther, new Combatant(spec(BEAST, Side.ENEMY, at(10, 5)).build())).of(CombatEvent.Attack.class)).isEmpty();
    }

    @Test
    void aCreatureKnockedDownOnItsWalkStandsUpAgainWhenItHasTheMovement() {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Sword", 5, 10)).build());
        AttackProfile hook = SureBlow.even(AC, "Hook", AttackKind.MELEE, 1, DamageType.SLASHING).reachFt(5)
                .onHit(Rider.of(Condition.PRONE, Until.OPEN)).build();
        // The guard is held until damaged, so the hero goes for the other one and takes the guard's strike on the way.
        Combatant guard = new Combatant(spec("guard", Side.ENEMY, at(4, 5), hook).build());
        guard.applyEffect(EffectSpec.of("wizard", "Fear", Ending.OPEN, Condition.CHARMED));
        Combatant prey = new Combatant(CombatantSpec.builder("prey", "prey", Side.ENEMY, 5, AbilityScores.allTens(), AC, 5).position(at(8, 5)).build());
        EventLog log = roundOf(hero, guard, prey);
        assertThat(log.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(log.of(ConditionChange.class)).containsExactly(
                ConditionChange.gained(HERO, Condition.PRONE, "guard", "Hook"),
                ConditionChange.lost(HERO, Condition.PRONE, "guard", ConditionChange.STOOD_UP));
        assertThat(hero.position()).isEqualTo(at(5, 5));
    }

    /** Something keeps the creature Prone, as Hideous Laughter does: it cannot stand up, and does not crawl. */
    private static Combatant keptProne(CombatantSpec spec) {
        Combatant c = new Combatant(spec);
        c.applyEffect(EffectSpec.of("wizard", "Laughter", new Ending.Rounds(5), Condition.PRONE));
        return c;
    }

    @Test
    void aCreatureThatCannotStandUpDoesNotDash() {
        CombatantSpec slowFoe = spec(BEAST, Side.ENEMY, at(25, 5), melee("Slam", 5, 5)).speedFt(5).build();
        CombatantSpec hero = spec(HERO, Side.PARTY, at(5, 5), melee("Sword", 5, 10)).build();
        assertThat(roundOf(new Combatant(hero), new Combatant(slowFoe)).of(CombatEvent.Dash.class)).hasSize(1);

        EventLog log = roundOf(keptProne(hero), new Combatant(slowFoe));
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    /**
     * With a stat block's routine, which attacks the one opponent it was planned for or nobody. On its feet the creature
     * walks over and finishes the frail one off; kept Prone it does not plan with movement it cannot use.
     */
    @Test
    void aCreatureThatCannotStandUpAttacksWhomItReachesFromWhereItLies() {
        AttackProfile claw = melee("Claw", 5, 10);
        CombatantSpec beast = spec(BEAST, Side.ENEMY, at(5, 5), claw)
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(claw)))))).build();
        Combatant sturdy = new Combatant(spec("sturdy", Side.PARTY, at(6, 5)).build());
        CombatantSpec frail = CombatantSpec.builder("frail", "frail", Side.PARTY, 5, AbilityScores.allTens(), AC, 5).position(at(5, 8)).build();
        assertThat(roundOf(new Combatant(beast), sturdy, new Combatant(frail)).of(CombatEvent.Attack.class))
                .extracting(CombatEvent.Attack::target).containsExactly("frail");
        assertThat(roundOf(keptProne(beast), sturdy, new Combatant(frail)).of(CombatEvent.Attack.class))
                .extracting(CombatEvent.Attack::target).containsExactly("sturdy");
    }

    // ---- an action or a Bonus Action, not both ----------------------------------------------------------

    /** The dretch's Fetid Cloud: "the creature can take either an action or a Bonus Action on its turn, not both". */
    private static Combatant inTheCloud(boolean inIt, Combatant c) {
        if (inIt) {
            c.applyEffect(EffectSpec.of(BEAST, "Fetid Cloud", Ending.OPEN, Condition.POISONED).limiting(Limits.NONE.withActionOrBonus()));
        }
        return c;
    }

    private static Combatant foeAt(int x) {
        return new Combatant(spec(BEAST, Side.ENEMY, at(x, 5), melee("Claw", 5, 5)).build());
    }

    private static Combatant withHitPoints(String id, int x, int hp) {
        Combatant c = new Combatant(spec(id, Side.PARTY, at(x, 5)).build());
        CombatantTestAccess.setHp(c, hp);
        return c;
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aRangerWithOneOfTheTwoAttacksAndDoesNotMark(boolean oneOfTheTwo) {
        Combatant ranger = inTheCloud(oneOfTheTwo, new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Sword", 5, 10))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(SpellCatalog.HUNTERS_MARK), false))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, 2))).build()));
        EventLog log = roundOf(ranger, foeAt(6));
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
        assertThat(log.of(CombatEvent.Marked.class)).hasSize(oneOfTheTwo ? 0 : 1);
        assertThat(ranger.resourceCount(ResourceIds.HUNTERS_MARK)).isEqualTo(oneOfTheTwo ? 2 : 1);
    }

    /** Lay on Hands and Healing Word, on an ally that is hurt and on one at 0 Hit Points: only the fallen is worth the action. */
    @ParameterizedTest
    @CsvSource({"true, true, 0", "true, true, 100", "true, false, 0", "true, false, 100",
        "false, true, 0", "false, true, 100", "false, false, 0", "false, false, 100"})
    void aHealAsABonusActionIsWorthTheActionForAFallenAllyOnly(boolean oneOfTheTwo, boolean hands, int alliesHp) {
        CombatantSpec.Builder build = spec(HERO, Side.PARTY, at(5, 5), melee("Mace", 5, 10));
        if (hands) {
            build.resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 50)));
        } else {
            build.spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(),
                    List.of(SpellCatalog.HEALING_WORD), false));
        }
        Combatant ally = withHitPoints("ally", 4, alliesHp);
        EventLog log = roundOf(inTheCloud(oneOfTheTwo, new Combatant(build.build())), ally, foeAt(6));
        boolean fallen = alliesHp == 0;
        assertThat(ally.hp() > alliesHp).as("healed").isEqualTo(fallen || !oneOfTheTwo);
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(fallen && oneOfTheTwo ? 0 : 1);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aHurtCreatureWithOneOfTheTwoAttacksRatherThanHealItself(boolean oneOfTheTwo) {
        Combatant paladin = inTheCloud(oneOfTheTwo, new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Mace", 5, 10))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 50))).build()));
        CombatantTestAccess.setHp(paladin, 100);
        EventLog log = roundOf(paladin, foeAt(6));
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
        assertThat(paladin.hp()).isEqualTo(oneOfTheTwo ? 100 : 150);
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aSorcererWithOneOfTheTwoCastsItsSpellWithItsAction(boolean oneOfTheTwo) {
        Combatant sorcerer = inTheCloud(oneOfTheTwo, new Combatant(spec(HERO, Side.PARTY, at(5, 5))
                .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(3, 2)), List.of(SpellCatalog.FIRE_BOLT),
                        List.of(SpellCatalog.FIREBALL), false))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.SORCERY, 6))).build()));
        EventLog log = roundOf(sorcerer, foeAt(12));
        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell)
                .containsExactlyElementsOf(oneOfTheTwo ? List.of("Fireball") : List.of("Fireball", "Fire Bolt"));
        assertThat(sorcerer.resourceCount(ResourceIds.SORCERY)).isEqualTo(oneOfTheTwo ? 6 : 6 - ResourceIds.QUICKENED_SPELL_COST);
    }

    /**
     * A Bonus Action is still there for a creature whose action had no use, and gone for one that has attacked. (At 30 ft
     * it can neither strike nor Dash: the hero would walk up to it.)
     */
    @ParameterizedTest
    @CsvSource({"true, 6, false", "true, 11, true", "false, 6, true", "false, 11, true"})
    void aMonsterMoansWhenItsActionHadNoUse(boolean oneOfTheTwo, int heroAt, boolean moans) {
        SaveAction moan = roar(Cost.BONUS_ACTION, null, Rider.of(Condition.FRIGHTENED, Until.START_OF_SOURCE_TURN));
        Combatant cloaker = inTheCloud(oneOfTheTwo, new Combatant(
                spec("cloaker", Side.ENEMY, at(5, 5), melee("Tail", 5, 10)).speedFt(5).saveActions(List.of(moan)).build()));
        EventLog log = roundOf(cloaker, threatening(HERO, at(heroAt, 5)));
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(heroAt == 6 ? 1 : 0);
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(moans ? 1 : 0);
    }

    /** The same for a heal, which it did not take instead of its action while there might have been a use for that. */
    @ParameterizedTest
    @CsvSource({"true, 6, false", "true, 11, true", "false, 6, true", "false, 11, true"})
    void aHealIsAskedForOnceMoreAfterAnActionThatHadNoUse(boolean oneOfTheTwo, int x, boolean heals) {
        for (boolean hands : new boolean[] {true, false}) {
            CombatantSpec.Builder build = spec(HERO, Side.PARTY, at(5, 5), melee("Mace", 5, 10)).speedFt(5);
            if (hands) {
                build.resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 50)));
            } else {
                build.spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(),
                        List.of(SpellCatalog.HEALING_WORD), false));
            }
            Combatant healer = inTheCloud(oneOfTheTwo, new Combatant(build.build()));
            // The hands heal the hurt healer itself: it has walked out of touch of its ally.
            CombatantTestAccess.setHp(healer, 100);
            Combatant ally = withHitPoints("ally", 4, hands ? 200 : 90);
            EventLog log = roundOf(healer, ally, foeAt(x));
            assertThat(hands ? healer.hp() > 100 : ally.hp() > 90).as("healed, hands: %s", hands).isEqualTo(heals);
            assertThat(log.of(CombatEvent.Attack.class)).hasSize(x == 6 ? 1 : 0);
        }
    }

    /** Rage costs its Bonus Action: it is worth less than the action, and more than nothing. */
    @ParameterizedTest
    @CsvSource({"true, 6, false", "true, 11, true", "false, 6, true", "false, 11, true"})
    void aBarbarianWithOneOfTheTwoRagesOnlyWhenItsActionHadNoUse(boolean oneOfTheTwo, int x, boolean rages) {
        Combatant barbarian = inTheCloud(oneOfTheTwo, new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Axe", 5, 10)).speedFt(5)
                .features(List.of(() -> new RageFeature(2, false))).resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, 3))).build()));
        EventLog log = roundOf(barbarian, foeAt(x));
        assertThat(barbarian.resourceCount(ResourceIds.RAGE)).isEqualTo(rages ? 2 : 3);
        assertThat(((RageFeature) barbarian.features().get(0)).isRaging()).isEqualTo(rages);
        assertThat(log.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::damage)
                .containsExactlyElementsOf(x == 11 ? List.of() : List.of(rages ? 12 : 10));
    }

    // ---- breaking free -----------------------------------------------------------------------------

    @Test
    void aHeldCreatureThatCanAttackFromWhereItIsAttacksAndStaysHeld() {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Sword", 5, 10)).build());
        hero.applyEffect(grip(2));
        EventLog log = roundOf(hero, new Combatant(spec(BEAST, Side.ENEMY, at(6, 5)).build()));
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
        assertThat(log.of(CombatEvent.AbilityUse.class)).isEmpty();
        assertThat(hero.isHeld()).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"2, true", "40, false"})
    void aHeldCreatureThatCanReachNobodyTriesToBreakFreeAndThenClosesIn(int escapeDc, boolean getsFree) {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Sword", 5, 10)).build());
        hero.applyEffect(grip(escapeDc));
        hero.applyEffect(EffectSpec.of(BEAST, "Tail", Ending.OPEN, Condition.PRONE));
        EventLog log = roundOf(hero, new Combatant(spec(BEAST, Side.ENEMY, at(8, 5)).build()));
        assertThat(log.of(CombatEvent.AbilityUse.class)).containsExactly(CombatEvent.AbilityUse.harmless(HERO, "Escape", "action"));
        assertThat(log.of(CombatEvent.Attack.class)).isEmpty();
        assertThat(log.of(CombatEvent.Dash.class)).isEmpty();
        assertThat(hero.isHeld()).isEqualTo(!getsFree);
        assertThat(hero.hasCondition(Condition.PRONE)).isEqualTo(!getsFree);
        assertThat(hero.position()).isEqualTo(at(getsFree ? 7 : 5, 5));
    }

    // ---- a routine and what it holds ----------------------------------------------------------------

    @Test
    void theAttackAHeldCreatureIsSparedGoesToSomebodyElseOrIsLost() {
        AttackProfile bite = SureBlow.even(AC, "Bite", AttackKind.MELEE, 30, DamageType.PIERCING).reachFt(10)
                .onHit(new Rider(Set.of(Condition.GRAPPLED), Until.OPEN, null,
                        Limits.NONE.withHold(new Limits.Hold(17, false, 10, 1, "Tail")), null, false)).build();
        AttackProfile tail = melee("Tail", 15, 20);
        AttackRoutine both = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(bite)), new AttackRoutine.Slot(List.of(tail))));
        CombatantSpec.Builder rex = spec(BEAST, Side.ENEMY, at(10, 10), bite, tail).routines(List.of(both)).extraAttacks(1);

        Combatant alone = new Combatant(spec(HERO, Side.PARTY, at(11, 10)).build());
        assertThat(roundOf(new Combatant(rex.build()), alone).of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::weapon).containsExactly("Bite");

        Combatant bitten = new Combatant(spec(HERO, Side.PARTY, at(11, 10), melee("Sword", 5, 50)).build());
        Combatant beside = new Combatant(spec("beside", Side.PARTY, at(12, 10)).build());
        assertThat(roundOf(new Combatant(rex.build()), bitten, beside).of(CombatEvent.Attack.class))
                .extracting(a -> a.weapon() + " on " + a.target()).containsExactly("Bite on hero", "Tail on beside");
    }

    // ---- healing -----------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(ints = {10, 0})
    void aHealerPassesOverWhoCannotRegainHitPoints(int hitPointsLeft) {
        Combatant cleric = new Combatant(spec("cleric", Side.PARTY, at(5, 5))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(), List.of(SpellCatalog.HEALING_WORD), false))
                .build());
        Combatant stung = new Combatant(spec("stung", Side.PARTY, at(6, 5)).build());
        Combatant hurt = new Combatant(spec("hurt", Side.PARTY, at(7, 5)).build());
        CombatantTestAccess.setHp(stung, hitPointsLeft);
        CombatantTestAccess.setHp(hurt, 100);
        stung.applyEffect(EffectSpec.of(BEAST, "Sting", Ending.OPEN, Condition.POISONED).limiting(Limits.NONE.withoutHealing()));
        EventLog log = roundOf(cleric, stung, hurt, new Combatant(spec(BEAST, Side.ENEMY, at(20, 5)).build()));
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(stung.hp()).isEqualTo(hitPointsLeft);
        assertThat(hurt.hp()).isGreaterThan(100);
    }

    // ---- what a failed save is worth ------------------------------------------------------------------

    private static SaveAction roar(Cost cost, Dice damage, Rider... riders) {
        return new SaveAction(ROAR, cost, new Area.Emanation(30), Ability.WIS, 15, damage, damage == null ? null : DamageType.THUNDER, List.of(),
                false, false, new SaveAction.Usage.AtWill(), List.of(riders), null, null);
    }

    /** A hero whose axe deals 50 six times in ten: its turn is worth 30. */
    private static Combatant threatening(String id, Cell at, Condition... immunities) {
        return new Combatant(spec(id, Side.PARTY, at, melee("Axe", 5, 50)).conditionImmunities(Set.of(immunities)).build());
    }

    /** Whether a beast with a claw for this much damage, expected to hit half the time, roars instead. */
    private static boolean roars(int claw, SaveAction roar, Combatant... heroes) {
        Combatant beast = new Combatant(spec(BEAST, Side.ENEMY, at(10, 10), melee("Claw", 5, claw)).saveActions(List.of(roar)).build());
        EventLog log = roundOf(beast, heroes);
        boolean roared = !log.of(CombatEvent.AbilityUse.class).isEmpty();
        assertThat(log.of(CombatEvent.Attack.class).isEmpty()).as("one or the other").isEqualTo(roared);
        return roared;
    }

    /**
     * Half the time the save fails; the effect lasts one turn or counts as two; it is worth all of the 30 the hero is
     * expected to deal, or two fifths of it. The beast roars when that is strictly more than half its claw.
     */
    @ParameterizedTest
    @CsvSource({
        "FRIGHTENED, START_OF_SOURCE_TURN, 12", "POISONED, END_OF_TARGET_TURN, 12", "BLINDED, END_OF_SOURCE_TURN, 12",
        "RESTRAINED, MINUTE, 24",
        "INCAPACITATED, START_OF_SOURCE_TURN, 30", "PARALYZED, MINUTE, 60", "STUNNED, END_OF_SOURCE_TURN, 30"
    })
    void anActionThatOnlyHindersIsUsedWhenItIsWorthMoreThanTheAttacks(Condition condition, Until until, int clawWorthTheSame) {
        SaveAction roar = roar(Cost.ACTION, null, Rider.of(condition, until));
        assertThat(roars(clawWorthTheSame, roar, threatening(HERO, at(11, 10)))).isFalse();
        assertThat(roars(clawWorthTheSame - 1, roar, threatening(HERO, at(11, 10)))).isTrue();
    }

    /** Whoever lies Prone stands up before it attacks, so a roar that only knocks down takes nothing from anybody's turn. */
    @Test
    void anActionThatOnlyKnocksDownIsWorthLessThanAnyClaw() {
        assertThat(roars(1, roar(Cost.ACTION, null, Rider.of(Condition.PRONE, Until.OPEN)), threatening(HERO, at(11, 10)))).isFalse();
    }

    private static SaveAction weakeningBreath(Dice offDamage) {
        return roar(Cost.ACTION, null, new Rider(Set.of(), Until.MINUTE, null,
                Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, true, offDamage)), null, false));
    }

    /**
     * Half the time the save fails, and the breath counts for two turns. Of each attack of a hero, which hits six times in ten, it
     * takes two fifths of the 40 when that one strikes with Strength, and what comes off its damage roll, which is 5 on average.
     */
    @ParameterizedTest
    @CsvSource({
        "MELEE, 1d9, 0, 26", "MELEE, 1d9, 1, 51", "MELEE, , 1, 39", "RANGED, 1d9, 0, 6", "RANGED, 1d9, 1, 12"
    })
    void aBreathThatWeakensIsWorthTheStrengthAndTheDamageItTakes(AttackKind kind, String dice, int extraAttacks, int clawWorthMore) {
        SaveAction breath = weakeningBreath(dice == null ? null : Dice.of(1, 9));
        AttackProfile weapon = AttackProfile.builder("Weapon", kind, 5, Dice.of(0, 1, 40), DamageType.SLASHING).rangeFt(60).build();
        Supplier<Combatant> hero = () -> new Combatant(spec(HERO, Side.PARTY, at(11, 10), weapon).extraAttacks(extraAttacks).build());
        assertThat(roars(clawWorthMore, breath, hero.get())).isFalse();
        assertThat(roars(clawWorthMore - 1, breath, hero.get())).isTrue();
    }

    /** Neither does it to an archer that loses nothing but its Strength, nor to one with nothing to attack with. */
    @Test
    void aBreathThatWeakensIsWorthNothingAgainstWhomItTakesNothingFrom() {
        AttackProfile bow = AttackProfile.builder("Bow", AttackKind.RANGED, 5, Dice.of(0, 1, 40), DamageType.PIERCING).rangeFt(60).build();
        assertThat(roars(1, weakeningBreath(null), new Combatant(spec(HERO, Side.PARTY, at(11, 10), bow).build()))).isFalse();
        assertThat(roars(1, weakeningBreath(Dice.of(1, 9)), new Combatant(spec(HERO, Side.PARTY, at(11, 10)).build()))).isFalse();
    }

    /** The 5 that come off each damage roll come off a monk's strikes as well, one or two for its Bonus Action: 6 for two rolls, 9 for three. */
    @ParameterizedTest
    @CsvSource({"0, 0, 6", "1, 0, 12", "1, 5, 18"})
    void aBreathThatWeakensTakesFromEachStrikeOfAMonk(int strikes, int focus, int clawWorthMore) {
        Supplier<Combatant> monk = () -> {
            CombatantSpec.Builder spec = spec(HERO, Side.PARTY, at(11, 10), melee("Fist", 5, 40)).resources(List.of(ResourceSpec.longRest(ResourceIds.FOCUS, focus)));
            return new Combatant((strikes == 0 ? spec : spec.features(List.of(() -> new MartialArtsFeature(2)))).build());
        };
        SaveAction breath = roar(Cost.ACTION, null, new Rider(Set.of(), Until.MINUTE, null,
                Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, false, Dice.of(1, 9))), null, false));
        assertThat(roars(clawWorthMore, breath, monk.get())).isFalse();
        assertThat(roars(clawWorthMore - 1, breath, monk.get())).isTrue();
    }

    // ---- against heroes that fear nothing ---------------------------------------------------------------

    private static final Rider FLIGHT =
            new Rider(Set.of(Condition.FRIGHTENED), Until.MINUTE, null, Limits.NONE.compelling(Limits.Compulsion.FLIGHT), null, false);

    /** The hero of 30 a turn, with these features and one use of a Rage. */
    private static Combatant braving(int rages, Feature... features) {
        CombatantSpec.Builder hero = spec(HERO, Side.PARTY, at(11, 10), melee("Axe", 5, 50)).resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, rages)));
        return new Combatant(hero.features(List.of(features).stream().map(FeatureFactory::shared).toList()).build());
    }

    /** It will rage on its turn before it could run, so a fright takes nothing from it; one that has no Rage left loses its turns like anybody. */
    @Test
    void nothingIsGainedOnABarbarianThatWillRage() {
        SaveAction terror = roar(Cost.ACTION, null, FLIGHT);
        assertThat(roars(1, terror, braving(1, new RageFeature(0, true, true)))).isFalse();
        assertThat(roars(1, terror, braving(1, new RageFeature(0, true, false)))).as("any other Rage").isTrue();
        assertThat(roars(1, terror, braving(0, new RageFeature(0, true, true)))).as("none left").isTrue();
        // What comes with the fright and is no part of it is worth what it is worth alone.
        SaveAction command = roar(Cost.ACTION, null, new Rider(Set.of(Condition.FRIGHTENED, Condition.INCAPACITATED), Until.START_OF_SOURCE_TURN, null, Limits.NONE, null, false));
        assertThat(roars(29, command, braving(1, new RageFeature(0, true, true)))).isTrue();
        assertThat(roars(30, command, braving(1, new RageFeature(0, true, true)))).isFalse();
    }

    /** In the aura nobody is worth a roar; two cells farther off somebody is. */
    @Test
    void nothingIsGainedOnWhoeverStandsInTheAura() {
        SaveAction terror = roar(Cost.ACTION, null, FLIGHT);
        Feature aura = new AuraOfProtectionFeature(Set.of(Condition.FRIGHTENED));
        assertThat(roars(1, terror, braving(0, aura), threatening("second", at(12, 11)))).isFalse();
        assertThat(roars(1, terror, braving(0, aura), threatening("second", at(14, 11)))).isTrue();
        assertThat(roars(1, terror, braving(0, new AuraOfProtectionFeature()), threatening("second", at(12, 11)))).isTrue();
    }

    /** A monk takes a fright off itself at the end of the first turn that it costs it, and what lasts no longer than that is worth the same. */
    @ParameterizedTest
    @CsvSource({"FRIGHTENED, MINUTE, 12, 24", "POISONED, OPEN, 12, 24", "RESTRAINED, MINUTE, 24, 24", "FRIGHTENED, START_OF_SOURCE_TURN, 12, 12"})
    void aConditionThatAMonkTakesOffItselfCostsItOneTurn(Condition condition, Until until, int ofAMonk, int ofAnybody) {
        SaveAction roar = roar(Cost.ACTION, null, Rider.of(condition, until));
        assertThat(roars(ofAMonk, roar, braving(0, new SelfRestorationFeature()))).isFalse();
        assertThat(roars(ofAMonk - 1, roar, braving(0, new SelfRestorationFeature()))).isTrue();
        assertThat(roars(ofAnybody, roar, braving(0))).isFalse();
        assertThat(roars(ofAnybody - 1, roar, braving(0))).isTrue();
    }

    @Test
    void everyCreatureCaughtCountsAndSoDoesTheDamage() {
        SaveAction roar = roar(Cost.ACTION, null, Rider.of(Condition.FRIGHTENED, Until.START_OF_SOURCE_TURN));
        assertThat(roars(23, roar, threatening(HERO, at(11, 10)), threatening("second", at(9, 10)))).isTrue();
        assertThat(roars(24, roar, threatening(HERO, at(11, 10)), threatening("second", at(9, 10)))).isFalse();
        SaveAction thunder = roar(Cost.ACTION, Dice.of(0, 1, 10), Rider.of(Condition.FRIGHTENED, Until.START_OF_SOURCE_TURN));
        assertThat(roars(21, thunder, threatening(HERO, at(11, 10)))).isTrue();
        assertThat(roars(22, thunder, threatening(HERO, at(11, 10)))).isFalse();
    }

    @Test
    void nothingIsGainedOnACreatureThatHasTheConditionOrIsImmuneToIt() {
        SaveAction roar = roar(Cost.ACTION, null, Rider.of(Condition.FRIGHTENED, Until.START_OF_SOURCE_TURN));
        assertThat(roars(1, roar, threatening(HERO, at(11, 10), Condition.FRIGHTENED))).isFalse();
        Combatant frightened = threatening(HERO, at(11, 10));
        frightened.addCondition(Condition.FRIGHTENED);
        assertThat(roars(1, roar, frightened)).isFalse();
        // Nor on one that cannot act as it is.
        Combatant stunned = threatening(HERO, at(11, 10));
        stunned.addCondition(Condition.STUNNED);
        assertThat(roars(1, roar, stunned)).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = Cost.class, mode = EnumSource.Mode.EXCLUDE, names = "NOTHING")
    void anActionThatWouldDoNothingNewIsNotUsedForWantOfABetter(Cost cost) {
        SaveAction roar = roar(cost, null, Rider.of(Condition.FRIGHTENED, Until.MINUTE));
        for (boolean frightened : new boolean[] {false, true}) {
            CombatantSpec.Builder beast = spec(BEAST, Side.ENEMY, at(10, 10));
            if (cost == Cost.LEGENDARY) {
                beast.legendaryActions(1).legendaryOptions(List.of(LegendaryOption.of(roar, false)));
            } else {
                beast.saveActions(List.of(roar));
            }
            Combatant hero = threatening(HERO, at(11, 10));
            if (frightened) {
                hero.addCondition(Condition.FRIGHTENED);
            }
            EventLog log = roundOf(new Combatant(beast.build()), hero);
            assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(frightened ? 0 : 1);
        }
    }

    // ---- waking an ally --------------------------------------------------------------------------------

    private static final String WAKE = "Wake";

    private static EffectSpec sleep() {
        return EffectSpec.of(BEAST, "Sleep Breath", Ending.OPEN, Condition.UNCONSCIOUS)
                .limiting(Limits.NONE.endingOnDamage().endingOn(Limits.EndedBy.WAKING));
    }

    private static Combatant asleep(String id, Cell at, int damage) {
        Combatant ally = new Combatant(spec(id, Side.PARTY, at, melee("Sword", 5, damage)).build());
        ally.applyEffect(sleep());
        return ally;
    }

    /** A sleeper is worth the action when its own attack is expected to do at least as much to whom the creature would go for. */
    @ParameterizedTest
    @CsvSource({"20, true", "19, false"})
    void aSleeperIsWokenWhenItIsWorthTheAction(int sleepersDamage, boolean woken) {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Axe", 5, 20)).build());
        Combatant sleeper = asleep("sleeper", at(4, 5), sleepersDamage);
        EventLog log = roundOf(hero, sleeper, new Combatant(spec(BEAST, Side.ENEMY, at(6, 5)).build()));
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(woken ? 1 : 0).allMatch(use -> use.ability().equals(WAKE));
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(woken ? 0 : 1);
        assertThat(sleeper.hasCondition(Condition.UNCONSCIOUS)).isNotEqualTo(woken);
    }

    /**
     * What counts is what each is expected to do to that opponent, by its bonus and the other's Armor Class: against 25 the axe
     * hits once in twenty and is worth 1, and a sword that hits six times in ten is worth 6.
     */
    @Test
    void aSleeperThatHitsWhereTheCreatureMissesIsWoken() {
        AttackProfile sword = AttackProfile.builder("Sword", AttackKind.MELEE, 16, Dice.of(0, 1, 10), DamageType.SLASHING).reachFt(5).build();
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Axe", 5, 20)).build());
        Combatant sleeper = new Combatant(spec("sleeper", Side.PARTY, at(4, 5), sword).build());
        sleeper.applyEffect(sleep());
        roundOf(hero, sleeper, new Combatant(CombatantSpec.builder(BEAST, BEAST, Side.ENEMY, 5, AbilityScores.allTens(), 25, STURDY).position(at(6, 5)).build()));
        assertThat(sleeper.hasCondition(Condition.UNCONSCIOUS)).isFalse();
    }

    private static Combatant sleepingCaster(int spellDamage) {
        Spell bolt = new Spell("bolt", "Bolt", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, spellDamage), DamageType.FIRE));
        Combatant caster = new Combatant(spec("caster", Side.PARTY, at(4, 5), melee("Dagger", 5, 2))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(bolt), List.of(), false)).build());
        caster.applyEffect(sleep());
        return caster;
    }

    /** A caster is worth the best damage spell it can cast, which hits nine times in twenty here; the axe is worth 10. */
    @ParameterizedTest
    @CsvSource({"23, true", "22, false"})
    void aSleepingCasterIsWorthItsSpell(int spellDamage, boolean woken) {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Axe", 5, 20)).build());
        Combatant caster = sleepingCaster(spellDamage);
        roundOf(hero, caster, new Combatant(spec(BEAST, Side.ENEMY, at(6, 5)).build()));
        assertThat(caster.hasCondition(Condition.UNCONSCIOUS)).isNotEqualTo(woken);
    }

    /** And of two sleepers it is the one to wake when its spell is worth more than the other's sword, 13.5 here against 12. */
    @Test
    void ofASwordAndABetterSpellTheSpellIsWoken() {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Axe", 5, 20)).build());
        Combatant sword = asleep("sword", at(4, 6), 24);
        Combatant caster = sleepingCaster(30);
        roundOf(hero, sword, caster, new Combatant(spec(BEAST, Side.ENEMY, at(6, 5)).build()));
        assertThat(caster.hasCondition(Condition.UNCONSCIOUS)).isFalse();
        assertThat(sword.hasCondition(Condition.UNCONSCIOUS)).isTrue();
    }

    /** A sleeper that the only opponent has charmed could do nothing to it: it sleeps on, and the creature attacks. */
    @Test
    void aSleeperCharmedByTheOpponentIsNotWoken() {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Axe", 5, 20)).build());
        Combatant sleeper = asleep("sleeper", at(4, 5), 100);
        sleeper.applyEffect(EffectSpec.of(BEAST, "Charm", Ending.OPEN, Condition.CHARMED));
        EventLog log = roundOf(hero, sleeper, new Combatant(spec(BEAST, Side.ENEMY, at(6, 5)).build()));
        assertThat(sleeper.hasCondition(Condition.UNCONSCIOUS)).isTrue();
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
    }

    /** Of two within reach the more dangerous; one farther off is left asleep, whatever it is worth. */
    @Test
    void theMostDangerousSleeperBesideTheCreatureIsWoken() {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Axe", 5, 12)).build());
        Combatant weaker = asleep("weaker", at(4, 5), 12);
        Combatant stronger = asleep("stronger", at(4, 6), 13);
        Combatant away = asleep("away", at(3, 5), 100);
        roundOf(hero, weaker, stronger, away, new Combatant(spec(BEAST, Side.ENEMY, at(6, 5)).build()));
        assertThat(stronger.hasCondition(Condition.UNCONSCIOUS)).isFalse();
        assertThat(weaker.hasCondition(Condition.UNCONSCIOUS)).isTrue();
        assertThat(away.hasCondition(Condition.UNCONSCIOUS)).isTrue();
    }

    /** One that has either an action or a Bonus Action has its action for this. */
    @Test
    void aCreatureWithOneOfTheTwoActionsWakesASleeperToo() {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Axe", 5, 20)).build());
        hero.applyEffect(EffectSpec.of(BEAST, "Slowing Breath", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
        Combatant sleeper = asleep("sleeper", at(4, 5), 20);
        roundOf(hero, sleeper, new Combatant(spec(BEAST, Side.ENEMY, at(6, 5)).build()));
        assertThat(sleeper.hasCondition(Condition.UNCONSCIOUS)).isFalse();
    }

    /** Whoever cast it: a fighter that is free leaves the better one beside it in the pattern, and attacks. */
    @ParameterizedTest
    @EnumSource(Side.class)
    void nobodySpendsItsActionOnAnAllyInAHypnoticPattern(Side casters) {
        Side others = casters == Side.PARTY ? Side.ENEMY : Side.PARTY;
        SpellcastingSpec casting = new SpellcastingSpec(
                Ability.INT, List.of(new SpellcastingSpec.Slot(3, 4)), List.of(), List.of(SpellCatalog.HYPNOTIC_PATTERN), false);
        Combatant caster = new Combatant(spec("caster", casters, at(9, 5)).spellcasting(casting).build());
        Combatant charmed = new Combatant(spec("charmed", others, at(16, 5), melee("Axe", 5, 100)).saveBonuses(Map.of(Ability.WIS, -1000)).build());
        Combatant free = new Combatant(spec("free", others, at(15, 5), melee("Knife", 5, 1)).saveBonuses(Map.of(Ability.WIS, 1000)).build());
        Map<Combatant, TurnPolicy> policies = Map.of(caster, turn -> turn.castSpell(SpellCatalog.HYPNOTIC_PATTERN, charmed), free, POLICY);
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(caster, charmed, free), new LabeledRandom(7))
                .policyFor(c -> policies.getOrDefault(c, TurnPolicy.IDLE)).sink(log).build();
        fight.runRound();
        fight.runRound();

        assertThat(charmed.heldUntilDamaged()).isTrue();
        assertThat(log.of(CombatEvent.AbilityUse.class)).isEmpty();
        assertThat(log.of(CombatEvent.Attack.class)).isNotEmpty().allMatch(attack -> attack.attacker().equals("free"));
    }

    // ---- charmed ---------------------------------------------------------------------------------------

    /** A charmed creature with nobody but its charmer to fight stays where it is and does nothing. */
    @Test
    void aCreatureCharmedByItsOnlyOpponentDoesNothing() {
        Combatant hero = new Combatant(spec(HERO, Side.PARTY, at(5, 5), melee("Axe", 5, 20)).build());
        hero.applyEffect(EffectSpec.of(BEAST, "Charm", Ending.OPEN, Condition.CHARMED));
        EventLog log = roundOf(hero, new Combatant(spec(BEAST, Side.ENEMY, at(9, 5)).build()));
        assertThat(log.of(CombatEvent.Attack.class)).isEmpty();
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }
}
