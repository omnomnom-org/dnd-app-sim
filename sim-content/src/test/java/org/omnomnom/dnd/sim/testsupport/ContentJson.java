package org.omnomnom.dnd.sim.testsupport;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.TreeMap;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Renders content objects as JSON for the golden files of {@code sim-content}: a compiled monster in full, and
 * weapons, armor and classes as the content source reads them from the seed. A column that is NULL in the seed is an
 * explicit null.
 */
public final class ContentJson {

    private static final String SAVE_ACTIONS = "saveActions";
    private static final String USAGE = "usage";
    private static final String ATTACKS = "attacks";
    private static final String NAME = "name";
    private static final String DAMAGE = "damage";
    private static final String TYPE = "type";
    private static final String SHAPE = "shape";

    private ContentJson() {}

    private static ObjectNode obj() {
        return TestJson.MAPPER.createObjectNode();
    }

    /** Whole-number doubles print as integers ({@code 2}, not {@code 2.0}). */
    private static void putNumber(ObjectNode n, String key, double v) {
        if (v == Math.rint(v) && Math.abs(v) < 1e15) {
            n.put(key, (long) v);
        } else {
            n.put(key, v);
        }
    }

    /** A number as text, a whole number without a fraction ({@code "2"}, {@code "0.125"}). */
    public static String number(double v) {
        return v == Math.rint(v) && Math.abs(v) < 1e15 ? Long.toString((long) v) : Double.toString(v);
    }

    private static void putNullable(ObjectNode n, String key, Integer v) {
        if (v == null) {
            n.putNull(key);
        } else {
            n.put(key, v);
        }
    }

    private static void putIfPresent(ObjectNode n, String key, Integer v) {
        if (v != null) {
            n.put(key, v);
        }
    }

    private static ObjectNode dice(Dice d) {
        ObjectNode n = obj();
        n.put("count", d.count());
        n.put("sides", d.sides());
        n.put("bonus", d.bonus());
        return n;
    }

    private static ObjectNode abilities(AbilityScores a) {
        ObjectNode n = obj();
        for (Ability ab : Ability.values()) {
            n.put(ab.code(), a.get(ab));
        }
        return n;
    }

    private static ObjectNode attack(AttackProfile a) {
        ObjectNode n = obj();
        n.put(NAME, a.name());
        n.put("kind", kind(a));
        putIfPresent(n, "reachFt", a.reachFt());
        putIfPresent(n, "rangeFt", a.rangeFt());
        putIfPresent(n, "rangeLongFt", a.rangeLongFt());
        n.put("attackBonus", a.attackBonus());
        n.set(DAMAGE, dice(a.damage()));
        n.put("damageType", a.damageType().code());
        if (!a.extraDamage().isEmpty()) {
            ArrayNode extras = n.putArray("extraDamage");
            for (ExtraDamage e : a.extraDamage()) {
                ObjectNode en = extras.addObject();
                en.set(DAMAGE, dice(e.damage()));
                en.put(TYPE, e.type().code());
            }
        }
        if (!a.onHit().isEmpty()) {
            n.set("onHit", riders(a.onHit()));
        }
        putIfPresent(n, "critRange", a.critRange());
        if (a.finesse()) {
            n.put("finesse", true);
        }
        if (a.casting() != null) {
            n.set("spell", casting(a.casting()));
        }
        return n;
    }

    /** What makes an attack a spell: see {@link AttackProfile.Casting}. */
    private static ObjectNode casting(AttackProfile.Casting casting) {
        ObjectNode n = obj();
        n.put("mark", casting.mark().toString());
        n.put("rolls", casting.rolls());
        n.put("halfOnMiss", casting.halfOnMiss());
        if (casting.burst() != null) {
            n.set("burst", saveAction(casting.burst()));
        }
        return n;
    }

    private static String kind(AttackProfile a) {
        return a.kind() == AttackKind.MELEE ? "melee" : "ranged";
    }

