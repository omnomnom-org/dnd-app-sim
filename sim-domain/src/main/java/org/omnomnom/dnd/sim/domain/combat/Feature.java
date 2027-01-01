package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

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

    /**
     * Start of the owner's turn, whether or not it can act on it, also one at 0 Hit Points: reset what lasts from one of its turns to the
     * next. What goes on at the start of its turn (a poison, an aura) has come to it by then.
     */
    default void onTurnStart(Combatant self) {}

    /**
     * A fight is about to begin and initiative is rolled: what the owner does ahead of the first turn of it, with a use that it
     * pays for itself (False Life). Asked of a creature that is conscious.
     *
     * @param rng the fight's chance, of which the feature takes a stream under a name of its own
     * @return what the log says of it; empty if the owner did nothing
     */
    default Optional<CombatEvent> beforeTheFight(Combatant self, LabeledRandom rng) {
        return Optional.empty();
    }

    /**
     * Start of a turn in the fight, the owner's or anybody else's: what the owner may do once a turn (Sneak Attack) it may do
     * again. So a feature used on the owner's own turn can be used once more with a Reaction on another creature's. What
     * happens between two turns, a boss's legendary action and a strike at it as it moves, belongs to the turn that has just ended.
     */
    default void onAnyTurnStart() {}

    /**
     * Start something of the owner's that lasts and that it takes a Bonus Action to start (Rage), if it is not going on and
     * can be started. Returns whether it did, and so whether the Bonus Action is spent.
     */
    default boolean startAsBonusAction(Combatant self) {
        return false;
    }

    /** The stat block of the Beast whose form the owner could take now, for a Bonus Action (Wild Shape); empty for none. */
    default Optional<CombatantSpec> formToTake(Combatant self) {
        return Optional.empty();
    }

    /**
     * Take that form ({@link #formToTake}), pay for it and give what comes with it. Returns whether the owner did, and so
     * whether the Bonus Action is spent.
     */
    default boolean takeForm(Combatant self) {
        return false;
    }

    /**
     * The owner cannot act any more: it has become Incapacitated, dropped to 0 Hit Points or died. What that ends is over
     * (Rage, Wild Shape). It may be told so more than once.
     */
    default void onIncapacitated(Combatant self) {}

    /** The fight is over and an hour or more goes by before the owner's next one: what does not last that long is over (Rage, Reckless Attack). */
    default void onFightOver(Combatant self) {}

    /**
     * The owner finishes a Short Rest: it may take back what the feature gives back then beyond its own pool (Arcane Recovery).
     *
     * @param lastOfTheDay whether no other Short Rest follows before the day ends, so that what is held now is held for nothing
     */
    default void onShortRest(Combatant self, boolean lastOfTheDay) {}

    /** Modify the owner's attack against {@code target} with {@code weapon}. */
    default OutgoingAttackMods outgoingAttack(Combatant self, Combatant target, AttackProfile weapon) {
        return OutgoingAttackMods.NONE;
    }

    /** As above, for a feature that asks for more of the moment than the two creatures and the weapon (Pack Tactics). */
    default OutgoingAttackMods outgoingAttack(Combatant self, Combatant target, AttackProfile weapon, AttackSituation situation) {
        return outgoingAttack(self, target, weapon);
    }

    /**
     * The spell that {@link #onHit} casts with a hit, by the name a person reads, if it is one: what it then adds to the hit
     * is that spell's and not the weapon's.
     */
    default Optional<String> spellOnHit() {
        return Optional.empty();
    }

    /** Extra damage components applied when the owner hits. May consume once-per-turn state. */
    default List<ExtraDamage> onHit(OnHitContext ctx) {
        return List.of();
    }

    /**
     * What {@link #onHit} is going to add to the owner's hits with {@code weapon} on {@code target} on a whole turn of its own, as
     * things stand: what it has a use, a slot or a Bonus Action for, and no more. By this others judge how dangerous the owner is, and
     * the owner what its attacks are worth. Whether it has been used this turn already is not asked, since what is judged is a turn
     * from its beginning. Must be side-effect-free.
     */
    default List<AddedDamage> addsOnItsTurn(Combatant self, AttackProfile weapon, Combatant target) {
        return List.of();
    }

    /**
     * A ray of a spell of the owner's that attacks has hit: what its features add to that ray, doubled on a Critical Hit as the
     * ray's own dice are. A feature pays here what {@link #onHit} would make it pay; {@link #onHit} is not asked of a spell.
     */
    default List<ExtraDamage> onSpellHit(Combatant self, Combatant target) {
        return List.of();
    }

    /**
     * What a hit with a weapon that did damage brings besides, to a target that is still conscious: asked after
     * {@link #onHitEffect}, once the damage is done.
     */
    default Optional<HitEffect> onHitThatHurt(OnHitContext ctx) {
        return Optional.empty();
    }

    /** What a ray of the owner's that hit and did damage brings besides, to a target that is still conscious. */
    default Optional<HitEffect> onSpellHitThatHurt(Combatant self, Combatant target) {
        return Optional.empty();
    }

    /**
     * A save-or-condition effect imposed when the owner hits (Stunning Strike). The feature decides whether it
     * triggers (spending resources or once-per-turn state); the encounter rolls the save and applies it.
     */
    default Optional<HitEffect> onHitEffect(OnHitContext ctx) {
        return Optional.empty();
    }

    /**
     * Whether the owner rolls again a weapon attack of its own that has just missed (Heroic Inspiration): asked for the last
     * attack of a turn of its own, from the second round, so that a failed saving throw has had the use first. What is rolled
     * again was rolled without Disadvantage, and one die of it is rolled again.
     *
     * @return what the log calls what allows it, with the use spent; empty for no such thing
     */
    default Optional<String> rerollsAMiss(Combatant self) {
        return Optional.empty();
    }

    /**
     * What an attack roll of the owner that missed leaves on its target (Studied Attacks). A hit that the target turned into a miss is
     * one. Asked of the weapons, not of a hero's spells. Must be side-effect-free.
     */
    default Optional<EffectSpec> onMiss(Combatant self) {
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

    /** Strikes the feature gives for this turn beside the action (Monk Martial Arts), each made hand to hand, not shot or thrown. */
    default int bonusAttackActions(Combatant self) {
        return 0;
    }

    /** How many such strikes the feature would give the owner on a turn that began now, for whoever weighs what that turn is worth. */
    default int strikesOnItsTurn(Combatant self) {
        return 0;
    }

    /**
     * The owner has made one of the strikes that {@link #bonusAttackActions} gave it. What they cost (the Focus Point of a
     * Flurry of Blows) is paid now, with the first of them: a turn on which there was nobody to strike costs nothing.
     *
     * @return how many of the strikes still to come it does not have after all: those of a Flurry whose point is gone by now
     */
    default int onBonusStrike(Combatant self) {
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

    /** Whether the owner can take the Disengage action as a Bonus Action (Cunning Action, a goblin's Nimble Escape). */
    default boolean disengagesForABonusAction() {
        return false;
    }

    /** Whether the owner can take the Dash action as a Bonus Action (Cunning Action, a monk's Step of the Wind). */
    default boolean dashesForABonusAction() {
        return false;
    }

    /** The same of an owner whose uses of it run out (Adrenaline Rush). */
    default boolean dashesForABonusAction(Combatant self) {
        return dashesForABonusAction();
    }

    /** Whether such a Dash gives the owner something beside the movement, so that it is worth taking by one that goes nowhere. */
    default boolean gainsByADash(Combatant self) {
        return false;
    }

    /**
     * The owner has taken the Dash action as a Bonus Action. What comes with it is given and paid for here.
     *
     * @return the name to log what it used under; empty when nothing was used
     */
    default Optional<String> onDashForABonusAction(Combatant self) {
        return Optional.empty();
    }

    /** Whether the owner casts no spell as it now is (a Rage). */
    default boolean forbidsCasting() {
        return false;
    }

    /** Whether the owner rolls a d20 again that shows a 1, and uses the new roll (Luck). */
    default boolean rerollsOnes() {
        return false;
    }

    /** Whether the owner has Advantage on a check to get out of a creature's grip (Powerful Build). */
    default boolean advantageOnGrips() {
        return false;
    }

    /**
     * How many others of its own side the owner takes out of the area of a spell that it casts (Sculpt Spells); 0 for none. Asked
     * whenever an area of the owner's that catches a friend is weighed or cast, so it must not change anything.
     */
    default int spares(Combatant owner, Spell spell) {
        return 0;
    }

    /** The owner reduced {@code victim}, an opponent, to 0 HP with this attack or spell (Warlock Dark One's Blessing). */
    default void onKill(Combatant self, Combatant victim) {}

    /** Whether attack rolls against the owner are made with Disadvantage now (Blurred Form). */
    default boolean imposesAttackersDisadvantage(Combatant self) {
        return false;
    }

    /** Whether the owner can walk out of an enemy's reach without provoking an opportunity attack (Agile). */
    default boolean walksUnprovoking() {
        return false;
    }

    /** What the feature brings to a saving throw of the owner's (Magic Resistance). */
    default Circumstances incomingSave(Combatant self, SavingThrow save) {
        return Circumstances.NONE;
    }

    /**
     * Whether the owner takes no damage from a save of this ability for half of it, and half when it fails (Evasion).
     */
    default boolean evades(Combatant self, Ability save) {
        return false;
    }

    /**
     * Whether spells cannot touch the owner (Greater Magic Resistance): it succeeds without a roll on every save that magic
     * forces, and the attack rolls of spells miss it without one.
     */
    default boolean isProofAgainstMagic() {
        return false;
    }

    /**
     * The owner has failed a save with a condition at stake. If the feature lets it succeed instead (Legendary Resistance)
     * and has a use left, the use is spent and the answer is what it is called; else empty.
     */
    default Optional<String> turnFailedSave() {
        return Optional.empty();
    }

    /** Whether {@link #turnFailedSave} has a use left to give. Must be side-effect-free. */
    default boolean canTurnAFailedSave() {
        return false;
    }

    /**
     * The owner has rolled a save and failed it, and more is at stake than it bears ({@link SavingThrow#isWorthAReroll}). If the
     * feature lets it roll again (Indomitable, Disciplined Survivor) and has a use left, the use is spent and the answer is how;
     * else empty.
     */
    default Optional<SaveReroll> rerollFailedSave(Combatant self) {
        return Optional.empty();
    }

    /**
     * Whether what {@link #rerollFailedSave} gives rolls one die again, so that of a roll with Advantage or Disadvantage the other
     * die stays as it fell (Heroic Inspiration; the SRD's "Interactions with Rerolls"). The others are read as a new roll of the save.
     */
    default boolean rerollsOneDie() {
        return false;
    }

    /** Whether the owner rolls Initiative with Advantage. */
    default boolean advantageOnInitiative() {
        return false;
    }

    /** What the owner adds to its Initiative roll besides the Dexterity modifier. */
    default int initiativeBonus(Combatant self) {
        return 0;
    }

    /** Whether the owner may exchange its Initiative with an ally's once everybody has rolled. */
    default boolean swapsInitiative() {
        return false;
    }

    /**
     * Whether the weapon's own dice of this hit are rolled twice, the better roll counting (Savage Attacker). Asked once a hit,
     * and only until a feature says yes; saying yes uses it up.
     */
    default boolean rollsWeaponDiceTwice(OnHitContext hit) {
        return false;
    }

    /** What the owner adds to its death saves, for a feature that makes it proficient in all saving throws. Of one ability's it is none. */
    default int deathSaveBonus(Combatant self) {
        return 0;
    }

    /** How many uses of {@link #rerollFailedSave} the owner has left. */
    default int rerollsLeft(Combatant self) {
        return 0;
    }

    /**
     * {@code saver}, of the owner's side and maybe the owner itself, has failed this save at that distance, and what the failure brings
     * takes more from it than half a walk: how the owner has it rolled again, as a Reaction (Countercharm); empty when it cannot.
     * Asked only when the owner has a Reaction to take, which the use then costs. Must be side-effect-free.
     */
    default Optional<SaveReroll> rerollsForAnAlly(Combatant self, SavingThrow save, int distanceFt) {
        return Optional.empty();
    }

    /**
     * The conditions that the feature keeps from its owner now (Mindless Rage: Charmed and Frightened, while it rages). They do not come
     * upon it, and those that it has when it starts what keeps them off ({@link #startAsBonusAction}) end on it. Must be side-effect-free.
     */
    default Set<Condition> wards(Combatant self) {
        return Set.of();
    }

    /**
     * The same on the owner's next turn, as things stand, before they cost it anything of that turn: a barbarian that will rage then is
     * rid of its fright. By this others judge what it is worth to frighten the owner. Must be side-effect-free.
     */
    default Set<Condition> wardsOnItsTurn(Combatant self) {
        return wards(self);
    }

    /** The conditions of which the owner may take one off itself at the end of each of its turns (Self-Restoration), in no order. */
    default Set<Condition> removesOneAfterItsTurn() {
        return Set.of();
    }

    /**
     * The owner is about to drop to 0 Hit Points: how it stays up instead (Undead Fortitude, Relentless Rage), or empty when
     * it has nothing against this. A save it asks for is made then, so what the use of it costs is spent with the answer. If
     * that save fails, the features after this one are asked.
     *
     * @param dealt the damage it takes, after its defenses
     * @param types what kinds of damage are in that; none when it loses Hit Points without taking damage
     * @param critical it comes of a Critical Hit
     */
    default Optional<LastStand> saveAgainstDropping(Combatant self, int dealt, Set<DamageType> types, boolean critical) {
        return Optional.empty();
    }

    /** Whether damage of this type does the owner no harm but gives it as many Hit Points back (Fire Absorption). */
    default boolean absorbs(DamageType type) {
        return false;
    }

    /** What happens around the owner at the moment it dies (Death Burst): a save action that costs nothing. */
    default Optional<SaveAction> onDeath() {
        return Optional.empty();
    }

    /**
     * What whoever starts its turn near the owner has to save against now (Stench, Fear Aura): a save action that costs
     * nothing. Asked only while the owner is above 0 Hit Points; empty when the aura is not there.
     */
    default Optional<SaveAction> aura(Combatant self) {
        return Optional.empty();
    }

    /** How the owner can turn a hit against it into a miss, as a Reaction (Parry, Riposte). */
    default Optional<Parry> parry() {
        return Optional.empty();
    }

    /**
     * How the owner takes less of the damage of an attack roll that has hit it, as a Reaction (Uncanny Dodge, Deflect Attacks).
     * Asked only when it has a Reaction to take, and the first answer of its features is what it does. Must be side-effect-free.
     *
     * @param types what kinds of damage are in what comes at it
     */
    default Optional<Blunting> bluntsHit(Combatant self, Combatant attacker, Set<DamageType> types) {
        return Optional.empty();
    }

    /**
     * How the owner takes less of any damage that comes at it, as a Reaction (Stone's Endurance): of a hit that
     * {@link #bluntsHit} took nothing off, and of a spell, a breath or an aura. Asked only when it has a Reaction to take.
     * An answer is used, so what it costs of a pool it pays here.
     *
     * @param source who deals the damage
     * @param types what kinds of damage are in what comes at it
     * @param coming what its defenses would leave of the whole
     */
    default Optional<Blunting> bluntsDamage(Combatant self, Combatant source, Set<DamageType> types, int coming) {
        return Optional.empty();
    }

    /**
     * What the owner deals back, as a Reaction, to an opponent that has just hurt it. Asked once whatever dealt the damage
     * is over, and only when the owner has a Reaction to take and the other is there and alive. An answer is used, so what
     * it costs of a pool it pays here.
     */
    default Optional<StrikeBack> strikesBack(Combatant self, Combatant source, int distanceFt) {
        return Optional.empty();
    }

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
     * creature that is not dead and has Hit Points, whether or not it can act on that turn, and after {@link #onTurnStart}.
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

    /**
     * A feature that keeps conditions from its owner's allies (Aura of Courage). Only these are asked ({@link Roster#wards}), which
     * is asked for every condition that anything might give anybody.
     */
    interface WardsAllies extends Feature {

        /**
         * The conditions that the owner keeps from its allies at this distance, itself included at 0: they do not come upon them there,
         * and those that they have already have no effect on them while they are there. Side and whether the owner can act are engine
         * rules handled by the caller, as with {@link Feature#allySaveBonus}. Must be side-effect-free.
         */
        Set<Condition> wardsAllies(Combatant self, int distanceFt);

        /**
         * All that it may ever keep from anybody, at any distance and whatever its owner's state: {@link #wardsAllies} answers with
         * these or fewer. Who may ward a condition at all is sorted out by this, so that a condition nobody wards costs no search.
         */
        Set<Condition> mayWardAllies();
    }
}
