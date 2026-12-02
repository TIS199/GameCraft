package io.github.tis199.gamecraft.api;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Entry point implemented by a downloadable GameCraft module.
 *
 * <p>Implementations are discovered with {@link java.util.ServiceLoader}.
 * Module code is activated only after its jar has passed manifest and checksum
 * validation. Game rules should remain independent of Bukkit and proxy APIs.</p>
 */
public interface GameModule {
    GameModuleDescriptor descriptor();

    default int minPlayers() {
        return 1;
    }

    default int maxPlayers() {
        return 1;
    }

    default List<String> supportedDifficulties() {
        return List.of();
    }

    default boolean supportsComputer() {
        return false;
    }

    /** Optional display author shown in {@code /gc modules info <id>}. */
    default String author() {
        return "Community";
    }

    /** Optional item model key for this module's 3D table (falls back to {@code table-wood} when unavailable). */
    default String tableModelKey() {
        return "table-wood";
    }

    /** Optional item model key for this module's 3D chair (falls back to {@code chair-chess} when unavailable). */
    default String chairModelKey() {
        return "chair-chess";
    }

    /** Returns {@code true} when this game uses per-viewer private hand options ({@code play:}/{@code hand:}). */
    default boolean hasPrivateHands() {
        return false;
    }

    /** Returns {@code true} when this game supports mutual draw offers via Hotbar Slot 2 / 2D button. */
    default boolean supportsDrawOffer() {
        return false;
    }

    /** Timer presets shown in game setup and room timer dialogs. */
    default List<MatchTimerConfig.Preset> timerPresets() {
        return MatchTimerConfig.presetsForGame(descriptor().id());
    }

    /** Default timeout policy when a timer expires. */
    default MatchTimerConfig.TimeoutBehavior defaultTimeoutBehavior() {
        return MatchTimerConfig.defaultTimeoutBehavior(descriptor().id());
    }

    /** Supported timeout policies selectable by the host. */
    default List<MatchTimerConfig.TimeoutBehavior> supportedTimeoutBehaviors() {
        return MatchTimerConfig.supportedTimeoutBehaviors(descriptor().id());
    }

    /**
     * Optional hook invoked when one participant forfeits or disconnects from a multiplayer match.
     * Return {@code true} if the module handled removing/eliminating that seat itself (keeping remaining
     * participants playing or ending the match with the proper winner); return {@code false} for default handling.
     */
    default boolean onPlayerForfeit(GameSession session, UUID playerId) {
        return false;
    }

    default void onLoad(GameModuleContext context) throws Exception {
    }

    default void onEnable() throws Exception {
    }

    default void onDisable() {
    }

    default void onSessionStart(GameSession session) {
    }

    default void onSessionEnd(GameSession session) {
    }

    /** Optional main menu to display when this module is selected. */
    default Optional<MenuDefinition> menu(UUID playerId) {
        return Optional.empty();
    }

    /** Receives a normalized action, regardless of whether it came from an inventory or a Bedrock form. */
    default void onPlayerAction(GameAction action) {
    }

    /** Supplies a platform-neutral view model for a future game renderer. */
    default Optional<GameRenderView> render(GameSessionView session) {
        return Optional.empty();
    }
}
