package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.spell.DamageScaling;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog.Casting;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog.Played;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * The damage spells of level 4 and up that a hero may cast, held to the words of the seed's spells: every number of a row stands in
 * the text of the spell, or in its level, range and casting time. What a monster is played with of the same spell is the same.
 */
class HighLevelDamageSpellsOfTheSeedTest {

    private static final int CASTER_LEVEL = 17;

    /**
     * @param first the dice of the damage in the spell's own slot and two slots higher, with its type, as {@code "10d4 ACID|14d4 ACID"}
     * @param second the same for the second kind of damage, or empty
     * @param words the words of the seed that say it, separated by {@code |}
     */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "vitriolic-sphere; 4; 150 feet; DEX; HALF; 10d4 ACID|14d4 ACID; ''; 20-foot-radius Sphere|takes 10d4 Acid damage|another 5d4 Acid damage"
                + " at the end of its next turn|increases by 2d4 for each spell slot level above 4|half the initial damage only",
        "blight; 4; 30 feet; CON; HALF; 8d8 NECROTIC|10d8 NECROTIC; ''; A creature that you can see|taking 8d8 Necrotic damage|half as much"
                + "|A Plant creature automatically fails the save|increases by 1d8 for each spell slot level above 4",
        "ice-storm; 4; 300 feet; DEX; HALF; 2d10 BLUDGEONING|4d10 BLUDGEONING; 4d6 COLD|4d6 COLD; 20-foot-radius, 40-foot-high Cylinder"
                + "|2d10 Bludgeoning damage and 4d6 Cold damage|half as much|Bludgeoning damage increases by 1d10 for each spell slot level above 4",
        "cone-of-cold; 5; Self; CON; HALF; 8d8 COLD|10d8 COLD; ''; 60-foot Cone|taking 8d8 Cold damage|half as much"
                + "|increases by 1d8 for each spell slot level above 5",
        "flame-strike; 5; 60 feet; DEX; HALF; 5d6 FIRE|7d6 FIRE; 5d6 RADIANT|7d6 RADIANT; 10-foot-radius|taking 5d6 Fire damage and 5d6"
                + " Radiant damage|half as much|Radiant damage increase by 1d6 for each spell slot level above 5",
        "chain-lightning; 6; 150 feet; DEX; HALF; 10d8 LIGHTNING|10d8 LIGHTNING; ''; three other targets|within 30 feet of the first target"
                + "|taking 10d8 Lightning damage|half as much|One additional bolt leaps from the first target to another target for each spell slot"
                + " level above 6",
        "disintegrate; 6; 60 feet; DEX; NONE; 10d6+40 FORCE|16d6+40 FORCE; ''; a target you can see|the target takes 10d6 + 40 Force damage"
                + "|increases by 3d6 for each spell slot level above 6",
        "circle-of-death; 6; 150 feet; CON; HALF; 8d8 NECROTIC|12d8 NECROTIC; ''; 60-foot-radius Sphere|taking 8d8 Necrotic damage|half as much"
                + "|increases by 2d8 for each spell slot level above 6",
        "harm; 6; 60 feet; CON; HALF; 14d6 NECROTIC|14d6 NECROTIC; ''; a creature you can see|takes 14d6 Necrotic damage|half as much",
        "finger-of-death; 7; 60 feet; CON; HALF; 7d8+30 NECROTIC|7d8+30 NECROTIC; ''; toward a creature you can see|taking 7d8 + 30 Necrotic"
                + " damage|half as much",
        "fire-storm; 7; 150 feet; DEX; HALF; 7d10 FIRE|7d10 FIRE; ''; ten 10-foot Cubes|taking 7d10 Fire damage|half as much",
        "meteor-swarm; 9; 1 mile; DEX; HALF; 20d6 FIRE|20d6 FIRE; 20d6 BLUDGEONING|20d6 BLUDGEONING; 40-foot-radius Sphere|20d6 Fire damage"
                + " and 20d6 Bludgeoning damage|half as much|affected only once",
    })
    void theRowSaysWhatTheSeedSays(
            String slug, int level, String range, Ability save, SpellKind.OnSuccess onSuccess, String first, String second, String words)
            throws SQLException {
        Spell spell = SpellCatalog.byId(slug);
        SpellKind.SaveDamage kind = (SpellKind.SaveDamage) spell.kind();
        assertTheSeedSays(spell, range, words);
        assertThat(List.<Object>of(spell.level(), spell.action(), spell.concentration(), kind.save(), kind.onSuccess()))
                .containsExactly(level, Spell.CastingTime.ACTION, false, save, onSuccess);
        assertThat(inTwoSlots(kind.damage(), kind.damageType().name(), level)).isEqualTo(first);
        SpellKind.Also also = kind.also();
        assertThat(also == null ? "" : inTwoSlots(also.damage(), also.type().name(), level)).isEqualTo(second);
    }

    private static void assertTheSeedSays(Spell spell, String range, String words) throws SQLException {
        String sql = "SELECT spellName, spellLevel, spellCastingTime, spellRange, spellConcentration, spellDescription, spellHigherLevel "
                + "FROM Spell WHERE spellSlug = ?";
        try (Connection c = SeedDatabase.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, spell.id());
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).as(spell.id()).isTrue();
                assertThat(List.<Object>of(rs.getString("spellName"), rs.getInt("spellLevel"), rs.getString("spellCastingTime"),
                        rs.getString("spellRange"), rs.getBoolean("spellConcentration")))
                        .containsExactly(spell.name(), spell.level(), "Action", range, false);
                String text = rs.getString("spellDescription") + " " + rs.getString("spellHigherLevel");
                assertThat(List.of(words.split("\\|"))).isNotEmpty().allSatisfy(said -> assertThat(text).contains(said));
            }
        }
    }

    private static String inTwoSlots(DamageScaling damage, String type, int level) {
        return words(damage.at(level, CASTER_LEVEL)) + " " + type + "|" + words(damage.at(level + 2, CASTER_LEVEL)) + " " + type;
    }

    private static String words(Dice dice) {
        return dice.count() + "d" + dice.sides() + (dice.bonus() == 0 ? "" : "+" + dice.bonus());
    }

    /** The areas of the rows, which are not numbers alone: a cylinder is played as a sphere, and so is the one that stands for ten cubes. */
    @ParameterizedTest
    @CsvSource({"vitriolic-sphere, 20, 150", "ice-storm, 20, 300", "flame-strike, 10, 60", "circle-of-death, 60, 150",
        "fire-storm, 15, 150", "meteor-swarm, 40, 5280"})
    void theSpheres(String slug, int radiusFt, int rangeFt) {
        assertThat(SpellCatalog.byId(slug).area()).isEqualTo(new Area.Sphere(radiusFt, rangeFt));
    }

    @ParameterizedTest
    @CsvSource({"blight, 30", "chain-lightning, 150", "disintegrate, 60", "harm, 60", "finger-of-death, 60"})
    void theSpellsWithoutAnArea(String slug, int rangeFt) {
        Spell spell = SpellCatalog.byId(slug);
        assertThat(spell.area()).isNull();
        assertThat(spell.rangeFt()).isEqualTo(rangeFt);
    }

    @ParameterizedTest
    @CsvSource({"cone-of-cold, 60"})
    void theCone(String slug, int lengthFt) {
        assertThat(SpellCatalog.byId(slug).area()).isEqualTo(new Area.Cone(lengthFt));
    }

    /** "Makes a Dexterity saving throw": the later damage, the further targets and the type that fails, row by row. */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "vitriolic-sphere; 5d4 ACID; ''; ''", "chain-lightning; ''; 6/3/30; ''", "blight; ''; ''; plant", "flame-strike; ''; ''; ''",
        "ice-storm; ''; ''; ''", "cone-of-cold; ''; ''; ''", "disintegrate; ''; ''; ''", "circle-of-death; ''; ''; ''", "harm; ''; ''; ''",
        "finger-of-death; ''; ''; ''", "fire-storm; ''; ''; ''", "meteor-swarm; ''; ''; ''"
    })
    void whatASpellDoesBesides(String slug, String later, String further, String fails) {
        SpellKind.SaveDamage kind = (SpellKind.SaveDamage) SpellCatalog.byId(slug).kind();
        SpellKind.FurtherTargets targets = kind.targets();
        assertThat(kind.later() == null ? "" : words(kind.later().damage()) + " " + kind.later().type().name()).isEqualTo(later);
        assertThat(targets == null ? "" : targets.fromSlot() + "/" + targets.count() + "/" + targets.withinFt()).isEqualTo(further);
        assertThat(Stream.of("plant", "giant", "humanoid", null).filter(kind::isFailedByEvery).toList())
                .containsExactlyElementsOf(fails.isEmpty() ? List.of() : List.of(fails));
    }

    /** A monster that casts one of these two slots up does what the hero's row says of that slot. */
    @ParameterizedTest
    @CsvSource({"Flame Strike, flame-strike", "Ice Storm, ice-storm", "Vitriolic Sphere, vitriolic-sphere"})
    void aMonsterCastsTheSameSpell(String name, String slug) {
        Spell row = SpellCatalog.byId(slug);
        SpellKind.SaveDamage kind = (SpellKind.SaveDamage) row.kind();
        int slot = row.level() + 2;
        Played.Saved played = (Played.Saved) MonsterSpellCatalog
                .of(name, new Casting(slot, 17, 9, new SaveAction.Usage.AtWill())).orElseThrow();
        SaveAction action = played.action();
        assertThat(List.<Object>of(action.area(), action.save(), action.halfOnSuccess()))
                .containsExactly(row.area(), kind.save(), kind.onSuccess() == SpellKind.OnSuccess.HALF);
        List<String> ofTheMonster = Stream.concat(
                        Stream.of(new ExtraDamage(action.damage(), action.damageType())), action.extraDamage().stream())
                .map(part -> words(part.damage()) + " " + part.type().name()).toList();
        Stream<SpellKind.Also> also = Stream.ofNullable(kind.also());
        List<String> ofTheRow = Stream.concat(
                        Stream.of(words(kind.damage().at(slot, CASTER_LEVEL)) + " " + kind.damageType().name()),
                        also.map(part -> words(part.damage().at(slot, CASTER_LEVEL)) + " " + part.type().name()))
                .toList();
        assertThat(ofTheMonster).isEqualTo(ofTheRow);
        ExtraDamage later = action.spell().later();
        assertThat(later == null ? "" : words(later.damage())).isEqualTo(kind.later() == null ? "" : words(kind.later().damage()));
    }
}
