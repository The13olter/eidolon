package com.aiplayer;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.authlib.properties.Property;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.players.NameAndId;
import net.minecraft.util.ProblemReporter;
import net.minecraft.world.level.storage.TagValueInput;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Owns the single AI player for the lifetime of a server instance.
 */
public final class AiPlayerManager {
	private static final Pattern AI_WORD = Pattern.compile("(?i)(^|\\W)ai($|\\W)");
	private static final Gson MEMORY_GSON = new GsonBuilder()
			.setPrettyPrinting()
			.disableHtmlEscaping()
			.create();

	private AiConfig config = new AiConfig();
	private final Object memoryLock = new Object();
	private SkinService skin = new SkinService();
	private MinecraftServer server;
	private AiPlayer bot;
	private TtsService tts;
	private SttService stt;
	private final UsageTracker usage = new UsageTracker();
	private final Map<UUID, Long> lastVoiceAt = new HashMap<>();
	private long sttFailedUntil;
	private List<JsonObject> savedHistory = new ArrayList<>();
	private boolean pendingApiGreeting;
	private long respawnAt;
	private long lastProactiveTick;
	private long lastDamageTick;
	private long lastEnvDamageTick;
	private String lastEnvDamageType = "";
	private boolean breathWarned;
	private long lastAutonomousTick;
	private long lastWanderTick;
	private long lastGroupChatTick;

	public void onServerStarting(MinecraftServer server) {
		this.server = server;
		this.bot = null;
		this.respawnAt = 0;
		this.lastProactiveTick = 0;
		this.lastDamageTick = 0;
		this.lastEnvDamageTick = 0;
		this.lastEnvDamageType = "";
		this.breathWarned = false;
		this.lastAutonomousTick = 0;
		this.lastWanderTick = 0;
		this.lastGroupChatTick = 0;
		this.savedHistory = new ArrayList<>();
		this.pendingApiGreeting = false;
		this.config = AiConfig.loadOrCreate();
		this.config.reasoningEffort = this.config.reasoningEffort == null ? "" : this.config.reasoningEffort;
		this.usage.load();
		this.savedHistory = loadMemoryFile();
		this.skin = new SkinService();
		this.skin.start(config);
		this.tts = new TtsService(this, config);
		this.stt = new SttService(config);
		this.lastVoiceAt.clear();
		this.sttFailedUntil = 0;
		AiPlayerMod.LOGGER.info("Eidolon config loaded: model={}, player={}, autoSpawn={}, stt={}, memory={} messages, reasoning_effort={}",
				config.model, config.displayName(), config.autoSpawn,
				config.sttAvailable() ? "available" : "off", savedHistory.size(),
				config.resolvedReasoningEffort().isEmpty() ? "(not sent)" : config.resolvedReasoningEffort());
	}

	public void onServerStarted(MinecraftServer server) {
		if (config.enabled && config.autoSpawn) {
			String result = spawn(config.displayName());
			AiPlayerMod.LOGGER.info("Auto-spawn AI player: {}", result);
		}
	}

	public void onServerStopping(MinecraftServer server) {
		despawn("服务器关闭");
		usage.save();
		synchronized (memoryLock) {
			if (config.memoryEnabled()) {
				writeMemoryFile(AiBrain.chatOnly(savedHistory));
			}
		}
		skin.stop();
		if (tts != null) {
			tts.stop();
		}
		if (stt != null) {
			stt.stop();
		}
		this.server = null;
	}

	public void onTick(MinecraftServer server) {
		if (server != this.server) {
			return;
		}
		if (bot == null) {
			return;
		}
		if (bot.isRemoved()) {
			bot = null;
			return;
		}
		bot.aiTick();
		maybeBreathWarning();
		maybeApiGreeting(server);
		maybeProactive(server);
		maybeAutonomous(server);
		if (server.getTickCount() % 20 == 0) {
			enforceAbilities(bot);
		}

		if (!bot.isAlive()) {
			long now = server.getTickCount();
			if (respawnAt == 0) {
				respawnAt = now + 120;
				bot.chat("（我死了，稍后会重新加入。）");
			} else if (now >= respawnAt) {
				respawnAt = 0;
				String name = config.displayName();
				despawn("重生");
				server.execute(() -> spawn(name));
			}
		}
	}

	/** Warn the model once before all air runs out so it can swim to shore proactively. */
	private void maybeBreathWarning() {
		if (bot == null || !bot.isAlive() || !config.apiConfigured()) {
			breathWarned = false;
			return;
		}
		if (!bot.isUnderWater() || bot.getAirSupply() > 80) {
			breathWarned = false;
			return;
		}
		if (breathWarned || bot.brain().isBusy()) {
			return;
		}
		breathWarned = true;
		bot.brain().submitEvent("你正在水下，氧气只剩 " + bot.getAirSupply() + "/" + bot.getMaxAirSupply()
				+ "，继续待在水下很快就会溺水。请立刻主动解决：用 move_to 朝最近岸边或浅水移动并上岸；"
				+ "如果还在深处，身体会自动上浮，你也可以继续朝岸边游。");
	}

