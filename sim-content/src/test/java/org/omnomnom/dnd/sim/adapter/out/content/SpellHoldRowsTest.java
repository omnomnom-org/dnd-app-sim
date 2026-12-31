package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/** The spells that hold, against the seed's rows: what they are cast with, what they are saved against, what they cost. */
class SpellHoldRowsTest {

    /** A row of the seed's spells, as far as a spell of the catalog answers to it. */
    private record Row(int level, String castingTime, String range, String duration, boolean concentration, String components, String text,
            String higher) {}

    private static Row row(Spell spell) throws SQLException {
        try (Connection c = SeedDatabase.open();
                PreparedStatement st = c.prepareStatement("SELECT * FROM Spell WHERE spellSlug = ?")) {
            st.setString(1, spell.id());
            try (ResultSet rs = st.executeQuery()) {
                assertThat(rs.next()).as(spell.id()).isTrue();
                assertThat(spell.name()).isEqualTo(rs.getString("spellName"));
                String components = (rs.getBoolean("spellVerbal") ? "V" : "") + (rs.getBoolean("spellSomatic") ? "S" : "")
                        + (rs.getString("spellMaterial") == null ? "" : "M");
                return new Row(rs.getInt("spellLevel"), rs.getString("spellCastingTime"), rs.getString("spellRange"),
                        rs.getString("spellDuration"), rs.getBoolean("spellConcentration"), components, rs.getString("spellDescription"), rs.getString("spellHigherLevel"));
            }
        }
    }

    @Test
    void ensnaringStrikeIsTheSeeds() throws SQLException {
        Spell spell = SpellCatalog.ENSNARING_STRIKE;
        Row row = row(spell);
        SpellKind.Strike strike = (SpellKind.Strike) spell.kind();

        assertThat(spell)
                .extracting(Spell::level, Spell::action, Spell::rangeFt, Spell::concentration)
                .containsExactly(row.level(), Spell.CastingTime.BONUS, 0, row.concentration());
        assertThat(row.castingTime()).startsWith("Bonus Action, which you take immediately after hitting a creature");
        assertThat(row.range()).isEqualTo("Self");
        assertThat(row.components()).isEqualTo("V");
        assertThat(row.text()).contains("Strength saving throw", "A Large or larger creature has Advantage", "Restrained condition",
                "takes 1d6 Piercing damage at the start of each of its turns", "Strength (Athletics) check against your spell save DC");
        assertThat(row.higher()).isEqualTo("The damage increases by 1d6 for each spell slot level above 1.");
        assertThat(strike)
                .extracting(SpellKind.Strike::save, SpellKind.Strike::condition, SpellKind.Strike::rounds,
                        SpellKind.Strike::advantageFrom, SpellKind.Strike::ongoingType)
                .containsExactly(Ability.STR, Condition.RESTRAINED, 10, Size.LARGE, DamageType.PIERCING);
        assertThat(strike.ongoing().at(1, 5)).isEqualTo(Dice.of(1, 6));
        assertThat(strike.ongoing().at(3, 5)).isEqualTo(Dice.of(3, 6));
    }

    /** The square of 20 feet is played as a circle of 10. */
    @Test
    void entangleIsTheSeedsWithACircleForItsSquare() throws SQLException {
        Spell spell = SpellCatalog.ENTANGLE;
        Row row = row(spell);
        SpellKind.Control hold = (SpellKind.Control) spell.kind();

        assertThat(spell)
                .extracting(Spell::level, Spell::action, Spell::rangeFt, Spell::concentration)
                .containsExactly(row.level(), Spell.CastingTime.ACTION, 90, row.concentration());
        assertThat(row.castingTime()).isEqualTo("Action");
        assertThat(row.range()).isEqualTo("90 feet");
        assertThat(row.components()).isEqualTo("VS");
        assertThat(row.text()).contains("20-foot square", "Difficult Terrain", "Each creature (other than you) in the area",
                "Strength saving throw", "Restrained condition until the spell ends", "Strength (Athletics) check against your spell save DC");
        assertThat(row.higher()).isNull();
        assertThat(hold)
                .extracting(SpellKind.Control::save, SpellKind.Control::condition, SpellKind.Control::rounds,
                        SpellKind.Control::repeatSaveEndsEffect, SpellKind.Control::holds, SpellKind.Control::area)
                .containsExactly(Ability.STR, Condition.RESTRAINED, 10, false, true, new Area.Sphere(10, 90));
        assertThat(row.duration()).isEqualTo("up to 1 minute");
        assertThat(hold.roughens()).isTrue();
    }

    /** A round is six seconds, so that 10 minutes are 100 rounds. A higher slot adds nothing. */
    @Test
    void spikeGrowthIsTheSeeds() throws SQLException {
        Spell spell = SpellCatalog.SPIKE_GROWTH;
        Row row = row(spell);
        SpellKind.HurtfulGround ground = (SpellKind.HurtfulGround) spell.kind();

        assertThat(spell)
                .extracting(Spell::level, Spell::action, Spell::rangeFt, Spell::concentration)
                .containsExactly(row.level(), Spell.CastingTime.ACTION, 150, row.concentration());
        assertThat(row.castingTime()).isEqualTo("Action");
        assertThat(row.range()).isEqualTo("150 feet");
        assertThat(row.duration()).isEqualTo("up to 10 minutes");
        assertThat(row.components()).isEqualTo("VSM");
        assertThat(row.text()).contains("20-foot-radius Sphere", "becomes Difficult Terrain for the duration",
                "moves into or within the area, it takes 2d4 Piercing damage for every 5 feet it travels")
                .doesNotContain("saving throw");
        assertThat(row.higher()).isNull();
        assertThat(ground)
                .extracting(SpellKind.HurtfulGround::area, SpellKind.HurtfulGround::damagePer5Ft, SpellKind.HurtfulGround::damageType,
                        SpellKind.HurtfulGround::rounds)
                .containsExactly(new Area.Sphere(20, 150), Dice.of(2, 4), DamageType.PIERCING, 100);
    }
}
