package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Row;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads what a stat block says about the spells its monster casts: the Spellcasting action with its DC, its attack bonus and
 * its list, and the legendary options that cast a spell.
 *
 * <p>The seed's text of a Spellcasting action ends where its list begins ("... using Charisma as the spellcasting ability (spell
 * save DC 17, +9 to hit with spell attacks):"). The list is in the seed's table of monsters' spells, with how often each can be
 * cast but without the level: that is read where another row names the spell ("Spellcasting to cast Acid Arrow (level 3
 * version)"), the Multiattack first, and is else the spell's own. A spell named by a row and not in the list, and a
 * Spellcasting action in any other words, stop the generator.
 */
final class SpellcastingGrammar {

    /** The action that holds a monster's list of spells. */
    static final String SPELLCASTING = "Spellcasting";

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final String MONSTER = "The [a-z' -]+?";
    private static final String CAST_AT = MultiattackGrammar.NAME + "(?: \\(level (\\d) version\\))?";
    private static final String ONCE = "( " + MONSTER + " can't take this action again until the start of its next turn\\.)?";

    private static final Pattern ACTION = Pattern.compile("^" + MONSTER + " casts one of the following spells, "
            + "(?:requiring no (?:spell|Material|Somatic or Material) components and )?using [A-Z][a-z]+ as (?:the )?spellcasting ability"
            + "(?: \\(spell save DC (\\d+)(?:, \\+(\\d+) to hit with spell attacks)?\\))?:$");
    /** "The dragon uses Spellcasting to cast Invisibility on itself, and it can fly up to half its Fly Speed. The dragon can't ..." */
    private static final Pattern OPTION_THROUGH_THE_ACTION = Pattern.compile("^" + MONSTER + " uses Spellcasting to cast " + CAST_AT
            + "( on itself)?(, and it can fly up to half its Fly Speed)?\\." + ONCE + "$");
    /** "The dragon casts Fear, requiring no Material components and using Charisma as the spellcasting ability (spell save DC 14)." */
    private static final Pattern OPTION_OF_ITS_OWN = Pattern.compile("^" + MONSTER + " casts " + CAST_AT + ", "
            + "(?:requiring no (?:spell|Material) components and )?using (?:the same spellcasting ability as Spellcasting"
            + "|[A-Z][a-z]+ as the spellcasting ability \\(spell save DC (\\d+)\\))\\." + ONCE + "$");
    /** "... the hag can cast one of the following spells, ... (spell save DC 11): Augury, Find Familiar, ..., or Unseen Servant." */
    private static final Pattern LIST_IN_THE_TEXT = Pattern.compile(" can cast one of the following spells, [^:]+: ([^.]+)\\.");
    private static final Pattern PER_DAY = Pattern.compile("(\\d)/day");

    /**
     * One spell of a row's list in the seed.
     *
     * @param level the level the spell itself has
     * @param frequency {@code at_will}, or {@code 1/day}
     * @param asksForAnAttackRoll its own text makes a spell attack
     */
    record Listed(String name, int level, String frequency, boolean asksForAnAttackRoll) {}

    /**
     * What the overrides say of spells.
     *
     * @param setAside the spells with no bearing on a fight here
     * @param workedOut the monsters whose text leaves out the attack bonus that a spell of theirs needs: it is 8 less than their DC
     */
    record Ledger(Set<String> setAside, Set<String> workedOut) {

        static Ledger of(JsonNode overrides) {
            Set<String> setAside = new LinkedHashSet<>();
            for (JsonNode group : overrides.path("spells").path("setAside")) {
                for (JsonNode name : group.path("names")) {
                    if (group.path("reason").asString("").isBlank() || !setAside.add(name.asString())) {
                        throw new IllegalStateException("the overrides set a spell aside twice, or without a reason: " + name.asString());
                    }
                }
            }
            Set<String> workedOut = new LinkedHashSet<>();
            overrides.path("spells").path("attackBonusWorkedOut").path("slugs").forEach(slug -> workedOut.add(slug.asString()));
            return new Ledger(setAside, workedOut);
        }

