package org.omnomnom.dnd.sim.domain.opt.genome;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;

/**
 * The builds a hero somebody put together gets what that person left out from: the standard build of each class, and one
 * build for each role the simulator plays with the class. A role is offered where something the engine plays makes it
 * (a shield a tank, healing spells a healer, Bless or Haste a buffer). No build names armor: the hero wears what
 * {@code ClassKit.armorFor} gives it. A caster's gear and the monk's are not looked at.
 *
 * <p>The standard builds are those the scenario libraries are measured with; changing one changes what every left-out
 * field of a request gives.
 */
public final class HeroKits {

    private static final List<Integer> FIGHTER_SCORES = List.of(0, 2, 1, 5, 3, 4);
    private static final List<Integer> PALADIN_STANDARD_SCORES = List.of(0, 4, 2, 5, 3, 1);
    private static final List<Integer> PALADIN_SCORES = List.of(0, 4, 1, 5, 3, 2);
    private static final List<Integer> RANGER_SCORES = List.of(3, 0, 1, 4, 2, 5);
    private static final List<Integer> ROGUE_SCORES = List.of(5, 0, 1, 3, 2, 4);
    private static final List<Integer> MONK_SCORES = List.of(3, 0, 2, 4, 1, 5);
    private static final List<Integer> CLERIC_SCORES = List.of(2, 3, 1, 5, 0, 4);
    private static final List<Integer> DRUID_SCORES = List.of(5, 2, 1, 3, 0, 4);
    private static final List<Integer> BARD_SCORES = List.of(5, 1, 2, 4, 3, 0);
    private static final List<Integer> WIZARD_SCORES = List.of(5, 2, 1, 0, 3, 4);
    private static final List<Integer> CHARISMA_SCORES = List.of(5, 2, 1, 4, 3, 0);

    private static final Map<BuildClass, Genome> STANDARD = standardBuilds();
    private static final Map<BuildClass, Map<Role, Genome>> ROLES = roleBuilds();

    private HeroKits() {}

    /** The build of a class for a hero that names no role. */
    public static Genome standard(BuildClass c) {
        return STANDARD.get(c);
    }

    /** The build of a class for a role; empty where the class does not offer the role. */
    public static Optional<Genome> forRole(BuildClass c, Role role) {
        return Optional.ofNullable(ROLES.get(c).get(role));
    }

    /** The roles a class offers, in the order of {@link Role}. */
    public static List<Role> roles(BuildClass c) {
        return List.copyOf(ROLES.get(c).keySet());
    }

    private static Map<BuildClass, Genome> standardBuilds() {
        Map<BuildClass, Genome> out = new EnumMap<>(BuildClass.class);
        put(out, twoHanded(BuildClass.FIGHTER, FIGHTER_SCORES, Gear.GREATSWORD, FightingStyle.GREAT_WEAPON));
        put(out, twoHanded(BuildClass.BARBARIAN, FIGHTER_SCORES, Gear.GREATAXE, null));
        put(out, finesse(BuildClass.ROGUE, ROGUE_SCORES, Gear.RAPIER));
        put(out, twoHanded(BuildClass.RANGER, RANGER_SCORES, Gear.LONGBOW, FightingStyle.ARCHERY));
        put(out, shielded(BuildClass.PALADIN, PALADIN_STANDARD_SCORES, Gear.LONGSWORD, FightingStyle.DEFENSE));
        put(out, finesse(BuildClass.MONK, MONK_SCORES, Gear.SHORTSWORD));
        put(out, finesse(BuildClass.WIZARD, WIZARD_SCORES, Gear.SHORTSWORD));
        put(out, finesse(BuildClass.CLERIC, CLERIC_SCORES, Gear.SHORTSWORD));
        put(out, finesse(BuildClass.BARD, BARD_SCORES, Gear.SHORTSWORD));
        put(out, finesse(BuildClass.SORCERER, CHARISMA_SCORES, Gear.SHORTSWORD));
        put(out, finesse(BuildClass.WARLOCK, CHARISMA_SCORES, Gear.SHORTSWORD));
        put(out, finesse(BuildClass.DRUID, DRUID_SCORES, Gear.SHORTSWORD));
        return out;
    }

