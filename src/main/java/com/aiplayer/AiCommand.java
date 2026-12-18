package com.aiplayer;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

public final class AiCommand {
	private AiCommand() {
	}

	public static void register() {
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> register(dispatcher));
	}

	private static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("ai")
				.then(Commands.literal("spawn")
						.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))
						.executes(context -> spawn(context.getSource(), null))
						.then(Commands.argument("name", StringArgumentType.word())
								.executes(context -> spawn(context.getSource(),
										StringArgumentType.getString(context, "name")))))
				.then(Commands.literal("despawn")
						.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))
						.executes(context -> {
							AiPlayerManager manager = AiPlayerMod.getManager();
							if (manager.bot() == null) {
								context.getSource().sendFailure(Component.literal("AI 玩家当前不在游戏中"));
								return 0;
							}
							manager.despawn("管理员命令");
							context.getSource().sendSuccess(() -> Component.literal("AI 玩家已下线"), true);
							return 1;
						}))
				.then(Commands.literal("ask")
						.then(Commands.argument("message", StringArgumentType.greedyString())
								.executes(context -> {
									AiPlayerManager manager = AiPlayerMod.getManager();
									if (manager.bot() == null) {
										context.getSource().sendFailure(Component.literal("AI 玩家当前不在游戏中，请先用 /ai spawn"));
										return 0;
									}
									manager.ask(context.getSource().getTextName(),
											StringArgumentType.getString(context, "message"));
									context.getSource().sendSuccess(() -> Component.literal("已把消息发给 AI，请稍等回复"), false);
									return 1;
								})))
				.then(Commands.literal("say")
						.requires(source -> source.permissions().hasPermission(net.minecraft.server.permissions.Permissions.COMMANDS_GAMEMASTER))
						.then(Commands.argument("message", StringArgumentType.greedyString())
								.executes(context -> {
									AiPlayerManager manager = AiPlayerMod.getManager();
									if (manager.bot() == null) {
										context.getSource().sendFailure(Component.literal("AI 玩家当前不在游戏中"));
										return 0;
									}
									manager.bot().chat(StringArgumentType.getString(context, "message"));
									return 1;
								})))
				.then(Commands.literal("follow")
						.then(Commands.argument("player", EntityArgument.player())
								.executes(context -> {
									AiPlayerManager manager = AiPlayerMod.getManager();
									if (manager.bot() == null) {
										context.getSource().sendFailure(Component.literal("AI 玩家当前不在游戏中"));
										return 0;
									}
									ServerPlayer target = EntityArgument.getPlayer(context, "player");
									manager.bot().stopAll("跟随玩家");
									manager.bot().follow(target.getGameProfile().name(), 3.0);
									context.getSource().sendSuccess(() -> Component.literal(
											"AI 开始跟随 " + target.getGameProfile().name()), true);
									return 1;
								})))
				.then(Commands.literal("come")
						.executes(context -> {
							AiPlayerManager manager = AiPlayerMod.getManager();
							if (manager.bot() == null) {
								context.getSource().sendFailure(Component.literal("AI 玩家当前不在游戏中"));
								return 0;
							}
							ServerPlayer player = context.getSource().getPlayerOrException();
							manager.bot().actions().submit(new MoveAction(player.position(), 2.0));
							context.getSource().sendSuccess(() -> Component.literal("AI 正在向你走来"), true);
							return 1;
						}))
				.then(Commands.literal("stop")
						.executes(context -> {
							AiPlayerManager manager = AiPlayerMod.getManager();
							if (manager.bot() == null) {
								context.getSource().sendFailure(Component.literal("AI 玩家当前不在游戏中"));
								return 0;
							}
							manager.bot().stopAll("管理员停止");
							context.getSource().sendSuccess(() -> Component.literal("AI 已停止当前动作"), true);
							return 1;
						}))
				.then(Commands.literal("status")
						.executes(context -> {
							AiPlayerManager manager = AiPlayerMod.getManager();
							AiPlayer bot = manager.bot();
							if (bot == null) {
								context.getSource().sendFailure(Component.literal("AI 玩家当前不在游戏中"));
								return 0;
							}
							context.getSource().sendSuccess(() -> Component.literal(bot.statusText()), false);
							return 1;
						}))
				.then(Commands.literal("skin")
						.executes(context -> {
							context.getSource().sendSuccess(() -> Component.literal(
									AiPlayerMod.getManager().skinInfo()), false);
							return 1;
						})
						.then(Commands.literal("list")
								.executes(context -> {
									AiPlayerManager manager = AiPlayerMod.getManager();
									String selected = (manager.config().selectedSkin == null || manager.config().selectedSkin.isBlank())
											? null : manager.skin().findSkin(manager.config().selectedSkin);
									String current = selected == null ? "未设置（使用默认皮肤）" : selected;
									String list = String.join(", ", manager.skin().listSkins());
									context.getSource().sendSuccess(() -> Component.literal(
											"当前皮肤: " + current + "\n可用皮肤: " + list), false);
									return 1;
								}))
						.then(Commands.literal("set")
								.then(Commands.argument("name", StringArgumentType.greedyString())
										.executes(context -> {
											String name = StringArgumentType.getString(context, "name");
											String result = AiPlayerMod.getManager().selectSkin(name);
											context.getSource().sendSuccess(() -> Component.literal(result), true);
											return 1;
										}))))
				.then(Commands.literal("voice")
						.executes(context -> {
							TtsService tts = AiPlayerMod.getManager().tts();
							String text = tts == null ? "TTS 尚未初始化" : tts.voiceInfo();
							context.getSource().sendSuccess(() -> Component.literal(text), false);
							return 1;
						})
						.then(Commands.literal("list")
								.executes(context -> {
									TtsService tts = AiPlayerMod.getManager().tts();
									String text = tts == null ? "TTS 尚未初始化" : tts.voiceInfo();
									context.getSource().sendSuccess(() -> Component.literal(text), false);
									return 1;
								}))
						.then(Commands.literal("set")
								.then(Commands.argument("voice", StringArgumentType.word())
										.executes(context -> {
											TtsService tts = AiPlayerMod.getManager().tts();
											String voice = StringArgumentType.getString(context, "voice");
											String result = tts == null ? "TTS 尚未初始化" : tts.setVoice(voice);
											context.getSource().sendSuccess(() -> Component.literal(result), true);
											return 1;
										})))
						.then(Commands.literal("auto")
								.executes(context -> {
									TtsService tts = AiPlayerMod.getManager().tts();
									String result = tts == null ? "TTS 尚未初始化" : tts.setAuto();
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								}))
						.then(Commands.literal("provider")
								.then(Commands.argument("mode", StringArgumentType.word())
										.executes(context -> {
											TtsService tts = AiPlayerMod.getManager().tts();
											String mode = StringArgumentType.getString(context, "mode");
											String result = tts == null ? "TTS 尚未初始化" : tts.setProvider(mode);
											context.getSource().sendSuccess(() -> Component.literal(result), true);
											return 1;
										})))
						.then(Commands.literal("on")
								.executes(context -> {
									TtsService tts = AiPlayerMod.getManager().tts();
									String result = tts == null ? "TTS 尚未初始化" : tts.setEnabled(true);
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								}))
						.then(Commands.literal("off")
								.executes(context -> {
									TtsService tts = AiPlayerMod.getManager().tts();
									String result = tts == null ? "TTS 尚未初始化" : tts.setEnabled(false);
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								}))
						.then(Commands.literal("test")
								.executes(context -> {
									TtsService tts = AiPlayerMod.getManager().tts();
									if (tts != null) {
										String name = AiPlayerMod.getManager().config().displayName();
										tts.test("你好，我是 " + name + "。Hello, I am " + name + ".");
									}
									context.getSource().sendSuccess(() -> Component.literal(
											"已发送试听（客户端需安装 Eidolon 才能听到）"), false);
									return 1;
								})))
				.then(Commands.literal("name")
						.then(Commands.argument("name", StringArgumentType.greedyString())
								.executes(context -> {
									String name = StringArgumentType.getString(context, "name");
									String result = AiPlayerMod.getManager().rename(name);
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								})))
				.then(Commands.literal("gamemode")
						.then(Commands.argument("mode", StringArgumentType.word())
								.executes(context -> {
									String mode = StringArgumentType.getString(context, "mode");
									String result = AiPlayerMod.getManager().setGameMode(mode);
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								})))
				.then(Commands.literal("pvp")
						.executes(context -> {
							String result = AiPlayerMod.getManager().setPvp(null);
							context.getSource().sendSuccess(() -> Component.literal(result), false);
							return 1;
						})
						.then(Commands.argument("state", StringArgumentType.word())
								.executes(context -> {
									String state = StringArgumentType.getString(context, "state");
									String result = AiPlayerMod.getManager().setPvp(state);
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								})))
				.then(Commands.literal("usage")
						.executes(context -> {
							AiPlayerManager manager = AiPlayerMod.getManager();
							String text = manager.usageInfo(languageCode(context.getSource()));
							context.getSource().sendSuccess(() -> Component.literal(text), false);
							return 1;
						})
						.then(Commands.literal("reset")
								.executes(context -> {
									String result = AiPlayerMod.getManager().resetUsage();
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								})))
				.then(Commands.literal("cost")
						.executes(context -> {
							AiPlayerManager manager = AiPlayerMod.getManager();
							String text = manager.usageInfo(languageCode(context.getSource()));
							context.getSource().sendSuccess(() -> Component.literal(text), false);
							return 1;
						}))
				.then(Commands.literal("currency")
						.executes(context -> {
							String text = AiPlayerMod.getManager().config().currencyInfo();
							context.getSource().sendSuccess(() -> Component.literal(text), false);
							return 1;
						})
						.then(Commands.argument("mode", StringArgumentType.word())
								.executes(context -> {
									String mode = StringArgumentType.getString(context, "mode");
									String result = AiPlayerMod.getManager().setCurrency(mode);
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								})))
				.then(Commands.literal("scanradius")
						.executes(context -> {
							String result = AiPlayerMod.getManager().config().scanRadiusInfo();
							context.getSource().sendSuccess(() -> Component.literal(result), false);
							return 1;
						})
						.then(Commands.argument("radius", StringArgumentType.word())
								.executes(context -> {
									String raw = StringArgumentType.getString(context, "radius");
									String result = AiPlayerMod.getManager().config().setScanRadius(raw);
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								})))
				.then(Commands.literal("thinking")
						.executes(context -> {
							String result = AiPlayerMod.getManager().config().reasoningEffortInfo();
							context.getSource().sendSuccess(() -> Component.literal(result), false);
							return 1;
						})
						.then(Commands.argument("level", StringArgumentType.word())
								.executes(context -> {
									String level = StringArgumentType.getString(context, "level");
									String result = AiPlayerMod.getManager().config().setReasoningEffort(level);
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								})))
				.then(Commands.literal("memory")
						.executes(context -> {
							String result = AiPlayerMod.getManager().memoryInfo();
							context.getSource().sendSuccess(() -> Component.literal(result), false);
							return 1;
						})
						.then(Commands.literal("clear")
								.executes(context -> {
									String result = AiPlayerMod.getManager().clearMemory();
									context.getSource().sendSuccess(() -> Component.literal(result), true);
									return 1;
								})))
				.then(Commands.literal("forget")
						.executes(context -> {
							String result = AiPlayerMod.getManager().clearMemory();
							context.getSource().sendSuccess(() -> Component.literal(result), true);
							return 1;
						}))
				.then(Commands.literal("setup")
						.executes(context -> {
							AiPlayerManager manager = AiPlayerMod.getManager();
							String version = net.fabricmc.loader.api.FabricLoader.getInstance()
									.getModContainer("eidolon")
									.map(container -> container.getMetadata().getVersion().getFriendlyString())
									.orElse("未知");
							String text = "Eidolon 版本: " + version
									+ "\nAPI 配置文件: " + AiConfig.apiFile().toAbsolutePath()
									+ "\n已配置 API: " + (manager.config().apiConfigured() ? "是" : "否")
									+ "\n当前 AI 名字: " + manager.config().displayName()
									+ "\n语音识别: " + (manager.sttAvailable() ? "已开启（按 M 静音 / 取消静音，可在设置-按键绑定里改键）"
											: (manager.config().sttEnabled ? "未配置可用的 STT API，默认关闭"
													: "已手动关闭"))
									+ "\n把 api_key=... 填进文件，保存后执行 /ai reload。";
							context.getSource().sendSuccess(() -> Component.literal(text), false);
							return 1;
						}))
				.then(Commands.literal("reload")
						.executes(context -> {
							String result = AiPlayerMod.getManager().reload();
							context.getSource().sendSuccess(() -> Component.literal(result), true);
							return 1;
						}))
				.then(Commands.literal("help")
						.executes(context -> {
							context.getSource().sendSuccess(() -> Component.literal("""
									/ai spawn [名字]  召唤 AI 玩家
									/ai despawn      让 AI 下线
									/ai ask <消息>   对 AI 说话
									/ai say <消息>   让 AI 在聊天栏说话
									/ai follow <玩家> 让 AI 跟随
									/ai come         让 AI 走到你身边
									/ai stop         停止当前动作
									/ai status       查看 AI 状态
									/ai name <名字>  修改 AI 玩家名
									/ai gamemode <模式> 单独设置 AI 模式（survival/creative/adventure/spectator），不跟随玩家切换
									/ai pvp on|off   允许 / 禁止 AI 回击玩家
									/ai memory       查看 AI 的上下文记忆
									/ai memory clear 清空 AI 的上下文记忆
									/ai thinking     查看思考强度（默认无）
									/ai thinking <none|low|medium|high|max|auto> 修改思考强度
									/ai scanradius [4-24] 查看/修改方块识别半径（默认 12）
									/ai usage        查看累计 Token 用量、缓存命中与估算费用
									/ai usage reset  重置用量与费用统计
									/ai currency [auto|cny|usd] 查看/切换费用显示币种（默认随游戏语言）
									/ai voice        查看/切换 TTS 音色
									/ai voice list   查看音色列表
									/ai voice set <音色> 指定音色
									/ai voice auto   按皮肤/语言自动选择
									/ai voice provider <auto|api|edge> 切换 TTS 通道
									/ai voice on|off 开关 TTS
									/ai voice test   试听
									/ai skin list    查看皮肤
									/ai skin set <名字> 切换皮肤
									/ai setup        查看 API 配置位置
									/ai reload       重载配置
									"""), false);
							return 1;
						})));
	}

	private static String languageCode(CommandSourceStack source) {
		try {
			ServerPlayer player = source.getPlayer();
			if (player != null && player.clientInformation() != null) {
				return player.clientInformation().language();
			}
		} catch (Throwable ignored) {
		}
		return null;
	}

	private static int spawn(CommandSourceStack source, String name) {
		AiPlayerManager manager = AiPlayerMod.getManager();
		String result = manager.spawn(name);
		source.sendSuccess(() -> Component.literal(result), true);
		return 1;
	}
}
