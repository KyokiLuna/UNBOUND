package dev.kyoki.unbound.mixin.client;

import dev.kyoki.unbound.client.DebugCoordinateText;
import dev.kyoki.unbound.client.UnboundClient;
import dev.kyoki.unbound.spatial.GameplayPosition;
import dev.kyoki.unbound.spatial.PhysicalPosition;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.gui.hud.DebugHud;
import net.minecraft.text.Text;
import net.minecraft.util.Formatting;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(DebugHud.class)
abstract class DebugHudMixin {
    @Shadow @Final private MinecraftClient client;
    @Shadow private HitResult blockHit;
    @Shadow private HitResult fluidHit;

    @Inject(method = "getLeftText", at = @At("RETURN"), cancellable = true)
    private void unbound$logicalCoordinates(CallbackInfoReturnable<List<String>> cir) {
        if (!UnboundClient.showLogicalF3(client) || client.getCameraEntity() == null) return;
        var origin = UnboundClient.debugCameraOrigin(client);
        var camera = client.getCameraEntity().getPos();
        var position = origin == null ? null : origin.offset(new PhysicalPosition(camera.x, camera.y, camera.z));
        cir.setReturnValue(DebugCoordinateText.coordinates(cir.getReturnValue(), position, unbound$axisWidth(),
                Text.translatable("unbound.debug.waiting").getString()));
    }

    @Inject(method = "getRightText", at = @At("RETURN"), cancellable = true)
    private void unbound$logicalTargets(CallbackInfoReturnable<List<String>> cir) {
        if (!UnboundClient.showLogicalF3(client)) return;
        var origin = UnboundClient.debugOrigin(client);
        var rows = new ArrayList<>(cir.getReturnValue());
        int width = unbound$axisWidth();
        DebugCoordinateText.target(rows, Formatting.UNDERLINE + "Targeted Block", unbound$at(origin, blockHit), width);
        DebugCoordinateText.target(rows, Formatting.UNDERLINE + "Targeted Fluid", unbound$at(origin, fluidHit), width);
        cir.setReturnValue(rows);
    }

    @Unique
    private int unbound$axisWidth() {
        return Math.max(12, (client.getWindow().getScaledWidth() - 40) / (3 * client.textRenderer.getWidth("0")));
    }

    @Unique
    private static GameplayPosition unbound$at(GameplayPosition origin, HitResult hit) {
        if (origin == null || !(hit instanceof BlockHitResult block) || hit.getType() != HitResult.Type.BLOCK) return null;
        var position = block.getBlockPos();
        return origin.offset(new PhysicalPosition(position.getX(), position.getY(), position.getZ()));
    }
}
