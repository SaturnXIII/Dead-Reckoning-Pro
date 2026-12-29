package nisargpatel.deadreckoning.activity;

import android.content.Context;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.fragment.app.Fragment;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.adapter.TripAdapter;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.service.TrackingClient;
import nisargpatel.deadreckoning.storage.TripStorage;
import nisargpatel.deadreckoning.view.TripText;

/** The recorded trips, by month. */
public class HistoryFragment extends Fragment implements TripAdapter.OnTripClickListener, TripActions.Listener {

    private TripAdapter adapter;
    private TrackingClient client;
    private TripActions actions;

    @Override
    public void onCreate(@Nullable Bundle state) {
        super.onCreate(state);
        client = new TrackingClient(requireContext(), () -> {});
        actions = new TripActions(this, this::getActivity, client, state, this);
    }

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        return inflater.inflate(R.layout.fragment_history, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle state) {
        adapter = new TripAdapter(this);
        RecyclerView list = v.findViewById(R.id.recyclerViewTrips);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);
    }

    @Override
    public void onStart() {
        super.onStart();
        client.connect();
    }

    @Override
    public void onStop() {
        super.onStop();
        client.disconnect();
    }

    @Override
    public void onResume() {
        super.onResume();
        reload();
    }

    @Override
    public void onSaveInstanceState(@NonNull Bundle out) {
        super.onSaveInstanceState(out);
        actions.saveState(out);
    }

    private void reload() {
        Context context = requireContext().getApplicationContext();
        View view = getView();
        TripStorage.IO.execute(() -> {
            List<Trip> trips = new TripStorage(context).getSummaries();
            view.post(() -> {
                if (getView() != null) show(getView(), trips);
            });
        });
    }

    private void show(View v, List<Trip> trips) {
        adapter.setTrips(requireContext(), trips);
        int some = trips.isEmpty() ? View.GONE : View.VISIBLE;
        v.findViewById(R.id.emptyState).setVisibility(trips.isEmpty() ? View.VISIBLE : View.GONE);
        v.findViewById(R.id.recyclerViewTrips).setVisibility(some);
        v.findViewById(R.id.cardTotals).setVisibility(some);
        double distance = 0, longest = 0;
        long steps = 0, duration = 0;
        for (Trip t : trips) {
            distance += t.getTotalDistance();
            longest = Math.max(longest, t.getTotalDistance());
            steps += t.getTotalSteps();
            duration += t.getDuration();
        }
        ((TextView) v.findViewById(R.id.textTotalTrips)).setText(TripText.count(requireContext(), trips.size()));
        ((TextView) v.findViewById(R.id.textTotalDistance)).setText(TripText.distance(requireContext(), distance));
        ((TextView) v.findViewById(R.id.textTotalSteps)).setText(TripText.count(requireContext(), steps));
        ((TextView) v.findViewById(R.id.textStats)).setText(getString(R.string.stats_line,
                duration / 3_600_000.0, longest / 1000, duration > 0 ? distance / (duration / 1000.0) * 3.6 : 0));
    }

    @Override
    public void onTripClick(Trip trip) {
        startActivity(TripActivity.intent(requireContext(), trip.getId(), false));
    }

    @Override
    public void onTripMore(Trip trip) {
        actions.showAll(trip);
    }

    @Override
    public void onRenamed() {
        if (isResumed()) reload();
    }

    @Override
    public void onDeleted() {
        if (isResumed()) reload();
    }
}
