package org.omnomnom.dnd.sim.domain.content.build;

import com.fasterxml.jackson.annotation.JsonAutoDetect;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.PropertyAccessor;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.feature.WildShapeFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the golden file {@code golden/sheets.json} records: the sheet of each reference hero at every level, everything
 * that compiling gives it. The golden test and the recorder both build the document here.
 *
 * <p>What a block names in words is what one looks up on a sheet. Whatever else a compiled object holds is read from
 * its fields and written after it in braces, so that a field added to one of them shows here without this class
 * knowing of it. A value of null, false or nothing is left out, and so is what a lambda has captured: the names of
 * those fields are the compiler's own. The spells are written out once, under {@value #SPELLS}, and a sheet names
 * them; two of one id that are not the same spell have two names there.
 */
public final class SheetGoldens {

    public static final String FILE = "sheets.json";

    static final String SPELLS = "spells";

    static final int MAX_LEVEL = 20;

    private static final String FEATURES = "features";

    /** How the JVM names the field in which a lambda keeps what it captured. */
    private static final String CAPTURED = "arg$";

    private static final List<String> NOTHING = List.of("{}", "[]");

    /** The Beast is a stat block of its own and is written as one. */
    @JsonIgnoreProperties("beast")
    private interface WithoutTheBeast {}

    private static final JsonMapper FIELDS = JsonMapper.builder()
            .changeDefaultVisibility(checker -> checker
                    .withVisibility(PropertyAccessor.ALL, JsonAutoDetect.Visibility.NONE)
                    .withVisibility(PropertyAccessor.FIELD, JsonAutoDetect.Visibility.ANY))
            .addMixIn(WildShapeFeature.class, WithoutTheBeast.class)
            .build();

    private SheetGoldens() {}

    /** The document of {@value #FILE}: by reference hero, then by level, the lines of the sheet. */
    public static ObjectNode document(ContentSource source) {
        ObjectNode doc = TestJson.MAPPER.createObjectNode();
        MonsterCatalog monsters = MonsterCatalog.load(source);
        Map<String, String> spells = new TreeMap<>();
        ReferenceBuilds.ALL.forEach(build -> doc.putObject(build.name()));
        for (int level = 1; level <= MAX_LEVEL; level++) {
            MartialCatalog catalog = MartialCatalog.load(source, monsters, level);
            for (ReferenceBuilds.Build build : ReferenceBuilds.ALL) {
                ArrayNode block = ((ObjectNode) doc.get(build.name())).putArray(Integer.toString(level));
                sheet(Genomes.build(build.genome(), catalog, "hero"), spells).forEach(block::add);
            }
        }
        spells.forEach(doc.putObject(SPELLS)::put);
        return doc;
    }

    private static List<String> sheet(Combatant hero, Map<String, String> spells) {
        CombatantSpec spec = hero.spec();
        List<String> lines = new ArrayList<>();
        lines.add("HP " + hero.maxHp() + ", AC " + hero.ac() + ", speed " + hero.speedFt() + ", proficiency +" + hero.proficiencyBonus()
                + ", extra attacks " + hero.extraAttacks());
        lines.add(scores(hero));
        spec.attacks().forEach(attack -> lines.add(attack(attack)));
        if (!spec.resources().isEmpty()) {
            lines.add("pools: " + spec.resources().stream().map(SheetGoldens::pool).collect(Collectors.joining(", ")));
        }
        if (!hero.features().isEmpty()) {
            lines.add(FEATURES + ": " + hero.features().stream().map(SheetGoldens::feature).collect(Collectors.joining(", ")));
        }
        if (spec.spellcasting() != null) {
            spellcasting(hero, spec.spellcasting(), spells, lines);
        }
        lines.add("also " + rest(spec, "id", "name", "side", "position", "abilities", "ac", "maxHp", "speedFt", "extraAttacks",
                "attacks", FEATURES, "resources", "spellcasting"));
        hero.features().stream().filter(WildShapeFeature.class::isInstance).findFirst()
                .flatMap(wildShape -> wildShape.formToTake(hero))
                .ifPresent(beast -> beast(beast, lines));
        return lines;
    }

    /** The scores and, beside them, the bonuses to the six saving throws. */
    private static String scores(Combatant hero) {
        StringBuilder scores = new StringBuilder("scores");
        StringBuilder saves = new StringBuilder("saves");
        for (Ability ability : Ability.values()) {
            scores.append(' ').append(ability.code()).append(' ').append(hero.abilities().get(ability));
            saves.append(' ').append(signed(hero.saveBonus(ability)));
        }
        return scores + "; " + saves;
    }

    private static String attack(AttackProfile attack) {
        return attack.name() + " " + signed(attack.attackBonus()) + ", " + dice(attack.damage()) + " " + attack.damageType().code()
                + " " + rest(attack, "name", "attackBonus", "damage", "damageType");
    }

