package com.lightchase.client.field;

import com.lightchase.contracts.field.FieldPoseFrame;
import com.lightchase.contracts.field.PointMm;
import com.lightchase.contracts.field.PointM;

/**
 * The pen follows the phone: the player draws by walking, and ARCore says where they are.
 *
 * <p>This is the only class that turns a pose into a pen position, so the drawing screens do not
 * know whether a stick or a camera is moving them.
 */
public final class PosePenSource implements FieldPenSource {

    private final FieldPoseSource poses;

    public PosePenSource(FieldPoseSource poses) {
        this.poses = poses;
    }

    @Override
    public PointMm position() {
        FieldPoseFrame frame = poses.latest();
        if (frame == null || !frame.tracking() || frame.position() == null) {
            return null;
        }
        PointM position = frame.position();
        return new PointMm((int) Math.round(position.x() * 1000.0),
                (int) Math.round(position.y() * 1000.0));
    }

    @Override
    public boolean tracking() {
        FieldPoseFrame frame = poses.latest();
        return frame != null && frame.tracking() && frame.position() != null;
    }
}
