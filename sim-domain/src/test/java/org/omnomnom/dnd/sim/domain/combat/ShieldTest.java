package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.CastingWays;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Shield: a Reaction to a hit that the +5 to Armor Class turns into a miss. The ogre's blow comes with a total the test knows, from a
 * replay of its stream, and the mage's Armor Class is set by it.
 */
class ShieldTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final int HP = 60;
    private static final String MAGE = "mage";
    private static final String OGRE = "ogre";
    private static final AttackProfile CLUB = aClub(20, 20);
    private static final CombatEvent.SpellCast SHIELD = new CombatEvent.SpellCast(MAGE, "Shield", 1, 1, 0, 0, 0);

    private final Combatant ogre = Skirmish.foe(OGRE, at(5, 5), CLUB);

    private static AttackProfile aClub(int toHit, int critRange) {
        return AttackProfile.builder("Club", AttackKind.MELEE, toHit, Dice.of(0, 1, 7), DamageType.BLUDGEONING).critRange(critRange).reachFt(10).build();
    }

    /** What the first blow of the ogre's comes to at +20. */
    private static int total() {
        int d20 = Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream(OGRE + ":Club:" + MAGE));
        assertThat(d20).isBetween(2, 19);
        return d20 + CLUB.attackBonus();
    }

    /** A mage whose Armor Class that blow reaches with {@code over} to spare, with so many slots of levels 1 and 2. */
    private static Combatant aMage(int over, int ones, int twos, Spell... more) {
        return aMage(CastingWays.NONE, over, ones, twos, more);
    }

    private static Combatant aMage(CastingWays ways, int over, int ones, int twos, Spell... more) {
        List<Spell> spells = new ArrayList<>(List.of(more));
        spells.add(SpellCatalog.SHIELD);
        return new Combatant(Skirmish.spec(MAGE, Side.PARTY, HP, at(6, 5)).ac(total() - over)
                .attacks(List.of(Skirmish.melee("Dagger", 5, 2)))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.SORCERY, 4)))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, ones), new SpellcastingSpec.Slot(2, twos)),
                        List.of(SpellCatalog.FIRE_BOLT), spells, false, ways)).build());
    }

    private static Combatant aMage(int over) {
        return aMage(over, 2, 1);
    }

    private int blow(Skirmish skirmish, Combatant mage, AttackProfile with) {
        return skirmish.turnOf(ogre, SPEED).attack(mage, with).orElseThrow();
    }

    // ---- when it is cast -----------------------------------------------------------------------

    /** 15 against Armor Class 12 would miss 17, and 17 would not: then neither the slot nor the Reaction goes. */
    @ParameterizedTest
    @CsvSource({"0, true", "3, true", "4, true", "5, false", "9, false"})
    void itIsCastOnlyWhenItTurnsTheHitIntoAMiss(int over, boolean cast) {
        Combatant mage = aMage(over);
        int ac = mage.effectiveAc();
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);

        assertThat(blow(skirmish, mage, CLUB)).isEqualTo(cast ? 0 : 7);

        assertThat(mage.hp()).isEqualTo(cast ? HP : HP - 7);
        assertThat(mage.slotCount(1)).isEqualTo(cast ? 1 : 2);
        assertThat(mage.effectiveAc()).isEqualTo(cast ? ac + 5 : ac);
        assertThat(skirmish.ctx().reactions().available(mage)).isEqualTo(!cast);
        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::hit).containsExactly(!cast);
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).isEqualTo(cast ? List.of(SHIELD) : List.of());
        assertThat(skirmish.events()).first().isInstanceOf(cast ? CombatEvent.SpellCast.class : CombatEvent.Attack.class);
    }

    @Test
    void itLastsToTheStartOfItsCastersNextTurn() {
        Combatant mage = aMage(4);
        int ac = mage.effectiveAc();
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);
        blow(skirmish, mage, CLUB);

        skirmish.effects().turnStarts(ogre);
        skirmish.effects().turnEnds(mage);
        assertThat(mage.effectiveAc()).isEqualTo(ac + 5);
        assertThat(blow(skirmish, mage, aClub(-40, 20))).isZero();
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).as("it is up").hasSize(1);

        skirmish.effects().turnStarts(mage);
        assertThat(mage.effectiveAc()).isEqualTo(ac);
    }

    /** A d20 in the critical range hits whatever the Armor Class: no slot goes to it. */
    @Test
    void itIsNotCastAgainstACriticalHit() {
        Combatant mage = aMage(0);
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);
        assertThat(blow(skirmish, mage, aClub(20, 2))).isEqualTo(7);
        assertThat(mage.slotCount(1)).isEqualTo(2);
    }

    @Test
    void itTakesASlotOfLevelOneAndNoOther() {
        Combatant mage = aMage(0, 0, 3);
        assertThat(blow(Skirmish.on(OPEN, mage, ogre), mage, CLUB)).isEqualTo(7);
        assertThat(mage.slotCount(2)).isEqualTo(3);
    }

    /** A caster that picks its slots by need puts it up from the lowest slot it has, and says which in the log. */
    @ParameterizedTest
    @CsvSource({"0, 3, 2", "1, 3, 1"})
    void whoPicksSlotsByNeedTakesTheLowestThereIs(int ones, int twos, int slot) {
        Combatant mage = aMage(new CastingWays(true, false, null), 0, ones, twos);
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);

        assertThat(blow(skirmish, mage, CLUB)).isZero();

        assertThat(skirmish.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::slotLevel).containsExactly(slot);
        assertThat(List.of(mage.slotCount(1), mage.slotCount(2))).containsExactly(slot == 1 ? ones - 1 : ones, slot == 2 ? twos - 1 : twos);
    }

    @ParameterizedTest
    @EnumSource(value = Condition.class, names = {"INCAPACITATED", "STUNNED"})
    void whoCannotReactCastsNone(Condition condition) {
        Combatant mage = aMage(0);
        mage.addCondition(condition);
        assertThat(blow(Skirmish.on(OPEN, mage, ogre), mage, CLUB)).isEqualTo(7);
        assertThat(mage.slotCount(1)).isEqualTo(2);
    }

    /** "You can't cast spells" in the form of a Beast. */
    @Test
    void aBeastCastsNone() {
        Combatant mage = aMage(0);
        mage.enterForm(Skirmish.spec("bear", Side.PARTY, 30, at(6, 5)).ac(mage.effectiveAc()).build());
        assertThat(blow(Skirmish.on(OPEN, mage, ogre), mage, CLUB)).isEqualTo(7);
        assertThat(mage.slotCount(1)).isEqualTo(2);
    }

    /** One Reaction a round: a mage behind its Shield strikes at nobody who leaves, and one that has struck has no Shield. */
    @Test
    void itIsTheReactionOfTheRound() {
        Combatant mage = aMage(0);
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);
        TurnApi turn = skirmish.turnOf(ogre, SPEED);
        assertThat(turn.threats()).hasSize(1);
        turn.attack(mage, CLUB);
        assertThat(turn.threats()).isEmpty();

        Combatant second = aMage(0);
        Skirmish other = Skirmish.on(OPEN, second, ogre);
        TurnApi leaving = other.turnOf(ogre, SPEED);
        leaving.move(route(at(5, 5), at(4, 5)));
        assertThat(other.of(CombatEvent.Opportunity.class)).hasSize(1);
        assertThat(leaving.attack(second, CLUB)).hasValue(7);
        assertThat(second.slotCount(1)).isEqualTo(2);
    }

    /** A ray of 9 Fire. */
    private static Spell aBeam(String id) {
        return new Spell(id, "Beams", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 9), DamageType.FIRE));
    }

    private static Combatant aRival(Spell beam) {
        return new Combatant(Skirmish.spec("rival", Side.ENEMY, HP, at(2, 5))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(beam), List.of(), false)).build());
    }

    /** What the rival's first ray at the mage comes to on the die. */
    private static int d20Of(Spell beam) {
        return Dice.rollD20(new LabeledRandom(Skirmish.SEED).stream("rival:" + beam.id() + ":" + MAGE + ":atk:0"));
    }

    /** The mage, with an Armor Class that the ray reaches with {@code over} to spare. */
    private static Combatant aMageAgainst(Spell beam, Combatant rival, int over) {
        int d20 = d20Of(beam);
        assertThat(d20).isBetween(2, 19);
        return new Combatant(aMage(0).spec().toBuilder().ac(d20 + rival.spellAttackBonus() - over).build());
    }

    /** Each ray of a spell is an attack roll: the first that hits is turned, and the ward stands against the others. */
    @ParameterizedTest
    @CsvSource({"0, true", "4, true", "5, false"})
    void itTurnsASpellAttack(int over, boolean turned) {
        Spell beam = aBeam("beams");
        Combatant rival = aRival(beam);
        Combatant mage = aMageAgainst(beam, rival, over);
        Skirmish skirmish = Skirmish.on(OPEN, mage, rival);
        assertThat(skirmish.turnOf(rival, SPEED).castSpell(beam, mage)).hasValue(turned ? 0 : 9);
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell)
                .isEqualTo(turned ? List.of("Shield", "Beams") : List.of("Beams"));
    }

    /** The first roll of this beam is a 20. */
    @Test
    void aRayThatIsACriticalHitIsNotTurned() {
        Spell beam = aBeam("beam-9");
        assertThat(d20Of(beam)).isEqualTo(20);
        Combatant rival = aRival(beam);
        Combatant mage = new Combatant(aMage(0).spec().toBuilder().ac(20 + rival.spellAttackBonus()).build());
        assertThat(Skirmish.on(OPEN, mage, rival).turnOf(rival, SPEED).castSpell(beam, mage)).hasValue(9);
        assertThat(mage.slotCount(1)).isEqualTo(2);
    }

    /** What a boss does after the mage's turn is on nobody's turn: the slot that the mage has spent on its own is no reason against it. */
    @Test
    void itIsCastBetweenTwoTurnsAfterALevelledSpell() {
        Combatant mage = aMage(0, 2, 0, SpellCatalog.BURNING_HANDS);
        Combatant boss = new Combatant(ogre.spec().toBuilder()
                .legendaryActions(1).legendaryOptions(List.of(new LegendaryOption("Club", List.of(CLUB), 0, false))).build());
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(OPEN, List.of(mage, boss), new LabeledRandom(Skirmish.SEED))
                .policyFor(c -> c == mage ? turn -> turn.castSpell(SpellCatalog.BURNING_HANDS, boss) : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly("Burning Hands", "Shield");
        assertThat(log.of(CombatEvent.Legendary.class)).hasSize(1);
        assertThat(mage.slotCount(1)).isZero();
    }

    // ---- one slot a turn -----------------------------------------------------------------------

    /** "On a turn, you can expend only one spell slot": the ogre's turn is another turn than the mage's. */
    @Test
    void itIsCastOnAnotherCreaturesTurnAfterALevelledSpellOnItsOwn() {
        Combatant mage = aMage(0, 2, 1, SpellCatalog.BURNING_HANDS);
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);
        assertThat(skirmish.turnOf(mage, SPEED).castSpell(SpellCatalog.BURNING_HANDS, ogre)).isPresent();
        assertThat(blow(skirmish, mage, CLUB)).isZero();
        assertThat(mage.slotCount(1)).isZero();
    }

    /** What the mage does before it walks away from an ogre that hits it as it goes. */
    private enum Before { NOTHING, A_CANTRIP, A_SLOT, A_QUICKENED_CANTRIP_AND_ANOTHER }

    /**
     * On its own turn the one slot of the turn is the caster's spell first: it wards itself only with its action spent and no slot, and
     * nothing after a Quickened spell. What it then casts counts for the turn.
     */
    @ParameterizedTest
    @CsvSource({"NOTHING, false", "A_CANTRIP, true", "A_SLOT, false", "A_QUICKENED_CANTRIP_AND_ANOTHER, false"})
    void onItsOwnTurnItIsTheOneSlotOfTheTurn(Before before, boolean cast) {
        Combatant mage = aMage(0, 3, 0, SpellCatalog.BURNING_HANDS, SpellCatalog.HEALING_WORD);
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);
        TurnApi turn = skirmish.turnOf(mage, SPEED);
        switch (before) {
            case NOTHING -> assertThat(turn.resources().action()).isTrue();
            case A_CANTRIP -> assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre)).isPresent();
            case A_SLOT -> assertThat(turn.castSpell(SpellCatalog.BURNING_HANDS, ogre)).isPresent();
            case A_QUICKENED_CANTRIP_AND_ANOTHER -> {
                assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre, null, true)).isPresent();
                assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre)).isPresent();
            }
        }
        int slots = mage.slotCount(1);
        turn.move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(skirmish.of(CombatEvent.Opportunity.class)).extracting(CombatEvent.Opportunity::hit).containsExactly(!cast);
        assertThat(mage.slotCount(1)).isEqualTo(cast ? slots - 1 : slots);
        assertThat(turn.castSpell(SpellCatalog.HEALING_WORD, mage).isPresent()).as("another levelled spell").isEqualTo(before == Before.NOTHING);
    }

    /** Nor does a Quickened spell follow on a levelled one: neither on a spell of its action nor on a Shield. Without the Shield it does. */
    @ParameterizedTest
    @CsvSource({"4, true", "5, false"})
    void whoWardedItselfOnItsWalkQuickensNothing(int over, boolean warded) {
        Combatant mage = aMage(over);
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);
        TurnApi turn = skirmish.turnOf(mage, SPEED);
        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre)).isPresent();
        turn.move(route(at(6, 5), at(7, 5), at(8, 5)));

        assertThat(skirmish.of(CombatEvent.SpellCast.class)).filteredOn(SHIELD::equals).hasSize(warded ? 1 : 0);
        assertThat(turn.castSpell(SpellCatalog.FIRE_BOLT, ogre, null, true).isPresent()).isEqualTo(!warded);
        assertThat(mage.resourceCount(ResourceIds.SORCERY)).isEqualTo(warded ? 4 : 2);
    }

    /** It is no spell for a turn: whoever tries to cast it on one casts nothing. */
    @Test
    void itIsNotCastWithAnActionNorQuickened() {
        Combatant mage = aMage(0);
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);
        TurnApi turn = skirmish.turnOf(mage, SPEED);
        assertThat(turn.castSpell(SpellCatalog.SHIELD, mage)).isEmpty();
        assertThat(turn.castSpell(SpellCatalog.SHIELD, mage, null, true)).isEmpty();
        assertThat(mage.slotCount(1)).isEqualTo(2);
        assertThat(turn.resources().action()).isTrue();
        assertThat(skirmish.events()).isEmpty();
    }

    // ---- the die of an ally --------------------------------------------------------------------

    /** Without Bless's die the blow would have been turned, or have missed: the die made it a hit. */
    @ParameterizedTest
    @CsvSource({"0, 7", "4, 7", "5, 0"})
    void aDieThatCarriesABlowPastTheShieldMadeItAHit(int overWithoutIt, int worth) {
        Combatant mage = aMage(overWithoutIt);
        ogre.applyBuff(new BuffSpec("bless", "priest", 10, Dice.of(0, 1, 5), null, 0, false, null, false));
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);
        assertThat(blow(skirmish, mage, CLUB)).isEqualTo(7);
        assertThat(mage.slotCount(1)).isEqualTo(2);
        assertThat(skirmish.of(CombatEvent.BuffBoost.class)).extracting(CombatEvent.BuffBoost::taken).containsExactly(worth);
    }

    /** The same of a ray. No Parry is in it: a knight has none against what comes from afar. */
    @ParameterizedTest
    @CsvSource({"true, 0, 9", "true, 4, 9", "true, 5, 0", "false, 0, 0"})
    void aDieThatCarriesARayPastTheShieldMadeItAHit(boolean mageAndNotKnight, int overWithoutIt, int worth) {
        Spell beam = aBeam("beams");
        Combatant rival = aRival(beam);
        rival.applyBuff(new BuffSpec("bless", "priest", 10, Dice.of(0, 1, 5), null, 0, false, null, false));
        Combatant mage = aMageAgainst(beam, rival, overWithoutIt);
        Combatant target = mageAndNotKnight ? mage : new Combatant(Skirmish.spec(MAGE, Side.PARTY, HP, at(6, 5)).ac(mage.effectiveAc())
                .features(List.of(() -> new MonsterTraits.Parries(new Parry("Parry", 3, null)))).build());
        Skirmish skirmish = Skirmish.on(OPEN, target, rival);
        assertThat(skirmish.turnOf(rival, SPEED).castSpell(beam, target)).hasValue(9);
        assertThat(skirmish.of(CombatEvent.BuffBoost.class)).extracting(CombatEvent.BuffBoost::taken).containsExactly(worth);
    }
}
