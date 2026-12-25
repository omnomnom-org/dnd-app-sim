package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;

/**
 * Turns the transcription of a stat block's prose into what the engine can play: the attack routines of its
 * Multiattack, with the save actions that are a part of them or may replace an attack, and the attacks and save actions its
 * legendary actions use. Whatever the prose asks for that is neither (a spell, a save action the engine does not play, a
 * legendary option that is not an attack or a save action) is recorded as a gap instead. One instance compiles one monster.
 */
final class MonsterTactics {

    private static final int CELL_FT = 5;

    private final MonsterMechanics mechanics;
    private final Map<String, List<AttackProfile>> attacksByName;
    private final MonsterSaveActions saveActions;
    private final List<Gap> gaps = new ArrayList<>();

    /**
     * @param attacksByName the monster's at-will attacks, by stat-block name, in stat-block order
     * @param saveActions the monster's save actions that the engine plays
     */
    MonsterTactics(MonsterMechanics mechanics, Map<String, List<AttackProfile>> attacksByName, MonsterSaveActions saveActions) {
        this.mechanics = mechanics;
        this.attacksByName = attacksByName;
        this.saveActions = saveActions;
    }

    /** What the prose asked for that could not be turned into attacks or save actions, in the order it was met. */
    List<Gap> gaps() {
        return List.copyOf(gaps);
    }

    /**
     * The ways the monster may spend its Attack action: one routine per Multiattack alternative, each followed by those in which
     * one use takes the place of several of its attacks, then one single attack with whichever attacks no Multiattack uses (a giant that makes two melee attacks can still throw one
     * rock). A monster without Multiattack gets that single attack alone; one without attacks gets nothing.
     */
    List<AttackRoutine> routines() {
        List<AttackRoutine> out = new ArrayList<>();
        Set<String> used = new LinkedHashSet<>();
        for (MonsterMechanics.Routine routine : mechanics.routines()) {
            if (routine.condition() != null) {
                gaps.add(new Gap(MonsterFidelity.SECTION_MULTIATTACK, routine.condition()));
                continue;
            }
            List<AttackRoutine.Slot> slots = slotsOf(routine, used);
            if (!slots.isEmpty()) {
                List<AttackRoutine.Slot> replaceable = withReplacements(slots, used);
                out.add(new AttackRoutine(replaceable));
                out.addAll(withOneForSeveral(replaceable, used));
            }
        }
        mechanics.replacements().forEach(r -> noteAbilities(r.abilities()));
        List<AttackProfile> unused = attacksByName.entrySet().stream()
                .filter(e -> !used.contains(e.getKey()))
                .flatMap(e -> e.getValue().stream())
                .toList();
        if (!unused.isEmpty()) {
            out.add(new AttackRoutine(List.of(new AttackRoutine.Slot(unused))));
        }
        return out;
    }

    /**
     * One slot for each time a step is made: an attack with any of the attacks it names, or any of the save actions it uses
     * that the engine plays. What the engine does not play becomes a gap, and a step of nothing else is left out.
     */
    private List<AttackRoutine.Slot> slotsOf(MonsterMechanics.Routine routine, Set<String> used) {
        List<AttackRoutine.Slot> slots = new ArrayList<>();
        for (MonsterMechanics.Step step : routine.steps()) {
            noteAbilities(step.abilities());
            List<AttackProfile> options = resolve(step.attacks(), used);
            List<SaveAction> uses = played(step.abilities());
            if (!options.isEmpty() || !uses.isEmpty()) {
                slots.addAll(Collections.nCopies(step.count(), new AttackRoutine.Slot(options, uses)));
            }
        }
        return slots;
    }

    /** The slots with every attack and save action a replacement allows added to those it may replace. */
    private List<AttackRoutine.Slot> withReplacements(List<AttackRoutine.Slot> slots, Set<String> used) {
        List<AttackRoutine.Slot> out = new ArrayList<>(slots);
        for (MonsterMechanics.Replacement replacement : mechanics.replacements().stream().filter(r -> r.count() <= 1).toList()) {
            List<AttackProfile> attacks = resolve(replacement.attacks(), used);
            List<SaveAction> uses = played(replacement.abilities());
            if (!attacks.isEmpty() || !uses.isEmpty()) {
                widen(out, replacement, attacks, uses);
            }
        }
        return out;
    }

    /** "It can replace two attacks with a use of Sleep Breath": a routine of its own, with one part in the place of the two weakest. */
    private List<AttackRoutine> withOneForSeveral(List<AttackRoutine.Slot> slots, Set<String> used) {
        List<AttackRoutine> out = new ArrayList<>();
        for (MonsterMechanics.Replacement replacement : mechanics.replacements().stream().filter(r -> r.count() > 1).toList()) {
            List<AttackProfile> attacks = resolve(replacement.attacks(), used);
            List<SaveAction> uses = played(replacement.abilities());
            Set<Integer> givenUp = weakest(slots, replacement.count());
            if (givenUp.size() == replacement.count() && (!attacks.isEmpty() || !uses.isEmpty())) {
                List<AttackRoutine.Slot> parts = new ArrayList<>();
                for (int i = 0; i < slots.size(); i++) {
                    if (!givenUp.contains(i)) {
                        parts.add(slots.get(i));
                    } else if (i == Collections.min(givenUp)) {
                        parts.add(new AttackRoutine.Slot(attacks, uses));
                    }
                }
                out.add(new AttackRoutine(parts));
            }
        }
        return out;
    }

