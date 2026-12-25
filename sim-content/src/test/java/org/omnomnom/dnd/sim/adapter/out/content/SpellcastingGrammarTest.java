package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Row;
import org.omnomnom.dnd.sim.adapter.out.content.SpellcastingGrammar.Ledger;
import org.omnomnom.dnd.sim.adapter.out.content.SpellcastingGrammar.Listed;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the generator reads of the spells a monster casts. The dragons are the seed's; the stat blocks of the "test-dragon" are
 * invented.
 */
class SpellcastingGrammarTest {

    private static final String SLUG = "test-dragon";
    private static final String CASTS =
            "The dragon casts one of the following spells, requiring no Material components and using Charisma as the spellcasting ability ";
    private static final String DC_17 = CASTS + "(spell save DC 17):";
    private static final String SPIKES = "The dragon uses Spellcasting to cast Mind Spike";
    private static final Listed MIND_SPIKE = new Listed("Mind Spike", 2, "at_will", false);
    private static final Listed FIREBALL = new Listed("Fireball", 3, "1/day", false);
    private static final Listed ACID_ARROW = new Listed("Acid Arrow", 2, "at_will", true);
    private static final Listed MAGE_HAND = new Listed("Mage Hand", 0, "at_will", false);
    private static final Ledger TRICKS = new Ledger(Set.of("Mage Hand"), Set.of());
    private static final Map<String, MonsterMechanics> MECHANICS = MonsterMechanicsFile.load();

    private static ObjectNode json(String singleQuoted) {
        return (ObjectNode) JsonMapper.builder().build().readTree(singleQuoted.replace('\'', '"'));
    }

    private static Row row(String section, String name, String text, Listed... spells) {
        return new Row(section, name, null, null, null, text, List.of(), List.of(spells));
    }

    private static Row spellcasting(String text, Listed... spells) {
        return row("action", "Spellcasting", text, spells);
    }

    private static String action(Row row, ObjectNode multiattack, Ledger ledger) {
        return SpellcastingGrammar.action(SLUG, List.of(row), multiattack, null, ledger).orElseThrow().toString().replace('"', '\'');
    }

    private static String option(String text, Row... others) {
        ObjectNode option = json("{'name':'Jolt'}");
        List<Row> rows = new ArrayList<>(List.of(others));
        Row row = row("legendary_action", "Jolt", text, MIND_SPIKE);
        rows.add(row);
        SpellcastingGrammar.option(SLUG, row, rows, option);
        return option.toString().replace('"', '\'');
    }

    // ---- the action ----------------------------------------------------------------------------

    @Test
    void theActionHasItsDcItsBonusAndEachSpellWithItsLevelAndItsLimit() {
        assertThat(action(spellcasting(CASTS + "(spell save DC 17, +9 to hit with spell attacks):", ACID_ARROW, MAGE_HAND, FIREBALL),
                json("{'replacements':[{'count':1,'abilities':[{'spell':'Acid Arrow','level':3}]}]}"), TRICKS))
                .isEqualTo("{'dc':17,'attackBonus':9,'spells':{'Acid Arrow':{'level':3},'Fireball':{'level':3,'perDay':1}},'setAside':['Mage Hand']}");
        // "The owl casts one of the following spells, ... using Wisdom as the spellcasting ability:" asks nobody for a save.
        assertThat(action(spellcasting("The owl casts one of the following spells, requiring no spell components and using Wisdom as the "
                + "spellcasting ability:", MAGE_HAND), null, TRICKS)).isEqualTo("{'spells':{},'setAside':['Mage Hand']}");
    }

    @Test
    void aSpellOfTheMultiattackGetsTheLevelItIsCastAt() {
        ObjectNode multiattack = json("{'replacements':[{'count':1,'abilities':[{'use':'Slowing Breath'},{'spell':'Mind Spike'}]}]}");
        assertThat(action(spellcasting(DC_17, MIND_SPIKE), multiattack, TRICKS)).isEqualTo("{'dc':17,'spells':{'Mind Spike':{'level':2}}}");
        assertThat(multiattack.toString().replace('"', '\''))
                .isEqualTo("{'replacements':[{'count':1,'abilities':[{'use':'Slowing Breath'},{'spell':'Mind Spike','level':2}]}]}");
    }

