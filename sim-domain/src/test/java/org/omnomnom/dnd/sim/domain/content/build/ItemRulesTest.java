package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.combat.WornBonuses;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.content.item.ItemKind;
import org.omnomnom.dnd.sim.domain.content.item.ItemShelf;
import org.omnomnom.dnd.sim.domain.content.item.MagicItem;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;

/**
 * The list of items never promises more than the answer about a hero: every item and kind, for every class at five
 * levels. What the list says does not fit is refused, and nothing else; what it grades is what a hero gets, unless the
 * list names the condition that takes it away; and what is said to be played changes the hero, and nothing else does.
 */
class ItemRulesTest {

    private static final String COSTS_FIGHTS = "which often costs the party fights";

    /** Scores low enough for most items to change something. */
    private static final AbilityScores BASE = AbilityScores.of(13, 14, 12, 15, 10, 8);

    private static SqliteContentSource source;
    private static List<MagicItem> items;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        items = new ItemShelf(source.items()).items();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static Stream<String> classes() {
        return Stream.of("barbarian", "bard", "cleric", "druid", "fighter", "monk", "paladin", "ranger", "rogue",
                "sorcerer", "warlock", "wizard");
    }

    /**
     * What of a compiled hero an item can change, and the armor it was compiled in: two armors can give the same AC. Of a
     * score only its modifier is here: a score that rises and leaves it where it was changes no roll.
     */
    private record Fingerprint(String armor, int ac, int maxHp, int speed, List<Integer> modifiers,
            List<AttackProfile> attacks, WornBonuses worn, int spellAttack, int spellDc) {

        static Fingerprint of(ArmorInfo armor, Combatant hero) {
            return new Fingerprint(armor == null ? null : armor.name(), hero.ac(), hero.maxHp(), hero.speedFt(),
                    Arrays.stream(Ability.values()).map(hero.abilities()::modifier).toList(), hero.attacks(), hero.spec().wornBonuses(), hero.spellAttackBonus(), hero.spellSaveDc());
        }
    }

    private static final String FREE_HAND = "with a weapon that leaves a hand free";

    /** What a hero who names no gear holds: a weapon, one that may take both hands, and whether a shield beside it. */
    private record Grip(WeaponInfo weapon, boolean twoHanded, boolean shield) {

        boolean takesBothHands() {
            return twoHanded || weapon.has(WeaponProperty.TWO_HANDED);
        }

        /** What the class is built with when a person names nothing. */
        static Grip standard(String classSlug) {
            Genome build = HeroKits.standard(BuildClass.fromCode(classSlug));
            return new Grip(source.weapon(build.weaponName()), build.twoHanded(), build.shield());
        }

        /** A weapon that leaves a hand free, as a person may name one. */
        static Grip oneHanded(String classSlug) {
            return new Grip(source.weapon("rogue".equals(classSlug) ? Gear.RAPIER : Gear.LONGSWORD), false, false);
        }
    }

    /** A hero of a class with this grip where it chooses its weapon, and nothing else named. */
    private static Fingerprint hero(ClassKit kit, Grip grip, ItemChoice choice) {
        ClassKit own = choice == null ? kit : kit.with(new HeroChoices(null, null, null, null, new ItemChoices(List.of(choice))));
        if (own.isCaster()) {
            return Fingerprint.of(own.armorFor(BASE), own.caster("hero", "H", Side.PARTY, new Cell(0, 0), BASE));
        }
        Loadout loadout = new Loadout(grip.weapon(), grip.twoHanded(), own.armorFor(BASE), grip.shield() || isShield(choice), null);
        return Fingerprint.of(loadout.armor(), own.martial("hero", "H", Side.PARTY, new Cell(0, 0), BASE, loadout));
    }

    private static boolean isShield(ItemChoice choice) {
        return choice != null && choice.effects().stream().anyMatch(ItemEffect.Shield.class::isInstance);
    }