    /**
     * Add {@code attacks} and {@code uses} to the slots a replacement covers: the slots of the attack it names, else the
     * {@code count} weakest attacks of the routine (all of them when any number may be replaced), since those are the ones a
     * monster would give up.
     */
    private static void widen(
            List<AttackRoutine.Slot> slots, MonsterMechanics.Replacement replacement, List<AttackProfile> attacks, List<SaveAction> uses) {
        Set<Integer> covered = replacement.target() == null ? weakest(slots, replacement.count()) : slotsOf(slots, replacement.target());
        for (int i : covered) {
            AttackRoutine.Slot slot = slots.get(i);
            slots.set(i, new AttackRoutine.Slot(withThese(slot.options(), attacks), withThese(slot.saveActions(), uses)));
        }
    }

    /** {@code known}, then those of {@code more} that are not among them. */
    private static <T> List<T> withThese(List<T> known, List<T> more) {
        return Stream.concat(known.stream(), more.stream()).distinct().toList();
    }

    /** The positions of the slots that may be made with the named attack. */
    private static Set<Integer> slotsOf(List<AttackRoutine.Slot> slots, String attack) {
        Set<Integer> out = new LinkedHashSet<>();
        for (int i = 0; i < slots.size(); i++) {
            if (slots.get(i).options().stream().anyMatch(o -> o.name().equals(attack))) {
                out.add(i);
            }
        }
        return out;
    }

    /**
     * The positions of the {@code count} attacks that deal the least at their best (every attack for 0); later ones first
     * among equals. A slot that is never an attack is none to replace.
     */
    private static Set<Integer> weakest(List<AttackRoutine.Slot> slots, int count) {
        List<Integer> order = new ArrayList<>();
        for (int i = slots.size() - 1; i >= 0; i--) {
            if (!slots.get(i).options().isEmpty()) {
                order.add(i);
            }
        }
        order.sort(Comparator.comparingDouble(i -> best(slots.get(i))));
        int take = count == 0 ? order.size() : Math.min(count, order.size());
        return new LinkedHashSet<>(order.subList(0, take));
    }

    private static double best(AttackRoutine.Slot slot) {
        return slot.options().stream().mapToDouble(AttackProfile::averageDamage).max().orElseThrow();
    }

    /**
     * The legendary options the engine plays, in stat-block order: those that make an attack, with "half its Speed"
     * worked out from the monster's speed (rounded down to a whole cell), those that are a save action, and those that use one
     * of the monster's save actions by name ("The kraken uses Lightning Strike"). Options that do anything else become gaps.
     *
     * <p>An option holds an attack or a save action, never both. One that makes an attack and also forces a saving
     * throw is played as the attack; its saving throw, with whatever that does, is listed as one {@code on-fail} gap
     * under the option's name.
     */
    List<LegendaryOption> legendaryOptions(int speedFt) {
        List<LegendaryOption> out = new ArrayList<>();
        for (MonsterMechanics.LegendaryOption option : mechanics.legendaryOptions()) {
            List<AttackProfile> attacks = option.attacks().stream()
                    .flatMap(name -> attacksByName.getOrDefault(name, List.of()).stream())
                    .toList();
            if (attacks.isEmpty()) {
                saveActions.legendaryOption(option).ifPresentOrElse(
                        out::add, () -> gaps.add(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, option.name())));
            } else {
                int moveFt = option.halfSpeedMove() ? speedFt / 2 / CELL_FT * CELL_FT : option.moveFt();
                out.add(new LegendaryOption(option.name(), attacks, moveFt, option.provokes()));
                if (forcesASavingThrow(option)) {
                    gaps.add(new Gap(MonsterFidelity.SECTION_ON_FAIL, option.name()));
                }
            }
        }
        return out;
    }

    /** Whether the prose of the legendary option was transcribed as forcing a saving throw, playable or not. */
    private boolean forcesASavingThrow(MonsterMechanics.LegendaryOption option) {
        return mechanics.saveActions().stream()
                .anyMatch(s -> s.section().equals(MonsterFidelity.SECTION_LEGENDARY_ACTION) && s.name().equals(option.name()));
    }

    /**
     * The profiles of the named attacks, marking each as used by the Multiattack; a name that is not one of the
     * monster's at-will attacks becomes a gap.
     */
    private List<AttackProfile> resolve(List<String> names, Set<String> used) {
        List<AttackProfile> out = new ArrayList<>();
        for (String name : names) {
            List<AttackProfile> profiles = attacksByName.get(name);
            if (profiles == null) {
                noteAbilities(List.of(name));
            } else {
                used.add(name);
                out.addAll(profiles);
            }
        }
        return out;
    }

    /** Those of the abilities a Multiattack names that are save actions the engine plays, in the order it names them. */
    private List<SaveAction> played(List<String> abilities) {
        return abilities.stream().map(saveActions::action).flatMap(Optional::stream).toList();
    }

    /** Record the parts of a Multiattack that are neither attacks nor save actions the engine can play, once each. */
    private void noteAbilities(List<String> abilities) {
        for (String ability : abilities) {
            Gap gap = new Gap(MonsterFidelity.SECTION_MULTIATTACK, ability);
            if (saveActions.action(ability).isEmpty() && !gaps.contains(gap)) {
                gaps.add(gap);
            }
        }
    }
}
