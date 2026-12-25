package org.omnomnom.dnd.sim.domain.content.feature;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.ActiveForm;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.TurnResources;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.feature.WildShapeFeature.BeastForm;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** Port of {@code sim/src/content/martial-features.spec.ts}. */
class ClassFeaturesTest {

    static final AttackProfile GREATAXE =
            AttackProfile.builder("Greataxe", AttackKind.MELEE, 5, Dice.of(1, 12, 3), DamageType.SLASHING).reachFt(5).build();
    static final AttackProfile RAPIER =
            AttackProfile.builder("Rapier", AttackKind.MELEE, 5, Dice.of(1, 8, 3), DamageType.PIERCING).reachFt(5).finesse(true).build();
    static final AttackProfile LONGBOW =
            AttackProfile.builder("Longbow", AttackKind.RANGED, 7, Dice.of(1, 8, 2), DamageType.PIERCING).rangeFt(150).build();
    static final AttackProfile THROWN_HANDAXE = thrown("Handaxe", Ability.STR, false);
    static final AttackProfile THROWN_JAVELIN = thrown("Javelin", Ability.STR, false);
    static final AttackProfile THROWN_DAGGER = thrown("Dagger", Ability.DEX, true);

    private static AttackProfile thrown(String name, Ability ability, boolean finesse) {
        return AttackProfile.builder(name, AttackKind.RANGED, 20, Dice.of(1, 6, 3), DamageType.PIERCING).rangeFt(20).rangeLongFt(60)
                .finesse(finesse).wielding(ability, AttackProfile.Hold.THROWN).build();
    }

    /** A rapier that says which ability it is swung with. */
    private static AttackProfile rapierWith(Ability ability) {
        return AttackProfile.builder("Rapier", AttackKind.MELEE, 5, Dice.of(1, 8, 3), DamageType.PIERCING).reachFt(5).finesse(true)
                .wielding(ability, AttackProfile.Hold.IN_HAND).build();
    }

    static CombatantSpec.Builder spec(String id) {
        return CombatantSpec.builder(id, id, Side.PARTY, 3, AbilityScores.of(16, 16, 14, 10, 10, 10), 15, 30);
    }

    static Combatant combatant(String id) {
        return new Combatant(spec(id).build());
    }

    static Combatant combatant(String id, UnaryOperator<CombatantSpec.Builder> f) {
        return new Combatant(f.apply(spec(id)).build());
    }

    static OnHitContext ctx(Combatant self, Combatant target, AttackProfile weapon) {
        return onTurn(CombatantTestAccess.freshTurn(), self, target, weapon);
    }

    static OnHitContext ctx(Combatant self, Combatant target, AttackProfile weapon, Advantage adv, boolean allyAdjacent) {
        return new OnHitContext(self, target, weapon, false, adv, allyAdjacent, false, CombatantTestAccess.freshTurn());
    }

    /** A hit made on this turn of the attacker's, of which a rider may spend something. */
    static OnHitContext onTurn(TurnResources turn, Combatant self, Combatant target, AttackProfile weapon) {
        return new OnHitContext(self, target, weapon, false, Advantage.NORMAL, false, false, turn);
    }

    // ---- Rage ----------------------------------------------------------------------------------

    @Test
    void rageStartsWhenAUseIsAvailableSpendingItAndNotTwice() {
        Combatant barb = combatant("barb", b -> b.resources(List.of(ResourceSpec.longRest("rage", 3))));
        RageFeature rage = new RageFeature(2, false);
        assertThat(rage.isRaging()).isFalse();
        assertThat(rage.startAsBonusAction(barb)).isTrue();
        assertThat(rage.isRaging()).isTrue();
        assertThat(barb.resourceCount("rage")).isEqualTo(2);
        assertThat(rage.startAsBonusAction(barb)).as("it is raging").isFalse();
        assertThat(barb.resourceCount("rage")).isEqualTo(2);
    }

    @Test
    void rageDoesNotActivateWithNoUsesLeft() {
        Combatant barb = combatant("barb", b -> b.resources(List.of(ResourceSpec.longRest("rage", 0))));
        RageFeature rage = new RageFeature(2, false);
        assertThat(rage.startAsBonusAction(barb)).isFalse();
        assertThat(rage.isRaging()).isFalse();
    }

    @Test
    void rageGrantsResistanceToBpsOnlyWhileRaging() {
        Combatant barb = combatant("barb", b -> b.resources(List.of(ResourceSpec.longRest("rage", 1))));
        RageFeature rage = new RageFeature(2, false);
        assertThat(rage.resistsDamage(barb, DamageType.SLASHING)).isFalse();
        rage.startAsBonusAction(barb);
        assertThat(rage.resistsDamage(barb, DamageType.SLASHING)).isTrue();
        assertThat(rage.resistsDamage(barb, DamageType.FIRE)).isFalse();
    }

    @Test
    void rageAddsDamageToMeleeHitsOnly() {
        Combatant barb = combatant("barb", b -> b.resources(List.of(ResourceSpec.longRest("rage", 1))));
        RageFeature rage = new RageFeature(2, false);
        rage.startAsBonusAction(barb);
        var extra = rage.onHit(ctx(barb, combatant("t"), GREATAXE));
        assertThat(extra).hasSize(1);
        assertThat(extra.get(0).type()).isEqualTo(DamageType.SLASHING);
        assertThat(extra.get(0).damage().bonus()).isEqualTo(2);
        assertThat(rage.onHit(ctx(barb, combatant("t"), LONGBOW))).isEmpty();
    }

    /** "When you make an attack using Strength-with either a weapon or an Unarmed Strike": it asks for the ability, not the reach. */
    @Test
    void rageAddsDamageToAnAttackUsingStrengthAlsoWhenTheWeaponIsThrown() {
        Combatant barb = combatant("barb", b -> b.resources(List.of(ResourceSpec.longRest("rage", 1))));
        RageFeature rage = new RageFeature(2, false);
        rage.startAsBonusAction(barb);
        assertThat(rage.onHit(ctx(barb, combatant("t"), THROWN_HANDAXE))).extracting(d -> d.damage().bonus()).containsExactly(2);
        assertThat(rage.onHit(ctx(barb, combatant("t"), rapierWith(Ability.STR)))).hasSize(1);
        assertThat(rage.onHit(ctx(barb, combatant("t"), rapierWith(Ability.DEX)))).isEmpty();
        assertThat(rage.onHit(ctx(barb, combatant("t"), THROWN_DAGGER))).isEmpty();
    }

