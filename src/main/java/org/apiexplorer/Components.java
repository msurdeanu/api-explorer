package org.apiexplorer;

import org.apiexplorer.http.BrowserLogin;
import org.apiexplorer.http.HttpClients;
import org.apiexplorer.http.HttpExecutor;
import org.apiexplorer.http.OAuthTokens;
import org.apiexplorer.openapi.DocumentLoader;
import org.apiexplorer.openapi.OpenApiParser;
import org.apiexplorer.service.ApiService;
import org.apiexplorer.service.FirstWorkspace;
import org.apiexplorer.service.SecretService;
import org.apiexplorer.service.SettingService;
import org.apiexplorer.service.WorkspaceService;
import org.apiexplorer.storage.DataDirectory;
import org.apiexplorer.storage.EnvironmentFile;
import org.apiexplorer.storage.OldSettingsFile;
import org.apiexplorer.storage.SecretCipher;
import org.apiexplorer.storage.SecretsFile;
import org.apiexplorer.storage.SettingsFile;
import org.apiexplorer.storage.WorkspaceArchive;
import org.apiexplorer.storage.WorkspaceFiles;
import org.apiexplorer.storage.WorkspaceListFile;
import org.apiexplorer.view.EndpointTree;
import org.apiexplorer.view.MainView;
import org.apiexplorer.view.SettingsButton;
import org.apiexplorer.view.ThemeManager;
import org.apiexplorer.view.WorkspaceBar;

import java.nio.file.Path;

/**
 * Creates the parts of the application and gives each of them the others it needs. The services may be created on any
 * thread, but JavaFX wants the views created on its own.
 */
class Components {

    private final SettingService settingService;
    private final SecretService secretService;
    private final HttpExecutor httpExecutor;
    private final OAuthTokens tokens;
    private final ApiService apiService;
    private final WorkspaceService workspaceService;

    Components(Path directory) {
        final var data = new DataDirectory(directory);
        final var files = new WorkspaceFiles();
        settingService = new SettingService(new SettingsFile(data));
        secretService = new SecretService(new SecretsFile(data, new SecretCipher()));

        final var clients = new HttpClients(settingService);
        final var documentLoader = new DocumentLoader(clients, new OpenApiParser());
        httpExecutor = new HttpExecutor(clients);
        tokens = new OAuthTokens(httpExecutor, new BrowserLogin());
        apiService = new ApiService(documentLoader, files, secretService);

        final var firstWorkspace = new FirstWorkspace(files, new EnvironmentFile(data), new OldSettingsFile(data), documentLoader);
        workspaceService = new WorkspaceService(files, new WorkspaceListFile(data), new WorkspaceArchive(files), firstWorkspace,
            secretService, data);
    }

    /**
     * Creates the content of the window, on the thread of JavaFX, after the saved theme is applied.
     */
    MainView createMainView(String version) {
        final var themeManager = new ThemeManager(settingService);
        themeManager.applySaved();
        return new MainView(httpExecutor, tokens, settingService, new EndpointTree(),
            new WorkspaceBar(workspaceService, apiService, secretService), new SettingsButton(settingService, themeManager), version);
    }

}
