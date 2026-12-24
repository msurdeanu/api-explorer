package org.apiexplorer.view;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;

import static org.assertj.core.api.Assertions.assertThat;

class KeptResponsesTest {

    @Test
    void releasesTheOldestWhenThereIsNoMoreRoom() {
        final var released = new ArrayList<String>();
        final var responses = new KeptResponses();

        responses.keep("first", 40, 100, () -> false, () -> released.add("first"));
        responses.keep("second", 40, 100, () -> false, () -> released.add("second"));
        responses.keep("first", 50, 100, () -> false, () -> released.add("first again"));
        assertThat(released).isEmpty();

        responses.keep("third", 40, 100, () -> false, () -> released.add("third"));
        assertThat(released).containsExactly("second");

        responses.keep("huge", 1000, 100, () -> false, () -> released.add("huge"));
        assertThat(released).containsExactly("second", "first again", "third");
    }

    @Test
    void keepsOnlyTheLastOneWithoutALimit() {
        final var released = new ArrayList<String>();
        final var responses = new KeptResponses();

        responses.keep("first", 1, 0, () -> false, () -> released.add("first"));
        responses.keep("second", 1, 0, () -> false, () -> released.add("second"));

        assertThat(released).containsExactly("first");
    }

    @Test
    void doesNotReleaseWhatIsSeen() {
        final var released = new ArrayList<String>();
        final var responses = new KeptResponses();

        responses.keep("first", 80, 100, () -> true, () -> released.add("first"));
        responses.keep("second", 80, 100, () -> false, () -> released.add("second"));
        assertThat(released).isEmpty();

        responses.keep("third", 10, 100, () -> false, () -> released.add("third"));
        assertThat(released).containsExactly("second");
    }

    @Test
    void doesNotReleaseWhatIsForgotten() {
        final var released = new ArrayList<String>();
        final var responses = new KeptResponses();

        responses.keep("first", 80, 100, () -> false, () -> released.add("first"));
        responses.forget("first");
        responses.keep("second", 80, 100, () -> false, () -> released.add("second"));

        assertThat(released).isEmpty();
    }

}
