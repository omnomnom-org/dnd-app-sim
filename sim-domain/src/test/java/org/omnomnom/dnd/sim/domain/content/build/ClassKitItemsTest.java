package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.WornBonuses;
import org.omnomnom.dnd.sim.domain.content.equipment.Gear;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.content.item.ItemShelf;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/** What each magic item that is played does to a hero's numbers, worked out by hand. */
class ClassKitItemsTest {

    // Scores at creation: with no background named, the highest gets 2 more and the next 1, at level 1 too.
    private static final AbilityScores FIGHTER = AbilityScores.of(13, 13, 12, 10, 12, 8);
    private static final AbilityScores RANGER = AbilityScores.of(12, 13, 12, 8, 12, 10);
    private static final AbilityScores WIZARD = AbilityScores.of(8, 13, 12, 14, 12, 10);
    private static final AbilityScores SHEET = AbilityScores.of(15, 14, 14, 10, 12, 8);

    /** A level 1 fighter in scale mail (14 and 2 for Dexterity), with a longsword and javelins. */
    private static final String PLAIN_FIGHTER = "STR 15 DEX 14 CON 12 INT 10 WIS 12 CHA 8 | HP 11 | AC 16 | speed 30"
            + " | Longsword +4 1d8+2, Javelin +4 1d6+2 | saves +0 checks +0";

    private static SqliteContentSource source;
    private static ItemShelf shelf;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        shelf = new ItemShelf(source.items());
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static ItemChoice item(String slug, String on, String base) {
        ItemShelf.Named named = shelf.find(slug).orElseThrow();
        return new ItemChoice(named.item(), named.kind(), on, base);
    }

    private static ItemChoice item(String slug) {
        return item(slug, null, null);
    }

    private static ClassKit kit(String classSlug, int level, AbilityScores sheet, ItemChoice... items) {
        return ClassKit.load(source, classSlug, level)
                .with(new HeroChoices(sheet, null, null, null, new ItemChoices(List.of(items))));
    }

    /** A hero of a class that chooses its weapon, in the armor the kit gives, with a shield if an item is one. */
    private static Combatant martial(ClassKit kit, AbilityScores base, String weapon, ItemChoice... items) {
        boolean shield = Arrays.stream(items)
                .anyMatch(one -> one.effects().stream().anyMatch(ItemEffect.Shield.class::isInstance));
        WeaponInfo held = source.weapon(weapon);
        return kit.martial("hero", "H", Side.PARTY, new Cell(0, 0), base,
                new Loadout(held, false, kit.armorFor(base), shield, null));
    }

    private static String numbers(Combatant hero) {
        String scores = Arrays.stream(Ability.values())
                .map(ability -> ability.name() + " " + hero.abilities().get(ability))
                .collect(Collectors.joining(" "));
        String attacks = hero.attacks().stream()
                .map(attack -> attack.name() + " +" + attack.attackBonus() + " " + attack.damage().count() + "d"
                        + attack.damage().sides() + "+" + attack.damage().bonus())
                .collect(Collectors.joining(", "));
        WornBonuses worn = hero.spec().wornBonuses();
        return scores + " | HP " + hero.maxHp() + " | AC " + hero.ac() + " | speed " + hero.speedFt() + " | " + attacks
                + " | saves +" + worn.saves() + " checks +" + worn.checks();
    }

    private static String changed(String plain, String... replacements) {
        String result = plain;
        for (int i = 0; i < replacements.length; i += 2) {
            assertThat(result).contains(replacements[i]);
            result = result.replace(replacements[i], replacements[i + 1]);
        }
        return result;
    }

    private static Arguments row(String slug, String... replacements) {
        return Arguments.of(slug, replacements);
    }

    private static Arguments belt(String slug, int strength, int bonus) {
        return row(slug, "STR 15", "STR " + strength, "Longsword +4 1d8+2", "Longsword +" + (2 + bonus) + " 1d8+" + bonus,
                "Javelin +4 1d6+2", "Javelin +" + (2 + bonus) + " 1d6+" + bonus);
    }

