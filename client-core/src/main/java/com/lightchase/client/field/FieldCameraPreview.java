package com.lightchase.client.field;

import com.badlogic.gdx.Gdx;
import com.badlogic.gdx.graphics.GL20;
import com.badlogic.gdx.graphics.Mesh;
import com.badlogic.gdx.graphics.VertexAttribute;
import com.badlogic.gdx.graphics.VertexAttributes;
import com.badlogic.gdx.graphics.glutils.ShaderProgram;
import com.badlogic.gdx.math.Matrix4;

/**
 * Draws the AR camera image into a small rectangle, so the player can see what the camera sees.
 *
 * <p>ARCore hands over an external OES texture. That needs a tiny purpose-built shader; it is kept
 * out of the page and compiled lazily so desktop tests and devices without AR never touch it. Any
 * shader or driver failure disables the thumbnail and leaves the map untouched.
 */
public final class FieldCameraPreview {

    /** GL_TEXTURE_EXTERNAL_OES, not exposed by the GL20 interface. */
    private static final int TEXTURE_EXTERNAL_OES = 0x8D65;

    private static final String VERTEX =
            "attribute vec2 a_position;\n"
            + "attribute vec2 a_texCoord;\n"
            + "uniform mat4 u_projTrans;\n"
            + "varying vec2 v_texCoord;\n"
            + "void main() {\n"
            + "  v_texCoord = a_texCoord;\n"
            + "  gl_Position = u_projTrans * vec4(a_position, 0.0, 1.0);\n"
            + "}\n";

    private static final String FRAGMENT =
            "#extension GL_OES_EGL_image_external : require\n"
            + "precision mediump float;\n"
            + "uniform samplerExternalOES u_texture;\n"
            + "varying vec2 v_texCoord;\n"
            + "void main() {\n"
            + "  gl_FragColor = texture2D(u_texture, v_texCoord);\n"
            + "}\n";

    private final float[] vertices = new float[16];
    private ShaderProgram shader;
    private Mesh mesh;
    private boolean unavailable;

    /** True when the renderer is compiled and can draw; false also after a driver failure. */
    public boolean available() {
        return !unavailable;
    }

    /**
     * Draws one camera frame.
     *
     * @param textureId external OES texture from the pose source
     * @param uv        eight texture coordinates for the four image corners
     * @param x         left edge in the page's world units
     * @param y         bottom edge in the page's world units
     * @param width     thumbnail width in world units
     * @param height    thumbnail height in world units
     * @param projection the viewport's camera matrix
     * @return true when the frame was drawn
     */
    public boolean draw(int textureId, float[] uv, float x, float y,
                        float width, float height, Matrix4 projection) {
        if (unavailable || textureId == 0 || uv == null || uv.length < 8
                || width <= 0f || height <= 0f) {
            return false;
        }
        if (!ensureResources()) {
            return false;
        }
        // ARCore returns the four corners counter-clockwise from bottom-left, the same order the
        // triangle strip is built in.
        putVertex(0, x, y, uv[0], uv[1]);
        putVertex(1, x + width, y, uv[2], uv[3]);
        putVertex(2, x + width, y + height, uv[4], uv[5]);
        putVertex(3, x, y + height, uv[6], uv[7]);
        mesh.setVertices(vertices);

        Gdx.gl.glDisable(GL20.GL_DEPTH_TEST);
        Gdx.gl.glEnable(GL20.GL_BLEND);
        Gdx.gl.glBlendFunc(GL20.GL_SRC_ALPHA, GL20.GL_ONE_MINUS_SRC_ALPHA);
        Gdx.gl.glActiveTexture(GL20.GL_TEXTURE0);
        Gdx.gl.glBindTexture(TEXTURE_EXTERNAL_OES, textureId);
        shader.bind();
        shader.setUniformMatrix("u_projTrans", projection);
        shader.setUniformi("u_texture", 0);
        mesh.render(shader, GL20.GL_TRIANGLE_STRIP);
        Gdx.gl.glBindTexture(TEXTURE_EXTERNAL_OES, 0);
        return true;
    }

    /** One corner: position in the page frame, texture coordinate in the camera image. */
    private void putVertex(int index, float x, float y, float u, float v) {
        int at = index * 4;
        vertices[at] = x;
        vertices[at + 1] = y;
        vertices[at + 2] = u;
        vertices[at + 3] = v;
    }

    private boolean ensureResources() {
        if (shader != null) {
            return true;
        }
        ShaderProgram compiled = new ShaderProgram(VERTEX, FRAGMENT);
        if (!compiled.isCompiled()) {
            Gdx.app.error("FieldCameraPreview", "camera shader failed: " + compiled.getLog());
            compiled.dispose();
            unavailable = true;
            return false;
        }
        shader = compiled;
        mesh = new Mesh(false, 4, 0,
                new VertexAttribute(VertexAttributes.Usage.Position, 2, "a_position"),
                new VertexAttribute(VertexAttributes.Usage.TextureCoordinates, 2, "a_texCoord"));
        return true;
    }

    /** Releases the shader and mesh; safe to call more than once. */
    public void dispose() {
        if (mesh != null) {
            mesh.dispose();
            mesh = null;
        }
        if (shader != null) {
            shader.dispose();
            shader = null;
        }
    }
}
