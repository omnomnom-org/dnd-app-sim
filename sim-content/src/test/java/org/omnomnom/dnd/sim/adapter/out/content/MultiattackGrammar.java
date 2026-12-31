package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads the sentences of a 2024 stat block's Multiattack into structure. The SRD writes Multiattack in a small number
 * of fixed shapes ("makes two Claw attacks", "makes three attacks, using Longsword or Longbow in any combination",
 * "... and uses Frightful Presence", "It can replace one attack with a Tail attack"); this grammar covers those shapes
 * and nothing else, so anything it does not recognise comes back empty for a person to transcribe by hand.
 *
 * <p>The result is JSON: {@code routines} (alternatives, each a list of {@code steps}) and {@code replacements}. A step
 * is either {@code count} attacks made with any of the named {@code attacks}, or {@code count} uses of one of the
 * {@code abilities}; an ability is {@code {"use": name}} or {@code {"spell": name, "level": n}}.
 */
final class MultiattackGrammar {

    static final String ROUTINES = "routines";
    static final String REPLACEMENTS = "replacements";
    static final String STEPS = "steps";
    static final String COUNT = "count";
    static final String ATTACKS = "attacks";
    static final String ABILITIES = "abilities";
    static final String CONDITION = "condition";
    static final String TARGET = "target";
    static final String USE = "use";
    static final String SPELL = "spell";
    static final String LEVEL = "level";
    static final String IF_AVAILABLE = "ifAvailable";
    static final String OPTIONAL = "optional";

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    private static final Map<String, Integer> NUMBERS = Map.of("one", 1, "two", 2, "three", 3, "four", 4, "five", 5, "six", 6);
    private static final String N = "(one|two|three|four|five|six)";
    /** An action name: capitalised words, with "of" and "the" allowed between them. */
    static final String NAME = "([A-Z][A-Za-z'-]*(?: (?:of|the|[A-Z][A-Za-z'-]*))*)";

    private static final Pattern LEAD = Pattern.compile("^The [a-z' -]+? makes ");
    private static final Pattern BRANCH_SPLIT = Pattern.compile(",? or it makes | or (?=uses )");
    private static final Pattern CONDITION_TAIL = Pattern.compile(" (if it used " + NAME + " this turn)$");
    private static final Pattern ANY_COMBINATION_PHRASE =
            Pattern.compile("(?:one|two|three|four|five|six) (?:other )?attacks?, using .+? in any combination");
    private static final Pattern USES_PHRASE = Pattern.compile("uses (?:either )?(?:(?!, and makes).)+");
    private static final Pattern PART_SPLIT = Pattern.compile(",\\s*and\\s+(?:it\\s+)?|,\\s*(?:it\\s+)?|\\s+and\\s+(?:it\\s+)?");
    private static final Pattern NAME_SPLIT = Pattern.compile(",\\s*(?:or |and )?|\\s+or\\s+|\\s+and\\s+");

    private static final Pattern ATTACKS_ANY_COMBINATION =
            Pattern.compile(N + " (?:other )?attacks?, using (.+) in any combination");
    private static final Pattern ATTACKS_ONE_NAME = Pattern.compile(N + " " + NAME + " attacks?");
    private static final Pattern ATTACKS_TWO_NAMES = Pattern.compile(N + " " + NAME + " or " + NAME + " attacks?");
    private static final Pattern USES = Pattern.compile("(?:it )?(uses|can use|it can use) (.+?)( twice)?( if available)?");
    private static final Pattern SPELL_USE = Pattern.compile("Spellcasting to cast (.+?)(?: \\(level (\\d) version\\))?");
    private static final Pattern ONE_NAME = Pattern.compile(NAME);
    private static final Pattern A_OR_B = Pattern.compile("\\(A\\) (.+?) or \\(B\\) (.+)");
    private static final Pattern REPLACE = Pattern.compile(
            "It can replace (one|two|any|the " + NAME + ") attacks? with (?:a " + NAME + " attack|a use of (.+?))( if available)?");

    private MultiattackGrammar() {}

    /** The structure of a Multiattack description, or empty if any part of it is not in a shape this grammar knows. */
    static Optional<ObjectNode> parse(String description) {
        String text = description.replace('\u2019', '\'').strip();
        Matcher lead = LEAD.matcher(text);
        if (!lead.find()) {
            return Optional.empty();
        }
        List<String> sentences = new ArrayList<>();
        for (String sentence : text.substring(lead.end()).split("\\.\\s*")) {
            if (!sentence.isBlank()) {
                sentences.add(sentence.strip());
            }
        }
        ObjectNode out = JSON.objectNode();
        ArrayNode routines = out.putArray(ROUTINES);
        for (String branch : BRANCH_SPLIT.split(sentences.get(0))) {
            Optional<ObjectNode> routine = routine(branch);
            if (routine.isEmpty()) {
                return Optional.empty();
            }
            routines.add(routine.get());
        }
        ArrayNode replacements = JSON.arrayNode();
        for (String sentence : sentences.subList(1, sentences.size())) {
            Optional<ObjectNode> replacement = replacement(sentence);
            if (replacement.isEmpty()) {
                return Optional.empty();
            }
            replacements.add(replacement.get());
        }
        if (!replacements.isEmpty()) {
            out.set(REPLACEMENTS, replacements);
        }
        return Optional.of(out);
    }

