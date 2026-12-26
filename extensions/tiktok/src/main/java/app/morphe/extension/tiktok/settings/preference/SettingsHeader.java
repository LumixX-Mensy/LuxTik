/*
 * Copyright 2026 HushGram contributors
 * https://github.com/SysAdminDoc/HushGram
 *
 * Modified for hushfeed (TikTok), 2026.
 */
package app.morphe.extension.tiktok.settings.preference;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.preference.Preference;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.shared.diagnostics.BuildDetails;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.UpdateStatus;

/**
 * The top of the main page: Hushfeed's 44 dp logo at the start, with its name in bold over the
 * version line beside it, lined up with the text in the cards under it. Under the version it says
 * whether this LuxTik is the newest, with a button that updates it or looks again (see
 * {@link UpdateStatus}). Nothing else on it can be tapped. The bar above the list leaves the name off while this one shows it. The row follows
 * HushGram's SettingsHeader, the shared look of the Hush settings.
 */
@SuppressWarnings("deprecation")
public final class SettingsHeader extends Preference {
    static final String KEY = "hushfeed_settings_header";
    /** Tags of its parts, for the tests. */
    static final String ICON = "hushfeed-header-icon";
    static final String NAME = "hushfeed-header-name";
    static final String VERSION = "hushfeed-header-version";
    static final String STATUS = "luxtik-header-status";
    static final String UPDATE = "luxtik-header-update";
    /** The resource patch that gives TikTok Hushfeed's launcher icon. */
    static final String LAUNCHER_ICON_PATCH = "customLauncherIcon";
    /** The product name, which reads the same in every language and is not translated. */
    private static final String NAME_TEXT = "LuxTik";
    /** The logo, and the gap between it and the name. */
    public static final int LOGO_DP = 44;
    public static final int LOGO_GAP_DP = 12;
    /** The logo's start edge: the cards' 18 dp side plus the 14 dp their text sits in from it. */
    public static final int SIDE_DP = ScreenColors.CARD_SIDE_DP + 14;

    /** Held here, because {@link UpdateStatus} lets go of it with this row. */
    private final Runnable statusChanged = this::showStatus;
    private java.lang.ref.WeakReference<View> shown = new java.lang.ref.WeakReference<>(null);

    SettingsHeader(Context context) {
        super(context);
        setKey(KEY);
        // What it shows, for anything that reads rows by their titles.
        setTitle(NAME_TEXT);
        setPersistent(false);
        setSelectable(false);
    }

    @Override
    protected View onCreateView(ViewGroup parent) {
        Context context = getContext();
        float density = context.getResources().getDisplayMetrics().density;
        ScreenColors colors = ScreenColors.current();
        LinearLayout row = new LinearLayout(context);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        int side = Math.round(SIDE_DP * density);
        row.setPaddingRelative(side, Math.round(12 * density), side, Math.round(8 * density));

        ImageView icon = new ImageView(context);
        icon.setTag(ICON);
        icon.setImageDrawable(icon(context, colors, Utils.getBuildMetadata()));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        // The name beside it says the same.
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = Math.round(LOGO_DP * density);
        LinearLayout.LayoutParams iconSpace = new LinearLayout.LayoutParams(size, size);
        iconSpace.setMarginEnd(Math.round(LOGO_GAP_DP * density));
        row.addView(icon, iconSpace);

        LinearLayout text = new LinearLayout(context);
        text.setOrientation(LinearLayout.VERTICAL);
        row.addView(text, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView name = new TextView(context);
        name.setTag(NAME);
        name.setText(NAME_TEXT);
        // Plain bold in the title colour on one line, as every Hush package's settings show it.
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 22);
        name.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        name.setTextColor(colors.title);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        SettingsUi.markHeading(name);
        text.addView(name, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView version = new TextView(context);
        version.setTag(VERSION);
        CharSequence line = versionLine(context, Utils.getPatchesReleaseVersion(), Utils.getAppVersionName());
        version.setText(line);
        // An unpatched build has no bundle version to name, and an empty line would only add a gap.
        version.setVisibility(line.length() == 0 ? View.GONE : View.VISIBLE);
        version.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        version.setTextColor(colors.summary);
        version.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        text.addView(version, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        // Without a version of its own there's nothing to compare with the newest.
        if (!UpdateStatus.current().isEmpty()) addStatus(context, density, row, text);
        return row;
    }

    /** The look may have changed since the view was made: the list rebinds a row into its old view. */
    @Override
    protected void onBindView(View view) {
        super.onBindView(view);
        ScreenColors colors = ScreenColors.current();
        View name = view.findViewWithTag(NAME);
        if (name instanceof TextView) ((TextView) name).setTextColor(colors.title);
        View version = view.findViewWithTag(VERSION);
        if (version instanceof TextView) ((TextView) version).setTextColor(colors.summary);
        shown = new java.lang.ref.WeakReference<>(view);
        if (view.findViewWithTag(UPDATE) == null) return;
        UpdateStatus.watch(statusChanged);
        showStatus();
        UpdateStatus.onSettingsShown();
    }

    private void addStatus(Context context, float density, LinearLayout row, LinearLayout text) {
        TextView status = new TextView(context);
        status.setTag(STATUS);
        status.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        status.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        text.addView(status, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        TextView button = new TextView(context);
        button.setTag(UPDATE);
        button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        button.setTypeface(Typeface.create("sans-serif", Typeface.BOLD));
        button.setGravity(Gravity.CENTER);
        button.setSingleLine(true);
        button.setMinHeight(Math.round(48 * density));
        button.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(android.widget.Button.class.getName());
            }
        });
        button.setOnClickListener(ignored -> {
            Activity activity = activityOf(context);
            if (activity != null) UpdateStatus.tap(activity);
        });
        LinearLayout.LayoutParams space = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        space.setMarginStart(Math.round(LOGO_GAP_DP * density));
        row.addView(button, space);
    }

