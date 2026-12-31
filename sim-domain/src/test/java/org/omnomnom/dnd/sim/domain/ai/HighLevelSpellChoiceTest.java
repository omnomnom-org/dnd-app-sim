package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.DamageScaling;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.EvasionFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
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
 * Which of two spells of the same slot the policy casts, where the difference between them is what only the damage spells of level 4
 * and up have: a second kind of damage, damage at the end of the next turn, further targets and a creature type that fails without a
 * roll. The policy is told that a save is failed half the time, so a spell for half on a success is worth three quarters of its
 * damage.
 */
class HighLevelSpellChoiceTest {

    private static final Grid FIELD = Grid.open(40, 20);
    private static final int STURDY = 1000;
    private static final Cell CASTER = new Cell(2, 10);
    private static final Cell AHEAD = new Cell(16, 10);
    private static final String MAGE = "mage";
    private static final String FLAT = "flat";
    private static final String TWIST = "twist";

    private static DamageScaling fixed(int damage) {
        return (slot, level) -> Dice.of(0, 1, damage);
    }

    private static SpellKind.SaveDamage half(int damage, DamageType type) {
        return SpellKind.SaveDamage.of(Ability.DEX, fixed(damage), type, SpellKind.OnSuccess.HALF);
    }

    private static Spell spell(String name, SpellKind.SaveDamage kind) {
        return new Spell(name, name, 5, Spell.CastingTime.ACTION, kind.area() == null ? 150 : kind.area().aimedReachFt(), false, kind);
    }

    private static Spell flat(int damage) {
        return spell(FLAT, half(damage, DamageType.FORCE));
    }

    private static Spell twoKinds() {
        return spell(TWIST, half(20, DamageType.FIRE).alsoDealing(fixed(12), DamageType.RADIANT));
    }

    private static CombatantSpec.Builder foe(String id, Cell at) {
        return CombatantSpec.builder(id, id, Side.ENEMY, 5, AbilityScores.allTens(), 15, STURDY).position(at);
    }

    /** A friend beside the enemies with this many Hit Points left, whose next turns are worth something. */
    private static CombatantSpec.Builder fighter(int left) {
        return CombatantSpec.builder("friend", "friend", Side.PARTY, 5, AbilityScores.allTens(), 15, left)
                .position(new Cell(15, 10))
                .attacks(List.of(SureBlow.usual(15, "Axe", AttackKind.MELEE, 80, DamageType.SLASHING).build()));
    }

    /** What the mage did with its one slot of level 5 or 6 on its first turn. */
    private record Cast(String spell, int targets, List<Combatant> foes) {}

