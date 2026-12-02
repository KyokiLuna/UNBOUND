package dev.kyoki.unbound.client;

import dev.kyoki.unbound.Unbound;
import dev.kyoki.unbound.frame.AtomicFiles;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;

final class UnboundClientSettings {
    private final Path file;
    private boolean logicalF3;
    private boolean coordinateOverlay = true;

    UnboundClientSettings(Path file) {
        this.file = file;
        if (!Files.exists(file)) return;
        try (var input = Files.newBufferedReader(file)) {
            var values = new Properties();
            values.load(input);
            logicalF3 = Boolean.parseBoolean(values.getProperty("logicalF3", "false"));
            coordinateOverlay = Boolean.parseBoolean(values.getProperty("coordinateOverlay", "true"));
        } catch (IOException | IllegalArgumentException failure) {
            Unbound.LOGGER.warn("Could not read UNBOUND client settings", failure);
        }
    }

    boolean logicalF3() { return logicalF3; }
    boolean coordinateOverlay() { return coordinateOverlay; }

    void setLogicalF3(boolean value) {
        logicalF3 = value;
        save();
    }

    void setCoordinateOverlay(boolean value) {
        coordinateOverlay = value;
        save();
    }

    private void save() {
        try {
            AtomicFiles.write(file, "logicalF3=" + logicalF3 + "\ncoordinateOverlay=" + coordinateOverlay + "\n");
        } catch (IOException failure) {
            Unbound.LOGGER.warn("Could not save UNBOUND client settings", failure);
        }
    }
}
