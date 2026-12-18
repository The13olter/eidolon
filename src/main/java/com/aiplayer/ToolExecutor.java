package com.aiplayer;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Turns a model tool call into an in-game action. All world access happens on
 * the server thread; the returned future is completed when the action finishes.
 */
public final class ToolExecutor {
	private static final long TOOL_TIMEOUT_SECONDS = 120;
	private static final Set<String> BLOCKED_COMMANDS = Set.of(
			"give", "item", "loot", "enchant", "xp", "summon",
			"setblock", "fill", "clone", "place", "structure", "function", "execute",
			"gamemode", "op", "deop", "ban", "pardon", "kick", "stop", "reload",
			"whitelist", "save", "datapack", "difficulty", "gamerule", "effect",
			"attribute", "damage", "kill", "clear");

	private final AiPlayer bot;
	private final AiConfig config;

	public ToolExecutor(AiPlayer bot, AiConfig config) {
		this.bot = bot;
		this.config = config;
	}

	public CompletableFuture<String> execute(String name, String arguments) {
		CompletableFuture<String> result = new CompletableFuture<>();
		JsonObject args;
		try {
			args = arguments == null || arguments.isBlank()
					? new JsonObject()
					: JsonParser.parseString(arguments).getAsJsonObject();
		} catch (Exception e) {
			result.complete("error: 工具参数不是合法 JSON: " + e.getMessage());
			return result;
		}

		if (bot.server() == null) {
			result.complete("error: AI 玩家不在服务器中");
			return result;
		}

		bot.server().execute(() -> {
			try {
				handle(name, args, result);
			} catch (Exception e) {
				AiPlayerMod.LOGGER.error("Tool {} failed", name, e);
				result.complete("error: " + e.getClass().getSimpleName() + ": " + e.getMessage());
			}
		});
		return result;
	}

	private void handle(String name, JsonObject args, CompletableFuture<String> result) {
		switch (name) {
			case "say" -> {
				bot.chat(args.has("message") ? args.get("message").getAsString() : "");
				result.complete("已发送聊天消息");
			}
			case "get_status" -> result.complete(bot.statusText());
			case "scan_surface" -> {
				int radius = args.has("radius")
						? (int) Math.floor(args.get("radius").getAsDouble())
						: config.scanRadius;
				result.complete(BlockScanner.scan(bot.level(), bot.blockPosition(), radius));
			}
			case "look_at" -> {
				bot.lookAt(requireDouble(args, "x"), requireDouble(args, "y"), requireDouble(args, "z"));
				result.complete("视线已转向目标");
			}
			case "jump" -> {
				if (bot.onGround()) {
					bot.jump();
					result.complete("已跳跃");
				} else {
					result.complete("error: 当前不在地面，无法跳跃");
				}
			}
			case "stop" -> {
				bot.stopAll("模型要求停止");
				result.complete("已停止所有动作");
			}
			case "follow_player" -> {
				String target = args.has("player") ? args.get("player").getAsString() : "";
				if (bot.findPlayer(target) == null) {
					result.complete("error: 找不到玩家 " + target);
					return;
				}
				bot.stopAll("开始跟随");
				bot.follow(target, args.has("distance") ? args.get("distance").getAsDouble() : 3.0);
				result.complete("开始跟随 " + target);
			}
			case "move_to" -> {
				Vec3 target = new Vec3(requireDouble(args, "x"), requireDouble(args, "y"), requireDouble(args, "z"));
				double range = args.has("range") ? Math.max(0.5, args.get("range").getAsDouble()) : 1.5;
				submit(new MoveAction(target, range), result);
			}
			case "mine_block" -> {
				BlockPos pos = new BlockPos(requireInt(args, "x"), requireInt(args, "y"), requireInt(args, "z"));
				submit(new MineAction(pos), result);
			}
			case "place_block" -> {
				BlockPos pos = new BlockPos(requireInt(args, "x"), requireInt(args, "y"), requireInt(args, "z"));
				String faceName = args.has("face") ? args.get("face").getAsString() : "up";
				Direction face;
				try {
					face = Direction.valueOf(faceName.toUpperCase(Locale.ROOT));
				} catch (Exception e) {
					result.complete("error: face 必须是 up/down/north/south/east/west");
					return;
				}
				submit(new PlaceAction(pos, face), result);
			}
			case "attack_nearest" -> {
				double max = args.has("max_distance") ? Math.max(1.0, args.get("max_distance").getAsDouble()) : 4.0;
				String targetName = args.has("target") ? args.get("target").getAsString().strip() : "";
				if (targetName.isEmpty()) {
					submit(new AttackAction(max, config.allowPvp), result);
				} else {
					LivingEntity target = findLivingTarget(bot, targetName);
					if (target == null) {
						result.complete("error: 附近 24 格内找不到目标“" + targetName + "”");
					} else if (target instanceof Player && !config.allowPvp) {
						result.complete("error: 当前不允许 PvP（allowPvp=false），不能攻击玩家");
					} else {
						submit(new AttackAction(max, config.allowPvp, target), result);
					}
				}
			}
			case "list_craftable" -> result.complete(CraftingService.listCraftable(bot));
			case "craft" -> {
				String item = args.has("item") ? args.get("item").getAsString() : "";
				int count = args.has("count") ? (int) Math.floor(args.get("count").getAsDouble()) : 1;
				result.complete(CraftingService.craft(bot, item, count));
			}
			case "use_item" -> submit(new UseItemAction(), result);
			case "eat" -> submit(new EatAction(), result);
			case "wait" -> {
				double seconds = args.has("seconds") ? args.get("seconds").getAsDouble() : 1.0;
				submit(new WaitAction((int) Math.round(Math.clamp(seconds, 0.1, 30.0) * 20)), result);
			}
			case "run_command" -> executeCommand(args, result);
			case "select_item" -> {
				String item = args.has("item") ? args.get("item").getAsString() : "";
				int slot = bot.findItemSlot(item);
				if (slot < 0) {
					result.complete("error: 快捷栏里找不到包含“" + item + "”的物品");
				} else {
					result.complete("已选择快捷栏第 " + (slot + 1) + " 格: " + AiPlayer.itemName(bot.getMainHandItem()));
				}
			}
			case "drop_item" -> {
				if (bot.getMainHandItem().isEmpty()) {
					result.complete("error: 主手没有物品");
				} else {
					bot.drop(false);
					result.complete("已丢弃一个主手物品");
				}
			}
			default -> result.complete("error: 未知工具 " + name);
		}
	}

