package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.melee;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.ColossusSlayerFeature;
import org.omnomnom.dnd.sim.domain.content.feature.PreciseHunterFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessHunterFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/** Hunter's Mark and Hex as spells: how they are cast and paid for, what they add to a hit, and when they move. */
class MarksTest {

    private static final Grid OPEN = Grid.open(40, 12);
    private static final int SPEED = 30;
    private static final int USES = 2;
    private static final String CASTER = "caster";
    private static final String PREY = "prey";
    private static final String SWORD = "Sword";
    private static final Spell MARK = SpellCatalog.HUNTERS_MARK;
    private static final Spell HEX = SpellCatalog.HEX;
    /** Fails every Constitution save. */
    private static final Map<Ability, Integer> FRAIL = Map.of(Ability.CON, -1000);

    private static CombatantSpec.Builder casterSpec() {
        SpellcastingSpec casting = new SpellcastingSpec(Ability.CHA, List.of(new SpellcastingSpec.Slot(1, 3), new SpellcastingSpec.Slot(2, 3)),
                List.of(SpellCatalog.ELDRITCH_BLAST), List.of(MARK, HEX, SpellCatalog.HOLD_PERSON), false);
        return Skirmish.spec(CASTER, Side.PARTY, 60, at(2, 5)).abilities(AbilityScores.of(10, 10, 10, 10, 10, 30))
                .spellcasting(casting).saveBonuses(FRAIL).extraAttacks(1);
    }

    /** A ranger has the free uses of Favored Enemy. */
    private static Combatant ranger(FeatureFactory... features) {
        return new Combatant(casterSpec().features(List.of(features)).resources(List.of(ResourceSpec.longRest(ResourceIds.HUNTERS_MARK, USES))).build());
    }

    private static Combatant warlock() {
        return new Combatant(casterSpec().build());
    }

    private static Combatant foe(String id, int x) {
        return new Combatant(Skirmish.spec(id, Side.ENEMY, 1000, at(x, 5)).build());
    }

    private static void drop(Combatant c) {
        c.takeDamage(c.hp());
        assertThat(c.isDying()).isTrue();
    }

    // ---- casting and paying ------------------------------------------------------------------------

    @Test
    void aFreeUsePaysForTheMarkAndNoSlotOfTheTurnIsSpent() {
        Combatant ranger = ranger();
        Combatant prey = foe(PREY, 20);
        Skirmish skirmish = Skirmish.on(OPEN, ranger, prey);
        TurnApi turn = skirmish.turnOf(ranger, SPEED);

        assertThat(turn.castSpell(MARK, prey)).hasValue(0);

        assertThat(ranger.resourceCount(ResourceIds.HUNTERS_MARK)).isEqualTo(USES - 1);
        assertThat(ranger.slotCount(1)).isEqualTo(3);
        assertThat(turn.resources().slotSpent()).isFalse();
        assertThat(turn.resources().levelledSpellCast()).isTrue();
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(turn.resources().action()).isTrue();
        assertThat(ranger.markedTarget()).isEqualTo(PREY);
        assertThat(ranger.concentratingOn()).isEqualTo(MARK.id());
        assertThat(skirmish.events()).containsExactly(
                new CombatEvent.SpellCast(CASTER, "Hunter's Mark", 1, 1, 0, 0, 0), new CombatEvent.Marked(CASTER, PREY));
    }

    @Test
    void withoutAFreeUseTheMarkTakesTheTurnsSlot() {
        Combatant warlock = warlock();
        Combatant prey = foe(PREY, 20);
        TurnApi turn = Skirmish.on(OPEN, warlock, prey).turnOf(warlock, SPEED);

        assertThat(turn.castSpell(HEX, prey, 2, false)).isPresent();

        assertThat(warlock.slotCount(2)).isEqualTo(2);
        assertThat(turn.resources().slotSpent()).isTrue();
        assertThat(turn.castSpell(SpellCatalog.HOLD_PERSON, prey)).as("a second slot in the turn").isEmpty();
    }

