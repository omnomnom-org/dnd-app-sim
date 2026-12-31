package org.omnomnom.dnd.sim.domain.content.build;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.content.item.ItemKind;
import org.omnomnom.dnd.sim.domain.content.item.ItemPlace;
import org.omnomnom.dnd.sim.domain.content.item.MagicItem;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.CoreRules;

/**
 * What a magic item does for a hero of one class and level: the one place that knows. The list of items and the answer
 * about a hero both ask here, so the list never promises more than an answer does: where the hero's gear or scores
 * decide, the list names the condition, and only that condition makes an answer say less.
 */
public final class ItemRules {

    private static final String THIEF = "thief";
    private static final String USE_MAGIC_DEVICE = "thief-use-magic-device";
    private static final int ATTUNED = 3;
    private static final int ATTUNED_WITH_USE_MAGIC_DEVICE = 4;
    private static final int SHIELD_ARMOR_CLASS = 2;

    private static final String CHANGES_NOTHING = " changes nothing for them: ";
    private static final String NOT_PLAYED = ": not played yet. ";
    private static final String NOTHING = ": it does nothing in a fight.";
    private static final String TO_ARMOR_CLASS = " to Armor Class";
    private static final String NO_ATTACK_SPELL = "they have no spell with an attack roll.";
    private static final String NO_ATTACK_SPELL_BESIDE_A_FEAT =
            "the spells of a feat are not cast yet, and no other spell of theirs has an attack roll.";
    private static final String NO_BOW = "they carry neither a Longbow nor a Shortbow.";
    private static final String THEY_WEAR_ARMOR = "they wear armor.";
    private static final String UNTIL_HIT = " A creature does not reckon with the bonus until the weapon has hit it.";
    private static final String BEAST = " In the form of a Beast it does nothing.";
    /** Every score an item sets is odd, so one that is lower by 1 has the same modifier already. */
    private static final String IF_LOWER = ", if theirs is lower by 2 or more.";
    private static final String FREE_HAND = ", with a weapon that leaves a hand free";
    /** The policy takes the larger damage and does not weigh that a hero who strikes stands where it is struck. */
    private static final String STRIKES_INSTEAD = " The simulator lets a hero of this class strike with their weapon where"
            + " that does more damage than a spell, which often costs the party fights.";

    private final ClassLevel of;
    private final boolean caster;
    private final SpellRules spells;
    private final boolean featSpells;
    private final ItemRefusals refusals;

    /**
     * @param caster whether heroes of the class are built from a fixed spell and gear package
     * @param species the species the hero was named with; empty if none
     */
    ItemRules(ClassLevel of, boolean caster, SpellRules spells, FeatChoices feats, Set<Species> species) {
        this.of = of;
        this.caster = caster;
        this.spells = spells;
        this.featSpells = feats.giveASpell();
        this.refusals = new ItemRefusals(
                new ItemRefusals.ClassInfoFacts(of.classInfo().slug(), of.classInfo().training(), spells.canCastASpell(feats),
                        attunement(), species));
    }

    /** How many items a hero of the class and level can be attuned to. */
    public int attunement() {
        return of.has(THIEF, USE_MAGIC_DEVICE) ? ATTUNED_WITH_USE_MAGIC_DEVICE : ATTUNED;
    }

    /** Everything wrong with the items a hero names; empty for items it can have as they are named. */
    public List<ItemProblem> problems(ItemChoices choices, Wearing wearing) {
        return refusals.problems(choices, wearing);
    }