    private static Stream<Arguments> onTheFighter() {
        return Stream.of(
                row("weapon-1", "Longsword +4 1d8+2", "Longsword +5 1d8+3"),
                row("weapon-2", "Longsword +4 1d8+2", "Longsword +6 1d8+4"),
                row("weapon-3", "Longsword +4 1d8+2", "Longsword +7 1d8+5"),
                row("armor-1", "AC 16", "AC 17"),
                row("armor-2", "AC 16", "AC 18"),
                row("armor-3", "AC 16", "AC 19"),
                row("shield-1", "AC 16", "AC 19"),
                row("shield-2", "AC 16", "AC 20"),
                row("shield-3", "AC 16", "AC 21"),
                row("cloak-of-protection", "AC 16", "AC 17", "saves +0", "saves +1"),
                row("ring-of-protection", "AC 16", "AC 17", "saves +0", "saves +1"),
                row("stone-of-good-luck", "saves +0 checks +0", "saves +1 checks +1"),
                belt("belt-of-giant-strength-hill", 21, 5),
                belt("belt-of-giant-strength-frost-or-stone", 23, 6),
                belt("belt-of-giant-strength-fire", 25, 7),
                belt("belt-of-giant-strength-cloud", 27, 8),
                belt("belt-of-giant-strength-storm", 29, 9),
                belt("gauntlets-of-ogre-power", 19, 4),
                row("amulet-of-health", "CON 12", "CON 19", "HP 11", "HP 14"),
                row("headband-of-intellect", "INT 10", "INT 19"),
                row("manual-of-gainful-exercise", "STR 15", "STR 17", "Longsword +4 1d8+2", "Longsword +5 1d8+3",
                        "Javelin +4 1d6+2", "Javelin +5 1d6+3"),
                row("manual-of-bodily-health", "CON 12", "CON 14", "HP 11", "HP 12"),
                row("manual-of-quickness-of-action", "DEX 14", "DEX 16"),
                row("tome-of-clear-thought", "INT 10", "INT 12"),
                row("tome-of-leadership-and-influence", "CHA 8", "CHA 10"),
                row("tome-of-understanding", "WIS 12", "WIS 14"),
                // The chain shirt would give 15 and chain mail 16: chain mail, and one more for the elven make.
                row("elven-chain", "AC 16", "AC 17"),
                // Studded leather 12 and 2 for Dexterity, and one more for the glamour: less than the scale mail.
                row("glamoured-studded-leather", "AC 16", "AC 15"));
    }

    @ParameterizedTest
    @MethodSource("onTheFighter")
    void anItemChangesTheNumbersItSaysAndNoOthers(String slug, String[] replacements) {
        assertThat(numbers(martial(kit("fighter", 1, null), FIGHTER, Gear.LONGSWORD))).isEqualTo(PLAIN_FIGHTER);
        ItemChoice choice = item(slug);
        assertThat(numbers(martial(kit("fighter", 1, null, choice), FIGHTER, Gear.LONGSWORD, choice)))
                .isEqualTo(changed(PLAIN_FIGHTER, replacements));
    }

    @Test
    void bracersOfArcheryAddToTheDamageOfABow() {
        String plain = numbers(martial(kit("ranger", 1, null), RANGER, Gear.LONGBOW));
        ItemChoice bracers = item("bracers-of-archery");
        assertThat(numbers(martial(kit("ranger", 1, null, bracers), RANGER, Gear.LONGBOW, bracers)))
                .isEqualTo(changed(plain, "Longbow +4 1d8+2", "Longbow +4 1d8+4"));
    }

    @Test
    void theArmorOfMithralAsksForNoStrength() {
        // Level 5, Strength 10: a breastplate gives 14; splint, 17, asks for Strength 15.
        AbilityScores weak = AbilityScores.of(10, 10, 14, 10, 12, 8);
        ItemChoice mithral = item("mithral-armor");
        Combatant plain = martial(kit("fighter", 5, weak), weak, Gear.LONGSWORD);
        Combatant hero = martial(kit("fighter", 5, weak, mithral), weak, Gear.LONGSWORD, mithral);
        assertThat(numbers(hero)).isEqualTo(changed(numbers(plain), "AC 14", "AC 17"));
        assertThat(hero.speedFt()).isEqualTo(30);
    }

