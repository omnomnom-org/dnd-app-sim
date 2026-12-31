package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.omnomnom.dnd.sim.domain.combat.Skirmish.at;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.ai.TacticalPolicy;
import org.omnomnom.dnd.sim.domain.combat.event.CombatEvent;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.HeroChoices;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Grid;

/** A warlock's Mystic Arcanum: a spell cast once without a slot, at its own level, back after a Long Rest. */
class ArcanumCastTest {

    private static final Grid OPEN = Grid.open(40, 20);
    private static final Spell FINGER = SpellCatalog.FINGER_OF_DEATH;
    /** The level of a warlock's Pact Magic slots from level 9. */
    private static final int PACT_LEVEL = 5;
    private static final int PACT_SLOTS = 3;

    private static SqliteContentSource source;

    @BeforeAll
    static void load() {
        source = SqliteContentSource.open();
    }

    @AfterAll
    static void close() {
        source.close();
    }

    private static Combatant warlock(int level, String... arcanum) {
        ClassKit kit = ClassKit.load(source, "warlock", level)
                .with(new HeroChoices(null, new SpellPicks(null, null, null, List.of(arcanum))));
        return kit.caster("warlock", "warlock", Side.PARTY, at(2, 2), AbilityScores.allTens());
    }

    private static Combatant foe() {
        return new Combatant(Skirmish.spec("foe", Side.ENEMY, 2000, at(10, 2)).build());
    }

    private static List<String> casts(Skirmish skirmish) {
        return skirmish.of(CombatEvent.SpellCast.class).stream().map(CombatEvent.SpellCast::spell).toList();
    }

    @Test
    void theArcanumIsCastOnceAtItsOwnLevelAndCostsNoPactSlot() {
        Combatant warlock = warlock(13, FINGER.id());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, warlock, foe);

        assertThat(skirmish.turnOf(warlock, 30).castSpell(FINGER, foe)).isPresent();

        assertThat(skirmish.of(CombatEvent.SpellCast.class)).singleElement()
                .extracting(CombatEvent.SpellCast::slotLevel).isEqualTo(FINGER.level());
        assertThat(warlock.slotCount(PACT_LEVEL)).isEqualTo(PACT_SLOTS);
        assertThat(skirmish.turnOf(warlock, 30).castSpell(FINGER, foe)).as("a second time").isEmpty();
    }

    @Test
    void itIsNotBackAfterAShortRestOnlyAfterALongOne() {
        Combatant warlock = warlock(13, FINGER.id());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, warlock, foe);
        skirmish.turnOf(warlock, 30).castSpell(FINGER, foe);

        warlock.shortRest();

        assertThat(warlock.resourceCount(FINGER.id())).isZero();
        assertThat(skirmish.turnOf(warlock, 30).castSpell(FINGER, foe)).isEmpty();

        warlock.longRest();

        assertThat(skirmish.turnOf(warlock, 30).castSpell(FINGER, foe)).isPresent();
    }

    @Test
    void noSlotCastsItAgain() {
        Combatant warlock = warlock(13, FINGER.id());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, warlock, foe);
        skirmish.turnOf(warlock, 30).castSpell(FINGER, foe);

        assertThat(skirmish.turnOf(warlock, 30).castSpell(FINGER, foe, PACT_LEVEL, false)).isEmpty();
        assertThat(skirmish.turnOf(warlock, 30).castSpell(FINGER, foe, FINGER.level(), false)).isEmpty();
        assertThat(warlock.slotCount(PACT_LEVEL)).isEqualTo(PACT_SLOTS);
    }

    @Test
    void aWarlockWhoNamesNoneHasNone() {
        Combatant warlock = warlock(13);

        assertThat(warlock.spells()).isNotEmpty().extracting(Spell::id).doesNotContain(FINGER.id());
        assertThat(warlock.resourceCount(FINGER.id())).isZero();
    }

    /** The one spell slot a turn (the general rules) does not stand in the way of a cast that takes none. */
    @Test
    void theArcanumFollowsASpellThatTookTheTurnsSlot() {
        Combatant warlock = warlock(13, FINGER.id());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, warlock, foe);
        TurnApi turn = skirmish.turnOf(warlock, 30);

        assertThat(turn.castSpell(SpellCatalog.HEX, foe, PACT_LEVEL, false)).isPresent();
        assertThat(turn.castSpell(FINGER, foe)).isPresent();

        assertThat(casts(skirmish)).containsExactly(SpellCatalog.HEX.name(), FINGER.name());
    }

    @Test
    void theHeroTurnsToItOnItsOwnAndOnlyOnce() {
        Combatant warlock = warlock(13, FINGER.id());
        Combatant foe = foe();
        Skirmish skirmish = Skirmish.on(OPEN, warlock, foe);

        TacticalPolicy.DEFAULT.act(skirmish.turnOf(warlock, 30));
        TacticalPolicy.DEFAULT.act(skirmish.turnOf(warlock, 30));

        assertThat(casts(skirmish)).containsOnlyOnce(FINGER.name());
        assertThat(warlock.resourceCount(FINGER.id())).isZero();
    }

    /**
     * The foe takes no fire and no force and always saves, so Circle of Death deals half: worth a little more than the Hex
     * die on three beams, and less
     * than that if a slot of level 6 were counted against it.
     */
    @Test
    void theHeroCountsNoSlotAgainstTheArcanum() {
        Combatant warlock = warlock(13, SpellCatalog.CIRCLE_OF_DEATH.id());
        Combatant foe = new Combatant(Skirmish.spec("foe", Side.ENEMY, 2000, at(10, 2))
                .saveBonuses(Map.of(Ability.CON, 60))
                .damageResponses(Map.of(DamageType.FIRE, DamageResponse.IMMUNE, DamageType.FORCE, DamageResponse.IMMUNE))
                .build());
        Skirmish skirmish = Skirmish.on(OPEN, warlock, foe);

        TacticalPolicy.DEFAULT.act(skirmish.turnOf(warlock, 30));

        assertThat(casts(skirmish)).contains(SpellCatalog.CIRCLE_OF_DEATH.name());
    }

    /** Without any Pact slot left the Arcanum is still cast. */
    @Test
    void theHeroCastsItWithEverySlotGone() {
        Combatant warlock = warlock(13, FINGER.id());
        Combatant foe = foe();
        for (int i = 0; i < PACT_SLOTS; i++) {
            warlock.spendSlot(PACT_LEVEL);
        }
        Skirmish skirmish = Skirmish.on(OPEN, warlock, foe);

        TacticalPolicy.DEFAULT.act(skirmish.turnOf(warlock, 30));

        assertThat(casts(skirmish)).contains(FINGER.name());
    }
}
