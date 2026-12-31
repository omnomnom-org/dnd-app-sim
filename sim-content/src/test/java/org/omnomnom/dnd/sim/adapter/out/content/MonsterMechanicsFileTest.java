package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.AfterCharge;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.ForcedMove;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Spell;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.SpellOption;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Aura;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.ConditionalDamage;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Effect;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.FlatDamage;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Grip;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.LegendaryOption;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Move;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.OnHit;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Regeneration;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Replacement;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Routine;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Row;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.SaveAction;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Shape;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Step;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Trait;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import tools.jackson.databind.json.JsonMapper;

/**
 * The committed mechanics file: that it is what the generator makes of the bundled seeds, and that it says what the
 * stat blocks say for a sample of monsters of each kind.
 */
class MonsterMechanicsFileTest {

    private static final Map<String, MonsterMechanics> MECHANICS = MonsterMechanicsFile.load();

    private static final String REND = "Rend";
    private static final String BITE = "Bite";
    private static final String NON_COMBAT = MonsterMechanics.NON_COMBAT;

    private static final String ACTION = "action";
    private static final String BONUS_ACTION = "bonus-action";
    private static final String LEGENDARY_ACTION = "legendary-action";
    private static final String TRAIT = "trait";
    private static final String REACTION = "reaction";
    private static final String NO_DAMAGE = "no-damage";
    private static final String NONE = "none";

    private static MonsterMechanics of(String slug) {
        return MECHANICS.get(slug);
    }

    private static Step attacks(int count, String... names) {
        return new Step(count, List.of(names), List.of());
    }

    private static SaveAction save(String slug, String name) {
        return of(slug).saveActions().stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow();
    }

    /** A save action that deals its damage and nothing else, and that the engine can play. */
    private static Effect gives(Rider.Until until, Condition... conditions) {
        return new Effect(Set.of(conditions), until, null, false, null, Limits.NONE, false);
    }

    private static Effect moves(ForcedMove move) {
        return gives(Rider.Until.OPEN).moving(move);
    }

    private static ForcedMove pushed(int ft) {
        return new ForcedMove(ForcedMove.Way.AWAY, ft);
    }

    /** A Speed that is lower until the end of the target's next turn. */
    private static Effect slows(Limits.Speed speed) {
        return new Effect(Set.of(), Rider.Until.END_OF_TARGET_TURN, null, false, null, Limits.NONE.withSpeed(speed), false);
    }

    private static SaveAction damageOnly(String section, String name, Shape shape, int sizeFt, int widthFt, int rangeFt, boolean half) {
        return new SaveAction(section, name, shape, sizeFt, widthFt, rangeFt, half, List.of(), false, false, List.of(), List.of(), null, false, null, null);
    }

    private static List<SaveAction> allSaveActions() {
        return MECHANICS.values().stream().flatMap(m -> m.saveActions().stream()).toList();
    }

    private static Map<String, Long> count(java.util.function.Function<SaveAction, String> key) {
        return allSaveActions().stream().collect(Collectors.groupingBy(key, Collectors.counting()));
    }

    private static MonsterMechanics parse(String singleQuoted) {
        String file = "{'monsters':{'m':" + singleQuoted + "}}";
        return MonsterMechanicsFile.parse(JsonMapper.builder().build().readTree(file.replace('\'', '"'))).get("m");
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
            assertThat(slugs).hasSize(342);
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
    void readsSwapsForAttacksAbilitiesAndSpells() {
        assertThat(of("werewolf-hybrid").replacements()).containsExactly(new Replacement(1, null, List.of(BITE), List.of()));
        assertThat(of("guardian-naga").replacements()).containsExactly(new Replacement(0, null, List.of(), List.of("Poisonous Spittle")));
        assertThat(of("chimera").replacements()).containsExactly(new Replacement(1, "Claw", List.of(), List.of("Fire Breath")));
        assertThat(of("adult-red-dragon").replacements()).containsExactly(
                new Replacement(1, null, List.of(), List.of(), List.of(new Spell("Scorching Ray", 2))));
        assertThat(of("ancient-gold-dragon").replacements())
                .containsExactly(new Replacement(1, null, List.of(), List.of("Weakening Breath"), List.of(new Spell("Guiding Bolt", 4))));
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
                new LegendaryOption("Commanding Presence", List.of(), false, 0, false, null, true, new SpellOption(new Spell("Command", 2), false, null, false)),
                new LegendaryOption("Fiery Rays", List.of(), false, 0, false, null, true, new SpellOption(new Spell("Scorching Ray", 2), false, null, false)),
                new LegendaryOption("Pounce", List.of(REND), true, 0, true, null, false));
        assertThat(of("unicorn").legendaryOptions())
                .contains(new LegendaryOption("Charging Horn", List.of("Radiant Horn"), true, 0, false, null, false));
        assertThat(of("sphinx-of-lore").legendaryOptions())
                .contains(new LegendaryOption("Arcane Prowl", List.of("Claw"), false, 30, false, null, false));
        assertThat(of("mummy-lord").legendaryOptions())
                .contains(new LegendaryOption("Necrotic Strike", List.of("Rotting Fist", "Channel Negative Energy"), false, 0, false, null, false));
        assertThat(of("tarrasque").legendaryOptions())
                .contains(new LegendaryOption("Onslaught", List.of("Claw", "Tail"), true, 0, true, null, false));
    }

    /** "The kraken uses Lightning Strike." "The mummy uses Dreadful Glare. The mummy can't take this action again until ...". */
    @Test
    void readsLegendaryActionsThatUseAnActionByName() {
        assertThat(of("kraken").legendaryOptions())
                .contains(new LegendaryOption("Storm Bolt", List.of(), false, 0, false, "Lightning Strike", false));
        assertThat(of("mummy-lord").legendaryOptions())
                .contains(new LegendaryOption("Glare", List.of(), false, 0, false, "Dreadful Glare", true));
        assertThat(MECHANICS.values().stream().flatMap(m -> m.legendaryOptions().stream()).filter(o -> o.use() != null || o.oncePerRound() && o.cast() == null))
                .extracting(LegendaryOption::name).containsExactlyInAnyOrder("Storm Bolt", "Glare");
        // "... it uses Consume Memories and regains 5 (1d10) Hit Points."
        assertThat(of("aboleth").legendaryOptions()).contains(new LegendaryOption("Psychic Drain", List.of(), false, 0, false, null, false));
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
        assertThat(MECHANICS.values().stream().mapToInt(m -> m.flatDamage().size()).sum()).isEqualTo(23);
    }

    @Test
    void notesDamageRowsDealtOnlyUnderACondition() {
        // "plus 2 (1d4) Slashing damage if the attack roll had Advantage"
        List<ConditionalDamage> onAdvantage = List.of(new ConditionalDamage(1, AttackWhen.ADVANTAGE, false));
        assertThat(of("goblin-warrior").conditionalDamage())
                .containsOnly(Map.entry("Scimitar", onAdvantage), Map.entry("Shortbow", onAdvantage));
        // "7 (1d8 + 3) Piercing damage (dash) or 12 (2d8 + 3) Piercing damage if the target is Grappled (dash) plus 4 (1d8) Acid damage"
        assertThat(of("mimic").conditionalDamage()).containsExactly(Map.entry(BITE, List.of(new ConditionalDamage(1, AttackWhen.TARGET_HELD, true))));
        // "11 (2d6 + 4) Piercing damage, or 18 (4d6 + 4) Piercing damage if the chimera had Advantage on the attack roll"
        assertThat(of("chimera").conditionalDamage()).containsExactly(Map.entry(BITE, List.of(new ConditionalDamage(1, AttackWhen.ADVANTAGE, true))));
        assertThat(of("blood-hawk").conditionalDamage()).containsExactly(
                Map.entry("Beak", List.of(new ConditionalDamage(1, AttackWhen.TARGET_BLOODIED, true))));
        // "8 (1d8 + 4) Piercing damage (dash) or 6 (1d4 + 4) Piercing damage if the swarm is Bloodied (dash) plus 10 (3d6) Poison damage"
        assertThat(of("swarm-of-venomous-snakes").conditionalDamage()).containsExactly(
                Map.entry("Bites", List.of(new ConditionalDamage(1, AttackWhen.SELF_BLOODIED, true))));
        // "1 Bludgeoning damage, or 2 (1d4) Bludgeoning damage if the goat moved 20+ feet": the seed holds only the latter.
        assertThat(of("goat").conditionalDamage()).containsExactly(Map.entry("Ram", List.of(new ConditionalDamage(0, new AfterCharge(20), true))));
        // "the target takes an extra 3 (1d6) Piercing damage and has the Prone condition" on a hit after a charge
        assertThat(of("boar").conditionalDamage()).containsExactly(Map.entry("Gore", List.of(new ConditionalDamage(1, new AfterCharge(20), false))));
        // What the stirge does once it is attached to somebody is not played.
        assertThat(of("stirge").conditionalDamage()).containsExactly(Map.entry("Proboscis", List.of(new ConditionalDamage(1, null, false))));
        assertThat(of("goat").flatDamage()).containsExactly(Map.entry("Ram", new FlatDamage(1, DamageType.BLUDGEONING)));
        assertThat(of("hezrou").conditionalDamage()).isEmpty();
        assertThat(MECHANICS.values().stream().mapToInt(m -> m.conditionalDamage().size()).sum()).isEqualTo(31);
    }

