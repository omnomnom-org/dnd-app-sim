package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The {@code saves} part of the overrides file: what a person says about save actions that the words of a row do not
 * settle. It is checked as it is read, so a mistyped key or value is an error and never an override that silently does
 * nothing: an opening sentence that only sets the scene, a row the engine must not play although it reads as playable
 * (with the reason, from the vocabulary of {@code unsupported}), and a row transcribed by hand in the format of the
 * mechanics file (without a section: that is the row's own). The generator also checks that every entry is used.
 */
final class SaveOverrides {

    private static final String FILE = "/mechanics/monster-mechanics-overrides.json";
    private static final String NOTE = "note";
    private static final String SCENE_SETTING = "sceneSetting";
    private static final String SENTENCES = "sentences";
    private static final String NOT_PLAYABLE = "notPlayable";
    private static final String BY_HAND = "byHand";

    private final List<String> sceneSetting = new ArrayList<>();
    private final Set<String> sentencesUsed = new LinkedHashSet<>();
    private final Map<String, Map<String, String>> notPlayable = new LinkedHashMap<>();
    private final Map<String, Map<String, ObjectNode>> byHand = new LinkedHashMap<>();

    private SaveOverrides() {}

    /**
     * The overrides in the {@code saves} property of the overrides file.
     *
     * @throws IllegalStateException when anything in it is not what this class reads
     */
    static SaveOverrides of(JsonNode saves) {
        SaveOverrides out = new SaveOverrides();
        if (saves.isMissingNode()) {
            return out;
        }
        requireOnly(saves, "saves", List.of(NOTE, SCENE_SETTING, NOT_PLAYABLE, BY_HAND));
        out.readSceneSetting(saves.path(SCENE_SETTING));
        rowsOf(saves.path(NOT_PLAYABLE), NOT_PLAYABLE).forEach((slug, rows) -> {
            Map<String, String> reasons = out.notPlayable.computeIfAbsent(slug, s -> new LinkedHashMap<>());
            rows.forEach((name, entry) -> {
                requireOnly(entry, NOT_PLAYABLE + " of " + slug + " / " + name, List.of(NOTE, SaveActionsReader.UNSUPPORTED));
                JsonNode reason = entry.path(SaveActionsReader.UNSUPPORTED);
                if (!reason.isString() || !SaveActionsReader.UNSUPPORTED_REASONS.contains(reason.stringValue())) {
                    throw wrong("says " + slug + " / " + name + " is not playable without a reason from the vocabulary: " + reason);
                }
                reasons.put(name, reason.stringValue());
            });
        });
        rowsOf(saves.path(BY_HAND), BY_HAND).forEach((slug, rows) -> {
            Map<String, ObjectNode> entries = out.byHand.computeIfAbsent(slug, s -> new LinkedHashMap<>());
            rows.forEach((name, entry) -> {
                List<String> allowed = new ArrayList<>(SaveActionsReader.PROPERTIES);
                allowed.remove(SaveActionsReader.SECTION);
                allowed.add(NOTE);
                requireOnly(entry, BY_HAND + " of " + slug + " / " + name, allowed);
                if (out.notPlayable.getOrDefault(slug, Map.of()).containsKey(name)) {
                    throw wrong("both transcribes " + slug + " / " + name + " by hand and calls it not playable");
                }
                ObjectNode authored = ((ObjectNode) entry).deepCopy();
                authored.remove(NOTE);
                entries.put(name, authored);
            });
        });
        return out;
    }

    private void readSceneSetting(JsonNode scenes) {
        if (scenes.isMissingNode()) {
            return;
        }
        requireOnly(scenes, SCENE_SETTING, List.of(NOTE, SENTENCES));
        JsonNode sentences = scenes.path(SENTENCES);
        if (!sentences.isArray()) {
            throw wrong("lists scene-setting sentences that are not an array: " + sentences);
        }
        for (JsonNode sentence : sentences) {
            if (!sentence.isString() || sentence.stringValue().isBlank() || sceneSetting.contains(sentence.stringValue())) {
                throw wrong("lists a scene-setting sentence that is not a sentence of its own: " + sentence);
            }
            sceneSetting.add(sentence.stringValue());
        }
    }

    /** The entries of one kind by monster and row; every monster and every row must be an object. */
    private static Map<String, Map<String, JsonNode>> rowsOf(JsonNode part, String kind) {
        Map<String, Map<String, JsonNode>> out = new LinkedHashMap<>();
        if (part.isMissingNode()) {
            return out;
        }
        requireObject(part, kind);
        part.properties().stream().filter(monster -> !monster.getKey().equals(NOTE)).forEach(monster -> {
            requireObject(monster.getValue(), kind + " of " + monster.getKey());
            Map<String, JsonNode> rows = out.computeIfAbsent(monster.getKey(), slug -> new LinkedHashMap<>());
            monster.getValue().properties().forEach(row -> rows.put(row.getKey(), row.getValue()));
        });
        return out;
    }

    private static void requireOnly(JsonNode object, String what, List<String> properties) {
        requireObject(object, what);
        for (String property : object.propertyNames()) {
            if (!properties.contains(property)) {
                throw wrong("has a property in " + what + " that is not one of " + properties + ": " + property);
            }
        }
    }

    private static void requireObject(JsonNode node, String what) {
        if (!node.isObject()) {
            throw wrong("has " + what + " that is not an object: " + node);
        }
    }

    private static IllegalStateException wrong(String what) {
        return new IllegalStateException(FILE + " " + what);
    }

    /** Whether an opening is listed as only setting the scene; asking counts as using the sentence. */
    boolean sceneSetting(String opening) {
        boolean listed = sceneSetting.contains(opening);
        if (listed) {
            sentencesUsed.add(opening);
        }
        return listed;
    }

    /** Why a row that reads as playable must not be played, when the overrides say so. */
    Optional<String> notPlayable(String slug, String row) {
        return Optional.ofNullable(notPlayable.getOrDefault(slug, Map.of()).get(row));
    }

    /** A row's entry as transcribed by hand, without its note and without a section. */
    Optional<ObjectNode> byHand(String slug, String row) {
        return Optional.ofNullable(byHand.getOrDefault(slug, Map.of()).get(row)).map(ObjectNode::deepCopy);
    }

    /** The rows of one monster that the overrides name. */
    Set<String> rowsNamed(String slug) {
        Set<String> out = new LinkedHashSet<>(notPlayable.getOrDefault(slug, Map.of()).keySet());
        out.addAll(byHand.getOrDefault(slug, Map.of()).keySet());
        return out;
    }

    /** Stop when the overrides name a monster the seeds do not have. */
    void requireMonsters(Set<String> slugs) {
        Set<String> named = new LinkedHashSet<>(notPlayable.keySet());
        named.addAll(byHand.keySet());
        named.removeAll(slugs);
        if (!named.isEmpty()) {
            throw wrong("names save actions of monsters the seeds do not have: " + named);
        }
    }

    /** Stop when a sentence listed as scene-setting was not the opening of any row that needed it. */
    void requireEverySentenceUsed() {
        List<String> unused = new ArrayList<>(sceneSetting);
        unused.removeAll(sentencesUsed);
        if (!unused.isEmpty()) {
            throw wrong("lists scene-setting sentences that no save action needs: " + unused);
        }
    }
}
