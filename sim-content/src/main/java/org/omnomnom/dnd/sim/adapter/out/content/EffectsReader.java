package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.omnomnom.dnd.sim.domain.combat.AfterCharge;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.ForcedMove;
import org.omnomnom.dnd.sim.domain.combat.HitWhen;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Effect;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Grip;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.OnHit;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import tools.jackson.databind.JsonNode;

/**
 * Reads what the mechanics file says a hit or a failed save does beyond damage. The engine plays it, so nothing is
 * defaulted or passed over: a property the format does not know, a word outside its vocabulary, an effect that does
 * nothing and parts that do not fit together are errors that name the monster and the row. The generator holds every
 * entry it writes to the same rules.
 *
 * <p>An effect is an object with these properties, each left out when it does not apply:
 *
 * <ul>
 *   <li>{@code conditions}: the codes of the conditions it gives;
 *   <li>{@code hangsOn}: that one of them that carries the others and all else it does ({@link Limits#hangsOn}); left out when each
 *       stands by itself;
 *   <li>{@code until}: when it ends; left out for one that lasts until something ends it (standing up, an escape, a
 *       repeated save) or for ten minutes and more;
 *   <li>{@code save}: the ability and DC of the saving throw a hit asks for first; never on a save action, which is one;
 *   <li>{@code repeat}: its bearer repeats the save at the end of each of its turns, and a success ends it;
 *   <li>{@code then}: its second stage, an effect like this one but without a save and a second stage of its own. Its bearer
 *       repeats the save once, at the end of its next turn: a success ends it, and a failure brings that in its place;
 *   <li>{@code endsOn}: what else ends it: {@code damage} (any its bearer takes), {@code waking} (somebody beside its bearer
 *       spends an action on it), {@code healing} (a spell restores Hit Points to its bearer);
 *   <li>{@code damage}: what it costs its bearer at the start of each of its turns, <code>{"dice": "1d10", "type": "poison"}</code>;
 *       without a type the bearer loses the Hit Points and takes no damage. {@code wound} names a wound of which a creature has
 *       one at a time;
 *   <li>{@code after}: the hit has to follow on a charge, <code>{"chargeFt": 20}</code>; never on a failed save, which follows
 *       on none, nor on a second stage;
 *   <li>{@code move}: the creature is pushed or pulled before anything else of it, <code>{"way": "away", "ft": 60}</code>, the way
 *       being {@code away} from the monster or {@code toward} it; an effect that has this may have nothing else;
 *   <li>{@code escapeDc}, and with it {@code limbs} (how many creatures the attack can hold at a time, when that is more
 *       than one), {@code escapeAtDisadvantage} and {@code sparedFrom} (an attack that cannot be aimed at who is held);
 *   <li>{@code speed}: {@code zero}, {@code halved} or a negative number of feet; {@code noReactions};
 *       {@code noHealing}; {@code actionOrBonus}; {@code away} (it is somewhere else until
 *       the effect ends, and Incapacitated there);
 *   <li>{@code penalties}: what it takes off its bearer's Armor Class and rolls ({@link Limits.Penalties}), an object with at least one
 *       of {@code ac} (how much lower), {@code attacksAndChecks} and {@code damage} (the dice off each such roll, "1d6"),
 *       {@code concentration} and {@code strength} (each the word {@code disadvantage}: on the saves to keep its concentration, on every
 *       D20 Test with Strength);
 *   <li>{@code nextAttack}, {@code nextAttackAgainst}, {@code ownNextAttack}: what waits for one attack roll, of the
 *       target, against the target or of the attacker. Such an effect has nothing else but its ending and its save.
 * </ul>
 */
final class EffectsReader {

    static final String CONDITIONS = "conditions";
    static final String HANGS_ON = "hangsOn";
    static final String UNTIL = "until";
    static final String SAVE = "save";
    static final String REPEAT = "repeat";
    static final String THEN = "then";
    static final String ENDS_ON = "endsOn";
    static final String AFTER = "after";
    static final String CHARGE_FT = "chargeFt";
    static final String MOVE = "move";
    static final String WAY = "way";
    static final String FT = "ft";
    static final String AWAY = "away";
    static final String TOWARD = "toward";
    static final String ESCAPE_DC = "escapeDc";
    static final String LIMBS = "limbs";
    static final String ESCAPE_AT_DISADVANTAGE = "escapeAtDisadvantage";
    static final String SPARED_FROM = "sparedFrom";
    static final String SPEED = "speed";
    static final String NO_REACTIONS = "noReactions";
    static final String NO_HEALING = "noHealing";
    static final String ACTION_OR_BONUS = "actionOrBonus";
    static final String PENALTIES = "penalties";
    static final String AC = "ac";
    static final String ATTACKS_AND_CHECKS = "attacksAndChecks";
    static final String CONCENTRATION = "concentration";
    static final String STRENGTH = "strength";
    static final String NEXT_ATTACK = "nextAttack";
    static final String NEXT_ATTACK_AGAINST = "nextAttackAgainst";
    static final String OWN_NEXT_ATTACK = "ownNextAttack";