    /**
     * What the list says of an item, or of one of its kinds.
     *
     * @param kind null for the item as a whole
     * @param bothHands whether the weapon of the class takes both hands, so that a shield needs another one to be named
     */
    public ItemListing listing(MagicItem item, ItemKind kind, boolean bothHands) {
        ItemChoice choice = new ItemChoice(item, kind, null, null);
        Optional<String> needs = refusals.classFault(choice, List.of());
        Optional<String> nothing = needs.isPresent() ? Optional.empty() : nothingForTheClass(choice);
        ItemListing.AlsoFor alsoFor = ItemRefusals.alsoFor(item).orElse(null);
        SpellGrade grade = nothing.isPresent() ? SpellGrade.NO_EFFECT : item.play().grade();
        String text = nothing.map(why -> choice.name() + CHANGES_NOTHING + why)
                .orElseGet(() -> listed(item, kind, bothHands ? FREE_HAND : ""));
        return grade == SpellGrade.FULL && temptsACaster(choice)
                ? new ItemListing(needs.isEmpty(), needs.orElse(null), alsoFor, SpellGrade.PARTIAL, ended(text) + STRIKES_INSTEAD)
                : new ItemListing(needs.isEmpty(), needs.orElse(null), alsoFor, grade, text);
    }

    /** What the answer says of an item a hero has. */
    public ItemPlay play(ItemChoice choice, Wearing wearing) {
        MagicItem item = choice.item();
        if (item.play().grade() != SpellGrade.FULL) {
            return new ItemPlay(item.play().grade(), listed(item, choice.kind(), ""));
        }
        ItemPlay play = played(choice, wearing);
        if (play.grade() == SpellGrade.FULL && temptsACaster(choice)) {
            play = new ItemPlay(SpellGrade.PARTIAL, play.text() + STRIKES_INSTEAD);
        }
        return play.grade() != SpellGrade.NO_EFFECT && lostInBeastForm(choice)
                ? new ItemPlay(play.grade(), play.text() + BEAST)
                : play;
    }

    /** Whether the item gives a hero who fights with spells the Strength to strike harder than they cast. */
    private boolean temptsACaster(ItemChoice choice) {
        return caster && choice.effects().getFirst() instanceof ItemEffect.SetScore(Ability ability, var value)
                && ability == Ability.STR;
    }

    private static String ended(String text) {
        return text.endsWith(".") ? text : text + ".";
    }

    /** Why the item does nothing for any hero of the class, if it does nothing. */
    private Optional<String> nothingForTheClass(ItemChoice choice) {
        String slug = of.classInfo().slug();
        if (choice.item().play().grade() != SpellGrade.FULL) {
            return Optional.empty();
        }
        if (choice.effect(ItemEffect.SpellAttack.class).isPresent() && !offersSpellAttack()) {
            return Optional.of(NO_ATTACK_SPELL);
        }
        if (choice.effect(ItemEffect.BowDamage.class).isPresent() && (caster || "monk".equals(slug))) {
            return Optional.of(NO_BOW);
        }
        boolean alwaysArmored = !"barbarian".equals(slug) && of.classInfo().training().wearsArmor();
        return alwaysArmored && choice.effect(ItemEffect.ArmorClass.class).filter(ItemEffect.ArmorClass::unarmoredOnly).isPresent()
                ? Optional.of(THEY_WEAR_ARMOR)
                : Optional.empty();
    }

    private boolean offersSpellAttack() {
        return spells.offers().stream()
                .map(SpellRules.Offer::spell)
                .filter(entry -> entry.grade().isPlayed())
                .map(entry -> SpellCatalog.all().get(entry.slug()))
                .anyMatch(ItemRules::rollsToHit);
    }

    static boolean rollsToHit(Spell spell) {
        return spell != null && spell.kind() instanceof SpellKind.AttackDamage;
    }

    // ---- what the list says ---------------------------------------------------------------------

    /**
     * @param hands what a shield asks of the weapon beside it, or nothing to say
     */
    private static String listed(MagicItem item, ItemKind kind, String hands) {
        if (item.play().grade() == SpellGrade.NOT_PLAYED) {
            return item.nameOf(kind) + NOT_PLAYED + item.play().why().sentence();
        }
        if (item.play().grade() == SpellGrade.NO_EFFECT) {
            return item.nameOf(kind) + NOTHING;
        }
        if (kind != null) {
            return phrase(kind.effects(), item.limits().place(), hands);
        }
        return item.shortName() + ": " + (item.play().kinds().isEmpty()
                ? sentence(item)
                : family(item.effectsOfFamily(), hands));
    }

