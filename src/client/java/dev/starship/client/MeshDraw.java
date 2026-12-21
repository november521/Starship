package dev.starship.client;

import com.mojang.blaze3d.shaders.Uniform;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.BufferBuilder;
import com.mojang.blaze3d.vertex.ByteBufferBuilder;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexBuffer;
import com.mojang.blaze3d.vertex.VertexFormat;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.neoforged.fml.ModList;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** Local vertices for a rigid ship. Only the transform and light directions change with yaw. */
final class MeshDraw {
    static final boolean ENABLED = !Boolean.getBoolean("starship.disableCabinMeshes")
            && !ModList.get().isLoaded("iris") && !ModList.get().isLoaded("oculus");
    private final Matrix4f transform = new Matrix4f();
    private final Vector3f direction = new Vector3f();

    static BufferBuilder builder(ByteBufferBuilder storage) {
        return new BufferBuilder(storage, VertexFormat.Mode.QUADS, DefaultVertexFormat.NEW_ENTITY);
    }

    static VertexBuffer upload(MeshData data) {
        var buffer = new VertexBuffer(VertexBuffer.Usage.STATIC);
        try {
            buffer.bind();
            if (MeshStats.ENABLED) MeshStats.uploads += data.vertexBuffer().remaining();
            buffer.upload(data);
            return buffer;
        } catch (RuntimeException | Error failure) {
            buffer.close();
            throw failure;
        } finally {
            VertexBuffer.unbind();
        }
    }

    private void localLight(Uniform uniform, PoseStack.Pose pose) {
        if (uniform == null) return;
        var data = uniform.getFloatBuffer();
        if (data == null || data.limit() < 3) return;
        direction.set(data.get(0), data.get(1), data.get(2));
        pose.normal().transformTranspose(direction);
        uniform.set(direction);
    }

    void draw(RenderType layer, PoseStack stack, Runnable draw) {
        // The camera rotation is in RenderSystem, the camera-relative hull transform in the entity stack.
        transform.set(RenderSystem.getModelViewMatrix()).mul(stack.last().pose());
        layer.setupRenderState();
        try {
            var shader = RenderSystem.getShader();
            shader.setDefaultUniforms(VertexFormat.Mode.QUADS, transform, RenderSystem.getProjectionMatrix(),
                    Minecraft.getInstance().getWindow());
            try {
                // Baked normals are local. dot(L, R*N) == dot(transpose(R)*L, N).
                localLight(shader.LIGHT0_DIRECTION, stack.last());
                localLight(shader.LIGHT1_DIRECTION, stack.last());
                shader.apply();
                draw.run();
            } finally {
                shader.clear();
                RenderSystem.setupShaderLights(shader);
            }
        } finally {
            VertexBuffer.unbind();
            layer.clearRenderState();
        }
    }
}
