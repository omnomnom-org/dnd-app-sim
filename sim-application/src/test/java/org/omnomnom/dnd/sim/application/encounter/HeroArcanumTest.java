package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.application.content.ContentCatalogs;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.application.execution.SimulationExecutor;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;

/** A warlock's Mystic Arcanum as a request names it and the answer tells of it, and Words of Creation beside it. */
class HeroArcanumTest {

    private static final String FINGER = "finger-of-death";
    private static final String ARCANUM_ROW = "Mystic Arcanum";

    private static final List<String> STANDARD_ARCANA =
            List.of("circle-of-death", FINGER, "befuddlement", "weird");

    private static ContentCatalogs catalogs;
    /** Of the longer standard lists, which nobody plays yet: a standard warlock has Arcana in them. */
    private static ContentCatalogs longer;
    private static SimulationExecutor executor;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalogs = ContentCatalogs.load(source, HeroHabits.RULES_25);
            longer = ContentCatalogs.load(source, HeroHabits.RULES_26);
        }
        executor = new SimulationExecutor(1, 4);
    }

    @AfterAll
    static void close() {
        executor.close();
    }

    private static PartyMemberSpec.Hero hero(int level, BuildClass c, SpellPicks picks) {
        List<PartyMemberSpec.SpellsChoice> spells = picks == null ? List.of() : List.of(new PartyMemberSpec.SpellsChoice(null, picks));
        return new PartyMemberSpec.Hero(null, null, level, null, null, GenomeInput.of(c), spells);
    }

    private static SpellPicks arcanum(String... ids) {
        return new SpellPicks(null, null, null, List.of(ids));
    }

    private static HeroView view(PartyMemberSpec.Hero spec) {
        return view(catalogs, spec);
    }

    private static HeroView view(ContentCatalogs own, PartyMemberSpec.Hero spec) {
        return HeroResolver.resolve(spec, "hero", "party[0]", own.heroes(spec.level()).martial()).view();
    }

    private static HeroView.SpellEntry entry(PartyMemberSpec.Hero spec) {
        return view(spec).spells().getFirst();
    }

    private static List<String> names(PartyMemberSpec.Hero spec) {
        return view(spec).fidelity().entries().stream().map(HeroView.Graded::name).toList();
    }

    private static HeroView.Graded graded(PartyMemberSpec.Hero spec, String name) {
        return view(spec).fidelity().entries().stream().filter(e -> e.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void theArcanumStandsBesideThePreparedSpells() {
        HeroView.SpellEntry entry = entry(hero(13, BuildClass.WARLOCK, arcanum(FINGER)));

        assertThat(entry.mysticArcanum()).containsExactly(FINGER);
        assertThat(entry.prepared()).isNotEmpty().doesNotContain(FINGER);
        assertThat(entry.from().mysticArcanum()).isEqualTo(HeroView.Source.USER);
        assertThat(entry.from().prepared()).isEqualTo(HeroView.Source.STANDARD);
        assertThat(entry.allowed()).isEqualTo(new HeroView.SpellAllowed(4, 12));
    }

    @Test
    void theRowStepsAsideAndTheSpellSaysHowMuchOfItIsPlayed() {
        PartyMemberSpec.Hero warlock = hero(13, BuildClass.WARLOCK, arcanum(FINGER));

        assertThat(names(warlock)).isNotEmpty().doesNotContain(ARCANUM_ROW);
        assertThat(graded(warlock, FINGER).grade()).isEqualTo("partial");
        assertThat(graded(warlock, "spells").text()).contains("1 of 2 Mystic Arcanum");
    }

    @Test
    void aWarlockWhoNamesNoArcanumIsToldSoAndHasNoListOfIt() {
        PartyMemberSpec.Hero silent = hero(13, BuildClass.WARLOCK, null);
        PartyMemberSpec.Hero other = hero(13, BuildClass.WARLOCK, new SpellPicks(null, List.of("hex"), null));

        for (PartyMemberSpec.Hero warlock : List.of(silent, other)) {
            assertThat(entry(warlock).mysticArcanum()).isNull();
            assertThat(graded(warlock, ARCANUM_ROW))
                    .extracting(HeroView.Graded::grade, HeroView.Graded::text)
                    .containsExactly("not-played", "Without a spell named for Mystic Arcanum, they have none of level 6 or higher.");
        }
        assertThat(entry(other).from().mysticArcanum()).isNull();
        assertThat(graded(other, "spells").text()).doesNotContain("Arcanum");
    }

    @Test
    void anArcanumNamedEmptyIsShownEmpty() {
        PartyMemberSpec.Hero warlock = hero(13, BuildClass.WARLOCK, arcanum());

        assertThat(entry(warlock).mysticArcanum()).isEmpty();
        assertThat(graded(warlock, "spells").text()).contains("0 of 2 Mystic Arcanum");
        assertThat(names(warlock)).contains(ARCANUM_ROW);
    }

    /** The arcanum takes no slot, so it says nothing of where the slots go. */
    @Test
    void theSlotsAreStillSaidToGoToLowerSpells() {
        PartyMemberSpec.Hero warlock = hero(13, BuildClass.WARLOCK, new SpellPicks(null, List.of("hex"), null, List.of(FINGER)));

        assertThat(graded(warlock, "spells").text()).contains("Slots above level 3 go to lower spells.");
    }

    @Test
    void theArcanumIsCastOnceInAFight() {
        EncounterResult result = new EncounterService(catalogs, executor).simulate(new EncounterCommand(null,
                List.of(hero(13, BuildClass.WARLOCK, arcanum(FINGER))),
                List.of(new EncounterCommand.EnemyGroup("troll", 3)), null, null, 4, 11L, 30, true, 0));

        assertThat(result.log().events().stream()
                .filter(e -> e instanceof CombatEvent.SpellCast(var caster, String spell, var slot, var targets, var damage,
                        var taken, var healing, var cost) && "Finger of Death".equals(spell))
                .count()).isEqualTo(1);
    }

    @Test
    void theStandardArcanaOfTheLongerListsStandApartFromThePreparedSpells() {
        PartyMemberSpec.Hero silent = hero(17, BuildClass.WARLOCK, null);

        HeroView.SpellEntry entry = view(longer, silent).spells().getFirst();

        assertThat(entry.mysticArcanum()).containsExactlyElementsOf(STANDARD_ARCANA);
        assertThat(entry.prepared()).isNotEmpty().doesNotContainAnyElementsOf(STANDARD_ARCANA);
        assertThat(entry.alwaysPrepared()).isNotEmpty().doesNotContainAnyElementsOf(STANDARD_ARCANA);
    }

    /** A warlock who names its other spells keeps the standard Arcana, and is told that it has and casts them. */
    @Test
    void theStandardArcanaOfTheLongerListsCountAsHeldSpells() {
        PartyMemberSpec.Hero warlock = hero(17, BuildClass.WARLOCK, new SpellPicks(null, List.of("hex"), null));

        HeroView view = view(longer, warlock);

        assertThat(view.spells().getFirst().mysticArcanum()).containsExactlyElementsOf(STANDARD_ARCANA);
        assertThat(view.fidelity().entries())
                .filteredOn(e -> e.name().equals("spells"))
                .singleElement()
                .extracting(HeroView.Graded::text)
                .asString()
                .contains("4 of 4 Mystic Arcanum; 6 of these 6 are played");
    }

    @Test
    void theStandardArcanaOfTheLongerListsAreEachCastOnceInAFight() {
        EncounterResult result = new EncounterService(longer, executor).simulate(new EncounterCommand(null,
                List.of(hero(17, BuildClass.WARLOCK, null)),
                List.of(new EncounterCommand.EnemyGroup("troll", 6)), null, null, 4, 11L, 30, true, 0));

        List<String> cast = result.log().events().stream()
                .filter(CombatEvent.SpellCast.class::isInstance)
                .map(e -> ((CombatEvent.SpellCast) e).spell())
                .toList();
        assertThat(cast.stream().filter(Set.of("Circle of Death", "Finger of Death", "Befuddlement", "Weird")::contains))
                .isNotEmpty()
                .doesNotHaveDuplicates();
    }

    /** Words of Creation gives a second target, which is not played: the two words are only partly played for such a bard. */
    @Test
    void theWordsOfCreationAreSaidOfTheTwoWordsThemselves() {
        PartyMemberSpec.Hero bard = hero(20, BuildClass.BARD, new SpellPicks(null, List.of("healing-word"), null));

        assertThat(names(bard)).isNotEmpty().doesNotContain("Words of Creation");
        for (String word : List.of("power-word-heal", "power-word-kill")) {
            assertThat(graded(bard, word).grade()).as(word).isEqualTo("partial");
            assertThat(graded(bard, word).text()).as(word).contains("Words of Creation gives them no second target.");
        }
        assertThat(names(hero(20, BuildClass.BARD, null))).contains("Words of Creation");
    }
}
