package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.core.DamageType;

/**
 * The hooks a class feature, feat, or item effect uses to influence combat. A feature belongs to exactly one
 * combatant and may hold per-turn state; the encounter calls its hooks at the right moments. Every hook has a
 * no-op default, so implementations override only what they need.
 *
 * <p>Ownership is enforced by construction: a {@link CombatantSpec} carries {@link FeatureFactory}s, and each
 * {@link Combatant} creates its own instances. The upstream TypeScript catalog shared feature instances across
 * heroes, which is a data race under parallel evaluation.
 */
public interface Feature {

    String id();

    /** Start of the owner's turn, if it can act on it: auto-activate, reset what lasts from one of its turns to the next, etc. */
    default void onTurnStart(Combatant self) {}

    /**
     * Start of a turn in the fight, the owner's or anybody else's: what the owner may do once a turn (Sneak Attack) it may do
     * again. So a feature used on the owner's own turn can be used once more with a Reaction on another creature's. What
     * happens between two turns, a boss's legendary action and a strike at it as it moves, belongs to the turn that has just ended.
     */
    default void onAnyTurnStart() {}

    /** Modify the owner's attack against {@code target} with {@code weapon}. */
    default OutgoingAttackMods outgoingAttack(Combatant self, Combatant target, AttackProfile weapon) {
        return OutgoingAttackMods.NONE;
    }

    /** Extra damage components applied when the owner hits. May consume once-per-turn state. */
    default List<ExtraDamage> onHit(OnHitContext ctx) {
        return List.of();
    }

    /**
     * A save-or-condition effect imposed when the owner hits (Stunning Strike). The feature decides whether it
     * triggers (spending resources or once-per-turn state); the encounter rolls the save and applies it.
     */
    default Optional<HitEffect> onHitEffect(OnHitContext ctx) {
        return Optional.empty();
    }

    /**
     * The lowest face a damage die of {@code weapon} counts as when the owner hits with it (Great Weapon Fighting
     * treats a 1 or a 2 as a 3); 1 when the feature sets no floor. Only the weapon's own dice are meant, not the dice
     * other features add to the hit. Must be side-effect-free.
     */
    default int minimumWeaponDamageDie(Combatant self, AttackProfile weapon) {
        return 1;
    }

    /** Extra single-attack actions the feature grants for this turn (Monk Martial Arts). */
    default int bonusAttackActions(Combatant self) {
        return 0;
    }

    /**
     * Whether damage cannot break the owner's concentration on the spell of this id (Relentless Hunter, on Hunter's Mark): it
     * then makes no saving throw for it. What else ends a concentration still does.
     */
    default boolean keepsConcentration(Combatant self, String spellId) {
        return false;
    }

    /**
     * Whether the owner can take Steady Aim (Rogue): a Bonus Action for Advantage on its next attack roll of the turn,
     * if it has not moved. What it costs and does is the engine's ({@link TurnApi#steadyAim}); the feature only says that
     * its owner has it.
     */
    default boolean steadyAim() {
        return false;
    }

    /** The owner reduced {@code victim} to 0 HP this attack or spell (Warlock Dark One's Blessing). */
    default void onKill(Combatant self, Combatant victim) {}

    /** Whether attacks against the owner currently have advantage (for example Reckless Attack). */
    default boolean grantsAttackersAdvantage(Combatant self) {
        return false;
    }

    /**
     * The owner took {@code amount} damage of {@code type}, after its resistances (always more than 0). A troll's
     * Regeneration stops for a turn after Acid or Fire damage.
     */
    default void onDamageTaken(Combatant self, DamageType type, int amount) {}

    /**
     * Hit Points the owner regains at the start of its turn (Regeneration). Asked once at the start of every turn of a
     * creature that is not dead, whether or not it can act on that turn, and before {@link #onTurnStart}.
     */
    default int startOfTurnHealing(Combatant self) {
        return 0;
    }

    /** Whether the owner currently resists this damage type (for example Rage). */
    default boolean resistsDamage(Combatant self, DamageType type) {
        return false;
    }

    /**
     * The saving-throw bonus this feature grants {@code saver}, an ally of the owner standing {@code distanceFt}
     * away (Aura of Protection). Side, whether the owner can act, the non-stacking best-of and the never-below-0 floor are engine
     * rules handled by the caller; the feature answers only its own range and amount. Must be side-effect-free.
     */
    default int allySaveBonus(Combatant self, Combatant saver, int distanceFt) {
        return 0;
    }
}