        /** Stop when it speaks of a spell that no monster casts, or of a monster that casts none. */
        void requireAllUsed(Map<String, List<Row>> statBlocks) {
            Set<String> spells = new LinkedHashSet<>(setAside);
            Set<String> casters = new LinkedHashSet<>(workedOut);
            statBlocks.forEach((slug, rows) -> {
                rows.forEach(row -> row.spells().forEach(spell -> spells.remove(spell.name())));
                action(rows).ifPresent(row -> casters.remove(slug));
            });
            if (!spells.isEmpty() || !casters.isEmpty()) {
                throw new IllegalStateException("the overrides speak of spells or casters that the seeds do not have: " + spells + casters);
            }
        }

        /**
         * Whether nothing that the row casts has any bearing on a fight. A row that casts nothing is not meant, and one whose text
         * has other spells than the seed's list stops the generator.
         */
        boolean setsAsideAllOf(String slug, Row row) {
            Matcher text = LIST_IN_THE_TEXT.matcher(row.text());
            if (text.find()) {
                Set<String> named = Set.of(text.group(1).split(", (?:or )?"));
                Set<String> listed = row.spells().stream().map(Listed::name).collect(Collectors.toSet());
                if (!named.equals(listed)) {
                    throw new IllegalStateException(slug + " / " + row.name() + " casts " + named + ", and the seed lists " + listed);
                }
            }
            return !row.spells().isEmpty() && row.spells().stream().allMatch(spell -> setAside.contains(spell.name()));
        }
    }

    private SpellcastingGrammar() {}

    private static Optional<Row> action(List<Row> rows) {
        return rows.stream().filter(row -> row.section().equals("action") && row.name().equals(SPELLCASTING)).findFirst();
    }

    /**
     * The Spellcasting action of a stat block; empty for one that has none.
     *
     * @param multiattack the transcribed Multiattack, whose spells are given the level they are cast at; null for none
     * @param legendary the transcribed legendary actions; null for none
     */
    static Optional<ObjectNode> action(String slug, List<Row> rows, ObjectNode multiattack, ObjectNode legendary, Ledger ledger) {
        Optional<Row> row = action(rows);
        Map<String, Integer> named = new LinkedHashMap<>();
        if (multiattack != null) {
            multiattack.findParents(MultiattackGrammar.SPELL).forEach(cast -> named(slug, row, (ObjectNode) cast, named));
        }
        if (row.isEmpty()) {
            return Optional.empty();
        }
        if (legendary != null) {
            for (JsonNode option : legendary.path("options")) {
                if (option.has(MultiattackGrammar.SPELL)) {
                    named.putIfAbsent(option.get(MultiattackGrammar.SPELL).asString(), option.get(MultiattackGrammar.LEVEL).asInt());
                }
            }
        }
        return Optional.of(action(slug, row.get(), named, ledger));
    }

    private static ObjectNode action(String slug, Row row, Map<String, Integer> named, Ledger ledger) {
        Matcher text = ACTION.matcher(row.text());
        if (!text.matches() || row.spells().isEmpty()) {
            throw new IllegalStateException("the Spellcasting of " + slug + " is not in the words the generator knows, or lists no spell: " + row.text());
        }
        ObjectNode out = JSON.objectNode();
        if (text.group(1) != null) {
            out.put(MonsterMechanicsFile.DC, Integer.parseInt(text.group(1)));
        }
        List<Listed> forAFight = row.spells().stream().filter(spell -> !ledger.setAside().contains(spell.name())).toList();
        attackBonus(slug, text, forAFight, ledger).ifPresent(bonus -> out.put(MonsterMechanicsFile.ATTACK_BONUS, bonus));
        ObjectNode spells = out.putObject(MonsterMechanicsFile.SPELLS);
        ArrayNode setAside = JSON.arrayNode();
        for (Listed spell : row.spells()) {
            if (forAFight.contains(spell)) {
                ObjectNode entry = spells.putObject(spell.name()).put(MultiattackGrammar.LEVEL, named.getOrDefault(spell.name(), spell.level()));
                usesPerDay(slug, spell).ifPresent(uses -> entry.put(MonsterMechanicsFile.PER_DAY, uses));
            } else {
                setAside.add(spell.name());
            }
        }
        if (!setAside.isEmpty()) {
            out.set(MonsterMechanicsFile.SET_ASIDE, setAside);
        }
        return out;
    }

