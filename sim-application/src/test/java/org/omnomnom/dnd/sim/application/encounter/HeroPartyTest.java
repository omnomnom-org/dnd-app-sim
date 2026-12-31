package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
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
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/** A hero somebody put together: what was named is played or refused, the rest is filled and said to be. */
class HeroPartyTest {

    private static final String GREATSWORD = "Greatsword";
    private static final String LONGSWORD = "Longsword";

    static ContentCatalogs catalogs;
    static SimulationExecutor executor;
    static EncounterService service;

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

    private static GenomeInput genome(BuildClass c) {
        return GenomeInput.of(c);
    }

    private static GenomeInput gear(BuildClass c, String weapon, String armor, Boolean shield, Boolean twoHanded, FightingStyle style) {
        return new GenomeInput(c, null, weapon, armor, shield, twoHanded, style);
    }

    private static PartyMemberSpec.Hero hero(int level, GenomeInput genome) {
        return new PartyMemberSpec.Hero(null, null, level, null, null, genome);
    }

    private static PartyMemberSpec.Hero hero(int level, Role role, GenomeInput genome) {
        return new PartyMemberSpec.Hero(null, null, level, role, null, genome);
    }

    private static PartyMemberSpec.Hero sheet(int level, AbilityScores scores, GenomeInput genome) {
        return new PartyMemberSpec.Hero(null, null, level, null, scores, genome);
    }

    private static EncounterResult fight(Integer level, long seed, List<? extends PartyMemberSpec> party) {
        return service.simulate(new EncounterCommand(level, List.copyOf(party),
                List.of(new EncounterCommand.EnemyGroup("troll", 1)), null, null, 8, seed, 30, false, 0));
    }

    private static List<EncounterResult.MemberStats> heroes(EncounterResult result) {
        return result.members().stream().filter(m -> m.id().startsWith("hero") || m.id().startsWith("ally")).toList();
    }

    private static List<Double> numbers(EncounterResult.MemberStats m) {
        return List.of(m.avgDamageDealt(), m.avgHealingDone(), m.avgBuffAssists(), m.avgActionsDenied(), m.avgHpFracRetained(),
                m.survivalRate(), m.standingRate());
    }

    private static HeroView view(PartyMemberSpec.Hero spec) {
        return resolved(spec).view();
    }

    private static HeroResolver.Resolved resolved(PartyMemberSpec.Hero spec) {
        return HeroResolver.resolve(spec, "hero", "party[0]", catalogs.heroes(spec.level()).martial());
    }

    private static Combatant built(PartyMemberSpec.Hero spec) {
        return resolved(spec).make().apply(new Cell(1, 1));
    }

    private static void assertRefused(PartyMemberSpec.Hero spec, String code, String... fields) {
        assertThatThrownBy(() -> resolved(spec)).isInstanceOfSatisfying(UnprocessableException.class, e -> {
            assertThat(e.code()).isEqualTo(code);
            assertThat(e.errors()).extracting(f -> f.field(), f -> f.code())
                    .containsExactly(java.util.Arrays.stream(fields)
                            .map(field -> tuple("party[0]." + field, code))
                            .toArray(org.assertj.core.groups.Tuple[]::new));
        });
    }

    // ---- levels --------------------------------------------------------------------------------

    @Test
    void everyHeroAndFillerFightsAtItsOwnLevel() {
        EncounterResult mixed = fight(5, 3, List.of(hero(1, genome(BuildClass.FIGHTER)), hero(9, genome(BuildClass.FIGHTER)),
                hero(20, genome(BuildClass.FIGHTER))));

        List<Integer> expected = new ArrayList<>();
        for (int level : new int[] {1, 9, 20}) {
            MartialCatalog of = catalogs.heroes(level).martial();
            expected.add(Genomes.build(HeroKits.standard(BuildClass.FIGHTER), of, "hero").maxHp());
        }
        assertThat(heroes(mixed)).extracting(EncounterResult.MemberStats::level).containsExactly(1, 9, 20);
        assertThat(heroes(mixed)).extracting(m -> m.hero().maxHp()).containsExactlyElementsOf(expected);
        assertThat(mixed.level()).isEqualTo(5);
    }

