package io.github.tis199.gamecraft.paper.session;

import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameScheduler;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionManager;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MenuOption;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.furniture.FurnitureManager;
import io.github.tis199.gamecraft.paper.menu.DialogMenuService;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerBucketEmptyEvent;
import org.bukkit.event.player.PlayerBucketFillEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Owns active matches and ensures a player can only be in one match at a time. */
public final class GameSessionManagerImpl implements GameSessionManager, Listener {
    private static final int SNAPSHOT_FORMAT_VERSION = 2;
    private static final Sound CLICK_SOUND = Sound.sound(Key.key("minecraft:ui.button.click"), Sound.Source.MASTER, 0.65f, 1.15f);
    private static final Sound START_SOUND = Sound.sound(Key.key("minecraft:block.note_block.chime"), Sound.Source.MASTER, 0.8f, 1.2f);

    private final GameCraftPlugin plugin;
    private final GameScheduler scheduler;
    private final Map<UUID, GameSessionImpl> sessions = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> playerToSession = new ConcurrentHashMap<>();
    private final Map<UUID, UUID> temporaryFurnitureBySession = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> sessionsByTemporaryFurniture = new ConcurrentHashMap<>();
    private final Map<UUID, CapturedInventory> playerInventories = new ConcurrentHashMap<>();
    private final Set<UUID> pendingRespawnRestore = ConcurrentHashMap.newKeySet();
    private final NamespacedKey gameControlKey;
    private final NamespacedKey gameControlTypeKey;
    private final NamespacedKey gameControlChoiceKey;
    private final NamespacedKey inventorySnapshotKey;

    public GameSessionManagerImpl(GameCraftPlugin plugin, GameScheduler scheduler) {
        this.plugin = plugin;
        this.scheduler = scheduler;
        this.gameControlKey = new NamespacedKey(plugin, "game-control");
        this.gameControlTypeKey = new NamespacedKey(plugin, "game-control-type");
        this.gameControlChoiceKey = new NamespacedKey(plugin, "game-control-choice");
        this.inventorySnapshotKey = new NamespacedKey(plugin, "gc_inventory_snapshot");
        Bukkit.getPluginManager().registerEvents(this, plugin);
    }

    @Override
    public GameSession createSession(String moduleId, List<UUID> players, String difficulty,
                                     GameLocation origin, boolean computerOpponent, int totalPlayers) {
        return createSession(moduleId, players, difficulty, origin, computerOpponent, totalPlayers, Map.of());
    }

