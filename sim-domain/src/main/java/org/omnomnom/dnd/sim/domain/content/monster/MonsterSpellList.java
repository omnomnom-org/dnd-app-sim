package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.combat.AttackProfile;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SelfSpell;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog.Casting;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterSpellCatalog.Played;

/**
 * What one monster casts: the spells of its action Spellcasting, as {@link MonsterSpellCatalog} has them, with the DC, the bonus to
 * hit and the limits of its stat block. It casts them in four ways:
 * <ul>
 *   <li>one that forces saving throws is a save action of its own that takes the whole action;</li>
 *   <li>one that its Multiattack names may take the place of an attack ({@link MonsterTactics#routines});</li>
 *   <li>one that a legendary option casts is what that option does;</li>
 *   <li>one on itself takes the whole action, if it can cast it at will.</li>
 * </ul>
 * However it is cast, a spell with a number of uses a day has one count: the uses of a save action go by its name. An attack has no
 * such limit in the engine, so a spell with an attack roll is played only when it is cast at will. And no monster spends its whole
 * action on one: it is cast where a Multiattack or a legendary option names it.
 */
final class MonsterSpellList {

    /** The row of the stat block that lists the spells. */
    private static final String ROW = "Spellcasting";

    /** The gap of a monster that casts none of the spells it lists. */
    static final Gap NO_SPELL_AT_ALL = new Gap(MonsterFidelity.SECTION_ACTION, ROW);

    /** A spell of the list that the catalogue has. */
    private record Known(MonsterMechanics.Spell spell, SaveAction.Usage usage, Played played) {}

    private final MonsterMechanics mechanics;
    private final List<Known> known;

    private MonsterSpellList(MonsterMechanics mechanics, List<Known> known) {
        this.mechanics = mechanics;
        this.known = List.copyOf(known);
    }

    /** The spells of a stat block; none for one without the action Spellcasting. */
    static MonsterSpellList compile(MonsterMechanics mechanics) {
        MonsterMechanics.Spellcasting row = mechanics.spellcasting();
        if (row == null) {
            return new MonsterSpellList(mechanics, List.of());
        }
        List<Known> known = new ArrayList<>();
        for (MonsterMechanics.ListedSpell listed : row.spells()) {
            SaveAction.Usage usage = usage(listed);
            cast(listed.spell(), row.dc(), row.attackBonus(), usage).ifPresent(played -> known.add(new Known(listed.spell(), usage, played)));
        }
        return new MonsterSpellList(mechanics, known);
    }

    private static SaveAction.Usage usage(MonsterMechanics.ListedSpell listed) {
        return listed.usesPerDay() == null ? new SaveAction.Usage.AtWill() : new SaveAction.Usage.PerDay(listed.usesPerDay());
    }

    /** A monster whose text gives no DC casts nothing that is played. */
    private static Optional<Played> cast(MonsterMechanics.Spell spell, Integer dc, Integer attackBonus, SaveAction.Usage usage) {
        return dc == null ? Optional.empty() : MonsterSpellCatalog.of(spell.name(), new Casting(spell.level(), dc, attackBonus, usage));
    }

    /** The spells it can spend its action on, in the order of its list. */
    List<SaveAction> onItsTurn() {
        return known.stream().flatMap(k -> saved(k.played()).stream()).toList();
    }

    /** The spells it can spend its action on to cast them on itself. One with so many uses a day is left out: nothing here counts them. */
    List<SelfSpell> onItself() {
        return known.stream().filter(k -> k.usage() instanceof SaveAction.Usage.AtWill).map(Known::played)
                .filter(Played.OnItself.class::isInstance).map(played -> ((Played.OnItself) played).spell()).toList();
    }

    /** The attack that a spell named by the Multiattack is, if it is one that the engine plays. */
    Optional<AttackProfile> attack(MonsterMechanics.Spell spell) {
        return known(spell).filter(k -> k.usage() instanceof SaveAction.Usage.AtWill)
                .map(Known::played).filter(Played.Attack.class::isInstance).map(played -> ((Played.Attack) played).profile());
    }

