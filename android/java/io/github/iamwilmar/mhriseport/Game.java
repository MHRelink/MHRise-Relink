package io.github.iamwilmar.mhriseport;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

// Version identity and dump markers belong to one profile; shared launcher/runtime code must not hard-code a region.
final class Game {
    static final String NAME = "Monster Hunter Rise";

    static final class Profile {
        final String id, englishName, chineseName, version, buildId;
        final long appId;
        final String romfsMarker, updateMarker, dlcMarker;
        final boolean addressFeaturesVerified;

        private Profile(String id, String englishName, String chineseName, String version, long appId,
                        String buildId, String updateMarker, boolean addressFeaturesVerified) {
            this.id = id;
            this.englishName = englishName;
            this.chineseName = chineseName;
            this.version = version;
            this.appId = appId;
            this.buildId = buildId;
            this.romfsMarker = "re_chunk_000.pak";
            this.updateMarker = updateMarker;
            this.dlcMarker = "re_dlc_000.pak";
            this.addressFeaturesVerified = addressFeaturesVerified;
        }

        String label(boolean chinese) {
            return chinese ? chineseName : englishName;
        }
    }

    // The original profile stays first/default so old installations keep the same startup behavior.
    static final Profile US_1601 = new Profile(
            "us-16.0.1", "US · 16.0.1", "美版 · 16.0.1", "16.0.1", 0x0100B04011742000L,
            "55d50ca1805e9c5bba508d601add852f255a32ba000000000000000000000000", "re_chunk_000.pak.patch_015.pak", true);
    static final Profile JP_1602 = new Profile(
            "jp-16.0.2", "Japan · 16.0.2", "日版 · 16.0.2", "16.0.2", 0x0100559011740000L,
            "d2fd97779381fb9a836c674192d0133adbf4acac000000000000000000000000", "re_chunk_000.pak.patch_016.pak", true);
    static final List<Profile> PROFILES = Collections.unmodifiableList(Arrays.asList(US_1601, JP_1602));

    static Profile byId(String id) {
        if (id == null) return null;
        for (Profile profile : PROFILES) if (profile.id.equals(id)) return profile;
        return null;
    }

    static Profile byBuildId(String buildId) {
        if (buildId == null) return null;
        for (Profile profile : PROFILES) if (profile.buildId.equalsIgnoreCase(buildId)) return profile;
        return null;
    }

    static Profile byAppId(long appId) {
        for (Profile profile : PROFILES) if (profile.appId == appId) return profile;
        return null;
    }

    static Profile identify(long appId, String buildId) {
        Profile profile = byBuildId(buildId);
        return profile != null && profile.appId == appId ? profile : null;
    }

    private Game() {}
}
