package de.alek.mixin;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(ServerPlayer.class)
public class ExampleMixin {
    /** Fires after a player successfully sleeps in a bed — triggers auto-commit. */
    @Inject(at = @At("RETURN"), method = "startSleeping")
    private void onSleep(BlockPos pos, CallbackInfo info) {
        // Main/common sources cannot directly reference client source-set classes.
        // Invoke the client scheduler reflectively when it exists.
        try {
            Class<?> schedulerClass = Class.forName("de.alek.gitmc.config.AutoCommitScheduler");
            Object schedulerInstance = schedulerClass.getField("INSTANCE").get(null);
            schedulerClass.getMethod("onPlayerSlept").invoke(schedulerInstance);
        } catch (Throwable ignored) {
            // No-op: scheduler is optional in this context.
        }
    }
}
