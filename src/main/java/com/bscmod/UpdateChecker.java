package com.bscmod;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.ChatFormatting;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.util.concurrent.CompletableFuture;

public class UpdateChecker {
    private static final Logger logger = LoggerFactory.getLogger(UpdateChecker.class);

    private static final String MOD_ID = "bingosplashcommunity";
    private static final String GITHUB_REPO = "IQONIQ11/BingoSplashCommunity-Mod";
    @Nullable
    private static final String CURRENT_VERSION = FabricLoader.getInstance()
            .getModContainer(MOD_ID)
            .map(container -> container.getMetadata().getVersion().getFriendlyString())
            .orElse(null);

    private static UpdateCheckState state = UpdateCheckState.UNCHECKED;
    private static String latestVersionTag = "";

    public static void tick() {
        if (state == UpdateCheckState.UNCHECKED) {
            state = UpdateCheckState.CHECKING;
            CompletableFuture.runAsync(UpdateChecker::fetchLatestVersion);
        } else if (state == UpdateCheckState.UPDATE_FOUND) {
            Minecraft mc = Minecraft.getInstance();
            if (mc.player != null) {
                sendUpdateMessage(mc);
                state = UpdateCheckState.NO_UPDATE_FOUND;
            }
        }
    }

    private static void fetchLatestVersion() {
        try {
            URL url = URI.create("https://api.github.com/repos/" + GITHUB_REPO + "/releases/latest").toURL();
            HttpURLConnection connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setRequestProperty("User-Agent", "BscMod-UpdateChecker");
            connection.setConnectTimeout(5000);
            connection.setReadTimeout(5000);

            if (connection.getResponseCode() == 200) {
                InputStreamReader reader = new InputStreamReader(connection.getInputStream());
                JsonObject json = JsonParser.parseReader(reader).getAsJsonObject();
                latestVersionTag = json.get("tag_name").getAsString().replace("v", "");

                if (isNewerVersion(latestVersionTag)) {
                    state = UpdateCheckState.UPDATE_FOUND;
                } else {
                    state = UpdateCheckState.NO_UPDATE_FOUND;
                }
            } else {
                state = UpdateCheckState.NO_UPDATE_FOUND;
            }
        } catch (Exception exception) {
            state = UpdateCheckState.NO_UPDATE_FOUND;
            logger.error("Failed to check for updates", exception);
        }
    }

    private static boolean isNewerVersion(String latest) {
        if(CURRENT_VERSION == null) return false;

        String[] currentParts = modVersionParts(CURRENT_VERSION);
        String[] latestParts = modVersionParts(latest);
        int length = Math.max(currentParts.length, latestParts.length);

        for (int i = 0; i < length; i++) {
            int v1 = i < currentParts.length ? Integer.parseInt(currentParts[i]) : 0;
            int v2 = i < latestParts.length ? Integer.parseInt(latestParts[i]) : 0;
            if (v2 > v1) return true;
            if (v1 > v2) return false;
        }
        return false;
    }

    // "1.1.3-26.2" -> ["1", "1", "3"], "1.1.0" -> ["1", "1", "0"]
    private static String[] modVersionParts(String version) {
        return version.split("-", 2)[0].split("\\.");
    }

    private static void sendUpdateMessage(Minecraft mc) {
        String downloadPage = "https://modrinth.com/mod/bingosplashcommunity/versions";

        Component downloadComponent = Component.literal("[DOWNLOAD]").withStyle(style ->
                style.withClickEvent(new ClickEvent.OpenUrl(URI.create(downloadPage)))
                        .withHoverEvent(new HoverEvent.ShowText(
                                Component.literal("§7Click to open download page")
                        ))
                        .withColor(ChatFormatting.GREEN)
                        .withBold(true)
        );

        Component message = Component.literal("§b[BSC] §6§lNew update available: §f" + latestVersionTag + " ")
                .append(downloadComponent);

        mc.gui.chatListener().handleSystemMessage(message, false);
    }

    private enum UpdateCheckState {
        UNCHECKED,
        CHECKING,
        UPDATE_FOUND,
        NO_UPDATE_FOUND
    }
}