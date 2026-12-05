package dev.sixteen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.Options;
import net.minecraft.client.gui.screens.LevelLoadingScreen;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.levelgen.structure.BuiltinStructures;
import net.minecraft.world.level.levelgen.structure.Structure;
import net.minecraft.world.level.storage.LevelResource;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Properties;

/**
 * SpeedRunIGT-style timer. Starts on the first input in a world, keeps RTA (real time) and IGT
 * (real time minus pause menu and loading screens), auto-splits on 1.16 route milestones and stops
 * when the credits roll. The timer is saved per world so leaving and rejoining keeps the run.
 */
final class RunTimer {
    enum Split {
        NETHER("Nether"), BASTION("Bastion"), FORTRESS("Fortress"), BLIND("Blind"), STRONGHOLD("Stronghold"), END("End");
        final String label;
        Split(String label) { this.label = label; }
    }

    static boolean inWorld, started, finished, newPb;
    static long igt, rta;
    static final long[] splits = new long[Split.values().length];
    /** PB splits as they were when this world was joined, so a run that sets a new PB still compares against the old one. */
    static final long[] comparePb = new long[Split.values().length];

    private static long lastNanos;
    private static boolean counting;
    private static float snapYaw, snapPitch;
    private static boolean haveSnap;
    private static Path worldFile;

    /** Whether this world is timed. Worlds made by New Speedrun start on; any other world starts off. Saved per world. */
    static boolean enabled;
    /** Set by {@link WorldReset} so the world it is about to create starts with the timer on. */
    static boolean nextWorldIsRun;

    static void setEnabled(boolean on) {
        enabled = on;
        haveSnap = false; // fresh start-on-move snapshot, so turning it on doesn't start an unstarted run by itself
        save();
    }

    /** Structure flags, written on the integrated server thread. */
    static volatile boolean inBastion, inFortress, inStronghold;

    static boolean reached(Split s) { return splits[s.ordinal()] != 0; }

    static void tick(Minecraft mc) {
        long now = System.nanoTime();
        long delta = counting ? now - lastNanos : 0;
        lastNanos = now;
        if (mc.level == null || mc.player == null) {
            if (inWorld) leaveWorld();
            counting = false;
            return;
        }
        if (!inWorld) joinWorld(mc);

        LocalPlayer p = mc.player;
        if (enabled && !started && !finished) {
            if (!haveSnap) { snapYaw = p.getYRot(); snapPitch = p.getXRot(); haveSnap = true; }
            if (mc.gui.screen() == null && (anyInput(mc.options) || p.getYRot() != snapYaw || p.getXRot() != snapPitch)) {
                started = true;
                delta = 0;
            }
        }
        counting = enabled && started && !finished;
        if (!counting) return;

        rta += delta;
        if (!mc.isPaused() && !(mc.gui.screen() instanceof LevelLoadingScreen)) igt += delta;

        ResourceKey<Level> dim = mc.level.dimension();
        if (dim == Level.NETHER) split(Split.NETHER);
        if (dim == Level.OVERWORLD && reached(Split.NETHER)) split(Split.BLIND);
        if (dim == Level.END) split(Split.END);
        if (inBastion) split(Split.BASTION);
        if (inFortress) split(Split.FORTRESS);
        if (inStronghold) split(Split.STRONGHOLD);
    }

    static boolean anyInput(Options o) {
        return o.keyUp.isDown() || o.keyDown.isDown() || o.keyLeft.isDown() || o.keyRight.isDown() || o.keyJump.isDown()
                || o.keyShift.isDown() || o.keySprint.isDown() || o.keyAttack.isDown() || o.keyUse.isDown() || o.keyInventory.isDown();
    }

    static void split(Split s) {
        if (reached(s)) return;
        splits[s.ordinal()] = Math.max(1, igt);
        save();
    }

    /** Credits opened: the dragon is dead and the run is complete. */
    static void finish() {
        if (!enabled || !started || finished) return;
        finished = true;
        counting = false;
        newPb = Config.pbIgt == 0 || igt < Config.pbIgt;
        if (newPb) {
            Config.pbIgt = igt;
            System.arraycopy(splits, 0, Config.pbSplits, 0, splits.length);
            Config.save();
        }
        save();
    }