    static final String ON_HIT = "onHit";
    static final String UNREAD = "unread";
    static final String ADVANTAGE_WHEN = "advantageWhen";

    static final String MINUTE = "minute";
    static final String ZERO = "zero";
    static final String HALVED = "halved";
    /** A property, and as a word of {@link #ENDS_ON} any damage to the bearer. */
    static final String DAMAGE = "damage";
    static final String DICE = "dice";
    static final String TYPE = "type";
    static final String WOUND = "wound";
    static final String HEALING = "healing";
    static final String WAKING = "waking";
    private static final String ABILITY = "ability";
    private static final String DC = "dc";
    private static final String ADVANTAGE = "advantage";
    static final String DISADVANTAGE = "disadvantage";

    private static final Set<String> PROPERTIES = Set.of(
            CONDITIONS, HANGS_ON, UNTIL, SAVE, REPEAT, THEN, ENDS_ON, AFTER, MOVE, DAMAGE, ESCAPE_DC, LIMBS, ESCAPE_AT_DISADVANTAGE,
            SPARED_FROM, SPEED, NO_REACTIONS, NO_HEALING, ACTION_OR_BONUS, AWAY, PENALTIES, NEXT_ATTACK, NEXT_ATTACK_AGAINST, OWN_NEXT_ATTACK);

    private static final Map<String, Rider.Until> ENDINGS = Map.of(
            "start-of-source-turn", Rider.Until.START_OF_SOURCE_TURN,
            "end-of-source-turn", Rider.Until.END_OF_SOURCE_TURN,
            "start-of-target-turn", Rider.Until.START_OF_TARGET_TURN,
            "end-of-target-turn", Rider.Until.END_OF_TARGET_TURN,
            "end-of-this-turn", Rider.Until.END_OF_THIS_TURN,
            MINUTE, Rider.Until.MINUTE);

    private static final Map<String, Limits.EndedBy> EARLY_ENDINGS =
            Map.of(DAMAGE, Limits.EndedBy.DAMAGE, WAKING, Limits.EndedBy.WAKING, HEALING, Limits.EndedBy.HEALING);

    private static final Map<String, ForcedMove.Way> WAYS = Map.of(AWAY, ForcedMove.Way.AWAY, TOWARD, ForcedMove.Way.TOWARD);

    /**
     * A label of something unread: lower-case words joined by single hyphens. Every repetition is possessive: no label
     * needs a word or a hyphen given back, and a possessive repetition is matched in a loop, so a long label cannot
     * overflow the stack.
     */
    private static final Pattern LABEL = Pattern.compile("[a-z]++(?:-[a-z]++)*+");

    /** So many dice of so many sides, neither of which begins with a zero. */
    private static final Pattern DICE_TERM = Pattern.compile("([1-9]\\d?)d([1-9]\\d?)");

    private final String where;

    private EffectsReader(String where) {
        this.where = where;
    }

    /** What each attack of a monster does on a hit beyond damage: the {@code effects} property, by attack name. */
    static Map<String, OnHit> onHit(String monster, JsonNode effects) {
        Map<String, OnHit> out = new LinkedHashMap<>();
        effects.properties().forEach(e -> {
            EffectsReader reader = new EffectsReader("attack " + monster + " / " + e.getKey() + " in " + MonsterMechanicsFile.RESOURCE);
            out.put(e.getKey(), reader.attack(e.getValue()));
        });
        return out;
    }

    /**
     * What a failed save against an action does beyond damage.
     *
     * @param where names the action in an error
     * @param effects the action's {@code onFail} property; a missing node when it has none
     */
    static List<Effect> onFail(String where, JsonNode effects) {
        EffectsReader reader = new EffectsReader(where);
        List<Effect> out = reader.effects(effects, "onFail");
        if (out.stream().anyMatch(e -> e.save() != null || e.onAttacker() || e.after() != null)) {
            throw reader.wrong("an effect of a failed save that asks for another save or for a charge, or is not on who failed", effects);
        }
        return out;
    }

