package com.aiplayer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.core.NonNullList;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Ingredient;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.ShapedRecipe;
import net.minecraft.world.item.crafting.ShapelessRecipe;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * Server-side crafting for the AI player using vanilla recipes. Ingredients are
 * always taken from the AI's real inventory (nothing is created for free), and
 * 3x3 recipes require a crafting table block nearby.
 */
public final class CraftingService {
	private static final int MAX_CRAFT_COUNT = 64;
	private static final int TABLE_RADIUS = 5;
	private static final int MAX_LISTED = 30;

	private CraftingService() {
	}

	public static String listCraftable(AiPlayer bot) {
		if (bot.server() == null) {
			return "error: AI 玩家不在服务器中";
		}
		boolean hasTable = hasCraftingTableNearby(bot);
		Map<Item, Attempt> unique = new LinkedHashMap<>();
		for (RecipeHolder<?> holder : craftingRecipes(bot)) {
			Attempt attempt = tryMatch(bot, holder, hasTable);
			if (attempt.success) {
				Item item = attempt.result.getItem();
				Attempt existing = unique.get(item);
				if (existing == null || (!existing.needsTable && attempt.needsTable)) {
					unique.put(item, attempt);
				}
			}
		}
		if (unique.isEmpty()) {
			return "当前背包里没有足够材料合成任何物品。先用 mine_block / scan_surface 收集材料。";
		}
		StringBuilder sb = new StringBuilder();
		sb.append("当前背包材料可以合成的物品（真实配方，只列出材料足够的）：\n");
		int shown = 0;
		for (Attempt attempt : unique.values()) {
			if (shown >= MAX_LISTED) {
				break;
			}
			sb.append("- ").append(itemLabel(attempt.result))
					.append(" ×").append(Math.max(1, attempt.result.getCount()))
					.append("  [材料: ").append(ingredientSummary(attempt)).append("]");
			if (attempt.needsTable) {
				sb.append(hasTable ? "（需要工作台，附近已有）" : "（需要工作台，附近没有，请先放置 crafting_table）");
			}
			sb.append('\n');
			shown++;
		}
		if (unique.size() > MAX_LISTED) {
			sb.append("还有 ").append(unique.size() - MAX_LISTED).append(" 种可合成物品未列出。\n");
		}
		sb.append("合成方法：调用 craft 工具，item 填上面的英文 ID 或中文名，count 填数量（默认 1）。");
		return sb.toString().stripTrailing();
	}

	public static String craft(AiPlayer bot, String query, int requestedCount) {
		if (query == null || query.isBlank()) {
			return "error: 请提供要合成的物品名称或 ID，例如 craft {item: \"wooden_pickaxe\", count: 1}";
		}
		if (bot.server() == null) {
			return "error: AI 玩家不在服务器中";
		}
		int count = Math.clamp(requestedCount, 1, MAX_CRAFT_COUNT);
		String needle = query.strip().toLowerCase(Locale.ROOT);
		boolean hasTable = hasCraftingTableNearby(bot);

		List<MatchedRecipe> exact = new ArrayList<>();
		List<MatchedRecipe> partial = new ArrayList<>();
		for (RecipeHolder<?> holder : craftingRecipes(bot)) {
			ItemStack probe = probeResult(bot, holder);
			if (probe.isEmpty()) {
				continue;
			}
			String id = BuiltInRegistries.ITEM.getKey(probe.getItem()).getPath().toLowerCase(Locale.ROOT);
			String name = probe.getHoverName().getString().toLowerCase(Locale.ROOT);
			String recipeId = holder.id().identifier().getPath().toLowerCase(Locale.ROOT);
			int score = -1;
			if (needle.equals(id) || needle.equals(name) || needle.equals(recipeId)
					|| needle.equals("minecraft:" + id)) {
				score = 3;
			} else if (id.contains(needle) || name.contains(needle) || recipeId.contains(needle)) {
				score = 1;
			}
			if (score > 0) {
				MatchedRecipe matched = new MatchedRecipe(holder, probe, score);
				if (score >= 3) {
					exact.add(matched);
				} else {
					partial.add(matched);
				}
			}
		}
		if (exact.isEmpty() && partial.isEmpty()) {
			return "没有找到与“" + query + "”相关的合成配方。可用 list_craftable 查看当前能合成的物品。";
		}

		Attempt firstFailure = null;
		for (List<MatchedRecipe> group : List.of(exact, partial)) {
			for (MatchedRecipe matched : group) {
				Attempt attempt = tryMatch(bot, matched.holder, hasTable);
				if (attempt.success) {
					return performCraft(bot, matched.holder, attempt, count);
				}
				if (firstFailure == null) {
					firstFailure = attempt;
				}
			}
		}
		if (firstFailure != null && firstFailure.error != null) {
			return "error: " + firstFailure.error;
		}
		return "error: 目前无法合成 " + query + "（材料不足或缺少工作台）。";
	}

