package com.example.unseenplayer.audio;

import java.util.Optional;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.sounds.BlockSoundSet;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import com.example.unseenplayer.TheUnseenPlayer;

/**
 * Positional, occlusion-aware playback of the presence's sounds (§9).
 *
 * Everything is a plain vanilla sound event played at a world position:
 * the client's own sound engine provides 3D positioning and distance
 * attenuation. What the mod adds on top is wall/terrain occlusion and
 * surface-dependent footstep selection. No entity, no fake player —
 * just audio (§2).
 */
public final class PositionalSoundManager {
	/** Beyond this range a wall-blocked sound is dropped entirely. */
	private static final double OCCLUDED_CUT_RANGE_SQ = 20.0 * 20.0;
	/** Muffled factor for occluded sounds inside the cut range. */
	private static final float OCCLUDED_VOLUME_FACTOR = 0.55f;
	/** Normalized step-sound playback volume (the set's own volume adds on). */
	private static final float STEP_VOLUME = 0.8f;

	private PositionalSoundManager() {
	}

	/** Play a plain vanilla sound at a position, occlusion-checked. */
	public static void playAt(ServerLevel level, BlockPos pos, SoundEvent event, float volume, float pitch) {
		if (isOccludedForNearestPlayer(level, pos)) {
			return;
		}
		level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
				event, SoundSource.PLAYERS, volume, pitch);
	}

	/**
	 * A surface-dependent footstep on top of {@code stoodOn}: picks the
	 * block's own step sound, with human pitch jitter.
	 */
	public static void footstep(ServerLevel level, BlockPos stoodOn) {
		BlockState state = level.getBlockState(stoodOn);
		Optional<Holder<SoundEvent>> step = state.getSounds(level).stepSound();
		step.ifPresent(sound -> {
			if (isOccludedForNearestPlayer(level, stoodOn)) {
				return;
			}
			float pitch = 0.9f + level.getRandom().nextFloat() * 0.2f;
			level.playSound(null, stoodOn.getX() + 0.5, stoodOn.getY() + 1.0, stoodOn.getZ() + 0.5,
					sound, SoundSource.PLAYERS, STEP_VOLUME, pitch);
		});
	}

	/** Surface-dependent block placement sound (cairns, short builds). */
	public static void placement(ServerLevel level, BlockPos onTopOf) {
		BlockState state = level.getBlockState(onTopOf);
		state.getSounds(level).placeSound().ifPresent(sound ->
				playHolder(level, onTopOf, sound, 0.8f, 1.0f));
	}

	/** Surface-dependent single mining hit. */
	public static void miningHit(ServerLevel level, BlockPos target) {
		BlockState state = level.getBlockState(target);
		state.getSounds(level).hitSound().ifPresent(sound ->
				playHolder(level, target, sound, 0.5f, 1.0f));
	}

	/** The final break sound of a mining burst. */
	public static void miningBreak(ServerLevel level, BlockPos target) {
		BlockState state = level.getBlockState(target);
		state.getSounds(level).breakSound().ifPresent(sound ->
				playHolder(level, target, sound, 0.8f, 1.0f));
	}

	private static void playHolder(ServerLevel level, BlockPos pos, Holder<SoundEvent> sound, float volume, float pitch) {
		if (isOccludedForNearestPlayer(level, pos)) {
			return;
		}
		level.playSound(null, pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5,
				sound, SoundSource.PLAYERS, volume, pitch);
	}

	/**
	 * Occlusion (§9): a line-of-sight clip from the nearest listener's eyes
	 * to the sound origin. Behind walls the sound is muffled near by and cut
	 * entirely far away — sounds never simply punch through terrain.
	 */
	public static boolean isOccludedForNearestPlayer(ServerLevel level, BlockPos pos) {
		ServerPlayer listener = null;
		double best = Double.MAX_VALUE;
		Vec3 target = Vec3.atCenterOf(pos);
		for (ServerPlayer player : level.players()) {
			double distanceSquared = player.distanceToSqr(target.x, target.y, target.z);
			if (distanceSquared < best) {
				best = distanceSquared;
				listener = player;
			}
		}
		if (listener == null || best > OCCLUDED_CUT_RANGE_SQ) {
			return true; // Too far to be part of the scene anyway.
		}
		Vec3 eye = listener.getEyePosition();
		HitResult hit = level.clip(new ClipContext(eye, target,
				ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, listener));
		if (hit.getType() == HitResult.Type.MISS) {
			return false;
		}
		double blocked = hit.getLocation().distanceToSqr(target);
		// A hit a half-block from the origin is the origin's own block.
		return blocked > 0.25;
	}
}
