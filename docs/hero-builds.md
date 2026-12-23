# Hero builds

What a hero is built from, which rules it follows, what makes a build legal, and what is still missing.

The engine was ported with heroes that never left the standard array, wore chain mail at best, kept armor their class
cannot wear after a change of class, and cast spells their class does not have. The first package of "hero
correctness" fixed the build side: **what a hero is built from changed; how a fight is played did not** (the turn
policy, movement and what a spell does when cast are as they were, with the one exception of Great Weapon Fighting
below).

## Where the rules come from

The rules are those of the seed (`sim-content/src/main/resources/db`), not of anybody's memory. Structured columns are
read when the catalogs are built: class proficiencies, feature levels, the monk's Martial Arts die, armor, class spell
lists. A number that stands in prose (a critical hit on "18-20", "three Unarmed Strikes", "+2 bonus to attack rolls")
is written in the code beside a quotation of the sentence, and `SqliteContentSourceTest` holds every quotation against
the seed, so a synced seed that changes a sentence fails a test.

Three things are not in the seed and are marked so in the code:

- **What the Strength requirement of heavy armor does.** The seed has the numbers (chain mail 13, splint and plate 15)
  and no text for the consequence. The engine takes 10 ft off the wearer's Speed.
- **What a hero can pay for its armor.** The seed has the price of every armor and nothing on the wealth of a
  character. The budgets of the armor rule below are an assumption of the simulator.
- **Dueling.** The seed's Fighting Style feats are Archery, Defense, Great Weapon Fighting and Two-Weapon Fighting.
  Dueling is absent because the content lacks it. If the seed gains it, it is built then.

## One way to build a hero

`ClassKit` (`domain.content.build`) holds what a hero of one class is built from at one level: the class data, the
fixed SRD subclass, the class table's values, the armors it may choose from and, for a caster, its spell package.
`ClassKit.martial` and `ClassKit.caster` are the only assembly. The builds the optimizer evolves (`Genomes.build`)
and the six fillers of the reference party (`Fillers`) both go through it, so a filler is the hero the genome of its
class, array and gear compiles to (`FillersTest` compares them number for number).

### Ability scores

A genome assigns the standard array (15, 14, 13, 12, 10, 8) to the six abilities. `AbilityProgression` then adds:

1. **A background**: +2 to the highest score and +1 to the second highest.
2. **An Ability Score Improvement at every level at which the class grants a feat**: +2 to the highest score below 20,
   or, when that score is 19, +1 to it and +1 to the next highest below 20. No score exceeds 20.

The feat levels are read from the seed: 4, 8, 12, 16 and 19 for every class, with 6 and 14 more for the fighter and
10 for the rogue. Level 19 is the Epic Boon, which is not modelled and counts as one more increase.

**The allocation is a fixed function of the scores and the level, not a gene.** A hero always raises what it is best
at. It becomes a choice when feats are built: until then "no feats" means that every feat a class grants is spent on
Ability Score Improvement.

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
| Rogue | light | no | simple; longsword, rapier, scimitar, shortsword, whip, hand crossbow |
| Monk | none | no | simple; scimitar, shortsword, hand crossbow |
| Sorcerer, wizard | none | no | simple |

(The seed stores the rogue's and the monk's single weapons as rows of kind `tool`; they are read as the weapon
proficiencies they are.)

- The proficiency bonus is added to an attack only with a weapon the class is proficient with.
- Armor that asks for more Strength than its wearer has makes the hero 10 ft slower.
- **Mage Armor.** A caster whose class has the spell on its list (sorcerer, wizard) and who wears no armor has it cast
  before the first fight whenever it raises its Armor Class: 13 + Dexterity, for one level 1 slot that is gone for the
  day. A Draconic sorcerer with Charisma 17 or more already has at least that from Draconic Resilience and keeps its
  slot.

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
| Breastplate | medium | 14 + Dexterity (at most 2) | | 400 GP |
| Half-Plate Armor | medium | 15 + Dexterity (at most 2) | | 750 GP |
| Chain Mail | heavy | 16 | 13 | 75 GP |
| Splint Armor | heavy | 17 | 15 | 200 GP |
| Plate Armor | heavy | 18 | 15 | 1,500 GP |

