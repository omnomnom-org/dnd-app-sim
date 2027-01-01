package org.omnomnom.dnd.sim.domain.opt.genome;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.build.CasterPackage;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.FreeCast;
import org.omnomnom.dnd.sim.domain.content.build.Wearing;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.testsupport.ReferenceBuilds;
import org.omnomnom.dnd.sim.testsupport.TestJson;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The standard characters as one recorded file, {@code docs/api/standard-builds.json}: for each class the build of a
 * hero that names no role, the build of each role, what it casts, and the role {@link ReferenceBuilds} measures it in.
 * Other programs that describe the same characters (the web page) compare themselves with it. Everything is read from
 * the code that builds heroes. Gear is what the built hero holds: a caster its package's, a monk its Unarmed Strike.
 * Armor and spells depend on the level, so the file names the one they were read at.
 */
public final class StandardBuildGoldens {

    public static final String FILE = "standard-builds.json";

    /** Every spell of a package is castable and every class has its gear. */
    private static final int LEVEL = 20;

    private StandardBuildGoldens() {}

    public static ObjectNode document(ContentSource source) {
        MartialCatalog catalog = MartialCatalog.load(source, MonsterCatalog.load(source), LEVEL);
        ObjectNode document = TestJson.MAPPER.createObjectNode();
        document.put("level", LEVEL);
        ObjectNode classes = document.putObject("classes");
        for (BuildClass c : BuildClass.ALL_CLASSES) {
            ClassKit kit = catalog.kitFor(c);
            ObjectNode node = classes.putObject(c.code());
            node.put("referenceRole", ReferenceBuilds.ALL.stream()
                    .filter(build -> build.genome().classSlug() == c).findFirst().orElseThrow().role().code());
            node.set("standard", character(HeroKits.standard(c), catalog, kit));
            ObjectNode roles = node.putObject("roles");
            HeroKits.roles(c).forEach(role ->
                    roles.set(role.code(), character(HeroKits.forRole(c, role).orElseThrow(), catalog, kit)));
            casting(node, kit);
        }
        return document;
    }

    private static ObjectNode character(Genome build, MartialCatalog catalog, ClassKit kit) {
        boolean shield = kit.isCaster() ? kit.casterPackage().shield() : build.shield();
        Wearing wearing = kit.wearing(Genomes.abilitiesFrom(build.abilityAssignment()), new ClassKit.Held(
                catalog.weaponByName(build.weaponName()), build.twoHanded(), null, shield, false));
        ObjectNode node = TestJson.MAPPER.createObjectNode();
        build.abilityAssignment().forEach(node.putArray("abilityAssignment")::add);
        node.put("weaponName", wearing.arms().weapon().name());
        node.put("secondWeaponName", wearing.arms().second() == null ? null : wearing.arms().second().weapon().name());
        node.put("twoHanded", wearing.arms().twoHanded());
        node.put("shield", wearing.worn().shield());
        node.put("armorName", wearing.worn().armor() == null ? null : wearing.worn().armor().name());
        node.put("fightingStyle", build.fightingStyle() == null ? null : build.fightingStyle().code());
        return node;
    }

    /** What a class casts: a caster from its package, a paladin and a ranger from their short list, else nothing. */
    static void casting(ObjectNode node, ClassKit kit) {
        CasterPackage pkg = kit.casterPackage();
        SpellcastingSpec gish = kit.gishSpellcasting();
        if (pkg == null && gish == null) {
            return;
        }
        ObjectNode casts = node.putObject("casts");
        casts.put("ability", (pkg == null ? gish.ability() : pkg.spellAbility()).code());
        ids(casts.putArray("cantrips"), pkg == null ? gish.cantrips() : pkg.cantrips(), Set.of());
        List<Spell> spells = pkg == null ? gish.spells() : pkg.spells();
        // A bard's Magical Discoveries are the two spells it has from other classes' lists.
        Set<String> discoveries = Set.copyOf(kit.spellRules().standard().magicalDiscoveries());
        ids(casts.putArray("spells"), spells, discoveries);
        if (!discoveries.isEmpty()) {
            ids(casts.putArray("discoveries"), spells, spells.stream().map(Spell::id)
                    .filter(id -> !discoveries.contains(id)).collect(Collectors.toSet()));
        }
        // What it casts without a slot stands apart, as in the answer of a fight.
        if (pkg != null && !pkg.freeCasts().isEmpty()) {
            ids(casts.putArray("mysticArcanum"), pkg.freeCasts().stream().map(FreeCast::spell).toList(), Set.of());
        }
    }

    private static void ids(ArrayNode into, List<Spell> spells, Set<String> without) {
        spells.stream().map(Spell::id).filter(id -> !without.contains(id)).forEach(into::add);
    }
}
