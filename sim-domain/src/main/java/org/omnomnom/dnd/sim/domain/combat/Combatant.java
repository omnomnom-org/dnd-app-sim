package org.omnomnom.dnd.sim.domain.combat;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.omnomnom.dnd.sim.domain.combat.spell.BuffSpec;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.CoreRules;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.core.Size;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/**
 * The mutable state of one creature in a fight, plus the SRD rules for taking damage, healing, temporary Hit
 * Points and the 0-HP / death-save pipeline. Attack and save rolls live in {@link AttackResolver}; this class owns
 * what happens to a creature's HP and life state as a result.
 *
 * <p>A combatant is created fresh for each run and is <strong>not thread-safe</strong>. It builds its own
 * {@link Feature} instances from the spec's factories, so no mutable state is shared between fights.
 */
public final class Combatant {

    private final CombatantSpec spec;
    private final String id;
    private final String name;
    private final Side side;
    private final int level;
    private final Size size;
    private final AbilityScores abilities;
    private final int ac;
    private final int maxHp;
    private final int proficiencyBonus;
    private final Set<Ability> saveProf;
    private final Map<Ability, Integer> saveOverride;
    private final List<Feature> features;
    private final ResourcePools pools;

    // Spellcasting (null / empty for non-casters).
    private final Ability spellAbility;
    private final List<Spell> cantrips;
    private final List<Spell> spells;

    private String concentratingOn;
    private String markedTarget;
    /** Whether it has put away the weapon that fills one of its two full hands, to cast. */
    private boolean weaponStowed;
    /** The weapons whose magic it knows of, for having been hit with them. */
    private final Set<KnownWeapon> knownMagic = new HashSet<>();
    private ActiveForm activeForm;
    /** What of its own features, and what of those it has in the form of a Beast, may keep something from an ally. */
    private final Warding ownWarding;
    private Warding formWarding;

    private final Vitals vitals;
    private final StatusEffects effects;
    private Cell position;
    /** Whether an ally in the fight with it keeps the condition from it where it stands now; outside a fight nobody does. */
    private Predicate<Condition> alliesKeepOff = condition -> false;

    public Combatant(CombatantSpec spec) {
        this.spec = spec;
        this.effects = new StatusEffects(spec.conditionImmunities(), this::isKeptFrom);
        this.id = spec.id();
        this.name = spec.name();
        this.side = spec.side();
        this.level = spec.level();
        this.size = spec.size();
        this.abilities = spec.abilities();
        this.ac = spec.ac();
        this.maxHp = spec.maxHp();
        this.vitals = new Vitals(spec.maxHp(), spec.diesAtZero());
        this.proficiencyBonus = CoreRules.proficiencyBonus(spec.level());
        this.saveProf = spec.saveProficiencies();
        this.saveOverride = spec.saveBonuses();
        this.position = spec.position();
        this.features = spec.features().stream().map(FeatureFactory::create).toList();
        this.ownWarding = Warding.of(features);
        SpellcastingSpec sc = spec.spellcasting();
        if (sc != null) {
            this.spellAbility = sc.ability();
            this.cantrips = sc.cantrips();
            this.spells = sc.spells();
        } else {
            this.spellAbility = null;
            this.cantrips = List.of();
            this.spells = List.of();
        }
        this.pools = new ResourcePools(spec.resources(), sc, spec.legendaryActions());
    }

    // ---- identity and static stats -------------------------------------------------------------

    /**
     * The immutable spec this combatant was created from, for the parts of it that never change during a fight and
     * that only whoever plays the creature needs (its attack routines and legendary options).
     */
    public CombatantSpec spec() {
        return spec;
    }

    /**
     * The stat block the creature fights with now: that of the Beast whose form it has, else its own. What it has whatever
     * its form is (Hit Points, level, creature type, spells) is read from the creature itself.
     */
    public CombatantSpec statBlock() {
        return activeForm == null ? spec : activeForm.beast();
    }

    /** The creature type in lower case ({@code "humanoid"}), or null when it is not known. */
    public String creatureType() {
        return spec.creatureType();
    }