**The budgets are an assumption of the simulator, not in the seed.** They stand for the wealth a character of that
level starts with:

| Hero level | Budget | What it adds |
| --- | --- | --- |
| below 5 | 100 GP | what starting equipment can hold: studded leather, chain shirt, chain mail |
| 5 to 10 | 500 GP | breastplate, splint |
| 11 and above | 5,000 GP | half plate, plate |

So, at levels 3, 5, 11 and 17:

| Hero | 3 | 5 | 11 | 17 |
| --- | --- | --- | --- | --- |
| Fighter or paladin with Strength first | chain mail | splint | plate | plate |
| Fighter with Dexterity first (Strength 8 to 12) | studded leather | studded leather | studded leather | studded leather |
| Ranger with Dexterity first | studded leather | studded leather | studded leather | studded leather |
| Rogue, bard, warlock, druid | studded leather | studded leather | studded leather | studded leather |
| Cleric (Dexterity 10 to 13) | chain shirt | breastplate | half plate | half plate |
| Sorcerer, wizard | none | none | none | none |

(A Dexterity build stays in studded leather because its Dexterity reaches +3 at level 3, +4 at 5 and +5 at 11: the
medium armor its level can pay for gives the same Armor Class, and equals go to the first in the catalog.)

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

The cleric wore scale mail at every level before this rule. Scale mail (50 GP, Armor Class 14 + Dexterity, at most 2)
is in the seed and not in the catalog, so the rule gives a level 3 cleric a chain shirt, one point of Armor Class
less; from level 5 the breastplate equals it and from 11 half plate is one better. The bard, the warlock and the druid
wore leather and now wear studded leather, one point more.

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

### Class numbers

- **Monk.** The Martial Arts die is the seed's (d6, d8 from level 5, d10 from 11, d12 from 17). Flurry of Blows makes
  two Unarmed Strikes for a Focus Point, three from level 10; without it the monk makes one bonus strike.
- **Champion.** A critical hit on 19 or 20 from level 3 and on 18 to 20 from level 15.

### Caster packages

A caster is built from a fixed package (spell selection is not evolved). Every spell is on the class's list in the
seed or is one the seed's text gives the subclass built here, and a package holds only the spells the class has a slot
for at the level.

| Class | Cantrips | Spells (a level 3 spell from hero level 5) | Weapon | Shield |
| --- | --- | --- | --- | --- |
| Wizard | Fire Bolt, Ray of Frost | Burning Hands, Scorching Ray, Hold Person, Fireball, Hypnotic Pattern | dagger | no |
| Sorcerer | Fire Bolt | Burning Hands, Scorching Ray, Hold Person, Fireball | dagger | no |
| Cleric | Sacred Flame | Cure Wounds, Healing Word, Guiding Bolt | mace | yes |
| Druid | Produce Flame | Cure Wounds, Moonbeam | mace | no |
| Bard | Starry Wisp | Cure Wounds, Healing Word, Hold Person, Hypnotic Pattern; from level 6 Bless and Haste | light crossbow | no |
| Warlock | Eldritch Blast | Hold Person, Mind Spike, Hypnotic Pattern; Burning Hands, Scorching Ray, Fireball | dagger | no |

