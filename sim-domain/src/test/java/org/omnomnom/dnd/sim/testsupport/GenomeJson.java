package org.omnomnom.dnd.sim.testsupport;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/** A genome as the golden inputs and files write it, with the property names of the reports. */
public final class GenomeJson {

    private static final String FIGHTING_STYLE = "fightingStyle";
    private static final String ARMOR_NAME = "armorName";

    private GenomeJson() {}

    public static Genome read(JsonNode n) {
        List<Integer> assignment = new ArrayList<>();
        n.get("abilityAssignment").forEach(a -> assignment.add(a.asInt()));
        return new Genome(
                BuildClass.fromCode(n.get("classSlug").asString()),
                assignment,
                n.get("weaponName").asString(),
                n.hasNonNull(ARMOR_NAME) ? n.get(ARMOR_NAME).asString() : null,
                n.get("shield").asBoolean(),
                n.get("twoHanded").asBoolean(),
                n.hasNonNull(FIGHTING_STYLE) ? FightingStyle.valueOf(n.get(FIGHTING_STYLE).asString().toUpperCase(Locale.ROOT).replace('-', '_')) : null);
    }

    /** A build without a fighting style has no such property; one without armor has a null armor name. */
    public static ObjectNode write(Genome g) {
        ObjectNode n = TestJson.MAPPER.createObjectNode();
        n.put("classSlug", g.classSlug().code());
        ArrayNode assignment = n.putArray("abilityAssignment");
        g.abilityAssignment().forEach(assignment::add);
        n.put("weaponName", g.weaponName());
        n.put(ARMOR_NAME, g.armorName());
        n.put("shield", g.shield());
        n.put("twoHanded", g.twoHanded());
        if (g.fightingStyle() != null) {
            n.put(FIGHTING_STYLE, g.fightingStyle().code());
        }
        return n;
    }
}
