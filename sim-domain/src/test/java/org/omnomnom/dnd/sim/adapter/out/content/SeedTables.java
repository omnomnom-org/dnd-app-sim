package org.omnomnom.dnd.sim.adapter.out.content;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;

/**
 * The seed's class tables read with SQL of their own, so that a test can hold a compiled hero to them without going
 * through the reading that compiled it. It stands in the package of the content adapter because the seed database is
 * built there and nowhere else.
 */
public final class SeedTables implements AutoCloseable {

    /** One slot level of a class at a class level. */
    public record Slots(int spellLevel, int count) {}

    /** A feature of a class that its class (no subclass) grants at a level. */
    public record Feature(String name, int level, String description) {}

    private static final String OF_CLASS = "classID = (SELECT classID FROM Class WHERE classSlug = ?)";

    private final Connection connection;

    private SeedTables(Connection connection) {
        this.connection = connection;
    }

    public static SeedTables open() {
        return new SeedTables(SeedDatabase.open());
    }

    public int hitDie(String classSlug) {
        return only(query("SELECT classHitDieSides FROM Class WHERE classSlug = ?", row -> row.getInt(1), classSlug), classSlug);
    }

    public int proficiencyBonus(int level) {
        return only(query("SELECT proficiencyBonus FROM CharacterLevel WHERE level = ?", row -> row.getInt(1), level),
                "level " + level);
    }

    /** A number of the class table; 0 where the class has no such column or the cell holds no number. */
    public int column(String classSlug, int level, String columnKey) {
        String sql = "SELECT columnValue FROM ClassLevelValue WHERE " + OF_CLASS + " AND level = ? AND columnKey = ?";
        List<String> cells = query(sql, row -> row.getString(1), classSlug, level, columnKey);
        if (cells.isEmpty() || cells.get(0).isEmpty() || !cells.get(0).chars().allMatch(Character::isDigit)) {
            return 0;
        }
        return Integer.parseInt(cells.get(0));
    }

    public List<Slots> spellSlots(String classSlug, int level) {
        String sql = "SELECT spellLevel, slots FROM ClassSpellSlot WHERE " + OF_CLASS
                + " AND level = ? AND slots > 0 ORDER BY spellLevel";
        return query(sql, row -> new Slots(row.getInt(1), row.getInt(2)), classSlug, level);
    }

    /** The level of a feature, by its slug; empty if the seed has no such feature. */
    public OptionalInt featureLevel(String featureSlug) {
        List<Integer> levels = query("SELECT level FROM ClassFeature WHERE featureSlug = ?", row -> row.getInt(1), featureSlug);
        return levels.isEmpty() ? OptionalInt.empty() : OptionalInt.of(levels.get(0));
    }

    /** The features a class grants to every one of its heroes, whatever the subclass. */
    public List<Feature> classFeatures(String classSlug) {
        String sql = "SELECT featureName, level, featureDescription FROM ClassFeature WHERE " + OF_CLASS + " AND subclassID IS NULL";
        return query(sql, row -> new Feature(row.getString(1), row.getInt(2), row.getString(3)), classSlug);
    }

    @Override
    public void close() {
        try {
            connection.close();
        } catch (SQLException e) {
            throw new IllegalStateException("failed to close the seed database", e);
        }
    }

    @FunctionalInterface
    private interface Row<T> {
        T read(ResultSet row) throws SQLException;
    }

    private static <T> T only(List<T> rows, String what) {
        if (rows.size() != 1) {
            throw new IllegalStateException("expected one row of the seed for " + what + ", got " + rows.size());
        }
        return rows.get(0);
    }

    private <T> List<T> query(String sql, Row<T> mapper, Object... parameters) {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int i = 0; i < parameters.length; i++) {
                statement.setObject(i + 1, parameters[i]);
            }
            try (ResultSet rows = statement.executeQuery()) {
                List<T> out = new ArrayList<>();
                while (rows.next()) {
                    out.add(mapper.read(rows));
                }
                return out;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("failed to read the seed database: " + sql, e);
        }
    }
}
