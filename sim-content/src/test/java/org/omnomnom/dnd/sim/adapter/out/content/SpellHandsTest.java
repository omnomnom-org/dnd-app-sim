package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;

/** What the catalog says a spell asks of its caster's hands is what the seed's component columns say. */
class SpellHandsTest {

    /** A Material component needs a hand whether or not there is a Somatic one, which the same hand then serves. */
    private static SpellCatalog.Hands seeded(Connection seed, String spellId) throws SQLException {
        try (PreparedStatement st = seed.prepareStatement("SELECT spellSomatic, spellMaterial FROM Spell WHERE spellSlug = ?")) {
            st.setString(1, spellId);
            try (ResultSet row = st.executeQuery()) {
                assertThat(row.next()).as("the seed has " + spellId).isTrue();
                if (row.getString("spellMaterial") != null) {
                    return SpellCatalog.Hands.MATERIAL;
                }
                return row.getBoolean("spellSomatic") ? SpellCatalog.Hands.SOMATIC : SpellCatalog.Hands.NONE;
            }
        }
    }

    @Test
    void everySpellOfTheCatalogAsksForTheHandsItsComponentsDo() throws Exception {
        Map<String, SpellCatalog.Hands> fromSeed = new LinkedHashMap<>();
        Map<String, SpellCatalog.Hands> fromCatalog = new LinkedHashMap<>();
        try (Connection seed = SeedDatabase.open()) {
            for (String spellId : SpellCatalog.all().keySet()) {
                fromSeed.put(spellId, seeded(seed, spellId));
                fromCatalog.put(spellId, SpellCatalog.hands(spellId));
            }
        }

        assertThat(fromCatalog).isNotEmpty().containsExactlyEntriesOf(fromSeed);
    }

    /** It is in no list of the catalog, so the test above does not reach it. */
    @Test
    void theCantripOfAnAbyssalTieflingAsksForTheHandsItsComponentsDo() throws Exception {
        try (Connection seed = SeedDatabase.open()) {
            assertThat(SpellCatalog.hands(SpellCatalog.POISON_SPRAY_ID)).isEqualTo(seeded(seed, SpellCatalog.POISON_SPRAY_ID));
        }
    }
}
