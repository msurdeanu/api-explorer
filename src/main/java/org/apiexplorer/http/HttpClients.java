package org.apiexplorer.http;

import lombok.RequiredArgsConstructor;
import org.apiexplorer.domain.SettingKey;
import org.apiexplorer.service.SettingService;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLEngine;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509ExtendedTrustManager;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.ProxySelector;
import java.net.Socket;
import java.net.SocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.security.GeneralSecurityException;
import java.security.cert.X509Certificate;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The HTTP clients for the current settings of the network.
 */
@RequiredArgsConstructor
public class HttpClients {

    private final SettingService settingService;
    private final Map<Options, HttpClient> clients = new ConcurrentHashMap<>();

    /**
     * A client which shows a redirect as it is, instead of following it.
     */
    public HttpClient forRequests() {
        return find(HttpClient.Redirect.NEVER);
    }

    public HttpClient forDocuments() {
        return find(HttpClient.Redirect.NORMAL);
    }

    private HttpClient find(HttpClient.Redirect redirect) {
        final var trustAll = settingService.isOn(SettingKey.TRUST_ALL_CERTIFICATES);
        return clients.computeIfAbsent(new Options(redirect, settingService.get(SettingKey.PROXY), trustAll), HttpClients::create);
    }

    private static HttpClient create(Options options) {
        final var builder = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(options.redirect())
            // Without TLS, asking for the version 2 adds upgrade headers which some development servers refuse
            .version(HttpClient.Version.HTTP_1_1);
        if (options.proxy().isBlank()) {
            builder.proxy(ProxySelector.getDefault());
        } else {
            final var address = ProxyAddress.parse(options.proxy());
            builder.proxy(new RemoteOnlyProxy(new Proxy(Proxy.Type.HTTP, new InetSocketAddress(address.host(), address.port()))));
        }
        if (options.trustAll()) {
            builder.sslContext(createTrustingContext());
        }
        return builder.build();
    }

    private static SSLContext createTrustingContext() {
        try {
            final var context = SSLContext.getInstance("TLS");
            context.init(null, new TrustManager[] {new TrustEverything()}, null);
            return context;
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("TLS is not available", exception);
        }
    }

    private record Options(HttpClient.Redirect redirect, String proxy, boolean trustAll) {
    }

    /**
     * Reaches the servers on this computer directly.
     */
    private static final class RemoteOnlyProxy extends ProxySelector {

        private static final Set<String> LOCAL = Set.of("localhost", "127.0.0.1", "[::1]");

        private final Proxy proxy;

        private RemoteOnlyProxy(Proxy proxy) {
            this.proxy = proxy;
        }

        @Override
        public List<Proxy> select(URI uri) {
            return List.of(LOCAL.contains(uri.getHost()) ? Proxy.NO_PROXY : proxy);
        }

        @Override
        public void connectFailed(URI uri, SocketAddress address, IOException exception) {
            // The request itself reports it
        }

    }

    /**
     * Used only when the user asks for it, for test servers with their own certificates. The extended class also skips
     * the check of the host name.
     */
    private static final class TrustEverything extends X509ExtendedTrustManager {

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType) {
            // Everything is trusted
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, Socket socket) {
            // Everything is trusted
        }

        @Override
        public void checkClientTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
            // Everything is trusted
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType) {
            // Everything is trusted
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, Socket socket) {
            // Everything is trusted
        }

        @Override
        public void checkServerTrusted(X509Certificate[] chain, String authType, SSLEngine engine) {
            // Everything is trusted
        }

        @Override
        public X509Certificate[] getAcceptedIssuers() {
            return new X509Certificate[0];
        }

    }

}
