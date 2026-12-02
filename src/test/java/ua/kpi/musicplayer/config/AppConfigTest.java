package ua.kpi.musicplayer.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;

class AppConfigTest {

    @TempDir
    Path tempDir;

    @Test
    void commandLineOverridesPropertiesFile() throws Exception {
        Path file = tempDir.resolve("application.properties");
        Files.writeString(file,
                "server.url=http://from-file:8080\nserver.port=8080\n");

        AppConfig config = AppConfig.load(new String[]{
                "--config", file.toString(),
                "--server.url", "http://from-cli:9090"
        });

        assertEquals("http://from-cli:9090", config.serverUrl());
    }

    @Test
    void portArgumentBuildsLocalServerUrl() {
        Path missing = tempDir.resolve("missing.properties");

        AppConfig config = AppConfig.load(new String[]{
                "--config", missing.toString(),
                "--port", "9091"
        });

        assertEquals("http://localhost:9091", config.serverUrl());
        assertEquals(9091, config.port());
    }
}