    /** The save action that a spell named by the Multiattack is, if it is one that the engine plays. */
    Optional<SaveAction> action(MonsterMechanics.Spell spell) {
        return known(spell).map(Known::played).flatMap(MonsterSpellList::saved);
    }

    private static Optional<SaveAction> saved(Played played) {
        return played instanceof Played.Saved(SaveAction action) ? Optional.of(action) : Optional.empty();
    }

    /** The spell of the list with that name and at that level. */
    private Optional<Known> known(MonsterMechanics.Spell spell) {
        return known.stream().filter(k -> k.spell().equals(spell)).findFirst();
    }

    /**
     * What the engine plays of a legendary option that casts a spell. It is cast as the action Spellcasting would, under the
     * option's own DC if that prints one, and a spell of the list has the uses that it has there. Empty when it is no spell the
     * engine plays.
     */
    Optional<LegendaryOption> legendaryOption(MonsterMechanics.LegendaryOption option) {
        MonsterMechanics.SpellOption cast = option.cast();
        MonsterMechanics.Spellcasting row = mechanics.spellcasting();
        Integer dc = cast.dc() != null || row == null ? cast.dc() : row.dc();
        SaveAction.Usage usage = known.stream().filter(k -> k.spell().name().equals(cast.spell().name())).findFirst()
                .map(Known::usage).orElseGet(SaveAction.Usage.AtWill::new);
        return cast(cast.spell(), dc, row == null ? null : row.attackBonus(), usage).map(played -> switch (played) {
            case Played.Attack(AttackProfile profile) ->
                    new LegendaryOption(option.name(), List.of(profile), 0, false, null, option.oncePerRound());
            case Played.Saved(SaveAction action) -> new LegendaryOption(
                    option.name(), List.of(), 0, false, action.at(SaveAction.Cost.LEGENDARY), option.oncePerRound());
            case Played.OnItself(SelfSpell spell) -> LegendaryOption.of(option.name(), spell, option.oncePerRound());
        });
    }

    /**
     * Whether the row is the one that lists the spells and some spell of it is played, or all of them are set aside. To hide with
     * the whole action is not enough: an archmage whose cold and lightning are missing is no caster yet for making itself Invisible.
     */
    boolean plays(MonsterMechanics.Row row) {
        MonsterMechanics.Spellcasting list = mechanics.spellcasting();
        return isTheRow(row) && list != null
                && (list.spells().isEmpty() || list.spells().stream().map(MonsterMechanics.ListedSpell::spell).anyMatch(this::isCastInAnotherWay));
    }

    private static boolean isTheRow(MonsterMechanics.Row row) {
        return row.section().equals(MonsterFidelity.SECTION_ACTION) && row.name().equals(ROW);
    }

    /** One gap for each spell of the list that the monster never casts here, in its order. */
    List<Gap> gaps() {
        MonsterMechanics.Spellcasting list = mechanics.spellcasting();
        return list == null ? List.of() : list.spells().stream().map(MonsterMechanics.ListedSpell::spell).filter(spell -> !isCast(spell))
                .map(spell -> new Gap(MonsterFidelity.SECTION_SPELL, spell.name())).toList();
    }

    /** Whether the monster has a way to cast it. */
    private boolean isCast(MonsterMechanics.Spell spell) {
        return isCastInAnotherWay(spell) || onItself().stream().anyMatch(own -> own.name().equals(spell.name()));
    }

    /** Whether it has one beside making it its whole action to cast it on itself: at others, or where its Multiattack or an option names it. */
    private boolean isCastInAnotherWay(MonsterMechanics.Spell spell) {
        boolean inTheMultiattack = attack(spell).isPresent() && namedByTheMultiattack().anyMatch(spell::equals);
        return action(spell).isPresent() || inTheMultiattack || mechanics.legendaryOptions().stream()
                .anyMatch(o -> o.cast() != null && o.cast().spell().name().equals(spell.name()) && legendaryOption(o).isPresent());
    }

    private Stream<MonsterMechanics.Spell> namedByTheMultiattack() {
        return Stream.concat(
                mechanics.routines().stream().filter(r -> r.condition() == null).flatMap(r -> r.steps().stream()).flatMap(s -> s.spells().stream()),
                mechanics.replacements().stream().flatMap(r -> r.spells().stream()));
    }
}
