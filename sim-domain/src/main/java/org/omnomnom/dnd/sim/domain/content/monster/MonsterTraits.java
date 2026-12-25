package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackSituation;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.Conditions;
import org.omnomnom.dnd.sim.domain.combat.DamageAura;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.OutgoingAttackMods;
import org.omnomnom.dnd.sim.domain.combat.Parry;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SavingThrow;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;

/**
 * The traits and reactions of monsters that the engine plays, each as its stat block puts it. A trait with a state of its own is made afresh
 * for every creature, like any feature.
 */
public final class MonsterTraits {

    private MonsterTraits() {}

    private static OutgoingAttackMods advantageIf(boolean condition) {
        return condition ? new OutgoingAttackMods(true, false, 0) : OutgoingAttackMods.NONE;
    }

    /** "The wolf has Advantage on attack rolls against a creature if at least one of the wolf's allies is within 5 feet of the
     * creature and the ally doesn't have the Incapacitated condition." */
    public record PackTactics() implements Feature {

        @Override
        public String id() {
            return "pack-tactics";
        }

        @Override
        public OutgoingAttackMods outgoingAttack(Combatant self, Combatant target, AttackProfile weapon, AttackSituation situation) {
            return advantageIf(situation.allyAdjacentToTarget());
        }
    }

    /**
     * Bloodied Fury ("While Bloodied, the boar has Advantage on attack rolls.") and Bloodied Frenzy ("While Bloodied, the
     * berserker has Advantage on attack rolls and saving throws.").
     *
     * @param meleeOnly the giant boar's: "Advantage on melee attack rolls"
     * @param saves on saving throws too
     */
    public record Bloodied(boolean meleeOnly, boolean saves) implements Feature {

        @Override
        public String id() {
            return "bloodied";
        }

        @Override
        public OutgoingAttackMods outgoingAttack(Combatant self, Combatant target, AttackProfile weapon) {
            return advantageIf(self.isBloodied() && (!meleeOnly || weapon.kind() == AttackKind.MELEE));
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            return Circumstances.advantageIf(saves && self.isBloodied());
        }
    }

    /** "The sahuagin has Advantage on attack rolls against any creature that doesn't have all its Hit Points." */
    public record BloodFrenzy() implements Feature {

        @Override
        public String id() {
            return "blood-frenzy";
        }

        @Override
        public OutgoingAttackMods outgoingAttack(Combatant self, Combatant target, AttackProfile weapon) {
            return advantageIf(target.hp() < target.maxHp());
        }
    }

    /** "The golem has Advantage on saving throws against spells and other magical effects." */
    public record MagicResistance() implements Feature {

        @Override
        public String id() {
            return "magic-resistance";
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            return Circumstances.advantageIf(save.magical());
        }
    }

    /** "The rakshasa automatically succeeds on saving throws against spells and other magical effects, and the attack rolls of
     * spells automatically miss it." */
    public record GreaterMagicResistance() implements Feature {

        @Override
        public String id() {
            return "greater-magic-resistance";
        }

        @Override
        public boolean isProofAgainstMagic() {
            return true;
        }
    }

    /**
     * "If the dragon fails a saving throw, it can choose to succeed instead." So many times a day, and a fight is a day.
     */
    public static final class LegendaryResistance implements Feature {

        public static final String NAME = "Legendary Resistance";

        private int left;

        public LegendaryResistance(int uses) {
            this.left = uses;
        }

        @Override
        public String id() {
            return "legendary-resistance";
        }

        @Override
        public Optional<String> turnFailedSave() {
            if (left == 0) {
                return Optional.empty();
            }
            left--;
            return Optional.of(NAME);
        }
    }

    /** "Attack rolls against the mephit are made with Disadvantage unless the mephit has the Incapacitated condition." */
    public record BlurredForm() implements Feature {

        @Override
        public String id() {
            return "blurred-form";
        }

        @Override
        public boolean imposesAttackersDisadvantage(Combatant self) {
            return !Conditions.isIncapacitated(self);
        }
    }

    /**
     * "If damage reduces the zombie to 0 Hit Points, it makes a Constitution saving throw (DC 5 plus the damage taken) unless
     * the damage is Radiant or from a Critical Hit. On a successful save, the zombie drops to 1 Hit Point instead." Damage
     * of several types is Radiant when any part of it is.
     */
    public record UndeadFortitude() implements Feature {

        @Override
        public String id() {
            return "undead-fortitude";
        }

        @Override
        public OptionalInt saveAgainstDropping(Combatant self, int dealt, Set<DamageType> types, boolean critical) {
            return critical || types.contains(DamageType.RADIANT) ? OptionalInt.empty() : OptionalInt.of(5 + dealt);
        }
    }

    /** "Whenever the golem is subjected to Fire damage, it regains a number of Hit Points equal to the Fire damage dealt." */
    public record Absorption(DamageType type) implements Feature {

        @Override
        public String id() {
            return "absorption";
        }

        @Override
        public boolean absorbs(DamageType dealt) {
            return dealt == type;
        }
    }

    /**
     * Stench ("any creature that starts its turn in a 5-foot Emanation originating from the ghast"), Fear Aura, Vile Appearance.
     *
     * @param unlessIncapacitated the aura is gone while the monster is Incapacitated
     */
    public record Emanates(SaveAction against, boolean unlessIncapacitated) implements Feature {

        @Override
        public String id() {
            return "aura";
        }

        @Override
        public Optional<SaveAction> aura(Combatant self) {
            return unlessIncapacitated && Conditions.isIncapacitated(self) ? Optional.empty() : Optional.of(against);
        }
    }

    /**
     * Fire Aura and Heat Aura ("At the end of each of the balor's turns, each creature in a 5-foot Emanation originating from the
     * balor takes 13 (3d8) Fire damage.").
     *
     * @param unlessIncapacitated the azer's: "unless the azer has the Incapacitated condition"
     */
    public record Burns(DamageAura aura, boolean unlessIncapacitated) implements Feature {

        @Override
        public String id() {
            return "damage-aura";
        }

        @Override
        public Optional<DamageAura> damageAura(Combatant self) {
            return unlessIncapacitated && Conditions.isIncapacitated(self) ? Optional.empty() : Optional.of(aura);
        }
    }

    /** "The mephit explodes when it dies." */
    public record DeathBurst(SaveAction burst) implements Feature {

        @Override
        public String id() {
            return "death-burst";
        }

        @Override
        public Optional<SaveAction> onDeath() {
            return Optional.of(burst);
        }
    }

    /** The reactions Parry and Riposte. */
    public record Parries(Parry how) implements Feature {

        @Override
        public String id() {
            return "parry";
        }

        @Override
        public Optional<Parry> parry() {
            return Optional.of(how);
        }
    }

    /** "The rat doesn't provoke an Opportunity Attack when it moves out of an enemy's reach." */
    public record Agile() implements Feature {

        @Override
        public String id() {
            return "agile";
        }

        @Override
        public boolean walksUnprovoking() {
            return true;
        }
    }
}
