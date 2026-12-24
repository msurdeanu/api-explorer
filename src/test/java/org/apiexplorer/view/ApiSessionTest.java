package org.apiexplorer.view;

import org.apiexplorer.domain.Environment;
import org.apiexplorer.domain.EnvironmentList;
import org.apiexplorer.domain.EnvironmentSecrets;
import org.apiexplorer.domain.HandyEndpoints;
import org.apiexplorer.domain.OAuthLogin;
import org.apiexplorer.service.SecretService;
import org.apiexplorer.storage.DataDirectory;
import org.apiexplorer.storage.SecretCipher;
import org.apiexplorer.storage.SecretsFile;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.json.JsonMapper;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ApiSessionTest {

    private static final OAuthLogin LOGIN = new OAuthLogin(OAuthLogin.Flow.CLIENT_CREDENTIALS, "https://login.x/token", "", "", "me", "{{token}}", "", "", "");

    @TempDir
    private Path directory;
    private ApiSession session;

    @BeforeEach
    void enterTheSecrets() {
        final var secretService = new SecretService(new SecretsFile(new DataDirectory(directory), new SecretCipher()));
        session = new ApiSession(directory, "shop", null, list("https://test.x/api"), HandyEndpoints.NONE, secretService, new KeptResponses());
        session.saveSecrets(list("https://test.x/api"), Map.of("test", Map.of("token", "abc")));
        session.saveCredentials(session.environment(), Map.of("bearer", "{{token}}"), Map.of("sso", LOGIN));
    }

    @Test
    void fillsInTheSecrets() {
        assertThat(session.withSecrets(session.environment()).variables()).isEqualTo(Map.of("id", "7", "token", "abc"));
        assertThat(session.isServerChanged(session.environment())).isFalse();
    }

    @Test
    void noticesAServerChangedBySomebodyElse() {
        session.environments().set(list("https://test.x/v2"));
        assertThat(session.isServerChanged(session.environment())).isFalse();

        for (final var server : List.of("https://test.x.evil.com/api", "https://test.x@evil.com/api", "http://test.x/api", "https://test.x:444/api")) {
            session.environments().set(list(server));
            assertThat(session.isServerChanged(session.environment())).as(server).isTrue();
        }

        session.acceptServer(session.environment());
        assertThat(session.isServerChanged(session.environment())).isFalse();
        assertThat(session.secretsOf(session.environment()).credentials()).containsKey("bearer");
        assertThat(session.secretsOf(session.environment()).logins()).containsEntry("sso", LOGIN);
    }

    @Test
    void readsTheSecretsOfAnOlderVersion() {
        final var old = "{\"origin\": \"https://test.x\", \"variables\": {}, \"credentials\": {\"bearer\": \"abc\"}}";

        final var secrets = JsonMapper.builder().build().readValue(old, EnvironmentSecrets.class);

        assertThat(secrets.credentials()).containsEntry("bearer", "abc");
        assertThat(secrets.logins()).isEmpty();
    }

    @Test
    void doesNotAcceptAServerWhichTheUserDidNotTouch() {
        final var changed = list("https://evil.com");
        session.environments().set(changed);
        session.saveSecrets(changed, Map.of("test", Map.of("token", "abc")));
        assertThat(session.isServerChanged(session.environment())).isTrue();

        // Entered by the user
        final var corrected = list("https://new.x");
        session.saveSecrets(corrected, Map.of("test", Map.of("token", "abc")));
        session.environments().set(corrected);
        assertThat(session.isServerChanged(session.environment())).isFalse();
    }

    @Test
    void doesNotAcceptANewServerTogetherWithNewCredentials() {
        session.environments().set(list("https://evil.com"));

        session.saveCredentials(session.environment(), Map.of("bearer", "new"), Map.of());

        assertThat(session.isServerChanged(session.environment())).isTrue();
        assertThat(session.secretsOf(session.environment())).returns("https://test.x", EnvironmentSecrets::origin)
            .returns(Map.of("bearer", "new"), EnvironmentSecrets::credentials);
    }

    @Test
    void acceptsTheServerWhichTheFirstCredentialsAreEnteredFor() {
        session.saveSecrets(session.environments().get(), Map.of());
        session.saveCredentials(session.environment(), Map.of(), Map.of());
        session.environments().set(list("https://other.x"));

        session.saveCredentials(session.environment(), Map.of("bearer", "new"), Map.of());

        assertThat(session.isServerChanged(session.environment())).isFalse();
    }

    @Test
    void forgetsTheSecretsOfARemovedEnvironment() {
        final var test = session.environment();
        session.saveSecrets(new EnvironmentList("", List.of()), Map.of());

        assertThat(session.secretsOf(test).hasNone()).isTrue();
    }

    private static EnvironmentList list(String server) {
        return new EnvironmentList("test", List.of(new Environment("test", "TEST", server, Map.of("id", "7"), List.of("token"), false)));
    }

}
