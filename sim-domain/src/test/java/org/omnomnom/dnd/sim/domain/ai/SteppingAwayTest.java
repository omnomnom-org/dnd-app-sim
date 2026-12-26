package org.omnomnom.dnd.sim.domain.ai;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.CombatantTestAccess;
import org.omnomnom.dnd.sim.domain.combat.EffectSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Ending;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.HitEffect;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.OnHitContext;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpellCatalog;
import org.omnomnom.dnd.sim.domain.content.feature.CunningActionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.MartialArtsFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.grid.GridMath;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * Who walks out of the way once its action is spent, where to, and who does not: the last walk of a turn, by one rule for both
 * sides. Everybody here has a Speed of 30 ft unless a test says otherwise, so a brute with a reach of 5 ft comes to blows with whoever is
 * within 35 ft.
 */
class SteppingAwayTest {

    /** Everybody's Armor Class. By what the policy counts {@link SureBlow#even} hits it half the time. */
    private static final int AC = 15;
    private static final int STURDY = 1000;
    private static final int COMES_WITHIN_FT = 35;
    private static final Grid FIELD = Grid.open(40, 20);
    private static final String MOVER = "mover";
    private static final String BRUTE = "brute";
    private static final String FRIEND = "friend";
    private static final String GHOST = "ghost";
    private static final String BONUS_ACTION = "bonus-action";
    private static final AttackProfile SWORD = melee(10);
    private static final AttackProfile DAGGER = SureBlow.even(AC, "Dagger", AttackKind.MELEE, 4, DamageType.PIERCING).reachFt(5).build();
    private static final AttackProfile BOW = SureBlow.even(AC, "Bow", AttackKind.RANGED, 10, DamageType.PIERCING).rangeFt(150).build();
    private static final AttackProfile JAVELIN = SureBlow.even(AC, "Javelin", AttackKind.RANGED, 9, DamageType.PIERCING).rangeFt(30).build();

    private static final Feature FLYBY = new Feature() {
        @Override
        public String id() {
            return "flyby";
        }

        @Override
        public boolean walksUnprovoking() {
            return true;
        }
    };

    private static Cell at(int x, int y) {
        return new Cell(x, y);
    }

    private static AttackProfile melee(int damage) {
        return SureBlow.even(AC, "Sword", AttackKind.MELEE, damage, DamageType.SLASHING).reachFt(5).build();
    }

    private static CombatantSpec.Builder spec(String id, Side side, Cell at, AttackProfile... attacks) {
        return CombatantSpec.builder(id, id, side, 5, AbilityScores.allTens(), AC, STURDY).position(at).attacks(List.of(attacks));
    }

    private static Combatant mover(Cell at, AttackProfile... attacks) {
        return new Combatant(spec(MOVER, Side.PARTY, at, attacks).build());
    }

    private static Combatant brute(Cell at) {
        return new Combatant(spec(BRUTE, Side.ENEMY, at, SWORD).build());
    }

    /** One that Disengages for a Bonus Action, as a tiger, a goblin and a rogue do. */
    private static CombatantSpec.Builder nimble(Cell at, AttackProfile... attacks) {
        return spec(MOVER, Side.PARTY, at, attacks).features(List.of(() -> new CunningActionFeature(false)));
    }

