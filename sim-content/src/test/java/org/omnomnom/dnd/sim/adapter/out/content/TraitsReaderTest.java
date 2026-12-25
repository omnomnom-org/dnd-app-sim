package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Aura;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Move;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Row;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Trait;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** What the mechanics file says of a trait or a reaction, and what it may not say. */
class TraitsReaderTest {

    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    private static Row read(String json) {
        JsonNode value = MAPPER.readTree(json.replace('\'', '"'));
        return TraitsReader.row("beast", "trait", "Name", value);
    }

    @ParameterizedTest
    @EnumSource(Trait.Plain.class)
    void theCodeOfATraitIsItsKind(Trait.Plain trait) {
        assertThat(read("'" + trait.code() + "'")).isEqualTo(new Row("trait", "Name", trait.code(), trait));
    }

    @Test
    void anyOtherWordIsARowTheEngineDoesNotPlay() {
        assertThat(read("'other'")).isEqualTo(new Row("trait", "Name", "other", null));
    }

    @Test
    void someTraitsSayMore() {
        assertThat(read("{'kind':'legendary-resistance','uses':4}").trait()).isEqualTo(new Trait.LegendaryResistance(4));
        assertThat(read("{'kind':'absorption','type':'lightning'}").trait()).isEqualTo(new Trait.Absorption(DamageType.LIGHTNING));
        assertThat(read("{'kind':'parry','acBonus':2}")).isEqualTo(new Row("trait", "Name", "parry", new Trait.Parry(2, null)));
        assertThat(read("{'kind':'parry','acBonus':3,'counter':'Rapier'}").trait()).isEqualTo(new Trait.Parry(3, "Rapier"));
    }

    @Test
    void movesSayHowFar() {
        assertThat(read("{'kind':'charge','speed':'half'}")).isEqualTo(new Row("trait", "Name", "charge", new Move.Charge(true)));
        assertThat(read("{'kind':'charge','speed':'full'}").trait()).isEqualTo(new Move.Charge(false));
        assertThat(read("{'kind':'rampage','attack':'Rend'}").trait()).isEqualTo(new Move.Rampage("Rend"));
        assertThat(read("{'kind':'teleport','rangeFt':40}").trait()).isEqualTo(new Move.Teleport(40));
    }

    @Test
    void anAuraSaysHowFarWhenAndWhatIsNotPlayedOfIt() {
        assertThat(read("{'kind':'damage-aura','radiusFt':5,'aura':'always'}"))
                .isEqualTo(new Row("trait", "Name", "damage-aura", new Trait.DamageAura(5, Aura.ALWAYS, List.of())));
        assertThat(read("{'kind':'damage-aura','radiusFt':10,'aura':'unless-incapacitated','unread':['burning','extra-damage']}").trait())
                .isEqualTo(new Trait.DamageAura(10, Aura.UNLESS_INCAPACITATED, List.of("burning", "extra-damage")));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{'kind':'damage-aura'}", "{'kind':'damage-aura','radiusFt':5}", "{'kind':'damage-aura','aura':'always'}", "{'kind':'damage-aura','radiusFt':0,'aura':'always'}",
        "{'kind':'damage-aura','radiusFt':5,'aura':'never'}", "{'kind':'damage-aura','radiusFt':5,'aura':'always','unread':[]}",
        "{'kind':'damage-aura','radiusFt':5,'aura':'always','unread':'burning'}", "{'kind':'damage-aura','radiusFt':5,'aura':'always','unread':['It burns.']}",
        "{'kind':'damage-aura','radiusFt':5,'aura':'always','damage':13}",
        "7", "{}", "{'uses':3}", "{'kind':'agile'}", "{'kind':'legendary-resistance'}", "{'kind':'legendary-resistance','uses':0}",
        "{'kind':'legendary-resistance','uses':'3'}", "{'kind':'legendary-resistance','uses':3,'perRound':1}", "{'kind':'absorption','uses':3}",
        "{'kind':'parry','acBonus':2,'counter':''}", "{'kind':'parry','counter':'Rapier'}",
        "{'kind':'charge'}", "{'kind':'charge','speed':'double'}", "{'kind':'charge','speed':'half','rangeFt':5}", "{'kind':'rampage'}",
        "{'kind':'teleport'}", "{'kind':'teleport','rangeFt':'far'}"})
    void whatDoesNotFitIsAnErrorThatNamesTheRow(String json) {
        assertThatThrownBy(() -> read(json)).isInstanceOf(IllegalStateException.class).hasMessageContaining("beast / Name");
    }
}
