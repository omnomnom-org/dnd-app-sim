package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.content.item.ItemPlace;
import org.omnomnom.dnd.sim.domain.content.item.MagicItem;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * Everything that stops a hero from having the items named for it. {@link ItemRules} asks here, both for one item as a
 * class may have it (the list) and for all those a hero names together (the check of a request).
 */
final class ItemRefusals {

    private static final String BARBARIAN = "barbarian";
    private static final String MONK = "monk";
    private static final String SPELLCASTER = "spellcaster";
    private static final String WHO_CASTS = ": a hero of a class that casts, with a feat that gives a spell, or whose species lets"
            + " them cast one";
    /** The items whose attunement a species opens. The data names the Belt for the Dwarven Thrower; the dwarf is said here. */
    private static final Map<String, Species> OPENED_BY_SPECIES = Map.of("dwarven-thrower", Species.DWARF);
    private static final String IOUN_STONE = "ioun-stone";

    private static final String ATTUNEMENT = "item-attunement";
    private static final String TOO_MANY = "too-many-attuned";
    private static final String TWICE = "item-twice";
    private static final String PLACE_TAKEN = "item-place-taken";
    private static final String NO_PLACE = "item-no-place";
    private static final String CHOICE = "item-choice";

    private static final String ITEM = "item";
    private static final String ON = "choices.on";
    private static final String BASE = "choices.base";

    /** A fault of one named item, before it is known where in the list it stands. */
    private record Fault(String code, String part, String text) {}

    private final ClassInfoFacts of;

    /**
     * What attunement asks of the species of a hero.
     *
     * @param species the species the hero was named with; empty if none
     * @param castsASpell whether it casts a spell by a trait of it, which makes a Spellcaster of anybody
     */
    record OfSpecies(Set<Species> species, boolean castsASpell) {}

    /** What a refusal asks of the class, and of the species of the hero. */
    record ClassInfoFacts(String slug, ClassTraining training, boolean casts, int attunement, Set<Species> species) {}

    ItemRefusals(ClassInfoFacts of) {
        this.of = of;
    }

    /**
     * Why no hero of the class can have this item, however it is equipped; empty if one can.
     *
     * @param beside the slugs of the other items named with it
     */
    Optional<String> classFault(ItemChoice choice, List<String> beside) {
        Optional<String> attunement = attunementFault(choice, beside);
        return attunement.isPresent() ? attunement : wearFault(choice, false);
    }

