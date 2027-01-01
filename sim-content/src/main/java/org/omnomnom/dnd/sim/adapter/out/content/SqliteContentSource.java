package org.omnomnom.dnd.sim.adapter.out.content;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.Mastery;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.BuildProgression;
import org.omnomnom.dnd.sim.domain.content.ClassInfo;
import org.omnomnom.dnd.sim.domain.content.ClassTraining;
import org.omnomnom.dnd.sim.domain.content.ContentIds;
import org.omnomnom.dnd.sim.domain.content.ContentSource;
import org.omnomnom.dnd.sim.domain.content.FeatureFidelity;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.SpellCounts;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponProperty;
import org.omnomnom.dnd.sim.domain.content.item.MagicItem;
import org.omnomnom.dnd.sim.domain.content.spell.SpellEntry;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Size;

/**
 * A {@link ContentSource} backed by the SRD seed database, built in memory from the SQL bundled with the service. The
 * queries are ported from {@code sim/src/content/load-db.ts}; each monster also carries the transcription of its prose
 * from the bundled mechanics file ({@link MonsterMechanicsFile}). Access is serialized (one JDBC connection), which is
 * fine because catalogs are built once at startup; callers should {@link #close()} the source afterwards to release
 * the database.
 */
public final class SqliteContentSource implements ContentSource, AutoCloseable {

    private static final Map<String, WeaponProperty> PROPERTY_BY_NAME = Map.of(
            "Finesse", WeaponProperty.FINESSE,
            "Heavy", WeaponProperty.HEAVY,
            "Light", WeaponProperty.LIGHT,
            "Two-Handed", WeaponProperty.TWO_HANDED,
            "Versatile", WeaponProperty.VERSATILE,
            "Thrown", WeaponProperty.THROWN,
            "Ammunition", WeaponProperty.AMMUNITION,
            "Loading", WeaponProperty.LOADING,
            "Reach", WeaponProperty.REACH,
            "Range", WeaponProperty.RANGE);

    private static final Map<String, Set<ArmorInfo.Category>> ARMOR_CATEGORIES_BY_TEXT = Map.of(
            "light armor", Set.of(ArmorInfo.Category.LIGHT),
            "medium armor", Set.of(ArmorInfo.Category.MEDIUM),
            "heavy armor", Set.of(ArmorInfo.Category.HEAVY),
            "shields", Set.of(ArmorInfo.Category.SHIELD));

    private static final Map<String, WeaponInfo.Category> WEAPON_CATEGORY_BY_TEXT = Map.of(
            "simple weapons", WeaponInfo.Category.SIMPLE,
            "martial weapons", WeaponInfo.Category.MARTIAL);

    private static final String ASI_FEATURE = "Ability Score Improvement";
    private static final String ASI_AGAIN = "You gain this feature again at";

    private final Connection conn;
    private List<FeatureFidelity> featureFidelity;
    private List<MagicItem> items;
    private List<SpellEntry> spells;

    private SqliteContentSource(Connection conn) {
        this.conn = conn;
    }

    /** Builds the seed database (a few hundred milliseconds) and returns a source reading from it. */
    public static SqliteContentSource open() {
        return new SqliteContentSource(SeedDatabase.open());
    }

    @Override
    public synchronized void close() {
        try {
            conn.close();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- helpers -------------------------------------------------------------------------------

    private static Integer nullableInt(ResultSet rs, String column) throws SQLException {
        int v = rs.getInt(column);
        return rs.wasNull() ? null : v;
    }

    @FunctionalInterface
    private interface RowMapper<T> {
        T map(ResultSet rs) throws SQLException;
    }

    private <T> List<T> query(String sql, RowMapper<T> mapper, Object... params) {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<T> out = new ArrayList<>();
                while (rs.next()) {
                    out.add(mapper.map(rs));
                }
                return out;
            }
        } catch (SQLException e) {
            throw new IllegalStateException("seed query failed: " + sql, e);
        }
    }

    private <T> T queryOne(String sql, String what, RowMapper<T> mapper, Object... params) {
        List<T> rows = query(sql, mapper, params);
        if (rows.isEmpty()) {
            throw new IllegalArgumentException(what);
        }
        return rows.get(0);
    }

    // ---- monsters ------------------------------------------------------------------------------