    @ParameterizedTest(name = "{0}, Persistent Rage {1}")
    @CsvSource({"INCAPACITATED, false, false", "INCAPACITATED, true, true", "UNCONSCIOUS, false, false", "UNCONSCIOUS, true, false"})
    void rageEndsWithTheConditionTheSeedNames(Condition condition, boolean persistent, boolean goesOn) {
        Combatant barb = combatant("barb", b -> b.resources(List.of(ResourceSpec.longRest("rage", 3))));
        RageFeature rage = new RageFeature(2, persistent);
        rage.startAsBonusAction(barb);
        barb.addCondition(condition);
        rage.onIncapacitated(barb);
        assertThat(rage.isRaging()).isEqualTo(goesOn);
    }

    @Test
    void rageDoesNotLastFromOneFightToTheNext() {
        Combatant barb = combatant("barb", b -> b.resources(List.of(ResourceSpec.longRest("rage", 3)))
                .features(List.of(() -> new RageFeature(2, true))));
        RageFeature rage = (RageFeature) barb.features().get(0);
        rage.startAsBonusAction(barb);
        barb.leaveTheFight();
        assertThat(rage.isRaging()).isFalse();
    }

    // ---- Reckless Attack -----------------------------------------------------------------------

    @Test
    void recklessGivesAdvantageOnMeleeThenGrantsAttackersAdvantage() {
        RecklessAttackFeature r = new RecklessAttackFeature();
        assertThat(r.grantsAttackersAdvantage(null)).isFalse();
        var mods = r.outgoingAttack(combatant("b"), combatant("t"), GREATAXE);
        assertThat(mods.advantage()).isTrue();
        assertThat(r.grantsAttackersAdvantage(null)).isTrue();
    }

    @Test
    void recklessWindowClosesAtTheStartOfTheNextTurn() {
        RecklessAttackFeature r = new RecklessAttackFeature();
        r.outgoingAttack(combatant("b"), combatant("t"), GREATAXE);
        assertThat(r.grantsAttackersAdvantage(null)).isTrue();
        r.onTurnStart(null);
        assertThat(r.grantsAttackersAdvantage(null)).isFalse();
    }

    @Test
    void recklessDoesNothingOnRangedAttacks() {
        RecklessAttackFeature r = new RecklessAttackFeature();
        assertThat(r.outgoingAttack(combatant("b"), combatant("t"), LONGBOW).advantage()).isFalse();
        assertThat(r.grantsAttackersAdvantage(null)).isFalse();
    }

    /** "Doing so gives you Advantage on attack rolls using Strength": so for a handaxe that is thrown, and at the same price. */
    @Test
    void recklessIsForAttacksUsingStrengthInTheHandAndThrown() {
        RecklessAttackFeature r = new RecklessAttackFeature();
        assertThat(r.outgoingAttack(combatant("b"), combatant("t"), rapierWith(Ability.DEX)).advantage()).isFalse();
        assertThat(r.grantsAttackersAdvantage(null)).isFalse();
        assertThat(r.outgoingAttack(combatant("b"), combatant("t"), THROWN_HANDAXE).advantage()).isTrue();
        assertThat(r.grantsAttackersAdvantage(null)).isTrue();
    }

    // ---- Sneak Attack --------------------------------------------------------------------------

    @Test
    void sneakAttackTriggersOncePerTurnWithAdvantageOnAFinesseWeapon() {
        SneakAttackFeature s = new SneakAttackFeature(2);
        Combatant self = combatant("rogue");
        Combatant target = combatant("t");
        var first = s.onHit(ctx(self, target, RAPIER, Advantage.ADVANTAGE, false));
        assertThat(first).hasSize(1);
        assertThat(first.get(0).damage().count()).isEqualTo(2);
        assertThat(first.get(0).damage().sides()).isEqualTo(6);
        assertThat(s.onHit(ctx(self, target, RAPIER, Advantage.ADVANTAGE, false))).isEmpty();
        s.onAnyTurnStart();
        assertThat(s.onHit(ctx(self, target, RAPIER, Advantage.ADVANTAGE, false))).hasSize(1);
    }

    @Test
    void sneakAttackTriggersFromAnAdjacentAllyWithoutAdvantage() {
        assertThat(new SneakAttackFeature(2)
                        .onHit(ctx(combatant("r"), combatant("t"), RAPIER, Advantage.NORMAL, true)))
                .hasSize(1);
    }

    @Test
    void sneakAttackDoesNotTriggerAtDisadvantageEvenWithAnAdjacentAlly() {
        assertThat(new SneakAttackFeature(2)
                        .onHit(ctx(combatant("r"), combatant("t"), RAPIER, Advantage.DISADVANTAGE, true)))
                .isEmpty();
    }

    @Test
    void sneakAttackNeedsAdvantageOrAnAlly() {
        assertThat(new SneakAttackFeature(2).onHit(ctx(combatant("r"), combatant("t"), RAPIER))).isEmpty();
    }

    @Test
    void sneakAttackRequiresAFinesseOrRangedWeapon() {
        assertThat(new SneakAttackFeature(2)
                        .onHit(ctx(combatant("r"), combatant("t"), GREATAXE, Advantage.ADVANTAGE, false)))
                .isEmpty();
        assertThat(new SneakAttackFeature(2)
                        .onHit(ctx(combatant("r"), combatant("t"), LONGBOW, Advantage.ADVANTAGE, false)))
                .hasSize(1);
    }

    /** "The attack uses a Finesse or a Ranged weapon": to throw a javelin is a ranged attack with a Melee weapon. */
    @Test
    void sneakAttackIsForAThrownDaggerAndNotForAThrownJavelin() {
        assertThat(new SneakAttackFeature(2)
                        .onHit(ctx(combatant("r"), combatant("t"), THROWN_DAGGER, Advantage.ADVANTAGE, false)))
                .hasSize(1);
        assertThat(new SneakAttackFeature(2)
                        .onHit(ctx(combatant("r"), combatant("t"), THROWN_JAVELIN, Advantage.ADVANTAGE, false)))
                .isEmpty();
    }

