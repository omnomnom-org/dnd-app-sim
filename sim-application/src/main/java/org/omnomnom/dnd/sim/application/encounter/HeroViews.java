package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.Optional;
import org.omnomnom.dnd.sim.application.evaluation.GenomeInput;
import org.omnomnom.dnd.sim.domain.combat.Combatant;
import org.omnomnom.dnd.sim.domain.combat.spell.Spell;
import org.omnomnom.dnd.sim.domain.content.build.CasterPackage;
import org.omnomnom.dnd.sim.domain.content.build.ClassKit;
import org.omnomnom.dnd.sim.domain.content.build.FightingStyle;
import org.omnomnom.dnd.sim.domain.content.build.HeroFidelity;
import org.omnomnom.dnd.sim.domain.content.build.ItemChoices;
import org.omnomnom.dnd.sim.domain.content.build.Role;
import org.omnomnom.dnd.sim.domain.content.equipment.ArmorInfo;
import org.omnomnom.dnd.sim.domain.content.equipment.WeaponInfo;
import org.omnomnom.dnd.sim.domain.content.item.ItemEffect;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;
import org.omnomnom.dnd.sim.domain.opt.genome.BuildClass;
import org.omnomnom.dnd.sim.domain.opt.genome.Genome;
import org.omnomnom.dnd.sim.domain.opt.genome.Genomes;
import org.omnomnom.dnd.sim.domain.opt.genome.HeroKits;
import org.omnomnom.dnd.sim.domain.opt.genome.MartialCatalog;

/** Writes down what a built hero is, asked of the hero and its kit rather than worked out again from the request. */
final class HeroViews {

    /** The level a hero has a subclass from. */
    private static final int SUBCLASS_LEVEL = 3;

    /** The level from which a score above 20 is something a hero can reach by the rules. */
    private static final int EPIC_BOON_LEVEL = 19;

    private static final int USUAL_HIGHEST_SCORE = 20;
    private static final String MAGE_ARMOR = "mage-armor";
    private static final String DIVINE_SMITE = "divine-smite";

    private HeroViews() {}

    /** The gear the built hero holds, as far as the answer names it. */
    private record Held(String weaponName, String armorName, boolean shield, boolean twoHanded) {}

    static HeroView of(PartyMemberSpec.Hero spec, Genome played, MartialCatalog own, Combatant hero) {
        BuildClass c = played.classSlug();
        ClassKit kit = own.kitFor(c);
        AbilityScores scores = Genomes.abilitiesAt(played, own);
        ItemChoices items = HeroItemCheck.choicesOf(spec, own.items());
        boolean shieldItem = HeroItemCheck.putsShieldOn(items);
        Held held = held(played, kit, shieldItem);
        List<HeroView.SpellEntry> spells = spells(c, kit, hero);
        String subclass = subclass(spec, kit);
        return new HeroView(c, subclass, List.of(new HeroView.ClassEntry(c, spec.level(), subclass)), scores,
                held.weaponName(), held.armorName(), held.shield(), held.twoHanded(), style(played),
                hero.maxHp(), hero.ac(), hero.speedFt(), spells, from(spec, played, !spells.isEmpty(), items),
                notes(spec, played, own, held.armorName(), scores, kit.castMageArmor(hero)),
                FidelityReport.of(features(spec, c, own), FidelityReport.Feats.NONE), null, null, null, null, null, null);
    }

    /** How much of the class features the hero has at its level is played. */
    static HeroFidelity features(PartyMemberSpec.Hero spec, BuildClass c, MartialCatalog own) {
        return HeroFidelity.of(own.featureFidelity(), c.code(), subclass(spec, own.kitFor(c)), spec.level());
    }

    private static String subclass(PartyMemberSpec.Hero spec, ClassKit kit) {
        return spec.level() >= SUBCLASS_LEVEL ? kit.subclass() : null;
    }

