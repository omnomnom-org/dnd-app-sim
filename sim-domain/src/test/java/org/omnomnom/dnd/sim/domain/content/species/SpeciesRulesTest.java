package org.omnomnom.dnd.sim.domain.content.species;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/** What the traits of each species are to a hero: their grades and the sentences about them, by class and level. */
class SpeciesRulesTest {

    private static final SpeciesRules FIGHTER = new SpeciesRules("fighter", 5, false, false);
    private static final String BEAST = " In Beast form this trait rests.";

    private static SpeciesTrait trait(SpeciesRules rules, SpeciesOption option, String start) {
        return rules.of(new SpeciesChoice(option.species(), option), Optional.empty()).stream()
                .filter(trait -> trait.name().startsWith(start))
                .findFirst().orElseThrow();
    }

    private static SpeciesTrait trait(SpeciesRules rules, Species species, String start) {
        return rules.of(new SpeciesChoice(species, null), Optional.empty()).stream()
                .filter(trait -> trait.name().startsWith(start))
                .findFirst().orElseThrow();
    }

    private static List<String> names(Species species, SpeciesOption option) {
        return FIGHTER.listed(species, option).stream().map(SpeciesTrait::name).toList();
    }

    @Test
    void theTraitsStandInTheOrderOfTheSrdUnderTheirNamesWithTheOption() {
        assertThat(names(Species.DRAGONBORN, SpeciesOption.RED_DRAGON)).containsExactly(
                "Draconic Ancestry: Red", "Breath Weapon", "Damage Resistance", "Darkvision", "Draconic Flight");
        assertThat(names(Species.DWARF, null))
                .containsExactly("Darkvision", "Dwarven Resilience", "Dwarven Toughness", "Stonecunning");
        assertThat(names(Species.ELF, SpeciesOption.WOOD_ELF))
                .containsExactly("Darkvision", "Elven Lineage: Wood Elf", "Fey Ancestry", "Keen Senses", "Trance");
        assertThat(names(Species.GNOME, SpeciesOption.ROCK_GNOME))
                .containsExactly("Darkvision", "Gnomish Cunning", "Gnomish Lineage: Rock Gnome");
        assertThat(names(Species.GOLIATH, SpeciesOption.CLOUDS_JAUNT))
                .containsExactly("Giant Ancestry: Cloud's Jaunt", "Large Form", "Powerful Build");
        assertThat(names(Species.HALFLING, null))
                .containsExactly("Brave", "Halfling Nimbleness", "Luck", "Naturally Stealthy");
        assertThat(names(Species.HUMAN, null)).containsExactly("Resourceful", "Skillful", "Versatile");
        assertThat(names(Species.ORC, null)).containsExactly("Adrenaline Rush", "Darkvision", "Relentless Endurance");
        assertThat(names(Species.TIEFLING, SpeciesOption.INFERNAL))
                .containsExactly("Darkvision", "Fiendish Legacy: Infernal", "Otherworldly Presence");
    }

    @Test
    void aTraitThatDoesSomethingInAFightIsFullOrPartialAndTheRestAreNot() {
        assertThat(FIGHTER.listed(Species.DWARF, null)).extracting(SpeciesTrait::name, SpeciesTrait::grade).containsExactly(
                tuple("Darkvision", SpellGrade.NO_EFFECT), tuple("Dwarven Resilience", SpellGrade.FULL),
                tuple("Dwarven Toughness", SpellGrade.FULL), tuple("Stonecunning", SpellGrade.NO_EFFECT));
        assertThat(FIGHTER.listed(Species.HALFLING, null)).extracting(SpeciesTrait::grade).containsExactly(
                SpellGrade.FULL, SpellGrade.NOT_PLAYED, SpellGrade.FULL, SpellGrade.NOT_PLAYED);
        assertThat(FIGHTER.listed(Species.HUMAN, null)).extracting(SpeciesTrait::grade).containsExactly(
                SpellGrade.FULL, SpellGrade.NO_EFFECT, SpellGrade.NOT_PLAYED);
        assertThat(FIGHTER.listed(Species.ORC, null)).extracting(SpeciesTrait::grade).containsExactly(
                SpellGrade.FULL, SpellGrade.NO_EFFECT, SpellGrade.FULL);
    }