    /** One round in which {@code actor} is played by the policy and everybody else stands still. */
    private static EventLog turn(Grid grid, Combatant actor, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(actor));
        all.addAll(List.of(others));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(grid, all, new LabeledRandom(7))
                .policyFor(c -> c == actor ? TacticalPolicy.DEFAULT : TurnPolicy.IDLE).sink(log).build();
        fight.rollInitiative();
        fight.runRound();
        return log;
    }

    private static EventLog turn(Combatant actor, Combatant... others) {
        return turn(FIELD, actor, others);
    }

    private static List<CombatEvent.AbilityUse> disengaged(EventLog log) {
        return log.of(CombatEvent.AbilityUse.class).stream().filter(use -> use.ability().equals("Disengage")).toList();
    }

    private static int feetBetween(Combatant one, Combatant other) {
        return GridMath.distanceFt(one.position(), other.position());
    }

    // ---- where to ------------------------------------------------------------------------------------------------

    private static Combatant caster(Cell at, Spell cantrip, AttackProfile... attacks) {
        return new Combatant(casterSpec(at, List.of(cantrip), List.of(), attacks).build());
    }

    private static CombatantSpec.Builder casterSpec(Cell at, List<Spell> cantrips, List<Spell> spells, AttackProfile... attacks) {
        return spec(MOVER, Side.PARTY, at, attacks).spellcasting(new SpellcastingSpec(
                Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 2)), cantrips, spells, false));
    }

    @ParameterizedTest
    @EnumSource(Side.class)
    void anArcherShootsAndThenWalksWhereNobodyCanComeToBlowsWithItOnEitherSide(Side side) {
        Combatant archer = new Combatant(spec(MOVER, side, at(20, 10), BOW).build());
        Combatant brute = new Combatant(spec(BRUTE, side == Side.PARTY ? Side.ENEMY : Side.PARTY, at(24, 10), SWORD).build());

        EventLog log = turn(archer, brute);

        assertThat(log.events().stream().filter(e -> e instanceof CombatEvent.Attack || e instanceof CombatEvent.Move).map(Object::getClass))
                .as("first the shot, then one walk").containsExactly(CombatEvent.Attack.class, CombatEvent.Move.class);
        assertThat(feetBetween(archer, brute)).as("no farther than it has to go").isEqualTo(COMES_WITHIN_FT + 5);
    }

    /**
     * By the bonus and the damage of its blade and of its shot, with a stat block's routine or a hero's Attack action. Every one of them shoots from
     * where it stands, and those that do not get clearly more by it stand their ground.
     */
    @ParameterizedTest(name = "{0}")
    @CsvSource({
        "a ranger with the Archery style, false, 5, 6, 7, 7, true",
        "a bandit captain and its pistol, true, 5, 6, 5, 8, true",
        "one that gets a quarter more, false, 5, 8, 5, 10, true",
        "one that gets a fifth more, false, 5, 10, 5, 12, false",
        "a hobgoblin warrior, true, 3, 12, 3, 13, false",
        "a knight that strikes surer than it shoots, true, 5, 10, 2, 13, false",
    })
    void nobodyGivesGroundForAFewPoints(
            String who, boolean hasARoutine, int bladeBonus, int bladeDamage, int shotBonus, int shotDamage, boolean givesGround) {
        AttackProfile blade = SureBlow.builder("Blade", AttackKind.MELEE, bladeBonus, bladeDamage, DamageType.SLASHING).reachFt(5).build();
        AttackProfile shot = SureBlow.builder("Shot", AttackKind.RANGED, shotBonus, shotDamage, DamageType.PIERCING).rangeFt(150).build();
        AttackRoutine.Slot either = new AttackRoutine.Slot(List.of(blade, shot));
        CombatantSpec.Builder archer = spec(MOVER, Side.PARTY, at(20, 10), blade, shot);
        if (hasARoutine) {
            archer.routines(List.of(new AttackRoutine(List.of(either, either))));
        }

        EventLog log = turn(new Combatant(archer.build()), brute(at(24, 10)));

        assertThat(log.of(CombatEvent.Attack.class)).as(who).isNotEmpty().allMatch(attack -> attack.weapon().equals("Shot"));
        assertThat(log.of(CombatEvent.Move.class)).as(who).hasSize(givesGround ? 1 : 0);
    }

    @Test
    void whoCanAlreadyNotBeStruckStaysWhereItIs() {
        Combatant archer = mover(at(20, 10), BOW);
        assertThat(turn(archer, brute(at(28, 10))).of(CombatEvent.Move.class)).isEmpty();
    }

    @Test
    void itWalksAwayFromWhomItCanAndDoesNotRunFromWhomItCannot() {
        // The wolf is faster than it can shake off; of the brute it gets rid.
        Combatant archer = mover(at(20, 10), BOW);
        Combatant wolf = new Combatant(spec("wolf", Side.ENEMY, at(15, 10), SWORD).speedFt(80).build());
        assertThat(turn(archer, wolf).of(CombatEvent.Move.class)).isEmpty();

        Combatant other = mover(at(20, 10), BOW);
        Combatant brute = brute(at(25, 10));
        turn(other, wolf, brute);
        assertThat(feetBetween(other, brute)).isEqualTo(COMES_WITHIN_FT + 5);
    }

    @Test
    void whereItCannotShakeOffBothItShakesOffTheOneThatHitsHarder() {
        // Between two of them, 25 ft from each on a strip: 30 ft away from one is into the arms of the other.
        Combatant archer = mover(at(10, 0), BOW);
        Combatant strong = new Combatant(spec("strong", Side.ENEMY, at(5, 0), melee(30)).build());
        turn(Grid.open(21, 1), archer, brute(at(15, 0)), strong);
        assertThat(feetBetween(archer, strong)).isEqualTo(COMES_WITHIN_FT + 5);
    }

    @ParameterizedTest
    @EnumSource(names = {"PARALYZED", "STUNNED"})
    void nobodyRunsFromOneThatCannotAct(Condition condition) {
        Combatant brute = brute(at(24, 10));
        brute.addCondition(condition);
        assertThat(turn(mover(at(20, 10), BOW), brute).of(CombatEvent.Move.class)).isEmpty();
    }

    @Test
    void anArcherIsNoDangerThatAFewStepsWouldChangeThoughItHasABladeToo() {
        assertThat(turn(mover(at(20, 10), BOW), new Combatant(spec(BRUTE, Side.ENEMY, at(24, 10), DAGGER, BOW).build())).of(CombatEvent.Move.class)).isEmpty();
        assertThat(turn(mover(at(20, 10), BOW), new Combatant(spec(BRUTE, Side.ENEMY, at(24, 10), SWORD, JAVELIN).build())).of(CombatEvent.Move.class)).hasSize(1);
    }

    /** The balor's sword does more than its whip, and its whip reaches 30 ft. */
    @Test
    void itKeepsOutOfTheLongestReachAndNotOfThatOfTheStrongestBlow() {
        AttackProfile whip = SureBlow.even(AC, "Whip", AttackKind.MELEE, 4, DamageType.FORCE).reachFt(20).build();
        Combatant archer = mover(at(20, 10), BOW);
        Combatant balor = new Combatant(spec("balor", Side.ENEMY, at(26, 10), SWORD, whip).build());
        turn(archer, balor);
        assertThat(feetBetween(archer, balor)).isEqualTo(COMES_WITHIN_FT + 20);
    }

    // ---- never through a reach -------------------------------------------------------------------------------------

    @Test
    void besetItStaysInTheReachRatherThanTakeTheStrike() {
        Combatant archer = mover(at(20, 10), BOW);
        Combatant brute = brute(at(21, 10));
        EventLog log = turn(archer, brute);
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(feetBetween(archer, brute)).isEqualTo(5);
    }

    @Test
    void whoeverProvokesNobodyWalksOutOfAReach() {
        Combatant flier = new Combatant(spec(MOVER, Side.PARTY, at(20, 10), BOW).speedFt(40).features(List.of(() -> FLYBY)).build());
        Combatant brute = brute(at(21, 10));
        turn(flier, brute);
        assertThat(feetBetween(flier, brute)).isGreaterThan(COMES_WITHIN_FT);
    }

    @Test
    void aCorneredCasterStays() {
        // The corner behind it is all the ground there is: every cell is within the brute's reach or its move.
        Grid room = Grid.open(5, 5);
        Combatant caster = caster(at(0, 0), SpellCatalog.SACRED_FLAME, melee(1));
        EventLog log = turn(room, caster, brute(at(3, 3)));
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    /** The brute it strikes is east of it, and what it fears is west: the only way out of a passage, and not the only one of a field. */
    @Test
    void oneThatIsFrightenedGoesNoNearerToWhatItFears() {
        Grid passage = Grid.open(30, 1);
        Combatant bold = new Combatant(nimble(at(20, 0), SWORD).speedFt(40).build());
        assertThat(disengaged(turn(passage, bold, ghost(at(5, 0)), brute(at(21, 0))))).hasSize(1);
        assertThat(bold.position()).isEqualTo(at(13, 0));

        Combatant shut = afraid(at(20, 0));
        EventLog log = turn(passage, shut, ghost(at(5, 0)), brute(at(21, 0)));
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
        assertThat(disengaged(log)).as("it keeps its Bonus Action").isEmpty();
        assertThat(shut.position()).isEqualTo(at(20, 0));

        Combatant afield = afraid(at(20, 10));
        Combatant ghost = ghost(at(5, 10));
        Combatant brute = brute(at(21, 10));
        assertThat(disengaged(turn(afield, ghost, brute))).hasSize(1);
        assertThat(feetBetween(afield, brute)).isGreaterThan(COMES_WITHIN_FT);
        assertThat(feetBetween(afield, ghost)).isGreaterThanOrEqualTo(75);
    }

    private static Combatant afraid(Cell at) {
        Combatant tiger = new Combatant(nimble(at, SWORD).speedFt(40).build());
        tiger.applyEffect(EffectSpec.of(GHOST, "Moan", Ending.OPEN, Condition.FRIGHTENED));
        return tiger;
    }

    /** It is there to be feared: it has nothing to strike with. */
    private static Combatant ghost(Cell at) {
        return new Combatant(spec(GHOST, Side.ENEMY, at).build());
    }

    /**
     * In a passage that ends at a wall. It would rather go for the ogre behind the wall, and found no way there past the one that
     * stands in the passage: it fells that one, and gets away from the ogre over the body.
     */
    @Test
    void itWalksOverWhomItHasJustFelled() {
        Combatant tiger = new Combatant(nimble(at(20, 0), SWORD).speedFt(40).build());
        Combatant weak = new Combatant(spec("first", Side.ENEMY, at(19, 0), SWORD).build());
        CombatantTestAccess.setHp(weak, 8);
        Combatant ogre = new Combatant(spec("ogre", Side.ENEMY, at(22, 0), melee(60)).build());

        EventLog log = turn(Grid.builder(30, 1).wall(at(21, 0)).build(), tiger, weak, ogre);

        assertThat(log.of(CombatEvent.Attack.class)).extracting(CombatEvent.Attack::target).containsExactly("first");
        assertThat(feetBetween(tiger, ogre)).isEqualTo(COMES_WITHIN_FT + 5);
    }

    // ---- hit and run ----------------------------------------------------------------------------------------------

    @Test
    void oneThatDisengagesForABonusActionStrikesAndIsGone() {
        Combatant tiger = new Combatant(nimble(at(20, 10), SWORD).speedFt(40).build());
        Combatant fighter = brute(at(21, 10));

        EventLog log = turn(tiger, fighter);

        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
        assertThat(disengaged(log)).containsExactly(CombatEvent.AbilityUse.harmless(MOVER, "Disengage", BONUS_ACTION));
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(feetBetween(tiger, fighter)).isGreaterThan(COMES_WITHIN_FT);
    }

    @Test
    void withoutThatOrWithoutTheMovementItStaysAndFights() {
        Combatant plain = mover(at(20, 10), SWORD);
        assertThat(turn(plain, brute(at(21, 10))).of(CombatEvent.Move.class)).isEmpty();

        // 30 ft take it 35 ft off and no farther: it can be followed wherever it goes, so it keeps its Bonus Action.
        Combatant slow = new Combatant(nimble(at(20, 10), SWORD).build());
        EventLog log = turn(slow, brute(at(21, 10)));
        assertThat(disengaged(log)).isEmpty();
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    @Test
    void whoMadeNoAttackDoesNotDisengage() {
        // Its Speed and a Dash would take it no nearer than this, and 15 ft short of a brute it could be struck: it walks its 40 ft.
        Combatant tiger = new Combatant(nimble(at(5, 10), SWORD).speedFt(40).build());
        Combatant fighter = brute(at(16, 10));
        EventLog log = turn(tiger, fighter);
        assertThat(log.of(CombatEvent.Attack.class)).isEmpty();
        assertThat(disengaged(log)).isEmpty();
        assertThat(feetBetween(tiger, fighter)).isEqualTo(15);
    }

    /** Behind the wall stands one that only a javelin gets at. Who has thrown it alone is no hit and run; who has struck before that is. */
    @ParameterizedTest
    @CsvSource({"false, false", "true, true"})
    void aThrowIsNoStrikeAndTakesNoneBack(boolean strikesFirst, boolean gone) {
        Combatant goblin = new Combatant(nimble(at(10, 0), SWORD, JAVELIN).speedFt(40).extraAttacks(1).build());
        Combatant weak = brute(at(11, 0));
        CombatantTestAccess.setHp(weak, strikesFirst ? 5 : 0);
        Combatant behindTheWall = new Combatant(spec("second", Side.ENEMY, at(15, 0), SWORD).build());

        EventLog log = turn(Grid.builder(20, 1).wall(at(12, 0)).build(), goblin, weak, behindTheWall);

        assertThat(log.of(CombatEvent.Attack.class).getLast().weapon()).isEqualTo("Javelin");
        assertThat(feetBetween(goblin, behindTheWall) > COMES_WITHIN_FT).isEqualTo(gone);
    }

    @Test
    void itDoesNotDisengageWhereNobodyWouldStrike() {
        // It provokes nobody as it is: it flies off and keeps the Bonus Action.
        Combatant tiger = new Combatant(nimble(at(20, 10), SWORD).speedFt(40)
                .features(List.of(() -> new CunningActionFeature(false), () -> FLYBY)).build());
        Combatant fighter = brute(at(21, 10));
        EventLog log = turn(tiger, fighter);
        assertThat(disengaged(log)).isEmpty();
        assertThat(feetBetween(tiger, fighter)).isGreaterThan(COMES_WITHIN_FT);
    }

    @Test
    void anArcherThatDisengagesForABonusActionGetsOutOfTheReach() {
        // 30 ft away from the brute beside it are not enough; but the second one it can leave behind.
        Combatant goblin = new Combatant(nimble(at(20, 10), DAGGER, BOW).build());
        Combatant second = new Combatant(spec("second", Side.ENEMY, at(25, 10), SWORD).build());
        EventLog log = turn(goblin, brute(at(21, 10)), second);
        assertThat(disengaged(log)).hasSize(1);
        assertThat(log.of(CombatEvent.Opportunity.class)).isEmpty();
        assertThat(feetBetween(goblin, second)).isGreaterThan(COMES_WITHIN_FT);
    }

    // ---- who does not -----------------------------------------------------------------------------------------------

    @Test
    void whoeverHoldsSomebodyDoesNotLetItGo() {
        Combatant tiger = new Combatant(nimble(at(20, 10), SWORD).speedFt(40).build());
        Combatant fighter = brute(at(21, 10));
        fighter.applyEffect(EffectSpec.of(MOVER, "Bite", Ending.OPEN, Condition.GRAPPLED)
                .limiting(Limits.NONE.withHold(new Limits.Hold(15, false, 5, 1, null))));
        EventLog log = turn(tiger, fighter);
        assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
        assertThat(disengaged(log)).isEmpty();
    }

    @Test
    void whoeverFoundNothingToDoWithItsActionDoesNotWalkBack() {
        // A wall of 60 ft between them: the bow carries 40, and the walk round is longer than a Dash.
        AttackProfile shortBow = SureBlow.even(AC, "Bow", AttackKind.RANGED, 10, DamageType.PIERCING).rangeFt(40).rangeLongFt(40).build();
        Combatant archer = mover(at(2, 10), shortBow);
        Combatant brute = brute(at(17, 10));
        EventLog log = turn(archer, brute);
        assertThat(log.of(CombatEvent.Attack.class)).isEmpty();
        assertThat(log.of(CombatEvent.Move.class)).as("towards it, and not back again").hasSize(1);
    }

    /** It has closed up behind its friends in a passage and gets no farther: 20 ft of movement and its action are left. */
    @Test
    void whoQueuesInAPassageDoesNotWalkBack() {
        AttackProfile shortBow = SureBlow.even(AC, "Bow", AttackKind.RANGED, 10, DamageType.PIERCING).rangeFt(30).rangeLongFt(30).build();
        Combatant archer = mover(at(2, 0), shortBow);
        Combatant[] others = {brute(at(11, 0)), friendAt(5), friendAt(6), friendAt(7), friendAt(8)};
        EventLog log = turn(Grid.open(20, 1), archer, others);
        assertThat(log.of(CombatEvent.Attack.class)).isEmpty();
        assertThat(archer.position()).isEqualTo(at(4, 0));
    }

    private static Combatant friendAt(int x) {
        return new Combatant(spec(FRIEND + x, Side.PARTY, at(x, 0), SWORD).build());
    }

    /** Each fells the one beside it, and could leave the second behind. The monk's second strike took its Bonus Action. */
    @Test
    void whoHasSpentItsBonusActionStays() {
        Combatant monk = new Combatant(nimble(at(20, 10), SWORD).speedFt(40)
                .features(List.of(() -> new CunningActionFeature(false), () -> new MartialArtsFeature(2))).build());
        Combatant tiger = new Combatant(nimble(at(20, 10), SWORD).speedFt(40).extraAttacks(1).build());

        assertThat(turn(monk, almostDown(), brute(at(25, 10))).of(CombatEvent.Move.class)).isEmpty();
        assertThat(turn(tiger, almostDown(), brute(at(25, 10))).of(CombatEvent.Move.class)).hasSize(1);
    }

    /** Beside whoever stands on (20, 10), and good for two blows. */
    private static Combatant almostDown() {
        Combatant first = new Combatant(spec("first", Side.ENEMY, at(20, 9), SWORD).build());
        CombatantTestAccess.setHp(first, 15);
        return first;
    }

    /** What happens to the creature on its own turn, with its first attack. */
    private static Feature caughtByItsOwnBlow(Condition condition) {
        return new Feature() {
            @Override
            public String id() {
                return "caught";
            }

            @Override
            public Optional<HitEffect> onHitEffect(OnHitContext hit) {
                hit.self().addCondition(condition);
                return Optional.empty();
            }
        };
    }

    @ParameterizedTest
    @EnumSource(names = {"RESTRAINED", "INCAPACITATED"})
    void whoIsHeldOrCannotActAfterItsAttackStays(Condition condition) {
        Combatant tiger = new Combatant(nimble(at(20, 10), SWORD).speedFt(40)
                .features(List.of(() -> new CunningActionFeature(false), () -> caughtByItsOwnBlow(condition))).build());
        Combatant archer = new Combatant(spec(MOVER, Side.PARTY, at(20, 10), BOW).features(List.of(() -> caughtByItsOwnBlow(condition))).build());

        for (EventLog log : List.of(turn(tiger, brute(at(21, 10))), turn(archer, brute(at(24, 10))))) {
            assertThat(log.of(CombatEvent.Attack.class)).hasSize(1);
            assertThat(disengaged(log)).isEmpty();
            assertThat(log.of(CombatEvent.Move.class)).isEmpty();
        }
    }

    // ---- whatever the action went to ----------------------------------------------------------------------------------

    @Test
    void aHealerStepsAwayAfterItsHeal() {
        Combatant healer = new Combatant(casterSpec(at(20, 10), List.of(SpellCatalog.SACRED_FLAME), List.of(SpellCatalog.CURE_WOUNDS)).build());
        Combatant friend = new Combatant(spec(FRIEND, Side.PARTY, at(20, 11), SWORD).build());
        CombatantTestAccess.setHp(friend, 0);
        friend.stabilize();
        Combatant brute = brute(at(24, 10));

        EventLog log = turn(healer, friend, brute);

        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly("Cure Wounds");
        assertThat(feetBetween(healer, brute)).isGreaterThan(COMES_WITHIN_FT);
    }

    @Test
    void aCasterStepsAwayAfterABless() {
        Combatant cleric = new Combatant(casterSpec(at(20, 10), List.of(SpellCatalog.SACRED_FLAME), List.of(SpellCatalog.BLESS)).build());
        Combatant brute = brute(at(24, 10));
        EventLog log = turn(cleric, new Combatant(spec(FRIEND, Side.PARTY, at(20, 11), melee(60)).build()), brute);
        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly("Bless");
        assertThat(feetBetween(cleric, brute)).isGreaterThan(COMES_WITHIN_FT);
    }

    /** It has a dagger to hand, and is a caster all the same: what it does with its spells is what parts it from a fighter. */
    @Test
    void aCasterWithADaggerStepsAwayTooOnceItHasCast() {
        Combatant wizard = caster(at(20, 10), SpellCatalog.FIRE_BOLT, DAGGER);
        Combatant brute = brute(at(24, 10));
        EventLog log = turn(wizard, brute);
        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly("Fire Bolt");
        assertThat(feetBetween(wizard, brute)).isGreaterThan(COMES_WITHIN_FT);
    }

    /** Its mace, which hardly ever misses, is worth more than its flame, but the brute is 60 ft off: the flame reaches, and it goes no nearer for the mace. */
    @Test
    void aCasterWhoseFlameReachesDoesNotWalkUpForItsMace() {
        AttackProfile mace = SureBlow.builder("Mace", AttackKind.MELEE, 12, 7, DamageType.BLUDGEONING).reachFt(5).build();
        Combatant cleric = caster(at(20, 10), SpellCatalog.SACRED_FLAME, mace);
        Combatant brute = brute(at(32, 10));
        assertThat(TacticalPolicy.fightsFromAfar(cleric)).isTrue();
        EventLog log = turn(cleric, brute);
        assertThat(log.of(CombatEvent.SpellCast.class)).hasSize(1);
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    /** Its mace is worth more than its flame, and its Guiding Bolt more than its mace. It has cast that for the last time. */
    @Test
    void aCasterWhoseSlotsAreSpentIsACasterStill() {
        AttackProfile mace = SureBlow.builder("Mace", AttackKind.MELEE, 12, 10, DamageType.BLUDGEONING).reachFt(5).build();
        Combatant cleric = new Combatant(casterSpec(at(20, 10), List.of(SpellCatalog.SACRED_FLAME), List.of(SpellCatalog.GUIDING_BOLT), mace).build());
        cleric.spendSlot(1);
        cleric.spendSlot(1);
        assertThat(cleric.highestSlotLevel()).isZero();
        EventLog log = turn(cleric, brute(at(32, 10)));
        assertThat(log.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::spell).containsExactly("Sacred Flame");
        assertThat(log.of(CombatEvent.Move.class)).isEmpty();
    }

    private static SaveAction breath(int feet) {
        return new SaveAction("Breath", SaveAction.Cost.ACTION, new Area.Cone(feet), Ability.DEX, 15, Dice.of(0, 1, 100), DamageType.FIRE,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null);
    }

    /** It has struck nobody, so it has nothing to run from yet: it has just walked up. */
    @Test
    void afterABreathOneThatHitsAndRunsDoesNotDisengage() {
        Combatant drake = new Combatant(nimble(at(10, 10), SWORD).speedFt(60).saveActions(List.of(breath(30))).build());
        Combatant brute = brute(at(15, 10));
        EventLog log = turn(drake, brute);
        assertThat(log.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::ability).containsExactly("Breath");
        assertThat(feetBetween(drake, brute)).isEqualTo(5);
    }

    @Test
    void afterABreathOneThatFightsFromAfarStepsAway() {
        Combatant gorgon = new Combatant(spec(MOVER, Side.ENEMY, at(20, 10), BOW).saveActions(List.of(breath(30))).build());
        Combatant hero = new Combatant(spec("hero", Side.PARTY, at(24, 10), SWORD).build());
        EventLog log = turn(gorgon, hero);
        assertThat(log.of(CombatEvent.AbilityUse.class)).hasSize(1);
        assertThat(feetBetween(gorgon, hero)).isGreaterThan(COMES_WITHIN_FT);
    }

    // ---- nobody runs in circles ---------------------------------------------------------------------------------------------

    @Test
    void twoArchersThatStepAwayStillShootEachRound() {
        List<Combatant> all = List.of(mover(at(10, 10), BOW), brute(at(14, 10)), new Combatant(spec("bowman", Side.ENEMY, at(16, 10), DAGGER, BOW).build()));
        EventLog log = new EventLog();
        Encounter fight = Encounter.builder(FIELD, all, new LabeledRandom(3)).policyFor(c -> TacticalPolicy.DEFAULT).sink(log).build();
        fight.rollInitiative();
        for (int round = 0; round < 6; round++) {
            fight.runRound();
        }
        assertThat(log.of(CombatEvent.Attack.class).stream().map(CombatEvent.Attack::attacker).toList())
                .as("six rounds, and each of the two shoots in every one")
                .satisfies(by -> assertThat(by.stream().filter(MOVER::equals)).hasSize(6))
                .satisfies(by -> assertThat(by.stream().filter("bowman"::equals)).hasSize(6));
        assertThat(Set.copyOf(all.stream().map(Combatant::position).toList())).hasSize(3);
    }
}
