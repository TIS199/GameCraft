package io.github.tis199.gamecraft.mod.compat;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Reflection-only LuckPerms 5.x integration for Fabric &amp; NeoForge servers (also reusable anywhere LuckPerms API is present).
 * Queries LuckPerms' in-memory {@code User.getCachedData().getPermissionData().checkPermission(node)} without blocking.
 */
public final class ModLuckPermsBridge {
    private static volatile boolean missingClass;
    private static volatile Object luckPermsApi;
    private static volatile Method getUserManagerMethod;
    private static volatile Method getUserMethod;
    private static volatile Method getCachedDataMethod;
    private static volatile Method getPermissionDataMethod;
    private static volatile Method checkPermissionMethod;
    private static volatile Method getPrimaryGroupMethod;

    private ModLuckPermsBridge() { }

    public static boolean isAvailable() {
        return api() != null;
    }

    private static Object api() {
        Object cached = luckPermsApi;
        if (cached != null) return cached;
        if (missingClass) return null;
        try {
            Class<?> provider = Class.forName("net.luckperms.api.LuckPermsProvider");
            ClassLoader lpCl = provider.getClassLoader();
            Object resolved = provider.getMethod("get").invoke(null);
            if (resolved == null) return null;
            Class<?> lpInterface = Class.forName("net.luckperms.api.LuckPerms", false, lpCl);
            Class<?> umInterface = Class.forName("net.luckperms.api.model.user.UserManager", false, lpCl);
            Class<?> userInterface = Class.forName("net.luckperms.api.model.user.User", false, lpCl);
            Class<?> cachedInterface = Class.forName("net.luckperms.api.cacheddata.CachedDataManager", false, lpCl);
            Class<?> permInterface = Class.forName("net.luckperms.api.cacheddata.CachedPermissionData", false, lpCl);
            getUserManagerMethod = lpInterface.getMethod("getUserManager");
            getUserMethod = umInterface.getMethod("getUser", UUID.class);
            getCachedDataMethod = userInterface.getMethod("getCachedData");
            getPermissionDataMethod = cachedInterface.getMethod("getPermissionData");
            checkPermissionMethod = permInterface.getMethod("checkPermission", String.class);
            getPrimaryGroupMethod = userInterface.getMethod("getPrimaryGroup");
            luckPermsApi = resolved;
            return resolved;
        } catch (ClassNotFoundException | NoClassDefFoundError | NoSuchMethodException ignored) {
            missingClass = true;
            return null;
        } catch (Throwable ignored) {
            // LuckPerms may still be initializing; allow retry on subsequent call
            return null;
        }
    }

    /**
     * Checks a LuckPerms permission node for an online player.
     *
     * @return {@code Boolean.TRUE} if explicitly granted, {@code Boolean.FALSE} if explicitly denied,
     *         or {@code null} if LuckPerms is absent, user is not cached, or permission is undefined (caller uses default).
     */
    public static Boolean checkCachedPermission(UUID playerId, String node) {
        if (playerId == null || node == null || node.isBlank()) return null;
        Object lp = api();
        if (lp == null) return null;
        try {
            Object userManager = getUserManagerMethod.invoke(lp);
            if (userManager == null) return null;
            Object user = getUserMethod.invoke(userManager, playerId);
            if (user == null) return null;
            Object cachedData = getCachedDataMethod.invoke(user);
            if (cachedData == null) return null;
            Object permData = getPermissionDataMethod.invoke(cachedData);
            if (permData == null) return null;
            Object tristate = checkPermissionMethod.invoke(permData, node);
            if (tristate == null) return null;
            String name = tristate.toString();
            if ("TRUE".equalsIgnoreCase(name)) return Boolean.TRUE;
            if ("FALSE".equalsIgnoreCase(name)) return Boolean.FALSE;
            return null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** Convenience permission resolver combining LuckPerms cached permission with a platform fallback default. */
    public static boolean hasPermission(UUID playerId, String node, boolean fallbackDefault) {
        Boolean lp = checkCachedPermission(playerId, node);
        return lp != null ? lp : fallbackDefault;
    }

    /** Reads a player's LuckPerms primary group name from cache, or empty string if unavailable. */
    public static String primaryGroup(UUID playerId) {
        if (playerId == null) return "";
        Object lp = api();
        if (lp == null) return "";
        try {
            Object userManager = getUserManagerMethod.invoke(lp);
            Object user = userManager == null ? null : getUserMethod.invoke(userManager, playerId);
            if (user == null) return "";
            Object res = getPrimaryGroupMethod.invoke(user);
            return res == null ? "" : res.toString();
        } catch (Throwable ignored) {
            return "";
        }
    }
}
