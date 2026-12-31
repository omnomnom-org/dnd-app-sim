package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** A hero with magic items: what is refused, what the answer says, and what the fight is. */
class HeroItemsTest {

    private static final String WEAPON_1 = "weapon-1";
    private static final String CLOAK = "cloak-of-protection";
    private static final String RING = "ring-of-protection";
    private static final String STONE = "stone-of-good-luck";
    private static final String AMULET = "amulet-of-health";
    private static final String ELVEN = "elven-chain";
    private static final String SHIELD_1 = "shield-1";
    private static final String HILL_BELT = "belt-of-giant-strength-hill";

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

    private static PartyMemberSpec.ItemPick item(String slug) {
        return new PartyMemberSpec.ItemPick(slug, null, null);
    }

    private static PartyMemberSpec.ItemPick on(String slug, String weapon) {
        return new PartyMemberSpec.ItemPick(slug, weapon, null);
    }

    private static PartyMemberSpec.ItemPick madeAs(String slug, String base) {
        return new PartyMemberSpec.ItemPick(slug, null, base);
    }

    private static List<PartyMemberSpec.ItemPick> items(String... slugs) {
        return Arrays.stream(slugs).map(HeroItemsTest::item).toList();
    }

    private static PartyMemberSpec.Hero hero(int level, GenomeInput genome, List<PartyMemberSpec.ItemPick> items) {
        return new PartyMemberSpec.Hero(null, null, level, null, null, genome, List.of(), null, List.of(), null, items, null);
    }

    private static PartyMemberSpec.Hero hero(int level, BuildClass c, PartyMemberSpec.ItemPick... items) {
        return hero(level, GenomeInput.of(c), List.of(items));
    }

    private static PartyMemberSpec.Hero with(int level, BuildClass c, String... slugs) {
        return hero(level, GenomeInput.of(c), items(slugs));
    }

