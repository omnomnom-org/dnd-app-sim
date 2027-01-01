package org.omnomnom.dnd.sim.adapter.in.web.simulate;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.application.error.SimException.FieldError;
import org.omnomnom.dnd.sim.application.error.UnprocessableException;

/**
 * The fields of a request body that nothing reads. Some names are reserved for what a hero will be able to choose later:
 * they are refused wherever a hero is described, so that nobody takes an answer for one that heeded them.
 */
final class UnreadFields {

    /**
     * The name under which a body record declares the map of its unread fields: one no request can mean, since Jackson
     * would hand a field of that name to the map itself instead of putting it in.
     */
    static final String MAP_NAME = "\u0000";

    /** The names reserved for later choices of a hero, in the order errors name them. */
    static final List<String> RESERVED =
            List.of("species", "background", "feats", "items", "masteries", "spells", "classes", "subclass", "effects",
                    "equipment", "notPlayed");

    private static final Set<String> PLURAL = Set.of("feats", "items", "masteries", "spells", "classes", "effects");

    /** How many unknown fields one refusal names, and how much of each name. */
    private static final int MOST_NAMED = 10;

    private static final int LONGEST_NAME = 64;

    private UnreadFields() {}

    /**
     * The unread fields of one object of the body.
     *
     * @param path the request path of the object; empty for the body itself
     */
    record Unread(String path, Map<String, Object> fields) {

        private String field(String name) {
            return path.isEmpty() ? name : path + "." + name;
        }
    }

    /** Refuse every reserved name that carries something; null and an empty list count as left out. */
    static void refuseReserved(Collection<Unread> objects) {
        refuse("not-built-yet", objects.stream()
                .flatMap(object -> RESERVED.stream()
                        .filter(name -> carriesSomething(object.fields().get(name)))
                        .map(name -> new FieldError(object.field(name),
                                name + (PLURAL.contains(name) ? " are" : " is") + " not played yet; leave the field out",
                                "not-built-yet")))
                .toList());
    }

    /** Refuse the fields that are neither known nor reserved. */
    static void refuseUnknown(Collection<Unread> objects) {
        refuse("unknown-field", objects.stream()
                .flatMap(object -> object.fields().keySet().stream()
                        .filter(name -> !RESERVED.contains(name))
                        .sorted()
                        .map(name -> unknown(object, shortened(name))))
                .limit(MOST_NAMED)
                .toList());
    }

    private static FieldError unknown(Unread object, String name) {
        return new FieldError(object.field(name), name + " is not a field here; leave it out", "unknown-field");
    }

    private static boolean carriesSomething(Object value) {
        return value != null && !(value instanceof List<?> list && list.isEmpty());
    }

    /** At most the first characters of a name a stranger chose, cut between characters and not within one. */
    private static String shortened(String name) {
        return name.codePointCount(0, name.length()) <= LONGEST_NAME
                ? name
                : name.substring(0, name.offsetByCodePoints(0, LONGEST_NAME));
    }

    private static void refuse(String code, List<FieldError> errors) {
        if (!errors.isEmpty()) {
            throw new UnprocessableException(code, errors.get(0).message(), errors);
        }
    }
}
