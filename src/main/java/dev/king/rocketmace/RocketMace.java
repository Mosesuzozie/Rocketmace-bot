package dev.king.rocketmace;

import com.mojang.brigadier.arguments.IntegerArgumentType;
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
    private static final double ROCKET_HEIGHT = 25;
    private static final double MOMENTUM_HEIGHT = 10;
    private static final double SWAP_AT = 5.0;
    private static final double REACH = 3.0;

    private enum Mode { ROCKET, MOMENTUM }
    private enum Phase { IDLE, SPAWNING, LAUNCH, CLIMB, BOUNCE, DIVE }
    private Mode mode = Mode.ROCKET;
    private Phase phase = Phase.IDLE;
    private UUID target;
    private int ticks, rocketDelay, spearTimer, hits, misses;
    private int speed = 5;   // 1 = slowest, 5 = fastest
    private float healthBeforeHit = -1;

    @Override
    public void onInitialize() {
        CommandRegistrationCallback.EVENT.register((dispatcher, access, env) -> dispatcher.register(
            Commands.literal("rocketmace")
                .requires(Commands.hasPermission(Commands.LEVEL_GAMEMASTERS))
                .then(Commands.literal("target")
                    .then(Commands.argument("player", EntityArgument.player()).executes(this::setTarget)))
                .then(Commands.literal("mode")
                    .then(Commands.literal("rocket").executes(c -> setMode(c, Mode.ROCKET)))
                    .then(Commands.literal("momentum").executes(c -> setMode(c, Mode.MOMENTUM))))
                .then(Commands.literal("speed")
                    .then(Commands.argument("level", IntegerArgumentType.integer(1, 5)).executes(c -> {
                        speed = IntegerArgumentType.getInteger(c, "level");
                        return say(c, "Speed: " + speed);
                    })))
                .then(Commands.literal("start").executes(this::start))
                .then(Commands.literal("stop").executes(c -> {
                    stop(c.getSource().getServer());
                    return say(c, "Stopped.");
                }))
                .then(Commands.literal("status").executes(c -> say(c,
                    "Mode: " + mode + " | Speed: " + speed + " | Phase: " + phase
                    + " | Hits: " + hits + " | Misses: " + misses)))));
        ServerTickEvents.END_SERVER_TICK.register(this::tick);
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> { phase = Phase.IDLE; target = null; });
    }

    private int say(CommandContext<CommandSourceStack> c, String message) {
        c.getSource().sendSuccess(() -> Component.literal(message), false);
        return 1;
    }

    private int setMode(CommandContext<CommandSourceStack> c, Mode next) {
        mode = next;
        if (phase != Phase.IDLE && phase != Phase.SPAWNING) to(Phase.LAUNCH);
        return say(c, "Mode: " + mode);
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
        hits = misses = ticks = spearTimer = 0;
        healthBeforeHit = -1;
        if (server.getPlayerList().getPlayerByName(BOT) == null) {
            server.getCommands().performPrefixedCommand(c.getSource(), "playerspawn " + BOT);
        }
        phase = Phase.SPAWNING;
        return say(c, "Started in " + mode + " mode.");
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
        run(server, "item replace entity " + BOT + " hotbar.0 with mace[enchantments={density:5,wind_burst:2}]");
        run(server, "item replace entity " + BOT + " hotbar.1 with netherite_spear[enchantments={sharpness:5}]");
        run(server, "item replace entity " + BOT + " weapon.offhand with firework_rocket[fireworks={flight_duration:3}] 64");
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

    // Elytra on, and start gliding as soon as the bot is airborne
    private void glide(ServerPlayer me) {
        chest(me, true);
        if (!me.onGround() && !me.isFallFlying()) me.tryToStartFallFlying();
    }

    private void to(Phase next) {
        phase = next;
        ticks = 0;
    }

    private void tick(MinecraftServer server) {
        if (phase == Phase.IDLE) return;
        ticks++;
        if (rocketDelay > 0) rocketDelay--;
        int wait = 5 - speed;   // ticks before re-equipping: 0 at speed 5

        ServerPlayer me = server.getPlayerList().getPlayerByName(BOT);
        ServerPlayer enemy = server.getPlayerList().getPlayer(target);
        if (me == null) {
            if (ticks > 200) stop(server);
            return;
        }
        if (enemy == null || !enemy.isAlive() || !me.isAlive()) return;
        if (me.level() != enemy.level()) return;

        if (healthBeforeHit >= 0) {   // result of the last smash
            boolean hit = enemy.getHealth() + enemy.getAbsorptionAmount() < healthBeforeHit;
            if (hit) hits++; else misses++;
            healthBeforeHit = -1;
            to(mode == Mode.MOMENTUM && hit ? Phase.BOUNCE : Phase.LAUNCH);
            if (wait == 0) glide(me);
            return;
        }

        if (phase == Phase.SPAWNING
                || !me.getInventory().getItem(0).is(Items.MACE)
                || !me.getInventory().getItem(1).is(Items.NETHERITE_SPEAR)
                || !me.getOffhandItem().is(Items.FIREWORK_ROCKET)) {
            equip(server);
            to(Phase.LAUNCH);
            return;
        }

        String enemyName = enemy.getName().getString();
        Vec3 body = enemy.getBoundingBox().getCenter();
        double reach = Math.sqrt(enemy.getBoundingBox().distanceToSqr(me.getEyePosition()));

        if (spearTimer > 0) {
            spearTimer--;
            if (spearTimer == 16) bot(server, "hotbar 1");
        } else if ((phase == Phase.LAUNCH || phase == Phase.BOUNCE)
                && !me.isFallFlying() && reach >= 2.0 && reach <= 4.5) {
            bot(server, "look upon " + enemyName + " closest");
            bot(server, "hotbar 2");
            bot(server, "attack once");
            spearTimer = 20;
        }

        switch (phase) {
            case LAUNCH -> {
                if (ticks >= wait) glide(me);
                if (me.isFallFlying()) {
                    rocketDelay = 0;
                    to(Phase.CLIMB);
                } else if (me.onGround() && ticks % 6 == 1) {
                    bot(server, "jump once");
                }
            }
            case CLIMB -> {
                if (!me.isFallFlying()) { to(Phase.LAUNCH); return; }
                double height = mode == Mode.ROCKET ? ROCKET_HEIGHT : MOMENTUM_HEIGHT;
                Vec3 above = body.add(0, height + 10, 0);
                if (Math.hypot(body.x - me.getX(), body.z - me.getZ()) < 8) above = above.add(8, 0, 0);
                lookAt(server, above);
                if (rocketDelay == 0) {
                    me.getOffhandItem().setCount(64);
                    bot(server, "use once");
                    rocketDelay = 50 - speed * 8;
                }
                if (me.getY() >= enemy.getY() + height) to(Phase.DIVE);
            }
            case BOUNCE -> {
                if (ticks >= wait) glide(me);
                if (me.isFallFlying()) {
                    if (me.getDeltaMovement().y > 0.1)
                        lookAt(server, new Vec3(body.x, me.getEyeY(), body.z));
                    else to(Phase.DIVE);
                } else if ((me.onGround() && ticks > 8) || ticks > 60) {
                    to(Phase.LAUNCH);
                }
            }
            case DIVE -> {
                bot(server, "look upon " + enemyName + " closest");
                if (me.isFallFlying() && reach <= SWAP_AT) {
                    chest(me, false);
                    me.stopFallFlying();
                    bot(server, "hotbar 1");
                } else if (!me.isFallFlying() && reach <= REACH && me.fallDistance > 1.5
                        && me.getMainHandItem().is(Items.MACE) && enemy.invulnerableTime <= 10) {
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
