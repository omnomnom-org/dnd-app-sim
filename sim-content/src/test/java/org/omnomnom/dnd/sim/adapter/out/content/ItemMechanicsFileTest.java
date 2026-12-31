package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.content.item.MagicItem;
import org.omnomnom.dnd.sim.domain.content.spell.SpellGrade;

/**
 * The file of magic items holds every item of the SRD 5.2.1 and says of each what the seed says of it where the seed
 * has the item.
 */
class ItemMechanicsFileTest {

    /** Items of the SRD that the seed has no row for; nothing checks their rarity and attunement but this file. */
    private static final List<String> NOT_IN_THE_SEED = List.of(
            "bead-of-nourishment", "cloak-of-invisibility", "elixir-of-health", "energy-bow", "gloves-of-thievery",
            "hat-of-many-spells", "potion-of-invulnerability", "potion-of-longevity", "potion-of-vitality",
            "quarterstaff-of-the-acrobat", "rod-of-resurrection", "sending-stones", "sentinel-shield",
            "shield-of-the-cavalier", "thunderous-greatclub");

    /** The seed calls the Stone of Good Luck by both its names. */
    private static final Map<String, String> CALLED_OTHERWISE = Map.of("stone-of-good-luck-(luckstone)", "stone-of-good-luck");

    private static final Pattern ROW = Pattern.compile("^UPDATE Item SET itemSlug = '([^']++)', rarityID = COALESCE\\("
            + "(?:NULL|\\(SELECT rarityID FROM Rarity WHERE rarityName = '([^']++)'\\)), rarityID\\)");
    private static final List<MagicItem> ITEMS = ItemMechanicsFile.load();