    @Test
    void cloudsJauntIsPlayedInPartBecauseItNeverLeadsAway() {
        SpeciesTrait ancestry = trait(FIGHTER, SpeciesOption.CLOUDS_JAUNT, "Giant Ancestry");

        assertThat(ancestry.grade()).isEqualTo(SpellGrade.PARTIAL);
        assertThat(ancestry.text())
                .contains("teleport up to 30 feet, 3 times a day", "could reach nobody by walking", "never use it to get away");
    }

    @Test
    void anOrcIsToldTheTemporaryHitPointsAndTheRushesOfItsLevel() {
        SpeciesTrait rush = trait(new SpeciesRules("fighter", 9, false, false), Species.ORC, "Adrenaline Rush");

        assertThat(rush.grade()).isEqualTo(SpellGrade.FULL);
        assertThat(rush.text()).contains("gain 4 Temporary Hit Points, 4 times between Short or Long Rests");
    }

    @ParameterizedTest
    @CsvSource({"STONES_ENDURANCE, Constitution modifier", "STORMS_THUNDER, 1d8 Thunder"})
    void theGiftsOfAReactionArePlayed(SpeciesOption gift, String said) {
        SpeciesTrait ancestry = trait(FIGHTER, gift, "Giant Ancestry");

        assertThat(ancestry.grade()).isEqualTo(SpellGrade.FULL);
        assertThat(ancestry.text()).contains(said);
    }

    /** The options that bring a spell which everybody casts, and the level from which they do. */
    private static final Map<SpeciesOption, Integer> CASTS_FROM =
            Map.of(SpeciesOption.HIGH_ELF, 5, SpeciesOption.CHTHONIC, 3, SpeciesOption.INFERNAL, 3);

    @ParameterizedTest
    @EnumSource(SpeciesOption.class)
    void everyOptionSaysAtEveryLevelWhetherItsHeroCastsASpell(SpeciesOption option) {
        SpeciesChoice choice = new SpeciesChoice(option.species(), option);
        int from = CASTS_FROM.getOrDefault(option, 21);

        for (int level = 1; level <= 20; level++) {
            assertThat(new SpeciesRules("fighter", level, false, false).castsASpell(choice))
                    .as("level %d", level)
                    .isEqualTo(level >= from);
        }
    }

    @ParameterizedTest
    @EnumSource(Species.class)
    void aSpeciesWithNothingToChooseBringsNoSpellToCast(Species species) {
        if (species.options().isEmpty()) {
            assertThat(new SpeciesRules("fighter", 20, false, false).castsASpell(new SpeciesChoice(species, null))).isFalse();
        }
    }

    @Test
    void theNumbersOfATextAreThoseOfTheLevel() {
        SpeciesRules low = new SpeciesRules("fighter", 1, false, false);
        SpeciesRules high = new SpeciesRules("fighter", 17, false, false);

        assertThat(trait(low, Species.DWARF, "Dwarven Toughness").text())
                .isEqualTo("Their Hit Point maximum is 1 higher at level 1.");
        assertThat(trait(high, Species.DWARF, "Dwarven Toughness").text())
                .isEqualTo("Their Hit Point maximum is 17 higher at level 17.");
        assertThat(trait(low, SpeciesOption.FIRES_BURN, "Giant Ancestry").text()).isEqualTo(
                "At their first hits of the day, with a weapon, an Unarmed Strike or a spell that attacks, they deal 1d10 Fire"
                        + " damage more, 2 times a day.");
        assertThat(trait(high, SpeciesOption.FIRES_BURN, "Giant Ancestry").text()).contains("6 times a day");
    }

