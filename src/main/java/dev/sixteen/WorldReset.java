package dev.sixteen;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.util.FileUtil;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.LevelSettings;
import net.minecraft.world.level.WorldDataConfiguration;
import net.minecraft.world.level.levelgen.WorldOptions;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

import java.io.IOException;

/** Atum-style reset: leave the current singleplayer world and jump straight into a new random-seed world. */
final class WorldReset {
    static void reset(Minecraft mc) {
        if (mc.level != null) {
            if (!mc.isLocalServer()) return; // never reset out of a multiplayer server
            mc.disconnectFromWorld(ClientLevel.DEFAULT_QUIT_MESSAGE);
        }
        Config.worldCount++;
        Config.save();
        String name = "Speedrun #" + Config.worldCount;
        String folder;
        try {
            folder = FileUtil.findAvailableName(mc.getLevelSource().getBaseDir(), name, "");
        } catch (IOException e) {
            SixteenClient.LOG.warn("Could not pick a world folder", e);
            return;
        }
        LevelSettings settings = new LevelSettings(name, GameType.SURVIVAL,
                new LevelSettings.DifficultySettings(Config.difficulty, false, false), false, WorldDataConfiguration.DEFAULT);
        RunTimer.nextWorldIsRun = true;
        mc.createWorldOpenFlows().createFreshLevel(folder, settings, WorldOptions.defaultWithRandomSeed(),
                WorldPresets::createNormalWorldDimensions, new TitleScreen());
    }

    private WorldReset() {}
}
