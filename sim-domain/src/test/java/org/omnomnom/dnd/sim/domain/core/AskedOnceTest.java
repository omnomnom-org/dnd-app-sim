package org.omnomnom.dnd.sim.domain.core;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class AskedOnceTest {

    private record Thing(int number) {}

    private final List<Thing> asked = new ArrayList<>();

    private final AskedOnce<Thing> twice = new AskedOnce<>(thing -> {
        asked.add(thing);
        return 2.0 * thing.number();
    });

    @Test
    void asksOnceForEachThingAndRemembersEveryAnswer() {
        // More things than it makes room for at the start, so that it has to make more.
        List<Thing> things = IntStream.range(0, 20).mapToObj(Thing::new).toList();

        List<Double> first = things.stream().map(twice::applyAsDouble).toList();
        List<Double> again = things.stream().map(twice::applyAsDouble).toList();

        assertThat(again).isEqualTo(first).containsExactlyElementsOf(things.stream().map(t -> 2.0 * t.number()).toList());
        assertThat(asked).containsExactlyElementsOf(things);
    }

    @Test
    void tellsThingsApartByWhatTheyAreAndNotByWhatTheyEqual() {
        Thing one = new Thing(3);
        Thing other = new Thing(3);

        twice.applyAsDouble(one);
        twice.applyAsDouble(other);
        twice.applyAsDouble(one);

        assertThat(asked).hasSize(2).satisfiesExactly(t -> assertThat(t).isSameAs(one), t -> assertThat(t).isSameAs(other));
    }
}