    @Override
    public synchronized List<MonsterSource> monsterSources() {
        record Head(int id, MonsterSource.MonsterRow row) {}
        List<Head> heads = query(
                """
                SELECT m.monsterID, m.monsterSlug, m.monsterName, m.monsterAc, m.monsterHpAvg,
                       m.monsterStr, m.monsterDex, m.monsterCon, m.monsterInt, m.monsterWis, m.monsterCha, m.crValue,
                       t.creatureTypeName
                FROM Monster m LEFT JOIN CreatureType t USING (creatureTypeID)
                WHERE m.active = 1 ORDER BY m.monsterSlug""",
                rs -> new Head(
                        rs.getInt("monsterID"),
                        new MonsterSource.MonsterRow(
                                rs.getString("monsterSlug"), rs.getString("monsterName"), rs.getInt("monsterAc"),
                                rs.getInt("monsterHpAvg"), rs.getInt("monsterStr"), rs.getInt("monsterDex"),
                                rs.getInt("monsterCon"), rs.getInt("monsterInt"), rs.getInt("monsterWis"),
                                rs.getInt("monsterCha"), rs.getDouble("crValue"), rs.getString("creatureTypeName"))));

        Map<String, MonsterMechanics> mechanics = MonsterMechanicsFile.load();
        List<MonsterSource> out = new ArrayList<>(heads.size());
        for (Head h : heads) {
            var actions = query(
                    """
                    SELECT monsterActionID, actionSection, actionName, attackKind, attackBonus,
                           attackReachFt, attackRangeFt, attackRangeLongFt,
                           saveAbilityID, saveDc, actionRechargeMin, actionUsesPerDay
                    FROM MonsterAction WHERE monsterID = ? ORDER BY sortOrder""",
                    rs -> new MonsterSource.ActionRow(
                            rs.getInt("monsterActionID"), rs.getString("actionSection"), rs.getString("actionName"),
                            rs.getString("attackKind"), nullableInt(rs, "attackBonus"), nullableInt(rs, "attackReachFt"),
                            nullableInt(rs, "attackRangeFt"), nullableInt(rs, "attackRangeLongFt"),
                            nullableInt(rs, "saveAbilityID"), nullableInt(rs, "saveDc"),
                            nullableInt(rs, "actionRechargeMin"), nullableInt(rs, "actionUsesPerDay")),
                    h.id());
            var damage = query(
                    """
                    SELECT d.monsterActionID, d.damageIndex, d.damageDiceCount, d.damageDiceSides,
                           d.damageBonus, d.damageAvg, d.damageTypeID
                    FROM MonsterActionDamage d JOIN MonsterAction a USING (monsterActionID)
                    WHERE a.monsterID = ?""",
                    rs -> new MonsterSource.DamageRow(
                            rs.getInt("monsterActionID"), rs.getInt("damageIndex"), nullableInt(rs, "damageDiceCount"),
                            nullableInt(rs, "damageDiceSides"), nullableInt(rs, "damageBonus"), rs.getInt("damageAvg"),
                            rs.getInt("damageTypeID")),
                    h.id());
            var saves = query("SELECT abilityID, saveBonus FROM MonsterSave WHERE monsterID = ?",
                    rs -> new MonsterSource.SaveRow(rs.getInt("abilityID"), rs.getInt("saveBonus")), h.id());
            var defenses = query(
                    "SELECT defenseKind, damageTypeID, conditionID, defenseNote FROM MonsterDefense WHERE monsterID = ?",
                    rs -> new MonsterSource.DefenseRow(
                            rs.getString("defenseKind"), nullableInt(rs, "damageTypeID"), nullableInt(rs, "conditionID"),
                            rs.getString("defenseNote")),
                    h.id());
            var speeds = query("SELECT speedMode, speedFt FROM MonsterSpeed WHERE monsterID = ?",
                    rs -> new MonsterSource.SpeedRow(rs.getString("speedMode"), rs.getInt("speedFt")), h.id());
            var sizes = query("SELECT c.sizeName FROM MonsterSize s JOIN CreatureSize c USING (sizeID) WHERE s.monsterID = ?",
                    rs -> Size.fromCode(rs.getString("sizeName").toLowerCase(Locale.ROOT)), h.id());
            MonsterMechanics transcribed = mechanics.get(h.row().monsterSlug());
            if (transcribed == null) {
                // The file is generated from these same seeds; a monster missing from it means it was not regenerated.
                throw new IllegalStateException("no entry for " + h.row().monsterSlug() + " in " + MonsterMechanicsFile.RESOURCE
                        + " (run ./gradlew :sim-content:generateMonsterMechanics)");
            }
            out.add(new MonsterSource(h.row(), actions, damage, saves, defenses, speeds, sizes, transcribed));
        }
        return out;
    }

