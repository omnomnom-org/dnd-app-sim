package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AuraOfProtectionFeature;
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
import org.omnomnom.dnd.sim.testsupport.HalfSaves;

/**
 * An area that catches friends is worth what it does to the opponents less what it does to them, and one that is worth nothing is not
 * used. Each number is held from both sides by an attack that is worth a little less than the area, and one that is worth a little more:
 * an attack of so much damage counts at a chance of 0.6 to hit. Where a friend has to be in the way whatever the point, all stand in a
 * corner of the field, he a step nearer to its middle than the others, so that no sphere catches one of them without him. How a creature aims past a friend is
 * in {@code PastAFriendPolicyTest}.
 */
class OwnSidePolicyTest {

    private static final int AC = 13;
    private static final int STURDY = 1000;
    private static final Grid FIELD = Grid.open(40, 16);
    private static final Cell HERE = new Cell(2, 5);
    /** Within the range of a spell from the corner. */
    private static final Cell AFAR = new Cell(16, 5);
    private static final String FIREBALL = "Fireball";
    private static final String BREATH = "Breath";
    private static final String SHOT = "Shot";
    private static final String CLAW = "Claw";

    /** 28 damage in a sphere of 20 ft: 21 to each on average, less 4.5 for the slot. */
    private static final Spell BALL = ball(150);