    @Test
    void notesAttacksThatAreNotAtWillAndWhatHitsDoBeyondDamage() {
        assertThat(of("ape").limitedUse()).containsExactly(Map.entry("Rock", "Recharge 6-6"));
        assertThat(of("minotaur-of-baphomet").limitedUse()).containsExactly(Map.entry("Gore", "Recharge 5-6"));
        assertThat(MECHANICS.values().stream().mapToInt(m -> m.limitedUse().size()).sum()).isEqualTo(2);

        assertThat(of("tyrannosaurus-rex").onHit()).containsOnly(
                Map.entry(BITE, new OnHit(List.of(new Effect(Set.of(Condition.GRAPPLED, Condition.RESTRAINED), Rider.Until.OPEN, null, false,
                        new Grip(17, 1, false, "Tail"), Limits.NONE, false)), List.of())),
                Map.entry("Tail", new OnHit(List.of(gives(Rider.Until.OPEN, Condition.PRONE)), List.of())));
        // Everything of the goblin's scimitar is damage, and all of it is read.
        assertThat(of("goblin-warrior").onHit()).isEmpty();
        assertThat(of("boar").onHit()).containsExactly(
                Map.entry("Gore", new OnHit(List.of(gives(Rider.Until.OPEN, Condition.PRONE).after(new AfterCharge(20))), List.of())));
        assertThat(of("stirge").onHit()).containsExactly(Map.entry("Proboscis", new OnHit(List.of(), List.of("extra-damage"))));
        assertThat(of("hezrou").onHit()).isEmpty();
    }

    @Test
    void readsWhenAnAttackRollsWithAdvantage() {
        assertThat(of("bugbear-warrior").onHit()).containsEntry("Light Hammer", new OnHit(List.of(), List.of(), AttackWhen.TARGET_HELD));
        assertThat(of("piranha").onHit()).containsExactly(Map.entry(BITE, new OnHit(List.of(), List.of(), AttackWhen.TARGET_HURT)));
        assertThat(of("doppelganger").onHit()).containsExactly(Map.entry("Slam", new OnHit(List.of(), List.of(), AttackWhen.FIRST_ROUND)));
        assertThat(of("ankheg").onHit().get(BITE).advantageWhen()).isEqualTo(AttackWhen.TARGET_HELD);
        assertThat(MECHANICS.values().stream().flatMap(m -> m.onHit().values().stream()).filter(hit -> hit.advantageWhen() != null)).hasSize(9);
    }

