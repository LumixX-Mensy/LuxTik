/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings.preference;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.preference.Preference;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityNodeInfo;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.Switch;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.shared.Logger;
import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.inbox.FriendPhoto;
import app.morphe.extension.tiktok.inbox.StreakPeople;
import app.morphe.extension.tiktok.inbox.StreakPeople.Person;
import app.morphe.extension.tiktok.inbox.StreakPetView;
import app.morphe.extension.tiktok.inbox.StreakRestore;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;

/**
 * The people on the streak page: a picture, a name, how long the streak is and how it stands, with
 * a switch by each. Streaks that ended and can still be brought back stand on a card of their own
 * above them, and the last row adds somebody. Read again each time the page comes to the front.
 */
@SuppressWarnings("deprecation")
public final class StreakPeoplePreference extends Preference implements OwnCard {
    public static final String KEY = "action_streak_people";
    private static final float LARGE_TEXT = 1.3f;
    /** Marks a person's row, so a test can find it. */
    static final String ROW_TAG = "luxtik_streak_person";
    private static final int PHOTO_DP = 48;
    private static final long FRESH_MILLIS = 3_000L;

    private final Runnable add;
    private final Runnable changed;
    private List<Person> people;
    private long readAt;
    private boolean reading;
    /** Something changed while they were being read. */
    private boolean again;

    /** {@code add} picks somebody new, and {@code changed} runs after a switch was flipped. */
    public StreakPeoplePreference(Context context, Runnable add, Runnable changed) {
        super(context);
        this.add = add;
        this.changed = changed;
        setKey(KEY);
        setPersistent(false);
        setSelectable(false);
        setTitle(L10n.t(context, "Your streaks"));
    }

    /** Reads everyone again: a setting changed, or a message went out. */
    public void reload() {
        again = reading;
        if (reading) return;
        Context context = getContext();
        reading = Utils.runOnBackgroundThread(() -> {
            List<Person> read = null;
            try {
                read = StreakPeople.load(context);
            } catch (RuntimeException failure) {
                Logger.printException(() -> "Could not read the streaks", failure);
            }
            List<Person> found = read;
            Utils.runOnMainThread(() -> show(found));
        });
    }

    private void show(List<Person> found) {
        reading = false;
        if (again) {
            reload();
            return;
        }
        readAt = SystemClock.elapsedRealtime();
        boolean same = found == null ? people != null : people != null && people.toString().equals(found.toString());
        if (same) return;
        people = found == null ? new ArrayList<>() : found;
        notifyChanged();
    }

    /** Reads again when the page is back in front: TikTok's own window may have changed a streak. */
    private static final class Frame extends LinearLayout {
        Runnable inFront;

        Frame(Context context) {
            super(context);
        }

        @Override public void onWindowFocusChanged(boolean focused) {
            super.onWindowFocusChanged(focused);
            if (focused && inFront != null) inFront.run();
        }
    }

    @Override protected View onCreateView(ViewGroup parent) {
        Frame frame = new Frame(getContext());
        frame.setOrientation(LinearLayout.VERTICAL);
        int side = SettingsUi.dp(getContext(), ScreenColors.CARD_SIDE_DP);
        frame.setPadding(side, SettingsUi.dp(getContext(), 4), side, SettingsUi.dp(getContext(), 4));
        return frame;
    }

