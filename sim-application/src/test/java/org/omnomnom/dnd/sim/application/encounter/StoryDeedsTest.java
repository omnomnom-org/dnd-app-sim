package org.omnomnom.dnd.sim.application.encounter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.FIRST;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.LAST;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.SECOND;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.THIRD;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.book;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.foe;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.hero;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.hit;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.inTurn;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.play;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.spec;
import static org.omnomnom.dnd.sim.application.encounter.StoryBookTest.strike;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackKind;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Encounter;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.Limits;
import org.omnomnom.dnd.sim.domain.combat.Mastery;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SpellMark;
import org.omnomnom.dnd.sim.domain.combat.StrikeBack;
import org.omnomnom.dnd.sim.domain.combat.TurnApi;
import org.omnomnom.dnd.sim.domain.combat.TurnPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.event.EventSink;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.DivineSmiteFeature;
import org.omnomnom.dnd.sim.domain.content.feature.EnsnaringStrikeFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.WildShapeFeature;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Route;

/**
 * The links and deeds of a {@link Story}, and its Hit Points round by round, from fights laid out by hand as those of
 * {@link StoryBookTest} are, with damage that is a fixed number wherever a spell or an ability allows it.
 */
class StoryDeedsTest {

    private static final String HERO = "hero";
    private static final String FRIEND = "hero-2";
    private static final String FOE = "foe";

    private static Spell spell(String name, int level, SpellKind kind) {
        return new Spell(name, name, level, Spell.CastingTime.ACTION, 60, false, kind);
    }

    /** Fire damage against a Dexterity save that a success avoids, this much at once. */
    private static SpellKind.SaveDamage fire(int damage) {
        return SpellKind.SaveDamage.of(Ability.DEX, (slot, level) -> Dice.of(0, 1, damage), DamageType.FIRE,
                SpellKind.OnSuccess.NONE);
    }

    private static SpellcastingSpec casting(Spell... spells) {
        return new SpellcastingSpec(Ability.INT, List.of(new SpellcastingSpec.Slot(1, 3)), List.of(), List.of(spells), false);
    }

    private static Combatant caster(String id, int x, int rank, Spell... spells) {
        return new Combatant(spec(id, Side.PARTY, 40, new Cell(x, 0), rank).spellcasting(casting(spells)).build());
    }

    /** A creature that fails every save it is asked for. */
    private static Combatant failing(String id, Side side, int hp, Cell at, int rank) {
        return new Combatant(spec(id, side, hp, at, rank)
                .saveBonuses(Map.of(Ability.DEX, -50, Ability.WIS, -50, Ability.STR, -50, Ability.CON, -50))
                .build());
    }

    private static Combatant target(int hp) {
        return failing(FOE, Side.ENEMY, hp, new Cell(0, 1), LAST);
    }

    private static Consumer<TurnApi> cast(Spell spell, String at) {
        return api -> api.enemies().stream().filter(c -> c.id().equals(at)).findFirst().ifPresent(c -> api.castSpell(spell, c));
    }

    private static SaveAction burst(String name, SaveAction.Cost cost, int damage) {
        return new SaveAction(name, cost, new Area.Emanation(10), Ability.CON, 15, Dice.of(0, 1, damage), DamageType.FIRE,
                List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, null);
    }

    private static CombatantSpec.Builder with(CombatantSpec.Builder spec, int rank, Feature... features) {
        Feature first = new Feature() {
            @Override
            public String id() {
                return "rank";
            }

            @Override
            public int initiativeBonus(Combatant self) {
                return rank;
            }
        };
        List<Feature> all = new ArrayList<>(List.of(features));
        all.addFirst(first);
        return spec.features(all.stream().map(FeatureFactory::shared).toList());
    }

    private static Story.Link link(Story story, String from, String to) {
        return story.links().stream().filter(l -> l.from().equals(from) && l.to().equals(to)).findFirst().orElseThrow();
    }

    private static Story.Deed deed(Story story, String by, String name) {
        return story.deeds().stream().filter(d -> d.by().equals(by) && d.name().equals(name)).findFirst().orElseThrow();
    }

    // ---- one link, one deed --------------------------------------------------------------------

