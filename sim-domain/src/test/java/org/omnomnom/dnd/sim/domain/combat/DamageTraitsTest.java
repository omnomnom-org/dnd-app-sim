package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.route;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** What a monster's traits make of damage: Undead Fortitude, the absorption of the golems, and what bursts at a death. */
class DamageTraitsTest {

    private static final Grid OPEN = Grid.open(24, 12);
    private static final int SPEED = 30;
    private static final int ALWAYS = 1000;
    private static final int NEVER = -1000;
    private static final String HERO = "hero";
    private static final String MEPHIT = "mephit";
    private static final String GOLEM = "golem";

    /** Notes the saves it is asked about. */
    private static final class Asked implements Feature {
        private final List<SavingThrow> saves = new ArrayList<>();

        @Override
        public String id() {
            return "asked";
        }

        @Override
        public Circumstances incomingSave(Combatant self, SavingThrow save) {
            saves.add(save);
            return Circumstances.NONE;
        }
    }

    private static AttackProfile hitting(int damage, DamageType type, ExtraDamage... extra) {
        return AttackProfile.builder("Blow", AttackKind.MELEE, 20, Dice.of(0, 1, damage), type).extraDamage(List.of(extra)).build();
    }

    private static ExtraDamage extra(int damage, DamageType type) {
        return new ExtraDamage(Dice.of(0, 1, damage), type);
    }

    private static Combatant hero(String id, int hp, Cell at) {
        return new Combatant(Skirmish.spec(id, Side.PARTY, hp, at).extraAttacks(3).build());
    }

    // ---- Undead Fortitude -----------------------------------------------------------------------------

    private static Combatant zombie(int save, Feature... others) {
        List<FeatureFactory> features = new ArrayList<>(List.of(MonsterTraits.UndeadFortitude::new));
        List.of(others).forEach(f -> features.add(() -> f));
        return new Combatant(Skirmish.spec("zombie", Side.ENEMY, 22, at(6, 5)).diesAtZero(true)
                .saveBonuses(Map.of(Ability.CON, save)).features(features).build());
    }

