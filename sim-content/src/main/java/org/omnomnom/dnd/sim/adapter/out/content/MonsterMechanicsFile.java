package org.omnomnom.dnd.sim.adapter.out.content;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.omnomnom.dnd.sim.domain.combat.HitWhen;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads {@code mechanics/monster-mechanics.json}: what the prose of each seed stat block says about how the monster
 * fights, transcribed ahead of time by the generator in this module's tests and committed. The seed tables hold each
 * action as one row; this file adds the sentences (Multiattack, legendary actions), says how each attack's damage rows
 * relate to its text and what a hit does beyond damage ({@link EffectsReader}), says where each action that forces a
 * saving throw lands and what a failure and a success do ({@link SaveActionsReader}), what a monster casts, and gives a kind to every other
 * row, among them the traits and reactions the engine plays ({@link TraitsReader}).
 */
final class MonsterMechanicsFile {

    static final String RESOURCE = "/mechanics/monster-mechanics.json";

    /** What the file says of spells, in the words the generator writes too. */
    static final String SPELLCASTING = "spellcasting";
    static final String DC = "dc";
    static final String ATTACK_BONUS = "attackBonus";
    static final String SPELLS = "spells";
    static final String PER_DAY = "perDay";
    static final String SET_ASIDE = "setAside";
    static final String ON_ITSELF = "onItself";
    static final String MOVE = "move";
    static final String HALF_FLY_SPEED = "half-fly-speed";

    private static final String ATTACKS = "attacks";
    private static final String ABILITIES = "abilities";
    private static final String COUNT = "count";
    private static final String USE = "use";
    private static final String SPELL = "spell";
    private static final String LEVEL = "level";
    private static final String HALF_SPEED = "half-speed";

    /** The stat-block sections whose rows the file lists with a kind: the JSON property, and the section it means. */
    private static final Map<String, String> LISTED_SECTIONS = Map.of(
            "traits", "trait", "actions", "action", "bonusActions", "bonus-action", "reactions", "reaction");

    private MonsterMechanicsFile() {}

