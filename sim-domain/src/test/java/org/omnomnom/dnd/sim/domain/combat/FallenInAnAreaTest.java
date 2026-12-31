package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/**
 * An area hurts the creatures that lie in it at 0 Hit Points: a failed death save, death when the damage equals their
 * Hit Point maximum, a Strength or Dexterity save failed without a roll (the seed's Unconscious: "You automatically
 * fail Strength and Dexterity saving throws") and any other save rolled. What they take is no part of the damage the
 * event reports, they are not among its targets, and nothing is aimed at them.
 *
 * <p>Every amount here is fixed, so a test can tell full damage from half by whether it kills: the fallen have 15 Hit
 * Points at most, the full damage is 20 and half of it 10.
 */
class FallenInAnAreaTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final int FULL = 20;
    private static final int FRAIL = 15;
    private static final int ALWAYS = 1000;
    private static final int NEVER = -1000;
    private static final String BLAST = "blast";
    private static final String BREATH = "Breath";
    private static final String DRAGON = "dragon";
    private static final String MAGE = "mage";
    private static final String DOWN = "down";
    private static final String UP = "up";

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    /** A burst of 20 ft radius at 120 ft for a fixed 20 Fire damage against a save of {@code ability}. */
    private static Spell blastAgainst(Ability ability, SpellKind.OnSuccess onSuccess) {
        return new Spell(BLAST, "Blast", 1, Spell.CastingTime.ACTION, 120, false,
                SpellKind.SaveDamage.of(ability, (slot, level) -> Dice.of(0, 1, FULL), DamageType.FIRE, onSuccess).over(new Area.Sphere(20, 120)));
    }

    private static Combatant mageAt(Cell at, Spell... spells) {
        SpellcastingSpec casting =
                new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(3, 2)), List.of(), List.of(spells), false);
        return new Combatant(Skirmish.spec(MAGE, Side.PARTY, 40, at).spellcasting(casting).build());
    }

    /** A creature of the other side with these Hit Points and this bonus to the saves of one ability. */
    private static Combatant creature(String id, Side side, int hp, Cell at, Ability ability, int saveBonus) {
        return new Combatant(Skirmish.spec(id, side, hp, at).saveBonuses(Map.of(ability, saveBonus)).build());
    }

    private static Combatant fallen(String id, Side side, Cell at, Ability ability, int saveBonus) {
        Combatant c = creature(id, side, FRAIL, at, ability, saveBonus);
        c.setHp(0);
        c.stabilize();
        return c;
    }

    /** A cone of 30 ft for a fixed 20 Fire damage against a save of {@code ability}, at will, an action. */
    private static SaveAction breathAgainst(Ability ability, boolean halfOnSuccess) {
        return new SaveAction(BREATH, SaveAction.Cost.ACTION, new Area.Cone(30), ability, 15, Dice.of(0, 1, FULL), DamageType.FIRE,
                List.of(), halfOnSuccess, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
    }

    private static Combatant dragonAt(Cell at, SaveAction... actions) {
        return new Combatant(Skirmish.spec(DRAGON, Side.ENEMY, 300, at).saveActions(List.of(actions)).build());
    }

    // ---- spells --------------------------------------------------------------------------------

    @Test
    void aBurstGivesACreatureAtZeroHitPointsAFailedDeathSave() {
        Spell blast = blastAgainst(Ability.CON, SpellKind.OnSuccess.HALF);
        Combatant mage = mageAt(at(2, 5), blast);
        Combatant up = creature(UP, Side.ENEMY, 100, at(12, 5), Ability.CON, NEVER);
        // It saves, and half the damage is less than its Hit Point maximum: one failed death save, and it lives.
        Combatant down = fallen(DOWN, Side.ENEMY, at(13, 5), Ability.CON, ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, mage, up, down);

        assertThat(skirmish.turnOf(mage, SPEED).castSpell(blast, up)).hasValue(FULL);

        assertThat(down.deathFailures()).isEqualTo(1);
        assertThat(down.stable()).isFalse();
        assertThat(down.dead()).isFalse();
        assertThat(skirmish.of(CombatEvent.DeathSave.class)).containsExactly(CombatEvent.DeathSave.failedByDamage(DOWN));
        // The cast reports the creature that stood, and nothing of the one that lay there.
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).containsExactly(new CombatEvent.SpellCast(MAGE, "Blast", 1, 1, FULL, FULL, 0));
        assertThat(up.hp()).isEqualTo(100 - FULL);
    }

    @Test
    void aCreatureAtZeroHitPointsFailsADexteritySaveWithoutRolling() {
        Spell blast = blastAgainst(Ability.DEX, SpellKind.OnSuccess.HALF);
        Combatant mage = mageAt(at(2, 5), blast);
        Combatant up = creature(UP, Side.ENEMY, 100, at(12, 5), Ability.DEX, NEVER);
        // A roll at +1000 would halve the damage and leave it alive. It takes all 20, its Hit Point maximum and more.
        Combatant down = fallen(DOWN, Side.ENEMY, at(13, 5), Ability.DEX, ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, mage, up, down);

        skirmish.turnOf(mage, SPEED).castSpell(blast, up);

        assertThat(down.dead()).isTrue();
        assertThat(skirmish.of(CombatEvent.Death.class)).containsExactly(new CombatEvent.Death(DOWN));
        assertThat(skirmish.of(CombatEvent.Down.class)).isEmpty();
    }

    @Test
    void aCreatureAtZeroHitPointsFailsAStrengthSaveWithoutRollingToo() {
        Spell blast = blastAgainst(Ability.STR, SpellKind.OnSuccess.NONE);
        Combatant mage = mageAt(at(2, 5), blast);
        Combatant up = creature(UP, Side.ENEMY, 100, at(12, 5), Ability.STR, NEVER);
        Combatant down = fallen(DOWN, Side.ENEMY, at(13, 5), Ability.STR, ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, mage, up, down);

        skirmish.turnOf(mage, SPEED).castSpell(blast, up);

        assertThat(down.dead()).isTrue();
    }

    @Test
    void aSaveOfAnotherAbilityIsRolledAndCanSpareTheFallen() {
        Spell blast = blastAgainst(Ability.WIS, SpellKind.OnSuccess.NONE);
        Combatant mage = mageAt(at(2, 5), blast);
        Combatant up = creature(UP, Side.ENEMY, 100, at(12, 5), Ability.WIS, NEVER);
        Combatant down = fallen(DOWN, Side.ENEMY, at(13, 5), Ability.WIS, ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, mage, up, down);

        skirmish.turnOf(mage, SPEED).castSpell(blast, up);

        assertThat(down.deathFailures()).isZero();
        assertThat(down.stable()).isTrue();
    }

    @Test
    void aCreatureTheBurstDropsIsNotHitASecondTimeAsOneOfTheFallen() {
        Spell blast = blastAgainst(Ability.DEX, SpellKind.OnSuccess.HALF);
        Combatant mage = mageAt(at(2, 5), blast);
        Combatant weak = creature("weak", Side.ENEMY, FRAIL, at(12, 5), Ability.DEX, NEVER);
        Combatant other = creature(UP, Side.ENEMY, 100, at(13, 5), Ability.DEX, NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, mage, weak, other);

        skirmish.turnOf(mage, SPEED).castSpell(blast, other);

        assertThat(weak.isDying()).isTrue();
        assertThat(weak.deathFailures()).isZero();
        assertThat(skirmish.of(CombatEvent.Down.class)).containsExactly(new CombatEvent.Down("weak"));
    }

    @Test
    void aBurstDoesNothingToTheFallenOutsideItAndCatchesThoseOfItsOwnSide() {
        Spell blast = blastAgainst(Ability.DEX, SpellKind.OnSuccess.HALF);
        Combatant mage = mageAt(at(2, 5), blast);
        Combatant up = creature(UP, Side.ENEMY, 100, at(12, 5), Ability.DEX, NEVER);
        Combatant outside = fallen("outside", Side.ENEMY, at(17, 5), Ability.DEX, NEVER); // 25 ft from the centre
        Combatant friend = creature("friend", Side.PARTY, 100, at(13, 5), Ability.DEX, NEVER);
        friend.setHp(0);
        friend.stabilize();
        Skirmish skirmish = Skirmish.on(OPEN, mage, up, outside, friend);

        skirmish.turnOf(mage, SPEED).castSpell(blast, up);

        assertThat(outside.dead()).isFalse();
        assertThat(outside.deathFailures()).isZero();
        assertThat(outside.stable()).isTrue();
        assertThat(friend.dead()).isFalse();
        assertThat(friend.deathFailures()).isEqualTo(1);
        assertThat(friend.stable()).isFalse();
        assertThat(skirmish.of(CombatEvent.CaughtFriends.class)).as("it has no Hit Points to lose")
                .containsExactly(new CombatEvent.CaughtFriends(mage.id(), "Blast", 1, 0, 0));
    }

    @Test
    void aFallenCreatureOnTheRimOfTheBurstIsHurt() {
        // 20 ft from the centre of a burst of 20 ft: inside it, as a creature that stood there would be.
        Spell blast = blastAgainst(Ability.DEX, SpellKind.OnSuccess.HALF);
        Combatant mage = mageAt(at(2, 5), blast);
        Combatant up = creature(UP, Side.ENEMY, 100, at(12, 5), Ability.DEX, NEVER);
        Combatant onTheRim = fallen(DOWN, Side.ENEMY, at(16, 5), Ability.DEX, NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, mage, up, onTheRim);

        skirmish.turnOf(mage, SPEED).castSpell(blast, up);

        assertThat(onTheRim.dead()).isTrue();
    }

    @Test
    void aSpellWithoutAnAreaAndAControlSpellLeaveTheFallenAlone() {
        Spell bolt = new Spell("jolt", "Jolt", 1, Spell.CastingTime.ACTION, 120, false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, FULL), DamageType.FIRE, SpellKind.OnSuccess.HALF));
        Combatant mage = mageAt(at(2, 5), bolt, SpellCatalog.HYPNOTIC_PATTERN);
        Combatant up = creature(UP, Side.ENEMY, 100, at(12, 5), Ability.WIS, NEVER);
        Combatant down = fallen(DOWN, Side.ENEMY, at(13, 5), Ability.WIS, NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, mage, up, down);

        skirmish.turnOf(mage, SPEED).castSpell(bolt, up);
        skirmish.turnOf(mage, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, up, 3, false);

        assertThat(up.hasCondition(Condition.INCAPACITATED)).isTrue();
        assertThat(down.controlSources()).isEmpty();
        assertThat(down.deathFailures()).isZero();
        assertThat(down.stable()).isTrue();
    }

    // ---- save actions --------------------------------------------------------------------------

    @Test
    void aBreathKillsAFallenCreatureWhoseHitPointMaximumItEquals() {
        SaveAction breath = breathAgainst(Ability.DEX, true);
        Combatant dragon = dragonAt(at(5, 5), breath);
        Combatant up = creature(UP, Side.PARTY, 100, at(7, 5), Ability.DEX, NEVER);
        // At +1000 a rolled save would halve the damage. It is not rolled.
        Combatant down = fallen(DOWN, Side.PARTY, at(8, 5), Ability.DEX, ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, dragon, up, down);
        TurnApi turn = skirmish.turnOf(dragon, SPEED);

        assertThat(turn.saveActionVictims(breath, at(7, 5))).containsExactly(up);
        assertThat(turn.useSaveAction(breath, at(7, 5))).hasValue(FULL);

        assertThat(down.dead()).isTrue();
        // One creature had to save and 20 damage was dealt: the fallen one is in neither figure.
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(new CombatEvent.AbilityUse(DRAGON, BREATH, "action", 1, FULL, FULL));
        assertThat(skirmish.of(CombatEvent.Death.class)).containsExactly(new CombatEvent.Death(DOWN));
    }

    @Test
    void aBreathAgainstAnotherSaveIsRolledByTheFallen() {
        SaveAction breath = breathAgainst(Ability.CON, true);
        Combatant dragon = dragonAt(at(5, 5), breath);
        Combatant up = creature(UP, Side.PARTY, 100, at(7, 5), Ability.CON, NEVER);
        Combatant saves = fallen("saves", Side.PARTY, at(8, 5), Ability.CON, ALWAYS);
        Combatant fails = fallen("fails", Side.PARTY, at(8, 6), Ability.CON, NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, dragon, up, saves, fails);

        skirmish.turnOf(dragon, SPEED).useSaveAction(breath, at(7, 5));

        // Half of 20 is a failed death save; all of it is the Hit Point maximum and more.
        assertThat(saves.dead()).isFalse();
        assertThat(saves.deathFailures()).isEqualTo(1);
        assertThat(fails.dead()).isTrue();
    }

    @Test
    void aFallenCreatureThatBecameImmuneToTheActionIsNotHurtByIt() {
        // It saved while it stood, which made it immune to this action for the rest of the fight. Lying in the same
        // cone at 0 Hit Points later it takes nothing: had it been caught, it would have rolled the save, made it,
        // and half the damage would have been a failed death save.
        SaveAction roar = new SaveAction(BREATH, SaveAction.Cost.ACTION, new Area.Cone(30), Ability.CON, 15, Dice.of(0, 1, FULL),
                DamageType.FIRE, List.of(), true, true, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant dragon = dragonAt(at(5, 5), roar);
        Combatant up = creature(UP, Side.PARTY, 100, at(7, 5), Ability.CON, NEVER);
        Combatant saver = creature("saver", Side.PARTY, 100, at(8, 5), Ability.CON, ALWAYS);
        Skirmish skirmish = Skirmish.on(OPEN, dragon, up, saver);
        skirmish.turnOf(dragon, SPEED).useSaveAction(roar, at(7, 5));
        assertThat(saver.hp()).isEqualTo(100 - FULL / 2);
        saver.setHp(0);
        saver.stabilize();

        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(roar, at(7, 5))).hasValue(FULL);

        assertThat(saver.stable()).isTrue();
        assertThat(saver.deathFailures()).isZero();
        assertThat(skirmish.of(CombatEvent.DeathSave.class)).isEmpty();
    }

    @Test
    void aCreatureTheBreathDropsIsNotHitASecondTime() {
        SaveAction breath = breathAgainst(Ability.DEX, true);
        Combatant dragon = dragonAt(at(5, 5), breath);
        Combatant weak = creature("weak", Side.PARTY, FRAIL, at(7, 5), Ability.DEX, NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, dragon, weak);

        skirmish.turnOf(dragon, SPEED).useSaveAction(breath, at(7, 5));

        assertThat(weak.isDying()).isTrue();
        assertThat(weak.deathFailures()).isZero();
    }

    @Test
    void aBreathIsNeverUsedOnTheFallenAlone() {
        SaveAction breath = breathAgainst(Ability.DEX, true);
        Combatant dragon = dragonAt(at(5, 5), breath);
        Combatant down = fallen(DOWN, Side.PARTY, at(7, 5), Ability.DEX, NEVER);
        Combatant away = creature(UP, Side.PARTY, 100, at(5, 11), Ability.DEX, NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, dragon, down, away);
        TurnApi turn = skirmish.turnOf(dragon, SPEED);

        assertThat(turn.saveActionVictims(breath, at(7, 5))).isEmpty();
        assertThat(turn.useSaveAction(breath, at(7, 5))).isEmpty();

        assertThat(down.stable()).isTrue();
        assertThat(turn.resources().action()).isTrue();
        assertThat(skirmish.events()).isEmpty();
    }

    @Test
    void anActionWithOneTargetLeavesTheFallenBesideItAlone() {
        SaveAction gaze = new SaveAction(BREATH, SaveAction.Cost.ACTION, new Area.Single(60), Ability.DEX, 15, Dice.of(0, 1, FULL),
                DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant dragon = dragonAt(at(5, 5), gaze);
        Combatant up = creature(UP, Side.PARTY, 100, at(7, 5), Ability.DEX, NEVER);
        Combatant down = fallen(DOWN, Side.PARTY, at(8, 5), Ability.DEX, NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, dragon, up, down);

        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(gaze, at(7, 5))).hasValue(FULL);

        assertThat(down.stable()).isTrue();
        assertThat(down.deathFailures()).isZero();
    }
}