	private static String performCraft(AiPlayer bot, RecipeHolder<?> holder, Attempt attempt, int requestedCount) {
		int times = Math.min(requestedCount, attempt.maxCrafts);
		if (times <= 0) {
			return "error: 材料不足";
		}
		Inventory inventory = bot.getInventory();
		Map<Item, Integer> toConsume = new HashMap<>();
		for (Map.Entry<Item, Integer> entry : attempt.needed.entrySet()) {
			toConsume.put(entry.getKey(), entry.getValue() * times);
		}
		List<Integer> slots = usableSlots(inventory);
		for (int slot : slots) {
			ItemStack stack = inventory.getItem(slot);
			if (stack.isEmpty()) {
				continue;
			}
			Item item = stack.getItem();
			Integer need = toConsume.get(item);
			if (need == null || need <= 0) {
				continue;
			}
			int take = Math.min(need, stack.getCount());
			stack.shrink(take);
			toConsume.put(item, need - take);
			if (stack.isEmpty()) {
				inventory.setItem(slot, ItemStack.EMPTY);
			}
		}
		for (Map.Entry<Item, Integer> entry : toConsume.entrySet()) {
			if (entry.getValue() > 0) {
				return "error: 材料不足，合成已取消";
			}
		}

		// Remainder items such as empty buckets from recipes using buckets.
		if (attempt.craftingRecipe != null) {
			try {
				NonNullList<ItemStack> remaining = attempt.craftingRecipe.getRemainingItems(attempt.input);
				for (int i = 0; i < times; i++) {
					for (ItemStack extra : remaining) {
						if (!extra.isEmpty()) {
							giveOrDrop(bot, extra.copy());
						}
					}
				}
			} catch (Throwable ignored) {
			}
		}

		ItemStack result = attempt.result.copy();
		int produced = result.getCount() * times;
		for (int i = 0; i < times; i++) {
			giveOrDrop(bot, result.copy());
		}
		inventory.setChanged();
		try {
			bot.containerMenu.broadcastChanges();
		} catch (Throwable ignored) {
		}
		StringBuilder sb = new StringBuilder("已合成 ")
				.append(itemLabel(result)).append(" ×").append(produced)
				.append("（消耗: ").append(ingredientSummary(attempt)).append("）");
		if (times < requestedCount) {
			sb.append("。材料只够合成 ").append(times).append(" 次");
		}
		sb.append("。背包现在: ").append(bot.inventorySummary());
		return sb.toString();
	}

	private static void giveOrDrop(AiPlayer bot, ItemStack stack) {
		if (stack.isEmpty()) {
			return;
		}
		if (!bot.getInventory().add(stack)) {
			bot.drop(stack, false);
		}
	}