    /** The mechanics of every monster in the bundled file, by slug. */
    static Map<String, MonsterMechanics> load() {
        try (InputStream in = MonsterMechanicsFile.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException(
                        "missing classpath resource " + RESOURCE + " (run ./gradlew :sim-content:generateMonsterMechanics)");
            }
            return read(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** The mechanics in a file of this format. A property written twice is an error, not the second one winning. */
    static Map<String, MonsterMechanics> read(InputStream in) {
        return parse(JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build().readTree(in));
    }

    static Map<String, MonsterMechanics> parse(JsonNode file) {
        Map<String, MonsterMechanics> out = new LinkedHashMap<>();
        file.path("monsters").properties().forEach(e -> out.put(e.getKey(), mechanics(e.getKey(), e.getValue())));
        return out;
    }

    private static MonsterMechanics mechanics(String slug, JsonNode m) {
        JsonNode multiattack = m.path("multiattack");
        JsonNode legendary = m.path("legendary");
        Map<String, MonsterMechanics.FlatDamage> flat = new LinkedHashMap<>();
        m.path("flatDamage").properties().forEach(e -> flat.put(e.getKey(), new MonsterMechanics.FlatDamage(
                e.getValue().path("amount").asInt(), DamageType.fromCode(e.getValue().path("type").asString()))));
        Map<String, List<MonsterMechanics.ConditionalDamage>> conditional = new LinkedHashMap<>();
        m.path("conditionalDamage").properties().forEach(e -> conditional.put(
                e.getKey(), list(e.getValue(), row -> conditional("attack " + slug + " / " + e.getKey(), row))));
        Map<String, String> limited = new LinkedHashMap<>();
        m.path("limitedUse").properties().forEach(e -> limited.put(e.getKey(), e.getValue().asString()));
        return new MonsterMechanics(
                list(multiattack.path("routines"), MonsterMechanicsFile::routine),
                list(multiattack.path("replacements"), MonsterMechanicsFile::replacement),
                legendary.path("uses").asInt(0),
                list(legendary.path("options"), MonsterMechanicsFile::legendaryOption),
                flat, conditional, limited, EffectsReader.onHit(slug, m.path("effects")), regeneration(m.path("regeneration")), rows(slug, m),
                SaveActionsReader.read(slug, m.path("saves")), spellcasting(m.path(SPELLCASTING)));
    }

    /** Damage a hit deals only at certain times: the seed's damage row, and, for a condition the engine plays, when. */
    private static MonsterMechanics.ConditionalDamage conditional(String where, JsonNode damage) {
        HitWhen when = damage.has("when") ? EffectsReader.when(where, damage.get("when")) : null;
        return new MonsterMechanics.ConditionalDamage(damage.get("row").asInt(), when, damage.path("instead").asBoolean(false));
    }

    private static MonsterMechanics.Regeneration regeneration(JsonNode r) {
        if (!r.isObject()) {
            return null;
        }
        return new MonsterMechanics.Regeneration(
                r.path("amount").asInt(), list(r.path("stoppedBy"), t -> DamageType.fromCode(t.asString())));
    }

    private static MonsterMechanics.Routine routine(JsonNode r) {
        List<MonsterMechanics.Step> steps = list(r.path("steps"), s -> new MonsterMechanics.Step(
                s.path(COUNT).asInt(1), strings(s.path(ATTACKS)), abilities(s.path(ABILITIES)), spells(s.path(ABILITIES))));
        return new MonsterMechanics.Routine(steps, r.path("condition").asString(null));
    }

    private static MonsterMechanics.Replacement replacement(JsonNode r) {
        return new MonsterMechanics.Replacement(
                r.path(COUNT).asInt(1), r.path("target").asString(null), strings(r.path(ATTACKS)), abilities(r.path(ABILITIES)),
                spells(r.path(ABILITIES)));
    }

    private static MonsterMechanics.LegendaryOption legendaryOption(JsonNode o) {
        String move = o.path(MOVE).asString("");
        int teleportFt = o.path("teleportFt").asInt(0);
        // A teleport, and a move the stat block says does not provoke, draw no opportunity attacks.
        boolean provokes = move.equals(HALF_SPEED);
        return new MonsterMechanics.LegendaryOption(
                o.path("name").asString(), strings(o.path(ATTACKS)), move.startsWith(HALF_SPEED), teleportFt, provokes,
                o.path(USE).asString(null), o.path(SaveActionsReader.ONCE_PER_ROUND).asBoolean(false), spellOption(o));
    }

    private static MonsterMechanics.SpellOption spellOption(JsonNode o) {
        if (!o.has(SPELL)) {
            return null;
        }
        return new MonsterMechanics.SpellOption(
                spell(o), o.path(ON_ITSELF).asBoolean(false), number(o, DC), o.path(MOVE).asString("").equals(HALF_FLY_SPEED));
    }

    private static MonsterMechanics.Spellcasting spellcasting(JsonNode s) {
        if (!s.isObject()) {
            return null;
        }
        List<MonsterMechanics.ListedSpell> spells = new ArrayList<>();
        s.path(SPELLS).properties().forEach(e -> spells.add(new MonsterMechanics.ListedSpell(
                new MonsterMechanics.Spell(e.getKey(), e.getValue().path(LEVEL).asInt()), number(e.getValue(), PER_DAY))));
        return new MonsterMechanics.Spellcasting(number(s, DC), number(s, ATTACK_BONUS), spells, strings(s.path(SET_ASIDE)));
    }

    /** The actions of the stat block that a part of a Multiattack names. */
    private static List<String> abilities(JsonNode abilities) {
        return abilities.valueStream().filter(a -> a.has(USE)).map(a -> a.get(USE).asString()).toList();
    }

    /** The spells that a part of a Multiattack names. */
    private static List<MonsterMechanics.Spell> spells(JsonNode abilities) {
        return abilities.valueStream().filter(a -> a.has(SPELL)).map(MonsterMechanicsFile::spell).toList();
    }

    private static MonsterMechanics.Spell spell(JsonNode cast) {
        return new MonsterMechanics.Spell(cast.get(SPELL).asString(), cast.path(LEVEL).asInt());
    }

    private static Integer number(JsonNode parent, String property) {
        return parent.has(property) ? parent.get(property).asInt() : null;
    }

    private static List<MonsterMechanics.Row> rows(String slug, JsonNode m) {
        List<MonsterMechanics.Row> out = new ArrayList<>();
        for (String property : List.of("traits", "actions", "bonusActions", "reactions")) {
            m.path(property).properties().forEach(e -> out.add(
                    TraitsReader.row(slug, LISTED_SECTIONS.get(property), e.getKey(), e.getValue())));
        }
        return out;
    }

    private static List<String> strings(JsonNode array) {
        return list(array, JsonNode::asString);
    }

    private static <T> List<T> list(JsonNode array, java.util.function.Function<JsonNode, T> mapper) {
        List<T> out = new ArrayList<>();
        array.forEach(n -> out.add(mapper.apply(n)));
        return out;
    }
}