    private static String resource(String name) {
        try (InputStream in = ItemMechanicsFileTest.class.getResourceAsStream(name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Map<String, MagicItem> bySlug() {
        return ITEMS.stream().collect(Collectors.toMap(MagicItem::slug, Function.identity(), (a, b) -> a, LinkedHashMap::new));
    }

    @Test
    void theItemsAreThoseOfTheSrdEachWithItsPage() {
        List<String> listed = resource("/srd-items.tsv").lines().toList();
        List<String> held = ITEMS.stream().map(item -> item.name() + "\t" + item.printed().page()).toList();
        assertThat(listed).hasSize(258);
        assertThat(held).containsExactlyInAnyOrderElementsOf(listed);
    }

    @Test
    void twentyTwoArePlayedAndFiftyFourDoNothingInAFight() {
        Map<SpellGrade, Long> grades = ITEMS.stream()
                .collect(Collectors.groupingBy(item -> item.play().grade(), Collectors.counting()));
        assertThat(grades).containsOnly(Map.entry(SpellGrade.FULL, 22L), Map.entry(SpellGrade.NOT_PLAYED, 182L),
                Map.entry(SpellGrade.NO_EFFECT, 54L));
    }

    /** A claw that strikes, a trap, a poison and a deck of fates all change a fight. */
    @ParameterizedTest
    @ValueSource(strings = {"apparatus-of-the-crab", "mirror-of-life-trapping", "potion-of-poison", "mysterious-deck"})
    void anItemThatCouldChangeAFightIsNotSaidToDoNothing(String slug) {
        assertThat(bySlug().get(slug).play().grade()).isEqualTo(SpellGrade.NOT_PLAYED);
    }

    @Test
    void rarityAttunementAndClassAreThoseOfTheSeed() {
        Map<String, String> rarities = new LinkedHashMap<>();
        Map<String, Boolean> attunements = new LinkedHashMap<>();
        Map<String, TreeSet<String>> needs = new LinkedHashMap<>();
        resource("/db/seed/07-items-backfill.sql").lines().forEach(line -> {
            Matcher row = ROW.matcher(line);
            if (row.lookingAt()) {
                String slug = CALLED_OTHERWISE.getOrDefault(row.group(1), row.group(1));
                rarities.put(slug, row.group(2) == null ? "varies" : row.group(2).toLowerCase(Locale.ROOT).replace(' ', '-'));
                attunements.put(slug, line.contains("itemRequiresAttunement = 1,"));
            }
            // A row that names a species is left out: no hero has one yet.
            if (line.startsWith("INSERT INTO ItemAttunementReq ") && !line.contains("speciesSlug = ")) {
                needs.computeIfAbsent(quotedAfter(line, "itemSlug = "), slug -> new TreeSet<>()).add(asked(line));
            }
        });
        assertThat(rarities).hasSize(243);
        Map<String, MagicItem> items = bySlug();
        assertThat(items.keySet()).containsAll(rarities.keySet());
        List<String> differ = new ArrayList<>();
        rarities.forEach((slug, rarity) -> {
            MagicItem item = items.get(slug);
            String here = item.printed().rarity() + " " + item.limits().attunement() + " " + new TreeSet<>(item.limits().by());
            String there = rarity + " " + attunements.get(slug) + " " + needs.getOrDefault(slug, new TreeSet<>());
            if (!here.equals(there)) {
                differ.add(slug + ": " + here + ", the seed " + there);
            }
        });
        assertThat(differ).isEmpty();
        assertThat(items.keySet().stream().filter(slug -> !rarities.containsKey(slug)))
                .containsExactlyInAnyOrderElementsOf(NOT_IN_THE_SEED);
    }

    /** Who the seed says may attune: a class, a Belt of Dwarvenkind's wearer, or else any spellcaster. */
    private static String asked(String line) {
        if (line.contains("classSlug = ")) {
            return quotedAfter(line, "classSlug = ");
        }
        return line.contains("Belt of Dwarvenkind") ? "belt-of-dwarvenkind" : "spellcaster";
    }

    private static String quotedAfter(String line, String before) {
        int from = line.indexOf(before) + before.length() + 1;
        return line.substring(from, line.indexOf('\'', from));
    }

    private static final String PLAIN = """
            [{"slug": "a", "name": "A", "page": 1, "type": "ring", "rarity": "rare", "attunement": false, "place": null,
              "grade": "full", "effects": [{"kind": "saves", "bonus": 1}]}]""";

    private static List<MagicItem> read(String file) {
        return ItemMechanicsFile.read(new ByteArrayInputStream(file.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void aFileAsItShouldBeIsRead() {
        assertThat(read(PLAIN)).hasSize(1);
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"grade\": \"not-played\"|a grade that goes with no effects",
            "\"grade\": \"partial\"|a grade no item has"})
    void aGradeThatDoesNotGoWithTheEffectsIsNotRead(String change) {
        String file = PLAIN.replace("\"grade\": \"full\"", change.substring(0, change.indexOf('|')));
        assertThatThrownBy(() -> read(file)).isInstanceOf(IllegalStateException.class).hasMessageContaining("a has");
    }

    @Test
    void anItemThatIsNotPlayedMustSayWhy() {
        String file = PLAIN.replace("\"grade\": \"full\", \"effects\": [{\"kind\": \"saves\", \"bonus\": 1}]",
                "\"grade\": \"not-played\"");
        assertThat(file).isNotEqualTo(PLAIN);
        assertThatThrownBy(() -> read(file)).hasMessageContaining("do not go together");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "\"type\": \"ring\"|\"type\": \"ring\", \"weight\": 2|unknown key weight",
            "\"bonus\": 1|\"bonus\": 1, \"when\": \"unarmored\"|unknown key when",
            "\"kind\": \"saves\"|\"kind\": \"luck\"|no known kind",
            "\"page\": 1|\"page\": \"1\"|lacks page"})
    void whatTheReaderDoesNotKnowIsNotRead(String change) {
        String[] parts = change.split("\\|");
        String file = PLAIN.replace(parts[0], parts[1]);
        assertThatThrownBy(() -> read(file)).hasMessageContaining(parts[2]);
    }

    @Test
    void aKeyOrASlugWrittenTwiceIsNotRead() {
        String key = PLAIN.replace("\"type\": \"ring\"", "\"type\": \"ring\", \"type\": \"ring\"");
        String twice = PLAIN.substring(0, PLAIN.length() - 1) + "," + PLAIN.substring(1);
        assertThatThrownBy(() -> read(key)).hasMessageContaining("type");
        assertThatThrownBy(() -> read(twice)).hasMessageContaining("is there twice");
    }
}