    @Override
    public GameSession createSession(String moduleId, List<UUID> players, String difficulty,
                                     GameLocation origin, boolean computerOpponent, int totalPlayers,
                                     Map<String, String> properties) {
        if (moduleId == null || difficulty == null || origin == null || players == null || players.isEmpty()) {
            throw new IllegalArgumentException("A game, difficulty, origin, and at least one human player are required");
        }
        for (UUID id : players) {
            if (id == null) {
                throw new IllegalArgumentException("Player list must contain unique non-null player ids");
            }
        }
        List<UUID> humans = List.copyOf(players);
        Set<UUID> uniquePlayers = new HashSet<>(humans);
        if (uniquePlayers.size() != humans.size()) {
            throw new IllegalArgumentException("Player list must contain unique player ids");
        }

        GameModule module = plugin.moduleManager().getModule(moduleId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown or disabled game: " + moduleId));
        if (totalPlayers < module.minPlayers() || totalPlayers > module.maxPlayers()) {
            throw new IllegalArgumentException(module.descriptor().displayName() + " supports "
                    + module.minPlayers() + "–" + module.maxPlayers() + " seats");
        }
        if (totalPlayers < humans.size()
                || (computerOpponent && totalPlayers <= humans.size())
                || (!computerOpponent && totalPlayers != humans.size())) {
            throw new IllegalArgumentException("Seat count does not match the human/computer players");
        }
        if (computerOpponent && !module.supportsComputer()) {
            throw new IllegalArgumentException(module.descriptor().displayName() + " has no computer opponent");
        }
        List<String> difficulties = module.supportedDifficulties();
        if (!difficulties.isEmpty() && difficulties.stream().noneMatch(value -> value.equalsIgnoreCase(difficulty))) {
            throw new IllegalArgumentException("Supported difficulties: " + String.join(", ", difficulties));
        }
        for (UUID playerId : humans) {
            Player online = Bukkit.getPlayer(playerId);
            if (online == null) {
                throw new IllegalArgumentException("All players must be online to start a match");
            }
            if (plugin.behaviorGuard() != null) {
                plugin.behaviorGuard().validatePlayerCanStart(online, moduleId);
            }
            if (plugin.boardService() != null && !plugin.boardService().isClientReadyOrBedrock(playerId)) {
                throw new IllegalArgumentException("2D mode is disabled; install the GameCraft Fabric/NeoForge client mod (Java) or join via GeyserMC (Bedrock) before starting a match");
            }
            if (playerToSession.containsKey(playerId)) {
                throw new IllegalStateException("A player is already in a game session");
            }
        }

        UUID sessionId = UUID.randomUUID();
        GameSessionImpl session = new GameSessionImpl(this, scheduler, sessionId, module, humans,
                totalPlayers, difficulty.toLowerCase(Locale.ROOT), origin, computerOpponent,
                properties == null ? Map.of() : properties);
        synchronized (this) {
            for (UUID playerId : humans) {
                if (playerToSession.putIfAbsent(playerId, sessionId) != null) {
                    humans.forEach(id -> playerToSession.remove(id, sessionId));
                    throw new IllegalStateException("A player is already in a game session");
                }
            }
            sessions.put(sessionId, session);
        }

        for (UUID playerId : humans) {
            scheduler.runForEntity(playerId, () -> {
                Player player = Bukkit.getPlayer(playerId);
                if (player == null || !player.isOnline()) return;
                if (ensureInventoryCaptured(player, sessionId)) {
                    player.playSound(START_SOUND);
                }
            }, () -> { });
        }

        try {
            module.onSessionStart(session);
        } catch (RuntimeException exception) {
            session.cancel();
            logModuleFailure(moduleId, "start session", exception);
            throw new IllegalStateException("The game failed to start", exception);
        }
        if (plugin.behaviorGuard() != null) {
            plugin.behaviorGuard().recordMatchStarted(humans);
        }
        if (plugin.metricsService() != null) {
            plugin.metricsService().recordMatchStarted(moduleId, humans, computerOpponent, totalPlayers);
        }
        if (plugin.luckPerms() != null) {
            for (UUID playerId : humans) {
                Player online = Bukkit.getPlayer(playerId);
                if (online != null) plugin.luckPerms().signalContextUpdate(online);
            }
        }
        if (humans.size() >= 2 && plugin.matchChatService() != null) {
            plugin.matchChatService().onMultiplayerMatchStart(session);
        }
        return session;
    }

    /** Atomically captures and clears a player's inventory once per active session before hotbar controls are written. */
    private boolean ensureInventoryCaptured(Player player, UUID sessionId) {
        GameSession active = getPlayerSession(player.getUniqueId()).orElse(null);
        if (active == null || !active.sessionId().equals(sessionId) || active.state() != GameSessionState.IN_PROGRESS) {
            return false;
        }
        UUID playerId = player.getUniqueId();
        CapturedInventory existing = playerInventories.get(playerId);
        if (existing != null && existing.sessionId().equals(sessionId)) return true;
        if (existing != null) {
            // Restore stale inventory from a prior session before capturing for the new one.
            restorePlayerNow(player, null);
        }
        player.closeInventory();
        PlayerInventorySnapshot snapshot = PlayerInventorySnapshot.capture(player);
        CapturedInventory captured = new CapturedInventory(sessionId, snapshot);
        if (playerInventories.putIfAbsent(playerId, captured) == null) {
            try {
                player.getPersistentDataContainer().set(inventorySnapshotKey, PersistentDataType.BYTE_ARRAY,
                        snapshot.serialize());
                clearPlayerInventory(player);
            } catch (IOException | RuntimeException exception) {
                playerInventories.remove(playerId, captured);
                plugin.getLogger().severe("Could not safely snapshot " + player.getName()
                        + "'s inventory; ending their game session setup: " + exception.getMessage());
                active.end(null);
                return false;
            }
        }
        return true;
    }

    @Override
    public Optional<GameSession> getSession(UUID sessionId) {
        return Optional.ofNullable(sessions.get(sessionId));
    }

    /** Associates automatically spawned furniture with a session's terminal cleanup. */
    public void removeFurnitureWhenSessionEnds(GameSession session, UUID furnitureId) {
        boolean attached;
        boolean removeIfUnused;
        synchronized (this) {
            attached = sessions.get(session.sessionId()) == session
                    && session.state() == GameSessionState.IN_PROGRESS;
            if (attached) {
                temporaryFurnitureBySession.put(session.sessionId(), furnitureId);
                sessionsByTemporaryFurniture.computeIfAbsent(furnitureId, ignored -> new HashSet<>())
                        .add(session.sessionId());
            }
            removeIfUnused = !attached && !sessionsByTemporaryFurniture.containsKey(furnitureId);
        }
        if (removeIfUnused) plugin.furniture().remove(furnitureId);
    }

    /** Removes an automatically created table when startup fails before it can be attached. */
    public void removeTemporaryFurnitureIfUnused(UUID furnitureId) {
        boolean removeIfUnused;
        synchronized (this) {
            removeIfUnused = !sessionsByTemporaryFurniture.containsKey(furnitureId);
        }
        if (removeIfUnused) plugin.furniture().remove(furnitureId);
    }

    @Override
    public Optional<GameSession> getPlayerSession(UUID playerId) {
        UUID sessionId = playerToSession.get(playerId);
        return sessionId == null ? Optional.empty() : getSession(sessionId);
    }

    @Override
    public List<GameSession> getActiveSessions() {
        return List.copyOf(sessions.values());
    }

    /**
     * Forfeits a player from their active match cleanly (handling 1vCPU, 2P PvP, and 3+P matches).
     */
    public void forfeitPlayer(Player player, String reason) {
        if (player == null) return;
        UUID playerId = player.getUniqueId();
        UUID sessionId = playerToSession.get(playerId);
        if (sessionId == null) return;
        GameSessionImpl session = sessions.get(sessionId);
        if (session == null || session.state() != GameSessionState.IN_PROGRESS) return;

        String escapedName = plugin.miniMessage().escape(player.getName());
        String verb = (reason == null || reason.isBlank()) ? "forfeited the match" : reason;
        session.broadcastMessage("<yellow>" + escapedName + " " + verb + ".</yellow>");

        if (session.totalPlayers() >= 3 && session.players().size() >= 2) {
            boolean handled = false;
            try {
                handled = session.module().onPlayerForfeit(session, playerId);
            } catch (RuntimeException ex) {
                logModuleFailure(session.moduleId(), "handle player forfeit", ex);
            }
            if (handled) {
                if (session.state() == GameSessionState.IN_PROGRESS) {
                    detachSinglePlayer(player, sessionId);
                }
                return;
            }
        }

        if (session.players().size() == 2 && !session.isComputerOpponent()) {
            UUID winner = session.players().stream().filter(id -> !id.equals(playerId)).findFirst().orElse(null);
            session.end(winner);
        } else if (session.isComputerOpponent() && session.players().size() == 1) {
            session.end(null, "Computer");
        } else {
            session.end(null);
        }
    }

    private void detachSinglePlayer(Player player, UUID sessionId) {
        UUID playerId = player.getUniqueId();
        playerToSession.remove(playerId, sessionId);
        if (plugin.boardService() != null) {
            plugin.boardService().mark2DClosed(playerId);
        }
        if (plugin.hudService() != null) {
            plugin.hudService().clearPlayer(playerId);
        }
        if (plugin.matchChatService() != null) {
            plugin.matchChatService().onPlayerLeaveMatch(playerId);
        }
        if (!pendingRespawnRestore.contains(playerId)) {
            restorePlayerNow(player, sessionId);
        }
        if (plugin.luckPerms() != null) {
            plugin.luckPerms().signalContextUpdate(player);
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        pendingRespawnRestore.remove(player.getUniqueId());
        restorePlayerNow(player, null);
        forfeitPlayer(player, "disconnected");
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onDeath(PlayerDeathEvent event) {
        Player player = event.getPlayer();
        if (!inGame(player) && !playerInventories.containsKey(player.getUniqueId())) return;
        // Strip GameCraft fake hotbar controls so they never drop into the world on death.
        event.getDrops().removeIf(this::isGameControlItem);
        clearPlayerInventory(player);
        pendingRespawnRestore.add(player.getUniqueId());
        forfeitPlayer(player, "died and left the match");
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onRespawn(PlayerRespawnEvent event) {
        Player player = event.getPlayer();
        if (pendingRespawnRestore.remove(player.getUniqueId())) {
            scheduler.runForEntity(player.getUniqueId(), () -> restorePlayerNow(player, null), () -> { });
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (playerInventories.containsKey(player.getUniqueId())
                || player.getPersistentDataContainer().has(inventorySnapshotKey, PersistentDataType.BYTE_ARRAY)) {
            scheduler.runForEntity(player.getUniqueId(), () -> restorePlayerNow(player, null), () -> { });
        }
    }

    private boolean isGameControlItem(ItemStack stack) {
        return stack != null && !stack.getType().isAir()
                && stack.getPersistentDataContainer().has(gameControlKey, PersistentDataType.STRING);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockBreak(BlockBreakEvent event) {
        if (inGame(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBlockPlace(BlockPlaceEvent event) {
        if (inGame(event.getPlayer())) event.setCancelled(true);
    }

    // Do NOT use ignoreCancelled=true: Bukkit pre-cancels RIGHT_CLICK_AIR events!
    @EventHandler(priority = EventPriority.HIGHEST)
    public void onInteract(PlayerInteractEvent event) {
        if (!inGame(event.getPlayer())) return;
        event.setCancelled(true);
        if (event.getHand() != EquipmentSlot.HAND) return;
        if (event.getAction() != Action.RIGHT_CLICK_AIR && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        useGameControl(event.getPlayer(), event.getItem());
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        if (inGame(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryClick(InventoryClickEvent event) {
        if (!(event.getWhoClicked() instanceof Player player) || !inGame(player)) return;
        event.setCancelled(true);
        if (event.getClickedInventory() == player.getInventory() && event.getSlot() >= 0 && event.getSlot() < 8) {
            useGameControl(player, event.getCurrentItem());
        }
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onInventoryDrag(InventoryDragEvent event) {
        if (event.getWhoClicked() instanceof Player player && inGame(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (inGame(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (event.getEntity() instanceof Player player && inGame(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onSwapHands(PlayerSwapHandItemsEvent event) {
        if (inGame(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        if (inGame(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketEmpty(PlayerBucketEmptyEvent event) {
        if (inGame(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onBucketFill(PlayerBucketFillEvent event) {
        if (inGame(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!plugin.getConfig().getBoolean("behavior.prevent-combat-in-match", true)) return;
        if (event.getEntity() instanceof Player player && inGame(player)) event.setCancelled(true);
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamageByEntity(EntityDamageByEntityEvent event) {
        if (!plugin.getConfig().getBoolean("behavior.prevent-combat-in-match", true)) return;
        Entity damager = event.getDamager();
        if (damager instanceof Player player && inGame(player)) event.setCancelled(true);
        else if (damager instanceof Projectile projectile && projectile.getShooter() instanceof Player player
                && inGame(player)) event.setCancelled(true);
    }

    private boolean inGame(Player player) {
        return getPlayerSession(player.getUniqueId())
                .filter(session -> session.state() == GameSessionState.IN_PROGRESS)
                .isPresent();
    }

    private void clearPlayerInventory(Player player) {
        player.getInventory().clear();
        player.setItemOnCursor(null);
        player.updateInventory();
    }

    public GameCraftPlugin plugin() { return plugin; }
    public MatchHudService hudService() { return plugin.hudService(); }
    public io.github.tis199.gamecraft.paper.integration.MatchChatService matchChatService() { return plugin.matchChatService(); }
    public io.github.tis199.gamecraft.paper.storage.JdbcStorageService storage() { return plugin.storage(); }

    public boolean isBedrockPlayer(UUID playerId) {
        return playerId != null && plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(playerId);
    }

    public String formatFlaggedPlayer(UUID subjectId, String subjectName, boolean viewerIsBedrock) {
        if (plugin.flagService() != null) {
            return plugin.flagService().formatPlayerMini(subjectId, subjectName, viewerIsBedrock);
        }
        return plugin.miniMessage().escape(subjectName == null ? "Player" : subjectName);
    }

    public String formatFlaggedPlayerForViewer(UUID subjectId, String subjectName, UUID viewerId) {
        if (plugin.flagService() != null) {
            return plugin.flagService().formatPlayerMiniForViewer(subjectId, subjectName, viewerId);
        }
        return plugin.miniMessage().escape(subjectName == null ? "Player" : subjectName);
    }

    /** Sends an Adventure ActionBar turn/status update to all session participants. */
    public void updateActionBar(GameSession session, UUID privatePlayerId, String title) {
        for (UUID playerId : session.players()) {
            scheduler.runForEntity(playerId, () -> {
                Player player = Bukkit.getPlayer(playerId);
                if (player == null || !inGame(player)) return;
                boolean yourTurn = privatePlayerId != null && privatePlayerId.equals(playerId);
                String turnOwner = privatePlayerId == null
                        ? title
                        : yourTurn
                        ? title
                        : session.playerName(privatePlayerId) + "'s Turn • " + title;
                String raw = yourTurn
                        ? "<bold><#51CF66>✦ YOUR TURN</#51CF66></bold> <dark_gray>•</dark_gray> <#FFD43B>"
                        + plugin.miniMessage().escape(turnOwner) + "</#FFD43B>"
                        : "<#FF922B>⏳</#FF922B> <#74C0FC>" + plugin.miniMessage().escape(turnOwner) + "</#74C0FC>";
                player.sendActionBar(plugin.miniMessage().parse(raw, player));
            }, () -> { });
        }
    }

    /** Replaces the first eight slots with DataComponent-modeled protected game controls and action shortcuts. */
    public void updateGameHotbar(GameSession session, UUID privatePlayerId,
                                 List<MenuOption> options, String actionType) {
        GameModule module = plugin.moduleManager() != null
                ? plugin.moduleManager().getModule(session.moduleId()).orElse(null)
                : null;
        boolean supportsDraw = module != null
                ? module.supportsDrawOffer()
                : (session.moduleId().equals("chess") || session.moduleId().equals("checkers"));
        boolean allowDrawButton = supportsDraw && !session.isComputerOpponent() && session.players().size() >= 2;
        boolean hasPrivateHands = module != null ? module.hasPrivateHands() : "uno".equals(session.moduleId());

        for (UUID playerId : session.players()) {
            scheduler.runForEntity(playerId, () -> {
                Player player = Bukkit.getPlayer(playerId);
                if (player == null || !ensureInventoryCaptured(player, session.sessionId())) return;
                PlayerInventory inventory = player.getInventory();
                boolean supportsItemModel = plugin.viaVersion() == null || plugin.viaVersion().supportsItemModelComponent(playerId);
                boolean isLegacyChat = plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId);
                for (int slot = 0; slot < 8; slot++) inventory.setItem(slot, null);
                inventory.setItem(0, gameControl(player, Material.BARRIER, null, "✕ Forfeit", "Right-click to forfeit match",
                        "forfeit", actionType, "", false, supportsItemModel));
                inventory.setItem(1, gameControl(player, allowDrawButton ? Material.WHITE_BANNER : Material.PAPER,
                        allowDrawButton ? null : Key.key("gamecraft", "gamecraft-control"),
                        allowDrawButton ? "🤝 Offer Draw" : "Match Status",
                        allowDrawButton ? "Offer or accept a draw" : "Open match info dialog",
                        allowDrawButton ? "draw" : "status", actionType, "", false, supportsItemModel));
                boolean bedrock = plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(playerId);
                boolean is2D = plugin.boardService() != null && plugin.boardService().uses2DMode(playerId);
                if (bedrock) {
                    inventory.setItem(2, gameControl(player, Material.PAPER,
                            tableModelKey(session.moduleId()),
                            "🎮 Open Board & Move",
                            "Open the interactive Bedrock board & move form",
                            "bedrock-board", actionType, "", true, supportsItemModel));
                } else if (isLegacyChat) {
                    inventory.setItem(2, gameControl(player, Material.BOOK,
                            null,
                            "💬 Show Moves (Chat)",
                            "Display clickable board actions in chat",
                            "open-2d-board", actionType, "", true, false));
                } else if (is2D) {
                    inventory.setItem(2, gameControl(player, Material.PAPER,
                            tableModelKey(session.moduleId()),
                            "🗺 Open 2D Board",
                            "Open the interactive 2D board dialog",
                            "open-2d-board", actionType, "", true, supportsItemModel));
                } else {
                    inventory.setItem(2, gameControl(player, hasPrivateHands ? Material.PAPER : Material.WRITABLE_BOOK,
                            hasPrivateHands ? Key.key("gamecraft", "uno-draw-pile") : null,
                            hasPrivateHands ? "🃏 My Cards" : "Controls & Help",
                            hasPrivateHands ? "Open your hand screen" : "Show controls dialog",
                            hasPrivateHands ? "open-hand" : "help", actionType, "", false, supportsItemModel));
                }
                if (privatePlayerId == null || privatePlayerId.equals(playerId)) {
                    boolean blackChessSide = "chess".equals(session.moduleId()) && session.seatOf(playerId) == 1;
                    List<MenuOption> actions = options.stream()
                            .filter(option -> hotbarAction(option.id()))
                            .limit(5).toList();
                    for (int index = 0; index < actions.size(); index++) {
                        var option = actions.get(index);
                        inventory.setItem(index + 3, gameControl(player, controlMaterial(option.id()),
                                controlModel(session.moduleId(), option.id(), blackChessSide), option.title(), "Right-click to perform action",
                                "action", actionType, option.id(), true, supportsItemModel));
                    }
                }
                player.updateInventory();
            }, () -> { });
        }
    }

    private ItemStack gameControl(Player viewer, Material material, Key itemModel, String title, String hint,
                                  String control, String actionType, String choice, boolean glint,
                                  boolean supportsItemModel) {
        ItemStack stack = ItemStack.of(material);
        if (itemModel != null && supportsItemModel) {
            stack.setData(DataComponentTypes.ITEM_MODEL, itemModel);
        }
        String colorTag = control.equals("forfeit") ? "<red>" : "<gold>";
        String endTag = control.equals("forfeit") ? "</red>" : "</gold>";
        Component nameComp = plugin.miniMessage()
                .parse("<italic:false>" + colorTag + plugin.miniMessage().escape(title) + endTag + "</italic>", viewer);
        stack.setData(DataComponentTypes.CUSTOM_NAME, nameComp);
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(List.of(
                Component.text(hint, NamedTextColor.GRAY).decoration(TextDecoration.ITALIC, false))));
        if (glint) {
            stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        stack.editPersistentDataContainer(pdc -> {
            pdc.set(gameControlKey, PersistentDataType.STRING, control);
            pdc.set(gameControlTypeKey, PersistentDataType.STRING, actionType);
            if (!choice.isEmpty()) pdc.set(gameControlChoiceKey, PersistentDataType.STRING, choice);
        });
        return stack;
    }

    private static boolean hotbarAction(String id) {
        if (io.github.tis199.gamecraft.mod.board2d.RouletteBoard.operation(id).startsWith("bet:")) {
            return false;
        }
        return !(id.equals("status") || id.equals("board")
                || id.startsWith("selected:") || id.startsWith("promoting:")
                || id.startsWith("square:") || id.startsWith("destination:")
                || id.startsWith("hand:") || id.startsWith("play:")
                || id.startsWith("cell:") || id.startsWith("select:"));
    }

    private static Material controlMaterial(String choice) {
        String rouletteOp = io.github.tis199.gamecraft.mod.board2d.RouletteBoard.operation(choice);
        if (!rouletteOp.isEmpty() && io.github.tis199.gamecraft.mod.board2d.RouletteBoard.actionModel(rouletteOp) != null) {
            return Material.PAPER;
        }
        if (choice.startsWith("promote:") || choice.startsWith("wild:") || choice.startsWith("bet:")
                || choice.equals("roll") || choice.equals("uno") || choice.equals("pass")
                || choice.equals("draw") || choice.equals("buy") || choice.equals("skip")
                || choice.equals("end") || choice.equals("cancel") || choice.equals("cancel-promotion")
                || choice.equals("vback") || choice.equals("rback") || choice.equals("back")
                || choice.equals("hit") || choice.equals("stand") || choice.equals("double")
                || choice.equals("split") || choice.equals("deal") || choice.equals("insurance")
                || choice.equals("surrender")) {
            return Material.PAPER;
        }
        return Material.LIME_DYE;
    }

    private static Key tableModelKey(String gameId) {
        return Key.key("gamecraft", FurnitureManager.tableModelFor(gameId));
    }

    private static Key controlModel(String gameId, String choice, boolean blackChessSide) {
        if ("roulette".equals(gameId) || choice.startsWith("r:")) {
            String model = io.github.tis199.gamecraft.mod.board2d.RouletteBoard.actionModel(
                    io.github.tis199.gamecraft.mod.board2d.RouletteBoard.operation(choice));
            if (model != null) return Key.key("gamecraft", model);
        }
        String chessPrefix = blackChessSide ? "chess-black-" : "chess-white-";
        if (choice.startsWith("bet:")) {
            String amt = choice.substring(4);
            return switch (amt) {
                case "10", "25", "50", "100", "250" -> Key.key("gamecraft", "blackjack-chip-" + amt);
                default -> Key.key("gamecraft", "blackjack-chip-50");
            };
        }
        return switch (choice) {
            case "roll" -> Key.key("gamecraft", "dice");
            case "uno" -> Key.key("gamecraft", "uno-call");
            case "pass" -> Key.key("gamecraft", "uno-pass");
            case "draw" -> "uno".equals(gameId)
                    ? Key.key("gamecraft", "uno-draw-pile")
                    : Key.key("gamecraft", "solitaire-deck");
            case "buy" -> Key.key("gamecraft", "action-buy");
            case "skip" -> Key.key("gamecraft", "action-skip");
            case "end" -> Key.key("gamecraft", "action-end");
            case "cancel", "cancel-promotion", "vback", "rback", "back" -> Key.key("gamecraft", "action-cancel");
            case "hit" -> Key.key("gamecraft", "action-hit");
            case "stand" -> Key.key("gamecraft", "action-stand");
            case "double" -> Key.key("gamecraft", "action-double");
            case "split" -> Key.key("gamecraft", "action-split");
            case "deal" -> Key.key("gamecraft", "action-deal");
            case "insurance" -> Key.key("gamecraft", "action-insurance");
            case "surrender" -> Key.key("gamecraft", "action-surrender");
            case "wild:red" -> Key.key("gamecraft", "uno-wild-red");
            case "wild:yellow" -> Key.key("gamecraft", "uno-wild-yellow");
            case "wild:green" -> Key.key("gamecraft", "uno-wild-green");
            case "wild:blue" -> Key.key("gamecraft", "uno-wild-blue");
            case "promote:q" -> Key.key("gamecraft", chessPrefix + "queen");
            case "promote:r" -> Key.key("gamecraft", chessPrefix + "rook");
            case "promote:b" -> Key.key("gamecraft", chessPrefix + "bishop");
            case "promote:n" -> Key.key("gamecraft", chessPrefix + "knight");
            default -> null;
        };
    }

    private void useGameControl(Player player, ItemStack stack) {
        if (stack == null || stack.getType().isAir()) return;
        var data = stack.getPersistentDataContainer();
        String control = data.get(gameControlKey, PersistentDataType.STRING);
        if (control == null) return;
        GameSession session = getPlayerSession(player.getUniqueId()).orElse(null);
        if (session == null || session.state() != GameSessionState.IN_PROGRESS) return;
        String type = data.get(gameControlTypeKey, PersistentDataType.STRING);
        if (type == null) return;
        player.playSound(CLICK_SOUND);
        switch (control) {
            case "forfeit" -> openForfeitDialog(player, session);
            case "draw" -> {
                if (plugin.boardService().isValidChoice(session.sessionId(), player.getUniqueId(), type, "draw-offer")) {
                    session.sendAction(new GameAction(type, player.getUniqueId(), Map.of("choice", "draw-offer")));
                }
            }
            case "open-hand" -> plugin.boardService().openHand(player, session.sessionId());
            case "open-2d-board" -> plugin.boardService().open2DBoard(player, session.sessionId());
            case "bedrock-board" -> plugin.boardService().openBedrockBoard(player, session.sessionId());
            case "help", "status" -> openHelpDialog(player, session);
            case "action" -> {
                String choice = data.get(gameControlChoiceKey, PersistentDataType.STRING);
                if (choice != null && plugin.boardService().isValidChoice(session.sessionId(), player.getUniqueId(), type, choice)) {
                    session.sendAction(new GameAction(type, player.getUniqueId(), Map.of("choice", choice)));
                }
            }
            default -> { }
        }
    }

    private void openForfeitDialog(Player player, GameSession session) {
        UUID playerId = player.getUniqueId();
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId)) {
            player.sendMessage(plugin.miniMessage().parse("<gold>Forfeit this match?</gold> ", player)
                    .append(plugin.miniMessage().parse("<red><bold>[✓ Click to Forfeit]</bold></red>", player)
                            .clickEvent(ClickEvent.runCommand("/gc forfeit"))));
            return;
        }
        ActionButton confirm = ActionButton.builder(plugin.miniMessage().parse("<red>✕ Forfeit Match</red>", player))
                .tooltip(Component.text("End this match and restore your inventory.", NamedTextColor.GRAY))
                .width(140)
                .action(DialogAction.customClick((view, audience) -> {
                    Player online = Bukkit.getPlayer(playerId);
                    if (online != null) forfeitPlayer(online, "forfeited the match");
                }, DialogMenuService.singleUseOptions()))
                .build();
        ActionButton keepPlaying = ActionButton.builder(Component.text("Keep Playing", NamedTextColor.GREEN))
                .width(140)
                .build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Forfeit Match?", NamedTextColor.GOLD))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(List.of(DialogBody.plainMessage(
                                Component.text("Are you sure you want to forfeit this match? Your saved inventory will be restored immediately.",
                                        NamedTextColor.GRAY))))
                        .build())
                .type(DialogType.confirmation(confirm, keepPlaying)));
        player.showDialog(dialog);
    }

    private void openHelpDialog(Player player, GameSession session) {
        String title = plugin.boardService().currentSceneTitle(session.sessionId());
        var timerCfg = io.github.tis199.gamecraft.api.MatchTimerConfig.fromProperties(session.properties(), session.moduleId());
        String timerLine = "⏱ Timer: " + timerCfg.summaryLabel(session.moduleId());
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(player.getUniqueId())) {
            player.sendMessage(plugin.miniMessage().parse("<gold><bold>✦ GameCraft Match Status:</bold></gold> <aqua>"
                    + plugin.miniMessage().escape(title.isBlank() ? session.moduleId() : title) + "</aqua>", player));
            player.sendMessage(plugin.miniMessage().parse("<yellow>" + plugin.miniMessage().escape(timerLine) + "</yellow>", player));
            player.sendMessage(plugin.miniMessage().parse("<gray>Right-click slot 3 to show moves in chat, use /gc chat to toggle match/global chat, or /gc forfeit to leave.</gray>", player));
            return;
        }
        ItemStack icon = ItemStack.of(Material.PAPER);
        icon.setData(DataComponentTypes.ITEM_MODEL, tableModelKey(session.moduleId()));
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("GameCraft • Match Controls", NamedTextColor.GOLD))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(List.of(
                                DialogBody.item(icon).showTooltip(false).build(),
                                DialogBody.plainMessage(plugin.miniMessage().parse(
                                        "<aqua>" + plugin.miniMessage().escape(title.isBlank() ? "Active game: " + session.moduleId() : title) + "</aqua>", player)),
                                DialogBody.plainMessage(plugin.miniMessage().parse(
                                        "<yellow>" + plugin.miniMessage().escape(timerLine) + "</yellow>", player)),
                                DialogBody.plainMessage(Component.text(
                                        (plugin.boardService() != null && plugin.boardService().uses2DMode(player.getUniqueId()))
                                                ? "Click squares, pieces, cards, or buttons directly inside the 2D Board Dialog to play. "
                                                + "Use hotbar Slot 3 anytime to re-open the 2D board, /gc chat to switch match/global chat, or /gc mode 3d if you have the 3D mod installed."
                                                : "Right-click pieces, cards, dice, or highlighted squares directly on the 3D table to play. "
                                                + "Use your hotbar for shortcuts, /gc chat to toggle match/global chat, or /gc mode 2d to switch to 2D Dialog gameplay anytime.",
                                        NamedTextColor.GRAY))))
                        .build())
                .type(DialogType.notice(ActionButton.builder(Component.text("Back to Game", NamedTextColor.GREEN))
                        .width(140).build())));
        player.showDialog(dialog);
    }

    private void restorePlayerNow(Player player, UUID expectedSessionId) {
        UUID playerId = player.getUniqueId();
        CapturedInventory captured = playerInventories.get(playerId);
        if (captured != null) {
            if (expectedSessionId != null && !captured.sessionId().equals(expectedSessionId)) {
                return;
            }
            if (playerInventories.remove(playerId, captured)) {
                captured.snapshot().restore(player);
                player.getPersistentDataContainer().remove(inventorySnapshotKey);
            }
            return;
        }
        if (expectedSessionId != null && playerToSession.containsKey(playerId)) {
            return;
        }
        byte[] bytes = player.getPersistentDataContainer().get(inventorySnapshotKey, PersistentDataType.BYTE_ARRAY);
        if (bytes != null) {
            try {
                PlayerInventorySnapshot snapshot = PlayerInventorySnapshot.deserialize(bytes);
                snapshot.restore(player);
                player.getPersistentDataContainer().remove(inventorySnapshotKey);
            } catch (IOException | RuntimeException exception) {
                plugin.getLogger().severe("Could not restore a saved GameCraft inventory for "
                        + player.getName() + ": " + exception.getMessage());
            }
        }
    }

    void removeSession(UUID sessionId) {
        GameSessionImpl session;
        UUID temporaryFurnitureToRemove = null;
        synchronized (this) {
            session = sessions.remove(sessionId);
            UUID temporaryFurniture = session == null ? null : temporaryFurnitureBySession.remove(sessionId);
            if (temporaryFurniture != null) {
                Set<UUID> owners = sessionsByTemporaryFurniture.get(temporaryFurniture);
                if (owners != null) {
                    owners.remove(sessionId);
                    if (owners.isEmpty()) {
                        sessionsByTemporaryFurniture.remove(temporaryFurniture);
                        temporaryFurnitureToRemove = temporaryFurniture;
                    }
                }
            }
        }
        if (session != null) {
            if (plugin.boardService() != null) {
                plugin.boardService().clear(sessionId, session.players());
            }
            for (UUID playerId : session.players()) {
                playerToSession.remove(playerId, sessionId);
                if (!plugin.isEnabled()) {
                    Player player = Bukkit.getPlayer(playerId);
                    if (player != null && Bukkit.isOwnedByCurrentRegion(player)) {
                        restorePlayerNow(player, sessionId);
                    }
                } else if (!pendingRespawnRestore.contains(playerId)) {
                    scheduler.runForEntity(playerId, () -> {
                        Player player = Bukkit.getPlayer(playerId);
                        if (player != null) {
                            restorePlayerNow(player, sessionId);
                            if (plugin.luckPerms() != null) plugin.luckPerms().signalContextUpdate(player);
                        }
                    }, () -> { });
                }
            }
            if (temporaryFurnitureToRemove != null && plugin.furniture() != null) {
                plugin.furniture().remove(temporaryFurnitureToRemove);
            }
        }
    }

    void logModuleFailure(String moduleId, String operation, RuntimeException exception) {
        plugin.getLogger().warning("Game module '" + moduleId + "' failed to " + operation + ": "
                + exception.getMessage());
    }

    public void close() {
        for (GameSessionImpl session : new ArrayList<>(sessions.values())) {
            session.cancel();
        }
        for (UUID playerId : new ArrayList<>(playerInventories.keySet())) {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null && Bukkit.isOwnedByCurrentRegion(player)) {
                restorePlayerNow(player, null);
            }
        }
        sessions.clear();
        playerToSession.clear();
        temporaryFurnitureBySession.clear();
        sessionsByTemporaryFurniture.clear();
        pendingRespawnRestore.clear();
    }

    private record CapturedInventory(UUID sessionId, PlayerInventorySnapshot snapshot) { }

    /** Modern binary inventory snapshot using Paper's native ItemStack#serializeAsBytes API. */
    private record PlayerInventorySnapshot(ItemStack[] contents, ItemStack[] armor,
                                           ItemStack[] extra, ItemStack cursor) {
        private static PlayerInventorySnapshot capture(Player player) {
            PlayerInventory inventory = player.getInventory();
            return new PlayerInventorySnapshot(cloneItems(inventory.getStorageContents()),
                    cloneItems(inventory.getArmorContents()), cloneItems(inventory.getExtraContents()),
                    cloneItem(player.getItemOnCursor()));
        }

        private void restore(Player player) {
            PlayerInventory inventory = player.getInventory();
            inventory.setStorageContents(cloneItems(contents));
            inventory.setArmorContents(cloneItems(armor));
            inventory.setExtraContents(cloneItems(extra));
            player.setItemOnCursor(cloneItem(cursor));
            player.updateInventory();
        }

        private byte[] serialize() throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DataOutputStream out = new DataOutputStream(bytes)) {
                out.writeInt(SNAPSHOT_FORMAT_VERSION);
                writeArray(out, contents);
                writeArray(out, armor);
                writeArray(out, extra);
                writeItem(out, cursor);
            }
            return bytes.toByteArray();
        }

        private static PlayerInventorySnapshot deserialize(byte[] bytes) throws IOException {
            try (DataInputStream in = new DataInputStream(new ByteArrayInputStream(bytes))) {
                int version = in.readInt();
                if (version != SNAPSHOT_FORMAT_VERSION) {
                    throw new IOException("Unsupported inventory snapshot format version " + version);
                }
                return new PlayerInventorySnapshot(readArray(in), readArray(in), readArray(in), readItem(in));
            }
        }

        private static void writeArray(DataOutputStream out, ItemStack[] items) throws IOException {
            out.writeInt(items.length);
            for (ItemStack item : items) writeItem(out, item);
        }

        private static ItemStack[] readArray(DataInputStream in) throws IOException {
            int length = in.readInt();
            if (length < 0 || length > 128) throw new IOException("Invalid inventory array size: " + length);
            ItemStack[] items = new ItemStack[length];
            for (int i = 0; i < length; i++) items[i] = readItem(in);
            return items;
        }

        private static void writeItem(DataOutputStream out, ItemStack item) throws IOException {
            if (item == null || item.getType().isAir()) {
                out.writeInt(0);
                return;
            }
            byte[] encoded = item.serializeAsBytes();
            out.writeInt(encoded.length);
            out.write(encoded);
        }

        private static ItemStack readItem(DataInputStream in) throws IOException {
            int length = in.readInt();
            if (length == 0) return null;
            if (length < 0 || length > 1_048_576) throw new IOException("Invalid serialized item length: " + length);
            byte[] encoded = in.readNBytes(length);
            if (encoded.length != length) throw new IOException("Truncated serialized item");
            return ItemStack.deserializeBytes(encoded);
        }

        private static ItemStack[] cloneItems(ItemStack[] source) {
            ItemStack[] copy = new ItemStack[source.length];
            for (int index = 0; index < source.length; index++) copy[index] = cloneItem(source[index]);
            return copy;
        }

        private static ItemStack cloneItem(ItemStack item) { return item == null ? null : item.clone(); }
    }
}
