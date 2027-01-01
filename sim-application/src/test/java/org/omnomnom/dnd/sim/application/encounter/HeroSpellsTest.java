package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.content.ContentService;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.content.build.SpellList;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** A hero whose spells a person chose: the standard lists change nothing, and what was named is played or said not to be. */
class HeroSpellsTest {

    private static final String SHIELD = "shield";
    private static final String FIREBALL = "fireball";
    private static final String BLESS = "bless";
    private static final String CURE_WOUNDS = "cure-wounds";
    private static final String DIVINE_SMITE = "divine-smite";
    private static final String MAGE_ARMOR = "mage-armor";
    private static final String NOT_PLAYED = "not-played";

    /** Of the rules of 25, with their shorter standard lists and the slots that a caster did not pick by need. */
    static ContentCatalogs catalogs;
    /** Of the standard lists as they are today. */
    static ContentCatalogs longer;

    static SimulationExecutor executor;
    static EncounterService service;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source, HeroHabits.RULES_25);
            longer = ContentCatalogs.load(source, HeroHabits.RULES_26);
        }
        executor = new SimulationExecutor(1, 4);
        service = new EncounterService(catalogs, executor);
    }

    @AfterAll
    static void close() {
        executor.close();
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static PartyMemberSpec.Hero hero(int level, BuildClass c, SpellPicks picks) {
        List<PartyMemberSpec.SpellsChoice> spells = picks == null ? List.of() : List.of(new PartyMemberSpec.SpellsChoice(null, picks));
        return new PartyMemberSpec.Hero(null, null, level, null, null, GenomeInput.of(c), spells);
    }

    private static SpellPicks prepared(String... ids) {
        return new SpellPicks(null, List.of(ids), null);
    }

    private static HeroResolver.Resolved resolved(PartyMemberSpec.Hero spec) {
        return resolved(catalogs, spec);
    }

    private static HeroResolver.Resolved resolved(ContentCatalogs own, PartyMemberSpec.Hero spec) {
        return HeroResolver.resolve(spec, "hero", "party[0]", own.heroes(spec.level()).martial());
    }

    private static Combatant built(PartyMemberSpec.Hero spec) {
        return built(catalogs, spec);
    }

    private static Combatant built(ContentCatalogs own, PartyMemberSpec.Hero spec) {
        return resolved(own, spec).make().apply(new Cell(1, 1));
    }

    private static List<String> held(PartyMemberSpec.Hero spec) {
        return held(catalogs, spec);
    }

    /** The ids of everything the built hero casts. */
    private static List<String> held(ContentCatalogs own, PartyMemberSpec.Hero spec) {
        Combatant hero = built(own, spec);
        return Stream.concat(hero.cantrips().stream(), hero.spells().stream()).map(Spell::id).toList();
    }

    private static List<String> slugs() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            return source.spells().stream().map(SpellEntry::slug).sorted().toList();
        }
    }

    private static SpellPicks standard(int level, BuildClass c) {
        return standard(catalogs, level, c);
    }

    private static SpellPicks standard(ContentCatalogs own, int level, BuildClass c) {
        return own.heroes(level).martial().kitFor(c).spellRules().standard();
    }

    private static EncounterResult fight(List<? extends PartyMemberSpec> party) {
        return fight(service, party);
    }

    private static EncounterResult fight(EncounterService fights, List<? extends PartyMemberSpec> party) {
        return fights.simulate(new EncounterCommand(null, List.copyOf(party),
                List.of(new EncounterCommand.EnemyGroup("troll", 1)), null, null, 4, 11L, 30, true, 0));
    }

    private static HeroView.SpellEntry entry(PartyMemberSpec.Hero spec) {
        return resolved(spec).view().spells().get(0);
    }

    private static HeroView.Graded graded(PartyMemberSpec.Hero spec, String name) {
        return resolved(spec).view().fidelity().entries().stream()
                .filter(e -> e.name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    // ---- naming the standard lists ---------------------------------------------------------------

    static Stream<Arguments> casters() {
        return Stream.of(BuildClass.values())
                .filter(c -> catalogs().heroes(1).martial().kitFor(c).spellRules().casts())
                .flatMap(c -> IntStream.rangeClosed(1, 20)
                        .boxed()
                        .flatMap(level -> Stream.of(false, true).map(longLists -> Arguments.of(c, level, longLists))));
    }

    private static ContentCatalogs catalogs() {
        if (catalogs == null) {
            load();
        }
        return catalogs;
    }

    /**
     * The differences: what a feature always prepares and the standard lists do not hold, of the Life domain, of the
     * Oath of Devotion and of Words of Creation. The longer lists hold all of it but Bless.
     */
    private static List<String> alwaysPreparedBesideTheStandardList(BuildClass c, int level, boolean longLists) {
        if (c == BuildClass.CLERIC && level >= 3) {
            return longLists ? List.of(BLESS) : lifeDomainSpells(level);
        }
        if (longLists) {
            return List.of();
        }
        if (c == BuildClass.BARD && level == 20) {
            return List.of("power-word-heal", "power-word-kill");
        }
        return c == BuildClass.PALADIN && level >= 17 ? List.of("flame-strike") : List.of();
    }

    private static List<String> lifeDomainSpells(int level) {
        List<String> spells = new ArrayList<>(List.of(BLESS));
        if (level >= 5) {
            spells.add("mass-healing-word");
        }
        if (level >= 9) {
            spells.add("mass-cure-wounds");
        }
        return spells;
    }

    @ParameterizedTest
    @MethodSource("casters")
    void namingTheStandardListsGivesTheStandardHerosFight(BuildClass c, int level, boolean longLists) {
        ContentCatalogs own = longLists ? longer : catalogs;
        PartyMemberSpec.Hero named = hero(level, c, standard(own, level, c));
        PartyMemberSpec.Hero silent = hero(level, c, null);

        List<String> always = alwaysPreparedBesideTheStandardList(c, level, longLists);
        if (!always.isEmpty()) {
            List<String> both = new ArrayList<>(held(own, silent));
            both.addAll(always);
            assertThat(held(own, named)).containsExactlyInAnyOrderElementsOf(both);
            return;
        }
        EncounterService fights = new EncounterService(own, executor);
        EncounterResult chosen = fight(fights, List.of(named));
        EncounterResult plain = fight(fights, List.of(silent));

        assertThat(chosen.log().events()).isNotEmpty().isEqualTo(plain.log().events());
        assertThat(chosen.members().get(0).avgDamageDealt()).isEqualTo(plain.members().get(0).avgDamageDealt());
        assertThat(chosen.winRate()).isEqualTo(plain.winRate());
    }

    @Test
    void theOrderInWhichTheSpellsAreSentDoesNotChangeTheFight() {
        SpellPicks lists = standard(11, BuildClass.WIZARD);
        SpellPicks backwards = new SpellPicks(lists.cantrips().reversed(), lists.prepared().reversed(), null);

        assertThat(backwards.prepared()).isNotEqualTo(lists.prepared());
        assertThat(fight(List.of(hero(11, BuildClass.WIZARD, backwards))).log().events())
                .isNotEmpty()
                .isEqualTo(fight(List.of(hero(11, BuildClass.WIZARD, lists))).log().events());
    }

    @Test
    void anEntryThatNamesNoListChangesNothingAndSaysStandard() {
        PartyMemberSpec.Hero empty = hero(5, BuildClass.WIZARD, new SpellPicks(null, null, null));

        assertThat(fight(List.of(empty)).log().events())
                .isNotEmpty()
                .isEqualTo(fight(List.of(hero(5, BuildClass.WIZARD, null))).log().events());
        assertThat(resolved(empty).view().from().spells()).isEqualTo(HeroView.Source.STANDARD);
        assertThat(entry(empty).from().prepared()).isEqualTo(HeroView.Source.STANDARD);
        assertThat(entry(empty).prepared()).contains(MAGE_ARMOR);
    }

    // ---- what is named is what is played ---------------------------------------------------------

    @Test
    void aNamedListIsNotToppedUp() {
        PartyMemberSpec.Hero onlyShield = hero(5, BuildClass.WIZARD, prepared(SHIELD));
        Combatant hero = built(onlyShield);

        assertThat(hero.spells()).extracting(Spell::id).containsExactly(SHIELD);
        assertThat(hero.ac()).isLessThan(built(hero(5, BuildClass.WIZARD, null)).ac());
        assertThat(hero.cantrips()).extracting(Spell::id).containsExactlyElementsOf(standard(5, BuildClass.WIZARD).cantrips());
        assertThat(graded(onlyShield, "spells").text()).isEqualTo("Has 2 of 4 cantrips and 1 of 9 prepared spells; 3 of these 3 are played."
                + " Slots above level 1 stay unused.");
        assertThat(entry(onlyShield).prepared()).containsExactly(SHIELD);
        assertThat(entry(onlyShield).from().prepared()).isEqualTo(HeroView.Source.USER);
        assertThat(entry(onlyShield).from().cantrips()).isEqualTo(HeroView.Source.STANDARD);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "fire-bolt|fireball scorching-ray mage-armor|full",
        "fire-bolt|fireball magic-missile|partial",
        "|magic-missile|not-played",
    })
    void theLineForTheWholeSaysHowMuchIsPlayed(String cantrips, String named, String grade) {
        SpellPicks picks = new SpellPicks(cantrips == null ? List.of() : List.of(cantrips), List.of(named.split(" ")), null);

        assertThat(graded(hero(5, BuildClass.WIZARD, picks), "spells").grade()).isEqualTo(grade);
    }

    @Test
    void slotsAboveTheHighestSpellPlayedAreSaidToGoLower() {
        assertThat(graded(hero(9, BuildClass.WIZARD, prepared(FIREBALL)), "spells").text())
                .endsWith(" Slots above level 3 go to lower spells.");
        assertThat(graded(hero(5, BuildClass.WIZARD, prepared(FIREBALL)), "spells").text()).doesNotContain("Slots above").isNotEmpty();
    }

    /** Under the rules of 25 Shield was cast from level 1 slots only, so that beside it nothing took the higher ones. */
    @Test
    void slotsThatOnlyShieldCouldTakeAreSaidToStayUnused() {
        assertThat(graded(hero(9, BuildClass.WIZARD, prepared(SHIELD, MAGE_ARMOR)), "spells").text())
                .endsWith(" Slots above level 1 stay unused.");
        assertThat(graded(hero(9, BuildClass.WIZARD, prepared(SHIELD, "burning-hands")), "spells").text())
                .endsWith(" Slots above level 1 go to lower spells.");
    }

    /** A druid's land brings a cantrip beside those it chooses, which the answer names among what it always has. */
    @Test
    void theCantripOfTheDruidsLandIsSaidWhenItsSpellsAreChosen() {
        HeroView view = HeroResolver.resolve(hero(5, BuildClass.DRUID, prepared("moonbeam")), "hero", "party[0]",
                longer.heroes(5).martial()).view();

        assertThat(view.spells().getFirst().alwaysPrepared()).contains("fire-bolt", "fireball");
        assertThat(view.fidelity().entries())
                .filteredOn(e -> e.name().equals("fire-bolt"))
                .singleElement()
                .extracting(HeroView.Graded::from)
                .isEqualTo("standard");
    }

    @Test
    void shieldTakesTheHigherSlotsOfACasterThatPicksThemByNeed() {
        HeroView view = HeroResolver.resolve(hero(9, BuildClass.WIZARD, prepared(SHIELD, MAGE_ARMOR)), "hero", "party[0]",
                longer.heroes(9).martial()).view();

        assertThat(view.fidelity().entries())
                .filteredOn(e -> e.name().equals("spells"))
                .singleElement()
                .extracting(HeroView.Graded::text)
                .asString()
                .endsWith(" Slots above level 1 go to lower spells.");
    }

    @Test
    void divineSmiteNamedAtTheFirstLevelIsNotPlayedAndFromTheSecondItIs() {
        assertThat(graded(hero(1, BuildClass.PALADIN, prepared(DIVINE_SMITE)), DIVINE_SMITE).grade()).isEqualTo(NOT_PLAYED);
        assertThat(graded(hero(2, BuildClass.PALADIN, prepared()), DIVINE_SMITE))
                .extracting(HeroView.Graded::grade, HeroView.Graded::from)
                .containsExactly("full", "standard");
    }

    @Test
    void mageArmorThatWouldNotHelpIsSaidToHaveNoEffect() {
        assertThat(graded(hero(3, BuildClass.SORCERER, prepared(MAGE_ARMOR)), MAGE_ARMOR))
                .extracting(HeroView.Graded::grade, HeroView.Graded::text)
                .containsExactly("no-effect", "Changes nothing: the hero's Armor Class without it is at least as high.");
    }

    /** A bard's Studded Leather is worth less than Mage Armor would be: the armor is the reason, not the Armor Class. */
    @Test
    void mageArmorOfAHeroInArmorIsSaidToNeedNone() {
        PartyMemberSpec.Hero prepared = hero(10, BuildClass.BARD, prepared(MAGE_ARMOR));
        PartyMemberSpec.Hero discovered = hero(6, BuildClass.BARD, new SpellPicks(null, null, List.of(MAGE_ARMOR)));

        assertThat(List.of(prepared, discovered)).allSatisfy(bard -> assertThat(graded(bard, MAGE_ARMOR))
                .extracting(HeroView.Graded::grade, HeroView.Graded::text)
                .containsExactly("no-effect", "Not cast: it works only on someone without armor, and the hero wears some."));
    }

    /** As from a person's own sheet: neither the scores nor the spells drop out beside the other. */
    @Test
    void ownScoresAndChosenSpellsGoTogether() {
        AbilityScores own = new AbilityScores(8, 12, 13, 17, 10, 11);
        PartyMemberSpec.Hero sheet = new PartyMemberSpec.Hero(null, null, 5, null, own, GenomeInput.of(BuildClass.WIZARD),
                List.of(new PartyMemberSpec.SpellsChoice(null, prepared(FIREBALL, "burning-hands"))));

        assertThat(resolved(sheet).view().abilityScores()).isEqualTo(own);
        assertThat(resolved(sheet).view().from().abilityScores()).isEqualTo(HeroView.Source.USER);
        assertThat(entry(sheet).prepared()).containsExactlyInAnyOrder(FIREBALL, "burning-hands");
        assertThat(built(sheet).spells()).extracting(Spell::id).containsExactlyInAnyOrder(FIREBALL, "burning-hands");
        assertThat(built(sheet).spellSaveDc()).isEqualTo(8 + 3 + 3);
    }

    @Test
    void theRangersCureWoundsIsAcceptedNotPlayedAndChangesNothing() {
        PartyMemberSpec.Hero named = hero(5, BuildClass.RANGER, prepared(CURE_WOUNDS));

        assertThat(graded(named, CURE_WOUNDS))
                .extracting(HeroView.Graded::grade, HeroView.Graded::text)
                .containsExactly(NOT_PLAYED, "The simulator does not play the ranger's spell slots yet, so this spell is not cast.");
        assertThat(held(named)).isNotEmpty().containsExactlyElementsOf(held(hero(5, BuildClass.RANGER, null)));
        assertThat(fight(List.of(named)).log().events())
                .isNotEmpty()
                .isEqualTo(fight(List.of(hero(5, BuildClass.RANGER, null))).log().events());
    }

    // ---- what the catalog offers -----------------------------------------------------------------

    private static boolean accepted(int level, BuildClass c, SpellList list, String slug) {
        try {
            HeroSpellCheck.require(List.of(hero(level, c, alone(list, slug))), catalogs);
            return true;
        } catch (UnprocessableException refused) {
            return false;
        }
    }

    @Test
    void theCatalogOffersExactlyWhatARequestMayName() {
        ContentService content = new ContentService(catalogs);
        List<String> slugs = slugs();
        assertThat(slugs).hasSize(339);
        for (BuildClass c : BuildClass.values()) {
            for (int level = 1; level <= 20; level++) {
                List<ContentService.SpellView> offered = content.spells(c, level).spells();
                for (SpellList list : SpellList.values()) {
                    List<String> listed = offered.stream()
                            .filter(spell -> spell.usableIn().contains(list.code()))
                            .map(ContentService.SpellView::slug)
                            .sorted()
                            .toList();
                    int at = level;
                    assertThat(slugs.stream().filter(slug -> accepted(at, c, list, slug)).toList())
                            .as("%s %d %s", c, level, list)
                            .isEqualTo(listed);
                }
            }
        }
    }

    private static SpellPicks alone(SpellList list, String slug) {
        return switch (list) {
            case CANTRIPS -> new SpellPicks(List.of(slug), null, null);
            case PREPARED -> new SpellPicks(null, List.of(slug), null);
            case DISCOVERIES -> new SpellPicks(null, null, List.of(slug));
            case ARCANUM -> new SpellPicks(null, null, null, List.of(slug));
        };
    }

    /** Whoever picks from the list reads there what the answer will say of the spell. */
    @ParameterizedTest
    @EnumSource(BuildClass.class)
    void theCatalogPromisesNoMoreThanTheAnswerSays(BuildClass c) {
        ContentService content = new ContentService(catalogs);
        for (int level : new int[] {1, 2, 3, 6, 11, 20}) {
            for (ContentService.SpellView offered : content.spells(c, level).spells()) {
                for (SpellList list : SpellList.values()) {
                    if (offered.usableIn().contains(list.code())) {
                        HeroView.Graded answered = graded(hero(level, c, alone(list, offered.slug())), offered.slug());
                        assertThat(answered.grade()).as("%s %d %s", c, level, offered.slug()).isEqualTo(offered.grade().code());
                    }
                }
            }
        }
    }

    private static ContentService.SpellView offered(BuildClass c, int level, String slug) {
        return new ContentService(catalogs)
                .spells(c, level).spells().stream().filter(spell -> spell.slug().equals(slug)).findFirst().orElseThrow();
    }

    /** What no hero of the class and level casts, whatever it chooses. A row beside each says from when on it is another matter. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            RANGER   | 20 | cure-wounds  | not-played | The simulator does not play the ranger's spell slots yet, so this spell is not cast.
            RANGER   | 1  | hunters-mark | full       | Played by its rules.
            PALADIN  | 1  | divine-smite | not-played | The simulator casts it only from level 2, with Paladin's Smite.
            PALADIN  | 2  | divine-smite | full       | Played by its rules.
            BARD     | 6  | mage-armor   | no-effect  | Not cast: it works only on someone without armor, and the hero wears some.
            SORCERER | 2  | mage-armor   | full       | Played by its rules.
            SORCERER | 3  | mage-armor   | no-effect  | Changes nothing beside Draconic Resilience, unless Charisma is 15 or less.
            WIZARD   | 20 | mage-armor   | full       | Played by its rules.
            """)
    void theCatalogGradesASpellForTheClassAndLevel(BuildClass c, int level, String slug, String grade, String text) {
        assertThat(offered(c, level, slug)).extracting(spell -> spell.grade().code(), ContentService.SpellView::text)
                .containsExactly(grade, text);
    }

    /** The word on the sorcerer's Mage Armor names a Charisma: that is where it turns. */
    @ParameterizedTest
    @CsvSource({"15, full", "16, no-effect"})
    void mageArmorHelpsASorcererOfLittleCharisma(int cha, String grade) {
        AbilityScores own = new AbilityScores(8, 14, 14, 10, 10, cha);
        PartyMemberSpec.Hero sorcerer = new PartyMemberSpec.Hero(null, null, 5, null, own, GenomeInput.of(BuildClass.SORCERER),
                List.of(new PartyMemberSpec.SpellsChoice(null, prepared("mage-armor"))));
        assertThat(graded(sorcerer, "mage-armor").grade()).isEqualTo(grade);
    }

    // ---- refusals --------------------------------------------------------------------------------

    private static void assertRefused(List<PartyMemberSpec> party, String... codeAndPath) {
        List<org.assertj.core.groups.Tuple> expected = new ArrayList<>();
        for (String pair : codeAndPath) {
            String[] parts = pair.split("@");
            expected.add(tuple(parts[0], parts[1]));
        }
        assertThatThrownBy(() -> fight(party)).isInstanceOfSatisfying(UnprocessableException.class, e -> {
            assertThat(e.errors()).extracting(f -> f.code(), f -> f.field()).containsExactlyElementsOf(expected);
            assertThat(e.code()).isEqualTo(expected.get(0).toList().get(0));
        });
    }

    static Stream<Arguments> faults() {
        return Stream.of(
                Arguments.of(BuildClass.WIZARD, 5, prepared("nonsense"), "unknown-spell@party[0].spells[0].prepared[0]"),
                Arguments.of(BuildClass.WIZARD, 5, prepared(CURE_WOUNDS), "spell-not-on-list@party[0].spells[0].prepared[0]"),
                Arguments.of(BuildClass.WIZARD, 5, prepared("fire-bolt"), "wrong-spell-level@party[0].spells[0].prepared[0]"),
                Arguments.of(BuildClass.WIZARD, 3, prepared(SHIELD, FIREBALL),
                        "spell-level-too-high@party[0].spells[0].prepared[1]"),
                Arguments.of(BuildClass.WIZARD, 5, new SpellPicks(List.of("fire-bolt", "fire-bolt"), null, null),
                        "duplicate-spell@party[0].spells[0].cantrips[1]"),
                Arguments.of(BuildClass.PALADIN, 5, new SpellPicks(List.of("fire-bolt"), null, null),
                        "too-many-spells@party[0].spells[0].cantrips"),
                Arguments.of(BuildClass.BARD, 5, new SpellPicks(null, null, List.of(FIREBALL)),
                        "discoveries-not-available@party[0].spells[0].magicalDiscoveries"),
                Arguments.of(BuildClass.FIGHTER, 5, prepared(SHIELD), "class-has-no-spells@party[0].spells[0]"),
                Arguments.of(BuildClass.WARLOCK, 10, new SpellPicks(null, null, null, List.of("eyebite")),
                        "arcanum-not-available@party[0].spells[0].mysticArcanum"),
                Arguments.of(BuildClass.WARLOCK, 11, new SpellPicks(null, null, null, List.of("eyebite", "circle-of-death")),
                        "too-many-spells@party[0].spells[0].mysticArcanum"),
                Arguments.of(BuildClass.WARLOCK, 11, new SpellPicks(null, null, null, List.of("finger-of-death")),
                        "spell-level-too-high@party[0].spells[0].mysticArcanum[0]"));
    }

    @ParameterizedTest
    @MethodSource("faults")
    void aListThatCannotBePlayedIsRefusedWithItsCodeAndPath(BuildClass c, int level, SpellPicks picks, String expected) {
        assertRefused(List.of(hero(level, c, picks)), expected);
    }

    @Test
    void anEntryForAnotherClassOrASecondOneForTheSameIsRefused() {
        PartyMemberSpec.Hero other = new PartyMemberSpec.Hero(null, null, 5, null, null, GenomeInput.of(BuildClass.WIZARD),
                List.of(new PartyMemberSpec.SpellsChoice(BuildClass.BARD, prepared(SHIELD))));
        PartyMemberSpec.Hero twice = new PartyMemberSpec.Hero(null, null, 5, null, null, GenomeInput.of(BuildClass.WIZARD),
                List.of(new PartyMemberSpec.SpellsChoice(BuildClass.WIZARD, prepared(SHIELD)),
                        new PartyMemberSpec.SpellsChoice(null, prepared(FIREBALL))));

        assertRefused(List.of(other), "class-not-of-hero@party[0].spells[0].class");
        assertRefused(List.of(twice), "duplicate-class@party[0].spells[1]");
    }

    @Test
    void everyFaultOfTheWholePartyIsNamedAtOnceAndNoMoreThanTen() {
        List<PartyMemberSpec> two = List.of(hero(5, BuildClass.WIZARD, prepared("nonsense")),
                hero(5, BuildClass.CLERIC, prepared(SHIELD)));
        assertRefused(two, "unknown-spell@party[0].spells[0].prepared[0]", "spell-not-on-list@party[1].spells[0].prepared[0]");

        List<String> many = java.util.stream.IntStream.range(0, 14).mapToObj(i -> "nonsense-" + i).toList();
        assertThatThrownBy(() -> fight(List.of(hero(5, BuildClass.WIZARD, new SpellPicks(null, many, null)))))
                .isInstanceOfSatisfying(UnprocessableException.class, e -> assertThat(e.errors()).hasSize(10));
    }
}
