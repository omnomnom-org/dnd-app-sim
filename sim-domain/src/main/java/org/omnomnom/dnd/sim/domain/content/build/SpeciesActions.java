package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesRules;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.CoreRules;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/** What a species lets a hero do on their own turn besides casting: the Breath Weapon and the teleports. */
final class SpeciesActions {

    private static final int MISTY_STEP_LEVEL = 5;
    private static final int MISTY_STEP_SPELL_LEVEL = 2;
    /** How far Misty Step and Cloud's Jaunt go. */
    private static final int STEP_FT = 30;
    private static final int BREATH_CONE_FT = 15;
    private static final int BREATH_LINE_FT = 30;
    private static final int BREATH_LINE_WIDTH_FT = 5;

    private SpeciesActions() {}

    /** The teleports that a species gives for a Bonus Action: Cloud's Jaunt, and a high elf's Misty Step. */
    static void steps(SpeciesChoice choice, CombatantSpec hero, List<SpecialMove> moves, List<ResourceSpec> pools) {
        if (choice.species() == Species.GOLIATH && choice.picked() == SpeciesOption.CLOUDS_JAUNT) {
            moves.add(new SpecialMove.Teleport("Cloud's Jaunt", SaveAction.Cost.BONUS_ACTION, STEP_FT,
                    new SaveAction.Usage.Pool(ResourceIds.GIANT_ANCESTRY), 0, true));
            pools.add(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, CoreRules.proficiencyBonus(hero.level())));
        }
        if (choice.species() == Species.ELF && choice.picked() == SpeciesOption.HIGH_ELF && hero.level() >= MISTY_STEP_LEVEL) {
            moves.add(new SpecialMove.Teleport("Misty Step", SaveAction.Cost.BONUS_ACTION, STEP_FT,
                    new SaveAction.Usage.Pool(ResourceIds.MISTY_STEP), MISTY_STEP_SPELL_LEVEL, true));
            pools.add(ResourceSpec.longRest(ResourceIds.MISTY_STEP, 1));
        }
    }

    /**
     * A dragonborn's Breath Weapon, as a Cone and as a Line, which draw on one pool; nothing for anybody else. The seed: "When
     * you take the Attack action on your turn, you can replace one of your attacks with an exhalation of magical energy".
     */
    static List<SaveAction> breaths(CombatantSpec hero, SpeciesChoice choice) {
        if (choice.species() != Species.DRAGONBORN) {
            return List.of();
        }
        DamageType type = choice.picked().damage().orElseThrow();
        return List.of(
                breath("Breath Weapon, cone", new Area.Cone(BREATH_CONE_FT), hero, type),
                breath("Breath Weapon, line", new Area.Line(BREATH_LINE_FT, BREATH_LINE_WIDTH_FT), hero, type));
    }

    private static SaveAction breath(String name, Area area, CombatantSpec hero, DamageType type) {
        int dc = 8 + hero.abilities().modifier(Ability.CON) + CoreRules.proficiencyBonus(hero.level());
        return new SaveAction(name, SaveAction.Cost.ACTION, area, Ability.DEX, dc, Dice.of(SpeciesRules.breathDice(hero.level()), 10),
                type, List.of(), true, false, new SaveAction.Usage.Pool(ResourceIds.BREATH_WEAPON), List.of(), null, null);
    }
}
