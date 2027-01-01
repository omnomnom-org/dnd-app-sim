package org.omnomnom.dnd.sim.application.encounter;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.omnomnom.dnd.sim.domain.core.Condition;

/**
 * Puts what one fight tells into deeds, one for each use, and lists them in the turn in which they began. A deed can be
 * under way in several pieces (what a monster's spell bursts into, the swing that goes on by Cleave), and it is told of
 * after its pieces have begun: it stays open until both have happened. Use one per fight.
 */
final class ToldDeeds {

    /** What a heal goes under until the use that it came of is told; one that no use follows keeps it. */
    static final String UNHEALED = "Other healing";

    /** One deed while it is being put together. */
    static final class Note {
        private final String by;
        private final String name;
        /** It began after the turn it is listed in was over. */
        private final boolean late;
        private final List<ToldFight.Hit> hits = new ArrayList<>(1);
        private final List<ToldFight.Healed> healed = new ArrayList<>(0);
        private final List<ToldFight.Hold> conditions = new ArrayList<>(0);
        /** Where among the hits the save of a creature stands that its damage has yet to be put to. */
        private final Map<String, Integer> saves = new HashMap<>(0);
        private boolean reaction;
        private boolean told;
        private boolean begun;
        private int pieces;

        private Note(String by, String name, boolean late) {
            this.by = by;
            this.name = name;
            this.late = late;
        }

        private boolean is(String who, String deed) {
            return by.equals(who) && name.equals(deed);
        }

        /** Whether there is anything to say of it: a use that the fight told of, or something that it did. */
        boolean tells() {
            return told || !hits.isEmpty() || !healed.isEmpty() || !conditions.isEmpty();
        }

        /** @param ownTurn whether the turn it is listed in is one that its creature acted in */
        ToldFight.Deed told(boolean ownTurn) {
            return new ToldFight.Deed(by, name, told, !ownTurn || late || reaction,
                    List.copyOf(hits), List.copyOf(healed), List.copyOf(conditions));
        }

        String by() {
            return by;
        }
    }

    /** The deeds that are not both over and told of. */
    private final List<Note> open = new ArrayList<>();
    /** The pieces under way, the latest first. */
    private final Deque<Note> underWay = new ArrayDeque<>();
    /** Who has spent a Reaction that no deed has come for yet. */
    private final Set<String> reacting = new HashSet<>(0);
    /** Where the deeds of the turn under way go; what comes before the first turn waits for it here. */
    private List<Note> turn = new ArrayList<>();
    private boolean first = true;
    private boolean late;
    /** A deed that was told of before it was over, as the second swing of a Cleave tells of the whole. */
    private Note toldEarly;
    /** Where the last lot of damage stands: the deed, and the place among its hits. */
    private Note struck;
    private int struckAt;

    /** The turn whose deeds go into {@code list} is ahead: what is open is over. */
    void into(List<Note> list) {
        if (first) {
            list.addAll(turn);
            first = false;
        }
        turn = list;
        late = false;
        open.clear();
        toldEarly = null;
        reacting.clear();
    }

    /** The next deed of {@code who} that begins or is used is done with its Reaction. */
    void reacted(String who) {
        reacting.add(who);
    }

    /** The creature of the turn has done what it does: what begins from here on is no deed of its turn. */
    void turnOver() {
        late = true;
    }

    void begins(String by, String name) {
        boolean reaction = reacting.remove(by);
        // A Reaction is a deed of its own, whatever else of the name is open.
        Note note = reaction ? null : find(by, name);
        if (note == null && !reaction) {
            note = toldBeforeItBegan(by, name);
        }
        if (note == null) {
            note = start(by, name);
        }
        note.reaction |= reaction;
        note.begun = true;
        note.pieces++;
        underWay.push(note);
    }

    void ends() {
        Note note = underWay.pop();
        note.pieces--;
        if (note.pieces == 0 && note.told) {
            open.remove(note);
            toldEarly = note;
        }
    }

