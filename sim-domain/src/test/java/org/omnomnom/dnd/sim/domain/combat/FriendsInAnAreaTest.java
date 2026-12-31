package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.domain.combat.SaveAction.TargetState;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.AbilityUse;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.CaughtFriends;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent.SpellCast;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AuraOfProtectionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.CountercharmFeature;
import org.omnomnom.dnd.sim.domain.content.feature.DarkOnesBlessingFeature;
import org.omnomnom.dnd.sim.domain.content.feature.EvasionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SculptSpellsFeature;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterTraits;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Circumstances;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * "Each creature in the area": a spell and a save action catch whoever stands there, on whichever side, and do to a friend what they
 * do to an opponent. What a feature or the text of the action takes out of it is not caught, and what is done to friends is an event
 * of its own and in no figure of the cast.
 */
class FriendsInAnAreaTest {

    private static final Grid OPEN = Grid.open(30, 12);
    private static final int SPEED = 30;
    private static final int HP = 100;
    private static final int BLAST = 28;
    private static final int ALWAYS = 60;
    private static final int NEVER = -60;
    private static final String MAGE = "mage";
    private static final String FIGHTER = "fighter";
    private static final String BREATH = "Breath";

    /** 28 Fire damage in a sphere of 20 ft, half on a Dexterity save: a Fireball of average luck. */
    private static final Spell FIREBALL = new Spell("fireball", "Fireball", 3, Spell.CastingTime.ACTION, 150, false,
            SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, BLAST), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                    .over(new Area.Sphere(20, 150)));

    private static CombatantSpec.Builder mage(Cell at, Spell... spells) {
        return Skirmish.spec(MAGE, Side.PARTY, HP, at).spellcasting(new SpellcastingSpec(
                Ability.INT, List.of(new SpellcastingSpec.Slot(1, 4), new SpellcastingSpec.Slot(3, 4), new SpellcastingSpec.Slot(5, 1)),
                List.of(), List.of(spells), false));
    }

    private static CombatantSpec.Builder hero(String id, Cell at, int bonus) {
        return Skirmish.spec(id, Side.PARTY, HP, at).saveBonuses(Map.of(Ability.DEX, bonus, Ability.WIS, bonus));
    }

    private static CombatantSpec.Builder indomitable(CombatantSpec.Builder spec) {
        return spec.resources(List.of(ResourceSpec.longRest(ResourceIds.INDOMITABLE, 1))).features(List.of(() -> new IndomitableFeature(9)));
    }

    private static Combatant ogre(Cell at) {
        return new Combatant(Skirmish.spec("ogre", Side.ENEMY, HP, at).saveBonuses(Map.of(Ability.DEX, NEVER, Ability.WIS, NEVER)).build());
    }

    private static SaveAction breath(Area area, TargetState needs) {
        return new SaveAction(BREATH, SaveAction.Cost.ACTION, area, Ability.DEX, 15, Dice.of(0, 1, BLAST), DamageType.FIRE, List.of(), true, false,
                new SaveAction.Usage.AtWill(), List.of(), needs, null);
    }

    // ---- a hero's spell --------------------------------------------------------------------------

    /** The fighter makes his own save, and what he took is not among what the cast did. */
    @ParameterizedTest
    @CsvSource({"-60, 28", "60, 14"})
    void aFireballBurnsTheFighterBesideTheOgre(int saveBonus, int taken) {
        Combatant mage = new Combatant(mage(at(2, 5), FIREBALL).build());
        Combatant fighter = new Combatant(hero(FIGHTER, at(14, 5), saveBonus).build());
        Combatant far = new Combatant(hero("far", at(10, 5), NEVER).build()); // 25 ft from the ogre
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, fighter, far, ogre);

        assertThat(skirmish.turnOf(mage, SPEED).castSpell(FIREBALL, ogre)).hasValue(BLAST);

        assertThat(List.of(ogre.hp(), fighter.hp(), far.hp(), mage.hp())).containsExactly(HP - BLAST, HP - taken, HP, HP);
        assertThat(skirmish.events()).containsExactly(
                new CaughtFriends(MAGE, "Fireball", 1, taken, taken),
                new CombatEvent.SpellCast(MAGE, "Fireball", 3, 1, BLAST, BLAST, 0));
    }

    @Test
    void whereNoFriendStandsThereIsNoSuchEvent() {
        Combatant mage = new Combatant(mage(at(2, 5), FIREBALL).build());
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, new Combatant(hero(FIGHTER, at(10, 5), NEVER).build()), ogre);
        skirmish.turnOf(mage, SPEED).castSpell(FIREBALL, ogre);
        assertThat(skirmish.events()).containsExactly(new CombatEvent.SpellCast(MAGE, "Fireball", 3, 1, BLAST, BLAST, 0));
    }

    /** The one who casts it is a creature in it as well. */
    @Test
    void aSphereCatchesItsOwnCaster() {
        Combatant mage = new Combatant(mage(at(12, 5), FIREBALL).saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);
        skirmish.turnOf(mage, SPEED).castSpell(FIREBALL, ogre);
        assertThat(mage.hp()).isEqualTo(HP - BLAST);
        assertThat(skirmish.of(CaughtFriends.class)).containsExactly(new CaughtFriends(MAGE, "Fireball", 1, BLAST, BLAST));
    }

    /** "Each creature in a 15-foot Cone": from the caster's hands, so not the caster, nor whoever stands behind it. */
    @Test
    void burningHandsIsACone() {
        Combatant mage = new Combatant(mage(at(10, 5), SpellCatalog.BURNING_HANDS).saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        Combatant before = new Combatant(hero("before", at(13, 5), NEVER).build());
        Combatant behind = new Combatant(hero("behind", at(9, 5), NEVER).build());
        Combatant beside = new Combatant(hero("beside", at(10, 6), NEVER).build());
        Combatant ogre = ogre(at(11, 5));
        Combatant further = ogre(at(8, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, before, behind, beside, ogre, further);
        skirmish.turnOf(mage, SPEED).castSpell(SpellCatalog.BURNING_HANDS, ogre);
        assertThat(List.of(mage.hp(), behind.hp(), beside.hp(), further.hp())).containsOnly(HP);
        assertThat(before.hp()).isEqualTo(ogre.hp()).isLessThan(HP);
        assertThat(skirmish.of(CaughtFriends.class)).extracting(CaughtFriends::friends).containsExactly(1);
    }

    /** His save is a save like any other: with the paladin's Aura if she stands near, and with Evasion. */
    @ParameterizedTest
    @CsvSource({"13, 14", "10, 28"})
    void thePaladinsAuraHelpsHimIfSheIsNear(int paladinAt, int taken) {
        Combatant mage = new Combatant(mage(at(2, 5), FIREBALL).build());
        Combatant fighter = new Combatant(hero(FIGHTER, at(14, 5), NEVER).build());
        Combatant paladin = new Combatant(hero("paladin", at(paladinAt, 5), NEVER).abilities(AbilityScores.of(10, 10, 10, 10, 10, 210))
                .features(List.of(AuraOfProtectionFeature::new)).build());
        Combatant ogre = ogre(at(15, 5));
        Skirmish.on(OPEN, mage, fighter, paladin, ogre).turnOf(mage, SPEED).castSpell(FIREBALL, ogre);
        assertThat(fighter.hp()).isEqualTo(HP - taken);
    }

    @ParameterizedTest
    @CsvSource({"60, 0", "-60, 14"})
    void aRogueEvadesItsFriendsFire(int saveBonus, int taken) {
        Combatant mage = new Combatant(mage(at(2, 5), FIREBALL).build());
        Combatant rogue = new Combatant(hero("rogue", at(14, 5), saveBonus).features(List.of(EvasionFeature::new)).build());
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, rogue, ogre);
        skirmish.turnOf(mage, SPEED).castSpell(FIREBALL, ogre);
        assertThat(rogue.hp()).isEqualTo(HP - taken);
        assertThat(skirmish.of(CaughtFriends.class)).containsExactly(new CaughtFriends(MAGE, "Fireball", 1, taken, taken));
    }

    /** What it takes of him ends at what he has, and his defenses and Temporary Hit Points are his own. */
    @Test
    void hisDefencesAndHisTemporaryHitPointsCount() {
        Combatant mage = new Combatant(mage(at(2, 5), FIREBALL).build());
        Combatant proof = new Combatant(hero("proof", at(14, 5), NEVER).damageResponses(Map.of(DamageType.FIRE, DamageResponse.RESISTANT)).build());
        proof.grantTempHp(10);
        Combatant weak = new Combatant(hero("weak", at(14, 6), NEVER).build());
        weak.setHp(5);
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, proof, weak, ogre);
        skirmish.turnOf(mage, SPEED).castSpell(FIREBALL, ogre);
        assertThat(proof.hp()).isEqualTo(HP - 4);
        assertThat(weak.isDying()).isTrue();
        assertThat(skirmish.of(CombatEvent.Down.class)).containsExactly(new CombatEvent.Down("weak"));
        assertThat(skirmish.of(CaughtFriends.class)).containsExactly(new CaughtFriends(MAGE, "Fireball", 2, 14 + BLAST, 14 + 5));
    }

    @Test
    void aFriendsConcentrationBreaks() {
        Combatant mage = new Combatant(mage(at(2, 5), FIREBALL).build());
        Combatant cleric = new Combatant(hero("cleric", at(14, 5), NEVER).saveBonuses(Map.of(Ability.DEX, NEVER, Ability.CON, NEVER)).build());
        cleric.setConcentratingOn("bless");
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, cleric, ogre);
        skirmish.turnOf(mage, SPEED).castSpell(FIREBALL, ogre);
        assertThat(cleric.concentratingOn()).isNull();
        assertThat(skirmish.of(CombatEvent.ConcentrationBroken.class)).hasSize(1);
    }

    /** "Whenever you reduce an enemy to 0 Hit Points": the ogre is one and the fighter is not. */
    @ParameterizedTest
    @ValueSource(booleans = {true, false})
    void aFriendWhomItDropsIsNoKill(boolean theOgreFallsToo) {
        Combatant mage = new Combatant(mage(at(2, 5), FIREBALL).features(List.of(() -> new DarkOnesBlessingFeature(5))).build());
        Combatant fighter = new Combatant(hero(FIGHTER, at(14, 5), NEVER).build());
        fighter.setHp(5);
        Combatant ogre = ogre(at(15, 5));
        ogre.setHp(theOgreFallsToo ? 5 : HP);
        Skirmish.on(OPEN, mage, fighter, ogre).turnOf(mage, SPEED).castSpell(FIREBALL, ogre);
        assertThat(fighter.isDying()).isTrue();
        assertThat(mage.tempHp() > 0).isEqualTo(theOgreFallsToo);
    }

    /**
     * "Each creature in a Sphere" saves against the same blast: the paladin whom it drops, or whom a pattern overcomes, still helps
     * the fighter beside her, although she comes before him. Two of the caster's own side and two of its opponents alike.
     */
    @ParameterizedTest
    @CsvSource({"PARTY, Fireball", "ENEMY, Fireball", "PARTY, Hypnotic Pattern", "ENEMY, Hypnotic Pattern"})
    void everybodySavesBeforeAnybodyIsHurt(Side side, String name) {
        Spell spell = name.equals(FIREBALL.name()) ? FIREBALL : SpellCatalog.HYPNOTIC_PATTERN;
        Combatant mage = new Combatant(mage(at(2, 5), spell).build());
        Combatant paladin = new Combatant(Skirmish.spec("paladin", side, HP, at(13, 5))
                .saveBonuses(Map.of(Ability.DEX, 10 * NEVER, Ability.WIS, 10 * NEVER)).abilities(AbilityScores.of(10, 10, 10, 10, 10, 210))
                .features(List.of(AuraOfProtectionFeature::new)).build());
        paladin.setHp(5);
        Combatant fighter = new Combatant(Skirmish.spec(FIGHTER, side, HP, at(14, 5))
                .saveBonuses(Map.of(Ability.DEX, NEVER, Ability.WIS, NEVER)).build());
        Combatant ogre = ogre(at(15, 5));
        Skirmish.on(OPEN, mage, paladin, fighter, ogre).turnOf(mage, SPEED).castSpell(spell, ogre);

        assertThat(List.of(fighter.hp(), paladin.isDying() || paladin.heldUntilDamaged()))
                .containsExactly(spell == FIREBALL ? HP - BLAST / 2 : HP, true);
        assertThat(fighter.heldUntilDamaged()).isFalse();
    }

    /**
     * Opponents, opponents who are down and the caster's own side are asked one group after the other, and still nobody is hurt or
     * held before the last of them has saved: whoever saves looks at the ogre, who comes first.
     */
    @ParameterizedTest
    @ValueSource(strings = {"Blast", "Hypnotic Pattern", BREATH})
    void allThreeGroupsSaveBeforeTheFirstIsHurt(String name) {
        Dice blast = Dice.of(0, 1, BLAST);
        Spell spell = name.equals("Blast")
                ? new Spell("blast", name, 3, Spell.CastingTime.ACTION, 150, false, SpellKind.SaveDamage.of(
                        Ability.WIS, (slot, level) -> blast, DamageType.FIRE, SpellKind.OnSuccess.HALF).over(new Area.Sphere(20, 150)))
                : SpellCatalog.HYPNOTIC_PATTERN;
        SaveAction breath = new SaveAction(BREATH, SaveAction.Cost.ACTION, new Area.Sphere(20, 150), Ability.WIS, 15, blast, DamageType.FIRE,
                List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant mage = new Combatant(mage(at(2, 5), spell).saveActions(List.of(breath)).build());
        Combatant ogre = ogre(at(15, 5));
        List<String> asked = new ArrayList<>();
        List<String> tooLate = new ArrayList<>();
        Feature witness = new Feature() {
            @Override
            public String id() {
                return "witness";
            }

            @Override
            public Circumstances incomingSave(Combatant self, SavingThrow save) {
                asked.add(self.id());
                if (ogre.hp() < HP || ogre.heldUntilDamaged()) {
                    tooLate.add(self.id());
                }
                return Circumstances.NONE;
            }
        };
        Combatant fallen = new Combatant(Skirmish.spec("fallen", Side.ENEMY, HP, at(16, 5)).features(List.of(() -> witness)).build());
        fallen.setHp(0);
        Combatant fighter = new Combatant(hero(FIGHTER, at(14, 5), NEVER).features(List.of(() -> witness)).build());
        TurnApi turn = Skirmish.on(OPEN, mage, ogre, fallen, fighter).turnOf(mage, SPEED);

        if (name.equals(BREATH)) {
            turn.useSaveAction(breath, ogre.position());
        } else {
            turn.castSpell(spell, ogre);
        }

        assertThat(asked).contains(FIGHTER);
        assertThat(asked.contains("fallen")).isEqualTo(!name.equals("Hypnotic Pattern"));
        assertThat(tooLate).isEmpty();
        assertThat(ogre.hp() < HP || ogre.heldUntilDamaged()).isTrue();
    }

    // ---- a pattern -------------------------------------------------------------------------------

    /** It holds whoever fails, the caster as well, and ends for each as soon as that one is hurt. */
    @Test
    void aPatternHoldsAFriendUntilHeIsHurt() {
        Combatant mage = new Combatant(mage(at(2, 5), SpellCatalog.HYPNOTIC_PATTERN).build());
        Combatant fighter = new Combatant(hero(FIGHTER, at(14, 5), NEVER).build());
        Combatant steady = new Combatant(hero("steady", at(14, 6), ALWAYS).build());
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, fighter, steady, ogre);
        skirmish.turnOf(mage, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, ogre);
        assertThat(List.of(fighter, ogre)).allMatch(Combatant::heldUntilDamaged);
        assertThat(steady.heldUntilDamaged()).isFalse();
        assertThat(skirmish.of(CaughtFriends.class)).containsExactly(new CaughtFriends(MAGE, "Hypnotic Pattern", 2, 0, 0));
        assertThat(skirmish.of(CombatEvent.SpellCast.class)).extracting(CombatEvent.SpellCast::targets).containsExactly(1);

        skirmish.applier().deal(ogre, fighter, Damage.of(DamageType.SLASHING, 1));

        assertThat(fighter.heldUntilDamaged()).isFalse();
        assertThat(ogre.heldUntilDamaged()).isTrue();
    }

    /** The turns that it costs the ogres are its caster's doing, and those that it costs the fighter are in no event of that kind. */
    @Test
    void aTurnThatAFriendLosesIsNotDeniedToAnEnemy() {
        Combatant mage = new Combatant(mage(at(2, 5), SpellCatalog.HYPNOTIC_PATTERN).build());
        Combatant fighter = new Combatant(hero(FIGHTER, at(14, 5), NEVER).build());
        Combatant ogre = ogre(at(15, 5));
        List<CombatEvent> seen = new ArrayList<>();
        Map<String, TurnPolicy> policies = Map.of(MAGE, turn -> turn.castSpell(SpellCatalog.HYPNOTIC_PATTERN, ogre));
        Encounter.builder(OPEN, List.of(mage, fighter, ogre), new LabeledRandom(3))
                .policyFor(c -> policies.getOrDefault(c.id(), TurnPolicy.IDLE)).sink(seen::add).build().run(3);
        assertThat(fighter.heldUntilDamaged()).isTrue();
        assertThat(seen.stream().filter(CombatEvent.ControlDenied.class::isInstance))
                .isNotEmpty().containsOnly(new CombatEvent.ControlDenied("ogre", MAGE));
    }

    /** One that lies at 0 Hit Points is charmed by nothing, and one that cannot be charmed makes no save. */
    @Test
    void aPatternPassesOverAFriendItCannotHold() {
        Combatant mage = new Combatant(mage(at(2, 5), SpellCatalog.HYPNOTIC_PATTERN).build());
        Combatant down = new Combatant(hero("down", at(14, 5), NEVER).build());
        down.takeDamage(HP);
        Combatant elf = new Combatant(hero("elf", at(14, 6), NEVER).conditionImmunities(Set.of(Condition.CHARMED)).build());
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, down, elf, ogre);
        skirmish.turnOf(mage, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, ogre);
        assertThat(elf.heldUntilDamaged()).isFalse();
        assertThat(skirmish.of(CaughtFriends.class)).isEmpty();
    }

    /** The oath of the paladin near him keeps the charm off, so there is no save of his to make. */
    @ParameterizedTest
    @CsvSource({"13, false", "9, true"})
    void aPaladinsAuraKeepsAPatternOffAFriend(int paladinAt, boolean held) {
        Combatant mage = new Combatant(mage(at(2, 5), SpellCatalog.HYPNOTIC_PATTERN).build());
        Combatant fighter = new Combatant(hero(FIGHTER, at(14, 5), NEVER).build());
        Combatant paladin = new Combatant(hero("paladin", at(paladinAt, 5), ALWAYS)
                .features(List.of(() -> new AuraOfProtectionFeature(Set.of(Condition.CHARMED)))).build());
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, fighter, paladin, ogre);
        skirmish.turnOf(mage, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, ogre);
        assertThat(fighter.heldUntilDamaged()).isEqualTo(held);
        assertThat(skirmish.of(CaughtFriends.class)).hasSize(held ? 1 : 0);
    }

    /**
     * A pattern "applies the Charmed condition": the friend who fails against it has what he has against a charm, a bard's
     * Countercharm and then his own Indomitable. The ogre has neither.
     */
    @Test
    void aFriendHasHisMeansAgainstACharm() {
        Combatant mage = new Combatant(mage(at(2, 5), SpellCatalog.HYPNOTIC_PATTERN).build());
        Combatant fighter = new Combatant(indomitable(hero(FIGHTER, at(14, 5), NEVER)).build());
        Combatant bard = new Combatant(hero("bard", at(10, 5), ALWAYS).features(List.of(CountercharmFeature::new)).build());
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, fighter, bard, ogre);
        skirmish.turnOf(mage, SPEED).castSpell(SpellCatalog.HYPNOTIC_PATTERN, ogre);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).containsExactly(
                AbilityUse.harmless("bard", "Countercharm", AbilityUse.REACTION),
                AbilityUse.harmless(FIGHTER, "Indomitable", AbilityUse.NO_COST));
        assertThat(fighter.heldUntilDamaged()).isTrue();
    }

    /** A death save failed by damage is no saving throw: a friend who lies has nothing to roll again. */
    @Test
    void aDyingFriendInAFireballSpendsNothing() {
        Combatant mage = new Combatant(mage(at(2, 5), FIREBALL).build());
        Combatant fighter = new Combatant(indomitable(hero(FIGHTER, at(14, 5), NEVER)).build());
        fighter.takeDamage(HP);
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, mage, fighter, ogre);
        skirmish.turnOf(mage, SPEED).castSpell(FIREBALL, ogre);
        assertThat(fighter.deathFailures()).isEqualTo(1);
        assertThat(fighter.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(1);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).isEmpty();
    }

    // ---- Sculpt Spells ---------------------------------------------------------------------------

    /** One more than the level of the spell, whatever slot it is cast with; those with the fewest Hit Points; and never the evoker. */
    @ParameterizedTest
    @ValueSource(ints = {3, 5})
    void anEvokerTakesFourOthersOutOfItsFireball(int slot) {
        Combatant evoker = new Combatant(mage(at(12, 5), FIREBALL).saveBonuses(Map.of(Ability.DEX, NEVER))
                .features(List.of(FeatureFactory.shared(new SculptSpellsFeature(SpellCatalog.EVOCATIONS_WITH_AN_AREA)))).build());
        evoker.setHp(40);
        List<Combatant> friends = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Combatant friend = new Combatant(hero("friend-" + i, at(13, 2 + i), NEVER).build());
            friend.setHp(HP - 5 * i);
            friends.add(friend);
        }
        Combatant ogre = ogre(at(15, 5));
        List<Combatant> all = new ArrayList<>(friends);
        all.add(evoker);
        all.add(ogre);
        Skirmish skirmish = Skirmish.on(OPEN, all.toArray(Combatant[]::new));
        skirmish.turnOf(evoker, SPEED).castSpell(FIREBALL, ogre, slot, false);
        assertThat(evoker.hp()).isEqualTo(40 - BLAST);
        assertThat(friends).extracting(Combatant::hp).containsExactly(HP - BLAST, HP - 5 - BLAST, HP - 10, HP - 15, HP - 20, HP - 25);
        assertThat(skirmish.of(CaughtFriends.class)).containsExactly(new CaughtFriends(MAGE, "Fireball", 3, 3 * BLAST, 3 * BLAST));
    }

    /** "That you can see", and "an Evocation spell": Hypnotic Pattern is an Illusion. */
    @ParameterizedTest
    @CsvSource({"fireball, false, true", "fireball, true, false", "hypnotic-pattern, false, false"})
    void itTakesThemOutOfAnEvocationThatItSees(String spell, boolean blinded, boolean spared) {
        Spell cast = spell.equals("fireball") ? FIREBALL : SpellCatalog.HYPNOTIC_PATTERN;
        Combatant evoker = new Combatant(mage(at(2, 5), cast)
                .features(List.of(FeatureFactory.shared(new SculptSpellsFeature(SpellCatalog.EVOCATIONS_WITH_AN_AREA)))).build());
        if (blinded) {
            evoker.addCondition(Condition.BLINDED);
        }
        Combatant fighter = new Combatant(hero(FIGHTER, at(14, 5), NEVER).build());
        Combatant ogre = ogre(at(15, 5));
        Skirmish skirmish = Skirmish.on(OPEN, evoker, fighter, ogre);
        assertThat(skirmish.turnOf(evoker, SPEED).castSpell(cast, ogre)).isPresent();
        assertThat(fighter.hp() == HP && !fighter.heldUntilDamaged()).isEqualTo(spared);
        assertThat(skirmish.of(CaughtFriends.class)).hasSize(spared ? 0 : 1);
    }

    // ---- a monster's area ------------------------------------------------------------------------

    /** The words of the action say whether it passes over its own side: an enemy, no Undead, no demon, or nothing of the kind. */
    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {
        "-, none, true", "-, undead, true", "enemy, none, false", "enemy, undead, false", "not-undead, undead, false", "not-undead, none, true",
        "not-a-demon, demon, false", "not-a-demon, none, true"
    })
    void theTextOfAnActionSaysWhomItSpares(String needs, String kind, boolean caught) {
        TargetState state = needs == null ? null : List.of(TargetState.values()).stream().filter(s -> s.code().equals(needs)).findFirst().orElseThrow();
        SaveAction burst = breath(new Area.Emanation(20), state);
        Combatant boss = new Combatant(Skirmish.spec("boss", Side.ENEMY, HP, at(5, 5)).saveActions(List.of(burst)).build());
        Combatant pack = new Combatant(Skirmish.spec("pack", Side.ENEMY, HP, at(6, 5)).saveBonuses(Map.of(Ability.DEX, NEVER))
                .creatureType(kind.equals("undead") ? "undead" : "fiend").demon(kind.equals("demon")).build());
        Combatant hero = new Combatant(hero(FIGHTER, at(7, 5), NEVER).build());
        Skirmish skirmish = Skirmish.on(OPEN, boss, pack, hero);
        assertThat(skirmish.turnOf(boss, SPEED).useSaveAction(burst, boss.position())).hasValue(BLAST);
        assertThat(pack.hp()).isEqualTo(caught ? HP - BLAST : HP);
        assertThat(boss.hp()).as("it comes from the boss").isEqualTo(HP);
        assertThat(skirmish.of(CaughtFriends.class)).hasSize(caught ? 1 : 0);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::targets).containsExactly(1);
    }

    /** Only the three that leave out a monster's own say nothing about a hero. */
    @ParameterizedTest
    @EnumSource(TargetState.class)
    void theStatesThatSpareOnlyTheOwnSide(TargetState state) {
        assertThat(state.sparesOnlyItsOwn()).isEqualTo(Set.of(TargetState.ENEMY, TargetState.NOT_UNDEAD, TargetState.NOT_A_DEMON).contains(state));
    }

    /** An area is used on opponents. One that would catch only friends is not used, and costs nothing. */
    @Test
    void anAreaThatCatchesOnlyFriendsIsNotUsed() {
        SaveAction breath = breath(new Area.Cone(15), null);
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, HP, at(5, 5)).saveActions(List.of(breath)).build());
        Combatant kobold = Skirmish.foe("kobold", at(6, 5));
        Combatant hero = new Combatant(hero(FIGHTER, at(15, 5), NEVER).build());
        Skirmish skirmish = Skirmish.on(OPEN, dragon, kobold, hero);
        TurnApi turn = skirmish.turnOf(dragon, SPEED);
        assertThat(turn.useSaveAction(breath, kobold.position())).isEmpty();
        assertThat(turn.resources().action()).isTrue();
        assertThat(kobold.hp()).isEqualTo(HP);
        assertThat(skirmish.events()).isEmpty();
    }

    /** A dying one of its own fails a death save, as an opponent would, and is in the count but in neither figure. */
    @Test
    void aBreathHurtsAFallenFriend() {
        SaveAction breath = breath(new Area.Cone(15), null);
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, HP, at(5, 5)).saveActions(List.of(breath)).build());
        Combatant kobold = Skirmish.foe("kobold", at(6, 5));
        kobold.takeDamage(HP);
        Combatant hero = new Combatant(hero(FIGHTER, at(7, 5), NEVER).build());
        Skirmish skirmish = Skirmish.on(OPEN, dragon, kobold, hero);
        assertThat(skirmish.turnOf(dragon, SPEED).useSaveAction(breath, hero.position())).hasValue(BLAST);
        assertThat(kobold.deathFailures()).isEqualTo(1);
        assertThat(skirmish.of(CaughtFriends.class)).containsExactly(new CaughtFriends("dragon", BREATH, 1, 0, 0));
    }

    /** What the action does to those who fail comes to a friend as well. */
    @Test
    void aFriendIsKnockedProneToo() {
        SaveAction wave = new SaveAction("Wave", SaveAction.Cost.ACTION, new Area.Emanation(10), Ability.DEX, 15, null, null, List.of(), false, false,
                new SaveAction.Usage.AtWill(), List.of(Rider.of(Condition.PRONE, Rider.Until.OPEN)), null, null);
        Combatant giant = new Combatant(Skirmish.spec("giant", Side.ENEMY, HP, at(5, 5)).saveActions(List.of(wave)).build());
        Combatant orc = new Combatant(Skirmish.spec("orc", Side.ENEMY, HP, at(6, 5)).saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        Combatant hero = new Combatant(hero(FIGHTER, at(4, 5), NEVER).build());
        Skirmish.on(OPEN, giant, orc, hero).turnOf(giant, SPEED).useSaveAction(wave, giant.position());
        assertThat(List.of(orc, hero)).allMatch(c -> c.hasCondition(Condition.PRONE));
        assertThat(giant.hasCondition(Condition.PRONE)).isFalse();
    }

    /** The log counts whom a spell that deals no damage was meant for, though its caster's own are caught by it as well. */
    @Test
    void aFriendIsNotCountedAmongTheTargetsOfASpell() {
        SaveAction dread = new SaveAction("Dread", SaveAction.Cost.ACTION, new Area.Emanation(10), Ability.WIS, 15, null, null, List.of(), false, false,
                new SaveAction.Usage.AtWill(), List.of(Rider.of(Condition.PRONE, Rider.Until.OPEN)), null, SpellMark.at(3));
        Combatant giant = new Combatant(Skirmish.spec("giant", Side.ENEMY, HP, at(5, 5)).saveActions(List.of(dread)).build());
        Combatant orc = new Combatant(Skirmish.spec("orc", Side.ENEMY, HP, at(6, 5)).saveBonuses(Map.of(Ability.WIS, NEVER)).build());
        Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, HP, at(4, 5)).saveBonuses(Map.of(Ability.WIS, NEVER)).build());
        Skirmish skirmish = Skirmish.on(OPEN, giant, orc, hero);
        skirmish.turnOf(giant, SPEED).useSaveAction(dread, giant.position());
        assertThat(orc.hasCondition(Condition.PRONE)).isTrue();
        assertThat(skirmish.of(SpellCast.class)).extracting(SpellCast::targets).containsExactly(1);
    }

    /** "The mephit explodes when it dies": the one beside it dies of that and explodes in turn, and so on down the line. */
    @Test
    void oneMephitsBurstSetsOffTheNext() {
        SaveAction burst = new SaveAction("Death Burst", SaveAction.Cost.NOTHING, new Area.Emanation(5), Ability.DEX, 10, Dice.of(0, 1, 9),
                DamageType.FIRE, List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
        List<Combatant> mephits = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            mephits.add(new Combatant(Skirmish.spec("mephit-" + i, Side.ENEMY, 4, at(6 + i, 5)).diesAtZero(true)
                    .features(List.of(() -> new MonsterTraits.DeathBurst(burst))).build()));
        }
        Combatant archer = new Combatant(hero("archer", at(1, 5), NEVER).build());
        Combatant fighter = new Combatant(hero(FIGHTER, at(9, 5), NEVER).build());
        Skirmish skirmish = Skirmish.on(OPEN, archer, fighter, mephits.get(0), mephits.get(1), mephits.get(2));
        skirmish.applier().deal(archer, mephits.getFirst(), Damage.of(DamageType.PIERCING, 10));
        assertThat(mephits).allMatch(Combatant::dead);
        assertThat(fighter.hp()).as("he stands beside the last of them").isEqualTo(HP - 9);
        assertThat(skirmish.of(CombatEvent.Death.class)).hasSize(3);
        assertThat(skirmish.of(CaughtFriends.class)).extracting(CaughtFriends::source).containsExactly("mephit-1", "mephit-0");
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).extracting(CombatEvent.AbilityUse::source)
                .as("the two others reach no opponent").containsExactly("mephit-2");
    }

    /** "Any creature that starts its turn in" the aura: also one of the bearer's own, but the bearer itself does not. */
    @ParameterizedTest
    @CsvSource(nullValues = "-", value = {"-, 28", "enemy, 0"})
    void anAuraComesUponAFriendAsWell(String needs, int taken) {
        SaveAction aura = new SaveAction("Aura", SaveAction.Cost.NOTHING, new Area.Emanation(10), Ability.DEX, 15, Dice.of(0, 1, BLAST), DamageType.FIRE,
                List.of(), true, false, new SaveAction.Usage.AtWill(), List.of(), needs == null ? null : TargetState.ENEMY, null);
        Combatant fiend = new Combatant(Skirmish.spec("fiend", Side.ENEMY, HP, at(5, 5)).features(List.of(() -> new MonsterTraits.Emanates(aura, false))).build());
        Combatant imp = new Combatant(Skirmish.spec("imp", Side.ENEMY, HP, at(6, 5)).saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        Combatant hero = new Combatant(hero(FIGHTER, at(20, 5), NEVER).build());
        Skirmish skirmish = Skirmish.on(OPEN, fiend, imp, hero);
        skirmish.resolvers().saveActions().aurasAtTheStartOfTheTurnOf(imp);
        skirmish.resolvers().saveActions().aurasAtTheStartOfTheTurnOf(fiend);
        assertThat(imp.hp()).isEqualTo(HP - taken);
        assertThat(fiend.hp()).isEqualTo(HP);
        assertThat(skirmish.of(CombatEvent.AbilityUse.class)).as("it came upon no opponent").isEmpty();
        assertThat(skirmish.of(CaughtFriends.class)).extracting(CaughtFriends::damage).containsExactlyElementsOf(taken == 0 ? List.of() : List.of(taken));
    }

    /** What an area leaves behind hurts a friend on his own turn: that is no success of its user either. */
    @Test
    void whatComesLaterIsNoSuccessEither() {
        SaveAction acid = new SaveAction("Acid", SaveAction.Cost.ACTION, new Area.Emanation(10), Ability.DEX, 15, Dice.of(0, 1, 1),
                DamageType.ACID, List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, SpellMark.at(4).hurtingLater(new ExtraDamage(Dice.of(0, 1, 7), DamageType.ACID)));
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, HP, at(5, 5)).saveActions(List.of(acid)).build());
        Combatant kobold = new Combatant(Skirmish.spec("kobold", Side.ENEMY, HP, at(6, 5)).saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        Combatant hero = new Combatant(hero(FIGHTER, at(4, 5), NEVER).build());
        List<CombatEvent> seen = new ArrayList<>();
        Map<String, TurnPolicy> policies = Map.of("dragon", turn -> turn.useSaveAction(acid, dragon.position()));
        Encounter.builder(OPEN, List.of(dragon, kobold, hero), new LabeledRandom(3))
                .policyFor(c -> policies.getOrDefault(c.id(), TurnPolicy.IDLE)).sink(seen::add).build().run(2);
        assertThat(seen.stream().filter(CaughtFriends.class::isInstance)).contains(new CaughtFriends("dragon", "Acid", 1, 7, 7));
        assertThat(seen.stream().filter(CombatEvent.AbilityUse.class::isInstance)
                .map(CombatEvent.AbilityUse.class::cast).filter(use -> use.damage() == 7).count()).isPositive();
        assertThat(kobold.hp()).isLessThan(HP);
    }

    /** Whoever stands in his own sphere is one of his own: what comes to him later is logged as that too. */
    @Test
    void whatComesLaterToTheUserItselfIsNoSuccessEither() {
        SaveAction acid = new SaveAction("Acid", SaveAction.Cost.ACTION, new Area.Sphere(10, 60), Ability.DEX, 15, Dice.of(0, 1, 1),
                DamageType.ACID, List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null,
                SpellMark.at(4).hurtingLater(new ExtraDamage(Dice.of(0, 1, 7), DamageType.ACID)));
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, HP, at(5, 5)).saveActions(List.of(acid))
                .saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        Combatant hero = new Combatant(hero(FIGHTER, at(6, 5), NEVER).build());
        List<CombatEvent> seen = new ArrayList<>();
        Map<String, TurnPolicy> policies = Map.of("dragon", turn -> turn.useSaveAction(acid, dragon.position()));
        Encounter.builder(OPEN, List.of(dragon, hero), new LabeledRandom(3))
                .policyFor(c -> policies.getOrDefault(c.id(), TurnPolicy.IDLE)).sink(seen::add).build().run(2);
        assertThat(seen.stream().filter(CaughtFriends.class::isInstance)).contains(new CaughtFriends("dragon", "Acid", 1, 7, 7));
    }

    /** The log says what the damage came to and, apart from that, what of it there were Hit Points to take. */
    @Test
    void whatAMonsterDoesToItsOwnIsLoggedAsDealtAndAsTaken() {
        SaveAction breath = breath(new Area.Cone(30), null);
        Combatant dragon = new Combatant(Skirmish.spec("dragon", Side.ENEMY, HP, at(5, 5)).saveActions(List.of(breath)).build());
        Combatant kobold = new Combatant(Skirmish.spec("kobold", Side.ENEMY, HP, at(7, 5)).saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        kobold.setHp(5);
        Combatant hero = new Combatant(hero(FIGHTER, at(8, 5), NEVER).build());
        Skirmish skirmish = Skirmish.on(OPEN, dragon, kobold, hero);
        skirmish.turnOf(dragon, SPEED).useSaveAction(breath, hero.position());
        assertThat(skirmish.of(CaughtFriends.class)).containsExactly(new CaughtFriends("dragon", BREATH, 1, BLAST, 5));
    }

    /** "On a successful save, the creature is immune": so is one of the user's own who makes it. */
    @Test
    void aFriendWhoSavesAgainstItIsImmuneFromThenOn() {
        SaveAction stench = new SaveAction("Stench", SaveAction.Cost.ACTION, new Area.Emanation(10), Ability.DEX, 15, Dice.of(0, 1, BLAST),
                DamageType.POISON, List.of(), true, true, new SaveAction.Usage.AtWill(), List.of(), null, null);
        Combatant troglodyte = new Combatant(Skirmish.spec("troglodyte", Side.ENEMY, HP, at(5, 5)).saveActions(List.of(stench)).build());
        Combatant kin = new Combatant(Skirmish.spec("kin", Side.ENEMY, HP, at(6, 5)).saveBonuses(Map.of(Ability.DEX, ALWAYS)).build());
        Combatant hero = new Combatant(hero(FIGHTER, at(4, 5), NEVER).build());
        Skirmish skirmish = Skirmish.on(OPEN, troglodyte, kin, hero);
        skirmish.turnOf(troglodyte, SPEED).useSaveAction(stench, troglodyte.position());
        skirmish.turnOf(troglodyte, SPEED).useSaveAction(stench, troglodyte.position());
        assertThat(List.of(kin.hp(), hero.hp())).containsExactly(HP - BLAST / 2, HP - 2 * BLAST);
        assertThat(skirmish.of(CaughtFriends.class)).hasSize(1);
    }

    // ---- the shape of a spell --------------------------------------------------------------------

    @Test
    void anAreaThatIsAimedFartherThanTheSpellReachesIsRefused() {
        SpellKind kind = SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, 5), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                .over(new Area.Sphere(20, 120));
        assertThatThrownBy(() -> new Spell("odd", "Odd", 1, Spell.CastingTime.ACTION, 60, false, kind))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("Odd has a range of 60 and an area that is aimed at 120");
        assertThat(new Spell("bolt", "Bolt", 1, Spell.CastingTime.ACTION, 60, false,
                SpellKind.AttackDamage.of((slot, level) -> Dice.of(0, 1, 5), DamageType.FIRE)).area()).isNull();
    }
}