    @Test
    void aFillerWithALevelFightsAsOneOfARequestOfThatLevel() {
        EncounterResult named = fight(3, 4, List.of(new PartyMemberSpec.Filler(null, Role.BURST, "Nim", 11)));
        EncounterResult asked = fight(11, 4, List.of(new PartyMemberSpec.Filler(null, Role.BURST)));

        assertThat(numbers(named.members().get(0))).isEqualTo(numbers(asked.members().get(0)));
        assertThat(named.members().get(0))
                .extracting(EncounterResult.MemberStats::name, EncounterResult.MemberStats::level, EncounterResult.MemberStats::hero)
                .containsExactly("Nim", 11, null);
        assertThat(asked.members().get(0).level()).isNull();
    }

    @Test
    void aHeroWithEveryGearFieldGivenFightsLikeTheBuildOfTheSameFields() {
        GenomeInput all = new GenomeInput(BuildClass.FIGHTER, List.of(0, 2, 1, 5, 3, 4), LONGSWORD, "Chain Mail", true, false,
                FightingStyle.DEFENSE);

        EncounterResult asBuild = fight(5, 5, List.of(new PartyMemberSpec.Build(null, all)));
        EncounterResult asHero = fight(5, 5, List.of(hero(5, all)));

        assertThat(numbers(asHero.members().get(0))).isEqualTo(numbers(asBuild.members().get(0)));
        assertThat(asHero.members().get(0).genome()).isNull();
        assertThat(asBuild.members().get(0))
                .extracting(EncounterResult.MemberStats::level, EncounterResult.MemberStats::hero)
                .containsExactly(null, null);
    }

    @ParameterizedTest
    @EnumSource(BuildClass.class)
    void theScoresOfTheRulesGivenAsASheetChangeNoNumber(BuildClass c) {
        for (int level : new int[] {4, 20}) {
            AbilityScores rules = view(hero(level, genome(c))).abilityScores();

            EncounterResult left = fight(null, 6, List.of(hero(level, genome(c))));
            EncounterResult given = fight(null, 6, List.of(sheet(level, rules, genome(c))));

            assertThat(numbers(given.members().get(0))).as("level %d", level).isEqualTo(numbers(left.members().get(0)));
            assertThat(given.members().get(0).hero()).as("level %d", level)
                    .extracting(HeroView::maxHp, HeroView::ac, HeroView::speedFt, HeroView::armorName)
                    .containsExactly(left.members().get(0).hero().maxHp(), left.members().get(0).hero().ac(),
                            left.members().get(0).hero().speedFt(), left.members().get(0).hero().armorName());
            assertThat(left.level()).isNull();
        }
    }

    @Test
    void theSheetIsWhatTheHeroFightsWith() {
        HeroView weak = view(sheet(5, AbilityScores.of(10, 14, 13, 12, 11, 8), genome(BuildClass.FIGHTER)));
        assertThat(weak).extracting(HeroView::armorName, HeroView::abilityScores)
                .containsExactly("Scale Mail", AbilityScores.of(10, 14, 13, 12, 11, 8));
        assertThat(view(hero(5, genome(BuildClass.FIGHTER))).armorName()).isEqualTo("Splint Armor");

        int bright = built(sheet(5, AbilityScores.of(8, 14, 14, 20, 10, 10), genome(BuildClass.WIZARD))).spellSaveDc();
        int dull = built(sheet(5, AbilityScores.of(8, 14, 14, 12, 10, 10), genome(BuildClass.WIZARD))).spellSaveDc();
        assertThat(bright).isEqualTo(dull + 4);

        assertThat(view(sheet(5, AbilityScores.of(10, 14, 12, 10, 11, 10), genome(BuildClass.MONK))).ac()).isEqualTo(12);
    }

    // ---- filling -------------------------------------------------------------------------------