    @Override protected void onBindView(View view) {
        super.onBindView(view);
        Frame frame = (Frame) view;
        frame.inFront = this::reload;
        frame.removeAllViews();
        Context context = frame.getContext();
        if (people == null || SystemClock.elapsedRealtime() - readAt > FRESH_MILLIS) reload();

        List<Person> ended = new ArrayList<>();
        List<Person> alive = new ArrayList<>();
        for (Person person : people == null ? new ArrayList<Person>() : people) (person.ended ? ended : alive).add(person);
        if (!ended.isEmpty()) {
            LinearLayout card = card(context, SettingsUi.attentionColor());
            TextView title = words(context, L10n.t(context, "Can be brought back"), 14, SettingsUi.attentionColor(), true);
            SettingsUi.markHeading(title);
            int pad = SettingsUi.dp(context, 14);
            title.setPadding(pad, SettingsUi.dp(context, 12), pad, 0);
            card.addView(title);
            for (Person person : ended) card.addView(row(context, person));
            LinearLayout.LayoutParams above = new LinearLayout.LayoutParams(-1, -2);
            above.bottomMargin = SettingsUi.dp(context, 12);
            frame.addView(card, above);
        }

        LinearLayout card = card(context, ScreenColors.current().outline);
        frame.addView(card, new LinearLayout.LayoutParams(-1, -2));
        if (people == null) {
            card.addView(new ProgressBar(context), new LinearLayout.LayoutParams(-1, SettingsUi.dp(context, 72)));
        } else if (alive.isEmpty()) {
            TextView none = words(context, L10n.t(context,
                    "No streaks yet. They show up here by themselves once TikTok starts counting one."),
                    14, ScreenColors.current().summary, false);
            int pad = SettingsUi.dp(context, 16);
            none.setPadding(pad, pad, pad, pad);
            card.addView(none);
            card.addView(line(context));
        }
        for (Person person : alive) {
            card.addView(row(context, person));
            card.addView(line(context));
        }
        card.addView(addRow(context));
    }

    private static LinearLayout card(Context context, int edge) {
        LinearLayout card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable surface = new GradientDrawable();
        surface.setColor(ScreenColors.current().card);
        surface.setCornerRadius(SettingsUi.dp(context, ScreenColors.CARD_RADIUS_DP));
        surface.setStroke(SettingsUi.dp(context, 1), edge);
        card.setBackground(surface);
        card.setClipToOutline(true);
        return card;
    }

    /** A hairline that starts under the names, not under the pictures. */
    private static View line(Context context) {
        View line = new View(context);
        line.setBackgroundColor(SettingsUi.divider());
        LinearLayout.LayoutParams room = new LinearLayout.LayoutParams(-1, Math.max(1, SettingsUi.dp(context, 1)));
        room.setMarginStart(SettingsUi.dp(context, 14 + PHOTO_DP + 14));
        line.setLayoutParams(room);
        return line;
    }

    private static TextView words(Context context, String text, int size, int color, boolean strong) {
        TextView words = SettingsUi.text(context, text, size, color, Typeface.NORMAL);
        if (strong) words.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        words.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        return words;
    }

    private static LinearLayout row(Context context) {
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(SettingsUi.dp(context, 14), SettingsUi.dp(context, 10),
                SettingsUi.dp(context, 14), SettingsUi.dp(context, 10));
        row.setMinimumHeight(SettingsUi.dp(context, 68));
        return row;
    }

