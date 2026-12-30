package com.example.unseenplayer.config;

import java.util.Properties;

/**
 * The mod's configuration surface (design doc §12).
 *
 * Plain Java properties in {@code config/theunseenplayer.properties}: no
 * third-party config library, no GUI requirement. Every category can be
 * turned off, intensity scales how often anything happens, and the personal
 * area radius is the §2 "presence is never visible" guarantee in blocks.
 * Defaults are written to disk on first launch so players can edit them.
 */
public final class ModConfig {
	/** 0 = rare and quiet, 50 = designed balance, 100 = noticeably active. */
	public int intensity = 50;

	// Event categories (§12). Disabling a category makes that activity
	// simply never happen — the presence never compensates elsewhere.
	public boolean ordinaryEvents = true; // doors, torches, mined spots, crops, traces
	public boolean storageEvents = true; // altered chest contents
	public boolean constructionEvents = true; // small cairns
	public boolean miningEvents = true; // capped shaft stubs
	public boolean animalEvents = true; // vanished animals

	public boolean audio = true; // simulated positional sounds (§9)
	public boolean offlineSimulation = true; // elapsed-time catch-up (§11)
	public boolean travel = true; // abstract journeys (§7)
	public boolean dimensionActivity = true; // rare nether crossings (§7)

	// Direct play (§23, philosophy revision 2026-12-21).
	public boolean playWithPlayer = true; // reactive interactions and messing pranks
	public boolean playTraps = true; // §23 terrain traps; requires playWithPlayer

	// The Stalker's Path (§24, owner amendment 2026-12-21).
	public boolean stalkerEnabled = true; // the stalker and its dark trail
	public boolean stalkerLethal = true; // lethal contact; requires stalkerEnabled

	/**
	 * The presence never acts inside this radius of any player (§2).
	 * Raising it is always safe; lowering it below 64 risks visibility.
	 */
	public int personalAreaDistance = 64;

	/** §13 diagnostics: detailed decision logging, never player-facing. */
	public boolean debugMode = false;

	public static ModConfig fromProperties(Properties p) {
		ModConfig c = new ModConfig();
		c.intensity = clamp(getInt(p, "intensity", c.intensity), 0, 100);
		c.ordinaryEvents = getBool(p, "ordinaryEvents", c.ordinaryEvents);
		c.storageEvents = getBool(p, "storageEvents", c.storageEvents);
		c.constructionEvents = getBool(p, "constructionEvents", c.constructionEvents);
		c.miningEvents = getBool(p, "miningEvents", c.miningEvents);
		c.animalEvents = getBool(p, "animalEvents", c.animalEvents);
		c.audio = getBool(p, "audio", c.audio);
		c.offlineSimulation = getBool(p, "offlineSimulation", c.offlineSimulation);
		c.travel = getBool(p, "travel", c.travel);
		c.dimensionActivity = getBool(p, "dimensionActivity", c.dimensionActivity);
		c.playWithPlayer = getBool(p, "playWithPlayer", c.playWithPlayer);
		c.playTraps = getBool(p, "playTraps", c.playTraps);
		c.stalkerEnabled = getBool(p, "stalkerEnabled", c.stalkerEnabled);
		c.stalkerLethal = getBool(p, "stalkerLethal", c.stalkerLethal);
		c.personalAreaDistance = clamp(getInt(p, "personalAreaDistance", c.personalAreaDistance), 32, 512);
		c.debugMode = getBool(p, "debugMode", c.debugMode);
		return c;
	}

	public Properties toProperties() {
		Properties p = new Properties();
		p.setProperty("intensity", Integer.toString(intensity));
		p.setProperty("ordinaryEvents", Boolean.toString(ordinaryEvents));
		p.setProperty("storageEvents", Boolean.toString(storageEvents));
		p.setProperty("constructionEvents", Boolean.toString(constructionEvents));
		p.setProperty("miningEvents", Boolean.toString(miningEvents));
		p.setProperty("animalEvents", Boolean.toString(animalEvents));
		p.setProperty("audio", Boolean.toString(audio));
		p.setProperty("offlineSimulation", Boolean.toString(offlineSimulation));
		p.setProperty("travel", Boolean.toString(travel));
		p.setProperty("dimensionActivity", Boolean.toString(dimensionActivity));
		p.setProperty("playWithPlayer", Boolean.toString(playWithPlayer));
		p.setProperty("playTraps", Boolean.toString(playTraps));
		p.setProperty("stalkerEnabled", Boolean.toString(stalkerEnabled));
		p.setProperty("stalkerLethal", Boolean.toString(stalkerLethal));
		p.setProperty("personalAreaDistance", Integer.toString(personalAreaDistance));
		p.setProperty("debugMode", Boolean.toString(debugMode));
		return p;
	}

	/**
	 * Gap multiplier from intensity (post-playtest curve): 0 → 1.6x longer
	 * quiet periods, 50 → 1.0x, 100 → 0.35x — the top of the slider is
	 * deliberately far more active than the designed balance, so maxing it
	 * out is *very* noticeable. Below 25 activity is rare and sparse.
	 */
	public double gapFactor() {
		double t = intensity / 100.0;
		return 1.6 - 1.25 * Math.pow(t, 1.35);
	}

	/**
	 * Cluster chance from intensity (§16 tension curve): at the designed
	 * balance follow-ups are uncommon; at 100 nearly every trace arrives
	 * with followers. Used by EventEngine and AudioDirector.
	 */
	public double clusterChance() {
		return 0.12 + 0.55 * (intensity / 100.0);
	}

	/** Max follow-up length of a cluster, also scaled by intensity (§16). */
	public int clusterMaxLength() {
		return intensity < 25 ? 1 : 2 + (intensity * 2) / 100; // 2..4
	}

	private static int getInt(Properties p, String key, int fallback) {
		try {
			return Integer.parseInt(p.getProperty(key, Integer.toString(fallback)).trim());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	private static boolean getBool(Properties p, String key, boolean fallback) {
		String v = p.getProperty(key);
		return v == null ? fallback : Boolean.parseBoolean(v.trim());
	}

	private static int clamp(int v, int min, int max) {
		return Math.max(min, Math.min(max, v));
	}
}
