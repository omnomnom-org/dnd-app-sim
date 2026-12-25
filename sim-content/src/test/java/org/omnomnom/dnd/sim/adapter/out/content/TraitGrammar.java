package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Damage;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Row;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Aura;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Reads the traits and reactions the engine plays, and the actions and Bonus Actions that move a monster: each by its name and by its whole text, in which only the monster's own
 * name may differ. A row of such a name with any other text stops the generator, so that a trait never stands for more, or
 * for less, than it says. The result is what the mechanics file holds for the row, in the format {@link TraitsReader} reads.
 */
final class TraitGrammar {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;

    /**
     * One text the engine knows.
     *
     * @param name the row's name, as an expression
     * @param text the row's text, as an expression in which {@code @} is the monster's name
     * @param kind what the file holds for it
     */
    private record Known(String section, String name, String text, Function<Matcher, JsonNode> kind) {}

    private static final String TRAIT = "trait";
    private static final String REACTION = "reaction";
    private static final String ACTION = "action";
    private static final String BONUS_ACTION = "bonus_action";
    private static final String BLOODIED_FURY = "Bloodied Fury";
    private static final String HIT_WHILE_ARMED = "Trigger: The @ is hit by a melee attack roll while holding a weapon\\. "
            + "Response: The @ adds (\\d+) to its AC against that attack, possibly causing it to miss\\.";

    private static final List<Known> KNOWN = List.of(
            new Known(TRAIT, "Legendary Resistance", "If the @ fails a saving throw, it can choose to succeed instead\\.",
                    m -> of(TraitsReader.LEGENDARY_RESISTANCE)),
            plain("Magic Resistance", "The @ has Advantage on saving throws against spells and other magical effects\\.", "magic-resistance"),
            plain("Greater Magic Resistance", "The @ automatically succeeds on saving throws against spells and other magical effects, "
                    + "and the attack rolls of spells automatically miss it\\. Without the @'s permission, no spell can observe the @ "
                    + "remotely or detect its thoughts, creature type, or alignment\\.", "greater-magic-resistance"),
            plain("Pack Tactics", "The @ has Advantage on (?:an attack roll|attack rolls) against a creature if at least one of the @'s allies "
                    + "is within 5 feet of the creature and the ally doesn't have the Incapacitated condition\\.", "pack-tactics"),
            plain(BLOODIED_FURY, "While Bloodied, the @ has Advantage on attack rolls\\.", "bloodied-fury"),
            plain(BLOODIED_FURY, "The @ has Advantage on melee attack rolls while it is Bloodied\\.", "bloodied-melee-fury"),
            plain("Bloodied Frenzy", "While Bloodied, the @ has Advantage on attack rolls and saving throws\\.", "bloodied-frenzy"),
            plain("Blood Frenzy", "The @ has Advantage on attack rolls against any creature that doesn't have all its Hit Points\\.", "blood-frenzy"),
            plain("Blurred Form", "Attack rolls against the @ are made with Disadvantage unless the @ has the Incapacitated condition\\.",
                    "blurred-form"),
            plain("Agile", "The @ doesn't provoke an Opportunity Attack when it moves out of an enemy's reach\\.", "agile"),
            plain("Undead Fortitude", "If damage reduces the @ to 0 Hit Points, it makes a Constitution saving throw \\(DC 5 plus the damage taken\\) "
                    + "unless the damage is Radiant or from a Critical Hit\\. On a successful save, the @ drops to 1 Hit Point instead\\.",
                    "undead-fortitude"),
            new Known(TRAIT, "[A-Z][a-z]+ Absorption", "Whenever the @ is subjected to ([A-Z][a-z]+) damage, it (?:takes no damage and instead )?"
                    + "regains a number of Hit Points equal to the \\1 damage dealt\\.",
                    m -> of(TraitsReader.ABSORPTION).put(TraitsReader.TYPE, m.group(1).toLowerCase(Locale.ROOT))),
            new Known(REACTION, "Parry", HIT_WHILE_ARMED, TraitGrammar::parry),
            new Known(REACTION, "Riposte", HIT_WHILE_ARMED
                    + " On a miss, the @ makes one ([A-Z][A-Za-z ]+) attack against the triggering creature if within range\\.",
                    m -> parry(m).put(TraitsReader.COUNTER, m.group(2))),
            charge("half its Speed", "see", TraitsReader.HALF),
            // It is played at its Speed: how fast it digs is not modelled.
            charge("its Speed or Burrow Speed", "sense", TraitsReader.FULL),
            new Known(BONUS_ACTION, "Rampage", "Immediately after dealing damage to a creature that (?:is|was) already Bloodied, the @ "
                    + "(?:moves|can move) up to half its Speed, and it makes one ([A-Z][a-z]+) attack\\.",
                    m -> of(TraitsReader.RAMPAGE).put(TraitsReader.ATTACK, m.group(1))),
            // A willing demon that the balor takes with it stays where it is.
            teleport(BONUS_ACTION, "(?:itself or a willing demon within 10 feet of itself )?"),
            teleport(ACTION, ""),
            new Known(TRAIT, "(?:Fire|Heat) Aura", "At the end of each of the @'s turns, each creature (?:of the @'s choice )?in a (\\d+)-foot Emanation "
                    + "originating from the @ takes (\\d+) \\(\\d+d\\d+\\) ([A-Z][a-z]+) damage( unless the @ has the Incapacitated condition)?\\."
                    // What a creature that burns has to bear, and how it puts the fire out, is not in the seed.
                    + "( Creatures and flammable objects in the Emanation start burning\\.)?", TraitGrammar::damageAura));

