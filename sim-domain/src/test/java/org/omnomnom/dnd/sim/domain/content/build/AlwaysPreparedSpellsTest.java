package org.omnomnom.dnd.sim.domain.content.build;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;

/** Reading a subclass's table of always-prepared spells from the seed's feature text. */
class AlwaysPreparedSpellsTest {

    /** The Fiend patron's table as the seed has it: two spells a row but for the first, which has four. */
    @Test
    void theFiendPatronsTableIsReadFromTheSeed() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            Map<String, Integer> spells = CasterPackages.alwaysPrepared(source.featureText("fiend-patron-fiend-spells"));
            assertThat(spells).containsExactly(
                    Map.entry("Burning Hands", 3), Map.entry("Command", 3), Map.entry("Scorching Ray", 3), Map.entry("Suggestion", 3),
                    Map.entry("Fireball", 5), Map.entry("Stinking Cloud", 5),
                    Map.entry("Fire Shield", 7), Map.entry("Wall of Fire", 7),
                    Map.entry("Geas", 9), Map.entry("Insect Plague", 9));
        }
    }

    @Test
    void aTableIsReadWhateverStandsBeforeItsHeader() {
        assertThat(CasterPackages.alwaysPrepared("Some words. More words.\nAny Spells Any Level | Spells\n1 | Bless\n13 | Haste, Fireball"))
                .containsExactly(Map.entry("Bless", 1), Map.entry("Haste", 13), Map.entry("Fireball", 13));
    }

    @Test
    void textWithoutATableIsRefused() {
        assertThatThrownBy(() -> CasterPackages.alwaysPrepared("You learn two spells of your choice."))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("no table of always-prepared spells");
        assertThatThrownBy(() -> CasterPackages.alwaysPrepared("Fiend Spells Warlock Level | Spells"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not a row");
    }

    @Test
    void aRowThatDoesNotStartWithALevelIsRefused() {
        String header = "Fiend Spells Warlock Level | Spells\n";
        assertThatThrownBy(() -> CasterPackages.alwaysPrepared(header + "3 | Burning Hands\nthird | Fireball"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not a row").hasMessageContaining("third | Fireball");
        assertThatThrownBy(() -> CasterPackages.alwaysPrepared(header + "3 | Burning Hands\nFireball, Stinking Cloud"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Fireball, Stinking Cloud");
        assertThatThrownBy(() -> CasterPackages.alwaysPrepared(header + " | Burning Hands"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not a row");
    }
}
