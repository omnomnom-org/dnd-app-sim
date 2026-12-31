package org.omnomnom.dnd.sim.adapter.out.content;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Transcribes the prose of every seed stat block into {@code mechanics/monster-mechanics.json}, the file the service
 * reads at startup ({@link MonsterMechanicsFile}). Nothing is parsed while the service runs: this generator runs at
 * development time ({@code ./gradlew :sim-content:generateMonsterMechanics}), its output is committed, and a test
 * fails when the committed file no longer matches what the seeds produce.
 *
 * <p>It reads four things from each stat block: the Multiattack ({@link MultiattackGrammar}), legendary actions that
 * make an attack, how each attack's damage in the text lines up with its damage rows in the seed (plain-number damage
 * the seed leaves out, and rows for damage dealt only under a condition), and what each attack does on a hit beyond
 * damage. Every
 * other row is listed with a kind, so the monster compiler can report what it does not model. What cannot be read from
 * the prose is written by hand in {@code mechanics/monster-mechanics-overrides.json}; a Multiattack that is neither
 * readable nor overridden stops the generator, so nothing is ever guessed.
 */
public final class MonsterMechanicsGenerator {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final JsonMapper MAPPER = JsonMapper.builder().build();
    private static final String OVERRIDES = "/mechanics/monster-mechanics-overrides.json";

    private static final String SECTION_ACTION = "action";
    private static final String SECTION_LEGENDARY = "legendary_action";
    private static final String MULTIATTACK = "Multiattack";
    private static final String NON_COMBAT = "non-combat";
    private static final String REGENERATION = "regeneration";
    private static final Pattern REGENERATES = Pattern.compile("regains (\\d+) Hit Points at the start of each of its turns");
    private static final Pattern REGENERATION_STOPPED =
            Pattern.compile("takes (\\w+) or (\\w+) damage, this trait doesn't function on [\\w' ]+ next turn");

    /** The stat-block sections whose rows are listed with a kind, and the JSON property each is listed under. */
    private static final Map<String, String> LISTED_SECTIONS = sections();

    private static final String SIGN = "[+\u2212\u2013-]";
    private static final String DAMAGE = "\\d+ (?:\\(\\d+d\\d+(?: " + SIGN + " \\d+)?\\) )?[A-Z][a-z]+ damage";
    private static final String HIT = "Hit: ";

    /** One damage clause: the amount, the dice if it has any, the type. */
    private static final Pattern DAMAGE_CLAUSE =
            Pattern.compile("(\\d+) (\\(\\d+d\\d+(?: " + SIGN + " \\d+)?\\) )?([A-Z][a-z]+) damage");

    /** The damage a hit always deals: the clauses straight after "Hit:", joined by "plus". */
    private static final String DAMAGE_CHAIN = DAMAGE + "(?: plus " + DAMAGE + ")*";
    private static final Pattern ALWAYS_DEALT = Pattern.compile(HIT + DAMAGE_CHAIN);

    /** "7 Piercing damage (dash) or 12 Piercing damage if ... (dash) plus 4 Acid damage": the last clause is always dealt too. */
    private static final Pattern ALWAYS_DEALT_AFTER_ASIDE =
            Pattern.compile(HIT + DAMAGE + "\u2014or " + DAMAGE + " if [^\u2014]+\u2014plus (" + DAMAGE + ")");

    /**
     * An attack's text: the roll (group 1 is a condition on it, if any), reach or range, then the damage a hit always
     * deals (a few attacks deal none) and the rest (group 3).
     */
    private static final Pattern ATTACK_TEXT = Pattern.compile(
            "^(?:Melee|Ranged|Melee or Ranged) Attack Roll: " + SIGN + "\\d+(?: to hit)?(?: \\((with [^)]*)\\))?, "
                    + "(?:reach|range) [^:]+? " + HIT + "(" + DAMAGE_CHAIN + ")?(.*)$",
            Pattern.DOTALL);
    private static final Pattern LEGENDARY_ATTACK = Pattern.compile(
            "^The [a-z' -]+? (?:(moves up to half its Speed)( without provoking Opportunity Attacks)?, and it "
                    + "|can teleport up to (\\d+) feet to an unoccupied space it can see, and it )?"
                    + "makes one " + MultiattackGrammar.NAME + "(?: or " + MultiattackGrammar.NAME + ")? attack\\.$");
    private static final Pattern PARENTHETICAL = Pattern.compile("\\s*\\(.*\\)$");

