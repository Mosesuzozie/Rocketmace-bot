package dev.king.rocketmace;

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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.phys.Vec3;

public class RocketMace implements ModInitializer {
    private static final String BOT = "EvilKingmoses777";
    private static final double HEIGHT = 25;     // climb this far above the target
    private static final double SWAP_AT = 5.0;   // Elytra -> chestplate distance
    private static final double REACH = 3.0;

    private enum Phase { IDLE, SPAWNING, LAUNCH, CLIMB, DIVE }
    private Phase phase = Phase.IDLE;
    private UUID target;
    private int ticks, rocketDelay, hits, misses;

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
        if (server.getPlayerList().getPlayerByName(BOT) == null) {
            // spawns where you are standing, in Survival
            server.getCommands().performPrefixedCommand(c.getSource(), "playerspawn " + BOT + " in survival");
        }
        phase = Phase.SPAWNING;
        return say(c, "Started.");
    }

    private void run(MinecraftServer server, String command) {
        server.getCommands().performPrefixedCommand(
            server.createCommandSourceStack().withSuppressedOutput(), command);
    }

    private void stop(MinecraftServer server) {
        if (server.getPlayerList().getPlayerByName(BOT) != null) run(server, "player " + BOT + " disconnect");
        phase = Phase.IDLE;
    }

    private void equip(MinecraftServer server, ServerPlayer bot) {
        run(server, "item replace entity " + BOT + " hotbar.0 with mace[enchantments={density:5,wind_burst:1}]");
        run(server, "item replace entity " + BOT + " weapon.offhand with firework_rocket[fireworks={flight_duration:1}] 64");
        run(server, "item replace entity " + BOT + " armor.head with netherite_helmet");
        run(server, "item replace entity " + BOT + " armor.legs with netherite_leggings");
        run(server, "item replace entity " + BOT + " armor.feet with netherite_boots[enchantments={feather_falling:4}]");
        bot.getInventory().setSelectedSlot(0);
    }

    private void chest(ServerPlayer bot, boolean elytra) {
        bot.setItemSlot(EquipmentSlot.CHEST, new ItemStack(elytra ? Items.ELYTRA : Items.NETHERITE_CHESTPLATE));
    }

    private void look(ServerPlayer bot, Vec3 point) {
        Vec3 d = point.subtract(bot.getEyePosition());
        float yaw = (float) Math.toDegrees(Math.atan2(-d.x, d.z));
        float pitch = (float) -Math.toDegrees(Math.atan2(d.y, Math.hypot(d.x, d.z)));
        bot.setYRot(yaw);
        bot.setYHeadRot(yaw);
        bot.setXRot(pitch);
    }

    private void rocket(ServerPlayer bot) {
        if (rocketDelay > 0) return;
        ItemStack stack = bot.getOffhandItem();
        if (!stack.is(Items.FIREWORK_ROCKET)) return;
        stack.setCount(64);
        bot.gameMode.useItem(bot, bot.level(), stack, InteractionHand.OFF_HAND);
        rocketDelay = 20;
    }

    private void to(Phase next) {
        phase = next;
        ticks = 0;
    }

    private void tick(MinecraftServer server) {
        if (phase == Phase.IDLE) return;
        ticks++;
        if (rocketDelay > 0) rocketDelay--;

        ServerPlayer bot = server.getPlayerList().getPlayerByName(BOT);
        ServerPlayer enemy = server.getPlayerList().getPlayer(target);
        if (bot == null) {
            if (ticks > 200) stop(server);   // HeroBot never spawned it
            return;
        }
        if (enemy == null || !enemy.isAlive() || !bot.isAlive()) return; // waits, then resumes
        if (bot.level() != enemy.level()) return;

        if (!bot.getMainHandItem().is(Items.MACE) || !bot.getOffhandItem().is(Items.FIREWORK_ROCKET)) {
            equip(server, bot);              // first spawn and after a death
            to(Phase.LAUNCH);
            return;
        }
        if (phase == Phase.SPAWNING) to(Phase.LAUNCH);

        Vec3 body = enemy.getBoundingBox().getCenter();

        switch (phase) {
            case LAUNCH -> {
                chest(bot, true);
                if (bot.onGround()) bot.jumpFromGround();
                else if (bot.isFallFlying() || bot.tryToStartFallFlying()) {
                    rocketDelay = 0;
                    to(Phase.CLIMB);
                }
            }
            case CLIMB -> {
                if (!bot.isFallFlying()) { to(Phase.LAUNCH); return; }
                double flat = Math.hypot(body.x - bot.getX(), body.z - bot.getZ());
                Vec3 above = body.add(0, HEIGHT + 10, 0);
                if (flat < 8) above = above.add(8, 0, 0);   // keep turning, don't stall
                look(bot, above);
                rocket(bot);
                if (bot.getY() >= enemy.getY() + HEIGHT) to(Phase.DIVE);
            }
            case DIVE -> {
                look(bot, body.add(enemy.getDeltaMovement().multiply(3, 0, 3)));
                double reach = Math.sqrt(enemy.getBoundingBox().distanceToSqr(bot.getEyePosition()));
                if (bot.isFallFlying() && reach <= SWAP_AT) {
                    chest(bot, false);
                    bot.stopFallFlying();
                    return;                                  // hit on a later tick
                }
                if (!bot.isFallFlying() && reach <= REACH && bot.fallDistance > 1.5
                        && enemy.invulnerableTime <= 10 && bot.hasLineOfSight(enemy)) {
                    float before = enemy.getHealth() + enemy.getAbsorptionAmount();
                    bot.attack(enemy);                       // vanilla smash damage
                    bot.swing(InteractionHand.MAIN_HAND);
                    if (enemy.getHealth() + enemy.getAbsorptionAmount() < before) hits++;
                    else misses++;
                    to(Phase.LAUNCH);
                } else if (bot.onGround() || ticks > 120) {
                    misses++;
                    to(Phase.LAUNCH);
                }
            }
            default -> { }
        }
    }
}