	private static Attempt tryMatch(AiPlayer bot, RecipeHolder<?> holder, boolean hasTable) {
		Attempt failure = new Attempt();
		Recipe<?> raw = holder.value();
		if (!(raw instanceof CraftingRecipe recipe) || raw.isSpecial()) {
			failure.error = "这种特殊配方暂不支持";
			return failure;
		}
		boolean shaped = recipe instanceof ShapedRecipe;
		int width;
		int height;
		List<Ingredient> order = new ArrayList<>();
		List<Integer> gridIndices = new ArrayList<>();
		if (shaped) {
			ShapedRecipe shapedRecipe = (ShapedRecipe) recipe;
			width = shapedRecipe.getWidth();
			height = shapedRecipe.getHeight();
			List<Optional<Ingredient>> slots = shapedRecipe.getIngredients();
			for (int i = 0; i < slots.size(); i++) {
				Optional<Ingredient> optional = slots.get(i);
				if (optional.isPresent() && !optional.get().isEmpty()) {
					order.add(optional.get());
					gridIndices.add(i);
				}
			}
		} else if (recipe instanceof ShapelessRecipe) {
			List<Ingredient> ingredients = recipe.placementInfo().ingredients();
			for (Ingredient ingredient : ingredients) {
				if (ingredient != null && !ingredient.isEmpty()) {
					order.add(ingredient);
				}
			}
			width = Math.max(1, order.size());
			height = 1;
			for (int i = 0; i < order.size(); i++) {
				gridIndices.add(i);
			}
		} else {
			failure.error = "这种特殊配方暂不支持";
			return failure;
		}
		if (order.isEmpty()) {
			failure.error = "这个配方没有可用的材料";
			return failure;
		}
		boolean needsTable = shaped
				? (width > 2 || height > 2)
				: order.size() > 4;
		if (needsTable && !hasTable) {
			failure.needsTable = true;
			failure.error = "这个配方是 3×3 的，需要附近（5 格内）有工作台 crafting_table。"
					+ "可以先合成 crafting_table 并用 place_block 放下。";
			return failure;
		}

		Map<Item, Integer> available = new HashMap<>();
		for (int slot : usableSlots(bot.getInventory())) {
			ItemStack stack = bot.getInventory().getItem(slot);
			if (!stack.isEmpty()) {
				available.merge(stack.getItem(), stack.getCount(), Integer::sum);
			}
		}
		List<Item> chosen = new ArrayList<>(Collections.nCopies(order.size(), null));
		boolean matched = assignIngredients(0, order, available, chosen, new int[]{0});
		if (!matched) {
			StringBuilder req = new StringBuilder();
			for (int i = 0; i < order.size(); i++) {
				if (i > 0) {
					req.append(" + ");
				}
				req.append(ingredientLabel(order.get(i)));
			}
			failure.error = "材料不足，无法合成。需要: " + req
					+ "；背包里只有: " + bot.inventorySummary();
			return failure;
		}

		List<ItemStack> grid = new ArrayList<>(Collections.nCopies(width * height, ItemStack.EMPTY));
		Map<Item, Integer> needed = new HashMap<>();
		for (int i = 0; i < chosen.size(); i++) {
			Item item = chosen.get(i);
			needed.merge(item, 1, Integer::sum);
			int gridIndex = gridIndices.get(i);
			if (gridIndex >= 0 && gridIndex < grid.size()) {
				grid.set(gridIndex, new ItemStack(item));
			}
		}
		CraftingInput input = CraftingInput.of(width, height, grid);
		if (!recipe.matches(input, bot.level())) {
			failure.error = "材料摆放不匹配这个配方";
			return failure;
		}
		ItemStack result;
		try {
			result = recipe.assemble(input, bot.level().registryAccess()).copy();
		} catch (Throwable t) {
			failure.error = "合成失败: " + t.getMessage();
			return failure;
		}
		if (result.isEmpty()) {
			failure.error = "这个配方没有产物";
			return failure;
		}
		int maxCrafts = Integer.MAX_VALUE;
		for (Map.Entry<Item, Integer> entry : needed.entrySet()) {
			int have = available.getOrDefault(entry.getKey(), 0);
			maxCrafts = Math.min(maxCrafts, have / entry.getValue());
		}
		if (maxCrafts <= 0) {
			failure.error = "材料不足，无法合成";
			return failure;
		}
		Attempt attempt = new Attempt();
		attempt.success = true;
		attempt.result = result;
		attempt.input = input;
		attempt.craftingRecipe = recipe;
		attempt.needed = needed;
		attempt.maxCrafts = maxCrafts;
		attempt.needsTable = needsTable;
		return attempt;
	}

	private static boolean assignIngredients(int index, List<Ingredient> order,
			Map<Item, Integer> available, List<Item> chosen, int[] nodes) {
		if (index >= order.size()) {
			return true;
		}
		if (++nodes[0] > 20000) {
			return false;
		}
		Ingredient ingredient = order.get(index);
		List<Item> candidates = new ArrayList<>();
		ingredient.items().forEach(holder -> {
			Item item = holder.value();
			if (available.getOrDefault(item, 0) > 0) {
				candidates.add(item);
			}
		});
		for (Item item : candidates) {
			int left = available.get(item);
			available.put(item, left - 1);
			chosen.set(index, item);
			if (assignIngredients(index + 1, order, available, chosen, nodes)) {
				available.put(item, left);
				return true;
			}
			available.put(item, left);
		}
		return false;
	}

