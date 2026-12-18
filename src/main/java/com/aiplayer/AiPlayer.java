package com.aiplayer;

import com.mojang.authlib.GameProfile;
import com.mojang.datafixers.util.Pair;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.network.protocol.game.ClientboundSetEquipmentPacket;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ClientInformation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.List;

/**
 * A real {@link ServerPlayer} that is driven by the AI instead of a client.
 * It appears in the player list and is saved like any other player.
 */
public final class AiPlayer extends ServerPlayer {
	private final AiConfig config;
	private final AiBrain brain;
	private final ActionQueue actions = new ActionQueue();

	private String followTarget;
	private double followDistance = 3.0;
	private int deathTicks;
	private final ItemStack[] lastSyncedEquipment = new ItemStack[EquipmentSlot.values().length];
	private int equipmentResyncTicks;
	private static final EquipmentSlot[] SYNCED_SLOTS = {
			EquipmentSlot.MAINHAND, EquipmentSlot.OFFHAND,
			EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET
	};

	public AiPlayer(MinecraftServer server, ServerLevel level, GameProfile profile,
			ClientInformation information, AiConfig config) {
		super(server, level, profile, information);
		this.config = config;
		this.brain = new AiBrain(this, config);
	}

	public AiConfig config() {
		return config;
	}

	public AiBrain brain() {
		return brain;
	}

	public ActionQueue actions() {
		return actions;
	}