    /** A martial genome with what of its gear is named. */
    private static GenomeInput gear(BuildClass c, String weapon, String armor, Boolean shield, Boolean twoHanded) {
        return new GenomeInput(c, null, weapon, armor, shield, twoHanded, null);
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

    // ---- what is refused -----------------------------------------------------------------------

    static Stream<Arguments> refused() {
        BuildClass fighter = BuildClass.FIGHTER;
        BuildClass wizard = BuildClass.WIZARD;
        String first = "items[0].item";
        String second = "items[1].item";
        String onWeapon = "items[0].choices.on";
        String base = "items[0].choices.base";
        String attunement = "item-attunement";
        String noPlace = "item-no-place";
        String choice = "item-choice";
        return Stream.of(
                Arguments.of(with(5, fighter, "wepon-1"), "unknown-item", first,
                        "there is no item \"wepon-1\" here; GET /api/v1/content/items lists them"),
                Arguments.of(with(5, fighter, "weapon"), "item-kind-missing", first,
                        "Weapon, +1, +2, or +3 comes in kinds: name weapon-1, weapon-2 or weapon-3"),
                Arguments.of(with(5, fighter, "holy-avenger"), attunement, first,
                        "only a Paladin can attune to a Holy Avenger"),
                Arguments.of(with(5, fighter, "wand-of-the-war-mage-1"), attunement, first,
                        "only a Spellcaster can attune to a Wand of the War Mage: a hero of a class that casts, with a feat"
                                + " that gives a spell, or whose species lets them cast one"),
                Arguments.of(with(5, fighter, "dwarven-thrower"), attunement, first,
                        "only a dwarf or a wearer of the Belt of Dwarvenkind can attune to it"),
                Arguments.of(with(5, fighter, CLOAK, RING, STONE, AMULET), "too-many-attuned", "items",
                        "a hero can be attuned to 3 items; these need it: Cloak of Protection, Ring of Protection, "
                                + "Stone of Good Luck, Amulet of Health; leave 1 out"),
                Arguments.of(with(5, fighter, CLOAK, CLOAK), "item-twice", second, "the Cloak of Protection is named twice"),
                // Named twice, it is had once, and so these are three attuned items and not four.
                Arguments.of(with(5, fighter, CLOAK, CLOAK, RING, STONE), "item-twice", second,
                        "the Cloak of Protection is named twice"),
                Arguments.of(with(5, fighter, HILL_BELT, "belt-of-giant-strength-fire"), "item-twice", second,
                        "the Belt of Giant Strength is named twice, in two kinds"),
                Arguments.of(with(5, fighter, CLOAK, "cloak-of-displacement"), "item-place-taken", second,
                        "a hero wears one cloak, and Cloak of Protection is one already"),
                Arguments.of(with(5, fighter, WEAPON_1, "weapon-2"), "item-place-taken", second,
                        "the main weapon has a magic bonus already"),
                Arguments.of(with(5, BuildClass.BARBARIAN, "armor-1"), noPlace, first,
                        "a barbarian wears no armor here, so Armor, +1 has nothing to sit on"),
                Arguments.of(with(5, BuildClass.MONK, WEAPON_1), noPlace, first,
                        "a monk fights with Unarmed Strikes here; a magic weapon does nothing for them"),
                Arguments.of(hero(5, gear(fighter, "Greatsword", null, null, null), items(SHIELD_1)), noPlace, first,
                        "the Greatsword needs both hands: name a one-handed weapon for the shield"),
                Arguments.of(hero(5, gear(fighter, "Longsword", null, null, true), items(SHIELD_1)), noPlace, first,
                        "the Longsword is held in both hands here: leave twoHanded out for the shield"),
                Arguments.of(hero(5, gear(fighter, "Longsword", null, false, null), items(SHIELD_1)), noPlace, first,
                        "shield is false here: leave it out to carry the Shield, +1"),
                Arguments.of(hero(5, fighter, on(WEAPON_1, "second")), noPlace, first,
                        "a single Javelin is thrown once and then lies there: choose on \"main\""),
                Arguments.of(hero(5, gear(fighter, null, "Plate Armor", null, null), items("glamoured-studded-leather")),
                        noPlace, first, "Glamoured Studded Leather is the armor itself: leave armorName out"),
                Arguments.of(with(5, wizard, SHIELD_1), noPlace, first, "a wizard is not trained with shields"),
                Arguments.of(hero(5, fighter, on(CLOAK, "main")), choice, onWeapon,
                        "Cloak of Protection has nothing to choose"),
                Arguments.of(hero(5, fighter, on(WEAPON_1, "third")), choice, onWeapon, "on is main or second"),
                Arguments.of(hero(5, wizard, on(WEAPON_1, "second")), choice, onWeapon,
                        "this hero carries no second weapon"),
                Arguments.of(hero(5, fighter, madeAs(CLOAK, "Chain Shirt")), choice, base,
                        "Cloak of Protection has nothing to choose"),
                Arguments.of(hero(5, fighter, madeAs(ELVEN, "Plate Armor")), choice, base, "base is Chain Shirt or Chain Mail"),
                Arguments.of(hero(5, fighter, madeAs(WEAPON_1, "Chain Shirt")), choice, base,
                        "Weapon, +1 has on to choose, not base"),
                Arguments.of(hero(5, fighter, on(ELVEN, "main")), choice, onWeapon,
                        "Elven Chain has base to choose, not on"));
    }

    @ParameterizedTest
    @MethodSource("refused")
    void whatCannotBeHadAsItIsNamedIsRefusedByItsPlaceInTheRequest(
            PartyMemberSpec.Hero spec, String code, String field, String text) {
        assertThat(refusal(spec))
                .extracting(FieldError::code, FieldError::field, FieldError::message)
                .containsExactly(tuple(code, "party[0]." + field, text));
    }

    @Test
    void everythingWrongWithEveryHeroIsNamedAtOnceInTheOrderOfTheirItems() {
        assertThat(refusal(
                        with(5, BuildClass.FIGHTER, CLOAK, CLOAK, "wepon-1"), with(5, BuildClass.WIZARD, "holy-avenger")))
                .extracting(FieldError::field)
                .containsExactly("party[0].items[1].item", "party[0].items[2].item", "party[1].items[0].item");
    }

    @Test
    void theFaultsOfItemsFeatsAndGearAreNamedInOneRefusal() {
        PartyMemberSpec.Hero gearAndFeat = new PartyMemberSpec.Hero(null, null, 5, null, null,
                gear(BuildClass.WIZARD, "Longsword", null, null, null), List.of(), null,
                List.of(new PartyMemberSpec.FeatPick("alrt", "other", null, null, List.of(), null, null)), null, List.of(), null);
        PartyMemberSpec.Hero item = with(5, BuildClass.FIGHTER, "wepon-1");

        assertThat(refusal(gearAndFeat, item))
                .extracting(FieldError::code, FieldError::field)
                .containsExactly(tuple("unknown-feat", "party[0].feats[0].feat"),
                        tuple("unknown-item", "party[1].items[0].item"),
                        tuple("gear-not-used", "party[0].genome.weaponName"));
    }

    @Test
    void aWrongItemDoesNotHideTheGearFaultOfItsHeroNorMakeOneUp() {
        PartyMemberSpec.Hero unknown = hero(5, gear(BuildClass.WIZARD, "Longsword", null, null, null), items("wepon-1"));
        // The shield cannot be had with this grip, so the grip is as it should be and there is no gear fault.
        PartyMemberSpec.Hero grip = hero(5, gear(BuildClass.FIGHTER, "Longsword", null, null, true), items(SHIELD_1));

        assertThat(refusal(unknown)).extracting(FieldError::code).containsExactly("unknown-item", "gear-not-used");
        assertThat(refusal(grip)).extracting(FieldError::code).containsExactly("item-no-place");
    }

    @Test
    void anItemOfAHeroWhoseFeatCannotBeReadIsStillHeldAgainstTheRules() {
        PartyMemberSpec.Hero both = new PartyMemberSpec.Hero(null, null, 5, null, null, GenomeInput.of(BuildClass.FIGHTER),
                List.of(), new PartyMemberSpec.BackgroundPick("noble", List.of()),
                List.of(new PartyMemberSpec.FeatPick("alrt", "other", null, null, List.of(), null, null)), null,
                items("holy-avenger"), null);

        assertThat(refusal(both))
                .extracting(FieldError::code)
                .containsExactly("unknown-background", "unknown-feat", "item-attunement");
    }

    @Test
    void noMoreThanTenFaultsAreNamed() {
        String[] six = {"a", "b", "c", "d", "e", "f"};

        assertThat(refusal(with(5, BuildClass.FIGHTER, six), with(5, BuildClass.WIZARD, six)))
                .hasSize(10)
                .last()
                .extracting(FieldError::field)
                .isEqualTo("party[1].items[3].item");
    }

    private static PartyMemberSpec.Hero castingByAFeat(String from, List<PartyMemberSpec.ItemPick> items) {
        PartyMemberSpec.BackgroundPick sage = "background".equals(from)
                ? new PartyMemberSpec.BackgroundPick("sage", List.of("int", "int", "wis"))
                : null;
        List<PartyMemberSpec.FeatPick> feats = sage == null
                ? List.of(new PartyMemberSpec.FeatPick("magic-initiate", "other", null, null, List.of(), null, null))
                : List.of();
        return new PartyMemberSpec.Hero(
                null, null, 5, null, null, GenomeInput.of(BuildClass.FIGHTER), List.of(), sage, feats, null, items, null);
    }

    /** The SRD asks of a Spellcaster only that it can cast a spell, from whatever feature: Magic Initiate gives two. */
    @ParameterizedTest
    @CsvSource({"background", "feat"})
    void aFeatThatGivesASpellLetsAHeroAttuneToWhatOnlyASpellcasterMay(String from) {
        PartyMemberSpec.Hero hero = castingByAFeat(from, items("wand-of-the-war-mage-1", "pearl-of-power"));

        HeroView view = fights(1, hero).members().getFirst().hero();

        assertThat(view.fidelity().entries())
                .filteredOn(entry -> "item".equals(entry.of()))
                .extracting(HeroView.Graded::grade, HeroView.Graded::text)
                .containsExactly(
                        tuple("no-effect", "Wand of the War Mage, +1 changes nothing for them: the spells of a feat are not"
                                + " cast yet, and no other spell of theirs has an attack roll."),
                        tuple("not-played", "Pearl of Power: not played yet. The power it gives is not played."));
    }

    @Test
    void aThiefOfThirteenIsAttunedToFourItemsAndOthersToThree() {
        String[] four = {CLOAK, RING, STONE, AMULET};

        assertThat(view(with(13, BuildClass.ROGUE, four)).items()).extracting(HeroView.ItemEntry::attuned)
                .containsExactly(true, true, true, true);
        assertThat(view(with(5, BuildClass.ROGUE, CLOAK, RING, STONE)).items()).hasSize(3);
        assertThat(refusal(with(12, BuildClass.ROGUE, four)))
                .extracting(FieldError::code)
                .containsExactly("too-many-attuned");
    }

    @Test
    void aHeroWhoCannotBeBuiltAtAllIsRefusedForThat() {
        PartyMemberSpec.Hero role = new PartyMemberSpec.Hero(null, null, 5, Role.BUFFER, null,
                GenomeInput.of(BuildClass.ROGUE), List.of(), null, List.of(), null, items("wepon-1"), null);
        PartyMemberSpec.Hero weapon = hero(5, gear(BuildClass.FIGHTER, "Longswrd", null, null, null), items(SHIELD_1));

        assertThatThrownBy(() -> fights(1, role))
                .isInstanceOfSatisfying(UnprocessableException.class, e -> assertThat(e.code()).isEqualTo("role-not-offered"));
        assertThat(refusal(weapon)).extracting(FieldError::field).containsExactly("party[0].genome.weaponName");
    }

    // ---- what the answer says ------------------------------------------------------------------

    @Test
    void theAnswerShowsEveryItemAndWhatTheHeroAttacksWith() {
        PartyMemberSpec.Hero with = hero(11, BuildClass.RANGER, on("weapon-2", "main"), item(CLOAK),
                madeAs(ELVEN, "Chain Shirt"), item(HILL_BELT));
        HeroView bare = view(with(11, BuildClass.RANGER));
        HeroView view = view(with);

        assertThat(view.items()).containsExactly(
                new HeroView.ItemEntry("weapon-2", "Weapon, +2", false, "main"),
                new HeroView.ItemEntry(CLOAK, "Cloak of Protection", true, null),
                new HeroView.ItemEntry(ELVEN, "Elven Chain", false, null),
                new HeroView.ItemEntry(HILL_BELT, "Belt of Giant Strength (Hill Giant)", true, null));
        assertThat(view.abilityScores().get(Ability.STR)).isEqualTo(21);
        assertThat(view.armorName()).isEqualTo("Chain Shirt");
        assertThat(view.from().armorName()).isEqualTo(HeroView.Source.USER);
        assertThat(bare.attacks()).isNull();
        assertThat(view.attacks()).extracting(HeroView.AttackEntry::weapon).containsExactly("Longbow", "Shortsword");
        // The Shortsword takes the Strength of the belt; the Longbow takes the +2 of the item.
        assertThat(view.attacks()).extracting(HeroView.AttackEntry::damage).containsExactly("1d8+7", "1d6+5");
    }

    @Test
    void itemsStandInTheLineAfterTheFeatsAndBeforeTheSpells() {
        PartyMemberSpec.Hero all = new PartyMemberSpec.Hero(null, null, 5, null, null, GenomeInput.of(BuildClass.WIZARD),
                List.of(new PartyMemberSpec.SpellsChoice(null, new SpellPicks(null, List.of("detect-magic"), null))), null,
                List.of(new PartyMemberSpec.FeatPick("magic-initiate", "other", null, null, List.of(), null, null)), null,
                items("wand-of-magic-missiles"), null);

        assertThat(view(all).fidelity().text()).startsWith("Weaker than at the table. Missing most: the only chosen feat, "
                + "the only chosen magic item, the only chosen spell");
        assertThat(view(all).fidelity().entries())
                .extracting(HeroView.Graded::of, HeroView.Graded::from)
                .containsSubsequence(tuple("feat", "other"), tuple("item", "user"), tuple("spell", "user"));
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        // A monk of level 1 lacks nothing, so whatever is said to be missing comes from the items.
        "cloak-of-protection | full | Every class feature that counts in a fight is played.",
        "bag-of-holding | full | Every class feature that counts in a fight is played.",
        "wand-of-magic-missiles | partial | Weaker than at the table. Missing most: the only chosen magic item.",
        "wand-of-magic-missiles,cloak-of-protection | partial |"
                + " Weaker than at the table. Missing most: 1 of the 2 chosen magic items.",
        "wand-of-magic-missiles,cloak-of-protection,ring-of-protection,stone-of-good-luck | partial |"
                + " A little weaker than at the table: only smaller things are missing."
    })
    void anItemThatIsNotPlayedIsAGapInTheLineAndTheTier(String slugs, String tier, String text) {
        assertThat(view(with(1, BuildClass.MONK, slugs.split(","))).fidelity())
                .extracting(HeroView.Fidelity::tier, HeroView.Fidelity::text)
                .containsExactly(tier, text);
    }