    // ---- equipment and classes -----------------------------------------------------------------

    @Override
    public synchronized List<WeaponInfo> weapons() {
        return query("SELECT e.equipmentName n FROM Weapon w JOIN Equipment e USING (equipmentID) ORDER BY e.equipmentName",
                rs -> rs.getString("n")).stream()
                .map(this::weapon)
                .toList();
    }

    @Override
    public synchronized WeaponInfo weapon(String name) {
        record Row(String name, String category, String range, int dc, int ds, int dt, Integer vc, Integer vs, Integer rn, Integer rl,
                String mastery) {}
        Row w = queryOne(
                """
                SELECT e.equipmentName n, w.weaponCategory c, w.weaponRange r, w.damageDiceCount dc,
                       w.damageDiceSides ds, w.damageTypeID dt, w.versatileDiceCount vc,
                       w.versatileDiceSides vs, w.rangeNormalFt rn, w.rangeLongFt rl, m.masteryName m
                FROM Weapon w JOIN Equipment e USING (equipmentID) JOIN WeaponMastery m USING (masteryID)
                WHERE e.equipmentName = ?""",
                "weapon not found: " + name,
                rs -> new Row(rs.getString("n"), rs.getString("c"), rs.getString("r"), rs.getInt("dc"), rs.getInt("ds"),
                        rs.getInt("dt"), nullableInt(rs, "vc"), nullableInt(rs, "vs"), nullableInt(rs, "rn"),
                        nullableInt(rs, "rl"), rs.getString("m")),
                name);
        List<String> propNames = query(
                """
                SELECT p.weaponPropertyName n FROM WeaponPropertyLink l
                JOIN WeaponProperty p USING (weaponPropertyID)
                JOIN Equipment e ON e.equipmentID = l.equipmentID WHERE e.equipmentName = ?""",
                rs -> rs.getString("n"), name);
        Set<WeaponProperty> props = EnumSet.noneOf(WeaponProperty.class);
        for (String p : propNames) {
            WeaponProperty mapped = PROPERTY_BY_NAME.get(p);
            if (mapped != null) {
                props.add(mapped);
            }
        }
        return new WeaponInfo(
                w.name(),
                w.category().equals("simple") ? WeaponInfo.Category.SIMPLE : WeaponInfo.Category.MARTIAL,
                w.range().equals("melee") ? AttackKind.MELEE : AttackKind.RANGED,
                w.dc(), w.ds(), ContentIds.damageTypeById(w.dt()), props, w.vc(), w.vs(), w.rn(), w.rl(),
                Mastery.valueOf(w.mastery().toUpperCase(Locale.ROOT)));
    }

    @Override
    public synchronized ArmorInfo armor(String name) {
        return queryOne(
                """
                SELECT e.equipmentName n, ar.armorCategory c, ar.armorBaseAc b, ar.armorAddsDex ad, ar.armorDexCap dc,
                       ar.armorStrengthReq sr, e.costCp cp
                FROM Armor ar JOIN Equipment e USING (equipmentID) WHERE e.equipmentName = ?""",
                "armor not found: " + name,
                rs -> new ArmorInfo(
                        rs.getString("n"),
                        ArmorInfo.Category.valueOf(rs.getString("c").toUpperCase(Locale.ROOT)),
                        rs.getInt("b"), rs.getInt("ad") == 1, nullableInt(rs, "dc"), nullableInt(rs, "sr"), priceCp(rs, name)),
                name);
    }

    /** An armor's price in copper pieces. The seed lists one for every armor; an armor without one is refused. */
    private static int priceCp(ResultSet rs, String name) throws SQLException {
        Integer cp = nullableInt(rs, "cp");
        if (cp == null) {
            throw new IllegalStateException("seed, armor " + name + ": no price");
        }
        return cp;
    }

