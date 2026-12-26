package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackWhen;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Parry;
import org.omnomnom.dnd.sim.domain.combat.RepeatSave;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Cost;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.Usage;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Tier;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTemplate;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * The monsters the service plays, compiled from the bundled seeds: that nothing in a stat block is silently dropped,
 * how many monsters are modelled how completely, and what a sample of them look like.
 */
class MonsterFidelityCoverageTest {

    private static final String MULTIATTACK = "Multiattack";
    private static final String SAVE_ACTION = "save action";
    private static final String LEGENDARY_SAVE_OPTION = "legendary save option";
    private static final String SPECIAL_MOVE = "special move";
    private static final String SPELLS = "spells";
    private static final String SPELLCASTING = "Spellcasting";
    private static final String FIRE_BREATH = "Fire Breath";
    /** What a save action of a seed section costs, for the sections whose save actions sit on the template itself. */
    private static final Map<String, Cost> SAVE_COST = Map.of("action", Cost.ACTION, "bonus_action", Cost.BONUS_ACTION);
    private static final Map<String, String> GAP_SECTION = Map.of(
            "trait", MonsterFidelity.SECTION_TRAIT,
            "action", MonsterFidelity.SECTION_ACTION,
            "bonus_action", MonsterFidelity.SECTION_BONUS_ACTION,
            "reaction", MonsterFidelity.SECTION_REACTION,
            "legendary_action", MonsterFidelity.SECTION_LEGENDARY_ACTION);

    static SqliteContentSource source;
    static List<MonsterSource> sources;
    static MonsterCatalog catalog;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
        sources = source.monsterSources();
        catalog = MonsterCatalog.load(source);
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static Gap gap(String section, String name) {
        return new Gap(section, name);
    }

    // ---- nothing is silently dropped -----------------------------------------------------------

    /** A row of the seed that is none of the stat block: the overrides of the generator take it out and say why. */
    private static final String STRAY_ROW = "ancient-copper-dragon / legendary_action / Spike (level 5 version)";

    /** How the template accounts for one row of the stat block, or null if it does not. */
    private static String accountedFor(ActionRow row, MonsterSource src, MonsterTemplate t) {
        String section = GAP_SECTION.get(row.actionSection());
        if (t.fidelity().gaps().contains(gap(section, row.actionName()))) {
            return "gap";
        }
        if (row.attackKind() != null) {
            return t.attacks().stream().anyMatch(a -> a.name().equals(row.actionName())) ? "attack" : null;
        }
        if (row.actionName().equals(MULTIATTACK)) {
            return src.mechanics().routines().isEmpty() ? null : "multiattack";
        }
        if (section.equals(MonsterFidelity.SECTION_LEGENDARY_ACTION)) {
            return t.legendaryOptions().stream()
                    .filter(o -> o.name().equals(row.actionName()))
                    .map(o -> o.saveAction() == null ? "legendary option" : LEGENDARY_SAVE_OPTION)
                    .findFirst().orElse(null);
        }
        Cost cost = SAVE_COST.get(row.actionSection());
        if (t.saveActions().stream().anyMatch(a -> a.cost() == cost && a.name().equals(row.actionName()))) {
            return SAVE_ACTION;
        }
        if (row.actionName().equals(SPELLCASTING)) {
            return everySpellIsCastOrAGap(src, t) ? SPELLS : null;
        }
        String kind = src.mechanics().rows().stream()
                .filter(r -> r.section().equals(section) && r.name().equals(row.actionName()))
                .map(MonsterMechanics.Row::kind)
                .findFirst().orElse("");
        if (kind.equals(MonsterMechanics.REGENERATION)) {
            return t.features().isEmpty() ? null : "trait";
        }
        if (t.specialMoves().stream().anyMatch(move -> move.name().equals(row.actionName()) && moves(kind, move))) {
            return SPECIAL_MOVE;
        }
        String played = featureOf(row, src);
        if (played != null) {
            return t.features().stream().anyMatch(f -> f.create().id().equals(played)) ? section : null;
        }
        return kind.equals(MonsterMechanics.NON_COMBAT) ? kind : null;
    }

    /** Whether each spell of its list is cast somewhere, listed as a gap or set aside by name. */
    private static boolean everySpellIsCastOrAGap(MonsterSource src, MonsterTemplate t) {
        Set<String> cast = new TreeSet<>();
        t.saveActions().forEach(a -> cast.add(a.name()));
        t.selfSpells().forEach(spell -> cast.add(spell.name()));
        t.routines().forEach(r -> r.slots().forEach(s -> s.options().forEach(a -> cast.add(a.name()))));
        for (LegendaryOption option : t.legendaryOptions()) {
            option.attacks().forEach(a -> cast.add(a.name()));
            Optional.ofNullable(option.saveAction()).ifPresent(a -> cast.add(a.name()));
            Optional.ofNullable(option.onItself()).ifPresent(spell -> cast.add(spell.name()));
        }
        return src.mechanics().spellcasting().spells().stream().map(listed -> listed.spell().name())
                .allMatch(name -> cast.contains(name) != t.fidelity().gaps().contains(gap(MonsterFidelity.SECTION_SPELL, name)));
    }

    private static boolean moves(String kind, SpecialMove move) {
        return switch (move) {
            case SpecialMove.Charge charge -> kind.equals("charge");
            case SpecialMove.Rampage rampage -> kind.equals("rampage");
            case SpecialMove.Teleport teleport -> kind.equals("teleport");
        };
    }