    /** A free cast is legal after a slot spell of the same turn, and a second slot is not; cast higher, the mark takes a slot. */
    @Test
    void theFreeCastIsNoSecondSlot() {
        Combatant ranger = ranger();
        Combatant prey = foe(PREY, 10);
        TurnApi turn = Skirmish.on(OPEN, ranger, prey).turnOf(ranger, SPEED);
        assertThat(turn.castSpell(SpellCatalog.HOLD_PERSON, prey)).isPresent();

        assertThat(turn.castSpell(MARK, prey, 2, false)).as("with a slot of level 2").isEmpty();
        assertThat(turn.castSpell(MARK, prey, 1, false)).isPresent();

        assertThat(ranger.resourceCount(ResourceIds.HUNTERS_MARK)).isEqualTo(USES - 1);
        TurnApi next = Skirmish.on(OPEN, ranger, prey).turnOf(ranger, SPEED);
        assertThat(next.castSpell(MARK, prey, 2, false)).isPresent();
        assertThat(ranger.resourceCount(ResourceIds.HUNTERS_MARK)).isEqualTo(USES - 1);
        assertThat(ranger.slotCount(2)).isEqualTo(1);
    }

    /** 90 ft and not 95; not without the Bonus Action, not on an ally, and not on the fallen. Nothing is spent. */
    @Test
    void aMarkThatCannotBeCastSpendsNothing() {
        Combatant ranger = ranger();
        Combatant inRange = foe("in range", 20);
        Combatant tooFar = foe("too far", 21);
        Combatant ally = Skirmish.hero("ally", 40, at(3, 5));
        Combatant down = foe("down", 4);
        drop(down);
        Skirmish skirmish = Skirmish.on(OPEN, ranger, inRange, tooFar, ally, down);
        TurnApi turn = skirmish.turnOf(ranger, SPEED);

        assertThat(turn.castSpell(MARK, tooFar)).isEmpty();
        assertThat(turn.castSpell(MARK, ally)).isEmpty();
        assertThat(turn.castSpell(MARK, down)).isEmpty();
        turn.resources().bonus = false;
        assertThat(turn.castSpell(MARK, inRange)).isEmpty();

        assertThat(ranger.resourceCount(ResourceIds.HUNTERS_MARK)).isEqualTo(USES);
        assertThat(ranger.markedTarget()).isNull();
        assertThat(skirmish.events()).isEmpty();
        turn.resources().bonus = true;
        assertThat(turn.castSpell(MARK, inRange)).isPresent();
    }

    // ---- what it adds to a hit ---------------------------------------------------------------------

    private static Combatant marks(Combatant caster, Spell mark, Combatant prey) {
        caster.setConcentratingOn(mark.id());
        caster.setMarkedTarget(prey.id());
        return caster;
    }

    /**
     * The draws of a ranger's hit stand where they always stood: the weapon's dice, the die of the mark, the die of
     * Colossus Slayer, all from the one stream of the hit.
     */
    @Test
    void theDieOfTheMarkIsRolledAfterTheWeaponsDiceAndBeforeTheFeatures() {
        AttackProfile bow = AttackProfile.builder("Bow", AttackKind.RANGED, 20, Dice.of(1, 8, 3), DamageType.PIERCING).rangeFt(150).build();
        Combatant guarded = new Combatant(Skirmish.spec("guarded", Side.ENEMY, 1000, at(20, 5))
                .damageResponses(Map.of(DamageType.FORCE, DamageResponse.IMMUNE)).build());
        guarded.takeDamage(1);
        Combatant open = foe("open", 20);
        open.takeDamage(1);
        for (Combatant target : List.of(open, guarded)) {
            Combatant ranger = marks(ranger(ColossusSlayerFeature::new), MARK, target);
            Rng stream = new LabeledRandom(Skirmish.SEED).stream(CASTER + ":Bow:" + target.id() + ":dmg");
            int weapon = Dice.of(1, 8, 3).roll(stream);
            int mark = Dice.of(1, 6).roll(stream);
            int colossus = Dice.of(1, 8).roll(stream);

            assertThat(Skirmish.on(OPEN, ranger, target).turnOf(ranger, SPEED).attack(target, bow))
                    .as("the mark's %d is Force, which %s takes or not", mark, target.id())
                    .hasValue(weapon + colossus + (target == open ? mark : 0));
        }
    }

