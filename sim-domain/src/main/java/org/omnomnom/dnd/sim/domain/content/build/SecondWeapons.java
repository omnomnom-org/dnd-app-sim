package org.omnomnom.dnd.sim.domain.content.build;

import java.util.Map;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;

/**
 * The second weapons of a class, resolved from the content source: what goes with a melee main weapon and what with a
 * ranged one. They are no choice of a build. Each is on the line of starting equipment that the seed gives the class, and
 * the line is quoted beside it. A caster has its package's weapon and no second one, and nor has a barbarian or a paladin
 * that names a bow: all their lines have for the hand is the greataxe or the longsword that such a build did not take.
 *
 * @param besideMelee what a hero with a melee main weapon carries; null for nothing
 * @param besideRanged what a hero with a ranged main weapon carries; null for nothing
 */
record SecondWeapons(WeaponInfo besideMelee, WeaponInfo besideRanged) {

    private static final SecondWeapons NONE = new SecondWeapons(null, null);

    /** The names of a class's second weapons. */
    private record Row(String besideMelee, String besideRanged) {}

    private static final Map<String, Row> BY_CLASS = Map.of(
            // "Greataxe, 4 Handaxes, Explorer's Pack, and 15 GP"
            "barbarian", new Row(Gear.HANDAXE, null),
            // "Chain Mail, Greatsword, Flail, 8 Javelins" or "Studded Leather Armor, Scimitar, Shortsword, Longbow, 20 Arrows"
            "fighter", new Row(Gear.JAVELIN, Gear.SHORTSWORD),
            // "Spear, 5 Daggers"; its main weapon is its Unarmed Strike, so it never has a ranged one
            "monk", new Row(Gear.DAGGER, null),
            // "Chain Mail, Shield, Longsword, 6 Javelins"
            "paladin", new Row(Gear.JAVELIN, null),
            // "Studded Leather Armor, Scimitar, Shortsword, Longbow, 20 Arrows"
            "ranger", new Row(Gear.LONGBOW, Gear.SHORTSWORD),
            // "Leather Armor, 2 Daggers, Shortsword, Shortbow, 20 Arrows"
            "rogue", new Row(Gear.SHORTBOW, Gear.SHORTSWORD));

    static SecondWeapons load(ContentSource source, String classSlug) {
        Row row = BY_CLASS.get(classSlug);
        return row == null ? NONE : new SecondWeapons(weapon(source, row.besideMelee()), weapon(source, row.besideRanged()));
    }

    private static WeaponInfo weapon(ContentSource source, String name) {
        return name == null ? null : source.weapon(name);
    }

    /** Whether some main weapon goes with a second one that is not thrown away. */
    boolean kept() {
        return besideRanged != null || besideMelee != null && besideMelee.range() != AttackKind.MELEE;
    }

    /**
     * The second weapon of a hero with this main weapon; null for none. A hero that holds a shield carries no weapon that
     * takes two hands, since to take the shield off is an action of its own: a ranger with a shield has no bow.
     */
    SecondWeapon beside(WeaponInfo main, boolean shield) {
        boolean handToHand = main.range() == AttackKind.MELEE;
        WeaponInfo second = handToHand ? besideMelee : besideRanged;
        if (second == null || shield && second.has(WeaponProperty.TWO_HANDED)) {
            return null;
        }
        return new SecondWeapon(second, handToHand && second.range() == AttackKind.MELEE);
    }
}