    // ---- Colossus Slayer -----------------------------------------------------------------------

    @Test
    void colossusSlayerAddsAnEightSidedDieToAWoundedTargetOncePerTurn() {
        ColossusSlayerFeature c = new ColossusSlayerFeature();
        Combatant self = combatant("ranger");
        Combatant wounded = combatant("t");
        wounded.takeDamage(5); // now missing HP
        var first = c.onHit(ctx(self, wounded, LONGBOW));
        assertThat(first).hasSize(1);
        assertThat(first.get(0).damage().count()).isEqualTo(1);
        assertThat(first.get(0).damage().sides()).isEqualTo(8);
        assertThat(c.onHit(ctx(self, wounded, LONGBOW))).isEmpty();
        c.onAnyTurnStart();
        assertThat(c.onHit(ctx(self, wounded, LONGBOW))).hasSize(1);
    }

    @Test
    void colossusSlayerDoesNotTriggerAgainstAFullHpTarget() {
        assertThat(new ColossusSlayerFeature().onHit(ctx(combatant("ranger"), combatant("t"), LONGBOW))).isEmpty();
    }

    // ---- Divine Smite --------------------------------------------------------------------------

    static final AttackProfile SWORD =
            AttackProfile.builder("Longsword", AttackKind.MELEE, 6, Dice.of(1, 8, 3), DamageType.SLASHING).reachFt(5).build();