    /** The bonus the text prints, or the one the overrides ask to work out. A spell that needs one and has none stops the generator. */
    private static Optional<Integer> attackBonus(String slug, Matcher text, List<Listed> forAFight, Ledger ledger) {
        String dc = text.group(1);
        String printed = text.group(2);
        boolean missing = printed == null && forAFight.stream().anyMatch(Listed::asksForAnAttackRoll);
        if (missing != ledger.workedOut().contains(slug) || missing && dc == null) {
            throw new IllegalStateException("the attack bonus of " + slug + " is worked out when a spell needs one and the text has none: " + text.group());
        }
        if (missing) {
            return Optional.of(Integer.parseInt(dc) - 8);
        }
        return Optional.ofNullable(printed).map(Integer::parseInt);
    }

    private static Optional<Integer> usesPerDay(String slug, Listed spell) {
        if (spell.frequency().equals("at_will")) {
            return Optional.empty();
        }
        Matcher perDay = PER_DAY.matcher(spell.frequency());
        if (!perDay.matches()) {
            throw new IllegalStateException(slug + " casts " + spell.name() + " as often as nobody knows: " + spell.frequency());
        }
        return Optional.of(Integer.parseInt(perDay.group(1)));
    }

    /** Give a spell of the Multiattack the level it is cast at, and note it. */
    private static void named(String slug, Optional<Row> action, ObjectNode cast, Map<String, Integer> named) {
        String name = cast.get(MultiattackGrammar.SPELL).asString();
        int own = listed(slug, action, name).level();
        cast.put(MultiattackGrammar.LEVEL, level(slug, name, cast.path(MultiattackGrammar.LEVEL).asInt(own), own));
        named.putIfAbsent(name, cast.get(MultiattackGrammar.LEVEL).asInt());
    }

    private static Listed listed(String slug, Optional<Row> row, String name) {
        return row.stream().flatMap(r -> r.spells().stream()).filter(spell -> spell.name().equals(name)).findFirst()
                .orElseThrow(() -> new IllegalStateException("a row of " + slug + " casts a spell that the seed's list does not have: " + name));
    }

    private static int level(String slug, String name, int castAt, int own) {
        if (castAt < own) {
            throw new IllegalStateException(slug + " casts " + name + " at level " + castAt + ", below its own");
        }
        return castAt;
    }

    /**
     * Add to a legendary option what spell it casts, at which level, on whom if on the monster itself, with which DC if it prints
     * its own, and how often a round. An option in other words is left as it is.
     */
    static void option(String slug, Row row, List<Row> rows, ObjectNode option) {
        Matcher through = OPTION_THROUGH_THE_ACTION.matcher(row.text());
        Matcher ofItsOwn = OPTION_OF_ITS_OWN.matcher(row.text());
        if (through.matches()) {
            cast(slug, listed(slug, action(rows), through.group(1)), through, option);
            if (through.group(3) != null) {
                option.put(MonsterMechanicsFile.ON_ITSELF, true);
            }
            if (through.group(4) != null) {
                option.put(MonsterMechanicsFile.MOVE, MonsterMechanicsFile.HALF_FLY_SPEED);
            }
            once(through.group(5), option);
        } else if (ofItsOwn.matches()) {
            if (row.spells().size() != 1) {
                throw new IllegalStateException(slug + " / " + row.name() + " casts one spell, and the seed lists " + row.spells());
            }
            cast(slug, listed(slug, Optional.of(row), ofItsOwn.group(1)), ofItsOwn, option);
            if (ofItsOwn.group(3) != null) {
                option.put(MonsterMechanicsFile.DC, Integer.parseInt(ofItsOwn.group(3)));
            } else if (action(rows).isEmpty()) {
                throw new IllegalStateException(slug + " / " + row.name() + " casts as Spellcasting does, which the stat block does not have");
            }
            once(ofItsOwn.group(4), option);
        }
    }

    private static void cast(String slug, Listed spell, Matcher text, ObjectNode option) {
        int castAt = text.group(2) == null ? spell.level() : Integer.parseInt(text.group(2));
        option.put(MultiattackGrammar.SPELL, spell.name()).put(MultiattackGrammar.LEVEL, level(slug, spell.name(), castAt, spell.level()));
    }

    private static void once(String sentence, ObjectNode option) {
        if (sentence != null) {
            option.put(SaveActionsReader.ONCE_PER_ROUND, true);
        }
    }
}