    @Test
    void aHeroWhoNamedNoItemIsToldOfNone() {
        HeroView view = view(with(5, BuildClass.FIGHTER));

        assertThat(view.items()).isNull();
        assertThat(view.attacks()).isNull();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "FIGHTER | 5 | dwarven-plate | armorName |"
                + " Dwarven Plate is not played yet: they fight in Splint Armor.",
        "BARBARIAN | 5 | dwarven-plate | armorName | Dwarven Plate is not played yet: they fight without armor.",
        "FIGHTER | 5 | animated-shield | shield | Animated Shield is not played yet: they fight without a shield.",
        "PALADIN | 5 | animated-shield | shield | Animated Shield is not played yet: they fight with a plain Shield.",
        "PALADIN | 5 | holy-avenger | weaponName | Holy Avenger is not played yet: they fight with the Longsword."
    })
    void aPersonIsToldWhatTheHeroHasInPlaceOfAnItemThatIsNotPlayed(
            BuildClass c, int level, String slug, String field, String text) {
        assertThat(view(with(level, c, slug)).notes())
                .filteredOn(note -> "item-not-worn-instead".equals(note.code()))
                .extracting(HeroView.Note::field, HeroView.Note::text)
                .containsExactly(tuple(field, text));
    }

    private static PartyMemberSpec.Hero onASheet(int level, AbilityScores sheet, String... slugs) {
        return new PartyMemberSpec.Hero(
                null, null, level, null, sheet, GenomeInput.of(BuildClass.FIGHTER), List.of(), null, List.of(), null, items(slugs), null);
    }

    /** A fighter of Strength 10: mithral lets it wear Splint Armor, and the gauntlets make it strong enough for it. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "mithral-armor | Mithral Armor gives 17; without it they would wear Scale Mail with 14.",
        "gauntlets-of-ogre-power | With their items they wear Splint Armor; without them they would wear Scale Mail."
    })
    void aPersonIsToldWhenAnItemChangesTheArmorWorn(String slug, String text) {
        assertThat(view(onASheet(5, AbilityScores.of(10, 10, 14, 10, 12, 8), slug)).notes())
                .filteredOn(note -> "armor-changed".equals(note.code()))
                .extracting(HeroView.Note::text)
                .containsExactly(text);
    }

    /** Studded Leather gives this ranger more than any armor of mithral would: it keeps it, and is told why. */
    @Test
    void mithralNeverCostsArmorClass() {
        HeroView view = view(with(8, BuildClass.RANGER, "mithral-armor"));
        HeroView bare = view(with(8, BuildClass.RANGER));

        assertThat(view)
                .extracting(HeroView::armorName, HeroView::ac)
                .containsExactly("Studded Leather Armor", bare.ac());
        assertThat(view.fidelity().entries())
                .filteredOn(entry -> "item".equals(entry.of()))
                .extracting(HeroView.Graded::grade, HeroView.Graded::text)
                .containsExactly(tuple("no-effect", "Mithral Armor changes nothing for them: no armor of mithral would give them"
                        + " more than their Studded Leather Armor."));
        assertThat(view.notes()).filteredOn(note -> "armor-changed".equals(note.code())).isEmpty();
    }

    @Test
    void aPersonIsToldWhenTheArmorThatIsAnItemGivesLessThanTheArmorWithoutIt() {
        assertThat(view(with(11, BuildClass.FIGHTER, ELVEN)).notes())
                .filteredOn(note -> "armor-changed".equals(note.code()))
                .extracting(HeroView.Note::text)
                .containsExactly("Elven Chain gives 17; without it they would wear Plate Armor with 18.");
        // A rogue wears the same Studded Leather without it, and gains a point.
        assertThat(view(with(5, BuildClass.ROGUE, "glamoured-studded-leather")).notes())
                .extracting(HeroView.Note::code)
                .doesNotContain("armor-changed", "item-not-worn-instead")
                .isEmpty();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "TANK | | | items and species",
        "TANK | skilled | | items and species",
        "TANK | | ring-of-protection | feats and species",
        "TANK | skilled | ring-of-protection | the species"
    })
    void aRoleLeavesToThePersonWhatTheyHaveNotNamed(Role role, String feat, String slug, String missing) {
        List<PartyMemberSpec.FeatPick> feats = feat == null
                ? List.of()
                : List.of(new PartyMemberSpec.FeatPick(feat, "other", null, null, List.of(), null, null));
        PartyMemberSpec.Hero spec = new PartyMemberSpec.Hero(null, null, 5, role, null, GenomeInput.of(BuildClass.FIGHTER),
                List.of(), null, feats, null, slug == null ? List.of() : items(slug), null);

        String said = view(spec).notes().stream()
                .filter(note -> "role-incomplete".equals(note.code()))
                .map(HeroView.Note::text)
                .findFirst()
                .orElseThrow();
        assertThat(said).contains(missing).endsWith("not chosen yet");
        assertThat(said.startsWith("feats, items")).isEqualTo(feat == null && slug == null);
    }

    @Test
    void aMagicShieldGoesOnTheArmAndTurnsTheGripToOneHand() {
        HeroView view = view(hero(5, gear(BuildClass.FIGHTER, "Longsword", null, null, null), items(SHIELD_1)));
        HeroView asked = view(hero(5, gear(BuildClass.FIGHTER, "Longsword", null, true, null), List.of()));

        assertThat(view).extracting(HeroView::shield, HeroView::twoHanded, HeroView::fightingStyle)
                .containsExactly(true, false, asked.fightingStyle());
        assertThat(view.from().shield()).isEqualTo(HeroView.Source.USER);
        assertThat(view.ac()).isEqualTo(asked.ac() + 1);
    }

    @Test
    void aCastersSecondPathTakesTheBonusOfAMagicWeapon() {
        HeroView bare = view(with(5, BuildClass.CLERIC, CLOAK));
        HeroView with = view(with(5, BuildClass.CLERIC, WEAPON_1));

        assertThat(with.attacks()).isNotEmpty();
        assertThat(with.attacks().get(0).weapon()).isEqualTo("Mace");
        assertThat(with.attacks().get(0).toHit()).isEqualTo(bare.attacks().get(0).toHit() + 1);
    }

    // ---- what the fight is ---------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "PALADIN | holy-avenger,dwarven-plate,animated-shield",
        "WIZARD | wand-of-magic-missiles,bag-of-holding,cloak-of-displacement",
        "ROGUE | sun-blade,adamantine-armor,boots-of-speed"
    })
    void itemsThatAreNotPlayedLeaveTheFightAsItWas(BuildClass c, String slugs) {
        EncounterResult with = fights(40, with(5, c, slugs.split(",")));
        EncounterResult without = fights(40, with(5, c));

        assertThat(with.log().events()).isNotEmpty().isEqualTo(without.log().events());
        assertThat(with.winRate()).isEqualTo(without.winRate());
        assertThat(with.members())
                .isNotEmpty()
                .usingRecursiveFieldByFieldElementComparatorIgnoringFields("hero")
                .isEqualTo(without.members());
    }

    @Test
    void aPlayedItemChangesTheFight() {
        assertThat(fights(40, with(5, BuildClass.FIGHTER, "weapon-3")).log().events())
                .isNotEmpty()
                .isNotEqualTo(fights(40, with(5, BuildClass.FIGHTER)).log().events());
    }
}
