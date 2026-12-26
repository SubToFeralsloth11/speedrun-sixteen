package dev.sixteen;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.levelgen.structure.Structure;

import java.util.function.Consumer;

/** The Minecraft / Fabric API calls that differ between supported versions; one copy per src/mc<version>. */
final class Compat {
    static final InputConstants.Type KEYBOARD = InputConstants.Type.KEYSYM;

    static void addHud(Identifier id, Consumer<GuiGraphicsExtractor> draw) {
        HudElementRegistry.addLast(id, (g, delta) -> draw.accept(g));
    }

    static boolean insideStructure(ServerLevel level, BlockPos pos, ResourceKey<Structure> key) {
        return level.structureManager().getStructureWithPieceAt(pos, h -> h.is(key)).isValid();
    }

    private Compat() {}
}
