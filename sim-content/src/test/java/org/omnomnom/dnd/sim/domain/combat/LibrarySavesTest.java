package org.omnomnom.dnd.sim.domain.combat;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.omnomnom.dnd.sim.adapter.out.content.SqliteContentSource;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveParams;
import org.omnomnom.dnd.sim.domain.combat.AttackResolver.SaveResult;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.content.build.Fillers;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterCompiler;
import org.omnomnom.dnd.sim.domain.core.Side;
import org.omnomnom.dnd.sim.domain.dice.Advantage;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Cell;
import org.omnomnom.dnd.sim.domain.grid.Grid;
import org.omnomnom.dnd.sim.domain.rng.LabeledRandom;
import org.omnomnom.dnd.sim.domain.rng.Rng;

/**
 * Every creature of the library and every hero of the fillers, asked how likely it is to fail each save the library can ask of it, and
 * then made to roll it: what is asked is what the roll is made with. It stands in the engine's package to reach the rolls themselves.
 */
class LibrarySavesTest {

    private static final long SEED = 7;
    private static final Grid OPEN = Grid.open(12, 12);
    private static final int DC = 15;
    private static final String PLAIN = "plain";

    /** A stream whose first face is below its second, and one whose first is above it: between them they tell how a d20 was rolled. */
    private static final String RISING = labelWith(true);

    private static final String FALLING = labelWith(false);

    private static int[] faces(String label) {
        Rng stream = new LabeledRandom(SEED).stream(label);
        return new int[] {Dice.rollD20(stream), Dice.rollD20(stream)};
    }

    private static String labelWith(boolean rising) {
        int i = 0;
        String label = PLAIN;
        int[] faces = faces(label);
        while (rising ? faces[0] >= faces[1] : faces[0] <= faces[1]) {
            label = PLAIN + i++;
            faces = faces(label);
        }
        return label;
    }

    private static List<Combatant> creatures(SqliteContentSource source) {
        Stream<Combatant> monsters = source.monsterSources().stream().map(MonsterCompiler::compile)
                .map(t -> MonsterCompiler.spawn(t, new MonsterCompiler.Placement(t.slug(), Side.ENEMY, new Cell(1, 1))));
        Stream<Combatant> heroes = Stream.of(3, 5, 11, 17).flatMap(level -> Fillers.load(source, level).values().stream()
                .map(f -> f.make(f.classSlug() + level, Side.PARTY, new Cell(1, 1))));
        return Stream.concat(monsters, heroes).toList();
    }

    /** The saves that the save actions and the spells of these creatures ask of {@code saver}. */
    private static List<SavingThrow> askedOf(Combatant saver, List<Combatant> creatures) {
        Stream<SavingThrow> actions = creatures.stream().flatMap(c -> c.statBlock().saveActions().stream())
                .map(action -> SavingThrow.askedBy(action, saver));
        Stream<SavingThrow> spells = creatures.stream().flatMap(c -> c.spells().stream()).map(Spell::kind).flatMap(kind -> switch (kind) {
            case SpellKind.Control control -> Stream.of(SavingThrow.askedBy(control, DC));
            case SpellKind.SaveDamage damage -> Stream.of(SavingThrow.askedBy(damage, DC));
            default -> Stream.<SavingThrow>empty();
        });
        return Stream.concat(actions, spells).distinct().toList();
    }

    /** The same save at a DC that nobody fails: nothing is spent on it, and it is rolled with all that the real one is. */
    private static SavingThrow sureToSucceed(SavingThrow save) {
        return new SavingThrow(save.ability(), -100, save.magical(), save.conditionAtStake(), save.turnAtStake(), save.conditionsAtStake(),
                save.concentrationAtStake(), save.damageAtStake());
    }

    /** The chance to fail by what two rolls show that the engine rolls with. */
    private static double byTheRolls(Rolls rolls, Combatant saver, SavingThrow save) {
        SaveResult rising = rolls.save(RISING, saver, sureToSucceed(save), RISING);
        SaveResult falling = rolls.save(FALLING, saver, sureToSucceed(save), FALLING);
        if (rising.d20() == 0) {
            return rising.success() ? 0 : 1;
        }
        Advantage advantage = Advantage.NORMAL;
        if (rising.d20() != faces(RISING)[0]) {
            advantage = Advantage.ADVANTAGE;
        } else if (falling.d20() != faces(FALLING)[0]) {
            advantage = Advantage.DISADVANTAGE;
        }
        return 1 - AttackResolver.chanceSaveSucceeds(new SaveParams(rising.total() - rising.d20(), save.dc(), advantage));
    }

    @Test
    void theChanceAskedForIsTheChanceTheSaveIsRolledWith() {
        List<String> differ = new ArrayList<>();
        int asked = 0;
        try (SqliteContentSource source = SqliteContentSource.open()) {
            List<Combatant> creatures = creatures(source);
            for (Combatant saver : creatures) {
                for (SavingThrow save : askedOf(saver, creatures)) {
                    // A stream goes on where it was left, so each case has its own fight, and its rolls are the first of their streams.
                    FightContext ctx = new FightContext(OPEN, List.of(saver), new LabeledRandom(SEED), event -> {});
                    ctx.reactions().spend(saver);
                    Rolls rolls = new Rolls(ctx);
                    double said = rolls.chanceToFail(saver, save);
                    double rolled = byTheRolls(rolls, saver, save);
                    asked++;
                    if (Math.abs(said - rolled) > 1e-12) {
                        differ.add(saver.id() + " " + save + ": said " + said + ", rolled with " + rolled);
                    }
                }
            }
        }

        assertThat(asked).isGreaterThan(20_000);
        assertThat(differ).isEmpty();
    }
}
