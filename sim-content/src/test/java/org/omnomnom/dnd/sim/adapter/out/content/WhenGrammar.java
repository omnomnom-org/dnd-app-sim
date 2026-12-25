package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Damage;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads the conditions in the text of an attack: when its roll has Advantage ("+5 (with Advantage if the target is Grappled
 * by the ankheg)"), and damage that a hit deals only at certain times ("or 13 (2d12) Piercing damage if the target is
 * Bloodied", "plus 2 (1d4) Slashing damage if the attack roll had Advantage"). What they are read as are the codes of
 * {@link org.omnomnom.dnd.sim.domain.combat.AttackWhen}, or the feet of a charge. A condition that is not one of these to its
 * last word is not read, and the caller lists it.
 *
 * <p>What a charge adds stands in a sentence of its own, with what else it does ("the target takes an extra 3 (1d6) Piercing
 * damage and has the Prone condition"). This reads the damage of it, and {@link EffectGrammar} the rest of the same sentence.
 */
final class WhenGrammar {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private static final Map<String, String> ADVANTAGE = Map.of(
            "with Advantage if the target doesn't have all its Hit Points", "target-hurt",
            "with Advantage if the target is Grappled by the @", "target-held",
            "with Advantage during the first round of each combat", "first-round");

    private static final Map<String, String> DAMAGE = Map.of(
            "the target is Bloodied", "target-bloodied",
            "the @ is Bloodied", "self-bloodied",
            "the target is Grappled by the @", "target-held",
            "the @ had Advantage on the attack roll", "advantage",
            "the attack roll had Advantage", "advantage");

    private static final String MOVED = "the @ moved (\\d+)\\+ feet straight toward ";
    /** "or 2 (1d4) Bludgeoning damage if the goat moved 20+ feet straight toward the target immediately before the hit". */
    private static final String AFTER_A_CHARGE = MOVED + "the target immediately before the hit";
    /**
     * A sentence about a target that has been charged (group 1: the feet), with the damage that this adds, if any (group 2). The
     * heroes are Medium, so a limit that such a creature meets says nothing.
     */
    static final String CHARGED = "If (?:the )?target is (?:a )?(?:Medium|Large|Huge|Gargantuan) or smaller(?: creature)? and " + MOVED
            + "it immediately before the hit, the target (?:takes an extra (" + MonsterMechanicsGenerator.DAMAGE + ") and )?has the Prone condition";

    /** The clause, straight after what a hit always deals; between dashes when more that it always deals comes after. */
    private static final Pattern CLAUSE = Pattern.compile(
            "^(?:, |\u2014)(or|plus) (" + MonsterMechanicsGenerator.DAMAGE + ") if ([^.\u2014]+)(?:\u2014plus " + MonsterMechanicsGenerator.DAMAGE
                    + ")?(?=\\.|$)");

    /**
     * Damage that a hit deals only at certain times.
     *
     * @param damage the damage as the text states it
     * @param when when it is dealt: a code, or an object with the feet of a charge
     * @param instead it takes the place of the damage before it ("or"); false when it is added ("plus")
     * @param rest what the text goes on to say after it, for the grammar of effects: with the sentence itself when that says more
     */
    record Sometimes(Damage damage, JsonNode when, boolean instead, String rest) {}

    private WhenGrammar() {}

    /** When an attack roll has Advantage, by the words in brackets after its bonus; empty for words this does not know. */
    static Optional<String> advantage(String slug, String words) {
        return read(ADVANTAGE, slug, words);
    }

    /** The damage of that kind at the start of what comes after the damage a hit always deals; empty when there is none. */
    static Optional<Sometimes> damage(String slug, String afterTheDamage) {
        Matcher charged = Pattern.compile("^\\. " + CHARGED.replace("@", EffectGrammar.namesOf(slug)) + "\\.").matcher(afterTheDamage);
        if (charged.find() && charged.group(2) != null) {
            return Optional.of(new Sometimes(amount(charged.group(2)), charge(charged.group(1)), false, afterTheDamage));
        }
        Matcher m = CLAUSE.matcher(afterTheDamage);
        if (!m.find()) {
            return Optional.empty();
        }
        Matcher charge = Pattern.compile(AFTER_A_CHARGE.replace("@", EffectGrammar.namesOf(slug))).matcher(m.group(3));
        Optional<JsonNode> when = charge.matches()
                ? Optional.of(charge(charge.group(1)))
                : read(DAMAGE, slug, m.group(3)).map(JSON::stringNode);
        return when.map(read -> new Sometimes(amount(m.group(2)), read, m.group(1).equals("or"), afterTheDamage.substring(m.end())));
    }

    private static Damage amount(String clause) {
        Matcher m = MonsterMechanicsGenerator.DAMAGE_CLAUSE.matcher(clause);
        m.find();
        return new Damage(Integer.parseInt(m.group(1)), m.group(3));
    }

    /** What the mechanics file has for a charge of so many feet. */
    static ObjectNode charge(String feet) {
        return JSON.objectNode().put(EffectsReader.CHARGE_FT, Integer.parseInt(feet));
    }

    private static Optional<String> read(Map<String, String> known, String slug, String words) {
        String monster = EffectGrammar.namesOf(slug);
        return known.entrySet().stream()
                .filter(sentence -> Pattern.matches(sentence.getKey().replace("@", monster), words))
                .map(Map.Entry::getValue)
                .findFirst();
    }
}
