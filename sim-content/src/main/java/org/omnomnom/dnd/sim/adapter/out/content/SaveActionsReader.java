package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Aura;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.SaveAction;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Shape;
import tools.jackson.databind.JsonNode;

/**
 * Reads the {@code saves} of one monster in the mechanics file: its actions that force a saving throw without an attack
 * roll. The engine plays what this says, so nothing is defaulted: a property the file should not have, a value outside
 * its vocabulary, sizes that do not fit the shape and an action to play that has no shape are errors that name the
 * monster and the row. The generator holds every entry it writes to the same rules.
 */
final class SaveActionsReader {

    static final String SECTION = "section";
    static final String SHAPE = "shape";
    static final String SIZE_FT = "sizeFt";
    static final String WIDTH_FT = "widthFt";
    static final String RANGE_FT = "rangeFt";
    static final String ON_SUCCESS = "onSuccess";
    static final String CONDITIONAL_DAMAGE = "conditionalDamage";
    static final String ONCE_PER_ROUND = "oncePerRound";
    static final String IMMUNE_ON_SUCCESS = "immuneOnSuccess";
    static final String ON_FAIL = "onFail";
    static final String UNSUPPORTED = "unsupported";
    /** It happens when the creature dies; only of a trait. */
    static final String ON_DEATH = "onDeath";
    /** The state a target must be in: the code of a {@link TargetState}. */
    static final String TARGET_NEEDS = "targetNeeds";

    /** It is around the creature, and another that starts its turn in it saves: the code of an {@link Aura}; only of a trait. */
    static final String AURA = "aura";

    static final String HALF = "half";
    static final String NONE = "none";

    private static final String TRAIT = "trait";

    /** The sections an action that forces a saving throw can sit in, in the gap vocabulary. */
    static final List<String> SECTIONS = List.of(TRAIT, "action", "bonus-action", "reaction", "legendary-action");

    /**
     * Why the engine cannot play an action: the only values {@code unsupported} may have. One reason is the
     * word that also names the {@code shape} property, so it is that constant.
     */
    static final List<String> UNSUPPORTED_REASONS = List.of(
            "no-damage", "grappled", "own-space", "trigger", "target-condition", "preamble", SHAPE, "sequence");

    /** Every property an entry may have. */
    static final List<String> PROPERTIES = List.of(
            SECTION, SHAPE, SIZE_FT, WIDTH_FT, RANGE_FT, ON_SUCCESS, CONDITIONAL_DAMAGE, ONCE_PER_ROUND, IMMUNE_ON_SUCCESS,
            ON_FAIL, EffectsReader.UNREAD, UNSUPPORTED, ON_DEATH, TARGET_NEEDS, AURA);

    private static final Map<String, Shape> SHAPES = shapes();
    private static final Map<String, TargetState> TARGET_STATES =
            Arrays.stream(TargetState.values()).collect(Collectors.toUnmodifiableMap(TargetState::code, state -> state));

    private static final Map<String, Aura> AURAS = Arrays.stream(Aura.values()).collect(Collectors.toUnmodifiableMap(Aura::code, aura -> aura));

    private SaveActionsReader() {}

    /**
     * The save actions of one monster, in the order the file lists them.
     *
     * @param saves the monster's {@code saves} property; a missing node for a monster without one
     */
    static List<SaveAction> read(String monster, JsonNode saves) {
        if (saves.isMissingNode()) {
            return List.of();
        }
        if (!saves.isObject()) {
            throw new IllegalStateException("the saves of " + monster + " in " + MonsterMechanicsFile.RESOURCE + " are not an object");
        }
        List<SaveAction> out = new ArrayList<>();
        saves.properties().forEach(e -> out.add(saveAction(monster, e.getKey(), e.getValue())));
        return out;
    }