    /** What was not read, as labels: absent (none), or an array of different labels. */
    static List<String> unreadLabels(String where, JsonNode labels) {
        EffectsReader reader = new EffectsReader(where);
        List<String> out = new ArrayList<>();
        for (JsonNode label : reader.elements(labels, UNREAD)) {
            if (!label.isString() || !LABEL.matcher(label.stringValue()).matches() || out.contains(label.stringValue())) {
                throw reader.wrong(UNREAD + " with the label", label);
            }
            out.add(label.stringValue());
        }
        return out;
    }

    private OnHit attack(JsonNode entry) {
        if (!entry.isObject()) {
            throw wrong("what is not an object:", entry);
        }
        for (String property : entry.propertyNames()) {
            if (!property.equals(ON_HIT) && !property.equals(UNREAD) && !property.equals(ADVANTAGE_WHEN)) {
                throw wrong("a property the format does not know:", entry);
            }
        }
        AttackWhen advantageWhen = entry.has(ADVANTAGE_WHEN) ? AttackWhen.fromCode(entry.get(ADVANTAGE_WHEN).asString("")) : null;
        OnHit out = new OnHit(effects(entry.path(ON_HIT), ON_HIT), unreadLabels(where, entry.path(UNREAD)), advantageWhen);
        if (out.effects().isEmpty() && out.unread().isEmpty() && advantageWhen == null) {
            throw wrong("nothing in it:", entry);
        }
        if (out.effects().stream().anyMatch(e -> (e.repeats() || e.then() != null) && e.save() == null)) {
            throw wrong("a save repeated that was never made:", entry);
        }
        return out;
    }

    private List<Effect> effects(JsonNode array, String property) {
        List<Effect> out = new ArrayList<>();
        elements(array, property).forEach(e -> out.add(effect(e)));
        return out;
    }

    private Effect effect(JsonNode e) {
        if (!e.isObject() || e.isEmpty()) {
            throw wrong("an effect with nothing in it:", e);
        }
        for (String property : e.propertyNames()) {
            if (!PROPERTIES.contains(property)) {
                throw wrong("an effect with a property the format does not know, " + property + ":", e);
            }
        }
        Set<Condition> conditions = conditions(e);
        Grip grip = grip(e, conditions);
        Limits limits = e.has(HANGS_ON) ? limits(e).hangingOn(carrier(e.get(HANGS_ON), conditions)) : limits(e);
        boolean waits = limits.nextAttack() != Limits.NextAttack.NOTHING;
        if (conditions.isEmpty() && !limits.doSomething() && !e.has(MOVE) || waits && !conditions.isEmpty()) {
            throw wrong("an effect that does nothing, or something beside what waits for an attack roll:", e);
        }
        if (limits.away() && !(conditions.contains(Condition.INCAPACITATED) && e.has(UNTIL))) {
            throw wrong("a creature sent away that could act there, or never comes back:", e);
        }
        return new Effect(conditions, until(e), save(e), flag(e, REPEAT), grip, limits, e.has(OWN_NEXT_ATTACK), secondStage(e),
                e.has(AFTER) ? charge(e.get(AFTER)) : null, move(e.path(MOVE)));
    }

    /** How the creature is pushed or pulled; null when it is not. */
    private ForcedMove move(JsonNode move) {
        if (move.isMissingNode()) {
            return null;
        }
        ForcedMove.Way way = move.path(WAY).isString() ? WAYS.get(move.path(WAY).stringValue()) : null;
        if (way == null || move.size() != 2) {
            throw wrong(MOVE, move);
        }
        return new ForcedMove(way, whole(move, FT, 1));
    }

    /** A charge that has to come before a hit. */
    private AfterCharge charge(JsonNode after) {
        if (after.size() != 1) {
            throw wrong(AFTER, after);
        }
        return new AfterCharge(whole(after, CHARGE_FT, 1));
    }

    /** When a hit deals what it does not always deal: the code of an {@link AttackWhen}, or a charge as {@code after} has it. */
    static HitWhen when(String where, JsonNode when) {
        return when.isObject() ? new EffectsReader(where).charge(when) : AttackWhen.fromCode(when.asString(""));
    }

    /** What takes the place of the effect when its save is failed again; null for an effect of one stage. */
    private Effect secondStage(JsonNode e) {
        if (!e.has(THEN)) {
            return null;
        }
        Effect then = effect(e.get(THEN));
        if (e.has(REPEAT) || then.save() != null || then.then() != null || then.onAttacker() || then.after() != null) {
            throw wrong("two stages that do not follow on one save:", e);
        }
        return then;
    }