	private void maybeApiGreeting(MinecraftServer server) {
		if (!pendingApiGreeting || !config.apiConfigured()
				|| bot == null || !bot.isAlive() || bot.brain().isBusy()) {
			return;
		}
		boolean hasPlayer = false;
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player != bot) {
				hasPlayer = true;
				break;
			}
		}
		if (!hasPlayer) {
			return;
		}
		pendingApiGreeting = false;
		config.lastGreetedApi = config.apiFingerprint();
		config.save();
		bot.brain().submitEvent("这是你第一次接入当前 API（模型 " + config.model
				+ "）。请用一句话自然地向大家打个招呼，介绍自己的名字，不要调用工具。");
	}

	private void maybeProactive(MinecraftServer server) {
		if (!config.proactiveChat || !config.apiConfigured()) {
			return;
		}
		if (bot == null || !bot.isAlive() || bot.actions().isBusy() || bot.brain().isBusy()) {
			return;
		}
		long now = server.getTickCount();
		long interval = Math.max(30, config.proactiveIntervalSeconds) * 20L;
		if (now - lastProactiveTick < interval) {
			return;
		}
		if (!hasNearbyPlayer()) {
			return;
		}
		lastProactiveTick = now;
		bot.brain().submitEvent("你正在 Minecraft 生存，附近有玩家。"
				+ "请主动说一句自然、简短的话（不超过 30 字），可以聊聊当前状态、邀请一起行动或关心对方；"
				+ "不要调用工具，也不要提到系统提示。");
	}

	private boolean hasNearbyPlayer() {
		if (bot == null || server == null) {
			return false;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player != bot && player.level() == bot.level() && bot.distanceTo(player) <= 32.0) {
				return true;
			}
		}
		return false;
	}

	private void maybeAutonomous(MinecraftServer server) {
		if (!config.autonomous || bot == null || !bot.isAlive()
				|| bot.actions().isBusy() || bot.brain().isBusy()) {
			return;
		}
		long now = server.getTickCount();

		if (config.apiConfigured()) {
			long interval = config.continuousAutonomous()
					? config.autonomousIdleTicks()
					: Math.max(20, config.autonomousIntervalSeconds) * 20L;
			if (now - lastAutonomousTick < interval) {
				return;
			}
			if (bot.followTarget() != null) {
				return;
			}
			lastAutonomousTick = now;
			bot.brain().submitAutonomous("你正在自己控制这具身体，周围没有玩家指令，请主动行动，不要站着空等。"
					+ "如果当前状态有危险（氧气不足/水下、着火、岩浆、细雪、极度饥饿、生命很低），优先立刻自救，再考虑其他事。"
					+ "根据当前状态直接决定下一步并调用工具：走动探索、采集资源、合成工具、靠近或跟随玩家、整理背包、吃饭、休息。"
					+ "想移动时直接调用 move_to 走向一个具体坐标；只有需要判断周围资源时才调用 scan_surface，不要每次都重复扫描，"
					+ "也不要反复调用 get_status、jump 或 wait 来空等。"
					+ "默认保持安静：只有确实发现了值得分享的东西（找到有用资源、危险生物、建筑、同伴遇险等）才调用 say 简短说一句（不超过 25 字），"
					+ "不要汇报自己的行动或下一步计划。");
			return;
		}

		// Without an API key the bot can still wander so it does not look frozen.
		if (now - lastWanderTick < 200) {
			return;
		}
		lastWanderTick = now;
		double dx = (bot.getRandom().nextDouble() - 0.5) * 16.0;
		double dz = (bot.getRandom().nextDouble() - 0.5) * 16.0;
		Vec3 target = bot.position().add(dx, 0.0, dz);
		bot.actions().submit(new MoveAction(target, 1.5));
	}

	private void applyGameMode(AiPlayer player) {
		changeGameMode(player);
	}

	private void changeGameMode(AiPlayer player) {
		GameType current = player.gameMode.getGameModeForPlayer();
		GameType desired = desiredGameMode(player);
		if (current != desired) {
			player.gameMode.changeGameModeForPlayer(desired);
		}
		enforceAbilities(player);
	}

	/** Only creative may fly; survival/adventure/hardcore/spectator may not. */
	private void enforceAbilities(AiPlayer player) {
		boolean creative = player.gameMode.getGameModeForPlayer() == GameType.CREATIVE;
		var abilities = player.getAbilities();
		abilities.mayfly = creative;
		abilities.flying = creative && abilities.flying;
		abilities.instabuild = creative;
		abilities.invulnerable = creative;
		if (!creative) {
			player.setNoGravity(false);
			Vec3 velocity = player.getDeltaMovement();
			if (velocity.y > 0.0) {
				player.setDeltaMovement(velocity.x, 0.0, velocity.z);
			}
		}
		player.onUpdateAbilities();
	}

	/** The AI keeps its own game mode; switching a player's mode never changes it. */
	private GameType desiredGameMode(AiPlayer player) {
		GameType configured = parseGameMode(config.gameMode);
		return configured == null ? GameType.SURVIVAL : configured;
	}

	private ServerPlayer nearestRealPlayer(AiPlayer player) {
		if (server == null || player == null) {
			return null;
		}
		ServerPlayer best = null;
		double bestDistance = Double.MAX_VALUE;
		for (ServerPlayer candidate : server.getPlayerList().getPlayers()) {
			if (candidate == player) {
				continue;
			}
			double distance = player.distanceTo(candidate);
			if (candidate.level() == player.level()) {
				distance *= 0.5;
			}
			if (distance < bestDistance) {
				bestDistance = distance;
				best = candidate;
			}
		}
		return best;
	}

	public String setGameMode(String raw) {
		if (raw == null || raw.isBlank()) {
			return "用法: /ai gamemode <survival|creative|adventure|spectator>";
		}
		String value = raw.strip().toLowerCase(Locale.ROOT);
		if (value.equals("sync") || value.equals("auto")) {
			return "AI 的游戏模式独立设置，不再跟随玩家切换；请用 /ai gamemode survival|creative|adventure|spectator。";
		}
		GameType mode = parseGameMode(value);
		if (mode == null) {
			return "未知游戏模式: " + raw + "（可用: survival/creative/adventure/spectator）";
		}
		if (mode == GameType.CREATIVE && !creativeAllowed()) {
			return "当前玩家不在创造模式，AI 不能切到创造模式获取物品。"
					+ "请先让附近的玩家进入创造模式，再设置 AI 为创造模式。";
		}
		config.gameMode = mode.name().toLowerCase(Locale.ROOT);
		config.save();
		if (bot != null && bot.isAlive()) {
			applyGameMode(bot);
		}
		return "AI 游戏模式已设为 " + config.gameMode + "（不会随玩家切换）";
	}

	/** Creative is only allowed when the surrounding game is already creative. */
	public boolean isCreativeContext() {
		return creativeAllowed();
	}

	private boolean creativeAllowed() {
		if (server == null) {
			return false;
		}
		if (bot != null && bot.isAlive()) {
			ServerPlayer nearest = nearestRealPlayer(bot);
			if (nearest != null) {
				return nearest.gameMode.getGameModeForPlayer() == GameType.CREATIVE;
			}
		}
		return server.getDefaultGameType() == GameType.CREATIVE;
	}

	private static GameType parseGameMode(String raw) {
		if (raw == null) {
			return null;
		}
		String value = raw.strip().toLowerCase(Locale.ROOT);
		return switch (value) {
			case "survival", "s", "0" -> GameType.SURVIVAL;
			case "creative", "c", "1" -> GameType.CREATIVE;
			case "adventure", "a", "2" -> GameType.ADVENTURE;
			case "spectator", "sp", "3" -> GameType.SPECTATOR;
			default -> {
				try {
					yield GameType.valueOf(value.toUpperCase(Locale.ROOT));
				} catch (IllegalArgumentException e) {
					yield null;
				}
			}
		};
	}

	private static boolean hasFood(AiPlayer player) {
		if (player == null) {
			return false;
		}
		for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
			if (player.getInventory().getItem(i).get(net.minecraft.core.component.DataComponents.FOOD) != null) {
				return true;
			}
		}
		return false;
	}

	public void onBotDamaged(AiPlayer player, DamageSource source, float amount) {
		if (player != bot || !player.isAlive() || server == null) {
			return;
		}
		long now = server.getTickCount();

		if (!(source.getEntity() instanceof LivingEntity attacker)
				|| attacker == player || !attacker.isAlive()
				|| attacker.level() != player.level()) {
			String damageType = source.getMsgId();
			// Water breathing / fire / hunger etc. are actionable emergencies: tell
			// the model the exact damage type instead of only the raw message id.
			// Starvation with no food is not actionable, so skip that event.
			if ("starve".equals(damageType) && !hasFood(player)) {
				return;
			}
			boolean newType = !damageType.equals(lastEnvDamageType);
			if (!newType && now - lastEnvDamageTick < 160) {
				return;
			}
			lastEnvDamageTick = now;
			lastEnvDamageType = damageType;
			if (config.apiConfigured()) {
				player.brain().submitEvent(environmentDamageMessage(player, damageType, amount));
			} else {
				player.chat(player.getRandom().nextBoolean() ? "好痛！" : "发生什么了？");
			}
			return;
		}

		if (now - lastDamageTick < 100) {
			return;
		}
		lastDamageTick = now;

		boolean playerAttacker = attacker instanceof Player;
		String attackerName = playerAttacker
				? ((Player) attacker).getGameProfile().name()
				: attacker.getName().getString();
		player.stopAll("被攻击");
		player.lookAt(attacker.getX(), attacker.getEyeY(), attacker.getZ());

		if (config.apiConfigured()) {
			String advice;
			if (playerAttacker && !config.allowPvp) {
				advice = "当前 allowPvp=false，不能攻击玩家；可以拉开距离、警告或呼救。";
			} else if (playerAttacker) {
				advice = "当前允许 PvP（allowPvp=true）。是否回手、用什么工具（空手/剑/斧等）、力度多大由你结合实际场景决定："
						+ "如果对方只是打闹或开玩笑，可以选择不回手、只轻点提醒或口头警告；"
						+ "如果对方持续攻击或你有生命危险，就果断用合适工具回击或追击；血量太低也可以先后退、吃东西。"
						+ "程序不会替你固定反应。可以先用 select_item 选工具，再用 attack_nearest（可带 target 指定对方）。";
			} else {
				advice = "是否立刻还击、用什么工具、还是先后退或吃东西，由你根据生命值和周围环境自己决定；"
						+ "可以回击，也可以躲避。";
			}
			player.brain().submitEvent("你被 " + (playerAttacker ? "玩家 " : "生物 ") + "“" + attackerName
					+ "”攻击了（伤害类型: " + source.getMsgId() + "，本次伤害: " + String.format("%.1f", amount)
					+ "）。你的生命值: "
					+ String.format("%.1f", player.getHealth()) + "/20，对方距离你 "
					+ Math.round(player.distanceTo(attacker)) + " 格。" + advice
					+ "这是你自己的选择，请用工具做出实际反应，不要只说话。");
			return;
		}

		// No model available: a small built-in fallback.
		boolean flee = player.getHealth() <= 8.0f || (playerAttacker && !config.allowPvp);
		if (flee) {
			Vec3 away = player.position().subtract(attacker.position());
			if (away.lengthSqr() < 0.01) {
				away = new Vec3(1.0, 0.0, 0.0);
			}
			player.actions().submit(new MoveAction(
					player.position().add(away.normalize().scale(playerAttacker ? 5.0 : 8.0)), 1.5));
			player.chat(playerAttacker ? "别打我，我走开就是了。" : "这东西好凶，先跑！");
		} else {
			player.actions().submit(new AttackAction(4.5, config.allowPvp, attacker));
			player.chat(playerAttacker ? "你干什么！" : "别靠近我！");
		}
	}


	private static String environmentDamageMessage(AiPlayer player, String type, float amount) {
		String label = switch (type) {
			case "drown" -> "水下窒息（溺水）";
			case "onFire", "inFire" -> "着火";
			case "lava" -> "岩浆灼烧";
			case "hotFloor" -> "岩浆块烫伤";
			case "campfire" -> "营火灼烧";
			case "freeze" -> "细雪冰冻";
			case "starve" -> "饥饿";
			case "cactus" -> "仙人掌刺伤";
			case "sweetBerryBush" -> "甜浆果丛刺伤";
			case "stalagmite" -> "石笋刺伤";
			case "inWall" -> "方块窒息（卡在方块里）";
			case "cramming" -> "挤压窒息";
			case "dryOut" -> "干涸窒息";
			case "fall" -> "摔落";
			case "flyIntoWall" -> "撞墙";
			case "outOfWorld" -> "掉出世界";
			case "outsideBorder" -> "世界边界伤害";
			case "magic", "indirectMagic" -> "魔法伤害";
			case "wither" -> "凋零伤害";
			case "poison" -> "中毒伤害";
			case "dragonBreath" -> "龙息灼烧";
			default -> type;
		};
		String advice = switch (type) {
			case "drown" -> "你的氧气已经耗尽，必须立刻解决：身体正在自动上浮，请同时用 move_to 朝最近岸边或浅水游去并上岸，不要继续待在水下。";
			case "onFire", "inFire" -> "立刻远离火源，用 move_to 走到安全空地；附近有水时可以进水灭火。";
			case "lava" -> "立刻离开岩浆，用 move_to 走到远离岩浆的安全地面。";
			case "hotFloor" -> "离开岩浆块，走到安全地面。";
			case "campfire" -> "离开营火，走到安全处。";
			case "freeze" -> "立刻离开细雪，走到安全地面或靠近火把/热源，避免继续受冻。";
			case "starve" -> "你太饿了，立刻用 eat 吃东西恢复饥饿值。";
			case "cactus", "sweetBerryBush", "stalagmite" -> "远离这些带刺方块，走到安全地面。";
			case "inWall", "cramming", "dryOut" -> "立刻用 move_to 离开当前方块或拥挤区域，走到空旷处。";
			case "fall" -> "注意脚下，走到安全平坦处；如果生命较低先休息恢复或吃东西。";
			case "outOfWorld", "outsideBorder" -> "尽快回到安全区域；若无法脱困，可在允许作弊时用 run_command 传送到安全位置。";
			default -> "判断周围危险（火、岩浆、水、怪物、方块等），立即用工具移动到安全处或处理危险源。";
		};
		StringBuilder sb = new StringBuilder();
		sb.append("你受到了环境伤害：").append(label).append("（").append(type).append("），本次 -")
				.append(String.format("%.1f", amount)).append(" 点生命。当前生命 ")
				.append(String.format("%.1f", player.getHealth())).append("/20");
		if ("drown".equals(type) || player.isUnderWater()) {
			sb.append("，氧气 ").append(player.getAirSupply()).append("/").append(player.getMaxAirSupply());
		}
		sb.append("。").append(advice).append("请立刻用工具处理，不要只说话，也不要等玩家提醒。");
		return sb.toString();
	}

	public String spawn(String requestedName) {
		if (server == null) {
			return "服务器尚未启动";
		}
		if (bot != null && !bot.isRemoved()) {
			return "AI 玩家已经在游戏中: " + bot.getGameProfile().name();
		}
		if (!config.enabled) {
			return "AI 玩家在配置中已被禁用（enabled=false）";
		}

		String displayName = requestedName == null || requestedName.isBlank() ? config.displayName() : requestedName.strip();
		String profileName = sanitizeProfileName(displayName);
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player.getGameProfile().name().equalsIgnoreCase(profileName)) {
				return "已经有一个同名玩家在线: " + profileName;
			}
		}

		ServerLevel level = server.overworld();
		UUID uuid = UUIDUtil.createOfflinePlayerUUID(profileName);
		GameProfile profile = new GameProfile(uuid, profileName);
		String selectedSkin = skin.resolveSelected(config);
		if (selectedSkin != null && !selectedSkin.equals(config.selectedSkin)) {
			config.selectedSkin = selectedSkin;
			config.save();
		}
		String textures = selectedSkin == null ? null : skin.texturesProperty(selectedSkin, config.skinModel);
		if (textures != null) {
			com.google.common.collect.Multimap<String, Property> properties =
					com.google.common.collect.LinkedHashMultimap.create();
			properties.put("textures", new Property("textures", textures));
			profile = new GameProfile(uuid, profileName,
					new com.mojang.authlib.properties.PropertyMap(properties));
		}

		ClientInformation information = ClientInformation.createDefault();
		AiPlayer player = new AiPlayer(server, level, profile, information, config);
		player.brain().setHistoryListener(() -> onBrainHistoryChanged(player));

		BlockPos spawn = spawnPosition(level);
		double x = spawn.getX() + 0.5;
		double y = spawn.getY();
		double z = spawn.getZ() + 0.5;

		try {
			server.getPlayerList().placeNewPlayer(new AiConnection(), player,
					new CommonListenerCookie(profile, 0, information, false));
		} catch (Throwable t) {
			AiPlayerMod.LOGGER.error("Could not place AI player into the world", t);
			return "加入世界失败: " + t.getClass().getSimpleName() + ": " + t.getMessage();
		}

		try {
			loadPlayerData(player);
			player.teleportTo(level, x, y, z, Set.of(), 0.0f, 0.0f, true);
			if (player.getHealth() <= 0.0f) {
				player.setHealth(20.0f);
			}
			// Saved data can contain a starved food level from a previous death;
			// always start a fresh join/respawn with full hunger and air.
			player.getFoodData().setFoodLevel(20);
			player.getFoodData().setSaturation(5.0f);
			player.setAirSupply(player.getMaxAirSupply());
			player.clearFire();
			if (config.clearInventoryOnJoin) {
				player.clearInventory();
			}
			player.brain().restoreHistory(savedHistory);
			if (!savedHistory.isEmpty()) {
				AiPlayerMod.LOGGER.info("Restored {} conversation messages after respawn",
						savedHistory.size());
			}
			applyGameMode(player);
			player.getAttribute(Attributes.STEP_HEIGHT).setBaseValue(0.6F);
			player.showAllSkinLayers();
		} catch (Throwable t) {
			AiPlayerMod.LOGGER.warn("AI player was spawned but initialisation was incomplete", t);
		}

		this.bot = player;
		this.respawnAt = 0;
		this.lastProactiveTick = server.getTickCount();
		this.lastDamageTick = server.getTickCount();
		this.lastEnvDamageTick = 0;
		this.lastEnvDamageType = "";
		this.breathWarned = false;
		this.lastAutonomousTick = server.getTickCount()
				- (config.continuousAutonomous()
						? config.autonomousIdleTicks()
						: Math.max(20, config.autonomousIntervalSeconds) * 20L) + 60L;
		this.lastWanderTick = server.getTickCount();
		this.lastGroupChatTick = 0;
		AiPlayerMod.LOGGER.info("AI player {} joined at {}, {}, {} (skin: {} / {})",
				profileName, x, y, z, selectedSkin == null ? "无" : selectedSkin,
				selectedSkin == null ? "default Minecraft skin" : skin.urlFor(selectedSkin));

		String apiFingerprint = config.apiFingerprint();
		if (config.apiConfigured() && !apiFingerprint.equals(config.lastGreetedApi)) {
			pendingApiGreeting = true;
		}
		return "AI 玩家已加入: " + displayName + " (" + profileName + ")";
	}

	private String sanitizeProfileName(String name) {
		String profile = name.replaceAll("[^A-Za-z0-9_.-]", "_");
		if (profile.isEmpty()) {
			profile = "AI_Player";
		}
		return profile.length() > 16 ? profile.substring(0, 16) : profile;
	}

	private BlockPos spawnPosition(ServerLevel level) {
		int x;
		int z;
		int y;
		if (config.useWorldSpawn) {
			BlockPos worldSpawn = level.getRespawnData().pos();
			x = worldSpawn.getX();
			z = worldSpawn.getZ();
		} else {
			x = (int) Math.floor(config.spawnX);
			z = (int) Math.floor(config.spawnZ);
		}
		// The heightmap is only reliable once the target chunk is loaded.
		level.getChunk(x >> 4, z >> 4);
		if (!config.useWorldSpawn && config.spawnY > 0) {
			y = (int) Math.floor(config.spawnY);
		} else {
			y = level.getHeight(Heightmap.Types.WORLD_SURFACE, x, z);
			if (y <= level.getMinY() + 2) {
				y = findSurface(level, x, z);
			}
		}
		AiPlayerMod.LOGGER.info("AI spawn position chosen: x={}, y={}, z={} (minY={})",
				x, y, z, level.getMinY());
		return new BlockPos(x, Math.max(level.getMinY() + 1, y), z);
	}

	private static int findSurface(ServerLevel level, int x, int z) {
		for (int y = level.getMinY() + 2; y < level.getMaxY() - 1; y++) {
			BlockPos pos = new BlockPos(x, y, z);
			if (level.getBlockState(pos).isAir()
					&& !level.getBlockState(pos.below()).isAir()
					&& level.getBlockState(pos.above()).isAir()) {
				return y;
			}
		}
		return level.getMaxY() / 2;
	}

	private boolean loadPlayerData(AiPlayer player) {
		try (ProblemReporter.ScopedCollector collector =
				new ProblemReporter.ScopedCollector(player.problemPath(), AiPlayerMod.LOGGER)) {
			Optional<CompoundTag> tag = server.getPlayerList()
					.loadPlayerData(new NameAndId(player.getGameProfile()));
			if (tag.isEmpty()) {
				return false;
			}
			ValueInput input = TagValueInput.create(collector, player.registryAccess(), tag.get());
			player.load(input);
			player.loadAndSpawnEnderPearls(input);
			player.loadAndSpawnParentVehicle(input);
			AiPlayerMod.LOGGER.info("Loaded saved player data for {}", player.getGameProfile().name());
			return true;
		} catch (Throwable t) {
			AiPlayerMod.LOGGER.warn("Could not load saved AI player data", t);
			return false;
		}
	}

	public void despawn(String reason) {
		AiPlayer old = bot;
		bot = null;
		respawnAt = 0;
		if (old == null) {
			return;
		}
		try {
			List<JsonObject> snapshot = old.brain().snapshotHistory();
			synchronized (memoryLock) {
				savedHistory = snapshot;
				if (config.memoryEnabled()) {
					writeMemoryFile(AiBrain.chatOnly(snapshot));
				}
			}
		} catch (Throwable ignored) {
			savedHistory = new ArrayList<>();
		}
		try {
			old.brain().close();
		} catch (Throwable ignored) {
		}
		try {
			old.stopAll(reason);
		} catch (Throwable ignored) {
		}
		try {
			if (old.connection != null) {
				old.connection.disconnect(Component.literal("AI 玩家已下线: " + reason));
			}
		} catch (Throwable t) {
			AiPlayerMod.LOGGER.warn("Could not disconnect AI player cleanly", t);
		}
		try {
			if (server != null && server.getPlayerList().getPlayers().contains(old)) {
				server.getPlayerList().remove(old);
			}
			old.discard();
		} catch (Throwable t) {
			AiPlayerMod.LOGGER.warn("Could not remove AI player entity cleanly", t);
		}
		AiPlayerMod.LOGGER.info("AI player removed: {}", reason);
	}

	private boolean shouldForwardGroupChat() {
		if (bot == null || server == null) {
			return false;
		}
		long now = server.getTickCount();
		if (now - lastGroupChatTick < Math.max(0, config.groupChatCooldownSeconds) * 20L) {
			return false;
		}
		if (bot.getRandom().nextDouble() > config.groupChatChance) {
			return false;
		}
		lastGroupChatTick = now;
		return true;
	}

	public void onChat(ServerPlayer sender, String text) {
		if (!config.apiConfigured() || bot == null || !bot.isAlive() || sender == bot
				|| text == null || text.isBlank()) {
			return;
		}
		String name = bot.config().displayName();
		String profile = bot.getGameProfile().name();
		String lower = text.toLowerCase();
		boolean mentioned = lower.contains(name.toLowerCase())
				|| lower.contains("@" + profile.toLowerCase())
				|| lower.contains("@" + name.toLowerCase())
				|| AI_WORD.matcher(text).find()
				|| (name.length() > 4 && lower.contains(name.substring(0, 4).toLowerCase()));
		if (config.alwaysRespond || mentioned) {
			bot.brain().submitChat(sender.getGameProfile().name(), text, true);
		} else if (config.listenToAllChat && shouldForwardGroupChat()) {
			bot.brain().submitChat(sender.getGameProfile().name(), text, false);
		}
	}

	public void ask(String sender, String text) {
		if (bot == null || !bot.isAlive()) {
			return;
		}
		bot.brain().submit(sender, text);
	}

	public String selectSkin(String name) {
		String found = skin.findSkin(name);
		if (found == null) {
			return "找不到皮肤“" + name + "”。可用皮肤: " + String.join(", ", skin.listSkins())
					+ "。把 PNG 放进 " + skin.getSkinsDirectory().toAbsolutePath();
		}
		config.selectedSkin = found;
		config.save();
		boolean wasOnline = bot != null && !bot.isRemoved();
		if (wasOnline) {
			despawn("切换皮肤");
		}
		String result = spawn(config.displayName());
		return "已切换皮肤为 " + found + "（" + skin.modelFor(found, config.skinModel) + "）。"
				+ (wasOnline ? result : "下次 AI 加入时生效。");
	}

	public String rename(String name) {
		if (name == null || name.isBlank()) {
			return "名字不能为空";
		}
		String cleaned = name.strip();
		config.setPlayerName(cleaned);
		boolean wasOnline = bot != null && !bot.isRemoved();
		if (wasOnline) {
			despawn("改名");
		}
		String result = spawn(config.displayName());
		return "AI 玩家名已改为 " + config.displayName() + "。"
				+ (wasOnline ? result : "下次加入时生效。");
	}

	public String skinInfo() {
		String current = (config.selectedSkin == null || config.selectedSkin.isBlank())
				? null : skin.findSkin(config.selectedSkin);
		if (current == null) {
			return "当前未设置皮肤（使用 Minecraft 默认皮肤）。\n文件夹: "
					+ skin.getSkinsDirectory().toAbsolutePath()
					+ "\n可用: " + String.join(", ", skin.listSkins());
		}
		String url = skin.urlFor(current);
		return "当前皮肤: " + current + "\n文件夹: " + skin.getSkinsDirectory().toAbsolutePath()
				+ "\n下载地址: " + (url == null ? "皮肤服务未启动" : url)
				+ "\n可用: " + String.join(", ", skin.listSkins());
	}

	public String reload() {
		despawn("重载配置");
		skin.stop();
		if (tts != null) {
			tts.stop();
		}
		if (stt != null) {
			stt.stop();
		}
		config = AiConfig.loadOrCreate();
		skin = new SkinService();
		skin.start(config);
		tts = new TtsService(this, config);
		stt = new SttService(config);
		lastVoiceAt.clear();
		sttFailedUntil = 0;
		broadcastVoiceState();
		if (config.enabled) {
			return spawn(config.displayName()) + "（配置已重载）";
		}
		return "配置已重载，AI 玩家当前被禁用";
	}

	public TtsService tts() {
		return tts;
	}

	public boolean sttAvailable() {
		return stt != null && stt.available();
	}

	public String setPvp(String raw) {
		String value = raw == null ? "" : raw.strip().toLowerCase(Locale.ROOT);
		if (value.equals("on") || value.equals("true") || value.equals("开") || value.equals("开启")) {
			config.allowPvp = true;
			config.save();
			return "AI 已允许 PvP：被玩家攻击时会回击或追击。";
		}
		if (value.equals("off") || value.equals("false") || value.equals("关") || value.equals("关闭")) {
			config.allowPvp = false;
			config.save();
			return "AI 已关闭 PvP：不会主动攻击玩家，被玩家攻击时只后退/警告/呼救。";
		}
		return "当前 PvP: " + (config.allowPvp ? "开启" : "关闭") + "。用法: /ai pvp on 或 /ai pvp off";
	}

	public void recordUsage(String model, OpenAiClient.Usage usageData) {
		if (usageData == null || !usageData.hasData()) {
			return;
		}
		usage.record(config, model, usageData.promptTokens(), usageData.cacheHitTokens(),
				usageData.cacheMissTokens(), usageData.completionTokens(), usageData.totalTokens());
		MinecraftServer srv = this.server;
		if (srv != null) {
			srv.execute(this::broadcastUsage);
		}
	}

	private UsagePayload usagePayload() {
		UsageTracker.Snapshot s = usage.snapshot();
		return new UsagePayload(s.requests(), s.promptTokens(), s.cacheHitTokens(), s.cacheMissTokens(),
				s.completionTokens(), s.totalTokens(), s.costUsd(), config.usdToCny,
				config.currency, s.model().isBlank() ? config.model : s.model(), config.isLocalApi());
	}

	public void sendUsageState(ServerPlayer player) {
		if (player == null || server == null) {
			return;
		}
		try {
			if (ServerPlayNetworking.canSend(player, UsagePayload.TYPE)) {
				ServerPlayNetworking.send(player, usagePayload());
			}
		} catch (Throwable t) {
			AiPlayerMod.LOGGER.debug("Could not send usage state to {}", player.getGameProfile().name(), t);
		}
	}

	public void broadcastUsage() {
		if (server == null) {
			return;
		}
		UsagePayload payload = usagePayload();
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			try {
				if (ServerPlayNetworking.canSend(player, UsagePayload.TYPE)) {
					ServerPlayNetworking.send(player, payload);
				}
			} catch (Throwable t) {
				AiPlayerMod.LOGGER.debug("Could not send usage state to {}", player.getGameProfile().name(), t);
			}
		}
	}

	public String usageInfo(String languageCode) {
		return usage.info(config, languageCode);
	}

	public String resetUsage() {
		usage.reset();
		broadcastUsage();
		return "已重置 Token 用量与费用统计。";
	}

	public String setCurrency(String raw) {
		String result = config.setCurrency(raw);
		broadcastUsage();
		return result;
	}

	public void sendVoiceState(ServerPlayer player) {
		if (player == null || stt == null || player == bot) {
			return;
		}
		try {
			if (ServerPlayNetworking.canSend(player, VoiceStatePayload.TYPE)) {
				ServerPlayNetworking.send(player, new VoiceStatePayload(sttAvailable()));
			}
		} catch (Throwable t) {
			AiPlayerMod.LOGGER.debug("Could not send voice state to {}", player.getGameProfile().name(), t);
		}
	}

	private void broadcastVoiceState() {
		if (server == null) {
			return;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			sendVoiceState(player);
		}
	}

	/** Called on the server thread with a 16 kHz mono PCM clip from a player's microphone. */
	public void onVoiceClip(ServerPlayer player, byte[] pcm) {
		if (player == null || pcm == null || stt == null || server == null) {
			return;
		}
		if (!config.sttAvailable() || pcm.length < 3200 || pcm.length > VoiceClipPayload.MAX_PCM_BYTES) {
			return;
		}
		long now = System.currentTimeMillis();
		if (now < sttFailedUntil) {
			return;
		}
		UUID uuid = player.getUUID();
		Long last = lastVoiceAt.get(uuid);
		if (last != null && now - last < 800L) {
			return;
		}
		lastVoiceAt.put(uuid, now);
		AiPlayerMod.LOGGER.info("STT clip from {}: {} bytes", player.getGameProfile().name(), pcm.length);
		stt.transcribe(pcm, (text, error) -> {
			MinecraftServer srv = this.server;
			if (srv == null) {
				return;
			}
			srv.execute(() -> handleTranscription(player, text, error));
		});
	}

	private void handleTranscription(ServerPlayer player, String text, String error) {
		if (server == null || player == null || !server.getPlayerList().getPlayers().contains(player)) {
			return;
		}
		if (error != null) {
			sttFailedUntil = System.currentTimeMillis() + 60_000L;
			AiPlayerMod.LOGGER.warn("STT failed: {}", error);
			player.sendSystemMessage(Component.literal("语音识别失败：" + error)
					.withStyle(ChatFormatting.RED));
			return;
		}
		if (text == null) {
			return;
		}
		String clean = text.replace('\n', ' ').replace('\r', ' ').strip();
		if (clean.isEmpty()) {
			return;
		}
		if (clean.length() > 500) {
			clean = clean.substring(0, 500);
		}
		Component line = Component.literal("<")
				.append(Component.literal(player.getGameProfile().name()).withStyle(ChatFormatting.AQUA))
				.append("> ")
				.append(Component.literal(clean));
		server.getPlayerList().broadcastSystemMessage(line, false);
		AiPlayerMod.LOGGER.info("[Voice chat] <{}> {}", player.getGameProfile().name(), clean);
		onChat(player, clean);
	}

	private void onBrainHistoryChanged(AiPlayer source) {
		if (source == null || source != bot) {
			return;
		}
		List<JsonObject> snapshot = source.brain().snapshotHistory();
		synchronized (memoryLock) {
			savedHistory = snapshot;
			if (config.memoryEnabled()) {
				writeMemoryFile(AiBrain.chatOnly(snapshot));
			}
		}
	}

	private List<JsonObject> loadMemoryFile() {
		List<JsonObject> result = new ArrayList<>();
		if (config == null || !config.memoryEnabled()) {
			return result;
		}
		Path file = AiConfig.memoryFile();
		if (!Files.exists(file)) {
			return result;
		}
		try {
			String text = Files.readString(file, StandardCharsets.UTF_8);
			JsonElement root = JsonParser.parseString(text);
			if (root != null && root.isJsonArray()) {
				for (JsonElement element : root.getAsJsonArray()) {
					if (element != null && element.isJsonObject()) {
						result.add(element.getAsJsonObject().deepCopy());
					}
				}
			}
		} catch (Exception e) {
			AiPlayerMod.LOGGER.warn("Could not read AI memory file {}", file, e);
			result.clear();
		}
		return AiBrain.chatOnly(result);
	}

	private void writeMemoryFile(List<JsonObject> messages) {
		Path file = AiConfig.memoryFile();
		try {
			Files.createDirectories(file.getParent());
			JsonArray array = new JsonArray();
			for (JsonObject message : messages) {
				array.add(message.deepCopy());
			}
			Files.writeString(file, MEMORY_GSON.toJson(array), StandardCharsets.UTF_8);
		} catch (IOException e) {
			AiPlayerMod.LOGGER.warn("Could not save AI memory file {}", file, e);
		}
	}

	public String memoryInfo() {
		int count;
		if (bot != null) {
			count = bot.brain().historySize();
		} else {
			synchronized (memoryLock) {
				count = savedHistory.size();
			}
		}
		return "上下文记忆: " + (config.memoryEnabled() ? "已开启（重启后保留）" : "已关闭（仅本次运行内保留）")
				+ "\n当前记住: " + count + " 条消息"
				+ "\n保存位置: " + AiConfig.memoryFile().toAbsolutePath()
				+ "\n清空记忆: /ai memory clear";
	}

	public String clearMemory() {
		if (bot != null) {
			bot.brain().clearHistory();
		}
		synchronized (memoryLock) {
			savedHistory = new ArrayList<>();
			try {
				Files.deleteIfExists(AiConfig.memoryFile());
			} catch (IOException e) {
				AiPlayerMod.LOGGER.warn("Could not delete AI memory file", e);
			}
		}
		return "已清空 AI 的上下文记忆。";
	}

	public void speak(String text) {
		if (tts != null) {
			tts.speak(text);
		}
	}

	public MinecraftServer server() {
		return server;
	}

	/** Steve/classic gets the male voice by default; Alex/slim gets female. */
	public boolean isMaleVoice() {
		String selected = skin.resolveSelected(config);
		String model = skin.modelFor(selected, config.skinModel);
		return "classic".equals(model);
	}

	public AiPlayer bot() {
		return bot;
	}

	public AiConfig config() {
		return config;
	}

	public SkinService skin() {
		return skin;
	}
}
