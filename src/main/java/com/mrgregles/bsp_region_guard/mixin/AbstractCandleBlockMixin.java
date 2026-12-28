package com.mrgregles.bsp_region_guard.mixin;

import com.mrgregles.bsp_region_guard.protection.EntityProtection;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.AbstractCandleBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** {@code lighter}: a burning projectile does not light a candle or candle cake inside ({@link EntityProtection#refusesLighting}, WP-R8). */
@Mixin(AbstractCandleBlock.class)
public abstract class AbstractCandleBlockMixin {
    @Inject(method = "onProjectileHit", at = @At("HEAD"), cancellable = true)
    private void bsp_region_guard$burningShot(Level level, BlockState state, BlockHitResult hit, Projectile projectile, CallbackInfo ci) {
        if (EntityProtection.refusesLighting(level, state, hit.getBlockPos(), projectile)) {
            ci.cancel();
        }
    }
}
