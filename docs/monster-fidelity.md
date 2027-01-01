# Monster fidelity

How much of each SRD stat block the engine plays, how that is recorded, and the plan for closing the gaps.

The TypeScript engine this service was ported from reads only the attack rows of a stat block. A monster made its
strongest attack once a turn, unless one of ten hand-written overrides gave it more. Everything else (the other 178
Multiattacks, legendary actions, breath weapons, traits, creature types, condition immunities) was dropped without a
trace, so results against most monsters understated them and nothing said so.

The work is a fix pass plus four phases. **The fix pass, phase 1 (attack routines and legendary attacks) and phase 2
(actions that force a saving throw for damage, with real areas) are done** and described here. Of phase 3 there are done
**what a hit and a failed save do beyond damage** (rules version 5; see
[Conditions](#conditions-what-a-hit-and-a-failed-save-do)), **traits, reactions and dying** (rules version 7; see
[Traits, reactions and dying](#traits-reactions-and-dying)), **save actions inside a Multiattack, charges, rampages and
teleports** (rules version 9; see [Routines and moves](#routines-and-moves)), and **effects in two stages, what a charge
adds to a hit, pushes and pulls, damage that goes on, and the auras a turn starts in** (rules version 12; see [Longer
effects](#longer-effects)). Of phase 4 there is done **what the adult and ancient dragons cast**, and the same fourteen
spells wherever another stat block has them (rules version 18; see [Spells](#spells)). The rest of phase 3 and of phase
4 is planned in [What is left](#what-is-left).

## Decisions

Taken by the project owner on 2026-12-23:

1. **The transcribed stat-block data lives in this repository**, as a generated file in `sim-content`. It has one
   consumer, so it is not a set of new tables in the seed shared with `dnd-app` and `dnd-db-rest`.
2. **The young red dragon matches the SRD.** The reference engine gave it three legendary actions a round as a boosted
   boss; its stat block has none, and the service now plays the stat block.
3. **The TypeScript-parity tests stayed while phases 1 and 2 were built**, running against a legacy mode that
   reproduced the reference engine's monsters. Both have since been retired (see [Golden tests](#golden-tests)).

Set by the phase 2 plan, which the project owner accepted on 2026-12-23:

4. **Save actions are played for their damage.** An action that forces a saving throw and deals damage is played,
   whatever else it does; what it does beyond damage is listed as a gap. Actions that deal no damage, traits and
   reactions stay gaps. (Since rules version 5 what it does beyond damage is played too, as far as its text is read,
   and an action without damage is played when all of its text is.)
5. **Areas catch opponents only, and every creature is one cell.** There is no friendly fire, as for hero spells, and
   no creature size. (Since rules version 21 an area catches whoever stands in it, a hero's spell too: see
   [Whom an area catches](#whom-an-area-catches). A creature is still one cell; since rules version 26 a rule of a hero that
   asks for a size reads the stat block's.)
6. **Hero defences against save damage are a change of their own** (see [What is left](#what-is-left)). They change
   what heroes roll, which the parity tests did not allow while they stood.

Given by the project owner on 2026-12-23, while phase 2 was under review:

7. **Two creatures cannot share a cell.** A creature can move through an occupied cell but cannot end its turn while
   sharing its cell with another creature. The engine enforces this now: see
   [One creature to a cell, and how creatures move](#one-creature-to-a-cell-and-how-creatures-move).
8. **Movement has to leave room for reactions.** A creature may react when another enters its reach, and feats such
   as Sentinel stop a creature that is moving. A move is now a walk, one cell at a time, with a place for each of
   these; neither is built yet (see [What is left](#what-is-left)).

## What the engine plays now

| Mechanic | Before | Now |
| --- | --- | --- |
| Multiattack | 10 monsters, by hand, repeating one attack | All 188 monsters with one, as the named attacks in order, with the choices and swaps the text allows; for 37 of them a save action is one of the parts, and for 18 a spell |
| Attacks that can be made in reach or at range | Melee only | Both; the monster uses whichever it can from where it stands |
| Legendary actions | 1 monster (wrongly); a free attack with no movement | 32 monsters: 27 options that are an attack with a weapon, with the move or teleport the option allows, 18 options that force a saving throw, 2 that use a save action of the monster by its name, and 29 that cast a spell |
| Spells | Not played | 14 spells, cast by 28 monsters: the 20 adult and ancient dragons, the cultist fanatic, guardian naga, lich, mage, mummy lord and the vampire in its three forms |
| Actions that force a saving throw (a breath weapon, a burst, a gaze, a roar) | Not played | 146 of them on 102 monsters: 110 actions, 8 bonus actions, 18 legendary options, 6 that go off when the monster dies, and 4 auras; 39 of them deal no damage at once |
| Moves that a stat block gives a Bonus Action or an action (Charge, Rampage, Teleport) | Not played | 8 monsters: the troll and the xorn charge, the gnoll warrior and the giant hyena rampage, the balor, blink dog, marilith and nalfeshnee teleport |
| What a hit does beyond damage | Not played | 97 attacks on 87 monsters: 83 give a condition (36 Prone, 26 Grappled, 13 Poisoned and others), 7 push or pull, 2 go on costing Hit Points, the others slow, take Reactions or bear on the next attack roll |
| What a failed save does beyond damage | Not played | 78 of the 146 save actions |
| What a hit does after a charge | Not played | 18 attacks on 18 monsters: 13 deal more or other damage, 15 knock their target Prone |
| Areas of effect | A radius around a point, for hero spells | Monsters place cones, lines, emanations, spheres and single-target effects on the grid |
| Recharge and uses a day | Not read | Played for save actions: 63 have a Recharge, 3 are once a day, 70 are at will, the 4 auras cost nothing, and the 6 at a death happen once; and for the moves: 2 Recharges, 2 once a day, 4 at will |
| Creature type | Not read | Read; a spell limited to a type (Hold Person) takes hold only of that type |
| Condition immunities | Loaded, then dropped | Enforced for every source of a condition; the AI does not spend a spell on an immune target |
| Damage that is a plain number ("1 Piercing damage") | Left out, so 17 beasts could not attack | Restored (22 attacks) |
| Damage dealt only under a condition ("if the attack roll had Advantage") | Added to every hit | Dealt when the condition holds (14 attacks, and 13 after a charge); where the engine does not know the condition, left out of the hit and listed as a gap (2 attacks: the stirge and the rug of smothering once they are attached) |
| An attack that rolls with Advantage under a condition ("if the target doesn't have all its Hit Points") | Rolled plainly | Played (9 attacks) |
| Dying | Death saving throws, like a hero | A monster dies at 0 Hit Points |
| Traits | Missing | Regeneration (the troll, troll limb, oni and shield guardian), and 102 rows of eleven more: Legendary Resistance (34), Magic Resistance (34 and the rakshasa's greater one), Pack Tactics (20), Absorption (4), Bloodied Fury and Frenzy (3), Agile (2), Undead Fortitude (2), Blood Frenzy, Blurred Form; and 4 auras: Stench (2), Fear Aura, Vile Appearance |
| Reactions | Missing | Opportunity attacks; Parry (7 monsters) and Riposte (the pirate captain) |

Details that matter when reading results:

- **Choosing a routine.** A monster closes in for the routine that deals the most if it can reach a target for it.
  It then plays whichever routine deals the most from where it stands, each attack with the strongest option it can
  use. When the target drops, each attack that is left goes to another hero it reaches from where the monster stands
  (since rules version 6; before, the turn stopped there), and so does one that does not reach a target that stands: see
  [hero-play.md](hero-play.md#the-rest-of-the-attacks).
- **Shooting beside a hero.** A monster's ranged attack has Disadvantage while a hero that can act stands within 5 ft of
  it (since rules version 6), and counts for that much less when the monster picks among its attacks: both of two rolls have
  to hit ([The chance to hit](#the-chance-to-hit)). Against an Armor Class 9 above the bonus of their surest attack 14 monsters
  would rather shoot than strike, and all 14 strike a hero that stands beside them. A monster does not step back or
  turn on another hero for that ([hero-play.md](hero-play.md#shooting-beside-an-enemy)).
- **Swaps.** "It can replace one attack with a Tail attack" widens the weakest attack of the routine, or the attack
  the text names. The monster then takes the stronger of the two.
- **Legendary actions.** After another creature's turn a boss that can act spends one legendary action on the option
  worth the most, **by the measures of its own turn** (`TurnPolicy.worthOf` and `bestAim`; since rules version 18). An
  attack is worth its average damage times its [chance to hit](#the-chance-to-hit) its target (whom it goes at is told below), a save option
  what the [save actions](#how-a-monster-chooses) of its turn are, with its best aim from
  where the boss stands, and both no more than the victims have left; an option that casts a spell is worth what an attack
  or a save option like it is. So Hold Monster takes the turns of whoever has the most to lose before the dragon
  strikes, and is not cast at one that it holds already. The first of equals in stat-block order wins. **An option that is
  worth nothing is not taken**, and the legendary action is kept for the end of the next turn. "Moves up
  to half its Speed" is a walk like any other: cell by cell, round walls and other creatures, to the nearest free cell
  from which the attack reaches, no farther than the option and the boss's own Speed allow, and provoking opportunity
  attacks on the way unless the text says otherwise. A move that the text makes a teleport lands on the nearest such
  free cell and provokes nothing. With no free cell to strike from the boss does not move and keeps the legendary
  action. A boss struck down or held on its walk has spent the legendary action and makes no attack. Options that are
  neither an attack nor a save action nor a spell of those that are played are listed as gaps.
- **Whom a legendary attack goes at** (since rules version 24; `TurnPolicy.inOrder`, `LegendaryTactics`). Whoever is
  expected to lose the greatest share of the Hit Points it has left: what the attack is expected to deal, not capped at
  them, divided by them. Of equals the nearest, by straight distance. **Whom damage would wake is let lie** while
  anybody else is up, and whom the boss cannot get to from the option's move is passed over for the next. The rays that
  are left over when their target falls go on in the same order, and none goes at a sleeper: when only sleepers are left
  beside the one who fell, the rays are lost. Until then a legendary attack went at the nearest, asleep or not, and there
  was none when the boss could not get there.
- **Save actions.** The creature aims the area, and everybody in it saves against the DC the stat block prints, its own side
  too ([Whom an area catches](#whom-an-area-catches)).
  The damage is rolled once and shared. A failed save takes all of it; a successful one takes half (72 actions) or
  none (the other 74, the 39 without damage among them), each damage type halved and rounded down on its own.
  Resistance, immunity and vulnerability then apply to each damage type; a creature that has both Resistance and a
  vulnerability takes half, rounded down, and then twice that. All the saves are made before any damage is
  applied, so a paladin's aura or a buff that is up when the breath comes helps every victim, even if the breath then
  drops the paladin or breaks the caster's concentration.
- **Recharge and uses a day.** Every limited action starts a fight ready. Using a Recharge action spends it. At the
  start of each of its turns, also a turn it loses to a condition, the creature rolls a d6 for each spent one and has
  it back on the printed number or more. Uses a day count down and do not come back: a fight is one day.
- **Once a round.** 16 of the 18 legendary save options and 21 of the 29 that cast a spell say the creature "can't take
  this action again until the start of its next turn". Such an option is left out until the boss's own turn has started
  again.
- **Immunity after a success.** A creature that saves against the ghost's Horrific Visage, the nalfeshnee's Horror
  Nimbus, the mummy's Dreadful Glare, the cloaker's Moan, the ghast's Stench, the pit fiend's Fear Aura or the sea hag's
  Vile Appearance is immune to that action of that monster for the rest of the fight (the text says 24 hours). The
  hezrou's Stench says no such thing and asks again every turn.
- **In the log.** A use is an `ability` event: who, which action, what it cost (`action`, `bonus-action`, `legendary`,
  or `none` for what happens at a death or at the start of somebody's turn), how many creatures had to save, and the
  damage to all of them together. A use as a part of a Multiattack costs `action` too, and so may come more than once in
  a turn and among attacks. A Recharge roll is a `recharge` event with the d6 and whether the action came back. Damage
  from an `ability` event counts in `avgDamageDealt`. A condition gained or lost is a `condition` event of its own (see
  [Conditions](#conditions-what-a-hit-and-a-failed-save-do)).
- **Regeneration** heals at the start of each of the creature's turns, including turns it loses to a condition. A
  troll's stops for its next turn after it takes Acid or Fire damage. It works only while the creature stands: see
  [Assumptions](#assumptions).
- **Goblins got weaker.** Their extra 1d4 needs Advantage on the attack roll. A goblin seldom has it (against a
  hero that lies Prone beside it, say), so most of its hits average 5.5 where the reference engine dealt 8 with each.

## Conditions: what a hit and a failed save do

"The target has the Grappled condition (escape DC 17). While Grappled, the target has the Restrained condition." Until
rules version 5 a monster's hit was its damage and nothing else, and no monster gave anybody a condition. The rules of
this section are the engine's: they hold for heroes and monsters alike, whoever caused the condition.

**An effect** (`EffectSpec`) is what one use of one ability of one creature puts on another: conditions, limits, or
both, with one ending. A creature has a condition exactly while some effect on it grants it, so a hero that two monsters
have poisoned stays Poisoned until both effects are over. The same effect come again does not stack: it has its ending
afresh. **An effect whose conditions a creature is all immune to leaves nothing on it** (since rules version 12):
whoever cannot be Poisoned is not kept from healing "while Poisoned". An effect that has a condition left over, or gives
none, does the rest. **It is the same with what a creature is immune to for now** (since rules version 19), as a hero is
to being Frightened in its Rage: the use leaves nothing on it, and whoever could only be given what it is immune to is
no target of it and makes no save. An effect that it had before and that has no effect on it in a paladin's aura is
another matter ([Who charms, frightens and poisons](#who-charms-frightens-and-poisons)).

**When an effect ends:**

| The text | Ends |
| --- | --- |
| "until the start (the end) of the wyvern's next turn", "... of its next turn" | When that creature's place in the order comes round, whatever has become of it: the poison of a wyvern that has died in between is over when the wyvern would have acted. The end of the "next turn" of a creature whose turn it is now is the end of the one after |
| "before the end of this turn" | With the turn in progress |
| "for 1 minute" | After ten of the victim's own turns |
| "repeats the save at the end of each of its turns" | On a success; it is a save like any other, with Bless and an aura |
| "until the end of its next turn, at which point it repeats the save. Second Failure: ..." | With that one save, which ends it or brings what follows ([Longer effects](#longer-effects)) |
| "ends for the target if it takes damage or a creature within 5 feet of it takes an action to wake it" | With the first damage, or when an ally wakes it |
| "until the grapple ends" | With the hold (below) |
| Prone | When the creature stands up |
| "for 1 hour", "for 10 minutes" | Not in this fight |

**What each condition does** is the text of the seed:

- **Advantage and Disadvantage are gathered first and netted once.** Three sources of Disadvantage and one of Advantage
  make a plain roll (`Circumstances`; the sentence is not in the seed, see [Assumptions](#assumptions)). Until rules
  version 5 the engine netted them source by source, and a third one counted again.
- **Saving throws know the conditions.** A creature that is Paralyzed, Stunned, Petrified or Unconscious fails a
  Strength or Dexterity save without a roll; a Restrained one makes a Dexterity save with Disadvantage.
- **Prone.** Disadvantage on its own attacks; Advantage on attacks against it from within 5 ft, Disadvantage from
  farther away. It cannot walk, and stands up for half its Speed, which it cannot with less left or at Speed 0.
  Crawling is not played. A mover knocked down by an opportunity attack stops where it was struck. **A creature that
  comes back from 0 Hit Points lies Prone** (the seed, Unconscious: "When this condition ends, you remain Prone"), by a
  heal or by a natural 20.
- **Grappled.** Speed 0, and Disadvantage on attacks against anybody but the creature that holds it.
- **Frightened.** Disadvantage on attacks and on the escape check while what it fears is not dead, and no step that
  brings it nearer to that. In this arena everything is in sight.
- **Unconscious** above 0 Hit Points: Speed 0, Incapacitated, a hit from within 5 ft is a Critical Hit, and the creature
  that wakes is Prone. **Petrified** and **Charmed** are under [Longer effects](#longer-effects) (since rules version
  12).
- **Stunned** no longer makes the Speed 0: the seed's text has no such sentence.
- **Incapacitated**, by any road, ends concentration.

**Holds.** The attack or action holds with one limb, or with as many as its text gives it (the chuul two, the aboleth
four, the kraken ten); with all of them full its hits deal their damage and hold nobody more, and it never holds one
creature twice. A hold ends the moment the holder is dead or Incapacitated, the two are farther apart than the attack
reaches, or the creature held drops to 0 Hit Points. The creature held may spend its action to break free: one check,
the better of Strength and Dexterity, against the highest of the escape DCs that hold it (an `ability` event `Escape`
with no target and no damage). It loses the action either way; if it is free it has its movement. The tyrannosaurus and
the giant crocodile cannot aim their Tail at what their jaws hold.

**Limits** come from the texts too: a Speed that is 0, halved or lower by some feet, no Reactions, no regaining of Hit
Points (a heal gives 0, a natural 20 on a death save is a plain success), one of an action and a Bonus Action a turn,
and Advantage or Disadvantage on the next attack roll by or against a creature, which that roll uses up, hit or miss.
Penalties to rolls and to the Armor Class, and a creature that is sent away, are under [Longer
effects](#longer-effects).

**In what order.** A hit deals its damage first; a target that it drops gets nothing more (what the text gives the
attacker itself, as the pirate captain's Rapier does, it gets all the same). A push or a pull comes before the condition
of the same sentence. Some hits ask for a saving throw (the ghoul's claw): it is rolled once, and a success stops all of
it. A save action hurts everybody it catches, is logged, and then does the rest to those that failed and are still up.
Every way of making an attack does it: on its own turn, as an opportunity attack, as a legendary action.

**In the log.** Each condition gained or lost is one `condition` event: who, which condition, by whom, the attack or
action that gave it or how it ended (`ended`, `saved`, `stood-up`, `escaped`, `let-go`, `damage`, `woken`), and
`applied`. Only a change is logged: a second Poisoned on a poisoned creature is not. Limits are not logged.

### Who charms, frightens and poisons

Heroes have something against these three conditions since rules version 19
([hero-play.md](hero-play.md#against-fear-charm-and-poison)): a Berserker's Rage and two auras of the paladin keep
Charmed and Frightened away, a bard has a failed save rolled again, a monk takes one of the three off itself, and a
druid of the Land cannot be Poisoned. What the stat blocks bring against them:

| | Who | What a protection does |
| --- | --- | --- |
| Frightened, and nothing else | the cloaker's Moan, the doppelganger's Unsettling Visage, the lion's Roar, the mummy's Dreadful Glare, the quasit's Scare; the auras of the pit fiend and the sea hag; the spell Fear of the white and the black dragons, adult and ancient, and of the lich | Whoever is immune is no target and makes no save. The spell also makes its victims run: they do not |
| Frightened, with more | the ghost's Horrific Visage, which hurts; the rakshasa's Baleful Command, which hurts and makes Incapacitated; the tarrasque's Thunderous Bellow, which hurts and deafens; the oni's Nightmare Ray, by a hit | The save is asked, and all the rest comes. A bard has a failed save against the command rolled again also for whoever cannot be Frightened, for the turn is lost all the same |
| Charmed | the pirate's Enthralling Panache; the sprite's Enchanting Bow, by a hit; the lamia's Corrupting Touch, with Poisoned and damage | The same: the pirate cannot aim at whoever is immune, and the other two still hurt |
| Poisoned, by a hit | the assassin, the bearded and the bone devil, the couatl, the ettercap, the giant centipede, the giant vulture, the hill giant's Trash Lob, the homunculus, the merrow, the quasit's Rend and the wyvern; the pit fiend's Bite, after a save | What the text says "while Poisoned" goes with the condition: the devils' "can't regain Hit Points", and the pit fiend's damage at the start of each turn |
| Poisoned, by a save | the auras of the ghast and the hezrou (Stench); the chuul's tentacles, the dretch's Fetid Cloud, the pseudodragon's Sting, the vrock's Spores | The chuul's Paralyzed hangs on its poison ("While Poisoned, the target has the Paralyzed condition"): whoever is rid of the one is rid of both (`hangsOn` in [the mechanics file](#the-mechanics-file)). The vrock's Poison damage at the start of each turn goes with its poison too. The cloud still takes the Reactions |

- **Command is no help to anybody**: its Grovel is no condition, so nobody is immune to it, and Countercharm does not
  meet it. The same holds for Banish, for a Hold Monster and for what only stuns.
- **A Hypnotic Pattern** charms, and no monster casts one at a hero. A friend's catches him since rules version 21: the
  aura and a Berserker's Rage keep it off him, and a bard has his failed save rolled again. Since rules version 23 it
  leaves on him what its text says, Charmed and with it Incapacitated and a Speed of 0, and the two hang on the charm: a
  monk ends all of it at the end of his turn (Self-Restoration), and in a paladin's aura none of it is felt. No monster's
  stat block in the seed is immune to Incapacitated and not to Charmed.
- **Not played, so met by nothing**: what the aboleth, the chain devil, the death dog, the harpy, the nalfeshnee, the
  otyugh, the phase spider, the roper, the sphinx of valor and the vampire familiar do with these conditions, the
  kraken's Toxic Ink, and the sleep after the homunculus's and the pseudodragon's poison.
- **In the aura of a paladin a condition "has no effect on that ally while there".** It is not gone: the creature is
  asked as one that has not got it for as long as it stands there, and has it again a step outside. Nothing is logged of
  that. A creature that a Hypnotic Pattern holds can act there again, concentrate and rage. Two choices of ours: a walk
  that it began in the aura it finishes outside, and only then is it held (to stop it could leave it on an ally's cell);
  and when the pattern takes hold of it again, its Concentration or Rage ends at the end of the turn then being played, not
  in the middle of it.
- The rules know no side. A monster has none of these features today, and one that is immune by its stat block has been
  no target since rules version 12.

## Traits, reactions and dying

Since rules version 7. What a trait does is a `Feature` of the monster (`MonsterTraits`), as a class feature is of a hero:
the engine asks every creature the same questions and knows no trait by name.

**A monster dies the instant it drops to 0 Hit Points** (not in the seed: see [Assumptions](#assumptions)). It makes no
death saves, nobody has to finish it off, and its cell is free at once. Heroes keep their death saves. Until rules version 7
some 9 to 13% of the monsters a party dropped got up again on a natural 20.

**What a stat block says about dying** is played at that moment:

- *Death Burst* (four mephits and the magmin) and *Death Throes* (the balor) are save actions that go off once, from the cell
  the monster died on, whoever killed it and on whoever's turn. Like every area they catch whoever is in it, on either side, those at 0
  Hit Points too, so that one mephit's burst can set off the next one's. If the last hero standing falls to the burst of the last monster, nobody has won.
- *Undead Fortitude* (the zombie and the ogre zombie): "If damage reduces the zombie to 0 Hit Points, it makes a Constitution
  saving throw (DC 5 plus the damage taken) unless the damage is Radiant or from a Critical Hit. On a successful save, the
  zombie drops to 1 Hit Point instead." The damage of one hit, spell or breath is one amount for this, and it is Radiant when
  any part of it is.

**Traits that change a roll** go into the same netting as everything else that gives Advantage or Disadvantage:

| Trait | What the engine does |
| --- | --- |
| Pack Tactics | Advantage on an attack against a creature that another of the monster's side, one that can act, stands within 5 ft of |
| Bloodied Fury, Bloodied Frenzy, Blood Frenzy | Advantage on attacks while the monster is Bloodied (the giant boar: melee attacks; the berserker: saving throws as well), or against a creature that is not at its full Hit Points (the sahuagin) |
| Blurred Form | Attacks against the steam mephit have Disadvantage unless it is Incapacitated |
| Magic Resistance | Advantage on a save that a spell forces, the repeated ones of its effect too; not on one against a feature such as Stunning Strike |
| Greater Magic Resistance (the rakshasa) | It succeeds on such a save, and spell attacks miss it, all without a roll |
| Agile | Its walk provokes no opportunity attack |
| Nimble Escape, Cunning Action, Deathless Agility (bonus actions) | With the last two it may Dash for its Bonus Action (since rules version 17). The engine would let it Disengage for it with all three, and no policy does yet. It does not hide, so the first two stay gaps |

**Legendary Resistance.** "If the dragon fails a saving throw, it can choose to succeed instead", three, four or six times a
day, and a fight is a day. **The monster spends it whenever it fails a save with a condition at stake, or a limit on what it may do on its turns**
(its Speed, its actions, its Reaction, its healing): Hold Person, Stunning Strike, the repeated save of either. It does so as long
as it lasts, and never for damage alone or for Disadvantage on one attack roll (Vicious Mockery). The choice is the simulator's:
a save falls on other creatures' turns, when nobody asks the monster's policy. Until rules version 22 heroes knew nothing of it
and went on casting into it; now, while a use is left, they count what a failed save does beyond damage for nothing against that
creature ([the chance that a save fails](#the-chance-that-a-save-fails)).

**An attack's own words.** "with Advantage if the target is Grappled by the bugbear", "or 6 (1d4 + 4) Piercing damage if the
swarm is Bloodied", "plus 2 (1d4) Slashing damage if the attack roll had Advantage": the attack carries when it rolls with
Advantage and what it deals at which moment, added to its damage or in place of it. "Had Advantage" means the roll as it was
netted: a goblin that is Poisoned and strikes at somebody who lies Prone had none.

**Absorption** (the clay, flesh and iron golem, the shambling mound): damage of the type does nothing to the creature, and it
regains as many Hit Points, after any halving by a save. When one blow brings damage of another type as well, that comes
first, and a creature it kills regains nothing.

**Parry and Riposte.** "The bandit adds 2 to its AC against that attack, possibly causing it to miss." The creature parries a
hit of a melee weapon attack that the bonus turns into a miss, and only such a hit; one in the attacker's critical range hits
whatever the Armor Class. The attack is then a miss in every way. It takes the creature's Reaction, the same one an
opportunity attack takes. **Whichever comes first gets it:** a creature parries the first hit it can turn, and one that has
struck at somebody walking away has nothing left to parry with. A hit that the bonus would not turn costs nothing. After a
Riposte the pirate captain strikes back with its Rapier if the attacker is in reach. Melee attacks made with a spell are not
parried; no hero has one.

**In the log** each of these is an `ability` event: `Death Burst` and `Legendary Resistance` with the cost `none`, `Parry` and
`Riposte` with the cost `reaction` before the attack that missed; what a creature absorbs is a `heal` of its own.

## Routines and moves

Since rules version 9.

**A save action as a part of a Multiattack.** "The behir makes one Bite attack and uses Constrict." "It can replace one
attack with a use of Shield Bash." Until rules version 9 such an action was played on a turn of its own or not at all,
and the Multiattack had a gap. Now each part of a routine is an attack, a save action, or the choice between the two
(`AttackRoutine.Slot`), and the parts are played in the stat block's order. 37 monsters have such a part (18 may cast a
spell in the place of an attack as well: [Spells](#spells)):

| What the text says | Monsters |
| --- | --- |
| "... and uses" it: a part of its own | aboleth, behir, chain devil, chuul, doppelganger, erinyes, giant constrictor snake, glabrezu, kraken (Fling or Lightning Strike), marilith, mummy, mummy lord |
| "It can replace one attack with ...": the last of them, or the one that the text names | chimera (its Claw), gladiator, horned devil, lamia, lion, pirate, salamander, wight, the bronze, copper, gold and silver dragons (young, adult, ancient) and the adult and ancient brass dragon |
| "It can replace two attacks with ...": a routine of its own with one part for the last two | young brass dragon |
| "It can replace any attack with ...": every attack | guardian naga |
| "... or uses Holy Burst twice": a routine of its own beside the attacks | planetar |

The engine keeps the use to the Attack action that the creature is making (`TurnApi.useInRoutine`): it takes the place of one
attack of it, or stands beside the attacks as a part of its own, and a limit (Recharge, so many a day) is spent as by any other use.
How often each part comes up, and that every part is made once, is the policy's to see to, as it is with the attacks: the engine
would let a behir constrict twice in one Attack action, as it would let it bite twice. The kraken's Swallow stays a gap, and so does the clay golem's extra attack ("if it used Hasten
this turn").

**A target in some state.** Thirteen of the save actions ask for one, twelve of them of a state that a fight brings
about: "one creature within 5 feet that has the Prone condition" (the Trample of the elephant, the gorgon and the
mammoth), "one creature Grappled by" the monster (the aboleth's Consume Memories, the chuul's Paralyzing Tentacles, the
glabrezu's Pummel, the kraken's Fling), "each creature Grappled by" it (the otyugh's Tentacle Slam) or "each creature
that isn't currently affected by this breath" (the four gold dragons' Weakening Breath; it asks after the breath of that
dragon, not of another). Whoever is not in that state is not caught. The otyugh's is an action of its own and no part of
its Multiattack. The kraken's throw itself is not played: what it flings takes the damage and lies Prone where it is
held. The thirteenth is the sea hag's aura, below. Ten more spare some or all of the monster's own side and leave out nobody that it
fights ([Whom an area catches](#whom-an-area-catches)).

**A legendary option that uses an action by name.** The kraken's Storm Bolt "uses Lightning Strike", the mummy lord's Glare
"uses Dreadful Glare". They are played as those actions at the cost of a legendary action, and a limit of the action is shared.

**Charge** (the troll: "up to half its Speed straight toward an enemy it can see"; the xorn: "up to its Speed or Burrow Speed
..."). A Bonus Action that adds that many feet to the movement of the turn, as the Dash does with an action. The walk that
spends them is a walk like any other and provokes opportunity attacks. That it goes straight is not enforced, and a xorn does
not burrow.

**Rampage** (the gnoll warrior and the giant hyena, 1/Day: "Immediately after dealing damage to a creature that is already
Bloodied, the gnoll moves up to half its Speed, and it makes one Rend attack"). It may be used on the rest of a turn on which an
attack of the monster has damaged a creature that was at half its Hit Points or fewer before that hit. It is a Bonus Action: a
walk of up to half the Speed, which provokes as any walk does and costs none of the turn's movement, and one attack with the
weapon that the text names. A creature that falls on the walk has spent it and attacks nobody.

**Teleport** (the balor 60 ft, the blink dog 40 ft with a Recharge of 4-6 and the marilith 120 ft with one of 5-6 as a Bonus Action;
the nalfeshnee 120 ft as an action): to a free cell within that range. It provokes nothing, passes walls and creatures, leaves a
hold behind, and costs no movement. "A space it can see" is not asked of the walls, as nowhere in this engine. The balor's
"willing demon" that it may take along stays where it is.

**In the log** a charge, a rampage and a teleport are each an `ability` event with 0 targets and 0 damage, before the `move` and
the `attack` that belong to it.

## Longer effects

Since rules version 12. What follows holds for whoever causes it; today only monsters do.

**An effect in two stages.** "First Failure: The target has the Incapacitated condition until the end of its next turn,
at which point it repeats the save, ending the effect on itself on a success. Second Failure: The target has the
Unconscious condition for 1 minute." The creature repeats the save once, at the end of its next turn; a turn that was
going on when the effect came is not that turn. A success ends it, a failure brings the second stage in its place. A
success at the first save is a success, and nothing follows. **Several of one name share the save:** a hero that has
failed against three gazes repeats one save at the end of its next turn, against the highest of their DCs. A success
ends all three, and a failure turns it to stone once. It is the same with a save that is repeated at the end of every
turn, whoever asks for it. Effects of different names ask for a save each. Twelve rows have two stages:

| First failure | Second failure | Whose |
| --- | --- | --- |
| Incapacitated | Unconscious, until any damage or an ally within 5 ft that spends an action to wake it (the wyrmling and the young dragon: at most a minute) | the four brass dragons' Sleep Breath |
| Incapacitated | Paralyzed for a minute, with the save again at the end of each turn | the four silver dragons' Paralyzing Breath |
| Restrained | Petrified | the basilisk's and the medusa's Petrifying Gaze, the gorgon's Petrifying Breath, the cockatrice's Petrifying Bite |

Nothing in a fight ends the stone: the cockatrice's lasts 24 hours, and the other three texts give no end. In the seed
the Greater Restoration spell does (level 5, an action, touch, 100 GP of diamond dust), and the simulator lacks it.

**Stone.** A Petrified creature has Resistance to all damage it is not immune to, beside a vulnerability it may have, and
cannot be Poisoned (the seed).
**One that nothing in the fight can turn back is out of it**, as one at 0 Hit Points is: nobody attacks it, heals it or
waits for it, and a side of which everybody is down or of stone has lost. It keeps its cell and its Hit Points, and an
area that catches it still hurts it. A lone hero of stone has lost; in the figures of an evaluation one is no survivor
and has kept no Hit Points.

**Sleep.** A creature that sleeps is Unconscious above 0 Hit Points and can be attacked. Damage wakes it, and it is then
Prone. `TurnApi.wake`: an ally within 5 ft spends its action (an `ability` event `Wake`, with no target and no damage,
then the conditions that are gone, with the cause `woken`).

**Charmed** (the lamia's Corrupting Touch, the pirate's Enthralling Panache, the sprite's Enchanting Bow). The seed:
"You can't attack the charmer or target the charmer with damaging abilities or magical effects." So the charmer is not
among the opponents the creature may choose from: no attack, no spell and no save action is aimed at it, and no
opportunity attack is made at it. An area aimed at somebody else may still catch it.

**After a charge.** "If the target is a Large or smaller creature and the boar moved 20+ feet straight toward it
immediately before the hit, the target takes an extra 3 (1d6) Piercing damage and has the Prone condition." 18 attacks
have such a sentence. A hit follows on a charge when it is the creature's first attack roll since it walked, on its own
turn, and each of the last steps that make up those feet brought it nearer to its target. Walks that follow on each
other are one, those of a Bonus Action too; an attack roll, a spell, a teleport, or a push in between ends the charge.
"Straight" is no more than that: a walk that goes round somebody and comes nearer with each step counts. Two attacks
that a Multiattack makes after the walk do not both carry it. The minotaur of Baphomet's Gore is read and not played:
the whole attack has a Recharge, which no attack here has.

**Pushes and pulls.** "The target is pushed up to 60 feet straight away from the dragon and has the Prone condition."
"The balor pulls the target up to 25 feet straight toward itself." The creature is moved cell by cell along the straight
line through the two, the whole distance, and **stops before a wall, the edge of the map and a cell that holds any
creature that is not dead**: it goes nowhere that it could not stay. A walker may pass its allies and an Incapacitated
opponent; a creature that is pushed may not. A pull ends beside the monster. It is no walk: it costs nothing, nobody
strikes at the creature on its way (not in the seed: see [Assumptions](#assumptions)), and neither a Speed of 0 nor fear
keeps it. A hold that is then too long breaks. An area that pushes several pushes the farthest first, so that none
stands in the way of one behind it. A mover that an opportunity attack pushes has its walk cut short. Thirteen rows push
or pull: the four bronze dragons' Repulsion Breath, the two silver dragons' Cold Gale, the balor's Flame Whip, the chain
devil's Conjure Infernal Chain, the fire giant's Hammer Throw, the merrow's Harpoon, the satyr's Hooves, the shambling
mound's Charged Tendril and the tough boss's Warhammer.

**Damage that goes on.** At the start of each turn of the creature that bears the effect, after what ends then and
before its death save, its Regeneration and all it does:

- *The pit fiend's and the vrock's poison* deal Poison damage while the creature is Poisoned. It is damage like any
  other: it meets Resistance and Temporary Hit Points, may break concentration, and is a failed death save for a
  creature at 0 Hit Points.
- *The infernal wound* of the bearded and the horned devil: "While wounded, the target loses 5 (1d10) Hit Points at the
  start of each of its turns." Hit Points that are lost are no damage: nothing reduces them, they go past Temporary Hit
  Points and touch no concentration, and a creature at 0 Hit Points has none to lose. A creature has one such wound at a
  time, whichever devil dealt it. It closes after a minute or when a spell restores Hit Points to the creature (Lay on
  Hands is no spell).
- A creature that drops from either does nothing on that turn, and makes its first death save on its next one.
- Of several such effects of one name only the most potent counts ([Assumptions](#assumptions)).

**Auras that a turn starts in.** The ghast's and the hezrou's Stench, the pit fiend's Fear Aura and the sea hag's Vile
Appearance are save actions that cost nothing (`Feature.aura`): a creature that starts its turn within the Emanation of
one that is above 0 Hit Points saves, of either side unless the text spares the monster's own (the pit fiend's asks each
enemy), after what goes on costing it and before it acts, against each such creature in the order of the fight. The effect lasts until the start of its own next turn, when it saves again. The pit fiend's is
there only while the fiend is not Incapacitated; the sea hag's asks only a Beast or a Humanoid that can see it. A
creature at 0 Hit Points saves too, and may be immune from then on, but nothing comes upon it.

**What burns around a monster is not built.** "At the end of each of the balor's turns, each creature in a 5-foot Emanation
originating from the balor takes 13 (3d8) Fire damage": the Fire Aura of the balor, the azer sentinel, the salamander and
the fire elemental (10 ft), and the remorhaz's Heat Aura. Nobody saves, so it is damage for everybody who fights near the
monster, and it makes these monsters much harder: the party library of level 17, which held six packs of remorhazes until library
version 3 and holds three since, was won 0.26 of the time with it and 0.37 without (library version 2). How hard those fights are to be is a decision about difficulty that is
still open, and until it is taken the five traits are gaps.

**What comes off rolls and off the Armor Class** (`Limits.Penalties`, since rules version 18). Ten rows of the dragons:

- *Weakening Breath* (the gold dragons): "The target has Disadvantage on Strength-based D20 Tests and subtracts 3 (1d6)
  from its damage rolls", with the save again at the end of each of its turns. Disadvantage on Strength is Disadvantage
  on Strength saves, on the check to escape a grapple when it is made with Strength, and on the attack rolls of attacks
  that use Strength. A creature that is weakened tries to escape with whichever of Strength and Dexterity then has the
  better chance. The die comes off each damage roll, which does not go below 0: once for each hit, and once for the one
  roll of a spell with an area. It comes off no damage that goes on or comes later. That last
  is a reading of ours.
- *Giggling Magic* (the copper dragons): a d6, or the ancient one's d8, off each attack roll and each ability check, and
  off no saving throw. A natural 20 stays one.
- *Noxious Miasma* (the green dragons): 2 off the Armor Class.
- *Cloud of Insects* (the black dragons): Disadvantage on the saves to keep a concentration.

Of two effects of one name the worse counts, once. No Legendary Resistance is spent on any of them.

**Sent away** (the gold dragons' Banish, since rules version 18): "the target has the Incapacitated condition and is
transported to a harmless demiplane until the start of the dragon's next turn". Such a creature is not in the fight and
not out of it either (`Combatant.isAway`): it is no target and in no area, stands in nobody's way, gives no aura and
gets none, cannot be healed or woken, and holds nobody. Its turns come round and are lost, and what lasts on it runs on,
damage at the start of its turns too. A side whose last creature is away has not lost. It comes back to its cell, or to
the nearest free one when somebody stands there; the space "of the dragon's choice within 120 feet of the dragon" is not
played, which would let a dragon drop a hero far from the others. A creature that dies there does not come back.

**In the log.** What an effect costs is an `ability` event with the name of the attack or action it came with, by
whoever caused it, of cost `none` with the damage or the Hit Points lost, after all that it caused. An aura is one too,
with one target and no damage, for each creature that saves. A push
or a pull is a `move` of the creature moved, with `costFt` 0, before the conditions that come with it. Penalties are not
logged: an attack that one made miss shows the face of its d20, and damage is what was left of it. That somebody is away
shows in the `condition` event of its Incapacitated, and a `move` with `costFt` 0 follows when it comes back to another
cell.

## Spells

Since rules version 18. "The dragon casts one of the following spells, requiring no Material components and using
Charisma as the spellcasting ability (spell save DC 20, +12 to hit with spell attacks)". A monster casts as its stat
block says: with that DC and that bonus, without spell slots, at will or so many times a day. It does not use the
heroes' way of casting: **a spell of a monster is one of its attacks or one of its save actions that carries the mark of
a spell** (`SpellMark`: its level, whether it asks for concentration, what it does later). So the policy weighs it as it
weighs any of them, and everything that asks whether something is magic gets the right answer: Magic Resistance, the
rakshasa's Greater Magic Resistance, a repeated save.

**Fourteen spells are played** (`MonsterSpellCatalog`): those that the adult and ancient dragons have for a fight. The
entries are written by hand from the texts of the seed, and `MonsterSpellCatalogTest` looks every number of them up
there. A spell the heroes have too (Fireball, Guiding Bolt, Mind Spike, Scorching Ray) takes its numbers from their
catalogue.

| Spell | Played as | Of its text not played |
| --- | --- | --- |
| Acid Arrow | A spell attack; more Acid damage at the end of the target's next turn; half of the first damage on a miss | |
| Guiding Bolt | A spell attack; the next attack roll against the target has Advantage | |
| Ice Knife | A spell attack; hit or miss, everybody within 5 ft of the target saves against Cold damage | |
| Scorching Ray | Three spell attacks, one more for each level above 2, one after the other; those that are left when a target drops go at the next | |
| Fireball, Flame Strike, Shatter | A sphere, half on a success | Objects; the Construct's Disadvantage against Shatter |
| Ice Storm | A sphere of 20 ft, half on a success | The ground that becomes Difficult Terrain |
| Vitriolic Sphere | A sphere of 20 ft, half on a success; more Acid damage at the end of the next turn for those that failed | |
| Mind Spike | One creature, half on a success | Its concentration: what it holds, "you also always know the target's location", has nothing to act on here, and it would keep the dragon from casting another |
| Command | One creature, and one more for each level above 1. The word is **Grovel**: on its next turn the target falls Prone and its turn is over. One that cannot be Prone is told to Halt | The other words |
| Fear | A cone of 30 ft. The Frightened creature takes the Dash action on each of its turns and runs from the caster | It drops nothing; and it never saves, because that takes a space without line of sight to the caster, and everybody is in sight here. The spell ends with the concentration, or after a minute |
| Hold Monster | One creature at level 5: Paralyzed, with the save again at the end of each of its turns | |
| Invisibility | On the caster itself, until it makes an attack roll, deals damage or casts a spell | On anybody else |

Later damage comes once, as a roll of its own, also when the target lost that turn or the caster is dead, and is not
doubled by a critical hit.

**Where a spell is cast:**

- **In the place of an attack**, where the Multiattack says so ("It can replace one attack with a use of Spellcasting to
  cast Scorching Ray (level 2 version)"): the adult and ancient dragons but the white one.
- **With a legendary action**, where the option says so: "Fiery Rays. The dragon uses Spellcasting to cast Scorching Ray
  (level 2 version)." 29 options of 25 monsters, among them 21 that can be taken once a round.
- **With the whole action**, any spell of the action Spellcasting that forces a saving throw. A spell with an attack
  roll is not cast that way: a dragon's is worth less than the three attacks it would take the place of.
  **Invisibility** takes the whole action of a monster that has it at will: the blue dragons, the archmage, the lich and
  the green hag. It is weighed against whatever else the action could do, and only the hag, whose claws are weak, hides
  about once a fight; a blue dragon does in one fight of fifty. A monster that has it once or twice a day (the mage, the
  djinni, the efreeti, the rakshasa) does not cast it, because nothing counts the uses of a spell on oneself; it is a gap
  there. For the archmage and the hag it is the only spell of their lists that is played, and that is not enough for the
  action Spellcasting to count as played: it stays their gap.

A spell with so many uses a day has one count, however it is cast. An attack has no count in the engine, so a spell with
an attack roll is played only when it is cast at will, as all of the dragons' are.

**A monster concentrates as a hero does**: on one spell at a time, with a Constitution save for each damage it takes;
what the spell does to its victims ends with the concentration, and with the caster's death. The caster of a new one
lets the old one go. Fear, Hold Monster and Invisibility ask for it.

**A creature that runs from Fear** stands up if it lies Prone, takes the Dash and goes as far from the caster as it
gets, by a way on which no step brings it nearer to anything it fears, and no farther than into the aura of a paladin in
which it fears nothing (since rules version 19). A Berserker that can still begin a Rage begins it before it would run,
and has its turn. Where nothing is farther off it stays and does what it can, with the Disadvantage of the Frightened.
It keeps its Bonus Action. If it fears two, it goes from the nearer.

**The level a spell is cast at** stands in the texts of the Multiattacks and of the legendary options. In the lists it
does not: the seed's column for it is empty for all 342 monsters. A spell that no other row names is cast at its own
level (see [Assumptions](#assumptions)).

**Set aside** are the spells of the lists that hold nothing for a fight in this arena, each with its reason in the
overrides file under `spells`: knowledge and senses (Detect Magic, Scrying), talk (Tongues), illusions that hurt nobody
(Disguise Self), weather and water, light and tricks (Prestidigitation), travel away from the fight (Plane Shift,
Teleport), whatever takes a minute or longer to cast (Raise Dead, Create Undead), and what works against Celestials,
Fiends and Undead or against a curse. **Three are set aside as a simplification**, because they would do something:
Modify Memory (whoever fails is Charmed and Incapacitated; somebody the caster fights has Advantage on the save, and any
damage ends it), Greater Restoration (it would free a friend of a Hypnotic Pattern) and Dispel Magic
(it would end a hero's Haste or Bless). **Shapechange** is set aside because the seed does not say what a stat block
limits it to. By the text of the spell, which is all that is there, it gives Temporary Hit Points equal to the Hit
Points of the new form; dragons, the couatl and the deva have it at will, and would have as many of them as they liked.
A monster whose list holds nothing else has no gap for it: that is so of nine of the 48 lists.

**In the log** a cast is one `spell` event, as a hero's is, with no `attack` for its attack rolls and no `ability` for
its saves; `cost` says `legendary` when a legendary action paid for it. Later damage is an `ability` event of cost
`none` with the name of the spell. A creature that grovels has a `controlDenied` event in the place of its turn, and one
that runs a `dash` and a `move`.

## How complete a monster is

`MonsterCompiler.compile` turns the seed rows and the transcription into a `MonsterTemplate`. Every row of the stat
block ends up in exactly one of three places:

- **played**: an attack, a part of a routine, a legendary option, a save action, a list of spells of which some are cast, a
  charge, a rampage or a teleport, a trait or a reaction the engine knows;
- **set aside**: it has no bearing on a fight in this simulator (see [Assumptions](#assumptions));
- **a gap**: it matters and the engine does not play it. Gaps are kept on the template by section and name.

`MonsterFidelityCoverageTest` checks this for all 1,396 rows of the 342 stat blocks, so nothing is dropped silently. One
row is no row of a stat block, and the overrides file takes it out by name: the ancient copper dragon's "Spike (level 5
version)", a line break of the source gone wrong.

Each template is graded from its gaps:

| Tier | Meaning | Monsters |
| --- | --- | --- |
| `full` | Nothing that matters in a fight is missing. | 195 |
| `partial` | Every action is played. What is missing is passive or secondary: traits, bonus actions, reactions, legendary options the engine does not play, some spells of its list, a sentence about what a hit or a failed save does that is not read. | 88 |
| `minimal` | At least one action is not played (an action that forces a saving throw, deals no damage and does something that is not read, Spellcasting of which no spell is cast, a Recharge attack, part of its Multiattack), or the monster cannot attack at all. Fights understate it. | 59 |

Before phase 2 the counts were 58, 140 and 143, after it 68, 155 and 118, with conditions 92, 133 and 116, with traits
and reactions 127, 98 and 116, with routines and moves 138, 104 and 99, and with longer effects 172, 79 and 90.

Gap sections are `action`, `multiattack`, `bonus-action`, `reaction`, `legendary-action`, `trait`, `spell` (a spell of
the list that is not cast, by its name, when others of the list are; a monster that casts none of its list has the gap
`action` / `Spellcasting` instead), `on-hit` (the text of the named attack holds a sentence about a hit that is not
read, such as a curse) and `on-fail` (the same of the named save action and a failed save; the action itself is played).
**A sentence is read whole or not at all, and what is read is played even when another sentence beside it is not**: the
tarrasque's Bite grapples, and is a gap because it also restrains and forbids teleporting, in one sentence that is not
read. `on-fail` grades like `on-hit`: it makes a monster `partial`, not `minimal`. The compiler also lists under
`on-fail` the saving throw of a legendary option that makes an attack and forces a saving throw as well, and plays the
attack; no stat block in the seed has such an option today.

The 342 monsters have 242 gaps:

| Section | Before phase 2 | After phase 2 | With conditions | With traits and reactions | With routines and moves | With longer effects | With the actions for a Bonus Action | Now, with spells |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `action` | 205 | 129 | 119 | 119 | 113 | 98 | 98 | 63 |
| `multiattack` | 1 | 16 | 22 | 22 | 1 | 1 | 1 | 1 |
| `bonus-action` | 66 | 65 | 58 | 58 | 48 | 46 | 44 | 44 |
| `legendary-action` | 60 | 43 | 42 | 42 | 40 | 40 | 40 | 12 |
| `reaction` | 20 | 20 | 20 | 12 | 12 | 12 | 12 | 12 |
| `trait` | 169 | 169 | 171 | 63 | 63 | 59 | 59 | 56 |
| `spell` | 0 | 0 | 0 | 0 | 0 | 0 | 0 | 13 |
| `on-hit` | 154 | 154 | 84 | 63 | 63 | 36 | 36 | 36 |
| `on-fail` | 0 | 41 | 17 | 17 | 18 | 13 | 13 | 5 |
| all | 675 | 637 | 533 | 396 | 358 | 305 | 303 | 242 |

Five of the `bonus-action` gaps that conditions took away are Leap, which is set aside as a way of moving that the flat grid
does not have. The two `trait` gaps that came with them are damage defences with a condition of their own, which the compiler does not
apply: the rakshasa's Vulnerability to Piercing damage "from weapons wielded by creatures under the effect of a bless
spell", which every Piercing hit used to have, and the half-dragon's Resistance to the damage type of its origin.

The three `trait` gaps that spells took away are the hags' Coven Magic, whose spells hold nothing for a fight.

The seed has 187 rows that force a saving throw without an attack roll. 146 are played. The other 41 stay gaps:

| Why not played | Rows |
| --- | --- |
| A failed save deals no damage at once, or the seed has no damage row for it, and what it does is not all read | 25 |
| It happens in response to something: a reaction (the stone giant's Deflect Missile) | 1 |
| The target must be willing, or Charmed, Grappled, Incapacitated or Restrained (the bites of three vampires, the succubus's Draining Kiss) | 4 |
| It targets creatures in the monster's own space | 6 |
| It swallows a creature the monster has grappled (the kraken) | 1 |
| It is one step of an action the seed stores as rows of their own (the sphinx of valor's three Roars) | 3 |
| The monster teleports first (the solar's Radiant Teleport) | 1 |

**What a save action does beyond damage and is not read** stays a gap although the action is played. 5 of the 146 played
actions do something more: the kraken's throw, the wight's lower Hit Point maximum, the pseudodragon's sleep after a
"failure by 5 or more", and what the nalfeshnee's Horror Nimbus and the erinyes's Entangling Rope add. Each is one
`on-fail` gap.

32 monsters take legendary actions, all that have any. The lich and the solar have no option that is an attack, but
Disrupt Life and Blinding Gaze are save actions; the vampire as a bat and as mist has only the spell of Beguile. With
their spells left out, 23 of the 32 are best off attacking next to a single target that does nothing and 6 use a save
option (the adult and ancient black and brass dragons, the lich, and the kraken with its Storm Bolt); the solar keeps its
legendary actions there, because to blind such a target takes nothing from it.

`GET /api/v1/content/monsters` returns `creatureType`, `attacksPerTurn` and `fidelity { tier, gaps[] }` for each
monster, so a client can badge a monster and list what is missing. 338 of the 342 monsters can attack; the four that
cannot (seahorse, shrieker fungus, vampire bat form, vampire mist form) are still rejected as enemies. `hasAttack` and
that rejection are about attack rolls. No monster in the seed has a save action and no attack.

The tier counts and the gaps by section are a ratchet in `MonsterFidelityCoverageTest`: modelling more moves monsters
up and takes gaps away, and the numbers are updated when that happens. A move in the other direction means something
that was played no longer is.

## The mechanics file

The seed tables hold each action as one row. How often a monster attacks, with what, what its legendary actions do,
and where a breath weapon lands are sentences in those rows. They are transcribed ahead of time into
`sim-content/src/main/resources/mechanics/monster-mechanics.json`, one monster per line. Nothing is parsed while the
service runs.

```bash
./gradlew :sim-content:generateMonsterMechanics
```

`MonsterMechanicsGenerator` (in the `sim-content` test sources) reads the bundled seeds, applies a small grammar to
each Multiattack, attack and saving-throw text, and merges the hand-authored
`sim-content/src/test/resources/mechanics/monster-mechanics-overrides.json`. Run it and commit the result after
changing the generator, the overrides or the seeds. `MonsterMechanicsFileTest` fails if the committed file is not what
the generator produces, and the service refuses to start if a seed monster has no entry.

The generator stops on text it cannot read; it never guesses. The grammar reads 177 of the 188 Multiattacks. The rest
come from the overrides: the hydra ("as many Bite attacks as it has heads", taken as five) and the fifteen
lycanthrope forms, which share one Multiattack text although each form has only some of the attacks.

For each monster the file holds, where they apply:

| Property | Holds |
| --- | --- |
| `multiattack` | The alternatives ("three Rend attacks", "or two Rock attacks"), each a list of steps, and the swaps allowed; a step or a swap names attacks, or in `abilities` what else it uses (a save action, or a spell: `{"spell": "Scorching Ray", "level": 2}`) |
| `legendary` | Uses a round and each option: the attacks it may make and any move or teleport first, the action it uses by name (`use`), or the spell it casts (`spell`, `level`, `dc` where the option prints one of its own, `onItself`); and `oncePerRound` |
| `spellcasting` | What the action Spellcasting lists: `dc`, `attackBonus`, `spells` by name, each with the `level` it is cast at and `perDay` unless it is at will, and `setAside`, the names that hold nothing for a fight |
| `flatDamage` | Plain-number damage the seed's damage table leaves out |
| `conditionalDamage` | The seed's damage rows that a hit deals only at certain times: `row`, `when` (`advantage`, `self-bloodied`, `target-bloodied` or `target-held`, or a charge, `{"chargeFt": 20}`; none where the engine does not know the condition), and `instead` where the row takes the place of the first one |
| `limitedUse` | Attacks that are not at will ("Recharge 5-6") |
| `effects` | What each attack does on a hit beyond damage: `onHit`, a list of effects, and `unread`, a short label for each thing that was not read; and `advantageWhen`, when it rolls with Advantage (`target-hurt`, `target-held` or `first-round`) |
| `regeneration` | Hit Points a turn, and the damage types that stop it |
| `saves` | For each row that forces a saving throw without an attack roll: its section, the shape and size of the area, what a success does, which damage rows a failed save does not deal at once, the once-a-round and immune-after-a-success facts, what it does beyond damage (`onFail`, a list of effects, and `unread`), whether it goes off when the monster dies (`onDeath`), whether it is an aura that a creature's turn starts in (`aura`: `always` or `unless-incapacitated`), the state its target must be in (`targetNeeds`: `prone`, `held-by-self`, `not-under-it` or `beast-or-humanoid-that-sees`; or whom of its own side it spares: `enemy`, `not-undead` or `not-a-demon`), and why the engine cannot play it, if it cannot |
| `traits`, `actions`, `bonusActions`, `reactions` | Every other row, with a kind: `non-combat`, `save`, `spell`, `regeneration`, `other`, or the name of a trait, a reaction or a move the engine plays (below) |

**Traits and reactions** (`TraitGrammar`). A row is a trait the engine plays when its name is one of these and its text is,
word for word, the one the engine knows, in which only the monster's own name differs. The generator stops on any other text
under such a name, so a trait never stands for more, or for less, than it says. Most are a plain word: `pack-tactics`,
`magic-resistance`, `greater-magic-resistance`, `bloodied-fury`, `bloodied-melee-fury` (the giant boar), `bloodied-frenzy`,
`blood-frenzy`, `blurred-form`, `agile`, `undead-fortitude`, and, of the bonus actions, `disengage-or-hide`, `dash-disengage-or-hide` and
`dash-or-disengage`. Three carry something of their own and are objects:
`{"kind": "legendary-resistance", "uses": 3}`, `{"kind": "absorption", "type": "fire"}` and
`{"kind": "parry", "acBonus": 3}`, with `"counter": "Rapier"` for a Riposte.

**Moves** are read in the same way from the bonus actions, and the Teleport of the nalfeshnee from the actions:
`{"kind": "charge", "speed": "half"}` (or `full`), `{"kind": "rampage", "attack": "Rend"}` and
`{"kind": "teleport", "rangeFt": 60}`. What a row costs is its section, and its limit is the seed's.

**Effects.** An effect of `onHit` or `onFail` holds the properties that apply, and nothing else:

| Property | Holds |
| --- | --- |
| `conditions` | The conditions it gives |
| `until` | `start-of-source-turn`, `end-of-source-turn`, `start-of-target-turn`, `end-of-target-turn`, `end-of-this-turn` or `minute`; without it the effect has no ending of its own |
| `save` | The saving throw a hit asks for first (`ability`, `dc`); never in `onFail`, whose save is the action's |
| `repeat` | The save is repeated at the end of each of the victim's turns |
| `then` | The second stage, an effect like this one: the save is repeated once, at the end of the victim's next turn, and a failure brings this |
| `endsOn` | What else ends it: a list of `damage`, `waking` and `healing` (by a spell) |
| `damage` | What it costs the victim at the start of each of its turns: `dice`, the damage `type` (without one the victim loses the Hit Points and takes no damage), and `wound`, the name of a wound of which a creature has one at a time |
| `after` | The charge that the hit has to follow on, `{"chargeFt": 20}` |
| `move` | A push or a pull before the rest: `way` (`away` or `toward`) and `ft` |
| `escapeDc`, `limbs`, `escapeAtDisadvantage`, `sparedFrom` | A hold: the DC of the escape, how many creatures it can hold (one when left out), whether escaping is harder (the mimic), the attack that cannot be aimed at the creature held |
| `speed` | `zero`, `halved` or the feet taken off as a negative number |
| `noReactions`, `noHealing`, `actionOrBonus` | True for the limits of those names |
| `hangsOn` | The one of its `conditions` that the others last with: whoever is rid of it, or immune to it, is rid of them all, and where an aura keeps it off for now, none of them is felt |
| `penalties` | What comes off rolls and off the Armor Class: `ac` (how much), `attacksAndChecks` and `damage` (the dice that come off each such roll), `concentration` and `strength` (`disadvantage`) |
| `away` | True for a creature that is somewhere else until the effect ends; it is Incapacitated as well |
| `nextAttack`, `nextAttackAgainst`, `ownNextAttack` | `disadvantage` on the victim's next attack roll; `advantage` on the next attack roll against it; `advantage` on the monster's own next one |

The compiler takes how far a hold reaches from the attack or the action, and the save that is repeated from the one that
was failed. **What is read** (`EffectGrammar`): each sentence is read whole or handed back whole, and one that depends on
the sentence before it only when that one was read.

| The seed's sentence (N a number, C a condition) | Read as |
| --- | --- |
| "it has the Prone condition" | Prone until it stands up |
| "it has the Grappled condition (escape DC N)", also "from one of two pincers", "from all eight tentacles" | A hold with one limb, or with the number after "one of" |
| "..., and it has the Restrained condition until the grapple ends"; "While Grappled, the target has the Restrained condition", also "and can't be targeted by the tyrannosaurus's Tail"; "Ability checks made to escape this grapple have Disadvantage" | Part of the hold |
| "it has the C (and C) condition until the start (end) of the monster's (its) next turn"; "... for 1 minute" | The conditions, to that ending |
| "... for 1 hour", "... for 10 minutes" and longer | The conditions, for the fight |
| "... and repeats the save at the end of each of its turns, ending the effect on itself on a success", also as a sentence of its own; "After 1 minute, it succeeds automatically" | `repeat`; `minute` |
| "While Poisoned, the target has the Paralyzed condition"; "While Poisoned (Until this poison ends), the target can't regain Hit Points" | Part of the poison: `hangsOn` for the condition |
| "it is subjected to the following effect. Constitution Saving Throw: DC N. Failure: ..." on a hit | The effect with a save before it |
| "its Speed decreases by N feet (is halved, is 0) until the end of ... next turn"; "it can't take Reactions until ..."; "it can take either an action or a Bonus Action on its turn, not both" | The limits |
| "it has Disadvantage on the next attack roll it makes before the end of its next turn"; "the next attack roll made against the target before the start of the worg's next turn has Advantage"; "the pirate has Advantage on the next attack roll it makes before the end of this turn" | What waits for the next attack roll |
| "If the target is a Large or smaller creature, ...", "If the target is a creature, ..." | Nothing: every hero is one |
| "First Failure: ... until the end of its next turn, at which point it repeats the save ... Second Failure: ..."; "... and repeats the save at the end of its next turn if it is still Restrained ... Second Failure: The target has the Petrified condition instead of the Restrained condition" | The two stages, both or neither |
| "This effect ends for the target if it takes damage or a creature within 5 feet of it takes an action to wake it" | `endsOn`, only for one that is Unconscious |
| "... and the boar moved 20+ feet straight toward it immediately before the hit, the target takes an extra N damage and has the Prone condition" | `after`, and `when` for the damage |
| "it is pushed up to N feet straight away from the monster", with Prone or with Disadvantage on the next attack roll; "the monster pulls the target up to N feet straight toward itself" | `move` |
| "While Poisoned, the target takes N Poison damage at the start of each of its turns"; "it receives an infernal wound ... loses N Hit Points at the start of each of its turns", and how the wound closes | `damage`, `endsOn` |
| "it is cursed for N hours. Until the curse ends, the target has the C (and C) condition" | The conditions, for the fight |
| "Until the end of its next turn, the target rolls N whenever it makes an ability check or attack roll and subtracts the number rolled from the D20 Test"; "the target takes a −N penalty to AC until ..."; "the target has Disadvantage on saving throws to maintain Concentration until ..."; "The target has Disadvantage on Strength-based D20 Tests and subtracts N from its damage rolls. It repeats the save at the end of each of its turns ..." | `penalties` |
| "the target has the Incapacitated condition and is transported to a harmless demiplane until the start of the dragon's next turn, at which point it reappears in an unoccupied space of the dragon's choice within 120 feet of the dragon" | `away` |
| "Being underwater doesn't grant Resistance to this Fire damage"; "If the target is a flammable object ..."; "The spear magically returns ..."; "If the medusa sees its reflection in the Cone, the medusa must make this save" | Nothing: no bearing on a fight in this arena |

Not read, so still a label and a gap: "Failure by 5 or More", a second failure whose effect is not read to its last
word, a charge into the monster's own space, a throw, Invisible, curses that do anything but give a condition, the Hit
Point maximum, swallowing, engulfing, attaching, burning, webs, and orders to a Charmed creature. Holy Water and the
Medicine check that close an infernal wound are read and offered to nobody.

An effect can also be written by hand in the overrides file, with a note, under `effects`; the generator stops when the
stat block has no such attack. None is today.

**Spells** (`SpellcastingGrammar`). The seed lists the spells of each row in a table of its own, with how often each is
cast; the DC, the bonus to hit and the levels are in the texts. The generator writes them down for the action
Spellcasting (48 rows), for the Multiattacks that name a spell and for the legendary options that cast one. It stops
when a text names a spell that the row does not list, or a level below the spell's own, and when a spell attack is
listed under a text without a bonus: the two grown brass dragons, whose bonus the overrides file has worked out as the
DC less 8, as it is in every stat block that prints both but the adult bronze dragon's. The text of the row Spellcasting
itself ends before its lists, so nothing there can be compared with the table.

**Save actions.** The seed already has the save ability, the DC, the Recharge or uses a day and the damage dice of
these rows as columns, and the compiler takes them from there. Only what is prose is transcribed. The grammar
(`SaveActionGrammar`) reads 185 of the 187 rows, the seed's typos included (`5-footwide Line`, `20foot Emanation`).
It stops, rather than fall back on a default, on:

- a row without exactly one saving throw and a failure clause, or with clauses it does not know;
- any word about who is targeted that it has not read, or an opening sentence it does not know;
- damage in the text that does not match the seed's damage rows, or that does not say when it is dealt;
- a success clause that mentions damage in any form other than "Half damage";
- wording that looks like the once-a-round limit or the immunity after a success but is not in a form it reads;
- a save ability or DC in the text that differs from the seed's columns;
- two save rows of one name on one monster.

A limit on targets that every hero meets is read and ignored: "that isn't an Undead", "one Large or smaller creature",
"(demons succeed automatically)". A cylinder is transcribed as a sphere of its radius.

Six rows are settled by hand in the overrides file, each with a note giving the reason. The ghost's Possession and
the half-dragon's Dragon's Breath are the two rows the generator stops on; they are transcribed by hand, and neither
deals damage the engine could roll. The kraken's Fling is given its target, the creature thrown, by hand. The sphinx
of valor's First, Second and Third Roar read as playable but are the steps of one Roar (3/Day), so they are marked as
not playable. The file also names one opening sentence that only sets the scene (the chain devil's). The loader is
strict as well: an unknown property, an unknown reason for not playing a row or a size that does not fit the shape is
an error that names the monster and the row.

## Areas

A save action lands in one of five shapes (`domain.grid.Area`). The creature stands on its cell and aims at a cell.

| Shape | Covers | Played actions |
| --- | --- | --- |
| Cone | Cells within its length of the creature, in the direction of the aim, where the cone is as wide as the cell is far away | 54 |
| Line | Cells within its length, in the direction of the aim, inside a band of its width | 24 |
| Emanation | Every cell within its radius of the creature; the aim does not matter | 20 |
| Sphere | Every cell within its radius of a point the creature picks within range; a cylinder is a sphere here | 10 |
| Single | One creature within range | 38 |

- **Distance** is the grid's rule everywhere: every square is 5 ft, diagonals included.
- **A cell is in or out as a whole**, judged at its centre. The creature's own cell is never covered by its cone, line
  or emanation.
- **The cone** covers a cell that lies ahead of the creature and less than half as far to the side of the aim as it
  lies along it. Straight along an axis a 15 ft cone covers 5 cells (1, 1 and 3), a 30 ft cone 18 and a 60 ft cone
  72.
- **The line** covers a cell that lies ahead of the creature and no more than half the line's width to the side of
  the aim. A 60 ft line 5 ft wide covers 12 cells along an axis; one 10 ft wide covers 24, the second row of cells
  lying to one side.
- **Only the direction of the aim counts** for a cone or a line, not how far away the aimed-at cell is. Directions
  are compared in whole numbers, so a shape is the same on every machine.
- **Shapes are larger off the axes.** Direction is exact, but length follows the grid's distance rule, in which a
  diagonal step is 5 ft like any other. A 60 ft cone covers 72 cells along an axis and 100 along a diagonal. This is
  accepted.
- **An area catches whoever stands in it**, on either side ([below](#whom-an-area-catches)).
- **An area hurts those that lie in it at 0 Hit Points**, though it is never aimed at them: a failed death
  save, death when the damage equals the creature's Hit Point maximum, a Strength or Dexterity save failed without
  a roll. They are not among the creatures the event counts, and what they take is not in its damage. A hero's area
  spell did the same to a dropped monster while monsters made death saves, until rules version 7. See
  [hero-play.md](hero-play.md#the-fallen-in-an-area). An action with a single target still leaves the fallen alone.
- **An area catches everybody on a cell it covers.** A cell holds one creature (see
  [One creature to a cell, and how creatures move](#one-creature-to-a-cell-and-how-creatures-move)), so in a fight
  that is one creature a cell. The rule for several on one cell stays as it was, for stat blocks that may share a
  cell (swarms, and forms of air, fire and water), which are gaps today.
- **A single-target action affects one creature**: the first conscious opponent on the aimed cell, in the order of
  the fight's roster, that is not immune to the action.
- **Every creature is one cell.** A cone starts at the single cell a dragon stands on, whatever its size in the stat
  block. A monster has that size (the larger one where the stat block names two, as in "Medium or Small"), and since
  rules version 26 a fight reads it where a rule of a hero asks for a target that is Large or smaller.
- **Walls do not stop an area.** Only movement looks at walls. A breath crosses one as if it were not there. The
  solo `pack` and `mixed` scenarios are on the corridor map, and from level 11 some of them hold a monster with a
  breath ([scenarios.md](scenarios.md#what-the-libraries-measure-today)).

### Whom an area catches

Since rules version 21. The seed's texts say "each creature in that area", and mean it: a Fireball burns the fighter
that stands among the ogres, and a dragon's breath the kobolds before it. It is one rule for heroes and monsters, for
spells, breaths, gazes, bursts at a death and auras.

- **A friend is caught as an opponent is.** It rolls its own save, with what helps it (a paladin's aura, a Bless,
  Indomitable, Evasion), its resistances and its Temporary Hit Points count, its concentration may break, it is
  knocked down, pushed, poisoned or put into a Hypnotic Pattern, and at 0 Hit Points a hero falls and a monster is
  dead. One that is dying fails a death save. The user of the area gets nothing for it: what a feature gives "when you
  reduce an enemy to 0 Hit Points" asks for an enemy.
- **To be charmed by a friend does nothing** beyond what the charm brings with it (a pattern holds a friend as it
  holds an ogre).
- **The caster stands in its own sphere** when the sphere covers it. Its own cone and line begin at it and never do;
  an emanation "moves with" it, and that it leaves its creature out is **our choice**, for the text leaves it to the
  creature, and nobody would choose otherwise.
- **Some texts spare the own side**, and are read so. Seven rows say "each enemy" (`enemy`): the pit fiend's Fear
  Aura, the planetar's Holy Burst, the rakshasa's Baleful Command, the Mind-Rending Roar of the sphinx of lore and the
  three roars of the sphinx of valor. The ghost's Horrific Visage and the lich's Disrupt Life spare an Undead
  (`not-undead`), and the vrock's Stunning Screech a demon (`not-a-demon`): "Demons succeed automatically." Who is a
  demon is read from the trait Demonic Restoration. The dretch, the quasit and the balor are demons without that trait,
  so the screech does not spare them. `WhomAnAreaSparesTest` holds the state of every row with an area against its own
  text.
- **An evoker spares its friends** from level 6 on (Sculpt Spells: "you can choose a number of them equal to 1 plus
  the spell's level. The chosen creatures automatically succeed on their saving throws against the spell, and they
  take no damage if they would normally take half damage on a successful save."). It chooses those with the fewest Hit
  Points left, never itself. The spell's level is its own, whatever slot it took: that a higher slot raises it is a
  general rule that the seed does not hold.
- **An area is used against somebody.** One that would catch friends alone is refused. A burst at a death and an aura
  ask nobody.
- **An Ice Knife's burst catches friends too**, its caster among them when it stands within 5 feet of the target, and
  the aim does not weigh them: whom to attack with it is chosen for what it does to that one alone (`Footing`).
- **What it does to friends is told apart**, in an event of its own (`caughtFriends`, [api/README.md](api/README.md)),
  and counts for no hero as damage dealt.

## How a monster chooses

The shared turn policy (`domain.ai.TacticalPolicy`, with `SaveActionTactics`) weighs a save action against the
monster's attacks in the same place and the same way a caster weighs a spell against its weapon.

- **What a save action is worth.** For each opponent the area would catch: the action's average damage, times the share
  that is expected to come through that opponent's save ([at its chance to fail it](#the-chance-that-a-save-fails), since
  rules version 22; before, half of all saves were taken to fail), but no more than the Hit Points that opponent has left;
  and what a failed save does to it beyond damage. The opponents' amounts are added up.
- **What it does to the own side is taken off** (since rules version 21), on the same measure and at the same weight:
  a friend counts for as much as an opponent. The seed asks for no such thing, and the rest is **our choice**: one
  that the damage would drop costs two rounds of [what a turn of its is worth](#what-a-turn-is-worth) besides, at the
  chance that it drops, for else the friend with four Hit Points left would be the cheapest to burn; and one that is
  dying costs a third of that, for one of three death saves. The aim worth the most by this sum is taken, and an area
  whose sum is not above nothing is not used. A spell that asks for concentration is never used where it would hold
  its own caster. Heroes weigh their area spells the same way (`OwnSide`).
- **Where it is aimed**: at the cell of an opponent, or at any other point if that is worth more (`Placings`): a sphere
  at every cell of the ground in its range, a cone or a line in 40 directions. Of equals the cell of an opponent wins.
  Between two groups a sphere catches both, and a Fireball goes off behind the enemies, so that its edge runs between
  them and the friend. Heroes do the same. Since rules version 23; before, a monster looked at other points only when
  somebody of its own side stood in the way of its best aim at an opponent. To aim at the best point that is known is
  **our choice**: the text lets the caster choose any.
- **A monster walks to the best place** (since rules version 23; before, it went only to spare its own side). It looks
  for a cell that it gets to without leaving anybody's reach and from which the action, aimed at an opponent, is worth
  more for both sides taken together, and uses it from there: a dragon goes round its kobolds before it breathes, or to
  where its breath catches one hero more. It goes only if the action is then worth more than any use from where it stands
  and than its attacks. Of places worth as much it takes the one with the shortest walk. This is **our choice** as well:
  the seed says nothing of who steps where. A hero does not walk for it.
- **What a condition is worth** is the damage it is expected to prevent, as for a hero's control spell: the opponent's
  own expected damage in a turn, times the chance that this opponent fails the save, times the turns the effect lasts (1 when it ends
  with somebody's next turn, else 2), times how much of that damage it takes away: all of it for a condition that keeps
  the opponent from acting, for one that has it grovel (Command), and for one that has it run (Fear) if it has somewhere
  to run to (`TurnApi.hasSomewhereToRun`); 0.4 of its **attacks** for Blinded, Frightened, Poisoned and
  Restrained, and nothing of a spell or a breath that asks for a saving throw, which these conditions do not hinder
  (`TacticalPolicy.worthOfItsAttacks`: the more of its weapons and of its best spell with an attack roll; since rules
  version 18); nothing for Prone (since rules version 22: the creature stands up first thing on its turn, for half its
  Speed, and the Advantage that somebody within 5 ft has against it until then is not counted), Grappled or Deafened, a
  slower Speed or no Reactions. Weakening Breath takes away 0.4 of the
  attacks of an opponent whose best attack uses Strength, and the mean of its die for each attack of any opponent, both
  at the assumed chance of 0.6 that an attack hits; the other penalties to rolls and to the Armor Class count nothing.
  It is worth nothing on an opponent that has all of its conditions already or is immune to them, nor on one that cannot
  act as it is, and an action worth nothing is not used.
- **What the heroes have against it counts** (since rules version 19): nothing is worth anything on whoever is immune
  now or will be when its turn comes, as a Berserker is that has a Rage to begin; and a condition that a monk takes off
  itself at the end of its turn counts for one turn. Since rules version 22 the new roll that a bard's Reaction can give
  is in the chance that the save fails; that a fighter or a monk may roll a save again is not. Weakening Breath takes a monk's strikes for the attacks they are.
- **An action or a Bonus Action, not both** (the dretch's Fetid Cloud). A creature under that limit keeps its action: it
  takes no Bonus Action while its action is there, with one exception, a heal for an ally at 0 Hit Points. One whose
  action had no use asks once more for what it gave up for it: a monster for a save action that costs a Bonus Action, a
  hero for Lay on Hands or a heal, or else for its Rage (since rules version 7). All steps before the action go through
  one place that holds this (`ActionFirst`). A monk's strikes with Martial Arts are its Bonus Action, so it has none
  then. Nor has a paladin its smite, which it would cast on a hit before the attack's action counts as spent, and the
  attack of a Haste is an action as well: it is gone with the Bonus Action (both since rules version 16, in
  `TurnResources`).
- **A spell is weighed like the save action or the attack it is** (since rules version 18): the spells of the list that
  force a saving throw are among the save actions the monster can spend its action on, and one that the Multiattack
  names stands beside the attack it may take the place of. A spell for several creatures (Command from level 2 on) is
  aimed at those it is worth the most against, and at nobody it does nothing to. Damage that comes later counts with the
  first, at the same chance; so do the half on a miss, at the chance of a miss, and what an Ice Knife bursts into, for
  its target alone. **While the monster concentrates, a spell that asks for concentration is worth nothing**: it does
  not end its Fear on two heroes to frighten a third. After a spell that took its action it walks on, as after a breath
  (see "Walking on after the action" below).
- **Where it aims.** It tries the cell of each conscious opponent as the aim and takes the aim worth the most, the
  first of equals, or any other point that is worth more (above). Who an aim would catch is asked of the engine, so a
  creature that has become immune to the action counts for nothing.
- **When it uses it.** Of the save actions that cost an action and are ready, it takes the one worth the most, the
  first of equals in stat-block order. It uses that action when it is worth strictly more than its attacks: all the
  attacks of its strongest routine, each times its [chance to hit](#the-chance-to-hit). Otherwise it attacks. **The attacks count
  for what they do this turn**, at whom they will be made: at its target if the monster gets to it, else at the one it attacks
  instead, else for as much of the routine as carries that far, a rock or a bow. An attack that is not made is worth nothing. So a
  young red dragon breathes at the fighter beside it, whose Armor Class is 17, though its claws would do more at the wizard it cannot
  get to; and an adult white one does not walk 40 ft towards her with its breath unspent.
- **From where.** It first walks to a better place for the action, if there is one (above). If an aim catches somebody
  from where it then stands, it uses the action from there without moving, so that what was valued is what happens. If
  none does, the action is valued against the monster's target alone. The
  monster then closes in until that target is near enough to aim at, takes the best aim from there, and uses the
  action only if it is still worth strictly more than what its attacks do from there. If it is not, it attacks after all.
- **Parts of a routine** (since rules version 9). A monster with a save action in its Multiattack goes through the parts in the
  stat block's order. Each is weighed as things stand when its turn comes: it is the save action when that is ready and
  worth strictly more than the attack it would else be (its damage times its chance to hit), and the attack if not. **An action that
  catches one creature is weighed against the creature the attack would be made at, and used on that one or not at all**, so that a
  monster goes on with the opponent it has begun on; an area gets its best aim from where the monster stands, and so does any
  action when the attack reaches nobody. A part of its own is used, with its best aim, whenever it is worth anything. A save action that is also one of the
  actions a monster could spend its whole turn on has to beat the whole routine for that, itself included. How near the
  monster goes is settled by its attacks and by the parts that are never one, each with its own range: the behir, whose bite reaches 10
  ft and whose Constrict 5, goes up to 5. A save action that only takes the place of an attack brings it no nearer.
- **Charge and Teleport** (since rules version 9) are for a turn on which the monster could attack nobody by walking: its target
  is neither in reach nor to be brought there by a walk it accepts, and nor is anybody else. It then charges, whether or not that
  brings anybody in reach, if it gets farther with it than without, and chooses whom to attack anew. It teleports only to a cell from which it can attack: the nearest free
  one for its target, or else for the best-scored of the others. The nalfeshnee's costs the action, so it attacks on the turn
  after.
- **Rampage** (since rules version 9) comes right after the action, whenever it may be used: at the best-scored opponent that is in
  reach or that a walk of half the Speed brings there. The walk is held to what any other is: the monster takes no opportunity
  attack that it would not take on its own walk.
- **Other bonus actions.** After its action a monster uses the bonus-action save action worth the most that catches
  somebody from where it stands. The nalfeshnee and the cloaker have one, and the three monsters that trample.
- **Legendary options** are weighed by the same functions, at the end of somebody else's turn (`LegendaryTactics`). Two
  things are new there. **What ends with the boss's own next turn takes nothing from a creature that has no turn before
  it**: the one that has just acted, and those that act after the boss. So the gold dragon does not banish the hero
  whose turn is over, and waits for one whose turn is still to come. (On its own turn everybody else comes before its
  next.) And **a boss that hides behind a spell of its own** (Invisibility, which its own attack, damage or spell would
  end) takes an option that ends it only when that is worth more than what the hiding still spares it: 0.4 of the
  attacks, with a weapon or a spell, of each opponent that can act and has a turn before the boss's next, at the assumed
  chance of 0.6 that they hit. That is also what the spell is worth when it weighs casting it, 0 while it concentrates
  on another. On its own turn a hidden boss acts as ever. Every opponent is counted as if its attacks all went at the
  one who hides, which is right for a boss alone; two hags that hide side by side are each spared the same attacks.
- **A legendary spell for one creature goes at whom it takes the greatest share from** (since rules version 24), as a
  legendary attack does ([What the engine plays now](#what-the-engine-plays-now)): all it is worth against that one, the damage
  expected of it, not capped, and what it takes from its turns beside, divided by the Hit Points that the one has left. Whom
  damage would wake is let lie while anybody else is up. **A spell that deals no damage, or that keeps its victim from acting
  whatever damage it deals, goes at whom it takes the most from**, as before, a sleeper let lie too: a share of Hit Points
  says nothing about a Hold, nor about the gold dragons' Banish, which deals 10 and takes whole turns. What an
  option is worth **beside the other options** still ends at the victim's last Hit Points, but not the choice of the
  victim: by what the option is worth a kraken would leave a hero with 20 Hit Points standing and strike at one that can lose
  all of the 24.75 it expects of its Storm Bolt, turn after turn. Of equals it is the first. On its own turn a creature has a target, and
  a save action for one creature in its routine goes at that.
- **Standing up and breaking free.** A creature that lies Prone and can stand up does so before anything else. One that
  is held attacks or casts from where it is held if it can; only when it could do nothing to anybody does it spend its
  action to break free, and then it closes in with its movement. (In the prototype of this work, breaking free first won
  no more often.) This holds for heroes too.
- **Walking on after the action** (after a breath and any other save action since rules version 17, after a spell of the
  stat block since rules version 18). A monster whose action went to one of these, from where it stood or after a walk,
  and that fights hand to hand closes in with the movement it has left on whom it goes for, as it does after any other
  action; whom it goes for is chosen anew, for the one it had in mind may have been felled. A dragon that has breathed
  stood still before, and a silver dragon that throws its Ice Storm from 65 ft would else have nobody in reach of its
  claws on its next turn. One that fights from afar, an archer or a caster, has no business there: it goes no nearer than
  30 ft to whom it attacks, or has a damage spell that carries 30 ft and does at least as much as its attacks. So it is
  after a spell on itself.
- **Waking an ally** (since rules version 12). When an ally within 5 ft sleeps a sleep that somebody can end, a creature
  wakes the one whose turn is expected to do the most to the opponent that the creature itself would go for, if that is
  at least what its own action is worth. A turn is what it is to a healer that weighs its enemies: the attacks, each at
  its chance to hit that opponent, or the best damage spell the sleeper has a slot for (its attacks alone, as if all
  hit, before rules version 14). One that the opponent has charmed could do nothing to it. Otherwise the creature
  fights. Nobody walks to a sleeper, and a sleeper that the next hit will wake anyway is not left for that. Heroes and
  monsters do so alike.
- **Damage that cannot hurt the target counts nothing** (since rules version 7). Whatever deals it, a component of a type
  the target is immune to or absorbs is worth 0: when a creature picks its weapon or routine, weighs a spell or a save
  action, counts whom an area would catch, picks a legendary option or the weapon of an opportunity attack, and works out
  what a walk past somebody costs. It is one rule for heroes and monsters (`AttackProfile.averageDamageTo`,
  `SaveAction.averageDamageTo`, `Combatant.isUnhurtBy`). A damage spell that would hurt nobody is not cast, not even by a
  caster that has nothing else to do. **Greater Magic Resistance** (the rakshasa) is asked for with the immunities
  (`SpellReach`): a spell attack, a save spell that does nothing on a success and a spell that holds are worth nothing
  against it, and a Fireball the half that a success leaves. Everybody is assumed to know all this ([Assumptions](#assumptions)).
  Resistance is not looked at.
- **[Whom a creature attacks](#whom-a-creature-attacks) is not chosen by immunities**, with one exception: the bonus for a target that this turn's attacks
  could finish is not given when they could not hurt it. So a swordsman may go for a wounded ochre jelly, which no sword
  hurts, and not for the ogre beside it.
- **Taking hold first** (since rules version 7). A creature with an attack that holds, and another that rolls with
  Advantage against a creature it holds, makes the one that holds, as long as it does not hold its target itself, the
  target is not immune to being held, and it has a limb free: with its one hand full a bugbear strikes a second hero with its
  hammer (since rules version 9). That somebody else holds it already does not matter: several bugbears round one hero
  each take hold of it. That is the bugbear warrior (Grab, then its Light Hammer) and the mimic (Pseudopod, then Bite). Since
  rules version 9 the bugbear stalker does the same with a save action that costs a Bonus Action: Quick Grapple before its
  attacks, on the same terms.
- **An attack with Advantage against whom it holds** counts for more while the creature holds its target: one of two rolls has to
  hit (since rules version 9). At a chance of 0.6 that is 1.4 times its usual worth. So a stalker that holds somebody goes on with
  its Morningstar and not with its Javelin, and an ankheg bites what it holds and keeps its Acid Spray. No other source of
  Advantage is weighed.
- **An attack that the target is spared** (the Tail of the tyrannosaurus, at what its jaws hold), or that does not reach it, goes
  to the best other opponent it can be made at from there, or is lost. A save action in the place of one that does not reach the
  target is not tied to that other opponent: it is aimed as well as it can be, and may reach the target.

The young red dragon shows the rule. Fire Breath averages 56 and a success halves it, so it is worth 42 for each
hero in the cone. Three Rends average 49.5, and with a bonus of +10 they are worth 32.2 against an Armor Class of 18, which they
hit 0.65 of the time. So the dragon breathes on such a hero alone whenever the breath is ready, as long as that hero has 33 Hit Points
or more left; but one with an Armor Class of 14 or less it claws, for that is worth 42.1. The adult brass dragon's Fire Breath is
worth 33.75 a hero against 45.2 for its attacks at an Armor Class of 18: below an Armor Class of 22 it breathes only when the
cone catches at least two.

94 monsters have a save action to use on their own turn. In the audit (below) their opponents do nothing, so to hinder
them is worth nothing and only damage counts, and they are without their spells. Next to a single target whose Armor
Class is 9 above the bonus of their surest attack, so that it hits 0.6 of the time, 43 open with it as their whole
action, 11 use one as a part of their Multiattack (the behir does both), 39 never use theirs because their attacks are
worth more or nobody lies Prone, and the nalfeshnee and the bugbear stalker use theirs as a bonus action. All 43 have a
limit on the action and attack while it is spent. Among three opponents, two in a row beside the monster and one 10 ft
away to the side, 54 open with it, 12 use one in a routine and 27 never use theirs.

**By their damage alone, single-target save actions are never worth a whole action.** 25 of the 110 that cost an action are
single-target actions, and every one deals less than its monster's attacks. Most of them belong in a Multiattack, and there they
have to beat one attack or none (above). What they do beyond damage can make them worth more than the attacks against an
opponent that hits hard. All 25 count as played when a monster is graded, also those a fight may never show. A
legendary action is weighed against one attack, and there they are chosen more often.

Five kinds of save action are a part of a routine and lose to the attacks they would replace even against one opponent
that hits hard and fails every save: the copper dragons' Slowing Breath, which deals no damage and only slows, and a
limit is worth nothing by the rule above; the horned devil's Infernal Tail, which deals less than an attack and leaves a
wound that is worth nothing by that rule; the wight's Life Drain, which deals less and does something more that is not
read; the pirate's Enthralling Panache, which only charms; and the planetar's Holy Burst, which has to catch several, or one
whose Armor Class is 22 or more.

Limits of the rule, accepted as they are:

- From out of reach an area is valued against one target only, however many it would catch once the monster is
  there.
- Against a save action used alone the attacks count for whom the monster gets to on foot, not for whom a teleport would bring it
  to. Only the marilith has both, and its Constrict is a part of its Multiattack, which it is never used without.
- **To send a creature away** (the gold dragons' Banish) counts as to make it Incapacitated: that nobody can hurt it
  meanwhile either is not weighed.
- **Of an effect in two stages only the first is weighed**, and so a gaze that may turn a hero to stone counts as one
  that holds it for a turn. To charm, to push, to pull, to wound or to poison with damage that goes on is worth nothing
  beyond the condition that comes with it.
- **Whom damage would wake is attacked last**, as one that a Hypnotic Pattern holds is: only when everybody else is down
  or asleep too. So it is between a boss's turns too (since rules version 24), where a ray that is left over is lost
  rather than go at one. The areas of a boss do not count it (below).
- Nobody seeks what the longer effects offer or threaten: a boar does not step back to charge again, a dragon does not
  push somebody away from a friend or out of its own reach on purpose, a hero walks into a Stench and stays in it,
  averts its eyes from no medusa and does not heal an infernal wound for the wound's sake.
- A part of a routine is not saved up for whom the rest of it is about to leave Prone or held, and an effect that ends with
  the monster's own current turn still counts as being there: a mummy's glare that frightens until the end of its next turn is
  used on the same hero every second turn.
- A guardian naga spits twice on most turns at an opponent whose Armor Class is 17 or more, since its Poisonous Spittle is then
  worth more than its Bite and has no limit. It bites whoever is easier to hit, or has less left than the bite is expected to deal.
- Knocking somebody Prone counts nothing (since rules version 22; before, two fifths of two turns of the victim, which stands up
  first thing and loses no more than half its movement, so that a gladiator gave up a Spear for a Shield Bash that is worth less).
  What it gives those within 5 ft until then, Advantage on their attacks, is not weighed either: nobody knocks a hero down for
  its friends.
- A bard's Reaction is counted in the chance that a save fails for each creature of an area, though it helps only one of them a
  round. Indomitable and Disciplined Survivor are not counted.
- A monster does not charge or teleport to get at a better target than one it can walk to, to get away, or out of a hold that
  leaves it somebody to attack; does not put a walk and a teleport together to get farther; and does not save a limited one for
  later. For a save action it closes in on foot only. Others that judge whether an opponent could walk up to them count its
  Speed, not its Charge or Teleport.
- A monster does not hold back a limited action for a better moment. It does not try its second-best save action
  when the best turns out not to be usable.
- A monster with no attacks does not move while its save actions are spent. No monster in the seed is in that
  position today.
- Whoever chooses a target gauges a monster by its attacks, not by its save actions and its spells, nor by what its hits
  do beyond damage ([What a turn is worth](#what-a-turn-is-worth)). No monster prefers an attack for what it does beyond
  damage either, taking hold first apart: a routine is weighed by damage and chance to hit alone, without the damage or
  the Advantage that depends on the moment.
- Nobody looks for the moment a trait or an attack needs: a wolf does not go for the hero an ally stands beside, and
  a shark does not turn to the one that bleeds.
- Nobody weighs a Reaction: a creature that could still strike at somebody walking away parries all the same.
- Nobody weighs whom to attack, or with what, by who lies Prone, is held or is Poisoned: a creature shoots at one that
  lies Prone, with Disadvantage, though another would be easier to hit. Nobody lies down on purpose, keeps away from
  the creature that poisoned it, or drags what it holds.
- The policy aims through walls, because walls do not stop an area (see [Areas](#areas)).
- A hero-like caster with spell slots that also has save actions, and closes in for one it then does not use, can be
  left with nothing to do that turn. No creature has both today: a monster's spells are save actions and attacks
  themselves.
- The bonus-action step is reached only on a turn that got as far as attacking or casting. A turn whose action went
  to a heal or a buff ends before it.
- A legendary action is not saved up: the best option of the moment is taken if it is worth anything, though the next turn
  to end might offer a better one. Whom an option attacks is settled before what it is worth: at whom its share is
  greatest, though with another the option might be worth more beside the other options.
- **A boss's own turn and the time between turns go by two measures.** On its turn it goes at whom it scores highest
  ([Whom a creature attacks](#whom-a-creature-attacks)), between turns at whom it takes the greatest share from. The
  score of its own turn was tried between turns too: with it heroes of level 17 beat the adult gold dragon, the adult red
  dragon and the kraken more often than with the nearest (measured on rules version 22). So the two can still pick
  different heroes, and so can an attack and a spell, when one hero is easier to hit and another fails the save more
  often.
- **A boss's areas do not count that they wake its own sleepers.** A brass dragon that lets its sleepers lie between
  turns can still breathe fire over them on its turn.
- A boss that walks past somebody to a better target takes the opportunity attacks on the way, and does not count them
  when it chooses.

### Whom a creature attacks

Heroes and monsters go by one rule (`TacticalPolicy.scoreTarget`; the casters' spells count in it since rules version 14): at the opponent with the highest score, the first of equals.
The score is the sum of

- twice the share of its Hit Points that it has lost;
- how dangerous it is: a tenth of what [a turn of it](#what-a-turn-is-worth) would deal if every attack hit, and never more than 5;
- 5 when the attacks of the creature's own turn are expected to finish it;
- less 0.1 for each 5 ft between the two.

So whoever is nearly down goes first, and among the unhurt the one that deals the most, if it is not far off. A control spell is
valued against the opponent whose turn is worth most of those it can take hold of.

**The limit of 5** is what it is worth to finish somebody off, the most that any other term gives, and 50 a turn reach it: danger may count for as much
as felling somebody now, and for no more. Until rules version 17 it was 3. At level 11 ten of the twelve
builds deal more than 30, so a wizard with a spell for 49 looked no worse than a cleric with one for 32, and the monsters stayed with whoever stood nearest. Now
they tell them apart, and **go for the wizard**: in the reference party's fights at level 11 it draws 32% of their attacks where it drew 14%, and the tank 43% where it
drew 61%; at level 17 it is 34% for 22%, and 34% for 45%. At levels 3 and 5 nobody deals more than 35, and next to nothing changes. The party libraries' mean win rate with
all else of version 17 in place, 48 runs a scenario:

| Danger ends at | Level 11 | Level 17 |
| --- | --- | --- |
| 30 a turn | 0.75 | 0.46 |
| 40 | 0.68 | 0.40 |
| **50** | 0.67 | 0.39 |
| 60 | 0.67 | 0.38 |
| nowhere | 0.67 | 0.35 |

**So parties win less: 0.08 at level 11 and 0.07 at level 17.** All of it is the monsters' play. Measured for each side by itself (16 runs), the monsters alone with the
limit at 50 take the parties 0.08 and 0.07, and the heroes alone with it play as well as before (0.00 at both levels). At 40 the monsters take less at level 17 (0.06), for they
still count some as equal that are not. At 60 the monsters gain nothing more, and somebody great would outweigh somebody about to fall. With no limit the heroes play
worse at level 17, by 0.03 (measured with the dragons' spells in place).

**A creature without wits would do otherwise.** Everybody chooses so, whatever its Intelligence, and about a third of the monsters
in the party libraries have a score of 5 or less: remorhazes, hydras, ogres, tigers. The seed has the score and no text that says
what it does to a creature's choice of whom to attack, so there is no rule for it here. Two were measured in the party
libraries (a prototype, 24 runs a scenario, the same levels, also before version 12). Without either the same prototype has 0.57 / 0.76 / 0.67 / 0.43 (200 runs):

| Monsters with an Intelligence of 5 or less go | Mean win rate |
| --- | --- |
| by weapons alone, blind to spells | 0.62 / 0.82 / 0.72 / 0.46 |
| by nearness and wounds alone | 0.62 / 0.80 / 0.71 / 0.45 |

### What a turn is worth

What there is to fear of a creature is one measure (`TacticalPolicy.worthOfATurn`), and what is gained by taking its
turn away is the same with one thing more, its save actions (below). It is the more of

- **its attacks**: its strongest routine or its Attack action, at a chance to hit of 0.6, for nobody in particular is
  attacked, with [what comes on top of its hits](#what-comes-on-top-of-a-hit);
- **its best damage spell**: of its cantrips and of the damage spells it has a slot for, each from the highest slot it
  has left. A spell attack counts its average damage times its rays at the same 0.6, a spell with a saving throw three
  quarters of its average, or half when a success avoids it all. One creature is caught, whatever Hit Points it has. A
  druid in the form of a Beast casts nothing, and is worth the Beast's attacks until it leaves the form. A Shield is no
  damage; the slot it would take counts for the damage spells until it has taken it.

A wizard of level 5 with a slot for its Fireball is worth 21 a turn, and 2.1 with its weapon, which was all that counted
before there was this measure; a fighter of that level is worth 13.2, and a barbarian 20.9 while it rages or can begin
to and 12.6 when it cannot. When the slots are spent the wizard counts for its cantrip. The measure decides

- whom a creature attacks (above);
- what a control spell is worth: two turns of whom it holds, at the chance that the save fails; and what a failed save
  against a save action is worth beyond its damage, where it takes the whole turn. A condition that only hinders attacks
  takes its share of the attacks, of a weapon or a spell, with [what comes on top of their
  hits](#what-comes-on-top-of-a-hit), and not of the turn of a caster whose best spell asks for a save;
- what waking a creature costs that damage would free ([hero-play.md](hero-play.md#creatures-that-cannot-act-and-hypnotic-pattern)).

A round of the enemies, when a healer asks whether a heal of its own buys one, is counted the same way but at the healer's own
Armor Class. A Haste, a Bless and a Vicious Mockery work on attacks and still go by the attacks alone, with every one hitting.

**What it does not count:** control, healing and buffs (a bard counts for its Starry Wisp, whatever else it can do); a
second creature that an area would catch; attacks beyond the Attack action (the one of a Haste, a second Quickened spell), but
for [a monk's strikes](#what-comes-on-top-of-a-hit); and damage that goes on after the hit, but for what a spell is sure to do later (the arrow's
acid at the end of the next turn), which is part of it.

**A breath and a monster's spell count for the turn that is taken away, and not for whom to attack.** Where a turn is
denied (a control spell, a failed save against a save action, a sleeper that damage would wake) a monster counts for the
best of its own save actions too, if that is more than its attacks: three quarters of its average damage, or half when a
success avoids it all, and half of what a spell does later. It has to cost the monster's action and to be ready, which
everybody sees: a dragon that has breathed and not got its breath back is worth its claws. A bonus action and a
legendary option are not counted, for they come beside the turn's action, nor is what asks something of its targets. So
a Hypnotic Pattern is worth more over a young dragon that has its breath than over the giant beside it. A dragon that
fights alone is met as before: a hold that damage ends is worth nothing on the last enemy, and Hold Person takes only
Humanoids. Whom to attack goes by attacks and by spells from slots, as before. In the party libraries this alone moved
no mean by more than 0.005 (8 runs a scenario; 16 in the solo libraries, where it moved none). When whom to attack goes
by it as well, five party scenarios of level 3 and four of level 5 are played otherwise, with means that are 0.008 and
0.010 lower: that was tried and left out.

### What comes on top of a hit

Until rules version 16 a creature was judged by its weapons as they are, and a barbarian in a Rage or a paladin with its
slots looked half as dangerous as it was. Now everything counts that [a feature or a mark](hero-play.md#what-a-hit-adds)
or [an attack's own words](#traits-reactions-and-dying) will add to the hits of a turn that begins now (`DamageOnTop`),
**as far as it is really there**:

| What | Counts | For whom |
| --- | --- | --- |
| Rage, and Frenzy | in a Rage, or with a use left and a Bonus Action to begin one | everybody |
| Divine Smite | with the free one or a slot left, and a Bonus Action: the dice of the slot it will take, the lowest | everybody; a Fiend or an Undead one die more |
| Sneak Attack | for a rogue that can take Steady Aim. A younger one needs a friend beside its target, which is not foreseen | everybody |
| Colossus Slayer | | whoever has lost Hit Points |
| Hunter's Mark, Hex | with every hit of a weapon and every ray of a spell | the one that bears it, and nobody else |
| Radiant Strikes | always, as a part of the weapon | everybody |
| "if the target is Bloodied" (the blood hawk), "if the target is Grappled" (the mimic) | in place of the usual damage or beside it, as the text has it | whoever is Bloodied, whom the mimic holds |
| "if the swarm is Bloodied" | the lesser damage | everybody |
| Weakening Breath, on whoever is under it | the mean of its die less for each damage roll (of a blow, of a ray, of a spell that asks for a save), and never less than nothing (since rules version 18) | everybody |
| An attack that is a spell of a stat block | with each of its rays that hits; and what it does on a miss, what it does later and what it bursts into, once each (since rules version 18) | everybody |

Beside the attacks of its action a monk makes its strikes hand to hand, for its Bonus Action, and they count in full as its other blows do (since rules version 17): two or
three while it has more than one Focus Point, for a Flurry of Blows, else one. Without them a monk of level 11 was taken for 12.6 a turn, and it dealt 30.6.

What comes with every hit counts for every attack. What comes once a turn counts at the chance that one of the attacks
hits: 0.6 for a rogue's one, 0.84 for a barbarian's two. What cannot hurt the one that asks counts nothing for it. A
creature that asks for itself knows what is left of its own turn, and pays for a slot; the slots of another are seen and
not priced, as those of a caster are. What depends on the roll (a goblin's "if the attack roll had Advantage") or on a
run before the blow (a boar's) is not foreseen and does not count.

A whole turn is measured, so a Sneak Attack that has been spent on this turn still counts for the attacks that are left
of it. An opportunity attack that a walk would provoke, and what a Haste, a Bless or a Vicious Mockery is worth go by
the attacks as they are, with nothing on top. An attack with a legendary action counts what comes with every hit and
nothing that comes once a turn: there is no Bonus Action beside it. For the monsters that have one that makes no
difference today.

That is not too much: in the party libraries a rogue has its Sneak Attack on 0.8 of the turns on which it attacks, a
barbarian its Frenzy on 0.8 of them at level 3 and on nearly all at level 11, and a paladin with a slot smites on 0.6
and 0.7 of them.

### The chance to hit

Since rules version 14 an attack at somebody in particular is worth its average damage times the chance that it hits (`Footing`), worked out from the attack
bonus and the Armor Class as the dice will have it: a 20 always hits, a 1 never. With Disadvantage for a ranged attack beside an enemy
both of two rolls have to hit; with Advantage against whom the creature holds one of two; with both it is one plain roll.
Until then every attack was taken to hit 0.6 of the time, which is what it does against an Armor Class 9 above its bonus. There
nothing has changed: 0.6, 0.36 and 0.84.

The chance decides between two weapons, two routines, two attacks of a routine; between attacks, spells and save actions; whether a
turn's attacks could finish somebody; whether a walk past somebody is worth its opportunity attack, by that one's bonus and the
walker's own Armor Class; and what a healer has to fear. So a knight swings its Greatsword (+5) and leaves the Heavy Crossbow (+2),
which deals a little more, and monsters breathe at the well armored and claw the others.

**What it leaves out:** Critical Hits, the die a Bless adds, Steady Aim, what conditions do to a roll, and what the
target may still do about the hit with its Reaction, be it more Armor Class (Shield, Parry) or less damage ([Uncanny
Dodge, Deflect Attacks](hero-play.md#a-reaction-to-a-hit)). Once a Shield is up it is Armor Class like any other and
counts, and a creature that has used its Reaction threatens nobody who walks past it. How near a creature goes is settled by
the attacks that deal most when they hit. And nobody goes for the one that is easiest to hit for that alone.

### What a creature knows of a weapon

Nothing shows that a weapon is magic. **The owner's rule: a creature learns it by being hit with the weapon, and each
creature for itself.** Until then it reckons with a hero's magic weapon as a plain one: it takes the weapon's bonus off
what it expects of the weapon, both of the damage (how dangerous the bearer is) and of the attack roll (whether walking
past them is worth their opportunity attack). Every hit teaches it, an opportunity attack and a hit that deals no damage
among them. A miss teaches nothing, nor does a hit on somebody else, and a second weapon is learned apart from the
first. The side that bears the weapon knows it. Armor, a shield, Armor Class, scores, the kind of weapon and the +2 of
Bracers of Archery are known as before.

**No creature spends its action to study a weapon**, as the owner of the project decided: at the table it could try an
Intelligence (Arcana) check for it. It would not be worth it. A prototype counted, over party fights, the turns on which
the check was worth more over three rounds than what the creature did instead, with the answer told beforehand and so
as generous as it can be: none at level 5, at most .02% at level 11, none at level 17.

Not knowing costs the party a little, up to .02 of its win rate, because a bonus that is known draws the monsters to
those who bear the weapons, who are often the sturdier ones (prototype, party scenarios).

### The chance that a save fails

Since rules version 22 a save of somebody in particular is weighed at the chance that this creature fails it as things stand. The
policy asks the engine (`Rolls.chanceToFail`), which puts it together where it puts together the roll: the bonus, Advantage and
Disadvantage, an aura where the creature stands, the die of a Bless at every face it can fall on, a save that fails or succeeds
without a roll, and the new roll that a bard's Reaction can give. Nothing is rolled or spent by asking. Evasion is weighed (half on
a failure and nothing on a success, where a success halves), and so is Legendary Resistance: while a use is left, what a failed save
does beyond damage is worth nothing against that creature, and its damage is weighed as before. **Everybody knows all this of
everybody, from the first round on. That is our choice**, as it is for Armor Class and immunities ([Assumptions](#assumptions)).

| What is weighed, by heroes and monsters alike | The chance of the save |
| --- | --- |
| A spell's damage, Vicious Mockery's hindrance, a control spell and whom it goes at | that of whom it would catch |
| A save action: its damage, what it does beyond damage, as a legendary option too | that of whom it would catch |
| The burst of a spell that hits first (Ice Knife) | that of the one it is thrown at |
| What one's own area is expected to do to a friend | that of the friend |
| What an enemy will do to a creature that somebody weighs healing or waking | that of the creature |
| What a turn of somebody is worth, how dangerous it is, who fights from afar, what hiding spares a boss | 0.5: nobody in particular saves |
| Saves that a hit forces, Stunning Strike, a smite | not weighed, as before |

Until then every save was taken to fail half of the time, which above level 3 is far from it: in the party libraries, before the
change, a monster failed a hero's save against damage about two times in three at level 5 and four in five at levels 11 and 17, and
a hero failed a monster's save with a condition at stake about three times in ten at level 17.

A creature with nothing to attack with still casts a cantrip that costs nothing at a target that never fails the save: it acts
rather than stands.

## Assumptions

These are choices, not facts from the SRD. Each is visible in the overrides file or the code named.

- **The arena.** Fights happen in an open, dry, lit arena out of direct sunlight, where every creature starts in view
  and the fight ends when one side is down. The `nonCombat` lists in the overrides file name the rows this sets aside
  (breathing, climbing and burrowing, senses, sunlight weaknesses, what happens between fights) with a reason for each
  group. Anything not listed there counts as a gap.
- **Three legendary actions a round. Not verified.** The seed column for legendary uses is empty for all 342
  monsters, so the overrides file sets a default of three (`legendaryUses.default`), the usual figure in the 2024 stat
  blocks. It should be checked against the SRD text for each of the 32 monsters with legendary actions and corrected
  in `legendaryUses.bySlug`. The lich's three legendary actions, new in phase 2, rest on the same default.
- **The level of a listed spell. Not in the seed.** The column for the level a monster casts a spell at is empty in
  every row, and the texts of the lists are cut off before the lists. Where a Multiattack or a legendary option names
  the spell, its level is read there; else it is the spell's own. As remembered, the book gives some spells of the lists
  a higher one (a lich's Fireball, the once-a-day spells of ancient dragons): those are cast too weakly here. **The
  owner of the project is asked to check them against the book.**
- **Two bonuses to spell attacks are worked out**: the adult and the ancient brass dragon's, whose texts print a save DC
  and no bonus. They have the DC less 8 (`spells.attackBonusWorkedOut` in the overrides file).
- **A fight is one day.** Every Recharge action and every use a day is ready when a fight starts, and nobody is
  immune to anything. Uses a day never come back during a fight. This state belongs to the fight: the next fight
  starts with everything ready again.
- **Limits on targets that every hero meets are ignored.** Monsters only ever fight heroes here, and every hero is a
  Medium creature that is neither Undead nor a Construct nor a demon. "One Large or smaller creature" and "that isn't
  an Undead" therefore limit nothing. A limit a hero does not meet makes the row a gap.
- **Effects that depend on a Hit Point threshold are not played.** "If the target has 100 Hit Points or fewer ...
  otherwise it takes ..." is damage dealt only sometimes. The engine cannot apply the threshold, so such a row stays
  a gap rather than deal the "otherwise" damage to everyone.
- **What the policy assumes where nobody in particular is meant.** A chance of 0.5 that a save fails and of 0.6 that an attack
  hits: when a creature works out what a turn of another is worth (`TacticalPolicy`). They decide which action a creature picks,
  not what the dice do. Of somebody in particular it knows both: [the chance to hit](#the-chance-to-hit) and [the chance that a
  save fails](#the-chance-that-a-save-fails).
- **Everybody sees how well armored a creature is**, the 2 that Haste adds included, and knows its own attack bonuses. In a fight one
  soon learns whether a 14 hits.
- **Everybody knows who casts, which damage spells it has, and which slots it has left.** Who casts and how hard is seen at a
  table; the slots are not. It makes no difference: in a prototype that took all slots to be there still, the party libraries
  had mean win rates of 0.60 / 0.76 / 0.68 / 0.40 at levels 3 / 5 / 11 / 17, and with those that are left 0.59 / 0.76 / 0.67 / 0.40.
- **Everybody knows what a creature is immune to, what it absorbs and what magic cannot do to it**, from the first round
  on and without finding out: a player knows it of a red dragon. Heroes and monsters choose by it ([How a monster
  chooses](#how-a-monster-chooses)). It helps parties: without it single scenarios are won up to 0.29 less often, those
  with a red dragon or remorhazes. Resistances are not known. Magic Resistance, and who has a use of Legendary Resistance left, are known since rules
  version 22 ([the chance that a save fails](#the-chance-that-a-save-fails)), our choice as well. **So it is with
  the auras of a paladin and with a barbarian that has a Rage to begin** (since rules version 19).
- **Everybody knows the order of initiative** (since rules version 18). What an effect takes away until somebody's next
  turn, and what hiding spares a boss until its own, is counted for those that have a turn before that.
- **Rules around conditions that are not in the seed.** The seed has the text of every condition, not the general rules
  around them. These are the 2024 rules as remembered, quoted in the code beside "not in the seed", and **the owner of
  the project is asked to check them against the book**:

  | Rule | The sentence | Where |
  | --- | --- | --- |
  | Advantage and Disadvantage | "If circumstances cause a roll to have both Advantage and Disadvantage, you are considered to have neither of them, and you roll one d20. This is true even if multiple circumstances impose Disadvantage and only one grants Advantage or vice versa." | `Circumstances` |
  | The same condition twice | "If multiple effects impose the same condition on you, each instance of the condition has its own duration, but the condition's effects don't get worse." | `EffectSpec` |
  | Escaping a grapple | "A Grappled creature can use its action to make a Strength (Athletics) or Dexterity (Acrobatics) check against the grapple's escape DC, ending the condition on itself on a success." | `Effects.escapes` |
  | A monster's death | "A monster dies the instant it drops to 0 Hit Points, although a Dungeon Master can ignore this rule for an individual monster and treat it like a character." No monster is excepted here | `Vitals` |
  | Bloodied | "A creature is Bloodied while it has half its Hit Points or fewer remaining." The seed's stat blocks use the word and do not explain it | `Combatant.isBloodied` |
  | What is magical | An effect made by a spell, a magic item or something a rule calls magical; so a monk's Stunning Strike is not, nor is a monster's own action. In a sentence of our own, not of the book | `SavingThrow` |
  | Two effects of one name | "When two or more game features have the same name, only the effects of one of them, the most potent one, apply while the durations of the effects overlap." So three creatures that slow with one attack slow no more than one does, three poisons of one name hurt once a turn, and three gazes ask for one save at the end of a turn, against the highest DC, which counts for all of them | `StatusEffects.slowed`, `StatusEffects.ongoing`, `Effects.endOfTurnOf` |
  | Resistance and vulnerability to one type | "Resistance is applied second; and Vulnerability is applied third." Today only a creature of stone can have both | `DamageMitigation.applyResponse` |
  | Moved by somebody else | "You also don't provoke an Opportunity Attack when you Teleport or when you are moved without using your movement, action, Bonus Action, or Reaction." | `ForcedMovement` |
  | When a grapple ends | "The condition also ends if the grappler has the Incapacitated condition or if the distance between the Grappled target and the grappler exceeds the grapple's range." | `Effects.breakHolds` |

- **Holds.** A hold does not drag: a creature that holds another may walk, and the hold breaks when it is too far away.
  It ends when the creature held drops to 0 Hit Points. A bite, a claw or a pseudopod whose text gives no number holds
  one creature. An escape is a check without proficiency: the simulator does not model skills.
- **Who is pushed at the same time.** An area pushes the farthest first. The texts do not say what happens when one
  stands in the way of another; nobody takes damage for being pushed against something.
- **A line on the grid.** A push goes from cell to cell along the straight line from the monster through the creature,
  to the nearest cell of each step, and of two as near to the one farther from the monster: the same line whichever way
  it is turned.
- **Stone is for good.** A creature that nothing in the fight turns back is out of it. Greater Restoration would turn it
  back, and nobody here has it: the simulator does not play that spell.
- **The infernal wound is closed by nobody on purpose.** The Medicine check and the Holy Water of its text are offered
  to nobody: the simulator has neither skills nor flasks.
- **An aura asks both sides**, as every area since rules version 21: the texts of Stench say "any creature", and a hezrou poisons the vrock that
  starts its turn beside it. Nobody weighs that when it walks: a monster stands beside a ghast of its own side all the same. A hero is a Humanoid for
  the sea hag, whatever [species](species.md) it was given.
- **A creature that cannot act loses the whole turn**, its movement too, also one that is Stunned and whose Speed the
  text leaves alone: the policy has nothing to walk for.
- **An effect that lasts ten minutes or an hour lasts the fight**, and nothing that a fight did to a hero goes with it
  into the next fight of an adventuring day.
- **The ghoul's exception is ignored.** Its claw does not paralyze "an Undead or elf". A hero can be an elf
  ([species.md](species.md)), and the claw paralyzes them all the same: a monster knows nothing of a species.
- **Regeneration stops at 0 Hit Points.** "The troll dies only if it starts its turn with 0 Hit Points and doesn't
  regenerate." The simulator's heroes do not know to burn a downed troll, so playing that rule would make trolls far harder
  than they are at a table. A troll dies at 0 Hit Points like any other monster, and its Regeneration is played while it
  stands (`RegenerationFeature`).
- **Later damage is not doubled by a critical hit** (Acid Arrow): it is rolled at the end of the target's next turn, not
  with the attack.
- **Who runs from Fear takes no step nearer to what it fears**, though the ground beyond were farther off: "by the
  safest route". So nobody runs past the dragon. It has its Bonus Action after that, but not for a Dash (a monk's, a
  rogue's), which would only bring it back.
- **A creature that comes back from where it was sent stands where it stood**, or on the nearest free cell. The dragon would
  choose the space.
- **Legendary Resistance is spent on conditions and limits only**, on the first ones that come and as long as it lasts (see
  [Traits, reactions and dying](#traits-reactions-and-dying)). Measured in the contract of this work, spending it on damage
  as well won the monsters no more fights.
- **A parry is never held back**, and an opportunity attack is not either: the Reaction goes to whichever comes first.
- **The text "while holding a weapon"** of a Parry is always met: nobody is disarmed here.
- **Initiative.** The seed's initiative-bonus column is also empty; monsters roll with their Dexterity modifier.
- **Averages.** The damage audit compares dice means (2d6+4 is 11.0), not the rounded-down integers the stat blocks
  print.

## One creature to a cell, and how creatures move

The rule, as the project owner gives it: two creatures cannot share the same cell. A creature can move through an
occupied cell but cannot end its turn while sharing its cell with another creature. The engine enforces it.

- **Who occupies a cell.** Every creature that is not dead, so a hero at 0 Hit Points still does. A monster is dead at 0
  Hit Points (since rules version 7), and its cell is free from that moment. A fight is
  refused when two such creatures start on one cell, or one starts on a wall.
- **Passing through.** A creature walks through its allies freely. It walks through an opponent that is
  Incapacitated, which includes every hero at 0 Hit Points, at double cost, and not at all through any other
  opponent. This is the 2024 rule for a hostile creature's space, confirmed by the project owner ("Enemies block
  movement unless incapacitated"). It is decided in one method, `MovementRules.passageFor`. The rules for creature
  size (passing a creature two sizes larger or smaller, or a Tiny one) are not played: every creature is one cell.
- **Being moved.** A push or a pull enters no occupied cell at all, not even one that a walker may pass
  ([Longer effects](#longer-effects), since rules version 12).
- **Stopping.** No move ends on an occupied cell, a teleport included. A mover cut short on one (see below) is put
  back on the last free cell it walked over. There is no falling Prone there.
- **A move is a walk.** It goes one cell at a time along a route, each cell costing 5 ft, or 10 ft on difficult
  ground or through a creature that is passed at double cost. A diagonal step costs the same and may cut the corner
  of a wall, as before.
- **Opportunity attacks.** When a step takes a creature out of the reach of an opponent that can react, the opponent
  strikes with its strongest melee attack while the mover still stands on the cell it is leaving; a hero that carries a blade
  beside the bow in its hands does not ([hero-play.md](hero-play.md#which-weapon), since rules version 8). Each creature has
  one reaction a round, back at the start of its own turn. Several opponents strike in the order of the fight's
  roster. Before this change the attack was resolved after the move, out of reach, and never hit: of 1,852
  opportunity attacks in the scenario library's fights none dealt damage. They hit now, and carry the attacker's
  on-hit features (Rage damage, Sneak Attack, Stunning Strike and the rest), except Divine Smite, which cannot follow
  an attack made as a reaction. Sneak Attack, Colossus Slayer and Stunning Strike are once a turn, on anybody's turn: an
  opportunity attack carries them whether or not the owner's own turn did (since rules version 6; before, they came back on
  the owner's turn only). A strike at a boss that moves for a legendary action falls between two turns and counts as the
  turn before.
- **A walk cut short.** A mover dropped by a strike lies where it was struck; one whose Speed is 0 after it stops
  there; one that is killed stays. A mover that is down or Incapacitated (Stunned, say) can then take no action for
  the rest of its turn. One that is merely held in place (Grappled or Restrained: Speed 0) has stopped walking and
  may still act. Being Incapacitated does not by itself end a walk: the condition takes away actions, bonus actions
  and reactions, and only the conditions that say "Speed 0" stop movement. A walk also ends before a cell that has
  closed on the way: a strike that breaks the mover's concentration frees a creature it was holding, which may then
  no longer be passed. Opponents that have not struck yet keep their reactions. Who strikes on a step is settled
  when the step begins, so a creature freed by a strike on that step does not strike on it.
- **A reach stops at a wall; an ordinary attack does not.** For opportunity attacks a creature's reach covers a cell
  only if a walk of that length joins the two without crossing a wall. Ordinary attacks, spells and areas still go by
  distance alone, wall or no wall: sight and cover are not modelled. The two will change together.

How the shared policy moves a creature, heroes and monsters alike (`MovementTactics`; rules version 2):

- **Where it stands.** On the nearest free cell from which its weapon, spell or area reaches: next to the target
  with a reach of 5 ft, two cells away with 10 ft, where it already is when in range. A creature in range does not
  move and asks nothing of the planner.
- **Routing round reaches.** Among the walks that fit its movement a creature takes the one that leaves the fewest
  reaches, then the shortest. It spends extra movement to stay inside or outside a reach when it has it.
- **Knowing whose reaction is spent.** A creature whose reaction is spent threatens nobody: others walk past it
  freely until its next turn. Everybody is taken to know who has reacted, as everybody at a table sees it.
- **Taking an opportunity attack.** A creature takes one when its walk needs it and the damage it expects from all
  of them is at most a quarter of the Hit Points it has left. What it expects of a threat is that threat's average
  damage with its strongest melee attack times the [chance that it hits](#the-chance-to-hit) the walker's Armor Class, once
  for each creature whose reach the walk leaves, however often it leaves it. So the better the armor, the more walks are
  made. The quarter is `TacticsWeights.provokeTolerance`; exactly a quarter is accepted. A healthy troll walks past a
  fighter; a wounded goblin does not.
- **Refusing one.** It then attacks the best-scored opponent it can get at this turn without a walk it refuses. That
  includes whoever it is already next to, so a creature in melee stays in it rather than be struck leaving. If there
  is nobody, it advances as far as it can without leaving a reach, and stays where it is when no such step brings
  it nearer. A safe partial advance comes before a longer one that provokes, even one it could afford.
- **An opponent it can get at.** A creature attacks, with its weapon or routine, the opponent it would rather attack
  when it can bring it into reach this turn; else the best-scored opponent it can, the first of equals in the order
  of the fight. With all eight cells round a hero taken, the ninth goblin attacks another hero it can get at this
  turn; with none it closes up behind the others and uses whichever of its routines works from there (its Shortbow). A
  hero does the same with its second weapon, a javelin or a bow ([hero-play.md](hero-play.md#which-weapon)).
  A monster with a Charge or a Teleport makes it when there is nobody it can get at this turn
  ([Routines and moves](#routines-and-moves), since rules version 9). Hunter's Mark goes on the creature attacked.
  When that one drops and a hero has attacks left, it goes on to another in reach, or walks to one with the movement
  it has left; a monster playing a routine does not walk for the rest of it
  ([hero-play.md](hero-play.md#the-rest-of-the-attacks), since rules version 6). Spells and save actions keep the
  targets they had: whom a weapon could get at does not change whom a spell is cast at.
- **The Dash.** The plain move is asked first. A creature that no walk it accepts brings into range (the distance,
  a wall, a crowd, difficult ground or a strike it will not take keeps it), and that has nothing that works from
  where its move would end, may take the Dash action: it spends its action for extra movement equal to its Speed and
  walks the whole way as one walk, by the same rules as any other. It does so only when that walk needs more
  movement than it has without, and **only when the walk ends out of reach of every opponent that can act**: farther
  from each, as the crow flies, than that opponent's Speed and the reach of its strongest melee attack together, so
  that none can walk up and strike it with a plain move. An opponent that cannot act, or that has no melee attack,
  does not keep it from Dashing. Otherwise it makes its plain move and keeps its action. After a Dash it attacks
  nobody that turn, not even with a Haste action; a Bonus Action may still follow. A monster that can throw or shoot
  from where its move ends does that instead. A creature with an opponent it can get at attacks that one and does
  not Dash; nor does one whose action went to a heal or whose Speed is 0. A legendary move never Dashes.

- **The Dash for a Bonus Action** (since rules version 17). A monk, a rogue, a spy or a vampire spawn that has no friend standing takes it when it then gets to
  attack somebody it could not get at otherwise: a lone monk 45 ft off strikes on its first turn. With friends standing it goes at their pace, for the reason
  that follows.

**Speeds.** The seed's Unarmored Movement (monk, 10 to 30 ft), Fast Movement (barbarian) and Roving (ranger; 10 ft each, out of Heavy armor) count
since rules version 17. Every hero walked 30 ft before.

**Why a creature does not Dash up to its opponents.** The first rule was the plain one: a creature whose action
would otherwise go unused Dashes towards its target. Measured, that hurt the side that did it. The creature that
wins initiative walks 60 ft ahead of its side, ends beside or near the enemy with no attack made, and is attacked
by all of them before anybody else arrives. The table gives the share of fights the heroes win on the libraries
(the twelve reference builds alone, 48 runs a scenario; the reference party and each build in its slot in each
party template, 32 runs a scenario; 55,296 fights a column, 2,496 a party cell, so one standard error of a party
cell is about 0.010). "Heroes do not" and "monsters do not" are the same rule with the Dash switched off for one
side.

| Level, party | No Dash | Dash whenever the action would go unused | heroes do not | monsters do not | Dash out of reach only (the rule) | heroes do not | monsters do not | Under fire, or out of reach | heroes do not | monsters do not |
|---|---|---|---|---|---|---|---|---|---|---|
| 3, six | 0.567 | 0.587 | 0.609 | 0.524 | 0.567 | 0.567 | 0.567 | 0.609 | 0.609 | 0.567 |
| 3, four | 0.552 | 0.617 | 0.647 | 0.508 | 0.552 | 0.552 | 0.552 | 0.642 | 0.647 | 0.547 |
| 3, three | 0.584 | 0.613 | 0.619 | 0.563 | 0.584 | 0.584 | 0.584 | 0.626 | 0.619 | 0.591 |
| 5, six | 0.937 | 0.931 | 0.934 | 0.930 | 0.937 | 0.937 | 0.937 | 0.937 | 0.934 | 0.940 |
| 5, four | 0.737 | 0.715 | 0.746 | 0.679 | 0.737 | 0.737 | 0.737 | 0.741 | 0.746 | 0.737 |
| 5, three | 0.631 | 0.625 | 0.664 | 0.564 | 0.631 | 0.631 | 0.631 | 0.659 | 0.664 | 0.625 |
| 11, six | 0.783 | 0.813 | 0.801 | 0.774 | 0.783 | 0.783 | 0.783 | 0.819 | 0.801 | 0.798 |
| 11, four | 0.690 | 0.663 | 0.736 | 0.615 | 0.690 | 0.690 | 0.690 | 0.744 | 0.736 | 0.694 |
| 11, three | 0.582 | 0.530 | 0.596 | 0.496 | 0.583 | 0.582 | 0.583 | 0.599 | 0.596 | 0.585 |
| 17, six | 0.505 | 0.552 | 0.528 | 0.533 | 0.505 | 0.505 | 0.505 | 0.570 | 0.528 | 0.544 |
| 17, four | 0.464 | 0.466 | 0.483 | 0.450 | 0.465 | 0.464 | 0.465 | 0.502 | 0.483 | 0.480 |
| 17, three | 0.357 | 0.332 | 0.359 | 0.306 | 0.357 | 0.357 | 0.357 | 0.362 | 0.359 | 0.359 |
| Mean of the twelve | 0.616 | 0.620 | 0.644 | 0.579 | 0.616 | 0.616 | 0.616 | 0.651 | 0.644 | 0.622 |
| A lone hero, mean of the four levels | 0.511 | 0.517 | 0.517 | 0.511 | 0.511 | 0.511 | 0.511 | 0.516 | 0.516 | 0.511 |

- **Dash whenever the action would go unused** (146,158 Dashes): with the heroes' Dash off the party wins more in 10
  of the 12 cells (by up to 7.3 points: a party of four at level 11), and with the monsters' Dash off it wins less
  in all 12 (by up to 10.9). Each side is better off without its own Dash. Because monsters Dashed more than twice
  as often as heroes, the two effects left large parties and level 3 ahead and cost a party of three 5.2 points at
  level 11 and 2.5 at level 17.
- **Dash out of reach only** (7,421 Dashes): switching it off for either side moves no cell by more than 0.002. It
  neither helps nor hurts, and that is the rule the policy has. What it leaves is the Dash across a long field to
  where nobody can yet strike, towards opponents that are slow, held, down or unable to act, and round a wall.
- **Also when under fire from afar** (a ranged attack, a save action or a spell of some opponent covers the
  distance; 138,562 Dashes): the heroes' Dash then helps them (the party wins less in 8 of the 12 cells without
  it, by up to 4.2 points), but the monsters' still hurts the monsters (the party wins less in 11 of the 12 cells
  when the monsters do not Dash, by up to 9.5 points). The monsters Dash as often under it as under the first rule
  (113,392 times against 102,909), nearly always because they are under fire: some hero's spell or bow reaches
  them from the first round. A rule had to stop hurting the side that follows it to be taken, so this one was not.

How often the rest happens, in the libraries' fights (the fillers as heroes, 40 seeds a scenario at each of the
four levels; before the policy weighed its walks, then now): of about 60,800 walks in 2,880 party fights, some
1,900 keep out of a reach they would otherwise have left (about half by a longer way, half by another way of the
same length) and 2,528 leave one with the strike accepted. What a walk would provoke is weighed 9,785 times and
found too much 4,771 times. 5,456 times a creature attacks an opponent it can get at in place of the one it would
rather attack; 165 times it has nobody and stays where it is, and 70 times it takes a shorter advance that
provokes nothing. There are 309 Dashes, in 193 of the fights, and 10,324 turns on which a creature that cannot get
into range shoots, throws or reaches from where its move ends. Opportunity attacks fall from 6,724 (3,351 hit) to
2,763 (1,670 hit). In 10,560 solo fights there are 3,884 Dashes and 114 opportunity attacks where there were 225.
(On the sample of the table above, all but 16 of the 4,659 Dashes of the solo fights are a monster's: a lone hero
without a melee attack cannot walk up and strike, so the rule lets a monster Dash up to it.) Raising or lowering
the quarter of its Hit Points that a creature will risk moves how many strikes are taken and hardly who wins:
measured on the same sample under the first Dash rule, between a tenth and a half no cell moved by more than 0.010.

What the policy does not do:

- It does not retreat, keep its distance, kite, or step back after attacking, nor step away from an enemy before it
  shoots, though a ranged attack beside one has Disadvantage since rules version 6: that is its next item. It does not spread out against a
  breath, take cover, block a doorway on purpose, guard an ally or flank.
- It does not weigh what a better target is worth against the attack that leaving costs: it only asks whether it
  can afford the attack.
- A walk is weighed against the creatures that can react when it is planned, and not for the concentration it may
  cost: a strike that breaks the walker's concentration frees the creatures it held, and they may strike as well.
- The planner counts the reaches a walk leaves, and the policy the creatures that would strike: a walk that leaves
  one reach twice is passed over for one that leaves it once, though either provokes one strike.
- A creature that cannot bring what it chose to bear falls back on whatever else reaches
  ([hero-play.md](hero-play.md#fall-back-on-what-reaches), since rules version 4), and then still walks towards the
  creature it had chosen, out of the reach of an opponent beside it if it can afford that: it does not weigh staying
  where it is.
- Only walking Speed is played. Creatures that swim or fly are understated: one whose walking Speed is 5 or 10 ft
  has nobody it can get at in a turn, and may Dash to and fro as the creature it would rather attack changes.
- A creature judges a Dash by where its opponents stand now. It does not hold back for its own side to catch up,
  and it does not Dash to get away.
- A legendary move takes every opportunity attack on its way, unless its text says otherwise.
- A creature always uses its reaction on the first opportunity attack offered, and a parrier on the first hit it can turn.
- Nobody Disengages, though the engine has the action, and has it for a Bonus Action for whoever may.

Two figures in this document were measured while creatures could still share a cell, and say what the defect did:

- In 1,440 party fights of the scenario library, 23% of the breath uses (362 of 1,581) caught two or more heroes
  standing on one cell. That cannot happen any more.
- Of 12,276 fights, every monster against a party, 16 ended at the round cap without a winner, in all of them with a
  conscious hero on the idle monster's own cell. That cannot happen any more either.

Neither has been measured again yet, and nor have the win rates under
[What changed in the numbers](#what-changed-in-the-numbers): read them as figures from before this rule.

## Golden tests

While phases 1 and 2 were built, the tests that compared this engine with the TypeScript one event for event ran on
"legacy" monsters: a second compiler reproduced the reference engine's monsters (ten hand-written Multiattacks, the
young red dragon's three legendary actions, melee attacks only, every damage row on every hit, no creature type,
immunities, routines, save actions, Regeneration or grading). Every new behaviour had to be switched on by data that
only the service's monsters carried, so that a legacy monster and every hero fought as the reference engine has them
fight. That kept the comparison alive and made it impossible to fix a rule the reference engine has wrong.

Both are gone. The comparisons of fights, evaluations, optimizer runs and compiled monsters are golden tests now:
they compare with files recorded from this engine (see [porting.md](porting.md#what-pins-the-engine)). The second
compiler, its hand-written overrides and the template fields only it filled are deleted, and every test uses the
monsters the service uses. A change to a rule, to a hero or to the turn policy is now made together with a
re-recording of the golden files it moves, explained in the pull request.

The engine has one legendary behaviour: a creature spends a legendary action on one of its legendary options, and
only while it can act. A combatant with legendary actions and no option to spend them on is refused when it is built
(`CombatantSpec`). The reference engine let such a boss make one attack with its strongest weapon, even while it was
Paralyzed or otherwise unable to act; that approximation is deleted. The hand-built bosses of the golden fights (two
hand-written, and those of 88 fights of the generated sweep) are given that attack as a real legendary option by the
test harness.

## How it is checked

- `MonsterDamageAuditTest` puts each monster next to a target that cannot fall and lets the service's own policy
  play it. The stat block's side is worked out in the test from the seed rows and the transcription, without the
  compiler. It checks:
  - **Every turn of twelve rounds**, for each of the 338 monsters that can attack, once against a target that fails
    every save and once against one that makes every save. Each turn must be the save action the rule in
    [How a monster chooses](#how-a-monster-chooses) gives it, at a moment the log's own `recharge` events say it was
    ready, or the attacks the stat block prints when it was not. A spent action must not be used before a `recharge`
    event brings it back, every spent Recharge action must roll at the start of each turn, and a ready action that is
    worth more must not be skipped. Each use must hit the one target for damage the printed dice can give: all of it,
    half of it or none. Against the target that the tyrannosaurus or the giant crocodile holds, their Tail is
    expected to be lost; the bugbear warrior, the bugbear stalker and the mimic are expected to take hold first. A turn with a
    save action in its Multiattack is checked part by part, in order. With the test's seeds, 203 turns go to a save action
    alone. The target's Armor Class is 9 above the bonus of the monster's surest attack, and what each attack is worth is worked out
    from its own bonus in the seed. The turns are the rule's at 2 and at 15 above it as well.
  - **The same twelve rounds among three opponents** that fail every save, each on a cell of its own: two in a row
    beside the monster, 5 ft and 10 ft away, and one 10 ft away at a right angle to them. A save action is now worth
    what it deals to all it catches, and each turn must still be the one the rule gives. Every use, legendary actions
    included, must catch exactly as many as its shape can from where the monster stands, worked out from the
    transcription: one for a single-target action, both in the row for a cone or a line of 10 ft or more and for a
    sphere of 5 ft, all three for an emanation or a sphere of 10 ft or more. No turn may go to a single-target
    action alone, since by the stat blocks' numbers none is worth more than the attacks.
  - **The spells are taken away for it** (`MonsterSpellsTest` and `MonsterSpellCatalogTest` hold them), so that the
    attacks and the other save actions of a dragon are seen on their own.
  - **Each of the 37 monsters with a save action in a routine**, for two turns against an opponent that hits hard: the
    action in its place among the attacks on the turn it is ready, and the attack it replaces when it is not; and the
    three that trample, against an opponent that lies Prone.
  - **The attacks alone**: with its save actions taken away, each of the 338 makes the attacks its stat block prints.
    This is the test that would have caught the hezrou attacking once instead of three times.
  - **Each attack** deals the damage its stat block prints, and does beyond damage what was transcribed of it, in reach
    and at range alike; each of the 27 with damage under a condition or after a charge deals then what the stat block
    prints, and the goblin's Scimitar, played, 3 to 8 at somebody on its feet and up to 12 at somebody who lies Prone.
  - **Each of the 20 monsters with Pack Tactics** rolls the higher of two d20s beside an ally that stands, and one without an
    ally or beside one that is down: the d20 of the log against a replay of its stream.
  - **Each of the 138 uses of a save action that costs something** is what its stat block prints: section, ability, DC,
    each damage component, area, usage limit, what a success does, what a failure does beyond damage, and the stat
    block's order.
  - **Legendary actions**: every legendary creature in reach spends its legendary action on the option worth the
    most, an attack or a save option.
- `MonsterConditionAuditTest` puts each monster next to a creature that cannot fall and has it make every attack it has,
  and use every save action it has, over and over, once against a creature that fails every save and once against one
  that makes them all, which stands up and tries to break free on its own turns. After every hit and every failed save
  the log must show exactly the conditions the text gives, in order, that the creature does not have yet, and after
  everything else none. Every attack that asks for a charge is made after one of its full length and after one a step
  shorter; what a text takes at the start of each turn is taken, with its dice and its type and for as long as it lasts;
  an aura asks on every turn that starts in it, or until it has been saved against once where the text says so; and a
  push or a pull takes its victim exactly as far as the text says.
- `MonsterFidelityCoverageTest`: the row accounting and the tier ratchet described above, that every save action the
  transcription can play is played and none is also listed as missing, and spot checks of known monsters.
- `MonsterMechanicsFileTest`, `MonsterMechanicsGeneratorTest`, `MultiattackGrammarTest`, `SaveActionGrammarTest`,
  `EffectGrammarTest`: the file, the generator and the grammars. The last holds every sentence of the table above with a
  stat block that has it, and that one word more leaves a sentence unread, whole.
- `CircumstancesTest`, `RollCircumstancesTest`, `EffectsTest`, `ProneAndFearTest`, `HoldsAndLimitsTest`, `RidersTest`,
  `ConditionPolicyTest`: the rules of [Conditions](#conditions-what-a-hit-and-a-failed-save-do) in the engine and what
  the policy makes of them; and the 1,200 walks of `MovementFuzzTest`, some of whose blows knock down or paralyze.
- `MonsterSpellCatalogTest` looks up every number of the catalogue in the seed: dice, damage types, saves, ranges,
  areas, durations, concentration, and what each level above the spell's own adds. `MonsterSpellsTest` has what each
  dragon and each other caster casts, where and how often, written down from the stat blocks. `MonsterSpellListTest`
  holds the rules between them, and `SpellcastingGrammarTest` what is read.
- `SpellWorthPolicyTest` holds what a spell is worth to whoever casts it, `LegendaryPolicyTest` which option a boss takes,
  whom it goes at and when it keeps its legendary action, and `SelfSpellTest` what ends a spell on oneself. `DragonChoicesTest` plays the
  dragons of the seeds: when rays come before a Rend, how many heroes a Fireball is for, and whom the gold one banishes.
- `PenaltiesTest`, `AwayTest`, `TargetStateTest`: what comes off rolls, who is sent away, and whom a breath spares.
- `CourageTest`: what heroes have against [fear, charm and poison](#who-charms-frightens-and-poisons) in the engine: who
  is no target, what still comes, what an aura holds off and gives back at its edge, and which save is rolled again.
  `ConditionPolicyTest` has what that is worth to whoever chooses.
- `TwoStagesTest`, `StoneAndCharmTest`, `AfterChargeTest`, `ForcedMovementTest`, `StartOfTurnTest`, `AurasTest`:
  the rules of [Longer effects](#longer-effects) in the engine; `ConditionPolicyTest` has whom a creature wakes.
- `DyingTest`, `DamageTraitsTest`, `TraitRollsTest`, `ParryTest`, `HarmlessDamagePolicyTest`: the rules of
  [Traits, reactions and dying](#traits-reactions-and-dying) in the engine and in the policy. `TraitGrammarTest` and
  `TraitsReaderTest` hold what is read of a trait, and that one word more stops the generator.
- `FootingTest`, `ChanceToHitPolicyTest`, `WorthOfATurnTest`: [the chance to hit](#the-chance-to-hit), each choice that turns with the
  Armor Class at a low and at a high one, and what [a turn is worth](#what-a-turn-is-worth) to whoever chooses by it.
- `RoutineSaveActionTest`, `RoutineSaveActionPolicyTest`, `SpecialMovesTest`, `SpecialMovePolicyTest`: the rules of
  [Routines and moves](#routines-and-moves) in the engine and in the policy.
- `MonsterMechanicsCompilerTest`, `MonsterSaveActionsTest`, `AttackRoutinePolicyTest`, `SaveActionPolicyTest`,
  `LegendaryActionsTest`, `LegendarySaveActionTest`, `SaveActionTest`, `AreaTest`, `CreatureTypeAndImmunityTest`,
  `StatusEffectsImmunityTest`, `RegenerationTest`: the behaviour in the compiler, the policy and the engine.
- The golden tests ([porting.md](porting.md#what-pins-the-engine)) hold every compiled template to a recorded hash of
  every field except the parameters of its traits (of Regeneration only the id is hashed; its amount and what stops
  it are held by `RegenerationTest` and the fights), and 220 fights between content-built heroes and compiled
  monsters to a recorded hash each.
- `OpenApiConformanceTest` drives fights through the service that between them log all 23 event kinds, `ability` with
  each of its five costs, `recharge`, `dash` and `condition` among them, and checks every event against the contract.

The seed-wide audit plays opponents that stand still, next to the monster or 10 ft from it. It does not see anything
that needs a target at a distance, a target with few Hit Points left or opponents that move: closing in, the cap at
the Hit Points left, an aim chosen among several that are worth different amounts. Those are covered by
`SaveActionPolicyTest` and `AreaTest` on hand-built creatures. It does not check which option a boss spends its
legendary actions on after the first round: later rounds only require each legendary use to be of something ready,
to catch the right number and to deal damage within the dice. No monster uses a once-a-day action in the audit
either: the only one, the vrock's Stunning Screech, is not worth more than the vrock's attacks even on three
opponents. Charges, rampages and teleports are not needed next to a target: `MonsterMovesTest` has each of the eight monsters make
its move in a fight.

## What changed in the numbers

**What conditions changed** (rules version 5), **what the Attack action changed** (rules version 6), **what traits,
reactions and dying changed** (rules version 7), **what routines and moves changed** (rules version 9), **what [the
chance to hit and the casters' spells](scenarios.md#what-the-chance-to-hit-and-the-casters-spells-changed) changed**
(rules version 14), **what [the heroes' reactions and saves](scenarios.md#what-the-heroes-reactions-and-saves-changed)
changed** (rules version 15), **what [the tanks' damage](scenarios.md#what-the-tanks-damage-changed) changed** (rules
version 16), **what [going for the wizard](scenarios.md#what-going-for-the-wizard-changed) changed** (rules version 17),
**what [the dragons' spells](scenarios.md#what-the-dragons-spells-changed) changed** (rules version 18), **what
[meets fear, charm and poison](scenarios.md#what-meets-fear-charm-and-poison-changed) changed** (rules version 19), **what
[the small class rules](scenarios.md#what-the-small-class-rules-changed) changed** (rules version 20), **what
[friends in areas](scenarios.md#what-friends-in-areas-changed) changed** (rules version 21) and **what
[the true chance of a save](scenarios.md#what-the-true-chance-of-a-save-changed) changed** (rules version 22) and **what
[aiming every area at its best](scenarios.md#what-aiming-every-area-at-its-best-changed) changed** (rules version 23) are
in [scenarios.md](scenarios.md#what-conditions-changed), measured on the libraries of today. The tables of this section
are older.

**Stored reports from before phase 2 are not comparable with new ones**, as reports from before phase 1 were not
comparable with those after it.

**The heroes have changed since these tables were measured.** The "tank" and "sustained-dps" builds below are the
reference party's fillers as they were: standard-array scores at every level, chain mail, a fighter without Extra
Attack. They now have the scores, armor and class numbers of their level
([hero-builds.md](hero-builds.md#what-changed-in-the-numbers) has the figures before and after), which makes reports
from before that change not comparable with new ones either, and makes the party library at levels 5, 11 and 17 far
easier than the tables here show. The tables stand as the record of what phases 1 and 2 did to the monsters.

### Phase 1

Summed over all 341 monsters, the damage of one round in which every attack hits, at dice means. Phase 2 does not
change an attack, and save actions are not in this table.

| | On its turn | Legendary actions | Total |
| --- | --- | --- | --- |
| Reference engine | 4,860 | 105 | 4,965 |
| After phase 1 | 8,792 | 1,808 | 10,600 |

Win rates of the frozen reference builds against the scenario library of that time, reference monsters against the
service's after phase 1 (200 runs a solo scenario; 100 runs a scenario for the four-member reference party). Rows that
moved by less than 0.10 are left out. The scenario ids in the tables of this section are those of the hand-written
libraries, which are retired; [scenarios.md](scenarios.md) lists their monsters and has today's libraries.

| Level | Hero | Scenario | Reference | After phase 1 |
| --- | --- | --- | --- | --- |
| 3 | tank | `l3-pair-goblins` | 0.50 | 0.68 |
| 3 | sustained-dps | `l3-mixed-hobgoblin` | 0.03 | 0.13 |
| 5 | tank | `l3-pair-goblins` | 0.82 | 0.94 |
| 5 | tank | `l3-mixed-hobgoblin` | 0.20 | 0.47 |
| 5 | sustained-dps | `l3-mixed-hobgoblin` | 0.52 | 0.79 |
| 11 | sustained-dps | `l11-single-troll` | 0.44 | 0.01 |
| 11 | tank | four-member party, both scenarios | 0.61 | 0.83 |
| 11 | sustained-dps | four-member party, both scenarios | 0.82 | 0.92 |
| 17 | sustained-dps | `l17-single-hezrou` | 0.94 | 0.02 |

The level-3 fights with goblins are easier (the conditional damage), the lone troll and hezrou are much harder
(Regeneration, three attacks), and the level-11 party boss is easier (the young red dragon lost three legendary
actions a round). Most level-11 and level-17 solo scenarios were already close to unwinnable for these builds and
still are.

### Phase 2

The same measurement, the monsters after phase 1 against the monsters now: the frozen tank and sustained-dps builds
at levels 3, 5, 11 and 17, 200 runs a solo scenario, 100 runs a party scenario with the four-member reference party
and the build in its role's slot. The seeds are the same on both sides. Of the 13 monsters in the library three have
a save action: the young red dragon (Fire Breath, 30 ft cone, DC 17, 16d6, Recharge 5-6), the adult red dragon (Fire
Breath, 60 ft cone, DC 21, 17d6, Recharge 5-6) and the winter wolf (Cold Breath, 15 ft cone, DC 12, 4d8, Recharge
5-6). A success halves all three. With its breath played the young red dragon went from `minimal` to `full` and the
winter wolf from `minimal` to `partial`; the adult red dragon stayed `minimal` because of its Spellcasting.

**Read the dragon-boss rows as figures from before creatures were kept to one cell each**: when they were measured
several heroes could stand on one cell, one breath then caught all of them, and that made these fights harder on the
party than they should be (see
[One creature to a cell, and how creatures move](#one-creature-to-a-cell-and-how-creatures-move)). The figures have
not been measured again since the rule was enforced.

The party scenarios at levels 11 and 17, and the one solo row that moved:

| Level | Hero | Scenario | Enemies | After phase 1 | Now |
| --- | --- | --- | --- | --- | --- |
| 11 | tank | `boss-young-dragon` | young red dragon, 2 winter wolves | 0.90 | 0.50 |
| 11 | tank | `troll-pack` | 4 trolls | 0.77 | 0.77 |
| 11 | tank | both | | 0.835 | 0.635 |
| 11 | sustained-dps | `boss-young-dragon` | young red dragon, 2 winter wolves | 0.99 | 0.92 |
| 11 | sustained-dps | `troll-pack` | 4 trolls | 0.85 | 0.85 |
| 11 | sustained-dps | both | | 0.920 | 0.885 |
| 17 | tank | `boss-adult-dragon` | adult red dragon, 2 trolls | 0.31 | 0.03 |
| 17 | tank | `giant-pack` | fire giant, 4 trolls | 0.95 | 0.95 |
| 17 | tank | both | | 0.630 | 0.490 |
| 17 | sustained-dps | `boss-adult-dragon` | adult red dragon, 2 trolls | 0.47 | 0.20 |
| 17 | sustained-dps | `giant-pack` | fire giant, 4 trolls | 0.94 | 0.94 |
| 17 | sustained-dps | both | | 0.705 | 0.570 |
| 11 | sustained-dps | `l11-swarm-wolves` (solo) | 3 winter wolves | 0.010 | 0.005 |

Every other row is the same on both sides in every figure measured (win rate, Hit Points retained, rounds, allies
alive): all solo scenarios at levels 3, 5 and 17, the other seven at level 11, the party scenarios at levels 3 and 5,
and the troll and giant packs above. That is 51 of the 60 rows.

Only fights with a monster that has a save action moved, as they should: phase 2 changed nothing else about a fight. The
two dragon bosses are harder: the party's win rate against the young red dragon and its wolves fell by 0.40 with the
tank in the hero slot and by 0.07 with the sustained-dps hero, and against the adult red dragon by 0.28 and 0.27. With
100 runs a scenario a win rate near 0.5 is known to about 0.10 either way. Why the two hero slots differ so much at
level 11 was not investigated, nor why the sustained-dps hero keeps more of its own Hit Points in the young dragon fight
than before (0.61 of them against 0.25) while its party wins less often. The figures are too hard on some heroes, who
have none of their own defences against save damage, and the scenario library was tuned before monsters had breath
weapons (see [What is left](#what-is-left)). The adult dragon is still understated in other ways: its Spellcasting and
two of its legendary options are gaps (Legendary Resistance was one until rules version 7, and the spells until rules
version 18).

## What is left

| Phase | Adds |
| --- | --- |
| 3. Conditions and defences | Done: conditions with a source and an ending, and what hits and failed saves do as far as their text is read ([Conditions](#conditions-what-a-hit-and-a-failed-save-do)); monsters that die at 0 Hit Points, and the traits and reactions many stat blocks share ([Traits, reactions and dying](#traits-reactions-and-dying)); save actions inside a Multiattack, charges, rampages and teleports ([Routines and moves](#routines-and-moves)); effects in two stages, charges before a hit, pushes and pulls, damage that goes on, and the auras a turn starts in ([Longer effects](#longer-effects)). Next: what burns around a monster at the end of its turns (Heat Aura, Fire Aura), once it is decided how hard that may make a fight; swallowing and engulfing, curses and the Hit Point maximum |
| 4. Spellcasting | Done: the fourteen spells of the adult and ancient dragons, for every monster that lists them, and the lists that hold nothing for a fight ([Spells](#spells)). Next: the 17 actions Spellcasting of which nothing is cast (those of the archmage, the druid, the dryad and the couatl among them), the 14 spells that four casters lack, the pit fiend's Hellfire Spellcasting, and spells as bonus actions and reactions |

Left over from phase 2. None of it waits on the tests any more: a change to a rule comes with a re-recording of the
golden files it moves (see [Golden tests](#golden-tests)).

- **Movement and reactions.** Done: a move is a walk cell by cell, two creatures never share a cell, every creature
  has one reaction a round, an opportunity attack is made where the mover leaves a reach, the policy weighs the
  opportunity attacks of a walk and attacks an opponent it can get at, and a creature that cannot use its action
  takes the Dash action where the walk ends out of reach of every opponent (see
  [One creature to a cell, and how creatures move](#one-creature-to-a-cell-and-how-creatures-move)). Still to come:
  the figures of this document measured again.

  Not built, with a place kept for each in the walk: a reaction when a creature enters a reach (Polearm Master) and
  a feat that stops a mover it hits (Sentinel), which need builds to have feats (today every feat a class grants is
  spent on Ability Score Improvement: see [hero-builds.md](hero-builds.md)); reactions to a move that ends (the
  nalfeshnee's Pursuit); a creature that Disengages; more than one reaction
  a round (the hydra's Reactive Heads); creatures that can fly, and the stat blocks whose movement provokes nothing
  (Flyby and the like).
- **Known of spells, and not built.** The adult and the ancient blue dragon cast the Invisibility of Cloaked Flight and
  do not make the flight that goes with it, which is their one gap. No monster casts Invisibility on anybody else, or
  with a number of uses a day. Heroes cannot dispel a dragon's spell or counter it, and nobody spreads out against a
  cone.
- **Known of routines and moves, and not built.** The centaur trooper's Trampling Charge, the roc's Swoop, the frost
  giant's War Cry, the Hide that a Bonus Action buys (the goblins, the big cats, the spy, the assassin), Prowl, Vanish and Shape-Shift are gaps, and so are the twelve legendary options that
  are neither an attack nor a save action nor a spell of those that are played. The balor takes nobody along when it
  teleports.
- **Defences of monsters that heroes have.** Heroes use what their classes give them against hits and saves ([on the
  turns of others](hero-play.md#on-the-turns-of-others)). The same in a stat block is not built yet, though the engine
  now has what it takes: the assassin's Evasion, the stone giant's Deflect Missile, and the Shield that the mage and the
  archmage cast three times a day and the lich without a limit.
- **Known of areas, and not built.** A monster judges a place that it might walk to by aims at opponents alone; the other
  points are looked at from where it stands. No hero takes a step for a better aim. That a monster goes to where its area
  does the most is built since rules version 23; with all that that version changed, a party of six of level 17 wins against
  an iron golem and seven tyrannosaurs 0.42 of the time where it won 0.62
  ([what changed](scenarios.md#what-aiming-every-area-at-its-best-changed)).
- **No monster's choice reckons with the heroes' defences**: it values a breath at a rogue that evades it as at anybody.
- **Built, and taken out again: an action that shakes an ally out of a Hypnotic Pattern.** The spell ends for a creature
  also "if someone else uses an action to shake the creature out of its stupor", and nobody does that yet, no hero and no
  monster. With it a creature gives its action for an ally whose turn is worth at least as much, and walks up to that
  ally. That makes the fights harder in which a party stands only because its casters hold many monsters at once. In the
  party library of level 17 as it was in library version 2, at the runs of its test, parties won 0.360 of the time with it and
  0.363 without, the best and the worst build were 0.215 apart with it and 0.250 without, and 7 of the 18 fights were always lost
  or always won with it, against 4 without; the test allowed 6. The two that it took from everybody were 18 frost giants, which are in
  that library no more, and 18 medusas. It has not been measured on the present library.
  How hard those are to be is a decision about difficulty that is still open, as it is for what burns around a monster.
- **Known of conditions, and not built.**
  - No policy sees more in an attack than its damage: the earth elementals knock each other's targets down.
  - Exhaustion as a whole: a level of it takes 5 ft off the Speed and the sixth kills, but the 2 a level that it takes
    off every D20 Test are taken nowhere. No attack, save or spell of the library gives a level, so no fight is wrong
    for it.
  - Orders to a creature that is Charmed: the aboleth's Dominate Mind and the harpy's Luring Song are gaps.
  - "Failure by 5 or More" (the pseudodragon's and the homunculus's sleep), and the minotaur of Baphomet's Gore, an
    attack with a Recharge.
  - A hold is worth nothing to a policy but for the Advantage that an attack of its own then has: the bugbear stalker takes hold
    with Quick Grapple for its Morningstar, and no monster holds somebody only to keep it there.
  - A hero that is held and lies Prone, and kills what holds it, has its movement back and does not stand up: standing up is
    the first thing in a turn and is not tried again. With nobody in reach it does nothing more on that turn.
- **Known of immunities, and not built.**
  - The choice of a *target* does not look at them ([How a monster chooses](#how-a-monster-chooses)). In six fights of mixed
    monsters that would have been worth at most 0.025, and in the libraries nothing.
  - Between two weapons only what comes with every hit is weighed. So a paladin below level 11 takes its Longsword for
    no better than any other weapon against a black pudding or an ochre jelly, which are immune to Slashing damage,
    though the Radiant damage of its Divine Smite would get through. No library has either.
- **Known of traits and reactions, and not built.** Of the 56 `trait` gaps Flyby (7), what a swarm is (7), four Fire
  Auras (see [Longer effects](#longer-effects)), four kinds of Incorporeal Movement and three Misty Escapes of the
  vampires, at 0 Hit Points, are the ones that more than two monsters have; the others belong to one or two each. The 12
  `reaction` gaps are twelve texts of their own, three of them spells (Protective Magic). The balor "gains a new body
  ... in the Abyss" when it dies, which is no part of a fight.
- **The limits of the choosing rule** listed under [How a monster chooses](#how-a-monster-chooses).

Work these phases bring with them:

- **The scenario libraries follow fidelity now.** They are built by rule from a roster that holds only monsters of
  fidelity `full` or `partial` that walk 30 ft or more ([scenarios.md](scenarios.md#the-roster)). The adult red dragon
  was `minimal` when that roster was drawn up and is in no library; since its spells are played it is `full`, and could
  be. A monster that enters or leaves the roster for its fidelity raises the library version (one that stays on it and
  is only graded higher does not); any change to how a monster is played raises the rules version, which every result
  now carries. A content hash on results is still open.
- **New event kinds** for the combat log. `ability` and `recharge` came with phase 2 and `condition` with rules
  version 5; a saving throw is still to come, with the OpenAPI contract. Until there is a saving-throw event the log
  does not say who saved against a save action, only how many had to and the damage to all of them.
- **Check the legendary uses** against the SRD and fill in the initiative bonuses.

Out of scope for all four phases: flight, creature size, lair actions and summoned creatures. After
phase 4 roughly a third of the monsters will still have a feature of their own that nothing above covers (swallowing,
curses), which is why the API reports a tier and a list of gaps rather than a pass or fail.