    /** What a hit can do beyond damage, as the label to record and the words that give it away. */
    private static final Map<String, String> RIDER_WORDS = riderWords();

    /** One row of a stat block, with the damage rows the seed holds for it. */
    private record Row(String section, String name, String usage, String attackKind, String text, List<Damage> damage) {
        boolean isAttack() {
            return attackKind != null;
        }

        boolean isRegeneration() {
            return section.equals("trait") && name.equals("Regeneration");
        }
    }

    /** An amount of damage of one type, as a seed row or a clause of the text states it. */
    private record Damage(int amount, String type) {}

    /** A damage clause of an attack's text, and whether a hit always deals it. */
    private record Clause(Damage damage, boolean hasDice, boolean alwaysDealt) {}

    /** What the generator notes about a monster's attacks, each keyed by attack name. */
    private record AttackNotes(ObjectNode flatDamage, ObjectNode conditionalDamage, ObjectNode limitedUse, ObjectNode riders) {}

    private MonsterMechanicsGenerator() {}

    /** Write the mechanics file to the path given as the only argument. */
    public static void main(String[] args) throws IOException {
        if (args.length != 1) {
            throw new IllegalArgumentException("usage: MonsterMechanicsGenerator <output file>");
        }
        Files.writeString(Path.of(args[0]), generate(), StandardCharsets.UTF_8);
    }

    /** The mechanics file for the bundled seeds: a JSON object with one line per monster, ordered by slug. */
    static String generate() {
        JsonNode overrides = overrides();
        StringBuilder out = new StringBuilder(64_000);
        out.append("{\n\"about\": ").append(MAPPER.writeValueAsString(
                "Generated from the seed stat blocks by MonsterMechanicsGenerator. Do not edit: change the generator or "
                        + "monster-mechanics-overrides.json and run ./gradlew :sim-content:generateMonsterMechanics."));
        out.append(",\n\"monsters\": {\n");
        List<String> lines = new ArrayList<>();
        readStatBlocks().forEach((slug, rows) -> lines.add(
                MAPPER.writeValueAsString(slug) + ": " + MAPPER.writeValueAsString(transcribe(slug, rows, overrides))));
        out.append(String.join(",\n", lines)).append("\n}\n}\n");
        return out.toString();
    }