    @Test
    void theGiftsOfAHitAreFullForACasterToo() {
        SpeciesRules wizard = new SpeciesRules("wizard", 5, true, true);

        for (SpeciesOption gift : List.of(SpeciesOption.FIRES_BURN, SpeciesOption.FROSTS_CHILL, SpeciesOption.HILLS_TUMBLE)) {
            SpeciesTrait ancestry = trait(wizard, gift, "Giant Ancestry");

            assertThat(ancestry.grade()).as(gift.title()).isEqualTo(SpellGrade.FULL);
            assertThat(ancestry.text()).as(gift.title()).contains("3 times a day");
        }
    }

    @Test
    void aHumanThatAttacksWithSpellsGetsNoNewRollForThem() {
        SpeciesTrait caster = trait(new SpeciesRules("wizard", 5, true, true), Species.HUMAN, "Resourceful");
        SpeciesTrait fighter = trait(FIGHTER, Species.HUMAN, "Resourceful");

        assertThat(caster.grade()).isEqualTo(SpellGrade.PARTIAL);
        assertThat(caster.text()).endsWith("Not an attack with a spell.");
        assertThat(fighter.grade()).isEqualTo(SpellGrade.FULL);
        assertThat(fighter.text()).contains("a weapon attack that misses as the last of their turn");
    }

    @ParameterizedTest
    @CsvSource({
        "1, FULL, Their Speed is 35 feet.",
        "3, PARTIAL, Their Speed of 35 feet is played. Longstrider is not.",
        "5, PARTIAL, Their Speed of 35 feet is played. Longstrider and Pass without Trace are not."})
    void aWoodElfGetsSpellsThatAreNotCast(int level, SpellGrade grade, String text) {
        SpeciesTrait lineage = trait(new SpeciesRules("fighter", level, false, false), SpeciesOption.WOOD_ELF, "Elven Lineage");

        assertThat(lineage.grade()).isEqualTo(grade);
        assertThat(lineage.text()).isEqualTo(text);
    }

    @ParameterizedTest
    @CsvSource({
        "DROW, 1, NO_EFFECT, 'Their lineage only makes light, and every fight is in bright light.'",
        "DROW, 3, NOT_PLAYED, Faerie Fire is not cast here.",
        "DROW, 5, NOT_PLAYED, Faerie Fire and Darkness are not cast here.",
        "HIGH_ELF, 1, NO_EFFECT, 'Their cantrip, Prestidigitation, does nothing in a fight.'",
        "HIGH_ELF, 5, PARTIAL, 'Their cantrip, Prestidigitation, does nothing in a fight. Once between Long Rests they cast Misty Step, never with a spell slot: with their Bonus Action"
                + " they teleport up to 30 feet on a turn on which they would attack with a weapon and could reach nobody by"
                + " walking, to where they then can, walking on from there if they need to. While friends of theirs stand, they wait"
                + " until one of them is beside an enemy, so in a party they seldom use it. They never use it to get away from"
                + " anybody. Detect Magic is not cast here.'"})
    void aDrowAndAHighElfByTheirSpells(SpeciesOption option, int level, SpellGrade grade, String text) {
        SpeciesTrait lineage = trait(new SpeciesRules("fighter", level, false, false), option, "Elven Lineage");

        assertThat(lineage.grade()).isEqualTo(grade);
        assertThat(lineage.text()).isEqualTo(text);
    }

