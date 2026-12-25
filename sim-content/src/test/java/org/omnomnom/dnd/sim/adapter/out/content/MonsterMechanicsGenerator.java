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
 * <p>It reads six things from each stat block: the Multiattack ({@link MultiattackGrammar}), legendary actions that
 * make an attack, the spells of the Spellcasting action and of legendary actions ({@link SpellcastingGrammar}), how each attack's damage in the text lines up with its damage rows in the seed (plain-number damage
 * the seed leaves out, and rows for damage dealt only under a condition), what each attack does on a hit beyond
 * damage ({@link EffectGrammar}), and what each action that forces a saving throw says beyond the seed's columns
 * ({@link SaveActionGrammar}).
 * Every other row is listed with a kind, the traits and reactions the engine plays with theirs ({@link TraitGrammar}), so the monster compiler can report what it does not model. What cannot be
 * read from the prose is written by hand in {@code mechanics/monster-mechanics-overrides.json}; a Multiattack or a
 * save action that is neither readable nor overridden stops the generator, so nothing is ever guessed.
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
    private static final String SAVES = "saves";
    private static final String EFFECTS = "effects";
    private static final String NOTE = "note";
    private static final String STRAY_ROWS = "strayRows";
    private static final Pattern REGENERATES = Pattern.compile("regains (\\d+) Hit Points at the start of each of its turns");
    private static final Pattern REGENERATION_STOPPED =
            Pattern.compile("takes (\\w+) or (\\w+) damage, this trait doesn't function on [\\w' ]+ next turn");

    /** The stat-block sections whose rows are listed with a kind, and the JSON property each is listed under. */
    private static final Map<String, String> LISTED_SECTIONS = sections();

    private static final String SIGN = "[+\u2212\u2013-]";
    static final String DAMAGE = "\\d+ (?:\\(\\d+d\\d+(?: " + SIGN + " \\d+)?\\) )?[A-Z][a-z]+ damage";
    private static final String HIT = "Hit: ";

    /** One damage clause: the amount, the dice if it has any, the type. */
    static final Pattern DAMAGE_CLAUSE =
            Pattern.compile("(\\d+) (\\(\\d+d\\d+(?: " + SIGN + " \\d+)?\\) )?([A-Z][a-z]+) damage");

    /** The damage a hit always deals: the clauses straight after "Hit:", joined by "plus". */
    static final String DAMAGE_CHAIN = DAMAGE + "(?: plus " + DAMAGE + ")*";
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
    /** "The mummy uses Dreadful Glare. The mummy can't take this action again until the start of its next turn." */
    private static final Pattern LEGENDARY_USE = Pattern.compile(
            "^The [a-z' -]+? uses ([A-Z][A-Za-z' -]+)\\.( The [a-z' -]+? can't take this action again until the start of its next turn\\.)?$");
    private static final Pattern REACH = Pattern.compile("\\breach (\\d+) ft\\b");
    private static final Pattern PARENTHETICAL = Pattern.compile("\\s*\\(.*\\)$");

    /** What a hit can do beyond damage, as the label to record and the words that give it away. */
    static final Map<String, String> RIDER_WORDS = riderWords();

    /**
     * One row of a stat block, with the damage rows the seed holds for it.
     *
     * @param save the saving throw in the seed's columns; null for a row without an ability and a DC there
     * @param spells what the seed lists that the row casts, those that can be cast most often first
     */
    record Row(
            String section, String name, String usage, String attackKind, SaveActionGrammar.Header save, String text,
            List<Damage> damage, List<SpellcastingGrammar.Listed> spells) {

        /** A row that casts nothing. */
        Row(String section, String name, String usage, String attackKind, SaveActionGrammar.Header save, String text, List<Damage> damage) {
            this(section, name, usage, attackKind, save, text, damage, List.of());
        }

        boolean isAttack() {
            return attackKind != null;
        }

        /** A row that forces a saving throw without an attack roll. */
        boolean isSaveAction() {
            return !isAttack() && text.contains(SaveActionGrammar.SAVING_THROW);
        }

        boolean isRegeneration() {
            return section.equals("trait") && name.equals("Regeneration");
        }
    }

    /** An amount of damage of one type, as a seed row or a clause of the text states it. */
    record Damage(int amount, String type) {}

    /** A damage clause of an attack's text, and whether a hit always deals it. */
    private record Clause(Damage damage, boolean hasDice, boolean alwaysDealt) {}

    /** What the generator notes about a monster's attacks, each keyed by attack name. */
    private record AttackNotes(ObjectNode flatDamage, ObjectNode conditionalDamage, ObjectNode limitedUse, ObjectNode effects) {}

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
        return generate(overrides());
    }

    /** The mechanics file for the bundled seeds, with the given hand-authored input in place of the overrides file. */
    static String generate(JsonNode overrides) {
        StringBuilder out = new StringBuilder(64_000);
        out.append("{\n\"about\": ").append(MAPPER.writeValueAsString(
                "Generated from the seed stat blocks by MonsterMechanicsGenerator. Do not edit: change the generator or "
                        + "monster-mechanics-overrides.json and run ./gradlew :sim-content:generateMonsterMechanics."));
        out.append(",\n\"monsters\": {\n");
        List<String> lines = new ArrayList<>();
        Map<String, List<Row>> statBlocks = readStatBlocks();
        dropStrayRows(overrides.path(STRAY_ROWS), statBlocks);
        SaveOverrides saves = SaveOverrides.of(overrides.path(SAVES));
        saves.requireMonsters(statBlocks.keySet());
        requireMonsters(overrides.path(EFFECTS), statBlocks.keySet());
        SpellcastingGrammar.Ledger spells = SpellcastingGrammar.Ledger.of(overrides);
        spells.requireAllUsed(statBlocks);
        statBlocks.forEach((slug, rows) -> lines.add(
                MAPPER.writeValueAsString(slug) + ": " + MAPPER.writeValueAsString(transcribe(slug, rows, overrides, saves, spells))));
        saves.requireEverySentenceUsed();
        out.append(String.join(",\n", lines)).append("\n}\n}\n");
        return out.toString();
    }

    static JsonNode overrides() {
        try (InputStream in = MonsterMechanicsGenerator.class.getResourceAsStream(OVERRIDES)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource " + OVERRIDES);
            }
            return MAPPER.readTree(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Take out the rows that are no rows, each named by the overrides with its reason. One that the seed does not have stops the generator. */
    static void dropStrayRows(JsonNode strayRows, Map<String, List<Row>> statBlocks) {
        strayRows.properties().stream().filter(e -> !e.getKey().equals(NOTE)).forEach(monster -> monster.getValue().properties().forEach(stray -> {
            List<Row> rows = statBlocks.getOrDefault(monster.getKey(), new ArrayList<>());
            boolean dropped = rows.removeIf(row -> row.name().equals(stray.getKey()));
            if (!dropped || stray.getValue().asString("").isBlank()) {
                throw new IllegalStateException(OVERRIDES + " drops a row that " + monster.getKey() + " does not have, or gives no reason: " + stray.getKey());
            }
        }));
    }

    /**
     * Every active monster's rows, by slug in slug order. A monster's rows come in the seed's sort order, which numbers
     * the rows of each section from one: the sections are interleaved.
     */
    static Map<String, List<Row>> readStatBlocks() {
        Map<String, List<Row>> out = new LinkedHashMap<>();
        String sql = """
                SELECT m.monsterSlug, a.monsterActionID, a.actionSection, a.actionName, a.actionUsage, a.attackKind,
                       s.abilityName AS saveAbility, a.saveDc, a.actionDescription
                FROM Monster m LEFT JOIN MonsterAction a USING (monsterID)
                     LEFT JOIN Ability s ON s.abilityID = a.saveAbilityID
                WHERE m.active = 1 ORDER BY m.monsterSlug, a.sortOrder, a.monsterActionID""";
        try (Connection conn = SeedDatabase.open(); Statement st = conn.createStatement()) {
            Map<Integer, List<Damage>> damage = readDamageRows(st);
            Map<Integer, List<SpellcastingGrammar.Listed>> spells = readSpells(st);
            try (ResultSet rs = st.executeQuery(sql)) {
                while (rs.next()) {
                    List<Row> rows = out.computeIfAbsent(rs.getString("monsterSlug"), slug -> new ArrayList<>());
                    if (rs.getString("actionName") != null) {
                        rows.add(new Row(
                                rs.getString("actionSection"), rs.getString("actionName"), rs.getString("actionUsage"),
                                rs.getString("attackKind"), seedSave(rs),
                                rs.getString("actionDescription").replace('\u2019', '\''),
                                damage.getOrDefault(rs.getInt("monsterActionID"), List.of()),
                                spells.getOrDefault(rs.getInt("monsterActionID"), List.of())));
                    }
                }
            }
        } catch (SQLException e) {
            throw new IllegalStateException("failed to read the seed stat blocks", e);
        }
        return out;
    }

    /** The saving throw in the seed's columns; null unless the row has both an ability and a DC. */
    private static SaveActionGrammar.Header seedSave(ResultSet rs) throws SQLException {
        String ability = rs.getString("saveAbility");
        int dc = rs.getInt("saveDc");
        return ability == null || rs.wasNull() ? null : new SaveActionGrammar.Header(ability, dc);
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

    /** The seed's lists of spells by action, the spells at will first and then by name. */
    private static Map<Integer, List<SpellcastingGrammar.Listed>> readSpells(Statement st) throws SQLException {
        Map<Integer, List<SpellcastingGrammar.Listed>> out = new LinkedHashMap<>();
        String sql = """
                SELECT m.monsterActionID, m.spellFrequency, s.spellName, s.spellLevel, s.spellDescription
                FROM MonsterSpell m JOIN Spell s USING (spellID)
                ORDER BY m.monsterActionID, m.spellFrequency DESC, s.spellName""";
        try (ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                out.computeIfAbsent(rs.getInt("monsterActionID"), id -> new ArrayList<>()).add(new SpellcastingGrammar.Listed(
                        rs.getString("spellName"), rs.getInt("spellLevel"), rs.getString("spellFrequency"),
                        rs.getString("spellDescription").contains("spell attack")));
            }
        }
        return out;
    }

    // ---- one stat block ------------------------------------------------------------------------

    private static ObjectNode transcribe(
            String slug, List<Row> rows, JsonNode overrides, SaveOverrides saves, SpellcastingGrammar.Ledger spells) {
        ObjectNode out = JSON.objectNode();
        ObjectNode multiattack = multiattack(slug, rows, overrides).orElse(null);
        ObjectNode legendary = legendary(slug, rows, overrides).orElse(null);
        Optional<ObjectNode> spellcasting = SpellcastingGrammar.action(slug, rows, multiattack, legendary, spells);
        if (multiattack != null) {
            out.set("multiattack", multiattack);
        }
        if (legendary != null) {
            out.set("legendary", legendary);
        }
        spellcasting.ifPresent(s -> out.set(MonsterMechanicsFile.SPELLCASTING, s));

        AttackNotes notes = attacks(slug, rows, overrides);
        setIfPresent(out, "flatDamage", notes.flatDamage());
        setIfPresent(out, "conditionalDamage", notes.conditionalDamage());
        setIfPresent(out, "limitedUse", notes.limitedUse());
        setIfPresent(out, EFFECTS, notes.effects());
        rows.stream().filter(Row::isRegeneration).forEach(row -> out.set(REGENERATION, regeneration(slug, row)));

        LISTED_SECTIONS.forEach((section, property) -> {
            ObjectNode listed = JSON.objectNode();
            for (Row row : rows) {
                boolean listedHere = row.section().equals(section) && !row.isAttack() && !row.name().equals(MULTIATTACK);
                if (listedHere) {
                    listed.set(row.name(), TraitGrammar.read(slug, row).orElseGet(() -> JSON.stringNode(
                            row.isRegeneration() ? REGENERATION : kindOf(slug, property, row, overrides, spells))));
                }
            }
            setIfPresent(out, property, listed);
        });
        setIfPresent(out, SAVES, saveActions(slug, rows, saves));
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
            copy.remove(NOTE);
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

    static Optional<ObjectNode> legendary(String slug, List<Row> rows, JsonNode overrides) {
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
                    option.put(MonsterMechanicsFile.MOVE, m.group(2) == null ? "half-speed" : "half-speed-unprovoking");
                } else if (m.group(3) != null) {
                    option.put("teleportFt", Integer.parseInt(m.group(3)));
                }
            }
            Matcher use = LEGENDARY_USE.matcher(row.text());
            if (use.matches() && rows.stream().anyMatch(r -> r.section().equals(SECTION_ACTION) && r.name().equals(use.group(1)))) {
                option.put(MultiattackGrammar.USE, use.group(1));
                if (use.group(2) != null) {
                    option.put(SaveActionsReader.ONCE_PER_ROUND, true);
                }
            }
            SpellcastingGrammar.option(slug, row, rows, option);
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

    /** What there is to note about the attacks of a stat block, with what the overrides say by hand of their hits. */
    private static AttackNotes attacks(String slug, List<Row> rows, JsonNode overrides) {
        AttackNotes notes = new AttackNotes(JSON.objectNode(), JSON.objectNode(), JSON.objectNode(), JSON.objectNode());
        JsonNode byHand = overrides.path(EFFECTS).path(slug);
        for (Row row : rows) {
            if (row.isAttack()) {
                attack(slug, row, notes, byHand);
            }
        }
        requireAttacks(slug, byHand, rows);
        return notes;
    }

    /** The {@code effects} of a stat block's attacks. */
    static ObjectNode effects(String slug, List<Row> rows, JsonNode overrides) {
        return attacks(slug, rows, overrides).effects();
    }

    private static void attack(String slug, Row row, AttackNotes notes, JsonNode byHand) {
        String where = slug + " / " + row.name();
        if (!row.section().equals(SECTION_ACTION)) {
            throw new IllegalStateException("attack outside the action section: " + where);
        }
        if (row.usage() != null) {
            notes.limitedUse().put(row.name(), row.usage().replace('\u2013', '-'));
        }
        damage(slug, row, notes);
        ObjectNode beyond = beyondDamage(slug, row.text()).orElseThrow(() -> new IllegalStateException(
                "attack text of " + where + " is not in the shape the generator knows: " + row.text()));
        if (byHand.has(row.name())) {
            if (!(byHand.get(row.name()) instanceof ObjectNode authored)) {
                throw new IllegalStateException(OVERRIDES + ": what a hit does is an object with onHit and unread, not so for " + where);
            }
            beyond = authored.deepCopy();
            beyond.remove(NOTE);
        }
        if (!beyond.isEmpty()) {
            notes.effects().set(row.name(), beyond);
            EffectsReader.onHit(slug, notes.effects());
        }
    }

    /** Stop when the overrides say what a hit does for a monster the seeds do not have. */
    private static void requireMonsters(JsonNode effectsByHand, Set<String> slugs) {
        for (String slug : effectsByHand.propertyNames()) {
            if (!slug.equals(NOTE) && !slugs.contains(slug)) {
                throw new IllegalStateException(OVERRIDES + " says under " + EFFECTS + " what a monster does that the seeds do not have: " + slug);
            }
        }
    }

    /** Stop when the overrides say what a hit does with an attack the stat block does not have. */
    private static void requireAttacks(String slug, JsonNode byHand, List<Row> rows) {
        for (String name : byHand.propertyNames()) {
            if (rows.stream().noneMatch(r -> r.isAttack() && r.name().equals(name))) {
                throw new IllegalStateException(OVERRIDES + " names an attack that " + slug + " does not have: " + name);
            }
        }
    }

    /**
     * Line the damage clauses of an attack's text up with the damage rows the seed holds for it, and note where they
     * part: a plain-number clause the seed has no row for (the hit always deals it, so it is recorded as flat damage),
     * and a row for damage that is only dealt under a condition (recorded by its position, with the condition when the
     * engine plays it; without one the compiler leaves the row out). Anything else that does not line up stops the generator.
     */
    private static void damage(String slug, Row row, AttackNotes notes) {
        String where = slug + " / " + row.name();
        ArrayNode conditional = JSON.arrayNode();
        Optional<WhenGrammar.Sometimes> sometimes = ATTACK_TEXT.matcher(row.text()).results().findFirst()
                .flatMap(attack -> WhenGrammar.damage(slug, attack.group(3).strip()));
        int next = 0;
        for (Clause clause : clauses(row.text())) {
            boolean hasRow = next < row.damage().size() && row.damage().get(next).equals(clause.damage());
            if (hasRow) {
                if (!clause.alwaysDealt()) {
                    ObjectNode entry = conditional.addObject().put("row", next);
                    sometimes.filter(damage -> damage.damage().equals(clause.damage())).ifPresent(damage -> when(entry, damage));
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

    private static void when(ObjectNode entry, WhenGrammar.Sometimes damage) {
        entry.set("when", damage.when());
        if (damage.instead()) {
            entry.put("instead", true);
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
     * What an attack does beyond rolling to hit and dealing its damage, as the mechanics file has it: the effects read
     * from the text after the damage, and labels for a condition on the roll and for what was not read. An empty object
     * is an attack that only deals damage; an empty result is a text that is not in the shape of an attack.
     */
    static Optional<ObjectNode> beyondDamage(String slug, String attackText) {
        Matcher m = ATTACK_TEXT.matcher(attackText);
        if (!m.matches()) {
            return Optional.empty();
        }
        List<String> labels = new ArrayList<>();
        ObjectNode out = JSON.objectNode();
        if (m.group(1) != null) {
            WhenGrammar.advantage(slug, m.group(1)).ifPresentOrElse(
                    when -> out.put(EffectsReader.ADVANTAGE_WHEN, when), () -> labels.add("conditional-advantage"));
        }
        String beyond = m.group(3).strip();
        EffectGrammar.Reading reading = EffectGrammar.read(slug, WhenGrammar.damage(slug, beyond).map(WhenGrammar.Sometimes::rest).orElse(beyond));
        labels.addAll(EffectGrammar.labels(reading.unread(), RIDER_WORDS));
        if (!reading.effects().isEmpty()) {
            out.set(EffectsReader.ON_HIT, reading.effects());
        }
        if (!labels.isEmpty()) {
            ArrayNode unread = out.putArray(EffectsReader.UNREAD);
            labels.forEach(unread::add);
        }
        return Optional.of(out);
    }

    // ---- actions that force a saving throw -----------------------------------------------------

    /**
     * Every row that forces a saving throw without an attack roll, by name: read from its text, or copied from the
     * overrides when it was transcribed by hand. A text the grammar cannot read, a save that differs from the seed's
     * columns, two such rows of one name, and an override for a row the stat block does not have all stop the
     * generator. So does an entry the loader would refuse.
     */
    static ObjectNode saveActions(String slug, List<Row> rows, SaveOverrides overrides) {
        ObjectNode out = JSON.objectNode();
        for (Row row : rows) {
            if (!row.isSaveAction()) {
                continue;
            }
            String where = slug + " / " + row.name();
            if (out.has(row.name())) {
                throw new IllegalStateException("two save actions of one name: " + where);
            }
            String section = row.section().replace('_', '-');
            ObjectNode entry = overrides.byHand(slug, row.name())
                    .map(authored -> byHand(where, section, row, authored))
                    .orElseGet(() -> saveAction(slug, section, row, rows, overrides));
            overrides.notPlayable(slug, row.name()).ifPresent(reason -> {
                if (entry.has(SaveActionsReader.UNSUPPORTED)) {
                    throw new IllegalStateException(OVERRIDES + " need not say that " + where + " is not playable: it already is "
                            + entry.get(SaveActionsReader.UNSUPPORTED));
                }
                entry.put(SaveActionsReader.UNSUPPORTED, reason);
            });
            SaveActionsReader.saveAction(slug, row.name(), entry);
            out.set(row.name(), entry);
        }
        for (String name : overrides.rowsNamed(slug)) {
            if (!out.has(name)) {
                throw new IllegalStateException(OVERRIDES + " names a save action that " + slug + " does not have: " + name);
            }
        }
        return out;
    }

    /**
     * A save action transcribed by hand: the entry as authored, under the row's own section. What it says of the
     * damage must fit the seed's damage rows: it may only set aside rows the seed has, and it deals no damage exactly
     * when none is left. What it leaves unread are labels the generator itself uses, and it cannot make a trait or a reaction an
     * action to play, which the generator would not either.
     */
    private static ObjectNode byHand(String where, String section, Row row, ObjectNode authored) {
        ObjectNode entry = JSON.objectNode().put(SaveActionsReader.SECTION, section);
        entry.setAll(authored);
        List<Integer> setAside = new ArrayList<>();
        entry.path(SaveActionsReader.CONDITIONAL_DAMAGE).forEach(position -> setAside.add(position.asInt(-1)));
        boolean beyondTheSeed = setAside.stream().anyMatch(position -> position >= row.damage().size());
        boolean saysNoDamage = "no-damage".equals(entry.path(SaveActionsReader.UNSUPPORTED).asString(null))
                || entry.path(SaveActionsReader.UNSUPPORTED).isMissingNode() && row.damage().isEmpty() && entry.has(SaveActionsReader.ON_FAIL);
        if (beyondTheSeed || saysNoDamage != (setAside.size() >= row.damage().size())) {
            throw new IllegalStateException(OVERRIDES + " transcribes " + where + " with damage that does not fit the seed's "
                    + row.damage().size() + " damage rows");
        }
        for (JsonNode label : entry.path(EffectsReader.UNREAD)) {
            if (!SaveActionGrammar.unreadLabels().contains(label.asString(""))) {
                throw new IllegalStateException(OVERRIDES + " transcribes " + where + " with something unread that is no label: " + label);
            }
        }
        boolean setOff = section.equals("trait") || section.equals("reaction");
        if (setOff && !entry.has(SaveActionsReader.UNSUPPORTED)) {
            throw new IllegalStateException(OVERRIDES + " transcribes " + where + ", a " + section + ", as an action to play");
        }
        return entry;
    }

    /** A save action read from its text, once the save the text states is seen to be the one in the seed's columns. */
    private static ObjectNode saveAction(String slug, String section, Row row, List<Row> rows, SaveOverrides overrides) {
        String where = slug + " / " + row.name();
        if (row.save() != null && !row.save().equals(SaveActionGrammar.header(where, row.text()))) {
            throw new IllegalStateException("the saving throw in the text of " + where + " is not the seed's: " + row.save());
        }
        return SaveActionGrammar.read(slug, row.name(), section, row.text(), row.damage(), holdReachFt(slug, rows), overrides::sceneSetting);
    }

    /** The farthest reach of the attacks with which the monster takes hold of a creature; 0 when none of them does. */
    static int holdReachFt(String slug, List<Row> rows) {
        int farthest = 0;
        for (Row row : rows) {
            Matcher reach = REACH.matcher(row.text());
            if (row.isAttack() && reach.find() && takesHold(slug, row.text())) {
                farthest = Math.max(farthest, Integer.parseInt(reach.group(1)));
            }
        }
        return farthest;
    }

    private static boolean takesHold(String slug, String attackText) {
        JsonNode effects = beyondDamage(slug, attackText).map(beyond -> beyond.path(EffectsReader.ON_HIT)).orElse(JSON.arrayNode());
        return effects.valueStream().anyMatch(effect -> effect.has(EffectsReader.ESCAPE_DC));
    }

    // ---- every other row -----------------------------------------------------------------------

    /** The kind of a row that is not an attack: non-combat when the overrides say so, else what its text shows. */
    private static String kindOf(String slug, String property, Row row, JsonNode overrides, SpellcastingGrammar.Ledger spells) {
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
        if (spells.setsAsideAllOf(slug, row)) {
            return NON_COMBAT;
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