    /** No spell of levels 6 to 9 that the engine plays rolls to hit yet, so the package is made by hand. */
    @Test
    void aSpellCastWithoutASlotCountsAsASpellWithAnAttackRoll() {
        CasterPackage warlock = CasterPackages.of(source, new ClassLevel(source.classInfo("warlock"), "fiend-patron", 17),
                HeroHabits.STANDARD);
        FreeCast arcanum = new FreeCast(SpellCatalog.SCORCHING_RAY, "warlock-mystic-arcanum");

        assertThat(ClassKit.holdsSpellAttack(warlock.with(
                new SpellRules.Played(List.of(), List.of(), false, List.of(arcanum))), null)).isTrue();
        assertThat(ClassKit.holdsSpellAttack(warlock.with(
                new SpellRules.Played(List.of(), List.of(), false, List.of())), null)).isFalse();
    }

    @Test
    void theWandOfTheWarMageAddsToTheAttackRollOfASpellAndNotToItsDifficulty() {
        Combatant plain = kit("wizard", 1, null).caster("hero", "H", Side.PARTY, new Cell(0, 0), WIZARD);
        for (int bonus = 1; bonus <= 3; bonus++) {
            Combatant hero = kit("wizard", 1, null, item("wand-of-the-war-mage-" + bonus))
                    .caster("hero", "H", Side.PARTY, new Cell(0, 0), WIZARD);
            assertThat(hero.spellAttackBonus()).isEqualTo(plain.spellAttackBonus() + bonus);
            assertThat(hero.spellSaveDc()).isEqualTo(plain.spellSaveDc());
            assertThat(numbers(hero)).isEqualTo(numbers(plain));
        }
        // 2 for proficiency and 3 for Intelligence 16.
        assertThat(plain.spellAttackBonus()).isEqualTo(5);
    }

    @Test
    void bracersOfDefenseAddTwoToTheArmorClassOfOneWhoWearsNoArmor() {
        Combatant plain = kit("wizard", 1, null).caster("hero", "H", Side.PARTY, new Cell(0, 0), WIZARD);
        Combatant hero = kit("wizard", 1, null, item("bracers-of-defense"))
                .caster("hero", "H", Side.PARTY, new Cell(0, 0), WIZARD);
        // Mage Armor is a spell and not armor: 13 and 2 for Dexterity, and 2 for the bracers.
        assertThat(plain.ac()).isEqualTo(15);
        assertThat(numbers(hero)).isEqualTo(changed(numbers(plain), "AC 15", "AC 17"));
    }

    @Test
    void aManualRaisesNoScorePast30() {
        HeroItems items = HeroItems.of(new ItemChoices(List.of(item("manual-of-gainful-exercise"))));

        assertThat(List.of(28, 29, 30))
                .map(strength -> items.raised(AbilityScores.of(strength, 10, 10, 10, 10, 10)).str())
                .containsExactly(30, 30, 30);
    }

    /** A barbarian without armor: 10, 2 for Dexterity and 1 for Constitution. */
    @Test
    void bracersOfDefenseDoNothingBesideAShield() {
        ItemChoice bracers = item("bracers-of-defense");
        ClassKit kit = kit("barbarian", 1, null, bracers);

        assertThat(List.of(false, true))
                .map(shield -> kit.martial("hero", "H", Side.PARTY, new Cell(0, 0), FIGHTER,
                        new Loadout(source.weapon(Gear.LONGSWORD), false, null, shield, null)).ac())
                .containsExactly(15, 15);
    }

    @Test
    void onlyAShieldPutsAShieldOnAHero() {
        List<ItemChoice> others = source.items().stream()
                .flatMap(one -> Stream.concat(Stream.of(one.slug()), one.play().kinds().stream().map(kind -> kind.slug())))
                .map(ClassKitItemsTest::item)
                .filter(choice -> choice.effects().stream().noneMatch(ItemEffect.Shield.class::isInstance))
                .toList();

        assertThat(others).hasSizeGreaterThan(250).allSatisfy(choice ->
                assertThat(HeroItems.of(new ItemChoices(List.of(choice))).protection().shield()).as(choice.slug()).isFalse());
    }

    /** What a level 1 fighter is told of each of its items; {@code base} is its scores before the background. */
    private static List<String> said(int strength, String... slugs) {
        ItemChoice[] items = Arrays.stream(slugs).map(ClassKitItemsTest::item).toArray(ItemChoice[]::new);
        ClassKit kit = kit("fighter", 1, null, items);
        Wearing wearing = kit.wearing(AbilityScores.of(strength, 13, 12, 10, 12, 8),
                new ClassKit.Held(source.weapon(Gear.LONGSWORD), false, null, false, false));
        return Arrays.stream(items)
                .map(one -> kit.itemRules().play(one, wearing))
                .map(play -> play.grade().code() + " " + play.text().substring(play.text().indexOf(':') + 2))
                .toList();
    }

