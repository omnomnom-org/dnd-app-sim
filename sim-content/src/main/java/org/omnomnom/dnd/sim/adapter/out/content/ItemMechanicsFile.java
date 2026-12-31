package org.omnomnom.dnd.sim.adapter.out.content;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.content.item.ItemGap;
import org.omnomnom.dnd.sim.domain.content.item.ItemKind;
import org.omnomnom.dnd.sim.domain.content.item.ItemPlace;
import org.omnomnom.dnd.sim.domain.content.item.MagicItem;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Coded;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads {@code mechanics/item-mechanics.json}: every magic item of the SRD, with what of it the simulator plays. The
 * file is written whole and committed. A key this reader does not know, or a key written twice, is an error.
 */
final class ItemMechanicsFile {

    static final String RESOURCE = "/mechanics/item-mechanics.json";

    private static final String SLUG = "slug";
    private static final String NAME = "name";
    private static final String PAGE = "page";
    private static final String TYPE = "type";
    private static final String RARITY = "rarity";
    private static final String ATTUNEMENT = "attunement";
    private static final String BY = "by";
    private static final String PLACE = "place";
    private static final String GRADE = "grade";
    private static final String WHY = "why";
    private static final String EFFECTS = "effects";
    private static final String KINDS = "kinds";
    private static final String LABEL = "label";
    private static final String KIND = "kind";
    private static final String BONUS = "bonus";
    private static final String WHEN = "when";
    private static final String ABILITY = "ability";
    private static final String VALUE = "value";
    private static final String MOST = "most";
    private static final String ARMORS = "armors";
    private static final String TRAINS = "trains";
    private static final String UNARMORED = "unarmored";

    private static final Set<String> ITEM_KEYS =
            Set.of(SLUG, NAME, PAGE, TYPE, RARITY, ATTUNEMENT, BY, PLACE, GRADE, WHY, EFFECTS, KINDS);
    private static final Set<String> KIND_KEYS = Set.of(SLUG, LABEL, RARITY, EFFECTS);

    /** The keys each kind of effect has beside {@code kind}. */
    private static final Map<String, Set<String>> EFFECT_KEYS = Map.ofEntries(
            Map.entry("weapon", Set.of(BONUS)),
            Map.entry("armor-class", Set.of(BONUS, WHEN)),
            Map.entry("shield", Set.of(BONUS)),
            Map.entry("saves", Set.of(BONUS)),
            Map.entry("checks", Set.of(BONUS)),
            Map.entry("spell-attack", Set.of(BONUS)),
            Map.entry("bow-damage", Set.of(BONUS)),
            Map.entry("raise-score", Set.of(ABILITY, VALUE, MOST)),
            Map.entry("set-score", Set.of(ABILITY, VALUE)),
            Map.entry("is-armor", Set.of(ARMORS, TRAINS)),
            Map.entry("no-strength-needed", Set.of()));

    private ItemMechanicsFile() {}

    /** The items of the bundled file, in its order. */
    static List<MagicItem> load() {
        try (InputStream in = ItemMechanicsFile.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                throw new IllegalStateException("missing classpath resource " + RESOURCE);
            }
            return read(in);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    static List<MagicItem> read(InputStream in) {
        return parse(JsonMapper.builder().enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION).build().readTree(in));
    }

    static List<MagicItem> parse(JsonNode file) {
        if (!file.isArray() || file.isEmpty()) {
            throw unreadable("the file", "is no list of items");
        }
        List<MagicItem> items = new ArrayList<>();
        Set<String> slugs = new HashSet<>();
        file.values().forEach(node -> items.add(item(node, slugs)));
        return List.copyOf(items);
    }

    private static MagicItem item(JsonNode node, Set<String> slugs) {
        String slug = text(node, SLUG, "an item");
        onlyKeys(node, ITEM_KEYS, slug);
        SpellGrade grade = coded(SpellGrade.values(), text(node, GRADE, slug), slug);
        ItemGap why = node.has(WHY) ? coded(ItemGap.values(), text(node, WHY, slug), slug) : null;
        if (grade == SpellGrade.PARTIAL || grade == SpellGrade.FULL != (why == null)) {
            throw unreadable(slug, "has a grade and a reason that do not go together");
        }
        List<ItemKind> kinds = new ArrayList<>();
        node.path(KINDS).values().forEach(kind -> kinds.add(kind(kind, slug, slugs)));
        List<ItemEffect> effects = effects(node, slug);
        boolean played = !effects.isEmpty() || !kinds.isEmpty();
        if (played != (grade == SpellGrade.FULL) || !effects.isEmpty() && !kinds.isEmpty()) {
            throw unreadable(slug, "has effects where it is not played, or none where it is");
        }
        claim(slugs, slug);
        MagicItem.Printed printed = new MagicItem.Printed(number(node, PAGE, slug), text(node, TYPE, slug), text(node, RARITY, slug));
        ItemPlace place = node.path(PLACE).isString() ? coded(ItemPlace.values(), text(node, PLACE, slug), slug) : null;
        List<String> by = new ArrayList<>();
        node.path(BY).values().forEach(one -> by.add(one.stringValue()));
        MagicItem.Limits limits = new MagicItem.Limits(flag(node, ATTUNEMENT, slug), by, place);
        return new MagicItem(slug, text(node, NAME, slug), printed, limits, new MagicItem.Play(grade, why, kinds, effects));
    }

