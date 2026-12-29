package dev.king.rocketmace;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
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
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public class RocketMace implements ModInitializer {
    private static final String BOT = "EvilKingmoses777";
    // hotbar indexes (your slot number minus 1)
    private static final int MACE = 0, SPEAR = 1, ROCKET = 5, ELY = 7, WIND = 8;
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
    private int speed = 5;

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

    private void stop(MinecraftServer server) {
        if (server.getPlayerList().getPlayerByName(BOT) != null) {
            bot(server, "stop");
            bot(server, "disconnect");
        }
        phase = Phase.IDLE;
    }

    private void give(MinecraftServer server, String slot, String item) {
        run(server, "item replace entity " + BOT + " " + slot + " with " + item);
    }

    private void equip(MinecraftServer server) {
        run(server, "gamemode survival " + BOT);
        run(server, "clear " + BOT);
        give(server, "hotbar." + MACE, "mace[enchantments={density:5,wind_burst:2}]");
        give(server, "hotbar." + SPEAR, "netherite_spear[enchantments={sharpness:5}]");
        give(server, "hotbar." + ROCKET, "firework_rocket[fireworks={flight_duration:3}] 64");
        give(server, "hotbar." + ELY, "elytra");
        give(server, "hotbar." + WIND, "wind_charge 64");
        give(server, "armor.head", "netherite_helmet");
        give(server, "armor.chest", "netherite_chestplate");
        give(server, "armor.legs", "netherite_leggings");
        give(server, "armor.feet", "netherite_boots[enchantments={feather_falling:4}]");
    }

    // select a slot and right-click it, immediately
    private void rightClick(ServerPlayer me, int slot) {
        me.getInventory().setSelectedSlot(slot);
        ItemStack stack = me.getMainHandItem();
        if (stack.is(Items.WIND_CHARGE) || stack.is(Items.FIREWORK_ROCKET)) stack.setCount(64);
        me.gameMode.useItem(me, me.level(), stack, InteractionHand.MAIN_HAND);
    }

    // right-clicking slot 8 swaps it with whatever is on the chest
    private void wear(ServerPlayer me, Item wanted) {
        if (!me.getItemBySlot(EquipmentSlot.CHEST).is(wanted)
                && me.getInventory().getItem(ELY).is(wanted)) rightClick(me, ELY);
    }

    private void jump(ServerPlayer me) {
        if (me.onGround()) me.jumpFromGround();
        me.setOnGround(false);
    }

    // Elytra on + glide, same tick
    private void glide(ServerPlayer me) {
        wear(me, Items.ELYTRA);
        jump(me);
        if (!me.isFallFlying()) me.tryToStartFallFlying();
    }

    private void unglide(ServerPlayer me) {
        wear(me, Items.NETHERITE_CHESTPLATE);
        me.stopFallFlying();
        me.getInventory().setSelectedSlot(MACE);
    }

    private void look(ServerPlayer me, Vec3 point) {
        Vec3 d = point.subtract(me.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        me.setYRot(yaw);
        me.setYHeadRot(yaw);
        me.setXRot((float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z))));
    }

    private void to(Phase next) {
        phase = next;
        ticks = 0;
    }

    private void tick(MinecraftServer server) {
        if (phase == Phase.IDLE) return;
        ticks++;
        if (rocketDelay > 0) rocketDelay--;
        if (spearTimer > 0) spearTimer--;
        int wait = 5 - speed;

        ServerPlayer me = server.getPlayerList().getPlayerByName(BOT);
        ServerPlayer enemy = server.getPlayerList().getPlayer(target);
        if (me == null) {
            if (ticks > 200) stop(server);
            return;
        }
        if (enemy == null || !enemy.isAlive() || !me.isAlive()) return;
        if (me.level() != enemy.level()) return;

        if (phase == Phase.SPAWNING
                || !me.getInventory().getItem(MACE).is(Items.MACE)
                || !me.getInventory().getItem(SPEAR).is(Items.NETHERITE_SPEAR)) {
            equip(server);
            to(Phase.LAUNCH);
            return;
        }

        Vec3 body = enemy.getBoundingBox().getCenter();
        double reach = Math.sqrt(enemy.getBoundingBox().distanceToSqr(me.getEyePosition()));

        switch (phase) {
            case LAUNCH -> {
                if (me.isFallFlying()) {
                    rocketDelay = 0;
                    to(Phase.CLIMB);
                } else if (spearTimer > 18) {
                    return;                                   // let the jab happen
                } else if (me.onGround() && spearTimer == 0 && reach >= 2.0 && reach <= 4.5) {
                    look(me, body);
                    me.getInventory().setSelectedSlot(SPEAR);
                    bot(server, "attack once");
                    spearTimer = 20;
                } else if (me.onGround() && ticks % 12 == 1) {
                    me.setXRot(90);                           // wind charge at feet + jump
                    jump(me);
                    rightClick(me, WIND);
                } else if (!me.onGround() && ticks >= Math.max(3, wait)) {
                    me.setXRot(-60);
                    glide(me);
                }
            }
            case CLIMB -> {
                if (!me.isFallFlying()) { to(Phase.LAUNCH); return; }
                double height = mode == Mode.ROCKET ? ROCKET_HEIGHT : MOMENTUM_HEIGHT;
                Vec3 above = body.add(0, height + 10, 0);
                if (Math.hypot(body.x - me.getX(), body.z - me.getZ()) < 8) above = above.add(8, 0, 0);
                look(me, above);
                if (rocketDelay == 0) {
                    rightClick(me, ROCKET);
                    rocketDelay = 50 - speed * 8;
                }
                if (me.getY() >= enemy.getY() + height) to(Phase.DIVE);
            }
            case BOUNCE -> {                                  // short glide, then chestplate
                look(me, body);
                if (ticks >= wait && ticks < wait + 4) glide(me);
                else if (ticks >= wait + 4) {
                    unglide(me);
                    to(Phase.DIVE);
                }
            }
            case DIVE -> {
                look(me, body);
                if (me.isFallFlying() && reach <= SWAP_AT) {
                    unglide(me);
                } else if (!me.isFallFlying() && reach <= REACH && me.fallDistance > 1.5
                        && enemy.invulnerableTime <= 10) {
                    me.getInventory().setSelectedSlot(MACE);
                    float before = enemy.getHealth() + enemy.getAbsorptionAmount();
                    me.attack(enemy);
                    me.swing(InteractionHand.MAIN_HAND);
                    boolean hit = enemy.getHealth() + enemy.getAbsorptionAmount() < before;
                    if (hit) hits++; else misses++;
                    to(mode == Mode.MOMENTUM && hit ? Phase.BOUNCE : Phase.LAUNCH);
                    if (wait == 0) glide(me);                 // same tick as the hit
                } else if (me.onGround() || ticks > 120) {
                    misses++;
                    to(Phase.LAUNCH);
                }
            }
            default -> { }
        }
    }
}
