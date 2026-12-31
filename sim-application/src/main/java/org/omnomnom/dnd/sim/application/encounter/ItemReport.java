package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.ItemChoice;
import org.omnomnom.dnd.sim.domain.content.build.ItemChoices;
import org.omnomnom.dnd.sim.domain.content.build.ItemPlay;
import org.omnomnom.dnd.sim.domain.content.build.Wearing;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.content.item.ItemPlace;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/**
 * What the answer says of the magic items a person named: each item, what the hero attacks with, how much of each item
 * does something, and what the person should know about them.
 */
final class ItemReport {

    private static final String ITEM = "item";
    private static final String NOT_WORN = "item-not-worn-instead";
    private static final String ARMOR_FIELD = "armorName";
    private static final String NOT_PLAYED_YET = " is not played yet: they ";

    private final HeroView view;
    private final ItemChoices choices;
    private final ClassKit kit;
    private final ClassKit.Held held;
    private final Wearing wearing;

    /**
     * @param items each item named
     * @param attacks what the hero attacks with
     * @param fidelity what the items change of what is said of the hero
     */
    record Told(List<HeroView.ItemEntry> items, List<HeroView.AttackEntry> attacks, List<HeroView.Note> notes,
            FidelityReport.Items fidelity) {}

    private ItemReport(PartyMemberSpec.Hero spec, Genome played, MartialCatalog own, HeroView view) {
        this.view = view;
        this.choices = HeroItemCheck.choicesOf(spec, own.items());
        this.kit = own.kitFor(played.classSlug());
        Genome build = HeroResolver.buildFor(played.classSlug(), spec.role(), "");
        this.held = HeroItemCheck.held(spec.genome(), build, own, HeroItemCheck.putsShieldOn(choices));
        this.wearing = kit.wearing(Genomes.abilitiesFrom(played.abilityAssignment()), held);
    }

    static Told of(PartyMemberSpec.Hero spec, Genome played, MartialCatalog own, HeroView view, Combatant hero) {
        return new ItemReport(spec, played, own, view).told(hero);
    }

    private Told told(Combatant hero) {
        List<HeroView.ItemEntry> had = new ArrayList<>();
        List<HeroView.Graded> graded = new ArrayList<>();
        List<HeroView.Note> notes = new ArrayList<>();
        for (ItemChoice choice : choices.items()) {
            had.add(entry(choice));
            ItemPlay play = kit.itemRules().play(choice, wearing);
            graded.add(new HeroView.Graded(ITEM, choice.slug(), HeroView.Source.USER.code(), play.grade().code(), play.text()));
            if (choice.item().play().grade() == SpellGrade.NOT_PLAYED) {
                instead(choice, notes);
            }
        }
        armorChanged(notes);
        return new Told(List.copyOf(had), attacks(hero), List.copyOf(notes), new FidelityReport.Items(List.copyOf(graded)));
    }

    private static HeroView.ItemEntry entry(ItemChoice choice) {
        String on = null;
        if (choice.effects().stream().anyMatch(ItemEffect.Weapon.class::isInstance)) {
            on = choice.onSecond() ? ItemChoice.SECOND : ItemChoice.MAIN;
        }
        return new HeroView.ItemEntry(choice.slug(), choice.name(), choice.item().limits().attunement(), on);
    }

    /** What the hero has on in place of armor, a shield or a weapon that is not played. */
    private void instead(ItemChoice choice, List<HeroView.Note> notes) {
        ItemPlace place = choice.item().limits().place();
        String said = choice.name() + NOT_PLAYED_YET;
        if (place == ItemPlace.ARMOR) {
            String worn = view.armorName() == null ? "fight without armor." : "fight in " + view.armorName() + ".";
            notes.add(new HeroView.Note(ARMOR_FIELD, NOT_WORN, said + worn));
        } else if (place == ItemPlace.SHIELD) {
            String carried = view.shield() ? "fight with a plain Shield." : "fight without a shield.";
            notes.add(new HeroView.Note("shield", NOT_WORN, said + carried));
        } else if (place == ItemPlace.WEAPON) {
            notes.add(new HeroView.Note("weaponName", NOT_WORN, said + "fight with the " + view.weaponName() + "."));
        }
    }

    /**
     * A word where an item changes the armor worn: the item that is the armor, or makes it of mithral, is named; where a
     * score an item sets lets the hero wear another armor, the items are.
     */
    private void armorChanged(List<HeroView.Note> notes) {
        Optional<ItemChoice> itself = choices.items().stream().filter(ItemReport::isAboutArmor).findFirst();
        ArmorInfo without = itself.isPresent() ? wearing.worn().without() : wearing.worn().bare();
        ArmorInfo worn = wearing.worn().armor();
        if (worn == null || without != null && without.name().equals(worn.name())) {
            return;
        }
        notes.add(new HeroView.Note(ARMOR_FIELD, "armor-changed", itself
                .map(choice -> changedBy(choice, worn, without))
                .orElseGet(() -> "With their items they wear " + worn.name() + "; without them they would wear "
                        + (without == null ? "no armor." : without.name() + "."))));
    }

    private static boolean isAboutArmor(ItemChoice choice) {
        return choice.effects().stream()
                .anyMatch(effect -> effect instanceof ItemEffect.IsArmor || effect instanceof ItemEffect.NoStrengthNeeded);
    }

    private String changedBy(ItemChoice choice, ArmorInfo worn, ArmorInfo without) {
        int dex = wearing.scores().worn().modifier(Ability.DEX);
        int bonus = choice.effects().stream()
                .filter(ItemEffect.ArmorClass.class::isInstance)
                .mapToInt(effect -> ((ItemEffect.ArmorClass) effect).bonus())
                .sum();
        String gives = choice.name() + " gives " + (worn.baseAc() + worn.dexBonus(dex) + bonus) + "; without it they would wear ";
        return gives + (without == null ? "no armor." : without.name() + " with " + (without.baseAc() + without.dexBonus(dex)) + ".");
    }

    private static List<HeroView.AttackEntry> attacks(Combatant hero) {
        return hero.attacks().stream()
                .filter(attack -> attack.casting() == null)
                .map(ItemReport::attack)
                .toList();
    }

    private static HeroView.AttackEntry attack(AttackProfile attack) {
        return new HeroView.AttackEntry(attack.name(), attack.attackBonus(), notation(attack.damage()));
    }

    /** Damage as a sheet writes it: 1d8+7. */
    private static String notation(Dice damage) {
        String dice = damage.count() + "d" + damage.sides();
        if (damage.bonus() == 0) {
            return dice;
        }
        return dice + (damage.bonus() > 0 ? "+" : "") + damage.bonus();
    }
}