    /** One entry of {@code saves} as a save action; an error when anything about it is not as the file format has it. */
    static SaveAction saveAction(String monster, String name, JsonNode entry) {
        String where = "save action " + monster + " / " + name + " in " + MonsterMechanicsFile.RESOURCE;
        if (name.isBlank() || !entry.isObject()) {
            throw new IllegalStateException(where + " is not a named object");
        }
        for (String property : entry.propertyNames()) {
            if (!PROPERTIES.contains(property)) {
                throw new IllegalStateException(where + " has a property the format does not know: " + property);
            }
        }
        Shape shape = entry.has(SHAPE) ? oneOf(where, entry, SHAPE, SHAPES::containsKey, SHAPES::get) : null;
        int sizeFt = feet(where, entry, SIZE_FT);
        int widthFt = feet(where, entry, WIDTH_FT);
        int rangeFt = feet(where, entry, RANGE_FT);
        requireSizesOf(where, shape, sizeFt, widthFt, rangeFt);
        String unsupported =
                entry.has(UNSUPPORTED) ? oneOf(where, entry, UNSUPPORTED, UNSUPPORTED_REASONS::contains, reason -> reason) : null;
        if (shape == null && unsupported == null) {
            throw new IllegalStateException(where + " is for the engine to play but has no shape to land in");
        }
        boolean onDeath = flag(where, entry, ON_DEATH);
        if (onDeath && !isTrait(entry)) {
            throw wrong(where, ON_DEATH + " outside the traits,", entry.path(SECTION));
        }
        boolean around = shape == Shape.EMANATION && !onDeath && unsupported == null;
        return new SaveAction(
                oneOf(where, entry, SECTION, SECTIONS::contains, section -> section), name, shape, sizeFt, widthFt, rangeFt,
                oneOf(where, entry, ON_SUCCESS, List.of(HALF, NONE)::contains, HALF::equals),
                positions(where, entry.path(CONDITIONAL_DAMAGE)),
                flag(where, entry, ONCE_PER_ROUND), flag(where, entry, IMMUNE_ON_SUCCESS),
                EffectsReader.onFail(where, entry.path(ON_FAIL)), EffectsReader.unreadLabels(where, entry.path(EffectsReader.UNREAD)),
                unsupported, onDeath,
                entry.has(TARGET_NEEDS) ? oneOf(where, entry, TARGET_NEEDS, TARGET_STATES::containsKey, TARGET_STATES::get) : null, aura(where, entry, around));
    }

    private static boolean isTrait(JsonNode entry) {
        return entry.path(SECTION).asString("").equals(TRAIT);
    }

    /** When the aura is there, or null when the entry is none; {@code around}: it is played, and has its place around the creature. */
    private static Aura aura(String where, JsonNode entry, boolean around) {
        if (!entry.has(AURA)) {
            return null;
        }
        if (!around || !isTrait(entry)) {
            throw wrong(where, AURA + " that is no trait or has no place around the creature,", entry);
        }
        return oneOf(where, entry, AURA, AURAS::containsKey, AURAS::get);
    }

    /** A property whose value must be one of a fixed set of words, as what that word means. */
    private static <T> T oneOf(String where, JsonNode entry, String property, Predicate<String> known,
            java.util.function.Function<String, T> meaning) {
        JsonNode value = entry.path(property);
        if (!value.isString() || !known.test(value.stringValue())) {
            throw wrong(where, property, value);
        }
        return meaning.apply(value.stringValue());
    }

    /** A size in feet: absent (zero), or a whole number above zero. */
    private static int feet(String where, JsonNode entry, String property) {
        JsonNode value = entry.path(property);
        if (value.isMissingNode()) {
            return 0;
        }
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() <= 0) {
            throw wrong(where, property, value);
        }
        return value.intValue();
    }

    /** A shape has exactly the sizes that describe it: see {@link SaveAction}. */
    private static void requireSizesOf(String where, Shape shape, int sizeFt, int widthFt, int rangeFt) {
        boolean sized = shape != null && shape != Shape.SINGLE;
        boolean ranged = shape == Shape.SPHERE || shape == Shape.SINGLE;
        if (sizeFt > 0 != sized || widthFt > 0 != (shape == Shape.LINE) || rangeFt > 0 != ranged) {
            throw new IllegalStateException(where + " is " + shape + " with sizes that do not fit: " + List.of(sizeFt, widthFt, rangeFt));
        }
    }

    /** A flag: absent (false) or a boolean. */
    private static boolean flag(String where, JsonNode entry, String property) {
        JsonNode value = entry.path(property);
        if (!value.isMissingNode() && !value.isBoolean()) {
            throw wrong(where, property, value);
        }
        return value.booleanValue(false);
    }

    /** Positions of damage rows: absent (none), or an array of whole numbers from zero up, each greater than the last. */
    private static List<Integer> positions(String where, JsonNode array) {
        List<Integer> out = new ArrayList<>();
        for (JsonNode value : elements(where, array, CONDITIONAL_DAMAGE)) {
            int last = out.isEmpty() ? -1 : out.get(out.size() - 1);
            if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() <= last) {
                throw wrong(where, CONDITIONAL_DAMAGE + " with the position", value);
            }
            out.add(value.intValue());
        }
        return out;
    }

    private static Iterable<JsonNode> elements(String where, JsonNode array, String property) {
        if (array.isMissingNode()) {
            return List.of();
        }
        if (!array.isArray()) {
            throw wrong(where, property + ", which must be an array,", array);
        }
        return array;
    }

    private static IllegalStateException wrong(String where, String property, JsonNode value) {
        return new IllegalStateException(where + " has " + property + " " + value);
    }

    private static Map<String, Shape> shapes() {
        Map<String, Shape> out = new LinkedHashMap<>();
        out.put("cone", Shape.CONE);
        out.put("line", Shape.LINE);
        out.put("emanation", Shape.EMANATION);
        out.put("sphere", Shape.SPHERE);
        out.put("single", Shape.SINGLE);
        return out;
    }
}
