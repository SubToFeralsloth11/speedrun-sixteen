package dev.sixteen;

import com.mojang.blaze3d.platform.InputConstants;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.PauseScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.gui.screens.WinScreen;
import net.minecraft.client.server.IntegratedServer;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Difficulty;
import net.minecraft.world.level.Level;
import org.lwjgl.glfw.GLFW;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public final class SixteenClient implements ClientModInitializer {
    static final Logger LOG = LoggerFactory.getLogger("speedrun_sixteen");
    static final KeyMapping.Category CATEGORY = KeyMapping.Category.register(Identifier.fromNamespaceAndPath("speedrun_sixteen", "main"));
    static KeyMapping resetKey, timerKey, clearEyesKey;
    private static volatile UUID playerId;

    @Override public void onInitializeClient() {
        Config.load();
        resetKey = key("reset", GLFW.GLFW_KEY_F10);
        timerKey = key("timer", InputConstants.UNKNOWN.getValue());
        clearEyesKey = key("clear_eyes", InputConstants.UNKNOWN.getValue());
        ClientTickEvents.END_CLIENT_TICK.register(SixteenClient::clientTick);
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            UUID id = playerId;
            if (!(server instanceof IntegratedServer) || id == null || server.getTickCount() % 5 != 0) return;
            ServerPlayer p = server.getPlayerList().getPlayer(id);
            if (p != null) RunTimer.serverCheck(p);
        });
        HudElementRegistry.addLast(Identifier.fromNamespaceAndPath("speedrun_sixteen", "hud"), (g, dt) -> renderHud(g));
        ScreenEvents.AFTER_INIT.register((mc, screen, w, h) -> {
            if (screen instanceof WinScreen) RunTimer.finish();
            else if (screen instanceof TitleScreen) {
                // Left of the centred 200px main buttons, level with Singleplayer / Multiplayer.
                int bw = Math.min(120, w / 2 - 100 - 12), y = h / 4 + 48;
                Screens.getWidgets(screen).add(Button.builder(Component.literal("§aNew Speedrun"), b -> WorldReset.reset(mc))
                        .tooltip(Tooltip.create(Component.literal("Instantly create and join a new random-seed world (" + resetKey.getTranslatedKeyMessage().getString() + " in game)")))
                        .bounds(6, y, bw, 20).build());
                Screens.getWidgets(screen).add(Button.builder(difficultyLabel(), b -> {
                    Config.difficulty = Difficulty.values()[Config.difficulty.ordinal() % 3 + 1]; // cycles Easy, Normal, Hard
                    Config.save();
                    b.setMessage(difficultyLabel());
                }).tooltip(Tooltip.create(Component.literal("Difficulty of worlds made by New Speedrun"))).bounds(6, y + 24, bw, 20).build());
            } else if (screen instanceof PauseScreen) {
                Screens.getWidgets(screen).add(Button.builder(timerLabel(), b -> {
                    RunTimer.setEnabled(!RunTimer.enabled);
                    b.setMessage(timerLabel());
                }).tooltip(Tooltip.create(Component.literal("Time this world or not. Saved per world; New Speedrun worlds start on")))
                        .bounds(w - 116, h - (mc.isLocalServer() ? 50 : 26), 110, 20).build());
                if (mc.isLocalServer()) Screens.getWidgets(screen).add(Button.builder(Component.literal("§aNew Speedrun"),
                        b -> WorldReset.reset(mc)).bounds(w - 116, h - 26, 110, 20).build());
            }
        });
    }

    static Component timerLabel() { return Component.literal(RunTimer.enabled ? "Timer: §aON" : "Timer: §cOFF"); }

    static Component difficultyLabel() { return Component.literal("Difficulty: ").append(Config.difficulty.getDisplayName()); }

    static KeyMapping key(String name, int code) {
        return KeyMappingHelper.registerKeyMapping(new KeyMapping("key.speedrun_sixteen." + name, InputConstants.Type.KEYSYM, code, CATEGORY));
    }

    static void clientTick(Minecraft mc) {
        playerId = mc.player == null ? null : mc.player.getUUID();
        RunTimer.tick(mc);
        EyeTracker.tick(mc);
        while (timerKey.consumeClick()) RunTimer.setEnabled(!RunTimer.enabled);
        while (clearEyesKey.consumeClick()) EyeTracker.clear();
        // Reset last: it leaves the world, so nothing after it may touch the level.
        boolean reset = false;
        while (resetKey.consumeClick()) reset = true;
        if (reset) WorldReset.reset(mc);
    }

    static void renderHud(GuiGraphicsExtractor g) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        List<String> lines = new ArrayList<>();
        if (RunTimer.enabled) timerLines(mc, lines);
        eyeLines(mc, lines);
        if (lines.isEmpty()) return;
        Font font = mc.font;
        int w = 0;
        for (String l : lines) w = Math.max(w, font.width(l));
        int x = g.guiWidth() - w - 6, y = g.guiHeight() / 2 - lines.size() * 5 - 20;
        g.fill(x - 3, y - 3, x + w + 3, y + lines.size() * 10 + 1, 0x80000000);
        for (String l : lines) { g.text(font, l, x, y, 0xFFFFFFFF, true); y += 10; }
    }

    static void timerLines(Minecraft mc, List<String> out) {
        long igt = RunTimer.liveIgt(mc);
        String colour = RunTimer.finished ? (RunTimer.newPb ? "§6" : "§a") : RunTimer.started ? "§f" : "§7";
        out.add("§eIGT " + colour + RunTimer.format(igt));
        out.add("§7RTA " + RunTimer.format(RunTimer.liveRta()));
        for (RunTimer.Split s : RunTimer.Split.values()) {
            long t = RunTimer.splits[s.ordinal()], pb = RunTimer.comparePb[s.ordinal()];
            if (t == 0) continue;
            out.add("§b" + s.label + " §f" + RunTimer.format(t) + (pb != 0 ? " " + RunTimer.diff(t, pb) : ""));
        }
        if (RunTimer.finished) out.add(RunTimer.newPb ? "§6★ New personal best!" : "§aRun complete");
        if (Config.pbIgt != 0) out.add("§8PB " + RunTimer.format(Config.pbIgt));
        if (!RunTimer.started) out.add("§7Move to start the timer");
    }

    static void eyeLines(Minecraft mc, List<String> out) {
        int n = EyeTracker.throwsMade.size();
        if (n == 0) return;
        EyeTracker.Throw last = EyeTracker.throwsMade.get(n - 1);
        out.add("§d" + n + " eye throw" + (n > 1 ? "s" : "") + " §7last angle §f" + String.format("%.1f°", last.yaw()));
        double[] e = EyeTracker.estimate;
        if (e == null) {
            out.add(EyeTracker.parallel ? "§cThrows don't cross well: walk further sideways" : "§7Walk sideways ~150 blocks, throw again");
            return;
        }
        int sx = (int) Math.round(e[0]), sz = (int) Math.round(e[1]);
        boolean nether = mc.level.dimension() == Level.NETHER;
        double scale = nether ? 8 : 1;
        double dist = Math.hypot(e[0] - mc.player.getX() * scale, e[1] - mc.player.getZ() * scale);
        out.add("§aStronghold §f" + sx + ", " + sz + " §7(" + (int) Math.round(dist) + " blocks)");
        out.add((nether ? "§c" : "§7") + "Nether §f" + Math.floorDiv(sx, 8) + ", " + Math.floorDiv(sz, 8));
    }
}