    public String id() {
        return id;
    }

    public String name() {
        return name;
    }

    public Side side() {
        return side;
    }

    public int level() {
        return level;
    }

    public Size size() {
        return size;
    }

    public AbilityScores abilities() {
        return activeForm == null ? abilities : activeForm.abilities();
    }

    public int ac() {
        return ac;
    }

    public int maxHp() {
        return maxHp;
    }

    public int speedFt() {
        return statBlock().speedFt();
    }

    public int proficiencyBonus() {
        return proficiencyBonus;
    }

    public Map<DamageType, DamageResponse> damageResponses() {
        return statBlock().damageResponses();
    }

    public List<AttackProfile> attacks() {
        return spec.attacks();
    }

    /** This combatant's own feature instances and, while it has the form of a Beast, the Beast's traits after them. */
    public List<Feature> features() {
        return activeForm == null ? features : activeForm.features();
    }

    /** Whether a d20 of its that shows a 1 is rolled again; never in the form of a Beast. */
    public boolean rerollsOnes() {
        return activeForm == null && features.stream().anyMatch(Feature::rerollsOnes);
    }

    /** Whether it has Advantage on a check to get out of a creature's grip; never in the form of a Beast. */
    boolean advantageOnGrips() {
        return activeForm == null && features.stream().anyMatch(Feature::advantageOnGrips);
    }

    /** Whether anything of it may ever keep the condition from an ally. */
    boolean mayWardAllies(Condition condition) {
        return warding().conditions().contains(condition);
    }

    /** The features by which it may keep something from an ally, in their order. */
    List<Feature.WardsAllies> featuresThatWardAllies() {
        return warding().features();
    }

    private Warding warding() {
        return activeForm == null ? ownWarding : formWarding;
    }

    /** A weapon as one creature tells it from another: who bears it, and what it is. */
    private record KnownWeapon(String bearerId, String name) {}

    /**
     * The features of a creature that may keep something from an ally, and all that they may keep: sorted out once, when the creature
     * is made or takes a form, for it is asked about all the time.
     */
    private record Warding(List<Feature.WardsAllies> features, Set<Condition> conditions) {

        static Warding of(List<Feature> all) {
            List<Feature.WardsAllies> wardingOnes =
                    all.stream().filter(Feature.WardsAllies.class::isInstance).map(Feature.WardsAllies.class::cast).toList();
            Set<Condition> conditions = EnumSet.noneOf(Condition.class);
            wardingOnes.forEach(f -> conditions.addAll(f.mayWardAllies()));
            return new Warding(wardingOnes, conditions);
        }
    }

    public int extraAttacks() {
        return statBlock().extraAttacks();
    }

    public int abilityMod(Ability ability) {
        return abilities().modifier(ability);
    }

    /**
     * In the form of a Beast the creature keeps its proficiencies, on the scores it then has. The seed, Wild Shape: "If a skill
     * or saving throw modifier in the Beast's stat block is higher than yours, use the one in the stat block."
     */
    public int saveBonus(Ability ability) {
        int own = ownSaveBonus(ability) + worn().saves();
        return activeForm == null ? own : Math.max(own, activeForm.saveBonus(ability));
    }

    private int ownSaveBonus(Ability ability) {
        Integer override = saveOverride.get(ability);
        if (override != null) {
            return override;
        }
        return abilityMod(ability) + (saveProf.contains(ability) ? proficiencyBonus : 0);
    }

    // ---- hit points and life state -------------------------------------------------------------

    public int hp() {
        return vitals.hp();
    }

    public int tempHp() {
        return vitals.tempHp();
    }

    public boolean dead() {
        return vitals.dead();
    }

    public boolean stable() {
        return vitals.stable();
    }

    public int deathSuccesses() {
        return vitals.deathSuccesses();
    }

    public int deathFailures() {
        return vitals.deathFailures();
    }

    public int exhaustionLevel() {
        return vitals.exhaustionLevel();
    }

    /**
     * Bloodied: a word of the seed's stat blocks that it does not explain. The 2024 rules as remembered: "A creature is
     * Bloodied while it has half its Hit Points or fewer remaining."
     */
    public boolean isBloodied() {
        return hp() * 2 <= maxHp;
    }

