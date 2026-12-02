package io.github.tis199.gamecraft.api;

import java.nio.file.Path;
import java.util.Objects;

/** Services and per-module data folder provided by the GameCraft runtime. */
public record GameModuleContext(
        Path dataFolder,
        ModuleConfiguration configuration,
        GameCraftServices services) {
    public GameModuleContext {
        Objects.requireNonNull(dataFolder, "dataFolder");
        Objects.requireNonNull(configuration, "configuration");
        Objects.requireNonNull(services, "services");
    }
}
