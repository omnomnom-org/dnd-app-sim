package org.omnomnom.dnd.sim.domain.content.monster;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.AttackRoutine;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.ListedSpell;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Replacement;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Routine;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Row;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Spell;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.SpellOption;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Spellcasting;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics.Step;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.DamageRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.MonsterRow;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Tier;

/** Where the spells of a stat block go: into its Multiattack, among its own actions, into its legendary options, or on the list of gaps. */
class MonsterSpellListTest {

    private static final String REND = "Rend";
    private static final Spell RAYS = new Spell("Scorching Ray", 3);
    private static final Spell SPIKE = new Spell("Mind Spike", 4);
    private static final Spell FIREBALL = new Spell("Fireball", 3);
    private static final Spell COMMAND = new Spell("Command", 2);
    private static final Spell UNSEEN = new Spell("Invisibility", 2);
    private static final Spell WISH = new Spell("Wish", 9);
    private static final Routine THREE_RENDS = new Routine(List.of(new Step(3, List.of(REND), List.of())), null);

    /** Its Multiattack is three attacks with Rend, any one of which it can replace with a spell of {@code instead}. */
    private static MonsterTemplate caster(Spellcasting row, List<Spell> instead, MonsterMechanics.LegendaryOption... options) {
        return caster(row, List.of(THREE_RENDS), instead, options);
    }

    private static MonsterTemplate caster(
            Spellcasting row, List<Routine> routines, List<Spell> instead, MonsterMechanics.LegendaryOption... options) {
        List<Row> rows = row == null ? List.of() : List.of(new Row("action", "Spellcasting", "spell"));
        MonsterMechanics mechanics = new MonsterMechanics(
                routines,
                List.of(new Replacement(1, null, List.of(), List.of(), instead)),
                3, List.of(options), Map.of(), Map.of(), Map.of(), Map.of(), null, rows, List.of(), row);
        return MonsterCompiler.compile(new MonsterSource(
                new MonsterRow("caster", "Caster", 17, 200, 18, 12, 16, 16, 12, 18, 15, "Dragon"),
                List.of(new ActionRow(1, "action", REND, "melee", 12, 10, null, null)),
                List.of(new DamageRow(1, 0, 2, 8, 6, 15, 12))).withMechanics(mechanics));
    }

    private static Spellcasting casts(Integer attackBonus, ListedSpell... spells) {
        return new Spellcasting(18, attackBonus, List.of(spells), List.of("Detect Magic"));
    }

    private static ListedSpell atWill(Spell spell) {
        return new ListedSpell(spell, null);
    }

    private static MonsterMechanics.LegendaryOption option(String name, boolean oncePerRound, SpellOption cast) {
        return new MonsterMechanics.LegendaryOption(name, List.of(), false, 0, false, null, oncePerRound, cast);
    }

    private static Gap unplayed(Spell spell) {
        return new Gap(MonsterFidelity.SECTION_SPELL, spell.name());
    }

    @Test
    void aSpellWithAnAttackRollIsOneMoreAttackThatThePartOfAMultiattackMayBe() {
        MonsterTemplate t = caster(casts(10, atWill(RAYS)), List.of(RAYS));

        List<AttackRoutine.Slot> slots = t.routines().getFirst().slots();
        assertThat(slots).extracting(s -> s.options().stream().map(AttackProfile::name).toList())
                .containsExactly(List.of(REND), List.of(REND), List.of(REND, "Scorching Ray"));
        AttackProfile rays = slots.getLast().options().getLast();
        assertThat(rays.attackBonus()).isEqualTo(10);
        assertThat(rays.casting().rolls()).isEqualTo(4);
        // It is no attack of its own: the monster never spends its whole action on it, nor strikes with it at whoever walks away.
        assertThat(t.attacks()).extracting(AttackProfile::name).containsExactly(REND);
        assertThat(t.routines()).hasSize(1);
        assertThat(t.saveActions()).isEmpty();
        assertThat(t.fidelity()).isEqualTo(new MonsterFidelity(Tier.FULL, List.of()));
    }