    /** What the engine plays of the traits and reactions: how many stat blocks have each, and what it says there. */
    @Test
    void recognizesTheTraitsTheEnginePlays() {
        Map<String, Integer> byTrait = new TreeMap<>();
        MECHANICS.values().forEach(m -> m.rows().stream().filter(row -> row.trait() != null)
                .forEach(row -> byTrait.merge(row.kind(), 1, Integer::sum)));
        assertThat(byTrait).containsOnly(
                Map.entry("legendary-resistance", 34), Map.entry("magic-resistance", 34), Map.entry("greater-magic-resistance", 1),
                Map.entry("pack-tactics", 20), Map.entry("bloodied-fury", 1), Map.entry("bloodied-melee-fury", 1),
                Map.entry("bloodied-frenzy", 1), Map.entry("blood-frenzy", 1), Map.entry("blurred-form", 1), Map.entry("agile", 2),
                Map.entry("undead-fortitude", 2), Map.entry("absorption", 4), Map.entry("parry", 8),
                Map.entry("charge", 2), Map.entry("rampage", 2), Map.entry("teleport", 4),
                Map.entry("disengage-or-hide", 6), Map.entry("dash-disengage-or-hide", 2), Map.entry("dash-or-disengage", 2));
        assertThat(of("tiger").rows()).contains(
                new Row("bonus-action", "Nimble Escape", "disengage-or-hide", Trait.Plain.DISENGAGES_OR_HIDES));
        assertThat(of("tarrasque").rows()).contains(
                new Row("trait", "Legendary Resistance", "legendary-resistance", new Trait.LegendaryResistance(6)));
        assertThat(of("clay-golem").rows()).contains(new Row("trait", "Acid Absorption", "absorption", new Trait.Absorption(DamageType.ACID)));
        assertThat(of("pirate-captain").rows()).contains(new Row("reaction", "Riposte", "parry", new Trait.Parry(3, "Rapier")));
        assertThat(of("nalfeshnee").rows()).contains(new Row("action", "Teleport", "teleport", new Move.Teleport(120)));
        assertThat(of("gnoll-warrior").rows()).containsExactly(new Row("bonus-action", "Rampage", "rampage", new Move.Rampage("Rend")));
        assertThat(of("rakshasa").rows()).contains(
                new Row("trait", "Greater Magic Resistance", "greater-magic-resistance", Trait.Plain.GREATER_MAGIC_RESISTANCE));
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
                new Row("trait", "Magic Resistance", "magic-resistance", Trait.Plain.MAGIC_RESISTANCE),
                new Row("trait", "Stench", "save"),
                new Row("bonus-action", "Leap", NON_COMBAT));
        assertThat(of("adult-red-dragon").rows()).contains(
                new Row("action", "Fire Breath", "save"), new Row("action", "Spellcasting", "spell"));
        assertThat(of("knight").rows()).contains(new Row("reaction", "Parry", "parry", new Trait.Parry(2, null)));
    }

    @Test
    void aRowCanMatterForOneMonsterAndNotForAnother() {
        // A werewolf's Shape-Shift keeps its statistics; a vampire's turns it into a bat or mist.
        assertThat(of("werewolf-wolf").rows()).contains(new Row("bonus-action", "Shape-Shift", NON_COMBAT));
        assertThat(of("vampire-vampire").rows()).contains(new Row("bonus-action", "Shape-Shift", "other"));
    }

    // ---- actions that force a saving throw -----------------------------------------------------

    @Test
    void readsBreathWeaponsAsConesAndLines() {
        assertThat(of("young-red-dragon").saveActions())
                .containsExactly(damageOnly(ACTION, "Fire Breath", Shape.CONE, 30, 0, 0, true));
        // "each creature in a 60-foot-long, 5-footwide Line": the seed's typo is read.
        assertThat(save("adult-black-dragon", "Acid Breath")).isEqualTo(damageOnly(ACTION, "Acid Breath", Shape.LINE, 60, 5, 0, true));
        assertThat(save("ancient-blue-dragon", "Lightning Breath"))
                .isEqualTo(damageOnly(ACTION, "Lightning Breath", Shape.LINE, 120, 10, 0, true));
        assertThat(save("tarrasque", "Thunderous Bellow")).isEqualTo(new SaveAction(
                ACTION, "Thunderous Bellow", Shape.CONE, 150, 0, 0, true, List.of(), false, false, 
                List.of(gives(Rider.Until.END_OF_TARGET_TURN, Condition.DEAFENED, Condition.FRIGHTENED)), List.of(), null, false, null, null));
    }

    @Test
    void readsLegendarySaveActions() {
        assertThat(save("lich", "Disrupt Life")).isEqualTo(new SaveAction(
                LEGENDARY_ACTION, "Disrupt Life", Shape.EMANATION, 20, 0, 0, true, List.of(), true, false, List.of(), List.of(), null, false,
                TargetState.NOT_UNDEAD, null));
        // Its text sets no limit on taking it again.
        assertThat(save("adult-bronze-dragon", "Thunderclap")).isEqualTo(new SaveAction(
                LEGENDARY_ACTION, "Thunderclap", Shape.SPHERE, 20, 0, 90, false, List.of(), false, false,
                List.of(gives(Rider.Until.END_OF_TARGET_TURN, Condition.DEAFENED)), List.of(), null, false, null, null));
        assertThat(save("adult-white-dragon", "Freezing Burst")).isEqualTo(new SaveAction(
                LEGENDARY_ACTION, "Freezing Burst", Shape.SPHERE, 30, 0, 120, false, List.of(), true, false,
                List.of(slows(Limits.Speed.ZERO)), List.of(), null, false, null, null));
        assertThat(save("adult-silver-dragon", "Cold Gale")).isEqualTo(new SaveAction(
                LEGENDARY_ACTION, "Cold Gale", Shape.LINE, 60, 10, 0, true, List.of(), true, false,
                List.of(moves(pushed(30))), List.of(), null, false, null, null));
        assertThat(save("adult-brass-dragon", "Scorching Sands")).isEqualTo(new SaveAction(
                LEGENDARY_ACTION, "Scorching Sands", Shape.SINGLE, 0, 0, 120, false, List.of(), true, false,
                List.of(slows(Limits.Speed.HALVED)), List.of(), null, false, null, null));
    }

    @Test
    void readsSingleTargetsSpheresAndCylinders() {
        assertThat(of("kraken").saveActions()).contains(damageOnly(ACTION, "Lightning Strike", Shape.SINGLE, 0, 0, 120, true));
        assertThat(save("satyr", "Mockery")).isEqualTo(damageOnly(ACTION, "Mockery", Shape.SINGLE, 0, 0, 90, false));
        assertThat(save("planetar", "Holy Burst")).isEqualTo(new SaveAction(
                ACTION, "Holy Burst", Shape.SPHERE, 20, 0, 120, true, List.of(), false, false, List.of(), List.of(), null, false, TargetState.ENEMY, null));
        // A cylinder is a sphere of its radius; the ape's point is named in the sentence before the save.
        assertThat(save("storm-giant", "Lightning Storm")).isEqualTo(damageOnly(ACTION, "Lightning Storm", Shape.SPHERE, 10, 0, 500, true));
        assertThat(save("giant-ape", "Boulder Toss")).isEqualTo(new SaveAction(
                ACTION, "Boulder Toss", Shape.SPHERE, 5, 0, 90, true, List.of(), false, false,
                List.of(gives(Rider.Until.OPEN, Condition.PRONE)), List.of(), null, false, null, null));
        // One of six bonus actions the engine can play; its fear ends in a way that is not read.
        assertThat(save("nalfeshnee", "Horror Nimbus")).isEqualTo(new SaveAction(
                BONUS_ACTION, "Horror Nimbus", Shape.EMANATION, 15, 0, 0, false, List.of(), false, true, List.of(), List.of("frightened"), null, false, null, null));
    }

    @Test
    void saysWhyAnActionCannotBePlayed() {
        // no damage on a failure
        assertThat(save("kraken", "Toxic Ink")).isEqualTo(new SaveAction(
                LEGENDARY_ACTION, "Toxic Ink", Shape.EMANATION, 15, 0, 0, false, List.of(), true, false,
                List.of(gives(Rider.Until.END_OF_SOURCE_TURN, Condition.BLINDED, Condition.POISONED)), List.of("other"), NO_DAMAGE, false, null, null));
        // creatures in its own space
        assertThat(save("air-elemental", "Whirlwind")).isEqualTo(new SaveAction(
                ACTION, "Whirlwind", null, 0, 0, 0, true, List.of(), false, false,
                List.of(gives(Rider.Until.OPEN, Condition.PRONE).moving(pushed(20))), List.of(), "own-space", false, null, null));
        // what happens when it dies is played; what the trigger of a reaction sets off is not
        assertThat(save("magmin", "Death Burst")).isEqualTo(new SaveAction(
                TRAIT, "Death Burst", Shape.EMANATION, 10, 0, 0, true, List.of(), false, false, List.of(), List.of(), null, true, null, null));
        assertThat(save("stone-giant", "Deflect Missile")).isEqualTo(new SaveAction(
                REACTION, "Deflect Missile", Shape.SINGLE, 0, 0, 60, false, List.of(), false, false, List.of(), List.of(), "trigger", false, null, null));
        // the target must already be Charmed by it
        assertThat(save("succubus", "Draining Kiss")).isEqualTo(new SaveAction(
                ACTION, "Draining Kiss", Shape.SINGLE, 0, 0, 5, true, List.of(), false, false, List.of(), List.of("max-hp"), "target-condition", false, null, null));
        // it teleports first
        assertThat(save("solar", "Radiant Teleport")).isEqualTo(new SaveAction(
                LEGENDARY_ACTION, "Radiant Teleport", Shape.EMANATION, 10, 0, 0, true, List.of(), false, false, List.of(), List.of(), "preamble", false, null, null));
    }

    /** What a creature saves against when it starts its turn near the monster: three of them wherever it is, one while it can act. */
    @Test
    void readsTheAurasThatATurnStartsIn() {
        Map<String, Aura> auras = new java.util.TreeMap<>();
        MECHANICS.forEach((slug, m) -> m.saveActions().stream().filter(s -> s.aura() != null).forEach(s -> auras.put(slug + " / " + s.name(), s.aura())));
        assertThat(auras).containsExactly(
                Map.entry("ghast / Stench", Aura.ALWAYS), Map.entry("hezrou / Stench", Aura.ALWAYS),
                Map.entry("pit-fiend / Fear Aura", Aura.UNLESS_INCAPACITATED), Map.entry("sea-hag / Vile Appearance", Aura.ALWAYS));
        // "The pit fiend emanates an aura in a 20foot Emanation": the seed's typo is read.
        assertThat(save("pit-fiend", "Fear Aura")).isEqualTo(new SaveAction(
                TRAIT, "Fear Aura", Shape.EMANATION, 20, 0, 0, false, List.of(), false, true,
                List.of(gives(Rider.Until.START_OF_TARGET_TURN, Condition.FRIGHTENED)), List.of(), null, false, TargetState.ENEMY, Aura.UNLESS_INCAPACITATED));
        // "Any Beast or Humanoid that starts its turn within 30 feet of the hag and can see the hag's true form."
        assertThat(save("sea-hag", "Vile Appearance").sizeFt()).isEqualTo(30);
        assertThat(save("hezrou", "Stench").immuneOnSuccess()).isFalse();
    }

    @Test
    void refusesAnAuraThatIsNoTraitAroundTheMonster() {
        String around = "'section':'trait','shape':'emanation','sizeFt':10,'onSuccess':'none'";
        assertThat(parse("{'saves':{'A':{" + around + ",'aura':'always'}}}").saveActions().get(0).aura()).isEqualTo(Aura.ALWAYS);
        for (String entry : List.of(around + ",'aura':''", around + ",'aura':true", around + ",'aura':'ALWAYS'", around + ",'aura':null",
                around + ",'aura':'always','onDeath':true", around + ",'aura':'always','unsupported':'trigger'",
                around.replace("trait", "action") + ",'aura':'always'",
                "'section':'trait','shape':'cone','sizeFt':10,'onSuccess':'none','aura':'always'")) {
            assertThatThrownBy(() -> parse("{'saves':{'A':{" + entry + "}}}")).as(entry)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("m / A").hasMessageContaining("aura");
        }
    }

    /**
     * "One creature within 5 feet that has the Prone condition", "one creature Grappled by the chuul", "each creature that isn't
     * currently affected by this breath": 13 rows, and nobody else is a target. Ten more take some or all of the monster's own side
     * out of an area.
     */
    @Test
    void saysWhatStateATargetMustBeIn() {
        assertThat(save("elephant", "Trample")).isEqualTo(new SaveAction(
                BONUS_ACTION, "Trample", Shape.SINGLE, 0, 0, 5, true, List.of(), false, false, List.of(), List.of(), null, false, TargetState.PRONE, null));
        // By hand: the throw, and whoever it lands on, are not played.
        assertThat(save("kraken", "Fling")).isEqualTo(new SaveAction(
                ACTION, "Fling", Shape.SINGLE, 0, 0, 30, true, List.of(), false, false,
                List.of(gives(Rider.Until.OPEN, Condition.PRONE)), List.of("forced-movement"), null, false, TargetState.HELD_BY_SELF, null));
        assertThat(save("adult-gold-dragon", "Weakening Breath")).isEqualTo(new SaveAction(
                ACTION, "Weakening Breath", Shape.CONE, 60, 0, 0, false, List.of(), false, false,
                List.of(new Effect(Set.of(), Rider.Until.MINUTE, null, true, null,
                        Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, true, Dice.of(1, 6))), false)),
                List.of(), null, false, TargetState.NOT_UNDER_IT, null));
        Map<String, TargetState> asking = new java.util.TreeMap<>();
        MECHANICS.forEach((slug, m) -> m.saveActions().stream().filter(s -> s.targetNeeds() != null)
                .forEach(s -> asking.put(slug + " / " + s.name(), s.targetNeeds())));
        assertThat(asking).containsExactly(
                Map.entry("aboleth / Consume Memories", TargetState.HELD_BY_SELF),
                Map.entry("adult-gold-dragon / Weakening Breath", TargetState.NOT_UNDER_IT),
                Map.entry("ancient-gold-dragon / Weakening Breath", TargetState.NOT_UNDER_IT),
                Map.entry("chuul / Paralyzing Tentacles", TargetState.HELD_BY_SELF),
                Map.entry("elephant / Trample", TargetState.PRONE),
                Map.entry("ghost / Horrific Visage", TargetState.NOT_UNDEAD),
                Map.entry("glabrezu / Pummel", TargetState.HELD_BY_SELF),
                Map.entry("gold-dragon-wyrmling / Weakening Breath", TargetState.NOT_UNDER_IT),
                Map.entry("gorgon / Trample", TargetState.PRONE),
                Map.entry("kraken / Fling", TargetState.HELD_BY_SELF),
                Map.entry("lich / Disrupt Life", TargetState.NOT_UNDEAD),
                Map.entry("mammoth / Trample", TargetState.PRONE),
                Map.entry("otyugh / Tentacle Slam", TargetState.HELD_BY_SELF),
                Map.entry("pit-fiend / Fear Aura", TargetState.ENEMY),
                Map.entry("planetar / Holy Burst", TargetState.ENEMY),
                Map.entry("rakshasa / Baleful Command", TargetState.ENEMY),
                Map.entry("sea-hag / Vile Appearance", TargetState.BEAST_OR_HUMANOID_THAT_SEES),
                Map.entry("sphinx-of-lore / Mind-Rending Roar", TargetState.ENEMY),
                Map.entry("sphinx-of-valor / First Roar", TargetState.ENEMY),
                Map.entry("sphinx-of-valor / Second Roar", TargetState.ENEMY),
                Map.entry("sphinx-of-valor / Third Roar", TargetState.ENEMY),
                Map.entry("vrock / Stunning Screech", TargetState.NOT_A_DEMON),
                Map.entry("young-gold-dragon / Weakening Breath", TargetState.NOT_UNDER_IT));
    }

    @Test
    void notesTheDamageRowsAFailedSaveDoesNotDeal() {
        // 23 Piercing on a failure; 24 Acid at the start of each turn of a swallowed creature.
        assertThat(save("kraken", "Swallow")).isEqualTo(new SaveAction(
                ACTION, "Swallow", null, 0, 0, 0, false, List.of(1), false, false,
                List.of(), List.of("prone", "grappled", "restrained", "extra-damage"), "grappled", false, null, null));
        // Nothing on a failure: the Acid and the Fire come at the start of the remorhaz's turns.
        assertThat(save("remorhaz", "Swallow").conditionalDamage()).containsExactly(0, 1);
        assertThat(save("remorhaz", "Swallow").unsupported()).isEqualTo(NO_DAMAGE);
        // "If the creature has 100 Hit Points or fewer, it dies. It otherwise takes ...": only some targets take it.
        assertThat(save("solar", "Slaying Bow")).isEqualTo(new SaveAction(
                ACTION, "Slaying Bow", Shape.SINGLE, 0, 0, 600, false, List.of(0, 1), false, false, List.of(), List.of("extra-damage"), NO_DAMAGE, false, null, null));
        assertThat(allSaveActions().stream().filter(s -> !s.conditionalDamage().isEmpty())).hasSize(15);
    }

    @Test
    void whatTheGrammarCannotReadOfASaveActionIsTranscribedByHand() {
        // "28 (8d6) damage of the type chosen for the Draconic Origin trait": the seed has no damage row.
        assertThat(of("half-dragon").saveActions()).containsExactly(new SaveAction(
                ACTION, "Dragon\u2019s Breath", Shape.CONE, 30, 0, 0, true, List.of(), false, false, List.of(), List.of(), NO_DAMAGE, false, null, null));
        // A failure of the ghost's Possession also makes the target immune, once it ends: the generator stops on that.
        assertThat(save("ghost", "Possession")).isEqualTo(new SaveAction(
                ACTION, "Possession", Shape.SINGLE, 0, 0, 5, false, List.of(), false, true, List.of(), List.of("incapacitated"), NO_DAMAGE, false, null, null));
        // Its opening sentence is listed as scene-setting.
        assertThat(save("chain-devil", "Conjure Infernal Chain")).isEqualTo(new SaveAction(
                ACTION, "Conjure Infernal Chain", Shape.SINGLE, 0, 0, 60, false, List.of(), false, false,
                List.of(gives(Rider.Until.END_OF_SOURCE_TURN, Condition.RESTRAINED), moves(new ForcedMove(ForcedMove.Way.TOWARD, 30))), List.of(), null, false, null, null));
        // The third step of Roar (3/Day), which the seed holds as a row of its own with no limit.
        assertThat(save("sphinx-of-valor", "Third Roar")).isEqualTo(new SaveAction(
                ACTION, "Third Roar", Shape.EMANATION, 500, 0, 0, true, List.of(), false, false,
                List.of(gives(Rider.Until.OPEN, Condition.PRONE)), List.of(), "sequence", false, TargetState.ENEMY, null));
        assertThat(save("sphinx-of-valor", "First Roar").unsupported()).isEqualTo("sequence");
        assertThat(save("sphinx-of-valor", "Second Roar").unsupported()).isEqualTo("sequence");
        assertThat(save("sphinx-of-lore", "Mind-Rending Roar").unsupported()).isNull();
    }

    @Test
    void listsSaveActionsInTheSeedsSortOrderWithTheSectionsInterleaved() {
        // The seed numbers the rows of each section from one: the legendary action Toxic Ink sorts before the actions.
        assertThat(of("kraken").saveActions()).extracting(SaveAction::name)
                .containsExactly("Toxic Ink", "Fling", "Lightning Strike", "Swallow");
        assertThat(of("hezrou").saveActions()).extracting(SaveAction::name).containsExactly("Stench");
        assertThat(of("goblin-warrior").saveActions()).isEmpty();
    }

    @Test
    void countsSaveActionsByShapeReasonAndSection() {
        assertThat(allSaveActions()).hasSize(187);
        assertThat(MECHANICS.values().stream().filter(m -> !m.saveActions().isEmpty())).hasSize(127);
        assertThat(count(s -> s.shape() == null ? NONE : s.shape().name())).containsOnly(
                Map.entry("CONE", 55L), Map.entry("SINGLE", 55L), Map.entry("EMANATION", 27L), Map.entry("LINE", 24L),
                Map.entry("SPHERE", 11L), Map.entry(NONE, 15L));
        assertThat(count(s -> Objects.requireNonNullElse(s.unsupported(), NONE))).containsOnly(
                Map.entry(NONE, 146L), Map.entry(NO_DAMAGE, 25L), Map.entry("trigger", 1L), Map.entry("target-condition", 4L),
                Map.entry("own-space", 6L), Map.entry("grappled", 1L), Map.entry("preamble", 1L), Map.entry("sequence", 3L));
        assertThat(count(SaveAction::section)).containsOnly(
                Map.entry(ACTION, 136L), Map.entry(LEGENDARY_ACTION, 22L), Map.entry(BONUS_ACTION, 15L), Map.entry(TRAIT, 12L),
                Map.entry(REACTION, 2L));
        Map<String, Long> playable = allSaveActions().stream().filter(s -> s.unsupported() == null)
                .collect(Collectors.groupingBy(SaveAction::section, Collectors.counting()));
        assertThat(playable).containsOnly(Map.entry(ACTION, 110L), Map.entry(LEGENDARY_ACTION, 18L), Map.entry(BONUS_ACTION, 8L), Map.entry(TRAIT, 10L));
        assertThat(allSaveActions().stream().filter(SaveAction::halfOnSuccess)).hasSize(80);
        // Read to the end, of the 146 the engine can play: 65 that deal damage and nothing else (the lich's Disrupt Life
        // only says that it cannot be taken again this round, the dragon turtle's breath only what water does not do), 37
        // that do something else as well, and 39 that deal no damage.
        List<SaveAction> read = allSaveActions().stream().filter(s -> s.unsupported() == null && s.unread().isEmpty()).toList();
        assertThat(read).hasSize(141);
        assertThat(read.stream().filter(s -> s.onFail().isEmpty())).hasSize(65);
    }

    @Test
    void notesWhatCannotBeTakenAgainThisRoundAndWhatASuccessMakesImmuneTo() {
        // "The lich can't take this action again until the start of its next turn."
        assertThat(save("lich", "Disrupt Life").oncePerRound()).isTrue();
        assertThat(save("kraken", "Toxic Ink").oncePerRound()).isTrue();
        assertThat(save("young-red-dragon", "Fire Breath").oncePerRound()).isFalse();
        List<SaveAction> oncePerRound = allSaveActions().stream().filter(SaveAction::oncePerRound).toList();
        assertThat(oncePerRound).hasSize(19).allMatch(s -> s.section().equals(LEGENDARY_ACTION));
        assertThat(oncePerRound.stream().filter(s -> s.unsupported() == null)).hasSize(16);

        // "Success: The target is immune to this ghost's Horrific Visage for 24 hours."
        assertThat(save("ghost", "Horrific Visage")).isEqualTo(new SaveAction(
                ACTION, "Horrific Visage", Shape.CONE, 60, 0, 0, false, List.of(), false, true,
                List.of(gives(Rider.Until.START_OF_SOURCE_TURN, Condition.FRIGHTENED)), List.of(), null, false, TargetState.NOT_UNDEAD, null));
        assertThat(save("ghost", "Possession").immuneOnSuccess()).isTrue();
        assertThat(save("mummy", "Dreadful Glare").immuneOnSuccess()).isTrue();
        assertThat(save("mummy-lord", "Dreadful Glare").immuneOnSuccess()).isFalse();
        List<SaveAction> immuneOnSuccess = allSaveActions().stream().filter(SaveAction::immuneOnSuccess).toList();
        assertThat(immuneOnSuccess).hasSize(10);
        assertThat(immuneOnSuccess.stream().collect(Collectors.groupingBy(SaveAction::section, Collectors.counting())))
                .containsOnly(Map.entry(ACTION, 4L), Map.entry(BONUS_ACTION, 2L), Map.entry(TRAIT, 3L), Map.entry(REACTION, 1L));
        assertThat(immuneOnSuccess.stream().filter(s -> s.unsupported() == null)).extracting(SaveAction::name)
                .containsExactly("Moan", "Stench", "Horrific Visage", "Dreadful Glare", "Horror Nimbus", "Fear Aura", "Vile Appearance");

        // Neither is an effect or left unread: no label of the old names is left. Nor is a saving throw the text speaks of.
        assertThat(allSaveActions()).noneMatch(s -> s.unread().contains("once-per-round") || s.unread().contains("immunity")
                || s.unread().contains("saving-throw"));
        // "Disadvantage on saving throws to maintain Concentration" is an effect; "... can pull a creature out of it".
        assertThat(save("adult-black-dragon", "Cloud of Insects").unread()).isEmpty();
        assertThat(save("water-elemental", "Whelm").unread()).containsExactly("restrained", "extra-damage");
        assertThat(allSaveActions()).noneMatch(s -> s.oncePerRound() && s.immuneOnSuccess());
    }

    @Test
    void aSizeBelongsToItsShape() {
        for (SaveAction s : allSaveActions()) {
            boolean area = s.shape() != null && s.shape() != Shape.SINGLE;
            boolean ranged = s.shape() == Shape.SPHERE || s.shape() == Shape.SINGLE;
            assertThat(s.sizeFt() > 0).as(s.name() + " has a size").isEqualTo(area);
            assertThat(s.widthFt() > 0).as(s.name() + " has a width").isEqualTo(s.shape() == Shape.LINE);
            assertThat(s.rangeFt() > 0).as(s.name() + " has a range").isEqualTo(ranged);
        }
    }

    @Test
    void everySaveActionIsARowOfTheSeedWithItsSaveAndItsDamage() {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            List<String> playable = new ArrayList<>();
            for (MonsterSource monster : source.monsterSources()) {
                Map<String, ActionRow> rows = new HashMap<>();
                monster.actions().stream().filter(a -> a.attackKind() == null).forEach(a -> rows.put(a.actionName(), a));
                for (SaveAction s : monster.mechanics().saveActions()) {
                    String where = monster.monster().monsterSlug() + " / " + s.name();
                    ActionRow row = rows.get(s.name());
                    assertThat(row).as(where).isNotNull();
                    assertThat(row.actionSection().replace('_', '-')).as(where).isEqualTo(s.section());
                    assertThat(row.saveAbilityID()).as(where).isNotNull();
                    assertThat(row.saveDc()).as(where).isNotNull();
                    long damageRows = monster.damage().stream().filter(d -> d.monsterActionID() == row.monsterActionID()).count();
                    assertThat(s.conditionalDamage()).as(where).allMatch(position -> position >= 0 && position < damageRows);
                    boolean dealsDamage = s.conditionalDamage().size() < damageRows;
                    // An action without damage is played, or not played for another reason, once all it does is read.
                    boolean doesSomething = dealsDamage || !s.onFail().isEmpty() && s.unread().isEmpty();
                    assertThat(NO_DAMAGE.equals(s.unsupported())).as(where).isEqualTo(!doesSomething);
                    if (s.unsupported() == null) {
                        assertThat(s.shape()).as(where).isNotNull();
                        playable.add(where);
                    }
                }
            }
            assertThat(playable).hasSize(146).contains("young-red-dragon / Fire Breath", "lich / Disrupt Life");
        }
    }

    @Test
    void theRowKindListsStillNameEverySaveAction() {
        // The transcription adds to the listed rows; it does not replace them.
        assertThat(of("young-red-dragon").rows()).containsExactly(new Row(ACTION, "Fire Breath", "save"));
        assertThat(of("lich").legendaryOptions()).contains(new LegendaryOption("Disrupt Life", List.of(), false, 0, false, null, false));
    }

    // ---- reading the file ----------------------------------------------------------------------

    @Test
    void readsEveryPropertyOfASaveAction() {
        MonsterMechanics m = parse("{'saves':{"
                + "'Spit':{'section':'bonus-action','shape':'line','sizeFt':30,'widthFt':5,'onSuccess':'half',"
                + "'conditionalDamage':[1,2],'unread':['prone','other'],'unsupported':'trigger'},"
                + "'Stomp':{'section':'action','shape':'sphere','sizeFt':10,'rangeFt':60,'onSuccess':'none'},"
                + "'Glare':{'section':'legendary-action','onSuccess':'none','oncePerRound':true,'unsupported':'no-damage'},"
                + "'Howl':{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'none','immuneOnSuccess':true,"
                + "'unread':['frightened']}}}");
        assertThat(m.saveActions()).containsExactly(
                new SaveAction(BONUS_ACTION, "Spit", Shape.LINE, 30, 5, 0, true, List.of(1, 2), false, false, List.of(), List.of("prone", "other"), "trigger", false, null, null),
                new SaveAction(ACTION, "Stomp", Shape.SPHERE, 10, 0, 60, false, List.of(), false, false, List.of(), List.of(), null, false, null, null),
                new SaveAction(LEGENDARY_ACTION, "Glare", null, 0, 0, 0, false, List.of(), true, false, List.of(), List.of(), NO_DAMAGE, false, null, null),
                new SaveAction(ACTION, "Howl", Shape.CONE, 30, 0, 0, false, List.of(), false, true, List.of(), List.of("frightened"), null, false, null, null));
        assertThat(parse("{'saves':{'Burst':{'section':'trait','onSuccess':'none','unsupported':'trigger'},"
                        + "'Parry':{'section':'reaction','onSuccess':'none','unsupported':'trigger'}}}").saveActions())
                .extracting(SaveAction::section).containsExactly(TRAIT, REACTION);
        assertThat(parse("{'saves':{'A':{'section':'action','shape':'cone','sizeFt':15,'onSuccess':'half'},"
                        + "'B':{'section':'action','shape':'emanation','sizeFt':10,'onSuccess':'half'},"
                        + "'C':{'section':'action','shape':'single','rangeFt':5,'onSuccess':'half'}}}").saveActions())
                .extracting(SaveAction::shape).containsExactly(Shape.CONE, Shape.EMANATION, Shape.SINGLE);
        assertThat(parse("{}").saveActions()).isEmpty();
    }

    // ---- what a hit and a failed save do -----------------------------------------------------------------

    /** The one effect of a bite with this entry. */
    private static Effect bite(String effect) {
        return parse("{'effects':{'Bite':{'onHit':[" + effect + "]}}}").onHit().get(BITE).effects().get(0);
    }

    @Test
    void readsEveryPropertyOfAnEffect() {
        assertThat(bite("{'conditions':['prone']}")).isEqualTo(gives(Rider.Until.OPEN, Condition.PRONE));
        assertThat(bite("{'conditions':['poisoned','blinded'],'until':'minute','save':{'ability':'con','dc':12},'repeat':true}")).isEqualTo(
                new Effect(Set.of(Condition.POISONED, Condition.BLINDED), Rider.Until.MINUTE, new Rider.Save(Ability.CON, 12), true, null, Limits.NONE, false));
        assertThat(bite("{'conditions':['grappled'],'escapeDc':14,'limbs':2,'escapeAtDisadvantage':true,'sparedFrom':'Tail'}")).isEqualTo(
                new Effect(Set.of(Condition.GRAPPLED), Rider.Until.OPEN, null, false, new Grip(14, 2, true, "Tail"), Limits.NONE, false));
        assertThat(bite("{'until':'end-of-target-turn','speed':-10,'noReactions':true,'noHealing':true,'actionOrBonus':true}").limits())
                .isEqualTo(Limits.NONE.withSpeed(new Limits.Speed.Slower(10)).withoutReactions().withoutHealing().withActionOrBonus());
        assertThat(bite("{'conditions':['incapacitated'],'until':'start-of-source-turn','away':true}")).isEqualTo(new Effect(
                Set.of(Condition.INCAPACITATED), Rider.Until.START_OF_SOURCE_TURN, null, false, null, Limits.NONE.sendingAway(), false));
        assertThat(bite("{'conditions':['poisoned','paralyzed'],'hangsOn':'poisoned'}")).isEqualTo(new Effect(
                Set.of(Condition.POISONED, Condition.PARALYZED), Rider.Until.OPEN, null, false, null, Limits.NONE.hangingOn(Condition.POISONED), false));
        assertThat(bite("{'speed':'zero'}").limits().speed()).isEqualTo(Limits.Speed.ZERO);
        assertThat(bite("{'speed':'halved'}").limits().speed()).isEqualTo(Limits.Speed.HALVED);
        assertThat(bite("{'nextAttack':'disadvantage'}").limits().nextAttack()).isEqualTo(Limits.NextAttack.OWN_WITH_DISADVANTAGE);
        assertThat(bite("{'nextAttackAgainst':'advantage'}").limits().nextAttack()).isEqualTo(Limits.NextAttack.AGAINST_IT_WITH_ADVANTAGE);
        Effect own = bite("{'until':'end-of-this-turn','ownNextAttack':'advantage'}");
        assertThat(own.limits().nextAttack()).isEqualTo(Limits.NextAttack.OWN_WITH_ADVANTAGE);
        assertThat(own.onAttacker()).isTrue();
        Map<String, Rider.Until> endings = Map.of(
                "start-of-source-turn", Rider.Until.START_OF_SOURCE_TURN, "end-of-source-turn", Rider.Until.END_OF_SOURCE_TURN,
                "start-of-target-turn", Rider.Until.START_OF_TARGET_TURN, "end-of-target-turn", Rider.Until.END_OF_TARGET_TURN,
                "end-of-this-turn", Rider.Until.END_OF_THIS_TURN, "minute", Rider.Until.MINUTE);
        endings.forEach((word, until) -> assertThat(bite("{'conditions':['prone'],'until':'" + word + "'}").until()).isEqualTo(until));
        assertThat(parse("{'effects':{'Bite':{'unread':['curse']}}}").onHit()).containsOnly(Map.entry(BITE, new OnHit(List.of(), List.of("curse"))));
        assertThat(coneWith("onFail", "[{'conditions':['prone']}]").saveActions().get(0).onFail()).containsExactly(gives(Rider.Until.OPEN, Condition.PRONE));
    }

    /** What an effect takes off its bearer's rolls and Armor Class: each of the five alone, and all of them beside a condition. */
    @Test
    void readsWhatAnEffectTakesOff() {
        Map<String, Limits.Penalties> each = Map.of(
                "'ac':2", new Limits.Penalties(2, null, false, false, null),
                "'attacksAndChecks':'1d6'", new Limits.Penalties(0, Dice.of(1, 6), false, false, null),
                "'concentration':'disadvantage'", new Limits.Penalties(0, null, true, false, null),
                "'strength':'disadvantage'", new Limits.Penalties(0, null, false, true, null),
                "'damage':'2d4'", new Limits.Penalties(0, null, false, false, Dice.of(2, 4)));
        each.forEach((property, penalties) -> assertThat(bite("{'penalties':{" + property + "}}"))
                .isEqualTo(new Effect(Set.of(), Rider.Until.OPEN, null, false, null, Limits.NONE.withPenalties(penalties), false)));
        assertThat(bite("{'conditions':['prone'],'penalties':{" + String.join(",", new java.util.TreeSet<>(each.keySet())) + "}}").limits())
                .isEqualTo(Limits.NONE.withPenalties(new Limits.Penalties(2, Dice.of(1, 6), true, true, Dice.of(2, 4))));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{'penalties':{}}", "{'penalties':2}", "{'penalties':['ac']}", "{'penalties':{'ac':0}}", "{'penalties':{'ac':-2}}", "{'penalties':{'ac':'2'}}",
        "{'penalties':{'saves':'1d4'}}", "{'penalties':{'ac':2,'speed':10}}", "{'penalties':{'attacksAndChecks':3}}", "{'penalties':{'attacksAndChecks':'d6'}}",
        "{'penalties':{'damage':'1d6+1'}}", "{'penalties':{'damage':null}}", "{'penalties':{'concentration':true}}", "{'penalties':{'strength':'advantage'}}",
        "{'penalties':{'ac':2},'nextAttack':'disadvantage'}"})
    void refusesAPenaltyThatIsNotWhatTheFormatHas(String effect) {
        assertThatThrownBy(() -> bite(effect)).isInstanceOf(IllegalStateException.class).hasMessageContaining("m / Bite");
    }

    /** "The target has the Incapacitated condition until the end of its next turn, at which point it repeats the save. Second Failure: ..." */
    @Test
    void readsTheSecondStageOfAnEffectAndWhatElseEndsIt() {
        Effect asleep = new Effect(Set.of(Condition.UNCONSCIOUS), Rider.Until.MINUTE, null, false, null,
                Limits.NONE.endingOn(Limits.EndedBy.DAMAGE).endingOn(Limits.EndedBy.WAKING), false);
        assertThat(coneWith("onFail", "[{'conditions':['incapacitated'],'until':'end-of-target-turn',"
                + "'then':{'conditions':['unconscious'],'until':'minute','endsOn':['damage','waking']}}]").saveActions().get(0).onFail())
                .containsExactly(new Effect(Set.of(Condition.INCAPACITATED), Rider.Until.END_OF_TARGET_TURN, null, false, null, Limits.NONE, false).followedBy(asleep));
        // The second may be one with a save of its own to repeat; that of a hit follows on the save the hit asks for.
        Effect paralyzed = new Effect(Set.of(Condition.PARALYZED), Rider.Until.OPEN, null, true, null, Limits.NONE, false);
        assertThat(bite("{'conditions':['restrained'],'save':{'ability':'con','dc':11},'then':{'conditions':['paralyzed'],'repeat':true}}"))
                .isEqualTo(new Effect(Set.of(Condition.RESTRAINED), Rider.Until.OPEN, new Rider.Save(Ability.CON, 11), false, null, Limits.NONE, false).followedBy(paralyzed));
    }

    /** "While wounded, the target loses 5 (1d10) Hit Points at the start of each of its turns. The wound closes ... after a spell ..." */
    @Test
    void readsWhatAnEffectCostsAtTheStartOfEachTurn() {
        assertThat(bite("{'damage':{'dice':'1d10','wound':'infernal wound'},'until':'minute','endsOn':['healing']}").limits())
                .isEqualTo(Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(1, 10), null, "infernal wound")).endingOn(Limits.EndedBy.HEALING));
        assertThat(bite("{'conditions':['poisoned'],'noHealing':true,'damage':{'dice':'12d6','type':'poison'}}").limits())
                .isEqualTo(Limits.NONE.withoutHealing().withOngoing(new Limits.Ongoing(Dice.of(12, 6), DamageType.POISON, null)));
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{'damage':{}}", "{'damage':'1d10'}", "{'damage':{'type':'poison'}}", "{'damage':{'dice':10}}", "{'damage':{'dice':'0d10'}}", "{'damage':{'dice':'1d0'}}",
        "{'damage':{'dice':'1d10+2'}}", "{'damage':{'dice':'1d10','type':'venom'}}", "{'damage':{'dice':'1d10','type':7}}", "{'damage':{'dice':'1d10','wound':''}}",
        "{'damage':{'dice':'1d10','wound':true}}", "{'damage':{'dice':'1d10','save':'half'}}", "{'damage':{'dice':'1d10'},'nextAttack':'disadvantage'}",
        "{'endsOn':['healing']}"})
    void refusesACostThatIsNotWhatTheFormatHas(String effect) {
        assertThatThrownBy(() -> bite(effect)).isInstanceOf(IllegalStateException.class).hasMessageContaining("m / Bite");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{'conditions':['prone'],'then':{'conditions':['restrained']}}",
        "{'conditions':['prone'],'save':{'ability':'con','dc':11},'then':{}}",
        "{'conditions':['prone'],'save':{'ability':'con','dc':11},'then':'restrained'}",
        "{'conditions':['prone'],'save':{'ability':'con','dc':11},'repeat':true,'then':{'conditions':['restrained']}}",
        "{'conditions':['prone'],'save':{'ability':'con','dc':11},'then':{'conditions':['restrained'],'save':{'ability':'con','dc':11}}}",
        "{'conditions':['prone'],'save':{'ability':'con','dc':11},'then':{'conditions':['restrained'],'then':{'conditions':['petrified']}}}",
        "{'conditions':['prone'],'save':{'ability':'con','dc':11},'then':{'ownNextAttack':'advantage'}}",
        "{'conditions':['prone'],'endsOn':'damage'}", "{'conditions':['prone'],'endsOn':['noise']}", "{'conditions':['prone'],'endsOn':['damage','damage']}",
        "{'endsOn':['damage']}", "{'conditions':['prone'],'after':{'chargeFt':0}}", "{'conditions':['prone'],'after':{'chargeFt':20,'hops':1}}",
        "{'conditions':['prone'],'after':'charge'}", "{'conditions':['prone'],'after':{'walkFt':20}}", "{'after':{'chargeFt':20}}",
        "{'conditions':['prone'],'save':{'ability':'con','dc':11},'then':{'conditions':['restrained'],'after':{'chargeFt':20}}}"})
    void refusesStagesAndEndingsThatDoNotFitTogether(String effect) {
        assertThatThrownBy(() -> bite(effect)).isInstanceOf(IllegalStateException.class).hasMessageContaining("m / Bite");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{}", "7", "{'until':'minute'}", "{'conditions':[]}", "{'conditions':['sleepy']}", "{'conditions':['prone','prone']}", "{'conditions':'prone'}",
        "{'conditions':['prone'],'until':'tomorrow'}", "{'conditions':['prone'],'untill':'minute'}", "{'conditions':['prone'],'repeat':false}",
        "{'conditions':['prone'],'repeat':true}", "{'conditions':['prone'],'save':{'ability':'con'}}", "{'conditions':['prone'],'save':{'ability':'luck','dc':10}}",
        "{'conditions':['prone'],'save':{'ability':'con','dc':0}}", "{'conditions':['prone'],'escapeDc':12}", "{'conditions':['grappled'],'escapeDc':'12'}",
        "{'conditions':['grappled'],'limbs':2}", "{'conditions':['grappled'],'escapeDc':12,'limbs':1}", "{'conditions':['grappled'],'escapeAtDisadvantage':true}",
        "{'conditions':['grappled'],'sparedFrom':'Tail'}", "{'conditions':['grappled'],'escapeDc':12,'sparedFrom':''}", "{'speed':10}", "{'speed':0}",
        "{'speed':'slow'}", "{'noReactions':'true'}", "{'nextAttack':'advantage'}", "{'nextAttackAgainst':'disadvantage'}", "{'ownNextAttack':true}",
        "{'nextAttack':'disadvantage','conditions':['prone']}", "{'nextAttack':'disadvantage','speed':'zero'}",
        "{'nextAttack':'disadvantage','nextAttackAgainst':'advantage'}", "{'until':'start-of-source-turn','away':true}",
        "{'conditions':['stunned'],'until':'start-of-source-turn','away':true}", "{'conditions':['incapacitated'],'away':true}",
        "{'conditions':['incapacitated'],'until':'start-of-source-turn','away':'demiplane'}", "{'conditions':['poisoned'],'hangsOn':'poisoned'}",
        "{'conditions':['poisoned','paralyzed'],'hangsOn':'stunned'}", "{'conditions':['poisoned','paralyzed'],'hangsOn':'sleepy'}", "{'hangsOn':'poisoned'}"})
    void refusesAnEffectThatIsNotWhatTheFormatHas(String effect) {
        assertThatThrownBy(() -> bite(effect)).isInstanceOf(IllegalStateException.class).hasMessageContaining("m / Bite");
    }

    @Test
    void refusesAnAttackEntryThatSaysNothingOrSomethingElse() {
        for (String entry : List.of("{}", "[]", "{'onHit':[]}", "{'unread':[]}", "{'onHit':{'conditions':['prone']}}", "{'riders':['prone']}", "{'unread':['Prone']}")) {
            assertThatThrownBy(() -> parse("{'effects':{'Bite':" + entry + "}}")).as(entry)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("m / Bite");
        }
    }

    @Test
    void refusesAFailedSaveThatAsksForAnotherOrDoesSomethingToTheMonster() {
        assertRefused("onFail", "[{'conditions':['prone'],'save':{'ability':'con','dc':10}}]", "[{'ownNextAttack':'advantage'}]",
                "[{'conditions':['prone'],'after':{'chargeFt':20}}]", "[{'conditions':['sleepy']}]", "'prone'");
    }

    @Test
    void refusesASaveActionWithASectionAShapeOrASuccessItDoesNotKnow() {
        assertThatThrownBy(() -> parse("{'saves':{'Spit':{'section':'action','shape':'cube','sizeFt':30,'onSuccess':'half'}}}"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("m / Spit").hasMessageContaining("cube");
        assertThatThrownBy(() -> parse("{'saves':{'Spit':{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'quarter'}}}"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Spit").hasMessageContaining("quarter");
        assertThatThrownBy(() -> parse("{'saves':{'Spit':{'section':'action','shape':'cone','sizeFt':30}}}"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("onSuccess");
        assertThatThrownBy(() -> parse("{'saves':{'Spit':{'shape':'cone','sizeFt':30,'onSuccess':'half'}}}"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("Spit").hasMessageContaining("section");
        // The seed's spelling of a section is not the gap vocabulary's.
        assertThatThrownBy(() -> parse("{'saves':{'Spit':{'section':'bonus_action','shape':'cone','sizeFt':30,'onSuccess':'half'}}}"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("bonus_action");
    }

    /** A cone "A" of monster "m" with one property changed, added or (given null) left out. */
    private static MonsterMechanics coneWith(String property, String value) {
        Map<String, String> entry = new java.util.LinkedHashMap<>(
                Map.of("section", "'action'", "shape", "'cone'", "sizeFt", "30", "onSuccess", "'half'"));
        if (value == null) {
            entry.remove(property);
        } else {
            entry.put(property, value);
        }
        String body = entry.entrySet().stream().map(e -> "'" + e.getKey() + "':" + e.getValue()).collect(Collectors.joining(","));
        return parse("{'saves':{'A':{" + body + "}}}");
    }

    private static void assertRefused(String property, String... values) {
        for (String value : values) {
            assertThatThrownBy(() -> coneWith(property, value)).as(property + " " + value)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("m / A");
        }
    }

    @Test
    void refusesAValueOutsideWhatTheFormatHas() {
        assertThat(coneWith("section", "'action'").saveActions()).hasSize(1);
        assertRefused("section", "5", "null", "'Action'", "'legendary_action'", "''");
        assertRefused("shape", "'CONE'", "'Cone'", "'cylinder'", "''", "null", "5");
        assertRefused("onSuccess", "'HALF'", "null", "true", "''");
        assertRefused("unsupported", "''", "'banana'", "null", "5", "false", "'No-Damage'");
        assertRefused("oncePerRound", "'true'", "1", "null", "'yes'");
        assertRefused("immuneOnSuccess", "'true'", "1", "null", "'false'");
        assertRefused("targetNeeds", "''", "'PRONE'", "'grappled'", "null", "true");
        for (String reason : List.of("no-damage", "grappled", "own-space", "trigger", "target-condition", "preamble", "shape",
                "sequence")) {
            assertThat(coneWith("unsupported", "'" + reason + "'").saveActions().get(0).unsupported()).isEqualTo(reason);
        }
        assertThat(coneWith("oncePerRound", "false").saveActions().get(0).oncePerRound()).isFalse();
    }

    @Test
    void refusesAnActionToPlayThatHasNoShape() {
        // Neither a shape nor a reason it cannot be played: the engine would have nowhere to land it.
        assertThatThrownBy(() -> parse("{'saves':{'A':{'section':'action','onSuccess':'half'}}}"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("m / A").hasMessageContaining("no shape");
        assertThatThrownBy(() -> coneWith("shape", null)).isInstanceOf(IllegalStateException.class);
        assertThat(parse("{'saves':{'A':{'section':'action','onSuccess':'half','unsupported':'grappled'}}}").saveActions())
                .containsExactly(new SaveAction(ACTION, "A", null, 0, 0, 0, true, List.of(), false, false, List.of(), List.of(), "grappled", false, null, null));
        assertThat(allSaveActions()).noneMatch(s -> s.shape() == null && s.unsupported() == null);
    }

    @Test
    void refusesAPropertyTheFormatDoesNotHave() {
        // A mistyped "unsupported" must not load as an action the engine can play.
        assertRefused("unsuported", "'trigger'");
        assertRefused("onFailure", "'none'");
        assertRefused("dc", "99");
        assertRefused("name", "'A'");
    }

    @Test
    void refusesSizesThatAreNotWholeFeetOrDoNotFitTheShape() {
        assertRefused("sizeFt", "'30'", "'big'", "-30", "30.7", "0", "null", "3000000000", null);
        assertRefused("widthFt", "5", "'5'", "0");
        assertRefused("rangeFt", "60", "-5");
        String half = ",'onSuccess':'half'}}}";
        for (String entry : List.of(
                "'shape':'line','sizeFt':60", "'shape':'line','widthFt':5", "'shape':'line','sizeFt':60,'widthFt':5,'rangeFt':30",
                "'shape':'emanation'", "'shape':'emanation','sizeFt':10,'rangeFt':30",
                "'shape':'sphere','sizeFt':30", "'shape':'sphere','rangeFt':60", "'shape':'sphere','sizeFt':20,'widthFt':5,'rangeFt':60",
                "'shape':'single'", "'shape':'single','sizeFt':30,'widthFt':5", "'shape':'single','sizeFt':5,'rangeFt':5",
                "'sizeFt':30", "'rangeFt':10", "'widthFt':5")) {
            assertThatThrownBy(() -> parse("{'saves':{'A':{'section':'action'," + entry + half)).as(entry)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("m / A");
        }
        assertThat(parse("{'saves':{'A':{'section':'action','shape':'line','sizeFt':60,'widthFt':5" + half).saveActions()).hasSize(1);
        assertThat(parse("{'saves':{'A':{'section':'action','shape':'sphere','sizeFt':20,'rangeFt':60" + half).saveActions()).hasSize(1);
        assertThat(parse("{'saves':{'A':{'section':'action','shape':'single','rangeFt':5" + half).saveActions()).hasSize(1);
        assertThat(parse("{'saves':{'A':{'section':'action','shape':'emanation','sizeFt':10" + half).saveActions()).hasSize(1);
    }

    @Test
    void refusesListsThatAreNotListsOfWhatTheyHold() {
        assertRefused("conditionalDamage", "['a']", "[1.9]", "[-1]", "1", "{'x':1}", "[null]", "[1,0]", "[0,0]", "'0'", "null");
        assertRefused("unread", "'prone'", "[1]", "[null]", "[true]", "['Prone']", "['prone','prone']", "['']", "null");
        assertThat(coneWith("conditionalDamage", "[0,2]").saveActions().get(0).conditionalDamage()).containsExactly(0, 2);
        assertThat(coneWith("unread", "['prone','max-hp']").saveActions().get(0).unread()).containsExactly("prone", "max-hp");
    }

    @Test
    void refusesSavesThatAreNotAnObjectOfNamedObjects() {
        for (String saves : List.of("[{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half'}]", "'none'", "null", "7")) {
            assertThatThrownBy(() -> parse("{'saves':" + saves + "}")).as(saves)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("saves of m");
        }
        for (String entry : List.of("'cone'", "null", "[]")) {
            assertThatThrownBy(() -> parse("{'saves':{'A':" + entry + "}}")).as(entry)
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("m / A");
        }
        assertThatThrownBy(() -> parse("{'saves':{'':{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half'}}}"))
                .isInstanceOf(IllegalStateException.class);
        assertThat(parse("{'saves':{}}").saveActions()).isEmpty();
    }

    @Test
    void refusesAFileThatNamesARowTwice() {
        String twice = "{'monsters':{'m':{'saves':{'A':{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half'},"
                + "'A':{'section':'action','shape':'line','sizeFt':60,'widthFt':5,'onSuccess':'none'}}}}}";
        java.io.InputStream twiceAsBytes =
                new java.io.ByteArrayInputStream(twice.replace('\'', '"').getBytes(StandardCharsets.UTF_8));
        assertThatThrownBy(() -> MonsterMechanicsFile.read(twiceAsBytes))
                .isInstanceOf(RuntimeException.class).hasMessageContaining("Duplicate");
        String once = "{'monsters':{'m':{'saves':{'A':{'section':'action','shape':'cone','sizeFt':30,'onSuccess':'half'}}}}}";
        assertThat(MonsterMechanicsFile.read(new java.io.ByteArrayInputStream(once.replace('\'', '"').getBytes(StandardCharsets.UTF_8)))
                        .get("m").saveActions())
                .containsExactly(damageOnly(ACTION, "A", Shape.CONE, 30, 0, 0, true));
    }
}
