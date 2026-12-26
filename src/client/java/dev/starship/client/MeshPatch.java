package dev.starship.client;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.DefaultVertexFormat;
import com.mojang.blaze3d.vertex.MeshData;
import com.mojang.blaze3d.vertex.VertexBuffer;
import dev.starship.client.mixin.CabinBuffer;
import java.nio.ByteBuffer;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL11C;
import org.lwjgl.opengl.GL15C;
import org.lwjgl.opengl.GL45C;

/**
 * Compatible changes keep every existing index and draw call. Prepare all ranges before
 * touching the GPU. A changed quad count or format falls back to the normal page upload.
 */
final class MeshPatch {
    private static final int STRIDE = 4 * DefaultVertexFormat.NEW_ENTITY.getVertexSize();
    private static final boolean BIND = Boolean.getBoolean("starship.bindCabinBuffers");
    private final int[] offsets, lengths;
    private int segments, bytes;

    MeshPatch(int replacements) {
        offsets = new int[replacements];
        lengths = new int[replacements];
    }

    void add(int start, int quads) {
        if (quads == 0) return;
        int offset = Math.multiplyExact(start, STRIDE);
        int length = Math.multiplyExact(quads, STRIDE);
        if (segments > 0 && offsets[segments - 1] + lengths[segments - 1] == offset) {
            lengths[segments - 1] += length;
        } else {
            offsets[segments] = offset;
            lengths[segments++] = length;
        }
        bytes = Math.addExact(bytes, length);
    }

    boolean apply(VertexBuffer buffer, MeshData mesh) {
        if (bytes == 0) return mesh == null;
        if (mesh == null || buffer == null || buffer.isInvalid() || mesh.indexBuffer() != null
                || mesh.drawState().format() != DefaultVertexFormat.NEW_ENTITY) return false;
        var data = mesh.vertexBuffer();
        if (data.remaining() != bytes) return false;
        RenderSystem.assertOnRenderThread();
        int id = ((CabinBuffer) buffer).starship$vertexId();
        if (id <= 0) return false;
        // Direct state access leaves the game's bindings alone. Older desktop GL has
        // the same operation on a bound buffer. Restore exactly the previous binding.
        boolean direct = !BIND && GL.getCapabilities().OpenGL45;
        int old = direct ? 0 : GL11C.glGetInteger(GL15C.GL_ARRAY_BUFFER_BINDING);
        if (!direct) RenderSystem.glBindBuffer(GL15C.GL_ARRAY_BUFFER, id);
        try {
            int at = data.position();
            for (int i = 0; i < segments; i++) {
                ByteBuffer chunk = data.slice(at, lengths[i]);
                if (direct) GL45C.glNamedBufferSubData(id, offsets[i], chunk);
                else GL15C.glBufferSubData(GL15C.GL_ARRAY_BUFFER, offsets[i], chunk);
                at += lengths[i];
            }
        } finally {
            if (!direct) RenderSystem.glBindBuffer(GL15C.GL_ARRAY_BUFFER, old);
        }
        if (MeshStats.ENABLED) MeshStats.patchBytes += bytes;
        return true;
    }
}