    private Set<Condition> conditions(JsonNode e) {
        Set<Condition> out = EnumSet.noneOf(Condition.class);
        for (JsonNode code : elements(e.path(CONDITIONS), CONDITIONS)) {
            Condition condition = condition(code);
            if (condition == null || !out.add(condition)) {
                throw wrong(CONDITIONS + " with", code);
            }
        }
        return out;
    }

    /** The one of several conditions that the others hang on. */
    private Condition carrier(JsonNode code, Set<Condition> conditions) {
        Condition carrier = condition(code);
        if (carrier == null || conditions.size() < 2 || !conditions.contains(carrier)) {
            throw wrong(HANGS_ON, code);
        }
        return carrier;
    }

    private static Condition condition(JsonNode code) {
        for (Condition c : Condition.values()) {
            if (code.isString() && c.code().equals(code.stringValue())) {
                return c;
            }
        }
        return null;
    }

    private Rider.Until until(JsonNode e) {
        JsonNode until = e.path(UNTIL);
        if (until.isMissingNode()) {
            return Rider.Until.OPEN;
        }
        if (!until.isString() || !ENDINGS.containsKey(until.stringValue())) {
            throw wrong(UNTIL, until);
        }
        return ENDINGS.get(until.stringValue());
    }

    private Rider.Save save(JsonNode e) {
        JsonNode save = e.path(SAVE);
        if (save.isMissingNode()) {
            return null;
        }
        for (Ability ability : Ability.values()) {
            if (save.size() == 2 && save.path(ABILITY).isString() && ability.code().equals(save.path(ABILITY).stringValue())) {
                return new Rider.Save(ability, whole(save, DC, 1));
            }
        }
        throw wrong(SAVE, save);
    }

    /** The grip of an effect with an escape DC, which gives the Grappled condition. Its other parts need the DC. */
    private Grip grip(JsonNode e, Set<Condition> conditions) {
        if (!e.has(ESCAPE_DC)) {
            if (e.has(LIMBS) || e.has(ESCAPE_AT_DISADVANTAGE) || e.has(SPARED_FROM)) {
                throw wrong("a grip without an escape DC:", e);
            }
            return null;
        }
        if (!conditions.contains(Condition.GRAPPLED)) {
            throw wrong("an escape DC without the Grappled condition:", e);
        }
        JsonNode spared = e.path(SPARED_FROM);
        if (!spared.isMissingNode() && (!spared.isString() || spared.stringValue().isBlank())) {
            throw wrong(SPARED_FROM, spared);
        }
        return new Grip(whole(e, ESCAPE_DC, 1), e.has(LIMBS) ? whole(e, LIMBS, 2) : 1, flag(e, ESCAPE_AT_DISADVANTAGE), spared.stringValue(null));
    }

    private Limits limits(JsonNode e) {
        Limits limits = Limits.NONE.withSpeed(speed(e));
        limits = flag(e, NO_REACTIONS) ? limits.withoutReactions() : limits;
        limits = flag(e, NO_HEALING) ? limits.withoutHealing() : limits;
        limits = flag(e, ACTION_OR_BONUS) ? limits.withActionOrBonus() : limits;
        limits = flag(e, AWAY) ? limits.sendingAway() : limits;
        limits = e.has(DAMAGE) ? limits.withOngoing(ongoing(e.get(DAMAGE))) : limits;
        limits = e.has(PENALTIES) ? limits.withPenalties(penalties(e.get(PENALTIES))) : limits;
        for (JsonNode ending : elements(e.path(ENDS_ON), ENDS_ON)) {
            Limits.EndedBy cause = ending.isString() ? EARLY_ENDINGS.get(ending.stringValue()) : null;
            if (cause == null || limits.endedBy().contains(cause)) {
                throw wrong(ENDS_ON + " with", ending);
            }
            limits = limits.endingOn(cause);
        }
        Limits.NextAttack waits = nextAttack(e);
        if (waits != Limits.NextAttack.NOTHING && limits.doSomething()) {
            throw wrong("something beside what waits for an attack roll:", e);
        }
        return limits.withNextAttack(waits);
    }

    private static final Set<String> PENALTY_PROPERTIES = Set.of(AC, ATTACKS_AND_CHECKS, CONCENTRATION, STRENGTH, DAMAGE);

    /** What the effect takes off its bearer's Armor Class and rolls: at least one of the five. */
    private Limits.Penalties penalties(JsonNode node) {
        if (!node.isObject() || node.isEmpty() || !PENALTY_PROPERTIES.containsAll(node.propertyNames())) {
            throw wrong(PENALTIES, node);
        }
        return new Limits.Penalties(node.has(AC) ? whole(node, AC, 1) : 0, diceOff(node, ATTACKS_AND_CHECKS),
                hindered(node, CONCENTRATION), hindered(node, STRENGTH), diceOff(node, DAMAGE));
    }

