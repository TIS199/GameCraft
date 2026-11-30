package io.github.tis199.gamecraft.paper.integration;

import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.RegisteredServiceProvider;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

/**
 * Pure-reflection LuckPerms 5.x optimization &amp; dynamic context integration for Paper/Folia.
 *
 * <ul>
 *   <li>Registers a live {@code ContextCalculator<Player>} pushing {@code gamecraft:in-game}, {@code gamecraft:game},
 *       {@code gamecraft:mode}, and {@code gamecraft:in-match-chat} contexts so server admins can assign dynamic
 *       LuckPerms rules/groups/permissions during matches.</li>
 *   <li>Provides fast cached permission &amp; metadata lookups via LuckPerms' in-memory {@code User.getCachedData()},
 *       falling back seamlessly to standard Bukkit {@code Permissible#hasPermission} when LuckPerms is absent.</li>
 * </ul>
 */
public final class LuckPermsService implements AutoCloseable {
    private static final List<String> KNOWN_GAMES = List.of(
            "chess", "checkers", "ludo", "chinese-checkers", "monopoly", "uno", "solitaire", "sudoku", "blackjack");

    private final GameCraftPlugin plugin;
    private Object luckPermsApi;
    private Object contextManager;
    private Object registeredCalculator;
    private Method getContextManagerMethod;
    private Method getUserManagerMethod;
    private Method registerCalculatorMethod;
    private Method unregisterCalculatorMethod;
    private Method signalContextUpdateMethod;
    private Method getUserMethod;
    private Method getCachedDataMethod;
    private Method getPermissionDataMethod;
    private Method checkPermissionMethod;
    private Method getPrimaryGroupMethod;
    private boolean hooked;

    public LuckPermsService(GameCraftPlugin plugin) {
        this.plugin = plugin;
        if (plugin.getConfig().getBoolean("integrations.luckperms.enabled", true)) {
            initLuckPerms();
        }
    }

    public boolean isHooked() {
        return hooked;
    }

    private void initLuckPerms() {
        Plugin lpPlugin = Bukkit.getPluginManager().getPlugin("LuckPerms");
        if (lpPlugin == null || !lpPlugin.isEnabled()) return;
        try {
            ClassLoader cl = lpPlugin.getClass().getClassLoader();
            Class<?> apiClass = Class.forName("net.luckperms.api.LuckPerms", false, cl);
            RegisteredServiceProvider<?> rsp = Bukkit.getServicesManager().getRegistration(apiClass);
            if (rsp == null) return;
            luckPermsApi = rsp.getProvider();
            if (luckPermsApi == null) return;

            Class<?> cmInterface = Class.forName("net.luckperms.api.context.ContextManager", false, cl);
            Class<?> calcIface = Class.forName("net.luckperms.api.context.ContextCalculator", false, cl);
            Class<?> umInterface = Class.forName("net.luckperms.api.model.user.UserManager", false, cl);
            Class<?> userInterface = Class.forName("net.luckperms.api.model.user.User", false, cl);
            Class<?> cachedInterface = Class.forName("net.luckperms.api.cacheddata.CachedDataManager", false, cl);
            Class<?> permInterface = Class.forName("net.luckperms.api.cacheddata.CachedPermissionData", false, cl);

            getContextManagerMethod = apiClass.getMethod("getContextManager");
            getUserManagerMethod = apiClass.getMethod("getUserManager");
            registerCalculatorMethod = cmInterface.getMethod("registerCalculator", calcIface);
            unregisterCalculatorMethod = cmInterface.getMethod("unregisterCalculator", calcIface);
            signalContextUpdateMethod = cmInterface.getMethod("signalContextUpdate", Object.class);
            getUserMethod = umInterface.getMethod("getUser", UUID.class);
            getCachedDataMethod = userInterface.getMethod("getCachedData");
            getPermissionDataMethod = cachedInterface.getMethod("getPermissionData");
            checkPermissionMethod = permInterface.getMethod("checkPermission", String.class);
            getPrimaryGroupMethod = userInterface.getMethod("getPrimaryGroup");

            hooked = true;
            if (plugin.getConfig().getBoolean("integrations.luckperms.register-contexts", true)) {
                registerContextCalculator(cl, calcIface);
            }
            plugin.getLogger().info("LuckPerms detected; cached permission optimization"
                    + (registeredCalculator != null ? " and live ContextCalculator" : "") + " enabled.");
        } catch (Throwable ex) {
            plugin.getLogger().warning("LuckPerms detected, but integration could not initialize: " + ex.getMessage());
        }
    }