    @Test
    void aSpellThatIsSavedAgainstIsAnActionOfItsOwnAndAPartOfTheMultiattack() {
        MonsterTemplate t = caster(casts(null, atWill(SPIKE), new ListedSpell(FIREBALL, 1)), List.of(SPIKE));

        assertThat(t.saveActions()).extracting(a -> a.name() + " " + a.spell().level() + " DC " + a.dc() + " " + a.usage())
                .containsExactly("Mind Spike 4 DC 18 AtWill[]", "Fireball 3 DC 18 PerDay[uses=1]");
        assertThat(t.saveActions()).isNotEmpty().allMatch(a -> a.cost() == SaveAction.Cost.ACTION);
        assertThat(t.routines().getFirst().slots()).extracting(AttackRoutine.Slot::saveActions)
                .containsExactly(List.of(), List.of(), List.of(t.saveActions().getFirst()));
        assertThat(t.fidelity().tier()).isEqualTo(Tier.FULL);
    }

    @Test
    void aLegendaryOptionCastsASpellUnderItsOwnNameAndWithTheUsesOfTheList() {
        MonsterTemplate t = caster(casts(10, atWill(RAYS), new ListedSpell(COMMAND, 2)), List.of(),
                option("Fiery Rays", true, new SpellOption(RAYS, false, null, false)),
                option("Commanding Presence", false, new SpellOption(COMMAND, false, null, false)));

        LegendaryOption rays = t.legendaryOptions().getFirst();
        assertThat(rays.name() + " " + rays.oncePerRound()).isEqualTo("Fiery Rays true");
        assertThat(rays.attacks()).extracting(AttackProfile::name).containsExactly("Scorching Ray");
        LegendaryOption command = t.legendaryOptions().getLast();
        assertThat(command.name() + " " + command.oncePerRound()).isEqualTo("Commanding Presence false");
        assertThat(command.saveAction()).isEqualTo(t.saveActions().getFirst().at(SaveAction.Cost.LEGENDARY));
        assertThat(command.saveAction().usage()).isEqualTo(new SaveAction.Usage.PerDay(2));
        // The rays are cast by the option alone, and that is enough for them to be played.
        assertThat(t.fidelity().gaps()).isEmpty();
    }

    @Test
    void anOptionMayCastWhatTheListHasNotAndUnderADcOfItsOwn() {
        SpellOption command = new SpellOption(COMMAND, false, 14, false);
        MonsterTemplate withoutAList = caster(null, List.of(), option("Presence", true, command));
        assertThat(withoutAList.legendaryOptions()).extracting(o -> o.saveAction().dc()).containsExactly(14);
        assertThat(withoutAList.saveActions()).isEmpty();

        MonsterTemplate notListed = caster(casts(null, atWill(SPIKE)), List.of(),
                option("Presence", true, command), option("Order", true, new SpellOption(COMMAND, false, null, false)));
        assertThat(notListed.legendaryOptions()).extracting(o -> o.saveAction().dc()).containsExactly(14, 18);
        assertThat(notListed.legendaryOptions()).extracting(o -> o.saveAction().usage()).containsOnly(new SaveAction.Usage.AtWill());
    }

