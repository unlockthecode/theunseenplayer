package com.example.unseenplayer.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import com.example.unseenplayer.config.ConfigManager;
import com.example.unseenplayer.config.ModConfig;

/**
 * In-game configuration screen (§12), reachable through ModMenu's
 * "Configure" button, the "\\" keybind, or programmatically. Options are
 * split into three category tabs so every page is one full-width column
 * that fits even at the smallest GUI height — a single cramped grid of
 * twelve widgets does not.
 *
 * Edits a working copy and only commits on "Done" — pressing Escape
 * discards. Committing writes the properties file and updates the live
 * config, so changes take effect immediately (the next gap the engine
 * schedules uses the new values).
 *
 * Built on vanilla widgets only — no third-party config library — keeping
 * the zero-dependency, version-portable shape of the mod.
 */
public final class ConfigScreen extends Screen {
	private static final int FIELD_WIDTH = 310;
	private static final int FIELD_HEIGHT = 20;
	private static final int AREA_MIN = 32;
	private static final int AREA_MAX = 512;

	private static final String[] CATEGORIES = {"Events", "World & Time", "Audio & Debug"};

	private enum Page { EVENTS, WORLD, AUDIO_DEBUG }

	private final Screen parent;
	private final ModConfig working;
	private Page page = Page.EVENTS;

	public ConfigScreen(Screen parent) {
		super(Component.literal("The Unseen Player — Configuration"));
		this.parent = parent;
		// Work on a copy: Done commits, Escape discards (§20: a half-applied
		// config must never end up on disk or in memory).
		ModConfig live = ConfigManager.get();
		this.working = new ModConfig();
		this.working.intensity = live.intensity;
		this.working.ordinaryEvents = live.ordinaryEvents;
		this.working.storageEvents = live.storageEvents;
		this.working.constructionEvents = live.constructionEvents;
		this.working.miningEvents = live.miningEvents;
		this.working.animalEvents = live.animalEvents;
		this.working.audio = live.audio;
		this.working.offlineSimulation = live.offlineSimulation;
		this.working.travel = live.travel;
		this.working.dimensionActivity = live.dimensionActivity;
		this.working.personalAreaDistance = live.personalAreaDistance;
		this.working.debugMode = live.debugMode;
	}

	@Override
	protected void init() {
		// Category tabs across the top; the active tab is drawn disabled with
		// a "> " marker (vanilla-style, no custom widget needed).
		int tabWidth = 105;
		int gap = 4;
		int totalWidth = CATEGORIES.length * tabWidth + (CATEGORIES.length - 1) * gap;
		int tabX = this.width / 2 - totalWidth / 2;
		Page[] pages = Page.values();
		for (int i = 0; i < CATEGORIES.length; i++) {
			Page target = pages[i];
			Button tab = Button.builder(Component.literal((page == target ? "> " : "") + CATEGORIES[i]),
					b -> {
						page = target;
						rebuildWidgets();
					}).bounds(tabX + i * (tabWidth + gap), 28, tabWidth, 20).build();
			tab.active = page != target;
			addRenderableWidget(tab);
		}

		int topY = 56;
		// Row step shrinks if the window is short so the page always fits.
		int rows = rowCount(page);
		int bottomReserve = 56;
		int rowStep = Math.min(26, Math.max(22, (this.height - topY - bottomReserve) / rows));

		int x = this.width / 2 - FIELD_WIDTH / 2;
		int row = topY;
		switch (page) {
			case EVENTS -> {
				addRenderableWidget(intensitySlider(x, row));
				row += rowStep;
				addToggle(x, row, "Ordinary events (doors, torches, crops…)", working.ordinaryEvents, v -> working.ordinaryEvents = v);
				row += rowStep;
				addToggle(x, row, "Storage events (altered chest contents)", working.storageEvents, v -> working.storageEvents = v);
				row += rowStep;
				addToggle(x, row, "Construction events (small cairns)", working.constructionEvents, v -> working.constructionEvents = v);
				row += rowStep;
				addToggle(x, row, "Mining events (capped shaft stubs)", working.miningEvents, v -> working.miningEvents = v);
				row += rowStep;
				addToggle(x, row, "Animal events (vanished animals)", working.animalEvents, v -> working.animalEvents = v);
			}
			case WORLD -> {
				addRenderableWidget(areaSlider(x, row));
				row += rowStep;
				addToggle(x, row, "Offline simulation (time-catch-up)", working.offlineSimulation, v -> working.offlineSimulation = v);
				row += rowStep;
				addToggle(x, row, "Travel (abstract journeys)", working.travel, v -> working.travel = v);
				row += rowStep;
				addToggle(x, row, "Dimension activity (rare nether crossings)", working.dimensionActivity, v -> working.dimensionActivity = v);
			}
			case AUDIO_DEBUG -> {
				addToggle(x, row, "Audio (simulated positional sounds)", working.audio, v -> working.audio = v);
				row += rowStep;
				addToggle(x, row, "Debug mode (decision logs + §13 report)", working.debugMode, v -> working.debugMode = v);
			}
		}

		addRenderableWidget(Button.builder(Component.literal("Done"), b -> {
			commit();
			Minecraft.getInstance().setScreenAndShow(this.parent);
		}).bounds(this.width / 2 - 100, this.height - 28, 200, 20).build());
	}

