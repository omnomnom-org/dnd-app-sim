package org.omnomnom.dnd.sim.adapter.out.content;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Move;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Row;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Trait;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import tools.jackson.databind.JsonNode;

/**
 * Reads what the mechanics file says of a row that is not an attack: the kind of the row, as a word, or as the {@code kind}
 * of an object that says what else there is to know of it:
 *
 * <ul>
 *   <li>{@code legendary-resistance} with {@code uses}, how many a day;
 *   <li>{@code absorption} with {@code type}, the damage it absorbs;
 *   <li>{@code parry} with {@code acBonus}, and for a Riposte {@code counter}, the attack it answers with;
 *   <li>{@code charge} with {@code speed}, {@code half} or {@code full};
 *   <li>{@code rampage} with {@code attack}, the one it ends in;
 *   <li>{@code teleport} with {@code rangeFt}.
 * </ul>
 *
 * <p>The engine plays these and every row whose word is the code of a {@link Trait.Plain}. So nothing is defaulted: an
 * object of another kind, or with other properties than its kind has, is an error that names the monster and the row.
 */
final class TraitsReader {

    static final String KIND = "kind";
    static final String LEGENDARY_RESISTANCE = "legendary-resistance";
    static final String USES = "uses";
    static final String ABSORPTION = "absorption";
    static final String TYPE = "type";
    static final String PARRY = "parry";
    static final String AC_BONUS = "acBonus";
    static final String COUNTER = "counter";
    static final String CHARGE = "charge";
    static final String SPEED = "speed";
    static final String HALF = "half";
    static final String FULL = "full";
    static final String RAMPAGE = "rampage";
    static final String ATTACK = "attack";
    static final String TELEPORT = "teleport";
    static final String RANGE_FT = "rangeFt";

    private final String where;
    private final JsonNode row;

    private TraitsReader(String where, JsonNode row) {
        this.where = where;
        this.row = row;
    }

    /**
     * One row.
     *
     * @param section the section it stands in, in the gap vocabulary
     */
    static Row row(String monster, String section, String name, JsonNode value) {
        TraitsReader reader = new TraitsReader(monster + " / " + name + " in " + MonsterMechanicsFile.RESOURCE, value);
        if (value.isString()) {
            String kind = value.stringValue();
            return new Row(section, name, kind, plain(kind).orElse(null));
        }
        return new Row(section, name, reader.text(KIND), reader.trait());
    }

    private static Optional<Trait> plain(String kind) {
        return Arrays.stream(Trait.Plain.values()).filter(trait -> trait.code().equals(kind)).map(Trait.class::cast).findFirst();
    }

    private Trait trait() {
        return switch (text(KIND)) {
            case LEGENDARY_RESISTANCE -> {
                has(USES);
                yield new Trait.LegendaryResistance(number(USES));
            }
            case ABSORPTION -> {
                has(TYPE);
                yield new Trait.Absorption(DamageType.fromCode(text(TYPE)));
            }
            case PARRY -> {
                boolean riposte = row.has(COUNTER);
                if (riposte) {
                    has(AC_BONUS, COUNTER);
                } else {
                    has(AC_BONUS);
                }
                yield new Trait.Parry(number(AC_BONUS), riposte ? text(COUNTER) : null);
            }
            case CHARGE -> {
                has(SPEED);
                yield new Move.Charge(isHalf());
            }
            case RAMPAGE -> {
                has(ATTACK);
                yield new Move.Rampage(text(ATTACK));
            }
            case TELEPORT -> {
                has(RANGE_FT);
                yield new Move.Teleport(number(RANGE_FT));
            }
            default -> throw wrong(KIND);
        };
    }

    private boolean isHalf() {
        return switch (text(SPEED)) {
            case HALF -> true;
            case FULL -> false;
            default -> throw wrong(SPEED);
        };
    }

    /** The row has its kind and exactly these properties. */
    private void has(String... properties) {
        Set<String> found = Set.copyOf(row.propertyNames());
        if (found.size() != properties.length + 1 || !found.containsAll(List.of(properties))) {
            throw new IllegalStateException(where + " has properties that its kind does not have, or lacks one that it has: " + row);
        }
    }

    private String text(String property) {
        JsonNode value = row.path(property);
        if (!value.isString() || value.stringValue().isBlank()) {
            throw wrong(property);
        }
        return value.stringValue();
    }

    /** A whole number above zero. */
    private int number(String property) {
        JsonNode value = row.path(property);
        if (!value.isIntegralNumber() || !value.canConvertToInt() || value.intValue() <= 0) {
            throw wrong(property);
        }
        return value.intValue();
    }

    private IllegalStateException wrong(String property) {
        return new IllegalStateException(where + " has " + property + " " + row.path(property));
    }
}
