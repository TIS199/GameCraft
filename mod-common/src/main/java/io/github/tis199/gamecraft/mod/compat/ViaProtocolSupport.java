package io.github.tis199.gamecraft.mod.compat;

import java.lang.reflect.Method;
import java.util.UUID;

/**
 * Reflection-only ViaVersion / ViaBackwards / ViaRewind / ViaFabric protocol version helper.
 * Detects each connected player's exact client protocol so GameCraft gracefully degrades
 * modern 1.21.6+ Dialogs, 1.21.4+ {@code item_model} components, 1.16+ hex/fonts, and
 * 1.12+ advancement toasts for older Minecraft clients (down to 1.8.x via ViaRewind).
 */
public final class ViaProtocolSupport {
    /** Minecraft 1.21.6 introduced native Dialog screens (protocol 771). */
    public static final int PROTOCOL_NATIVE_DIALOGS = 771;
    /** Minecraft 1.21.4 introduced the {@code minecraft:item_model} component (protocol 769). */
    public static final int PROTOCOL_ITEM_MODEL_COMPONENT = 769;
    /** Minecraft 1.16 introduced 24-bit RGB hex colors and custom resource-pack bitmap fonts (protocol 735). */
    public static final int PROTOCOL_HEX_AND_CUSTOM_FONTS = 735;
    /** Minecraft 1.12 introduced Advancement Toast packets (protocol 335). */
    public static final int PROTOCOL_ADVANCEMENT_TOASTS = 335;

    private static volatile boolean missingClass;
    private static volatile ClassLoader customClassLoader;
    private static volatile Object viaApi;
    private static volatile Method getPlayerVersionMethod;

    private ViaProtocolSupport() { }

    /** Allows platforms with isolated plugin classloaders (e.g. Paper) to supply ViaVersion's classloader. */
    public static void registerClassLoader(ClassLoader loader) {
        if (loader != null) {
            customClassLoader = loader;
            missingClass = false;
        }
    }

    public static boolean isAvailable() {
        return resolveApi() != null;
    }

    private static Object resolveApi() {
        Object api = viaApi;
        if (api != null) return api;
        if (missingClass) return null;
        ClassLoader cl = customClassLoader != null ? customClassLoader : ViaProtocolSupport.class.getClassLoader();
        try {
            Class<?> viaClass = Class.forName("com.viaversion.viaversion.api.Via", true, cl);
            Object resolved = viaClass.getMethod("getAPI").invoke(null);
            if (resolved != null) {
                Class<?> viaApiInterface = Class.forName("com.viaversion.viaversion.api.ViaAPI", false, viaClass.getClassLoader());
                getPlayerVersionMethod = viaApiInterface.getMethod("getPlayerVersion", UUID.class);
                viaApi = resolved;
                return resolved;
            }
        } catch (ClassNotFoundException | NoClassDefFoundError | NoSuchMethodException ignored) {
            missingClass = true;
        } catch (Throwable ignored) {
            // ViaVersion may still be booting; allow retry
        }
        return null;
    }

    /**
     * Returns the player's Minecraft network protocol number from ViaVersion, or {@code -1} if ViaVersion
     * is not installed or does not track this player (meaning native server protocol).
     */
    public static int playerProtocol(UUID playerId) {
        if (playerId == null) return -1;
        Object api = resolveApi();
        Method method = getPlayerVersionMethod;
        if (api == null || method == null) return -1;
        try {
            Object raw = method.invoke(api, playerId);
            if (raw instanceof Integer ver && ver > 0) return ver;
        } catch (Throwable ignored) { }
        return -1;
    }

    public static boolean supportsNativeDialogs(int protocol) {
        return protocol < 0 || protocol >= PROTOCOL_NATIVE_DIALOGS;
    }

    public static boolean supportsItemModelComponent(int protocol) {
        return protocol < 0 || protocol >= PROTOCOL_ITEM_MODEL_COMPONENT;
    }

    public static boolean supportsHexAndCustomFonts(int protocol) {
        return protocol < 0 || protocol >= PROTOCOL_HEX_AND_CUSTOM_FONTS;
    }

    public static boolean supportsAdvancementToasts(int protocol) {
        return protocol < 0 || protocol >= PROTOCOL_ADVANCEMENT_TOASTS;
    }

    public static boolean supportsNativeDialogs(UUID playerId) {
        return supportsNativeDialogs(playerProtocol(playerId));
    }

    public static boolean supportsItemModelComponent(UUID playerId) {
        return supportsItemModelComponent(playerProtocol(playerId));
    }

    public static boolean supportsHexAndCustomFonts(UUID playerId) {
        return supportsHexAndCustomFonts(playerProtocol(playerId));
    }

    public static boolean supportsAdvancementToasts(UUID playerId) {
        return supportsAdvancementToasts(playerProtocol(playerId));
    }

    /** Human-readable Minecraft release label for common protocol versions (ViaVersion/Backwards/Rewind). */
    public static String describeProtocol(int protocol) {
        if (protocol < 0) return "Native";
        if (protocol >= 775) return "26.x (p" + protocol + ")";
        return switch (protocol) {
            case 774 -> "1.21.11";
            case 773 -> "1.21.9/10";
            case 772 -> "1.21.7/8";
            case 771 -> "1.21.6";
            case 770 -> "1.21.5";
            case 769 -> "1.21.4";
            case 768 -> "1.21.2/3";
            case 767 -> "1.21/1.21.1";
            case 766 -> "1.20.5/6";
            case 765 -> "1.20.3/4";
            case 764 -> "1.20.2";
            case 763 -> "1.20/1.20.1";
            case 762 -> "1.19.4";
            case 761 -> "1.19.3";
            case 760 -> "1.19.1/2";
            case 759 -> "1.19";
            case 758 -> "1.18.2";
            case 757 -> "1.18/1.18.1";
            case 756 -> "1.17.1";
            case 755 -> "1.17";
            case 754 -> "1.16.4/5";
            case 753 -> "1.16.3";
            case 751 -> "1.16.2";
            case 736 -> "1.16.1";
            case 735 -> "1.16";
            case 578 -> "1.15.2";
            case 498 -> "1.14.4";
            case 404 -> "1.13.2";
            case 340 -> "1.12.2";
            case 316 -> "1.11.2";
            case 210 -> "1.10.2";
            case 110 -> "1.9.4";
            case 47 -> "1.8.x";
            default -> {
                if (protocol < 47) yield "1.7.x (p" + protocol + ")";
                if (protocol < 335) yield "1.8-1.11 (p" + protocol + ")";
                if (protocol < 735) yield "1.12-1.15 (p" + protocol + ")";
                if (protocol < 769) yield "1.16-1.21.3 (p" + protocol + ")";
                yield "p" + protocol;
            }
        };
    }
}