	@Override
	public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
		boolean hurt = super.hurtServer(level, source, amount);
		if (hurt) {
			AiPlayerManager manager = AiPlayerMod.getManager();
			if (manager != null) {
				manager.onBotDamaged(this, source, amount);
			}
		}
		return hurt;
	}

	public void aiTick() {
		if (isRemoved()) {
			return;
		}
		if (!isAlive()) {
			stopMovement();
			deathTicks++;
			syncEquipment();
			return;
		}
		deathTicks = 0;
		if (gameMode.getGameModeForPlayer() != net.minecraft.world.level.GameType.CREATIVE) {
			getAbilities().mayfly = false;
			getAbilities().flying = false;
			setNoGravity(false);
			Vec3 velocity = getDeltaMovement();
			if (velocity.y > 0.0) {
				setDeltaMovement(velocity.x, 0.0, velocity.z);
			}
		}
		applyGravity();
		tickVanillaSurvivalMechanics();
		if (!isAlive()) {
			stopMovement();
			syncEquipment();
			return;
		}
		if (followTarget != null && (!actions.isBusy() || "wait".equals(actions.currentName()))) {
			tickFollow();
		}
		actions.tick(this);
		pickupNearbyEntities();
		syncEquipment();
	}

	/**
	 * The AI has a fake connection, so vanilla's LivingEntity#tick never runs
	 * detectEquipmentUpdates() and clients would never see the held item change.
	 * Broadcast equipment packets ourselves whenever a slot changes, and do a
	 * full resync once per second for players that join tracking later.
	 */
	private void syncEquipment() {
		if (isRemoved()) {
			return;
		}
		boolean full = ++equipmentResyncTicks >= 20;
		if (full) {
			equipmentResyncTicks = 0;
		}
		List<Pair<EquipmentSlot, ItemStack>> slots = new ArrayList<>();
		for (EquipmentSlot slot : SYNCED_SLOTS) {
			ItemStack current = getItemBySlot(slot);
			if (current == null) {
				current = ItemStack.EMPTY;
			}
			ItemStack previous = lastSyncedEquipment[slot.ordinal()];
			if (full || previous == null || !ItemStack.matches(current, previous)) {
				slots.add(Pair.of(slot, current.copy()));
				lastSyncedEquipment[slot.ordinal()] = current.copy();
			}
		}
		if (slots.isEmpty()) {
			return;
		}
		try {
			level().getChunkSource().sendToTrackingPlayers(this,
					new ClientboundSetEquipmentPacket(getId(), slots));
		} catch (Throwable ignored) {
		}
	}

	/**
	 * The fake connection never runs Player.tick(), so survival mechanics that
	 * live in LivingEntity.baseTick / FoodData.tick / aiStep are missing. Run the
	 * safe parts here: drowning and air supply, fire/lava, suffocation, world
	 * border/void, potion effects, hunger/natural regeneration/starvation,
	 * cactus/magma/campfire blocks and freezing.
	 */
	private void tickVanillaSurvivalMechanics() {
		if (!(level() instanceof ServerLevel serverLevel)) {
			return;
		}
		if (isSpectator()) {
			return;
		}
		baseTick();
		if (!isAlive()) {
			return;
		}
		// With no food in the inventory the AI cannot recover from starvation;
		// stop ticking hunger at that point instead of repeatedly dropping to 1 HP.
		if (getFoodData().getFoodLevel() > 0 || hasAnyFood()) {
			getFoodData().tick(this);
		}
		getCooldowns().tick();
		applyEffectsFromBlocks();
		if (!(level() instanceof ServerLevel currentLevel)) {
			return;
		}
		if (!this.isInPowderSnow || !this.canFreeze()) {
			this.setTicksFrozen(Math.max(0, this.getTicksFrozen() - 2));
		}
		this.removeFrost();
		this.tryAddFrost();
		if (this.tickCount % 40 == 0 && this.isFullyFrozen() && this.canFreeze()) {
			this.hurtServer(currentLevel, this.damageSources().freeze(), 1.0f);
		}
	}

	private boolean hasAnyFood() {
		for (int i = 0; i < getInventory().getContainerSize(); i++) {
			if (getInventory().getItem(i).get(DataComponents.FOOD) != null) {
				return true;
			}
		}
		return false;
	}

	/**
	 * The fake connection never runs vanilla Player.aiStep(), so item/XP/arrow
	 * pickup has to be driven here. This mirrors the touch loop from vanilla
	 * Player.aiStep: touch every nearby entity, then one nearby experience orb.
	 */
	private void pickupNearbyEntities() {
		if (!isAlive() || isSpectator()) {
			return;
		}
		List<net.minecraft.world.entity.Entity> nearby = level().getEntities(this,
				getBoundingBox().inflate(1.0, 0.5, 1.0));
		List<ExperienceOrb> orbs = null;
		for (net.minecraft.world.entity.Entity entity : nearby) {
			if (entity.isRemoved()) {
				continue;
			}
			if (entity instanceof ExperienceOrb orb) {
				if (orbs == null) {
					orbs = new ArrayList<>();
				}
				orbs.add(orb);
			} else {
				entity.playerTouch(this);
			}
		}
		if (orbs != null && !orbs.isEmpty()) {
			orbs.get(getRandom().nextInt(orbs.size())).playerTouch(this);
		}
	}

	public void onActionStart() {
		followTarget = null;
	}

	private void tickFollow() {
		ServerPlayer target = findPlayer(followTarget);
		if (target == null || target.level() != level() || !target.isAlive()) {
			followTarget = null;
			stopMovement();
			return;
		}
		double distance = distanceTo(target);
		if (distance <= followDistance) {
			stopMovement();
			lookAt(target.getX(), target.getEyeY(), target.getZ());
			return;
		}
		steerTowards(target.position(), true);
	}

	/**
	 * Server-side players normally move from client position packets, so the AI
	 * moves its body directly with collision-aware {@link #move(MoverType, Vec3)}
	 * steps. Returns the horizontal distance remaining.
	 */
	public double steerTowards(Vec3 target, boolean sprint) {
		Vec3 pos = position();
		double dx = target.x - pos.x;
		double dz = target.z - pos.z;
		double horizontal = Math.sqrt(dx * dx + dz * dz);
		if (horizontal > 0.05) {
			if (!getAbilities().invulnerable) {
				// Keep AI hunger drain gentler than a vanilla player since the AI
				// has an empty inventory on join and cannot always find food fast.
				causeFoodExhaustion((float) ((sprint ? 0.025 : 0.0025) * Math.min(horizontal, 0.3)));
			}
			// Movement is applied directly below; keep vanilla input at zero so a
			// server-side tick cannot move the body a second time.
			this.zza = 0.0f;
			this.xxa = 0.0f;
			double speed = sprint ? 0.26 : 0.17;
			double nx = dx / horizontal;
			double nz = dz / horizontal;
			double moved = moveStep(nx, nz, speed);
			if (moved < speed * 0.45) {
				// Blocked ahead: pick the nearest open side direction and step
				// around the obstacle once instead of pushing into the wall.
				double[] turns = {Math.PI / 4, -Math.PI / 4, Math.PI / 2, -Math.PI / 2,
						Math.PI * 3 / 4, -Math.PI * 3 / 4};
				for (double turn : turns) {
					double c = Math.cos(turn);
					double s = Math.sin(turn);
					double tx = nx * c - nz * s;
					double tz = nx * s + nz * c;
					if (!canPass(tx, tz, speed)) {
						continue;
					}
					double alt = moveStep(tx, tz, speed);
					if (alt > 0.005) {
						nx = tx;
						nz = tz;
					}
					break;
				}
			}
			// Only look/be sprinting when we actually made progress; otherwise a
			// blocked AI would keep sprint particles and animation running.
			setSprinting(sprint && moved > 0.01);
			float yaw = (float) Math.toDegrees(Math.atan2(-nx, nz));
			setYRot(yaw);
			setYHeadRot(yaw);
		} else {
			stopMovement();
		}
		return horizontal;
	}

	/**
	 * Vanilla spawns foot dust during Entity.baseTick while sprinting. The AI's
	 * synthetic movement runs baseTick manually, and blocked attempts kept
	 * spraying particles, so skip them for the AI body.
	 */
	@Override
	public boolean canSpawnSprintParticle() {
		return false;
	}

	private boolean canPass(double nx, double nz, double speed) {
		double sx = nx * speed;
		double sz = nz * speed;
		return level().noCollision(this, getBoundingBox().move(sx, 0.0, sz))
				|| level().noCollision(this, getBoundingBox().move(sx, 1.01, sz));
	}

	private double moveStep(double nx, double nz, double speed) {
		double sx = nx * speed;
		double sz = nz * speed;
		Vec3 before = position();
		move(MoverType.SELF, new Vec3(sx, 0.0, sz));
		Vec3 after = position();
		double moved = Math.hypot(after.x - before.x, after.z - before.z);
		if (horizontalCollision && moved < speed * 0.5
				&& level().noCollision(this, getBoundingBox().move(sx, 1.01, sz))) {
			// One-block step up (stairs, a single block). Higher walls are handled
			// by the detour logic in steerTowards.
			setPos(getX(), getY() + 1.01, getZ());
			move(MoverType.SELF, new Vec3(sx, 0.0, sz));
			Vec3 end = position();
			moved = Math.hypot(end.x - before.x, end.z - before.z);
		}
		return moved;
	}

	public void jump() {
		if (onGround() && level().noCollision(this, getBoundingBox().move(0.0, 1.01, 0.0))) {
			setPos(getX(), getY() + 1.01, getZ());
		}
	}

	public void applyGravity() {
		if (isUnderWater()) {
			// The fake connection never runs vanilla swimming; float upward so the
			// AI surfaces to breathe instead of sinking to the bottom and drowning.
			move(MoverType.SELF, new Vec3(0.0, 0.12, 0.0));
			return;
		}
		if (isInWater()) {
			// At the surface keep the head above water with gentle buoyancy.
			move(MoverType.SELF, new Vec3(0.0, onGround() ? 0.0 : -0.02, 0.0));
			return;
		}
		// onGround can be stale after a teleport or a creative-mode switch; also
		// check that there is actually a collision block below.
		if (!onGround() || level().noCollision(this, getBoundingBox().move(0.0, -0.08, 0.0))) {
			move(MoverType.SELF, new Vec3(0.0, -0.08, 0.0));
		}
	}

	public void stopMovement() {
		this.zza = 0.0f;
		this.xxa = 0.0f;
		setSprinting(false);
	}

	public void lookAt(double x, double y, double z) {
		Vec3 eye = getEyePosition();
		double dx = x - eye.x;
		double dy = y - eye.y;
		double dz = z - eye.z;
		double horizontal = Math.sqrt(dx * dx + dz * dz);
		setYRot((float) Math.toDegrees(Math.atan2(-dx, dz)));
		setXRot((float) -Math.toDegrees(Math.atan2(dy, horizontal)));
		setYHeadRot(getYRot());
	}

	public void follow(String playerName, double distance) {
		this.followTarget = playerName;
		this.followDistance = Math.max(1.0, distance);
	}

	public void stopAll(String reason) {
		followTarget = null;
		setShiftKeyDown(false);
		stopMovement();
		actions.cancelAll(reason);
	}

	public ServerPlayer findPlayer(String name) {
		if (name == null || name.isBlank()) {
			return null;
		}
		MinecraftServer server = server();
		if (server == null) {
			return null;
		}
		for (ServerPlayer player : server.getPlayerList().getPlayers()) {
			if (player != this && player.getGameProfile().name().equalsIgnoreCase(name.strip())) {
				return player;
			}
		}
		return null;
	}

	public void chat(String message) {
		if (message == null) {
			return;
		}
		String text = message.replace('\n', ' ').replace('\r', ' ').strip();
		if (text.isEmpty()) {
			return;
		}
		if (text.length() > 240) {
			text = text.substring(0, 240) + "...";
		}
		MinecraftServer server = server();
		if (server == null) {
			return;
		}
		Component line = Component.literal("<")
				.append(Component.literal(getGameProfile().name()).withStyle(ChatFormatting.AQUA))
				.append("> ")
				.append(Component.literal(text));
		server.getPlayerList().broadcastSystemMessage(line, false);
		AiPlayerMod.LOGGER.info("[AI chat] <{}> {}", getGameProfile().name(), text);
		if (AiPlayerMod.getManager() != null) {
			AiPlayerMod.getManager().speak(text);
		}
	}

	public void sendMessage(Component component) {
		MinecraftServer server = server();
		if (server != null) {
			server.getPlayerList().broadcastSystemMessage(component, false);
		}
	}

	public MinecraftServer server() {
		return level().getServer();
	}

	public String statusText() {
		StringBuilder sb = new StringBuilder();
		BlockPos pos = blockPosition();
		sb.append("名字: ").append(config.displayName()).append(" (profile: ").append(getGameProfile().name()).append(")\n");
		sb.append("坐标: ").append(pos.getX()).append(", ").append(pos.getY()).append(", ").append(pos.getZ())
				.append("  维度: ").append(level().dimension().identifier()).append('\n');
		sb.append("生命: ").append(String.format("%.1f", getHealth())).append("/20")
				.append("  饥饿: ").append(getFoodData().getFoodLevel()).append("/20")
				.append("  氧气: ").append(getAirSupply()).append("/").append(getMaxAirSupply())
				.append(getRemainingFireTicks() > 0 ? "  着火: 是" : "")
				.append(isUnderWater() ? "  水下: 是" : "")
				.append(isInLava() ? "  岩浆: 是" : "")
				.append(isInPowderSnow ? "  细雪: 是" : "")
				.append("  游戏模式: ").append(gameMode.getGameModeForPlayer())
				.append("  飞行: ").append(getAbilities().flying ? "是" : "否").append('\n');
		sb.append("时间: ").append((level().getDayTime() % 24000L < 12000L) ? "白天" : "夜晚")
				.append(" (day ").append(level().getGameTime() / 24000L).append(")")
				.append("  天气: ").append(level().isRaining() ? "下雨" : "晴").append('\n');
		sb.append("主手: ").append(itemName(getMainHandItem())).append('\n');
		sb.append("背包: ").append(inventorySummary()).append('\n');

		List<String> players = new ArrayList<>();
		for (ServerPlayer player : server().getPlayerList().getPlayers()) {
			if (player != this && player.level() == level() && distanceTo(player) <= 32.0) {
				players.add(player.getGameProfile().name() + "(" + Math.round(distanceTo(player)) + "m)");
			}
		}
		sb.append("附近玩家: ").append(players.isEmpty() ? "无" : String.join(", ", players)).append('\n');

		int hostiles = level().getEntitiesOfClass(LivingEntity.class, getBoundingBox().inflate(12.0),
				e -> e != this && e.isAlive() && e instanceof Enemy).size();
		sb.append("附近敌对生物: ").append(hostiles).append('\n');
		sb.append("当前动作: ").append(actions.currentName());
		if (followTarget != null) {
			sb.append("  跟随: ").append(followTarget);
		}
		return sb.toString();
	}

	public String inventorySummary() {
		List<String> entries = new ArrayList<>();
		for (int i = 0; i < getInventory().getContainerSize() && entries.size() < 12; i++) {
			ItemStack stack = getInventory().getItem(i);
			if (!stack.isEmpty()) {
				entries.add(itemName(stack) + " x" + stack.getCount());
			}
		}
		return entries.isEmpty() ? "空" : String.join(", ", entries);
	}

	public static String itemName(ItemStack stack) {
		if (stack.isEmpty()) {
			return "空手";
		}
		return stack.getHoverName().getString();
	}

	public int bestToolSlot(BlockState state) {
		int best = -1;
		float bestSpeed = 1.0f;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = getInventory().getItem(i);
			if (stack.isEmpty()) {
				continue;
			}
			float speed = stack.getDestroySpeed(state);
			if (speed > bestSpeed) {
				bestSpeed = speed;
				best = i;
			}
		}
		if (best >= 0) {
			getInventory().setSelectedSlot(best);
		}
		return best;
	}

	public int findBlockItemSlot() {
		int best = -1;
		int bestCount = 0;
		for (int i = 0; i < 9; i++) {
			ItemStack stack = getInventory().getItem(i);
			if (!stack.isEmpty() && stack.getItem() instanceof BlockItem && stack.getCount() > bestCount) {
				best = i;
				bestCount = stack.getCount();
			}
		}
		if (best >= 0) {
			getInventory().setSelectedSlot(best);
		}
		return best;
	}

	public int findFoodSlot() {
		for (int i = 0; i < 9; i++) {
			ItemStack stack = getInventory().getItem(i);
			if (stack.get(DataComponents.FOOD) != null) {
				getInventory().setSelectedSlot(i);
				return i;
			}
		}
		return -1;
	}

	public int findItemSlot(String needle) {
		if (needle == null || needle.isBlank()) {
			return -1;
		}
		String lower = needle.toLowerCase();
		for (int i = 0; i < 9; i++) {
			ItemStack stack = getInventory().getItem(i);
			if (stack.isEmpty()) {
				continue;
			}
			String id = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()).toString();
			if (id.toLowerCase().contains(lower) || stack.getHoverName().getString().toLowerCase().contains(lower)) {
				getInventory().setSelectedSlot(i);
				return i;
			}
		}
		return -1;
	}

	public void clearInventory() {
		for (int i = 0; i < getInventory().getContainerSize(); i++) {
			getInventory().setItem(i, ItemStack.EMPTY);
		}
		getInventory().setSelectedSlot(0);
		try {
			containerMenu.broadcastChanges();
		} catch (Throwable ignored) {
		}
	}

	public void showAllSkinLayers() {
		this.entityData.set(DATA_PLAYER_MODE_CUSTOMISATION, (byte) 0x7f);
	}

	public int deathTicks() {
		return deathTicks;
	}

	public double followDistance() {
		return followDistance;
	}

	public String followTarget() {
		return followTarget;
	}
}
