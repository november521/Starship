package dev.starship.core.geometry;

/** Strict overlap. Two boxes sharing only a face do not collide. */
public record Box(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
    public Box {
        if (!(minX < maxX && minY < maxY && minZ < maxZ)
                || !Double.isFinite(maxX - minX) || !Double.isFinite(maxY - minY) || !Double.isFinite(maxZ - minZ)) {
            throw new IllegalArgumentException("Invalid extent");
        }
    }

    public boolean intersects(Box b) {
        return minX < b.maxX && maxX > b.minX && minY < b.maxY && maxY > b.minY && minZ < b.maxZ && maxZ > b.minZ;
    }

    public boolean contains(Box b) {
        return minX <= b.minX && maxX >= b.maxX && minY <= b.minY && maxY >= b.maxY
                && minZ <= b.minZ && maxZ >= b.maxZ;
    }

    public Box transformed(Pose pose) {
        var center = pose.world(new Point((minX + maxX) / 2, 0, (minZ + maxZ) / 2));
        double angle = Math.toRadians(pose.yaw());
        double c = Math.abs(Math.cos(angle));
        double s = Math.abs(Math.sin(angle));
        double dx = (c * (maxX - minX) + s * (maxZ - minZ)) / 2;
        double dz = (s * (maxX - minX) + c * (maxZ - minZ)) / 2;
        return new Box(center.x() - dx, pose.y() + minY, center.z() - dz,
                center.x() + dx, pose.y() + maxY, center.z() + dz);
    }
}