    @Test
    void whatItCannotReadStopsTheGenerator() {
        Map<String, Row> unread = Map.of(
                "other words", spellcasting("The dragon casts a spell of its choice.", MIND_SPIKE),
                "no list", spellcasting(DC_17),
                "an odd limit", spellcasting(DC_17, new Listed("Fireball", 3, "1/week", false)),
                "a spell attack without a bonus", spellcasting(DC_17, ACID_ARROW));
        unread.forEach((why, row) -> assertThatThrownBy(() -> action(row, null, TRICKS)).as(why).isInstanceOf(IllegalStateException.class));
    }

    @Test
    void aMultiattackCastsNothingThatTheListDoesNotHaveAndNothingBelowItsLevel() {
        Row knowsSpikes = spellcasting(DC_17, MIND_SPIKE);
        ObjectNode fear = json("{'replacements':[{'count':1,'abilities':[{'spell':'Fear'}]}]}");
        assertThatThrownBy(() -> action(knowsSpikes, fear, TRICKS)).hasMessageContaining("does not have: Fear");
        ObjectNode tooLow = json("{'replacements':[{'count':1,'abilities':[{'spell':'Mind Spike','level':1}]}]}");
        assertThatThrownBy(() -> action(knowsSpikes, tooLow, TRICKS)).hasMessageContaining("below its own");
        ObjectNode spikes = json("{'replacements':[{'count':1,'abilities':[{'spell':'Mind Spike'}]}]}");
        List<Row> noSpellcasting = List.of(row("action", "Bite", ""));
        assertThatThrownBy(() -> SpellcastingGrammar.action(SLUG, noSpellcasting, spikes, null, TRICKS)).hasMessageContaining("does not have: Mind Spike");
    }

    /** "(spell save DC 16)" and Scorching Ray: the overrides say for whom the bonus is worked out, and for nobody who has one or needs none. */
    @Test
    void anAttackBonusIsWorkedOutOnlyWhereTheOverridesSaySo() {
        Ledger workedOut = new Ledger(Set.of(), Set.of(SLUG));
        assertThat(action(spellcasting(DC_17, ACID_ARROW), null, workedOut)).isEqualTo("{'dc':17,'attackBonus':9,'spells':{'Acid Arrow':{'level':2}}}");
        Row printed = spellcasting(CASTS + "(spell save DC 17, +10 to hit with spell attacks):", ACID_ARROW);
        assertThatThrownBy(() -> action(printed, null, workedOut)).hasMessageContaining(SLUG);
        Row needsNone = spellcasting(DC_17, MIND_SPIKE);
        assertThatThrownBy(() -> action(needsNone, null, workedOut)).hasMessageContaining(SLUG);
    }

    // ---- legendary options ---------------------------------------------------------------------

    @Test
    void anOptionThatCastsThroughTheActionIsReadWhole() {
        Row action = spellcasting(DC_17, MIND_SPIKE);
        assertThat(option(SPIKES + ".", action)).isEqualTo("{'name':'Jolt','spell':'Mind Spike','level':2}");
        assertThat(option(SPIKES + " (level 4 version). The dragon can't take this action again until the start of its next turn.", action))
                .isEqualTo("{'name':'Jolt','spell':'Mind Spike','level':4,'oncePerRound':true}");
        assertThat(option(SPIKES + " on itself, and it can fly up to half its Fly Speed.", action))
                .isEqualTo("{'name':'Jolt','spell':'Mind Spike','level':2,'onItself':true,'move':'half-fly-speed'}");
        // More than that, or other words, and the option is a name.
        assertThat(option(SPIKES + ", and the target falls asleep.", action)).isEqualTo("{'name':'Jolt'}");
        assertThatThrownBy(() -> option("The dragon uses Spellcasting to cast Fear.", action)).hasMessageContaining("does not have: Fear");
        assertThatThrownBy(() -> option(SPIKES + " (level 1 version).", action)).hasMessageContaining("below its own");
        assertThatThrownBy(() -> option(SPIKES + ".")).hasMessageContaining("does not have: Mind Spike");
    }

