package io.github.tis199.gamecraft.paper.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.mojang.brigadier.tree.LiteralCommandNode;
import io.github.tis199.gamecraft.api.GameAction;
import io.github.tis199.gamecraft.api.GameLocation;
import io.github.tis199.gamecraft.api.GameModule;
import io.github.tis199.gamecraft.api.GameSession;
import io.github.tis199.gamecraft.api.GameSessionState;
import io.github.tis199.gamecraft.api.MatchTimerConfig;
import io.github.tis199.gamecraft.mod.config.RouletteSetup;
import io.github.tis199.gamecraft.mod.flag.CountryCatalog;
import io.github.tis199.gamecraft.mod.manifest.ManifestData;
import io.github.tis199.gamecraft.mod.stats.ProfileStatsStore;
import io.github.tis199.gamecraft.paper.GameCraftPlugin;
import io.github.tis199.gamecraft.paper.furniture.FurnitureManager;
import io.github.tis199.gamecraft.paper.menu.DialogMenuService;
import io.github.tis199.gamecraft.paper.module.GameModuleManager;
import io.github.tis199.gamecraft.paper.session.GameRoomManager;
import io.github.tis199.gamecraft.paper.session.GameSessionManagerImpl;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.input.DialogInput;
import io.papermc.paper.registry.data.dialog.input.SingleOptionDialogInput;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;

/** Modern Paper Brigadier command tree & native PaperMC Dialog setup flow. */
public final class GameCraftCommand {
    private static final String PREFIX =
            "<dark_gray>[</dark_gray><gradient:#FFB703:#FB8500><bold>✦ GameCraft</bold></gradient><dark_gray>]</dark_gray> ";
    private static final List<String> OFFICIAL_GAMES = List.of(
            "chess", "checkers", "ludo", "chinese-checkers",
            "monopoly", "uno", "solitaire", "sudoku", "blackjack", "roulette");

    private final GameCraftPlugin plugin;
    private final FurnitureManager furniture;
    private final GameSessionManagerImpl sessions;
    private final DialogMenuService dialogs;
    private final GameRoomManager rooms;
    private final Map<UUID, Long> lastChoiceNanos = new ConcurrentHashMap<>();

    public GameCraftCommand(GameCraftPlugin plugin, FurnitureManager furniture, GameSessionManagerImpl sessions,
                            DialogMenuService dialogs, GameRoomManager rooms) {
        this.plugin = plugin;
        this.furniture = furniture;
        this.sessions = sessions;
        this.dialogs = dialogs;
        this.rooms = rooms;
    }

