package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Where a monster goes with the movement it has left once it has breathed from where it stood, and who has no business going there: a
 * creature that fights from afar.
 */
class WalkAfterABreathTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#even} hits it half the time. */
    private static final int AC = 15;
    private static final int STURDY = 1000;
    private static final Grid FIELD = Grid.open(40, 20);
    private static final String MOVER = "mover";
    private static final AttackProfile SWORD = melee(10);
    private static final AttackProfile DAGGER = SureBlow.even(AC, "Dagger", AttackKind.MELEE, 4, DamageType.PIERCING).reachFt(5).build();
    private static final AttackProfile BOW = SureBlow.even(AC, "Bow", AttackKind.RANGED, 10, DamageType.PIERCING).rangeFt(150).build();
    private static final AttackProfile JAVELIN = SureBlow.even(AC, "Javelin", AttackKind.RANGED, 9, DamageType.PIERCING).rangeFt(30).build();

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    private static AttackProfile melee(int damage) {
        return SureBlow.even(AC, "Sword", AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, AttackProfile... attacks) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, STURDY).position(at).attacks(List.of(attacks));
    }

    private static Combatant mover(Cell at, AttackProfile... attacks) {
        return new Combatant(spec(MOVER, Side.PARTY, at, attacks).build());
    }

    private static Combatant monster(AttackProfile weapon, int breathFt) {
        return new Combatant(spec(MOVER, Side.ENEMY, at(10, 10), weapon).saveActions(List.of(breath(breathFt))).build());
    }

    private static Combatant hero(int x) {
        return new Combatant(spec("hero", Side.PARTY, at(x, 10), SWORD).build());
    }

    private static SaveAction breath(int feet) {
        return new SaveAction("Breath", SaveAction.Cost.ACTION, new Area.Cone(feet), Ability.DEX, 15, Dice.of(0, 1, 100), DamageType.FIRE,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
    }

    /** One round in which {@code actor} is played by the policy and everybody else stands still. */
    private static EventLog turn(Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, all, new LabeledRandom(7))
                .policyFor(c -> c == actor ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    @Test
    void oneThatFightsHandToHandWalksOnTowardsWhomItWants() {
        Combatant dragon = monster(SWORD, 30);
        Combatant hero = hero(15);
        EventLog log = turn(dragon, hero);
        assertThat(log.events().stream().filter(e -> e instanceof CombatEvent.AbilityUse || e instanceof CombatEvent.Move).map(Object::getClass))
                .containsExactly(CombatEvent.AbilityUse.class, CombatEvent.Move.class);
        assertThat(GridMath.distanceFt(dragon.position(), hero.position())).isEqualTo(5);
    }

    @Test
    void oneThatFightsFromAfarDoesNotWalkUpUntilItsWeaponCarries() {
        EventLog log = turn(monster(JAVELIN, 60), hero(20));
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(1);
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    /** A spell of its stat block is no other matter: the one with the sword walks up, the one with the javelin stays. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void afterASpellOnlyOneThatFightsHandToHandWalksOn(boolean handToHand) {
        SaveAction spell = breath(60).cast(SpellMark.at(3));
        Combatant caster = new Combatant(spec(MOVER, Side.ENEMY, at(10, 10), handToHand ? SWORD : JAVELIN).saveActions(List.of(spell)).build());
        EventLog log = turn(caster, hero(20));
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(log.of(CombatEvent.Move.class)).hasSize(handToHand ? 1 : 0);
    }

    // ---- who fights from afar -------------------------------------------------------------------------------------

    @Test
    void whoeverGoesNoNearerThanAMoveToAttackFightsFromAfar() {
        assertThat(TacticalPolicy.fightsFromAfar(mover(at(0, 0), BOW))).isTrue();
        assertThat(TacticalPolicy.fightsFromAfar(mover(at(0, 0), DAGGER, BOW))).as("a blade that is no match for the bow").isTrue();
        assertThat(TacticalPolicy.fightsFromAfar(mover(at(0, 0), SWORD, BOW))).as("it walks up with the sword, which comes first").isFalse();
        assertThat(TacticalPolicy.fightsFromAfar(mover(at(0, 0), SWORD, JAVELIN))).as("a javelin beside a better sword").isFalse();
        assertThat(TacticalPolicy.fightsFromAfar(mover(at(0, 0), SWORD))).isFalse();
        assertThat(TacticalPolicy.fightsFromAfar(mover(at(0, 0)))).as("nothing to fight with").isFalse();
    }

    @Test
    void aRangeOfLessThanAMoveIsNotAfar() {
        AttackProfile dart = SureBlow.even(AC, "Dart", AttackKind.RANGED, 10, DamageType.PIERCING).rangeFt(25).rangeLongFt(100).build();
        assertThat(TacticalPolicy.fightsFromAfar(mover(at(0, 0), dart))).isFalse();
        assertThat(TacticalPolicy.fightsFromAfar(mover(at(0, 0), JAVELIN))).as("30 ft are").isTrue();
    }

    /** Fire Bolt carries 120 ft and is worth 11 at level 5; a caster with a better blade than that has business hand to hand. */
    @ParameterizedTest
    @CsvSource({"4, true", "11, true", "12, false"})
    void aCasterDoesByItsBestDamageSpell(int bladeDamage, boolean fromAfar) {
        assertThat(TacticalPolicy.fightsFromAfar(caster(at(0, 0), SpellCatalog.FIRE_BOLT, melee(bladeDamage)))).isEqualTo(fromAfar);
    }

    /** Neither Burning Hands, which carry 15 ft, nor a touch keep a caster at a distance. */
    @Test
    void aSpellWithAShortRangeIsNotCastFromAfar() {
        Spell touch = new Spell("touch", "Touch", 0, Spell.CastingTime.ACTION, 5, false, SpellCatalog.FIRE_BOLT.kind());
        assertThat(TacticalPolicy.fightsFromAfar(caster(at(0, 0), touch))).isFalse();
        assertThat(TacticalPolicy.fightsFromAfar(new Combatant(casterSpec(at(0, 0), List.of(), List.of(SpellCatalog.BURNING_HANDS)).build()))).isFalse();
        assertThat(TacticalPolicy.fightsFromAfar(new Combatant(casterSpec(at(0, 0), List.of(), List.of(SpellCatalog.GUIDING_BOLT)).build()))).isTrue();
    }

    private static Combatant caster(Cell at, Spell cantrip, AttackProfile... attacks) {
        return new Combatant(casterSpec(at, List.of(cantrip), List.of(), attacks).build());
    }

    private static CombatantSpec.Builder casterSpec(Cell at, List<Spell> cantrips, List<Spell> spells, AttackProfile... attacks) {
        return spec(MOVER, Side.PARTY, at, attacks).spellcasting(new SpellcastingSpec(
                Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 2)), cantrips, spells, false));
    }
}