    @Test
    void anOptionWithASpellOfItsOwnHasTheDcItPrints() {
        String own = "The dragon casts Mind Spike, requiring no Material components and using Charisma as the spellcasting ability (spell save DC 14).";
        assertThat(option(own + " The dragon can't take this action again until the start of its next turn."))
                .isEqualTo("{'name':'Jolt','spell':'Mind Spike','level':2,'dc':14,'oncePerRound':true}");
        String asTheAction = "The mummy casts Mind Spike (level 3 version), using the same spellcasting ability as Spellcasting.";
        assertThat(option(asTheAction, spellcasting(DC_17, FIREBALL))).isEqualTo("{'name':'Jolt','spell':'Mind Spike','level':3}");
        assertThatThrownBy(() -> option(asTheAction)).hasMessageContaining("which the stat block does not have");
        assertThatThrownBy(() -> option(own.replace("Mind Spike", "Fear"))).hasMessageContaining("does not have: Fear");
    }

    // ---- the overrides -------------------------------------------------------------------------

    @Test
    void theOverridesSetASpellAsideOnceWithAReasonAndNoneThatNobodyCasts() {
        JsonNode twice = json("{'spells':{'setAside':[{'reason':'tricks','names':['Mage Hand','Mage Hand']}]}}");
        assertThatThrownBy(() -> Ledger.of(twice)).hasMessageContaining("Mage Hand");
        JsonNode noReason = json("{'spells':{'setAside':[{'names':['Mage Hand']}]}}");
        assertThatThrownBy(() -> Ledger.of(noReason)).hasMessageContaining("without a reason");
        Map<String, List<Row>> nobody = Map.of(SLUG, List.of(spellcasting(DC_17, MIND_SPIKE)));
        assertThatThrownBy(() -> TRICKS.requireAllUsed(nobody)).hasMessageContaining("Mage Hand");
        Ledger noCaster = new Ledger(Set.of("Mind Spike"), Set.of("another-dragon"));
        assertThatThrownBy(() -> noCaster.requireAllUsed(nobody)).hasMessageContaining("another-dragon");
        new Ledger(Set.of("Mind Spike"), Set.of(SLUG)).requireAllUsed(nobody);
    }

    @Test
    void aRowIsSetAsideWithAllOfItsSpellsAndHoldsTheSpellsItsTextNames() {
        assertThat(TRICKS.setsAsideAllOf(SLUG, spellcasting(DC_17, MAGE_HAND))).isTrue();
        assertThat(TRICKS.setsAsideAllOf(SLUG, spellcasting(DC_17, MAGE_HAND, FIREBALL))).isFalse();
        assertThat(TRICKS.setsAsideAllOf(SLUG, row("action", "Bite", "The dragon bites."))).isFalse();
        String coven = "While near two allies, the hag can cast one of the following spells, using Intelligence (spell save DC 11): Fireball, or Mage Hand. More.";
        assertThat(TRICKS.setsAsideAllOf(SLUG, row("trait", "Coven Magic", coven, MAGE_HAND, FIREBALL))).isFalse();
        Row other = row("trait", "Coven Magic", coven, MAGE_HAND, MIND_SPIKE);
        assertThatThrownBy(() -> TRICKS.setsAsideAllOf(SLUG, other)).hasMessageContaining("the seed lists");
    }