    private View row(Context context, Person person) {
        ScreenColors colors = ScreenColors.current();
        LinearLayout row = row(context);
        row.setTag(ROW_TAG);
        FriendPhoto photo = new FriendPhoto(context, PHOTO_DP);
        photo.picture(person.name, person.photo);
        int size = SettingsUi.dp(context, PHOTO_DP);
        row.addView(photo, new LinearLayout.LayoutParams(size, size));

        LinearLayout words = new LinearLayout(context);
        words.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams room = new LinearLayout.LayoutParams(0, -2, 1);
        room.setMargins(SettingsUi.dp(context, 14), 0, SettingsUi.dp(context, 10), 0);
        row.addView(words, room);
        TextView name = words(context, person.name, 16, colors.title, true);
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        words.addView(name);
        if (!person.line.isEmpty()) {
            words.addView(words(context, person.line, 13,
                    person.urgent ? SettingsUi.attentionColor() : colors.summary, false));
        }
        // Large text needs the row's whole width, so what stands beside the name goes under it.
        LinearLayout side = new LinearLayout(context);
        side.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams place = new LinearLayout.LayoutParams(-2, -2);
        if (context.getResources().getConfiguration().fontScale >= LARGE_TEXT) {
            place.topMargin = SettingsUi.dp(context, 6);
            words.addView(side, place);
        } else {
            row.addView(side, place);
        }
        String days = person.days == 0 ? "" : L10n.quantity(context, person.days, "%1$s day", "%1$s days");
        if (person.days > 0) {
            // The number is drawn in the pet's own color, so the color says the level at a glance.
            TextView count = words(context, String.valueOf(person.days), 18,
                    StreakPetView.topColor(person.petLevel, person.days), true);
            count.setSingleLine(true);
            StreakPetView pet = new StreakPetView(context);
            pet.grown(person.petLevel, person.days);
            int tall = SettingsUi.dp(context, 44);
            side.addView(pet, new LinearLayout.LayoutParams(tall, tall));
            LinearLayout.LayoutParams after = new LinearLayout.LayoutParams(-2, -2);
            after.setMarginStart(SettingsUi.dp(context, 3));
            side.addView(count, after);
        }
        List<String> said = new ArrayList<>();
        for (String each : new String[]{person.name, days, person.line}) if (!each.isEmpty()) said.add(each);
        String description = TextUtils.join(". ", said);

        if (person.ended) {
            TextView back = words(context, L10n.t(context, "Bring back"), 14, Color.WHITE, true);
            back.setGravity(Gravity.CENTER);
            back.setMinHeight(SettingsUi.dp(context, 40));
            int pad = SettingsUi.dp(context, 14);
            back.setPadding(pad, 0, pad, 0);
            GradientDrawable fill = new GradientDrawable();
            fill.setCornerRadius(SettingsUi.dp(context, SettingsUi.RADIUS_ROUND_ENDS));
            fill.setColor(StreakSwitchPreference.WARM);
            back.setBackground(SettingsUi.pressAndFocusOver(context, SettingsUi.RADIUS_ROUND_ENDS, fill));
            back.setContentDescription(L10n.f(context, "%1$s: %2$s", person.name, back.getText()));
            SettingsUi.markAsButton(back);
            back.setOnClickListener(tapped -> StreakRestore.open(context, person));
            LinearLayout.LayoutParams beside = new LinearLayout.LayoutParams(-2, -2);
            beside.setMarginStart(SettingsUi.dp(context, 12));
            side.addView(back, beside);
            words.setContentDescription(description);
            return row;
        }

        boolean active = Settings.AUTO_STREAK.savedValue();
        Switch control = new Switch(context);
        control.setChecked(person.on);
        control.setEnabled(active);
        control.setClickable(false);
        control.setFocusable(false);
        control.setBackground(null);
        control.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        SettingsUi.styleSwitch(control);
        LinearLayout.LayoutParams end = new LinearLayout.LayoutParams(-2, -2);
        end.setMarginStart(SettingsUi.dp(context, 10));
        side.addView(control, end);
        row.setContentDescription(description);
        row.setEnabled(active);
        row.setBackground(SettingsUi.listRow(context, Color.TRANSPARENT));
        row.setOnClickListener(tapped -> flip(context, person));
        row.setAccessibilityDelegate(new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host, AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Switch.class.getName());
                info.setCheckable(true);
                info.setChecked(person.on);
            }
        });
        return row;
    }

    private void flip(Context context, Person person) {
        if (!StreakPeople.set(context, person, !person.on)) {
            Utils.showToastShort(L10n.t(context, "Couldn't save the change. Try again."));
            return;
        }
        changed.run();
    }

    private View addRow(Context context) {
        LinearLayout row = row(context);
        TextView plus = new TextView(context);
        plus.setText("+");
        plus.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, 26);
        plus.setTextColor(SettingsUi.accent());
        plus.setGravity(Gravity.CENTER);
        plus.setIncludeFontPadding(false);
        plus.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        GradientDrawable circle = new GradientDrawable();
        circle.setCornerRadius(SettingsUi.dp(context, SettingsUi.RADIUS_ROUND_ENDS));
        circle.setColor((SettingsUi.accent() & 0x00FFFFFF) | 0x22000000);
        plus.setBackground(circle);
        int size = SettingsUi.dp(context, PHOTO_DP);
        row.addView(plus, new LinearLayout.LayoutParams(size, size));
        TextView title = words(context, L10n.t(context, "Add someone"), 16, SettingsUi.accent(), true);
        LinearLayout.LayoutParams room = new LinearLayout.LayoutParams(0, -2, 1);
        room.setMarginStart(SettingsUi.dp(context, 14));
        row.addView(title, room);
        row.setBackground(SettingsUi.listRow(context, Color.TRANSPARENT));
        row.setOnClickListener(tapped -> add.run());
        SettingsUi.markAsButton(row);
        row.setContentDescription(title.getText());
        return row;
    }
}