    /** What a kind of an item does, in a few words. */
    private static String phrase(List<ItemEffect> effects, ItemPlace place, String hands) {
        return switch (effects.getFirst()) {
            case ItemEffect.Weapon(int bonus) -> "+" + bonus + " to hit and to damage with one weapon";
            case ItemEffect.Shield(int bonus) -> "a shield that gives +" + (SHIELD_ARMOR_CLASS + bonus) + TO_ARMOR_CLASS + hands;
            case ItemEffect.SpellAttack(int bonus) -> "+" + bonus + " to hit with spells";
            case ItemEffect.SetScore(Ability ability, int value) -> title(ability) + " " + value;
            case ItemEffect.ArmorClass(int bonus, var unarmored) when place == ItemPlace.ARMOR -> "+" + bonus + TO_ARMOR_CLASS;
            default -> throw new IllegalStateException("no words for a kind that does " + effects);
        };
    }

    /** What an item of several kinds does, whichever the kind. */
    private static String family(List<ItemEffect> effects, String hands) {
        return switch (effects.getFirst()) {
            case ItemEffect.Weapon weapon -> "a bonus to hit and to damage with one weapon.";
            case ItemEffect.Shield shield -> "a shield that gives more Armor Class than a plain one" + hands + ".";
            case ItemEffect.SpellAttack attack -> "a bonus to hit with spells, with a prepared spell or cantrip that has an attack roll.";
            case ItemEffect.SetScore(Ability ability, var value) -> "sets " + title(ability) + IF_LOWER;
            default -> "a bonus to Armor Class.";
        };
    }

    /** What an item of one kind does, with the condition it has. */
    private static String sentence(MagicItem item) {
        List<ItemEffect> effects = item.play().effects();
        return switch (effects.getFirst()) {
            case ItemEffect.SetScore(Ability ability, int value) -> "sets " + title(ability) + " to " + value + IF_LOWER;
            case ItemEffect.RaiseScore(Ability ability, int value, int most) -> title(ability) + " +" + value
                    + ", if the score is below " + most + ".";
            case ItemEffect.ArmorClass(int bonus, boolean unarmored) when unarmored -> "+" + bonus + TO_ARMOR_CLASS
                    + " while they wear no armor and carry no shield.";
            case ItemEffect.BowDamage(int bonus) -> "+" + bonus + " to damage with a Longbow or Shortbow, and proficiency with both.";
            case ItemEffect.IsArmor(List<String> armors, boolean trains) -> String.join(" or ", armors)
                    + " that gives more Armor Class" + (trains ? " and needs no training." : ".");
            case ItemEffect.NoStrengthNeeded() -> "their armor needs no Strength, if it changes the armor worn or the Speed.";
            default -> bonuses(effects);
        };
    }

    /** What a cloak, a ring or a stone adds. */
    private static String bonuses(List<ItemEffect> effects) {
        boolean checks = effects.stream().anyMatch(ItemEffect.Checks.class::isInstance);
        int bonus = effects.stream()
                .filter(ItemEffect.Saves.class::isInstance)
                .mapToInt(effect -> ((ItemEffect.Saves) effect).bonus())
                .sum();
        return checks
                ? "+" + bonus + " to saving throws, Initiative and to breaking free from a grip."
                : "+" + bonus + TO_ARMOR_CLASS + " and to all saving throws, death saves too.";
    }

    // ---- what the answer says of an item that is played -----------------------------------------

