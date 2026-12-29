package nisargpatel.deadreckoning.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.view.TripText;
import nisargpatel.deadreckoning.view.TripThumbView;

/** Trips under the name of their month. */
public class TripAdapter extends RecyclerView.Adapter<RecyclerView.ViewHolder> {

    private static final int MONTH = 0, TRIP = 1;

    private static final class Month {
        String name;
        double distance;
    }

    public interface OnTripClickListener {
        void onTripClick(Trip trip);

        void onTripMore(Trip trip);
    }

    private final OnTripClickListener listener;
    /** {@link Month} and {@link Trip} as they appear. */
    private final List<Object> rows = new ArrayList<>();

    public TripAdapter(OnTripClickListener listener) {
        this.listener = listener;
    }

    /** @param trips newest first. */
    public void setTrips(Context context, List<Trip> trips) {
        rows.clear();
        Month month = null;
        for (Trip t : trips) {
            String name = TripText.date(context, "LLLL yyyy", t.getStartTime());
            if (month == null || !month.name.equals(name)) {
                month = new Month();
                month.name = name;
                rows.add(month);
            }
            month.distance += t.getTotalDistance();
            rows.add(t);
        }
        notifyDataSetChanged();
    }

    @Override
    public int getItemCount() {
        return rows.size();
    }

    @Override
    public int getItemViewType(int position) {
        return rows.get(position) instanceof Month ? MONTH : TRIP;
    }

    @NonNull
    @Override
    public RecyclerView.ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int type) {
        View v = LayoutInflater.from(parent.getContext())
                .inflate(type == MONTH ? R.layout.item_month : R.layout.item_trip, parent, false);
        return new RecyclerView.ViewHolder(v) {};
    }

    @Override
    public void onBindViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
        View v = holder.itemView;
        Context c = v.getContext();
        if (rows.get(position) instanceof Month) {
            Month month = (Month) rows.get(position);
            text(v, R.id.textMonth, month.name);
            text(v, R.id.textMonthDistance, TripText.distance(c, month.distance));
            return;
        }
        Trip trip = (Trip) rows.get(position);
        text(v, R.id.textTripName, TripText.title(c, trip));
        text(v, R.id.textTripDate, TripText.date(c, "d MMMM, HH:mm", trip.getStartTime()));
        text(v, R.id.textTripNumbers, c.getString(R.string.trip_numbers, TripText.distance(c, trip.getTotalDistance()),
                TripText.duration(trip.getDuration()), TripText.count(c, trip.getTotalSteps())));
        ((TripThumbView) v.findViewById(R.id.tripThumb)).setOutline(trip.getOutline());
        v.setOnClickListener(x -> listener.onTripClick(trip));
        v.setOnLongClickListener(x -> {
            listener.onTripMore(trip);
            return true;
        });
        v.findViewById(R.id.buttonTripMore).setOnClickListener(x -> listener.onTripMore(trip));
    }

    private static void text(View v, int id, String text) {
        ((TextView) v.findViewById(id)).setText(text);
    }
}