    /** The background adds 2 to the Strength, which is the highest score. */
    private static Stream<Arguments> onOneScore() {
        String hill = "belt-of-giant-strength-hill";
        String gauntlets = "gauntlets-of-ogre-power";
        String manual = "manual-of-gainful-exercise";
        String higher = "no-effect another item sets Strength higher.";
        return Stream.of(
                // 17: the belt decides
                Arguments.of(15, List.of(gauntlets, "belt-of-giant-strength-storm"), List.of(higher, "full Strength 29.")),
                // 20: a 21 has the same modifier
                Arguments.of(18, List.of(hill),
                        List.of("no-effect Strength 21 instead of 20 changes no roll.")),
                Arguments.of(17, List.of(hill), List.of("full Strength 21.")),
                // 18, which the manual makes 20 and the belt 21 whatever the manual did
                Arguments.of(16, List.of(manual, hill), List.of(higher, "full Strength 21.")),
                // 19, which the manual makes 21: the belt finds it there
                Arguments.of(17, List.of(manual, hill),
                        List.of("full Strength +2, to 21.", "no-effect their Strength is 21 already.")),
                // 17, which the manual makes 19: the gauntlets find it there
                Arguments.of(15, List.of(manual, gauntlets),
                        List.of("full Strength +2, to 19.", "no-effect their Strength is 19 already.")));
    }

    @ParameterizedTest
    @MethodSource("onOneScore")
    void ofTwoItemsOnOneScoreOnlyTheOneThatDecidesIsPlayed(int strength, List<String> slugs, List<String> told) {
        assertThat(said(strength, slugs.toArray(String[]::new))).containsExactlyElementsOf(told);
    }

    /** Constitution 18 and 19 both give +4 Hit Points a level. */
    @Test
    void anAmuletThatMovesNoModifierDoesNothing() {
        ItemChoice amulet = item("amulet-of-health");
        ClassKit kit = kit("fighter", 1, AbilityScores.of(15, 14, 18, 10, 12, 8), amulet);
        Wearing wearing = kit.wearing(SHEET, new ClassKit.Held(source.weapon(Gear.LONGSWORD), false, null, false, false));

        assertThat(kit.itemRules().play(amulet, wearing))
                .extracting(ItemPlay::grade, ItemPlay::text)
                .containsExactly(SpellGrade.NO_EFFECT,
                        "Amulet of Health changes nothing for them: Constitution 19 instead of 18 changes no roll.");
    }

    // ---- the order of what raises and what sets a score ------------------------------------------

    @Test
    void aManualRaisesBeforeABeltSets() {
        // 18 with the background: the manual first gives 20 and the belt then 21; the other way round it would be 23.
        AbilityScores strong = AbilityScores.of(16, 13, 12, 10, 12, 8);
        ClassKit both = kit("fighter", 1, null, item("manual-of-gainful-exercise"), item("belt-of-giant-strength-hill"));
        assertThat(both.scores(strong).get(Ability.STR)).isEqualTo(21);
    }

    @Test
    void aBarbarianOfLevelTwentyAddsTheManualToTheStrengthItHas() {
        AbilityScores base = AbilityScores.of(15, 13, 14, 10, 12, 8);
        int own = kit("barbarian", 20, null).scores(base).get(Ability.STR);
        assertThat(own).isEqualTo(24);
        ClassKit manual = kit("barbarian", 20, null, item("manual-of-gainful-exercise"));
        // Over the 25 that Primal Champion stops at.
        assertThat(manual.scores(base).get(Ability.STR)).isEqualTo(26);
    }

    @Test
    void aStrengthOfTwentyNineIsNotCutToTwenty() {
        ClassKit storm = kit("barbarian", 20, null, item("belt-of-giant-strength-storm"));
        assertThat(storm.scores(FIGHTER).get(Ability.STR)).isEqualTo(29);
    }

