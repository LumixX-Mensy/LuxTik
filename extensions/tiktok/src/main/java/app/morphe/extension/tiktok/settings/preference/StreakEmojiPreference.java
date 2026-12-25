/*
 * Copyright 2026 LuxTik contributors
 *
 * Part of LuxTik, a fork of Hushfeed (https://github.com/SysAdminDoc/hushfeed), GPL-3.0.
 */
package app.morphe.extension.tiktok.settings.preference;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.preference.Preference;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.GridLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import app.morphe.extension.shared.Utils;
import app.morphe.extension.tiktok.inbox.AutoStreak;
import app.morphe.extension.tiktok.settings.L10n;
import app.morphe.extension.tiktok.settings.Settings;

/**
 * Picks the emojis a streak message is drawn from, up to ten. The picked ones stand on top and a
 * tap takes one out; the ones to choose from are below, with a field for any other emoji the
 * keyboard has. Nothing is saved until Done.
 */
@SuppressWarnings("deprecation")
public final class StreakEmojiPreference extends Preference {
    static final String[] PALETTE = {
            "🔥", "❤️", "😂", "😎", "👋", "✨", "💯", "🥰", "🙌", "😜",
            "😄", "😁", "🤣", "😊", "😇", "🙂", "😉", "😍", "🤩", "😘",
            "😋", "🤪", "🤗", "🤭", "🤔", "😏", "😴", "🥳", "🤠", "😈",
            "👻", "💀", "👽", "🤖", "😺", "🙈", "🐶", "🐱", "🦊", "🐼",
            "🐸", "🦄", "🐝", "🌸", "🌹", "🌈", "⭐", "🌙", "☀️", "⚡",
            "💥", "💫", "🎉", "🎁", "🎶", "🎮", "⚽", "🍕", "🍓", "☕",
            "💖", "💙", "💚", "💜", "🖤", "🤍", "💋", "👀", "👊", "🤝",
            "👍", "👌", "✌️", "🤟", "💪", "🙏", "👑", "💎", "🚀", "🏆"};
    private static final int COLUMNS = 6;

    private final List<String> picked = new ArrayList<>();
    private GridLayout chosen;
    private GridLayout palette;
    private TextView count;

    public StreakEmojiPreference(Context context) {
        super(context);
        setKey(Settings.AUTO_STREAK_EMOJIS.key);
        setPersistent(false);
        setTitle(L10n.t(context, "My emojis"));
        refresh();
        setOnPreferenceClickListener(preference -> {
            open();
            return true;
        });
    }

    private void refresh() {
        setSummary(TextUtils.join(" ", AutoStreak.emojis()));
    }

    private void open() {
        Context context = getContext();
        if (SettingsUi.dialogOpen(getKey(), context)) return;
        picked.clear();
        picked.addAll(AutoStreak.emojis());

        LinearLayout body = new LinearLayout(context);
        body.setOrientation(LinearLayout.VERTICAL);
        int gap = SettingsUi.dp(context, 16);
        body.setPadding(gap, SettingsUi.dp(context, 4), gap, 0);
        count = new TextView(context);
        count.setTextColor(SettingsUi.textSecondary());
        body.addView(count);
        chosen = grid(context);
        body.addView(chosen, -1, -2);

        LinearLayout own = new LinearLayout(context);
        own.setGravity(Gravity.CENTER_VERTICAL);
        EditText typed = new EditText(context);
        typed.setSingleLine();
        typed.setTextColor(SettingsUi.textPrimary());
        typed.setHint(L10n.t(context, "Another emoji"));
        own.addView(typed, new LinearLayout.LayoutParams(0, -2, 1));
        TextView add = new TextView(context);
        add.setText(L10n.t(context, "Add"));
        add.setTextColor(SettingsUi.accent());
        add.setGravity(Gravity.CENTER);
        add.setMinHeight(SettingsUi.dp(context, 48));
        add.setPadding(gap, 0, gap, 0);
        add.setOnClickListener(view -> {
            for (String entry : typed.getText().toString().trim().split("\\s+")) {
                // A few characters at most: an emoji with a skin tone or a joined family, not a sentence.
                if (!entry.isEmpty() && entry.length() <= 16 && !pick(entry)) break;
            }
            typed.setText("");
        });
        own.addView(add);
        body.addView(own, -1, -2);
        palette = grid(context);
        body.addView(palette, -1, -2);
        draw();

        ScrollView scroll = new ScrollView(context);
        scroll.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(context)
                .setTitle(getTitle())
                .setView(scroll)
                .setPositiveButton(L10n.t(context, "Done"), null)
                .setNegativeButton(L10n.t(context, "Cancel"), null)
                .show();
        SettingsUi.dialogOpened(getKey(), context, dialog);
        SettingsUi.styleStandardAlertDialog(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (picked.isEmpty()) {
                Utils.showToastShort(L10n.t(context, "Pick at least one emoji"));
            } else if (!Settings.AUTO_STREAK_EMOJIS.save(TextUtils.join(" ", picked))) {
                Utils.showToastShort(L10n.t(context, "Couldn't save the change. Try again."));
            } else {
                refresh();
                dialog.dismiss();
            }
        });
    }

    /** Adds one, and answers false when ten are picked already. */
    private boolean pick(String emoji) {
        if (picked.contains(emoji)) return true;
        if (picked.size() >= AutoStreak.EMOJIS_KEPT) {
            Utils.showToastShort(L10n.f(getContext(), "You can pick up to %1$d emojis", AutoStreak.EMOJIS_KEPT));
            return false;
        }
        picked.add(emoji);
        draw();
        return true;
    }

    private void draw() {
        Context context = getContext();
        count.setText(L10n.f(context, "Picked %1$d of %2$d. Tap one to take it out.",
                picked.size(), AutoStreak.EMOJIS_KEPT));
        chosen.removeAllViews();
        for (String emoji : picked) {
            chosen.addView(cell(emoji, true, view -> {
                picked.remove(emoji);
                draw();
            }), cellSize());
        }
        palette.removeAllViews();
        for (String emoji : PALETTE) {
            boolean on = picked.contains(emoji);
            palette.addView(cell(emoji, on, view -> {
                if (on) {
                    picked.remove(emoji);
                    draw();
                } else {
                    pick(emoji);
                }
            }), cellSize());
        }
    }

    private static GridLayout grid(Context context) {
        GridLayout grid = new GridLayout(context);
        grid.setColumnCount(COLUMNS);
        return grid;
    }

    private GridLayout.LayoutParams cellSize() {
        GridLayout.LayoutParams size = new GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED), GridLayout.spec(GridLayout.UNDEFINED, 1f));
        size.width = 0;
        size.height = SettingsUi.dp(getContext(), 48);
        int gap = SettingsUi.dp(getContext(), 2);
        size.setMargins(gap, gap, gap, gap);
        return size;
    }

    private View cell(String emoji, boolean on, View.OnClickListener tap) {
        Context context = getContext();
        TextView cell = new TextView(context);
        cell.setText(emoji);
        cell.setTextSize(24);
        cell.setTextColor(SettingsUi.textPrimary());
        cell.setGravity(Gravity.CENTER);
        cell.setSelected(on);
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(SettingsUi.surface());
        shape.setCornerRadius(SettingsUi.dp(context, 12));
        if (on) shape.setStroke(SettingsUi.dp(context, 2), SettingsUi.accent());
        cell.setBackground(shape);
        cell.setOnClickListener(tap);
        return cell;
    }

    @Override protected void onBindView(View view) {
        super.onBindView(view);
        SettingsUi.styleTitleAndSummary(view);
    }
}
