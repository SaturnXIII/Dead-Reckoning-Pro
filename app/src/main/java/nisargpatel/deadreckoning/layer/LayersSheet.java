package nisargpatel.deadreckoning.layer;

import android.app.ProgressDialog;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.PopupMenu;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.bottomsheet.BottomSheetBehavior;
import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.google.android.material.bottomsheet.BottomSheetDialogFragment;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import nisargpatel.deadreckoning.R;
import nisargpatel.deadreckoning.map.MapSources;
import nisargpatel.deadreckoning.model.Trip;
import nisargpatel.deadreckoning.plan.Plan;
import nisargpatel.deadreckoning.plan.PlanActivity;
import nisargpatel.deadreckoning.plan.PlanImporter;
import nisargpatel.deadreckoning.plan.PlanStore;
import nisargpatel.deadreckoning.storage.Gpx;
import nisargpatel.deadreckoning.storage.TripStorage;
import nisargpatel.deadreckoning.view.TripText;

/** Lists the layers over the map, so every change is seen at once. */
public class LayersSheet extends BottomSheetDialogFragment {

    /** The map screen, as parent fragment. */
    public interface Host {
        void onLayersChanged(LayerStack stack);

        void onOpacityChanged(MapLayer layer);

        void showLayer(MapLayer layer);

        /** Opens the choice of an area to save, starting from what the map shows. */
        void downloadZone();
    }

    /** Runs one import; returns the new layer. */
    private interface Import {
        MapLayer run(Context context, String name) throws IOException;
    }

    private static final ExecutorService IMPORTS = Executors.newSingleThreadExecutor();

    private LayerStore store;
    private PlanStore plans;
    private LayerStack stack;
    private Adapter adapter;
    @SuppressWarnings("deprecation")
    private ProgressDialog progress;