    private static JsonNode overrides() {
        try (InputStream in = MonsterMechanicsGenerator.class.getResourceAsStream(OVERRIDES)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource " + OVERRIDES);
            }
            return MAPPER.readTree(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Every active monster's rows in stat-block order, by slug in slug order. */
    private static Map<String, List<Row>> readStatBlocks() {
        Map<String, List<Row>> out = new LinkedHashMap<>();
        String sql = """
                SELECT m.monsterSlug, a.monsterActionID, a.actionSection, a.actionName, a.actionUsage, a.attackKind,
                       a.actionDescription
                FROM Monster m LEFT JOIN MonsterAction a USING (monsterID)
                WHERE m.active = 1 ORDER BY m.monsterSlug, a.sortOrder, a.monsterActionID""";
        try (Connection conn = SeedDatabase.open(); Statement st = conn.createStatement()) {
            Map<Integer, List<Damage>> damage = readDamageRows(st);
            try (ResultSet rs = st.executeQuery(sql)) {
                while (rs.next()) {
                    List<Row> rows = out.computeIfAbsent(rs.getString("monsterSlug"), slug -> new ArrayList<>());
                    if (rs.getString("actionName") != null) {
                        rows.add(new Row(
                                rs.getString("actionSection"), rs.getString("actionName"), rs.getString("actionUsage"),
                                rs.getString("attackKind"), rs.getString("actionDescription").replace('\u2019', '\''),
                                damage.getOrDefault(rs.getInt("monsterActionID"), List.of())));
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("failed to read the seed stat blocks", e);
        }
        return out;
    }

    /** The seed's damage rows by action, each action's in the order the compiler reads them. */
    private static Map<Integer, List<Damage>> readDamageRows(Statement st) throws SQLException {
        Map<Integer, List<Damage>> out = new LinkedHashMap<>();
        String sql = """
                SELECT d.monsterActionID, d.damageAvg, t.damageTypeName
                FROM MonsterActionDamage d JOIN DamageType t USING (damageTypeID)
                ORDER BY d.monsterActionID, d.damageIndex""";
        try (ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                out.computeIfAbsent(rs.getInt("monsterActionID"), id -> new ArrayList<>())
                        .add(new Damage(rs.getInt("damageAvg"), rs.getString("damageTypeName")));
            }
        }
        return out;
    }

    // ---- one stat block ------------------------------------------------------------------------

    private static ObjectNode transcribe(String slug, List<Row> rows, JsonNode overrides) {
        ObjectNode out = JSON.objectNode();
        multiattack(slug, rows, overrides).ifPresent(m -> out.set("multiattack", m));
        legendary(slug, rows, overrides).ifPresent(l -> out.set("legendary", l));

        AttackNotes notes = new AttackNotes(JSON.objectNode(), JSON.objectNode(), JSON.objectNode(), JSON.objectNode());
        for (Row row : rows) {
            if (row.isAttack()) {
                attack(slug, row, notes);
            }
        }
        setIfPresent(out, "flatDamage", notes.flatDamage());
        setIfPresent(out, "conditionalDamage", notes.conditionalDamage());
        setIfPresent(out, "limitedUse", notes.limitedUse());
        setIfPresent(out, "riders", notes.riders());
        rows.stream().filter(Row::isRegeneration).forEach(row -> out.set(REGENERATION, regeneration(slug, row)));

        LISTED_SECTIONS.forEach((section, property) -> {
            ObjectNode listed = JSON.objectNode();
            for (Row row : rows) {
                boolean listedHere = row.section().equals(section) && !row.isAttack() && !row.name().equals(MULTIATTACK);
                if (listedHere) {
                    listed.put(row.name(), row.isRegeneration() ? REGENERATION : kindOf(slug, property, row, overrides));
                }
            }
            setIfPresent(out, property, listed);
        });
        return out;
    }

    /** The Regeneration trait: how much it restores each turn, and the damage types that stop it for a turn. */
    private static ObjectNode regeneration(String slug, Row row) {
        Matcher amount = REGENERATES.matcher(row.text());
        Matcher stopped = REGENERATION_STOPPED.matcher(row.text());
        boolean whileStanding = row.text().contains("if it has at least 1 Hit Point");
        if (!amount.find() || stopped.find() == whileStanding) {
            throw new IllegalStateException(slug + ": cannot read the Regeneration trait: " + row.text());
        }
        ObjectNode out = JSON.objectNode();
        out.put("amount", Integer.parseInt(amount.group(1)));
        if (!whileStanding) {
            ArrayNode types = out.putArray("stoppedBy");
            types.add(stopped.group(1).toLowerCase(Locale.ROOT));
            types.add(stopped.group(2).toLowerCase(Locale.ROOT));
        }
        return out;
    }

    private static void setIfPresent(ObjectNode parent, String property, ObjectNode value) {
        if (!value.isEmpty()) {
            parent.set(property, value);
        }
    }

    // ---- Multiattack ---------------------------------------------------------------------------

    private static Optional<ObjectNode> multiattack(String slug, List<Row> rows, JsonNode overrides) {
        Optional<Row> row = rows.stream().filter(r -> r.name().equals(MULTIATTACK)).findFirst();
        if (row.isEmpty()) {
            return Optional.empty();
        }
        JsonNode byHand = overrides.path("multiattack").path(slug);
        if (byHand.isObject()) {
            ObjectNode copy = ((ObjectNode) byHand).deepCopy();
            copy.remove("note");
            return Optional.of(copy);
        }
        ObjectNode parsed = MultiattackGrammar.parse(row.get().text()).orElseThrow(() -> new IllegalStateException(
                "Multiattack of " + slug + " is not in a shape the grammar knows; transcribe it by hand in " + OVERRIDES
                        + ": " + row.get().text()));
        if (contains(overrides.path("formsSharingOneMultiattack").path("slugs"), slug)) {
            dropAttacksTheFormLacks(parsed, rows);
        }
        useRowNames(parsed, rows);
        return Optional.of(parsed);
    }

    /** A lycanthrope's forms share one Multiattack text; a form simply cannot make the attacks it does not have. */
    private static void dropAttacksTheFormLacks(ObjectNode multiattack, List<Row> rows) {
        Set<String> has = new LinkedHashSet<>();
        rows.stream().filter(Row::isAttack).forEach(r -> has.add(r.name()));
        for (JsonNode routine : multiattack.path(MultiattackGrammar.ROUTINES)) {
            keepKnownAttacks((ArrayNode) routine.path(MultiattackGrammar.STEPS), has);
        }
        if (multiattack.has(MultiattackGrammar.REPLACEMENTS)) {
            ArrayNode replacements = (ArrayNode) multiattack.get(MultiattackGrammar.REPLACEMENTS);
            keepKnownAttacks(replacements, has);
            if (replacements.isEmpty()) {
                multiattack.remove(MultiattackGrammar.REPLACEMENTS);
            }
        }
    }

    /** Remove unknown attack names from each element's attack list, and elements left with no attack at all. */
    private static void keepKnownAttacks(ArrayNode elements, Set<String> known) {
        for (int i = elements.size() - 1; i >= 0; i--) {
            JsonNode attacks = elements.get(i).path(MultiattackGrammar.ATTACKS);
            if (!attacks.isArray()) {
                continue;
            }
            ArrayNode kept = JSON.arrayNode();
            attacks.forEach(a -> {
                if (known.contains(a.asString())) {
                    kept.add(a);
                }
            });
            if (kept.isEmpty()) {
                elements.remove(i);
            } else {
                ((ObjectNode) elements.get(i)).set(MultiattackGrammar.ATTACKS, kept);
            }
        }
    }

    /** Refer to abilities by the full name of their row ("Entangling Rope (Requires Magic Rope)"). */
    private static void useRowNames(JsonNode node, List<Row> rows) {
        if (node.isObject() && node.has(MultiattackGrammar.USE)) {
            String name = node.get(MultiattackGrammar.USE).asString();
            rows.stream()
                    .filter(r -> !r.name().equals(name) && PARENTHETICAL.matcher(r.name()).replaceFirst("").equals(name))
                    .findFirst()
                    .ifPresent(r -> ((ObjectNode) node).put(MultiattackGrammar.USE, r.name()));
        }
        node.forEach(child -> useRowNames(child, rows));
    }

    // ---- legendary actions ---------------------------------------------------------------------

    private static Optional<ObjectNode> legendary(String slug, List<Row> rows, JsonNode overrides) {
        ArrayNode options = JSON.arrayNode();
        for (Row row : rows) {
            if (!row.section().equals(SECTION_LEGENDARY)) {
                continue;
            }
            ObjectNode option = options.addObject().put("name", row.name());
            Matcher m = LEGENDARY_ATTACK.matcher(row.text());
            if (m.matches()) {
                ArrayNode attacks = option.putArray(MultiattackGrammar.ATTACKS).add(m.group(4));
                if (m.group(5) != null) {
                    attacks.add(m.group(5));
                }
                if (m.group(1) != null) {
                    option.put("move", m.group(2) == null ? "half-speed" : "half-speed-unprovoking");
                } else if (m.group(3) != null) {
                    option.put("teleportFt", Integer.parseInt(m.group(3)));
                }
            }
        }
        if (options.isEmpty()) {
            return Optional.empty();
        }
        JsonNode uses = overrides.path("legendaryUses");
        ObjectNode out = JSON.objectNode();
        out.put("uses", uses.path("bySlug").path(slug).asInt(uses.path("default").asInt()));
        out.set("options", options);
        return Optional.of(out);
    }

    // ---- attacks -------------------------------------------------------------------------------

    private static void attack(String slug, Row row, AttackNotes notes) {
        String where = slug + " / " + row.name();
        if (!row.section().equals(SECTION_ACTION)) {
            throw new IllegalStateException("attack outside the action section: " + where);
        }
        if (row.usage() != null) {
            notes.limitedUse().put(row.name(), row.usage().replace('\u2013', '-'));
        }
        damage(where, row, notes);
        List<String> labels = riderLabels(row.text()).orElseThrow(() -> new IllegalStateException(
                "attack text of " + where + " is not in the shape the generator knows: " + row.text()));
        if (!labels.isEmpty()) {
            ArrayNode list = notes.riders().putArray(row.name());
            labels.forEach(list::add);
        }
    }

    /**
     * Line the damage clauses of an attack's text up with the damage rows the seed holds for it, and note where they
     * part: a plain-number clause the seed has no row for (the hit always deals it, so it is recorded as flat damage),
     * and a row for damage that is only dealt under a condition (recorded by its position, so the compiler leaves it
     * out). Anything else that does not line up stops the generator.
     */
    private static void damage(String where, Row row, AttackNotes notes) {
        ArrayNode conditional = JSON.arrayNode();
        int next = 0;
        for (Clause clause : clauses(row.text())) {
            boolean hasRow = next < row.damage().size() && row.damage().get(next).equals(clause.damage());
            if (hasRow) {
                if (!clause.alwaysDealt()) {
                    conditional.add(next);
                }
                next++;
            } else if (clause.alwaysDealt()) {
                if (clause.hasDice() || notes.flatDamage().has(row.name())) {
                    throw new IllegalStateException("damage of " + where + " does not match its seed rows: " + row.text());
                }
                notes.flatDamage().putObject(row.name())
                        .put("amount", clause.damage().amount())
                        .put("type", clause.damage().type().toLowerCase(Locale.ROOT));
            }
        }
        if (next != row.damage().size()) {
            throw new IllegalStateException("seed damage rows of " + where + " are not all in its text: " + row.text());
        }
        if (!conditional.isEmpty()) {
            notes.conditionalDamage().set(row.name(), conditional);
        }
    }

    /** Every damage clause of an attack's text from "Hit:" on, in order. */
    private static List<Clause> clauses(String text) {
        int hit = text.indexOf(HIT);
        if (hit < 0) {
            return List.of();
        }
        String fromHit = text.substring(hit);
        Matcher always = ALWAYS_DEALT.matcher(fromHit);
        int alwaysEnd = always.lookingAt() ? always.end() : 0;
        Matcher aside = ALWAYS_DEALT_AFTER_ASIDE.matcher(fromHit);
        int afterAside = aside.lookingAt() ? aside.start(1) : -1;
        List<Clause> out = new ArrayList<>();
        Matcher m = DAMAGE_CLAUSE.matcher(fromHit);
        while (m.find()) {
            boolean alwaysDealt = m.start() < alwaysEnd || m.start() == afterAside;
            out.add(new Clause(new Damage(Integer.parseInt(m.group(1)), m.group(3)), m.group(2) != null, alwaysDealt));
        }
        return out;
    }

    /**
     * What an attack does beyond rolling to hit and dealing its damage, as labels: a condition on the roll, and what
     * the text after the damage imposes. An empty list is an attack that only deals damage; an empty result is a text
     * that is not in the shape of an attack.
     */
    static Optional<List<String>> riderLabels(String attackText) {
        Matcher m = ATTACK_TEXT.matcher(attackText);
        if (!m.matches()) {
            return Optional.empty();
        }
        List<String> labels = new ArrayList<>();
        if (m.group(1) != null) {
            labels.add("conditional-advantage");
        }
        String rest = m.group(3).strip();
        if (!rest.equals(".") && !rest.isEmpty()) {
            int before = labels.size();
            RIDER_WORDS.forEach((label, words) -> {
                if (Pattern.compile(words).matcher(rest).find()) {
                    labels.add(label);
                }
            });
            if (labels.size() == before) {
                labels.add("other");
            }
        }
        return Optional.of(labels);
    }

    // ---- every other row -----------------------------------------------------------------------

    /** The kind of a row that is not an attack: non-combat when the overrides say so, else what its text shows. */
    private static String kindOf(String slug, String property, Row row, JsonNode overrides) {
        String name = PARENTHETICAL.matcher(row.name()).replaceFirst("");
        boolean combatHere = contains(overrides.path("combatForSomeMonsters").path(name), slug);
        if (!combatHere) {
            for (JsonNode group : overrides.path("nonCombat").path(property)) {
                if (contains(group.path("names"), name)) {
                    return NON_COMBAT;
                }
            }
        }
        if (row.text().contains("Saving Throw:")) {
            return "save";
        }
        if (name.contains("Spellcasting") || row.text().contains(" casts ")) {
            return "spell";
        }
        return "other";
    }

    private static boolean contains(JsonNode array, String value) {
        for (JsonNode element : array) {
            if (element.asString().equals(value)) {
                return true;
            }
        }
        return false;
    }

    private static Map<String, String> sections() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("trait", "traits");
        out.put(SECTION_ACTION, "actions");
        out.put("bonus_action", "bonusActions");
        out.put("reaction", "reactions");
        return out;
    }

    private static Map<String, String> riderWords() {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("prone", "Prone");
        out.put("grappled", "Grappled");
        out.put("restrained", "Restrained");
        out.put("poisoned", "Poisoned");
        out.put("paralyzed", "Paralyzed");
        out.put("stunned", "Stunned");
        out.put("frightened", "Frightened");
        out.put("charmed", "Charmed");
        out.put("blinded", "Blinded");
        out.put("incapacitated", "Incapacitated");
        out.put("unconscious", "Unconscious");
        out.put("petrified", "Petrified");
        out.put("saving-throw", "saving throw|Saving Throw");
        out.put("extra-damage", "damage");
        out.put("healing", "regains");
        out.put("max-hp", "Hit Point maximum");
        out.put("forced-movement", "pushed|pulled|push |pull ");
        out.put("curse", "cursed|Cursed");
        return out;
    }
}