    /** The status line and the button as {@link UpdateStatus} has them now. */
    private void showStatus() {
        View row = shown.get();
        if (row == null) return;
        TextView status = row.findViewWithTag(STATUS);
        TextView button = row.findViewWithTag(UPDATE);
        if (status == null || button == null) return;
        Context context = row.getContext();
        String line = UpdateStatus.line(context);
        status.setText(line);
        status.setVisibility(line.isEmpty() ? View.GONE : View.VISIBLE);
        boolean waits = UpdateStatus.waits();
        status.setTextColor(waits ? SettingsUi.accent() : ScreenColors.current().summary);
        String words = UpdateStatus.button(context);
        // Kept in place while GitHub is asked, so the text beside it doesn't jump.
        button.setVisibility(words == null ? View.INVISIBLE : View.VISIBLE);
        if (words != null) button.setText(words);
        float density = context.getResources().getDisplayMetrics().density;
        android.graphics.drawable.GradientDrawable pill = new android.graphics.drawable.GradientDrawable();
        pill.setCornerRadius(SettingsUi.RADIUS_ROUND_ENDS * density);
        if (waits) pill.setColor(SettingsUi.badgeFill());
        else pill.setStroke(Math.max(1, Math.round(density)), SettingsUi.border());
        button.setTextColor(waits ? SettingsUi.badgeText() : ScreenColors.current().title);
        int inset = Math.round(6 * density);
        button.setBackground(new android.graphics.drawable.InsetDrawable(pill, 0, inset, 0, inset));
        int side = Math.round(14 * density);
        button.setPadding(side, inset, side, inset);
    }

    private static Activity activityOf(Context context) {
        for (Context at = context; at instanceof ContextWrapper; at = ((ContextWrapper) at).getBaseContext()) {
            if (at instanceof Activity) return (Activity) at;
        }
        return null;
    }

    /**
     * "Version 1.2.3 for TikTok 45.6.7", each number isolated so a right-to-left sentence keeps it
     * whole. Without the bundle's version it's empty, and without TikTok's it names the bundle alone,
     * the way About does.
     */
    static CharSequence versionLine(Context context, String bundleVersion, String appVersion) {
        if (bundleVersion == null || bundleVersion.isEmpty()) return "";
        // "Unknown" is the English word Utils hands back when the package manager refuses.
        boolean readable = appVersion != null && !appVersion.isEmpty() && !"Unknown".equals(appVersion);
        if (!readable) return L10n.f(context, "Version %1$s", L10n.isolate(bundleVersion));
        return L10n.f(context, "Version %1$s for TikTok %2$s", L10n.isolate(bundleVersion),
                L10n.isolate(appVersion));
    }

    /**
     * The app's own launcher icon when this build has the launcher icon patch, which makes it
     * Hushfeed's, or the patched mark in the heading colour.
     */
    static Drawable icon(Context context, ScreenColors colors, String metadata) {
        if (BuildDetails.resourcePatchApplied(metadata, LAUNCHER_ICON_PATCH)) {
            Drawable own = context.getApplicationInfo().loadIcon(context.getPackageManager());
            if (own != null) return own;
        }
        return SettingsIcons.icon(context, SettingsIcons.PATCHED, colors.heading);
    }
}