    private static Wearing wearing(ClassKit kit, Grip grip, ItemChoice choice) {
        ClassKit own = kit.with(new HeroChoices(null, null, null, null, new ItemChoices(List.of(choice))));
        if (own.isCaster()) {
            return own.wearing(BASE, new ClassKit.Held(null, false, null, own.casterPackage().shield(), false));
        }
        WeaponInfo weapon = "monk".equals(own.classInfo().slug()) ? null : grip.weapon();
        boolean shield = weapon != null && (grip.shield() || isShield(choice));
        return own.wearing(BASE, new ClassKit.Held(weapon, weapon != null && grip.twoHanded(), null, shield, false));
    }

    private static List<ItemKind> kindsOf(MagicItem item) {
        List<ItemKind> kinds = new ArrayList<>(item.play().kinds());
        if (kinds.isEmpty()) {
            kinds.add(null);
        }
        return kinds;
    }

    @ParameterizedTest
    @MethodSource("classes")
    void theListNeverPromisesMoreThanTheAnswerForTheWeaponOfTheClass(String classSlug) {
        assertThat(brokenPromises(classSlug, Grip.standard(classSlug))).isEmpty();
    }

    @ParameterizedTest
    @MethodSource("classes")
    void theListNeverPromisesMoreThanTheAnswerForAOneHandedWeapon(String classSlug) {
        assertThat(brokenPromises(classSlug, Grip.oneHanded(classSlug))).isEmpty();
    }

    private static List<String> brokenPromises(String classSlug, Grip grip) {
        List<String> broken = new ArrayList<>();
        boolean standardTakesBothHands = Grip.standard(classSlug).takesBothHands();
        for (int level : List.of(1, 5, 11, 17, 20)) {
            ClassKit kit = ClassKit.load(source, classSlug, level);
            ItemRules rules = kit.itemRules();
            Fingerprint without = hero(kit, grip, null);
            for (MagicItem item : items) {
                for (ItemKind kind : kindsOf(item)) {
                    check(classSlug + " " + level + " " + (kind == null ? item.slug() : kind.slug()), kit, rules,
                            new ItemChoice(item, kind, null, null), new Hands(grip, standardTakesBothHands), without, broken);
                }
            }
        }
        return broken;
    }

    /** The grip of the hero asked about, and whether the weapon of the class takes both hands. */
    private record Hands(Grip grip, boolean standardTakesBothHands) {}

    private static void check(String where, ClassKit kit, ItemRules rules, ItemChoice choice, Hands hands, Fingerprint without,
            List<String> broken) {
        ItemListing kind = rules.listing(choice.item(), choice.kind(), hands.standardTakesBothHands());
        ItemListing listed = rules.listing(choice.item(), null, hands.standardTakesBothHands());
        Wearing wearing = wearing(kit, hands.grip(), choice);
        boolean refused = !rules.problems(new ItemChoices(List.of(choice)), wearing).isEmpty();
        boolean noFreeHand = isShield(choice) && hands.grip().takesBothHands() && listed.text().contains(FREE_HAND)
                && kind.text().contains(FREE_HAND);
        if (refused == listed.fits() && !(refused && noFreeHand)) {
            broken.add(where + ": listed as fits=" + listed.fits() + " \"" + listed.text() + "\", refused=" + refused);
        }
        if (!hands.standardTakesBothHands() && (listed.text().contains(FREE_HAND) || kind.text().contains(FREE_HAND))) {
            broken.add(where + ": names a free hand for a weapon that leaves one");
        }
        if (refused) {
            return;
        }
        ItemPlay play = rules.play(choice, wearing);
        if (play.grade() != listed.grade() && !namedCondition(choice, listed, play.grade())) {
            broken.add(where + ": listed " + listed.grade() + " \"" + listed.text() + "\", answered " + play.grade()
                    + " \"" + play.text() + "\"");
        }
        boolean changed = !hero(kit, hands.grip(), choice).equals(without);
        boolean played = play.grade() == SpellGrade.FULL || play.grade() == SpellGrade.PARTIAL;
        if (changed != played) {
            broken.add(where + ": answered " + play.grade() + ", hero changed=" + changed);
        }
        if (kind.text().isBlank() || play.text().isBlank()) {
            broken.add(where + ": says nothing");
        }
    }

