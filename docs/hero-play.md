# Hero play: how a creature uses its turn

[hero-builds.md](hero-builds.md) says what a hero is built from. This page says what it then does with a turn: the
steps of the shared turn policy (`TacticalPolicy`, `domain.ai`), the rules of the engine those steps rest on, where
each rule comes from, and what the policy deliberately does not do. Monsters are played by the same policy; what is
theirs alone is in [monster-fidelity.md](monster-fidelity.md), and how every creature walks is there too
("How the policy moves").

The page holds the four packages of the work on hero play: **help that arrives** (healing, Lay on Hands, and a
creature as the target of its own help), **one spell at a time** (the one spell slot of a turn, Quickened Spell,
concentration, Hypnotic Pattern by its text, Divine Smite as a spell, and what a creature does when what it chose cannot
be done), **the Attack action** (Steady Aim, where the attacks go when their target drops, Hunter's Mark and Hex,
shooting beside an enemy, Vicious Mockery, and how Haste ends) and **a second weapon** ([which weapon](#which-weapon) an attack is
made with, and when a hero throws; [which one a class carries](hero-builds.md#the-second-weapon) is a matter of the build). After
them come the druid's [Wild Shape](#wild-shape) and what a hero does [on the turns of others](#on-the-turns-of-others): its Reactions, its
saves and how a barbarian stands up again.

## The steps of a turn

One policy plays every creature, so that two builds are compared by what they are and not by who played them better.
On its turn a creature goes through these steps in order; most do nothing for most creatures.

| Step | What it decides | Costs |
|---|---|---|
| Rage | a barbarian that can begin one does (since rules version 7); a Berserker of level 6 also before it would run from a Fear (since rules version 19) | Bonus Action, a use |
| Stand up | a creature that lies Prone gets up when it can (since rules version 5) | half its Speed |
| Lay on Hands | whether the paladin heals somebody it can touch, itself included | Bonus Action, the pool |
| Heal | whether a heal spell is cast, on whom, and whether the caster walks to deliver it | Bonus Action or action, a slot |
| Targets | whom the creature would rather damage | nothing |
| Wake an ally | whether an ally within 5 ft that sleeps a dragon's sleep is woken in place of what the action would otherwise do (since rules version 12; see [Longer effects](monster-fidelity.md#longer-effects)) | action |
| Buff | whether a buff is cast in place of what the action would otherwise do | action, a slot |
| Steady Aim | whether a rogue stays where it is and aims (since rules version 6) | Bonus Action, its movement |
| Mark | whether Hunter's Mark or Hex is cast, or moved to another creature | Bonus Action; to cast it a free use or a slot |
| Wild Shape | whether a druid that has no slot left takes the form of a Beast for its attacks, or leaves it (since rules version 10) | Bonus Action; to take a form a use |
| Action | a spell, a weapon or routine, a monster's save action, or in place of one attack or of a cantrip a dragonborn's [Breath Weapon](#breath-weapon); it closes in for it (a monster also with a charge or a teleport, a hero with a [teleport of its species](#jumping-to-an-enemy), or takes hold with a Bonus Action first, since rules version 9), falls back on what reaches, or Dashes | action; for a sorcerer's levelled spell the Bonus Action and Sorcery Points, and the action for its cantrip |
| Break free | a creature that is held and has used its action for nothing tries to escape, and then closes in | action |
| Rampage | a monster that has hurt a Bloodied creature walks on and attacks once more (since rules version 9) | Bonus Action, a use |
| Quickened cantrip | a sorcerer's second spell of a turn whose action was a cantrip or a weapon | Bonus Action, Sorcery Points |
| Bonus save action | a monster's save action that costs a Bonus Action | Bonus Action |
| Last Bonus Action | an orc whose Bonus Action is still free takes its [Adrenaline Rush](#adrenaline-rush) | Bonus Action, a use |

A turn whose action went to a heal, a buff or a sleeper ends there.

Before the first turn, as soon as initiative is rolled, a chthonic tiefling of level 3 or higher who has not yet done so
since its last Long Rest casts [False Life](species.md#the-spells-of-a-lineage-or-a-legacy). It takes no turn and no
spell slot, and the log says it there, ahead of the first round.

## Help that arrives

### Who is healed

The creatures in need, the neediest first: the allies at 0 Hit Points, in the order of the fight's roster; then,
among the conscious allies **and the healer itself** that are below two fifths of their Hit Points, the lowest
fraction first, an ally before the healer when two are equally hurt. Nobody at two fifths or more is healed.

**The heal goes to the neediest of them that can be healed this turn.** One that cannot (an ally out of range of
every heal, with no walk to it that the healer will make this turn) does not stand in the way of the next, the
healer itself included; nor does a healer that will not spend its action on itself (below).

A healer can be its own patient because the seed says so:

| | The seed |
|---|---|
| Cure Wounds | "A creature you touch regains a number of Hit Points" |
| Healing Word | "A creature of your choice that you can see within range regains Hit Points" |
| Lay On Hands | "As a Bonus Action, you can touch a creature (which could be yourself)" |
| Bless | "You bless up to three creatures within range." |
| Haste | "Choose a willing creature that you can see within range." |

`SqliteContentSourceTest` holds each of these sentences against the seed.

### The heal step: the heal that can be delivered

The slot is the lowest the caster has. "Bonus heal" is its first heal spell cast as a Bonus Action (Healing Word),
"action heal" its first cast as an action (Cure Wounds, a touch). For each creature in need, in order, until one
is healed:

- **The patient is the caster.** With a bonus heal and its Bonus Action it casts that and keeps its action.
  Otherwise it spends its action on a heal only when **the heal buys a round**: the heal's average (its dice at
  that slot and the caster's modifier) is at least what the enemies are expected to deal in a round if they all go
  for the caster. That is the sum, over the conscious enemies that can act, of the more of two: a full Attack action,
  every attack at its [chance to hit](monster-fidelity.md#the-chance-to-hit) the caster's Armor Class, and the enemy's
  best damage spell at the caster. Otherwise it does not heal itself.
- **The patient is an ally.** The first of these that applies:
  1. An ally at 0 Hit Points that a bonus heal reaches gets it, and the caster keeps its action.
  2. An ally the action heal reaches from where the caster stands gets that.
  3. **A heal that reaches is used before one that must be walked for**: a bonus heal that reaches is cast, and
     the caster stays where it is and keeps its action.
  4. The caster walks to the ally for its action heal and casts it, if the walk brings it there this turn and is
     one it will make. It walks as it walks towards anything else ([monster-fidelity.md](monster-fidelity.md),
     "How the policy moves"): round reaches where it can, through one only when it can afford the opportunity
     attack. And **a walk for a heal must be worth the heal**: for a conscious ally it is made only when what the
     caster expects to suffer on it (the movement policy's exposure of the route) is less than what the heal is
     expected to restore, which is its average or what the ally has lost, whichever is less. For an ally at 0 Hit
     Points the movement policy's tolerance alone decides.

**When nobody can be healed this turn** the caster with an action heal walks towards the neediest ally as far as it
will go, casts a bonus heal if the walk has brought that into range, and has the rest of its turn where it stands:
it attacks or casts from there.

**A creature that walked for an ally does not Dash that turn.** The action step would otherwise close in on an
opponent, find nothing it can do to it, and Dash towards it: back along the walk just made, and the same again the
next round. This holds for the walk of the buff step too.

**The action counts as spent only when a cast spent it.** Before this rule the heal was attempted from where the
healer stood and the turn ended whether or not the engine had refused it: the cleric of the reference party lost a
sixth to a third of all its turns to an ally it could not touch (17, 26, 34 and 34% at levels 3, 5, 11 and 17),
and no hero ever healed itself.

**What the rules for walking cost and save.** Measured over the party library (37,440 fights) when they were
chosen: without "a heal that reaches first", nine walks in ten for a conscious ally were made although the healer's
own Healing Word reached it, and 19 in 20 of the Hit Points lost on such walks were lost on those. The rule moves no
party mean by more than 0.006 (level 3, down: a word restores less than a touch for the same slot). "Worth the
heal" stops about one strike in seven of those that remain.

### Lay on Hands

A touch: the engine refuses a creature more than 5 ft away, with nothing spent. The step picks its patient by the
rule above among the allies within 5 ft and the paladin itself, and **does not walk for it**. It draws what the
patient lacks, as far as the pool goes, and leaves the action free.

### Buffs

**A buff covers its caster.** The engine places it on the conscious creatures of the caster's side within range, the
caster among them: the creature named first, then the others in the order of the roster, up to the spell's number.
The caster counts as one of Bless's three.

**The policy casts a buff only when it beats what the action would otherwise do.** A buff helps for as long as it
lasts and costs the turn it is cast on. Its value, as the policy already estimated it (an extra attack for Haste,
about an eighth more damage for Bless, a little for Armor Class), is taken over **three rounds**, less 1.5 for each
level of the spell, and compared with the expected damage of the creature's Attack action or the value of its best
spell, whichever it would use; of the attacks those count that it gets to make this turn (since rules version 17), so one that gets to nobody
gives up nothing. Only a buff worth more is cast. The three rounds are the simulator's assumption.

The value counts every creature the buff could cover that does not have it already, the caster included when it
attacks, in range yet or not. With an ally to cover in range, or with no ally at all, the buff is cast from where the
caster stands. With allies to cover and none in range, the caster walks to the strongest first and casts only if that
brought one into range: it does not spend the spell on itself alone when it has allies.

**A hero with no ally to cover is weighed the same way, and may bless itself, but does not cast Haste on itself.**

- **Bless does not pass.** About an eighth more damage over three rounds, less the slot, is worth less than the
  swing it costs. That is measured, not left out: when the rule was chosen, on a throwaway copy of the engine, a
  lone paladin made to cast Bless on itself whenever the spell had any value won 0.13, 0.16, 0.03 and 0.03 fewer of
  its fights at levels 3, 5, 11 and 17 than one that never did: the first turn is a quarter of a lone hero's fight.
  No lone hero of the libraries casts Bless.
- **Haste would pass, and is left out by a rule of its own.** By the estimate an attack more each round, worth half the
  creature's Attack action, and +2 Armor Class, worth 1, beat the turn given up over three rounds and less 4.5 for the
  level 3 slot, for any caster whose weapon is the best use of its action. Measured it does not: of the reference
  builds only the bard is such a caster, and over 4,800 fights at each level the lone bard that hastes itself wins
  0.215 at level 11 and 0.079 at level 17, and 0.233 and 0.097 when it does not. A creature concentrates on one effect
  at a time, and the Haste takes the place of a control spell. (Under rules version 3, when a second effect could be
  laid over the first, it made no difference.) With an ally to cover, Haste goes where it is worth most, as before.

### The fallen in an area

An area spell that deals damage and an area save action (a cone, a line, a sphere, an emanation) also hurt those that lie in them at 0 Hit
Points, on either side (since rules version 21 a friend too):

- such a creature **fails a Strength or Dexterity save without rolling** (the seed, Unconscious: "You automatically
  fail Strength and Dexterity saving throws.") and rolls any other save;
- the damage is a failed death save, and death when it equals the creature's Hit Point maximum;
- **the log says so**: a `DeathSave` event with the cause `damage` and no roll for each failure, before the `Death`
  if it kills, so that a reader of the log can count a creature's failures ([api/README.md](api/README.md));
- it removes no Hit Points, so it is **not part of the damage the event reports**, nor of what the event says it took (the offense
  objective sums that) and the creature is not among the event's targets;
- **nothing is aimed at the fallen**: the lists the policies plan with hold conscious creatures only, so no aim
  moves because somebody lies there, and nothing is ever used on the fallen alone. A creature the area itself drops
  is not hit a second time.

Since rules version 7 only heroes lie at 0 Hit Points: a monster is dead there
([monster-fidelity.md](monster-fidelity.md#traits-reactions-and-dying)). So a hero's own area does this to its friends alone.

Control spells and effects with a single target leave the fallen alone, and nobody attacks a creature at 0 Hit
Points on purpose: the engine refuses the attack.

### Friends in an area

Since rules version 21 a hero's area spell catches everybody in it, as a monster's does ([the rule and what of it is our
choice](monster-fidelity.md#whom-an-area-catches)). For heroes it means:

- **Burning Hands is the cone of its text** ("Each creature in a 15-foot Cone"), and no longer everybody within 15
  feet: an enemy behind the caster is safe, and so is the friend there. The caster points it in the direction in
  which it is worth the most, at an enemy or between two. Fireball and Hypnotic Pattern are spheres, and catch a caster that stands in them.
- **The policy weighs what the spell does to friends** like what it does to enemies, and by the same sum as a monster ([how](monster-fidelity.md#how-a-monster-chooses)).
- **The spell is aimed where that sum is highest** (since rules version 23): at the enemy that the caster goes for with
  it, at another within the spell's range, or at any other point; of equals the first of these. Between two groups a
  sphere catches both, and a Fireball goes off behind the ogres, so that the fighter before them stands outside it. Before,
  the spell went where its target stood unless it caught a friend there (a cone was tried at each enemy). A spell that does
  more harm than good even so is not cast, and the caster does something else.
- **A Hypnotic Pattern that would catch its own caster is never cast**: it would end at once, with the concentration.
- **A wizard of level 6 or more is an evoker** and spares 1 plus the spell's level of its friends in a Fireball or
  Burning Hands (Sculpt Spells), those with the fewest Hit Points left. While it looks for
  an aim it takes the weakest friends on the whole field for the ones spared, not those that the aim would catch, so now and then it
  misses a better one (68 of 11,739 cones at level 17). A sorcerer, a warlock and the wizard of level
  3 or 5 cannot. The Careful Spell of a sorcerer, which would do much the same, is not played.
- Nobody wakes a friend that a pattern of its own side holds, and nobody steps out of the way for a caster before its turn comes. Nor does a
  caster take a step for a better aim, as a monster does.

## One spell at a time

### One spell slot a turn

The engine refuses a second spell that expends a slot in one turn, with nothing spent; a cantrip is never refused
by this. Before, a healer spoke a Healing Word for a fallen ally and cast a levelled spell with its action on a
third to a half of its casting turns. The policy follows: once the turn's slot is spent (the bonus heal for an ally
at 0 Hit Points still comes first), the buff step casts nothing and the action step chooses among cantrips and
weapons.

### Quickened Spell

The engine holds the rule as it is written (below, "Rules that are not in the seed"): a spell cannot be Quickened
after a spell of level 1 or higher in the same turn, no such spell can follow a Quickened one, and only a spell
cast as an action can be Quickened. A sorcerer used to cast a levelled spell and then a Quickened cantrip, which
that forbids. The same two spells are legal the other way round, so that is how the policy casts them: **the
levelled spell Quickened, then the cantrip with the action.** It is the same slot, the same Sorcery Points and the
same order of resolution. After a cantrip or a weapon attack the Quickened cantrip follows as before.

**The second spell is aimed when it is cast.** It goes at the creature the sorcerer had in mind to damage. When the
first spell has dropped that one to 0 Hit Points, or put it to sleep, it goes at the best-scored enemy in its range
that is neither; at a sleeping one only when every conscious enemy sleeps; and never at a creature at 0 Hit Points.
When that leaves nobody it is not cast, and what is left of the turn goes to whatever else reaches. Before, it was
thrown at the fallen. A sorcerer's fight in which that never happens is what it was before the rule (a test holds
three of them to their digests).

### Concentration

A creature concentrates on one effect at a time. Its concentration ends, with a `ConcentrationBroken` event and
everything it sustained on anybody,

- when it fails the Constitution save against damage (as before);
- when it starts another spell that needs concentration, Hunter's Mark and Hex among them: the old effect ends before
  the new one is placed;
- when it drops to 0 Hit Points, dies, or becomes Incapacitated. Nothing is rolled for that.

**"Concentrating" means that something is sustained**: a timed condition or a buff on a creature that is not dead,
or a mark. When the last of those ends by itself (the creatures held saved or were freed, the rounds ran out, the
creature died, the spell left nothing behind in the first place) the caster is simply no longer concentrating, and
no event is logged. Before, the field was set by the first such spell and never cleared, so the save against damage
was rolled, and failed, over nothing, and the buff and mark steps were told "already concentrating" for the rest of
the fight.

**It ends with the fight.** A hero that goes from one fight of an adventuring day into the next, or takes a long rest,
sustains nothing any more: no effect of its own that needs concentration is left on it, and its mark is gone.

**The policy keeps what holds.** While it concentrates a caster considers no other spell that needs concentration:
not in the action step, not in the buff step, not in the mark step. It never drops one effect for another.

**A buff is worth nothing on a creature that has it.** The same buff does not stack: a second Bless takes the first
over, and the first caster is left sustaining nothing. Two casters of one buff would otherwise take it from each other
in turn, for as long as they had slots, and do nothing else.

### Creatures that cannot act, and Hypnotic Pattern

**No control on those who cannot act.** A control spell is worth nothing on a creature that cannot act as it is,
and is aimed at the one that can, that the effect can take hold of and against whom it is worth the most: a turn of that
creature times [the chance that it fails the save](monster-fidelity.md#the-chance-that-a-save-fails) (since rules version
22; before, the most dangerous one). For a Hypnotic Pattern that is whom the caster goes for; the pattern is then aimed
like [every area](#friends-in-an-area), where all that it catches is worth the most. Before there was the rule, two thirds
to three quarters of a lone wizard's control casts at levels 11 and 17 caught nobody able to act.

**Hypnotic Pattern is the spell of the seed**: "Each creature in the area who can see the pattern must succeed on a
Wisdom saving throw or have the Charmed condition for the duration. While Charmed, the creature has the
Incapacitated condition and a Speed of 0. The spell ends for an affected creature if it takes any damage or if
someone else uses an action to shake the creature out of its stupor." So a creature under it repeats no save, has
a Speed of 0, and is freed by any damage that is more than nothing after its resistances (Temporary Hit Points
that soak the damage up do not keep it asleep). Before, it repeated its save every turn and could be beaten on
meanwhile. Since rules version 23 the Charmed condition is on the creature and carries the rest, so that [what keeps a
charm off or ends one](#against-fear-charm-and-poison) does so for all of it; before, the creature had the Incapacitated
condition and a Speed of 0 without it. That somebody else shakes it out of its stupor is not played yet, on either side
([why](#what-the-policy-deliberately-does-not-do)).

The policy plays the creatures that damage would free accordingly:

- **Whom to attack.** The [best-scored](monster-fidelity.md#whom-a-creature-attacks) enemy that is not held that way; a
  held one only when every enemy is.
- **Areas.** From the value of an area that deals damage is taken, for each such creature it would catch, two
  rounds of what [a turn of that creature is worth](monster-fidelity.md#what-a-turn-is-worth): the two rounds a control
  is assumed to deny, with certainty, since it is held already.
- **The last enemy.** A control spell that damage ends is worth nothing when at most one enemy can act: one held
  monster and nobody else to fight is no gain.

### Divine Smite

The spell of the seed: level 1, casting time "Bonus Action, which you take immediately after hitting a target with
a Melee weapon or an Unarmed Strike"; "The damage increases by 1d8 if the target is a Fiend or an Undead."; and the
Paladin's Smite feature: "you can cast it without expending a spell slot, but you must finish a Long Rest before
you can cast it in this way again."

It stays a rider on the hit, since there is nothing to decide, with the spell's costs. It takes the turn's Bonus
Action: one smite a turn, none on a turn that used Lay on Hands or a Healing Word, none on an attack made outside the
paladin's own turn. It takes the turn's spell slot: none after a slot spell that turn. A paladin has the spell from
level 2 (the seed's level for Paladin's Smite, which has it always prepared), and with it one free cast a day, which
is used first, at the spell's own level, and leaves the turn's slot unspent. A Fiend or an Undead takes one more d8.
Before, it spent the lowest slot on the first melee hit of every turn and cost nothing else.

### Fall back on what reaches

When what the action step chose cannot be done this turn (no walk the creature accepts brings its spell or weapon
to bear), or is not done after all (the target is out of range after the walk, the engine refused), the creature
chooses again among what it can do **from where it stands**: each cantrip and each levelled spell it may still cast
that has an enemy within its range, aimed at the best of those in range and valued as usual (an area by everybody
it would catch, the last-enemy rule by everybody on the field), and its weapons ([which one](#which-weapon), at the
best-scored enemy that one carries to). The best is done, weighed as the first choice was; then the creature closes in on what it had chosen, for the
next turn. When nothing reaches from where it stands but something would from where its plain move ends, it makes that
move and does it from there. It walks on without acting, or Dashes, only when neither is so. A caster with an opponent
beside it no longer Dashes away to bring a spell that starts from itself to bear on a far target.

### Jumping to an enemy

A goliath's Cloud's Jaunt and a high elf's Misty Step are used as a monster's teleport is, on a turn on which the creature
would attack with a weapon and no walk it accepts brings it to anybody. Unlike a monster, the hero also jumps to a cell
from which it still has to walk, as far as its movement then takes it; it jumps to the nearest cell from which it gets
there. While a friend of it stands it jumps only once a friend is within 5 feet of an enemy (a choice): ahead of them it
would be alone with everybody, so in a party it is seldom used. It never jumps away from anybody, and a use is not spent
where no cell would do. Misty Step is a spell: it is logged as one, a raging barbarian does not cast it, and it takes no
spell slot.

### Adrenaline Rush

An orc takes its Dash for a Bonus Action in two places. It is one of the creatures that hurry: with no friend standing,
it Dashes to reach somebody it could not otherwise attack this turn. And at the end of a turn whose Bonus Action nothing
took, it Dashes for the Temporary Hit Points, while it has none left and an enemy still stands, even if the movement goes
unused or its Speed is 0. A rogue's or a monk's own Dash for a Bonus Action is a Rush while a use is left.

## The Attack action

### Steady Aim

The seed: "As a Bonus Action, you give yourself Advantage on your next attack roll on the current turn. You can use this
feature only if you haven't moved during this turn, and after you use it, your Speed is 0 until the end of the current
turn." A rogue has it from level 3. The engine refuses it to a creature that a walk has taken one step this turn;
standing up is no step. The Advantage goes with the next attack roll, hit or miss, or with the turn. It is logged as an
`ability` named `Steady Aim`.

**The policy decides it before it walks.** When some enemy can be attacked from where the rogue stands, it aims, attacks and does
not move: with the rapier when somebody is beside it (the best-scored of those), and else with the shortbow, at the best-scored
enemy within 80 ft. A rogue whose main weapon is the bow aims at its long range too. When nobody can be attacked from there it
closes in and attacks as any other creature does, without aiming. Before Steady Aim a lone rogue had no way to Advantage, and so
Sneak Attack rode on about one in a hundred of the hits it can ride on. With it, and a rapier alone, a rogue still walked up
first and aimed only from the next turn on; since it has the bow (rules version 8) it shoots, aimed, until an enemy comes to it.

### What a hit adds

| Feature | What it adds | When |
|---|---|---|
| Rage | 2, 3 from level 9, 4 from 16 | every hit with Strength while the barbarian rages |
| Frenzy (Berserker, 3), since rules version 16 | as many d6 as the Rage adds points, of the weapon's type | the first hit with Strength of each of its own turns, in a Rage and with Reckless Attack |
| Radiant Strikes (paladin, 11), since rules version 16 | 1d8 Radiant | every hit with a Melee weapon, thrown or not |
| [Divine Smite](#divine-smite) | 2d8 Radiant, a d8 more for each level of the slot above 1 | one hit of its own turn, for the Bonus Action and a slot |
| Sneak Attack (rogue) | 1d6 for every two levels, rounded up | one hit a turn with Advantage or a friend beside the target |
| Colossus Slayer (Hunter, 3) | 1d8 | one hit a turn on somebody who has lost Hit Points |
| [Hunter's Mark, Hex](#marks) | 1d6 | every hit on the creature marked |

Frenzy, by the seed: "If you use Reckless Attack while your Rage is active, you deal extra damage to the first target you hit on
your turn with a Strength-based attack. To determine the extra damage, roll a number of d6s equal to your Rage Damage bonus". A
barbarian of the simulator attacks recklessly whenever it attacks with Strength, so in a Rage it has the dice with the first hit of
each of its turns, and never with an opportunity attack. Radiant Strikes: "When you hit a target with an attack roll using a Melee
weapon or an Unarmed Strike, the target takes an extra 1d8 Radiant damage." It is a part of the weapon's damage here, so it rides on
an opportunity attack too, and a critical hit doubles it as it doubles the rest.

**All of it counts in what a turn is worth**, the creature's own and that of whoever it looks at
([What a turn is worth](monster-fidelity.md#what-a-turn-is-worth)), since rules version 16. When a paladin weighs its attacks against
its spells, the smite is worth its dice less the price of the slot it will take, 1.5 a level, as a spell is; the free one of the day
costs nothing, and with the Bonus Action spent there is none.

### Which weapon

Since rules version 8 every martial hero has two ([hero-builds.md](hero-builds.md#the-second-weapon)). What follows holds for every
creature that attacks with weapons and has no routine: the heroes, a creature written by hand. A monster of the seed plays its
routine ([how a monster chooses](monster-fidelity.md#how-a-monster-chooses)), and so does a druid in the form of a Beast.

**Each attack is made with the weapon that is worth most against that creature from where the attacker stands.** A weapon is worth
the average damage it would do to it, with [what comes with every hit](#what-a-hit-adds) and nothing when the damage cannot hurt it, times [the chance that it
hits](monster-fidelity.md#the-chance-to-hit) that creature's Armor Class, which is less when it is shot or thrown beside an enemy
([below](#shooting-beside-an-enemy)). So an attack bonus counts: Archery's +2, or a weapon of another ability. It must carry to the target. Nothing ties the attacks of one action to one weapon: a
fighter that has dropped the orc beside it with its sword may throw a javelin at the next one with the attack it has left.

**A fighter closes in before it throws.** The creature goes, as before, at whom its main weapon can be brought to this turn, by a walk
it would make. Only when there is nobody of that kind does it reach for the other weapon: it **walks as near as it can first, and
then throws or shoots from there**, at the best-scored enemy that is in range. When nothing carries from where its walk would end but
something does from where it stands, it does that and then walks. That comes before a Dash: a creature Dashes only when it has nothing
to do from either place, so a hero with a javelin or a bow hardly ever does.

**A weapon that is thrown or drawn is used within its normal range** (30 ft for a javelin, 20 ft for a handaxe or a dagger, 80 ft for a
shortbow). At long range the policy uses the weapon in hand alone, when it aims or has attacks left, as before.

**A creature holds its main weapon between its turns.** So an archer makes no opportunity attack with the shortsword it carries, nor
does its walking past somebody count as a threat, and whoever decides whether to Dash does not take it for somebody who will walk up
and strike. The seed has no rule for this; it is the reading that gives a hero no threat it did not have.
The other way round, a ranger built with a shortsword or a handaxe and no shield shoots its longbow from the first turn, for the bow is
worth more, and still makes its opportunity attacks with the blade: the engine does not track what was last in hand.

**What Martial Arts and a Flurry of Blows add is hand to hand**: "You can make an Unarmed Strike as a Bonus Action." A monk that throws
daggers with its Attack action strikes with its bonus strikes only if somebody is beside it. An attack that Haste gives can be
either. **A Flurry costs its Focus Point when the first of its strikes is made**, so a turn on which the monk only walks or throws, or
whose attacks leave nobody standing in its reach, costs none. (Until rules version 8 the point was gone as the turn began.) Whether it
will be a Flurry is settled at the start of the turn as before: when the monk has more than one point.

**Not counted:** arrows, how many javelins, handaxes or daggers are left (the seed's lines give 4 to 8), picking them up, and drawing.
A thrown weapon needs none of the last ("you can draw that weapon as part of the attack"); that a hero changes from a sword to a bow or
back within its turn is free here, and by the book it would now and then cost an attack or leave a weapon on the ground.

### Breath Weapon

A dragonborn's breath takes the place of one attack of its Attack action ([species.md](species.md#the-traits)). The policy
weighs it against that attack before each attack the action pays for, never before the attack of Haste or a strike of a
Bonus Action:

- **It breathes when the breath is expected to do more** than the attack it replaces, from where the dragonborn stands. The
  breath counts every creature it catches, its friends against it. The attack counts what a turn's features add to it, a
  Sneak Attack or a Colossus Slayer too.
- **A cantrip gives way to it in the same way.** A spell of level 1 or higher never does: it is cast.
- **When nobody can be attacked, even after a walk**, it walks to where a breath catches somebody and breathes, before it
  would Dash.
- **One breath a turn.** The other attacks of the action are made as ever, and so are the strikes and the second weapon
  that follow an Attack action.
- **A rogue does not take Steady Aim** on a turn on which the breath is worth more than the aimed attack.

### The rest of the attacks

**When the creature attacked drops, the attacks that are left go to somebody else.** Nothing in the seed ties them to one
target: "You can attack twice instead of once whenever you take the Attack action" (Extra Attack), "You can direct the
beams at the same target or at different ones." (Eldritch Blast), "You can hurl them at one target within range or at
several." (Scorching Ray). Before, they were lost: on 10 to 38% of the attacking turns of a lone
fighter, paladin or monk with more than one attack, and on up to one in eight of the monsters' turns in a party's fight.

- **A weapon** (the Attack action, Extra Attack, the strikes of a Flurry, the attack of Haste): the best-scored enemy that its main
  weapon can attack from where the creature stands. With none there, and movement left, the creature walks to the best-scored one
  it can bring that weapon to on a walk it would make for any attack. With none of those either it uses its other weapon: from where it
  stands, else after a walk that brings somebody into its range. Otherwise the attacks are lost, and it stays.
- **A stat block's routine**, so the monsters gain by the rule as well: each attack that is left goes to the best-scored
  hero that attack reaches from where the monster stands. It does not walk for it. So does an attack that does not reach the target
  while the target still stands (before, it was lost): a claw of 5 ft after a bite of 10, or all of them
  when an Opportunity Attack stopped the walk. An attack that reaches the target goes at the target. That is rare, for a monster
  closes in until all its attacks reach: it changed 3 of 3,069 fights of two monsters of a kind against the four fillers, a monster's
  attacks in 1 of 14,976 of a party on the library, and none of 25,344 of a lone hero. A hero's attacks were never lost so: each one after the
  first is made at the target or else at somebody else. The attack that Haste gives comes after the
  routine and by the same rule, for a monster as for a druid in the form of a Beast: any one attack of the stat block, the best
  from where it stands, and never a save action. (Until rules version 10 a creature with a routine did not make it.)
- **The rays of a spell**: the other enemies in the spell's range, best-scored first.

A creature held by something damage would end is passed over while anybody else is up, here as everywhere. And **no spell
but a heal is cast at a creature that is not conscious**: the engine refuses it, as it always refused the attack.

**A fighter learns from a miss** (Studied Attacks, level 13, since rules version 20): "If you make an attack roll against a creature and miss, you
have Advantage on your next attack roll against that creature before the end of your next turn." Mostly that is the next attack of the same action. An
opportunity attack that missed counts, and so does a hit that the target turned into a miss, with a Parry or a Shield. The Advantage is the
fighter's alone, and one roll uses it up, which may miss and teach it again.

### Marks

Hunter's Mark and Hex are spells: a Bonus Action, 90 feet, concentration, and "an extra 1d6" of Force or Necrotic damage
"whenever you hit it with an attack roll". So the die rides on every hit of a weapon or a spell attack on the marked
creature, on the caster's turn or not, twice on a critical hit, and is reduced by the creature's response to its type.

**Paying.** A ranger's free uses (Favored Enemy: "You can cast it twice without expending a spell slot", and more with its
levels) pay in place of a slot, and leave the turn's slot unspent. Its own slots are not modelled, so once the uses are
gone it marks no more. A Hex takes a Pact Magic slot.

**Moving.** "If the target drops to 0 Hit Points before this spell ends, you can take a Bonus Action to move the mark to a
new creature you can see within range." (Hunter's Mark); "... you can take a Bonus Action on a later turn to curse a new
creature." (Hex). So Hunter's Mark can move on the turn on which its creature dropped, and Hex only when the creature was
down as the warlock's turn began. It costs nothing but the Bonus Action. A mark whose creature gets up again before it was
moved is still on it.

**The policy** marks the creature the turn's attacks will go at: the weapon's target, or the damage target of a caster. It
moves a mark whose creature is down and leaves one alone whose creature stands. A ranger casts Hunter's Mark whenever it
concentrates on nothing and has a use left. **A warlock casts Hex only when it is worth more than the slot's best other
use**: its attack rolls a turn (the beams of Eldritch Blast), at their chance to hit the target, times 3.5 (but no more than one
average hit leaves the target), times the rounds the fight has left (the enemies' Hit Points over what the blasts are
expected to deal, rounded up, at most ten), less 1.5 for each level of the slot. The other use is the best value among its
levelled spells. Cast in every fight it cost the warlock wins, when it was tried.

Two features of the ranger ride on its mark: from level 13 "Taking damage can't break your Concentration on Hunter's
Mark." (it makes no save for it; dropping to 0 Hit Points still ends it), and from level 17 "You have Advantage on attack
rolls against the creature currently marked by your Hunter's Mark."

### Shooting beside an enemy

A ranged attack roll (a bow, a thrown weapon, every spell attack there is here) has Disadvantage while an opponent that is
conscious, not Incapacitated and not Blinded stands within 5 ft of whoever makes it, whomever it is aimed at. The rule holds for heroes
and monsters alike and is not in the seed (below).

**So whoever chooses among its attacks weighs it.** With an enemy at arm's length a ranged attack is worth its usual worth times
its chance to hit once more: two rolls that must both hit. A shot that hits six times in ten loses four tenths of its worth, and
one that hits nine times in ten only one tenth. That holds for each attack of a stat block's routine
(the longsword or the longbow), for one weapon against another, for a cantrip with an attack roll against the weapon and against
the other spells, and for what a creature falls back on. A spell that asks for a saving throw is worth what it always is. So a
Gnoll Warrior beside a hero uses its Rend, a point weaker than its Bone Bow. No other source of Disadvantage is weighed.

**A levelled spell with an attack roll keeps its usual worth there**, less the price of its slot. That price (1.5 for each
level) is a flat guess at what the slot would do later. A Guiding Bolt marked down against it stayed uncast to the end of a
lone cleric's fight, and cost it 0.06, 0.04 and 0.06 of its fights at levels 5, 11 and 17 when it was tried. So a cleric
throws about half of its Guiding Bolts beside an enemy, at Disadvantage.

**The blade does not choose the target.** Whom a creature attacks, and how near it goes, is settled as if nobody stood beside it; then
it takes the weapon that is worth more against that one from where it stands. So an archer strikes with its blade when the enemy it
means to attack is the one beside it and the blade is worth more there, and shoots past the enemy beside it, at Disadvantage, at one
that its blade does not reach. (Since rules version 8 a ranger has a shortsword for it. Its longbow's 1d8 hits more often, by
Archery's +2. Where the blade would hit six times in ten the bow, with two rolls, hits 0.49 of the time, and the blade is worth more;
where the blade would hit seven times in ten or more, the bow is, even with an enemy at arm's length.) That holds for a monster with
a routine and for a hero alike. A lone ranger with only its bow made over six in ten of its shots beside an enemy. With a blade it was one in ten as long as
every attack was taken to hit 0.6 of the time; weighed by the true chances it is five to six in ten once more, against the many
monsters that are easy to hit, and the ranger wins a little more for it.
One exception: a caster settles before it walks whether it throws its cantrip or draws its weapon. So a low-level wizard whose Fire Bolt
is marked down where it stands may take its dagger to another enemy.

**Nobody steps away first or Disengages.** To step back before shooting is the next thing for the movement policy.

**The weapon is chosen after the walk**, from where the creature then stands.

### Vicious Mockery

The bard knows it beside Starry Wisp. "The target must succeed on a Wisdom saving throw or take 1d6 Psychic damage and have
Disadvantage on the next attack roll it makes before the end of its next turn." The next attack roll uses it up, whatever it
is made with; what is not used is gone when the creature's next turn ends. The policy adds to its damage what the
Disadvantage is expected to take from the target's strongest attack, two fifths of its average damage times a chance to hit
of 0.6 (assumed here because nobody knows at whom the attack will go), all at the chance that the target fails the save
(since rules version 22; before, half, and the whole average damage was counted as hitting), and picks the cantrip that is
worth more.

### How Haste ends

"When the spell ends, the target is Incapacitated and has a Speed of 0 until the end of its next turn, as a wave of
lethargy washes over it." So a hasted creature loses a turn, and its own concentration, when the ten rounds run out, when
the caster's concentration breaks or goes to another spell, and when the caster drops. A caster that hasted itself and
begins another spell that needs concentration is struck by it at once: the spell comes to nothing. A Haste that another
caster takes over has not ended, and the end of a fight imposes nothing. The policy does not reckon with it when it weighs
a Haste.

## Wild Shape

Since rules version 10 a druid is played by the seed's text ([which Beast](hero-builds.md#the-druids-beast) it takes the form of is a matter of the build):

- **It costs a Bonus Action and a use**, and gives "a number of Temporary Hit Points equal to your Druid level". A druid has 2, 2, 3
  and 4 uses at levels 3, 5, 11 and 17, and gets one back on a Short Rest.
- **The Beast's stat block takes the place of its own**: Armor Class, Speed, Strength, Dexterity and Constitution, attacks, traits,
  actions, defenses. It keeps its Hit Points, level, creature type, Intelligence, Wisdom, Charisma and features. It keeps its saving
  throw proficiencies on the scores it then has, and has the stat block's modifier where that is higher. The Speed is the Beast's
  for that turn too, less what the druid has moved.
- **It casts nothing in the form**, not even a cantrip. What it concentrates on goes on.
- **The form does not end with its Temporary Hit Points**, nor they with it. It ends when the druid is Incapacitated, drops to 0
  Hit Points, takes another form or leaves it for a Bonus Action.

**When it takes the form.** A druid of the Circle of the Land is a caster, and in a form it cannot cast. So it keeps its own form
while a slot is left for a spell it knows. A slot that only heals is one only while the druid has a living ally, at 0 Hit Points or
not: a druid that is alone, or the last of its party, still heals itself when it is badly hurt and the heal outlasts a round, but does not keep
its form for that. After that it takes the form, with its action still there, when the Beast's action is
expected to do more than its best cantrip: the attacks against whom it could get at this turn with the Beast's Speed, the cantrip
from where it stands. Both count the average damage, nothing of a type that cannot hurt the target and no more than the target has
left; and the cantrip counts for less with an enemy at arm's length ([above](#shooting-beside-an-enemy)). The chance to hit is
[that of the attack bonus against the target's Armor Class](monster-fidelity.md#the-chance-to-hit), for the cantrip the druid's spell
attack bonus, which grows with the druid, and for the Beast the one in its stat block, which does not. **The Beast's action counts for what it then is:** a lion "can
replace one attack with a use of Roar", so where the Roar at its target is worth more than one of its two attacks, as at whoever hits hard and can be
Frightened, the Roar and the other attack are weighed, by the same rule by which the Beast [then plays its
routine](monster-fidelity.md#routines-and-moves). By the same comparison a druid in a form leaves it, when it gets at nobody and its cantrip does.

So at levels 3 and 5 a druid without a slot bites whomever it can get at (a giant venomous snake's Bite of 11 against a Produce Flame
of 4.5 and 9). For its attacks it becomes a lion at level 11 only when an enemy with an Armor Class of 14 or more stands beside it or fire is
no use, and at level 17 only when fire is no use: 2 x 7.5 at +5 against 18 at about +11. Otherwise it does for a Roar at somebody whose turn is worth a great deal.

## On the turns of others

Since rules version 15 heroes do something on the turns of others too. No policy chooses it: the engine does it when it comes to it, by the rules below. Where the text leaves a
choice ("you can"), the rule is a choice of this simulator, and says so.

### A Reaction to a hit

A creature has one Reaction from the start of one turn of its own to the next, and everything that costs one draws on the same: an opportunity attack,
a monster's Parry and these three. Every attack roll that hits comes by them, a weapon's, an opportunity attack's, a legendary attack's
and a spell's (`HitReactions`):

| Class | From | What it does | Text |
|---|---|---|---|
| Wizard, sorcerer | 3 | **Shield**: +5 to Armor Class, against the attack that hit as well | "Until the start of your next turn, you have a +5 bonus to AC, including against the triggering attack" |
| Monk | 3 | **Deflect Attacks**: the damage is less by 1d10, the Dexterity modifier and the level; from level 13 of any type, before that when some of it is Bludgeoning, Piercing or Slashing | "you can take a Reaction to reduce the attack's total damage against you" |
| Rogue | 5 | **Uncanny Dodge**: half of the damage, rounded down, of an attacker it can see | "you can take a Reaction to halve the attack's damage against you (round down)" |

- **The first hit of a round is the one** (a choice). A rogue does not wait for a harder blow, for nobody knows whether one comes, and has no
  opportunity attack after it. A hit whose damage the target is
  immune to takes no Reaction. What of the hit is no damage (a poison, a grip) comes all the same.
- **From level 4 a hero who can still cast Shield keeps the Reaction for it** (a choice), and strikes back with neither
  Storm's Thunder nor Hellish Rebuke until no slot is left for Shield, so they hardly ever do. Below level 4 they strike back
  first: measured both ways, the strike is worth at least as much there as the Shield.
- **The order of the damage is not the book's.** The dodge and the deflection come after Resistance and Vulnerability here. By the book, as
  remembered, what lowers an attack's damage comes first, Resistance second and Vulnerability third. It makes no difference today, for no rogue
  or monk resists anything; it has to be turned before one does: a monk that takes 12 off a hit for 28 and resists it is left with 8 by the book, and with 2 here.
- **A Shield goes up only when it turns the hit into a miss** (a choice): never against a Critical Hit, and
  never when 5 is too little. By the book a 20 hits whatever the Armor Class; here so does a lower d20 in the attacker's critical range (a 19 of
  one that scores a Critical Hit on 19), against a Parry too. It costs the lowest slot there is, a higher one when those of level 1 are gone (since rules version 26; before, a level 1 slot only).
- **Each ray of a monster's spell is an attack roll of its own** (Scorching Ray, Guiding Bolt, Acid Arrow and Ice Knife, since rules version 18). A Shield put up against
  the first that it turns stands against the others. One that it turns is a miss for the spell too: the Acid Arrow still splashes for half of its first damage and does nothing
  later, and the Ice Knife bursts all the same. **What the arrow does later is no damage of the hit** (a choice): neither a dodge nor a deflection lessens it.
- **On the caster's own turn** an opportunity attack may hit it. One slot a turn and the rule of [Quickened Spell](#quickened-spell) hold for a
  Shield there too, so a caster that still has its action does not cast it (a choice): the turn's slot is for the spell it means to cast.
- Bless on the attacker, or any other die of a buff, is credited with a hit only if the roll without it would have missed, and that is asked
  with the Reactions in it: a die that carries a blow past a Shield decided it.
- By the text only Uncanny Dodge needs to see the attacker. Nothing hides a creature here but the conditions Blinded and Invisible.

**"Until the start of your next turn" is over with a turn the creature loses as well**: a Shield comes down, the Reaction is back and the Advantage that a
Reckless Attack gives everybody ends also when the turn goes to a death save or to a Stun. Before, a barbarian that had struck recklessly, fallen and been healed
gave it until it acted again.

### Saves

- **Evasion** (rogue and monk, level 7): on a Dexterity save for half the damage, none on a success and half on a failure, of a spell and of a
  breath alike. Not while Incapacitated. **What a spell does later is part of its damage** (a choice; the Vitriolic Sphere, since rules version 18): "you instead take ...
  only half damage if you fail", so whoever evades and fails takes half of the 5d4 at the end of its next turn as well, each part rounded down by itself. Whether it evades is settled as it saves.
  The burst of an Ice Knife is no save "to take only half damage", for a success avoids it all, and Evasion does nothing for it.
- **Danger Sense** (barbarian, level 2): Advantage on Dexterity saves, unless Incapacitated. **Rage**: Advantage on Strength saves.
- **Slippery Mind** (rogue, level 15): proficiency in Wisdom and Charisma saves. **Disciplined Survivor** (monk, level 14): in all of them.
- **A failed save rolled again**: the fighter's **Indomitable** (level 9; a day has one, two from level 13, three from 17), which adds
  the fighter's level, and the other half of Disciplined Survivor, for a Focus Point. "You must use the new roll": it is the whole save once more, with the same
  Advantage or Disadvantage and the same dice of a Bless. **When it is worth a use is a choice**: when the failure brings a condition or a limit that takes
  more from the creature than half a walk, or ends its own concentration, or lets through damage above a quarter of the Hit Points it has left, as it would come
  after its defenses and Evasion, with what a spell will do later, on average. The last is the measure by which a creature walks past a blow.
  A Command takes the next turn and a Banish the next round, so both are worth a use, though the one gives no condition; a die off its damage rolls (Weakening Breath) is not, though that breath gives a fighter that strikes with Strength Disadvantage on its attacks as well. A save that is repeated at the end of a turn is
  worth what the first was (since rules version 19): the condition or the limit it would end, or the second stage that a failure brings. Before, every repeated save was worth a use. **To be knocked Prone is by itself not worth it**: it
  costs half a walk to get up. Nor is a Speed that is halved for a turn or a few feet less, nor being Deafened, which does nothing here; how far a
  creature is thrown does not count. A save that fails without a roll has none to roll again, and nobody at 0 Hit
  Points spends a use on a save against what somebody does to it.
- **A death save is a saving throw too** (since rules version 20): "If you fail a saving throw, you can reroll it" makes no exception of it. **Which one is
  worth a use is a choice**: any that failed, but the last use only the failure that would kill, or a natural 1, which is two failures. At 0 Hit Points there
  is nothing else to spend a use on, though a hero that is healed may want it later, which the rule does not weigh. Left to itself a fighter dies least often
  by this rule: with one use in 13 cases of 100 (40 without any), and with three in fewer than one. A monk with three or more Focus Points could do a little
  better, by at most 0.02 cases in 100. The number on the d20 counts, whatever is added: a new roll of 1 is two failures, and one of 20 brings the hero back
  to 1 Hit Point.
- **What counts on every saving throw counts on a death save** (since rules version 20), for it is one that no ability belongs to: the 1d4 of a Bless ("Whenever a
  target makes ... a saving throw"), the Aura of Protection of a paladin near by that is up, and the proficiency "in all saving throws" that Disciplined Survivor gives
  the monk. An aura of +3 halves the chance to die of the saves alone, from 40 to 20 in 100, and one of +5 leaves 10. What counts on the saves
  of one ability does not, neither a proficiency nor Danger Sense. **Nothing that is played takes from every saving throw**: the seed's Bane (a d4) and Exhaustion (2 a
  level) would, but nobody here casts the one or causes the other. Whoever adds them has to take them off a death save too.
- The monk spends its last Focus Point on a save too. If that happens on its own turn, between the Attack action and the Flurry of Blows it meant to pay
  with that point, it makes the one strike that costs nothing.

### Against fear, charm and poison

Since rules version 19. A dragon's Fear takes a hero's turns away, so what the classes have against it is played:

| Class | From | What it does | Text |
|---|---|---|---|
| Barbarian, Path of the Berserker | 6 | **Mindless Rage**: nothing charms or frightens it while it rages, and what does so already ends when the Rage begins | "You have Immunity to the Charmed and Frightened conditions while your Rage is active. If you're Charmed or Frightened when you enter your Rage, the condition ends on you." |
| Bard | 7 | **Countercharm**: a failed save against charm or fear within 30 ft is rolled again with Advantage | "you can take a Reaction to cause the save to be rerolled, and the new roll has Advantage" |
| Paladin, Oath of Devotion | 7 | **Aura of Devotion**: nobody of its side is Charmed within 10 ft of it | "You and your allies have Immunity to the Charmed condition while in your Aura of Protection." |
| Paladin | 10 | **Aura of Courage**: nor Frightened | "If a Frightened ally enters the aura, that condition has no effect on that ally while there." |
| Monk | 10 | **Self-Restoration**: it takes one of the three off itself at the end of each of its turns | "you can remove one of the following conditions from yourself at the end of each of your turns: Charmed, Frightened, or Poisoned" |
| Druid, Circle of the Land | 10 | **Nature's Ward**: it cannot be Poisoned, in the form of a Beast neither | "You are immune to the Poisoned condition" |

- **Immune is immune.** What could only give a creature conditions that it is immune to does not aim at it: it is no target and makes no save. What does more
  (a breath that also hurts, a roar that also deafens) asks it for its save, and does the rest. What a poison does "while Poisoned" goes with the poison.
- **"Has no effect while there" is not gone.** Who walks into the aura with a fright is not frightened there: it strikes without Disadvantage, goes where it likes and runs from nobody. The spell lasts all the
  same, its save is repeated at the end of each turn, and one step outside it is frightened again. The log shows none of these steps, for no
  condition came or went. The aura is out while the paladin is Incapacitated, as for its bonus to saves, and nobody who is sent away is in it.
  It reaches 10 ft at every level: the 30 ft of Aura Expansion (level 18) are not played.
  An aura that is out does not come back by itself (a choice): what would paralyse a paladin for as long as it is Frightened goes on until the fright ends or the aura of another paladin reaches it. No
  monster that is played has such an effect; the chuul's is of that kind, but hangs on a poison.
- **A friend in a Hypnotic Pattern of its own side** is charmed like anybody (since rules version 23 with all that the
  charm carries). A monk ends it at the end of his turn and loses that one. When a paladin's aura comes to a creature
  that the pattern holds, it can act while it is in the aura, and is held again outside; the caster concentrates all the
  while. A raging Berserker is immune. Nothing is logged when the aura does this.
- **Who runs from a Fear runs no farther than into the aura**: there it is afraid no more, and stops on the first free cell (a choice). The Dash is spent; what it still has it may use. Nobody walks to the aura for its
  sake, and a paladin goes to nobody. A creature that is not frightened in the aura may also walk out of it
  again to strike, and be frightened there. In 4,000 fights with 115 turns of that kind none did.
- **A barbarian plays as before.** It rages on the first turn it can. A Fear before that turn catches it; then it rages before it would run, the fright ends, and it has its whole turn. With no
  use left it runs like anybody. A Rage that ends (the barbarian is Incapacitated below level 15) leaves it open to the next.
- **Which one the monk takes off** (a choice): what takes its turns, or makes it run on them, first; then being Charmed by the only creature that is left to fight; then a poison, with all
  that comes with it (the pit fiend's damage each turn, the healing it keeps off), then a fright, then being Charmed by one of several. It does it after a turn that it lost as well, and so moves again after the chuul's
  tentacles have held it for one turn. The turn that the fright costs it is lost all the same.
- **The bard's Reaction** goes to the first save of a round that fails against charm or fear, its own among them, when the failure would cost the creature a turn or a good part of it: not for one that is
  immune, not for a barbarian that will rage before it would run, and not for one at 0 Hit Points. Against the rakshasa's Baleful Command, which frightens and makes Incapacitated, and the lamia's Corrupting Touch,
  which charms and poisons, it helps in the paladin's auras as well: the rest of it is felt there too, and the save is one "against an effect that applies the Charmed or Frightened condition". It is asked before the creature spends a way of its own (Indomitable, a Focus Point), for the Reaction is back in a round and those are not (a choice). Of two bards the first
  in the order of the party does it, and a save is rolled again once. A bard has no other Reaction here than an opportunity attack, so it holds this back for nothing.

What is in the seed and not played is graded feature by feature ([hero-fidelity.md](hero-fidelity.md)); who charms, frightens and poisons is in
[monster-fidelity.md](monster-fidelity.md#who-charms-frightens-and-poisons).

### Relentless Rage

A barbarian of level 11 that would drop to 0 Hit Points while it rages "and don't die outright" makes a Constitution save of DC 10; on a success it has
twice its level in Hit Points. The DC is 5 higher with each use, made or failed, until a Short or Long Rest. It is asked for damage and for a wound that costs Hit
Points alike, and what forbids healing does not forbid it: the text says that the Hit Points "change". It stays on its feet, so nothing that
ends with a fall ends, its Rage included. **The optimizer does not count what it stands up with as support**: that would favour whoever drops most often.

## Habits that lie idle

A person can name the weapons a hero has mastered (below). That is all of these habits a request reaches.

A hero's build carries `HeroHabits`: which of four ways of casting, and whether the longer standard spell lists, the weapon
masteries and a fighter's Second Wind and Action Surge, the engine plays for them. Every hero is built with
`HeroHabits.RULES_25`, which has none of them, and only a test or a measurement builds one with `HeroHabits.RULES_26`, which
has all of them: no request, page or option does. The rest of this document says what heroes do; this section says what they
would do under `RULES_26`, which rules version 26 is to turn on.

- **Higher slots.** Healing Word rolls 2d4 more for each level of the slot above 1, Bless covers one creature more and Hold
  Person holds one more for each level above its own. A healer takes the lowest slot that gives back all the patient is missing,
  else the highest there is, for a friend at 0 Hit Points as for one who is up; a heal that gets nothing from a higher slot
  stays at the lowest. Bless is still cast from the lowest slot there is. Shield takes the lowest slot there is, not one of
  level 1 alone.
- **A ranger's slots.** A ranger has the slots of their level (the paladin's table) and marks from one once their free uses are
  gone, where the mark is worth more than the slot's other use, their weapon counted as well as their attack cantrip.
- **Free hands.** A weapon beside a Shield fills both hands. A spell with a Somatic component then costs the weapon its
  Opportunity Attack until an attack of the hero's own draws it again, and as a Reaction the hero can free no hand, so no
  Shield is cast. A Holy Symbol on the Shield serves the Material component of a cleric and a paladin. War Caster, which would
  lift all this, is not in the simulator.
- **Circle Spells.** A druid has the spells of the Arid land that the engine plays: Fire Bolt and Burning Hands from level 3,
  Fireball from 5, Blight from 7. No land can be chosen.
- **Longer spell lists** (below).
- **Weapon masteries** (below).
- **Second Wind and Action Surge** (below).

### Longer spell lists

Today's standard lists are short ([caster packages](hero-builds.md#caster-packages)). Under `RULES_26` those of the casters, the
paladin and the ranger hold more, up to spells of level 9, each from the class level that gives a slot for it. The fillers of the
reference party have them too.

| Class | Beyond today's list, with the class level it stands from |
| --- | --- |
| Wizard | Mind Spike (3), Vitriolic Sphere (7), Cone of Cold (9), Disintegrate (11), Sunburst (15), Meteor Swarm (17) |
| Sorcerer | Vitriolic Sphere (7), Cone of Cold (9), Disintegrate (11), Fire Storm (13), Sunburst (15), Meteor Swarm (17) |
| Cleric | Mass Healing Word (5), Flame Strike and Mass Cure Wounds (9), Heal (11), Fire Storm (13), Sunburst (15), Mass Heal (17) |
| Bard | Mass Healing Word (5), Mass Cure Wounds and Hold Monster (9), Befuddlement (15), Power Word Heal (17), Power Word Kill (20) |
| Druid | Ice Storm (7), Cone of Cold and Mass Cure Wounds (9), Heal (11), Fire Storm (13), Sunburst (15) |
| Warlock | Hold Monster (9); Mystic Arcanum: Circle of Death (11), Finger of Death (13), Befuddlement (15), Weird (17) |
| Paladin | Flame Strike (17) |
| Ranger | Cure Wounds and Ensnaring Strike (1) |

Each Arcanum is cast once without a slot, takes no place among the prepared spells and is listed apart from them. Mass Healing
Word and Mass Cure Wounds of the Life domain, Flame Strike of the Oath of Devotion and the bard's Power Words are listed as
always prepared. The cantrip a druid's land gives is not among the chosen cantrips.

### Weapon masteries

Unless its member names them, no hero has them yet: they come with the next rules version. A member with a level may send
`masteries`, the weapons whose property the hero uses ([the field](api/openapi.yaml)); that list is the whole of it and is
played now, under either set of habits, when the hero attacks with a weapon of it. Under `RULES_26` a fighter (3 kinds of weapon, then 4, 5 and 6
from levels 4, 10 and 16), a barbarian (2, 3 from level 4 and 4 from level 10, melee weapons only) and a paladin, ranger or
rogue (2) can use the mastery property of the weapons they have learned. They learn what they carry first and then a fixed
row, until the number is full. A list that a person names is never topped up. Monsters and monks have no mastery, and Nick
is not played.

- **Sap, Vex, Slow** are put on the target after everything else the hit does. Two Slows take 10 feet off, not 20; a
  goliath's Frost's Chill goes by a name of its own and takes 10 more.
- **Topple** is not asked of a creature that lies Prone already, which includes one that Hill's Tumble has just laid down.
- **Push** moves a Large or smaller creature, and only with the last attack of a turn of the wielder's own: an earlier one
  might put the target out of reach, and one on an Opportunity Attack would move a creature off its walk. The limit of size
  is in the rule, but the engine still gives every monster the size Medium, so it does not bite yet. The real sizes come
  with the rules version that gives heroes the masteries. None of the weapons a hero can carry has Push or Topple, so no
  request reaches either.
- **Graze** is what a miss does once the roll stands (a human's Heroic Inspiration comes first). The log shows the miss with
  its damage.
- **Cleave** goes to the enemy beside the first that is within reach and has the fewest Hit Points, once in a turn,
  whoever's turn it is. It costs nothing. It passes over a creature that damage would free, such as one under a
  [Hypnotic Pattern](#creatures-that-cannot-act-and-hypnotic-pattern); with nobody else there is no Cleave, and the one of the
  turn is still to be had.
- **Tactical Master** (fighter 9) takes Sap for a target that nothing has sapped yet, and the weapon's own property
  otherwise, chosen before the roll. It comes with `RULES_26`: a hero whose masteries are named does not have it, as it has
  no Second Wind and no Action Surge.

Damage that a creature answers with its Reaction is answered when the whole attack is over, a Cleave included.

### Second Wind and Action Surge

No hero has them yet: they come with the next rules version. Under `RULES_26` a fighter has Second Wind (2 uses, 3 from level
4 and 4 from level 10; a Short Rest gives one back, a Long Rest all) and from level 2 Action Surge (1 use, 2 from level 17, all
back on either rest). Tactical Shift and Tactical Mind are not played, and no monster has either feature.

- **Second Wind** is a Bonus Action that heals 1d10 plus the fighter's level. The policy takes it once at least 5 plus the level
  in Hit Points are missing, right after Lay on Hands and so ahead of everything else the Bonus Action could go to: a hurt orc
  does not rush, and a hurt goliath does not jump. The optimizer does not count it as healing.
- **Action Surge** is taken as soon as the attacks of the action are made and an enemy worth attacking is within the range of the
  main weapon or a walk away, on the first turn that has one: no use is saved. Never twice on a turn, and a turn whose action
  went to something else (a Dash) gets none.
- **The further action is an Attack action of its own.** It has its Extra Attacks and one Breath Weapon, so a dragonborn can
  breathe a second time on that turn. It is not the Magic action: no spell that takes the action is cast with it.
- **What comes once in a turn stays once**: a Sneak Attack, a Cleave. A Push waits for the last attack of the surge, and so does
  whatever else asks for the last attack of a turn.

## Rules that are not in the seed

The seed has the spells, the class features and the conditions. It does not have the general rules of combat and
spellcasting. "Help that arrives" rests on one general rule the seed lacks: **what damage does to a creature
at 0 Hit Points** (a failed death save, two on a critical hit, death when the damage equals the Hit Point maximum).
The engine has played it since before this work, for single attacks; that package only lets areas reach such a
creature.

The other two packages rest on six more. Each is quoted in the code beside the words "not in the seed", from the
2024 rules as remembered, and **the owner of the project is asked to check the sentences against the book**:

| Rule | The sentence | Where |
|---|---|---|
| One spell slot a turn | "On a turn, you can expend only one spell slot to cast a spell." | `SpellResolver.allowedThisTurn` |
| Quickened Spell | "When you cast a spell that has a casting time of an action, you can spend 2 Sorcery Points to change the casting time to a Bonus Action for this casting. You can't modify a spell in this way if you've already cast a level 1+ spell on the current turn, nor can you cast a level 1+ spell on this turn after modifying a spell in this way." (The seed's Metamagic feature points to "Metamagic Options" that it does not hold.) | `SpellResolver.allowedThisTurn` |
| One concentration at a time | "You lose Concentration on an effect the moment you start casting a spell that requires Concentration" | `Concentration` |
| Shooting beside an enemy | "When you make a ranged attack roll with a weapon, a spell, or some other means, you have Disadvantage on the roll if you are within 5 feet of an enemy who can see you and doesn't have the Incapacitated condition." | `Rolls.rangedInCloseCombat` |
| Moving between attacks | "If you move on your turn and make multiple attacks with the Attack action, you can use some or all of your movement to move between those attacks." | `TacticalPolicy.nextTarget` |
| Advantage and Disadvantage cancel, however many there are of each | "If circumstances cause a roll to have both Advantage and Disadvantage, you are considered to have neither of them, and you roll one d20. This is true even if multiple circumstances impose Disadvantage and only one grants Advantage or vice versa." | `Circumstances` |

The adventuring day rests on two more (since rules version 11), quoted in `HitDice` the same way; the seed has the size of each class's
Hit Die and what a class feature gives back "when you finish a Short Rest", not what either of them is:

| Rule | The sentence, as remembered |
|---|---|
| Short Rest | "A Short Rest is a 1-hour period of downtime" |
| Hit Dice at a Short Rest | "you can expend one or more of your Hit Point Dice to regain Hit Points. For each Hit Point Die you expend in this way, roll the die and add your Constitution modifier to it. You regain Hit Points equal to the total (minimum of 1 Hit Point). You can decide to expend an additional Hit Point Die after each roll." |

What is the seed's in "one spell at a time": that concentration ends for a creature that is Incapacitated ("No
Concentration. Your Concentration is broken.") and that a creature at 0 Hit Points is ("You have the Incapacitated
and Prone conditions"), Hypnotic Pattern's text, and Divine Smite's casting time, extra die and free cast.
`SqliteContentSourceTest` holds each of those against the seed.

Also not in the seed and not built: the Constitution save against damage is DC 10 or half the damage "up to a
maximum DC of 30"; the engine has no cap.

**Since rules version 5** ([monster-fidelity.md](monster-fidelity.md#conditions-what-a-hit-and-a-failed-save-do)) every
condition has a source and an ending, Advantage and Disadvantage are gathered and netted once, and concentration ends
for a creature that anything makes Incapacitated, a monster's hit and a failed save against its action among them. For
heroes that means as well:

- A hero that comes back from 0 Hit Points lies Prone, and stands up for half its Speed before it does anything else.
- A monk's Stunning Strike lasts "until the start of the monk's next turn", and a stunned creature keeps its Speed (it
  loses its turn all the same). A *successful* save still costs the target half its Speed and gives the next attack roll
  against it Advantage, whoever makes it, both until that same moment (since rules version 20). A creature that cannot be Stunned costs the
  monk no Focus Point, though by the text it might make the save and be slowed (a choice). A Speed that is halved in the middle of a walk
  shortens the next one and not this, like everything that slows a creature here.
- A hero that something holds attacks or casts from where it is held if it can, and else spends its action to break free.
- A hero that cannot regain Hit Points is not healed: the policy passes it over. The hour between two fights of a day is
  a rest like any other: what the fight did ends before it.
- A hero that cannot act helps nobody: a Paralyzed or Stunned ally beside the target gives no Sneak Attack, and the
  aura of a paladin in that state is out.
- A hero with "either an action or a Bonus Action, not both" keeps its action: it does not mark, move a mark or take
  Steady Aim, heal itself with a word or a touch, or Quicken a spell; a monk has no strikes beside its action, and a paladin does not smite (since rules version 16). Only an ally at 0 Hit Points is
  worth it, and costs the attack of a Haste as well. A hero whose action had no use asks for its touch, its word or its Rage once more (since rules version 7).

**Since rules version 7** ([monster-fidelity.md](monster-fidelity.md#traits-reactions-and-dying)) the monsters have traits and
reactions, and die at 0 Hit Points. For heroes that means as well:

- **Rage and Wild Shape cost the Bonus Action** the seed gives them ("You can enter it as a Bonus Action", "As a Bonus Action,
  you shape-shift into a Beast form"). A barbarian begins the first turn on which it can with it, before anything else: nothing
  else that a barbarian does with a Bonus Action competes with it. Before, both began by themselves at the start of the turn and
  cost nothing. (A druid began its first turn with a form as well, until it was played [by the text](#wild-shape).)
- **Both end when their owner is Incapacitated**: a Rage ("it ends early if you ... have the Incapacitated condition"; from
  level 15 only when it falls Unconscious) and a form, whose Temporary Hit Points stay. Each can be begun again while uses
  are left. A Rage does not last from one fight of a day to the next.
- **A spell or a weapon whose damage cannot hurt the target** counts nothing when the policy chooses, and a damage spell that
  would hurt nobody is not cast ([how a creature chooses](monster-fidelity.md#how-a-monster-chooses)). Nor is one that cannot
  reach the rakshasa, which spell attacks miss and which succeeds on every save against a spell: it is hurt with weapons, and
  with half a Fireball. That heroes know what a creature is immune to, from the first round on, is an
  [assumption](monster-fidelity.md#assumptions).
- Until rules version 22 the policy did not know that a dragon can choose to succeed on a save, or that a golem saves with
  Advantage: it assumed that half of all saves fail. Now it asks [the chance that this creature
  fails](monster-fidelity.md#the-chance-that-a-save-fails).

## What the policy deliberately does not do

- It does not heal anybody at two fifths of its Hit Points or more, top anybody up between fights, or use a larger
  slot for a larger heal.
- It does not weigh a bonus heal on itself against keeping the slot: below two fifths it heals.
- It does not walk to an ally for Lay on Hands.
- A healer walking to an ally does not turn back when an opportunity attack it accepted hurts it more than it
  expected; like any walk, it ends where it is stopped.
- When both its heals reach a conscious ally from where it stands, it does not weigh the word and its action
  against the touch: it casts the touch.
- It does not set out for an ally it cannot reach on a turn on which it healed somebody else.
- It does not choose whom a blessing covers beyond the creature it names: the engine fills the rest in roster order.
- A caster with no ally to cover does not cast Haste on itself (above). Nothing keeps it from a blessing on itself,
  which never beats its action in the libraries.
- Nobody finishes off the fallen.
- A caster never ends one concentration to start a better one, and never recasts a pattern on the creatures that
  saved while it holds the others.
- **Nobody shakes a creature out of a Hypnotic Pattern**, though its text lets somebody else do so with an action. It is
  built and taken out again, for heroes and monsters alike, until it is decided how hard the high levels are to be: see
  [what is left](monster-fidelity.md#what-is-left). The sleep of a brass dragon's breath an ally does end (since rules
  version 12).
- Whoever a monster has Charmed fights everybody else, and does nothing when there is nobody else. A creature turned to
  stone is out of the fight. Neither is something a policy works against.
- It does not hold a levelled spell back because a smite or a bonus heal might want the turn's slot later: the
  order of the steps decides (heal, then action; the smite takes what is left).
- It does not hold a smite for a critical hit, and does not upcast Hold Person at several creatures.
- A rogue does not weigh a better target it would have to walk to against the Advantage it has where it stands: it
  stays. It aims at long range too, where the aim only makes up for the distance. It does not hide or use the rest of
  Cunning Action, and it does not step away after its attack.
- Nobody steps away from an enemy before shooting: a lone ranger that is caught draws its shortsword and stays, though it could step
  back on nearly every such turn. Nor does an archer turn to the enemy beside it, for its blade, when it would rather attack another.
- A hero does not hold back to throw: whoever can walk up and strike does, though the enemy would have had to come to it.
- A hero does not walk a second time in a turn before it throws: one that was held and is freed by its own first attack throws the rest
  while Prone, and one whose walk an opportunity attack cut short throws though one more step would bring its blade to somebody.
- A ranger does not favour the creature it has marked: when it would rather attack another, it does, and leaves the die (from
  level 17 the Advantage too) unused. Nor does it move the mark between two attacks of a turn when the first dropped the creature: it
  moves it at the start of its next turn.
- A caster does not split the rays of a spell between two living targets to save what one ray too many would waste: they
  go on only when the target is down.
- A fighter does not favour the creature it has just missed for the Advantage that it has against it. Nor does anybody
  favour a creature that saved against a Stunning Strike for the Advantage on the next attack roll against it.
- A mark is not moved to a better target while its creature stands, and a ranger out of free uses marks no more. A mark
  is cast before the walk: one whose creature is more than 90 ft off when the turn begins is not cast that turn.
- Hex is weighed against the warlock's other spells of this moment, not against what the slot might do later in the fight
  or the day, though the spell lasts for hours. What it adds to the blasts is compared with the whole worth of the other spell, not
  with what that would add, so a warlock can leave Hex for a spell that it then does not cast either
  ([what that costs](scenarios.md#what-the-true-chance-of-a-save-changed)).
- Vicious Mockery is not kept for the enemy that is about to strike hardest: it goes at the creature the bard would damage.
- **A Reaction is not weighed.** Nobody keeps it for a harder blow, for an opportunity attack or for a later round; a wizard casts Shield while it has a
  slot, against a scratch as against a blow that would drop it, though the slot might have been a spell. A monk's Reaction does
  not send the attack on to another creature when nothing of it is left (Deflect Attacks, for a Focus Point): that is not built.
- **Nobody goes to stand in a paladin's aura**, or keeps to it, and no paladin goes to whoever has been frightened. A bard does not keep its Reaction for the save of a friend that has more to lose, and
  strikes at whoever walks away from it with the same Reaction.
- The Advantage on Strength *checks* that a Rage gives is not played: a held barbarian escapes no better for it.
- No policy knows what a target may still do about a hit or a save. An area is valued against a rogue as against anybody, and a blow at a monk as if nothing
  deflected it. What is done it sees: a Shield that is up, the slot it took, a Reaction that is spent.
- A caster keeps no slot back for a Shield: the Burning Hands that take its last slot of level 1 cost it no more for that.
- **Nobody holds a line.** What would let a tank keep monsters from the casters behind it was tried in prototypes, on the party libraries
  before rules version 15, and not built; the figures are what the mean win rate over the thirteen heroes lost or gained at levels
  3 / 5 / 11 / 17. Grappling an enemy instead of an attack (which neither a shield nor a greataxe leaves a hand
  for): −0.04 / −0.02 / 0.00 / 0.00. Shoving it Prone: −0.07 / −0.02 / 0.00 / −0.01. Interception and Protection in place of the
  Defense style, which are not in the seed: 0.00 / −0.01 / −0.04 / −0.01 and +0.01 / −0.01 / −0.04 / −0.01. A tank that stays beside the
  wizard and does not go to the enemy: −0.06 / −0.08 / −0.15 / −0.08. What makes a monster stay with the tank is that the tank
  is [worth hitting](#what-a-hit-adds).
- A hero whose member names no masteries has none ([it lies idle](#weapon-masteries)). A rogue that names the rapier and
  aims gets nothing from its Vex.
- After falling back on what reaches, a creature still closes in on what it had chosen, by the movement policy's
  rules, and may take an opportunity attack it can afford on the way.
- A druid takes no form for the Temporary Hit Points alone, for the Armor Class or the Speed, or to get nearer to somebody it cannot
  attack this turn, not even for a lion's Roar, which carries farther than its claws. It does not count the Advantage a lion has beside
  an ally (Pack Tactics) when it chooses. It has one form of the several it knows. A Frightened druid does not reckon with the ground it may not cross towards what it fears: now and then it takes the
  form and then gets at nobody (in fights of random monsters 6 of 5,899 forms did nothing on their first turn, some of them for this reason).
- No event of a fight's log says that a druid takes a form or leaves it: whoever reads the log sees its attacks change, and not where its
  Temporary Hit Points and its other Armor Class come from.
- Nobody plays what else a use of Wild Shape pays for: Land's Aid (damage and a heal in an area), Nature's Sanctuary, Wild Companion,
  and the slot and the use that Wild Resurgence exchanges. A form does not last from one fight of a day into the next, though by the
  text it lasts for hours.

## What changed in the numbers

The figures are in [scenarios.md](scenarios.md#what-the-libraries-measure-today).

**Help that arrives** (rules version 3) moved the heroes with a heal (the paladin, the cleric, the bard and the druid
alone) and every party, whose healer now arrives.

**One spell at a time** (rules version 4). Library mean win rates at levels 3 / 5 / 11 / 17, with 200 runs a solo
scenario and 40 a party scenario:

| | Before | After |
|---|---|---|
| Solo, mean of the twelve builds | 0.59 / 0.60 / 0.55 / 0.46 | 0.59 / 0.61 / 0.54 / 0.43 |
| Party, mean of the thirteen heroes | 0.63 / 0.82 / 0.74 / 0.46 | 0.68 / 0.84 / 0.73 / 0.49 |

- **Alone**, no fight of a build without spells moved. The wizard gains at levels 5 and 11 (0.63 to 0.66, 0.53 to
  0.59) and the warlock at level 5 (0.68 to 0.73): their turns no longer go to patterns that catch nobody. The
  sorcerer gains 0.02, 0.05, 0.01 and 0.03 at the four levels, nearly all of it from a second spell that is no longer
  thrown at the fallen. The bard falls from 0.29 to 0.10 at level 17 and the warlock by 0.07 and 0.08 at levels 11 and
  17: one monster can no longer be held and hit at once. The cleric loses 0.03 to 0.06 (one slot a turn), and the
  paladin 0.03 and 0.04 at levels 11 and 17 (a smite takes the Bonus Action that Lay on Hands also wants).
- **In a party** the level 3 figure rises mostly because a healer that spends one slot a turn has one left when the
  next ally falls, and for the rest because the wizard casts what reaches. At level 17 it rises because a pattern
  without a repeat save holds whoever is left alone; with the repeat save it would be 0.41. (What-if runs of the same
  fights.)

**Conditions** (rules version 5) moved every party, mostly by what lying Prone costs a hero that was healed off the
floor, and of the lone heroes only those of level 17, whom the remorhaz holds:
[scenarios.md](scenarios.md#what-conditions-changed) has the figures.

**The Attack action** (rules version 6; [scenarios.md](scenarios.md#what-the-attack-action-changed) has the libraries' side). The
same runs, against rules version 5:

| | Before | After |
|---|---|---|
| Solo, mean of the twelve builds | 0.60 / 0.61 / 0.54 / 0.40 | 0.60 / 0.65 / 0.59 / 0.43 |
| Party, mean of the thirteen heroes | 0.63 / 0.80 / 0.74 / 0.45 | 0.65 / 0.81 / 0.73 / 0.46 |

- **Alone**, the rogue wins 0.56 / 0.39 / 0.47 / 0.34 of its fights where it won 0.27 / 0.17 / 0.05 / 0.00: Steady Aim and
  its Sneak Attack. Whoever makes several attacks gains by those that are no longer lost: the monk 0.09, 0.14, 0.07 and
  0.04, the barbarian 0.10 and the fighter 0.08 at level 5. The ranger's mark moves, but it shoots beside an enemy more
  often than not: 0.50 / 0.68 / 0.52 / 0.41 where it was 0.55 / 0.67 / 0.50 / 0.34. The casters lose by the same rule,
  the cleric 0.03 to 0.09 and the bard 0.14 at level 3, where it lives by its crossbow.
- **In a party** the rogue gains most, as a hero (0.52 to 0.60 at level 3) and as a filler. The monsters gain too, since
  what is left of a routine goes to the next hero: with that rule for the heroes alone the party's mean would be 0.65 /
  0.82 / 0.77 / 0.47. That they draw a blade beside a hero costs a party 0.02 at level 3 and nothing above. (What-if runs of the
  same fights.)
- The lethargy after a Haste moves no mean by more than 0.002, and a Haste still pays: without it the party's mean at
  level 11 would be 0.72.

**A second weapon** (rules version 8) moved every hero that fights with weapons, and every party, whose tank and rogue no longer stand
behind the others with nothing to do: [scenarios.md](scenarios.md#what-the-second-weapon-changed) has the figures.

**Wild Shape by the text** (rules version 10) moved the druid and nobody else: alone it wins 0.04 less at level 3 and 0.12 to 0.17 less from
level 5 on, and its party 0.02 to 0.05 less from level 5 on, but 0.04 more at level 3: [scenarios.md](scenarios.md#what-wild-shape-changed).

**The chance to hit and the casters' spells** (rules version 14) moved the parties, for monsters now go for a party's casters: 0.16, 0.09, 0.13 and 0.06 less
at levels 3, 5, 11 and 17. Alone the warlock and the wizard gain, and the others hardly move:
[scenarios.md](scenarios.md#what-the-chance-to-hit-and-the-casters-spells-changed).

**Reactions and saves** (rules version 15) moved six classes alone, the monk by far the most (0.36 / 0.26 / 0.19 / 0.21 more at levels 3, 5, 11 and 17, nearly all
of it by Deflect Attacks), and every party with a wizard in it, for a Shield stops what the monsters now send at the casters: 0.10, 0.07, 0.10 and 0.03 more:
[scenarios.md](scenarios.md#what-the-heroes-reactions-and-saves-changed).

**What a hit adds** (rules version 16) moved the barbarian and the paladin: alone the barbarian wins 0.13 / 0.09 / 0.14 / 0.13 more at levels 3, 5, 11 and 17, and the paladin
0.10 and 0.07 more from level 11 on; and monsters stay with them in a party, which wins 0.14 more behind a paladin at level 11 and 0.10 more behind a barbarian at level 17. A
level 3 party with a rogue in it loses 0.02 to 0.04: [scenarios.md](scenarios.md#what-the-tanks-damage-changed).

**Going for the wizard** (rules version 17) moved the parties from level 11 on, 0.10 and 0.06 less, for monsters now attack whoever deals the most, and nobody answers it yet. A party behind
a barbarian or a paladin loses little. The Speeds that came with it cost a monk's party 0.08 at level 5, where it is beside the enemy before the others are; alone nobody wins or loses
more than 0.02: [scenarios.md](scenarios.md#what-going-for-the-wizard-changed).

**The dragons' spells** (rules version 18) hardly moved the libraries: 0.6 % of the party fights of level 17 have another winner, and fewer at the other levels.
The barbarian alone loses a fight by them, for it runs from a white dragon's Fear: its party of three wins 0.86 of the fights with that dragon and four shield
guardians, for 0.98 before. A single adult or ancient dragon is harder than it was, most of all a red, a silver, a blue or a black one:
[scenarios.md](scenarios.md#what-the-dragons-spells-changed).

**What meets fear, charm and poison** (rules version 19) decided no fight of a hero alone: at level 17 a druid is not poisoned by a hezrou any more and a monk rids itself of that,
and each wins as often as before. Of the parties' fights in the libraries a few with a white dragon in them have another winner, and now and then a monk's with an iron golem and four bone devils (10 of 2,000; that fight went with library version 3). The barbarian has
its fight back: with four shield guardians beside the dragon its party of three wins 0.96 of the time, for 0.86 before. The other parties hardly move. Among single monsters against four heroes the dragons that cast Fear are the ones that get
easier. Two adult white dragons at level 17 lose 0.81 of the fights, for 0.78 before, and against a barbarian's party 0.95 for 0.57: [scenarios.md](scenarios.md#what-meets-fear-charm-and-poison-changed).

**What the small class rules changed** (rules version 20): the parties of the libraries gain about a point at most, a fighter alone at level 17 a little more than the others, and
many fights run differently because a champion and a barbarian now often act earlier:
[scenarios.md](scenarios.md#what-the-small-class-rules-changed).

**What friends in areas changed** (rules version 21): at level 3 a lone wizard, sorcerer or warlock wins 0.16 to 0.21 less of its
fights, for Burning Hands is a cone now, and the mean of the parties there falls by 0.06; above level 3 the library means hardly
move: [scenarios.md](scenarios.md#what-friends-in-areas-changed).

**A paladin's party loses 0.05 against those two white dragons** (it wins 0.66 of 2,400 fights, for 0.71 before), though its aura does what it should: against dragons that
know nothing of the aura it wins 0.73. Where Fear finds nobody to scare, the dragon attacks with its legendary actions instead, and at level 17 that is the better choice in any case: against dragons
without the spell the same party wins 0.57. So since rules version 18 the policy of the monsters takes a legendary Fear for more than it is worth at that level, and an aura that takes the choice away helps the dragon. (It
reckoned with every save failing half of the time.) At level 11 Fear is worth its cost.

**What the true chance of a save changed** (rules version 22): the means of the libraries hardly move, and no level leaves its
bands. Against single legendary creatures Legendary Resistance is no longer thrown at: two adult white dragons at level 17 now
lose to a paladin's party 0.86 of the fights, with Fear or without it (6,000 fights each; 0.72 and 0.64 before), and at level 11 a
single adult black dragon still does better with its Fear (heroes win 0.81, and 0.89 against it without):
[scenarios.md](scenarios.md#what-the-true-chance-of-a-save-changed).