	/** Builds the result stack of a recipe without needing the player's items. */
	private static ItemStack probeResult(AiPlayer bot, RecipeHolder<?> holder) {
		Recipe<?> raw = holder.value();
		if (!(raw instanceof CraftingRecipe recipe) || raw.isSpecial()) {
			return ItemStack.EMPTY;
		}
		try {
			List<ItemStack> grid;
			int width;
			int height;
			if (recipe instanceof ShapedRecipe shaped) {
				width = shaped.getWidth();
				height = shaped.getHeight();
				grid = new ArrayList<>(Collections.nCopies(width * height, ItemStack.EMPTY));
				List<Optional<Ingredient>> ingredients = shaped.getIngredients();
				for (int i = 0; i < ingredients.size() && i < grid.size(); i++) {
					Optional<Ingredient> optional = ingredients.get(i);
					if (optional.isPresent() && !optional.get().isEmpty()) {
						Item item = firstItem(optional.get());
						if (item == null) {
							return ItemStack.EMPTY;
						}
						grid.set(i, new ItemStack(item));
					}
				}
			} else {
				List<Ingredient> ingredients = recipe.placementInfo().ingredients();
				grid = new ArrayList<>();
				for (Ingredient ingredient : ingredients) {
					if (ingredient == null || ingredient.isEmpty()) {
						continue;
					}
					Item item = firstItem(ingredient);
					if (item == null) {
						return ItemStack.EMPTY;
					}
					grid.add(new ItemStack(item));
				}
				width = Math.max(1, grid.size());
				height = 1;
			}
			if (grid.isEmpty()) {
				return ItemStack.EMPTY;
			}
			CraftingInput input = CraftingInput.of(width, height, grid);
			return recipe.assemble(input, bot.level().registryAccess()).copy();
		} catch (Throwable t) {
			return ItemStack.EMPTY;
		}
	}

	private static Item firstItem(Ingredient ingredient) {
		return ingredient.items().findFirst().map(Holder::value).orElse(null);
	}

	private static List<RecipeHolder<?>> craftingRecipes(AiPlayer bot) {
		MinecraftServer server = bot.server();
		if (server == null) {
			return List.of();
		}
		List<RecipeHolder<?>> result = new ArrayList<>();
		for (RecipeHolder<?> holder : server.getRecipeManager().getRecipes()) {
			if (holder.value() instanceof CraftingRecipe && !holder.value().isSpecial()) {
				result.add(holder);
			}
		}
		return result;
	}

	private static List<Integer> usableSlots(Inventory inventory) {
		List<Integer> slots = new ArrayList<>();
		int size = inventory.getContainerSize();
		for (int i = 0; i < 36 && i < size; i++) {
			slots.add(i);
		}
		if (Inventory.SLOT_OFFHAND >= 0 && Inventory.SLOT_OFFHAND < size) {
			slots.add(Inventory.SLOT_OFFHAND);
		}
		return slots;
	}

	private static boolean hasCraftingTableNearby(AiPlayer bot) {
		BlockPos center = bot.blockPosition();
		for (int dx = -TABLE_RADIUS; dx <= TABLE_RADIUS; dx++) {
			for (int dy = -3; dy <= 3; dy++) {
				for (int dz = -TABLE_RADIUS; dz <= TABLE_RADIUS; dz++) {
					BlockState state = bot.level().getBlockState(center.offset(dx, dy, dz));
					if (state.getBlock() == Blocks.CRAFTING_TABLE) {
						return true;
					}
				}
			}
		}
		return false;
	}

	private static String itemLabel(ItemStack stack) {
		String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
		String name = stack.getHoverName().getString();
		if (name.equalsIgnoreCase(id)) {
			return id;
		}
		return name + "(" + id + ")";
	}

	private static String ingredientSummary(Attempt attempt) {
		List<String> parts = new ArrayList<>();
		for (Map.Entry<Item, Integer> entry : attempt.needed.entrySet()) {
			String id = BuiltInRegistries.ITEM.getKey(entry.getKey()).getPath();
			parts.add(id + "×" + entry.getValue());
		}
		return String.join(", ", parts);
	}

	private static String ingredientLabel(Ingredient ingredient) {
		List<String> ids = new ArrayList<>();
		ingredient.items().limit(4).forEach(holder ->
				ids.add(BuiltInRegistries.ITEM.getKey(holder.value()).getPath()));
		if (ids.isEmpty()) {
			return "?";
		}
		String joined = String.join("/", ids);
		try {
			long count = ingredient.items().count();
			if (count > 4) {
				joined += " 等";
			}
		} catch (Throwable ignored) {
		}
		return joined;
	}

	private static final class Attempt {
		boolean success;
		String error;
		ItemStack result = ItemStack.EMPTY;
		CraftingInput input;
		CraftingRecipe craftingRecipe;
		Map<Item, Integer> needed = Map.of();
		int maxCrafts;
		boolean needsTable;
	}

	private record MatchedRecipe(RecipeHolder<?> holder, ItemStack probe, int score) {
	}
}
