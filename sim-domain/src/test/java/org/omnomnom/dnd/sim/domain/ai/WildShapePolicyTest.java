package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.WildShapeFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * When a druid takes the form of a Beast. Its Flame deals 10 at +3 to hit, and so is worth 6 against an Armor Class of 12, which
 * it hits with a 9 or more; a Bite that hits with +3 as well is worth the same share of its damage.
 */
class WildShapePolicyTest {

    private static final Grid FIELD = Grid.open(40, 12);
    private static final int OWN_SPEED = 30;
    private static final int SPELL_ATTACK = 3;
    private static final String FOE_ID = "foe";
    private static final String BITES_IT = "Bite at foe";
    private static final String FLAME = "Flame";
    private static final String ROARS = "Roar";
    private static final String SPRAYS = "Spray";
    private static final List<SpellcastingSpec.Slot> NO_SLOT = List.of();
    private static final TacticsWeights WEIGHTS = new TacticsWeights(2, 1, 0.1, 5);
    /** Everybody's Armor Class: the druid's spells and a Bite at its bonus hit it six times in ten. */
    private static final int AC = SPELL_ATTACK + 9;
    /** Beside the druid, which stands on cell 5. */
    private static final int BESIDE = 6;
    /** 25 ft from it: within its own Speed of 30. */
    private static final int NEAR = 10;

    private static Cell at(int x) {
        return new Cell(x, 5);
    }

    private static Dice flat(int amount) {
        return Dice.of(0, 1, amount);
    }