    @ParameterizedTest
    @CsvSource({
        "ABYSSAL, 1, 'Their Resistance to Poison damage is played. They have Poison Spray. With no spells of their own they"
                + " would do less with it than with a weapon, so they do not cast it.'",
        "CHTHONIC, 3, 'Their Resistance to Necrotic damage is played. Before the first fight after a Long Rest they cast False"
                + " Life, never with a spell slot, and gain 2d4 plus 4 Temporary Hit Points. Chill Touch is not cast here.'",
        "INFERNAL, 1, 'Their Resistance to Fire damage is played. They have Fire Bolt. With no spells of their own they would"
                + " do less with it than with a weapon, so they do not cast it.'",
        "INFERNAL, 5, 'Their Resistance to Fire damage is played. Once between Long Rests they cast Hellish Rebuke, never with a"
                + " spell slot, at the first damage from a creature that they see within 60 feet and that Fire hurts. They have"
                + " Fire Bolt. With no spells of their own they would do less with it than with a weapon, so they do not cast it."
                + " Darkness is not cast here.'"})
    void aTieflingIsToldTheSpellsOfItsLegacyByItsLevel(SpeciesOption legacy, int level, String text) {
        SpeciesTrait trait = trait(new SpeciesRules("fighter", level, false, false), legacy, "Fiendish Legacy");

        assertThat(trait.grade()).isEqualTo(SpellGrade.PARTIAL);
        assertThat(trait.text()).isEqualTo(text);
    }

    private static final SpeciesRules WIZARD = new SpeciesRules("wizard", 5, true, true);

    private static final String KEPT_FOR_SHIELD =
            "They keep their Reaction for Shield while a spell slot is left, so they hardly ever come to it.";

    @ParameterizedTest
    @CsvSource({"1, true, FULL, false", "3, true, FULL, false", "4, true, PARTIAL, true", "17, true, PARTIAL, true",
        "4, false, FULL, false"})
    void stormsThunderIsSaidToBeSeldomUsedByWhoeverKeepsTheReactionForShield(int level, boolean shield, SpellGrade grade,
            boolean kept) {
        SpeciesTrait gift = trait(new SpeciesRules("wizard", level, true, shield), SpeciesOption.STORMS_THUNDER,
                "Giant Ancestry");

        assertThat(gift.grade()).isEqualTo(grade);
        assertThat(gift.text()).contains("1d8 Thunder").matches(text -> text.endsWith(KEPT_FOR_SHIELD) == kept);
    }

    @ParameterizedTest
    @CsvSource({"3, true, false", "4, true, true", "17, true, true", "4, false, false"})
    void theRebukeIsSaidToBeSeldomCastByWhoeverKeepsTheReactionForShield(int level, boolean shield, boolean kept) {
        SpeciesTrait legacy = trait(new SpeciesRules("wizard", level, true, shield), SpeciesOption.INFERNAL,
                "Fiendish Legacy");

        assertThat(legacy.grade()).isEqualTo(SpellGrade.PARTIAL);
        assertThat(legacy.text()).contains("cast Hellish Rebuke").matches(text -> text.contains(KEPT_FOR_SHIELD) == kept);
    }

    private static SpeciesChoice highElf(String slug, SpellGrade grade, String text) {
        return new SpeciesChoice(Species.ELF, SpeciesOption.HIGH_ELF)
                .withCantrip(new SpellEntry(slug, slug.equals("fire-bolt") ? "Fire Bolt" : "Ray of Frost", 0, Set.of("wizard"),
                        grade, text));
    }