    /** Alive and above 0 HP (not unconscious). */
    public boolean isConscious() {
        return vitals.isConscious();
    }

    /**
     * Conscious, and not turned to stone for good. A creature that is Petrified with nothing to end it in this fight is out of
     * it, as one at 0 Hit Points is: nobody attacks it and it holds up no end of the fight. It keeps its cell and its Hit
     * Points, and an area still hurts it. One that is {@link #isAway} is still standing: its side has not lost while it is to come
     * back.
     */
    public boolean isStillStanding() {
        return isConscious() && !effects.isStoneForGood();
    }

    /** Still standing, and here: somebody to fight with and against. */
    public boolean isInTheFight() {
        return isStillStanding() && !isAway();
    }

    /**
     * Whether an effect has taken the creature somewhere else ("transported to a harmless demiplane"). Until it comes back it is no
     * target and in no area, it is in nobody's way, no aura reaches it, and nobody can help it; what is on it goes on.
     */
    public boolean isAway() {
        return effects.isAway();
    }

    /** Whether nothing of a fight ends its Petrified condition. */
    public boolean isStoneForGood() {
        return effects.isStoneForGood();
    }

    /** Not dead (may be unconscious at 0 HP). */
    public boolean isAlive() {
        return vitals.isAlive();
    }

    /** At 0 HP, not dead: unconscious and dying (or stable). */
    public boolean isDying() {
        return vitals.isDying();
    }

    // Package-private mutators for the engine and tests.
    void setHp(int v) {
        vitals.setHp(v);
    }

    void setDead(boolean v) {
        vitals.setDead(v);
    }

    void setDeathFailures(int v) {
        vitals.setDeathFailures(v);
    }

    /** Grant temporary HP. Temp HP does not stack; the larger pool wins. */
    public void grantTempHp(int amount) {
        vitals.grantTempHp(amount);
    }

    public DamageOutcome takeDamage(int amount) {
        return takeDamage(amount, false);
    }

    /**
     * Apply {@code amount} damage (already mitigated for type). {@code critical} matters only when the creature is
     * at 0 HP, where a crit inflicts two death-save failures.
     */
    public DamageOutcome takeDamage(int amount, boolean critical) {
        DamageOutcome outcome = vitals.takeDamage(amount, critical);
        return dropping(outcome);
    }

    /** Lose Hit Points without taking damage ("the target loses 5 (1d10) Hit Points"): {@link Vitals#lose}. */
    DamageOutcome loseHitPoints(int amount) {
        return dropping(vitals.lose(amount));
    }

    /** Die outright, of no damage: {@link Vitals#kill}. */
    DamageOutcome kill() {
        return vitals.kill();
    }

    private DamageOutcome dropping(DamageOutcome outcome) {
        if (outcome.dropped() && !outcome.died()) {
            removeCondition(Condition.UNCONSCIOUS); // represented by isDying()
        }
        return outcome;
    }

    /**
     * Restore HP. Healing from 0 revives: clears dying/stable and resets death saves. Returns HP restored, which is 0
     * under an effect that keeps the creature from regaining any (the bone devil's sting).
     */
    public int heal(int amount) {
        if (effects.keepsFromHealing()) {
            return 0;
        }
        int before = vitals.hp();
        int healed = vitals.heal(amount);
        if (before == 0 && vitals.hp() > 0) {
            removeCondition(Condition.UNCONSCIOUS);
        }
        return healed;
    }

    /** Stabilize a dying creature (for example a successful Medicine check). */
    public void stabilize() {
        vitals.stabilize();
    }

    /** Whether the creature is dying and dies of a death saving throw that comes up so. See {@link #deathSave}. */
    public boolean diesOf(int d20, int bonus) {
        return vitals.diesOf(d20, bonus);
    }