    private ItemPlay played(ItemChoice choice, Wearing wearing) {
        return switch (choice.effects().getFirst()) {
            case ItemEffect.SetScore set -> setScore(choice, set, wearing);
            case ItemEffect.RaiseScore raise -> raiseScore(choice, raise, wearing);
            case ItemEffect.ArmorClass(var bonus, boolean unarmored) when unarmored -> unarmored(choice, bonus, wearing);
            case ItemEffect.ArmorClass(var bonus, var unarmored) when choice.item().limits().place() == ItemPlace.ARMOR ->
                    full(choice, "+" + bonus + TO_ARMOR_CLASS + " on their " + wearing.worn().armor().name() + ".");
            case ItemEffect.BowDamage(int bonus) -> bows(choice, bonus, wearing);
            case ItemEffect.NoStrengthNeeded() -> noStrength(choice, wearing);
            case ItemEffect.SpellAttack(int bonus) -> spellAttack(choice, bonus, wearing);
            case ItemEffect.Weapon(int bonus) -> weapon(choice, bonus, wearing);
            case ItemEffect.IsArmor armor -> ownArmor(choice, armor, wearing);
            case ItemEffect.Shield(int bonus) ->
                    full(choice, "a shield that gives +" + (SHIELD_ARMOR_CLASS + bonus) + TO_ARMOR_CLASS + ".");
            default -> full(choice, bonuses(choice.effects()));
        };
    }

    /**
     * A score an item sets counts where it moves the modifier: every roll goes by that, and a score that is high enough to
     * set it needs no more Strength for any armor.
     */
    private static ItemPlay setScore(ItemChoice choice, ItemEffect.SetScore set, Wearing wearing) {
        Ability ability = set.ability();
        int already = wearing.scores().raised().get(ability);
        if (already >= set.value()) {
            return alreadyThere(choice, ability, already);
        }
        if (wearing.scores().worn().get(ability) > set.value()) {
            return setHigher(choice, ability);
        }
        AbilityScores own = wearing.scores().own();
        String now = title(ability) + " " + set.value();
        return CoreRules.abilityModifier(set.value()) > own.modifier(ability)
                ? full(choice, now + ".")
                : nothing(choice, now + " instead of " + own.get(ability) + " changes no roll.");
    }

    private static ItemPlay raiseScore(ItemChoice choice, ItemEffect.RaiseScore raise, Wearing wearing) {
        if (wearing.sheet()) {
            return full(choice, "the +" + raise.value() + " is taken to be in the scores you gave.");
        }
        Ability ability = raise.ability();
        int own = wearing.scores().own().get(ability);
        if (own >= raise.most()) {
            return alreadyThere(choice, ability, own);
        }
        int raised = wearing.scores().raised().get(ability);
        return wearing.scores().worn().get(ability) > raised
                ? setHigher(choice, ability)
                : full(choice, title(ability) + " +" + raise.value() + ", to " + raised + ".");
    }

    /** An item beside another that sets the same score higher, which alone then decides it. */
    private static ItemPlay setHigher(ItemChoice choice, Ability ability) {
        return nothing(choice, "another item sets " + title(ability) + " higher.");
    }

    private static ItemPlay alreadyThere(ItemChoice choice, Ability ability, int score) {
        return nothing(choice, "their " + title(ability) + " is " + score + " already.");
    }

    private static ItemPlay unarmored(ItemChoice choice, int bonus, Wearing wearing) {
        if (wearing.worn().armor() != null) {
            return nothing(choice, THEY_WEAR_ARMOR);
        }
        return wearing.worn().shield()
                ? nothing(choice, "they carry a shield.")
                : full(choice, "+" + bonus + TO_ARMOR_CLASS + ".");
    }

    private static ItemPlay bows(ItemChoice choice, int bonus, Wearing wearing) {
        WeaponInfo main = wearing.arms().weapon();
        SecondWeapon second = wearing.arms().second();
        Optional<WeaponInfo> bow = Optional.ofNullable(main)
                .filter(HeroItems::isBow)
                .or(() -> Optional.ofNullable(second).map(SecondWeapon::weapon).filter(HeroItems::isBow));
        return bow.map(one -> full(choice, "+" + bonus + " to damage with the " + one.name() + ", and they are proficient with it."))
                .orElseGet(() -> nothing(choice, NO_BOW));
    }

