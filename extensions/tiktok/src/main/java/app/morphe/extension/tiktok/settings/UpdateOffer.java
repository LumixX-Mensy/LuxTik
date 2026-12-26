/*
 * Part of LuxTik, a fork of Hushfeed. Licensed under the GNU General Public License v3.0.
 * https://github.com/LumixX-Mensy/LuxTik
 */
package app.morphe.extension.tiktok.settings;

import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * A small update a release has for exactly the LuxTik that's installed. A release carries one file
 * for each older version, so whichever is installed, this one leads straight to the newest.
 */
final class UpdateOffer {
    /** Nothing bigger is taken for a small update. */
    static final long LARGEST = 300L * 1024 * 1024;
    private static final Pattern DIGEST = Pattern.compile("sha256:[0-9a-f]{64}");
    private static final int NOTES_AT_MOST = 20_000;

    final String tag;
    final String file;
    final long size;
    /** SHA-256 of the file in hexadecimal, or "" when GitHub didn't say. */
    final String sha256;
    /** The release's notes as written. */
    final String notes;

    UpdateOffer(String tag, String file, long size, String sha256, String notes) {
        this.tag = tag;
        this.file = file;
        this.size = size;
        this.sha256 = sha256;
        this.notes = notes;
    }

    /** The file's name in the release {@code tag} for the APK with this id: LuxTik-1.0.3-from-07507cf407d1a987.update. */
    static String fileName(String tag, String installedId) {
        return "LuxTik-" + tag.replaceFirst("^v", "") + "-from-" + installedId + ".update";
    }

    /** What GitHub's answer has for the APK with this id, or null. */
    @Nullable
    static UpdateOffer in(@Nullable String answer, String tag, @Nullable String installedId) {
        if (answer == null || installedId == null) return null;
        try {
            JSONObject release = new JSONObject(answer);
            JSONArray assets = release.optJSONArray("assets");
            String wanted = fileName(tag, installedId);
            for (int i = 0; assets != null && i < assets.length(); i++) {
                JSONObject asset = assets.optJSONObject(i);
                if (asset == null || !wanted.equals(asset.optString("name"))
                        || !"uploaded".equals(asset.optString("state", "uploaded"))) continue;
                String digest = asset.optString("digest", "").toLowerCase(Locale.ROOT);
                String sha256 = DIGEST.matcher(digest).matches() ? digest.substring("sha256:".length()) : "";
                return checked(tag, wanted, asset.optLong("size"), sha256, release.optString("body", ""));
            }
        } catch (JSONException failure) {
            return null;
        }
        return null;
    }

    @Nullable
    private static UpdateOffer checked(String tag, String file, long size, String sha256, String notes) {
        if (size <= 0 || size > LARGEST) return null;
        return new UpdateOffer(tag, file, size, sha256,
                notes.length() > NOTES_AT_MOST ? notes.substring(0, NOTES_AT_MOST) : notes);
    }

    /** Kept between openings, so the button is there before GitHub is asked again. */
    String save(String installedId) {
        try {
            return new JSONObject().put("tag", tag).put("size", size).put("sha256", sha256)
                    .put("notes", notes).put("installed", installedId).toString();
        } catch (JSONException impossible) {
            return "";
        }
    }

    /** The kept offer if it's for the APK with this id. After an update it no longer is. */
    @Nullable
    static UpdateOffer read(@Nullable String kept, @Nullable String installedId) {
        if (kept == null || kept.isEmpty() || installedId == null) return null;
        try {
            JSONObject offer = new JSONObject(kept);
            if (!installedId.equals(offer.optString("installed"))) return null;
            String tag = offer.optString("tag");
            if (tag.isEmpty()) return null;
            return checked(tag, fileName(tag, installedId), offer.optLong("size"), offer.optString("sha256"),
                    offer.optString("notes"));
        } catch (JSONException failure) {
            return null;
        }
    }

    /** The size as people read it: whole megabytes, at least one. */
    String megabytes() {
        return String.valueOf(Math.max(1, Math.round(size / 1e6)));
    }
}
