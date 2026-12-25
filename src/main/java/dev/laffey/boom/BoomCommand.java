package dev.laffey.boom;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.context.CommandContext;
import dev.laffey.boom.network.BoomSync;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.BooleanArgument;
import net.minecraft.commands.arguments.DoubleArgument;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.network.chat.Component;

/**
 * Registers the op-only {@code /boom} command tree.
 *
 * <p>Call {@link #register()} once from the mod initializer so the callback is
 * attached to Fabric API's command registration event.</p>
 */
public final class BoomCommand {
	private static boolean registered;

	private BoomCommand() {
	}

	/** Attaches the command tree to Fabric API's command registration event. */
	public static void register() {
		if (registered) {
			return;
		}

		registered = true;
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> registerCommands(dispatcher));
	}

	public static void registerCommands(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("boom")
				.requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
				.then(Commands.literal("on")
						.executes(BoomCommand::setEnabled))
				.then(Commands.literal("off")
						.executes(BoomCommand::setDisabled))
				.then(Commands.literal("status")
						.executes(BoomCommand::status))
				.then(Commands.literal("reload")
						.executes(BoomCommand::reload))
				.then(Commands.literal("set")
						.then(Commands.literal("triggerDistance")
								.then(Commands.argument("value", DoubleArgument.doubleArg(0.5D))
										.executes(BoomCommand::setTriggerDistance)))
						.then(Commands.literal("cancelDistance")
								.then(Commands.argument("value", DoubleArgument.doubleArg(1.0D))
										.executes(BoomCommand::setCancelDistance)))
						.then(Commands.literal("fuseTicks")
								.then(Commands.argument("value", IntegerArgument.integer(1))
										.executes(BoomCommand::setFuseTicks)))
						.then(Commands.literal("explosionPower")
								.then(Commands.argument("value", FloatArgument.floatArg(0.0F))
										.executes(BoomCommand::setExplosionPower)))
						.then(Commands.literal("breakBlocks")
								.then(Commands.argument("value", BooleanArgument.bool())
										.executes(BoomCommand::setBreakBlocks)))
						.then(Commands.literal("triggerOnCreative")
								.then(Commands.argument("value", BooleanArgument.bool())
										.executes(BoomCommand::setTriggerOnCreative)))
						.then(Commands.literal("explodeDroppedItems")
								.then(Commands.argument("value", BooleanArgument.bool())
										.executes(BoomCommand::setExplodeDroppedItems)))
						.then(Commands.literal("explodePlayers")
								.then(Commands.argument("value", BooleanArgument.bool())
										.executes(BoomCommand::setExplodePlayers)))));
	}

	private static int setEnabled(CommandContext<CommandSourceStack> context) {
		BoomConfig.update(config -> config.enabled = true);
		BoomSync.broadcast(context.getSource().getServer());
		context.getSource().sendSuccess(() -> Component.literal("boom 已启用"), true);
		return 1;
	}

	private static int setDisabled(CommandContext<CommandSourceStack> context) {
		BoomConfig.update(config -> config.enabled = false);
		BoomLogic.clear();
		BoomSync.broadcast(context.getSource().getServer());
		context.getSource().sendSuccess(() -> Component.literal("boom 已禁用"), true);
		return 1;
	}

	private static int status(CommandContext<CommandSourceStack> context) {
		BoomConfig.Data config = BoomConfig.get();
		String message = "boom 状态: " + (config.enabled ? "已启用" : "已禁用")
				+ " | triggerDistance=" + config.triggerDistance
				+ " | cancelDistance=" + config.cancelDistance
				+ " | fuseTicks=" + config.fuseTicks
				+ " | explosionPower=" + config.explosionPower
				+ " | breakBlocks=" + config.breakBlocks
				+ " | triggerOnCreative=" + config.triggerOnCreative
				+ " | explodeDroppedItems=" + config.explodeDroppedItems
				+ " | explodePlayers=" + config.explodePlayers;
		context.getSource().sendSuccess(() -> Component.literal(message), false);
		return 1;
	}

	private static int reload(CommandContext<CommandSourceStack> context) {
		boolean ok = BoomConfig.load();
		BoomLogic.reconcileConfig();
		BoomSync.broadcast(context.getSource().getServer());
		if (ok) {
			context.getSource().sendSuccess(() -> Component.literal("boom 配置已重新加载"), true);
			return 1;
		}
		context.getSource().sendFailure(Component.literal("boom 配置文件损坏，已备份为 config/boom.json.broken，继续沿用当前配置"));
		return 0;
	}

	private static int setTriggerDistance(CommandContext<CommandSourceStack> context) {
		double value = DoubleArgument.getDouble(context, "value");
		BoomConfig.update(config -> config.triggerDistance = value);
		BoomSync.broadcast(context.getSource().getServer());
		BoomConfig.Data config = BoomConfig.get();
		context.getSource().sendSuccess(() -> Component.literal("boom.triggerDistance 已设置为 " + config.triggerDistance
				+ " (cancelDistance=" + config.cancelDistance + ")"), true);
		return 1;
	}

	private static int setCancelDistance(CommandContext<CommandSourceStack> context) {
		double value = DoubleArgument.getDouble(context, "value");
		BoomConfig.update(config -> config.cancelDistance = value);
		BoomSync.broadcast(context.getSource().getServer());
		BoomConfig.Data config = BoomConfig.get();
		context.getSource().sendSuccess(() -> Component.literal("boom.cancelDistance 已设置为 " + config.cancelDistance), true);
		return 1;
	}

	private static int setFuseTicks(CommandContext<CommandSourceStack> context) {
		int value = IntegerArgument.getInteger(context, "value");
		BoomConfig.update(config -> config.fuseTicks = value);
		BoomSync.broadcast(context.getSource().getServer());
		BoomConfig.Data config = BoomConfig.get();
		context.getSource().sendSuccess(() -> Component.literal("boom.fuseTicks 已设置为 " + config.fuseTicks), true);
		return 1;
	}

	private static int setExplosionPower(CommandContext<CommandSourceStack> context) {
		float value = FloatArgument.getFloat(context, "value");
		BoomConfig.update(config -> config.explosionPower = value);
		BoomSync.broadcast(context.getSource().getServer());
		BoomConfig.Data config = BoomConfig.get();
		context.getSource().sendSuccess(() -> Component.literal("boom.explosionPower 已设置为 " + config.explosionPower), true);
		return 1;
	}

	private static int setBreakBlocks(CommandContext<CommandSourceStack> context) {
		boolean value = BooleanArgument.getBool(context, "value");
		BoomConfig.update(config -> config.breakBlocks = value);
		BoomSync.broadcast(context.getSource().getServer());
		BoomConfig.Data config = BoomConfig.get();
		context.getSource().sendSuccess(() -> Component.literal("boom.breakBlocks 已设置为 " + config.breakBlocks), true);
		return 1;
	}

	private static int setTriggerOnCreative(CommandContext<CommandSourceStack> context) {
		boolean value = BooleanArgument.getBool(context, "value");
		BoomConfig.update(config -> config.triggerOnCreative = value);
		BoomSync.broadcast(context.getSource().getServer());
		BoomConfig.Data config = BoomConfig.get();
		context.getSource().sendSuccess(() -> Component.literal("boom.triggerOnCreative 已设置为 " + config.triggerOnCreative), true);
		return 1;
	}

	private static int setExplodeDroppedItems(CommandContext<CommandSourceStack> context) {
		boolean value = BooleanArgument.getBool(context, "value");
		BoomConfig.update(config -> config.explodeDroppedItems = value);
		BoomConfig.Data config = BoomConfig.get();
		BoomLogic.reconcileConfig();
		BoomSync.broadcast(context.getSource().getServer());
		context.getSource().sendSuccess(() -> Component.literal("boom.explodeDroppedItems 已设置为 " + config.explodeDroppedItems), true);
		return 1;
	}

	private static int setExplodePlayers(CommandContext<CommandSourceStack> context) {
		boolean value = BooleanArgument.getBool(context, "value");
		BoomConfig.update(config -> config.explodePlayers = value);
		BoomConfig.Data config = BoomConfig.get();
		BoomLogic.reconcileConfig();
		BoomSync.broadcast(context.getSource().getServer());
		context.getSource().sendSuccess(() -> Component.literal("boom.explodePlayers 已设置为 " + config.explodePlayers), true);
		return 1;
	}
}