    @Test
    void aSheetHasItsManualAlreadyAndItsBeltCounts() {
        ClassKit manual = kit("fighter", 5, SHEET, item("manual-of-gainful-exercise"));
        assertThat(manual.scores(FIGHTER).get(Ability.STR)).isEqualTo(15);
        ClassKit belt = kit("fighter", 5, SHEET, item("belt-of-giant-strength-hill"));
        assertThat(belt.scores(FIGHTER).get(Ability.STR)).isEqualTo(21);
    }

    // ---- what the items change about the armor ---------------------------------------------------

    @Test
    void aBeltPutsAFighterInPlate() {
        AbilityScores weak = AbilityScores.of(10, 10, 14, 10, 12, 8);
        assertThat(kit("fighter", 11, weak).armorFor(weak).name()).isNotEqualTo(Gear.PLATE_ARMOR);
        assertThat(kit("fighter", 11, weak, item("belt-of-giant-strength-hill")).armorFor(weak).name())
                .isEqualTo(Gear.PLATE_ARMOR);
    }

    @Test
    void aWizardInElvenChainCastsNoMageArmorAndKeepsTheSlot() {
        ItemChoice chain = item("elven-chain", null, Gear.CHAIN_SHIRT);
        Combatant plain = kit("wizard", 1, null).caster("hero", "H", Side.PARTY, new Cell(0, 0), WIZARD);
        Combatant hero = kit("wizard", 1, null, chain).caster("hero", "H", Side.PARTY, new Cell(0, 0), WIZARD);
        // A chain shirt is 13, with 2 for Dexterity, and 1 for the elven make.
        assertThat(hero.ac()).isEqualTo(16);
        assertThat(hero.slotCount(1)).isEqualTo(plain.slotCount(1) + 1);
    }

    @Test
    void aWarlockWhoWearsArmorHasNothingOfBracersOfDefense() {
        ClassKit plain = kit("warlock", 5, null);
        ItemChoice bracers = item("bracers-of-defense");
        ClassKit own = kit("warlock", 5, null, bracers);
        assertThat(own.caster("hero", "H", Side.PARTY, new Cell(0, 0), WIZARD).ac())
                .isEqualTo(plain.caster("hero", "H", Side.PARTY, new Cell(0, 0), WIZARD).ac());
    }

    @Test
    void aMonksArmorClassTakesTheBracers() {
        ItemChoice bracers = item("bracers-of-defense");
        Combatant plain = martial(kit("monk", 1, null), RANGER, Gear.SHORTSWORD);
        Combatant hero = martial(kit("monk", 1, null, bracers), RANGER, Gear.SHORTSWORD, bracers);
        assertThat(hero.ac()).isEqualTo(plain.ac() + 2);
    }

    // ---- the other weapons -----------------------------------------------------------------------

    @Test
    void aMagicWeaponOnTheMaceOfACleric() {
        AbilityScores wise = AbilityScores.of(14, 10, 14, 8, 15, 12);
        Combatant plain = kit("cleric", 1, null).caster("hero", "H", Side.PARTY, new Cell(0, 0), wise);
        Combatant hero = kit("cleric", 1, null, item("weapon-1"))
                .caster("hero", "H", Side.PARTY, new Cell(0, 0), wise);
        assertThat(numbers(hero)).isEqualTo(changed(numbers(plain), "Mace +4 1d6+2", "Mace +5 1d6+3"));
    }

    @Test
    void aMagicShieldOnADruid() {
        AbilityScores wise = AbilityScores.of(10, 14, 14, 8, 15, 12);
        Combatant plain = kit("druid", 1, null).caster("hero", "H", Side.PARTY, new Cell(0, 0), wise);
        Combatant hero = kit("druid", 1, null, item("shield-1"))
                .caster("hero", "H", Side.PARTY, new Cell(0, 0), wise);
        // The druid of the standard package carries none: 2 for a shield and 1 for its magic.
        assertThat(hero.ac()).isEqualTo(plain.ac() + 3);
    }

    @Test
    void aMagicWeaponOnTheSecondWeaponIsOnThatOne() {
        ItemChoice bow = item("weapon-1", ItemChoice.SECOND, null);
        ClassKit kit = kit("ranger", 1, null, bow);
        String plain = numbers(martial(kit("ranger", 1, null), RANGER, Gear.RAPIER));
        assertThat(numbers(martial(kit, RANGER, Gear.RAPIER, bow)))
                .isEqualTo(changed(plain, "Longbow +4 1d8+2", "Longbow +5 1d8+3"));
    }
}
