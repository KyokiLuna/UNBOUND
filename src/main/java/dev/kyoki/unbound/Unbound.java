package dev.kyoki.unbound;

import dev.kyoki.unbound.command.FrameCommand;
import dev.kyoki.unbound.command.UnstickCommand;
import dev.kyoki.unbound.frame.FrameEvents;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Mod entrypoint. Phase 0 scaffold: no behaviour yet. */
public final class Unbound implements ModInitializer {
    public static final String MOD_ID = "unbound";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        UnstickCommand.register();
        FrameCommand.register();
        FrameEvents.register();
        LogicalChunkGenerator.register();
        LOGGER.info("UNBOUND loaded (phase 0)");
    }
}
