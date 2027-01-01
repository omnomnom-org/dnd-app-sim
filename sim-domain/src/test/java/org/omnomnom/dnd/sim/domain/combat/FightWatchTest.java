package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventLog;
import org.omnomnom.dnd.sim.domain.combat.event.FightWatch;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.build.SpeciesSheets;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/** What a {@link FightWatch} is told, at every place that tells it. */
class FightWatchTest {

    private static final Grid OPEN = Grid.open(20, 10);
    private static final int SPEED = 30;

    /** Every call, as one line of words. */
    private static final class Recording implements FightWatch {

        private final List<String> calls = new ArrayList<>();
        /** The deeds under way and counted, with a line for each damage to show in which of them it fell. */
        private final List<String> deeds = new ArrayList<>();
        private final EventLog log = new EventLog();
        private final List<String> holds = new ArrayList<>();
        /** The turns announced, what missed and who saved, with a line for each damage to show that it is told after them. */
        private final List<String> outcomes = new ArrayList<>();

        @Override
        public void turnAhead(String who) {
            outcomes.add("ahead " + who);
        }

        @Override
        public void missed(String by, String on) {
            outcomes.add("missed " + by + " " + on);
        }

        @Override
        public void saved(String by, String on) {
            outcomes.add("saved " + by + " " + on);
        }

        @Override
        public void tookHold(String by, String on) {
            holds.add(by + " " + on);
        }

        @Override
        public void deedBegins(String by, String deed, boolean big) {
            deeds.add("begin " + by + " " + deed + " " + big);
        }

        @Override
        public void deedEnds() {
            deeds.add("end");
        }

        @Override
        public void used(String by, String deed, boolean big) {
            deeds.add("used " + by + " " + deed + " " + big);
        }

        @Override
        public void accept(CombatEvent event) {
            log.accept(event);
        }

        @Override
        public void turnCame(String who, TurnFate fate) {
            calls.add("came " + who + " " + fate);
        }

        @Override
        public void turnEnded(String who) {
            calls.add("ended " + who);
        }

        @Override
        public void aimed(String by, String at) {
            calls.add("aimed " + by + " " + at);
        }

        @Override
        public void aimedAtFoes(String by) {
            calls.add("foes " + by);
        }

        @Override
        public void hurt(String source, String target, int lost, boolean toZero, boolean died) {
            calls.add("hurt " + source + " " + target + " " + lost + " " + toZero + " " + died);
            deeds.add("hurt " + lost);
            outcomes.add("hurt " + by(source, target) + " " + lost);
        }

        @Override
        public void healed(String healer, String target, int amount, boolean wasDown) {
            calls.add("healed " + healer + " " + target + " " + amount + " " + wasDown);
        }
    }

    private static String by(String source, String target) {
        return source + " " + target;
    }

    private static Combatant armoured(String id, Cell at) {
        return new Combatant(CombatantSpec.builder(id, id, Side.ENEMY, 5, AbilityScores.allTens(), 100, 100)
                .position(at)
                .saveBonuses(Map.of(Ability.DEX, 100))
                .build());
    }