    /** Builds the Paper Brigadier command tree registered on LifecycleEvents.COMMANDS. */
    public LiteralCommandNode<CommandSourceStack> buildCommand() {
        return Commands.literal("gamecraft")
                .executes(ctx -> { help(ctx.getSource().getSender()); return Command.SINGLE_SUCCESS; })
                .then(Commands.literal("help")
                        .executes(ctx -> { help(ctx.getSource().getSender()); return Command.SINGLE_SUCCESS; }))
                .then(Commands.literal("status")
                        .executes(ctx -> { status(ctx.getSource().getSender()); return Command.SINGLE_SUCCESS; }))
                .then(Commands.literal("worlds")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> { worldsInfo(ctx.getSource().getSender()); return Command.SINGLE_SUCCESS; }))
                .then(Commands.literal("modules")
                        .executes(ctx -> { listModules(ctx.getSource().getSender(), null); return Command.SINGLE_SUCCESS; })
                        .then(Commands.literal("list")
                                .executes(ctx -> { listModules(ctx.getSource().getSender(), null); return Command.SINGLE_SUCCESS; }))
                        .then(Commands.literal("official")
                                .executes(ctx -> { listModules(ctx.getSource().getSender(), GameModuleManager.ModuleOrigin.OFFICIAL); return Command.SINGLE_SUCCESS; }))
                        .then(Commands.literal("thirdparty")
                                .executes(ctx -> { listModules(ctx.getSource().getSender(), GameModuleManager.ModuleOrigin.THIRD_PARTY); return Command.SINGLE_SUCCESS; }))
                        .then(Commands.literal("info")
                                .then(Commands.argument("moduleId", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestDiscoveredModules(b))
                                        .executes(ctx -> {
                                            showModuleInfo(ctx.getSource().getSender(), StringArgumentType.getString(ctx, "moduleId"));
                                            return Command.SINGLE_SUCCESS;
                                        })))
                        .then(Commands.literal("reload")
                                .requires(src -> hasPerm(src.getSender(), "gamecraft.admin"))
                                .executes(ctx -> {
                                    plugin.reloadConfig();
                                    String msg = plugin.moduleManager().reloadModules();
                                    tell(ctx.getSource().getSender(), "<#51CF66>✓ " + safe(msg) + "</#51CF66>");
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("thirdparty")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.admin"))
                        .executes(ctx -> { thirdPartyStatus(ctx.getSource().getSender()); return Command.SINGLE_SUCCESS; })
                        .then(Commands.literal("status")
                                .executes(ctx -> { thirdPartyStatus(ctx.getSource().getSender()); return Command.SINGLE_SUCCESS; }))
                        .then(Commands.literal("list")
                                .executes(ctx -> { listModules(ctx.getSource().getSender(), GameModuleManager.ModuleOrigin.THIRD_PARTY); return Command.SINGLE_SUCCESS; }))
                        .then(Commands.literal("enable")
                                .executes(ctx -> { setThirdPartyEnabled(ctx.getSource().getSender(), true); return Command.SINGLE_SUCCESS; }))
                        .then(Commands.literal("disable")
                                .executes(ctx -> { setThirdPartyEnabled(ctx.getSource().getSender(), false); return Command.SINGLE_SUCCESS; }))
                        .then(Commands.literal("allow")
                                .then(Commands.argument("moduleId", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestThirdPartyIds(b))
                                        .executes(ctx -> {
                                            modifyThirdPartyList(ctx.getSource().getSender(), StringArgumentType.getString(ctx, "moduleId"), "allow");
                                            return Command.SINGLE_SUCCESS;
                                        })))
                        .then(Commands.literal("block")
                                .then(Commands.argument("moduleId", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestThirdPartyIds(b))
                                        .executes(ctx -> {
                                            modifyThirdPartyList(ctx.getSource().getSender(), StringArgumentType.getString(ctx, "moduleId"), "block");
                                            return Command.SINGLE_SUCCESS;
                                        })))
                        .then(Commands.literal("unblock")
                                .then(Commands.argument("moduleId", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestWords(b, plugin.moduleManager().thirdPartyBlockedIds()))
                                        .executes(ctx -> {
                                            modifyThirdPartyList(ctx.getSource().getSender(), StringArgumentType.getString(ctx, "moduleId"), "unblock");
                                            return Command.SINGLE_SUCCESS;
                                        })))
                        .then(Commands.literal("reload")
                                .executes(ctx -> {
                                    plugin.reloadConfig();
                                    String msg = plugin.moduleManager().reloadModules();
                                    tell(ctx.getSource().getSender(), "<#51CF66>✓ " + safe(msg) + "</#51CF66>");
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("games")
                        .executes(ctx -> { listModules(ctx.getSource().getSender(), null); return Command.SINGLE_SUCCESS; }))
                .then(Commands.literal("menu")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), this::openLobbyDialog);
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("play")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), this::openLobbyDialog);
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("game", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestGames(builder))
                                .executes(ctx -> {
                                    String gameId = StringArgumentType.getString(ctx, "game").toLowerCase(Locale.ROOT);
                                    requirePlayer(ctx.getSource().getSender(), player -> {
                                        GameModule module = plugin.moduleManager().getModule(gameId).orElse(null);
                                        if (module == null) {
                                            tell(player, "<red>Game not found.</red> <gray>Use <yellow>/gc play</yellow> to browse installed games.</gray>");
                                        } else {
                                            openGameSetupDialog(player, module);
                                        }
                                    });
                                    return Command.SINGLE_SUCCESS;
                                })
                                .then(Commands.argument("mode", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestWords(builder, List.of("solo", "computer", "room")))
                                        .executes(ctx -> {
                                            String game = StringArgumentType.getString(ctx, "game");
                                            String mode = StringArgumentType.getString(ctx, "mode");
                                            requirePlayer(ctx.getSource().getSender(), p -> directPlay(p, game, mode, "medium", -1, 0));
                                            return Command.SINGLE_SUCCESS;
                                        })
                                        .then(Commands.argument("difficulty", StringArgumentType.word())
                                                .suggests((ctx, builder) -> suggestWords(builder, List.of("easy", "medium", "hard", "expert")))
                                                .executes(ctx -> {
                                                    String game = StringArgumentType.getString(ctx, "game");
                                                    String mode = StringArgumentType.getString(ctx, "mode");
                                                    String diff = StringArgumentType.getString(ctx, "difficulty");
                                                    requirePlayer(ctx.getSource().getSender(), p -> directPlay(p, game, mode, diff, -1, 0));
                                                    return Command.SINGLE_SUCCESS;
                                                })
                                                .then(Commands.argument("seats", IntegerArgumentType.integer(1, 10))
                                                        .executes(ctx -> {
                                                            String game = StringArgumentType.getString(ctx, "game");
                                                            String mode = StringArgumentType.getString(ctx, "mode");
                                                            String diff = StringArgumentType.getString(ctx, "difficulty");
                                                            int seats = IntegerArgumentType.getInteger(ctx, "seats");
                                                            requirePlayer(ctx.getSource().getSender(), p -> directPlay(p, game, mode, diff, seats, 0));
                                                            return Command.SINGLE_SUCCESS;
                                                        })
                                                        .then(Commands.argument("seat", IntegerArgumentType.integer(0, 9))
                                                                .executes(ctx -> {
                                                                    String game = StringArgumentType.getString(ctx, "game");
                                                                    String mode = StringArgumentType.getString(ctx, "mode");
                                                                    String diff = StringArgumentType.getString(ctx, "difficulty");
                                                                    int seats = IntegerArgumentType.getInteger(ctx, "seats");
                                                                    int seat = IntegerArgumentType.getInteger(ctx, "seat");
                                                                    requirePlayer(ctx.getSource().getSender(), p -> directPlay(p, game, mode, diff, seats, seat));
                                                                    return Command.SINGLE_SUCCESS;
                                                                })))))))
                .then(Commands.literal("invite")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), this::openRoomDialog);
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("player", StringArgumentType.greedyString())
                                .suggests((ctx, builder) -> suggestOnlinePlayers(builder))
                                .executes(ctx -> {
                                    String target = StringArgumentType.getString(ctx, "player").trim();
                                    requirePlayer(ctx.getSource().getSender(), player -> {
                                        try { rooms.invite(player, target); }
                                        catch (IllegalArgumentException | IllegalStateException ex) { tell(player, ex.getMessage()); }
                                    });
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("accept")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), this::openInvitationsDialog);
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("host", StringArgumentType.greedyString())
                                .suggests((ctx, builder) -> suggestOnlinePlayers(builder))
                                .executes(ctx -> {
                                    String host = StringArgumentType.getString(ctx, "host").trim();
                                    requirePlayer(ctx.getSource().getSender(), player -> {
                                        try {
                                            if (rooms.accept(player, host)) {
                                                openRoomDialog(player);
                                            }
                                        } catch (IllegalArgumentException | IllegalStateException ex) {
                                            tell(player, ex.getMessage());
                                        }
                                    });
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("start")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), player -> {
                                try { rooms.start(player); }
                                catch (IllegalArgumentException | IllegalStateException ex) { tell(player, ex.getMessage()); }
                            });
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("cancel")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), player -> {
                                try { rooms.cancel(player); }
                                catch (IllegalArgumentException | IllegalStateException ex) { tell(player, ex.getMessage()); }
                            });
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("room")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), player -> {
                                rooms.show(player);
                                openRoomDialog(player);
                            });
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("timer")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), p -> handleTimerCommand(p, null, null));
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("spec", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of(
                                        "unlimited", "off", "1+0", "2+1", "3+0", "3+2", "5+0", "5+3", "10+0", "10+5", "15+10",
                                        "15s", "20s", "30s", "45s", "60s", "90s", "5m", "10m")))
                                .executes(ctx -> {
                                    String spec = StringArgumentType.getString(ctx, "spec");
                                    requirePlayer(ctx.getSource().getSender(), p -> handleTimerCommand(p, spec, null));
                                    return Command.SINGLE_SUCCESS;
                                })
                                .then(Commands.argument("behavior", StringArgumentType.word())
                                        .suggests((ctx, b) -> suggestWords(b, List.of("eliminate", "auto-move", "skip-turn", "draw-card")))
                                        .executes(ctx -> {
                                            String spec = StringArgumentType.getString(ctx, "spec");
                                            String behavior = StringArgumentType.getString(ctx, "behavior");
                                            requirePlayer(ctx.getSource().getSender(), p -> handleTimerCommand(p, spec, behavior));
                                            return Command.SINGLE_SUCCESS;
                                        }))))
                .then(Commands.literal("forfeit")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), this::forfeit);
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("sit")
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), player -> {
                                if (!furniture.sitNearest(player)) tell(player, "<gray>No GameCraft chair is nearby.</gray>");
                            });
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("stand")
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), player -> furniture.stand(player.getUniqueId()));
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("reload")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.admin"))
                        .executes(ctx -> {
                            plugin.reloadGameCraft();
                            tell(ctx.getSource().getSender(), "<green>✓ GameCraft settings reloaded.</green>");
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("enable")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.admin"))
                        .then(Commands.argument("module", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestAllKnownGames(builder, false))
                                .executes(ctx -> {
                                    setModule(ctx.getSource().getSender(), StringArgumentType.getString(ctx, "module"), true);
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("disable")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.admin"))
                        .then(Commands.argument("module", StringArgumentType.word())
                                .suggests((ctx, builder) -> suggestGames(builder))
                                .executes(ctx -> {
                                    setModule(ctx.getSource().getSender(), StringArgumentType.getString(ctx, "module"), false);
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("furniture")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.admin"))
                        .then(Commands.literal("table")
                                .then(Commands.argument("game", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestAllKnownGames(builder, false))
                                        .executes(ctx -> {
                                            String game = StringArgumentType.getString(ctx, "game").toLowerCase(Locale.ROOT);
                                            requirePlayer(ctx.getSource().getSender(), p -> placeFurnitureTable(p, game));
                                            return Command.SINGLE_SUCCESS;
                                        })))
                        .then(Commands.literal("chair")
                                .executes(ctx -> {
                                    requirePlayer(ctx.getSource().getSender(), p -> placeFurnitureChair(p, null));
                                    return Command.SINGLE_SUCCESS;
                                })
                                .then(Commands.argument("game", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestAllKnownGames(builder, false))
                                        .executes(ctx -> {
                                            String game = StringArgumentType.getString(ctx, "game").toLowerCase(Locale.ROOT);
                                            requirePlayer(ctx.getSource().getSender(), p -> placeFurnitureChair(p, game));
                                            return Command.SINGLE_SUCCESS;
                                        })))
                        .then(Commands.literal("give")
                                .then(Commands.literal("table")
                                        .then(Commands.argument("game", StringArgumentType.word())
                                                .suggests((ctx, builder) -> suggestAllKnownGames(builder, false))
                                                .executes(ctx -> {
                                                    String game = StringArgumentType.getString(ctx, "game").toLowerCase(Locale.ROOT);
                                                    requirePlayer(ctx.getSource().getSender(), p -> giveTableItem(p, game, p));
                                                    return Command.SINGLE_SUCCESS;
                                                })
                                                .then(Commands.argument("player", StringArgumentType.greedyString())
                                                        .suggests((ctx, builder) -> suggestOnlinePlayers(builder))
                                                        .executes(ctx -> {
                                                            String game = StringArgumentType.getString(ctx, "game").toLowerCase(Locale.ROOT);
                                                            Player target = Bukkit.getPlayerExact(StringArgumentType.getString(ctx, "player").trim());
                                                            if (target == null) tell(ctx.getSource().getSender(), "<red>That player is not online.</red>");
                                                            else giveTableItem(ctx.getSource().getSender(), game, target);
                                                            return Command.SINGLE_SUCCESS;
                                                        }))))
                                .then(Commands.literal("chair")
                                        .then(Commands.argument("game", StringArgumentType.word())
                                                .suggests((ctx, builder) -> suggestAllKnownGames(builder, false))
                                                .executes(ctx -> {
                                                    String game = StringArgumentType.getString(ctx, "game").toLowerCase(Locale.ROOT);
                                                    requirePlayer(ctx.getSource().getSender(), p -> giveChairItem(p, game, p));
                                                    return Command.SINGLE_SUCCESS;
                                                })
                                                .then(Commands.argument("player", StringArgumentType.greedyString())
                                                        .suggests((ctx, builder) -> suggestOnlinePlayers(builder))
                                                        .executes(ctx -> {
                                                            String game = StringArgumentType.getString(ctx, "game").toLowerCase(Locale.ROOT);
                                                            Player target = Bukkit.getPlayerExact(StringArgumentType.getString(ctx, "player").trim());
                                                            if (target == null) tell(ctx.getSource().getSender(), "<red>That player is not online.</red>");
                                                            else giveChairItem(ctx.getSource().getSender(), game, target);
                                                            return Command.SINGLE_SUCCESS;
                                                        }))))
                                .then(Commands.argument("game", StringArgumentType.word())
                                        .suggests((ctx, builder) -> suggestAllKnownGames(builder, false))
                                        .executes(ctx -> {
                                            String game = StringArgumentType.getString(ctx, "game").toLowerCase(Locale.ROOT);
                                            requirePlayer(ctx.getSource().getSender(), p -> giveTableItem(p, game, p));
                                            return Command.SINGLE_SUCCESS;
                                        })
                                        .then(Commands.argument("player", StringArgumentType.greedyString())
                                                .suggests((ctx, builder) -> suggestOnlinePlayers(builder))
                                                .executes(ctx -> {
                                                    String game = StringArgumentType.getString(ctx, "game").toLowerCase(Locale.ROOT);
                                                    String targetName = StringArgumentType.getString(ctx, "player").trim();
                                                    Player target = Bukkit.getPlayerExact(targetName);
                                                    if (target == null) {
                                                        tell(ctx.getSource().getSender(), "<red>That player is not online.</red>");
                                                    } else {
                                                        giveTableItem(ctx.getSource().getSender(), game, target);
                                                    }
                                                    return Command.SINGLE_SUCCESS;
                                                }))))
                        .then(Commands.literal("remove")
                                .executes(ctx -> {
                                    requirePlayer(ctx.getSource().getSender(), this::removeLookedAtFurniture);
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("mode")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.mode.switch"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), p -> handleModeSwitch(p, null));
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("mode", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of("2d", "3d", "auto")))
                                .executes(ctx -> {
                                    String m = StringArgumentType.getString(ctx, "mode");
                                    requirePlayer(ctx.getSource().getSender(), p -> handleModeSwitch(p, m));
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("flag")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.flag.change"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), p -> handleFlagCommand(p, null));
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("country", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> {
                                    String rem = b.getRemainingLowerCase();
                                    CountryCatalog.POPULAR_CODES.stream()
                                            .filter(c -> c.toLowerCase(Locale.ROOT).startsWith(rem))
                                            .forEach(b::suggest);
                                    return b.buildFuture();
                                })
                                .executes(ctx -> {
                                    String q = StringArgumentType.getString(ctx, "country");
                                    requirePlayer(ctx.getSource().getSender(), p -> handleFlagCommand(p, q));
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(buildLeaderboardCommand("leaderboard"))
                .then(buildLeaderboardCommand("lb"))
                .then(buildLeaderboardCommand("top"))
                .then(Commands.literal("stats")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.use"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), p -> handleStatsCommand(p, null));
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("player", StringArgumentType.greedyString())
                                .suggests((ctx, b) -> suggestOnlinePlayers(b))
                                .executes(ctx -> {
                                    String target = StringArgumentType.getString(ctx, "player").trim();
                                    requirePlayer(ctx.getSource().getSender(), p -> handleStatsCommand(p, target));
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("chat")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.chat.toggle"))
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), p -> handleChatCommand(p, null));
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("channel", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of("match", "global")))
                                .executes(ctx -> {
                                    String ch = StringArgumentType.getString(ctx, "channel");
                                    requirePlayer(ctx.getSource().getSender(), p -> handleChatCommand(p, ch));
                                    return Command.SINGLE_SUCCESS;
                                })))
                .then(Commands.literal("news")
                        .executes(ctx -> { handleNewsCommand(ctx.getSource().getSender()); return Command.SINGLE_SUCCESS; }))
                .then(Commands.literal("pack")
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), this::handlePackCommand);
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("clientmod")
                        .executes(ctx -> {
                            requirePlayer(ctx.getSource().getSender(), p -> {
                                if (plugin.featureDialogs() != null) plugin.featureDialogs().openClientModDialog(p);
                            });
                            return Command.SINGLE_SUCCESS;
                        }))
                .then(Commands.literal("update")
                        .requires(src -> hasPerm(src.getSender(), "gamecraft.admin"))
                        .executes(ctx -> { handleUpdateCheck(ctx.getSource().getSender()); return Command.SINGLE_SUCCESS; })
                        .then(Commands.literal("check")
                                .executes(ctx -> { handleUpdateCheck(ctx.getSource().getSender()); return Command.SINGLE_SUCCESS; }))
                        .then(Commands.literal("core")
                                .executes(ctx -> { handleUpdateCore(ctx.getSource().getSender(), "latest"); return Command.SINGLE_SUCCESS; })
                                .then(Commands.argument("version", StringArgumentType.word())
                                        .executes(ctx -> {
                                            handleUpdateCore(ctx.getSource().getSender(), StringArgumentType.getString(ctx, "version"));
                                            return Command.SINGLE_SUCCESS;
                                        })))
                        .then(Commands.literal("module")
                                .then(Commands.argument("moduleId", StringArgumentType.word())
                                        .suggests((ctx, b) -> {
                                            List<String> list = new ArrayList<>();
                                            list.add("all");
                                            list.addAll(OFFICIAL_GAMES);
                                            return suggestWords(b, list);
                                        })
                                        .executes(ctx -> {
                                            handleUpdateModule(ctx.getSource().getSender(),
                                                    StringArgumentType.getString(ctx, "moduleId"), "latest");
                                            return Command.SINGLE_SUCCESS;
                                        })
                                        .then(Commands.argument("version", StringArgumentType.word())
                                                .executes(ctx -> {
                                                    handleUpdateModule(ctx.getSource().getSender(),
                                                            StringArgumentType.getString(ctx, "moduleId"),
                                                            StringArgumentType.getString(ctx, "version"));
                                                    return Command.SINGLE_SUCCESS;
                                                })))))
                .then(Commands.literal("_choice")
                        .requires(src -> src.getSender() instanceof Player p
                                && sessions.getPlayerSession(p.getUniqueId()).isPresent())
                        .then(Commands.argument("session", StringArgumentType.word())
                                .then(Commands.argument("actionType", StringArgumentType.word())
                                        .then(Commands.argument("choice", StringArgumentType.greedyString())
                                                .executes(ctx -> {
                                                    requirePlayer(ctx.getSource().getSender(), p -> handleInternalChoice(
                                                            p,
                                                            StringArgumentType.getString(ctx, "session"),
                                                            StringArgumentType.getString(ctx, "actionType"),
                                                            StringArgumentType.getString(ctx, "choice")));
                                                    return Command.SINGLE_SUCCESS;
                                                })))))
                .then(Commands.literal("_c")
                        .requires(src -> src.getSender() instanceof Player p
                                && sessions.getPlayerSession(p.getUniqueId()).isPresent())
                        .then(Commands.argument("choice", StringArgumentType.greedyString())
                                .executes(ctx -> {
                                    requirePlayer(ctx.getSource().getSender(), p -> handleCompactChoice(
                                            p, StringArgumentType.getString(ctx, "choice")));
                                    return Command.SINGLE_SUCCESS;
                                })))
                .build();
    }

    private com.mojang.brigadier.builder.LiteralArgumentBuilder<CommandSourceStack> buildLeaderboardCommand(String alias) {
        return Commands.literal(alias)
                .requires(src -> hasPerm(src.getSender(), "gamecraft.leaderboard"))
                .executes(ctx -> {
                    requirePlayer(ctx.getSource().getSender(), p -> openLeaderboardCmd(p, "overall", "elo"));
                    return Command.SINGLE_SUCCESS;
                })
                .then(Commands.argument("game", StringArgumentType.word())
                        .suggests((ctx, b) -> suggestAllKnownGames(b, true))
                        .executes(ctx -> {
                            String g = StringArgumentType.getString(ctx, "game");
                            requirePlayer(ctx.getSource().getSender(), p -> openLeaderboardCmd(p, g, "elo"));
                            return Command.SINGLE_SUCCESS;
                        })
                        .then(Commands.argument("sort", StringArgumentType.word())
                                .suggests((ctx, b) -> suggestWords(b, List.of("elo", "wins", "winrate", "streak")))
                                .executes(ctx -> {
                                    String g = StringArgumentType.getString(ctx, "game");
                                    String s = StringArgumentType.getString(ctx, "sort");
                                    requirePlayer(ctx.getSource().getSender(), p -> openLeaderboardCmd(p, g, s));
                                    return Command.SINGLE_SUCCESS;
                                })));
    }

    /** Opens the main native PaperMC Dialog lobby for choosing games, invites, and rooms. */
    public void openLobbyDialog(Player player) {
        openLobbyDialog(player, false);
    }

    public void openLobbyDialog(Player player, boolean skipCountryPrompt) {
        UUID playerId = player.getUniqueId();
        if (plugin.viaVersion() != null && plugin.viaVersion().isLegacyBlocked(playerId)) {
            tell(player, "<red>Please join on Minecraft 1.21.6+ to play GameCraft on this server.</red>");
            return;
        }
        if (plugin.worldService() != null) {
            var worldCheck = plugin.worldService().checkPlayerWorld(player, null);
            if (!worldCheck.allowed()) {
                tell(player, "<red>" + safe(worldCheck.reason()) + "</red>");
                return;
            }
        }
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId)
                && plugin.legacyChatRenderer() != null) {
            plugin.legacyChatRenderer().showLegacyLobby(player);
            return;
        }
        if (!skipCountryPrompt && plugin.flagService() != null && plugin.flagService().needsFirstTimeCountryPrompt(player)
                && plugin.featureDialogs() != null) {
            plugin.featureDialogs().openCountryPicker(player, "", 0, true);
            return;
        }
        List<GameModule> available = plugin.moduleManager().loadedModules().stream()
                .sorted(Comparator.comparing(module -> module.descriptor().displayName())).toList();
        int pendingInvites = rooms.pendingInvites(player).size();
        GameRoomManager.RoomView currentRoom = rooms.roomView(player);
        boolean modReady = plugin.boardService() != null && plugin.boardService().isClientModReady(playerId);
        boolean bedrockReady = plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(playerId);
        boolean using2D = plugin.boardService() != null && plugin.boardService().uses2DMode(playerId);
        String flaggedSelf = plugin.flagService() != null
                ? plugin.flagService().formatPlayerMiniForViewer(playerId, player.getName(), playerId)
                : safe(player.getName());

        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(parse(player,
                "<#ADB5BD>Player:</#ADB5BD> " + flaggedSelf + "\n"
                        + (bedrockReady
                        ? "<#63E6BE>✓ Bedrock / Geyser 3D + Forms ready.</#63E6BE> <gray>(Bedrock resource pack required)</gray>"
                        : modReady
                        ? "<#51CF66>✓ 3D Client Mod connected</#51CF66> <dark_gray>•</dark_gray> <#FFD43B>Active View: "
                        + (using2D ? "2D Dialog" : "3D Tabletop") + "</#FFD43B> <gray>(Switch anytime via /gc mode)</gray>"
                        : "<#63E6BE>✓ 2D Dialog Gameplay Ready!</#63E6BE> <gray>No client mod needed — play all games in 2D, or install the optional 3D mod via /gc clientmod.</gray>"))));
        if (currentRoom != null) {
            body.add(DialogBody.plainMessage(parse(player, "<aqua>Active room:</aqua> <white>"
                    + safe(capitalize(currentRoom.gameId())) + "</white> <gray>(" + currentRoom.joined() + "/"
                    + currentRoom.capacity() + " players)</gray>")));
        }
        if (available.isEmpty()) {
            body.add(DialogBody.plainMessage(parse(player,
                    "<gray>No game modules are installed yet. Use <yellow>/gc update module all</yellow> or copy module JARs into <yellow>plugins/GameCraft/modules/</yellow>.</gray>")));
        }

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(ActionButton.builder(parse(player, pendingInvites == 0
                        ? "<aqua>✉ Invitations</aqua>"
                        : "<gold>✉ Invitations (" + pendingInvites + ")</gold>"))
                .tooltip(Component.text(pendingInvites == 0
                        ? "View multiplayer invitations from friends."
                        : "You have " + pendingInvites + " pending room invitation(s).", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current != null) openInvitationsDialog(current);
                }, DialogMenuService.singleUseOptions()))
                .build());

        buttons.add(ActionButton.builder(parse(player, currentRoom == null
                        ? "<yellow>★ Room & Lobby</yellow>"
                        : "<green>★ My Room (" + currentRoom.joined() + "/" + currentRoom.capacity() + ")</green>"))
                .tooltip(Component.text("Invite players, inspect seats, start, or leave a multiplayer room.", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current != null) openRoomDialog(current);
                }, DialogMenuService.singleUseOptions()))
                .build());

        if (hasPerm(player, "gamecraft.leaderboard")) {
            buttons.add(ActionButton.builder(parse(player, "<#FFD43B>🏆 Leaderboards</#FFD43B>"))
                    .tooltip(Component.text("View ELO rankings, wins, streaks, and player country flags.", NamedTextColor.GRAY))
                    .width(150)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player current = Bukkit.getPlayer(playerId);
                        if (current != null && hasPerm(current, "gamecraft.leaderboard") && plugin.featureDialogs() != null) {
                            plugin.featureDialogs().openLeaderboard(current, "overall", ProfileStatsStore.LeaderboardSort.ELO, 0);
                        }
                    }, DialogMenuService.singleUseOptions()))
                    .build());
        }

        buttons.add(ActionButton.builder(parse(player, "<#63E6BE>🌍 Profile & Flag</#63E6BE>"))
                .tooltip(Component.text("Inspect your stats or change your GameCraft country flag.", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current != null && plugin.featureDialogs() != null) {
                        plugin.featureDialogs().openProfileStats(current, current.getUniqueId(), current.getName());
                    }
                }, DialogMenuService.singleUseOptions()))
                .build());

        if (modReady && !bedrockReady && hasPerm(player, "gamecraft.mode.switch")
                && (using2D || (plugin.boardService() != null && plugin.boardService().is2DGameplayEnabled()))) {
            buttons.add(ActionButton.builder(parse(player, using2D
                            ? "<#74C0FC>🎲 Switch to 3D Mode</#74C0FC>"
                            : "<#74C0FC>🗺 Switch to 2D Mode</#74C0FC>"))
                    .tooltip(Component.text("Your 3D mod is installed — switch freely between 2D Dialogs and 3D Tables!", NamedTextColor.GRAY))
                    .width(150)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player current = Bukkit.getPlayer(playerId);
                        if (current != null && hasPerm(current, "gamecraft.mode.switch")) {
                            handleModeSwitch(current, using2D ? "3d" : "2d");
                            openLobbyDialog(current, true);
                        }
                    }, DialogMenuService.singleUseOptions()))
                    .build());
        } else if (!modReady && !bedrockReady) {
            buttons.add(ActionButton.builder(parse(player, "<#E599F7>⬇ Get 3D Client Mod</#E599F7>"))
                    .tooltip(Component.text("Optional Fabric/NeoForge mod for animated 3D tables, pieces & cards.", NamedTextColor.GRAY))
                    .width(150)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player current = Bukkit.getPlayer(playerId);
                        if (current != null && plugin.featureDialogs() != null) {
                            plugin.featureDialogs().openClientModDialog(current);
                        }
                    }, DialogMenuService.singleUseOptions()))
                    .build());
        }

        for (GameModule module : available) {
            String moduleId = module.descriptor().id();
            boolean isThirdParty = plugin.moduleManager().originOf(moduleId) == GameModuleManager.ModuleOrigin.THIRD_PARTY;
            Component tooltip = parse(player, "<white>" + safe(module.descriptor().description())
                    + "</white>\n<gray>Players: " + module.minPlayers() + "–" + module.maxPlayers()
                    + (module.supportsComputer() ? " • Computer available" : "")
                    + (isThirdParty ? " • 3rd-Party by " + safe(module.author()) : "") + "</gray>");
            String btnLbl = isThirdParty
                    ? "<#E599F7><bold>" + safe(module.descriptor().displayName()) + "</bold></#E599F7> <dark_gray>[3P]</dark_gray>"
                    : "<yellow><bold>" + safe(module.descriptor().displayName()) + "</bold></yellow>";
            buttons.add(ActionButton.builder(parse(player, btnLbl))
                    .tooltip(tooltip)
                    .width(150)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player current = Bukkit.getPlayer(playerId);
                        GameModule resolved = plugin.moduleManager().getModule(moduleId).orElse(null);
                        if (current != null && resolved != null) openGameSetupDialog(current, resolved);
                    }, DialogMenuService.singleUseOptions()))
                    .build());
        }

        ActionButton close = ActionButton.builder(Component.text("Close", NamedTextColor.GRAY)).width(120).build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(parse(player, "<gold><bold>✦ GameCraft Lobby</bold></gold>"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(body)
                        .build())
                .type(DialogType.multiAction(buttons)
                        .columns(2)
                        .exitAction(close)
                        .build()));
        dialogs.show(playerId, dialog);
    }

    /** Single-screen native PaperMC Dialog form with DialogBody.item + DialogInput controls for match setup. */
    private void openGameSetupDialog(Player player, GameModule module) {
        UUID playerId = player.getUniqueId();
        String gameId = module.descriptor().id();
        if (plugin.luckPerms() != null && !plugin.luckPerms().canPlayGame(player, gameId)) {
            tell(player, "<red>You do not have permission to play " + safe(module.descriptor().displayName()) + ".</red>");
            return;
        }
        if (plugin.worldService() != null) {
            var worldCheck = plugin.worldService().checkPlayerWorld(player, gameId);
            if (!worldCheck.allowed()) {
                tell(player, "<red>" + safe(worldCheck.reason()) + "</red>");
                return;
            }
        }
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId)
                && plugin.legacyChatRenderer() != null) {
            plugin.legacyChatRenderer().showLegacyGameSetup(player, module);
            return;
        }

        ItemStack preview = ItemStack.of(Material.PAPER);
        preview.setData(DataComponentTypes.ITEM_MODEL, tableModelKey(gameId));

        List<DialogBody> body = List.of(
                DialogBody.item(preview)
                        .description(DialogBody.plainMessage(parse(player, "<white>" + safe(module.descriptor().description()) + "</white>")))
                        .showTooltip(false)
                        .build());

        List<DialogInput> inputs = new ArrayList<>();

        // 1. Mode single-option selector
        List<SingleOptionDialogInput.OptionEntry> modeEntries = new ArrayList<>();
        if (module.minPlayers() <= 1) {
            modeEntries.add(SingleOptionDialogInput.OptionEntry.create("solo",
                    Component.text("Solo", NamedTextColor.GREEN), modeEntries.isEmpty()));
        }
        if (module.supportsComputer()) {
            modeEntries.add(SingleOptionDialogInput.OptionEntry.create("computer",
                    Component.text("vs Computer", NamedTextColor.LIGHT_PURPLE), modeEntries.isEmpty()));
        }
        if (module.maxPlayers() >= 2) {
            modeEntries.add(SingleOptionDialogInput.OptionEntry.create("room",
                    Component.text("Multiplayer Room", NamedTextColor.AQUA), modeEntries.isEmpty()));
        }
        if (modeEntries.isEmpty()) {
            tell(player, "<red>This game module does not provide a playable mode.</red>");
            return;
        }
        if (modeEntries.size() > 1) {
            inputs.add(DialogInput.singleOption("mode", Component.text("Mode", NamedTextColor.GOLD), modeEntries)
                    .width(220)
                    .build());
        }

        // 2. Seat count slider when game supports variable player counts
        if (module.maxPlayers() > module.minPlayers()) {
            int defaultSeats = Math.max(2, module.minPlayers());
            inputs.add(DialogInput.numberRange("seats", Component.text("Total Seats", NamedTextColor.YELLOW),
                            (float) module.minPlayers(), (float) module.maxPlayers())
                    .step(1.0f)
                    .initial((float) Math.min(defaultSeats, module.maxPlayers()))
                    .width(220)
                    .build());
        }

        // 3. Difficulty selector
        List<String> difficulties = module.supportedDifficulties();
        if (difficulties.isEmpty()) difficulties = List.of("medium");
        if (difficulties.size() > 1) {
            List<SingleOptionDialogInput.OptionEntry> diffEntries = new ArrayList<>();
            for (String diff : difficulties) {
                diffEntries.add(SingleOptionDialogInput.OptionEntry.create(diff,
                        Component.text(capitalize(diff), NamedTextColor.AQUA), diff.equalsIgnoreCase("medium")));
            }
            inputs.add(DialogInput.singleOption("difficulty", Component.text("Difficulty", NamedTextColor.AQUA), diffEntries)
                    .width(220)
                    .build());
        }

        // 4. Side / Color selector for games with distinct piece colors
        if (gameId.equals("chess") || gameId.equals("checkers") || gameId.equals("ludo")
                || gameId.equals("chinese-checkers") || gameId.equals("monopoly")) {
            List<SingleOptionDialogInput.OptionEntry> seatEntries = new ArrayList<>();
            seatEntries.add(SingleOptionDialogInput.OptionEntry.create("random",
                    parse(player, "<light_purple>🎲 Random</light_purple>"), true));
            switch (gameId) {
                case "chess" -> {
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("0", parse(player, "<white>♔ White</white>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("1", parse(player, "<gray>♚ Black</gray>"), false));
                }
                case "checkers" -> {
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("0", Component.text("● Red", NamedTextColor.RED), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("1", Component.text("● Black", NamedTextColor.GRAY), false));
                }
                case "ludo" -> {
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("0", Component.text("● Red", NamedTextColor.RED), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("1", Component.text("● Yellow", NamedTextColor.YELLOW), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("2", Component.text("● Blue", NamedTextColor.AQUA), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("3", Component.text("● Green", NamedTextColor.GREEN), false));
                }
                case "chinese-checkers" -> {
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("0", parse(player, "<red>★ Red</red>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("1", parse(player, "<yellow>★ Yellow</yellow>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("2", parse(player, "<aqua>★ Blue</aqua>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("3", parse(player, "<green>★ Green</green>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("4", parse(player, "<light_purple>★ Purple</light_purple>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("5", parse(player, "<gold>★ Orange</gold>"), false));
                }
                case "monopoly" -> {
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("0", parse(player, "<red>🎩 Red</red>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("1", parse(player, "<aqua>🎩 Blue</aqua>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("2", parse(player, "<yellow>🎩 Yellow</yellow>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("3", parse(player, "<green>🎩 Green</green>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("4", parse(player, "<white>🎩 White</white>"), false));
                    seatEntries.add(SingleOptionDialogInput.OptionEntry.create("5", parse(player, "<light_purple>🎩 Purple</light_purple>"), false));
                }
                default -> { }
            }
            inputs.add(DialogInput.singleOption("seat", Component.text("Your Side / Color", NamedTextColor.YELLOW), seatEntries)
                    .width(220)
                    .build());
        }

        // 5. Ludo 2v2 team toggle
        if (gameId.equals("ludo")) {
            inputs.add(DialogInput.bool("teams", Component.text("2 vs 2 Team Mode (4 seats)", NamedTextColor.GOLD))
                    .initial(false)
                    .build());
        }

        // 5b. Blackjack host customizations
        if (gameId.equals("blackjack")) {
            inputs.add(DialogInput.singleOption("bj_rounds", parse(player, "<gold>🎰 Match Rounds</gold>"), List.of(
                    SingleOptionDialogInput.OptionEntry.create("3", Component.text("3 Rounds (Quick)", NamedTextColor.GREEN), false),
                    SingleOptionDialogInput.OptionEntry.create("5", Component.text("5 Rounds (Standard)", NamedTextColor.YELLOW), true),
                    SingleOptionDialogInput.OptionEntry.create("10", Component.text("10 Rounds (Casino)", NamedTextColor.AQUA), false),
                    SingleOptionDialogInput.OptionEntry.create("15", Component.text("15 Rounds (Extended)", NamedTextColor.LIGHT_PURPLE), false),
                    SingleOptionDialogInput.OptionEntry.create("20", Component.text("20 Rounds (Marathon)", NamedTextColor.GOLD), false)
            )).width(220).build());

            inputs.add(DialogInput.singleOption("bj_bankroll", parse(player, "<gold>💰 Starting Bankroll</gold>"), List.of(
                    SingleOptionDialogInput.OptionEntry.create("250", Component.text("$250 Chips", NamedTextColor.GREEN), false),
                    SingleOptionDialogInput.OptionEntry.create("500", Component.text("$500 Chips", NamedTextColor.YELLOW), false),
                    SingleOptionDialogInput.OptionEntry.create("1000", Component.text("$1,000 Chips (Standard)", NamedTextColor.AQUA), true),
                    SingleOptionDialogInput.OptionEntry.create("2500", Component.text("$2,500 High Roller", NamedTextColor.GOLD), false)
            )).width(220).build());

            inputs.add(DialogInput.singleOption("bj_soft17", Component.text("Dealer Soft 17 Rule", NamedTextColor.AQUA), List.of(
                    SingleOptionDialogInput.OptionEntry.create("stand", Component.text("Dealer Stands on Soft 17 (S17)", NamedTextColor.GREEN), true),
                    SingleOptionDialogInput.OptionEntry.create("hit", Component.text("Dealer Hits Soft 17 (H17)", NamedTextColor.YELLOW), false)
            )).width(220).build());

            inputs.add(DialogInput.singleOption("bj_decks", Component.text("Card Shoe Size", NamedTextColor.AQUA), List.of(
                    SingleOptionDialogInput.OptionEntry.create("2", Component.text("2-Deck Pitch", NamedTextColor.GREEN), false),
                    SingleOptionDialogInput.OptionEntry.create("4", Component.text("4-Deck Shoe", NamedTextColor.YELLOW), false),
                    SingleOptionDialogInput.OptionEntry.create("6", Component.text("6-Deck Casino Shoe", NamedTextColor.AQUA), true),
                    SingleOptionDialogInput.OptionEntry.create("8", Component.text("8-Deck Grand Shoe", NamedTextColor.LIGHT_PURPLE), false)
            )).width(220).build());

            inputs.add(DialogInput.bool("bj_surrender", Component.text("Allow Late Surrender (Half Bet Back)", NamedTextColor.YELLOW))
                    .initial(true)
                    .build());
        }

        boolean roulette = RouletteSetup.GAME.equals(gameId);
        if (roulette) inputs.addAll(rouletteInputs(Map.of()));

        // 6. Match timer preset selector
        List<MatchTimerConfig.Preset> timerPresets = module.timerPresets();
        List<SingleOptionDialogInput.OptionEntry> timerEntries = new ArrayList<>();
        for (int i = 0; i < timerPresets.size(); i++) {
            MatchTimerConfig.Preset p = timerPresets.get(i);
            timerEntries.add(SingleOptionDialogInput.OptionEntry.create(p.id(),
                    Component.text(p.label(), i == 0 ? NamedTextColor.GREEN : NamedTextColor.YELLOW), i == 0));
        }
        if (!roulette) inputs.add(DialogInput.singleOption("timer", parse(player, "<gold>⏱ Timer / Clock</gold>"), timerEntries)
                .width(220)
                .build());

        // 7. Timeout behavior selector
        List<MatchTimerConfig.TimeoutBehavior> timeoutBehaviors = module.supportedTimeoutBehaviors();
        MatchTimerConfig.TimeoutBehavior defaultBehavior = module.defaultTimeoutBehavior();
        if (!roulette && timeoutBehaviors.size() > 1) {
            List<SingleOptionDialogInput.OptionEntry> behaviorEntries = new ArrayList<>();
            for (MatchTimerConfig.TimeoutBehavior b : timeoutBehaviors) {
                behaviorEntries.add(SingleOptionDialogInput.OptionEntry.create(b.id(),
                        Component.text(MatchTimerConfig.timeoutBehaviorLabel(gameId, b), NamedTextColor.AQUA),
                        b == defaultBehavior));
            }
            inputs.add(DialogInput.singleOption("timeout", Component.text("On Time Out", NamedTextColor.RED), behaviorEntries)
                    .width(220)
                    .build());
        }

        String defaultMode = modeEntries.get(0).id();
        String defaultDifficulty = difficulties.contains("medium") ? "medium" : difficulties.get(0);

        ActionButton confirm = ActionButton.builder(Component.text("Play / Create Room", NamedTextColor.GREEN))
                .tooltip(Component.text("Launch match or create a multiplayer lobby with these settings.", NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current == null || !current.isOnline()) return;
                    String mode = view.getText("mode");
                    if (mode == null || mode.isBlank()) mode = defaultMode;

                    Float rawSeats = view.getFloat("seats");
                    int seats = mode.equals("solo") ? 1
                            : rawSeats != null ? Math.round(rawSeats)
                            : Math.max(2, module.minPlayers());
                    if (!mode.equals("solo") && seats < 2) seats = Math.max(2, module.minPlayers());
                    seats = Math.max(module.minPlayers(), Math.min(module.maxPlayers(), seats));

                    boolean teamMode = Boolean.TRUE.equals(view.getBoolean("teams")) && gameId.equals("ludo") && !mode.equals("solo");
                    if (teamMode) seats = 4;

                    String diff = view.getText("difficulty");
                    if (diff == null || diff.isBlank()) diff = defaultDifficulty;

                    String rawSeat = view.getText("seat");
                    int hostSeat = 0;
                    if ("random".equals(rawSeat)) {
                        hostSeat = ThreadLocalRandom.current().nextInt(Math.max(1, seats));
                    } else if (rawSeat != null && !rawSeat.isBlank()) {
                        try { hostSeat = Math.min(seats - 1, Math.max(0, Integer.parseInt(rawSeat))); }
                        catch (NumberFormatException ignored) { hostSeat = 0; }
                    }

                    String timerRaw = view.getText("timer");
                    String timeoutRaw = view.getText("timeout");
                    MatchTimerConfig.TimeoutBehavior behavior = MatchTimerConfig.TimeoutBehavior.parse(timeoutRaw);
                    MatchTimerConfig timerConfig = MatchTimerConfig.unlimited();
                    try {
                        timerConfig = MatchTimerConfig.parseSpec(gameId, timerRaw, behavior);
                    } catch (IllegalArgumentException ignored) { }

                    Map<String, String> extras = new HashMap<>();
                    if (gameId.equals("blackjack")) {
                        String bjRounds = view.getText("bj_rounds");
                        String bjBankroll = view.getText("bj_bankroll");
                        String bjSoft17 = view.getText("bj_soft17");
                        String bjDecks = view.getText("bj_decks");
                        Boolean bjSurrender = view.getBoolean("bj_surrender");
                        if (bjRounds != null && !bjRounds.isBlank()) extras.put("bj-rounds", bjRounds);
                        if (bjBankroll != null && !bjBankroll.isBlank()) extras.put("bj-bankroll", bjBankroll);
                        if (bjSoft17 != null && !bjSoft17.isBlank()) extras.put("bj-soft17", bjSoft17);
                        if (bjDecks != null && !bjDecks.isBlank()) extras.put("bj-decks", bjDecks);
                        if (bjSurrender != null) extras.put("bj-surrender", Boolean.toString(bjSurrender));
                    }

                    if (roulette) extras.putAll(RouletteSetup.fromDialog(view::getText));
                    launchFromSetup(current, module, mode, seats, diff, hostSeat, teamMode, timerConfig, extras);
                }, DialogMenuService.singleUseOptions()))
                .build();

        ActionButton back = ActionButton.builder(parse(player, "<gray>← Back</gray>"))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current != null) openLobbyDialog(current);
                }, DialogMenuService.singleUseOptions()))
                .build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(parse(player, "<gold><bold>✦ " + safe(module.descriptor().displayName()) + " Setup</bold></gold>"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(body)
                        .inputs(inputs)
                        .build())
                .type(DialogType.confirmation(confirm, back)));
        dialogs.show(playerId, dialog);
    }

    private void launchFromSetup(Player player, GameModule module, String mode, int seats,
                                 String difficulty, int hostSeat, boolean teamMode,
                                 MatchTimerConfig timerConfig, Map<String, String> extraProperties) {
        MatchTimerConfig resolvedTimer = timerConfig == null ? MatchTimerConfig.unlimited() : timerConfig;
        if (mode.equals("room")) {
            try {
                rooms.create(player, module, seats, difficulty, teamMode, hostSeat, resolvedTimer, extraProperties);
                openRoomDialog(player);
            } catch (IllegalArgumentException | IllegalStateException exception) {
                tell(player, exception.getMessage());
            }
            return;
        }
        try {
            boolean computer = mode.equals("computer");
            Map<String, String> properties = new HashMap<>(extraProperties == null ? Map.of() : extraProperties);
            if (computer) properties.put("human-seat-order", Integer.toString(hostSeat));
            if (teamMode) properties.put("team-mode", "true");
            properties.putAll(resolvedTimer.toProperties());
            GameSession session = startSessionWithTable(player, module.descriptor().id(),
                    difficulty, computer, seats, properties);
            session.broadcastMessage("<#63E6BE>✦ Press <bold><#FFD43B>TAB</#FFD43B></bold> anytime to see every player, computer bot, and live standings!</#63E6BE>");
        } catch (RuntimeException exception) {
            if (!(exception instanceof IllegalArgumentException || exception instanceof IllegalStateException)
                    || exception.getMessage() == null || exception.getMessage().isBlank() || exception.getCause() != null) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Failed to launch game " + module.descriptor().id(), exception);
            }
            String reason = (exception.getMessage() != null && !exception.getMessage().isBlank())
                    ? exception.getMessage()
                    : "Unexpected error (" + exception.getClass().getSimpleName() + "). Check server logs.";
            tell(player, "<red>" + safe(reason) + "</red>");
        }
    }

    private void openInvitationsDialog(Player player) {
        UUID playerId = player.getUniqueId();
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId)) {
            rooms.show(player);
            return;
        }
        List<GameRoomManager.InviteView> invites = rooms.pendingInvites(player);
        ActionButton back = ActionButton.builder(parse(player, "<gray>← Back</gray>"))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current != null) openLobbyDialog(current);
                }, DialogMenuService.singleUseOptions()))
                .build();

        if (invites.isEmpty()) {
            Dialog dialog = Dialog.create(factory -> factory.empty()
                    .base(DialogBase.builder(parse(player, "<gold>✦ Multiplayer Invitations</gold>"))
                            .canCloseWithEscape(true)
                            .pause(false)
                            .afterAction(DialogBase.DialogAfterAction.CLOSE)
                            .body(List.of(DialogBody.plainMessage(
                                    Component.text("You have no pending invitations. When a friend invites you, accept it here.", NamedTextColor.GRAY))))
                            .build())
                    .type(DialogType.notice(back)));
            dialogs.show(playerId, dialog);
            return;
        }

        List<ActionButton> buttons = invites.stream().map(invite -> ActionButton.builder(
                        parse(player, "<green>Join " + safe(invite.hostName()) + "'s " + safe(capitalize(invite.gameId())) + " room</green>"))
                .tooltip(Component.text(invite.joined() + "/" + invite.capacity() + " players joined.", NamedTextColor.GRAY))
                .width(220)
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current == null) return;
                    try {
                        rooms.accept(current, invite.hostId());
                        openRoomDialog(current);
                    } catch (IllegalArgumentException | IllegalStateException exception) {
                        tell(current, exception.getMessage());
                    }
                }, DialogMenuService.singleUseOptions()))
                .build()).toList();

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(parse(player, "<gold>✦ Multiplayer Invitations</gold>"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(List.of(DialogBody.plainMessage(Component.text("Select an invitation to join the room:", NamedTextColor.GRAY))))
                        .build())
                .type(DialogType.multiAction(buttons)
                        .columns(1)
                        .exitAction(back)
                        .build()));
        dialogs.show(playerId, dialog);
    }

    private void openRoomDialog(Player player) {
        UUID playerId = player.getUniqueId();
        if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(playerId)) {
            rooms.show(player);
            return;
        }
        GameRoomManager.RoomView room = rooms.roomView(player);
        ActionButton back = ActionButton.builder(parse(player, "<gray>← Lobby</gray>"))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current != null) openLobbyDialog(current);
                }, DialogMenuService.singleUseOptions()))
                .build();

        if (room == null) {
            Dialog dialog = Dialog.create(factory -> factory.empty()
                    .base(DialogBase.builder(parse(player, "<gold>✦ Multiplayer Room</gold>"))
                            .canCloseWithEscape(true)
                            .pause(false)
                            .afterAction(DialogBase.DialogAfterAction.CLOSE)
                            .body(List.of(DialogBody.plainMessage(
                                    Component.text("You aren't in a room yet. Pick a game and choose Multiplayer Room to host one.", NamedTextColor.GRAY))))
                            .build())
                    .type(DialogType.notice(back)));
            dialogs.show(playerId, dialog);
            return;
        }

        ItemStack icon = ItemStack.of(Material.PAPER);
        icon.setData(DataComponentTypes.ITEM_MODEL, tableModelKey(room.gameId()));
        List<DialogBody> body = List.of(
                DialogBody.item(icon)
                        .description(DialogBody.plainMessage(parse(player, "<aqua>" + safe(capitalize(room.gameId()))
                                + "</aqua> <gray>• " + room.joined() + "/" + room.capacity() + " seats"
                                + (room.teamMode() ? " • 2 vs 2" : "") + "</gray>")))
                        .showTooltip(false)
                        .build(),
                DialogBody.plainMessage(parse(player, "<gray>Players:</gray> <white>"
                        + safe(String.join(", ", room.memberNames())) + "</white>\n"
                        + (room.rouletteRules().isBlank()
                                ? "<gray>Timer:</gray> <yellow>⏱ " + safe(room.timerConfig().summaryLabel(room.gameId())) + "</yellow>"
                                : "<gray>Rules:</gray> <yellow>" + safe(room.rouletteRules()) + "</yellow>"))));

        List<ActionButton> buttons = new ArrayList<>();
        if (room.host()) {
            buttons.add(ActionButton.builder(parse(player, "<green>✉ Invite Online Players</green>"))
                    .tooltip(Component.text("Pick online players to invite to your room.", NamedTextColor.GRAY))
                    .width(200)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player current = Bukkit.getPlayer(playerId);
                        if (current != null) openInviteCandidatesDialog(current);
                    }, DialogMenuService.singleUseOptions()))
                    .build());
            boolean rouletteRoom = RouletteSetup.GAME.equals(room.gameId());
            buttons.add(ActionButton.builder(parse(player, rouletteRoom
                            ? "<#FFD43B>Configure Roulette</#FFD43B>"
                            : "<#FFD43B>⏱ Configure Timer (" + safe(room.timerConfig().compactRuleLabel()) + ")</#FFD43B>"))
                    .tooltip(Component.text(rouletteRoom ? "Change the house rules and bot seats before starting."
                            : "Choose a timer and timeout behavior before starting.", NamedTextColor.GRAY))
                    .width(200)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player current = Bukkit.getPlayer(playerId);
                        if (current != null) openRoomTimerDialog(current);
                    }, DialogMenuService.singleUseOptions()))
                    .build());
            boolean canStart = room.joined() >= room.capacity() || room.fillsBots();
            buttons.add(ActionButton.builder(parse(player, (canStart ? "<gold>" : "<yellow>")
                            + "▶ Start Multiplayer Match" + (canStart ? "</gold>" : "</yellow>")))
                    .tooltip(Component.text(room.joined() >= room.capacity()
                            ? "All seats are filled! Click to start."
                            : room.fillsBots() ? "Start and fill open seats with bots."
                            : "Starts once all " + room.capacity() + " seats are filled.", NamedTextColor.GRAY))
                    .width(200)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player current = Bukkit.getPlayer(playerId);
                        if (current == null) return;
                        try {
                            rooms.start(current);
                        } catch (IllegalArgumentException | IllegalStateException exception) {
                            tell(current, exception.getMessage());
                        }
                    }, DialogMenuService.singleUseOptions()))
                    .build());
            buttons.add(ActionButton.builder(parse(player, "<red>✕ Cancel Room</red>"))
                    .tooltip(Component.text("Close this room and notify all members.", NamedTextColor.GRAY))
                    .width(200)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player current = Bukkit.getPlayer(playerId);
                        if (current == null) return;
                        try {
                            rooms.cancel(current);
                            openLobbyDialog(current);
                        } catch (IllegalArgumentException | IllegalStateException exception) {
                            tell(current, exception.getMessage());
                        }
                    }, DialogMenuService.singleUseOptions()))
                    .build());
        } else {
            buttons.add(ActionButton.builder(parse(player, "<red>✕ Leave Room</red>"))
                    .width(200)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player current = Bukkit.getPlayer(playerId);
                        if (current == null) return;
                        try {
                            rooms.leave(current);
                            openLobbyDialog(current);
                        } catch (IllegalArgumentException | IllegalStateException exception) {
                            tell(current, exception.getMessage());
                        }
                    }, DialogMenuService.singleUseOptions()))
                    .build());
        }

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(parse(player, "<gold>✦ Multiplayer Room</gold>"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(body)
                        .build())
                .type(DialogType.multiAction(buttons)
                        .columns(1)
                        .exitAction(back)
                        .build()));
        dialogs.show(playerId, dialog);
    }

    private void handleTimerCommand(Player player, String specRaw, String behaviorRaw) {
        GameRoomManager.RoomView room = rooms.roomView(player);
        if (room != null && RouletteSetup.GAME.equals(room.gameId())) {
            if (room.host() && (plugin.viaVersion() == null
                    || !plugin.viaVersion().usesLegacyChatFallback(player.getUniqueId()))) {
                openRoomTimerDialog(player);
            } else {
                tell(player, "<gold>Roulette rules:</gold> " + safe(room.rouletteRules()));
            }
            return;
        }
        if (specRaw == null || specRaw.isBlank()) {
            if (room != null && room.host()) {
                if (plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(player.getUniqueId())) {
                    tell(player, "<#FFD43B>⏱ Current Room Timer:</#FFD43B> <white>"
                            + safe(room.timerConfig().summaryLabel(room.gameId())) + "</white>");
                    tell(player, "<gray>Change with <yellow>/gc timer unlimited</yellow>, <yellow>/gc timer 5+3</yellow>, <yellow>/gc timer 30s draw-card</yellow>, or <yellow>/gc timer 20s eliminate</yellow>.</gray>");
                } else {
                    openRoomTimerDialog(player);
                }
                return;
            }
            if (room != null) {
                tell(player, "<#FFD43B>⏱ Room Timer:</#FFD43B> <white>"
                        + safe(room.timerConfig().summaryLabel(room.gameId())) + "</white> <gray>(Only the host can edit timer settings.)</gray>");
                return;
            }
            GameSession active = sessions.getPlayerSession(player.getUniqueId()).orElse(null);
            if (active != null) {
                if (RouletteSetup.GAME.equals(active.moduleId())) {
                    tell(player, "<gold>The Roulette HUD shows the active seat's betting countdown.</gold>");
                    return;
                }
                MatchTimerConfig cfg = MatchTimerConfig.fromProperties(active.properties(), active.moduleId());
                tell(player, "<#FFD43B>⏱ Active Match Timer:</#FFD43B> <white>"
                        + safe(cfg.summaryLabel(active.moduleId())) + "</white>");
                return;
            }
            tell(player, "<#FFD43B>⏱ Timer Usage:</#FFD43B> <gray>Host a room first with <yellow>/gc play</yellow>, then run:</gray>");
            tell(player, "<#63E6BE>/gc timer unlimited</#63E6BE> <dark_gray>•</dark_gray> <#63E6BE>/gc timer 5+3</#63E6BE> <dark_gray>•</dark_gray> <#63E6BE>/gc timer 30s draw-card</#63E6BE> <dark_gray>•</dark_gray> <#63E6BE>/gc timer 20s eliminate</#63E6BE>");
            return;
        }
        try {
            rooms.setTimer(player, specRaw, behaviorRaw);
        } catch (IllegalArgumentException | IllegalStateException ex) {
            tellError(player, ex.getMessage());
        }
    }

    private static List<DialogInput> rouletteInputs(Map<String, String> settings) {
        List<DialogInput> inputs = new ArrayList<>();
        for (RouletteSetup.Field field : RouletteSetup.FIELDS) {
            String selected = field.selected(settings);
            List<SingleOptionDialogInput.OptionEntry> choices = field.choices().stream()
                    .map(value -> SingleOptionDialogInput.OptionEntry.create(value, Component.text(field.display(value)), value.equals(selected)))
                    .toList();
            inputs.add(DialogInput.singleOption(field.inputId(), Component.text(field.label()), choices).width(220).build());
        }
        return inputs;
    }

    private void openRouletteRoomSettings(Player host, Map<String, String> settings) {
        UUID hostId = host.getUniqueId();
        ActionButton save = ActionButton.builder(Component.text("Save rules", NamedTextColor.GREEN))
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(hostId);
                    if (current == null) return;
                    try {
                        rooms.setRouletteRules(current, RouletteSetup.fromDialog(view::getText));
                        openRoomDialog(current);
                    } catch (IllegalStateException ex) {
                        tell(current, "<red>" + safe(ex.getMessage()) + "</red>");
                    }
                }, DialogMenuService.singleUseOptions())).build();
        ActionButton back = ActionButton.builder(Component.text("Back"))
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(hostId);
                    if (current != null) openRoomDialog(current);
                }, DialogMenuService.singleUseOptions())).build();
        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(Component.text("Roulette room rules", NamedTextColor.GOLD))
                        .pause(false).canCloseWithEscape(true)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .inputs(rouletteInputs(settings)).build())
                .type(DialogType.confirmation(save, back)));
        dialogs.show(hostId, dialog);
    }

    private void openRoomTimerDialog(Player host) {
        UUID hostId = host.getUniqueId();
        GameRoomManager.RoomView room = rooms.roomView(host);
        if (room == null || !room.host()) {
            tell(host, "<yellow>Host a multiplayer room first to configure timer settings.</yellow>");
            return;
        }
        String gameId = room.gameId();
        if (RouletteSetup.GAME.equals(gameId)) {
            openRouletteRoomSettings(host, room.rouletteSettings());
            return;
        }
        MatchTimerConfig cur = room.timerConfig();

        List<DialogBody> body = List.of(DialogBody.plainMessage(parse(host,
                "<#FFD43B>Current Timer:</#FFD43B> <white><bold>" + safe(cur.summaryLabel(gameId)) + "</bold></white>\n"
                        + "<gray>Select Unlimited, a quick preset, a custom time/increment, or change what happens when time runs out:</gray>")));

        List<ActionButton> buttons = new ArrayList<>();
        buttons.add(ActionButton.builder(parse(host, "<#E599F7><bold>⚙ Custom Time & Behavior…</bold></#E599F7>"))
                .tooltip(Component.text("Enter any custom clock+increment (e.g. 7+4), move timer (e.g. 25s, 2m), or Unlimited.", NamedTextColor.GRAY))
                .width(155)
                .action(DialogAction.customClick((view, audience) -> {
                    Player p = Bukkit.getPlayer(hostId);
                    if (p != null) openCustomTimerDialog(p);
                }, DialogMenuService.singleUseOptions())).build());

        for (MatchTimerConfig.Preset preset : MatchTimerConfig.presetsForGame(gameId)) {
            boolean selected = (!cur.isTimed() && !preset.config().isTimed())
                    || (cur.mode() == preset.config().mode()
                    && cur.initialSeconds() == preset.config().initialSeconds()
                    && cur.incrementSeconds() == preset.config().incrementSeconds()
                    && cur.moveSeconds() == preset.config().moveSeconds());
            String lbl = (selected ? "<#51CF66><bold>✓ " : "<#FFD43B>") + safe(preset.label()) + (selected ? "</bold></#51CF66>" : "</#FFD43B>");
            buttons.add(ActionButton.builder(parse(host, lbl))
                    .tooltip(Component.text("Set timer to " + preset.label(), NamedTextColor.GRAY))
                    .width(155)
                    .action(DialogAction.customClick((view, audience) -> {
                        Player p = Bukkit.getPlayer(hostId);
                        if (p == null) return;
                        try {
                            MatchTimerConfig next = preset.config().isTimed()
                                    ? preset.config().withTimeoutBehavior(gameId, cur.timeoutBehavior())
                                    : MatchTimerConfig.unlimited();
                            rooms.setTimer(p, next);
                            openRoomTimerDialog(p);
                        } catch (IllegalArgumentException | IllegalStateException ex) {
                            tellError(p, ex.getMessage());
                        }
                    }, DialogMenuService.singleUseOptions())).build());
        }

        List<MatchTimerConfig.TimeoutBehavior> behaviors = MatchTimerConfig.supportedTimeoutBehaviors(gameId);
        if (behaviors.size() > 1) {
            for (MatchTimerConfig.TimeoutBehavior b : behaviors) {
                boolean active = cur.timeoutBehavior() == b;
                String bLabel = (active ? "<#63E6BE><bold>● " : "<#74C0FC>") + "Timeout: "
                        + safe(MatchTimerConfig.timeoutBehaviorLabel(gameId, b)) + (active ? "</bold></#63E6BE>" : "</#74C0FC>");
                buttons.add(ActionButton.builder(parse(host, bLabel))
                        .tooltip(Component.text("Choose what happens when a player runs out of time.", NamedTextColor.GRAY))
                        .width(155)
                        .action(DialogAction.customClick((view, audience) -> {
                            Player p = Bukkit.getPlayer(hostId);
                            if (p == null) return;
                            try {
                                rooms.setTimeoutBehavior(p, b);
                                openRoomTimerDialog(p);
                            } catch (IllegalArgumentException | IllegalStateException ex) {
                                tellError(p, ex.getMessage());
                            }
                        }, DialogMenuService.singleUseOptions())).build());
            }
        }

        ActionButton back = ActionButton.builder(parse(host, "<gray>← Back to Room</gray>"))
                .width(140)
                .action(DialogAction.customClick((view, audience) -> {
                    Player p = Bukkit.getPlayer(hostId);
                    if (p != null) openRoomDialog(p);
                }, DialogMenuService.singleUseOptions())).build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(parse(host, "<gold><bold>⏱ Configure Room Timer</bold></gold>"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(body)
                        .build())
                .type(DialogType.multiAction(buttons).columns(2).exitAction(back).build()));
        dialogs.show(hostId, dialog);
    }

    private void openCustomTimerDialog(Player host) {
        UUID hostId = host.getUniqueId();
        GameRoomManager.RoomView room = rooms.roomView(host);
        if (room == null || !room.host()) return;
        String gameId = room.gameId();
        MatchTimerConfig cur = room.timerConfig();
        String initialSpec = !cur.isTimed() ? "unlimited"
                : cur.mode() == MatchTimerConfig.Mode.PLAYER_CLOCK ? cur.compactRuleLabel()
                : cur.mode() == MatchTimerConfig.Mode.PER_MOVE ? cur.moveSeconds() + "s"
                : MatchTimerConfig.formatCompactDuration(cur.initialSeconds());

        String examples = MatchTimerConfig.supportsPlayerClock(gameId)
                ? "unlimited, 5+3, 10+5, 2+1, 90s+2s, 30s, 45s"
                : MatchTimerConfig.supportsMatchLimit(gameId)
                ? "unlimited, 30s, 45s, 5m, 10m, 15m"
                : "unlimited, 15s, 25s, 45s, 1m30s, 2m";

        List<DialogBody> body = List.of(DialogBody.plainMessage(parse(host,
                "<#E9ECEF>Enter any custom timer format or <green>unlimited</green>:\n"
                        + "<gray>Examples: <yellow>" + safe(examples) + "</yellow></gray>")));

        List<DialogInput> inputs = new ArrayList<>();
        inputs.add(DialogInput.text("custom_time", Component.text("Custom Time / Clock", NamedTextColor.GOLD))
                .initial(initialSpec)
                .width(240)
                .build());

        List<MatchTimerConfig.TimeoutBehavior> behaviors = MatchTimerConfig.supportedTimeoutBehaviors(gameId);
        if (behaviors.size() > 1) {
            List<SingleOptionDialogInput.OptionEntry> entries = new ArrayList<>();
            for (MatchTimerConfig.TimeoutBehavior b : behaviors) {
                entries.add(SingleOptionDialogInput.OptionEntry.create(b.id(),
                        Component.text(MatchTimerConfig.timeoutBehaviorLabel(gameId, b), NamedTextColor.AQUA),
                        b == cur.timeoutBehavior()));
            }
            inputs.add(DialogInput.singleOption("timeout", Component.text("On Time Out", NamedTextColor.RED), entries)
                    .width(240)
                    .build());
        }

        ActionButton save = ActionButton.builder(parse(host, "<green>✓ Apply Timer</green>"))
                .width(140)
                .action(DialogAction.customClick((view, audience) -> {
                    Player p = Bukkit.getPlayer(hostId);
                    if (p == null) return;
                    String rawSpec = view.getText("custom_time");
                    String rawBehavior = view.getText("timeout");
                    try {
                        rooms.setTimer(p, rawSpec == null ? "unlimited" : rawSpec.trim(), rawBehavior);
                        openRoomDialog(p);
                    } catch (IllegalArgumentException | IllegalStateException ex) {
                        tellError(p, ex.getMessage());
                        openCustomTimerDialog(p);
                    }
                }, DialogMenuService.singleUseOptions())).build();

        ActionButton back = ActionButton.builder(parse(host, "<gray>← Presets</gray>"))
                .width(120)
                .action(DialogAction.customClick((view, audience) -> {
                    Player p = Bukkit.getPlayer(hostId);
                    if (p != null) openRoomTimerDialog(p);
                }, DialogMenuService.singleUseOptions())).build();

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(parse(host, "<gold><bold>⚙ Custom Room Timer</bold></gold>"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(body)
                        .inputs(inputs)
                        .build())
                .type(DialogType.confirmation(save, back)));
        dialogs.show(hostId, dialog);
    }

    private void openInviteCandidatesDialog(Player player) {
        UUID playerId = player.getUniqueId();
        List<GameRoomManager.InviteCandidate> candidates;
        try {
            candidates = rooms.onlineInviteCandidates(player);
        } catch (IllegalArgumentException | IllegalStateException exception) {
            tell(player, exception.getMessage());
            return;
        }
        ActionButton back = ActionButton.builder(parse(player, "<gray>← Back to Room</gray>"))
                .width(140)
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current != null) openRoomDialog(current);
                }, DialogMenuService.singleUseOptions()))
                .build();

        if (candidates.isEmpty()) {
            Dialog dialog = Dialog.create(factory -> factory.empty()
                    .base(DialogBase.builder(parse(player, "<gold>✦ Invite Online Players</gold>"))
                            .canCloseWithEscape(true)
                            .pause(false)
                            .afterAction(DialogBase.DialogAfterAction.CLOSE)
                            .body(List.of(DialogBody.plainMessage(
                                    Component.text("No eligible players are online right now. Players already in a game or room cannot be invited.", NamedTextColor.GRAY))))
                            .build())
                    .type(DialogType.notice(back)));
            dialogs.show(playerId, dialog);
            return;
        }

        List<ActionButton> buttons = candidates.stream().map(candidate -> ActionButton.builder(
                        Component.text(candidate.remoteServer() == null
                                ? candidate.name()
                                : candidate.name() + " (" + candidate.remoteServer() + ")", NamedTextColor.YELLOW))
                .tooltip(Component.text("Send a room invitation to " + candidate.name(), NamedTextColor.GRAY))
                .width(150)
                .action(DialogAction.customClick((view, audience) -> {
                    Player current = Bukkit.getPlayer(playerId);
                    if (current == null) return;
                    try {
                        if (candidate.remoteServer() != null) rooms.invite(current, candidate.name());
                        else rooms.invite(current, candidate.playerId());
                        openRoomDialog(current);
                    } catch (IllegalArgumentException | IllegalStateException exception) {
                        tell(current, exception.getMessage());
                    }
                }, DialogMenuService.singleUseOptions()))
                .build()).toList();

        Dialog dialog = Dialog.create(factory -> factory.empty()
                .base(DialogBase.builder(parse(player, "<gold>✦ Invite Online Players</gold>"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(List.of(DialogBody.plainMessage(Component.text("Click a player to invite them:", NamedTextColor.GRAY))))
                        .build())
                .type(DialogType.multiAction(buttons)
                        .columns(2)
                        .exitAction(back)
                        .build()));
        dialogs.show(playerId, dialog);
    }

    private void directPlay(Player player, String gameId, String modeRaw, String difficultyRaw, int seatsArg, int hostSeat) {
        GameModule module = plugin.moduleManager().getModule(gameId.toLowerCase(Locale.ROOT)).orElse(null);
        if (module == null) {
            tell(player, "<red>Game not found.</red> <gray>Use <yellow>/gc play</yellow> to browse installed games.</gray>");
            return;
        }
        String mode = modeRaw.toLowerCase(Locale.ROOT);
        String difficulty = difficultyRaw.toLowerCase(Locale.ROOT);
        boolean isRoom = mode.equals("multiplayer") || mode.equals("multi") || mode.equals("pvp") || mode.equals("room");
        boolean isComputer = mode.equals("computer") || mode.equals("ai") || mode.equals("cpu");
        boolean isSolo = mode.equals("solo");
        if (!isRoom && !isComputer && !isSolo) {
            tell(player, "<red>Unknown mode '" + safe(modeRaw) + "'.</red> <gray>Choose <yellow>solo</yellow>, <yellow>computer</yellow>, or <yellow>room</yellow>.</gray>");
            return;
        }
        try {
            if (isRoom) {
                int seats = seatsArg > 0 ? seatsArg : Math.max(2, module.minPlayers());
                rooms.create(player, module, seats, difficulty, false, hostSeat);
                openRoomDialog(player);
                return;
            }
            int count = isSolo ? 1 : (seatsArg > 0 ? seatsArg : Math.max(2, module.minPlayers()));
            Map<String, String> properties = new HashMap<>();
            if (isComputer && hostSeat >= 0 && hostSeat < count) {
                properties.put("human-seat-order", Integer.toString(hostSeat));
            }
            GameSession session = startSessionWithTable(player, module.descriptor().id(),
                    difficulty, isComputer, count, properties);
            session.broadcastMessage("<#63E6BE>✦ Press <bold><#FFD43B>TAB</#FFD43B></bold> anytime to see every player, computer bot, and live standings!</#63E6BE>");
        } catch (RuntimeException exception) {
            if (!(exception instanceof IllegalArgumentException || exception instanceof IllegalStateException)
                    || exception.getMessage() == null || exception.getMessage().isBlank() || exception.getCause() != null) {
                plugin.getLogger().log(java.util.logging.Level.WARNING, "Failed to launch game " + module.descriptor().id(), exception);
            }
            String reason = (exception.getMessage() != null && !exception.getMessage().isBlank())
                    ? exception.getMessage()
                    : "Unexpected error (" + exception.getClass().getSimpleName() + "). Check server logs.";
            tell(player, "<red>" + safe(reason) + "</red>");
        }
    }

    private GameSession startSessionWithTable(Player player, String gameId, String difficulty,
                                              boolean computerOpponent, int totalPlayers,
                                              Map<String, String> properties) {
        if (plugin.behaviorGuard() != null) {
            plugin.behaviorGuard().validatePlayerCanStart(player, gameId);
        }
        FurnitureManager.GameTablePlacement table = furniture.findOrPlaceGameTableForMatch(gameId, player);
        try {
            GameSession session = sessions.createSession(gameId, List.of(player.getUniqueId()), difficulty,
                    table.origin(), computerOpponent, totalPlayers, properties);
            if (table.temporary() && table.furnitureId() != null) {
                sessions.removeFurnitureWhenSessionEnds(session, table.furnitureId());
            }
            return session;
        } catch (RuntimeException exception) {
            if (table.temporary() && table.furnitureId() != null) {
                sessions.removeTemporaryFurnitureIfUnused(table.furnitureId());
            }
            throw exception;
        }
    }

    private void placeFurnitureTable(Player player, String gameId) {
        Block target = player.getTargetBlockExact(6);
        if (target == null) {
            tell(player, "<yellow>Look at a block within six blocks first.</yellow>");
            return;
        }
        Location placement = target.getLocation().add(0, 1, 0);
        try {
            furniture.placeGameTable(gameId, toGameLocation(placement));
            tell(player, "<green>✦ " + safe(capitalize(gameId)) + " table placed!</green> "
                    + "<gray>Its custom-size board will anchor here.</gray>");
        } catch (IllegalArgumentException exception) {
            tell(player, "<red>" + safe(exception.getMessage()) + "</red>");
        }
    }

    private void placeFurnitureChair(Player player, String gameId) {
        Block target = player.getTargetBlockExact(6);
        if (target == null) {
            tell(player, "<yellow>Look at a block within six blocks first.</yellow>");
            return;
        }
        Location placement = target.getLocation().add(0, 1, 0);
        try {
            furniture.placePlayerChair(player, gameId, toGameLocation(placement));
            tell(player, "<green>✦ Chair placed. Right-click it to take a seat.</green>");
        } catch (IllegalArgumentException exception) {
            tell(player, "<red>" + safe(exception.getMessage()) + "</red>");
        }
    }

    private void giveTableItem(CommandSender sender, String gameId, Player recipient) {
        try {
            furniture.giveTableItem(recipient, gameId);
            tell(sender, "<green>✦ Gave a " + safe(capitalize(gameId)) + " table item to "
                    + safe(recipient.getName()) + ".</green>");
        } catch (IllegalArgumentException exception) {
            tell(sender, "<red>" + safe(exception.getMessage()) + "</red>");
        }
    }

    private void giveChairItem(CommandSender sender, String gameId, Player recipient) {
        try {
            furniture.giveChairItem(recipient, gameId);
            tell(sender, "<green>✦ Gave a " + safe(capitalize(gameId)) + " chair item to "
                    + safe(recipient.getName()) + ".</green>");
        } catch (IllegalArgumentException exception) {
            tell(sender, "<red>" + safe(exception.getMessage()) + "</red>");
        }
    }

    private void removeLookedAtFurniture(Player player) {
        Block target = player.getTargetBlockExact(6);
        if (target == null) {
            tell(player, "<yellow>Look at a GameCraft table or chair within six blocks first.</yellow>");
            return;
        }
        UUID id = furniture.furnitureAt(target);
        if (id == null) {
            tell(player, "<gray>That block is not part of a GameCraft table or chair.</gray>");
            return;
        }
        if (furniture.remove(id)) {
            tell(player, "<green>✓ Removed GameCraft furniture.</green>");
        }
    }

    private void status(CommandSender sender) {
        long tpLoaded = plugin.moduleManager().loadedModules().stream()
                .filter(m -> plugin.moduleManager().originOf(m.descriptor().id()) == GameModuleManager.ModuleOrigin.THIRD_PARTY)
                .count();
        long officialLoaded = plugin.moduleManager().loadedModules().size() - tpLoaded;
        tell(sender, "<gradient:#FFB703:#FB8500><bold>✦ GAMECRAFT STATUS</bold></gradient> <dark_gray>•</dark_gray> <#FFD43B>v"
                + safe(plugin.getPluginMeta().getVersion()) + "</#FFD43B>");
        tell(sender, "<#ADB5BD>Server:</#ADB5BD> <#E9ECEF>" + safe(Bukkit.getName()) + " "
                + safe(Bukkit.getBukkitVersion()) + "</#E9ECEF>");
        tell(sender, "<#ADB5BD>Loaded modules:</#ADB5BD> <#63E6BE><bold>" + plugin.moduleManager().loadedModules().size() + "</bold></#63E6BE> "
                + "<gray>(" + officialLoaded + " official, " + tpLoaded + " 3rd-party)</gray>"
                + " <dark_gray>•</dark_gray> <#ADB5BD>3rd-Party:</#ADB5BD> "
                + (plugin.moduleManager().isThirdPartyEnabled() ? "<#51CF66>enabled</#51CF66>" : "<#FF6B6B>disabled</#FF6B6B>")
                + " <dark_gray>•</dark_gray> <#ADB5BD>2D Mode:</#ADB5BD> "
                + (plugin.boardService() != null && plugin.boardService().is2DGameplayEnabled() ? "<#51CF66>enabled</#51CF66>" : "<dark_gray>off</dark_gray>"));
        tell(sender, "<#ADB5BD>Active matches:</#ADB5BD> <#4DABF7><bold>" + sessions.getActiveSessions().size() + "</bold></#4DABF7>"
                + (plugin.proxyService() != null && plugin.proxyService().isEnabled()
                ? " <dark_gray>(network: <#63E6BE>" + plugin.proxyService().networkActiveGames() + "</#63E6BE> via "
                + safe(plugin.proxyService().proxyType()) + ")</dark_gray>" : ""));
        if (sender instanceof Player p) {
            boolean mod = plugin.boardService() != null && plugin.boardService().isClientModReady(p.getUniqueId());
            boolean bedrock = plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(p.getUniqueId());
            boolean legacy = plugin.viaVersion() != null && plugin.viaVersion().usesLegacyChatFallback(p.getUniqueId());
            boolean is2D = plugin.boardService() != null && plugin.boardService().uses2DMode(p.getUniqueId());
            String flagBadge = plugin.flagService() != null
                    ? plugin.flagService().formatPlayerMiniForViewer(p.getUniqueId(), p.getName(), p.getUniqueId())
                    : safe(p.getName());
            String clientVer = plugin.viaVersion() != null ? plugin.viaVersion().clientVersionLabel(p.getUniqueId()) : "Native";
            tell(sender, "<#ADB5BD>Your profile:</#ADB5BD> " + flagBadge + " <dark_gray>•</dark_gray> "
                    + (bedrock ? "<#63E6BE><bold>✓ Bedrock / Geyser (3D + Forms)</bold></#63E6BE>"
                    : legacy ? "<#FFD43B><bold>✓ Legacy Client (" + safe(clientVer) + " • Chat UI)</bold></#FFD43B>"
                    : mod ? "<#51CF66><bold>✓ 3D Mod Connected</bold></#51CF66> <gray>(Active: " + (is2D ? "2D" : "3D") + ")</gray>"
                    : "<#63E6BE><bold>✓ Vanilla Java (" + safe(clientVer) + " • 2D Dialog Mode)</bold></#63E6BE>"));
            if (plugin.worldService() != null) {
                String alias = plugin.worldService().worldAlias(p.getWorld());
                var check = plugin.worldService().checkPlayerWorld(p, null);
                tell(sender, "<#ADB5BD>Current world:</#ADB5BD> <#E9ECEF>" + safe(p.getWorld().getName()) + "</#E9ECEF>"
                        + (!alias.equals(p.getWorld().getName()) ? " <gray>(MV: " + safe(alias) + ")</gray>" : "")
                        + " <dark_gray>•</dark_gray> " + (check.allowed() ? "<#51CF66>Games Allowed</#51CF66>" : "<#FF6B6B>Blocked</#FF6B6B>"));
            }
        }
        boolean papi = Bukkit.getPluginManager().isPluginEnabled("PlaceholderAPI");
        tell(sender, "<#ADB5BD>Plugins:</#ADB5BD> <#51CF66>LuckPerms</#51CF66>="
                + (plugin.luckPerms() != null && plugin.luckPerms().isHooked() ? "<#51CF66>hooked+ctx</#51CF66>" : "<gray>bukkit</gray>")
                + " <dark_gray>•</dark_gray> <#FFD43B>PAPI</#FFD43B>=" + (papi ? "<#51CF66>on</#51CF66>" : "<gray>off</gray>")
                + " <dark_gray>•</dark_gray> <#74C0FC>Via</#74C0FC>="
                + (plugin.viaVersion() != null && plugin.viaVersion().isViaVersionPresent()
                ? "<#51CF66>" + safe(plugin.viaVersion().summaryLabel()) + "</#51CF66>" : "<gray>off</gray>")
                + " <dark_gray>•</dark_gray> <#E599F7>Multiverse</#E599F7>="
                + (plugin.worldService() != null && plugin.worldService().isMultiverseHooked()
                ? "<#51CF66>v" + plugin.worldService().multiverseMajorVersion() + "</#51CF66>" : "<gray>off</gray>"));
        tell(sender, "<#ADB5BD>Hooks:</#ADB5BD> <#74C0FC>DiscordSRV</#74C0FC>="
                + (plugin.discordSrv() != null && plugin.discordSrv().isHooked() ? "<#51CF66>hooked</#51CF66>" : "<gray>off</gray>")
                + " <dark_gray>•</dark_gray> <#51CF66>WorldGuard</#51CF66>="
                + (plugin.behaviorGuard() != null && plugin.behaviorGuard().isWorldGuardPresent() ? "<#51CF66>protected</#51CF66>" : "<gray>off</gray>")
                + " <dark_gray>•</dark_gray> <#FFD43B>VentureChat</#FFD43B>="
                + (plugin.matchChatService() != null && plugin.matchChatService().isVentureChatHooked() ? "<#51CF66>hooked</#51CF66>" : "<gray>standalone</gray>")
                + " <dark_gray>•</dark_gray> <#74C0FC>BetterChat</#74C0FC>="
                + (plugin.flagService() != null && plugin.flagService().isBetterChatInstalled() ? "<#51CF66>hooked</#51CF66>" : "<gray>standalone flags</gray>"));
        tell(sender, "<#ADB5BD>Manifest & HUD:</#ADB5BD> <#E599F7>Manifest</#E599F7>="
                + (plugin.manifestService() != null && plugin.manifestService().cached().isPresent()
                ? "<#51CF66>v" + safe(plugin.manifestService().cached().get().latestCoreVersion()) + "</#51CF66>"
                : "<gray>not loaded</gray>")
                + " <dark_gray>•</dark_gray> <#FFD43B>Toasts</#FFD43B>="
                + (plugin.hudService() != null && plugin.hudService().toastsEnabled() ? "<#51CF66>on</#51CF66>" : "<dark_gray>off</dark_gray>")
                + " <dark_gray>•</dark_gray> <#74C0FC>TabList</#74C0FC>="
                + (plugin.hudService() != null && plugin.hudService().tablistEnabled() ? "<#51CF66>on</#51CF66>" : "<dark_gray>off</dark_gray>")
                + " <dark_gray>•</dark_gray> <#E599F7>BossBar</#E599F7>="
                + (plugin.hudService() != null && plugin.hudService().bossbarEnabled() ? "<#51CF66>on</#51CF66>" : "<dark_gray>off</dark_gray>"));
        tell(sender, "<#ADB5BD>Bedrock / Geyser:</#ADB5BD> "
                + (plugin.bedrockBridge() != null && plugin.bedrockBridge().isEnabled() ? "<#51CF66>enabled</#51CF66>" : "<dark_gray>off</dark_gray>")
                + " <dark_gray>•</dark_gray> <#ADB5BD>AI:</#ADB5BD> "
                + (plugin.aiService().isEnabled() ? "<#51CF66>online</#51CF66>" : "<dark_gray>off</dark_gray>"));
    }

    private void worldsInfo(CommandSender sender) {
        if (plugin.worldService() == null) {
            tell(sender, "<gray>World policy service is not active.</gray>");
            return;
        }
        var policy = plugin.worldService().currentPolicy();
        tell(sender, "<gradient:#FFB703:#FB8500><bold>✦ GAMECRAFT WORLD POLICY</bold></gradient>");
        tell(sender, "<#ADB5BD>Mode:</#ADB5BD> <#FFD43B>" + (policy.whitelistMode() ? "whitelist" : "blacklist") + "</#FFD43B>"
                + " <dark_gray>•</dark_gray> <#ADB5BD>Nether:</#ADB5BD> " + (policy.allowNether() ? "<#51CF66>on</#51CF66>" : "<#FF6B6B>off</#FF6B6B>")
                + " <dark_gray>•</dark_gray> <#ADB5BD>End:</#ADB5BD> " + (policy.allowEnd() ? "<#51CF66>on</#51CF66>" : "<#FF6B6B>off</#FF6B6B>")
                + " <dark_gray>•</dark_gray> <#ADB5BD>Multiverse:</#ADB5BD> "
                + (plugin.worldService().isMultiverseHooked() ? "<#51CF66>v" + plugin.worldService().multiverseMajorVersion() + "</#51CF66>" : "<gray>off</gray>"));
        if (sender instanceof Player p) {
            String alias = plugin.worldService().worldAlias(p.getWorld());
            var check = plugin.worldService().checkPlayerWorld(p, null);
            tell(sender, "<#ADB5BD>Your world:</#ADB5BD> <white>" + safe(p.getWorld().getName()) + "</white>"
                    + (!alias.equals(p.getWorld().getName()) ? " <gray>(alias: " + safe(alias) + ")</gray>" : "")
                    + " → " + (check.allowed() ? "<#51CF66>✓ Allowed</#51CF66>" : "<#FF6B6B>✕ " + safe(check.reason()) + "</#FF6B6B>"));
        }
        if (policy.whitelistMode()) {
            tell(sender, "<#ADB5BD>Allowed worlds:</#ADB5BD> <#E9ECEF>"
                    + (policy.allowedWorlds().isEmpty() ? "(none)" : safe(String.join(", ", policy.allowedWorlds()))) + "</#E9ECEF>");
        } else if (!policy.blockedWorlds().isEmpty()) {
            tell(sender, "<#ADB5BD>Blocked worlds:</#ADB5BD> <#FF6B6B>" + safe(String.join(", ", policy.blockedWorlds())) + "</#FF6B6B>");
        }
        if (!policy.perGameWorlds().isEmpty()) {
            tell(sender, "<#ADB5BD>Per-game rules:</#ADB5BD> <#74C0FC>" + safe(policy.perGameWorlds().keySet().toString()) + "</#74C0FC>");
        }
    }

    /** Public so PaperBoard2DRenderer can switch modes directly without performCommand(). */
    public void handleModeSwitch(Player player, String modeArg) {
        UUID id = player.getUniqueId();
        boolean bedrock = plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(id);
        if (bedrock) {
            tell(player, "<#63E6BE>Bedrock / Floodgate players always use 3D Tabletop + Cumulus Forms with the required Bedrock resource pack.</#63E6BE>");
            return;
        }
        boolean modded = plugin.boardService() != null && plugin.boardService().isClientModReady(id);
        if (modeArg == null || modeArg.isBlank()) {
            boolean using2D = plugin.boardService() != null && plugin.boardService().uses2DMode(id);
            tell(player, "<#ADB5BD>Current view mode:</#ADB5BD> <#FFD43B><bold>" + (using2D ? "2D Dialog" : "3D Tabletop") + "</bold></#FFD43B> "
                    + (modded ? "<gray>— Use <yellow>/gc mode 2d</yellow>, <yellow>/gc mode 3d</yellow>, or <yellow>/gc mode auto</yellow>.</gray>"
                    : "<gray>— Install the optional 3D mod (<yellow>/gc clientmod</yellow>) to unlock 3D switching.</gray>"));
            return;
        }
        String norm = modeArg.trim().toLowerCase(Locale.ROOT);
        ProfileStatsStore.RenderMode requested = switch (norm) {
            case "2d", "mode_2d", "dialog" -> ProfileStatsStore.RenderMode.MODE_2D;
            case "3d", "mode_3d", "mod" -> ProfileStatsStore.RenderMode.MODE_3D;
            case "auto", "default" -> ProfileStatsStore.RenderMode.AUTO;
            default -> null;
        };
        if (requested == null) {
            tell(player, "<red>Unknown view mode '" + safe(modeArg) + "'.</red> <gray>Choose <yellow>2d</yellow>, <yellow>3d</yellow>, or <yellow>auto</yellow>.</gray>");
            return;
        }
        if (requested == ProfileStatsStore.RenderMode.MODE_3D && !modded) {
            tell(player, "<yellow>3D mode requires the optional GameCraft Fabric or NeoForge client mod.</yellow> "
                    + "<gray>You are playing in 2D Dialog mode — run <yellow>/gc clientmod</yellow> for download links!</gray>");
            if (plugin.featureDialogs() != null) plugin.featureDialogs().openClientModDialog(player);
            return;
        }
        if (requested == ProfileStatsStore.RenderMode.MODE_2D && plugin.boardService() != null && !plugin.boardService().is2DGameplayEnabled()) {
            tell(player, "<red>2D Dialog gameplay is currently disabled by server configuration.</red>");
            return;
        }
        plugin.storage().updateRenderMode(id, player.getName(), requested);
        tell(player, "<#51CF66>✓ GameCraft render mode set to <bold>" + safe(requested.label()) + "</bold>!</#51CF66>");
        if (plugin.boardService() != null) {
            plugin.boardService().refreshViewAfterModeSwitch(player);
        }
    }

    private void handleFlagCommand(Player player, String countryQuery) {
        if (plugin.flagService() == null || !plugin.flagService().flagsEnabled()) {
            tell(player, "<gray>Country flags are currently disabled on this server.</gray>");
            return;
        }
        if (plugin.flagService().isBetterChatInstalled()) {
            String code = plugin.flagService().resolveCountryCode(player.getUniqueId(), player.getName());
            tell(player, "<#63E6BE>BetterChat is installed and manages your flag ("
                    + safe(CountryCatalog.displayName(code)) + " / " + safe(code) + "). Change it using BetterChat's flag command.</#63E6BE>");
            return;
        }
        if (countryQuery == null || countryQuery.isBlank()) {
            if (plugin.featureDialogs() != null) {
                plugin.featureDialogs().openCountryPicker(player, "", 0, false);
            }
            return;
        }
        String resolved = CountryCatalog.resolve(countryQuery).orElse(null);
        if (resolved == null) {
            if (plugin.featureDialogs() != null) {
                plugin.featureDialogs().openCountryPicker(player, countryQuery.trim(), 0, false);
            } else {
                tell(player, "<red>Unknown country:</red> <white>" + safe(countryQuery) + "</white>");
            }
            return;
        }
        plugin.flagService().setPlayerCountry(player, resolved);
        tell(player, "<#51CF66>✓ Country flag set to </#51CF66>"
                + plugin.flagService().flagBadgeMiniForViewer(resolved, player.getUniqueId())
                + " <#FFD43B>" + safe(CountryCatalog.displayName(resolved)) + "</#FFD43B> "
                + "<gray>(GameCraft-only — does not affect other server chat or plugins)</gray>");
    }

    private void openLeaderboardCmd(Player player, String gameId, String sortStr) {
        if (plugin.featureDialogs() == null) return;
        plugin.featureDialogs().openLeaderboard(player, gameId, ProfileStatsStore.LeaderboardSort.parse(sortStr), 0);
    }

    private void handleStatsCommand(Player viewer, String targetName) {
        if (plugin.featureDialogs() == null) return;
        if (targetName == null || targetName.isBlank()) {
            plugin.featureDialogs().openProfileStats(viewer, viewer.getUniqueId(), viewer.getName());
            return;
        }
        Player online = Bukkit.getPlayerExact(targetName);
        if (online != null) {
            plugin.featureDialogs().openProfileStats(viewer, online.getUniqueId(), online.getName());
            return;
        }
        UUID viewerId = viewer.getUniqueId();
        plugin.storage().findPlayerByName(targetName).thenAccept(opt ->
                plugin.services().scheduler().runForEntity(viewerId, () -> {
                    Player cur = Bukkit.getPlayer(viewerId);
                    if (cur == null || !cur.isOnline()) return;
                    if (opt.isEmpty()) {
                        tell(cur, "<yellow>No GameCraft stats found for <white>" + safe(targetName) + "</white>.</yellow>");
                        return;
                    }
                    ProfileStatsStore.PlayerProfile found = opt.get();
                    plugin.featureDialogs().openProfileStats(cur, found.playerId(), found.playerName(), found);
                }, () -> { }));
    }

    private void handleChatCommand(Player player, String channelArg) {
        if (plugin.matchChatService() == null) return;
        Boolean explicit = null;
        if (channelArg != null && !channelArg.isBlank()) {
            if (channelArg.equalsIgnoreCase("match")) explicit = true;
            else if (channelArg.equalsIgnoreCase("global")) explicit = false;
            else {
                tell(player, "<red>Unknown chat channel '" + safe(channelArg) + "'.</red> <gray>Choose <yellow>match</yellow> or <yellow>global</yellow>.</gray>");
                return;
            }
        }
        boolean inMatch = sessions.getPlayerSession(player.getUniqueId())
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS && s.players().size() >= 2)
                .isPresent();
        if (!inMatch) {
            tell(player, "<gray>Match chat is only active during multiplayer GameCraft matches.</gray>");
            return;
        }
        boolean nowMatch = plugin.matchChatService().toggleMatchChat(player, explicit);
        tell(player, nowMatch
                ? "<#63E6BE>✓ Switched to private Match Chat channel.</#63E6BE> <gray>(Prefix with ! for global chat)</gray>"
                : "<#FFD43B>✓ Switched to Global Chat.</#FFD43B> <gray>(Use /gc chat match to return to Match Chat)</gray>");
    }

    private void handleNewsCommand(CommandSender sender) {
        if (plugin.manifestService() == null) {
            tell(sender, "<gray>Manifest service is disabled.</gray>");
            return;
        }
        String current = plugin.getPluginMeta().getVersion();
        boolean isAdmin = hasPerm(sender, "gamecraft.admin");
        UUID viewerId = sender instanceof Player p ? p.getUniqueId() : null;
        List<ManifestData.Announcement> list = plugin.manifestService().activeAnnouncementsFor(current, isAdmin, viewerId, false);
        tell(sender, "<gradient:#FFB703:#FB8500><bold>✦ GAMECRAFT ANNOUNCEMENTS</bold></gradient>");
        if (list.isEmpty()) {
            tell(sender, "<#ADB5BD>No announcements in manifest.xml right now.</#ADB5BD>");
            return;
        }
        for (ManifestData.Announcement a : list) {
            String col = switch (a.level().toLowerCase(Locale.ROOT)) {
                case "critical" -> "#FF6B6B";
                case "warning" -> "#FFD43B";
                default -> "#63E6BE";
            };
            tell(sender, "<" + col + "><bold>◆ " + safe(a.title().isBlank() ? "Notice" : a.title())
                    + "</bold></" + col + "> <dark_gray>—</dark_gray> <#E9ECEF>" + safe(a.message()) + "</#E9ECEF>"
                    + (a.url().isBlank() ? "" : " <#74C0FC>(" + safe(a.url()) + ")</#74C0FC>"));
        }
    }

    private void handlePackCommand(Player player) {
        if (plugin.bedrockBridge() != null && plugin.bedrockBridge().isBedrockPlayer(player.getUniqueId())) {
            tell(player, "<#63E6BE>Bedrock resource packs are pushed automatically by the Geyser GameCraft extension when you join.</#63E6BE>");
            return;
        }
        if (plugin.resourcePackService() == null || !plugin.resourcePackService().sendPackPrompt(player)) {
            tell(player, "<yellow>No Java resource pack URL is configured yet in manifest.xml or config.yml.</yellow>");
        } else {
            tell(player, "<#51CF66>✓ Sent the GameCraft resource pack prompt (flags + 2D boards + custom emoji icons + 3D models)!</#51CF66>");
        }
    }

    private void handleUpdateCheck(CommandSender sender) {
        if (plugin.manifestService() == null) {
            tell(sender, "<red>Manifest service is disabled in config.yml.</red>");
            return;
        }
        tell(sender, "<#74C0FC>Checking manifest.xml…</#74C0FC>");
        String current = plugin.getPluginMeta().getVersion();
        plugin.manifestService().refreshAsync().thenAccept(opt -> {
            if (opt.isEmpty()) {
                tell(sender, "<yellow>Could not fetch manifest.xml (check URL & connectivity in config.yml).</yellow>");
                return;
            }
            ManifestData data = opt.get();
            boolean newer = plugin.manifestService().isUpdateAvailable(current);
            tell(sender, "<gradient:#FFB703:#FB8500><bold>✦ Manifest Status</bold></gradient> "
                    + "<#ADB5BD>Installed:</#ADB5BD> <#E9ECEF>" + safe(current) + "</#E9ECEF> "
                    + "<dark_gray>•</dark_gray> <#ADB5BD>Latest:</#ADB5BD> "
                    + (newer ? "<#51CF66><bold>" : "<#FFD43B>") + safe(data.latestCoreVersion())
                    + (newer ? "</bold> (Update available!)</#51CF66>" : " (Up to date)</#FFD43B>"));
            tell(sender, "<#ADB5BD>Core releases listed:</#ADB5BD> <#74C0FC>" + data.coreReleases().size()
                    + "</#74C0FC> <dark_gray>•</dark_gray> <#ADB5BD>Modules listed:</#ADB5BD> <#63E6BE>"
                    + data.modules().size() + "</#63E6BE>");
            tell(sender, "<gray>Use <yellow>/gc update core [version]</yellow> or <yellow>/gc update module &lt;id|all&gt; [version]</yellow> to download.</gray>");
        });
    }

    private void handleUpdateCore(CommandSender sender, String version) {
        if (plugin.manifestService() == null) return;
        boolean reqHash = plugin.getConfig().getBoolean("updates.require-checksum", false);
        java.nio.file.Path updateDir = plugin.getDataFolder().toPath().getParent().resolve("update");
        tell(sender, "<#74C0FC>Downloading GameCraft Paper core (" + safe(version) + ") from manifest.xml…</#74C0FC>");
        plugin.manifestService().downloadCoreAsync("paper", "", version, updateDir, reqHash).thenAccept(res -> {
            String suffix = res.success() && !res.message().toLowerCase(Locale.ROOT).contains("restart")
                    ? " Restart the server to apply the staged update." : "";
            tell(sender, (res.success() ? "<#51CF66>✓ " : "<#FF6B6B>✕ ") + safe(res.message())
                    + suffix + (res.success() ? "</#51CF66>" : "</#FF6B6B>"));
        });
    }

    private void handleUpdateModule(CommandSender sender, String moduleId, String version) {
        if (plugin.manifestService() == null) return;
        boolean reqHash = plugin.getConfig().getBoolean("updates.require-checksum", false);
        java.nio.file.Path modDir = plugin.getDataFolder().toPath().resolve("modules");
        if ("all".equalsIgnoreCase(moduleId)) {
            List<String> manifestIds = plugin.manifestService().cached()
                    .map(data -> data.modules().stream().map(ManifestData.ModuleCatalogEntry::id).toList())
                    .filter(list -> !list.isEmpty())
                    .orElse(OFFICIAL_GAMES);
            tell(sender, "<#74C0FC>Downloading all " + manifestIds.size() + " official game modules (" + safe(version) + ") sequentially…</#74C0FC>");
            CompletableFuture<Void> chain = CompletableFuture.completedFuture(null);
            for (String id : manifestIds) {
                chain = chain.thenCompose(ignored ->
                        plugin.manifestService().downloadModuleAsync(id, version, modDir, reqHash)
                                .thenAccept(res -> tell(sender, (res.success() ? "<#51CF66>✓ " : "<#FF6B6B>✕ ")
                                        + safe(res.message()) + (res.success() ? "</#51CF66>" : "</#FF6B6B>"))));
            }
            chain.thenRun(() -> tell(sender, "<#63E6BE>✦ Finished downloading official modules. Run <yellow>/gc modules reload</yellow> or restart.</#63E6BE>"));
            return;
        }
        tell(sender, "<#74C0FC>Downloading module '" + safe(moduleId) + "' (" + safe(version) + ") from manifest.xml…</#74C0FC>");
        plugin.manifestService().downloadModuleAsync(moduleId, version, modDir, reqHash).thenAccept(res -> {
            String suffix = res.success() && !res.message().toLowerCase(Locale.ROOT).contains("restart")
                    ? " Run /gc modules reload or restart." : "";
            tell(sender, (res.success() ? "<#51CF66>✓ " : "<#FF6B6B>✕ ") + safe(res.message())
                    + suffix + (res.success() ? "</#51CF66>" : "</#FF6B6B>"));
        });
    }

    private void handleInternalChoice(Player player, String sessionStr, String actionType, String choice) {
        if (!allowChoiceRate(player.getUniqueId())) return;
        try {
            UUID sid = UUID.fromString(sessionStr);
            GameSession active = sessions.getSession(sid).orElse(null);
            if (active == null || active.state() != GameSessionState.IN_PROGRESS) return;
            if (plugin.boardService().isValidChoice(sid, player.getUniqueId(), actionType, choice)) {
                active.sendAction(new GameAction(actionType, player.getUniqueId(), Map.of("choice", choice)));
            }
        } catch (IllegalArgumentException ignored) { }
    }

    private void handleCompactChoice(Player player, String choice) {
        if (!allowChoiceRate(player.getUniqueId())) return;
        GameSession active = sessions.getPlayerSession(player.getUniqueId())
                .filter(s -> s.state() == GameSessionState.IN_PROGRESS).orElse(null);
        if (active == null) return;
        // Resolve actionType against the player's current board snapshot cleanly
        for (String type : List.of("move", "action", "play", "choose", "select", active.moduleId())) {
            if (plugin.boardService().isValidChoice(active.sessionId(), player.getUniqueId(), type, choice)) {
                active.sendAction(new GameAction(type, player.getUniqueId(), Map.of("choice", choice)));
                return;
            }
        }
    }

    private boolean allowChoiceRate(UUID playerId) {
        long now = System.nanoTime();
        Long prev = lastChoiceNanos.get(playerId);
        if (prev != null && now - prev < 60_000_000L) return false;
        lastChoiceNanos.put(playerId, now);
        return true;
    }

    // -------------------------------------------------------------------------
    // /gc modules & /gc thirdparty
    // -------------------------------------------------------------------------
    private void listModules(CommandSender sender, GameModuleManager.ModuleOrigin filter) {
        List<GameModuleManager.DiscoveredModule> all = plugin.moduleManager().discoveredModules().stream()
                .filter(d -> filter == null || d.origin() == filter)
                .toList();
        String heading = filter == null ? "GAMECRAFT MODULES"
                : (filter == GameModuleManager.ModuleOrigin.OFFICIAL ? "OFFICIAL MODULES" : "3RD-PARTY MODULES");
        tell(sender, "<gradient:#FFB703:#FB8500><bold>✦ " + heading + "</bold></gradient> "
                + "<gray>(3rd-party: " + (plugin.moduleManager().isThirdPartyEnabled()
                ? "<#51CF66>enabled</#51CF66>" : "<#FF6B6B>disabled</#FF6B6B>") + ")</gray>");
        if (all.isEmpty()) {
            tell(sender, "<#ADB5BD>No modules found in <#FFD43B>plugins/GameCraft/modules/</#FFD43B>"
                    + (filter == GameModuleManager.ModuleOrigin.THIRD_PARTY ? " or <yellow>modules/third-party/</yellow>" : "") + ".</#ADB5BD>");
            return;
        }
        for (GameModuleManager.DiscoveredModule m : all) {
            String badge = m.origin() == GameModuleManager.ModuleOrigin.THIRD_PARTY
                    ? "<#E599F7>[3rd-Party]</#E599F7>" : "<#63E6BE>[Official]</#63E6BE>";
            String statusBadge = switch (m.status()) {
                case LOADED -> "<#51CF66>✓ Loaded</#51CF66>";
                case DISABLED -> "<gray>Disabled</gray>";
                case BLOCKED_THIRD_PARTY_OFF -> "<#FFD43B>🔒 Locked (3rd-party off)</#FFD43B>";
                case BLOCKED_NOT_ALLOWLISTED -> "<#FFD43B>🔒 Not allowlisted</#FFD43B>";
                case BLOCKED_BY_LIST -> "<#FF6B6B>✕ Blocked</#FF6B6B>";
                case API_MISMATCH -> "<#FF6B6B>✕ API mismatch</#FF6B6B>";
                case ERROR -> "<#FF6B6B>✕ Error</#FF6B6B>";
            };
            tell(sender, badge + " <#FFD43B><bold>" + safe(m.displayName()) + "</bold></#FFD43B> <gray>("
                    + safe(m.id()) + " v" + safe(m.version()) + " by " + safe(m.author()) + ")</gray> — "
                    + statusBadge + (m.status() == GameModuleManager.LoadStatus.LOADED ? "" : " <dark_gray>(" + safe(m.note()) + ")</dark_gray>"));
        }
    }

    private void showModuleInfo(CommandSender sender, String moduleIdRaw) {
        String id = moduleIdRaw.trim().toLowerCase(Locale.ROOT);
        GameModuleManager.DiscoveredModule disc = plugin.moduleManager().getDiscovered(id).orElse(null);
        GameModule loaded = plugin.moduleManager().getModule(id).orElse(null);
        if (disc == null && loaded == null) {
            tell(sender, "<red>No discovered or loaded module with id '" + safe(id) + "'.</red>");
            return;
        }
        String name = loaded != null ? loaded.descriptor().displayName() : disc.displayName();
        String ver = loaded != null ? loaded.descriptor().version() : disc.version();
        String author = loaded != null ? loaded.author() : disc.author();
        String desc = loaded != null ? loaded.descriptor().description() : disc.description();
        String origin = (disc != null ? disc.origin() : plugin.moduleManager().originOf(id)) == GameModuleManager.ModuleOrigin.THIRD_PARTY
                ? "<#E599F7>3rd-Party</#E599F7>" : "<#63E6BE>Official</#63E6BE>";
        tell(sender, "<gradient:#FFB703:#FB8500><bold>✦ " + safe(name) + "</bold></gradient> <gray>(" + safe(id) + " v" + safe(ver) + ")</gray>");
        tell(sender, "<#ADB5BD>Origin:</#ADB5BD> " + origin + " <dark_gray>•</dark_gray> <#ADB5BD>Author:</#ADB5BD> <white>" + safe(author) + "</white>");
        tell(sender, "<#ADB5BD>Description:</#ADB5BD> <#E9ECEF>" + safe(desc) + "</#E9ECEF>");
        if (loaded != null) {
            tell(sender, "<#ADB5BD>Players:</#ADB5BD> <#FFD43B>" + loaded.minPlayers() + "–" + loaded.maxPlayers() + "</#FFD43B>"
                    + " <dark_gray>•</dark_gray> <#ADB5BD>Computer:</#ADB5BD> " + (loaded.supportsComputer() ? "<#51CF66>yes</#51CF66>" : "<gray>no</gray>")
                    + " <dark_gray>•</dark_gray> <#ADB5BD>Draw Offer:</#ADB5BD> " + (loaded.supportsDrawOffer() ? "<#51CF66>yes</#51CF66>" : "<gray>no</gray>"));
        }
        if (disc != null) {
            tell(sender, "<#ADB5BD>JAR:</#ADB5BD> <white>" + safe(disc.jarPath().getFileName().toString())
                    + "</white> <dark_gray>•</dark_gray> <#ADB5BD>Status:</#ADB5BD> <yellow>" + disc.status().name()
                    + "</yellow> <gray>(" + safe(disc.note()) + ")</gray>");
        }
    }

    private void thirdPartyStatus(CommandSender sender) {
        boolean enabled = plugin.moduleManager().isThirdPartyEnabled();
        List<String> allowed = plugin.moduleManager().thirdPartyAllowedIds();
        List<String> blocked = plugin.moduleManager().thirdPartyBlockedIds();
        long tpDiscovered = plugin.moduleManager().discoveredModules().stream()
                .filter(d -> d.origin() == GameModuleManager.ModuleOrigin.THIRD_PARTY).count();
        long tpLoaded = plugin.moduleManager().discoveredModules().stream()
                .filter(d -> d.origin() == GameModuleManager.ModuleOrigin.THIRD_PARTY
                        && d.status() == GameModuleManager.LoadStatus.LOADED).count();
        tell(sender, "<gradient:#E599F7:#74C0FC><bold>✦ 3RD-PARTY MODULE SETTINGS</bold></gradient>");
        tell(sender, "<#ADB5BD>Enabled (config.yml):</#ADB5BD> "
                + (enabled ? "<#51CF66><bold>TRUE</bold></#51CF66>" : "<#FF6B6B><bold>FALSE</bold></#FF6B6B> <gray>(default — opt-in via /gc thirdparty enable)</gray>"));
        tell(sender, "<#ADB5BD>Folder:</#ADB5BD> <white>" + safe(plugin.moduleManager().thirdPartyDir().toString()) + "</white>");
        tell(sender, "<#ADB5BD>Discovered:</#ADB5BD> <#FFD43B>" + tpDiscovered + "</#FFD43B> <dark_gray>•</dark_gray> <#ADB5BD>Loaded:</#ADB5BD> <#51CF66>" + tpLoaded + "</#51CF66>");
        tell(sender, "<#ADB5BD>Allowlist:</#ADB5BD> " + (allowed.isEmpty() ? "<gray>(all non-blocked)</gray>" : "<#63E6BE>" + safe(String.join(", ", allowed)) + "</#63E6BE>"));
        tell(sender, "<#ADB5BD>Blocklist:</#ADB5BD> " + (blocked.isEmpty() ? "<gray>(none)</gray>" : "<#FF6B6B>" + safe(String.join(", ", blocked)) + "</#FF6B6B>"));
        tell(sender, "<gray>Commands: <yellow>/gc thirdparty enable|disable|list|allow &lt;id&gt;|block &lt;id&gt;|unblock &lt;id&gt;|reload</yellow></gray>");
    }

    private void setThirdPartyEnabled(CommandSender sender, boolean enabled) {
        plugin.getConfig().set("modules.third-party.enabled", enabled);
        plugin.saveConfig();
        String msg = plugin.moduleManager().reloadModules();
        tell(sender, (enabled ? "<#51CF66>✓ Enabled" : "<#FFD43B>🔒 Disabled")
                + " 3rd-party GameCraft modules in config.yml.</" + (enabled ? "#51CF66>" : "#FFD43B>")
                + " <gray>" + safe(msg) + "</gray>");
    }

    private void modifyThirdPartyList(CommandSender sender, String rawId, String action) {
        String id = rawId.trim().toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z][a-z0-9-]{1,31}")) {
            tell(sender, "<red>Invalid module id '" + safe(rawId) + "'.</red>");
            return;
        }
        List<String> allowed = new ArrayList<>(plugin.moduleManager().thirdPartyAllowedIds());
        List<String> blocked = new ArrayList<>(plugin.moduleManager().thirdPartyBlockedIds());
        switch (action) {
            case "allow" -> {
                if (!allowed.contains(id)) allowed.add(id);
                blocked.remove(id);
            }
            case "block" -> {
                if (!blocked.contains(id)) blocked.add(id);
                allowed.remove(id);
            }
            case "unblock" -> blocked.remove(id);
            default -> { }
        }
        plugin.getConfig().set("modules.third-party.allowed-ids", allowed);
        plugin.getConfig().set("modules.third-party.blocked-ids", blocked);
        plugin.saveConfig();
        String msg = plugin.moduleManager().reloadModules();
        tell(sender, "<#51CF66>✓ Updated 3rd-party policy (" + safe(action) + " " + safe(id) + ").</#51CF66> <gray>" + safe(msg) + "</gray>");
    }

    private void setModule(CommandSender sender, String moduleId, boolean enabled) {
        String id = moduleId.toLowerCase(Locale.ROOT);
        if (!id.matches("[a-z][a-z0-9-]{1,31}")) {
            tell(sender, "<red>Usage: /gc " + (enabled ? "enable" : "disable") + " ‹module-id›</red>");
            return;
        }
        List<String> ids = new ArrayList<>(plugin.getConfig().getStringList("modules.enabled-games"));
        if (enabled && ids.stream().noneMatch(s -> s.equalsIgnoreCase(id))) ids.add(id);
        else if (!enabled) ids.removeIf(s -> s.equalsIgnoreCase(id));
        plugin.getConfig().set("modules.enabled-games", ids);
        plugin.saveConfig();
        String msg = plugin.moduleManager().reloadModules();
        plugin.moduleManager().checkRegistryAsync();
        tell(sender, "<green>✓ Updated game packs.</green> <gray>" + safe(msg) + "</gray>");
    }

    private void forfeit(Player player) {
        if (sessions.getPlayerSession(player.getUniqueId()).isEmpty()) {
            tell(player, "<gray>You're not in an active game.</gray>");
            return;
        }
        sessions.forfeitPlayer(player, "forfeited the match");
    }

    private void help(CommandSender sender) {
        tell(sender, "<gradient:#FFB703:#FB8500><bold>✦ GAMECRAFT</bold></gradient> <dark_gray>•</dark_gray> <#63E6BE>2D Dialog & 3D Tabletop Cross-Play Games</#63E6BE>");
        tell(sender, "<#FFD43B>/gc play</#FFD43B> <dark_gray>—</dark_gray> <#E9ECEF>Open Lobby Dialog</#E9ECEF> <dark_gray>•</dark_gray> <#FFD43B>/gc mode [2d|3d|auto]</#FFD43B> <dark_gray>—</dark_gray> <#E9ECEF>Switch 2D/3D</#E9ECEF>");
        tell(sender, "<#63E6BE>/gc flag [country]</#63E6BE> <dark_gray>•</dark_gray> <#FFD43B>/gc lb [game] [sort]</#FFD43B> <dark_gray>•</dark_gray> <#74C0FC>/gc stats [player]</#74C0FC>");
        tell(sender, "<#4DABF7>/gc invite ‹player›</#4DABF7> <dark_gray>•</dark_gray> <#51CF66>/gc accept [host]</#51CF66> <dark_gray>•</dark_gray> <#FFD43B>/gc timer [unlimited|5+3|30s]</#FFD43B> <dark_gray>•</dark_gray> <#63E6BE>/gc start</#63E6BE> <dark_gray>•</dark_gray> <#FF6B6B>/gc forfeit</#FF6B6B>");
        tell(sender, "<#74C0FC>/gc chat [match|global]</#74C0FC> <dark_gray>•</dark_gray> <#74C0FC>/gc news</#74C0FC> <dark_gray>•</dark_gray> <#74C0FC>/gc pack</#74C0FC> <dark_gray>•</dark_gray> <#E599F7>/gc clientmod</#E599F7>");
        tell(sender, "<#74C0FC>/gc status</#74C0FC> <dark_gray>•</dark_gray> <#74C0FC>/gc worlds</#74C0FC> <dark_gray>•</dark_gray> <#74C0FC>/gc modules [list|official|thirdparty|info]</#74C0FC> <dark_gray>•</dark_gray> <#E599F7>/gc sit|stand</#E599F7>");
        if (hasPerm(sender, "gamecraft.admin")) {
            tell(sender, "<#FF922B>/gc thirdparty [status|list|enable|disable|allow|block|unblock|reload]</#FF922B>");
            tell(sender, "<#FF922B>/gc update [check|core [ver]|module ‹id|all› [ver]]</#FF922B>");
            tell(sender, "<#FF922B>/gc furniture table|chair|give|remove</#FF922B> <dark_gray>•</dark_gray> <#FF922B>/gc reload</#FF922B> <dark_gray>•</dark_gray> <#FF922B>/gc modules reload</#FF922B>");
        }
    }

    private boolean hasPerm(CommandSender sender, String node) {
        return plugin.luckPerms() != null ? plugin.luckPerms().hasPermission(sender, node) : sender.hasPermission(node);
    }

    private void requirePlayer(CommandSender sender, java.util.function.Consumer<Player> action) {
        if (sender instanceof Player player) {
            action.accept(player);
        } else {
            tell(sender, "<yellow>This command can only be used in-game.</yellow>");
        }
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestGames(SuggestionsBuilder builder) {
        String prefix = builder.getRemainingLowerCase();
        plugin.moduleManager().loadedModules().stream()
                .map(m -> m.descriptor().id())
                .filter(id -> id.startsWith(prefix))
                .forEach(builder::suggest);
        return builder.buildFuture();
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestAllKnownGames(SuggestionsBuilder builder, boolean includeOverall) {
        String prefix = builder.getRemainingLowerCase();
        Set<String> all = new LinkedHashSet<>();
        if (includeOverall) all.add("overall");
        all.addAll(OFFICIAL_GAMES);
        plugin.moduleManager().loadedModules().forEach(m -> all.add(m.descriptor().id()));
        all.stream().filter(id -> id.startsWith(prefix)).forEach(builder::suggest);
        return builder.buildFuture();
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestDiscoveredModules(SuggestionsBuilder builder) {
        String prefix = builder.getRemainingLowerCase();
        plugin.moduleManager().discoveredModules().stream()
                .map(GameModuleManager.DiscoveredModule::id)
                .filter(id -> id.startsWith(prefix))
                .forEach(builder::suggest);
        return builder.buildFuture();
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestThirdPartyIds(SuggestionsBuilder builder) {
        String prefix = builder.getRemainingLowerCase();
        plugin.moduleManager().discoveredModules().stream()
                .filter(d -> d.origin() == GameModuleManager.ModuleOrigin.THIRD_PARTY)
                .map(GameModuleManager.DiscoveredModule::id)
                .filter(id -> id.startsWith(prefix))
                .forEach(builder::suggest);
        return builder.buildFuture();
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestOnlinePlayers(SuggestionsBuilder builder) {
        String prefix = builder.getRemainingLowerCase();
        Bukkit.getOnlinePlayers().stream()
                .map(Player::getName)
                .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                .forEach(builder::suggest);
        if (plugin.proxyService() != null && plugin.proxyService().isEnabled()) {
            plugin.proxyService().remotePlayers().stream()
                    .map(io.github.tis199.gamecraft.paper.proxy.ProxyMessagingService.NetworkPlayer::name)
                    .filter(name -> name.toLowerCase(Locale.ROOT).startsWith(prefix))
                    .forEach(builder::suggest);
        }
        return builder.buildFuture();
    }

    private CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> suggestWords(
            SuggestionsBuilder builder, List<String> words) {
        String prefix = builder.getRemainingLowerCase();
        words.stream().filter(word -> word.startsWith(prefix)).forEach(builder::suggest);
        return builder.buildFuture();
    }

    private static String capitalize(String value) {
        if (value == null || value.isBlank()) return "GameCraft";
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "uno" -> "UNO";
            case "chinese-checkers" -> "Chinese Checkers";
            case "blackjack" -> "Blackjack";
            case "roulette" -> "Roulette";
            default -> value.substring(0, 1).toUpperCase(Locale.ROOT) + value.substring(1).replace('-', ' ');
        };
    }

    private static GameLocation toGameLocation(Location location) {
        return new GameLocation(location.getWorld().getUID(), location.getX(), location.getY(), location.getZ());
    }

    private Component parse(CommandSender sender, String mini) {
        return plugin.miniMessage().parse(mini, sender);
    }

    private void tell(CommandSender sender, String message) {
        if (sender != null && message != null) sender.sendMessage(parse(sender, PREFIX + message));
    }

    private void tellError(CommandSender sender, String rawMessage) {
        if (sender == null || rawMessage == null) return;
        if (rawMessage.startsWith("<red>") || rawMessage.startsWith("<yellow>")) {
            tell(sender, rawMessage);
        } else {
            tell(sender, "<red>" + safe(rawMessage) + "</red>");
        }
    }

    private static Key tableModelKey(String gameId) {
        return Key.key("gamecraft", FurnitureManager.tableModelFor(gameId));
    }

    private String safe(String text) {
        return plugin.miniMessage().escape(text);
    }
}