    private Dice diceOff(JsonNode node, String property) {
        return node.has(property) ? dice(node, property).orElseThrow(() -> wrong(property, node.get(property))) : null;
    }

    private boolean hindered(JsonNode node, String property) {
        if (node.has(property) && !node.get(property).asString("").equals(DISADVANTAGE)) {
            throw wrong(property, node.get(property));
        }
        return node.has(property);
    }

    /** The dice that a property has in words, "1d6"; empty when it has none. */
    private static Optional<Dice> dice(JsonNode node, String property) {
        Matcher dice = DICE_TERM.matcher(node.path(property).asString(""));
        return dice.matches() ? Optional.of(Dice.of(Integer.parseInt(dice.group(1)), Integer.parseInt(dice.group(2)))) : Optional.empty();
    }

    /** What the effect costs its bearer at the start of each of its turns. */
    private Limits.Ongoing ongoing(JsonNode damage) {
        Optional<Dice> dice = dice(damage, DICE);
        JsonNode wound = damage.path(WOUND);
        int known = 1 + (damage.has(TYPE) ? 1 : 0) + (wound.isMissingNode() ? 0 : 1);
        boolean named = wound.isMissingNode() || wound.isString() && !wound.stringValue().isBlank();
        if (dice.isEmpty() || damage.size() != known || !named) {
            throw wrong(DAMAGE, damage);
        }
        return new Limits.Ongoing(dice.get(), damage.has(TYPE) ? damageType(damage.get(TYPE)) : null, wound.stringValue(null));
    }

    private DamageType damageType(JsonNode code) {
        for (DamageType type : DamageType.values()) {
            if (code.isString() && type.code().equals(code.stringValue())) {
                return type;
            }
        }
        throw wrong("a damage type", code);
    }

    private Limits.Speed speed(JsonNode e) {
        JsonNode speed = e.path(SPEED);
        if (speed.isMissingNode()) {
            return Limits.Speed.UNCHANGED;
        }
        if (speed.isIntegralNumber() && speed.canConvertToInt() && speed.intValue() < 0) {
            return new Limits.Speed.Slower(-speed.intValue());
        }
        if (speed.isString() && speed.stringValue().equals(ZERO)) {
            return Limits.Speed.ZERO;
        }
        if (speed.isString() && speed.stringValue().equals(HALVED)) {
            return Limits.Speed.HALVED;
        }
        throw wrong(SPEED, speed);
    }

    /** What waits for an attack roll. Each of the three is written with the one word that a stat block has for it. */
    private Limits.NextAttack nextAttack(JsonNode e) {
        List<Limits.NextAttack> waits = new ArrayList<>();
        waits(e, NEXT_ATTACK, DISADVANTAGE, Limits.NextAttack.OWN_WITH_DISADVANTAGE, waits);
        waits(e, NEXT_ATTACK_AGAINST, ADVANTAGE, Limits.NextAttack.AGAINST_IT_WITH_ADVANTAGE, waits);
        waits(e, OWN_NEXT_ATTACK, ADVANTAGE, Limits.NextAttack.OWN_WITH_ADVANTAGE, waits);
        if (waits.size() > 1) {
            throw wrong("two things that wait for an attack roll:", e);
        }
        return waits.isEmpty() ? Limits.NextAttack.NOTHING : waits.get(0);
    }

    private void waits(JsonNode e, String property, String word, Limits.NextAttack meaning, List<Limits.NextAttack> out) {
        JsonNode value = e.path(property);
        if (value.isMissingNode()) {
            return;
        }
        if (!value.isString() || !value.stringValue().equals(word)) {
            throw wrong(property, value);
        }
        out.add(meaning);
    }

    private int whole(JsonNode e, String property, int atLeast) {
        JsonNode value = e.path(property);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() < atLeast) {
            throw wrong(property, value);
        }
        return value.intValue();
    }

    /** A flag that is there only to be true. */
    private boolean flag(JsonNode e, String property) {
        JsonNode value = e.path(property);
        if (!value.isMissingNode() && !(value.isBoolean() && value.booleanValue())) {
            throw wrong(property, value);
        }
        return !value.isMissingNode();
    }

    private Iterable<JsonNode> elements(JsonNode array, String property) {
        if (array.isMissingNode()) {
            return List.of();
        }
        if (!array.isArray()) {
            throw wrong(property + ", which must be an array,", array);
        }
        return array;
    }

    private IllegalStateException wrong(String what, JsonNode value) {
        return new IllegalStateException(where + " has " + what + " " + value);
    }
}