    /**
     * What a death saving throw comes to (made at the start of a turn spent at 0 HP). 10+ succeeds; a natural 20 revives at
     * 1 HP; a natural 1 is two failures; three successes stabilize; three failures kill. Under an effect that keeps the
     * creature from regaining Hit Points a natural 20 is a success like another.
     *
     * @param d20 the roll
     * @param bonus what is added to it
     */
    public DeathSaveOutcome deathSave(int d20, int bonus) {
        DeathSaveOutcome outcome = vitals.deathSave(d20, bonus, !effects.keepsFromHealing());
        if (outcome.revived()) {
            removeCondition(Condition.UNCONSCIOUS);
        }
        return outcome;
    }

    /** Raise exhaustion by {@code n} levels (0-6); at level 6 the creature dies. */
    public void gainExhaustion(int n) {
        vitals.gainExhaustion(n);
    }

    // ---- position, concentration and per-fight markers -----------------------------------------

    public Cell position() {
        return position;
    }

    public void setPosition(Cell position) {
        this.position = position;
    }

    /** The spell id this creature is concentrating on, or null. It is set exactly while the creature sustains something. */
    public String concentratingOn() {
        return concentratingOn;
    }

    public void setConcentratingOn(String spellId) {
        this.concentratingOn = spellId;
    }

    /** The id of the creature this one has marked (Hunter's Mark), or null. */
    public String markedTarget() {
        return markedTarget;
    }

    public void setMarkedTarget(String targetId) {
        this.markedTarget = targetId;
    }

    // ---- resources -----------------------------------------------------------------------------

    /** How many uses of a resource remain (0 if the pool is undefined). */
    public int resourceCount(String id) {
        return pools.resourceCount(id);
    }

    public boolean spendResource(String id) {
        return pools.spendResource(id);
    }

    /** Spend {@code n} of a resource if available; returns whether it was spent. */
    public boolean spendResource(String id, int n) {
        return pools.spendResource(id, n);
    }

    /** How many uses of a resource are spent (0 if there is no such pool). */
    public int resourceSpent(String id) {
        return pools.resourceSpent(id);
    }

    /** Get back up to {@code n} spent uses of a resource; returns how many there were to get back. */
    public int regainResource(String id, int n) {
        return pools.regainResource(id, n);
    }

    /** A Short Rest after which no other is to come this day, as far as the creature knows. */
    public void shortRest() {
        shortRest(true);
    }

    /**
     * Restore short-rest resources (and Pact Magic slots, for a Warlock), and then what its features give back at a Short Rest.
     *
     * @param lastOfTheDay whether it is the day's last: a feature that works once a day may wait for a better rest until then
     */
    public void shortRest(boolean lastOfTheDay) {
        pools.shortRest();
        features().forEach(f -> f.onShortRest(this, lastOfTheDay));
    }

    /** Restore long-rest (and short-rest) resources and all spell slots; nothing of the fight before outlasts it. */
    public void longRest() {
        pools.longRest();
        leaveTheFight();
    }

    /**
     * The fight this creature was in is over, and an hour or more goes by before the next one. What its concentration
     * sustained ends: it concentrates on nothing, it has marked nobody, and no effect of its own that needs
     * concentration is left on it. And it shakes off what the fight did to it: it gets up, and nobody holds it. A
     * creature that goes from one fight into the next (the adventuring day) would otherwise begin it with a Haste
     * nobody sustains, which no damage could end, and with a grip or a poison that hangs on the turns of somebody else,
     * since every fight gives its monsters the same ids. A buff that another placed on it is theirs to end. The end of a
     * Haste of its own costs it nothing here: the turn that would cost is over long before the next fight.
     */
    public void leaveTheFight() {
        concentratingOn = null;
        markedTarget = null;
        weaponStowed = false;
        effects.endAllOfTheFight(id);
        effects.endConcentrationBuffs(id);
        features().forEach(f -> f.onFightOver(this));
        alliesKeepOff = condition -> false;
    }

    /** A fight begins with this creature in it: what the allies around it keep from it is asked of that from now on ({@link Roster#wards}). */
    void entersTheFight(Predicate<Condition> alliesKeepOff) {
        this.alliesKeepOff = alliesKeepOff;
    }

    // ---- legendary actions ---------------------------------------------------------------------

