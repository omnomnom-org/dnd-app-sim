package org.omnomnom.dnd.sim.adapter.out.content;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.omnomnom.dnd.sim.adapter.out.content.MonsterMechanicsGenerator.Row;

/**
 * What the grammar reads of a hit and of a failed save: every sentence it knows, in a stat block that has it; and that
 * a sentence it does not know, to its last word, is handed back whole and leaves nothing half-read.
 */
class EffectGrammarTest {

    private static final Map<String, List<Row>> SEED = MonsterMechanicsGenerator.readStatBlocks();

    private static String json(String singleQuoted) {
        return singleQuoted.replace('\'', '"');
    }

    /** What the generator makes of an attack of the seeds. */
    private static String attack(String slug, String name) {
        Row row = SEED.get(slug).stream().filter(r -> r.isAttack() && r.name().equals(name)).findFirst().orElseThrow();
        return MonsterMechanicsGenerator.beyondDamage(slug, row.text()).orElseThrow().path(EffectsReader.ON_HIT).toString().replace('"', '\'');
    }

    // ---- every sentence it knows --------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource(delimiter = '|', quoteCharacter = '"', textBlock = """
            brown-bear | Claw | [{'conditions':['prone']}]
            mastiff | Bite | [{'conditions':['prone']}]
            tarrasque | Tail | [{'conditions':['prone']}]
            bugbear-warrior | Grab | [{'conditions':['grappled'],'escapeDc':12}]
            chuul | Pincer | [{'conditions':['grappled'],'escapeDc':14,'limbs':2}]
            aboleth | Tentacle | [{'conditions':['grappled'],'escapeDc':14,'limbs':4}]
            barbed-devil | Claws | [{'conditions':['grappled'],'escapeDc':13}]
            griffon | Rend | [{'conditions':['grappled'],'escapeDc':14}]
            giant-octopus | Tentacles | [{'conditions':['grappled','restrained'],'escapeDc':13}]
            kraken | Tentacle | [{'conditions':['grappled','restrained'],'escapeDc':20,'limbs':10}]
            remorhaz | Bite | [{'conditions':['grappled','restrained'],'escapeDc':17}]
            roc | Talons | [{'conditions':['grappled','restrained'],'escapeDc':19}]
            crocodile | Bite | [{'conditions':['grappled','restrained'],'escapeDc':12}]
            tyrannosaurus-rex | Bite | [{'conditions':['grappled','restrained'],'escapeDc':17,'sparedFrom':'Tail'}]
            mimic | Pseudopod | [{'conditions':['grappled'],'escapeDc':13,'escapeAtDisadvantage':true}]
            wyvern | Sting | [{'conditions':['poisoned'],'until':'start-of-source-turn'}]
            couatl | Bite | [{'conditions':['poisoned'],'until':'end-of-source-turn'}]
            hill-giant | Trash Lob | [{'conditions':['poisoned'],'until':'end-of-target-turn'}]
            storm-giant | Thunderbolt | [{'conditions':['blinded','deafened'],'until':'start-of-source-turn'}]
            ghoul | Claw | [{'save':{'ability':'con','dc':10},'conditions':['paralyzed'],'until':'end-of-target-turn'}]
            ghast | Claw | [{'save':{'ability':'con','dc':10},'conditions':['paralyzed'],'until':'end-of-target-turn'}]
            bone-devil | Infernal Sting | [{'conditions':['poisoned'],'until':'start-of-source-turn','noHealing':true}]
            bearded-devil | Beard | [{'conditions':['poisoned'],'until':'start-of-source-turn','noHealing':true}]
            ettin | Morningstar | [{'until':'end-of-target-turn','nextAttack':'disadvantage'}]
            worg | Bite | [{'until':'start-of-source-turn','nextAttackAgainst':'advantage'}]
            pirate-captain | Rapier | [{'until':'end-of-this-turn','ownNextAttack':'advantage'}]
            frost-giant | Great Bow | [{'until':'end-of-target-turn','speed':-10}]
            merfolk-skirmisher | Ocean Spear | [{'until':'end-of-target-turn','speed':-10}]
            balor | Lightning Blade | [{'until':'start-of-source-turn','noReactions':true}]
            balor | Flame Whip | [{'move':{'way':'toward','ft':25},'conditions':['prone']}]
            fire-giant | Hammer Throw | [{'move':{'way':'away','ft':15},'until':'end-of-target-turn','nextAttack':'disadvantage'}]
            merrow | Harpoon | [{'move':{'way':'toward','ft':15}}]
            satyr | Hooves | [{'move':{'way':'away','ft':10}}]
            shambling-mound | Charged Tendril | [{'move':{'way':'toward','ft':5}}]
            tough-boss | Warhammer | [{'move':{'way':'away','ft':10}}]
            """)
    void readsWhatAHitDoes(String slug, String name, String effects) {
        assertThat(attack(slug, name)).isEqualTo(effects);
    }

    /** The bearded devil's glaive and the pit fiend's bite ask for a save in their own words, and what follows costs Hit Points turn by turn. */
    @Test
    void readsWhatAHitCostsAtTheStartOfEachTurn() {
        assertThat(attack("bearded-devil", "Infernal Glaive")).isEqualTo("[{'save':{'ability':'con','dc':12},"
                + "'damage':{'dice':'1d10','wound':'infernal wound'},'until':'minute','endsOn':['healing']}]");
        assertThat(attack("pit-fiend", "Bite")).isEqualTo("[{'save':{'ability':'con','dc':21},'conditions':['poisoned'],'repeat':true,"
                + "'noHealing':true,'damage':{'dice':'6d6','type':'poison'},'until':'minute'}]");
    }

    private static final String WOUND = "The target receives an infernal wound. While wounded, the target loses 5 (1d10) Hit Points at the start of each of its turns. ";
    private static final String WOUND_CLOSES = "The wound closes after 1 minute, after a spell restores Hit Points to the target, or after the target or a "
            + "creature within 5 feet of it takes an action to stanch the wound, doing so by succeeding on a DC 12 Wisdom (Medicine) check.";

    @Test
    void readsAWoundWithWhatClosesIt() {
        String wound = "[{'damage':{'dice':'1d10','wound':'infernal wound'},'until':'minute','endsOn':['healing']}]";
        assertThat(failure("horned-devil", WOUND + WOUND_CLOSES)).isEqualTo(wound);
        assertThat(failure("horned-devil", ", and " + WOUND.replace("The target receives an infernal wound", "the target receives an infernal wound if it doesn't have one")
                + WOUND_CLOSES)).isEqualTo(wound);
        assertThat(failure("vrock", "The target has the Poisoned condition and repeats the save at the end of each of its turns, ending the effect on itself on "
                + "a success. While Poisoned, the target takes 5 (1d10) Poison damage at the start of each of its turns. Emptying a flask of Holy Water on the "
                + "target ends the effect early.")).isEqualTo("[{'conditions':['poisoned'],'repeat':true,'damage':{'dice':'1d10','type':'poison'}}]");
    }

    /** A wound is not read without what closes it, nor what closes it without a wound; and no other effect's words are a wound's. */
    @ParameterizedTest
    @ValueSource(strings = {
        WOUND,
        WOUND + "The wound closes after 1 minute.",
        WOUND_CLOSES,
        "The target receives an infernal wound. " + WOUND_CLOSES,
        WOUND + "At the end of each of its turns, the target repeats the save, ending the effect on itself on a success.",
        "While Poisoned, the target takes 5 (1d10) Poison damage at the start of each of its turns.",
        "Emptying a flask of Holy Water on the target ends the effect early."})
    void whatOneSentenceOfAWoundLeavesOpenIsNotGuessed(String text) {
        EffectGrammar.Reading reading = EffectGrammar.read("horned-devil", text);
        assertThat(reading.effects()).isEmpty();
        assertThat(String.join(" ", reading.unread())).isEqualTo(text.strip());
    }

    /** "If the target ... doesn't already have an infernal wound, it is subjected to the following effect": which has to be one. */
    @Test
    void onlyAWoundIsKeptFromTheWounded() {
        String spared = "If the target is a creature and doesn't already have an infernal wound, it is subjected to the following effect. "
                + "Constitution Saving Throw: DC 12. Failure: ";
        assertThat(EffectGrammar.read("bearded-devil", ". " + spared + WOUND + WOUND_CLOSES).unread()).isEmpty();
        String other = spared + "The target has the Prone condition.";
        EffectGrammar.Reading reading = EffectGrammar.read("bearded-devil", ". " + other);
        assertThat(reading.effects()).isEmpty();
        assertThat(String.join(" ", reading.unread())).isEqualTo(other);
    }

    private static String failure(String slug, String text) {
        EffectGrammar.Reading reading = EffectGrammar.read(slug, text);
        assertThat(reading.unread()).as(text).isEmpty();
        return reading.effects().toString().replace('"', '\'');
    }

    @Test
    void readsWhatAFailedSaveDoes() {
        assertThat(failure("chuul", "The target has the Poisoned condition and repeats the save at the end of each of its turns, ending the effect "
                        + "on itself on a success. After 1 minute, it succeeds automatically. While Poisoned, the target has the Paralyzed condition."))
                .isEqualTo("[{'conditions':['poisoned','paralyzed'],'repeat':true,'until':'minute','hangsOn':'poisoned'}]");
        assertThat(failure("quasit", "The target has the Frightened condition. At the end of each of its turns, the target repeats the save, ending "
                        + "the effect on itself on a success. After 1 minute, it succeeds automatically."))
                .isEqualTo("[{'conditions':['frightened'],'repeat':true,'until':'minute'}]");
        assertThat(failure("sphinx-of-valor", "The target has the Paralyzed condition, and it repeats the save at the end of each of its turns, "
                        + "ending the effect on itself on a success.")).isEqualTo("[{'conditions':['paralyzed'],'repeat':true}]");
        assertThat(failure("sphinx-of-valor", "The target has the Frightened condition for 1 minute."))
                .isEqualTo("[{'conditions':['frightened'],'until':'minute'}]");
        // Longer than a fight: it has no ending of its own.
        assertThat(failure("pseudodragon", ", and the target has the Poisoned condition for 1 hour.")).isEqualTo("[{'conditions':['poisoned']}]");
        assertThat(failure("copper-dragon-wyrmling", "The target can't take Reactions; its Speed is halved; and it can take either an action or a "
                        + "Bonus Action on its turn, not both. This effect lasts until the end of its next turn."))
                .isEqualTo("[{'until':'end-of-target-turn','speed':'halved','noReactions':true,'actionOrBonus':true}]");
        assertThat(failure("dretch", "The target has the Poisoned condition until the end of its next turn. While Poisoned, the creature can take "
                        + "either an action or a Bonus Action on its turn, not both, and it can't take Reactions."))
                .isEqualTo("[{'conditions':['poisoned'],'until':'end-of-target-turn','noReactions':true,'actionOrBonus':true}]");
        assertThat(failure("adult-white-dragon", ", and the target's Speed is 0 until the end of the target's next turn."))
                .isEqualTo("[{'until':'end-of-target-turn','speed':'zero'}]");
        assertThat(failure("steam-mephit", ", and the target's Speed decreases by 10 feet until the end of the mephit's next turn."))
                .isEqualTo("[{'until':'end-of-source-turn','speed':-10}]");
        assertThat(failure("ghast", "The target has the Poisoned condition until the start of its next turn."))
                .isEqualTo("[{'conditions':['poisoned'],'until':'start-of-target-turn'}]");
    }

    @Test
    void readsWhereAFailedSaveMovesTheTarget() {
        assertThat(failure("adult-bronze-dragon", "The target is pushed up to 60 feet straight away from the dragon and has the Prone condition."))
                .isEqualTo("[{'move':{'way':'away','ft':60},'conditions':['prone']}]");
        assertThat(failure("adult-silver-dragon", ", and the target is pushed up to 30 feet straight away from the dragon."))
                .isEqualTo("[{'move':{'way':'away','ft':30}}]");
        assertThat(failure("chain-devil", ", and the target has the Restrained condition until the end of the devil's next turn, at which point the "
                        + "chain disappears. If the target is Large or smaller, the devil moves the target up to 30 feet straight toward itself."))
                .isEqualTo("[{'conditions':['restrained'],'until':'end-of-source-turn'},{'move':{'way':'toward','ft':30}}]");
    }

    @Test
    void readsWhatAFailedSaveTakesOffRollsAndArmorClass() {
        assertThat(failure("adult-copper-dragon", "Until the end of its next turn, the target rolls 1d6 whenever it makes an ability check or attack roll "
                        + "and subtracts the number rolled from the D20 Test."))
                .isEqualTo("[{'until':'end-of-target-turn','penalties':{'attacksAndChecks':'1d6'}}]");
        for (String minus : List.of("\u2212", "-")) {
            assertThat(failure("adult-green-dragon", ", and the target takes a " + minus + "2 penalty to AC until the end of its next turn."))
                    .isEqualTo("[{'until':'end-of-target-turn','penalties':{'ac':2}}]");
        }
        assertThat(failure("adult-black-dragon", ", and the target has Disadvantage on saving throws to maintain Concentration until the end of its next turn."))
                .isEqualTo("[{'until':'end-of-target-turn','penalties':{'concentration':'disadvantage'}}]");
        assertThat(failure("ancient-gold-dragon", "The target has Disadvantage on Strength-based D20 Tests and subtracts 5 (1d10) from its damage rolls. "
                        + "It repeats the save at the end of each of its turns, ending the effect on itself on a success. After 1 minute, it succeeds automatically."))
                .isEqualTo("[{'repeat':true,'penalties':{'strength':'disadvantage','damage':'1d10'},'until':'minute'}]");
    }

    /** Its text is broken in one of the two stat blocks: "at which point it re appears". */
    @Test
    void readsThatATargetIsSentAway() {
        for (String reappears : List.of("reappears", "re appears")) {
            assertThat(failure("ancient-gold-dragon", ", and the target has the Incapacitated condition and is transported to a harmless demiplane until the "
                            + "start of the dragon's next turn, at which point it " + reappears + " in an unoccupied space of the dragon's choice within 120 feet "
                            + "of the dragon.")).isEqualTo("[{'until':'start-of-source-turn','away':true,'conditions':['incapacitated']}]");
        }
    }

    @Test
    void readsSeveralSentencesIntoEffectsOfTheirOwn() {
        assertThat(failure("wolf", ". If the target is a Medium or smaller creature, it has the Prone condition. The target can't take Reactions "
                        + "until the start of the wolf's next turn."))
                .isEqualTo("[{'conditions':['prone']},{'until':'start-of-source-turn','noReactions':true}]");
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "Being underwater doesn't grant Resistance to this Fire damage.",
        "If the target is a flammable object that isn't being worn or carried, it starts burning.",
        "The chain disappears.",
        "Hit or Miss: The spear magically returns to the salamander's hand immediately after a ranged attack.",
        "Hit or Miss: The sword magically returns to the salamander's hand or hovers within 5 feet of the salamander immediately after a ranged attack."})
    void someSentencesSayNothingInThisArena(String sentence) {
        assertThat(EffectGrammar.saysNothingHere("salamander", sentence)).isTrue();
        assertThat(EffectGrammar.saysNothingHere("salamander", sentence.replace(".", " and laughs."))).isFalse();
    }

    // ---- what it does not know ------------------------------------------------------------------------

    /** Each is one sentence away from one it knows. Nothing is read of any, and all of it is handed back. */
    @ParameterizedTest
    @ValueSource(strings = {
        "If the target is a Small or smaller creature, it has the Prone condition.",
        "If the target is a Medium or smaller creature and the boar moved 20+ feet straight toward it immediately before the hit, the target has the Prone condition.",
        "If the target is a Small or smaller creature and the balor moved 20+ feet straight toward it immediately before the hit, the target has the Prone condition.",
        "If the target is a Large or smaller creature and the balor moved 20+ feet immediately before the hit, the target has the Prone condition.",
        "If the target is a Large or smaller creature and the balor moved 30+ feet straight toward it immediately before the hit, the target has the Prone condition, and the balor can make one Bite attack against it.",
        "If the target is a Small or smaller creature, the balor pulls the target up to 25 feet straight toward itself.",
        "If the target is a Huge or smaller creature, the wyvern pulls the target up to 25 feet straight toward itself.",
        "The balor pulls the target up to 25 feet straight toward itself, and the target has the Stunned condition.",
        "The balor pulls the target up to 25 feet toward itself.",
        "The balor can push the target up to 10 feet straight away from itself.",
        "The target is pushed up to 15 feet straight away from the balor and has Disadvantage on the next attack roll it makes.",
        "The target is pushed up to 15 feet straight away from the balor and has the Stunned condition.",
        "The target is pushed up to 15 feet in a direction of the balor's choice.",
        "The target has the Poisoned condition.",
        "The target has the Poisoned condition until the start of the wyvern's next turn.",
        "The target has the Poisoned condition until the balor dies.",
        "The target has the Charmed condition.",
        "The target has the Invisible condition until the start of the balor's next turn.",
        "The target has the Petrified condition instead of the Restrained condition.",
        "The target has the Incapacitated condition until the end of its next turn, at which point it repeats the save.",
        "The target has the Incapacitated condition until the end of the balor's next turn, at which point it repeats the save.",
        "The target has the Restrained condition and repeats the save at the end of its next turn if it is still Restrained, ending the effect on itself on a success.",
        "This effect ends for the target if it takes damage or a creature within 5 feet of it takes an action to wake it.",
        "The target is cursed for 1 hour.",
        "The target has the Restrained condition until the web is destroyed.",
        "The target has the Restrained condition until the end of the balor's next turn, at which point the chain explodes.",
        "The target has the Frightened condition for 1 minute, until it takes damage.",
        "The target has the Grappled condition (escape DC 14) from one of many tentacles.",
        "While Poisoned, the target can't regain Hit Points.",
        "While Grappled, the target has the Restrained condition.",
        "Ability checks made to escape this grapple have Disadvantage.",
        "After 1 minute, it succeeds automatically.",
        "At the end of each of its turns, the target repeats the save, ending the effect on itself on a success.",
        "The target's Speed is halved until it finishes a Short Rest.",
        "The target has the Incapacitated condition and is transported to a harmless demiplane until the start of the balor's next turn.",
        "The target is transported to a harmful demiplane until the start of the balor's next turn, at which point it reappears in an unoccupied space of the balor's choice within 120 feet of the balor.",
        "The target takes a -2 penalty to AC.",
        "The target takes a +2 penalty to AC until the end of its next turn.",
        "The target takes a -2 penalty to saving throws until the end of its next turn.",
        "The target has Disadvantage on saving throws until the end of its next turn.",
        "The target has Disadvantage on Strength-based D20 Tests and subtracts 3 (1d6) from its damage rolls.",
        "The target has Disadvantage on Dexterity-based D20 Tests and subtracts 3 (1d6) from its damage rolls.",
        "Until the end of its next turn, the target rolls 1d6 whenever it makes a saving throw and subtracts the number rolled from the D20 Test.",
        "The target can't take Reactions."})
    void aSentenceItDoesNotKnowIsHandedBackWhole(String sentence) {
        EffectGrammar.Reading reading = EffectGrammar.read("balor", sentence);
        assertThat(reading.effects()).isEmpty();
        assertThat(reading.unread()).containsExactly(sentence);
    }

    @Test
    void whatIsReadIsKeptBesideWhatIsNot() {
        // The tarrasque: "Until the grapple ends, the target has the Restrained condition and can't teleport."
        EffectGrammar.Reading bite = EffectGrammar.read("tarrasque", ", and the target has the Grappled condition (escape DC 20). Until the "
                + "grapple ends, the target has the Restrained condition and can't teleport.");
        assertThat(bite.effects()).hasToString(json("[{'conditions':['grappled'],'escapeDc':20}]"));
        assertThat(bite.unread()).containsExactly("Until the grapple ends, the target has the Restrained condition and can't teleport.");
        // A condition that does not say how it ends is left for the sentence after it, and unread when that is not one it knows.
        EffectGrammar.Reading otyugh = EffectGrammar.read("otyugh", ", and the target has the Poisoned condition. Whenever the Poisoned target "
                + "finishes a Long Rest, it is weary. The target has the Prone condition.");
        assertThat(otyugh.effects()).hasToString(json("[{'conditions':['prone']}]"));
        assertThat(otyugh.unread()).containsExactly("the target has the Poisoned condition.", "Whenever the Poisoned target finishes a Long Rest, it is weary.");
    }

    @Test
    void aSaveWhoseFailureIsNotReadIsLeftWithIt() {
        String curse = "If the target is a creature, it is subjected to the following effect. Constitution Saving Throw: DC 12. "
                + "Failure: The target is cursed.";
        EffectGrammar.Reading reading = EffectGrammar.read("werewolf-wolf", ". " + curse);
        assertThat(reading.effects()).isEmpty();
        assertThat(String.join(" ", reading.unread())).isEqualTo(curse);
        assertThat(EffectGrammar.labels(reading.unread(), MonsterMechanicsGenerator.RIDER_WORDS)).containsExactly("saving-throw", "curse");
    }

    @Test
    void whatASecondFailureOrAFailureByFiveDoesIsNotWhatAFailureDoes() {
        EffectGrammar.Reading homunculus = EffectGrammar.read("homunculus", ", and the target is subjected to the following effect. Constitution "
                + "Saving Throw: DC 12. Failure: The target has the Poisoned condition until the end of the homunculus's next turn. Failure by 5 or "
                + "More: The target has the Poisoned condition for 1 minute. While Poisoned, the target has the Unconscious condition.");
        assertThat(homunculus.effects()).hasToString(json("[{'save':{'ability':'con','dc':12},'conditions':['poisoned'],'until':'end-of-source-turn'}]"));
        assertThat(homunculus.unread()).containsExactly("Failure by 5 or More: The target has the Poisoned condition for 1 minute.",
                "While Poisoned, the target has the Unconscious condition.");
        EffectGrammar.Reading cockatrice = EffectGrammar.read("cockatrice", ". If the target is a creature, it is subjected to the following effect. "
                + "Constitution Saving Throw: DC 11. First Failure: The target has the Prone condition. Second Failure: The target dies.");
        assertThat(cockatrice.effects()).isEmpty();
    }

    /** With or without the extra damage, which is no effect; "Huge or smaller" and "If target is a" are in the seed. */
    @Test
    void readsWhatAChargeKnocksDown() {
        String prone = json("[{'conditions':['prone'],'after':{'chargeFt':20}}]");
        assertThat(reads("elephant", ". If the target is a Huge or smaller creature and the elephant moved 20+ feet straight toward it immediately before the "
                + "hit, the target has the Prone condition.")).isEqualTo(prone);
        assertThat(reads("rhinoceros", ". If target is a Large or smaller creature and the rhinoceros moved 20+ feet straight toward it immediately before the "
                + "hit, the target takes an extra 9 (2d8) Piercing damage and has the Prone condition.")).isEqualTo(prone);
        assertThat(reads("triceratops", ". If the target is Huge or smaller and the triceratops moved 20+ feet straight toward it immediately before the hit, "
                + "the target takes an extra 9 (2d8) Piercing damage and has the Prone condition.")).isEqualTo(prone);
        // The text of the warhorse calls it a horse.
        assertThat(reads("warhorse", ". If the target is a Large or smaller creature and the horse moved 20+ feet straight toward it immediately before the "
                + "hit, the target takes an extra 5 (2d4) Bludgeoning damage and has the Prone condition.")).isEqualTo(prone);
    }

    // ---- two stages ------------------------------------------------------------------------------------

    private static final String DROWSY = "The target has the Incapacitated condition until the end of its next turn, at which point it repeats the save. ";
    private static final String STIFFENING = "The target has the Restrained condition and repeats the save at the end of its next turn if it is still "
            + "Restrained, ending the effect on itself on a success. ";

    /** The brass dragons, the silver dragons, the basilisk and its kind; and the cockatrice, whose hit asks for the save. */
    @Test
    void readsAFirstFailureTogetherWithTheSecond() {
        assertThat(reads("brass-dragon-wyrmling", DROWSY + "Second Failure: The target has the Unconscious condition for 1 minute. This effect ends for the "
                + "target if it takes damage or a creature within 5 feet of it takes an action to wake it."))
                .isEqualTo(json("[{'conditions':['incapacitated'],'until':'end-of-target-turn',"
                        + "'then':{'conditions':['unconscious'],'until':'minute','endsOn':['damage','waking']}}]"));
        assertThat(reads("silver-dragon-wyrmling", DROWSY.replace("at which point", "when") + "Second Failure: The target has the Paralyzed condition, and it "
                + "repeats the save at the end of each of its turns, ending the effect on itself on a success. After 1 minute, it succeeds automatically."))
                .isEqualTo(json("[{'conditions':['incapacitated'],'until':'end-of-target-turn',"
                        + "'then':{'conditions':['paralyzed'],'repeat':true,'until':'minute'}}]"));
        assertThat(reads("medusa", STIFFENING + "Second Failure: The target has the Petrified condition instead of the Restrained condition."))
                .isEqualTo(json("[{'conditions':['restrained'],'then':{'conditions':['petrified']}}]"));
        assertThat(reads("cockatrice", ". If the target is a creature, it is subjected to the following effect. Constitution Saving Throw: DC 11. "
                + "First Failure: The target has the Restrained condition. The target repeats the save at the end of its next turn if it is still Restrained, "
                + "ending the effect on itself on a success. Second Failure: The target has the Petrified condition, instead of the Restrained condition, "
                + "for 24 hours."))
                .isEqualTo(json("[{'save':{'ability':'con','dc':11},'conditions':['restrained'],'then':{'conditions':['petrified']}}]"));
    }

    private static String reads(String slug, String text) {
        EffectGrammar.Reading reading = EffectGrammar.read(slug, text);
        assertThat(reading.unread()).as(text).isEmpty();
        return reading.effects().toString();
    }

    /** One stage is not read without the other: neither when the second is not known to its last word, nor when it is another's. */
    @ParameterizedTest
    @ValueSource(strings = {
        "The target dies.",
        "The target has the Petrified condition instead of the Poisoned condition.",
        "The target has the Petrified condition instead of the Restrained condition. The target weighs ten times as much.",
        "The target has the Restrained condition.",
        "The target has the Prone condition. The target can't take Reactions until the end of its next turn."})
    void aFirstStageWhoseSecondIsNotReadIsLeftWithIt(String second) {
        EffectGrammar.Reading reading = EffectGrammar.read("medusa", STIFFENING + "Second Failure: " + second);
        assertThat(reading.effects()).isEmpty();
        assertThat(String.join(" ", reading.unread())).isEqualTo(STIFFENING + "Second Failure: " + second);
    }

    @Test
    void whatIsStillTheMatterAtTheEndOfTheTurnIsWhatTheEffectGave() {
        String another = STIFFENING.replace("still Restrained", "still Poisoned") + "Second Failure: The target has the Petrified condition instead of the "
                + "Restrained condition.";
        assertThat(EffectGrammar.read("medusa", another).effects()).isEmpty();
    }

    /** The lamia: one hour is longer than a fight. */
    @Test
    void readsACurseThatIsTwoConditions() {
        assertThat(reads("lamia", ", and the target is cursed for 1 hour. Until the curse ends, the target has the Charmed and Poisoned conditions."))
                .isEqualTo(json("[{'conditions':['charmed','poisoned']}]"));
    }

    @Test
    void nothingToReadIsNothingRead() {
        for (String text : List.of("", ".", "  ")) {
            EffectGrammar.Reading reading = EffectGrammar.read("wolf", text);
            assertThat(reading.effects()).isEmpty();
            assertThat(reading.unread()).isEmpty();
            assertThat(EffectGrammar.labels(reading.unread(), MonsterMechanicsGenerator.RIDER_WORDS)).isEmpty();
        }
    }
}
