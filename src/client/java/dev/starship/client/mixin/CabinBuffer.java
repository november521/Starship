package dev.starship.client.mixin;

import com.mojang.blaze3d.vertex.VertexBuffer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Accessor;

/** Only the render thread updates the local cabins' own vertex buffers. */
@Mixin(VertexBuffer.class)
public interface CabinBuffer {
    @Accessor("vertexBufferId")
    int starship$vertexId();
}
