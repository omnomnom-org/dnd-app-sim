package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.ColossusSlayerFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DivineSmiteFeature;
import org.omnomnom.dnd.sim.domain.content.feature.FrenzyFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RecklessAttackFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SneakAttackFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SteadyAimFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** What comes on top of a hit on a turn of the creature's own, as it stands when somebody asks: only what is really there. */
class DamageOnTopTest {

    private static final String HERO = "hero";
    private static final int RAGE = 2;
    private static final double TWO_D6 = 7;
    private static final double D8 = 4.5;

    private static final AttackProfile AXE = attack("Axe", AttackKind.MELEE, DamageType.SLASHING, Ability.STR, false);
    private static final AttackProfile MACE = attack("Mace", AttackKind.MELEE, DamageType.BLUDGEONING, Ability.STR, false);
    private static final AttackProfile RAPIER = attack("Rapier", AttackKind.MELEE, DamageType.PIERCING, Ability.DEX, true);
    private static final AttackProfile BOW = attack("Bow", AttackKind.RANGED, DamageType.PIERCING, Ability.DEX, false);

    private static AttackProfile attack(String name, AttackKind kind, DamageType type, Ability ability, boolean finesse) {
        return AttackProfile.builder(name, kind, 5, Dice.of(0, 1, 10), type).reachFt(5).rangeFt(60).finesse(finesse)
                .wielding(ability, AttackProfile.Hold.IN_HAND).build();
    }

    private static CombatantSpec.Builder hero(FeatureFactory... features) {
        return Skirmish.spec(HERO, Side.PARTY, 100, at(5, 5)).features(List.of(features));
    }

    private static Combatant foe() {
        return new Combatant(Skirmish.spec("foe", Side.ENEMY, 100, at(6, 5)).build());
    }

    private static Combatant immuneTo(DamageType type) {
        return new Combatant(Skirmish.spec("proof", Side.ENEMY, 100, at(6, 5)).damageResponses(Map.of(type, DamageResponse.IMMUNE)).build());
    }

    private static double everyHit(Combatant hero, AttackProfile weapon, Combatant target) {
        return DamageOnTop.ofEveryHit(hero, weapon, target);
    }

    private static double onceATurn(Combatant hero, AttackProfile weapon, Combatant target) {
        return DamageOnTop.onceATurn(hero, weapon, target, true, 0);
    }

    /** It has one of its action and its Bonus Action a turn, and attacks. */
    private static void slow(Combatant c) {
        c.applyEffect(EffectSpec.of("drake", "Slowing Breath", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));
    }

    // ---- a barbarian ---------------------------------------------------------------------------

