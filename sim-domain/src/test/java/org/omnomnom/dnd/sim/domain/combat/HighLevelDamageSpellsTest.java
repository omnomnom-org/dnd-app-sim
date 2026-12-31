package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.DamageScaling;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.EvasionFeature;
import org.omnomnom.dnd.sim.domain.content.feature.IndomitableFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SculptSpellsFeature;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;

/**
 * What the damage spells of level 4 and up do beyond one kind of damage at once: a second kind, damage at the end of the next turn,
 * further targets, and a creature type that fails without a roll. Spells of a fixed damage tell the engine's part; where a rule is one
 * of a single spell, it is the catalog's.
 */
class HighLevelDamageSpellsTest {

    private static final Grid OPEN = Grid.open(30, 12);
    private static final int HP = 200;
    private static final int SPEED = 30;
    private static final int ALWAYS = 60;
    private static final int NEVER = -60;

    private static final Spell TWO_KINDS = sphere("flame", 5,
            SpellKind.SaveDamage.of(Ability.DEX, fixed(20), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                    .alsoDealing(fixed(12), DamageType.RADIANT));
    private static final Spell LATER = new Spell("acid", "Acid", 4, Spell.CastingTime.ACTION, 150, false,
            SpellKind.SaveDamage.of(Ability.DEX, fixed(20), DamageType.ACID, SpellKind.OnSuccess.HALF)
                    .dealingLater(Dice.of(0, 1, 9), DamageType.ACID));

    private static final Spell LATER_AROUND = sphere("cloud", 4,
            SpellKind.SaveDamage.of(Ability.DEX, fixed(20), DamageType.ACID, SpellKind.OnSuccess.HALF)
                    .dealingLater(Dice.of(0, 1, 9), DamageType.ACID));

    private static DamageScaling fixed(int damage) {
        return (slot, level) -> Dice.of(0, 1, damage);
    }

    private static Spell sphere(String id, int level, SpellKind.SaveDamage kind) {
        return new Spell(id, id, level, Spell.CastingTime.ACTION, 150, false, kind.over(new Area.Sphere(20, 150)));
    }

    private static Combatant mage(Cell at, Spell... spells) {
        return new Combatant(Skirmish.spec("mage", Side.PARTY, HP, at).spellcasting(new SpellcastingSpec(
                Ability.INT,
                List.of(new SpellcastingSpec.Slot(4, 1), new SpellcastingSpec.Slot(5, 1), new SpellcastingSpec.Slot(6, 1),
                        new SpellcastingSpec.Slot(7, 1)),
                List.of(), List.of(spells), false)).build());
    }

    private static CombatantSpec.Builder foeSpec(String id, Cell at, int save) {
        return Skirmish.spec(id, Side.ENEMY, HP, at).saveBonuses(Map.of(Ability.DEX, save, Ability.CON, save));
    }

    private static Combatant foe(String id, Cell at, int save) {
        return new Combatant(foeSpec(id, at, save).build());
    }

    private static int lost(Combatant c) {
        return HP - c.hp();
    }

    // ---- two kinds of damage ----------------------------------------------------------------------

    /** Each kind is halved by the save and then meets the creature's defenses against it, and against it alone. */
    @ParameterizedTest
    @CsvSource({"RESISTANT, -60, 22", "RESISTANT, 60, 11", "IMMUNE, -60, 12", "IMMUNE, 60, 6"})
    void eachKindMeetsItsOwnDefense(DamageResponse response, int save, int taken) {
        Combatant mage = mage(at(2, 5), TWO_KINDS);
        Combatant devil = new Combatant(foeSpec("devil", at(15, 5), save).damageResponses(Map.of(DamageType.FIRE, response)).build());
        Skirmish.on(OPEN, mage, devil).turnOf(mage, SPEED).castSpell(TWO_KINDS, devil);
        assertThat(lost(devil)).isEqualTo(taken);
    }

    /** A creature saves once against both kinds: whoever saves takes half of each. */
    @Test
    void oneSaveDecidesBothKinds() {
        Combatant mage = mage(at(2, 5), TWO_KINDS);
        Combatant quick = foe("quick", at(15, 5), ALWAYS);
        Combatant slow = foe("slow", at(16, 5), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, mage, quick, slow);
        skirmish.turnOf(mage, SPEED).castSpell(TWO_KINDS, slow);
        assertThat(List.of(lost(quick), lost(slow))).containsExactly(16, 32);
    }

    /** What weakens the caster comes off the damage roll once, not off each kind of it. */
    @Test
    void whatWeakensTheCasterComesOffOnce() {
        Combatant mage = mage(at(2, 5), TWO_KINDS);
        Combatant ogre = foe("ogre", at(15, 5), NEVER);
        Skirmish skirmish = Skirmish.on(OPEN, mage, ogre);
        mage.effects().apply(EffectSpec.of("ogre", "Weakening", Ending.endOfTurnOf("mage"))
                .limiting(Limits.NONE.withPenalties(new Limits.Penalties(0, null, false, false, Dice.of(0, 1, 3)))), 0);
        skirmish.turnOf(mage, SPEED).castSpell(TWO_KINDS, ogre);
        assertThat(lost(ogre)).isEqualTo(29);
    }

    /** The dice of both kinds are rolled once for everybody: two creatures that both fail take the same. */
    @Test
    void bothKindsAreRolledOnceForEverybody() {
        Combatant mage = mage(at(2, 5), SpellCatalog.FLAME_STRIKE);
        Combatant one = foe("one", at(12, 5), NEVER);
        Combatant other = foe("other", at(13, 5), NEVER);
        Skirmish.on(OPEN, mage, one, other).turnOf(mage, SPEED).castSpell(SpellCatalog.FLAME_STRIKE, one);
        assertThat(lost(one)).isEqualTo(lost(other)).isBetween(10, 60);
    }

    // ---- damage at the end of the next turn -------------------------------------------------------

    private static List<CombatEvent> roundsAfterACast(Spell spell, Combatant mage, Combatant target, Combatant... others) {
        List<Combatant> all = new ArrayList<>(List.of(mage, target));
        all.addAll(List.of(others));
        List<CombatEvent> seen = new ArrayList<>();
        Map<String, TurnPolicy> policies = Map.of("mage", turn -> turn.castSpell(spell, target));
        Encounter.builder(OPEN, all, new LabeledRandom(3))
                .policyFor(c -> policies.getOrDefault(c.id(), TurnPolicy.IDLE)).sink(seen::add).build().run(4);
        return seen;
    }

    /** Failed: the damage of the cast, and the later damage once however many turns follow. */
    @Test
    void theLaterDamageComesOnceToWhoFails() {
        Combatant mage = mage(at(2, 5), LATER);
        Combatant ogre = foe("ogre", at(15, 5), NEVER);
        roundsAfterACast(LATER, mage, ogre);
        assertThat(lost(ogre)).isEqualTo(29);
    }

    @Test
    void theLaterDamageIsNotForWhoSaves() {
        Combatant mage = mage(at(2, 5), LATER);
        Combatant ogre = foe("ogre", at(15, 5), ALWAYS);
        roundsAfterACast(LATER, mage, ogre);
        assertThat(lost(ogre)).isEqualTo(10);
    }

    /** Evasion takes half of the later damage as of the damage at once. */
    @Test
    void evasionHalvesTheLaterDamageOfAFailure() {
        Combatant mage = mage(at(2, 5), LATER);
        Combatant rogue = new Combatant(foeSpec("rogue", at(15, 5), NEVER).features(List.of(EvasionFeature::new)).build());
        roundsAfterACast(LATER, mage, rogue);
        assertThat(lost(rogue)).isEqualTo(10 + 4);
    }

    /**
     * Whether a failed save is worth rolling again goes by all the damage it lets through: more than a quarter of the Hit Points left. That
     * is 20 now and 9 later, or 10 and 4 with Evasion.
     */
    @ParameterizedTest
    @CsvSource({"115, false, true", "117, false, false", "55, true, true", "57, true, false"})
    void theLaterDamageIsAtStakeInTheSave(int left, boolean evasion, boolean again) {
        Combatant mage = mage(at(2, 5), LATER);
        FeatureFactory indomitable = () -> new IndomitableFeature(17);
        Combatant hero = new Combatant(foeSpec("hero", at(15, 5), NEVER)
                .features(evasion ? List.of(indomitable, EvasionFeature::new) : List.of(indomitable))
                .resources(List.of(ResourceSpec.longRest(ResourceIds.INDOMITABLE, 1))).build());
        hero.setHp(left);
        Skirmish.on(OPEN, mage, hero).turnOf(mage, SPEED).castSpell(LATER, hero);
        assertThat(hero.resourceCount(ResourceIds.INDOMITABLE)).isEqualTo(again ? 0 : 1);
    }

    /** For a creature at 0 Hit Points it is a failed death save, whether the cast dropped it (20 left) or it lay there before. */
    @ParameterizedTest
    @CsvSource({"20, 1", "0, 2"})
    void theLaterDamageIsAFailedDeathSaveAtZeroHitPoints(int left, int failures) {
        Combatant mage = new Combatant(foeSpec("mage", at(2, 5), NEVER).spellcasting(new SpellcastingSpec(Ability.INT,
                List.of(new SpellcastingSpec.Slot(4, 1)), List.of(), List.of(LATER_AROUND), false)).build());
        Combatant hero = new Combatant(Skirmish.spec("hero", Side.PARTY, HP, at(15, 5)).saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        hero.setHp(left);
        Combatant standing = new Combatant(Skirmish.spec("standing", Side.PARTY, HP, at(17, 5)).build());
        assertThat(roundsAfterACast(LATER_AROUND, mage, standing, hero)).filteredOn(CombatEvent.DeathSave.failedByDamage("hero")::equals)
                .hasSize(failures);
    }

    /** The caster's own side burns on as the others do. */
    @Test
    void theLaterDamageComesToAFriendInTheAreaToo() {
        Combatant mage = mage(at(2, 5), LATER_AROUND);
        Combatant ogre = foe("ogre", at(15, 5), NEVER);
        Combatant friend = new Combatant(Skirmish.spec("friend", Side.PARTY, HP, at(16, 5)).saveBonuses(Map.of(Ability.DEX, NEVER)).build());
        roundsAfterACast(LATER_AROUND, mage, ogre, friend);
        assertThat(List.of(lost(ogre), lost(friend))).containsExactly(29, 29);
    }

    /** It is not dealt at once: it waits for the end of the target's turn. */
    @Test
    void theLaterDamageWaits() {
        Combatant mage = mage(at(2, 5), LATER);
        Combatant ogre = foe("ogre", at(15, 5), NEVER);
        Skirmish.on(OPEN, mage, ogre).turnOf(mage, SPEED).castSpell(LATER, ogre);
        assertThat(lost(ogre)).isEqualTo(20);
    }

    // ---- further targets --------------------------------------------------------------------------

    /** As many as the slot gives, in the order named, and nobody who is no opponent near the first one. */
    @ParameterizedTest
    @CsvSource({"6, 3", "7, 4"})
    void chainLightningGoesOnToAsManyAsTheSlotGives(int slot, int further) {
        Combatant mage = mage(at(2, 5), SpellCatalog.CHAIN_LIGHTNING);
        Combatant first = foe("first", at(12, 5), NEVER);
        Combatant beyond = foe("beyond", at(19, 5), NEVER); // 35 ft from the first
        Combatant friend = new Combatant(Skirmish.spec("friend", Side.PARTY, HP, at(13, 5)).build());
        List<Combatant> near = Stream.of(at(18, 5), at(12, 6), at(12, 7), at(12, 8), at(12, 9))
                .map(cell -> foe("near" + cell.x() + cell.y(), cell, NEVER)).toList();
        List<Combatant> named = new ArrayList<>(List.of(first, friend, beyond));
        near.forEach(c -> {
            named.add(c);
            named.add(c);
        });
        List<Combatant> all = new ArrayList<>(List.of(mage, first, beyond, friend));
        all.addAll(near);
        Skirmish.on(OPEN, all.toArray(Combatant[]::new)).turnOf(mage, SPEED).castSpell(SpellCatalog.CHAIN_LIGHTNING, first, slot, false, named);
        List<Combatant> hit = all.stream().filter(c -> lost(c) > 0).toList();
        List<Combatant> expected = new ArrayList<>(List.of(first));
        expected.addAll(near.subList(0, further));
        assertThat(hit).containsExactlyElementsOf(expected);
    }

    @Test
    void chainLightningNamingNobodyFurtherHitsItsTargetAlone() {
        Combatant mage = mage(at(2, 5), SpellCatalog.CHAIN_LIGHTNING);
        Combatant first = foe("first", at(12, 5), NEVER);
        Combatant near = foe("near", at(13, 5), NEVER);
        Skirmish.on(OPEN, mage, first, near).turnOf(mage, SPEED).castSpell(SpellCatalog.CHAIN_LIGHTNING, first);
        assertThat(List.of(lost(first) > 0, lost(near) > 0)).containsExactly(true, false);
    }

    @Test
    void aSpellWithAnAreaHasNoFurtherTargets() {
        SpellKind.SaveDamage area = SpellKind.SaveDamage.of(Ability.DEX, fixed(1), DamageType.FIRE, SpellKind.OnSuccess.HALF)
                .over(new Area.Sphere(20, 150));
        assertThatIllegalArgumentException().isThrownBy(() -> area.leapingTo(6, 3, 30));
    }

    // ---- the single spells ------------------------------------------------------------------------

    @Test
    void disintegrateDoesNothingToWhoSaves() {
        Combatant mage = mage(at(2, 5), SpellCatalog.DISINTEGRATE);
        Combatant ogre = foe("ogre", at(12, 5), ALWAYS);
        Skirmish.on(OPEN, mage, ogre).turnOf(mage, SPEED).castSpell(SpellCatalog.DISINTEGRATE, ogre);
        assertThat(ogre.hp()).isEqualTo(HP);
    }

    /** "A Plant creature automatically fails the save": whatever its bonus. Any other creature rolls. */
    @ParameterizedTest
    @CsvSource({"plant, false", "giant, true"})
    void aPlantFailsItsSaveAgainstBlight(String type, boolean saves) {
        Combatant mage = mage(at(2, 5), SpellCatalog.BLIGHT);
        Combatant target = new Combatant(foeSpec("target", at(6, 5), ALWAYS).creatureType(type).build());
        Skirmish skirmish = Skirmish.on(OPEN, mage, target);
        skirmish.turnOf(mage, SPEED).castSpell(SpellCatalog.BLIGHT, target);
        int rolled = skirmish.of(CombatEvent.SpellCast.class).getFirst().damage();
        Combatant other = new Combatant(foeSpec("target", at(6, 5), NEVER).creatureType("giant").build());
        Combatant again = mage(at(2, 5), SpellCatalog.BLIGHT);
        Skirmish.on(OPEN, again, other).turnOf(again, SPEED).castSpell(SpellCatalog.BLIGHT, other);
        assertThat(rolled).isEqualTo(saves ? lost(other) / 2 : lost(other));
    }

    /** An evoker's sheet names the Evocations up to level 3; the higher ones are sculpted by the same feature. */
    @ParameterizedTest
    @CsvSource({"fireball, 4", "vitriolic-sphere, 5", "ice-storm, 5", "cone-of-cold, 6", "flame-strike, 6", "fire-storm, 8",
        "meteor-swarm, 10", "sunburst, 9", "circle-of-death, 0"})
    void anEvokerSparesFriendsFromTheHigherEvocationsToo(String slug, int spared) {
        SculptSpellsFeature asAWizardHasIt = new SculptSpellsFeature(SpellCatalog.EVOCATIONS_WITH_AN_AREA);
        assertThat(asAWizardHasIt.spares(mage(at(2, 5)), SpellCatalog.byId(slug))).isEqualTo(spared);
    }
}
