package com.example.nearradar;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.*;

public class NearRadar implements ModInitializer {
    private static final int DEFAULT_RADIUS = 5000;
    private static final int MAX_IN_BAR = 3;

    private final Map<UUID, Integer> radius = new HashMap<>();
    private final Set<UUID> disabled = new HashSet<>();
    private final Map<UUID, Set<UUID>> seen = new HashMap<>();
    private int ticks;

    private record Target(ServerPlayer player, int distance) {}

    @Override
    public void onInitialize() {
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> seen.remove(handler.getPlayer().getUUID()));
        CommandRegistrationCallback.EVENT.register((dispatcher, registry, env) -> {
            LiteralArgumentBuilder<CommandSourceStack> near = Commands.literal("near")
                    .executes(ctx -> list(ctx.getSource().getPlayerOrException()))
                    .then(Commands.literal("toggle").executes(ctx -> {
                        ServerPlayer p = ctx.getSource().getPlayerOrException();
                        return toggle(p, disabled.contains(p.getUUID()));
                    }))
                    .then(Commands.literal("on").executes(ctx -> toggle(ctx.getSource().getPlayerOrException(), true)))
                    .then(Commands.literal("off").executes(ctx -> toggle(ctx.getSource().getPlayerOrException(), false)))
                    .then(Commands.literal("5000").executes(ctx -> setRadius(ctx.getSource().getPlayerOrException(), 5000)))
                    .then(Commands.literal("10000").executes(ctx -> setRadius(ctx.getSource().getPlayerOrException(), 10000)));
            dispatcher.register(near);
        });
    }

    private void tick(MinecraftServer server) {
        if (++ticks < 20) return; // раз в секунду
        ticks = 0;

        for (ServerPlayer viewer : server.getPlayerList().getPlayers()) {
            if (disabled.contains(viewer.getUUID())) continue;

            List<Target> targets = find(server, viewer);
            Set<UUID> before = seen.getOrDefault(viewer.getUUID(), Set.of());
            Set<UUID> now = new HashSet<>();

            for (Target t : targets) {
                now.add(t.player().getUUID());
                if (!before.contains(t.player().getUUID())) {
                    viewer.sendSystemMessage(Component.literal("§c[Радар] §fОбнаружен игрок " + describe(viewer, t)));
                }
            }
            seen.put(viewer.getUUID(), now);

            if (!targets.isEmpty()) {
                StringBuilder bar = new StringBuilder("§cРядом: §f");
                for (int i = 0; i < Math.min(MAX_IN_BAR, targets.size()); i++) {
                    if (i > 0) bar.append(" §7| §f");
                    bar.append(describe(viewer, targets.get(i)));
                }
                if (targets.size() > MAX_IN_BAR) bar.append(" §7+").append(targets.size() - MAX_IN_BAR);
                viewer.displayClientMessage(Component.literal(bar.toString()), true);
            }
        }
    }

    private List<Target> find(MinecraftServer server, ServerPlayer viewer) {
        int max = radius.getOrDefault(viewer.getUUID(), DEFAULT_RADIUS);
        List<Target> result = new ArrayList<>();
        for (ServerPlayer other : server.getPlayerList().getPlayers()) {
            if (other == viewer || other.level() != viewer.level()) continue;
            if (other.isSpectator() || other.isInvisible()) continue;
            double d = Math.hypot(other.getX() - viewer.getX(), other.getZ() - viewer.getZ());
            if (d <= max) result.add(new Target(other, (int) d));
        }
        result.sort(Comparator.comparingInt(Target::distance));
        return result;
    }

    private String describe(ServerPlayer viewer, Target t) {
        double dx = t.player().getX() - viewer.getX();
        double dz = t.player().getZ() - viewer.getZ();
        // в Minecraft север это -Z, восток это +X
        String[] dirs = {"С", "СВ", "В", "ЮВ", "Ю", "ЮЗ", "З", "СЗ"};
        double angle = Math.toDegrees(Math.atan2(dx, -dz));
        int index = (int) Math.round((angle + 360) % 360 / 45) % 8;
        return t.player().getName().getString() + " " + t.distance() + " м " + dirs[index];
    }

    private int list(ServerPlayer viewer) {
        List<Target> targets = find(viewer.level().getServer(), viewer);
        if (targets.isEmpty()) {
            viewer.sendSystemMessage(Component.literal("§7[Радар] Никого рядом нет"));
        }
        for (Target t : targets) {
            viewer.sendSystemMessage(Component.literal("§c[Радар] §f" + describe(viewer, t)));
        }
        return targets.size();
    }

    private int toggle(ServerPlayer player, boolean on) {
        if (on) disabled.remove(player.getUUID());
        else disabled.add(player.getUUID());
        seen.remove(player.getUUID());
        player.sendSystemMessage(Component.literal(on ? "§a[Радар] Включён" : "§7[Радар] Выключен"));
        return 1;
    }

    private int setRadius(ServerPlayer player, int value) {
        radius.put(player.getUUID(), value);
        seen.remove(player.getUUID());
        player.sendSystemMessage(Component.literal("§a[Радар] Радиус: " + value + " блоков"));
        return 1;
    }
}
