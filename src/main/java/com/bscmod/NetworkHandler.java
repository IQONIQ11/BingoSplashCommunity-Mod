package com.bscmod;

import com.bscmod.overlays.SplashPartyOverlay;
import net.dungeonhub.promptoverlay.PromptOverlayApi;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.network.chat.Style;
import net.minecraft.sounds.SoundEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.WebSocket;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class NetworkHandler extends Thread {
    private static final Logger logger = LoggerFactory.getLogger(NetworkHandler.class);

    private static final String WSS_URL = System.getenv().getOrDefault("BSC_BACKEND_URL", "wss://api.bscmod.com/");
    private static final int MAX_HEARTBEAT_LOGS = 25;
    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "BSC-Reconnect-Thread");
        t.setDaemon(true);
        return t;
    });

    private boolean running = true;
    private HttpClient client;
    private WebSocket webSocketClient;
    private final AtomicBoolean reconnecting = new AtomicBoolean(false);
    private volatile Instant lastKeepalive = Instant.now();

    public static String activeLobby = "";
    public static String activeHubId = "";
    public static long lastPingTime = 0;
    public static volatile String currentSplashDiscordId = "";
    private int receivedHeartbeats = 0;
    private final AtomicBoolean connecting = new AtomicBoolean(false);

    private static final Pattern HUB_PATTERN = Pattern.compile("hub\\s+(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ID_PATTERN = Pattern.compile("(mega\\d+[A-Z]?)", Pattern.CASE_INSENSITIVE);

    @Override
    public void run() {
        connect();
        while (running) {
            try {
                Thread.sleep(2000);
                Instant now = Instant.now();
                if (!connecting.get() && !reconnecting.get() && lastKeepalive.plus(Duration.ofSeconds(120)).isBefore(now)) {
                    System.out.println("[BSC] No KEEPALIVE was received for 2 minutes, reconnecting...");
                    if (webSocketClient != null) closeSocket();
                    scheduleReconnect();
                }
            } catch (InterruptedException e) {
                break;
            }
        }
    }

    private synchronized void connect() {
        if (!running || connecting.getAndSet(true)) return;

        lastKeepalive = Instant.now();

        client = HttpClient.newHttpClient();
        CompletableFuture<WebSocket> wsFuture = client.newWebSocketBuilder()
                .buildAsync(URI.create(WSS_URL), new WebSocketListener());
        wsFuture.whenCompleteAsync((ws, exception) -> {
            connecting.set(false);
            if (exception != null) {
                System.err.println("[BSC] Connection Error: " + exception.getMessage());
                logger.error("WebSocket connection failed: {}", exception.getMessage(), exception);
                scheduleReconnect();
            } else {
                webSocketClient = ws;
            }
        }, scheduler);
    }

    private void scheduleReconnect() {
        if (!running) return;
        if (!reconnecting.compareAndSet(false, true)) return;
        System.out.println("[BSC] Attempting to reconnect in 5 seconds...");
        lastKeepalive = Instant.now();

        scheduler.schedule(() -> {
            try {
                closeSocket();
                connect();
            } finally {
                reconnecting.set(false);
            }
        }, 5, TimeUnit.SECONDS);
    }

    private CompletableFuture<?> sendChain = CompletableFuture.completedFuture(null);

    public synchronized void sendMessage(String msg) {
        WebSocket ws = webSocketClient;
        if (ws == null) return;
        sendChain = sendChain
                .handle((ignored, error) -> null)
                .thenCompose(ignored -> ws.sendText(msg, true));
    }

    private class WebSocketListener implements WebSocket.Listener {
        @Override
        public void onOpen(WebSocket webSocket) {
            System.out.println("[BSC] Connected to the Websocket!");
            webSocket.request(1);
        }

        @Override
        public CompletionStage<?> onText(WebSocket webSocket, CharSequence data, boolean last) {
            String message = data.toString();
            if (message.equals("KEEPALIVE")) {
                if(receivedHeartbeats++ >= MAX_HEARTBEAT_LOGS) {
                    System.out.println("[BSC] " + MAX_HEARTBEAT_LOGS + " Heartbeats received from server.");
                    receivedHeartbeats = 0;
                }
                lastKeepalive = Instant.now();
            } else {
                handleMessage(message);
            }
            webSocket.request(1);
            return null;
        }

        @Override
        public CompletionStage<?> onPing(WebSocket webSocket, ByteBuffer message) {
            return WebSocket.Listener.super.onPing(webSocket, message);
        }

        @Override
        public CompletionStage<?> onPong(WebSocket webSocket, ByteBuffer message) {
            return WebSocket.Listener.super.onPong(webSocket, message);
        }

        @Override
        public void onError(WebSocket webSocket, Throwable error) {
            System.err.println("[BSC] WebSocket Error: " + error.getMessage());
            scheduleReconnect();
        }

        @Override
        public CompletionStage<?> onClose(WebSocket webSocket, int statusCode, String reason) {
            System.out.println("[BSC] Connection closed! Status: " + statusCode + " | Reason: " + reason);
            scheduleReconnect();
            return null;
        }
    }

    private void handleMessage(String message) {
        System.out.println("Received message: " + message);

        String[] allParts = message.split("\\|");
        if (allParts.length < 2) return;

        String type = allParts[0];

        if (type.equals("WAYPOINT")) {
            SharedWaypoints.onWaypointMessage(allParts);
            return;
        }

        if (type.equals("CARD_DATA")) {
            if (allParts.length < 4) return;
            String player = allParts[1];
            String month = allParts[2];
            List<String> goalsList = new ArrayList<>(Arrays.asList(allParts).subList(3, allParts.length));

            Minecraft mc = Minecraft.getInstance();
            mc.execute(() -> {
                if (mc.level != null) {
                    mc.setScreenAndShow(new BscBingoCardScreen(player, month, goalsList));
                }
            });
            return;
        }

        if (type.equals("ERROR")) {
            String error = allParts[1];
            Minecraft.getInstance().execute(() ->
                    Minecraft.getInstance().gui.chatListener().handleSystemMessage(Component.literal("§c[BSC] " + error), false)
            );
            return;
        }
        if (!BscConfig.receivePings || allParts.length < 3 || allParts.length > 4) return;

        String senderName = allParts[0];
        String senderDiscordId = allParts[1];
        String pingType = allParts[2];
        String actualContent = (allParts.length == 4) ? allParts[3] : "";
        String msgLower = actualContent.toLowerCase();

        if (pingType.equalsIgnoreCase("SPLASH")) {
            String detectedProfile = HypixelUtils.getProfileType();
            if (BscConfig.ironmanOnly && !"Ironman".equalsIgnoreCase(detectedProfile)) return;
            if (BscConfig.bingoOnly && !"Bingo".equalsIgnoreCase(detectedProfile)) return;
        } else {
            if (msgLower.contains("synthetic heart") && !BscConfig.syncHeart) return;
            if (msgLower.contains("robotron reflector") && !BscConfig.robotron) return;
            if (msgLower.contains("control switch") && !BscConfig.controlSwitch) return;
            if (msgLower.contains("superlite motor") && !BscConfig.motor) return;
            if (msgLower.contains("electron transmitter") && !BscConfig.transmitter) return;
            if (msgLower.contains("ftx 3070") && !BscConfig.ftx3070) return;
            if (msgLower.contains("armadillo egg") && !BscConfig.armadillo) return;
            if (msgLower.contains("jungle key") && !BscConfig.jungleKey) return;
            if (msgLower.contains("pickonimbus") && !BscConfig.picko) return;
            if (msgLower.contains("powder") && !msgLower.contains("2x") && !BscConfig.powder) return;
            if (msgLower.contains("goblin egg") && !BscConfig.goblinEgg) return;
            if (msgLower.contains("flawless gemstone") && !BscConfig.flawlessGem) return;
            if (msgLower.contains("2x powder") && !BscConfig.powder2x) return;
            if (msgLower.contains("goblin raid") && !BscConfig.goblinRaid) return;
            if (msgLower.contains("raffle") && !BscConfig.raffle) return;
            if (msgLower.contains("better together") && !BscConfig.betterTogether) return;
            if (msgLower.contains("gone with the wind") && !BscConfig.goneWind) return;
            if (msgLower.contains("mithril gourmand") && !BscConfig.mithrilGourmand) return;
        }

        String detectedLobby = "";
        Matcher matcher = HUB_PATTERN.matcher(actualContent);
        if (matcher.find()) {
            activeLobby = matcher.group(1);
            detectedLobby = matcher.group(1);
            lastPingTime = System.currentTimeMillis();
        }

        Matcher idMatcher = ID_PATTERN.matcher(actualContent);
        if (idMatcher.find()) {
            activeHubId = idMatcher.group(1);
        }

        Minecraft client = Minecraft.getInstance();
        if (client.player == null) return;

        final String finalLobby = detectedLobby;
        client.execute(() -> {
            currentSplashDiscordId = senderDiscordId;

            String shownContent = DiscordFormat.clean(actualContent);

            MutableComponent mainMsg = Component.literal("§b§l[BSC] §e" + senderName + ": §f" + shownContent);

            if (pingType.equalsIgnoreCase("SPLASH")) {
                // Check if the ping includes a party join request
                if (msgLower.contains("/p join")) {
                    String command = "p join " + senderName;

                    mainMsg.append(Component.literal(" §d§l[JOIN]").withStyle(style ->
                            style.withClickEvent(new ClickEvent.RunCommand("/" + command))
                                    .withHoverEvent(new HoverEvent.ShowText(Component.literal("§7Click to join §e" + senderName + "§7's party")))
                                    .withColor(ChatFormatting.LIGHT_PURPLE)
                                    .withBold(true)
                    ));

                    if (BscConfig.showSplashPartyOverlay) PromptOverlayApi.setOverlay(new SplashPartyOverlay(senderName, command));
                }
                // Otherwise, show the WARP button if there's no p join was detected
                else if (BscConfig.showHubWarp && !finalLobby.isEmpty()) {
                    String command = "warp hub";

                    mainMsg.append(Component.literal(" §6§l[WARP]").withStyle(style ->
                            style.withClickEvent(new ClickEvent.RunCommand("/" + command))
                                    .withHoverEvent(new HoverEvent.ShowText(Component.literal("§7Click to warp to Hub")))
                                    .withColor(ChatFormatting.GOLD)
                                    .withBold(true)
                    ));

                    if (BscConfig.showSplashPartyOverlay) PromptOverlayApi.setOverlay(new SplashPartyOverlay(senderName, command));
                }
            }

            client.gui.chatListener().handleSystemMessage(mainMsg, false);

            if (BscConfig.showTitle) {
                Component titleText;
                if (pingType.equalsIgnoreCase("SPLASH")) {
                    titleText = Component.literal("Splash by " + senderName)
                            .setStyle(Style.EMPTY.withColor(BscConfig.titleColor));
                } else if (actualContent.contains("2x Powder") ||
                        actualContent.contains("Gourmand") ||
                        actualContent.contains("Raid") ||
                        actualContent.contains("Raffle") ||
                        actualContent.contains("Together") ||
                        actualContent.contains("Wind")) {
                    titleText = Component.literal("§d§lEvent Ping");
                } else {
                    titleText = Component.literal("§6§lItem Found");
                }

                int stayTicks = (int) (BscConfig.alertDuration * 20);
                client.gui.hud.setTitle(titleText);
                client.gui.hud.setSubtitle(Component.literal("§f" + shownContent));
                client.gui.hud.setTimes(10, stayTicks, 20);
            }

            if (BscConfig.playSound) {
                client.player.playSound(SoundEvents.EXPERIENCE_ORB_PICKUP, 1.0f, 1.0f);
            }
        });
    }

    public void disconnect() { closeSocket(); }

    private synchronized void closeSocket() {
        if (webSocketClient != null) {
            if (!webSocketClient.isInputClosed() && !webSocketClient.isOutputClosed()) {
                try {
                    webSocketClient.sendClose(1000, "User requested disconnect").join();
                } catch (Exception ignored) {
                    webSocketClient.abort();
                }
            }
            webSocketClient = null;
        }
        if (client != null) {
            client.close();
            client = null;
        }
    }

    public void stopListener() {
        this.running = false;
        disconnect();
        scheduler.shutdown();
        try {
            if (!scheduler.awaitTermination(1, TimeUnit.SECONDS)) {
                scheduler.shutdownNow();
            }
        } catch (InterruptedException e) {
            scheduler.shutdownNow();
        }
    }
}