# Hero builds

What a hero is built from, which rules it follows, what makes a build legal, and what is still missing. What a hero
does with its turn once it is built is in [hero-play.md](hero-play.md).

The engine was ported with heroes that never left the standard array, wore chain mail at best, kept armor their class
cannot wear after a change of class, and cast spells their class does not have. The first package of "hero
correctness" fixed the build side: **what a hero is built from changed; how a fight is played did not** (the turn
policy, movement and what a spell does when cast are as they were, with the one exception of Great Weapon Fighting
below).

## Where the rules come from

The rules are those of the seed (`sim-content/src/main/resources/db`), not of anybody's memory. Structured columns are
read when the catalogs are built: class proficiencies, feature levels, the monk's Martial Arts die, armor, class spell
lists. A number that stands in prose (a critical hit on "18-20", "three Unarmed Strikes", "+2 bonus to attack rolls")
is written in the code beside a quotation of the sentence, and `SqliteContentSourceTest` holds most of the quotations
against the seed, so a synced seed that changes one of those sentences fails a test. Some older quotations are not
held.

Four things are not in the seed and are marked so in the code:

- **The background.** +2 to the highest score and +1 to the second highest is an assumption of the simulator: a
  background chosen to fit the class. It is not a rule read from the seed, and a hero whose member names a background
  has that one instead ([Picking feats](#picking-feats)). The seed has four backgrounds, each with
  three abilities to raise (Acolyte: Intelligence, Wisdom, Charisma; Criminal: Dexterity, Constitution, Intelligence;
  Sage: Constitution, Intelligence, Wisdom; Soldier: Strength, Dexterity, Constitution), and they cannot supply every
  pair: none offers Strength with Charisma (a Strength paladin), Dexterity with Wisdom (a monk), Constitution or
  Dexterity with Charisma, or Strength with Intelligence or Wisdom.
- **What the Strength requirement of heavy armor does.** The seed has the numbers (chain mail 13, splint and plate 15)
  and no text for the consequence. The engine takes 10 ft off the wearer's Speed.
- **What a hero can pay for its armor.** The seed has the price of every armor and what a character starts with at
  level 1 (a class's starting equipment or, in its place, from 50 GP for a druid to 155 GP for a fighter; a
  background's 50 GP). It has nothing on the wealth of a character of a higher level. The budgets of the armor rule
  below, one figure for every class, are the simulator's own below level 5 and follow the SRD 5.2.1 from there.
- **Dueling.** The seed's Fighting Style feats are Archery, Defense, Great Weapon Fighting and Two-Weapon Fighting.
  Dueling is absent because the content lacks it. If the seed gains it, it is built then.

## One way to build a hero

`ClassKit` (`domain.content.build`) holds what a hero of one class is built from at one level: the class data, the
fixed SRD subclass, the class table's values, the armors it may choose from and, for a caster, its spell package.
`ClassKit.martial` and `ClassKit.caster` are the only assembly. The builds the optimizer evolves (`Genomes.build`)
and the six fillers of the reference party (`Fillers`) both go through it, so a filler is the hero the genome of its
class, array and gear compiles to (`FillersTest` compares them number for number).

### Levels

A hero of every class, and every filler, compiles at each level from 1 to 20 (`HeroesAtEveryLevelTest`): Hit Points,
proficiency bonus, spell slots, uses of the class resources, extra attacks and feat levels are those the seed gives its
class by that level, and each of these heroes fights its level's library once. **A class feature comes at its level in
the class**, read from the seed (`ClassLevel`): the fixed subclass brings nothing before level 3. **A hero does not have
every feature the seed gives by its level**, only those that the simulator plays: what it does not play, up to level 20,
is listed under [Known gaps](#known-gaps). The sheets of the 12 reference heroes at all 20 levels are recorded in a
golden file ([porting.md](porting.md#golden-tests)).

No hero holds more prepared spells or cantrips than its class table gives. That binds the paladin and the sorcerer of
level 1, who prepare two spells. The paladin's are Bless and Cure Wounds; Divine Smite comes at level 2 with Paladin's
Smite, which has it always prepared. The sorcerer's are Burning Hands and Shield, so it casts Mage Armor at level 2 and
not at level 1. Shield won more of the level's fights than Mage Armor did, with the reference sorcerer and the same
seeds: alone 50.3 % against 45.3 % (4 encounters, 2,000 fights each), and in the parties of six, four and three 53.4 %
against 50.9 %, 49.0 % against 46.9 % and 37.3 % against 35.5 % (1,000 fights an encounter).

What is not there:

- **The scenario libraries are tuned at levels 3, 5, 11 and 17 only**, and `eval`, `campaign`, `optimize` and the
  content endpoints take only those, as does an encounter with a `scenarioId`. An encounter with chosen enemies takes
  any level from 1 to 20, for the request (such as 4) and for a member that [names its
  own](api/README.md#a-party-that-somebody-put-together).

### Ability scores

A genome assigns the standard array (15, 14, 13, 12, 10, 8) to the six abilities. A person who rolled their scores, or
bought them with points, may give [their own six numbers](api/README.md#rolled-scores) instead, each 3 to 18; they stand
where the array stands, and everything below is added to them in the same way. `AbilityProgression` then adds:

1. **A background**: +2 to the highest score and +1 to the second highest (the simulator's assumption, see above).
2. **An Ability Score Improvement at every level at which the class grants a feat**: +2 to the highest score below 20,
   or, when that score is 19, +1 to it and +1 to the next highest below 20. These increases take no score above 20.
3. **Primal Champion** (barbarian, level 20): +4 to Strength and Constitution. **Body and Mind** (monk, level 20): +4
   to Dexterity and Wisdom. Both to a maximum of 25.

The feat levels are read from the seed: 4, 8, 12, 16 and 19 for every class, with 6 and 14 more for the fighter and
10 for the rogue. Level 19 is the Epic Boon, which is not modelled and counts as one more increase.

Two equal scores are served in the order Strength, Dexterity, Constitution, Intelligence, Wisdom, Charisma; for a hero
who names a background or a feat, and for one with its own scores, the ability its class goes by first and then
Constitution come before that order. No two scores of the standard array are ever equal where this decides, so the array
given as own scores makes the same hero as the array assigned.

**The allocation is a fixed function of the scores and the level, not a gene.** A hero always raises what it is best
at. A person who puts a hero together may choose instead ([Picking feats](#picking-feats)); for every other hero, and
for every feat level such a person leaves open, every feat a class grants is spent on Ability Score Improvement.

Everything derived from a score follows the raised scores: weapon attack and damage, spell save DC and spell attack,
Armor Class from Dexterity (with the armor's cap), Hit Points from Constitution for every level, saving throws,
initiative, Unarmored Defense, Draconic Resilience, the paladin's aura, Stunning Strike's DC, Dark One's Blessing, and
the description a report gives of a build (`STR 20, CON 20`).

### Armor, shields and weapons

What a class may use is read from the seed's proficiency rows:

| Class | Armor | Shield | Weapons |
| --- | --- | --- | --- |
| Fighter, paladin | light, medium, heavy | yes | simple, martial |
| Barbarian, ranger | light, medium | yes | simple, martial |
| Cleric | light, medium | yes | simple |
| Druid | light | yes | simple |
| Bard, warlock | light | no | simple |
| Rogue | light | no | simple; rapier, scimitar, shortsword, whip, hand crossbow |
| Monk | none | no | simple; scimitar, shortsword, hand crossbow |
| Sorcerer, wizard | none | no | simple |

The single weapons are the martial weapons with the property the class asks for: Finesse or Light for the rogue, Light
for the monk. (Until rules version 25 the seed gave the rogue the longsword as well, which has neither, and a rogue
that could not use its melee weapon was repaired to one: a weapon without Finesse, and so without Sneak Attack. Now
it is the rapier.)

- The proficiency bonus is added to an attack only with a weapon the class is proficient with.
- Armor that asks for more Strength than its wearer has makes the hero 10 ft slower.
- **Mage Armor.** A caster whose class has the spell on its list (sorcerer, wizard) and who wears no armor has it cast
  before the first fight whenever it raises its Armor Class: 13 + Dexterity, for one level 1 slot that is gone for the
  day. A sorcerer of level 1 has Shield prepared in its place (see [Levels](#levels)). A Draconic sorcerer with Charisma 17 or more already has at least that from Draconic Resilience and keeps its
  slot.

#### The second weapon

**Every martial hero carries a second weapon** (since rules version 8;
[what it changed](scenarios.md#what-the-second-weapon-changed)): something to throw or a bow for one that fights hand to hand, a
blade for an archer. It is no choice of the build and no gene: it follows from the class and the main weapon, so the genomes, their keys and the search space
are what they were. The table is `SecondWeapons` (`domain.content.build`); each weapon stands on the line of starting equipment
that the seed gives the class.

| Class | Beside a melee weapon | Beside a bow | The seed's line of starting equipment |
| --- | --- | --- | --- |
| Fighter | javelin, thrown (1d6, 30/120 ft) | shortsword (1d6) | "Chain Mail, Greatsword, Flail, 8 Javelins" or "Studded Leather Armor, Scimitar, Shortsword, Longbow, 20 Arrows" |
| Paladin | javelin, thrown | none | "Chain Mail, Shield, Longsword, 6 Javelins" |
| Barbarian | handaxe, thrown (1d6, 20/60 ft) | none | "Greataxe, 4 Handaxes, Explorer's Pack, and 15 GP" |
| Monk | dagger, thrown (its Martial Arts die, 20/60 ft) | (it fights with its Unarmed Strike) | "Spear, 5 Daggers" |
| Rogue | shortbow (1d6, 80/320 ft) | shortsword | "Leather Armor, 2 Daggers, Shortsword, Shortbow, 20 Arrows" |
| Ranger | longbow (1d8, 150/600 ft), unless it holds a shield | shortsword | "Studded Leather Armor, Scimitar, Shortsword, Longbow, 20 Arrows" |

A caster keeps the one weapon of its package. A barbarian or a paladin that names a bow gets nothing beside it: all its line has for
the hand is the greataxe or the longsword which such a build did not take. A ranger with a shield has no longbow, which takes two
hands: to take a shield off is an action.

**It is compiled by the function that compiles the main weapon**, so proficiency, the ability, the range of a critical hit and the
Fighting Style come by the same rules, each by its text:

- **A thrown weapon makes a ranged attack and stays a Melee weapon.** "If the weapon is a Melee weapon, use the same ability
  modifier for the attack and damage rolls that you use for a melee attack with that weapon." So a javelin and a handaxe are thrown
  with Strength; Archery ("attack rolls you make with Ranged weapons") does nothing for them, and an archer's shortsword does not have
  it either. Great Weapon Fighting asks for a weapon held in two hands. The style of a build follows from its main weapon, as before.
- **Sneak Attack** ("the attack uses a Finesse or a Ranged weapon") rides on the shortbow, the shortsword and a thrown dagger, and
  would not on a javelin.
- **Rage's extra damage** and **Reckless Attack** go with "an attack using Strength", so with a thrown handaxe; and no longer with a
  rapier that a barbarian swings with Dexterity.
- **Stunning Strike** goes with "a Monk weapon or an Unarmed Strike" and **Divine Smite** with "a Melee weapon or an Unarmed
  Strike", so with a thrown dagger and a thrown javelin. The dagger rolls the monk's Martial Arts die ("in place of the normal damage of
  your Unarmed Strike or Monk weapons").

What a hero does with it is in [hero-play.md](hero-play.md#which-weapon). `SecondWeaponsTest` holds each to figures worked out by hand
from the seed, and `SqliteContentSourceTest` the quotations.

#### The armor a hero wears

**Armor is not a gene and not a constant of the class. A hero wears the best armor it is trained for, can afford at
its level and is strong enough for** (`ArmorChoice`, `ClassKit.armorFor`). It is a fixed function of the class, the
hero's final scores and its level, with no random draw: among the catalog's armors

- whose category the class is trained for,
- whose price fits the level's budget, and
- whose Strength requirement the hero meets,

the one that gives the highest Armor Class at the hero's Dexterity. Of two that give the same, the first in the
catalog's order is worn. A barbarian (Unarmored Defense) and a monk wear none.

The catalog, in its order, with the seed's numbers (the seed has the price in copper pieces, 100 to the gold piece):

| Armor | Category | Armor Class | Strength | Price |
| --- | --- | --- | --- | --- |
| Studded Leather Armor | light | 12 + Dexterity | | 45 GP |
| Chain Shirt | medium | 13 + Dexterity (at most 2) | | 50 GP |
| Scale Mail | medium | 14 + Dexterity (at most 2) | | 50 GP |
| Breastplate | medium | 14 + Dexterity (at most 2) | | 400 GP |
| Half-Plate Armor | medium | 15 + Dexterity (at most 2) | | 750 GP |
| Chain Mail | heavy | 16 | 13 | 75 GP |
| Splint Armor | heavy | 17 | 15 | 200 GP |
| Plate Armor | heavy | 18 | 15 | 1,500 GP |

**Scale mail's Disadvantage on Stealth is not modelled** (nothing in the arena hides; the seed marks half plate,
padded armor and the heavy armors with it too). So scale mail is never worse than a chain shirt at the same price, and
a breastplate only equals it and stands later in the catalog: **the rule gives nobody a chain shirt or a
breastplate.** Both stay in the catalog for a build that names them.

**The budgets are not in the seed.** They stand for the wealth a character of that level starts with. The 100 GP below
level 5 is the simulator's own figure. From level 5 they are the sums of the table Starting Equipment at Higher Levels
of the SRD 5.2.1 (page 24), without its die rolls and the normal starting equipment; from level 17 that table gives
20,000 GP, which buys no armor of the catalog that 5,000 GP does not.

| Hero level | Budget | What it adds |
| --- | --- | --- |
| below 5 | 100 GP | what starting equipment can hold: studded leather, chain shirt, scale mail, chain mail |
| 5 to 10 | 500 GP | breastplate, splint |
| 11 and above | 5,000 GP | half plate, plate |

So, at levels 3, 5, 11 and 17:

| Hero | 3 | 5 | 11 | 17 |
| --- | --- | --- | --- | --- |
| Fighter or paladin with Strength first | chain mail | splint | plate | plate |
| Fighter with Dexterity first (Strength 8 to 12) | scale mail | studded leather | studded leather | studded leather |
| Ranger with Dexterity first | scale mail | studded leather | studded leather | studded leather |
| Rogue, bard, warlock, druid | studded leather | studded leather | studded leather | studded leather |
| Cleric (Dexterity 10 to 13) | scale mail | scale mail | half plate | half plate |
| Sorcerer, wizard | none | none | none | none |

(A Dexterity build has +3 at level 3: scale mail gives 14 + 2 and studded leather 12 + 3. From level 5 its Dexterity
is +4 and from 11 it is +5: studded leather then gives as much as the medium armor its level can pay for, and equals
go to the first in the catalog. A Strength fighter with Dexterity 14 or 15 wears scale mail at level 3 too, where it
equals chain mail.)

Who gets the rule's armor:

- **Every build the optimizer makes or changes**: a random genome, a mutated one, a crossed one. No operator draws or
  inherits armor, and there is no armor mutation (it would be a gene with one right answer). A crossover still makes
  the draw the armor gene used to have, so the genes after it draw what they drew before.
- **Every filler** of the reference party, and **every caster** (a caster's armor is no part of its package).
- **A build sent through the API that names no armor**, or names armor its class may not wear.

Who keeps the armor it names: **a martial build sent through the API whose `armorName` its class may wear**. That is
the client's choice, and a fighter with Strength 8 sent in plate fights in plate, 10 ft slower. The fixed benchmark
genome (`Anchor.BENCHMARK`, a fighter in chain mail) keeps its armor at every level for the same reason. A caster's
gear fields are ignored, as they always were: it wears what the rule gives it.

The cleric wore scale mail at every level before this rule and still does at levels 3 and 5; from level 11 half plate
is one point better. The bard, the warlock and the druid wore leather and now wear studded leather, one point more.

### Fighting styles

Fighter (level 1), paladin and ranger (level 2) have a style; the levels are the seed's. A Champion has a second one
from level 7.

| Style | Does | For |
| --- | --- | --- |
| Archery | +2 to attack rolls | a ranged weapon |
| Defense | +1 Armor Class | any armor |
| Great Weapon Fighting | a 1 or a 2 on a damage die counts as a 3 | a melee weapon with the Two-Handed or Versatile property held in two hands |
| Two-Weapon Fighting | nothing yet | (no build fights with two weapons) |

- A genome keeps a style only where it does something for its weapon and armor; otherwise it takes Defense. **A
  genome never draws or keeps Two-Weapon Fighting** until fighting with two weapons exists. The API still accepts
  `two-weapon` and answers with the repaired genome.
- Great Weapon Fighting applies to the weapon's own damage dice, the extra dice of a critical hit included, and not
  to dice other features add to the hit (Divine Smite, Hunter's Mark). The sentence allows a wider reading; this is
  the narrower. It is the one change to how a fight is played: a `Feature` hook the weapon attack resolver asks, which
  draws exactly the dice it drew before.
- The Champion's second style is not a choice: it is the first of Defense, Great Weapon Fighting and Archery that
  the build does not have and that does something for it.
- **From level 7 a fighter's genome names Defense, whatever style it was given.** With its second style a fighter
  has every style that does something for it: Defense in its armor, and Great Weapon Fighting or Archery by its
  weapon (the two never fit one weapon). The style gene then changed the key of a build and not the hero, and the
  optimizer evaluated and listed one fighter twice. `Genomes.repair` therefore sets the gene to the first style in
  effect, in the order above: one hero, one key. The hero is the same: a level 11 fighter with a greatsword is
  recorded as `defense` and has Great Weapon Fighting too. The API echoes such a build with `defense`. A paladin and
  a ranger have one style and keep the one they name.

### Class numbers

- **Monk.** The Martial Arts die is the seed's (d6, d8 from level 5, d10 from 11, d12 from 17). Flurry of Blows makes
  two Unarmed Strikes for a Focus Point, three from level 10; without it the monk makes one bonus strike. From level 6
  an Unarmed Strike deals Force damage to a target that takes more of it than of Bludgeoning (Empowered Strikes, since
  rules version 20): the twenty monsters that resist Bludgeoning, of which the scenario libraries have none.
- **Champion.** A critical hit on 19 or 20 from level 3 and on 18 to 20 from level 15.
- **Advantage on Initiative**, since rules version 20: Remarkable Athlete (Champion, 3) and Feral Instinct (barbarian,
  7). Every fighter of the simulator is a Champion, the one that fills the tank's place too. The walk after a Critical
  Hit, the other half of Remarkable Athlete, is not played.
- **Studied Attacks** (fighter, 13), since rules version 20: after a miss, Advantage on its next attack roll against that creature.
  [How it is played](hero-play.md#the-rest-of-the-attacks).
- **Frenzy** (the Berserker's, 3) and **Radiant Strikes** (paladin, 11), since rules version 16: [what a hit
  adds](hero-play.md#what-a-hit-adds). Every barbarian of the simulator is a Berserker.
- **Reactions and saves** ([hero-play.md](hero-play.md#on-the-turns-of-others)). Each comes with the row of the class table that names it: Danger Sense
  (barbarian, 2), Deflect Attacks (monk, 3; any damage from 13), Uncanny Dodge (rogue, 5), Evasion (monk and rogue, 7), Indomitable
  (fighter, 9), Relentless Rage (barbarian, 11), Disciplined Survivor (monk, 14) and Slippery Mind (rogue, 15).
- **Against fear, charm and poison**, since rules version 19 ([hero-play.md](hero-play.md#against-fear-charm-and-poison)): Mindless Rage (Berserker, 6),
  Countercharm (bard, 7), Aura of Devotion (the oath of that name, 7), Aura of Courage (paladin, 10), Self-Restoration (monk, 10) and the immunity of
  Nature's Ward (druid of the Land, 10). What belongs to a path or an oath goes only to a build that names it; every barbarian and every
  paladin that the simulator builds is of these two.
- **Druid.** The uses of Wild Shape are those of the class table (2, 3 from level 6, 4 from 17), one of them back on a Short Rest.
- **Recoveries at a Short Rest**, each once a day: Arcane Recovery (wizard), the half of Natural Recovery that gives slots back (druid of
  the Land, from level 6) and Sorcerous Restoration (sorcerer, from level 5). They matter only in [the adventuring
  day](scenarios.md#the-adventuring-day): a hero of a single fight begins it with everything.

### Caster packages

A caster is built from a fixed package (spell selection is not evolved; a person who puts a party together may
[pick them](#picking-spells)). Every spell is on the class's list in the
seed or is one the seed's text gives the subclass built here, and a package holds only the spells the class has a slot
for at the level.

| Class | Cantrips | Spells (a level 3 spell from hero level 5) | Weapon | Shield |
| --- | --- | --- | --- | --- |
| Wizard | Fire Bolt, Ray of Frost | Burning Hands, Scorching Ray, Hold Person, Fireball, Hypnotic Pattern, Shield | dagger | no |
| Sorcerer | Fire Bolt | Burning Hands, Scorching Ray, Hold Person, Fireball, Shield | dagger | no |
| Cleric | Sacred Flame | Cure Wounds, Healing Word, Guiding Bolt | mace | yes |
| Druid | Produce Flame | Cure Wounds, Moonbeam | mace | no |
| Bard | Starry Wisp, Vicious Mockery | Cure Wounds, Healing Word, Hold Person, Hypnotic Pattern; from level 6 Bless and Haste | light crossbow | no |
| Warlock | Eldritch Blast (with Agonizing Blast from level 2) | Hex, Hold Person, Mind Spike, Hypnotic Pattern; Burning Hands, Scorching Ray, Fireball | dagger | no |

The paladin carries Bless and Cure Wounds, and from level 2 Divine Smite, which is a feature and not in the package.
The ranger always has Hunter's Mark and casts it with the free uses of Favored Enemy and, once they are gone, with its
own slots. Armor is not in the package: see [the armor a hero wears](#the-armor-a-hero-wears) (a wizard and a sorcerer
wear none and have Mage Armor or Draconic Resilience).

The table is the core of each list. Since rules version 26 each list also holds spells up to level 9, from the class level
that gives a slot for them, the warlock has a standard Mystic Arcanum, and a druid has the spells of the Arid land: see
[longer spell lists](hero-play.md#longer-spell-lists).

What a package's features bring comes at its level: Wild Shape at 2, Sorcery Points at 2, Draconic Resilience and Dark
One's Blessing with the subclass at 3. At level 2 the sorcerer has Mage Armor. The seed has no invocations; Agonizing
Blast comes at warlock level 2, its prerequisite in the SRD 5.2.1.

- **Warlock: the Fiend patron.** Hold Person takes hold of Humanoids only and no monster of the scenario libraries of
  that time was one, so Pact Magic was never used. Mind Spike and Hypnotic Pattern are on the warlock list. The Fiend patron's
  spells are always prepared from the warlock level the seed's table gives each ("3 | Burning Hands, Command,
  Scorching Ray, Suggestion", "5 | Fireball, Stinking Cloud", and so on to level 9). Of them the warlock has those
  the engine already plays for another class: **Burning Hands and Scorching Ray from level 3, Fireball from level 5**.
  The levels are read from the table's text when the catalog is built. No spell behaviour is new. **Hex** came with
  rules version 6: it is on the warlock list, a level 1 spell cast with a Pact Magic slot, and what the slot goes to
  where the beams of Eldritch Blast make more of it over the rest of the fight than another spell does now
  ([hero-play.md](hero-play.md#marks)).
- **Shield** is on the wizard's and the sorcerer's list and no other's, and both packages hold fewer spells than the seed lets
  them prepare (6 at level 3, 9 at level 5), so nothing was taken out for it. The Lore bard could learn it at level 6 and keeps Bless and Haste.
- **Bard: the College of Lore.** Bless and Haste are not bard spells, and the bard list holds no buff the engine
  plays, so below level 6 the bard heals and controls. Magical Discoveries (level 6 in the seed) lets a Lore bard
  "learn two spells of your choice" from "the Cleric, Druid, or Wizard spell list": **it takes Bless (cleric) and
  Haste (wizard), so it has them at levels 11 and 17 and not at 3 and 5.** The filler in the reference party's
  `buffer` slot is this bard and keeps the role's name.
- **One concentration at a time.** Three packages hold more than one spell that needs concentration: the bard (Hold
  Person, Hypnotic Pattern and, from level 6, Bless and Haste), the warlock (Hold Person, Mind Spike, Hypnotic
  Pattern, Hex) and the wizard (Hold Person, Hypnotic Pattern). Since rules version 4 a caster sustains one of them at a
  time and keeps what holds ([hero-play.md](hero-play.md), "One spell at a time"); before, a bard held Bless and
  Haste at once.
- The bard knows "two cantrips of your choice" (the seed): Starry Wisp, and since rules version 6 Vicious Mockery, whose
  Disadvantage on the next attack roll the engine plays now. The policy picks between them by value.
- Starry Wisp and Mind Spike are new in the spell catalog. What each does beyond damage concerns light, hiding and
  invisibility, which have nothing to act on in the arena (it is lit, every creature is in view, none is ever
  Invisible).

### The druid's Beast

A druid knows several forms, "chosen from among Beast stat blocks that have a maximum Challenge Rating of 1/4 and that lack a Fly
Speed"; the maximum is 1/2 from level 4 and 1 from level 8, and from level 8 the Beast may fly. The limits are read from the feature's
table when the catalog is built. Since rules version 10 a druid has one of them, chosen by a rule and not by name: **of the Beasts it may choose, the one
whose Attack action deals the most if every attack hits**, which is how the turn policy weighs attacks; between equals the higher
attack bonus, then the higher Armor Class, then the first by slug.

| Hero level | Highest Challenge Rating | The best by the rule (Armor Class, Speed, attack bonus: damage) |
| --- | --- | --- |
| 3 | 1/4, no Fly Speed | **giant venomous snake (14, 40 ft, +6: 11, with a reach of 10 ft)**, giant wolf spider (13, 40 ft, +5: 10.5), riding horse (11, 60 ft, +5: 7.5) |
| 5 | 1/2, no Fly Speed | **giant venomous snake**, ape (12, 30 ft, +5: 2 x 5.5), black bear (11, 30 ft, +4: 2 x 5.5), giant wolf spider |
| 11 and 17 | 1 | **lion (12, 50 ft, +5: 2 x 7.5)**, giant spider (14, 30 ft, +5: 14.5), brown bear (11, 40 ft, +5: 7.5 + 5.5) |

The form is the stat block that the monster of that kind is made from, with what the engine plays of it: the lion has its Pack Tactics
and its Roar. What a druid does with it is in [hero-play.md](hero-play.md#wild-shape).

### The reference party's fillers

| Role | Filler | Array (Str Dex Con Int Wis Cha) | Gear |
| --- | --- | --- | --- |
| tank | Fighter, Champion | 15 13 14 10 12 8 | longsword, shield, Defense; javelins |
| sustained-dps | Ranger, Hunter | 10 15 14 8 13 12 | longbow, Archery; shortsword |
| burst | Rogue, Thief | 10 15 13 12 14 8 | rapier; shortbow |
| healer | Cleric, Life | 13 10 14 8 15 12 | the cleric package |
| controller | Wizard, Evoker | 8 13 14 15 12 10 | the wizard package |
| buffer | Bard, Lore | 8 14 13 10 12 15 | the bard package |

A filler's armor is the rule's, like any hero's: the tank wears chain mail at level 3, splint at 5 and plate at 11
and 17 (Armor Class 19, 20, 21, 21 with its shield and Defense); the healer scale mail at 3 and 5 and half plate from
11; the ranger scale mail at level 3 and studded leather from 5.

Three defects went with this: the fighter had no class table and so no Extra Attack at any level; the casters' spell
lists were the same at every level (a level 3 wizard held Fireball and no spell for its level 1 slots); and the
wizard's array held 14 twice.

## What makes a build legal

`Genomes.repair` makes a genome legal for its class, the same way every time, after every operator:

- a weapon the class is not proficient with gives way to the catalog's first weapon of the same kind (melee or ranged)
  that it is proficient with;
- armor the class may wear is kept, and a genome that names none, or armor its class is not trained for, gets the
  armor of the rule above; a barbarian and a monk wear none. The optimizer's operators hand every genome to the
  repair without armor, so what they make always wears the rule's;
- a shield is dropped by a class not trained for shields, and by a build with a two-handed weapon;
- a style goes to a class that has the feature at the level and only where it does something, and a fighter's is
  set to Defense from level 7, where the style it names no longer changes the hero (see above).

`Genomes.build` repairs what it is given, so a genome from a stored report or a caller's own hand compiles to a legal
hero too, and `ClassKit.martial` refuses armor, a shield or a weapon the class may not use. Casters are built from
their package whatever their genome's gear genes say. `GenomeLegalityTest` checks 80,000 random and handed-in genomes
and 120,000 operator steps with a check written apart from the repair, and holds 48,000 more operator steps at the
four levels to the armor rule, worked out a second time in the test. `GenomeKeysTest` compiles 31,000 operator-made
fighters a level and finds no two keys that are one hero at level 11, and at level 17 none that differ in anything
but the ability assignment (a known gap, below). `CasterPackagesTest` and `FillersTest` hold
every package, every compiled hero and every filler to what the seed gives its class: a spell is legal when it is on
the class's list or named by the subclass feature's text, and both are read from the seed by the test.

### A hero somebody put together

An encounter member with its own level is not one of these genomes to be repaired: what its player named is played or
refused. The hero is built from a catalog of its own, its class kit with the scores of its sheet, so `repair` and
`build` work on it unchanged, and a gear field or style that `repair` would change is `422 gear-does-not-fit`. Left-out
fields come from `HeroKits` (the role's build, else the standard build of the class, which is also the reference build
the libraries are measured with); no build names armor, which the armor rule chooses at the hero's own scores. The
scores of a sheet are final: no background, increase or capstone is added to them.

### Picking feats

Such a member may name its background and its feats (the request is in
[api/README.md](api/README.md#chosen-feats-and-background)). The optimizer, the fillers and the reference builds name
none, and their heroes are unchanged.

- **Scores.** The array of the build, or the person's own rolled scores, comes first, then the background's three points, then every feat level in order:
  the feat that was named for it, else an Ability Score Improvement by the rule above. A named feat that raises less,
  or nothing, leaves the hero with less than the rules would have given. So a feat that is not played can make a hero
  weaker than leaving its place open. A raise on a score at its maximum is lost, and the answer says so.
- **Feats from elsewhere** (`from`: `other`) fill no place. Their prerequisites are read at the hero's level.
- **Once only.** A feat that is not repeatable is had once: naming the background's feat again, or the feat of the
  Fighting Style that the member names, is refused. A style that the rules would pick gives way to a named style feat.
  Magic Initiate is taken again only with another spell list.
- **The rules of a feat** are the seed's, except where the SRD 5.2.1 says more: a Fighting Style feat asks for the
  Fighting Style feature, Irresistible Offense raises only Strength or Dexterity, and Spell Recall raises only
  Intelligence, Wisdom or Charisma and asks for the Spellcasting feature.

| Feat | Played |
| --- | --- |
| Alert | in full: the Proficiency Bonus counts for Initiative, and after the roll the hero may trade places with one ally (`swap`: `never` keeps them where they are) |
| Savage Attacker | in full: once in a turn the weapon's damage dice of a hit are rolled twice and the better roll is used; not for Unarmed Strikes, which are nearly all a monk attacks with, or a Beast's attacks |
| Ability Score Improvement | in full: the raise |
| Archery, Defense, Great Weapon Fighting | in full where the hero's gear lets them do something, else no effect; a note says so where the class gives the hero the same style without the feat |
| Grappler, the seven boons | the raise only |
| Skilled | no effect: skills are not used in a fight |
| Magic Initiate, Two-Weapon Fighting | nothing |

A hero with Alert trades places once, after all have rolled, with an ally who gains by acting sooner. Who has a spell
that stops enemies gains most, then who has a spell that damages an area. Everybody else is equal, so two of them never
trade places. The hero takes the ally for whom the difference in this rank, times the difference in places, is largest
and above zero; neither of the two may be Incapacitated. The trade draws nothing from any stream. The initiative entry
of the log shows the order as it is after the trade.

**What Alert is worth**, measured on party fights at level 5 (the twelve reference builds, one hero with Alert among
reference fillers, 4,320 paired fights): +.071 in win rate (standard error .006), from +.025 for a paladin to +.119 for
a fighter. The worth depends on the party. With the fillers tank, healer and burst no ally ever had a better opening
than a barbarian, fighter, monk or cleric with Alert, so nobody traded places, and over 12,000 paired fights the bonus
to Initiative alone won nothing on average.

Acting sooner is not always better. A hero who fights in melee can run ahead of the others and lose by that: a barbarian
with those three fillers against four ettins won .50 of its fights with Alert and `never`, and .57 without Alert.

### Picking spells

Such a member may name its spells (the request is in [api/README.md](api/README.md#chosen-spells)). They replace lists
of the class's package or, for paladin and ranger, of its spellcasting; the optimizer, the fillers and the reference
builds keep the standard ones, and naming the standard lists gives the standard hero's fight. There are exceptions:
spells that are always prepared and that the standard lists do not hold. A hero who names their prepared spells has
them too. The Life domain always prepares Bless from level 3, Mass Healing Word from level 5 and Mass Cure Wounds from
level 9, the Oath of Devotion always prepares Flame Strike from level 17, and at level 20 a bard with the Words of
Creation always prepares Power Word Heal and Power Word Kill. A character whose spells were picked can therefore do
better in a later version of the simulator, when one more spell that the class always has prepared is played.

- **Counts** are the class table's (`cantripsKnown`, `preparedSpells`). A spell must be of a level the class has a
  slot for. Spells always prepared take no place.
- **Mystic Arcanum** (warlock 11): from level 11 a warlock may name one spell of level 6 from the warlock list under
  `mysticArcanum`, at 13 one of level 7 beside it, at 15 one of level 8 and at 17 one of level 9. Each is cast once
  without a slot, at its own level and with the warlock's save DC, comes back after a Long Rest, and takes no place
  among the prepared spells. A warlock that names nothing under `mysticArcanum`, one that names its prepared spells
  too, has the standard ones (since rules version 26): Circle of Death, Finger of Death, Befuddlement and Weird, each
  from its level.
- **Magical Secrets** (bard 10): spells of the cleric, druid and wizard lists among the prepared ones, at level *n* at
  most prepared(*n*) - prepared(9) + *n* - 9 of them. **Magical Discoveries** (Lore bard 6): two of those lists,
  cantrips or spells with a slot, which take no place; left out, they are Bless and Haste.
- **Mage Armor** is cast only if it is among the named prepared spells and helps, and then takes a place.
- **What is played** is read from the hero that is built. A spell the engine does not play may be named; the answer
  says so, and the hero does without it. **For a paladin and a ranger, picking changes little**: few of their spells are
  played (three of a paladin's; five of a ranger's: Hunter's Mark, Cure Wounds, Ensnaring Strike, Entangle and Spike
  Growth; of those, Ensnaring Strike is next to never cast, as Hunter's Mark holds the Concentration). Picks make a difference for wizard (25 spells and cantrips played, and Mage Armor), sorcerer (24, and Mage
  Armor), druid (16), cleric (15), bard and warlock (13 each). The bard casts most damage spells of level 4 and higher
  only through Magical Secrets and Magical Discoveries.

**What the choice does to fights**, measured on a prototype of the feature over the solo and party scenarios (changes
in win rate; it was not measured again on the code as built, and the ranger was not measured):

| Pick | Effect |
| --- | --- |
| Adding any other legal spell to the standard list | at most -.02 |
| Druid with Healing Word | solo -.06 at level 9, -.03 at 11, -.07 at 17; party within .03 |
| Sorcerer or wizard with Haste | party -.01 to -.02; up to -.14 on lists without Fireball |
| Sorcerer or wizard with Mind Spike | solo +.14, and +.07 at level 17: the standard list is not the best |
| Without Fireball, Shield, Guiding Bolt (cleric) or Moonbeam (druid) | solo -.08 to -.34, -.10 to -.17, -.14 to -.22, -.19 to -.45 |
| Wizard without Mage Armor | solo -.09, party -.06 to -.11 from level 3; no worse at level 1 |
| Neither spells nor cantrips | wizard solo from .74 to .00, sorcerer from .89 to .01, both at level 5 |
| Bard with Fireball and Shield as discoveries | solo .24 to .83 at level 7, .18 to .66 at 11, .10 to .51 at 17; party +.03, -.06, +.02 |

Haste is seldom worth its slot here, and Shield was then cast only from a level 1 slot. The figures were measured
before rules version 26, on the standard lists of that time.

**Not in this step:** spells the engine does not play yet; the extra cantrip of Thaumaturge and Magician;
Spell Mastery (18) and Signature Spells (20), so the wizard's extra always-prepared spells are left out and take a
place when named as prepared. The wizard's spellbook is not asked for.

### Picking items

Such a member may name its magic items (the request is in [api/README.md](api/README.md#chosen-items)). Nobody else
has any: the optimizer, the fillers, the reference builds and so every scenario figure are without magic items.

Of the 258 magic items of the SRD 5.2.1, 22 are played, 54 would change nothing in a fight here and 182 are not played
yet. `mechanics/item-mechanics.json` says of each which it is and why.

| Item | What it does here |
| --- | --- |
| Weapon, +1 to +3 | to the attack and damage rolls of the main or the second weapon; not for a monk, nor for a thrown second weapon |
| Armor, +1 to +3 | to Armor Class, on the armor worn |
| Shield, +1 to +3 | to Armor Class; it is a shield, so the hero carries one |
| Elven Chain, Glamoured Studded Leather | are the armor itself, +1; Elven Chain needs no training |
| Mithral Armor | no Strength is needed for the armor; it is worn only where it gives more Armor Class, never less |
| Cloak of Protection, Ring of Protection | +1 to Armor Class and saving throws |
| Stone of Good Luck | +1 to ability checks (Initiative among them) and saving throws |
| Bracers of Defense | +2 to Armor Class without armor and shield |
| Bracers of Archery | proficiency with the Longbow and Shortbow, +2 to their damage |
| Wand of the War Mage, +1 to +3 | to spell attack rolls |
| Belts of Giant Strength, Gauntlets of Ogre Power, Headband of Intellect, Amulet of Health | set a score, if the hero's own is lower by 2 or more |
| Manuals and tomes | +2 to a score, to 30 at most |

- **The body** has one armor, one shield, one cloak, one head, one pair of hands, of wrists and of feet. There is no
  limit for rings, belts, robes and amulets. An item of the same name is had once, but for a magic weapon on each hand
  and the Ioun stones.
- **Attunement.** What only a Spellcaster may attune to (a wand of the war mage, a pearl of power) goes to a hero of a
  class that casts, or with a feat that gives a spell (Magic Initiate, a background's too). The spells of a feat are not
  cast yet, so such a hero has nothing of a wand of the war mage unless its class has a spell with an attack roll.
- **Gear.** Armor and a shield sit on the hero's armor and arm; what the member named is never replaced without a
  refusal or a note. A magic shield counts as `genome.shield: true`. Elven Chain and Glamoured Studded Leather take the
  place of the armor of the rule. Whenever an item changes the armor a hero wears, through mithral, a score it sets or
  by being that armor, the note `armor-changed` says so.
- **Scores.** A belt, gauntlets, headband or amulet sets its score after everything else, so with `abilityScores` the
  sheet's scores are those without it. A manual or tome is taken to be in the sheet's scores already, and is only named; to the array and to `baseScores` it
  adds.
  An item is played only where it changes a modifier. A score of 21 where the hero has 20 changes no roll, so the belt is
  `no-effect` and says so. Of two items on one score only the one that decides it is played: gauntlets beside a storm
  giant's belt are `no-effect`, and so is a manual whose +2 a belt sets aside.
- **Strength for a hero who fights with spells.** A giant's belt or gauntlets can make a weapon do more damage than a
  spell, and the simulator then has a bard, cleric, druid, sorcerer, warlock or wizard strike with it without weighing
  that they then stand where they are struck: with a storm giant's belt on the cleric, a level 5 fighter, cleric, wizard
  and rogue won .452 of their fights against four trolls, against .590 without it (3,000 fights each), so for these six
  classes the items are `partial`.
- **A Beast** keeps its own: what a druid wears merges with the form, so no bonus to saving throws, checks or spell
  attacks counts in it.
- **A creature does not know a magic weapon** until it is hit by it: see
  [monster-fidelity.md](monster-fidelity.md#what-a-creature-knows-of-a-weapon).

What items are worth is in no limit of the libraries. In a prototype (2,808 fights a level), parties in which
everybody had what the SRD's table gives a character who starts at a higher level won .07 more of their fights at level
5 and .26 to .51 more at levels 11 and 17 to 20.

**Not in this step:** items that cast spells or have charges, potions, scrolls and ammunition; resistance from an item;
Sharpness, Flame Tongue and other items that add dice; a limit on what a party may have at its level, as any item can
be named at any level, whatever its rarity or bonus.

## Known gaps

- **Magic items** that are not played are named in the answer and do nothing. Nobody who did not name items has any.
- **Feats.** A feat level that no person names is an Ability Score Improvement, the Epic Boon included. Magic Initiate
  and Two-Weapon Fighting do nothing, Grappler and the boons only raise a score, and only the four backgrounds of the
  SRD are there.
- **Species.** A role chooses none, so no tuned scenario, optimizer or reference party has one. The traits that ask
  for a decision or for spells are not played ([species.md](species.md)), and no monster knows of a species.
- **Archery and a bow carried beside another weapon.** The style goes by the main weapon, so it gives nothing to a bow
  that a hero with a melee main weapon also carries. The answer says so (`no-effect`).
- **Dueling** is absent because the content lacks it. If the seed gains it, it is built then.
- **Fighting with two weapons** does not exist, so Two-Weapon Fighting is never chosen. The second weapon of a hero is carried and
  not wielded beside the first.
- **Weapons that run out** do not exist: arrows, javelins, handaxes and daggers are not counted ([hero-play.md](hero-play.md#which-weapon)).
- **The budget for armor below level 5 is the simulator's assumption** (see above), and armor is all that is bought:
  weapons and shields have no price.
- **Ring mail, hide, leather and padded armor** are in the seed and not in the catalog. Ring mail (heavy, Armor Class
  14, no Strength asked, 30 GP) would be worn by a fighter or a paladin with Strength 12 or less and Dexterity 8; the
  other three by nobody.
- **Disadvantage on Stealth** (scale mail, half plate, padded armor, the heavy armors) is not modelled.
- **A caster's gear named through the API is ignored**, armor included: a caster is built from its package and wears
  the armor of the rule. The genome echoed for it shows the gear fields of the genome drawn for its class, never the
  ones that were sent.
- **One hero can still have two keys**, so the optimizer can evaluate and list it twice. A monk fights with its
  Unarmed Strike whatever weapon its genome names (`monk|520341|Handaxe` and `monk|520341|Shortbow` are one hero).
  At level 17 two ability assignments that swap the 15 and the 14 reach the same capped scores (both 20), for every
  class: in a sample of operator-made level 17 fighters, 4,550 keys are 3,345 heroes. De-duplicating by the compiled
  hero instead of the genome is later work.
- **The rest of the Fiend patron's spells** (Command, Suggestion, Stinking Cloud, Fire Shield, Wall of Fire, Geas,
  Insect Plague) are not spells the engine plays for any class.
- **The Heavy weapon property** (Disadvantage with a heavy weapon below Strength or Dexterity 13) is in the seed and
  not played.
- **Class features** that are not played, or only in part, are listed hero by hero in the answer (`hero.fidelity`) and
  in the table behind it: see [hero-fidelity.md](hero-fidelity.md). Some of them would cost the hero nothing, or a use
  that nothing else here wants, so a class with much of this is weaker in the simulator than at the table; how much
  weaker is not measured. These are Indomitable Might (barbarian, 18), Disciple of Life (cleric, 3), Blessed Healer (6),
  Blessed Strikes (7, more at 14) and Supreme Healing (17), Survivor (fighter, 18), Sacred Weapon (paladin, 3, for a use
  of Channel Divinity) and Aura Expansion (18), Defensive Tactics (ranger, 7), Superior Hunter's Prey (11), Feral Senses
  (18) and Foe Slayer (20), Elusive (rogue, 18), Elemental Affinity (sorcerer, 6), Fiendish Resilience (warlock, 10),
  and Potent Cantrip (wizard, 3) and Empowered Evocation (10).
- **The Resistance of Nature's Ward** (druid of the Land, 10) is not given: it depends on the kind of land, which no
  build names.
- **The turn policy does not know Great Weapon Fighting**: it values the weapon at its plain average.
- **Hex is all the warlock's slots can do against the iron golem**, which is immune to fire, to psychic damage and to
  charms and which parties of three and six meet at level 17. Against the stone golem its Fiend fire spells are left as
  well: Mind Spike and Hypnotic Pattern do nothing to it.

Four gaps of this list are closed. Hex and Vicious Mockery are played since rules version 6
([hero-play.md](hero-play.md#the-attack-action)). The heroes of the build sweep and of the evaluator input are legal characters now:
every one is a genome built as the service builds it, and a golden test holds each against its own repair (see
[porting.md](porting.md#where-the-inputs-come-from)). And a result names the rules version and the library version
that made it (see [scenarios.md](scenarios.md#versions)).

## What changed in the numbers

**Stored reports made before this change are not comparable with those made after it.** Every hero number moved. A
report is stored under the key of its request, so asking again overwrites the old report; nothing in a report of that
time says which rules made it. (Reports made since carry `engine`: see [scenarios.md](scenarios.md#versions).)

**The figures of this section are history.** They were measured on the hand-written scenario libraries, whose ids
(`horde`, `boss-young-dragon` and the others below) are retired; the libraries are now built by rule, and what the
same builds do on them is in [scenarios.md](scenarios.md#what-the-libraries-measure-today).

Mean solo win rate of one sensible build a class (15 in the attack or casting stat; fighter greatsword, ranger
longbow, rogue rapier, paladin longsword and shield, casters as packaged) over the solo library, before and after.
The seeds are the evaluator's and the same on both sides; 400 runs a scenario. No build names its armor: before, a
fighter and a paladin got chain mail at every level (the best there was), and after they get the armor of the rule.
Held in chain mail at every level, the fighter's "after" is 0.47, 0.96, 0.57 and 0.61 and the paladin's 0.67, 0.98,
0.14 and 0.13.

| Build | Level 3 | Level 5 | Level 11 | Level 17 |
| --- | --- | --- | --- | --- |
| fighter | 0.32 -> 0.47 | 0.84 -> 0.97 | 0.02 -> 0.70 | 0.00 -> 0.74 |
| barbarian | 0.70 -> 0.77 | 0.95 -> 1.00 | 0.11 -> 0.55 | 0.07 -> 0.74 |
| rogue | 0.07 -> 0.15 | 0.22 -> 0.56 | 0.00 -> 0.00 | 0.00 -> 0.00 |
| ranger | 0.28 -> 0.56 | 0.84 -> 0.97 | 0.01 -> 0.36 | 0.00 -> 0.47 |
| paladin | 0.53 -> 0.67 | 0.95 -> 0.99 | 0.02 -> 0.28 | 0.01 -> 0.27 |
| monk | 0.15 -> 0.38 | 0.77 -> 0.87 | 0.02 -> 0.62 | 0.10 -> 0.87 |
| wizard | 0.35 -> 0.50 | 0.89 -> 0.95 | 0.08 -> 0.46 | 0.09 -> 0.55 |
| cleric | 0.47 -> 0.52 | 0.76 -> 0.84 | 0.07 -> 0.17 | 0.14 -> 0.47 |
| bard | 0.04 -> 0.07 | 0.14 -> 0.47 | 0.00 -> 0.02 | 0.00 -> 0.09 |
| sorcerer | 0.53 -> 0.60 | 0.97 -> 0.98 | 0.73 -> 0.95 | 0.67 -> 0.92 |
| warlock | 0.12 -> 0.62 | 0.68 -> 0.98 | 0.00 -> 0.56 | 0.00 -> 0.82 |
| druid | 0.49 -> 0.54 | 0.93 -> 0.95 | 0.23 -> 0.35 | 0.25 -> 0.64 |

The rogue still wins nothing at levels 11 and 17: alone it never has Sneak Attack, which is a matter of the turn
policy and not of the build. (Since rules version 6 it takes [Steady Aim](hero-play.md#steady-aim), and wins.) The bard alone gains nothing from Bless and Haste: a hero on its own does not cast a buff
on itself.

The reference party (all fillers, the tank filler in the hero's slot) against the party library, 200 runs a scenario:

| Level | Scenario | R6 | R4 | R3 |
| --- | --- | --- | --- | --- |
| 3 | `horde` | 0.00 -> 0.05 | 0.00 -> 0.16 | 0.00 -> 0.26 |
| 3 | `mixed` | 0.00 -> 0.01 | 0.00 -> 0.00 | 0.00 -> 0.02 |
| 5 | `horde` | 0.88 -> 1.00 | 0.94 -> 1.00 | 0.99 -> 1.00 |
| 5 | `mixed` | 0.58 -> 1.00 | 0.86 -> 1.00 | 0.87 -> 1.00 |
| 11 | `boss-young-dragon` | 0.99 -> 1.00 | 0.51 -> 0.98 | 0.16 -> 0.96 |
| 11 | `troll-pack` | 0.98 -> 1.00 | 0.72 -> 1.00 | 0.34 -> 1.00 |
| 17 | `boss-adult-dragon` | 0.62 -> 1.00 | 0.05 -> 0.79 | 0.01 -> 0.56 |
| 17 | `giant-pack` | 1.00 -> 1.00 | 0.92 -> 1.00 | 0.43 -> 1.00 |

**The scenario libraries of that time were tuned against the heroes of before.** Their party library at levels 5, 11
and 17 was won almost always, and level 3 fought the encounters written for level 5. The figures above were measured
on an engine in which creatures could still share a cell (see
[monster-fidelity.md](monster-fidelity.md#one-creature-to-a-cell-and-how-creatures-move)). Those libraries are gone:
[scenarios.md](scenarios.md) has the rule that replaced them and the same heroes measured on its libraries, on the
engine in which creatures walk cell by cell and keep to one cell each.

Monsters are untouched: all 341 compiled templates are identical before and after, and the golden files of the
monsters and of the fights between written-out stat blocks did not change.
