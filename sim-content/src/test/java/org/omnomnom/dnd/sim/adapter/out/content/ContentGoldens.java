package org.omnomnom.dnd.sim.adapter.out.content;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.testsupport.ContentJson;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * What the golden file {@code golden/content.json} records of the seed tables as the content source reads them: every
 * weapon and armor of the seed, the twelve classes, and the class progression and spell slots of each class at levels
 * 1 to 19, and the experience points of each challenge rating. The golden test and the recorder both build the
 * document here.
 */
final class ContentGoldens {

    static final String FILE = "content.json";
    static final String WEAPONS = "weapons";
    static final String ARMORS = "armors";
    static final String CLASSES = "classes";
    static final String PROGRESSION = "progression";
    static final String SLOTS = "slots";
    static final String XP = "xp";

    static final List<String> CLASS_SLUGS = List.of(
            "fighter", "barbarian", "rogue", "ranger", "paladin", "monk", "wizard", "cleric", "bard", "sorcerer", "warlock", "druid");
    static final int MAX_LEVEL = 19;

    private ContentGoldens() {}

    /** The names of every weapon in the seed, in order. */
    static List<String> weaponNames() {
        return names("SELECT e.equipmentName FROM Weapon w JOIN Equipment e USING (equipmentID) ORDER BY e.equipmentName");
    }

    /** The names of every armor in the seed, in order. */
    static List<String> armorNames() {
        return names("SELECT e.equipmentName FROM Armor a JOIN Equipment e USING (equipmentID) ORDER BY e.equipmentName");
    }

    private static List<String> names(String sql) {
        List<String> out = new ArrayList<>();
        try (Connection conn = SeedDatabase.open(); Statement st = conn.createStatement(); ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                out.add(rs.getString(1));
            }
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
        return out;
    }

    static ArrayNode weapons(ContentSource source) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        weaponNames().forEach(name -> out.add(ContentJson.toJson(source.weapon(name))));
        return out;
    }

    static ArrayNode armors(ContentSource source) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        armorNames().forEach(name -> out.add(ContentJson.toJson(source.armor(name))));
        return out;
    }

    static ArrayNode classes(ContentSource source) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        CLASS_SLUGS.forEach(slug -> out.add(ContentJson.toJson(source.classInfo(slug))));
        return out;
    }

    /** The progression of each class at each level, under {@code class@level}. */
    static ObjectNode progression(ContentSource source) {
        ObjectNode out = TestJson.MAPPER.createObjectNode();
        for (String slug : CLASS_SLUGS) {
            for (int level = 1; level <= MAX_LEVEL; level++) {
                BuildProgression p = source.progression(slug, level);
                out.putObject(slug + "@" + level)
                        .put("rageUses", p.rageUses())
                        .put("rageDamageBonus", p.rageDamageBonus())
                        .put("sneakAttackDice", p.sneakAttackDice())
                        .put("extraAttacks", p.extraAttacks())
                        .put("martialArtsDie", p.martialArtsDie())
                        .put("wildShapeUses", p.wildShapeUses());
            }
        }
        return out;
    }

    /** The spell slots of each class at each level, under {@code class@level}. */
    static ObjectNode slots(ContentSource source) {
        ObjectNode out = TestJson.MAPPER.createObjectNode();
        for (String slug : CLASS_SLUGS) {
            for (int level = 1; level <= MAX_LEVEL; level++) {
                ArrayNode slots = out.putArray(slug + "@" + level);
                source.spellSlots(slug, level).forEach(s -> slots.addObject().put("level", s.level()).put("count", s.count()));
            }
        }
        return out;
    }

    /** The experience points of each challenge rating, lowest rating first. */
    static ObjectNode xp(ContentSource source) {
        ObjectNode out = TestJson.MAPPER.createObjectNode();
        new TreeMap<>(source.xpByChallengeRating()).forEach((cr, xp) -> out.put(ContentJson.number(cr), xp));
        return out;
    }

    /** The document of {@value #FILE}. */
    static ObjectNode document(ContentSource source) {
        ObjectNode doc = TestJson.MAPPER.createObjectNode();
        doc.set(WEAPONS, weapons(source));
        doc.set(ARMORS, armors(source));
        doc.set(CLASSES, classes(source));
        doc.set(PROGRESSION, progression(source));
        doc.set(SLOTS, slots(source));
        doc.set(XP, xp(source));
        return doc;
    }
}