The paladin carries Bless and Cure Wounds. Armor is not in the package: see [the armor a hero
wears](#the-armor-a-hero-wears) (a wizard and a sorcerer wear none and have Mage Armor or Draconic Resilience).

- **Warlock: the Fiend patron.** Hold Person takes hold of Humanoids only and no monster of the scenario libraries is
  one, so Pact Magic was never used. Mind Spike and Hypnotic Pattern are on the warlock list. The Fiend patron's
  spells are always prepared from the warlock level the seed's table gives each ("3 | Burning Hands, Command,
  Scorching Ray, Suggestion", "5 | Fireball, Stinking Cloud", and so on to level 9). Of them the warlock has those
  the engine already plays for another class: **Burning Hands and Scorching Ray from level 3, Fireball from level 5**.
  The levels are read from the table's text when the catalog is built. No spell behaviour is new.
- **Bard: the College of Lore.** Bless and Haste are not bard spells, and the bard list holds no buff the engine
  plays, so below level 6 the bard heals and controls. Magical Discoveries (level 6 in the seed) lets a Lore bard
  "learn two spells of your choice" from "the Cleric, Druid, or Wizard spell list": **it takes Bless (cleric) and
  Haste (wizard), so it has them at levels 11 and 17 and not at 3 and 5.** The filler in the reference party's
  `buffer` slot is this bard and keeps the role's name. **A bard holding Bless and Haste at once is overstated**: both
  need concentration and the engine does not yet stop a caster from concentrating on two spells. That comes with the
  spell-rules package.
- The bard's cantrip is Starry Wisp, not Vicious Mockery: the engine cannot play "Disadvantage on the next attack
  roll", and half a spell is not played. Vicious Mockery waits for riders on attack rolls.
- Starry Wisp and Mind Spike are new in the spell catalog. What each does beyond damage concerns light, hiding and
  invisibility, which have nothing to act on in the arena (it is lit, every creature is in view, none is ever
  Invisible).

### The reference party's fillers

| Role | Filler | Array (Str Dex Con Int Wis Cha) | Gear |
| --- | --- | --- | --- |
| tank | Fighter, Champion | 15 13 14 10 12 8 | longsword, shield, Defense |
| sustained-dps | Ranger, Hunter | 10 15 14 8 13 12 | longbow, Archery |
| burst | Rogue, Thief | 10 15 13 12 14 8 | rapier |
| healer | Cleric, Life | 13 10 14 8 15 12 | the cleric package |
| controller | Wizard, Evoker | 8 13 14 15 12 10 | the wizard package |
| buffer | Bard, Lore | 8 14 13 10 12 15 | the bard package |

A filler's armor is the rule's, like any hero's: the tank wears chain mail at level 3, splint at 5 and plate at 11
and 17 (Armor Class 19, 20, 21, 21 with its shield and Defense); the healer a chain shirt, a breastplate and half
plate.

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
- a style goes to a class that has the feature at the level and only where it does something (see above).

`Genomes.build` repairs what it is given, so a genome from a stored report or a caller's own hand compiles to a legal
hero too, and `ClassKit.martial` refuses armor, a shield or a weapon the class may not use. Casters are built from
their package whatever their genome's gear genes say. `GenomeLegalityTest` checks 80,000 random and handed-in genomes
and 120,000 operator steps with a check written apart from the repair, and holds 48,000 more operator steps at the
four levels to the armor rule, worked out a second time in the test. `CasterPackagesTest` and `FillersTest` hold
every package, every compiled hero and every filler to what the seed gives its class: a spell is legal when it is on
the class's list or named by the subclass feature's text, and both are read from the seed by the test.

## Known gaps

- **Feats.** Every feat level is an Ability Score Improvement, the Epic Boon included.
- **Dueling** is absent because the content lacks it. If the seed gains it, it is built then.
- **Fighting with two weapons** does not exist, so Two-Weapon Fighting is never chosen.
- **The budgets for armor are the simulator's assumption** (see above), and armor is all that is bought: weapons and
  shields have no price.
- **Scale mail, ring mail, hide, leather and padded armor** are in the seed and not in the catalog. Scale mail matters:
  the seed prices it like the chain shirt (50 GP) with one more point of Armor Class (14 + Dexterity, at most 2), so
  with it in the catalog nobody would wear a chain shirt and a level 3 cleric would have the Armor Class it had.
- **A bard holding Bless and Haste at once is overstated** until a caster can concentrate on one spell only (the
  spell-rules package).
- **Hex** needs its extra damage on spell attacks (Eldritch Blast), which only weapon attacks have today. It waits for
  the spell-rules package.
- **Vicious Mockery** waits for riders on attack rolls.
- **The rest of the Fiend patron's spells** (Command, Suggestion, Stinking Cloud, Fire Shield, Wall of Fire, Geas,
  Insect Plague) are not spells the engine plays for any class.
- **The Heavy weapon property** (Disadvantage with a heavy weapon below Strength or Dexterity 13) is in the seed and
  not played.