	private void executeCommand(JsonObject args, CompletableFuture<String> result) {
		if (!bot.server().getWorldData().isAllowCommands()) {
			result.complete("error: 当前存档没有开启作弊，AI 不能使用指令");
			return;
		}
		String command = args.has("command") ? args.get("command").getAsString().strip() : "";
		if (command.startsWith("/")) {
			command = command.substring(1).strip();
		}
		if (command.isEmpty()) {
			result.complete("error: 命令不能为空");
			return;
		}
		String first = command.split("\\s+", 2)[0].toLowerCase(Locale.ROOT);
		int colon = first.indexOf(':');
		if (colon >= 0) {
			first = first.substring(colon + 1);
		}
		if (BLOCKED_COMMANDS.contains(first)) {
			result.complete("error: 这条命令会直接获得物品或破坏平衡，AI 不能使用");
			return;
		}
		CommandSourceStack source = bot.createCommandSourceStack()
				.withPermission(PermissionSet.ALL_PERMISSIONS)
				.withSuppressedOutput();
		bot.server().getCommands().performPrefixedCommand(source, command);
		result.complete("已执行命令: /" + command);
	}

	private void submit(BotAction action, CompletableFuture<String> result) {		CompletableFuture<String> actionFuture = bot.actions().submit(action);
		actionFuture.whenComplete((value, error) -> {
			if (error != null) {
				result.complete("error: " + error.getMessage());
			} else {
				result.complete(value);
			}
		});
		// Guard against a lost completion if the bot is removed mid-action.
		actionFuture.orTimeout(TOOL_TIMEOUT_SECONDS, TimeUnit.SECONDS).exceptionally(error -> {
			bot.actions().cancelAll("工具调用超时");
			result.complete("error: 动作执行超时");
			return null;
		});
	}

	private static double requireDouble(JsonObject args, String name) {
		if (!args.has(name)) {
			throw new IllegalArgumentException("缺少参数 " + name);
		}
		return args.get(name).getAsDouble();
	}

	private static LivingEntity findLivingTarget(AiPlayer bot, String name) {
		String needle = name.toLowerCase(Locale.ROOT);
		List<LivingEntity> candidates = bot.level().getEntitiesOfClass(LivingEntity.class,
				bot.getBoundingBox().inflate(24.0),
				entity -> entity != bot && entity.isAlive() && !entity.isSpectator());
		for (LivingEntity entity : candidates) {
			if (entity instanceof Player player
					&& player.getGameProfile().name().equalsIgnoreCase(needle)) {
				return entity;
			}
			String display = entity.getName().getString();
			String typeId = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
			if (display.equalsIgnoreCase(needle) || display.toLowerCase(Locale.ROOT).contains(needle)
					|| typeId.equalsIgnoreCase(needle) || typeId.toLowerCase(Locale.ROOT).contains(needle)) {
				return entity;
			}
		}
		return null;
	}

	private static int requireInt(JsonObject args, String name) {
		if (!args.has(name)) {
			throw new IllegalArgumentException("缺少参数 " + name);
		}
		return (int) Math.floor(args.get(name).getAsDouble());
	}
}
