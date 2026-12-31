package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;

/**
 * Turns the transcription of a stat block's prose into what the engine can play: the attack routines of its
 * Multiattack, and the attacks and save actions its legendary actions use. Whatever the prose asks for that is neither
 * (a breath weapon inside a Multiattack, a spell, a legendary option that is not an attack or a save action the engine
 * plays) is recorded as a gap instead. One instance compiles one monster.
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
     * The ways the monster may spend its Attack action: one routine per Multiattack alternative, then one single
     * attack with whichever attacks no Multiattack uses (a giant that makes two melee attacks can still throw one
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
                out.add(new AttackRoutine(withReplacements(slots, used)));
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

    /** One slot per attack of the routine; steps that are not attacks become gaps. */
    private List<AttackRoutine.Slot> slotsOf(MonsterMechanics.Routine routine, Set<String> used) {
        List<AttackRoutine.Slot> slots = new ArrayList<>();
        for (MonsterMechanics.Step step : routine.steps()) {
            noteAbilities(step.abilities());
            List<AttackProfile> options = resolve(step.attacks(), used);
            if (!options.isEmpty()) {
                for (int i = 0; i < step.count(); i++) {
                    slots.add(new AttackRoutine.Slot(options));
                }
            }
        }
        return slots;
    }

    /** The slots with every attack a replacement allows added as a further option of the slots it may replace. */
    private List<AttackRoutine.Slot> withReplacements(List<AttackRoutine.Slot> slots, Set<String> used) {
        List<AttackRoutine.Slot> out = new ArrayList<>(slots);
        for (MonsterMechanics.Replacement replacement : mechanics.replacements()) {
            List<AttackProfile> extra = resolve(replacement.attacks(), used);
            if (!extra.isEmpty()) {
                widen(out, replacement, extra);
            }
        }
        return out;
    }

    /**
     * Add {@code extra} to the slots a replacement covers: the slots of the attack it names, else the {@code count}
     * weakest attacks of the routine (all of them when any number may be replaced), since those are the ones a
     * monster would give up.
     */
    private static void widen(List<AttackRoutine.Slot> slots, MonsterMechanics.Replacement replacement, List<AttackProfile> extra) {
        Set<Integer> covered = replacement.target() == null ? weakest(slots, replacement.count()) : slotsOf(slots, replacement.target());
        for (int i : covered) {
            List<AttackProfile> options = new ArrayList<>(slots.get(i).options());
            extra.stream().filter(e -> !options.contains(e)).forEach(options::add);
            slots.set(i, new AttackRoutine.Slot(options));
        }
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

    /** The positions of the {@code count} slots that deal the least at their best (every slot for 0); later ones first among equals. */
    private static Set<Integer> weakest(List<AttackRoutine.Slot> slots, int count) {
        List<Integer> order = new ArrayList<>();
        for (int i = slots.size() - 1; i >= 0; i--) {
            order.add(i);
        }
        order.sort(Comparator.comparingDouble(i -> best(slots.get(i))));
        int take = count == 0 ? slots.size() : Math.min(count, slots.size());
        return new LinkedHashSet<>(order.subList(0, take));
    }

    private static double best(AttackRoutine.Slot slot) {
        return slot.options().stream().mapToDouble(AttackProfile::averageDamage).max().orElseThrow();
    }

    /**
     * The legendary options the engine plays, in stat-block order: those that make an attack, with "half its Speed"
     * worked out from the monster's speed (rounded down to a whole cell), and those that are a save action. Options
     * that do anything else become gaps.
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
                saveActions.legendaryOption(option.name()).ifPresentOrElse(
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

    /** Record the parts of a Multiattack that are not attacks the engine can make, once each. */
    private void noteAbilities(List<String> abilities) {
        for (String ability : abilities) {
            Gap gap = new Gap(MonsterFidelity.SECTION_MULTIATTACK, ability);
            if (!gaps.contains(gap)) {
                gaps.add(gap);
            }
        }
    }
}