    /** Called on the integrated server thread every few ticks to detect structure splits. */
    static void serverCheck(ServerPlayer p) {
        ServerLevel level = p.level();
        BlockPos pos = p.blockPosition();
        if (level.dimension() == Level.NETHER) {
            if (!inBastion) inBastion = inside(level, pos, BuiltinStructures.BASTION_REMNANT);
            if (!inFortress) inFortress = inside(level, pos, BuiltinStructures.FORTRESS);
        } else if (level.dimension() == Level.OVERWORLD && !inStronghold) {
            inStronghold = inside(level, pos, BuiltinStructures.STRONGHOLD);
        }
    }

    static boolean inside(ServerLevel level, BlockPos pos, ResourceKey<Structure> key) {
        return level.structureManager().getStructureWithPieceAt(pos, h -> h.is(key)).isValid();
    }

    private static void joinWorld(Minecraft mc) {
        inWorld = true;
        started = finished = newPb = false;
        igt = rta = 0;
        Arrays.fill(splits, 0);
        System.arraycopy(Config.pbSplits, 0, comparePb, 0, comparePb.length);
        haveSnap = false;
        inBastion = inFortress = inStronghold = false;
        var server = mc.getSingleplayerServer();
        worldFile = server == null ? null : server.getWorldPath(LevelResource.ROOT).resolve("speedrun_sixteen_timer.properties");
        enabled = nextWorldIsRun;
        nextWorldIsRun = false;
        if (worldFile == null || !Files.exists(worldFile)) return;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(worldFile)) { p.load(in); } catch (IOException e) { return; }
        started = "true".equals(p.getProperty("started"));
        finished = "true".equals(p.getProperty("finished"));
        igt = Long.parseLong(p.getProperty("igt", "0"));
        rta = Long.parseLong(p.getProperty("rta", "0"));
        for (Split s : Split.values()) splits[s.ordinal()] = Long.parseLong(p.getProperty("split." + s.name(), "0"));
        // Files saved before the toggle existed have no "enabled": a run already in progress stays timed.
        enabled = Boolean.parseBoolean(p.getProperty("enabled", "" + started));
        inBastion = reached(Split.BASTION);
        inFortress = reached(Split.FORTRESS);
        inStronghold = reached(Split.STRONGHOLD);
    }

    private static void leaveWorld() {
        save();
        inWorld = false;
        worldFile = null;
    }

    static void save() {
        if (worldFile == null || !started && !enabled && !Files.exists(worldFile)) return;
        Properties p = new Properties();
        p.setProperty("enabled", "" + enabled);
        p.setProperty("started", "" + started);
        p.setProperty("finished", "" + finished);
        p.setProperty("igt", "" + igt);
        p.setProperty("rta", "" + rta);
        for (Split s : Split.values()) p.setProperty("split." + s.name(), "" + splits[s.ordinal()]);
        try (OutputStream out = Files.newOutputStream(worldFile)) { p.store(out, "1.16 Speedrun Kit timer"); }
        catch (IOException e) { SixteenClient.LOG.warn("Could not save timer", e); }
    }

    /** IGT including the time since the last client tick, for smooth display. */
    static long liveIgt(Minecraft mc) {
        return counting && !mc.isPaused() && !(mc.gui.screen() instanceof LevelLoadingScreen) ? igt + (System.nanoTime() - lastNanos) : igt;
    }

    static long liveRta() { return counting ? rta + (System.nanoTime() - lastNanos) : rta; }

    static String format(long nanos) {
        long ms = nanos / 1_000_000;
        long h = ms / 3_600_000, m = (ms / 60_000) % 60, s = (ms / 1000) % 60;
        return h > 0 ? String.format("%d:%02d:%02d.%03d", h, m, s, ms % 1000) : String.format("%d:%02d.%03d", m, s, ms % 1000);
    }

    /** "+1.234" / "-0.500" difference against a personal best time. */
    static String diff(long nanos, long pb) {
        long d = (nanos - pb) / 1_000_000;
        long a = Math.abs(d);
        String body = a >= 60_000 ? String.format("%d:%02d.%d", a / 60_000, (a / 1000) % 60, (a / 100) % 10) : String.format("%d.%d", a / 1000, (a / 100) % 10);
        return (d < 0 ? "§a-" : "§c+") + body;
    }

    private RunTimer() {}
}
