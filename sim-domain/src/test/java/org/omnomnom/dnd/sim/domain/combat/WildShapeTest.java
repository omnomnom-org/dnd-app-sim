package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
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
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** Wild Shape by the seed's text: what the form of a Beast changes, what it leaves, what it costs and when it ends. */
class WildShapeTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int LEVEL = 5;
    private static final int OWN_SPEED = 30;
    private static final int BEAST_SPEED = 50;
    private static final AttackProfile MACE = melee("Mace", 5, 3);
    private static final AttackProfile REND = melee("Rend", 10, 7);
    private static final SaveAction OWN_SHOUT = shout("Shout");
    private static final SaveAction ROAR = shout("Roar");
    private static final String TRAIT = "a trait of the Beast";
    private static final String FEATURE = "a feature of its own";

    private static SaveAction shout(String name) {
        return new SaveAction(name, SaveAction.Cost.ACTION, new Area.Single(30), Ability.WIS, 40, Dice.of(0, 1, 1), DamageType.THUNDER,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
    }

    private static Feature named(String id) {
        return () -> id;
    }

    /** Armor Class 12, Speed 50, two Rends with a reach of 10 ft, a Roar; proof against Poison and never Frightened. */
    private static CombatantSpec.Builder beastSpec() {
        return CombatantSpec.builder("lion", "Lion", Side.ENEMY, 1, AbilityScores.of(17, 15, 13, 3, 12, 14), 12, 22)
                .speedFt(BEAST_SPEED)
                .creatureType("beast")
                .attacks(List.of(REND))
                .extraAttacks(1)
                .saveActions(List.of(ROAR))
                .damageResponses(Map.of(DamageType.POISON, DamageResponse.IMMUNE))
                .conditionImmunities(Set.of(Condition.FRIGHTENED))
                .features(List.of(() -> named(TRAIT)));
    }

    /** Level 5, Armor Class 14, Speed 30, a mace, two uses of Wild Shape, a slot for Moonbeam. */
    private static CombatantSpec.Builder druidSpec(CombatantSpec beast) {
        return CombatantSpec.builder("druid", "Druid", Side.PARTY, LEVEL, AbilityScores.of(8, 14, 12, 10, 18, 11), 14, 40)
                .position(at(2, 5))
                .creatureType("humanoid")
                .saveProficiencies(Set.of(Ability.INT, Ability.WIS))
                .attacks(List.of(MACE))
                .saveActions(List.of(OWN_SHOUT))
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.RESISTANT))
                .conditionImmunities(Set.of(Condition.CHARMED))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(2, 1)), List.of(SpellCatalog.PRODUCE_FLAME),
                        List.of(SpellCatalog.CURE_WOUNDS, SpellCatalog.MOONBEAM), false))
                .features(List.of(() -> named(FEATURE), () -> new WildShapeFeature(beast, LEVEL)))
                .resources(List.of(new ResourceSpec(ResourceIds.WILD_SHAPE, 2, Recharge.of(1), Recharge.FULL)));
    }

    private static Combatant aDruid() {
        return new Combatant(druidSpec(beastSpec().build()).build());
    }

    private static Combatant shaped() {
        Combatant druid = aDruid();
        druid.enterForm(beastSpec().build());
        return druid;
    }

    /** Of Charmed and Frightened, the conditions the creature is not immune to. */
    private static List<Condition> whatItCanBe(Combatant creature) {
        List<Condition> tried = List.of(Condition.CHARMED, Condition.FRIGHTENED);
        tried.forEach(creature::addCondition);
        return tried.stream().filter(creature::hasCondition).toList();
    }

    private static Combatant anOgre() {
        return Skirmish.foe("ogre", at(3, 5), melee("Club", 5, 3));
    }

    // ---- what the form changes and what it leaves -----------------------------------------------

    @Test
    void theBeastsStatBlockTakesThePlaceOfItsOwn() {
        Combatant druid = shaped();

        assertThat(druid.effectiveAc()).isEqualTo(12);
        assertThat(druid.speedFt()).isEqualTo(BEAST_SPEED);
        assertThat(druid.activeAttacks()).containsExactly(REND);
        assertThat(druid.extraAttacks()).isEqualTo(1);
        assertThat(druid.abilities()).isEqualTo(AbilityScores.of(17, 15, 13, 10, 18, 11));
        assertThat(druid.abilityMod(Ability.STR)).isEqualTo(3);
        assertThat(druid.isUnhurtBy(DamageType.POISON)).isTrue();
        assertThat(druid.damageResponses()).doesNotContainKey(DamageType.FIRE);
        assertThat(whatItCanBe(druid)).containsExactly(Condition.CHARMED);
    }

    /** "you retain your creature type; Hit Points; Hit Point Dice; Intelligence, Wisdom, and Charisma scores; class features". */
    @Test
    void whatTheTextLeavesItItKeeps() {
        Combatant druid = shaped();

        assertThat(druid.creatureType()).isEqualTo("humanoid");
        assertThat(druid.hp()).isEqualTo(40);
        assertThat(druid.maxHp()).isEqualTo(40);
        assertThat(druid.level()).isEqualTo(LEVEL);
        assertThat(druid.side()).isEqualTo(Side.PARTY);
        assertThat(druid.features()).extracting(Feature::id).containsExactly(FEATURE, "wild-shape", TRAIT);
        assertThat(druid.spellSaveDc()).isEqualTo(8 + 4 + 3);
    }

    @Test
    void itHasItsOwnStatBlockAgainWhenItLeavesTheForm() {
        Combatant druid = shaped();

        druid.clearForm();

        assertThat(druid.activeForm()).isNull();
        assertThat(druid.effectiveAc()).isEqualTo(14);
        assertThat(druid.speedFt()).isEqualTo(OWN_SPEED);
        assertThat(druid.activeAttacks()).containsExactly(MACE);
        assertThat(druid.extraAttacks()).isZero();
        assertThat(druid.abilities()).isEqualTo(AbilityScores.of(8, 14, 12, 10, 18, 11));
        assertThat(druid.features()).extracting(Feature::id).containsExactly(FEATURE, "wild-shape");
        assertThat(druid.damageResponses()).containsOnlyKeys(DamageType.FIRE);
        assertThat(whatItCanBe(druid)).containsExactly(Condition.FRIGHTENED);
    }

    /**
     * Its own proficiencies with its own Proficiency Bonus of 3, on the Beast's body and its own mind; and "If a skill or saving
     * throw modifier in the Beast's stat block is higher than yours, use the one in the stat block."
     */
    @ParameterizedTest
    @CsvSource({
        "STR, -1, 3", "DEX, 2, 9", // the stat block lists +9
        "CON, 1, 1", // the stat block lists +0, and the Beast's Constitution gives +1
        "INT, 3, 3", "WIS, 7, 7", "CHA, 0, 2", // the Beast's own Charisma gives +2, though the druid keeps its score of 11
    })
    void aSavingThrowIsTheBetterOfItsOwnAndTheStatBlocks(Ability ability, int before, int inTheForm) {
        Combatant druid = aDruid();
        assertThat(druid.saveBonus(ability)).isEqualTo(before);

        druid.enterForm(beastSpec().saveBonuses(Map.of(Ability.DEX, 9, Ability.CON, 0)).build());

        assertThat(druid.saveBonus(ability)).isEqualTo(inTheForm);
    }

    @Test
    void theArmorClassOfABuffComesOnTopOfTheBeasts() {
        Combatant druid = shaped();
        druid.applyBuff(new BuffSpec("shield-of-faith", "ally", 10, null, null, 2, false, null, false));

        assertThat(druid.effectiveAc()).isEqualTo(14);
    }

    // ---- what it costs --------------------------------------------------------------------------

    /** "As a Bonus Action, you shape-shift into a Beast form"; "a number of Temporary Hit Points equal to your Druid level". */
    @Test
    void takingAFormCostsTheBonusActionAndAUseAndGivesTemporaryHitPointsEqualToTheLevel() {
        Combatant druid = aDruid();
        TurnApi turn = Skirmish.on(OPEN, druid, anOgre()).turnOf(druid, OWN_SPEED);

        assertThat(turn.takeForm()).isTrue();

        assertThat(druid.activeForm().beast().name()).isEqualTo("Lion");
        assertThat(druid.tempHp()).isEqualTo(LEVEL);
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(1);
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.leaveForm()).as("without the Bonus Action").isFalse();
        assertThat(turn.takeForm()).as("without the Bonus Action").isFalse();
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(1);
    }

    /** "until you use Wild Shape again": another form takes the place of the first, with Temporary Hit Points that do not add up. */
    @Test
    void itCanTakeAnotherFormWhileItHasOneAndNoneWithoutAUse() {
        Combatant druid = aDruid();
        Skirmish skirmish = Skirmish.on(OPEN, druid, anOgre());
        assertThat(skirmish.turnOf(druid, OWN_SPEED).takeForm()).isTrue();
        druid.takeDamage(3);

        assertThat(skirmish.turnOf(druid, BEAST_SPEED).takeForm()).isTrue();

        assertThat(druid.tempHp()).isEqualTo(LEVEL);
        assertThat(druid.features()).extracting(Feature::id).containsExactly(FEATURE, "wild-shape", TRAIT);
        assertThat(druid.features().get(1).formToTake(druid)).isEmpty();
        TurnApi third = skirmish.turnOf(druid, BEAST_SPEED);
        assertThat(third.takeForm()).isFalse();
        assertThat(third.resources().bonus()).isTrue();
    }

    @Test
    void itLeavesTheFormForABonusActionAndKeepsTheTemporaryHitPoints() {
        Combatant druid = aDruid();
        Skirmish skirmish = Skirmish.on(OPEN, druid, anOgre());
        assertThat(skirmish.turnOf(druid, OWN_SPEED).leaveForm()).as("in its own form").isFalse();
        assertThat(skirmish.turnOf(druid, OWN_SPEED).takeForm()).isTrue();
        TurnApi turn = skirmish.turnOf(druid, BEAST_SPEED);

        assertThat(turn.leaveForm()).isTrue();

        assertThat(druid.activeForm()).isNull();
        assertThat(druid.tempHp()).isEqualTo(LEVEL);
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(1);
        assertThat(turn.resources().bonus()).isFalse();
    }

    @Test
    void aCreatureWithoutTheFeatureAndADruidThatCannotActTakeNoForm() {
        Combatant ogre = anOgre();
        Combatant druid = aDruid();
        druid.addCondition(Condition.INCAPACITATED);
        Skirmish skirmish = Skirmish.on(OPEN, druid, ogre);
        TurnApi ogres = skirmish.turnOf(ogre, OWN_SPEED);

        assertThat(ogres.takeForm()).isFalse();
        assertThat(ogres.resources().bonus()).isTrue();
        assertThat(skirmish.turnOf(druid, OWN_SPEED).takeForm()).isFalse();
        assertThat(druid.resourceCount(ResourceIds.WILD_SHAPE)).isEqualTo(2);
    }

    // ---- the movement of the turn ---------------------------------------------------------------

    /** What it has moved counts against the Speed it then has: 10 of 30 ft walked leave 40 of the Beast's 50. */
    @ParameterizedTest
    @CsvSource({"30, 50", "20, 40", "0, 20"})
    void theBeastsSpeedIsItsSpeedForTheTurnItTakesTheFormIn(int left, int then) {
        Combatant druid = aDruid();
        TurnApi turn = Skirmish.on(OPEN, druid, anOgre()).turnOf(druid, left);

        assertThat(turn.takeForm()).isTrue();

        assertThat(turn.resources().movementFt()).isEqualTo(then);
    }

    @ParameterizedTest
    @CsvSource({"50, 30", "30, 10", "10, 0"})
    void itsOwnSpeedIsItsSpeedForTheTurnItLeavesTheFormIn(int left, int then) {
        Combatant druid = shaped();
        TurnApi turn = Skirmish.on(OPEN, druid, anOgre()).turnOf(druid, left);

        assertThat(turn.leaveForm()).isTrue();

        assertThat(turn.resources().movementFt()).isEqualTo(then);
    }

    @Test
    void aDruidThatIsHeldHasNoMovementInTheFormEither() {
        Combatant druid = aDruid();
        druid.addCondition(Condition.GRAPPLED);
        TurnApi turn = Skirmish.on(OPEN, druid, anOgre()).turnOf(druid, 0);

        assertThat(turn.takeForm()).isTrue();

        assertThat(turn.resources().movementFt()).isZero();
    }

    // ---- what it can do in the form -------------------------------------------------------------

    @Test
    void itAttacksWithTheBeastsAttackAsOftenAsTheBeast() {
        Combatant druid = aDruid();
        Combatant ogre = anOgre();
        Skirmish skirmish = Skirmish.on(OPEN, druid, ogre);
        TurnApi turn = skirmish.turnOf(druid, OWN_SPEED);
        assertThat(turn.takeForm()).isTrue();

        assertThat(Stream.generate(() -> turn.attack(ogre, REND).isPresent()).limit(3)).containsExactly(true, true, false);

        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::weapon).containsExactly("Rend", "Rend");
    }

    /** "You can't cast spells": no cantrip, no levelled spell, for the action or the Bonus Action; and it can again in its own form. */
    @Test
    void itCastsNothingInTheForm() {
        Combatant druid = shaped();
        Combatant ogre = anOgre();
        Skirmish skirmish = Skirmish.on(OPEN, druid, ogre);
        TurnApi turn = skirmish.turnOf(druid, BEAST_SPEED);

        for (Spell spell : List.of(SpellCatalog.PRODUCE_FLAME, SpellCatalog.MOONBEAM)) {
            assertThat(turn.castSpell(spell, ogre)).as(spell.name()).isEmpty();
        }
        assertThat(turn.castSpell(SpellCatalog.CURE_WOUNDS, druid)).isEmpty();
        assertThat(turn.resources().action()).isTrue();
        assertThat(druid.slotCount(2)).isEqualTo(1);
        assertThat(skirmish.events()).isEmpty();

        assertThat(turn.leaveForm()).isTrue();
        assertThat(turn.castSpell(SpellCatalog.PRODUCE_FLAME, ogre)).isPresent();
    }

    /** "shapeshifting doesn't break your Concentration or otherwise interfere with a spell you've already cast". */
    @Test
    void whatItConcentratesOnGoesOn() {
        Combatant druid = aDruid();
        Combatant held = new Combatant(Skirmish.spec("held", Side.ENEMY, 100, at(5, 5)).saveBonuses(Map.of(Ability.WIS, -50)).build());
        Skirmish skirmish = Skirmish.on(OPEN, druid, held);
        assertThat(skirmish.turnOf(druid, OWN_SPEED).castSpell(SpellCatalog.HOLD_PERSON, held)).isPresent();

        assertThat(skirmish.turnOf(druid, OWN_SPEED).takeForm()).isTrue();

        assertThat(druid.concentratingOn()).isEqualTo(SpellCatalog.HOLD_PERSON.id());
        assertThat(held.hasCondition(Condition.PARALYZED)).isTrue();
        assertThat(skirmish.turnOf(druid, BEAST_SPEED).leaveForm()).isTrue();
        assertThat(druid.concentratingOn()).isEqualTo(SpellCatalog.HOLD_PERSON.id());
    }

    @Test
    void ofTheSaveActionsItHasTheBeasts() {
        Combatant druid = aDruid();
        Combatant ogre = anOgre();
        TurnApi turn = Skirmish.on(OPEN, druid, ogre).turnOf(druid, OWN_SPEED);
        assertThat(turn.availableSaveActions()).containsExactly(OWN_SHOUT);
        assertThat(turn.takeForm()).isTrue();

        assertThat(turn.availableSaveActions()).containsExactly(ROAR);
        assertThat(turn.useSaveAction(OWN_SHOUT, ogre.position())).isEmpty();
        assertThat(turn.useSaveAction(ROAR, ogre.position())).isPresent();
    }

    /** The Beast's action comes back on its Recharge roll, at the start of a turn in the form. */
    @Test
    void theSaveActionOfTheBeastRecharges() {
        SaveAction spray = new SaveAction("Spray", SaveAction.Cost.ACTION, new Area.Single(30), Ability.DEX, 40, Dice.of(0, 1, 1), DamageType.ACID,
                List.of(), false, false, new SaveAction.Usage.Recharge(2), List.of(), null, null);
        Combatant druid = aDruid();
        druid.enterForm(beastSpec().saveActions(List.of(spray)).build());
        Combatant ogre = anOgre();
        Skirmish skirmish = Skirmish.on(OPEN, druid, ogre);
        TurnApi turn = skirmish.turnOf(druid, BEAST_SPEED);
        assertThat(turn.useSaveAction(spray, ogre.position())).isPresent();
        assertThat(turn.availableSaveActions()).isEmpty();

        for (int turns = 0; turns < 5; turns++) {
            skirmish.resolvers().saveActions().rechargeAtTurnStart(druid);
        }

        assertThat(turn.availableSaveActions()).containsExactly(spray);
    }

    /** "It can replace one attack with a use of Roar": the Roar is a part of the Beast's routine, the Shout one of the druid's own. */
    @Test
    void whatTakesThePlaceOfAnAttackIsTheBeasts() {
        AttackRoutine shoutThenMace = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(MACE), List.of(OWN_SHOUT)), new AttackRoutine.Slot(List.of(MACE))));
        AttackRoutine roarThenRend = new AttackRoutine(List.of(new AttackRoutine.Slot(List.of(REND), List.of(ROAR)), new AttackRoutine.Slot(List.of(REND))));
        Combatant druid = new Combatant(druidSpec(beastSpec().routines(List.of(roarThenRend)).build()).routines(List.of(shoutThenMace)).build());
        Combatant ogre = anOgre();
        TurnApi turn = Skirmish.on(OPEN, druid, ogre).turnOf(druid, OWN_SPEED);
        assertThat(turn.useInRoutine(ROAR, ogre.position())).isEmpty();
        assertThat(turn.takeForm()).isTrue();

        assertThat(turn.useInRoutine(OWN_SHOUT, ogre.position())).isEmpty();
        assertThat(turn.useInRoutine(ROAR, ogre.position())).isPresent();
        assertThat(turn.attack(ogre, REND)).isPresent();
        assertThat(turn.attack(ogre, REND)).as("the Roar was one of the two").isEmpty();
    }

    /** What the Beast has beside its walk is the druid's for as long as it is that Beast, and comes back on the Beast's Recharge roll. */
    @Test
    void theMovesOfTheBeastAreItsMoves() {
        SpecialMove.Charge ownCharge = new SpecialMove.Charge("Charge", true);
        SpecialMove.Teleport blink = new SpecialMove.Teleport("Blink", SaveAction.Cost.BONUS_ACTION, 40, new SaveAction.Usage.Recharge(2));
        Combatant druid = new Combatant(druidSpec(beastSpec().build()).specialMoves(List.of(ownCharge)).build());
        Skirmish skirmish = Skirmish.on(OPEN, druid, anOgre());
        assertThat(skirmish.turnOf(druid, OWN_SPEED).availableMoves()).containsExactly(ownCharge);
        druid.enterForm(beastSpec().specialMoves(List.of(blink)).build());
        TurnApi turn = skirmish.turnOf(druid, BEAST_SPEED);
        assertThat(turn.availableMoves()).containsExactly(blink);
        assertThat(turn.charge(ownCharge)).isFalse();
        assertThat(turn.teleport(blink, at(8, 5))).isTrue();
        assertThat(turn.availableMoves()).isEmpty();

        for (int turns = 0; turns < 5; turns++) {
            skirmish.resolvers().saveActions().rechargeAtTurnStart(druid);
        }

        assertThat(turn.availableMoves()).containsExactly(blink);
    }

    // ---- when it ends ---------------------------------------------------------------------------

    /** The seed ends the form with the hours, another use, the Incapacitated condition and death, not with the points it came with. */
    @Test
    void theFormOutlastsItsTemporaryHitPoints() {
        Combatant druid = aDruid();
        assertThat(Skirmish.on(OPEN, druid, anOgre()).turnOf(druid, OWN_SPEED).takeForm()).isTrue();

        druid.takeDamage(LEVEL + 10);

        assertThat(druid.tempHp()).isZero();
        assertThat(druid.hp()).isEqualTo(30);
        assertThat(druid.activeForm()).isNotNull();
        assertThat(druid.effectiveAc()).isEqualTo(12);
    }

    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"INCAPACITATED", "STUNNED", "PARALYZED", "UNCONSCIOUS", "PETRIFIED"})
    void whateverMakesItIncapacitatedEndsTheForm(Condition condition) {
        Combatant druid = aDruid();
        Skirmish skirmish = Skirmish.on(OPEN, druid, anOgre());
        assertThat(skirmish.turnOf(druid, OWN_SPEED).takeForm()).isTrue();

        skirmish.effects().apply(druid, EffectSpec.of("ogre", "Blow", Ending.OPEN, condition));
        skirmish.resolvers().concentration().afterItCannotAct(druid);

        assertThat(druid.activeForm()).isNull();
        assertThat(druid.effectiveAc()).isEqualTo(14);
        assertThat(druid.tempHp()).as("the points it has left stay").isEqualTo(LEVEL);
    }

    /**
     * The basilisk's gaze has it Restrained, which leaves it its form; the save at the end of its turn, that of the Beast's body, fails.
     * Stone resists all damage, and the druid of stone is no longer the Beast that Poison does nothing to.
     */
    @Test
    void theStoneThatComesAtTheEndOfItsTurnEndsTheForm() {
        Combatant druid = aDruid();
        Combatant basilisk = Skirmish.foe("basilisk", at(20, 5));
        Encounter fight = Encounter.builder(OPEN, List.of(druid, basilisk), new LabeledRandom(1)).build();
        fight.rollInitiative();
        druid.enterForm(beastSpec().build());
        druid.applyEffect(new Rider(Set.of(Condition.RESTRAINED), Rider.Until.OPEN, new RepeatSave(Ability.CON, 40, true), Limits.NONE, null, false)
                .followedBy(Rider.of(Condition.PETRIFIED, Rider.Until.OPEN)).effect(basilisk, "Petrifying Gaze", druid));
        assertThat(druid.activeForm()).isNotNull();

        fight.runRound();

        assertThat(druid.isStoneForGood()).isTrue();
        assertThat(druid.activeForm()).isNull();
        assertThat(druid.damageResponseFor(DamageType.POISON)).isEqualTo(DamageResponse.RESISTANT);
    }

    /** Whatever gave the form: leaving it is a Bonus Action, and whoever cannot act takes none. */
    @Test
    void whoCannotActDoesNotLeaveAFormEither() {
        Combatant ogre = anOgre();
        ogre.enterForm(beastSpec().build());
        ogre.addCondition(Condition.INCAPACITATED);
        TurnApi turn = Skirmish.on(OPEN, ogre).turnOf(ogre, OWN_SPEED);

        assertThat(turn.leaveForm()).isFalse();
        assertThat(ogre.activeForm()).isNotNull();
        assertThat(turn.resources().bonus()).isTrue();

        ogre.removeCondition(Condition.INCAPACITATED);
        assertThat(turn.leaveForm()).isTrue();
    }

    /** At 0 Hit Points it is Unconscious or, by a blow of twice its Hit Points, dead. */
    @ParameterizedTest
    @ValueSource(ints = {40 + LEVEL, 200})
    void aDruidThatDropsHasItsOwnFormAgain(int damage) {
        Combatant druid = aDruid();
        Combatant ogre = anOgre();
        Skirmish skirmish = Skirmish.on(OPEN, druid, ogre);
        assertThat(skirmish.turnOf(druid, OWN_SPEED).takeForm()).isTrue();

        skirmish.applier().deal(ogre, druid, Damage.of(DamageType.FORCE, damage));

        assertThat(druid.isConscious()).isFalse();
        assertThat(druid.activeForm()).isNull();
    }
}
