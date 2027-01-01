package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.build.SpeciesSheets;
import org.omnomnom.dnd.sim.domain.content.feature.DeflectAttacksFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessRageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.WildShapeFeature;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** The traits of the species in a fight: each on a creature of level 5 that the species is laid over as a kit lays it. */
class SpeciesTraitsTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final String HERO = "hero";
    private static final String FOE = "foe";
    private static final String ESCAPE = HERO + ":escape";
    private static final AttackProfile BLADE = Skirmish.melee("Blade", 5, 5);

    private static CombatantSpec.Builder base() {
        return Skirmish.spec(HERO, Side.PARTY, 50, at(6, 5)).attacks(List.of(BLADE));
    }

    private static Combatant of(Species species) {
        return new Combatant(SpeciesSheets.of(base(), species));
    }

    private static Combatant of(SpeciesOption option) {
        return new Combatant(SpeciesSheets.of(base(), option));
    }

    /** A hero of one of the three species with a condition to guard against; an elf by one of its lineages. */
    private static Combatant wary(Species species) {
        return species == Species.ELF ? of(SpeciesOption.HIGH_ELF) : of(species);
    }

    private static Combatant foe() {
        return Skirmish.foe(FOE, at(5, 5));
    }

    /** A seed of which the stream of this name rolls low and then high. */
    private static long seedOfLowThenHigh(String label) {
        return LongStream.range(0, 10_000)
                .filter(seed -> {
                    var stream = new LabeledRandom(seed).stream(label);
                    return Dice.rollDie(stream, 20) <= 5 && Dice.rollDie(stream, 20) >= 15;
                })
                .findFirst().orElseThrow();
    }

    /** A seed whose stream of this name rolls a 1 first and something else after it. */
    private static long seedOfAOne(String label) {
        return LongStream.range(0, 10_000)
                .filter(seed -> {
                    var stream = new LabeledRandom(seed).stream(label);
                    return Dice.rollDie(stream, 20) == 1 && Dice.rollDie(stream, 20) != 1;
                })
                .findFirst().orElseThrow();
    }

    private static int face(long seed, String label, int which) {
        var stream = new LabeledRandom(seed).stream(label);
        for (int before = 1; before < which; before++) {
            Dice.rollDie(stream, 20);
        }
        return Dice.rollDie(stream, 20);
    }

    /** The d20 that a save of this creature comes to, with the dice of a seed that rolls low and then high. */
    private static int saveRoll(Combatant hero, SavingThrow save) {
        long seed = seedOfLowThenHigh("save");
        return new Rolls(Skirmish.seeded(seed, OPEN, hero).ctx()).save("save", hero, save, "save").d20();
    }

    private static boolean hasAdvantageOn(Combatant hero, SavingThrow save) {
        return saveRoll(hero, save) >= 15;
    }

    private static SavingThrow spellOf(Ability ability, Condition condition) {
        return SavingThrow.askedBy(new SpellKind.Control(ability, condition, 1, true, null, null), 10);
    }

    // ---- saving throws -------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"DWARF, POISONED", "ELF, CHARMED", "HALFLING, FRIGHTENED"})
    void aSaveAgainstTheConditionOfItsTraitHasAdvantage(Species species, Condition condition) {
        Combatant hero = wary(species);

        assertThat(hasAdvantageOn(hero, spellOf(Ability.CON, condition))).isTrue();
        assertThat(hasAdvantageOn(of(Species.ORC), spellOf(Ability.CON, condition))).isFalse();
        assertThat(hasAdvantageOn(hero, spellOf(Ability.CON, Condition.PRONE))).isFalse();
        // damage and nothing else
        assertThat(hasAdvantageOn(hero, SavingThrow.against(Ability.CON, 10).withDamageAtStake(20))).isFalse();
        // one of two conditions of an effect is enough
        assertThat(hasAdvantageOn(hero, SavingThrow.against(Ability.CON, 10).withConditions(Condition.PRONE, condition))).isTrue();
    }

    @ParameterizedTest
    @CsvSource({"DWARF, POISONED", "ELF, CHARMED", "HALFLING, FRIGHTENED"})
    void theSaveAtTheEndOfItsTurnHasTheAdvantageToo(Species species, Condition condition) {
        assertThat(stillHas(wary(species), condition)).isFalse();
        assertThat(stillHas(of(Species.ORC), condition)).isTrue();
    }

    /** Whether the condition of a monster's effect is still on the hero after the save at the end of its turn. */
    private static boolean stillHas(Combatant hero, Condition condition) {
        String label = "turn";
        Skirmish skirmish = Skirmish.seeded(seedOfLowThenHigh(label), OPEN, hero, foe());
        skirmish.effects().apply(hero, EffectSpec.of(FOE, "Venom", Ending.OPEN, condition)
                .repeating(new RepeatSave(Ability.CON, 10, true)));
        skirmish.effects().endOfTurnOf(hero, label);
        return hero.hasCondition(condition);
    }

    @ParameterizedTest
    @CsvSource({"INT, true", "WIS, true", "CHA, true", "STR, false", "DEX, false", "CON, false"})
    void aGnomeHasAdvantageOnTheSavesOfThreeAbilities(Ability ability, boolean cunning) {
        assertThat(hasAdvantageOn(of(SpeciesOption.ROCK_GNOME), SavingThrow.against(ability, 10))).isEqualTo(cunning);
    }

    @Test
    void aDeathSaveIsNoneOfAnAbility() {
        Combatant gnome = of(SpeciesOption.FOREST_GNOME);
        gnome.setHp(0);
        String label = "death:" + HERO;
        long seed = seedOfLowThenHigh(label);

        assertThat(new Rolls(Skirmish.seeded(seed, OPEN, gnome).ctx()).deathSave(gnome).d20()).isEqualTo(face(seed, label, 1));
    }

    // ---- Luck ----------------------------------------------------------------------------------

    private static int attackRoll(Combatant hero, long seed) {
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.seeded(seed, OPEN, hero, foe);
        skirmish.turnOf(hero, SPEED).attack(foe, BLADE);
        return skirmish.of(CombatEvent.Attack.class).getFirst().d20();
    }

    @Test
    void aHalflingRollsItsOneAgainWhereADwarfKeepsIt() {
        String label = HERO + ":Blade:" + FOE;
        long seed = seedOfAOne(label);

        assertThat(attackRoll(of(Species.HALFLING), seed)).isEqualTo(face(seed, label, 2));
        assertThat(attackRoll(of(Species.DWARF), seed)).isEqualTo(1);
    }

    @Test
    void aHalflingRollsItsOneAgainOnTheSecondRollOfADeathSave() {
        String label = "death:" + HERO;
        long seed = LongStream.range(0, 100_000)
                .filter(s -> face(s, label, 1) > 1 && face(s, label, 1) < 10
                        && face(s, label + ":reroll", 1) == 1 && face(s, label + ":reroll", 2) != 1)
                .findFirst().orElseThrow();

        assertThat(secondDeathSave(Species.HALFLING, seed)).isEqualTo(face(seed, label + ":reroll", 2));
        assertThat(secondDeathSave(Species.DWARF, seed)).isEqualTo(1);
    }

    /** The d20 a death save comes to for a fighter with Indomitable whom one more failure kills. */
    private static int secondDeathSave(Species species, long seed) {
        CombatantSpec.Builder fighter = base().resources(List.of(ResourceSpec.longRest(ResourceIds.INDOMITABLE, 1)))
                .features(List.of(() -> new IndomitableFeature(9)));
        Combatant dying = new Combatant(SpeciesSheets.of(fighter, species));
        dying.setHp(0);
        dying.setDeathFailures(2);
        return new Rolls(Skirmish.seeded(seed, OPEN, dying).ctx()).deathSave(dying).d20();
    }

    // ---- grips ---------------------------------------------------------------------------------

    private static boolean escapes(Combatant hero, boolean atDisadvantage, boolean inAGrip) {
        return new Rolls(Skirmish.seeded(seedOfLowThenHigh(ESCAPE), OPEN, hero).ctx())
                .escapes(hero, 12, atDisadvantage, false, inAGrip);
    }

    @Test
    void aGoliathBreaksAGripWithAdvantageAndNotASpellsHold() {
        Combatant goliath = of(SpeciesOption.STONES_ENDURANCE);

        assertThat(escapes(goliath, false, true)).isTrue();
        assertThat(escapes(of(Species.ORC), false, true)).isFalse();
        assertThat(escapes(goliath, false, false)).isFalse();
        assertThat(escapes(goliath, true, true)).isFalse();
    }

    // ---- Relentless Endurance ------------------------------------------------------------------

    private static Skirmish struck(Combatant hero, int damage) {
        AttackProfile fist = AttackProfile.builder("Fist", AttackKind.MELEE, 20, Dice.of(0, 1, damage), DamageType.COLD).build();
        Combatant foe = Skirmish.foe(FOE, at(5, 5), fist);
        Skirmish skirmish = Skirmish.on(OPEN, hero, foe);
        skirmish.turnOf(foe, SPEED).attack(hero, fist);
        return skirmish;
    }

    private static List<String> used(Skirmish skirmish) {
        return skirmish.of(CombatEvent.AbilityUse.class).stream().map(CombatEvent.AbilityUse::ability).toList();
    }

    @Test
    void anOrcStaysUpOnceBetweenLongRests() {
        Combatant orc = of(Species.ORC);
        Skirmish first = struck(orc, 60);

        assertThat(orc.hp()).isEqualTo(1);
        assertThat(used(first)).containsExactly("Relentless Endurance");
        assertThat(first.of(CombatEvent.Heal.class)).isEmpty();
        orc.shortRest();
        orc.setHp(5);
        struck(orc, 10);
        assertThat(orc.hp()).isZero();

        orc.longRest();
        orc.setHp(5);
        struck(orc, 10);
        assertThat(orc.hp()).isEqualTo(1);
    }

    @Test
    void damageThatKillsOutrightLeavesAnOrcDown() {
        Combatant orc = of(Species.ORC);
        orc.setHp(5);
        Skirmish skirmish = struck(orc, 55);

        assertThat(orc.hp()).isZero();
        assertThat(used(skirmish)).isEmpty();
    }

    @Test
    void aRagingOrcThatFailsItsRelentlessRageStaysUpAsAnOrc() {
        RageFeature rage = new RageFeature(3, false);
        CombatantSpec.Builder barbarian = base().saveBonuses(Map.of(Ability.CON, -200))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.RAGE, 5),
                        new ResourceSpec(ResourceIds.RELENTLESS_RAGE, ResourceIds.RELENTLESS_RAGE_USES, Recharge.FULL, Recharge.FULL)))
                .features(List.of(() -> rage, () -> new RelentlessRageFeature(11)));
        Combatant orc = new Combatant(SpeciesSheets.of(barbarian, Species.ORC));
        orc.setHp(10);
        rage.startAsBonusAction(orc);

        Skirmish skirmish = struck(orc, 30);

        assertThat(orc.hp()).isEqualTo(1);
        assertThat(used(skirmish)).containsExactly("Relentless Rage", "Relentless Endurance");
    }

    // ---- ground that hurts ---------------------------------------------------------------------

    private static final Dice THORN = Dice.of(2, 4);

    /** The hero walks 15 feet through thorns that a druid far off keeps up. */
    private static Skirmish throughThorns(Combatant hero) {
        Combatant druid = Skirmish.foe("druid", at(20, 0));
        Skirmish walk = Skirmish.on(OPEN, druid, hero);
        walk.ctx().grounds().lay(new Ground("druid", "Spike Growth", Set.of(at(7, 5), at(8, 5), at(9, 5)), true,
                new Ground.Harm(THORN, DamageType.PIERCING)));
        druid.setConcentratingOn("spike-growth");
        walk.resolvers().movement().move(hero, Skirmish.route(at(6, 5), at(7, 5), at(8, 5), at(9, 5)), new TurnResources(30, 0));
        return walk;
    }

    @Test
    void anOrcThatStoodUpOnThornsFallsAtTheNextFiveFeet() {
        Combatant orc = of(Species.ORC);
        orc.setHp(2);
        Skirmish walk = throughThorns(orc);

        assertThat(used(walk)).containsExactly("Relentless Endurance", "Spike Growth", "Spike Growth");
        assertThat(orc.hp()).isZero();
        assertThat(orc.position()).isEqualTo(at(8, 5));
    }

    @Test
    void thornsAreHalvedByAResistanceToPiercingAndNotByTheOneOfADwarf() {
        var stream = new LabeledRandom(Skirmish.SEED).stream("druid:Spike Growth:ground");
        List<Integer> steps = List.of(THORN.roll(stream), THORN.roll(stream), THORN.roll(stream));
        Combatant dwarf = of(Species.DWARF);
        Combatant hardened = new Combatant(SpeciesSheets.of(
                base().damageResponses(Map.of(DamageType.PIERCING, DamageResponse.RESISTANT)), Species.DWARF));

        throughThorns(dwarf);
        throughThorns(hardened);

        assertThat(dwarf.maxHp() - dwarf.hp()).isEqualTo(steps.stream().mapToInt(Integer::intValue).sum());
        assertThat(hardened.maxHp() - hardened.hp()).isEqualTo(steps.stream().mapToInt(roll -> roll / 2).sum());
    }

    // ---- Fire's Burn ---------------------------------------------------------------------------

    private static int dealtBy(Combatant hero, Combatant foe, long seed, AttackProfile attack) {
        Skirmish skirmish = Skirmish.seeded(seed, OPEN, hero, foe);
        int before = foe.hp();
        skirmish.turnOf(hero, SPEED).attack(foe, attack);
        return before - foe.hp();
    }

    private static int burnsIn(Combatant goliath, int hits) {
        int burnt = 0;
        for (int hit = 0; hit < hits; hit++) {
            if (dealtBy(goliath, foe(), Skirmish.SEED, BLADE) > 5) {
                burnt++;
            }
        }
        return burnt;
    }

    @Test
    void fireBurnsAsOftenAsTheProficiencyBonusBetweenLongRests() {
        Combatant goliath = of(SpeciesOption.FIRES_BURN);

        assertThat(burnsIn(goliath, 4)).isEqualTo(3);
        goliath.shortRest();
        assertThat(burnsIn(goliath, 1)).isZero();
        goliath.longRest();
        assertThat(burnsIn(goliath, 4)).isEqualTo(3);
    }

    /** A seed whose attack of this name rolls a natural 20. */
    private static long seedOfACrit(String label) {
        return LongStream.range(0, 10_000).filter(seed -> face(seed, label, 1) == 20).findFirst().orElseThrow();
    }

    @Test
    void aCritDoublesTheDieOfTheFire() {
        String label = HERO + ":Blade:" + FOE;
        long seed = seedOfACrit(label);
        var damage = new LabeledRandom(seed).stream(label + ":dmg");
        int fire = Dice.rollDie(damage, 10) + Dice.rollDie(damage, 10);

        // the 5 of the blade has no die, so the crit leaves it as it is
        assertThat(dealtBy(of(SpeciesOption.FIRES_BURN), foe(), seed, BLADE)).isEqualTo(5 + fire);
    }

    @Test
    void noFireOnAMissAndNoneOnATargetThatItCannotHurt() {
        Combatant goliath = of(SpeciesOption.FIRES_BURN);
        Combatant armoured = new Combatant(Skirmish.spec(FOE, Side.ENEMY, 100, at(5, 5)).build().toBuilder().ac(60).build());
        Combatant immune = new Combatant(Skirmish.spec(FOE, Side.ENEMY, 100, at(5, 5))
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).build());

        assertThat(dealtBy(goliath, armoured, seedOfLowThenHigh(HERO + ":Blade:" + FOE), BLADE)).isZero();
        assertThat(dealtBy(goliath, immune, Skirmish.SEED, BLADE)).isEqualTo(5);
        assertThat(goliath.resourceCount(ResourceIds.GIANT_ANCESTRY)).isEqualTo(3);
    }

    // ---- Heroic Inspiration --------------------------------------------------------------------

    /** A save that no roll of these creatures makes, against something that takes their turns. */
    private static final SavingThrow HOPELESS = SavingThrow.askedBy(new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 1, true, null, null), 40);

    private static List<String> rerolls(Combatant hero) {
        Skirmish skirmish = Skirmish.on(OPEN, hero);
        new Rolls(skirmish.ctx()).save("save", hero, HOPELESS, "save");
        return used(skirmish);
    }

    @Test
    void aHumanRollsOneFailedSaveAgainBetweenLongRests() {
        Combatant human = of(Species.HUMAN);

        assertThat(rerolls(human)).containsExactly("Heroic Inspiration");
        assertThat(rerolls(human)).isEmpty();
        human.shortRest();
        assertThat(rerolls(human)).isEmpty();
        human.longRest();
        assertThat(rerolls(human)).containsExactly("Heroic Inspiration");
        assertThat(rerolls(of(Species.ORC))).isEmpty();
    }

    @Test
    void theNewRollOfAHumanCounts() {
        long seed = seedOfLowThenHigh("save");
        // the second stream is the reroll's own; a save of 0 succeeds with any face
        Combatant human = of(Species.HUMAN);
        SavingThrow held = SavingThrow.askedBy(new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 1, true, null, null), face(seed, "save", 1) + 1);
        AttackResolver.SaveResult result = new Rolls(Skirmish.seeded(seed, OPEN, human).ctx()).save("save", human, held, "save");

        assertThat(result.d20()).isEqualTo(face(seed, "save:reroll", 1));
    }

    @Test
    void theClassRollsAgainBeforeHeroicInspirationDoes() {
        CombatantSpec.Builder fighter = base().resources(List.of(ResourceSpec.longRest(ResourceIds.INDOMITABLE, 1)))
                .features(List.of(() -> new IndomitableFeature(9)));
        Combatant human = new Combatant(SpeciesSheets.of(fighter, Species.HUMAN));

        assertThat(rerolls(human)).containsExactly("Indomitable");
        assertThat(rerolls(human)).containsExactly("Heroic Inspiration");
    }

    @Test
    void aHumanRollsADeathSaveAgain() {
        Combatant human = of(Species.HUMAN);
        human.setHp(0);
        human.setDeathFailures(2);
        String label = "death:" + HERO;
        long seed = seedOfLowThenHigh(label);
        Skirmish skirmish = Skirmish.seeded(seed, OPEN, human);

        new Rolls(skirmish.ctx()).deathSave(human);

        assertThat(used(skirmish)).containsExactly("Heroic Inspiration");
    }

    /** A seed whose roll of the Blade is a 1 and whose new roll of it hits. */
    private static long seedOfAMissThenAHit() {
        String label = HERO + ":Blade:" + FOE;
        return LongStream.range(0, 10_000).filter(seed -> face(seed, label, 1) == 1 && face(seed, label + ":reroll", 1) >= 10)
                .findFirst().orElseThrow();
    }

    /** A turn of the hero in the given round, on which it attacks the foe; returns the damage done. */
    private static int attacksInRound(Combatant hero, int round, AttackProfile attack) {
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.seeded(seedOfAMissThenAHit(), OPEN, hero, foe);
        for (int started = 0; started < round; started++) {
            skirmish.ctx().nextRound();
        }
        skirmish.turnOf(hero, SPEED).attack(foe, attack);
        return foe.maxHp() - foe.hp();
    }

    @Test
    void aHumanRollsAMissedLastAttackAgainFromTheSecondRound() {
        Combatant early = of(Species.HUMAN);
        assertThat(attacksInRound(early, 1, BLADE)).isZero();
        assertThat(early.resourceCount(ResourceIds.HEROIC_INSPIRATION)).isEqualTo(1);

        Combatant human = of(Species.HUMAN);
        assertThat(attacksInRound(human, 2, BLADE)).isEqualTo(5);
        assertThat(human.resourceCount(ResourceIds.HEROIC_INSPIRATION)).isZero();
        assertThat(attacksInRound(human, 3, BLADE)).isZero();
        assertThat(attacksInRound(of(Species.ORC), 2, BLADE)).isZero();
    }

    @Test
    void aMissThatIsNotTheLastOfTheTurnIsNotRolledAgain() {
        Combatant human = new Combatant(SpeciesSheets.of(base().extraAttacks(1), Species.HUMAN));

        assertThat(attacksInRound(human, 2, BLADE)).isZero();
        assertThat(human.resourceCount(ResourceIds.HEROIC_INSPIRATION)).isEqualTo(1);
    }

    @Test
    void aMissBeforeAnActionSurgeIsNotTheLastOfTheTurnEither() {
        Combatant human = new Combatant(SpeciesSheets.of(
                base().resources(List.of(new ResourceSpec(ResourceIds.ACTION_SURGE, 1, Recharge.FULL, Recharge.FULL))),
                Species.HUMAN));

        assertThat(attacksInRound(human, 2, BLADE)).isZero();
        assertThat(human.resourceCount(ResourceIds.HEROIC_INSPIRATION)).isEqualTo(1);
    }

    @Test
    void aRollWithDisadvantageIsNotRolledAgain() {
        // a bow beside an enemy
        Combatant human = of(Species.HUMAN);

        attacksInRound(human, 2, Skirmish.ranged("Blade", 5));

        assertThat(human.resourceCount(ResourceIds.HEROIC_INSPIRATION)).isEqualTo(1);
    }

    // ---- one die of two ------------------------------------------------------------------------

    /**
     * A seed whose first roll and new roll of this name fall as asked, die by die: {@code +} for a face of 15 or more,
     * {@code -} for one of 5 or less.
     */
    private static long seedOf(String label, String first, String again) {
        return LongStream.range(0, 100_000)
                .filter(seed -> falls(seed, label, first) && falls(seed, label + ":reroll", again))
                .findFirst().orElseThrow();
    }

    private static boolean falls(long seed, String label, String dice) {
        return IntStream.range(0, dice.length()).allMatch(die -> {
            int face = face(seed, label, die + 1);
            return dice.charAt(die) == '+' ? face >= 15 : face <= 5;
        });
    }

    /** A save of the hero that a face of 11 or more makes, with these circumstances beside what it brings. */
    private static AttackResolver.SaveResult saves(Skirmish skirmish, Combatant hero, Circumstances also) {
        SavingThrow even = SavingThrow.askedBy(new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 1, true, null, null),
                hero.saveBonus(Ability.WIS) + 11);
        return new Rolls(skirmish.ctx()).save("save", hero, even, "save", also);
    }

    /** The SRD lets one die be rolled again, not both: the other one had missed too, so the new die alone decides. */
    @ParameterizedTest
    @CsvSource({"-+, 0", "+-, 5"})
    void aMissWithAdvantageIsRolledAgainWithOneDie(String again, int damage) {
        Combatant human = of(Species.HUMAN);
        // the blade, at +20, misses it with 5 or less and hits it with 15 or more
        Combatant foe = new Combatant(Skirmish.spec(FOE, Side.ENEMY, 100, at(5, 5)).build().toBuilder().ac(30).build());
        foe.addCondition(Condition.RESTRAINED);
        Skirmish skirmish = Skirmish.seeded(seedOf(HERO + ":Blade:" + FOE, "--", again), OPEN, human, foe);
        skirmish.ctx().nextRound();
        skirmish.ctx().nextRound();

        skirmish.turnOf(human, SPEED).attack(foe, BLADE);

        assertThat(foe.maxHp() - foe.hp()).isEqualTo(damage);
        assertThat(human.resourceCount(ResourceIds.HEROIC_INSPIRATION)).isZero();
    }

    @ParameterizedTest
    @CsvSource({"-+, false", "+-, true"})
    void aFailedSaveWithAdvantageIsRolledAgainWithOneDie(String again, boolean made) {
        Combatant human = of(Species.HUMAN);
        Skirmish skirmish = Skirmish.seeded(seedOf("save", "--", again), OPEN, human);

        AttackResolver.SaveResult result = saves(skirmish, human, new Circumstances(true, false));

        assertThat(result.success()).isEqualTo(made);
        assertThat(used(skirmish)).containsExactly("Heroic Inspiration");
    }

    /** With Disadvantage the die that made the number stays, and the other one is rolled again. */
    @ParameterizedTest
    @CsvSource({"+-, +-, true", "-+, +-, true", "+-, -+, false"})
    void aFailedSaveWithDisadvantageRollsAgainTheDieThatFailed(String first, String again, boolean made) {
        Combatant human = of(Species.HUMAN);
        Skirmish skirmish = Skirmish.seeded(seedOf("save", first, again), OPEN, human);

        AttackResolver.SaveResult result = saves(skirmish, human, new Circumstances(false, true));

        assertThat(result.success()).isEqualTo(made);
        assertThat(used(skirmish)).containsExactly("Heroic Inspiration");
    }

    @Test
    void aHumanKeepsHeroicInspirationWhereNoOneDieCanMakeTheSave() {
        Combatant human = of(Species.HUMAN);
        Skirmish skirmish = Skirmish.seeded(seedOf("save", "--", "++"), OPEN, human);

        AttackResolver.SaveResult result = saves(skirmish, human, new Circumstances(false, true));

        assertThat(result.success()).isFalse();
        assertThat(used(skirmish)).isEmpty();
        assertThat(human.resourceCount(ResourceIds.HEROIC_INSPIRATION)).isEqualTo(1);
    }

    // ---- in the form of a Beast ----------------------------------------------------------------

    private static final CombatantSpec CAT = Skirmish.spec("cat", Side.ENEMY, 20, at(1, 1)).speedFt(40).build();

    private static Combatant druid(Object species) {
        CombatantSpec.Builder druid = base().resources(List.of(new ResourceSpec(ResourceIds.WILD_SHAPE, 2, Recharge.of(1), Recharge.FULL)))
                .features(List.of(() -> new WildShapeFeature(CAT, 5)));
        CombatantSpec laid = species instanceof SpeciesOption option ? SpeciesSheets.of(druid, option)
                : SpeciesSheets.of(druid, (Species) species);
        return new Combatant(laid);
    }

    @ParameterizedTest
    @EnumSource(names = {"DWARF", "ELF", "HALFLING"})
    void theAdvantageOfATraitRestsInTheFormOfABeast(Species species) {
        Condition condition = switch (species) {
            case DWARF -> Condition.POISONED;
            case ELF -> Condition.CHARMED;
            default -> Condition.FRIGHTENED;
        };
        Combatant druid = species == Species.ELF ? druid(SpeciesOption.HIGH_ELF) : druid(species);
        druid.enterForm(CAT);

        assertThat(hasAdvantageOn(druid, spellOf(Ability.CON, condition))).isFalse();
        druid.clearForm();
        assertThat(hasAdvantageOn(druid, spellOf(Ability.CON, condition))).isTrue();
    }

    @Test
    void luckTheGripResistanceAndSpeedRestInTheFormOfABeast() {
        Combatant halfling = druid(Species.HALFLING);
        Combatant goliath = druid(SpeciesOption.FIRES_BURN);
        Combatant red = druid(SpeciesOption.RED_DRAGON);
        halfling.enterForm(CAT);
        goliath.enterForm(CAT);
        red.enterForm(CAT);

        assertThat(halfling.rerollsOnes()).isFalse();
        assertThat(goliath.advantageOnGrips()).isFalse();
        assertThat(goliath.speedFt()).isEqualTo(40);
        assertThat(dealtBy(goliath, foe(), Skirmish.SEED, BLADE)).isEqualTo(5);
        assertThat(red.damageResponseFor(DamageType.FIRE)).isEqualTo(DamageResponse.NORMAL);

        halfling.clearForm();
        goliath.clearForm();
        red.clearForm();
        assertThat(halfling.rerollsOnes()).isTrue();
        assertThat(goliath.advantageOnGrips()).isTrue();
        assertThat(goliath.speedFt()).isEqualTo(35);
        assertThat(red.damageResponseFor(DamageType.FIRE)).isEqualTo(DamageResponse.RESISTANT);
    }

    @Test
    void theStandAndTheRerollRestInTheFormOfABeast() {
        Combatant orc = druid(Species.ORC);
        orc.enterForm(CAT);
        orc.setHp(5);
        assertThat(used(struck(orc, 10))).doesNotContain("Relentless Endurance");
        assertThat(orc.resourceCount(ResourceIds.RELENTLESS_ENDURANCE)).isEqualTo(1);

        Combatant human = druid(Species.HUMAN);
        human.enterForm(CAT);
        assertThat(rerolls(human)).isEmpty();
        assertThat(human.features()).extracting(feature -> feature.rerollsLeft(human)).containsOnly(0);
        human.clearForm();
        assertThat(rerolls(human)).containsExactly("Heroic Inspiration");
    }

    @Test
    void theResistanceOfTheDwarfAddsNothingToOneItHas() {
        Combatant dwarf = new Combatant(SpeciesSheets.of(
                base().damageResponses(Map.of(DamageType.POISON, DamageResponse.IMMUNE)), Species.DWARF));
        Set<DamageResponse> both = Set.of(dwarf.damageResponseFor(DamageType.POISON));

        assertThat(both).containsExactly(DamageResponse.IMMUNE);
    }

    /** A reaction takes its share first and the Resistance of the ancestry halves what is left: none of it is lost twice. */
    @Test
    void aDragonbornWhoDeflectsTakesHalfOfWhatIsLeft() {
        int die = Dice.rollDie(new LabeledRandom(Skirmish.SEED).stream(HERO + ":deflect"), 10);
        Combatant monk = new Combatant(SpeciesSheets.of(
                base().features(List.of(() -> new DeflectAttacksFeature(13, true))), SpeciesOption.RED_DRAGON));
        int reduction = die + monk.abilityMod(Ability.DEX) + 13;
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, monk, foe);

        int taken = skirmish.applier()
                .landHit(foe, monk, new Damage(List.of(new Damage.Component(DamageType.FIRE, 40)), false)).dealt();

        assertThat(taken).isEqualTo((40 - reduction) / 2);
    }
}