    private static Combatant barbarian(int rages) {
        return new Combatant(hero(() -> new RageFeature(RAGE, false), RecklessAttackFeature::new, () -> new FrenzyFeature(RAGE))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, rages))).build());
    }

    /** The bonus with every hit and the dice of Frenzy with one: by a Rage that it is in, or that it can begin on its turn. */
    @Test
    void aBarbarianIsFearedForTheRageItIsInOrCanBegin() {
        Combatant barbarian = barbarian(1);
        assertThat(everyHit(barbarian, AXE, foe())).as("with a use left").isEqualTo(RAGE);
        assertThat(onceATurn(barbarian, AXE, foe())).isEqualTo(TWO_D6);

        assertThat(barbarian.features().getFirst().startAsBonusAction(barbarian)).isTrue();
        assertThat(barbarian.resourceCount(ResourceIds.RAGE)).isZero();
        assertThat(everyHit(barbarian, AXE, foe())).as("in its last Rage").isEqualTo(RAGE);
        assertThat(onceATurn(barbarian, AXE, foe())).isEqualTo(TWO_D6);

        barbarian.leaveTheFight();
        assertThat(everyHit(barbarian, AXE, foe())).as("with none left").isZero();
        assertThat(onceATurn(barbarian, AXE, foe())).isZero();
    }

    /** One that has to choose between its action and its Bonus Action begins no Rage before it attacks. One that rages goes on. */
    @Test
    void whoHasNoBonusActionBesideItsAttacksBeginsNoRage() {
        Combatant barbarian = barbarian(1);
        slow(barbarian);
        assertThat(everyHit(barbarian, AXE, foe()) + onceATurn(barbarian, AXE, foe())).isZero();

        barbarian.features().getFirst().startAsBonusAction(barbarian);
        assertThat(everyHit(barbarian, AXE, foe()) + onceATurn(barbarian, AXE, foe())).isEqualTo(RAGE + TWO_D6);
    }

    @Test
    void neitherIsThereForAnAttackWithDexterityNorAtWhomTheWeaponCannotHurt() {
        Combatant barbarian = barbarian(1);
        assertThat(everyHit(barbarian, RAPIER, foe()) + onceATurn(barbarian, RAPIER, foe())).isZero();
        assertThat(everyHit(barbarian, AXE, immuneTo(DamageType.SLASHING)) + onceATurn(barbarian, AXE, immuneTo(DamageType.SLASHING))).isZero();
        assertThat(everyHit(barbarian, MACE, immuneTo(DamageType.SLASHING))).isEqualTo(RAGE);
    }

    // ---- a paladin -----------------------------------------------------------------------------

    private static Combatant paladin(int freeOnes, SpellcastingSpec.Slot... slots) {
        return new Combatant(hero(DivineSmiteFeature::new).resources(List.of(ResourceSpec.longRest(ResourceIds.FREE_DIVINE_SMITE, freeOnes)))
                .spellcasting(new SpellcastingSpec(Ability.CHA, List.of(slots), List.of(), List.of(), false)).build());
    }

    /** Two dice from a slot of level 1 and one more for each level above, from the lowest slot there is, as the engine takes it. */
    @Test
    void aPaladinIsFearedForASmiteWhileItHasASlotForIt() {
        Combatant paladin = paladin(0, new SpellcastingSpec.Slot(1, 1), new SpellcastingSpec.Slot(3, 1));
        assertThat(onceATurn(paladin, AXE, foe())).isEqualTo(2 * D8);
        assertThat(everyHit(paladin, AXE, foe())).as("not with every hit").isZero();

        assertThat(paladin.spendSlot(1)).isTrue();
        assertThat(onceATurn(paladin, AXE, foe())).as("from the slot of level 3").isEqualTo(4 * D8);

        assertThat(paladin.spendSlot(3)).isTrue();
        assertThat(onceATurn(paladin, AXE, foe())).as("without a slot").isZero();
    }

    /** Whoever pays for the slot sets its price against the smite; the free one of the day has none, and comes first. */
    @Test
    void theFreeSmiteComesFirstAndCostsNoSlot() {
        double price = 1.5;
        Combatant paladin = paladin(1, new SpellcastingSpec.Slot(3, 1));
        assertThat(DamageOnTop.onceATurn(paladin, AXE, foe(), true, price)).isEqualTo(2 * D8);

        paladin.spendResource(ResourceIds.FREE_DIVINE_SMITE, 1);
        assertThat(DamageOnTop.onceATurn(paladin, AXE, foe(), true, price)).isEqualTo(4 * D8 - 3 * price);
    }

    @Test
    void aSmiteAsksForAMeleeWeaponAndABonusAction() {
        Combatant paladin = paladin(1);
        assertThat(onceATurn(paladin, BOW, foe())).as("with a bow").isZero();
        assertThat(DamageOnTop.onceATurn(paladin, AXE, foe(), false, 0)).as("the Bonus Action is spent").isZero();
        assertThat(onceATurn(paladin, AXE, immuneTo(DamageType.RADIANT))).as("at whom it cannot hurt").isZero();
        assertThat(onceATurn(paladin, AXE, immuneTo(DamageType.SLASHING))).as("at whom the blade cannot").isEqualTo(2 * D8);

        slow(paladin);
        assertThat(onceATurn(paladin, AXE, foe())).as("with one of action and Bonus Action").isZero();
    }

    @ParameterizedTest
    @CsvSource({"undead, 3", "fiend, 3", "beast, 2"})
    void aFiendOrAnUndeadHasADieMoreToFear(String type, int dice) {
        Combatant target = new Combatant(Skirmish.spec("t", Side.ENEMY, 100, at(6, 5)).creatureType(type).build());
        assertThat(onceATurn(paladin(1), AXE, target)).isEqualTo(dice * D8);
    }

    // ---- a rogue and a ranger ------------------------------------------------------------------

    /** Steady Aim gives a rogue the Advantage it needs. Without it there is no saying that a friend will stand beside its target. */
    @Test
    void aRogueIsFearedForTheSneakAttackThatItCanAimFor() {
        Combatant rogue = new Combatant(hero(() -> new SneakAttackFeature(2), SteadyAimFeature::new).build());
        assertThat(onceATurn(rogue, RAPIER, foe())).isEqualTo(TWO_D6);
        assertThat(onceATurn(rogue, BOW, foe())).isEqualTo(TWO_D6);
        assertThat(onceATurn(rogue, MACE, foe())).as("a mace is no weapon for it").isZero();
        assertThat(everyHit(rogue, RAPIER, foe())).as("once a turn only").isZero();
        assertThat(onceATurn(rogue, RAPIER, immuneTo(DamageType.PIERCING))).isZero();

        slow(rogue);
        assertThat(onceATurn(rogue, RAPIER, foe())).as("no Bonus Action to aim with").isZero();
        assertThat(onceATurn(new Combatant(hero(() -> new SneakAttackFeature(2)).build()), RAPIER, foe())).as("before it learns to aim").isZero();
    }

    /** "if it's missing any of its Hit Points". */
    @Test
    void theColossusSlayerIsToBeFearedByTheWounded() {
        Combatant ranger = new Combatant(hero(ColossusSlayerFeature::new).build());
        Combatant foe = foe();
        assertThat(onceATurn(ranger, BOW, foe)).isZero();

        foe.takeDamage(1);
        assertThat(onceATurn(ranger, BOW, foe)).isEqualTo(D8);
        assertThat(everyHit(ranger, BOW, foe)).isZero();
    }

    /** With every hit, by a weapon and by a ray, and on the one that is marked only, while the mark lasts. */
    @Test
    void aMarkCountsForWhoeverBearsIt() {
        Combatant warlock = new Combatant(hero().spellcasting(
                new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 1)), List.of(), List.of(SpellCatalog.HEX), false)).build());
        Combatant marked = foe();
        Combatant other = new Combatant(Skirmish.spec("other", Side.ENEMY, 100, at(7, 5)).build());
        assertThat(everyHit(warlock, BOW, marked)).as("before it is cast").isZero();

        Skirmish.on(Grid.open(12, 12), warlock, marked, other).turnOf(warlock, 30).castSpell(SpellCatalog.HEX, marked);

        assertThat(everyHit(warlock, BOW, marked)).isEqualTo(3.5);
        assertThat(DamageOnTop.ofARay(warlock, marked)).isEqualTo(3.5);
        assertThat(onceATurn(warlock, BOW, marked)).isZero();
        assertThat(everyHit(warlock, BOW, other)).isZero();
        assertThat(DamageOnTop.ofARay(warlock, other)).isZero();
    }

    /** A spell of a stat block that makes three rolls carries the mark with each that hits. */
    @Test
    void aMarkCountsWithEveryRollOfASpell() {
        Combatant caster = new Combatant(hero().spellcasting(
                new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 1)), List.of(), List.of(SpellCatalog.HEX), false)).build());
        Combatant marked = foe();
        Skirmish.on(Grid.open(12, 12), caster, marked).turnOf(caster, 30).castSpell(SpellCatalog.HEX, marked);
        AttackProfile rays = AttackProfile.builder("Rays", AttackKind.RANGED, 5, Dice.of(0, 1, 10), DamageType.FIRE).rangeFt(60)
                .casting(new AttackProfile.Casting(SpellMark.at(2), 3)).build();
        assertThat(everyHit(caster, rays, marked)).isEqualTo(3 * 3.5);
    }

    // ---- one that is weakened ------------------------------------------------------------------

    private static void weaken(Combatant c, String name, Dice off) {
        c.applyEffect(EffectSpec.of("dragon", name, Ending.OPEN).limiting(Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, true, off))));
    }

    /** "subtracts 3 (1d6) from its damage rolls": from each, whatever it is rolled for, and once from the one roll that a Frenzy is a part of. */
    @Test
    void whatWeakensComesOffEveryRoll() {
        Combatant barbarian = barbarian(1);
        assertThat(DamageOnTop.offARoll(barbarian)).isZero();

        weaken(barbarian, "Weakening Breath", Dice.of(1, 6));
        assertThat(everyHit(barbarian, AXE, foe())).isEqualTo(RAGE - 3.5);
        assertThat(DamageOnTop.ofARay(barbarian, foe())).isEqualTo(-3.5);
        assertThat(onceATurn(barbarian, AXE, foe())).isEqualTo(TWO_D6);
    }

    /** Of two effects of one name only the more potent works, as in the engine; one that is about Strength alone takes nothing off. */
    @Test
    void twoOfOneNameAreOne() {
        Combatant barbarian = barbarian(0);
        weaken(barbarian, "Weakening Breath", Dice.of(1, 6));
        weaken(barbarian, "Weakening Breath", Dice.of(1, 10));
        weaken(barbarian, "Feeble Song", null);
        assertThat(DamageOnTop.offARoll(barbarian)).isEqualTo(5.5);
    }

    // ---- a monster -----------------------------------------------------------------------------

    private static AttackProfile bite(AttackWhen when, boolean instead) {
        return AttackProfile.builder("Bite", AttackKind.MELEE, 5, Dice.of(0, 1, 10), DamageType.PIERCING)
                .conditionalDamage(List.of(new AttackProfile.Conditional(new ExtraDamage(Dice.of(0, 1, 4), DamageType.PIERCING), when, instead))).build();
    }

    private static Combatant monster() {
        return new Combatant(Skirmish.spec("monster", Side.ENEMY, 100, at(6, 5)).build());
    }

    /** "or 4 if the target is Bloodied": in the place of 10, or on top of them, from the blow that made it so. */
    @Test
    void whatAnAttackDealsTheBloodiedCountsOnceTheyAre() {
        Combatant hero = new Combatant(hero().build());
        assertThat(everyHit(monster(), bite(AttackWhen.TARGET_BLOODIED, false), hero)).isZero();

        hero.takeDamage(50);
        assertThat(everyHit(monster(), bite(AttackWhen.TARGET_BLOODIED, false), hero)).isEqualTo(4);
        assertThat(everyHit(monster(), bite(AttackWhen.TARGET_BLOODIED, true), hero)).as("in the place of its damage").isEqualTo(4 - 10);
    }

    /** A swarm that has lost half its number bites half as hard. */
    @Test
    void aBloodiedSwarmIsLessToBeFeared() {
        Combatant hero = new Combatant(hero().build());
        Combatant swarm = monster();
        assertThat(everyHit(swarm, bite(AttackWhen.SELF_BLOODIED, true), hero)).isZero();

        swarm.takeDamage(50);
        assertThat(everyHit(swarm, bite(AttackWhen.SELF_BLOODIED, true), hero)).isEqualTo(-6);
    }

    /** A mimic bites harder whom it holds, and nobody else. */
    @Test
    void whomTheMonsterHoldsHasMoreToFear() {
        Combatant mimic = monster();
        Combatant held = new Combatant(hero().build());
        held.applyEffect(EffectSpec.of("monster", "Pseudopod", Ending.OPEN, Condition.GRAPPLED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(12, false, 10, 1, null))));

        assertThat(everyHit(mimic, bite(AttackWhen.TARGET_HELD, false), held)).isEqualTo(4);
        assertThat(everyHit(mimic, bite(AttackWhen.TARGET_HELD, false), new Combatant(hero().build()))).isZero();
    }

    /** Whether it will have Advantage, or be the first round, or a run behind it, is not known before the turn. */
    @ParameterizedTest
    @CsvSource({"ADVANTAGE", "FIRST_ROUND"})
    void whatHangsOnTheMomentOfTheRollIsLeftOut(AttackWhen when) {
        assertThat(everyHit(monster(), bite(when, false), new Combatant(hero().build()))).isZero();
    }
}
