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
	private static final double OCCLUDED_CUT_RANGE_SQ = 28.0 * 28.0;
	/** Muffled factor for occluded sounds inside the cut range. */
	private static final float OCCLUDED_VOLUME_FACTOR = 0.55f;
	/** Normalized step-sound playback volume (the set's own volume adds on). */
	private static final float STEP_VOLUME = 0.8f;

	private PositionalSoundManager() {
	}

	/** Play a plain vanilla sound at a position, occlusion-checked. */
	public static void playAt(ServerLevel level, BlockPos pos, SoundEvent event, float volume, float pitch) {
		playFactor(level, pos, (lvl, p, f) -> lvl.playSound(null, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
				event, SoundSource.PLAYERS, volume * f, pitch));
	}

	/**
	 * A surface-dependent footstep on top of {@code stoodOn}: picks the
	 * block's own step sound, with human pitch jitter.
	 */
	public static void footstep(ServerLevel level, BlockPos stoodOn) {
		BlockState state = level.getBlockState(stoodOn);
		Optional<Holder<SoundEvent>> step = state.getSounds(level).stepSound();
		step.ifPresent(sound -> playFactor(level, stoodOn, (lvl, p, f) -> {
			float pitch = 0.9f + lvl.getRandom().nextFloat() * 0.2f;
			lvl.playSound(null, p.getX() + 0.5, p.getY() + 1.0, p.getZ() + 0.5,
					sound.value(), SoundSource.PLAYERS, STEP_VOLUME * f, pitch);
		}));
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
		playFactor(level, pos, (lvl, p, f) -> lvl.playSound(null, p.getX() + 0.5, p.getY() + 0.5, p.getZ() + 0.5,
				sound.value(), SoundSource.PLAYERS, volume * f, pitch));
	}

	/**
	 * Playback volume resolution (§9 occlusion), shared by all entry points:
	 * empty = don't play, otherwise a multiplier (1.0 clear, muffled when
	 * wall-blocked). Vanilla's own distance attenuation does the rest —
	 * a clear-line-of-sight scene plays at ANY distance, which is the whole
	 * point of distant footsteps; only wall-blocked audio is cut far away.
	 */
	private static void playFactor(ServerLevel level, BlockPos pos,
			TriConsumer<ServerLevel, BlockPos, Float> play) {
		Optional<Float> factor = playbackFactorForNearestPlayer(level, pos);
		factor.ifPresent(f -> play.accept(level, pos, f));
	}

	@FunctionalInterface
	private interface TriConsumer<A, B, C> {
		void accept(A a, B b, C c);
	}

	/**
	 * Occlusion (§9): a line-of-sight clip from the nearest listener's eyes
	 * to the sound origin. In the open the sound plays untouched; behind
	 * walls it is muffled near by and cut entirely far away — sounds never
	 * simply punch through terrain.
	 */
	public static Optional<Float> playbackFactorForNearestPlayer(ServerLevel level, BlockPos pos) {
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
		if (listener == null) {
			return Optional.empty();
		}
		Vec3 eye = listener.getEyePosition();
		HitResult hit = level.clip(new ClipContext(eye, target,
				ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, listener));
		if (hit.getType() == HitResult.Type.MISS) {
			return Optional.of(1.0f); // Clear line of hearing: play as-is.
		}
		double blocked = hit.getLocation().distanceToSqr(target);
		// A hit a half-block from the origin is the origin's own block.
		if (blocked <= 0.25) {
			return Optional.of(1.0f);
		}
		if (best > OCCLUDED_CUT_RANGE_SQ) {
			return Optional.empty(); // Wall-blocked and far: silence.
		}
		return Optional.of(OCCLUDED_VOLUME_FACTOR);
	}
}