    /** "Spike (level 5 version). The dragon can't take this action again until the start of its next turn." */
    @Test
    void aStrayRowIsTakenOutForAReason() {
        Map<String, List<Row>> statBlocks = new LinkedHashMap<>(Map.of(SLUG, new ArrayList<>(List.of(row("action", "Bite", ""), row("action", "Stray", "")))));
        MonsterMechanicsGenerator.dropStrayRows(json("{'note':'why','test-dragon':{'Stray':'a line break'}}"), statBlocks);
        assertThat(statBlocks.get(SLUG)).extracting(Row::name).containsExactly("Bite");
        for (String wrong : List.of("{'test-dragon':{'Stray':'again'}}", "{'test-dragon':{'Bite':''}}", "{'another-dragon':{'Bite':'who'}}")) {
            JsonNode strayRows = json(wrong);
            assertThatThrownBy(() -> MonsterMechanicsGenerator.dropStrayRows(strayRows, statBlocks)).as(wrong).isInstanceOf(IllegalStateException.class);
        }
        assertThat(MECHANICS.get("ancient-copper-dragon").legendaryOptions()).extracting(MonsterMechanics.LegendaryOption::name)
                .containsExactly("Giggling Magic", "Mind Jolt", "Pounce");
    }

    // ---- the dragons of the seed ---------------------------------------------------------------

    /** What a dragon casts, in one line: its DC and bonus, its spells, what the Multiattack casts and what its legendary actions cast. */
    private static String told(String slug) {
        MonsterMechanics m = MECHANICS.get(slug);
        MonsterMechanics.Spellcasting s = m.spellcasting();
        String own = s == null ? "none" : s.dc() + "/" + s.attackBonus() + " " + s.spells().stream()
                .map(l -> told(l.spell()) + (l.usesPerDay() == null ? "" : " " + l.usesPerDay() + "/day")).collect(Collectors.joining(", "));
        String inTheRoutine = m.replacements().stream().flatMap(r -> r.spells().stream()).map(SpellcastingGrammarTest::told).collect(Collectors.joining(", "));
        String legendary = m.legendaryOptions().stream().filter(o -> o.cast() != null)
                .map(o -> o.name() + ": " + told(o.cast().spell()) + (o.cast().onItself() ? " on itself" : "") + (o.cast().thenFlies() ? " and flies" : "")
                        + (o.cast().dc() == null ? "" : " DC " + o.cast().dc()) + (o.oncePerRound() ? " 1x" : ""))
                .collect(Collectors.joining(", "));
        return own + " | " + inTheRoutine + " | " + legendary;
    }

    private static String told(MonsterMechanics.Spell spell) {
        return spell.name() + " " + spell.level();
    }

