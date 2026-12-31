package org.omnomnom.dnd.sim.domain.combat.spell;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.HeroChoices;
import org.omnomnom.dnd.sim.domain.content.build.SpellPicks;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.grid.Cell;

/** Which spells are there to take enemies out rather than to damage them: what Alert's swap counts first. */
class SpellStopsEnemiesTest {

    @Test
    void aControlSpellStopsEnemies() {
        assertThat(List.of(SpellCatalog.HOLD_PERSON, SpellCatalog.ENTANGLE, SpellCatalog.HOLD_MONSTER)).isNotEmpty().allMatch(Spell::stopsEnemies);
    }

    /** One spell of every other kind: damage by attack and by save, healing, a buff, a mark, a ward, a strike and ground that hurts. */
    @Test
    void noOtherKindOfSpellDoes() {
        assertThat(List.of(SpellCatalog.FIRE_BOLT, SpellCatalog.FIREBALL, SpellCatalog.CURE_WOUNDS, SpellCatalog.BLESS,
                        SpellCatalog.HUNTERS_MARK, SpellCatalog.SHIELD, SpellCatalog.ENSNARING_STRIKE, SpellCatalog.SPIKE_GROWTH))
                .isNotEmpty()
                .noneMatch(Spell::stopsEnemies);
    }

    /** A word that stuns, a damage spell that leaves its target without spells and one that leaves those it takes Frightened. */
    @Test
    void whatDamagesOrSpeaksAndHoldsACreatureBackDoes() {
        assertThat(List.of(SpellCatalog.POWER_WORD_STUN, SpellCatalog.BEFUDDLEMENT, SpellCatalog.WEIRD))
                .isNotEmpty()
                .allMatch(Spell::stopsEnemies);
    }

    /** A word that only kills or wounds, and Sunburst, whose Blinded creatures fight on. */
    @Test
    void killingAndBlindingDoNot() {
        assertThat(List.of(SpellCatalog.POWER_WORD_KILL, SpellCatalog.SUNBURST)).isNotEmpty().noneMatch(Spell::stopsEnemies);
    }

    /** Alert's swap asks the spells of the built hero, so a spell cast only by Mystic Arcanum counts with them. */
    @Test
    void aSpellOfMysticArcanumCountsForTheHeroThatHasIt() {
        assertThat(spellsOfAWarlockWithAnArcanumOf(SpellCatalog.FINGER_OF_DEATH)).isNotEmpty().noneMatch(Spell::stopsEnemies);
        assertThat(spellsOfAWarlockWithAnArcanumOf(SpellCatalog.POWER_WORD_STUN)).isNotEmpty().anyMatch(Spell::stopsEnemies);
    }

    /** A warlock of level 15 who prepares Hex alone, so that nothing but the arcanum could stop anybody. */
    private static List<Spell> spellsOfAWarlockWithAnArcanumOf(Spell arcanum) {
        try (SqliteContentSource source = SqliteContentSource.open()) {
            SpellPicks picks = new SpellPicks(null, List.of("hex"), null, List.of(arcanum.id()));
            return ClassKit.load(source, "warlock", 15)
                    .with(new HeroChoices(null, picks))
                    .caster("warlock", "warlock", Side.PARTY, new Cell(0, 0), AbilityScores.allTens())
                    .spells();
        }
    }
}