    @Test
    void aHitForSevenIsSevenOnOneLinkAndOnOneDeedThatIsNotBig() {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, strike(FOE, 7)), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(book.story().links()).containsExactly(new Story.Link(HERO, FOE, 7, 0, 0, 0, 0, 0));
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(HERO, "Blow", 1, 7, false));
    }

    @Test
    void aSwingThatMissesIsAUseWithNoDamageAndNoLink() {
        StoryBook book = book(HERO, FOE);
        Combatant armored = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST).ac(100).build());
        play(book, 1, Map.of(HERO, strike(FOE, 7)), hero(HERO, 40, 0, FIRST), armored);
        assertThat(book.story().links()).isEmpty();
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(HERO, "Blow", 1, 0, false));
    }

    @Test
    void anAbilityThatHurtsThreeIsOneUseAndBig() {
        StoryBook book = book(HERO, FRIEND, "hero-3", FOE);
        SaveAction breath = burst("Breath", SaveAction.Cost.ACTION, 6);
        Combatant dragon = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(1, 1), FIRST).saveActions(List.of(breath)).build());
        play(book, 1, Map.of(FOE, api -> api.useSaveAction(breath, new Cell(1, 1))),
                failing(HERO, Side.PARTY, 40, new Cell(0, 0), LAST), failing(FRIEND, Side.PARTY, 40, new Cell(1, 0), LAST),
                failing("hero-3", Side.PARTY, 40, new Cell(2, 0), LAST), dragon);
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(FOE, "Breath", 1, 18, true));
        assertThat(book.story().links()).extracting(Story.Link::from, Story.Link::to, Story.Link::damage)
                .containsExactly(
                        tuple(FOE, HERO, 6), tuple(FOE, FRIEND, 6),
                        tuple(FOE, "hero-3", 6));
    }

    @Test
    void whatAnAbilityDoesToItsOwnSideIsALinkAndPartOfTheDeed() {
        StoryBook book = book(HERO, FOE, "imp");
        SaveAction breath = burst("Breath", SaveAction.Cost.ACTION, 6);
        Combatant dragon = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(1, 1), FIRST).saveActions(List.of(breath)).build());
        play(book, 1, Map.of(FOE, api -> api.useSaveAction(breath, new Cell(1, 1))),
                failing(HERO, Side.PARTY, 40, new Cell(0, 0), LAST), dragon,
                failing("imp", Side.ENEMY, 40, new Cell(2, 1), LAST));
        assertThat(link(book.story(), FOE, "imp").damage()).isEqualTo(6);
        assertThat(deed(book.story(), FOE, "Breath")).extracting(Story.Deed::uses, Story.Deed::damage).containsExactly(1, 12);
    }

    // ---- damage that comes later, and extra damage ---------------------------------------------

    @Test
    void aSpellThatBurnsNextRoundIsOneCastingAndBothRoundsAreItsDamage() {
        Spell arrow = spell("Acid Arrow", 1, fire(8).dealingLater(Dice.of(0, 1, 3), DamageType.FIRE));
        StoryBook book = book(HERO, FOE);
        play(book, 2, Map.of(HERO, inTurn(cast(arrow, FOE))), caster(HERO, 0, FIRST, arrow), target(100));
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(HERO, "Acid Arrow", 1, 11, true));
        assertThat(link(book.story(), HERO, FOE).damage()).isEqualTo(11);
    }

    @Test
    void whatAWeaponsWoundCostsLaterDoesNotMakeItsDeedBig() {
        Rider wound = new Rider(Set.of(), Rider.Until.OPEN, null,
                Limits.NONE.withOngoing(new Limits.Ongoing(Dice.of(0, 1, 3), DamageType.PIERCING, null)), null, false);
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 20, Dice.of(0, 1, 5), DamageType.PIERCING)
                .reachFt(5)
                .onHit(wound)
                .build();
        StoryBook book = book(HERO, FOE);
        Combatant foe = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(1, 0), FIRST).attacks(List.of(bite)).build());
        Combatant struck = hero(HERO, 40, 0, LAST);
        play(book, 1, Map.of(FOE, inTurn(api -> api.attack(struck, bite))), struck, foe);
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(FOE, "Bite", 1, 8, false));
    }

    @Test
    void aCantripIsNotBig() {
        Spell spark = spell("Spark", 0, fire(4));
        StoryBook book = book(HERO, FOE);
        Combatant mage = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST)
                .spellcasting(new SpellcastingSpec(Ability.INT, List.of(), List.of(spark), List.of(), false))
                .build());
        play(book, 1, Map.of(HERO, inTurn(cast(spark, FOE))), mage, target(100));
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(HERO, "Spark", 1, 4, false));
    }

    @Test
    void groundThatHurtsGoesToTheSpellThatLaidIt() {
        Spell spikes = spell("Spikes", 1,
                new SpellKind.HurtfulGround(new Area.Sphere(10, 60), Dice.of(0, 1, 2), DamageType.PIERCING, 10));
        StoryBook book = book(HERO, FOE);
        Consumer<TurnApi> walk = api -> api.move(new Route(List.of(new Cell(6, 1), new Cell(5, 1), new Cell(4, 1))));
        play(book, 1, Map.of(HERO, inTurn(api -> api.castSpellAt(spikes, new Cell(5, 1), null, false)), FOE, walk::accept),
                caster(HERO, 0, FIRST, spikes), failing(FOE, Side.ENEMY, 100, new Cell(6, 1), LAST));
        assertThat(deed(book.story(), HERO, "Spikes").damage()).isEqualTo(link(book.story(), HERO, FOE).damage()).isPositive();
    }

    private static Combatant paladin(Feature feature, ResourceSpec resource, CombatantSpec.Builder spec) {
        return new Combatant(with(spec.resources(List.of(resource)), FIRST, feature).build());
    }

    private static Story smite(int foeHp, Map<DamageType, DamageResponse> responses) {
        StoryBook book = book(HERO, FOE);
        Combatant smiter = paladin(new DivineSmiteFeature(), new ResourceSpec(ResourceIds.FREE_DIVINE_SMITE, 1, null, null),
                spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST));
        Combatant struck = new Combatant(spec(FOE, Side.ENEMY, foeHp, new Cell(0, 1), LAST).damageResponses(responses).build());
        play(book, 1, Map.of(HERO, strike(FOE, 7)), smiter, struck);
        return book.story();
    }

    @Test
    void aDivineSmiteHasItsOwnDiceAndTheWeaponKeepsItsOwn() {
        Story story = smite(100, Map.of());
        assertThat(deed(story, HERO, "Blow")).isEqualTo(new Story.Deed(HERO, "Blow", 1, 7, false));
        Story.Deed smite = deed(story, HERO, "Divine Smite");
        assertThat(smite).extracting(Story.Deed::uses, Story.Deed::big).containsExactly(1, true);
        assertThat(smite.damage()).isBetween(2, 16).isEqualTo(link(story, HERO, FOE).damage() - 7);
    }

    @Test
    void aSmiteTakesItsShareAfterTheTargetsDefences() {
        Story whole = smite(100, Map.of());
        Story resisted = smite(100, Map.of(DamageType.RADIANT, DamageResponse.RESISTANT));
        assertThat(deed(resisted, HERO, "Divine Smite").damage()).isEqualTo(deed(whole, HERO, "Divine Smite").damage() / 2);
        assertThat(deed(resisted, HERO, "Blow").damage()).isEqualTo(7);
    }

    @Test
    void whatASmiteOverkillsIsSharedInProportion() {
        int rolled = deed(smite(100, Map.of()), HERO, "Divine Smite").damage();
        Story story = smite(5, Map.of());
        int share = 5 * rolled / (7 + rolled);
        assertThat(deed(story, HERO, "Divine Smite").damage()).isEqualTo(share);
        assertThat(deed(story, HERO, "Blow").damage()).isEqualTo(5 - share);
    }

    @Test
    void aSpellCastWithAHitIsAUseOfItsOwnAndHasWhatItDoesLater() {
        StoryBook book = book(HERO, FOE);
        Combatant ranger = new Combatant(with(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST).spellcasting(casting()), FIRST,
                new EnsnaringStrikeFeature()).build());
        play(book, 1, Map.of(HERO, strike(FOE, 7)), ranger, target(100));
        assertThat(deed(book.story(), HERO, "Blow").damage()).isEqualTo(7);
        Story.Deed snare = deed(book.story(), HERO, "Ensnaring Strike");
        assertThat(snare).extracting(Story.Deed::uses, Story.Deed::big).containsExactly(1, true);
        assertThat(snare.damage()).isPositive().isEqualTo(link(book.story(), HERO, FOE).damage() - 7);
    }

    @Test
    void aMonstersSpellIsOneUseHoweverOftenItRollsAndWhatItBurstsIntoIsItsOwn() {
        SaveAction burst = new SaveAction("Shard", SaveAction.Cost.NOTHING, new Area.Sphere(5, 60), Ability.CON, 15, Dice.of(0, 1, 2),
                DamageType.COLD, List.of(), false, false, new SaveAction.Usage.AtWill(), List.of(), null, SpellMark.at(1));
        AttackProfile shard = AttackProfile.builder("Shard", AttackKind.RANGED, 20, Dice.of(0, 1, 3), DamageType.PIERCING)
                .rangeFt(60)
                .casting(new AttackProfile.Casting(SpellMark.at(1), 3, false, burst))
                .build();
        StoryBook book = book(HERO, FOE);
        Combatant mage = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(4, 1), FIRST).attacks(List.of(shard)).build());
        Combatant struck = failing(HERO, Side.PARTY, 40, new Cell(0, 0), LAST);
        play(book, 1, Map.of(FOE, inTurn(api -> api.attack(struck, shard))), struck, mage);
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(FOE, "Shard", 1, 11, true));
    }

    @Test
    void theFurtherAttackOfACleaveIsAUseOfItsOwnUnderTheWeaponsName() {
        AttackProfile axe = mastered("Axe", 20, Mastery.CLEAVE);
        StoryBook book = book(HERO, "wolf-1", "wolf-2");
        Combatant hero = strong();
        Combatant first = new Combatant(spec("wolf-1", Side.ENEMY, 100, new Cell(1, 0), LAST).build());
        Combatant second = new Combatant(spec("wolf-2", Side.ENEMY, 100, new Cell(1, 1), LAST).build());
        play(book, 1, Map.of(HERO, inTurn(api -> api.attack(first, axe))), hero, first, second);
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(HERO, "Axe", 2, 10, false));
        assertThat(link(book.story(), HERO, "wolf").damage()).isEqualTo(10);
    }

    @Test
    void whatAGrazeTakesWithAMissIsTheDamageOfOneUseOfTheWeapon() {
        AttackProfile sword = mastered("Greatsword", -20, Mastery.GRAZE);
        StoryBook book = book(HERO, FOE);
        Combatant foe = target(100);
        play(book, 1, Map.of(HERO, inTurn(api -> api.attack(foe, sword))), strong(), foe);
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(HERO, "Greatsword", 1, 4, false));
        assertThat(link(book.story(), HERO, FOE).damage()).isEqualTo(4);
    }

    /** A hero whose Strength gives +4, which is what Graze deals and what the further attack of a Cleave does without. */
    private static Combatant strong() {
        return new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST)
                .abilities(AbilityScores.of(18, 10, 10, 10, 10, 10))
                .build());
    }

    /** A melee weapon that does 7, with this mastery property. */
    private static AttackProfile mastered(String name, int toHit, Mastery mastery) {
        return AttackProfile.builder(name, AttackKind.MELEE, toHit, Dice.of(0, 1, 7), DamageType.SLASHING)
                .wielding(new AttackProfile.Wielding(Ability.STR, AttackProfile.Hold.IN_HAND, null, 0, mastery, Set.of()))
                .reachFt(5)
                .build();
    }

    // ---- outside one's own turn ----------------------------------------------------------------

    @Test
    void anOpportunityAttackIsAUseOfTheWeapon() {
        AttackProfile bite = AttackProfile.builder("Bite", AttackKind.MELEE, 20, Dice.of(0, 1, 4), DamageType.PIERCING)
                .reachFt(5)
                .build();
        StoryBook book = book(HERO, FOE);
        Combatant biter = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST).attacks(List.of(bite)).build());
        play(book, 1, Map.of(HERO, api -> api.move(new Route(List.of(new Cell(0, 0), new Cell(1, 0), new Cell(2, 0))))),
                hero(HERO, 40, 0, FIRST), biter);
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(FOE, "Bite", 1, 4, false));
    }

    @Test
    void aLegendaryActionIsAUseOfItsAttack() {
        StoryBook book = book(HERO, FOE);
        Combatant boss = new Combatant(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST)
                .legendaryActions(1)
                .legendaryOptions(List.of(new LegendaryOption("Pounce", List.of(hit(3)), 0, false)))
                .build());
        play(book, 1, Map.of(), hero(HERO, 40, 0, FIRST), boss);
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(FOE, "Blow", 1, 3, false));
    }

    @Test
    void whatStrikesBackIsAUseAndBig() {
        Feature thorns = new Feature() {
            @Override
            public String id() {
                return "thorns";
            }

            @Override
            public Optional<StrikeBack> strikesBack(Combatant self, Combatant source, int distanceFt) {
                return Optional.of(StrikeBack.unsaved("Thorns", Dice.of(0, 1, 3), DamageType.FIRE));
            }
        };
        StoryBook book = book(HERO, FOE);
        Combatant thorny = new Combatant(with(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST), LAST, thorns).build());
        play(book, 1, Map.of(HERO, strike(FOE, 7)), hero(HERO, 40, 0, FIRST), thorny);
        assertThat(deed(book.story(), FOE, "Thorns")).isEqualTo(new Story.Deed(FOE, "Thorns", 1, 3, true));
        assertThat(deed(book.story(), HERO, "Blow").damage()).isEqualTo(7);
    }

    private static Feature bursting(SaveAction atDeath) {
        return new Feature() {
            @Override
            public String id() {
                return "bursting";
            }

            @Override
            public Optional<SaveAction> onDeath() {
                return Optional.of(atDeath);
            }
        };
    }

    private static Feature reeking(SaveAction aura) {
        return new Feature() {
            @Override
            public String id() {
                return "reeking";
            }

            @Override
            public Optional<SaveAction> aura(Combatant self) {
                return Optional.of(aura);
            }
        };
    }

    @Test
    void aBurstAtDeathIsAUseOfItsOwnBesideTheBlowThatKilled() {
        StoryBook book = book(HERO, FOE);
        Feature burst = bursting(burst("Death Burst", SaveAction.Cost.NOTHING, 3));
        Combatant mephit = new Combatant(with(spec(FOE, Side.ENEMY, 5, new Cell(0, 1), LAST).diesAtZero(true), LAST, burst).build());
        play(book, 1, Map.of(HERO, strike(FOE, 7)), failing(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST), mephit);
        assertThat(book.story().deeds()).containsExactly(
                new Story.Deed(HERO, "Blow", 1, 5, false), new Story.Deed(FOE, "Death Burst", 1, 3, true));
    }

    @Test
    void anAuraIsNoUseButWhatItHurtsHasItsName() {
        StoryBook book = book(HERO, FOE);
        Feature aura = reeking(burst("Fire Aura", SaveAction.Cost.NOTHING, 3));
        Combatant demon = new Combatant(with(spec(FOE, Side.ENEMY, 100, new Cell(0, 1), LAST), LAST, aura).build());
        play(book, 2, Map.of(), failing(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST), demon);
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(FOE, "Fire Aura", 0, 6, true));
    }

    // ---- healing and other uses ----------------------------------------------------------------

    @Test
    void aHealFromZeroIsHealingAndARaiseAndAUseWithoutDamage() {
        StoryBook book = book(HERO, FRIEND, FOE);
        Combatant healer = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), SECOND)
                .resources(List.of(new ResourceSpec(ResourceIds.LAY_ON_HANDS, 20, null, null)))
                .build());
        Consumer<TurnApi> mend = api -> api.allAllies().stream()
                .filter(c -> c.id().equals(FRIEND))
                .findFirst()
                .ifPresent(api::layOnHands);
        play(book, 1, Map.of(FOE, strike(FRIEND, 9), HERO, inTurn(mend)),
                healer, hero(FRIEND, 5, 1, THIRD), foe(FOE, 100, 0, FIRST));
        assertThat(link(book.story(), HERO, FRIEND)).isEqualTo(new Story.Link(HERO, FRIEND, 0, 0, 0, 5, 1, 0));
        assertThat(deed(book.story(), HERO, "Lay on Hands")).isEqualTo(new Story.Deed(HERO, "Lay on Hands", 1, 0, true));
    }

    @Test
    void aHealOfOneThatStandsRaisesNobodyAndOneThatGivesNothingBackIsNoLink() {
        StoryBook book = book(HERO, FOE);
        StoryWatch watch = book.open(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)), EventSink.NOOP);
        watch.healed(HERO, HERO, 4, false);
        watch.healed(FOE, HERO, 0, true);
        book.close(watch, List.of(), new Encounter.RunResult(1, null));
        assertThat(book.story().links()).containsExactly(new Story.Link(HERO, HERO, 0, 0, 0, 4, 0, 0));
    }

    @Test
    void rageAndWildShapeAreDeeds() {
        StoryBook book = book(HERO, FRIEND, FOE);
        Combatant barbarian = paladin(new RageFeature(2, false), new ResourceSpec(ResourceIds.RAGE, 1, null, null),
                spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST));
        CombatantSpec beast = spec("wolf", Side.PARTY, 11, new Cell(1, 0), LAST).attacks(List.of(hit(2))).build();
        Combatant druid = paladin(new WildShapeFeature(beast, 5), new ResourceSpec(ResourceIds.WILD_SHAPE, 1, null, null),
                spec(FRIEND, Side.PARTY, 40, new Cell(1, 0), SECOND));
        play(book, 1, Map.of(HERO, TurnApi::startLastingFeature, FRIEND, TurnApi::takeForm),
                barbarian, druid, foe(FOE, 100, 0, LAST));
        assertThat(book.story().deeds()).containsExactly(
                new Story.Deed(HERO, "Rage", 1, 0, true), new Story.Deed(FRIEND, "Wild Shape", 1, 0, true));
    }

    @Test
    void wildShapeCountsOnlyWhenItHappens() {
        StoryBook book = book(HERO, FOE);
        CombatantSpec beast = spec("wolf", Side.PARTY, 11, new Cell(0, 0), LAST).attacks(List.of(hit(2))).build();
        Combatant druid = paladin(new WildShapeFeature(beast, 5), new ResourceSpec(ResourceIds.WILD_SHAPE, 1, null, null),
                spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST));
        // Asked for in each of three turns, with one use to spend.
        play(book, 3, Map.of(HERO, TurnApi::takeForm), druid, foe(FOE, 100, 0, LAST));
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(HERO, "Wild Shape", 1, 0, true));
    }

    @Test
    void aSecondWindIsABigDeedUsedOnceEachTimeAndItsHealingALinkToOneself() {
        StoryBook book = book(HERO, FOE);
        Combatant fighter = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), SECOND)
                .resources(List.of(new ResourceSpec(ResourceIds.SECOND_WIND, 2, null, null)))
                .build());
        // Struck for 6 before each of three turns, which the least a Second Wind of level 5 gives makes good: two uses.
        play(book, 3, Map.of(FOE, strike(HERO, 6), HERO, TurnApi::secondWind), fighter, foe(FOE, 100, 0, FIRST));
        assertThat(book.story().deeds()).filteredOn(d -> d.by().equals(HERO))
                .containsExactly(new Story.Deed(HERO, "Second Wind", 2, 0, true));
        assertThat(link(book.story(), HERO, HERO)).isEqualTo(new Story.Link(HERO, HERO, 0, 0, 0, 12, 0, 0));
    }

    @Test
    void anActionSurgeIsABigDeedAndItsAttacksCountUnderTheWeapon() {
        StoryBook book = book(HERO, FOE);
        Combatant fighter = new Combatant(spec(HERO, Side.PARTY, 40, new Cell(0, 0), FIRST)
                .resources(List.of(new ResourceSpec(ResourceIds.ACTION_SURGE, 1, null, null)))
                .build());
        TurnPolicy surging = api -> {
            strike(FOE, 7).act(api);
            if (api.actionSurge()) {
                strike(FOE, 7).act(api);
            }
        };
        play(book, 2, Map.of(HERO, surging), fighter, foe(FOE, 100, 0, LAST));
        assertThat(book.story().deeds()).containsExactly(
                new Story.Deed(HERO, "Action Surge", 1, 0, true), new Story.Deed(HERO, "Blow", 3, 21, false));
    }

    @Test
    void aDashIsADeedAndNotABigOne() {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, TurnApi::dash), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(HERO, "Dash", 1, 0, false));
    }

    // ---- order ---------------------------------------------------------------------------------

    /** The names of the nodes run against the alphabet here, and no deed is done in the order of its name. */
    @Test
    void linksGoInTheOrderOfTheNodesAndTheDeedsOfANodeThenByName() {
        String zombie = "zombie";
        String mage = "mage";
        String ape = "ape";
        StoryBook book = book(zombie, mage, ape);
        StoryWatch watch = book.open(
                List.of(hero(zombie, 40, 0, FIRST), foe(mage, 40, 0, SECOND), foe(ape, 40, 1, LAST)), EventSink.NOOP);
        takes(watch, ape, zombie, "Rock");
        takes(watch, mage, zombie, "Bolt");
        takes(watch, zombie, ape, "Tail");
        takes(watch, zombie, mage, "Claw");
        takes(watch, zombie, ape, "Bite");
        takes(watch, zombie, mage, "Slam");
        takes(watch, zombie, ape, "Gore");
        takes(watch, zombie, mage, "Rend");
        takes(watch, zombie, ape, "Wing");
        book.close(watch, List.of(), new Encounter.RunResult(1, null));
        assertThat(book.story().links())
                .extracting(Story.Link::from, Story.Link::to)
                .containsExactly(tuple(zombie, mage), tuple(zombie, ape), tuple(mage, zombie), tuple(ape, zombie));
        assertThat(book.story().deeds())
                .extracting(Story.Deed::by, Story.Deed::name)
                .containsExactly(
                        tuple(zombie, "Bite"), tuple(zombie, "Claw"), tuple(zombie, "Gore"), tuple(zombie, "Rend"),
                        tuple(zombie, "Slam"), tuple(zombie, "Tail"), tuple(zombie, "Wing"), tuple(mage, "Bolt"),
                        tuple(ape, "Rock"));
    }

    /** The watch hears that {@code by} takes a Hit Point from {@code from} with this deed. */
    private static void takes(StoryWatch watch, String by, String from, String deed) {
        watch.deedBegins(by, deed, false);
        watch.hurt(by, from, 1, false, false);
        watch.deedEnds();
    }

    // ---- turns taken ---------------------------------------------------------------------------

    private static final Spell HOLD = spell("Hold", 1,
            new SpellKind.Control(Ability.WIS, Condition.PARALYZED, 3, false, null, null, null));

    @Test
    void aTurnThatASpellTakesGoesToItsCaster() {
        StoryBook book = book(HERO, FOE);
        play(book, 1, Map.of(HERO, inTurn(cast(HOLD, FOE))), caster(HERO, 0, FIRST, HOLD), target(100));
        assertThat(book.story().links()).containsExactly(new Story.Link(HERO, FOE, 0, 0, 0, 0, 0, 1));
        assertThat(book.story().nodes().get(FOE).lost()).isEqualTo(1);
    }

    @Test
    void aTurnThatTwoHoldDownIsOneTurnAndGoesToTheOlderHold() {
        StoryBook book = book(HERO, FRIEND, FOE);
        play(book, 1, Map.of(HERO, inTurn(cast(HOLD, FOE)), FRIEND, inTurn(cast(HOLD, FOE))),
                caster(HERO, 0, SECOND, HOLD), caster(FRIEND, 1, FIRST, HOLD), target(100));
        assertThat(book.story().links()).containsExactly(new Story.Link(FRIEND, FOE, 0, 0, 0, 0, 0, 1));
        assertThat(book.story().nodes().get(FOE).lost()).isEqualTo(1);
    }

    @Test
    void aHoldHeardOfATurnThatIsNotLostTakesNothing() {
        StoryBook book = book(HERO, FOE);
        StoryWatch watch = book.open(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)), EventSink.NOOP);
        watch.turnCame(FOE, StoryWatch.TurnFate.DOWN);
        watch.accept(new CombatEvent.ControlDenied(FOE, HERO));
        watch.turnCame(FOE, StoryWatch.TurnFate.LOST);
        watch.accept(new CombatEvent.ControlDenied(HERO, FOE));
        book.close(watch, List.of(), new Encounter.RunResult(1, null));
        assertThat(book.story().links()).isEmpty();
    }

    // ---- killing -------------------------------------------------------------------------------

    @Test
    void aBlowThatKillsOutrightCountsToZeroAndAsAKill() {
        StoryBook book = book(HERO, FRIEND, FOE);
        play(book, 1, Map.of(FOE, strike(FRIEND, 50)), hero(HERO, 40, 1, LAST), hero(FRIEND, 5, 0, SECOND),
                foe(FOE, 100, 0, FIRST));
        assertThat(link(book.story(), FOE, FRIEND)).isEqualTo(new Story.Link(FOE, FRIEND, 5, 1, 1, 0, 0, 0));
        assertThat(book.story().nodes().get(FOE).broughtDown()).isEqualTo(1);
    }

    @Test
    void aBlowThatKillsTheFallenIsAKillWithoutASecondToZero() {
        StoryBook book = book(HERO, FOE);
        StoryWatch watch = book.open(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)), EventSink.NOOP);
        watch.hurt(FOE, HERO, 0, false, true);
        book.close(watch, List.of(), new Encounter.RunResult(1, null));
        assertThat(book.story().links()).containsExactly(new Story.Link(FOE, HERO, 0, 0, 1, 0, 0, 0));
        assertThat(book.story().deeds()).isEmpty();
    }

    @Test
    void damageOfNoDeedHasANameOfItsOwn() {
        StoryBook book = book(HERO, FOE);
        StoryWatch watch = book.open(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)), EventSink.NOOP);
        watch.hurt(HERO, FOE, 3, false, false);
        watch.deedBegins(FOE, "Bite", false);
        watch.hurt(HERO, FOE, 2, false, false);
        watch.deedEnds();
        book.close(watch, List.of(), new Encounter.RunResult(1, null));
        assertThat(book.story().deeds()).containsExactly(new Story.Deed(HERO, "Other damage", 0, 5, false));
    }

    @Test
    void aDeedHasTheDamageWhileItIsUnderWayAlsoAfterAnotherInsideIt() {
        StoryBook book = book(HERO, FOE);
        StoryWatch watch = book.open(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)), EventSink.NOOP);
        watch.deedBegins(HERO, "Blow", false);
        watch.deedBegins(FOE, "Thorns", true);
        watch.hurt(FOE, HERO, 1, false, false);
        watch.deedEnds();
        watch.hurt(HERO, FOE, 2, false, false);
        watch.deedEnds();
        watch.hurt(HERO, FOE, 4, false, false);
        book.close(watch, List.of(), new Encounter.RunResult(1, null));
        assertThat(book.story().deeds()).containsExactly(
                new Story.Deed(HERO, "Blow", 0, 2, false), new Story.Deed(HERO, "Other damage", 0, 4, false),
                new Story.Deed(FOE, "Thorns", 0, 1, true));
    }

    @Test
    void aShareIsOfTheNextDamageAlone() {
        StoryBook book = book(HERO, FOE);
        StoryWatch watch = book.open(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)), EventSink.NOOP);
        watch.deedBegins(HERO, "Blow", false);
        watch.deedShares("Smite", 1, 2);
        watch.hurt(HERO, FOE, 10, false, false);
        watch.hurt(HERO, FOE, 4, false, false);
        watch.deedEnds();
        book.close(watch, List.of(), new Encounter.RunResult(1, null));
        assertThat(book.story().deeds()).containsExactly(
                new Story.Deed(HERO, "Blow", 0, 9, false), new Story.Deed(HERO, "Smite", 0, 5, false));
    }

    @Test
    void whatTakesNoHitPointsIsNoDamageOfAnyDeed() {
        StoryBook book = book(HERO, FOE);
        StoryWatch watch = book.open(List.of(hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST)), EventSink.NOOP);
        watch.hurt(HERO, FOE, 0, false, false);
        book.close(watch, List.of(), new Encounter.RunResult(1, null));
        assertThat(book.story().deeds()).isEmpty();
        assertThat(book.story().links()).isEmpty();
    }

    // ---- Hit Points by round -------------------------------------------------------------------

    @Test
    void theHitPointsOfBothSidesAreThoseAtTheStartAndAtTheEndOfEachRound() {
        StoryBook book = book(HERO, FOE);
        play(book, 2, Map.of(FOE, strike(HERO, 7)), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        Story.Hp hp = book.story().hp();
        assertThat(hp.hpMax()).isEqualTo(new Story.HpMax(40, 100));
        assertThat(hp.undecided()).isEqualTo(new Story.Course(1, List.of(40, 33, 26), List.of(100, 100, 100)));
        assertThat(hp.won()).isEqualTo(new Story.Course(0, List.of(), List.of()));
        assertThat(hp.lost()).isEqualTo(new Story.Course(0, List.of(), List.of()));
    }

    @Test
    void aCreatureThatIsDownHasNoneAndAWonFightIsNotAmongTheLost() {
        StoryBook book = book(HERO, FOE);
        play(book, 3, Map.of(FOE, strike(HERO, 9)), hero(HERO, 5, 0, LAST), foe(FOE, 100, 0, FIRST));
        play(book, 3, Map.of(HERO, strike(FOE, 200)), hero(HERO, 5, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(book.story().hp().lost()).isEqualTo(new Story.Course(1, List.of(5, 0), List.of(100, 100)));
        assertThat(book.story().hp().won()).isEqualTo(new Story.Course(1, List.of(5, 5), List.of(100, 0)));
    }

    @Test
    void aFightThatIsOverKeepsWhatItEndedWithWhicheverComesFirst() {
        for (boolean longFirst : new boolean[] {true, false}) {
            StoryBook book = book(HERO, FOE);
            Runnable longer = () -> play(book, 3, Map.of(FOE, strike(HERO, 7)), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
            Runnable shorter = () -> play(book, 1, Map.of(HERO, strike(FOE, 4)), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
            (longFirst ? longer : shorter).run();
            (longFirst ? shorter : longer).run();
            assertThat(book.story().hp().undecided())
                    .isEqualTo(new Story.Course(2, List.of(80, 73, 66, 59), List.of(200, 196, 196, 196)));
        }
    }

    @Test
    void theRoundsAfterTheTwelfthAreLeftOut() {
        StoryBook book = book(HERO, FOE);
        play(book, 15, Map.of(FOE, strike(HERO, 1)), hero(HERO, 40, 0, FIRST), foe(FOE, 100, 0, LAST));
        assertThat(book.story().hp().undecided().party()).hasSize(13).startsWith(40, 39).endsWith(29, 28);
    }
}
