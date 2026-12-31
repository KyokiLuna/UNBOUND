package dev.kyoki.unbound.client;

import java.util.UUID;
import net.minecraft.client.MinecraftClient;

/** Review-only access to the exact view used by coordinate paste. */
public final class ClipboardViewProbe {
    private ClipboardViewProbe() { }

    public static UUID current(MinecraftClient client) {
        return UnboundClient.currentView(client);
    }
}