    private final ActivityResultLauncher<String[]> imagePicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::importImage);
    private final ActivityResultLauncher<String[]> offlinePicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::importOffline);
    private final ActivityResultLauncher<String[]> routePicker = registerForActivityResult(
            new ActivityResultContracts.OpenDocument(), this::importRoute);

    @Nullable
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, @Nullable ViewGroup container, @Nullable Bundle state) {
        return inflater.inflate(R.layout.sheet_layers, container, false);
    }

    @Override
    public void onViewCreated(@NonNull View v, @Nullable Bundle state) {
        store = new LayerStore(requireContext());
        plans = new PlanStore(requireContext());
        stack = store.load();
        adapter = new Adapter();
        RecyclerView list = v.findViewById(R.id.listLayers);
        list.setLayoutManager(new LinearLayoutManager(requireContext()));
        list.setAdapter(adapter);
        v.findViewById(R.id.buttonAddLayer).setOnClickListener(b -> showAdd());
    }

    @Override
    public void onStart() {
        super.onStart();
        BottomSheetDialog dialog = (BottomSheetDialog) getDialog();
        if (dialog != null) {
            dialog.getBehavior().setState(BottomSheetBehavior.STATE_EXPANDED);
            // Keep the map bright: it shows what the settings do.
            if (dialog.getWindow() != null) dialog.getWindow().setDimAmount(0.1f);
        }
        stack = store.load(); // an image may have been set up in the meantime
        adapter.notifyDataSetChanged();
    }

    @Override
    public void onDestroyView() {
        if (progress != null) progress.dismiss();
        super.onDestroyView();
    }

    private Host host() {
        return (Host) requireParentFragment();
    }

    private void changed() {
        store.save(stack);
        adapter.notifyDataSetChanged();
        host().onLayersChanged(stack);
    }

    // ---- adding ----------------------------------------------------------------------------

    private void showAdd() {
        String[] items = {getString(R.string.layer_add_image), getString(R.string.layer_add_online),
                getString(R.string.layer_add_zone), getString(R.string.layer_add_offline), getString(R.string.layer_add_route),
                getString(R.string.layer_add_trip)};
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.layer_add)
                .setItems(items, (d, which) -> {
                    if (which == 0) imagePicker.launch(new String[]{"image/*"});
                    else if (which == 1) showOnline();
                    else if (which == 2) host().downloadZone();
                    else if (which == 3) offlinePicker.launch(new String[]{"*/*"});
                    else if (which == 4) routePicker.launch(new String[]{"*/*"});
                    else showTrips();
                })
                .show();
    }

    /** Past recordings, several at once. */
    private void showTrips() {
        Context context = requireContext().getApplicationContext();
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        IMPORTS.execute(() -> {
            List<Trip> trips = new TripStorage(context).getSummaries();
            main.post(() -> {
                if (isAdded() && getView() != null) chooseTrips(trips);
            });
        });
    }

    private void chooseTrips(List<Trip> trips) {
        if (trips.isEmpty()) {
            toast(getString(R.string.no_trips));
            return;
        }
        String[] names = new String[trips.size()];
        for (int i = 0; i < names.length; i++) {
            names[i] = getString(R.string.layer_trip_line, TripText.title(requireContext(), trips.get(i)), trips.get(i).getTotalDistance() / 1000);
        }
        boolean[] chosen = new boolean[names.length];
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.layer_add_trip)
                .setMultiChoiceItems(names, chosen, (d, which, on) -> chosen[which] = on)
                .setPositiveButton(R.string.layer_add_short, (d, w) -> {
                    List<String> ids = new ArrayList<>();
                    for (int i = 0; i < chosen.length; i++) if (chosen[i]) ids.add(trips.get(i).getId());
                    if (!ids.isEmpty()) addTrips(ids);
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void addTrips(List<String> ids) {
        Context context = requireContext().getApplicationContext();
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        IMPORTS.execute(() -> {
            MapLayer last = null;
            String error = context.getString(R.string.gpx_unreadable);
            TripStorage trips = new TripStorage(context);
            LayerStore layers = new LayerStore(context);
            for (String id : ids) {
                Trip trip = trips.getTrip(id);
                if (trip == null || trip.getPathPoints().isEmpty()) continue;
                if (last != null) {
                    MapLayer done = last;
                    main.post(() -> layers.add(done));
                }
                last = new MapLayer(MapLayer.Type.ROUTE, TripText.title(context, trip), UUID.randomUUID() + ".gpx");
                try {
                    layers.write(last, trip.toGPX());
                } catch (IOException e) {
                    error = String.valueOf(e.getMessage());
                    last = null;
                }
            }
            MapLayer added = last;
            String message = error;
            main.post(() -> finished(context, added, message));
        });
    }

    private void showOnline() {
        List<MapSources.Online> free = new ArrayList<>();
        for (MapSources.Online o : MapSources.ONLINE) {
            boolean used = false;
            for (MapLayer l : stack.layers) used |= l.type == MapLayer.Type.ONLINE && o.key.equals(l.ref);
            if (!used) free.add(o);
        }
        if (free.isEmpty()) {
            toast(getString(R.string.layer_all_online));
            return;
        }
        String[] names = new String[free.size()];
        for (int i = 0; i < names.length; i++) names[i] = free.get(i).name;
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.layer_add_online)
                .setItems(names, (d, which) -> {
                    MapSources.Online o = free.get(which);
                    MapLayer layer = new MapLayer(MapLayer.Type.ONLINE, o.name, o.key);
                    stack.add(layer);
                    stack.setMain(layer.id); // two online maps on top of each other are rarely wanted
                    changed();
                })
                .show();
    }

    private void importImage(Uri uri) {
        run(uri, (context, name) -> {
            Plan plan = PlanImporter.importImage(context, uri, this::showProgress);
            return new MapLayer(MapLayer.Type.IMAGE, plan.name, plan.id);
        });
    }

    private void importOffline(Uri uri) {
        run(uri, (context, name) -> {
            MapLayer layer = new MapLayer(MapLayer.Type.OFFLINE, name, UUID.randomUUID() + ".mbtiles");
            MapSources.importMbTiles(context, uri, new LayerStore(context).file(layer));
            return layer;
        });
    }

    private void importRoute(Uri uri) {
        run(uri, (context, name) -> {
            MapLayer layer = new MapLayer(MapLayer.Type.ROUTE, name, UUID.randomUUID() + ".gpx");
            File file = new LayerStore(context).file(layer);
            MapSources.copy(context, uri, file);
            try (InputStream in = new FileInputStream(file)) {
                if (Gpx.read(in).isEmpty()) throw new IOException(context.getString(R.string.gpx_unreadable));
            } catch (IOException e) {
                file.delete();
                throw e;
            }
            return layer;
        });
    }

    @SuppressWarnings("deprecation")
    private void run(Uri uri, Import work) {
        if (uri == null) return;
        progress = new ProgressDialog(requireContext());
        progress.setMessage(getString(R.string.plan_importing));
        progress.setProgressStyle(ProgressDialog.STYLE_HORIZONTAL);
        progress.setIndeterminate(true);
        progress.setCancelable(false);
        progress.show();
        Context context = requireContext().getApplicationContext();
        android.os.Handler main = new android.os.Handler(android.os.Looper.getMainLooper());
        IMPORTS.execute(() -> {
            MapLayer layer = null;
            String error = null;
            try {
                layer = work.run(context, PlanImporter.displayName(context, uri));
            } catch (IOException | RuntimeException e) {
                error = String.valueOf(e.getMessage());
            }
            MapLayer added = layer;
            String message = error;
            main.post(() -> finished(context, added, message));
        });
    }

    private void finished(Context context, MapLayer added, String error) {
        // Stored even if the sheet was closed meanwhile: the work is done.
        if (added != null) new LayerStore(context).add(added);
        if (!isAdded() || getView() == null) return;
        if (progress != null) progress.dismiss();
        if (added == null) {
            new AlertDialog.Builder(requireContext())
                    .setMessage(getString(R.string.error, error))
                    .setPositiveButton(R.string.okay, null)
                    .show();
            return;
        }
        stack = store.load();
        changed();
        if (added.type == MapLayer.Type.IMAGE) openPlan(added); // straight into setting the scale
        else host().showLayer(added);
    }

    private void showProgress(int percent) {
        View v = getView();
        if (v == null) return;
        v.post(() -> {
            if (progress == null) return;
            progress.setIndeterminate(false);
            progress.setProgress(percent);
        });
    }

    // ---- one layer -------------------------------------------------------------------------

    private void openPlan(MapLayer layer) {
        startActivity(new Intent(requireContext(), PlanActivity.class).putExtra("plan_id", layer.ref));
    }

    private void showMenu(View anchor, MapLayer layer) {
        PopupMenu menu = new PopupMenu(requireContext(), anchor);
        if (layer.isMap()) item(menu, R.string.layer_main, () -> {
            stack.setMain(layer.id);
            changed();
            host().showLayer(layer);
        });
        if (layer.type == MapLayer.Type.IMAGE) item(menu, R.string.layer_adjust, () -> openPlan(layer));
        if (layer.type != MapLayer.Type.ONLINE) item(menu, R.string.layer_show, () -> {
            layer.visible = true;
            changed();
            host().showLayer(layer);
        });
        if (layer.type == MapLayer.Type.TRACK) { // always there: the eye hides it
            menu.show();
            return;
        }
        item(menu, R.string.rename, () -> rename(layer));
        item(menu, R.string.delete, () -> new AlertDialog.Builder(requireContext())
                .setTitle(layer.name)
                .setMessage(R.string.layer_delete_confirm)
                .setPositiveButton(R.string.delete, (d, w) -> {
                    store.remove(stack, layer);
                    changed();
                })
                .setNegativeButton(R.string.cancel, null)
                .show());
        menu.show();
    }

    private static void item(PopupMenu menu, int title, Runnable action) {
        menu.getMenu().add(title).setOnMenuItemClickListener(i -> {
            action.run();
            return true;
        });
    }

    private void rename(MapLayer layer) {
        EditText input = new EditText(requireContext());
        input.setSingleLine();
        input.setText(layer.name);
        new AlertDialog.Builder(requireContext())
                .setTitle(R.string.rename)
                .setView(input)
                .setPositiveButton(R.string.save, (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) layer.name = name;
                    changed();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void toast(String text) {
        Toast.makeText(requireContext(), text, Toast.LENGTH_LONG).show();
    }

    private String describe(MapLayer layer) {
        if (layer == stack.getMain()) return getString(R.string.layer_is_main);
        if (layer.type == MapLayer.Type.ONLINE) return getString(R.string.layer_online);
        if (layer.type == MapLayer.Type.OFFLINE) return getString(R.string.layer_offline);
        if (layer.type == MapLayer.Type.ROUTE) return getString(R.string.layer_route);
        if (layer.type == MapLayer.Type.TRACK) return getString(R.string.layer_track_info);
        return getString(R.string.layer_image);
    }

    private final class Adapter extends RecyclerView.Adapter<Row> {
        @NonNull
        @Override
        public Row onCreateViewHolder(@NonNull ViewGroup parent, int type) {
            return new Row(LayoutInflater.from(parent.getContext()).inflate(R.layout.item_layer, parent, false));
        }

        @Override
        public void onBindViewHolder(@NonNull Row row, int position) {
            // The top of the list is the top of the map.
            row.bind(stack.layers.get(stack.layers.size() - 1 - position), position);
        }

        @Override
        public int getItemCount() {
            return stack.layers.size();
        }
    }

    private final class Row extends RecyclerView.ViewHolder {
        private final TextView name = itemView.findViewById(R.id.textLayerName);
        private final TextView info = itemView.findViewById(R.id.textLayerInfo);
        private final ImageView icon = itemView.findViewById(R.id.imageLayerType);
        private final ImageButton eye = itemView.findViewById(R.id.buttonLayerVisible);
        private final View up = itemView.findViewById(R.id.buttonLayerUp);
        private final View down = itemView.findViewById(R.id.buttonLayerDown);
        private final View more = itemView.findViewById(R.id.buttonLayerMore);
        private final SeekBar opacity = itemView.findViewById(R.id.seekLayerOpacity);

        Row(View v) {
            super(v);
        }

        void bind(MapLayer layer, int position) {
            name.setText(layer.type == MapLayer.Type.TRACK ? getString(R.string.layer_track) : layer.name);
            StringBuilder text = new StringBuilder(describe(layer));
            boolean ready = true;
            if (layer.type == MapLayer.Type.IMAGE) {
                Plan plan = plans.get(layer.ref);
                ready = plan != null && plan.hasScale();
                if (!ready) text.append(" · ").append(getString(R.string.plan_no_scale));
                else if (!plan.isPlaced() || plan.approximate) {
                    text.append(" · ").append(getString(R.string.layer_not_placed));
                }
            }
            info.setText(text);
            icon.setImageResource(layer.type == MapLayer.Type.IMAGE ? R.drawable.ic_image
                    
                    : layer.type == MapLayer.Type.TRACK ? R.drawable.ic_directions_walk
                    : layer.type == MapLayer.Type.ROUTE ? R.drawable.ic_route : R.drawable.ic_map);
            itemView.setAlpha(layer.visible ? 1f : 0.55f);
            eye.setImageResource(layer.visible ? R.drawable.ic_visible : R.drawable.ic_hidden);
            eye.setContentDescription(getString(layer.visible ? R.string.layer_hide : R.string.layer_unhide));
            eye.setOnClickListener(v -> {
                layer.visible = !layer.visible;
                changed();
            });
            up.setEnabled(position > 0);
            up.setAlpha(position > 0 ? 1f : 0.3f);
            up.setOnClickListener(v -> {
                stack.move(layer.id, 1);
                changed();
            });
            boolean canLower = position < stack.layers.size() - 1;
            down.setEnabled(canLower);
            down.setAlpha(canLower ? 1f : 0.3f);
            down.setOnClickListener(v -> {
                stack.move(layer.id, -1);
                changed();
            });
            more.setOnClickListener(v -> showMenu(v, layer));
            boolean set = ready;
            itemView.setOnClickListener(v -> {
                if (layer.type == MapLayer.Type.IMAGE && !set) openPlan(layer);
                else showMenu(more, layer);
            });
            opacity.setVisibility(layer.visible ? View.VISIBLE : View.GONE);
            opacity.setOnSeekBarChangeListener(null);
            opacity.setProgress(layer.opacity);
            opacity.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override
                public void onProgressChanged(SeekBar bar, int value, boolean user) {
                    if (!user) return;
                    layer.opacity = Math.max(5, value); // fully transparent would look like a bug
                    host().onOpacityChanged(layer);
                }

                @Override
                public void onStartTrackingTouch(SeekBar bar) {}

                @Override
                public void onStopTrackingTouch(SeekBar bar) {
                    store.save(stack);
                }
            });
        }
    }
}
