package dev.sixteen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.EyeOfEnder;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Ninjabrain-style stronghold finder. Every eye of ender the player throws flies in a straight line
 * toward the stronghold; the line from where it spawned to where it stops is recorded, and two or more
 * lines are intersected (least squares) to estimate the stronghold position.
 */
final class EyeTracker {
    /** A throw: origin and unit direction in the XZ plane, plus the Minecraft yaw angle. */
    record Throw(double x, double z, double dx, double dz, double yaw) {}

    static final List<Throw> throwsMade = new ArrayList<>();
    /** Live eyes by entity id: {startX, startZ, index in throwsMade or -1 until it has flown far enough}. */
    private static final Map<Integer, double[]> live = new HashMap<>();
    private static Object lastLevel;

    /** Estimated stronghold position, or null when it cannot be computed yet. */
    static double[] estimate;
    static boolean parallel;

    static void tick(Minecraft mc) {
        // Entity ids belong to one level; throws are kept across dimensions but dropped when leaving the world.
        if (mc.level != lastLevel) { live.clear(); lastLevel = mc.level; }
        if (mc.level == null || mc.player == null) { clear(); return; }
        LocalPlayer player = mc.player;
        Set<Integer> seen = new HashSet<>();
        for (Entity e : mc.level.entitiesForRendering()) {
            if (!(e instanceof EyeOfEnder)) continue;
            seen.add(e.getId());
            double[] s = live.get(e.getId());
            if (s == null) {
                // Only eyes thrown by this player: they spawn at the player's position.
                if (Math.hypot(e.getX() - player.getX(), e.getZ() - player.getZ()) < 2.5)
                    live.put(e.getId(), new double[]{e.getX(), e.getZ(), -1});
                continue;
            }
            update(s, e.getX(), e.getZ());
        }
        live.keySet().retainAll(seen);
    }

    /**
     * The eye flies in a straight horizontal line toward the stronghold, so any point on its path gives
     * the direction. The throw is shown as soon as the eye is 1.5 blocks out and refined while it flies.
     */
    private static void update(double[] s, double x, double z) {
        double dx = x - s[0], dz = z - s[1], len = Math.hypot(dx, dz);
        if (len < 1.5) return;
        dx /= len; dz /= len;
        Throw t = new Throw(s[0], s[1], dx, dz, Math.toDegrees(Math.atan2(-dx, dz)));
        if (s[2] < 0) { s[2] = throwsMade.size(); throwsMade.add(t); }
        else throwsMade.set((int) s[2], t);
        solve();
    }

    /** Point minimising the summed squared distance to every throw line. */
    static void solve() {
        estimate = null;
        parallel = false;
        if (throwsMade.size() < 2) return;
        double a = 0, b = 0, c = 0, bx = 0, bz = 0;
        for (Throw t : throwsMade) {
            // (I - d d^T) for unit direction d
            double m11 = 1 - t.dx * t.dx, m12 = -t.dx * t.dz, m22 = 1 - t.dz * t.dz;
            a += m11; b += m12; c += m22;
            bx += m11 * t.x + m12 * t.z;
            bz += m12 * t.x + m22 * t.z;
        }
        double det = a * c - b * b;
        // Two lines less than ~1 degree apart (det = sin^2 of the angle) give a uselessly unstable intersection.
        if (Math.abs(det) < 3e-4) { parallel = true; return; }
        double ex = (c * bx - b * bz) / det, ez = (a * bz - b * bx) / det;
        // The stronghold must lie ahead of every throw; otherwise the lines diverge.
        for (Throw t : throwsMade) if ((ex - t.x) * t.dx + (ez - t.z) * t.dz < 0) { parallel = true; return; }
        estimate = new double[]{ex, ez};
    }

    static void clear() {
        throwsMade.clear();
        live.clear();
        estimate = null;
        parallel = false;
    }

    private EyeTracker() {}
}
