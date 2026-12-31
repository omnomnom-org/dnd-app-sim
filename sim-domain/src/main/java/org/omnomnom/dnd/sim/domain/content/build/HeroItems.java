package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.List;
import org.omnomnom.dnd.sim.domain.combat.WornBonuses;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * What a hero's items add up to, computed once from those named ({@link ItemChoices}) and read by the compilers.
 *
 * @param raises the manuals and tomes
 * @param sets the items that set a score
 */
public record HeroItems(
        Weapons weapons, Protection protection, WornBonuses worn, List<ItemEffect.RaiseScore> raises,
        List<ItemEffect.SetScore> sets) {

    /**
     * What is added to a hero's attacks with weapons.
     *
     * @param main the magic bonus of the main weapon, to hit and to damage
     * @param second that of the second
     * @param bowDamage added to the damage of a Longbow or a Shortbow, with which the hero is then proficient
     */
    public record Weapons(int main, int second, int bowDamage) {}

    /**
     * What is added to a hero's defences.
     *
     * @param armorClass added to Armor Class whatever the hero wears
     * @param unarmoredClass added without armor and without a shield
     * @param shieldBonus added to the Armor Class a shield gives
     * @param shield an item puts a shield on the arm
     * @param ownArmor the armors the item that is the hero's armor may be made as; empty if no item is
     * @param anyStrength the armor worn asks for no Strength
     */
    public record Protection(
            int armorClass, int unarmoredClass, int shieldBonus, boolean shield, List<String> ownArmor, boolean anyStrength) {

        public Protection {
            ownArmor = List.copyOf(ownArmor);
        }

        /** What is added to the Armor Class of a hero that does or does not wear armor and carry a shield. */
        public int armorClass(boolean armored, boolean carriesShield) {
            return armorClass + (carriesShield ? shieldBonus : 0) + (armored || carriesShield ? 0 : unarmoredClass);
        }
    }

    public static final HeroItems NONE =
            new HeroItems(new Weapons(0, 0, 0), new Protection(0, 0, 0, false, List.of(), false), WornBonuses.NONE, List.of(),
                    List.of());

    public HeroItems {
        raises = List.copyOf(raises);
        sets = List.copyOf(sets);
    }

    static HeroItems of(ItemChoices choices) {
        if (choices.items().isEmpty()) {
            return NONE;
        }
        Sum sum = new Sum();
        choices.items().forEach(sum::add);
        return sum.total();
    }

    /** The scores with what the manuals and tomes add, none of them past what its book allows. */
    AbilityScores raised(AbilityScores scores) {
        AbilityScores out = scores;
        for (ItemEffect.RaiseScore raise : raises) {
            int now = out.get(raise.ability());
            out = with(out, raise.ability(), Math.clamp((long) now + raise.value(), now, Math.max(now, raise.most())));
        }
        return out;
    }

    /** The scores with those an item sets, where they were lower. */
    AbilityScores set(AbilityScores scores) {
        AbilityScores out = scores;
        for (ItemEffect.SetScore set : sets) {
            out = with(out, set.ability(), Math.max(out.get(set.ability()), set.value()));
        }
        return out;
    }

    /** The same without what is added to the attack roll of a spell. */
    HeroItems withoutSpellAttack() {
        return new HeroItems(weapons, protection, new WornBonuses(worn.saves(), worn.checks(), 0), raises, sets);
    }

    /** Whether the items give proficiency with the bows and damage with them. */
    boolean knowsBows() {
        return weapons.bowDamage() > 0;
    }

    /** What is added to the damage of this weapon beside its magic. */
    int damageWith(WeaponInfo weapon) {
        return isBow(weapon) ? weapons.bowDamage() : 0;
    }

    static boolean isBow(WeaponInfo weapon) {
        return Gear.LONGBOW.equals(weapon.name()) || Gear.SHORTBOW.equals(weapon.name());
    }

    private static AbilityScores with(AbilityScores scores, Ability ability, int value) {
        int[] all = new int[Ability.values().length];
        for (Ability one : Ability.values()) {
            all[one.ordinal()] = one == ability ? value : scores.get(one);
        }
        return AbilityScores.of(all[Ability.STR.ordinal()], all[Ability.DEX.ordinal()], all[Ability.CON.ordinal()],
                all[Ability.INT.ordinal()], all[Ability.WIS.ordinal()], all[Ability.CHA.ordinal()]);
    }

    /** The sums as they are gathered, item by item. */
    private static final class Sum {
        private final List<ItemEffect.RaiseScore> raises = new ArrayList<>();
        private final List<ItemEffect.SetScore> sets = new ArrayList<>();
        private final List<String> ownArmor = new ArrayList<>();
        private int main;
        private int second;
        private int bowDamage;
        private int armorClass;
        private int unarmoredClass;
        private int shieldBonus;
        private boolean shield;
        private boolean anyStrength;
        private int saves;
        private int checks;
        private int spellAttack;

        void add(ItemChoice choice) {
            choice.effects().forEach(effect -> add(effect, choice));
        }

        private void add(ItemEffect effect, ItemChoice choice) {
            switch (effect) {
                case ItemEffect.Weapon(int bonus) -> weapon(bonus, choice.onSecond());
                case ItemEffect.ArmorClass(int bonus, boolean unarmoredOnly) -> armorClass(bonus, unarmoredOnly);
                case ItemEffect.Shield(int bonus) -> shield(bonus);
                case ItemEffect.Saves(int bonus) -> saves += bonus;
                case ItemEffect.Checks(int bonus) -> checks += bonus;
                case ItemEffect.SpellAttack(int bonus) -> spellAttack += bonus;
                case ItemEffect.BowDamage(int bonus) -> bowDamage += bonus;
                case ItemEffect.RaiseScore raise -> raises.add(raise);
                case ItemEffect.SetScore set -> sets.add(set);
                case ItemEffect.IsArmor(List<String> armors, var trains) -> ownArmor(armors, choice.base());
                case ItemEffect.NoStrengthNeeded() -> anyStrength = true;
            }
        }

        private void weapon(int bonus, boolean onSecond) {
            if (onSecond) {
                second += bonus;
            } else {
                main += bonus;
            }
        }

        private void armorClass(int bonus, boolean unarmoredOnly) {
            if (unarmoredOnly) {
                unarmoredClass += bonus;
            } else {
                armorClass += bonus;
            }
        }

        private void shield(int bonus) {
            shield = true;
            shieldBonus += bonus;
        }

        private void ownArmor(List<String> armors, String base) {
            ownArmor.addAll(base != null && armors.contains(base) ? List.of(base) : armors);
        }

        HeroItems total() {
            return new HeroItems(new Weapons(main, second, bowDamage),
                    new Protection(armorClass, unarmoredClass, shieldBonus, shield, ownArmor, anyStrength),
                    new WornBonuses(saves, checks, spellAttack), raises, sets);
        }
    }
}
