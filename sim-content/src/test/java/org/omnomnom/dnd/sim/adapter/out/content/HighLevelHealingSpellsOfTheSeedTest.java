package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.dice.Dice;

/** The heals of level 3 and up against the seed's rows: what they are cast with, whom and how much they heal, and what they end. */
class HighLevelHealingSpellsOfTheSeedTest {

    /**
     * @param range the seed's words for it; of Power Word Heal the seed's row has the component in them
     * @param components the seed's: V, S and M
     * @param words the words of the seed that say what the row plays, separated by {@code |}
     */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "mass-healing-word; 3; Bonus Action; 60 feet; 60; V; Up to six creatures|2d4 plus your spellcasting ability modifier"
                + "|1d4 for each spell slot level above 3",
        "mass-cure-wounds; 5; Action; 60 feet; 60; VS; up to six creatures in a 30-foot-radius Sphere"
                + "|5d8 plus your spellcasting ability modifier|1d8 for each spell slot level above 5",
        "heal; 6; Action; 60 feet; 60; VS; restoring 70 Hit Points|ends the Blinded, Deafened, and Poisoned conditions"
                + "|10 for each spell slot level above 6",
        "mass-heal; 9; Action; 60 feet; 60; VS; up to 700 Hit Points, divided as you choose|any number of creatures"
                + "|Creatures healed by this spell also have the Blinded, Deafened, and Poisoned conditions removed",
        "power-word-heal; 9; Action; 60 feet Component: V; 60; ''; regains all its Hit Points"
                + "|Charmed, Frightened, Paralyzed, Poisoned, or Stunned|use its Reaction to stand up",
    })
    void theRowSaysWhatTheSeedSays(
            String slug, int level, String castingTime, String range, int rangeFt, String components, String words) throws SQLException {
        Spell spell = SpellCatalog.byId(slug);
        String sql = "SELECT * FROM Spell WHERE spellSlug = ?";
        try (Connection c = SeedDatabase.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, slug);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).as(slug).isTrue();
                String carried = (rs.getBoolean("spellVerbal") ? "V" : "") + (rs.getBoolean("spellSomatic") ? "S" : "")
                        + (rs.getString("spellMaterial") == null ? "" : "M");
                assertThat(List.<Object>of(rs.getString("spellName"), rs.getInt("spellLevel"), rs.getString("spellCastingTime"),
                        rs.getString("spellRange"), rs.getBoolean("spellConcentration"), carried))
                        .containsExactly(spell.name(), level, castingTime, range, false, components);
                String text = rs.getString("spellDescription") + " " + rs.getString("spellHigherLevel");
                assertThat(List.of(words.split("\\|"))).isNotEmpty().allSatisfy(said -> assertThat(text).contains(said));
            }
        }
        Spell.CastingTime time = "Bonus Action".equals(castingTime) ? Spell.CastingTime.BONUS : Spell.CastingTime.ACTION;
        assertThat(spell)
                .extracting(Spell::level, Spell::action, Spell::rangeFt, Spell::concentration)
                .containsExactly(level, time, rangeFt, false);
    }

    /** At its own slot and two higher; a heal that rolls no dice is written as none. */
    @ParameterizedTest
    @CsvSource({
        "mass-healing-word, 3, 2d4, 5d4",
        "mass-cure-wounds, 5, 5d8, 7d8",
        "heal, 6, 70, 90",
        "mass-heal, 9, 700, 700",
    })
    void theAmountIsTheSeeds(String slug, int level, String own, String higher) {
        SpellKind.Heal heal = (SpellKind.Heal) SpellCatalog.byId(slug).kind();

        assertThat(List.of(said(heal.dice().at(level, 17)), said(heal.dice().at(level == 3 ? 6 : Math.min(9, level + 2), 17))))
                .containsExactly(own, higher);
    }

    private static String said(Dice dice) {
        return dice.count() == 0 ? Integer.toString(dice.bonus()) : dice.count() + "d" + dice.sides();
    }

    @Test
    void theCasterAddsTheirModifierToTheDiceAlone() {
        assertThat(List.of("mass-healing-word", "mass-cure-wounds", "heal", "mass-heal", "power-word-heal"))
                .map(slug -> ((SpellKind.Heal) SpellCatalog.byId(slug).kind()).addSpellMod())
                .containsExactly(true, true, false, false, false);
    }

    @Test
    void theHealsReachAndEndWhatTheSeedSays() {
        Set<Condition> three = Set.of(Condition.BLINDED, Condition.DEAFENED, Condition.POISONED);
        assertThat(List.of("mass-healing-word", "mass-cure-wounds", "heal", "mass-heal", "power-word-heal"))
                .map(slug -> (SpellKind.Heal) SpellCatalog.byId(slug).kind())
                .extracting(SpellKind.Heal::several, SpellKind.Heal::ends)
                .containsExactly(
                        tuple(new SpellKind.Several(6, 0, false), Set.of()),
                        tuple(new SpellKind.Several(6, 30, false), Set.of()),
                        tuple(null, three),
                        tuple(new SpellKind.Several(Integer.MAX_VALUE, 0, true), three),
                        tuple(null, Set.of(Condition.CHARMED, Condition.FRIGHTENED,
                                Condition.PARALYZED, Condition.POISONED, Condition.STUNNED)));
    }
}
