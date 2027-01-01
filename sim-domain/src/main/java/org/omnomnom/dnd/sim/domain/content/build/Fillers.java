package org.omnomnom.dnd.sim.domain.content.build;

import java.util.EnumMap;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * Reference-party filler builds: the fixed benchmark characters that fill the roles the hero is measured against. They
 * are frozen recipes (the standard array as each class would assign it, the SRD subclass, fixed gear), reproducible
 * and reviewable, so the hero's results are not skewed by evolving teammates.
 *
 * <p>A filler is a legal character of its class at its level, assembled by the same {@link ClassKit} an evolved build
 * is: it has the background and the Ability Score Improvements of its levels, its class's table values (Extra Attack
 * among them), the armor the rule gives its class, scores and level ({@link ClassKit#armorFor}), weapons its class is
 * proficient with, and for a caster its class's spell package at that level.
 *
 * <p>The full role set is buildable: Tank (Fighter/Champion with a longsword and shield), Sustained-DPS (Hunter Ranger
 * archer), Burst (Rogue/Thief), Healer (Cleric/Life), Controller (Wizard/Evoker) and Buffer (Bard/Lore, which heals
 * and controls and, from the level of Magical Discoveries, casts Bless and Haste).
 */
public final class Fillers {

    private Fillers() {}

    /** A filler: a frozen build that can be placed into a party slot as a fresh combatant. */
    public interface Filler {
        Role role();

        /** The slug of the filler's class (for example {@code fighter}). */
        String classSlug();

        Combatant make(String id, Side side, Cell position);
    }

    /**
     * Build the filler set available at this level. All database-dependent values are resolved now, so the returned
     * fillers hold no reference to the source and can be used (concurrently) after it is closed.
     */
    public static Map<Role, Filler> load(ContentSource source, int level) {
        return load(source, level, HeroHabits.STANDARD);
    }

    /**
     * The same with these habits instead of the standard ones: for tests and measurements, as nothing a person asks for
     * reaches it.
     */
    public static Map<Role, Filler> load(ContentSource source, int level, HeroHabits habits) {
        Carried swordAndBoard = new Carried(source.weapon(Gear.LONGSWORD), true, FightingStyle.DEFENSE);
        Carried archer = new Carried(source.weapon(Gear.LONGBOW), false, FightingStyle.ARCHERY);
        Carried duelist = new Carried(source.weapon(Gear.RAPIER), false, null);

        Map<Role, Filler> out = new EnumMap<>(Role.class);
        out.put(Role.TANK, martial(Role.TANK, ClassKit.load(source, "fighter", level, habits), "Fighter (Tank)",
                AbilityScores.of(15, 13, 14, 10, 12, 8), swordAndBoard));
        out.put(Role.SUSTAINED_DPS, martial(Role.SUSTAINED_DPS, ClassKit.load(source, "ranger", level, habits), "Ranger (Sustained DPS)",
                AbilityScores.of(10, 15, 14, 8, 13, 12), archer));
        out.put(Role.BURST, martial(Role.BURST, ClassKit.load(source, "rogue", level, habits), "Rogue (Burst)",
                AbilityScores.of(10, 15, 13, 12, 14, 8), duelist));
        out.put(Role.HEALER, caster(Role.HEALER, ClassKit.load(source, "cleric", level, habits), "Cleric (Healer)",
                AbilityScores.of(13, 10, 14, 8, 15, 12)));
        out.put(Role.CONTROLLER, caster(Role.CONTROLLER, ClassKit.load(source, "wizard", level, habits), "Wizard (Controller)",
                AbilityScores.of(8, 13, 14, 15, 12, 10)));
        out.put(Role.BUFFER, caster(Role.BUFFER, ClassKit.load(source, "bard", level, habits), "Bard (Buffer)",
                AbilityScores.of(8, 14, 13, 10, 12, 15)));
        return out;
    }

    /** What a martial filler carries besides its armor, which follows from its class, scores and level like any hero's. */
    private record Carried(WeaponInfo weapon, boolean shield, FightingStyle style) {}

    private static Filler martial(Role role, ClassKit kit, String name, AbilityScores base, Carried carried) {
        Loadout loadout = new Loadout(carried.weapon(), false, kit.armorFor(base), carried.shield(), carried.style());
        return filler(role, kit, (id, side, position) -> kit.martial(id, name, side, position, base, loadout));
    }

    private static Filler caster(Role role, ClassKit kit, String name, AbilityScores base) {
        return filler(role, kit, (id, side, position) -> kit.caster(id, name, side, position, base));
    }

    @FunctionalInterface
    private interface Maker {
        Combatant make(String id, Side side, Cell position);
    }

    private static Filler filler(Role role, ClassKit kit, Maker maker) {
        return new Filler() {
            @Override
            public Role role() {
                return role;
            }

            @Override
            public String classSlug() {
                return kit.classInfo().slug();
            }

            @Override
            public Combatant make(String id, Side side, Cell position) {
                return maker.make(id, side, position);
            }
        };
    }
}
