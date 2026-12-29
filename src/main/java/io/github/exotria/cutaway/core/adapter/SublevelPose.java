package io.github.exotria.cutaway.core.adapter;

/**
 * Position and orientation of a Sable sub-level in world space.
 */
public record SublevelPose(
    double x,
    double y,
    double z,
    float yawDegrees,
    float pitchDegrees,
    float rollDegrees
) {
    /**
     * Produces a level (0 deg pitch, 0 deg roll) pose with yaw snapped to the nearest 90-degree
     * cardinal angle, as required for the shared ProxyView host sub-level (Design Doc Section 2A).
     */
    public SublevelPose leveledCardinal(double newX, double newY, double newZ) {
        float normalizedYaw = ((yawDegrees % 360.0f) + 360.0f) % 360.0f;
        float snappedYaw = (Math.round(normalizedYaw / 90.0f) * 90.0f) % 360.0f;
        return new SublevelPose(newX, newY, newZ, snappedYaw, 0.0f, 0.0f);
    }

    public SublevelPose translate(double dx, double dy, double dz) {
        return new SublevelPose(x + dx, y + dy, z + dz, yawDegrees, pitchDegrees, rollDegrees);
    }
}
