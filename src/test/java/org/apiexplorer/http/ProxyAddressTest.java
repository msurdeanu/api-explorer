package org.apiexplorer.http;

import org.apiexplorer.domain.ApiException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ProxyAddressTest {

    @ParameterizedTest
    @CsvSource({
        "localhost:3128, http://localhost:3128",
        "' HTTP://Proxy.Company.com:8080/ ', http://proxy.company.com:8080",
        "10.0.0.1:80, http://10.0.0.1:80"
    })
    void readsAnAddress(String input, String saved) {
        final var address = ProxyAddress.parse(input);

        assertThat(address).hasToString(saved);
        assertThat(ProxyAddress.parse(saved)).isEqualTo(address);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "proxy.company.com", "socks5://proxy:1080", "proxy:99999", "http://me:secret@proxy:8080", "proxy:80/path"})
    void refusesWhatIsNotAnAddress(String input) {
        assertThatThrownBy(() -> ProxyAddress.parse(input)).isInstanceOf(ApiException.class);
    }

    @Test
    void doesNotRepeatAPassword() {
        assertThatThrownBy(() -> ProxyAddress.parse("http://me:secret@proxy:8080")).hasMessageNotContaining("secret");
    }

}
