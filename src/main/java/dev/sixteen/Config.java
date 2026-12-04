package dev.sixteen;

import net.minecraft.world.Difficulty;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Properties;

/** Global settings and personal bests, stored in config/speedrun_sixteen.properties. */
final class Config {
    static Difficulty difficulty = Difficulty.EASY;
    static int worldCount;
    static boolean showTimer = true;
    /** Personal best IGT in nanoseconds (0 = none) and the split times of that run. */
    static long pbIgt;
    static final long[] pbSplits = new long[RunTimer.Split.values().length];

    private static Path file() { return Paths.get("config", "speedrun_sixteen.properties"); }

    static void load() {
        if (!Files.exists(file())) return;
        Properties p = new Properties();
        try (InputStream in = Files.newInputStream(file())) { p.load(in); } catch (IOException e) { return; }
        Difficulty d = Difficulty.byName(p.getProperty("resetDifficulty", "easy"));
        if (d != null) difficulty = d;
        worldCount = Integer.parseInt(p.getProperty("worldCount", "0"));
        showTimer = !"false".equals(p.getProperty("showTimer"));
        pbIgt = Long.parseLong(p.getProperty("pb.igt", "0"));
        for (RunTimer.Split s : RunTimer.Split.values()) pbSplits[s.ordinal()] = Long.parseLong(p.getProperty("pb." + s.name(), "0"));
    }

    static void save() {
        Properties p = new Properties();
        p.setProperty("resetDifficulty", difficulty.getSerializedName());
        p.setProperty("worldCount", "" + worldCount);
        p.setProperty("showTimer", "" + showTimer);
        p.setProperty("pb.igt", "" + pbIgt);
        for (RunTimer.Split s : RunTimer.Split.values()) p.setProperty("pb." + s.name(), "" + pbSplits[s.ordinal()]);
        try {
            Files.createDirectories(file().getParent());
            try (OutputStream out = Files.newOutputStream(file())) { p.store(out, "1.16 Speedrun Kit"); }
        } catch (IOException e) {
            SixteenClient.LOG.warn("Could not save config", e);
        }
    }

    private Config() {}
}