    /** One alternative: its steps, and the condition it is tied to if it has one. */
    private static Optional<ObjectNode> routine(String branch) {
        String body = branch.strip();
        String condition = null;
        Matcher tail = CONDITION_TAIL.matcher(body);
        if (tail.find()) {
            condition = tail.group(1);
            body = body.substring(0, tail.start());
        }
        // Lists inside a part ("using A, B, or C in any combination", "uses A or B") must survive the split into parts.
        Map<String, String> held = new LinkedHashMap<>();
        String masked = hold(USES_PHRASE, hold(ANY_COMBINATION_PHRASE, body, held), held);
        ObjectNode out = JSON.objectNode();
        ArrayNode steps = out.putArray(STEPS);
        for (String segment : PART_SPLIT.split(masked)) {
            String part = segment;
            for (Map.Entry<String, String> h : held.entrySet()) {
                part = part.replace(h.getKey(), h.getValue());
            }
            part = part.strip().replaceFirst("^makes ", "");
            if (part.isEmpty()) {
                continue;
            }
            Optional<ObjectNode> step = step(part);
            if (step.isEmpty()) {
                return Optional.empty();
            }
            steps.add(step.get());
        }
        if (condition != null) {
            out.put(CONDITION, condition);
        }
        return Optional.of(out);
    }

    private static String hold(Pattern phrase, String text, Map<String, String> held) {
        Matcher m = phrase.matcher(text);
        StringBuilder out = new StringBuilder();
        while (m.find()) {
            String key = "@" + held.size() + "@";
            held.put(key, m.group());
            m.appendReplacement(out, key);
        }
        m.appendTail(out);
        return out.toString();
    }

    private static Optional<ObjectNode> step(String part) {
        Matcher m = ATTACKS_ANY_COMBINATION.matcher(part);
        if (m.matches()) {
            return Optional.of(attackStep(m.group(1), names(m.group(2))));
        }
        m = ATTACKS_ONE_NAME.matcher(part);
        if (m.matches()) {
            return Optional.of(attackStep(m.group(1), List.of(m.group(2))));
        }
        m = ATTACKS_TWO_NAMES.matcher(part);
        if (m.matches()) {
            return Optional.of(attackStep(m.group(1), List.of(m.group(2), m.group(3))));
        }
        m = USES.matcher(part);
        return m.matches() ? abilityStep(m) : Optional.empty();
    }

    private static ObjectNode attackStep(String number, List<String> attacks) {
        ObjectNode step = JSON.objectNode();
        step.put(COUNT, NUMBERS.get(number));
        ArrayNode names = step.putArray(ATTACKS);
        attacks.forEach(names::add);
        return step;
    }

    /** "uses A", "uses A or B", "uses A twice", "can use A", "uses Spellcasting to cast S", each maybe "if available". */
    private static Optional<ObjectNode> abilityStep(Matcher uses) {
        String body = uses.group(2);
        ObjectNode step = JSON.objectNode();
        step.put(COUNT, uses.group(3) != null ? 2 : 1);
        ArrayNode abilities = step.putArray(ABILITIES);
        Optional<ObjectNode> spell = ability(body).filter(a -> a.has(SPELL));
        if (spell.isPresent()) {
            abilities.add(spell.get());
        } else {
            for (String name : names(body)) {
                if (!ONE_NAME.matcher(name).matches()) {
                    return Optional.empty();
                }
                abilities.addObject().put(USE, name);
            }
        }
        if (uses.group(4) != null) {
            step.put(IF_AVAILABLE, true);
        }
        if (spell.isPresent() || uses.group(1).contains("can use")) {
            step.put(OPTIONAL, true);
        }
        return Optional.of(step);
    }

    private static List<String> names(String list) {
        List<String> out = new ArrayList<>();
        for (String name : NAME_SPLIT.split(list.strip().replaceFirst("^either ", ""))) {
            if (!name.isBlank()) {
                out.add(name.strip());
            }
        }
        return out;
    }

    private static Optional<ObjectNode> ability(String text) {
        Matcher spell = SPELL_USE.matcher(text.strip());
        if (spell.matches()) {
            ObjectNode out = JSON.objectNode().put(SPELL, spell.group(1));
            if (spell.group(2) != null) {
                out.put(LEVEL, Integer.parseInt(spell.group(2)));
            }
            return Optional.of(out);
        }
        return ONE_NAME.matcher(text.strip()).matches()
                ? Optional.of(JSON.objectNode().put(USE, text.strip()))
                : Optional.empty();
    }

    /** "It can replace one attack with a Tail attack" / "... with a use of (A) X or (B) Spellcasting to cast Y". */
    private static Optional<ObjectNode> replacement(String sentence) {
        Matcher m = REPLACE.matcher(sentence);
        if (!m.matches()) {
            return Optional.empty();
        }
        ObjectNode out = JSON.objectNode();
        String what = m.group(1);
        out.put(COUNT, NUMBERS.getOrDefault(what, what.equals("any") ? 0 : 1));
        if (m.group(2) != null) {
            out.put(TARGET, m.group(2));
        }
        if (m.group(3) != null) {
            out.putArray(ATTACKS).add(m.group(3));
        } else {
            Matcher either = A_OR_B.matcher(m.group(4).strip());
            List<String> options = either.matches() ? List.of(either.group(1), either.group(2)) : List.of(m.group(4));
            ArrayNode abilities = out.putArray(ABILITIES);
            for (String option : options) {
                Optional<ObjectNode> ability = ability(option);
                if (ability.isEmpty()) {
                    return Optional.empty();
                }
                abilities.add(ability.get());
            }
        }
        if (m.group(5) != null) {
            out.put(IF_AVAILABLE, true);
        }
        return Optional.of(out);
    }
}