    private static int swordHit(Combatant attacker, Combatant target, WeaponAttackResolver.Source source, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(attacker, target));
        all.addAll(List.of(others));
        return Skirmish.on(OPEN, all.toArray(Combatant[]::new)).resolvers().weapons()
                .resolve(attacker, target, melee(SWORD, 5, 0), source).orElseThrow().damage();
    }

    /** The first d6 of the stream a sword's hit on this creature is rolled from. */
    private static int firstDie(Combatant target) {
        return Dice.of(1, 6).roll(new LabeledRandom(Skirmish.SEED).stream(CASTER + ":" + SWORD + ":" + target.id() + ":dmg"));
    }

    /** The sword itself deals nothing, so all there is is the mark's: on a hit in any kind of attack. */
    @Test
    void itRidesOnEveryWeaponHitOnTheMarkedCreatureAndOnNoOther() {
        Combatant prey = foe(PREY, 3);
        Combatant other = foe("other", 3);
        for (WeaponAttackResolver.Source source : WeaponAttackResolver.Source.values()) {
            assertThat(swordHit(marks(ranger(), MARK, prey), prey, source)).as("%s", source).isEqualTo(firstDie(prey));
            assertThat(swordHit(marks(ranger(), MARK, prey), other, source)).as("%s at another", source).isZero();
        }
    }

    /** A mark is nothing without the concentration that holds it, and only a mark is one. */
    @Test
    void itRidesOnNothingWhenTheCasterConcentratesOnSomethingElse() {
        Combatant prey = foe(PREY, 3);
        Combatant ranger = marks(ranger(), MARK, prey);
        ranger.setConcentratingOn(SpellCatalog.HOLD_PERSON.id());
        assertThat(swordHit(ranger, prey, WeaponAttackResolver.Source.ACTION)).isZero();
        ranger.setConcentratingOn(null);
        assertThat(swordHit(ranger, prey, WeaponAttackResolver.Source.ACTION)).isZero();
    }

    /** Whatever the response to the type: half, rounded down; nothing; twice. */
    @ParameterizedTest
    @CsvSource({"RESISTANT", "IMMUNE", "VULNERABLE", "NORMAL"})
    void itIsReducedByTheTargetsResponseToItsType(DamageResponse response) {
        for (Spell mark : List.of(MARK, HEX)) {
            DamageType type = ((SpellKind.Mark) mark.kind()).damageType();
            Combatant prey = new Combatant(Skirmish.spec(PREY, Side.ENEMY, 1000, at(3, 5)).damageResponses(Map.of(type, response)).build());
            assertThat(swordHit(marks(warlock(), mark, prey), prey, WeaponAttackResolver.Source.ACTION))
                    .isEqualTo(DamageMitigation.applyResponse(firstDie(prey), response));
        }
    }

    /**
     * Two beams of an Eldritch Blast at a creature that stands paralyzed beside nobody: each that hits carries the die, from
     * the stream of the spell's damage, after the beam's own dice.
     */
    @Test
    void itRidesOnEveryBeamThatHits() {
        Combatant prey = foe(PREY, 12);
        Combatant warlock = marks(warlock(), HEX, prey);
        Rng stream = new LabeledRandom(Skirmish.SEED).stream(CASTER + ":eldritch-blast:dmg");
        int expected = 0;
        for (int beam = 0; beam < 2; beam++) {
            int face = Faces.of(CASTER + ":eldritch-blast:" + PREY + ":atk:" + beam).plain();
            assertThat(face).as("beam %d hits, and is no critical hit", beam).isBetween(2, 19);
            expected += Dice.of(1, 10).roll(stream) + 10 + Dice.of(1, 6).roll(stream);
        }

        assertThat(Skirmish.on(OPEN, warlock, prey).turnOf(warlock, SPEED).castSpell(SpellCatalog.ELDRITCH_BLAST, prey)).hasValue(expected);
    }

    /** The die on a beam is of its own type: a creature immune to it takes the beam alone. */
    @Test
    void onABeamTooItIsReducedByTheTargetsResponse() {
        Combatant prey = new Combatant(Skirmish.spec(PREY, Side.ENEMY, 1000, at(12, 5))
                .damageResponses(Map.of(DamageType.NECROTIC, DamageResponse.IMMUNE)).build());
        Combatant warlock = marks(warlock(), HEX, prey);
        Rng stream = new LabeledRandom(Skirmish.SEED).stream(CASTER + ":eldritch-blast:dmg");
        int beams = 0;
        for (int beam = 0; beam < 2; beam++) {
            beams += Dice.of(1, 10).roll(stream) + 10;
            Dice.of(1, 6).roll(stream);
        }

        assertThat(Skirmish.on(OPEN, warlock, prey).turnOf(warlock, SPEED).castSpell(SpellCatalog.ELDRITCH_BLAST, prey)).hasValue(beams);
    }

    /** A critical hit rolls the die twice, with a weapon and with a beam. */
    @Test
    void aCriticalHitDoublesItsDie() {
        AttackProfile keen = AttackProfile.builder(SWORD, AttackKind.MELEE, 20, Dice.of(0, 1, 0), DamageType.SLASHING).critRange(2).build();
        Combatant prey = foe(PREY, 3);
        Rng stream = new LabeledRandom(Skirmish.SEED).stream(CASTER + ":" + SWORD + ":" + PREY + ":dmg");
        int twice = Dice.of(1, 6).roll(stream) + Dice.of(1, 6).roll(stream);
        Combatant ranger = marks(ranger(), MARK, prey);
        assertThat(Skirmish.on(OPEN, ranger, prey).turnOf(ranger, SPEED).attack(prey, keen)).hasValue(twice);

        // A ray that comes up a natural 20 against a target out of its reach otherwise: Armor Class 100.
        Spell ray = new Spell("ray", "Ray", 0, Spell.CastingTime.ACTION, 120, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 0), DamageType.FIRE).withRays(60));
        Combatant armored = new Combatant(CombatantSpec.builder("armored", "armored", Side.ENEMY, 5, AbilityScores.allTens(), 100, 1000)
                .position(at(12, 5)).build());
        Combatant warlock = marks(warlock(), HEX, armored);
        Rng rays = new LabeledRandom(Skirmish.SEED).stream(CASTER + ":ray:dmg");
        int expected = 0;
        int criticals = 0;
        for (int i = 0; i < 60; i++) {
            if (Faces.of(CASTER + ":ray:armored:atk:" + i).plain() == 20) {
                expected += Dice.of(1, 6).roll(rays) + Dice.of(1, 6).roll(rays);
                criticals++;
            }
        }
        assertThat(criticals).isPositive();
        assertThat(Skirmish.on(OPEN, warlock, armored).turnOf(warlock, SPEED).castSpell(ray, armored)).hasValue(expected);
    }

    // ---- moving it ---------------------------------------------------------------------------------

    @Test
    void theMarkMovesForTheBonusActionAloneOnceItsCreatureIsDown() {
        Combatant ranger = ranger();
        Combatant prey = foe(PREY, 3);
        Combatant next = foe("next", 20);
        Skirmish skirmish = Skirmish.on(OPEN, ranger, prey, next);
        marks(ranger, MARK, prey);
        TurnApi turn = skirmish.turnOf(ranger, SPEED);

        assertThat(turn.moveMark(next)).as("while its creature stands").isFalse();
        assertThat(turn.resources().bonus()).isTrue();
        drop(prey);
        assertThat(turn.moveMark(next)).as("on the turn on which it dropped").isTrue();

        assertThat(ranger.markedTarget()).isEqualTo("next");
        assertThat(ranger.concentratingOn()).isEqualTo(MARK.id());
        assertThat(turn.resources().bonus()).isFalse();
        assertThat(turn.resources().action()).isTrue();
        assertThat(turn.resources().levelledSpellCast()).isFalse();
        assertThat(ranger.resourceCount(ResourceIds.HUNTERS_MARK)).isEqualTo(USES);
        assertThat(skirmish.events()).containsExactly(new CombatEvent.Marked(CASTER, "next"));
    }

    /** "on a later turn": the creature must have been down as the caster's turn began. */
    @Test
    void aHexMovesOnALaterTurnThanTheOneOnWhichItsCreatureDropped() {
        Combatant warlock = warlock();
        Combatant prey = foe(PREY, 3);
        Combatant next = foe("next", 5);
        Skirmish skirmish = Skirmish.on(OPEN, warlock, prey, next);
        marks(warlock, HEX, prey);
        TurnApi sameTurn = skirmish.turnOf(warlock, SPEED);
        drop(prey);

        assertThat(sameTurn.moveMark(next)).isFalse();
        assertThat(sameTurn.resources().bonus()).isTrue();
        assertThat(skirmish.turnOf(warlock, SPEED).moveMark(next)).isTrue();
        assertThat(warlock.markedTarget()).isEqualTo("next");
        assertThat(warlock.availableSlotLevels()).containsExactly(1, 2);
        assertThat(warlock.slotCount(1) + warlock.slotCount(2)).isEqualTo(6);
    }

    /** Down as the turn began and up again before the mark was moved: it stays where it is. */
    @Test
    void aMarkWhoseCreatureGotUpAgainStaysOnIt() {
        Combatant warlock = warlock();
        Combatant prey = foe(PREY, 3);
        drop(prey);
        Skirmish skirmish = Skirmish.on(OPEN, warlock, prey, foe("next", 5));
        marks(warlock, HEX, prey);
        TurnApi turn = skirmish.turnOf(warlock, SPEED);
        prey.heal(1);

        assertThat(turn.moveMark(skirmish.ctx().roster().find("next").orElseThrow())).isFalse();

        assertThat(warlock.markedTarget()).isEqualTo(PREY);
        assertThat(swordHit(warlock, prey, WeaponAttackResolver.Source.ACTION)).isPositive();
    }

    @Test
    void theMarkMovesToNobodyItCouldNotBeCastOn() {
        Combatant ranger = ranger();
        Combatant prey = foe(PREY, 3);
        drop(prey);
        Combatant tooFar = foe("too far", 21);
        Combatant ally = Skirmish.hero("ally", 40, at(3, 6));
        Combatant alsoDown = foe("also down", 4);
        drop(alsoDown);
        Combatant charmer = foe("charmer", 6);
        ranger.applyEffect(EffectSpec.of(charmer.id(), "Charm", Ending.OPEN, Condition.CHARMED));
        Combatant good = foe("good", 20);
        Skirmish skirmish = Skirmish.on(OPEN, ranger, prey, tooFar, ally, alsoDown, charmer, good);
        TurnApi without = skirmish.turnOf(ranger, SPEED);
        assertThat(without.moveMark(good)).as("without a mark").isFalse();
        marks(ranger, MARK, prey);
        TurnApi turn = skirmish.turnOf(ranger, SPEED);

        for (Combatant wrong : List.of(tooFar, ally, alsoDown, charmer, prey)) {
            assertThat(turn.moveMark(wrong)).as(wrong.id()).isFalse();
        }
        turn.resources().bonus = false;
        assertThat(turn.moveMark(good)).as("without the Bonus Action").isFalse();
        turn.resources().bonus = true;
        assertThat(turn.moveMark(good)).isTrue();
    }

    // ---- the two features of the ranger that ride on it --------------------------------------------

    /** The ranger fails any save it makes: damage ends its concentration unless it makes none. */
    @ParameterizedTest
    @CsvSource({"true, true, true", "true, false, false", "false, true, false"})
    void relentlessHunterMakesNoSaveForTheMarkAndOneForAnythingElse(boolean relentless, boolean theMark, boolean keepsIt) {
        Combatant ranger = relentless ? ranger(RelentlessHunterFeature::new) : ranger();
        Combatant prey = foe(PREY, 8);
        Skirmish skirmish = Skirmish.on(OPEN, ranger, prey);
        marks(ranger, theMark ? MARK : HEX, prey);

        skirmish.applier().deal(prey, ranger, Damage.of(DamageType.FORCE, 10));

        assertThat(ranger.markedTarget()).isEqualTo(keepsIt ? PREY : null);
        assertThat(skirmish.ctx().nextConcentrationSeq()).as("saves rolled").isEqualTo(keepsIt ? 0 : 1);
    }

    @Test
    void relentlessHunterLosesTheMarkWhenItDrops() {
        Combatant ranger = ranger(RelentlessHunterFeature::new);
        Combatant prey = foe(PREY, 8);
        Skirmish skirmish = Skirmish.on(OPEN, ranger, prey);
        marks(ranger, MARK, prey);

        skirmish.applier().deal(prey, ranger, Damage.of(DamageType.FORCE, ranger.hp()));

        assertThat(ranger.markedTarget()).isNull();
        assertThat(skirmish.of(CombatEvent.ConcentrationBroken.class)).hasSize(1);
    }

    /** Eight swords at the marked creature and eight at another: the first have Advantage. */
    @Test
    void preciseHunterAttacksTheMarkedCreatureWithAdvantage() {
        Combatant ranger = new Combatant(casterSpec().features(List.of(PreciseHunterFeature::new)).extraAttacks(15).build());
        Combatant prey = foe(PREY, 3);
        Combatant other = foe("other", 1);
        Skirmish skirmish = Skirmish.on(OPEN, ranger, prey, other);
        marks(ranger, MARK, prey);
        TurnApi turn = skirmish.turnOf(ranger, SPEED);
        List<Integer> expected = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            assertThat(turn.attack(prey, melee("Blade " + i, 5, 1))).isPresent();
            assertThat(turn.attack(other, melee("Blade " + i, 5, 1))).isPresent();
            expected.add(Faces.of(CASTER + ":Blade " + i + ":" + PREY).withAdvantage());
            expected.add(Faces.of(CASTER + ":Blade " + i + ":other").plain());
        }
        assertThat(skirmish.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::d20).containsExactlyElementsOf(expected);
    }
}
