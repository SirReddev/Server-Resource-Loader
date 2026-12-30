package org.vortex.resourceloader.commands;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionProviderCheck;
import net.minecraft.server.permissions.Permissions;
import org.vortex.resourceloader.ResourceLoaderMod;
import org.vortex.resourceloader.config.ModConfig;
import org.vortex.resourceloader.util.FileUtil;
import org.vortex.resourceloader.validation.PackValidator;

import java.io.File;
import java.util.*;
import java.util.concurrent.CompletableFuture;

public class ResourceLoaderCommands {

    private static CompletableFuture<Suggestions> suggest(Iterable<String> candidates, SuggestionsBuilder builder) {
        String remaining = builder.getRemaining().toLowerCase(Locale.ROOT);
        for (String candidate : candidates) {
            if (candidate != null && candidate.toLowerCase(Locale.ROOT).startsWith(remaining)) {
                builder.suggest(candidate);
            }
        }
        return builder.buildFuture();
    }

    private static final SuggestionProvider<CommandSourceStack> PACK_SUGGESTIONS = SuggestionProviders.serverOnly((server, ctx, builder) -> {
        ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
        if (mod != null) {
            Set<String> packs = new HashSet<>(mod.getPackManager().getResourcePacks().keySet());
            if (mod.getConfig().resourcePacks != null) {
                packs.addAll(mod.getConfig().resourcePacks.keySet());
            }
            if (mod.getConfig().githubPacks != null) {
                packs.addAll(mod.getConfig().githubPacks.keySet());
            }
            return suggest(packs, builder);
        }
        return builder.buildFuture();
    });

    private static final SuggestionProvider<CommandSourceStack> AUTOLOAD_SUGGESTIONS = SuggestionProviders.serverOnly((server, ctx, builder) -> {
        ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
        if (mod != null) {
            Set<String> packs = new HashSet<>(mod.getPackManager().getResourcePacks().keySet());
            if (mod.getConfig().resourcePacks != null) {
                packs.addAll(mod.getConfig().resourcePacks.keySet());
            }
            if (mod.getConfig().githubPacks != null) {
                packs.addAll(mod.getConfig().githubPacks.keySet());
            }
            packs.add("clear");
            return suggest(packs, builder);
        }
        return builder.buildFuture();
    });

    private static final PermissionProviderCheck<CommandSourceStack> ADMIN_PERMISSION =
            Commands.hasPermission(new PermissionCheck.Require(Permissions.COMMANDS_GAMEMASTER));

    private static boolean hasAdminPermission(CommandSourceStack source) {
        return source.permissions() != null && source.permissions().hasPermission(Permissions.COMMANDS_GAMEMASTER);
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        registerLoadCommand(dispatcher, "load");
        registerLoadCommand(dispatcher, "resourceload");

        registerUnloadCommand(dispatcher, "unload");
        registerUnloadCommand(dispatcher, "resourceunload");

        registerPackListCommand(dispatcher, "packlist");
        registerPackListCommand(dispatcher, "listpacks");
        registerPackListCommand(dispatcher, "resourcepacks");

        registerAutoLoadCommand(dispatcher, "autoload");

        registerMergeCommand(dispatcher, "mergepack");
        registerMergeCommand(dispatcher, "merge");

        registerCheckPackCommand(dispatcher, "checkpack");
        registerCheckPackCommand(dispatcher, "validatepack");

        registerReloadCommand(dispatcher, "resourcereload");
        registerReloadCommand(dispatcher, "rreload");

        registerClearCacheCommand(dispatcher, "clearcache");
        registerClearCacheCommand(dispatcher, "cacheclear");

        registerVersionCommand(dispatcher, "resourceversion");
        registerVersionCommand(dispatcher, "rversion");

        registerGitHubSyncCommand(dispatcher, "syncgithub");
        registerGitHubSyncCommand(dispatcher, "githubsync");

        registerResourcePackSyncCommand(dispatcher, "syncresourcepack");
        registerResourcePackSyncCommand(dispatcher, "resourcepacksync");
        registerResourcePackSyncCommand(dispatcher, "rsync");

        registerDatapackSyncCommand(dispatcher, "syncdatapack");
        registerDatapackSyncCommand(dispatcher, "datapacksync");
        registerDatapackSyncCommand(dispatcher, "dsync");

        registerHelpCommand(dispatcher, "resourcehelp");
        registerHelpCommand(dispatcher, "rhelp");
    }