    private void registerContextCalculator(ClassLoader cl, Class<?> calcIface) {
        try {
            Class<?> consumerIface = Class.forName("net.luckperms.api.context.ContextConsumer", false, cl);
            Method acceptMethod = consumerIface.getMethod("accept", String.class, String.class);
            Class<?> immCtxSetClass = Class.forName("net.luckperms.api.context.ImmutableContextSet", false, cl);
            Class<?> builderIface = Class.forName("net.luckperms.api.context.ImmutableContextSet$Builder", false, cl);
            Method builderMethod = immCtxSetClass.getMethod("builder");
            Method addMethod = builderIface.getMethod("add", String.class, String.class);
            Method buildMethod = builderIface.getMethod("build");

            InvocationHandler handler = (proxy, method, args) -> {
                String name = method.getName();
                if ("calculate".equals(name) && args != null && args.length == 2 && args[0] instanceof Player player) {
                    Object consumer = args[1];
                    pushPlayerContexts(player, (k, v) -> {
                        try { acceptMethod.invoke(consumer, k, v); } catch (Throwable ignored) { }
                    });
                    return null;
                }
                if ("estimatePotentialContexts".equals(name)) {
                    Object builder = builderMethod.invoke(null);
                    addMethod.invoke(builder, "gamecraft:in-game", "true");
                    addMethod.invoke(builder, "gamecraft:in-game", "false");
                    addMethod.invoke(builder, "gamecraft:in-match-chat", "true");
                    addMethod.invoke(builder, "gamecraft:in-match-chat", "false");
                    addMethod.invoke(builder, "gamecraft:mode", "2d");
                    addMethod.invoke(builder, "gamecraft:mode", "3d");
                    addMethod.invoke(builder, "gamecraft:mode", "bedrock");
                    for (String g : KNOWN_GAMES) addMethod.invoke(builder, "gamecraft:game", g);
                    return buildMethod.invoke(builder);
                }
                if ("equals".equals(name) && args != null && args.length == 1) return proxy == args[0];
                if ("hashCode".equals(name)) return System.identityHashCode(proxy);
                if ("toString".equals(name)) return "GameCraftLuckPermsContextCalculator";
                return null;
            };

            Object calculator = Proxy.newProxyInstance(cl, new Class<?>[]{calcIface}, handler);
            Object cm = getContextManagerMethod.invoke(luckPermsApi);
            if (cm != null) {
                registerCalculatorMethod.invoke(cm, calculator);
                this.contextManager = cm;
                this.registeredCalculator = calculator;
            }
        } catch (Throwable ex) {
            plugin.getLogger().fine("Could not register LuckPerms ContextCalculator: " + ex.getMessage());
        }
    }