    private static String pool(ResourceSpec pool) {
        return pool.id() + " " + pool.max() + recharge(", Short Rest ", pool.rechargeShort(), Recharge.NONE)
                + recharge(", Long Rest ", pool.rechargeLong(), Recharge.FULL)
                + afterSpace(rest(pool, "id", "max", "rechargeShort", "rechargeLong"));
    }

    /** What a rest gives back, where it is not what a pool gives back that says nothing. */
    private static String recharge(String rest, Recharge recharge, Recharge usual) {
        if (recharge.equals(usual)) {
            return "";
        }
        String back = recharge.all() ? "all" : "+" + recharge.amount();
        return rest + (recharge.equals(Recharge.NONE) ? "nothing" : back);
    }

    private static String feature(Feature feature) {
        return feature.id() + afterSpace(rest(feature, "id"));
    }

    /** Fields in braces to follow a name; nothing where there are none. */
    private static String afterSpace(String fields) {
        return "{}".equals(fields) ? "" : " " + fields;
    }

    private static void spellcasting(Combatant hero, SpellcastingSpec spellcasting, Map<String, String> spells, List<String> lines) {
        String slots = spellcasting.slots().stream()
                .map(slot -> slot.count() + " of level " + slot.level())
                .collect(Collectors.joining(", "));
        lines.add("casts with " + spellcasting.ability().code() + ", save DC " + hero.spellSaveDc() + ", attack "
                + signed(hero.spellAttackBonus()) + "; slots: " + slots
                + (spellcasting.shortRestSlots() ? " (back on a Short Rest)" : "")
                + afterSpace(rest(spellcasting, "ability", "slots", "cantrips", "spells", "shortRestSlots")));
        lines.add("cantrips: " + names(spellcasting.cantrips(), spells));
        lines.add("spells: " + names(spellcasting.spells(), spells));
    }

    private static void beast(CombatantSpec beast, List<String> lines) {
        lines.add("Beast form " + beast.name() + ": HP " + beast.maxHp() + ", AC " + beast.ac() + ", speed " + beast.speedFt()
                + ", extra attacks " + beast.extraAttacks() + ", " + rest(beast.abilities()));
        beast.attacks().forEach(attack -> lines.add("Beast form " + attack(attack)));
        List<String> traits = beast.features().stream().map(FeatureFactory::create).map(SheetGoldens::feature).toList();
        lines.add("Beast form " + FEATURES + " " + traits + " also " + rest(beast, "id", "name", "position", "abilities", "ac", "maxHp",
                "speedFt", "extraAttacks", "attacks", FEATURES));
    }

    private static String names(List<Spell> held, Map<String, String> spells) {
        return held.stream().map(spell -> name(spell, spells)).collect(Collectors.joining(", "));
    }

    /** The id of the spell, with a number where another spell of that id came first; its fields are noted under that. */
    private static String name(Spell spell, Map<String, String> spells) {
        String fields = rest(spell, "id");
        String name = spell.id();
        for (int variant = 2; !fields.equals(spells.computeIfAbsent(name, key -> fields)); variant++) {
            name = spell.id() + " " + variant;
        }
        return name;
    }

    private static String signed(int bonus) {
        return String.format(Locale.ROOT, "%+d", bonus);
    }

    private static String dice(Dice dice) {
        return dice.count() + "d" + dice.sides() + (dice.bonus() == 0 ? "" : signed(dice.bonus()));
    }

    /** The fields of {@code value} that are not named above, in braces. */
    private static String rest(Object value, String... named) {
        ObjectNode fields = FIELDS.valueToTree(value);
        for (String name : named) {
            fields.remove(name);
        }
        return text(fields);
    }

    /**
     * A value on one line. Sets and maps have no order of their own, so members are sorted, and so are the elements of
     * a set of names; the elements of a list of anything else keep their order.
     */
    private static String text(JsonNode node) {
        if (node.isObject()) {
            return node.properties().stream()
                    .filter(member -> !member.getKey().startsWith(CAPTURED) && says(member.getValue()))
                    .map(member -> member.getKey() + "=" + text(member.getValue()))
                    .sorted()
                    .collect(Collectors.joining(", ", "{", "}"));
        }
        if (node.isArray()) {
            Stream<String> elements = node.valueStream().map(SheetGoldens::text);
            boolean names = node.valueStream().allMatch(JsonNode::isString);
            return (names ? elements.sorted() : elements).collect(Collectors.joining(", ", "[", "]"));
        }
        return node.asString();
    }

    private static boolean says(JsonNode value) {
        if (value.isNull() || value.isBoolean() && !value.asBoolean()) {
            return false;
        }
        return !value.isContainer() || !NOTHING.contains(text(value));
    }
}
