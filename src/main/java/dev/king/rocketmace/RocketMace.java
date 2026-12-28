package dev.king.rocketmace;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.Locale;
import java.util.UUID;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public class RocketMace implements ModInitializer {
    private static final String BOT = "EvilKingmoses777";
    private static final double HEIGHT = 25;
    private static final double SWAP_AT = 5.0;
    private static final double REACH = 3.0;

    private enum Phase { IDLE, SPAWNING, LAUNCH, CLIMB, DIVE }
    private Phase phase = Phase.IDLE;
    private UUID target;
    private int ticks, rocketDelay, hits, misses;
    private float healthBeforeHit = -1;

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
            Commands.literal("rocketmace")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("target")
                    .then(Commands.argument("player", EntityArgument.player()).executes(this::setTarget)))
                .then(Commands.literal("start").executes(this::start))
                .then(Commands.literal("stop").executes(c -> {
                    stop(c.getSource().getServer());
                    return say(c, "Stopped.");
                }))
                .then(Commands.literal("status").executes(c ->
                    say(c, "Phase: " + phase + " | Hits: " + hits + " | Misses: " + misses)))));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> { phase = Phase.IDLE; target = null; });
    }

    private int say(CommandContext<CommandSourceStack> c, String message) {
        c.getSource().sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private int setTarget(CommandContext<CommandSourceStack> c) throws CommandSyntaxException {
        ServerPlayer p = EntityArgument.getPlayer(c, "player");
        if (p.getName().getString().equals(BOT)) return say(c, "The bot can't target itself.");
        target = p.getUUID();
        return say(c, "Target: " + p.getName().getString());
    }

    private int start(CommandContext<CommandSourceStack> c) {
        MinecraftServer server = c.getSource().getServer();
        if (target == null || server.getPlayerList().getPlayer(target) == null)
            return say(c, "Run /rocketmace target <player> first.");
        if (phase != Phase.IDLE) return say(c, "Already running.");
        hits = misses = ticks = 0;
        healthBeforeHit = -1;
        if (server.getPlayerList().getPlayerByName(BOT) == null) {
            server.getCommands().performPrefixedCommand(c.getSource(), "playerspawn " + BOT);
        }
        phase = Phase.SPAWNING;
        return say(c, "Started.");
    }

    private void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(
            server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private void bot(MinecraftServer server, String action) {
        run(server, "player " + BOT + " " + action);
    }

    private void lookAt(MinecraftServer server, Vec3 p) {
        bot(server, String.format(Locale.ROOT, "look at %.2f %.2f %.2f", p.x, p.y, p.z));
    }

    private void stop(MinecraftServer server) {
        if (server.getPlayerList().getPlayerByName(BOT) != null) {
            bot(server, "stop");
            bot(server, "disconnect");
        }
        phase = Phase.IDLE;
    }

    private void equip(MinecraftServer server) {
        run(server, "gamemode survival " + BOT);
        run(server, "item replace entity " + BOT + " hotbar.0 with mace[enchantments={density:5,wind_burst:1}]");
        run(server, "item replace entity " + BOT + " weapon.offhand with firework_rocket[fireworks={flight_duration:1}] 64");
        run(server, "item replace entity " + BOT + " armor.head with netherite_helmet");
        run(server, "item replace entity " + BOT + " armor.legs with netherite_leggings");
        run(server, "item replace entity " + BOT + " armor.feet with netherite_boots[enchantments={feather_falling:4}]");
        bot(server, "hotbar 1");
    }

    private void chest(ServerPlayer player, boolean elytra) {
        var wanted = elytra ? Items.ELYTRA : Items.NETHERITE_CHESTPLATE;
        if (!player.getItemBySlot(EquipmentSlot.CHEST).is(wanted))
            player.setItemSlot(EquipmentSlot.CHEST, new ItemStack(wanted));
    }

    private void to(Phase next) {
        phase = next;
        ticks = 0;
    }

    private void tick(MinecraftServer server) {
        if (phase == Phase.IDLE) return;
        ticks++;
        if (rocketDelay > 0) rocketDelay--;

        ServerPlayer me = server.getPlayerList().getPlayerByName(BOT);
        ServerPlayer enemy = server.getPlayerList().getPlayer(target);
        if (me == null) {
            if (ticks > 200) stop(server);
            return;
        }
        if (enemy == null || !enemy.isAlive() || !me.isAlive()) return;
        if (me.level() != enemy.level()) return;

        if (healthBeforeHit >= 0) {   // result of last tick's attack
            if (enemy.getHealth() + enemy.getAbsorptionAmount() < healthBeforeHit) hits++;
            else misses++;
            healthBeforeHit = -1;
            to(Phase.LAUNCH);
            return;
        }

        if (!me.getMainHandItem().is(Items.MACE) || !me.getOffhandItem().is(Items.FIREWORK_ROCKET)) {
            equip(server);
            to(Phase.LAUNCH);
            return;
        }
        if (phase == Phase.SPAWNING) to(Phase.LAUNCH);

        String enemyName = enemy.getName().getString();
        Vec3 body = enemy.getBoundingBox().getCenter();

        switch (phase) {
            case LAUNCH -> {
                chest(me, true);
                if (me.isFallFlying()) {
                    rocketDelay = 0;
                    to(Phase.CLIMB);
                } else if (ticks % 6 == 1) {
                    bot(server, "jump once");   // jump, then jump mid-air to glide
                }
            }
            case CLIMB -> {
                if (!me.isFallFlying()) { to(Phase.LAUNCH); return; }
                Vec3 above = body.add(0, HEIGHT + 10, 0);
                if (Math.hypot(body.x - me.getX(), body.z - me.getZ()) < 8) above = above.add(8, 0, 0);
                lookAt(server, above);
                if (rocketDelay == 0) {
                    me.getOffhandItem().setCount(64);
                    bot(server, "use once");
                    rocketDelay = 20;
                }
                if (me.getY() >= enemy.getY() + HEIGHT) to(Phase.DIVE);
            }
            case DIVE -> {
                bot(server, "look upon " + enemyName + " closest");
                double reach = Math.sqrt(enemy.getBoundingBox().distanceToSqr(me.getEyePosition()));
                if (me.isFallFlying() && reach <= SWAP_AT) {
                    chest(me, false);
                    me.stopFallFlying();
                } else if (!me.isFallFlying() && reach <= REACH && me.fallDistance > 1.5
                        && enemy.invulnerableTime <= 10) {
                    healthBeforeHit = enemy.getHealth() + enemy.getAbsorptionAmount();
                    bot(server, "attack once");
                } else if (me.onGround() || ticks > 120) {
                    misses++;
                    to(Phase.LAUNCH);
                }
            }
            default -> { }
        }
    }
}