    @Override
    public synchronized ClassInfo classInfo(String slug) {
        record Head(int id, int hitDie) {}
        Head c = queryOne("SELECT classID, classHitDieSides h FROM Class WHERE classSlug = ?", "class not found: " + slug,
                rs -> new Head(rs.getInt("classID"), rs.getInt("h")), slug);
        List<Ability> saves = query("SELECT abilityID FROM ClassSavingThrow WHERE classID = ?",
                rs -> ContentIds.abilityById(rs.getInt("abilityID")), c.id());
        Map<String, Integer> featureLevels = new HashMap<>();
        query("SELECT featureSlug g, level l FROM ClassFeature WHERE classID = ?",
                rs -> featureLevels.put(rs.getString("g"), rs.getInt("l")), c.id());
        return new ClassInfo(slug, c.hitDie(), saves, featLevels(c.id(), slug), training(c.id(), slug), featureLevels);
    }

    /**
     * What a class may wear and wield, from the seed's proficiency rows. An armor row names a category ("Light Armor",
     * "Shields"); a weapon row names a category ("Simple Weapons") or a weapon ("Rapiers", "Hand crossbows").
     */
    private ClassTraining training(int classId, String slug) {
        record Row(String kind, String text) {}
        String sql = "SELECT proficiencyKind k, proficiencyText t FROM ClassProficiency WHERE classID = ? AND proficiencyKind <> 'tool'";
        List<Row> rows = query(sql, rs -> new Row(rs.getString("k"), rs.getString("t")), classId);
        Map<String, String> weaponNames = new HashMap<>();
        query("SELECT e.equipmentName n FROM Weapon w JOIN Equipment e USING (equipmentID)", rs -> rs.getString("n"))
                .forEach(name -> weaponNames.put(name.toLowerCase(Locale.ROOT), name));

        Set<ArmorInfo.Category> armor = EnumSet.noneOf(ArmorInfo.Category.class);
        Set<WeaponInfo.Category> categories = EnumSet.noneOf(WeaponInfo.Category.class);
        Set<String> weapons = new HashSet<>();
        for (Row row : rows) {
            String text = row.text().toLowerCase(Locale.ROOT);
            if (row.kind().equals("armor")) {
                armor.addAll(armorCategories(slug, text));
                continue;
            }
            WeaponInfo.Category category = WEAPON_CATEGORY_BY_TEXT.get(text);
            String weapon = weaponNamed(text, weaponNames);
            if (category != null) {
                categories.add(category);
            } else if (weapon != null) {
                weapons.add(weapon);
            } else {
                throw unreadable(slug, "unknown weapon proficiency '" + row.text() + "'");
            }
        }
        return new ClassTraining(armor, categories, weapons);
    }

    private static Set<ArmorInfo.Category> armorCategories(String slug, String text) {
        Set<ArmorInfo.Category> categories = ARMOR_CATEGORIES_BY_TEXT.get(text);
        if (categories == null) {
            throw unreadable(slug, "unknown armor training '" + text + "'");
        }
        return categories;
    }

    /** The seed's name of the weapon a proficiency text names in the singular or the plural, or null if it names none. */
    private static String weaponNamed(String text, Map<String, String> weaponNames) {
        String exact = weaponNames.get(text);
        if (exact != null || !text.endsWith("s")) {
            return exact;
        }
        return weaponNames.get(text.substring(0, text.length() - 1));
    }

    /**
     * The levels at which a class grants a feat. The seed has one "Ability Score Improvement" row a class, at the
     * first such level, whose text ends "You gain this feature again at Fighter levels 6, 8, 12, 14, and 16.", and one
     * "Epic Boon" row. Text in any other form is refused rather than guessed at.
     */
    private List<Integer> featLevels(int classId, String slug) {
        record Row(int level, String text) {}
        String sql = "SELECT level l, featureDescription d FROM ClassFeature WHERE classID = ? AND subclassID IS NULL AND featureName = ?";
        RowMapper<Row> mapper = rs -> new Row(rs.getInt("l"), rs.getString("d"));
        List<Row> improvements = query(sql, mapper, classId, ASI_FEATURE);
        List<Row> boons = query(sql, mapper, classId, "Epic Boon");
        if (improvements.size() != 1 || boons.size() != 1) {
            throw unreadable(slug, "expected one '" + ASI_FEATURE + "' row and one 'Epic Boon' row");
        }
        Row first = improvements.get(0);
        int again = first.text().indexOf(ASI_AGAIN);
        if (again < 0) {
            throw unreadable(slug, "the '" + ASI_FEATURE + "' text does not say when the feature is gained again");
        }
        List<Integer> levels = new ArrayList<>();
        levels.add(first.level());
        levels.addAll(wholeNumbersIn(first.text().substring(again + ASI_AGAIN.length())));
        levels.add(boons.get(0).level());
        for (int i = 1; i < levels.size(); i++) {
            if (levels.get(i) <= levels.get(i - 1) || levels.get(i) > 20) {
                throw unreadable(slug, "feat levels out of order: " + levels);
            }
        }
        return levels;
    }