    /** Whether the list said under which condition the item does less. */
    private static boolean namedCondition(ItemChoice choice, ItemListing listed, SpellGrade answered) {
        if (!listed.grade().isPlayed()) {
            return false;
        }
        return switch (choice.effects().getFirst()) {
            case ItemEffect.SetScore set -> answered == SpellGrade.NO_EFFECT && listed.text().contains("if theirs is lower by 2 or more");
            case ItemEffect.RaiseScore raise -> answered == SpellGrade.NO_EFFECT && listed.text().contains("is below 30");
            case ItemEffect.ArmorClass(var bonus, boolean unarmored) -> unarmored && answered == SpellGrade.NO_EFFECT
                    && listed.text().contains("while they wear no armor and carry no shield");
            case ItemEffect.BowDamage bows -> answered == SpellGrade.NO_EFFECT && listed.text().contains("Longbow or Shortbow");
            case ItemEffect.NoStrengthNeeded none -> answered == SpellGrade.NO_EFFECT
                    && listed.text().contains("if it changes the armor worn or the Speed");
            case ItemEffect.SpellAttack attack -> (answered == SpellGrade.NO_EFFECT || answered == SpellGrade.PARTIAL)
                    && listed.text().contains("a prepared spell or cantrip that has an attack roll");
            default -> false;
        };
    }

    /** A belt or gauntlets on a hero who fights with spells: played, and the list and the answer warn of what it does. */
    @ParameterizedTest
    @MethodSource("classes")
    void strengthFromAnItemIsGradedPartlyPlayedForAHeroWhoFightsWithSpells(String classSlug) {
        boolean withSpells = List.of("bard", "cleric", "druid", "sorcerer", "warlock", "wizard").contains(classSlug);
        ClassKit kit = ClassKit.load(source, classSlug, 5);
        ItemRules rules = kit.itemRules();
        for (String slug : List.of("gauntlets-of-ogre-power", "belt-of-giant-strength", "belt-of-giant-strength-storm")) {
            ItemShelf.Named named = new ItemShelf(items).find(slug).orElseThrow();
            ItemListing listed = rules.listing(named.item(), named.kind(), false);
            SpellGrade expected = withSpells ? SpellGrade.PARTIAL : SpellGrade.FULL;
            assertThat(listed).extracting(ItemListing::grade, one -> one.text().contains(COSTS_FIGHTS))
                    .as(slug).containsExactly(expected, withSpells);
            if (named.lacksItsKind()) {
                continue;
            }
            ItemChoice choice = new ItemChoice(named.item(), named.kind(), null, null);
            ItemPlay play = rules.play(choice, wearing(kit, Grip.standard(classSlug), choice));
            assertThat(play).extracting(ItemPlay::grade, one -> one.text().contains(COSTS_FIGHTS))
                    .as(slug).containsExactly(expected, withSpells);
        }
    }

    /** Where no hero of a class can have anything of an item, the list says so and does not leave it to the answer. */
    @ParameterizedTest
    @CsvSource({
        "paladin,wand-of-the-war-mage,NO_EFFECT", "ranger,wand-of-the-war-mage,NO_EFFECT", "wizard,wand-of-the-war-mage,FULL",
        "fighter,bracers-of-defense,NO_EFFECT", "monk,bracers-of-defense,FULL", "barbarian,bracers-of-defense,FULL",
        "monk,bracers-of-archery,NO_EFFECT", "wizard,bracers-of-archery,NO_EFFECT", "fighter,bracers-of-archery,FULL"})
    void theListSaysWhatNoHeroOfTheClassCanHaveAnythingOf(String classSlug, String slug, SpellGrade grade) {
        ItemRules rules = ClassKit.load(source, classSlug, 5).itemRules();
        assertThat(rules.listing(new ItemShelf(items).find(slug).orElseThrow().item(), null, false).grade()).isEqualTo(grade);
    }

    @Test
    void everyOneOfTheItemsIsAsked() {
        assertThat(items).hasSize(258);
    }
}
