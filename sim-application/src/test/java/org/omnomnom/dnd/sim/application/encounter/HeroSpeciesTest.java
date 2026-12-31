package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.List;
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
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** A hero with a species: what is refused, what the answer says, and that the fight is played from the seed. */
class HeroSpeciesTest {

    private static final String SPECIES = "party[0].species.species";
    private static final String OPTION = "party[0].species.option";
    private static final String FEAT = "party[0].feats[0]";
    private static final String TRAIT = "trait";
    private static final String VERSATILE = "Versatile";
    private static final String FIRES_BURN = "giant-ancestry-fires-burn";
    private static final String THROWER = "dwarven-thrower";

    private static ContentCatalogs catalogs;
    private static SimulationExecutor executor;
    private static EncounterService service;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source);
        }
        executor = new SimulationExecutor(1, 4);
        service = new EncounterService(catalogs, executor);
    }

    @AfterAll
    static void close() {
        executor.close();
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static PartyMemberSpec.SpeciesPick pick(String species, String option) {
        return new PartyMemberSpec.SpeciesPick(species, option);
    }

    private static PartyMemberSpec.FeatPick feat(String feat, String from) {
        return new PartyMemberSpec.FeatPick(feat, from, null, null, List.of(), null, null);
    }

    private static PartyMemberSpec.Hero hero(int level, BuildClass c, Role role, PartyMemberSpec.SpeciesPick species,
            List<PartyMemberSpec.FeatPick> feats, List<String> items) {
        return new PartyMemberSpec.Hero(null, null, level, role, null, GenomeInput.of(c), List.of(), null, feats, null,
                items.stream().map(slug -> new PartyMemberSpec.ItemPick(slug, null, null)).toList(), species);
    }

    private static PartyMemberSpec.Hero hero(int level, BuildClass c, String species, String option,
            PartyMemberSpec.FeatPick... feats) {
        return hero(level, c, null, species == null ? null : pick(species, option), List.of(feats), List.of());
    }

    private static EncounterResult fights(int runs, PartyMemberSpec... party) {
        return service.simulate(new EncounterCommand(null, List.of(party),
                List.of(new EncounterCommand.EnemyGroup("troll", 1)), null, null, runs, 11L, 30, true, 0));
    }

    private static HeroView view(PartyMemberSpec.Hero spec) {
        return HeroResolver.resolve(spec, "hero", "party[0]", catalogs.heroes(spec.level()).martial()).view();
    }

    private static List<FieldError> refusal(PartyMemberSpec... party) {
        return catchThrowableOfType(UnprocessableException.class, () -> fights(1, party)).errors();
    }

    private static List<HeroView.Graded> traits(HeroView view) {
        return view.fidelity().entries().stream().filter(entry -> TRAIT.equals(entry.of())).toList();
    }

    // ---- what is refused -----------------------------------------------------------------------

    static Stream<Arguments> refused() {
        return Stream.of(
                Arguments.of("elv", null, "unknown-species", SPECIES, "there is no species \"elv\" here; it is one of"
                        + " dragonborn, dwarf, elf, gnome, goliath, halfling, human, orc, tiefling"),
                Arguments.of("elf", null, "species-option-missing", OPTION,
                        "an elf has a lineage: name elven-lineage-drow, elven-lineage-high-elf or elven-lineage-wood-elf"),
                Arguments.of("gnome", null, "species-option-missing", OPTION,
                        "a gnome has a lineage: name gnomish-lineage-forest-gnome or gnomish-lineage-rock-gnome"),
                Arguments.of("goliath", null, "species-option-missing", OPTION, "a goliath has a giant ancestry: name "
                        + "giant-ancestry-clouds-jaunt, giant-ancestry-fires-burn, giant-ancestry-frosts-chill, "
                        + "giant-ancestry-hills-tumble, giant-ancestry-stones-endurance or giant-ancestry-storms-thunder"),
                Arguments.of("tiefling", null, "species-option-missing", OPTION, "a tiefling has a legacy: name "
                        + "fiendish-legacy-abyssal, fiendish-legacy-chthonic or fiendish-legacy-infernal"),
                Arguments.of("elf", FIRES_BURN, "species-option-unknown", OPTION, "an elf has no option \"" + FIRES_BURN
                        + "\"; name elven-lineage-drow, elven-lineage-high-elf or elven-lineage-wood-elf"),
                Arguments.of("orc", "elven-lineage-drow", "species-option-unknown", OPTION,
                        "an orc has nothing to choose: leave option out"),
                Arguments.of("dwarf", "red", "species-option-unknown", OPTION,
                        "a dwarf has nothing to choose: leave option out"));
    }

    @ParameterizedTest
    @MethodSource("refused")
    void aSpeciesThatCannotBeReadIsRefusedWithWhatToSendInstead(
            String species, String option, String code, String field, String text) {
        assertThat(refusal(hero(5, BuildClass.FIGHTER, species, option)))
                .extracting(FieldError::code, FieldError::field, FieldError::message)
                .containsExactly(tuple(code, field, text));
    }

    @Test
    void anAncestryIsMissingForADragonborn() {
        assertThat(refusal(hero(5, BuildClass.FIGHTER, "dragonborn", null)))
                .extracting(FieldError::message)
                .singleElement()
                .asString()
                .startsWith("a dragonborn has an ancestry: name draconic-ancestor-black, ")
                .endsWith(" or draconic-ancestor-white");
    }

    static Stream<Arguments> featsRefused() {
        PartyMemberSpec.SpeciesPick human = pick("human", null);
        String only = "only a human gets a feat from their species";
        return Stream.of(
                Arguments.of(null, List.of(feat("alert", "species")), "feat-not-for-slot", FEAT + ".feat", only),
                Arguments.of(pick("dwarf", null), List.of(feat("alert", "species")), "feat-not-for-slot", FEAT + ".feat",
                        only),
                Arguments.of(human, List.of(new PartyMemberSpec.FeatPick(
                        "grappler", "species", null, null, List.of("str"), null, null)), "feat-not-for-slot", FEAT + ".feat",
                        "Grappler is no Origin feat: Versatile gives Alert, Magic Initiate, Savage Attacker or Skilled"),
                Arguments.of(human, List.of(feat("alert", "species"), feat("skilled", "species")), "slot-taken",
                        "party[0].feats[1]", "Versatile gives one feat, and Alert is named for it already"),
                Arguments.of(human, List.of(feat("alert", "other"), feat("alert", "species")), "feat-twice",
                        "party[0].feats[1].feat", "Alert can be taken only once, and it is named twice"),
                Arguments.of(human,
                        List.of(new PartyMemberSpec.FeatPick("alert", "species", 4, null, List.of(), null, null)),
                        "no-such-slot", FEAT + ".level", "only a feat from class has a level; leave level out"),
                Arguments.of(human, List.of(feat("alert", "kin")), "feat-source", FEAT + ".from",
                        "from is class, background, species or other"));
    }

    @ParameterizedTest
    @MethodSource("featsRefused")
    void theFeatOfASpeciesIsOneOriginFeatOfAHuman(PartyMemberSpec.SpeciesPick species,
            List<PartyMemberSpec.FeatPick> feats, String code, String field, String text) {
        assertThat(refusal(hero(5, BuildClass.FIGHTER, null, species, feats, List.of())))
                .extracting(FieldError::code, FieldError::field, FieldError::message)
                .containsExactly(tuple(code, field, text));
    }

    /** One fault is told once: a feat from a species nobody knows is not judged by that species. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "humn  |                      | unknown-species",
        "human | elven-lineage-drow   | species-option-unknown",
    })
    void theFeatOfAWrongSpeciesIsNotFaultedForItToo(String species, String option, String code) {
        assertThat(refusal(hero(5, BuildClass.FIGHTER, species, option, feat("alert", "species"))))
                .extracting(FieldError::code)
                .containsExactly(code);
    }

    @Test
    void everythingWrongWithThePartyIsNamedAtOnce() {
        PartyMemberSpec.Hero elf = hero(5, BuildClass.FIGHTER, "elf", null, feat("alert", "species"));
        PartyMemberSpec.Hero other = hero(5, BuildClass.WIZARD, null, pick("elv", null), List.of(), List.of("wepon-1"));

        assertThat(refusal(elf, other))
                .extracting(FieldError::code, FieldError::field)
                .containsExactly(
                        tuple("species-option-missing", OPTION),
                        tuple("feat-not-for-slot", FEAT + ".feat"),
                        tuple("unknown-species", "party[1].species.species"),
                        tuple("unknown-item", "party[1].items[0].item"));
    }

    @Test
    void aRefusalNamesAtMostTenFaults() {
        PartyMemberSpec[] party = Stream.generate(() -> hero(5, BuildClass.FIGHTER, "elv", null))
                .limit(12)
                .toArray(PartyMemberSpec[]::new);

        assertThat(refusal(party)).hasSize(10);
    }

    // ---- what the answer says ------------------------------------------------------------------

    @Test
    void theAnswerNamesTheSpeciesAndCountsItInTheHeroNumbers() {
        HeroView bare = view(hero(5, BuildClass.FIGHTER, null, null));
        HeroView goliath = view(hero(5, BuildClass.FIGHTER, "goliath", FIRES_BURN));
        HeroView dwarf = view(hero(5, BuildClass.FIGHTER, "dwarf", null));

        assertThat(goliath.species())
                .isEqualTo(new HeroView.SpeciesEntry("goliath", "Goliath", FIRES_BURN, "Fire's Burn"));
        assertThat(dwarf.species()).isEqualTo(new HeroView.SpeciesEntry("dwarf", "Dwarf", null, null));
        assertThat(goliath.from().species()).isEqualTo(HeroView.Source.USER);
        assertThat(goliath.speedFt()).isEqualTo(bare.speedFt() + 5);
        assertThat(dwarf.maxHp()).isEqualTo(bare.maxHp() + 5);
        assertThat(bare.species()).isNull();
        assertThat(bare.from().species()).isNull();
        assertThat(traits(bare)).isEmpty();
    }

    /** What the answer says is what the hero on the map has. */
    @Test
    void theFightIsFoughtWithTheSpecies() {
        EncounterResult.MemberStats bare = fights(4, hero(5, BuildClass.FIGHTER, null, null)).members().getFirst();
        EncounterResult.MemberStats dwarf = fights(4, hero(5, BuildClass.FIGHTER, "dwarf", null)).members().getFirst();

        assertThat(dwarf.hero().maxHp()).isEqualTo(bare.hero().maxHp() + 5);
        assertThat(dwarf.hero().species().species()).isEqualTo("dwarf");
    }

    @Test
    void everyTraitHasAnEntryAlsoOneThatDoesNothing() {
        assertThat(traits(view(hero(5, BuildClass.FIGHTER, "elf", "elven-lineage-wood-elf"))))
                .extracting(HeroView.Graded::name, HeroView.Graded::from, HeroView.Graded::grade)
                .containsExactly(
                        tuple("Darkvision", "user", "no-effect"),
                        tuple("Elven Lineage: Wood Elf", "user", "partial"),
                        tuple("Fey Ancestry", "user", "full"),
                        tuple("Keen Senses", "user", "no-effect"),
                        tuple("Trance", "user", "no-effect"));
    }

    @Test
    void aHumanIsToldWhatTheirFeatIs() {
        HeroView none = view(hero(5, BuildClass.FIGHTER, "human", null));
        HeroView alert = view(hero(5, BuildClass.FIGHTER, "human", null, feat("alert", "species")));

        assertThat(traits(none))
                .filteredOn(entry -> VERSATILE.equals(entry.name()))
                .extracting(HeroView.Graded::grade, HeroView.Graded::text)
                .containsExactly(tuple("not-played", "They get one Origin feat, and none is named."));
        assertThat(traits(alert))
                .filteredOn(entry -> VERSATILE.equals(entry.name()))
                .extracting(HeroView.Graded::grade, HeroView.Graded::text)
                .containsExactly(tuple("full", "They have Alert from it."));
        assertThat(alert.feats())
                .filteredOn(entry -> "species".equals(entry.from()))
                .extracting(HeroView.FeatEntry::feat, HeroView.FeatEntry::chosenBy)
                .containsExactly(tuple("alert", HeroView.Source.USER));
        assertThat(alert.fidelity().entries())
                .filteredOn(entry -> "feat".equals(entry.of()))
                .extracting(HeroView.Graded::from)
                .containsExactly("species");
    }

    /** The feat of Versatile is a feat like any other in the fight: here an Alert, which adds to Initiative. */
    @Test
    void theFeatOfVersatileIsPlayed() {
        EncounterResult with = fights(1, hero(5, BuildClass.FIGHTER, "human", null, feat("alert", "species")));
        EncounterResult other = fights(1, hero(5, BuildClass.FIGHTER, "human", null, feat("alert", "other")));
        EncounterResult without = fights(1, hero(5, BuildClass.FIGHTER, "human", null));

        assertThat(with.log().events()).isNotEmpty().isEqualTo(other.log().events()).isNotEqualTo(without.log().events());
    }

    @Test
    void traitsStandAfterFeatsAndItemsAndBeforeSpells() {
        PartyMemberSpec.Hero all = new PartyMemberSpec.Hero(null, null, 5, null, null, GenomeInput.of(BuildClass.WIZARD),
                List.of(new PartyMemberSpec.SpellsChoice(null,
                        new org.omnomnom.dnd.sim.domain.content.build.SpellPicks(null, List.of("detect-magic"), null))),
                null, List.of(feat("alert", "species")), null,
                List.of(new PartyMemberSpec.ItemPick("cloak-of-protection", null, null)), pick("human", null));

        assertThat(view(all).fidelity().entries())
                .extracting(HeroView.Graded::of)
                .filteredOn(of -> !"feature".equals(of))
                .containsExactly("feat", "item", TRAIT, TRAIT, TRAIT, "spell", "spell");
    }

    /** A trait is never a big thing missing, so a species never makes a hero worse than partly played. */
    @ParameterizedTest
    @EnumSource(BuildClass.class)
    void aSpeciesNeverChangesWhatIsSaidToBeMissingMost(BuildClass c) {
        HeroView bare = view(hero(5, c, null, null));
        for (Species species : Species.values()) {
            for (SpeciesOption option : optionsOf(species)) {
                HeroView with = view(hero(5, c, species.code(), option == null ? null : option.code()));
                boolean misses = traits(with).stream()
                        .anyMatch(entry -> "partial".equals(entry.grade()) || "not-played".equals(entry.grade()));
                if (!"full".equals(bare.fidelity().tier())) {
                    assertThat(with.fidelity().text()).as(species.code()).isEqualTo(bare.fidelity().text());
                }
                assertThat(with.fidelity().tier()).as(species.code())
                        .isEqualTo("full".equals(bare.fidelity().tier()) && misses ? "partial" : bare.fidelity().tier());
            }
        }
    }

    /** A monk of level 1 has no gap of its own, so that what a trait misses is all there is to say. */
    @Test
    void aTraitThatIsNotPlayedMakesAWholeHeroPartial() {
        HeroView bare = view(hero(1, BuildClass.MONK, null, null));
        HeroView halfling = view(hero(1, BuildClass.MONK, "halfling", null));
        HeroView dwarf = view(hero(1, BuildClass.MONK, "dwarf", null));

        assertThat(List.of(bare, halfling, dwarf)).extracting(hero -> hero.fidelity().tier())
                .containsExactly("full", "partial", "full");
    }

    private static List<SpeciesOption> optionsOf(Species species) {
        List<SpeciesOption> options = new ArrayList<>(species.options());
        if (options.isEmpty()) {
            options.add(null);
        }
        return options;
    }

    @Test
    void theRoleNoteLeavesOutWhatWasNamed() {
        PartyMemberSpec.Hero named = hero(5, BuildClass.FIGHTER, Role.TANK, pick("orc", null), List.of(), List.of());
        PartyMemberSpec.Hero unnamed = hero(5, BuildClass.FIGHTER, Role.TANK, null, List.of(), List.of());
        PartyMemberSpec.Hero all = hero(5, BuildClass.FIGHTER, Role.TANK, pick("orc", null),
                List.of(feat("alert", "other")), List.of("cloak-of-protection"));

        assertThat(view(named).notes())
                .filteredOn(note -> "role-incomplete".equals(note.code()))
                .extracting(HeroView.Note::text)
                .containsExactly("feats and items of the role are not chosen yet");
        assertThat(view(unnamed).notes())
                .filteredOn(note -> "role-incomplete".equals(note.code()))
                .extracting(HeroView.Note::text)
                .containsExactly("feats, items and species of the role are not chosen yet");
        assertThat(view(all).notes())
                .isNotEmpty()
                .extracting(HeroView.Note::code)
                .doesNotContain("role-incomplete");
    }

    // ---- the list and the answer ---------------------------------------------------------------

    static Stream<Arguments> everyClassAtManyLevels() {
        return Stream.of(BuildClass.values())
                .flatMap(c -> Stream.of(1, 2, 3, 5, 10, 11, 17, 20).map(level -> Arguments.of(c, level)));
    }

    @ParameterizedTest
    @MethodSource("everyClassAtManyLevels")
    void theListSaysOfEveryTraitWhatTheAnswerDoes(BuildClass c, int level) {
        ContentService.SpeciesListView list = new ContentService(catalogs).species(c, level);

        assertThat(list.species())
                .extracting(ContentService.SpeciesView::slug)
                .containsExactlyElementsOf(Stream.of(Species.values()).map(Species::code).toList());
        for (ContentService.SpeciesView species : list.species()) {
            if (species.options().isEmpty()) {
                sameRows(c, level, species, null, species.traits());
            }
            for (ContentService.SpeciesOptionView option : species.options()) {
                sameRows(c, level, species, option.slug(),
                        Stream.concat(option.traits().stream(), species.traits().stream()).toList());
            }
        }
    }

    private static void sameRows(BuildClass c, int level, ContentService.SpeciesView species, String option,
            List<ContentService.SpeciesTraitView> listed) {
        List<HeroView.Graded> told = traits(view(hero(level, c, species.slug(), option)));

        assertThat(listed)
                .filteredOn(trait -> trait.fromLevel() == null || trait.fromLevel() <= level)
                .extracting(ContentService.SpeciesTraitView::name, trait -> trait.grade().code(),
                        ContentService.SpeciesTraitView::text)
                .containsExactlyInAnyOrderElementsOf(
                        told.stream().map(entry -> tuple(entry.name(), entry.grade(), entry.text())).toList());
    }

    @Test
    void theListGroupsWhatDiffersByOption() {
        ContentService.SpeciesView goliath = new ContentService(catalogs).species(BuildClass.FIGHTER, 1).species().stream()
                .filter(species -> "goliath".equals(species.slug()))
                .findFirst()
                .orElseThrow();

        assertThat(goliath.speedFt()).isEqualTo(35);
        assertThat(goliath.optionName()).isEqualTo("Giant Ancestry");
        assertThat(goliath.options()).hasSize(6);
        assertThat(goliath.traits())
                .extracting(ContentService.SpeciesTraitView::name, ContentService.SpeciesTraitView::fromLevel)
                .containsExactly(tuple("Large Form", 5), tuple("Powerful Build", null));
        assertThat(goliath.options().getFirst().traits())
                .extracting(ContentService.SpeciesTraitView::name)
                .containsExactly("Giant Ancestry: Cloud's Jaunt");
    }

    @Test
    void theListGivesASpeedToTheWoodElfAloneAmongTheOptions() {
        ContentService.SpeciesListView list = new ContentService(catalogs).species(BuildClass.FIGHTER, 5);

        assertThat(list.species().stream().flatMap(species -> species.options().stream()))
                .filteredOn(option -> option.speedFt() != null)
                .extracting(ContentService.SpeciesOptionView::slug, ContentService.SpeciesOptionView::speedFt)
                .containsExactly(tuple("elven-lineage-wood-elf", 35));
    }

    @Test
    void theListOfItemsSaysThatADwarfAndTheBeltOpenTheThrowerAndNothingElse() {
        ContentService.ItemsView list = new ContentService(catalogs).items(BuildClass.FIGHTER, 5, null);

        assertThat(list.items())
                .filteredOn(item -> item.alsoFor() != null)
                .extracting(ContentService.ItemView::slug, item -> item.alsoFor().species(), item -> item.alsoFor().items())
                .containsExactly(tuple(THROWER, List.of("dwarf"), List.of("belt-of-dwarvenkind")));
    }

    // ---- the cantrip of a high elf --------------------------------------------------------------

    private static PartyMemberSpec.Hero highElf(int level, BuildClass c, String cantrip) {
        return hero(level, c, null, new PartyMemberSpec.SpeciesPick("elf", "elven-lineage-high-elf", cantrip), List.of(),
                List.of());
    }

    private static HeroView.Graded lineage(PartyMemberSpec.Hero hero) {
        return traits(view(hero)).stream()
                .filter(entry -> entry.name().startsWith("Elven Lineage"))
                .findFirst()
                .orElseThrow();
    }

    @Test
    void theCantripThatIsNamedForAHighElfIsTheOneTheyAreToldOfAndCast() {
        PartyMemberSpec.Hero cleric = highElf(1, BuildClass.CLERIC, "ray-of-frost");

        assertThat(lineage(cleric)).extracting(HeroView.Graded::grade).isEqualTo("partial");
        assertThat(lineage(cleric).text()).contains("Ray of Frost");
        assertThat(lineage(highElf(1, BuildClass.CLERIC, null)).text())
                .isEqualTo("Their cantrip, Prestidigitation, does nothing in a fight.");
        assertThat(lineage(highElf(1, BuildClass.CLERIC, "prestidigitation")))
                .isEqualTo(lineage(highElf(1, BuildClass.CLERIC, null)));
        assertThat(lineage(highElf(1, BuildClass.CLERIC, "mage-hand"))).extracting(HeroView.Graded::grade)
                .isEqualTo("not-played");
    }

    @Test
    void aFightWithANamedCantripIsDecidedByTheSeed() {
        PartyMemberSpec.Hero cleric = highElf(1, BuildClass.CLERIC, "ray-of-frost");

        EncounterResult once = fights(3, cleric);

        assertThat(once.log().events()).isNotEmpty().isEqualTo(fights(3, cleric).log().events());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', value = {
        "elf | elven-lineage-drow | fire-bolt | only a high elf chooses a cantrip",
        "orc | | fire-bolt | only a high elf chooses a cantrip",
        "elf | elven-lineage-high-elf | sacred-flame | 'sacred-flame' is no wizard cantrip",
        "elf | elven-lineage-high-elf | fireball | 'fireball' is no wizard cantrip",
        "elf | elven-lineage-high-elf | zap | 'zap' is no wizard cantrip"})
    void aCantripThatCannotBeHadIsRefusedAtItsPlace(String species, String option, String cantrip, String message) {
        PartyMemberSpec.Hero hero = hero(5, BuildClass.WIZARD, null,
                new PartyMemberSpec.SpeciesPick(species, option, cantrip), List.of(), List.of());

        assertThat(refusal(hero))
                .extracting(FieldError::code, FieldError::field, FieldError::message)
                .containsExactly(tuple("species-cantrip", "party[0].species.cantrip", message));
    }

    @ParameterizedTest
    @CsvSource({"FIGHTER,1", "WIZARD,1", "WIZARD,4", "PALADIN,2"})
    void theListNamesTheCantripsOfAHighElfAsTheAnswerGradesThem(BuildClass c, int level) {
        ContentService.SpeciesView elf = new ContentService(catalogs).species(c, level).species().stream()
                .filter(species -> "elf".equals(species.slug()))
                .findFirst()
                .orElseThrow();

        for (ContentService.SpeciesOptionView option : elf.options()) {
            if (!"elven-lineage-high-elf".equals(option.slug())) {
                assertThat(option.cantrips()).as(option.slug()).isNull();
                continue;
            }
            assertThat(option.cantrips()).extracting(ContentService.SpeciesCantripView::slug)
                    .contains("fire-bolt", "mage-hand", "prestidigitation");
            for (ContentService.SpeciesCantripView cantrip : option.cantrips()) {
                assertThat(lineage(highElf(level, c, cantrip.slug())).grade()).as(cantrip.slug())
                        .isEqualTo(cantrip.grade().code());
            }
        }
    }

    // ---- what a species casts ------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({
        "FIGHTER, 3, fiendish-legacy-infernal", "FIGHTER, 3, fiendish-legacy-chthonic",
        "BARBARIAN, 5, elven-lineage-high-elf"})
    void aHeroThatCastsASpellByItsSpeciesCanAttune(BuildClass c, int level, String option) {
        String species = option.startsWith("elven") ? "elf" : "tiefling";
        PartyMemberSpec.Hero hero =
                hero(level, c, null, pick(species, option), List.of(), List.of("wand-of-the-war-mage-1"));

        assertThat(view(hero).items()).extracting(HeroView.ItemEntry::attuned).containsExactly(true);
    }

    @ParameterizedTest
    @CsvSource({
        "2, fiendish-legacy-infernal", "4, elven-lineage-high-elf", "20, fiendish-legacy-abyssal", "20, elven-lineage-drow"})
    void aHeroWhoseSpeciesCastsNothingCannotAttune(int level, String option) {
        String species = option.startsWith("elven") ? "elf" : "tiefling";
        PartyMemberSpec.Hero hero = hero(level, BuildClass.FIGHTER, null, pick(species, option), List.of(),
                List.of("wand-of-the-war-mage-1"));

        assertThat(refusal(hero)).extracting(FieldError::code).containsExactly("item-attunement");
    }

    /** The lists of the class are those of the class: what a species adds is told of by its trait. */
    @ParameterizedTest
    @CsvSource({
        "CLERIC, fiendish-legacy-infernal, fire-bolt", "CLERIC, fiendish-legacy-abyssal, poison-spray",
        "WIZARD, fiendish-legacy-abyssal, poison-spray", "PALADIN, fiendish-legacy-abyssal, hold-person",
        "BARD, fiendish-legacy-infernal, fire-bolt"})
    void theSpellListsOfTheClassDoNotHoldWhatTheSpeciesBrings(BuildClass c, String option, String brought) {
        HeroView view = view(hero(5, c, null, pick("tiefling", option), List.of(), List.of()));

        assertThat(view.spells()).isNotEmpty().allSatisfy(lists -> {
            assertThat(lists.cantrips()).doesNotContain(brought);
            assertThat(lists.prepared()).doesNotContain(brought);
            assertThat(lists.alwaysPrepared()).doesNotContain(brought);
        });
    }

    // ---- the fight -----------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({"1", "5", "20"})
    void everySpeciesAndOptionPlaysAFightThatTheSeedDecides(int level) {
        BuildClass[] classes = BuildClass.values();
        int next = level;
        for (Species species : Species.values()) {
            for (SpeciesOption option : optionsOf(species)) {
                PartyMemberSpec.Hero hero =
                        hero(level, classes[next++ % classes.length], species.code(), option == null ? null : option.code());

                EncounterResult once = fights(3, hero);

                assertThat(once.log().events()).as(species.code()).isNotEmpty().isEqualTo(fights(3, hero).log().events());
                assertThat(once.members()).isEqualTo(fights(3, hero).members());
            }
        }
    }

    // ---- the items -----------------------------------------------------------------------------

    @Test
    void aDwarfAttunesToADwarvenThrowerAndAnElfDoesNot() {
        PartyMemberSpec.Hero dwarf =
                hero(5, BuildClass.FIGHTER, null, pick("dwarf", null), List.of(), List.of(THROWER));
        PartyMemberSpec.Hero elf = hero(5, BuildClass.FIGHTER, null, pick("elf", "elven-lineage-drow"), List.of(),
                List.of(THROWER));

        assertThat(fights(1, dwarf).log().events()).isNotEmpty();
        assertThat(view(dwarf).items()).extracting(HeroView.ItemEntry::item, HeroView.ItemEntry::attuned)
                .containsExactly(tuple(THROWER, true));
        assertThat(refusal(elf))
                .extracting(FieldError::code, FieldError::message)
                .containsExactly(tuple("item-attunement",
                        "only a dwarf or a wearer of the Belt of Dwarvenkind can attune to it"));
    }

    @Test
    void theThrowerIsAllThatADwarfAttunesToForBeingOne() {
        PartyMemberSpec.Hero dwarf =
                hero(5, BuildClass.FIGHTER, null, pick("dwarf", null), List.of(), List.of("holy-avenger"));

        assertThat(refusal(dwarf))
                .extracting(FieldError::code, FieldError::message)
                .containsExactly(tuple("item-attunement", "only a Paladin can attune to a Holy Avenger"));
    }

    @Test
    void aMisspeltSpeciesIsTheOnlyFaultOfAHeroWithADwarvenThrower() {
        PartyMemberSpec.Hero misspelt =
                hero(5, BuildClass.FIGHTER, null, pick("dwarff", null), List.of(), List.of(THROWER));

        assertThat(refusal(misspelt)).extracting(FieldError::code).containsExactly("unknown-species");
    }

    @Test
    void aDwarfMayWearTheBeltOfDwarvenkind() {
        PartyMemberSpec.Hero dwarf = hero(5, BuildClass.FIGHTER, null, pick("dwarf", null), List.of(),
                List.of("belt-of-dwarvenkind", THROWER));

        assertThat(view(dwarf).items()).hasSize(2);
        assertThat(fights(2, dwarf).log().events()).isNotEmpty();
    }
}
