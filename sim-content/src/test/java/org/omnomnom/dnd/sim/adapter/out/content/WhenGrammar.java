package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Damage;

/**
 * Reads the conditions in the text of an attack: when its roll has Advantage ("+5 (with Advantage if the target is Grappled
 * by the ankheg)"), and damage that a hit deals only at certain times ("or 13 (2d12) Piercing damage if the target is
 * Bloodied", "plus 2 (1d4) Slashing damage if the attack roll had Advantage"). What they are read as are the codes of
 * {@link org.omnomnom.dnd.sim.domain.combat.AttackWhen}. A condition that is not one of these to its last word, a charge
 * say, is not read, and the caller lists it.
 */
final class WhenGrammar {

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

    /** The clause, straight after what a hit always deals; between dashes when more that it always deals comes after. */
    private static final Pattern CLAUSE = Pattern.compile(
            "^(?:, |\u2014)(or|plus) (" + MonsterMechanicsGenerator.DAMAGE + ") if ([^.\u2014]+)(?:\u2014plus " + MonsterMechanicsGenerator.DAMAGE
                    + ")?(?=\\.|$)");

    /**
     * Damage that a hit deals only at certain times.
     *
     * @param damage the damage as the text states it
     * @param when when it is dealt
     * @param instead it takes the place of the damage before it ("or"); false when it is added ("plus")
     * @param rest what the text goes on to say after it
     */
    record Sometimes(Damage damage, String when, boolean instead, String rest) {}

    private WhenGrammar() {}

    /** When an attack roll has Advantage, by the words in brackets after its bonus; empty for words this does not know. */
    static Optional<String> advantage(String slug, String words) {
        return read(ADVANTAGE, slug, words);
    }

    /** The damage of that kind at the start of what comes after the damage a hit always deals; empty when there is none. */
    static Optional<Sometimes> damage(String slug, String afterTheDamage) {
        Matcher m = CLAUSE.matcher(afterTheDamage);
        if (!m.find()) {
            return Optional.empty();
        }
        Matcher amount = MonsterMechanicsGenerator.DAMAGE_CLAUSE.matcher(m.group(2));
        amount.find();
        Damage damage = new Damage(Integer.parseInt(amount.group(1)), amount.group(3));
        return read(DAMAGE, slug, m.group(3))
                .map(when -> new Sometimes(damage, when, m.group(1).equals("or"), afterTheDamage.substring(m.end())));
    }

    private static Optional<String> read(Map<String, String> known, String slug, String words) {
        String monster = EffectGrammar.namesOf(slug);
        return known.entrySet().stream()
                .filter(sentence -> Pattern.matches(sentence.getKey().replace("@", monster), words))
                .map(Map.Entry::getValue)
                .findFirst();
    }
}
