# Species

A hero somebody put together may have one of the nine species of the SRD 5.2.1. Nobody has one unless a person names it:
a `role` chooses none, and the heroes of the tuned scenarios, the optimizer and the reference parties have none. A hero
without a species walks 30 ft and has no trait. How a species is named in a request is in
[api/README.md](api/README.md#chosen-species).

**Played are the traits that are always on**, and, of those that ask for a decision in a fight, the ones whose row below
gives the rule by which it is taken. The answer and the list of species say of every trait what it does, also of one that
does nothing.

## The traits

The grades are those of [hero-fidelity.md](hero-fidelity.md): `full`, `partial`, `not-played` (would count in a fight
and does nothing) and `no-effect` (nothing to play in this simulator). A trait that an option or a level changes has a
row for each case. The sentences of an answer are built in `SpeciesRules`, the one place that knows them.

| Species | Trait | What is played | Grade | What is not, and why |
| --- | --- | --- | --- | --- |
| all | Speed | 30 ft; a goliath and a wood elf 35 ft | in `speedFt` | |
| dwarf, dragonborn, elf, gnome, orc, tiefling | Darkvision | nothing | `no-effect` | every fight is in bright light |
| dragonborn | Draconic Ancestry | the damage type of the Resistance | `no-effect` | it only decides the type of other traits |
| dragonborn | Breath Weapon | in place of one attack of the Attack action, once on a turn, a 15 ft Cone or a 30 ft Line of 1d10 damage of the ancestry (2d10 from level 5, 3d10 from 11, 4d10 from 17), Dexterity save against 8 plus the Constitution modifier plus the Proficiency Bonus, half on a success; as many times as the Proficiency Bonus between Long Rests; [when](hero-play.md#breath-weapon) | `full` | a hero does not walk to a better place for it while it can attack from where it stands |
| dragonborn | Damage Resistance | Resistance to the damage of the ancestor | `full` | |
| dragonborn | Draconic Flight (level 5) | nothing | `not-played` | heroes do not fly |
| dwarf | Dwarven Resilience | Resistance to Poison damage; Advantage on saving throws to avoid or end Poisoned | `full` | a druid of the land is immune to Poisoned from level 10 as it is |
| dwarf | Dwarven Toughness | 1 more Hit Point for each level | `full` | |
| dwarf | Stonecunning | nothing | `no-effect` | every fight is in the open and in sight |
| elf | Elven Lineage: Drow | nothing | `not-played` from level 3 | Faerie Fire and Darkness are not cast; at levels 1 and 2 the lineage only makes light (`no-effect`) |
| elf | Elven Lineage: High Elf | from level 5, once between Long Rests and never with a slot, Misty Step as a Bonus Action; [when](hero-play.md#jumping-to-an-enemy) | `partial` from level 5 | the Wizard cantrip and Detect Magic (level 3) are not cast; below level 5 the cantrip is all there is (`not-played`) |
| elf | Elven Lineage: Wood Elf | Speed 35 ft | `full` below level 3, then `partial` | Longstrider (level 3) and Pass without Trace (5) are not cast |
| elf | Fey Ancestry | Advantage on saving throws to avoid or end Charmed | `full` | |
| elf | Keen Senses | nothing | `no-effect` | there are no skills in a fight |
| elf | Trance | nothing | `no-effect` | no spell that puts to sleep is played |
| gnome | Gnomish Cunning | Advantage on Intelligence, Wisdom and Charisma saving throws | `full` | |
| gnome | Gnomish Lineage | nothing | `no-effect` | its spells do nothing in a fight |
| goliath | Giant Ancestry: Fire's Burn | 1d10 Fire damage more on a hit with a weapon, an Unarmed Strike or a spell that attacks, as many times a day as the Proficiency Bonus | `full` | |
| goliath | Giant Ancestry: Frost's Chill | 1d6 Cold damage more on such a hit, and the creature is 10 ft slower until the goliath's next turn, as many times a day | `full` | |
| goliath | Giant Ancestry: Hill's Tumble | a Large or smaller creature falls Prone on a hit of a melee weapon or an Unarmed Strike that can be followed up, as many times a day | `full` | |
| goliath | Giant Ancestry: Stone's Endurance | a Reaction to damage of any kind takes 1d12 plus the Constitution modifier off it, when the damage is at least 6 plus that modifier or would drop the goliath, as many times a day | `full` | |
| goliath | Giant Ancestry: Storm's Thunder | a Reaction deals 1d8 Thunder damage to a creature within 60 ft that has hurt the goliath, at the first such damage in a round for which the Reaction is free, as many times a day | `full` | |
| goliath | Giant Ancestry: Cloud's Jaunt | a Bonus Action teleports up to 30 ft, as many times a day as the Proficiency Bonus; [when](hero-play.md#jumping-to-an-enemy) | `partial` | a hero does not teleport away from anybody, nor out of a hold that leaves it somebody to attack |
| goliath | Large Form (level 5) | nothing | `not-played` | a Bonus Action, and a larger creature on the map |
| goliath | Powerful Build | Advantage on checks to end the Grappled condition | `full` | carrying has no place in a fight |
| halfling | Brave | Advantage on saving throws to avoid or end Frightened | `full` | |
| halfling | Halfling Nimbleness | nothing | `not-played` | nobody walks through a larger creature |
| halfling | Luck | a 1 on the d20 of an attack, a saving throw, a check to escape, Initiative or a death save is rolled again | `full` | |
| halfling | Naturally Stealthy | nothing | `not-played` | nobody hides behind a creature |
| human | Resourceful | after each Long Rest one new roll with Heroic Inspiration: of a failed saving throw, or from the second round of a weapon attack that misses as the last of their turn | `full`, for a hero built as a caster `partial` | an attack with a spell is not rolled again, nor a die of damage |
| human | Skillful | nothing | `no-effect` | there are no skills in a fight |
| human | Versatile | the Origin feat that the person names, `from: "species"` | `full` with one, else `not-played` | no feat is chosen for them |
| orc | Adrenaline Rush | the Dash as a Bonus Action, with as many Temporary Hit Points as the Proficiency Bonus, that many times between Short or Long Rests; [when](hero-play.md#adrenaline-rush) | `full` | |
| orc | Relentless Endurance | once between Long Rests, 1 Hit Point instead of 0, unless the damage kills outright | `full` | |
| tiefling | Fiendish Legacy | Resistance to Poison (Abyssal), Necrotic (Chthonic) or Fire (Infernal) damage; the infernal tiefling's Hellish Rebuke from level 3, once a day, as a Reaction | `partial` | the other spells of the legacy are not cast |
| tiefling | Otherworldly Presence | nothing | `no-effect` | Thaumaturgy does nothing in a fight |

Size is not asked, as nothing that is played depends on it.

## What a trait does and does not do

- **In the form of a Beast** a druid's traits rest: its speed, Resistances, Advantage and Luck are the Beast's, which has
  none of them. The Hit Points of Dwarven Toughness are the druid's own and stay, and a feat of Versatile stays.
- **Resistance does not add up.** A tiefling who rages takes half of the Fire damage, not a quarter.
- **Fire's Burn and Frost's Chill are used at the first hits of the day**, Opportunity Attacks and each ray or beam of a
  spell included, and never on a target that is immune to the damage or absorbs it. A Critical Hit doubles the die.
  Frost's Chill slows only when damage is done, and two chills slow no more than one.
- **Stone's Endurance comes after a feature of the class** that lessens the same damage, as that one costs no use of the
  day. It is taken off before a Resistance halves what is left, and lost Hit Points that are no damage are not lessened.
- **What answers damage waits until the whole attack, spell, breath or aura is over**, so that all it hurts are hurt
  before anybody answers. One who is killed by an answer in their own turn does nothing more in it. An answer is not
  answered.
- **Hill's Tumble is used on a hit somebody can follow up**: the goliath has another attack this turn, or a friend
  stands within 5 ft of the target. On an Opportunity Attack only the friend counts. There is no saving throw, and no
  use is spent on a creature that lies Prone already, is immune to it or is larger than Large. Never on a spell attack or
  an arrow.
- **Heroic Inspiration waits for a saving throw in the first round.** From the second, the last weapon attack of a turn
  takes it if it misses and was not made with Disadvantage.
- **Relentless Endurance comes after Relentless Rage**: a raging barbarian tries the saving throw of the rage first, and
  the orc's trait holds if that fails. It also holds when Hit Points are lost without damage.
- **A spell from a species does not yet make a Spellcaster for attunement**: a fighter who is a High Elf cannot attune
  to a Wand of the War Mage, though the SRD gives that elf a cantrip.
- **The line and the tier.** A trait is never a big gap. `partial` and `not-played` count among the small gaps, so a
  species can turn `full` into `partial`, never into `minimal`.

## What the monsters know

No monster knows a species. None picks whom to strike or where to walk by one, and none holds back for what a hero can
still do with a trait: Relentless Endurance and Fire's Burn are not reckoned with. What a creature reckons with anyway it
reckons with here too: where a choice asks how likely a saving throw is to fail, the Advantage of a trait and Luck are in
that number, as they are rolled, and a Resistance shows in the damage it expects. Where a choice asks how likely an attack
is to hit, Luck is not counted.

Where a monster's text makes an exception for a species, it is not built: a ghoul's claw paralyzes "a creature that isn't
an Undead or elf", and here it paralyzes an elf too ([monster-fidelity.md](monster-fidelity.md#assumptions)). Fey Ancestry
is of the Charmed condition only and does not help against it.