    @Test
    void aSpellOnItselfIsPlayedByTheOptionAndTheFlightThatGoesWithItIsAGap() {
        MonsterTemplate t = caster(casts(null, atWill(UNSEEN)), List.of(), option("Cloaked Flight", true, new SpellOption(UNSEEN, true, null, true)));

        assertThat(t.legendaryOptions()).extracting(o -> o.name() + " " + o.onItself().name() + " " + o.oncePerRound())
                .containsExactly("Cloaked Flight Invisibility true");
        assertThat(t.fidelity()).isEqualTo(new MonsterFidelity(
                Tier.PARTIAL, List.of(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Cloaked Flight"))));
    }

    /** At will it takes the whole action; and a list of which nothing else is cast is still not played. */
    @Test
    void aSpellOnItselfTakesTheWholeActionAndMakesNoCasterOfAMonster() {
        MonsterTemplate caster = caster(casts(null, atWill(UNSEEN), atWill(SPIKE)), List.of());
        assertThat(caster.selfSpells()).extracting(SelfSpell::name).containsExactly("Invisibility");
        assertThat(caster.fidelity()).isEqualTo(new MonsterFidelity(Tier.FULL, List.of()));

        MonsterTemplate hides = caster(casts(null, atWill(UNSEEN), atWill(WISH)), List.of());
        assertThat(hides.selfSpells()).hasSize(1);
        assertThat(hides.fidelity().gaps()).containsExactly(MonsterSpellList.NO_SPELL_AT_ALL);
        assertThat(hides.fidelity().tier()).isEqualTo(Tier.MINIMAL);
    }

    @Test
    void whatIsNotPlayedIsAGapOfItsOwnBesideWhatIs() {
        MonsterTemplate t = caster(casts(10, atWill(WISH), atWill(SPIKE), new ListedSpell(UNSEEN, 2), atWill(RAYS)), List.of(WISH, SPIKE),
                option("Hope", false, new SpellOption(WISH, false, null, false)));

        // Nobody counts how often it makes itself Invisible, and nobody throws the rays: neither its Multiattack nor an option names them.
        assertThat(t.fidelity().gaps()).containsExactly(
                unplayed(WISH), new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Hope"), unplayed(UNSEEN), unplayed(RAYS));
        assertThat(t.fidelity().tier()).isEqualTo(Tier.PARTIAL);
        assertThat(t.legendaryActions()).isZero();
        assertThat(t.routines().getFirst().slots().getLast().saveActions()).extracting(SaveAction::name).containsExactly("Mind Spike");
    }

    /** An option that the engine cannot play casts nothing, and neither does an alternative of the Multiattack that it cannot tell the time of. */
    @Test
    void aSpellThatOnlyAnUnplayedRowNamesIsNotCast() {
        assertThat(caster(casts(10, atWill(SPIKE), atWill(WISH)), List.of(), option("Hope", false, new SpellOption(WISH, false, null, false)))
                .fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_LEGENDARY_ACTION, "Hope"), unplayed(WISH));

        String condition = "if it used Shape-Shift this turn";
        MonsterTemplate shifter = caster(casts(10, atWill(SPIKE), atWill(RAYS)),
                List.of(THREE_RENDS, new Routine(List.of(new Step(1, List.of(), List.of(), List.of(RAYS))), condition)), List.of());
        assertThat(shifter.fidelity().gaps()).containsExactly(new Gap(MonsterFidelity.SECTION_MULTIATTACK, condition), unplayed(RAYS));
        assertThat(shifter.routines()).hasSize(1);
    }

    @Test
    void anAttackThatCanBeCastANumberOfTimesADayIsNotPlayed() {
        // The uses of an attack are not counted.
        MonsterTemplate t = caster(casts(10, new ListedSpell(RAYS, 1), atWill(SPIKE)), List.of(RAYS));
        assertThat(t.routines().getFirst().slots()).hasSize(3).allMatch(s -> s.options().size() == 1);
        assertThat(t.fidelity().gaps()).containsExactly(unplayed(RAYS));
    }

    @Test
    void aListOfWhichNothingIsPlayedIsOneGapAsTheActionItIs() {
        Gap theAction = new Gap(MonsterFidelity.SECTION_ACTION, "Spellcasting");
        assertThat(caster(casts(10, atWill(WISH), atWill(UNSEEN)), List.of(WISH)).fidelity())
                .isEqualTo(new MonsterFidelity(Tier.MINIMAL, List.of(theAction)));
        // Without a bonus to hit it throws no rays, and without a DC there is nothing to cast.
        assertThat(caster(casts(null, atWill(RAYS)), List.of(RAYS)).fidelity().gaps()).containsExactly(theAction);
        assertThat(caster(new Spellcasting(null, 10, List.of(atWill(RAYS)), List.of()), List.of(RAYS)).fidelity().gaps()).containsExactly(theAction);
        // One that lists nothing for a fight misses nothing.
        assertThat(caster(casts(null), List.of()).fidelity().tier()).isEqualTo(Tier.FULL);
    }

    @Test
    void aMultiattackThatCastsASpellAtAnotherLevelThanTheListDoesNotCastIt() {
        MonsterTemplate t = caster(casts(null, atWill(SPIKE)), List.of(new Spell("Mind Spike", 5)));
        assertThat(t.routines().getFirst().slots()).hasSize(3).allMatch(s -> s.saveActions().isEmpty());
        assertThat(t.fidelity().gaps()).containsExactly(unplayed(SPIKE));
    }
}