    /** The id of the feature that a trait, a bonus action or a reaction the transcription recognized is played as; null for any other row. */
    private static String featureOf(ActionRow row, MonsterSource src) {
        boolean bursts = src.mechanics().saveActions().stream().anyMatch(s -> s.onDeath() && s.name().equals(row.actionName()));
        if (bursts) {
            return "death-burst";
        }
        if (src.mechanics().saveActions().stream().anyMatch(s -> s.aura() != null && s.name().equals(row.actionName()))) {
            return "aura";
        }
        return src.mechanics().rows().stream()
                .filter(r -> r.name().equals(row.actionName()) && r.trait() != null)
                .map(r -> featureOf(r.kind()))
                .findFirst().orElse(null);
    }

    private static String featureOf(String kind) {
        if (kind.equals(MonsterMechanics.Trait.Plain.DASHES_OR_DISENGAGES.code())) {
            return "cunning-action";
        }
        return kind.startsWith("bloodied") ? "bloodied" : kind;
    }

    @Test
    void everyRowOfEveryStatBlockIsPlayedSetAsideOrListedAsAGap() {
        List<String> dropped = new ArrayList<>();
        Map<String, Integer> accounted = new TreeMap<>();
        int rows = 0;
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            for (ActionRow row : src.actions()) {
                rows++;
                String how = accountedFor(row, src, t);
                if (how == null) {
                    dropped.add(named(t, row.actionSection(), row.actionName()));
                } else {
                    accounted.merge(how, 1, Integer::sum);
                }
            }
        }
        assertThat(rows).isEqualTo(1392);
        assertThat(dropped).as("stat-block rows the compiler neither plays, sets aside as non-combat, nor lists as a gap").containsExactly(STRAY_ROW);
        // The rows played as save actions are on the template (110 actions, 8 bonus actions) or among its legendary options:
        // 18 with a saving throw of their own, two that use one of the 110 by name, and 19 that cast a spell with one.
        assertThat(accounted).containsEntry(SAVE_ACTION, 118).containsEntry(LEGENDARY_SAVE_OPTION, 39)
                // Of the 48 lists of spells: those of the 18 dragons, the mage, the lich, the guardian naga and the cultist fanatic, and
                // nine that hold nothing for a fight: of the storm giant, the lamia, the planetar, the deva, the solar, two sphinxes, the
                // giant owl and the priest acolyte.
                .containsEntry(SPELLS, 31)
                // 34 + 34 + 1 + 20 + 3 + 1 + 1 + 2 + 2 + 4 of the traits by their kinds, six bursts, four auras, four that regenerate.
                .containsEntry(MonsterFidelity.SECTION_TRAIT, 116).containsEntry(MonsterFidelity.SECTION_REACTION, 8)
                // The Deathless Agility of two vampires; of a Nimble Escape and a Cunning Action the Hide is missing.
                .containsEntry(MonsterFidelity.SECTION_BONUS_ACTION, 2)
                // Two charges, two rampages and four teleports.
                .containsEntry(SPECIAL_MOVE, 8);
    }

    // ---- actions that force a saving throw for damage ------------------------------------------

    private static String named(MonsterTemplate t, String section, String name) {
        return t.slug() + " / " + section + " / " + name;
    }

    /**
     * The save actions the compiler plays, each as monster / section / name. A legendary option that uses one by name is none, and
     * neither is a spell ({@link MonsterSpellsTest}).
     */
    private static List<String> playedSaveActions() {
        List<String> played = new ArrayList<>();
        for (MonsterTemplate t : catalog.all()) {
            for (SaveAction a : t.saveActions().stream().filter(a -> a.spell() == null).toList()) {
                played.add(named(t, a.cost() == Cost.ACTION ? MonsterFidelity.SECTION_ACTION : MonsterFidelity.SECTION_BONUS_ACTION, a.name()));
            }
            t.legendaryOptions().stream()
                    .filter(o -> o.saveAction() != null && o.saveAction().name().equals(o.name()))
                    .forEach(o -> played.add(named(t, MonsterFidelity.SECTION_LEGENDARY_ACTION, o.name())));
        }
        return played;
    }

    @Test
    void everySaveActionTheTranscriptionCanPlayIsPlayed() {
        // Worked out from the transcription alone: an action, bonus action or legendary action with a shape that the
        // transcription does not call unsupported. If the compiler refuses one of these (its seed row lacks a DC, its
        // Recharge is not one a d6 can roll, its area has no size), it shows up here by name instead of going unseen.
        List<String> playable = new ArrayList<>();
        Map<String, Integer> bySection = new TreeMap<>();
        int monsters = 0;
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            int before = playable.size();
            for (MonsterMechanics.SaveAction save : src.mechanics().saveActions()) {
                boolean playedSection = List.of(MonsterFidelity.SECTION_ACTION, MonsterFidelity.SECTION_BONUS_ACTION,
                        MonsterFidelity.SECTION_LEGENDARY_ACTION).contains(save.section());
                if (playedSection && save.unsupported() == null && save.shape() != null) {
                    playable.add(named(t, save.section(), save.name()));
                    bySection.merge(save.section(), 1, Integer::sum);
                }
            }
            monsters += playable.size() > before ? 1 : 0;
        }
        assertThat(playedSaveActions()).containsExactlyInAnyOrderElementsOf(playable);
        assertThat(bySection).containsExactly(
                Map.entry(MonsterFidelity.SECTION_ACTION, 110),
                Map.entry(MonsterFidelity.SECTION_BONUS_ACTION, 8),
                Map.entry(MonsterFidelity.SECTION_LEGENDARY_ACTION, 18));
        assertThat(monsters).isEqualTo(96);
    }

    @Test
    void aPlayedSaveActionIsNotAlsoListedAsMissingAndWhatWasNotReadOfItIs() {
        List<String> expectedRiderGaps = new ArrayList<>();
        List<String> played = playedSaveActions();
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            for (MonsterMechanics.SaveAction save : src.mechanics().saveActions()) {
                if (!played.contains(named(t, save.section(), save.name()))) {
                    continue;
                }
                assertThat(t.fidelity().gaps()).as(t.slug()).doesNotContain(gap(save.section(), save.name()));
                if (!save.unread().isEmpty()) {
                    expectedRiderGaps.add(named(t, MonsterFidelity.SECTION_ON_FAIL, save.name()));
                }
            }
        }
        List<String> riderGaps = new ArrayList<>();
        for (MonsterTemplate t : catalog.all()) {
            t.fidelity().gaps().stream()
                    .filter(g -> g.section().equals(MonsterFidelity.SECTION_ON_FAIL))
                    .forEach(g -> riderGaps.add(named(t, g.section(), g.name())));
        }
        assertThat(riderGaps).containsExactlyInAnyOrderElementsOf(expectedRiderGaps).hasSize(5);
    }

    @Test
    void aMultiattackIsEitherPlayedInFullOrItsMissingPartsAreListed() {
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            boolean hasMultiattack = src.actions().stream().anyMatch(a -> a.actionName().equals(MULTIATTACK));
            if (!hasMultiattack) {
                assertThat(t.routines().size()).as(t.slug()).isLessThanOrEqualTo(1);
                continue;
            }
            long attackSlots = src.mechanics().routines().stream()
                    .filter(r -> r.condition() == null)
                    .flatMap(r -> r.steps().stream())
                    .filter(s -> !s.attacks().isEmpty())
                    .count();
            boolean listed = t.fidelity().gaps().stream()
                    .anyMatch(g -> g.section().equals(MonsterFidelity.SECTION_MULTIATTACK) || g.section().equals(MonsterFidelity.SECTION_ACTION));
            assertThat(attackSlots > 0 && !t.routines().isEmpty() || listed).as(t.slug()).isTrue();
        }
    }

    // ---- how complete the models are -----------------------------------------------------------

    @Test
    void theTiersOnlyMoveForward() {
        Map<Tier, Long> counts = new EnumMap<>(Tier.class);
        catalog.all().forEach(t -> counts.merge(t.fidelity().tier(), 1L, Long::sum));
        // A ratchet. Modelling more of the stat blocks moves monsters up a tier: update the numbers when it does. A
        // change in the other direction means something that was played no longer is.
        assertThat(counts).as("monsters by how completely they are modelled")
                .containsEntry(Tier.FULL, 194L)
                .containsEntry(Tier.PARTIAL, 88L)
                .containsEntry(Tier.MINIMAL, 59L);
        assertThat(catalog.all().stream().filter(t -> !t.attacks().isEmpty())).hasSize(337);
        assertThat(catalog.all().stream().filter(t -> t.attacks().isEmpty()).map(MonsterTemplate::slug))
                .containsExactlyInAnyOrder("seahorse", "shrieker-fungus", "vampire-bat", "vampire-mist");
    }

    @Test
    void theGapsAreMostlyWhatTheLaterPhasesModel() {
        Map<String, Long> bySection = catalog.all().stream()
                .flatMap(t -> t.fidelity().gaps().stream())
                .collect(Collectors.groupingBy(Gap::section, Collectors.counting()));
        // A ratchet like the tiers, and the table in docs/monster-fidelity.md: 242 gaps. Playing more of a stat block
        // takes gaps away or moves them to a secondary section (on-hit, on-fail); update the numbers when it does.
        assertThat(bySection).containsOnly(
                Map.entry(MonsterFidelity.SECTION_ACTION, 63L),
                Map.entry(MonsterFidelity.SECTION_MULTIATTACK, 1L),
                Map.entry(MonsterFidelity.SECTION_BONUS_ACTION, 44L),
                Map.entry(MonsterFidelity.SECTION_LEGENDARY_ACTION, 12L),
                Map.entry(MonsterFidelity.SECTION_SPELL, 13L),
                Map.entry(MonsterFidelity.SECTION_REACTION, 12L),
                Map.entry(MonsterFidelity.SECTION_TRAIT, 56L),
                Map.entry(MonsterFidelity.SECTION_ON_HIT, 36L),
                Map.entry(MonsterFidelity.SECTION_ON_FAIL, 5L));
    }

    // ---- a sample of monsters ------------------------------------------------------------------

    private static List<List<String>> routine(MonsterTemplate t, int index) {
        return t.routines().get(index).slots().stream()
                .map(s -> s.options().stream().map(AttackProfile::name).distinct().toList())
                .toList();
    }

    @Test
    void aMonsterWithNothingMissingIsFull() {
        MonsterTemplate scout = catalog.require("scout");
        assertThat(scout.fidelity().tier()).isEqualTo(Tier.FULL);
        assertThat(scout.fidelity().gaps()).isEmpty();
        assertThat(scout.creatureType()).isEqualTo("humanoid");
        assertThat(routine(scout, 0)).containsExactly(List.of("Shortsword", "Longbow"), List.of("Shortsword", "Longbow"));
    }

    @Test
    void theHezrouMakesItsThreeAttacks() {
        MonsterTemplate hezrou = catalog.require("hezrou");
        assertThat(routine(hezrou, 0)).containsExactly(List.of("Rend"), List.of("Rend"), List.of("Rend"));
        assertThat(hezrou.attacksPerTurn()).isEqualTo(3);
        assertThat(hezrou.creatureType()).isEqualTo("fiend");
        assertThat(hezrou.conditionImmunities()).containsExactly(Condition.POISONED);
        assertThat(hezrou.fidelity().tier()).isEqualTo(Tier.FULL);
        assertThat(hezrou.fidelity().gaps()).isEmpty();
    }

    @Test
    void theTrollRegenerates() {
        MonsterTemplate troll = catalog.require("troll");
        assertThat(troll.features()).hasSize(1);
        assertThat(routine(troll, 0)).containsExactly(List.of("Rend"), List.of("Rend"), List.of("Rend"));
        assertThat(troll.fidelity().gaps()).containsExactly(gap(MonsterFidelity.SECTION_TRAIT, "Loathsome Limbs"));
        // With its Regeneration played, nothing of the shield guardian that matters in a fight is missing.
        assertThat(catalog.require("shield-guardian").fidelity().tier()).isEqualTo(Tier.FULL);
        assertThat(havingFeature("regeneration")).containsExactlyInAnyOrder("oni", "shield-guardian", "troll", "troll-limb");
    }

    private static List<String> havingFeature(String id) {
        return catalog.all().stream().filter(t -> t.features().stream().anyMatch(f -> f.create().id().equals(id)))
                .map(MonsterTemplate::slug).toList();
    }

    @Test
    void theTraitsOfAMonsterBecomeItsFeatures() {
        assertThat(catalog.require("balor").features()).extracting(f -> f.create().id())
                .containsExactly("legendary-resistance", "magic-resistance", "death-burst");
        assertThat(havingFeature("death-burst")).containsExactlyInAnyOrder(
                "balor", "dust-mephit", "ice-mephit", "magma-mephit", "magmin", "steam-mephit");
        assertThat(havingFeature("undead-fortitude")).containsExactlyInAnyOrder("ogre-zombie", "zombie");
        assertThat(havingFeature("absorption")).containsExactlyInAnyOrder("clay-golem", "flesh-golem", "iron-golem", "shambling-mound");
        // Every creature has its own: two dragons of one template do not share their uses.
        MonsterTemplate dragon = catalog.require("adult-white-dragon");
        assertThat(dragon.features()).hasSize(1).allSatisfy(f -> assertThat(f.create()).isNotSameAs(f.create()));
    }

    /** "The pirate adds 3 to its AC ... On a miss, the pirate makes one Rapier attack against the triggering creature". */
    @Test
    void aRiposteAnswersWithTheRapierOfTheStatBlock() {
        MonsterTemplate pirate = catalog.require("pirate-captain");
        AttackProfile rapier = pirate.attacks().stream().filter(a -> a.name().equals("Rapier")).findFirst().orElseThrow();
        assertThat(pirate.features()).extracting(f -> f.create().parry().orElseThrow()).containsExactly(new Parry("Riposte", 3, rapier));
        assertThat(catalog.require("knight").features()).extracting(f -> f.create().parry().orElseThrow())
                .containsExactly(new Parry("Parry", 2, null));
    }

    /** What an attack does only at certain times is on its profile, and its average does not count it. */
    @Test
    void theGoblinTheBugbearAndTheMimicStrikeHarderWhenTheTimeIsRight() {
        AttackProfile scimitar = catalog.require("goblin-warrior").attacks().getFirst();
        assertThat(scimitar.conditionalDamage()).containsExactly(new AttackProfile.Conditional(
                new ExtraDamage(Dice.of(1, 4, 0), DamageType.SLASHING), AttackWhen.ADVANTAGE, false));
        assertThat(scimitar.averageDamage()).isEqualTo(5.5);
        AttackProfile bite = catalog.require("mimic").attacks().stream().filter(a -> a.name().equals("Bite")).findFirst().orElseThrow();
        assertThat(bite.advantageWhen()).isEqualTo(AttackWhen.TARGET_HELD);
        assertThat(bite.conditionalDamage()).containsExactly(new AttackProfile.Conditional(
                new ExtraDamage(Dice.of(2, 8, 3), DamageType.PIERCING), AttackWhen.TARGET_HELD, true));
        assertThat(bite.extraDamage()).containsExactly(new ExtraDamage(Dice.of(1, 8, 0), DamageType.ACID));
        // The hammer can be swung or thrown, and has its Advantage either way.
        assertThat(catalog.require("bugbear-warrior").attacks().stream().filter(a -> a.name().equals("Light Hammer")))
                .hasSize(2).allSatisfy(hammer -> assertThat(hammer.advantageWhen()).isEqualTo(AttackWhen.TARGET_HELD));
    }

    private static Rider grip(int escapeDc, int reachFt, String sparedFrom, Condition... conditions) {
        return new Rider(Set.of(conditions), Rider.Until.OPEN, null, Limits.NONE.withHold(new Limits.Hold(escapeDc, false, reachFt, 1, sparedFrom)), null, false);
    }

    /** The rakshasa is Vulnerable to the weapons of the blessed only; the half-dragon resists a type the seed does not name. */
    @Test
    void aDefenceWithANoteIsListedAndNotApplied() {
        MonsterTemplate rakshasa = catalog.require("rakshasa");
        assertThat(rakshasa.damageResponses()).doesNotContainKey(DamageType.PIERCING);
        assertThat(rakshasa.fidelity().gaps()).contains(gap(MonsterFidelity.SECTION_TRAIT,
                "piercing damage from weapons wielded by creatures under the effect of a bless spell"));
        assertThat(catalog.require("half-dragon").fidelity().gaps()).contains(gap(MonsterFidelity.SECTION_TRAIT,
                "damage type chosen for the draconic origin trait below"));
    }

    @Test
    void theTyrannosaurusBitesAndLashesItsTail() {
        MonsterTemplate rex = catalog.require("tyrannosaurus-rex");
        assertThat(routine(rex, 0)).containsExactly(List.of("Bite"), List.of("Tail"));
        // "... it has the Grappled condition (escape DC 17). While Grappled, the target has the Restrained condition and
        // can't be targeted by the tyrannosaurus's Tail." The jaws reach 10 ft. The tail knocks down.
        assertThat(rex.attacks()).extracting(AttackProfile::onHit).containsExactly(
                List.of(grip(17, 10, "Tail", Condition.GRAPPLED, Condition.RESTRAINED)), List.of(Rider.of(Condition.PRONE, Rider.Until.OPEN)));
        assertThat(rex.fidelity().tier()).isEqualTo(Tier.FULL);
    }

    @Test
    void theYoungRedDragonMatchesItsStatBlock() {
        MonsterTemplate young = catalog.require("young-red-dragon");
        assertThat(young.legendaryActions()).isZero();
        assertThat(young.legendaryOptions()).isEmpty();
        assertThat(routine(young, 0)).containsExactly(List.of("Rend"), List.of("Rend"), List.of("Rend"));
        // "Fire Breath (Recharge 5-6). Dexterity Saving Throw: DC 17, each creature in a 30-foot Cone. Failure: 56
        // (16d6) Fire damage. Success: Half damage."
        assertThat(young.saveActions()).containsExactly(new SaveAction(
                FIRE_BREATH, Cost.ACTION, new Area.Cone(30), Ability.DEX, 17, Dice.of(16, 6, 0), DamageType.FIRE, List.of(),
                true, false, new Usage.Recharge(5), List.of(), null, null));
        // With its breath weapon played, nothing of the stat block is missing.
        assertThat(young.fidelity().gaps()).isEmpty();
        assertThat(young.fidelity().tier()).isEqualTo(Tier.FULL);
    }

    @Test
    void theAdultRedDragonPounces() {
        MonsterTemplate adult = catalog.require("adult-red-dragon");
        assertThat(adult.legendaryActions()).isEqualTo(3);
        assertThat(adult.legendaryOptions()).extracting(LegendaryOption::name).containsExactly("Commanding Presence", "Fiery Rays", "Pounce");
        LegendaryOption pounce = legendaryOption(adult, "Pounce");
        assertThat(pounce.moveFt()).isEqualTo(20); // half of 40 ft
        assertThat(pounce.provokes()).isTrue();
        assertThat(pounce.attacks()).extracting(AttackProfile::name).containsExactly("Rend");
        // "Fire Breath (Recharge 5-6). Dexterity Saving Throw: DC 21, each creature in a 60-foot Cone. Failure: 59
        // (17d6) Fire damage. Success: Half damage."
        assertThat(saveAction(adult, FIRE_BREATH)).isEqualTo(new SaveAction(
                FIRE_BREATH, Cost.ACTION, new Area.Cone(60), Ability.DEX, 21, Dice.of(17, 6, 0), DamageType.FIRE, List.of(),
                true, false, new Usage.Recharge(5), List.of(), null, null));
        // Its breath comes before its spells, which are played too ({@link MonsterSpellsTest}).
        assertThat(adult.saveActions()).extracting(SaveAction::name).containsExactly(FIRE_BREATH, "Command", "Fireball");
        assertThat(adult.fidelity()).isEqualTo(new MonsterFidelity(Tier.FULL, List.of()));
    }

    private static SaveAction saveAction(MonsterTemplate t, String name) {
        return t.saveActions().stream().filter(a -> a.name().equals(name)).findFirst().orElseThrow();
    }

    private static LegendaryOption legendaryOption(MonsterTemplate t, String name) {
        return t.legendaryOptions().stream().filter(o -> o.name().equals(name)).findFirst().orElseThrow();
    }

    @Test
    void theAdultBlackDragonBreathesALineAndSendsInsects() {
        MonsterTemplate black = catalog.require("adult-black-dragon");
        // "Acid Breath (Recharge 5-6). Dexterity Saving Throw: DC 18, each creature in a 60-foot-long, 5-footwide Line.
        // Failure: 54 (12d8) Acid damage. Success: Half damage."
        assertThat(saveAction(black, "Acid Breath")).isEqualTo(new SaveAction(
                "Acid Breath", Cost.ACTION, new Area.Line(60, 5), Ability.DEX, 18, Dice.of(12, 8, 0), DamageType.ACID, List.of(),
                true, false, new Usage.Recharge(5), List.of(), null, null));
        // "Cloud of Insects. Dexterity Saving Throw: DC 17, one creature the dragon can see within 120 feet. Failure:
        // 22 (4d10) Poison damage, and the target has Disadvantage on saving throws to maintain Concentration until
        // the end of its next turn. Failure or Success: The dragon can't take this action again until the start of
        // its next turn." No Success clause: a success takes nothing.
        assertThat(black.legendaryOptions()).extracting(LegendaryOption::name).containsExactly("Cloud of Insects", "Frightful Presence", "Pounce");
        assertThat(legendaryOption(black, "Cloud of Insects")).isEqualTo(LegendaryOption.of(
                new SaveAction("Cloud of Insects", Cost.LEGENDARY, new Area.Single(120), Ability.DEX, 17, Dice.of(4, 10, 0),
                        DamageType.POISON, List.of(), false, false, new Usage.AtWill(),
                        List.of(new Rider(Set.of(), Rider.Until.END_OF_TARGET_TURN, null,
                                Limits.NONE.withPenalties(new Limits.Penalties(0, null, true, false, null)), null, false)), null, null),
                true));
        assertThat(black.legendaryActions()).isEqualTo(3);
        assertThat(black.fidelity().gaps()).isEmpty();
    }

    @Test
    void theLichDisruptsLifeOnceARound() {
        MonsterTemplate lich = catalog.require("lich");
        // "Disrupt Life. Constitution Saving Throw: DC 20, each creature that isn't an Undead in a 20-foot Emanation
        // originating from the lich. Failure: 31 (9d6) Necrotic damage. Success: Half damage. Failure or Success: The
        // lich can't take this action again until the start of its next turn."
        assertThat(lich.legendaryOptions()).extracting(LegendaryOption::name).containsExactly("Disrupt Life", "Frightening Gaze");
        assertThat(legendaryOption(lich, "Disrupt Life")).isEqualTo(LegendaryOption.of(
                new SaveAction("Disrupt Life", Cost.LEGENDARY, new Area.Emanation(20), Ability.CON, 20, Dice.of(9, 6, 0),
                        DamageType.NECROTIC, List.of(), true, false, new Usage.AtWill(), List.of(), TargetState.NOT_UNDEAD, null),
                true));
        // None of its legendary options is an attack, so before save actions were played it took no legendary actions.
        assertThat(lich.legendaryActions()).isEqualTo(3);
        assertThat(lich.saveActions()).extracting(SaveAction::name).containsExactly("Fireball");
        assertThat(lich.fidelity().gaps())
                .contains(gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Deathly Teleport"))
                .doesNotContain(gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Disrupt Life"),
                        gap(MonsterFidelity.SECTION_ON_FAIL, "Disrupt Life"));
    }

    @Test
    void theGhostsVisageSparesWhoeverWithstoodIt() {
        MonsterTemplate ghost = catalog.require("ghost");
        // "Horrific Visage. Wisdom Saving Throw: DC 13, each creature in a 60-foot Cone that can see the ghost and
        // isn't an Undead. Failure: 10 (2d6 + 3) Psychic damage, and the target has the Frightened condition until the
        // start of the ghost's next turn. Success: The target is immune to this ghost's Horrific Visage for 24 hours."
        assertThat(ghost.saveActions()).containsExactly(new SaveAction(
                "Horrific Visage", Cost.ACTION, new Area.Cone(60), Ability.WIS, 13, Dice.of(2, 6, 3), DamageType.PSYCHIC, List.of(),
                false, true, new Usage.AtWill(), List.of(Rider.of(Condition.FRIGHTENED, Rider.Until.START_OF_SOURCE_TURN)), TargetState.NOT_UNDEAD, null));
        // Possession is not read, so it is not played.
        assertThat(ghost.fidelity().gaps()).containsExactly(
                gap(MonsterFidelity.SECTION_TRAIT, "Incorporeal Movement"),
                gap(MonsterFidelity.SECTION_ACTION, "Etherealness"),
                gap(MonsterFidelity.SECTION_ACTION, "Possession"));
        assertThat(ghost.fidelity().tier()).isEqualTo(Tier.MINIMAL);
    }

    @Test
    void saveActionsKeepTheirLimitsAndEveryDamageType() {
        // Nalfeshnee, a bonus action: "Horror Nimbus (Recharge 5-6). Wisdom Saving Throw: DC 15, each creature in a
        // 15-foot Emanation originating from the nalfeshnee. Failure: 28 (8d6) Psychic damage, and the target has the
        // Frightened condition ... Success: The target is immune to this nalfeshnee's Horror Nimbus for 24 hours."
        assertThat(catalog.require("nalfeshnee").saveActions()).containsExactly(new SaveAction(
                "Horror Nimbus", Cost.BONUS_ACTION, new Area.Emanation(15), Ability.WIS, 15, Dice.of(8, 6, 0), DamageType.PSYCHIC,
                List.of(), false, true, new Usage.Recharge(5), List.of(), null, null));
        // Vrock: "Spores (Recharge 6). Constitution Saving Throw: DC 15, each creature in a 20-foot Emanation ... The target has the
        // Poisoned condition and repeats the save ... While Poisoned, the target takes 5 (1d10) Poison damage at the start of each of its turns."
        SaveAction spores = saveAction(catalog.require("vrock"), "Spores");
        assertThat(spores.dealsDamage()).as("not at once").isFalse();
        assertThat(spores.usage()).isEqualTo(new Usage.Recharge(6));
        assertThat(spores.onFail()).containsExactly(new Rider(Set.of(Condition.POISONED), Rider.Until.OPEN, new RepeatSave(Ability.CON, 15, true),
                Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(1, 10), DamageType.POISON, null)), null, false));
        // Vrock: "Stunning Screech (1/Day). Constitution Saving Throw: DC 15, each creature in a 20-foot Emanation
        // originating from the vrock (demons succeed automatically). Failure: 10 (3d6) Thunder damage, and the target
        // has the Stunned condition until the end of the vrock's next turn."
        assertThat(catalog.require("vrock").saveActions()).containsExactly(spores, new SaveAction(
                "Stunning Screech", Cost.ACTION, new Area.Emanation(20), Ability.CON, 15, Dice.of(3, 6, 0), DamageType.THUNDER,
                List.of(), false, false, new Usage.PerDay(1), List.of(Rider.of(Condition.STUNNED, Rider.Until.END_OF_SOURCE_TURN)),
                TargetState.NOT_A_DEMON, null));
        // Salamander: "Constrict. Strength Saving Throw: DC 15, one Large or smaller creature the salamander can see
        // within 10 feet. Failure: 11 (2d6 + 4) Bludgeoning damage plus 7 (2d6) Fire damage. The target has the
        // Grappled condition (escape DC 14), and it has the Restrained condition until the grapple ends."
        assertThat(saveAction(catalog.require("salamander"), "Constrict")).isEqualTo(new SaveAction(
                "Constrict", Cost.ACTION, new Area.Single(10), Ability.STR, 15, Dice.of(2, 6, 4), DamageType.BLUDGEONING,
                List.of(new ExtraDamage(Dice.of(2, 6, 0), DamageType.FIRE)), false, false, new Usage.AtWill(),
                List.of(grip(14, 10, null, Condition.GRAPPLED, Condition.RESTRAINED)), null, null));
        // Adult bronze dragon, a legendary action it may take any number of times a round: "Thunderclap. Constitution
        // Saving Throw: DC 17, each creature in a 20-foot-radius Sphere centered on a point the dragon can see within
        // 90 feet. Failure: 10 (3d6) Thunder damage, and the target has the Deafened condition until the end of its
        // next turn."
        assertThat(legendaryOption(catalog.require("adult-bronze-dragon"), "Thunderclap")).isEqualTo(LegendaryOption.of(
                new SaveAction("Thunderclap", Cost.LEGENDARY, new Area.Sphere(20, 90), Ability.CON, 17, Dice.of(3, 6, 0),
                        DamageType.THUNDER, List.of(), false, false, new Usage.AtWill(),
                        List.of(Rider.of(Condition.DEAFENED, Rider.Until.END_OF_TARGET_TURN)), null, null),
                false));
        // Lion, no damage at all: "Roar. Wisdom Saving Throw: DC 11, one creature within 15 feet. Failure: The target has
        // the Frightened condition until the start of the lion's next turn."
        assertThat(catalog.require("lion").saveActions()).containsExactly(new SaveAction(
                "Roar", Cost.ACTION, new Area.Single(15), Ability.WIS, 11, null, null, List.of(), false, false, new Usage.AtWill(),
                List.of(Rider.of(Condition.FRIGHTENED, Rider.Until.START_OF_SOURCE_TURN)), null, null));
    }

    @Test
    void legendaryOptionsKeepTheirStatBlockOrder() {
        // The order is the engine's tie-break between options worth the same.
        for (String slug : List.of("adult-brass-dragon", "ancient-brass-dragon")) {
            assertThat(catalog.require(slug).legendaryOptions()).as(slug)
                    .extracting(LegendaryOption::name).containsExactly("Blazing Light", "Pounce", "Scorching Sands");
        }
        for (String slug : List.of("adult-bronze-dragon", "ancient-bronze-dragon")) {
            assertThat(catalog.require(slug).legendaryOptions()).as(slug)
                    .extracting(LegendaryOption::name).containsExactly("Guiding Light", "Pounce", "Thunderclap");
        }
        assertThat(catalog.require("ancient-black-dragon").legendaryOptions())
                .extracting(LegendaryOption::name).containsExactly("Cloud of Insects", "Frightful Presence", "Pounce");
        // Everywhere, the options played are the transcribed ones that are played, in the transcription's order.
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            List<String> played = t.legendaryOptions().stream().map(LegendaryOption::name).toList();
            List<String> transcribed = src.mechanics().legendaryOptions().stream()
                    .map(MonsterMechanics.LegendaryOption::name).filter(played::contains).toList();
            assertThat(played).as(t.slug()).isEqualTo(transcribed);
        }
    }

    /** For each part of a routine, the names of the save actions it may be. */
    private static List<List<String>> usesOf(MonsterTemplate t, int index) {
        return t.routines().get(index).slots().stream().map(s -> s.saveActions().stream().map(SaveAction::name).toList()).toList();
    }

    @Test
    void aSaveActionThatAMultiattackNamesIsAPartOfItsRoutine() {
        // "The chimera makes one Ram attack, one Bite attack, and one Claw attack. It can replace the Claw attack with
        // a use of Fire Breath if available." "Fire Breath (Recharge 5-6). Dexterity Saving Throw: DC 15, each creature
        // in a 15-foot Cone. Failure: 31 (7d8) Fire damage. Success: Half damage."
        MonsterTemplate chimera = catalog.require("chimera");
        assertThat(chimera.saveActions()).containsExactly(new SaveAction(
                FIRE_BREATH, Cost.ACTION, new Area.Cone(15), Ability.DEX, 15, Dice.of(7, 8, 0), DamageType.FIRE, List.of(),
                true, false, new Usage.Recharge(5), List.of(), null, null));
        assertThat(routine(chimera, 0)).containsExactly(List.of("Ram"), List.of("Bite"), List.of("Claw"));
        assertThat(usesOf(chimera, 0)).containsExactly(List.of(), List.of(), List.of(FIRE_BREATH));
        assertThat(chimera.fidelity().tier()).isEqualTo(Tier.FULL);

        // "The behir makes one Bite attack and uses Constrict.": a part that is never an attack, so one attack a turn.
        MonsterTemplate behir = catalog.require("behir");
        assertThat(behir.saveActions()).extracting(SaveAction::name).containsExactly("Constrict", "Lightning Breath");
        assertThat(routine(behir, 0)).containsExactly(List.of("Bite"), List.of());
        assertThat(usesOf(behir, 0)).containsExactly(List.of(), List.of("Constrict"));
        assertThat(behir.attacksPerTurn()).isEqualTo(1);
        assertThat(behir.fidelity().gaps()).containsExactly(gap(MonsterFidelity.SECTION_BONUS_ACTION, "Swallow"));

        // "The planetar makes three Radiant Sword attacks or uses Holy Burst twice.": a routine of its own.
        MonsterTemplate planetar = catalog.require("planetar");
        assertThat(routine(planetar, 1)).containsExactly(List.of(), List.of());
        assertThat(usesOf(planetar, 1)).containsExactly(List.of("Holy Burst"), List.of("Holy Burst"));
        assertThat(planetar.attacksPerTurn()).isEqualTo(3);

        // "The naga makes two Bite attacks. It can replace any attack with a use of Poisonous Spittle."
        assertThat(usesOf(catalog.require("guardian-naga"), 0)).containsExactly(List.of("Poisonous Spittle"), List.of("Poisonous Spittle"));

        // "The kraken makes two Tentacle attacks and uses Fling, Lightning Strike, or Swallow.": Swallow is not played.
        MonsterTemplate kraken = catalog.require("kraken");
        assertThat(usesOf(kraken, 0)).containsExactly(List.of(), List.of(), List.of("Fling", "Lightning Strike"));
        assertThat(kraken.fidelity().gaps()).contains(gap(MonsterFidelity.SECTION_ACTION, "Swallow"));
    }

    @Test
    void everySaveActionThatAMultiattackNamesAndTheEnginePlaysIsInARoutineAndTheRestAreGaps() {
        List<String> named = new ArrayList<>();
        for (MonsterSource src : sources) {
            MonsterTemplate t = catalog.require(src.monster().monsterSlug());
            Set<String> parts = new TreeSet<>();
            src.mechanics().routines().stream().filter(r -> r.condition() == null)
                    .forEach(r -> r.steps().forEach(step -> parts.addAll(step.abilities())));
            src.mechanics().replacements().forEach(r -> parts.addAll(r.abilities()));
            Set<String> played = t.routines().stream().flatMap(r -> r.slots().stream()).flatMap(s -> s.saveActions().stream())
                    .filter(a -> a.spell() == null).map(SaveAction::name).collect(Collectors.toCollection(TreeSet::new));
            if (!played.isEmpty()) {
                named.add(t.slug());
            }
            List<String> its = t.saveActions().stream().map(SaveAction::name).toList();
            assertThat(played).as(t.slug()).isEqualTo(parts.stream().filter(its::contains).collect(Collectors.toCollection(TreeSet::new)));
            parts.removeAll(played);
            assertThat(parts).as(t.slug()).allMatch(part -> t.fidelity().gaps().stream().anyMatch(g -> g.name().equals(part)));
        }
        assertThat(named).containsExactly(
                "aboleth", "adult-brass-dragon", "adult-bronze-dragon", "adult-copper-dragon", "adult-gold-dragon", "adult-silver-dragon",
                "ancient-brass-dragon", "ancient-bronze-dragon", "ancient-copper-dragon", "ancient-gold-dragon", "ancient-silver-dragon",
                "behir", "chain-devil", "chimera", "chuul", "doppelganger", "erinyes", "giant-constrictor-snake", "glabrezu", "gladiator",
                "guardian-naga", "horned-devil", "kraken", "lamia", "lion", "marilith", "mummy", "mummy-lord", "pirate", "planetar",
                "salamander", "wight", "young-brass-dragon", "young-bronze-dragon", "young-copper-dragon", "young-gold-dragon",
                "young-silver-dragon");
    }

    @Test
    void aLegendaryOptionMayUseASaveActionByName() {
        // "Storm Bolt. The kraken uses Lightning Strike."
        MonsterTemplate kraken = catalog.require("kraken");
        assertThat(kraken.legendaryOptions()).containsExactly(new LegendaryOption(
                "Storm Bolt", List.of(), 0, false, saveAction(kraken, "Lightning Strike").at(Cost.LEGENDARY), false));
        assertThat(kraken.legendaryActions()).isEqualTo(3);
        assertThat(kraken.fidelity().gaps()).contains(gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Toxic Ink"));
        // "Glare. The mummy uses Dreadful Glare. The mummy can't take this action again until the start of its next turn."
        MonsterTemplate mummy = catalog.require("mummy-lord");
        assertThat(legendaryOption(mummy, "Glare")).isEqualTo(new LegendaryOption(
                "Glare", List.of(), 0, false, saveAction(mummy, "Dreadful Glare").at(Cost.LEGENDARY), true));
        // "If the aboleth has at least one creature Charmed or Grappled, it uses Consume Memories and regains 5 (1d10) Hit
        // Points.": more than the use of an action.
        assertThat(catalog.require("aboleth").fidelity().gaps()).contains(gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Psychic Drain"));
    }

    @Test
    void aGoblinIsAFeyAndDealsItsExtraDamageOnlyWithAdvantage() {
        MonsterTemplate goblin = catalog.require("goblin-warrior");
        assertThat(goblin.creatureType()).isEqualTo("fey");
        assertThat(goblin.attacks()).extracting(AttackProfile::averageDamage).containsExactly(5.5, 5.5);
    }

    @Test
    void tinyBeastsCanBite() {
        for (String slug : List.of("rat", "bat", "cat", "frog", "hawk", "lizard", "owl", "raven", "weasel", "badger", "crab")) {
            MonsterTemplate t = catalog.require(slug);
            assertThat(t.attacks()).as(slug).hasSize(1);
            assertThat(t.attacks().get(0).averageDamage()).as(slug).isEqualTo(1.0);
        }
    }

    @Test
    void attacksThatCanBeThrownHaveARangedTwin() {
        MonsterTemplate ogre = catalog.require("ogre");
        Map<String, Long> profiles = ogre.attacks().stream().collect(Collectors.groupingBy(AttackProfile::name, Collectors.counting()));
        assertThat(profiles).containsEntry("Greatclub", 1L).containsEntry("Javelin", 2L);
        assertThat(ogre.attacks().stream().collect(Collectors.toMap(a -> a.name() + ":" + a.kind().name(), Function.identity())))
                .containsKeys("Javelin:MELEE", "Javelin:RANGED");
    }

    @Test
    void aSwapGoesOnTheWeakestAttack() {
        // "three Ice Spear attacks; it can replace one attack with a Tail attack": the Tail is the stronger attack.
        assertThat(routine(catalog.require("ice-devil"), 0))
                .containsExactly(List.of("Ice Spear"), List.of("Ice Spear"), List.of("Ice Spear", "Tail"));
    }

    @Test
    void theLibraryMonstersAreNotAllHumanoids() {
        // What Hold Person can and cannot take hold of in the scenario library.
        assertThat(catalog.require("bandit").creatureType()).isEqualTo("humanoid");
        assertThat(catalog.require("bugbear-warrior").creatureType()).isEqualTo("fey");
        assertThat(catalog.require("hobgoblin-warrior").creatureType()).isEqualTo("fey");
        assertThat(catalog.require("gnoll-warrior").creatureType()).isEqualTo("fiend");
        assertThat(catalog.require("ogre").creatureType()).isEqualTo("giant");
    }
}