    public int legendaryMax() {
        return pools.legendaryMax();
    }

    public int legendaryRemaining() {
        return pools.legendaryRemaining();
    }

    /** Refresh legendary actions (at the start of the boss's turn). */
    public void refreshLegendary() {
        pools.refreshLegendary();
    }

    /** Spend one legendary action if available. */
    public boolean spendLegendary() {
        return pools.spendLegendary();
    }

    // ---- spellcasting --------------------------------------------------------------------------

    /** The spellcasting ability, or null for non-casters. */
    public Ability spellAbility() {
        return spellAbility;
    }

    public List<Spell> cantrips() {
        return cantrips;
    }

    public List<Spell> spells() {
        return spells;
    }

    /** Whether it picks the slot of a spell by what is needed, which is not the ordinary way. */
    public boolean picksSlotsByNeed() {
        SpellcastingSpec casting = spec.spellcasting();
        return casting != null && casting.picksSlotsByNeed();
    }

    /** Whether it reckons by its weapon attacks, too, what a mark is worth a slot, which is not the ordinary way. */
    public boolean marksByWeapons() {
        SpellcastingSpec casting = spec.spellcasting();
        return casting != null && casting.marksByWeapons();
    }

    /** Whether it keeps a word that kills for a creature that it can kill, which is not the ordinary way. */
    public boolean keepsTheKillingWord() {
        SpellcastingSpec casting = spec.spellcasting();
        return casting != null && casting.keepsTheKillingWord();
    }

    /** Whether it has not put its weapon away to have a hand free. */
    public boolean hasItsWeaponOut() {
        return !weaponStowed;
    }

    /** Whether both its hands are full and the spell needs one of them ({@code CastingWays.FullHands}). */
    boolean handsAreFullFor(Spell spell) {
        SpellcastingSpec casting = spec.spellcasting();
        return !weaponStowed && casting != null && casting.needsAHandFor(spell);
    }

    /** It puts its weapon away to have a hand free. */
    void stowWeapon() {
        weaponStowed = true;
    }

    /** Whether the attack is with a weapon that it has put away and not drawn again. */
    public boolean hasStowed(AttackProfile attack) {
        SpellcastingSpec casting = spec.spellcasting();
        return weaponStowed && casting != null && attack.isInHand() && casting.fillsAHand(attack.name());
    }

    /** It makes the attack on its own turn: a weapon it had put away is in its hand again. */
    void draw(AttackProfile attack) {
        if (hasStowed(attack)) {
            weaponStowed = false;
        }
    }

    /** Spell save DC: 8 + proficiency + spellcasting modifier (0 for non-casters). */
    public int spellSaveDc() {
        return spellAbility == null ? 0 : 8 + proficiencyBonus + abilityMod(spellAbility);
    }

    /** Spell attack bonus: proficiency + spellcasting modifier (0 for non-casters). */
    public int spellAttackBonus() {
        return spellAbility == null ? 0 : proficiencyBonus + abilityMod(spellAbility) + worn().spellAttack();
    }

    /** What the magic it wears adds to its rolls now: nothing while it has the form of a Beast. */
    WornBonuses worn() {
        return activeForm == null ? spec.wornBonuses() : WornBonuses.NONE;
    }

    boolean knowsMagicOf(Combatant bearer, AttackProfile weapon) {
        return knownMagic.contains(new KnownWeapon(bearer.id(), weapon.name()));
    }

    /** The weapon has hit this creature, which now knows of whatever magic it has. */
    void learnsMagicOf(Combatant bearer, AttackProfile weapon) {
        if (weapon.magicBonus() != 0) {
            knownMagic.add(new KnownWeapon(bearer.id(), weapon.name()));
        }
    }

    /** Remaining slots of a given spell level. */
    public int slotCount(int level) {
        return pools.slotCount(level);
    }

    /** The spell levels (ascending) that currently have at least one slot. */
    public List<Integer> availableSlotLevels() {
        return pools.availableSlotLevels();
    }

    /** The highest spell level that currently has a slot; 0 when there is none. */
    public int highestSlotLevel() {
        return pools.highestSlotLevel();
    }

