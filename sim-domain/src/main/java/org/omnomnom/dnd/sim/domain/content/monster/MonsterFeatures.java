package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.Parry;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;

/**
 * The traits, bonus actions and reactions of one stat block that the engine plays, as the features of the creature: Regeneration, those
 * the transcription recognized ({@link MonsterMechanics.Trait}), and what happens when the monster dies.
 */
final class MonsterFeatures {

    /** The rows of which only a part is played, and which stay a gap for the rest: nobody hides. */
    private static final Set<MonsterMechanics.Trait> IN_PART = Set.of(
            MonsterMechanics.Trait.Plain.DISENGAGES_OR_HIDES, MonsterMechanics.Trait.Plain.DASHES_DISENGAGES_OR_HIDES);

    private final List<FeatureFactory> factories = new ArrayList<>();
    private final List<MonsterMechanics.Row> played = new ArrayList<>();

    private MonsterFeatures() {}

    /** @param atWill the attacks the monster can always make, by name: a Riposte is made with one of them */
    static MonsterFeatures compile(MonsterMechanics mechanics, Map<String, List<AttackProfile>> atWill, MonsterSaveActions saves) {
        MonsterFeatures out = new MonsterFeatures();
        MonsterMechanics.Regeneration regeneration = mechanics.regeneration();
        for (MonsterMechanics.Row row : mechanics.rows()) {
            if (row.kind().equals(MonsterMechanics.REGENERATION) && regeneration != null) {
                out.add(row, () -> new RegenerationFeature(regeneration.amount(), regeneration.stoppedBy()));
            }
            if (row.trait() != null) {
                factory(row, atWill).ifPresent(factory -> out.add(row, factory));
            }
        }
        saves.atDeath().forEach(burst -> out.factories.add(() -> new MonsterTraits.DeathBurst(burst)));
        saves.auras().forEach(aura -> out.factories.add(() -> aura));
        return out;
    }

    private void add(MonsterMechanics.Row row, FeatureFactory factory) {
        factories.add(factory);
        if (row.trait() == null || !IN_PART.contains(row.trait())) {
            played.add(row);
        }
    }

    List<FeatureFactory> factories() {
        return factories;
    }

    /** Whether all of the row is played. */
    boolean plays(MonsterMechanics.Row row) {
        return played.contains(row);
    }

    /**
     * The feature a row stands for; empty for a Riposte with an attack the monster cannot make in melee at will, and for a
     * move, which is no feature ({@link MonsterMoves}).
     */
    private static Optional<FeatureFactory> factory(MonsterMechanics.Row row, Map<String, List<AttackProfile>> atWill) {
        return switch (row.trait()) {
            case MonsterMechanics.Trait.LegendaryResistance(int uses) -> Optional.of(() -> new MonsterTraits.LegendaryResistance(uses));
            case MonsterMechanics.Trait.Absorption(var type) -> Optional.of(() -> new MonsterTraits.Absorption(type));
            case MonsterMechanics.Trait.Parry(int acBonus, String counter) when counter == null -> parries(new Parry(row.name(), acBonus, null));
            case MonsterMechanics.Trait.Parry(int acBonus, String counter) -> atWill.getOrDefault(counter, List.of()).stream()
                    .filter(attack -> attack.kind() == AttackKind.MELEE)
                    .findFirst()
                    .flatMap(attack -> parries(new Parry(row.name(), acBonus, attack)));
            case MonsterMechanics.Move move -> Optional.empty();
            case MonsterMechanics.Trait.Plain plain -> Optional.of(plain(plain));
        };
    }

    private static Optional<FeatureFactory> parries(Parry how) {
        return Optional.of(() -> new MonsterTraits.Parries(how));
    }

    private static FeatureFactory plain(MonsterMechanics.Trait.Plain trait) {
        return switch (trait) {
            case PACK_TACTICS -> MonsterTraits.PackTactics::new;
            case BLOODIED_FURY -> () -> new MonsterTraits.Bloodied(false, false);
            case BLOODIED_MELEE_FURY -> () -> new MonsterTraits.Bloodied(true, false);
            case BLOODIED_FRENZY -> () -> new MonsterTraits.Bloodied(false, true);
            case BLOOD_FRENZY -> MonsterTraits.BloodFrenzy::new;
            case MAGIC_RESISTANCE -> MonsterTraits.MagicResistance::new;
            case GREATER_MAGIC_RESISTANCE -> MonsterTraits.GreaterMagicResistance::new;
            case BLURRED_FORM -> MonsterTraits.BlurredForm::new;
            case AGILE -> MonsterTraits.Agile::new;
            case UNDEAD_FORTITUDE -> MonsterTraits.UndeadFortitude::new;
            case DISENGAGES_OR_HIDES -> () -> new CunningActionFeature(false);
            case DASHES_DISENGAGES_OR_HIDES, DASHES_OR_DISENGAGES -> () -> new CunningActionFeature(true);
        };
    }
}
