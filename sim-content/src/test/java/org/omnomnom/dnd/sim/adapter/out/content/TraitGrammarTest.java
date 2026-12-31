package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Row;
import tools.jackson.databind.JsonNode;

/** A trait is recognized by its name and by every word of its text, and never by less. */
class TraitGrammarTest {

    private static final String TRAIT = "trait";
    private static final String RESISTS = "If the dragon fails a saving throw, it can choose to succeed instead.";
    private static final String PARRIES = "Trigger: The knight is hit by a melee attack roll while holding a weapon. Response: The knight adds "
            + "2 to its AC against that attack, possibly causing it to miss.";

    private static Row row(String section, String name, String usage, String text) {
        return new Row(section, name, usage, null, null, text, List.of());
    }

    private static String read(String slug, Row row) {
        return TraitGrammar.read(slug, row).map(JsonNode::toString).map(s -> s.replace('"', '\'')).orElse("nothing");
    }

    @Test
    void whatATraitSaysGoesWithItsKind() {
        assertThat(read("adult-red-dragon", row(TRAIT, "Legendary Resistance", "3/Day", RESISTS))).isEqualTo("{'kind':'legendary-resistance','uses':3}");
        assertThat(read("knight", row("reaction", "Parry", null, PARRIES))).isEqualTo("{'kind':'parry','acBonus':2}");
        assertThat(read("knight", row("reaction", "Riposte", null, PARRIES
                + " On a miss, the knight makes one Great Sword attack against the triggering creature if within range.")))
                .isEqualTo("{'kind':'parry','acBonus':2,'counter':'Great Sword'}");
        assertThat(read("clay-golem", row(TRAIT, "Acid Absorption", null, "Whenever the golem is subjected to Acid damage, it takes no damage "
                + "and instead regains a number of Hit Points equal to the Acid damage dealt."))).isEqualTo("{'kind':'absorption','type':'acid'}");
        assertThat(read("boar", row(TRAIT, "Bloodied Fury", null, "While Bloodied, the boar has Advantage on attack rolls."))).isEqualTo("'bloodied-fury'");
        assertThat(read("giant-boar", row(TRAIT, "Bloodied Fury", null, "The boar has Advantage on melee attack rolls while it is Bloodied.")))
                .isEqualTo("'bloodied-melee-fury'");
    }

    @Test
    void aRowOfAnotherNameOrInAnotherSectionIsLeftToTheGenerator() {
        assertThat(TraitGrammar.read("knight", row(TRAIT, "Brave", null, "The knight is brave."))).isEmpty();
        assertThat(TraitGrammar.read("knight", row("action", "Parry", null, "The knight parries."))).isEqualTo(Optional.empty());
    }

    /** One word more, another creature's name, another number: what would then be played is not what is written. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Magic Resistance | The dragon has Advantage on saving throws against spells.
            Magic Resistance | The knight has Advantage on saving throws against spells and other magical effects.
            Agile            | The dragon doesn't provoke an Opportunity Attack when it moves out of an enemy's reach. It is quick.
            Fire Absorption  | Whenever the dragon is subjected to Fire damage, it regains a number of Hit Points equal to the Cold damage dealt.
            Undead Fortitude | If damage reduces the dragon to 0 Hit Points, it makes a Constitution saving throw (DC 10 plus the damage taken) \
            unless the damage is Radiant or from a Critical Hit. On a successful save, the dragon drops to 1 Hit Point instead.
            """)
    void anyOtherTextUnderAKnownNameStopsTheGenerator(String name, String text) {
        Row row = row(TRAIT, name, null, text);
        assertThatThrownBy(() -> TraitGrammar.read("adult-red-dragon", row))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("adult-red-dragon / " + name);
    }

    @ParameterizedTest
    @CsvSource(nullValues = "none", value = {"none", "Recharge 5-6", "3/Day Each"})
    void aLegendaryResistanceWithoutANumberADayStopsTheGenerator(String usage) {
        Row row = row(TRAIT, "Legendary Resistance", usage, RESISTS);
        assertThatThrownBy(() -> TraitGrammar.read("adult-red-dragon", row)).isInstanceOf(IllegalStateException.class).hasMessageContaining("how often a day");
    }

    // ---- the conditions of an attack --------------------------------------------------------------------

    @Test
    void aConditionOnTheRollIsReadWholeOrNotAtAll() {
        assertThat(WhenGrammar.advantage("bugbear-warrior", "with Advantage if the target is Grappled by the bugbear")).contains("target-held");
        assertThat(WhenGrammar.advantage("bugbear-warrior", "with Advantage if the target is Grappled by the ogre")).isEmpty();
        assertThat(WhenGrammar.advantage("bugbear-warrior", "with Advantage if the target is Grappled by the bugbear or Prone")).isEmpty();
        assertThat(WhenGrammar.advantage("shark", "with Advantage if the target doesn't have all its Hit Points")).contains("target-hurt");
        assertThat(WhenGrammar.advantage("doppelganger", "with Advantage during the first round of each combat")).contains("first-round");
    }

    @Test
    void damageForAConditionIsReadWithWhatComesAfterIt() {
        WhenGrammar.Sometimes bite = WhenGrammar.damage("mimic", "\u2014or 12 (2d8 + 3) Piercing damage if the target is Grappled by the mimic"
                + "\u2014plus 4 (1d8) Acid damage. It is sticky.").orElseThrow();
        assertThat(bite).isEqualTo(new WhenGrammar.Sometimes(new MonsterMechanicsGenerator.Damage(12, "Piercing"), "target-held", true, ". It is sticky."));
        WhenGrammar.Sometimes cut = WhenGrammar.damage("goblin", ", plus 2 (1d4) Slashing damage if the attack roll had Advantage.").orElseThrow();
        assertThat(cut).isEqualTo(new WhenGrammar.Sometimes(new MonsterMechanicsGenerator.Damage(2, "Slashing"), "advantage", false, "."));
        assertThat(WhenGrammar.damage("goat", ", or 2 (1d4) Bludgeoning damage if the goat moved 20+ feet straight toward the target.")).isEmpty();
        assertThat(WhenGrammar.damage("goat", ", or 2 (1d4) Bludgeoning damage if the target is Bloodied and the goat is angry.")).isEmpty();
        assertThat(WhenGrammar.damage("goat", ". It bleats.")).isEmpty();
    }
}
