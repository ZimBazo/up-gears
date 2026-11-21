package dev.upgears.arena.game;

import java.util.List;

/**
 * Weapon categories used for the loadout menu tabs.
 *
 * <p>The keys are TaCZ gun types ({@code com.tacz.guns.api.item.GunTabType} lower-cased), which is what
 * {@code CommonGunIndex#getType()} returns, so no extra mapping table is needed. Tab labels reuse TaCZ's
 * own translation keys ({@code tacz.type.<key>.name}), which ship localized inside the gun packs.</p>
 *
 * <p>The order mirrors TaCZ's own Gun Smith Table tab order; {@link #OTHER} catches anything unknown.</p>
 */
public final class LoadoutCategory {
    public static final String PISTOL = "pistol";
    public static final String SNIPER = "sniper";
    public static final String DMR = "dmr";
    public static final String RIFLE = "rifle";
    public static final String SHOTGUN = "shotgun";
    public static final String SMG = "smg";
    public static final String RPG = "rpg";
    public static final String MG = "mg";
    public static final String OTHER = "other";

    /** Draw order of the tabs; anything unknown lands in {@link #OTHER}. */
    public static final List<String> ORDER =
            List.of(PISTOL, SNIPER, DMR, RIFLE, SHOTGUN, SMG, RPG, MG, OTHER);

    /** Translation key for a tab label, e.g. {@code tacz.type.rifle.name}. */
    public static String translationKey(String category) {
        return OTHER.equals(category) ? "upgearsarena.loadout.category.other"
                : "tacz.type." + category + ".name";
    }

    /** Maps a free-form category name onto one of the known keys. */
    public static String normalize(String raw) {
        if (raw == null || raw.isBlank()) return OTHER;
        String value = raw.trim().toLowerCase(java.util.Locale.ROOT);
        for (String key : ORDER) {
            if (key.equals(value)) return key;
        }
        if (value.contains("pistol") || value.contains("handgun") || value.contains("revolver")) return PISTOL;
        if (value.contains("smg") || value.contains("submachine")) return SMG;
        if (value.contains("dmr") || value.contains("marksman")) return DMR;
        if (value.contains("sniper") || value.contains("bolt")) return SNIPER;
        if (value.contains("shotgun")) return SHOTGUN;
        if (value.contains("lmg") || value.contains("machine_gun") || value.equals("mg")) return MG;
        if (value.contains("launcher") || value.contains("rpg") || value.contains("grenade")) return RPG;
        if (value.contains("rifle") || value.contains("carbine")) return RIFLE;
        return OTHER;
    }

    /** Sort index for {@link #normalize} output; unknown values are sorted last. */
    public static int sortIndex(String key) {
        int index = ORDER.indexOf(key);
        return index < 0 ? ORDER.size() : index;
    }

    private LoadoutCategory() {}
}
