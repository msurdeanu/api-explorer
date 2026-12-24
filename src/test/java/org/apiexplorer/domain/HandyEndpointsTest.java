package org.apiexplorer.domain;

import org.junit.jupiter.api.Test;

import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class HandyEndpointsTest {

    @Test
    void keepsTheLastOnesSent() {
        var endpoints = HandyEndpoints.NONE;
        for (final var number : IntStream.rangeClosed(1, 10).toArray()) {
            endpoints = endpoints.withRecent("GET /" + number);
        }

        assertThat(endpoints.recent()).containsExactly("GET /10", "GET /9", "GET /8", "GET /7", "GET /6", "GET /5", "GET /4", "GET /3");
        assertThat(endpoints.withRecent("GET /5").recent())
            .containsExactly("GET /5", "GET /10", "GET /9", "GET /8", "GET /7", "GET /6", "GET /4", "GET /3");
    }

    @Test
    void doesNotHaveAFavoriteAmongTheRecentOnes() {
        final var endpoints = HandyEndpoints.NONE.withRecent("GET /a").withRecent("GET /b").withFavorite("GET /a");

        assertThat(endpoints.favorites()).containsExactly("GET /a");
        assertThat(endpoints.recent()).containsExactly("GET /b");
        assertThat(endpoints.withRecent("GET /a")).isEqualTo(endpoints);
        assertThat(endpoints.withFavorite("GET /a")).isEqualTo(endpoints);
    }

    @Test
    void keepsTheOrderOfTheFavorites() {
        final var endpoints = HandyEndpoints.NONE.withFavorite("GET /b").withFavorite("GET /a").withFavorite("GET /c");

        assertThat(endpoints.withoutFavorite("GET /a").favorites()).containsExactly("GET /b", "GET /c");
    }

}
