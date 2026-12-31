package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.omnomnom.dnd.sim.domain.combat.RepeatSave;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog.Casting;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog.Played;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * The spells of level 5 and up that leave a condition, hold or are a word of power, against the seed's rows: what they are cast
 * with, what they are saved against, and the words of their text that the row plays.
 */
class HighLevelConditionSpellsOfTheSeedTest {

    /**
     * @param range the seed's words for it; of Power Word Kill the seed's row has the component in them
     * @param components the seed's: V, S and M
     * @param words the words of the seed that say what the row plays, separated by {@code |}
     */
    @ParameterizedTest
    @CsvSource(delimiter = ';', value = {
        "hold-monster; 5; 90 feet; 90; true; VSM; Wisdom saving throw|Paralyzed condition for the duration|repeats the save"
                + "|one additional creature for each spell slot level above 5",
        "sunburst; 8; 150 feet; 150; false; VSM; 60-foot-radius Sphere|Constitution saving throw|takes 12d6 Radiant damage"
                + "|Blinded condition for 1 minute|half as much|another Constitution saving throw at the end of each of its turns",
        "befuddlement; 8; 150 feet; 150; false; VSM; a creature that you can see|Intelligence saving throw|takes 10d12 Psychic damage"
                + "|cast spells or take the Magic action|At the end of every 30 days|half as much",
        "weird; 9; 120 feet; 120; true; VS; Each creature of your choice in a 30-foot-radius Sphere|Wisdom saving throw"
                + "|takes 10d10 Psychic damage and has the Frightened condition for the duration|half as much|it takes 5d10 Psychic damage"
                + "|the spell ends on that target",
        "power-word-stun; 8; 60 feet; 60; false; V; 150 Hit Points or fewer, it has the Stunned condition"
                + "|its Speed is 0 until the start of your next turn|Constitution saving throw at the end of each of its turns",
        "power-word-kill; 9; 60 feet Component: V; 60; false; ''; 100 Hit Points or fewer, it dies|it takes 12d12 Psychic damage",
    })
    void theRowSaysWhatTheSeedSays(
            String slug, int level, String range, int rangeFt, boolean concentration, String components, String words) throws SQLException {
        Spell spell = SpellCatalog.byId(slug);
        String sql = "SELECT * FROM Spell WHERE spellSlug = ?";
        try (Connection c = SeedDatabase.open(); PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setString(1, slug);
            try (ResultSet rs = ps.executeQuery()) {
                assertThat(rs.next()).as(slug).isTrue();
                String carried = (rs.getBoolean("spellVerbal") ? "V" : "") + (rs.getBoolean("spellSomatic") ? "S" : "")
                        + (rs.getString("spellMaterial") == null ? "" : "M");
                assertThat(List.<Object>of(rs.getString("spellName"), rs.getInt("spellLevel"), rs.getString("spellCastingTime"),
                        rs.getString("spellRange"), rs.getBoolean("spellConcentration"), carried))
                        .containsExactly(spell.name(), level, "Action", range, concentration, components);
                String text = rs.getString("spellDescription") + " " + rs.getString("spellHigherLevel");
                assertThat(List.of(words.split("\\|"))).isNotEmpty().allSatisfy(said -> assertThat(text).contains(said));
            }
        }
        assertThat(spell)
                .extracting(Spell::level, Spell::action, Spell::rangeFt, Spell::concentration)
                .containsExactly(level, Spell.CastingTime.ACTION, rangeFt, concentration);
    }

    @Test
    void holdMonsterHoldsAnyCreatureAndOneMoreASlot() {
        SpellKind.Control hold = (SpellKind.Control) SpellCatalog.HOLD_MONSTER.kind();

        assertThat(hold)
                .extracting(SpellKind.Control::save, SpellKind.Control::condition, SpellKind.Control::rounds,
                        SpellKind.Control::repeatSaveEndsEffect, SpellKind.Control::area, SpellKind.Control::onlyType)
                .containsExactly(Ability.WIS, Condition.PARALYZED, 10, true, null, null);
        assertThat(hold.targets())
                .extracting(SpellKind.FurtherTargets::fromSlot, SpellKind.FurtherTargets::count, SpellKind.FurtherTargets::withinFt)
                .containsExactly(5, 0, SpellKind.FurtherTargets.ANYWHERE_IN_RANGE);
    }