    private static Skirmish strike(Combatant zombie, AttackProfile blow) {
        Combatant hero = hero(HERO, 100, at(5, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, zombie);
        assertThat(skirmish.turnOf(hero, SPEED).attack(zombie, blow)).isPresent();
        return skirmish;
    }

    @ParameterizedTest
    @CsvSource({"21, 0, 1", "22, 0, 1", "40, 0, 1", "22, 5, 5", "30, 5, 1"})
    void aZombieThatWouldDropKeepsOneHitPoint(int damage, int temporary, int left) {
        Combatant zombie = zombie(ALWAYS);
        zombie.grantTempHp(temporary);
        Skirmish skirmish = strike(zombie, hitting(damage, DamageType.SLASHING));
        assertThat(zombie.hp()).isEqualTo(left);
        assertThat(zombie.isConscious()).isTrue();
        assertThat(skirmish.of(CombatEvent.Down.class)).isEmpty();
        assertThat(skirmish.of(CombatEvent.Attack.class).getFirst().damage()).as("what the hit dealt").isEqualTo(damage);
    }

    @Test
    void theDcIsFiveAndTheWholeDamageAndNothingIsAskedOfOneThatStaysUpAnyway() {
        Asked asked = new Asked();
        Combatant zombie = zombie(ALWAYS, asked);
        strike(zombie, hitting(10, DamageType.SLASHING));
        assertThat(asked.saves).isEmpty();
        strike(zombie, hitting(20, DamageType.SLASHING, extra(10, DamageType.COLD)));
        strike(zombie, hitting(3, DamageType.SLASHING));
        assertThat(asked.saves).containsExactly(SavingThrow.against(Ability.CON, 35), SavingThrow.against(Ability.CON, 8));
        assertThat(zombie.hp()).isEqualTo(1);
    }

    @Test
    void aZombieDiesWhenItFailsAndToACriticalHitAndToAnythingRadiant() {
        AttackProfile critical = AttackProfile.builder("Blow", AttackKind.MELEE, 20, Dice.of(0, 1, 30), DamageType.SLASHING).critRange(2).build();
        assertThat(strikes(zombie(NEVER), hitting(30, DamageType.SLASHING))).isTrue();
        assertThat(strikes(zombie(ALWAYS), critical)).isTrue();
        assertThat(strikes(zombie(ALWAYS), hitting(30, DamageType.RADIANT))).isTrue();
        assertThat(strikes(zombie(ALWAYS), hitting(30, DamageType.SLASHING, extra(1, DamageType.RADIANT)))).isTrue();
    }

    private static boolean strikes(Combatant zombie, AttackProfile blow) {
        strike(zombie, blow);
        return zombie.dead();
    }

    /** "Radiant damage" is damage it takes: of a type it is immune to it takes none, so it still has its save. */
    @Test
    void radiantDamageThatItIsImmuneToTakesNoSaveAway() {
        Combatant zombie = new Combatant(Skirmish.spec("zombie", Side.ENEMY, 22, at(6, 5)).diesAtZero(true)
                .damageResponses(Map.of(DamageType.RADIANT, DamageResponse.IMMUNE)).saveBonuses(Map.of(Ability.CON, ALWAYS))
                .features(List.of(MonsterTraits.UndeadFortitude::new)).build());
        strike(zombie, hitting(30, DamageType.SLASHING, extra(10, DamageType.RADIANT)));
        assertThat(zombie.hp()).isEqualTo(1);
    }

    /** The trait answers damage that reduces it to 0 Hit Points. One that lies there already is not reduced to them. */
    @Test
    void oneThatIsDownAlreadyIsAskedNothing() {
        Asked asked = new Asked();
        Combatant zombie = new Combatant(Skirmish.spec("zombie", Side.ENEMY, 22, at(6, 5))
                .saveBonuses(Map.of(Ability.CON, ALWAYS)).features(List.of(MonsterTraits.UndeadFortitude::new, () -> asked)).build());
        zombie.setHp(0);
        Skirmish.on(OPEN, zombie).applier().deal(zombie, zombie, Damage.of(DamageType.COLD, 5));
        assertThat(asked.saves).isEmpty();
        assertThat(zombie.hp()).isZero();
        assertThat(zombie.deathFailures()).isEqualTo(1);
    }

    // ---- Absorption -------------------------------------------------------------------------------------

    private static Combatant golem(int hp) {
        return golem(hp, DamageResponse.IMMUNE, true);
    }

    private static Combatant golem(int hp, DamageResponse toFire, boolean diesAtZero) {
        Combatant golem = new Combatant(Skirmish.spec(GOLEM, Side.ENEMY, 200, at(6, 5)).diesAtZero(diesAtZero)
                .damageResponses(Map.of(DamageType.FIRE, toFire)).saveBonuses(Map.of(Ability.DEX, ALWAYS))
                .features(List.of(() -> new MonsterTraits.Absorption(DamageType.FIRE))).build());
        golem.setHp(hp);
        return golem;
    }

    /** The fire does nothing and comes back as Hit Points, once the rest of the hit has landed. */
    @Test
    void anAbsorbedPartOfAHitHealsAndTheRestHurts() {
        Combatant golem = golem(50);
        Combatant hero = hero(HERO, 100, at(5, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, golem);
        assertThat(skirmish.turnOf(hero, SPEED).attack(golem, hitting(5, DamageType.SLASHING, extra(7, DamageType.FIRE)))).hasValue(5);
        assertThat(golem.hp()).isEqualTo(52);
        assertThat(skirmish.events()).element(1).isEqualTo(new CombatEvent.Heal(GOLEM, GOLEM, 7));
    }

    /** The golems are immune to what they absorb as well. The trait says by itself that they take none of it. */
    @Test
    void whatItAbsorbsDoesNotHurtItWhateverItsResponseToTheType() {
        Combatant golem = golem(50, DamageResponse.VULNERABLE, true);
        assertThat(Skirmish.on(OPEN, golem).applier().deal(golem, golem, Damage.of(DamageType.FIRE, 7)).damage()).isZero();
        assertThat(golem.hp()).isEqualTo(57);
    }

    /** Nor does the fire bring it back when it only lies there, as a creature does that makes death saves. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aBlowThatFellsItLeavesNothingToHeal(boolean diesAtZero) {
        Combatant golem = golem(5, DamageResponse.IMMUNE, diesAtZero);
        Combatant hero = hero(HERO, 100, at(5, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, golem);
        skirmish.turnOf(hero, SPEED).attack(golem, hitting(5, DamageType.SLASHING, extra(7, DamageType.FIRE)));
        assertThat(golem.dead()).isEqualTo(diesAtZero);
        assertThat(golem.hp()).isZero();
        assertThat(skirmish.of(CombatEvent.Heal.class)).isEmpty();
    }

    /** What it regains is what is left of the damage after its save, and never more than it has lost. */
    @Test
    void aSaveHalvesWhatItRegainsAndAWholeGolemRegainsNothing() {
        Combatant golem = golem(50);
        Combatant wizard = new Combatant(Skirmish.spec("wizard", Side.PARTY, 100, at(1, 5))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(3, 2)), List.of(), List.of(SpellCatalog.FIREBALL), false)).build());
        Combatant bystander = new Combatant(Skirmish.spec("bystander", Side.ENEMY, 200, at(7, 5)).saveBonuses(Map.of(Ability.DEX, ALWAYS)).build());
        Skirmish skirmish = Skirmish.on(OPEN, wizard, golem, bystander);
        skirmish.turnOf(wizard, SPEED).castSpell(SpellCatalog.FIREBALL, golem, 3, false);
        int half = 200 - bystander.hp();
        assertThat(half).isPositive();
        assertThat(golem.hp()).isEqualTo(50 + half);
        assertThat(skirmish.of(CombatEvent.Heal.class)).containsExactly(new CombatEvent.Heal(GOLEM, GOLEM, half));
        assertThat(skirmish.of(CombatEvent.SpellCast.class).getFirst()).as("it is not hurt").extracting(CombatEvent.SpellCast::targets, CombatEvent.SpellCast::damage)
                .containsExactly(1, half);

