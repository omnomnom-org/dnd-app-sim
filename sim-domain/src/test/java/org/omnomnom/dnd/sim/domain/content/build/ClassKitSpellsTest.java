package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;

/** The kit of a class and level with the spells a person chose. */
class ClassKitSpellsTest {

    private static final List<String> CLASSES = List.of("barbarian", "bard", "cleric", "druid", "fighter", "monk",
            "paladin", "ranger", "rogue", "sorcerer", "warlock", "wizard");
    private static final SpellPicks NOTHING = new SpellPicks(null, null, null);

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    /** Of the standard lists as they are today. */
    private static ClassKit kit(String classSlug, int level) {
        return kit(classSlug, level, HeroHabits.RULES_25);
    }

    private static ClassKit kit(String classSlug, int level, HeroHabits habits) {
        return ClassKit.load(source, classSlug, level, habits);
    }

    private static ClassKit choosing(ClassKit kit, List<String> cantrips, List<String> prepared, List<String> discoveries) {
        return kit.with(new HeroChoices(null, new SpellPicks(cantrips, prepared, discoveries)));
    }

    private static List<String> spells(ClassKit kit) {
        return kit.casterPackage().spells().stream().map(Spell::id).toList();
    }

    private static List<String> gishSpells(ClassKit kit) {
        return kit.gishSpellcasting().spells().stream().map(Spell::id).toList();
    }

    private static List<String> cantrips(ClassKit kit) {
        return kit.casterPackage().cantrips().stream().map(Spell::id).toList();
    }

    @Test
    void aHeroWhoChoosesNoSpellHasTheVeryPackageOfTheClassAndLevel() {
        for (String classSlug : CLASSES) {
            for (int level = 1; level <= 20; level++) {
                ClassKit kit = kit(classSlug, level);
                for (HeroChoices choices : List.of(new HeroChoices(null), new HeroChoices(null, NOTHING))) {
                    ClassKit own = kit.with(choices);
                    assertThat(own.casterPackage()).as("%s %d", classSlug, level).isSameAs(kit.casterPackage());
                    assertThat(own.gishSpellcasting()).isSameAs(kit.gishSpellcasting());
                }
            }
        }
    }

    @Test
    void theStandardListsAreAcceptedAndGiveTheStandardSpells() {
        for (HeroHabits habits : List.of(HeroHabits.RULES_25, HeroHabits.RULES_26)) {
            for (String classSlug : CLASSES) {
                for (int level = 1; level <= 20; level++) {
                    ClassKit kit = kit(classSlug, level, habits);
                    if (kit.spellRules().casts()) {
                        assertStandard(kit, classSlug + " " + level + (habits.higherSpells() ? " longer lists" : ""));
                    }
                }
            }
        }
    }

    private static void assertStandard(ClassKit kit, String hero) {
        SpellPicks standard = kit.spellRules().standard();
        assertThat(kit.spellRules().problems(standard)).as(hero).isEmpty();

        ClassKit own = kit.with(new HeroChoices(null, standard));
        if (kit.casterPackage() == null) {
            assertThat(own.gishSpellcasting()).as(hero).usingRecursiveComparison().ignoringFields("spells").isEqualTo(kit.gishSpellcasting());
            assertThat(standardOnly(own.gishSpellcasting().spells(), kit)).as(hero).isEqualTo(kit.gishSpellcasting().spells());
            return;
        }
        assertThat(standardOnly(own.casterPackage().spells(), kit)).as(hero).isEqualTo(kit.casterPackage().spells());
        assertThat(own.casterPackage().cantrips()).as(hero).isEqualTo(kit.casterPackage().cantrips());
        // Draconic Resilience is as good as Mage Armor, so the standard list leaves it out.
        boolean resilient = kit.casterPackage().unarmoredAcAbility() != null;
        assertThat(own.casterPackage().mageArmor()).as(hero).isEqualTo(kit.casterPackage().mageArmor() && !resilient);
    }

    private static List<Spell> standardOnly(List<Spell> spells, ClassKit kit) {
        Set<String> beside = onlyBesideNamedSpells(kit);
        return spells.stream().filter(spell -> !beside.contains(spell.id())).toList();
    }