    /** Spend one slot of the given level; returns whether a slot was available. */
    public boolean spendSlot(int level) {
        return pools.spendSlot(level);
    }

    /** How many slots of a given spell level are expended. */
    public int slotsExpended(int level) {
        return pools.slotsExpended(level);
    }

    /** Get back one expended slot of the given level; returns whether there was one. */
    public boolean regainSlot(int level) {
        return pools.regainSlot(level);
    }

    /** Restore all spell slots (a long rest). */
    public void restoreSlots() {
        pools.restoreSlots();
    }

    // ---- damage response -----------------------------------------------------------------------

    /**
     * The effective response to a damage type, combining static defenses with any feature-granted resistance (for
     * example Rage). Static immunity or vulnerability wins; otherwise a feature resistance upgrades a normal
     * response to resistant. A Petrified creature is resistant to all it is not immune to, beside a vulnerability it has. The
     * seed: "Resist Damage. You have Resistance to all damage."
     */
    public DamageResponse damageResponseFor(DamageType type) {
        DamageResponse base = damageResponses().getOrDefault(type, DamageResponse.NORMAL);
        if (base != DamageResponse.IMMUNE && effects.has(Condition.PETRIFIED)) {
            return base == DamageResponse.VULNERABLE ? DamageResponse.RESISTANT_AND_VULNERABLE : DamageResponse.RESISTANT;
        }
        if (base != DamageResponse.NORMAL) {
            return base;
        }
        for (Feature f : features()) {
            if (f.resistsDamage(this, type)) {
                return DamageResponse.RESISTANT;
            }
        }
        return DamageResponse.NORMAL;
    }