        Combatant whole = golem(200);
        Skirmish second = Skirmish.on(OPEN, whole);
        assertThat(second.applier().deal(whole, whole, Damage.of(DamageType.FIRE, 10)).damage()).isZero();
        assertThat(second.events()).isEmpty();
    }

    // ---- Death Burst --------------------------------------------------------------------------------------

    private static final SaveAction BURST = new SaveAction("Death Burst", SaveAction.Cost.NOTHING, new Area.Emanation(5), Ability.DEX, 10,
            Dice.of(0, 1, 9), DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);

    private static Combatant mephit(Cell at) {
        return new Combatant(Skirmish.spec(MEPHIT, Side.ENEMY, 20, at).diesAtZero(true)
                .features(List.of(() -> new MonsterTraits.DeathBurst(BURST))).build());
    }

    @Test
    void aMephitBurstsOnceOnEverybodyBesideIt() {
        Combatant mephit = mephit(at(6, 5));
        List<Combatant> near = List.of(hero(HERO, 100, at(5, 5)), hero("second", 100, at(6, 6)), hero("third", 100, at(7, 4)));
        Combatant far = hero("far", 100, at(8, 5));
        Combatant packmate = new Combatant(Skirmish.spec("packmate", Side.ENEMY, 20, at(7, 5)).diesAtZero(true).build());
        Skirmish skirmish = Skirmish.on(OPEN, near.get(0), near.get(1), near.get(2), far, packmate, mephit);
        TurnApi turn = skirmish.turnOf(near.get(0), SPEED);
        turn.attack(mephit, hitting(10, DamageType.SLASHING));
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).as("it still stands").isEmpty();
        turn.attack(mephit, hitting(10, DamageType.SLASHING));
        assertThat(turn.attack(mephit, hitting(10, DamageType.SLASHING))).isEmpty();
        assertThat(near).allSatisfy(hero -> assertThat(hero.hp()).isBetween(91, 96));
        assertThat(far.hp()).isEqualTo(100);
        assertThat(packmate.hp()).as("its own pack").isBetween(11, 16);
        int dealt = near.stream().mapToInt(hero -> 100 - hero.hp()).sum();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(new CombatEvent.AbilityUse(MEPHIT, "Death Burst", "none", 3, dealt, dealt));
        int toItsOwn = 20 - packmate.hp();
        assertThat(skirmish.of(CombatEvent.CaughtFriends.class)).containsExactly(
                new CombatEvent.CaughtFriends(MEPHIT, "Death Burst", 1, toItsOwn, toItsOwn));
        assertThat(skirmish.events()).extracting(event -> event.getClass().getSimpleName())
                .containsExactly("Attack", "Attack", "Down", "Death", "CaughtFriends", "AbilityUse");
    }

    /** It bursts when it dies and not when it falls: a creature that makes death saves does the one without the other. */
    @Test
    void itBurstsWhenItDiesAndNotWhenItFalls() {
        Combatant hero = hero(HERO, 100, at(5, 5));
        Combatant mephit = new Combatant(Skirmish.spec(MEPHIT, Side.ENEMY, 20, at(6, 5)).features(List.of(() -> new MonsterTraits.DeathBurst(BURST))).build());
        Skirmish skirmish = Skirmish.on(OPEN, hero, mephit);
        skirmish.applier().deal(hero, mephit, Damage.of(DamageType.COLD, 20));
        assertThat(mephit.isDying()).isTrue();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).isEmpty();
        skirmish.applier().deal(hero, mephit, Damage.of(DamageType.COLD, 20));
        assertThat(mephit.dead()).isTrue();
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).hasSize(1);
    }

    /** The hero that kills it is struck down by it, and its turn is over. */
    @Test
    void whoItDropsActsNoMore() {
        Combatant hero = hero(HERO, 100, at(5, 5));
        hero.setHp(1);
        Combatant mephit = mephit(at(6, 5));
        Combatant other = Skirmish.foe("other", at(4, 5));
        Skirmish skirmish = Skirmish.on(OPEN, hero, mephit, other);
        TurnApi turn = skirmish.turnOf(hero, SPEED);
        turn.attack(mephit, hitting(20, DamageType.SLASHING));
        assertThat(hero.isDying()).isTrue();
        assertThat(turn.attack(other, hitting(20, DamageType.SLASHING))).isEmpty();
        assertThat(other.hp()).isEqualTo(100);
    }

    /** So is its cast: the ray that kills the mephit is the last of the five that a caster struck down by it throws. */
    @ParameterizedTest
    @CsvSource({"1, 0", "100, 4"})
    void whoItDropsThrowsNoMoreRays(int hp, int raysAtTheOther) {
        Spell rays = new Spell("rays", "Rays", 0, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 20), DamageType.COLD).withRays(5));
        Combatant caster = new Combatant(Skirmish.spec(HERO, Side.PARTY, 100, at(5, 5))
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(rays), List.of(), false)).build());
        caster.setHp(hp);
        Combatant mephit = mephit(at(6, 5));
        mephit.addCondition(Condition.STUNNED);
        Combatant other = new Combatant(Skirmish.spec("other", Side.ENEMY, 100, at(12, 5)).ac(-100).build());
        other.addCondition(Condition.BLINDED);
        Skirmish skirmish = Skirmish.on(OPEN, caster, mephit, other);
        skirmish.turnOf(caster, SPEED).castSpell(rays, mephit, 0, false, List.of(other));
        assertThat(mephit.dead()).isTrue();
        assertThat(caster.isConscious()).isEqualTo(hp > 1);
        assertThat(100 - other.hp()).isEqualTo(20 * raysAtTheOther);
    }

    @Test
    void struckDownOnItsWalkItBurstsWhereItWasStruck() {
        Combatant mephit = mephit(at(6, 5));
        Combatant hero = new Combatant(Skirmish.spec(HERO, Side.PARTY, 100, at(5, 5)).attacks(List.of(hitting(20, DamageType.SLASHING))).build());
        Combatant ahead = hero("ahead", 100, at(9, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mephit, hero, ahead);
        assertThat(skirmish.turnOf(mephit, SPEED).move(route(at(6, 5), at(7, 5), at(8, 5)))).isEqualTo(MoveOutcome.STOPPED);
        assertThat(mephit.position()).isEqualTo(at(6, 5));
        assertThat(hero.hp()).isLessThan(100);
        assertThat(ahead.hp()).isEqualTo(100);
    }

    /** It is no choice of the mephit's: it goes off on a hero that lies there dying, though nobody else is near. */
    @Test
    void itBurstsOnTheFallenAlone() {
        Combatant fallen = hero(HERO, 100, at(5, 5));
        fallen.setHp(0);
        Combatant archer = hero("archer", 100, at(15, 5));
        Combatant mephit = mephit(at(6, 5));
        Skirmish skirmish = Skirmish.on(OPEN, fallen, archer, mephit);
        assertThat(skirmish.turnOf(archer, SPEED).attack(mephit, Skirmish.ranged("Longbow", 20))).hasValue(20);
        assertThat(fallen.deathFailures()).isEqualTo(1);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(CombatEvent.AbilityUse.harmless(MEPHIT, "Death Burst", "none"));

        Combatant alone = mephit(at(6, 5));
        Skirmish nobody = Skirmish.on(OPEN, archer, alone);
        nobody.turnOf(archer, SPEED).attack(alone, Skirmish.ranged("Longbow", 20));
        assertThat(alone.dead()).isTrue();
        assertThat(nobody.of(CombatEvent.AbilityUse.class)).as("nobody is there").isEmpty();
    }
}
