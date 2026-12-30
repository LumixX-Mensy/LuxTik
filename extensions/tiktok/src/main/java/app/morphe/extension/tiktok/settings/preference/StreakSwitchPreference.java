/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings.preference;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.inbox.AutoStreak;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;

/**
 * The top of the streak page: the one switch that keeps every streak going, what happened last and
 * when the next message goes out, and a button that sends it now. In color while it is on.
 */
@SuppressWarnings("deprecation")
public final class StreakSwitchPreference extends TogglePreference implements OwnCard {
    /** White on either reads at 5:1 and more. */
    static final int WARM = 0xFFC2410C;
    private static final int ROSE = 0xFFBE185D;
    private static final int SEND = 0x7f7f4101;
    private static final int CARD = 0x7f7f4102;
    private static final int TOP = 0x7f7f4103;
    private static final int FLAME = 0x7f7f4104;
    private static final int SWITCH = 0x7f7f4105;

    private final Runnable afterSend;
    private boolean sending;

    public StreakSwitchPreference(Context context, Runnable afterSend) {
        super(context, "Keep a streak going",
                "Sends a message to everyone you have a streak with, so your streaks keep going on days you don't open TikTok.",
                Settings.AUTO_STREAK);
        this.afterSend = afterSend;
        // The card answers the tap itself, since it has a button on it.
        setSelectable(false);
        refresh();
    }

    /** What the card says under its name: how things stand, or what it does while it is off. */
    public void refresh() {
        showExtraLine(AutoStreak.statusLine(getContext()));
    }

    @Override protected View onCreateView(ViewGroup parent) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        int side = SettingsUi.dp(context, ScreenColors.CARD_SIDE_DP);
        row.setPadding(side, SettingsUi.dp(context, 4), side, SettingsUi.dp(context, 4));

        LinearLayout card = new LinearLayout(context);
        card.setId(CARD);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setClipToOutline(true);
        row.addView(card, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout top = new LinearLayout(context);
        top.setId(TOP);
        top.setGravity(Gravity.CENTER_VERTICAL);
        int pad = SettingsUi.dp(context, 16);
        top.setPadding(pad, pad, pad, pad);
        card.addView(top, new LinearLayout.LayoutParams(-1, -2));

        TextView flame = new TextView(context);
        flame.setId(FLAME);
        flame.setText("🔥");
        flame.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 24);
        flame.setTextColor(Color.WHITE);
        flame.setGravity(Gravity.CENTER);
        flame.setIncludeFontPadding(false);
        flame.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int size = SettingsUi.dp(context, 48);
        top.addView(flame, new LinearLayout.LayoutParams(size, size));

        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams room = new LinearLayout.LayoutParams(0, -2, 1);
        room.setMargins(SettingsUi.dp(context, 14), 0, SettingsUi.dp(context, 12), 0);
        top.addView(words, room);
        TextView title = new TextView(context);
        title.setId(android.R.id.title);
        title.setTextSize(18);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        title.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        words.addView(title, new LinearLayout.LayoutParams(-1, -2));
        TextView line = new TextView(context);
        line.setId(android.R.id.summary);
        line.setTextSize(14);
        line.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        line.setPadding(0, SettingsUi.dp(context, 3), 0, 0);
        words.addView(line, new LinearLayout.LayoutParams(-1, -2));

        Switch control = new Switch(context);
        control.setId(SWITCH);
        control.setClickable(false);
        control.setFocusable(false);
        control.setBackground(null);
        control.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        top.addView(control, new LinearLayout.LayoutParams(-2, -2));

        TextView send = new TextView(context);
        send.setId(SEND);
        send.setGravity(Gravity.CENTER);
        send.setMinHeight(SettingsUi.dp(context, 48));
        send.setTextSize(15);
        send.setTextColor(Color.WHITE);
        send.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        SettingsUi.markAsButton(send);
        LinearLayout.LayoutParams wide = new LinearLayout.LayoutParams(-1, -2);
        wide.setMargins(pad, 0, pad, pad);
        card.addView(send, wide);
        return row;
    }

    @Override protected void onBindView(View view) {
        super.onBindView(view);
        Context context = view.getContext();
        ScreenColors colors = ScreenColors.current();
        boolean on = isChecked();
        int radius = SettingsUi.dp(context, ScreenColors.CARD_RADIUS_DP);

        GradientDrawable fill = on
                ? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{WARM, ROSE}) : new GradientDrawable();
        fill.setCornerRadius(radius);
        if (!on) {
            fill.setColor(colors.card);
            fill.setStroke(SettingsUi.dp(context, 1), colors.outline);
        }
        view.findViewById(CARD).setBackground(fill);

        GradientDrawable circle = new GradientDrawable();
        circle.setCornerRadius(SettingsUi.dp(context, SettingsUi.RADIUS_ROUND_ENDS));
        circle.setColor(on ? 0x33FFFFFF : 0x22FF9E17);
        view.findViewById(FLAME).setBackground(circle);

        ((TextView) view.findViewById(android.R.id.title)).setTextColor(on ? Color.WHITE : colors.title);
        TextView line = view.findViewById(android.R.id.summary);
        line.setTextColor(on ? Color.WHITE : colors.summary);
        String status = AutoStreak.statusLine(context);
        line.setText(on && status != null ? status
                : L10n.t(context, "Turn it on, and everyone you have a streak with gets a message in time, every day."));
        line.setVisibility(View.VISIBLE);

        Switch control = view.findViewById(SWITCH);
        control.setChecked(on);
        SettingsUi.styleSwitch(control);
        // Green on the warm card would shout: white glass instead.
        control.setTrackTintList(on ? ColorStateList.valueOf(0x73FFFFFF) : null);

        View top = view.findViewById(TOP);
        top.setBackground(ripple(radius, null, on ? Color.WHITE : colors.heading));
        top.setOnClickListener(tapped -> onClick());
        top.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(isChecked());
            }
        });

        TextView send = view.findViewById(SEND);
        send.setVisibility(on ? View.VISIBLE : View.GONE);
        send.setText(L10n.t(context, sending ? "Sending the message" : "Send it now"));
        send.setEnabled(!sending);
        GradientDrawable pill = new GradientDrawable();
        pill.setCornerRadius(SettingsUi.dp(context, SettingsUi.RADIUS_ROUND_ENDS));
        pill.setColor(0x33FFFFFF);
        send.setBackground(ripple(SettingsUi.dp(context, SettingsUi.RADIUS_ROUND_ENDS), pill, Color.WHITE));
        send.setOnClickListener(tapped -> send());
    }

    private static Drawable ripple(int radius, Drawable content, int color) {
        GradientDrawable mask = new GradientDrawable();
        mask.setCornerRadius(radius);
        mask.setColor(Color.WHITE);
        return new RippleDrawable(ScreenColors.interactionRipple(color), content, mask);
    }

    private void send() {
        sending = true;
        notifyChanged();
        AutoStreak.sendNow(getContext(), toast -> {
            sending = false;
            Utils.showToastLong(toast);
            refresh();
            notifyChanged();
            afterSend.run();
        });
    }
}