    private static Cast casts(int slot, List<Spell> spells, List<CombatantSpec.Builder> others) {
        Combatant mage = new Combatant(CombatantSpec.builder(MAGE, MAGE, Side.PARTY, 11, AbilityScores.allTens(), 15, STURDY)
                .position(CASTER)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(slot, 1)), List.of(), spells, false))
                .build());
        List<Combatant> foes = others.stream().map(spec -> new Combatant(spec.build())).toList();
        List<Combatant> all = new ArrayList<>(List.of(mage));
        all.addAll(foes);
        EventLog log = new EventLog();
        Encounter.builder(FIELD, all, new LabeledRandom(5))
                .policyFor(c -> c == mage ? HalfSaves.told(TacticalPolicy.DEFAULT) : TurnPolicy.IDLE).sink(log).build().runRound();
        return log.of(CombatEvent.SpellCast.class).stream().findFirst()
                .map(cast -> new Cast(cast.spell(), cast.targets(), foes))
                .orElse(new Cast("nothing", 0, foes));
    }

    private static String casts(List<Spell> spells, CombatantSpec.Builder... foes) {
        return casts(5, spells, List.of(foes)).spell();
    }

    // ---- two kinds of damage ----------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"31, twist", "33, flat"})
    void bothKindsCount(int other, String expected) {
        assertThat(casts(List.of(flat(other), twoKinds()), foe("ogre", AHEAD))).isEqualTo(expected);
    }

    /** What a creature is immune to is not counted, and only that: the other kind still is. */
    @ParameterizedTest
    @CsvSource({"RADIANT, 21, flat", "RADIANT, 19, twist", "FIRE, 13, flat", "FIRE, 11, twist"})
    void onlyTheKindThatHurtsCounts(DamageType proof, int other, String expected) {
        CombatantSpec.Builder ogre = foe("ogre", AHEAD).damageResponses(Map.of(proof, DamageResponse.IMMUNE));
        assertThat(casts(List.of(flat(other), twoKinds()), ogre)).isEqualTo(expected);
    }

    /** A spell of which the first kind cannot hurt the creature is cast all the same, with an area and without. */
    @Test
    void theSecondKindIsReasonEnoughToCastIt() {
        CombatantSpec.Builder fireproof = foe("devil", AHEAD).damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE));
        Spell area = spell(TWIST, half(20, DamageType.FIRE).alsoDealing(fixed(12), DamageType.RADIANT).over(new Area.Sphere(10, 150)));
        assertThat(List.of(casts(List.of(twoKinds()), fireproof), casts(List.of(area), fireproof))).containsExactly(TWIST, TWIST);
    }

    /** Everything within 70 ft of the caster, which leaves no way to aim past a friend who stands there. */
    private static final Area ALL_ROUND = new Area.Emanation(70);

    /**
     * A friend beside the target that only the radiance can hurt still counts against the area: 24 against the ogre less 9 to the friend
     * is less than the 20 of a spell that spares it.
     */
    @Test
    void theSecondKindBurnsAFriendToo() {
        Spell area = spell(TWIST, half(20, DamageType.FIRE).alsoDealing(fixed(12), DamageType.RADIANT).over(ALL_ROUND));
        Spell single = spell(FLAT, half(27, DamageType.FORCE));
        CombatantSpec.Builder friend = CombatantSpec.builder("friend", "friend", Side.PARTY, 5, AbilityScores.allTens(), 15, STURDY)
                .position(new Cell(15, 10)).damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE));
        assertThat(casts(List.of(single, area), foe("ogre", AHEAD), friend)).isEqualTo(FLAT);
    }

    /** The fire alone would leave a friend with 25 Hit Points standing, both kinds together do not; with 33 they do. */
    @ParameterizedTest
    @CsvSource({"25, flat", "33, twist"})
    void theSecondKindCanDropAFriend(int left, String expected) {
        Spell area = spell(TWIST, half(20, DamageType.FIRE).alsoDealing(fixed(12), DamageType.RADIANT).over(ALL_ROUND));
        assertThat(casts(List.of(flat(30), area), foe("one", AHEAD), foe("two", new Cell(16, 9)), fighter(left))).isEqualTo(expected);
    }

    // ---- damage at the end of the next turn -------------------------------------------------------

    private static Spell later(int now, int later, DamageType laterType) {
        return spell(TWIST, half(now, DamageType.ACID).dealingLater(Dice.of(0, 1, later), laterType));
    }

    /** 15 of the 20 at once, and half of what comes later to whoever fails: 22 and 23 against 22.5. */
    @ParameterizedTest
    @CsvSource({"14, flat", "16, twist"})
    void whatComesLaterCounts(int later, String expected) {
        assertThat(casts(List.of(flat(30), later(20, later, DamageType.ACID)), foe("ogre", AHEAD))).isEqualTo(expected);
    }

    @Test
    void whatComesLaterOfAKindThatCannotHurtDoesNotCount() {
        CombatantSpec.Builder proof = foe("ogre", AHEAD).damageResponses(Map.of(DamageType.POISON, DamageResponse.IMMUNE));
        assertThat(casts(List.of(flat(30), later(20, 40, DamageType.POISON)), proof)).isEqualTo(FLAT);
    }

    /** With Evasion 5 of the 20 and a quarter of what comes later, against 7.5 of the 30. */
    @ParameterizedTest
    @CsvSource({"8, flat", "12, twist"})
    void evasionHalvesWhatComesLater(int later, String expected) {
        CombatantSpec.Builder rogue = foe("rogue", AHEAD).features(List.of(EvasionFeature::new));
        assertThat(casts(List.of(flat(30), later(20, later, DamageType.ACID)), rogue)).isEqualTo(expected);
    }

    /** Now and later together are no more than a creature has left: with 25 both spells are worth all of it, and the first is cast. */
    @Test
    void nowAndLaterTogetherAreNoMoreThanACreatureHasLeft() {
        CombatantSpec.Builder hurt = CombatantSpec.builder("ogre", "ogre", Side.ENEMY, 5, AbilityScores.allTens(), 15, 25).position(AHEAD);
        assertThat(casts(List.of(flat(40), later(30, 30, DamageType.ACID)), hurt)).isEqualTo(FLAT);
    }

    /**
     * A friend in the area whom the later damage could drop loses its next turns: with 25 Hit Points the 20 now do not drop it, the 32
     * with what comes later do, and with 33 neither does.
     */
    @ParameterizedTest
    @CsvSource({"25, flat", "33, twist"})
    void whatComesLaterCanDropAFriend(int left, String expected) {
        Spell area = spell(TWIST, half(20, DamageType.ACID).dealingLater(Dice.of(0, 1, 12), DamageType.ACID).over(ALL_ROUND));
        assertThat(casts(List.of(flat(26), area), foe("one", AHEAD), foe("two", new Cell(16, 9)), fighter(left))).isEqualTo(expected);
    }

    // ---- further targets --------------------------------------------------------------------------

    private static Spell leaping(int damage) {
        return spell(TWIST, half(damage, DamageType.LIGHTNING).leapingTo(5, 1, 30));
    }

    /** Twice 15 beat 22.5 where a second opponent is near enough; where it is 35 ft off, they do not. */
    @ParameterizedTest
    @CsvSource({"22, twist, 2", "23, flat, 1"})
    void theFurtherTargetsCount(int secondX, String expected, int targets) {
        Cast cast = casts(5, List.of(flat(30), leaping(20)), List.of(foe("one", AHEAD), foe("two", new Cell(secondX, 10))));
        assertThat(List.of(cast.spell(), cast.targets())).containsExactly(expected, targets);
    }

    @Test
    void aHigherSlotGivesAnotherTarget() {
        Cast cast = casts(6, List.of(flat(50), leaping(20)),
                List.of(foe("one", AHEAD), foe("two", new Cell(18, 10)), foe("three", new Cell(17, 12))));
        assertThat(List.of(cast.spell(), cast.targets())).containsExactly(TWIST, 3);
    }

    /** It goes on to the one on whom it is worth the most, past one with next to nothing left and one that it cannot hurt. */
    @Test
    void itGoesOnToWhomItIsWorthTheMost() {
        CombatantSpec.Builder spent = CombatantSpec.builder("spent", "spent", Side.ENEMY, 5, AbilityScores.allTens(), 15, 2)
                .position(new Cell(17, 10));
        CombatantSpec.Builder earthed = foe("earthed", new Cell(17, 11))
                .damageResponses(Map.of(DamageType.LIGHTNING, DamageResponse.IMMUNE));
        Cast cast = casts(5, List.of(leaping(20)), List.of(foe("one", AHEAD), spent, earthed, foe("sound", new Cell(17, 9))));
        assertThat(cast.foes().stream().filter(c -> c.hp() < c.maxHp()).map(Combatant::id).toList()).containsExactly("one", "sound");
    }

    // ---- a type that fails without a roll ---------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"plant, twist", "giant, flat"})
    void aCreatureThatFailsWithoutARollIsWorthAllOfIt(String type, String expected) {
        Spell blight = spell(TWIST, half(30, DamageType.NECROTIC).failedByEvery("plant"));
        assertThat(casts(List.of(flat(35), blight), foe("foe", AHEAD).creatureType(type))).isEqualTo(expected);
    }
}
