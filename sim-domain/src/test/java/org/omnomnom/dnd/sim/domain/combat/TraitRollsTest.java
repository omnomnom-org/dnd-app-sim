package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.ranged;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntBinaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * The traits of monsters that change a roll, in the engine. An attack or a save is made twelve times, each from a stream of
 * its own, so that a plain roll (the first face), Advantage (the higher of two) and Disadvantage (the lower) are told apart
 * by the faces the engine kept, as in {@link RollCircumstancesTest}.
 */
class TraitRollsTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final int SPEED = 30;
    private static final IntBinaryOperator PLAIN = (first, second) -> first;
    private static final IntBinaryOperator WITH_ADVANTAGE = Math::max;
    private static final IntBinaryOperator WITH_DISADVANTAGE = Math::min;
    private static final int ALWAYS = 1000;
    private static final int NEVER = -1000;
    private static final String WOLF = "wolf";
    private static final String HERO = "hero";
    private static final String GOLEM = "golem";
    private static final Feature PACK_TACTICS = new MonsterTraits.PackTactics();

    private static Combatant wolf(int hp, Feature... features) {
        Combatant wolf = new Combatant(Skirmish.spec(WOLF, Side.ENEMY, 100, at(2, 2)).extraAttacks(11)
                .features(List.of(features).stream().map(FeatureFactory::shared).toList()).build());
        wolf.setHp(hp);
        return wolf;
    }

    private static Combatant hero(int hp) {
        Combatant hero = Skirmish.hero(HERO, 100, at(3, 2));
        hero.setHp(hp);
        return hero;
    }

    private static Combatant packmate(int x) {
        return Skirmish.foe("packmate", at(x, 2));
    }

    /** Every attack of the wolf on the hero was rolled the way {@code kept} picks one of two faces. */
    private static void assertRolled(IntBinaryOperator kept, boolean ranged, Combatant wolf, Combatant hero, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(wolf, hero));
        all.addAll(List.of(others));
        Skirmish skirmish = Skirmish.on(OPEN, all.toArray(Combatant[]::new));
        TurnApi turn = skirmish.turnOf(wolf, SPEED);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            String name = "Bite " + i;
            assertThat(turn.attack(hero, ranged ? ranged(name, 0) : melee(name, 5, 0))).isPresent();
            Rng stream = new LabeledRandom(Skirmish.SEED).stream(WOLF + ":" + name + ":" + HERO);
            int first = Dice.rollD20(stream);
            expected.add(kept.applyAsInt(first, Dice.rollD20(stream)));
        }
        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::d20).containsExactlyElementsOf(expected);
    }

    // ---- Pack Tactics ------------------------------------------------------------------------------

    @Test
    void packTacticsIsAdvantageWithAnAllyWithinFiveFeetOfTheTarget() {
        assertRolled(WITH_ADVANTAGE, false, wolf(100, PACK_TACTICS), hero(100), packmate(4));
        assertRolled(PLAIN, false, wolf(100, PACK_TACTICS), hero(100), packmate(5));
        assertRolled(PLAIN, false, wolf(100), hero(100), packmate(4));
    }

    @Test
    void theWolfItselfIsNoAllyOfItsOwnAndNeitherIsTheHerosFriend() {
        assertRolled(PLAIN, false, wolf(100, PACK_TACTICS), hero(100));
        assertRolled(PLAIN, false, wolf(100, PACK_TACTICS), hero(100), Skirmish.hero("friend", 100, at(4, 2)));
    }

    @Test
    void anAllyThatIsIncapacitatedOrDownIsNoHelp() {
        for (Condition condition : List.of(Condition.INCAPACITATED, Condition.STUNNED, Condition.PARALYZED)) {
            Combatant packmate = packmate(4);
            packmate.addCondition(condition);
            assertRolled(PLAIN, false, wolf(100, PACK_TACTICS), hero(100), packmate);
        }
        Combatant down = packmate(4);
        down.setHp(0);
        assertRolled(PLAIN, false, wolf(100, PACK_TACTICS), hero(100), down);
    }

    /** Advantage twice, against the Prone hero and by its trait, and Disadvantage once: neither is left. */
    @Test
    void aPoisonedWolfThatFlanksAProneHeroRollsOneDie() {
        Combatant wolf = wolf(100, PACK_TACTICS);
        wolf.addCondition(Condition.POISONED);
        Combatant hero = hero(100);
        hero.addCondition(Condition.PRONE);
        assertRolled(PLAIN, false, wolf, hero, packmate(4));
    }

    /** A shot with the hero at arm's length has Disadvantage; an ally beside the hero makes a plain roll of it, and no more. */
    @Test
    void packTacticsCancelsTheDisadvantageOfAShotAtArmsLength() {
        assertRolled(WITH_DISADVANTAGE, true, wolf(100, PACK_TACTICS), hero(100));
        assertRolled(PLAIN, true, wolf(100, PACK_TACTICS), hero(100), packmate(4));
        assertRolled(WITH_ADVANTAGE, true, wolf(100, PACK_TACTICS), Skirmish.hero(HERO, 100, at(8, 2)), packmate(9));
    }

    // ---- traits of the Bloodied and of blood ---------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"51, false, false", "50, false, true", "1, false, true", "50, true, false"})
    void aBoarsFuryBeginsAtHalfItsHitPointsAndTheGiantBoarsIsForMelee(int hp, boolean ranged, boolean advantage) {
        IntBinaryOperator kept = advantage ? WITH_ADVANTAGE : PLAIN;
        int x = ranged ? 8 : 3;
        assertRolled(kept, ranged, wolf(hp, new MonsterTraits.Bloodied(true, false)), Skirmish.hero(HERO, 100, at(x, 2)));
        assertRolled(hp <= 50 ? WITH_ADVANTAGE : PLAIN, ranged,
                wolf(hp, new MonsterTraits.Bloodied(false, false)), Skirmish.hero(HERO, 100, at(x, 2)));
    }

    @Test
    void theSahuaginSmellsAnyBlood() {
        assertRolled(PLAIN, false, wolf(100, new MonsterTraits.BloodFrenzy()), hero(100));
        assertRolled(WITH_ADVANTAGE, false, wolf(100, new MonsterTraits.BloodFrenzy()), hero(99));
    }

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void attacksOnABlurredCreatureHaveDisadvantageUnlessItIsIncapacitated(boolean incapacitated) {
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 100, at(3, 2))
                .features(List.of(MonsterTraits.BlurredForm::new)).build());
        if (incapacitated) {
            hero.addCondition(Condition.INCAPACITATED);
        }
        assertRolled(incapacitated ? PLAIN : WITH_DISADVANTAGE, false, wolf(100), hero);
    }

    // ---- what an attack brings of itself --------------------------------------------------------------

    private static final AttackProfile PINCERS = AttackProfile.builder("Pincers", AttackKind.MELEE, 20, Dice.of(0, 1, 5), DamageType.SLASHING)
            .advantageWhen(AttackWhen.TARGET_HELD).build();

    private static int faceOf(Skirmish skirmish, Combatant attacker, Combatant target, AttackProfile attack) {
        skirmish.turnOf(attacker, SPEED).attack(target, attack);
        return skirmish.of(CombatEvent.Attack.class).getLast().d20();
    }

    private static AttackProfile withAdvantage(AttackWhen when, String name) {
        return AttackProfile.builder(name, AttackKind.MELEE, 20, Dice.of(0, 1, 0), DamageType.SLASHING).advantageWhen(when).build();
    }

    private static void assertOwnAdvantage(AttackWhen when, boolean expected, Combatant wolf, Combatant hero, int round) {
        Skirmish skirmish = Skirmish.on(OPEN, wolf, hero);
        for (int i = 0; i < round; i++) {
            skirmish.ctx().nextRound();
        }
        List<Integer> kept = new ArrayList<>();
        List<Integer> faces = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            faces.add(faceOf(skirmish, wolf, hero, withAdvantage(when, "Bite " + i)));
            Rng stream = new LabeledRandom(Skirmish.SEED).stream(WOLF + ":Bite " + i + ":" + HERO);
            int first = Dice.rollD20(stream);
            kept.add(expected ? Math.max(first, Dice.rollD20(stream)) : first);
        }
        assertThat(faces).as("%s in round %d", when, round).isEqualTo(kept);
    }

    @Test
    void anAttackHasAdvantageWhenItsOwnTextSaysSo() {
        assertOwnAdvantage(AttackWhen.TARGET_HURT, false, wolf(100), hero(100), 2);
        assertOwnAdvantage(AttackWhen.TARGET_HURT, true, wolf(100), hero(99), 2);
        assertOwnAdvantage(AttackWhen.FIRST_ROUND, true, wolf(100), hero(100), 1);
        assertOwnAdvantage(AttackWhen.FIRST_ROUND, false, wolf(100), hero(100), 2);
    }

    /** The bugbear's hammer: "with Advantage if the target is Grappled by the bugbear", whatever it seized it with. */
    @ParameterizedTest
    @CsvSource({"wolf, true", "somebody else, false"})
    void anAttackOnWhomTheAttackerHoldsHasAdvantageAndOnWhomAnotherHoldsHasNone(String holder, boolean expected) {
        Combatant hero = hero(100);
        hero.applyEffect(EffectSpec.of(holder, "Grab", Ending.OPEN, Condition.GRAPPLED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(12, false, 5, 1, null))));
        assertOwnAdvantage(AttackWhen.TARGET_HELD, expected, wolf(100), hero, 1);
        assertThat(PINCERS.advantageWhen()).isEqualTo(AttackWhen.TARGET_HELD);
    }

    /** The goblin's scimitar: "plus 2 (1d4) Slashing damage if the attack roll had Advantage". */
    @ParameterizedTest
    @CsvSource({"none, 5", "advantage, 9", "both, 5"})
    void damageForAdvantageIsDealtWhenAdvantageIsWhatIsLeft(String roll, int damage) {
        AttackProfile scimitar = AttackProfile.builder("Scimitar", AttackKind.MELEE, 20, Dice.of(0, 1, 5), DamageType.SLASHING)
                .conditionalDamage(List.of(new AttackProfile.Conditional(
                        new ExtraDamage(Dice.of(0, 1, 4), DamageType.SLASHING), AttackWhen.ADVANTAGE, false))).build();
        Combatant wolf = wolf(100);
        Combatant hero = hero(100);
        if (!roll.equals("none")) {
            hero.addCondition(Condition.PRONE);
        }
        if (roll.equals("both")) {
            wolf.addCondition(Condition.POISONED);
        }
        assertThat(Skirmish.on(OPEN, wolf, hero).turnOf(wolf, SPEED).attack(hero, scimitar)).hasValue(damage);
    }

    /** "Or" replaces the attack's own damage, "plus" is added to it, and neither counts in the attack's average. */
    @ParameterizedTest
    @CsvSource({"100, 100, 5, 5", "100, 50, 13, 5", "50, 100, 5, 9", "50, 50, 13, 9"})
    void damageForTheBloodiedReplacesOrAdds(int wolfsHp, int herosHp, int insteadFor, int plusFor) {
        AttackProfile jaws = AttackProfile.builder("Jaws", AttackKind.MELEE, 20, Dice.of(0, 1, 5), DamageType.PIERCING)
                .conditionalDamage(List.of(new AttackProfile.Conditional(
                        new ExtraDamage(Dice.of(0, 1, 13), DamageType.PIERCING), AttackWhen.TARGET_BLOODIED, true))).build();
        AttackProfile gore = AttackProfile.builder("Gore", AttackKind.MELEE, 20, Dice.of(0, 1, 5), DamageType.PIERCING)
                .conditionalDamage(List.of(new AttackProfile.Conditional(
                        new ExtraDamage(Dice.of(0, 1, 4), DamageType.PIERCING), AttackWhen.SELF_BLOODIED, false))).build();
        for (AttackProfile attack : List.of(jaws, gore)) {
            Combatant wolf = wolf(wolfsHp);
            Combatant hero = hero(herosHp);
            assertThat(Skirmish.on(OPEN, wolf, hero).turnOf(wolf, SPEED).attack(hero, attack))
                    .as(attack.name()).hasValue(attack == jaws ? insteadFor : plusFor);
            assertThat(attack.averageDamage()).isEqualTo(5);
        }
    }

    // ---- saving throws ---------------------------------------------------------------------------------

    private static Combatant golem(int save, Feature... features) {
        return new Combatant(Skirmish.spec(GOLEM, Side.ENEMY, 500, at(5, 5))
                .saveBonuses(Map.of(Ability.DEX, save, Ability.WIS, save, Ability.CON, save))
                .features(List.of(features).stream().map(FeatureFactory::shared).toList()).build());
    }

    private static void assertSaved(IntBinaryOperator kept, Combatant saver, SavingThrow save) {
        Rolls rolls = new Rolls(Skirmish.on(OPEN, saver).ctx());
        for (int i = 0; i < 12; i++) {
            Rng stream = new LabeledRandom(Skirmish.SEED).stream("save " + i);
            int first = Dice.rollD20(stream);
            assertThat(rolls.save("save " + i, saver, save, "tag").d20()).as("save %d", i)
                    .isEqualTo(kept.applyAsInt(first, Dice.rollD20(stream)));
        }
    }

    @Test
    void magicResistanceIsForWhatMagicForcesAndCancelsTheDisadvantageOfTheRestrained() {
        Feature trait = new MonsterTraits.MagicResistance();
        SavingThrow fireball = SavingThrow.against(Ability.DEX, 15).ofMagic(true);
        assertSaved(WITH_ADVANTAGE, golem(0, trait), fireball);
        assertSaved(PLAIN, golem(0, trait), SavingThrow.against(Ability.DEX, 15));
        assertSaved(PLAIN, golem(0), fireball);
        Combatant restrained = golem(0, trait);
        restrained.addCondition(Condition.RESTRAINED);
        assertSaved(PLAIN, restrained, fireball);
    }

    @Test
    void aBloodiedBerserkerSavesWithAdvantageAgainstAnything() {
        Combatant berserker = golem(0, new MonsterTraits.Bloodied(false, true));
        assertSaved(PLAIN, berserker, SavingThrow.against(Ability.CON, 15));
        berserker.setHp(250);
        assertSaved(WITH_ADVANTAGE, berserker, SavingThrow.against(Ability.CON, 15));
        Combatant boar = golem(0, new MonsterTraits.Bloodied(false, false));
        boar.setHp(250);
        assertSaved(PLAIN, boar, SavingThrow.against(Ability.CON, 15));
    }

    /** Notes the saves it is asked about, so that a test sees what each source of a save says of it. */
    private static final class Asked implements Feature {
        private final List<SavingThrow> saves = new ArrayList<>();

        @Override
        public String id() {
            return "asked";
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            saves.add(save);
            return Circumstances.NONE;
        }
    }

    private static Combatant wizard() {
        return new Combatant(Skirmish.spec("wizard", Side.PARTY, 100, at(3, 5)).abilities(AbilityScores.allTens())
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(3, 9)), List.of(SpellCatalog.FIRE_BOLT),
                        List.of(SpellCatalog.HOLD_PERSON, SpellCatalog.FIREBALL), false)).build());
    }

    private static final Rider FEAR = Rider.of(Condition.FRIGHTENED, Rider.Until.OPEN);

    @Test
    void whatForcesASaveSaysWhetherItIsMagicAndWhetherAConditionIsAtStake() {
        Asked asked = new Asked();
        Combatant golem = golem(NEVER, asked);
        Combatant wizard = wizard();
        Skirmish skirmish = Skirmish.on(OPEN, golem, wizard);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.FIREBALL, golem, 3, false);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, golem, 3, false);
        skirmish.effects().endOfTurnOf(golem, "tick");
        AttackProfile claw = AttackProfile.builder("Claw", AttackKind.MELEE, 20, Dice.of(0, 1, 1), DamageType.SLASHING).reachFt(10)
                .onHit(new Rider(Set.of(Condition.PRONE), Rider.Until.OPEN, null, Limits.NONE, new Rider.Save(Ability.CON, 10), false)).build();
        skirmish.turnOf(wizard, SPEED).attack(golem, claw);
        skirmish.resolvers().concentration().saveAgainstDamage(concentrating(golem), 3);
        assertThat(asked.saves).extracting(SavingThrow::ability, SavingThrow::magical, SavingThrow::conditionAtStake).containsExactly(
                tuple(Ability.DEX, true, false),
                tuple(Ability.WIS, true, true),
                tuple(Ability.WIS, true, true),
                tuple(Ability.CON, false, true),
                tuple(Ability.CON, false, false));
    }

    private static Combatant concentrating(Combatant c) {
        c.setConcentratingOn("something");
        return c;
    }

    private static Rider limiting(Limits limits, Rider.Save save) {
        return new Rider(Set.of(), Rider.Until.END_OF_TARGET_TURN, null, limits, save, false);
    }

    /**
     * What a failure can bring, whether a creature would spend a Legendary Resistance to be spared it, and whether it would roll again:
     * that is for what takes more from it than half a walk.
     */
    private static Stream<Arguments> whatAFailureBrings() {
        Rider oneRoll = limiting(Limits.NONE.withNextAttack(Limits.NextAttack.OWN_WITH_DISADVANTAGE), null);
        Rider fall = Rider.of(Condition.PRONE, Rider.Until.OPEN);
        Rider halfSpeed = limiting(Limits.NONE.withSpeed(Limits.Speed.HALVED), null);
        return Stream.of(
                arguments("damage alone", List.of(), false, false),
                arguments("a condition", List.of(FEAR), true, true),
                arguments("a fall", List.of(fall), true, false),
                arguments("a fall far away", List.of(fall.moving(new ForcedMove(ForcedMove.Way.AWAY, 60))), true, false),
                arguments("deafness", List.of(Rider.of(Condition.DEAFENED, Rider.Until.OPEN)), true, false),
                arguments("a fall and a condition", List.of(new Rider(Set.of(Condition.PRONE, Condition.POISONED), Rider.Until.OPEN, null, Limits.NONE, null, false)), true, true),
                arguments("a fall, and a condition", List.of(fall, FEAR), true, true),
                arguments("half the Speed", List.of(halfSpeed), true, false),
                arguments("ten feet of the Speed", List.of(limiting(Limits.NONE.withSpeed(new Limits.Speed.Slower(10)), null)), true, false),
                arguments("all the Speed", List.of(limiting(Limits.NONE.withSpeed(Limits.Speed.ZERO), null)), true, true),
                arguments("a fall and half the Speed", List.of(fall, halfSpeed), true, false),
                arguments("Reactions", List.of(limiting(Limits.NONE.withoutReactions(), null)), true, true),
                arguments("healing", List.of(limiting(Limits.NONE.withoutHealing(), null)), true, true),
                arguments("actions", List.of(limiting(Limits.NONE.withActionOrBonus(), null)), true, true),
                arguments("a grip", List.of(limiting(Limits.NONE.withHold(new Limits.Hold(13, false, 5, 1, null)), null)), true, true),
                arguments("one attack roll", List.of(oneRoll), false, false),
                arguments("one attack roll and a condition", List.of(oneRoll, FEAR), true, true));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("whatAFailureBrings")
    void aHitThatAsksForASaveHasTheSameAtStakeAsASaveAction(String what, List<Rider> riders, boolean atStake, boolean worthARoll) {
        Asked asked = new Asked();
        Combatant victim = new Combatant(Skirmish.spec(HERO, Side.PARTY, 100, at(6, 5)).features(List.of(() -> asked)).build());
        Combatant beast = new Combatant(Skirmish.spec("beast", Side.ENEMY, 100, at(5, 5)).build());
        Rider.Save save = new Rider.Save(Ability.WIS, 10);
        AttackProfile claw = AttackProfile.builder("Claw", AttackKind.MELEE, 100, Dice.of(0, 1, 1), DamageType.SLASHING).reachFt(5)
                .onHit(riders.stream().map(r -> r.after(save)).toArray(Rider[]::new)).build();
        Skirmish.on(OPEN, beast, victim).turnOf(beast, SPEED).attack(victim, claw);
        assertThat(asked.saves).as(what)
                .isEqualTo(riders.isEmpty() ? List.of() : List.of(new SavingThrow(Ability.WIS, 10, false, atStake, worthARoll, conditionsOf(riders), false, 0)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("whatAFailureBrings")
    void aSaveActionPutsAConditionAtStakeWhenAFailureLimitsMoreThanOneRoll(String what, List<Rider> riders, boolean atStake, boolean worthARoll) {
        Asked asked = new Asked();
        Combatant victim = new Combatant(Skirmish.spec(HERO, Side.PARTY, 100, at(6, 5)).features(List.of(() -> asked)).build());
        SaveAction roar = new SaveAction("Roar", SaveAction.Cost.ACTION, new Area.Emanation(30), Ability.WIS, 10, Dice.of(0, 1, 5),
                DamageType.THUNDER, List.of(), false, false, new SaveAction.Usage.AtWill(), riders, null, null);
        Combatant beast = new Combatant(Skirmish.spec("beast", Side.ENEMY, 100, at(5, 5)).saveActions(List.of(roar)).build());
        Skirmish.on(OPEN, beast, victim).turnOf(beast, SPEED).useSaveAction(roar, at(5, 5));
        assertThat(asked.saves).as(what).containsExactly(new SavingThrow(Ability.WIS, 10, false, atStake, worthARoll, conditionsOf(riders), false, 5));
    }

    /** Every condition a failure brings, which is what the save is against. */
    private static Set<Condition> conditionsOf(List<Rider> riders) {
        return riders.stream().flatMap(rider -> rider.conditions().stream()).collect(Collectors.toSet());
    }

    @Test
    void theRakshasaIsProofAgainstSpellsAndNothingIsRolled() {
        Combatant rakshasa = golem(NEVER, new MonsterTraits.GreaterMagicResistance());
        rakshasa.addCondition(Condition.PARALYZED); // which would fail a Dexterity save without a roll
        Combatant wizard = wizard();
        Skirmish skirmish = Skirmish.on(OPEN, rakshasa, wizard);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.HOLD_PERSON, rakshasa, 3, false);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.FIRE_BOLT, rakshasa);
        assertThat(skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.FIREBALL, rakshasa, 3, false).orElseThrow())
                .as("half of it all the same").isPositive();
        LabeledRandom untouched = new LabeledRandom(Skirmish.SEED);
        for (String stream : List.of("wizard:hold-person:golem:save", "wizard:fire-bolt:golem:atk:0", "wizard:fireball:golem:save")) {
            assertThat(skirmish.ctx().rng().next(stream)).as(stream).isEqualTo(untouched.next(stream));
        }
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::targets).containsExactly(0, 0, 1);
        assertThat(new Rolls(skirmish.ctx()).save("x", rakshasa, SavingThrow.against(Ability.WIS, 15), "tag").success())
                .as("a monster's roar is no spell").isFalse();
    }

    // ---- Legendary Resistance ---------------------------------------------------------------------------

    private static final CombatEvent.AbilityUse RESISTED = CombatEvent.AbilityUse.harmless(GOLEM, "Legendary Resistance", "none");

    @Test
    void legendaryResistanceTurnsAsManyFailuresAsItHasUsesAndNoneAgainstDamageAlone() {
        Combatant dragon = golem(NEVER, new MonsterTraits.LegendaryResistance(3));
        Skirmish skirmish = Skirmish.on(OPEN, dragon);
        Rolls rolls = new Rolls(skirmish.ctx());
        SavingThrow breath = SavingThrow.against(Ability.WIS, 15);
        SavingThrow hold = breath.withConditionAtStake(true);
        assertThat(rolls.save("a", dragon, breath, "tag").success()).isFalse();
        assertThat(skirmish.events()).isEmpty();
        List<Boolean> saved = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            saved.add(rolls.save("b", dragon, hold, "tag").success());
        }
        assertThat(saved).containsExactly(true, true, true, false);
        assertThat(skirmish.events()).containsExactly(RESISTED, RESISTED, RESISTED);
    }

    @Test
    void aSaveThatSucceedsSpendsNoneAndOneThatFailsWithoutARollIsTurnedToo() {
        Combatant dragon = golem(ALWAYS, new MonsterTraits.LegendaryResistance(1));
        Skirmish skirmish = Skirmish.on(OPEN, dragon);
        Rolls rolls = new Rolls(skirmish.ctx());
        SavingThrow hold = SavingThrow.against(Ability.DEX, 15).withConditionAtStake(true);
        assertThat(rolls.save("a", dragon, hold, "tag").success()).isTrue();
        assertThat(skirmish.events()).isEmpty();
        dragon.addCondition(Condition.STUNNED);
        assertThat(rolls.save("b", dragon, hold, "tag").success()).isTrue();
        assertThat(rolls.save("c", dragon, hold, "tag").success()).isFalse();
        assertThat(skirmish.events()).containsExactly(RESISTED);
    }

    /** It is worth a use to be rid of what holds it, and a fresh creature of the same stat block has them all again. */
    @Test
    void aRepeatedSaveThatFailsIsTurnedAndEndsTheEffect() {
        CombatantSpec spec = Skirmish.spec(GOLEM, Side.ENEMY, 500, at(5, 5)).saveBonuses(Map.of(Ability.WIS, NEVER))
                .features(List.of(() -> new MonsterTraits.LegendaryResistance(1))).build();
        for (int fight = 0; fight < 2; fight++) {
            Combatant dragon = new Combatant(spec);
            Skirmish skirmish = Skirmish.on(OPEN, dragon, wizard());
            dragon.applyEffect(EffectSpec.of("wizard", "Hold", new Ending.Rounds(10), Condition.PARALYZED)
                    .repeating(new RepeatSave(Ability.WIS, 15, true, true)));
            skirmish.effects().endOfTurnOf(dragon, "tick");
            assertThat(dragon.hasCondition(Condition.PARALYZED)).as("fight %d", fight).isFalse();
            assertThat(skirmish.events()).startsWith(RESISTED);
        }
    }

    // ---- Agile --------------------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void anAgileCreatureWalksAwayFromAnEnemyUnpunished(boolean agile) {
        Combatant rat = new Combatant(Skirmish.spec("rat", Side.ENEMY, 100, at(4, 2))
                .features(agile ? List.of(MonsterTraits.Agile::new) : List.of()).build());
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 100, at(3, 2)).attacks(List.of(melee("Sword", 5, 7))).build());
        Skirmish skirmish = Skirmish.on(OPEN, rat, hero);
        TurnApi turn = skirmish.turnOf(rat, SPEED);
        assertThat(turn.threats()).hasSize(agile ? 0 : 1);
        turn.move(route(at(4, 2), at(5, 2), at(6, 2)));
        assertThat(skirmish.of(CombatEvent.Opportunity.class)).hasSize(agile ? 0 : 1);
        assertThat(rat.position()).isEqualTo(at(6, 2));
    }
}