    /** Everything wrong with the items a hero names, item by item, and then with the list as a whole. */
    List<ItemProblem> problems(ItemChoices choices, Wearing wearing) {
        List<ItemProblem> problems = new ArrayList<>();
        List<ItemChoice> items = choices.items();
        List<String> slugs = items.stream().map(ItemChoice::slug).toList();
        List<ItemChoice> had = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            List<Fault> faults = faults(items.get(i), items.subList(0, i), slugs, choices, wearing);
            if (faults.stream().noneMatch(fault -> TWICE.equals(fault.code()))) {
                had.add(items.get(i));
            }
            for (Fault fault : faults) {
                problems.add(new ItemProblem(fault.code(), i, fault.part(), fault.text()));
            }
        }
        tooManyAttuned(had).ifPresent(problems::add);
        return problems;
    }

    private List<Fault> faults(
            ItemChoice choice, List<ItemChoice> earlier, List<String> slugs, ItemChoices all, Wearing wearing) {
        List<Fault> faults = new ArrayList<>(choiceFaults(choice));
        attunementFault(choice, slugs).ifPresent(text -> faults.add(new Fault(ATTUNEMENT, ITEM, text)));
        Optional<Fault> doubled = doubled(choice, earlier);
        if (doubled.isPresent()) {
            faults.add(doubled.get());
        } else {
            boolean ownArmor = all.items().stream().anyMatch(one -> one.effect(ItemEffect.IsArmor.class).isPresent());
            wearFault(choice, ownArmor)
                    .or(() -> gearFault(choice, wearing))
                    .ifPresent(text -> faults.add(new Fault(NO_PLACE, ITEM, text)));
            secondWeaponFault(choice, wearing).ifPresent(faults::add);
        }
        return faults;
    }

    private static List<Fault> choiceFaults(ItemChoice choice) {
        List<Fault> faults = new ArrayList<>();
        boolean weapon = choice.effect(ItemEffect.Weapon.class).isPresent();
        List<String> bases = choice.effect(ItemEffect.IsArmor.class).map(ItemEffect.IsArmor::armors).orElse(List.of());
        if (choice.on() != null) {
            if (!weapon) {
                faults.add(new Fault(CHOICE, ON, noSuchChoice(choice, bases.size() > 1 ? "base" : null, "on")));
            } else if (!ItemChoice.MAIN.equals(choice.on()) && !ItemChoice.SECOND.equals(choice.on())) {
                faults.add(new Fault(CHOICE, ON, "on is main or second"));
            }
        }
        if (choice.base() != null) {
            if (bases.size() < 2) {
                faults.add(new Fault(CHOICE, BASE, noSuchChoice(choice, weapon ? "on" : null, "base")));
            } else if (!bases.contains(choice.base())) {
                faults.add(new Fault(CHOICE, BASE, "base is " + String.join(" or ", bases)));
            }
        }
        return faults;
    }

    /** A choice made of an item that does not have it, which names the one it has, if it has one. */
    private static String noSuchChoice(ItemChoice choice, String has, String made) {
        return choice.name() + (has == null ? " has nothing to choose" : " has " + has + " to choose, not " + made);
    }

    /** Who may attune to an item beside the classes it asks for, where a species opens it. */
    static Optional<ItemListing.AlsoFor> alsoFor(MagicItem item) {
        return Optional.ofNullable(OPENED_BY_SPECIES.get(item.slug()))
                .map(species -> new ItemListing.AlsoFor(List.of(species.code()), item.limits().by()));
    }

    /** Whether the classes the item asks for, or the item it asks for, are not to be had. */
    private Optional<String> attunementFault(ItemChoice choice, List<String> beside) {
        MagicItem item = choice.item();
        List<String> by = item.limits().by();
        Optional<Species> opener = Optional.ofNullable(OPENED_BY_SPECIES.get(item.slug()));
        if (by.isEmpty() || by.contains(of.slug()) || by.contains(SPELLCASTER) && of.casts()
                || by.stream().anyMatch(beside::contains) || opener.filter(of.species()::contains).isPresent()) {
            return Optional.empty();
        }
        if (opener.isPresent()) {
            return Optional.of("only a dwarf or a wearer of the Belt of Dwarvenkind can attune to it");
        }
        String only = "only " + article(either(by.stream().map(ItemRefusals::capitalized).toList())) + " can attune to "
                + article(item.shortName());
        return Optional.of(by.contains(SPELLCASTER) ? only + WHO_CASTS : only);
    }

    /**
     * What the class cannot wear or carry at all. An item that is not played is worn by nobody in a fight, and so is
     * never refused here.
     *
     * @param ownArmor another item named is the hero's armor, so the hero wears some
     */
    private Optional<String> wearFault(ItemChoice choice, boolean ownArmor) {
        if (choice.item().play().grade() != SpellGrade.FULL) {
            return Optional.empty();
        }
        ClassTraining training = of.training();
        if (choice.effect(ItemEffect.Weapon.class).isPresent() && MONK.equals(of.slug())) {
            return Optional.of("a monk fights with Unarmed Strikes here; a magic weapon does nothing for them");
        }
        if (choice.effect(ItemEffect.Shield.class).isPresent() && !training.canUseShield()) {
            return Optional.of(hero() + " is not trained with shields");
        }
        Optional<ItemEffect.IsArmor> itself = choice.effect(ItemEffect.IsArmor.class);
        if (itself.isPresent()) {
            return ownArmorFault(choice, itself.get());
        }
        if (choice.effect(ItemEffect.NoStrengthNeeded.class).isPresent()) {
            return mithralFault(choice);
        }
        boolean onArmor = choice.item().limits().place() == ItemPlace.ARMOR;
        if (onArmor && !ownArmor && !wearsArmor()) {
            return Optional.of(noArmor(choice.name() + " has nothing to sit on"));
        }
        return Optional.empty();
    }

    private Optional<String> ownArmorFault(ItemChoice choice, ItemEffect.IsArmor itself) {
        if (BARBARIAN.equals(of.slug()) || MONK.equals(of.slug())) {
            return Optional.of(noArmor(choice.name() + " is not for them"));
        }
        if (!itself.trains() && !of.training().armor().contains(ArmorInfo.Category.LIGHT)) {
            return Optional.of(hero() + " is not trained with light armor");
        }
        return Optional.empty();
    }

    private Optional<String> mithralFault(ItemChoice choice) {
        if (BARBARIAN.equals(of.slug())) {
            return Optional.of(noArmor(choice.name() + " is not for them"));
        }
        boolean trained = of.training().armor().contains(ArmorInfo.Category.MEDIUM)
                || of.training().armor().contains(ArmorInfo.Category.HEAVY);
        return trained ? Optional.empty() : Optional.of(hero() + " is not trained with medium or heavy armor");
    }

    private boolean wearsArmor() {
        return !BARBARIAN.equals(of.slug()) && of.training().wearsArmor();
    }

    /** What the hero's own gear leaves no room for. */
    private static Optional<String> gearFault(ItemChoice choice, Wearing wearing) {
        if (choice.item().play().grade() != SpellGrade.FULL) {
            return Optional.empty();
        }
        Wearing.Worn worn = wearing.worn();
        if (choice.effect(ItemEffect.Shield.class).isPresent()) {
            return shieldFault(choice, wearing);
        }
        if (choice.effect(ItemEffect.IsArmor.class).isPresent() && worn.named()) {
            return Optional.of(choice.name() + " is the armor itself: leave armorName out");
        }
        if (choice.effect(ItemEffect.NoStrengthNeeded.class).isPresent() && worn.named()
                && worn.armor().category() == ArmorInfo.Category.LIGHT) {
            return Optional.of(choice.name() + " is medium or heavy armor, and " + worn.armor().name() + " is light");
        }
        return Optional.empty();
    }

    private static Optional<String> shieldFault(ItemChoice choice, Wearing wearing) {
        Wearing.Arms arms = wearing.arms();
        if (wearing.worn().shieldDeclined()) {
            return Optional.of("shield is false here: leave it out to carry the " + choice.name());
        }
        if (arms.weapon().has(WeaponProperty.TWO_HANDED)) {
            return Optional.of("the " + arms.weapon().name() + " needs both hands: name a one-handed weapon for the shield");
        }
        if (arms.twoHanded()) {
            return Optional.of("the " + arms.weapon().name() + " is held in both hands here: leave twoHanded out for the shield");
        }
        return Optional.empty();
    }

    /** A magic bonus for the second weapon of a hero who has none, or throws it away. */
    private Optional<Fault> secondWeaponFault(ItemChoice choice, Wearing wearing) {
        if (!choice.onSecond() || choice.effect(ItemEffect.Weapon.class).isEmpty() || MONK.equals(of.slug())) {
            return Optional.empty();
        }
        SecondWeapon second = wearing.arms().second();
        if (second == null) {
            return Optional.of(new Fault(CHOICE, ON, "this hero carries no second weapon"));
        }
        return second.thrown()
                ? Optional.of(new Fault(NO_PLACE, ITEM,
                        "a single " + second.weapon().name() + " is thrown once and then lies there: choose on \"main\""))
                : Optional.empty();
    }

    /** The item named a second time, or a second item where a hero has room for one. */
    private static Optional<Fault> doubled(ItemChoice choice, List<ItemChoice> earlier) {
        ItemPlace place = choice.item().limits().place();
        if (choice.effect(ItemEffect.Weapon.class).isPresent()) {
            boolean taken = earlier.stream()
                    .anyMatch(one -> one.effect(ItemEffect.Weapon.class).isPresent() && one.onSecond() == choice.onSecond());
            String weapon = choice.onSecond() ? "second" : "main";
            return taken
                    ? Optional.of(new Fault(PLACE_TAKEN, ITEM, "the " + weapon + " weapon has a magic bonus already"))
                    : Optional.empty();
        }
        Optional<ItemChoice> same = earlier.stream().filter(one -> one.item().slug().equals(choice.item().slug())).findFirst();
        if (same.isPresent() && !IOUN_STONE.equals(choice.item().slug())) {
            String kinds = same.get().kind() == choice.kind() ? "" : ", in two kinds";
            return Optional.of(new Fault(TWICE, ITEM, "the " + choice.item().shortName() + " is named twice" + kinds));
        }
        // A hero has one weapon place for each weapon, and a weapon that is not played takes none.
        if (place == null || place == ItemPlace.WEAPON) {
            return Optional.empty();
        }
        return earlier.stream()
                .filter(one -> one.item().limits().place() == place)
                .findFirst()
                .map(one -> new Fault(PLACE_TAKEN, ITEM, "a hero " + (place == ItemPlace.SHIELD ? "carries" : "wears") + " one "
                        + place.one() + ", and " + one.name() + " is one already"));
    }

    private Optional<ItemProblem> tooManyAttuned(List<ItemChoice> items) {
        List<String> attuned = items.stream()
                .filter(choice -> choice.item().limits().attunement())
                .map(ItemChoice::name)
                .toList();
        if (attuned.size() <= of.attunement()) {
            return Optional.empty();
        }
        String text = "a hero can be attuned to " + of.attunement() + " items; these need it: " + String.join(", ", attuned)
                + "; leave " + (attuned.size() - of.attunement()) + " out";
        return Optional.of(new ItemProblem(TOO_MANY, ItemProblem.ALL, "", text));
    }

    private String noArmor(String so) {
        return hero() + " wears no armor here, so " + so;
    }

    private String hero() {
        return article(of.slug());
    }

    static String article(String noun) {
        return ("AEIOUaeiou".indexOf(noun.charAt(0)) < 0 ? "a " : "an ") + noun;
    }

    private static String capitalized(String slug) {
        return Character.toUpperCase(slug.charAt(0)) + slug.substring(1);
    }

    private static String either(List<String> names) {
        int last = names.size() - 1;
        return last == 0 ? names.get(0) : names.subList(0, last).stream().collect(Collectors.joining(", ")) + " or " + names.get(last);
    }
}