    private static Spell ball(int rangeFt) {
        return new Spell("fireball", FIREBALL, 3, Spell.CastingTime.ACTION, rangeFt, false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, 28), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                        .over(new Area.Sphere(20, rangeFt)));
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, AttackProfile... attacks) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, STURDY).position(at).attacks(List.of(attacks));
    }

    /** One whose turn is worth 18 to deny: 30 damage at a chance of 0.6. */
    private static AttackProfile sword() {
        return SureBlow.usual(AC, "Sword", AttackKind.MELEE, 30, DamageType.SLASHING).reachFt(5).build();
    }

    private static Combatant mage(Cell at, int shot, Spell... spells) {
        AttackProfile bow = SureBlow.usual(AC, SHOT, AttackKind.RANGED, shot, DamageType.PIERCING).rangeFt(150).build();
        return new Combatant(spec("mage", Side.PARTY, at, bow).spellcasting(
                new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(3, 2)), List.of(), List.of(spells), false)).build());
    }

    private static Combatant ogre(String id, int x, int y, AttackProfile... attacks) {
        return new Combatant(spec(id, Side.ENEMY, new Cell(x, y), attacks).build());
    }

    /** The first, the second and the third in the corner. */
    private static Combatant cornered(int nth, AttackProfile... attacks) {
        return ogre("ogre-" + nth, nth == 3 ? 38 : 39, nth == 2 ? 1 : 0, attacks);
    }

    /** One that stands before the corner. */
    private static Combatant fighter(int hp, AttackProfile... attacks) {
        Combatant fighter = new Combatant(spec("fighter", Side.PARTY, new Cell(38, 1), attacks).build());
        fighter.takeDamage(STURDY - hp);
        return fighter;
    }

    private static EventLog turnOf(Combatant active, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(active));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter.builder(FIELD, all, new LabeledRandom(7)).policyFor(c -> c == active ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE)
                .sink(log).build().runRound();
        return log;
    }

    /** What {@code active} does on its turn while everybody else stands still, by name. */
    private static List<String> deeds(Combatant active, Combatant... others) {
        return turnOf(active, others).events().stream().flatMap(event -> switch (event) {
            case CombatEvent.Attack attack -> Stream.of(attack.weapon());
            case CombatEvent.SpellCast cast -> Stream.of(cast.spell());
            case CombatEvent.AbilityUse use -> Stream.of(use.ability());
            default -> Stream.<String>empty();
        }).toList();
    }

    // ---- a hero's spell --------------------------------------------------------------------------

    /** One for one is no gain. */
    @Test
    void oneOgreIsNotWorthTheFighterBesideIt() {
        assertThat(deeds(mage(AFAR, 1, BALL), cornered(1))).containsExactly(FIREBALL);
        assertThat(deeds(mage(AFAR, 1, BALL), cornered(1), fighter(STURDY))).containsExactly(SHOT);
    }

    /** Two ogres less one fighter: 21, and 4.5 for the slot. */
    @ParameterizedTest
    @CsvSource({"27, Fireball", "28, Shot"})
    void aFriendCountsAsMuchAsAnOpponent(int shot, String deed) {
        assertThat(deeds(mage(AFAR, shot, BALL), cornered(1), cornered(2), fighter(STURDY))).containsExactly(deed);
    }

    /**
     * Three ogres are worth 63. A fighter that is sure to stay up costs 21. One that a failed save drops loses two turns of 18 as well, at
     * even odds; one that even a success drops, for certain, and has only its 14 Hit Points to lose. Temporary ones hold it up as well.
     */
    @ParameterizedTest
    @CsvSource({"29, 0, 62, Fireball", "29, 0, 63, Shot", "28, 0, 32, Fireball", "28, 0, 33, Shot", "15, 0, 42, Fireball", "15, 0, 43, Shot",
        "14, 0, 14, Fireball", "14, 0, 15, Shot", "27, 2, 62, Fireball", "27, 2, 63, Shot"})
    void aFriendThatWouldDropCostsItsNextTurnsToo(int hp, int tempHp, int shot, String deed) {
        Combatant fighter = fighter(hp, sword());
        fighter.grantTempHp(tempHp);
        assertThat(deeds(mage(AFAR, shot, BALL), cornered(1), cornered(2), cornered(3), fighter)).containsExactly(deed);
    }

    /** One that is dying has no Hit Points to lose: a failed death save is a third of the way to losing its turns, 12 of 36. */
    @ParameterizedTest
    @CsvSource({"77, Fireball", "78, Shot"})
    void aDyingFriendCostsAThirdOfItsTurns(int shot, String deed) {
        assertThat(deeds(mage(AFAR, shot, BALL), cornered(1), cornered(2), cornered(3), fighter(0, sword()))).containsExactly(deed);
    }

    /** Whom the fire does not hurt is not in the way, however little it has left. */
    @Test
    void aFriendThatIsProofAgainstItCostsNothing() {
        Combatant proof = new Combatant(spec("proof", Side.PARTY, new Cell(38, 1), sword())
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE)).build());
        proof.takeDamage(STURDY - 1);
        assertThat(deeds(mage(AFAR, 27, BALL), cornered(1), proof)).containsExactly(FIREBALL);
    }

    /** It is aimed at the ogre it goes for, though another is as good a target; only a friend beside that one sends it there. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aFriendInTheWaySendsItToAnotherOpponent(boolean theFighterIsThere) {
        Combatant near = ogre("near", 14, 5);
        Combatant far = ogre("far", 26, 5);
        Combatant fighter = fighter(STURDY);
        fighter.setPosition(theFighterIsThere ? new Cell(15, 5) : new Cell(2, 14));
        assertThat(deeds(mage(HERE, 1, BALL), near, far, fighter)).containsExactly(FIREBALL);
        assertThat(near.hp() < STURDY).isEqualTo(!theFighterIsThere);
        assertThat(far.hp() < STURDY).isEqualTo(theFighterIsThere);
        assertThat(fighter.hp()).isEqualTo(STURDY);
    }

    /** Three that stand together are worth more than the one it goes for, with a friend beside that one or not. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void itIsAimedWhereItIsWorthTheMostWhetherAFriendIsInTheWayOrNot(boolean theFighterIsThere) {
        Combatant near = ogre("near", 14, 5);
        List<Combatant> far = List.of(ogre("far-1", 26, 5), ogre("far-2", 27, 5), ogre("far-3", 26, 6));
        Combatant fighter = fighter(STURDY);
        fighter.setPosition(theFighterIsThere ? new Cell(15, 5) : new Cell(2, 14));
        assertThat(deeds(mage(HERE, 1, BALL), near, far.get(0), far.get(1), far.get(2), fighter)).containsExactly(FIREBALL);
        assertThat(near.hp()).isEqualTo(STURDY);
        assertThat(far).isNotEmpty().allMatch(ogre -> ogre.hp() < STURDY);
        assertThat(fighter.hp()).isEqualTo(STURDY);
    }

    /** Another out of the spell's range is no way out of it: at a point 60 ft off it still reaches 20 ft farther, and no more. */
    @ParameterizedTest
    @CsvSource({"16, Fireball", "17, Shot"})
    void itIsNotSentOutOfItsRange(int cellsAway, String deed) {
        Combatant far = ogre("far", 30 - cellsAway, 5);
        assertThat(deeds(mage(new Cell(30, 5), 1, ball(60)), cornered(1), far, fighter(STURDY))).containsExactly(deed);
        assertThat(far.hp() < STURDY).isEqualTo(FIREBALL.equals(deed));
    }

    /** What a cone catches hangs on its direction and not on one cell, so the best is always looked for. */
    @Test
    void aConeGoesWhereItCatchesTheMost() {
        Spell flames = new Spell("burning-hands", "Burning Hands", 1, Spell.CastingTime.ACTION, 15, false,
                ((SpellKind.SaveDamage) SpellCatalog.BURNING_HANDS.kind()).over(new Area.Cone(15)));
        Combatant east = ogre("east", 6, 5);
        Combatant south = ogre("south", 5, 7);
        Combatant souther = ogre("souther", 5, 8);
        Combatant mage = new Combatant(mage(new Cell(5, 5), 1, flames).spec().toBuilder().spellcasting(
                new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, 2)), List.of(), List.of(flames), false)).build());
        assertThat(deeds(mage, east, south, souther)).containsExactly("Burning Hands");
        assertThat(east.hp()).isEqualTo(STURDY);
        assertThat(List.of(south.hp(), souther.hp())).allMatch(hp -> hp < STURDY);
    }

    /** From 45 ft the caster walks up to the 15 of its spell, and stands in it: what was worth it from afar is not cast there. */
    @Test
    void aSpellThatHasBecomeNoGoodOnTheWayIsNotCast() {
        Combatant mage = mage(new Cell(5, 5), 1, ball(15));
        assertThat(deeds(mage, ogre("a", 14, 5))).containsExactly(SHOT);
        assertThat(mage.hp()).isEqualTo(STURDY);
    }

    // ---- a pattern -------------------------------------------------------------------------------

    /** Two rounds of the turns of each at even odds, 18 for whoever has a sword: two ogres less the fighter. */
    @ParameterizedTest
    @CsvSource({"22, Hypnotic Pattern", "23, Shot"})
    void aPatternThatHoldsAFriendCostsHisTurns(int shot, String deed) {
        assertThat(deeds(mage(AFAR, shot, SpellCatalog.HYPNOTIC_PATTERN), cornered(1, sword()), cornered(2, sword()), fighter(STURDY, sword())))
                .containsExactly(deed);
    }

    /** Both ogres whole, less the slot: a friend that it cannot charm, by himself or by an aura, is not in the way. */
    @ParameterizedTest
    @CsvSource({"false, 52, Hypnotic Pattern", "false, 53, Shot", "true, 52, Hypnotic Pattern", "true, 53, Shot"})
    void aFriendThatAPatternCannotHoldCostsNothing(boolean byAnAura, int shot, String deed) {
        CombatantSpec.Builder friend = spec("friend", Side.PARTY, new Cell(38, 1), sword());
        Combatant proof = new Combatant((byAnAura
                ? friend.features(List.of(() -> new AuraOfProtectionFeature(Set.of(Condition.CHARMED))))
                : friend.conditionImmunities(Set.of(Condition.CHARMED))).build());
        assertThat(deeds(mage(AFAR, shot, SpellCatalog.HYPNOTIC_PATTERN), cornered(1, sword()), cornered(2, sword()), proof))
                .containsExactly(deed);
    }

    /** Whatever there is to gain: the caster would stop concentrating as it begins. */
    @ParameterizedTest
    @CsvSource({"35, 0, Hypnotic Pattern", "38, 1, Shot"})
    void aPatternNeverCatchesItsOwnCaster(int x, int y, String deed) {
        Combatant mage = new Combatant(mage(new Cell(x, y), 1, SpellCatalog.HYPNOTIC_PATTERN).spec().toBuilder().speedFt(0).build());
        assertThat(deeds(mage, cornered(1, sword()), cornered(2, sword()), cornered(3, sword()))).containsExactly(deed);
        assertThat(mage.heldUntilDamaged()).isFalse();
    }

    // ---- a monster's area ------------------------------------------------------------------------

    private static SaveAction breath(Cost cost, Area area, SpellMark mark, Rider... onFail) {
        return new SaveAction(BREATH, cost, area, Ability.DEX, 15, Dice.of(0, 1, 28), DamageType.FIRE, List.of(), true, false, new Usage.AtWill(),
                List.of(onFail), null, mark);
    }

    /** It does not walk. */
    private static CombatantSpec.Builder dragon(int claw, SaveAction... actions) {
        AttackProfile weapon = SureBlow.usual(AC, CLAW, AttackKind.MELEE, claw, DamageType.SLASHING).reachFt(5).build();
        return spec("dragon", Side.ENEMY, new Cell(10, 5), weapon).saveActions(List.of(actions)).speedFt(0);
    }

    private static Combatant hero(String id, int x, int y) {
        return new Combatant(spec(id, Side.PARTY, new Cell(x, y)).build());
    }

    private static Combatant kobold(int hp, int x, int y, AttackProfile... attacks) {
        Combatant kobold = new Combatant(spec("kobold", Side.ENEMY, new Cell(x, y), attacks).build());
        kobold.takeDamage(STURDY - hp);
        return kobold;
    }

    /** Two heroes less one kobold are worth 21. */
    @ParameterizedTest
    @CsvSource({"34, Breath", "36, Claw"})
    void aDragonCountsItsKobold(int claw, String deed) {
        Combatant dragon = new Combatant(dragon(claw, breath(Cost.ACTION, new Area.Cone(30), null)).build());
        assertThat(deeds(dragon, hero("a", 11, 5), hero("b", 12, 5), kobold(STURDY, 13, 5))).containsExactly(deed);
    }

    /** One that a failed save drops costs 18 more, and 3 are left. */
    @ParameterizedTest
    @CsvSource({"4, Breath", "6, Claw"})
    void aKoboldThatWouldDropCostsItsTurns(int claw, String deed) {
        Combatant dragon = new Combatant(dragon(claw, breath(Cost.ACTION, new Area.Cone(30), null)).build());
        assertThat(deeds(dragon, hero("a", 11, 5), hero("b", 12, 5), kobold(28, 13, 5, sword()))).containsExactly(deed);
    }

    /** It breathes the other way, at the one who stands alone. */
    @Test
    void aDragonBreathesWhereItsKoboldsAreNot() {
        Combatant dragon = new Combatant(dragon(1, breath(Cost.ACTION, new Area.Cone(30), null)).build());
        Combatant fought = hero("fought", 12, 5);
        Combatant alone = hero("alone", 6, 5);
        Combatant kobold = kobold(STURDY, 13, 5);
        assertThat(deeds(dragon, fought, alone, kobold)).containsExactly(BREATH);
        assertThat(List.of(fought.hp(), alone.hp() + 28, kobold.hp())).as("a success costs 14").allMatch(hp -> hp >= STURDY);
        assertThat(alone.hp()).isLessThan(STURDY);
    }

    /** With nothing else to do a breath that is worth nothing stays unused, on its own turn and between the turns of others. */
    @ParameterizedTest
    @CsvSource({"ACTION, false", "ACTION, true", "BONUS_ACTION, false", "BONUS_ACTION, true", "LEGENDARY, false", "LEGENDARY, true"})
    void aBreathThatIsWorthNothingIsNotUsed(Cost cost, boolean koboldInIt) {
        SaveAction breath = breath(cost, new Area.Emanation(10), null);
        CombatantSpec.Builder dragon = cost == Cost.LEGENDARY
                ? dragon(0).legendaryActions(1).legendaryOptions(List.of(LegendaryOption.of(breath, false)))
                : dragon(0, breath);
        Combatant hero = hero("hero", 11, 5);
        List<String> done = deeds(new Combatant(dragon.build()), hero, kobold(STURDY, koboldInIt ? 9 : 20, 5));
        assertThat(done.contains(BREATH)).isEqualTo(!koboldInIt);
        assertThat(hero.hp() < STURDY).isEqualTo(!koboldInIt);
    }

    /** A spell that holds whoever fails is not cast over its caster if it is held up by concentration: it would end as it begins. */
    @ParameterizedTest
    @CsvSource({"true, 38, 1, false", "true, 35, 0, true", "false, 38, 1, true"})
    void aMonsterDoesNotHoldItselfWithItsOwnSpell(boolean concentration, int x, int y, boolean cast) {
        SaveAction hold = breath(Cost.ACTION, new Area.Sphere(15, 60), concentration ? SpellMark.heldAt(3) : SpellMark.at(3),
                Rider.of(Condition.INCAPACITATED, Rider.Until.MINUTE));
        Combatant mage = new Combatant(dragon(0, hold).position(new Cell(x, y)).build());
        List<Combatant> heroes = Stream.of(new Cell(39, 0), new Cell(39, 1), new Cell(38, 0))
                .map(cell -> new Combatant(spec("hero-" + cell, Side.PARTY, cell, sword()).build())).toList();
        assertThat(deeds(mage, heroes.toArray(Combatant[]::new)).contains(BREATH)).isEqualTo(cast);
    }
}