    static List<Arguments> classesAndTheirAbility() {
        return List.of(Arguments.of(BuildClass.FIGHTER, Ability.STR), Arguments.of(BuildClass.BARBARIAN, Ability.STR),
                Arguments.of(BuildClass.ROGUE, Ability.DEX), Arguments.of(BuildClass.RANGER, Ability.DEX),
                Arguments.of(BuildClass.PALADIN, Ability.STR), Arguments.of(BuildClass.MONK, Ability.DEX),
                Arguments.of(BuildClass.WIZARD, Ability.INT), Arguments.of(BuildClass.CLERIC, Ability.WIS),
                Arguments.of(BuildClass.BARD, Ability.CHA), Arguments.of(BuildClass.SORCERER, Ability.CHA),
                Arguments.of(BuildClass.WARLOCK, Ability.CHA), Arguments.of(BuildClass.DRUID, Ability.WIS));
    }

    @ParameterizedTest
    @MethodSource("classesAndTheirAbility")
    void sixOfAClassWithNothingChosenAreSixOfTheSameHeroWhateverTheSeed(BuildClass c, Ability main) {
        List<PartyMemberSpec> six = new ArrayList<>(Collections.nCopies(6, hero(5, genome(c))));

        EncounterResult one = fight(null, 1, six);
        EncounterResult two = fight(null, 2, six);

        assertThat(heroes(one)).extracting(EncounterResult.MemberStats::id)
                .containsExactly("hero", "hero-2", "hero-3", "hero-4", "hero-5", "hero-6");
        HeroView first = one.members().get(0).hero();
        assertThat(heroes(one)).extracting(EncounterResult.MemberStats::hero).containsOnly(first);
        assertThat(heroes(two)).extracting(EncounterResult.MemberStats::hero).containsOnly(first);
        int best = java.util.Arrays.stream(Ability.values()).mapToInt(first.abilityScores()::get).max().orElseThrow();
        assertThat(first.abilityScores().get(main)).isEqualTo(best);
    }

    @Test
    void everyClassAndEveryRoleItOffersIsPlayedAtEveryLevel() {
        List<String> built = new ArrayList<>();
        for (BuildClass c : BuildClass.ALL_CLASSES) {
            for (int level = 1; level <= 20; level++) {
                built(hero(level, genome(c)));
                for (Role role : HeroKits.roles(c)) {
                    built.add(built(hero(level, role, genome(c))).name());
                }
            }
        }
        assertThat(built).hasSize(24 * 20);
    }

    @Test
    void whatIsNamedGoesBeforeTheRoleAndTheRoleBeforeTheStandard() {
        HeroView standard = view(hero(5, genome(BuildClass.FIGHTER)));
        HeroView tank = view(hero(5, Role.TANK, genome(BuildClass.FIGHTER)));
        HeroView named = view(hero(5, Role.TANK,
                new GenomeInput(BuildClass.FIGHTER, List.of(1, 0, 2, 3, 4, 5), "Rapier", null, null, null, null)));

        assertThat(standard).extracting(HeroView::weaponName, v -> v.from().weaponName(), v -> v.from().abilityScores())
                .containsExactly(GREATSWORD, HeroView.Source.STANDARD, HeroView.Source.STANDARD);
        assertThat(tank).extracting(HeroView::weaponName, HeroView::shield, v -> v.from().weaponName(), v -> v.from().abilityScores(),
                        v -> v.from().shield(), v -> v.from().armorName())
                .containsExactly(LONGSWORD, true, HeroView.Source.ROLE, HeroView.Source.ROLE, HeroView.Source.ROLE,
                        HeroView.Source.STANDARD);
        assertThat(named).extracting(HeroView::weaponName, v -> v.from().weaponName(), v -> v.from().abilityScores(),
                        v -> v.from().shield(), v -> v.from().fightingStyle())
                .containsExactly("Rapier", HeroView.Source.USER, HeroView.Source.USER, HeroView.Source.ROLE, HeroView.Source.ROLE);
        assertThat(named.abilityScores().dex()).isGreaterThan(named.abilityScores().str());
    }

