/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings.preference;

import android.app.Activity;
import android.content.Context;
import android.preference.Preference;
import android.preference.PreferenceScreen;

import app.morphe.extension.shared.settings.BooleanSetting;
import app.morphe.extension.tiktok.camera.CameraButton;
import app.morphe.extension.tiktok.camera.CameraQuality;
import app.morphe.extension.tiktok.inbox.AutoStreak;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;
import app.morphe.extension.tiktok.settings.SettingsStatus;
import app.morphe.extension.tiktok.settings.preference.SettingsMenuPreference.Icon;
import app.morphe.extension.tiktok.settings.preference.TikTokPreferenceFragment.Section;

import java.util.ArrayList;
import java.util.List;

/**
 * The first page as a short list: what most people change, each row with a line saying what it
 * does, and one row that leads to every other switch. The full pages are one tap away and nothing
 * is switched by picking either view.
 */
@SuppressWarnings("deprecation")
final class SettingsSimpleView {
    static final String ALL_KEY = "simple_all_settings";
    static final String SHORT_KEY = "action_short_list";
    /** After the search and the results' place, before the categories the full view shows. */
    private static final int FIRST = 9_800;

    private final TikTokPreferenceFragment fragment;
    private final Context context;
    private final List<Preference> rows = new ArrayList<>();
    /** The way back, on the full page beside the other view switches. */
    private final SettingsMenuPreference shortList;
    private int order = FIRST;
    private boolean placed;

    /** Whether the first page is the short list. The one long list is a view of its own. */
    static boolean shown() {
        return Settings.SETTINGS_SIMPLE.savedValue() && !SettingsHomePage.settingsAsList();
    }

    SettingsSimpleView(TikTokPreferenceFragment fragment, PreferenceScreen screen) {
        this.fragment = fragment;
        context = fragment.getActivity();

        if (SettingsStatus.autoStreakEnabled) {
            group("Streaks");
            opens("simple_streak", "Keep a streak going", Icon.STREAK, CategoryTiles.ORANGE,
                    Section.STREAK, Settings.AUTO_STREAK.key).setStatus(() -> streakLine(context));
        }
        if (SettingsStatus.cameraQualityEnabled || SettingsStatus.hdUploadEnabled) {
            group("Filming and posting");
        }
        if (SettingsStatus.cameraQualityEnabled) {
            SettingsMenuPreference quality = row("simple_quality", "Recording quality", Icon.PLAYBACK,
                    CategoryTiles.PINK, tapped -> {
                        Activity activity = fragment.getActivity();
                        if (activity != null) CameraButton.ask(activity, fragment::refreshShownRows);
                        return true;
                    });
            quality.setStatus(() -> CameraQuality.line(context));
        }
        if (SettingsStatus.hdUploadEnabled) {
            flips("Post without extra compression", "Your video goes out as you filmed it",
                    Icon.SHARE, CategoryTiles.PINK, Settings.UPLOAD_FULL_QUALITY);
        }
        if (SettingsStatus.downloadEnabled) {
            group("Saving");
            flips("Save without the watermark", "No TikTok logo on videos you save",
                    Icon.DOWNLOADS, CategoryTiles.GREEN, Settings.REMOVE_DOWNLOAD_WATERMARK);
        }
        if (SettingsStatus.downloadEnabled && SettingsStatus.advancedDownloadsEnabled) {
            flips("Ask for the quality on each save", "Pick a size each time you tap Download",
                    Icon.DOWNLOADS, CategoryTiles.GREEN, Settings.DOWNLOAD_ASK_QUALITY);
        }
        if (SettingsStatus.feedFilterEnabled) {
            group("Feed");
            flips("Remove feed ads", "No sponsored videos between the others",
                    Icon.FILTER, CategoryTiles.CYAN, Settings.REMOVE_ADS);
            flips("Hide LIVE videos", "No live broadcasts between the videos",
                    Icon.FILTER, CategoryTiles.CYAN, Settings.HIDE_LIVE);
        }
        if (SettingsStatus.followStatusEnabled) {
            flips("Show follow status", "A profile says whether it follows you",
                    Icon.BEHAVIOR, CategoryTiles.CYAN, Settings.SHOW_FOLLOW_STATUS);
        }
        if (SettingsStatus.disableTelemetryEnabled) {
            group("Privacy");
            flips("Block usage reports", "TikTok isn't told what you tap in the app",
                    Icon.PRIVACY, CategoryTiles.INDIGO, Settings.DISABLE_ANALYTICS);
        }
        group("Look");
        row("simple_look", "Colors and language", Icon.PALETTE, CategoryTiles.PURPLE, tapped -> {
            fragment.selectSection(Section.LOOK);
            return true;
        }).setStatus(() -> L10n.t(context, "Theme, accent color and language"));
        row("simple_channel", "Telegram channel", Icon.NEWS, CategoryTiles.CYAN, tapped -> {
            LuxChannel.ask(fragment.getActivity());
            return true;
        }).setStatus(() -> L10n.t(context, "New versions, and a link for your friends"));
        row(ALL_KEY, "All settings", Icon.LIST, CategoryTiles.GREY, tapped -> {
            show(false);
            return true;
        }).setStatus(() -> L10n.t(context, "Everything else, sorted by topic"));

        shortList = new SettingsMenuPreference(context, "Show the short list", "", Icon.LIST, tapped -> {
            show(true);
            return true;
        });
        shortList.setKey(SHORT_KEY);
        shortList.setCompact(true);
        shortList.setOrder(SettingsViewTogglePreference.GRID_ORDER + 1);
        screen.addPreference(shortList);
        place(screen);
    }