	private static int rowCount(Page page) {
		return switch (page) {
			case EVENTS -> 6;
			case WORLD -> 4;
			case AUDIO_DEBUG -> 2;
		};
	}

	private AbstractSliderButton intensitySlider(int x, int y) {
		int start = this.working.intensity;
		AbstractSliderButton slider = new AbstractSliderButton(x, y, FIELD_WIDTH, FIELD_HEIGHT,
				intensityLabel(start), start / 100.0) {
			@Override
			protected void updateMessage() {
				setMessage(intensityLabel((int) Math.round(this.value * 100)));
			}

			@Override
			protected void applyValue() {
				working.intensity = (int) Math.round(this.value * 100);
			}
		};
		return slider;
	}

	private static Component intensityLabel(int value) {
		return Component.literal("Intensity: " + value + "  (0 = quiet, 100 = active)");
	}

	private AbstractSliderButton areaSlider(int x, int y) {
		int start = this.working.personalAreaDistance;
		double normalized = (start - AREA_MIN) / (double) (AREA_MAX - AREA_MIN);
		AbstractSliderButton slider = new AbstractSliderButton(x, y, FIELD_WIDTH, FIELD_HEIGHT,
				areaLabel(start), normalized) {
			@Override
			protected void updateMessage() {
				setMessage(areaLabel(AREA_MIN + (int) Math.round(this.value * (AREA_MAX - AREA_MIN))));
			}

			@Override
			protected void applyValue() {
				working.personalAreaDistance = AREA_MIN + (int) Math.round(this.value * (AREA_MAX - AREA_MIN));
			}
		};
		return slider;
	}

	private static Component areaLabel(int value) {
		return Component.literal("Personal area: " + value + " blocks (min 32)");
	}

	private void addToggle(int x, int y, String label, boolean current, java.util.function.Consumer<Boolean> setter) {
		addRenderableWidget(CycleButton.onOffBuilder(current)
				.create(x, y, FIELD_WIDTH, FIELD_HEIGHT, Component.literal(label),
						(button, value) -> setter.accept(value)));
	}

	private void commit() {
		ModConfig live = ConfigManager.get();
		live.intensity = working.intensity;
		live.ordinaryEvents = working.ordinaryEvents;
		live.storageEvents = working.storageEvents;
		live.constructionEvents = working.constructionEvents;
		live.miningEvents = working.miningEvents;
		live.animalEvents = working.animalEvents;
		live.audio = working.audio;
		live.offlineSimulation = working.offlineSimulation;
		live.travel = working.travel;
		live.dimensionActivity = working.dimensionActivity;
		live.personalAreaDistance = working.personalAreaDistance;
		live.debugMode = working.debugMode;
		ConfigManager.save();
	}

	@Override
	public void onClose() {
		// Escape discards the working copy and returns to the previous screen.
		Minecraft.getInstance().setScreenAndShow(this.parent);
	}

	@Override
	public void extractRenderState(GuiGraphicsExtractor graphics) {
		super.extractRenderState(graphics);
		graphics.centeredText(this.font, this.title, this.width / 2, 15, 0xFFFFFF);
		graphics.centeredText(this.font,
				Component.literal("Done saves the file · Escape cancels"),
				this.width / 2, this.height - 42, 0xA0A0A0);
	}
}