    /**
     * Everything a compiled monster holds. Of a trait the engine plays only its id is written: its numbers are in the
     * mechanics file, which has a test of its own.
     */
    public static ObjectNode toJson(MonsterTemplate t) {
        ObjectNode n = obj();
        n.put("slug", t.slug());
        n.put(NAME, t.name());
        putNumber(n, "cr", t.cr());
        n.put("ac", t.ac());
        n.put("maxHp", t.maxHp());
        n.set("abilities", abilities(t.abilities()));
        n.put("speedFt", t.speedFt());
        // The template's maps have no order of their own; written in the order of the enums, the JSON is always the same.
        ObjectNode saves = n.putObject("saveBonuses");
        for (Ability ability : Ability.values()) {
            if (t.saveBonuses().containsKey(ability)) {
                saves.put(ability.code(), t.saveBonuses().get(ability));
            }
        }
        ObjectNode responses = n.putObject("damageResponses");
        for (DamageType type : DamageType.values()) {
            if (t.damageResponses().containsKey(type)) {
                responses.put(type.code(), t.damageResponses().get(type).name().toLowerCase(Locale.ROOT));
            }
        }
        ArrayNode attacks = n.putArray(ATTACKS);
        t.attacks().forEach(a -> attacks.add(attack(a)));
        n.put("legendaryActions", t.legendaryActions());
        n.put("creatureType", t.creatureType());
        n.put("size", t.size().code());
        ArrayNode immunities = n.putArray("conditionImmunities");
        for (Condition condition : Condition.values()) {
            if (t.conditionImmunities().contains(condition)) {
                immunities.add(condition.code());
            }
        }
        ArrayNode routines = n.putArray("routines");
        for (AttackRoutine routine : t.routines()) {
            ArrayNode slots = routines.addArray();
            routine.slots().forEach(slot -> slots.add(slot(t, slot)));
        }
        ArrayNode options = n.putArray("legendaryOptions");
        for (LegendaryOption option : t.legendaryOptions()) {
            ObjectNode on = options.addObject();
            on.put(NAME, option.name());
            on.set(ATTACKS, attackRefs(t, option.attacks()));
            on.put("moveFt", option.moveFt());
            on.put("provokes", option.provokes());
            on.put("oncePerRound", option.oncePerRound());
            if (option.saveAction() != null) {
                on.set("saveAction", saveAction(option.saveAction()));
            }
            if (option.onItself() != null) {
                on.put("onItself", printed(option.onItself()));
            }
        }
        ArrayNode features = n.putArray("features");
        t.features().forEach(f -> features.add(f.create().id()));
        ObjectNode fidelity = n.putObject("fidelity");
        fidelity.put("tier", t.fidelity().tier().code());
        ArrayNode gaps = fidelity.putArray("gaps");
        t.fidelity().gaps().forEach(g -> gaps.addObject().put("section", g.section()).put(NAME, g.name()));
        ArrayNode saveActions = n.putArray(SAVE_ACTIONS);
        t.saveActions().forEach(a -> saveActions.add(saveAction(a)));
        if (!t.specialMoves().isEmpty()) {
            ArrayNode moves = n.putArray("specialMoves");
            t.specialMoves().forEach(m -> moves.add(specialMove(t, m)));
        }
        if (!t.selfSpells().isEmpty()) {
            ArrayNode spells = n.putArray("selfSpells");
            t.selfSpells().forEach(spell -> spells.add(printed(spell)));
        }
        return n;
    }

    private static ObjectNode specialMove(MonsterTemplate t, SpecialMove move) {
        ObjectNode n = obj().put(NAME, move.name()).put(TYPE, move.getClass().getSimpleName().toLowerCase(Locale.ROOT));
        n.set(USAGE, usage(move.usage()));
        return switch (move) {
            case SpecialMove.Charge charge -> n.put("halfSpeed", charge.halfSpeed());
            case SpecialMove.Rampage rampage -> n.set("attack", attackRefs(t, List.of(rampage.attack())));
            case SpecialMove.Teleport teleport -> n.put("cost", teleport.cost().code()).put("rangeFt", teleport.rangeFt());
        };
    }

