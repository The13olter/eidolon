package com.aiplayer;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * OpenAI function-calling schemas exposed to the language model.
 */
public final class ToolSpec {
	private ToolSpec() {
	}

	public static JsonArray create() {
		JsonArray tools = new JsonArray();
		tools.add(tool("say",
				"在游戏聊天栏中说话。所有玩家都能看到。用于交流、汇报、提问。",
				new String[][]{{"message", "string", "要发送的聊天内容，简短自然"}}, new String[]{"message"}));

		tools.add(tool("move_to",
				"走到指定坐标附近。会步行、自动跳跃小障碍；不能瞬移。目标太远或地形复杂时可能失败。",
				new String[][]{
						{"x", "number", "目标 X 坐标"},
						{"y", "number", "目标 Y 坐标"},
						{"z", "number", "目标 Z 坐标"},
						{"range", "number", "到达判定半径，默认 1.5"}},
				new String[]{"x", "y", "z"}));

		tools.add(tool("follow_player",
				"持续跟随指定玩家，保持一定距离。玩家移动时会更新目标。",
				new String[][]{
						{"player", "string", "要跟随的玩家名"},
						{"distance", "number", "保持的距离，默认 3"}},
				new String[]{"player"}));

		tools.add(tool("stop",
				"立即停止当前移动、挖掘或战斗动作。",
				new String[][]{}, new String[]{}));

		tools.add(tool("look_at",
				"把视线转向指定坐标（不移动身体）。挖掘或放置前可用来对准。",
				new String[][]{
						{"x", "number", "X"},
						{"y", "number", "Y"},
						{"z", "number", "Z"}},
				new String[]{"x", "y", "z"}));

		tools.add(tool("mine_block",
				"挖掘指定坐标的方块。会自动走近、选择背包里最好的工具并持续挖掘。",
				new String[][]{
						{"x", "integer", "方块 X"},
						{"y", "integer", "方块 Y"},
						{"z", "integer", "方块 Z"}},
				new String[]{"x", "y", "z"}));

		tools.add(tool("place_block",
				"把手中的方块放到指定方块的某个面上。会自动从快捷栏选择方块物品。",
				new String[][]{
						{"x", "integer", "作为放置基准的已有方块 X"},
						{"y", "integer", "基准方块 Y"},
						{"z", "integer", "基准方块 Z"},
						{"face", "string", "放在基准方块的哪一面：up/down/north/south/east/west"}},
				new String[]{"x", "y", "z", "face"}));

		tools.add(tool("attack_nearest",
				"攻击附近的生物或玩家（是否攻击由你决定）。默认攻击最近的生物；可以填 target 指定攻击者名字或生物名。"
						+ "回击前可以先用 select_item 选择更合适的武器或工具。",
				new String[][]{
						{"max_distance", "number", "搜索半径，默认 4"},
						{"target", "string", "可选：要攻击的玩家名、生物名或实体 ID；留空则攻击最近的"}},
				new String[]{}));

		tools.add(tool("use_item",
				"使用当前主手物品（右键效果），例如放船、点火、喝药水、使用骨粉。",
				new String[][]{}, new String[]{}));

		tools.add(tool("eat",
				"吃背包里的食物，恢复饥饿值。会自动选择食物并完成进食。",
				new String[][]{}, new String[]{}));

		tools.add(tool("jump",
				"原地跳跃一次。",
				new String[][]{}, new String[]{}));

		tools.add(tool("select_item",
				"从快捷栏选择一个物品作为主手物品。",
				new String[][]{
						{"item", "string", "物品名称或包含的英文/中文关键字，例如 sword、pickaxe、dirt、bread"}},
				new String[]{"item"}));

		tools.add(tool("drop_item",
				"丢弃当前主手物品一个。",
				new String[][]{}, new String[]{}));

		tools.add(tool("get_status",
				"读取自己的坐标、生命、饥饿、游戏模式、主手物品、背包摘要和附近玩家。",
				new String[][]{}, new String[]{}));

		tools.add(tool("scan_surface",
				"读取你所在位置附近、与你在同一片连通通透空间（空气、水、熔岩等不完全遮挡视线的空间）中直接接触该空间的方块表面（地面、树木、建筑、河床等）；被实体方块隔开的封闭地下不读取。"
						+ "返回最常见的几种方块的数量和最近坐标（紧凑格式 名称×数量@x,y,z），可直接用于 mine_block / move_to。",
				new String[][]{{"radius", "integer", "扫描半径（格），默认使用配置里的 scanRadius（默认 12），范围 4~24"}},
				new String[]{}));

		tools.add(tool("list_craftable",
				"查看当前背包里的材料现在能合成哪些物品（只列出材料足够的真实配方），返回物品名称/ID、产物数量和所需材料。"
						+ "不会凭空生成物品；没有材料时列表为空。",
				new String[][]{}, new String[]{}));

		tools.add(tool("craft",
				"用背包里已有的材料合成物品（原版配方）。不会凭空给材料：材料不足会失败。"
						+ "3×3 配方（镐、斧、锹、剑、熔炉等）需要附近 5 格内有工作台 crafting_table，可以先用 craft 做工作台再 place_block 放下。"
						+ "先用 list_craftable 查看当前能合成什么。",
				new String[][]{
						{"item", "string", "要合成的物品 ID 或名称，例如 wooden_pickaxe、crafting_table、planks、木镐"},
						{"count", "integer", "合成次数（不是最终数量），默认 1，最大 64"}},
				new String[]{"item"}));

		tools.add(tool("wait",
				"原地等待若干秒，用于观察或等天亮。",
				new String[][]{
						{"seconds", "number", "等待秒数，最大 30"}},
				new String[]{"seconds"}));

		tools.add(tool("run_command",
				"在开启作弊的存档里执行一条 Minecraft 命令。适合 /tp 传送、查询坐标、设置时间等。"
						+ "不能用于 /give、/item、/loot、/setblock 等直接获得物品或破坏平衡的命令；作弊关闭时不可用。",
				new String[][]{{"command", "string", "要执行的命令，不需要前面的 /"}},
				new String[]{"command"}));

		return tools;
	}

	private static JsonObject tool(String name, String description, String[][] properties, String[] required) {
		JsonObject function = new JsonObject();
		function.addProperty("name", name);
		function.addProperty("description", description);

		JsonObject parameters = new JsonObject();
		parameters.addProperty("type", "object");
		JsonObject props = new JsonObject();
		for (String[] property : properties) {
			JsonObject p = new JsonObject();
			p.addProperty("type", property[1]);
			p.addProperty("description", property[2]);
			if (property[1].equals("string") && property[0].equals("face")) {
				JsonArray values = new JsonArray();
				for (String face : new String[]{"up", "down", "north", "south", "east", "west"}) {
					values.add(face);
				}
				p.add("enum", values);
			}
			props.add(property[0], p);
		}
		parameters.add("properties", props);
		JsonArray req = new JsonArray();
		for (String name2 : required) {
			req.add(name2);
		}
		parameters.add("required", req);
		parameters.addProperty("additionalProperties", false);

		JsonObject tool = new JsonObject();
		tool.addProperty("type", "function");
		tool.add("function", function);
		function.add("parameters", parameters);
		return tool;
	}
}