    private static final Pattern A_DAY = Pattern.compile("(\\d+)/Day");

    private TraitGrammar() {}

    private static Known plain(String name, String text, String kind) {
        return new Known(TRAIT, name, text, m -> JSON.stringNode(kind));
    }

    private static Known charge(String howFar, String how, String speed) {
        return new Known(BONUS_ACTION, "Charge", "The @ moves up to " + howFar + " straight toward an enemy it can " + how + "\\.",
                m -> of(TraitsReader.CHARGE).put(TraitsReader.SPEED, speed));
    }

    private static Known teleport(String section, String whom) {
        return new Known(section, "Teleport", "The @ teleports " + whom + "up to (\\d+) feet to an unoccupied space (?:it|the @) can see\\.",
                m -> of(TraitsReader.TELEPORT).put(TraitsReader.RANGE_FT, Integer.parseInt(m.group(1))));
    }

    private static ObjectNode of(String kind) {
        return JSON.objectNode().put(TraitsReader.KIND, kind);
    }

    private static ObjectNode parry(Matcher m) {
        return of(TraitsReader.PARRY).put(TraitsReader.AC_BONUS, Integer.parseInt(m.group(1)));
    }

    /** What the file holds for the row; empty for one whose name is none of a trait the engine plays. */
    static Optional<JsonNode> read(String slug, Row row) {
        List<Known> ofThatName = KNOWN.stream()
                .filter(known -> known.section().equals(row.section()) && row.name().matches(known.name())).toList();
        if (ofThatName.isEmpty()) {
            return Optional.empty();
        }
        String monster = EffectGrammar.namesOf(slug);
        for (Known known : ofThatName) {
            Matcher m = Pattern.compile(known.text().replace("@", monster)).matcher(row.text());
            if (m.matches()) {
                JsonNode kind = known.kind().apply(m);
                return Optional.of(switch (kind.path(TraitsReader.KIND).asString("")) {
                    case TraitsReader.LEGENDARY_RESISTANCE -> withUses(slug, row, (ObjectNode) kind);
                    case TraitsReader.DAMAGE_AURA -> withTheSeedsDamage(slug, row, m, kind);
                    default -> kind;
                });
            }
        }
        throw new IllegalStateException("the text of " + slug + " / " + row.name() + " is not the one the engine plays: " + row.text());
    }

    private static ObjectNode damageAura(Matcher m) {
        ObjectNode aura = of(TraitsReader.DAMAGE_AURA).put(TraitsReader.RADIUS_FT, Integer.parseInt(m.group(1)))
                .put(SaveActionsReader.AURA, (m.group(4) == null ? Aura.ALWAYS : Aura.UNLESS_INCAPACITATED).code());
        if (m.group(5) != null) {
            aura.putArray(EffectsReader.UNREAD).add("burning");
        }
        return aura;
    }

    /** The service takes the damage from the seed's columns, so they have to say what the text says. */
    private static JsonNode withTheSeedsDamage(String slug, Row row, Matcher m, JsonNode kind) {
        if (!row.damage().equals(List.of(new Damage(Integer.parseInt(m.group(2)), m.group(3))))) {
            throw new IllegalStateException("the seed's damage of " + slug + " / " + row.name() + " is not that of its text: " + row.damage());
        }
        return kind;
    }

    private static JsonNode withUses(String slug, Row row, ObjectNode kind) {
        Matcher aDay = A_DAY.matcher(row.usage() == null ? "" : row.usage());
        if (!aDay.matches()) {
            throw new IllegalStateException("cannot read how often a day " + slug + " can use " + row.name() + ": " + row.usage());
        }
        return kind.put(TraitsReader.USES, Integer.parseInt(aDay.group(1)));
    }
}