- **The monk's Unarmored Movement** is in the seed and not played. It belongs with the movement work.
- **The turn policy does not know Great Weapon Fighting**: it values the weapon at its plain average.
- **The fights of the build sweep are recipes, not legal characters.** `build-sweep.json.gz` holds rogues in chain
  mail and bards with Bless at level 3; they are compiled as written, to pin the compilers, and a weapon their class
  is not proficient with attacks without the proficiency bonus. Making them legal characters belongs to the scenarios
  package.
- **A report carries no rules or engine version.** `version` is the format's. A stored report cannot say which rules
  made it (see below). That belongs to the scenarios package too.

## What changed in the numbers

**Stored reports made before this change are not comparable with those made after it.** Every hero number moved. A
report is stored under the key of its request, so asking again overwrites the old report; nothing in a report says
which rules made it.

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
| ranger | 0.28 -> 0.50 | 0.84 -> 0.97 | 0.01 -> 0.36 | 0.00 -> 0.47 |
| paladin | 0.53 -> 0.67 | 0.95 -> 0.99 | 0.02 -> 0.28 | 0.01 -> 0.27 |
| monk | 0.15 -> 0.38 | 0.77 -> 0.87 | 0.02 -> 0.62 | 0.10 -> 0.87 |
| wizard | 0.35 -> 0.50 | 0.89 -> 0.95 | 0.08 -> 0.46 | 0.09 -> 0.55 |
| cleric | 0.47 -> 0.47 | 0.76 -> 0.84 | 0.07 -> 0.17 | 0.14 -> 0.47 |
| bard | 0.04 -> 0.07 | 0.14 -> 0.47 | 0.00 -> 0.02 | 0.00 -> 0.09 |
| sorcerer | 0.53 -> 0.60 | 0.97 -> 0.98 | 0.73 -> 0.95 | 0.67 -> 0.92 |
| warlock | 0.12 -> 0.62 | 0.68 -> 0.98 | 0.00 -> 0.56 | 0.00 -> 0.82 |
| druid | 0.49 -> 0.54 | 0.93 -> 0.95 | 0.23 -> 0.35 | 0.25 -> 0.64 |

The rogue still wins nothing at levels 11 and 17: alone it never has Sneak Attack, which is a matter of the turn
policy and not of the build. The bard alone gains nothing from Bless and Haste: a hero on its own does not cast a buff
on itself. The level 3 cleric stands still because its better scores are paid for with a point of Armor Class (the
chain shirt, see above).

The reference party (all fillers, the tank filler in the hero's slot) against the party library, 200 runs a scenario:

| Level | Scenario | R6 | R4 | R3 |
| --- | --- | --- | --- | --- |
| 3 | `horde` | 0.00 -> 0.05 | 0.00 -> 0.15 | 0.00 -> 0.26 |
| 3 | `mixed` | 0.00 -> 0.01 | 0.00 -> 0.00 | 0.00 -> 0.02 |
| 5 | `horde` | 0.88 -> 1.00 | 0.94 -> 1.00 | 0.99 -> 1.00 |
| 5 | `mixed` | 0.58 -> 1.00 | 0.86 -> 1.00 | 0.87 -> 1.00 |
| 11 | `boss-young-dragon` | 0.99 -> 1.00 | 0.51 -> 0.98 | 0.16 -> 0.96 |
| 11 | `troll-pack` | 0.98 -> 1.00 | 0.72 -> 1.00 | 0.34 -> 1.00 |
| 17 | `boss-adult-dragon` | 0.62 -> 1.00 | 0.05 -> 0.79 | 0.01 -> 0.56 |
| 17 | `giant-pack` | 1.00 -> 1.00 | 0.92 -> 1.00 | 0.43 -> 1.00 |

**The scenario libraries were tuned against the heroes of before.** The party library at levels 5, 11 and 17 is now
won almost always, and level 3 still fights the encounters written for level 5. Re-tuning them is separate work, and
the figures above are measured on an engine in which creatures can still share a cell (see
[monster-fidelity.md](monster-fidelity.md#known-defect-creatures-can-share-a-cell)).

Monsters are untouched: all 341 compiled templates are identical before and after, and the golden files of the
monsters and of the fights between written-out stat blocks did not change.
