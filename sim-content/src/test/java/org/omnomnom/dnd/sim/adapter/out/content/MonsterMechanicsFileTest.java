package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.FlatDamage;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.LegendaryOption;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Regeneration;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Replacement;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Routine;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Row;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Step;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * The committed mechanics file: that it is what the generator makes of the bundled seeds, and that it says what the
 * stat blocks say for a sample of monsters of each kind.
 */
class MonsterMechanicsFileTest {

    private static final Map<String, MonsterMechanics> MECHANICS = MonsterMechanicsFile.load();

    private static final String REND = "Rend";
    private static final String BITE = "Bite";
    private static final String NON_COMBAT = MonsterMechanics.NON_COMBAT;

    private static MonsterMechanics of(String slug) {
        return MECHANICS.get(slug);
    }

    private static Step attacks(int count, String... names) {
        return new Step(count, List.of(names), List.of());
    }

    @Test
    void theCommittedFileIsWhatTheGeneratorMakesOfTheSeeds() throws IOException {
        String committed;
        try (InputStream in = MonsterMechanicsFile.class.getResourceAsStream(MonsterMechanicsFile.RESOURCE)) {
            committed = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThat(MonsterMechanicsGenerator.generate())
                .as("the mechanics file is stale: run ./gradlew :sim-content:generateMonsterMechanics and commit the result")
                .isEqualTo(committed);
    }

    @Test
    void everySeedMonsterHasAnEntry() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            List<String> slugs = source.monsterSources().stream().map(s -> s.monster().monsterSlug()).toList();
            assertThat(slugs).hasSize(341);
            assertThat(MECHANICS.keySet()).containsExactlyInAnyOrderElementsOf(slugs);
            assertThat(source.monsterSources()).allMatch(s -> s.mechanics() == of(s.monster().monsterSlug())
                    || s.mechanics().equals(of(s.monster().monsterSlug())));
        }
    }

    @Test
    void theSourceReadsEachMonstersCreatureType() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            Map<String, String> types = new java.util.HashMap<>();
            for (MonsterSource s : source.monsterSources()) {
                types.put(s.monster().monsterSlug(), s.monster().creatureType());
            }
            assertThat(types).doesNotContainValue(null);
            assertThat(types).containsEntry("knight", "Humanoid").containsEntry("hezrou", "Fiend")
                    .containsEntry("goblin-warrior", "Fey").containsEntry("young-red-dragon", "Dragon");
        }
    }

    @Test
    void readsMultiattacks() {
        assertThat(of("hezrou").routines()).containsExactly(new Routine(List.of(attacks(3, REND)), null));
        assertThat(of("tyrannosaurus-rex").routines()).containsExactly(new Routine(List.of(attacks(1, BITE), attacks(1, "Tail")), null));
        assertThat(of("hill-giant").routines()).containsExactly(new Routine(List.of(attacks(2, "Tree Club", "Trash Lob")), null));
        assertThat(of("barbed-devil").routines()).containsExactly(
                new Routine(List.of(attacks(1, "Claws"), attacks(1, "Tail")), null),
                new Routine(List.of(attacks(2, "Hurl Flame")), null));
        assertThat(of("goblin-warrior").routines()).isEmpty();
    }

    @Test
    void readsTheConditionOnAnAlternative() {
        assertThat(of("clay-golem").routines()).containsExactly(
                new Routine(List.of(attacks(2, "Slam")), null),
                new Routine(List.of(attacks(3, "Slam")), "if it used Hasten this turn"));
    }

    @Test
    void readsSwapsAndNamesASpellByTheActionThatCastsIt() {
        assertThat(of("werewolf-hybrid").replacements()).containsExactly(new Replacement(1, null, List.of(BITE), List.of()));
        assertThat(of("guardian-naga").replacements()).containsExactly(new Replacement(0, null, List.of(), List.of("Poisonous Spittle")));
        assertThat(of("chimera").replacements()).containsExactly(new Replacement(1, "Claw", List.of(), List.of("Fire Breath")));
        assertThat(of("adult-red-dragon").replacements()).containsExactly(new Replacement(1, null, List.of(), List.of("Spellcasting")));
        assertThat(of("ancient-gold-dragon").replacements())
                .containsExactly(new Replacement(1, null, List.of(), List.of("Spellcasting", "Weakening Breath")));
    }

    @Test
    void usesOfOtherActionsAreNamedByTheirRows() {
        // The Multiattack says "Entangling Rope"; the row is "Entangling Rope (Requires Magic Rope)".
        assertThat(of("erinyes").routines()).containsExactly(new Routine(
                List.of(attacks(3, "Withering Sword"), new Step(1, List.of(), List.of("Entangling Rope (Requires Magic Rope)"))), null));
        assertThat(of("kraken").routines().get(0).steps().get(1))
                .isEqualTo(new Step(1, List.of(), List.of("Fling", "Lightning Strike", "Swallow")));
    }

    @Test
    void whatTheGrammarCannotReadIsTranscribedByHand() {
        assertThat(of("hydra").routines()).containsExactly(new Routine(List.of(attacks(5, BITE)), null));
        // A lycanthrope's forms share one Multiattack text; each form keeps the attacks it has.
        assertThat(of("werebear-hybrid").routines()).containsExactly(new Routine(List.of(attacks(2, "Handaxe", REND)), null));
        assertThat(of("werebear-human").routines()).containsExactly(new Routine(List.of(attacks(2, "Handaxe")), null));
        assertThat(of("werebear-human").replacements()).isEmpty();
        assertThat(of("werebear-bear").routines()).containsExactly(new Routine(List.of(attacks(2, REND)), null));
        assertThat(of("werebear-bear").replacements()).containsExactly(new Replacement(1, null, List.of(BITE), List.of()));
    }

    @Test
    void readsLegendaryActionsThatAttack() {
        MonsterMechanics dragon = of("adult-red-dragon");
        assertThat(dragon.legendaryUses()).isEqualTo(3);
        assertThat(dragon.legendaryOptions()).containsExactly(
                new LegendaryOption("Commanding Presence", List.of(), false, 0, false),
                new LegendaryOption("Fiery Rays", List.of(), false, 0, false),
                new LegendaryOption("Pounce", List.of(REND), true, 0, true));
        assertThat(of("unicorn").legendaryOptions())
                .contains(new LegendaryOption("Charging Horn", List.of("Radiant Horn"), true, 0, false));
        assertThat(of("sphinx-of-lore").legendaryOptions())
                .contains(new LegendaryOption("Arcane Prowl", List.of("Claw"), false, 30, false));
        assertThat(of("mummy-lord").legendaryOptions())
                .contains(new LegendaryOption("Necrotic Strike", List.of("Rotting Fist", "Channel Negative Energy"), false, 0, false));
        assertThat(of("tarrasque").legendaryOptions())
                .contains(new LegendaryOption("Onslaught", List.of("Claw", "Tail"), true, 0, true));
    }

    @Test
    void theYoungRedDragonHasNoLegendaryActions() {
        // The reference engine gave it three; its stat block has none.
        assertThat(of("young-red-dragon").legendaryUses()).isZero();
        assertThat(of("young-red-dragon").legendaryOptions()).isEmpty();
        assertThat(MECHANICS.values().stream().filter(m -> m.legendaryUses() > 0)).hasSize(32);
    }

    @Test
    void notesPlainNumberDamageTheSeedLeavesOut() {
        assertThat(of("rat").flatDamage()).containsExactly(Map.entry(BITE, new FlatDamage(1, DamageType.PIERCING)));
        assertThat(of("giant-fire-beetle").flatDamage()).containsExactly(Map.entry(BITE, new FlatDamage(1, DamageType.FIRE)));
        // Mixed with dice: "1 Piercing damage plus 2 (1d4) Poison damage".
        assertThat(of("spider").flatDamage()).containsExactly(Map.entry(BITE, new FlatDamage(1, DamageType.PIERCING)));
        assertThat(of("cultist").flatDamage()).containsExactly(Map.entry("Ritual Sickle", new FlatDamage(1, DamageType.NECROTIC)));
        assertThat(MECHANICS.values().stream().mapToInt(m -> m.flatDamage().size()).sum()).isEqualTo(22);
    }

    @Test
    void notesDamageRowsDealtOnlyUnderACondition() {
        // "plus 2 (1d4) Slashing damage if the attack roll had Advantage"
        assertThat(of("goblin-warrior").conditionalDamage())
                .containsOnly(Map.entry("Scimitar", List.of(1)), Map.entry("Shortbow", List.of(1)));
        // "7 (1d8 + 3) Piercing damage (dash) or 12 (2d8 + 3) Piercing damage if the target is Grappled (dash) plus 4 (1d8) Acid damage"
        assertThat(of("mimic").conditionalDamage()).containsExactly(Map.entry(BITE, List.of(1)));
        // "1 Bludgeoning damage, or 2 (1d4) Bludgeoning damage if the goat moved 20+ feet": the seed holds only the latter.
        assertThat(of("goat").conditionalDamage()).containsExactly(Map.entry("Ram", List.of(0)));
        assertThat(of("goat").flatDamage()).containsExactly(Map.entry("Ram", new FlatDamage(1, DamageType.BLUDGEONING)));
        assertThat(of("hezrou").conditionalDamage()).isEmpty();
        assertThat(MECHANICS.values().stream().mapToInt(m -> m.conditionalDamage().size()).sum()).isEqualTo(31);
    }

    @Test
    void notesAttacksThatAreNotAtWillAndWhatHitsDoBeyondDamage() {
        assertThat(of("ape").limitedUse()).containsExactly(Map.entry("Rock", "Recharge 6-6"));
        assertThat(of("minotaur-of-baphomet").limitedUse()).containsExactly(Map.entry("Gore", "Recharge 5-6"));
        assertThat(MECHANICS.values().stream().mapToInt(m -> m.limitedUse().size()).sum()).isEqualTo(2);

        assertThat(of("tyrannosaurus-rex").riders())
                .containsOnly(Map.entry(BITE, List.of("grappled", "restrained")), Map.entry("Tail", List.of("prone")));
        assertThat(of("hezrou").riders()).isEmpty();
    }

    @Test
    void readsRegenerationAndWhatStopsIt() {
        assertThat(of("troll").regeneration()).isEqualTo(new Regeneration(15, List.of(DamageType.ACID, DamageType.FIRE)));
        assertThat(of("troll-limb").regeneration()).isEqualTo(new Regeneration(5, List.of(DamageType.ACID, DamageType.FIRE)));
        // "... if it has at least 1 Hit Point": nothing stops these.
        assertThat(of("oni").regeneration()).isEqualTo(new Regeneration(10, List.of()));
        assertThat(of("shield-guardian").regeneration()).isEqualTo(new Regeneration(10, List.of()));
        assertThat(of("troll").rows()).contains(new Row("trait", "Regeneration", MonsterMechanics.REGENERATION));
        assertThat(MECHANICS.values().stream().filter(m -> m.regeneration() != null)).hasSize(4);
        assertThat(of("ogre").regeneration()).isNull();
    }

    @Test
    void givesEveryOtherRowAKind() {
        assertThat(of("hezrou").rows()).containsExactly(
                new Row("trait", "Demonic Restoration", NON_COMBAT),
                new Row("trait", "Magic Resistance", "other"),
                new Row("trait", "Stench", "save"),
                new Row("bonus-action", "Leap", "other"));
        assertThat(of("adult-red-dragon").rows()).contains(
                new Row("action", "Fire Breath", "save"), new Row("action", "Spellcasting", "spell"));
        assertThat(of("knight").rows()).contains(new Row("reaction", "Parry", "other"));
    }

    @Test
    void aRowCanMatterForOneMonsterAndNotForAnother() {
        // A werewolf's Shape-Shift keeps its statistics; a vampire's turns it into a bat or mist.
        assertThat(of("werewolf-wolf").rows()).contains(new Row("bonus-action", "Shape-Shift", NON_COMBAT));
        assertThat(of("vampire-vampire").rows()).contains(new Row("bonus-action", "Shape-Shift", "other"));
    }
}