    @Test
    void sunburstBlindsInASphereAndIsShakenOff() {
        SpellKind.SaveDamage burst = (SpellKind.SaveDamage) SpellCatalog.SUNBURST.kind();

        assertThat(SpellCatalog.SUNBURST.area()).isEqualTo(new Area.Sphere(60, 150));
        assertThat(burst)
                .extracting(SpellKind.SaveDamage::save, SpellKind.SaveDamage::damageType, SpellKind.SaveDamage::onSuccess,
                        SpellKind.SaveDamage::choosesWhom, SpellKind.SaveDamage::onFail)
                .containsExactly(Ability.CON, DamageType.RADIANT, SpellKind.OnSuccess.HALF, false,
                        SpellKind.Lingering.shakenOff(Condition.BLINDED, 10));
        assertThat(burst.damage().at(8, 17)).isEqualTo(Dice.of(12, 6));
        assertThat(burst.damage().at(9, 17)).isEqualTo(Dice.of(12, 6));
    }

    @Test
    void befuddlementStopsSpellsForTheWholeFight() {
        SpellKind.SaveDamage blast = (SpellKind.SaveDamage) SpellCatalog.BEFUDDLEMENT.kind();

        assertThat(SpellCatalog.BEFUDDLEMENT.area()).isNull();
        assertThat(blast)
                .extracting(SpellKind.SaveDamage::save, SpellKind.SaveDamage::damageType, SpellKind.SaveDamage::onSuccess,
                        SpellKind.SaveDamage::onFail)
                .containsExactly(Ability.INT, DamageType.PSYCHIC, SpellKind.OnSuccess.HALF, SpellKind.Lingering.noSpells(60));
        assertThat(blast.damage().at(8, 17)).isEqualTo(Dice.of(10, 12));
        assertThat(blast.damage().at(9, 17)).isEqualTo(Dice.of(10, 12));
    }

    @Test
    void weirdFrightensThoseTheCasterChoosesAndCostsAFailedRepeat() {
        SpellKind.SaveDamage weird = (SpellKind.SaveDamage) SpellCatalog.WEIRD.kind();

        assertThat(SpellCatalog.WEIRD.area()).isEqualTo(new Area.Sphere(30, 120));
        assertThat(weird)
                .extracting(SpellKind.SaveDamage::save, SpellKind.SaveDamage::damageType, SpellKind.SaveDamage::onSuccess,
                        SpellKind.SaveDamage::choosesWhom, SpellKind.SaveDamage::onFail)
                .containsExactly(Ability.WIS, DamageType.PSYCHIC, SpellKind.OnSuccess.HALF, true,
                        SpellKind.Lingering.shakenOff(Condition.FRIGHTENED, 10).hurtingOnAFailedRepeat(Dice.of(5, 10)));
        assertThat(weird.damage().at(9, 17)).isEqualTo(Dice.of(10, 10));
    }

    @Test
    void theWordsOfPowerPartAtTheirHitPoints() {
        assertThat((SpellKind.PowerWord) SpellCatalog.POWER_WORD_STUN.kind())
                .isEqualTo(new SpellKind.PowerWord(150, new SpellKind.Word.Stuns(Ability.CON), new SpellKind.Word.Halts()));
        assertThat((SpellKind.PowerWord) SpellCatalog.POWER_WORD_KILL.kind())
                .isEqualTo(new SpellKind.PowerWord(100, new SpellKind.Word.Kills(),
                        new SpellKind.Word.Wounds(Dice.of(12, 12), DamageType.PSYCHIC)));
    }

    /** A monster's Hold Monster is its stat block's: of the same slot it saves, holds and takes as many as the hero's row. */
    @ParameterizedTest
    @CsvSource({"5, 1", "7, 3"})
    void aMonsterHoldsAsTheHeroDoes(int slot, int creatures) {
        SpellKind.Control row = (SpellKind.Control) SpellCatalog.HOLD_MONSTER.kind();
        Played.Saved played = (Played.Saved) MonsterSpellCatalog
                .of("Hold Monster", new Casting(slot, 17, 9, new SaveAction.Usage.AtWill())).orElseThrow();
        SaveAction action = played.action();

        assertThat(List.<Object>of(action.area(), action.save()))
                .containsExactly(new Area.Single(SpellCatalog.HOLD_MONSTER.rangeFt(), creatures), row.save());
        assertThat(1 + row.targets().at(slot)).isEqualTo(creatures);
        assertThat(action.onFail()).extracting(Rider::conditions, Rider::until, Rider::repeatSave)
                .containsExactly(tuple(
                        Set.of(row.condition()), Rider.Until.MINUTE, new RepeatSave(row.save(), 17, row.repeatSaveEndsEffect())));
    }
}