    /** Next to a streak: when the next message goes out, or that it's off. */
    static String streakLine(Context context) {
        if (!Settings.AUTO_STREAK.savedValue()) return L10n.t(context, "Off");
        String next = AutoStreak.statusLine(context);
        return next == null ? L10n.t(context, "On") : next;
    }

    private void show(boolean simple) {
        Settings.SETTINGS_SIMPLE.save(simple);
        place(fragment.getPreferenceScreen());
        fragment.showHomeFromTop();
    }

    /** What the first page shows of [item]: true or false, or null when it isn't this view's to say. */
    Boolean shows(Object item) {
        if (item == shortList) return !shown() && !SettingsHomePage.settingsAsList();
        if (rows.contains(item)) return shown();
        return null;
    }

    /** The rows are on the page only while the short list shows: some share a name with a full page's row. */
    private void place(PreferenceScreen screen) {
        if (screen == null) return;
        boolean simple = Settings.SETTINGS_SIMPLE.savedValue();
        if (simple == placed) return;
        placed = simple;
        for (Preference row : rows) {
            if (simple) screen.addPreference(row);
            else screen.removePreference(row);
        }
    }

    private void group(String title) {
        add(SectionHeadingPreference.group(context, title));
    }

    private void flips(String title, String says, Icon icon, int color, BooleanSetting setting) {
        SettingsMenuPreference row = row("simple_" + setting.key, title, icon, color, tapped -> {
            setting.save(!setting.savedValue());
            fragment.simpleRowChanged();
            return true;
        });
        row.setSwitch(setting);
        row.setStatus(() -> L10n.t(context, says));
    }

    private SettingsMenuPreference opens(String key, String title, Icon icon, int color,
                                         Section section, String target) {
        return row(key, title, icon, color, tapped -> {
            fragment.openSection(section, target);
            return true;
        });
    }

    private SettingsMenuPreference row(String key, String title, Icon icon, int color,
                                       Preference.OnPreferenceClickListener tapped) {
        SettingsMenuPreference row = new SettingsMenuPreference(context, title, "", icon, tapped);
        row.setKey(key);
        row.setCompact(true);
        row.setTileColor(color);
        add(row);
        return row;
    }

    private void add(Preference row) {
        row.setOrder(order++);
        rows.add(row);
    }
}
