package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Damage;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Row;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;

/** A trait is recognized by its name and by every word of its text, and never by less. */
class TraitGrammarTest {

    private static final String TRAIT = "trait";
    private static final String BONUS_ACTION = "bonus_action";
    private static final String RESISTS = "If the dragon fails a saving throw, it can choose to succeed instead.";
    private static final String PARRIES = "Trigger: The knight is hit by a melee attack roll while holding a weapon. Response: The knight adds "
            + "2 to its AC against that attack, possibly causing it to miss.";

    private static Row row(String section, String name, String usage, String text) {
        return new Row(section, name, usage, null, null, text, List.of());
    }

    /** With 3d8 Fire damage in the seed's columns. */
    private static Row aura(String name, String text) {
        return new Row(TRAIT, name, null, null, null, text, List.of(new Damage(13, "Fire")));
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
    void whatMovesAMonsterIsReadWithHowFar() {
        assertThat(read("troll", row(BONUS_ACTION, "Charge", null, "The troll moves up to half its Speed straight toward an enemy it can see.")))
                .isEqualTo("{'kind':'charge','speed':'half'}");
        assertThat(read("xorn", row(BONUS_ACTION, "Charge", null, "The xorn moves up to its Speed or Burrow Speed straight toward an enemy it can sense.")))
                .isEqualTo("{'kind':'charge','speed':'full'}");
        assertThat(read("gnoll-warrior", row(BONUS_ACTION, "Rampage", "1/Day", "Immediately after dealing damage to a creature that is already Bloodied, "
                + "the gnoll moves up to half its Speed, and it makes one Rend attack."))).isEqualTo("{'kind':'rampage','attack':'Rend'}");
        assertThat(read("giant-hyena", row(BONUS_ACTION, "Rampage", "1/Day", "Immediately after dealing damage to a creature that was already Bloodied, "
                + "the hyena can move up to half its Speed, and it makes one Bite attack."))).isEqualTo("{'kind':'rampage','attack':'Bite'}");
        assertThat(read("blink-dog", row(BONUS_ACTION, "Teleport", "Recharge 4\u20136", "The dog teleports up to 40 feet to an unoccupied space it can see.")))
                .isEqualTo("{'kind':'teleport','rangeFt':40}");
        assertThat(read("balor", row(BONUS_ACTION, "Teleport", null, "The balor teleports itself or a willing demon within 10 feet of itself up to 60 feet "
                + "to an unoccupied space the balor can see."))).isEqualTo("{'kind':'teleport','rangeFt':60}");
        assertThat(read("nalfeshnee", row("action", "Teleport", null, "The nalfeshnee teleports up to 120 feet to an unoccupied space it can see.")))
                .isEqualTo("{'kind':'teleport','rangeFt':120}");
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            Charge   | The troll moves up to its Speed straight toward an enemy it can see.
            Charge   | The troll moves up to half its Speed straight toward an enemy it can see, and makes one Rend attack.
            Rampage  | Immediately after dealing damage to a creature, the troll moves up to half its Speed, and it makes one Rend attack.
            Teleport | The troll teleports up to 40 feet to an unoccupied space it can see and has Advantage on its next attack roll.
            """)
    void aMoveWithAnotherTextStopsTheGenerator(String name, String text) {
        Row row = row(BONUS_ACTION, name, null, text);
        assertThatThrownBy(() -> TraitGrammar.read("troll", row)).isInstanceOf(IllegalStateException.class).hasMessageContaining("troll / " + name);
    }

    @Test
    void whatBurnsAroundAMonsterIsReadToTheLastWordOrSaysWhatIsLeft() {
        assertThat(read("balor", aura("Fire Aura", "At the end of each of the balor's turns, each creature in a 5-foot Emanation originating from the "
                + "balor takes 13 (3d8) Fire damage."))).isEqualTo("{'kind':'damage-aura','radiusFt':5,'aura':'always'}");
        assertThat(read("azer-sentinel", aura("Heat Aura", "At the end of each of the azer's turns, each creature of the azer's choice in a 15-foot "
                + "Emanation originating from the azer takes 13 (3d8) Fire damage unless the azer has the Incapacitated condition.")))
                .isEqualTo("{'kind':'damage-aura','radiusFt':15,'aura':'unless-incapacitated'}");
        assertThat(read("fire-elemental", aura("Fire Aura", "At the end of each of the elemental's turns, each creature in a 10-foot Emanation "
                + "originating from the elemental takes 13 (3d8) Fire damage. Creatures and flammable objects in the Emanation start burning.")))
                .isEqualTo("{'kind':'damage-aura','radiusFt':10,'aura':'always','unread':['burning']}");
    }

    /** One word more, another moment, another choice, or a damage that the seed's columns do not have. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            At the end of each of the balor's turns, each creature in a 5-foot Emanation originating from the balor takes 13 (3d8) Fire damage and has the Prone condition.
            At the start of each of the balor's turns, each creature in a 5-foot Emanation originating from the balor takes 13 (3d8) Fire damage.
            At the end of each of the balor's turns, one creature in a 5-foot Emanation originating from the balor takes 13 (3d8) Fire damage.
            At the end of each of the balor's turns, each creature in a 5-foot Emanation originating from the balor takes 14 (3d8) Fire damage.
            At the end of each of the balor's turns, each creature in a 5-foot Emanation originating from the balor takes 13 (3d8) Cold damage.
            """)
    void anotherAuraStopsTheGenerator(String text) {
        Row row = aura("Fire Aura", text);
        assertThatThrownBy(() -> TraitGrammar.read("balor", row)).isInstanceOf(IllegalStateException.class).hasMessageContaining("balor / Fire Aura");
    }

    @Test
    void aRowOfAnotherNameOrInAnotherSectionIsLeftToTheGenerator() {
        assertThat(TraitGrammar.read("knight", row(TRAIT, "Brave", null, "The knight is brave."))).isEmpty();
        assertThat(TraitGrammar.read("knight", row("action", "Parry", null, "The knight parries."))).isEmpty();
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
        assertThat(bite).isEqualTo(new WhenGrammar.Sometimes(
                new MonsterMechanicsGenerator.Damage(12, "Piercing"), JsonNodeFactory.instance.stringNode("target-held"), true, ". It is sticky."));
        WhenGrammar.Sometimes cut = WhenGrammar.damage("goblin", ", plus 2 (1d4) Slashing damage if the attack roll had Advantage.").orElseThrow();
        assertThat(cut).isEqualTo(new WhenGrammar.Sometimes(
                new MonsterMechanicsGenerator.Damage(2, "Slashing"), JsonNodeFactory.instance.stringNode("advantage"), false, "."));
        assertThat(WhenGrammar.damage("goat", ", or 2 (1d4) Bludgeoning damage if the goat moved 20+ feet straight toward the target.")).isEmpty();
        assertThat(WhenGrammar.damage("goat", ", or 2 (1d4) Bludgeoning damage if the target is Bloodied and the goat is angry.")).isEmpty();
        assertThat(WhenGrammar.damage("goat", ". It bleats.")).isEmpty();
    }

    /** Either in the place of the damage before it, or in a sentence that says what else the charge does. */
    @Test
    void theDamageOfAChargeIsReadWithItsFeet() {
        MonsterMechanicsGenerator.Damage two = new MonsterMechanicsGenerator.Damage(2, "Bludgeoning");
        assertThat(WhenGrammar.damage("goat", ", or 2 (1d4) Bludgeoning damage if the goat moved 20+ feet straight toward the target immediately before the hit."))
                .contains(new WhenGrammar.Sometimes(two, WhenGrammar.charge("20"), true, "."));
        String charged = ". If the target is a Large or smaller creature and the goat moved 10+ feet straight toward it immediately before the hit, the target "
                + "takes an extra 2 (1d4) Bludgeoning damage and has the Prone condition. It bleats.";
        assertThat(WhenGrammar.damage("goat", charged)).contains(new WhenGrammar.Sometimes(two, WhenGrammar.charge("10"), false, charged));
        assertThat(WhenGrammar.damage("goat", charged.replace("the goat", "the boar"))).isEmpty();
        assertThat(WhenGrammar.damage("goat", charged.replace("Large or", "Small or"))).isEmpty();
        assertThat(WhenGrammar.damage("goat", charged.replace("and has the Prone", "and has the Stunned"))).isEmpty();
        assertThat(WhenGrammar.damage("goat", charged.replace("takes an extra 2 (1d4) Bludgeoning damage and ", ""))).isEmpty();
        assertThat(WhenGrammar.charge("20")).hasToString("{\"chargeFt\":20}");
    }
}