    /** The fight has told of a use: an attack roll counted, a casting or a use of an ability logged. */
    void used(String by, String name, boolean reaction) {
        boolean spent = reacting.remove(by);
        Note note = spent ? null : find(by, name);
        if (note == null) {
            if (!spent && toldEarly != null && toldEarly.is(by, name)) {
                toldEarly = null;
                return;
            }
            Note loose = looseHealOf(by);
            note = start(by, name);
            if (loose != null) {
                note.healed.addAll(loose.healed);
                turn.remove(loose);
                open.remove(loose);
            }
        }
        note.told = true;
        note.reaction |= spent || reaction;
        if (note.pieces == 0) {
            open.remove(note);
        }
    }

    /** What could still be told of {@code by}'s {@code name} is no use of it: a use that follows is a deed of its own. */
    void over(String by, String name) {
        open.removeIf(note -> note.pieces == 0 && note.is(by, name));
    }

    void missed(String by, String on) {
        of(by, StoryWatch.UNNAMED).hits.add(new ToldFight.Hit(on, 0, false, false, true, false));
    }

    void saved(String by, String on) {
        Note note = of(by, StoryWatch.UNNAMED);
        note.saves.put(on, note.hits.size());
        note.hits.add(new ToldFight.Hit(on, 0, false, false, false, true));
    }

    void hurt(String source, String target, int lost, boolean toZero, boolean died) {
        Note note = of(source, StoryWatch.UNNAMED);
        Integer saved = note.saves.remove(target);
        ToldFight.Hit hit = new ToldFight.Hit(target, lost, toZero, died, false, saved != null);
        struck = note;
        if (saved == null) {
            struckAt = note.hits.size();
            note.hits.add(hit);
        } else {
            struckAt = saved;
            note.hits.set(struckAt, hit);
        }
    }

    /** The last lot of damage has cost its target a death saving throw; the log says so after each. */
    void failedSave() {
        struck.hits.set(struckAt, struck.hits.get(struckAt).withAFailedSave());
    }

    void healed(String healer, String target, int amount, boolean wasDown) {
        of(healer, UNHEALED).healed.add(new ToldFight.Healed(target, amount, wasDown));
    }

    void restored(String who, String cause, int amount, boolean wasDown) {
        happened(who, cause).healed.add(new ToldFight.Healed(who, amount, wasDown));
    }

    /**
     * A condition is part of the deed under way if that is its giver's, and else goes by what the log names as its cause. One
     * that a creature puts on itself outside a deed of its own, as one lying at 0 Hit Points, is nobody's deed.
     */
    void held(String by, String on, Condition what, String cause) {
        Note note = underWay.peek();
        if (note == null || !note.by.equals(by)) {
            if (by.equals(on)) {
                return;
            }
            note = happened(by, cause);
        }
        note.conditions.add(new ToldFight.Hold(on, what));
    }

    /** What only comes about goes by its cause, in a deed that no use that follows is taken for. */
    private Note happened(String by, String cause) {
        if (!turn.isEmpty() && turn.getLast().is(by, cause)) {
            return turn.getLast();
        }
        Note note = start(by, cause);
        open.remove(note);
        return note;
    }

    /** The deed under way if it is {@code by}'s, else the last of the turn if it goes by {@code otherwise}, else a new one. */
    private Note of(String by, String otherwise) {
        Note note = underWay.peek();
        if (note != null && note.by.equals(by)) {
            return note;
        }
        if (!turn.isEmpty()) {
            Note last = turn.getLast();
            if (last.is(by, otherwise)) {
                return last;
            }
        }
        return start(by, otherwise);
    }

    /** What goes off at a death is told of first and resolved after: that is one use, the last of the turn and still empty. */
    private Note toldBeforeItBegan(String by, String name) {
        if (turn.isEmpty()) {
            return null;
        }
        Note last = turn.getLast();
        boolean waiting = last.is(by, name) && last.told && !last.begun && last.healed.isEmpty();
        if (waiting) {
            open.add(last);
        }
        return waiting ? last : null;
    }

    private Note looseHealOf(String by) {
        if (turn.isEmpty()) {
            return null;
        }
        Note last = turn.getLast();
        return last.is(by, UNHEALED) ? last : null;
    }

    private Note start(String by, String name) {
        Note note = new Note(by, name, late);
        turn.add(note);
        open.add(note);
        return note;
    }

    /** The one of this name that was opened last: a Reaction opens one beside what is open already. */
    private Note find(String by, String name) {
        for (Note note : open.reversed()) {
            if (note.is(by, name)) {
                return note;
            }
        }
        return null;
    }
}