    private static Map<BuildClass, Map<Role, Genome>> roleBuilds() {
        Map<BuildClass, Map<Role, Genome>> out = new EnumMap<>(BuildClass.class);
        row(out, Role.TANK, shielded(BuildClass.FIGHTER, FIGHTER_SCORES, Gear.LONGSWORD, FightingStyle.DEFENSE));
        row(out, Role.SUSTAINED_DPS, STANDARD.get(BuildClass.FIGHTER));
        row(out, Role.TANK, shielded(BuildClass.BARBARIAN, FIGHTER_SCORES, Gear.LONGSWORD, null));
        row(out, Role.SUSTAINED_DPS, STANDARD.get(BuildClass.BARBARIAN));
        row(out, Role.TANK, shielded(BuildClass.PALADIN, PALADIN_SCORES, Gear.LONGSWORD, FightingStyle.DEFENSE));
        row(out, Role.BURST, twoHanded(BuildClass.PALADIN, PALADIN_SCORES, Gear.GREATSWORD, FightingStyle.DEFENSE));
        row(out, Role.BUFFER, shielded(BuildClass.PALADIN, PALADIN_SCORES, Gear.LONGSWORD, FightingStyle.DEFENSE));
        row(out, Role.SUSTAINED_DPS, STANDARD.get(BuildClass.RANGER));
        row(out, Role.TANK, shielded(BuildClass.RANGER, RANGER_SCORES, Gear.RAPIER, FightingStyle.DEFENSE));
        row(out, Role.BURST, STANDARD.get(BuildClass.ROGUE));
        row(out, Role.SUSTAINED_DPS, twoHanded(BuildClass.ROGUE, ROGUE_SCORES, Gear.SHORTBOW, null));
        same(out, BuildClass.MONK, Role.BURST, Role.CONTROLLER);
        same(out, BuildClass.CLERIC, Role.HEALER);
        same(out, BuildClass.DRUID, Role.HEALER);
        same(out, BuildClass.BARD, Role.BUFFER, Role.HEALER, Role.CONTROLLER);
        same(out, BuildClass.WIZARD, Role.CONTROLLER, Role.BURST);
        // Dexterity before Constitution: a sorcerer's Armor Class is 10 + Dexterity + Charisma.
        row(out, Role.BURST, finesse(BuildClass.SORCERER, BARD_SCORES, Gear.SHORTSWORD));
        row(out, Role.CONTROLLER, finesse(BuildClass.SORCERER, BARD_SCORES, Gear.SHORTSWORD));
        same(out, BuildClass.WARLOCK, Role.SUSTAINED_DPS, Role.CONTROLLER);
        return out;
    }

    private static Genome shielded(BuildClass c, List<Integer> scores, String weapon, FightingStyle style) {
        return new Genome(c, scores, weapon, null, true, false, style);
    }

    private static Genome twoHanded(BuildClass c, List<Integer> scores, String weapon, FightingStyle style) {
        return new Genome(c, scores, weapon, null, false, true, style);
    }

    private static Genome finesse(BuildClass c, List<Integer> scores, String weapon) {
        return new Genome(c, scores, weapon, null, false, false, null);
    }

    private static void put(Map<BuildClass, Genome> builds, Genome build) {
        builds.put(build.classSlug(), build);
    }

    private static void row(Map<BuildClass, Map<Role, Genome>> rows, Role role, Genome build) {
        rows.computeIfAbsent(build.classSlug(), c -> new EnumMap<>(Role.class)).put(role, build);
    }

    /** Roles a class plays with its standard build. */
    private static void same(Map<BuildClass, Map<Role, Genome>> rows, BuildClass c, Role... roles) {
        for (Role role : roles) {
            row(rows, role, STANDARD.get(c));
        }
    }
}