    private static SpeciesTrait lineageOf(SpeciesRules rules, SpeciesChoice choice) {
        return rules.of(choice, Optional.empty()).stream()
                .filter(trait -> trait.name().startsWith("Elven Lineage"))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void aHighElfOfLowLevelIsAsWellPlayedAsTheirCantrip() {
        SpeciesRules low = new SpeciesRules("wizard", 1, true, true);

        SpeciesTrait bolt = lineageOf(low, highElf("fire-bolt", SpellGrade.FULL, "Deals its damage."));
        SpeciesTrait ray = lineageOf(low, highElf("ray-of-frost", SpellGrade.PARTIAL,
                "Deals its damage, but does not slow the target."));
        SpeciesTrait hand = lineageOf(low, highElf("fire-bolt", SpellGrade.NOT_PLAYED, "Not cast here."));

        assertThat(bolt.grade()).isEqualTo(SpellGrade.FULL);
        assertThat(bolt.text())
                .isEqualTo("They have Fire Bolt among their cantrips and cast it when it is worth the most.");
        assertThat(ray.grade()).isEqualTo(SpellGrade.PARTIAL);
        assertThat(ray.text()).isEqualTo("They have Ray of Frost among their cantrips and cast it when it is worth the most. It"
                + " deals its damage, but does not slow the target.");
        assertThat(hand.grade()).isEqualTo(SpellGrade.NOT_PLAYED);
        assertThat(hand.text()).isEqualTo("Their cantrip, Fire Bolt, is not cast here.");
    }

    @Test
    void aHighElfWithoutSpellsDoesNotCastAPlayedCantrip() {
        SpeciesChoice elf = highElf("fire-bolt", SpellGrade.FULL, "Deals its damage.");

        SpeciesTrait lineage = lineageOf(new SpeciesRules("fighter", 1, false, false), elf);

        assertThat(lineage.grade()).isEqualTo(SpellGrade.NOT_PLAYED);
        assertThat(lineage.text()).isEqualTo("They have Fire Bolt. With no spells of their own they would do less with it than"
                + " with a weapon, so they do not cast it.");
        assertThat(FIGHTER.cantripGrade(elf.cantrip())).isEqualTo(SpellGrade.NOT_PLAYED);
        assertThat(WIZARD.cantripGrade(elf.cantrip())).isEqualTo(SpellGrade.FULL);
        assertThat(FIGHTER.cantripGrade(SpeciesChoice.PRESTIDIGITATION)).isEqualTo(SpellGrade.NO_EFFECT);
    }

    @ParameterizedTest
    @CsvSource({"paladin", "ranger"})
    void aPaladinAndARangerCastTheSpellsThatACasterDoes(String classSlug) {
        SpeciesTrait legacy = trait(new SpeciesRules(classSlug, 1, false, false), SpeciesOption.INFERNAL, "Fiendish Legacy");

        assertThat(legacy.grade()).isEqualTo(SpellGrade.FULL);
        assertThat(legacy.text()).isEqualTo("Their Resistance to Fire damage is played. They have Fire Bolt among their"
                + " cantrips and cast it when it is worth the most.");
    }

    @ParameterizedTest
    @CsvSource({
        "ABYSSAL, 1, FULL, They have Poison Spray among their cantrips",
        "ABYSSAL, 3, PARTIAL, Ray of Sickness is not cast here.",
        "ABYSSAL, 5, PARTIAL, 'Once between Long Rests they can cast Hold Person without a spell slot and else with their spell"
                + " slots, when it is worth the most. Ray of Sickness is not cast here.'",
        "CHTHONIC, 1, PARTIAL, Chill Touch is not cast here.",
        "INFERNAL, 1, FULL, They have Fire Bolt among their cantrips",
        "INFERNAL, 5, PARTIAL, Darkness is not cast here."})
    void aCasterIsToldWhatItsLegacyCastsByItsLevel(SpeciesOption legacy, int level, SpellGrade grade, String said) {
        SpeciesTrait trait = trait(new SpeciesRules("wizard", level, true, true), legacy, "Fiendish Legacy");

        assertThat(trait.grade()).isEqualTo(grade);
        assertThat(trait.text()).contains(said);
    }

    @Test
    void aRangerCastsHoldPersonOnceAndWithNoSlot() {
        SpeciesTrait legacy = trait(new SpeciesRules("ranger", 5, false, false), SpeciesOption.ABYSSAL, "Fiendish Legacy");

        assertThat(legacy.text()).contains("can cast Hold Person without a spell slot, when it is worth the most.")
                .doesNotContain("with their spell slots");
    }

    @ParameterizedTest
    @CsvSource({
        "INFERNAL, fighter, 2, false", "INFERNAL, fighter, 3, true", "CHTHONIC, fighter, 2, false",
        "CHTHONIC, fighter, 3, true", "HIGH_ELF, fighter, 4, false", "HIGH_ELF, fighter, 5, true",
        "ABYSSAL, fighter, 20, false", "DROW, fighter, 20, false", "WOOD_ELF, fighter, 20, false"})
    void aHeroCountsAsCastingASpellOnceOneOfItsLineageIsReallyCast(
            SpeciesOption option, String classSlug, int level, boolean casts) {
        SpeciesRules rules = new SpeciesRules(classSlug, level, false, false);

        assertThat(rules.castsASpell(new SpeciesChoice(option.species(), option))).isEqualTo(casts);
    }

    @Test
    void aSpeciesWithoutAnOptionCastsNothing() {
        assertThat(WIZARD.castsASpell(new SpeciesChoice(Species.ORC, null))).isFalse();
    }

    @ParameterizedTest
    @CsvSource({"1, 2 times a day, 'plus 2, 1d10'", "5, 3 times a day, 'plus 3, 2d10'", "11, 4 times a day, 'plus 4, 3d10'",
        "17, 6 times a day, 'plus 6, 4d10'"})
    void aBreathWeaponIsPlayedWithTheDiceAndTheUsesOfItsLevel(int level, String uses, String dice) {
        SpeciesTrait breath = trait(new SpeciesRules("wizard", level, true, true), SpeciesOption.GOLD_DRAGON, "Breath Weapon");

        assertThat(breath.grade()).isEqualTo(SpellGrade.FULL);
        assertThat(breath.text()).contains(uses, dice + " Fire damage", "never give up a spell of level 1 or higher");
    }

    @Test
    void aTraitOfAHigherLevelIsListedAndNotYetHeld() {
        SpeciesRules four = new SpeciesRules("fighter", 4, false, false);
        SpeciesChoice dragonborn = new SpeciesChoice(Species.DRAGONBORN, SpeciesOption.GOLD_DRAGON);

        assertThat(four.listed(Species.DRAGONBORN, SpeciesOption.GOLD_DRAGON))
                .filteredOn(trait -> trait.name().equals("Draconic Flight"))
                .extracting(SpeciesTrait::fromLevel, SpeciesTrait::grade).containsExactly(tuple(5, SpellGrade.NOT_PLAYED));
        assertThat(four.of(dragonborn, Optional.empty())).extracting(SpeciesTrait::name).isNotEmpty()
                .doesNotContain("Draconic Flight");
        assertThat(FIGHTER.of(dragonborn, Optional.empty())).extracting(SpeciesTrait::name).contains("Draconic Flight");
    }

    @Test
    void whatStaysUnplayedSaysWhy() {
        assertThat(trait(FIGHTER, SpeciesOption.CLOUDS_JAUNT, "Large Form").text())
                .isEqualTo("Nobody grows here; it would only make them faster.");
        assertThat(trait(FIGHTER, SpeciesOption.GOLD_DRAGON, "Draconic Flight").text()).isEqualTo("Heroes do not fly here.");
    }

    @Test
    void versatileSaysWhichFeatItGave() {
        SpeciesChoice human = new SpeciesChoice(Species.HUMAN, null);

        assertThat(FIGHTER.of(human, Optional.of("Alert"))).filteredOn(trait -> trait.name().equals("Versatile"))
                .extracting(SpeciesTrait::grade, SpeciesTrait::text)
                .containsExactly(tuple(SpellGrade.FULL, "They have Alert from it."));
        assertThat(FIGHTER.of(human, Optional.empty())).filteredOn(trait -> trait.name().equals("Versatile"))
                .extracting(SpeciesTrait::grade, SpeciesTrait::text)
                .containsExactly(tuple(SpellGrade.NOT_PLAYED, "They get one Origin feat, and none is named."));
    }

    /** Every trait of every species, with every option. */
    private static Stream<SpeciesTrait> everyTrait(SpeciesRules rules) {
        return Stream.of(Species.values()).flatMap(species -> species.options().isEmpty()
                ? rules.listed(species, null).stream()
                : species.options().stream().flatMap(option -> rules.listed(species, option).stream()));
    }

    @ParameterizedTest
    @CsvSource({"druid, 2", "druid, 20"})
    void aDruidIsToldWhichTraitsRestInBeastForm(String classSlug, int level) {
        List<SpeciesTrait> all = everyTrait(new SpeciesRules(classSlug, level, true, false)).toList();

        assertThat(all).isNotEmpty().allSatisfy(trait -> {
            boolean rests = (trait.grade() == SpellGrade.FULL || trait.grade() == SpellGrade.PARTIAL)
                    && !trait.name().equals("Dwarven Toughness");
            assertThat(trait.text().endsWith(BEAST)).as(trait.name()).isEqualTo(rests);
        });
    }

    @Test
    void nobodyElseHearsOfBeastForm() {
        assertThat(everyTrait(new SpeciesRules("druid", 1, true, false)).map(SpeciesTrait::text)).isNotEmpty()
                .noneMatch(text -> text.contains("Beast form"));
        assertThat(everyTrait(FIGHTER).map(SpeciesTrait::text)).isNotEmpty().noneMatch(text -> text.contains("Beast form"));
    }

    @Test
    void aDruidOfTheLandWithNaturesWardIsImmuneToPoisonedAlready() {
        assertThat(trait(new SpeciesRules("druid", 9, true, false), Species.DWARF, "Dwarven Resilience").text())
                .contains("Advantage on saving throws to avoid or end the Poisoned condition");
        assertThat(trait(new SpeciesRules("druid", 10, true, false), Species.DWARF, "Dwarven Resilience").text()).isEqualTo(
                "They have Resistance to Poison damage. Their Nature's Ward already makes them immune to the Poisoned condition."
                        + BEAST);
    }

    @Test
    void everyTraitHasWholeSentences() {
        for (int level = 1; level <= 20; level++) {
            assertThat(everyTrait(new SpeciesRules("bard", level, true, false)).map(SpeciesTrait::text)).isNotEmpty()
                    .allMatch(text -> Character.isUpperCase(text.charAt(0)) && text.endsWith("."));
        }
    }

    @ParameterizedTest
    @EnumSource(Species.class)
    void aSpeciesTakesNoOptionOfAnother(Species species) {
        SpeciesOption wrong = species == Species.ELF ? SpeciesOption.ABYSSAL : SpeciesOption.DROW;

        assertThatThrownBy(() -> new SpeciesChoice(species, wrong)).isInstanceOf(IllegalArgumentException.class);
    }

    @ParameterizedTest
    @EnumSource(names = {"DRAGONBORN", "ELF", "GNOME", "GOLIATH", "TIEFLING"})
    void aSpeciesWithOptionsNeedsOne(Species species) {
        assertThatThrownBy(() -> new SpeciesChoice(species, null)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSpeciesAndItsOptionsAreFoundByTheirSlugs() {
        assertThat(Species.bySlug("goliath")).contains(Species.GOLIATH);
        assertThat(Species.bySlug("elv")).isEmpty();
        assertThat(SpeciesOption.bySlug("elven-lineage-wood-elf")).contains(SpeciesOption.WOOD_ELF);
        assertThat(SpeciesOption.bySlug("wood-elf")).isEmpty();
    }

    @Test
    void theOptionOfASpeciesWithNothingToChooseCannotBeAskedFor() {
        SpeciesChoice orc = new SpeciesChoice(Species.ORC, null);

        assertThat(new SpeciesChoice(Species.ELF, SpeciesOption.DROW).picked()).isEqualTo(SpeciesOption.DROW);
        assertThatThrownBy(orc::picked).isInstanceOf(IllegalStateException.class).hasMessage("nothing to choose for orc");
    }

    @Test
    void theTraitsAreNotListedForAnOptionOfAnotherSpeciesOrForNone() {
        assertThatThrownBy(() -> FIGHTER.listed(Species.ELF, null)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FIGHTER.listed(Species.ELF, SpeciesOption.INFERNAL)).isInstanceOf(IllegalArgumentException.class);
    }
}
