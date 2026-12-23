package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.ObjectNode;

/** The shapes of Multiattack sentence the grammar reads, each with a sentence taken from the seed. */
class MultiattackGrammarTest {

    private static String parsed(String sentence) {
        return MultiattackGrammar.parse(sentence).map(ObjectNode::toString).orElse(null);
    }

    @Test
    void aNumberOfOneAttack() {
        assertThat(parsed("The hezrou makes three Rend attacks."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":3,\"attacks\":[\"Rend\"]}]}]}");
    }

    @Test
    void severalAttacksInARow() {
        assertThat(parsed("The tyrannosaurus makes one Bite attack and one Tail attack."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":1,\"attacks\":[\"Bite\"]},{\"count\":1,\"attacks\":[\"Tail\"]}]}]}");
        assertThat(parsed("The tarrasque makes one Bite attack and three other attacks, using Claw or Tail in any combination."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":1,\"attacks\":[\"Bite\"]},{\"count\":3,\"attacks\":[\"Claw\",\"Tail\"]}]}]}");
    }

    @Test
    void attacksInAnyCombination() {
        assertThat(parsed("The giant makes two attacks, using Tree Club or Trash Lob in any combination."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":2,\"attacks\":[\"Tree Club\",\"Trash Lob\"]}]}]}");
        assertThat(parsed("The mummy makes one Rotting Fist or Channel Negative Energy attack, and it uses Dreadful Glare."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":1,\"attacks\":[\"Rotting Fist\",\"Channel Negative Energy\"]},"
                        + "{\"count\":1,\"abilities\":[{\"use\":\"Dreadful Glare\"}]}]}]}");
    }

    @Test
    void alternatives() {
        assertThat(parsed("The devil makes one Claws attack and one Tail attack, or it makes two Hurl Flame attacks."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":1,\"attacks\":[\"Claws\"]},{\"count\":1,\"attacks\":[\"Tail\"]}]},"
                        + "{\"steps\":[{\"count\":2,\"attacks\":[\"Hurl Flame\"]}]}]}");
    }

    @Test
    void anAlternativeTiedToACondition() {
        assertThat(parsed("The golem makes two Slam attacks, or it makes three Slam attacks if it used Hasten this turn."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":2,\"attacks\":[\"Slam\"]}]},"
                        + "{\"steps\":[{\"count\":3,\"attacks\":[\"Slam\"]}],\"condition\":\"if it used Hasten this turn\"}]}");
    }

    @Test
    void usesOfOtherActions() {
        assertThat(parsed("The aboleth makes two Tentacle attacks and uses either Consume Memories or Dominate Mind if available."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":2,\"attacks\":[\"Tentacle\"]},"
                        + "{\"count\":1,\"abilities\":[{\"use\":\"Consume Memories\"},{\"use\":\"Dominate Mind\"}],\"ifAvailable\":true}]}]}");
        assertThat(parsed("The erinyes makes three Withering Sword attacks and can use Entangling Rope."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":3,\"attacks\":[\"Withering Sword\"]},"
                        + "{\"count\":1,\"abilities\":[{\"use\":\"Entangling Rope\"}],\"optional\":true}]}]}");
        assertThat(parsed("The roper makes two Tentacle attacks, uses Reel, and makes two Bite attacks."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":2,\"attacks\":[\"Tentacle\"]},"
                        + "{\"count\":1,\"abilities\":[{\"use\":\"Reel\"}]},{\"count\":2,\"attacks\":[\"Bite\"]}]}]}");
        assertThat(parsed("The kraken makes two Tentacle attacks and uses Fling, Lightning Strike, or Swallow."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":2,\"attacks\":[\"Tentacle\"]},"
                        + "{\"count\":1,\"abilities\":[{\"use\":\"Fling\"},{\"use\":\"Lightning Strike\"},{\"use\":\"Swallow\"}]}]}]}");
    }

    @Test
    void swaps() {
        assertThat(parsed("The werewolf makes two attacks, using Scratch or Longbow in any combination. "
                        + "It can replace one attack with a Bite attack."))
                .isEqualTo("{\"routines\":[{\"steps\":[{\"count\":2,\"attacks\":[\"Scratch\",\"Longbow\"]}]}],"
                        + "\"replacements\":[{\"count\":1,\"attacks\":[\"Bite\"]}]}");
        assertThat(parsed("The dragon makes three Rend attacks. It can replace two attacks with a use of Sleep Breath."))
                .endsWith("\"replacements\":[{\"count\":2,\"abilities\":[{\"use\":\"Sleep Breath\"}]}]}");
        assertThat(parsed("The naga makes two Bite attacks. It can replace any attack with a use of Poisonous Spittle."))
                .endsWith("\"replacements\":[{\"count\":0,\"abilities\":[{\"use\":\"Poisonous Spittle\"}]}]}");
        assertThat(parsed("The chimera makes one Ram attack, one Bite attack, and one Claw attack. "
                        + "It can replace the Claw attack with a use of Fire Breath if available."))
                .endsWith("\"replacements\":[{\"count\":1,\"target\":\"Claw\",\"abilities\":[{\"use\":\"Fire Breath\"}],\"ifAvailable\":true}]}");
    }

    @Test
    void swapsForASpell() {
        assertThat(parsed("The dragon makes three Rend attacks. It can replace one attack with a use of Spellcasting to cast Scorching Ray."))
                .endsWith("\"replacements\":[{\"count\":1,\"abilities\":[{\"spell\":\"Scorching Ray\"}]}]}");
        assertThat(parsed("The dragon makes three Rend attacks. It can replace one attack with a use of "
                        + "(A) Spellcasting to cast Guiding Bolt (level 4 version) or (B) Weakening Breath."))
                .endsWith("\"replacements\":[{\"count\":1,\"abilities\":[{\"spell\":\"Guiding Bolt\",\"level\":4},{\"use\":\"Weakening Breath\"}]}]}");
    }

    @Test
    void anythingElseIsLeftForAPerson() {
        assertThat(MultiattackGrammar.parse("The hydra makes as many Bite attacks as it has heads.")).isEmpty();
        assertThat(MultiattackGrammar.parse("The dragon makes three Rend attacks. It then flies away.")).isEmpty();
        assertThat(MultiattackGrammar.parse("Three Rend attacks.")).isEmpty();
    }
}
