package com.example.unseenplayer;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;

import net.minecraft.resources.Identifier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.example.unseenplayer.event.EventEngine;
import com.example.unseenplayer.event.EventTypeRegistry;
import com.example.unseenplayer.event.types.AlteredChestEvent;
import com.example.unseenplayer.event.types.DoorEvent;
import com.example.unseenplayer.event.types.BlockPropertyToggleEvent;
import com.example.unseenplayer.event.types.ExtinguishedFireEvent;
import com.example.unseenplayer.event.types.HarvestedCropEvent;
import com.example.unseenplayer.event.types.MinedSpotEvent;
import com.example.unseenplayer.event.types.MissingWaterSourceEvent;
import com.example.unseenplayer.event.types.ShaftStubEvent;
import com.example.unseenplayer.event.types.SmallCairnEvent;
import com.example.unseenplayer.event.types.SnowFootprintsEvent;
import com.example.unseenplayer.event.types.VanishedAnimalEvent;
import com.example.unseenplayer.event.types.MissingTorchEvent;
import com.example.unseenplayer.memory.MemoryManager;
import com.example.unseenplayer.audio.AudioDirector;
import com.example.unseenplayer.play.PlayDirector;
import com.example.unseenplayer.play.StalkerDirector;
import com.example.unseenplayer.config.ConfigManager;
import com.example.unseenplayer.debug.SimulationDiagnostics;
import com.example.unseenplayer.simulation.OfflineSimulator;
import com.example.unseenplayer.state.PersistentStateManager;

/**
 * The Unseen Player — main (server/common) entrypoint.
 *
 * A subtle psychological horror mod that simulates another player secretly
 * surviving in the world. The presence is never visible; it is suggested only
 * through environmental changes, believable sounds, and unexplained activity.
 *
 * Design specification: THE_UNSEEN_PLAYER_DESIGN.md
 */
public class TheUnseenPlayer implements ModInitializer {
	public static final String MOD_ID = "theunseenplayer";

	// This logger is used to write text to the console and the log file.
	// It is considered best practice to use your mod id as the logger's name.
	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		// Persistent world state lifecycle (Phase 1), then the event engine
		// on top of it (Phase 2). Simulation systems are added phase by
		// phase — see THE_UNSEEN_PLAYER_DESIGN.md section 18.
		// Config first (§12): every later initializer reads it.
		ServerLifecycleEvents.SERVER_STARTING.register(server -> ConfigManager.load());
		ServerLifecycleEvents.SERVER_STARTED.register(PersistentStateManager::onServerStarted);
		// Memory loads after state (it seeds tendencies from the world id) and
		// before the engine (which consults it). Phase 4.
		ServerLifecycleEvents.SERVER_STARTED.register(MemoryManager::onServerStarted);
		// Offline simulation consumes elapsed real time after memory loads
		// and before the engine schedules anything (§11). Phase 5.
		ServerLifecycleEvents.SERVER_STARTED.register(OfflineSimulator::onServerStarted);
		ServerLifecycleEvents.SERVER_STARTED.register(EventEngine::initialize);
		// Audio director: positional, occluded, silent most of the time (§9).
		ServerLifecycleEvents.SERVER_STARTED.register(AudioDirector::initialize);
		// Direct play: interaction, messing, damage-budgeted terrain traps (§23).
		// Registers after AudioDirector because its reactions reuse it.
		ServerLifecycleEvents.SERVER_STARTED.register(PlayDirector::initialize);
		// The Stalker's Path: immortal unseen entity pacing behind player (§24).
		// Registers after PlayDirector; shares its guards and unobservedSpot.
		ServerLifecycleEvents.SERVER_STARTED.register(StalkerDirector::initialize);
		ServerLifecycleEvents.SERVER_STOPPING.register(PersistentStateManager::onServerStopping);
		ServerLifecycleEvents.SERVER_STOPPING.register(MemoryManager::onServerStopping);
		// §13 diagnostics, only when debugMode=true (log-only, never a
		// detection mechanic).
		ServerLifecycleEvents.SERVER_STOPPING.register(SimulationDiagnostics::report);
		// §13 debug/trigger commands (op-only, always explicit): /unseen
		// status | scene | event | sequence | silence | intensity | debug.
		CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
				com.example.unseenplayer.debug.DebugCommands.register(dispatcher));

		// Phase 3 event types: small, believable traces of habitation (§5).
		EventTypeRegistry.register(DoorEvent.TYPE);
		EventTypeRegistry.register(AlteredChestEvent.TYPE);
		EventTypeRegistry.register(MissingTorchEvent.TYPE);
		EventTypeRegistry.register(MinedSpotEvent.TYPE);
		// Phase 6: expanded event vocabulary (§8) + traces (§5).
		EventTypeRegistry.register(BlockPropertyToggleEvent.TYPE);
		EventTypeRegistry.register(HarvestedCropEvent.TYPE);
		EventTypeRegistry.register(ExtinguishedFireEvent.TYPE);
		EventTypeRegistry.register(SnowFootprintsEvent.TYPE);
		EventTypeRegistry.register(VanishedAnimalEvent.TYPE);
		EventTypeRegistry.register(SmallCairnEvent.TYPE);
		EventTypeRegistry.register(ShaftStubEvent.TYPE);
		EventTypeRegistry.register(MissingWaterSourceEvent.TYPE);
		LOGGER.info("[The Unseen Player] initialized");
	}

	public static Identifier id(String path) {
		return Identifier.fromNamespaceAndPath(MOD_ID, path);
	}
}
