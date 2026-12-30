package com.example.unseenplayer.debug;

import java.util.List;
import java.util.Locale;
import java.util.concurrent.ThreadLocalRandom;

import com.mojang.brigadier.CommandDispatcher;

import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.suggestions.SuggestLiteralString;

import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionCheck;
import net.minecraft.server.permissions.PermissionLevel;

import com.example.unseenplayer.audio.AudioDirector;
import com.example.unseenplayer.play.PlayDirector;
import com.example.unseenplayer.play.StalkerDirector;
import com.example.unseenplayer.config.ConfigManager;
import com.example.unseenplayer.event.EventEngine;
import com.example.unseenplayer.event.EventTypeRegistry;
import com.example.unseenplayer.memory.MemoryManager;
import com.example.unseenplayer.play.PlayDirector;

/**
 * §13 debug/trigger commands: an explicit, operator-only diagnostics
 * surface for playtesting, tuning, and demo recordings.
 *
 * {@code /unseen status} reads the schedulers, {@code /unseen scene} and
 * {@code /unseen event} trigger activity on demand, {@code /unseen
 * sequence} runs a scripted ~1-minute scare for footage, and
 * {@code /unseen intensity|debug} change the config live. Unlike the game
 * itself these commands ARE player-facing — that is their purpose — but
 * they require operator permission and never fire on their own, so normal
 * play gains no detection or investigation mechanic (§2).
 */
public final class DebugCommands {
	private static final List<String> SCENE_KINDS = List.of(
			"footsteps", "mining", "placement", "door", "chest", "torch", "grunt");

	private DebugCommands() {
	}

