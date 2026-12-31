package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;

/**
 * The rows of one stat block that move the monster (a charge, a rampage, a teleport), as the engine plays them. What the row
 * does is the transcription's to say, how often it can be used the seed's.
 */
final class MonsterMoves {

    /** What the engine plays, by the row it stands for, in the transcription's order. */
    private final Map<MonsterMechanics.Row, SpecialMove> played = new LinkedHashMap<>();

    private MonsterMoves() {}

    /** @param atWill the attacks the monster can always make, by name: a rampage ends in one of them */
    static MonsterMoves compile(MonsterSource src, Map<String, List<AttackProfile>> atWill) {
        MonsterMoves out = new MonsterMoves();
        for (MonsterMechanics.Row row : src.mechanics().rows()) {
            if (row.trait() instanceof MonsterMechanics.Move move) {
                src.actions().stream()
                        .filter(seed -> seed.actionName().equals(row.name()) && seed.actionSection().replace('_', '-').equals(row.section()))
                        .findFirst()
                        .flatMap(seed -> move(row, move, seed, atWill))
                        .ifPresent(compiled -> out.played.put(row, compiled));
            }
        }
        return out;
    }

    List<SpecialMove> moves() {
        return List.copyOf(played.values());
    }

    boolean plays(MonsterMechanics.Row row) {
        return played.containsKey(row);
    }

    /** The move a row stands for; empty for a rampage with an attack the monster cannot make in melee at will. */
    private static Optional<SpecialMove> move(
            MonsterMechanics.Row row, MonsterMechanics.Move move, ActionRow seed, Map<String, List<AttackProfile>> atWill) {
        SaveAction.Usage usage = MonsterSaveActions.usage(seed);
        return switch (move) {
            case MonsterMechanics.Move.Charge(boolean halfSpeed) -> Optional.of(new SpecialMove.Charge(row.name(), halfSpeed));
            case MonsterMechanics.Move.Rampage(String attack) -> atWill.getOrDefault(attack, List.of()).stream()
                    .filter(profile -> profile.kind() == AttackKind.MELEE)
                    .findFirst()
                    .map(profile -> new SpecialMove.Rampage(row.name(), profile, usage));
            case MonsterMechanics.Move.Teleport(int rangeFt) -> Optional.of(new SpecialMove.Teleport(row.name(), cost(row), rangeFt, usage));
        };
    }

    private static SaveAction.Cost cost(MonsterMechanics.Row row) {
        return row.section().equals(MonsterFidelity.SECTION_ACTION) ? SaveAction.Cost.ACTION : SaveAction.Cost.BONUS_ACTION;
    }
}