    private static IllegalStateException unreadable(String slug, String problem) {
        return new IllegalStateException("seed, class " + slug + ": " + problem);
    }

    /** Every run of digits in a text, as numbers, in order. */
    private static List<Integer> wholeNumbersIn(String text) {
        List<Integer> out = new ArrayList<>();
        int i = 0;
        while (i < text.length()) {
            if (!Character.isDigit(text.charAt(i))) {
                i++;
                continue;
            }
            int end = i;
            while (end < text.length() && Character.isDigit(text.charAt(end))) {
                end++;
            }
            out.add(Integer.parseInt(text.substring(i, end)));
            i = end;
        }
        return out;
    }

    /** One {@code ClassLevelValue} cell as text, or null. */
    private String classValue(String slug, int level, String key) {
        List<String> v = query(
                """
                SELECT columnValue v FROM ClassLevelValue
                WHERE classID = (SELECT classID FROM Class WHERE classSlug = ?) AND level = ? AND columnKey = ?""",
                rs -> rs.getString("v"), slug, level, key);
        return v.isEmpty() ? null : v.get(0);
    }

    /** A table cell as a number; a non-numeric cell counts as zero (upstream's Number() would yield NaN). */
    private static int numberOrZero(String cell) {
        if (cell == null || cell.isEmpty()) {
            return 0;
        }
        try {
            return (int) Double.parseDouble(cell);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** Extra Attack count by class and level (SRD): martials get one at 5, Fighter more. */
    private static int extraAttacksFor(String slug, int level) {
        if (!List.of("fighter", "barbarian", "monk", "paladin", "ranger").contains(slug)) {
            return 0;
        }
        if (slug.equals("fighter")) {
            if (level >= 20) return 3;
            if (level >= 11) return 2;
            if (level >= 5) return 1;
            return 0;
        }
        return level >= 5 ? 1 : 0;
    }

    @Override
    public synchronized BuildProgression progression(String slug, int level) {
        int rageUses = 0;
        int rageDamage = 0;
        int sneakDice = 0;
        if (slug.equals("barbarian")) {
            String uses = classValue(slug, level, "rageCount");
            String dmg = classValue(slug, level, "rageDamageBonus");
            rageUses = numberOrZero(uses);
            rageDamage = numberOrZero(dmg);
        }
        if (slug.equals("rogue")) {
            String sa = classValue(slug, level, "sneakAttack"); // for example "2d6"
            if (sa != null && !sa.isEmpty()) {
                try {
                    sneakDice = Integer.parseInt(sa.split("d")[0]);
                } catch (NumberFormatException ignored) {
                    // not a dice expression: leave at zero, as upstream does for NaN
                }
            }
        }
        int wildShapeUses = numberOrZero(classValue(slug, level, "wildShapeUses"));
        int unarmoredMovementFt = numberOrZero(classValue(slug, level, "unarmoredMovementBonus"));
        int favoredEnemyUses = numberOrZero(classValue(slug, level, "favoredEnemies"));
        return new BuildProgression(
                rageUses, rageDamage, sneakDice, extraAttacksFor(slug, level), martialArtsDie(slug, level), wildShapeUses,
                unarmoredMovementFt, favoredEnemyUses);
    }

    /** The faces of the Martial Arts die in the monk's table ("d8" is 8); 0 for a class whose table has no such column. */
    private int martialArtsDie(String slug, int level) {
        String cell = classValue(slug, level, "martialArtsDie");
        if (cell == null) {
            return 0;
        }
        if (!cell.startsWith("d") || cell.length() < 2 || !cell.substring(1).chars().allMatch(Character::isDigit)) {
            throw unreadable(slug, "Martial Arts die '" + cell + "' at level " + level);
        }
        return Integer.parseInt(cell.substring(1));
    }

    @Override
    public synchronized List<SpellcastingSpec.Slot> spellSlots(String slug, int level) {
        return query(
                """
                SELECT spellLevel, slots FROM ClassSpellSlot
                WHERE classID = (SELECT classID FROM Class WHERE classSlug = ?) AND level = ? AND slots > 0
                ORDER BY spellLevel""",
                rs -> new SpellcastingSpec.Slot(rs.getInt("spellLevel"), rs.getInt("slots")), slug, level);
    }

    @Override
    public synchronized Set<String> spellList(String slug) {
        return Set.copyOf(query(
                """
                SELECT s.spellSlug g FROM SpellClass sc JOIN Spell s USING (spellID)
                WHERE sc.classID = (SELECT classID FROM Class WHERE classSlug = ?)""",
                rs -> rs.getString("g"), slug));
    }

    /** Read once: the rules of every class at every level keep these entries, so a fresh read for each would be kept too. */
    @Override
    public synchronized List<SpellEntry> spells() {
        if (spells == null) {
            spells = readSpells();
        }
        return spells;
    }

    private List<SpellEntry> readSpells() {
        record Row(String slug, String name, int level, String classSlug) {}
        List<Row> rows = query(
                """
                SELECT s.spellSlug g, s.spellName n, s.spellLevel l, c.classSlug c
                FROM Spell s
                LEFT JOIN SpellClass sc ON sc.spellID = s.spellID
                LEFT JOIN Class c ON c.classID = sc.classID
                ORDER BY s.spellLevel, s.spellSlug""",
                rs -> new Row(rs.getString("g"), rs.getString("n"), rs.getInt("l"), rs.getString("c")));
        Map<String, Set<String>> classes = new LinkedHashMap<>();
        Map<String, Row> heads = new LinkedHashMap<>();
        for (Row row : rows) {
            heads.put(row.slug(), row);
            Set<String> of = classes.computeIfAbsent(row.slug(), slug -> new HashSet<>());
            if (row.classSlug() != null) {
                of.add(row.classSlug());
            }
        }
        Map<String, SpellFidelityFile.Fidelity> fidelity = SpellFidelityFile.load();
        SpellFidelityFile.Fidelity unwritten =
                new SpellFidelityFile.Fidelity(SpellGrade.NOT_PLAYED, SpellEntry.NOT_PLAYED_TEXT);
        List<SpellEntry> out = new ArrayList<>(heads.size());
        for (Row head : heads.values()) {
            SpellFidelityFile.Fidelity written = fidelity.getOrDefault(head.slug(), unwritten);
            out.add(new SpellEntry(head.slug(), head.name(), head.level(), classes.get(head.slug()), written.grade(),
                    written.text()));
        }
        Set<String> unknown = new HashSet<>(fidelity.keySet());
        unknown.removeAll(heads.keySet());
        if (!unknown.isEmpty()) {
            throw new IllegalStateException(SpellFidelityFile.RESOURCE + " grades spells the seed does not have: " + unknown);
        }
        return List.copyOf(out);
    }

    @Override
    public synchronized List<FeatureFidelity> featureFidelity() {
        if (featureFidelity == null) {
            featureFidelity = FeatureFidelityFile.load();
        }
        return featureFidelity;
    }

    @Override
    public synchronized List<MagicItem> items() {
        if (items == null) {
            items = ItemMechanicsFile.load();
        }
        return items;
    }

    @Override
    public synchronized SpellCounts spellCounts(String slug, int level) {
        return new SpellCounts(
                numberOrZero(classValue(slug, level, "cantripsKnown")),
                numberOrZero(classValue(slug, level, "preparedSpells")));
    }

    @Override
    public synchronized String featureText(String featureSlug) {
        return queryOne("SELECT featureDescription d FROM ClassFeature WHERE featureSlug = ?", "feature not found: " + featureSlug,
                rs -> rs.getString("d"), featureSlug);
    }

    @Override
    public synchronized Map<Double, Integer> xpByChallengeRating() {
        Map<Double, Integer> out = new LinkedHashMap<>();
        query("SELECT crValue, xp FROM ChallengeRating", rs -> out.put(rs.getDouble("crValue"), rs.getInt("xp")));
        return out;
    }
}
