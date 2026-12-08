package dk.fklub.fabricopenid.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.io.IOException;
import java.io.Reader;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

public final class ConfigLoader {
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Path PATH = Path.of("config", "fabric-openid.json");
    private static final String DEFAULT = """
            {
              "issuer": "https://stregsystem.fklub.dk",
              "clientId": "",
              "clientSecret": "",
              "publicUrl": "https://mc.fklub.dk",
              "listenHost": "127.0.0.1",
              "listenPort": 8724,
              "tagPrefix": "fklub:"
            }
            """;

    private ConfigLoader() {
    }

    public static Config load() {
        if (!Files.exists(PATH)) {
            writeDefault();
            return empty();
        }
        try (Reader reader = Files.newBufferedReader(PATH)) {
            Config config = GSON.fromJson(reader, Config.class);
            return config == null ? empty() : config;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static Config empty() {
        return new Config(null, null, null, null, null, 0, null);
    }

    private static void writeDefault() {
        try {
            Files.createDirectories(PATH.getParent());
            Files.writeString(PATH, DEFAULT);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