    private static CombatantSpec.Builder spec(String id, Side side, int x, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, hp).position(at(x));
    }

    private static AttackProfile aBite(int attackBonus, int damage) {
        return AttackProfile.builder("Bite", AttackKind.MELEE, attackBonus, flat(damage), DamageType.PIERCING).reachFt(5).build();
    }

    /** A Beast that bites so often on its turn. */
    private static CombatantSpec beast(int speedFt, int bites, AttackProfile bite) {
        AttackRoutine.Slot slot = new AttackRoutine.Slot(List.of(bite));
        return spec("beast", Side.PARTY, 0, 10).speedFt(speedFt).attacks(List.of(bite)).extraAttacks(bites - 1)
                .routines(List.of(new AttackRoutine(Collections.nCopies(bites, slot)))).build();
    }

    private static CombatantSpec aBeast(int damage) {
        return beast(OWN_SPEED, 1, aBite(SPELL_ATTACK, damage));
    }

    private static Spell aFlame() {
        return new Spell("flame", FLAME, 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> flat(10), DamageType.FIRE));
    }

    /** A druid with a mace, the Flame, Cure Wounds and Moonbeam, and one use of Wild Shape. */
    private static CombatantSpec.Builder druidSpec(CombatantSpec beast, List<SpellcastingSpec.Slot> slots) {
        return spec("druid", Side.PARTY, 5, 100)
                .attacks(List.of(AttackProfile.builder("Mace", AttackKind.MELEE, SPELL_ATTACK, flat(1), DamageType.BLUDGEONING).reachFt(5).build()))
                .spellcasting(new SpellcastingSpec(Ability.WIS, slots, List.of(aFlame()), List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.MOONBEAM), false))
                .features(List.of(() -> new WildShapeFeature(beast, 5)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.WILD_SHAPE, 1)));
    }

    /** A druid without a slot left. */
    private static Combatant aDruid(CombatantSpec beast) {
        return new Combatant(druidSpec(beast, NO_SLOT).build());
    }

    private static Combatant aDruidWithASlot(int level) {
        return new Combatant(druidSpec(aBeast(50), List.of(new SpellcastingSpec.Slot(level, 1))).build());
    }

    private static Combatant aFoe(int x) {
        return aFoe(x, 100, spec -> spec);
    }

    private static Combatant aFoe(int x, int hp, UnaryOperator<CombatantSpec.Builder> with) {
        return new Combatant(with.apply(spec(FOE_ID, Side.ENEMY, x, hp)).build());
    }

    /** What the druid does on its next turn: its attacks and its casts, in order. */
    private static List<String> deeds(Combatant druid, Combatant... others) {
        return deeds(TacticalPolicy.create(WEIGHTS), druid, others);
    }

    private static List<String> deeds(TurnPolicy policy, Combatant druid, Combatant... others) {
        return deeds(1, policy, druid, others);
    }

    private static List<String> deeds(int rounds, TurnPolicy policy, Combatant druid, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(druid));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter e = Encounter.builder(FIELD, all, new LabeledRandom(11)).policyFor(c -> c == druid ? policy : TurnPolicy.IDLE).sink(log).build();
        e.rollInitiative();
        for (int round = 0; round < rounds; round++) {
            e.runRound();
        }
        List<String> deeds = new ArrayList<>();
        for (CombatEvent event : log.events()) {
            if (event instanceof CombatEvent.Attack attack) {
                deeds.add(attack.weapon() + " at " + attack.target());
            } else if (event instanceof CombatEvent.SpellCast cast) {
                deeds.add(cast.spell());
            } else if (event instanceof CombatEvent.AbilityUse use) {
                deeds.add(use.ability());
            }
        }
        return deeds;
    }

    // ---- only without a slot --------------------------------------------------------------------

    @Test
    void withoutASlotItTakesTheFormThatIsWorthMoreAndAttacksInIt() {
        Combatant druid = aDruid(aBeast(11));

        assertThat(deeds(druid, aFoe(NEAR))).containsExactly(BITES_IT);

        assertThat(druid.activeForm()).isNotNull();
        assertThat(druid.tempHp()).isEqualTo(5);
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isZero();
    }

    /** A slot of level 2 or 3 is one for Moonbeam: it stays what it is, however strong the Beast. */
    @ParameterizedTest
    @ValueSource(ints = {2, 3})
    void whileASlotIsLeftForASpellItKeepsItsOwnForm(int slotLevel) {
        Combatant druid = aDruidWithASlot(slotLevel);

        assertThat(deeds(druid, aFoe(NEAR))).hasSize(1).doesNotContain(BITES_IT);
        assertThat(druid.activeForm()).isNull();
    }

    /**
     * A slot of level 1 is one for Cure Wounds alone. It counts while an ally lives that may need it, also one that lies at 0 Hit
     * Points too far away to be healed this turn; it does not for a druid that is alone or the last of its party.
     */
    @ParameterizedTest
    @CsvSource({"0, Flame", "10, Flame", "20, Bite at foe"})
    void aSlotThatOnlyHealsCountsWhileAnAllyLives(int damageToTheAlly, String deed) {
        Combatant druid = aDruidWithASlot(1);
        Combatant ally = new Combatant(spec("ally", Side.PARTY, 35, 10).build());
        ally.takeDamage(damageToTheAlly);
        assertThat(List.of(ally.isConscious(), ally.isAlive())).containsExactly(damageToTheAlly == 0, damageToTheAlly < 20);

        assertThat(deeds(druid, aFoe(NEAR), ally)).containsExactly(deed);
        assertThat(druid.activeForm() != null).isEqualTo(BITES_IT.equals(deed));
    }

    @Test
    void aSlotThatOnlyHealsIsNoneForADruidThatIsAlone() {
        Combatant druid = aDruidWithASlot(1);

        assertThat(deeds(druid, aFoe(NEAR))).containsExactly(BITES_IT);
        assertThat(druid.availableSlotLevels()).containsExactly(1);
    }

    /** Badly hurt by a foe that a heal outlasts, it heals itself all the same before it thinks of the Beast. */
    @Test
    void aDruidThatIsAloneStillHealsItselfFirst() {
        Combatant druid = aDruidWithASlot(1);
        druid.takeDamage(90);

        assertThat(deeds(druid, aFoe(NEAR))).containsExactly("Cure Wounds");
        assertThat(druid.activeForm()).isNull();
    }

    @Test
    void aSlotTooLowForAnySpellItKnowsIsNoSlot() {
        Combatant druid = new Combatant(druidSpec(aBeast(11), NO_SLOT)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(aFlame()),
                        List.of(SpellCatalog.MOONBEAM), false)).build());

        assertThat(deeds(druid, aFoe(NEAR))).containsExactly(BITES_IT);
    }

    // ---- what the two are worth -----------------------------------------------------------------

    /**
     * What its attacks deal more while it is Bloodied counts by the druid's own Hit Points: a Bite for 8 is worth 4.8 and one for 12 is
     * worth 7.2, against 6 of the Flame.
     */
    @ParameterizedTest
    @CsvSource({"0, Flame", "60, Bite at foe"})
    void whatTheBeastDealsWhileBloodiedCountsByTheHitPointsOfTheDruid(int lost, String deed) {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, SPELL_ATTACK, flat(8), DamageType.PIERCING).reachFt(5)
                .conditionalDamage(List.of(new AttackProfile.Conditional(new ExtraDamage(flat(4), DamageType.PIERCING), AttackWhen.SELF_BLOODIED, false)))
                .build();
        Combatant druid = aDruid(beast(OWN_SPEED, 1, bite));
        druid.takeDamage(lost);

        assertThat(deeds(druid, aFoe(NEAR))).containsExactly(deed);
    }

    @ParameterizedTest
    @CsvSource({"1, 10, Flame", "1, 11, Bite at foe", "2, 5, Flame", "2, 6, Bite at foe"})
    void theWholeActionOfTheBeastIsWeighedAgainstTheCantrip(int bites, int damage, String deed) {
        List<String> deeds = deeds(aDruid(beast(OWN_SPEED, bites, aBite(SPELL_ATTACK, damage))), aFoe(NEAR));

        assertThat(deeds).containsOnly(deed);
    }

    /**
     * Two points less to hit are 0.5 of 12 against 0.6 of 10, and two more 0.7 of 8 or 9. A natural 20 hits and a natural 1 misses,
     * so fifteen points less leave 0.05 of 119 or 121, and nine more are 0.95 of 6 or 7.
     */
    @ParameterizedTest
    @CsvSource({"1, 12, Flame", "1, 13, Bite at foe", "5, 8, Flame", "5, 9, Bite at foe",
        "-12, 119, Flame", "-12, 121, Bite at foe", "12, 6, Flame", "12, 7, Bite at foe"})
    void theBeastHitsWithTheBonusInItsStatBlock(int attackBonus, int damage, String deed) {
        assertThat(deeds(aDruid(beast(OWN_SPEED, 1, aBite(attackBonus, damage))), aFoe(NEAR))).containsExactly(deed);
    }

    /**
     * A Bite of 13 at two points less to hit. The harder the foe is to hit, the more those points weigh: against an Armor Class of 12
     * they leave 0.5 of 13 against 0.6 of 10, against one of 20 it is 0.1 against 0.2.
     */
    @ParameterizedTest
    @CsvSource({"12, Bite at foe", "20, Flame"})
    void whatTheBonusIsWorthDependsOnTheArmorClass(int armorClass, String deed) {
        assertThat(deeds(aDruid(beast(OWN_SPEED, 1, aBite(SPELL_ATTACK - 2, 13))), aFoe(NEAR, 100, spec -> spec.ac(armorClass)))).containsExactly(deed);
    }

    /** With an enemy at arm's length the Flame is rolled with Disadvantage: it is worth 6 of its 10 there. */
    @ParameterizedTest
    @CsvSource({"6, Flame", "7, Bite at foe"})
    void besideAnEnemyTheCantripIsWorthLess(int damage, String deed) {
        assertThat(deeds(aDruid(aBeast(damage)), aFoe(BESIDE))).containsExactly(deed);
    }

    /** What cannot hurt the target is worth nothing. */
    @ParameterizedTest
    @CsvSource({"FIRE, 1, Bite at foe", "PIERCING, 50, Flame"})
    void theTypeOfTheDamageCounts(DamageType immuneTo, int damage, String deed) {
        Combatant foe = aFoe(NEAR, 100, spec -> spec.damageResponses(Map.of(immuneTo, DamageResponse.IMMUNE)));

        assertThat(deeds(aDruid(aBeast(damage)), foe)).containsExactly(deed);
    }

    /** Both would take the 5 Hit Points it has left: a use of Wild Shape gains nothing. With 7 left the Bite does more. */
    @ParameterizedTest
    @CsvSource({"5, Flame", "7, Bite at foe"})
    void moreThanTheTargetHasLeftIsWorthNoMore(int hp, String deed) {
        assertThat(deeds(aDruid(aBeast(30)), aFoe(NEAR, hp, spec -> spec))).containsExactly(deed);
    }

    // ---- a part of the routine that is a save action ---------------------------------------------

    /** Who fails has Disadvantage until the turn after: half of the times, two fifths of what it deals. */
    private static SaveAction aRoar(SaveAction.Usage usage) {
        return new SaveAction(ROARS, SaveAction.Cost.ACTION, new Area.Single(15), Ability.WIS, 11, null, null, List.of(), false, false, usage,
                List.of(Rider.of(Condition.FRIGHTENED, Rider.Until.START_OF_SOURCE_TURN)), null, null);
    }

    /** "The lion makes two Rend attacks. It can replace one attack with a use of Roar." */
    private static CombatantSpec aLion(int attackBonus, int damage, SaveAction roar) {
        AttackProfile bite = aBite(attackBonus, damage);
        AttackRoutine routine = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(bite), List.of(roar)), new AttackRoutine.Slot(List.of(bite))));
        return spec("lion", Side.PARTY, 0, 10).attacks(List.of(bite)).extraAttacks(1).saveActions(List.of(roar)).routines(List.of(routine)).build();
    }

    private static CombatantSpec aLion(int damage) {
        return aLion(SPELL_ATTACK, damage, aRoar(new SaveAction.Usage.AtWill()));
    }

    private static UnaryOperator<CombatantSpec.Builder> dealing(int damage) {
        return spec -> spec.attacks(List.of(aBite(0, damage)));
    }

    /**
     * Two Bites of 4 are worth 4.8, less than the Flame's 6. A Roar at a foe that bites for 33, six times in ten, is worth 4 in place
     * of one of them: with the other that is 6.4, and at one that bites for 28 it is 5.8. Two Bites of 6 are worth more than the Flame
     * by themselves, and are made when the Roar is worth less than one of them.
     */
    @ParameterizedTest
    @CsvSource({"4, 33, Roar, Bite at foe", "4, 28, Flame,", "6, 28, Bite at foe, Bite at foe", "6, 32, Roar, Bite at foe"})
    void theBeastIsWeighedByWhatItWillDoARoarIncluded(int damage, int foeDeals, String first, String second) {
        Combatant druid = aDruid(aLion(damage));

        assertThat(deeds(druid, aFoe(NEAR, 100, dealing(foeDeals)))).isEqualTo(Stream.of(first, second).filter(Objects::nonNull).toList());
        assertThat(druid.activeForm() != null).isEqualTo(!FLAME.equals(first));
    }

    /**
     * It roars at whom it attacks. That somebody else near it would be worth a Roar is no reason to take the form: two Bites of 2 are
     * worth 2.4 and the Flame, beside an enemy, 3.6. With the dangerous one alone it roars and bites.
     */
    @Test
    void aRoarAtSomebodyElseIsNotCounted() {
        Combatant wounded = aFoe(BESIDE, 100, dealing(5));
        wounded.takeDamage(90);
        Combatant dangerous = new Combatant(spec("dangerous", Side.ENEMY, 7, 100).attacks(List.of(aBite(0, 21))).build());

        assertThat(deeds(aDruid(aLion(2)), wounded, dangerous)).containsExactly(FLAME);
        assertThat(deeds(aDruid(aLion(2)), aFoe(BESIDE, 100, dealing(21)))).containsExactly(ROARS, BITES_IT);
    }

    /**
     * An action in an area counts for all it would catch from where the druid stands. 8 damage at a save that half of them fail are
     * 4 for each: with a Bite of 2 that is 5.2 for one foe, less than the Flame, and 9.2 for two in a line.
     */
    @Test
    void anActionInAnAreaCountsForEverybodyInIt() {
        SaveAction spray = new SaveAction(SPRAYS, SaveAction.Cost.ACTION, new Area.Cone(30), Ability.DEX, 11, flat(8), DamageType.POISON, List.of(),
                false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant second = new Combatant(spec("second", Side.ENEMY, NEAR + 1, 100).build());

        assertThat(deeds(aDruid(aLion(SPELL_ATTACK, 2, spray)), aFoe(NEAR))).containsExactly(FLAME);
        assertThat(deeds(aDruid(aLion(SPELL_ATTACK, 2, spray)), aFoe(NEAR), second)).containsExactly(SPRAYS, BITES_IT);
    }

    /**
     * Two points less to hit than the druid's spells leave 5 of a Bite of 10, and a Roar at a foe that bites for 45 is worth 5.4: more
     * than that Bite and less than the 6 it would be worth at the druid's own bonus. It roars, as it was weighed.
     */
    @Test
    void inTheFormABiteIsWorthWhatItWasBefore() {
        CombatantSpec clumsy = aLion(SPELL_ATTACK - 2, 10, aRoar(new SaveAction.Usage.AtWill()));

        assertThat(deeds(aDruid(clumsy), aFoe(NEAR, 100, dealing(45)))).containsExactly(ROARS, BITES_IT);
        assertThat(deeds(aDruid(clumsy), aFoe(NEAR, 100, dealing(40)))).containsExactly(BITES_IT, BITES_IT);
    }

    /** What the Beast has used up does not count, also before the druid is that Beast again. */
    @Test
    void aRoarThatIsUsedUpIsNotCounted() {
        CombatantSpec lion = aLion(SPELL_ATTACK, 2, aRoar(new SaveAction.Usage.PerDay(1)));
        Combatant druid = new Combatant(druidSpec(lion, NO_SLOT).resources(List.of(ResourceSpec.longRest(ResourceIds.WILD_SHAPE, 2))).build());
        Combatant foe = aFoe(BESIDE, 100, dealing(40));
        TurnPolicy everyTurn = TacticalPolicy.create(WEIGHTS);
        TurnPolicy thenItLeaves = turn -> {
            everyTurn.act(turn);
            turn.self().clearForm();
        };

        assertThat(deeds(2, thenItLeaves, druid, foe)).containsExactly(ROARS, BITES_IT, FLAME);
    }

    // ---- whom it can get at ---------------------------------------------------------------------

    /** It bites 5 ft beyond where its Speed takes it: at 50 ft with a Speed of 45, and at 20 ft with one of 15, whatever the druid's is. */
    @ParameterizedTest
    @CsvSource({"45, 15, Bite at foe", "40, 15, Flame", "45, 16, Flame", "15, 9, Bite at foe", "15, 10, Flame"})
    void itIsTheSpeedOfTheBeastThatDecidesWhomItCanGetAt(int beastSpeedFt, int x, String deed) {
        Combatant druid = aDruid(beast(beastSpeedFt, 1, aBite(SPELL_ATTACK, 11)));

        assertThat(deeds(druid, aFoe(x))).containsExactly(deed);
        assertThat(druid.activeForm() != null).isEqualTo(BITES_IT.equals(deed));
    }

    /** Held, it has no movement in the form of the fastest Beast either. */
    @Test
    void aDruidThatIsHeldGetsAtNobodyInTheFormEither() {
        Combatant druid = aDruid(beast(80, 1, aBite(SPELL_ATTACK, 50)));
        druid.applyEffect(EffectSpec.of("vine", "Grasp", Ending.OPEN, Condition.GRAPPLED));

        assertThat(deeds(druid, aFoe(NEAR))).containsExactly(FLAME);
    }

    /** With its Speed halved it is a Beast of 20 ft in the form of one of 40: it bites 25 ft from where it stands and not 30. */
    @ParameterizedTest
    @CsvSource({"10, Bite at foe", "11, Flame"})
    void whatSlowsTheDruidSlowsTheBeast(int x, String deed) {
        Combatant druid = aDruid(beast(40, 1, aBite(SPELL_ATTACK, 11)));
        druid.applyEffect(EffectSpec.of("web", "Slowed", Ending.OPEN).limiting(Limits.NONE.withSpeed(Limits.Speed.HALVED)));

        assertThat(deeds(druid, aFoe(x))).containsExactly(deed);
        assertThat(druid.activeForm() != null).isEqualTo(BITES_IT.equals(deed));
    }

    /**
     * The far one is nearly down and the one to attack; the Beast gets only at the other. So the 5 Hit Points the far one has left
     * are no measure of the form, and that the other is proof against its Bite is.
     */
    @ParameterizedTest
    @CsvSource({"SLASHING, Bite at other", "PIERCING, Flame"})
    void theFormIsWeighedAgainstWhomItGetsAt(DamageType immuneTo, String deed) {
        Combatant wounded = aFoe(16);
        wounded.takeDamage(95);
        Combatant other = new Combatant(spec("other", Side.ENEMY, NEAR, 100)
                .damageResponses(Map.of(immuneTo, DamageResponse.IMMUNE)).build());

        assertThat(deeds(aDruid(aBeast(30)), wounded, other)).containsExactly(deed);
    }

    /** Neither the Flame nor the Bite does anything to it from here: it closes in as it is. */
    @Test
    void itTakesNoFormToGetNearer() {
        Combatant druid = aDruid(aBeast(50));

        assertThat(deeds(druid, aFoe(20, 100, spec -> spec.damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE))))).isEmpty();
        assertThat(druid.activeForm()).isNull();
        assertThat(druid.position()).isNotEqualTo(at(5));
    }

    // ---- what it takes --------------------------------------------------------------------------

    @Test
    void withoutAUseItCastsItsCantrip() {
        Combatant druid = aDruid(aBeast(50));
        druid.spendResource(ResourceIds.WILD_SHAPE);

        assertThat(deeds(druid, aFoe(NEAR))).containsExactly(FLAME);
    }

    /** One that has its action or a Bonus Action would shape and do nothing in the form. */
    @Test
    void whoHasOnlyOneOfTheTwoActionsKeepsItForTheCantrip() {
        Combatant druid = aDruid(aBeast(50));
        druid.applyEffect(EffectSpec.of("dretch", "Fetid Cloud", Ending.OPEN).limiting(Limits.NONE.withActionOrBonus()));

        assertThat(deeds(druid, aFoe(NEAR))).containsExactly(FLAME);
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(1);
    }

    @Test
    void whoseActionIsSpentTakesNoForm() {
        Combatant druid = aDruid(aBeast(50));
        TurnPolicy dashesFirst = turn -> {
            assertThat(turn.dash()).isTrue();
            TacticalPolicy.create(WEIGHTS).act(turn);
        };

        assertThat(deeds(dashesFirst, druid, aFoe(NEAR))).isEmpty();
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(1);
    }

    /** With its Speed of 30 it gets at the near one alone, and with the Beast's 60 at the far one that it would rather attack. */
    @Test
    void whomItAttacksIsWorkedOutAnewInTheForm() {
        Combatant near = aFoe(NEAR);
        Combatant far = new Combatant(spec("far", Side.ENEMY, 15, 100).build());
        List<Combatant> attacked = new ArrayList<>();
        TurnPolicy asks = turn -> {
            MovementTactics moves = new MovementTactics(turn, WEIGHTS);
            attacked.add(moves.weaponTarget(far, 5, turn.enemies()));
            WildShapeTactics.chooseForm(turn, moves, far, turn.enemies(), () -> 1, WEIGHTS);
            attacked.add(moves.weaponTarget(far, 5, turn.enemies()));
        };

        assertThat(deeds(asks, aDruid(beast(60, 1, aBite(SPELL_ATTACK, 11))), near, far)).isEmpty();
        assertThat(attacked).containsExactly(near, far);
    }

    // ---- in the form ----------------------------------------------------------------------------

    @Test
    void itPlaysTheRoutineOfTheBeast() {
        AttackProfile bite = aBite(SPELL_ATTACK, 8);
        AttackProfile claw = AttackProfile.builder("Claw", AttackKind.MELEE, SPELL_ATTACK, flat(5), DamageType.SLASHING).reachFt(5).build();
        CombatantSpec bear = spec("bear", Side.PARTY, 0, 10).attacks(List.of(bite, claw)).extraAttacks(1)
                .routines(List.of(new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(bite)), new AttackRoutine.Slot(List.of(claw)))))).build();

        assertThat(deeds(aDruid(bear), aFoe(NEAR))).containsExactly(BITES_IT, "Claw at foe");
    }

    /** Haste gives an attack to whoever has it, a Beast too, on the turn it takes the form as on any other. */
    @ParameterizedTest
    @CsvSource({"true, 3", "false, 2"})
    void hasteGivesItOneMoreAttackOfTheBeasts(boolean hasted, int bites) {
        Combatant druid = aDruid(beast(OWN_SPEED, 2, aBite(SPELL_ATTACK, 11)));
        if (hasted) {
            druid.applyBuff(new BuffSpec("haste", "bard", 10, null, null, 2, true, null, false));
        }

        assertThat(deeds(druid, aFoe(NEAR))).containsExactlyElementsOf(Collections.nCopies(bites, BITES_IT));
    }

    /** It has a slot, and cannot cast with it in the form: it does not set out for the ally that lies there. */
    @Test
    void itDoesNotWalkToAnAllyThatItCannotHeal() {
        Combatant druid = new Combatant(druidSpec(aBeast(11), List.of(new SpellcastingSpec.Slot(1, 1))).build());
        druid.enterForm(aBeast(11));
        Combatant fallen = new Combatant(spec("fallen", Side.PARTY, 0, 10).build());
        fallen.takeDamage(10);

        assertThat(deeds(druid, aFoe(NEAR), fallen)).containsExactly(BITES_IT);
    }

    @Test
    void itStaysInTheFormWithoutAnotherUseAsLongAsItGetsAtSomebody() {
        Combatant druid = aDruid(aBeast(11));
        druid.enterForm(aBeast(11));
        druid.takeDamage(10);

        assertThat(deeds(druid, aFoe(NEAR))).containsExactly(BITES_IT);
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(1);
        assertThat(druid.tempHp()).isZero();
    }

    /** The foe is 50 ft away: too far to walk to, and within the 60 ft of the Flame. */
    @Test
    void itLeavesTheFormWhenItGetsAtNobodyAndTheCantripDoes() {
        Combatant druid = aDruid(aBeast(50));
        druid.enterForm(aBeast(50));

        assertThat(deeds(druid, aFoe(15))).containsExactly(FLAME);
        assertThat(druid.activeForm()).isNull();
    }

    /** 65 ft away nothing it has carries, and proof against fire the Flame is no use: it stays what it is and closes in. */
    @ParameterizedTest
    @CsvSource({"18, COLD", "15, FIRE"})
    void itKeepsTheFormWhenTheCantripWouldDoNothingEither(int x, DamageType immuneTo) {
        Combatant druid = aDruid(aBeast(50));
        druid.enterForm(aBeast(50));

        assertThat(deeds(druid, aFoe(x, 100, spec -> spec.damageResponses(Map.of(immuneTo, DamageResponse.IMMUNE))))).isEmpty();
        assertThat(druid.activeForm()).isNotNull();
        assertThat(druid.position()).isNotEqualTo(at(5));
    }

    // ---- everybody else -------------------------------------------------------------------------

    @ParameterizedTest
    @EnumSource(Side.class)
    void aCasterWithoutWildShapeCastsAsBefore(Side side) {
        Combatant caster = new Combatant(druidSpec(aBeast(50), NO_SLOT).features(List.of()).build());
        Combatant other = new Combatant(spec("bystander", side, 30, 100).build());

        assertThat(deeds(caster, aFoe(NEAR), other)).containsExactly(FLAME);
    }
}