    /** A caster holds the gear of its package and a monk its Unarmed Strike, whatever the genome says of them. */
    private static Held held(Genome played, ClassKit kit, boolean shieldItem) {
        if (kit.isCaster()) {
            CasterPackage pkg = kit.casterPackage();
            ArmorInfo armor = kit.armorFor(Genomes.abilitiesFrom(played.abilityAssignment()));
            return new Held(pkg.weapon().name(), armor == null ? null : armor.name(), pkg.shield() || shieldItem, false);
        }
        if (played.classSlug() == BuildClass.MONK) {
            return new Held(WeaponInfo.UNARMED_STRIKE, null, false, false);
        }
        return new Held(played.weaponName(), played.armorName(), played.shield(), played.twoHanded());
    }

    private static FightingStyle style(Genome played) {
        return ownGear(played.classSlug()) ? played.fightingStyle() : null;
    }

    /** Whether the hero of the class holds what its genome says. */
    private static boolean ownGear(BuildClass c) {
        return !c.isCaster() && c != BuildClass.MONK;
    }

    private static List<HeroView.SpellEntry> spells(BuildClass c, ClassKit kit, Combatant hero) {
        // The lists are those of the class. What a species brings, the entries of its traits tell of.
        Set<String> ofTheClass = kit.classSpells();
        List<String> cantrips = hero.cantrips().stream().map(Spell::id).filter(ofTheClass::contains).toList();
        List<String> prepared = new ArrayList<>();
        List<String> always = new ArrayList<>();
        List<String> arcanum = new ArrayList<>();
        Set<String> withoutSlot = castWithoutSlot(kit);
        for (String id : hero.spells().stream().map(Spell::id).filter(ofTheClass::contains).toList()) {
            if (withoutSlot.contains(id)) {
                arcanum.add(id);
            } else if (kit.alwaysPrepared().contains(id)) {
                always.add(id);
            } else {
                prepared.add(id);
            }
        }
        if (kit.castMageArmor(hero) && !prepared.contains(MAGE_ARMOR)) {
            prepared.add(MAGE_ARMOR);
        }
        if (hero.features().stream().anyMatch(f -> DIVINE_SMITE.equals(f.id()))) {
            always.add(DIVINE_SMITE);
        }
        if (cantrips.isEmpty() && prepared.isEmpty() && always.isEmpty() && arcanum.isEmpty()) {
            return List.of();
        }
        return List.of(new HeroView.SpellEntry(c, cantrips, List.copyOf(prepared), List.copyOf(always), null,
                arcanum.isEmpty() ? null : List.copyOf(arcanum), null, null));
    }

    /** The ids of the spells of its class the hero casts without a slot: a warlock's Mystic Arcanum. */
    private static Set<String> castWithoutSlot(ClassKit kit) {
        CasterPackage pkg = kit.casterPackage();
        return pkg == null ? Set.of()
                : pkg.freeCasts().stream().map(cast -> cast.spell().id()).collect(Collectors.toUnmodifiableSet());
    }

    /** An item that is the hero's armor, or a shield, is the person's choice of both. */
    private static HeroView.From from(PartyMemberSpec.Hero spec, Genome played, boolean casts, ItemChoices items) {
        GenomeInput given = spec.genome();
        HeroView.Source filled = spec.role() == null ? HeroView.Source.STANDARD : HeroView.Source.ROLE;
        HeroView.Source gear = ownGear(given.classSlug()) ? filled : HeroView.Source.STANDARD;
        boolean ownScores =
                spec.abilityScores() != null || spec.baseScores() != null || given.abilityAssignment() != null;
        boolean ownStyle = given.fightingStyle() != null && given.fightingStyle() == played.fightingStyle();
        boolean armorItem = items.items().stream()
                .anyMatch(item -> item.effects().stream().anyMatch(ItemEffect.IsArmor.class::isInstance));
        return new HeroView.From(
                ownScores ? HeroView.Source.USER : filled,
                userElse(given.weaponName(), gear),
                armorItem ? HeroView.Source.USER : userElse(given.armorName(), HeroView.Source.STANDARD),
                HeroItemCheck.putsShieldOn(items) ? HeroView.Source.USER : userElse(given.shield(), gear),
                userElse(given.twoHanded(), gear),
                ownStyle ? HeroView.Source.USER : gear,
                casts ? HeroView.Source.STANDARD : null,
                spec.namesSpecies() ? HeroView.Source.USER : null,
                spec.namesMasteries() ? HeroView.Source.USER : null);
    }