    @Test
    void aMissIsToldAndAHitIsNot() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant armoured = armoured("armoured", at(2, 1));
        Combatant open = Skirmish.foe("open", at(1, 2));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, armoured, open);
        skirmish.turnOf(hero, SPEED).attack(armoured, Skirmish.melee("Sword", 5, 10));
        skirmish.turnOf(hero, SPEED).attack(open, Skirmish.melee("Blade", 5, 10));
        assertThat(watch.outcomes).containsExactly("missed hero armoured", "hurt hero open 10");
    }

    @Test
    void aSpellAttackThatMissesIsTold() {
        Combatant cleric = caster("cleric", at(1, 1), SpellCatalog.FIRE_BOLT);
        Combatant armoured = armoured("armoured", at(5, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, cleric, armoured);
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.FIRE_BOLT, armoured)).isPresent();
        assertThat(watch.outcomes).containsExactly("missed cleric armoured");
    }

    /** Nothing is rolled against it: a spell attack and an attack that is a spell both miss it. */
    @Test
    void whatIsProofAgainstMagicIsMissedByEverySpellAttack() {
        Feature proof = new Feature() {
            @Override
            public String id() {
                return "proof";
            }

            @Override
            public boolean isProofAgainstMagic() {
                return true;
            }
        };
        Combatant cleric = caster("cleric", at(1, 1), SpellCatalog.FIRE_BOLT);
        Combatant warded = new Combatant(Skirmish.spec("warded", Side.ENEMY, 40, at(5, 1)).features(List.of(() -> proof)).build());
        AttackProfile ray = AttackProfile.builder("Ray", AttackKind.RANGED, 20, Dice.of(0, 1, 7), DamageType.FIRE).rangeFt(60)
                .casting(new AttackProfile.Casting(SpellMark.at(2), 1)).build();
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, cleric, warded);
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.FIRE_BOLT, warded)).isPresent();
        skirmish.turnOf(cleric, SPEED).attack(warded, ray);
        assertThat(watch.outcomes).containsExactly("missed cleric warded", "missed cleric warded");
    }

    @Test
    void aSaveAgainstASpellIsTold() {
        Combatant cleric = caster("cleric", at(1, 1), SpellCatalog.SACRED_FLAME);
        Combatant nimble = armoured("nimble", at(5, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, cleric, nimble);
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.SACRED_FLAME, nimble)).isPresent();
        assertThat(watch.outcomes).containsExactly("saved cleric nimble");
    }

    /** Half on a success: the save is told before the damage that comes all the same, and a failure tells none. */
    @Test
    void aSaveAgainstAnAbilityIsToldBeforeItsDamage() {
        SaveAction breath = new SaveAction("Fire Breath", SaveAction.Cost.ACTION, new Area.Cone(30), Ability.DEX, 10,
                Dice.of(0, 1, 9), DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(1, 1)).saveActions(List.of(breath)).build());
        Combatant nimble = new Combatant(Skirmish.spec("nimble", Side.PARTY, 40, at(3, 1))
                .saveBonuses(Map.of(Ability.DEX, 100)).build());
        Combatant slow = new Combatant(Skirmish.spec("slow", Side.PARTY, 40, at(4, 1))
                .saveBonuses(Map.of(Ability.DEX, -100)).build());
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, dragon, nimble, slow);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(breath, nimble.position())).isPresent();
        assertThat(watch.outcomes)
                .containsExactly("saved dragon nimble", "hurt dragon nimble 4", "hurt dragon slow 9");
    }

    @Test
    void aSaveAgainstAStrikeBackIsTold() {
        Feature rebuke = new Feature() {
            @Override
            public String id() {
                return "rebuke";
            }

            @Override
            public Optional<StrikeBack> strikesBack(Combatant self, Combatant source, int distanceFt) {
                return Optional.of(new StrikeBack("Rebuke", Ability.DEX, 10, Dice.of(0, 1, 8), DamageType.FIRE, true));
            }
        };
        Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, 40, at(1, 1)).features(List.of(() -> rebuke)).build());
        Combatant nimble = new Combatant(Skirmish.spec("nimble", Side.ENEMY, 40, at(2, 1))
                .saveBonuses(Map.of(Ability.DEX, 100))
                .attacks(List.of(Skirmish.melee("Claw", 5, 3)))
                .build());
        Recording watch = new Recording();
        Skirmish.heardBy(watch, OPEN, hero, nimble).turnOf(nimble, SPEED).attack(hero, nimble.attacks().getFirst());
        assertThat(watch.outcomes).containsExactly("hurt nimble hero 3", "saved hero nimble", "hurt hero nimble 4");
        assertThat(watch.deeds).containsSubsequence("begin hero Rebuke true", "hurt 4", "end");
    }

    /** What comes to a creature as its turn starts comes after the turn is announced and before it has come. */
    @Test
    void aTurnIsAnnouncedBeforeWhatComesToTheCreatureAsItStarts() {
        Combatant hero = Skirmish.hero("hero", 5, at(1, 1));
        hero.applyEffect(EffectSpec.of("foe", "Acid", Ending.OPEN)
                .limiting(Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(0, 1, 9), DamageType.ACID, null))));
        Combatant foe = Skirmish.foe("foe", at(9, 1));
        Recording watch = new Recording();
        Encounter.builder(OPEN, List.of(hero, Skirmish.hero("friend", 40, at(2, 1)), foe), new LabeledRandom(1))
                .sink(watch)
                .build()
                .runRound();
        assertThat(watch.outcomes).containsSubsequence("ahead hero", "hurt foe hero 5").contains("ahead foe");
    }

    private static Combatant caster(String id, Cell at, Spell... spells) {
        return new Combatant(CombatantSpec.builder(id, id, Side.PARTY, 5, AbilityScores.allTens(), 15, 40)
                .position(at)
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(3, 2)),
                        List.of(spells), List.of(spells), false))
                .build());
    }

    @Test
    void aHitNamesWhomItWasAimedAtAndWhatWasReallyLost() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant foe = Skirmish.foe("foe", at(2, 1));
        foe.grantTempHp(3);
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, foe);
        skirmish.turnOf(hero, SPEED).attack(foe, Skirmish.melee("Sword", 5, 10));
        assertThat(watch.calls).containsExactly("aimed hero foe", "hurt hero foe 7 false false");
    }

    @Test
    void theHitThatBringsAConsciousCreatureToZeroSaysSoAndSoDoesTheDeath() {
        Combatant hero = Skirmish.hero("hero", 5, at(1, 1));
        Combatant foe = Skirmish.foe("foe", at(2, 1), Skirmish.melee("Claw", 5, 8));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, foe);
        skirmish.turnOf(foe, SPEED).attack(hero, foe.attacks().getFirst());
        skirmish.applier().kill(hero, foe);
        assertThat(watch.calls).containsExactly(
                "aimed foe hero", "hurt foe hero 5 true false", "hurt hero foe 100 true true");
    }

    @Test
    void layOnHandsNamesTheHealerAndThatTheOtherWasDown() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant paladin = new Combatant(Skirmish.spec("paladin", Side.PARTY, 40, at(2, 1))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 10))).build());
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, paladin);
        hero.takeDamage(40);
        assertThat(skirmish.turnOf(paladin, SPEED).layOnHands(hero)).hasValue(10);
        assertThat(watch.calls).containsExactly("aimed paladin hero", "healed paladin hero 10 true");
    }

    @Test
    void aHealingSpellNamesItsCasterAndIsNoDeedAgainstFoes() {
        Combatant cleric = caster("cleric", at(1, 1), SpellCatalog.HEALING_WORD);
        Combatant hero = Skirmish.hero("hero", 40, at(2, 1));
        Combatant foe = Skirmish.foe("foe", at(9, 1));
        hero.setHp(1);
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, cleric, hero, foe);
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.HEALING_WORD, hero)).isPresent();
        int got = hero.hp() - 1;
        assertThat(watch.calls).containsExactly("aimed cleric hero", "healed cleric hero " + got + " false");
    }

    @Test
    void aSpellThatHelpsIsAimedAtEachItIsPlacedOn() {
        Combatant cleric = caster("cleric", at(1, 1), SpellCatalog.BLESS);
        Combatant hero = Skirmish.hero("hero", 40, at(2, 1));
        Combatant foe = Skirmish.foe("foe", at(9, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, cleric, hero, foe);
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.BLESS, hero)).isPresent();
        assertThat(watch.calls).containsExactly("aimed cleric hero", "aimed cleric cleric");
    }

    @Test
    void aSpellThatIsNoHelpIsADeedAgainstFoes() {
        Combatant cleric = caster("cleric", at(1, 1), SpellCatalog.SACRED_FLAME);
        Combatant foe = Skirmish.foe("foe", at(5, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, cleric, foe);
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.SACRED_FLAME, foe)).isPresent();
        assertThat(watch.calls).first().isEqualTo("foes cleric");
    }

    @Test
    void wakingIsAimedAtTheOneWoken() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant sleeper = Skirmish.hero("sleeper", 40, at(2, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, sleeper);
        skirmish.effects().apply(sleeper, EffectSpec.of("foe", "Sleep", Ending.OPEN, Condition.UNCONSCIOUS)
                .limiting(Limits.NONE.endingOn(Limits.EndedBy.WAKING)));
        assertThat(skirmish.turnOf(hero, SPEED).wake(sleeper)).isTrue();
        assertThat(watch.calls).containsExactly("aimed hero sleeper");
    }

    @Test
    void anOpportunityAttackHurtsAndIsAimedAtNobody() {
        Combatant runner = Skirmish.hero("runner", 40, at(2, 1));
        Combatant foe = Skirmish.foe("foe", at(3, 1), Skirmish.melee("Claw", 5, 8));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, runner, foe);
        skirmish.turnOf(runner, SPEED).move(Skirmish.route(at(2, 1), at(1, 1), at(0, 1)));
        assertThat(watch.calls).containsExactly("hurt foe runner 8 false false");
    }

    @Test
    void movingAMarkIsADeedAimedAtItsNewCreature() {
        Combatant ranger = new Combatant(Skirmish.spec("ranger", Side.PARTY, 40, at(1, 1))
                .spellcasting(new SpellcastingSpec(Ability.WIS, List.of(new SpellcastingSpec.Slot(1, 4)), List.of(),
                        List.of(SpellCatalog.HUNTERS_MARK), false))
                .build());
        Combatant prey = Skirmish.foe("prey", at(2, 1));
        Combatant next = Skirmish.foe("next", at(3, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, ranger, prey, next);
        assertThat(skirmish.turnOf(ranger, SPEED).castSpell(SpellCatalog.HUNTERS_MARK, prey)).isPresent();
        prey.takeDamage(prey.hp());
        watch.calls.clear();
        assertThat(skirmish.turnOf(ranger, SPEED).moveMark(next)).isTrue();
        assertThat(watch.calls).containsExactly("aimed ranger next");
    }

    @Test
    void aSaveActionIsADeedAgainstFoes() {
        SaveAction breath = new SaveAction("Fire Breath", SaveAction.Cost.ACTION, new Area.Cone(30), Ability.DEX, 100,
                Dice.of(0, 1, 9), DamageType.FIRE, List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(1, 1)).saveActions(List.of(breath)).build());
        Combatant hero = Skirmish.hero("hero", 40, at(3, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, dragon, hero);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(breath, hero.position())).hasValue(9);
        assertThat(watch.calls).containsExactly("foes dragon", "hurt dragon hero 9 false false");
    }

    @Test
    void theDamageOfAWeaponFallsWhileItsNameIsUnderWayAndTheSwingIsThenCounted() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant foe = Skirmish.foe("foe", at(2, 1));
        Recording watch = new Recording();
        Skirmish.heardBy(watch, OPEN, hero, foe).turnOf(hero, SPEED).attack(foe, Skirmish.melee("Sword", 5, 10));
        assertThat(watch.deeds).containsExactly("begin hero Sword false", "hurt 10", "end", "used hero Sword false");
    }

    @Test
    void anAbilityAndASpellAreUnderWayByTheirNames() {
        SaveAction breath = new SaveAction("Fire Breath", SaveAction.Cost.ACTION, new Area.Cone(30), Ability.DEX, 100,
                Dice.of(0, 1, 9), DamageType.FIRE, List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, 100, at(1, 1)).saveActions(List.of(breath)).build());
        Combatant cleric = caster("cleric", at(5, 1), SpellCatalog.BLESS);
        Combatant hero = Skirmish.hero("hero", 40, at(3, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, dragon, hero, cleric);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(breath, hero.position())).isPresent();
        assertThat(watch.deeds).startsWith("begin dragon Fire Breath true", "hurt 9").endsWith("end");
        watch.deeds.clear();
        assertThat(skirmish.turnOf(cleric, SPEED).castSpell(SpellCatalog.BLESS, hero)).isPresent();
        assertThat(watch.deeds).containsExactly("begin cleric Bless false", "end");
    }

    @Test
    void layOnHandsIsCountedByItsName() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant paladin = new Combatant(Skirmish.spec("paladin", Side.PARTY, 40, at(2, 1))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.LAY_ON_HANDS, 10))).build());
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, paladin);
        hero.takeDamage(40);
        assertThat(skirmish.turnOf(paladin, SPEED).layOnHands(hero)).hasValue(10);
        assertThat(watch.deeds).containsExactly("used paladin Lay on Hands true");
    }

    /** A condition or a hindrance that gives none is told with who caused it; what the bearer is proof against is not. */
    @Test
    void anEffectThatTakesHoldIsToldAndOneTheBearerIsProofAgainstIsNot() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant foe = Skirmish.foe("foe", at(2, 1));
        Combatant proof = new Combatant(Skirmish.spec("proof", Side.ENEMY, 40, at(3, 1))
                .conditionImmunities(Set.of(Condition.PRONE)).build());
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, foe, proof);

        skirmish.effects().apply(foe, EffectSpec.of("hero", "Topple", Ending.OPEN, Condition.PRONE));
        skirmish.effects().apply(proof, EffectSpec.of("hero", "Topple", Ending.OPEN, Condition.PRONE));
        skirmish.effects().apply(foe, EffectSpec.of("hero", "Slow", Ending.OPEN)
                .limiting(Limits.NONE.withSpeed(new Limits.Speed.Slower(10))));

        assertThat(watch.holds).containsExactly("hero foe", "hero foe");
    }

    @Test
    void whatOnlyGivesWhoeverLaidItAnEdgeTakesHoldOfNobody() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        Combatant foe = Skirmish.foe("foe", at(2, 1));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, hero, foe);

        skirmish.effects().apply(foe, EffectSpec.of("hero", "Vex", Ending.OPEN)
                .limiting(Limits.NONE.withNextAttack(Limits.NextAttack.FROM_ITS_SOURCE_WITH_ADVANTAGE)));
        assertThat(watch.holds).isEmpty();

        // Anybody's roll against it is the better for this one: the creature that has it is the worse off.
        skirmish.effects().apply(foe, EffectSpec.of("hero", "Stunning Strike", Ending.OPEN)
                .limiting(Limits.NONE.withNextAttack(Limits.NextAttack.AGAINST_IT_WITH_ADVANTAGE)));
        assertThat(watch.holds).containsExactly("hero foe");
    }

    private static CombatantSpec.Builder warrior() {
        return Skirmish.spec("hero", Side.PARTY, 40, at(1, 1)).attacks(List.of(Skirmish.melee("Sword", 5, 1)));
    }

    private static Combatant foeWith(int hp, AttackProfile... attacks) {
        return new Combatant(Skirmish.spec("foe", Side.ENEMY, hp, at(2, 1)).attacks(List.of(attacks)).build());
    }

    @Test
    void aBreathInPlaceOfAnAttackIsADeedAgainstFoesAndItsKillIsTheHeroes() {
        SaveAction cone = new SaveAction("Breath Weapon", SaveAction.Cost.ACTION, new Area.Cone(15), Ability.DEX, 100,
                Dice.of(0, 1, 9), DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.Pool(ResourceIds.BREATH_WEAPON),
                List.of(), null, null);
        Combatant hero = new Combatant(warrior().inPlaceOfAnAttack(List.of(cone))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.BREATH_WEAPON, 1))).build());
        Combatant foe = foeWith(5);
        Recording watch = new Recording();

        Skirmish.heardBy(watch, OPEN, hero, foe).turnOf(hero, SPEED).breathe(cone, List.of(foe.position()));

        assertThat(watch.calls).containsExactly("foes hero", "hurt hero foe 5 true false");
    }

    /** The sword alone leaves the foe standing. */
    @ParameterizedTest
    @EnumSource(names = {"FIRES_BURN", "FROSTS_CHILL"})
    void theDamageOfAGiftIsPartOfTheHitThatBringsAFoeDown(SpeciesOption gift) {
        Combatant hero = new Combatant(SpeciesSheets.of(warrior(), gift));
        Combatant foe = foeWith(2);
        Recording watch = new Recording();

        Skirmish.heardBy(watch, OPEN, hero, foe).turnOf(hero, SPEED).attack(foe, hero.attacks().getFirst());

        assertThat(watch.calls).containsExactly("aimed hero foe", "hurt hero foe 2 true false");
    }

    /** Like a counter, and unlike the breath: the only deed here is the foe's. */
    @ParameterizedTest
    @EnumSource(names = {"STORMS_THUNDER", "INFERNAL"})
    void anAnswerToDamageIsNoDeedAndItsKillIsTheHeroes(SpeciesOption trait) {
        Combatant hero = new Combatant(SpeciesSheets.of(warrior(), trait));
        AttackProfile claw = Skirmish.melee("Claw", 5, 3);
        Combatant foe = foeWith(1, claw);
        Recording watch = new Recording();

        Skirmish.heardBy(watch, OPEN, hero, foe).turnOf(foe, SPEED).attack(hero, claw);

        assertThat(watch.calls).containsExactly("aimed foe hero", "hurt foe hero 3 false false", "hurt hero foe 1 true true");
    }

    @Test
    void aJumpByAGiftOrASpellAndARushAreNoDeeds() {
        SpecialMove.Teleport jaunt = new SpecialMove.Teleport("Cloud's Jaunt", SaveAction.Cost.BONUS_ACTION, 30,
                new SaveAction.Usage.Pool(ResourceIds.GIANT_ANCESTRY), 0, true);
        SpecialMove.Teleport step = new SpecialMove.Teleport("Misty Step", SaveAction.Cost.BONUS_ACTION, 30,
                new SaveAction.Usage.Pool(ResourceIds.MISTY_STEP), 2, true);
        Combatant goliath = new Combatant(warrior().specialMoves(List.of(jaunt))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, 1))).build());
        Combatant elf = new Combatant(Skirmish.spec("elf", Side.PARTY, 40, at(1, 3)).specialMoves(List.of(step))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.MISTY_STEP, 1))).build());
        Combatant orc = new Combatant(SpeciesSheets.of(Skirmish.spec("orc", Side.PARTY, 40, at(1, 5)), Species.ORC));
        Recording watch = new Recording();
        Skirmish skirmish = Skirmish.heardBy(watch, OPEN, goliath, elf, orc, Skirmish.foe("foe", at(12, 1)));

        assertThat(skirmish.turnOf(goliath, SPEED).teleport(jaunt, at(5, 1))).isTrue();
        assertThat(skirmish.turnOf(elf, SPEED).teleport(step, at(5, 3))).isTrue();
        assertThat(skirmish.turnOf(orc, SPEED).dashForBonusAction()).isTrue();

        assertThat(watch.calls).isEmpty();
    }

    /** It did not go down: the hit took what it had but one, and what the feature lifts it to is a healing of its own. */
    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "1 | hurt foe hero 9 false false |",
        "5 | hurt foe hero 9 false false | healed hero hero 4 false"})
    void aCreatureThatStaysUpDidNotGoDown(int staysAt, String hurt, String risen) {
        Feature stubborn = new Feature() {
            @Override
            public String id() {
                return "stubborn";
            }

            @Override
            public Optional<LastStand> saveAgainstDropping(Combatant self, int dealt, Set<DamageType> types, boolean critical) {
                return Optional.of(LastStand.unfailing("Stubborn", staysAt));
            }
        };
        Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, 10, at(1, 1)).features(List.of(() -> stubborn)).build());
        AttackProfile claw = Skirmish.melee("Claw", 5, 30);
        Combatant foe = Skirmish.foe("foe", at(2, 1), claw);
        Recording watch = new Recording();
        Skirmish.heardBy(watch, OPEN, hero, foe).turnOf(foe, SPEED).attack(hero, claw);
        List<String> expected = new ArrayList<>(List.of("aimed foe hero", hurt));
        Optional.ofNullable(risen).ifPresent(expected::add);
        assertThat(watch.calls).containsExactlyElementsOf(expected);
    }

    /** Dead, dying, held, dropped as its turn starts and free to act: one call each, and the end of each that was not dead. */
    @Test
    void everyTurnThatComesIsToldOnceWithWhatBecameOfIt() {
        Combatant dead = Skirmish.hero("dead", 40, at(1, 1));
        dead.setDead(true);
        Combatant dying = Skirmish.hero("dying", 40, at(2, 1));
        dying.takeDamage(40);
        Combatant held = Skirmish.hero("held", 40, at(3, 1));
        held.addCondition(Condition.PARALYZED);
        Combatant free = Skirmish.hero("free", 40, at(4, 1));
        Combatant foe = Skirmish.foe("foe", at(9, 1));
        Recording watch = new Recording();
        Encounter.builder(OPEN, List.of(dead, dying, held, free, foe), new LabeledRandom(1))
                .sink(watch)
                .build()
                .runRound();
        assertThat(watch.calls).containsExactlyInAnyOrder(
                "came dead DEAD",
                "came dying DOWN", "ended dying",
                "came held LOST", "ended held",
                "came free ACTS", "ended free",
                "came foe ACTS", "ended foe");
    }

    @Test
    void aCreatureThatFallsToWhatComesToItAsItsTurnStartsIsDownAndItsTurnNotLost() {
        Combatant hero = Skirmish.hero("hero", 5, at(1, 1));
        hero.applyEffect(EffectSpec.of("foe", "Acid", Ending.OPEN)
                .limiting(Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(0, 1, 9), DamageType.ACID, null))));
        Recording watch = new Recording();
        Encounter.builder(OPEN, List.of(hero, Skirmish.hero("friend", 40, at(2, 1)), Skirmish.foe("foe", at(9, 1))),
                        new LabeledRandom(1))
                .sink(watch)
                .build()
                .runRound();
        assertThat(watch.calls).containsSubsequence("hurt foe hero 5 true false", "came hero DOWN", "ended hero");
    }

    /** A repeated save that costs Hit Points when it fails is made at the end of the turn: the turn is over by then. */
    @Test
    void whatComesToACreatureAtTheEndOfItsTurnIsNoDeedOfTheTurn() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        RepeatSave.Toll toll = new RepeatSave.Toll(Dice.of(0, 1, 4), DamageType.PSYCHIC);
        hero.applyEffect(EffectSpec.of("foe", "Dread", Ending.OPEN)
                .repeating(new RepeatSave(Ability.WIS, 30, true, false, null, toll)));
        Recording watch = new Recording();
        Encounter.builder(OPEN, List.of(hero, Skirmish.foe("foe", at(9, 1))), new LabeledRandom(1))
                .sink(watch)
                .build()
                .runRound();
        assertThat(watch.calls).containsSubsequence("came hero ACTS", "ended hero", "hurt foe hero 4 false false");
    }

    /** The first death save of the hero is a natural 20 with this seed; the test says so. */
    @Test
    void aNaturalTwentyOnADeathSaveIsAHealingOfOneselfFromZero() {
        Combatant hero = Skirmish.hero("hero", 40, at(1, 1));
        hero.takeDamage(40);
        Combatant friend = Skirmish.hero("friend", 40, at(2, 1));
        Combatant foe = Skirmish.foe("foe", at(9, 1));
        Recording watch = new Recording();
        Encounter.builder(OPEN, List.of(hero, friend, foe), new LabeledRandom(28))
                .sink(watch)
                .build()
                .runRound();
        assertThat(watch.log.of(CombatEvent.DeathSave.class)).first().extracting(CombatEvent.DeathSave::d20).isEqualTo(20);
        assertThat(watch.calls).contains("came hero DOWN", "healed hero hero 1 true");
    }
}
