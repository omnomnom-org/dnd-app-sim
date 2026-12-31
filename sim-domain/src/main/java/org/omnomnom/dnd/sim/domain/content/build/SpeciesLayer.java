package org.omnomnom.dnd.sim.domain.content.build;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.combat.CombatantSpec;
import org.omnomnom.dnd.sim.domain.combat.Feature;
import org.omnomnom.dnd.sim.domain.combat.FeatureFactory;
import org.omnomnom.dnd.sim.domain.combat.HeroHabits;
import org.omnomnom.dnd.sim.domain.combat.Recharge;
import org.omnomnom.dnd.sim.domain.combat.ResourceIds;
import org.omnomnom.dnd.sim.domain.combat.ResourceSpec;
import org.omnomnom.dnd.sim.domain.combat.SaveAction;
import org.omnomnom.dnd.sim.domain.combat.SpecialMove;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell.CastingTime;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellKind;
import org.omnomnom.dnd.sim.domain.combat.spell.SpellcastingSpec;
import org.omnomnom.dnd.sim.domain.content.feature.AdrenalineRushFeature;
import org.omnomnom.dnd.sim.domain.content.feature.FalseLifeFeature;
import org.omnomnom.dnd.sim.domain.content.feature.GiftOfAHit;
import org.omnomnom.dnd.sim.domain.content.feature.HellishRebukeFeature;
import org.omnomnom.dnd.sim.domain.content.feature.HeroicInspirationFeature;
import org.omnomnom.dnd.sim.domain.content.feature.HillsTumbleFeature;
import org.omnomnom.dnd.sim.domain.content.feature.LuckFeature;
import org.omnomnom.dnd.sim.domain.content.feature.PowerfulBuildFeature;
import org.omnomnom.dnd.sim.domain.content.feature.RelentlessEnduranceFeature;
import org.omnomnom.dnd.sim.domain.content.feature.SaveAdvantageFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StonesEnduranceFeature;
import org.omnomnom.dnd.sim.domain.content.feature.StormsThunderFeature;
import org.omnomnom.dnd.sim.domain.content.species.Species;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesChoice;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesOption;
import org.omnomnom.dnd.sim.domain.content.species.SpeciesRules;
import org.omnomnom.dnd.sim.domain.content.spell.SpellCatalog;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.Condition;
import org.omnomnom.dnd.sim.domain.core.CoreRules;
import org.omnomnom.dnd.sim.domain.core.DamageResponse;
import org.omnomnom.dnd.sim.domain.core.DamageType;
import org.omnomnom.dnd.sim.domain.dice.Dice;
import org.omnomnom.dnd.sim.domain.grid.Area;

/**
 * What a species lays over a finished hero: Hit Points, Speed, Resistance, traits and their uses. The class is built first, as
 * it is without a species, so that nothing of the hero moves but what its traits give it. Its features come after those of the
 * class, which are asked first: a raging orc tries Relentless Rage before Relentless Endurance, and a human spends its Heroic
 * Inspiration after Indomitable.
 */
final class SpeciesLayer {

    private static final int HELLISH_REBUKE_LEVEL = 3;
    private static final int FALSE_LIFE_LEVEL = 3;
    private static final int HOLD_PERSON_LEVEL = 5;
    /**
     * The cantrip of the abyssal tiefling. It stands here and not in the catalog of spells, which is what a wizard or a druid may
     * name and what the optimizer picks from: whether they get it is not for this class to say.
     */
    private static final Spell POISON_SPRAY = new Spell(SpellCatalog.POISON_SPRAY_ID, "Poison Spray", 0, CastingTime.ACTION, 30, false,
            SpellKind.AttackDamage.of(Spell.cantripDice(1, 12), DamageType.POISON));
    private static final int MISTY_STEP_LEVEL = 5;
    private static final int MISTY_STEP_SPELL_LEVEL = 2;
    /** How far Misty Step and Cloud's Jaunt go. */
    private static final int STEP_FT = 30;
    private static final int BREATH_CONE_FT = 15;
    private static final int BREATH_LINE_FT = 30;
    private static final int BREATH_LINE_WIDTH_FT = 5;

    private SpeciesLayer() {}

    /**
     * @param habits the hero's habits, which what its species adds follows like the rest of what it casts
     * @param carried what it has its hands on
     */
    static CombatantSpec lay(CombatantSpec hero, SpeciesChoice choice, HeroHabits habits, HabitCasting.Carried carried) {
        List<FeatureFactory> features = new ArrayList<>();
        List<ResourceSpec> pools = new ArrayList<>(hero.resources());
        List<SpecialMove> moves = new ArrayList<>(hero.specialMoves());
        traits(choice, hero, habits.freeHands() && carried.bothHandsFull(), features, pools);
        steps(choice, hero, moves, pools);
        falseLife(choice, hero, features, pools);
        SpellcastingSpec casting = casting(choice, hero, pools);
        if (casting != null) {
            casting = HabitCasting.of(casting, habits, carried);
        }
        List<FeatureFactory> all = new ArrayList<>(hero.features());
        all.addAll(features);
        return hero.toBuilder()
                .maxHp(hero.maxHp() + (choice.species() == Species.DWARF ? hero.level() : 0))
                .speedFt(hero.speedFt() + choice.extraSpeedFt())
                .damageResponses(responses(hero, choice))
                .features(all)
                .resources(pools)
                .inPlaceOfAnAttack(breaths(hero, choice))
                .specialMoves(moves)
                .spellcasting(casting)
                .build();
    }

