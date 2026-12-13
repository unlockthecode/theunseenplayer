package com.example.unseenplayer.debug;

import com.example.unseenplayer.TheUnseenPlayer;
import com.example.unseenplayer.config.ConfigManager;
import com.example.unseenplayer.memory.MemoryManager;
import com.example.unseenplayer.simulation.OfflineSimulator;
import com.example.unseenplayer.travel.TravelSimulator;

import net.minecraft.server.MinecraftServer;

/**
 * End-of-session simulation report (§13).
 *
 * On server stop, when {@code debugMode=true}, dumps the presence's full
 * internal state: travel, memory, abstract inventory, projects, and the
 * effective configuration. Written to the log only — never shown in-game,
 * never a detection mechanic (§2).
 */
public final class SimulationDiagnostics {
	private SimulationDiagnostics() {
	}

	public static void report(MinecraftServer server) {
		if (!DebugLogger.enabled()) {
			return;
		}
		var memory = MemoryManager.current();
		var travel = TravelSimulator.state();
		StringBuilder sb = new StringBuilder("\n[TUP Debug] ---- simulation report (§13) ----\n");
		sb.append("config: intensity=").append(ConfigManager.get().intensity)
				.append(" debugMode=true\n");
		sb.append("travel: dim=").append(travel.simulatedDimension())
				.append(" pos=(").append(travel.simulatedPos().toShortString()).append(")")
				.append(" traveling=").append(travel.isTraveling(System.currentTimeMillis())).append('\n');
		sb.append("offline: ").append(OfflineSimulator.describe()).append('\n');
		if (memory.isPresent()) {
			var m = memory.get();
			sb.append("known locations: ").append(m.knownLocations().size()).append('\n');
			sb.append("projects: ").append(m.projects().size())
					.append(" (active: ").append(MemoryManager.activeProject().isPresent()).append(")\n");
			sb.append("inventory: ").append(m.inventory()).append('\n');
			sb.append("tendencies: ").append(m.tendencies()).append('\n');
		} else {
			sb.append("memory: empty\n");
		}
		sb.append("---- end report ----");
		TheUnseenPlayer.LOGGER.info(sb.toString());
	}
}