    private static Combatant paladin() {
        return combatant("pal", b -> b.spellcasting(
                new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(), List.of(), false)));
    }

    @Test
    void divineSmiteSpendsASlotOncePerTurnOnAMeleeHitForTwoEightSidedDiceRadiant() {
        DivineSmiteFeature d = new DivineSmiteFeature();
        Combatant self = paladin();
        TurnResources turn = CombatantTestAccess.freshTurn();
        var extra = d.onHit(onTurn(turn, self, combatant("t"), SWORD));
        assertThat(extra).hasSize(1);
        assertThat(extra.get(0).type()).isEqualTo(DamageType.RADIANT);
        assertThat(extra.get(0).damage().count()).isEqualTo(2);
        assertThat(extra.get(0).damage().sides()).isEqualTo(8);
        assertThat(self.slotCount(1)).isEqualTo(1);
        // It took the turn's Bonus Action and the turn's slot: a second hit of that turn carries none.
        assertThat(turn.bonus()).isFalse();
        assertThat(turn.slotSpent()).isTrue();
        assertThat(turn.levelledSpellCast()).isTrue();
        assertThat(d.onHit(onTurn(turn, self, combatant("t"), SWORD))).isEmpty();
        assertThat(self.slotCount(1)).isEqualTo(1);
        assertThat(d.onHit(ctx(self, combatant("t"), SWORD))).hasSize(1);
        assertThat(self.slotCount(1)).isZero();
    }

    @Test
    void divineSmiteIsNotCastOnATurnWhoseBonusActionIsGoneNorOutsideThePaladinsTurn() {
        DivineSmiteFeature d = new DivineSmiteFeature();
        Combatant self = paladin();
        TurnResources afterLayOnHands = CombatantTestAccess.freshTurn();
        CombatantTestAccess.spendBonusAction(afterLayOnHands);

        assertThat(d.onHit(onTurn(afterLayOnHands, self, combatant("t"), SWORD))).isEmpty();
        assertThat(d.onHit(onTurn(null, self, combatant("t"), SWORD))).isEmpty();

        assertThat(self.slotCount(1)).isEqualTo(2);
        assertThat(afterLayOnHands.slotSpent()).isFalse();
    }

    @Test
    void divineSmiteIsNotCastAfterASlotSpellOfTheSameTurnUnlessItIsTheFreeOne() {
        DivineSmiteFeature d = new DivineSmiteFeature();
        Combatant self = paladin();
        TurnResources turn = CombatantTestAccess.freshTurn();
        CombatantTestAccess.spendSlotOn(turn);

        assertThat(d.onHit(onTurn(turn, self, combatant("t"), SWORD))).isEmpty();
        assertThat(self.slotCount(1)).isEqualTo(2);
        assertThat(turn.bonus()).isTrue();

        Combatant withTheFreeCast = combatant("pal", b -> b
                .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(), List.of(), false))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.FREE_DIVINE_SMITE, 1))));
        assertThat(d.onHit(onTurn(turn, withTheFreeCast, combatant("t"), SWORD))).hasSize(1);
        assertThat(withTheFreeCast.slotCount(1)).isEqualTo(2);
    }

    @Test
    void theFreeCastOfDivineSmiteIsUsedFirstOnceAndLeavesTheTurnsSlotUnspent() {
        DivineSmiteFeature d = new DivineSmiteFeature();
        Combatant self = combatant("pal", b -> b
                .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(2, 2)), List.of(), List.of(), false))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.FREE_DIVINE_SMITE, 1))));
        TurnResources first = CombatantTestAccess.freshTurn();

        var free = d.onHit(onTurn(first, self, combatant("t"), SWORD));

        // The free cast is the spell at its own level, 2d8, whatever slots the paladin has.
        assertThat(free.get(0).damage().count()).isEqualTo(2);
        assertThat(self.slotCount(2)).isEqualTo(2);
        assertThat(self.resourceCount(ResourceIds.FREE_DIVINE_SMITE)).isZero();
        assertThat(first.slotSpent()).isFalse();
        assertThat(first.levelledSpellCast()).isTrue();
        assertThat(first.bonus()).isFalse();

        var paid = d.onHit(ctx(self, combatant("t"), SWORD));

        assertThat(paid.get(0).damage().count()).isEqualTo(3);
        assertThat(self.slotCount(2)).isEqualTo(1);
    }

    @ParameterizedTest
    @CsvSource({"undead, 3", "Fiend, 3", "humanoid, 2"})
    void divineSmiteDealsOneMoreDieToAFiendOrAnUndead(String creatureType, int dice) {
        Combatant target = combatant("t", b -> b.creatureType(creatureType));

        var extra = new DivineSmiteFeature().onHit(ctx(paladin(), target, SWORD));

        assertThat(extra.get(0).damage().count()).isEqualTo(dice);
    }

    @Test
    void divineSmiteScalesWithTheSlotLevelSpent() {
        Combatant self = combatant("pal", b -> b.spellcasting(
                new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(3, 1)), List.of(), List.of(), false)));
        var extra = new DivineSmiteFeature().onHit(ctx(self, combatant("t"), SWORD));
        assertThat(extra.get(0).damage().count()).isEqualTo(4); // 2d8 + 1d8 per slot level above 1st
    }

    @Test
    void divineSmiteDoesNothingWithNoSlotsOrOnARangedAttack() {
        DivineSmiteFeature d = new DivineSmiteFeature();
        Combatant self = paladin();
        AttackProfile bow = AttackProfile.builder("bow", AttackKind.RANGED, 6, Dice.of(1, 8, 3), DamageType.SLASHING).rangeFt(100).build();
        assertThat(d.onHit(ctx(self, combatant("t"), bow))).isEmpty();
        self.spendSlot(1);
        self.spendSlot(1);
        assertThat(d.onHit(ctx(self, combatant("t"), SWORD))).isEmpty();
    }

    /** "After hitting a target with a Melee weapon or an Unarmed Strike": a javelin is a Melee weapon wherever it lands. */
    @Test
    void divineSmiteIsForAThrownJavelin() {
        Combatant self = paladin();
        assertThat(new DivineSmiteFeature().onHit(ctx(self, combatant("t"), THROWN_JAVELIN))).hasSize(1);
    }

    // ---- Monk ----------------------------------------------------------------------------------

    static final AttackProfile FIST =
            AttackProfile.builder("Unarmed Strike", AttackKind.MELEE, 5, Dice.of(1, 6, 3), DamageType.BLUDGEONING).reachFt(5).build();

    private static Combatant monk() {
        return combatant("monk", b -> b.resources(List.of(new ResourceSpec("focus", 5, Recharge.FULL, null))));
    }

    @Test
    void martialArtsGrantsOneBonusAttackActionByDefault() {
        assertThat(new MartialArtsFeature(2).bonusAttackActions(null)).isEqualTo(1);
        assertThat(new MartialArtsFeature(3).bonusAttackActions(null)).isEqualTo(1);
    }

    /** From the level of Heightened Focus a Flurry of Blows is three strikes for the same one Focus Point. */
    @Test
    void aFlurryOfThreeStrikesCostsOneFocusPointToo() {
        MartialArtsFeature m = new MartialArtsFeature(3);
        Combatant self = monk(); // 5 Focus
        m.onTurnStart(self);
        assertThat(m.bonusAttackActions(self)).isEqualTo(3);
        for (int strike = 1; strike <= 3; strike++) {
            m.onBonusStrike(self);
            assertThat(self.resourceCount("focus")).as("after strike %d", strike).isEqualTo(4);
        }
        self.spendResource("focus", 3);
        m.onTurnStart(self);
        assertThat(m.bonusAttackActions(self)).isEqualTo(1);
    }

    @Test
    void flurryOfBlowsSpendsFocusForASecondStrikeKeepingOneInReserve() {
        MartialArtsFeature m = new MartialArtsFeature(2);
        Combatant self = monk(); // 5 Focus
        m.onTurnStart(self);
        assertThat(m.bonusAttackActions(self)).isEqualTo(2);
        m.onBonusStrike(self);
        assertThat(self.resourceCount("focus")).isEqualTo(4);

        self.spendResource("focus", 3); // drain to a single Focus: no Flurry, keep it for Stunning Strike
        m.onTurnStart(self);
        assertThat(m.bonusAttackActions(self)).isEqualTo(1);
        m.onBonusStrike(self);
        assertThat(self.resourceCount("focus")).isEqualTo(1);
    }

    /** The Focus Point is spent with the first strike: a turn without one costs none, and is not made up for on the next. */
    @Test
    void aFlurryThatStrikesNobodyCostsNoFocusPoint() {
        MartialArtsFeature m = new MartialArtsFeature(2);
        Combatant self = monk();
        m.onTurnStart(self);
        assertThat(self.resourceCount("focus")).isEqualTo(5);

        self.spendResource("focus", 4); // what Stunning Strikes between its turns cost it
        m.onTurnStart(self);
        assertThat(m.bonusAttackActions(self)).isEqualTo(1);
        m.onBonusStrike(self);
        assertThat(self.resourceCount("focus")).isEqualTo(1);
    }

    /** One that begins its turn with two points has both for it: one for Stunning Strike and one for the Flurry after it. */
    @Test
    void theFlurryIsDecidedAsTheTurnBegins() {
        MartialArtsFeature m = new MartialArtsFeature(2);
        Combatant self = monk();
        self.spendResource("focus", 3);
        m.onTurnStart(self);
        self.spendResource("focus", 1);
        assertThat(m.bonusAttackActions(self)).isEqualTo(2);
        m.onBonusStrike(self);
        assertThat(self.resourceCount("focus")).isZero();
    }

    /** Its strikes are a Bonus Action: none, and no Focus Point spent, on a turn with "either an action or a Bonus Action". */
    @Test
    void aMonkWithOneOfActionAndBonusActionHasNoStrikesBesideItsAction() {
        MartialArtsFeature m = new MartialArtsFeature(2);
        Combatant self = monk();
        self.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN, Condition.POISONED).limiting(Limits.NONE.withActionOrBonus()));
        m.onTurnStart(self);
        assertThat(m.bonusAttackActions(self)).isZero();
        m.onBonusStrike(self);
        assertThat(self.resourceCount("focus")).isEqualTo(5);
    }

    @Test
    void stunningStrikeSpendsFocusForAConSaveVsStunnedOncePerTurn() {
        StunningStrikeFeature s = new StunningStrikeFeature();
        // Level 3 here (PB 2), Wis 10 => +0: DC 8 + 2 + 0.
        Combatant self = monk();
        var effect = s.onHitEffect(ctx(self, combatant("t"), FIST));
        assertThat(effect).isPresent();
        assertThat(effect.get().save()).isEqualTo(Ability.CON);
        assertThat(effect.get().condition()).isEqualTo(Condition.STUNNED);
        assertThat(effect.get().dc()).isEqualTo(8 + 2 + 0);
        assertThat(self.resourceCount("focus")).isEqualTo(4);
        assertThat(s.onHitEffect(ctx(self, combatant("t"), FIST))).isEmpty();
        s.onAnyTurnStart();
        assertThat(s.onHitEffect(ctx(self, combatant("t"), FIST))).isPresent();
    }

    @Test
    void stunningStrikeSpendsNoFocusOnACreatureThatCannotBeStunned() {
        StunningStrikeFeature s = new StunningStrikeFeature();
        Combatant self = monk();
        Combatant immune = combatant("t", b -> b.conditionImmunities(java.util.Set.of(Condition.STUNNED)));
        assertThat(s.onHitEffect(ctx(self, immune, FIST))).isEmpty();
        assertThat(self.resourceCount("focus")).isEqualTo(5);
        // The strike is still available for a target it can stun.
        assertThat(s.onHitEffect(ctx(self, combatant("u"), FIST))).isPresent();
    }

    @Test
    void stunningStrikeDcUsesTheMonksWisdomAndProficiency() {
        Combatant self = new Combatant(CombatantSpec.builder("monk", "monk", Side.PARTY, 5, AbilityScores.of(10, 16, 14, 10, 14, 10), 15, 30)
                .resources(List.of(new ResourceSpec("focus", 5, Recharge.FULL, null))).build());
        var effect = new StunningStrikeFeature().onHitEffect(ctx(self, combatant("t"), FIST));
        assertThat(effect.get().dc()).isEqualTo(8 + 3 + 2); // PB 3 (L5) + Wis +2
    }

    @Test
    void stunningStrikeNeedsFocusAndAMeleeHit() {
        StunningStrikeFeature s = new StunningStrikeFeature();
        Combatant self = monk();
        AttackProfile bow = AttackProfile.builder("bow", AttackKind.RANGED, 5, Dice.of(1, 6, 3), DamageType.BLUDGEONING).rangeFt(100).build();
        assertThat(s.onHitEffect(ctx(self, combatant("t"), bow))).isEmpty();
        StunningStrikeFeature fresh = new StunningStrikeFeature();
        for (int i = 0; i < 5; i++) {
            fresh.onAnyTurnStart();
            fresh.onHitEffect(ctx(self, combatant("t"), FIST));
        }
        fresh.onAnyTurnStart();
        assertThat(self.resourceCount("focus")).isZero();
        assertThat(fresh.onHitEffect(ctx(self, combatant("t"), FIST))).isEmpty();
    }

    /** "When you hit a creature with a Monk weapon or an Unarmed Strike": "Simple Melee weapons" are Monk weapons. */
    @Test
    void stunningStrikeIsForAThrownDagger() {
        assertThat(new StunningStrikeFeature().onHitEffect(ctx(monk(), combatant("t"), THROWN_DAGGER))).isPresent();
    }

    /** "You can make an Unarmed Strike as a Bonus Action": what Martial Arts gives beside the action is not a throw. */
    @Test
    void aMonkThrowsWithItsActionAndNotWithTheStrikesOfMartialArts() {
        AttackProfile fist = AttackProfile.builder("Unarmed Strike", AttackKind.MELEE, 20, Dice.of(1, 6, 3), DamageType.BLUDGEONING).reachFt(5).build();
        Combatant monk = combatant("monk", b -> b.attacks(List.of(fist, THROWN_DAGGER)).features(List.<FeatureFactory>of(() -> new MartialArtsFeature(2)))
                .position(new Cell(0, 0)));
        Combatant foe = combatant("foe", b -> b.side(Side.ENEMY).ac(1).maxHp(200).position(new Cell(1, 0)));
        List<Boolean> made = new ArrayList<>();
        TurnPolicy throwsThenStrikes = api -> {
            for (AttackProfile weapon : List.of(THROWN_DAGGER, THROWN_DAGGER, fist, fist)) {
                boolean pays = api.resources().pays(weapon);
                made.add(api.attack(foe, weapon).isPresent());
                assertThat(made.get(made.size() - 1)).as("%s, attack %d", weapon.name(), made.size()).isEqualTo(pays);
            }
        };
        fight(List.of(monk, foe), 3, c -> c == monk ? throwsThenStrikes : TurnPolicy.IDLE, new EventLog()).runRound();
        assertThat(made).containsExactly(true, false, true, false);
    }

    // ---- features in the engine ----------------------------------------------------------------

    /** Rage costs the Bonus Action, and cannot be started without one or twice. */
    @Test
    void aFeatureThatLastsIsStartedWithTheBonusAction() {
        Combatant barb = combatant("barb", b -> b.resources(List.of(ResourceSpec.longRest("rage", 2)))
                .features(List.<FeatureFactory>of(() -> new RageFeature(2, false))).position(new Cell(0, 0)));
        List<Boolean> started = new ArrayList<>();
        TurnPolicy twice = api -> {
            started.add(api.startLastingFeature());
            started.add(api.resources().bonus());
            started.add(api.resources().action());
            started.add(api.startLastingFeature());
        };
        Combatant foe = combatant("foe", b -> b.side(Side.ENEMY).position(new Cell(5, 0)));
        Encounter e = fight(List.of(barb, foe), 5, c -> c == barb ? twice : TurnPolicy.IDLE, new EventLog());
        e.runRound();
        assertThat(started).containsExactly(true, false, true, false);
        e.runRound();
        assertThat(started.subList(4, 8)).as("it rages already").containsExactly(false, true, true, false);
        assertThat(barb.resourceCount("rage")).isEqualTo(1);
    }

    private static TurnPolicy alwaysAttack(AttackProfile weapon) {
        return api -> {
            var enemies = api.enemies();
            if (enemies.isEmpty()) {
                return;
            }
            var dmg = api.attack(enemies.get(0), weapon);
            while (dmg.isPresent() && api.resources().attacksRemaining() > 0) {
                dmg = api.attack(enemies.get(0), weapon);
            }
        };
    }

    private static Encounter fight(List<Combatant> cs, long seed, java.util.function.Function<Combatant, TurnPolicy> policy, EventLog log) {
        return Encounter.builder(Grid.open(10, 10), cs, new LabeledRandom(seed)).policyFor(policy).sink(log).build();
    }

    @Test
    void aRagingBarbarianResistsASlashingAttacker() {
        Combatant barb = combatant("barb", b -> b.maxHp(40).resources(List.of(ResourceSpec.longRest("rage", 1)))
                .features(List.<FeatureFactory>of(() -> new RageFeature(2, false))).position(new Cell(0, 0)));
        AttackProfile strong = AttackProfile.builder("Greataxe", AttackKind.MELEE, 20, Dice.of(1, 12, 3), DamageType.SLASHING).reachFt(5).build();
        Combatant foe = combatant("foe", b -> b.side(Side.ENEMY).ac(10).maxHp(60).attacks(List.of(strong)).position(new Cell(1, 0)));
        Encounter e = fight(List.of(barb, foe), 5, c -> c.id().equals("foe") ? alwaysAttack(strong) : TurnApi::startLastingFeature, new EventLog());
        e.rollInitiative();
        e.runRound();
        e.runRound();
        assertThat(((RageFeature) barb.features().get(0)).isRaging()).isTrue();
        assertThat(barb.damageResponseFor(DamageType.SLASHING)).isEqualTo(DamageResponse.RESISTANT);
        assertThat(barb.hp()).isGreaterThan(0);
    }

    @Test
    void aLevelFiveExtraAttackFighterMakesTwoAttacksInOneAction() {
        Combatant fighter = combatant("fighter", b -> b.level(5).extraAttacks(1).attacks(List.of(GREATAXE)).position(new Cell(0, 0)));
        Combatant dummy = combatant("dummy", b -> b.side(Side.ENEMY).ac(1).maxHp(200).position(new Cell(1, 0)));
        EventLog log = new EventLog();
        Encounter e = fight(List.of(fighter, dummy), 9, c -> c.id().equals("fighter") ? alwaysAttack(GREATAXE) : TurnPolicy.IDLE, log);
        e.rollInitiative();
        e.runRound();
        assertThat(log.of(CombatEvent.Attack.class)).filteredOn(a -> a.attacker().equals("fighter")).hasSize(2);
    }

    @Test
    void aMonkMakesAnExtraBonusStrikeAndStunsOnAHit() {
        AttackProfile fist = AttackProfile.builder("Unarmed Strike", AttackKind.MELEE, 20, Dice.of(1, 6, 3), DamageType.BLUDGEONING).reachFt(5).build();
        Combatant monk = new Combatant(CombatantSpec.builder("monk", "monk", Side.PARTY, 5, AbilityScores.of(10, 16, 14, 10, 16, 10), 15, 30)
                .extraAttacks(1).attacks(List.of(fist))
                .resources(List.of(new ResourceSpec("focus", 5, Recharge.FULL, null)))
                .features(List.<FeatureFactory>of(() -> new MartialArtsFeature(2), StunningStrikeFeature::new))
                .position(new Cell(0, 0)).build());
        // A foe sure to fail the Con save, so Stunning Strike reliably lands.
        Combatant foe = combatant("foe", b -> b.side(Side.ENEMY).ac(1).maxHp(200)
                .saveBonuses(java.util.Map.of(Ability.CON, -50)).position(new Cell(1, 0)));
        TurnPolicy drain = api -> {
            if (!api.self().id().equals("monk")) {
                return;
            }
            var t = api.enemies();
            while (!t.isEmpty() && api.attack(t.get(0), fist).isPresent()) {
                // keep swinging
            }
        };
        EventLog log = new EventLog();
        Encounter e = fight(List.of(monk, foe), 3, c -> c.id().equals("monk") ? drain : TurnPolicy.IDLE, log);
        e.rollInitiative();
        e.runRound();
        e.runRound();
        assertThat(log.of(CombatEvent.Attack.class)).filteredOn(a -> a.attacker().equals("monk") && a.hit())
                .hasSizeGreaterThanOrEqualTo(3); // 2 Attack-action strikes + 1 Martial Arts bonus strike per turn
        assertThat(log.of(CombatEvent.ControlDenied.class)).anyMatch(d -> d.source().equals("monk"));
    }

    @Test
    void aPaladinUsesLayOnHandsToHealAHurtAllyThenActs() {
        Combatant paladin = combatant("pal", b -> b.level(5).attacks(List.of(SWORD))
                .resources(List.of(ResourceSpec.longRest("lay-on-hands", 25))).position(new Cell(0, 0)));
        Combatant ally = combatant("ally", b -> b.maxHp(50).position(new Cell(0, 1)));
        ally.takeDamage(45); // down to 5/50 (badly hurt)
        Combatant foe = combatant("foe", b -> b.side(Side.ENEMY).ac(12).maxHp(80).position(new Cell(1, 0)));
        EventLog log = new EventLog();
        Encounter e = fight(List.of(paladin, ally, foe), 4, c -> c.id().equals("pal") ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE, log);
        e.rollInitiative();
        e.runRound();
        assertThat(log.of(CombatEvent.Heal.class)).filteredOn(h -> h.source().equals("pal")).hasSize(1);
        assertThat(ally.hp()).isGreaterThan(5);
        assertThat(paladin.resourceCount("lay-on-hands")).isLessThan(25);
        assertThat(log.of(CombatEvent.Attack.class)).anyMatch(a -> a.attacker().equals("pal")); // the action was free
    }

    /**
     * The smite costs the turn it is cast on, as the engine keeps it: a paladin with three attacks to make smites on
     * the first and not again, and one that laid its hands on somebody first does not smite at all.
     */
    @ParameterizedTest
    @CsvSource({"false, 1", "true, 0"})
    void aPaladinSmitesOnceATurnAndNotOnOneThatUsedLayOnHands(boolean laysOnHands, int slotsSpent) {
        AttackProfile sure = AttackProfile.builder("Mace", AttackKind.MELEE, 30, Dice.of(1, 6, 3), DamageType.BLUDGEONING).reachFt(5).build();
        Combatant paladin = combatant("pal", b -> b.level(5).extraAttacks(2).maxHp(50).attacks(List.of(sure))
                .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(), List.of(), false))
                .features(List.<FeatureFactory>of(DivineSmiteFeature::new))
                .resources(List.of(ResourceSpec.longRest("lay-on-hands", 25))).position(new Cell(0, 0)));
        paladin.takeDamage(10);
        Combatant foe = combatant("foe", b -> b.side(Side.ENEMY).ac(1).maxHp(300).position(new Cell(1, 0)));
        TurnPolicy policy = api -> {
            if (laysOnHands) {
                assertThat(api.layOnHands(api.self())).isPresent();
            }
            alwaysAttack(sure).act(api);
        };
        EventLog log = new EventLog();
        Encounter e = fight(List.of(paladin, foe), 3, c -> c == paladin ? policy : TurnPolicy.IDLE, log);
        e.rollInitiative();
        e.runRound();
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(3).allMatch(CombatEvent.Attack::hit);
        assertThat(paladin.slotCount(1)).isEqualTo(4 - slotsSpent);
    }

    @Test
    void aRangerMarksATargetAndHitsCarryTheMark() {
        AttackProfile bow = AttackProfile.builder("Longbow", AttackKind.RANGED, 20, Dice.of(1, 8, 3), DamageType.PIERCING).rangeFt(150).build();
        Combatant ranger = combatant("ranger", b -> b.level(5).attacks(List.of(bow))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(), List.of(), List.of(SpellCatalog.HUNTERS_MARK), false))
                .resources(List.of(ResourceSpec.longRest("hunters-mark", 3))).position(new Cell(0, 0)));
        Combatant foe = combatant("foe", b -> b.side(Side.ENEMY).ac(1).maxHp(300).position(new Cell(2, 0)));
        TurnPolicy policy = api -> {
            if (api.self().id().equals("ranger")) {
                api.castSpell(SpellCatalog.HUNTERS_MARK, foe);
                api.attack(foe, bow);
            }
        };
        EventLog log = new EventLog();
        Encounter e = fight(List.of(ranger, foe), 3, c -> c.id().equals("ranger") ? policy : TurnPolicy.IDLE, log);
        e.rollInitiative();
        e.runRound();
        assertThat(ranger.markedTarget()).isEqualTo("foe");
        assertThat(ranger.concentratingOn()).isEqualTo("hunters-mark");
        assertThat(ranger.resourceCount("hunters-mark")).isEqualTo(2);
        assertThat(log.of(CombatEvent.Marked.class)).anyMatch(m -> m.source().equals("ranger"));
    }

    @Test
    void relentlessHunterKeepsTheConcentrationOnHuntersMarkAndOnNothingElse() {
        RelentlessHunterFeature f = new RelentlessHunterFeature();
        Combatant ranger = combatant("ranger");
        assertThat(f.keepsConcentration(ranger, ResourceIds.HUNTERS_MARK)).isTrue();
        assertThat(f.keepsConcentration(ranger, "hold-person")).isFalse();
    }

    @Test
    void preciseHunterGivesAdvantageAgainstTheCreatureHuntersMarkIsOn() {
        PreciseHunterFeature f = new PreciseHunterFeature();
        Combatant ranger = combatant("ranger");
        ranger.setMarkedTarget("m");
        ranger.setConcentratingOn(ResourceIds.HUNTERS_MARK);
        assertThat(f.outgoingAttack(ranger, combatant("m"), LONGBOW).advantage()).isTrue();
        assertThat(f.outgoingAttack(ranger, combatant("o"), LONGBOW).advantage()).isFalse();
        ranger.setConcentratingOn("hex");
        assertThat(f.outgoingAttack(ranger, combatant("m"), LONGBOW).advantage()).isFalse();
    }

    @Test
    void wildShapeAssumesABeastFormAndReformsWhenSpent() {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 5, Dice.of(2, 6, 2), DamageType.PIERCING).reachFt(5).build();
        WildShapeFeature w = new WildShapeFeature(new BeastForm(10, 13, bite));
        Combatant druid = combatant("druid", b -> b.ac(11).maxHp(40)
                .resources(List.of(new ResourceSpec("wild-shape", 2, Recharge.FULL, null))));
        w.startAsBonusAction(druid); // forms
        assertThat(druid.tempHp()).isEqualTo(10);
        assertThat(druid.effectiveAc()).isEqualTo(13);
        assertThat(druid.activeAttacks().get(0).name()).isEqualTo("Bite");
        assertThat(druid.resourceCount("wild-shape")).isEqualTo(1);
        w.startAsBonusAction(druid); // still buffered: no re-form, no use spent
        assertThat(druid.resourceCount("wild-shape")).isEqualTo(1);
        druid.takeDamage(10); // buffer chewed through: the form ends
        assertThat(druid.tempHp()).isZero();
        assertThat(druid.effectiveAc()).isEqualTo(11);
        assertThat(druid.activeAttacks()).isEmpty();
        w.startAsBonusAction(druid);
        assertThat(druid.tempHp()).isEqualTo(10);
        assertThat(druid.effectiveAc()).isEqualTo(13);
        assertThat(druid.resourceCount("wild-shape")).isZero();
        druid.takeDamage(10); // out of charges: no more forms
        w.startAsBonusAction(druid);
        assertThat(druid.tempHp()).isZero();
    }

    @Test
    void anIncapacitatedDruidLeavesItsFormKeepsTheTempHpAndCanTakeAnother() {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 5, Dice.of(2, 6, 2), DamageType.PIERCING).reachFt(5).build();
        WildShapeFeature w = new WildShapeFeature(new BeastForm(10, 13, bite));
        Combatant druid = combatant("druid", b -> b.ac(11).maxHp(40)
                .resources(List.of(new ResourceSpec("wild-shape", 2, Recharge.FULL, null))));
        w.startAsBonusAction(druid);
        druid.takeDamage(4);
        w.onIncapacitated(druid);
        assertThat(druid.activeForm()).isNull();
        assertThat(druid.effectiveAc()).isEqualTo(11);
        assertThat(druid.tempHp()).isEqualTo(6);
        assertThat(w.startAsBonusAction(druid)).isTrue();
        assertThat(druid.tempHp()).as("the larger pool, not the sum").isEqualTo(10);
    }

    @Test
    void darkOnesBlessingGrantsTempHpEqualToChaPlusLevelWhenTheWarlockDropsAnEnemy() {
        Combatant warlock = combatant("lock", b -> b.level(5).features(List.of(FeatureFactory.shared(new DarkOnesBlessingFeature()))));
        // Cha 10 => +0, so max(1, 0 + 5) = 5.
        warlock.features().get(0).onKill(warlock, combatant("v"));
        assertThat(warlock.tempHp()).isEqualTo(5);
    }

    @Test
    void auraOfProtectionIsAMarkerFeature() {
        assertThat(new AuraOfProtectionFeature().id()).isEqualTo("aura-of-protection");
        assertThat(new AuraOfProtectionFeature().id()).isEqualTo(AuraOfProtectionFeature.FEATURE_ID);
    }

    @Test
    void activeFormRecordIsExposedForInspection() {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 5, Dice.of(2, 6, 2), DamageType.PIERCING).build();
        Combatant druid = combatant("druid");
        druid.enterForm(new ActiveForm(14, bite));
        assertThat(druid.activeForm().ac()).isEqualTo(14);
        druid.clearForm();
        assertThat(druid.activeForm()).isNull();
    }

    // ---- Great Weapon Fighting ------------------------------------------------------------------

    /** A rider that adds 1d6 to every hit, to show that the style leaves dice other than the weapon's alone. */
    private static final class ExtraDie implements org.omnomnom.dnd.sim.domain.combat.Feature {
        @Override
        public String id() {
            return "extra-die";
        }

        @Override
        public List<org.omnomnom.dnd.sim.domain.combat.ExtraDamage> onHit(OnHitContext ctx) {
            return List.of(new org.omnomnom.dnd.sim.domain.combat.ExtraDamage(Dice.of(1, 6), DamageType.FIRE));
        }
    }

    /** The damage of every hit a 2d6 + 0 attacker lands on a foe that cannot fall, over many rounds. */
    private static List<Integer> greatswordHits(List<FeatureFactory> features, AttackKind kind) {
        AttackProfile.Builder sword = AttackProfile.builder("Greatsword", kind, 30, Dice.of(2, 6, 0), DamageType.SLASHING);
        AttackProfile profile = kind == AttackKind.MELEE ? sword.reachFt(5).build() : sword.rangeFt(60).build();
        Combatant attacker = combatant("gwf", b -> b.attacks(List.of(profile)).features(features).position(new Cell(0, 0)));
        Combatant foe = combatant("foe", b -> b.side(Side.ENEMY).ac(1).maxHp(100_000).position(new Cell(1, 0)));
        TurnPolicy swing = api -> {
            if (api.self().id().equals("gwf")) {
                api.attack(api.enemies().get(0), profile);
            }
        };
        EventLog log = new EventLog();
        Encounter e = fight(List.of(attacker, foe), 11, c -> swing, log);
        e.rollInitiative();
        for (int round = 0; round < 400; round++) {
            e.runRound();
        }
        return log.of(CombatEvent.Attack.class).stream().filter(a -> a.hit() && !a.crit()).map(CombatEvent.Attack::damage).toList();
    }

    @Test
    void greatWeaponFightingCountsAOneOrATwoOnAWeaponDieAsAThree() {
        List<Integer> plain = greatswordHits(List.of(), AttackKind.MELEE);
        List<Integer> styled = greatswordHits(List.of(GreatWeaponFightingFeature::new), AttackKind.MELEE);
        // 2d6: every total from 2 to 12 turns up in 400 rounds; with the style nothing below 3 + 3.
        assertThat(plain).hasSizeGreaterThan(300).contains(2, 3, 4, 5, 12);
        assertThat(styled).isNotEmpty().hasSameSizeAs(plain).contains(6, 7, 12).allMatch(d -> d >= 6);
        // The same dice were drawn: each hit is the plain hit with its low dice raised, never lower and at most 4 higher.
        for (int i = 0; i < plain.size(); i++) {
            assertThat(styled.get(i) - plain.get(i)).isBetween(0, 4);
            if (plain.get(i) == 12) {
                assertThat(styled.get(i)).isEqualTo(12);
            }
        }
        // Mean of a die read as 3, 3, 3, 4, 5, 6 is 4, against 3.5: about one more on 2d6.
        double gain = styled.stream().mapToInt(Integer::intValue).average().orElseThrow()
                - plain.stream().mapToInt(Integer::intValue).average().orElseThrow();
        assertThat(gain).isBetween(0.8, 1.2);
    }

    @Test
    void greatWeaponFightingLeavesTheDiceOfOtherFeaturesAndRangedAttacksAlone() {
        List<Integer> withRider = greatswordHits(List.of(GreatWeaponFightingFeature::new, ExtraDie::new), AttackKind.MELEE);
        // Weapon dice floored at 3 + 3, the rider's d6 can still show a 1.
        assertThat(withRider).isNotEmpty().allMatch(d -> d >= 7).contains(7);
        List<Integer> ranged = greatswordHits(List.of(GreatWeaponFightingFeature::new), AttackKind.RANGED);
        assertThat(ranged).isNotEmpty().contains(2, 3);
    }

    @Test
    void greatWeaponFightingRaisesTheExtraDiceOfACriticalHitToo() {
        AttackProfile sword = AttackProfile.builder("Greatsword", AttackKind.MELEE, 30, Dice.of(2, 6, 0), DamageType.SLASHING)
                .reachFt(5).critRange(2).build();
        Combatant attacker = combatant("gwf", b -> b.attacks(List.of(sword))
                .features(List.<FeatureFactory>of(GreatWeaponFightingFeature::new)).position(new Cell(0, 0)));
        Combatant foe = combatant("foe", b -> b.side(Side.ENEMY).ac(1).maxHp(100_000).position(new Cell(1, 0)));
        TurnPolicy swing = api -> {
            if (api.self().id().equals("gwf")) {
                api.attack(api.enemies().get(0), sword);
            }
        };
        EventLog log = new EventLog();
        Encounter e = fight(List.of(attacker, foe), 12, c -> swing, log);
        e.rollInitiative();
        for (int round = 0; round < 300; round++) {
            e.runRound();
        }
        List<Integer> crits = log.of(CombatEvent.Attack.class).stream().filter(CombatEvent.Attack::crit).map(CombatEvent.Attack::damage).toList();
        // Four dice on a critical hit, each at least 3.
        assertThat(crits).isNotEmpty().hasSizeGreaterThan(200).allMatch(d -> d >= 12).contains(12, 13);
    }
}
