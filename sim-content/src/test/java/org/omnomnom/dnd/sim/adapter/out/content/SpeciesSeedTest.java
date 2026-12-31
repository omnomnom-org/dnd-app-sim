package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesRules;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesTrait;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * The species the domain knows, held against the seed. The domain has their numbers from the SRD 5.2.1; where the seed
 * says something else, the difference is listed here, so that a repaired seed turns this red and the list is shortened.
 * The seed is shared with other projects and is not changed for it.
 */
class SpeciesSeedTest {

    /** A trait of one species, from the character level that gives it. */
    private record Held(String species, String name, int fromLevel) {}

    /** What only the seed has: it splits one trait of the dragonborn into two Resistances of its own. */
    private static final List<Held> SEED_ONLY = List.of(
            new Held("dragonborn", "Damage Resistance: Lightning", 1),
            new Held("dragonborn", "Damage Resistance: Poison", 1),
            new Held("dragonborn", "Draconic Flight", 1),
            new Held("goliath", "Large Form", 1));

    /** What only the SRD has: the traits that the seed lacks, and the two that come at level 5. */
    private static final List<Held> SRD_ONLY = List.of(
            new Held("dragonborn", "Breath Weapon", 1),
            new Held("dragonborn", "Damage Resistance", 1),
            new Held("dragonborn", "Draconic Flight", 5),
            new Held("dwarf", "Darkvision", 1),
            new Held("goliath", "Large Form", 5),
            new Held("orc", "Darkvision", 1));

    /** The seed gives no damage type to a legacy of a tiefling, though the SRD's table of legacies does. */
    private static final Set<SpeciesOption> WITHOUT_A_TYPE =
            Set.of(SpeciesOption.ABYSSAL, SpeciesOption.CHTHONIC, SpeciesOption.INFERNAL);

    private static List<List<String>> rows(String query) throws SQLException {
        try (Connection c = SeedDatabase.open(); Statement st = c.createStatement(); ResultSet rows = st.executeQuery(query)) {
            List<List<String>> out = new ArrayList<>();
            int columns = rows.getMetaData().getColumnCount();
            while (rows.next()) {
                List<String> row = new ArrayList<>(columns);
                for (int i = 1; i <= columns; i++) {
                    row.add(rows.getString(i));
                }
                out.add(row);
            }
            return out;
        }
    }

    @Test
    void theNineSpeciesAndTheirSpeedAreThoseOfTheSeed() throws SQLException {
        assertThat(rows("SELECT speciesSlug, speciesName, speciesSpeedFt FROM Species"))
                .containsExactlyInAnyOrderElementsOf(Stream.of(Species.values())
                        .map(species -> List.of(species.code(), species.title(), String.valueOf(species.speedFt())))
                        .toList());
    }

    @Test
    void theOptionsAreThoseOfTheSeedWithTheDamageTypesThatItHas() throws SQLException {
        assertThat(rows("SELECT s.speciesSlug, o.speciesOptionSlug, o.speciesOptionName, coalesce(lower(d.damageTypeName), '')"
                + " FROM SpeciesOption o JOIN Species s ON s.speciesID = o.speciesID"
                + " LEFT JOIN DamageType d ON d.damageTypeID = o.damageTypeID"))
                .containsExactlyInAnyOrderElementsOf(Stream.of(SpeciesOption.values())
                        .map(option -> List.of(option.species().code(), option.code(), option.title(),
                                WITHOUT_A_TYPE.contains(option) ? "" : option.damage().map(DamageType::code).orElse("")))
                        .toList());
    }

    private static Set<Held> ofTheSrd() {
        SpeciesRules rules = new SpeciesRules("fighter", 20, false, false);
        Set<Held> held = new LinkedHashSet<>();
        for (Species species : Species.values()) {
            SpeciesOption any = species.options().stream().findFirst().orElse(null);
            for (SpeciesTrait trait : rules.listed(species, any)) {
                // A trait that differs by option is named with it here, and without it in the seed.
                String name = any == null ? trait.name() : trait.name().replace(": " + any.title(), "");
                held.add(new Held(species.code(), name, trait.fromLevel()));
            }
        }
        return held;
    }

    @Test
    void theTraitsAreThoseOfTheSeedButForItsKnownFaults() throws SQLException {
        Set<Held> seed = new LinkedHashSet<>(rows("SELECT s.speciesSlug, t.speciesTraitName, t.speciesTraitMinLevel"
                + " FROM SpeciesTrait t JOIN Species s ON s.speciesID = t.speciesID").stream()
                .map(row -> new Held(row.get(0), row.get(1).replace(" (60 ft.)", ""), Integer.parseInt(row.get(2))))
                .toList());
        Set<Held> srd = ofTheSrd();

        assertThat(seed).filteredOn(held -> !srd.contains(held)).containsExactlyInAnyOrderElementsOf(SEED_ONLY);
        assertThat(srd).filteredOn(held -> !seed.contains(held)).containsExactlyInAnyOrderElementsOf(SRD_ONLY);
        assertThat(tuple(seed.size(), srd.size())).isEqualTo(tuple(31, 33));
    }
}