    private static HeroView.Source userElse(Object given, HeroView.Source filled) {
        return given != null ? HeroView.Source.USER : filled;
    }

    private static List<HeroView.Note> notes(
            PartyMemberSpec.Hero spec, Genome played, MartialCatalog own, String armorName, AbilityScores scores,
            boolean mageArmor) {
        List<HeroView.Note> notes = new ArrayList<>();
        FightingStyle sent = spec.genome().fightingStyle();
        if (sent != null && sent != played.fightingStyle()) {
            notes.add(new HeroView.Note("fightingStyle", "settled",
                    "a Champion of this level plays every Fighting Style that helps it, whichever is named; you named "
                            + sent.code() + ", the hero is shown with " + played.fightingStyle().code()));
        }
        if (spec.abilityScores() != null && spec.level() < EPIC_BOON_LEVEL) {
            addHighScores(notes, spec.abilityScores());
        }
        if (armorName != null && own.kitFor(played.classSlug()).asWorn(own.armorByName(armorName)).isTooHeavyFor(scores.str())) {
            notes.add(new HeroView.Note("armorName", "unusual",
                    armorName + " is too heavy for a Strength of " + scores.str() + ": the hero moves 10 ft slower"));
        }
        if (mageArmor) {
            notes.add(new HeroView.Note("ac", MAGE_ARMOR,
                    "Mage Armor is cast before the fight: Armor Class 13 plus Dexterity, for one level 1 slot."));
        }
        if (spec.role() != null) {
            addRoleNotes(notes, played.classSlug(), spec);
        }
        return List.copyOf(notes);
    }

    private static void addHighScores(List<HeroView.Note> notes, AbilityScores sheet) {
        for (Ability ability : Ability.values()) {
            if (sheet.get(ability) > USUAL_HIGHEST_SCORE) {
                notes.add(new HeroView.Note("abilityScores." + ability.code(), "unusual", "a score of " + sheet.get(ability)
                        + " is above 20, which the levels alone do not give below level 19"));
            }
        }
    }

    private static void addRoleNotes(List<HeroView.Note> notes, BuildClass c, PartyMemberSpec.Hero spec) {
        Role role = spec.role();
        notChosen(spec).ifPresent(text -> notes.add(new HeroView.Note("role", "role-incomplete", text)));
        Genome row = HeroKits.forRole(c, role).orElseThrow();
        List<Role> alike = HeroKits.roles(c).stream()
                .filter(other -> HeroKits.forRole(c, other).orElseThrow().equals(row))
                .toList();
        if (alike.size() > 1) {
            notes.add(new HeroView.Note("role", "role-same-hero",
                    "the " + c.code() + " plays " + HeroResolver.named(alike) + " with the same scores and gear"));
        }
    }

    /** What a role would choose and nobody has, leaving out what the person named; empty if nothing is left. */
    private static Optional<String> notChosen(PartyMemberSpec.Hero spec) {
        List<String> missing = new ArrayList<>();
        if (spec.feats().isEmpty()) {
            missing.add("feats");
        }
        if (!spec.namesItems()) {
            missing.add("items");
        }
        if (!spec.namesSpecies()) {
            missing.add("species");
        }
        if (missing.equals(List.of("species"))) {
            return Optional.of("the species of the role is not chosen yet");
        }
        if (missing.isEmpty()) {
            return Optional.empty();
        }
        String last = missing.removeLast();
        String what = missing.isEmpty() ? last : String.join(", ", missing) + " and " + last;
        return Optional.of(what + " of the role are not chosen yet");
    }
}