    /**
     * The always prepared spells that the standard list leaves out: whoever names spells has them, whoever names none does
     * not. The longer lists leave out only the Life domain's Bless.
     */
    private static Set<String> onlyBesideNamedSpells(ClassKit kit) {
        int level = kit.spellRules().level();
        if (kit.habits().higherSpells()) {
            return kit.spellRules().classSlug().equals("cleric") && level >= 3 ? Set.of("bless") : Set.of();
        }
        return switch (kit.spellRules().classSlug()) {
            case "cleric" -> preparedForTheLifeDomain(level);
            case "paladin" -> level >= 17 ? Set.of("flame-strike") : Set.of();
            case "bard" -> level >= 20 ? Set.of("power-word-heal", "power-word-kill") : Set.of();
            default -> Set.of();
        };
    }

    private static Set<String> preparedForTheLifeDomain(int level) {
        Set<String> spells = new HashSet<>();
        if (level >= 3) {
            spells.add("bless");
        }
        if (level >= 5) {
            spells.add("mass-healing-word");
        }
        if (level >= 9) {
            spells.add("mass-cure-wounds");
        }
        return spells;
    }

    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "4; cure-wounds bless",
        "5; cure-wounds bless mass-healing-word",
        "9; cure-wounds bless mass-healing-word mass-cure-wounds",
    })
    void aLifeClericWhoChoosesPreparedSpellsHasTheMassHealsBesideThem(int level, String expected) {
        ClassKit picked = choosing(kit("cleric", level), null, List.of("cure-wounds"), null);
        assertThat(picked.casterPackage().spells()).extracting(Spell::id).containsExactlyInAnyOrder(expected.split(" "));
    }

    @Test
    void aBardWithTheWordsOfCreationWhoChoosesPreparedSpellsHasBothWordsBesideThem() {
        ClassKit picked = choosing(kit("bard", 20), null, List.of("healing-word"), null);
        // Bless and Haste are the Magical Discoveries, which they have when they name none.
        assertThat(picked.casterPackage().spells()).extracting(Spell::id)
                .containsExactlyInAnyOrder("healing-word", "bless", "haste", "power-word-heal", "power-word-kill");
    }

    @Test
    void aDevotionPaladinWhoChoosesPreparedSpellsHasFlameStrikeBesideThem() {
        assertThat(gishSpells(choosing(kit("paladin", 17), null, List.of("bless"), null))).containsExactlyInAnyOrder("bless", "flame-strike");
        assertThat(gishSpells(choosing(kit("paladin", 16), null, List.of("bless"), null))).containsExactly("bless");
        assertThat(gishSpells(kit("paladin", 17))).containsExactly("bless", "cure-wounds");
        ClassKit longer = kit("paladin", 17, HeroHabits.RULES_26);
        assertThat(gishSpells(longer)).containsExactly("bless", "cure-wounds", "flame-strike");
        assertThat(gishSpells(choosing(longer, null, List.of("bless"), null))).containsExactly("bless", "flame-strike");
    }

    @Test
    void aLifeClericWhoChoosesPreparedSpellsHasBlessAndCureWoundsBesideThem() {
        ClassKit cleric = kit("cleric", 3);

        assertThat(spells(choosing(cleric, null, List.of(), null))).containsExactly("cure-wounds", "bless");
        assertThat(spells(choosing(cleric, null, null, null))).isEqualTo(spells(cleric));
        assertThat(spells(choosing(cleric, List.of(), null, null))).isEqualTo(spells(cleric)).doesNotContain("bless");
    }

    @ParameterizedTest
    @CsvSource({"false, 6", "true, 7"})
    void aNamedListIsTheWholeListAndIsNotToppedUp(boolean longLists, int standardSpells) {
        ClassKit wizard = kit("wizard", 5, longLists ? HeroHabits.RULES_26 : HeroHabits.RULES_25);
        ClassKit own = choosing(wizard, null, List.of("shield"), null);

        assertThat(spells(own)).containsExactly("shield");
        assertThat(own.casterPackage().mageArmor()).isFalse();
        assertThat(cantrips(own)).isEqualTo(cantrips(wizard)).isNotEmpty();
        assertThat(spells(wizard)).hasSize(standardSpells);
        assertThat(wizard.casterPackage().mageArmor()).isTrue();
    }

    @Test
    void mageArmorIsCastOnlyWhereItIsAmongTheChosen() {
        ClassKit wizard = kit("wizard", 1);

        assertThat(choosing(wizard, null, List.of("mage-armor"), null).casterPackage())
                .extracting(CasterPackage::mageArmor, pkg -> pkg.spells().size())
                .containsExactly(true, 0);
        assertThat(choosing(wizard, null, List.of(), null).casterPackage().mageArmor()).isFalse();
    }

    @Test
    void magicalDiscoveriesReplaceTheStandardTwoAndTakeNoPlace() {
        ClassKit bard = kit("bard", 6);
        ClassKit own = choosing(bard, null, null, List.of("fireball", "shield"));

        assertThat(spells(own)).contains("fireball", "shield", "cure-wounds").doesNotContain("bless", "haste");
        assertThat(spells(choosing(bard, null, null, List.of()))).doesNotContain("bless", "haste").contains("cure-wounds");
        assertThat(cantrips(choosing(bard, null, null, List.of("fire-bolt")))).contains("fire-bolt", "vicious-mockery");
        assertThat(spells(bard)).contains("bless", "haste");
    }

    @Test
    void aWarlockKeepsTheFiendsSpellsAndItsOwnEldritchBlast() {
        ClassKit warlock = kit("warlock", 5);
        ClassKit own = choosing(warlock, List.of("eldritch-blast"), List.of(), null);

        assertThat(spells(own)).contains("fireball", "burning-hands", "scorching-ray").doesNotContain("hex");
        assertThat(own.casterPackage().cantrips()).isEqualTo(warlock.casterPackage().cantrips());
    }

    @Test
    void aPaladinKeepsDivineSmiteWithNoPreparedSpell() {
        ClassKit paladin = kit("paladin", 5);

        assertThat(choosing(paladin, null, List.of(), null).gishSpellcasting().spells()).isEmpty();
        assertThat(choosing(paladin, null, List.of(), null).alwaysPrepared()).isEqualTo(paladin.alwaysPrepared());
    }

    @Test
    void theRangerKeepsHuntersMarkAndGetsNoOtherSpellWithoutSlots() {
        ClassKit ranger = kit("ranger", 5);
        SpellcastingSpec own = choosing(ranger, null, List.of("cure-wounds"), null).gishSpellcasting();

        assertThat(own).isEqualTo(ranger.gishSpellcasting());
        assertThat(own.spells()).extracting(Spell::id).containsExactly("hunters-mark");
        // With its slots, which come with the longer lists, it casts what it is given.
        ClassKit slots = kit("ranger", 5, HeroHabits.RULES_26);
        assertThat(gishSpells(choosing(slots, null, List.of("cure-wounds"), null)))
                .containsExactly("hunters-mark", "cure-wounds");
    }

    /** What the package that gives the ranger its slots will find: nothing here names the ranger. */
    @Test
    void theSameRulesGiveASlotsOwnerItsChosenSpell() {
        ClassLevel of = new ClassLevel(source.classInfo("ranger"), "hunter", 5);
        SpellcastingSpec standard = kit("ranger", 5).gishSpellcasting();
        SpellcastingSpec withSlots = new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4)),
                standard.cantrips(), standard.spells(), false);

        SpellRules rules = SpellRules.of(source, of, null, withSlots, HeroHabits.STANDARD);

        assertThat(rules.played(new SpellPicks(null, List.of("cure-wounds"), null)).spells()).extracting(Spell::id)
                .containsExactly("hunters-mark", "cure-wounds");
    }

    /** A request that names spells for such a class is refused before; the rules themselves give it nothing. */
    @Test
    void aClassWithoutSpellsGetsNoneWhateverIsNamed() {
        ClassKit fighter = choosing(kit("fighter", 5), null, List.of("shield"), null);

        assertThat(fighter.casterPackage()).isNull();
        assertThat(fighter.gishSpellcasting()).isNull();
        assertThat(fighter.spellRules().played(new SpellPicks(null, List.of("shield"), null)).spells()).isEmpty();
    }

    @Test
    void choosingLeavesTheClasssOwnKitAsItWas() {
        ClassKit wizard = kit("wizard", 5);
        List<String> before = spells(wizard);
        ClassKit own = choosing(wizard, List.of(), List.of("burning-hands"), null);

        assertThat(spells(own)).containsExactly("burning-hands");
        assertThat(cantrips(own)).isEmpty();
        assertThat(spells(wizard)).isEqualTo(before);
        assertThat(spells(own.with(new HeroChoices(null)))).isEqualTo(before);
    }
}