    /** A part of a routine: the attacks it may be, and with them the names of the save actions it may be instead, if any. */
    private static JsonNode slot(MonsterTemplate t, AttackRoutine.Slot slot) {
        ArrayNode attacks = attackRefs(t, slot.options());
        if (slot.saveActions().isEmpty()) {
            return attacks;
        }
        ObjectNode n = obj();
        n.set(ATTACKS, attacks);
        ArrayNode uses = n.putArray(SAVE_ACTIONS);
        slot.saveActions().forEach(a -> uses.add(a.name()));
        return n;
    }

    /**
     * The attacks a routine or a legendary option uses. An attack the template lists is written as its name and kind,
     * which tell its profiles apart; any other attack is written out in full.
     */
    private static ArrayNode attackRefs(MonsterTemplate t, List<AttackProfile> profiles) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (AttackProfile profile : profiles) {
            if (t.attacks().contains(profile)) {
                out.add(profile.name() + " (" + kind(profile) + ")");
            } else {
                out.add(attack(profile));
            }
        }
        return out;
    }

    private static ObjectNode usage(SaveAction.Usage usage) {
        return switch (usage) {
            case SaveAction.Usage.AtWill() -> obj().put(TYPE, "at-will");
            case SaveAction.Usage.Recharge(int min) -> obj().put(TYPE, "recharge").put("min", min);
            case SaveAction.Usage.PerDay(int uses) -> obj().put(TYPE, "per-day").put("uses", uses);
            case SaveAction.Usage.Pool(String resourceId) -> obj().put(TYPE, "pool").put("resource", resourceId);
        };
    }

    private static ObjectNode saveAction(SaveAction a) {
        ObjectNode n = obj();
        n.put(NAME, a.name());
        n.put("cost", a.cost().code());
        n.set("area", area(a.area()));
        n.put("save", a.save().code());
        n.put("dc", a.dc());
        if (a.dealsDamage()) {
            n.set(DAMAGE, dice(a.damage()));
            n.put("damageType", a.damageType().code());
        }
        ArrayNode extras = n.putArray("extraDamage");
        a.extraDamage().forEach(e -> extras.addObject().put(TYPE, e.type().code()).set(DAMAGE, dice(e.damage())));
        if (!a.onFail().isEmpty()) {
            n.set("onFail", riders(a.onFail()));
        }
        n.put("halfOnSuccess", a.halfOnSuccess());
        n.put("immuneOnSuccess", a.immuneOnSuccess());
        n.set(USAGE, usage(a.usage()));
        if (a.spell() != null) {
            n.put("spell", a.spell().toString());
        }
        return n;
    }

    /** A record as it prints itself, without the parts of it that the golden file leaves unsaid while they say nothing. */
    private static String printed(Object record) {
        return String.valueOf(record).replace(", onFailure=null", "").replace(", noSpells=false", "");
    }

    /**
     * What a hit or a failed save does beyond damage. The limits are written as their record prints itself: they hold
     * nothing but numbers, flags, names and records of those, in the order they are declared in. That it compels nobody,
     * takes nothing off a roll, sends nobody away and holds by no spell goes without saying.
     */
    private static ArrayNode riders(List<Rider> riders) {
        ArrayNode out = TestJson.MAPPER.createArrayNode();
        for (Rider rider : riders) {
            ObjectNode n = out.addObject();
            ArrayNode conditions = n.putArray("conditions");
            rider.conditions().forEach(c -> conditions.add(c.code()));
            n.put("until", rider.until().name());
            n.put("repeatSave", printed(rider.repeatSave()));
            n.put("limits", printed(rider.limits()).replace(", compulsion=NONE", "")
                    .replace(", penalties=" + Limits.Penalties.NONE, "").replace(", away=false", "")
                    .replace(", bySpell=false", ""));
            n.put("save", String.valueOf(rider.save()));
            n.put("onAttacker", rider.onAttacker());
        }
        return out;
    }

    private static ObjectNode area(Area area) {
        return switch (area) {
            case Area.Cone(int lengthFt) -> obj().put(SHAPE, "cone").put("lengthFt", lengthFt);
            case Area.Line(int lengthFt, int widthFt) -> obj().put(SHAPE, "line").put("lengthFt", lengthFt).put("widthFt", widthFt);
            case Area.Emanation(int radiusFt) -> obj().put(SHAPE, "emanation").put("radiusFt", radiusFt);
            case Area.Sphere(int radiusFt, int rangeFt) -> obj().put(SHAPE, "sphere").put("radiusFt", radiusFt).put("rangeFt", rangeFt);
            case Area.Single(int rangeFt, int creatures) -> {
                ObjectNode n = obj().put(SHAPE, "single").put("rangeFt", rangeFt);
                yield creatures == 1 ? n : n.put("creatures", creatures);
            }
        };
    }

    public static ObjectNode toJson(WeaponInfo w) {
        ObjectNode n = obj();
        n.put(NAME, w.name());
        n.put("category", w.category().name().toLowerCase(Locale.ROOT));
        n.put("range", w.range() == AttackKind.MELEE ? "melee" : "ranged");
        n.put("diceCount", w.diceCount());
        n.put("diceSides", w.diceSides());
        n.put("damageType", w.damageType().code());
        ArrayNode props = n.putArray("properties");
        w.properties().stream()
                .map(p -> p.name().toLowerCase(Locale.ROOT).replace('_', '-'))
                .sorted(Comparator.naturalOrder())
                .forEach(props::add);
        putNullable(n, "versatileDiceCount", w.versatileDiceCount());
        putNullable(n, "versatileDiceSides", w.versatileDiceSides());
        putNullable(n, "rangeNormalFt", w.rangeNormalFt());
        putNullable(n, "rangeLongFt", w.rangeLongFt());
        n.put("mastery", w.mastery() == null ? null : w.mastery().name().toLowerCase(Locale.ROOT));
        return n;
    }

    public static ObjectNode toJson(ArmorInfo a) {
        ObjectNode n = obj();
        n.put(NAME, a.name());
        n.put("category", a.category().name().toLowerCase(Locale.ROOT));
        n.put("baseAc", a.baseAc());
        n.put("addsDex", a.addsDex());
        putNullable(n, "dexCap", a.dexCap());
        putNullable(n, "strengthRequirement", a.strengthRequirement());
        n.put("costCp", a.costCp());
        return n;
    }

    public static ObjectNode toJson(ClassInfo c) {
        ObjectNode n = obj();
        n.put("slug", c.slug());
        n.put("hitDieSides", c.hitDieSides());
        ArrayNode saves = n.putArray("saveProficiencies");
        c.saveProficiencies().forEach(a -> saves.add(a.code()));
        ArrayNode featLevels = n.putArray("featLevels");
        c.featLevels().forEach(featLevels::add);
        ArrayNode armor = n.putArray("armorTraining");
        c.training().armor().stream().sorted().forEach(a -> armor.add(a.name().toLowerCase(Locale.ROOT)));
        ArrayNode categories = n.putArray("weaponCategories");
        c.training().weaponCategories().stream().sorted().forEach(w -> categories.add(w.name().toLowerCase(Locale.ROOT)));
        ArrayNode weapons = n.putArray("weapons");
        c.training().weapons().stream().sorted().forEach(weapons::add);
        ObjectNode features = n.putObject("featureLevels");
        new TreeMap<>(c.featureLevels()).forEach(features::put);
        return n;
    }
}