    /** Whether the creature takes nothing of damage of that type and regains it as Hit Points (Fire Absorption). */
    public boolean absorbs(DamageType type) {
        for (Feature f : features()) {
            if (f.absorbs(type)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Whether damage of that type cannot hurt the creature: it is immune to it, or absorbs it. A feature can make a creature
     * resistant and not immune, so none is asked ({@link #damageResponseFor}): a policy asks this for every attack it weighs.
     */
    public boolean isUnhurtBy(DamageType type) {
        return damageResponses().get(type) == DamageResponse.IMMUNE || absorbs(type);
    }

    /**
     * Whether no spell can do more to the creature than what a successful save leaves: it succeeds on every save that magic
     * forces, and the attack rolls of spells miss it (Greater Magic Resistance).
     */
    public boolean isProofAgainstMagic() {
        for (Feature f : features()) {
            if (f.isProofAgainstMagic()) {
                return true;
            }
        }
        return false;
    }

    /** Whether what others take half of on a successful save of this ability does nothing to the creature then (Evasion). */
    public boolean evades(Ability save) {
        for (Feature f : features()) {
            if (f.evades(this, save)) {
                return true;
            }
        }
        return false;
    }

    /** Tell the creature's features that it took {@code dealt} damage of {@code type} (after resistances). */
    public void noteDamage(DamageType type, int dealt) {
        if (dealt > 0) {
            features().forEach(f -> f.onDamageTaken(this, type, dealt));
        }
    }

    // ---- conditions ----------------------------------------------------------------------------

    public boolean hasCondition(Condition c) {
        if (c == Condition.UNCONSCIOUS) {
            return isDying() || effects.has(Condition.UNCONSCIOUS);
        }
        if (c == Condition.EXHAUSTION) {
            return exhaustionLevel() > 0;
        }
        return effects.has(c);
    }

    /**
     * Whether this creature cannot have the condition now: never, by its stat block, or for as long as a feature of its own (Mindless
     * Rage) or the aura of an ally that it stands in (Aura of Courage) keeps it off.
     */
    public boolean isImmuneTo(Condition c) {
        return effects.isImmuneTo(c);
    }

    /** The same on its next turn, before the condition costs it anything of that: a feature that it will start then may see to it. */
    public boolean isImmuneOnItsTurnTo(Condition c) {
        return isImmuneTo(c) || features().stream().anyMatch(f -> f.wardsOnItsTurn(this).contains(c));
    }

    private boolean isKeptFrom(Condition c) {
        for (Feature f : features()) {
            if (f.wards(this).contains(c)) {
                return true;
            }
        }
        return alliesKeepOff.test(c);
    }

    /** The conditions that features of its own keep off now. */
    Set<Condition> wardsOfItsOwn() {
        Set<Condition> all = EnumSet.noneOf(Condition.class);
        features().forEach(f -> all.addAll(f.wards(this)));
        return all;
    }

    /**
     * Give the creature a condition of its own, which lasts until {@link #removeCondition} takes it away; one the
     * creature is immune to is ignored. For setting up a creature: what happens in a fight goes through
     * {@link Effects}, which logs it.
     */
    public void addCondition(Condition c) {
        applyEffect(EffectSpec.own(id, c));
    }

    /** Take away a condition that {@link #addCondition} gave; what other effects grant stays. */
    public void removeCondition(Condition c) {
        for (StatusEffects.ActiveEffect effect : effects.active()) {
            if (effect.spec().equals(EffectSpec.own(id, c))) {
                effects.end(effect);
            }
        }
    }

    /** Put an effect on the creature before a fight; see {@link #addCondition}. */
    public void applyEffect(EffectSpec effect) {
        effects.apply(effect, StatusEffects.BEFORE_THE_FIRST_TURN);
    }

    /** The effects and buffs on this creature, for the engine. */
    StatusEffects effects() {
        return effects;
    }

    /** The conditions currently affecting this creature, including the implicit unconscious and exhaustion. */
    public List<Condition> conditionList() {
        List<Condition> list = new ArrayList<>(effects.baseConditions());
        if (isDying() && !effects.has(Condition.UNCONSCIOUS)) {
            list.add(Condition.UNCONSCIOUS);
        }
        if (exhaustionLevel() > 0 && !effects.has(Condition.EXHAUSTION)) {
            list.add(Condition.EXHAUSTION);
        }
        return list;
    }

    /** Whether the creature can regain Hit Points now: no effect on it keeps it from that. */
    public boolean canRegainHitPoints() {
        return !effects.keepsFromHealing();
    }

    /** Whether an effect leaves the creature one of its action and its Bonus Action on a turn, not both. */
    public boolean hasOnlyOneOfActionAndBonusAction() {
        return effects.leavesActionOrBonus();
    }

    /** Whether it is Invisible only for as long as it attacks nobody, hurts nobody and casts no spell. */
    public boolean isHiddenUntilItActs() {
        return effects.lastsUntilADeed(Condition.INVISIBLE);
    }

    /** Whether something holds this creature that it could try to escape from. */
    public boolean isHeld() {
        return !effects.holds().isEmpty();
    }

    /** Whether {@code holder} is what holds this creature, with whatever attack or action. */
    public boolean isHeldBy(Combatant holder) {
        return effects.heldBy(holder.id);
    }

    /** Whether {@code holder} holds this creature with that attack or action of its own. */
    public boolean isHeldBy(Combatant holder, String with) {
        return effects.holds().stream().anyMatch(hold -> hold.source().equals(holder.id) && hold.name().equals(with));
    }

    /**
     * Whether {@code attacker} holds this creature in a way that keeps it from aiming that attack at it ("can't be
     * targeted by the tyrannosaurus's Tail").
     */
    public boolean isSparedFrom(Combatant attacker, AttackProfile attack) {
        return effects.sparesFrom(attacker.id, attack.name());
    }

    /** The ids of the other creatures whose effects stop this one acting (may repeat). */
    public List<String> controlSources() {
        return effects.controlSources().stream().filter(source -> !source.equals(id)).toList();
    }

    /** What an effect of {@code source}, which takes this creature's turn, is called: the spell or ability behind it. */
    public Optional<String> turnTakenBy(String source) {
        return effects.takerOfTheTurn(source);
    }

    /**
     * Whether the creature is kept from acting by an effect that any damage would end (Hypnotic Pattern): to
     * hurt it is to free it.
     */
    public boolean heldUntilDamaged() {
        return effects.heldUntilDamaged();
    }

    /** Whether the creature is under an effect that somebody beside it can end by waking it. */
    public boolean canBeWoken() {
        return effects.canBeWoken();
    }

    /**
     * Whether {@code other} has charmed this creature. The seed, Charmed: "You can't attack the charmer or target the charmer
     * with damaging abilities or magical effects."
     */
    public boolean isCharmedBy(Combatant other) {
        return effects.charmedBy(other.id);
    }

    // ---- buffs ---------------------------------------------------------------------------------

    /** Apply (or refresh) a beneficial buff for a duration. Re-applying the same buff refreshes it (2024 rule). */
    public void applyBuff(BuffSpec spec) {
        effects.applyBuff(spec);
    }

    public boolean hasBuff(String id) {
        return effects.hasBuff(id);
    }

    /** Dice (with their source) to add to each attack roll, from active buffs. */
    public List<BuffBonus> buffAttackBonuses() {
        return effects.buffAttackBonuses();
    }

    /** Dice (with their source) to add to each saving throw, from active buffs. */
    public List<BuffBonus> buffSaveBonuses() {
        return effects.buffSaveBonuses();
    }

    /**
     * Armor Class now: that of its own stat block or of the Beast's whose form it has, what is on it (Haste's +2, Shield's +5), and what
     * the effects on it take off.
     */
    public int effectiveAc() {
        return statBlock().ac() + effects.acBonus() - effects.acPenalty();
    }

    /** Whether a buff grants an extra action usable for a single weapon attack. */
    public boolean hasExtraAttackAction() {
        return effects.hasExtraAttackAction();
    }

    /** The caster ids of buffs currently active on this creature (for attribution). */
    public List<String> buffSources() {
        return effects.buffSources();
    }

    /** The caster id that granted a specific active buff, or null if not present. */
    public String buffSourceFor(String id) {
        return effects.buffSourceFor(id);
    }

    /** End-of-turn decrement of buff durations; returns the buffs that ended. */
    public List<BuffSpec> tickBuffs() {
        return effects.tickBuffs();
    }

    /** End all buffs sustained by {@code casterId}'s concentration; returns them. */
    public List<BuffSpec> endConcentrationBuffs(String casterId) {
        return effects.endConcentrationBuffs(casterId);
    }

    // ---- Wild Shape ----------------------------------------------------------------------------

    /** The form of a Beast that the creature has taken; null while it has its own. */
    public ActiveForm activeForm() {
        return activeForm;
    }

    /**
     * Take the form of a Beast, in the place of any the creature has. The seed: "You stay in that form ... until you use Wild
     * Shape again, have the Incapacitated condition, or die": it does not end with the Temporary Hit Points it came with.
     */
    public void enterForm(CombatantSpec beast) {
        activeForm = ActiveForm.of(beast, abilities, features);
        formWarding = Warding.of(activeForm.features());
        effects.immuneTo(beast.conditionImmunities());
    }

    /** The creature has its own form again, if it had another. It keeps the Temporary Hit Points it has left. */
    public void clearForm() {
        activeForm = null;
        formWarding = null;
        effects.immuneTo(spec.conditionImmunities());
    }

    /**
     * Whether the creature can cast now: the form it has lets it (the seed, Wild Shape: "No Spellcasting. You can't cast spells"),
     * and no effect bars it ({@link #isBarredFromSpells}).
     */
    public boolean canCastSpells() {
        return activeForm == null && !isBarredFromSpells();
    }

    /** Whether an effect keeps the creature from casting spells (Befuddlement). */
    public boolean isBarredFromSpells() {
        return effects.barsSpells();
    }

    /** Whether the creature can make this attack now: one that is a spell it cannot while it is barred from spells. */
    public boolean mayMake(AttackProfile attack) {
        return !attack.isASpell() || !isBarredFromSpells();
    }

    /** The attacks to use right now: its own, or those of the Beast whose form it has, without the spells it is barred from. */
    public List<AttackProfile> activeAttacks() {
        List<AttackProfile> attacks = statBlock().attacks();
        return isBarredFromSpells() ? attacks.stream().filter(this::mayMake).toList() : attacks;
    }

}