    private static final SuggestionProvider<CommandSourceStack> DATAPACK_SUGGESTIONS = SuggestionProviders.serverOnly((server, ctx, builder) -> {
        ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
        if (mod != null && mod.getConfig().datapacks != null && mod.getConfig().datapacks.githubDatapacks != null) {
            return suggest(mod.getConfig().datapacks.githubDatapacks.keySet(), builder);
        }
        return builder.buildFuture();
    });

    private static void registerDatapackSyncCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .requires(ADMIN_PERMISSION)
                .executes(ctx -> {
                    ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                    if (mod.getConfig().datapacks == null || mod.getConfig().datapacks.githubDatapacks == null || mod.getConfig().datapacks.githubDatapacks.isEmpty()) {
                        ctx.getSource().sendFailure(Component.literal("§cNo GitHub repository datapacks configured in config.json."));
                        return 0;
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal("§7Checking all configured GitHub datapacks for updates..."), false);
                    mod.getDatapackSync().syncAllAutoUpdateDatapacks();
                    ctx.getSource().sendSuccess(() -> Component.literal("§aGitHub datapack sync triggered in background."), false);
                    return 1;
                })
                .then(Commands.argument("datapack", StringArgument.string())
                        .suggests(DATAPACK_SUGGESTIONS)
                        .executes(ctx -> {
                            String dpName = StringArgument.getString(ctx, "datapack").toLowerCase();
                            ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                            if (mod.getConfig().datapacks == null || mod.getConfig().datapacks.githubDatapacks == null || !mod.getConfig().datapacks.githubDatapacks.containsKey(dpName)) {
                                ctx.getSource().sendFailure(Component.literal("§cNo GitHub repository source found for datapack: " + dpName));
                                return 0;
                            }
                            ModConfig.GitHubRepoSource source = mod.getConfig().datapacks.githubDatapacks.get(dpName);
                            ctx.getSource().sendSuccess(() -> Component.literal("§7Syncing GitHub datapack '§e" + dpName + "§7' from repo §b" + source.repo + "§7..."), false);
                            mod.getDatapackSync().syncDatapack(dpName, source, true).thenAcceptAsync(file -> {
                                ctx.getSource().sendSuccess(() -> Component.literal("§aSuccessfully updated GitHub datapack '§e" + dpName + "§a' (commit: §b" + source.lastCommitSha.substring(0, Math.min(7, source.lastCommitSha.length())) + "§a)!"), false);
                            }).exceptionally(ex -> {
                                ctx.getSource().sendFailure(Component.literal("§cFailed to sync GitHub datapack: " + ex.getMessage()));
                                return null;
                            });
                            return 1;
                        })
                )
        );
    }

    private static final SuggestionProvider<CommandSourceStack> GITHUB_ALL_SUGGESTIONS = SuggestionProviders.serverOnly((server, ctx, builder) -> {
        ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
        if (mod != null) {
            Set<String> names = new HashSet<>();
            if (mod.getConfig().githubPacks != null) {
                names.addAll(mod.getConfig().githubPacks.keySet());
            }
            if (mod.getConfig().datapacks != null && mod.getConfig().datapacks.githubDatapacks != null) {
                names.addAll(mod.getConfig().datapacks.githubDatapacks.keySet());
            }
            return suggest(names, builder);
        }
        return builder.buildFuture();
    });

    private static void registerGitHubSyncCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .requires(ADMIN_PERMISSION)
                .executes(ctx -> {
                    ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                    boolean hasResourcePacks = mod.getConfig().githubPacks != null && !mod.getConfig().githubPacks.isEmpty();
                    boolean hasDatapacks = mod.getConfig().datapacks != null
                            && mod.getConfig().datapacks.enabled
                            && mod.getConfig().datapacks.githubDatapacks != null
                            && !mod.getConfig().datapacks.githubDatapacks.isEmpty();

                    if (!hasResourcePacks && !hasDatapacks) {
                        ctx.getSource().sendFailure(Component.literal("§cNo GitHub resource packs or datapacks configured in config.json."));
                        return 0;
                    }

                    ctx.getSource().sendSuccess(() -> Component.literal("§7Checking configured GitHub resource packs and datapacks for updates..."), false);
                    if (hasResourcePacks) {
                        mod.getGitHubSync().syncAllAutoUpdatePacks();
                    }
                    if (hasDatapacks) {
                        mod.getDatapackSync().syncAllAutoUpdateDatapacks();
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal("§aGitHub sync triggered in background (resource packs & datapacks)."), false);
                    return 1;
                })
                .then(Commands.argument("name", StringArgument.string())
                        .suggests(GITHUB_ALL_SUGGESTIONS)
                        .executes(ctx -> {
                            String targetName = StringArgument.getString(ctx, "name").toLowerCase();
                            ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                            boolean matchedPack = mod.getConfig().githubPacks != null && mod.getConfig().githubPacks.containsKey(targetName);
                            boolean matchedDatapack = mod.getConfig().datapacks != null
                                    && mod.getConfig().datapacks.enabled
                                    && mod.getConfig().datapacks.githubDatapacks != null
                                    && mod.getConfig().datapacks.githubDatapacks.containsKey(targetName);

                            if (!matchedPack && !matchedDatapack) {
                                ctx.getSource().sendFailure(Component.literal("§cNo GitHub resource pack or datapack source found for: " + targetName));
                                return 0;
                            }

                            if (matchedPack) {
                                ModConfig.GitHubRepoSource source = mod.getConfig().githubPacks.get(targetName);
                                ctx.getSource().sendSuccess(() -> Component.literal("§7Syncing GitHub resource pack '§e" + targetName + "§7' from repo §b" + source.repo + "§7..."), false);
                                mod.getGitHubSync().syncPack(targetName, source, true).thenAcceptAsync(file -> {
                                    ctx.getSource().sendSuccess(() -> Component.literal("§aSuccessfully updated GitHub resource pack '§e" + targetName + "§a' (commit: §b" + source.lastCommitSha.substring(0, Math.min(7, source.lastCommitSha.length())) + "§a)!"), false);
                                }).exceptionally(ex -> {
                                    ctx.getSource().sendFailure(Component.literal("§cFailed to sync GitHub resource pack: " + ex.getMessage()));
                                    return null;
                                });
                            }

                            if (matchedDatapack) {
                                ModConfig.GitHubRepoSource source = mod.getConfig().datapacks.githubDatapacks.get(targetName);
                                ctx.getSource().sendSuccess(() -> Component.literal("§7Syncing GitHub datapack '§e" + targetName + "§7' from repo §b" + source.repo + "§7..."), false);
                                mod.getDatapackSync().syncDatapack(targetName, source, true).thenAcceptAsync(file -> {
                                    ctx.getSource().sendSuccess(() -> Component.literal("§aSuccessfully updated GitHub datapack '§e" + targetName + "§a' (commit: §b" + source.lastCommitSha.substring(0, Math.min(7, source.lastCommitSha.length())) + "§a)!"), false);
                                }).exceptionally(ex -> {
                                    ctx.getSource().sendFailure(Component.literal("§cFailed to sync GitHub datapack: " + ex.getMessage()));
                                    return null;
                                });
                            }

                            return 1;
                        })
                )
        );
    }

    private static void registerResourcePackSyncCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .requires(ADMIN_PERMISSION)
                .executes(ctx -> {
                    ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                    if (mod.getConfig().githubPacks == null || mod.getConfig().githubPacks.isEmpty()) {
                        ctx.getSource().sendFailure(Component.literal("§cNo GitHub repository resource packs configured in config.json."));
                        return 0;
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal("§7Checking all configured GitHub repository resource packs for updates..."), false);
                    mod.getGitHubSync().syncAllAutoUpdatePacks();
                    ctx.getSource().sendSuccess(() -> Component.literal("§aGitHub resource pack sync triggered in background."), false);
                    return 1;
                })
                .then(Commands.argument("pack", StringArgument.string())
                        .suggests(PACK_SUGGESTIONS)
                        .executes(ctx -> {
                            String packName = StringArgument.getString(ctx, "pack").toLowerCase();
                            ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                            if (mod.getConfig().githubPacks == null || !mod.getConfig().githubPacks.containsKey(packName)) {
                                ctx.getSource().sendFailure(Component.literal("§cNo GitHub repository source found for resource pack: " + packName));
                                return 0;
                            }
                            ModConfig.GitHubRepoSource source = mod.getConfig().githubPacks.get(packName);
                            ctx.getSource().sendSuccess(() -> Component.literal("§7Syncing GitHub resource pack '§e" + packName + "§7' from repo §b" + source.repo + "§7..."), false);
                            mod.getGitHubSync().syncPack(packName, source, true).thenAcceptAsync(file -> {
                                ctx.getSource().sendSuccess(() -> Component.literal("§aSuccessfully updated GitHub resource pack '§e" + packName + "§a' (commit: §b" + source.lastCommitSha.substring(0, Math.min(7, source.lastCommitSha.length())) + "§a)!"), false);
                            }).exceptionally(ex -> {
                                ctx.getSource().sendFailure(Component.literal("§cFailed to sync GitHub resource pack: " + ex.getMessage()));
                                return null;
                            });
                            return 1;
                        })
                )
        );
    }

    private static void registerLoadCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendFailure(ResourceLoaderMod.getInstance().getMessageManager().getMessage("general.players-only"));
                        return 0;
                    }
                    String defaultPack = ResourceLoaderMod.getInstance().getConfig().serverPack;
                    if (defaultPack == null || defaultPack.isBlank()) {
                        player.sendSystemMessage(ResourceLoaderMod.getInstance().getMessageManager().getMessage("resource-packs.no-default"));
                        return 0;
                    }
                    ResourceLoaderMod.getInstance().getPackManager().sendResourcePack(player, "server");
                    return 1;
                })
                .then(Commands.argument("pack", StringArgument.string())
                        .suggests(PACK_SUGGESTIONS)
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayer();
                            if (player == null) {
                                ctx.getSource().sendFailure(ResourceLoaderMod.getInstance().getMessageManager().getMessage("general.players-only"));
                                return 0;
                            }
                            String packName = StringArgument.getString(ctx, "pack");
                            ResourceLoaderMod.getInstance().getPackManager().sendResourcePack(player, packName);
                            return 1;
                        })
                        .then(Commands.argument("targets", EntityArgument.players())
                                .requires(ADMIN_PERMISSION)
                                .executes(ctx -> {
                                    String packName = StringArgument.getString(ctx, "pack");
                                    Collection<ServerPlayer> targets = EntityArgument.getPlayers(ctx, "targets");
                                    for (ServerPlayer target : targets) {
                                        ResourceLoaderMod.getInstance().getPackManager().sendResourcePack(target, packName);
                                    }
                                    ctx.getSource().sendSuccess(() -> Component.literal("§aSent resource pack '§e" + packName + "§a' to " + targets.size() + " player(s)."), false);
                                    return targets.size();
                                })
                        )
                )
        );
    }

    private static void registerUnloadCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendFailure(ResourceLoaderMod.getInstance().getMessageManager().getMessage("general.players-only"));
                        return 0;
                    }
                    ResourceLoaderMod.getInstance().getPackManager().unloadResourcePack(player, null);
                    return 1;
                })
                .then(Commands.argument("pack", StringArgument.string())
                        .suggests(PACK_SUGGESTIONS)
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayer();
                            if (player == null) {
                                ctx.getSource().sendFailure(ResourceLoaderMod.getInstance().getMessageManager().getMessage("general.players-only"));
                                return 0;
                            }
                            String packName = StringArgument.getString(ctx, "pack");
                            ResourceLoaderMod.getInstance().getPackManager().unloadResourcePack(player, packName);
                            return 1;
                        })
                )
        );
    }

    private static void registerPackListCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .executes(ctx -> {
                    ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                    Map<String, File> packs = mod.getPackManager().getResourcePacks();
                    Map<String, String> configPacks = mod.getConfig().resourcePacks;

                    Map<String, ModConfig.GitHubRepoSource> githubPacks = mod.getConfig().githubPacks;

                    ctx.getSource().sendSuccess(() -> mod.getMessageManager().getMessageWithoutPrefix("list.header"), false);

                    String serverPack = mod.getConfig().serverPack;
                    if (serverPack != null && !serverPack.isBlank()) {
                        ctx.getSource().sendSuccess(() -> mod.getMessageManager().formatMessageWithoutPrefix("list.default-pack", "pack", serverPack), false);
                    }

                    Set<String> allPackNames = new TreeSet<>(packs.keySet());
                    if (configPacks != null) {
                        allPackNames.addAll(configPacks.keySet());
                    }
                    if (githubPacks != null) {
                        allPackNames.addAll(githubPacks.keySet());
                    }

                    if (allPackNames.isEmpty()) {
                        ctx.getSource().sendSuccess(() -> mod.getMessageManager().getMessageWithoutPrefix("list.no-packs"), false);
                    } else {
                        for (String packName : allPackNames) {
                            File file = packs.get(packName);
                            String type;
                            if (githubPacks != null && githubPacks.containsKey(packName)) {
                                type = "GitHub Repo";
                            } else if (file != null) {
                                type = "Local";
                            } else {
                                type = "Remote URL";
                            }
                            String size = (file != null && file.exists()) ? FileUtil.formatFileSize(file.length()) : (type.equals("GitHub Repo") ? "Sync" : "Remote");

                            MutableComponent line = Component.literal("§7• §f" + packName + " §7(§b" + type + "§7, §a" + size + "§7) ")
                                    .append(Component.literal("§e[Load]")
                                            .withStyle(style -> style
                                                    .withColor(ChatFormatting.YELLOW)
                                                    .withClickEvent(new ClickEvent.RunCommand("/load " + packName))
                                                    .withHoverEvent(new HoverEvent.ShowText(Component.literal("§eClick to load " + packName)))
                                            )
                                    );
                            ctx.getSource().sendSuccess(() -> line, false);
                        }
                    }

                    ctx.getSource().sendSuccess(() -> mod.getMessageManager().getMessageWithoutPrefix("list.footer"), false);
                    return 1;
                })
        );
    }

    private static void registerAutoLoadCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendFailure(ResourceLoaderMod.getInstance().getMessageManager().getMessage("general.players-only"));
                        return 0;
                    }
                    ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                    List<String> preferences = mod.getPackManager().getPlayerPreferences(player.getUUID());
                    if (preferences.isEmpty()) {
                        player.sendSystemMessage(mod.getMessageManager().getMessage("autoload.no-preference"));
                    } else {
                        player.sendSystemMessage(mod.getMessageManager().formatMessage("autoload.current-preference", "pack", preferences.get(0)));
                    }
                    return 1;
                })
                .then(Commands.argument("pack", StringArgument.string())
                        .suggests(AUTOLOAD_SUGGESTIONS)
                        .executes(ctx -> {
                            ServerPlayer player = ctx.getSource().getPlayer();
                            if (player == null) {
                                ctx.getSource().sendFailure(ResourceLoaderMod.getInstance().getMessageManager().getMessage("general.players-only"));
                                return 0;
                            }
                            String packName = StringArgument.getString(ctx, "pack").toLowerCase();
                            ResourceLoaderMod mod = ResourceLoaderMod.getInstance();

                            if (packName.equalsIgnoreCase("clear")) {
                                mod.getPackManager().clearPlayerPreferences(player.getUUID());
                                player.sendSystemMessage(mod.getMessageManager().getMessage("autoload.cleared"));
                                return 1;
                            }

                            if (!mod.getPackManager().getResourcePacks().containsKey(packName) &&
                                    (mod.getConfig().resourcePacks == null || !mod.getConfig().resourcePacks.containsKey(packName))) {
                                player.sendSystemMessage(mod.getMessageManager().formatMessage("general.invalid-pack", "pack", packName));
                                return 0;
                            }

                            mod.getPackManager().setPlayerPreference(player.getUUID(), packName);
                            player.sendSystemMessage(mod.getMessageManager().formatMessage("autoload.set", "pack", packName));
                            mod.getPackManager().sendResourcePack(player, packName);
                            return 1;
                        })
                )
        );
    }

    private static void registerMergeCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .requires(ADMIN_PERMISSION)
                .then(Commands.argument("output", StringArgument.string())
                        .then(Commands.argument("packs", StringArgument.greedyString())
                                .executes(ctx -> {
                                    String output = StringArgument.getString(ctx, "output");
                                    String rawPacks = StringArgument.getString(ctx, "packs");
                                    String[] splitPacks = rawPacks.split("\\s+");

                                    if (splitPacks.length < 2) {
                                        ctx.getSource().sendFailure(ResourceLoaderMod.getInstance().getMessageManager().getMessage("merge.no-packs"));
                                        return 0;
                                    }

                                    ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                                    List<File> filesToMerge = new ArrayList<>();
                                    for (String p : splitPacks) {
                                        File f = mod.getPackManager().getResourcePacks().get(p.toLowerCase());
                                        if (f == null || !f.exists()) {
                                            ctx.getSource().sendFailure(mod.getMessageManager().formatMessage("merge.invalid-pack", "pack", p));
                                            return 0;
                                        }
                                        filesToMerge.add(f);
                                    }

                                    ctx.getSource().sendSuccess(() -> mod.getMessageManager().getMessage("merge.started"), false);
                                    new Thread(() -> {
                                        try {
                                            File merged = mod.getPackMerger().mergeResourcePacks(filesToMerge, output);
                                            mod.getPackManager().loadResourcePacks(false);
                                            ctx.getSource().sendSuccess(() -> mod.getMessageManager().formatMessage("merge.success", "pack", merged.getName()), false);
                                        } catch (Exception e) {
                                            ctx.getSource().sendFailure(mod.getMessageManager().formatMessage("merge.failed", "error", e.getMessage()));
                                        }
                                    }, "ResourceLoader-Merge").start();

                                    return 1;
                                })
                        )
                )
        );
    }

    private static void registerCheckPackCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .requires(ADMIN_PERMISSION)
                .then(Commands.argument("pack", StringArgument.string())
                        .suggests(PACK_SUGGESTIONS)
                        .executes(ctx -> {
                            String packName = StringArgument.getString(ctx, "pack").toLowerCase();
                            ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                            File packFile = mod.getPackManager().getResourcePacks().get(packName);

                            if (packFile == null || !packFile.exists()) {
                                ctx.getSource().sendFailure(mod.getMessageManager().formatMessage("resource-packs.file-not-found", "pack", packName));
                                return 0;
                            }

                            PackValidator validator = new PackValidator();
                            PackValidator.ValidationResult result = validator.validate(packFile);

                            ctx.getSource().sendSuccess(() -> Component.literal("§6=== Pack Validation: §e" + packName + " §6==="), false);
                            for (String issue : result.getFormattedIssues()) {
                                ctx.getSource().sendSuccess(() -> Component.literal(issue), false);
                            }
                            ctx.getSource().sendSuccess(() -> Component.literal("§6================================="), false);
                            return 1;
                        })
                )
        );
    }

    private static void registerReloadCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .requires(ADMIN_PERMISSION)
                .executes(ctx -> {
                    try {
                        ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                        mod.reload();
                        ctx.getSource().sendSuccess(() -> mod.getMessageManager().getMessage("general.reload-success"), false);
                        return 1;
                    } catch (Exception e) {
                        ctx.getSource().sendFailure(ResourceLoaderMod.getInstance().getMessageManager().formatMessage("general.reload-failed", "error", e.getMessage()));
                        return 0;
                    }
                })
        );
    }

    private static void registerClearCacheCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .requires(ADMIN_PERMISSION)
                .executes(ctx -> {
                    ResourceLoaderMod mod = ResourceLoaderMod.getInstance();
                    mod.getPackManager().getPackCache().clearCache();
                    mod.getPackManager().getHashCache().clearAllCache();
                    ctx.getSource().sendSuccess(() -> mod.getMessageManager().getMessage("cache.cleared"), false);
                    return 1;
                })
        );
    }

    private static void registerVersionCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .requires(ADMIN_PERMISSION)
                .executes(ctx -> {
                    String version = FabricLoader.getInstance()
                            .getModContainer(ResourceLoaderMod.MOD_ID)
                            .map(c -> c.getMetadata().getVersion().getFriendlyString())
                            .orElse("unknown");
                    ctx.getSource().sendSuccess(() -> Component.literal("§7[§eResourceLoader§7] §aVersion: §f" + version + " §7(Fabric Server Mod)"), false);
                    return 1;
                })
        );
    }

    private static void registerHelpCommand(CommandDispatcher<CommandSourceStack> dispatcher, String name) {
        dispatcher.register(Commands.literal(name)
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal("§6=== ResourceLoader Help ==="), false);
                    ctx.getSource().sendSuccess(() -> Component.literal("§e/load [pack] §7- Load server resource pack"), false);
                    ctx.getSource().sendSuccess(() -> Component.literal("§e/unload [pack] §7- Unload / remove server resource pack"), false);
                    ctx.getSource().sendSuccess(() -> Component.literal("§e/packlist §7- List available resource packs"), false);
                    ctx.getSource().sendSuccess(() -> Component.literal("§e/autoload <pack|clear> §7- Set preferred join pack"), false);
                    if (hasAdminPermission(ctx.getSource())) {
                        ctx.getSource().sendSuccess(() -> Component.literal("§6=== Admin Commands ==="), false);
                        ctx.getSource().sendSuccess(() -> Component.literal("§e/load <pack> <targets> §7- Send pack to specific players"), false);
                        ctx.getSource().sendSuccess(() -> Component.literal("§e/mergepack <output> <p1> <p2>... §7- Merge resource packs"), false);
                        ctx.getSource().sendSuccess(() -> Component.literal("§e/checkpack <pack> §7- Validate pack structure & textures"), false);
                        ctx.getSource().sendSuccess(() -> Component.literal("§e/resourcereload §7- Reload configuration & packs"), false);
                        ctx.getSource().sendSuccess(() -> Component.literal("§e/syncgithub [name] §7- Sync resource packs & datapacks from GitHub"), false);
                        ctx.getSource().sendSuccess(() -> Component.literal("§e/syncresourcepack [pack] §7- Sync resource packs from GitHub"), false);
                        ctx.getSource().sendSuccess(() -> Component.literal("§e/syncdatapack [name] §7- Sync datapacks from GitHub"), false);
                        ctx.getSource().sendSuccess(() -> Component.literal("§e/clearcache §7- Clear downloaded packs cache"), false);
                        ctx.getSource().sendSuccess(() -> Component.literal("§e/resourceversion §7- Show mod version"), false);
                    }
                    ctx.getSource().sendSuccess(() -> Component.literal("§6=========================="), false);
                    return 1;
                })
        );
    }
}