    private void pushPlayerContexts(Player player, java.util.function.BiConsumer<String, String> out) {
        UUID id = player.getUniqueId();
        GameSession active = plugin.services() != null && plugin.services().sessions() != null
                ? plugin.services().sessions().getPlayerSession(id)
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS).orElse(null)
                : null;
        out.accept("gamecraft:in-game", Boolean.toString(active != null));
        if (active != null) {
            out.accept("gamecraft:game", active.moduleId().toLowerCase(Locale.ROOT));
        }
        boolean bedrock = plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(id);
        boolean is2D = plugin.boardService() != null && plugin.boardService().uses2DMode(id);
        out.accept("gamecraft:mode", bedrock ? "bedrock" : (is2D ? "2d" : "3d"));
        boolean inMatchChat = plugin.matchChatService() != null && plugin.matchChatService().isInMatchChat(id);
        out.accept("gamecraft:in-match-chat", Boolean.toString(inMatchChat));
    }

    /** Notifies LuckPerms to invalidate cached contexts for a player when their GameCraft state changes. */
    public void signalContextUpdate(Player player) {
        if (!hooked || contextManager == null || signalContextUpdateMethod == null || player == null) return;
        try {
            signalContextUpdateMethod.invoke(contextManager, player);
        } catch (Throwable ignored) { }
    }

    /**
     * Fast permission check using LuckPerms' in-memory cached permission table when enabled,
     * seamlessly falling back to Bukkit's {@link CommandSender#hasPermission(String)}.
     */
    public boolean hasPermission(CommandSender sender, String node) {
        if (sender == null || node == null || node.isBlank()) return false;
        if (!(sender instanceof Player player)) return sender.hasPermission(node);
        if (hooked && plugin.getConfig().getBoolean("integrations.luckperms.optimize-permission-checks", true)) {
            Boolean lp = checkLuckPermsCached(player.getUniqueId(), node);
            if (lp != null) return lp;
        }
        return player.hasPermission(node);
    }

    public boolean canPlayGame(Player player, String gameId) {
        if (player == null) return false;
        if (!hasPermission(player, "gamecraft.use")) return false;
        if (gameId == null || gameId.isBlank()) return true;
        String specific = "gamecraft.play." + gameId.toLowerCase(Locale.ROOT);
        if (hooked && plugin.getConfig().getBoolean("integrations.luckperms.optimize-permission-checks", true)) {
            Boolean explicit = checkLuckPermsCached(player.getUniqueId(), specific);
            if (explicit != null) return explicit;
            Boolean wild = checkLuckPermsCached(player.getUniqueId(), "gamecraft.play.*");
            if (wild != null) return wild;
        }
        if (player.isPermissionSet(specific)) return player.hasPermission(specific);
        return player.hasPermission("gamecraft.play.*");
    }

    /** Reads a player's LuckPerms primary group (or empty string if absent). */
    public String primaryGroup(UUID playerId) {
        if (!hooked || luckPermsApi == null || getUserManagerMethod == null || playerId == null) return "";
        try {
            Object um = getUserManagerMethod.invoke(luckPermsApi);
            Object user = um == null ? null : getUserMethod.invoke(um, playerId);
            if (user == null) return "";
            Object g = getPrimaryGroupMethod.invoke(user);
            return g == null ? "" : g.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }

    private Boolean checkLuckPermsCached(UUID playerId, String node) {
        if (luckPermsApi == null || getUserManagerMethod == null) return null;
        try {
            Object um = getUserManagerMethod.invoke(luckPermsApi);
            Object user = um == null ? null : getUserMethod.invoke(um, playerId);
            if (user == null) return null;
            Object cached = getCachedDataMethod.invoke(user);
            Object permData = cached == null ? null : getPermissionDataMethod.invoke(cached);
            Object tristate = permData == null ? null : checkPermissionMethod.invoke(permData, node);
            if (tristate == null) return null;
            String val = tristate.toString();
            if ("TRUE".equalsIgnoreCase(val)) return Boolean.TRUE;
            if ("FALSE".equalsIgnoreCase(val)) return Boolean.FALSE;
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    @Override
    public void close() {
        if (contextManager != null && registeredCalculator != null && unregisterCalculatorMethod != null) {
            try {
                unregisterCalculatorMethod.invoke(contextManager, registeredCalculator);
            } catch (Throwable ignored) { }
        }
        registeredCalculator = null;
        contextManager = null;
        luckPermsApi = null;
        hooked = false;
    }
}
