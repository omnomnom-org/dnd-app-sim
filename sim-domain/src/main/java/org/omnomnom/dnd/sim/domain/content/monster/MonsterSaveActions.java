package org.omnomnom.dnd.sim.domain.content.monster;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.omnomnom.dnd.sim.domain.combat.ExtraDamage;
import org.omnomnom.dnd.sim.domain.combat.LegendaryOption;
import org.omnomnom.dnd.sim.domain.combat.Rider;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.content.ContentIds;
import org.omnomnom.dnd.sim.domain.content.MonsterMechanics;
import org.omnomnom.dnd.sim.domain.content.MonsterSource;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.ActionRow;
import org.omnomnom.dnd.sim.domain.content.MonsterSource.DamageRow;
import org.omnomnom.dnd.sim.domain.content.monster.MonsterFidelity.Gap;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * The actions of one stat block that force a saving throw (a breath weapon, a burst, a gaze, a roar), compiled into
 * what the engine plays. The seed row gives the ability, the DC, the damage and how often the action can be used; the
 * transcription of its prose gives the area, what a success does, which of the damage a failed save always deals and
 * what a failed save does beyond damage. One instance holds the save actions of one monster, in the transcription's
 * order: the seed's sort order, which numbers the rows of each section from one, so the sections come interleaved.
 *
 * <p>An action is played when all of this holds; otherwise it stays the gap it is without this class:
 * <ul>
 *   <li>the transcription says the engine can play it and gives it one of the five shapes;</li>
 *   <li>it is an action, a bonus action, or a legendary option that names no attack (one that names an attack is an
 *       attack option or a gap, see {@link MonsterTactics#legendaryOptions}), or a trait that happens when the monster
 *       dies or when another creature starts its turn nearby;</li>
 *   <li>the seed has the row, with a save ability and a DC, and at least one damage row is left once the damage dealt
 *       only later or only sometimes is taken out, or a failed save does something else that was read;</li>
 *   <li>the row has one usage limit at most: a row with both a Recharge and uses a day is not played, the engine
 *       having one limit for an action;</li>
 *   <li>the engine accepts the result (an area with a size, a Recharge from 2 to 6, at least one use a day);</li>
 *   <li>no entry of the same name is already played. A creature knows its save actions by name, so of two transcribed
 *       entries of one name only the first is played, whatever their sections (an action and a legendary option, say)
 *       and whatever their limits.</li>
 * </ul>
 */
final class MonsterSaveActions {

    /** A save action the engine plays, with what the stat block's prose says about it. */
    private record Played(MonsterMechanics.SaveAction transcribed, SaveAction action) {}

    private final List<Played> played;

    private MonsterSaveActions(List<Played> played) {
        this.played = List.copyOf(played);
    }

    /** Compile the save actions of a stat block that the engine can play. */
    static MonsterSaveActions compile(MonsterSource src) {
        List<Played> played = new ArrayList<>();
        for (MonsterMechanics.SaveAction transcribed : src.mechanics().saveActions()) {
            boolean nameTaken = played.stream().anyMatch(p -> p.action().name().equals(transcribed.name()));
            if (!nameTaken) {
                compile(transcribed, src).ifPresent(action -> played.add(new Played(transcribed, action)));
            }
        }
        return new MonsterSaveActions(played);
    }

    /** The save actions the monster uses on its own turn: its actions and bonus actions, in the transcription's order. */
    List<SaveAction> onItsTurn() {
        return played.stream().map(Played::action)
                .filter(a -> a.cost() == SaveAction.Cost.ACTION || a.cost() == SaveAction.Cost.BONUS_ACTION).toList();
    }

    /** What happens at the moment the monster dies, in the transcription's order. */
    List<SaveAction> atDeath() {
        return played.stream().filter(p -> p.transcribed().onDeath()).map(Played::action).toList();
    }

    /** What an opponent that starts its turn near the monster saves against, in the transcription's order. */
    List<MonsterTraits.Emanates> auras() {
        return played.stream().filter(p -> p.transcribed().aura() != null)
                .map(p -> new MonsterTraits.Emanates(p.action(), p.transcribed().aura() == MonsterMechanics.Aura.UNLESS_INCAPACITATED)).toList();
    }

    /** The action of that name in the stat block's action section, when it is a save action the engine plays. */
    Optional<SaveAction> action(String name) {
        return named(name, SaveAction.Cost.ACTION).map(Played::action);
    }

    /**
     * What the engine plays of a legendary option that makes no attack: the save action it is, or the monster's own save
     * action that it uses by name, for a legendary action. The second keeps its name and with it its uses, whoever is immune
     * to it and its line in the log; the option keeps its own. Empty when it is neither.
     */
    Optional<LegendaryOption> legendaryOption(MonsterMechanics.LegendaryOption option) {
        if (option.use() != null) {
            return action(option.use()).map(used -> new LegendaryOption(
                    option.name(), List.of(), 0, false, used.at(SaveAction.Cost.LEGENDARY), option.oncePerRound()));
        }
        return named(option.name(), SaveAction.Cost.LEGENDARY).map(p -> LegendaryOption.of(p.action(), p.transcribed().oncePerRound()));
    }

    private Optional<Played> named(String name, SaveAction.Cost cost) {
        return played.stream().filter(p -> p.action().cost() == cost && p.action().name().equals(name)).findFirst();
    }

    /** Whether the row of that section and name is played as a save action. */
    boolean plays(String section, String name) {
        return played.stream().anyMatch(p -> p.transcribed().section().equals(section) && p.transcribed().name().equals(name));
    }

    /** One gap for each played save action that does something the transcription could not read, in its order. */
    List<Gap> onFailGaps() {
        return played.stream()
                .filter(p -> !p.transcribed().unread().isEmpty())
                .map(p -> new Gap(MonsterFidelity.SECTION_ON_FAIL, p.transcribed().name()))
                .toList();
    }

    // ---- one action ----------------------------------------------------------------------------

    private static Optional<SaveAction> compile(MonsterMechanics.SaveAction transcribed, MonsterSource src) {
        Optional<SaveAction.Cost> cost = cost(transcribed, src.mechanics());
        Optional<ActionRow> row = seedRow(transcribed, src.actions());
        if (transcribed.unsupported() != null || transcribed.shape() == null || cost.isEmpty() || row.isEmpty()) {
            return Optional.empty();
        }
        ActionRow seed = row.get();
        List<DamageRow> damage = damageOfAFailedSave(transcribed, MonsterCompiler.damageRowsOf(seed, src.damage()));
        boolean twoLimits = seed.rechargeMin() != null && seed.usesPerDay() != null;
        if (seed.saveAbilityID() == null || seed.saveDc() == null || twoLimits
                || damage.isEmpty() && transcribed.onFail().isEmpty()) {
            return Optional.empty();
        }
        return accepted(transcribed, cost.get(), seed, damage);
    }

    /**
     * The engine's save action, or nothing when the engine's own records refuse the numbers (an area without a size, a
     * Recharge outside 2 to 6, no uses a day, a DC below 1). An ability or damage type the seed does not know is not
     * such a refusal: it fails loudly, as it does for an attack.
     */
    private static Optional<SaveAction> accepted(
            MonsterMechanics.SaveAction transcribed, SaveAction.Cost cost, ActionRow seed, List<DamageRow> damage) {
        Ability save = ContentIds.abilityById(seed.saveAbilityID());
        boolean harmless = damage.isEmpty();
        Dice dice = harmless ? null : MonsterCompiler.damageDice(damage.get(0));
        DamageType type = harmless ? null : ContentIds.damageTypeById(damage.get(0).damageTypeID());
        List<ExtraDamage> extra = harmless ? List.of() : MonsterCompiler.extraDamage(damage);
        try {
            Area area = area(transcribed);
            return Optional.of(new SaveAction(
                    transcribed.name(), cost, area, save, seed.saveDc(), dice, type, extra,
                    transcribed.halfOnSuccess(), transcribed.immuneOnSuccess(), usage(seed),
                    MonsterRiders.ofFailedSave(transcribed.onFail(), area.reachFt(), new Rider.Save(save, seed.saveDc())),
                    transcribed.targetNeeds(), null));
        } catch (IllegalArgumentException refused) {
            return Optional.empty();
        }
    }

    /**
     * What using the action costs, by its section. A legendary action is taken through the legendary option of its
     * name, so it needs that option, and one that makes no attack: an option holds an attack or a save action. Of the
     * traits, those are played that happen at the monster's death or at the start of another creature's turn, and they cost nothing.
     */
    private static Optional<SaveAction.Cost> cost(MonsterMechanics.SaveAction transcribed, MonsterMechanics mechanics) {
        return switch (transcribed.section()) {
            case MonsterFidelity.SECTION_ACTION -> Optional.of(SaveAction.Cost.ACTION);
            case MonsterFidelity.SECTION_BONUS_ACTION -> Optional.of(SaveAction.Cost.BONUS_ACTION);
            case MonsterFidelity.SECTION_LEGENDARY_ACTION -> mechanics.legendaryOptions().stream()
                    .filter(o -> o.name().equals(transcribed.name()) && o.attacks().isEmpty())
                    .findFirst()
                    .map(o -> SaveAction.Cost.LEGENDARY);
            case MonsterFidelity.SECTION_TRAIT ->
                    transcribed.onDeath() || transcribed.aura() != null ? Optional.of(SaveAction.Cost.NOTHING) : Optional.empty();
            default -> Optional.empty();
        };
    }

    /** The seed row the transcription is about: the row of its section and name that is not an attack roll. */
    private static Optional<ActionRow> seedRow(MonsterMechanics.SaveAction transcribed, List<ActionRow> rows) {
        return rows.stream()
                .filter(r -> r.attackKind() == null && r.actionName().equals(transcribed.name())
                        && r.actionSection().replace('_', '-').equals(transcribed.section()))
                .findFirst();
    }

    /** The seed's damage rows without those an ordinary failed save does not deal. */
    private static List<DamageRow> damageOfAFailedSave(MonsterMechanics.SaveAction transcribed, List<DamageRow> all) {
        List<DamageRow> rows = new ArrayList<>();
        for (int i = 0; i < all.size(); i++) {
            if (!transcribed.conditionalDamage().contains(i)) {
                rows.add(all.get(i));
            }
        }
        return rows;
    }

    private static Area area(MonsterMechanics.SaveAction transcribed) {
        return switch (transcribed.shape()) {
            case CONE -> new Area.Cone(transcribed.sizeFt());
            case LINE -> new Area.Line(transcribed.sizeFt(), transcribed.widthFt());
            case EMANATION -> new Area.Emanation(transcribed.sizeFt());
            case SPHERE -> new Area.Sphere(transcribed.sizeFt(), transcribed.rangeFt());
            case SINGLE -> new Area.Single(transcribed.rangeFt());
        };
    }

    /** How often the seed says the row can be used. */
    static SaveAction.Usage usage(ActionRow seed) {
        if (seed.rechargeMin() != null) {
            return new SaveAction.Usage.Recharge(seed.rechargeMin());
        }
        return seed.usesPerDay() != null ? new SaveAction.Usage.PerDay(seed.usesPerDay()) : new SaveAction.Usage.AtWill();
    }
}
