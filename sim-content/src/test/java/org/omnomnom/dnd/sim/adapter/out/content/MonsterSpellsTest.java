package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;

/** What the monsters of the seeds cast, and where: in the place of an attack, with the whole action, or as a legendary action. */
class MonsterSpellsTest {

    /** The young ones and the wyrmlings cast nothing. */
    private static final Pattern GROWN_DRAGON = Pattern.compile("(?:adult|ancient)-[a-z]+-dragon");

    private static MonsterCatalog catalog;

    @BeforeAll
    static void load() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            catalog = MonsterCatalog.load(source);
        }
    }

    /** "Scorching Ray 2 (+12)", "Command 2 (DC 20)", "Fireball 3 (DC 20) 1/day". */
    private static String words(AttackProfile attack) {
        return attack.name() + " " + attack.casting().mark().level() + " (+" + attack.attackBonus() + ")";
    }

    private static String words(SaveAction action) {
        String cast = action.name() + " " + action.spell().level() + " (DC " + action.dc() + ")";
        return action.usage() instanceof SaveAction.Usage.PerDay(int uses) ? cast + " " + uses + "/day" : cast;
    }

    /** What may take the place of an attack, routine by routine and part by part. */
    private static List<String> inPlaceOfAnAttack(MonsterTemplate t) {
        List<String> out = new ArrayList<>();
        for (AttackRoutine.Slot slot : t.routines().stream().flatMap(r -> r.slots().stream()).toList()) {
            slot.options().stream().filter(a -> a.casting() != null).map(MonsterSpellsTest::words).forEach(out::add);
            slot.saveActions().stream().filter(a -> a.spell() != null).map(MonsterSpellsTest::words).forEach(out::add);
        }
        return out;
    }

    private static List<String> withTheWholeAction(MonsterTemplate t) {
        return Stream.concat(t.saveActions().stream().filter(a -> a.spell() != null).map(MonsterSpellsTest::words),
                t.selfSpells().stream().map(spell -> spell.name() + " " + spell.mark().level())).toList();
    }

    /** "Fiery Rays: Scorching Ray 2 (+12), once". */
    private static List<String> asALegendaryAction(MonsterTemplate t) {
        List<String> out = new ArrayList<>();
        for (LegendaryOption option : t.legendaryOptions()) {
            String once = option.oncePerRound() ? ", once" : "";
            option.attacks().stream().filter(a -> a.casting() != null).forEach(a -> out.add(option.name() + ": " + words(a) + once));
            if (option.saveAction() != null && option.saveAction().spell() != null) {
                out.add(option.name() + ": " + words(option.saveAction()) + once);
            }
            if (option.onItself() != null) {
                out.add(option.name() + ": " + option.onItself().name() + " " + option.onItself().mark().level() + once);
            }
        }
        return out;
    }

    private static List<String> split(String cell) {
        return cell == null ? List.of() : List.of(cell.split("; "));
    }

    /** Written down from the stat blocks. The bonus of the brass dragons is worked out, and that of the adult bronze is not its DC less 8. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            adult-black-dragon    | Acid Arrow 3 (+9)      | Fear 3 (DC 17); Vitriolic Sphere 4 (DC 17) 1/day | Frightful Presence: Fear 3 (DC 17), once
            ancient-black-dragon  | Acid Arrow 4 (+13)     | Fear 3 (DC 21); Vitriolic Sphere 4 (DC 21) 1/day | Frightful Presence: Fear 3 (DC 21), once
            adult-blue-dragon     | Shatter 2 (DC 18)      | Shatter 2 (DC 18); Invisibility 2    | Cloaked Flight: Invisibility 2, once; Sonic Boom: Shatter 2 (DC 18), once
            ancient-blue-dragon   | Shatter 3 (DC 22)      | Shatter 3 (DC 22); Invisibility 2    | Cloaked Flight: Invisibility 2, once; Sonic Boom: Shatter 3 (DC 22), once
            adult-brass-dragon    | Scorching Ray 2 (+8)   |                      | Blazing Light: Scorching Ray 2 (+8)
            ancient-brass-dragon  | Scorching Ray 3 (+12)  |                      | Blazing Light: Scorching Ray 3 (+12)
            adult-bronze-dragon   | Guiding Bolt 2 (+10)   |                      | Guiding Light: Guiding Bolt 2 (+10)
            ancient-bronze-dragon | Guiding Bolt 2 (+14)   |                      | Guiding Light: Guiding Bolt 2 (+14)
            adult-copper-dragon   | Mind Spike 4 (DC 17)   | Mind Spike 4 (DC 17) | Mind Jolt: Mind Spike 4 (DC 17), once
            ancient-copper-dragon | Mind Spike 5 (DC 21)   | Mind Spike 5 (DC 21) | Mind Jolt: Mind Spike 4 (DC 21), once
            adult-gold-dragon     | Guiding Bolt 2 (+13)   | Flame Strike 5 (DC 21) 1/day | Guiding Light: Guiding Bolt 2 (+13)
            ancient-gold-dragon   | Guiding Bolt 4 (+16)   | Flame Strike 5 (DC 24) 1/day | Guiding Light: Guiding Bolt 4 (+16)
            adult-green-dragon    | Mind Spike 3 (DC 17)   | Mind Spike 3 (DC 17) | Mind Invasion: Mind Spike 3 (DC 17)
            ancient-green-dragon  | Mind Spike 5 (DC 21)   | Mind Spike 5 (DC 21) | Mind Invasion: Mind Spike 5 (DC 21)
            adult-red-dragon      | Scorching Ray 2 (+12)  | Command 2 (DC 20); Fireball 3 (DC 20) 1/day | Commanding Presence: Command 2 (DC 20), once; Fiery Rays: Scorching Ray 2 (+12), once
            ancient-red-dragon    | Scorching Ray 3 (+15)  | Command 2 (DC 23); Fireball 3 (DC 23) 1/day | Commanding Presence: Command 2 (DC 23), once; Fiery Rays: Scorching Ray 3 (+15), once
            adult-silver-dragon   | Ice Knife 1 (+11)      | Hold Monster 5 (DC 19); Ice Storm 4 (DC 19) 1/day | Chill: Hold Monster 5 (DC 19), once
            ancient-silver-dragon | Ice Knife 2 (+15)      | Hold Monster 5 (DC 23); Ice Storm 4 (DC 23) 1/day | Chill: Hold Monster 5 (DC 23), once
            adult-white-dragon    |                        |                      | Frightful Presence: Fear 3 (DC 14), once
            ancient-white-dragon  |                        |                      | Frightful Presence: Fear 3 (DC 18), once
            """)
    void aDragonCastsWhatItsStatBlockSaysWhereItSaysSo(String slug, String instead, String wholeAction, String legendary) {
        MonsterTemplate dragon = catalog.require(slug);
        assertThat(inPlaceOfAnAttack(dragon)).isEqualTo(split(instead));
        assertThat(withTheWholeAction(dragon)).isEqualTo(split(wholeAction));
        assertThat(asALegendaryAction(dragon)).isEqualTo(split(legendary));
        // The spell takes the place of one Rend and of no other part.
        long parts = dragon.routines().getFirst().slots().stream()
                .filter(s -> s.options().stream().anyMatch(a -> a.casting() != null) || s.saveActions().stream().anyMatch(a -> a.spell() != null))
                .count();
        assertThat(parts).isEqualTo(split(instead).size());
        assertThat(dragon.routines().getFirst().slots()).hasSize(3).allMatch(s -> s.options().getFirst().name().equals("Rend"));
    }

    @Test
    void noSpellOfADragonIsAGapButTheFlightThatGoesWithInvisibility() {
        Map<String, List<String>> gaps = new TreeMap<>();
        for (MonsterTemplate t : catalog.all()) {
            List<String> its = t.fidelity().gaps().stream().filter(g -> !g.section().equals(MonsterFidelity.SECTION_ON_FAIL)).map(Gap::name).toList();
            if (GROWN_DRAGON.matcher(t.slug()).matches() && !its.isEmpty()) {
                gaps.put(t.slug(), its);
            }
        }
        assertThat(gaps).containsOnly(Map.entry("adult-blue-dragon", List.of("Cloaked Flight")), Map.entry("ancient-blue-dragon", List.of("Cloaked Flight")));
    }

    /**
     * The other casters: what each casts of the fourteen spells, after its colon, and after the stroke what else of its list for a
     * fight is missing. One that casts nothing with its action Spellcasting has that action for a gap, and is not named here unless
     * a legendary option casts something.
     */
    @Test
    void theOtherCastersCastWhatOfTheirListsTheCatalogueHas() {
        List<String> casters = new ArrayList<>();
        for (MonsterTemplate t : catalog.all()) {
            TreeSet<String> cast = Stream.of(inPlaceOfAnAttack(t), withTheWholeAction(t), asALegendaryAction(t)).flatMap(List::stream)
                    .collect(Collectors.toCollection(TreeSet::new));
            if (!cast.isEmpty() && !GROWN_DRAGON.matcher(t.slug()).matches()) {
                List<String> missing = t.fidelity().gaps().stream()
                        .filter(g -> g.section().equals(MonsterFidelity.SECTION_SPELL)).map(Gap::name).toList();
                casters.add(t.slug() + ": " + String.join("; ", cast) + " / " + String.join(", ", missing));
            }
        }
        assertThat(casters).containsExactlyInAnyOrder(
                // These two only hide, and that is not enough for a list of spells to count as played.
                "archmage: Invisibility 2 / ",
                "green-hag: Invisibility 2 / ",
                "cultist-fanatic: Command 1 (DC 12) 2/day / Hold Person",
                "guardian-naga: Flame Strike 5 (DC 16) 1/day / Cure Wounds, True Seeing",
                "lich: Fireball 3 (DC 20); Frightening Gaze: Fear 3 (DC 20), once; Invisibility 2 / Lightning Bolt, Animate Dead, "
                        + "Dimension Door, Chain Lightning, Finger of Death, Power Word Kill",
                "mage: Fireball 3 (DC 14) 2/day / Mage Armor, Invisibility, Cone of Cold, Fly",
                "mummy-lord: Dread Command: Command 2 (DC 17), once / ",
                "vampire-bat: Beguile: Command 1 (DC 17), once / ",
                "vampire-mist: Beguile: Command 1 (DC 17), once / ",
                "vampire-vampire: Beguile: Command 1 (DC 17), once / ");
    }
}
