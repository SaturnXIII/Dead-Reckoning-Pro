package nisargpatel.deadreckoning.activity;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.geo.Coordinates;

/** The coordinates of a place, which the user can read and copy. */
final class PlaceView {

    private PlaceView() {
    }

    /** The row alone, for a dialog that shows nothing else. */
    static View of(Context context, double latitude, double longitude) {
        View row = LayoutInflater.from(context).inflate(R.layout.row_place, null);
        float dp = context.getResources().getDisplayMetrics().density;
        row.setPadding(Math.round(20 * dp), Math.round(8 * dp), Math.round(20 * dp), 0);
        bind(row, latitude, longitude);
        return row;
    }

    /** The row already in a dialog of its own. */
    static void bind(View row, double latitude, double longitude) {
        String place = Coordinates.format(latitude, longitude);
        ((TextView) row.findViewById(R.id.textPlace)).setText(place);
        row.findViewById(R.id.buttonCopyPlace).setOnClickListener(v -> copy(v.getContext(), place));
    }

    private static void copy(Context context, String place) {
        ClipboardManager clipboard = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText(context.getString(R.string.coord_label), place));
        // Android 13 and later show their own confirmation.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
            Toast.makeText(context, R.string.coord_copied, Toast.LENGTH_SHORT).show();
        }
    }
}
