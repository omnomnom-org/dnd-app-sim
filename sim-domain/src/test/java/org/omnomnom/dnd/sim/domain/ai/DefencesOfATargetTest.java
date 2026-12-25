package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.feature.DeflectAttacksFeature;
import org.omnomnom.dnd.sim.domain.content.feature.UncannyDodgeFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What a creature that chooses whom to attack knows of the others' Reactions: what is up and what is spent, and nothing of what
 * may still come. A Shield that has been cast is Armor Class like any other, the slot it took is gone, and past a creature that
 * has used its Reaction one walks freely. That a hit may be dodged, deflected or turned aside weighs with nobody.
 */
class DefencesOfATargetTest {

    private static final double CLOSE = 1e-12;
    private static final int SEED = 11;
    private static final int AC = 12;
    private static final String MONSTER = "monster";
    private static final String WIZARD = "wizard";
    private static final String FIGHTER = "fighter";
    private static final String ROGUE = "rogue";

    private static CombatantSpec.Builder creature(String id, Side side, int x, int y, int hp) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.of(10, 10, 10, 16, 10, 16), AC, hp).position(new Cell(x, y));
    }

    private static AttackProfile sword(int damage) {
        return SureBlow.usual(AC, "Sword", AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static Combatant monster(int hp, int damage) {
        return new Combatant(creature(MONSTER, Side.ENEMY, 6, 5, hp).attacks(List.of(sword(damage))).build());
    }

    /** A fighter whose turn is worth 13.2. */
    private static Combatant fighter() {
        return new Combatant(creature(FIGHTER, Side.PARTY, 7, 5, 100).attacks(List.of(sword(22))).build());
    }

    private static CombatantSpec.Builder caster(int hp, int armorClass, int slotsOfLevel1, Spell... spells) {
        return CombatantSpec.builder(WIZARD, WIZARD, Side.PARTY, 5, AbilityScores.of(10, 10, 10, 16, 10, 16), armorClass, hp)
                .position(new Cell(5, 5)).spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, slotsOfLevel1)),
                        List.of(SpellCatalog.FIRE_BOLT), List.of(spells), false));
    }

    /** A round in which nobody but {@code actor} does anything on its turn. */
    private static EventLog round(Combatant actor, Combatant... others) {
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(20, 12), Stream.concat(Stream.of(actor), Stream.of(others)).toList(), new LabeledRandom(SEED))
                .policyFor(c -> c == actor ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    private static List<String> attackedBy(String attacker, EventLog log) {
        return log.of(CombatEvent.Attack.class).stream().filter(a -> a.attacker().equals(attacker)).map(CombatEvent.Attack::target).toList();
    }

    private static List<String> castBy(EventLog log) {
        return log.of(CombatEvent.SpellCast.class).stream().map(CombatEvent.SpellCast::spell).toList();
    }

    // ---- a Shield that is up -------------------------------------------------------------------

    /** A blow for 10 is expected to finish a wizard with 6 Hit Points at an Armor Class of 12, and not at one of 17. */
    @ParameterizedTest
    @CsvSource({"0, wizard", "5, fighter"})
    void aShieldThatIsUpIsReckonedWith(int more, String attacked) {
        Combatant wizard = new Combatant(caster(6, AC, 0).build());
        wizard.applyEffect(EffectSpec.of(WIZARD, "Shield", new Ending.Rounds(10)).withAcBonus(more));

        assertThat(attackedBy(MONSTER, round(monster(100, 10), wizard, fighter()))).containsExactly(attacked);
    }

    // ---- what may still come -------------------------------------------------------------------

    /**
     * Whoever would take less of the blow, or none of it, is attacked as if it had no Reaction: with 6 Hit Points left it is taken
     * for finished by 10 at six in ten, and is on its feet afterwards.
     */
    @ParameterizedTest
    @CsvSource({"true, Deflect Attacks", "false, Uncanny Dodge"})
    void whatATargetMayDoAboutAHitIsNotReckonedWith(boolean isMonk, String reaction) {
        Combatant hero = new Combatant(creature("hero", Side.PARTY, 5, 5, 6)
                .features(List.of(() -> isMonk ? new DeflectAttacksFeature(5, false) : new UncannyDodgeFeature())).build());

        EventLog log = round(monster(100, 10), hero, fighter());

        assertThat(attackedBy(MONSTER, log)).containsExactly("hero");
        assertThat(log.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::ability).containsExactly(reaction);
        assertThat(hero.hp()).isPositive();
    }

    // ---- a Reaction that is spent --------------------------------------------------------------

    /**
     * A runner with 16 Hit Points beside a rogue, whose sword is expected to do 6 to it on the way, more than a quarter of them,
     * would finish the wizard five cells off. It stays while the rogue has its Reaction, and goes once the rogue has dodged the
     * blow of another.
     */
    @ParameterizedTest
    @CsvSource({"true, wizard", "false, rogue"})
    void pastWhoeverHasDodgedOneWalksFreely(boolean struckBefore, String attacked) {
        AttackProfile sword = sword(10);
        Combatant rogue = new Combatant(creature(ROGUE, Side.PARTY, 5, 5, 100).attacks(List.of(sword)).features(List.of(UncannyDodgeFeature::new)).build());
        Combatant wizard = new Combatant(creature(WIZARD, Side.PARTY, 11, 5, 3).build());
        Combatant striker = new Combatant(first("striker", 40, 4).attacks(List.of(sword)).build());
        Combatant runner = new Combatant(first("runner", 16, 6).attacks(List.of(sword)).build());
        TurnPolicy strikes = turn -> turn.attack(rogue, sword);

        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(Grid.open(20, 12), List.of(striker, runner, rogue, wizard), new LabeledRandom(SEED))
                .policyFor(c -> c == runner ? TacticalPolicy.DEFAULT : c == striker && struckBefore ? strikes : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();

        assertThat(log.of(CombatEvent.Turn.class)).extracting(CombatEvent.Turn::id).startsWith("striker", "runner");
        assertThat(attackedBy("runner", log)).containsExactly(attacked);
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
    }

    /** One of the monsters, whose turn comes before those of the party: the more so the more Hit Points it has. */
    private static CombatantSpec.Builder first(String id, int hp, int x) {
        return CombatantSpec.builder(id, id, Side.ENEMY, 5, AbilityScores.of(10, 100 + 2 * hp, 10, 10, 10, 10), AC, hp).position(new Cell(x, 5));
    }

    /** In the eyes of an opponent that nothing sets apart from another. */
    private static double worthOfATurn(Combatant c) {
        return TacticalPolicy.worthOfATurn(c, new Combatant(creature("asker", Side.ENEMY, 1, 1, 10).build()));
    }

    // ---- a slot that a Shield may take ---------------------------------------------------------

    /** Burning Hands for 7.875 while there is a slot, whether or not a Shield may want it; a Shield itself is no damage. */
    @Test
    void aShieldAddsNothingToWhatAWizardIsFearedFor() {
        assertThat(worthOfATurn(new Combatant(caster(50, AC, 1, SpellCatalog.BURNING_HANDS).build()))).isCloseTo(7.875, within(CLOSE));
        assertThat(worthOfATurn(new Combatant(caster(50, AC, 1, SpellCatalog.SHIELD, SpellCatalog.BURNING_HANDS).build()))).isCloseTo(7.875, within(CLOSE));
        assertThat(worthOfATurn(new Combatant(caster(50, AC, 1, SpellCatalog.SHIELD).build()))).isCloseTo(6.6, within(CLOSE));
    }

    /** The last slot of level 1 goes to a Shield: what is left to fear is the Fire Bolt, and the Armor Class is another. */
    @Test
    void whoseLastSlotWentToAShieldIsFearedForItsCantrip() {
        int total = 3 + Dice.rollD20(new LabeledRandom(SEED).stream(MONSTER + ":Sword:" + WIZARD));
        AttackProfile plain = AttackProfile.builder("Sword", AttackKind.MELEE, 3, Dice.of(0, 1, 5), DamageType.SLASHING).reachFt(5).build();
        Combatant ogre = new Combatant(creature(MONSTER, Side.ENEMY, 6, 5, 100).attacks(List.of(plain)).build());
        Combatant wizard = new Combatant(caster(50, total, 1, SpellCatalog.SHIELD, SpellCatalog.BURNING_HANDS).build());
        assertThat(worthOfATurn(wizard)).isCloseTo(7.875, within(CLOSE));

        EventLog log = round(ogre, wizard);

        assertThat(castBy(log)).containsExactly("Shield");
        assertThat(worthOfATurn(wizard)).isCloseTo(6.6, within(CLOSE));
    }

    /** On its own turn a caster keeps no slot back for a Shield: it casts what it would cast without knowing one. */
    @Test
    void aCasterKeepsNoSlotBackForItsShield() {
        for (Spell[] known : new Spell[][] {{SpellCatalog.BURNING_HANDS}, {SpellCatalog.SHIELD, SpellCatalog.BURNING_HANDS}}) {
            Combatant wizard = new Combatant(caster(50, AC, 1, known).build());
            Combatant[] three = IntStream.range(0, 3).mapToObj(i -> new Combatant(creature("goblin" + i, Side.ENEMY, 6, 4 + i, 50).build())).toArray(Combatant[]::new);

            assertThat(castBy(round(wizard, three))).containsExactly("Burning Hands");
            assertThat(wizard.slotCount(1)).isZero();
        }
    }
}
