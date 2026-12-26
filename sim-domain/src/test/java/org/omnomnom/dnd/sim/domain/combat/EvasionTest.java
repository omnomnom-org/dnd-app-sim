package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.EvasionFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** Evasion: no damage on a successful Dexterity save for half of it, and half on a failure. */
class EvasionTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final int HP = 200;
    private static final int ALWAYS = 60;
    private static final int NEVER = -60;
    private static final Dice FIRE = Dice.of(0, 1, 28);

    private static Combatant rogue(Ability save, int bonus) {
        return new Combatant(Skirmish.spec("rogue", Side.PARTY, HP, at(6, 5)).saveBonuses(Map.of(save, bonus))
                .features(List.of(EvasionFeature::new)).build());
    }

    private static SaveAction breath(Ability save, boolean halfOnSuccess) {
        return new SaveAction("Breath", SaveAction.Cost.ACTION, new Area.Cone(30), save, 15, FIRE, DamageType.FIRE, List.of(), halfOnSuccess,
                false, new SaveAction.Usage.AtWill(), List.of(), null, null);
    }

    /** What the rogue takes of the breath of a dragon beside it. */
    private static int takes(Combatant rogue, SaveAction breath) {
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(5, 5)).saveActions(List.of(breath)).build());
        Skirmish skirmish = Skirmish.on(OPEN, rogue, dragon);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(breath, rogue.position())).hasValue(HP - rogue.hp());
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::damage).containsExactly(HP - rogue.hp());
        return HP - rogue.hp();
    }

    /** A save of another ability for half of the damage is a save like anybody's, and so is one that avoids it all or nothing. */
    @ParameterizedTest
    @CsvSource({"DEX, true, true, 0", "DEX, true, false, 14", "CON, true, true, 14", "CON, true, false, 28", "DEX, false, true, 0",
            "DEX, false, false, 28"})
    void itIsForDexteritySavesThatHalve(Ability save, boolean halfOnSuccess, boolean succeeds, int taken) {
        assertThat(takes(rogue(save, succeeds ? ALWAYS : NEVER), breath(save, halfOnSuccess))).isEqualTo(taken);
    }

    /** "You can't use this feature if you have the Incapacitated condition": such a rogue takes what anybody takes. */
    @ParameterizedTest
    @CsvSource({"INCAPACITATED, true, 14", "INCAPACITATED, false, 28", "PARALYZED, true, 28"})
    void anIncapacitatedRogueEvadesNothing(Condition condition, boolean succeeds, int taken) {
        Combatant rogue = rogue(Ability.DEX, succeeds ? ALWAYS : NEVER);
        rogue.addCondition(condition);
        assertThat(takes(rogue, breath(Ability.DEX, true))).isEqualTo(taken);
    }

    @Test
    void itsDefensesHalveWhatIsLeft() {
        Combatant rogue = new Combatant(rogue(Ability.DEX, NEVER).spec().toBuilder()
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.RESISTANT)).build());
        assertThat(takes(rogue, breath(Ability.DEX, true))).isEqualTo(7);
    }

    /** The same of a spell for half, and of one that a success avoids. */
    @ParameterizedTest
    @CsvSource({"HALF, true, 0", "HALF, false, 14", "NONE, true, 0", "NONE, false, 28"})
    void itEvadesASpell(SpellKind.OnSuccess onSuccess, boolean succeeds, int taken) {
        Spell fire = new Spell("fire", "Fire", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> FIRE, DamageType.FIRE, onSuccess).over(new Area.Sphere(20, 60)));
        Combatant mage = new Combatant(Skirmish.spec("mage", Side.ENEMY, 100, at(2, 5)).abilities(AbilityScores.allTens())
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(fire), List.of(), false)).build());
        Combatant rogue = rogue(Ability.DEX, succeeds ? ALWAYS : NEVER);
        assertThat(Skirmish.on(OPEN, rogue, mage).turnOf(mage, SPEED).castSpell(fire, rogue)).hasValue(taken);
        assertThat(rogue.hp()).isEqualTo(HP - taken);
    }

    /**
     * What comes at a creature is settled as it saves, before anybody is hurt: the cleric that the same breath takes its concentration
     * from leaves the rogue it had hasted Incapacitated, too late to matter.
     */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void whatTheSameBreathDoesToOthersComesTooLate(boolean concentrating) {
        Combatant cleric = new Combatant(Skirmish.spec("cleric", Side.PARTY, 28, at(7, 5)).saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        Combatant rogue = rogue(Ability.DEX, ALWAYS);
        if (concentrating) {
            cleric.setConcentratingOn("haste");
            rogue.applyBuff(new BuffSpec("haste", "cleric", 10, null, null, 2, true, "cleric", true));
        }
        SaveAction breath = breath(Ability.DEX, true);
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(5, 5)).saveActions(List.of(breath)).build());
        Skirmish.on(OPEN, cleric, rogue, dragon).turnOf(dragon, SPEED).useSaveAction(breath, rogue.position());
        assertThat(cleric.isDying()).isTrue();
        assertThat(rogue.hasCondition(Condition.INCAPACITATED)).isEqualTo(concentrating);
        assertThat(rogue.hp()).isEqualTo(HP);
    }
}