    @Test
    void everyDragonCastsWhatItsStatBlockSays() {
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("adult-black", "17/9 Acid Arrow 3, Fear 3, Vitriolic Sphere 4 1/day | Acid Arrow 3 | Frightful Presence: Fear 3 1x");
        expected.put("ancient-black", "21/13 Acid Arrow 4, Fear 3, Vitriolic Sphere 4 1/day | Acid Arrow 4 | Frightful Presence: Fear 3 1x");
        expected.put("adult-blue", "18/null Invisibility 2, Shatter 2 | Shatter 2 | Cloaked Flight: Invisibility 2 on itself and flies 1x, Sonic Boom: Shatter 2 1x");
        expected.put("ancient-blue", "22/null Invisibility 2, Shatter 3 | Shatter 3 | Cloaked Flight: Invisibility 2 on itself and flies 1x, Sonic Boom: Shatter 3 1x");
        // The text of the brass dragons prints no bonus: it is worked out.
        expected.put("adult-brass", "16/8 Scorching Ray 2 | Scorching Ray 2 | Blazing Light: Scorching Ray 2");
        expected.put("ancient-brass", "20/12 Scorching Ray 3 | Scorching Ray 3 | Blazing Light: Scorching Ray 3");
        // "spell save DC 17, +10 to hit with spell attacks"
        expected.put("adult-bronze", "17/10 Guiding Bolt 2 | Guiding Bolt 2 | Guiding Light: Guiding Bolt 2");
        expected.put("ancient-bronze", "22/14 Guiding Bolt 2 | Guiding Bolt 2 | Guiding Light: Guiding Bolt 2");
        expected.put("adult-copper", "17/null Mind Spike 4 | Mind Spike 4 | Mind Jolt: Mind Spike 4 1x");
        expected.put("ancient-copper", "21/null Mind Spike 5 | Mind Spike 5 | Mind Jolt: Mind Spike 4 1x");
        expected.put("adult-gold", "21/13 Guiding Bolt 2, Flame Strike 5 1/day | Guiding Bolt 2 | Guiding Light: Guiding Bolt 2");
        expected.put("ancient-gold", "24/16 Guiding Bolt 4, Flame Strike 5 1/day | Guiding Bolt 4 | Guiding Light: Guiding Bolt 4");
        expected.put("adult-green", "17/null Mind Spike 3 | Mind Spike 3 | Mind Invasion: Mind Spike 3");
        expected.put("ancient-green", "21/null Mind Spike 5 | Mind Spike 5 | Mind Invasion: Mind Spike 5");
        expected.put("adult-red", "20/12 Command 2, Scorching Ray 2, Fireball 3 1/day | Scorching Ray 2 | Commanding Presence: Command 2 1x, Fiery Rays: Scorching Ray 2 1x");
        expected.put("ancient-red", "23/15 Command 2, Scorching Ray 3, Fireball 3 1/day | Scorching Ray 3 | Commanding Presence: Command 2 1x, Fiery Rays: Scorching Ray 3 1x");
        expected.put("adult-silver", "19/11 Hold Monster 5, Ice Knife 1, Ice Storm 4 1/day | Ice Knife 1 | Chill: Hold Monster 5 1x");
        expected.put("ancient-silver", "23/15 Hold Monster 5, Ice Knife 2, Ice Storm 4 1/day | Ice Knife 2 | Chill: Hold Monster 5 1x");
        expected.put("adult-white", "none |  | Frightful Presence: Fear 3 DC 14 1x");
        expected.put("ancient-white", "none |  | Frightful Presence: Fear 3 DC 18 1x");
        expected.forEach((dragon, spells) -> assertThat(told(dragon + "-dragon")).as(dragon).isEqualTo(spells));
        assertThat(MECHANICS.keySet().stream().filter(slug -> slug.endsWith("-dragon") && !slug.equals("half-dragon"))
                .filter(slug -> !told(slug).equals("none |  | "))).hasSize(expected.size());
    }

    /** The spells that the fourteen entries of the dragons are about; whatever else a dragon casts is set aside. */
    @Test
    void theDragonsCastFourteenSpellsThatMatterInAFight() {
        Set<String> spells = new LinkedHashSet<>();
        MECHANICS.forEach((slug, m) -> {
            if (slug.endsWith("-dragon") && m.spellcasting() != null) {
                m.spellcasting().spells().forEach(listed -> spells.add(listed.spell().name()));
            }
        });
        assertThat(spells).containsExactlyInAnyOrder("Acid Arrow", "Command", "Fear", "Fireball", "Flame Strike", "Guiding Bolt", "Hold Monster",
                "Ice Knife", "Ice Storm", "Invisibility", "Mind Spike", "Scorching Ray", "Shatter", "Vitriolic Sphere");
    }

    @Test
    void theOtherCastersAreReadTheSameWay() {
        assertThat(told("lich")).startsWith("20/null Dispel Magic 3, Fireball 3, Invisibility 2, Lightning Bolt 3").endsWith("| Frightening Gaze: Fear 3 1x");
        assertThat(told("vampire-vampire")).isEqualTo("none |  | Beguile: Command 1 DC 17 1x");
        assertThat(told("mummy-lord")).endsWith("| Dread Command: Command 2 1x");
        assertThat(MECHANICS.get("dryad").routines().getFirst().steps().get(1).spells()).containsExactly(new MonsterMechanics.Spell("Charm Monster", 4));
        assertThat(MECHANICS.values().stream().filter(m -> m.spellcasting() != null)).hasSize(48);
        assertThat(MECHANICS.get("giant-owl").spellcasting().dc()).isNull();
    }
}
