package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.List;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterMultiattack;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.testsupport.ContentJson;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the golden file {@code golden/monsters.json} records of the compiled monsters: a SHA-256 of the canonical JSON
 * of every template, and three templates in full so that a change can be read. The golden test and the recorder both
 * build the document here.
 */
final class MonsterGoldens {

    static final String FILE = "monsters.json";
    static final String HASHES = "monsterHashes";
    static final String EXAMPLES = "examples";

    /** The templates recorded in full. */
    static final List<String> EXAMPLE_SLUGS = List.of("goblin-minion", "troll", "young-red-dragon");

    private MonsterGoldens() {}

    /** Every monster of the seeds, compiled, in the order of the seeds (by slug). */
    static List<MonsterTemplate> templates(ContentSource source) {
        return source.monsterSources().stream()
                .map(s -> MonsterCompiler.compileLegacy(s, MonsterMultiattack.overridesFor(s.monster().monsterSlug())))
                .toList();
    }

    static String hash(MonsterTemplate template) {
        return TestJson.sha256(TestJson.canonical(ContentJson.toJson(template)));
    }

    /** The document of {@value #FILE}. */
    static ObjectNode document(List<MonsterTemplate> templates) {
        ObjectNode doc = TestJson.MAPPER.createObjectNode();
        ObjectNode hashes = doc.putObject(HASHES);
        templates.forEach(t -> hashes.put(t.slug(), hash(t)));
        ObjectNode examples = doc.putObject(EXAMPLES);
        for (String slug : EXAMPLE_SLUGS) {
            MonsterTemplate template = templates.stream().filter(t -> t.slug().equals(slug)).findFirst().orElseThrow();
            examples.set(slug, ContentJson.toJson(template));
        }
        return doc;
    }
}
