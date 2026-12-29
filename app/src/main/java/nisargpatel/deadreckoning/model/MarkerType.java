package nisargpatel.deadreckoning.model;

import androidx.annotation.DrawableRes;
import androidx.annotation.StringRes;

import nisargpatel.deadreckoning.R;

/** What a marker stands for: the symbol in the head of its pin. Saved by name, so do not rename. */
public enum MarkerType {
    POINT(R.drawable.ic_mark_point, R.string.marker_unnamed),
    HOME(R.drawable.ic_mark_home, R.string.mark_home, 0x1F3E0),
    BUILDING(R.drawable.ic_mark_building, R.string.mark_building, 0x1F3E2),
    ENTRANCE(R.drawable.ic_mark_entrance, R.string.mark_entrance),
    STAIRS(R.drawable.ic_mark_stairs, R.string.mark_stairs),
    PARKING(R.drawable.ic_mark_parking, R.string.mark_parking),
    CAR(R.drawable.ic_mark_car, R.string.mark_car, 0x1F697),
    FUEL(R.drawable.ic_mark_fuel, R.string.mark_fuel, 0x26FD),
    PLANE(R.drawable.ic_mark_plane, R.string.mark_plane, 0x2708),
    FOOD(R.drawable.ic_mark_food, R.string.mark_food, 0x1F354, 0x1F355),
    COFFEE(R.drawable.ic_mark_coffee, R.string.mark_coffee, 0x2615),
    SHOP(R.drawable.ic_mark_shop, R.string.mark_shop, 0x1F6D2),
    HOTEL(R.drawable.ic_mark_hotel, R.string.mark_hotel, 0x1F3E8),
    HEALTH(R.drawable.ic_mark_health, R.string.mark_health, 0x1F3E5),
    WATER(R.drawable.ic_mark_water, R.string.mark_water),
    FIRE(R.drawable.ic_mark_fire, R.string.mark_fire),
    NATURE(R.drawable.ic_mark_nature, R.string.mark_nature, 0x1F3DE),
    VIEW(R.drawable.ic_mark_view, R.string.mark_view),
    PHOTO(R.drawable.ic_mark_photo, R.string.mark_photo),
    DANGER(R.drawable.ic_mark_danger, R.string.mark_danger),
    FLAG(R.drawable.ic_mark_flag, R.string.mark_flag),
    STAR(R.drawable.ic_mark_star, R.string.mark_star, 0x2B50),
    HEART(R.drawable.ic_mark_heart, R.string.mark_heart, 0x2764),
    QUESTION(R.drawable.ic_mark_question, R.string.mark_question);

    @DrawableRes public final int icon;
    @StringRes public final int name;
    /** First characters of the emojis that older versions of the app saved instead of a type. */
    private final int[] emojis;

    MarkerType(int icon, int name, int... emojis) {
        this.icon = icon;
        this.name = name;
        this.emojis = emojis;
    }

    static MarkerType of(String saved, String emoji) {
        for (MarkerType t : values()) if (t.name().equals(saved)) return t;
        if (emoji != null && !emoji.isEmpty()) {
            for (MarkerType t : values()) for (int e : t.emojis) if (e == emoji.codePointAt(0)) return t;
        }
        return POINT;
    }
}
