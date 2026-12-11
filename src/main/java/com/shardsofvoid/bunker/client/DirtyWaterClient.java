package com.shardsofvoid.bunker.client;

import org.joml.Vector3f;

import com.shardsofvoid.bunker.registry.ModFluids;

import net.minecraft.client.Camera;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.renderer.ItemBlockRenderTypes;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.client.extensions.common.IClientFluidTypeExtensions;

/** Внешний вид загрязнённой воды: ванильные текстуры воды, тонированные в мутный буро-зелёный. */
@SuppressWarnings("deprecation")
public final class DirtyWaterClient implements IClientFluidTypeExtensions {
    private static final ResourceLocation STILL = ResourceLocation.withDefaultNamespace("block/water_still");
    private static final ResourceLocation FLOW = ResourceLocation.withDefaultNamespace("block/water_flow");
    private static final ResourceLocation OVERLAY = ResourceLocation.withDefaultNamespace("block/water_overlay");
    private static final ResourceLocation UNDERWATER = ResourceLocation.withDefaultNamespace("textures/misc/underwater.png");

    static void setRenderLayers() {
        ItemBlockRenderTypes.setRenderLayer(ModFluids.SOURCE.get(), RenderType.translucent());
        ItemBlockRenderTypes.setRenderLayer(ModFluids.FLOWING.get(), RenderType.translucent());
    }

    @Override
    public ResourceLocation getStillTexture() {
        return STILL;
    }

    @Override
    public ResourceLocation getFlowingTexture() {
        return FLOW;
    }

    @Override
    public ResourceLocation getOverlayTexture() {
        return OVERLAY;
    }

    @Override
    public ResourceLocation getRenderOverlayTexture(Minecraft mc) {
        return UNDERWATER;
    }

    @Override
    public int getTintColor() {
        return ModFluids.COLOR;
    }

    @Override
    public Vector3f modifyFogColor(Camera camera, float partialTick, ClientLevel level, int renderDistance, float darkenWorldAmount, Vector3f fluidFogColor) {
        int c = ModFluids.COLOR;
        return new Vector3f(((c >> 16) & 0xFF) / 255F * 0.6F, ((c >> 8) & 0xFF) / 255F * 0.6F, (c & 0xFF) / 255F * 0.6F);
    }
}