    @Test
    void aFilledShieldOrGripYieldsToWhatWasNamed() {
        HeroView greatsword = view(hero(5, gear(BuildClass.PALADIN, GREATSWORD, null, null, null, null)));
        assertThat(greatsword).extracting(HeroView::shield, HeroView::twoHanded, v -> v.from().shield(), v -> v.from().twoHanded())
                .containsExactly(false, true, HeroView.Source.STANDARD, HeroView.Source.STANDARD);

        HeroView bothHands = view(hero(5, gear(BuildClass.PALADIN, null, null, null, true, null)));
        assertThat(bothHands).extracting(HeroView::shield, HeroView::twoHanded, v -> v.from().twoHanded())
                .containsExactly(false, true, HeroView.Source.USER);

        HeroView shield = view(hero(5, gear(BuildClass.FIGHTER, LONGSWORD, null, true, null, null)));
        assertThat(shield).extracting(HeroView::shield, HeroView::twoHanded, HeroView::fightingStyle)
                .containsExactly(true, false, FightingStyle.DEFENSE);
    }

    // ---- refusals ------------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
        "ROGUE, Greataxe, -, -, -, -, weaponName",
        "ROGUE, -, Plate Armor, -, -, -, armorName",
        "BARBARIAN, -, Scale Mail, -, -, -, armorName",
        "ROGUE, -, -, true, -, -, shield",
        "FIGHTER, Greatsword, -, true, -, -, shield",
        "FIGHTER, -, -, true, -, -, shield",
        "PALADIN, Greatsword, -, true, -, -, shield",
        "ROGUE, Rapier, -, -, true, -, twoHanded",
        "FIGHTER, Greatsword, -, -, false, -, twoHanded",
        "FIGHTER, Longsword, -, true, true, -, twoHanded",
        "ROGUE, -, -, -, -, DEFENSE, fightingStyle",
        "FIGHTER, Greatsword, -, -, -, ARCHERY, fightingStyle",
        "FIGHTER, -, -, -, -, TWO_WEAPON, fightingStyle",
    })
    void gearTheRulesWouldChangeIsRefused(
            BuildClass c, String weapon, String armor, Boolean shield, Boolean twoHanded, FightingStyle style, String field) {
        assertRefused(hero(5, gear(c, weapon, armor, shield, twoHanded, style)), "gear-does-not-fit", "genome." + field);
    }

    @Test
    void theRefusalSaysWhy() {
        PartyMemberSpec.Hero shielded = hero(5, gear(BuildClass.FIGHTER, null, null, true, null, null));

        assertThatThrownBy(() -> resolved(shielded)).hasMessageContaining("name a weapon for one hand");
    }

    @Test
    void aStyleBeforeTheClassHasTheFeatureIsRefused() {
        assertRefused(hero(1, gear(BuildClass.RANGER, null, null, null, null, FightingStyle.ARCHERY)),
                "gear-does-not-fit", "genome.fightingStyle");
    }

    @ParameterizedTest
    @EnumSource(value = BuildClass.class, names = {"MONK", "WIZARD", "CLERIC", "BARD", "SORCERER", "WARLOCK", "DRUID"})
    void gearOfACasterOrAMonkIsRefusedFieldByField(BuildClass c) {
        assertRefused(hero(5, gear(c, "Dagger", null, null, null, null)), "gear-not-used", "genome.weaponName");
        assertRefused(hero(5, gear(c, null, "Plate Armor", false, true, FightingStyle.DEFENSE)), "gear-not-used",
                "genome.armorName", "genome.shield", "genome.twoHanded", "genome.fightingStyle");
    }

    @Test
    void aRoleTheClassDoesNotOfferIsRefusedWithThoseItDoes() {
        PartyMemberSpec.Hero healer = hero(5, Role.HEALER, genome(BuildClass.ROGUE));

        assertRefused(healer, "role-not-offered", "role");
        assertThatThrownBy(() -> resolved(healer)).hasMessage("a rogue offers the roles sustained-dps and burst, not healer");
    }

    @Test
    void scoresAreGivenOneWayOnly() {
        GenomeInput assigned = new GenomeInput(BuildClass.FIGHTER, List.of(0, 1, 2, 3, 4, 5), null, null, null, null, null);

        assertRefused(sheet(5, AbilityScores.allTens(), assigned), "two-ability-scores", "abilityScores");
    }

    @Test
    void aMemberWithoutALevelNeedsTheRequestsLevel() {
        List<PartyMemberSpec> mixed = List.of(hero(5, genome(BuildClass.FIGHTER)), new PartyMemberSpec.Filler(null, Role.TANK));

        assertThatThrownBy(() -> fight(null, 1, mixed)).isInstanceOfSatisfying(UnprocessableException.class,
                e -> assertThat(e.code()).isEqualTo("missing-level"));
    }

    // ---- what the answer says ------------------------------------------------------------------

    @Test
    void aNameIsShownAndChangesNoNumber() {
        PartyMemberSpec.Hero named = new PartyMemberSpec.Hero(null, "Brakka", 5, null, null, genome(BuildClass.FIGHTER));

        EncounterResult with = fight(null, 9, List.of(named));
        EncounterResult without = fight(null, 9, List.of(hero(5, genome(BuildClass.FIGHTER))));

        assertThat(with.members().get(0)).extracting(EncounterResult.MemberStats::id, EncounterResult.MemberStats::name)
                .containsExactly("hero", "Brakka");
        assertThat(without.members().get(0).name()).isEqualTo("fighter hero");
        assertThat(numbers(with.members().get(0))).isEqualTo(numbers(without.members().get(0)));
    }

    @Test
    void aSubclassIsSaidFromLevelThree() {
        assertThat(view(hero(2, genome(BuildClass.FIGHTER))).subclass()).isNull();
        assertThat(view(hero(3, genome(BuildClass.FIGHTER)))).extracting(HeroView::subclass, HeroView::classes)
                .containsExactly("champion", List.of(new HeroView.ClassEntry(BuildClass.FIGHTER, 3, "champion")));
    }

    @Test
    void gearOfACasterAndAMonkIsWhatTheyHold() {
        assertThat(view(hero(5, genome(BuildClass.MONK))))
                .extracting(HeroView::weaponName, HeroView::armorName, HeroView::shield, HeroView::twoHanded, HeroView::fightingStyle)
                .containsExactly("Unarmed Strike", null, false, false, null);
        HeroView cleric = view(hero(5, genome(BuildClass.CLERIC)));
        assertThat(cleric.weaponName()).isEqualTo(catalogs.heroes(5).martial().kitFor(BuildClass.CLERIC).casterPackage().weapon().name());
        assertThat(cleric.from()).extracting(HeroView.From::weaponName, HeroView.From::shield, HeroView.From::spells)
                .containsExactly(HeroView.Source.STANDARD, HeroView.Source.STANDARD, HeroView.Source.STANDARD);
    }

    @Test
    void theSpellsOfAHeroAreListedByHowItHasThem() {
        HeroView wizard = view(hero(5, genome(BuildClass.WIZARD)));
        HeroView paladin = view(hero(5, genome(BuildClass.PALADIN)));
        HeroView ranger = view(hero(5, genome(BuildClass.RANGER)));
        HeroView fighter = view(hero(5, genome(BuildClass.FIGHTER)));

        assertThat(wizard.spells()).singleElement().satisfies(entry -> {
            assertThat(entry.ofClass()).isEqualTo(BuildClass.WIZARD);
            assertThat(entry.cantrips()).isNotEmpty();
            assertThat(entry.prepared()).contains("fireball", "mage-armor");
        });
        assertThat(paladin.spells()).singleElement().extracting(HeroView.SpellEntry::prepared, HeroView.SpellEntry::alwaysPrepared)
                .containsExactly(List.of("bless", "cure-wounds"), List.of("divine-smite"));
        assertThat(ranger.spells()).singleElement().extracting(HeroView.SpellEntry::prepared, HeroView.SpellEntry::alwaysPrepared)
                .containsExactly(List.of(), List.of("hunters-mark"));
        assertThat(fighter.spells()).isEmpty();
        assertThat(fighter.from().spells()).isNull();
    }

    @Test
    void theRangersMissingSpellSlotsAreSaid() {
        assertThat(view(hero(5, genome(BuildClass.RANGER))).fidelity().entries()).containsExactly(new HeroView.Graded(
                "feature", "spellcasting", "ranger", "not-played", "the simulator does not play the ranger's spell slots yet"));
        assertThat(view(hero(5, genome(BuildClass.PALADIN))).fidelity().entries()).isEmpty();
    }

    @Test
    void aStyleThatNoLongerMattersIsShownAsPlayedAndNoted() {
        HeroView champion = view(hero(7, gear(BuildClass.FIGHTER, GREATSWORD, null, null, null, FightingStyle.ARCHERY)));

        // A Champion's two styles are recorded as the first of them: Defense, in armor.
        assertThat(champion).extracting(HeroView::fightingStyle, v -> v.from().fightingStyle())
                .containsExactly(FightingStyle.DEFENSE, HeroView.Source.STANDARD);
        assertThat(champion.notes()).singleElement().satisfies(note -> {
            assertThat(note).extracting(HeroView.Note::field, HeroView.Note::code).containsExactly("fightingStyle", "settled");
            assertThat(note.text()).contains("you named archery", "shown with defense");
        });
    }

    @Test
    void whatIsUnusualIsNoted() {
        HeroView heavy = view(sheet(5, AbilityScores.of(10, 14, 13, 12, 11, 8),
                gear(BuildClass.FIGHTER, null, "Plate Armor", null, null, null)));
        assertThat(heavy.speedFt()).isEqualTo(20);
        assertThat(heavy.notes()).extracting(HeroView.Note::field, HeroView.Note::code).containsExactly(tuple("armorName", "unusual"));
        assertThat(heavy.notes().get(0).text()).contains("moves 10 ft slower");

        AbilityScores giant = AbilityScores.of(22, 12, 14, 21, 10, 8);
        assertThat(view(sheet(5, giant, genome(BuildClass.FIGHTER))).notes()).extracting(HeroView.Note::field, HeroView.Note::code)
                .containsExactly(tuple("abilityScores.str", "unusual"), tuple("abilityScores.int", "unusual"));
        assertThat(view(sheet(19, giant, genome(BuildClass.FIGHTER))).notes()).isEmpty();
    }

    @Test
    void aRoleSaysWhatItDoesNotChooseAndWhichRolesAreOneHero() {
        assertThat(view(hero(5, Role.TANK, genome(BuildClass.FIGHTER))).notes()).extracting(HeroView.Note::code)
                .containsExactly("role-incomplete");

        HeroView bard = view(hero(5, Role.HEALER, genome(BuildClass.BARD)));
        assertThat(bard.notes()).extracting(HeroView.Note::field, HeroView.Note::code)
                .containsExactly(tuple("role", "role-incomplete"), tuple("role", "role-same-hero"));
        assertThat(bard.notes().get(1).text()).isEqualTo(
                "the bard plays the roles healer, controller and buffer with the same scores and gear");
    }
    // ---- notes and sources ---------------------------------------------------------------------

    private static List<String> codes(HeroView hero) {
        return hero.notes().stream().map(HeroView.Note::code).toList();
    }

    @Test
    void theGearOfACasterIsTheStandardOneWhateverTheRole() {
        HeroView.From from = view(hero(5, Role.CONTROLLER, genome(BuildClass.WIZARD))).from();

        assertThat(List.of(from.weaponName(), from.armorName(), from.shield(), from.twoHanded(), from.fightingStyle()))
                .containsOnly(HeroView.Source.STANDARD);
        assertThat(from.abilityScores()).isEqualTo(HeroView.Source.ROLE);
    }

    @ParameterizedTest
    @CsvSource({"20,0", "21,1"})
    void aScoreIsUnusualAboveTwentyAndNotAtIt(int strength, int unusual) {
        HeroView hero = view(sheet(5, AbilityScores.of(strength, 14, 14, 10, 10, 10), genome(BuildClass.FIGHTER)));

        assertThat(codes(hero).stream().filter("unusual"::equals)).hasSize(unusual);
    }

    @Test
    void armorTooHeavyIsToldToAHeroWithoutASheetToo() {
        GenomeInput weakling = new GenomeInput(BuildClass.FIGHTER, List.of(5, 0, 1, 2, 3, 4), null, "Plate Armor", null, null, null);

        HeroView hero = view(hero(5, weakling));

        assertThat(hero.abilityScores().get(Ability.STR)).isLessThan(15);
        assertThat(hero.notes()).extracting(HeroView.Note::field, HeroView.Note::code)
                .containsExactly(tuple("armorName", "unusual"));
    }

    @Test
    void everyRoleThatIsTheSameBuildAsAnotherSaysSo() {
        List<String> same = new ArrayList<>();
        for (BuildClass c : BuildClass.ALL_CLASSES) {
            for (Role role : HeroKits.roles(c)) {
                if (codes(view(hero(5, role, genome(c)))).contains("role-same-hero")) {
                    same.add(c.code() + " " + role.code());
                }
            }
        }

        assertThat(same).containsExactlyInAnyOrder("paladin tank", "paladin buffer", "monk burst", "monk controller",
                "bard buffer", "bard healer", "bard controller", "wizard controller", "wizard burst", "sorcerer burst",
                "sorcerer controller", "warlock sustained-dps", "warlock controller");
    }

    /** A sorcerer of this subclass has 10 + Dexterity + Charisma unarmored, which the spell betters only without the latter. */
    @ParameterizedTest
    @CsvSource({"WIZARD,13,16,1", "WIZARD,8,10,1", "SORCERER,13,10,1", "SORCERER,13,16,0", "FIGHTER,13,10,0", "CLERIC,13,10,0"})
    void aHeroWhoseArmorClassHoldsMageArmorSaysSo(BuildClass c, int dexterity, int charisma, int notes) {
        HeroView hero = view(sheet(5, AbilityScores.of(10, dexterity, 14, 16, 12, charisma), genome(c)));

        assertThat(hero.notes().stream().filter(note -> "mage-armor".equals(note.code())).toList())
                .isEqualTo(Collections.nCopies(notes, new HeroView.Note("ac", "mage-armor",
                        "Mage Armor is cast before the fight: Armor Class 13 plus Dexterity, for one level 1 slot.")));
        if (notes == 1) {
            assertThat(hero.ac()).isEqualTo(13 + Math.floorDiv(dexterity - 10, 2));
        }
    }

    // ---- the party's gear ----------------------------------------------------------------------

    @Test
    void theGearErrorsOfAllMembersAreNamedAtOnce() {
        PartyMemberSpec.Hero shielded = hero(5, gear(BuildClass.ROGUE, null, null, true, null, null));
        PartyMemberSpec.Hero armed = hero(5, gear(BuildClass.WIZARD, LONGSWORD, null, null, null, null));
        List<PartyMemberSpec.Hero> party = List.of(shielded, hero(5, genome(BuildClass.FIGHTER)), armed);

        assertThatThrownBy(() -> fight(null, 1, party)).isInstanceOfSatisfying(UnprocessableException.class, e -> {
            assertThat(e.code()).isEqualTo("gear-does-not-fit");
            assertThat(e.errors()).extracting(f -> f.field(), f -> f.code()).containsExactly(
                    tuple("party[0].genome.shield", "gear-does-not-fit"),
                    tuple("party[2].genome.weaponName", "gear-not-used"));
        });
    }

    @Test
    void atMostTenGearErrorsOfAPartyAreNamed() {
        PartyMemberSpec.Hero all = hero(5, gear(BuildClass.WIZARD, LONGSWORD, "Plate Armor", true, true, FightingStyle.DEFENSE));
        List<PartyMemberSpec.Hero> party = Collections.nCopies(3, all);

        assertThatThrownBy(() -> fight(null, 1, party))
                .isInstanceOfSatisfying(UnprocessableException.class, e -> assertThat(e.errors()).hasSize(10));
    }

    @Test
    void whatIsNotAboutGearRefusesAtOnce() {
        PartyMemberSpec.Hero shielded = hero(5, gear(BuildClass.ROGUE, null, null, true, null, null));
        List<PartyMemberSpec.Hero> party = List.of(shielded, hero(5, Role.HEALER, genome(BuildClass.ROGUE)));

        assertThatThrownBy(() -> fight(null, 1, party)).isInstanceOfSatisfying(UnprocessableException.class,
                e -> assertThat(e.code()).isEqualTo("role-not-offered"));
    }
}
