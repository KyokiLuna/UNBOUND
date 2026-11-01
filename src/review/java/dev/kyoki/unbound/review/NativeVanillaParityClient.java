package dev.kyoki.unbound.review;

import net.fabricmc.api.ClientModInitializer;

/** Clean-control entrypoint: registers the benchmark without either production initializer. */
public final class NativeVanillaParityClient implements ClientModInitializer {
    @Override public void onInitializeClient() { VanillaParityClient.registerNativeControl(); }
}