    private static ItemPlay noStrength(ItemChoice choice, Wearing wearing) {
        ArmorInfo armor = wearing.worn().armor();
        ArmorInfo without = wearing.worn().without();
        if (armor == null) {
            return nothing(choice, "they wear no armor.");
        }
        boolean changes = without == null || !without.name().equals(armor.name())
                || without.isTooHeavyFor(wearing.scores().worn().str());
        String theirs = "their " + armor.name();
        if (changes) {
            return full(choice, theirs + " needs no Strength.");
        }
        if (armor.category() != ArmorInfo.Category.LIGHT) {
            return nothing(choice, "their armor and Speed are the same without it.");
        }
        return nothing(choice, wearing.worn().named()
                ? theirs + " is Light, and only Medium or Heavy armor is made of mithral."
                : "no armor of mithral would give them more than " + theirs + ".");
    }

    private ItemPlay spellAttack(ItemChoice choice, int bonus, Wearing wearing) {
        if (!wearing.hasSpellAttack()) {
            return nothing(choice, featSpells ? NO_ATTACK_SPELL_BESIDE_A_FEAT : NO_ATTACK_SPELL);
        }
        String words = choice.name() + ": +" + bonus + " to hit with spells.";
        Wearing.Arms arms = wearing.arms();
        String beside = null;
        if (arms.weapon().has(WeaponProperty.TWO_HANDED)) {
            beside = "a weapon that needs both hands";
        } else if (arms.twoHanded()) {
            beside = "a weapon held in both hands";
        } else if (wearing.worn().shield()) {
            beside = "a weapon and a shield";
        }
        return beside == null
                ? new ItemPlay(SpellGrade.FULL, words)
                : new ItemPlay(SpellGrade.PARTIAL, words + " They hold it beside " + beside + ": hands are not counted.");
    }

    private ItemPlay weapon(ItemChoice choice, int bonus, Wearing wearing) {
        WeaponInfo weapon = choice.onSecond() ? wearing.arms().second().weapon() : wearing.arms().weapon();
        String words = "+" + bonus + " to hit and to damage with the " + weapon.name() + "." + UNTIL_HIT;
        return full(choice, caster
                ? words + " They strike with the " + weapon.name() + " only when no spell is worth casting."
                : words);
    }

    private static ItemPlay ownArmor(ItemChoice choice, ItemEffect.IsArmor armor, Wearing wearing) {
        String worn = "worn as " + wearing.worn().armor().name() + ", with more Armor Class than that gives";
        return full(choice, armor.trains() ? worn + ", and no training needed." : worn + ".");
    }

    /** Whether the hero is a druid who loses what the item does when it takes the form of a Beast. */
    private boolean lostInBeastForm(ItemChoice choice) {
        if (!of.has(BeastForms.WILD_SHAPE)) {
            return false;
        }
        return switch (choice.effects().getFirst()) {
            case ItemEffect.SetScore(Ability ability, var value) -> ability == Ability.STR || ability == Ability.DEX;
            case ItemEffect.RaiseScore(Ability ability, var value, var most) -> ability == Ability.STR || ability == Ability.DEX;
            default -> true;
        };
    }

    private static ItemPlay full(ItemChoice choice, String words) {
        return new ItemPlay(SpellGrade.FULL, choice.name() + ": " + words);
    }

    private static ItemPlay nothing(ItemChoice choice, String why) {
        return new ItemPlay(SpellGrade.NO_EFFECT, choice.name() + CHANGES_NOTHING + why);
    }

    private static String title(Ability ability) {
        return switch (ability) {
            case STR -> "Strength";
            case DEX -> "Dexterity";
            case CON -> "Constitution";
            case INT -> "Intelligence";
            case WIS -> "Wisdom";
            case CHA -> "Charisma";
        };
    }
}
