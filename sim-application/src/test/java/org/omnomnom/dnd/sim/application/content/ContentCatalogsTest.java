package org.omnomnom.dnd.sim.application.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

class ContentCatalogsTest {

    /** The reference heroes that fill a party have the habits the catalogs are loaded with, as the named heroes do. */
    @Test
    void theFillersHaveTheHabitsTheCatalogsAreLoadedWith() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            assertThat(spellsOfTheHealer(ContentCatalogs.load(source))).contains("mass-healing-word");
            assertThat(spellsOfTheHealer(ContentCatalogs.load(source, HeroHabits.RULES_25)))
                    .isNotEmpty()
                    .doesNotContain("mass-healing-word");
        }
    }

    private static List<String> spellsOfTheHealer(ContentCatalogs catalogs) {
        return catalogs.level(5).fillers().get(Role.HEALER).make("healer", Side.PARTY, new Cell(0, 0)).spells().stream()
                .map(Spell::id)
                .toList();
    }
}
