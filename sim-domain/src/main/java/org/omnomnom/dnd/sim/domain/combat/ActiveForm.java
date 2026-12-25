package org.omnomnom.dnd.sim.domain.combat;

import java.util.List;
import java.util.stream.Stream;
import org.omnomnom.dnd.sim.domain.core.Ability;
import org.omnomnom.dnd.sim.domain.core.AbilityScores;

/**
 * The form of a Beast that a creature has taken. The seed, Wild Shape: "Your game statistics are replaced by the Beast's stat
 * block, but you retain your creature type; Hit Points; Hit Point Dice; Intelligence, Wisdom, and Charisma scores; class
 * features; languages; and feats."
 *
 * @param beast the stat block of the Beast, as a monster of its kind is made from
 * @param abilities the Beast's Strength, Dexterity and Constitution, and the creature's own other three
 * @param features the creature's own, and after them the Beast's traits
 */
public record ActiveForm(CombatantSpec beast, AbilityScores abilities, List<Feature> features) {

    public ActiveForm {
        features = List.copyOf(features);
    }

    /** The form of this Beast on a creature with these scores and features of its own. */
    static ActiveForm of(CombatantSpec beast, AbilityScores own, List<Feature> ownFeatures) {
        AbilityScores body = beast.abilities();
        return new ActiveForm(
                beast,
                new AbilityScores(body.str(), body.dex(), body.con(), own.intelligence(), own.wis(), own.cha()),
                Stream.concat(ownFeatures.stream(), beast.features().stream().map(FeatureFactory::create)).toList());
    }

    /** The saving throw modifier in the Beast's stat block. */
    int saveBonus(Ability ability) {
        return beast.saveBonuses().getOrDefault(ability, beast.abilities().modifier(ability));
    }
}
