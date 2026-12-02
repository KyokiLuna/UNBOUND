package dev.kyoki.unbound.client;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class UnboundClientSettingsTest {
    @Test void persistsIndependentTogglesAndKeepsTheExistingDefaults(@TempDir Path directory) {
        var file = directory.resolve("config").resolve("unbound-client.properties");
        var settings = new UnboundClientSettings(file);
        assertFalse(settings.logicalF3());
        assertTrue(settings.coordinateOverlay());

        settings.setLogicalF3(true);
        var logical = new UnboundClientSettings(file);
        assertTrue(logical.logicalF3());
        assertTrue(logical.coordinateOverlay());

        logical.setCoordinateOverlay(false);
        var withoutOverlay = new UnboundClientSettings(file);
        assertTrue(withoutOverlay.logicalF3());
        assertFalse(withoutOverlay.coordinateOverlay());

        withoutOverlay.setLogicalF3(false);
        var bothOff = new UnboundClientSettings(file);
        assertFalse(bothOff.logicalF3());
        assertFalse(bothOff.coordinateOverlay());
    }
}
