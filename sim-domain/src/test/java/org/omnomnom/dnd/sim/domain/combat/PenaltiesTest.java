package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.Limits.Penalties;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** What an effect takes off its bearer's Armor Class and its rolls ({@link Penalties}). */
class PenaltiesTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final String HERO = "hero";
    private static final String OGRE = "ogre";
    private static final String DRAGON = "dragon";
    private static final String GIGGLING = "Giggling Magic";
    private static final int SPEED = 30;
    private static final int HP = 100;
    private static final int ROLLS = 12;
    /** A penalty that is no roll, so that what a test expects can be written down. */
    private static final Dice THREE = Dice.of(0, 1, 3);

    private static final Penalties OFF_ATTACKS_AND_CHECKS = new Penalties(0, THREE, false, false, null);
    private static final Penalties OFF_DAMAGE = new Penalties(0, null, false, false, THREE);
    private static final Penalties OFF_AC = new Penalties(2, null, false, false, null);
    private static final Penalties ON_CONCENTRATION = new Penalties(0, null, true, false, null);
    private static final Penalties ON_STRENGTH = new Penalties(0, null, false, true, null);

    private final Combatant ogre = Skirmish.foe(OGRE, at(3, 2));

    private static CombatantSpec.Builder aHero() {
        return Skirmish.spec(HERO, Side.PARTY, HP, at(2, 2)).extraAttacks(ROLLS - 1);
    }

    private static void burden(Combatant bearer, String source, String name, Penalties penalties) {
        bearer.effects().apply(EffectSpec.of(source, name, Ending.endOfTurnOf(bearer.id())).limiting(Limits.NONE.withPenalties(penalties)), 0);
    }

    private static Combatant burdened(CombatantSpec.Builder spec, Penalties penalties) {
        Combatant c = new Combatant(spec.build());
        burden(c, DRAGON, GIGGLING, penalties);
        return c;
    }

    // ---- attack rolls and checks -------------------------------------------------------------------

    /** A blow at +5 for 1 damage, with an ability that decides whether it is one with Strength. */
    private static AttackProfile blow(String name, Ability with) {
        return AttackProfile.builder(name, AttackKind.MELEE, 5, Dice.of(0, 1, 1), DamageType.SLASHING)
                .wielding(with, AttackProfile.Hold.IN_HAND).build();
    }

    private List<CombatEvent.Attack> twelveBlows(Combatant hero, Combatant target, Ability with) {
        Skirmish skirmish = Skirmish.on(OPEN, hero, target);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        for (int i = 0; i < ROLLS; i++) {
            assertThat(turn.attack(target, blow("Blow " + i, with))).isPresent();
        }
        return skirmish.of(CombatEvent.Attack.class);
    }

    private static Combatant ofArmorClass(int ac) {
        return new Combatant(CombatantSpec.builder(OGRE, OGRE, Side.ENEMY, 5, AbilityScores.allTens(), ac, HP).position(at(3, 2)).build());
    }

    @Test
    void whatIsTakenOffAnAttackRollMakesItMissAndLeavesTheFaceAsItIs() {
        List<CombatEvent.Attack> free = twelveBlows(new Combatant(aHero().build()), ofArmorClass(15), Ability.STR);
        List<CombatEvent.Attack> burdened = twelveBlows(burdened(aHero(), OFF_ATTACKS_AND_CHECKS), ofArmorClass(15), Ability.STR);

        assertThat(burdened).extracting(CombatEvent.Attack::d20).isEqualTo(free.stream().map(CombatEvent.Attack::d20).toList());
        assertThat(free).hasSize(ROLLS).allSatisfy(a -> assertThat(a.hit()).isEqualTo(a.d20() + 5 >= 15));
        assertThat(burdened).hasSize(ROLLS).allSatisfy(a -> assertThat(a.hit()).isEqualTo(a.d20() + 5 - 3 >= 15));
        assertThat(burdened.stream().filter(CombatEvent.Attack::hit).count()).isPositive().isLessThan(free.stream().filter(CombatEvent.Attack::hit).count());
    }

    /** The die is rolled anew for each attack roll, from a stream that nothing else is rolled from. */
    @Test
    void theDieOffAnAttackRollHasAStreamOfItsOwn() {
        Combatant hero = burdened(aHero(), new Penalties(0, Dice.of(1, 6), false, false, null));
        Rolls rolls = new Rolls(Skirmish.on(OPEN, hero, ogre).ctx());
        LabeledRandom same = new LabeledRandom(Skirmish.SEED);
        List<Integer> expected = new ArrayList<>();
        List<Integer> taken = new ArrayList<>();
        for (int i = 0; i < ROLLS; i++) {
            expected.add(Dice.of(1, 6).roll(same.stream("hero:less-atk:Giggling Magic:Blow:ogre")));
            taken.add(rolls.offAttack(hero, "Blow:ogre"));
        }
        assertThat(taken).isEqualTo(expected);
        assertThat(new HashSet<>(expected)).as("a roll each time").hasSizeGreaterThan(2);
    }

    /** The die of a Bless made the difference when the roll, with what comes off it, would have missed without it. */
    @Test
    void aBlessIsWorthTheHitItMakesOfARollThatSomethingComesOff() {
        Combatant hero = burdened(aHero(), OFF_ATTACKS_AND_CHECKS);
        hero.applyBuff(new BuffSpec("bless", "priest", 10, Dice.of(0, 1, 4), null, 0, false, null, false));
        Combatant target = ofArmorClass(15);
        Skirmish skirmish = Skirmish.on(OPEN, hero, target);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        IntStream.range(0, ROLLS).forEach(i -> turn.attack(target, blow("Blow " + i, Ability.STR)));
        List<CombatEvent.Attack> attacks = skirmish.of(CombatEvent.Attack.class);
        List<Integer> worth = attacks.stream().map(a -> a.d20() + 5 - 3 + 4 >= 15 && a.d20() + 5 - 3 < 15 && !a.crit() ? 1 : 0).toList();
        assertThat(skirmish.of(CombatEvent.BuffBoost.class)).extracting(CombatEvent.BuffBoost::taken).isEqualTo(worth).contains(0, 1);
    }

    /** Of what one name does only the worst counts, whichever of the two came first; what two names do adds up. */
    @Test
    void ofOneNameOnlyTheWorstCounts() {
        Combatant hero = burdened(aHero(), OFF_ATTACKS_AND_CHECKS);
        burden(hero, "ancient", GIGGLING, new Penalties(0, Dice.of(0, 1, 4), false, false, null));
        burden(hero, "a third", GIGGLING, OFF_ATTACKS_AND_CHECKS);
        Rolls rolls = new Rolls(Skirmish.on(OPEN, hero, ogre).ctx());
        assertThat(rolls.offAttack(hero, "x")).isEqualTo(4);

        burden(hero, DRAGON, "Another Name", OFF_ATTACKS_AND_CHECKS);
        assertThat(rolls.offAttack(hero, "x")).isEqualTo(7);
        assertThat(rolls.offDamage(hero, "x")).as("damage is another matter").isZero();
    }

    /** Each of the rays of a spell is an attack roll of its own; at an attack bonus of 3 they need a 12, and then a 15. */
    @Test
    void theRaysOfASpellAreAttackRollsLikeAnyOther() {
        assertThat(raysThatHit(new Combatant(caster().build()))).isEqualTo(facesOf(12)).isGreaterThan(facesOf(15));
        assertThat(raysThatHit(burdened(caster(), OFF_ATTACKS_AND_CHECKS))).isEqualTo(facesOf(15)).isPositive();
        assertThat(raysThatHit(burdened(caster(), ON_STRENGTH))).as("no spell is cast with Strength").isEqualTo(facesOf(12));
    }

    private static final Spell RAYS = new Spell("rays", "Rays", 0, Spell.CastingTime.ACTION, 120, false,
            SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 5), DamageType.FORCE).withRays(ROLLS));

    private static final Spell BURST = new Spell("burst", "Burst", 0, Spell.CastingTime.ACTION, 120, false,
            SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, 11), DamageType.FIRE, SpellKind.OnSuccess.HALF).over(new Area.Sphere(20, 120)));

    private static CombatantSpec.Builder caster() {
        return caster(RAYS, BURST);
    }

    private static CombatantSpec.Builder caster(Spell... cantrips) {
        return Skirmish.spec(HERO, Side.PARTY, HP, at(2, 2))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(cantrips), List.of(), false));
    }

    private static int raysThatHit(Combatant caster) {
        assertThat(caster.spellAttackBonus()).isEqualTo(3);
        Combatant target = new Combatant(CombatantSpec.builder(OGRE, OGRE, Side.ENEMY, 5, AbilityScores.allTens(), 15, HP).position(at(12, 2)).build());
        return Skirmish.on(OPEN, caster, target).turnOf(caster, SPEED).castSpell(RAYS, target).orElseThrow() / 5;
    }

    private static int facesOf(int atLeast) {
        int hits = 0;
        for (int ray = 0; ray < ROLLS; ray++) {
            hits += Faces.of("hero:rays:ogre:atk:" + ray).plain() >= atLeast ? 1 : 0;
        }
        return hits;
    }

    // ---- what is done with Strength ----------------------------------------------------------------

    @Test
    void onlyAttacksWithStrengthAreHindered() {
        assertThat(twelveBlows(burdened(aHero(), ON_STRENGTH), ogre, Ability.STR)).hasSize(ROLLS)
                .allSatisfy(a -> assertThat(a.d20()).isEqualTo(Faces.of("hero:" + a.weapon() + ":ogre").withDisadvantage()));
        assertThat(twelveBlows(burdened(aHero(), ON_STRENGTH), ogre, Ability.DEX)).hasSize(ROLLS)
                .allSatisfy(a -> assertThat(a.d20()).isEqualTo(Faces.of("hero:" + a.weapon() + ":ogre").plain()));
    }

    private static int face(Skirmish skirmish, Combatant saver, Ability ability, String label) {
        return new Rolls(skirmish.ctx()).save(label, saver, SavingThrow.against(ability, 10), "tag").d20();
    }

    @Test
    void ofTheSavesOnlyThoseWithStrengthAreHindered() {
        Combatant hero = burdened(aHero(), ON_STRENGTH);
        Skirmish skirmish = Skirmish.on(OPEN, hero, ogre);
        for (int i = 0; i < ROLLS; i++) {
            assertThat(face(skirmish, hero, Ability.STR, "strength " + i)).isEqualTo(Faces.of("strength " + i).withDisadvantage());
            assertThat(face(skirmish, hero, Ability.DEX, "dexterity " + i)).isEqualTo(Faces.of("dexterity " + i).plain());
        }
        Combatant giggling = burdened(aHero(), OFF_ATTACKS_AND_CHECKS);
        assertThat(new Rolls(Skirmish.on(OPEN, giggling, ogre).ctx()).save("x", giggling, SavingThrow.against(Ability.WIS, 10), "tag").total())
                .as("nothing comes off a saving throw").isEqualTo(Faces.of("x").plain());
    }

    /** A creature whose first face for an escape is well above its second. */
    private static final String CAPTIVE = IntStream.range(0, 50).mapToObj(i -> "captive " + i)
            .filter(id -> Faces.of(id + ":escape").second() + 5 < Faces.of(id + ":escape").plain()).findFirst().orElseThrow();

    /** Whether a creature of these modifiers escapes a grip of this DC. */
    private static boolean escapes(int strength, int dexterity, int dc, Penalties penalties) {
        Combatant hero = burdened(Skirmish.spec(CAPTIVE, Side.PARTY, HP, at(2, 2))
                .abilities(AbilityScores.of(10 + 2 * strength, 10 + 2 * dexterity, 10, 10, 10, 10)), penalties);
        return new Rolls(Skirmish.on(OPEN, hero, Skirmish.foe(OGRE, at(3, 2))).ctx()).escapes(hero, dc, false, false, true);
    }

    /**
     * The one ability check there is. With its Strength hindered a creature uses its Dexterity where that gives it the better
     * chance, and its Strength all the same where even two rolls with it do.
     */
    @Test
    void anEscapeIsACheckWithTheBetterOfTwoAbilitiesAsTheyAreNow() {
        Faces faces = Faces.of(CAPTIVE + ":escape");
        assertThat(escapes(3, 0, faces.plain() + 3, Penalties.NONE)).isTrue();
        assertThat(escapes(3, 0, faces.plain() + 3, OFF_ATTACKS_AND_CHECKS)).as("three less").isFalse();
        assertThat(escapes(3, 0, faces.plain(), OFF_ATTACKS_AND_CHECKS)).isTrue();

        assertThat(escapes(3, 2, faces.plain() + 2, ON_STRENGTH)).as("with Dexterity, from the first face").isTrue();
        assertThat(escapes(3, 2, faces.plain() + 3, ON_STRENGTH)).as("so its Strength does not count").isFalse();
        assertThat(escapes(20, 0, faces.withDisadvantage() + 20, ON_STRENGTH)).as("with Strength, from the lower face").isTrue();
        assertThat(escapes(20, 0, faces.withDisadvantage() + 21, ON_STRENGTH)).isFalse();
    }

    // ---- damage rolls ------------------------------------------------------------------------------

    private int blowOf(Dice first, Dice further) {
        Combatant hero = burdened(aHero(), OFF_DAMAGE);
        AttackProfile weapon = AttackProfile.builder("Mace", AttackKind.MELEE, 20, first, DamageType.BLUDGEONING)
                .extraDamage(List.of(new ExtraDamage(further, DamageType.FIRE))).build();
        return Skirmish.on(OPEN, hero, ogre).turnOf(hero, SPEED).attack(ogre, weapon).orElseThrow();
    }

    /** It comes off the first kind of damage, and what that has not got off the next; a blow deals no less than nothing. */
    @Test
    void itComesOffTheWholeOfABlowOnce() {
        assertThat(blowOf(Dice.of(0, 1, 10), Dice.of(0, 1, 6))).isEqualTo(13);
        assertThat(blowOf(Dice.of(0, 1, 1), Dice.of(0, 1, 6))).isEqualTo(4);
        assertThat(blowOf(Dice.of(0, 1, 1), Dice.of(0, 1, 1))).isZero();
        assertThat(ogre.hp()).isEqualTo(HP - 17);
    }

    @Test
    void itComesOffEachRayAndOffTheOneRollOfAnAreaOnce() {
        Combatant hero = burdened(caster(), OFF_DAMAGE);
        Combatant target = Skirmish.foe("target", at(12, 2));
        Combatant beside = Skirmish.foe("beside", at(13, 2));
        Skirmish skirmish = Skirmish.on(OPEN, hero, target, beside);

        int rays = skirmish.turnOf(hero, SPEED).castSpell(RAYS, target).orElseThrow();
        int hits = (int) IntStream.range(0, ROLLS).filter(ray -> Faces.of("hero:rays:target:atk:" + ray).plain() > 1).count();
        assertThat(rays).as("5 a ray, less 3").isEqualTo(hits * 2);

        skirmish.turnOf(hero, SPEED).castSpell(BURST, target);
        assertThat(target.hp()).isEqualTo(HP - rays - burstAt("target"));
        assertThat(beside.hp()).as("as much as the other one, by its own save").isEqualTo(HP - burstAt("beside"));
    }

    /** 11 less 3, halved on a success. */
    private static int burstAt(String victim) {
        return Faces.of("hero:burst:" + victim + ":save").plain() >= 11 ? 4 : 8;
    }

    /** 2 less 3 is nothing, and heals nobody: the sum of an area is what its victims lost. */
    @Test
    void aSpellThatRollsLessThanWhatComesOffItDealsNothing() {
        Spell spark = new Spell("spark", "Spark", 0, Spell.CastingTime.ACTION, 120, false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, 2), DamageType.FIRE, SpellKind.OnSuccess.NONE));
        Combatant hero = burdened(caster(spark), OFF_DAMAGE);
        ogre.takeDamage(10);
        assertThat(Skirmish.on(OPEN, hero, ogre).turnOf(hero, SPEED).castSpell(spark, ogre)).hasValue(0);
        assertThat(ogre.hp()).isEqualTo(HP - 10);
    }

    /** The arrow of a dragon that misses splashes for half of its damage roll, and that is a damage roll. */
    @Test
    void itComesOffWhatAMissStillDoesBeforeTheHalving() {
        Combatant dragon = burdened(Skirmish.spec(DRAGON, Side.ENEMY, HP, at(12, 2)), OFF_DAMAGE);
        Combatant hero = new Combatant(aHero().build());
        AttackProfile arrow = AttackProfile.builder("Arrow", AttackKind.RANGED, -50, Dice.of(0, 1, 11), DamageType.ACID).rangeFt(90)
                .casting(new AttackProfile.Casting(SpellMark.at(2), 1, true, null)).build();
        assertThat(arrow.usesStrength()).as("nor is a monster's spell cast with Strength").isFalse();
        assertThat(Skirmish.on(OPEN, dragon, hero).turnOf(dragon, SPEED).attack(hero, arrow)).hasValue(4);
    }

    @Test
    void itComesOffTheOneRollOfASaveActionBeforeAnyHalving() {
        SaveAction roar = new SaveAction("Roar", SaveAction.Cost.ACTION, new Area.Emanation(30), Ability.CON, 15, Dice.of(0, 1, 20),
                DamageType.THUNDER, List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant dragon = burdened(Skirmish.spec(DRAGON, Side.ENEMY, HP, at(5, 5)).saveActions(List.of(roar)), OFF_DAMAGE);
        Combatant fails = new Combatant(Skirmish.spec("fails", Side.PARTY, HP, at(6, 5)).saveBonuses(Map.of(Ability.CON, -50)).build());
        Combatant saves = new Combatant(Skirmish.spec("saves", Side.PARTY, HP, at(5, 6)).saveBonuses(Map.of(Ability.CON, 50)).build());

        assertThat(Skirmish.on(OPEN, dragon, fails, saves).turnOf(dragon, SPEED).useSaveAction(roar, fails.position())).hasValue(17 + 8);
        assertThat(List.of(fails.hp(), saves.hp())).containsExactly(HP - 17, HP - 8);
    }

    // ---- Armor Class and concentration ---------------------------------------------------------------

    @Test
    void theArmorClassIsLowerByTheWorstOfEachName() {
        Combatant hero = burdened(aHero(), OFF_AC);
        assertThat(hero.effectiveAc()).isEqualTo(1 - 2);
        burden(hero, "ancient", GIGGLING, new Penalties(1, null, false, false, null));
        assertThat(hero.effectiveAc()).isEqualTo(1 - 2);
        burden(hero, DRAGON, "Another Name", OFF_AC);
        assertThat(hero.effectiveAc()).isEqualTo(1 - 4);
        assertThat(hero.ac()).as("what it wears is what it was").isEqualTo(1);
    }

    @Test
    void onlyTheSaveToKeepAConcentrationIsHindered() {
        Combatant hero = burdened(aHero(), ON_CONCENTRATION);
        Skirmish skirmish = Skirmish.on(OPEN, hero, ogre);
        Rolls rolls = new Rolls(skirmish.ctx());
        for (int i = 0; i < ROLLS; i++) {
            assertThat(rolls.saveToConcentrate("keep " + i, hero, 10, "tag").d20()).isEqualTo(Faces.of("keep " + i).withDisadvantage());
            assertThat(face(skirmish, hero, Ability.CON, "poison " + i)).isEqualTo(Faces.of("poison " + i).plain());
        }
        Combatant free = new Combatant(aHero().build());
        assertThat(new Rolls(Skirmish.on(OPEN, free).ctx()).saveToConcentrate("keep", free, 10, "tag").d20()).isEqualTo(Faces.of("keep").plain());
    }

    // ---- as one of the limits ------------------------------------------------------------------------

    @Test
    void aPenaltyIsSomethingAndLimitsNoTurn() {
        for (Penalties one : List.of(OFF_ATTACKS_AND_CHECKS, OFF_DAMAGE, OFF_AC, ON_CONCENTRATION, ON_STRENGTH)) {
            Limits limits = Limits.NONE.withPenalties(one);
            assertThat(limits.doSomething()).as("%s", one).isTrue();
            assertThat(limits.limitTurns()).as("%s", one).isFalse();
            assertThatIllegalArgumentException().as("%s", one)
                    .isThrownBy(() -> limits.withNextAttack(Limits.NextAttack.OWN_WITH_DISADVANTAGE)).withMessageContaining("an effect of its own");
        }
        assertThat(Limits.NONE.doSomething()).isFalse();
        assertThatIllegalArgumentException().isThrownBy(() -> new Penalties(-2, null, false, false, null)).withMessageContaining("-2");
    }
}