    /** The hero's own responses and the Resistance of its species, which adds nothing to one it has already. */
    private static Map<DamageType, DamageResponse> responses(CombatantSpec hero, SpeciesChoice choice) {
        Map<DamageType, DamageResponse> responses = new EnumMap<>(DamageType.class);
        responses.putAll(hero.damageResponses());
        choice.resistance().ifPresent(type -> responses.putIfAbsent(type, DamageResponse.RESISTANT));
        return responses;
    }

    private static void traits(
            SpeciesChoice choice, CombatantSpec hero, boolean handsFull, List<FeatureFactory> features, List<ResourceSpec> pools) {
        switch (choice.species()) {
            case DWARF -> features.add(shared(against("dwarven-resilience", Condition.POISONED)));
            case ELF -> features.add(shared(against("fey-ancestry", Condition.CHARMED)));
            case GNOME -> features.add(shared(
                    new SaveAdvantageFeature("gnomish-cunning", Set.of(), EnumSet.of(Ability.INT, Ability.WIS, Ability.CHA))));
            case GOLIATH -> {
                features.add(shared(new PowerfulBuildFeature()));
                ancestry(choice.picked()).ifPresent(gift -> {
                    features.add(gift);
                    pools.add(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, CoreRules.proficiencyBonus(hero.level())));
                });
            }
            case HALFLING -> {
                features.add(shared(against("brave", Condition.FRIGHTENED)));
                features.add(shared(new LuckFeature()));
            }
            case HUMAN -> {
                features.add(shared(new HeroicInspirationFeature()));
                pools.add(ResourceSpec.longRest(ResourceIds.HEROIC_INSPIRATION, 1));
            }
            case ORC -> {
                int proficiency = CoreRules.proficiencyBonus(hero.level());
                features.add(shared(new AdrenalineRushFeature(proficiency)));
                pools.add(new ResourceSpec(ResourceIds.ADRENALINE_RUSH, proficiency, Recharge.FULL, Recharge.FULL));
                features.add(shared(new RelentlessEnduranceFeature()));
                pools.add(ResourceSpec.longRest(ResourceIds.RELENTLESS_ENDURANCE, 1));
            }
            case TIEFLING -> {
                if (choice.picked() == SpeciesOption.INFERNAL && hero.level() >= HELLISH_REBUKE_LEVEL) {
                    features.add(shared(new HellishRebukeFeature(spellSaveDc(hero), handsFull)));
                    pools.add(ResourceSpec.longRest(HellishRebukeFeature.ID, 1));
                }
            }
            case DRAGONBORN -> pools.add(ResourceSpec.longRest(ResourceIds.BREATH_WEAPON, CoreRules.proficiencyBonus(hero.level())));
        }
    }

    /** The teleports that a species gives for a Bonus Action: Cloud's Jaunt, and a high elf's Misty Step. */
    private static void steps(SpeciesChoice choice, CombatantSpec hero, List<SpecialMove> moves, List<ResourceSpec> pools) {
        if (choice.species() == Species.GOLIATH && choice.picked() == SpeciesOption.CLOUDS_JAUNT) {
            moves.add(new SpecialMove.Teleport("Cloud's Jaunt", SaveAction.Cost.BONUS_ACTION, STEP_FT,
                    new SaveAction.Usage.Pool(ResourceIds.GIANT_ANCESTRY), 0, true));
            pools.add(ResourceSpec.longRest(ResourceIds.GIANT_ANCESTRY, CoreRules.proficiencyBonus(hero.level())));
        }
        if (choice.species() == Species.ELF && choice.picked() == SpeciesOption.HIGH_ELF && hero.level() >= MISTY_STEP_LEVEL) {
            moves.add(new SpecialMove.Teleport("Misty Step", SaveAction.Cost.BONUS_ACTION, STEP_FT,
                    new SaveAction.Usage.Pool(ResourceIds.MISTY_STEP), MISTY_STEP_SPELL_LEVEL, true));
            pools.add(ResourceSpec.longRest(ResourceIds.MISTY_STEP, 1));
        }
    }

    /** False Life of the chthonic tiefling, which everybody casts who has it: it asks for no attack roll and no difficulty. */
    private static void falseLife(SpeciesChoice choice, CombatantSpec hero, List<FeatureFactory> features, List<ResourceSpec> pools) {
        if (choice.option() == SpeciesOption.CHTHONIC && hero.level() >= FALSE_LIFE_LEVEL) {
            features.add(shared(new FalseLifeFeature()));
            pools.add(ResourceSpec.longRest(FalseLifeFeature.ID, 1));
        }
    }

    /**
     * What the hero casts with what its species adds: a cantrip, if it holds it not already, and Hold Person with one casting
     * without a slot. Only a hero that casts spells for its class casts these; for any other this is what it casts, or null.
     */
    private static SpellcastingSpec casting(SpeciesChoice choice, CombatantSpec hero, List<ResourceSpec> pools) {
        SpellcastingSpec own = hero.spellcasting();
        if (own == null || choice.option() == null) {
            return own;
        }
        List<Spell> cantrips = new ArrayList<>(own.cantrips());
        List<Spell> spells = new ArrayList<>(own.spells());
        cantrip(choice).ifPresent(brought -> addIfNew(cantrips, brought));
        if (choice.option() == SpeciesOption.ABYSSAL && hero.level() >= HOLD_PERSON_LEVEL) {
            addIfNew(spells, SpellCatalog.HOLD_PERSON);
            pools.add(ResourceSpec.longRest(SpellCatalog.HOLD_PERSON.id(), 1));
        }
        return new SpellcastingSpec(own.ability(), own.slots(), cantrips, spells, own.shortRestSlots());
    }

    /** The cantrip of a lineage or a legacy that is played; a high elf's is the one that was named for it. */
    private static Optional<Spell> cantrip(SpeciesChoice choice) {
        return switch (choice.picked()) {
            case INFERNAL -> Optional.of(SpellCatalog.FIRE_BOLT);
            case ABYSSAL -> Optional.of(POISON_SPRAY);
            case HIGH_ELF -> choice.cantrip().grade().isPlayed()
                    ? Optional.of(SpellCatalog.byId(choice.cantrip().slug()))
                    : Optional.empty();
            default -> Optional.empty();
        };
    }

    private static void addIfNew(List<Spell> held, Spell brought) {
        if (held.stream().noneMatch(spell -> spell.id().equals(brought.id()))) {
            held.add(brought);
        }
    }

    /**
     * A dragonborn's Breath Weapon, as a Cone and as a Line, which draw on one pool; nothing for anybody else. The seed: "When
     * you take the Attack action on your turn, you can replace one of your attacks with an exhalation of magical energy".
     */
    private static List<SaveAction> breaths(CombatantSpec hero, SpeciesChoice choice) {
        if (choice.species() != Species.DRAGONBORN) {
            return List.of();
        }
        DamageType type = choice.picked().damage().orElseThrow();
        return List.of(
                breath("Breath Weapon, cone", new Area.Cone(BREATH_CONE_FT), hero, type),
                breath("Breath Weapon, line", new Area.Line(BREATH_LINE_FT, BREATH_LINE_WIDTH_FT), hero, type));
    }

    private static SaveAction breath(String name, Area area, CombatantSpec hero, DamageType type) {
        int dc = 8 + hero.abilities().modifier(Ability.CON) + CoreRules.proficiencyBonus(hero.level());
        return new SaveAction(name, SaveAction.Cost.ACTION, area, Ability.DEX, dc, Dice.of(SpeciesRules.breathDice(hero.level()), 10),
                type, List.of(), true, false, new SaveAction.Usage.Pool(ResourceIds.BREATH_WEAPON), List.of(), null, null);
    }

    /** The goliath's gift of Giant Ancestry, where it is played. */
    private static Optional<FeatureFactory> ancestry(SpeciesOption gift) {
        return switch (gift) {
            case FIRES_BURN -> Optional.of(GiftOfAHit::firesBurn);
            case FROSTS_CHILL -> Optional.of(GiftOfAHit::frostsChill);
            case HILLS_TUMBLE -> Optional.of(shared(new HillsTumbleFeature()));
            case STONES_ENDURANCE -> Optional.of(shared(new StonesEnduranceFeature()));
            case STORMS_THUNDER -> Optional.of(shared(new StormsThunderFeature()));
            default -> Optional.empty();
        };
    }

    /**
     * The difficulty of the saves against the spells of a lineage or legacy: by the ability of the hero's class where it
     * casts spells, and else by the best of Intelligence, Wisdom and Charisma, which a species lets its member choose.
     */
    private static int spellSaveDc(CombatantSpec hero) {
        int ability = hero.spellcasting() != null
                ? hero.abilities().modifier(hero.spellcasting().ability())
                : Math.max(hero.abilities().modifier(Ability.CHA),
                        Math.max(hero.abilities().modifier(Ability.INT), hero.abilities().modifier(Ability.WIS)));
        return 8 + CoreRules.proficiencyBonus(hero.level()) + ability;
    }

    private static FeatureFactory shared(Feature stateless) {
        return FeatureFactory.shared(stateless);
    }

    private static Feature against(String id, Condition condition) {
        return new SaveAdvantageFeature(id, Set.of(condition), Set.of());
    }
}
