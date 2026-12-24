# Hero play: how a creature uses its turn

[hero-builds.md](hero-builds.md) says what a hero is built from. This page says what it then does with a turn: the
steps of the shared turn policy (`TacticalPolicy`, `domain.ai`), the rules of the engine those steps rest on, where
each rule comes from, and what the policy deliberately does not do. Monsters are played by the same policy; what is
theirs alone is in [monster-fidelity.md](monster-fidelity.md), and how every creature walks is there too
("How the policy moves").

The page grows with the work on hero play. So far it holds the first package, **help that arrives**: healing,
Lay on Hands, and a creature as the target of its own help.

## The steps of a turn

One policy plays every creature, so that two builds are compared by what they are and not by who played them better.
On its turn a creature goes through these steps in order; most do nothing for most creatures.

| Step | What it decides | Costs |
|---|---|---|
| Lay on Hands | whether the paladin heals somebody it can touch, itself included | Bonus Action, the pool |
| Heal | whether a heal spell is cast, on whom, and whether the caster walks to deliver it | Bonus Action or action, a slot |
| Targets | whom the creature would rather damage, and whom it would rather hold | nothing |
| Buff | whether a buff is cast in place of what the action would otherwise do | action, a slot |
| Mark | whether Hunter's Mark is placed | Bonus Action, a use |
| Action | a spell, a weapon or routine, or a monster's save action; it closes in for it or Dashes | action |
| Quickened cantrip | a sorcerer's second spell of the turn | Bonus Action, Sorcery Points |
| Bonus save action | a monster's save action that costs a Bonus Action | Bonus Action |

A turn whose action went to a heal or a buff ends there.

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
  that slot and the caster's modifier) is at least what the enemies are expected to deal in a round, which is the
  sum, over the conscious enemies that can act, of the damage of a full Attack action at the policy's assumed
  chance to hit. Otherwise it does not heal itself.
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
spell, whichever it would use. Only a buff worth more is cast. The three rounds are the simulator's assumption.

The value counts every creature the buff could cover, the caster included when it attacks, in range yet or not.
With an ally to cover in range, or with no ally at all, the buff is cast from where the caster stands. With allies
to cover and none in range, the caster walks to the strongest first and casts only if that brought one into range:
it does not spend the spell on itself alone when it has allies.

**A hero on its own is weighed the same way, and may buff itself.** There is no rule against it; the worth of the
action decides.

- **Bless does not pass.** About an eighth more damage over three rounds, less the slot, is worth less than the
  swing it costs. That is measured, not left out: when the rule was chosen, on a throwaway copy of the engine, a
  lone paladin made to cast Bless on itself whenever the spell had any value won 0.13, 0.16, 0.03 and 0.03 fewer of
  its fights at levels 3, 5, 11 and 17 than one that never did: the first turn is a quarter of a lone hero's fight.
  No lone hero of the libraries casts Bless.
- **Haste can pass**, and a caster then casts it on itself: a legal and natural play (the seed's Haste: "Choose a
  willing creature that you can see within range"). An attack more each round is worth half the creature's Attack
  action, and +2 Armor Class 1: over three rounds and less 4.5 for the level 3 slot, that beats the turn given up
  for any caster whose weapon is the best use of its action. Of the reference builds only the bard is one: alone it
  casts Haste on itself in about a quarter of its fights at level 11 and a fifth at level 17 (577 and 447 times in
  2,400 fights each). It neither helps nor hurts: over 4,800 fights at each level the lone bard wins 0.204 with it
  and 0.205 when lone casters are forbidden to buff, and 0.287 either way.

### The fallen in an area

An area spell that deals damage and an area save action (a cone, a line, a sphere, an emanation) also hurt the
opponents that lie in them at 0 Hit Points:

- such a creature **fails a Strength or Dexterity save without rolling** (the seed, Unconscious: "You automatically
  fail Strength and Dexterity saving throws.") and rolls any other save;
- the damage is a failed death save, and death when it equals the creature's Hit Point maximum;
- **the log says so**: a `DeathSave` event with the cause `damage` and no roll for each failure, before the `Death`
  if it kills, so that a reader of the log can count a creature's failures ([api/README.md](api/README.md));
- it removes no Hit Points, so it is **not part of the damage the event reports** (the offense objective sums that)
  and the creature is not among the event's targets;
- **nothing is aimed at the fallen**: the lists the policies plan with hold conscious creatures only, so no aim
  moves because somebody lies there, and nothing is ever used on the fallen alone. A creature the area itself drops
  is not hit a second time.

Control spells and effects with a single target leave the fallen alone, and nobody attacks a creature at 0 Hit
Points on purpose: the engine refuses the attack.

## Rules that are not in the seed

The seed has the spells, the class features and the conditions. It does not have the general rules of combat and
spellcasting. Of the rules on this page one rests on a general rule the seed lacks: **what damage does to a creature
at 0 Hit Points** (a failed death save, two on a critical hit, death when the damage equals the Hit Point maximum).
The engine has played it since before this work, for single attacks; this package only lets areas reach such a
creature.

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
- It has no rule about a lone caster's buffs: Bless on oneself alone never beats the action, Haste sometimes does
  and is then cast (above).
- Nobody finishes off the fallen.

## What changed in the numbers

Rules version 3. The figures are in [scenarios.md](scenarios.md#what-the-libraries-measure-today); the heroes that
moved are those with a heal: the paladin, the cleric, the bard and the druid alone, and every party, whose healer now
arrives.
