package com.monvhua.patch;

import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.argument;
import static net.fabricmc.fabric.api.client.command.v2.ClientCommandManager.literal;

import java.io.IOException;
import java.util.Locale;
import java.util.function.Consumer;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;

import org.lwjgl.glfw.GLFW;
import org.slf4j.LoggerFactory;

import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.minecraft.ChatFormatting;
import net.minecraft.client.KeyMapping;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;

import com.monvhua.patch.PatchSwitches.Entry;

final class PatchCommands {
    private static final String ROOT = "mpatch";
    private final PatchSwitches switches;

    PatchCommands(PatchSwitches switches) {
        this.switches = switches;
    }

    void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, access) -> registerCommands(dispatcher));
        for (var entry : switches.entries()) {
            if (!entry.installed() || !entry.metadata().keybind()) {
                continue;
            }
            var key = KeyBindingHelper.registerKeyBinding(new KeyMapping("key.monvhua_patch_loader." + entry.id(),
                    InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_UNKNOWN, "category.monvhua_patch_loader"));
            ClientTickEvents.END_CLIENT_TICK.register(client -> {
                while (key.consumeClick()) {
                    if (client.player != null && client.screen == null) {
                        change(entry, "toggle", text -> client.player.displayClientMessage(text, true), true);
                    }
                }
            });
        }
    }

    void registerCommands(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        var root = literal(ROOT).executes(context -> home(context.getSource()::sendFeedback));
        root.then(literal("list").executes(context -> list(null, context.getSource()::sendFeedback))
                .then(argument("mod", StringArgumentType.word())
                        .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                                switches.entries().stream().map(entry -> entry.metadata().targetMod()).distinct(),
                                builder))
                        .executes(context -> list(StringArgumentType.getString(context, "mod"),
                                context.getSource()::sendFeedback))));
        for (String action : new String[] { "info", "enable", "disable", "toggle" }) {
            root.then(literal(action).then(argument("patch", StringArgumentType.word())
                    .suggests((context, builder) -> SharedSuggestionProvider.suggest(
                            switches.entries().stream().map(Entry::id), builder))
                    .executes(context -> {
                        var id = StringArgumentType.getString(context, "patch");
                        var entry = switches.entry(id);
                        if (entry == null) {
                            context.getSource().sendError(text("unknown", id));
                            return 0;
                        }
                        var source = context.getSource();
                        if (action.equals("info")) {
                            source.sendFeedback(row(entry));
                            source.sendFeedback(text("target", entry.metadata().targetMod(), entry.id()));
                            source.sendFeedback(description(entry));
                            source.sendFeedback(
                                    text(entry.metadata().live() ? "live" : "startup").withStyle(ChatFormatting.GRAY));
                            return 1;
                        }
                        return change(entry, action, source::sendFeedback, false);
                    })));
        }
        root.then(literal("reset").executes(context -> {
            context.getSource().sendFeedback(text("prompt", switches.changes()).append(" ")
                    .append(link(text("confirm"), "reset confirm", text("reset"))));
            return 1;
        }).then(literal("confirm").executes(context -> reset(context.getSource()::sendFeedback))));
        dispatcher.register(root);
    }

    private int home(Consumer<Component> reply) {
        reply.accept(text("home", switches.entries().size(), switches.changes()).withStyle(ChatFormatting.GOLD));
        reply.accept(Component.empty().append(link(text("all"), "list", text("all"))).append("  ")
                .append(link(text("reset"), "reset", text("reset"))));
        return list(null, reply);
    }

    private int list(String mod, Consumer<Component> reply) {
        if (switches.invalid()) {
            reply.accept(text("invalid").withStyle(ChatFormatting.RED));
        }
        int count = 0;
        for (var entry : switches.entries()) {
            if (mod == null || mod.equals(entry.metadata().targetMod())) {
                reply.accept(row(entry));
                count++;
            }
        }
        if (count == 0) {
            reply.accept(
                    text(mod == null ? "empty" : "unknown_mod", mod == null ? "" : mod).withStyle(ChatFormatting.GRAY));
        }
        return count;
    }

    private int change(Entry entry, String action, Consumer<Component> reply, boolean compact) {
        if (!entry.installed()) {
            reply.accept(text("missing", entry.metadata().targetMod()).withStyle(ChatFormatting.RED));
            return 0;
        }
        boolean enabled = switch (action) {
            case "enable" -> true;
            case "disable" -> false;
            case "toggle" -> !entry.selected();
            default -> throw new IllegalArgumentException(action);
        };
        try {
            boolean changed = switches.set(entry.id(), enabled);
            if (compact) {
                reply.accept(name(entry).append("  ").append(status(entry)));
            } else {
                reply.accept(text(changed ? "changed" : "unchanged").append(" ").append(row(entry)));
            }
            return 1;
        } catch (IOException | SecurityException exception) {
            return error(reply, exception);
        }
    }

    private int reset(Consumer<Component> reply) {
        try {
            switches.reset();
            reply.accept(text("done").withStyle(ChatFormatting.GREEN));
            return list(null, reply);
        } catch (IOException | SecurityException exception) {
            return error(reply, exception);
        }
    }

    private int error(Consumer<Component> reply, Exception exception) {
        LoggerFactory.getLogger("Monvhua Patch Loader").warn("Could not save patch settings", exception);
        reply.accept(text(switches.invalid() ? "invalid" : "save_error").withStyle(ChatFormatting.RED));
        return 0;
    }

    private static MutableComponent row(Entry entry) {
        var line = Component.empty().append(link(name(entry), "info " + entry.id(), description(entry)));
        if (!entry.installed()) {
            return line.append(" ")
                    .append(text("missing", entry.metadata().targetMod()).withStyle(ChatFormatting.GRAY));
        }
        for (boolean on : new boolean[] { true, false }) {
            var choice = text(on ? "on" : "off");
            line.append(" ");
            if (entry.selected() == on) {
                line.append(choice.withStyle(on ? ChatFormatting.GREEN : ChatFormatting.WHITE, ChatFormatting.BOLD));
            } else {
                line.append(link(choice, (on ? "enable " : "disable ") + entry.id(),
                        text(entry.metadata().live() ? "live" : "startup")));
            }
        }
        line.append("  ").append(status(entry));
        if (entry.restart()) {
            line.append(" → ")
                    .append(text(entry.selected() ? "restart.on" : "restart.off").withStyle(ChatFormatting.GOLD));
        }
        return line;
    }

    private static MutableComponent name(Entry entry) {
        return Component.translatableWithFallback("mpatch.name." + entry.id(), entry.id());
    }

    private static MutableComponent status(Entry entry) {
        var status = entry.status();
        var color = switch (status) {
            case APPLIED -> ChatFormatting.GREEN;
            case FAILED -> ChatFormatting.RED;
            case PARTIAL, SKIPPED -> ChatFormatting.YELLOW;
            default -> ChatFormatting.GRAY;
        };
        return text("status." + status.name().toLowerCase(Locale.ROOT)).withStyle(color);
    }

    private static MutableComponent description(Entry entry) {
        return Component.translatableWithFallback("mpatch.description." + entry.id(), entry.metadata().description());
    }

    private static MutableComponent text(String key, Object... args) {
        return Component.translatable("mpatch." + key, args);
    }

    private static MutableComponent link(Component label, String action, Component hover) {
        return Component.empty().append("[").append(label).append("]").withStyle(style -> style
                .withColor(ChatFormatting.AQUA).withClickEvent(new ClickEvent.RunCommand("/" + ROOT + " " + action))
                .withHoverEvent(new HoverEvent.ShowText(hover)));
    }
}
