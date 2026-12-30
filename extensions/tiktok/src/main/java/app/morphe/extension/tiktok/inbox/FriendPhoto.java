/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.inbox;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import java.util.Objects;

import app.morphe.extension.tiktok.ghostmode.LiveUnseenRoomBar;
import app.morphe.extension.tiktok.settings.preference.CategoryTiles;
import app.morphe.extension.tiktok.settings.preference.SettingsUi;

/**
 * LuxTik: somebody's profile picture in a circle, loaded by TikTok's own image view, so it comes
 * out of the pictures TikTok already has. The first letter of the name on a color of their own
 * shows until then, and stays when there is no picture.
 */
public final class FriendPhoto extends FrameLayout {
    private static final int[] COLORS = {CategoryTiles.INDIGO, CategoryTiles.PURPLE, CategoryTiles.TEAL,
            CategoryTiles.PINK, CategoryTiles.ORANGE, CategoryTiles.CYAN, CategoryTiles.GREEN};

    private final TextView letter;
    private final GradientDrawable circle = new GradientDrawable();
    private View picture;
    private String shown;

    public FriendPhoto(Context context, int sizeDp) {
        super(context);
        circle.setCornerRadius(SettingsUi.dp(context, SettingsUi.RADIUS_ROUND_ENDS));
        setBackground(circle);
        setClipToOutline(true);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        letter = new TextView(context);
        letter.setGravity(Gravity.CENTER);
        letter.setTextColor(Color.WHITE);
        // Part of the picture, so it doesn't grow with the phone's text size.
        letter.setTextSize(android.util.TypedValue.COMPLEX_UNIT_DIP, sizeDp * 0.42f);
        letter.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        letter.setIncludeFontPadding(false);
        addView(letter, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }

    /** Shows {@code name}'s picture at {@code address}, or their first letter when it is null. */
    public void picture(String name, String address) {
        letter.setText(LiveUnseenRoomBar.initial(name.startsWith("@") ? name.substring(1) : name));
        circle.setColor(COLORS[Math.floorMod(name.hashCode(), COLORS.length)]);
        if (picture != null && Objects.equals(shown, address)) return;
        shown = address;
        if (picture != null && address != null) {
            ((ImageView) picture).setImageURI(Uri.parse(address));
            return;
        }
        if (picture != null) removeView(picture);
        picture = LiveUnseenRoomBar.pictureView(getContext(), address);
        if (picture == null) return;
        ((ImageView) picture).setScaleType(ImageView.ScaleType.CENTER_CROP);
        addView(picture, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
    }
}
