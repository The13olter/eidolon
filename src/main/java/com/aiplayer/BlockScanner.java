package com.aiplayer;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Reads the blocks the AI can "see" around itself directly from the server
 * world: the outermost blocks that directly touch the same connected
 * see-through space (air, water, lava, any non-opaque open medium) the AI is
 * exposed to. It never hardcodes just air or water: any cell without a
 * collision shape and not fully opaque is passable space, so modded fluids
 * and non-opaque blocks work too. Space separated from the AI by solid blocks
 * (underground caves, buried ore, ...) is never read.
 */
public final class BlockScanner {
	private static final int MAX_RADIUS = 24;
	private static final int MAX_TYPES = 8;
	private static final int MAX_VISITED = 60000;

	private BlockScanner() {
	}

	public static String scan(ServerLevel level, BlockPos center, int requestedRadius) {
		int radius = Math.clamp(requestedRadius, 4, MAX_RADIUS);
		int radiusSq = radius * radius;

		BlockPos start = findStart(level, center);
		if (start == null) {
			return "error: 你当前所在位置不是可透视的开放空间，无法读取周围方块。";
		}

		Map<String, Stat> stats = new HashMap<>();
		Set<Long> checked = new HashSet<>();
		Set<Long> surfaceSeen = new HashSet<>();
		ArrayDeque<BlockPos> queue = new ArrayDeque<>();
		queue.add(start);
		checked.add(start.asLong());
		int visited = 0;
		boolean truncated = false;

		while (!queue.isEmpty()) {
			if (visited >= MAX_VISITED) {
				truncated = true;
				break;
			}
			BlockPos pos = queue.poll();
			visited++;
			for (Direction direction : Direction.values()) {
				BlockPos neighbor = pos.relative(direction);
				if (!within(neighbor, center, radiusSq)) {
					continue;
				}
				if (!level.hasChunk(neighbor.getX() >> 4, neighbor.getZ() >> 4)) {
					continue;
				}
				BlockState state = level.getBlockState(neighbor);
				if (isOpenMedium(level, neighbor, state)) {
					if (checked.add(neighbor.asLong())) {
						queue.add(neighbor.immutable());
					}
					continue;
				}
				if (!surfaceSeen.add(neighbor.asLong())) {
					continue;
				}
				String id = BuiltInRegistries.BLOCK.getKey(state.getBlock()).getPath();
				double dx = neighbor.getX() - center.getX();
				double dy = neighbor.getY() - center.getY();
				double dz = neighbor.getZ() - center.getZ();
				double distance = Math.sqrt(dx * dx + dy * dy + dz * dz);
				Stat stat = stats.computeIfAbsent(id, key -> new Stat());
				stat.count++;
				if (distance < stat.distance) {
					stat.distance = distance;
					stat.pos = neighbor.immutable();
				}
			}
		}

		if (stats.isEmpty()) {
			return "附近没有与所在空间接触的方块（半径 " + radius + "）。";
		}

		List<Map.Entry<String, Stat>> entries = new ArrayList<>(stats.entrySet());
		entries.sort(Comparator
				.<Map.Entry<String, Stat>>comparingInt(entry -> -entry.getValue().count)
				.thenComparingDouble(entry -> entry.getValue().distance));

		// Compact, low-token format: one short line per common block type.
		StringBuilder sb = new StringBuilder();
		sb.append("周围扫描 r=").append(radius).append(" 共").append(surfaceSeen.size()).append("块 ")
				.append(stats.size()).append("种:");
		int shown = 0;
		for (Map.Entry<String, Stat> entry : entries) {
			if (shown >= MAX_TYPES) {
				break;
			}
			Stat stat = entry.getValue();
			BlockPos pos = stat.pos;
			sb.append('\n').append(entry.getKey()).append('×').append(stat.count)
					.append('@').append(pos.getX()).append(',').append(pos.getY()).append(',').append(pos.getZ());
			shown++;
		}
		if (entries.size() > MAX_TYPES) {
			sb.append("\n另").append(entries.size() - MAX_TYPES).append("种较少略");
		}
		if (truncated) {
			sb.append("\n（范围较大，仅扫描了最近的一部分空间）");
		}
		return sb.toString();
	}

	/**
	 * A cell counts as open see-through space when it is not fully opaque and
	 * has no collision shape: air, water, lava, modded fluids, grass/torches...
	 * Glass, leaves and normal terrain are solid surfaces, so they end the
	 * connected space instead of being passed through.
	 */
	private static boolean isOpenMedium(ServerLevel level, BlockPos pos, BlockState state) {
		if (state.isAir()) {
			return true;
		}
		if (state.getLightBlock() >= 15) {
			return false;
		}
		return state.getCollisionShape(level, pos).isEmpty();
	}

	private static BlockPos findStart(ServerLevel level, BlockPos center) {
		BlockPos[] candidates = {
				center,
				center.above(),
				center.below(),
				center.above(2)
		};
		for (BlockPos candidate : candidates) {
			if (!level.hasChunk(candidate.getX() >> 4, candidate.getZ() >> 4)) {
				continue;
			}
			if (isOpenMedium(level, candidate, level.getBlockState(candidate))) {
				return candidate.immutable();
			}
		}
		return null;
	}

	private static boolean within(BlockPos pos, BlockPos center, int radiusSq) {
		int dx = pos.getX() - center.getX();
		int dy = pos.getY() - center.getY();
		int dz = pos.getZ() - center.getZ();
		return dx * dx + dy * dy + dz * dz <= radiusSq;
	}

	private static final class Stat {
		int count;
		double distance = Double.MAX_VALUE;
		BlockPos pos;
	}
}
