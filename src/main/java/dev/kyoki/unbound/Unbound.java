package dev.kyoki.unbound;

import dev.kyoki.unbound.command.FrameCommand;
import dev.kyoki.unbound.command.InspectCommand;
import dev.kyoki.unbound.command.UnstickCommand;
import dev.kyoki.unbound.command.TeleportCommand;
import dev.kyoki.unbound.network.LogicalHudNetworking;
import dev.kyoki.unbound.frame.FrameEvents;
import dev.kyoki.unbound.worldgen.LogicalChunkGenerator;
import net.fabricmc.api.ModInitializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Production entrypoint for logical storage, frame transitions, generation and gameplay. */
public final class Unbound implements ModInitializer {
    public static final String MOD_ID = "unbound";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    @Override
    public void onInitialize() {
        UnstickCommand.register();
        FrameCommand.register();
        InspectCommand.register();
        TeleportCommand.register();
        LogicalHudNetworking.register();
        dev.kyoki.unbound.network.CoordinatePasteNetworking.register();
        dev.kyoki.unbound.network.MapAltitudeNetworking.register();
        FrameEvents.register();
        dev.kyoki.unbound.gameplay.GameplayAnchors.register();
        dev.kyoki.unbound.gameplay.LogicalEndFight.register();
        dev.kyoki.unbound.gameplay.EntityTransit.register();
        dev.kyoki.unbound.safety.SafetyEvents.register();
        dev.kyoki.unbound.simulation.SimulationCatchUp.register();
        LogicalChunkGenerator.register();
        LOGGER.info("UNBOUND loaded (logical gameplay)");
    }
}