    private static ItemKind kind(JsonNode node, String item, Set<String> slugs) {
        String slug = text(node, SLUG, item);
        onlyKeys(node, KIND_KEYS, slug);
        claim(slugs, slug);
        List<ItemEffect> effects = effects(node, slug);
        if (effects.isEmpty()) {
            throw unreadable(slug, "does nothing");
        }
        return new ItemKind(slug, text(node, LABEL, slug), text(node, RARITY, slug), effects);
    }

    private static List<ItemEffect> effects(JsonNode node, String slug) {
        List<ItemEffect> effects = new ArrayList<>();
        node.path(EFFECTS).values().forEach(effect -> effects.add(effect(effect, slug)));
        return effects;
    }

    private static ItemEffect effect(JsonNode node, String slug) {
        String kind = text(node, KIND, slug);
        Set<String> keys = EFFECT_KEYS.get(kind);
        if (keys == null) {
            throw unreadable(slug, "has an effect of no known kind: " + kind);
        }
        node.propertyNames().stream()
                .filter(key -> !KIND.equals(key) && !keys.contains(key))
                .findFirst()
                .ifPresent(key -> {
                    throw unreadable(slug, "has an unknown key " + key);
                });
        return switch (kind) {
            case "weapon" -> new ItemEffect.Weapon(number(node, BONUS, slug));
            case "armor-class" -> new ItemEffect.ArmorClass(number(node, BONUS, slug), unarmoredOnly(node, slug));
            case "shield" -> new ItemEffect.Shield(number(node, BONUS, slug));
            case "saves" -> new ItemEffect.Saves(number(node, BONUS, slug));
            case "checks" -> new ItemEffect.Checks(number(node, BONUS, slug));
            case "spell-attack" -> new ItemEffect.SpellAttack(number(node, BONUS, slug));
            case "bow-damage" -> new ItemEffect.BowDamage(number(node, BONUS, slug));
            case "raise-score" -> new ItemEffect.RaiseScore(ability(node, slug), number(node, VALUE, slug), number(node, MOST, slug));
            case "set-score" -> new ItemEffect.SetScore(ability(node, slug), number(node, VALUE, slug));
            case "is-armor" -> new ItemEffect.IsArmor(armors(node, slug), flag(node, TRAINS, slug));
            default -> new ItemEffect.NoStrengthNeeded();
        };
    }

    private static boolean unarmoredOnly(JsonNode node, String slug) {
        if (!node.has(WHEN)) {
            return false;
        }
        if (!UNARMORED.equals(text(node, WHEN, slug))) {
            throw unreadable(slug, "has a condition of no known kind");
        }
        return true;
    }

    private static Ability ability(JsonNode node, String slug) {
        return coded(Ability.values(), text(node, ABILITY, slug), slug);
    }

    private static List<String> armors(JsonNode node, String slug) {
        List<String> armors = new ArrayList<>();
        node.path(ARMORS).values().forEach(one -> armors.add(one.stringValue()));
        if (armors.isEmpty()) {
            throw unreadable(slug, "is armor of no kind");
        }
        return armors;
    }

    private static void claim(Set<String> slugs, String slug) {
        if (!slugs.add(slug)) {
            throw unreadable(slug, "is there twice");
        }
    }

    private static void onlyKeys(JsonNode node, Set<String> known, String slug) {
        node.propertyNames().stream().filter(key -> !known.contains(key)).findFirst().ifPresent(key -> {
            throw unreadable(slug, "has an unknown key " + key);
        });
    }

    private static String text(JsonNode node, String key, String slug) {
        JsonNode value = node.path(key);
        if (!value.isString() || value.stringValue().isBlank()) {
            throw lacking(slug, key);
        }
        return value.stringValue();
    }

    private static int number(JsonNode node, String key, String slug) {
        JsonNode value = node.path(key);
        if (!value.isInt()) {
            throw lacking(slug, key);
        }
        return value.intValue();
    }

    private static boolean flag(JsonNode node, String key, String slug) {
        JsonNode value = node.path(key);
        if (!value.isBoolean()) {
            throw lacking(slug, key);
        }
        return value.booleanValue();
    }

    private static IllegalStateException lacking(String slug, String key) {
        return unreadable(slug, "lacks " + key);
    }

    private static <T extends Coded> T coded(T[] values, String code, String slug) {
        return Arrays.stream(values)
                .filter(value -> value.code().equals(code))
                .findFirst()
                .orElseThrow(() -> unreadable(slug, "names " + code + ", which is nothing known"));
    }

    private static IllegalStateException unreadable(String what, String why) {
        return new IllegalStateException(RESOURCE + ": " + what + " " + why);
    }
}