	public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
		dispatcher.register(Commands.literal("unseen")
				.requires(Commands.hasPermission(new PermissionCheck.Require(
						new Permission.HasCommandLevel(PermissionLevel.GAMEMASTERS))))
				.then(Commands.literal("status")
						.executes(ctx -> status(ctx.getSource())))
				.then(Commands.literal("scene")
						.executes(ctx -> scene(ctx.getSource(), null))
						.then(Commands.argument("kind", IdentifierArgument.id())
									.suggests(SuggestLiteralString.suggestLiteral(
											SCENE_KINDS.toArray(String[]::new)))
									.executes(ctx -> scene(ctx.getSource(),
											IdentifierArgument.getId(ctx, "kind").getPath()))))
				.then(Commands.literal("event")
						.executes(ctx -> eventNow(ctx.getSource(), null))
						.then(Commands.argument("type", IdentifierArgument.id())
									.suggests(SuggestLiteralString.suggestLiteral(EventTypeRegistry.all().stream()
											.map(t -> t.id().getPath()).toArray(String[]::new)))
									.executes(ctx -> eventNow(ctx.getSource(),
											IdentifierArgument.getId(ctx, "type").getPath()))))
				.then(Commands.literal("sequence")
						.executes(ctx -> sequence(ctx.getSource())))
				.then(Commands.literal("play")
						.executes(ctx -> play(ctx.getSource(), null))
						.then(Commands.argument("kind", IdentifierArgument.id())
								.suggests(SuggestLiteralString.suggestLiteral(
										"interact", "mess", "trap"))
								.executes(ctx -> play(ctx.getSource(),
										IdentifierArgument.getId(ctx, "kind").getPath()))))
				.then(Commands.literal("stalker")
						.executes(ctx -> stalker(ctx.getSource(), null))
						.then(Commands.argument("sub", IdentifierArgument.id())
								.suggests(SuggestLiteralString.suggestLiteral(
										"status", "clear", "reset", "force"))
								.executes(ctx -> stalker(ctx.getSource(),
										IdentifierArgument.getId(ctx, "sub").getPath()))))
				.then(Commands.literal("silence")
						.executes(ctx -> silence(ctx.getSource())))
				.then(Commands.literal("intensity")
						.then(Commands.argument("value", IntegerArgument.integer(0, 100))
									.executes(ctx -> intensity(ctx.getSource(),
											IntegerArgument.getInteger(ctx, "value")))))
				.then(Commands.literal("debug")
						.then(Commands.literal("on")
								.executes(ctx -> debug(ctx.getSource(), true)))
						.then(Commands.literal("off")
								.executes(ctx -> debug(ctx.getSource(), false)))));
	}

	private static int status(CommandSourceStack source) {
		ServerLevel level = source.getLevel();
		var cfg = ConfigManager.get();
		var memory = MemoryManager.current();
		source.sendSuccess(() -> Component.literal(
				"[TUP] config: intensity " + cfg.intensity
						+ " (gap x" + String.format(Locale.ROOT, "%.2f", cfg.gapFactor())
						+ ", clusters " + String.format(Locale.ROOT, "%.0f", cfg.clusterChance() * 100) + "%"
						+ ", max chain " + cfg.clusterMaxLength()
						+ "), personal area " + Math.max(64, cfg.personalAreaDistance)
						+ " blocks, debug " + cfg.debugMode), false);
		source.sendSuccess(() -> Component.literal(
				"[TUP] audio: " + AudioDirector.statusLine(level)), false);
		source.sendSuccess(() -> Component.literal(
				"[TUP] play (§23): " + PlayDirector.statusLine(level)), false);
		source.sendSuccess(() -> Component.literal(
				"[TUP] stalker (§24): " + StalkerDirector.statusLine(level)), false);
		source.sendSuccess(() -> Component.literal(
				"[TUP] events: " + EventEngine.statusLine(level)), false);
		source.sendSuccess(() -> Component.literal(
				"[TUP] memory: " + memory.map(m -> m.knownLocations().size()).orElse(0)
						+ " known location(s)"), false);
		return 1;
	}

	private static int scene(CommandSourceStack source, String kind) {
		String chosen = kind == null
				? SCENE_KINDS.get(ThreadLocalRandom.current().nextInt(SCENE_KINDS.size()))
				: kind.toLowerCase(Locale.ROOT);
		if (!SCENE_KINDS.contains(chosen)) {
			source.sendFailure(Component.literal(
					"[TUP] unknown scene kind '" + chosen + "' — use one of " + SCENE_KINDS));
			return 0;
		}
		if (AudioDirector.triggerScene(source.getLevel(), chosen)) {
			source.sendSuccess(() -> Component.literal(
					"[TUP] '" + chosen + "' scene triggered — check [TUP Debug] in logs/latest.log for where"), false);
			return 1;
		}
		source.sendFailure(Component.literal(
				"[TUP] no scene placed (audio disabled in config, or no valid origin nearby)"));
		return 0;
	}

	private static int eventNow(CommandSourceStack source, String type) {
		if (EventEngine.triggerEvent(source.getLevel(), type)) {
			source.sendSuccess(() -> Component.literal(
					"[TUP] event committed — a trace now exists in the world (log has the coordinates)"), false);
			return 1;
		}
		source.sendFailure(Component.literal(
				"[TUP] event failed validation — reason is in the [TUP Debug] lines of logs/latest.log"));
		return 0;
	}

	private static int sequence(CommandSourceStack source) {
		if (AudioDirector.queueSequence(source.getLevel())) {
			source.sendSuccess(() -> Component.literal(
					"[TUP] scare sequence started: footsteps approach, then a mining burst, a chest, "
							+ "a world trace, and a stumble — spread over ~1-2 minutes"), false);
			return 1;
		}
		source.sendFailure(Component.literal("[TUP] could not start the sequence (audio disabled in config)"));
		return 0;
	}

	private static int play(CommandSourceStack source, String kind) {
		String chosen = kind == null ? "mess" : kind.toLowerCase(Locale.ROOT);
		ServerLevel level = source.getLevel();
		net.minecraft.server.level.ServerPlayer target = source.getPlayer();
		if (target == null) {
			source.sendFailure(Component.literal(
					"[TUP] /unseen play needs a player executor (run it in game, not from the console)"));
			return 0;
		}
		if (PlayDirector.triggerPlay(level, target, chosen)) {
			source.sendSuccess(() -> Component.literal(
					"[TUP] '" + chosen + "' play act scheduled — safety checks still apply, so a trap"
							+ " may be skipped; decisions appear as [TUP Debug] lines in logs/latest.log"), false);
			return 1;
		}
		source.sendFailure(Component.literal(
				"[TUP] play act refused (playWithPlayer off, unknown kind, or a §23 safety check failed)"
						+ " — see [TUP Debug] lines in logs/latest.log"));
		return 0;
	}

	private static int silence(CommandSourceStack source) {
		ServerLevel level = source.getLevel();
		AudioDirector.silence(level);
		EventEngine.silence(level);
		PlayDirector.silence(level);
		StalkerDirector.silence();
		source.sendSuccess(() -> Component.literal(
				"[TUP] all scheduled activity cleared; the presence is quiet again"), false);
		return 1;
	}

	private static int intensity(CommandSourceStack source, int value) {
		ConfigManager.get().intensity = value;
		ConfigManager.save();
		final int v = value;
		source.sendSuccess(() -> Component.literal(
				"[TUP] intensity set to " + v + " and saved — takes effect immediately"), false);
		return 1;
	}

	private static int debug(CommandSourceStack source, boolean on) {
		ConfigManager.get().debugMode = on;
		ConfigManager.save();
		source.sendSuccess(() -> Component.literal(
				"[TUP] debug logging " + (on ? "enabled" : "disabled")
						+ " — decisions will appear as [TUP Debug] lines in logs/latest.log"), false);
		return 1;
	}

	private static int stalker(CommandSourceStack source, String sub) {
		ServerLevel level = source.getLevel();
		net.minecraft.server.level.ServerPlayer target = source.getPlayer();
		if (target == null) {
			source.sendFailure(Component.literal(
					"[TUP] /unseen stalker needs a player executor (run it in game, not from the console)"));
			return 0;
		}
		if (!ConfigManager.get().stalkerEnabled) {
			source.sendFailure(Component.literal("[TUP] stalker disabled in config (stalkerEnabled=false)"));
			return 0;
		}
		String chosen = sub == null ? "status" : sub.toLowerCase(Locale.ROOT);
		if (StalkerDirector.triggerStalker(level, target, chosen)) {
			source.sendSuccess(() -> Component.literal(
					"[TUP] stalker '" + chosen + "' executed — see [TUP Debug] in logs/latest.log"), false);
			return 1;
		}
		source.sendFailure(Component.literal(
				"[TUP] stalker '" + chosen + "' failed or unknown — use status|clear|reset|force"));
		return 0;
	}
}
